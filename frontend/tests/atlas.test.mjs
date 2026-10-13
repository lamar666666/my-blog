import test from 'node:test'
import assert from 'node:assert/strict'
import { pickArticles, autoMaxMarkers } from '../src/atlas/select.ts'
import { buildAtlas } from '../src/atlas/layout.ts'

const make = (slug, opts = {}) => ({ slug, title: slug, category: 'vue', ...opts })

test('pickArticles keeps every article when under the cap', () => {
  const list = [make('a'), make('b'), make('c')]
  assert.equal(pickArticles(list, 10).length, 3)
})

test('pickArticles caps output and represents every category', () => {
  const articles = []
  for (let i = 0; i < 40; i++) articles.push(make(`vue-${i}`, { views: i }))
  for (let i = 0; i < 8; i++) articles.push(make(`redis-${i}`, { category: 'redis', views: i }))
  for (let i = 0; i < 5; i++) articles.push(make(`docker-${i}`, { category: 'docker' }))
  const picked = pickArticles(articles, 12)
  assert.equal(picked.length, 12)
  const cats = new Set(picked.map(a => a.category))
  assert.ok(cats.has('vue') && cats.has('redis') && cats.has('docker'))
})

test('featured and high-view articles outrank the tail within a category', () => {
  const articles = [make('new-but-cold', { views: 0 })]
  for (let i = 0; i < 40; i++) articles.push(make(`hot-${i}`, { views: 100 + i }))
  const picked = pickArticles(articles, 8)
  assert.ok(picked.every(a => (a.views || 0) >= 100))
  const featured = pickArticles([make('pin', { featured: true, views: 0 }), ...articles.slice(1)], 8)
  assert.ok(featured.some(a => a.slug === 'pin'))
})

test('autoMaxMarkers scales down for narrow and coarse screens', () => {
  assert.equal(autoMaxMarkers(1200, false), 24)
  assert.equal(autoMaxMarkers(700, false), 16)
  assert.equal(autoMaxMarkers(400, false), 10)
  assert.equal(autoMaxMarkers(1200, true), 12)
})

test('buildAtlas assigns categories to terrain and keeps markers in bounds', () => {
  const articles = [
    make('v1', { category: 'Vue' }), make('v2', { category: 'Vue' }),
    make('s1', { category: 'Spring' }), make('r1', { category: 'Redis' }),
    make('d1', { category: 'Docker' }), make('m1', { category: 'MySQL' })
  ]
  const atlas = buildAtlas(articles, 24)
  assert.equal(atlas.markers.length, 6)
  assert.equal(atlas.categories.length, 5)
  const terrains = new Set(atlas.categories.map(c => c.terrain))
  assert.equal(terrains.size, 5)
  const byCat = Object.fromEntries(atlas.categories.map(c => [c.key, c.terrain]))
  assert.equal(byCat['Vue'], 'forest')
  assert.equal(byCat['Docker'], 'dock')
  assert.equal(byCat['MySQL'], 'mine')
  for (const m of atlas.markers) {
    assert.ok(m.x > 0 && m.x < 1 && m.y > 0 && m.y < 1)
    assert.ok(atlas.categories.some(c => c.key === m.category.key))
  }
})

test('marker positions are deterministic for the same input', () => {
  const articles = [make('a'), make('b'), make('c', { category: 'redis' }), make('d', { category: 'docker' })]
  const a = buildAtlas(articles, 24), b = buildAtlas(articles, 24)
  assert.deepEqual(a.markers.map(m => [m.article.slug, m.x, m.y]), b.markers.map(m => [m.article.slug, m.x, m.y]))
})

test('hiddenCount reports articles left off the island', () => {
  const articles = Array.from({ length: 60 }, (_, i) => make(`a-${i}`, { views: i }))
  const atlas = buildAtlas(articles, 24)
  assert.equal(atlas.markers.length, 24)
  assert.equal(atlas.hiddenCount, 36)
})
