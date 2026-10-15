<script setup lang="ts">
import {ref,onMounted,computed} from 'vue'
import {request} from '../api'
import TaskProgress from '../components/TaskProgress.vue'
import IndexJobsPanel from '../components/IndexJobsPanel.vue'
import {taskGoals} from '../assistant/task-progress'
import type {TaskGoal} from '../assistant/task-progress'
interface Run {runId:string;threadId:string;updatedAt:number;events:number}
interface Event {node:string;kind:string;createdAt:number;detail:Record<string,unknown>}
interface Checkpoint {version:number;node:string;status:string;graphVersion:string;createdAt:number}
const runs=ref<Run[]>([]),events=ref<Event[]>([]),checkpoints=ref<Checkpoint[]>([]),selected=ref(''),error=ref(''),loading=ref(false),indexing=ref(false),notice=ref('')
const goals=ref<TaskGoal[]>([]),taskGoal=ref('')
let generation=0
const models=computed(()=>events.value.filter(e=>e.kind==='MODEL_RESULT'))
const tokens=computed(()=>models.value.filter(e=>e.detail.usageReported).reduce((sum,e)=>sum+Number(e.detail.promptTokens||0)+Number(e.detail.completionTokens||0),0))
const millis=computed(()=>models.value.reduce((sum,e)=>sum+Number(e.detail.elapsedMs||0),0))
const time=(value:number)=>new Date(value).toLocaleString('zh-CN',{hour12:false})
async function load(){loading.value=true;error.value='';try{runs.value=await request<Run[]>('/admin/ai/graph/runs');if(runs.value.length)await inspect(runs.value[0]!.runId)}catch(e){error.value=(e as Error).message}finally{loading.value=false}}
async function inspect(id:string){const current=++generation;selected.value=id;error.value='';try{const [trace,history,progress]=await Promise.all([request<Event[]>('/admin/ai/graph/runs/'+id+'/trace'),request<Checkpoint[]>('/admin/ai/graph/runs/'+id+'/checkpoints'),request<{taskGoals:unknown;goal?:string}>('/admin/ai/graph/runs/'+id+'/progress')]);if(current===generation){events.value=trace;checkpoints.value=history;goals.value=taskGoals(progress.taskGoals);taskGoal.value=progress.goal||''}}catch(e){if(current===generation)error.value=(e as Error).message}}
onMounted(load)
async function reindex(){indexing.value=true;error.value='';notice.value='';try{const result=await request<{queued:number}>('/admin/ai/graph/reindex',{method:'POST',body:'{}'});notice.value=`已提交 ${result.queued} 篇文章的向量重建任务；生成成功后会替换旧索引。`}catch(e){error.value=(e as Error).message}finally{indexing.value=false}}
</script>
<template>
 <main class="shell page-view trace-view">
  <div class="trace-heading"><div><h1>助手执行记录</h1><p>查看模型调用、检索结果和任务检查点。记录仅供管理员访问。</p></div><RouterLink class="button secondary" to="/admin">返回后台</RouterLink><button class="button secondary" :disabled="loading" @click="load">刷新</button><button class="button secondary" :disabled="indexing" @click="reindex">{{ indexing?'提交中…':'重建知识索引' }}</button></div>
  <p v-if="notice" role="status">{{ notice }}</p>
  <div v-if="error" class="notice panel"><p>{{ error }}</p><RouterLink to="/admin">前往后台登录</RouterLink></div>
  <p v-else-if="loading">正在加载…</p><p v-else-if="!runs.length">暂无执行记录。使用站内助手后可在这里查看。</p>
  <div v-else class="trace-layout">
   <aside class="panel trace-runs"><button v-for="run in runs" :key="run.runId" :class="{active:selected===run.runId}" @click="inspect(run.runId)"><strong>{{ time(run.updatedAt) }}</strong><span>{{ run.runId.slice(0,8) }} · {{ run.events }} 条事件</span></button></aside>
   <section class="trace-detail"><div class="panel trace-summary"><span>模型调用 <strong>{{ models.length }}</strong></span><span>累计模型耗时 <strong>{{ (millis/1000).toFixed(2) }} 秒</strong></span><span>已报告 Token <strong>{{ tokens }}</strong></span><small>提供方未返回用量时不计入 Token 总数。</small></div>
    <p v-if="taskGoal" class="muted">目标：{{ taskGoal }}</p><TaskProgress :goals="goals" :active="true"/><h2>执行时间线</h2><ol class="trace-events"><li v-for="(event,index) in events" :key="index"><div><strong>{{ event.node }}</strong><span>{{ event.kind }}</span><time>{{ time(event.createdAt) }}</time></div><pre>{{ JSON.stringify(event.detail,null,2) }}</pre></li></ol>
    <h2>检查点</h2><ul class="trace-checkpoints"><li v-for="point in checkpoints" :key="point.version">版本 {{ point.version }} · {{ point.node }} · {{ point.status }} · {{ point.graphVersion }}</li></ul>
   </section>
  </div>
  <IndexJobsPanel/>
 </main>
</template>
<style scoped>
.trace-view{padding-top:55px}.trace-heading{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:25px}.trace-heading>div{flex:1;min-width:240px}.trace-heading p{color:var(--muted)}.trace-layout{display:grid;grid-template-columns:260px minmax(0,1fr);gap:25px}.trace-runs{align-self:start;padding:10px;max-height:700px;overflow:auto}.trace-runs button{display:flex;flex-direction:column;gap:7px;text-align:left;width:100%;border:0;padding:14px;border-radius:8px;background:transparent;color:var(--text);cursor:pointer}.trace-runs button.active{background:var(--subtle)}.trace-runs span{font-size:12px;color:var(--muted)}.trace-detail{min-width:0}.trace-summary{display:flex;gap:20px;flex-wrap:wrap;padding:20px}.trace-summary small{width:100%;color:var(--muted)}.trace-events{list-style:none;padding:0}.trace-events li{border-bottom:1px solid var(--line);padding:16px 0}.trace-events li>div{display:flex;gap:12px;flex-wrap:wrap;font-size:13px}.trace-events time{margin-left:auto;color:var(--muted)}.trace-events pre{white-space:pre-wrap;overflow-wrap:anywhere;font-size:12px;background:var(--subtle);padding:12px;border-radius:8px}.trace-checkpoints{padding-left:18px;font-size:13px;line-height:2}@media(max-width:720px){.trace-layout{grid-template-columns:minmax(0,1fr)}.trace-runs{max-height:220px}}
</style>
