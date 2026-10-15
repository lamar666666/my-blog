package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.comment.CommentMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class SiteAssistantPlannerTest {
    @Test void initialGoalAllowsNavigationPrerequisiteButRejectsUnrelatedEffect() {
        var ai=mock(AiService.class);var mapper=mock(ArticleMapper.class);when(mapper.selectList(any())).thenReturn(List.of());
        var p=new SiteAssistantPlanner(ai,mapper,mock(CommentMapper.class),new ObjectMapper());
        var input=new AiController.Turn(List.of(new AiController.Message("user","打开页面后复制文章链接")),null);
        String prefix="{\"intent\":\"actions\",\"actions\":[";
        String suffix="],\"message\":\"\",\"subgoals\":[{\"title\":\"复制文章链接\",\"tool\":\"copy_article_link\"}]}";
        when(ai.structuredCompletion(any())).thenReturn(prefix+"{\"type\":\"open_page\",\"path\":\"/articles\"}"+suffix);
        assertEquals("open_page",p.planGraph(input,"ip","{\"steps\":0,\"decisions\":0}").actions().getFirst().get("type"));
        reset(ai);when(ai.structuredCompletion(any())).thenReturn(prefix+"{\"type\":\"set_theme\",\"theme\":\"dark\"}"+suffix);
        assertThrows(ResponseStatusException.class,()->p.planGraph(input,"ip","{\"steps\":0,\"decisions\":0}"));
        verify(ai,times(2)).structuredCompletion(any());
    }
    @Test void firstGraphActionRequiresPlanAndRepairsJsonAndNativeOnce() {
        var json=new ObjectMapper();
        String raw="{\"intent\":\"actions\",\"actions\":[{\"type\":\"set_theme\",\"theme\":\"dark\"}],\"message\":\"\"}";
        var nativeCall=Map.of("tool_calls",List.of(Map.of("type","function","function",Map.of("name","set_theme","arguments","{\"theme\":\"dark\"}"))));
        for(String missing:List.of(raw,new AssistantModelProtocol(json).structured(nativeCall,true))) {
            var ai=mock(AiService.class);var mapper=mock(ArticleMapper.class);when(mapper.selectList(any())).thenReturn(List.of());
            String planned=raw.substring(0,raw.length()-1)+",\"subgoals\":[{\"title\":\"切换深色\",\"tool\":\"set_theme\"}]}";
            when(ai.structuredCompletion(any())).thenReturn(missing,planned);
            var p=new SiteAssistantPlanner(ai,mapper,mock(CommentMapper.class),json);
            var input=new AiController.Turn(List.of(new AiController.Message("user","切换深色")),null);
            assertEquals(1,p.planGraph(input,"ip","{\"steps\":0,\"decisions\":0}").subgoals().size());
            verify(ai,times(2)).structuredCompletion(any());
            reset(ai);when(ai.structuredCompletion(any())).thenReturn(missing);
            assertThrows(ResponseStatusException.class,()->p.planGraph(input,"ip","{\"steps\":0,\"decisions\":0}"));
            verify(ai,times(2)).structuredCompletion(any());
            reset(ai);when(ai.structuredCompletion(any())).thenReturn(missing);
            assertTrue(p.planGraph(input,"ip","{\"steps\":1,\"decisions\":1}").subgoals().isEmpty());
            verify(ai,times(1)).structuredCompletion(any());
            assertTrue(p.plan(input,"ip").subgoals().isEmpty());
        }
    }
    @Test void acceptsBoundedToolSubgoalsButRejectsModelOwnedCompletion() {
        var p=new SiteAssistantPlanner(mock(AiService.class),mock(ArticleMapper.class),mock(CommentMapper.class),new ObjectMapper());
        String raw="{\"intent\":\"actions\",\"actions\":[{\"type\":\"search\",\"query\":\"topic\"}],\"message\":\"\",\"subgoals\":[{\"title\":\"搜索文章\",\"tool\":\"search\"},{\"title\":\"复制链接\",\"tool\":\"copy_article_link\"}]}";
        assertDoesNotThrow(()->p.validate(raw,List.of(),null));
        assertThrows(ResponseStatusException.class,()->p.validate(raw.replace("[{\"type\":\"search\",\"query\":\"topic\"}]","[]"),List.of(),null));
        assertThrows(ResponseStatusException.class,()->p.validate(raw.replace("\"tool\":\"search\"","\"tool\":\"search\",\"status\":\"COMPLETED\""),List.of(),null));
        assertThrows(ResponseStatusException.class,()->p.validate(raw.replace("copy_article_link","arbitrary_tool"),List.of(),null));
    }
    @Test void explicitSearchRoutesAnyTopicWithoutBeingReinterpretedAsAnExplanation() {
        var ai=mock(AiService.class);var mapper=mock(ArticleMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        var p=new SiteAssistantPlanner(ai,mapper,mock(CommentMapper.class),new ObjectMapper());
        for(String query:List.of("vue","Java 线程池","RAG 检索实践")) {
            var turn=p.planGraph(new AiController.Turn(List.of(new AiController.Message("user","帮我搜索 "+query)),null),"ip","{\"steps\":0,\"completed\":[]}");
            assertEquals("actions",turn.intent());assertEquals(List.of(Map.of("type","search","query",query)),turn.actions());
        }
        verify(ai,never()).structuredCompletion(any());
    }
    @Test void searchingFollowupAfterReceiptAndSearchConceptQuestionsRemainModelPlanned() {
        var ai=mock(AiService.class);var mapper=mock(ArticleMapper.class);when(mapper.selectList(any())).thenReturn(List.of());
        when(ai.structuredCompletion(any())).thenReturn("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"retrievalQuery\":\"搜索算法\"}");
        var p=new SiteAssistantPlanner(ai,mapper,mock(CommentMapper.class),new ObjectMapper());
        for(String text:List.of("搜索算法是什么","搜索 Vue，然后打开第一篇","如何搜索 Vue"))
            assertEquals("answer",p.planGraph(new AiController.Turn(List.of(new AiController.Message("user",text)),null),"ip","{\"steps\":0,\"completed\":[]}").intent());
        p.planGraph(new AiController.Turn(List.of(new AiController.Message("user","搜索 vue")),null),"ip","{\"steps\":1,\"completed\":[{}]}");
        verify(ai,times(4)).structuredCompletion(any());
    }
    final SiteAssistantPlanner planner = new SiteAssistantPlanner(mock(AiService.class), mock(ArticleMapper.class), mock(CommentMapper.class), new ObjectMapper());
    Article article(String slug, boolean published) {
        Article a = new Article(); a.id=1L; a.slug=slug; a.title="Title "+slug;a.content="Body "+slug;a.excerpt="Summary";a.published=published; a.category="AI"; a.tags="Java, RAG"; return a;
    }
    final List<Article> catalog=List.of(article("known",true),article("draft",false));
    @Test void resolvedArticleChoiceDoesNotRepeatModelClarification() {
        AiService ai=mock(AiService.class); ArticleMapper articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(catalog);
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        var turn=planner.plan(new AiController.Turn(List.of(new AiController.Message("user","打开文章 known")),null),"ip");
        assertEquals("actions",turn.intent());assertEquals("known",turn.actions().get(0).get("slug"));
        verify(ai,never()).structuredCompletion(anyList());
        var hidden=planner.plan(new AiController.Turn(List.of(new AiController.Message("user","打开文章 draft")),null),"ip");
        assertEquals("clarify",hidden.intent());assertTrue(hidden.actions().isEmpty());
    }
    @Test void answerQueryIsInternalBoundedDataAndCannotCarryActions() {
        AiService ai=mock(AiService.class);ArticleMapper articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(catalog);
        String raw="{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"retrievalQuery\":\"线程池核心线程和最大线程的区别\"}";
        when(ai.structuredCompletion(anyList())).thenReturn(raw);
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        var messages=List.of(new AiController.Message("user","那两者的区别呢"));
        assertEquals("answer",planner.plan(new AiController.Turn(messages,null),"visitor").intent());
        verify(ai).reserveAnswerContinuation(messages,"visitor","线程池核心线程和最大线程的区别");
        assertThrows(ResponseStatusException.class,()->planner.validate(raw.replace("\"answer\"","\"actions\""),catalog,null));
        assertThrows(ResponseStatusException.class,()->planner.validate(raw.replace("线程池核心线程和最大线程的区别","x".repeat(501)),catalog,null));
    }
    @Test void repeatedArticleQuestionGetsConcretePublishedChoices() {
        AiService ai=mock(AiService.class); ArticleMapper articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(catalog);
        when(ai.structuredCompletion(anyList())).thenReturn("{\"intent\":\"clarify\",\"actions\":[],\"message\":\"你希望打开哪篇Java文章？\"}");
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        var messages=List.of(new AiController.Message("user","找Java文章"),new AiController.Message("assistant","你希望打开哪篇Java文章？"),new AiController.Message("user","第一篇"));
        var turn=planner.plan(new AiController.Turn(messages,null),"ip");
        assertNotEquals("你希望打开哪篇Java文章？",turn.message());
        assertEquals(List.of("打开文章 known"),turn.options().stream().map(o->o.get("send")).toList());
    }
    String reply(String intent,String actions) { return "{\"intent\":\""+intent+"\",\"actions\":"+actions+",\"message\":\"继续\"}"; }
    @Test void clarificationCannotCarryEffects() {
        assertEquals("answer",planner.validate(reply("answer","[]"),catalog,null).intent());
        assertEquals("answer",planner.validate("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\"}",catalog,null).intent());
        assertEquals("clarify",planner.validate(reply("clarify","[]"),catalog,null).intent());
        assertThrows(ResponseStatusException.class,()->planner.validate(reply("clarify","[{\"type\":\"set_theme\",\"theme\":\"dark\"}]"),catalog,null));
        assertThrows(ResponseStatusException.class,()->planner.validate(reply("answer","[{\"type\":\"set_theme\",\"theme\":\"dark\"}]"),catalog,null));
    }
    @Test void clarifyMayCarryChoiceButtons() {
        String ok="{\"intent\":\"clarify\",\"actions\":[],\"message\":\"想做哪个？\",\"options\":[{\"label\":\"筛 AI\",\"send\":\"筛选 AI 分类的文章\"},{\"label\":\"打开岛图\",\"send\":\"打开岛图\"}]}";
        var turn=planner.validate(ok,catalog,null);
        assertEquals(2,turn.options().size());
        assertEquals("筛 AI",turn.options().get(0).get("label"));
        assertEquals("筛选 AI 分类的文章",turn.options().get(0).get("send"));
        assertTrue(planner.validate("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"options\":[]}",catalog,null).options().isEmpty());
        assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"options\":[{\"label\":\"x\",\"send\":\"y\"}]}",catalog,null));
        assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":\"clarify\",\"actions\":[],\"message\":\"?\",\"options\":[{\"label\":\"x\"}]}",catalog,null));
        assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":\"clarify\",\"actions\":[],\"message\":\"?\",\"options\":[{\"label\":\"x\",\"send\":\"y\",\"url\":\"e\"}]}",catalog,null));
        String five="[{\"label\":\"a\",\"send\":\"a\"},{\"label\":\"b\",\"send\":\"b\"},{\"label\":\"c\",\"send\":\"c\"},{\"label\":\"d\",\"send\":\"d\"},{\"label\":\"e\",\"send\":\"e\"}]";
        assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":\"clarify\",\"actions\":[],\"message\":\"?\",\"options\":"+five+"}",catalog,null));
    }
    @Test void emptyActionMessageIsSafeButClarificationRequiresAQuestion() {
        String raw="{\"intent\":\"actions\",\"actions\":[{\"type\":\"browse_articles\",\"category\":\"AI\",\"tag\":\"RAG\"}],\"message\":\"\"}";
        var turn=planner.validate(raw,catalog,null);
        assertEquals("",turn.message());assertEquals("browse_articles",turn.actions().get(0).get("type"));
        assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":\"clarify\",\"actions\":[],\"message\":\"\"}",catalog,null));
        assertThrows(ResponseStatusException.class,()->planner.validate(raw.replace("\"RAG\"","42"),catalog,null));
    }
    @Test void envelopeFailureDiagnosticsDistinguishIntentAndMessage() {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(SiteAssistantPlanner.class);
        var appender=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();appender.start();logger.addAppender(appender);
        try {
            assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":17,\"actions\":[],\"message\":\"private-value\"}",catalog,null));
            assertTrue(appender.list.get(0).getFormattedMessage().contains("stage=root-intent actionIndex=-1 type=none field=intent kind=number"));
            appender.list.clear();
            assertThrows(ResponseStatusException.class,()->planner.validate("{\"intent\":\"clarify\",\"actions\":[],\"message\":\"\"}",catalog,null));
            assertTrue(appender.list.get(0).getFormattedMessage().contains("stage=root-message actionIndex=-1 type=none field=message kind=blank-string"));
            assertFalse(appender.list.stream().anyMatch(e->e.getFormattedMessage().contains("private-value")));
        } finally {logger.detachAppender(appender);appender.stop();}
    }
    @Test void validatesPublicCatalogFiltersAndProjectPairs() {
        var plan=planner.validate(reply("actions","[{\"type\":\"browse_articles\",\"category\":\"AI\",\"tag\":\"RAG\",\"page\":\"2\"},{\"type\":\"open_project\",\"project\":\"lamar-pet\",\"destination\":\"download\"}]"),catalog,null);
        assertEquals(2,plan.actions().size());
        for(String action:List.of("{\"type\":\"show_comments\",\"slug\":\"draft\"}","{\"type\":\"browse_articles\",\"tag\":\"unknown\"}","{\"type\":\"browse_articles\",\"page\":2}","{\"type\":\"browse_articles\",\"page\":\"1001\"}","{\"type\":\"open_project\",\"project\":\"atlas\",\"destination\":\"download\"}","{\"type\":\"open_game\",\"game\":\"duck\",\"url\":\"https://evil\"}"))
            assertThrows(ResponseStatusException.class,()->planner.validate(reply("actions","["+action+"]"),catalog,null),action);
    }
    @Test void rejectsPrivateOrNoncanonicalPageContext() {
        for(String path:List.of("/admin","//evil","/articles/draft","/articles/known?x=1","https://example.com"))
            assertThrows(ResponseStatusException.class,()->planner.validatePage(new AiController.Page(path,null,null,null,null,null),catalog));
        planner.validatePage(new AiController.Page("/articles/known","known",null,null,null,null),catalog);
    }
    @Test void currentPublicPageAllowsItsOwnSectionWithoutNavigation() {
        var response=planner.validate(reply("actions","[{\"type\":\"scroll_to\",\"text\":\"Lamar Pet\"}]"),catalog,null,"/projects");
        assertEquals(1,response.actions().size());
    }
    @Test void siteFactsAreGroundedAndHavePageSources() {
        var projects=SiteKnowledge.sources().stream().filter(s->s.path().equals("/projects")).findFirst().orElseThrow();
        assertTrue(projects.excerpt().contains("数据保存在本机"));
        assertTrue(projects.excerpt().contains("releases/latest/download/lamar-pet.exe"));
        assertTrue(SiteKnowledge.sources().stream().anyMatch(s->s.path().equals("/about")));
    }
    @Test void modelReceivesHistoryAndPageAndAutomaticAnswerUsesOnlyOneQuotaSlot() throws Exception {
        var mapper=mock(ArticleMapper.class);when(mapper.selectList(any())).thenReturn(catalog);
        var json=new ObjectMapper();
        var sent=new java.util.concurrent.atomic.AtomicReference<String>();
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange->{
            sent.set(new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            byte[] bytes=json.writeValueAsString(java.util.Map.of("choices",List.of(java.util.Map.of("message",java.util.Map.of("content","{\"intent\":\"answer\",\"actions\":[],\"message\":\"\"}"))))).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length);try(var output=exchange.getResponseBody()){output.write(bytes);}
        });server.start();
        try {
            var ai=new AiService(mapper,mock(dev.island.embedding.RetrievalService.class),json,"key","http://127.0.0.1:"+server.getAddress().getPort(),"test",600,10,300,1000,"Asia/Shanghai");
            var real=new SiteAssistantPlanner(ai,mapper,mock(CommentMapper.class),json);
            var history=List.of(new AiController.Message("user","介绍桌面宠物"),new AiController.Message("assistant","Lamar Pet"),new AiController.Message("user","它的数据在哪"));
            var input=new AiController.Turn(history,new AiController.Page("/projects",null,null,null,null,null));
            for(int i=0;i<10;i++){assertEquals("answer",real.plan(input,"ip").intent());ai.validateChat(history,"ip");}
            var payload=json.readTree(sent.get());assertEquals("json_object",payload.path("response_format").path("type").asText());
            String prompt=payload.path("messages").path(0).path("content").asText();
            assertTrue(prompt.contains("/projects"));assertTrue(prompt.contains("cn.lamarlog.lamar-pet.sprite"));assertFalse(prompt.contains("Title draft"));
            assertEquals("Lamar Pet",payload.path("messages").path(2).path("content").asText());
            assertEquals(429,assertThrows(ResponseStatusException.class,()->real.plan(input,"ip")).getStatusCode().value());
            assertEquals(429,assertThrows(ResponseStatusException.class,()->ai.validateChat(history,"ip")).getStatusCode().value());
        } finally {server.stop(0);}
    }
    @Test void commentReplyMustBelongToPublishedArticleAndBeTopLevel() {
        var comments=mock(CommentMapper.class);var real=new SiteAssistantPlanner(mock(AiService.class),mock(ArticleMapper.class),comments,new ObjectMapper());
        var parent=new dev.island.comment.Comment();parent.id=7L;parent.articleId=1L;
        when(comments.selectById(7L)).thenReturn(parent);
        String request=reply("actions","[{\"type\":\"prepare_comment\",\"slug\":\"known\",\"content\":\"谢谢分享\",\"parentId\":\"7\"}]");
        assertEquals("7",real.validate(request,catalog,null).actions().get(0).get("parentId"));
        parent.articleId=2L;assertThrows(ResponseStatusException.class,()->real.validate(request,catalog,null));
        parent.articleId=1L;parent.parentId=3L;assertThrows(ResponseStatusException.class,()->real.validate(request,catalog,null));
        verify(comments,never()).insert(any(dev.island.comment.Comment.class));
    }
    @Test void invalidFilterLogsOnlySchemaMetadataAndKeepsStrictTypes() {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(SiteAssistantPlanner.class);
        var appender=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();appender.start();logger.addAppender(appender);
        try {
            String raw="{\"intent\":\"actions\",\"actions\":[{\"type\":\"browse_articles\",\"page\":2,\"query\":\"private-comment-marker\"}],\"message\":\"private-model-marker\"}";
            assertThrows(ResponseStatusException.class,()->planner.validate(raw,catalog,null));
            String log=appender.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).collect(java.util.stream.Collectors.joining("\n"));
            assertTrue(log.contains("stage=action-value"));assertTrue(log.contains("field=page"));assertTrue(log.contains("kind=number"));
            assertFalse(log.contains("private-comment-marker"));assertFalse(log.contains("private-model-marker"));
        } finally {logger.detachAppender(appender);appender.stop();}
    }
    @Test void browsePromptProvidesExactCatalogExamplesAndOmitsUnusedFilters() {
        var ai=mock(AiService.class);var mapper=mock(ArticleMapper.class);Article rag=article("rag-practice",true);rag.category="AI 应用";rag.title="RAG 检索实践";rag.tags="RAG, Java";
        when(mapper.selectList(any())).thenReturn(List.of(rag));
        when(ai.structuredCompletion(anyList())).thenReturn(reply("actions","[{\"type\":\"browse_articles\",\"category\":\"AI 应用\",\"tag\":\"RAG\"},{\"type\":\"open_article\",\"slug\":\"rag-practice\"}]"));
        var real=new SiteAssistantPlanner(ai,mapper,mock(CommentMapper.class),new ObjectMapper());
        var turn=real.plan(new AiController.Turn(List.of(new AiController.Message("user","筛选 AI 应用分类中带 RAG 标签的文章，再打开 RAG 检索实践那篇。")),new AiController.Page("/articles",null,null,null,null,null)),"ip");
        assertEquals(2,turn.actions().size());
        org.mockito.ArgumentCaptor<List<java.util.Map<String,Object>>> capture=org.mockito.ArgumentCaptor.forClass(List.class);verify(ai).structuredCompletion(capture.capture());
        String prompt=capture.getValue().get(0).get("content").toString();
        assertTrue(prompt.contains("未使用的可选字段必须省略"));assertTrue(prompt.contains("page 必须是 JSON 字符串"));
        assertFalse(prompt.contains("\"intent\":\"answer或actions或clarify\""));
        assertTrue(prompt.contains("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"retrievalQuery\":"));
        assertTrue(prompt.contains("{\"type\":\"browse_articles\",\"category\":\"AI 应用\",\"tag\":\"RAG\"}"));
        assertTrue(prompt.contains("{\"type\":\"open_article\",\"slug\":\"rag-practice\"}"));
        assertTrue(prompt.contains("{\"intent\":\"actions\",\"actions\":[{\"type\":\"browse_articles\",\"category\":\"AI 应用\",\"tag\":\"RAG\"},{\"type\":\"open_article\",\"slug\":\"rag-practice\"}],\"message\":\"\"}"));
        assertThrows(ResponseStatusException.class,()->real.validate(reply("actions","[{\"type\":\"browse_articles\",\"query\":\"\",\"category\":\"AI 应用\",\"tag\":\"RAG\"}]"),List.of(rag),null));
        assertThrows(ResponseStatusException.class,()->real.validate(reply("actions","[{\"type\":\"browse_articles\",\"category\":\"AI应用\",\"tag\":\"RAG\"}]"),List.of(rag),null));
    }
}
