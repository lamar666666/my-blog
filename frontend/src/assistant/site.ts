import type { Action } from './actions.ts'
export function ensureActive(signal:AbortSignal) { if(signal.aborted)throw Error('操作已停止') }
export async function waitFor<T>(get:()=>T|null,signal:AbortSignal,timeout=8000):Promise<T> {
  const started=Date.now()
  while(true) {
    ensureActive(signal)
    const value=get();if(value!==null)return value
    if(Date.now()-started>=timeout)throw Error('等待页面加载超时，请确认当前页面后重试')
    await new Promise<void>((resolve,reject)=>{
      const cancel=()=>{clearTimeout(timer);reject(Error('操作已停止'))}
      const timer=setTimeout(()=>{signal.removeEventListener('abort',cancel);resolve()},Math.min(80,timeout))
      signal.addEventListener('abort',cancel,{once:true})
    })
  }
}
const normalize=(s:string)=>s.trim().replace(/\s+/g,' ').toLocaleLowerCase()
export function chooseHeading<T extends {textContent:string|null;id:string}>(headings:T[],text:string):T|null {
  const needle=normalize(text)
  const valid=headings.filter(h=>/^section-\d+$/.test(h.id))
  const exact=valid.filter(h=>normalize(h.textContent||'')===needle)
  if(exact.length===1)return exact[0]!
  if(exact.length>1)return null
  const partial=valid.filter(h=>normalize(h.textContent||'').includes(needle))
  return partial.length===1?partial[0]!:null
}
export class NavigationCheckpoint {
  private committed=new WeakMap<object,string>()
  commit(action:object,path:string) { this.committed.set(action,path) }
  verify(action:object,path:string) {
    const target=this.committed.get(action)
    if(!target)return false
    if(target!==path)throw Error('暂停后页面已改变，请重新发起操作')
    return true
  }
}

export class HeadingContext {
  private articles=new WeakMap<object,string|null>()
  bind(actions:Action[],initial:string|null) {
    let article=initial
    for(const action of actions) {
      if(action.type==='open_article')article=action.slug
      else if(action.type==='search')article=null
      else if(action.type==='locate_heading')this.articles.set(action,article)
    }
  }
  verify(action:object,slug:string) {
    const expected=this.articles.get(action)
    if(!expected)throw Error('请先打开一篇文章，再定位章节')
    if(expected!==slug)throw Error('暂停后文章已改变，请重新发起操作')
    return expected
  }
}
