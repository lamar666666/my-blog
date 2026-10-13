import test from 'node:test'
import assert from 'node:assert/strict'
import * as site from '../src/assistant/site.ts'
test('public page landmark matching includes headings without article section ids',()=>{const headings=[{textContent:'项目',id:''},{textContent:'文章',id:''}];assert.equal(site.chooseLandmark(headings,'项目'),headings[0]);assert.equal(site.chooseLandmark([{textContent:'项目',id:''},{textContent:'项目',id:''}],'项目'),null)})
