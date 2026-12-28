package dev.island.article;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.embedding.ArticleEmbeddingMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** 岛图知识群岛：按标签、分类与主题词给文章牵线，数据齐全时叠加向量相似度。 */
@Service
public class AtlasGraphService {
    public record Node(long id, String slug, String title, String category, String tags, String cover, String excerpt) {}
    public record Edge(String source, String target, double weight, String reason) {}
    public record Route(String title, List<String> slugs) {}
    public record Graph(List<Node> nodes, List<Edge> edges, List<Route> routes) {}

    private final ArticleMapper articles;
    private final ArticleEmbeddingMapper embeddings;
    private volatile Graph cache;
    private volatile long cacheAt;

    public AtlasGraphService(ArticleMapper articles, ArticleEmbeddingMapper embeddings) {
        this.articles = articles; this.embeddings = embeddings;
    }

    public Graph graph() {
        long now = System.currentTimeMillis();
        Graph current = cache;
        if (current != null && now - cacheAt < 60_000) return current;
        Graph built = build();
        cache = built; cacheAt = now;
        return built;
    }

    private Graph build() {
        List<Article> list = articles.selectList(new QueryWrapper<Article>()
                .select("id", "slug", "title", "category", "tags", "cover", "excerpt", "published_at")
                .eq("published", true).orderByDesc("published_at"));
        List<Node> nodes = list.stream()
                .map(a -> new Node(a.id, a.slug, a.title, a.category, a.tags, a.cover, a.excerpt))
                .toList();
        Map<Long, Set<String>> tokens = new HashMap<>();
        Map<Long, Set<String>> tagSets = new HashMap<>();
        Map<Long, Article> byId = new LinkedHashMap<>();
        for (Article a : list) {
            byId.put(a.id, a);
            tokens.put(a.id, TextMatch.tokens(join(a.title, a.category, a.tags, a.excerpt)));
            tagSets.put(a.id, splitTags(a.tags));
        }

        // 向量边（需要已生成嵌入；没有配置 embedding 时自动退化为纯文本主题相似）。
        Map<String, Double> vectorSim = new HashMap<>();
        try {
            for (var row : embeddings.pairwise()) {
                long left = ((Number) row.get("a")).longValue();
                long right = ((Number) row.get("b")).longValue();
                double sim = ((Number) row.get("sim")).doubleValue();
                if (Double.isFinite(sim) && sim >= 0.70) vectorSim.put(left + ":" + right, sim);
            }
        } catch (Exception ignored) { /* 向量不可用时仍保留主题边 */ }

        List<Edge> candidates = new ArrayList<>();
        List<Article> ordered = new ArrayList<>(list);
        for (int i = 0; i < ordered.size(); i++) {
            for (int j = i + 1; j < ordered.size(); j++) {
                Article a = ordered.get(i), b = ordered.get(j);
                Set<String> sharedTags = new LinkedHashSet<>(tagSets.get(a.id));
                sharedTags.retainAll(tagSets.get(b.id));
                Set<String> sharedTokens = new LinkedHashSet<>(tokens.get(a.id));
                sharedTokens.retainAll(tokens.get(b.id));
                boolean sameCategory = a.category != null && a.category.equals(b.category);
                double vector = vectorSim.getOrDefault(Math.min(a.id, b.id) + ":" + Math.max(a.id, b.id), 0.0);
                double score = sharedTags.size() * 3.0 + (sameCategory ? 1.8 : 0) + Math.min(6, sharedTokens.size()) * 0.6 + vector * 5;
                if (score < 2.6 && vector < 0.75) continue;
                String reason;
                if (!sharedTags.isEmpty()) reason = "共同标签：" + String.join("、", sharedTags.stream().limit(3).toList());
                else if (vector >= 0.75) reason = "主题语义相近";
                else if (sameCategory) reason = "同属「" + a.category + "」";
                else reason = "主题相近";
                double weight = Math.max(0.25, Math.min(1, score / 9.0));
                candidates.add(new Edge(a.slug, b.slug, Math.round(weight * 100) / 100.0, reason));
            }
        }
        candidates.sort(Comparator.comparingDouble(Edge::weight).reversed());

        // 每篇最多保留最强的两条关系，避免连线糊成一团。
        Map<String, Integer> degree = new HashMap<>();
        Map<String, Set<String>> seen = new HashMap<>();
        List<Edge> edges = new ArrayList<>();
        for (Edge e : candidates) {
            if (degree.getOrDefault(e.source, 0) >= 2 || degree.getOrDefault(e.target, 0) >= 2) continue;
            String key = e.source + ">" + e.target;
            if (seen.computeIfAbsent(e.source, k -> new HashSet<>()).add(key)) {
                edges.add(e);
                degree.merge(e.source, 1, Integer::sum);
                degree.merge(e.target, 1, Integer::sum);
            }
        }

        Map<String, List<Article>> byCategory = new LinkedHashMap<>();
        for (Article a : list) byCategory.computeIfAbsent(a.category == null ? "其他" : a.category, k -> new ArrayList<>()).add(a);
        List<Route> routes = new ArrayList<>();
        for (var entry : byCategory.entrySet()) {
            if (routes.size() >= 5) break;
            if (entry.getValue().size() < 3) continue;
            routes.add(new Route(entry.getKey() + "路线", entry.getValue().stream().limit(6).map(a -> a.slug).toList()));
        }
        if (routes.isEmpty() && list.size() >= 3) {
            routes.add(new Route("全岛漫游", list.stream().limit(5).map(a -> a.slug).toList()));
        }
        return new Graph(nodes, edges, routes);
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) if (p != null && !p.isBlank()) sb.append(p).append(' ');
        return sb.toString();
    }

    private static Set<String> splitTags(String tags) {
        if (tags == null || tags.isBlank()) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        Arrays.stream(tags.split("[,，]")).map(String::trim).filter(s -> !s.isBlank()).forEach(out::add);
        return out;
    }
}
