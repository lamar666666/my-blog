export interface Article { id:number; title:string; slug:string; excerpt:string; aiSummary?:string; content:string; category:string; tags:string; cover:string; published:boolean; featured:boolean; createdAt:string; updatedAt:string; publishedAt:string|null; publishAt?:string|null; readingMinutes?:number; views?:number; snippet?:string|null }
export interface ArticleRevision { id:number; articleId:number; title:string; slug:string; excerpt:string; content:string; category:string; tags:string; cover:string; published:boolean; featured:boolean; savedAt:string }
export interface StatsPoint { date:string; pv:number; uv:number }
export interface StatsTop { slug:string; title:string; views:number }
export interface Stats { todayPv:number; todayUv:number; daily:StatsPoint[]; top:StatsTop[] }
export interface ArticlePage { items:Article[]; total:number; page:number; size:number }
export interface ArticleComment { id:number; articleId:number; parentId:number|null; nickname:string; content:string; createdAt:string; parentNickname?:string; articleTitle?:string; replies?:ArticleComment[] }
let csrf: {token:string; headerName:string}|null = null
export class ApiError extends Error {
  readonly status:number
  readonly code?:string
  constructor(message:string,status:number,code?:string){super(message);this.name='ApiError';this.status=status;this.code=code}
}
async function csrfToken(signal?:AbortSignal|null){
  if(!csrf){const response=await fetch('/api/auth/csrf',{credentials:'same-origin',signal});if(!response.ok)throw new ApiError('无法获取安全令牌',response.status);csrf=await response.json()}
  return csrf
}
async function send(path:string,options:RequestInit):Promise<Response>{
  const mutation=!['GET','HEAD','OPTIONS'].includes((options.method||'GET').toUpperCase())
  for(let attempt=0;attempt<2;attempt++){
    const headers=new Headers(options.headers)
    if(options.body&&!(options.body instanceof FormData))headers.set('Content-Type','application/json')
    const token=mutation?await csrfToken(options.signal):null
    if(token)headers.set(token.headerName,token.token)
    const response=await fetch('/api'+path,{...options,headers,credentials:'same-origin'})
    if(response.ok)return response
    const body=await response.json().catch(()=>({}))
    // Only an explicit security-filter rejection can be retried. A network
    // failure or permission denial must never replay a possibly applied effect.
    if(response.status===403){if(csrf?.token===token?.token)csrf=null
      if(body.code==='CSRF_INVALID'&&mutation&&attempt===0&&!options.signal?.aborted)continue}
    throw new ApiError(body.message||`请求失败（${response.status}）`,response.status,typeof body.code==='string'?body.code:undefined)
  }
  throw new Error('请求未完成')
}
export async function request<T>(path:string,options:RequestInit={}):Promise<T>{
  const response=await send(path,options)
  if(response.status===204){if(path.includes('logout'))csrf=null;return undefined as T}
  return response.json()
}
export async function requestBlob(path:string,options:RequestInit={}):Promise<Blob>{
  const response=await send(path,options)
  return response.blob()
}
export async function postStream(path:string,body:unknown,signal?:AbortSignal):Promise<ReadableStream<Uint8Array>>{
  const response=await send(path,{method:'POST',body:JSON.stringify(body),signal})
  if(!response.body)throw new Error('服务不支持流式响应')
  return response.body
}
export function track(path:string) {
  request('/track',{method:'POST',body:JSON.stringify({path})}).catch(()=>{})
}
export const dateLabel = (value:string|null) => value ? new Date(value).toLocaleDateString('zh-CN',{year:'numeric',month:'2-digit',day:'2-digit'}).replaceAll('/','.') : '草稿'
export const readingTime = (a:Article) => a.readingMinutes ?? Math.max(2,Math.ceil(a.content.length/400))
