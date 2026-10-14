package dev.island.article;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SeoController {
    private final ArticleMapper mapper;
    private final String siteUrl;

    public SeoController(ArticleMapper mapper, @Value("${app.site-url:https://www.lamarlog.cn}") String siteUrl) {
        this.mapper = mapper;
        this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://www.lamarlog.cn" : siteUrl.replaceAll("/+$", "");
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.TEXT_XML_VALUE)
    public String sitemap() {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (String path : List.of("/", "/articles", "/atlas", "/roundtable", "/projects", "/notes", "/about"))
            xml.append("  <url><loc>").append(siteUrl).append(path).append("</loc><changefreq>weekly</changefreq></url>\n");
        List<Article> articles = mapper.selectList(new QueryWrapper<Article>()
            .select("slug", "updated_at").eq("published", true).orderByDesc("published_at"));
        for (Article a : articles) {
            xml.append("  <url><loc>").append(siteUrl).append("/articles/").append(a.slug).append("</loc>");
            if (a.updatedAt != null) xml.append("<lastmod>").append(a.updatedAt.format(DateTimeFormatter.ISO_LOCAL_DATE)).append("</lastmod>");
            xml.append("</url>\n");
        }
        return xml.append("</urlset>").toString();
    }

    @GetMapping(value = "/rss.xml", produces = MediaType.TEXT_XML_VALUE)
    public String rss() {
        List<Article> articles = mapper.selectList(new QueryWrapper<Article>()
            .select("slug", "title", "excerpt", "published_at").eq("published", true).orderByDesc("published_at").last("LIMIT 20"));
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rss version=\"2.0\"><channel>\n")
            .append("<title>孤岛 · lamar</title><link>").append(siteUrl).append("</link>")
            .append("<description>全栈开发与 AI 应用的技术笔记</description><language>zh-CN</language>\n");
        for (Article a : articles) {
            xml.append("<item><title>").append(escape(a.title)).append("</title>")
               .append("<link>").append(siteUrl).append("/articles/").append(a.slug).append("</link>")
               .append("<guid>").append(siteUrl).append("/articles/").append(a.slug).append("</guid>")
               .append("<description>").append(escape(a.excerpt)).append("</description>");
            if (a.publishedAt != null) xml.append("<pubDate>").append(
                a.publishedAt.atZone(java.time.ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", java.util.Locale.ENGLISH))).append("</pubDate>");
            xml.append("</item>\n");
        }
        return xml.append("</channel></rss>").toString();
    }

    private String escape(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
