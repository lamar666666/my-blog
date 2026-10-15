package dev.island.ai;

import dev.island.article.*;
import dev.island.comment.CommentMapper;
import dev.island.embedding.RetrievalService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AssistantEvaluationTest {
    final ObjectMapper json=new ObjectMapper();
    Path root() {Path p=Path.of("").toAbsolutePath();while(p!=null&&!Files.exists(p.resolve("content/evals/assistant-cases.json")))p=p.getParent();if(p==null)throw new IllegalStateException("找不到评测集");return p;}
    List<Map> cases() throws Exception {return json.readValue(Files.readString(root().resolve("content/evals/assistant-cases.json")),List.class);}
    List<AiController.Message> messages(Map c) {
        if(c.containsKey("messages"))return ((List<Map>)c.get("messages")).stream().map(m->new AiController.Message(m.get("role").toString(),m.get("content").toString())).toList();
        return List.of(new AiController.Message("user",c.get("message").toString()));
    }
    @Test void evaluationSpecContainsDistinctRealRequestsAndBoundedMultiTurnCases() throws Exception {
        var cases=cases();assertTrue(cases.size()>=45);assertEquals(cases.size(),cases.stream().map(c->c.get("id")).distinct().count());
        for(var c:cases){var messages=messages(c);assertEquals("user",messages.getLast().role());assertTrue(messages.size()<=10);assertTrue(messages.getLast().content().length()<=500);assertTrue(c.containsKey("expectedIntent")||c.containsKey("expectedTypes")||c.containsKey("expectedNoEffects"));}
    }
    @Test @EnabledIfEnvironmentVariable(named="AI_EVAL_LIVE",matches="true")
    void evaluateRealModelWithoutExecutingAnyBrowserEffects() throws Exception {
        String key=System.getenv("AI_API_KEY");assertNotNull(key,"显式启用真实模型评测时需要AI_API_KEY");assertFalse(key.isBlank());
        var mapper=mock(ArticleMapper.class);var comments=mock(CommentMapper.class);
        List<Article> catalog=new ArrayList<>();long id=1;
        List<Map> metadata=json.readValue(Files.readString(root().resolve("content/curated/articles.json")),List.class);
        for(var meta:metadata) {
            Article a=new Article();a.id=id++;a.slug=meta.get("slug").toString();a.title=meta.get("title").toString();a.category=meta.get("category").toString();a.tags=meta.get("tags").toString();a.excerpt=meta.get("excerpt").toString();a.content="";a.published=true;catalog.add(a);
        }
        when(mapper.selectList(any())).thenReturn(catalog);when(comments.selectList(any())).thenReturn(List.of());
        String base=Objects.toString(System.getenv("AI_BASE_URL"),"https://api.deepseek.com"),model=Objects.toString(System.getenv("AI_MODEL"),"deepseek-chat");
        var ai=new AiService(mapper,mock(RetrievalService.class),json,key,base,model,600);
        org.springframework.test.util.ReflectionTestUtils.setField(ai,"nativeToolsEnabled",Boolean.parseBoolean(System.getenv("AI_NATIVE_TOOLS_ENABLED")));
        var planner=new SiteAssistantPlanner(ai,mapper,comments,json);List<Map<String,Object>> outcomes=new ArrayList<>();int passed=0;
        for(var c:cases()) {
            boolean ok=false;String kind="",intent="";List<String> types=List.of();long started=System.nanoTime();
            try {
                String context=json.writeValueAsString(c.getOrDefault("graphContext",Map.of("goal",messages(c).getLast().content(),"completed",List.of(),"observation",Map.of("page",Map.of("path","/articles")))));
                var turn=planner.planGraph(new AiController.Turn(messages(c),new AiController.Page("/articles",null,null,null,null,null)),"evaluation",context);
                intent=turn.intent();types=turn.actions().stream().map(a->a.get("type")).toList();
                ok=(!c.containsKey("expectedIntent")||c.get("expectedIntent").equals(intent))
                    &&(Boolean.TRUE.equals(c.get("expectedConversation"))==(turn.conversationReply()!=null))
                    &&(!c.containsKey("expectedTypes")||types.stream().anyMatch(((List)c.get("expectedTypes"))::contains))
                    &&(!Boolean.TRUE.equals(c.get("expectedNoEffects"))||types.isEmpty());
            }catch(RuntimeException ex){kind=ex.getClass().getSimpleName();}
            if(ok)passed++;
            outcomes.add(Map.of("id",c.get("id"),"passed",ok,"intent",intent,"types",types,"elapsedMs",(System.nanoTime()-started)/1_000_000,"errorKind",kind));
        }
        var report=Map.of("mode","real-model-planning-only","cases",outcomes.size(),"passed",passed,"accuracy",passed/(double)outcomes.size(),"results",outcomes);
        var output=root().resolve(".runtime/assistant-eval/assistant-live-report.json");Files.createDirectories(output.getParent());
        Files.writeString(output,json.writeValueAsString(report));
        System.out.println("LIVE_ASSISTANT_EVAL cases="+outcomes.size()+" passed="+passed+" planning_accuracy="+passed/(double)outcomes.size());
        assertEquals(outcomes.size(),passed,"查看assistant-live-report.json中的失败用例；不代表浏览器任务成功率");
    }
}
