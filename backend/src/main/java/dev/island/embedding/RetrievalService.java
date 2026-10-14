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
            List<String> chunks = chunks(a);
            List<double[]> vectors = new ArrayList<>();
            for (String chunk : chunks) {
                List<double[]> one = embed(List.of("【" + a.title + "】" + chunk));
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

    /** 混合检索：向量相似度(0.7) + 关键词得分(0.3)，返回命中片段。失败返回空列表，由调用方降级纯关键词。 */
    public List<Match> rank(String queryText, List<Article> candidates) {
        if (!enabled() || candidates.isEmpty()) return List.of();
        try {
            List<double[]> query = embed(List.of(queryText));
            if (query.isEmpty()) return List.of();
            double[] qv = query.get(0);
            Map<Long, List<ArticleEmbedding>> byArticle = new HashMap<>();
            for (ArticleEmbedding row : embeddings.selectList(null))
                byArticle.computeIfAbsent(row.articleId, k -> new ArrayList<>()).add(row);
            var tokens = TextMatch.tokens(queryText);
            List<Match> ranked = new ArrayList<>();
            for (Article a : candidates) {
                List<ArticleEmbedding> rows = byArticle.get(a.id);
                if (rows == null) continue;
                rows.sort(Comparator.comparingInt(r -> r.chunkIndex));
                int best = -1; double bestScore = 0;
                for (int i = 0; i < rows.size(); i++) {
                    double s = cosine(qv, json.readValue(rows.get(i).vector, double[].class));
                    if (s > bestScore) { bestScore = s; best = i; }
                }
                int v = (int) Math.round(bestScore * 100);
                int kw = Math.min(100, TextMatch.score(a, tokens) * 15);
                if (v < MIN_VECTOR_PERCENT && kw < MIN_KEYWORD_SCORE) continue;
                StringBuilder snippet = new StringBuilder();
                for (int i = Math.max(0, best - 1); i <= Math.min(rows.size() - 1, best + 1); i++) {
                    if (snippet.length() + rows.get(i).chunkText.length() > SNIPPET_CHARS) break;
                    if (snippet.length() > 0) snippet.append("\n");
                    snippet.append(rows.get(i).chunkText);
                }
                ranked.add(new Match(a, (int) Math.round(0.7 * v + 0.3 * kw), snippet.toString()));
            }
            ranked.sort(Comparator.comparingInt(Match::score).reversed());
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

    private static double cosine(double[] a, double[] b) {
        if (a.length != b.length || a.length == 0) return 0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
