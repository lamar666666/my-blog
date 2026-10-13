package dev.island.ai;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class AiService {
    private final ArticleMapper mapper;
    private final ObjectMapper json;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final int maxTokens;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private record Window(int count, long since) {}
    public record Result(String reply, List<Related> related) {}
    public record Related(String slug, String title) {}
    public record Completion(List<Choice> choices) { public record Choice(Message message) { public record Message(String content) {} } }

    public AiService(ArticleMapper mapper, ObjectMapper json,
                     @Value("${app.ai.api-key:}") String apiKey,
                     @Value("${app.ai.base-url:https://api.deepseek.com}") String baseUrl,
                     @Value("${app.ai.model:deepseek-chat}") String model,
                     @Value("${app.ai.max-tokens:600}") int maxTokens) {
        this.mapper = mapper; this.json = json; this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://api.deepseek.com" : baseUrl.replaceAll("/+$", "");
        this.model = model == null || model.isBlank() ? "deepseek-chat" : model.trim();
        this.maxTokens = Math.max(100, Math.min(2000, maxTokens));
    }

    public Result chat(String message, String address) {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> now - e.getValue().since() > 300000);
        Window window = windows.compute(address, (key, previous) -> previous == null ? new Window(1, now) : new Window(previous.count() + 1, previous.since()));
        if (window.count() > 10) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "问得太频繁了，休息几分钟再来");
        if (apiKey.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI 助手还没接入模型服务，站长正在配置中");

        List<Article> articles = mapper.selectList(new QueryWrapper<Article>().eq("published", true).orderByDesc("published_at"));
        StringBuilder catalog = new StringBuilder();
        for (Article a : articles) {
            if (catalog.length() > 6000) break;
            catalog.append("- 《").append(a.title).append("》(").append(a.category)
                   .append(")：").append(a.excerpt).append(" 链接 /articles/").append(a.slug).append("\n");
        }
        String system = "你是个人技术博客「孤岛」的站内助手，站长是全栈开发者 lamar，方向是后端、前端与 AI 应用开发。\n"
                + "规则：只用中文；简洁直接，一般不超过 250 字；优先围绕本站文章回答；\n"
                + "与博客内容无关的问题可以简单作答但不要展开；不知道就直说，不要编造。\n\n"
                + "本站已发布文章：\n" + catalog;

        String reply = ask(system, message);
        return new Result(reply, related(articles, message));
    }

    private String ask(String system, String message) {
        try {
            String body = json.writeValueAsString(Map.of(
                "model", model,
                "max_tokens", maxTokens,
                "temperature", 0.4,
                "messages", List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", message))));
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI 服务暂时不可用，请稍后再试");
            String content = json.readValue(response.body(), Completion.class).choices().get(0).message().content();
            return content == null || content.isBlank() ? "这次没想好怎么回答，换个问法试试。" : content.trim();
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI 服务暂时不可用，请稍后再试"); }
    }

    private List<Related> related(List<Article> articles, String message) {
        return articles.stream()
            .map(a -> Map.entry(a, score(a, message)))
            .filter(e -> e.getValue() > 0)
            .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
            .limit(3)
            .map(e -> new Related(e.getKey().slug, e.getKey().title))
            .toList();
    }

    private int score(Article article, String message) {
        int score = 0;
        if (article.category != null && !article.category.isBlank() && message.contains(article.category)) score += 2;
        if (article.tags != null) for (String tag : article.tags.split(",")) {
            tag = tag.trim();
            if (tag.length() > 1 && message.toLowerCase().contains(tag.toLowerCase())) score += 2;
        }
        if (article.title != null) for (String word : article.title.split("[^\\p{L}\\p{N}]+")) {
            if (word.length() > 1 && message.contains(word)) score += 1;
        }
        return score;
    }
}
