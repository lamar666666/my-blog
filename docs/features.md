# 亮点功能一览

这些功能在 2026-12 增加；环境音用 Web Audio 实时合成，语音版由站内 TTS 服务合成神经网络语音。

## 阅读体验

### 划词即问 + 段落批注

- 打开任意文章，选中正文中的一段话（2–300 字），会弹出小工具条：**解释**、**翻译**、**写批注**。
- 解释 / 翻译直接把选区连同文章标题发给右下角 AI 助手（会带上当前文章上下文）。
- 批注保存在服务端 `article_annotation` 表，所有读者可见；正文中对应段落左侧会出现绿线、引用的文字高亮，目录下方列出全部批注，点击可跳转回段落。
- 接口：`GET/POST /api/articles/{slug}/annotations`；后台：`GET /api/admin/annotations`、`DELETE /api/admin/annotations/{id}`。

### 听文章（语音版）

- 文章标题下方新增「听文章」条：由后端 `POST /api/tts` 调用站内 TTS 服务合成 MP3，逐段朗读标题、AI 摘要和正文段落（跳过代码块、表格与互动示例）。
- 默认声音「小美 · 清甜女声」走百度翻译 TTS（大陆约 0.5–2 秒返回）；可选「晓晓 · 神经女声」「云希 · 神经男声」走 Edge 神经网络 TTS（音色更自然，但跨境连接偶尔较慢或需重试，标注了「首次较慢」）。
- 支持暂停 / 继续 / 停止、0.9x / 1x / 1.25x 语速、按章节跳转；读到哪一段就高亮并滚动到视野中间。
- 前端按段请求并顺序预取后续段落；后端按「声音 + 文本」SHA-256 落盘缓存（`/data/my-blog/data/tts`），同一段只合成一次。组件：`frontend/src/components/ListenPlayer.vue`、`backend/.../ai/TtsController.java`、`deploy/118/tts/`。

### 可运行代码块

- 在 Markdown 里用下面写法，会渲染成「可运行示例」：点按钮在沙箱 iframe（`allow-scripts`，禁止同源）里执行 HTML/JS：

````markdown
```html run
<button onclick="this.textContent='clicked'">点我</button>
<style>button{padding:8px 14px}</style>
```
````

- 也可写 ```` ```demo ````。渲染与绑定逻辑在 `frontend/src/markdown.ts`。

## 岛图 2.0：知识群岛

- 后端 `GET /api/atlas/graph` 计算文章之间的关系：共同标签、同一分类、主题词重合；若数据库里已有向量索引（`article_embedding`），会叠加余弦相似度。
- 岛图上用流动的虚线画「知识桥」，每篇最多连 2 条最强关系；点开岛屿后，抽屉里显示「相连的岛 · 为什么相关」。
- 支持 **阅读路线**（按分类聚合的路线，步骤带已读标记，进度存在浏览器 localStorage）和 **随便逛逛**（随机登岛）。
- 代码：`backend/.../article/AtlasGraphService.java`、`frontend/src/components/IslandMap.vue`。

## MCP Server + llms.txt

- `POST /api/mcp`：无状态 MCP（Model Context Protocol，Streamable HTTP），方便 Cursor / DSH 等 Agent 直接检索博客。
  - 方法：`initialize`、`ping`、`tools/list`、`tools/call`、`resources/list`、`prompts/list`
  - 工具：`search_articles`、`get_article`、`list_articles`、`get_site_info`
- 示例配置（Cursor 的 MCP JSON）：

```json
{
  "mcpServers": {
    "lamar-blog": { "url": "http://118.89.203.87/api/mcp" }
  }
}
```

- `GET /llms.txt`（Nginx 转发到后端 `/api/llms.txt`）：面向 AI 阅读器的站点说明与文章索引。

## 氛围系统

- **时间氛围**：首页按访客本地时间切换晨 / 日 / 暮 / 夜的光线；夜间自动使用夜景图，晨昏用 CSS 滤镜做暖色与暮色调。
- **海风环境音**：左下角「海风」按钮，用 Web Audio 合成低频海浪（褐噪声 + 低通 + 潮汐 LFO）与轻风声，无音频文件、不占带宽。

## PWA / 离线阅读

- `frontend/public/manifest.webmanifest` + `images/pwa-192.png` / `pwa-512.png`，可安装到桌面。
- `frontend/public/sw.js`（v4）：
  - 导航请求网络优先，离线回退缓存的单页外壳；
  - 公开读取接口（articles / tags / categories / atlas）网络优先，离线回退缓存；
  - JS/CSS/图片等静态资源缓存优先。
- 首次访问后，已读过的文章与文章列表在断网时仍可打开。

## 后台：版本历史 + 定时发布

- 每次保存文章前自动把旧版本写入 `article_revision`（保留最近 30 条）。
- 后台文章列表每行有「历史版本」按钮：可预览旧版本正文并一键恢复（恢复前会把当前版本再存一份）。
- 编辑草稿时可填「定时发布」时间；`ScheduledPublisher` 每 30 秒扫描一次，到点自动把草稿改为已发布，并触发索引与 AI 摘要。
- 数据库迁移在 `backend/src/main/resources/schema.sql`：新增 `article.publish_at`、`article_revision`、`article_annotation`。

## 验证记录

- 后端：`mvn -B -f backend/pom.xml test` 全部通过（232 个用例，1 个按设计跳过）。
- 前端：`npm --prefix frontend run build`（含 vue-tsc 类型检查）与 `npm --prefix frontend test`（74 项）通过。
- 线上：MCP initialize / tools/list / tools/call、llms.txt、岛图图数据（20 节点 / 17 条边 / 4 条路线）、批注 CRUD、版本列表与恢复、定时发布（约 50 秒后自动上线）均已验证。
