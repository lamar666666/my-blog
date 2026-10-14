import test from 'node:test'
import assert from 'node:assert/strict'
import {conversationHistory,resolveConversationChoice} from '../src/assistant/site.ts'

test('completed effects and candidate order remain in bounded history, pending effects do not',()=>{
 const h=conversationHistory([
  {role:'user',text:'找 Java 文章'},
  {role:'assistant',text:'浏览成功',action:true,memory:'已完成：浏览 Java 文章',candidates:[{slug:'rest',title:'REST'},{slug:'thread',title:'线程池'}]},
  {role:'assistant',text:'未完成',action:true,progress:'执行中'},
  {role:'user',text:'第一篇',requestText:'打开文章 rest'}])
 assert.match(h[1].content,/已完成/);assert.match(h[1].content,/1.*rest/);assert.match(h[1].content,/2.*thread/)
 assert.equal(h.at(-1).content,'打开文章 rest');assert.ok(h.every(m=>!m.content.includes('未完成')))
})
test('ordinal choice resolves clarification options before the visible article list',()=>{
 const msgs=[{role:'assistant',text:'看哪个？',options:[{label:'解释核心线程',send:'解释线程池的核心线程'},{label:'相关文章',send:'搜索核心线程相关文章'}]}]
 assert.equal(resolveConversationChoice('第一篇',msgs,[{slug:'rest',title:'REST'}]),'解释线程池的核心线程')
 assert.match(conversationHistory(msgs)[0].content,/1.*解释线程池的核心线程/)
})
test('article selection retains actual list order after navigation and never guesses an absent item',()=>{
 const msgs=[{role:'assistant',text:'完成',action:true,memory:'已完成浏览',candidates:[{slug:'rest',title:'REST'},{slug:'thread',title:'线程池'}]}]
 assert.equal(resolveConversationChoice('第一篇',msgs,[]),'打开文章 rest')
 assert.equal(resolveConversationChoice('第2篇',msgs,[]),'打开文章 thread')
 assert.equal(resolveConversationChoice('选第二个',msgs,[]),'打开文章 thread')
 assert.equal(resolveConversationChoice('后者',msgs,[]),'打开文章 thread')
 assert.equal(resolveConversationChoice('前者',msgs,[]),'打开文章 rest')
 assert.equal(resolveConversationChoice('最后一篇',msgs,[]),'打开文章 thread')
 assert.equal(resolveConversationChoice('第三篇',msgs,[]),'第三篇')
 assert.equal(resolveConversationChoice('不要打开第一篇',msgs,[]),'不要打开第一篇')
 assert.equal(resolveConversationChoice('第一篇',[],[]),'第一篇')
})
test('general followups retain filters, executed effects and prior route as data',()=>{
 const memory=JSON.stringify({state:'completed',startPath:'/articles?tag=Java',endPath:'/articles/thread',completed:[{type:'browse_articles',tag:'Java',category:'后端',page:'2'},{type:'open_article',slug:'thread'}]})
 const h=conversationHistory([{role:'assistant',text:'完成',action:true,memory},{role:'user',text:'换一个，保留筛选条件'}])
 assert.match(h[0].content,/browse_articles/);assert.match(h[0].content,/后端/);assert.match(h[0].content,/startPath/)
 assert.equal(h[1].content,'换一个，保留筛选条件')
 assert.equal(resolveConversationChoice('换一个',[],[]),'换一个')
})
test('long answers keep beginning and ending references instead of dropping the whole turn',()=>{
 const h=conversationHistory([{role:'assistant',text:'方案一：PG '+ '解释'.repeat(1300)+' 方案二：ES'},{role:'user',text:'后者的缺点呢'}])
 assert.match(h[0].content,/方案一：PG/);assert.match(h[0].content,/方案二：ES/)
 assert.ok(h[0].content.length<=2000)
})
test('former/latter in a technical discussion is left to semantic interpretation, not opened as a citation',()=>{
 const msgs=[{role:'assistant',text:'PG 与 ES 各有特点',candidates:[{slug:'pg',title:'PG'},{slug:'es',title:'ES'}]}]
 assert.equal(resolveConversationChoice('前者',msgs,[]),'前者')
})
