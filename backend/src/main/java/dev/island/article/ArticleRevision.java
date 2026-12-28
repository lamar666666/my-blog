package dev.island.article;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 编辑文章前保存的历史快照，可在后台恢复。 */
@TableName("article_revision")
public class ArticleRevision {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long articleId;
    public String title;
    public String slug;
    public String excerpt;
    public String content;
    public String category;
    public String tags;
    public String cover;
    public Boolean published;
    public Boolean featured;
    public LocalDateTime savedAt;
}
