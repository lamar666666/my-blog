import test from 'node:test'
import assert from 'node:assert/strict'
import { selectAtlasArticles } from '../src/atlas/selection.ts'
test('explicit selection remains represented when normal marker budget hides it',()=>{
  const articles=Array.from({length:30},(_,i)=>({slug:'article-'+i,category:'AI',featured:i===0,publishedAt:null}))
  const selected=selectAtlasArticles(articles,10,'article-29')
  assert.equal(selected.length,10)
  assert.equal(selected.filter(a=>a.slug==='article-29').length,1)
  assert.equal(new Set(selected.map(a=>a.slug)).size,10)
  assert.equal(articles[29].featured,false)
})
test('selection of an absent article fails rather than marking a different one',()=>{
  assert.throws(()=>selectAtlasArticles([{slug:'a',category:'AI'}],1,'unknown'),/不存在/)
})
