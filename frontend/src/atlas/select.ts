import type { AtlasArticle } from './types.ts'

export function autoMaxMarkers(width: number, coarse: boolean): number {
  const max = width < 560 ? 10 : width < 900 ? 16 : 24
  return coarse ? Math.min(max, 12) : max
}

export function pickArticles(articles: AtlasArticle[], max: number): AtlasArticle[] {
  if (articles.length <= max) return [...articles]
  const groups = new Map<string, AtlasArticle[]>()
  for (const a of articles) {
    const key = a.category || ''
    const list = groups.get(key) || []
    list.push(a)
    groups.set(key, list)
  }
  const queues = [...groups.values()].map(list => [...list].sort(rank))
  const picked: AtlasArticle[] = []
  while (picked.length < max && queues.some(q => q.length)) {
    for (const q of queues) {
      const next = q.shift()
      if (next) picked.push(next)
      if (picked.length >= max) break
    }
  }
  return picked
}

function rank(a: AtlasArticle, b: AtlasArticle): number {
  if (!!b.featured !== !!a.featured) return b.featured ? 1 : -1
  const dv = (b.views || 0) - (a.views || 0)
  if (dv) return dv
  return dateScore(b.publishedAt) - dateScore(a.publishedAt)
}
function dateScore(value: string | null | undefined): number {
  const t = value ? Date.parse(value) : 0
  return Number.isNaN(t) ? 0 : t
}
