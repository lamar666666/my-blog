type Handler=(payload:Record<string,string>,signal:AbortSignal)=>Promise<void>
const handlers=new Map<string,Handler>()
export function registerCapability(key:string,handler:Handler) {
  handlers.set(key,handler)
  return ()=>{if(handlers.get(key)===handler)handlers.delete(key)}
}
export const hasCapability=(key:string)=>handlers.has(key)
export async function invokeCapability(key:string,payload:Record<string,string>,signal:AbortSignal) {
  if(signal.aborted)throw Error('操作已停止')
  const handler=handlers.get(key)
  if(!handler)throw Error('当前页面尚未准备好')
  await handler(payload,signal)
  if(signal.aborted)throw Error('操作已停止')
}
interface CommentIdentity { id:number }
export function requireCommentGesture(trusted:boolean,confirmed:boolean,prepared:boolean) {
  if(!trusted)throw Error('请手动点击发布评论')
  if(prepared&&!confirmed)throw Error('请检查内容后点击「确认发布」')
}
export function validateCommentDraft(payload:Record<string,string>,comments:CommentIdentity[]) {
  const content=payload.content?.trim()
  if(!content||content.length>500)throw Error('评论内容须为 1–500 字')
  const nickname=payload.nickname===undefined?undefined:payload.nickname.trim()
  if(nickname!==undefined&&(!nickname||nickname.length>30))throw Error('昵称须为 1–30 字')
  let parentId:number|null=null
  if(payload.parentId!==undefined) {
    if(!/^[1-9]\d{0,14}$/.test(payload.parentId))throw Error('回复目标无效')
    parentId=Number(payload.parentId)
    if(!Number.isSafeInteger(parentId)||!comments.some(c=>c.id===parentId))throw Error('没有找到当前文章中的回复目标')
  }
  return {content,nickname,parentId}
}
