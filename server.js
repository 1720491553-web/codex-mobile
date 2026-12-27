// Codex 远程 ‧ Node.js 桥接服务。只依赖 Node 内置模块。
'use strict';
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const crypto = require('node:crypto');
const { spawn } = require('node:child_process');
const config = require('./lib/config');
const { cleanThreadCwd, createThreadStore } = require('./lib/thread-store');

// Tests inject an in-process, metadata-only RPC endpoint and isolated directories.
function createBridge(options = {}) {
const DIR = __dirname;
const paths = options.paths || config.localPaths(DIR);
const { dataDir, codexHome, executable: CODEX } = paths;
const STATE_FILE = path.join(dataDir, 'state.json');
const LOG_FILE = path.join(dataDir, 'server.log');
const CONFIG_FILE = path.join(codexHome, 'config.toml');
const PORT = options.port ?? Number(process.env.CODEX_MOBILE_PORT || 8787);
const PAIR_PORT = options.pairPort ?? Number(process.env.CODEX_MOBILE_PAIR_PORT || 8788);
const HOST = options.host || process.env.CODEX_MOBILE_HOST || '0.0.0.0';
const BRIDGE_DIR = DIR;
fs.mkdirSync(dataDir, { recursive: true });
let closing = false;
function log(...a) {
  if (options.quiet) return;
  const entry = a.map(x => typeof x === 'string' ? x : JSON.stringify(x)).join(' ')
    .replace(/([?&#]t=)[^&\s]*/gi, '$1[redacted]');
  const line = '[' + new Date().toISOString() + '] ' + entry;
  try { fs.appendFileSync(LOG_FILE, line + '\n', 'utf8'); } catch {}
  try { console.log(line); } catch {}
}
const state = config.loadState(STATE_FILE, paths.cwd);
function saveState() {
  try { config.writeAtomic(STATE_FILE, JSON.stringify(state, null, 2)); }
  catch (e) { log('state save failed', e.message); }
}
const store = createThreadStore(codexHome, log);
const readThreadIndex = store.readIndex;
let index = readThreadIndex();
const T = new Map(), remoteStatus = new Map(), clients = new Set(), pendingArchives = new Set();
let selection = 0, selectionOp = 0, pendingSend = false;
const archivedNotice = '这条对话已归档，取消归档后即可继续。';
function resetSelection() {
  state.currentThreadId = null;
  state.effort = state.defaultEffort;
  state.model = state.defaultModel;
  selection++;
}
function defaultSettings() {
  try {
    if (!fs.existsSync(CONFIG_FILE)) return false;
    const cfg = config.readDefaults(CONFIG_FILE);
    const before = [state.defaultModel, state.defaultEffort, state.model, state.effort].join('|');
    if (cfg.model) state.defaultModel = cfg.model;
    if (cfg.effort) state.defaultEffort = cfg.effort;
    if (!state.currentThreadId) { state.effort = state.defaultEffort; state.model = state.defaultModel; }
    return before !== [state.defaultModel, state.defaultEffort, state.model, state.effort].join('|');
  } catch (e) { log('read desktop config failed', e.message); return false; }
}
function isArchived(id) { return !!index.map[id]?.archived; }
function isRunning(id) { return !!(T.get(id)?.busy || T.get(id)?.externalBusy || remoteStatus.get(id)); }
function attachThreadPrefs(t, row = index.map[t.id]) {
  if (row) {
    t.model = row.model || state.defaultModel;
    t.effort = row.effort || state.defaultEffort;
    t.archived = row.archived;
  }
  if (!t.model) t.model = state.defaultModel;
  if (!t.effort) t.effort = state.defaultEffort;
}
function syncCurrentPrefs(t) {
  if (t && t.id !== state.currentThreadId) return false;
  if (t) attachThreadPrefs(t);
  const row = index.map[state.currentThreadId];
  const effort = t?.effort || row?.effort || state.defaultEffort;
  const model = t?.model || row?.model || state.defaultModel;
  const changed = effort !== state.effort || model !== state.model;
  state.effort = effort; state.model = model;
  return changed;
}
function threadListsPayload() {
  const active = new Map();
  function describe(m) {
    const p = index.map[m.id] || {};
    const live = T.get(m.id);
    return {
      id: m.id, title: live?.title || m.title || p.title || '新对话', cwd: cleanThreadCwd(p.cwd || m.cwd),
      updatedAt: Math.max(p.updatedAt || 0, m.updatedAt || 0), createdAt: p.createdAt || m.createdAt || 0,
      busy: isRunning(m.id), live: !!live, archived: !!p.archived, archivedAt: p.archivedAt || 0,
      model: p.model || live?.model || null, effort: p.effort || live?.effort || null,
    };
  }
  for (const m of [...index.active, ...state.threads]) {
    if (!isArchived(m.id)) active.set(m.id, describe(m));
  }
  return { threads: [...active.values()].sort((a, b) => b.updatedAt - a.updatedAt),
    archived: index.archived.map(describe), currentThreadId: state.currentThreadId, selection };
}
function broadcastThreads() { broadcast('threads', threadListsPayload()); }
function settingsPayload() {
  return { cwd: state.cwd, effort: state.effort, model: state.model, defaultEffort: state.defaultEffort,
    defaultModel: state.defaultModel, models: modelCache, userName: state.userName, appName: state.appName,
    threadId: state.currentThreadId, selection };
}
function publishSettings() { broadcast('settings', settingsPayload()); }
function publishSelection(t) {
  broadcastThreads(); publishSettings();
  broadcast('init', { ready: appReady, state: pubState(), thread: pubThread(t), serverTime: Date.now() });
}
function metaFrom(row) {
  return { id: row.id, title: row.title || '新对话', cwd: row.cwd, updatedAt: row.updatedAt, createdAt: row.createdAt, titled: true };
}
function snapshotSignature(db) {
  return JSON.stringify([db.active, db.archived].map(rows => rows.map(r => [r.id, r.archivedAt, r.model, r.effort, r.title, r.cwd])));
}
let indexSignature = snapshotSignature(index);
function refreshIndex(force = false) {
  const next = readThreadIndex();
  if (!next.available) return false;
  const previous = index, signature = snapshotSignature(next);
  index = next;
  if (!force && signature === indexSignature) return true;
  indexSignature = signature;
  const id = state.currentThreadId;
  const current = T.get(id);
  const wasArchived = !!previous.map[id]?.archived;
  const nowArchived = isArchived(id);
  const metadata = state.threads.length;
  state.threads = state.threads.filter(x => !isArchived(x.id));
  for (const r of previous.archived) {
    const row = next.map[r.id];
    if (row && !row.archived && !metaOf(r.id)) state.threads.unshift(metaFrom(row));
  }
  for (const [key, t] of T) {
    const row = index.map[key];
    if (!row) continue;
    if (previous.map[key]?.title !== row.title) {
      t.title = row.title;
      const meta = metaOf(key); if (meta) meta.title = row.title;
    }
    attachThreadPrefs(t, row);
  }
  // A thread opened for archive reading must survive unrelated archive changes.
  const leave = id && nowArchived && !wasArchived && !current?.busy;
  if (leave) {
    resetSelection();
    if (current) releaseThread(id).catch(e => log('archive release', e.message));
  }
  const changed = syncCurrentPrefs(leave ? null : current);
  if (leave || changed || force || metadata !== state.threads.length || wasArchived !== nowArchived) saveState();
  if (leave || (wasArchived && !nowArchived && current)) publishSelection(leave ? null : current);
  else { broadcastThreads(); if (changed || force) publishSettings(); }
  return true;
}
let dbWatcher, poll, pendingRefresh;
function queueSync() {
  if (pendingRefresh || closing) return;
  pendingRefresh = setTimeout(() => { pendingRefresh = null; refreshIndex(); }, 180);
  pendingRefresh.unref();
}
function watchDesktop() {
  const apply = () => { if (defaultSettings()) { saveState(); publishSettings(); } };
  fs.watchFile(CONFIG_FILE, { interval: 1000, persistent: false }, apply);
  try {
    dbWatcher = fs.watch(codexHome, { persistent: false }, (_, name) => {
      if (name && /^state_\d+\.sqlite(?:-wal)?$/.test(name)) queueSync();
    });
    dbWatcher.on('error', () => dbWatcher.close());
  } catch {}
  poll = setInterval(() => { if (clients.size || state.currentThreadId) refreshIndex(); }, 2000);
  poll.unref();
}
defaultSettings();
state.threads = state.threads.filter(x => !isArchived(x.id));
if (state.currentThreadId && isArchived(state.currentThreadId)) resetSelection();
if (state.currentThreadId && index.map[state.currentThreadId]) syncCurrentPrefs();
saveState();

// ---------------- 会话运行状态 ----------------
function threadRuntime(id, cwd) {
  let t = T.get(id);
  if (!t) {
    t = { id, cwd: cwd || state.cwd, title: '', model: null, effort: null, items: [], itemIndex: new Map(), busy: false, turnId: null, startedAt: null, error: null, notice: null, tokenUsage: null, itemsLoaded: false, snapshotBefore: null, filesByTurn: state.threadFiles[id] || {}, liveFiles: [], liveMap: new Map(), liveTimer: null, hasTurnDiff: false, turnDiffFiles: [], attached: false, readOnly: false, hasRollout: false, releaseTimer: null };
    T.set(id, t);
  }
  return t;
}
function metaOf(id) { return state.threads.find(x => x.id === id); }
function pubThread(t) {
  if (!t) return null;
  const archived = !!(t.archived || isArchived(t.id));
  return { id: t.id, cwd: cleanThreadCwd(t.cwd), title: t.title || metaOf(t.id)?.title || '新对话',
    busy: t.busy, externalBusy: !!t.externalBusy, turnId: t.turnId, startedAt: t.startedAt, error: t.error,
    notice: archived ? archivedNotice : t.notice, readOnly: archived || !!t.readOnly || !!t.externalBusy, archived,
    tokenUsage: t.tokenUsage, effort: t.effort || state.defaultEffort, model: t.model || state.defaultModel,
    items: t.items, filesByTurn: t.filesByTurn, liveFiles: t.busy ? (t.liveFiles || []) : [] };
}
function pubState() { return { ...settingsPayload(), ...threadListsPayload() }; }
function activeCwd() { return cleanThreadCwd(T.get(state.currentThreadId)?.cwd || index.map[state.currentThreadId]?.cwd || state.cwd); }

// ---------------- 文件快照（用于识别任务产物） ----------------
const IGNORE_DIRS = new Set(['node_modules', '.git', '__pycache__', '.venv', 'venv', '.cache', '.idea', '.vscode', 'android-tools', 'cache']);
let _scanTruncated = false;
function scanFiles(root) {
  const map = new Map();
  const start = Date.now();
  let visited = 0;
  let truncated = false;
  const stack = [{ dir: root, rel: '', depth: 0 }];
  while (stack.length) {
    const { dir, rel, depth } = stack.pop();
    if (visited > 40000 || Date.now() - start > 6000) { truncated = true; break; }
    let ents;
    try { ents = fs.readdirSync(dir, { withFileTypes: true }); } catch (e) { continue; }
    for (const e of ents) {
      visited++;
      const full = path.join(dir, e.name);
      if (full.startsWith(BRIDGE_DIR)) continue;
      if (e.isSymbolicLink()) continue;
      if (e.isDirectory()) {
        if (e.name.startsWith('.') || IGNORE_DIRS.has(e.name)) continue;
        if (depth >= 9) continue;
        stack.push({ dir: full, rel: rel ? rel + '/' + e.name : e.name, depth: depth + 1 });
      } else if (e.isFile()) {
        try {
          const st = fs.statSync(full);
          if (st.size > 300 * 1024 * 1024) continue;
          map.set(full, { mtimeMs: st.mtimeMs, size: st.size, rel: rel ? rel + '/' + e.name : e.name });
        } catch (err) {}
      }
    }
  }
  map.complete = !truncated;
  return map;
}
// 只认 Codex 本回合真实改动的文件（turn/diff/updated），不把同文件夹里别的会话产物算进来
function filesFromUnifiedDiff(diff, cwd) {
  if (!diff) return [];
  const normRel = (raw) => {
    let r = String(raw || '').trim();
    if (!r || r === '/dev/null') return '';
    if (r.startsWith('"') && r.endsWith('"')) { try { r = JSON.parse(r); } catch (e) { r = r.slice(1, -1); } }
    r = r.replace(/^[ab]\//, '').replace(/\\/g, '/');
    if (r === '/dev/null') return '';
    return r;
  };
  const lines = String(diff).split(/\r?\n/);
  const entries = []; // { rel, change, hasHunk }
  let cur = null;
  let pendingNew = false;
  for (const ln of lines) {
    if (/^diff --git /.test(ln)) {
      const m = ln.match(/^diff --git a\/(.+?) b\/(.+)$/);
      const rel = m ? normRel(m[2]) : '';
      cur = rel ? { rel, change: 'modified', hasHunk: false } : null;
      if (cur) entries.push(cur);
      pendingNew = false; continue;
    }
    if (!cur) continue;
    if (/^new file mode /.test(ln)) { pendingNew = true; cur.change = 'new'; continue; }
    if (/^deleted file mode /.test(ln)) { cur.deleted = true; continue; }
    if (ln.startsWith('--- ')) { pendingNew = ln.trim() === '--- /dev/null' || cur.change === 'new'; continue; }
    if (ln.startsWith('+++ ')) {
      const rel = normRel(ln.slice(4));
      if (rel) { cur.rel = rel; cur.change = pendingNew ? 'new' : 'modified'; cur.hasHunk = true; }
      pendingNew = false; continue;
    }
    if (/^Binary files /.test(ln)) cur.hasHunk = true;
  }
  const out = [];
  const seen = new Set();
  for (const e of entries) {
    if (!e || e.deleted || !e.rel) continue;
    const full = path.resolve(cwd || state.cwd, e.rel);
    if (seen.has(full)) continue; seen.add(full);
    let st;
    try { st = fs.statSync(full); if (!st.isFile() || st.size > 300 * 1024 * 1024) continue; } catch (err) { continue; }
    out.push({ path: full, rel: e.rel, name: path.basename(full), size: st.size, mtimeMs: st.mtimeMs, change: e.change });
  }
  out.sort((x, y) => y.mtimeMs - x.mtimeMs);
  return out.slice(0, 80);
}
function diffFiles(before, after) {
  const out = [];
  for (const [full, a] of after) {
    const b = before.get(full);
    if (!b) out.push({ path: full, rel: a.rel, name: path.basename(full), size: a.size, mtimeMs: a.mtimeMs, change: 'new' });
    else if (Math.abs(a.mtimeMs - b.mtimeMs) > 1 || a.size !== b.size) out.push({ path: full, rel: a.rel, name: path.basename(full), size: a.size, mtimeMs: a.mtimeMs, change: 'modified' });
  }
  out.sort((x, y) => y.mtimeMs - x.mtimeMs);
  return out.slice(0, 80);
}

// ---------------- 过程产物实时同步（回合进行中就推给手机） ----------------
const IMG_EXT = new Set(['.png', '.jpg', '.jpeg', '.gif', '.webp', '.bmp', '.svg', '.ico', '.avif']);
const TEXT_EXT = new Set(['.txt', '.md', '.markdown', '.json', '.js', '.mjs', '.cjs', '.ts', '.tsx', '.jsx', '.py', '.html', '.htm', '.css', '.scss', '.csv', '.log', '.yml', '.yaml', '.xml', '.ini', '.toml', '.sh', '.ps1', '.bat', '.cmd', '.sql', '.java', '.c', '.cpp', '.h', '.rs', '.go', '.vue', '.svelte']);
const MIME = { '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.gif': 'image/gif', '.webp': 'image/webp', '.bmp': 'image/bmp', '.svg': 'image/svg+xml', '.ico': 'image/x-icon', '.avif': 'image/avif', '.pdf': 'application/pdf', '.txt': 'text/plain; charset=utf-8', '.md': 'text/plain; charset=utf-8', '.json': 'application/json; charset=utf-8', '.js': 'text/plain; charset=utf-8', '.ts': 'text/plain; charset=utf-8', '.py': 'text/plain; charset=utf-8', '.html': 'text/plain; charset=utf-8', '.css': 'text/plain; charset=utf-8', '.csv': 'text/plain; charset=utf-8', '.log': 'text/plain; charset=utf-8', '.yml': 'text/plain; charset=utf-8', '.yaml': 'text/plain; charset=utf-8', '.xml': 'text/plain; charset=utf-8', '.toml': 'text/plain; charset=utf-8' };
function makeLiveFile(full, a, change, turnId) {
  const ext = path.extname(full).toLowerCase();
  const f = { path: full, rel: a.rel, name: path.basename(full), size: a.size, mtimeMs: a.mtimeMs, change, turnId: turnId || 'live', isImage: IMG_EXT.has(ext) };
  if (TEXT_EXT.has(ext) && a.size <= 200 * 1024) {
    try {
      const fd = fs.openSync(full, 'r');
      const buf = Buffer.alloc(Math.min(a.size, 2400));
      fs.readSync(fd, buf, 0, buf.length, 0);
      fs.closeSync(fd);
      f.snippet = buf.toString('utf8').replace(/\u0000/g, '').slice(0, 1500);
    } catch (e) {}
  }
  return f;
}
function clearLive(t) {
  if (t.liveTimer) { clearInterval(t.liveTimer); t.liveTimer = null; }
  t.liveFiles = []; t.liveMap = new Map();
}
function pollLive(t) {
  if (!t.busy || !t.snapshotBefore || t.snapshotBefore.complete === false) return;
  let after;
  try { after = scanFiles(t.cwd); } catch (e) { return; }
  if (after.complete === false) return;
  const turnStart = t.startedAt || Date.now();
  let changed = false;
  for (const [full, a] of after) {
    if (a.mtimeMs < turnStart - 2000) continue; // 只把本回合开始之后动过的文件算作过程产物
    const b = t.snapshotBefore.get(full);
    let change = null;
    if (!b) change = 'new';
    else if (Math.abs(a.mtimeMs - b.mtimeMs) > 1 || a.size !== b.size) change = 'modified';
    if (!change) continue;
    const prev = t.liveMap.get(full);
    if (prev && Math.abs(prev.mtimeMs - a.mtimeMs) <= 1 && prev.size === a.size) continue;
    t.liveMap.set(full, makeLiveFile(full, a, change, t.turnId));
    changed = true;
  }
  if (changed) {
    t.liveFiles = Array.from(t.liveMap.values()).sort((x, y) => y.mtimeMs - x.mtimeMs).slice(0, 60);
    broadcast('livefiles', { threadId: t.id, files: t.liveFiles });
    log('live files', t.id, t.liveFiles.length);
  }
}
function startLiveWatch(t) {
  if (t.liveTimer) { clearInterval(t.liveTimer); t.liveTimer = null; }
  t.liveFiles = []; t.liveMap = new Map();
  if (!t.busy || !t.snapshotBefore) return;
  t.liveTimer = setInterval(() => {
    if (!t.busy) { clearLive(t); return; }
    pollLive(t);
  }, 1200);
  if (t.liveTimer.unref) t.liveTimer.unref();
}

// ---------------- app-server 管理 ----------------
let child = null, rpcId = 1, pending = new Map(), appReady = false, modelCache = [], booting = false;
let pluginCache = { at: 0, plugins: [], skills: [], mcp: [], errors: [], assets: new Map() };
let pluginLoading = null;
let libraryExtras = new Map();
let libraryCache = { at: 0, items: [] };

function startAppServer() {
  child = spawn(CODEX, ['app-server', '--listen', 'stdio://'], {
    cwd: state.cwd,
    env: { ...process.env, CODEX_HOME: codexHome },
    stdio: ['pipe', 'pipe', 'pipe'],
    windowsHide: true,
  });
  const instance = child;
  let buf = '';
  child.stdout.setEncoding('utf8');
  child.stdout.on('data', d => {
    if (child !== instance) return;
    buf += d;
    let idx;
    while ((idx = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, idx).trim();
      buf = buf.slice(idx + 1);
      if (!line) continue;
      let msg;
      try { msg = JSON.parse(line); } catch (e) { log('non-json', line.slice(0, 200)); continue; }
      onMessage(msg);
    }
  });
  child.stderr.on('data', d => { const s = d.toString(); if (s.trim()) log('[stderr]', s.slice(0, 1200)); });
  child.on('error', e => log('app-server error', e.message));
  child.stdin.on('error', e => log('app-server stdin', e.message));
  child.on('close', (code, sig) => {
    if (closing || instance !== child) return;
    log('app-server exit', code, sig);
    appReady = false; booting = false;
    for (const [, p] of pending) { try { p.rej(new Error('app-server exited')); } catch (e) {} }
    pending.clear();
    broadcast('bridge', { online: false });
    setTimeout(() => { if (!closing && !booting && instance === child) boot(); }, 3000).unref();
  });
  return child;
}
function sendRaw(obj) { try { child.stdin.write(JSON.stringify(obj) + '\n'); } catch (e) { log('stdin write fail', String(e)); } }
function rpc(method, params, timeoutMs = 180000) {
  if (options.rpc) return options.rpc(method, params);
  const id = rpcId++;
  return new Promise((res, rej) => {
    const timer = setTimeout(() => { pending.delete(id); rej(new Error('timeout: ' + method)); }, timeoutMs);
    pending.set(id, { res: v => { clearTimeout(timer); res(v); }, rej: e => { clearTimeout(timer); rej(e); } });
    sendRaw({ jsonrpc: '2.0', id, method, params });
  });
}

async function boot() {
  if (booting || closing || options.rpc) return;
  booting = true;
  log('spawning app-server', CODEX);
  const instance = startAppServer();
  try {
    await rpc('initialize', { clientInfo: { name: 'codex-mobile', version: '1.7.0', title: 'Codex Remote' }, capabilities: {} }, 30000);
    sendRaw({ jsonrpc: '2.0', method: 'initialized', params: {} });
    appReady = true; booting = false;
    try {
      const m = await rpc('model/list', {});
      const available = m.data || [];
      modelCache = available.map(x => ({ id: x.id, displayName: x.displayName || x.id,
        defaultEffort: x.defaultReasoningEffort, efforts: (x.supportedReasoningEfforts || []).map(e => e.reasoningEffort) }));
      const preferred = available.find(x => x.isDefault) || available[0];
      if (preferred && !state.defaultModel) {
        state.defaultModel = preferred.id;
        if (!state.currentThreadId) syncCurrentPrefs();
        saveState();
      }
      log('models', modelCache.map(x => x.id + ':' + x.efforts.join('/')).join(', '));
    } catch (e) { log('model/list fail', String(e)); }
    broadcast('bridge', { online: true });
    publishSettings();
    log('app-server ready');
  } catch (e) {
    log('boot fail', String(e));
    booting = false;
    if (!closing && child === instance && instance.exitCode === null && instance.pid) instance.kill();
  }
}

// ---------------- 插件 / 技能 / MCP 目录（只读元数据，不调用模型） ----------------
function loadPluginData(force) {
  if (!force && pluginCache.at && Date.now() - pluginCache.at < 60000) return Promise.resolve(pluginCache);
  if (pluginLoading) return pluginLoading;
  pluginLoading = (async () => {
    if (!appReady) throw new Error('桥接服务尚未就绪');
    const errors = [];
    const safe = (p, label) => p.catch(e => { errors.push(label + ': ' + String(e.message || e)); return null; });
    const [pl, sl, mc] = await Promise.all([
      safe(rpc('plugin/list', { cwds: [state.cwd] }, 30000), 'plugin/list'),
      safe(rpc('skills/list', { cwds: [state.cwd], forceReload: !!force }, 30000), 'skills/list'),
      safe(rpc('mcpServerStatus/list', { detail: 'toolsAndAuthOnly' }, 30000), 'mcp/list'),
    ]);
    const assets = new Map();
    const plugins = [];
    const seen = new Set();
    for (const mk of ((pl && pl.marketplaces) || [])) {
      for (const p of (mk.plugins || [])) {
        if (!p || !p.id || seen.has(p.id)) continue;
        seen.add(p.id);
        const itf = p.interface || {};
        const icon = itf.composerIcon || itf.logo || itf.logoDark || '';
        const logo = itf.logo || itf.logoDark || itf.composerIcon || '';
        let hasIcon = false, hasLogo = false;
        try { if (icon && fs.existsSync(icon)) { assets.set(p.id + '|icon', icon); hasIcon = true; } } catch (e) {}
        try { if (logo && fs.existsSync(logo)) { assets.set(p.id + '|logo', logo); hasLogo = true; } } catch (e) {}
        plugins.push({
          id: p.id,
          name: p.name || String(p.id).split('@')[0],
          displayName: itf.displayName || p.name || String(p.id).split('@')[0],
          shortDescription: itf.shortDescription || '',
          longDescription: itf.longDescription || itf.shortDescription || '',
          developerName: itf.developerName || '',
          category: itf.category || '',
          capabilities: Array.isArray(itf.capabilities) ? itf.capabilities : [],
          enabled: !!p.enabled,
          installed: !!p.installed,
          version: p.localVersion || p.version || '',
          brandColor: itf.brandColor || '',
          defaultPrompt: Array.isArray(itf.defaultPrompt) ? itf.defaultPrompt : [],
          keywords: Array.isArray(p.keywords) ? p.keywords : [],
          marketplace: mk.name || '',
          hasIcon, hasLogo,
          skillCount: 0,
        });
      }
    }
    const skills = [];
    const skillSeen = new Set();
    let defaultCwd = state.cwd;
    for (const entry of ((sl && sl.data) || [])) {
      if (entry && entry.cwd) defaultCwd = entry.cwd;
      for (const s of (entry.skills || [])) {
        if (!s || !s.name || skillSeen.has(s.name)) continue;
        skillSeen.add(s.name);
        const itf = s.interface || {};
        const icon = itf.iconSmall || itf.iconLarge || '';
        if (icon && fs.existsSync(icon)) assets.set('skill:' + s.name + '|icon', icon);
        skills.push({
          name: s.name,
          displayName: itf.displayName || String(s.name).split(':').pop(),
          description: s.description || '',
          shortDescription: itf.shortDescription || s.shortDescription || '',
          enabled: s.enabled !== false,
          pluginId: s.pluginId || null,
          scope: s.scope || '',
          hasIcon: !!(icon && fs.existsSync(icon)),
          brandColor: itf.brandColor || '',
        });
      }
    }
    for (const p of plugins) p.skillCount = skills.filter(s => s.pluginId === p.id).length;
    const mcp = ((mc && mc.data) || []).map(s => {
      const tools = Object.values(s.tools || {}).map(t => ({ name: t.name || '', description: t.description || '' }));
      return {
        name: s.name || '',
        pluginId: s.pluginId || null,
        authStatus: s.authStatus || '',
        toolCount: tools.length,
        tools: tools.slice(0, 24),
        serverName: (s.serverInfo && s.serverInfo.name) || '',
        serverVersion: (s.serverInfo && s.serverInfo.version) || '',
        status: s.runtimeStatus && (s.runtimeStatus.status || s.runtimeStatus.type) || 'ready',
      };
    });
    pluginCache = { at: Date.now(), plugins, skills, mcp, errors, assets };
    return pluginCache;
  })();
  const clear = () => { pluginLoading = null; };
  pluginLoading.then(clear, clear);
  return pluginLoading;
}

function sendPluginAsset(res, id, kind) {
  const key = id + '|' + (kind === 'logo' ? 'logo' : 'icon');
  const full = pluginCache.assets.get(key) || pluginCache.assets.get(id + '|logo') || pluginCache.assets.get(id + '|icon');
  if (!full || !fs.existsSync(full)) return false;
  // 仅允许缓存中登记过的插件图标路径
  const ext = path.extname(full).toLowerCase();
  const type = MIME[ext] || (ext === '.svg' ? 'image/svg+xml' : 'application/octet-stream');
  let st; try { st = fs.statSync(full); } catch (e) { return false; }
  const headers = { 'Content-Type': type, 'Content-Length': st.size, 'Cache-Control': 'private, max-age=3600' };
  if (ext === '.svg') headers['Content-Security-Policy'] = "default-src 'none'; style-src 'unsafe-inline'";
  res.writeHead(200, headers);
  fs.createReadStream(full).pipe(res);
  return true;
}

// ---------------- 资料库（历史产物 + 当前工作区最近文件） ----------------
function keyForWorkspace(full) {
  return 'w|' + crypto.createHash('sha1').update(full).digest('hex').slice(0, 16);
}
function resolveLibraryFile(key) {
  if (!key) return null;
  if (key.startsWith('a|')) {
    const parts = key.split('|');
    if (parts.length < 4) return null;
    return resolveTurnFile(parts[1], parts[2], parseInt(parts[3], 10));
  }
  if (key.startsWith('w|')) return libraryExtras.get(key) || null;
  return null;
}
function buildLibrary(force) {
  if (!force && libraryCache.at && Date.now() - libraryCache.at < 12000) return libraryCache.items;
  const items = [];
  const knownPaths = new Set();
  for (const [threadId, turns] of Object.entries(state.threadFiles || {})) {
    for (const [turnId, arr] of Object.entries(turns || {})) {
      (arr || []).forEach((f, idx) => {
        if (!f || !f.path || !fs.existsSync(f.path)) return;
        knownPaths.add(f.path);
        const ext = path.extname(f.name || f.path).toLowerCase();
        items.push({
          key: 'a|' + threadId + '|' + turnId + '|' + idx,
          name: f.name || path.basename(f.path),
          rel: f.rel || f.name || '',
          size: f.size || 0,
          mtimeMs: f.mtimeMs || 0,
          isImage: IMG_EXT.has(ext),
          isText: TEXT_EXT.has(ext),
          source: 'artifact',
        });
      });
    }
  }
  try {
    const ws = scanFiles(state.cwd);
    const extra = [];
    for (const [full, a] of ws) {
      if (knownPaths.has(full)) continue;
      const ext = path.extname(full).toLowerCase();
      const key = keyForWorkspace(full);
      libraryExtras.set(key, full);
      extra.push({
        key, name: path.basename(full), rel: a.rel, size: a.size, mtimeMs: a.mtimeMs,
        isImage: IMG_EXT.has(ext), isText: TEXT_EXT.has(ext), source: 'workspace',
      });
    }
    extra.sort((a, b) => (b.mtimeMs || 0) - (a.mtimeMs || 0));
    items.push(...extra.slice(0, 90));
  } catch (e) { log('library scan fail', String(e)); }
  items.sort((a, b) => (b.mtimeMs || 0) - (a.mtimeMs || 0));
  const out = items.slice(0, 140);
  libraryCache = { at: Date.now(), items: out };
  return out;
}

// ---------------- 通知归一化 ----------------
function normItem(raw) {
  if (!raw || !raw.type) return null;
  const base = { id: raw.id, kind: 'other' };
  switch (raw.type) {
    case 'userMessage':
      return Object.assign(base, { kind: 'user', text: (raw.content || []).filter(c => c.type === 'text').map(c => c.text).join('\n') });
    case 'agentMessage':
      return Object.assign(base, { kind: 'assistant', text: raw.text || '', phase: raw.phase || null });
    case 'reasoning': {
      let s = '';
      if (Array.isArray(raw.summary)) s = raw.summary.map(x => (typeof x === 'string' ? x : (x && x.text ? x.text : ''))).join('\n');
      else if (typeof raw.summary === 'string') s = raw.summary;
      return Object.assign(base, { kind: 'reasoning', text: s });
    }
    case 'commandExecution':
      return Object.assign(base, { kind: 'command', command: raw.command || '', output: raw.aggregatedOutput || '', status: raw.status || 'inProgress', exitCode: raw.exitCode == null ? null : raw.exitCode, durationMs: raw.durationMs == null ? null : raw.durationMs });
    case 'fileChange':
      return Object.assign(base, { kind: 'filechange', status: raw.status || 'inProgress' });
    case 'mcpToolCall':
      return Object.assign(base, { kind: 'tool', server: raw.server || '', tool: raw.tool || '', status: raw.status || 'inProgress', error: raw.error || null });
    case 'webSearch':
      return Object.assign(base, { kind: 'websearch', query: raw.query || '', status: 'completed' });
    case 'plan':
      return Object.assign(base, { kind: 'plan', text: raw.text || '' });
    case 'collabAgentToolCall':
      return Object.assign(base, { kind: 'subagent', tool: raw.tool || 'agent', status: raw.status || 'inProgress', prompt: raw.prompt || '', model: raw.model || '' });
    case 'subAgentActivity':
      return Object.assign(base, { kind: 'subagent', tool: 'agent', status: 'inProgress', prompt: raw.kind || '', model: raw.model || '' });
    case 'imageView':
      return Object.assign(base, { kind: 'image', text: raw.path || '', path: raw.path || '' });
    case 'contextCompaction':
      return Object.assign(base, { kind: 'compaction', text: '上下文已压缩' });
    case 'hookPrompt':
      return null;
    default:
      return Object.assign(base, { kind: 'other', text: raw.type });
  }
}

function upsertItem(t, raw, turnId) {
  const n = normItem(raw);
  if (!n) return null;
  if (turnId) n.turnId = turnId;
  const prev = t.itemIndex.get(n.id);
  if (prev) {
    if (n.kind === 'assistant' && !n.text && prev.text) n.text = prev.text;
    if (n.kind === 'reasoning' && !n.text && prev.text) n.text = prev.text;
    if (n.kind === 'command' && !n.output && prev.output) n.output = prev.output;
    if (!n.turnId && prev.turnId) n.turnId = prev.turnId;
    Object.assign(prev, n);
    return prev;
  }
  t.items.push(n);
  t.itemIndex.set(n.id, n);
  return n;
}

function deltaItem(t, itemId, kind, delta, turnId) {
  if (!itemId || !delta) return null;
  let it = t.itemIndex.get(itemId);
  if (!it) {
    it = { id: itemId, kind, text: '', turnId: turnId || null };
    t.items.push(it);
    t.itemIndex.set(itemId, it);
  }
  it.text = (it.text || '') + delta;
  return it;
}

function onMessage(msg) {
  if (msg.id !== undefined && msg.method === undefined) {
    const p = pending.get(msg.id);
    if (p) { pending.delete(msg.id); msg.error ? p.rej(new Error(msg.error.message || JSON.stringify(msg.error))) : p.res(msg.result); }
    return;
  }
  if (msg.method && msg.id !== undefined) { handleServerRequest(msg); return; }
  if (!msg.method) return;
  try { handleNotification(msg.method, msg.params || {}); } catch (e) { log('notify fail', msg.method, String(e)); }
}

function handleServerRequest(msg) {
  const m = msg.method;
  let result = {};
  // The phone has no approval UI. Leave privileged operations for the desktop user.
  if (m === 'item/commandExecution/requestApproval' || m === 'item/fileChange/requestApproval') {
    result = { decision: 'decline' };
  } else if (m === 'execCommandApproval' || m === 'applyPatchApproval') {
    result = { decision: 'denied' };
  } else if (m === 'item/tool/requestUserInput') {
    result = { answers: {} };
  }
  sendRaw({ jsonrpc: '2.0', id: msg.id, result });
}

function computeFiles(t, turnId) {
  clearLive(t);
  t.liveFiles = [];
  broadcast('livefiles', { threadId: t.id, files: [] });
  let diff = [];
  if (t.hasTurnDiff) {
    // 以 Codex 返回的回合 diff 为准：只包含这个会话这一轮真正改动的文件
    diff = (t.turnDiffFiles || []).slice(0, 80);
  } else if (t.snapshotBefore && t.snapshotBefore.complete !== false) {
    let after;
    try { after = scanFiles(t.cwd); } catch (e) { log('scan after fail', String(e)); t.snapshotBefore = null; return; }
    if (after.complete !== false) {
      const turnStart = t.startedAt || Date.now();
      diff = diffFiles(t.snapshotBefore, after).filter(f => f.mtimeMs >= turnStart - 2000);
    } else {
      log('scan incomplete, skip artifact diff', t.id);
    }
  }
  t.snapshotBefore = null;
  t.hasTurnDiff = false; t.turnDiffFiles = [];
  if (!turnId) return;
  t.filesByTurn[turnId] = diff;
  if (!state.threadFiles[t.id]) state.threadFiles[t.id] = {};
  state.threadFiles[t.id][turnId] = diff;
  saveState();
  broadcast('files', { threadId: t.id, turnId, files: diff });
  log('turn files', t.id, turnId, diff.length);
}

function handleNotification(m, p) {
  const threadId = p.threadId || (p.thread && p.thread.id) || (p.turn && p.turn.threadId);
  switch (m) {
    case 'thread/archived':
    case 'thread/unarchived':
    case 'thread/settings/updated':
      queueSync();
      break;
    case 'thread/started': {
      const th = p.thread || {};
      if (th.id) {
        const t = threadRuntime(th.id, th.cwd);
        t.model = th.model || t.model;
        if (th.name) t.title = th.name;
        if (!metaOf(th.id)) {
          state.threads.unshift({ id: th.id, title: t.title || th.preview || '新对话', cwd: th.cwd || state.cwd, createdAt: th.createdAt || Math.floor(Date.now() / 1000), updatedAt: th.updatedAt || Math.floor(Date.now() / 1000) });
          saveState();
          broadcastThreads();
        }
      }
      break;
    }
    case 'thread/name/updated': {
      const t = T.get(threadId); const name = p.name || p.title;
      if (t && name) { t.title = name; const meta = metaOf(threadId); if (meta) { meta.title = name; saveState(); broadcastThreads(); } }
      break;
    }
    case 'thread/status/changed': {
      const t = T.get(threadId); if (!t) break;
      const st = p.status && p.status.type;
      if (st) remoteStatus.set(threadId, st === 'active');
      if (st === 'idle' && t.busy) { t.busy = false; clearLive(t); broadcast('livefiles', { threadId, files: [] }); broadcast('turn', { threadId, busy: false }); if (t.hasRollout) scheduleThreadRelease(t, 1800); }
      break;
    }
    case 'turn/started': {
      const t = threadRuntime(threadId);
      if (t.releaseTimer) { clearTimeout(t.releaseTimer); t.releaseTimer = null; }
      t.busy = true; t.turnId = (p.turn && p.turn.id) || t.turnId; t.startedAt = Date.now(); t.error = null; t.notice = null; t.hasRollout = true; t.attached = true; t.readOnly = false;
      t.hasTurnDiff = false; t.turnDiffFiles = [];
      broadcast('turn', { threadId, busy: true, turnId: t.turnId, startedAt: t.startedAt });
      break;
    }
    case 'turn/completed': {
      const t = threadRuntime(threadId);
      const turn = p.turn || {};
      t.busy = false; remoteStatus.delete(threadId);
      if (turn.status === 'failed' || turn.status === 'interrupted' || turn.error) {
        t.error = turn.error ? (turn.error.message || JSON.stringify(turn.error)) : (turn.status === 'interrupted' ? '已停止' : null);
      }
      const meta = metaOf(threadId); if (meta) { meta.updatedAt = Math.floor(Date.now() / 1000); saveState(); }
      broadcast('turn', { threadId, busy: false, turnId: turn.id || t.turnId, status: turn.status, error: t.error, durationMs: turn.durationMs || (t.startedAt ? Date.now() - t.startedAt : null) });
      try { computeFiles(t, turn.id || t.turnId); } catch (e) { log('computeFiles fail', String(e)); }
      // 回合结束后释放 Codex 的单写者锁，电脑端 Codex 才能打开并继续这个手机创建的会话
      scheduleThreadRelease(t, 1500);
      break;
    }
    case 'item/started':
    case 'item/completed': {
      if (!threadId || !p.item) break;
      const t = threadRuntime(threadId);
      const it = upsertItem(t, p.item, p.turnId);
      if (it) broadcast('item', { threadId, item: it });
      break;
    }
    case 'item/agentMessage/delta': {
      const t = threadRuntime(threadId);
      const it = deltaItem(t, p.itemId, 'assistant', p.delta, p.turnId);
      if (it) broadcast('delta', { threadId, itemId: p.itemId, kind: it.kind, turnId: p.turnId, field: 'text', delta: p.delta });
      break;
    }
    case 'item/reasoning/summaryTextDelta':
    case 'item/reasoning/textDelta': {
      const t = threadRuntime(threadId);
      const it = deltaItem(t, p.itemId, 'reasoning', p.delta, p.turnId);
      if (it) broadcast('delta', { threadId, itemId: p.itemId, kind: it.kind, turnId: p.turnId, field: 'text', delta: p.delta });
      break;
    }
    case 'item/commandExecution/outputDelta': {
      const t = threadRuntime(threadId);
      let it = t.itemIndex.get(p.itemId);
      if (!it) { it = { id: p.itemId, kind: 'command', command: '', output: '', status: 'inProgress', turnId: p.turnId || null }; t.items.push(it); t.itemIndex.set(p.itemId, it); }
      it.output = (it.output || '') + (p.delta || '');
      broadcast('delta', { threadId, itemId: p.itemId, kind: 'command', turnId: p.turnId, field: 'output', delta: p.delta });
      break;
    }
    case 'turn/diff/updated': {
      const t = threadRuntime(threadId);
      t.hasTurnDiff = true;
      const files = filesFromUnifiedDiff(p.diff || '', t.cwd);
      t.turnDiffFiles = files;
      // 过程文件也只用本回合真实改动，避免同文件夹里其他会话的构建产物混进来
      t.liveMap = new Map();
      for (const f of files) {
        let st; try { st = fs.statSync(f.path); } catch (e) { continue; }
        t.liveMap.set(f.path, makeLiveFile(f.path, { rel: f.rel, size: st.size, mtimeMs: st.mtimeMs }, f.change, p.turnId || t.turnId));
      }
      t.liveFiles = Array.from(t.liveMap.values()).sort((x, y) => y.mtimeMs - x.mtimeMs).slice(0, 60);
      broadcast('livefiles', { threadId, files: t.liveFiles });
      break;
    }
    case 'thread/tokenUsage/updated': {
      const t = T.get(threadId); if (!t) break;
      t.tokenUsage = p.tokenUsage || p.usage || null;
      broadcast('token', { threadId, tokenUsage: t.tokenUsage });
      break;
    }
    case 'error': {
      const t = threadId ? threadRuntime(threadId) : null;
      const text = (p.error && (p.error.message || p.error)) || '未知错误';
      const msgText = typeof text === 'string' ? text : JSON.stringify(text);
      log('error notification', msgText.slice(0, 500));
      if (t) { t.notice = msgText.slice(0, 500); broadcast('notice', { threadId, text: msgText.slice(0, 500), level: 'error' }); }
      break;
    }
    case 'warning': {
      const text = typeof p.message === 'string' ? p.message : JSON.stringify(p).slice(0, 300);
      log('warning', text);
      if (threadId) broadcast('notice', { threadId, text, level: 'warn' });
      break;
    }
    default: break;
  }
}

// ---------------- SSE ----------------
function broadcast(event, data) {
  const payload = `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
  for (const res of clients) { try { res.write(payload); } catch (e) {} }
}

// ---------------- 动作 ----------------
async function createThread() {
  if (!appReady) throw Object.assign(new Error('桥接服务尚未就绪，请稍等几秒'), { status: 503 });
  const r = await rpc('thread/start', { cwd: state.cwd, model: state.model, approvalPolicy: 'never', sandbox: 'workspace-write' }, 60000);
  const th = r.thread || r;
  const t = threadRuntime(th.id, th.cwd || state.cwd);
  t.model = th.model || state.model; t.effort = state.effort; t.title = '新对话'; t.itemsLoaded = true;
  t.attached = true; t.readOnly = false; t.hasRollout = false;
  if (!metaOf(th.id)) state.threads.unshift({ id: th.id, title: '新对话', cwd: t.cwd, createdAt: Math.floor(Date.now() / 1000), updatedAt: Math.floor(Date.now() / 1000) });
  state.currentThreadId = th.id; selection++;
  saveState();
  broadcastThreads();
  broadcast('init', { ready: appReady, state: pubState(), thread: pubThread(t), serverTime: Date.now() });
  return t;
}

// 释放 Codex 的单写者锁：手机不持有空闲会话，电脑端 Codex 才能打开手机创建的会话
function isWriterLockError(msg) { return /already has an active writer|thread-store conflict|open in another app/i.test(String(msg || '')); }
async function releaseThread(id, opts) {
  const t = T.get(id); if (!t) return;
  if (t.releaseTimer) { clearTimeout(t.releaseTimer); t.releaseTimer = null; }
  if (t.busy) return;
  if (!t.attached) return;
  if (!t.hasRollout) {
    // thread/start 之后还没有发出任何消息：没有 rollout 文件，unsubscribe 会直接丢掉会话，改为删除空壳
    try { await rpc('thread/delete', { threadId: id }, 15000); } catch (e) { log('delete empty err', id, String(e)); }
    t.attached = false;
    return;
  }
  try {
    const r = await rpc('thread/unsubscribe', { threadId: id }, 15000);
    log('release thread', id, r && r.status);
  } catch (e) { log('release thread err', id, String(e)); }
  t.attached = false; t.readOnly = false;
}
function scheduleThreadRelease(t, delay) {
  if (!t) return;
  if (t.releaseTimer) clearTimeout(t.releaseTimer);
  t.releaseTimer = setTimeout(() => {
    t.releaseTimer = null;
    if (t.busy) return;
    const cur = T.get(state.currentThreadId);
    if (cur && cur.id === t.id) { /* 当前打开的会话也释放写锁；下一条消息发送前会自动 resume */ }
    releaseThread(t.id).catch(() => {});
  }, delay || 1500);
  if (t.releaseTimer.unref) t.releaseTimer.unref();
}

async function resumeThread(t) {
  if (!appReady) throw Object.assign(new Error('桥接服务尚未就绪，请稍等几秒'), { status: 503 });
  try {
    const r = await rpc('thread/resume', { threadId: t.id, cwd: t.cwd, model: t.model || state.model, approvalPolicy: 'never', sandbox: 'workspace-write' }, 60000);
    const th = r.thread || r || {};
    if (th.cwd) t.cwd = th.cwd;
    if (th.name) t.title = th.name;
    t.attached = true; t.readOnly = false; t.hasRollout = true;
    t.notice = null; t.error = null;
    log('resumed for send', t.id);
    return true;
  } catch (e) {
    const msg = String(e && e.message || e || '');
    if (isWriterLockError(msg)) {
      t.attached = false; t.readOnly = true;
      const text = '这个会话正在电脑端 Codex 里打开，手机暂时不能发送。请先在电脑端切换到别的会话或关闭 Codex，再回来点发送。';
      if (t.notice !== text) {
        t.notice = text;
        broadcast('notice', { threadId: t.id, text, level: 'warn' });
      }
      broadcast('init', { ready: appReady, state: pubState(), thread: pubThread(t), serverTime: Date.now() });
      throw Object.assign(new Error(text), { status: 409, code: 'THREAD_LOCKED' });
    }
    log('resume err', t.id, msg);
    t.attached = false;
    throw Object.assign(new Error('无法打开这个会话：' + msg), { status: 500 });
  }
}

async function loadThread(threadId, opts) {
  opts = opts || {};
  let t = T.get(threadId);
  if (t && t.busy) return t;
  const meta = metaOf(threadId);
  const cwd = (meta && meta.cwd) || (t && t.cwd) || state.cwd;
  if (t && t.itemsLoaded && !opts.refresh) { attachThreadPrefs(t); return t; }
  if (!appReady) throw new Error('桥接服务尚未就绪');
  try {
    // 只读历史不需要 thread/resume，不会抢占电脑端的写者锁
    const r = await rpc('thread/read', { threadId, includeTurns: true }, 60000);
    const th = r.thread || {};
    if (!t) t = threadRuntime(threadId, th.cwd || cwd);
    t.cwd = th.cwd || cwd;
    if (th.name) t.title = th.name; else if (!t.title || t.title === '新对话') t.title = th.preview || (meta && meta.title) || '新对话';
    t.hasRollout = true;
    if (!t.busy) {
      t.items = []; t.itemIndex = new Map();
      let lastInProgress = null;
      for (const turn of (th.turns || [])) {
        for (const raw of (turn.items || [])) {
          const n = normItem(raw);
          if (!n) continue;
          if (n.kind === 'command' && n.status === 'inProgress') n.status = 'failed';
          if (n.kind === 'reasoning' && !n.text) continue;
          n.turnId = turn.id;
          t.items.push(n); t.itemIndex.set(n.id, n);
        }
        if (turn.status === 'inProgress') lastInProgress = turn;
      }
      t.itemsLoaded = true;
      t.filesByTurn = state.threadFiles[threadId] || {};
      t.externalBusy = !t.attached && (!!lastInProgress || th.status?.type === 'active');
      remoteStatus.set(threadId, t.externalBusy);
      if (!t.externalBusy && t.notice?.startsWith('电脑端正在运行')) t.notice = null;
      if (lastInProgress && t.attached) { t.busy = true; t.turnId = lastInProgress.id; t.startedAt = Date.now() - 1000; t.snapshotBefore = null; }
      else if (t.externalBusy) { t.busy = false; t.notice = '电脑端正在运行这个会话，手机上暂时只能看历史；等电脑端这轮结束后再发送。'; }
    }
    attachThreadPrefs(t);
    return t;
  } catch (e) {
    const msg = String(e && e.message || e);
    if (/no rollout found|not found|does not exist/i.test(msg)) {
      if (!t) t = threadRuntime(threadId, cwd);
      if (!t.busy) { t.items = []; t.itemIndex = new Map(); t.itemsLoaded = true; t.hasRollout = false; }
      attachThreadPrefs(t);
      return t;
    }
    throw e;
  }
}

async function sendMessage(text) {
  if (!appReady) throw Object.assign(new Error('桥接服务尚未就绪，请稍等几秒'), { status: 503 });
  if (state.currentThreadId) {
    const id = state.currentThreadId;
    const db = readThreadIndex();
    if (isArchived(id) || db.map[id]?.archived || pendingArchives.has(id)) {
      throw Object.assign(new Error(archivedNotice), { status: 409 });
    }
    if (!db.available && index.map[id]) throw Object.assign(new Error('无法确认会话状态，请稍后重试'), { status: 503 });
    refreshIndex();
    if (id !== state.currentThreadId) throw Object.assign(new Error('会话已切换，请确认后重试'), { status: 409 });
  }
  let t = state.currentThreadId ? (T.get(state.currentThreadId) || await loadThread(state.currentThreadId)) : null;
  let createdNow = false;
  if (!t) { t = await createThread(); createdNow = true; }
  if (t.busy) throw Object.assign(new Error('上一条还在处理中，等它完成或先点停止'), { status: 409 });
  // 空闲时手机不持有写锁；发送前再短暂 resume，发送完成后又会自动释放
  if (!t.attached) await resumeThread(t);
  const meta = metaOf(t.id);
  if (meta) {
    meta.updatedAt = Math.floor(Date.now() / 1000);
    if (!meta.titled) {
      meta.title = text.replace(/\s+/g, ' ').trim().slice(0, 26) || '新对话';
      meta.titled = true; t.title = meta.title; saveState();
      broadcastThreads();
    }
  }
  if (t.releaseTimer) { clearTimeout(t.releaseTimer); t.releaseTimer = null; }
  t.busy = true; t.startedAt = Date.now(); t.error = null; t.notice = null; t.turnId = null; t.readOnly = false;
  t.hasTurnDiff = false; t.turnDiffFiles = [];
  broadcast('turn', { threadId: t.id, busy: true, startedAt: t.startedAt });
  try { t.snapshotBefore = scanFiles(t.cwd); } catch (e) { t.snapshotBefore = null; }
  startLiveWatch(t);
  try {
    // summary:auto 请求模型返回可展示的思考摘要（不包含原始思维链）
    const r = await rpc('turn/start', { threadId: t.id, input: [{ type: 'text', text }], effort: t.effort || state.effort, model: t.model || state.model, summary: 'auto' }, 60000);
    if (r && r.turn && r.turn.id) t.turnId = r.turn.id;
    t.hasRollout = true; t.attached = true;
    return { ok: true, threadId: t.id, thread: pubThread(t) };
  } catch (e) {
    t.busy = false; t.error = String(e.message || e); t.snapshotBefore = null;
    clearLive(t); broadcast('livefiles', { threadId: t.id, files: [] });
    broadcast('turn', { threadId: t.id, busy: false, error: t.error });
    if (createdNow && !t.hasRollout) { await releaseThread(t.id); T.delete(t.id); state.threads = state.threads.filter(x => x.id !== t.id); if (state.currentThreadId === t.id) state.currentThreadId = null; saveState(); broadcastThreads(); }
    throw Object.assign(new Error(t.error), { status: 500 });
  }
}

async function stopTurn() {
  const t = state.currentThreadId ? T.get(state.currentThreadId) : null;
  if (!t || !t.busy) return { ok: true };
  try { await rpc('turn/interrupt', { threadId: t.id, turnId: t.turnId || '' }, 15000); } catch (e) { log('interrupt err', String(e)); }
  return { ok: true };
}

// ---------------- HTTP ----------------
function problem(status, message) { return Object.assign(new Error(message), { status }); }
function assertSelection(body) {
  if (Object.hasOwn(body, 'threadId') && String(body.threadId || '') !== (state.currentThreadId || '')) {
    throw problem(409, '当前会话已经切换，请确认后重试');
  }
}
function assertWritable(id) {
  if (id && (isArchived(id) || pendingArchives.has(id))) throw problem(409, archivedNotice);
}
async function currentSnapshot() {
  refreshIndex();
  const id = state.currentThreadId, version = selection;
  let t = null;
  if (id) {
    try { t = await loadThread(id, { refresh: true }); }
    catch (e) { log('load history failed', e.message); t = T.get(id); }
  }
  if (version !== selection || id !== state.currentThreadId) t = T.get(state.currentThreadId);
  if (t && syncCurrentPrefs(t)) saveState();
  return { ready: appReady, state: pubState(), thread: pubThread(t), serverTime: Date.now() };
}
async function listThreads() {
  let remote = [];
  if (appReady) {
    try { remote = (await rpc('thread/list', { limit: 80 }, 10000)).data || []; }
    catch (err) { log('thread/list failed', err.message); }
  }
  refreshIndex();
  for (const entry of remote) {
    if (!entry.status) continue;
    remoteStatus.set(entry.id, entry.status.type === 'active');
    const t = T.get(entry.id);
    if (t?.externalBusy && entry.status.type === 'idle') {
      t.externalBusy = false;
      if (t.notice?.startsWith('电脑端正在运行')) t.notice = null;
    }
  }
  const result = threadListsPayload();
  const byId = new Map(result.threads.map(t => [t.id, t]));
  for (const entry of remote) {
    if (isArchived(entry.id)) continue;
    const known = byId.get(entry.id);
    if (known) {
      if (entry.name) known.title = entry.name;
      known.updatedAt = Math.max(known.updatedAt, entry.recencyAt || entry.updatedAt || 0);
    } else {
      byId.set(entry.id, { id: entry.id, title: entry.name || entry.preview || '新对话', cwd: cleanThreadCwd(entry.cwd),
        updatedAt: entry.recencyAt || entry.updatedAt || 0, busy: isRunning(entry.id), live: T.has(entry.id), archived: false });
    }
  }
  result.threads = [...byId.values()].sort((a, b) => b.updatedAt - a.updatedAt);
  return result;
}
async function changeArchive(body) {
  const id = String(body.threadId || '');
  if (!id || typeof body.archived !== 'boolean') throw problem(400, '需要会话和归档状态');
  if (!refreshIndex()) throw problem(503, '暂时无法读取电脑端会话');
  const row = index.map[id];
  if (!row) throw problem(404, '电脑端找不到这条对话');
  const archived = body.archived, wasCurrent = id === state.currentThreadId;
  if (pendingArchives.has(id)) throw problem(409, '这条对话正在更新');
  if (archived !== row.archived) {
    pendingArchives.add(id);
    try {
      if (archived) {
        const busy = () => T.get(id)?.busy || (pendingSend && state.currentThreadId === id);
        if (busy()) throw problem(409, '这条对话还在运行，完成后再归档');
        if (!appReady) throw problem(503, '电脑尚未就绪，无法确认任务状态');
        // A desktop turn can be running even when this bridge has never opened the thread.
        let remote;
        try { remote = (await rpc('thread/read', { threadId: id, includeTurns: true }, 15000)).thread; }
        catch { throw problem(503, '暂时无法确认电脑端任务状态，请刷新后重试'); }
        if (!remote || remote.id !== id) throw problem(503, '无法确认电脑端会话');
        if (busy() || remote.status?.type === 'active' || remote.turns?.some(t => t.status === 'inProgress') ||
            (remoteStatus.get(id) && remote.status?.type !== 'idle')) {
          throw problem(409, '这条对话还在运行，完成后再归档');
        }
      }
      if (!store.setArchived(id, archived)) throw problem(503, '写入电脑端归档状态失败');
      if (!refreshIndex(true) || isArchived(id) !== archived) throw problem(503, '无法确认归档结果，请刷新列表');
    } finally { pendingArchives.delete(id); }
  }
  return { ok: true, threadId: id, archived, wasCurrent, currentThreadId: state.currentThreadId, state: pubState() };
}
function saveSettings(body) {
  const edit = body.model != null || body.effort != null;
  const model = body.model != null ? String(body.model) : null;
  const effort = body.effort != null ? String(body.effort) : null;
  if (model !== null && !config.modelPattern.test(model) || effort !== null && !config.effortPattern.test(effort)) {
    throw problem(400, '模型或思考强度格式不正确');
  }
  const cwd = body.cwd != null ? String(body.cwd).trim() : null;
  if (cwd !== null && (!cwd || !path.isAbsolute(cwd) || !fs.statSync(cwd, { throwIfNoEntry: false })?.isDirectory())) {
    throw problem(400, '请输入电脑上已有文件夹的完整路径');
  }
  if (edit) {
    // An explicit empty ID edits defaults only, even if a different device has switched threads.
    const target = Object.hasOwn(body, 'threadId') ? String(body.threadId || '') : (state.currentThreadId || '');
    const dbOk = refreshIndex();
    const nextModel = model || (target && index.map[target]?.model) || state.defaultModel;
    const supported = modelCache.find(m => m.id === nextModel)?.efforts;
    if (effort && supported?.length && !supported.includes(effort)) throw problem(400, '所选模型不支持这个思考强度');
    if (target) {
      if (!dbOk) throw problem(503, '电脑端会话数据库暂时不可用');
      if (!index.map[target]) throw problem(404, '找不到要修改的会话');
      assertWritable(target);
      if (!store.writePrefs(target, { model, effort })) throw problem(503, '电脑端设置写入失败，请稍后重试');
      if (!refreshIndex() || model && index.map[target]?.model !== model || effort && index.map[target]?.effort !== effort) {
        throw problem(503, '无法确认电脑端设置，请刷新后重试');
      }
    } else {
      try { config.writeDefaults(CONFIG_FILE, { model, effort }); }
      catch (e) { log('default settings failed', e.message); throw problem(503, '电脑端默认设置保存失败'); }
      if (model) state.defaultModel = model;
      if (effort) state.defaultEffort = effort;
      if (!state.currentThreadId) syncCurrentPrefs();
    }
  }
  if (cwd !== null) { state.cwd = path.resolve(cwd); libraryCache.at = 0; pluginCache.at = 0; }
  for (const name of ['userName', 'appName']) {
    if (body[name] != null) state[name] = Array.from(String(body[name]).replace(/\s+/g, ' ').trim()).slice(0, 24).join('') || config.defaultNames[name];
  }
  saveState(); publishSettings();
  return { ok: true, ...settingsPayload(), thread: pubThread(T.get(state.currentThreadId)) };
}

async function readBody(req, limit = 2e6) {
  const chunks = []; let bytes = 0;
  for await (const part of req) {
    bytes += part.length;
    if (bytes > limit) throw problem(413, '请求体过大');
    chunks.push(part);
  }
  if (!bytes) return {};
  try {
    const value = JSON.parse(Buffer.concat(chunks, bytes).toString('utf8'));
    if (value && typeof value === 'object' && !Array.isArray(value)) return value;
  } catch {}
  throw problem(400, '请求格式不正确');
}
function json(res, code, obj) { const s = JSON.stringify(obj); res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }); res.end(s); }
function tokenOk(req, u) {
  const tk = u.searchParams.get('t') || req.headers['x-token'] || '';
  if (!tk) return false;
  try { return crypto.timingSafeEqual(Buffer.from(String(tk)), Buffer.from(state.token)); } catch (e) { return false; }
}
function primaryLanIps() {
  const ifs = os.networkInterfaces();
  const out = [];
  for (const name of Object.keys(ifs)) {
    for (const a of ifs[name] || []) {
      if (a.family === 'IPv4' && !a.internal) out.push({ name, address: a.address });
    }
  }
  const good = out.filter(x => !/vgate|virtual|vmware|vbox|hyper-v|wsl|loopback|tun|tap|meta|mihomo|clash|zero/i.test(x.name));
  return (good.length ? good : out);
}
function resolveTurnFile(threadId, turnId, idx) {
  const t = T.get(threadId);
  if (turnId === '__live') {
    const f = t && t.liveFiles && t.liveFiles[idx];
    return f ? f.path : null;
  }
  const list = (t && t.filesByTurn && t.filesByTurn[turnId]) || (((state.threadFiles || {})[threadId] || {})[turnId]);
  const f = list && list[idx];
  return f ? f.path : null;
}
function sendLocalFile(res, full, inline, nameHint) {
  let st;
  try { st = fs.statSync(full); if (!st.isFile()) return false; } catch (e) { return false; }
  const fn = nameHint || path.basename(full);
  const ascii = fn.replace(/[^\x20-\x7E]/g, '_').replace(/["\\]/g, '_');
  const ext = path.extname(full).toLowerCase();
  const type = inline ? (MIME[ext] || 'application/octet-stream') : 'application/octet-stream';
  const disp = (inline ? 'inline' : 'attachment') + `; filename="${ascii}"; filename*=UTF-8''${encodeURIComponent(fn)}`;
  const headers = { 'Content-Type': type, 'Content-Length': st.size, 'Content-Disposition': disp, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' };
  if (ext === '.svg') headers['Content-Security-Policy'] = "default-src 'none'; style-src 'unsafe-inline'";
  res.writeHead(200, headers);
  fs.createReadStream(full).pipe(res);
  return true;
}

const server = http.createServer(async (req, res) => {
  try {
    const u = new URL(req.url, 'http://x');
    res.setHeader('Referrer-Policy', 'no-referrer');
    res.setHeader('X-Frame-Options', 'DENY');
    if (req.method === 'GET' && (u.pathname === '/' || u.pathname === '/index.html')) {
      const f = path.join(DIR, 'index.html');
      if (!fs.existsSync(f)) { res.writeHead(404); res.end('index.html missing'); return; }
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
      res.end(fs.readFileSync(f)); return;
    }
    if (req.method === 'GET' && u.pathname === '/pair') {
      const host = req.headers.host?.toLowerCase();
      if (host === '127.0.0.1:' + server.address().port || host === 'localhost:' + server.address().port) {
        res.writeHead(302, { Location: 'http://127.0.0.1:' + pairServer.address().port + '/pair', 'Cache-Control': 'no-store' });
        res.end(); return;
      }
      json(res, 403, { ok: false, error: '请在电脑本机打开配对页' }); return;
    }
    if (req.method === 'GET' && u.pathname === '/qrcode.js') {
      const f = path.join(DIR, 'qrcode.js');
      if (!fs.existsSync(f)) { res.writeHead(404); res.end(''); return; }
      res.writeHead(200, { 'Content-Type': 'application/javascript; charset=utf-8', 'Cache-Control': 'max-age=86400' });
      res.end(fs.readFileSync(f)); return;
    }
    if (req.method === 'GET' && u.pathname === '/codex-icon.png') {
      const f = path.join(DIR, 'codex-icon.png');
      if (!fs.existsSync(f)) { res.writeHead(404); res.end(''); return; }
      res.writeHead(200, { 'Content-Type': 'image/png', 'Cache-Control': 'no-cache' });
      res.end(fs.readFileSync(f)); return;
    }
    if (req.method === 'GET' && u.pathname === '/health') { json(res, 200, { ok: true, ready: appReady, pid: process.pid }); return; }
    if (req.method === 'GET' && u.pathname === '/pair-info') {
      if (!tokenOk(req, u)) { json(res, 401, { ok: false, error: '需先在电脑本机配对' }); return; }
      pairingInfo(res); return;
    }

    if (u.pathname.startsWith('/api/')) {
      if (!tokenOk(req, u)) { json(res, 401, { ok: false, error: 'unauthorized', code: 'BAD_TOKEN' }); return; }

      if (req.method === 'GET' && u.pathname === '/api/state') {
        json(res, 200, { ok: true, ...await currentSnapshot() }); return;
      }
      if (req.method === 'GET' && u.pathname === '/api/threads') {
        json(res, 200, { ok: true, ...await listThreads() }); return;
      }
      if (req.method === 'POST' && u.pathname === '/api/archive') {
        json(res, 200, await changeArchive(await readBody(req))); return;
      }
      if (req.method === 'GET' && u.pathname === '/api/events') {
        req.socket.setNoDelay(true); req.socket.setKeepAlive(true, 15000);
        res.writeHead(200, { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache, no-transform', Connection: 'keep-alive', 'X-Accel-Buffering': 'no' });
        res.flushHeaders();
        res.write('retry: 1500\n\n');
        const hb = setInterval(() => { if (!res.destroyed) res.write(': ping\n\n'); }, 15000);
        hb.unref();
        res.once('close', () => { clearInterval(hb); clients.delete(res); });
        const snapshot = await currentSnapshot();
        if (res.destroyed) return;
        res.write('event: init\ndata: ' + JSON.stringify(snapshot) + '\n\n');
        clients.add(res);
        return;
      }
      if (req.method === 'POST' && u.pathname === '/api/send') {
        const body = await readBody(req);
        assertSelection(body);
        assertWritable(state.currentThreadId);
        const text = String(body.text || '').trim();
        if (!text) throw problem(400, '消息为空');
        if (pendingSend) throw problem(409, '消息正在提交，请稍候');
        pendingSend = true;
        try { json(res, 200, await sendMessage(text)); }
        finally { pendingSend = false; }
        return;
      }
      if (req.method === 'POST' && u.pathname === '/api/stop') {
        assertSelection(await readBody(req));
        json(res, 200, await stopTurn()); return;
      }
      if (req.method === 'POST' && u.pathname === '/api/new') {
        assertSelection(await readBody(req));
        const cur = T.get(state.currentThreadId);
        if (cur?.busy || pendingSend) throw problem(409, '当前任务还在运行，完成后再新开对话');
        const op = ++selectionOp;
        if (cur) await releaseThread(cur.id);
        if (op !== selectionOp || pendingSend) throw problem(409, '会话已切换');
        resetSelection();
        saveState(); publishSelection(null);
        json(res, 200, { ok: true, thread: null, state: pubState() }); return;
      }
      if (req.method === 'POST' && u.pathname === '/api/switch') {
        const body = await readBody(req);
        const id = String(body.threadId || '');
        if (!id) throw problem(400, '缺少会话编号');
        if (pendingSend) throw problem(409, '消息正在提交，请稍候');
        const op = ++selectionOp;
        const prev = T.get(state.currentThreadId);
        if (prev && prev.id !== id && !prev.busy) await releaseThread(prev.id);
        const t = await loadThread(id, { refresh: true });
        if (op !== selectionOp || pendingSend) throw problem(409, '会话已切换');
        refreshIndex();
        if (!t.hasRollout && !index.map[id] && !metaOf(id)) throw problem(404, '找不到这条对话');
        if (!isArchived(id) && !metaOf(id)) state.threads.unshift(metaFrom(index.map[id] || t));
        state.currentThreadId = id; selection++;
        syncCurrentPrefs(t);
        saveState(); publishSelection(t);
        json(res, 200, { ok: true, thread: pubThread(t), state: pubState() }); return;
      }
      if (req.method === 'GET' && u.pathname === '/api/plugins') {
        try {
          const d = await loadPluginData(u.searchParams.get('refresh') === '1');
          json(res, 200, {
            ok: true, updatedAt: d.at, errors: d.errors,
            plugins: d.plugins, skills: d.skills, mcp: d.mcp,
            counts: { plugins: d.plugins.length, skills: d.skills.length, mcp: d.mcp.length },
          });
        } catch (e) {
          json(res, 200, { ok: true, updatedAt: pluginCache.at, errors: [String(e.message || e)], plugins: pluginCache.plugins, skills: pluginCache.skills, mcp: pluginCache.mcp, counts: { plugins: pluginCache.plugins.length, skills: pluginCache.skills.length, mcp: pluginCache.mcp.length } });
        }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/plugin-asset') {
        const id = u.searchParams.get('id') || '';
        const kind = u.searchParams.get('kind') || 'icon';
        if (!sendPluginAsset(res, id, kind)) { json(res, 404, { ok: false, error: '插件图标不存在' }); }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/library') {
        try {
          const items = buildLibrary(u.searchParams.get('refresh') === '1');
          json(res, 200, { ok: true, cwd: state.cwd, items, updatedAt: Date.now() });
        } catch (e) { json(res, 500, { ok: false, error: String(e.message || e) }); }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/library/file') {
        const key = u.searchParams.get('key') || '';
        const full = resolveLibraryFile(key);
        if (!full) { json(res, 404, { ok: false, error: '文件不存在或已过期' }); return; }
        const inline = u.searchParams.get('dl') !== '1';
        if (!sendLocalFile(res, full, inline)) { json(res, 404, { ok: false, error: '文件已被移动或删除' }); return; }
        return;
      }
      if (req.method === 'POST' && u.pathname === '/api/rename') {
        const body = await readBody(req);
        const threadId = String(body.threadId || state.currentThreadId || '');
        const title = String(body.title || '').replace(/\s+/g, ' ').trim().slice(0, 60);
        if (!threadId || !title) { json(res, 400, { ok: false, error: '会话或标题为空' }); return; }
        try {
          await rpc('thread/name/set', { threadId, name: title }, 15000);
        } catch (e) { log('rename rpc fail', String(e)); }
        const t = T.get(threadId); if (t) t.title = title;
        const meta = metaOf(threadId); if (meta) { meta.title = title; meta.titled = true; saveState(); }
        broadcastThreads();
        broadcast('threadname', { threadId, title });
        json(res, 200, { ok: true, title });
        return;
      }
      if (req.method === 'POST' && u.pathname === '/api/upload') {
        const body = await readBody(req, 16e6);
        const rawName = path.basename(String(body.name || 'file').replace(/[\\/:*?"<>|\r\n]/g, '_')).trim() || 'file';
        const b64 = String(body.dataBase64 || '').replace(/^data:[^,]+,/, '');
        let buf;
        try { buf = Buffer.from(b64, 'base64'); } catch (e) { buf = Buffer.alloc(0); }
        if (!buf.length) { json(res, 400, { ok: false, error: '文件为空' }); return; }
        if (buf.length > 12 * 1024 * 1024) { json(res, 413, { ok: false, error: '文件太大，最大 12 MB' }); return; }
        const dir = path.join(state.cwd, 'chat-uploads');
        try { fs.mkdirSync(dir, { recursive: true }); } catch (e) {}
        let safe = rawName.slice(-120);
        let target = path.join(dir, safe);
        if (fs.existsSync(target)) {
          const ext = path.extname(safe);
          const base = safe.slice(0, safe.length - ext.length);
          target = path.join(dir, base + '-' + Date.now() + ext);
          safe = path.basename(target);
        }
        try { fs.writeFileSync(target, buf); } catch (e) { json(res, 500, { ok: false, error: '保存失败：' + String(e.message || e) }); return; }
        json(res, 200, { ok: true, path: target, rel: 'chat-uploads/' + safe, name: safe, size: buf.length, isImage: IMG_EXT.has(path.extname(safe).toLowerCase()) });
        return;
      }
      if (req.method === 'POST' && u.pathname === '/api/settings') {
        json(res, 200, saveSettings(await readBody(req))); return;
      }
      if (req.method === 'GET' && u.pathname === '/api/download') {
        const threadId = u.searchParams.get('threadId') || state.currentThreadId;
        const turnId = u.searchParams.get('turnId') || '';
        const idx = parseInt(u.searchParams.get('idx') || '-1', 10);
        const full = resolveTurnFile(threadId, turnId, idx);
        if (!full) { json(res, 404, { ok: false, error: '文件不存在或已过期' }); return; }
        if (!sendLocalFile(res, full, false)) { json(res, 404, { ok: false, error: '文件已被移动或删除' }); return; }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/preview') {
        const threadId = u.searchParams.get('threadId') || state.currentThreadId;
        const turnId = u.searchParams.get('turnId') || '';
        const idx = parseInt(u.searchParams.get('idx') || '-1', 10);
        const full = resolveTurnFile(threadId, turnId, idx);
        if (!full) { json(res, 404, { ok: false, error: '文件不存在或已过期' }); return; }
        if (!sendLocalFile(res, full, true)) { json(res, 404, { ok: false, error: '文件已被移动或删除' }); return; }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/media') {
        const threadId = u.searchParams.get('threadId') || state.currentThreadId;
        const itemId = u.searchParams.get('itemId') || '';
        const t = T.get(threadId);
        const it = t && t.itemIndex.get(itemId);
        const full = it && (it.path || it.text);
        if (!full || it.kind !== 'image') { json(res, 404, { ok: false, error: '图片不存在' }); return; }
        if (!sendLocalFile(res, full, u.searchParams.get('dl') !== '1')) { json(res, 404, { ok: false, error: '图片文件已被移动或删除' }); return; }
        return;
      }
    }
    json(res, 404, { ok: false, error: 'not found' });
  } catch (e) {
    if (!e.status) log('http err', String(e && e.stack || e));
    if (!res.headersSent) json(res, e.status || 500, { ok: false, error: e.status ? e.message : '处理请求失败，请稍后重试', code: e.code || undefined });
    else res.destroy();
  }
});

// This listener is never forwarded. A loopback source alone is ambiguous with SSH tunneling.
const pairServer = http.createServer((req, res) => {
  const host = req.headers.host?.toLowerCase();
  const port = pairServer.address()?.port;
  if (!['127.0.0.1:' + port, 'localhost:' + port].includes(host) || req.method !== 'GET') {
    json(res, 403, { ok: false, error: '请在电脑本机打开配对页' }); return;
  }
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Cross-Origin-Resource-Policy', 'same-origin');
  res.setHeader('Content-Security-Policy', "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'");
  const filename = req.url.split('?')[0];
  if (filename === '/pair-info') return pairingInfo(res);
  const pages = new Map([['/', 'pair.html'], ['/pair', 'pair.html'], ['/qrcode.js', 'qrcode.js'], ['/codex-icon.png', 'codex-icon.png']]);
  const file = pages.get(filename);
  if (!file) return json(res, 404, { ok: false });
  fs.readFile(path.join(DIR, file), (err, data) => {
    if (err) return json(res, 404, { ok: false });
    const type = file.endsWith('.js') ? 'application/javascript' : file.endsWith('.png') ? 'image/png' : 'text/html; charset=utf-8';
    res.writeHead(200, { 'Cache-Control': 'no-store', 'Content-Type': type }); res.end(data);
  });
});
function pairingInfo(res) {
  json(res, 200, { ok: true, token: state.token, port: server.address()?.port || PORT,
    ips: primaryLanIps(), remote: config.remoteAddress(dataDir), ready: appReady, fragment: true });
}
function listen(socket, port, host) {
  return new Promise((resolve, reject) => {
    socket.once('error', reject);
    socket.listen(port, host, () => { socket.removeListener('error', reject); resolve(socket.address().port); });
  });
}
async function start() {
  const httpPort = await listen(server, PORT, HOST);
  let pairPort;
  try { pairPort = await listen(pairServer, PAIR_PORT, '127.0.0.1'); }
  catch (e) { server.close(); throw e; }
  watchDesktop();
  log('API listening', HOST, httpPort);
  log('Pair locally at http://127.0.0.1:' + pairPort + '/pair');
  if (options.rpc) { appReady = true; modelCache = options.models || []; }
  else boot().catch(e => log('boot failed', e.message));
  return { httpPort, pairPort };
}
async function close() {
  closing = true;
  clearInterval(poll); clearTimeout(pendingRefresh);
  dbWatcher?.close(); fs.unwatchFile(CONFIG_FILE);
  for (const t of T.values()) { clearLive(t); clearTimeout(t.releaseTimer); }
  for (const res of clients) res.end();
  if (child && !child.killed) child.stdin.end();
  await Promise.all([server, pairServer].map(s => new Promise(done => { s.close(done); s.closeAllConnections(); })));
}
return { start, close, ...(options.rpc ? { notify: handleNotification, refresh: refreshIndex } : {}) };
}
module.exports = { createBridge };
if (require.main === module) {
  const bridge = createBridge();
  bridge.start().catch(e => { console.error('Codex 远程启动失败', e.message); process.exitCode = 1; });
}
