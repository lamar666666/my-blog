package dev.island.embedding;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.article.TextMatch;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class RetrievalService {
    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);
    private static final int MIN_VECTOR_PERCENT = 45;
    private static final int SNIPPET_CHARS = 900;

    /** 一条检索命中：所属文章、排名融合得分(0-100，非置信度)、命中的正文片段。 */
    public record Match(Article article, int score, String snippet) {}

    private final ArticleEmbeddingMapper embeddings;
    private final ArticleMapper articles;
    private final ObjectMapper json;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final ArticleIndexWriter indexWriter;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile long disabledUntil = 0;

    public RetrievalService(ArticleEmbeddingMapper embeddings, ArticleMapper articles, ObjectMapper json,
                            @Value("${app.embed.api-key:}") String apiKey,
                            @Value("${app.embed.base-url:https://api.deepseek.com}") String baseUrl,
                            @Value("${app.embed.model:embedding-3}") String model, ArticleIndexWriter indexWriter) {
        this.embeddings = embeddings; this.articles = articles; this.json = json;
        this.indexWriter = indexWriter;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model == null || model.isBlank() ? "embedding-3" : model.trim();
    }

    public boolean enabled() { return !apiKey.isBlank() && !baseUrl.isBlank() && System.currentTimeMillis() > disabledUntil; }

    private IndexJobQueue jobs;
    @Autowired public void setIndexJobs(IndexJobQueue jobs) { this.jobs=jobs; }
    public record IndexResult(String status,String errorCode,boolean retryable) {}
    public Map<String,Object> embeddingStatus() {
        return Map.of("configured",!apiKey.isBlank() && !baseUrl.isBlank(),"available",enabled(),"state",apiKey.isBlank() || baseUrl.isBlank()?"unconfigured":enabled()?"ready":"cooldown");
    }
    /** Existing callers enqueue durably; direct unit constructors retain synchronous behavior. */
    public void reindex(long articleId) {
        if(jobs!=null) {
            jobs.enqueue(articleId);
            Article a=articles.selectById(articleId);
            if(a!=null && !Boolean.TRUE.equals(a.published)) indexWriter.removeIfUnpublished(articleId);
        } else indexVersion(articleId,null);
    }
    public IndexResult indexVersion(long articleId,String expectedVersion) {
        try {
            Article a=articles.selectById(articleId);
            if(a==null) return new IndexResult("superseded","article_deleted",false);
            if(!Boolean.TRUE.equals(a.published)) {
                indexWriter.removeIfUnpublished(articleId);
                return new IndexResult("superseded","article_unpublished",false);
            }
            if(expectedVersion!=null && !expectedVersion.equals(IndexJobQueue.version(a))) return new IndexResult("superseded","version_changed",false);
            if(apiKey.isBlank() || baseUrl.isBlank()) return new IndexResult("failed","embedding_unconfigured",false);
            if(!enabled()) return new IndexResult("failed","embedding_cooldown",true);
            List<String> chunks=chunks(a);
            List<ArticleIndexWriter.Chunk> prepared=new ArrayList<>();
            for(String chunk:chunks) {
                List<double[]> one=embed(List.of("【"+a.title+"】"+chunk));
                if(one.size()!=1 || one.getFirst().length!=1024) throw new IllegalStateException("Invalid embedding dimensions");
                for(double value:one.getFirst()) if(!Double.isFinite(value)) throw new IllegalStateException("Invalid embedding values");
                prepared.add(new ArticleIndexWriter.Chunk(chunk,json.writeValueAsString(one.getFirst())));
            }
            if(indexWriter.replace(a,List.copyOf(prepared))) return new IndexResult("succeeded",null,false);
            Article current=articles.selectById(articleId);
            if(current!=null && Boolean.TRUE.equals(current.published) && IndexJobQueue.version(current).equals(IndexJobQueue.version(a)))
                return new IndexResult("failed","snapshot_changed",true);
            return new IndexResult("superseded","version_changed",false);
        } catch(Exception e) {
            disabledUntil=System.currentTimeMillis()+120_000;
            // Persist only stable codes: provider bodies, URLs and credentials never enter job records.
            log.warn("embedding reindex failed for {} ({})",articleId,e.getClass().getSimpleName());
            return new IndexResult("failed","embedding_error",true);
        }
    }
    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        if(jobs==null) return;
        for(Article a:articles.selectList(new QueryWrapper<Article>().select("id").eq("published",true))) {
            jobs.enqueue(a.id);
        }
    }
    /** RRF fuses rank positions; deterministic lexical evidence reranks ties. Scores are not confidence. */
    public List<Match> rank(String queryText, List<Article> candidates) {
        if (queryText == null || queryText.isBlank() || candidates == null || candidates.isEmpty()) return List.of();
        List<String> queries = new ArrayList<>(List.of(queryText));
        queries.addAll(TextMatch.variants(queryText));
        var tokens = new java.util.HashSet<>(TextMatch.tokens(queryText));
        for (String q : queries.subList(1, queries.size())) tokens.addAll(TextMatch.tokens(q));
        List<Article> visible = candidates.stream().filter(a -> a != null && a.id != null && Boolean.TRUE.equals(a.published)).toList();
        Map<Long, Article> allowed = new HashMap<>();
        visible.forEach(a -> allowed.putIfAbsent(a.id, a));
        Map<Long, Double> lexical = new HashMap<>();
        for (Article a : allowed.values()) lexical.put(a.id, (double) lexicalScore(a, tokens));
        Map<Long, Double> keyword = new HashMap<>();
        try {
            for (String q : queries) {
                for (var row : articles.searchBm25(q, 20)) {
                    long id = ((Number) row.get("id")).longValue();
                    double score = ((Number) row.get("score")).doubleValue();
                    if (allowed.containsKey(id) && Double.isFinite(score) && score > 0) keyword.merge(id, score, Math::max);
                }
            }
        } catch (Exception ignored) { }
        // Keep a useful local keyword path when pg_search misses or is unavailable.
        List<Long> localOrder = ordered(lexical);
        List<Long> keywordOrder = new ArrayList<>(ordered(keyword));
        for (Long id : localOrder) if (!keywordOrder.contains(id)) keywordOrder.add(id);
        Map<Long, Double> similarities = new HashMap<>();
        Map<Long, Integer> chunkIndices = new HashMap<>();
        if (enabled()) {
            try {
                List<double[]> query = queryEmbedding(queryText);
                if (query.size() != 1 || query.getFirst().length != 1024) throw new IllegalStateException("Invalid query vector dimensions");
                for (double value : query.getFirst()) if (!Double.isFinite(value)) throw new IllegalStateException("Invalid query vector");
                for (var row : embeddings.nearest(json.writeValueAsString(query.getFirst()), 20)) {
                    long id = ((Number) row.get("article_id")).longValue();
                    double similarity = 1 - ((Number) row.get("distance")).doubleValue();
                    if (allowed.containsKey(id) && Double.isFinite(similarity) && similarity * 100 >= MIN_VECTOR_PERCENT
                        && similarity > similarities.getOrDefault(id, -Double.MAX_VALUE)) {
                        similarities.put(id, similarity);
                        chunkIndices.put(id, ((Number) row.get("chunk_index")).intValue());
                    }
                }
            } catch (Exception e) {
                disabledUntil = System.currentTimeMillis() + 120_000;
                log.warn("vector rank failed ({})", e.getClass().getSimpleName());
            }
        }
        Map<Long, Double> fusion = new HashMap<>();
        fuse(fusion, keywordOrder); fuse(fusion, ordered(similarities));
        // Cheap second-stage reranking: normalized literal evidence can move adjacent
        // ranks, but its bounded contribution cannot swamp both retrieval channels.
        double maxLexical = lexical.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        if (maxLexical > 0) fusion.replaceAll((id, value) -> value + 0.25 / 61 * lexical.getOrDefault(id, 0.0) / maxLexical);
        List<Long> order = new ArrayList<>(fusion.keySet());
        order.sort(Comparator.<Long>comparingDouble(fusion::get).reversed()
            .thenComparing(Comparator.<Long>comparingDouble(id -> lexical.getOrDefault(id, 0.0)).reversed()).thenComparingLong(Long::longValue));
        List<Match> ranked = new ArrayList<>();
        for (Long id : order.stream().limit(20).toList()) {
            Article a = allowed.get(id);
            String evidence = chunkIndices.containsKey(id) ? snippet(id, chunkIndices.get(id)) : "";
            if (evidence.isBlank()) evidence = keywordSnippet(a, tokens);
            // Normalize the two RRF channels + bounded evidence bonus; never probability.
            ranked.add(new Match(a, (int) Math.round(100 * 61 / 2.25 * fusion.get(id)), evidence));
        }
        return List.copyOf(ranked);
    }

    private static List<Long> ordered(Map<Long, Double> scores) {
        return scores.entrySet().stream().filter(e -> e.getValue() > 0)
            .sorted(Map.Entry.<Long, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .map(Map.Entry::getKey).toList();
    }
    private static void fuse(Map<Long, Double> scores, List<Long> ranks) {
        for (int i = 0; i < Math.min(20, ranks.size()); i++) scores.merge(ranks.get(i), 1.0 / (60 + i + 1), Double::sum);
    }
    private static int lexicalScore(Article a, java.util.Set<String> tokens) {
        int score = 0;
        for (String token : tokens) {
            if (contains(a.title, token)) score += 4;
            if (contains(a.tags, token)) score += 3;
            if (contains(a.category, token)) score += 2;
            if (contains(a.excerpt, token)) score++;
            if (contains(a.content, token)) score++;
        }
        return score;
    }
    private static boolean contains(String text, String token) { return text != null && text.toLowerCase(java.util.Locale.ROOT).contains(token); }
    private static String keywordSnippet(Article a, java.util.Set<String> tokens) {
        // Title/tag echoes help select an article, but are not body evidence.
        Article body = new Article(); body.content = a.content;
        List<String> parts = a.content == null || a.content.isBlank() ? chunks(a) : chunks(body);
        String best = parts.getFirst(); int bestScore = -1;
        for (String part : parts) {
            int score = (int) tokens.stream().filter(token -> contains(part, token)).count();
            if (score > bestScore) { best = part; bestScore = score; }
        }
        return best.substring(0, Math.min(SNIPPET_CHARS, best.length()));
    }
    private String snippet(long articleId, int bestIndex) {
        try {
            // Prioritize the winning chunk: an oversized preceding neighbor must not hide the hit.
            List<Map<String, Object>> rows = new ArrayList<>(embeddings.neighbors(articleId, Math.max(0, bestIndex - 1), bestIndex + 1));
            rows.sort(Comparator.comparingInt(row -> Math.abs(((Number) row.get("chunk_index")).intValue() - bestIndex)));
            StringBuilder result = new StringBuilder();
            for (var row : rows) {
                String text = (String) row.get("chunk_text");
                if (text == null || text.isBlank()) continue;
                if (!result.isEmpty() && result.indexOf(text) >= 0) continue;
                int overlap = 0;
                for (int n = Math.min(60, Math.min(result.length(), text.length())); n > 0; n--)
                    if (result.substring(result.length() - n).equals(text.substring(0, n))) { overlap = n; break; }
                text = text.substring(overlap);
                int remaining = SNIPPET_CHARS - result.length() - (result.isEmpty() ? 0 : 1);
                if (remaining <= 0) break;
                if (!result.isEmpty()) result.append('\n');
                result.append(text, 0, Math.min(remaining, text.length()));
            }
            return result.toString();
        } catch (Exception e) { return ""; }
    }

    public void remove(long articleId) {
        try { embeddings.delete(new QueryWrapper<ArticleEmbedding>().eq("article_id", articleId)); }
        catch (Exception ignored) {}
    }

    static List<String> chunks(Article a) { return SemanticChunker.chunks(a); }

    private record CachedVector(double[] vector,long expiresAt) {}
    private final Map<String,CachedVector> queryVectors=new java.util.LinkedHashMap<>();
    List<double[]> queryEmbedding(String query) throws Exception {
        String key=query.trim(); long now=System.currentTimeMillis();
        synchronized(queryVectors) {
            queryVectors.entrySet().removeIf(entry->entry.getValue().expiresAt()<=now);
            CachedVector cached=queryVectors.get(key);
            if(cached!=null) return List.of(cached.vector());
        }
        List<double[]> vectors=embed(List.of(key));
        if(vectors.size()!=1 || vectors.getFirst().length!=1024) throw new IllegalStateException("Invalid query vector dimensions");
        for(double value:vectors.getFirst()) if(!Double.isFinite(value)) throw new IllegalStateException("Invalid query vector");
        // Bound both entries and retained key length. Do not cache arbitrarily long query strings.
        if(key.length()<=2000) synchronized(queryVectors) {
            if(queryVectors.size()>=128) queryVectors.remove(queryVectors.keySet().iterator().next());
            queryVectors.put(key,new CachedVector(vectors.getFirst(),now+120_000));
        }
        return vectors;
    }
    private List<double[]> embed(List<String> texts) throws Exception {
        String body = json.writeValueAsString(Map.of("model", model, "input", texts));
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/embeddings"))
            .timeout(Duration.ofSeconds(30))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json")
            .header("User-Agent", "curl/8.5.0")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("embedding http " + response.statusCode());
        }
        JsonNode root = json.readTree(response.body());
        List<double[]> vectors = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            JsonNode raw = item.path("embedding");
            if (!raw.isArray() || raw.size() != 1024) throw new IllegalStateException("Invalid embedding dimensions");
            double[] v = new double[raw.size()];
            double norm = 0;
            for (int i = 0; i < raw.size(); i++) {
                JsonNode value = raw.path(i);
                if (!value.isNumber()) throw new IllegalStateException("Embedding value must be numeric");
                v[i] = value.asDouble();
                if (!Double.isFinite(v[i])) throw new IllegalStateException("Embedding value must be finite");
                norm = Math.hypot(norm, v[i]);
            }
            if (!(norm > 0) || !Double.isFinite(norm)) throw new IllegalStateException("Invalid embedding norm");
            vectors.add(v);
        }
        return vectors;
    }
}
