import {TOOL_REGISTRY} from './actions.ts'
export interface TaskGoal {id:string;title:string;tool:string;status:'PENDING'|'RUNNING'|'COMPLETED'|'FAILED';error?:string|null}
export function taskGoals(value:unknown):TaskGoal[]{
  if(!Array.isArray(value))return []
  const seen=new Set<string>(),result:TaskGoal[]=[]
  for(const item of value){
    if(result.length>=6)break
    if(!item||typeof item!=='object'||typeof item.id!=='string'||!/^[a-zA-Z0-9_-]{1,80}$/.test(item.id)||seen.has(item.id)
      ||typeof item.title!=='string'||!item.title.trim()||item.title.length>160||typeof item.tool!=='string'||!Object.hasOwn(TOOL_REGISTRY,item.tool)
      ||!['PENDING','RUNNING','COMPLETED','FAILED'].includes(item.status))continue
    seen.add(item.id);result.push({id:item.id,title:item.title,tool:item.tool,status:item.status,error:typeof item.error==='string'?item.error.slice(0,300):null})
  }
  return result
}
export function goalSummary(goals:TaskGoal[]){return {completed:goals.filter(g=>g.status==='COMPLETED').length,total:goals.length,failed:goals.filter(g=>g.status==='FAILED').length}}
