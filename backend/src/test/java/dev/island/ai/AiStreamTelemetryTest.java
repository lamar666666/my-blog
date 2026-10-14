package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import dev.island.ai.graph.*;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class AiStreamTelemetryTest {
    private final ObjectMapper json=new ObjectMapper();
    @ParameterizedTest @ValueSource(booleans={true,false})
    void successfulStreamCountsOneCallAndOptionalUsage(boolean usage) throws Exception {
        try(var upstream=new Upstream(200,request->{
            String data="data: {\"choices\":[{\"delta\":{\"content\":\"回答\"}}]}\n\n";
            if(request.path("stream_options").path("include_usage").asBoolean())
                data+="data: {\"choices\":[],\"usage\":{\"prompt_tokens\":20,\"completion_tokens\":4}}\n\n".repeat(2);
            return data+"data: [DONE]\n\n";
        })) {
            if(!usage)org.springframework.test.util.ReflectionTestUtils.setField(upstream.ai,"streamUsageEnabled",false);
            var state=new GraphState();var store=mock(GraphCheckpointStore.class);
            var telemetry=spy(new GraphTelemetry(null,json));var answer=new StringBuilder();
            try(var scope=telemetry.scope(state,"owner",store,"GENERATE")) {
                upstream.ai.streamChat(new AiService.Prepared(List.of(),List.of()),answer::append);
            }
            assertEquals("回答",answer.toString());assertEquals(1,state.modelCalls);
            assertEquals(usage?24:0,state.reportedTokens);
            if(usage)assertTrue(upstream.lastRequest.get().path("stream_options").path("include_usage").asBoolean());
            else assertFalse(upstream.lastRequest.get().has("stream_options"));
            verify(store,times(2)).save(eq(state),eq("owner"),anyLong());
            verify(telemetry,times(1)).record(eq(state),eq("GENERATE"),eq("MODEL_RESULT"),argThat(detail->Boolean.TRUE.equals(detail.get("success"))&&Boolean.valueOf(usage).equals(detail.get("usageReported"))));
        }
    }
    @Test void cancellationAfterDeltaFinishesOneFailedCall() throws Exception {
        try(var upstream=new Upstream(200,"data: {\"choices\":[{\"delta\":{\"content\":\"first\"}}]}\n\ndata: [DONE]\n\n")) {
            var cancellation=new StreamCancellation();var state=new GraphState();var store=mock(GraphCheckpointStore.class);var telemetry=spy(new GraphTelemetry(null,json));
            try(var scope=telemetry.scope(state,"owner",store,"GENERATE")) {
                assertThrows(CancellationException.class,()->upstream.ai.streamChat(new AiService.Prepared(List.of(),List.of()),delta->cancellation.cancel(),cancellation));
            }
            assertEquals(1,state.modelCalls);assertEquals(0,state.reportedTokens);
            verify(store,times(2)).save(eq(state),eq("owner"),anyLong());
            verify(telemetry,times(1)).record(eq(state),eq("GENERATE"),eq("MODEL_RESULT"),argThat(detail->Boolean.FALSE.equals(detail.get("success"))&&Boolean.FALSE.equals(detail.get("usageReported"))));
        }
    }
    @ParameterizedTest @ValueSource(ints={200,503})
    void upstreamFailureFinishesCallAndBudgetRejectionMakesNoRequest(int status) throws Exception {
        try(var upstream=new Upstream(status,status==200?"data: malformed-private-model-output\n\n":"")) {
            var state=new GraphState();var store=mock(GraphCheckpointStore.class);var telemetry=spy(new GraphTelemetry(null,json));
            try(var scope=telemetry.scope(state,"owner",store,"GENERATE")) {
                assertEquals(502,assertThrows(org.springframework.web.server.ResponseStatusException.class,()->upstream.ai.streamChat(new AiService.Prepared(List.of(),List.of()),delta->fail())).getStatusCode().value());
                assertEquals(1,state.modelCalls);
                verify(store,times(2)).save(eq(state),eq("owner"),anyLong());
                verify(telemetry,times(1)).record(eq(state),eq("GENERATE"),eq("MODEL_RESULT"),argThat(detail->Boolean.FALSE.equals(detail.get("success"))));
                state.modelCalls=12;
                assertEquals(429,assertThrows(org.springframework.web.server.ResponseStatusException.class,()->upstream.ai.streamChat(new AiService.Prepared(List.of(),List.of()),delta->fail())).getStatusCode().value());
                assertEquals(1,upstream.requests.get());
            }
        }
    }
    @Test void preCancelledStreamHasNoModelCallOrResult() throws Exception {
        try(var upstream=new Upstream(200,"data: [DONE]\n\n")) {
            var cancellation=new StreamCancellation();cancellation.cancel();
            var state=new GraphState();var store=mock(GraphCheckpointStore.class);var telemetry=spy(new GraphTelemetry(null,json));
            try(var scope=telemetry.scope(state,"owner",store,"GENERATE")) {
                assertThrows(CancellationException.class,()->upstream.ai.streamChat(new AiService.Prepared(List.of(),List.of()),delta->fail(),cancellation));
            }
            assertEquals(0,state.modelCalls);assertEquals(0,upstream.requests.get());verifyNoInteractions(store);
            verify(telemetry,never()).record(any(),anyString(),eq("MODEL_RESULT"),anyMap());
        }
    }
    private class Upstream implements AutoCloseable {
        final com.sun.net.httpserver.HttpServer server;
        final AiService ai;
        final java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<tools.jackson.databind.JsonNode> lastRequest=new java.util.concurrent.atomic.AtomicReference<>();
        Upstream(int status,String data) throws Exception {
            this(status,request->data);
        }
        Upstream(int status,java.util.function.Function<tools.jackson.databind.JsonNode,String> reply) throws Exception {
            server=com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/chat/completions",exchange->{
                requests.incrementAndGet();
                var request=json.readTree(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));lastRequest.set(request);
                byte[] bytes=reply.apply(request).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status,bytes.length==0?-1:bytes.length);
                try(var output=exchange.getResponseBody()){if(bytes.length>0)output.write(bytes);}
            });server.start();
            ai=new AiService(mock(ArticleMapper.class),mock(RetrievalService.class),json,"key","http://127.0.0.1:"+server.getAddress().getPort(),"test",600);
        }
        public void close(){server.stop(0);}
    }
}
