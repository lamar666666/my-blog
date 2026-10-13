import { PROJECTS } from './catalog.ts'
import { PAGE_PATHS, validSlug } from './actions.ts'
import type { Action } from './actions.ts'
export function ensureActive(signal:AbortSignal) { if(signal.aborted)throw Error('操作已停止') }
export async function waitFor<T>(get:()=>T|null,signal:AbortSignal,timeout=8000):Promise<T> {
  const started=Date.now()
  while(true) {
    ensureActive(signal)
    const value=get();if(value!==null)return value
    if(Date.now()-started>=timeout)throw Error('等待页面加载超时，请确认当前页面后重试')
    await new Promise<void>((resolve,reject)=>{
      const cancel=()=>{clearTimeout(timer);reject(Error('操作已停止'))}
      const timer=setTimeout(()=>{signal.removeEventListener('abort',cancel);resolve()},Math.min(80,timeout))
      signal.addEventListener('abort',cancel,{once:true})
    })
  }
}

export function conversationHistory(messages:{role:'user'|'assistant';text:string;progress?:string;action?:boolean;context?:boolean}[]) {
  const out:{role:'user'|'assistant';content:string}[]=[];let total=0
  for(const m of messages.filter(m=>!m.context&&!m.action&&!m.progress&&m.text.trim()&&m.text.length<=2000).slice(-10).reverse()) {
    if(total+m.text.length>4000)break
    out.unshift({role:m.role,content:m.text});total+=m.text.length
  }
  return out
}
export interface PageContext {path:string;article?:string;query?:string;category?:string;tag?:string;page?:string}
export function pageContext(route:{path:string;params:Record<string,unknown>;query:Record<string,unknown>}):PageContext {
  const page:PageContext={path:route.path},slug=route.params.slug
  if(validSlug(slug)&&route.path==='/articles/'+slug)page.article=slug
  if(route.path==='/articles')for(const [key,field] of [['q','query'],['category','category'],['tag','tag'],['page','page']] as const) {
    const value=route.query[key]
    if(typeof value==='string'&&value.length<=(field==='query'?200:100)&&value.trim()&&!/[\u0000-\u001f\u007f]/.test(value)&&(field!=='page'||/^[1-9]\d{0,3}$/.test(value)&&Number(value)<=1000))page[field]=value
  }
  return page
}
export function sourcePath(source:{slug?:unknown;path?:unknown}):string|null {
  if(source.path!==undefined)return typeof source.path==='string'&&((PAGE_PATHS as readonly string[]).includes(source.path)||/^\/projects\/(blog|lamar-pet|atlas)$/.test(source.path)||/^\/articles\/[a-zA-Z0-9-]{1,160}$/.test(source.path))?source.path:null
  return validSlug(source.slug)?'/articles/'+source.slug:null
}
export interface Confirmation {label:string;href?:string;perform?:()=>void|Promise<void>}
export class VisitorConfirmation {
  pending:Confirmation|undefined
  private accept?:()=>Promise<void>
  private changed:(value:Confirmation|undefined)=>void
  constructor(changed:(value:Confirmation|undefined)=>void=()=>{}) {this.changed=changed}
  request(value:Confirmation,signal:AbortSignal):Promise<void> {
    ensureActive(signal)
    if(this.pending)throw Error('已有待确认操作')
    return new Promise((resolve,reject)=>{
      const clear=()=>{signal.removeEventListener('abort',cancel);this.pending=undefined;this.accept=undefined;this.changed(undefined)}
      const cancel=()=>{clear();reject(Error('操作已停止'))}
      this.pending=value
      this.accept=async()=>{this.accept=undefined;try {ensureActive(signal);const result=value.perform?.();await result;ensureActive(signal);clear();resolve()}catch(e){clear();reject(e)}}
      signal.addEventListener('abort',cancel,{once:true});this.changed(value)
    })
  }
  async confirm() {await this.accept?.()}
}
const normalize=(s:string)=>s.trim().replace(/\s+/g,' ').toLocaleLowerCase()
export function chooseHeading<T extends {textContent:string|null;id:string}>(headings:T[],text:string):T|null {
  return chooseLandmark(headings.filter(h=>/^section-\d+$/.test(h.id)),text)
}
export function chooseLandmark<T extends {textContent:string|null}>(valid:T[],text:string):T|null {
  const needle=normalize(text)
  const exact=valid.filter(h=>normalize(h.textContent||'')===needle)
  if(exact.length===1)return exact[0]!
  if(exact.length>1)return null
  const partial=valid.filter(h=>normalize(h.textContent||'').includes(needle))
  return partial.length===1?partial[0]!:null
}
export class NavigationCheckpoint {
  private committed=new WeakMap<object,string>()
  commit(action:object,path:string) { this.committed.set(action,path) }
  verify(action:object,path:string) {
    const target=this.committed.get(action)
    if(!target)return false
    if(target!==path)throw Error('暂停后页面已改变，请重新发起操作')
    return true
  }
}

export class HeadingContext {
  private articles=new WeakMap<object,string|null>()
  bind(actions:Action[],initial:string|null) {
    let article=initial
    for(const action of actions) {
      if(action.type==='open_article'||action.type==='show_comments'||action.type==='prepare_comment')article=action.slug
      else if(['search','open_page','browse_articles','open_project','open_game','atlas_article'].includes(action.type))article=null
      else if(action.type==='locate_heading')this.articles.set(action,article)
    }
  }
  verify(action:object,slug:string) {
    const expected=this.articles.get(action)
    if(!expected)throw Error('请先打开一篇文章，再定位章节')
    if(expected!==slug)throw Error('暂停后文章已改变，请重新发起操作')
    return expected
  }
}

export type PublicRouteTarget=string|{path:string;query:Record<string,string>}
/** Binds a page interaction to the route established by the plan, including filters/hash. */
export class PageRouteContext {
  private pages=new WeakMap<object,string>()
  bind(actions:Action[],initial:string,resolve:(target:PublicRouteTarget)=>string) {
    let page=initial
    for(const action of actions) {
      if(action.type==='open_article'||action.type==='show_comments'||action.type==='prepare_comment')page=resolve('/articles/'+action.slug)
      else if(action.type==='open_page')page=resolve(action.path)
      else if(action.type==='search')page=resolve({path:'/articles',query:{q:action.query}})
      else if(action.type==='browse_articles')page=resolve(browseTarget(action))
      else if(action.type==='open_project'&&action.destination==='details')page=resolve(PROJECTS[action.project]!.details)
      else if(action.type==='atlas_article')page=resolve('/atlas')
      else if(action.type==='scroll_to')this.pages.set(action,page)
    }
  }
  verify(action:object,current:string) {
    const expected=this.pages.get(action)
    if(!expected||expected!==current)throw Error('暂停后页面已改变，请重新发起操作')
    return expected
  }
}
export function browseTarget(action:Extract<Action,{type:'browse_articles'}>):{path:string;query:Record<string,string>} {
  const query:Record<string,string>={page:action.page||'1'}
  if(action.query)query.q=action.query
  if(action.category)query.category=action.category
  if(action.tag)query.tag=action.tag
  return {path:'/articles',query}
}
