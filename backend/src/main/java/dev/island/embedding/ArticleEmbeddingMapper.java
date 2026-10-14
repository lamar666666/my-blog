package dev.island.embedding;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ArticleEmbeddingMapper extends BaseMapper<ArticleEmbedding> {

    @Insert("INSERT INTO article_embedding (article_id, chunk_index, chunk_text, vector) VALUES (#{articleId}, #{chunkIndex}, #{chunkText}, CAST(#{vector} AS vector))")
    void insertChunk(@Param("articleId") long articleId, @Param("chunkIndex") int chunkIndex,
                     @Param("chunkText") String chunkText, @Param("vector") String vector);

    /** 每篇文章取余弦距离最小的一块，返回前 limit 篇。distance = 1 - 余弦相似度。 */
    @Select("SELECT article_id, chunk_index, chunk_text, distance FROM (" +
            "SELECT DISTINCT ON (article_id) article_id, chunk_index, chunk_text, (vector <=> CAST(#{qv} AS vector)) AS distance " +
            "FROM article_embedding ORDER BY article_id, distance, chunk_index" +
            ") AS best_chunks ORDER BY distance, article_id LIMIT #{limit}")
    List<Map<String, Object>> nearest(@Param("qv") String qv, @Param("limit") int limit);

    @Select("SELECT article_id, chunk_index, chunk_text FROM article_embedding " +
            "WHERE article_id = #{articleId} AND chunk_index BETWEEN #{lo} AND #{hi} ORDER BY chunk_index")
    List<Map<String, Object>> neighbors(@Param("articleId") long articleId, @Param("lo") int lo, @Param("hi") int hi);
}
