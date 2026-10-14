package dev.island.article;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;

@Mapper
public interface ArticleMapper extends BaseMapper<Article> {
    @Select("SELECT COUNT(*) FROM app_metadata WHERE setting_key = 'seed-initialized'")
    int seedMarkerExists();
    @Insert("INSERT INTO app_metadata (setting_key, setting_value) VALUES ('seed-initialized', 'true')")
    void markSeedInitialized();

    /** pg_search BM25 全文检索：返回 {id, score}，按相关度降序。 */
    @Select("SELECT id, pdb.score(id) AS score FROM article " +
            "WHERE title ||| #{q}::pdb.jieba OR excerpt ||| #{q}::pdb.jieba " +
            "OR tags ||| #{q}::pdb.jieba OR content ||| #{q}::pdb.jieba " +
            "ORDER BY score DESC LIMIT #{limit}")
    List<Map<String, Object>> searchBm25(@Param("q") String query, @Param("limit") int limit);
}
