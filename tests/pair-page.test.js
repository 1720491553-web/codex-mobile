'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const makeQr = require('../qrcode.js');
const {fixture} = require('./fixture');
const {management,net} = require('./rtc-fixture');
const {decode, mac} = require('../desktop/connection/pairing-code');
const script = fs.readFileSync(path.join(__dirname, '..', 'desktop/connection/pairing-ui.js'), 'utf8');
for (const fallback of [false, true]) test('pairing page • QR, clipboard, expiry, explicit modes and revocation ' + (fallback?'(legacy copy)':'(clipboard API)'), async () => {
  const elements = new Map(), timers = [], pending = [], accepted = [], created = [];
  let clipboard, qrLink, buttonLink;
  function node() {return {value:'', style:{},checked:false,children:[],focus(){},setAttribute(){},select(){buttonLink=this.value;},remove(){},replaceChildren(){this.children=[];},append(...xs){this.children.push(...xs);}};}
  const get = id => { if (!elements.has(id)) elements.set(id,node()); return elements.get(id); };
  get('stun').checked=true;
  const document={getElementById:get,body:node(),createElement:node,addEventListener(){},execCommand(op){assert.equal(op,'copy');clipboard=buttonLink;return true;}};
  const info = {ok:true,ready:true,ips:[{name:'<b>Example</b>',address:'127.0.0.1'}],port:49771,remote:'https://example.test',relayStatus:{state:'online',url:'https://example.test',e2e:1},pending,accepted,devices:[]};
  async function fetch(url,opt){
    let data = info;
    if(url!=='/pair-info'){
      assert.equal(opt.headers['x-codex-pair'],'2'); const b=JSON.parse(opt.body);
      if(url==='/connect/create'){
        created.push(b); const sessionId=String(created.length).padStart(32,'0');pending.push(sessionId);
        data={ok:true,code:'CR2.'+sessionId,sessionId,expiresAt:Date.now()+600000};
      }else if(url==='/connect/cancel'){assert.ok(pending.includes(b.sessionId));pending.splice(pending.indexOf(b.sessionId),1);}
      else if(url==='/connect/answer'){assert.equal(b.sessionId,pending[0]);accepted.push(pending.pop());}
      else if(url==='/connect/revoke'){info.devices=info.devices.filter(d=>d.id!==b.id);}
      else assert.fail('unexpected path');
    }
    return {json:async()=>data};
  }
  vm.runInNewContext(script,{document,window:{addEventListener(){}},confirm:()=>true,
    navigator:fallback?{}:{clipboard:{async writeText(s){clipboard=s;}}},fetch,
    qrcode(...args){const qr=makeQr(...args), add=qr.addData;qr.addData=text=>{qrLink=text;add(text);};return qr;},
    setInterval(fn){timers.push(fn);},setTimeout(){},clearTimeout(){}});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(created.length,1);assert.equal(created[0].relay,false);assert.equal(created[0].stun,false);
  assert.equal(get('ip').children[0].textContent,'<b>Example</b> · 127.0.0.1');
  await get('copy').onclick();assert.equal(clipboard,qrLink);assert.match(get('qrbox').innerHTML,/<svg/);
  await get('p2p').onclick();assert.equal(created.at(-1).p2p,true);assert.equal(created.at(-1).stun,true);assert.equal(created.at(-1).relay,false);
  const first=clipboard;await get('copy').onclick();assert.notEqual(clipboard,first);assert.equal(clipboard,qrLink);
  await get('relayCode').onclick(); assert.equal(created.at(-1).p2p,false);assert.equal(created.at(-1).relay,true);assert.equal(get('relayOptions').open,true);
  await get('p2p').onclick();
  get('relay').checked=true;await get('relay').onchange();assert.equal(created.at(-1).relay,true);assert.equal(pending.length,1);
  get('answer').value='CR2.'+'a'.repeat(30);await get('apply').onclick();info.devices.push({id:'a'.repeat(16),createdAt:Date.now()});await timers[0]();
  assert.equal(get('copy').disabled,true);assert.equal(get('qrbox').textContent,'已配对');
  await get('devices').children[0].children[1].onclick();assert.equal(info.devices.length,0);
  await get('renew').onclick();await get('cancel').onclick();assert.equal(pending.length,0);assert.equal(get('copy').disabled,true);
  assert.match(get('relayStatus').textContent,/端到端加密 v1/);
  delete info.relayStatus.e2e;await timers[0]();
  assert.equal(get('relayCode').disabled,true);assert.match(get('relayStatus').textContent,/未确认加密版本/);
  info.relayStatus.legacy=true;await timers[0]();
  assert.equal(get('relayCode').disabled,false);assert.match(get('relayStatus').textContent,/未端到端加密/);
  assert.equal(get('rememberRelay').disabled,true);assert.equal(get('legacyRelay').checked,true);
});
test('management listener serves local assets and reports a one-use LAN claim without a token',async t=>{
  const f=await fixture({interfaces:net});t.after(()=>f.close());
  for(const file of ['pair','qrcode.js','jsQR.js','pairing-ui.js','codex-icon.png','relay-guide','relay-admin','docs/images/relay-steps.png','docs/images/relay-desktop.png','docs/images/relay-phone.png']){
    const r=await fetch(f.pair+'/'+file);assert.equal(r.status,200);assert.equal(r.headers.get('cache-control'),'no-store');await r.arrayBuffer();
  }
  const info=()=>fetch(f.pair+'/pair-info').then(r=>r.json());assert.equal(Object.hasOwn(await info(),'token'),false);
  const offer=decode((await management(f,'create',{})).code);const {sessionId}=offer,nonce='cc'.repeat(16);
  assert.ok((await info()).pending.includes(sessionId));
  const res=await fetch(f.url+'/api/connect/claim',{method:'POST',body:JSON.stringify({role:'phone',version:2,sessionId,nonce,proof:mac(offer.pairToken,'claim:'+sessionId+':'+nonce+':')})});
  assert.equal(res.status,200);const after=await info();assert.equal(after.pending.length,0);assert.ok(after.accepted.includes(sessionId));assert.equal(after.devices.length,1);
});

test('local and standalone relay guide resolve all pictures and recovery instructions without remote assets',()=>{
  const {renderGuide}=require('../desktop/connection/relay-guide');
  for(const offline of [true,false]){
    const doc=renderGuide({offline});
    assert.equal((doc.match(/<img /g)||[]).length,3);
    assert.equal((doc.match(/src="data:image\/png;base64,/g)||[]).length,offline?3:0);
    assert.ok(doc.includes('href="'+(offline?'#admin':'/relay-admin')+'"'));
    assert.ok(!/<script|(?:src|href)="https?:/i.test(doc));
    for(const item of doc.matchAll(/href="#([^"]+)"/g))assert.ok(doc.includes('id="'+item[1]+'"'),item[1]);
    assert.match(doc,/<pre><small>Linux · Bash<\/small>/);
  }
  assert.match(renderGuide({admin:true}),/意外中断后如何恢复/);
});
