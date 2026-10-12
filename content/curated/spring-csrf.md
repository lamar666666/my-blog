> **技术实战笔记** · 原理参考：Spring Security 官方文档。请求流程、测试方法与排错案例为本站编写，不是原文转载。更新于 2026-10-12。

## Cookie 能证明会话，不能单独证明操作意图

管理员登录博客后，浏览器会按 Cookie 的规则携带会话信息。服务端据此知道请求属于谁，但这不能单独说明“这次删除文章的操作，确实是用户在可信页面上发起的”。

CSRF 防护关注这条边界：对会改变状态的请求，除了认证与授权，还要验证服务器认可的安全令牌。[Spring Security 的 CSRF 文档](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)给出了框架机制和配置方式。下面只讨论基于浏览器会话的博客后台。

## 认证、授权与 CSRF 分别回答什么

认证回答“请求属于谁”，授权回答“这个身份能否做这件事”，CSRF 防护则检查写入请求是否满足安全令牌要求。即使用户名密码完全正确，也不代表每个随后到达的请求都可以直接写入。

HttpOnly 可以限制脚本读取会话 Cookie，但不会让浏览器停止发送 Cookie。HTTPS 保护传输，SameSite 调整跨站携带规则，这些措施有价值，却不应被理解成一个可以替代全部请求校验的开关。

## 用同源 API 把流程保持简单

本站博客前端访问同源的 `/api`，由代理转发到后端。登录前先请求 `/api/auth/csrf`，得到令牌内容和对应请求头名。登录、保存、删除等请求携带令牌，同时让浏览器正常发送会话 Cookie。

先取得令牌并不等于已登录。它只建立后续请求需要的安全上下文；登录成功后，后台资源仍然需要管理员权限。调试时必须把这两种状态区分开。

## 一个与博客接口对应的客户端练习

以下函数演示令牌和 Cookie 怎样一起进入请求。它省略并发请求去重与登录界面，调用方仍需展示错误状态。

```typescript
let csrf: { token: string; headerName: string } | null = null

async function api(path: string, options: RequestInit = {}) {
  const headers = new Headers(options.headers)
  const method = (options.method ?? 'GET').toUpperCase()
  if (options.body && !(options.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json')
  }
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    if (!csrf) {
      const response = await fetch('/api/auth/csrf', { credentials: 'same-origin' })
      if (!response.ok) throw new Error('无法取得安全令牌')
      csrf = await response.json()
    }
    if (csrf) headers.set(csrf.headerName, csrf.token)
  }
  const response = await fetch('/api' + path, {
    ...options, headers, credentials: 'same-origin'
  })
  if (!response.ok) {
    if (response.status === 403) csrf = null
    throw new Error(`请求失败：${response.status}`)
  }
  return response.status === 204 ? undefined : response.json()
}
```

注意请求头名来自服务器，不能猜测项目一定使用某个固定名称。上传 FormData 时，也不应手动指定包含边界的 multipart Content-Type，交给浏览器生成更可靠。

## 403 出现时，先看失败发生在哪一步

如果登录本身失败，检查登录请求是否也带了令牌，Cookie 是否与取得令牌时的会话一致。如果只有保存失败，检查请求方法、请求头和代理是否正确转发。

401 与 403 可以来自不同检查阶段，不能仅凭一个状态码断定原因。没有令牌的写入可能先被 CSRF 过滤器拦截；认证信息与权限的检查也可能影响最终响应。结合服务端响应说明与日志排查，避免把所有问题都解释成“密码错了”。

## 一次有效的负向测试

先登录并完成一次合法保存，再构造第二个请求：保留同一会话 Cookie，但真正移除 CSRF 请求头。这个写入应该失败。随后补回令牌，确认请求可以正常通过。

测试工具可能自动保存全局请求头。你以为本次没有传令牌，实际上工具仍沿用了上一次的 Header，便会得到误导性结果。检查实际发出的请求，而不是只看测试代码参数，这是容易忽略的一步。

还应测试退出后的行为：后台读取不能继续使用已退出的身份；重新进入时重新获取安全上下文，不复用过期的令牌与会话。

## 不要把错误变成静默重试

安全令牌失效时可以提示刷新或重新登录，但不要无限重放创建、支付、删除等写入请求。第一次操作是否已经在服务器完成，有时不能仅从网络错误判断，盲目重试可能制造重复记录。

对文章创建这类操作，客户端应保留用户输入，明确展示结果，必要时重新查询确认。自动重试需要另外设计幂等约定，而不是把所有非 200 响应都再发送一次。

## 发布到 HTTPS 时还要检查 Cookie 设置

本地 HTTP 开发与正式 HTTPS 的配置不同。云端应设置安全 Cookie，确认代理后的服务地址、Cookie 路径与域名一致。把浏览器地址、代理入口和后端内部地址画出来，常能看清“为什么登录了却像没登录”。

最后，保护写入不应只靠安全令牌。权限校验、输入校验、上传验证和清楚的错误处理仍需同时存在。各层负责不同问题，排错时也应逐层确认。
