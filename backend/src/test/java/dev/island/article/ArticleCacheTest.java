package dev.island.article;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import dev.island.stats.StatsService;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ArticleCacheTest {
    private final ArticleMapper mapper = mock(ArticleMapper.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final StatsService stats = mock(StatsService.class);
    private final ObjectMapper json = new ObjectMapper();
    private ArticleService service;

    @BeforeEach void setup() {
        when(redis.opsForValue()).thenReturn(values);
        when(stats.views("cached")).thenReturn(42L);
        service = new ArticleService(mapper, redis, json, true, stats, null, null, null);
    }
    private Article article(String body) {
        Article a = new Article();
        a.id = 1L; a.slug = "cached"; a.published = true;
        a.updatedAt = LocalDateTime.of(2026, 10, 14, 12, 0); a.content = body;
        return a;
    }
    @Test void cacheHitChecksPublicationWithoutLoadingBody() {
        Article cached = article("cached body");
        when(mapper.selectOne(any())).thenReturn(article(null));
        when(values.get("island:article:cached")).thenReturn(json.writeValueAsString(cached));
        Article result = service.publicArticle("cached");
        assertEquals("cached body", result.content);
        assertEquals(42L, result.views);
        ArgumentCaptor<QueryWrapper<Article>> query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper, times(1)).selectOne(query.capture());
        assertEquals("id,updated_at", query.getValue().getSqlSelect());
    }
    @Test void unpublishRejectsEvenWhenRedisContainsOldBody() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(values.get(anyString())).thenReturn(json.writeValueAsString(article("private now")));
        assertEquals(404, assertThrows(ResponseStatusException.class,
            () -> service.publicArticle("cached")).getStatusCode().value());
    }
    @Test void changedVersionLoadsFreshBodyAndReplacesCache() {
        Article current = article("new body"); current.updatedAt = current.updatedAt.plusSeconds(1);
        when(mapper.selectOne(any())).thenReturn(current, current);
        when(values.get(anyString())).thenReturn(json.writeValueAsString(article("old body")));
        assertEquals("new body", service.publicArticle("cached").content);
        verify(mapper, times(2)).selectOne(any());
        verify(values).set(eq("island:article:cached"), contains("new body"), any(java.time.Duration.class));
    }
    @Test void redisFailureStillReadsDatabase() {
        when(mapper.selectOne(any())).thenReturn(article(null), article("db body"));
        when(values.get(anyString())).thenThrow(new IllegalStateException("redis unavailable"));
        assertEquals("db body", service.publicArticle("cached").content);
    }
    @Test void corruptedCacheFallsBackToDatabase() {
        when(mapper.selectOne(any())).thenReturn(article(null), article("db body"));
        when(values.get(anyString())).thenReturn("{broken");
        assertEquals("db body", service.publicArticle("cached").content);
    }
    @Test void disabledCacheLoadsBodyInSingleQuery() {
        service = new ArticleService(mapper, redis, json, false, stats, null, null, null);
        when(mapper.selectOne(any())).thenReturn(article("db body"));
        assertEquals("db body", service.publicArticle("cached").content);
        verify(mapper, times(1)).selectOne(any());
        verifyNoInteractions(redis);
    }
}
