'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {fixture}=require('./fixture');
const artifacts=require('../lib/artifacts');
const message=(id,phase)=>({type:'agentMessage',id,phase,text:'示例回复 '+id});
const changed=(id,name)=>({type:'fileChange',id,status:'completed',changes:[{path:name,kind:{type:'add'}}]});
const diff=(...names)=>names.map(name=>'diff --git a/'+name+' b/'+name+'\nnew file mode 100644\n--- /dev/null\n+++ b/'+name).join('\n');
async function setup(t,options){const f=await fixture(options);t.after(()=>f.close());return f;}
function write(f,...names){for(const name of names)fs.writeFileSync(path.join(f.cwd,name),'示例 '+name);}
test('legacy ownership uses only the matching turn, preserves original URL indices and keeps ambiguous files separate',()=>{
  const t={items:[{id:'a',turnId:'A',kind:'assistant'},{id:'b',turnId:'B',kind:'assistant'},
    {id:'c',turnId:'B',kind:'assistant'},{id:'d',turnId:'D',kind:'assistant',phase:'commentary'},
    {id:'e',turnId:'D',kind:'assistant',phase:'final_answer'},{id:'latest',turnId:'E',kind:'assistant'}],
    filesByTurn:{A:[{name:'one'}],B:[{name:'unclear'},{name:'two',assistantMessageId:'b'}],D:[{name:'report'}],orphan:[{name:'unknown'}]}};
  const {filesByTurn:x}=artifacts.snapshot(t);
  assert.equal(x.A[0].assistantMessageId,'a');assert.equal(x.B[0].assistantMessageId,'');assert.equal(x.B[1].assistantMessageId,'b');
  assert.equal(x.B[1].idx,1);assert.equal(x.D[0].assistantMessageId,'e');assert.equal(x.orphan[0].assistantMessageId,'');
  assert.equal(x.E,undefined);assert.deepEqual(t.filesByTurn.A,[{name:'one'}]);
});
test('historical and archived desktop changes bind per assistant and never take files from another thread',async t=>{
  const f=await setup(t);write(f,'first.txt','second.txt','third.txt','state.json');
  const th=f.thread('alpha');th.turns.push({id:'part',status:'completed',items:[changed('f1','first.txt'),message('one','commentary'),
    changed('f2','second.txt'),changed('f3','state.json'),changed('f4','../config.toml'),message('two','final_answer')]},
    {id:'next',status:'completed',items:[changed('f5','third.txt'),message('three')]});f.updates.set('alpha',th);
  const cur=(await f.api('state')).thread;
  assert.equal(cur.filesByTurn['turn-alpha'][0].assistantMessageId,'reply');
  assert.deepEqual(cur.filesByTurn.part.map(f=>[f.name,f.assistantMessageId,f.idx]),[['first.txt','one',0],['second.txt','two',1]]);
  assert.equal(cur.filesByTurn.next[0].assistantMessageId,'three');
  assert.equal(await (await f.call('preview?threadId=alpha&turnId=part&idx=1')).text(),'示例 second.txt');
  assert.equal(await (await f.call('download?threadId=alpha&turnId=part&idx=0')).text(),'示例 first.txt');
  await f.api('archive',{threadId:'alpha',archived:true});
  const archived=(await f.api('switch',{threadId:'alpha'})).thread;
  assert.ok(archived.readOnly && archived.archived);assert.deepEqual(archived.filesByTurn,cur.filesByTurn);
  const other=await f.api('switch',{threadId:'beta'});assert.deepEqual(other.thread.filesByTurn,{});
  assert.equal((await f.call('download?threadId=beta&turnId=part&idx=0')).status,404);
  assert.equal((await f.api('new',{})).thread,null);assert.ok(!f.calls.includes('turn/start'));
});
test('live diffs, delayed duplicates, new turns and SSE replay retain the original per-file owner',async t=>{
  const f=await setup(t);write(f,'first.txt','second.txt');
  const stream=await f.events();t.after(stream.close);const init=await stream.next('init');
  const emit=(type,turnId,payload)=>f.notify(type,{threadId:'alpha',turnId,...payload});
  emit('turn/started','run1',{turn:{id:'run1'}});
  emit('turn/diff/updated','run1',{diff:diff('first.txt')});
  emit('item/completed','run1',{item:message('answer1','commentary')});
  const first=await stream.next('livefiles',d=>d.files[0]?.assistantMessageId==='answer1');assert.equal(first.turnId,'run1');
  emit('turn/diff/updated','run1',{diff:diff('first.txt','second.txt')});
  emit('item/agentMessage/delta','run1',{itemId:'answer2',delta:'第二条回复'});
  emit('turn/completed','run1',{turn:{id:'run1',status:'completed'}});
  const completed=await stream.next('files');assert.equal(completed.files.length,2);
  const owners=Object.fromEntries(completed.files.map(x=>[x.name,x.assistantMessageId]));
  assert.deepEqual(owners,{'first.txt':'answer1','second.txt':'answer2'});
  emit('turn/completed','run1',{turn:{id:'run1',status:'completed'}});
  emit('turn/started','run2',{turn:{id:'run2'}});
  emit('turn/diff/updated','run1',{diff:diff('second.txt')});
  emit('turn/completed','run1',{turn:{id:'run1',status:'completed'}});
  emit('item/completed','run2',{item:message('answer3')});
  const now=(await f.api('state')).thread;
  assert.ok(now.busy);assert.equal(now.turnId,'run2');assert.equal(now.liveFiles.length,0);
  assert.equal(now.filesByTurn.run2,undefined);assert.deepEqual(now.filesByTurn.run1,completed.files);
  const replay=await fetch(f.url+'/api/events?poll=1&threadId=alpha&after='+init.cursor,{headers:f.headers}).then(r=>r.json());
  const frames=replay.frames.filter(x=>x.type==='files');assert.equal(frames.length,1);assert.deepEqual(JSON.parse(frames[0].data),completed);
  const stored=JSON.parse(fs.readFileSync(path.join(f.dataDir,'state.json'))).threadFiles;
  assert.deepEqual(stored.alpha.run1,completed.files);
});
test('read-only desktop follow promotes live artifacts once and does not repeat them on the next reply',async t=>{
  const f=await setup(t);write(f,'on-desktop.txt');const stream=await f.events();t.after(stream.close);await stream.next('init');
  const th=f.thread('alpha'),turn={id:'external1',status:'inProgress',items:[changed('c1','on-desktop.txt'),message('external-reply')]};
  f.updates.set('alpha',th);th.turns.push(turn);
  const active=await stream.next('init',v=>v.thread?.externalBusy);
  assert.equal(active.thread.liveFiles[0].assistantMessageId,'external-reply');assert.equal(active.thread.filesByTurn.external1,undefined);
  turn.status='completed';const done=await stream.next('init',v=>!v.thread?.externalBusy);
  assert.equal(done.thread.liveFiles.length,0);assert.equal(done.thread.filesByTurn.external1[0].assistantMessageId,'external-reply');
  th.turns.push({id:'external2',status:'completed',items:[message('later')]});
  await stream.next('item',v=>v.item.id==='later');const reloaded=(await f.api('state')).thread;
  assert.deepEqual(reloaded.filesByTurn,done.thread.filesByTurn);
  assert.ok(!f.calls.includes('thread/resume'));
});

test('repeated item IDs, cumulative owners and old live URLs stay isolated',async t=>{
  const f=await setup(t);write(f,'A.md','B.md','C.md');
  const stream=await f.events();t.after(stream.close);await stream.next('init');
  const emit=(type,turnId,payload)=>f.notify(type,{threadId:'alpha',turnId,...payload});
  emit('turn/started','one',{turn:{id:'one'}});
  emit('item/completed','one',{item:message('reply')});
  emit('turn/diff/updated','one',{assistantMessageId:'reply',diff:diff('A.md')});
  const first=(await stream.next('livefiles',d=>d.files.length===1)).files[0];
  const url='preview?threadId=alpha&turnId=__live&idx=0&liveId='+first.liveId;
  assert.equal(await (await f.call(url)).text(),'示例 A.md');
  emit('item/completed','one',{item:message('more')});
  emit('turn/diff/updated','one',{assistantMessageId:'more',diff:diff('A.md','B.md')});
  emit('turn/completed','one',{turn:{id:'one',status:'completed'}});
  const files=(await stream.next('files')).files;
  assert.deepEqual(Object.fromEntries(files.map(x=>[x.name,x.assistantMessageId])),{'A.md':'reply','B.md':'more'});
  emit('turn/started','two',{turn:{id:'two'}});
  emit('item/agentMessage/delta','two',{itemId:'reply',delta:'new text'});
  emit('turn/diff/updated','two',{assistantMessageId:'reply',diff:diff('C.md')});
  assert.equal((await f.call(url)).status,404);
  const cur=(await f.api('state')).thread;
  const byTurn=Object.fromEntries(cur.items.filter(i=>i.id==='reply').map(i=>[i.turnId,i.text]));
  assert.match(byTurn['turn-alpha'],/本周进展/);assert.equal(byTurn.one,'示例回复 reply');assert.equal(byTurn.two,'new text');
  assert.equal(cur.liveFiles[0].name,'C.md');assert.equal(cur.liveFiles[0].turnId,'two');
  assert.deepEqual(cur.filesByTurn.one,files);
});

test('fileChange without a turn diff handles renames and deletes before finalizing the reply',async t=>{
  const f=await setup(t);write(f,'A.txt','B.txt','deleted.txt','unrelated.txt');
  const stream=await f.events();t.after(stream.close);await stream.next('init');
  const turnId='only-events';
  const emit=(type,payload)=>f.notify(type,{threadId:'alpha',turnId,...payload});
  const item=it=>emit('item/completed',{item:it});
  emit('turn/started',{turn:{id:turnId}});
  item(changed('a','A.txt'));item(changed('b','deleted.txt'));
  item({type:'fileChange',id:'move',status:'completed',changes:[{path:'A.txt',kind:{type:'update',move_path:'B.txt'}},{path:'deleted.txt',kind:'delete'}]});
  item(message('output','final_answer'));
  const live=await stream.next('livefiles',d=>d.files.some(x=>x.assistantMessageId==='output'));
  assert.deepEqual(live.files.map(f=>f.name),['B.txt']);
  emit('turn/completed',{turn:{id:turnId,status:'completed'}});
  const final=await stream.next('files');assert.equal(final.turnId,turnId);
  assert.deepEqual(final.files.map(f=>[f.name,f.assistantMessageId,f.idx]),[['B.txt','output',0]]);
  assert.ok(!('liveId' in final.files[0]));
});

test('browser cards keep original indices through subsequent turns',()=>{
  const source=fs.readFileSync(path.join(__dirname,'../index.html'),'utf8');
  const rows=require('node:vm').runInNewContext('('+source.slice(source.indexOf('function artifactRows('),source.indexOf('function renderFiles('))+')');
  const it=(id,turnId,kind='assistant')=>({id,turnId,kind});
  const thread={items:[it('reply','A'),it('other','A'),it('reply','B'),it('u','C','user'),it('reply','C')],
    filesByTurn:{A:[{assistantMessageId:'other'},null,{assistantMessageId:'reply'},{}],B:[{}],missing:[{}]},
    busy:true,turnId:'C',liveFiles:[{turnId:'A'},{turnId:'C',assistantMessageId:'reply'}]};
  const placed=rows(thread);
  assert.equal(placed.get(0).files[0].idx,2);assert.equal(placed.get(1).files[0].idx,0);
  assert.equal(placed.get(2).files[0].turnId,'B');assert.equal(placed.get(-1).files.length,2);
  assert.equal(placed.get(4).live[0].idx,1);assert.equal(placed.get(4).files.length,0);
  thread.items.push(it('reply','D'));thread.turnId='D';
  assert.ok(!rows(thread).has(5));assert.equal(rows(thread).get(0).files[0].idx,2);
});
