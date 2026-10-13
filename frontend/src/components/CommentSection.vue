<script setup lang="ts">
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import { MessageCircle, Send, CornerDownRight } from '@lucide/vue'
import { request, dateLabel } from '../api'
import type { ArticleComment } from '../api'
import { registerCapability, validateCommentDraft, requireCommentGesture } from '../assistant/public-capabilities'
import { ensureActive, waitFor } from '../assistant/site'
const props = defineProps<{ slug:string }>()
const list = ref<ArticleComment[]>([]), loading = ref(true), error = ref('')
const nickname = ref(''), content = ref(''), busy = ref(false), notice = ref('')
const replyTo = ref<ArticleComment|null>(null)
const section=ref<HTMLElement>(),prepared=ref(false)
let active=true,releaseCapability:(()=>void)|undefined
try { nickname.value = localStorage.getItem('island-nickname') || '' } catch { }
const count = () => list.value.reduce((n,c) => n + 1 + (c.replies?.length||0), 0)
async function load() { loading.value = true; error.value = ''; try { list.value = await request<ArticleComment[]>('/articles/'+props.slug+'/comments') } catch(e){ error.value = (e as Error).message } finally { loading.value = false } }
async function submit(confirmed=false,event?:Event) {
  try{requireCommentGesture(event?.isTrusted===true,confirmed,prepared.value)}catch(e){error.value=(e as Error).message;return}
  const body = content.value.trim()
  if (!nickname.value.trim() || !body || busy.value) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    await request('/articles/'+props.slug+'/comments', { method:'POST', body:JSON.stringify({ nickname:nickname.value.trim(), content:body, parentId:replyTo.value?.id||null }) })
    try { localStorage.setItem('island-nickname', nickname.value.trim()) } catch { }
    content.value = ''; replyTo.value = null; prepared.value=false; notice.value = '评论已发布'
    await load()
  } catch(e) { error.value = (e as Error).message } finally { busy.value = false }
}
function confirmPublish(event:MouseEvent){submit(true,event)}
function discardDraft(){content.value='';replyTo.value=null;prepared.value=false;notice.value='草稿已丢弃';error.value=''}
onMounted(()=>{
  releaseCapability=registerCapability('comments:'+props.slug,async(payload,signal)=>{
    ensureActive(signal)
    if(!active||payload.slug!==props.slug)throw Error('当前文章已改变')
    await waitFor(()=>!loading.value?true:null,signal)
    ensureActive(signal)
    if(error.value)throw Error('评论加载失败，请重试')
    if(busy.value)throw Error('评论正在发布，请稍后操作')
    if(payload.operation==='prepare'){
      const draft=validateCommentDraft(payload,list.value)
      content.value=draft.content
      if(draft.nickname!==undefined)nickname.value=draft.nickname
      replyTo.value=draft.parentId===null?null:list.value.find(c=>c.id===draft.parentId)??null
      prepared.value=true;error.value='';notice.value='草稿已填写，尚未发布。'
    }else if(payload.operation!=='show')throw Error('不支持的评论操作')
    await nextTick();ensureActive(signal)
    if(!active||!section.value?.isConnected)throw Error('评论区域已失效')
    section.value.scrollIntoView({block:'center',behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'})
  })
  load()
})
onUnmounted(()=>{active=false;releaseCapability?.()})
</script>
<template>
  <section ref="section" class="comments" :data-assistant-comments="!loading?props.slug:undefined" style="scroll-margin-top:110px">
    <div class="section-heading"><h2>评论 <span v-if="count()" class="muted count">{{ count() }}</span></h2><div class="heading-rule"></div></div>
    <div v-if="loading" class="skeleton comment-skeleton"></div>
    <template v-else>
      <div v-if="!list.length" class="comment-empty muted">还没有评论，来说两句。</div>
      <div v-for="c in list" :key="c.id" class="comment">
        <div class="comment-head"><span class="comment-avatar">{{ c.nickname.slice(0,1).toUpperCase() }}</span><b>{{ c.nickname }}</b><span class="muted">{{ dateLabel(c.createdAt) }}</span></div>
        <p class="comment-body">{{ c.content }}</p>
        <button class="reply-link" type="button" @click="replyTo=c"><CornerDownRight :size="13"/>回复</button>
        <div v-for="r in c.replies" :key="r.id" class="comment reply">
          <div class="comment-head"><span class="comment-avatar">{{ r.nickname.slice(0,1).toUpperCase() }}</span><b>{{ r.nickname }}</b><span v-if="r.parentNickname&&r.parentNickname!==c.nickname" class="muted">回复 @{{ r.parentNickname }}</span><span class="muted">{{ dateLabel(r.createdAt) }}</span></div>
          <p class="comment-body">{{ r.content }}</p>
          <button class="reply-link" type="button" @click="replyTo=c"><CornerDownRight :size="13"/>回复</button>
        </div>
      </div>
      <form class="comment-form panel" @submit.prevent>
        <div v-if="prepared" class="assistant-comment-preview" role="status">
          <strong>评论草稿 · 尚未发布</strong>
          <p>{{ nickname.trim()||'请填写昵称' }}<span v-if="replyTo"> · 回复 @{{ replyTo.nickname }}</span></p>
          <p class="draft-text">{{ content }}</p>
          <small>可以修改下方内容，确认后再发布。</small>
          <button type="button" class="ctx-clear" @click="discardDraft">丢弃草稿</button>
        </div>
        <p v-if="replyTo" class="replying">回复 <b>@{{ replyTo.nickname }}</b>：{{ replyTo.content.slice(0,40) }} <button type="button" class="ctx-clear" @click="replyTo=null">×</button></p>
        <div class="comment-fields"><input v-model="nickname" maxlength="30" required placeholder="昵称"><textarea v-model="content" maxlength="500" rows="3" required placeholder="友善交流，支持回复盖楼"></textarea></div>
        <p v-if="error" class="error-banner" role="alert">{{ error }}</p>
        <p v-else-if="notice" class="success-banner" role="status">{{ notice }}</p>
        <div class="comment-actions"><span class="muted"><MessageCircle :size="13"/> 评论会自动进行内容审核</span><button v-if="prepared" type="button" class="button primary compact" :disabled="busy||!nickname.trim()||!content.trim()" @click="confirmPublish"><Send :size="14"/>{{ busy?'发布中…':'确认发布' }}</button><button v-else type="button" class="button primary compact" :disabled="busy||!nickname.trim()||!content.trim()" @click="submit(false,$event)"><Send :size="14"/>{{ busy?'发布中…':'发布评论' }}</button></div>
      </form>
    </template>
  </section>
</template>
<style scoped>
.assistant-comment-preview{border:1px solid var(--line);background:var(--subtle);border-radius:10px;padding:16px;margin-bottom:16px;font-size:13px;line-height:1.7}.assistant-comment-preview p{margin:8px 0}.draft-text{white-space:pre-wrap;overflow-wrap:anywhere}.assistant-comment-preview small{color:var(--muted)}
</style>
