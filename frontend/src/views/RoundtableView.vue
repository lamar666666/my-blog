<script setup lang="ts">
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { postStream, request } from '../api'
import { SseParser } from '../assistant/sse'
import { Users, Pin, TriangleAlert, CircleCheck, SendHorizonal, Square } from '@lucide/vue'

interface Roster { id:string; name:string; icon:string; role:string }
interface Bubble { key:number; agent:string; name:string; icon:string; role:string; text:string; final:boolean }
interface NoteItem { section:'FACT'|'RISK'|'CONSENSUS'; agent:string; text:string }
type Item = { kind:'divider'; n:number } | { kind:'bubble'; b:Bubble } | { kind:'verdict'; text:string }

const FALLBACK:Roster[]=[
  {id:'beacon',name:'Beacon',icon:'🧭',role:'主持 · 协调收敛'},
  {id:'drift',name:'Drift',icon:'🫙',role:'调研 · 摆事实'},
  {id:'quill',name:'Quill',icon:'🪶',role:'执笔 · 出方案'},
  {id:'reef',name:'Reef',icon:'🪨',role:'评审 · 唱反调'},
]
const SECTIONS=[
  {key:'FACT' as const,label:'事实',cls:'fact'},
  {key:'RISK' as const,label:'风险',cls:'risk'},
  {key:'CONSENSUS' as const,label:'共识',cls:'consensus'},
]

const roster=ref<Roster[]>(FALLBACK)
const status=reactive<Record<string,'待命'|'思考中'|'发言中'>>({})
const topic=ref('')
const running=ref(false),round=ref(0),elapsed=ref(0)
const items=ref<Item[]>([])
const notes=reactive<{FACT:NoteItem[];RISK:NoteItem[];CONSENSUS:NoteItem[]}>({FACT:[],RISK:[],CONSENSUS:[]})
const error=ref(''),started=ref(false)
const streamEl=ref<HTMLElement>()
let abort:AbortController|undefined,timer:ReturnType<typeof setInterval>|undefined,seq=0,current:Bubble|undefined,finished=false

const agentOf=(id:string)=>roster.value.find(a=>a.id===id)??{id,name:id,icon:'🔹',role:''}
const scroll=()=>{requestAnimationFrame(()=>{if(streamEl.value)streamEl.value.scrollTop=streamEl.value.scrollHeight})}

function reset(){
  abort?.abort();running.value=false;round.value=0;elapsed.value=0
  items.value=[];notes.FACT=[];notes.RISK=[];notes.CONSENSUS=[];error.value='';current=undefined;finished=false
  Object.keys(status).forEach(k=>delete status[k])
}
async function start(){
  if(running.value||!topic.value.trim())return
  reset();running.value=true;started.value=true
  abort=new AbortController();const signal=abort.signal
  timer=setInterval(()=>elapsed.value++,1000)
  try{
    const stream=await postStream('/roundtable/stream',{topic:topic.value.trim()},signal)
    const reader=stream.getReader(),decoder=new TextDecoder(),parser=new SseParser(onEvent)
    while(!signal.aborted){
      const {done,value}=await reader.read()
      if(done){parser.feed(decoder.decode());break}
      parser.feed(decoder.decode(value,{stream:true}))
    }
    if(!signal.aborted&&!error.value&&!finished)error.value='连接提前结束，讨论未完成。'
  }catch(e){
    if(!signal.aborted)error.value=e instanceof Error?e.message:'圆桌讨论暂时不可用'
  }finally{
    running.value=false;if(timer)clearInterval(timer)
    Object.keys(status).forEach(k=>delete status[k])
    if(current)current.final=true
  }
}
function stop(){abort?.abort()}
function onEvent({event,data}:{event:string;data:string}){
  try{
    if(event==='round'){const n=JSON.parse(data).n;round.value=n;items.value.push({kind:'divider',n})}
    else if(event==='think'){status[JSON.parse(data).agent]='思考中'}
    else if(event==='speak'){
      const s=JSON.parse(data);status[s.agent]='发言中'
      const a=agentOf(s.agent)
      current=reactive<Bubble>({key:++seq,agent:s.agent,name:a.name,icon:a.icon,role:a.role,text:'',final:false})
      items.value.push({kind:'bubble',b:current});scroll()
    }
    else if(event==='delta'){const d=JSON.parse(data);if(current&&current.agent===d.agent){current.text+=d.text;scroll()}}
    else if(event==='spoke'){const s=JSON.parse(data);status[s.agent]='待命';if(current&&current.agent===s.agent)current.final=true}
    else if(event==='note'){const n=JSON.parse(data);const sec: 'FACT'|'RISK'|'CONSENSUS'=(['FACT','RISK','CONSENSUS'] as const).includes(n.section)?n.section:'FACT';notes[sec].unshift({section:sec,agent:n.agent,text:n.text})}
    else if(event==='verdict'){items.value.push({kind:'verdict',text:data});scroll()}
    else if(event==='done'){finished=true}
    else if(event==='error'){error.value=data||'圆桌讨论暂时不可用'}
  }catch{}
}
onMounted(()=>{
  request<Roster[]>('/roundtable/agents').then(list=>{if(Array.isArray(list)&&list.length)roster.value=list}).catch(()=>{})
})
onUnmounted(()=>{abort?.abort();if(timer)clearInterval(timer)})
</script>

<template>
  <div class="shell page-view">
    <div class="page-heading"><span class="eyebrow">群岛引擎 · 多智能体</span><h1>AI 圆桌<span class="lime-dot">。</span></h1><p>丢一个话题给四个 Agent 角色——调研摆事实、执笔出方案、评审唱反调，主持人收敛出结论。全程共享一块"黑板"记忆。</p></div>

    <div class="rt-layout">
      <aside class="rt-side">
        <div class="panel rt-topic">
          <span class="eyebrow">议题 TOPIC</span>
          <textarea v-model="topic" rows="3" maxlength="200" :disabled="running" placeholder="例如：个人博客值得上微服务吗？"></textarea>
          <button v-if="!running" class="button primary" :disabled="!topic.trim()" @click="start"><SendHorizonal :size="15"/>开一场圆桌</button>
          <button v-else class="button secondary" @click="stop"><Square :size="13"/>停止讨论</button>
        </div>
        <div class="panel rt-roster">
          <span class="eyebrow"><Users :size="12"/>在座 AGENTS</span>
          <div v-for="a in roster" :key="a.id" class="rt-agent" :class="[a.id,{speaking:status[a.id]==='发言中',thinking:status[a.id]==='思考中'}]">
            <span class="rt-avatar">{{ a.icon }}</span>
            <span class="rt-who"><b>{{ a.name }}</b><span>{{ a.role }}</span></span>
            <span class="rt-st">{{ status[a.id]||'待命' }}</span>
          </div>
        </div>
      </aside>

      <section class="rt-stream panel">
        <div class="rt-stream-head">
          <span class="rt-live" :class="{on:running}"><i></i>{{ running?'讨论进行中':'待开题' }}</span>
          <span class="rt-meta">第 {{ round }} 轮 · {{ elapsed }}s</span>
        </div>
        <div ref="streamEl" class="rt-scroll">
          <div v-if="!started" class="rt-empty">在左侧出一个议题，四位角色会轮流发言、互相引用、实时把要点写进右侧黑板。</div>
          <template v-for="item in items" :key="item.kind==='bubble'?(item as {b:Bubble}).b.key:(item.kind==='divider'?'d'+(item as {n:number}).n:'v')">
            <div v-if="item.kind==='divider'" class="rt-divider"><span>第 {{ (item as {n:number}).n }} 轮</span></div>
            <div v-else-if="item.kind==='bubble'" class="rt-msg" :class="(item as {b:Bubble}).b.agent">
              <span class="rt-avatar">{{ (item as {b:Bubble}).b.icon }}</span>
              <div class="rt-body">
                <div class="rt-msg-meta"><b>{{ (item as {b:Bubble}).b.name }}</b><span>{{ (item as {b:Bubble}).b.role }}</span></div>
                <div class="rt-text"><template v-if="(item as {b:Bubble}).b.text">{{ (item as {b:Bubble}).b.text }}</template><span v-else class="rt-dots"><i></i><i></i><i></i></span><i v-if="!(item as {b:Bubble}).b.final" class="rt-cursor"></i></div>
              </div>
            </div>
            <div v-else class="rt-verdict"><b>🏝️ 圆桌结论</b><p>{{ (item as {text:string}).text }}</p></div>
          </template>
          <div v-if="error" class="rt-error" role="alert">{{ error }}</div>
        </div>
      </section>

      <aside class="panel rt-board">
        <span class="eyebrow">共享黑板 BLACKBOARD</span>
        <template v-for="s in SECTIONS" :key="s.key">
          <div class="bb-head" :class="s.cls"><Pin v-if="s.key==='FACT'" :size="12"/><TriangleAlert v-else-if="s.key==='RISK'" :size="12"/><CircleCheck v-else :size="12"/>{{ s.label }}</div>
          <div v-if="!notes[s.key].length" class="bb-empty">暂无</div>
          <div v-for="(n,i) in notes[s.key]" :key="s.key+i" class="bb-item">{{ n.text }}<span class="bb-by">— {{ agentOf(n.agent).name }}</span></div>
        </template>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.rt-layout{display:grid;grid-template-columns:250px minmax(0,1fr) 280px;gap:18px;align-items:start}
.rt-side{display:flex;flex-direction:column;gap:14px;min-width:0}
.rt-topic{padding:18px}.rt-topic textarea{margin:12px 0 12px;min-height:64px}
.rt-topic .button{width:100%}
.rt-roster{padding:16px 14px}
.rt-roster .eyebrow{display:flex;align-items:center;gap:5px;margin-bottom:8px}
.rt-agent{display:flex;align-items:center;gap:10px;padding:8px;border-radius:9px;transition:background .2s}
.rt-avatar{width:32px;height:32px;border-radius:50%;display:inline-flex;align-items:center;justify-content:center;font-size:15px;flex-shrink:0;position:relative;color:#fff;background:var(--ac,var(--green))}
.beacon{--ac:#627d28}.drift{--ac:#0284c7}.quill{--ac:#b45309}.reef{--ac:#be123c}
html[data-theme="dark"] .beacon{--ac:#a9d34f}html[data-theme="dark"] .drift{--ac:#4fb0ec}html[data-theme="dark"] .quill{--ac:#e59a4f}html[data-theme="dark"] .reef{--ac:#f0718f}
.rt-who{flex:1;min-width:0}.rt-who b{display:block;font-size:12.5px}.rt-who span{font-size:10px;color:var(--muted)}
.rt-st{font-size:9px;padding:3px 8px;border-radius:20px;background:var(--subtle);color:var(--muted);white-space:nowrap;transition:all .2s}
.rt-agent.speaking{background:var(--subtle)}.rt-agent.speaking .rt-st{background:var(--lime);color:#253319;font-weight:700}
.rt-agent.thinking .rt-st{color:#0284c7}
.rt-agent.speaking .rt-avatar:after{content:'';position:absolute;inset:-3px;border:2px solid var(--lime);border-radius:50%;animation:rt-ring 1.4s ease-in-out infinite}
@keyframes rt-ring{50%{transform:scale(1.12);opacity:.4}}
.rt-stream{display:flex;flex-direction:column;min-width:0;padding:0;overflow:hidden}
.rt-stream-head{display:flex;align-items:center;justify-content:space-between;padding:13px 18px;border-bottom:1px solid var(--line)}
.rt-live{display:flex;align-items:center;gap:8px;font-size:11px;font-weight:600;color:var(--muted)}
.rt-live i{width:8px;height:8px;border-radius:50%;background:var(--line)}
.rt-live.on i{background:#e5484d;animation:rt-pulse 1.4s ease-in-out infinite}
@keyframes rt-pulse{50%{opacity:.35}}
.rt-meta{font-size:10px;color:var(--muted)}
.rt-scroll{height:560px;overflow-y:auto;padding:18px;display:flex;flex-direction:column;gap:14px}
.rt-empty{color:var(--muted);font-size:12px;line-height:1.9;padding:8px 4px}
.rt-divider{display:flex;align-items:center;gap:12px;font-size:10px;letter-spacing:2px;color:var(--muted)}
.rt-divider:before,.rt-divider:after{content:'';flex:1;height:1px;background:var(--line)}
.rt-msg{display:flex;gap:11px;animation:rt-in .3s ease}
@keyframes rt-in{from{opacity:0;transform:translateY(8px)}}
.rt-body{min-width:0;flex:1}
.rt-msg-meta{display:flex;align-items:baseline;gap:8px;margin-bottom:5px}
.rt-msg-meta b{font-size:12.5px}.rt-msg-meta span{font-size:9.5px;color:var(--muted)}
.rt-text{background:var(--subtle);border:1px solid var(--line);border-left:3px solid var(--ac,var(--green));border-radius:3px 12px 12px 12px;padding:11px 14px;font-size:13px;line-height:1.85;white-space:pre-wrap;word-break:break-word}
.rt-cursor{display:inline-block;width:8px;height:14px;background:var(--ac,var(--green));vertical-align:-2px;margin-left:2px;animation:rt-blink .7s step-end infinite}
@keyframes rt-blink{50%{opacity:0}}
.rt-dots{display:inline-flex;gap:4px;padding:2px}
.rt-dots i{width:6px;height:6px;border-radius:50%;background:var(--ac,var(--green));animation:rt-tp 1s ease-in-out infinite}
.rt-dots i:nth-child(2){animation-delay:.15s}.rt-dots i:nth-child(3){animation-delay:.3s}
@keyframes rt-tp{40%{transform:translateY(-5px);opacity:.5}}
.rt-verdict{border:1px solid var(--green);background:color-mix(in srgb,var(--lime) 14%,var(--surface));border-radius:14px;padding:15px 17px;animation:rt-in .4s ease}
.rt-verdict b{font-size:13px}.rt-verdict p{margin:8px 0 0;font-size:12.5px;line-height:1.85}
.rt-error{border:1px solid color-mix(in srgb,#e5484d 40%,transparent);background:color-mix(in srgb,#e5484d 8%,transparent);color:#c23b3b;border-radius:10px;padding:11px 14px;font-size:12px}
.rt-board{padding:16px;min-width:0;position:sticky;top:100px}
.bb-head{display:flex;align-items:center;gap:6px;font-size:10.5px;font-weight:700;margin:12px 0 8px;letter-spacing:.5px}
.bb-head.fact{color:#0284c7}.bb-head.risk{color:#be123c}.bb-head.consensus{color:var(--green)}
.bb-empty{font-size:11px;color:var(--muted);padding:2px 2px 4px}
.bb-item{font-size:11.5px;line-height:1.65;padding:8px 10px;border:1px solid var(--line);border-radius:9px;background:var(--bg);margin-bottom:7px;animation:rt-in .35s ease}
.bb-by{display:block;font-size:9px;color:var(--muted);margin-top:4px}
@media(max-width:1080px){.rt-layout{grid-template-columns:minmax(0,1fr)}.rt-board{position:static}.rt-scroll{height:480px}}
@media(max-width:640px){.rt-scroll{height:420px;padding:14px}.rt-avatar{width:28px;height:28px;font-size:13px}}
@media(prefers-reduced-motion:reduce){.rt-msg,.bb-item,.rt-verdict{animation:none}.rt-cursor,.rt-dots i,.rt-live.on i,.rt-agent.speaking .rt-avatar:after{animation:none}}
</style>
