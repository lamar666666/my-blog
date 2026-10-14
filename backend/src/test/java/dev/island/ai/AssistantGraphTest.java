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
