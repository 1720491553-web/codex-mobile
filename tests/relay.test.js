'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const { once } = require('node:events');
const { setTimeout: delay } = require('node:timers/promises');
const { existsSync } = require('node:fs');
const path = require('node:path');
const { fixture } = require('./fixture');
const { management, net } = require('./rtc-fixture');
const { digest, mac, decode } = require('../desktop/connection/pairing-code');
const { sign, header } = require('../desktop/connection/device-auth');
const { createRelay } = require('../relay/server');
const { parseConfig } = require('../desktop/connection/relay-client');
const { allowed,phoneGate } = require('../shared/relay-protocol');
async function waitFor(check) {for(let i=0;i<100;i++){if(await check())return;await delay(50);}throw new Error('Connection timeout');}
async function setup(t) {
  const secret=crypto.randomBytes(32).toString('hex');
  const service=createRelay(secret);service.server.listen(0,'127.0.0.1');await once(service.server,'listening');
  const url='http://127.0.0.1:'+service.server.address().port,config={version:1,url,secret};
  const f=await fixture({interfaces:net,testOrigin:url});
  t.after(async()=>{await f.close();await service.close();});
  const info=()=>fetch(f.pair+'/pair-info').then(r=>r.json());
  assert.equal((await info()).relayStatus.state,'off');assert.equal(service.connected(),false);
  await management(f,'relay/start',{config,legacy:true});
  await waitFor(async()=>(await info()).relayStatus.state==='online');
  const page=await info();assert.equal(JSON.stringify(page).includes(secret),false);assert.equal(page.remote,url);
  const localOnly=decode((await management(f,'create',{})).code);assert.equal(localOnly.relay.url,'');
  const offer=decode((await management(f,'create',{relay:true})).code);
  assert.equal(offer.relay.access,phoneGate(secret));assert.equal(offer.relay.enabled,false);
  const gate={'x-codex-relay':offer.relay.access};
  const nonce=crypto.randomBytes(16).toString('hex'),id=offer.sessionId;
  const claim={role:'phone',version:2,sessionId:id,nonce,proof:mac(offer.pairToken,'claim:'+id+':'+nonce+':')};
  const confirm=await fetch(url+'/api/connect/claim',{method:'POST',headers:gate,body:JSON.stringify(claim)});
  assert.equal(confirm.status,200);assert.equal((await confirm.json()).receipt,mac(offer.pairToken,'accepted:'+id+':'+nonce));
  const hash=digest(mac(offer.pairToken,'device:'+id+':'+nonce));
  function call(route,data,proof,options={}) {
    assert.match(route,/^\/api\/(connection|connect|events|state|library|upload|settings|threads|preview|archive)\b/);
    const method=data?'POST':'GET',body=data?JSON.stringify(data):undefined;
    return fetch(url+route,{method,body,headers:{...gate,[header]:proof||sign(hash,method,route,body)},...options});
  }
  return {f,info,service,call,config,gate,url,hash};
}
test('configuration requires a valid HTTPS origin and relay exposes only authorized bridge routes',()=>{
  const base={url:'https://relay.example.org',version:1,secret:'aa'.repeat(32)};
  assert.equal(parseConfig(base).url,base.url);
  for(const url of ['https://user@invalid.test','http://relay.example.org','https://relay.example.org/ctl','https://relay.example.org/?id=1']) assert.throws(()=>parseConfig({...base,url}));
  assert.equal(allowed({method:'GET',path:'/pair-info',length:0}),false);
  assert.equal(allowed({method:'GET',path:'/api/state',length:0}),false);
});
test('explicit legacy VPS relay • outbound Windows connection, verified requests, SSE, binary files and shutdown',{timeout:25000},async t=>{
  const {f,info,service,call,gate,url,hash}=await setup(t);
  assert.equal((await fetch(url+'/healthz')).status,200);assert.equal((await fetch(url+'/api/state')).status,403);
  assert.equal((await fetch(url+'/pair-info',{headers:gate})).status,400);
  const nonce=crypto.randomBytes(16).toString('hex');
  const probe=await fetch(url+'/api/connect/probe?id='+hash.slice(0,16)+'&nonce='+nonce,{headers:gate}).then(r=>r.json());
  assert.equal(probe.proof,mac(hash,'probe:'+nonce));
  const state=await call('/api/state').then(r=>r.json());assert.equal(state.state.currentThreadId,'alpha');
  const cancel=new AbortController();
  const events=await call('/api/events',null,null,{signal:cancel.signal});const reader=events.body.pipeThrough(new TextDecoderStream()).getReader();
  let received='';while(!received.includes('event: init'))received+=(await reader.read()).value;
  const bytes=crypto.randomBytes(810000);
  const file=await call('/api/upload',{name:'relay.bin',dataBase64:bytes.toString('base64')});assert.equal(file.status,200);await file.json();
  const items=(await call('/api/library?refresh=1').then(r=>r.json())).items;
  const found=items.find(x=>x.name==='relay.bin');assert.ok(found);
  const result=await call('/api/library/file?key='+encodeURIComponent(found.key)+'&dl=1');assert.ok(bytes.equals(Buffer.from(await result.arrayBuffer())));
  const settings=await call('/api/settings',{threadId:'alpha',effort:'low'});assert.equal(settings.status,200);await settings.json();
  while(!received.includes('event: settings'))received+=(await reader.read()).value;
  cancel.abort();assert.ok(!f.calls.includes('turn/start'));
  assert.equal(existsSync(path.join(f.dataDir,'relay-client.json')),false);
  assert.equal((await info()).relayStatus.legacy,true);
  await management(f,'relay/stop',{});await waitFor(()=>!service.connected());
  assert.equal((await info()).relayStatus.state,'off');assert.equal(existsSync(path.join(f.dataDir,'relay-client.json')),false);
  assert.equal((await call('/api/state')).status,503);
});
test('a valid device proof is scoped to one request, its body and its device',{timeout:15000},async t=>{
  const {call,hash,f}=await setup(t);
  const proof=sign(hash,'GET','/api/connection');
  assert.equal((await call('/api/connection',null,proof)).status,200);
  assert.equal((await call('/api/connection',null,proof)).status,409);
  assert.equal((await call('/api/state',null,sign(hash,'GET','/api/threads'))).status,401);
  assert.equal((await call('/api/settings',{threadId:'alpha',effort:'low'},sign(hash,'POST','/api/settings','{}'))).status,400);
  assert.equal((await call('/api/state').then(r=>r.json())).state.effort,'high');
  await management(f,'revoke',{id:hash.slice(0,16)});
  assert.equal((await call('/api/connection')).status,401);
});
