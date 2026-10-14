package dev.island;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:blogrt;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
@AutoConfigureMockMvc
public class RoundtableApiTest {
    @Autowired MockMvc mvc;
    private static RequestPostProcessor ip(String address) { return request -> { request.setRemoteAddr(address); return request; }; }
    private MvcResult openStream(String topic, String address) throws Exception {
        return mvc.perform(post("/api/roundtable/stream").with(csrf()).with(ip(address)).contentType("application/json").content("{\"topic\":\"" + topic + "\"}"))
            .andExpect(request().asyncStarted()).andReturn();
    }

    @Test void rosterIsPublic() throws Exception {
        mvc.perform(get("/api/roundtable/agents"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(4)))
            .andExpect(jsonPath("$[0].id").value("beacon"))
            .andExpect(jsonPath("$[3].id").value("reef"));
    }

    @Test void streamRequiresCsrf() throws Exception {
        mvc.perform(post("/api/roundtable/stream").contentType("application/json").content("{\"topic\":\"测试\"}"))
            .andExpect(status().isForbidden());
    }

    @Test void streamValidatesTopic() throws Exception {
        mvc.perform(post("/api/roundtable/stream").with(csrf()).contentType("application/json").content("{\"topic\":\"\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/roundtable/stream").with(csrf()).contentType("application/json").content("{\"topic\":\"" + "长".repeat(201) + "\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/roundtable/stream").with(csrf()).contentType("application/json").content("{\"topic\":\"测试\",\"url\":\"https://evil.test\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test void streamEmitsErrorEventWhenModelMissing() throws Exception {
        MvcResult result = openStream("个人博客值得上微服务吗", "10.40.0.1");
        mvc.perform(asyncDispatch(result))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("event:error")))
            .andExpect(content().string(containsString("data:")));
    }

    @Test void streamRateLimitsPerAddress() throws Exception {
        for (int i = 0; i < 3; i++) mvc.perform(asyncDispatch(openStream("议题 " + i, "10.40.0.9"))).andExpect(status().isOk());
        mvc.perform(asyncDispatch(openStream("第四次", "10.40.0.9")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("event:error")))
            .andExpect(content().string(containsString("600")));
    }
}
