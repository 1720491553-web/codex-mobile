'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { fixture } = require('./fixture');
const { encode, decode, mac, digest, Devices, PairTickets } = require('../desktop/connection/pairing-code');
const { TaskIndex, EventJournal } = require('../desktop/connection/sse-resume');
const { validateDataSdp } = require('../desktop/connection/webrtc-transport');
const { management, connect, net } = require('./rtc-fixture');
const qr = require('../qrcode');
const path = require('node:path');
const fs = require('node:fs');
async function setup(t) {
  const f = await fixture({interfaces:net}); t.after(() => f.close()); return f;
}
test('pairing expiry, single use, device proof, management-only revocation and relay off', async t => {
  let now = 0;
  const clock = new PairTickets(new Devices(), () => now);
  const first = clock.create({ lan: null }); now = first.offer.expiresAt;
  assert.throws(() => clock.get(first.offer.sessionId), {status:410});
  const f = await setup(t);
  const r = await management(f, 'create', {}), offer = decode(r.code);
  assert.equal(offer.version,2); assert.equal(offer.webrtc,undefined); assert.equal(offer.relay.url,''); assert.equal(offer.relay.enabled,false);
  assert.equal(offer.lan.subnet,'127.0.0.0/8');
  const nonce = '55'.repeat(16), sessionId = offer.sessionId;
  const data = { role:'phone', version:2, nonce, sessionId, proof:'missing' };
  const claim = () => fetch(f.url+'/api/connect/claim',{ method:'POST', body:JSON.stringify(data) });
  assert.equal((await claim()).status,401);
  data.proof = mac(offer.pairToken, 'claim:'+sessionId+':'+nonce+':');
  const confirmation=await (await claim()).json();
  assert.equal(confirmation.receipt,mac(offer.pairToken, 'accepted:'+sessionId+':'+nonce));
  assert.equal((await claim()).status,410);
  const key=mac(offer.pairToken,'device:'+sessionId+':'+nonce), id=digest(key).slice(0,16);
  const probe=await fetch(f.url+'/api/connect/probe?id='+id+'&nonce='+nonce).then(x=>x.json());
  assert.equal(probe.proof,mac(digest(key),'probe:'+nonce));
  const headers={'x-token':key};
  assert.equal((await fetch(f.url+'/api/connection',{headers})).status,200);
  assert.equal((await fetch(f.pair+'/connect/revoke',{method:'POST',body:JSON.stringify({id})})).status,403);
  await management(f,'revoke',{id});
  assert.equal((await fetch(f.url+'/api/connection',{headers})).status,401);
  assert.throws(()=>decode('CR2.bad-input'));
  assert.throws(()=>validateDataSdp('v=0\r\nm=audio 12345 TEST\r\n'));
});
test('task metadata survives a restart, event replay is bounded, no retry of a submitted task', async t => {
  const f=await setup(t); const file=path.join(f.dataDir,'model-tasks-test.json');
  const log=new EventJournal({entries:2}), index=new TaskIndex(file), key='mock-request-100000';
  const start=log.cursor;
  assert.equal(index.begin(key,'alpha',start),true);
  assert.equal(index.begin(key,'alpha',start),false);
  index.attach(key,'alpha');
  const item={threadId:'alpha',turnId:'local-1',busy:true};
  log.append('turn',item);index.event('turn',item,log.cursor);
  assert.equal(new TaskIndex(file).get(key).status,'unknown');
  log.append('delta',{threadId:'beta',delta:'not for this thread'});
  assert.equal(index.events(index.get(key),log,start).events.length,1);
  assert.equal(log.after(start).length,2); const after=log.cursor;
  item.busy=false;log.append('turn',item);index.event('turn',item,log.cursor);
  assert.equal(index.get(key).status,'completed'); assert.equal(log.after(start),null);
  assert.equal(index.events(index.get(key),log,after).events.length,1);
  assert.equal(index.events(index.get(key),new EventJournal(),after).reset,true);
  assert.equal(fs.readFileSync(file,'utf8').includes('not for this thread'),false);
});
test('SSE reconnect only replays missed frames and falls back to init on selection mismatch',async t=>{
  const f=await setup(t);const peek=async query=>{
    const ctrl=new AbortController(); const res=await fetch(f.url+'/api/events?'+query,{headers:f.headers,signal:ctrl.signal});
    const reader=res.body.pipeThrough(new TextDecoderStream()).getReader();let txt='';
    try {while(!txt.includes('event: resumed')&&!txt.includes('event: init')){const m=await reader.read();if(m.done)break;txt+=m.value;}}finally{ctrl.abort();}
    return txt;
  };
  const init=await peek('');const id=init.match(/id: ([\da-f]+\.\d+)/)[1];
  await f.api('settings',{threadId:'alpha',effort:'low'});
  const replay=await peek('threadId=alpha&after='+id);
  assert.equal((replay.match(/event: settings/g)||[]).length,1);assert.match(replay,/event: resumed/);assert.doesNotMatch(replay,/event: init/);
  assert.match(await peek('threadId=beta&after='+id),/event: init/);
});
test('real WebRTC control channel: QR offer, authenticated answer, API, live SSE and binary file chunks', {timeout:26000}, async t=>{
  const f=await setup(t);const peer=await connect(f,t,qr);
  const snap=await peer.request('/api/state');assert.equal(snap.status,200);assert.equal(snap.json().state.currentThreadId,'alpha');
  const stream=await peer.request('/api/events',null,true);assert.match(stream.text(),/event: init/);
  const bytes=Buffer.alloc(600000,42);
  const up=await peer.request('/api/upload',{name:'test.bin',dataBase64:bytes.toString('base64')});
  assert.equal(up.status,200);assert.deepEqual(fs.readFileSync(up.json().path),bytes);
  const list=await peer.request('/api/library?refresh=1'); const item=list.json().items.find(item=>item.name==='test.bin');
  assert.ok(item);const got=await peer.request('/api/library/file?key='+encodeURIComponent(item.key)+'&dl=1');
  assert.equal(got.status,200);assert.deepEqual(got.bytes,bytes);
  const changed=await peer.request('/api/settings',{threadId:'alpha',effort:'low'});assert.equal(changed.status,200);
  assert.equal((await peer.request('/api/state')).json().state.effort,'low');
  assert.equal((await peer.request('/api/archive',{threadId:'beta',archived:true})).json().archived,true);
  assert.ok(f.calls.every(name=>name!=='turn/start'));
});
