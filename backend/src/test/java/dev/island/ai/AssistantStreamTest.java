package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

class AssistantStreamTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"timeout", "error", "completion"})
    void servletLifecycleCancelsWorkerDuringRetrieval(String event) throws Exception {
        ArticleMapper mapper = mock(ArticleMapper.class);
        RetrievalService retrieval = mock(RetrievalService.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        CountDownLatch started = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        when(retrieval.rank(anyString(), anyList())).thenAnswer(invocation -> {
            started.countDown();
            try { new CountDownLatch(1).await(5, TimeUnit.SECONDS); }
            catch (InterruptedException expected) { interrupted.countDown(); throw expected; }
            return List.of();
        });
        AiService service = new AiService(mapper, retrieval, new ObjectMapper(), "key", "http://localhost", "test", 600);
        var mvc = MockMvcBuilders.standaloneSetup(new AiController(service, mock(SiteAssistantPlanner.class))).build();
        var result = mvc.perform(post("/api/ai/chat/stream").contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"question\"}]}")).andReturn();
        assertTrue(started.await(2, TimeUnit.SECONDS));
        var context = (org.springframework.mock.web.MockAsyncContext) result.getRequest().getAsyncContext();
        var asyncEvent = new jakarta.servlet.AsyncEvent(context, new java.io.IOException("disconnected"));
        for (var listener : context.getListeners()) {
            switch (event) {
                case "timeout" -> listener.onTimeout(asyncEvent);
                case "error" -> listener.onError(asyncEvent);
                case "completion" -> listener.onComplete(asyncEvent);
            }
        }
        assertTrue(interrupted.await(2, TimeUnit.SECONDS), event + " must interrupt retrieval worker");
    }
    @Test void retrievingEventIsDeliveredWhileRetrievalIsStillBlockedThenMetadataPrecedesAnswer() throws Exception {
        ArticleMapper mapper = mock(ArticleMapper.class);
        RetrievalService retrieval = mock(RetrievalService.class);
        Article article = new Article(); article.slug = "article"; article.title = "Title"; article.content = "Actual excerpt"; article.published = true;
        when(mapper.selectList(any())).thenReturn(List.of(article));
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        when(retrieval.rank(anyString(), anyList())).thenAnswer(invocation -> {
            started.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); return List.of(new RetrievalService.Match(article, 90, "snippet"));
        });
        AiService service = new AiService(mapper, retrieval, new ObjectMapper(), "key", "http://localhost", "test", 600) {
            @Override public void streamChat(Prepared prepared, java.util.function.Consumer<String> delta, StreamCancellation cancellation) { delta.accept("Answer"); }
        };
        var mvc = MockMvcBuilders.standaloneSetup(new AiController(service, mock(SiteAssistantPlanner.class))).build();
        var result = mvc.perform(post("/api/ai/chat/stream").contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"question\"}]}")).andReturn();
        try {
            assertTrue(result.getRequest().isAsyncStarted());
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertTrue(result.getResponse().getContentAsString().contains("retrieving"));
            assertFalse(result.getResponse().getContentAsString().contains("generating"));
        } finally { release.countDown(); }
        result.getAsyncResult(5000);
        String events = mvc.perform(asyncDispatch(result)).andReturn().getResponse().getContentAsString();
        assertTrue(events.indexOf("retrieving") < events.indexOf("event:meta"));
        assertTrue(events.indexOf("Actual excerpt") < events.indexOf("generating"));
        assertTrue(events.indexOf("generating") < events.indexOf("Answer"));
        assertTrue(events.contains("event:done"));
    }
}
