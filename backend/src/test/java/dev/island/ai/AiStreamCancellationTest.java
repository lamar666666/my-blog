package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AiStreamCancellationTest {
    @Test void resourcesAttachedAfterCancellationAreImmediatelyCancelledAndClosed() {
        StreamCancellation cancellation = new StreamCancellation();
        cancellation.cancel();
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        var body = new java.io.ByteArrayInputStream(new byte[0]) {
            @Override public void close() { closed.set(true); }
        };
        assertThrows(CancellationException.class, () -> cancellation.attachBody(body));
        assertTrue(closed.get());
        var worker = new FutureTask<Void>(() -> null);
        cancellation.attachWorker(worker);
        assertTrue(worker.isCancelled());
    }
    @Test void cancellingBlockedUpstreamReadClosesBodyAndInterruptsWorker() throws Exception {
        exerciseStalledRead(false);
    }
    @Test void deadlineCancelsBlockedUpstreamRead() throws Exception {
        exerciseStalledRead(true);
    }
    void exerciseStalledRead(boolean deadline) throws Exception {
        CountDownLatch sent = new CountDownLatch(1), release = new CountDownLatch(1), exited = new CountDownLatch(1);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var body = exchange.getResponseBody()) {
                body.write("data: {".getBytes(StandardCharsets.UTF_8)); body.flush(); sent.countDown();
                release.await(5, TimeUnit.SECONDS);
            } catch (Exception ignored) {}
        });
        server.start();
        var executor = Executors.newSingleThreadExecutor();
        StreamCancellation cancellation = new StreamCancellation();
        try {
            AiService service = new AiService(mock(ArticleMapper.class), mock(RetrievalService.class), new ObjectMapper(), "key", "http://127.0.0.1:" + server.getAddress().getPort(), "test", 600);
            var worker = executor.submit(() -> {
                try { service.streamChat(new AiService.Prepared(List.of(Map.of("role", "user", "content", "x")), List.of()), delta -> fail("Unexpected delta"), cancellation); }
                catch (RuntimeException expected) {} finally { exited.countDown(); }
            });
            cancellation.attachWorker(worker);
            assertTrue(sent.await(3, TimeUnit.SECONDS));
            if (deadline) cancellation.deadline(java.time.Duration.ofMillis(100)); else cancellation.cancel();
            assertTrue(exited.await(2, TimeUnit.SECONDS), "Blocked reader must terminate without waiting for upstream EOF");
            assertTrue(cancellation.isCancelled());
            assertTrue(worker.isCancelled());
        } finally { cancellation.cancel(); release.countDown(); executor.shutdownNow(); server.stop(0); }
    }
    @Test void doneMarkerFinishesWithoutWaitingForServerToCloseConnection() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var body = exchange.getResponseBody()) {
                body.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8)); body.flush(); release.await(5, TimeUnit.SECONDS);
            } catch (Exception ignored) {}
        });
        server.start();
        var executor = Executors.newSingleThreadExecutor();
        try {
            AiService service = new AiService(mock(ArticleMapper.class), mock(RetrievalService.class), new ObjectMapper(), "key", "http://127.0.0.1:" + server.getAddress().getPort(), "test", 600);
            var worker = executor.submit(() -> service.streamChat(new AiService.Prepared(List.of(), List.of()), delta -> fail("Unexpected delta")));
            worker.get(2, TimeUnit.SECONDS);
        } finally { release.countDown(); executor.shutdownNow(); server.stop(0); }
    }
}
