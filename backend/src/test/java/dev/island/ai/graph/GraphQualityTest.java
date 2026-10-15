package dev.island.ai.graph;

import dev.island.ai.AiController;
import dev.island.ai.AiService;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GraphQualityTest {
    @Test void weakLexicalOverlapCanBeAcceptedByEvidenceReadingButMissingNamedEntitiesCannot() {
        var ai=mock(AiService.class);var s=state("为什么任务中断后可以接着做");
        var sources=List.of(new AiService.Related("checkpoint","检查点持久化","每一步保存状态，恢复时从保存的节点继续执行。"));
        when(ai.prepareValidated(anyList(),isNull(),any(),eq("ip"))).thenReturn(new AiService.Prepared(List.of(),sources));
        when(ai.jsonCompletion(anyList(),eq(200))).thenReturn("{\"supported\":true}");
        assertTrue(new GraphAnswerPreparation(ai,new ObjectMapper()).prepare(s,"ip").sufficient());
        verify(ai,times(1)).jsonCompletion(anyList(),eq(200));
        reset(ai);s=state("Kafka KRaft选主");
        when(ai.prepareValidated(anyList(),isNull(),any(),eq("ip"))).thenReturn(new AiService.Prepared(List.of(),sources));
        when(ai.jsonCompletion(anyList(),eq(200))).thenReturn("{\"supported\":true}");
        assertFalse(new GraphAnswerPreparation(ai,new ObjectMapper()).prepare(s,"ip").sufficient());
    }
    @Test void unsupportedNamedTechnologyCannotBeCoveredByGenericMatches() {
        var sources=List.of(new AiService.Related("java","Java 线程池","线程创建与并发", "/articles/java"));
        var check=RetrievalEvidence.check("Kafka KRaft 模式如何选主",sources);
        assertFalse(check.sufficient());assertEquals(List.of("Kafka","KRaft"),check.missingEntities());
        assertTrue(RetrievalEvidence.check("How does MySQL EXPLAIN work",List.of(new AiService.Related("mysql","MySQL EXPLAIN","执行计划", "/articles/mysql"))).sufficient());
        assertFalse(RetrievalEvidence.check("量子纠缠如何制备",sources).sufficient(),"An unrelated pinned source must not certify an unfamiliar Chinese topic");
        assertTrue(RetrievalEvidence.check("核心线程如何设置",List.of(new AiService.Related("thread","线程池","核心线程在无任务时保留"))).sufficient());
        assertFalse(RetrievalEvidence.check("Redis缓存","Kafka选主",List.of(new AiService.Related("redis","Redis缓存","缓存淘汰"))).sufficient());
        assertFalse(RetrievalEvidence.check("Java线程池如何创建","量子纠缠如何制备",sources).sufficient());
        assertTrue(RetrievalEvidence.check("核心线程如何设置","那两者有什么区别",List.of(new AiService.Related("thread","线程池","核心线程在无任务时保留"))).sufficient());
    }
    GraphState state(String question) {
        var s=new GraphState();s.id=UUID.randomUUID().toString();s.runId=UUID.randomUUID().toString();s.goal=question;
        s.observation=new GraphState.Observation(new AiController.Page("/articles",null,null,null,null,null),List.of(),List.of(),"light");
        s.answerMessages=List.of(new AiController.Message("user",question));return s;
    }
    @Test void retrievalIsRefinedOnlyOnceAndCannotDropTheUnknownEntityToPretendSuccess() {
        var ai=mock(AiService.class);var s=state("Kafka KRaft选主");
        var unrelated=new AiService.Prepared(List.of(),List.of(new AiService.Related("redis","Redis","缓存")));
        when(ai.prepareValidated(anyList(),isNull(),any(),eq("ip"))).thenReturn(unrelated);
        when(ai.jsonCompletion(anyList(),eq(200))).thenReturn("{\"query\":\"Redis缓存\"}");
        when(ai.prepareWithQuery(anyList(),isNull(),any(),eq("ip"),eq("Redis缓存"))).thenReturn(unrelated);
        var result=new GraphAnswerPreparation(ai,new ObjectMapper()).prepare(s,"ip");
        assertFalse(result.sufficient());assertTrue(result.notice().contains("足够支持"));
        verify(ai,times(1)).jsonCompletion(anyList(),eq(200));
    }
    @Test void existingEvidenceDoesNotSpendAnExtraRewriteCall() {
        var ai=mock(AiService.class);var s=state("MySQL索引");
        when(ai.prepareValidated(anyList(),isNull(),any(),eq("ip"))).thenReturn(new AiService.Prepared(List.of(),List.of(new AiService.Related("mysql","MySQL索引","联合索引"))));
        assertTrue(new GraphAnswerPreparation(ai,new ObjectMapper()).prepare(s,"ip").sufficient());
        verify(ai,never()).jsonCompletion(anyList(),anyInt());
    }
    @Test void modelCallsAndReportedUsageAreBoundedAndBudgetErrorsAreNotRetried() {
        var store=mock(GraphCheckpointStore.class);var s=state("test");
        doAnswer(inv->{GraphState value=inv.getArgument(0);value.version=((Long)inv.getArgument(2))+1;return null;}).when(store).save(any(),anyString(),anyLong());
        var telemetry=new GraphTelemetry(null,new ObjectMapper());
        try(var scope=telemetry.scope(s,"owner",store,"ROUTE")) {
            for(int i=0;i<12;i++){GraphTelemetry.beforeModel(100);GraphTelemetry.modelFinished(10,2,1,true,true);}
            assertEquals(12,s.modelCalls);assertEquals(36,s.reportedTokens);assertEquals(120,s.modelMillis);
            var budget=assertThrows(ResponseStatusException.class,()->GraphTelemetry.beforeModel(100));assertEquals(429,budget.getStatusCode().value());
            var calls=new java.util.concurrent.atomic.AtomicInteger();
            assertThrows(ResponseStatusException.class,()->GraphTelemetry.modelWithRetry(()->{calls.incrementAndGet();throw budget;}));
            assertEquals(1,calls.get());
        }
        GraphTelemetry.beforeModel(100); // no context leak into unrelated calls
    }
}
