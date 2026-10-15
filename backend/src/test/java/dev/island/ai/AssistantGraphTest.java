package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import dev.island.ai.graph.AssistantGraph;
import dev.island.ai.graph.GraphCheckpointStore;
import dev.island.ai.graph.GraphState;
import dev.island.article.ArticleMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class AssistantGraphTest {
    static SiteAssistantPlanner.Turn action(Map<String,String> value) {
        return new SiteAssistantPlanner.Turn("actions",List.of(value),"",List.of());
    }
    GraphState accept(String id, GraphState state, boolean success) {
        graph.claim(id,"owner","progress",state.command.id());
        return graph.receipt(id,"owner","progress",state.command.id(),success,success?null:"目标不存在",obs(),"ip");
    }
    @Test void completedPlansResetForNewRunAndLaterModelCannotReplaceGoals() {
        var initial=new SiteAssistantPlanner.Turn("actions",List.of(Map.of("type","search","query","a")),"",List.of(),null,List.of(new SiteAssistantPlanner.Subgoal("查找文章","search"),new SiteAssistantPlanner.Subgoal("切换主题","set_theme")));
        var later=new SiteAssistantPlanner.Turn("actions",List.of(Map.of("type","set_theme","theme","dark")),"",List.of(),null,List.of(new SiteAssistantPlanner.Subgoal("伪造新目标","open_page")));
        when(planner.planGraph(any(),any(),any())).thenReturn(initial,later,done(),done());
        var id=session();var state=graph.start(id,"owner","progress","查找文章并切换主题","auto",obs(),"ip");
        state=accept(id,state,true);assertEquals("切换主题",state.taskGoals.getLast().title());
        state=accept(id,state,true);assertEquals("COMPLETED",state.status);
        assertTrue(state.taskGoals.stream().allMatch(g->g.status().equals("COMPLETED")));
        state=graph.start(id,"owner","new-run","新任务","auto",obs(),"ip");assertTrue(state.taskGoals.isEmpty());
    }
    @Test void failedGoalPreservesErrorAndModelFinishCannotEraseIt() {
        var plan=new SiteAssistantPlanner.Turn("actions",List.of(Map.of("type","search","query","a")),"",List.of(),null,List.of(new SiteAssistantPlanner.Subgoal("查询资料","search")));
        when(planner.planGraph(any(),any(),any())).thenReturn(plan,done());
        var id=session();var state=graph.start(id,"owner","progress","查询资料","auto",obs(),"ip");
        state=accept(id,state,false);assertEquals("FAILED",state.status);
        assertEquals("FAILED",state.taskGoals.getFirst().status());assertEquals("目标不存在",state.taskGoals.getFirst().error());
        assertTrue(state.message.contains("查询资料"));
    }
    @Test void subgoalsSurvivePauseAndOnlyMatchingReceiptsCompleteThem() {
        var plan=new SiteAssistantPlanner.Turn("actions",List.of(Map.of("type","search","query","topic")),"",List.of(),null,List.of(new SiteAssistantPlanner.Subgoal("搜索文章","search"),new SiteAssistantPlanner.Subgoal("复制文章链接","copy_article_link")));
        when(planner.planGraph(any(),any(),any())).thenReturn(plan,action(Map.of("type","open_page","path","/articles")),done());
        var id=session();var state=graph.start(id,"owner","progress","搜索文章再复制链接","auto",obs(),"ip");
        assertEquals(2,state.taskGoals.size());assertEquals(state.taskGoals.getFirst().id(),state.command.goalId());
        assertEquals("RUNNING",state.taskGoals.getFirst().status());
        state=accept(id,state,true);assertEquals("COMPLETED",state.taskGoals.getFirst().status());
        assertNull(state.command.goalId());assertEquals("PENDING",state.taskGoals.getLast().status());
        graph.control(id,"owner","progress","pause",obs(),"ip");
        var encoded=new ObjectMapper().writeValueAsString(graph.get(id,"owner"));
        assertEquals(state.taskGoals,new ObjectMapper().readValue(encoded,GraphState.class).taskGoals);
        graph.control(id,"owner","progress","resume",obs(),"ip");
        state=accept(id,graph.get(id,"owner"),true);
        assertEquals("FAILED",state.status);assertTrue(state.message.contains("复制文章链接"));
        assertEquals("PENDING",state.taskGoals.getLast().status());
    }
    @Test void repeatedSuccessfulStepReplansOnceWithReceiptAndBlockedAction() {
        var first=act("search");var next=action(Map.of("type","open_page","path","/about"));
        when(planner.planGraph(any(),any(),any())).thenReturn(first,first,next,done());
        var id=session();var state=graph.start(id,"owner","progress","找文章然后打开关于页面","auto",obs(),"ip");
        state=accept(id,state,true);
        assertEquals("ACTION_PENDING",state.status);assertEquals(next.actions().getFirst(),state.command.action());
        assertEquals(2,state.steps);assertEquals(3,state.decisions);
        var contexts=org.mockito.ArgumentCaptor.forClass(String.class);
        verify(planner,times(3)).planGraph(any(),any(),contexts.capture());
        var context=new ObjectMapper().readTree(contexts.getAllValues().getLast());
        assertEquals("search",context.path("blockedAction").path("type").asText());
        assertTrue(context.path("receipts").get(0).path("success").asBoolean());
        assertEquals("找文章然后打开关于页面",context.path("goal").asText());
        assertEquals("COMPLETED",accept(id,state,true).status);
    }
    @Test void failedLastStepCannotBeHiddenByFinishOrSocialReply() {
        for(var finish:List.of(done(),new SiteAssistantPlanner.Turn("answer",List.of(),"",List.of(),"好的。"))) {
            reset(planner);
            when(planner.planGraph(any(),any(),any())).thenReturn(act("search"),finish);
            var id=session();var state=graph.start(id,"owner","progress","找文章","auto",obs(),"ip");
            state=accept(id,state,false);
            assertEquals("FAILED",state.status);assertTrue(state.message.contains("搜索"));
            assertTrue(state.message.contains("目标不存在"));assertNull(state.command);
        }
    }
    @Test void partialFailureListsConfirmedWorkAndUnfinishedAction() {
        when(planner.planGraph(any(),any(),any())).thenReturn(act("search"),action(Map.of("type","scroll_to","text","missing")),done());
        var id=session();var state=graph.start(id,"owner","progress","找文章然后定位内容","auto",obs(),"ip");
        state=accept(id,state,true);state=accept(id,state,false);
        assertEquals("FAILED",state.status);assertTrue(state.message.contains("已确认"));assertTrue(state.message.contains("未完成"));
    }
    @Test void readOnlyNavigationCanRevisitEarlierDestination() {
        var a=action(Map.of("type","open_page","path","/articles"));var b=action(Map.of("type","open_page","path","/about"));
        when(planner.planGraph(any(),any(),any())).thenReturn(a,b,a,done());
        var id=session();var state=graph.start(id,"owner","progress","先看文章再看关于最后返回文章","auto",obs(),"ip");
        state=accept(id,state,true);state=accept(id,state,true);
        assertEquals("ACTION_PENDING",state.status);assertEquals(a.actions().getFirst(),state.command.action());
        assertEquals("COMPLETED",accept(id,state,true).status);
    }
    @Test void confirmedSideEffectCannotReplayEvenAfterOtherNavigation() {
        var copy=action(Map.of("type","copy_article_link","slug","known"));
        when(planner.planGraph(any(),any(),any())).thenReturn(copy,action(Map.of("type","open_page","path","/about")),copy,copy);
        var id=session();var state=graph.start(id,"owner","progress","复制链接然后看关于页面","auto",obs(),"ip");
        state=accept(id,state,true);state=accept(id,state,true);
        assertEquals("CLARIFY",state.status);assertNull(state.command);assertEquals(2,state.steps);
        assertTrue(state.message.contains("复制"));assertTrue(state.message.contains("复制链接然后看关于页面"));
        verify(planner,times(4)).planGraph(any(),any(),any());
    }
    @Test void failedConfirmationActionsAreNeverAutomaticallyReplayed() {
        for(var value:List.of(Map.of("type","copy_article_link","slug","known"),
            Map.of("type","prepare_comment","slug","known","content","正文"),
            Map.of("type","open_project","project","lamar-pet","destination","download"),
            Map.of("type","open_game","game","duck"))) {
            reset(planner);when(planner.planGraph(any(),any(),any())).thenReturn(action(value));
            var id=session();var state=graph.start(id,"owner","progress","执行后续任务","auto",obs(),"ip");
            state=accept(id,state,false);
            assertEquals("CLARIFY",state.status);assertEquals(1,state.steps);assertNull(state.command);
            assertTrue(state.message.contains("未完成"));
            verify(planner,times(3)).planGraph(any(),any(),any());
        }
    }
    @Test void successfulRetryClearsFailureBeforeCompletion() {
        when(planner.planGraph(any(),any(),any())).thenReturn(act("search"),act("search"),done());
        var id=session();var state=graph.start(id,"owner","progress","找文章","auto",obs(),"ip");
        state=accept(id,state,false);assertEquals("ACTION_PENDING",state.status);
        state=accept(id,state,true);assertEquals("COMPLETED",state.status);assertEquals(2,state.results.size());
    }
    @Test void repeatedReadFailureStopsAfterTwoAttempts() {
        when(planner.planGraph(any(),any(),any())).thenReturn(act("search"));
        var id=session();var state=graph.start(id,"owner","progress","找文章","auto",obs(),"ip");
        state=accept(id,state,false);state=accept(id,state,false);
        assertEquals("CLARIFY",state.status);assertEquals(2,state.steps);assertNull(state.command);
    }
    @Test void alternatingReadVisitsStillStopAtEightSteps() {
        var counter=new java.util.concurrent.atomic.AtomicInteger();
        when(planner.planGraph(any(),any(),any())).thenAnswer(inv->action(Map.of("type","open_page","path",counter.getAndIncrement()%2==0?"/about":"/articles")));
        var id=session();var state=graph.start(id,"owner","progress","反复访问页面","auto",obs(),"ip");
        while(state.status.equals("ACTION_PENDING"))state=accept(id,state,true);
        assertEquals("FAILED",state.status);assertEquals(8,state.steps);assertTrue(state.message.contains("8步"));
    }
    @Test void repeatedSuccessCannotSpendBeyondDecisionBudget() {
        var store=new MemoryStore();var ai=mock(AiService.class);var articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(List.of());
        var limited=new AssistantGraph(store,planner,ai,articles,new ObjectMapper());
        when(planner.planGraph(any(),any(),any())).thenReturn(act("search"));
        var state=limited.create("owner");var id=state.id;
        state=limited.start(id,"owner","progress","找文章然后操作","auto",obs(),"ip");
        var persisted=store.load(id,"owner");persisted.decisions=9;store.save(persisted,"owner",persisted.version);
        limited.claim(id,"owner","progress",state.command.id());
        state=limited.receipt(id,"owner","progress",state.command.id(),true,null,obs(),"ip");
        assertEquals("CLARIFY",state.status);assertEquals(10,state.decisions);assertEquals(1,state.steps);
        verify(planner,times(2)).planGraph(any(),any(),any());
    }
    @Test void successfulSingleSearchFinishesOnItsReceiptWithoutAnotherModelDecision() {
        when(planner.planGraph(any(),any(),any())).thenReturn(new SiteAssistantPlanner.Turn("actions",List.of(Map.of("type","search","query","vue")),"",List.of()));
        var id=session();var started=graph.start(id,"owner","search-once","搜索vue","auto",obs(),"ip");
        graph.claim(id,"owner","search-once",started.command.id());
        var result=graph.receipt(id,"owner","search-once",started.command.id(),true,null,obs(),"ip");
        assertEquals("COMPLETED",result.status);assertTrue(result.message.contains("vue"));
        verify(planner,times(1)).planGraph(any(),any(),any());
    }
    SiteAssistantPlanner planner;
    AssistantGraph graph;

    static class MemoryStore implements GraphCheckpointStore {
        final Map<String, GraphState> states = new ConcurrentHashMap<>();
        final ObjectMapper json=new ObjectMapper();
        GraphState copy(GraphState s){return json.readValue(json.writeValueAsString(s),GraphState.class);}
        public GraphState create(String owner) { var s = new GraphState(); s.id = java.util.UUID.randomUUID().toString(); states.put(s.id, copy(s)); return s; }
        public GraphState load(String id, String owner) {
            var s = states.get(id);
            if (s == null) throw new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "会话不存在");
            return copy(s);
        }
        public synchronized void save(GraphState state, String owner, long expectedVersion) {
            if (states.get(state.id).version != expectedVersion) throw new ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "已变化");
            state.version = expectedVersion + 1;
            states.put(state.id,copy(state));
        }
        public void delete(String id, String owner) { states.remove(id); }
    }

    static GraphState.Observation obs() {
        return new GraphState.Observation(new AiController.Page("/articles", null, null, null, null, null), List.of(), List.of(), "light");
    }
    static SiteAssistantPlanner.Turn act(String type) { return new SiteAssistantPlanner.Turn("actions", List.of(Map.of("type", type, "query", "java")), "", List.of()); }
    static SiteAssistantPlanner.Turn done() { return new SiteAssistantPlanner.Turn("actions", List.of(), "全部完成", List.of()); }
    static SiteAssistantPlanner.Turn clarify() { return new SiteAssistantPlanner.Turn("clarify", List.of(), "打开哪篇？", List.of(Map.of("label", "第一篇", "send", "打开第一篇"))); }
    static SiteAssistantPlanner.Turn answer() { return new SiteAssistantPlanner.Turn("answer", List.of(), "", List.of()); }

    @BeforeEach void setup() {
        planner = mock(SiteAssistantPlanner.class);
        var ai = mock(AiService.class);
        var articles = mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(List.of());
        graph = new AssistantGraph(new MemoryStore(), planner, ai, articles, new ObjectMapper());
    }

    String session() { return graph.create("owner").id; }
    @Test void stopRetriesCheckpointConflictWithoutStoppingANewerRun() {
        when(planner.planGraph(any(),any(),any())).thenReturn(act("search"));
        var store=new MemoryStore();var wrapped=spy(store);
        var ai=mock(AiService.class);var articles=mock(ArticleMapper.class);when(articles.selectList(any())).thenReturn(List.of());
        var g=new AssistantGraph(wrapped,planner,ai,articles,new ObjectMapper());var id=g.create("owner").id;
        g.start(id,"owner","run-a","找文章","auto",obs(),"ip");
        var once=new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(inv->{GraphState value=inv.getArgument(0);long expected=inv.getArgument(2);
            if(value.status.equals("STOPPED")&&!once.getAndSet(true)){GraphState competing=store.load(id,"owner");store.save(competing,"owner",competing.version);}
            store.save(value,"owner",expected);return null;
        }).when(wrapped).save(any(),anyString(),anyLong());
        assertEquals("STOPPED",g.control(id,"owner","run-a","stop",obs(),"ip").status);
        assertTrue(once.get());
    }
    @Test void oldAnswerCannotAcquireANewerRunsTelemetryState() {
        when(planner.planGraph(any(),any(),any())).thenReturn(answer());var id=session();
        graph.start(id,"owner","old","解释技术","auto",obs(),"ip");graph.beginAnswer(id,"owner","old","ip");
        graph.control(id,"owner","old","stop",obs(),"ip");
        graph.start(id,"owner","new","另外的问题","auto",obs(),"ip");
        assertThrows(ResponseStatusException.class,()->graph.generatingState(id,"owner","old"));
        assertEquals("new",graph.get(id,"owner").runId);
    }
    @Test void incompatibleActiveVersionCannotBeResumed() {
        var store=new MemoryStore();var ai=mock(AiService.class);var articles=mock(ArticleMapper.class);when(articles.selectList(any())).thenReturn(List.of());
        var g=new AssistantGraph(store,planner,ai,articles,new ObjectMapper());var s=g.create("owner");
        s.runId="legacy";s.status="PAUSED";s.graphVersion="old-version";store.save(s,"owner",s.version);
        assertEquals("FAILED",g.control(s.id,"owner","legacy","resume",obs(),"ip").status);
        verify(planner,never()).planGraph(any(),any(),any());
    }
    @Test void stopDuringPlanningIsPersistedAndLateModelCannotReviveRun() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        when(planner.planGraph(any(),any(),any())).thenAnswer(inv->{entered.countDown();assertTrue(release.await(3,java.util.concurrent.TimeUnit.SECONDS));return act("search");});
        var id=session();var worker=java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var pending=worker.submit(()->graph.start(id,"owner","run-stop","找文章","auto",obs(),"ip"));
            assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("PLANNING",graph.get(id,"owner").status);
            graph.control(id,"owner","run-stop","stop",obs(),"ip");release.countDown();
            assertEquals("STOPPED",pending.get(3,java.util.concurrent.TimeUnit.SECONDS).status);
            assertEquals("STOPPED",graph.get(id,"owner").status);
        }finally{release.countDown();worker.shutdownNow();}
    }

    @Test void startDispatchesExactlyOneCommandAndIsIdempotentForSameRun() {
        when(planner.planGraph(any(), any(), any())).thenReturn(act("search"));
        var id = session();
        var s = graph.start(id, "owner", "run-1", "找 java 文章", "auto", obs(), "1.1.1.1");
        assertEquals("ACTION_PENDING", s.status);
        assertNotNull(s.command);
        assertEquals("search", s.command.action().get("type"));
        assertEquals(1, s.steps);
        var again = graph.start(id, "owner", "run-1", "找 java 文章", "auto", obs(), "1.1.1.1");
        assertEquals(s.id, again.id);
        assertEquals(s.runId, again.runId);
        verify(planner, times(1)).planGraph(any(), any(), any());
    }

    @Test void receiptAdvancesRunAndDuplicateReceiptDoesNotRedispatch() {
        when(planner.planGraph(any(), any(), any())).thenReturn(act("search"), done());
        var id = session();
        var s = graph.start(id, "owner", "run-1", "找 java 文章", "auto", obs(), "1.1.1.1");
        var commandId = s.command.id();
        graph.claim(id, "owner", "run-1", commandId);
        var after = graph.receipt(id, "owner", "run-1", commandId, true, null, obs(), "1.1.1.1");
        assertEquals("COMPLETED", after.status);
        assertEquals(1, after.results.size());
        var dup = graph.receipt(id, "owner", "run-1", commandId, true, null, obs(), "1.1.1.1");
        assertEquals(1, dup.results.size());
        verify(planner, times(2)).planGraph(any(), any(), any());
    }

    @Test void claimAndReceiptRejectForeignCommandsAndRuns() {
        when(planner.planGraph(any(), any(), any())).thenReturn(act("search"));
        var id = session();
        var s = graph.start(id, "owner", "run-1", "找 java 文章", "auto", obs(), "1.1.1.1");
        var commandId = s.command.id();
        assertThrows(ResponseStatusException.class, () -> graph.claim(id, "owner", "run-1", "wrong-command"));
        assertThrows(ResponseStatusException.class, () -> graph.claim(id, "owner", "other-run", commandId));
        assertThrows(ResponseStatusException.class, () -> graph.receipt(id, "owner", "run-1", commandId, true, null, obs(), "1.1.1.1"));
    }

    @Test void clarifyWaitsForUserWithOptionsAndNewMessageStartsFreshRun() {
        when(planner.planGraph(any(), any(), any())).thenReturn(clarify());
        var id = session();
        var s = graph.start(id, "owner", "run-1", "打开文章", "auto", obs(), "1.1.1.1");
        assertEquals("CLARIFY", s.status);
        assertEquals(1, s.options.size());
        when(planner.planGraph(any(), any(), any())).thenReturn(done());
        var next = graph.start(id, "owner", "run-2", "第一篇", "auto", obs(), "1.1.1.1");
        assertEquals("COMPLETED", next.status);
        assertEquals("第一篇", next.goal);
    }

    @Test void answerAndChatModeFlowThroughRetrieveLifecycle() {
        when(planner.planGraph(any(), any(), any())).thenReturn(answer());
        var auto = session();
        var s = graph.start(auto, "owner", "run-1", "这个博客什么技术栈", "auto", obs(), "1.1.1.1");
        assertEquals("ANSWER_PENDING", s.status);
        graph.beginAnswer(auto, "owner", "run-1", "1.1.1.1");
        assertEquals("ANSWERING", graph.get(auto, "owner").status);
        assertTrue(graph.answerDone(auto, "owner", "run-1", "Spring Boot + Vue"));
        assertEquals("COMPLETED", graph.get(auto, "owner").status);
        var chat = session();
        var c = graph.start(chat, "owner", "run-9", "你好", "chat", obs(), "1.1.1.1");
        assertEquals("ANSWER_PENDING", c.status);
        verify(planner, times(2)).planGraph(any(), any(), any());
    }
    @Test void socialReplyCompletesWithoutRetrievalAndChatCannotDispatchActions() {
        when(planner.planGraph(any(),any(),any())).thenReturn(new SiteAssistantPlanner.Turn("answer",List.of(),"",List.of(),"我会说得更简洁些。"));
        var id=session();assertEquals("COMPLETED",graph.start(id,"owner","social","你说得太啰嗦","auto",obs(),"ip").status);
        when(planner.planGraph(any(),any(),any())).thenReturn(act("search"));
        var chat=graph.start(session(),"owner","chat","搜索Java","chat",obs(),"ip");
        assertEquals("CLARIFY",chat.status);assertNull(chat.command);
    }

    @Test void stopHaltsAndLaterReceiptsAreIgnored() {
        when(planner.planGraph(any(), any(), any())).thenReturn(act("search"));
        var id = session();
        var s = graph.start(id, "owner", "run-1", "找 java 文章", "auto", obs(), "1.1.1.1");
        var commandId = s.command.id();
        graph.claim(id, "owner", "run-1", commandId);
        var stopped = graph.control(id, "owner", "run-1", "stop", obs(), "1.1.1.1");
        assertEquals("STOPPED", stopped.status);
        var ignored = graph.receipt(id, "owner", "run-1", commandId, true, null, obs(), "1.1.1.1");
        assertEquals("STOPPED", ignored.status);
        assertTrue(ignored.results.isEmpty());
    }

    @Test void pauseBlocksFurtherDecisionsUntilResume() {
        when(planner.planGraph(any(), any(), any())).thenReturn(act("search"), done());
        var id = session();
        var s = graph.start(id, "owner", "run-1", "找 java 文章", "auto", obs(), "1.1.1.1");
        var commandId = s.command.id();
        graph.claim(id, "owner", "run-1", commandId);
        graph.control(id, "owner", "run-1", "pause", obs(), "1.1.1.1");
        var paused = graph.receipt(id, "owner", "run-1", commandId, true, null, obs(), "1.1.1.1");
        assertEquals("PAUSED", paused.status);
        assertEquals(1, paused.results.size());
        verify(planner, times(1)).planGraph(any(), any(), any());
        var resumed = graph.control(id, "owner", "run-1", "resume", obs(), "1.1.1.1");
        assertEquals("COMPLETED", resumed.status);
    }

    @Test void decisionAndStepCapsFailTheRun() {
        when(planner.planGraph(any(), any(), any())).thenReturn(act("search"));
        var id = session();
        var s = graph.start(id, "owner", "run-1", "重复执行", "auto", obs(), "1.1.1.1");
        // The same action twice: second dispatch attempt bounces to CLARIFY via repeat guard.
        var commandId = s.command.id();
        graph.claim(id, "owner", "run-1", commandId);
        var bounced = graph.receipt(id, "owner", "run-1", commandId, true, null, obs(), "1.1.1.1");
        assertEquals("CLARIFY", bounced.status);
        // A planner that always proposes a fresh distinct action exhausts the step cap.
        var counter = new java.util.concurrent.atomic.AtomicInteger();
        when(planner.planGraph(any(), any(), any())).thenAnswer(inv -> {
            var n = counter.getAndIncrement();
            return new SiteAssistantPlanner.Turn("actions", List.of(Map.of("type", "search", "query", "q" + n)), "", List.of());
        });
        var id2 = session();
        var run = graph.start(id2, "owner", "run-1", "一直执行", "auto", obs(), "1.1.1.1");
        while (run.status.equals("ACTION_PENDING")) {
            var cid = run.command.id();
            graph.claim(id2, "owner", "run-1", cid);
            run = graph.receipt(id2, "owner", "run-1", cid, true, null, obs(), "1.1.1.1");
        }
        assertEquals("FAILED", run.status);
        assertTrue(run.message.contains("上限"));
    }
}
