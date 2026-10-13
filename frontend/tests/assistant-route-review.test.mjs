import test from 'node:test'
import assert from 'node:assert/strict'
import {ActionController} from '../src/assistant/actions.ts'
import * as site from '../src/assistant/site.ts'
const resolve=target=>typeof target==='string'?target:target.path+'?'+new URLSearchParams(target.query)
test('unavailable catalog destination rejects whole plan before navigation',async()=>{for(const [project,destination] of [['atlas','source'],['atlas','download'],['blog','source'],['blog','download']]){let calls=0;const c=new ActionController({allowed:()=>true,plan:async()=>null,execute:async()=>{calls++}});await c.startPlan({message:'go',actions:[{type:'open_page',path:'/projects'},{type:'open_project',project,destination}]});assert.equal(calls,0);assert.equal(c.state,'error')}})
test('scroll route binding follows article, comments, browse, project details and atlas transitions',()=>{
 const sequences=[[[{type:'open_article',slug:'vue'}],'/articles/vue'],[[{type:'show_comments',slug:'vue'}],'/articles/vue'],[[{type:'prepare_comment',slug:'vue',content:'hi'}],'/articles/vue'],[[{type:'search',query:'AI'}],'/articles?q=AI'],[[{type:'browse_articles',query:'AI',category:'tech',tag:'RAG',page:'2'}],'/articles?page=2&q=AI&category=tech&tag=RAG'],[[{type:'open_project',project:'lamar-pet',destination:'details'}],'/projects#lamar-pet'],[[{type:'atlas_article',slug:'vue'}],'/atlas']]
 for(const [prefix,path] of sequences){const scroll={type:'scroll_to',text:'intro'};const context=new site.PageRouteContext();context.bind([...prefix,scroll],'/about',resolve);assert.equal(context.verify(scroll,path),path);assert.throws(()=>context.verify(scroll,'/projects'),/页面已改变/)}
})
test('scroll resume cannot scroll another page after prior navigation completed',async()=>{
 const context=new site.PageRouteContext();let path='/about',scrollEffects=0
 const controller=new ActionController({allowed:()=>true,plan:async()=>({message:'go',actions:[{type:'open_page',path:'/projects'},{type:'scroll_to',text:'projects'}]}),prepare:actions=>context.bind(actions,path,resolve),execute:async(action,signal)=>{if(action.type==='open_page'){path=action.path;return}context.verify(action,path);await new Promise((r,j)=>signal.addEventListener('abort',()=>j(Error('abort')),{once:true}));scrollEffects++}})
 const task=controller.start('go');await new Promise(r=>setTimeout(r,0));controller.pause();await task;path='/notes';await controller.resume();assert.equal(controller.state,'error');assert.equal(scrollEffects,0)
})
test('scroll initial route preserves full query and hash across pause',()=>{const scroll={type:'scroll_to',text:'articles'},context=new site.PageRouteContext();context.bind([scroll],'/articles?q=AI&tag=RAG&page=2#results',resolve);assert.equal(context.verify(scroll,'/articles?q=AI&tag=RAG&page=2#results'),'/articles?q=AI&tag=RAG&page=2#results');assert.throws(()=>context.verify(scroll,'/articles?q=AI&tag=RAG&page=3#results'),/页面已改变/)})
