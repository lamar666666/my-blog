package dev.island.ai;

import java.util.*;
import tools.jackson.databind.ObjectMapper;

/** Adapts OpenAI-compatible function proposals into the existing strict planner envelope. */
public final class AssistantModelProtocol {
    private final ObjectMapper json;
    public AssistantModelProtocol(ObjectMapper json) {this.json=json;}
    public List<Map<String,Object>> nativeTools() {
        var tools=new ArrayList<Map<String,Object>>();
        for(var tool:AssistantToolRegistry.all())tools.add(Map.of("type","function","function",Map.of("name",tool.name(),"description",tool.description()+"。只提出动作，不代表已经执行。", "parameters",tool.parameters())));
        var goal=Map.of("type","object","properties",Map.of("title",Map.of("type","string","minLength",1,"maxLength",80),"tool",Map.of("type","string","enum",AssistantToolRegistry.names().stream().sorted().toList())),"required",List.of("title","tool"),"additionalProperties",false);
        tools.add(Map.of("type","function","function",Map.of("name","assistant_plan","description","图工作流首次操作规划时，与一个实际访客工具同时调用，声明完整工具粒度子目标。只声明计划，不声明成功；后续轮次省略。","parameters",Map.of("type","object","properties",Map.of("subgoals",Map.of("type","array","items",goal,"minItems",1,"maxItems",6)),"required",List.of("subgoals"),"additionalProperties",false))));
        var option=Map.of("type","object","properties",Map.of("label",Map.of("type","string","minLength",1,"maxLength",40),"send",Map.of("type","string","minLength",1,"maxLength",200)),"required",List.of("label","send"),"additionalProperties",false);
        var response=Map.of("type","object","properties",Map.of("intent",Map.of("type","string","enum",List.of("answer","clarify")),"message",Map.of("type","string","maxLength",500),"retrievalQuery",Map.of("type","string","minLength",1,"maxLength",500),"conversationReply",Map.of("type","string","minLength",1,"maxLength",200),"options",Map.of("type","array","items",option,"maxItems",4)),"required",List.of("intent","message"),"additionalProperties",false);
        tools.add(Map.of("type","function","function",Map.of("name","assistant_response","description","知识、技术、站点和任务问题返回answer和完整retrievalQuery；仅社交问候、感谢、知晓确认或对话反馈可返回answer和自然conversationReply，message为空，不能讲事实或任务进度、声称已完成操作、与retrievalQuery混用。缺少操作目标返回clarify和具体选项。不能与浏览器动作混用。", "parameters",response)));
        var finish=Map.of("type","object","properties",Map.of("message",Map.of("type","string","minLength",1,"maxLength",500)),"required",List.of("message"),"additionalProperties",false);
        tools.add(Map.of("type","function","function",Map.of("name","assistant_finish","description","仅当工作流当前观察和实际动作结果已经证实用户目标完成时，返回具体完成说明。不提出新动作，不与其他工具混用，不能把待执行请求当作已完成结果。", "parameters",finish)));
        return List.copyOf(tools);
    }
    /** Invalid proposals return an invalid envelope so the planner may perform its one format repair. */
    public String structured(Map<?,?> message,boolean nativeEnabled) {
        try {
            Object calls=message.get("tool_calls"), content=message.get("content");
            if(calls==null || calls instanceof List<?> list&&list.isEmpty())return content instanceof String s?s.trim():"{}";
            if(!nativeEnabled || !(calls instanceof List<?> list) || list.isEmpty() || list.size()>8 || content instanceof String s&&!s.isBlank())return "{}";
            var actions=new ArrayList<Map<String,Object>>();
            Map<String,Object> response=null;
            Object subgoals=null;
            for(Object call:list) {
                if(!(call instanceof Map<?,?> c)||!"function".equals(c.get("type"))||!(c.get("function") instanceof Map<?,?> f)||!(f.get("name") instanceof String name)||!(f.get("arguments") instanceof String arguments))return "{}";
                Map<?,?> params=json.readValue(arguments,Map.class);
                if(name.equals("assistant_plan")) {
                    if(subgoals!=null||!params.keySet().equals(Set.of("subgoals"))||!(params.get("subgoals") instanceof List<?> goals)||goals.isEmpty()||goals.size()>6)return "{}";
                    for(Object item:goals)if(!(item instanceof Map<?,?> g)||!g.keySet().equals(Set.of("title","tool"))||!(g.get("title") instanceof String title)||title.isBlank()||title.length()>80||title.chars().anyMatch(Character::isISOControl)||!AssistantToolRegistry.names().contains(g.get("tool")))return "{}";
                    subgoals=goals;
                } else if(name.equals("assistant_finish")) {
                    if(list.size()!=1||!params.keySet().equals(Set.of("message"))||!(params.get("message") instanceof String text)
                            ||text.isBlank()||text.length()>500||text.chars().anyMatch(Character::isISOControl))return "{}";
                    response=new LinkedHashMap<>(Map.of("intent","actions","actions",List.of(),"message",text.trim()));
                } else if(name.equals("assistant_response")) {
                    if(list.size()!=1||!Set.of("intent","message","retrievalQuery","options","conversationReply").containsAll(params.keySet())||!Set.of("answer","clarify").contains(params.get("intent")))return "{}";
                    if(params.containsKey("conversationReply")&&(!"answer".equals(params.get("intent"))||params.containsKey("retrievalQuery")||!"".equals(params.get("message"))||!SiteAssistantPlanner.validConversationReply(params.get("conversationReply"))))return "{}";
                    response=new LinkedHashMap<>();for(var entry:params.entrySet())response.put((String)entry.getKey(),entry.getValue());response.put("actions",List.of());
                } else {
                    var tool=AssistantToolRegistry.get(name);
                    if(params.containsKey("type")||!tool.allowed().containsAll(params.keySet()))return "{}";
                    Map<String,Object> action=new LinkedHashMap<>();action.put("type",name);for(var entry:params.entrySet())action.put((String)entry.getKey(),entry.getValue());actions.add(action);
                }
            }
            if(subgoals!=null&&(response!=null||actions.size()!=1))return "{}";
            var envelope=new LinkedHashMap<String,Object>(response!=null?response:Map.of("intent","actions","actions",actions,"message",""));
            if(subgoals!=null)envelope.put("subgoals",subgoals);
            return json.writeValueAsString(envelope);
        } catch(Exception invalidProposal) {return "{}";}
    }
}
