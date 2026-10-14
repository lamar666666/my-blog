# 当前代码架构与开发要求

核对日期：2026-10-14。源码基准：`89b01b0`，随后在工作区修复向量候选排序、详情缓存查询和向量重建一致性。本文依据当前仓库代码和部署配置，不代表线上数据库迁移或扩展已经验收。独立构建目录验证后端 97 项测试通过；未新增 PostgreSQL 集成测试，未部署。

## 1. 架构定位

前后端分离的个人博客。前端是 Vue SPA，后端是按业务包拆分的 Spring Boot 单体，使用 MyBatis-Plus。数据库已在源码中从 MySQL 改为 PostgreSQL / ParadeDB。问答采用检索增强生成（RAG）；页面操作采用受限动作协议，由前端执行。

```mermaid
flowchart TD
    Visitor[访客 / 管理员] --> Nginx[Nginx：HTTPS / 静态文件 / API 代理]
    Nginx --> Vue[Vue SPA]
    Nginx --> Boot[Spring Boot 单体]
    Vue -->|同源 API / Session / CSRF| Boot
    Boot --> PG[PostgreSQL 17 / ParadeDB]
    Boot --> Redis[Redis：文章缓存]
    Boot --> MinIO[MinIO：图片对象]
    Boot --> Model[外部聊天模型 / Embedding 服务]
    Boot --> Notify[邮件 / Webhook / Web Push]
    PG --- Search[pg_search BM25 / jieba]
    PG --- Vector[pgvector / HNSW]
```

后端没有拆成微服务，AI 没有使用 LangChain 或 Spring AI 编排。聊天请求由 Java HttpClient 调用兼容接口。桌宠 `lamar-pet` 是独立 Rust 项目，博客只展示介绍、源码和 Release 下载入口。

## 2. 技术栈

以下为依赖清单中的版本声明，不是对上游最新版本的独立核验。

- 前端：Vue `^3.5.43`、TypeScript `~6.0.3`、Vite `^8.3.4`、Vue Router `^5.4.0`、Pinia `^4.0.3`。
- 内容渲染：Markdown-it、DOMPurify、Highlight.js、Mermaid；图标使用 Lucide，岛图使用 Canvas。
- 后端：Spring Boot `4.1.1`、MyBatis-Plus `3.5.17`、Spring MVC / Security / Validation / Redis；Java 编译目标 17，Docker 运行时为 Temurin 21 JRE。
- 数据库：部署声明 `paradedb/paradedb:0.26.1-pg17`，包含 PostgreSQL 17、pgvector 和 pg_search；向量列固定为 1024 维。
- 基础设施：Redis 7、MinIO、Nginx、Docker Compose。生产 MySQL 8 配置仅在 `mysql` profile 下保留，供迁移期使用。
- 测试：后端 JUnit / Spring Boot Test / H2；前端使用 Node test runner，构建时运行 vue-tsc。

聊天模型、Embedding 模型及其服务地址由环境变量配置。配置中的 DeepSeek 与 embedding-3 是默认值，不能据此推断线上实际模型。

## 3. 模块与入口

- `frontend/src/views`：首页、文章列表、文章详情、岛图、项目、随记、关于、后台。
- `frontend/src/api.ts`：API 调用与 CSRF；`stores`：主题和聊天状态；`markdown.ts`：正文安全渲染。
- `frontend/src/assistant`：动作类型、参数校验、状态机、取消、路由检查、访客确认、公开页面能力注册。
- `frontend/src/components/AiChat.vue`：问答面板、意图请求、流式读取、动作执行与操作提示。当前承担较多职责。
- `backend/.../article`：内容管理、搜索、相关推荐、种子内容、RSS / sitemap。
- `backend/.../ai`：统一意图规划、问答、SSE、限流、摘要与取消；`embedding`：切片、向量写入和混合检索。
- `backend/.../security`：管理员会话和 CSRF；`storage`：MinIO 图片；`comment`、`stats`、`notify`、`push`：评论、统计和通知。
- `content/curated`：15 篇技术文章的文件与导入清单。修改 Markdown 文件不会自动更新线上文章，需要导入或后台保存。
- `infra`：本地容器配置；`deploy`：生产 Compose / Nginx；`scripts`：初始化、启动、停止、文章导入。

## 4. 主要实现流程

### 内容发布与阅读

管理员登录 → Session Cookie + CSRF → 校验 ArticleInput → 事务保存 PostgreSQL → 清理旧 / 新 slug 缓存 → 事务提交后异步生成摘要、重建向量。

发布调用通过 Spring 代理进入 `@Async reindex()`，无需等待模型。向量全部生成并通过 1024 维检查后，`ArticleIndexWriter` 才开启独立事务、锁定文章行，核对发布状态、更新时间和参与切片的内容，再删除旧片段并写入新片段。写入失败整体回滚，版本变化则丢弃结果。远程调用期间不持有数据库锁。异步任务在进程内执行，不是持久任务队列；没有增加自动重试。

访客读取时只返回已发布文章。文章详情缓存 TTL 为 5 分钟；Redis 失败继续从数据库读取。前端禁用 Markdown 原始 HTML，使用 DOMPurify 清理结果，Mermaid 使用 strict 模式。

搜索优先使用 BM25 中文分词结果，失败或无命中时走 ILIKE；分类、标签和发布状态继续过滤。标签过滤及部分搜索结果当前在 Java 内存中处理，适合个人博客规模。

### 知识问答

聊天输入 + 有界历史 + 当前公开页面上下文 → `/api/ai/turn` → 返回 `answer / actions / clarify`。

`answer` → `/api/ai/chat/stream` → 检索已发布文章 → 向量和关键词评分融合 → 选择最多 3 篇文章、命中片段及站点资料 → 调用模型 → SSE 返回检索进度、引用来源、回答增量与结束事件。

文章按约 400 字切片；正常检索权重为向量 0.7、关键词 0.3。Embedding 不可用时回退关键词；请求失败会暂时停用向量调用。取消和超时会中断上游流。Nginx 的 SSE 路径关闭缓冲，代理超时 130 秒。

默认 AI 限额为每 IP 滚动 5 分钟 30 次、全站每天 1000 次，按上海时区重置。意图识别后进入问答，通过 120 秒的一次性续接避免同一轮被重复扣限额。被限流拒绝的请求不消耗额度；AI 限流与评论限流独立。

### 站内页面操作

`actions` → 后端严格校验动作与目标 → 前端再次校验 → ActionController 逐步执行 → 等待页面 / 数据就绪 → 校验实际结果 → 更新进度。

当前有 13 种动作：搜索、打开文章、打开公开页面、定位文章小节、滚动到页面区域、切换主题、筛选分页、展示评论、预填评论、复制链接、岛图选文、打开项目入口、打开游戏入口。每个计划最多 8 步。

执行中显示流光边框、光标和状态提示；移动端可折叠为操作条。检测到面板之外的点击、键盘、滚轮或触摸会暂停；恢复前重新检查路由和文章上下文。停止 / 暂停通过 AbortSignal 和任务代次拒绝过期结果。

这是博客内部的受控操作能力。它不能接管其他网站或整个浏览器，也不能执行任意 JavaScript、任意选择器、后台管理或自动玩游戏。

### 图片与评论

管理员上传 → 校验 5 MB、文件签名、可解码性和尺寸 → UUID 对象名 → MinIO → 返回 `/api/images/...`；图片通过后端读取，不要求公开桶，不接受 SVG。

访客评论 → 已发布文章检查 → 独立限流 / 长度 / 推广规则 / AI 审核 → 写入数据库 → 尝试通知。回复最多两层。AI 只预填评论，真正发布仍需访客点击确认。

## 5. 必须保持的要求

1. **表达准确**：正文先给结论或具体问题，保留必要解释，删除套话；未实现能力、未经测量的性能数字不能写成事实。遵守 `content/STYLE.md`。
2. **明亮优先**：默认亮色、暗色可切换；移动端不能被正文、URL、代码或表格撑宽。横向滚动限制在代码 / 表格内部。
3. **操作可控**：全站指访客侧公开页面；新增能力必须注册类型、前后端校验、目标和执行结果。评论发布、外链、下载保留访客确认；手动操作能够暂停，停止后不能发生迟到操作。
4. **数据与权限**：草稿不公开；管理写入必须认证；保留 CSRF、HttpOnly Cookie、BCrypt 和内容清理。凭据放在被忽略的环境文件中，不放进前端、文章或日志。
5. **部署可回退**：生产数据库、Redis 与 MinIO 数据持久化；对外开放 Nginx 80 / 443，MinIO 控制台仅绑定回环地址。迁移前备份，不能将新的 PostgreSQL schema 直接当作 MySQL 升级脚本。
6. **检索配置匹配**：数据库需要对应 pg_search / jieba 和 pgvector 扩展，Embedding 服务必须支持配置的模型且输出 1024 维；仅有聊天 API Key 不代表向量接口可用。
7. **如实验收**：代码、单元测试、真实数据库验证、浏览器验证、线上发布分开记录，不能相互替代。

## 6. 本次核对发现的限制

### 已修复：向量候选选择

`ArticleEmbeddingMapper.nearest()` 已改为内层取每篇文章的最佳片段，外层按 distance 排序后限量，同分使用 article_id 保证稳定顺序。新增回归用预计算距离验证 25 篇文章中取最相关的 20 篇及每篇最佳片段；不验证 PostgreSQL 扩展或索引执行计划。

### 已修复：索引重建一致性

`RetrievalService.doReindex()` 已改为先构建完整新片段，再交给 `ArticleIndexWriter` 在短事务内锁定文章、校验版本并替换。远程失败或非法维度保留旧索引；部分写入失败回滚；旧任务不能恢复撤稿、已删除文章的向量，也不能覆盖新版本索引。撤稿清理不依赖 Embedding 凭据是否可用。回归验证使用 H2 事务和本地模拟模型，不验证 PostgreSQL 向量扩展。

### 验证缺口：PostgreSQL 集成测试

现有 API 测试使用 H2 `MODE=MySQL` 和测试专用 schema；Surefire 还配置 SQL 初始化错误继续执行。这些测试不验证 pg_search 语法、jieba、pgvector、HNSW 或真实 PostgreSQL ILIKE 行为。生产启动的 schema 会直接创建扩展和索引；扩展不存在或权限不足时，检索回退逻辑不能保证应用仍能启动。

### 当前规模限制

- `ArticleService.publicArticle()` 已改为仅先查 id / updated_at 和发布状态，缓存命中不再查询全文；缓存缺失、损坏或版本变化时再查询正文。未发布文章继续返回 404，Redis 故障继续回退数据库。缓存未命中时会有两次查询，这是保留发布状态检查的取舍。
- AI 限额及问答续接保存在 JVM 内存中，重启清零，多实例不共享。扩容时需要统一配额存储。
- 检索 / 意图规划会加载已发布目录或全文候选；BM25 列表最多取 200 个候选。这不是面向大规模知识库的分页检索架构。
- `AiChat.vue` 集成职责较多，后续动作继续增加时适合拆分问答、执行适配器和展示逻辑。
- `prefers-reduced-motion` 下流光边框仍保留旋转，只是减速；如严格遵守减少动态效果，应改为静态状态提示。

## 7. 文档需要同步的地方

README 和早期设计文档仍存在 MySQL、11 篇文章、未配置生产域名等旧描述，与当前 PostgreSQL 配置、15 篇技术文章清单和 HTTPS 部署配置不一致。旧设计文档属于历史记录，不能作为当前实现的唯一依据；README 应更新为当前运行方式。

向量排序、详情缓存和索引重建一致性已在本地修复；其他限制仍未处理。
