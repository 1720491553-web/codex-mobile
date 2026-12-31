'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const {promisify} = require('node:util');
const execFile = promisify(require('node:child_process').execFile);
const {configureParallel} = require('../skills/codex-mobile/start.cjs');
const {fixture} = require('./fixture');
const entry = path.resolve(__dirname,'../skills/codex-mobile/start.cjs');

test('parallel launcher ignores legacy ports and data, checks without starting anything',async t=>{
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'mobile-launch-check-'));
  t.after(()=>fs.rmSync(home,{force:true,recursive:true}));
  const env={...process.env,LOCALAPPDATA:home,CODEX_MOBILE_DATA:path.join(home,'old'),CODEX_MOBILE_PORT:'50100',CODEX_MOBILE_PAIR_PORT:'50101'};
  const {stdout}=await execFile(process.execPath,[entry,'--parallel','--check'],{env,windowsHide:true});
  assert.match(stdout,/8797.*8798/);assert.equal(fs.readdirSync(home).length,0);
  configureParallel(env);
  assert.equal(env.CODEX_MOBILE_DATA,path.join(home,'CodexRemote','bridge-v2-parallel'));
  assert.equal(env.CODEX_MOBILE_PORT,'8797');assert.equal(env.CODEX_MOBILE_PAIR_PORT,'8798');
  assert.throws(()=>configureParallel({LOCALAPPDATA:'relative'}));
});

for (const [kind,version] of [['legacy without version',{}], ['pre-release with matching version but no live sync',{version:'1.10.0',pairPort:1}]]) {
test(kind+' only reads health and preserves existing pairing',async t=>{
  const routes=[];
  const old=http.createServer((req,res)=>{routes.push(req.method+' '+req.url);res.end(JSON.stringify({ok:true,ready:true,pid:12345,...version}));});
  await new Promise(resolve=>old.listen(0,'127.0.0.1',resolve));t.after(()=>old.close());
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'mobile-legacy-check-'));
  t.after(()=>fs.rmSync(home,{force:true,recursive:true}));
  const state=path.join(home,'state.json');fs.writeFileSync(state,'unchanged');
  const env={...process.env,CODEX_MOBILE_DATA:home,CODEX_MOBILE_PORT:String(old.address().port),CODEX_MOBILE_PAIR_PORT:'1'};
  const {stdout}=await execFile(process.execPath,[entry],{env,windowsHide:true});
  assert.match(stdout,/start-parallel\.cmd/);assert.doesNotMatch(stdout,/http:/);
  assert.deepEqual(routes,['GET /health']);assert.equal(fs.readFileSync(state,'utf8'),'unchanged');
});

}

test('running v1.10 bridge points to its actual local pairing page and checks port mismatch',async t=>{
  const f=await fixture({initial:null});t.after(()=>f.close());
  const env={...process.env,CODEX_MOBILE_PORT:new URL(f.url).port,CODEX_MOBILE_PAIR_PORT:new URL(f.pair).port};
  const {stdout}=await execFile(process.execPath,[entry],{env,windowsHide:true});
  assert.ok(stdout.includes(f.pair+'/pair'));assert.deepEqual(f.calls,[]);
  const page=await (await fetch(f.pair+'/pair')).text();assert.match(page,/v1\.10\.0 · 一次性连接码/);
  env.CODEX_MOBILE_PAIR_PORT='1';
  await assert.rejects(execFile(process.execPath,[entry],{env,windowsHide:true}),/配对端口/);
  assert.deepEqual(f.calls,[]);
});
