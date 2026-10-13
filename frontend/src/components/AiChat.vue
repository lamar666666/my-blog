<script setup lang="ts">
import { ref, nextTick, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Bot, X, SendHorizonal, LoaderCircle } from '@lucide/vue'
import { request } from '../api'
interface Related { slug:string; title:string }
interface Msg { role:'user'|'assistant'; text:string; related?:Related[] }
const route = useRoute()
const open = ref(false), pending = ref(false), input = ref('')
const msgs = ref<Msg[]>([{role:'assistant',text:'你好，我是孤岛的站内助手。可以问我关于本站文章、全栈开发或 AI 应用的问题。'}])
const list = ref<HTMLElement>()
interface ChatResponse { reply:string; related:Related[] }
async function send() {
  const text = input.value.trim()
  if (!text || pending.value) return
  msgs.value.push({role:'user',text}); input.value=''; pending.value=true
  try {
    const res = await request<ChatResponse>('/ai/chat',{method:'POST',body:JSON.stringify({message:text})})
    msgs.value.push({role:'assistant',text:res.reply,related:res.related})
  } catch (e) { msgs.value.push({role:'assistant',text:(e as Error).message}) }
  finally { pending.value=false }
}
watch(() => msgs.value.length, async () => { await nextTick(); list.value?.scrollTo({top:list.value.scrollHeight}) })
watch(open, async v => { if (v) { await nextTick(); list.value?.scrollTo({top:list.value.scrollHeight}) } })
</script>
<template>
  <div v-if="!route.path.startsWith('/admin')" class="ai-chat">
    <Transition name="chat">
      <section v-if="open" class="ai-panel panel" role="dialog" aria-label="AI 问答">
        <header class="section-line"><div><h3>孤岛助手</h3><p class="muted">问文章、问技术，聊 AI 应用</p></div><button class="icon-button" aria-label="关闭对话" @click="open=false"><X :size="19"/></button></header>
        <div ref="list" class="ai-msgs">
          <div v-for="(m,i) in msgs" :key="i" class="ai-msg" :class="m.role">
            <p>{{ m.text }}</p>
            <div v-if="m.related?.length" class="ai-related">
              <RouterLink v-for="r in m.related" :key="r.slug" :to="'/articles/'+r.slug" @click="open=false">{{ r.title }}</RouterLink>
            </div>
          </div>
          <div v-if="pending" class="ai-msg assistant"><p class="ai-typing"><LoaderCircle :size="15" class="spin"/>思考中</p></div>
        </div>
        <form class="ai-input" @submit.prevent="send">
          <input v-model="input" maxlength="300" placeholder="输入问题，回车发送" :disabled="pending">
          <button type="submit" class="icon-button" aria-label="发送" :disabled="pending||!input.trim()"><SendHorizonal :size="18"/></button>
        </form>
      </section>
    </Transition>
    <button class="ai-fab" :aria-label="open?'关闭 AI 助手':'打开 AI 助手'" @click="open=!open"><X v-if="open" :size="22"/><Bot v-else :size="23"/></button>
  </div>
</template>
