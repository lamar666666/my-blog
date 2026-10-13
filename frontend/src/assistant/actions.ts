export type Action = {type:'search';query:string}|{type:'open_article';slug:string}|{type:'open_page';path:string}|{type:'locate_heading';text:string}|{type:'scroll_to';text:string}|{type:'set_theme';theme:'light'|'dark'}
export interface ActionPlan { actions:Action[]; message:string }
export const PAGE_PATHS=['/','/articles','/atlas','/projects','/notes','/about'] as const
const PAGE_NAMES:Record<string,string>={'/':'首页','/articles':'文章列表','/atlas':'岛图','/projects':'项目','/notes':'随记','/about':'关于'}
export type ActionState='idle'|'planning'|'running'|'paused'|'stopped'|'completed'|'error'
const plain=(v:unknown):v is Record<string,unknown> => !!v && typeof v==='object' && !Array.isArray(v)
export const validSlug=(slug:unknown):slug is string => typeof slug==='string' && /^[a-zA-Z0-9-]{1,160}$/.test(slug)
function bounded(value:unknown,max:number):value is string { return typeof value==='string' && value.trim().length>0 && value.length<=max && !/[\u0000-\u001f\u007f]/.test(value) }
export function validatePlan(value:unknown):ActionPlan {
  if(!plain(value)||Object.keys(value).some(k=>!['actions','message'].includes(k))||typeof value.message!=='string'||value.message.length>500||!Array.isArray(value.actions)||value.actions.length>4) throw Error('页面操作计划格式无效')
  const actions:Action[]=value.actions.map(a=>{
    if(!plain(a))throw Error('页面操作指令无效')
    const field=a.type==='search'?'query':a.type==='open_article'?'slug':a.type==='open_page'?'path':a.type==='locate_heading'?'text':a.type==='scroll_to'?'text':a.type==='set_theme'?'theme':''
    if(!field||Object.keys(a).length!==2||!Object.hasOwn(a,field))throw Error('不支持的页面操作')
    if(a.type==='search'&&bounded(a.query,200))return {type:'search',query:a.query}
    if(a.type==='open_article'&&validSlug(a.slug))return {type:'open_article',slug:a.slug}
    if(a.type==='open_page'&&typeof a.path==='string'&&(PAGE_PATHS as readonly string[]).includes(a.path))return {type:'open_page',path:a.path}
    if(a.type==='locate_heading'&&bounded(a.text,160))return {type:'locate_heading',text:a.text}
    if(a.type==='scroll_to'&&bounded(a.text,160))return {type:'scroll_to',text:a.text}
    if(a.type==='set_theme'&&(a.theme==='light'||a.theme==='dark'))return {type:'set_theme',theme:a.theme}
    throw Error('页面操作参数无效')
  })
  return {actions,message:value.message}
}
interface Adapter {
  plan:(message:string,signal:AbortSignal)=>Promise<unknown>
  execute:(action:Action,signal:AbortSignal)=>Promise<void>
  allowed:()=>boolean
  changed?:(state:ActionState,message:string)=>void
  cleanup?:()=>void
  prepare?:(actions:Action[])=>void
}
/** Each pause/stop invalidates the generation as well as aborting network work. */
export class ActionController {
  state:ActionState='idle'
  message=''
  private adapter:Adapter
  private generation=0
  private abort?:AbortController
  private plan?:ActionPlan
  private index=0
  private prompt=''
  constructor(adapter:Adapter) { this.adapter=adapter }
  private update(state:ActionState,message:string) { this.state=state;this.message=message;this.adapter.changed?.(state,message) }
  private invalidate() { ++this.generation;this.abort?.abort();this.adapter.cleanup?.() }
  stop() { this.invalidate();this.plan=undefined;this.update('stopped','操作已停止') }
  pause() {
    if(this.state!=='running'&&this.state!=='planning')return
    this.invalidate();this.update('paused','检测到手动操作，已暂停。继续前会重新检查当前页面。')
  }
  async start(message:string) {
    this.invalidate();this.plan=undefined;this.index=0;this.prompt=message
    await this.run()
  }
  async resume() { if(this.state==='paused')await this.run() }
  private async run() {
    const generation=++this.generation;const abort=new AbortController();this.abort=abort
    const current=()=>generation===this.generation&&!abort.signal.aborted
    try {
      if(!this.adapter.allowed())throw Error('管理页面不支持助手操作')
      if(!this.plan) {
        this.update('planning','正在规划页面操作…')
        const result=await this.adapter.plan(this.prompt,abort.signal)
        if(!current())return
        this.plan=validatePlan(result)
        this.adapter.prepare?.(this.plan.actions)
      }
      this.update('running',this.plan.message||'正在执行页面操作…')
      while(this.index<this.plan.actions.length) {
        if(!current())return
        if(!this.adapter.allowed())throw Error('管理页面不支持助手操作')
        const action=this.plan.actions[this.index]!
        this.update('running',`执行 ${this.index+1}/${this.plan.actions.length}：${describeAction(action)}`)
        await this.adapter.execute(action,abort.signal)
        if(!current())return
        this.index++
      }
      this.update('completed',this.plan.actions.length?'页面操作已完成':this.plan.message||'没有可执行的页面操作')
    } catch(e) {
      if(!current())return
      this.invalidate();this.update('error',`操作停止：${e instanceof Error?e.message:'未知错误'}`)
    }
  }
}
export function describeAction(a:Action) {
  if(a.type==='search')return `搜索「${a.query}」`
  if(a.type==='open_article')return `打开文章 ${a.slug}`
  if(a.type==='open_page')return `打开${PAGE_NAMES[a.path]??'页面'}`
  if(a.type==='locate_heading')return `定位「${a.text}」`
  if(a.type==='scroll_to')return `定位「${a.text}」`
  return a.theme==='dark'?'切换深色主题':'切换浅色主题'
}
