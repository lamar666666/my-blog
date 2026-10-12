# 技术阅读清单

这批内容是参考官方公开文档编写的技术实战笔记，不是原文转载，也不冒充原作者。每篇保留原理来源，并提供本站编写的案例、代码、操作步骤和排查建议。更新日期为 2026-10-12，不代表官方原文发表日期。

`articles.json` 保存标题、分类、摘要和发布选项，Markdown 文件保存正文。8 篇文章各有独立生成的封面，位于 `frontend/public/images/covers`，与原文图片无关。部署时需同时更新前端静态资源。

导入正在运行的本地博客：

```powershell
pwsh -File scripts/import-articles.ps1
```

默认从本地 `.env` 读取管理员凭据，通过登录、CSRF 和管理 API 发布。重复运行会跳过相同 slug，不覆盖后台修改，不删除已有文章。

明确更新这批文章的正文和封面时使用 `pwsh -File scripts/import-articles.ps1 -UpdateExisting`。只更新清单中匹配 slug 的文章，并保留已有发布/精选状态；这会覆盖这些文章在后台手动修改的正文，操作前应做好备份。

迁到服务器后，可在本机设置 `ADMIN_USERNAME`、`ADMIN_PASSWORD` 环境变量，再指定已部署且使用 HTTPS 的 API 地址：

```powershell
pwsh -File scripts/import-articles.ps1 -ApiBase https://你的域名/api
```

导入结果会输出标题及是否跳过，不输出密码。云端数据库内容不会自动从 Git 仓库恢复，必须运行导入或迁移数据库。
