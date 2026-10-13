package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import dev.island.article.*;
import dev.island.embedding.RetrievalService;
import dev.island.stats.StatsService;
import java.time.LocalDateTime;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:summaryrace;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
class ArticleSummaryConcurrencyTest {
    @Autowired ArticleMapper mapper;
    @Autowired PlatformTransactionManager transactions;
    @Autowired javax.sql.DataSource datasource;
    Article create(String slug) {
        Article a = new Article(); a.title = "Original"; a.content = "Original body"; a.slug = slug; a.excerpt = "Excerpt";
        a.category = "Tests"; a.tags = ""; a.cover = ""; a.published = true; a.featured = false;
        a.createdAt = a.updatedAt = LocalDateTime.of(2026, 10, 13, 10, 0); mapper.insert(a); return a;
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"title", "content", "timestamp", "unpublish"})
    void staleModelResultCannotOverwriteAnEdit(String changedField) throws Exception {
        Article original = create("summary-race-" + changedField);
        AiService ai = mock(AiService.class);
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        when(ai.summarize(anyString(), anyString())).thenAnswer(invocation -> { started.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); return "Stale summary"; });
        var executor = Executors.newSingleThreadExecutor();
        try {
            var generated = executor.submit(() -> new ArticleSummaryService(mapper, ai).generate(original.id));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Article edited = mapper.selectById(original.id);
            switch (changedField) {
                case "title" -> edited.title = "New title";
                case "content" -> edited.content = "New content";
                case "timestamp" -> edited.updatedAt = original.updatedAt.plusSeconds(1);
                case "unpublish" -> edited.published = false;
            }
            mapper.updateById(edited);
            release.countDown(); generated.get(3, TimeUnit.SECONDS);
            Article stored = mapper.selectById(original.id);
            assertEquals(edited.title, stored.title); assertEquals(edited.content, stored.content); assertNull(stored.aiSummary);
            assertEquals(edited.updatedAt, stored.updatedAt); assertEquals(edited.published, stored.published);
        } finally { release.countDown(); executor.shutdownNow(); }
    }
    @Test void matchingSummaryUpdatesOnlySummaryColumn() {
        Article a = create("summary-current"); AiService ai = mock(AiService.class);
        when(ai.summarize(a.title, a.content)).thenReturn("Fresh summary");
        new ArticleSummaryService(mapper, ai).generate(a.id);
        Article stored = mapper.selectById(a.id);
        assertEquals("Fresh summary", stored.aiSummary); assertEquals(a.updatedAt, stored.updatedAt);
        assertEquals(a.title, stored.title); assertEquals(a.content, stored.content);
    }
    ArticleService service(ArticleSummaryService summaries, RetrievalService retrieval) {
        return new ArticleService(mapper, null, new ObjectMapper(), false, mock(StatsService.class), summaries, retrieval);
    }
    ArticleInput input(String slug) { return new ArticleInput("Saved", slug, "Excerpt", "Committed body", "Tests", "", "", true, false); }
    @Test void summaryAndIndexStartOnlyAfterCommittedRowIsVisibleToAnotherConnection() throws Exception {
        var summaries = mock(ArticleSummaryService.class); var retrieval = mock(RetrievalService.class);
        doAnswer(invocation -> {
            try (var connection = datasource.getConnection(); var query = connection.prepareStatement("SELECT content FROM article WHERE id=?")) {
                query.setLong(1, invocation.getArgument(0)); try (var result = query.executeQuery()) { assertTrue(result.next()); assertEquals("Committed body", result.getString(1)); }
            }
            return null;
        }).when(summaries).generate(anyLong());
        var saved = new TransactionTemplate(transactions).execute(status -> {
            Article a = service(summaries, retrieval).save(null, input("summary-commit"));
            verifyNoInteractions(summaries, retrieval); return a;
        });
        verify(summaries).generate(saved.id); verify(retrieval).reindex(saved.id);
    }
    @Test void rolledBackSaveDoesNotDispatchBackgroundTasks() {
        var summaries = mock(ArticleSummaryService.class); var retrieval = mock(RetrievalService.class);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            service(summaries, retrieval).save(null, input("summary-rollback")); status.setRollbackOnly();
        });
        verifyNoInteractions(summaries, retrieval);
    }
    @Test void directNontransactionSaveStillDispatches() {
        var summaries = mock(ArticleSummaryService.class); var retrieval = mock(RetrievalService.class);
        var a = service(summaries, retrieval).save(null, input("summary-direct"));
        verify(summaries).generate(a.id); verify(retrieval).reindex(a.id);
    }
}
