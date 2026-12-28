package dev.island.ai;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.article.ArticleService;
import dev.island.article.TextMatch;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 轻量 MCP（Model Context Protocol）HTTP 端，让 Cursor / DSH 等 Agent 直接检索与读取博客。
 * 无状态 Streamable HTTP：POST /api/mcp 接收 JSON-RPC，返回 JSON 或单条 SSE 事件。
 */
@RestController
@RequestMapping("/api/mcp")
public class McpController {
    private static final String PROTOCOL_VERSION = "2025-03-26";
    private static final int MAX_CONTENT = 16_000;

    private final ArticleService articles;
    private final ArticleMapper articleMapper;
    private final tools.jackson.databind.ObjectMapper json;
    private final String siteUrl;

    public McpController(ArticleService articles, ArticleMapper articleMapper,
                         tools.jackson.databind.ObjectMapper json,
                         @Value("${app.site-url:https://www.lamarlog.cn}") String siteUrl) {
        this.articles = articles; this.articleMapper = articleMapper; this.json = json;
        this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://www.lamarlog.cn" : siteUrl.replaceAll("/+$", "");
    }

    @PostMapping
    public ResponseEntity<?> rpc(@RequestBody Map<String, Object> body, HttpServletRequest request) throws Exception {
        Object response = handle(body);
        if (response == null) return ResponseEntity.accepted().build();
        String accept = request.getHeader("Accept");
        String serialized = json.writeValueAsString(response);
        if (accept != null && accept.contains("text/event-stream") && !accept.contains("application/json")) {
            return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM)
                    .body("event: message\ndata: " + serialized + "\n\n");
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(serialized);
    }

    @GetMapping
    public ResponseEntity<?> subscribe() {
        return ResponseEntity.status(405).header("Allow", "POST").contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"Streamable HTTP: use POST /api/mcp\"}");
    }

    private Object handle(Map<String, Object> body) throws Exception {
        Object id = body.get("id");
        String method = String.valueOf(body.getOrDefault("method", ""));
        if (id == null) return null; // notification, no response
        try {
            Object result = switch (method) {
                case "initialize" -> Map.of(
                        "protocolVersion", PROTOCOL_VERSION,
                        "capabilities", Map.of("tools", Map.of("listChanged", false)),
                        "serverInfo", Map.of("name", "lamar-blog", "version", "1.0.0"),
                        "instructions", "这是 lamar 的个人技术博客（孤岛）。可用工具检索和读取文章；回答时请附上文章链接。");
                case "ping" -> Map.of();
                case "tools/list" -> Map.of("tools", toolDefinitions());
                case "tools/call" -> callTool(body);
                case "resources/list" -> Map.of("resources", List.of());
                case "prompts/list" -> Map.of("prompts", List.of());
                default -> throw new McpException(-32601, "Method not found: " + method);
            };
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0"); response.put("id", id); response.put("result", result);
            return response;
        } catch (McpException e) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0"); response.put("id", id);
            response.put("error", Map.of("code", e.code, "message", e.getMessage()));
            return response;
        }
    }

    private List<Map<String, Object>> toolDefinitions() {
        return List.of(
                tool("search_articles", "按关键词搜索已发布文章，返回标题、摘要、链接与命中片段。",
                        Map.of("query", Map.of("type", "string", "description", "搜索关键词"),
                                "limit", Map.of("type", "integer", "description", "返回条数，1-10，默认 5")), List.of("query")),
                tool("get_article", "按 slug 读取一篇文章的正文（Markdown，超长会截断）。",
                        Map.of("slug", Map.of("type", "string", "description", "文章 slug，例如 building-my-island")), List.of("slug")),
                tool("list_articles", "列出已发布文章，可按分类或标签过滤。",
                        Map.of("category", Map.of("type", "string"), "tag", Map.of("type", "string"),
                                "page", Map.of("type", "integer"), "size", Map.of("type", "integer")), List.of()),
                tool("get_site_info", "获取站点简介、地址、分类、标签与文章数量。", Map.of(), List.of())
        );
    }

    private Map<String, Object> tool(String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        return Map.of("name", name, "description", description, "inputSchema", schema);
    }

    @SuppressWarnings("unchecked")
    private Object callTool(Map<String, Object> body) {
        Map<String, Object> params = (Map<String, Object>) body.getOrDefault("params", Map.of());
        String name = String.valueOf(params.getOrDefault("name", ""));
        Map<String, Object> args = (Map<String, Object>) params.getOrDefault("arguments", Map.of());
        try {
            String text = switch (name) {
                case "search_articles" -> search(Objects.toString(args.get("query"), ""), intArg(args, "limit", 5));
                case "get_article" -> getArticle(Objects.toString(args.get("slug"), ""));
                case "list_articles" -> list(Objects.toString(args.get("category"), null), Objects.toString(args.get("tag"), null),
                        intArg(args, "page", 1), intArg(args, "size", 10));
                case "get_site_info" -> siteInfo();
                default -> throw new McpException(-32602, "Unknown tool: " + name);
            };
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("content", List.of(Map.of("type", "text", "text", text)));
            result.put("isError", false);
            return result;
        } catch (McpException e) {
            return Map.of("content", List.of(Map.of("type", "text", "text", e.getMessage())), "isError", true);
        } catch (Exception e) {
            return Map.of("content", List.of(Map.of("type", "text", "text", "工具执行失败：" + e.getClass().getSimpleName())), "isError", true);
        }
    }

    private String search(String query, int limit) {
        if (query.isBlank()) return "query 不能为空";
        ArticleService.ArticlePage page = articles.list(query.trim(), null, null, 1, Math.min(10, Math.max(1, limit)), false, false);
        if (page.items().isEmpty()) return "没有找到与「" + query + "」相关的文章。";
        StringBuilder out = new StringBuilder();
        for (Article a : page.items()) {
            out.append("- ").append(a.title).append(" (").append(siteUrl).append("/articles/").append(a.slug).append(")\n");
            out.append("  分类：").append(a.category).append("；标签：").append(a.tags).append("\n");
            if (a.snippet != null && !a.snippet.isBlank()) out.append("  命中：").append(a.snippet).append("\n");
            else if (a.excerpt != null && !a.excerpt.isBlank()) out.append("  摘要：").append(a.excerpt).append("\n");
        }
        return out.toString();
    }

    private String getArticle(String slug) {
        if (slug.isBlank()) return "slug 不能为空";
        Article a = articles.publicArticle(slug);
        StringBuilder out = new StringBuilder();
        out.append("# ").append(a.title).append("\n");
        out.append("链接：").append(siteUrl).append("/articles/").append(a.slug).append("\n");
        out.append("分类：").append(a.category).append("；标签：").append(a.tags).append("\n");
        if (a.publishedAt != null) out.append("发布时间：").append(a.publishedAt.toLocalDate()).append("\n");
        out.append("摘要：").append(a.excerpt).append("\n\n");
        String content = a.content == null ? "" : a.content;
        out.append(content.length() > MAX_CONTENT ? content.substring(0, MAX_CONTENT) + "\n\n…（正文过长，已截断）" : content);
        return out.toString();
    }

    private String list(String category, String tag, int page, int size) {
        ArticleService.ArticlePage result = articles.list(null, category, tag, page, Math.min(20, Math.max(1, size)), false, false);
        if (result.items().isEmpty()) return "没有符合条件的文章。";
        StringBuilder out = new StringBuilder("共 ").append(result.total()).append(" 篇：\n");
        for (Article a : result.items()) {
            out.append("- ").append(a.title).append(" | ").append(a.category).append(" | ")
               .append(siteUrl).append("/articles/").append(a.slug).append("\n");
        }
        return out.toString();
    }

    private String siteInfo() {
        List<Article> list = articleMapper.selectList(new QueryWrapper<Article>()
                .select("slug", "title", "category", "tags", "excerpt").eq("published", true).orderByDesc("published_at"));
        List<String> categories = list.stream().map(a -> a.category).filter(java.util.Objects::nonNull).distinct().sorted().toList();
        List<String> tags = list.stream().flatMap(a -> java.util.Arrays.stream((a.tags == null ? "" : a.tags).split("[,，]")))
                .map(String::trim).filter(s -> !s.isBlank()).distinct().sorted().toList();
        StringBuilder out = new StringBuilder();
        out.append("站点：孤岛 · lamar（全栈开发与 AI 应用的个人技术博客）\n地址：").append(siteUrl).append("\n");
        out.append("文章数：").append(list.size()).append("\n分类：").append(String.join("、", categories)).append("\n");
        out.append("标签：").append(String.join("、", tags)).append("\n\n最近文章：\n");
        for (Article a : list.stream().limit(15).toList())
            out.append("- ").append(a.title).append(" | ").append(siteUrl).append("/articles/").append(a.slug).append("\n");
        return out.toString();
    }

    private static int intArg(Map<String, Object> args, String key, int fallback) {
        Object value = args.get(key);
        if (value instanceof Number n) return n.intValue();
        try { return value == null ? fallback : Integer.parseInt(String.valueOf(value)); }
        catch (Exception e) { return fallback; }
    }

    private static final class McpException extends RuntimeException {
        final int code;
        McpException(int code, String message) { super(message); this.code = code; }
    }

    private static final class Objects {
        static String toString(Object value, String fallback) { return value == null ? fallback : String.valueOf(value); }
    }
}
