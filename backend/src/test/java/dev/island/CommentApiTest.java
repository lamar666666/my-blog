package dev.island;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:blogcomment;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
@AutoConfigureMockMvc
public class CommentApiTest {
    @Autowired MockMvc mvc;
    private static RequestPostProcessor ip(String address) { return request -> { request.setRemoteAddr(address); return request; }; }

    @Test void commentRequiresCsrf() throws Exception {
        mvc.perform(post("/api/articles/building-my-island/comments").contentType("application/json")
                .content("{\"nickname\":\"路人\",\"content\":\"写得不错\"}"))
            .andExpect(status().isForbidden());
    }

    @Test void validationRejectsBadInput() throws Exception {
        mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.0.1")).contentType("application/json")
                .content("{\"nickname\":\"\",\"content\":\"x\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.0.1")).contentType("application/json")
                .content("{\"nickname\":\"路人\",\"content\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.0.1")).contentType("application/json")
                .content("{\"nickname\":\"路人\",\"content\":\"" + "长".repeat(501) + "\"}")).andExpect(status().isBadRequest());
    }

    @Test void commentAndReplyFlow() throws Exception {
        String created = mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.0.2")).contentType("application/json")
                .content("{\"nickname\":\"小明\",\"content\":\"部署那部分写得很清楚\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.nickname").value("小明"))
            .andReturn().getResponse().getContentAsString();
        long id = new tools.jackson.databind.ObjectMapper().readTree(created).get("id").asLong();
        mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.0.3")).contentType("application/json")
                .content("{\"nickname\":\"小红\",\"content\":\"同感\",\"parentId\":" + id + "}")).andExpect(status().isCreated());
        mvc.perform(get("/api/articles/building-my-island/comments"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.nickname=='小明')].replies[0].nickname").value(org.hamcrest.Matchers.hasItem("小红")));
        mvc.perform(post("/api/articles/missing-slug/comments").with(csrf()).with(ip("10.30.0.3")).contentType("application/json")
                .content("{\"nickname\":\"小红\",\"content\":\"x\"}")).andExpect(status().isNotFound());
    }

    @Test void ipRateLimitKicksIn() throws Exception {
        for (int i = 0; i < 5; i++)
            mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.9.9")).contentType("application/json")
                .content("{\"nickname\":\"路人\",\"content\":\"评论 " + i + "\"}")).andExpect(status().isCreated());
        mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.9.9")).contentType("application/json")
            .content("{\"nickname\":\"路人\",\"content\":\"第六条\"}")).andExpect(status().isTooManyRequests());
    }

    @Test void adminCanListAndDelete() throws Exception {
        mvc.perform(get("/api/admin/comments")).andExpect(status().isUnauthorized());
        String created = mvc.perform(post("/api/articles/building-my-island/comments").with(csrf()).with(ip("10.30.8.8")).contentType("application/json")
                .content("{\"nickname\":\"待删\",\"content\":\"稍后删除我\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = new tools.jackson.databind.ObjectMapper().readTree(created).get("id").asLong();
        mvc.perform(get("/api/admin/comments").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        mvc.perform(delete("/api/admin/comments/" + id).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
    }

    @Test void sitemapAndRssArePublic() throws Exception {
        mvc.perform(get("/api/sitemap.xml")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("/articles/building-my-island")));
        mvc.perform(get("/api/rss.xml")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("<rss")));
    }
}
