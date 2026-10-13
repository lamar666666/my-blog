<script setup lang="ts">
import { ref, nextTick, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Bot, X, SendHorizonal, LoaderCircle, Trash2, BookOpen } from '@lucide/vue'
import { postStream } from '../api'
import { renderMarkdown } from '../markdown'
import { useChat } from '../stores/chat'
interface Related { slug:string; title:string }
interface Msg { role:'user'|'assistant'; text:string; related?:Related[] }
const route = useRoute()
const chat = useChat()
const pending = ref(false), input = ref('')
const greeting: Msg = {role:'assistant',text:'你好，我是孤岛的站内助手。可以问我关于本站文章、全栈开发或 AI 应用的问题。'}
const msgs = ref<Msg[]>([{...greeting}])
const list = ref<HTMLElement>()
async function scrollDown(){await nextTick();list.value?.scrollTo({top:list.value.scrollHeight})}
async function send() {
  const text = input.value.trim()
  if (!text || pending.value) return
  msgs.value.push({role:'user',text}); input.value=''; pending.value=true
  const reply:Msg={role:'assistant',text:''}
  try {
    const history = msgs.value.slice(-10).map(m => ({role:m.role,content:m.text}))
    const stream = await postStream('/ai/chat/stream',{messages:history,article:chat.article||undefined})
    msgs.value.push(reply)
    const reader=stream.getReader(),decoder=new TextDecoder()
    let buffer='',event=''
    while(true){
      const {done,value}=await reader.read();if(done)break
      buffer+=decoder.decode(value,{stream:true})
      let cut
      while((cut=buffer.indexOf('\n\n'))>=0){
        const block=buffer.slice(0,cut);buffer=buffer.slice(cut+2)
        const dataLines:string[]=[]
        for(const line of block.split('\n')){
          if(line.startsWith('event:'))event=line.slice(6).trim()
          else if(line.startsWith('data:'))dataLines.push(line.slice(5))
        }
        const data=dataLines.join('\n')
        if(event==='meta'){try{reply.related=JSON.parse(data)}catch{}}
        else if(event==='error'){reply.text=data||'AI 服务暂时不可用'}
        else if(event!=='done'&&data){reply.text+=data;scrollDown()}
        event=''
      }
    }
    if(!reply.text)reply.text='这次没想好怎么回答，换个问法试试。'
  } catch (e) { reply.text=(e as Error).message; if(!msgs.value.includes(reply))msgs.value.push(reply) }
  finally { pending.value=false }
}
function reset() { msgs.value=[{...greeting}]; chat.clearArticle() }
function grow(e:Event) { const el=e.target as HTMLTextAreaElement; el.style.height='auto'; el.style.height=Math.min(el.scrollHeight,110)+'px' }
const html = (m:Msg) => renderMarkdown(m.text)
watch(() => msgs.value.length, async () => { await nextTick(); list.value?.scrollTo({top:list.value.scrollHeight}) })
watch(() => chat.open, async v => { if (v) { await nextTick(); list.value?.scrollTo({top:list.value.scrollHeight}) } })
watch(() => chat.article, slug => { if (slug) msgs.value.push({role:'assistant',text:`已加载《${chat.articleTitle}》作为上下文，可以直接问这篇文章里的问题。`}) })
</script>
<template>
  <div v-if="!route.path.startsWith('/admin')" class="ai-chat">
      <section v-if="chat.open" class="ai-panel panel" role="dialog" aria-label="AI 问答">
        <header class="section-line"><div><h3>孤岛助手</h3><p class="muted">问文章、问技术，聊 AI 应用</p></div><div class="ai-tools"><button class="icon-button" aria-label="清空对话" @click="reset"><Trash2 :size="17"/></button><button class="icon-button" aria-label="关闭对话" @click="chat.open=false"><X :size="19"/></button></div></header>
        <div v-if="chat.article" class="ai-context"><BookOpen :size="13"/><span>上下文：《{{ chat.articleTitle }}》</span><button class="ctx-clear" @click="chat.clearArticle">×</button></div>
        <div ref="list" class="ai-msgs">
          <div v-for="(m,i) in msgs" :key="i" class="ai-msg" :class="m.role">
            <div v-if="m.role==='assistant'" class="ai-md" v-html="html(m)"></div>
            <p v-else>{{ m.text }}</p>
            <div v-if="m.related?.length" class="ai-related">
              <RouterLink v-for="r in m.related" :key="r.slug" :to="'/articles/'+r.slug" @click="chat.open=false">{{ r.title }}</RouterLink>
            </div>
          </div>
          <div v-if="pending&&!msgs[msgs.length-1]?.text" class="ai-msg assistant"><p class="ai-typing"><LoaderCircle :size="15" class="spin"/>思考中</p></div>
        </div>
        <form class="ai-input" @submit.prevent="send">
          <textarea v-model="input" rows="1" maxlength="500" :placeholder="chat.article?'问这篇或问点别的':'输入问题，回车发送'" :disabled="pending" @keydown.enter.exact.prevent="send" @input="grow"></textarea>
          <button type="submit" class="icon-button" aria-label="发送" :disabled="pending||!input.trim()"><SendHorizonal :size="18"/></button>
        </form>
      </section>
    <button class="ai-fab" :aria-label="chat.open?'关闭 AI 助手':'打开 AI 助手'" @click="chat.open=!chat.open"><X v-if="chat.open" :size="22"/><Bot v-else :size="23"/></button>
  </div>
</template>
