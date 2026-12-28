package dev.island.article;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每 30 秒检查一次定时发布队列。 */
@Component
public class ScheduledPublisher {
    private static final Logger log = LoggerFactory.getLogger(ScheduledPublisher.class);
    private final ArticleService articles;

    public ScheduledPublisher(ArticleService articles) { this.articles = articles; }

    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    public void publishDue() {
        try {
            List<Article> published = articles.publishDue();
            if (!published.isEmpty()) log.info("scheduled publish: {} article(s)", published.size());
        } catch (Exception e) {
            log.warn("scheduled publish failed ({})", e.getClass().getSimpleName());
        }
    }
}
