package dev.island.embedding;
import dev.island.article.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class RetrievalQualityTest {
    static Article article(long id, String title, String content) {
        Article a = new Article(); a.id=id; a.title=title; a.content=content; a.published=true; a.slug="a"+id; return a;
    }
    @Test void longParagraphRetainsTail() {
        var a=article(1,"Heading","开头。"+"正文句子。".repeat(300)+"尾部唯一关键事实。");
        var chunks=RetrievalService.chunks(a);
        assertTrue(chunks.stream().anyMatch(s->s.contains("尾部唯一关键事实")));
        assertTrue(chunks.stream().allMatch(s->s.length()<=900));
    }
    @Test void normalCodeBlockRetainsSyntaxAndRemainsWhole() {
        String code="```java\nif (value > 0) {\n  run(value);\n}\n```";
        assertTrue(RetrievalService.chunks(article(1,"Title","## 节\n\n前文。\n\n"+code+"\n\n后文。")).stream().anyMatch(s->s.contains(code)));
    }
    @Test void keywordOnlyGetsBodyEvidenceAndDraftIsExcluded() {
        var mapper=mock(ArticleMapper.class); when(mapper.searchBm25(anyString(),anyInt())).thenThrow(new IllegalStateException());
        var svc=new RetrievalService(mock(ArticleEmbeddingMapper.class),mapper,new ObjectMapper(),"","","",mock(ArticleIndexWriter.class));
        Article a=article(1,"Redis TTL","Redis 设置 TTL 到期清理缓存。");
        Article draft=article(2,"Redis TTL","secret"); draft.published=false;
        var ranked=svc.rank("Redis TTL", List.of(draft,a));
        assertEquals(1,ranked.size()); assertFalse(ranked.getFirst().snippet().isBlank());
    }
    @Test void keywordFallbackIsCaseInsensitive() {
        var mapper=mock(ArticleMapper.class); when(mapper.searchBm25(anyString(),anyInt())).thenThrow(new IllegalStateException());
        var svc=new RetrievalService(mock(ArticleEmbeddingMapper.class),mapper,new ObjectMapper(),"","","",mock(ArticleIndexWriter.class));
        assertEquals(1,svc.rank("docker compose",List.of(article(1,"Docker Compose","Deploy"))).size());
    }
    @Test void lexicalEvidenceReranksFusedCandidates() {
        var mapper=mock(ArticleMapper.class);
        when(mapper.searchBm25(anyString(),anyInt())).thenReturn(List.of(Map.of("id",1L,"score",999999.0),Map.of("id",2L,"score",0.1)));
        var svc=new RetrievalService(mock(ArticleEmbeddingMapper.class),mapper,new ObjectMapper(),"","","",mock(ArticleIndexWriter.class));
        var ranked=svc.rank("Redis TTL",List.of(article(1,"Other","Redis"),article(2,"Redis TTL","Redis TTL 配置")));
        assertEquals(2L,ranked.getFirst().article().id);
    }
    @Test void outputIsBoundedAndDeduplicated() {
        var mapper=mock(ArticleMapper.class);
        var svc=new RetrievalService(mock(ArticleEmbeddingMapper.class),mapper,new ObjectMapper(),"","","",mock(ArticleIndexWriter.class));
        var list=new ArrayList<Article>(); for(int i=1;i<=25;i++) { list.add(article(i,"Redis","TTL")); list.add(list.getLast()); }
        var hits=svc.rank("Redis",list);
        assertEquals(20,hits.size()); assertEquals(20,hits.stream().map(m->m.article().id).distinct().count());
    }
    @Test void keywordEvidencePrefersBodyOverMetadataEcho() {
        var mapper=mock(ArticleMapper.class);
        var svc=new RetrievalService(mock(ArticleEmbeddingMapper.class),mapper,new ObjectMapper(),"","","",mock(ArticleIndexWriter.class));
        Article a=article(1,"Redis TTL","## 配置\n\nRedis TTL 使用 EXPIRE 设置过期秒数。");
        a.excerpt="Redis TTL 配置概览";
        assertTrue(svc.rank("Redis TTL",List.of(a)).getFirst().snippet().contains("EXPIRE"));
    }
}
