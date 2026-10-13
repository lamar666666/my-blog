import test from 'node:test'
import assert from 'node:assert/strict'
import * as actions from '../src/assistant/actions.ts'
import * as site from '../src/assistant/site.ts'
test('whole site plan accepts eight exact safe commands, rejects entire malicious plan',()=>{
 const plan={message:'ok',actions:[{type:'browse_articles',query:'Vue',category:'AI',tag:'RAG',page:'2'},{type:'show_comments',slug:'vue'},{type:'prepare_comment',slug:'vue',content:'hello',parentId:'12'},{type:'copy_article_link',slug:'vue'},{type:'open_project',project:'lamar-pet',destination:'source'},{type:'open_game',game:'duck'},{type:'atlas_article',slug:'vue'},{type:'set_theme',theme:'dark'}]}
 assert.deepEqual(actions.validatePlan(plan),plan)
 for(const command of [{type:'browse_articles',page:'0'},{type:'browse_articles',page:'1.5'},{type:'prepare_comment',slug:'vue',content:'ok',parentId:'-1'},{type:'open_project',project:'lamar-pet',destination:'source',url:'https://evil'},{type:'open_game',game:'evil'}])assert.throws(()=>actions.validatePlan({message:'ok',actions:[plan.actions[0],command]}))
})
test('history excludes transient, action narration and oversized entries and bounds total',()=>{
 const h=site.conversationHistory([{role:'assistant',text:'greeting',context:true},{role:'assistant',text:'progress',progress:'running'},{role:'assistant',text:'done',action:true},{role:'user',text:'x'.repeat(2001)},...Array.from({length:10},(_,i)=>({role:i%2?'assistant':'user',text:String(i).repeat(600)}))])
 assert.ok(h.length<=10);assert.ok(h.reduce((n,m)=>n+m.content.length,0)<=4000);assert.equal(h.at(-1).content,'9'.repeat(600));assert.ok(h.every(m=>/^\d+$/.test(m.content)))
})
test('page context comes from live route and retains browse filters',()=>{
 assert.deepEqual(site.pageContext({path:'/articles',params:{},query:{q:'AI',category:'tech',tag:'RAG',page:'2'}}),{path:'/articles',query:'AI',category:'tech',tag:'RAG',page:'2'})
 assert.deepEqual(site.pageContext({path:'/articles/vue',params:{slug:'vue'},query:{}}),{path:'/articles/vue',article:'vue'})
})
test('confirmation abort discards pending gesture and cannot be replayed',async()=>{
 const gate=new site.VisitorConfirmation();const abort=new AbortController();let effects=0
 const task=gate.request({label:'copy',perform:()=>{effects++}},abort.signal);abort.abort();await assert.rejects(task,/停止/);await gate.confirm();assert.equal(effects,0)
 const fresh=gate.request({label:'copy',perform:()=>{effects++}},new AbortController().signal);await gate.confirm();await fresh;assert.equal(effects,1)
})
test('public source paths reject admin and external URLs',()=>{
 assert.equal(site.sourcePath({slug:'vue'}),'/articles/vue');assert.equal(site.sourcePath({slug:'project-atlas',path:'/projects'}),'/projects');assert.equal(site.sourcePath({slug:'vue',path:'https://evil'}),null);assert.equal(site.sourcePath({slug:'vue',path:'/admin'}),null)
})
