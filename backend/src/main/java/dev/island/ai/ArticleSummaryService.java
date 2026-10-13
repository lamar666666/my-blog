package dev.island.ai;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class ArticleSummaryService {
    private static final Logger log = LoggerFactory.getLogger(ArticleSummaryService.class);
    private final ArticleMapper mapper;
    private final AiService ai;

    public ArticleSummaryService(ArticleMapper mapper, AiService ai) { this.mapper = mapper; this.ai = ai; }

    @Async
    public void generate(long id) {
        try {
            Article a = mapper.selectById(id);
            if (a == null || !Boolean.TRUE.equals(a.published)) return;
            String summary = ai.summarize(a.title, a.content);
            if (summary == null || summary.isBlank()) return;
            String clipped = summary.length() > 560 ? summary.substring(0, 560) : summary;
            int updated = mapper.update(null, new UpdateWrapper<Article>()
                .set("ai_summary", clipped).eq("id", id).eq("published", true)
                .eq("updated_at", a.updatedAt).eq("title", a.title).eq("content", a.content));
            if (updated > 0) log.info("ai summary stored for article {}", a.slug);
            else log.info("discarded stale ai summary for article {}", a.slug);
        } catch (Exception e) { log.warn("ai summary failed for {}: {}", id, e.toString()); }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        List<Article> missing = mapper.selectList(new QueryWrapper<Article>()
            .select("id").eq("published", true).and(w -> w.isNull("ai_summary").or().eq("ai_summary", "")));
        for (Article a : missing) generate(a.id);
    }
}
