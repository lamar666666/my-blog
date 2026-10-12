> **技术实战笔记** · 入门参考：Spring 官方指南。下文的文章服务案例与接口设计为本站编写，不是原文转载。更新于 2026-10-12。

## 一个接口能返回 JSON，还不等于业务已经完整

REST 入门往往从一个返回问候语的接口开始。它让我们看清路径、参数、控制器和响应之间的联系。[Spring 官方入门指南](https://spring.io/guides/gs/rest-service/)适合建立这个基础。继续开发博客时，更重要的问题是：谁能读草稿、谁能发布文章、保存失败时客户端应该收到什么。

下面以“公开读取一篇文章”为起点，逐步设计管理接口。代码片段用于说明边界，省略包名与部分导入，不能脱离对应模型和服务类直接作为完整应用运行。

## 先写出请求与响应约定

在写控制器之前，先明确 URL 和操作。公开读取用 `GET /api/articles/{slug}`；创建文章用 `POST /api/admin/articles`；更新指定记录用 `PUT /api/admin/articles/{id}`；删除记录用 `DELETE /api/admin/articles/{id}`。

成功创建返回 201，并在响应里给出创建的记录；更新返回 200；删除成功返回 204，不再要求客户端解析一个空正文。公开文章不存在时返回 404，地址重复时返回 409，输入不符合要求时返回 400。这是本站为博客选择的约定，而不是所有项目唯一的命名方式。

约定写清楚以后，前端不必根据某句中文错误文本猜测是否成功。HTTP 状态表达结果类型，响应里的 message 提供给用户看的说明。

## 控制器负责接入，服务负责业务规则

```java
@RestController
@RequestMapping("/api")
public class ArticleController {
    private final ArticleService articleService;

    public ArticleController(ArticleService articleService) {
        this.articleService = articleService;
    }

    @GetMapping("/articles/{slug}")
    public Article article(@PathVariable String slug) {
        return articleService.publicArticle(slug);
    }
}
```

这个控制器没有决定缓存键、发布时间和数据库条件。把这些规则集中到服务中，另一个入口需要读取文章时，也能复用相同判断。

边界不是为了增加类的数量。真正的价值是让“请求怎么进入”和“业务允许什么”可以分别阅读、修改与测试。一个小应用也可以保持简单结构，没必要先拆成多个微服务。

## 公开读取一定要带发布条件

在这个博客模型中，访客按 slug 请求文章时，查询必须同时要求 published 为真。不能先读取任意记录，然后仅靠前端隐藏草稿卡片。

```java
Article article = mapper.selectOne(
    new QueryWrapper<Article>()
        .eq("slug", slug)
        .eq("published", true)
);
if (article == null) {
    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在或尚未发布");
}
```

后台读取则是另一条路径，并要求管理员身份。两种入口可以使用同一张表，但不能共享一个忽略权限差异的查询入口。缓存命中也不能改变这个规则：撤回文章后，旧缓存不应继续让访客拿到正文。

## 输入对象不是数据库实体的替身

直接让客户端提交整份数据库实体，容易把不该由客户端决定的字段也开放出去，例如创建时间、记录 ID 或内部状态。更清楚的做法是明确允许填写的输入字段。

```java
public record ArticleInput(
    @NotBlank @Size(max = 180) String title,
    @NotBlank @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
    @NotBlank @Size(max = 500) String excerpt,
    @NotBlank String content,
    @NotBlank String category,
    String tags,
    String cover,
    boolean published,
    boolean featured
) {}
```

控制器使用 `@Valid` 触发校验；服务仍需检查跨字段或业务约束。格式校验不能代替数据库唯一约束，两个并发请求仍可能同时认为一个 slug 可用。数据库的唯一约束是最后一道一致性约定，服务再把冲突转换成可理解的响应。

## 时间字段应该由服务端决定

创建时填写 createdAt；每次保存更新 updatedAt；从草稿首次转为发布时填写 publishedAt。客户端不应该随意设置这些字段，尤其不要在前端把当前浏览器时间当作可信的业务发布时间。

如何处理“撤回后再次发布”也应有明确规则：保留原发布时间，还是记录再次发布的时间？两者都可以是产品选择，但不能让不同接口各自决定。把规则放在一个服务方法里，并用测试固定下来。

## 错误处理要给前端留出行动空间

失败反馈应该说明用户能做什么。地址重复可以提示修改 slug，字段错误可以指出具体字段，存储不可用可以提示稍后再试。不要把 SQL、堆栈或连接密码塞进对外响应。

前端也要区分失败和空结果。404 不是加载中的状态；搜索没有结果也不是接口异常。只有错误被表达清楚，页面才能展示正确的重试、返回或修改输入入口。

## 用测试验证规则，而不只验证状态码

至少覆盖以下操作：创建草稿后匿名读取为 404；发布后读取到正确正文；撤回后立即不可公开读取；重复地址被拒绝；缺少管理员会话不能访问后台；缺少安全令牌的写入被拒绝。

这些测试围绕用户可观察的行为，不需要把服务内部每一步都复刻成测试。测试通过后，还应通过真实数据库做一次创建、更新、删除，确认输入编码、时间和持久化行为一致。

## 让前后端联调变得可预测

联调开始前，把完整请求样例、状态码和错误格式写下来。新增功能时先讨论约定变化，再修改客户端。一个接口是否“好用”，不仅在于代码短不短，更在于调用方知道怎样成功，也知道失败后该做什么。
