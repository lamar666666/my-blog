## CSRF 解决什么问题

浏览器可能自动携带会话 Cookie。攻击页面可以诱导浏览器向目标网站发起请求，服务端若只检查登录状态，就可能把它当成用户操作。

CSRF 防护要求修改状态的请求携带服务器认可的令牌。认证、授权和 CSRF 校验分别处理身份、操作权限与请求来源约束。

HttpOnly 限制脚本读取 Cookie，不阻止浏览器发送 Cookie；HTTPS 保护传输，也不替代 CSRF 校验。

## 本项目的请求流程

1. 请求 `/api/auth/csrf`，建立会话并取得 token、headerName。
2. 登录请求携带 Cookie 和该请求头。
3. 保存、发布、删除继续携带令牌和会话。
4. 退出后重新取得安全上下文，不复用失效凭据。

前端通过同源 `/api` 访问后端，避免额外的跨域 Cookie 配置。

## 客户端实现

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
      const tokenResponse = await fetch('/api/auth/csrf', {
        credentials: 'same-origin'
      })
      if (!tokenResponse.ok) throw new Error('获取令牌失败')
      csrf = await tokenResponse.json()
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

请求头名以服务端返回值为准。上传 FormData 时不要手动设置 multipart Content-Type，让浏览器生成 boundary。

## 401、403 排查

- 检查 Cookie 是否发送，是否与获取令牌时属于同一会话。
- 检查 token、headerName、请求方法和代理转发。
- 检查管理员身份与权限。
- 检查会话是否过期，以及域名、Cookie 路径、Secure 配置。

检查顺序会影响最终状态码。无令牌写入可能先被 CSRF 过滤器拦截，不能仅凭 403 判定是密码错误。

## 负向测试

登录后完成合法写入，再保留 Cookie、移除 CSRF 头重复请求，确认被拒绝。注意测试工具可能沿用会话级请求头，必须检查实际发出的请求。

对失败的创建或删除不要盲目自动重试。网络失败时服务端可能已经完成操作；需要查询确认，或为请求设计幂等约定。

## 参考

- [Spring Security：CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)
