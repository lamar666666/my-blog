<script setup lang="ts">
import { ref, reactive, nextTick, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { RouteLocationRaw } from 'vue-router'
import { Bot, X, SendHorizonal, LoaderCircle, Trash2, BookOpen, ChevronUp } from '@lucide/vue'
import { postStream, request,ApiError } from '../api'
import type { Article, ArticlePage } from '../api'
import { renderMarkdown } from '../markdown'
import { copyText } from '../clipboard'
import { useChat } from '../stores/chat'
import { useTheme } from '../stores/theme'
import { SseParser } from '../assistant/sse'
import { PROJECTS, GAMES } from '../assistant/catalog'
import { hasCapability, invokeCapability } from '../assistant/public-capabilities'
import { ActionController, validSlug, validateTurn, validatePlan, describeAction } from '../assistant/actions'
import type { Action, ActionState } from '../assistant/actions'
import { createSession, getSession, deleteSession, startRun, claim, receipt, control, streamAnswer, storedSession, storeSession, newRunId, isTerminal,keepRun,saveReceipt,savedReceipt,clearReceipt,confirmedStop,ownsRunControls,confirmedPause,recoverSession,canNotifyConfirmation,canApplyRestore } from '../assistant/graph'
import type { GraphSession, GraphObservation } from '../assistant/graph'
import { ensureActive, waitFor, chooseHeading, chooseLandmark, NavigationCheckpoint, HeadingContext, PageRouteContext, browseTarget, conversationHistory, pageContext, sourcePath, VisitorConfirmation, articleCandidates, resolveConversationChoice } from '../assistant/site'
import type { Confirmation } from '../assistant/site'
import TaskProgress from './TaskProgress.vue'
import {taskGoals} from '../assistant/task-progress'
import type {TaskGoal} from '../assistant/task-progress'
interface Source { slug:string; title:string; excerpt:string; path?:string }
interface Msg { role:'user'|'assistant'; text:string; requestText?:string; memory?:string; completed?:Action[]; initialPath?:string; candidates?:{slug:string;title:string}[]; sources?:Source[]; sourceReceived?:boolean; progress?:string; action?:boolean; context?:boolean; options?:{label:string;send:string}[]; picked?:string;goals?:TaskGoal[] }
const route=useRoute(),router=useRouter(),chat=useChat(),theme=useTheme()
const pending=ref(false),input=ref(''),mode=ref<'auto'|'chat'|'actions'>('auto')
const actionState=ref<ActionState>('idle'),actionMessage=ref('')
const greeting:Msg={role:'assistant',text:'你好，我是孤岛的站内助手。可以直接问我站内内容，也可以让我浏览文章、查看评论、准备评论预览或打开项目。发布评论、复制和外部链接由你点击确认。',context:true}
const msgs=ref<Msg[]>([{...greeting}]),list=ref<HTMLElement>()
let chatGeneration=0,chatAbort:AbortController|undefined,planningTurn=false
let highlighted:HTMLElement|undefined,highlightTimer:ReturnType<typeof setTimeout>|undefined
const checkpoints=new NavigationCheckpoint(),headingContext=new HeadingContext(),pageRoutes=new PageRouteContext()
let planningArticle:string|null=null
const confirmation=ref<Confirmation>()
const confirmationGate=new VisitorConfirmation(value=>{confirmation.value=value;notifyGraphConfirmation(!!value)})
function confirmVisitor(e:MouseEvent) {if(!e.isTrusted){e.preventDefault();return}void confirmationGate.confirm()}
function currentArticle() { const slug=String(route.params.slug||'');return validSlug(slug)&&route.path==='/articles/'+slug?slug:null }
let navigation:{target:string;signal:AbortSignal;action:Action}|undefined
function clearHighlight() {
  if(highlightTimer)clearTimeout(highlightTimer)
  highlighted?.classList.remove('assistant-target');highlighted=undefined;highlightTimer=undefined
}
function checked(signal:AbortSignal) { ensureActive(signal);if(route.path.startsWith('/admin'))throw Error('管理页面不支持助手操作') }
// Simulated human layer: a floating cursor glides to real controls and clicks
// them, so page actions read as someone operating the site, not teleporting.
const reducedMotion=matchMedia('(prefers-reduced-motion: reduce)').matches
const cursor=reactive({x:0,y:0,on:false,press:false})
function showCursor(){if(!cursor.on){cursor.x=Math.min(innerWidth-30,Math.max(30,innerWidth*0.8));cursor.y=Math.min(innerHeight-30,Math.max(30,innerHeight*0.74))}cursor.on=true}
function hideCursor(){cursor.on=false;cursor.press=false}
function delay(ms:number,signal:AbortSignal){return new Promise<void>((resolve,reject)=>{const t=setTimeout(()=>{signal.removeEventListener('abort',cancel);resolve()},ms);const cancel=()=>{clearTimeout(t);reject(Error('操作已停止'))};signal.addEventListener('abort',cancel,{once:true})})}
const visible=(el:Element|null|undefined):el is HTMLElement=>{
  if(!(el instanceof HTMLElement))return false
  const r=el.getBoundingClientRect()
  return r.width>4&&r.height>4&&r.bottom>0&&r.right>0&&r.top<innerHeight&&r.left<innerWidth
}
async function glideTo(x:number,y:number,signal:AbortSignal){
  if(reducedMotion){cursor.x=x;cursor.y=y;return}
  showCursor()
  const sx=cursor.x,sy=cursor.y,t0=performance.now(),dur=380+Math.min(340,Math.hypot(x-sx,y-sy)*0.5)
  while(true){
    checked(signal)
    const k=Math.min(1,(performance.now()-t0)/dur),e=1-Math.pow(1-k,3)
    cursor.x=sx+(x-sx)*e;cursor.y=sy+(y-sy)*e
    if(k>=1)return
    await delay(16,signal)
  }
}
async function settleScroll(el:HTMLElement,signal:AbortSignal){
  if(reducedMotion){await delay(40,signal);return}
  let last=el.getBoundingClientRect().top,stable=0
  for(let i=0;i<14;i++){
    await delay(70,signal)
    const t=el.getBoundingClientRect().top
    if(Math.abs(t-last)<0.6){if(++stable>=2)return}else stable=0
    last=t
  }
}
async function clickAt(el:HTMLElement,signal:AbortSignal){
  if(!el.isConnected)throw Error('操作目标已失效')
  const off=el.getBoundingClientRect()
  if(off.top<0||off.bottom>innerHeight||off.left<0||off.right>innerWidth){
    el.scrollIntoView({block:'center',behavior:reducedMotion?'instant':'smooth'})
    await settleScroll(el,signal)
  }
  const r=el.getBoundingClientRect()
  const jx=(Math.random()-0.5)*Math.min(6,r.width*0.18),jy=(Math.random()-0.5)*Math.min(4,r.height*0.18)
  await glideTo(r.left+r.width/2+jx,r.top+r.height/2+jy,signal)
  cursor.press=true;await delay(reducedMotion?25:120,signal)
  el.click()
  await delay(reducedMotion?15:60,signal)
  cursor.press=false
  await delay(reducedMotion?10:170,signal)
}
async function typeInto(input:HTMLInputElement,text:string,signal:AbortSignal){
  input.focus()
  if(input.value){input.value='';input.dispatchEvent(new Event('input',{bubbles:true}))}
  const pace=Math.min(110,Math.max(30,1400/Math.max(1,text.length)))
  for(const ch of text){
    checked(signal)
    input.value+=ch
    input.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:ch}))
    await delay(reducedMotion?6:pace*(0.55+Math.random()*0.9),signal)
  }
}
async function humanSearch(query:string,signal:AbortSignal):Promise<boolean>{
  const inline=document.querySelector<HTMLInputElement>('.inline-search input')
  if(visible(inline)){
    await clickAt(inline,signal)
    await typeInto(inline,query,signal)
    const submit=inline.form?.querySelector<HTMLElement>('button[type="submit"]')
    if(!submit)return false
    await clickAt(submit,signal)
    return true
  }
  const icon=document.querySelector<HTMLElement>('.icon-button[aria-label="搜索文章"]')
  if(!visible(icon))return false
  await clickAt(icon,signal)
  const input=await waitFor(()=>document.querySelector<HTMLInputElement>('#site-search'),signal,4000)
  await clickAt(input,signal)
  await typeInto(input,query,signal)
  const submit=input.form?.querySelector<HTMLElement>('button[type="submit"]')
  if(!submit)return false
  await clickAt(submit,signal)
  return true
}
async function humanOpenPage(path:string,signal:AbortSignal):Promise<boolean>{
  let link=document.querySelector<HTMLElement>(`.desktop-nav a[href="${path}"]`)
  if(!visible(link)){
    const toggle=document.querySelector<HTMLElement>('.icon-button.menu-toggle')
    if(!visible(toggle))return false
    await clickAt(toggle,signal)
    link=await waitFor(()=>document.querySelector<HTMLElement>(`.mobile-nav a[href="${path}"]`),signal,4000)
  }
  if(!visible(link))return false
  await clickAt(link,signal)
  return true
}
async function humanArticle(slug:string,signal:AbortSignal):Promise<boolean>{
  const link=Array.from(document.querySelectorAll<HTMLElement>(`a[href="/articles/${slug}"]`)).find(visible)
  if(!link)return false
  await clickAt(link,signal)
  return true
}
async function navigate(action:Action,target:RouteLocationRaw,signal:AbortSignal,human?:()=>Promise<boolean>) {
  checked(signal)
  if(checkpoints.verify(action,router.currentRoute.value.fullPath))return
  const ticket={target:router.resolve(target).fullPath,signal,action};navigation=ticket
  try {
    if(!(human&&await human())){
      const failure=await router.push(target)
      checked(signal)
      if(failure && router.currentRoute.value.fullPath!==ticket.target)throw Error('页面跳转未完成')
      if(router.currentRoute.value.fullPath!==ticket.target)throw Error('当前页面已改变')
    }else{
      await waitFor(()=>{checked(signal);return router.currentRoute.value.fullPath===ticket.target?true:null},signal,6000)
    }
    await nextTick();checked(signal)
  } finally { if(navigation===ticket)navigation=undefined }
}
async function execute(action:Action,signal:AbortSignal) {
  checked(signal);clearHighlight()
  if(action.type==='search') {
    const result=await request<ArticlePage>('/articles?'+new URLSearchParams({q:action.query,size:'9',page:'1'}),{signal})
    checked(signal)
    if(!result||!Array.isArray(result.items)||typeof result.total!=='number')throw Error('无法验证搜索结果')
    await navigate(action,{path:'/articles',query:{q:action.query}},signal,()=>route.path==='/articles'&&(route.query.category||route.query.tag)?Promise.resolve(false):humanSearch(action.query,signal))
    await waitFor(()=>{
      checked(signal)
      if(route.path!=='/articles'||route.query.q!==action.query)throw Error('当前页面已改变')
      const el=document.querySelector<HTMLElement>('[data-assistant-search]')
      return el?.dataset.assistantSearch===action.query?el:null
    },signal)
    rememberVisibleCandidates()
  } else if(action.type==='open_article') {
    const article=await request<Article>('/articles/'+encodeURIComponent(action.slug),{signal})
    checked(signal)
    if(article.slug!==action.slug||!article.published)throw Error('这篇文章未公开或不存在')
    await navigate(action,'/articles/'+encodeURIComponent(action.slug),signal,()=>humanArticle(action.slug,signal))
    await waitFor(()=>{
      checked(signal)
      if(route.params.slug!==action.slug)throw Error('当前文章已改变')
      const body=document.querySelector<HTMLElement>('.prose[data-assistant-article]')
      return body?.dataset.assistantArticle===action.slug?body:null
    },signal)
  } else if(action.type==='open_page') {
    await navigate(action,action.path,signal,()=>humanOpenPage(action.path,signal))
  } else if(action.type==='locate_heading') {
    const slug=headingContext.verify(action,currentArticle()||'')
    if(!validSlug(slug)||route.path!=='/articles/'+slug)throw Error('请先打开一篇文章，再定位章节')
    const article=await request<Article>('/articles/'+encodeURIComponent(slug),{signal});checked(signal)
    if(article.slug!==slug||!article.published)throw Error('无法验证当前文章')
    const heading=await waitFor(()=>{
      checked(signal)
      if(route.params.slug!==slug||route.path!=='/articles/'+slug)throw Error('当前文章已改变')
      const body=document.querySelector<HTMLElement>('.prose[data-assistant-article]')
      if(body?.dataset.assistantArticle!==slug)return null
      const headings=Array.from(body.querySelectorAll<HTMLElement>('h2[id],h3[id]'))
      if(!headings.length)return null
      const target=chooseHeading(headings,action.text)
      if(!target)throw Error('没有找到唯一匹配的章节，请提供更完整的标题')
      return target
    },signal)
    checked(signal)
    if(!heading.isConnected||heading.closest<HTMLElement>('.prose')?.dataset.assistantArticle!==slug)throw Error('章节已失效')
    // Direct scroll and highlight; no synthetic clicks or arbitrary selectors.
    heading.scrollIntoView({block:'center',behavior:reducedMotion?'instant':'smooth'})
    await settleScroll(heading,signal)
    checked(signal)
    if(!heading.isConnected||heading.closest<HTMLElement>('.prose')?.dataset.assistantArticle!==slug)throw Error('章节已失效')
    const hr=heading.getBoundingClientRect()
    await glideTo(hr.left+Math.min(26,hr.width*0.3),hr.top+hr.height/2,signal)
    cursor.press=true;await delay(reducedMotion?20:120,signal);cursor.press=false
    checked(signal);highlighted=heading;heading.classList.add('assistant-target')
    highlightTimer=setTimeout(clearHighlight,4500)
  } else if(action.type==='scroll_to') {
    pageRoutes.verify(action,route.fullPath)
    const target=await waitFor(()=>{
      checked(signal)
      pageRoutes.verify(action,route.fullPath)
      const landmarks=Array.from(document.querySelectorAll<HTMLElement>('h1,h2,h3,[data-assistant-section]'))
      if(!landmarks.length)return null
      return chooseLandmark(landmarks,action.text)
    },signal)
    checked(signal)
    pageRoutes.verify(action,route.fullPath)
    if(!target.isConnected)throw Error('目标区块已失效')
    target.scrollIntoView({block:'center',behavior:reducedMotion?'instant':'smooth'})
    await settleScroll(target,signal)
    checked(signal)
    pageRoutes.verify(action,route.fullPath)
    if(!target.isConnected)throw Error('目标区块已失效')
    const tr=target.getBoundingClientRect()
    await glideTo(tr.left+Math.min(26,tr.width*0.3),tr.top+tr.height/2,signal)
    cursor.press=true;await delay(reducedMotion?20:120,signal);cursor.press=false
    checked(signal);highlighted=target;target.classList.add('assistant-target')
    highlightTimer=setTimeout(clearHighlight,4500)
  } else if(action.type==='browse_articles') {
    const filters={query:action.query||'',category:action.category||'',tag:action.tag||'',page:action.page||'1'}
    const {query}=browseTarget(action)
    const result=await request<ArticlePage>('/articles?'+new URLSearchParams({...query,size:'9'}),{signal})
    checked(signal)
    if(!result||!Array.isArray(result.items)||!Number.isFinite(result.total)||result.total<0||result.page!==Number(filters.page)||Number(filters.page)>Math.max(1,Math.ceil(result.total/9)))throw Error('请求页码超出实际文章范围')
    await navigate(action,{path:'/articles',query},signal)
    await waitFor(()=>{
      checked(signal)
      if(route.path!=='/articles'||String(route.query.page||'1')!==filters.page||String(route.query.q||'')!==filters.query||String(route.query.category||'')!==filters.category||String(route.query.tag||'')!==filters.tag)throw Error('当前筛选页面已改变')
      const el=document.querySelector<HTMLElement>('[data-assistant-list]')
      if(!el)return null
      try {const loaded=JSON.parse(el.dataset.assistantList||'');return Object.entries(filters).every(([key,value])=>loaded[key]===value)?el:null}catch{return null}
    },signal)
    rememberVisibleCandidates()
  } else if(action.type==='show_comments'||action.type==='prepare_comment') {
    await openVerifiedArticle(action,action.slug,signal)
    const key='comments:'+action.slug
    await waitFor(()=>{checked(signal);if(currentArticle()!==action.slug)throw Error('当前文章已改变');return hasCapability(key)?true:null},signal)
    checked(signal)
    const payload:Record<string,string>={operation:action.type==='show_comments'?'show':'prepare',slug:action.slug}
    if(action.type==='prepare_comment'){payload.content=action.content;if(action.nickname)payload.nickname=action.nickname;if(action.parentId)payload.parentId=action.parentId}
    await invokeCapability(key,payload,signal)
  } else if(action.type==='copy_article_link') {
    await verifyArticle(action.slug,signal)
    const href=new URL('/articles/'+action.slug,location.origin).href
      await confirmationGate.request({label:'点击复制文章链接',perform:()=>copyText(href)},signal)
  } else if(action.type==='open_project') {
    const project=PROJECTS[action.project]
    if(!project)throw Error('项目不存在')
    const target=project[action.destination]
    if(!target)throw Error('这个项目没有公开的'+(action.destination==='source'?'源码':'下载入口'))
    if(action.destination==='details') {
      if(target.startsWith('/articles/'))await verifyArticle(target.slice('/articles/'.length),signal)
      await navigate(action,target,signal)
      await waitFor(()=>{checked(signal);if(route.fullPath!==router.resolve(target).fullPath)throw Error('当前项目页面已改变');return document.querySelector('main h1')},signal)
    } else await confirmationGate.request({label:action.destination==='download'?'点击下载 '+project.title:'点击查看 '+project.title+' 源码',href:target},signal)
  } else if(action.type==='open_game') {
    const game=GAMES[action.game]
    await confirmationGate.request({label:'点击进入 '+game.title+'（将在新页面打开）',href:game.href},signal)
  } else if(action.type==='atlas_article') {
    await verifyArticle(action.slug,signal)
    await navigate(action,'/atlas',signal,()=>humanOpenPage('/atlas',signal))
    await waitFor(()=>{checked(signal);if(route.path!=='/atlas')throw Error('当前岛图页面已改变');return hasCapability('atlas')?true:null},signal)
    await invokeCapability('atlas',{slug:action.slug},signal)
    await waitFor(()=>{checked(signal);if(route.path!=='/atlas')throw Error('当前岛图页面已改变');const atlas=document.querySelector<HTMLElement>('.atlas[data-assistant-atlas-selection]');return atlas?.dataset.assistantAtlasSelection===action.slug?atlas:null},signal)
  } else if(action.type==='set_theme') {
    checked(signal)
    if(theme.dark!==(action.theme==='dark')){
      const button=document.querySelector<HTMLElement>('.icon-button.theme-button')
      if(visible(button))await clickAt(button,signal)
      else theme.toggle()
    }
    if(document.documentElement.dataset.theme!==action.theme)throw Error('主题切换未成功')
  }
}
async function verifyArticle(slug:string,signal:AbortSignal) {
  const article=await request<Article>('/articles/'+encodeURIComponent(slug),{signal});checked(signal)
  if(article.slug!==slug||!article.published)throw Error('这篇文章未公开或不存在')
  return article
}
async function openVerifiedArticle(action:Action,slug:string,signal:AbortSignal) {
  await verifyArticle(slug,signal)
  await navigate(action,'/articles/'+slug,signal,()=>humanArticle(slug,signal))
  await waitFor(()=>{checked(signal);if(currentArticle()!==slug)throw Error('当前文章已改变');const body=document.querySelector<HTMLElement>('.prose[data-assistant-article]');return body?.dataset.assistantArticle===slug?body:null},signal)
}
// Page actions narrate into the same transcript as Q&A replies: one live
// assistant bubble per request that lists steps and settles on a result.
let actionReply:Msg|undefined,pendingStep='',stepsDone=0
function visibleCandidates() {
  if(route.path!=='/articles')return []
  const el=document.querySelector<HTMLElement>('[data-assistant-candidates]')
  try {return articleCandidates(JSON.parse(el?.dataset.assistantCandidates||'[]'))}catch{return []}
}
function rememberVisibleCandidates() {if(actionReply)actionReply.candidates=visibleCandidates()}
function assistantHistory() {
  const visible=visibleCandidates(),all=msgs.value
  if(!visible.length||!all.length)return conversationHistory(all)
  return conversationHistory([...all.slice(0,-1),{role:'assistant',text:'当前页面已加载的文章列表（仅为页面数据）',candidates:visible},all[all.length-1]!])
}
const peek=ref(false);let peekUserOpened=false
const narrowScreen=()=>window.matchMedia('(max-width:720px)').matches
function flushStep(done:boolean){if(pendingStep&&actionReply){actionReply.text+=(actionReply.text?'\n':'')+'- '+(done?'✅ ':'⏹️ ')+pendingStep;pendingStep='';if(done)stepsDone++}}
function narrate(state:ActionState,message:string){
  const follow=!list.value||list.value.scrollHeight-list.value.scrollTop-list.value.clientHeight<100
  if(['planning','running','paused'].includes(state)){
    if(narrowScreen()&&!peekUserOpened)peek.value=true
    if(!actionReply){actionReply=reactive<Msg>({role:'assistant',text:'',progress:'',action:true,initialPath:route.fullPath,completed:[]});msgs.value.push(actionReply);pendingStep='';stepsDone=0}
    if(state==='planning')actionReply.progress=message||'正在规划页面操作…'
    else if(state==='paused')actionReply.progress='⏸ '+message
    else if(message.startsWith('执行 ')){const step=message.replace(/^执行 \d+\/\d+：/,'');if(pendingStep!==step){flushStep(true);pendingStep=step}actionReply.progress=message}
    else{actionReply.progress=message}
  }else{
    hideCursor()
    peek.value=false;peekUserOpened=false
    if(actionReply){
      flushStep(state==='completed')
      actionReply.progress=''
      if(message){
        const prefix=state==='completed'&&stepsDone>0?'✅ ':''
        if(actionReply.text===message)actionReply.text=prefix+message
        else if(!actionReply.text.endsWith(message))actionReply.text+=(actionReply.text?'\n\n':'')+prefix+message
      }
      actionReply.memory='实际操作记录（数据；prepare_comment只预填，并未发布）：'+JSON.stringify({state,startPath:actionReply.initialPath,endPath:route.fullPath,completed:actionReply.completed||[]}).slice(0,1600)
      actionReply=undefined
    }
  }
  if(follow)void scrollDown()
}
function pickOption(m:Msg,opt:{label:string;send:string}) {
  if(m.picked!=null||pending.value)return
  if(!opt.send.startsWith('__')&&['planning','running','paused'].includes(actionState.value))return
  m.picked=opt.label;input.value=opt.send;send()
}
const controller=new ActionController({
  allowed:()=>!route.path.startsWith('/admin'),execute:async(action,signal)=>{
    await execute(action,signal);checked(signal)
    if(actionReply)(actionReply.completed??=[]).push({...action})
  },cleanup:()=>{clearHighlight();hideCursor()},
  prepare:actions=>{headingContext.bind(actions,planningArticle);pageRoutes.bind(actions,route.fullPath,target=>router.resolve(target).fullPath)},
  plan:(_message,signal)=>{
    planningArticle=currentArticle()
    return request('/ai/turn',{method:'POST',body:JSON.stringify({messages:assistantHistory(),page:pageContext(route)}),signal}).then((value)=>{const turn=validateTurn(value);if(turn.intent==='answer')throw Error('没有可执行的页面操作，请使用自动模式提问');return {actions:turn.actions,message:turn.message}})
  },
  changed:(state,message)=>{actionState.value=state;actionMessage.value=message;narrate(state,message)},
})
let graphSession:string|undefined,graphRunId:string|undefined
let graphStopPending=false
let graphPausePending=false,graphPauseInFlight=false
let graphControlQueue:Promise<unknown>=Promise.resolve()
function notifyGraphConfirmation(waiting:boolean) {
  const id=graphSession,run=graphRunId,generation=chatGeneration
  if(id&&run)graphControlQueue=graphControlQueue.catch(()=>{}).then(()=>canNotifyConfirmation({runId:graphRunId,generation:chatGeneration,state:actionState.value,pausePending:graphPausePending,stopPending:graphStopPending},{runId:run,generation})?control(id,run,waiting?'wait':'resume',observeNow()):undefined)
}
function observeNow():GraphObservation {
  const headings=[...document.querySelectorAll<HTMLElement>('[id^="section-"]')].map(h=>(h.textContent||'').trim()).filter(t=>t&&t.length<=120).slice(0,12)
  return {page:pageContext(route),candidates:visibleCandidates(),headings,theme:theme.dark?'dark':'light'}
}
async function ensureGraphSession(signal:AbortSignal):Promise<string> {
  const previous=graphSession||storedSession()
  const id=await recoverSession(previous,id=>getSession(id,signal),async()=>(await createSession(signal)).id)
  ensureActive(signal)
  if(previous&&previous!==id){graphRunId=undefined;clearReceipt();narrate('planning','旧会话已过期，已创建新会话；不会重放之前的操作。')}
  graphSession=id;storeSession(id);return id
}
function clipOptions(value:unknown){return (Array.isArray(value)?value:[]).filter((o):o is {label:string;send:string}=>!!o&&typeof o==='object'&&typeof (o as {label?:unknown}).label==='string'&&typeof (o as {send?:unknown}).send==='string').slice(0,4)}
async function graphAnswer(state:GraphSession,generation:number,signal:AbortSignal) {
  const reply=reactive<Msg>({role:'assistant',text:'',progress:'正在生成回答…'});msgs.value.push(reply)
  let doneEvent=false,streamError=false
  try {
    await streamAnswer(state.id,state.runId!,signal,({event,data})=>{
      if(generation!==chatGeneration||signal.aborted)return
      if(event==='meta'){try{const m=JSON.parse(data);if(Array.isArray(m)){reply.sources=sources(m);reply.sourceReceived=true;reply.candidates=articleCandidates(reply.sources.filter(s=>sourcePath(s)==='/articles/'+s.slug))}}catch{}}
      else if(event==='progress'){try{const st=JSON.parse(data);if(['retrieving','generating'].includes(st.stage)&&typeof st.message==='string')reply.progress=st.message.slice(0,300)}catch{}}
      else if(event==='error'){streamError=true;reply.text=data||'AI 服务暂时不可用';reply.progress=''}
      else if(event==='done'){doneEvent=true;reply.progress=''}
      else if(!event&&data&&!streamError&&!doneEvent){reply.text+=data;void scrollDown()}
    })
  } catch(e){if(!signal.aborted){streamError=true;reply.text=String((e as Error).message||'连接失败')}}
  if(generation===chatGeneration&&!signal.aborted){
    reply.progress=''
    if(!doneEvent&&!streamError)reply.text+=(reply.text?'\n\n':'')+'连接提前结束，请重试。'
    else if(!reply.text)reply.text='这次没想好怎么回答，换个问法试试。'
  }
}
async function driveGraph(initial:GraphSession,generation:number,signal:AbortSignal) {
  let state=initial
  const started=Date.now()
  while(!signal.aborted&&generation===chatGeneration){
    const goals=taskGoals(state.taskGoals)
    if(goals.length){if(!actionReply)narrate('planning','正在核对任务进度…');if(actionReply)actionReply.goals=goals}
    if(state.status==='PLANNING') {if(Date.now()-started>90000)throw Error('任务仍在处理中，请稍后点击继续');await waitFor(()=>signal.aborted?true:null,signal,800).catch(()=>{});ensureActive(signal);state=await getSession(state.id,signal);continue}
    if(state.status==='ACTION_RUNNING'||state.status==='WAITING_CONFIRMATION') {
      state=await control(state.id,state.runId!,'pause',observeNow(),signal)
      actionState.value='paused';narrate('paused','上次命令是否完成尚未确认，继续前会检查页面；外部操作不会自动重放。');return state
    }
    if(state.status==='ACTION_PENDING'&&state.command&&state.runId){
      const cmd=state.command,action=validatePlan({actions:[cmd.action],message:''}).actions[0]!,label=describeAction(action)
      narrate('running','执行 '+label);actionState.value='running'
      headingContext.bind([action],currentArticle());pageRoutes.bind([action],route.fullPath,target=>router.resolve(target).fullPath)
      let ok=true,error:string|null=null
      const claimed=await claim(state.id,state.runId,cmd.id,signal)
      if(actionReply)actionReply.goals=taskGoals(claimed.taskGoals)
      try{
        await execute(action,signal);checked(signal)
        if(actionReply)(actionReply.completed??=[]).push({...action})
      }catch(e){if(signal.aborted)throw e;ok=false;error=String((e as Error).message||e).slice(0,180)}
      await graphControlQueue.catch(()=>{})
      const observation=observeNow()
      saveReceipt(state.id,{runId:state.runId,commandId:cmd.id,success:ok,error,observation})
      state=await receipt(state.id,state.runId,cmd.id,ok,error,observation,signal)
      clearReceipt()
      continue
    }
    if(state.status==='PAUSED'){actionState.value='paused';narrate('paused',state.message||'任务已暂停');return state}
    if(state.status==='ANSWER_PENDING'&&state.runId){actionState.value='idle';await graphAnswer(state,generation,signal);state=await getSession(state.id,signal);if(state.status==='PAUSED'){actionState.value='paused';narrate('paused',state.message)}else narrate('completed','');return state}
    if(state.status==='CLARIFY'){actionState.value='idle';narrate('completed','');msgs.value.push(reactive<Msg>({role:'assistant',text:state.message,options:clipOptions(state.options)}));return state}
    actionState.value='idle'
    narrate(state.status==='COMPLETED'||state.status==='IDLE'?'completed':state.status==='STOPPED'?'stopped':'error',state.message||'')
    return state
  }
  return state
}
async function graphTurn(requestText:string) {
  graphStopPending=false;graphPausePending=false
  pending.value=true;const generation=++chatGeneration,abort=new AbortController();chatAbort=abort
  let runId='',finished:GraphSession|undefined
  try {
    narrate('planning','正在连接会话…');actionState.value='planning'
    const id=await ensureGraphSession(abort.signal)
    runId=newRunId();graphRunId=runId
    narrate('planning','正在理解你的请求…');actionState.value='planning'
    const state=await startRun(id,runId,requestText,mode.value,observeNow(),abort.signal)
    if(generation===chatGeneration)finished=await driveGraph(state,generation,abort.signal)
  } catch(e) {
    if(generation===chatGeneration&&!abort.signal.aborted){actionState.value=graphRunId?'paused':'idle';narrate(graphRunId?'paused':'error',String((e as Error).message||'连接失败'))}
  } finally {
    graphRunId=keepRun(graphRunId,runId,finished?.status)
    if(generation===chatGeneration){pending.value=false;chatAbort=undefined;if(['planning','running'].includes(actionState.value))actionState.value='idle'}
  }
}
async function resumeGraph() {
  if(graphStopPending){await stopRun();return}
  if(graphPausePending){await pauseRun();return}
  if(!graphSession||!graphRunId||pending.value)return
  pending.value=true;const generation=++chatGeneration,abort=new AbortController();chatAbort=abort
  try {
    const recoveringRun=graphRunId
    let state=await getSession(graphSession,abort.signal)
    const stored=savedReceipt(graphSession,graphRunId)
    if(stored){state=await receipt(graphSession,graphRunId,stored.commandId,stored.success,stored.error,stored.observation,abort.signal);clearReceipt()}
    if(['ACTION_RUNNING','WAITING_CONFIRMATION','ANSWERING','PLANNING'].includes(state.status))state=await control(graphSession,graphRunId,'pause',observeNow(),abort.signal)
    if(state.status==='PAUSED')state=await control(graphSession,graphRunId,'resume',observeNow(),abort.signal)
    actionState.value='running'
    const finished=await driveGraph(state,generation,abort.signal)
    graphRunId=keepRun(graphRunId,recoveringRun,finished.status)
  } catch(e) {
    if(generation===chatGeneration&&!abort.signal.aborted){
      if(e instanceof ApiError&&e.status===404){expireGraphSession();narrate('error','会话已过期，无法恢复上次任务。请重新发起请求；先前操作不会自动重放。')}
      else{actionState.value='paused';narrate('paused','恢复失败：'+String((e as Error).message||'连接失败')+'。原任务已保留，可以重试。')}
    }
  } finally {
    if(generation===chatGeneration){pending.value=false;chatAbort=undefined;if(['planning','running'].includes(actionState.value))actionState.value='idle'}
  }
}
function expireGraphSession(){graphSession=undefined;graphRunId=undefined;graphPausePending=false;graphStopPending=false;storeSession(undefined);clearReceipt();actionState.value='idle'}
async function pauseRun():Promise<boolean> {
  controller.pause()
  const id=graphSession,run=graphRunId
  if(!id||!run)return true
  if(graphPauseInFlight||graphStopPending)return false
  graphPauseInFlight=true;graphPausePending=true
  const generation=++chatGeneration;chatAbort?.abort();chatAbort=undefined;pending.value=false;actionState.value='paused';narrate('paused','正在确认暂停，页面操作已停止…')
  try{
    await graphControlQueue.catch(()=>{})
    const state=await control(id,run,'pause',observeNow())
    if(graphRunId!==run||generation!==chatGeneration||graphStopPending)return false
    if(confirmedPause(state,run)){graphPausePending=false;narrate('paused','服务端已确认暂停。');return true}
    if(confirmedStop(state,run)){graphPausePending=false;graphRunId=undefined;clearReceipt();actionState.value='idle';narrate(state.status==='COMPLETED'?'completed':state.status==='FAILED'?'error':'stopped',state.message||'任务已结束');return true}
    throw Error('服务器尚未确认暂停')
  }catch(e){if(graphRunId===run&&generation===chatGeneration&&!graphStopPending){
    if(e instanceof ApiError&&e.status===404){expireGraphSession();narrate('error','会话已过期，无法确认原任务状态；页面操作已停止，请重新发起请求。')}
    else narrate('paused','暂停状态未确认，页面操作已停止。点击“重试暂停”核对服务端状态。')
  }return false}finally{graphPauseInFlight=false}
}
function resumeRun() { if(graphPausePending)void pauseRun();else if(graphSession&&graphRunId)void resumeGraph();else controller.resume() }
async function stopRun():Promise<boolean> {
  const id=graphSession,run=graphRunId;controller.stop()
  if(!id||!run)return true
  graphStopPending=true;graphPausePending=false;++chatGeneration;chatAbort?.abort();chatAbort=undefined;pending.value=false
  actionState.value='paused';narrate('paused','正在确认停止任务…')
  try {
    const state=await control(id,run,'stop')
    if(graphRunId!==run)return true
    if(!confirmedStop(state,run))throw Error('服务器尚未确认停止')
    graphRunId=undefined;graphStopPending=false;clearReceipt();narrate('stopped','任务已停止');actionState.value='idle';return true
  }catch(e){if(graphRunId===run){actionState.value='paused';narrate('paused','停止状态未确认，请再次点击停止。')}return false}
}
const removeGuard=router.beforeEach(to=>{
  if(navigation&&to.fullPath===navigation.target&&navigation.signal.aborted)return false
  if(to.path.startsWith('/admin')){stopRun();cancelChat()}
  else if(['running','planning'].includes(controller.state)&&(!navigation||to.fullPath!==navigation.target))controller.pause()
  else if(['running','planning'].includes(actionState.value)&&(!navigation||to.fullPath!==navigation.target))pauseRun()
  if(pending.value&&planningTurn)stopReply()
  return true
})
const removeAfter=router.afterEach((to,_from,failure)=>{
  if(!failure&&navigation?.target===to.fullPath)checkpoints.commit(navigation.action,to.fullPath)
})
const removeResolve=router.beforeResolve(to=>{
  if(navigation&&to.fullPath===navigation.target&&navigation.signal.aborted)return false
  return true
})
function takeover(e:Event) {
  if(!e.isTrusted)return
  if(e.composedPath().some(target=>target instanceof Element&&target.classList.contains('ai-chat')))return
  if(['running','planning'].includes(actionState.value))pauseRun()
  if(pending.value&&planningTurn)stopReply()
}
const takeoverEvents=['pointerdown','keydown','wheel','touchstart'] as const
function cancelChat() { ++chatGeneration;chatAbort?.abort();pending.value=false;planningTurn=false }
async function scrollDown(){await nextTick();list.value?.scrollTo({top:list.value.scrollHeight})}
function sources(value:unknown):Source[] {
  if(!Array.isArray(value))return []
  return value.slice(0,10).filter((r):r is Source=>!!r&&typeof r==='object'&&validSlug(r.slug)&&sourcePath(r)!==null&&typeof r.title==='string'&&r.title.length<=300&&typeof r.excerpt==='string'&&r.excerpt.length<=4000)
}
async function send() {
  const text=input.value.trim()
  if(!text)return
  if(text==='__resume__'){input.value='';if(graphSession&&graphRunId&&!pending.value)await resumeGraph();return}
  if(text==='__abort__'){input.value='';if(await stopRun())msgs.value.push({role:'assistant',text:'已放弃上次任务。',context:true});return}
  if(pending.value||['planning','running','paused'].includes(actionState.value))return
  const requestText=resolveConversationChoice(text,msgs.value,visibleCandidates())
  input.value='';msgs.value.push({role:'user',text,requestText})
  await graphTurn(requestText)
}
function stopReply() {
  if(!pending.value)return
  const reply=msgs.value[msgs.value.length-1]
  const id=graphSession,run=graphRunId
  cancelChat()
  if(id&&run)void stopRun()
  if(reply?.role==='assistant'){reply.progress='';reply.text+=(reply.text?'\n\n':'')+'回答已停止，内容未完成。'}
}
function reset() { const id=graphSession;cancelChat();void stopRun();graphSession=undefined;graphRunId=undefined;graphStopPending=false;storeSession(undefined);clearReceipt();if(id)void deleteSession(id).catch(()=>{});msgs.value=[{...greeting}];chat.clearArticle() }
function expandPeek() { peekUserOpened=true;peek.value=false;void scrollDown() }
function close() { stopReply();if(['planning','running','paused'].includes(actionState.value))stopRun();peek.value=false;peekUserOpened=false;chat.open=false }
function changeMode(value:'auto'|'chat'|'actions') { if(pending.value)stopReply();if(['planning','running','paused'].includes(actionState.value))stopRun();mode.value=value }
function grow(e:Event){const el=e.target as HTMLTextAreaElement;el.style.height='auto';el.style.height=Math.min(el.scrollHeight,110)+'px'}
const html=(m:Msg)=>renderMarkdown(m.text)
watch(()=>msgs.value.length,scrollDown)
watch(()=>chat.open,async open=>{if(open){await scrollDown();if(chat.prompt){const text=chat.prompt;chat.prompt='';input.value=text;await nextTick();await send()}}else {stopReply();if(['planning','running','paused'].includes(actionState.value))stopRun()}})
watch(()=>route.fullPath,()=>{clearHighlight();if(pending.value&&!navigation)stopReply();if(!navigation&&['running','planning'].includes(actionState.value))pauseRun()})
watch(()=>chat.article,slug=>{if(slug)msgs.value.push({role:'assistant',text:`已打开《${chat.articleTitle}》。助手会使用当前页面作为上下文。`,context:true})})
onMounted(()=>{
  for(const name of takeoverEvents)window.addEventListener(name,takeover,{capture:true,passive:true})
  const stored=storedSession(),restoreGeneration=chatGeneration
  if(stored)void getSession(stored).then(s=>{
    if(!canApplyRestore(stored,storedSession(),restoreGeneration,chatGeneration))return
    graphSession=s.id
    if(s.messages?.length)msgs.value=[{...greeting},...s.messages.filter(m=>['user','assistant'].includes(m.role)&&typeof m.content==='string').map(m=>({role:m.role,text:m.content.replace(/\n(?:候选|实际操作)：[\s\S]*$/,'')}))]
    if(s.sources?.length){const last=msgs.value.at(-1);if(last?.role==='assistant'){last.sources=sources(s.sources);last.sourceReceived=true;last.candidates=articleCandidates(last.sources.filter(r=>sourcePath(r)==='/articles/'+r.slug))}}
    if(s.status==='CLARIFY'){const last=msgs.value.at(-1);if(last?.role==='assistant')last.options=clipOptions(s.options)}
    const lastProgress=msgs.value.at(-1);if(lastProgress?.role==='assistant')lastProgress.goals=taskGoals(s.taskGoals)
    if(!isTerminal(s.status)&&s.runId){graphSession=s.id;graphRunId=s.runId;actionState.value='paused';msgs.value.push({role:'assistant',text:'上次有个任务还没结束。请选择继续或放弃；恢复前会核对状态，不会自动执行旧操作。',options:[{label:'继续任务',send:'__resume__'},{label:'放弃任务',send:'__abort__'}]})}
  }).catch(e=>{
    if(!canApplyRestore(stored,storedSession(),restoreGeneration,chatGeneration))return
    if(e instanceof ApiError&&e.status===404){graphSession=undefined;storeSession(undefined);clearReceipt()}
    else msgs.value.push({role:'assistant',text:'暂时无法加载上次会话。记录已保留，连接恢复后可重新打开页面；不会自动执行旧操作。',context:true})
  })
})
onUnmounted(()=>{cancelChat();stopRun();removeGuard();removeResolve();removeAfter();hideCursor();for(const name of takeoverEvents)window.removeEventListener(name,takeover,true)})
</script>
<template>
  <div v-if="!route.path.startsWith('/admin')" class="ai-chat">
    <Teleport to="body"><div v-if="actionState==='planning'||actionState==='running'" class="assistant-running-border" aria-hidden="true"></div><div v-if="(actionState==='planning'||actionState==='running')&&!chat.open" class="assistant-toast" role="status"><span class="dot"></span>{{ actionMessage||'助手正在操作页面…' }}</div><div v-if="cursor.on" class="assistant-cursor" :class="{press:cursor.press}" :style="{left:cursor.x+'px',top:cursor.y+'px'}" aria-hidden="true"></div></Teleport>
    <section v-if="chat.open" class="ai-panel panel" :class="{peek}" role="dialog" aria-label="孤岛助手">
      <div v-if="peek" class="ai-peek" role="status" @click="expandPeek">
        <span class="peek-dot"></span>
        <span class="peek-text">{{ actionMessage||'助手正在操作页面…' }}</span>
        <button v-if="actionState==='paused'" class="ai-tool" @click.stop="resumeRun()">{{ graphPausePending?'重试暂停':'继续' }}</button>
        <button v-else class="ai-tool" @click.stop="pauseRun()">暂停</button>
        <button class="ai-tool" @click.stop="stopRun()">停止</button>
        <button class="icon-button peek-expand" aria-label="展开对话" @click.stop="expandPeek"><ChevronUp :size="18"/></button>
      </div>
      <template v-if="!peek">
      <header class="section-line"><div><h3>孤岛助手</h3><p class="muted">站内问答与页面操作</p></div><div class="ai-tools"><button class="icon-button" aria-label="清空对话" @click="reset"><Trash2 :size="17"/></button><button class="icon-button" aria-label="关闭对话" @click="close"><X :size="19"/></button></div></header>
      <div class="ai-modes" role="group" aria-label="助手模式"><button :aria-pressed="mode==='auto'" :class="{active:mode==='auto'}" @click="changeMode('auto')">自动</button><button :aria-pressed="mode==='chat'" :class="{active:mode==='chat'}" @click="changeMode('chat')">问答</button><button :aria-pressed="mode==='actions'" :class="{active:mode==='actions'}" @click="changeMode('actions')">页面操作</button></div>
      <p v-if="mode==='actions'" class="ai-mode-hint">可浏览文章、评论、项目与岛图。手动操作页面会暂停。</p>
      <div v-if="currentArticle()&&chat.article===currentArticle()" class="ai-context"><BookOpen :size="13"/><span>上下文：《{{ chat.articleTitle }}》</span><button class="ctx-clear" @click="chat.clearArticle">×</button></div>
      <div ref="list" class="ai-msgs">
        <div v-for="(m,i) in msgs" :key="i" class="ai-msg" :class="m.role">
          <div v-if="m.role==='assistant'&&m.text" class="ai-md" v-html="html(m)"></div><p v-else-if="m.role==='user'">{{ m.text }}</p>
          <div v-if="m.options?.length" class="ai-options"><button v-for="o in m.options" :key="o.label" class="ai-option" :class="{picked:m.picked===o.label}" :disabled="m.picked!=null" @click="pickOption(m,o)">{{ o.label }}</button></div>
          <p v-if="m.progress" class="ai-typing" role="status"><LoaderCircle :size="15" class="spin"/>{{ m.progress }}</p>
          <TaskProgress v-if="m.goals?.length" :goals="m.goals" :active="ownsRunControls(m,actionReply,actionState)"/>
          <div v-if="ownsRunControls(m,actionReply,actionState)" class="ai-msg-controls"><button v-if="actionState==='paused'" class="ai-tool" @click="resumeRun()">{{ graphPausePending?'重试暂停':'继续' }}</button><button v-else class="ai-tool" @click="pauseRun()">暂停</button><button class="ai-tool" @click="stopRun()">停止</button></div>
          <p v-if="m.sourceReceived&&!m.sources?.length" class="ai-no-sources">本次未检索到可提供的正文资料。</p><details v-if="m.sources?.length" class="ai-sources"><summary>检索资料（{{ m.sources.length }}）</summary><p class="ai-source-note">可查看正文摘录，点击标题阅读原文。</p><div v-for="r in m.sources" :key="r.path||r.slug" class="ai-source"><RouterLink :to="sourcePath(r)||'/'">{{ r.title }}</RouterLink><div class="ai-source-excerpt ai-md" v-html="renderMarkdown(r.excerpt||'本次未提供摘录。')"></div></div></details>
        </div>
      </div>
      <div v-if="confirmation" class="ai-visitor-confirm" role="status"><p>需要你点击确认：</p><a v-if="confirmation.href" class="ai-tool" :href="confirmation.href" target="_blank" rel="noopener noreferrer" @click="confirmVisitor">{{ confirmation.label }}</a><button v-else class="ai-tool" @click="confirmVisitor">{{ confirmation.label }}</button><button class="ai-tool" @click="stopRun()">取消</button></div>
      <div v-if="pending" class="ai-reply-stop"><button class="ai-tool" @click="stopReply">停止回答</button></div>
      <form class="ai-input" @submit.prevent="send"><textarea v-model="input" rows="1" maxlength="500" :placeholder="mode==='actions'?'例如：搜索 Vue，然后切换深色主题':'提问或告诉我想做什么，回车发送'" :disabled="pending||['planning','running','paused'].includes(actionState)" @keydown.enter.exact.prevent="send" @input="grow"></textarea><button type="submit" class="icon-button" aria-label="发送" :disabled="pending||!input.trim()||['planning','running','paused'].includes(actionState)"><SendHorizonal :size="18"/></button></form>
      </template>
    </section>
    <button class="ai-fab" :aria-label="chat.open?'关闭 AI 助手':'打开 AI 助手'" @click="chat.open?close():chat.open=true"><X v-if="chat.open" :size="22"/><Bot v-else :size="23"/></button>
  </div>
</template>
