import { CATEGORY_COLORS } from './palette.ts'
import { pickArticles } from './select.ts'
import type { AtlasArticle, AtlasCategory, AtlasData, Marker, Terrain } from './types.ts'

interface Zone { x: number; y: number; rx: number; ry: number }

const ZONES: Record<Terrain, Zone> = {
  observatory: { x: .53, y: .235, rx: .065, ry: .045 },
  mine: { x: .635, y: .385, rx: .05, ry: .045 },
  lighthouse: { x: .82, y: .50, rx: .055, ry: .075 },
  dock: { x: .70, y: .775, rx: .10, ry: .055 },
  village: { x: .49, y: .60, rx: .09, ry: .085 },
  forest: { x: .24, y: .52, rx: .10, ry: .13 },
  meadow: { x: .36, y: .70, rx: .07, ry: .06 },
  reef: { x: .14, y: .72, rx: .055, ry: .045 }
}
const TERRAIN_ORDER: Terrain[] = ['forest', 'village', 'observatory', 'lighthouse', 'dock', 'mine', 'meadow', 'reef']

const HINTS: [RegExp, Terrain][] = [
  [/vue|react|前端|css|ui|组件/i, 'forest'],
  [/spring|java|后端|api|服务/i, 'village'],
  [/ai|架构|架构|assistant|智能/i, 'observatory'],
  [/redis|缓存|cache/i, 'lighthouse'],
  [/docker|部署|devops|运维|compose|nginx|k8s/i, 'dock'],
  [/mysql|sql|数据|db|存储/i, 'mine']
]

export function buildAtlas(articles: AtlasArticle[], max: number): AtlasData {
  const picked = pickArticles(articles, max)
  const categories = assignCategories(picked)
  const byKey = new Map(categories.map(c => [c.key, c]))
  const markers = placeMarkers(picked.map(a => ({ article: a, category: byKey.get(a.category || '')! })))
  return { markers, categories, hiddenCount: articles.length - picked.length }
}

function assignCategories(articles: AtlasArticle[]): AtlasCategory[] {
  const counts = new Map<string, number>()
  for (const a of articles) counts.set(a.category || '', (counts.get(a.category || '') || 0) + 1)
  const keys = [...counts.keys()].sort((a, b) => counts.get(b)! - counts.get(a)!)
  const used = new Set<Terrain>()
  let fallback = 0
  return keys.map((key, i) => {
    const hinted = HINTS.find(([re]) => re.test(key))?.[1]
    let terrain = hinted && !used.has(hinted) ? hinted : undefined
    if (!terrain) {
      while (used.has(TERRAIN_ORDER[fallback % TERRAIN_ORDER.length])) fallback++
      terrain = TERRAIN_ORDER[fallback++ % TERRAIN_ORDER.length]
    }
    used.add(terrain)
    return { key, label: key || '其他', color: CATEGORY_COLORS[i % CATEGORY_COLORS.length], terrain }
  })
}

function placeMarkers(input: Omit<Marker, 'x' | 'y'>[]): Marker[] {
  const placed: { x: number; y: number }[] = []
  return input.map(item => {
    const zone = ZONES[item.category.terrain]
    const rand = seeded(item.article.slug)
    let x = zone.x, y = zone.y
    for (let i = 0; i < 24; i++) {
      const angle = rand() * Math.PI * 2
      const r = Math.sqrt(rand())
      const cx = zone.x + Math.cos(angle) * zone.rx * r
      const cy = zone.y + Math.sin(angle) * zone.ry * r
      if (placed.every(p => dist(p.x, p.y, cx, cy) > .048)) { x = cx; y = cy; break }
    }
    placed.push({ x, y })
    return { ...item, x, y }
  })
}

function dist(ax: number, ay: number, bx: number, by: number): number {
  const dx = (ax - bx) * 1.67, dy = ay - by
  return Math.sqrt(dx * dx + dy * dy)
}

function seeded(text: string): () => number {
  let h = 2166136261
  for (const ch of text) { h ^= ch.codePointAt(0) || 0; h = Math.imul(h, 16777619) }
  return () => { h = Math.imul(h ^ (h >>> 15), 2246822519); h ^= h >>> 13; return (h >>> 0) / 4294967296 }
}
