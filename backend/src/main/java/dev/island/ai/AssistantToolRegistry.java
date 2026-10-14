package dev.island.ai;

import java.util.*;

/** Public browser capabilities. Schema and prompts share this allowlist; execution stays client-side. */
public final class AssistantToolRegistry {
    private AssistantToolRegistry() {}
    public record Tool(String name,String description,List<String> required,List<String> allowed,
                       Map<String,Map<String,Object>> properties,String confirmation,String replayPolicy) {
        public Map<String,Object> parameters() {
            return Map.of("type","object","properties",properties,"required",required.stream().filter(k->!k.equals("type")).toList(),"additionalProperties",false);
        }
        public int maxLength(String field) {
            if(field.equals("type"))return 30;
            return ((Number)properties.get(field).getOrDefault("maxLength",160)).intValue();
        }
    }
    private static Map<String,Object> string(int max) {return Map.of("type","string","minLength",1,"maxLength",max);}
    private static Map<String,Object> enumeration(Collection<String> values) {return Map.of("type","string","enum",List.copyOf(values));}
    private static Map<String,Object> pattern(String pattern,int max) {return Map.of("type","string","minLength",1,"maxLength",max,"pattern",pattern);}
    private static Tool tool(String name,String description,String confirmation,List<String> required,Map<String,Map<String,Object>> properties) {
        var allowed=new ArrayList<String>(); allowed.add("type");allowed.addAll(properties.keySet().stream().sorted().toList());
        var allRequired=new ArrayList<String>();allRequired.add("type");allRequired.addAll(required.stream().sorted().toList());
        return new Tool(name,description,List.copyOf(allRequired),List.copyOf(allowed),Map.copyOf(properties),confirmation,"never");
    }
    private static final Map<String,Object> SLUG=pattern("^[a-zA-Z0-9-]{1,160}$",160);
    private static final List<Tool> TOOLS=List.of(
        tool("search","搜索公开文章","none",List.of("query"),Map.of("query",string(200))),
        tool("open_article","打开已发布文章","none",List.of("slug"),Map.of("slug",SLUG)),
        tool("open_page","打开公开站点页面","none",List.of("path"),Map.of("path",enumeration(SiteKnowledge.PAGES.stream().sorted().toList()))),
        tool("locate_heading","定位已打开文章的正文小节","none",List.of("text"),Map.of("text",string(160))),
        tool("scroll_to","定位已打开页面的内容","none",List.of("text"),Map.of("text",string(160))),
        tool("set_theme","切换浅色或深色主题","none",List.of("theme"),Map.of("theme",enumeration(List.of("light","dark")))),
        tool("browse_articles","按公开目录筛选文章","none",List.of(),Map.of("query",string(200),"category",string(100),"tag",string(100),"page",pattern("^(?:[1-9][0-9]{0,2}|1000)$",4))),
        tool("show_comments","查看已发布文章的公开评论","none",List.of("slug"),Map.of("slug",SLUG)),
        tool("prepare_comment","仅预填评论，访客确认后自行发布","visitor_submit",List.of("slug","content"),Map.of("slug",SLUG,"content",string(500),"nickname",string(30),"parentId",pattern("^[1-9][0-9]{0,14}$",15))),
        tool("copy_article_link","准备文章链接并等待访客点击复制","visitor_click",List.of("slug"),Map.of("slug",SLUG)),
        tool("atlas_article","在岛图选中已发布文章标记","none",List.of("slug"),Map.of("slug",SLUG)),
        tool("open_project","打开固定项目目录，外链与下载由访客确认","external_or_download",List.of("project","destination"),Map.of("project",enumeration(SiteKnowledge.PROJECTS.keySet().stream().sorted().toList()),"destination",enumeration(List.of("details","source","download")))),
        tool("open_game","准备游戏入口并等待访客点击进入","visitor_click",List.of("game"),Map.of("game",enumeration(List.of("duck","garden"))))
    );
    public static List<Tool> all() {return TOOLS;}
    public static Tool get(String name) {return TOOLS.stream().filter(t->t.name().equals(name)).findFirst().orElseThrow(IllegalArgumentException::new);}
    public static Set<String> names() {return TOOLS.stream().map(Tool::name).collect(java.util.stream.Collectors.toUnmodifiableSet());}
    public static List<Map<String,Object>> metadata() {
        return TOOLS.stream().map(t->{Map<String,Object> result=new LinkedHashMap<>();result.put("name",t.name());result.put("description",t.description());result.put("required",t.required());result.put("allowed",t.allowed());
            result.put("parameterTypes",t.properties().keySet().stream().sorted().collect(java.util.stream.Collectors.toMap(k->k,k->"string",(a,b)->a,LinkedHashMap::new)));
            result.put("confirmation",t.confirmation());result.put("replayPolicy",t.replayPolicy());return result;}).toList();
    }
    public static String prompt(tools.jackson.databind.ObjectMapper json) {
        return "\n统一工具注册表（全部参数是字符串；required/allowed 包括 type；浏览器动作不得自动重放，确认策略由客户端强制执行）：\n"+json.writeValueAsString(TOOLS.stream().map(t->Map.of("name",t.name(),"description",t.description(),"parameters",t.parameters(),"confirmation",t.confirmation(),"replayPolicy",t.replayPolicy())).toList());
    }
}
