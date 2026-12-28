<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted, nextTick, computed } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, ArrowUpRight, Clock3, Link2, Check, Bot, MessageSquare, X } from '@lucide/vue'
import { request, dateLabel, readingTime } from '../api'
import type { Article } from '../api'
import { renderMarkdown, renderMermaidBlocks, hydrateRunBlocks } from '../markdown'
import { copyText } from '../clipboard'
import { useChat } from '../stores/chat'
import ArticleCard from '../components/ArticleCard.vue'
import CommentSection from '../components/CommentSection.vue'
import ListenPlayer from '../components/ListenPlayer.vue'
import 'highlight.js/styles/github-dark.css'

interface Annotation { id: number; paragraphIndex: number; quote: string; note: string; nickname: string; createdAt: string }
interface SpeechBlock { pi: number; text: string; heading?: boolean }

const chat = useChat(), route = useRoute()
const article = ref<Article | null>(null), related = ref<Article[]>([]), error = ref(''), loading = ref(true)
const headings = ref<{ id: string; text: string; level: number }[]>([])
const body = ref<HTMLElement>(), progress = ref(0), copied = ref(false)
const annotations = ref<Annotation[]>([])
const speechBlocks = ref<SpeechBlock[]>([])
const selection = ref<{ x: number; y: number; pi: number; text: string } | null>(null)
const noteTarget = ref<{ pi: number; quote: string; x: number; y: number } | null>(null)
const noteDraft = ref(''), noteError = ref(''), noteBusy = ref(false)
const nickname = ref((typeof localStorage !== 'undefined' && localStorage.getItem('island-nickname')) || '')
const html = computed(() => renderMarkdown(article.value?.content || ''))
const noteTop = computed(() => noteTarget.value ? Math.max(8, Math.min(noteTarget.value.y + 46, window.innerHeight - 300)) : 0)
let sequence = 0

async function load() {
  const current = ++sequence
  loading.value = true
  error.value = ''
  closeSelection()
  noteTarget.value = null
  try {
    const slug = String(route.params.slug)
    const value = await request<Article>('/articles/' + encodeURIComponent(slug))
    if (current !== sequence) return
    article.value = value
    document.title = value.title + ' · lamar'
    loading.value = false
    await nextTick()
    const root = body.value
    if (root) {
      renderMermaidBlocks(root)
      hydrateRunBlocks(root)
      prepareParagraphs(root)
    }
    headings.value = Array.from(body.value?.querySelectorAll('h2,h3') || []).map((h, i) => {
      h.id = 'section-' + i
      return { id: h.id, text: h.textContent || '', level: Number(h.tagName[1]) }
    })
    void loadAnnotations()
    try { related.value = await request<Article[]>('/articles/' + encodeURIComponent(slug) + '/related') } catch { related.value = [] }
  } catch (e) {
    if (current === sequence) error.value = (e as Error).message
  } finally {
    if (current === sequence) loading.value = false
  }
}

/** 给正文顶层块编号（段落批注的锚点），同时整理出语音版要读的段落。 */
function prepareParagraphs(root: HTMLElement) {
  const blocks: SpeechBlock[] = []
  let index = 0
  for (const child of Array.from(root.children)) {
    if (!(child instanceof HTMLElement)) continue
    child.dataset.pi = String(index)
    // 语音版跳过代码块、表格和互动示例，也不去读运行按钮的文案。
    if (!child.matches('pre, table, .run-demo, .mermaid-diagram')) {
      const text = (child.textContent || '').replace(/\s+/g, ' ').trim()
      if (text) blocks.push({ pi: index, text, heading: child.tagName === 'H2' || child.tagName === 'H3' })
    }
    index++
  }
  speechBlocks.value = blocks
}

async function loadAnnotations() {
  if (!article.value) return
  try {
    annotations.value = await request<Annotation[]>('/articles/' + encodeURIComponent(article.value.slug) + '/annotations')
    await nextTick()
    decorateAnnotations()
  } catch { annotations.value = [] }
}

function markQuote(block: HTMLElement, quote: string) {
  const target = quote.trim()
  if (target.length < 2 || block.tagName === 'PRE' || block.classList.contains('run-demo')) return
  const walker = document.createTreeWalker(block, NodeFilter.SHOW_TEXT)
  let node: Node | null
  while ((node = walker.nextNode())) {
    const text = node.nodeValue || ''
    const at = text.indexOf(target)
    if (at < 0) continue
    try {
      const range = document.createRange()
      range.setStart(node, at)
      range.setEnd(node, at + target.length)
      const mark = document.createElement('mark')
      mark.className = 'ann-mark'
      range.surroundContents(mark)
    } catch { /* 跨节点的选区不标记 */ }
    break
  }
}

function decorateAnnotations() {
  const root = body.value
  if (!root) return
  root.querySelectorAll('mark.ann-mark').forEach(mark => mark.replaceWith(document.createTextNode(mark.textContent || '')))
  root.querySelectorAll<HTMLElement>('[data-pi]').forEach(el => el.classList.remove('has-ann'))
  root.normalize()
  for (const ann of annotations.value) {
    const block = root.querySelector<HTMLElement>('[data-pi="' + ann.paragraphIndex + '"]')
    if (!block) continue
    block.classList.add('has-ann')
    if (ann.quote) markQuote(block, ann.quote)
  }
}

function gotoParagraph(pi: number) {
  const block = body.value?.querySelector<HTMLElement>('[data-pi="' + pi + '"]')
  block?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

function closeSelection() { selection.value = null }

function onSelectionEnd() {
  const root = body.value
  const sel = window.getSelection()
  if (!root || !sel || sel.isCollapsed || sel.rangeCount === 0) { selection.value = null; return }
  const range = sel.getRangeAt(0)
  const text = sel.toString().replace(/\s+/g, ' ').trim()
  if (text.length < 2 || text.length > 300 || !root.contains(range.commonAncestorContainer)) { selection.value = null; return }
  const start = range.startContainer
  const element = start.nodeType === 1 ? (start as Element) : start.parentElement
  const block = element?.closest('[data-pi]') as HTMLElement | null
  if (!block || !root.contains(block)) { selection.value = null; return }
  const rect = range.getBoundingClientRect()
  selection.value = {
    x: Math.min(Math.max(rect.left + rect.width / 2, 140), window.innerWidth - 140),
    y: Math.max(rect.top - 46, 8),
    pi: Number(block.dataset.pi),
    text,
  }
}
function onDocumentMouseUp(event: MouseEvent) {
  if ((event.target as Element | null)?.closest?.('.sel-toolbar,.note-pop')) return
  onSelectionEnd()
}
function onDocumentTouchEnd(event: TouchEvent) {
  if ((event.target as Element | null)?.closest?.('.sel-toolbar,.note-pop')) return
  setTimeout(onSelectionEnd, 10)
}

function askAbout(kind: 'explain' | 'translate') {
  const picked = selection.value
  if (!picked || !article.value) return
  const title = article.value.title
  const prompt = kind === 'explain'
    ? '请结合上下文，解释下面这段内容（来自我的文章《' + title + '》）：\n\n> ' + picked.text + '\n\n请用简明中文说明它的含义、背景和这里的用意。'
    : '请把下面这段内容翻译成中文（若已经是中文则翻译成英文），只输出译文：\n\n> ' + picked.text
  closeSelection()
  window.getSelection()?.removeAllRanges()
  chat.ask(article.value.slug, title, prompt)
}

function openNote() {
  const picked = selection.value
  if (!picked) return
  noteError.value = ''
  noteDraft.value = ''
  noteTarget.value = { pi: picked.pi, quote: picked.text, x: picked.x, y: picked.y }
  closeSelection()
}

async function submitNote() {
  if (!article.value || !noteTarget.value) return
  const content = noteDraft.value.trim()
  const nick = nickname.value.trim()
  if (!nick) { noteError.value = '先写一个昵称，方便别人称呼你'; return }
  if (!content) { noteError.value = '批注内容不能为空'; return }
  noteBusy.value = true
  noteError.value = ''
  try {
    const saved = await request<Annotation>('/articles/' + encodeURIComponent(article.value.slug) + '/annotations', {
      method: 'POST',
      body: JSON.stringify({ nickname: nick, note: content, quote: noteTarget.value.quote, paragraphIndex: noteTarget.value.pi }),
    })
    try { localStorage.setItem('island-nickname', nick) } catch { /* 隐私模式忽略 */ }
    annotations.value = [...annotations.value, saved]
    noteTarget.value = null
    noteDraft.value = ''
    await nextTick()
    decorateAnnotations()
  } catch (e) {
    noteError.value = (e as Error).message
  } finally { noteBusy.value = false }
}

function onSpeakBlock(pi: number) {
  const root = body.value
  if (!root) return
  root.querySelectorAll('.tts-current').forEach(el => el.classList.remove('tts-current'))
  const block = root.querySelector<HTMLElement>('[data-pi="' + pi + '"]')
  if (!block) return
  block.classList.add('tts-current')
  block.scrollIntoView({ behavior: 'smooth', block: 'center' })
}
function clearSpeakHighlight() {
  body.value?.querySelectorAll('.tts-current').forEach(el => el.classList.remove('tts-current'))
}

function scroll() {
  const height = document.documentElement.scrollHeight - window.innerHeight
  progress.value = height > 0 ? Math.min(100, window.scrollY / height * 100) : 0
}
async function copy() {
  try { await copyText(location.href); copied.value = true; setTimeout(() => copied.value = false, 2000) }
  catch { error.value = '复制失败，请从地址栏复制链接' }
}
function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') { closeSelection(); noteTarget.value = null }
}

onMounted(() => {
  load()
  window.addEventListener('scroll', scroll, { passive: true })
  document.addEventListener('mouseup', onDocumentMouseUp)
  document.addEventListener('touchend', onDocumentTouchEnd)
  window.addEventListener('keydown', onKeydown)
})
watch(() => route.params.slug, load)
onUnmounted(() => {
  ++sequence
  window.removeEventListener('scroll', scroll)
  document.removeEventListener('mouseup', onDocumentMouseUp)
  document.removeEventListener('touchend', onDocumentTouchEnd)
  window.removeEventListener('keydown', onKeydown)
  document.title = 'lamar · 孤岛'
})
</script>

<template>
  <div class="reading-progress" :style="{ width: progress + '%' }"></div>
  <div class="shell page-view article-view">
    <RouterLink class="back-link" to="/articles"><ArrowLeft :size="16" />文章列表</RouterLink>
    <div v-if="loading" class="skeleton detail-skeleton"></div>
    <div v-else-if="error" class="notice panel">
      <h2>暂时无法打开这篇文章</h2>
      <p>{{ error }}</p>
      <button class="button secondary" @click="load">重试</button>
    </div>
    <template v-else-if="article">
      <header class="article-heading">
        <span class="category-dot">{{ article.category }}</span>
        <h1>{{ article.title }}</h1>
        <p>{{ article.excerpt }}</p>
        <div class="detail-meta">
          <span class="mini-avatar">i.</span><b>lamar</b>
          <span>{{ dateLabel(article.publishedAt) }}</span>
          <span><Clock3 :size="15" />{{ readingTime(article) }} 分钟阅读</span>
          <span v-if="article.views">阅读 {{ article.views }}</span>
          <button class="icon-button" :aria-label="copied ? '已复制' : '复制文章链接'" @click="copy">
            <Check v-if="copied" :size="18" /><Link2 v-else :size="18" />
          </button>
          <button class="ask-ai" @click="chat.launch(article.slug, article.title)"><Bot :size="15" />问 AI</button>
        </div>
      </header>
      <img v-if="article.cover" class="detail-cover" :src="article.cover" :alt="article.title" />
      <div v-if="article.aiSummary" class="tldr">
        <span class="eyebrow">AI 摘要</span>
        <p>{{ article.aiSummary }}</p>
      </div>
      <ListenPlayer v-if="speechBlocks.length" :title="article.title" :summary="article.aiSummary" :blocks="speechBlocks" @block="onSpeakBlock" @stop="clearSpeakHighlight" />
      <div class="reading-layout">
        <article>
          <div ref="body" class="prose" :data-assistant-article="article.slug" v-html="html"></div>
          <p v-if="!annotations.length" class="ann-tip">选中正文里的任意一句，可以让 AI 解释、翻译，或者留一句批注。</p>
          <div class="article-tags">
            <RouterLink v-for="tag in article.tags.split(',').filter(Boolean)" :key="tag" :to="{ path: '/articles', query: { q: tag } }"># {{ tag }}</RouterLink>
          </div>
        </article>
        <aside class="toc">
          <span class="eyebrow">本页目录</span>
          <h4>文章目录</h4>
          <a v-for="heading in headings" :key="heading.id" :href="'#' + heading.id" :class="{ sub: heading.level === 3 }">{{ heading.text }}</a>
          <RouterLink to="/articles">文章列表 <ArrowUpRight :size="15" /></RouterLink>
          <div v-if="annotations.length" class="ann-side">
            <span class="eyebrow">段落批注 · {{ annotations.length }}</span>
            <button v-for="a in annotations" :key="a.id" class="ann-item" type="button" @click="gotoParagraph(a.paragraphIndex)">
              <b>{{ a.nickname }}</b>
              <p>{{ a.note }}</p>
              <small v-if="a.quote">“{{ a.quote.slice(0, 36) }}{{ a.quote.length > 36 ? '…' : '' }}”</small>
            </button>
          </div>
        </aside>
      </div>
      <section v-if="related.length" class="related">
        <div class="section-heading"><h2>相关文章</h2><div class="heading-rule"></div></div>
        <div class="related-grid"><ArticleCard v-for="a in related" :key="a.id" :article="a" /></div>
      </section>
      <CommentSection :slug="article.slug" />
    </template>
  </div>

  <div v-if="selection" class="sel-toolbar" :style="{ left: selection.x + 'px', top: selection.y + 'px' }" @mousedown.prevent>
    <button type="button" @click="askAbout('explain')"><Bot :size="13" /> 解释</button>
    <button type="button" @click="askAbout('translate')">翻译</button>
    <button type="button" @click="openNote"><MessageSquare :size="13" /> 写批注</button>
  </div>
  <div v-if="noteTarget" class="note-pop" :style="{ left: noteTarget.x + 'px', top: noteTop + 'px' }" @mousedown.stop>
    <div class="note-pop-head">
      <span>给这一段留批注</span>
      <button type="button" aria-label="关闭批注" @click="noteTarget = null"><X :size="14" /></button>
    </div>
    <p v-if="noteTarget.quote" class="note-quote">“{{ noteTarget.quote.slice(0, 90) }}{{ noteTarget.quote.length > 90 ? '…' : '' }}”</p>
    <input v-model="nickname" maxlength="30" placeholder="昵称" aria-label="批注昵称" />
    <textarea v-model="noteDraft" maxlength="500" rows="3" placeholder="写下你的想法…" aria-label="批注内容"></textarea>
    <p v-if="noteError" class="note-error" role="alert">{{ noteError }}</p>
    <div class="note-actions">
      <span>{{ noteDraft.length }}/500</span>
      <button class="button primary compact" type="button" :disabled="noteBusy" @click="submitNote">{{ noteBusy ? '保存中…' : '发布批注' }}</button>
    </div>
  </div>
</template>
