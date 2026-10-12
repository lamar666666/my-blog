package dev.island.article;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;

@Mapper
public interface ArticleMapper extends BaseMapper<Article> {
    @Select("SELECT COUNT(*) FROM app_metadata WHERE setting_key = 'seed-initialized'")
    int seedMarkerExists();
    @Insert("INSERT INTO app_metadata (setting_key, setting_value) VALUES ('seed-initialized', 'true')")
    void markSeedInitialized();
}
