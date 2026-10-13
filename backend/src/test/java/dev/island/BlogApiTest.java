package dev.island;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:blog;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=",  "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
@AutoConfigureMockMvc
class BlogApiTest {
    @Autowired MockMvc mvc;
    @Test void publicCanReadSeedArticles() throws Exception {
        mvc.perform(get("/api/articles")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].title").isNotEmpty());
    }
    @Test void anonymousCannotReadAdminData() throws Exception {
        mvc.perform(get("/api/admin/articles")).andExpect(status().isUnauthorized());
    }
    @Test void writesRequireCsrf() throws Exception {
        mvc.perform(post("/api/admin/articles").with(user("admin").roles("ADMIN")).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
    }
    @Test void draftsStayPrivateAndCanBePublished() throws Exception {
        String body = """
            {"title":"私密测试文章","slug":"private-test","excerpt":"仅管理员可见","content":"# 正文","category":"工程实践","tags":"Java","cover":"","published":false,"featured":false}
            """;
        String response = mvc.perform(post("/api/admin/articles").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/articles/private-test")).andExpect(status().isNotFound());
        var id = new tools.jackson.databind.ObjectMapper().readTree(response).get("id").asLong();
        mvc.perform(put("/api/admin/articles/" + id).with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(body.replace("\"published\":false", "\"published\":true")))
            .andExpect(status().isOk());
        mvc.perform(get("/api/articles/private-test")).andExpect(status().isOk());
        mvc.perform(delete("/api/admin/articles/" + id).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
    }
    @Test void searchMatchesTitleAndEmptySearchHasNoResults() throws Exception {
        mvc.perform(get("/api/articles").param("q", "Vue")).andExpect(status().isOk()).andExpect(jsonPath("$.items[*].title").value(org.hamcrest.Matchers.hasItem("Vue 的优雅，藏在细节里")));
        mvc.perform(get("/api/articles").param("q", "不存在的关键词xyz")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }
    @Test void badInputIsRejected() throws Exception {
        mvc.perform(post("/api/admin/articles").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
    }
    @Test void missingArticleReturns404() throws Exception {
        mvc.perform(get("/api/articles/missing")).andExpect(status().isNotFound());
    }
    @Test void realLoginCreatesAnAuthenticatedSession() throws Exception {
        var csrfResponse = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var token = new tools.jackson.databind.ObjectMapper().readTree(csrfResponse.getResponse().getContentAsString()).get("token").asText();
        var session = (org.springframework.mock.web.MockHttpSession) csrfResponse.getRequest().getSession();
        var loginResponse = mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", token).contentType("application/json").content("{\"username\":\"admin\",\"password\":\"test-password\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authenticated").value(true)).andReturn();
        mvc.perform(get("/api/admin/articles").session((org.springframework.mock.web.MockHttpSession)loginResponse.getRequest().getSession())).andExpect(status().isOk());
    }
    @Test void wrongPasswordCannotLogIn() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content("{\"username\":\"admin\",\"password\":\"wrong-password\"}"))
            .andExpect(status().isUnauthorized());
    }
    @Test void anonymousWriteIsRejectedEvenWithCsrf() throws Exception {
        mvc.perform(post("/api/admin/articles").with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isUnauthorized());
    }
    @Test void executableUploadIsRejected() throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "cover.svg", "image/svg+xml", "<svg><script>alert(1)</script></svg>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/admin/images").file(file).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isBadRequest());
    }
    @Test void bcryptByteLimitReturnsUsefulError() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content("{\"username\":\"admin\",\"password\":\"" + "密".repeat(30) + "\"}"))
            .andExpect(status().isBadRequest());
    }
    @Test void featuredQueryOnlyReturnsFeaturedArticles() throws Exception {
        mvc.perform(get("/api/articles").param("featured", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].slug").value("building-my-island"))
            .andExpect(jsonPath("$.items[*].featured").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))));
    }
    @Test void malformedWebpDoesNotReachStorage() throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "broken.webp", "image/webp", "RIFF0000WEBPX".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        mvc.perform(multipart("/api/admin/images").file(file).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isBadRequest());
    }
    @Test void relatedArticlesExcludeSelfAndStayPublic() throws Exception {
        mvc.perform(get("/api/articles/building-my-island/related"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(3)))
            .andExpect(jsonPath("$[*].slug").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("building-my-island"))))
            .andExpect(jsonPath("$[*].content").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(""))));
        mvc.perform(get("/api/articles/missing-slug/related")).andExpect(status().isNotFound());
    }
    @Test void listReportsReadingTimeBasedOnFullArticleContent() throws Exception {
        var json = new tools.jackson.databind.ObjectMapper();
        var input = java.util.Map.of("title", "阅读时长测试文章", "slug", "duration-test", "excerpt", "很短的摘要", "content", "正文".repeat(1201), "category", "工程实践", "tags", "", "cover", "", "published", true, "featured", false);
        var created = mvc.perform(post("/api/admin/articles").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(json.writeValueAsString(input)))
            .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        try {
            mvc.perform(get("/api/articles/duration-test")).andExpect(status().isOk()).andExpect(jsonPath("$.readingMinutes").value(7));
            mvc.perform(get("/api/articles").param("q", "阅读时长测试文章"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].readingMinutes").value(7)).andExpect(jsonPath("$.items[0].content").value(""));
        } finally {
            mvc.perform(delete("/api/admin/articles/" + id).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        }
    }
    @Test void fullTextSearchReturnsContentSnippet() throws Exception {
        var json = new tools.jackson.databind.ObjectMapper();
        var input = java.util.Map.of("title", "普通标题", "slug", "fulltext-test", "excerpt", "普通摘要", "content", "这里讲一些实现细节，关键词 uniquezebra 出现在正文深处，标题和摘要都不含它。", "category", "工程实践", "tags", "", "cover", "", "published", true, "featured", false);
        var created = mvc.perform(post("/api/admin/articles").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(json.writeValueAsString(input)))
            .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        try {
            mvc.perform(get("/api/articles").param("q", "uniquezebra"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].snippet").value(org.hamcrest.Matchers.containsString("uniquezebra")));
        } finally {
            mvc.perform(delete("/api/admin/articles/" + id).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        }
    }
}
