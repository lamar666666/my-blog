package dev.island.stats;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.data.redis.core.ZSetOperations;

@Service
public class StatsService {
    private static final int DAYS = 14;
    private static final Duration KEEP = Duration.ofDays(45);
    private final StringRedisTemplate redis;
    private final ArticleMapper mapper;

    public StatsService(StringRedisTemplate redis, ArticleMapper mapper) { this.redis = redis; this.mapper = mapper; }

    public record Point(String date, long pv, long uv) {}
    public record TopArticle(String slug, String title, long views) {}
    public record Dashboard(long todayPv, long todayUv, List<Point> daily, List<TopArticle> top) {}

    public void track(String path, String ip, String ua) {
        try {
            String clean = sanitize(path);
            if (clean == null) return;
            String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            increment("stats:pv:" + day);
            redis.opsForHyperLogLog().add("stats:uv:" + day, fingerprint(ip, ua));
            redis.expire("stats:uv:" + day, KEEP);
            redis.opsForZSet().incrementScore("stats:path:" + day, clean, 1);
            redis.expire("stats:path:" + day, KEEP);
            if (clean.startsWith("/articles/")) {
                String slug = clean.substring("/articles/".length());
                if (slug.matches("[a-z0-9-]{1,160}")) redis.opsForZSet().incrementScore("stats:articles", slug, 1);
            }
        } catch (Exception ignored) { /* Stats must never break page loads. */ }
    }

    public long views(String slug) {
        try {
            Double score = redis.opsForZSet().score("stats:articles", slug);
            return score == null ? 0 : score.longValue();
        } catch (Exception e) { return 0; }
    }

    public Dashboard dashboard() {
        List<Point> daily = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = DAYS - 1; i >= 0; i--) {
            String day = today.minusDays(i).format(DateTimeFormatter.BASIC_ISO_DATE);
            daily.add(new Point(day, number("stats:pv:" + day), uniques("stats:uv:" + day)));
        }
        List<TopArticle> top = new ArrayList<>();
        try {
            Set<ZSetOperations.TypedTuple<String>> raw = redis.opsForZSet().reverseRangeWithScores("stats:articles", 0, 7);
            if (raw != null) {
                List<Article> articles = mapper.selectList(new QueryWrapper<Article>().select("slug", "title"));
                for (ZSetOperations.TypedTuple<String> t : raw) {
                    if (t.getValue() == null || t.getScore() == null) continue;
                    String title = articles.stream().filter(a -> t.getValue().equals(a.slug)).map(a -> a.title).findFirst().orElse(t.getValue());
                    top.add(new TopArticle(t.getValue(), title, t.getScore().longValue()));
                }
            }
        } catch (Exception ignored) { }
        String day = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        return new Dashboard(number("stats:pv:" + day), uniques("stats:uv:" + day), daily, top);
    }

    private void increment(String key) {
        redis.opsForValue().increment(key);
        redis.expire(key, KEEP);
    }

    private long number(String key) {
        try {
            String value = redis.opsForValue().get(key);
            return value == null ? 0 : Long.parseLong(value);
        } catch (Exception e) { return 0; }
    }

    private long uniques(String key) {
        try { return redis.opsForHyperLogLog().size(key); } catch (Exception e) { return 0; }
    }

    private String sanitize(String path) {
        if (path == null || path.isBlank() || path.length() > 200 || !path.startsWith("/") || path.startsWith("//")) return null;
        int cut = path.indexOf('?');
        if (cut < 0) cut = path.indexOf('#');
        String clean = cut >= 0 ? path.substring(0, cut) : path;
        if (clean.startsWith("/api") || clean.startsWith("/admin")) return null;
        return clean.length() > 160 ? clean.substring(0, 160) : clean;
    }

    private String fingerprint(String ip, String ua) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((ip + "|" + (ua == null ? "" : ua)).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { return ip; }
    }
}
