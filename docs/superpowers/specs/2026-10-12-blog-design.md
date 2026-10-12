# ISLAND 个人博客

用户已批准亮色首页设计并授权开发。默认暖白背景、深色文字、青柠绿点缀，右上角可以切换暗色并保存偏好。桌面采用左侧标题、右侧悬浮孤岛，下面精选文章和作者卡片；手机单列。

## 范围
- 首页、文章筛选与搜索、文章详情（Markdown、代码高亮、目录）、项目、随记、关于。
- 管理员登录，文章创建、编辑、草稿、发布、删除，图片上传到 MinIO。
- Vue 3 + TypeScript + Vite + Router + Pinia；Spring Boot + Security + MyBatis-Plus + Validation。
- MySQL 和 Redis 复用现有本地容器；单独启动 MinIO，持久卷保存图片。

## 数据与权限
MySQL 保存文章正文、slug、摘要、分类、标签、封面、发布时间和发布状态。公开 API 仅返回已发布文章。Redis 保存公开查询缓存，编辑后失效；故障不能导致文章丢失。管理员使用 BCrypt 密码、HttpOnly 会话 cookie 和 CSRF token；上传、写入 API 均要求管理员。Markdown 在前端用 DOMPurify 清理；后端验证输入、上传格式和大小。

## 运维与验证
独立数据库与低权限用户，不覆盖现有容器。凭据存于被 gitignore 排除的本地 .env。提供启动脚本、Docker Compose、README、测试和可重复启动的种子文章。接口异常显示明确错误，前端不伪造成功。测试覆盖匿名写入拒绝、草稿不可见、搜索、登录、写作和上传。验证前端构建、后端测试和真实本地服务。
