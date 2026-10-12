> **官方文档导读** · 来源：MyBatis-Plus 项目团队。本文由本站整理，不是原文转载。整理于 2026-10-12。

## 为什么值得读

条件构造器把等值、模糊匹配和条件组合表达成一组方法调用，适合需要按多个可选条件筛选数据的接口。[阅读原文：条件构造器](https://baomidou.com/guides/wrapper/)

## 先把业务条件写明白

以公开文章列表为例，发布状态应由服务端固定；关键词只参与允许的搜索字段。以下示例由本站根据博客场景编写：

```java
QueryWrapper<Article> query = new QueryWrapper<>();
query.eq("published", true);
if (keyword != null && !keyword.isBlank()) {
    query.like("title", keyword.trim());
}
query.orderByDesc("published_at");
```

## 使用边界

后端应控制列名和排序选项，不能把客户端提交的整段 SQL 直接交给查询接口。涉及原始 SQL 片段的方法，需要仔细阅读官方对参数和注入风险的说明。

## 在项目里检查一次

把公开列表和后台列表分别写成业务条件，验证访客查询始终排除草稿。条件构造器是表达工具，不能替代权限规则。

更复杂的嵌套条件与方法适用范围，请查看官方原文。
