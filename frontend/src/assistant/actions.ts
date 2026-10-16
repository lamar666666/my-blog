import { PROJECTS } from './catalog.ts'
export type Action = {type:'search';query:string}|{type:'open_article';slug:string}|{type:'open_page';path:string}|{type:'locate_heading';text:string}|{type:'scroll_to';text:string}|{type:'set_theme';theme:'light'|'dark'}|{type:'browse_articles';query?:string;category?:string;tag?:string;page?:string}|{type:'show_comments';slug:string}|{type:'prepare_comment';slug:string;content:string;nickname?:string;parentId?:string}|{type:'copy_article_link';slug:string}|{type:'open_project';project:'blog'|'lamar-pet'|'dsh-island-theme'|'atlas';destination:'details'|'source'|'download'}|{type:'open_game';game:'duck'|'garden'}|{type:'atlas_article';slug:string}
export interface ToolMetadata {name:Action['type'];description:string;required:string[];allowed:string[];parameterTypes:Record<string,'string'>;confirmation:'none'|'visitor_submit'|'visitor_click'|'external_or_download';replayPolicy:'never'}
/** Mirrored from AssistantToolRegistry; AssistantRegistryTest verifies exact consistency. */
export const TOOL_REGISTRY:Readonly<Record<Action['type'],ToolMetadata>>=Object.fromEntries((JSON.parse(/* tool-registry:start */
`[
  {
    "name": "search",
    "description": "搜索公开文章",
    "required": [
      "type",
      "query"
    ],
    "allowed": [
      "type",
      "query"
    ],
    "parameterTypes": {
      "query": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "open_article",
    "description": "打开已发布文章",
    "required": [
      "type",
      "slug"
    ],
    "allowed": [
      "type",
      "slug"
    ],
    "parameterTypes": {
      "slug": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "open_page",
    "description": "打开公开站点页面",
    "required": [
      "type",
      "path"
    ],
    "allowed": [
      "type",
      "path"
    ],
    "parameterTypes": {
      "path": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "locate_heading",
    "description": "定位已打开文章的正文小节",
    "required": [
      "type",
      "text"
    ],
    "allowed": [
      "type",
      "text"
    ],
    "parameterTypes": {
      "text": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "scroll_to",
    "description": "定位已打开页面的内容",
    "required": [
      "type",
      "text"
    ],
    "allowed": [
      "type",
      "text"
    ],
    "parameterTypes": {
      "text": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "set_theme",
    "description": "切换浅色或深色主题",
    "required": [
      "type",
      "theme"
    ],
    "allowed": [
      "type",
      "theme"
    ],
    "parameterTypes": {
      "theme": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "browse_articles",
    "description": "按公开目录筛选文章",
    "required": [
      "type"
    ],
    "allowed": [
      "type",
      "category",
      "page",
      "query",
      "tag"
    ],
    "parameterTypes": {
      "category": "string",
      "page": "string",
      "query": "string",
      "tag": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "show_comments",
    "description": "查看已发布文章的公开评论",
    "required": [
      "type",
      "slug"
    ],
    "allowed": [
      "type",
      "slug"
    ],
    "parameterTypes": {
      "slug": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "prepare_comment",
    "description": "仅预填评论，访客确认后自行发布",
    "required": [
      "type",
      "content",
      "slug"
    ],
    "allowed": [
      "type",
      "content",
      "nickname",
      "parentId",
      "slug"
    ],
    "parameterTypes": {
      "content": "string",
      "nickname": "string",
      "parentId": "string",
      "slug": "string"
    },
    "confirmation": "visitor_submit",
    "replayPolicy": "never"
  },
  {
    "name": "copy_article_link",
    "description": "准备文章链接并等待访客点击复制",
    "required": [
      "type",
      "slug"
    ],
    "allowed": [
      "type",
      "slug"
    ],
    "parameterTypes": {
      "slug": "string"
    },
    "confirmation": "visitor_click",
    "replayPolicy": "never"
  },
  {
    "name": "atlas_article",
    "description": "在岛图选中已发布文章标记",
    "required": [
      "type",
      "slug"
    ],
    "allowed": [
      "type",
      "slug"
    ],
    "parameterTypes": {
      "slug": "string"
    },
    "confirmation": "none",
    "replayPolicy": "never"
  },
  {
    "name": "open_project",
    "description": "打开固定项目目录，外链与下载由访客确认",
    "required": [
      "type",
      "destination",
      "project"
    ],
    "allowed": [
      "type",
      "destination",
      "project"
    ],
    "parameterTypes": {
      "destination": "string",
      "project": "string"
    },
    "confirmation": "external_or_download",
    "replayPolicy": "never"
  },
  {
    "name": "open_game",
    "description": "准备游戏入口并等待访客点击进入",
    "required": [
      "type",
      "game"
    ],
    "allowed": [
      "type",
      "game"
    ],
    "parameterTypes": {
      "game": "string"
    },
    "confirmation": "visitor_click",
    "replayPolicy": "never"
  }
]`
/* tool-registry:end */) as ToolMetadata[]).map(tool=>[tool.name,tool])) as Record<Action['type'],ToolMetadata>
export interface ActionPlan { actions:Action[]; message:string }
export const PAGE_PATHS=['/','/articles','/atlas','/roundtable','/projects','/notes','/about'] as const
const PAGE_NAMES:Record<string,string>={'/':'首页','/articles':'文章列表','/atlas':'岛图','/roundtable':'圆桌','/projects':'项目','/notes':'随记','/about':'关于'}
export type ActionState='idle'|'planning'|'running'|'paused'|'stopped'|'completed'|'error'
const plain=(v:unknown):v is Record<string,unknown> => !!v && typeof v==='object' && !Array.isArray(v)
export const validSlug=(slug:unknown):slug is string => typeof slug==='string' && /^[a-zA-Z0-9-]{1,160}$/.test(slug)
function bounded(value:unknown,max:number):value is string { return typeof value==='string' && value.trim().length>0 && value.length<=max && !/[\u0000-\u001f\u007f]/.test(value) }
export function validatePlan(value:unknown):ActionPlan {
  if(!plain(value)||Object.keys(value).some(k=>!['actions','message'].includes(k))||typeof value.message!=='string'||value.message.length>500||!Array.isArray(value.actions)||value.actions.length>8) throw Error('页面操作计划格式无效')
  const actions:Action[]=value.actions.map(a=>{
    if(!plain(a))throw Error('页面操作指令无效')
    const metadata=typeof a.type==='string'&&Object.hasOwn(TOOL_REGISTRY,a.type)?TOOL_REGISTRY[a.type as Action['type']]:undefined
    if(!metadata||Object.keys(a).some(k=>!metadata.allowed.includes(k))||metadata.required.some(k=>!Object.hasOwn(a,k)))throw Error('不支持的页面操作字段')
    if(['browse_articles','show_comments','prepare_comment','copy_article_link','open_project','open_game','atlas_article'].includes(String(a.type))) {
      if(a.type==='browse_articles'&&Object.entries(a).every(([k,v])=>k==='type'||(k==='page'?typeof v==='string'&&/^[1-9]\d{0,3}$/.test(v)&&Number(v)<=1000:bounded(v,k==='query'?200:100))))return a as Action
      if(['show_comments','copy_article_link','atlas_article'].includes(String(a.type))&&validSlug(a.slug))return a as Action
      if(a.type==='prepare_comment'&&validSlug(a.slug)&&bounded(a.content,500)&&(a.nickname===undefined||bounded(a.nickname,30))&&(a.parentId===undefined||typeof a.parentId==='string'&&/^[1-9]\d{0,14}$/.test(a.parentId)&&Number.isSafeInteger(Number(a.parentId))))return a as Action
      if(a.type==='open_project'&&typeof a.project==='string'&&typeof a.destination==='string'&&['blog','lamar-pet','dsh-island-theme','atlas'].includes(String(a.project))&&['details','source','download'].includes(a.destination)&&PROJECTS[a.project]?.[a.destination as 'details'|'source'|'download'])return a as Action
      if(a.type==='open_game'&&typeof a.game==='string'&&['duck','garden'].includes(String(a.game)))return a as Action
      throw Error('页面操作参数无效')
    }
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
  async startPlan(plan:unknown) {
    this.invalidate();this.plan=undefined;this.index=0
    try {this.plan=validatePlan(plan);this.adapter.prepare?.(this.plan.actions)}catch(e){this.update('error',e instanceof Error?e.message:'无效操作');return}
    await this.run()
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
  if(a.type==='browse_articles')return `浏览文章（第 ${a.page||'1'} 页）`
  if(a.type==='show_comments')return '查看文章评论'
  if(a.type==='prepare_comment')return '准备评论预览（等待访客提交）'
  if(a.type==='copy_article_link')return '等待点击复制文章链接'
  if(a.type==='open_project')return `打开项目 ${a.project} ${a.destination}`
  if(a.type==='open_game')return `等待点击进入游戏 ${a.game}`
  if(a.type==='atlas_article')return `在岛图显示 ${a.slug}`
  return a.theme==='dark'?'切换深色主题':'切换浅色主题'
}

export function validateTurn(value:unknown):ActionPlan & {intent:'answer'|'actions'|'clarify';options?:{label:string;send:string}[];conversationReply?:string;subgoals?:{title:string;tool:Action['type']}[]} {
  if(!plain(value)||Object.keys(value).some(k=>!['intent','actions','message','options','conversationReply','subgoals'].includes(k))||typeof value.intent!=='string'||!['answer','actions','clarify'].includes(value.intent))throw Error('助手响应格式无效')
  const plan=validatePlan({actions:value.actions,message:value.message})
  if(value.intent!=='actions'&&plan.actions.length)throw Error('问答响应包含意外操作')
  if(value.intent==='clarify'&&!plan.message.trim())throw Error('澄清消息不能为空')
  let conversationReply:string|undefined
  if(Object.hasOwn(value,'conversationReply')) {
    if(value.intent!=='answer'||plan.actions.length||plan.message!==''||!bounded(value.conversationReply,200)||/(?:已(?:经)?(?:完成|打开|切换|复制|发布|下载|执行|提交)|操作完成)/s.test(value.conversationReply))throw Error('社交回复格式无效')
    conversationReply=value.conversationReply.trim()
  }
  let options:{label:string;send:string}[]|undefined
  if(value.options!==undefined){
    if(!Array.isArray(value.options)||value.options.length>4)throw Error('澄清选项格式无效')
    options=value.options.map(o=>{if(!plain(o)||Object.keys(o).some(k=>!['label','send'].includes(k))||!bounded(o.label,40)||!bounded(o.send,200))throw Error('澄清选项无效');return {label:o.label.trim(),send:o.send.trim()}})
    if(value.intent!=='clarify'&&options.length)throw Error('非澄清响应不能携带选项')
    if(!options.length)options=undefined
  }
  let subgoals:{title:string;tool:Action['type']}[]|undefined
  if(Object.hasOwn(value,'subgoals')){
    if(value.intent!=='actions'||!plan.actions.length||!Array.isArray(value.subgoals)||value.subgoals.length<1||value.subgoals.length>6)throw Error('任务计划格式无效')
    subgoals=value.subgoals.map(g=>{if(!plain(g)||Object.keys(g).some(k=>!['title','tool'].includes(k))||!bounded(g.title,80)||typeof g.tool!=='string'||!Object.hasOwn(TOOL_REGISTRY,g.tool))throw Error('任务子目标无效');return {title:g.title.trim(),tool:g.tool as Action['type']}})
  }
  const result={...plan,intent:value.intent as 'answer'|'actions'|'clarify',...(options?{options}:{}),...(conversationReply?{conversationReply}:{}),...(subgoals?{subgoals}:{})}
  return result
}
