## 公开查询条件

公开文章列表必须固定 `published = true`。关键词、分类属于用户筛选条件，不能让它们覆盖权限条件。

```java
QueryWrapper<Article> query = new QueryWrapper<>();
query.eq("published", true);
if (keyword != null && !keyword.isBlank()) {
    String term = keyword.trim();
    query.and(group -> group
        .like("title", term)
        .or().like("excerpt", term)
        .or().like("tags", term));
}
if (category != null && !category.isBlank()) {
    query.eq("category", category.trim());
}
query.orderByDesc("published_at").orderByDesc("id");
```

对应逻辑是 `published = true AND (title LIKE ? OR excerpt LIKE ? OR tags LIKE ?)`。若直接在外层接 `or()`，摘要匹配的草稿可能绕过发布条件。

## 值与 SQL 结构

`eq`、`like` 等方法中的值通过参数绑定处理。列名、排序方向和原始 SQL 片段仍由后端控制。

前端可以提交 `sort=latest`，后端映射到固定排序；不要接收任意 ORDER BY、列名或 WHERE 片段。使用 `apply`、`last`、`*Sql` 方法时，检查其参数是否包含用户输入，不能因为用了 Wrapper 就认为任意拼接都安全。

LIKE 的 `%`、`_` 是通配符。参数绑定防止值变成 SQL 结构，不会自动改变匹配语义。需要字面搜索时，根据数据库和 SQL 模式处理转义，并测试百分号、下划线及反斜杠。

## 分页限制

```java
int safePage = Math.max(1, page);
int safeSize = Math.max(1, Math.min(30, size));
long offset = (long) (safePage - 1) * safeSize;
query.last("LIMIT " + safeSize + " OFFSET " + offset);
```

这里仅拼接服务端计算的整数和固定模板。总数查询使用相同过滤条件，但不能携带 LIMIT。使用分页插件时，必须安装并配置插件；Page 对象本身不保证查询已分页。

## 稳定排序

发布时间相同时，以 ID 作为次级排序字段。偏移分页在持续新增数据时仍可能重复或遗漏跨页记录；需要稳定连续读取时，改用时间与 ID 组合游标，并调整客户端约定。

## 结果与性能

列表只返回卡片需要的字段，详情才返回完整正文。Wrapper 不会自动优化 SQL，性能问题仍要检查最终 SQL、执行计划、索引和数据分布。

## 回归测试

创建一篇已发布文章和一篇草稿，使两者摘要都含相同关键词：匿名搜索只能返回已发布记录。继续覆盖空关键词、分类组合、特殊字符、同时间排序和分页上限。

## 参考

- [MyBatis-Plus：条件构造器](https://baomidou.com/guides/wrapper/)
