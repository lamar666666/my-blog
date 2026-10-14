package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import java.util.List;
import org.junit.jupiter.api.Test;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import tools.jackson.databind.ObjectMapper;
import org.springframework.web.server.ResponseStatusException;

class AiQuotaServiceTest {
    private AiService service(String key) {
        return new AiService(mock(ArticleMapper.class), mock(RetrievalService.class), new ObjectMapper(), key, "http://localhost", "test", 600);
    }
    private final List<AiController.Message> messages = List.of(new AiController.Message("user", "question"));
    @Test void defaultAllowsThirtyQuestionsThenReturnsExactRetryDelay() {
        var service = service("key");
        for (int i=0;i<30;i++) assertDoesNotThrow(() -> service.validateTurnChat(messages,"visitor"));
        var denial=assertThrows(ResponseStatusException.class,()->service.validateTurnChat(messages,"visitor"));
        assertEquals(429,denial.getStatusCode().value());
        assertEquals("300",denial.getHeaders().getFirst("Retry-After"));
        assertTrue(denial.getReason().contains("300 秒"));
    }
    @Test void unconfiguredModelNeverConsumesAllowance() {
        var service=service("");
        for(int i=0;i<40;i++) {
            var failure=assertThrows(ResponseStatusException.class,()->service.validateTurnChat(messages,"visitor"));
            assertEquals(503,failure.getStatusCode().value());
        }
    }
    @Test void automaticAnswerContinuationOnlyCountsOnceAndCannotBeReplayed() {
        var service=service("key");
        for(int i=0;i<30;i++) {
            service.validateTurnChat(messages,"visitor");
            service.reserveAnswerContinuation(messages,"visitor");
            assertDoesNotThrow(()->service.validateChat(messages,"visitor"));
        }
        assertEquals(429,assertThrows(ResponseStatusException.class,()->service.validateChat(messages,"visitor")).getStatusCode().value());
        assertDoesNotThrow(()->service.validateTurnChat(messages,"another visitor"));
    }
}
