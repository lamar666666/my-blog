package dev.island.ai;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:graph-api;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","app.admin.password=test-password","app.minio.username=test","app.minio.password=testpassword","app.cache-enabled=false"})
@AutoConfigureMockMvc
class GraphApiTest {
    @Autowired MockMvc mvc;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Test void traceReadAndIndexRebuildRequireAdminAndMutationCsrf() throws Exception {
        mvc.perform(get("/api/admin/ai/graph/runs")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/ai/graph/runs").with(user("reader").roles("USER"))).andExpect(status().isForbidden());
        String thread=java.util.UUID.randomUUID().toString(),run=java.util.UUID.randomUUID().toString();
        jdbc.update("INSERT INTO assistant_trace(thread_id,run_id,node,kind,detail_json,created_at) VALUES(?,?,?,?,?,?)",thread,run,"RETRIEVE","RETRIEVAL","{\"sources\":[\"mysql\"]}",System.currentTimeMillis());
        mvc.perform(get("/api/admin/ai/graph/runs").with(user("admin").roles("ADMIN"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].runId").value(run));
        mvc.perform(get("/api/admin/ai/graph/runs/"+run+"/trace").with(user("admin").roles("ADMIN"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].detail.sources[0]").value("mysql"));
        mvc.perform(post("/api/admin/ai/graph/reindex").with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
    }
    String create(MockHttpSession owner) throws Exception {
        var response=mvc.perform(post("/api/ai/graph/sessions").session(owner).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(response).path("id").asText();
    }
    @Test void mutationsRequireCsrf() throws Exception {
        mvc.perform(post("/api/ai/graph/sessions")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(post("/api/admin/ai/graph/reindex").with(user("reader").roles("USER")).with(csrf()))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    @Test void sessionsArePrivateToTheirCookieOwnerAndDeleteReturns204() throws Exception {
        var owner=new MockHttpSession();var other=new MockHttpSession();String id=create(owner);
        mvc.perform(get("/api/ai/graph/sessions/"+id).session(owner)).andExpect(status().isOk());
        mvc.perform(get("/api/ai/graph/sessions/"+id).session(other)).andExpect(status().isNotFound());
        mvc.perform(post("/api/ai/graph/sessions/"+id+"/delete").session(other).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/ai/graph/sessions/"+id).session(owner)).andExpect(status().isOk());
        mvc.perform(post("/api/ai/graph/sessions/"+id+"/delete").session(owner).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/ai/graph/sessions/"+id).session(owner)).andExpect(status().isNotFound());
    }
    @Test void graphCannotPlanAgainstAdminPage() throws Exception {
        var owner=new MockHttpSession();String id=create(owner);
        String body="{\"runId\":\""+java.util.UUID.randomUUID()+"\",\"message\":\"打开后台\",\"mode\":\"auto\",\"observation\":{\"page\":{\"path\":\"/admin\"},\"candidates\":[],\"headings\":[],\"theme\":\"light\"}}";
        mvc.perform(post("/api/ai/graph/sessions/"+id+"/start").session(owner).with(csrf()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
    }
}
