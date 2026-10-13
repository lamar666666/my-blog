## 单机部署结构

Nginx 提供前端静态资源，将 `/api` 转发到 Spring Boot。后端通过 Compose 内部网络访问 MySQL、Redis、MinIO。

公网只开放必要入口。数据库、缓存和 MinIO 管理界面不需要直接提供给访客。

## 构建产物

```bash
mvn -B -f backend/pom.xml package
npm --prefix frontend ci
npm --prefix frontend run build
```

服务器运行 JAR、镜像和静态文件，不使用 Vite 开发服务器。封面及游戏文件要随静态资源部署；数据库内容需要独立迁移或导入。

## 环境变量与网络

容器中的 localhost 指向该容器。数据库连接使用网络内服务名，不照搬开发机器地址。

本项目生产配置位于 `deploy/docker-compose.yml`：MySQL、Redis、MinIO、后端和 Nginx 位于 `my-blog-net`。持久数据位于 `/data/my-blog/data`，静态文件位于 `/data/my-blog/app/frontend/dist`。

凭据存放在服务器 `.env` 中，不写入前端代码或 Git。HTTPS 部署需要同步设置安全 Cookie 和代理协议头。

## 资源限制

以下是配置片段，数值需要根据实际负载调整：

```yaml
services:
  backend:
    image: myblog-backend:local
    restart: unless-stopped
    mem_limit: 768m
    environment:
      JAVA_TOOL_OPTIONS: '-Xms128m -Xmx384m'
    logging:
      driver: json-file
      options:
        max-size: '10m'
        max-file: '3'
```

JVM 堆之外还有线程、类元数据和直接内存。Redis maxmemory 也不等于完整进程占用，要为各服务留出余量。

## 启动与更新

启动顺序不等于服务就绪。数据库使用健康检查，后端等待可连接后再启动。

```bash
cd /data/my-blog/deploy
docker compose --env-file .env up -d
# 已生成新 JAR 后更新后端
docker compose --env-file .env build backend
docker compose --env-file .env up -d --no-deps backend
```

更新静态资源时保留旧哈希资源一段时间，避免已打开页面请求旧 chunk 时出现 404。最后切换 index.html，检查新版本的资源与接口。

## 上传完成并校验后再构建

SCP 已经启动不代表文件上传完毕。如果另一个部署进程此时把 JAR 复制进 Docker 构建目录，镜像可能包含不完整文件，启动时出现 `Invalid or corrupt jarfile`。

先等待上传命令正常结束，再核对本地与远端的 SHA-256。不同平台可以分别使用：

```powershell
# Windows 本地
Get-FileHash ./backend/target/island-blog-0.0.1-SNAPSHOT.jar -Algorithm SHA256
```

```bash
# Linux 发布目录
sha256sum /data/my-blog/releases/your-release/app.jar
```

校验一致后再复制到构建目录、构建镜像并重建后端。静态压缩包也做相同校验。校验值只证明文件传输一致，不代替构建测试或发布来源验证。

后端重建后检查实际接口能否正常响应。Nginx 已解析的上游地址可能仍指向旧容器；确认配置有效后 reload，并再次从公网入口检查。

## 流式接口与代理缓冲

AI 问答使用 `POST /api/ai/chat/stream`。此接口应单独关闭 Nginx 响应缓冲，并设置与后端截止时间协调的代理读取超时。

```nginx
location = /api/ai/chat/stream {
    proxy_pass http://backend:8080;
    proxy_http_version 1.1;
    proxy_buffering off;
    proxy_cache off;
    proxy_read_timeout 130s;
}
```

实际配置仍需要 Host、客户端地址和代理协议头。只在应用中开启流式响应、代理却继续缓冲，用户可能仍看到整段回答最后一次性出现。更完整的处理见 [AI 流式回答：SSE、断线与取消](/articles/reading-ai-stream-cancellation)。

## 备份与回滚

数据卷保留容器重建后的数据，但不能替代异地备份。分别备份 MySQL 和 MinIO，并验证正文与图片可以同时恢复。

发布前保存旧镜像、静态文件及配置。不要在更新流程中执行删除数据卷的操作。数据库结构变化还需要评估新旧应用的兼容性。

## 上线检查

检查首页、文章、登录、写入、图片上传与读取；验证 HTTPS、Cookie、代理上传大小和内网连接。重启后再次确认文章与图片仍在。

## 参考

- [Docker：Use Compose in production](https://docs.docker.com/compose/how-tos/production/)
- [Docker：Startup order](https://docs.docker.com/compose/how-tos/startup-order/)
