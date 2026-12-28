<script setup lang="ts">
import { ref, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { MapPin, Eye, Clock3, X } from '@lucide/vue'
import { useTheme } from '../stores/theme'
import { dateLabel } from '../api'
import { buildAtlas } from '../atlas/layout'
import { autoMaxMarkers } from '../atlas/select'
import { paintScene } from '../atlas/scene'
import { selectAtlasArticles } from '../atlas/selection'
import { registerCapability } from '../assistant/public-capabilities'
import { ensureActive } from '../assistant/site'
import { request } from '../api'
import type { Article } from '../api'
import type { AtlasArticle, Marker, Terrain } from '../atlas/types'

interface GraphEdge { source: string; target: string; weight: number; reason: string }
interface GraphNode { slug: string; title: string; category: string }
interface GraphRoute { title: string; slugs: string[] }
interface AtlasGraph { nodes: GraphNode[]; edges: GraphEdge[]; routes: GraphRoute[] }
const props = defineProps<{ articles: AtlasArticle[]; total?: number; graph?: AtlasGraph }>()

const TERRAIN_NAMES: Record<Terrain, string> = {
  forest: '林间空地', village: '村落', lighthouse: '灯塔', dock: '码头',
  observatory: '天文台', mine: '矿洞', meadow: '草甸', reef: '礁岸'
}

const wrap = ref<HTMLElement>(), canvas = ref<HTMLCanvasElement>(), drawer = ref<HTMLElement>()
const width = ref(1100), filter = ref<string | null>(null), open = ref<Marker | null>(null), tipFor = ref<Marker | null>(null)
const theme = useTheme()
const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches
const coarse = matchMedia('(pointer: coarse)').matches

const selectedArticle=ref<AtlasArticle|null>(null)
const atlas = computed(() => {
  const max=autoMaxMarkers(width.value,coarse)
  const articles=selectedArticle.value&&!props.articles.some(a=>a.slug===selectedArticle.value?.slug)?[...props.articles,selectedArticle.value]:props.articles
  return buildAtlas(selectAtlasArticles(articles,max,selectedArticle.value?.slug),max)
})
const visible = computed(() => atlas.value.markers.filter(m => !filter.value || m.category.key === filter.value))
const hidden = computed(() => (props.total ?? props.articles.length) - atlas.value.markers.length)
const mobile = computed(() => width.value <= 800)
const height = computed(() => Math.round(Math.min(Math.max(width.value * .6, 300), 640)))
const activeRoute = ref<GraphRoute | null>(null)
const visited = ref<Set<string>>(new Set())
try {
  const saved = JSON.parse(localStorage.getItem('island-visited') || '[]')
  if (Array.isArray(saved)) visited.value = new Set(saved.filter(s => typeof s === 'string'))
} catch { /* 本地记录损坏时忽略 */ }
function markVisited(slug: string) {
  if (visited.value.has(slug)) return
  visited.value = new Set([...visited.value, slug])
  try { localStorage.setItem('island-visited', JSON.stringify([...visited.value])) } catch { /* 忽略 */ }
}
const bridgeEdges = computed(() => {
  const markers = new Map(atlas.value.markers.map(m => [m.article.slug, m]))
  return (props.graph?.edges || []).filter(e => markers.has(e.source) && markers.has(e.target))
    .map(e => ({ a: markers.get(e.source)!, b: markers.get(e.target)!, weight: e.weight, reason: e.reason }))
})
const related = computed(() => {
  if (!open.value || !props.graph) return []
  const slug = open.value.article.slug
  return (props.graph.edges || []).filter(e => e.source === slug || e.target === slug).map(e => {
    const other = e.source === slug ? e.target : e.source
    const node = props.graph!.nodes.find(n => n.slug === other)
    return node ? { slug: node.slug, title: node.title, reason: e.reason } : null
  }).filter((r): r is { slug: string; title: string; reason: string } => !!r)
})
function randomRoam() {
  const pool = visible.value.length ? visible.value : atlas.value.markers
  if (!pool.length) return
  const pick = pool[Math.floor(Math.random() * pool.length)]
  open.value = pick
  markVisited(pick.article.slug)
}
function startRoute(route: GraphRoute) {
  activeRoute.value = activeRoute.value?.title === route.title ? null : route
  if (activeRoute.value) filter.value = null
}

let ctx: CanvasRenderingContext2D | null = null, raf = 0, onScreen = true
const start = performance.now()
function paint() {
  if (!ctx) return
  const seconds = (performance.now() - start) / 1000
  paintScene(ctx, width.value, height.value, theme.dark, seconds)
  drawBridges(seconds)
}
function drawBridges(seconds: number) {
  if (!ctx || !bridgeEdges.value.length) return
  const w = width.value, h = height.value
  ctx.save()
  ctx.setLineDash([5, 9])
  ctx.lineDashOffset = -seconds * 10
  for (const edge of bridgeEdges.value) {
    const x1 = edge.a.x * w, y1 = edge.a.y * h, x2 = edge.b.x * w, y2 = edge.b.y * h
    const mx = (x1 + x2) / 2, my = (y1 + y2) / 2
    const dx = x2 - x1, dy = y2 - y1, len = Math.max(1, Math.hypot(dx, dy))
    const bend = Math.min(46, len * 0.18) * (edge.weight >= 0.6 ? 1 : -0.8)
    const cx = mx - dy / len * bend, cy = my + dx / len * bend
    ctx.beginPath()
    ctx.moveTo(x1, y1)
    ctx.quadraticCurveTo(cx, cy, x2, y2)
    ctx.lineWidth = 0.8 + edge.weight * 1.3
    ctx.strokeStyle = theme.dark
      ? `rgba(180, 230, 170, ${0.18 + edge.weight * 0.28})`
      : `rgba(58, 104, 78, ${0.16 + edge.weight * 0.24})`
    ctx.stroke()
  }
  ctx.restore()
}
function loop() { paint(); if (!reduced) raf = requestAnimationFrame(loop) }
function resize() {
  if (!wrap.value || !canvas.value) return
  width.value = wrap.value.clientWidth
  const dpr = devicePixelRatio || 1
  canvas.value.width = width.value * dpr
  canvas.value.height = height.value * dpr
  ctx?.setTransform(dpr, 0, 0, dpr, 0, 0)
  if (reduced) paint()
}

let ro: ResizeObserver | null = null, io: IntersectionObserver | null = null
let releaseCapability:(()=>void)|undefined,active=true
onMounted(() => {
  ctx = canvas.value!.getContext('2d')
  resize()
  ro = new ResizeObserver(resize); ro.observe(wrap.value!)
  io = new IntersectionObserver(([e]) => {
    onScreen = e.isIntersecting
    if (onScreen && !raf && !reduced) raf = requestAnimationFrame(loop)
    if (!onScreen && raf) { cancelAnimationFrame(raf); raf = 0 }
  }); io.observe(wrap.value!)
  if (!reduced) raf = requestAnimationFrame(loop); else paint()
  releaseCapability=registerCapability('atlas',async(payload,signal)=>{
    ensureActive(signal)
    if(!active||!payload.slug||!/^[a-zA-Z0-9-]{1,160}$/.test(payload.slug))throw Error('岛图目标无效')
    const article=await request<Article>('/articles/'+encodeURIComponent(payload.slug),{signal})
    ensureActive(signal)
    if(!active||!article.published||article.slug!==payload.slug)throw Error('文章不存在或未发布')
    selectedArticle.value=article;filter.value=null
    await nextTick();ensureActive(signal)
    const marker=atlas.value.markers.find(m=>m.article.slug===payload.slug)
    if(!marker)throw Error('岛图未能显示目标文章')
    open.value=marker;tipFor.value=null
    await nextTick();ensureActive(signal)
    if(!active||!wrap.value?.isConnected||open.value?.article.slug!==payload.slug)throw Error('岛图选择已失效')
    wrap.value.scrollIntoView({block:'center',behavior:reduced?'instant':'smooth'})
  })
})
onUnmounted(() => { active=false;releaseCapability?.();cancelAnimationFrame(raf); raf = 0; ro?.disconnect(); io?.disconnect() })
watch(() => theme.dark, () => { if (reduced) paint() })
watch(open, async m => { if (m) { await nextTick(); drawer.value?.focus() } })
watch(() => atlas.value.markers, () => { tipFor.value = null })
watch(filter, () => { open.value = null; tipFor.value = null })

function tipStyle(m: Marker) {
  const w = width.value, hgt = height.value
  const left = Math.min(Math.max(m.x * w + 14, 8), Math.max(w - 244, 8))
  const top = Math.max(m.y * hgt - 78, 8)
  return { left: left + 'px', top: top + 'px' }
}
function keydown(e: KeyboardEvent) { if (e.key === 'Escape') open.value = null }
onMounted(() => window.addEventListener('keydown', keydown))
onUnmounted(() => window.removeEventListener('keydown', keydown))
</script>

<template>
  <div class="atlas" :data-assistant-atlas-selection="open?.article.slug">
    <div v-if="atlas.categories.length > 1" class="atlas-chips" role="group" aria-label="按地貌筛选">
      <button class="atlas-chip" :class="{ active: !filter }" @click="filter = null">全岛</button>
      <button v-for="c in atlas.categories" :key="c.key" class="atlas-chip" :class="{ active: filter === c.key }" @click="filter = filter === c.key ? null : c.key">
        <span class="sw" :style="{ background: c.color }"></span>{{ TERRAIN_NAMES[c.terrain] }} · {{ c.label }}
      </button>
    </div>
    <div class="atlas-toolbar">
      <div v-if="graph?.routes?.length" class="atlas-routes">
        <span class="eyebrow">阅读路线</span>
        <button v-for="r in graph.routes" :key="r.title" type="button" class="atlas-route-btn" :class="{ active: activeRoute?.title === r.title }" @click="startRoute(r)">
          {{ r.title }} <small>{{ r.slugs.length }} 篇</small>
        </button>
      </div>
      <button type="button" class="atlas-roam" title="随机挑一座岛登上去" @click="randomRoam">随便逛逛</button>
    </div>
    <div v-if="activeRoute" class="atlas-route-bar">
      <b>{{ activeRoute.title }}</b>
      <div class="atlas-route-steps">
        <RouterLink v-for="(slug, i) in activeRoute.slugs" :key="slug" :to="'/articles/' + slug" :class="{ done: visited.has(slug) }" :title="'第 ' + (i + 1) + ' 站'">{{ i + 1 }}</RouterLink>
      </div>
      <button type="button" class="atlas-route-end" @click="activeRoute = null">收起</button>
    </div>
    <div ref="wrap" class="atlas-wrap" :class="{ night: theme.dark }" @click.self="open = null">
      <canvas ref="canvas" :style="{ height: height + 'px' }" aria-hidden="true" @click="open = null"></canvas>
      <div class="atlas-markers" @click.self="open = null">
        <button v-for="(m, i) in visible" :key="m.article.slug" class="atlas-marker" :class="{ dim: filter && filter !== m.category.key, visited: visited.has(m.article.slug) }"
          :style="{ left: m.x * 100 + '%', top: m.y * 100 + '%', animationDelay: reduced ? '0s' : .3 + i * .06 + 's' }"
          :aria-label="m.article.title" :tabindex="filter && filter !== m.category.key ? -1 : 0"
          @mouseenter="!coarse && (tipFor = m)" @mouseleave="tipFor = null"
          @focus="tipFor = m" @blur="tipFor = null"
          @click.stop="open = m; tipFor = null; markVisited(m.article.slug)">
          <span class="pin-float" :style="{ animationDelay: (i * .4 % 2.8) + 's' }"><span class="pin" :style="{ background: m.category.color }"></span></span>
        </button>
      </div>
      <div v-if="tipFor" class="atlas-tip" :style="tipStyle(tipFor)" role="tooltip">
        <span class="t-cat">{{ tipFor.category.label }} · {{ TERRAIN_NAMES[tipFor.category.terrain] }}</span>
        <b>{{ tipFor.article.title }}</b>
      </div>
      <Transition name="atlas-drawer">
        <aside v-if="open && !mobile" ref="drawer" class="atlas-drawer" role="dialog" tabindex="-1" :aria-label="open.article.title">
          <button class="icon-button atlas-close" aria-label="关闭" @click="open = null"><X :size="18" /></button>
          <img v-if="open.article.cover" :src="open.article.cover" :alt="open.article.title" class="d-cover">
          <span class="t-cat"><span class="sw" :style="{ background: open.category.color }"></span>{{ open.category.label }} · {{ TERRAIN_NAMES[open.category.terrain] }}</span>
          <h3>{{ open.article.title }}</h3>
          <p v-if="open.article.excerpt" class="d-excerpt">{{ open.article.excerpt }}</p>
          <div class="d-meta">
            <span><Clock3 :size="12" /> {{ open.article.readingMinutes ? open.article.readingMinutes + ' 分钟' : dateLabel(open.article.publishedAt ?? null) }}</span>
            <span v-if="open.article.views"><Eye :size="12" /> {{ open.article.views }} 次阅读</span>
          </div>
          <div v-if="related.length" class="d-related">
            <span class="t-cat">知识群岛 · 相连的岛</span>
            <RouterLink v-for="r in related" :key="r.slug" class="d-related-link" :to="'/articles/' + r.slug">
              <b>{{ r.title }}</b><small>{{ r.reason }}</small>
            </RouterLink>
          </div>
          <RouterLink class="d-link" :to="'/articles/' + open.article.slug">登岛阅读 <MapPin :size="15" /></RouterLink>
        </aside>
      </Transition>
    </div>
    <Transition name="atlas-sheet">
      <aside v-if="open && mobile" ref="drawer" class="atlas-panel panel" role="dialog" tabindex="-1" :aria-label="open.article.title">
        <button class="icon-button atlas-close" aria-label="关闭" @click="open = null"><X :size="18" /></button>
        <img v-if="open.article.cover" :src="open.article.cover" :alt="open.article.title" class="d-cover">
        <span class="t-cat"><span class="sw" :style="{ background: open.category.color }"></span>{{ open.category.label }} · {{ TERRAIN_NAMES[open.category.terrain] }}</span>
        <h3>{{ open.article.title }}</h3>
        <p v-if="open.article.excerpt" class="d-excerpt">{{ open.article.excerpt }}</p>
        <div class="d-meta">
          <span><Clock3 :size="12" /> {{ open.article.readingMinutes ? open.article.readingMinutes + ' 分钟' : dateLabel(open.article.publishedAt ?? null) }}</span>
          <span v-if="open.article.views"><Eye :size="12" /> {{ open.article.views }} 次阅读</span>
        </div>
        <div v-if="related.length" class="d-related">
          <span class="t-cat">知识群岛 · 相连的岛</span>
          <RouterLink v-for="r in related" :key="r.slug" class="d-related-link" :to="'/articles/' + r.slug">
            <b>{{ r.title }}</b><small>{{ r.reason }}</small>
          </RouterLink>
        </div>
        <RouterLink class="button primary d-link-mobile" :to="'/articles/' + open.article.slug">登岛阅读 <MapPin :size="15" /></RouterLink>
      </aside>
    </Transition>
    <div class="atlas-legend">
      <span class="muted">{{ filter ? `${visible.length} / ${atlas.markers.length}` : atlas.markers.length }} 个地标上岛</span>
      <RouterLink v-if="hidden > 0" class="muted atlas-more" to="/articles">另有 {{ hidden }} 篇收录在文章列表 →</RouterLink>
    </div>
  </div>
</template>

<style scoped>
.atlas-chips{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:16px}
.atlas-chip{display:inline-flex;align-items:center;gap:7px;border:1px solid var(--line);background:var(--surface);
  color:var(--muted);border-radius:25px;padding:8px 15px;font-size:12px;transition:border-color .2s,color .2s,background .2s}
.atlas-chip:hover{border-color:var(--green)}
.atlas-chip.active{background:var(--subtle);border-color:var(--green);color:var(--green);font-weight:600}
.sw{width:9px;height:9px;border-radius:3px;display:inline-block;flex-shrink:0}
.atlas-wrap{position:relative;border-radius:18px;overflow:hidden;border:1px solid var(--line);
  background:linear-gradient(180deg,#c9ecf0,#8fc9d4);box-shadow:var(--shadow);transition:background .4s}
.atlas-wrap.night{background:linear-gradient(180deg,#0d1b2e,#12283d)}
.atlas-wrap canvas{display:block;width:100%}
.atlas-markers{position:absolute;inset:0}
.atlas-marker{position:absolute;transform:translate(-50%,-50%);border:0;background:none;padding:10px;cursor:pointer;
  animation:atlas-pop .45s cubic-bezier(.34,1.56,.64,1) backwards}
.atlas-marker .pin{display:block;width:15px;height:15px;border-radius:50% 50% 50% 3px;transform:rotate(-45deg);
  border:2.5px solid rgba(255,255,255,.92);box-shadow:0 2px 8px rgba(0,0,0,.3);transition:transform .18s}
.atlas-marker:hover .pin,.atlas-marker:focus-visible .pin{transform:rotate(-45deg) scale(1.3)}
.atlas-marker.dim{opacity:.15;pointer-events:none}
.atlas-marker:focus-visible{outline:3px solid #95bc46;outline-offset:2px;border-radius:10px}
.pin-float{display:block;animation:pin-bob 2.8s ease-in-out infinite}
.atlas-drawer:focus{outline:none}
.d-cover{width:100%;height:112px;object-fit:cover;border-radius:10px}
.atlas-tip{position:absolute;z-index:20;pointer-events:none;background:color-mix(in srgb,var(--surface) 88%,transparent);
  backdrop-filter:blur(10px);border:1px solid var(--line);border-radius:12px;padding:9px 13px;max-width:230px;
  box-shadow:var(--shadow);animation:atlas-tip .15s ease}
.t-cat{display:inline-flex;align-items:center;gap:6px;font-size:10px;letter-spacing:1px;color:var(--muted)}
.atlas-tip b{display:block;font-size:13px;font-weight:600;margin-top:3px;line-height:1.45;color:var(--text)}
.atlas-drawer{position:absolute;top:16px;right:16px;bottom:16px;width:290px;z-index:30;
  background:color-mix(in srgb,var(--surface) 90%,transparent);backdrop-filter:blur(14px);
  border:1px solid var(--line);border-radius:16px;padding:22px;display:flex;flex-direction:column;gap:13px;
  box-shadow:-10px 0 34px -14px rgba(0,0,0,.3);overflow-y:auto;overscroll-behavior:contain}
.atlas-close{position:absolute;top:12px;right:12px}
.atlas-drawer h3{font-family:var(--serif);font-size:19px;line-height:1.4;margin:0;padding-right:30px}
.d-excerpt{font-size:12.5px;line-height:1.85;color:var(--muted);margin:0;
  display:-webkit-box;-webkit-line-clamp:4;-webkit-box-orient:vertical;overflow:hidden}
.d-meta{display:flex;gap:14px;flex-wrap:wrap;font-size:11px;color:var(--muted);
  border-top:1px dashed var(--line);padding-top:12px}
.d-meta span{display:inline-flex;align-items:center;gap:5px}
.d-link{margin-top:auto;display:inline-flex;align-items:center;gap:8px;color:var(--green);font-weight:600;font-size:13px}
.d-link:hover{gap:12px}.d-link{transition:gap .2s}
.atlas-legend{display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;padding:13px 4px 0;font-size:11.5px}
.atlas-more:hover{color:var(--green)}
.atlas-toolbar{display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;margin:0 0 12px}
.atlas-routes{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.atlas-route-btn{border:1px solid var(--line);background:var(--surface);color:var(--muted);border-radius:20px;padding:6px 12px;font-size:12px;cursor:pointer}
.atlas-route-btn.active{border-color:var(--green);color:var(--green);background:var(--subtle)}
.atlas-route-btn small{opacity:.6}
.atlas-roam{border:1px dashed var(--line);background:transparent;color:var(--muted);border-radius:20px;padding:6px 14px;font-size:12px;cursor:pointer}
.atlas-roam:hover{color:var(--green);border-color:var(--green)}
.atlas-route-bar{display:flex;align-items:center;gap:12px;padding:10px 14px;border:1px solid var(--line);border-radius:14px;background:var(--surface);margin-bottom:12px;font-size:12px}
.atlas-route-steps{display:flex;gap:6px}
.atlas-route-steps a{width:24px;height:24px;border-radius:50%;display:grid;place-items:center;border:1px solid var(--line);color:var(--muted);font-size:11px;text-decoration:none}
.atlas-route-steps a.done{background:var(--green);color:#fff;border-color:var(--green)}
.atlas-route-end{margin-left:auto;border:0;background:none;color:var(--muted);cursor:pointer;font-size:11px}
.atlas-marker.visited .pin{box-shadow:0 0 0 3px color-mix(in srgb,var(--green) 35%,transparent),0 2px 8px rgba(0,0,0,.3)}
.d-related{display:flex;flex-direction:column;gap:6px;border-top:1px dashed var(--line);padding-top:10px}
.d-related-link{display:flex;flex-direction:column;gap:2px;text-decoration:none;color:var(--text);font-size:12px;line-height:1.4}
.d-related-link b{font-weight:600;font-size:12.5px}
.d-related-link small{color:var(--muted);font-size:10.5px}
.d-related-link:hover b{color:var(--green)}
.atlas-drawer-enter-active{transition:transform .32s cubic-bezier(.32,.72,.24,1),opacity .25s}
.atlas-drawer-leave-active{transition:transform .2s ease-in,opacity .18s}
.atlas-drawer-enter-from,.atlas-drawer-leave-to{transform:translateX(30px);opacity:0}
.atlas-panel{position:relative;margin-top:14px;padding:22px;display:flex;flex-direction:column;gap:12px}
.atlas-panel h3{font-family:var(--serif);font-size:21px;line-height:1.45;margin:0;padding-right:34px}
.atlas-panel .d-excerpt{-webkit-line-clamp:3}
.atlas-panel .d-cover{height:130px}
.d-link-mobile{align-self:stretch;justify-content:center;margin-top:4px}
.atlas-sheet-enter-active{transition:transform .3s cubic-bezier(.32,.72,.24,1),opacity .25s}
.atlas-sheet-leave-active{transition:transform .18s ease-in,opacity .18s}
.atlas-sheet-enter-from,.atlas-sheet-leave-to{transform:translateY(18px);opacity:0}
@keyframes atlas-pop{from{transform:translate(-50%,-50%) scale(0);opacity:0}}
@keyframes pin-bob{0%,100%{transform:translateY(0)}50%{transform:translateY(-3.5px)}}
@keyframes atlas-tip{from{opacity:0;transform:translateY(5px)}}
@media(max-width:800px){
  .atlas-chips{flex-wrap:nowrap;overflow-x:auto;padding-bottom:6px;scrollbar-width:none;
    mask-image:linear-gradient(90deg,#000 0 calc(100% - 34px),transparent);-webkit-mask-image:linear-gradient(90deg,#000 0 calc(100% - 34px),transparent)}
  .atlas-chips::-webkit-scrollbar{display:none}
  .atlas-chip{flex-shrink:0;padding:7px 13px;font-size:11.5px}
}
@media(prefers-reduced-motion:reduce){.atlas-marker{animation:none}}
</style>
