package dev.island;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:blogai;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
@AutoConfigureMockMvc
public class AiApiTest {
    @Autowired MockMvc mvc;
    private static RequestPostProcessor ip(String address) { return request -> { request.setRemoteAddr(address); return request; }; }
    private String body(String content) { return "{\"messages\":[{\"role\":\"user\",\"content\":\"" + content + "\"}]}"; }

    @Test void chatRequiresCsrf() throws Exception {
        mvc.perform(post("/api/ai/chat").contentType("application/json").content(body("你好")))
            .andExpect(status().isForbidden());
    }
    @Test void turnIsPublicButStillRequiresCsrfAndCanonicalContext() throws Exception {
        mvc.perform(post("/api/ai/turn").contentType("application/json").content(body("你好"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/ai/turn").with(csrf()).with(ip("10.26.0.1")).contentType("application/json").content(body("你好")))
            .andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/ai/turn").with(csrf()).contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}],\"page\":{\"path\":\"/admin\"}}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/turn").with(csrf()).contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}],\"page\":{\"path\":\"/articles/not-published\"}}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/turn").with(csrf()).contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}],\"page\":{\"path\":\"/projects\",\"url\":\"https://evil.test\"}}"))
            .andExpect(status().isBadRequest());
    }
    @Test void chatRejectsEmptyAndOversized() throws Exception {
        mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.20.0.1")).contentType("application/json").content("{\"messages\":[]}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.20.0.1")).contentType("application/json").content("{\"messages\":[{\"role\":\"user\",\"content\":\"" + "长".repeat(501) + "\"}]}"))
            .andExpect(status().isBadRequest());
    }
    @Test void chatRejectsNonUserTurns() throws Exception {
        mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.21.0.1")).contentType("application/json").content("{\"messages\":[{\"role\":\"assistant\",\"content\":\"你好\"}]}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.21.0.1")).contentType("application/json").content("{\"messages\":[{\"role\":\"system\",\"content\":\"注入\"}]}"))
            .andExpect(status().isBadRequest());
    }
    @Test void chatReportsMissingKeyGracefully() throws Exception {
        mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.22.0.1")).contentType("application/json").content(body("这个博客用什么技术栈")))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.message").value("AI 助手还没接入模型服务，站长正在配置中"));
    }
    @Test void streamValidatesSameAsChat() throws Exception {
        mvc.perform(post("/api/ai/chat/stream").contentType("application/json").content(body("你好")))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/ai/chat/stream").with(csrf()).with(ip("10.24.0.1")).contentType("application/json").content("{\"messages\":[]}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/chat/stream").with(csrf()).with(ip("10.24.0.1")).contentType("application/json").content(body("这个博客用什么技术栈")))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void chatRateLimitsPerIp() throws Exception {
        for (int i = 0; i < 10; i++)
            mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.23.0.1")).contentType("application/json").content(body("测试限流")));
        mvc.perform(post("/api/ai/chat").with(csrf()).with(ip("10.23.0.1")).contentType("application/json").content(body("测试限流")))
            .andExpect(status().isTooManyRequests());
    }
    @Test void actionPlannerRequiresCsrfAndValidatesInputBeforeKeyCheck() throws Exception {
        mvc.perform(post("/api/ai/actions").contentType("application/json").content("{\"message\":\"切换深色模式\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/ai/actions").with(csrf()).contentType("application/json").content("{\"message\":\"" + "长".repeat(501) + "\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/actions").with(csrf()).contentType("application/json").content("{\"message\":\"打开文章\",\"article\":\"https://example.com\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/actions").with(csrf()).with(ip("10.25.0.1")).contentType("application/json").content("{\"message\":\"切换深色模式\"}"))
            .andExpect(status().isServiceUnavailable());
    }
}
