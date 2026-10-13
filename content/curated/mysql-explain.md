## EXPLAIN 看什么

先检查访问方式、实际索引和估计扫描量，再判断是否需要调整查询或索引。

- `type`：访问方式。ALL 表示全表扫描，但小表全扫不一定更慢。
- `possible_keys`：可能使用的索引。
- `key`：实际选择的索引，NULL 表示未使用。
- `rows`：估计扫描行数，不是本次实际扫描量。
- `filtered`：预计满足条件的比例。
- `Extra`：额外操作。Using filesort 表示额外排序，不必然表示排序写入磁盘。

## 文章列表查询

```sql
EXPLAIN
SELECT id, title, published_at
FROM article
WHERE published = TRUE
ORDER BY published_at DESC, id DESC
LIMIT 12;
```

在代表性数据上记录执行计划与耗时。十几条数据的计划不能直接说明十万条数据的表现。

## 联合索引

在测试库比较以下候选索引：

```sql
CREATE INDEX idx_article_public_time
ON article (published, published_at, id);
```

首列用于发布状态等值过滤，后续列对应排序。列顺序影响可服务的查询；索引包含某字段，不等于所有该字段查询都能有效使用它。

查询还需要 title，它不在这个显式索引里，不能把使用索引等同于覆盖索引。InnoDB 二级索引中包含主键，但不自动包含其他业务列。

索引增加空间和写入维护成本。是否加入标题以减少回表，需要结合字段长度、查询频率和写入负载测量。

## 包含匹配

`LIKE '%关键词%'` 通常不能用普通 B-tree 索引完成前缀定位。时间排序索引也不能自动加速任意子串搜索。

先限定搜索字段及最大结果数；数据规模上升后，再评估全文索引或搜索服务。搜索语义发生变化时，要同步调整客户端和测试。

## 深分页

```sql
EXPLAIN
SELECT id, title, published_at
FROM article
WHERE published = TRUE
ORDER BY published_at DESC, id DESC
LIMIT 12 OFFSET 12000;
```

OFFSET 越大，跳过记录的成本可能越高。仅要求下一页时，可使用上一页最后一条记录作为游标：

```sql
SELECT id, title, published_at
FROM article
WHERE published = TRUE
  AND (published_at < :last_time
       OR (published_at = :last_time AND id < :last_id))
ORDER BY published_at DESC, id DESC
LIMIT 12;
```

冒号参数由数据访问层绑定。游标分页不直接支持任意页码跳转；不能替换 SQL 后仍保留原来的随机跳页承诺。

## 验证

固定查询、数据、缓存状态与环境，比较多次结果。MySQL 8.0.18+ 的 EXPLAIN ANALYZE 会执行查询，使用前应确认成本。

同时检查返回结果、草稿隔离、排序和分页行为。本文没有提供未测量的性能提升数字。

## 参考

- [MySQL：Optimizing Queries with EXPLAIN](https://dev.mysql.com/doc/refman/8.0/en/using-explain.html)
- [MySQL：Multiple-Column Indexes](https://dev.mysql.com/doc/refman/8.0/en/multiple-column-indexes.html)
