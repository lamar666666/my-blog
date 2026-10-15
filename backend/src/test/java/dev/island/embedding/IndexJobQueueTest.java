package dev.island.embedding;

import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IndexJobQueueTest {
    DataSourceTransactionManager transactions; JdbcTemplate jdbc; ArticleMapper articles; IndexJobQueue queue; Article article;
    @BeforeEach void setup() throws Exception {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:jobs" + System.nanoTime()+";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        var schema = new org.springframework.core.io.ClassPathResource("schema.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var jobSchema = schema.substring(schema.indexOf("CREATE TABLE IF NOT EXISTS article_index_job"));
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(new org.springframework.core.io.ByteArrayResource(jobSchema.getBytes(java.nio.charset.StandardCharsets.UTF_8))).execute(ds);
        articles = mock(ArticleMapper.class);
        article = new Article(); article.id=1L; article.published=true; article.title="Title"; article.content="body"; article.updatedAt=LocalDateTime.now();
        when(articles.selectById(1L)).thenReturn(article);
        when(articles.selectOne(org.mockito.ArgumentMatchers.any())).thenReturn(article);
        transactions = new DataSourceTransactionManager(ds); queue = new IndexJobQueue(jdbc, articles, transactions);
    }
    @Test void metadataSavesCoalesceAndRestartCanClaim() {
        queue.enqueue(1); article.updatedAt=article.updatedAt.plusSeconds(1); article.cover="new"; queue.enqueue(1);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job", Integer.class));
        var restarted = new IndexJobQueue(jdbc, articles, transactions);
        assertNotNull(restarted.claim(System.currentTimeMillis()+1));
        assertNull(queue.claim(System.currentTimeMillis()+2));
    }
    @Test void expiredLeaseIsRecoveredAndOldCompletionCannotWin() {
        queue.enqueue(1); var first=queue.claim(System.currentTimeMillis()+1);
        var second=queue.claim(first.leaseUntil()+1);
        assertNotNull(second); assertNotEquals(first.claimToken(),second.claimToken());
        queue.complete(first,"succeeded",null,0);
        assertEquals("running",jdbc.queryForObject("SELECT status FROM article_index_job",String.class));
        queue.complete(second,"succeeded",null,0);
        assertEquals("succeeded",jdbc.queryForObject("SELECT status FROM article_index_job",String.class));
    }
    @Test void retryStopsAtBoundAndManualRetryIsExplicit() {
        queue.enqueue(1); long now=System.currentTimeMillis()+1;
        for(int i=0;i<IndexJobQueue.MAX_ATTEMPTS;i++) {
            var job=queue.claim(now); assertNotNull(job); queue.fail(job,"provider_error",true,now); now+=1_000_000;
        }
        assertNull(queue.claim(now));
        String id=jdbc.queryForObject("SELECT id FROM article_index_job",String.class);
        assertTrue(queue.retry(id)); assertNotNull(queue.claim(now));
    }
    @Test void obsoleteVersionsAndWithdrawalsAreSuperseded() {
        queue.enqueue(1); article.content="changed"; queue.enqueue(1);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job WHERE status='superseded'",Integer.class));
        article.published=false; queue.enqueue(1);
        assertNull(queue.claim(System.currentTimeMillis()+1));
    }
    @Test void backoffIsRespectedAndUnconfiguredWorkerFailsWithoutRetry() {
        queue.enqueue(1); long now=System.currentTimeMillis()+1; var job=queue.claim(now);
        queue.fail(job,"provider_error",true,now);
        assertNull(queue.claim(now+29_999));
        assertNotNull(queue.claim(now+30_000));
        jdbc.update("UPDATE article_index_job SET status='queued',attempts=0,next_attempt_at=0,claim_token=NULL,lease_until=NULL");
        var retrieval=new RetrievalService(mock(ArticleEmbeddingMapper.class),articles,new tools.jackson.databind.ObjectMapper(),"","","model",mock(ArticleIndexWriter.class));
        new IndexJobWorker(queue,retrieval).tick();
        assertEquals("failed",jdbc.queryForObject("SELECT status FROM article_index_job",String.class));
        assertEquals("embedding_unconfigured",jdbc.queryForObject("SELECT error_code FROM article_index_job",String.class));
        assertEquals(1,jdbc.queryForObject("SELECT attempts FROM article_index_job",Integer.class));
        assertFalse(retrieval.enabled());
    }
    @Test void restoredOldContentRequiresFreshIndex() {
        queue.enqueue(1); var first=queue.claim(System.currentTimeMillis()+1); queue.complete(first,"succeeded",null,0);
        article.content="changed"; queue.enqueue(1);
        article.content="body"; queue.enqueue(1);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job WHERE status='queued'",Integer.class));
        article.published=false; queue.enqueue(1); article.published=true; queue.enqueue(1);
        assertNotNull(queue.claim(System.currentTimeMillis()+1));
    }
}
