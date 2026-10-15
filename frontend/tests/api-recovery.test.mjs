import test from 'node:test'
import assert from 'node:assert/strict'

test('a rejected stale CSRF token is refreshed once before retrying the rejected request',async()=>{
 const {request}=await import('../src/api.ts?csrf-recovery')
 let tokens=0,posts=0;const calls=[]
 globalThis.fetch=async(url,options={})=>{
  if(url==='/api/auth/csrf')return Response.json({token:++tokens===1?'old':'fresh',headerName:'X-CSRF'})
  calls.push(options.headers.get('X-CSRF'));posts++
  return posts===1?Response.json({message:'expired',code:'CSRF_INVALID'},{status:403}):Response.json({ok:true})
 }
 assert.deepEqual(await request('/ai/graph/sessions',{method:'POST',body:'{}'}),{ok:true})
 assert.deepEqual(calls,['old','fresh']);assert.equal(posts,2)
})
test('permission rejection, network uncertainty and expired owner errors never replay a mutation',async()=>{
 for(const failure of ['permission','network','owner']){
  const {request}=await import(`../src/api.ts?failure-${failure}`);let posts=0
  globalThis.fetch=async(url)=>{
   if(url==='/api/auth/csrf')return Response.json({token:'token',headerName:'X-CSRF'})
   posts++;if(failure==='network')throw Error('offline')
   return Response.json({message:failure,code:failure==='permission'?'ACCESS_DENIED':undefined},{status:failure==='permission'?403:404})
  }
  await assert.rejects(()=>request('/ai/graph/sessions/id/claim',{method:'POST',body:'{}'}))
  assert.equal(posts,1)
 }
})
test('HTTP errors preserve status for session recovery and repeated CSRF failure is bounded',async()=>{
 const {request,ApiError}=await import('../src/api.ts?typed-error');let posts=0
 globalThis.fetch=async(url)=>url==='/api/auth/csrf'?Response.json({token:'new',headerName:'X-CSRF'}):(posts++,Response.json({code:'CSRF_INVALID',message:'expired'},{status:403}))
 await assert.rejects(()=>request('/ai/graph/sessions',{method:'POST',body:'{}'}),e=>e instanceof ApiError&&e.status===403)
 assert.equal(posts,2)
})
