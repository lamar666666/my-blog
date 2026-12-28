# 部署与运维

## 当前部署（118 机器）

- 地址：<http://118.89.203.87/>（80 端口）
- 连接：`ssh ubuntu@118.89.203.87`
- 目录：`/data/my-blog/`
  - `app/backend/`：后端 jar + Dockerfile
  - `app/frontend/dist/`：前端构建产物
  - `deploy/`：`docker-compose.yml`、`nginx.conf`、`.env`
  - `data/`：PostgreSQL / Redis / MinIO 数据卷
  - `backups/`：旧版本备份
- 项目名：`my-blog`，容器：`myblog-postgres`、`myblog-redis`、`myblog-minio`、`myblog-backend`、`myblog-frontend`
- 数据库是 PostgreSQL（`paradedb/paradedb:0.26.1-pg17`，含 `vector` 与 `pg_search` 扩展）；不是 MySQL。

> 同一台机器的 `/opt/tiktok-batch-uploader` 使用 8080 端口，博客使用 80 端口，互不冲突。

### 首次/重新部署

```bash
cd /data/my-blog/deploy
docker compose up -d --build
docker compose ps
```

### 更新前端

本地构建后，把 `frontend/dist` 同步到服务器 `app/frontend/dist`。Nginx 直接挂载这个目录，无需重启容器。

### 更新后端

本地 `mvn -B -f backend/pom.xml -DskipTests package`，上传 `backend/target/island-blog-0.0.1-SNAPSHOT.jar` 到 `app/backend/target/`，然后：

```bash
cd /data/my-blog/deploy
docker compose up -d --build backend
```

### 导入文章

本地执行（仓库提供 `scripts/import-articles.ps1`；远程导入要求 HTTPS，本机 HTTP IP 环境可临时改用接口脚本或使用 SSH 端口转发）：

```powershell
$env:ADMIN_USERNAME='admin'
$env:ADMIN_PASSWORD='<后台密码>'
pwsh -File scripts/import-articles.ps1 -ApiBase https://你的域名/api
```

### 备份

```bash
# 数据库
docker exec myblog-postgres pg_dump -U island_blog island_blog | gzip > /data/my-blog/backups/db-$(date +%F).sql.gz

# 上传的图片（MinIO 数据卷目录）
tar -czf /data/my-blog/backups/minio-$(date +%F).tgz -C /data/my-blog/data minio
```

可将以上命令写入宿主机 cron，每日执行一次，并保留最近 7 份。

### 日志

```bash
docker compose -f /data/my-blog/deploy/docker-compose.yml logs -f backend
docker compose -f /data/my-blog/deploy/docker-compose.yml logs -f frontend
```

## 环境变量

见 `deploy/.env.example`。生产环境需注意：

- `COOKIE_SECURE=true` 仅在 HTTPS 下使用；纯 HTTP 访问时设为 `false`。
- `SITE_URL` 设置成实际对外地址（例如 `http://118.89.203.87`）。
- `SEED_ENABLED=false` 可关闭首次启动的示例文章写入。
- 管理员账号由 `ADMIN_USERNAME` / `ADMIN_PASSWORD` 控制，禁止把 `.env` 提交到仓库。

## 域名与 HTTPS（待办）

绑定域名后，把 Nginx 改为 HTTPS 并启用 `COOKIE_SECURE=true`，再重新生成站点地图与 RSS。

## AI 模型（OpenCode Go）

118 上的博客 AI（站内助手、AI 圆桌、文章摘要）使用 OpenCode Go 套餐里的 **DeepSeek V4.1 Flash**，配置写在 `/data/my-blog/deploy/.env`（不要提交密钥）：

```dotenv
AI_API_KEY=<OpenCode Go 的 API Key（oc_sk_ 开头）>
AI_BASE_URL=https://opencode.ai/inference/go/openai/v1
AI_MODEL=deepseek-v4.1-flash
EMBED_API_KEY=              # 留空：OpenCode Go 套餐不含 embedding 模型
EMBED_BASE_URL=
```

- OpenCode Go 网关要求 `/chat/completions` 请求携带 `x-opencode-session` 头；`AiService` 在 `AI_BASE_URL` 包含 `opencode.ai` 时会自动附加。
- 套餐不含 embedding 模型，所以语义向量索引保持关闭（`EMBED_*` 为空）；站点检索、AI 助手仍用 PostgreSQL BM25 + 关键词兜底，岛图连线走标签/主题词。之后若单独配置了可用的 embedding 服务，再填 `EMBED_*` 即可启用向量。
- 修改 `.env` 后执行 `cd /data/my-blog/deploy && docker compose up -d backend` 使配置生效。

## 语音朗读服务（TTS）

- 容器 `myblog-tts`（`deploy/118/tts/`，Python + `edge-tts==7.4.2`，使用内置离线 wheels 构建），仅在 Docker 网络内提供 `8811` 端口。
- 后端 `POST /api/tts` 接收 `{text, voice}`，调用 `http://tts:8811/synthesize` 合成 MP3 并写入 `/data/my-blog/data/tts/<sha256>.mp3` 缓存；同一段落重复播放直接读缓存。
- 引擎：`baidu-female`（默认）走百度翻译 TTS，速度快（约 0.5–2 秒）；`zh-CN-XiaoxiaoNeural` / `zh-CN-YunxiNeural` / `zh-CN-YunyangNeural` / `zh-CN-XiaoyiNeural` 走 Edge 神经网络 TTS（音色更自然，但跨境连接偶发慢或 `ConnectionClosedBeforeAudio`，自动重试最多 4 次）。
- 单 IP 语音请求上限 240 次 / 10 分钟。
- 更新 TTS 代码后：`cd /data/my-blog/deploy && docker compose up -d --build tts backend`。
