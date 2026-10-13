package dev.island.comment;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.ai.AiService;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CommentService {
    private static final int IP_LIMIT = 5;
    private static final long IP_WINDOW_MS = 300_000;
    private static final List<String> BANNED = List.of("加微信", "加我微信", "代购", "刷单", "VPN 下载", "http://", "https://");

    private final CommentMapper comments;
    private final ArticleMapper articles;
    private final AiService ai;
    private final dev.island.notify.NotifyService notify;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private record Window(int count, long since) {}

    public CommentService(CommentMapper comments, ArticleMapper articles, AiService ai, dev.island.notify.NotifyService notify) {
        this.comments = comments; this.articles = articles; this.ai = ai; this.notify = notify;
    }

    public List<Comment> list(String slug) {
        Article article = published(slug);
        List<Comment> all = comments.selectList(new QueryWrapper<Comment>()
            .eq("article_id", article.id).orderByAsc("created_at").orderByAsc("id"));
        Map<Long, Comment> byId = all.stream().collect(Collectors.toMap(c -> c.id, Function.identity()));
        for (Comment c : all) if (c.parentId != null && byId.containsKey(c.parentId))
            c.parentNickname = byId.get(c.parentId).nickname;
        Map<Long, List<Comment>> children = all.stream()
            .filter(c -> c.parentId != null).collect(Collectors.groupingBy(c -> c.parentId));
        for (Comment c : all) c.replies = children.getOrDefault(c.id, List.of());
        List<Comment> roots = all.stream().filter(c -> c.parentId == null).collect(Collectors.toList());
        roots.forEach(r -> r.ipHash = null);
        all.forEach(c -> c.ipHash = null);
        return roots;
    }

    public Comment create(String slug, String nickname, String content, Long parentId, String address) {
        Article article = published(slug);
        rateLimit(address);
        String nick = nickname == null ? "" : nickname.trim();
        String body = content == null ? "" : content.trim();
        if (nick.isEmpty() || nick.length() > 30) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "昵称不能为空且不超过 30 字");
        if (body.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "评论内容不能为空");
        if (body.length() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "评论不能超过 500 字");
        if (BANNED.stream().anyMatch(body::contains)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "评论包含不允许的内容（如链接或推广信息）");
        if (parentId != null) {
            Comment parent = comments.selectById(parentId);
            if (parent == null || !article.id.equals(parent.articleId))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "要回复的评论不存在");
            if (parent.parentId != null) parentId = parent.parentId; // 只保留两层
        }
        if (!ai.moderate(nick + "：" + body)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "评论未通过内容审核");
        Comment comment = new Comment();
        comment.articleId = article.id; comment.parentId = parentId;
        comment.nickname = nick; comment.content = body;
        comment.ipHash = sha256(address);
        comment.createdAt = LocalDateTime.now();
        comments.insert(comment);
        comment.ipHash = null;
        comment.replies = List.of();
        try { notify.comment(slug, article.title, nick, body); } catch (Exception ignored) {}
        return comment;
    }

    public List<Comment> recent(int size) {
        List<Comment> all = comments.selectList(new QueryWrapper<Comment>()
            .orderByDesc("created_at").last("LIMIT " + Math.min(100, Math.max(1, size))));
        Map<Long, Article> byId = articles.selectList(new QueryWrapper<Article>().select("id", "title")).stream().collect(Collectors.toMap(a -> a.id, Function.identity()));
        for (Comment c : all) { Article a = byId.get(c.articleId); c.articleTitle = a == null ? "?" : a.title; }
        return all;
    }

    public void remove(long id) {
        Comment target = comments.selectById(id);
        if (target == null) return;
        comments.delete(new QueryWrapper<Comment>().eq("parent_id", id));
        comments.deleteById(id);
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
        if (w.count() > IP_LIMIT) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "评论太频繁了，休息几分钟再来");
    }

    private String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(("island:" + text).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) hex.append(String.format("%02x", digest[i]));
            return hex.toString();
        } catch (Exception e) { return ""; }
    }
}
