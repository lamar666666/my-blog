## 流式回答不只是逐字显示

接口开启 `stream: true` 后，还需要处理检索进度、字符解码、事件边界、完成状态、取消请求和服务端资源释放。否则用户看到“停止回答”，后端却可能仍在等待模型输出。

本站前端通过 `fetch` 发送 POST 请求，读取响应流；后端用 Spring MVC 的 `SseEmitter` 返回 SSE。没有使用原生 `EventSource` 发起这个 POST 请求。

## 网络分块不等于一条事件

一次 `reader.read()` 可能只读到半行，也可能同时包含多条事件。中文 UTF-8 字符本身也可能被拆在两个网络块中。

因此要分开处理两个边界：用持续的 `TextDecoder` 还原字符，再用缓冲区解析 SSE 事件。不能每读一个网络块，就假定它是一段完整 JSON。

```typescript
const decoder = new TextDecoder()
while (true) {
  const {done, value} = await reader.read()
  if (done) {
    parser.feed(decoder.decode())
    break
  }
  parser.feed(decoder.decode(value, {stream: true}))
}
```

这只是读取循环示例，`parser` 还需要处理空行、换行形式、注释及同一事件的多行 `data`。[MDN 的 SSE 文档](https://developer.mozilla.org/en-US/docs/Web/API/Server-sent_events/Using_server-sent_events)说明了事件字段和空行分隔规则。

## 把进度和回答内容分开

检索过程不应混入最终 Markdown 回答。可以使用命名事件传进度和资料，再用普通事件传文本增量：

```text
event: progress
data: {"stage":"retrieving","message":"正在检索站内文章"}

event: meta
data: [{"slug":"reading-mysql-explain","title":"MySQL EXPLAIN","excerpt":"正文片段"}]

data: 联合索引需要结合过滤和排序条件设计。

event: done
data:
```

`done` 表示正常完成；`error` 表示失败。连接结束却没有收到终止事件时，应把结果标为中断，而不是把已有的半段内容当作完整答案。

进度应该由真实步骤产生。前端不能先显示“找到三篇资料”，再等待服务端告诉它到底有没有检索命中。

## 取消要贯穿整条链路

前端用 `AbortController` 取消 fetch，并用任务版本号忽略迟到结果。但这只能保证当前界面不继续消费，不能单独保证服务器停止工作。

后端需要把同一请求拥有的资源放到可取消上下文中：

- 执行检索和模型请求的任务。
- 上游模型响应的输入流。
- 请求和读取的超时任务。

SSE 的超时、错误和完成回调负责取消这些资源。已经取消后才附加的资源，也要立即关闭，防止“先取消、后连接成功”的竞争。

客户端突然断开时，如果服务端没有继续写数据，容器未必马上察觉。因此仍需要请求截止时间；不要承诺每一次关闭页面都会让远端模型立即停止生成或计费。

## 收到完成标记后立即结束读取

兼容部分 Chat Completions 接口的模型流会用 `[DONE]` 表示结束。收到后应退出读取循环，而不是继续等对方关闭连接。这个供应商标记与本站发送给浏览器的 `done` 事件不是同一种协议字段。

非成功响应的 body 也要关闭。只在成功分支里关闭输入流，会让上游错误路径遗漏资源释放。

使用 `BodyHandlers.ofInputStream()` 时，还要为读取阶段设置截止时间。不能只依赖建立 HTTP 响应的超时，假设后面的 `readLine()` 一定会及时返回。

## Nginx 不要把事件攒起来

应用确实在流式发送，代理仍可能缓冲响应。本站对流式接口单独配置：

```nginx
location = /api/ai/chat/stream {
    proxy_pass http://backend:8080;
    proxy_http_version 1.1;
    proxy_buffering off;
    proxy_cache off;
    proxy_read_timeout 130s;
}
```

这是核心配置片段，实际部署还包含 Host 和转发协议头。超时应结合后端的请求截止时间设置，不能把它当作任意延长模型等待的办法。行为及默认值可查 [Nginx 代理模块文档](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_buffering)。

## 用阻塞场景验证取消

正常返回的假模型无法验证取消效果。测试服务应故意提供这些行为：

1. 返回响应头后不再发送正文，验证截止时间能关闭读取。
2. 发送 `[DONE]` 后保持连接，验证程序不等待 EOF。
3. 检索还没返回时取消，验证不会继续请求模型。
4. 取消后任务或输入流才创建，验证新资源立即释放。
5. 前端已经停止时，旧响应返回，验证消息和页面均不继续变化。

同时测试中文字符跨块、CRLF 跨块和多行数据。先验证协议与状态，再调整打字动画，才能区分网络等待、代理缓冲和渲染问题。

## 延伸阅读

- [本站 AI 助手接口与进度事件](/articles/building-ai-assistant)
- [MDN：Using server-sent events](https://developer.mozilla.org/en-US/docs/Web/API/Server-sent_events/Using_server-sent_events)
- [Nginx：proxy_buffering](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_buffering)
