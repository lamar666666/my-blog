package dev.island.article;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.ai.ArticleSummaryService;
import dev.island.stats.StatsService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class ArticleService {
    private final ArticleMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean cacheEnabled;
    private final StatsService stats;
    private final ArticleSummaryService summaries;
    private final dev.island.embedding.RetrievalService retrieval;
    private final ArticleRevisionMapper revisions;
    public ArticleService(ArticleMapper mapper, StringRedisTemplate redis, ObjectMapper json, @Value("${app.cache-enabled}") boolean cacheEnabled,
                          StatsService stats, @Lazy ArticleSummaryService summaries, dev.island.embedding.RetrievalService retrieval,
                          ArticleRevisionMapper revisions) {
        this.mapper = mapper; this.redis = redis; this.json = json; this.cacheEnabled = cacheEnabled;
        this.stats = stats; this.summaries = summaries; this.retrieval = retrieval; this.revisions = revisions;
    }
    public record ArticlePage(List<Article> items, long total, int page, int size) {}
    public ArticlePage list(String query, String category, int page, int size, boolean admin, boolean featured) {
        return list(query,category,null,page,size,admin,featured);
    }
    public ArticlePage list(String query,String category,String tag,int page,int size,boolean admin,boolean featured) {
        page = Math.max(1, page); size = Math.max(1, Math.min(30, size));
        QueryWrapper<Article> filter = new QueryWrapper<>();
        if (!admin) filter.eq("published", true);
        if (featured) filter.eq("featured", true);
        String term = query == null ? "" : query.trim();
        // Concatenated tech names ("springboot") match nothing; spaced variants do.
        List<String> terms = new ArrayList<>(List.of(term));
        if (!term.isBlank()) terms.addAll(TextMatch.variants(term));
        if (!term.isBlank()) {
            StringBuilder any = new StringBuilder("(");
            List<Object> params = new ArrayList<>();
            for (int i = 0; i < terms.size(); i++) {
                String t = terms.get(i);
                params.add("%" + t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
                any.append(i == 0 ? "" : " OR ")
                   .append("(title ILIKE {").append(i).append("} OR excerpt ILIKE {").append(i)
                   .append("} OR tags ILIKE {").append(i).append("} OR content ILIKE {").append(i).append("})");
            }
            String clause = any.append(")").toString();
            filter.and(q -> q.apply(clause, params.toArray()));
        }
        if (category != null && !category.isBlank()) filter.eq("category", category);
        long total; List<Article> items;
        if (!term.isBlank()) {
            List<Long> ranked = null;
            for (String t : terms) { ranked = bm25Ids(t); if (ranked != null && !ranked.isEmpty()) break; }
            if (ranked != null && !ranked.isEmpty()) {
                // BM25 命中：按相关度顺序过滤与分页；tag 过滤同样适用
                Map<Long, Integer> order = new HashMap<>();
                for (int i = 0; i < ranked.size(); i++) order.put(ranked.get(i), i);
                List<Article> hits = ranked.isEmpty() ? List.of()
                        : mapper.selectList(new QueryWrapper<Article>().in("id", ranked));
                hits = hits.stream()
                        .filter(a -> admin || Boolean.TRUE.equals(a.published))
                        .filter(a -> !featured || Boolean.TRUE.equals(a.featured))
                        .filter(a -> category == null || category.isBlank() || category.equals(a.category))
                        .filter(a -> tag == null || tag.isBlank() || tagValues(a.tags).contains(tag.trim()))
                        .sorted(Comparator.comparingInt(a -> order.getOrDefault(a.id, Integer.MAX_VALUE)))
                        .toList();
                total = hits.size(); long offset = (long) (page - 1) * size;
                items = new ArrayList<>(hits.subList((int) Math.min(offset, total), (int) Math.min(offset + size, total)));
                items.forEach(a -> { a.readingMinutes = readingMinutes(a); a.snippet = snippet(a, term); a.content = ""; });
                return new ArticlePage(items, total, page, size);
            }
        }
        if(tag!=null&&!tag.isBlank()) {
            // Tags are stored as comma-separated text; split before pagination so
            // trimmed, multiword and Chinese-comma tags match exactly on both databases.
            filter.orderByDesc("published_at").orderByDesc("id");
            List<Article> tagged=mapper.selectList(filter).stream().filter(a->tagValues(a.tags).contains(tag.trim())).toList();
            total=tagged.size(); long offset=(long)(page-1)*size;
            items=new java.util.ArrayList<>(tagged.subList((int)Math.min(offset,total),(int)Math.min(offset+size,total)));
        } else {
            total=mapper.selectCount(filter);
            filter.orderByDesc("published_at").orderByDesc("id");
            filter.last("LIMIT " + size + " OFFSET " + (long)(page - 1) * size);
            items=mapper.selectList(filter);
        }
        items.forEach(a -> { a.readingMinutes = readingMinutes(a); if (!term.isBlank()) a.snippet = snippet(a, term); a.content = ""; });
        return new ArticlePage(items, total, page, size);
    }
    public Article publicArticle(String slug) {
        if (cacheEnabled) {
            // Check visibility/version without fetching TEXT content on a cache hit.
            Article version = mapper.selectOne(new QueryWrapper<Article>().select("id", "updated_at")
                    .eq("slug", slug).eq("published", true));
            if (version == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在或尚未发布");
            try {
                String cached = redis.opsForValue().get("island:article:" + slug);
                if (cached != null) {
                    Article cachedArticle = json.readValue(cached, Article.class);
                    if (version.updatedAt != null && version.updatedAt.equals(cachedArticle.updatedAt)
                            && java.util.Objects.equals(version.id, cachedArticle.id)
                            && slug.equals(cachedArticle.slug) && Boolean.TRUE.equals(cachedArticle.published)
                            && cachedArticle.content != null) {
                        cachedArticle.readingMinutes = readingMinutes(cachedArticle);
                        cachedArticle.views = stats.views(slug);
                        return cachedArticle;
                    }
                }
            } catch (Exception ignored) { /* Reading remains available if cache fails. */ }
        }
        // Repeat the publication filter on a miss (the article may have been withdrawn).
        Article result = mapper.selectOne(new QueryWrapper<Article>().eq("slug", slug).eq("published", true));
        if (result == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在或尚未发布");
        result.readingMinutes = readingMinutes(result);
        if (cacheEnabled) {
            try { redis.opsForValue().set("island:article:" + slug, json.writeValueAsString(result), Duration.ofMinutes(5)); }
            catch (Exception ignored) { /* PostgreSQL is authoritative. */ }
        }
        result.views = stats.views(result.slug);
        return result;
    }
    public List<Article> related(String slug) {
        Article source = mapper.selectOne(new QueryWrapper<Article>().eq("slug", slug).eq("published", true));
        if (source == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在或尚未发布");
        List<Article> published = mapper.selectList(new QueryWrapper<Article>().eq("published", true).orderByDesc("published_at"));
        String query = source.title + " " + source.tags + " " + source.category + " " + source.excerpt;
        List<dev.island.embedding.RetrievalService.Match> ranked = retrieval.rank(query, published);
        if (ranked.isEmpty()) ranked = TextMatch.ranked(published, query).stream()
            .map(e -> new dev.island.embedding.RetrievalService.Match(e.getKey(), e.getValue(), "")).toList();
        return ranked.stream()
            .filter(m -> m.score() > 0 && !m.article().id.equals(source.id))
            .limit(3)
            .map(m -> {
                Article a = m.article();
                a.readingMinutes = readingMinutes(a);
                a.content = "";
                return a;
            })
            .toList();
    }
    public List<String> categories() {
        return mapper.selectList(new QueryWrapper<Article>().select("category").eq("published", true).groupBy("category")).stream().map(a -> a.category).sorted().toList();
    }
    public List<String> tags() {
        return mapper.selectList(new QueryWrapper<Article>().select("tags").eq("published",true)).stream()
            .flatMap(a->tagValues(a.tags).stream()).distinct().sorted().toList();
    }
    /** pg_search BM25 命中的文章 id（按相关度降序）。索引/扩展不可用时返回 null，走 LIKE 兜底。 */
    private List<Long> bm25Ids(String term) {
        try {
            return mapper.searchBm25(term, 200).stream().map(r -> ((Number) r.get("id")).longValue()).toList();
        } catch (Exception e) { return null; }
    }
    private static List<String> tagValues(String tags) {
        return tags==null?List.of():java.util.Arrays.stream(tags.split("[,，]")).map(String::trim).filter(s->!s.isBlank()).distinct().toList();
    }
    public Article find(long id) {
        Article a = mapper.selectById(id);
        if (a == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在");
        return a;
    }
    @Transactional
    public Article save(Long id, ArticleInput input) {
        Article a = id == null ? new Article() : find(id);
        String oldSlug = a.slug;
        String oldContent = a.content;
        String oldTitle = a.title;
        LocalDateTime now = LocalDateTime.now();
        if (id != null) snapshot(a, now);
        if (id == null) a.createdAt = now;
        if (input.published() && (a.publishedAt == null || !Boolean.TRUE.equals(a.published))) a.publishedAt = now;
        if (input.published()) a.publishAt = null;
        else if (input.scheduledPublishAt() != null && input.scheduledPublishAt().isAfter(now)) a.publishAt = input.scheduledPublishAt();
        else a.publishAt = null;
        a.title = input.title().trim(); a.slug = input.slug(); a.excerpt = input.excerpt().trim();
        a.content = input.content(); a.category = input.category().trim(); a.tags = input.tags() == null ? "" : input.tags().trim();
        a.cover = input.cover() == null ? "" : input.cover().trim(); a.published = input.published(); a.featured = input.featured(); a.updatedAt = now;
        if (!a.cover.isBlank() && !a.cover.startsWith("/api/images/") && !a.cover.startsWith("/images/")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "封面请使用本站上传的图片");
        if (id == null) mapper.insert(a); else mapper.updateById(a);
        invalidate(oldSlug); invalidate(a.slug);
        boolean generateSummary = Boolean.TRUE.equals(a.published) && (a.aiSummary == null || a.aiSummary.isBlank()
                || !a.content.equals(oldContent) || !a.title.equals(oldTitle));
        long savedId = a.id;
        // Persist the durable index task in the article transaction.
        retrieval.reindex(savedId);
        afterCommit(() -> {
            if (generateSummary) summaries.generate(savedId);

        });
        return a;
    }
    /** 定时发布到点的草稿：改为已发布、触发摘要与索引，并让文章缓存失效。 */
    @Transactional
    public List<Article> publishDue() {
        LocalDateTime now = LocalDateTime.now();
        List<Article> due = mapper.selectList(new QueryWrapper<Article>()
                .eq("published", false).isNotNull("publish_at").le("publish_at", now));
        for (Article a : due) {
            LocalDateTime dueAt = a.publishAt == null ? now : a.publishAt;
            a.published = true;
            a.publishedAt = dueAt.isAfter(now) ? now : dueAt;
            a.publishAt = null;
            a.updatedAt = now;
            mapper.updateById(a);
            invalidate(a.slug);
            long savedId = a.id;
            retrieval.reindex(savedId);
            afterCommit(() -> summaries.generate(savedId));
        }
        return due;
    }
    /** 每次编辑前保存一份旧版本，供后台查看与恢复。 */
    private void snapshot(Article old, LocalDateTime now) {
        if (revisions == null || old == null || old.id == null) return;
        ArticleRevision rev = new ArticleRevision();
        rev.articleId = old.id;
        rev.title = old.title;
        rev.slug = old.slug;
        rev.excerpt = old.excerpt;
        rev.content = old.content == null ? "" : old.content;
        rev.category = old.category;
        rev.tags = old.tags == null ? "" : old.tags;
        rev.cover = old.cover == null ? "" : old.cover;
        rev.published = Boolean.TRUE.equals(old.published);
        rev.featured = Boolean.TRUE.equals(old.featured);
        rev.savedAt = now;
        revisions.insert(rev);
    }
    public List<ArticleRevision> revisions(long articleId) {
        find(articleId);
        if (revisions == null) return List.of();
        return revisions.selectList(new QueryWrapper<ArticleRevision>()
                .eq("article_id", articleId).orderByDesc("saved_at").orderByDesc("id").last("LIMIT 30"));
    }
    @Transactional
    public Article restoreRevision(long articleId, long revisionId) {
        find(articleId);
        ArticleRevision rev = revisions == null ? null : revisions.selectById(revisionId);
        if (rev == null || !Long.valueOf(articleId).equals(rev.articleId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "历史版本不存在");
        ArticleInput input = new ArticleInput(rev.title, rev.slug, rev.excerpt, rev.content, rev.category,
                rev.tags, rev.cover, Boolean.TRUE.equals(rev.published), Boolean.TRUE.equals(rev.featured), null);
        return save(articleId, input);
    }
    private void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isActualTransactionActive() && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { task.run(); }
            });
        } else task.run();
    }
    @Transactional
    public void delete(long id) { Article a = find(id); mapper.deleteById(id); invalidate(a.slug); retrieval.remove(id); }
    private String snippet(Article a, String term) {
        String content = a.content == null ? "" : a.content.replaceAll("[#>*`\\[\\]()!-]", " ").replaceAll("\\s+", " ").trim();
        int at = content.toLowerCase().indexOf(term.toLowerCase());
        if (at < 0) return null;
        int start = Math.max(0, at - 30), end = Math.min(content.length(), at + term.length() + 50);
        return (start > 0 ? "…" : "") + content.substring(start, end) + (end < content.length() ? "…" : "");
    }
    private int readingMinutes(Article article) {
        return Math.max(2, (int)Math.ceil((article.content == null ? 0 : article.content.length()) / 400.0));
    }
    private void invalidate(String slug) {
        if (cacheEnabled && slug != null) try { redis.delete("island:article:" + slug); } catch (Exception ignored) { }
    }
}
