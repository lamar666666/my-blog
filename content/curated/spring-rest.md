## 接口约定

文章服务区分公开读取与后台管理：

- `GET /api/articles/{slug}`：读取已发布文章。
- `POST /api/admin/articles`：创建文章，成功返回 201。
- `PUT /api/admin/articles/{id}`：更新文章，成功返回 200。
- `DELETE /api/admin/articles/{id}`：删除文章，成功返回 204，无响应正文。

后台接口要求管理员权限。不存在的公开文章返回 404，字段校验失败返回 400，slug 重复返回 409。

## 控制器与服务职责

控制器处理路径、参数、校验和响应；服务处理发布状态、时间字段、持久化及缓存失效。

```java
@RestController
@RequestMapping("/api")
public class ArticleController {
    private final ArticleService service;

    public ArticleController(ArticleService service) {
        this.service = service;
    }

    @GetMapping("/articles/{slug}")
    public Article article(@PathVariable String slug) {
        return service.publicArticle(slug);
    }
}
```

片段依赖项目中的 Article、ArticleService，省略导入。

## 草稿不能通过公开接口读取

权限条件必须在服务端执行，不能仅在前端隐藏卡片。

```java
Article article = mapper.selectOne(
    new QueryWrapper<Article>()
        .eq("slug", slug)
        .eq("published", true)
);
if (article == null) {
    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在");
}
```

缓存命中也不能绕过发布状态检查。撤回后的正文不能继续由旧缓存返回。

## 输入 DTO

客户端只提交可编辑字段，不决定 ID、创建时间和更新时间。

```java
public record ArticleInput(
    @NotBlank @Size(max = 180) String title,
    @NotBlank @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
    @NotBlank @Size(max = 500) String excerpt,
    @NotBlank String content,
    @NotBlank String category,
    String tags, String cover,
    boolean published, boolean featured
) {}
```

控制器使用 `@Valid` 触发字段校验。slug 的唯一性仍由数据库唯一约束保证；仅在插入前查询是否存在，无法阻止并发冲突。

## 时间与事务

- 创建记录时设置 createdAt。
- 每次保存设置 updatedAt。
- 草稿转为发布时按产品规则设置 publishedAt。
- 文章写入与相关数据库更新放在同一事务中。
- 缓存失效需要考虑事务提交及并发重建，不能把一次 Redis 删除等同于完整的一致性方案。

## 错误响应

采用统一的 JSON 格式，例如 `{"message":"文章地址已存在"}`。对外响应不要包含 SQL、连接密码或堆栈。

前端按状态和错误类型显示操作入口：修改输入、重新登录、重试或返回列表。204 不应继续调用 `response.json()`。

## 必测行为

创建草稿后匿名读取为 404；发布后返回正确正文；撤回后立即不可公开读取；重复 slug 被拒绝；匿名不能访问后台；缺少 CSRF 令牌的写入被拒绝。

测试这些业务结果，比逐行验证控制器内部调用更有价值。

## 参考

- [Spring：Building a RESTful Web Service](https://spring.io/guides/gs/rest-service/)
