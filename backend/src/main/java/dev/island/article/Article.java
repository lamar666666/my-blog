package dev.island.article;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import java.time.LocalDateTime;

public class Article {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String title;
    public String slug;
    public String excerpt;
    public String aiSummary;
    public String content;
    public String category;
    public String tags;
    public String cover;
    public Boolean published;
    public Boolean featured;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
    public LocalDateTime publishedAt;
    /** 定时发布时间；为空表示不参与定时发布。 */
    public LocalDateTime publishAt;
    @TableField(exist = false)
    public Integer readingMinutes;
    @TableField(exist = false)
    public Long views;
    @TableField(exist = false)
    public String snippet;
}
