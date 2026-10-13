package dev.island.embedding;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("article_embedding")
public class ArticleEmbedding {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long articleId;
    public Integer chunkIndex;
    public String chunkText;
    public String vector;
}
