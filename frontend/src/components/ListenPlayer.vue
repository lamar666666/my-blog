<script setup lang="ts">
import { ref, computed, watch, onUnmounted } from 'vue'
import { Headphones, Play, Pause, Square } from '@lucide/vue'
import { requestBlob } from '../api'

interface Block { pi: number; text: string; heading?: boolean }
const props = defineProps<{ title: string; summary?: string; blocks: Block[] }>()
const emit = defineEmits<{ (e: 'block', pi: number): void; (e: 'stop'): void }>()

const VOICES = [
  { id: 'baidu-female', label: '小美 · 清甜女声（推荐）' },
  { id: 'zh-CN-XiaoxiaoNeural', label: '晓晓 · 神经女声（首次较慢）' },
  { id: 'zh-CN-YunxiNeural', label: '云希 · 神经男声（首次较慢）' },
]
const RATES = [0.9, 1, 1.25]
const voice = ref('baidu-female')
try {
  const saved = localStorage.getItem('island-tts-voice-v2')
  if (saved && VOICES.some(v => v.id === saved)) voice.value = saved
} catch { /* 隐私模式忽略 */ }
const playing = ref(false), paused = ref(false), loading = ref(false), current = ref(-1), rate = ref(1), message = ref('')
const queue = computed(() => {
  const list: { text: string; pi: number; label: string }[] = []
  list.push({ text: props.title, pi: -1, label: '标题' })
  if (props.summary) list.push({ text: '摘要：' + props.summary, pi: -1, label: '摘要' })
  for (const b of props.blocks) {
    const text = b.text.trim()
    if (!text) continue
    list.push({ text, pi: b.pi, label: b.heading ? text.slice(0, 22) : '' })
  }
  return list
})
const chapters = computed(() => queue.value.map((item, index) => ({ index, label: item.label })).filter(c => c.label))

let audio: HTMLAudioElement | null = null
let token = 0
const cache = new Map<string, Promise<string>>()
function ttsUrl(text: string, voiceId: string): Promise<string> {
  const key = voiceId + '\n' + text
  let pending = cache.get(key)
  if (!pending) {
    pending = requestBlob('/tts', { method: 'POST', body: JSON.stringify({ text, voice: voiceId }) })
      .then(blob => URL.createObjectURL(blob))
      .catch(error => { cache.delete(key); throw error })
    cache.set(key, pending)
  }
  return pending
}
function releaseAudio() {
  if (!audio) return
  audio.onended = null
  audio.onerror = null
  try { audio.pause() } catch { /* 忽略 */ }
  audio.src = ''
  audio = null
}
async function playAt(index: number) {
  if (index < 0 || index >= queue.value.length) { finish(); return }
  const mine = ++token
  releaseAudio()
  current.value = index
  loading.value = true
  playing.value = true
  paused.value = false
  message.value = ''
  try {
    const item = queue.value[index]
    const urlPromise = ttsUrl(item.text, voice.value)
    void urlPromise.then(() => prefetchFrom(index + 1)).catch(() => {})
    const url = await urlPromise
    if (mine !== token) return
    const el = new Audio(url)
    audio = el
    el.playbackRate = rate.value
    el.onended = () => { if (mine === token) { if (index + 1 < queue.value.length) playAt(index + 1); else finish() } }
    el.onerror = () => { if (mine === token) { loading.value = false; playing.value = false; message.value = '这段语音播放失败了，请重试' } }
    await el.play()
    if (mine !== token) { el.pause(); return }
    loading.value = false
  } catch {
    if (mine !== token) return
    loading.value = false; playing.value = false; paused.value = false
    message.value = '语音生成失败，请稍后再试'
  }
}
function toggle() {
  if (loading.value && !audio) return
  if (playing.value && !paused.value) { audio?.pause(); paused.value = true }
  else if (playing.value && paused.value) { void audio?.play().catch(() => {}); paused.value = false }
  else void playAt(current.value >= 0 ? current.value : 0)
}
function finish() {
  releaseAudio()
  playing.value = false; paused.value = false; loading.value = false; current.value = -1
  emit('stop')
}
function stop() {
  token++
  finish()
}
function setRate(value: number) {
  rate.value = value
  if (audio) audio.playbackRate = value
}
function onVoice(event: Event) {
  const next = (event.target as HTMLSelectElement).value
  if (!VOICES.some(v => v.id === next)) return
  voice.value = next
  try { localStorage.setItem('island-tts-voice-v2', next) } catch { /* 忽略 */ }
  if (playing.value || loading.value) void playAt(current.value >= 0 ? current.value : 0)
}
function onChapter(event: Event) { void playAt(Number((event.target as HTMLSelectElement).value)) }
/** 顺序预取后续两段：TTS 服务串行合成，先保证当前段，再提前备好后文。 */
function prefetchFrom(start: number) {
  let chain: Promise<unknown> = Promise.resolve()
  for (let k = start; k < Math.min(start + 2, queue.value.length); k++) {
    const item = queue.value[k]
    chain = chain.then(() => ttsUrl(item.text, voice.value)).catch(() => {})
  }
}
function prefetch() {
  let chain: Promise<unknown> = Promise.resolve()
  for (let k = 0; k < Math.min(2, queue.value.length); k++) {
    const item = queue.value[k]
    chain = chain.then(() => ttsUrl(item.text, voice.value)).catch(() => {})
  }
}
watch(current, index => {
  const item = index >= 0 ? queue.value[index] : undefined
  if (item && item.pi >= 0) emit('block', item.pi)
})
onUnmounted(() => {
  token++
  releaseAudio()
  for (const pending of cache.values()) pending.then(url => URL.revokeObjectURL(url)).catch(() => {})
  cache.clear()
})
</script>

<template>
  <div class="listen-bar" :class="{ on: playing }" @pointerenter.once="prefetch">
    <div class="listen-main">
      <button class="listen-play" :disabled="loading" :aria-label="playing && !paused ? '暂停朗读' : '开始朗读'" :title="playing && !paused ? '暂停朗读' : '听文章'" @click="toggle">
        <Pause v-if="playing && !paused" :size="15" />
        <Play v-else :size="15" />
      </button>
      <div class="listen-info">
        <b><Headphones :size="13" /> 听文章 <small>语音朗读</small></b>
        <span>{{ message || (loading ? '正在生成语音…' : playing ? (paused ? '已暂停 · 第 ' + (current + 1) + ' / ' + queue.length + ' 段' : '朗读中 · 第 ' + (current + 1) + ' / ' + queue.length + ' 段') : '逐段跟随高亮，可选择声音和语速') }}</span>
      </div>
      <div class="listen-tools">
        <select class="listen-chapter listen-voice" aria-label="朗读声音" :value="voice" @change="onVoice">
          <option v-for="v in VOICES" :key="v.id" :value="v.id">{{ v.label }}</option>
        </select>
        <select v-if="chapters.length" class="listen-chapter" aria-label="跳转章节" :value="current" @change="onChapter">
          <option :value="-1" disabled>跳到章节…</option>
          <option v-for="c in chapters" :key="c.index" :value="c.index">{{ c.label }}</option>
        </select>
        <div class="listen-rates" role="group" aria-label="语速">
          <button v-for="r in RATES" :key="r" type="button" :class="{ on: rate === r }" @click="setRate(r)">{{ r }}x</button>
        </div>
        <button v-if="playing || loading" class="listen-stop" type="button" aria-label="停止朗读" title="停止朗读" @click="stop"><Square :size="12" /></button>
      </div>
    </div>
  </div>
</template>
