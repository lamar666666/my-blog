# ISLAND · 孤岛

一个默认明亮、可以切换暗黑的个人博客。前台采用 Vue 3.5 + TypeScript 6.0 + Vite 8 + Pinia 4 + Vue Router 5；后端采用 Spring Boot 4.1.1 + MyBatis-Plus 3.5.17 + Spring Security，运行在 Java 21 容器中。主机 Java 17 也可以编译项目。

依赖已核对 npm 最新稳定发布。TypeScript 7 与当前 vue-tsc 3.3 的 `lib/tsc` 接口不兼容，因此固定使用可通过 Vue 类型检查的 TypeScript 6.0.3；其他前端依赖采用核对后的稳定版本，并使用 package-lock 锁定安装结果。

## 已有功能
- 明亮首页、悬浮孤岛视觉、手机布局、记住亮色/暗色选择。
- 文章列表、分类筛选、关键词搜索、分页、详情与相关文章。
- Markdown 排版、Java/JS/TS/SQL 等代码高亮、桌面目录、阅读进度。
- 项目、生活随记和关于页。
- 岛图：文章按分类落成可漫游的岛屿地标，Canvas 昼夜场景，桌面与移动端自适应。
- 管理员登录、创建/编辑/删除文章、保存草稿、发布、首页精选。
- 上传 PNG/JPEG/WebP 到 MinIO（最大 5 MB），通过后端读取私有桶中的图片。
- PostgreSQL（ParadeDB）真实持久化：pgvector 向量检索 + pg_search BM25 中文全文搜索（jieba 分词），Redis 文章缓存与数据库降级读取，HttpOnly 会话与 CSRF 防护。

初始文章和个人介绍是示例内容，进入后台或修改关于页后换成自己的故事。项目页目前介绍本博客，链接到真实站内构建记录。关于内容暂时在 `frontend/src/views/AboutView.vue` 编辑。

## 本地地址
- 前台：http://localhost:5173
- 管理后台：http://localhost:5173/admin
- API：http://localhost:8080/api/articles
- MinIO 控制台：http://localhost:9001

管理员用户名为 `.env` 的 `ADMIN_USERNAME`，密码为 `ADMIN_PASSWORD`。MinIO 使用 `MINIO_ROOT_USER` 和 `MINIO_ROOT_PASSWORD`。首次初始化会随机生成密码；`.env` 已被 gitignore 排除，不要提交它。

## 启动与停止（PowerShell 7）
需要 Docker Desktop、Node.js 22.12+ / 24、Maven、Java 17+。共享 `project_default` 网络中的 `project-postgres`（ParadeDB）与 `project-redis` 容器；`project-postgres` 不存在时初始化脚本会自动创建。

```powershell
pwsh -File scripts/initialize.ps1
pwsh -File scripts/start.ps1
# 已构建后快速启动
pwsh -File scripts/start.ps1 -SkipBuild
# 停止前后端；保留已有 MySQL/Redis 和 MinIO
pwsh -File scripts/stop.ps1
```

后端以 Docker 容器运行，通过容器网络访问 PostgreSQL/Redis，避免本机 WSL 的端口冲突。前端开发服务在主机运行并代理 `/api`。后台构建失败时脚本会停止。前端日志位于 `.runtime`，后端日志使用 `docker compose --env-file .env -f infra/compose.yml logs backend` 查看。

如果已有容器名称或网络不同，调整 `infra/compose.yml` 的主机名，并在 `.env` 添加 `EXTERNAL_DOCKER_NETWORK=你的网络名`。修改后台密码后重新创建后端容器。

## 技术阅读内容
## 视觉与动效

页面使用原生 CSS 与轻量 Vue 动效：玻璃浮层导航、环形标题装饰、滚动入场、卡片指针倾斜与光泽、首页孤岛视差、页面和搜索面板过渡。默认亮色，暗色选择仍会保存。

触屏关闭指针倾斜，系统启用“减少动态效果”时关闭位移与连续动画，并确保入场内容直接可见。卡片获得键盘焦点时会立即显示。运行 `npm --prefix frontend test` 可验证运动几何边界。

## 技术阅读内容

`content/curated` 保存 11 篇技术文章，涵盖 Vue、Spring、MyBatis-Plus、MySQL、Redis、Docker 和本项目架构。按结论、实现、注意点与参考资料组织；编辑标准见 `content/STYLE.md`。

当前本地博客已导入。迁移到新的数据库后，运行 `pwsh -File scripts/import-articles.ps1` 可重新发布；相同 slug 会跳过，不覆盖已有文章。远程导入的参数与凭据用法见 `content/curated/README.md`。

更新清单中已存在的文章，使用 `pwsh -File scripts/import-articles.ps1 -UpdateExisting`；封面静态资源需随前端一起部署。

## 验证与构建
```powershell
mvn -B -f backend/pom.xml test
mvn -B -f backend/pom.xml package
npm --prefix frontend ci
npm --prefix frontend run build
```

后端测试使用 H2 的 MySQL 模式，不修改本地数据库。真实容器联调检查了草稿隔离、发布、撤回、登录、CSRF 拒绝、MinIO 上传/读取、SVG 拒绝、缓存键以及重启不重复添加示例文章。截图保存在 `design`。

## MinIO 镜像来源
MinIO 社区仓库已归档，原官方预编译镜像无法公开拉取。这里保留 `infra/minio.Dockerfile`，固定上游版本 `RELEASE.2025-09-07T16-13-09Z` 从源码构建本地 `island-minio:local` 镜像。构建命令：

```powershell
docker build -f infra/minio.Dockerfile -t island-minio:local .
docker compose --env-file .env -f infra/compose.yml up -d minio
```

本机已完成源码构建，并使用该镜像启动 MinIO；数据卷为 `island-blog_minio-data`。编译基础镜像为 Go 1.24，固定上游源代码标签，运行时使用 UID 10001。上游源码与 AGPL 许可证：[minio/minio](https://github.com/minio/minio)。这套 MinIO 配置用于本地开发；正式上线前需要确认对象存储的维护方案。

## 目录与配置
`frontend/`：页面、主题与 Markdown；`backend/`：文章、权限、图片服务；`infra/`：容器；`scripts/`：本地启动；`design/`：概念稿与实际截图。

`PG_*`、`REDIS_*`、`MINIO_*` 和 `ADMIN_*` 使用环境变量。`COOKIE_SECURE=true` 用于 HTTPS 环境，`SEED_ENABLED=false` 禁用初始示例内容。默认 Cookie 适用于 localhost HTTP。Redis 故障会退回 MySQL；公开查询首先验证发布状态，避免撤回后的文章被旧缓存暴露。

本版本提供开发服务，不包含生产域名、HTTPS、自动备份或线上部署。生产环境需要配置静态资源服务、同源 `/api` 代理及 SPA 路由回退，并设置 HTTPS、安全 Cookie、数据库备份和对象存储备份。

视觉素材：孤岛原画及 8 张独立专题封面由 ImageGen 生成；山景与湖畔示例封面来自 Unsplash（photo-1464822759023-fed622ff2c3b、photo-1470770841072-f978cf4d019e）；玻璃几何封面为项目内 SVG。文章列表和详情的阅读时长统一依据完整正文估算。
