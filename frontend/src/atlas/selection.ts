import { pickArticles } from './select.ts'
import type { AtlasArticle } from './types.ts'
export function selectAtlasArticles(articles:AtlasArticle[],max:number,slug?:string):AtlasArticle[] {
  const selected=pickArticles(articles,max)
  if(!slug)return selected
  const target=articles.find(a=>a.slug===slug)
  if(!target)throw Error('岛图文章不存在')
  if(selected.some(a=>a.slug===slug))return selected
  return [...selected.slice(0,Math.max(0,max-1)),target]
}
