'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const { once } = require('node:events');
const { fixture } = require('./fixture');
const { management, net } = require('./rtc-fixture');
const { digest, mac, decode } = require('../desktop/connection/pairing-code');
const { sign, header } = require('../desktop/connection/device-auth');
const { createRelay } = require('../relay/server');
const { parseConfig } = require('../desktop/connection/relay-client');
const { allowed,phoneGate } = require('../shared/relay-protocol');
async function setup(t) {
  const secret=crypto.randomBytes(32).toString('hex');
  const service=createRelay(secret);service.server.listen(0,'127.0.0.1');await once(service.server,'listening');
  const url='http://127.0.0.1:'+service.server.address().port,config={version:1,url,secret};
  const f=await fixture({interfaces:net,testOrigin:url});
  t.after(async()=>{await f.close();await service.close();});
  const info=()=>fetch(f.pair+'/pair-info').then(r=>r.json());
  assert.equal((await info()).relayStatus.state,'off');assert.equal(service.connected(),false);
  const offer=decode((await management(f,'create',{})).code);
  const gate={'x-codex-relay':phoneGate(secret)};
  const nonce=crypto.randomBytes(16).toString('hex'),id=offer.sessionId;
  const claim={role:'phone',version:2,sessionId:id,nonce,proof:mac(offer.pairToken,'claim:'+id+':'+nonce+':')};
  const confirm=await fetch(f.url+'/api/connect/claim',{method:'POST',body:JSON.stringify(claim)});
  assert.equal(confirm.status,200);assert.equal((await confirm.json()).receipt,mac(offer.pairToken,'accepted:'+id+':'+nonce));
  const hash=digest(mac(offer.pairToken,'device:'+id+':'+nonce));
  function call(route,data,proof,options={}) {
    assert.match(route,/^\/api\/(connection|connect|events|state|library|upload|settings|threads|preview|archive)\b/);
    const method=data?'POST':'GET',body=data?JSON.stringify(data):undefined;
    return fetch(f.url+route,{method,body,headers:{[header]:proof||sign(hash,method,route,body)},...options});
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
test('relay refuses direct business routes even with a valid gate',async t=>{
  const {service,gate,url}=await setup(t);
  assert.equal((await fetch(url+'/healthz')).status,200);
  assert.equal((await fetch(url+'/api/state')).status,403);
  assert.equal((await fetch(url+'/api/state',{headers:gate})).status,426);
  assert.equal(service.connected(),false);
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
