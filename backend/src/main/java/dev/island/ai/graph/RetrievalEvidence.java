package dev.island.ai.graph;

import dev.island.ai.AiService;
import java.util.*;
import java.util.regex.Pattern;

/** Conservative entity coverage check, not a relevance/confidence probability. */
public final class RetrievalEvidence {
    private static final Pattern LATIN=Pattern.compile("[A-Za-z][A-Za-z0-9.+#-]{2,}");
    private static final Set<String> STOP=Set.of("what","how","why","when","where","which","the","and","for","with","this","that","these","those","does","are","can","could","should","would","about","from","into","please","explain","compare","work","works","use","using","between","difference","versus");
    public record Check(boolean sufficient,List<String> missingEntities,String reason) {}
    public static Check check(String query,List<AiService.Related> sources) {
        return check(query,query,sources);
    }
    private static final Set<String> HAN_STOP=Set.of("如何","怎么","什么","为什么","哪些","是否","可以","这个","那个","这些","那些","前者","后者","继续","问题","技术","相关","文章","资料","本站","博客","解释","一下","帮我","告诉","说明","实现","使用","处理","支持","的是","的吗","有什么","我想","知道","设置","区别","优点","缺点");
    public static Check check(String query,String original,List<AiService.Related> sources) {
        if(sources.isEmpty())return new Check(false,List.of(),"no_sources");
        if(dev.island.ai.SiteKnowledge.asksAssistantIdentity(original)
            &&sources.stream().anyMatch(s->s.slug().equals("site-assistant")&&s.path().equals("/")))
            return new Check(true,List.of(),"public_assistant_capabilities");
        String material=normalize(String.join(" ",sources.stream().map(s->s.title()+" "+s.excerpt()).toList()));
        String required=original.replaceAll("(?:不是|不要|别讲|不讲|而不是|不需要)\\s*[A-Za-z][A-Za-z0-9.+#-]{2,}","");
        LinkedHashSet<String> missing=new LinkedHashSet<>();var matcher=LATIN.matcher(query+" "+required);
        while(matcher.find()) {String token=normalize(matcher.group());if(!STOP.contains(token)&&!material.contains(token))missing.add(matcher.group());}
        if(!missing.isEmpty())return new Check(false,List.copyOf(missing),"missing_entities");
        if(!covered(topicTokens(query),material)||!covered(topicTokens(required),material))
            return new Check(false,List.of(),"weak_chinese_topic_coverage");
        return new Check(true,List.of(),"evidence_available");
    }
    private static String normalize(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\p{IsHan}]","");}
    private static List<String> topicTokens(String query) {
        String topic=query.replaceAll("我想知道|告诉我|换个话题|那两者|两者|有什么|是什么|为什么|如何|怎么|哪些|是否|可以|这些|那些|这个|那个|前者|后者|它们|刚才|上面|继续|讲讲|解释|介绍|一下|帮我|我想|我要|区别|优点|缺点|设置|实现|使用|处理|支持|问题|技术|相关|文章|资料|本站|博客|呢|吗", " ");
        return dev.island.article.TextMatch.tokens(topic).stream().filter(t->t.matches("[\\p{IsHan}]{2}")&&!HAN_STOP.contains(t)).toList();
    }
    private static boolean covered(List<String> topic,String material) {
        if(topic.isEmpty())return true;
        long hits=topic.stream().filter(material::contains).count();
        return hits>0&&(topic.size()<5||hits>=2&&hits/(double)topic.size()>=0.18);
    }
}
