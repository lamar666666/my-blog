import { request, postStream, ApiError } from '../api.ts'
import { SseParser } from './sse.ts'
import type { PageContext } from './site.ts'
import type {TaskGoal} from './task-progress.ts'
import { uuid } from '../uuid.ts'

export function ownsRunControls(message:{action?:boolean},active:object|undefined,state:string):boolean {
  return message===active&&message.action===true&&['planning','running','paused'].includes(state)
}
export function confirmedPause(state:Pick<GraphSession,'runId'|'status'>,runId:string):boolean {
  return state.runId===runId&&state.status==='PAUSED'
}
export function canNotifyConfirmation(current:{runId:string|undefined;generation:number;state:string;pausePending:boolean;stopPending:boolean},captured:{runId:string;generation:number}):boolean{
  return current.runId===captured.runId&&current.generation===captured.generation&&!current.pausePending&&!current.stopPending&&['planning','running'].includes(current.state)
}
export function canApplyRestore(expected:string,current:string|undefined,generation:number,currentGeneration:number):boolean{
  return expected===current&&generation===currentGeneration
}
export async function recoverSession(existing:string|undefined,load:(id:string)=>Promise<{id:string}>,create:()=>Promise<string>):Promise<string>{
  if(existing)try{return (await load(existing)).id}catch(error){if(!(error instanceof ApiError)||error.status!==404)throw error}
  return create()
}

// Wire protocol for /api/ai/graph — the server owns the plan/dispatch loop;
// the browser claims commands, executes them, and posts receipts back.
export interface GraphObservation { page:PageContext; candidates:{slug:string;title:string}[]; headings:string[]; theme:string|null }
export interface GraphCommand { id:string; action:Record<string,string>;goalId?:string|null }
export interface GraphSession {
  id:string; runId:string|null; status:string; node:string; message:string; goal:string; mode:string
  steps:number; decisions:number; retries:number
  command:GraphCommand|null; options:{label:string;send:string}[]; sources:unknown[]; results:unknown[]
  messages?:{role:'user'|'assistant';content:string}[]
  taskGoals?:TaskGoal[]
}
export interface PendingReceipt {runId:string;commandId:string;success:boolean;error:string|null;observation:GraphObservation}
export function keepRun(current:string|undefined,finished:string,status:string|undefined):string|undefined {
  return current===finished&&status&&isTerminal(status)?undefined:current
}
export function confirmedStop(state:Pick<GraphSession,'runId'|'status'>,runId:string):boolean {
  return state.runId===runId&&isTerminal(state.status)
}
const RECEIPT_KEY='island-graph-receipt'
export function saveReceipt(session:string,value:PendingReceipt) {try{sessionStorage.setItem(RECEIPT_KEY,JSON.stringify({session,...value}))}catch{}}
export function savedReceipt(session:string,runId:string):PendingReceipt|undefined {
  try {const value=JSON.parse(sessionStorage.getItem(RECEIPT_KEY)||'null');if(value?.session===session&&value.runId===runId&&typeof value.commandId==='string'&&typeof value.success==='boolean'&&value.observation?.page)return value}catch{}
}
export function clearReceipt() {try{sessionStorage.removeItem(RECEIPT_KEY)}catch{}}
export interface GraphEvent { event:string; data:string }

const SESSION_KEY='island-graph-session'

export function storedSession():string|undefined { try { return sessionStorage.getItem(SESSION_KEY)??undefined } catch { return undefined } }
export function storeSession(id:string|undefined) { try { id?sessionStorage.setItem(SESSION_KEY,id):sessionStorage.removeItem(SESSION_KEY) } catch {} }

export function createSession(signal?:AbortSignal):Promise<GraphSession> { return request('/ai/graph/sessions',{method:'POST',body:'{}',signal}) }
export function getSession(id:string,signal?:AbortSignal):Promise<GraphSession> { return request('/ai/graph/sessions/'+id,{signal}) }
export function deleteSession(id:string,signal?:AbortSignal) { return request('/ai/graph/sessions/'+id+'/delete',{method:'POST',body:'{}',signal}) }
export function startRun(id:string,runId:string,message:string,mode:string,observation:GraphObservation,signal?:AbortSignal):Promise<GraphSession> {
  return request('/ai/graph/sessions/'+id+'/start',{method:'POST',body:JSON.stringify({runId,message,mode,observation}),signal})
}
export function claim(id:string,runId:string,commandId:string,signal?:AbortSignal):Promise<GraphSession> {
  return request('/ai/graph/sessions/'+id+'/claim',{method:'POST',body:JSON.stringify({runId,commandId}),signal})
}
export function receipt(id:string,runId:string,commandId:string,success:boolean,error:string|null,observation:GraphObservation,signal?:AbortSignal):Promise<GraphSession> {
  return request('/ai/graph/sessions/'+id+'/receipt',{method:'POST',body:JSON.stringify({runId,commandId,success,error,observation}),signal})
}
export function control(id:string,runId:string,operation:'pause'|'resume'|'stop'|'wait',observation?:GraphObservation,signal?:AbortSignal):Promise<GraphSession> {
  return request('/ai/graph/sessions/'+id+'/control',{method:'POST',body:JSON.stringify({runId,operation,observation}),signal})
}
export async function streamAnswer(id:string,runId:string,signal:AbortSignal,onEvent:(e:GraphEvent)=>void):Promise<void> {
  const stream=await postStream('/ai/graph/sessions/'+id+'/stream',{runId},signal)
  const reader=stream.getReader(),decoder=new TextDecoder(),parser=new SseParser(onEvent)
  try {
    while(!signal.aborted){
      const {done,value}=await reader.read()
      if(done){parser.feed(decoder.decode());break}
      parser.feed(decoder.decode(value,{stream:true}))
    }
  } finally { reader.releaseLock() }
}

export function newRunId():string { return uuid() }
export function isTerminal(status:string):boolean { return ['IDLE','CLARIFY','COMPLETED','STOPPED','FAILED'].includes(status) }
