package dev.island.article;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class SeedContent implements CommandLineRunner {
    private final ArticleMapper mapper;
    private final ArticleService service;
    private final boolean enabled;
    public SeedContent(ArticleMapper mapper, ArticleService service, @Value("${app.seed-enabled}") boolean enabled) { this.mapper=mapper; this.service=service; this.enabled=enabled; }
    @org.springframework.transaction.annotation.Transactional
    public void run(String... args) {
        if (!enabled || mapper.seedMarkerExists() > 0) return;
        mapper.markSeedInitialized();
        if (mapper.selectCount(null) > 0) return;
        create("写代码之外，也认真生活", "life-beyond-code", "技术之外，还有很多值得热爱的事。关于阅读、散步，以及那些让生活发光的瞬间。", "生活随记", "生活,阅读", "/images/covers/life-beyond-code.jpg", false, """
            ## 把时间留给生活

            这是博客的示例文章。你可以在管理后台改写为自己的故事。

            忙碌的时候，反而更需要给自己留下一些空白。合上电脑，走到街边，看一场日落，读几页书。很多新的想法，就是在这样的时刻长出来的。

            > 好的记录，不一定是一个完整的结论，也可以是一个正在发生的念头。

            ## 建立自己的记录习惯

            - 记下今天学到的一件事。
            - 收藏一个让自己停下来的瞬间。
            - 把想做的事，拆成一个今天能开始的小步骤。

            ## 慢慢来，也很快

            我们不必把每一分钟都装满。让探索成为日常，而不是一场竞赛。
            """);
        create("让缓存成为加速器，而不是单点故障", "redis-cache-design", "关于 Redis 的缓存边界、失效策略，以及如何让数据库始终成为可信的数据来源。", "工程实践", "Redis,后端", "/images/covers/redis-cache.jpg", false, """
            ## 先明确数据的归属

            MySQL 保存文章，Redis 用于缩短热点内容的读取时间。缓存失效可以重建，正文不能依赖缓存保存。

            ## 给缓存一个生命周期

            缓存键使用明确的前缀，例如 `island:article:slug`。每个键设置有效期，在编辑和删除时主动失效。

            ```java
            redis.opsForValue().set(key, body, Duration.ofMinutes(5));
            ```

            ## 为故障准备退路

            Redis 连接失败时，文章读取应该继续走数据库。同时关注错误日志和连接超时，避免缓存故障拖慢全部请求。
            """);
        create("Vue 的优雅，藏在细节里", "vue-small-details", "从响应式原理到组件设计，聊聊 Vue 带给我的一些启发，以及项目中的实践经验。", "前端开发", "Vue,TypeScript", "/images/covers/vue-workspace.jpg", false, """
            ## 从一个小组件开始

            一个好的组件，应该能用一句话说明它的职责。比如文章卡片负责展示摘要和跳转，不需要知道后台如何保存文章。

            ## 让状态流动保持清晰

            在 Vue 中，计算属性可以把派生数据与用户输入分开，让模板变得更简单。

            ```typescript
            const visibleArticles = computed(() =>
              articles.value.filter(article => article.published)
            )
            ```

            ## TypeScript 是另一种文档

            定义接口时，也是在描述组件之间的约定。明确可选字段，避免把错误留到浏览器里才发现。

            ## 把细节留给体验

            加载状态、空状态、键盘焦点和移动端的触摸区域，往往决定一个页面是否真正好用。
            """);
        create("从零搭建一个真正属于自己的博客", "building-my-island", "记录一次从零开始搭建个人博客的完整过程：从技术选型、设计思考，到部署上线与持续迭代。", "工程实践", "Spring Boot,Vue,MyBatis-Plus", "/images/covers/island-sea.jpg", true, """
            ## 为什么还要有自己的博客

            信息流总在更新，但有些想法值得停下来认真整理。一个个人博客，是给自己的思考留下一块长期生长的地方。

            这是一篇用于展示阅读体验的示例文章。欢迎进入管理后台，把它替换成你的第一篇真实记录。

            ## 从视觉开始

            我们选择了明亮的数字花园：暖白背景、青柠绿点缀，以及一个在云层之间漂浮的小岛。首页带来好奇，文章页让阅读安静下来。

            ## 技术如何配合内容

            前端采用 Vue、TypeScript 和 Vite，后端采用 Spring Boot 与 MyBatis-Plus。MySQL 负责持久化，Redis 负责缓存，MinIO 保存上传图片。

            ```java
            @Mapper
            public interface ArticleMapper extends BaseMapper<Article> {
            }
            ```

            ### 为每个工具划定边界

            - 数据库是文章的可信来源。
            - 缓存故障时仍然可以阅读。
            - 草稿只有管理员可见。
            - 图片存储与文章正文相互独立。

            ## 写作是一种持续构建

            一个项目不必一开始就拥有所有功能。先写下第一篇，慢慢调整，让每次更新都有真实的意义。

            > 在平凡的日常里，构建一些不平凡的东西。
            """);
    }
    private void create(String title, String slug, String excerpt, String category, String tags, String cover, boolean featured, String content) {
        service.save(null, new ArticleInput(title, slug, excerpt, content, category, tags, cover, true, featured, null));
    }
}
