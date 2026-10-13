import test from 'node:test'
import assert from 'node:assert/strict'
import { registerCapability, invokeCapability, hasCapability, validateCommentDraft, requireCommentGesture } from '../src/assistant/public-capabilities.ts'

test('disposing an old page handler cannot remove a newer instance', async()=>{
  const calls=[]
  const old=registerCapability('comments:test',async()=>{calls.push('old')})
  const current=registerCapability('comments:test',async()=>{calls.push('new')})
  old()
  assert.equal(hasCapability('comments:test'),true)
  await invokeCapability('comments:test',{},new AbortController().signal)
  assert.deepEqual(calls,['new'])
  current()
  assert.equal(hasCapability('comments:test'),false)
  await assert.rejects(invokeCapability('comments:test',{},new AbortController().signal),/尚未准备好/)
})

test('an aborted interaction never invokes a page handler',async()=>{
  let called=false
  const release=registerCapability('atlas',async()=>{called=true})
  const abort=new AbortController();abort.abort()
  await assert.rejects(invokeCapability('atlas',{},abort.signal),/停止/)
  assert.equal(called,false);release()
})

test('comment drafts require bounded content and an existing top-level reply target',()=>{
  const comments=[{id:12,content:'问题',nickname:'读者',replies:[{id:13}]}]
  assert.deepEqual(validateCommentDraft({content:' 谢谢分享 ',nickname:' lamar ',parentId:'12'},comments),{content:'谢谢分享',nickname:'lamar',parentId:12})
  for(const payload of [{content:' '},{content:'x'.repeat(501)},{content:'hi',nickname:'x'.repeat(31)},{content:'hi',parentId:'13'},{content:'hi',parentId:'-1'},{content:'hi',parentId:'999'}])assert.throws(()=>validateCommentDraft(payload,comments))
  assert.deepEqual(validateCommentDraft({content:'hi'},comments),{content:'hi',nickname:undefined,parentId:null})
})

test('draft cancellation cannot enable a synthetic comment publication',()=>{
  let posts=0
  const submit=(trusted,confirmed,prepared)=>{requireCommentGesture(trusted,confirmed,prepared);posts++}
  for(const prepared of [true,false])assert.throws(()=>submit(false,false,prepared),/手动/)
  assert.throws(()=>submit(true,false,true),/确认/)
  assert.equal(posts,0)
  submit(true,true,true);assert.equal(posts,1)
  submit(true,false,false);assert.equal(posts,2)
})
