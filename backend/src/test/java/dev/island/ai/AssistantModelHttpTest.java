package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.sun.net.httpserver.HttpServer;
import dev.island.article.*;
import dev.island.embedding.RetrievalService;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class AssistantModelHttpTest {
    @Test void jsonRewriteKeepsJsonObjectProtocolWhenNativeToolsAreEnabled() throws Exception {
        var json=new ObjectMapper();var request=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange->{
            request.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] body=json.writeValueAsString(Map.of("choices",List.of(Map.of("message",Map.of("content","{\"query\":\"线程池核心线程\"}"))))).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,body.length);try(var stream=exchange.getResponseBody()){stream.write(body);}
        });server.start();
        try {
            var ai=new AiService(mock(ArticleMapper.class),mock(RetrievalService.class),json,"key","http://127.0.0.1:"+server.getAddress().getPort(),"test",600);
            ReflectionTestUtils.setField(ai,"nativeToolsEnabled",true);
            assertEquals("线程池核心线程",json.readTree(ai.jsonCompletion(List.of(Map.of("role","user","content","改写问题")),300)).path("query").asText());
            var payload=json.readTree(request.get());
            assertFalse(payload.has("tools"));assertFalse(payload.has("tool_choice"));
            assertEquals("json_object",payload.path("response_format").path("type").asText());
            assertEquals(300,payload.path("max_tokens").asInt());
        } finally {server.stop(0);}
    }
    @Test void nativeModeSendsRegistryFunctionsAndNormalizesCalls() throws Exception {
        var json=new ObjectMapper();var request=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange->{
            request.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] body=json.writeValueAsString(Map.of("choices",List.of(Map.of("message",Map.of("tool_calls",List.of(Map.of("type","function","function",Map.of("name","set_theme","arguments","{\"theme\":\"dark\"}")))))),"usage",Map.of("prompt_tokens",14,"completion_tokens",5,"total_tokens",19))).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,body.length);try(var stream=exchange.getResponseBody()){stream.write(body);}
        });server.start();
        try {
            var ai=new AiService(mock(ArticleMapper.class),mock(RetrievalService.class),json,"secret-key","http://127.0.0.1:"+server.getAddress().getPort(),"test",600);
            ReflectionTestUtils.setField(ai,"nativeToolsEnabled",true);
            var telemetry=new dev.island.ai.graph.GraphTelemetry(null,json);
            var state=new dev.island.ai.graph.GraphState();
            var store=mock(dev.island.ai.graph.GraphCheckpointStore.class);
            String raw;
            try(var scope=telemetry.scope(state,"owner",store,"PLAN")) {
                raw=ai.structuredCompletion(List.of(Map.of("role","user","content","深色主题")));
            }
            assertEquals(1,state.modelCalls);assertEquals(19,state.reportedTokens);
            verify(store,times(2)).save(eq(state),eq("owner"),anyLong());
            var result=json.readTree(raw);
            assertEquals("set_theme",result.path("actions").path(0).path("type").asText());
            var payload=json.readTree(request.get());
            assertFalse(payload.has("response_format"));assertEquals("required",payload.path("tool_choice").asText());
            assertEquals(AssistantToolRegistry.all().size()+3,payload.path("tools").size());
            assertEquals(AssistantToolRegistry.all().get(0).name(),payload.path("tools").path(0).path("function").path("name").asText());
            assertFalse(payload.path("tools").path(0).path("function").path("parameters").path("additionalProperties").asBoolean());
        } finally {server.stop(0);}
    }
    @Test void upstreamFailureIsAccountedAndExhaustedBudgetMakesNoRequest() throws Exception {
        var json=new ObjectMapper();var requests=new java.util.concurrent.atomic.AtomicInteger();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange->{requests.incrementAndGet();exchange.sendResponseHeaders(503,-1);exchange.close();});server.start();
        try {
            var ai=new AiService(mock(ArticleMapper.class),mock(RetrievalService.class),json,"secret","http://127.0.0.1:"+server.getAddress().getPort(),"test",600);
            var telemetry=new dev.island.ai.graph.GraphTelemetry(null,json);
            var state=new dev.island.ai.graph.GraphState();var store=mock(dev.island.ai.graph.GraphCheckpointStore.class);
            try(var scope=telemetry.scope(state,"owner",store,"PLAN")) {
                assertEquals(502,assertThrows(org.springframework.web.server.ResponseStatusException.class,()->ai.structuredCompletion(List.of())).getStatusCode().value());
                assertEquals(1,state.modelCalls);assertEquals(1,requests.get());
                verify(store,times(2)).save(eq(state),eq("owner"),anyLong());
                state.modelCalls=12;
                assertEquals(429,assertThrows(org.springframework.web.server.ResponseStatusException.class,()->ai.structuredCompletion(List.of())).getStatusCode().value());
                assertEquals(1,requests.get());
            }
        } finally {server.stop(0);}
    }
    @Test void explicitRetrievalQueryDoesNotConsumeContinuationOrChangeHistory() {
        var mapper=mock(ArticleMapper.class);var retrieval=mock(RetrievalService.class);var json=new ObjectMapper();
        var article=new Article();article.id=1L;article.slug="known";article.title="线程池";article.published=true;article.content="线程池知识";
        when(mapper.selectList(any())).thenReturn(List.of(article));
        when(retrieval.rank(anyString(),anyList())).thenReturn(List.of(new RetrievalService.Match(article,1,"线程池")));
        var ai=new AiService(mapper,retrieval,json,"key","http://unused","test",600);
        var history=List.of(new AiController.Message("user","线程池呢"));
        ai.reserveAnswerContinuation(history,"ip","原有问题");
        var prepared=ai.prepareWithQuery(history,null,null,"ip","明确的线程池检索问题");
        verify(retrieval).rank(eq("明确的线程池检索问题"),anyList());
        assertEquals("线程池呢",prepared.payload().getLast().get("content"));
        ai.prepareValidated(history,null,null,"ip");
        verify(retrieval).rank(eq("原有问题"),anyList());
        assertThrows(IllegalArgumentException.class,()->ai.prepareWithQuery(history,null,null,"ip"," "));
        assertThrows(IllegalArgumentException.class,()->ai.prepareWithQuery(history,null,null,"ip","x".repeat(501)));
    }
}
