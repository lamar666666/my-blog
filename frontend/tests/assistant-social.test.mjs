import test from 'node:test'
import assert from 'node:assert/strict'
import { validateTurn } from '../src/assistant/actions.ts'

test('social reply is bounded, answer only and contains no effects or extra narration',()=>{
  const social={intent:'answer',actions:[],message:'',conversationReply:'不客气！'}
  assert.deepEqual(validateTurn(social),social)
  assert.equal(validateTurn({...social,conversationReply:'好的，我会简洁一些。'}).conversationReply,'好的，我会简洁一些。')
  for(const bad of [{...social,intent:'actions'},{...social,actions:[{type:'set_theme',theme:'dark'}]},{...social,conversationReply:null},{...social,conversationReply:'x'.repeat(201)},{...social,conversationReply:'已经发布评论。'},{...social,message:'事实说明'},{...social,retrievalQuery:'线程池'}])assert.throws(()=>validateTurn(bad))
})
