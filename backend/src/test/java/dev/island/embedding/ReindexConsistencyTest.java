package dev.island.embedding;

import com.sun.net.httpserver.HttpServer;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:reindex;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false", "app.embed.worker-initial-delay-ms=3600000"})
class ReindexConsistencyTest {
    @Autowired ArticleMapper articles;
    @Autowired IndexJobQueue queue;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    private HttpServer server;
    private Article article;
    private ArticleEmbeddingMapper embeddings;
    private RetrievalService service;
    private Runnable duringEmbedding = () -> {};
    private int responseCode = 200;
    private int dimensions = 1024;
    private String vectorValue = "0.01";
    private final AtomicInteger requests = new AtomicInteger();

    @BeforeEach void setup() throws Exception {
        jdbc.update("DELETE FROM article_embedding");
        jdbc.update("DELETE FROM article_index_job");
        article = new Article(); article.title = "Original"; article.slug = "reindex-" + System.nanoTime();
        article.content = "body ".repeat(150); article.excerpt = "Excerpt"; article.category = "Tests";
        article.tags = "Java"; article.cover = ""; article.published = true; article.featured = false;
        article.createdAt = article.updatedAt = LocalDateTime.of(2026, 10, 14, 12, 0);
        articles.insert(article);
        jdbc.update("INSERT INTO article_embedding(article_id,chunk_index,chunk_text,vector) VALUES (?,0,'old index','old')", article.id);
        embeddings = mock(ArticleEmbeddingMapper.class);
        when(embeddings.delete(any())).thenAnswer(inv -> jdbc.update("DELETE FROM article_embedding WHERE article_id=?", article.id));
        doAnswer(inv -> {
            jdbc.update("INSERT INTO article_embedding(article_id,chunk_index,chunk_text,vector) VALUES (?,?,?,?)",
                inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), inv.getArgument(3));
            return null;
        }).when(embeddings).insertChunk(anyLong(), anyInt(), anyString(), anyString());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/embeddings", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            duringEmbedding.run();
            byte[] bytes = ("{\"data\":[{\"embedding\":[" + (vectorValue+",").repeat(dimensions - 1) + vectorValue+"]}]}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseCode, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        service = new RetrievalService(embeddings, articles, new ObjectMapper(), "test-key",
            "http://127.0.0.1:" + server.getAddress().getPort(), "test-model",
            new ArticleIndexWriter(articles, embeddings, transactions));
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }
    private void assertOldIndex() {
        assertEquals(java.util.List.of("old index"), jdbc.queryForList("SELECT chunk_text FROM article_embedding WHERE article_id=?", String.class, article.id));
    }
    @Test void remoteFailurePreservesPreviousIndex() {
        responseCode = 500;
        service.reindex(article.id);
        assertOldIndex();
    }
    @Test void incompleteDatabaseWriteRollsBackDeleteAndInserts() {
        AtomicInteger writes = new AtomicInteger();
        doAnswer(inv -> {
            if (writes.incrementAndGet() == 2) throw new IllegalStateException("simulated write failure");
            jdbc.update("INSERT INTO article_embedding(article_id,chunk_index,chunk_text,vector) VALUES (?,?,?,?)",
                inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), inv.getArgument(3));
            return null;
        }).when(embeddings).insertChunk(anyLong(), anyInt(), anyString(), anyString());
        service.reindex(article.id);
        assertEquals(2, writes.get());
        assertOldIndex();
    }
    @Test void editsDuringGenerationDiscardStaleVectorsEvenWithoutTimestampChange() {
        duringEmbedding = () -> jdbc.update("UPDATE article SET content='changed body' WHERE id=?", article.id);
        service.reindex(article.id);
        assertOldIndex();
    }
    @Test void unpublishDuringGenerationCannotRestoreVectors() {
        duringEmbedding = () -> {
            jdbc.update("UPDATE article SET published=false WHERE id=?", article.id);
            jdbc.update("DELETE FROM article_embedding WHERE article_id=?", article.id);
        };
        service.reindex(article.id);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM article_embedding WHERE article_id=?", Integer.class, article.id));
    }
    @Test void deletionDuringGenerationCannotLeaveOrphanVectors() {
        duringEmbedding = () -> {
            jdbc.update("DELETE FROM article WHERE id=?", article.id);
            jdbc.update("DELETE FROM article_embedding WHERE article_id=?", article.id);
        };
        service.reindex(article.id);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM article_embedding WHERE article_id=?", Integer.class, article.id));
    }
    @Test void invalidDimensionsPreservePreviousIndex() {
        dimensions = 3;
        service.reindex(article.id);
        assertOldIndex();
    }
    @Test void olderTaskCannotOverwriteIndexWrittenByNewerVersion() {
        duringEmbedding = () -> {
            jdbc.update("UPDATE article SET content='newer body', updated_at=? WHERE id=?", article.updatedAt.plusSeconds(1), article.id);
            jdbc.update("DELETE FROM article_embedding WHERE article_id=?", article.id);
            jdbc.update("INSERT INTO article_embedding(article_id,chunk_index,chunk_text,vector) VALUES (?,0,'newer index','newer')", article.id);
        };
        service.reindex(article.id);
        assertEquals(java.util.List.of("newer index"), jdbc.queryForList("SELECT chunk_text FROM article_embedding WHERE article_id=?", String.class, article.id));
    }
    @Test void withdrawalRemovesIndexEvenWithoutEmbeddingCredentials() {
        jdbc.update("UPDATE article SET published=false WHERE id=?", article.id);
        var offline = new RetrievalService(embeddings, articles, new ObjectMapper(), "", "http://unused", "model",
            new ArticleIndexWriter(articles, embeddings, transactions));
        offline.reindex(article.id);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM article_embedding WHERE article_id=?", Integer.class, article.id));
    }
    @Test void successReplacesWholeIndex() {
        service.reindex(article.id);
        var chunks = jdbc.queryForList("SELECT chunk_text FROM article_embedding WHERE article_id=? ORDER BY chunk_index", String.class, article.id);
        assertEquals(RetrievalService.chunks(article), chunks);
        assertFalse(chunks.contains("old index"));
    }
    @Test void cachedQueryVectorsStillRankCurrentCandidates() throws Exception {
        service.rank(" body ",java.util.List.of(article));
        article.content="body updated after first query";
        var result=service.rank("body",java.util.List.of(article));
        assertEquals(1,requests.get());
        assertTrue(result.getFirst().snippet().contains("updated after first query"));
        service.rank("body",java.util.List.of());
        assertEquals(1,requests.get());
    }
    @Test void invalidQueryVectorsAreNeverCached() {
        dimensions=3;
        assertThrows(Exception.class,()->service.queryEmbedding("body"));
        assertThrows(Exception.class,()->service.queryEmbedding("body"));
        assertEquals(2,requests.get());
    }
    @Test void queryCacheEvictsAtItsBound() throws Exception {
        for(int i=0;i<129;i++) service.queryEmbedding("query-"+i);
        service.queryEmbedding("query-128"); assertEquals(129,requests.get());
        service.queryEmbedding("query-0"); assertEquals(130,requests.get());
    }
    @Test void durableSubmissionDefersNetworkUntilWorkerAndUsesRealArticleLock() {
        service.setIndexJobs(queue);
        service.reindex(article.id);
        assertEquals(0,requests.get());
        assertEquals("queued",jdbc.queryForObject("SELECT status FROM article_index_job WHERE article_id=?",String.class,article.id));
        new IndexJobWorker(queue,service).tick();
        assertEquals("succeeded",jdbc.queryForObject("SELECT status FROM article_index_job WHERE article_id=?",String.class,article.id));
        assertEquals(RetrievalService.chunks(article),jdbc.queryForList("SELECT chunk_text FROM article_embedding WHERE article_id=? ORDER BY chunk_index",String.class,article.id));
    }
    @Test void durableWithdrawalCancelsQueuedWorkAndRemovesPreviousEmbeddings() {
        service.setIndexJobs(queue); service.reindex(article.id);
        jdbc.update("UPDATE article SET published=false WHERE id=?",article.id);
        service.reindex(article.id); new IndexJobWorker(queue,service).tick();
        assertEquals(0,requests.get());
        assertEquals("superseded",jdbc.queryForObject("SELECT status FROM article_index_job WHERE article_id=?",String.class,article.id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM article_embedding WHERE article_id=?",Integer.class,article.id));
    }
    @Test void rollbackRemovesArticleUpdateAndItsQueuedJob() {
        service.setIndexJobs(queue);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx -> {
            // Enqueue a committed article: no row contention masks the propagation bug.
            service.reindex(article.id);
            tx.setRollbackOnly();
        });
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job",Integer.class));
    }
    @Test void rejectedSummarySubmissionCannotLoseCommittedIndexJob() {
        service.setIndexJobs(queue);
        var summaries=mock(dev.island.ai.ArticleSummaryService.class);
        doThrow(new java.util.concurrent.RejectedExecutionException("summary rejected")).when(summaries).generate(anyLong());
        var articleService=new dev.island.article.ArticleService(articles,mock(org.springframework.data.redis.core.StringRedisTemplate.class),new ObjectMapper(),false,mock(dev.island.stats.StatsService.class),summaries,service,null);
        var input=new dev.island.article.ArticleInput(article.title,article.slug,article.excerpt,"edited body",article.category,article.tags,"",true,false,null);
        assertThrows(java.util.concurrent.RejectedExecutionException.class,()->new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx->articleService.save(article.id,input)));
        assertEquals("edited body",articles.selectById(article.id).content);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job WHERE article_id=?",Integer.class,article.id));
    }
    @Test void startupReconcileQueuesPublishedVersionEvenWhenAnOlderIndexExists() {
        when(embeddings.selectCount(any())).thenReturn(1L);
        service.setIndexJobs(queue); service.backfill();
        assertEquals("queued",jdbc.queryForObject("SELECT status FROM article_index_job WHERE article_id=?",String.class,article.id));
        assertEquals(0,requests.get());
    }
    @Test void malformedProviderNumbersAndZeroVectorsAreRejectedWithoutCaching() {
        for(String value:java.util.List.of("null","\"bad\"","\"0.01\"","0","1e400")) {
            vectorValue=value;
            assertThrows(Exception.class,()->service.queryEmbedding("query-"+value));
            assertThrows(Exception.class,()->service.queryEmbedding("query-"+value));
        }
        assertEquals(10,requests.get());
    }
    @Test void malformedProviderEmbeddingPreservesExistingIndex() {
        vectorValue="null";
        assertEquals("failed",service.indexVersion(article.id,null).status());
        assertOldIndex();
    }
    private dev.island.article.ArticleService durableArticleService() {
        service.setIndexJobs(queue);
        return new dev.island.article.ArticleService(articles,mock(org.springframework.data.redis.core.StringRedisTemplate.class),new ObjectMapper(),false,mock(dev.island.stats.StatsService.class),mock(dev.island.ai.ArticleSummaryService.class),service,null);
    }
    @Test void rolledBackArticleSaveRollsBackItsVersionJob() {
        var articleService=durableArticleService();
        var input=new dev.island.article.ArticleInput(article.title,article.slug,article.excerpt,"rolled back content",article.category,article.tags,"",true,false,null);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx->{ articleService.save(article.id,input); tx.setRollbackOnly(); });
        assertEquals(article.content,articles.selectById(article.id).content);
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job",Integer.class));
        assertEquals(0,requests.get());
    }
    @Test void transactionalWithdrawalJoinsTheExistingArticleLock() {
        var articleService=durableArticleService();
        var input=new dev.island.article.ArticleInput(article.title,article.slug,article.excerpt,article.content,article.category,article.tags,"",false,false,null);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx->articleService.save(article.id,input));
        assertFalse(articles.selectById(article.id).published);
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM article_embedding WHERE article_id=?",Integer.class,article.id));
        assertEquals(0,requests.get());
    }
}
