package dev.island.article;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.ai.AiService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ArticleAnnotationService {
    private static final int IP_LIMIT = 10;
    private static final long IP_WINDOW_MS = 300_000;
    private static final List<String> BANNED = List.of("加微信", "加我微信", "代购", "刷单", "VPN 下载", "http://", "https://");

    private final ArticleAnnotationMapper annotations;
    private final ArticleMapper articles;
    private final AiService ai;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private record Window(int count, long since) {}

    public ArticleAnnotationService(ArticleAnnotationMapper annotations, ArticleMapper articles, AiService ai) {
        this.annotations = annotations; this.articles = articles; this.ai = ai;
    }

    public List<ArticleAnnotation> list(String slug) {
        Article article = published(slug);
        List<ArticleAnnotation> all = annotations.selectList(new QueryWrapper<ArticleAnnotation>()
            .eq("article_id", article.id).orderByAsc("created_at").orderByAsc("id"));
        all.forEach(a -> a.ipHash = null);
        return all;
    }

    public ArticleAnnotation create(String slug, int paragraphIndex, String quote, String note, String nickname, String address) {
        Article article = published(slug);
        rateLimit(address);
        String nick = nickname == null ? "" : nickname.trim();
        String body = note == null ? "" : note.trim();
        String text = quote == null ? "" : quote.trim();
        if (nick.isEmpty() || nick.length() > 30) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "昵称不能为空且不超过 30 字");
        if (body.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "批注内容不能为空");
        if (body.length() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "批注不能超过 500 字");
        if (text.length() > 300) text = text.substring(0, 300);
        if (paragraphIndex < 0 || paragraphIndex > 5000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "段落位置无效");
        if (BANNED.stream().anyMatch(body::contains)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "批注包含不允许的内容（如链接或推广信息）");
        if (!ai.moderate(nick + "：" + body)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "批注未通过内容审核");
        ArticleAnnotation annotation = new ArticleAnnotation();
        annotation.articleId = article.id;
        annotation.paragraphIndex = paragraphIndex;
        annotation.quote = text;
        annotation.note = body;
        annotation.nickname = nick;
        annotation.ipHash = sha256(address);
        annotation.createdAt = LocalDateTime.now();
        annotations.insert(annotation);
        annotation.ipHash = null;
        return annotation;
    }

    public List<ArticleAnnotation> recent(int size) {
        List<ArticleAnnotation> all = annotations.selectList(new QueryWrapper<ArticleAnnotation>()
            .orderByDesc("created_at").last("LIMIT " + Math.min(200, Math.max(1, size))));
        all.forEach(a -> a.ipHash = null);
        return all;
    }

    public void remove(long id) {
        annotations.deleteById(id);
    }

    private Article published(String slug) {
        Article article = articles.selectOne(new QueryWrapper<Article>().select("id", "title").eq("slug", slug).eq("published", true));
        if (article == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在或尚未发布");
        return article;
    }

    private void rateLimit(String address) {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> now - e.getValue().since() > IP_WINDOW_MS);
        Window w = windows.compute(address, (k, prev) -> prev == null ? new Window(1, now) : new Window(prev.count() + 1, prev.since()));
        if (w.count() > IP_LIMIT) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "批注太频繁了，休息几分钟再来");
    }

    private String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(("island-annotation:" + text).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) hex.append(String.format("%02x", digest[i]));
            return hex.toString();
        } catch (Exception e) { return ""; }
    }
}
