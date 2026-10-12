# 技术阅读清单

这批内容是依据官方公开文档编写的中文导读，不是原文转载，也不冒充原作者。每篇保留来源、原文链接、简短概括和本站实践建议。整理日期为 2026-10-12，不代表原文发表日期。

`articles.json` 保存标题、分类、摘要和发布选项，Markdown 文件保存正文。封面复用项目内现有素材，与原文图片无关。

导入正在运行的本地博客：

```powershell
pwsh -File scripts/import-articles.ps1
```

默认从本地 `.env` 读取管理员凭据，通过登录、CSRF 和管理 API 发布。重复运行会跳过相同 slug，不覆盖后台修改，不删除已有文章。

迁到服务器后，可在本机设置 `ADMIN_USERNAME`、`ADMIN_PASSWORD` 环境变量，再指定已部署且使用 HTTPS 的 API 地址：

```powershell
pwsh -File scripts/import-articles.ps1 -ApiBase https://你的域名/api
```

导入结果会输出标题及是否跳过，不输出密码。云端数据库内容不会自动从 Git 仓库恢复，必须运行导入或迁移数据库。
