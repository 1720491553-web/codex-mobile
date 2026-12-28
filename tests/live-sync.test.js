'use strict';
// Latency checks use an in-memory, disposable desktop only. No task submission or real accounts.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {setTimeout:delay} = require('node:timers/promises');
const fs = require('node:fs'), path = require('node:path');
const {fixture} = require('./fixture');
const {createDesktopFollower} = require('../desktop/connection/desktop-follow');
async function setup(t, opts) {
  const f = await fixture(opts); t.after(()=>f.close());
  const stream = await f.events(); t.after(stream.close);
  const init = await stream.next('init'); assert.equal(init.liveSync,1);
  return {f,stream,init};
}
async function poll(f,cursor,id='alpha') {
  const response = await fetch(f.url+'/api/events?poll=1&threadId='+id+'&after='+cursor, {headers:f.headers});
  assert.equal(response.status,200); return response.json();
}
function measure(t, label, start) {
  const ms=Math.round(performance.now()-start); t.diagnostic(label+' '+ms+' ms');
  assert.ok(ms < 1000, label+' took '+ms+' ms');
}
test('desktop task begins while the phone is watching: read-only, diff-only and live completion',async t=>{
  const {f,stream} = await setup(t);
  const th=f.thread('alpha');f.updates.set('alpha',th);
  const turn = {id:'desktop-demo',status:'inProgress',items:[{type:'agentMessage',id:'display',text:'已读'}]};
  let start=performance.now();th.turns.push(turn);
  const open=await stream.next('init',x=>x.thread?.externalBusy);measure(t,'Desktop begins',start);
  assert.ok(open.thread.readOnly && !open.thread.busy); assert.equal(open.thread.items.at(-1).text,'已读');
  start=performance.now();turn.items[0].text+='第一份文件';
  const event=await stream.next('delta');measure(t,'Desktop delta',start);
  assert.equal(event.threadId,'alpha'); assert.equal(event.itemId,'display');assert.equal(event.delta,'第一份文件');
  turn.items[0].text='修订后的说明';
  const corrected=await stream.next('item'); assert.equal(corrected.item.text,'修订后的说明');
  start=performance.now();turn.status='completed';
  const end=await stream.next('init',x=>!x.thread?.externalBusy);measure(t,'Desktop finished',start);
  assert.equal(end.thread.readOnly,false);assert.equal(end.thread.items.filter(n=>n.id==='display').length,1);
  assert.ok(f.calls.every(s=>['thread/read','thread/turns/list'].includes(s)));
});
test('a first delta without a started event remains visible; overlap and expired replay are bounded',async t=>{
  const {f,stream,init} = await setup(t);
  const arg={threadId:'alpha',turnId:'test-turn',itemId:'test-output'};
  f.notify('turn/started',{threadId:'alpha',turn:{id:arg.turnId}});
  const start=performance.now();f.notify('item/agentMessage/delta',{...arg,delta:'你好 🌱'});
  const created=await stream.next('item');assert.equal(created.item.text,'');assert.equal(created.item.id,arg.itemId);
  assert.equal((await stream.next('delta')).delta,'你好 🌱');measure(t,'Mobile task first delta',start);
  const recovered=await poll(f,init.cursor);assert.equal(recovered.reset,false);
  assert.deepEqual(recovered.frames.map(x=>x.type),['turn','item','delta']);
  const cursor=recovered.frames.at(-1).id;
  assert.equal(JSON.parse(recovered.frames.at(-1).data).delta,'你好 🌱');
  assert.equal((await poll(f,cursor)).frames.length,0);
  assert.ok((await poll(f,cursor,'beta')).reset);assert.ok((await poll(f,'bad')).reset);
  for(let i=0;i<150;i++) f.notify('item/agentMessage/delta',{...arg,delta:'中'});
  const page=await poll(f,cursor);assert.equal(page.more,true);assert.equal(page.frames.length,128);
  const rest=await poll(f,page.frames.at(-1).id);assert.equal(rest.frames.length,22);assert.equal(rest.more,false);
  assert.equal((await fetch(f.url+'/api/events?poll=1&after='+cursor)).status,401);
  for(let i=0;i<1025;i++) f.notify('item/agentMessage/delta',{...arg,delta:'x'});
  assert.ok((await poll(f,cursor)).reset);
});
test('no polling for archived or unobserved threads; older desktops use read-only history',async t=>{
  const {f,stream}=await setup(t,{tail(){throw Error('method not found');}});
  f.busy.add('alpha');const init=await stream.next('init',v=>v.thread?.externalBusy);assert.ok(init.thread.readOnly);
  assert.equal(f.calls.filter(c=>c==='thread/turns/list').length,1);
  f.busy.delete('alpha');await stream.next('init',v=>!v.thread?.externalBusy);
  stream.close();await delay(120);const calls=f.calls.length;await delay(600);assert.equal(f.calls.length,calls);
  const archived=await setup(t,{initial:null});await archived.f.api('switch',{threadId:'gamma'});
  await archived.stream.next('init',v=>v.thread?.archived);await delay(550);
  assert.ok(!archived.f.calls.includes('thread/turns/list'));
});
test('a stale desktop read cannot overwrite another selection or compete with itself',async()=>{
  let release, calls=0, applied=0; const thread={id:'alpha'}, a={thread,version:1,revision:1};
  const watcher=createDesktopFollower({home:__dirname,current:()=>a,apply(){applied++;},rpc(){calls++;return new Promise(resolve=>release=resolve);}});
  const first=watcher.poll();await watcher.poll();assert.equal(calls,1);a.version++;
  release({data:[{id:'expired',items:[],status:'completed'}]});await first;
  assert.equal(applied,0);watcher.close();
});
test('event delivery continues while a large workspace is being indexed',async t=>{
  const {f,stream}=await setup(t);
  for(let i=0;i<55;i++) {
    const dir=path.join(f.cwd,'batch-'+i);fs.mkdirSync(dir);
    for(let j=0;j<8;j++)fs.writeFileSync(path.join(dir,'note-'+j+'.txt'),'demo');
  }
  const scan=f.api('library?refresh=1');await delay(3);const start=performance.now();
  f.notify('item/agentMessage/delta',{threadId:'alpha',turnId:'test',itemId:'while-scanning',delta:'同步'});
  assert.equal((await stream.next('delta')).delta,'同步');measure(t,'Concurrent scan',start);await scan;
});
test('a detached task reported as interrupted stays read-only until the matching terminal event',async t=>{
  const {f,stream}=await setup(t);
  const dir=path.join(f.dataDir,'desktop','sessions','2026','01','01');fs.mkdirSync(dir,{recursive:true});
  const file=path.join(dir,'rollout-demo-alpha.jsonl');
  const write=(type,id)=>fs.appendFileSync(file,JSON.stringify({type:'event_msg',payload:{type,turn_id:id}})+'\n');
  const th=f.thread('alpha');th.path=file;th.status.type='notLoaded';f.updates.set('alpha',th);
  const saved={id:'detached',status:'interrupted',completedAt:null,items:[{id:'cmd',type:'commandExecution',status:'inProgress',command:'sample'}]};
  th.turns.push(saved);write('task_started',saved.id);
  const state=await f.api('state');assert.ok(state.thread.externalBusy && state.thread.readOnly);
  assert.equal(state.thread.items.at(-1).status,'inProgress');
  await assert.rejects(f.api('settings',{threadId:'alpha',effort:'low'}),{status:409});
  await assert.rejects(f.api('archive',{threadId:'alpha',archived:true}),{status:409});
  write('task_complete','other');saved.items.push({type:'agentMessage',id:'new',text:'外部进度'});
  const start=performance.now();assert.equal((await stream.next('item',d=>d.item?.id==='new')).item.text,'外部进度');measure(t,'Detached history',start);
  assert.ok((await f.api('state')).thread.externalBusy);
  write('turn_aborted',saved.id);
  const off=await stream.next('init',d=>!d.thread?.externalBusy);assert.equal(off.thread.readOnly,false);
  assert.equal(off.thread.items.filter(n=>n.id==='new').length,1);
});
test('a stale timestamp cannot hide new desktop data, even after a long idle period',async t=>{
  const {f,stream}=await setup(t);const dir=path.join(f.dataDir,'desktop','sessions');fs.mkdirSync(dir);
  const th=f.thread('alpha');th.path=path.join(dir,'rollout-demo-alpha.jsonl');fs.writeFileSync(th.path,'');f.updates.set('alpha',th);
  await f.api('state');await delay(560);const start=performance.now();
  th.turns.push({id:'instant',status:'inProgress',items:[{id:'woke',type:'agentMessage',text:'new'}]});
  const snapshot=await stream.next('init',d=>d.thread?.externalBusy);
  measure(t,'Same file metadata',start);assert.equal(snapshot.thread.items.at(-1).id,'woke');
});
test('no saved file yet: a late first turn still reaches an observer through a read-only request',async()=>{
  const thread={id:'warmup',hasRollout:false},calls=[];let last;
  const w=createDesktopFollower({home:__dirname,current:()=>({thread,version:2,revision:3}),
    rpc(method){calls.push(method);return {thread:{id:'warmup',turns:[{id:'first',items:[],status:'inProgress'}]}};},
    apply(t,turns,full,active){last={id:turns.at(-1).id,full,active};}});
  await w.poll();w.close();assert.equal(thread.hasRollout,true);assert.deepEqual(calls,['thread/read']);
  assert.deepEqual(last,{id:'first',full:true,active:true});
});
test('lifecycle hint ignores other files, stale abandoned runs, mismatched IDs and message text',async t=>{
  const {desktopRunning}=require('../desktop/connection/desktop-follow');
  const f=await fixture();t.after(()=>f.close());const home=path.join(f.dataDir,'desktop');const dir=path.join(home,'sessions');fs.mkdirSync(dir);
  const file=path.join(dir,'rollout-demo-alpha.jsonl'),outside=path.join(home,'rollout-demo-alpha.jsonl');
  const turn={id:'T',status:'interrupted'};const check=(name=file)=>desktopRunning(home,name,'alpha',turn);
  const lifecycle=JSON.stringify({type:'event_msg',payload:{type:'task_started',turn_id:'T'}})+'\n';
  fs.writeFileSync(file,JSON.stringify({type:'response_item',payload:{type:'task_started',turn_id:'T'}})+'\n');assert.equal(await check(),false);
  fs.writeFileSync(file,lifecycle);fs.writeFileSync(outside,lifecycle);assert.equal(await check(),true);assert.equal(await check(outside),false);
  assert.equal(await desktopRunning(home,file,'beta',turn),false);assert.equal(await desktopRunning(home,file,'alpha',{...turn,id:'X'}),false);
  fs.utimesSync(file,1,1);assert.equal(await check(),false);
});
