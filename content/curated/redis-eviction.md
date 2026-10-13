## TTL 与淘汰策略

TTL 控制单个键的有效期；maxmemory 与 maxmemory-policy 控制内存达到限制后的处理方式。只设置 TTL，不能保证大量写入时内存不会迅速增长。

Redis 7 常用策略：

- `noeviction`：不淘汰键，内存不足时相关写入报错，已有数据仍可读取。
- `allkeys-lru`：从所有键中淘汰近期较少使用的键。
- `allkeys-lfu`：从所有键中淘汰访问频率较低的键。
- `volatile-lru`：仅从设置过期时间的键中选择。

缓存数据必须可重建。若实例还保存其他业务的不可丢失数据，不能直接修改全局策略；优先分离实例。

## 独立测试实例

```bash
docker run -d --name redis-eviction-lab \
  -p 127.0.0.1:6380:6379 \
  redis:7 \
  redis-server --maxmemory 64mb --maxmemory-policy allkeys-lru
```

64MB 是实验配置。使用独立容器，不修改现有共享 Redis。

## 检查指标

```bash
docker exec redis-eviction-lab redis-cli INFO memory
docker exec redis-eviction-lab redis-cli INFO stats
docker exec redis-eviction-lab redis-cli CONFIG GET maxmemory-policy
```

关注 used_memory、evicted_keys、expired_keys、keyspace_hits、keyspace_misses。统计值通常累计，比较时使用时间段内增量。

持续写入新键，同时反复读取一组热点键，记录淘汰量、命中率、数据库请求量和错误。命中率高不代表数据正确，旧缓存可能已经不允许公开读取。

## 应用回退

缓存未命中或连接失败时，从数据库读取；成功读取正文后，缓存写入失败不应使整个请求失败。设置连接及命令超时，避免请求长期等待不可用缓存。

撤回文章要失效缓存并验证公开状态，不能等 TTL 到期才停止公开。事务提交、并发重建和缓存版本都影响一致性。

## 容器限制

容器内存限制约束整个进程，Redis maxmemory 不是进程占用的绝对上限。需要为持久化、复制、缓冲和其他开销留余量。

根据峰值和增长趋势调整容量，不要把服务器剩余内存全部分给缓存。重启、键消失和写入失败都应有对应测试。

## 参考

- [Redis：Key eviction](https://redis.io/docs/latest/develop/reference/eviction/)
- [Redis：INFO](https://redis.io/docs/latest/commands/info/)
