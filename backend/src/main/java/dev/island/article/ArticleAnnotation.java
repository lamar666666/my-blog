package dev.island.article;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 读者在文章段落上留下的批注。 */
@TableName("article_annotation")
public class ArticleAnnotation {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long articleId;
    public Integer paragraphIndex;
    public String quote;
    public String note;
    public String nickname;
    public String ipHash;
    public LocalDateTime createdAt;
}
