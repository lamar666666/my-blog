export interface Article { id:number; title:string; slug:string; excerpt:string; aiSummary?:string; content:string; category:string; tags:string; cover:string; published:boolean; featured:boolean; createdAt:string; updatedAt:string; publishedAt:string|null; readingMinutes?:number; views?:number; snippet?:string|null }
export interface StatsPoint { date:string; pv:number; uv:number }
export interface StatsTop { slug:string; title:string; views:number }
export interface Stats { todayPv:number; todayUv:number; daily:StatsPoint[]; top:StatsTop[] }
export interface ArticlePage { items:Article[]; total:number; page:number; size:number }
export interface ArticleComment { id:number; articleId:number; parentId:number|null; nickname:string; content:string; createdAt:string; parentNickname?:string; articleTitle?:string; replies?:ArticleComment[] }
let csrf: {token:string; headerName:string}|null = null
export async function request<T>(path:string, options:RequestInit = {}):Promise<T> {
  const headers = new Headers(options.headers)
  if (options.body && !(options.body instanceof FormData)) headers.set('Content-Type', 'application/json')
  if (options.method && options.method !== 'GET') {
    if (!csrf) { const res = await fetch('/api/auth/csrf', {credentials:'same-origin', signal:options.signal}); if(!res.ok) throw new Error('无法获取安全令牌'); csrf = await res.json() }
    if (csrf) headers.set(csrf.headerName, csrf.token)
  }
  const response = await fetch('/api' + path, {...options, headers, credentials:'same-origin'})
  if (!response.ok) {
    if(response.status === 403) csrf = null
    const body = await response.json().catch(() => ({}))
    throw new Error(body.message || `请求失败（${response.status}）`)
  }
  if(response.status === 204) { if(path.includes('logout')) csrf=null; return undefined as T }
  return response.json()
}
export async function postStream(path:string, body:unknown, signal?:AbortSignal):Promise<ReadableStream<Uint8Array>> {
  if (!csrf) { const res = await fetch('/api/auth/csrf', {credentials:'same-origin', signal}); if(!res.ok) throw new Error('无法获取安全令牌'); csrf = await res.json() }
  const headers = new Headers({'Content-Type':'application/json'})
  if (csrf) headers.set(csrf.headerName, csrf.token)
  const response = await fetch('/api' + path, {method:'POST', headers, body:JSON.stringify(body), credentials:'same-origin', signal})
  if (!response.ok) {
    if(response.status === 403) csrf = null
    const data = await response.json().catch(() => ({}))
    throw new Error(data.message || `请求失败（${response.status}）`)
  }
  if(!response.body) throw new Error('服务不支持流式响应')
  return response.body
}
export function track(path:string) {
  request('/track',{method:'POST',body:JSON.stringify({path})}).catch(()=>{})
}
export const dateLabel = (value:string|null) => value ? new Date(value).toLocaleDateString('zh-CN',{year:'numeric',month:'2-digit',day:'2-digit'}).replaceAll('/','.') : '草稿'
export const readingTime = (a:Article) => a.readingMinutes ?? Math.max(2,Math.ceil(a.content.length/400))
