package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class AssistantServiceTest {
    @Test void assistantIdentityUsesItsPublicCapabilitySourceWithoutDependingOnArticleMatches() {
        when(mapper.selectList(any())).thenReturn(List.of());when(retrieval.rank(anyString(),anyList())).thenReturn(List.of());
        for(String q:List.of("介绍下你自己","你是谁","你能帮我做什么","你有什么功能")) {
            var prepared=service.prepareValidated(List.of(new AiController.Message("user",q)),null,new AiController.Page("/",null,null,null,null,null));
            assertTrue(prepared.related().stream().anyMatch(s->s.slug().equals("site-assistant")),q);
            assertTrue(dev.island.ai.graph.RetrievalEvidence.check(q,prepared.related()).sufficient(),q);
        }
    }
    final ArticleMapper mapper = mock(ArticleMapper.class);
    final RetrievalService retrieval = mock(RetrievalService.class);
    final AiService service = new AiService(mapper, retrieval, new ObjectMapper(), "test", "http://localhost", "test", 600);
    Article article(String slug) {
        Article a = new Article(); a.slug = slug; a.title = "Title " + slug;
        a.content = "Body " + slug; a.excerpt = "Summary " + slug; a.published = true; return a;
    }
    @Test void shortFollowupRetrievalIncludesEarlierQuestionAndCurrentArticle() {
        Article current=article("threads");current.title="Java 线程池";
        when(mapper.selectList(any())).thenReturn(List.of(current));
        when(retrieval.rank(anyString(),anyList())).thenReturn(List.of());
        service.prepareValidated(List.of(new AiController.Message("user","线程池最大线程数是什么"),
            new AiController.Message("assistant","解释最大线程数"),new AiController.Message("user","核心线程呢")),"threads",null);
        var query=org.mockito.ArgumentCaptor.forClass(String.class);
        verify(retrieval).rank(query.capture(),anyList());
        assertTrue(query.getValue().contains("线程池最大线程数"));
        assertTrue(query.getValue().contains("核心线程呢"));
        assertTrue(query.getValue().contains("Java 线程池"));
    }
    @Test void generalFollowupUsesStandaloneQueryOnceWithoutAnotherModelRequest() {
        Article current=article("storage");
        when(mapper.selectList(any())).thenReturn(List.of(current));
        when(retrieval.rank(anyString(),anyList())).thenReturn(List.of());
        var messages=List.of(new AiController.Message("user","比较PG和ES"),
            new AiController.Message("assistant","两种架构各有取舍"),new AiController.Message("user","前者适合多大的规模"));
        service.reserveAnswerContinuation(messages,"visitor","PostgreSQL pgvector 检索规模与资源需求");
        service.prepare(messages,"visitor",null);
        verify(retrieval).rank(eq("PostgreSQL pgvector 检索规模与资源需求"),anyList());
        service.prepareValidated(messages,null,null,"visitor");
        verify(retrieval).rank(eq("比较PG和ES 前者适合多大的规模"),anyList());
    }
    @Test void keywordOnlyMatchStillSuppliesArticleContentToAnswerModel() {
        Article a=article("keyword");a.content="核心线程在没有任务时也可以保留";
        when(mapper.selectList(any())).thenReturn(List.of(a));
        when(retrieval.rank(anyString(),anyList())).thenReturn(List.of(new RetrievalService.Match(a,60,"")));
        var prepared=service.prepareValidated(List.of(new AiController.Message("user","核心线程")),null);
        assertTrue(prepared.payload().get(0).get("content").toString().contains(a.content));
        assertEquals(a.content,prepared.related().get(0).excerpt());
    }
    @Test void notesPageIncludesRealPublishedBodiesAndPublicSiteExcerpts() {
        Article note=article("note");note.category="生活随记";note.content="周末修好了桌面猫";
        Article draft=article("draft");draft.published=false;draft.content="private secret";
        when(mapper.selectList(any())).thenReturn(List.of(note,draft));
        when(retrieval.rank(anyString(),anyList())).thenReturn(List.of());
        var prepared=service.prepareValidated(List.of(new AiController.Message("user","这里记录了什么")),null,new AiController.Page("/notes",null,null,null,null,null));
        String prompt=prepared.payload().get(0).get("content").toString();
        assertTrue(prompt.contains("周末修好了桌面猫"));
        assertFalse(prompt.contains("private secret"));
        assertTrue(prepared.related().stream().anyMatch(s->s.path().equals("/notes")));
        prepared.related().forEach(source->assertTrue(prompt.contains(source.excerpt())));
    }
    @Test void pinnedSourceIsFirstAndMetadataEqualsTheSuppliedBodyExcerpts() {
        Article a = article("first"), b = article("second"), pinned = article("pinned");
        pinned.content = "p".repeat(3100);
        when(mapper.selectList(any())).thenReturn(List.of(a, b, pinned));
        when(retrieval.rank(anyString(), anyList())).thenReturn(List.of(new RetrievalService.Match(a, 90, "a-snippet"), new RetrievalService.Match(b, 80, "b-snippet")));
        var prepared = service.prepare(List.of(new AiController.Message("user", "question")), "test", "pinned");
        assertEquals(List.of("pinned", "first", "second"), prepared.related().stream().map(AiService.Related::slug).toList());
        assertEquals("p".repeat(3000) + "…", prepared.related().get(0).excerpt());
        String prompt = prepared.payload().get(0).get("content").toString();
        for (var source : prepared.related()) assertTrue(prompt.contains(source.excerpt()));
        assertFalse(prompt.contains("Body second"));
    }
    @Test void validatesOnlyPublishedNavigationAndOrderedHeadingContext() {
        var catalog = List.of(article("known"));
        var plan = service.validateActions("{\"actions\":[{\"type\":\"open_article\",\"slug\":\"known\"},{\"type\":\"locate_heading\",\"text\":\"Setup\"},{\"type\":\"set_theme\",\"theme\":\"dark\"}],\"message\":\"Ready\"}", catalog, null);
        assertEquals(3, plan.actions().size());
        assertEquals("known", plan.actions().get(0).get("slug"));
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[{\"type\":\"open_article\",\"slug\":\"draft\"}],\"message\":\"x\"}", catalog, null));
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[{\"type\":\"locate_heading\",\"text\":\"Setup\"}],\"message\":\"x\"}", catalog, null));
        assertEquals(1, service.validateActions("{\"actions\":[{\"type\":\"locate_heading\",\"text\":\"Setup\"}],\"message\":\"x\"}", catalog, "known").actions().size());
        var page = service.validateActions("{\"actions\":[{\"type\":\"open_page\",\"path\":\"/atlas\"}],\"message\":\"x\"}", catalog, null);
        assertEquals("/atlas", page.actions().get(0).get("path"));
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[{\"type\":\"open_page\",\"path\":\"/admin\"}],\"message\":\"x\"}", catalog, null));
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[{\"type\":\"open_page\",\"path\":\"//evil.test\"}],\"message\":\"x\"}", catalog, null));
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[{\"type\":\"open_page\",\"path\":\"/atlas\"},{\"type\":\"locate_heading\",\"text\":\"Setup\"}],\"message\":\"x\"}", catalog, "known"));
    }
    @Test void rejectsUnsafeCommandsUnknownFieldsAndExcessivePlans() {
        var catalog = List.of(article("known"));
        for (String action : List.of("{\"type\":\"javascript\",\"code\":\"alert(1)\"}", "{\"type\":\"open_article\",\"slug\":\"https://evil.test\"}", "{\"type\":\"search\",\"query\":\"ok\",\"url\":\"https://evil.test\"}", "{\"type\":\"set_theme\",\"theme\":\"auto\"}", "{\"type\":\"search\",\"query\":\"\"}", "{\"type\":\"search\",\"query\":\"" + "x".repeat(201) + "\"}")) {
            assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[" + action + "],\"message\":\"x\"}", catalog, null), action);
        }
        String action = "{\"type\":\"search\",\"query\":\"ok\"}";
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[" + String.join(",", java.util.Collections.nCopies(5, action)) + "],\"message\":\"x\"}", catalog, null));
        assertThrows(ResponseStatusException.class, () -> service.validateActions("{\"actions\":[],\"message\":\"x\",\"script\":\"x\"}", catalog, null));
    }
    @Test void plannerUsesStructuredModelResponseAndSharesChatRateLimit() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var requestBody = new java.util.concurrent.atomic.AtomicReference<String>();
        ObjectMapper json = new ObjectMapper();
        server.createContext("/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            String plan = "{\"actions\":[{\"type\":\"open_article\",\"slug\":\"known\"}],\"message\":\"打开文章\"}";
            byte[] response = json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", plan))))).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) { output.write(response); }
        });
        server.start();
        try {
            when(mapper.selectList(any())).thenReturn(List.of(article("known")));
            AiService planner = new AiService(mapper, retrieval, json, "key", "http://127.0.0.1:" + server.getAddress().getPort(), "test", 600, 10, 300, 1000, "Asia/Shanghai");
            var plan = planner.planActions("打开文章", "ip", null);
            assertEquals("known", plan.actions().get(0).get("slug"));
            var sent = json.readTree(requestBody.get());
            assertEquals("json_object", sent.path("response_format").path("type").asText());
            assertTrue(sent.path("messages").path(0).path("content").asText().contains("known"));
            for (int i = 0; i < 9; i++) planner.validateChat(List.of(new AiController.Message("user", "x")), "ip");
            var failure = assertThrows(ResponseStatusException.class, () -> planner.planActions("切换主题", "ip", null));
            assertEquals(429, failure.getStatusCode().value());
        } finally { server.stop(0); }
    }
}
