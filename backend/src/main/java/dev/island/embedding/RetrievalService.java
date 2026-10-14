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
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class RetrievalService {
    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);
    private static final int CHUNK_SIZE = 400;
    private static final int MIN_VECTOR_PERCENT = 45;
    private static final int MIN_KEYWORD_SCORE = 30;
    private static final int SNIPPET_CHARS = 900;

    /** 一条检索命中：所属文章、综合得分(0-100)、命中的正文片段。 */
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

    public boolean enabled() { return !apiKey.isBlank() && System.currentTimeMillis() > disabledUntil; }

    @Async
    public void reindex(long articleId) { doReindex(articleId); }

    private void doReindex(long articleId) {
        try {
            Article a = articles.selectById(articleId);
            if (a == null) return;
            if (!Boolean.TRUE.equals(a.published)) {
                indexWriter.removeIfUnpublished(articleId);
                return;
            }
            if (!enabled()) return;
            List<String> chunks = chunks(a);
            List<ArticleIndexWriter.Chunk> prepared = new ArrayList<>();
            for (String chunk : chunks) {
                List<double[]> one = embed(List.of("【" + a.title + "】" + chunk));
                if (one.size() != 1 || one.get(0).length != 1024)
                    throw new IllegalStateException("Embedding must return one 1024-dimensional vector");
                for (double value : one.get(0)) if (!Double.isFinite(value))
                    throw new IllegalStateException("Embedding contains non-finite values");
                prepared.add(new ArticleIndexWriter.Chunk(chunk, json.writeValueAsString(one.get(0))));
            }
            if (indexWriter.replace(a, List.copyOf(prepared)))
                log.info("indexed {} chunks for article {}", chunks.size(), a.slug);
            else log.info("discarded stale embedding for article {}", articleId);
        } catch (Exception e) {
            disabledUntil = System.currentTimeMillis() + 120_000;
            log.warn("embedding reindex failed for {}: {}", articleId, e.toString());
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        if (!enabled()) return;
        try {
            List<Article> published = articles.selectList(new QueryWrapper<Article>().select("id").eq("published", true));
            for (Article a : published) {
                if (embeddings.selectCount(new QueryWrapper<ArticleEmbedding>().eq("article_id", a.id)) > 0) continue;
                doReindex(a.id);
                Thread.sleep(400);
                if (!enabled()) break;
            }
        } catch (Exception e) { log.warn("embedding backfill failed: {}", e.toString()); }
    }

    /** 混合检索：pgvector 相似度(0.7) + pg_search BM25(0.3)，全部在数据库内完成。返回命中片段。 */
    public List<Match> rank(String queryText, List<Article> candidates) {
        if (candidates.isEmpty()) return List.of();
        Map<Long, Integer> keyword = keywordScores(queryText);
        Map<Long, double[]> vectorHits = new HashMap<>();   // articleId -> [similarityPercent, chunkIndex]
        if (enabled()) {
            try {
                List<double[]> query = embed(List.of(queryText));
                if (!query.isEmpty()) {
                    String qv = json.writeValueAsString(query.get(0));
                    for (Map<String, Object> row : embeddings.nearest(qv, 20)) {
                        long id = ((Number) row.get("article_id")).longValue();
                        double similarity = 1 - ((Number) row.get("distance")).doubleValue();
                        vectorHits.put(id, new double[]{similarity * 100, ((Number) row.get("chunk_index")).doubleValue()});
                    }
                }
            } catch (Exception e) {
                disabledUntil = System.currentTimeMillis() + 120_000;
                log.warn("vector rank failed: {}", e.toString());
            }
        }
        var tokens = TextMatch.tokens(queryText);
        List<Match> ranked = new ArrayList<>();
        for (Article a : candidates) {
            double[] hit = vectorHits.get(a.id);
            int v = hit == null ? 0 : (int) Math.round(hit[0]);
            int kw = keyword.getOrDefault(a.id, -1);
            if (kw < 0) kw = Math.min(100, TextMatch.score(a, tokens) * 15);   // pg_search 不可用时退化本地关键词
            if (v < MIN_VECTOR_PERCENT && kw < MIN_KEYWORD_SCORE) continue;
            String snippet = hit == null ? "" : snippet(a.id, (int) hit[1]);
            ranked.add(new Match(a, (int) Math.round(0.7 * v + 0.3 * kw), snippet));
        }
        ranked.sort(Comparator.comparingInt(Match::score).reversed());
        return ranked;
    }

    /** pg_search BM25 得分（归一化到 0-100）。索引/扩展不可用时返回空表。 */
    private Map<Long, Integer> keywordScores(String queryText) {
        try {
            List<Map<String, Object>> rows = articles.searchBm25(queryText, 20);
            Map<Long, Integer> scores = new HashMap<>();
            double max = rows.stream().mapToDouble(r -> ((Number) r.get("score")).doubleValue()).max().orElse(1);
            for (var r : rows) scores.put(((Number) r.get("id")).longValue(),
                    (int) Math.round(((Number) r.get("score")).doubleValue() / max * 100));
            return scores;
        } catch (Exception e) { return Map.of(); }
    }

    private String snippet(long articleId, int bestIndex) {
        try {
            StringBuilder snippet = new StringBuilder();
            for (Map<String, Object> row : embeddings.neighbors(articleId, Math.max(0, bestIndex - 1), bestIndex + 1)) {
                String text = (String) row.get("chunk_text");
                if (snippet.length() + text.length() > SNIPPET_CHARS) break;
                if (snippet.length() > 0) snippet.append("\n");
                snippet.append(text);
            }
            return snippet.toString();
        } catch (Exception e) { return ""; }
    }

    public void remove(long articleId) {
        try { embeddings.delete(new QueryWrapper<ArticleEmbedding>().eq("article_id", articleId)); }
        catch (Exception ignored) {}
    }

    static List<String> chunks(Article a) {
        String content = a.content == null ? "" : a.content;
        // 代码块保留语义但截断到 300 字，避免整块淹没正文权重
        content = content.replaceAll("```(\\w*\\n?)([\\s\\S]*?)```",
            java.util.regex.Matcher.quoteReplacement("\n代码:\n") +
            "$2").replaceAll("[ \\t]+", " ");
        List<String> paragraphs = new ArrayList<>();
        for (String p : content.split("\n\\s*\n")) {
            String clean = p.replaceAll("[#>*`\\[\\]()!|]", " ").replaceAll("\\s+", " ").trim();
            if (clean.length() > 500) clean = clean.substring(0, 500);
            if (!clean.isBlank()) paragraphs.add(clean);
        }
        String head = (a.title + "。" + (a.tags == null ? "" : a.tags) + "。" + (a.excerpt == null ? "" : a.excerpt))
                .replaceAll("\\s+", " ").trim();
        if (!head.isBlank()) paragraphs.add(0, head);
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String p : paragraphs) {
            if (current.length() > 0 && current.length() + p.length() + 1 > CHUNK_SIZE) {
                parts.add(current.toString()); current.setLength(0);
            }
            if (current.length() > 0) current.append("\n");
            current.append(p);
            while (current.length() > CHUNK_SIZE) { parts.add(current.substring(0, CHUNK_SIZE)); current.delete(0, CHUNK_SIZE); }
        }
        if (current.length() > 0) parts.add(current.toString());
        if (parts.isEmpty()) parts.add(head.isBlank() ? "空" : head);
        return parts;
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
            log.warn("embedding request body: {}", body.length() > 400 ? body.substring(0, 400) : body);
            throw new IllegalStateException("embedding http " + response.statusCode() + " headers=" + response.headers().map() + " body=" + (response.body() == null ? "" : response.body().substring(0, Math.min(300, response.body().length()))));
        }
        JsonNode root = json.readTree(response.body());
        List<double[]> vectors = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            JsonNode raw = item.path("embedding");
            double[] v = new double[raw.size()];
            for (int i = 0; i < raw.size(); i++) v[i] = raw.path(i).asDouble();
            vectors.add(v);
        }
        return vectors;
    }
}
