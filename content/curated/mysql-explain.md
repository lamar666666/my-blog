> **官方文档导读** · 来源：Oracle MySQL 文档团队。本文由本站整理，不是原文转载。整理于 2026-10-12。

## 为什么值得读

`EXPLAIN` 用于查看 MySQL 计划怎样执行查询，包括表的访问顺序和相关访问方式。它能为索引与查询结构的调整提供依据。[阅读原文：Optimizing Queries with EXPLAIN](https://dev.mysql.com/doc/refman/8.0/en/using-explain.html)

## 从一个真实查询开始

以下是本站针对文章列表编写的练习：

```sql
EXPLAIN
SELECT id, title, published_at
FROM article
WHERE published = TRUE
ORDER BY published_at DESC
LIMIT 12;
```

## 怎么读，怎么验证

先关注访问方式、实际选择的索引、估计扫描行数与额外操作。不要只看到“使用索引”就认为查询一定足够快。

本站建议：记录原查询、执行计划和实际耗时，再改变一个条件或索引进行对比。小样本与真实数据分布可能产生不同计划，结论需要回到具体负载验证。

## 留一个问题

文章增加到十万条后，分页查询会读多少数据？带着这个问题读文档，比一次性给所有字段加索引更有针对性。
