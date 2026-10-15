import test from 'node:test'
import assert from 'node:assert/strict'
import {taskGoals,goalSummary} from '../src/assistant/task-progress.ts'
import {validateTurn} from '../src/assistant/actions.ts'

test('plan proposals contain tool goals only, never receipt statuses or hidden effects',()=>{
 const turn={intent:'actions',actions:[{type:'search',query:'Vue'}],message:'',subgoals:[{title:'搜索 Vue',tool:'search'},{title:'打开第一篇',tool:'open_article'}]}
 assert.deepEqual(validateTurn(turn).subgoals,turn.subgoals)
 for(const invalid of [{...turn,intent:'answer',actions:[]},{...turn,actions:[]},{...turn,subgoals:[]},{...turn,subgoals:[{title:'删除',tool:'delete_all'}]},{...turn,subgoals:[{title:'完成',tool:'search',status:'COMPLETED'}]}])assert.throws(()=>validateTurn(invalid))
})

test('goal progress preserves pending and failed steps instead of counting them as completed',()=>{
 const goals=taskGoals([{id:'g1',title:'搜索文章',tool:'search',status:'COMPLETED'},{id:'g2',title:'打开文章',tool:'open_article',status:'FAILED',error:'页面不存在'},{id:'g3',title:'定位小节',tool:'locate_heading',status:'PENDING'}])
 assert.deepEqual(goalSummary(goals),{completed:1,total:3,failed:1})
 assert.equal(goals[1].error,'页面不存在');assert.equal(goals[2].status,'PENDING')
})
test('duplicate goals, unknown statuses and model-only proposals are not rendered as receipts',()=>{
 const good={id:'g1',title:'搜索 Vue',tool:'search',status:'RUNNING'}
 assert.equal(taskGoals([good,good,{...good,id:'g2',status:'DONE'},{...good,id:'g3',tool:'delete_all'},{title:'已完成'}]).length,1)
 assert.deepEqual(taskGoals(null),[])
 assert.equal(taskGoals(Array.from({length:10},(_,i)=>({...good,id:'g'+i}))).length,6)
})
