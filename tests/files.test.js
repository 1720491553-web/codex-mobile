'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const { fixture } = require('./fixture');

async function setup(t) {
  const bridge = await fixture();
  t.after(() => bridge.close());
  return bridge;
}

test('uploads preserve UTF-8 and handle duplicate and empty files', async t => {
  const f = await setup(t);
  const name = '进度.txt';
  const send = text => f.api('upload', { name, dataBase64: Buffer.from(text).toString('base64') });
  const first = await send('第一份');
  const second = await send('第二份');
  assert.notEqual(first.path, second.path);
  assert.equal(first.rel, 'chat-uploads/' + name);
  assert.equal(fs.readFileSync(first.path, 'utf8'), '第一份');
  assert.equal(fs.readFileSync(second.path, 'utf8'), '第二份');
  await assert.rejects(send(''), { status: 400 });
  const library = await f.api('library?refresh=1');
  const file = library.items.find(item => item.name === name);
  assert.equal(file.source, 'workspace');
  const response = await f.call('library/file?dl=1&key=' + encodeURIComponent(file.key));
  assert.equal(await response.text(), '第一份');
});

test('preview and download agree and turn artifacts belong to the selected thread', async t => {
  const f = await setup(t);
  const params = '?threadId=alpha&turnId=turn-alpha&idx=0';
  const preview = await f.call('preview' + params);
  const download = await f.call('download' + params);
  assert.equal(preview.status, 200);
  assert.equal(download.status, 200);
  assert.match(preview.headers.get('Content-Disposition'), /^inline/);
  assert.match(download.headers.get('Content-Disposition'), /^attachment/);
  const text = await preview.text();
  assert.match(text, /本周简报/);
  assert.equal(await download.text(), text);
  const other = await f.call('preview?threadId=beta&turnId=turn-alpha&idx=0');
  assert.equal(other.status, 404);
  const library = await f.api('library');
  const image = library.items.find(item => item.name === '示例图片.png');
  assert.equal(image.source, 'artifact');
  assert.equal(image.isImage, true);
});

test('plugins, skills and MCP tools are listed with descriptions without running a task', async t => {
  const f = await setup(t);
  const result = await f.api('plugins?refresh=1');
  assert.deepEqual(result.counts, { plugins: 1, skills: 1, mcp: 1 });
  assert.equal(result.plugins[0].enabled, true);
  assert.equal(result.skills[0].name, '示例技能');
  assert.equal(result.mcp[0].tools[0].description, '读取示例');
  assert.deepEqual(f.calls.sort(), ['mcpServerStatus/list', 'plugin/list', 'skills/list']);
});

test('private deployment files stay out of the library and previous workspace keys expire',async t=>{
  const f=await setup(t),path=require('node:path');
  const names=['relay-config.json','relay-client.json','paired-devices.json','task-index.json','local.jks','.env.local','config.dpapi'];
  for(const n of [...names,'notes.txt'])fs.writeFileSync(path.join(f.cwd,n),'fixture');
  const list=await f.api('library?refresh=1');assert.ok(!list.items.some(x=>names.includes(x.name)));
  const key=list.items.find(x=>x.name==='notes.txt').key;
  await f.api('settings',{cwd:f.other});
  assert.equal((await f.call('library/file?key='+encodeURIComponent(key))).status,404);
});
