package dev.island.embedding;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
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
    private static final int CHUNK_SIZE = 350;
    private static final int MIN_SCORE_PERCENT = 25;

    private final ArticleEmbeddingMapper embeddings;
    private final ArticleMapper articles;
    private final ObjectMapper json;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile long disabledUntil = 0;

    public RetrievalService(ArticleEmbeddingMapper embeddings, ArticleMapper articles, ObjectMapper json,
                            @Value("${app.embed.api-key:}") String apiKey,
                            @Value("${app.embed.base-url:https://api.deepseek.com}") String baseUrl,
                            @Value("${app.embed.model:embedding-3}") String model) {
        this.embeddings = embeddings; this.articles = articles; this.json = json;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model == null || model.isBlank() ? "embedding-3" : model.trim();
    }

    public boolean enabled() { return !apiKey.isBlank() && System.currentTimeMillis() > disabledUntil; }

    @Async
    public void reindex(long articleId) { doReindex(articleId); }

    private void doReindex(long articleId) {
        if (!enabled()) return;
        try {
            Article a = articles.selectById(articleId);
            if (a == null) return;
            embeddings.delete(new QueryWrapper<ArticleEmbedding>().eq("article_id", articleId));
            if (!Boolean.TRUE.equals(a.published)) return;
            List<String> chunks = chunks((a.title + "。" + a.tags + "。" + a.excerpt + "\n" + a.content));
            List<double[]> vectors = new ArrayList<>();
            for (String chunk : chunks) {
                List<double[]> one = embed(List.of(chunk));
                if (one.size() != 1) return;
                vectors.add(one.get(0));
            }
            for (int i = 0; i < chunks.size(); i++) {
                ArticleEmbedding row = new ArticleEmbedding();
                row.articleId = articleId; row.chunkIndex = i; row.chunkText = chunks.get(i);
                row.vector = json.writeValueAsString(vectors.get(i));
                embeddings.insert(row);
            }
            log.info("indexed {} chunks for article {}", chunks.size(), a.slug);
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

    /** 向量相似度检索：返回按相似度降序的文章（score 为 0-100 的余弦相似度）。失败或为空返回空列表。 */
    public List<Map.Entry<Article, Integer>> rank(String queryText, List<Article> candidates) {
        if (!enabled() || candidates.isEmpty()) return List.of();
        try {
            List<double[]> query = embed(List.of(queryText));
            if (query.isEmpty()) return List.of();
            double[] qv = query.get(0);
            Map<Long, Double> best = new HashMap<>();
            for (ArticleEmbedding row : embeddings.selectList(null)) {
                double score = cosine(qv, json.readValue(row.vector, double[].class));
                best.merge(row.articleId, score, Math::max);
            }
            List<Map.Entry<Article, Integer>> ranked = new ArrayList<>();
            for (Article a : candidates) {
                Double score = best.get(a.id);
                if (score != null && score * 100 >= MIN_SCORE_PERCENT)
                    ranked.add(Map.entry(a, (int) Math.round(score * 100)));
            }
            ranked.sort(Comparator.<Map.Entry<Article, Integer>>comparingInt(Map.Entry::getValue).reversed());
            return ranked;
        } catch (Exception e) {
            disabledUntil = System.currentTimeMillis() + 120_000;
            log.warn("vector rank failed: {}", e.toString()); return List.of();
        }
    }

    public void remove(long articleId) {
        try { embeddings.delete(new QueryWrapper<ArticleEmbedding>().eq("article_id", articleId)); }
        catch (Exception ignored) {}
    }

    static List<String> chunks(String text) {
        String clean = text == null ? "" : text.replaceAll("```[\\s\\S]*?```", " ").replaceAll("[#>*`\\[\\]()!|-]", " ").replaceAll("\\s+", " ").trim();
        List<String> parts = new ArrayList<>();
        for (int at = 0; at < clean.length(); at += CHUNK_SIZE)
            parts.add(clean.substring(at, Math.min(clean.length(), at + CHUNK_SIZE)));
        if (parts.isEmpty()) parts.add(clean.isBlank() ? "空" : clean);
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

    private static double cosine(double[] a, double[] b) {
        if (a.length != b.length || a.length == 0) return 0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
