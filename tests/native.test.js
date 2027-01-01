'use strict';
const { test }=require('node:test');
const assert=require('node:assert/strict');
const {fixture}=require('./fixture');

test('approval snapshots, authentication, resolutions and duplicate decisions', async t=>{
  const f=await fixture();
  t.after(()=>f.close());
  const stream=await f.events();
  t.after(()=>stream.close());
  for(const allow of [true,false]){
    const id=allow?100:101;
    f.serverRequest({id,method:'item/commandExecution/requestApproval',params:{command:'echo demo',cwd:f.cwd,threadId:'alpha'}});
    const pending=await stream.next('approval');
    assert.equal(pending.detail,'echo demo');
    assert.equal(pending.id,String(id));
    assert.deepEqual((await f.api('state')).state.approvals,[pending]);
    assert.equal((await fetch(f.url+'/api/approvals')).status,401);
    assert.equal((await f.call('approval',{id:pending.id,allow})).status,200);
    assert.equal((await stream.next('approvalResolved')).allow,allow);
    assert.ok((await f.call('approval',{id:pending.id,allow})).status>=400);
    assert.deepEqual((await f.api('approvals')).approvals,[]);
  }
  f.serverRequest({id:'file',method:'item/fileChange/requestApproval',params:{threadId:'alpha',reason:'update demo'}});
  f.notify('serverRequest/resolved',{requestId:'file'});
  assert.deepEqual((await f.api('approvals')).approvals,[]);
});

test('permissions remain turn-scoped and folder access is explicitly marked', async t=>{
  const f=await fixture();
  t.after(()=>f.close());
  const permissions={network:{enabled:true}};
  for(const allow of [false,true]) {
    const id=allow?201:200;
    f.serverRequest({id,method:'item/permissions/requestApproval',params:{permissions,threadId:'alpha'}});
    const [p]=(await f.api('approvals')).approvals;
    assert.equal(p.scope,'turn');
    assert.deepEqual(JSON.parse(p.detail),permissions);
    assert.equal((await f.call('approval',{id:p.id,allow})).status,200);
    assert.deepEqual(f.replies.at(-1).result,{permissions:allow?permissions:{},scope:'turn'});
  }
  f.serverRequest({id:202,method:'item/fileChange/requestApproval',params:{grantRoot:f.cwd,threadId:'alpha'}});
  const [entry]=(await f.api('approvals')).approvals;
  assert.equal(entry.scope,'session');
  assert.ok(entry.detail.includes(f.cwd));
  f.decideApproval({id:entry.id,allow:false});
  assert.deepEqual(f.replies.at(-1).result,{decision:'decline'});
});
