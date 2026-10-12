import test from 'node:test'
import assert from 'node:assert/strict'
import { tiltFromPoint } from '../src/motion/geometry.ts'

const rect = { left: 100, top: 50, width: 200, height: 100 }
test('pointer at the center keeps the card level', () => {
  const result = tiltFromPoint({ x: 200, y: 100 }, rect)
  assert.equal(result.rotateX, 0)
  assert.equal(result.rotateY, 0)
  assert.equal(result.glowX, 50)
  assert.equal(result.glowY, 50)
})
test('pointer outside the card cannot produce extreme tilt or glow coordinates', () => {
  const result = tiltFromPoint({ x: 10000, y: -10000 }, rect)
  assert.equal(result.rotateX, 3)
  assert.equal(result.rotateY, 3)
  assert.equal(result.glowX, 100)
  assert.equal(result.glowY, 0)
})
test('collapsed or invalid geometry produces a safe neutral card', () => {
  for (const invalid of [{...rect,width:0},{...rect,height:-1},{...rect,left:NaN}]) {
    assert.deepEqual(tiltFromPoint({x:120,y:80},invalid), {rotateX:0,rotateY:0,glowX:50,glowY:50})
  }
})
