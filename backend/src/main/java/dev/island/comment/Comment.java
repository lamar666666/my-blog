package dev.island.comment;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import java.util.List;

@TableName("article_comment")
public class Comment {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long articleId;
    public Long parentId;
    public String nickname;
    public String content;
    public String ipHash;
    public LocalDateTime createdAt;
    @TableField(exist = false)
    public String parentNickname;
    @TableField(exist = false)
    public String articleTitle;
    @TableField(exist = false)
    public List<Comment> replies;
}
