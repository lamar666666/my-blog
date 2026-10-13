## 为什么给博客加 AI

文章积到十几篇后，关键词搜索只能定位标题。而"哪篇讲了 Redis 淘汰策略""这个站是怎么部署的"这类问题，对话式入口更顺。

这个项目也是个完整的 AI 应用开发练手：会话协议、上下文组装、限流、成本与失败兜底，一环不少。本篇记录实现方式。

## 接口协议

只暴露一个接口，客户端把对话历史一起发过来：

```
POST /api/ai/chat
{
  "messages": [
    { "role": "user", "content": "..." },
    { "role": "assistant", "content": "..." }
  ]
}
```

约束：最多 10 条、role 只允许 `user`/`assistant`、最后一条必须是 `user`、单条 2000 字、最新问题 500 字、全量 4000 字。DTO 用 Jakarta Validation 注解 + 服务端二次校验，越界直接 400。

返回：

```
{
  "reply": "...",
  "related": [{ "slug": "...", "title": "..." }]
}
```

`related` 是服务端按问题打分挑出的相关文章，前端渲染成可点链接——AI 是入口，原文才是答案。

## 上下文组装

没有上向量库，规模不匹配。做法是"目录 + 正文摘录"两段式：

1. **目录**：全部已发布文章的标题、分类、摘要、链接，拼进 system prompt，约三千字，模型知道"这个站有什么"。
2. **正文摘录**：对最新问题做中文 bigram + 英文词分词，按标题 +4 / 标签 +3 / 分类 +2 / 摘要 +1 / 正文 +1 打分，把得分最高的前 2 篇正文（各截 3000 字）追加进 prompt。

```java
for (String token : tokens) {
    if (a.title != null && a.title.contains(token)) score += 4;
    if (a.tags != null && a.tags.toLowerCase().contains(token)) score += 3;
    if (a.category != null && a.category.contains(token)) score += 2;
    if (a.excerpt != null && a.excerpt.contains(token)) score += 1;
    if (a.content != null && a.content.contains(token)) score += 1;
}
```

命中的正文和问题一起送给模型，"某篇文章里怎么说的"就有据可依，而不是凭摘要猜。system prompt 同时约束：只讲中文、不超过 300 字、优先引用相关正文、不知道就直说。

## 多轮与成本

历史由前端保存、随请求上传（最多 10 条），服务端无状态，不需要为访客建会话表。"上面那篇还有吗"这类指代靠历史里的上下文解决。

成本的控制点：

- `max_tokens=600` 封顶输出；
- 输入总长 4000 字，加上目录和正文摘录，单次请求 token 量可估算；
- 按 IP 每 5 分钟 10 次，全站每天 300 次，内存计数器即可，不借 Redis；
- CSRF 令牌是全站既有门槛，纯脚本刷接口先被挡在 403。

上游错误做了区分：401/403 是密钥配置问题，429 是限流繁忙，超时单独提示，其余归并 502，并在日志里记 `prompt_tokens`/`completion_tokens` 方便看用量。

## 为什么不是流式

刻意的取舍：回复被限制在几百字以内，非流式的等待可接受，省掉整个 SSE 链路、断线重连和前端增量渲染。以后要做长回答，第一步是把它换成 `text/event-stream`，协议本身不用动。

## 前端

右下角悬浮按钮 + 面板组件 `AiChat.vue`，挂在 `App.vue`，管理后台路径不渲染。回复按站内 `renderMarkdown` 渲染（DOMPurify 已过滤），代码块和链接都有样式；错误信息也渲染成一条助手气泡，不会出现"点了没反应"。

## 测试

`AiApiTest` 覆盖：无 CSRF 令牌的 403、空消息/超长/非法 role/非 user 结尾的 400、未配密钥的 503、按 IP 的 429 限流。MockMvc 里用 `setRemoteAddr` 给每个测试分配独立 IP，互不干扰。

## 目前的能力边界

正文摘录只取前 3000 字，长文末尾的内容模型看不到；打分是关键词命中，同义词覆盖不了；历史只在客户端内存，刷新即清空。这些对十几篇文章的博客够用。文章涨到几百篇时，升级路径是打分换成 BM25 或向量检索，其余不动。
