package dev.island;

import dev.island.article.ArticleMapper;
import dev.island.article.SeedContent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:seed;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa", "spring.datasource.password=", "app.admin.password=test-password", "app.minio.username=test", "app.minio.password=testpassword", "app.cache-enabled=false"})
class SeedContentTest {
    @Autowired ArticleMapper mapper;
    @Autowired SeedContent seed;
    @Test void deletingEveryArticleDoesNotResurrectSamplesOnRestart() {
        assertEquals(4, mapper.selectCount(null));
        mapper.delete(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>());
        seed.run();
        assertEquals(0, mapper.selectCount(null));
    }
}
