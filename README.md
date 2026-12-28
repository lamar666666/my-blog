# ISLAND · 孤岛

一个默认明亮、可切换暗夜的个人技术博客兼「数字花园」。前台是 Vue 3 单页应用，后端是 Spring Boot 单体；集成悬浮孤岛首页、文章阅读、知识群岛岛图、全站 AI 助手、AI 圆桌、段落批注、语音朗读、可运行代码示例与 MCP 接口。

- 线上地址：<http://118.89.203.87/>（当前 HTTP / 80 端口）
- 管理后台：<http://118.89.203.87/admin>

---

## 功能

### 视觉与首页

- 明亮 / 暗色双主题，记住访客选择；移动端自适应。
- 首页悬浮孤岛插画：缓慢漂移的云雾、视差与滚动进入效果；按访客本地时间切换清晨 / 白天 / 傍晚 / 夜晚光线。
- 左下角「海风」环境音：Web Audio 实时合成海浪与风声，无音频文件。
- 玻璃浮层导航、卡片指针倾斜、滚动入场、页面/搜索过渡；触屏关闭倾斜，`prefers-reduced-motion` 下关闭位移与连续动画。

### 文章与阅读

- 文章列表、分类、标签、关键词搜索、分页、精选、详情与相关推荐。
- Markdown 渲染：代码高亮（Java / JS / TS / SQL / JSON / Bash / XML / CSS 等）、Mermaid 图表、桌面目录、阅读进度、阅读时长；禁用原始 HTML 并用 DOMPurify 清理。
- **可运行代码块**：Markdown 中写 ```` ```html run ```` 或 ```` ```demo ````，页面里会出现「运行预览」按钮，在沙箱 iframe（`sandbox="allow-scripts"`）中执行 HTML/JS 示例。
- **听文章**：标题下方有语音播放条，逐段朗读标题、AI 摘要和正文（跳过代码块 / 表格 / 互动示例），支持暂停/继续/停止、0.9x/1x/1.25x 语速、章节跳转、当前段落高亮跟随；后端按「声音+文本」缓存 MP3（默认「小美」女声，另可选晓晓等神经语音）。
- **划词即问 + 段落批注**：选中正文 2–300 字会弹出工具条，可让 AI 解释、翻译，或写一条公开批注。批注存服务端，对应段落带绿线与引用高亮，目录下方集中展示并可点击跳转。
- 评论系统：两层回复、单独限流、推广/链接规则、AI 内容审核、可选 Web Push 通知。

### 岛图 2.0：知识群岛

- 文章按分类落在可漫游的岛屿地标上（Canvas 昼夜场景，桌面/移动端自适应）。
- 后端 `GET /api/atlas/graph` 计算文章关系：共同标签、同分类、主题词重合；数据库里有 1024 维向量时额外叠加余弦相似度。
- 岛图用流动虚线绘制「知识桥」，每篇最多连接两条最强关系；点开岛屿显示「相连的岛 · 为什么相关」。
- 支持**阅读路线**（按分类聚合，带已访标记，进度存在浏览器 localStorage）和「随便逛逛」随机登岛。

### AI 能力

- **全站智能体助手**：回答站内问题、检索已发布文章（BM25 + 可选向量混合检索 + 跨片段证据）、流式输出、引用来源。支持受控的**页面操作**（搜索、打开文章/页面、切换主题、筛选、滚动定位、岛图选文、打开项目/游戏等），每个计划有步骤上限，执行中可暂停/停止，超过上下文或权限的操作会被前后端双重校验拒绝。
- **AI 圆桌**：`/roundtable` 让多个 Agent 角色围绕话题公开讨论，SSE 实时推送，共享黑板记忆。
- **AI 写作**：后台生成提纲、润色、起标题、建议标签；文章保存后异步生成摘要与索引。
- 模型通过环境变量配置；118 线上使用 **OpenCode Go** 套餐的 `deepseek-v4.1-flash`。Embedding 可选：未配置时自动退化为 BM25/关键词检索（当前线上即此模式）。
- 限流：每 IP 5 分钟窗口 + 全站每日额度，按上海时区重置；聊天取消/超时会中断上游请求。

### 面向 AI Agent 的接口

- **MCP Server**：`POST /api/mcp`（无状态 Streamable HTTP，JSON-RPC 2.0），提供工具：
  `search_articles`、`get_article`、`list_articles`、`get_site_info`。支持 `initialize`、`ping`、`tools/list`、`tools/call`。
- **`llms.txt`**：`GET /llms.txt` 输出站点说明、接口与全部文章索引，方便 AI 阅读器与爬虫。
- 另有 `/sitemap.xml`、`/rss.xml` 与传统 REST API（`/api/articles` 等）。

### 后台管理

- 管理员登录（Session + HttpOnly Cookie + CSRF + BCrypt），文章创建/编辑/删除、草稿、发布、撤回、首页精选。
- **定时发布**：草稿可设置未来时间，后台任务每 30 秒扫描，到点自动发布并触发摘要/索引。
- **版本历史**：每次保存前自动留档（最近 30 个版本），可预览并一键恢复。
- 图片上传到 MinIO（最大 5 MB，校验文件签名与可解码性，拒绝 SVG），经后端读取私有桶图片。
- 评论与批注管理、访问统计（近 14 天 PV/UV 与热门文章）、Web Push 订阅、助手执行记录页面。

### 其他

- **PWA / 离线阅读**：`manifest.webmanifest` + Service Worker，缓存单页外壳、静态资源与已读公开接口（需 HTTPS 或 localhost；纯 HTTP 下浏览器不会启用）。
- 响应式布局、SEO 元信息、站点地图、RSS、每日访问统计、文章种子内容、示例数据可导入替换。

---

## 技术架构

### 技术栈

| 层 | 选型 |
| --- | --- |
| 前端 | Vue `^3.5.43`、TypeScript `~6.0.3`、Vite `^8.3.4`、Vue Router `^5.4.0`、Pinia `^4.0.3` |
| 内容与交互 | Markdown-it、DOMPurify、Highlight.js、Mermaid、Lucide、Canvas（岛图）、Web Audio（环境音） |
| 后端 | Spring Boot `4.1.1`（MVC / Security / Validation / Data Redis / Mail）、MyBatis-Plus `3.5.17`、MinIO SDK `8.6.0`、Java 21 |
| 数据库 | PostgreSQL 17 + ParadeDB：`pg_search` BM25（jieba 分词）+ `pgvector`（1024 维，HNSW） |
| 缓存 / 对象存储 | Redis 7（文章缓存）、MinIO（图片对象） |
| AI / 语音 | OpenCode Go 兼容 Chat API（`deepseek-v4.1-flash`）；TTS sidecar（百度翻译 TTS 默认 + Edge 神经语音可选，Python + `edge-tts`） |
| 部署 | Docker Compose、Nginx（SPA 回退、`/api` 代理、SSE 关闭缓冲、`llms.txt`/sitemap/RSS 转发） |
| 测试 | 后端 JUnit / Spring Boot Test / H2（MySQL 模式）；前端 Node test runner + `vue-tsc` |

### 架构图

```text
访客 / 管理员
      │
      ▼
Nginx :80 / :443  ──  静态资源（Vue SPA，SPA 路由回退）、/api 反向代理、SSE 关闭缓冲
      │
      ├──▶ Vue 3 SPA（Vue 3.5 + TypeScript 6 + Vite 8 + Pinia 4 + Vue Router 5）
      │       └── 同源 /api 调用（Session Cookie + CSRF）
      │
      └──▶ Spring Boot 4.1 单体（MyBatis-Plus、Spring Security、Java 21）
              ├──▶ PostgreSQL 17（ParadeDB）
              │       ├── pg_search：BM25 中文全文检索（jieba 分词）
              │       └── pgvector：1024 维向量，HNSW 索引（可选）
              ├──▶ Redis 7：文章详情缓存（故障时回退数据库）
              ├──▶ MinIO：图片对象存储（后端代理读取私有桶）
              ├──▶ TTS Sidecar :8811：百度 TTS（默认）/ Edge 神经语音，音频落盘缓存
              ├──▶ 外部模型：OpenCode Go 兼容 Chat API（deepseek-v4.1-flash）
              ├──▶ Embedding 服务（可选；未配置时检索退回 BM25 + 关键词）
              └──▶ Web Push / 邮件 / Webhook · MCP / llms.txt / RSS / sitemap
```

后端是按业务包拆分的单体，没有引入 LangChain / Spring AI 编排：问答、工具调用、检索融合与受限页面操作都在自有 Java 代码 + 前端状态机里实现，通过 Java `HttpClient` 调用兼容 OpenAI 的模型接口。

### 关键流程

- **文章发布与读取**：管理员保存 → 事务写 PostgreSQL → 清理旧/新 slug 缓存 → 提交事务后异步生成摘要、入队重建向量（远程 Embedding 期间不持锁）→ 独立短事务校验版本并替换切片。访客只读已发布文章；详情缓存 5 分钟，缓存优先校验 `id/updated_at/发布状态`，Redis 失败直接读数据库。
- **搜索**：优先 `pg_search` BM25（jieba），无命中/不可用时回退 SQL `ILIKE`；标签与部分筛选在 Java 内完成。配置了 Embedding 时，向量与关键词按 RRF 融合并重排；Embedding 不可用或未配置时只用关键词。
- **AI 问答**：前端 `/api/ai/turn` 先做意图/计划规划 → `/api/ai/chat/stream` SSE 流式回答：加载已发布文章 → 混合检索取最多 3 篇片段与站点资料 → 调模型 → 推送进度、引用（meta）、增量文本与完成事件；取消/超时中断上游流。页面操作经后端校验后由前端 `ActionController` 逐步执行并回读验证。
- **语音朗读**：前端逐段请求 `POST /api/tts` → 后端按 `sha256(voice + text)` 查 `/data/my-blog/data/tts` 缓存 → 未命中由 `myblog-tts` 调 TTS 引擎（默认百度翻译 TTS，Edge 神经语音串行 + 重试）→ 写缓存并返回 `audio/mpeg`；前端用 `<audio>` 播放并顺序预取后文。
- **批注 / 版本 / 定时发布**：批注与评论有独立限流、昵称/内容长度校验与 AI 审核；`article_revision` 在每次编辑前存快照；`article.publish_at` 由 `@Scheduled` 任务到点转发布，并触发缓存失效、索引与摘要。
- **安全**：管理员接口需认证；公开写入接口（评论、批注、AI、TTS）独立限流；CSRF 防护（MCP 为无状态接口单独豁免）；上传校验签名/可解码性/大小且不接受 SVG；凭据仅放在 `.env` / 部署环境，不入库、不进前端。
- **部署拓扑（118）**：`myblog-frontend`（Nginx，映射 80）、`myblog-backend`、`myblog-postgres`、`myblog-redis`、`myblog-minio`、`myblog-tts`。数据在 `/data/my-blog/data/`，配置在 `/data/my-blog/deploy/`。

### 代码结构

```text
frontend/
  src/
    views/            首页、文章、岛图、圆桌、项目、随记、关于、后台、助手记录
    components/       AiChat、IslandMap、ListenPlayer、AmbientSound、CommentSection 等
    assistant/        动作协议/校验、会话状态机、SSE、站点能力
    atlas/            岛图布局、取景、Canvas 绘制、选文
    stores/           theme（主题）、chat（助手状态）
    markdown.ts       Markdown 渲染、Mermaid、可运行示例挂载
    api.ts / uuid.ts / clipboard.ts / styles.css
  public/             图片、Manifest、sw.js、图标
backend/
  src/main/java/dev/island/
    article/          文章、搜索、相关、摘要种子、版本、批注、定时发布、SEO、岛图关系
    ai/               聊天/流式/限流/摘要/规划/工具协议/MCP/TTS 代理
    embedding/        切片、向量写入、任务队列、混合检索
    assistant/graph/  智能体图执行、检查点、遥测、记忆
    comment/ stats/ push/ notify/ storage/ security/ roundtable/ archipelago/
  src/main/resources/schema.sql
content/curated/      技术文章 Markdown 与发布清单（19 篇）
deploy/               生产 Compose / Nginx（含 deploy/118 与 TTS sidecar）
infra/                本地 MinIO / 后端容器配置
scripts/              初始化、启动、停止、文章导入
docs/                 功能、部署与架构说明
design/               概念稿与截图
```

---

## 快速开始（本地开发）

依赖：Docker Desktop、Node.js 22.12+ / 24、Maven、Java 21。本地默认使用共享网络 `project_default` 中的 `project-postgres`（ParadeDB）与 `project-redis`，`scripts/initialize.ps1` 会准备 `.env` 与缺失容器。

```powershell
pwsh -File scripts/initialize.ps1
pwsh -File scripts/start.ps1
# 已构建后快速启动
pwsh -File scripts/start.ps1 -SkipBuild
# 停止前后端（保留数据容器）
pwsh -File scripts/stop.ps1
```

- 前台：<http://localhost:5173>
- 后台：<http://localhost:5173/admin>
- API：<http://localhost:8080/api/articles>
- MinIO 控制台：<http://localhost:9001>

管理员用户名 / 密码读取 `.env` 的 `ADMIN_USERNAME` / `ADMIN_PASSWORD`；`.env` 已被 gitignore，禁止提交。后端运行在 Docker 中，前端开发服务在主机上代理 `/api`；日志：前端 `.runtime/`，后端 `docker compose --env-file .env -f infra/compose.yml logs backend`。

## 部署（118 机器）

部署配置在 `deploy/118/`：`docker-compose.yml`、`nginx.conf`、`tts/`（Dockerfile、离线 wheels、`tts_server.py`）；服务器目录约定见 `docs/deployment.md`（`/data/my-blog/app`、`/data/my-blog/deploy`、`/data/my-blog/data`）。

```bash
cd /data/my-blog/deploy
docker compose up -d --build
# 只更新后端 / TTS
docker compose up -d --build backend
docker compose up -d --build tts
# 后端容器重建后 Nginx 旧 IP 会 502，需要重载一次
docker exec myblog-frontend nginx -s reload
```

- 前端构建产物放在 `/data/my-blog/app/frontend/dist`，Nginx 直接挂载；更新静态文件不需要重启容器。
- 数据库为 PostgreSQL（`paradedb/paradedb:0.26.1-pg17`），不是 MySQL；首次启动由 `schema.sql` 建表，种子文章 4 篇，技术文档通过 `scripts/import-articles.ps1` 导入。
- 语音缓存在 `/data/my-blog/data/tts`；`.env` 关键配置见下文。
- 当前线上仅 HTTP；绑定域名后应启用 HTTPS、`COOKIE_SECURE=true`、`SITE_URL` 改为正式地址，PWA 离线/安装与 Web Push 才能在浏览器生效。

### 关键环境变量

| 变量 | 说明 |
| --- | --- |
| `PG_HOST/PORT/DATABASE/USER/PASSWORD` | PostgreSQL（ParadeDB）连接 |
| `REDIS_HOST/PORT` | 文章缓存 |
| `MINIO_ENDPOINT/ROOT_USER/ROOT_PASSWORD` | MinIO 图片存储 |
| `ADMIN_USERNAME/ADMIN_PASSWORD` | 管理员登录（密码至少 8 位） |
| `SITE_URL` | 对外站点地址（sitemap/RSS/分享） |
| `COOKIE_SECURE` | HTTPS 下设为 `true` |
| `AI_API_KEY/AI_BASE_URL/AI_MODEL` | 聊天模型（OpenCode Go 兼容接口） |
| `AI_NATIVE_TOOLS_ENABLED`、`AI_MAX_TOKENS`、AI 限流参数 | 智能体与配额 |
| `EMBED_API_KEY/EMBED_BASE_URL/EMBED_MODEL` | 可选 Embedding；留空则向量检索关闭 |
| `TTS_URL/TTS_CACHE_DIR` | TTS sidecar 地址（默认 `http://tts:8811`）与缓存目录 |
| `SEED_ENABLED`、`CACHE_ENABLED` | 初始化示例内容 / 缓存开关 |
| `MAIL_*`、`NOTIFY_WEBHOOK_URL`、`PUSH_*` | 通知与 Web Push（可选） |

完整变量见 `backend/src/main/resources/application.yml`；部署说明见 [docs/deployment.md](docs/deployment.md)。

## 技术文章内容

`content/curated` 保存 19 篇技术文章（Vue、Spring、MyBatis-Plus、MySQL、Redis、LangChain/LangGraph、RAG、Docker 与本项目架构），编辑标准见 `content/STYLE.md`。修改 Markdown 不会自动更新线上文章，需要导入：

```powershell
$env:ADMIN_USERNAME='admin'
$env:ADMIN_PASSWORD='<后台密码>'
# 远程导入脚本要求 HTTPS；当前 118 还是 HTTP，可先建 SSH 端口转发：
#   ssh -N -L 15173:127.0.0.1:80 ubuntu@118.89.203.87
pwsh -File scripts/import-articles.ps1 -ApiBase http://127.0.0.1:15173/api
# 覆盖清单中已有文章
pwsh -File scripts/import-articles.ps1 -ApiBase http://127.0.0.1:15173/api -UpdateExisting
```

远程导入的鉴权 / 参数细节见 `content/curated/README.md`。

## 验证与测试

```powershell
mvn -B -f backend/pom.xml test        # 后端 JUnit / Spring Boot Test（H2 MySQL 模式）
mvn -B -f backend/pom.xml package     # 生成 backend/target/island-blog-0.0.1-SNAPSHOT.jar
npm --prefix frontend ci
npm --prefix frontend run build       # vue-tsc 类型检查 + Vite 构建
npm --prefix frontend test            # 前端 Node 测试
```

后端 API 测试覆盖文章权限/草稿/搜索/标签/评论/统计、AI 与助手图执行、CSRF、缓存；前端测试覆盖动效几何与渲染辅助逻辑。真实 PostgreSQL / pgvector / pg_search 与浏览器端交互仍需在部署后单独验证；`docs/current-architecture.md` 保留了更细的模块说明与已知限制（属历史快照，部分数量已过时）。

## 文档与素材

- 功能与用法：[docs/features.md](docs/features.md)
- 部署与运维：[docs/deployment.md](docs/deployment.md)
- 架构与开发要求：[docs/current-architecture.md](docs/current-architecture.md)
- 助手质量 / 索引任务：[docs/assistant-quality.md](docs/assistant-quality.md)、[docs/durable-indexing.md](docs/durable-indexing.md)

视觉素材：首页孤岛原画由 ImageGen 生成；部分文章封面来自 Unsplash（`photo-1464822759023-fed622ff2c3b`、`photo-1470770841072-f978cf4d019e` 等）；其余专题封面为项目内 SVG；岛图与首页云雾为 Canvas / CSS / Web Audio 实现。MinIO 本地镜像源码来自 [minio/minio](https://github.com/minio/minio)（AGPL 许可证），118 部署使用 `dappros/minio` 镜像。
