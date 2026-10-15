package dev.island.ai.graph;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.ai.*;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.graph.Command;
import dev.island.graph.CompiledGraph;
import dev.island.graph.NodeContext;
import dev.island.graph.StateGraph;
import dev.island.graph.StateSchema;
import dev.island.graph.Suspend;
import dev.island.graph.GraphEvent;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Visitor assistant orchestration expressed on the declarative graph core
 * ({@link dev.island.graph}): ROUTE plans one step, DISPATCH issues a client
 * command, AWAIT suspends for the browser receipt, HOLD absorbs paused runs,
 * WAIT_USER/RETRIEVE suspend for user input or the answer stream. Checkpoints
 * persist per suspension so every HTTP verb resumes a concrete graph node.
 */
@Service
public class AssistantGraph {
    private static final Set<String> TERMINAL = Set.of("IDLE","CLARIFY","COMPLETED","STOPPED","FAILED");

    private static final StateSchema SCHEMA = new StateSchema(Map.ofEntries(
        Map.entry("taskGoals", StateSchema.replace()), Map.entry("goal", StateSchema.replace()), Map.entry("mode", StateSchema.replace()),
        Map.entry("address", StateSchema.replace()), Map.entry("message", StateSchema.replace()),
        Map.entry("options", StateSchema.replace()), Map.entry("command", StateSchema.replace()),
        Map.entry("nextAction", StateSchema.replace()), Map.entry("decision", StateSchema.replace()),
        Map.entry("outcome", StateSchema.replace()), Map.entry("paused", StateSchema.replace()),
        Map.entry("observation", StateSchema.replace()), Map.entry("steps", StateSchema.replace()),
        Map.entry("decisions", StateSchema.replace()), Map.entry("retries", StateSchema.replace()),
        Map.entry("messages", StateSchema.append()), Map.entry("answerMessages", StateSchema.replace()),
        Map.entry("results", StateSchema.append()), Map.entry("sources", StateSchema.replace())));

    private final GraphCheckpointStore store;
    private final SiteAssistantPlanner planner;
    private final AiService ai;
    private final ArticleMapper articles;
    private final ObjectMapper json;
    private final CompiledGraph flow;
    private final GraphMemory memory=new GraphMemory();
    private final GraphTelemetry telemetry;

    public AssistantGraph(GraphCheckpointStore store, SiteAssistantPlanner planner, AiService ai, ArticleMapper articles, ObjectMapper json) {
        this(store,planner,ai,articles,json,new GraphTelemetry(null,json));
    }
    @org.springframework.beans.factory.annotation.Autowired
    public AssistantGraph(GraphCheckpointStore store, SiteAssistantPlanner planner, AiService ai, ArticleMapper articles, ObjectMapper json,GraphTelemetry telemetry) {
        this.store = store; this.planner = planner; this.ai = ai; this.articles = articles; this.json = json;
        this.telemetry=telemetry;
        this.flow = new StateGraph(SCHEMA)
            .node("ROUTE", this::route)
            .node("DISPATCH", this::dispatch)
            .node("AWAIT", this::awaitClient)
            .node("HOLD", this::hold)
            .node("WAIT_USER", this::waitUser)
            .node("RETRIEVE", this::retrieve)
            .entry("ROUTE")
            .conditionalEdge("ROUTE", s -> switch (Objects.toString(s.get("decision"), "")) {
                case "clarify" -> "WAIT_USER"; case "answer" -> "RETRIEVE"; default -> "DISPATCH";
            }, "WAIT_USER", "RETRIEVE", "DISPATCH")
            .edge("DISPATCH", "AWAIT")
            .conditionalEdge("AWAIT", s -> Boolean.TRUE.equals(s.get("paused")) ? "HOLD" : "ROUTE", "HOLD", "ROUTE")
            .edge("HOLD", "ROUTE")
            .edge("WAIT_USER", StateGraph.END)
            .edge("RETRIEVE", StateGraph.END)
            .maxSteps(30)
            .compile();
    }

    public GraphState create(String owner) {var s=store.create(owner);if(s.graphVersion==null){s.graphVersion=GraphState.CURRENT_GRAPH_VERSION;save(s,owner);}return s;}
    public GraphState get(String id, String owner) {
        var s=store.load(id,owner);
        if(!TERMINAL.contains(s.status)&&!GraphState.CURRENT_GRAPH_VERSION.equals(s.graphVersion)){
            s.status="FAILED";s.message="流程版本已更新，旧任务不能直接恢复，请重新发起";
        }
        return s;
    }
    public void delete(String id, String owner) { store.delete(id, owner); }
    GraphCheckpointStore checkpoints(){return store;}

    public GraphState start(String id, String owner, String runId, String message, String mode, GraphState.Observation observation, String address) {
        GraphState s = get(id, owner);
        if (runId.equals(s.runId)) return s;
        if (!TERMINAL.contains(s.status)) throw conflict("请先继续或停止当前任务");
        if (message == null || message.isBlank() || message.length() > 500 || !Set.of("auto","chat","actions").contains(mode))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求格式无效");
        GraphState.Observation safe = observation(observation);
        List<AiController.Message> history = new ArrayList<>(s.messages);
        history.add(new AiController.Message("user", message.trim()));
        var compact=memory.compact(s.summary,history);s.summary=compact.summary();history=new ArrayList<>(compact.recentMessages());
        ai.validateTurnChat(memory.messages(s.summary,history), address);
        s.runId = runId; s.goal = message.trim(); s.mode = mode; s.observation = safe; s.messages = history;
        s.taskGoals = new ArrayList<>(); s.steps = 0; s.decisions = 0; s.retries = 0; s.results = new ArrayList<>(); s.command = null;
        s.options = List.of(); s.sources = List.of(); s.answerMessages = new ArrayList<>();
        s.status = "PLANNING"; s.node = "ROUTE"; s.message = "正在理解请求";
        s.graphVersion=GraphState.CURRENT_GRAPH_VERSION;s.modelCalls=0;s.reportedTokens=0;s.modelMillis=0;
        return drive(s, owner, seed(s, address), "ROUTE", false, null);
    }

    public GraphState claim(String id, String owner, String runId, String commandId) {
        GraphState s = current(id, owner, runId);
        if (!s.status.equals("ACTION_PENDING") || s.command == null || !s.command.id().equals(commandId))
            throw conflict("该命令已被领取或任务状态已变化");
        s.status = "ACTION_RUNNING"; s.node = "WAIT_CLIENT"; save(s, owner); return s;
    }

    public GraphState receipt(String id, String owner, String runId, String commandId, boolean success, String error, GraphState.Observation observation, String address) {
        GraphState s = current(id, owner, runId);
        if (s.results.stream().anyMatch(r -> r.commandId().equals(commandId))) return s;
        if (s.status.equals("STOPPED") || s.status.equals("FAILED")) return s;
        if (s.command == null || !s.command.id().equals(commandId) || !Set.of("ACTION_RUNNING","WAITING_CONFIRMATION","PAUSED").contains(s.status))
            throw conflict("执行结果不属于当前命令");
        var safe = observation(observation);
        var receipt = new HashMap<String, Object>();
        receipt.put("commandId", commandId); receipt.put("success", success);
        receipt.put("error", error == null ? "" : error.substring(0, Math.min(200, error.length())));
        receipt.put("observation", safe);
        var seed = seed(s, address); seed.put("paused", s.status.equals("PAUSED"));
        return drive(s, owner, seed, "AWAIT", true, receipt);
    }

    public GraphState control(String id, String owner, String runId, String operation, GraphState.Observation observation, String address) {
        for(int attempt=0;;attempt++)try{return controlOnce(id,owner,runId,operation,observation,address);}
        catch(ResponseStatusException e){
            if(e.getStatusCode().value()!=409||!Set.of("stop","pause").contains(operation)||attempt>=5)throw e;
            if(!Objects.equals(store.load(id,owner).runId,runId))throw e;
        }
    }
    private GraphState controlOnce(String id, String owner, String runId, String operation, GraphState.Observation observation, String address) {
        GraphState s = current(id, owner, runId);
        if (TERMINAL.contains(s.status)) return s;
        if (operation.equals("stop")) return finish(s, owner, "STOPPED", "操作已停止");
        if (operation.equals("pause")) { s.status = "PAUSED"; s.message = "任务已暂停，继续前会重新检查页面"; save(s, owner); return s; }
        if (operation.equals("wait")) {
            if (s.status.equals("ACTION_RUNNING")) { s.status = "WAITING_CONFIRMATION"; s.message = "等待访客确认"; save(s, owner); }
            return s;
        }
        if (!operation.equals("resume")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的任务控制");
        if (s.status.equals("WAITING_CONFIRMATION")) { s.status = "ACTION_RUNNING"; save(s, owner); return s; }
        if (!s.status.equals("PAUSED")) return s;
        s.observation = observation(observation);
        if (s.command != null) {
            String type = s.command.action().get("type");
            if (Set.of("open_game","copy_article_link").contains(type) || type.equals("open_project") && !"details".equals(s.command.action().get("destination")))
                return finish(s, owner, "FAILED", "中断后无法确认外部操作是否完成，请重新发起并确认");
            s.status = "ACTION_PENDING"; s.node = "DISPATCH"; save(s, owner); return s;
        }
        if (s.node.equals("RETRIEVE") || s.node.equals("GENERATE")) {
            if (++s.retries > 2) return finish(s, owner, "FAILED", "恢复次数已达上限，请重新提问");
            s.status = "ANSWER_PENDING"; s.node = "RETRIEVE"; ai.reserveAnswerContinuation(s.answerMessages, address); save(s, owner); return s;
        }
        var seed = seed(s, address); seed.put("paused", false);
        return drive(s, owner, seed, "ROUTE", false, null);
    }

    public GraphState beginAnswer(String id, String owner, String runId, String address) {
        GraphState s = current(id, owner, runId);
        if (!s.status.equals("ANSWER_PENDING")) throw conflict("回答已开始或任务状态已变化");
        ai.validateChat(s.answerMessages, address);
        s.status = "ANSWERING"; s.node = "RETRIEVE"; save(s, owner); return s;
    }

    public boolean generating(String id, String owner, String runId, List<AiService.Related> sources) {
        GraphState s = current(id, owner, runId); if (!s.status.equals("ANSWERING")) return false;
        s.sources = List.copyOf(sources); s.node = "GENERATE"; save(s, owner); return true;
    }
    public GraphState generatingState(String id,String owner,String runId) {
        GraphState s=current(id,owner,runId);
        if(!s.status.equals("ANSWERING"))throw conflict("回答任务已经停止或被替换");
        return s;
    }

    public boolean answerDone(String id, String owner, String runId, String text) {
        GraphState s = current(id, owner, runId); if (!s.status.equals("ANSWERING")) return false;
        addAssistant(s, text); s.status = "COMPLETED"; s.node = "FINISH"; s.message = "回答完成"; save(s, owner); return true;
    }

    public void answerInterrupted(String id, String owner, String runId) {
        try { GraphState s = current(id, owner, runId); if (s.status.equals("ANSWERING")) { s.status = "PAUSED"; s.message = "回答已中断，可继续"; save(s, owner); } } catch (ResponseStatusException ignored) {}
    }

    // ---- graph nodes ----

    private Object route(Map<String, Object> s, NodeContext ctx) {
        String mode = Objects.toString(s.get("mode"), "auto");
        String searchQuery=SiteAssistantPlanner.explicitSearchQuery(Objects.toString(s.get("goal"),""));
        var completed=results(s);
        if(searchQuery!=null&&completed.size()==1&&completed.getFirst().success()
            &&completed.getFirst().action().equals(Map.of("type","search","query",searchQuery))) {
            String text="已搜索「"+searchQuery+"」，结果已显示在文章列表。";
            return Command.go(StateGraph.END,Map.of("decision","finish","outcome","COMPLETED","message",text,"messages",List.of(assistant(text))));
        }
        int decisions = (int) s.getOrDefault("decisions", 0) + 1;
        var upd = new LinkedHashMap<String, Object>();
        upd.put("decisions", decisions);
        if (decisions > 10) {
            upd.put("outcome", "FAILED"); upd.put("message", "任务决策次数已达上限，请缩小请求范围");
            upd.put("messages", List.of(assistant("任务决策次数已达上限，请缩小请求范围")));
            return Command.go(StateGraph.END, upd);
        }
        var obs = (GraphState.Observation) s.get("observation");
        var turn = GraphTelemetry.modelWithRetry(()->planner.planGraph(new AiController.Turn(messages(s), obs == null ? null : obs.page()), address(s), graphContext(s)));
        Map<String,String> blocked = null;
        if (!turn.actions().isEmpty() && blockedAction(s, turn.actions().getFirst())) {
            blocked = turn.actions().getFirst();
            if (decisions >= 10 || num(s,"steps") >= 8) return blockedResult(s, blocked, upd);
            upd.put("decisions", ++decisions);
            String context = graphContext(s, blocked);
            turn = GraphTelemetry.modelWithRetry(()->planner.planGraph(new AiController.Turn(messages(s), obs == null ? null : obs.page()), address(s), context));
            if ((!turn.actions().isEmpty() && blockedAction(s, turn.actions().getFirst()))
                || turn.conversationReply()!=null || turn.intent().equals("actions") && turn.actions().isEmpty())
                return blockedResult(s, blocked, upd);
        }
        if(num(s,"steps")==0&&num(s,"decisions")==0&&turn.subgoals()!=null&&!turn.subgoals().isEmpty()) {
            upd.put("taskGoals",turn.subgoals().stream().map(g->new GraphState.TaskGoal(UUID.randomUUID().toString(),g.title(),g.tool(),"PENDING",null)).toList());
        }
        if((turn.conversationReply()!=null||turn.intent().equals("answer")||turn.intent().equals("actions")&&turn.actions().isEmpty())
                &&goals(s).stream().anyMatch(g->!g.status().equals("COMPLETED"))) {
            String text="未完成："+String.join("；",goals(s).stream().filter(g->!g.status().equals("COMPLETED"))
                .map(g->g.title()+(g.error()==null||g.error().isBlank()?"":"（"+g.error()+"）")).toList())+"。请调整目标或重新发起。";
            upd.put("outcome","FAILED");upd.put("message",text);upd.put("messages",List.of(assistant(text)));
            return Command.go(StateGraph.END,upd);
        }
        GraphTelemetry.event("PLAN",Map.of("intent",turn.intent(),"actions",turn.actions().stream().map(action->{
            var safe=new LinkedHashMap<String,String>(action);safe.remove("content");safe.remove("nickname");return safe;
        }).toList()));
        if ((turn.conversationReply()!=null || turn.intent().equals("answer")
            || turn.intent().equals("actions") && turn.actions().isEmpty()) && !unresolvedFailures(s).isEmpty()) {
            String text = failureSummary(s);
            upd.put("decision","finish"); upd.put("outcome","FAILED"); upd.put("message",text);
            upd.put("messages",List.of(assistant(text)));
            return Command.go(StateGraph.END,upd);
        }
        if(turn.conversationReply()!=null) {
            upd.put("outcome","COMPLETED");upd.put("message",turn.conversationReply());
            upd.put("messages",List.of(assistant(turn.conversationReply())));
            return Command.go(StateGraph.END,upd);
        }
        if(mode.equals("chat")&&turn.intent().equals("actions")) {
            String message="问答模式不会执行页面操作。切换自动模式后可以继续。";
            upd.put("decision","clarify");upd.put("message",message);upd.put("messages",List.of(assistant(message)));return upd;
        }
        upd.put("message", turn.message()); upd.put("options", turn.options());
        if (turn.intent().equals("answer") && !"actions".equals(mode)) {
            upd.put("decision", "answer"); upd.put("answerMessages", messages(s)); return upd;
        }
        if (turn.intent().equals("clarify") || turn.intent().equals("answer")) {
            String message = turn.intent().equals("answer") ? "请说明希望执行的页面操作" : turn.message();
            upd.put("decision", "clarify"); upd.put("message", message);
            upd.put("messages", List.of(assistant(message + "\n候选：" + json.writeValueAsString(turn.options()))));
            return upd;
        }
        if (turn.actions().isEmpty()) {
            // A model's finish proposal is not evidence that effects happened.
            // Report the receipt ledger, never its free-form completion claim.
            var verified=results(s).stream().filter(GraphState.Result::success).toList();
            String text=verified.isEmpty()?"本轮没有执行页面操作。":"已确认："+String.join("；",verified.stream()
                .map(r->dev.island.ai.AssistantToolRegistry.get(r.action().get("type")).description()).distinct().toList())+"。";
            if(verified.stream().anyMatch(r->r.action().get("type").equals("prepare_comment")))text+="评论仅已预填，仍需你确认发布。";
            upd.put("decision", "finish"); upd.put("outcome", "COMPLETED"); upd.put("message", text);
            upd.put("messages", List.of(assistant(text + "\n实际操作：" + json.writeValueAsString(
                results(s).stream().map(r -> Map.of("action", r.action(), "success", r.success())).toList()))));
            return Command.go(StateGraph.END, upd);
        }
        upd.put("decision", "act"); upd.put("nextAction", turn.actions().get(0));
        return upd;
    }

    private Object dispatch(Map<String, Object> s, NodeContext ctx) {
        int steps = (int) s.getOrDefault("steps", 0);
        if (steps >= 8) return Command.go(StateGraph.END, Map.of("outcome", "FAILED",
            "message", "任务已达到8步上限，请分开操作", "messages", List.of(assistant("任务已达到8步上限，请分开操作"))));
        @SuppressWarnings("unchecked") Map<String, String> action = (Map<String, String>) s.get("nextAction");
        if (blockedAction(s, action)) return blockedResult(s, action, new LinkedHashMap<>());
        var upd = new LinkedHashMap<String, Object>();
        var current=goals(s).stream().filter(g->!g.status().equals("COMPLETED")).findFirst().orElse(null);
        String goalId=current!=null&&current.tool().equals(action.get("type"))?current.id():null;
        upd.put("command", new GraphState.Command(UUID.randomUUID().toString(), action,goalId));
        if(goalId!=null)upd.put("taskGoals",goalStatus(goals(s),goalId,"RUNNING",null));
        upd.put("steps", steps + 1); upd.put("message", "等待执行第 " + (steps + 1) + " 步");
        return upd;
    }

    private Object awaitClient(Map<String, Object> s, NodeContext ctx) throws Suspend {
        var command = (GraphState.Command) s.get("command");
        var receipt = ctx.<Map<String, Object>>interrupt(command); // suspended → ACTION_PENDING
        boolean success = Boolean.TRUE.equals(receipt.get("success"));
        int retries = (int) s.getOrDefault("retries", 0) + (success ? 0 : 1);
        var upd = new LinkedHashMap<String, Object>();
        upd.put("results", List.of(new GraphState.Result((String) receipt.get("commandId"), command.action(), success,
            Objects.toString(receipt.get("error"), ""), (GraphState.Observation) receipt.get("observation"))));
        if(command.goalId()!=null)upd.put("taskGoals",goalStatus(goals(s),command.goalId(),success?"COMPLETED":"FAILED",success?null:Objects.toString(receipt.get("error"),"")));
        upd.put("command", null); upd.put("observation", receipt.get("observation")); upd.put("retries", retries);
        if (!success && retries > 2) {
            upd.put("outcome", "FAILED"); upd.put("message", "连续操作失败，请手动检查页面后重新发起");
            upd.put("messages", List.of(assistant("连续操作失败，请手动检查页面后重新发起")));
            return Command.go(StateGraph.END, upd);
        }
        return upd;
    }

    private Object hold(Map<String, Object> s, NodeContext ctx) throws Suspend {
        if (Boolean.TRUE.equals(s.get("paused"))) ctx.interrupt("paused"); // suspended → PAUSED
        return null;
    }

    private Object waitUser(Map<String, Object> s, NodeContext ctx) throws Suspend {
        ctx.interrupt(Map.of("message", Objects.toString(s.get("message"), ""), "options", s.getOrDefault("options", List.of())));
        return null; // never resumed: the next user message starts a fresh run
    }

    private Object retrieve(Map<String, Object> s, NodeContext ctx) throws Suspend {
        ctx.interrupt("answer-pending"); // suspended → ANSWER_PENDING; the SSE endpoint drives it
        return null;
    }

    // ---- checkpoint plumbing ----

    private Map<String, Object> seed(GraphState s, String address) {
        var m = new HashMap<String, Object>();
        m.put("taskGoals", new ArrayList<>(s.taskGoals)); m.put("goal", s.goal); m.put("mode", s.mode); m.put("address", address);
        m.put("message", s.message); m.put("options", new ArrayList<>(s.options));
        m.put("messages", new ArrayList<>(s.messages)); m.put("answerMessages", new ArrayList<>(s.answerMessages));
        m.put("results", new ArrayList<>(s.results)); m.put("sources", new ArrayList<>(s.sources));
        m.put("steps", s.steps); m.put("decisions", s.decisions); m.put("retries", s.retries);
        if (s.observation != null) m.put("observation", s.observation);
        if (s.command != null) m.put("command", s.command);
        return m;
    }

    private GraphState drive(GraphState s, String owner, Map<String, Object> seed, String node, boolean suspended, Object resumeValue) {
        s.status="PLANNING";s.node=node;save(s,owner);
        String summaryBeforeDrive=s.summary;
        CompiledGraph.Execution execution;
        try (var scope=telemetry.scope(s,owner,store,node)) {
            java.util.function.Consumer<GraphEvent> checkpoint=event->{
                if(event instanceof GraphEvent.NodeEnter enter){GraphTelemetry.node(enter.node());GraphTelemetry.event("NODE_ENTER",Map.of("step",enter.step()));}
                else if(event instanceof GraphEvent.NodeExit exit)GraphTelemetry.event("NODE_EXIT",Map.of("step",exit.step(),"changedFields",exit.update().keySet()));
                if(event instanceof GraphEvent.Checkpoint point) {
                    hydrate(s,point.state(),summaryBeforeDrive);s.status="PLANNING";s.node=point.next();save(s,owner);
                }
            };
            execution = suspended ? flow.restoreSuspended(seed, node).resume(resumeValue,checkpoint) : flow.restore(seed, node).proceed(checkpoint);
        } catch (RuntimeException e) {
            if(e instanceof ResponseStatusException ex&&ex.getStatusCode().value()==409)return get(s.id,owner);
            String reason=e instanceof ResponseStatusException ex&&ex.getStatusCode().value()==429&&Objects.toString(ex.getReason(),"").startsWith("任务资源预算")?ex.getReason():"助手暂时无法规划，请重试";
            try{return fail(s,owner,reason);}catch(ResponseStatusException ex){if(ex.getStatusCode().value()==409)return get(s.id,owner);throw ex;}
        }
        var m = execution.state();
        hydrate(s,m,summaryBeforeDrive);
        if (execution.status().equals("DONE")) { s.node = "FINISH"; s.status = Objects.toString(m.get("outcome"), "COMPLETED"); }
        else if (execution.status().equals("FAILED")) { s.node = "FINISH"; s.status = "FAILED"; if (s.message.isBlank()) s.message = "任务失败"; }
        else {
            s.node = execution.suspendedNode();
            s.status = switch (s.node) {
                case "WAIT_USER" -> "CLARIFY"; case "AWAIT" -> "ACTION_PENDING";
                case "HOLD" -> "PAUSED"; case "RETRIEVE" -> "ANSWER_PENDING"; default -> "PLANNING";
            };
        }
        try{save(s,owner);return s;}catch(ResponseStatusException e){if(e.getStatusCode().value()==409)return get(s.id,owner);throw e;}
    }
    private void hydrate(GraphState s,Map<String,Object> m,String summaryBeforeDrive) {
        s.taskGoals = new ArrayList<>(typedList(m,"taskGoals"));
        s.message = Objects.toString(m.get("message"), ""); s.options = typedList(m, "options");
        s.command = (GraphState.Command) m.get("command"); s.results = new ArrayList<>(typedList(m, "results"));
        s.observation = (GraphState.Observation) m.get("observation");
        s.steps = num(m, "steps"); s.decisions = num(m, "decisions"); s.retries = num(m, "retries");
        var compact=memory.compact(summaryBeforeDrive,new ArrayList<>(typedList(m,"messages")));
        s.summary=compact.summary();s.messages=new ArrayList<>(compact.recentMessages());s.answerMessages = new ArrayList<>(typedList(m, "answerMessages"));
        s.sources = new ArrayList<>(typedList(m, "sources"));
    }

    // ---- helpers ----

    private GraphState finish(GraphState s, String owner, String status, String message) { s.status = status; s.node = "FINISH"; s.message = message; addAssistant(s, message); save(s, owner); return s; }
    private GraphState fail(GraphState s, String owner, String message) { s.status = "FAILED"; s.node = "FINISH"; s.message = message; addAssistant(s, message); save(s, owner); return s; }
    private GraphState current(String id, String owner, String runId) { GraphState s = get(id, owner); if (!Objects.equals(s.runId, runId)) throw conflict("任务已被新的请求替换"); return s; }
    private void save(GraphState s, String owner) { store.save(s, owner, s.version); }
    private ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private void addAssistant(GraphState s, String text) { s.messages.add(new AiController.Message("assistant", text.substring(0, Math.min(1800, text.length()))));compact(s); }
    private AiController.Message assistant(String text) { return new AiController.Message("assistant", text.substring(0, Math.min(1800, text.length()))); }

    @SuppressWarnings("unchecked") private List<AiController.Message> messages(Map<String, Object> s) {
        var current=GraphTelemetry.currentState();
        var recent=(List<AiController.Message>)s.getOrDefault("messages",List.of());
        return current==null?recent:memory.messages(current.summary,current.messages,GraphMemory.TaskFacts.from(current));
    }
    @SuppressWarnings("unchecked") private List<GraphState.Result> results(Map<String, Object> s) { return (List<GraphState.Result>) s.getOrDefault("results", List.of()); }
    @SuppressWarnings("unchecked") private <T> List<T> typedList(Map<String, Object> m, String key) { var v = m.get(key); return v == null ? List.of() : (List<T>) v; }
    private List<GraphState.TaskGoal> goals(Map<String,Object> state){return typedList(state,"taskGoals");}
    private List<GraphState.TaskGoal> goalStatus(List<GraphState.TaskGoal> goals,String id,String status,String error) {
        return goals.stream().map(g->g.id().equals(id)?new GraphState.TaskGoal(g.id(),g.title(),g.tool(),status,error):g).toList();
    }
    private String address(Map<String, Object> s) { return Objects.toString(s.get("address"), ""); }
    private int num(Map<String, Object> m, String key) { var v = m.get(key); return v instanceof Number n ? n.intValue() : 0; }
    private String graphContext(Map<String, Object> s) {
        return graphContext(s,null);
    }
    private String graphContext(Map<String, Object> s, Map<String,String> blocked) {
        var context = new LinkedHashMap<String,Object>();
        context.put("goal",Objects.toString(s.get("goal"),"")); context.put("mode",Objects.toString(s.get("mode"),"auto"));
        context.put("taskGoals",goals(s));
        context.put("receipts",results(s));
        context.put("completed",results(s).stream().filter(GraphState.Result::success).toList());
        context.put("unresolvedFailures",unresolvedFailures(s));
        context.put("observation",s.getOrDefault("observation",Map.of())); context.put("steps",num(s,"steps"));
        context.put("remainingSteps",Math.max(0,8-num(s,"steps")));
        context.put("remainingDecisions",Math.max(0,10-num(s,"decisions")-(blocked==null?1:2)));
        if(blocked!=null) {
            context.put("blockedAction",blocked);
            context.put("replanReason","该动作已有实际回执，不能重复执行。请找出原目标尚未处理的具体事项；无法确定时提出具体澄清问题。");
        }
        return json.writeValueAsString(context);
    }
    private boolean blockedAction(Map<String,Object> state, Map<String,String> action) {
        var ledger=results(state);
        var matching=ledger.stream().filter(r->r.action().equals(action)).toList();
        if(matching.isEmpty())return false;
        // Confirmation-dependent effects are never automatically replayed, even after a failed receipt.
        if(!readOnly(action)&&!AssistantToolRegistry.get(action.get("type")).confirmation().equals("none"))return true;
        if(matching.stream().filter(r->!r.success()).count()>=2)return true;
        if(matching.stream().noneMatch(GraphState.Result::success))return false;
        // A -> B -> A is a fresh visit. Repeating the currently completed A is a stalled plan.
        return !readOnly(action)||ledger.getLast().action().equals(action)||!ledger.getLast().success();
    }
    private boolean readOnly(Map<String,String> action) {
        return Set.of("search","browse_articles","open_article","open_page","locate_heading","scroll_to","show_comments","atlas_article").contains(action.get("type"))
            || action.get("type").equals("open_project")&&"details".equals(action.get("destination"));
    }
    private Object blockedResult(Map<String,Object> state,Map<String,String> action,Map<String,Object> update) {
        String text="已阻止重复操作："+actionSummary(action)+"。原目标「"+Objects.toString(state.get("goal"),"")
            +"」的剩余事项尚未确认；请补充尚待处理的目标或具体对象。";
        if(!unresolvedFailures(state).isEmpty())text=failureSummary(state)+" "+text;
        update.put("outcome","CLARIFY"); update.put("message",text); update.put("options",List.of());
        update.put("messages",List.of(assistant(text)));
        return Command.go(StateGraph.END,update);
    }
    private List<GraphState.Result> unresolvedFailures(Map<String,Object> state) {
        var latest=new LinkedHashMap<Map<String,String>,GraphState.Result>();
        results(state).forEach(result->latest.put(result.action(),result));
        return latest.values().stream().filter(result->!result.success()).toList();
    }
    private String failureSummary(Map<String,Object> state) {
        String confirmed=String.join("；",results(state).stream().filter(GraphState.Result::success)
            .map(result->actionSummary(result.action())).distinct().toList());
        String failed=String.join("；",unresolvedFailures(state).stream().map(result->actionSummary(result.action())
            +(result.error().isBlank()?"":"（"+result.error()+"）")).toList());
        return (confirmed.isEmpty()?"":"已确认："+confirmed+"。")+"未完成："+failed+"。请检查页面后重试或调整目标。";
    }
    private String actionSummary(Map<String,String> action) {
        String target=java.util.stream.Stream.of("query","slug","path","text","project","game","theme")
            .map(action::get).filter(Objects::nonNull).findFirst().orElse("");
        return AssistantToolRegistry.get(action.get("type")).description()+(target.isBlank()?"":"「"+target+"」");
    }
    private List<AiController.Message> bounded(List<AiController.Message> messages) {
        List<AiController.Message> result = new ArrayList<>(); int chars = 0;
        for (int i = messages.size() - 1; i >= 0 && result.size() < 10; i--) { var m = messages.get(i); if (chars + m.content().length() > 4000) break; result.add(0, m); chars += m.content().length(); }
        return result;
    }
    private void compact(GraphState s){var compact=memory.compact(s.summary,s.messages);s.summary=compact.summary();s.messages=new ArrayList<>(compact.recentMessages());}
    private GraphState.Observation observation(GraphState.Observation value) {
        if (value == null || value.page() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少当前页面");
        ai.validatePage(value.page());
        var catalog = articles.selectList(new QueryWrapper<Article>().select("slug","title").eq("published", true));
        Map<String, String> titles = new HashMap<>(); for (var a : catalog) if (Boolean.FALSE.equals(a.published)) continue; else titles.put(a.slug, a.title);
        var candidates = (value.candidates() == null ? List.<GraphState.Candidate>of() : value.candidates()).stream().limit(9)
            .filter(c -> c != null && titles.containsKey(c.slug())).map(c -> new GraphState.Candidate(c.slug(), titles.get(c.slug()).substring(0, Math.min(120, titles.get(c.slug()).length())))).distinct().toList();
        var headings = (value.headings() == null ? List.<String>of() : value.headings()).stream().filter(Objects::nonNull)
            .filter(h -> !h.isBlank() && h.length() <= 120 && !h.matches("(?s).*[\\x00-\\x1f\\x7f].*")).limit(12).toList();
        String theme = Set.of("light","dark").contains(Objects.toString(value.theme(), "")) ? value.theme() : null;
        return new GraphState.Observation(value.page(), candidates, headings, theme);
    }
}
