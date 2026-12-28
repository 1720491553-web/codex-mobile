'use strict';
// Fully disposable bridge. No real desktop, Codex RPC process, external network or account.
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { DatabaseSync } = require('node:sqlite');
const { createBridge } = require('../server');

async function fixture({ port = 0, token, initial = 'alpha', seed, stun = [], testOrigin, interfaces, tail } = {}) {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'codex-remote-test-'));
  const cwd = path.join(dataDir, '示例项目');
  const codexHome = path.join(dataDir, 'desktop');
  const other = path.join(dataDir, '第二个项目');
  for (const dir of [cwd, codexHome, other]) fs.mkdirSync(dir);
  const defaults = path.join(codexHome, 'config.toml');
  fs.writeFileSync(defaults, 'model = "sample-a" # desktop\r\nmodel_reasoning_effort = "medium"\r\n\r\n[profiles.demo]\r\nmodel = "profile-model"\r\n');
  const dbFile = path.join(codexHome, 'state_5.sqlite');
  const db = new DatabaseSync(dbFile);
  db.exec('PRAGMA journal_mode=WAL; CREATE TABLE threads(id TEXT PRIMARY KEY, name TEXT, title TEXT, preview TEXT, cwd TEXT, updated_at INTEGER, created_at INTEGER, archived INTEGER DEFAULT 0, archived_at INTEGER, model TEXT, reasoning_effort TEXT, thread_source TEXT)');
  const add = db.prepare('INSERT INTO threads(id,title,cwd,updated_at,created_at,archived,archived_at,model,reasoning_effort,thread_source) VALUES(?,?,?,?,?,?,?,?,?,?)');
  function insert(id, title, archived = false, model = 'sample-a', effort = 'medium', folder = cwd, source = null, time = 500) {
    add.run(id, title, folder, time, time, Number(archived), archived ? time : null, model, effort, source);
  }
  insert('alpha', '整理本周工作', false, 'sample-a', 'high');
  insert('beta', '旅行清单', false, 'sample-b', 'low', other);
  insert('gamma', '归档测试', true, 'sample-a', 'persistent');
  insert('internal', '隐藏条目', true, 'sample-b', 'medium', other, 'guardian_review');
  const document = path.join(cwd, '简报.md');
  fs.writeFileSync(document, '# 本周简报\n\n- 已整理项目资料\n- 明天复核交付清单\n');
  fs.copyFileSync(path.join(__dirname, '..', 'codex-cloud.png'), path.join(cwd, '示例图片.png'));
  const files = [document, path.join(cwd, '示例图片.png')].map(file => {
    const stat = fs.statSync(file);
    return { name: path.basename(file), path: file, size: stat.size, mtimeMs: stat.mtimeMs, rel: path.basename(file), change: 'new' };
  });
  const state = { currentThreadId: initial, cwd, token, threads: [], threadFiles: { alpha: { 'turn-alpha': files }} };
  if (seed) seed({ insert, db, cwd, state });
  fs.writeFileSync(path.join(dataDir, 'state.json'), JSON.stringify(state));
  const updates = new Map();
  const calls = [], busy = new Set(), slow = new Map();
  function thread(id) {
    const r = db.prepare('SELECT * FROM threads WHERE id=?').get(id);
    if (!r) throw new Error('thread not found');
    if (updates.has(id)) return structuredClone(updates.get(id));
    return { id, name: r.title, cwd: r.cwd, updatedAt: r.updated_at, model: r.model,
      status: { type: busy.has(id) ? 'active' : 'idle' },
      turns: [{ id: 'turn-' + id, status: busy.has(id) ? 'inProgress' : 'completed', items: [
        { type: 'userMessage', id: 'ask', content: [{ type: 'text', text: id === 'gamma' ? '帮我回顾这次讨论。' : '帮我整理这周的工作。' }] },
        { type: 'reasoning', id: 'summary', summary: ['核对项目记录，按时间整理。'] },
        { type: 'agentMessage', id: 'reply', text: id === 'gamma' ? '这是一条已归档的示例对话。' : '**本周进展**\n\n项目资料已经整理好了，明天可以复核交付清单。' },
      ] }] };
  }
  const models = [
    { id: 'sample-a', displayName: '示例模型 A', defaultEffort: 'medium', efforts: ['low','medium','high','xhigh','max','ultra','persistent'] },
    { id: 'sample-b', displayName: '示例模型 B', defaultEffort: 'medium', efforts: ['low','medium','high'] },
  ];
  const bridge = createBridge({ paths: { dataDir, cwd, codexHome }, port, pairPort: 0, host: '127.0.0.1', quiet: true, models, stun, testOrigin, interfaces,
    rpc: async (method, params) => {
      calls.push(method);
      if (method === 'thread/read') { if (slow.has(params.threadId)) await slow.get(params.threadId); return { thread: thread(params.threadId) }; }
      if (method === 'thread/turns/list') {
        if (tail) return tail(params, thread);
        return {data:thread(params.threadId).turns.slice(-params.limit).reverse()};
      }
      if (method === 'thread/list') return { data: ['alpha', 'beta', 'gamma'].map(thread) };
      if (method === 'plugin/list') return { marketplaces: [{ name: '示例目录', plugins: [{ id: 'test', name: '本地文档', enabled: true, interface: { shortDescription: '读取示例资料' } }] }] };
      if (method === 'skills/list') return { data: [{ cwd, skills: [{name:'示例技能', pluginId:'test', description:'整理项目文档与清单'}] }] };
      if (method === 'mcpServerStatus/list') return { data: [{ name:'示例服务', tools: { test: {name:'read', description:'读取示例'} } }] };
      if (method === 'thread/unsubscribe') return { status: 'ok' };
      throw new Error('Unsupported test RPC');
    } });
  let url, pair, headers;
  try {
    const { httpPort, pairPort } = await bridge.start();
    url = 'http://127.0.0.1:' + httpPort;
    pair = 'http://127.0.0.1:' + pairPort;
    const info = JSON.parse(fs.readFileSync(path.join(dataDir, 'state.json'), 'utf8'));
    headers = { 'x-token': info.token };
  } catch (error) {
    // A blocked loopback connection must not leave the test server running.
    await close();
    throw error;
  }
  function call(route, body) {
    const allowed = ['state','threads','archive','new','switch','settings','library','library/file','plugins','upload','preview','download','media'];
    if (!allowed.includes(route.split('?')[0])) throw new Error('Unexpected test route');
    return fetch(url + '/api/' + route, { headers, ...(body === undefined ? {} : { method: 'POST', body: JSON.stringify(body) }) });
  }
  async function api(route, body) {
    const r = await call(route, body);
    const j = await r.json();
    if (!r.ok) throw Object.assign(new Error(j.error), { status: r.status });
    return j;
  }
  async function events() {
    const ctrl = new AbortController();
    const res = await fetch(url + '/api/events', { headers, signal: ctrl.signal });
    const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
    let buffer = '';
    async function next(event, match = () => true) {
      const timer = setTimeout(() => ctrl.abort(), 4800);
      try {
        for (;;) {
          while (!buffer.includes('\n\n')) {
            const { done, value } = await reader.read();
            if (done) throw new Error('SSE ended');
            buffer += value;
          }
          const end = buffer.indexOf('\n\n');
          const frame = buffer.slice(0, end); buffer = buffer.slice(end + 2);
          const [name, payload] = frame.split('\n');
          if (name !== 'event: ' + event) continue;
          const value = JSON.parse(payload.slice(6));
          if (match(value)) return value;
        }
      } finally { clearTimeout(timer); }
    }
    return { next, close: () => ctrl.abort() };
  }
  async function close() {
    await bridge.close(); db.close();
    if (path.dirname(dataDir) === path.resolve(os.tmpdir()) && path.basename(dataDir).startsWith('codex-remote-test-')) {
      fs.rmSync(dataDir, { recursive: true, force: true, maxRetries: 4 });
    }
  }
  return { url, pair, headers, db, busy, slow, updates, thread, defaults, cwd, other, dataDir, events, call, api, calls, ...bridge, close };
}
module.exports = { fixture };
