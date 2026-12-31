'use strict';
// Independent phone-side framing against a disposable HTTP/WS relay and a synthetic desktop.
const test=require('node:test');
const assert=require('node:assert/strict');
const crypto=require('node:crypto');
const fs=require('node:fs'),path=require('node:path');
const {once}=require('node:events');
const {setTimeout:wait}=require('node:timers/promises');
const {fixture}=require('./fixture');
const {net,management}=require('./rtc-fixture');
const {createRelay}=require('../relay/server');
const {digest,mac,decode}=require('../desktop/connection/pairing-code');
const {sign}=require('../desktop/connection/device-auth');
const {ReplayWindow}=require('../desktop/connection/relay-e2e');
const {E2E}=require('../shared/relay-protocol');
const random=n=>crypto.randomBytes(n), concat=Buffer.concat;
function word(n) { const b=Buffer.alloc(4);b.writeUInt32BE(n);return b; }
function envelope(epoch,hex,route,payload,opts={}) {
  const method=payload===undefined?'GET':'POST', body=Buffer.from(payload===undefined?'':JSON.stringify(payload));
  const material=Buffer.from(hex,'hex'), id=random(16);
  const select=crypto.createHmac('sha256',material).update('codex-remote/e2e/v1/select').update(epoch).update(id).digest().subarray(0,16);
  const prefix=concat([Buffer.from('CRE1'),id,select]);
  const derive=direction=>crypto.hkdfSync('sha256',material,epoch,concat([Buffer.from('codex-remote/e2e/v1/'+direction),prefix]),32);
  const proof=opts.unsigned?'':sign(hex,method,route,body);
  const headers={accept:'*/*',...(proof?{'x-codex-device':proof}:{}),...opts.headers};
  const meta=Buffer.from(JSON.stringify({method,path:route,headers,length:body.length,time:opts.time??Date.now()}));
  const c=crypto.createCipheriv('aes-256-gcm',derive('request'),Buffer.alloc(12));c.setAAD(prefix);
  const wire=concat([prefix,c.update(concat([word(meta.length),meta,body])),c.final(),c.getAuthTag()]);
  let seq=0;
  function record(frame) {
    const iv=Buffer.alloc(12);iv.writeUInt32BE(seq++,8);
    const d=crypto.createDecipheriv('aes-256-gcm',derive('response'),iv);
    d.setAAD(concat([prefix,frame.subarray(0,4)]));d.setAuthTag(frame.subarray(-16));
    return concat([d.update(frame.subarray(4,-16)),d.final()]);
  }
  async function read(res,until) {
    assert.equal(res.status,200);assert.equal(res.headers.get('content-type'),E2E.type);
    const data=[],outer=[];let meta,done=false,buf=Buffer.alloc(0);
    for await(const part of res.body){
      outer.push(part);buf=concat([buf,part]);
      while(buf.length>=4 && buf.length>=4+buf.readUInt32BE()){
        assert.ok(!done);const n=buf.readUInt32BE()+4;assert.ok(n<=65536);
        const plain=record(buf.subarray(0,n));buf=buf.subarray(n);
        if(!meta){assert.equal(plain[0],0);meta=JSON.parse(plain.subarray(1));}
        else if(plain[0]===1){data.push(plain.subarray(1));if(until && concat(data).includes(until))return concat(data).toString();}
        else {assert.deepEqual(plain,Buffer.from([2]));done=true;}
      }
    }
    assert.ok(meta && done && !buf.length);const bytes=concat(data);
    if(meta.length>=0)assert.equal(bytes.length,meta.length);
    return {...meta,bytes,wire:concat(outer)};
  }
  return {wire,read,proof};
}
async function setup(t) {
  const secret=random(32).toString('hex'),service=createRelay(secret);
  service.server.listen(0,'127.0.0.1');await once(service.server,'listening');
  const url='http://127.0.0.1:'+service.server.address().port, config={version:1,url,secret};
  const f=await fixture({interfaces:net,testOrigin:url});
  t.after(async()=>{await f.close();await service.close();});
  const info=()=>fetch(f.pair+'/pair-info').then(r=>r.json());
  const connect=async()=>{
    await management(f,'relay/start',{config,remember:true});
    for(let i=0;i<100;i++){
      const r=(await info()).relayStatus;
      if(r.state==='online'){assert.equal(r.e2e,1);assert.equal(r.legacy,false);return;}
      await wait(40);
    }
    assert.fail('No encrypted control channel');
  };
  await connect();
  const offer=decode((await management(f,'create',{relay:true})).code);
  assert.equal(offer.relay.e2e,1);assert.equal(offer.relay.url,undefined);assert.equal(offer.relay.origin,url);
  const gate={'x-codex-relay':offer.relay.gate};
  async function session(){
    const res=await fetch(url+E2E.route+'/session',{headers:gate});assert.equal(res.status,200);
    const data=Buffer.from(await res.arrayBuffer());assert.equal(data.length,36);assert.equal(data.toString('ascii',0,4),'CRE1');
    return data.subarray(4);
  }
  const post=(wire,extra={})=>fetch(url+E2E.route,{method:'POST',headers:{...gate,'content-type':E2E.type,...extra},body:wire});
  const call=async e=>e.read(await post(e.wire));
  const epoch=await session(), nonce=random(16).toString('hex'),id=offer.sessionId;
  const claim={role:'phone',version:2,sessionId:id,nonce,proof:mac(offer.pairToken,'claim:'+id+':'+nonce+':')};
  const first=envelope(epoch,offer.pairToken,'/api/connect/claim',claim,{unsigned:true});
  const receipt=await call(first);
  assert.equal(JSON.parse(receipt.bytes).receipt,mac(offer.pairToken,'accepted:'+id+':'+nonce));
  for(const text of [id,offer.pairToken,nonce,claim.proof,'/api/connect/claim','receipt'])assert.ok(!first.wire.includes(text)&&!receipt.wire.includes(text));
  assert.equal((await post(first.wire)).status,502);
  const hash=digest(mac(offer.pairToken,'device:'+id+':'+nonce));
  return {f,url,epoch,hash,gate,post,call,info,session,connect,config};
}
test('E2E v1 • encrypted first claim, device probe, private headers, SSE, upload and streaming download',{timeout:30000},async t=>{
  const {f,epoch,hash,post,call}=await setup(t);
  const make=(...args)=>envelope(epoch,hash,...args);
  const nonce=random(16).toString('hex');
  const probe=await call(make('/api/connect/probe?id='+hash.slice(0,16)+'&nonce='+nonce,undefined,{unsigned:true}));
  assert.equal(JSON.parse(probe.bytes).proof,mac(hash,'probe:'+nonce));
  const events=make('/api/events');assert.match(await events.read(await post(events.wire),'event: init'),/event: init/);
  const bytes=random(11*1024*1024),name='private-report-27.bin'; // Android's full single-file allowance.
  const upload=make('/api/upload',{name,dataBase64:bytes.toString('base64')});
  const result=await call(upload);assert.equal(result.status,200);assert.equal(JSON.parse(result.bytes).name??path.basename(JSON.parse(result.bytes).path),name);
  const items=JSON.parse((await call(make('/api/library?refresh=1'))).bytes).items;
  const item=items.find(x=>x.name===name);assert.ok(item);
  const file=await call(make('/api/library/file?key='+encodeURIComponent(item.key)+'&dl=1'));
  assert.ok(bytes.equals(file.bytes));assert.ok(!file.wire.includes(bytes.subarray(0,32)));
  for(const text of [hash.slice(0,16),name,upload.proof,'POST','/api/upload','x-codex-device','application/json',bytes.subarray(0,64).toString('base64')]){
    assert.ok(!upload.wire.includes(text) && !result.wire.includes(text));
  }
  assert.ok(!f.calls.includes('turn/start'));
});
test('E2E v1 • reject modified, replayed, stale and malformed requests before processing; no legacy downgrade',{timeout:18000},async t=>{
  const {f,url,gate,epoch,hash,post,call,config}=await setup(t);
  const make=(...args)=>envelope(epoch,hash,...args), route='/api/settings';
  const payload={threadId:'alpha',effort:'low'};
  const good=make(route,payload);
  for(const i of [0,7,24,40,good.wire.length-1]){
    const bad=Buffer.from(good.wire);bad[i]^=1;assert.equal((await post(bad)).status,502);
  }
  for(const bad of [good.wire.subarray(0,-1),make(route,payload,{time:Date.now()-190000}).wire,
    make(route,payload,{headers:{authorization:'invalid'}}).wire,make('/pair-info').wire])assert.equal((await post(bad)).status,502);
  assert.equal((await f.api('state')).state.effort,'high');
  assert.equal((await post(good.wire,{'x-codex-device':good.proof})).status,400);
  assert.equal((await fetch(url+route,{method:'POST',headers:{...gate,'x-codex-device':good.proof},body:JSON.stringify(payload)})).status,426);
  assert.equal((await call(good)).status,200);assert.equal((await post(good.wire)).status,502);
  assert.equal((await f.api('state')).state.effort,'low');
  await assert.rejects(management(f,'relay/start',{config,legacy:true,remember:true}),/未端到端加密/);
  assert.ok(fs.existsSync(path.join(f.dataDir,'relay-client.json')));
});
test('E2E v1 • reconnect invalidates the previous epoch, revocation ends SSE and blocks access',{timeout:18000},async t=>{
  const {f,session,connect,epoch,hash,post,call}=await setup(t);
  const old=envelope(epoch,hash,'/api/connection');
  await management(f,'relay/stop',{});await connect();const fresh=await session();
  assert.ok(!fresh.equals(epoch));assert.equal((await post(old.wire)).status,502);
  assert.equal((await call(envelope(fresh,hash,'/api/connection'))).status,200);
  const stream=await post(envelope(fresh,hash,'/api/events').wire);
  const reader=stream.body.getReader();assert.ok(!(await reader.read()).done);
  await management(f,'revoke',{id:hash.slice(0,16)});
  await assert.rejects(async()=>{while(!(await reader.read()).done){}},/terminated|aborted/i);
  assert.equal((await post(envelope(fresh,hash,'/api/state').wire)).status,502);
});
test('replay retention includes the full clock window and does not reopen on clock rollback',()=>{
  const r=new ReplayWindow(),id=random(36),at=Date.now();
  r.accept(id,at+180000,at);assert.throws(()=>r.accept(id,at+180000,at+360000));
  r.accept(random(36),at+360001,at+360001);assert.throws(()=>r.accept(id,at+180000,at));
});

test('E2E v1 • concurrent duplicate has one winner and a different valid request still succeeds',async t=>{
  const {epoch,hash,post,call}=await setup(t);
  const exchange=envelope(epoch,hash,'/api/connection');
  const pair=await Promise.all([post(exchange.wire),post(exchange.wire)]);
  assert.deepEqual(pair.map(r=>r.status).sort(),[200,502]);
  assert.equal((await exchange.read(pair.find(r=>r.ok))).status,200);
  assert.equal((await call(envelope(epoch,hash,'/api/connection'))).status,200);
});

test('old relay handshake cannot mark an encrypted desktop channel online or trigger a legacy retry',async t=>{
  const {WebSocketServer}=require('ws');
  const {RelayClient}=require('../desktop/connection/relay-client');
  const wss=new WebSocketServer({host:'127.0.0.1',port:0});await once(wss,'listening');
  const routes=[];wss.on('connection',(ws,req)=>{routes.push(req.url);ws.send('ready');});
  const url='http://127.0.0.1:'+wss.address().port;
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'codex-remote-old-'));
  const relay=new RelayClient({testOrigin:url,dataDir:dir});
  t.after(async()=>{relay.stop();await new Promise(resolve=>wss.close(resolve));fs.rmSync(dir,{recursive:true,force:true});});
  relay.start({url,secret:random(32).toString('hex'),version:1});
  for(let i=0;i<120 && routes.length<2;i++)await wait(30);
  assert.ok(routes.length>=2);assert.ok(routes.every(x=>x===E2E.host));
  assert.equal(relay.address(),'');assert.equal(relay.publicStatus().legacy,false);
});
