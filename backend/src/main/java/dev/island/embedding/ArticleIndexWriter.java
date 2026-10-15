package dev.island.embedding;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Only the short, version-checked replacement runs inside a transaction. */
@Service
public class ArticleIndexWriter {
    public record Chunk(String text, String vector) {}
    private final ArticleMapper articles;
    private final ArticleEmbeddingMapper embeddings;
    private final TransactionTemplate transaction;
    private final TransactionTemplate removalTransaction;

    public ArticleIndexWriter(ArticleMapper articles, ArticleEmbeddingMapper embeddings,
                              PlatformTransactionManager transactions) {
        this.articles = articles; this.embeddings = embeddings;
        removalTransaction = new TransactionTemplate(transactions);
        transaction = new TransactionTemplate(transactions);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public boolean replace(Article snapshot, List<Chunk> chunks) {
        if (chunks.isEmpty()) throw new IllegalArgumentException("Index must contain chunks");
        return Boolean.TRUE.equals(transaction.execute(status -> {
            Article current = locked(snapshot.id);
            if (!sameVersion(snapshot, current)) return false;
            embeddings.delete(new QueryWrapper<ArticleEmbedding>().eq("article_id", snapshot.id));
            for (int i = 0; i < chunks.size(); i++) {
                Chunk chunk = chunks.get(i);
                embeddings.insertChunk(snapshot.id, i, chunk.text(), chunk.vector());
            }
            return true;
        }));
    }

    public void removeIfUnpublished(long id) {
        // Join article withdrawal saves, avoiding a second connection waiting on our own row lock.
        removalTransaction.executeWithoutResult(status -> {
            Article current = locked(id);
            if (current != null && !Boolean.TRUE.equals(current.published))
                embeddings.delete(new QueryWrapper<ArticleEmbedding>().eq("article_id", id));
        });
    }

    private Article locked(long id) {
        return articles.selectOne(new QueryWrapper<Article>().eq("id", id).last("FOR UPDATE"));
    }

    private boolean sameVersion(Article snapshot, Article current) {
        return current != null && Boolean.TRUE.equals(snapshot.published) && Boolean.TRUE.equals(current.published)
            && Objects.equals(snapshot.updatedAt, current.updatedAt)
            && Objects.equals(snapshot.title, current.title) && Objects.equals(snapshot.content, current.content)
            && Objects.equals(snapshot.excerpt, current.excerpt) && Objects.equals(snapshot.tags, current.tags);
    }
}
