<script setup lang="ts">
import { ref, reactive, nextTick, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { RouteLocationRaw } from 'vue-router'
import { Bot, X, SendHorizonal, LoaderCircle, Trash2, BookOpen } from '@lucide/vue'
import { postStream, request } from '../api'
import type { Article, ArticlePage } from '../api'
import { renderMarkdown } from '../markdown'
import { useChat } from '../stores/chat'
import { useTheme } from '../stores/theme'
import { SseParser } from '../assistant/sse'
import { ActionController, validSlug } from '../assistant/actions'
import type { Action, ActionState } from '../assistant/actions'
import { ensureActive, waitFor, chooseHeading, NavigationCheckpoint, HeadingContext } from '../assistant/site'
interface Source { slug:string; title:string; excerpt:string }
interface Msg { role:'user'|'assistant'; text:string; sources?:Source[]; sourceReceived?:boolean; progress?:string; action?:boolean }
const route=useRoute(),router=useRouter(),chat=useChat(),theme=useTheme()
const pending=ref(false),input=ref(''),mode=ref<'chat'|'actions'>('chat')
const actionState=ref<ActionState>('idle'),actionMessage=ref('')
const greeting:Msg={role:'assistant',text:'你好，我是孤岛的站内助手。问答模式可以聊文章与技术；页面操作模式可以搜索、打开页面或文章、定位章节或切换主题。'}
const msgs=ref<Msg[]>([{...greeting}]),list=ref<HTMLElement>()
let chatGeneration=0,chatAbort:AbortController|undefined
let highlighted:HTMLElement|undefined,highlightTimer:ReturnType<typeof setTimeout>|undefined
const checkpoints=new NavigationCheckpoint(),headingContext=new HeadingContext()
let planningArticle:string|null=null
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
function showCursor(){if(reducedMotion)return;if(!cursor.on){cursor.x=Math.min(innerWidth-30,Math.max(30,innerWidth*0.8));cursor.y=Math.min(innerHeight-30,Math.max(30,innerHeight*0.74))}cursor.on=true}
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
    await navigate(action,{path:'/articles',query:{q:action.query}},signal,()=>humanSearch(action.query,signal))
    await waitFor(()=>{
      checked(signal)
      if(route.path!=='/articles'||route.query.q!==action.query)throw Error('当前页面已改变')
      const el=document.querySelector<HTMLElement>('[data-assistant-search]')
      return el?.dataset.assistantSearch===action.query?el:null
    },signal)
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
    const target=await waitFor(()=>{
      checked(signal)
      const landmarks=Array.from(document.querySelectorAll<HTMLElement>('h1,h2,h3,[data-assistant-section]'))
      if(!landmarks.length)return null
      return chooseHeading(landmarks,action.text)
    },signal)
    checked(signal)
    if(!target.isConnected)throw Error('目标区块已失效')
    target.scrollIntoView({block:'center',behavior:reducedMotion?'instant':'smooth'})
    await settleScroll(target,signal)
    checked(signal)
    if(!target.isConnected)throw Error('目标区块已失效')
    const tr=target.getBoundingClientRect()
    await glideTo(tr.left+Math.min(26,tr.width*0.3),tr.top+tr.height/2,signal)
    cursor.press=true;await delay(reducedMotion?20:120,signal);cursor.press=false
    checked(signal);highlighted=target;target.classList.add('assistant-target')
    highlightTimer=setTimeout(clearHighlight,4500)
  } else {
    checked(signal)
    if(theme.dark!==(action.theme==='dark')){
      const button=document.querySelector<HTMLElement>('.icon-button.theme-button')
      if(visible(button))await clickAt(button,signal)
      else theme.toggle()
    }
    if(document.documentElement.dataset.theme!==action.theme)throw Error('主题切换未成功')
  }
}
// Page actions narrate into the same transcript as Q&A replies: one live
// assistant bubble per request that lists steps and settles on a result.
let actionReply:Msg|undefined,pendingStep='',stepsDone=0
function flushStep(done:boolean){if(pendingStep&&actionReply){actionReply.text+=(actionReply.text?'\n':'')+'- '+(done?'✅ ':'⏹️ ')+pendingStep;pendingStep='';if(done)stepsDone++}}
function narrate(state:ActionState,message:string){
  if(['planning','running','paused'].includes(state)){
    if(!actionReply){actionReply=reactive<Msg>({role:'assistant',text:'',progress:'',action:true});msgs.value.push(actionReply);pendingStep='';stepsDone=0}
    if(state==='planning')actionReply.progress=message||'正在规划页面操作…'
    else if(state==='paused')actionReply.progress='⏸ '+message
    else if(message.startsWith('执行 ')){flushStep(true);pendingStep=message.replace(/^执行 \d+\/\d+：/,'');actionReply.progress=message}
    else{if(message&&!actionReply.text)actionReply.text=message;actionReply.progress=''}
  }else{
    hideCursor()
    if(actionReply){
      flushStep(state==='completed')
      actionReply.progress=''
      if(message){
        const prefix=state==='completed'&&stepsDone>0?'✅ ':''
        if(actionReply.text===message)actionReply.text=prefix+message
        else if(!actionReply.text.endsWith(message))actionReply.text+=(actionReply.text?'\n\n':'')+prefix+message
      }
      actionReply=undefined
    }
  }
}
const controller=new ActionController({
  allowed:()=>!route.path.startsWith('/admin'),execute,cleanup:()=>{clearHighlight();hideCursor()},
  prepare:actions=>headingContext.bind(actions,planningArticle),
  plan:(message,signal)=>{
    planningArticle=currentArticle()
    return request('/ai/actions',{method:'POST',body:JSON.stringify({message,article:planningArticle||undefined}),signal})
  },
  changed:(state,message)=>{actionState.value=state;actionMessage.value=message;narrate(state,message)},
})
const removeGuard=router.beforeEach(to=>{
  if(navigation&&to.fullPath===navigation.target&&navigation.signal.aborted)return false
  if(to.path.startsWith('/admin')){controller.stop();cancelChat()}
  else if(navigation&&to.fullPath!==navigation.target)controller.pause()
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
  controller.pause()
}
const takeoverEvents=['pointerdown','keydown','wheel','touchstart'] as const
function cancelChat() { ++chatGeneration;chatAbort?.abort();pending.value=false }
async function scrollDown(){await nextTick();list.value?.scrollTo({top:list.value.scrollHeight})}
function sources(value:unknown):Source[] {
  if(!Array.isArray(value))return []
  return value.slice(0,10).filter((r):r is Source=>!!r&&typeof r==='object'&&validSlug(r.slug)&&typeof r.title==='string'&&r.title.length<=300&&typeof r.excerpt==='string'&&r.excerpt.length<=4000)
}
async function send() {
  const text=input.value.trim()
  if(!text||pending.value||['planning','running','paused'].includes(actionState.value))return
  input.value='';msgs.value.push({role:'user',text})
  if(mode.value==='actions') { await controller.start(text);return }
  pending.value=true;const generation=++chatGeneration,abort=new AbortController();chatAbort=abort
  const history=msgs.value.slice(-10).map(m=>({role:m.role,content:m.text}))
  // Keep the actual reactive proxy: mutations to a raw object do not update Vue.
  const reply=reactive<Msg>({role:'assistant',text:'',progress:'正在连接站内助手…'});msgs.value.push(reply)
  let reader:ReadableStreamDefaultReader<Uint8Array>|undefined
  try {
    const stream=await postStream('/ai/chat/stream',{messages:history,article:chat.article||undefined},abort.signal)
    if(generation!==chatGeneration)return
    reader=stream.getReader();const decoder=new TextDecoder();let doneEvent=false,streamError=false
    const parser=new SseParser(({event,data})=>{
      if(generation!==chatGeneration||abort.signal.aborted)return
      if(event==='meta') { try { const metadata=JSON.parse(data);if(Array.isArray(metadata)){reply.sources=sources(metadata);reply.sourceReceived=true} }catch{} }
      else if(event==='progress') {
        try { const status=JSON.parse(data);if(['retrieving','generating'].includes(status.stage)&&typeof status.message==='string')reply.progress=status.message.slice(0,300) }catch{}
      } else if(event==='error') { streamError=true;reply.text=data||'AI 服务暂时不可用';reply.progress='' }
      else if(event==='done') { doneEvent=true;reply.progress='' }
      else if(!event&&data&&!streamError&&!doneEvent) { reply.text+=data;scrollDown() }
    })
    while(generation===chatGeneration&&!abort.signal.aborted) {
      const {done,value}=await reader.read();if(done){parser.feed(decoder.decode());break}
      parser.feed(decoder.decode(value,{stream:true}))
      if(doneEvent||streamError){await reader.cancel();break}
    }
    if(generation===chatGeneration) {
      reply.progress=''
      if(!doneEvent&&!streamError)reply.text+=(reply.text?'\n\n':'')+'连接提前结束，请重试。'
      else if(!reply.text)reply.text='这次没想好怎么回答，换个问法试试。'
    }
  } catch(e) {
    if(generation===chatGeneration&&!abort.signal.aborted){reply.text=(e as Error).message;reply.progress=''}
  } finally {
    reader?.releaseLock()
    if(generation===chatGeneration){pending.value=false;chatAbort=undefined;reply.progress=''}
  }
}
function stopReply() {
  if(!pending.value)return
  const reply=msgs.value[msgs.value.length-1]
  cancelChat()
  if(reply?.role==='assistant'){reply.progress='';reply.text+=(reply.text?'\n\n':'')+'回答已停止，内容未完成。'}
}
function reset() { cancelChat();controller.stop();msgs.value=[{...greeting}];chat.clearArticle() }
function close() { stopReply();if(['planning','running','paused'].includes(actionState.value))controller.stop();chat.open=false }
function changeMode(value:'chat'|'actions') { if(pending.value)stopReply();if(['planning','running','paused'].includes(actionState.value))controller.stop();mode.value=value }
function grow(e:Event){const el=e.target as HTMLTextAreaElement;el.style.height='auto';el.style.height=Math.min(el.scrollHeight,110)+'px'}
const html=(m:Msg)=>renderMarkdown(m.text)
watch(()=>msgs.value.length,scrollDown)
watch(()=>chat.open,async open=>{if(open)await scrollDown();else {stopReply();if(['planning','running','paused'].includes(actionState.value))controller.stop()}})
watch(()=>route.fullPath,()=>{clearHighlight();if(!navigation&&['running','planning'].includes(actionState.value))controller.pause()})
watch(()=>chat.article,slug=>{if(slug)msgs.value.push({role:'assistant',text:`已选择《${chat.articleTitle}》作为上下文。检索后会显示本次提供给模型的资料。`})})
onMounted(()=>{for(const name of takeoverEvents)window.addEventListener(name,takeover,{capture:true,passive:true})})
onUnmounted(()=>{cancelChat();controller.stop();removeGuard();removeResolve();removeAfter();hideCursor();for(const name of takeoverEvents)window.removeEventListener(name,takeover,true)})
</script>
<template>
  <div v-if="!route.path.startsWith('/admin')" class="ai-chat">
    <Teleport to="body"><div v-if="actionState==='planning'||actionState==='running'" class="assistant-running-border" aria-hidden="true"></div><div v-if="(actionState==='planning'||actionState==='running')&&!chat.open" class="assistant-toast" role="status"><span class="dot"></span>{{ actionMessage||'助手正在操作页面…' }}</div><div v-if="cursor.on" class="assistant-cursor" :class="{press:cursor.press}" :style="{left:cursor.x+'px',top:cursor.y+'px'}" aria-hidden="true"></div></Teleport>
    <section v-if="chat.open" class="ai-panel panel" role="dialog" aria-label="孤岛助手">
      <header class="section-line"><div><h3>孤岛助手</h3><p class="muted">站内问答与页面操作</p></div><div class="ai-tools"><button class="icon-button" aria-label="清空对话" @click="reset"><Trash2 :size="17"/></button><button class="icon-button" aria-label="关闭对话" @click="close"><X :size="19"/></button></div></header>
      <div class="ai-modes" role="group" aria-label="助手模式"><button :aria-pressed="mode==='chat'" :class="{active:mode==='chat'}" @click="changeMode('chat')">问答</button><button :aria-pressed="mode==='actions'" :class="{active:mode==='actions'}" @click="changeMode('actions')">页面操作</button></div>
      <p v-if="mode==='actions'" class="ai-mode-hint">可搜索、打开页面或文章、定位章节、切换主题。手动操作页面会暂停。</p>
      <div v-if="chat.article" class="ai-context"><BookOpen :size="13"/><span>上下文：《{{ chat.articleTitle }}》</span><button class="ctx-clear" @click="chat.clearArticle">×</button></div>
      <div ref="list" class="ai-msgs">
        <div v-for="(m,i) in msgs" :key="i" class="ai-msg" :class="m.role">
          <div v-if="m.role==='assistant'&&m.text" class="ai-md" v-html="html(m)"></div><p v-else-if="m.role==='user'">{{ m.text }}</p>
          <p v-if="m.progress" class="ai-typing" role="status"><LoaderCircle :size="15" class="spin"/>{{ m.progress }}</p>
          <div v-if="m.action&&['planning','running','paused'].includes(actionState)" class="ai-msg-controls"><button v-if="actionState==='paused'" class="ai-tool" @click="controller.resume()">继续</button><button v-else class="ai-tool" @click="controller.pause()">暂停</button><button class="ai-tool" @click="controller.stop()">停止</button></div>
          <p v-if="m.sourceReceived&&!m.sources?.length" class="ai-no-sources">本次未检索到可提供的正文资料。</p><details v-if="m.sources?.length" class="ai-sources"><summary>检索资料（{{ m.sources.length }}）</summary><p class="ai-source-note">可查看正文摘录，点击标题阅读原文。</p><div v-for="r in m.sources" :key="r.slug" class="ai-source"><RouterLink :to="'/articles/'+r.slug">{{ r.title }}</RouterLink><div class="ai-source-excerpt ai-md" v-html="renderMarkdown(r.excerpt||'本次未提供摘录。')"></div></div></details>
        </div>
      </div>
      <div v-if="pending" class="ai-reply-stop"><button class="ai-tool" @click="stopReply">停止回答</button></div>
      <form class="ai-input" @submit.prevent="send"><textarea v-model="input" rows="1" maxlength="500" :placeholder="mode==='actions'?'例如：搜索 Vue，然后切换深色主题':'输入问题，回车发送'" :disabled="pending||['planning','running','paused'].includes(actionState)" @keydown.enter.exact.prevent="send" @input="grow"></textarea><button type="submit" class="icon-button" aria-label="发送" :disabled="pending||!input.trim()||['planning','running','paused'].includes(actionState)"><SendHorizonal :size="18"/></button></form>
    </section>
    <button class="ai-fab" :aria-label="chat.open?'关闭 AI 助手':'打开 AI 助手'" @click="chat.open?close():chat.open=true"><X v-if="chat.open" :size="22"/><Bot v-else :size="23"/></button>
  </div>
</template>
