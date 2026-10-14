package dev.island.embedding;

import java.sql.DriverManager;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VectorCandidateOrderTest {
    @Test void ranksBestChunkPerArticleGloballyBeforeLimiting() throws Exception {
        // Execute the mapper's selection/order in H2 using precomputed distances.
        // This checks ranking and limit semantics, not PostgreSQL vector operators/extensions.
        String sql = String.join(" ", ArticleEmbeddingMapper.class.getMethod("nearest", String.class, int.class)
            .getAnnotation(Select.class).value())
            .replace("(vector <=> CAST(#{qv} AS vector))", "distance")
            .replace("#{limit}", "20");
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:vector-order;DB_CLOSE_DELAY=-1")) {
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE TABLE article_embedding (article_id BIGINT, chunk_index INT, chunk_text VARCHAR, distance DOUBLE)");
                for (int id = 1; id <= 25; id++) {
                    statement.execute("INSERT INTO article_embedding VALUES (" + id + ",0,'worse',0.99), (" + id + ",1,'best'," + (1 - id / 100.0) + ")");
                }
                try (var result = statement.executeQuery(sql)) {
                    for (int expected = 25; expected >= 6; expected--) {
                        assertTrue(result.next());
                        assertEquals(expected, result.getLong("article_id"));
                        assertEquals(1, result.getInt("chunk_index"));
                    }
                    assertFalse(result.next());
                }
            }
        }
    }
}
