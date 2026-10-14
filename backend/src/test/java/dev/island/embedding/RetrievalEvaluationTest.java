package dev.island.embedding;

import dev.island.article.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** No database/paid model: runs the real keyword-fallback ranking over curated Markdown. */
class RetrievalEvaluationTest {
    @Test void evaluateCuratedArticleRetrieval() throws Exception {
        Path root=Path.of(System.getProperty("repoRoot",System.getProperty("user.dir"))).toAbsolutePath();
        while (!Files.exists(root.resolve("content/curated/articles.json")) && root.getParent()!=null) root=root.getParent();
        ObjectMapper json=new ObjectMapper();
        List<Article> articles=new ArrayList<>();
        for (JsonNode item:json.readTree(Files.readString(root.resolve("content/curated/articles.json")))) {
            Article a=new Article(); a.id=(long)articles.size()+1; a.published=true;
            a.slug=item.path("slug").asString(); a.title=item.path("title").asString();
            a.tags=item.path("tags").asString(); a.excerpt=item.path("excerpt").asString(); a.category=item.path("category").asString();
            a.content=Files.readString(root.resolve("content/curated").resolve(item.path("file").asString())); articles.add(a);
        }
        var mapper=mock(ArticleMapper.class); when(mapper.searchBm25(anyString(),anyInt())).thenThrow(new IllegalStateException("Offline evaluation"));
        var retrieval=new RetrievalService(mock(ArticleEmbeddingMapper.class),mapper,json,"","","",mock(ArticleIndexWriter.class));
        JsonNode cases=json.readTree(Files.readString(root.resolve("content/evals/retrieval-cases.json")));
        assertTrue(cases.size()>=30 && cases.size()<=50);
        Set<String> ids=new HashSet<>(); Map<String, double[]> groups=new TreeMap<>(); List<Map<String,Object>> details=new ArrayList<>();
        for(JsonNode c:cases) {
            assertTrue(ids.add(c.path("id").asString())); Set<String> expected=new HashSet<>();
            for(JsonNode slug:c.path("expectedSlugs")) { String value=slug.asString(); expected.add(value); assertTrue(articles.stream().anyMatch(a->a.slug.equals(value))); }
            String kind=c.path("kind").asString(); var hits=retrieval.rank(c.path("retrievalQuery").asString(),articles);
            assertTrue(hits.stream().allMatch(m->Boolean.TRUE.equals(m.article().published) && !m.snippet().isBlank() && m.snippet().length()<=900));
            List<String> top=hits.stream().limit(3).map(m->m.article().slug).toList();
            double[] sums=groups.computeIfAbsent(kind,k->new double[4]); sums[0]++;
            double recall=0,rr=0;
            if(expected.isEmpty()) { sums[3]+=hits.isEmpty()?1:0; }
            else {
                recall=top.stream().filter(expected::contains).count()/(double)expected.size();
                for(int i=0;i<top.size();i++) if(expected.contains(top.get(i))) { rr=1.0/(i+1); break; }
                sums[1]+=recall; sums[2]+=rr;
            }
            details.add(Map.of("id",c.path("id").asString(),"kind",kind,"top3",top,"expected",expected,"recallAt3",recall,"reciprocalRankAt3",rr,"abstained",hits.isEmpty()));
        }
        Map<String,Object> metrics=new TreeMap<>();
        for(var entry:groups.entrySet()) { var s=entry.getValue();
            metrics.put(entry.getKey(),entry.getKey().equals("unsupported")?Map.of("cases",(int)s[0],"emptyResultRate",s[3]/s[0]):Map.of("cases",(int)s[0],"recallAt3",s[1]/s[0],"mrrAt3",s[2]/s[0]));
        }
        var report=Map.of("mode","deterministic-keyword-fallback; contextualized queries are human labels; no generation/PG/vector quality measured","metrics",metrics,"cases",details);
        Path output=Path.of(System.getProperty("evalOutput",root.resolve(".runtime/rag-eval-report.json").toString()));
        Files.createDirectories(output.toAbsolutePath().getParent()); Files.writeString(output,json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        System.out.println("Retrieval evaluation: "+json.writeValueAsString(metrics)+"; report="+output);
    }
}
