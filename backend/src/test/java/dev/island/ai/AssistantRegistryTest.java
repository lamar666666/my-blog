package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AssistantRegistryTest {
    private final ObjectMapper json=new ObjectMapper();
    @Test void registryExposesStrictNativeSchemasAndNoAutomaticReplay() {
        assertEquals(13,AssistantToolRegistry.all().size());
        for(var tool:AssistantToolRegistry.all()) {
            var schema=tool.parameters();
            assertEquals(false,schema.get("additionalProperties"));
            assertTrue(tool.allowed().containsAll(tool.required()));
            assertEquals("never",tool.replayPolicy());
            assertFalse(tool.description().isBlank());
            Map<?,?> props=(Map<?,?>)schema.get("properties");
            assertEquals(tool.allowed().stream().filter(k->!k.equals("type")).collect(java.util.stream.Collectors.toSet()),props.keySet());
            props.values().forEach(v->assertEquals("string",((Map<?,?>)v).get("type")));
        }
        assertThrows(IllegalArgumentException.class,()->AssistantToolRegistry.get("submit_comment"));
        assertEquals("visitor_submit",AssistantToolRegistry.get("prepare_comment").confirmation());
    }
    @Test void frontendMetadataExactlyMatchesServerRegistry() throws Exception {
        Path root=Path.of(System.getProperty("assistant.project-root",System.getProperty("user.dir"))).toAbsolutePath();
        while(root!=null&&!Files.isRegularFile(root.resolve("frontend/src/assistant/actions.ts")))root=root.getParent();
        assertNotNull(root,"repository root must include frontend tool metadata");
        String source=Files.readString(root.resolve("frontend/src/assistant/actions.ts"));
        var matcher=java.util.regex.Pattern.compile("/\\* tool-registry:start \\*/\\s*`([\\s\\S]*?)`\\s*/\\* tool-registry:end \\*/").matcher(source);
        assertTrue(matcher.find(),"frontend must expose metadata for the consistency check");
        assertEquals(json.readTree(json.writeValueAsString(AssistantToolRegistry.metadata())),json.readTree(matcher.group(1)));
    }
    @Test void nativeCallsNormalizeButUnknownAndMixedEffectsFailClosed() {
        var protocol=new AssistantModelProtocol(json);
        var message=Map.of("tool_calls",List.of(Map.of("type","function","function",Map.of("name","set_theme","arguments","{\"theme\":\"dark\"}"))));
        var output=json.readTree(protocol.structured(message,true));
        assertEquals("actions",output.path("intent").asText());
        assertEquals("set_theme",output.path("actions").path(0).path("type").asText());
        assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(Map.of("type","function","function",Map.of("name","execute_shell","arguments","{}")))),true));
        assertEquals("{}",protocol.structured(Map.of("content","{\"intent\":\"answer\"}","tool_calls",message.get("tool_calls")),true));
        assertEquals("{}",protocol.structured(message,false));
    }
    @Test void nativeAnswerKeepsRetrievalQueryAndCannotSmuggleActions() {
        var protocol=new AssistantModelProtocol(json);
        String arguments="{\"intent\":\"answer\",\"message\":\"\",\"retrievalQuery\":\"线程池核心线程\"}";
        var message=Map.of("tool_calls",List.of(Map.of("type","function","function",Map.of("name","assistant_response","arguments",arguments))));
        var output=json.readTree(protocol.structured(message,true));
        assertTrue(output.path("actions").isEmpty());
        assertEquals("线程池核心线程",output.path("retrievalQuery").asText());
        var bad=Map.of("tool_calls",List.of(Map.of("type","function","function",Map.of("name","assistant_response","arguments",arguments.replace("\"message\":\"\"","\"actions\":[]")))));
        assertEquals("{}",protocol.structured(bad,true));
    }
    @Test void nativeFinishProducesAValidatedEmptyActionTurn() {
        var protocol=new AssistantModelProtocol(json);
        var function=protocol.nativeTools().stream().map(t->(Map<?,?>)t.get("function"))
            .filter(f->f.get("name").equals("assistant_finish")).findFirst().orElseThrow();
        Map<?,?> parameters=(Map<?,?>)function.get("parameters");
        assertEquals(List.of("message"),parameters.get("required"));
        assertEquals(false,parameters.get("additionalProperties"));
        String raw=protocol.structured(Map.of("tool_calls",List.of(nativeCall("assistant_finish","{\"message\":\"已切换到深色主题\"}"))),true);
        var planner=new SiteAssistantPlanner(null,null,null,json);
        var turn=planner.validate(raw,List.of(),null);
        assertEquals("actions",turn.intent());assertTrue(turn.actions().isEmpty());
        assertEquals("已切换到深色主题",turn.message());
    }
    @Test void nativeFinishRejectsEffectsAndMalformedCompletionFields() {
        var protocol=new AssistantModelProtocol(json);
        var finish=nativeCall("assistant_finish","{\"message\":\"目标完成\"}");
        var action=nativeCall("set_theme","{\"theme\":\"dark\"}");
        for(var calls:List.of(List.of(finish,action),List.of(action,finish),List.of(finish,finish)))
            assertEquals("{}",protocol.structured(Map.of("tool_calls",calls),true));
        for(String args:List.of("{}","{\"message\":42}","{\"message\":\" \"}","{\"message\":\"a\\nb\"}","{\"message\":\"完成\",\"actions\":[]}","{\"message\":\""+"x".repeat(501)+"\"}"))
            assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(nativeCall("assistant_finish",args))),true));
    }
    private static Map<String,Object> nativeCall(String name,String args) {
        return Map.of("type","function","function",Map.of("name",name,"arguments",args));
    }
    @Test void nativeSocialResponseRejectsRetrievalAndEffectMixing() {
        var protocol=new AssistantModelProtocol(json);
        String args="{\"intent\":\"answer\",\"message\":\"\",\"conversationReply\":\"你好！\"}";
        String raw=protocol.structured(Map.of("tool_calls",List.of(nativeCall("assistant_response",args))),true);
        assertEquals("你好！",json.readTree(raw).path("conversationReply").asText());
        assertEquals("好的，我会简洁一些。",json.readTree(protocol.structured(Map.of("tool_calls",List.of(nativeCall("assistant_response",args.replace("你好！","好的，我会简洁一些。")))),true)).path("conversationReply").asText());
        for(String bad:List.of(args.replace("\"message\":\"\"","\"message\":\"\",\"retrievalQuery\":\"线程池\""),args.replace("answer","clarify"),args.replace("你好！","已经发布评论。"),args.replace("你好！","x".repeat(201))))
            assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(nativeCall("assistant_response",bad))),true));
        assertEquals("{}",protocol.structured(Map.of("tool_calls",List.of(nativeCall("assistant_response",args),nativeCall("set_theme","{\"theme\":\"dark\"}"))),true));
    }
}
