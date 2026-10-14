package dev.island;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.filter.ForwardedHeaderFilter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import dev.island.ai.AiService;
import dev.island.ai.AiController;
import dev.island.ai.SiteAssistantPlanner;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import tools.jackson.databind.ObjectMapper;

class AiQuotaHttpTest {
    @Test void apiAndStreamExposeQuotaRetryHeaderAndProxyVisitorsHaveSeparateAllowance() throws Exception {
        var service=new AiService(mock(ArticleMapper.class),mock(RetrievalService.class),new ObjectMapper(),"key","http://localhost","test",600,1,300,10,"Asia/Shanghai");
        service.validateTurnChat(List.of(new AiController.Message("user","question")),"203.0.113.1");
        var mvc=MockMvcBuilders.standaloneSetup(new AiController(service,mock(SiteAssistantPlanner.class)))
            .setControllerAdvice(new ApiErrors()).addFilters(new ForwardedHeaderFilter()).build();
        for(var path:List.of("/api/ai/chat","/api/ai/chat/stream")) {
            mvc.perform(post(path).header("X-Forwarded-For","203.0.113.1").header("X-Forwarded-Proto","https")
                .contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"question\"}]}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","300"))
                .andExpect(jsonPath("$.message").value("问得太频繁了，请在 300 秒后再试"));
        }
        assertDoesNotThrow(()->service.validateTurnChat(List.of(new AiController.Message("user","question")),"203.0.113.2"));
    }
}
