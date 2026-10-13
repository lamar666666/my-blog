<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { MessageCircle, Send, CornerDownRight } from '@lucide/vue'
import { request, dateLabel } from '../api'
import type { ArticleComment } from '../api'
const props = defineProps<{ slug:string }>()
const list = ref<ArticleComment[]>([]), loading = ref(true), error = ref('')
const nickname = ref(''), content = ref(''), busy = ref(false), notice = ref('')
const replyTo = ref<ArticleComment|null>(null)
try { nickname.value = localStorage.getItem('island-nickname') || '' } catch { }
const count = () => list.value.reduce((n,c) => n + 1 + (c.replies?.length||0), 0)
async function load() { loading.value = true; error.value = ''; try { list.value = await request<ArticleComment[]>('/articles/'+props.slug+'/comments') } catch(e){ error.value = (e as Error).message } finally { loading.value = false } }
async function submit() {
  const body = content.value.trim()
  if (!nickname.value.trim() || !body || busy.value) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    await request('/articles/'+props.slug+'/comments', { method:'POST', body:JSON.stringify({ nickname:nickname.value.trim(), content:body, parentId:replyTo.value?.id||null }) })
    try { localStorage.setItem('island-nickname', nickname.value.trim()) } catch { }
    content.value = ''; replyTo.value = null; notice.value = '评论已发布'
    await load()
  } catch(e) { error.value = (e as Error).message } finally { busy.value = false }
}
onMounted(load)
</script>
<template>
  <section class="comments">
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
      <form class="comment-form panel" @submit.prevent="submit">
        <p v-if="replyTo" class="replying">回复 <b>@{{ replyTo.nickname }}</b>：{{ replyTo.content.slice(0,40) }} <button type="button" class="ctx-clear" @click="replyTo=null">×</button></p>
        <div class="comment-fields"><input v-model="nickname" maxlength="30" required placeholder="昵称"><textarea v-model="content" maxlength="500" rows="3" required placeholder="友善交流，支持回复盖楼"></textarea></div>
        <p v-if="error" class="error-banner" role="alert">{{ error }}</p>
        <p v-else-if="notice" class="success-banner" role="status">{{ notice }}</p>
        <div class="comment-actions"><span class="muted"><MessageCircle :size="13"/> 评论会自动进行内容审核</span><button class="button primary compact" :disabled="busy||!nickname.trim()||!content.trim()"><Send :size="14"/>{{ busy?'发布中…':'发布评论' }}</button></div>
      </form>
    </template>
  </section>
</template>
