package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import dev.island.article.ArticleMapper;
import dev.island.comment.CommentMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class AssistantToolProtocolTest {
    @Test void nativePlanPairsMetadataWithOneActionAndCannotClaimGoalStatus() {
        var json=new ObjectMapper();var protocol=new AssistantModelProtocol(json);
        var plan=Map.of("type","function","function",Map.of("name","assistant_plan","arguments","{\"subgoals\":[{\"title\":\"切换深色\",\"tool\":\"set_theme\"}]}"));
        var action=Map.of("type","function","function",Map.of("name","set_theme","arguments","{\"theme\":\"dark\"}"));
        String envelope=protocol.structured(Map.of("tool_calls",List.of(plan,action)),true);
        var turn=new SiteAssistantPlanner(null,null,null,json).validate(envelope,List.of(),null);
        assertEquals(1,turn.subgoals().size());assertEquals("set_theme",turn.subgoals().getFirst().tool());
        assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(plan)),true));
        assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(plan,plan,action)),true));
        assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(plan,action,action)),true));
    }
    @Test void socialReplyIsOptionalAndCannotMixRetrievalActionsOrExtraNarration() {
        var json=new ObjectMapper();var planner=new SiteAssistantPlanner(null,null,null,json);
        String social="{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"conversationReply\":\"不客气！\"}";
        assertEquals("不客气！",json.readTree(json.writeValueAsString(planner.validate(social,List.of(),null))).path("conversationReply").asText());
        assertFalse(json.readTree(json.writeValueAsString(new SiteAssistantPlanner.Turn("answer",List.of(),"",List.of()))).has("conversationReply"));
        for(String bad:List.of(social.replace("\"message\":\"\"","\"message\":\"\",\"retrievalQuery\":\"检索问题\""),social.replace("\"intent\":\"answer\"","\"intent\":\"actions\""),social.replace("不客气！","操作已经完成。"),social.replace("不客气！","x".repeat(201)),social.replace("\"不客气！\"","null"),social.replace("\"message\":\"\"","\"message\":\"额外事实\"")))
            assertThrows(ResponseStatusException.class,()->planner.validate(bad,List.of(),null));
    }
    @Test void technicalQuestionCannotBeRoutedAsSocialOrReserveRetrievalContinuation() {
        var ai=mock(AiService.class);var articles=mock(ArticleMapper.class);when(articles.selectList(any())).thenReturn(List.of());
        when(ai.structuredCompletion(anyList())).thenReturn("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"conversationReply\":\"不客气！\"}");
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        assertThrows(ResponseStatusException.class,()->planner.plan(new AiController.Turn(List.of(new AiController.Message("user","谢谢，Spring Boot 是什么？")),null),"ip"));
        verify(ai,times(2)).structuredCompletion(anyList());verify(ai,never()).reserveAnswerContinuation(anyList(),anyString(),nullable(String.class));
        planner.plan(new AiController.Turn(List.of(new AiController.Message("user","谢谢！")),null),"ip");
        verify(ai,never()).reserveAnswerContinuation(anyList(),anyString(),nullable(String.class));
        assertThrows(ResponseStatusException.class,()->planner.plan(new AiController.Turn(List.of(new AiController.Message("user","你好，解释RAG原理")),null),"ip"));
        when(ai.structuredCompletion(anyList())).thenReturn("{\"intent\":\"answer\",\"actions\":[],\"message\":\"\",\"conversationReply\":\"好的，我会简洁一些。\"}");
        var feedback=planner.plan(new AiController.Turn(List.of(new AiController.Message("user","你说得太啰嗦，请简洁一点")),null),"ip");
        assertEquals("好的，我会简洁一些。",feedback.conversationReply());
        verify(ai,never()).reserveAnswerContinuation(anyList(),anyString(),nullable(String.class));
    }
    @Test void repairsMalformedPlanOnceBeforeReturningAnyActions() {
        var ai=mock(AiService.class); var articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(List.of());
        when(ai.structuredCompletion(anyList())).thenReturn("{\"intent\":\"actions\",\"actions\":[{\"type\":\"set_theme\",\"theme\":\"dark\",\"url\":\"https://evil\"}],\"message\":\"\"}",
            "{\"intent\":\"actions\",\"actions\":[{\"type\":\"set_theme\",\"theme\":\"dark\"}],\"message\":\"\"}");
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        var turn=planner.plan(new AiController.Turn(List.of(new AiController.Message("user","切换深色主题")),null),"ip");
        assertEquals(List.of(Map.of("type","set_theme","theme","dark")),turn.actions());
        verify(ai,times(2)).structuredCompletion(anyList());
        verify(ai,times(1)).validateTurnChat(anyList(),eq("ip"));
    }
    @Test void malformedRepairIsRejectedWithoutThirdAttempt() {
        var ai=mock(AiService.class); var articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(List.of());
        when(ai.structuredCompletion(anyList())).thenReturn("{}");
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        assertThrows(ResponseStatusException.class,()->planner.plan(new AiController.Turn(List.of(new AiController.Message("user","打开主页")),null),"ip"));
        verify(ai,times(2)).structuredCompletion(anyList());
    }
    @Test void upstreamFailureIsNotRetried() {
        var ai=mock(AiService.class); var articles=mock(ArticleMapper.class);
        when(articles.selectList(any())).thenReturn(List.of());
        when(ai.structuredCompletion(anyList())).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY));
        var planner=new SiteAssistantPlanner(ai,articles,mock(CommentMapper.class),new ObjectMapper());
        assertThrows(ResponseStatusException.class,()->planner.plan(new AiController.Turn(List.of(new AiController.Message("user","打开主页")),null),"ip"));
        verify(ai,times(1)).structuredCompletion(anyList());
    }
}
