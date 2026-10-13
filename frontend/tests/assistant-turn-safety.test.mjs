import test from 'node:test'
import assert from 'node:assert/strict'
import {ActionController} from '../src/assistant/actions.ts'
import * as actions from '../src/assistant/actions.ts'
import {VisitorConfirmation,HeadingContext} from '../src/assistant/site.ts'
test('one invalid final action prevents every preceding effect',async()=>{let effects=0;const controller=new ActionController({allowed:()=>true,plan:async()=>null,execute:async()=>{effects++}});await controller.startPlan({message:'go',actions:[{type:'open_page',path:'/atlas'},{type:'prepare_comment',slug:'vue',content:'x'.repeat(501)}]});assert.equal(effects,0);assert.equal(controller.state,'error')})
test('confirmed gesture cannot execute twice while clipboard promise is pending',async()=>{const releases=[];let effects=0;const gate=new VisitorConfirmation();const task=gate.request({label:'copy',perform:()=>{effects++;return new Promise(r=>releases.push(r))}},new AbortController().signal);const click=gate.confirm();const duplicate=gate.confirm();releases.forEach(r=>r());await click;await duplicate;await task;assert.equal(effects,1)})
test('comment navigation establishes article for later heading',()=>{const actions=[{type:'prepare_comment',slug:'vue',content:'hi'},{type:'locate_heading',text:'intro'}];const context=new HeadingContext();context.bind(actions,null);assert.equal(context.verify(actions[1],'vue'),'vue')})
test('turn requires answer intent to have no operations',()=>{assert.deepEqual(actions.validateTurn({intent:'answer',message:'ok',actions:[]}),{intent:'answer',message:'ok',actions:[]});assert.throws(()=>actions.validateTurn({intent:'answer',message:'ok',actions:[{type:'open_page',path:'/atlas'}]}));assert.throws(()=>actions.validateTurn({intent:'script',message:'ok',actions:[]}))})
