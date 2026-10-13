import test from 'node:test'
import assert from 'node:assert/strict'
import {validateTurn} from '../src/assistant/actions.ts'
test('clarify can only return a bounded nonempty message without effects',()=>{assert.deepEqual(validateTurn({intent:'clarify',message:'Which project?',actions:[]}),{intent:'clarify',message:'Which project?',actions:[]});for(const message of ['', '   ','x'.repeat(501)])assert.throws(()=>validateTurn({intent:'clarify',message,actions:[]}));assert.throws(()=>validateTurn({intent:'clarify',message:'Which?',actions:[{type:'open_page',path:'/atlas'}]}))})
