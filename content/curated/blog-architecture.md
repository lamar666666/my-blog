## 技术栈

前端采用 Vue 3、TypeScript、Vite、Vue Router 和 Pinia；后端采用 Spring Boot、Spring Security、MyBatis-Plus。MySQL 保存文章，Redis 提供缓存接口，MinIO 保存上传图片。

## 请求链路

```text
浏览器 → Nginx → /api → Spring Boot
                       ├─ MySQL：文章、发布状态
                       ├─ Redis：正文缓存
                       └─ MinIO：图片对象
```

前后端同源，登录使用 HttpOnly 会话 Cookie；修改状态的请求携带 CSRF 令牌。公开接口只返回已发布文章。

## 文章数据

文章包含标题、slug、摘要、Markdown 正文、分类、标签、封面、发布及精选状态。slug 唯一，时间字段由服务端设置。列表不返回完整正文，但根据正文长度估算阅读时长。

后台通过独立管理接口创建、更新和删除文章。草稿对匿名访问返回 404，发布后可公开读取，撤回后立即停止公开。

## Markdown 与图片

前端关闭 Markdown 内嵌 HTML，再用 DOMPurify 清理渲染结果。代码按需注册高亮语言。

上传支持 PNG、JPEG、WebP，限制 5MB，并检查格式、解码结果和尺寸。MinIO 桶不直接公开，图片通过 `/api/images/{name}` 读取。

## 当前限制

- 公开文章查询先读取完整 MySQL 记录，再检查 Redis。它保证最新发布状态，但尚未减少正文的数据库读取，不能据此声称缓存已带来性能提升。
- 搜索使用 LIKE，数据规模扩大后需要重新评估。
- 前端为 SPA，首屏与搜索引擎收录还可以评估预渲染或 SSR。
- 容器数据卷不等同于异地备份。

优化应有测量和回归测试，不以组件数量或技术名词数量作为目标。

## 验证项

草稿隔离、发布与撤回、输入校验、slug 冲突、登录、CSRF、图片上传及拒绝非法文件、重启后的数据保留。部署和内容导入命令见仓库 README。
