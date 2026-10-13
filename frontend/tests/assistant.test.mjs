import test from 'node:test'
import assert from 'node:assert/strict'
import { SseParser } from '../src/assistant/sse.ts'
import { validatePlan, ActionController } from '../src/assistant/actions.ts'

test('SSE handles chunked CRLF, multiline data, comments and event reset', () => {
  const events=[]; const parser=new SseParser(e=>events.push(e))
  for(const chunk of ['event: progress\r','\ndata: {"stage":"retrieving"}\r\n\r','\ndata: hello\r\ndata: world\r\n\r\n: ping\n\nevent: done\ndata: ok\n\n']) parser.feed(chunk)
  assert.deepEqual(events,[{event:'progress',data:'{"stage":"retrieving"}'},{event:'',data:'hello\nworld'},{event:'done',data:'ok'}])
})
test('SSE keeps intentional leading spaces and does not dispatch incomplete frames', () => {
  const events=[]; const parser=new SseParser(e=>events.push(e))
  parser.feed('data:  indented\n\ndata: unfinished')
  assert.deepEqual(events,[{event:'',data:' indented'}])
})
test('plan accepts only bounded allowlisted commands with exact fields', () => {
  const valid={message:'开始操作',actions:[{type:'search',query:'Vue'},{type:'open_article',slug:'vue-reactivity'},{type:'locate_heading',text:'原理'},{type:'set_theme',theme:'dark'}]}
  assert.deepEqual(validatePlan(valid),valid)
  assert.deepEqual(validatePlan({message:'去岛图',actions:[{type:'open_page',path:'/atlas'}]}),{message:'去岛图',actions:[{type:'open_page',path:'/atlas'}]})
  for(const value of [null, {...valid,actions:Array(9).fill(valid.actions[0])}, {...valid,actions:[{type:'click',selector:'body'}]}, {...valid,actions:[{type:'open_article',slug:'../admin'}]}, {...valid,actions:[{type:'open_article',slug:'https://evil.test'}]}, {...valid,actions:[{type:'open_page',path:'/admin'}]}, {...valid,actions:[{type:'open_page',path:'//evil.test'}]}, {...valid,actions:[{type:'open_page',path:'/atlas',url:'/admin'}]}, {...valid,actions:[{type:'set_theme',theme:'system'}]}, {...valid,actions:[{type:'search',query:''}]}, {...valid,actions:[{type:'search',query:'x',url:'/admin'}]}, {...valid,actions:[{type:'locate_heading',text:'x'.repeat(201)}]}]) assert.throws(()=>validatePlan(value))
})
const tick=()=>new Promise(resolve=>setTimeout(resolve,0))
test('stopping discards late planner response and never executes its commands', async () => {
  let resolve; const called=[]
  const controller=new ActionController({plan:()=>new Promise(r=>resolve=r),execute:async a=>called.push(a),allowed:()=>true})
  const task=controller.start('find Vue'); controller.stop(); resolve({message:'ok',actions:[{type:'search',query:'Vue'}]}); await task
  assert.equal(controller.state,'stopped'); assert.deepEqual(called,[])
})
test('trusted takeover pauses, aborts current action, then resumes it with fresh signal', async () => {
  const calls=[]
  const controller=new ActionController({allowed:()=>true,plan:async()=>({message:'ok',actions:[{type:'search',query:'Vue'},{type:'set_theme',theme:'dark'}]}),execute:async(a,signal)=>{
    calls.push([a.type,signal]); if(calls.length===1) await new Promise((resolve,reject)=>signal.addEventListener('abort',()=>reject(new Error('aborted')),{once:true}))
  }})
  const task=controller.start('find Vue'); await tick(); controller.pause(); await task
  assert.equal(controller.state,'paused'); assert.equal(calls[0][1].aborted,true)
  await controller.resume(); assert.equal(controller.state,'completed'); assert.deepEqual(calls.map(c=>c[0]),['search','search','set_theme'])
})
test('route restrictions are rechecked on resume and failures visibly stop sequence', async () => {
  let allowed=true; const calls=[]
  const controller=new ActionController({allowed:()=>allowed,plan:async()=>({message:'ok',actions:[{type:'search',query:'Vue'}]}),execute:async(a,s)=>{calls.push(a); await new Promise((r,j)=>s.addEventListener('abort',()=>j(Error('abort')),{once:true}))}})
  const task=controller.start('find Vue'); await tick(); controller.pause(); await task; allowed=false; await controller.resume()
  assert.equal(controller.state,'error'); assert.match(controller.message,/管理/); assert.equal(calls.length,1)
})
import { waitFor, chooseHeading } from '../src/assistant/site.ts'
test('bounded DOM waiting never yields a target after stop', async () => {
  const abort=new AbortController(); let target=null
  const task=waitFor(()=>target,abort.signal,200)
  abort.abort(); target={id:'section-0'}
  await assert.rejects(task,/停止/)
})
test('heading matching prefers exact, rejects ambiguity and never evaluates selectors', () => {
  const headings=[{textContent:'Vue 原理',id:'section-0'},{textContent:'Vue 优化',id:'section-1'}]
  assert.equal(chooseHeading(headings,'Vue 原理'),headings[0])
  assert.equal(chooseHeading(headings,'Vue'),null)
  assert.equal(chooseHeading(headings,'body > div'),null)
})
test('DOM wait expires instead of claiming an absent target was found', async () => {
  await assert.rejects(waitFor(()=>null,new AbortController().signal,20),/等待页面/)
})
import { NavigationCheckpoint } from '../src/assistant/site.ts'
test('resume verifies an already committed navigation instead of replaying it', () => {
  const checkpoints=new NavigationCheckpoint(), action={type:'open_article',slug:'vue'}
  assert.equal(checkpoints.verify(action,'/'),false)
  checkpoints.commit(action,'/articles/vue')
  assert.equal(checkpoints.verify(action,'/articles/vue'),true)
  assert.throws(()=>checkpoints.verify(action,'/articles/other'),/页面已改变/)
})
import { HeadingContext } from '../src/assistant/site.ts'
test('heading after a completed open stays bound to that article across takeover', () => {
  const actions=[{type:'open_article',slug:'article-a'},{type:'locate_heading',text:'Intro'}]
  const context=new HeadingContext(); context.bind(actions,'initial')
  assert.equal(context.verify(actions[1],'article-a'),'article-a')
  assert.throws(()=>context.verify(actions[1],'article-b'),/文章已改变/)
})
test('leaving the article page clears heading context', () => {
  const actions=[{type:'open_article',slug:'vue'},{type:'open_page',path:'/atlas'},{type:'locate_heading',text:'Setup'}]
  const context=new HeadingContext();context.bind(actions,'initial')
  assert.throws(()=>context.verify(actions[2],'vue'),/先打开/)
})
test('search clears heading context and a new open establishes it', () => {
  const actions=[{type:'search',query:'Vue'},{type:'locate_heading',text:'Intro'},{type:'open_article',slug:'vue'},{type:'locate_heading',text:'Setup'}]
  const context=new HeadingContext();context.bind(actions,'initial')
  assert.throws(()=>context.verify(actions[1],'initial'),/先打开/)
  assert.equal(context.verify(actions[3],'vue'),'vue')
})
test('controller stops a paused heading if takeover moved to another article after open completed', async () => {
  let slug='initial';const context=new HeadingContext();const calls=[]
  const controller=new ActionController({allowed:()=>true,prepare:actions=>context.bind(actions,'initial'),plan:async()=>({message:'ok',actions:[{type:'open_article',slug:'article-a'},{type:'locate_heading',text:'Intro'}]}),execute:async(a,signal)=>{
    calls.push(a.type)
    if(a.type==='open_article'){slug=a.slug;return}
    context.verify(a,slug)
    await new Promise((r,j)=>signal.addEventListener('abort',()=>j(Error('abort')),{once:true}))
  }})
  const task=controller.start('open A and locate Intro'); await tick();controller.pause();await task
  slug='article-b';await controller.resume()
  assert.equal(controller.state,'error');assert.match(controller.message,/文章已改变/)
  assert.equal(calls.filter(c=>c==='open_article').length,1)
})
