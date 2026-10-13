import test from 'node:test'
import assert from 'node:assert/strict'
import {validatePlan,validateTurn} from '../src/assistant/actions.ts'
test('action enums and intent must be actual strings',()=>{for(const a of [{type:'open_project',project:['atlas'],destination:'details'},{type:'open_project',project:'atlas',destination:['source']},{type:'open_game',game:['duck']}])assert.throws(()=>validatePlan({message:'ok',actions:[a]}));assert.throws(()=>validateTurn({intent:['answer'],message:'ok',actions:[]}))})
