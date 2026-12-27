'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const makeQr = require('../qrcode.js');
const page = fs.readFileSync(path.join(__dirname, '..', 'pair.html'), 'utf8');
const script = page.match(/<script>([\s\S]+?)<\/script>/)[1];

for (const fallback of [false, true]) test('Pair link and QR agree ' + (fallback ? '(legacy clipboard)' : '(clipboard API)'), async () => {
  const elements = new Map();
  let clipboard, qrLink, buttonLink;
  const get = id => {
    if (!elements.has(id)) elements.set(id, { style: {}, focus() {}, addEventListener(name, cb) { this[name] = cb; } });
    return elements.get(id);
  };
  const document = {
    getElementById: get, body: { appendChild() {} },
    createElement() { return { style:{}, select(){ buttonLink=this.value; }, remove() {} }; },
    execCommand(name) { assert.equal(name, 'copy'); clipboard=buttonLink; return true; },
  };
  const info = { ok:true, ready:true, token:'fixture-123', ips:[{name:'Local',address:'192.168.1.22'}], port:8787, remote:'https://bridge.example' };
  vm.runInNewContext(script, {
    location: {search:''}, URLSearchParams, document,
    navigator: fallback ? {} : { clipboard: { async writeText(s) { clipboard=s; } } },
    qrcode(...args) { const qr = makeQr(...args); const add = qr.addData; qr.addData = text => { qrLink=text; add(text); }; return qr; },
    fetch: async url => { assert.equal(url, '/pair-info'); return {json:async()=>info}; },
    setInterval() {}, setTimeout() {}, clearTimeout() {},
  });
  await new Promise(resolve => setImmediate(resolve));
  for (const origin of ['http://192.168.1.22:8787', 'https://bridge.example']) {
    if (origin.startsWith('https')) get('ips').click({target:{closest:()=>({})}});
    await get('btnCopy').click();
    assert.equal(clipboard, origin + '/?t=' + info.token);
    assert.equal(clipboard, qrLink);
    assert.equal(get('urlText').textContent.includes(info.token), false);
    assert.ok(get('qrbox').innerHTML.includes('<svg'));
    assert.equal(get('btnCopy').textContent, '已复制');
  }
});
