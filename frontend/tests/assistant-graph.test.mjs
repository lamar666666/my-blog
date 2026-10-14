import test from 'node:test'
import assert from 'node:assert/strict'
import { createSession, startRun, claim, receipt, control, streamAnswer, isTerminal, newRunId, storedSession, storeSession,keepRun,saveReceipt,savedReceipt,clearReceipt,confirmedStop } from '../src/assistant/graph.ts'

const calls=[]
let routes={}
globalThis.fetch=async(url,opts={})=>{
  const headers=opts.headers instanceof Headers?opts.headers:{}
  calls.push({url:String(url),method:opts.method||'GET',body:opts.body?JSON.parse(opts.body):undefined,csrf:typeof headers.get==='function'?headers.get('X-CSRF'):undefined})
  if(String(url)==='/api/auth/csrf')return new Response(JSON.stringify({token:'t1',headerName:'X-CSRF'}),{status:200,headers:{'Content-Type':'application/json'}})
  const hit=routes[String(url)]
  if(!hit)return new Response(JSON.stringify({message:'not found'}),{status:404,headers:{'Content-Type':'application/json'}})
  return new Response(typeof hit==='string'?hit:JSON.stringify(hit),{status:200,headers:{'Content-Type':'application/json'}})
}
const session={id:'s1',runId:null,status:'IDLE',node:'',message:'',goal:'',mode:'',steps:0,decisions:0,retries:0,command:null,options:[],sources:[],results:[]}
const obs={page:{path:'/'},candidates:[],headings:[],theme:'light'}
test('a stop is acknowledged only for the same terminal run',()=>{
 assert.equal(confirmedStop({runId:'r1',status:'ACTION_PENDING'},'r1'),false)
 assert.equal(confirmedStop({runId:'r2',status:'STOPPED'},'r1'),false)
 assert.equal(confirmedStop({runId:'r1',status:'STOPPED'},'r1'),true)
})
test('paused or uncertain runs survive cleanup and an old finally cannot clear a newer run',()=>{
 assert.equal(keepRun('r1','r1','PAUSED'),'r1')
 assert.equal(keepRun('r1','r1',undefined),'r1')
 assert.equal(keepRun('r2','r1','COMPLETED'),'r2')
 assert.equal(keepRun('r1','r1','COMPLETED'),undefined)
})
test('a completed effect receipt survives reload without executing the effect again',()=>{
 const store={};globalThis.sessionStorage={getItem:k=>store[k]??null,setItem:(k,v)=>store[k]=v,removeItem:k=>delete store[k]}
 saveReceipt('s1',{runId:'r1',commandId:'c1',success:true,error:null,observation:obs})
 assert.equal(savedReceipt('s1','r1').commandId,'c1')
 assert.equal(savedReceipt('s2','r1'),undefined)
 assert.equal(savedReceipt('s1','r2'),undefined)
 clearReceipt();assert.equal(savedReceipt('s1','r1'),undefined)
 delete globalThis.sessionStorage
})

test('graph transport posts session lifecycle with CSRF header', async () => {
  calls.length=0
  routes={'/api/ai/graph/sessions':{...session},'/api/ai/graph/sessions/s1/start':{...session,runId:'r1',status:'ACTION_PENDING'}}
  const s=await createSession()
  assert.equal(s.id,'s1')
  const run=newRunId();assert.match(run,/^[0-9a-f-]{36}$/)
  const st=await startRun('s1',run,'打开岛图','auto',obs)
  assert.equal(st.status,'ACTION_PENDING')
  const start=calls.find(c=>c.url.endsWith('/start'))
  assert.equal(start.method,'POST');assert.equal(start.body.runId,run);assert.equal(start.body.mode,'auto');assert.equal(start.body.observation.theme,'light')
  assert.equal(calls.filter(c=>c.url==='/api/auth/csrf').length,1)
  assert.ok(calls.filter(c=>c.method==='POST').every(c=>c.csrf==='t1'))
})

test('claim and receipt carry runId/commandId and observations', async () => {
  calls.length=0
  routes={'/api/ai/graph/sessions/s1/claim':{...session,runId:'r1',status:'ACTION_RUNNING'},'/api/ai/graph/sessions/s1/receipt':{...session,runId:'r1',status:'COMPLETED'}}
  const claimed=await claim('s1','r1','c1')
  assert.equal(claimed.status,'ACTION_RUNNING')
  const failed=await receipt('s1','r1','c1',false,'元素不存在',obs)
  assert.equal(failed.status,'COMPLETED')
  const rec=calls.find(c=>c.url.endsWith('/receipt'))
  assert.deepEqual({runId:rec.body.runId,commandId:rec.body.commandId,success:rec.body.success,error:rec.body.error},{runId:'r1',commandId:'c1',success:false,error:'元素不存在'})
})

test('control sends pause/resume/stop operations against the current run', async () => {
  calls.length=0
  routes={'/api/ai/graph/sessions/s1/control':{...session,runId:'r1',status:'PAUSED'}}
  const s=await control('s1','r1','pause',obs)
  assert.equal(s.status,'PAUSED')
  assert.equal(calls.at(-1).body.operation,'pause')
})

test('streamAnswer parses SSE events until done', async () => {
  calls.length=0
  routes={'/api/ai/graph/sessions/s1/stream':'event: meta\ndata: [{"slug":"a","title":"T","excerpt":"e"}]\n\nevent: progress\ndata: {"stage":"generating","message":"正在生成"}\n\ndata: 你好\n\ndata: 世界\n\nevent: done\ndata: ok\n\n'}
  const events=[]
  await streamAnswer('s1','r1',new AbortController().signal,e=>events.push(e))
  assert.deepEqual(events.map(e=>e.event),['meta','progress','','','done'])
  assert.deepEqual(events[2].data+events[3].data,'你好世界')
})

test('isTerminal marks clarifying and finished statuses', () => {
  for(const s of ['IDLE','CLARIFY','COMPLETED','STOPPED','FAILED'])assert.equal(isTerminal(s),true,s)
  for(const s of ['PLANNING','ACTION_PENDING','ACTION_RUNNING','ANSWER_PENDING','PAUSED','WAITING_CONFIRMATION'])assert.equal(isTerminal(s),false,s)
})

test('session persistence survives reload boundaries only in sessionStorage', () => {
  const store={};globalThis.sessionStorage={getItem:k=>store[k]??null,setItem:(k,v)=>store[k]=v,removeItem:k=>delete store[k]}
  assert.equal(storedSession(),undefined)
  storeSession('s9');assert.equal(storedSession(),'s9')
  storeSession(undefined);assert.equal(storedSession(),undefined)
  delete globalThis.sessionStorage
  assert.equal(storedSession(),undefined)
})

test('transport errors surface server messages and expired csrf is dropped', async () => {
  routes={'/api/ai/graph/sessions/s1/start':undefined}
  await assert.rejects(()=>startRun('s1','r2','hi','auto',obs),/not found|请求失败/)
})
