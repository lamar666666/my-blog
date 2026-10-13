package dev.island;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:blogstats;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
@AutoConfigureMockMvc
public class StatsApiTest {
    @Autowired MockMvc mvc;

    @Test void trackRequiresCsrf() throws Exception {
        mvc.perform(post("/api/track").contentType("application/json").content("{\"path\":\"/articles\"}"))
            .andExpect(status().isForbidden());
    }
    @Test void trackAcceptsPageViews() throws Exception {
        mvc.perform(post("/api/track").with(csrf()).contentType("application/json").content("{\"path\":\"/articles\"}"))
            .andExpect(status().isNoContent());
        mvc.perform(post("/api/track").with(csrf()).contentType("application/json").content("{\"path\":\"/articles/vue-reactivity\"}"))
            .andExpect(status().isNoContent());
    }
    @Test void trackRejectsBadInput() throws Exception {
        mvc.perform(post("/api/track").with(csrf()).contentType("application/json").content("{\"path\":\"\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/track").with(csrf()).contentType("application/json").content("{\"path\":\"" + "x".repeat(300) + "\"}"))
            .andExpect(status().isBadRequest());
    }
    @Test void dashboardRequiresAdmin() throws Exception {
        mvc.perform(get("/api/admin/stats")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/stats").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.daily").isArray())
            .andExpect(jsonPath("$.top").isArray());
    }
}
