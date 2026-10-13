export interface SseEvent { event:string; data:string }
/** Incremental SSE framing; tolerate CRLF split between network chunks. */
export class SseParser {
  private buffer=''
  private event=''
  private data:string[]=[]
  private emit:(event:SseEvent)=>void
  constructor(emit:(event:SseEvent)=>void) { this.emit=emit }
  feed(chunk:string) {
    this.buffer+=chunk
    let cut:number
    while((cut=this.buffer.indexOf('\n'))>=0) {
      const line=this.buffer.slice(0,cut).replace(/\r$/,''); this.buffer=this.buffer.slice(cut+1)
      if(!line) {
        if(this.data.length) this.emit({event:this.event,data:this.data.join('\n')})
        this.event=''; this.data=[]; continue
      }
      if(line.startsWith(':')) continue
      const colon=line.indexOf(':'); const field=colon<0?line:line.slice(0,colon)
      let value=colon<0?'':line.slice(colon+1); if(value.startsWith(' '))value=value.slice(1)
      if(field==='event')this.event=value
      else if(field==='data')this.data.push(value)
    }
  }
}
