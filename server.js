// Codex 远程 · 业务桥接。WebRTC 由 desktop/connection 按需加载。
'use strict';
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const crypto = require('node:crypto');
const { spawn } = require('node:child_process');
const config = require('./lib/config');
const artifacts = require('./lib/artifacts');
const { ConnectionManager } = require('./desktop/connection/connection-manager');
const { createDesktopFollower, desktopRunning } = require('./desktop/connection/desktop-follow');
const { EventJournal, TaskIndex } = require('./desktop/connection/sse-resume');
const { digest, mac, same } = require('./desktop/connection/pairing-code');
const { DeviceAuth, header: deviceHeader } = require('./desktop/connection/device-auth');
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
  // Only static event labels and numeric counters reach logs. Never persist RPC payloads or raw errors.
  const entry = String(a[0]).split(' at http')[0] + a.slice(1).filter(Number.isSafeInteger).map(v => ' '+v).join('');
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
const events = new EventJournal();
const tasks = new TaskIndex(path.join(dataDir, 'task-index.json'));
const connections = new ConnectionManager({ dataDir, stun: options.stun, testOrigin: options.rpc && options.testOrigin,
  endpoint: () => ({ host: HOST === '0.0.0.0' ? '127.0.0.1' : HOST === '::' ? '::1' : HOST, port: server.address().port }),
  interfaces: primaryLanIps,
  onRevoke: id => { for (const res of clients) if (res.deviceId === id) res.end(); },
});
const deviceAuth = new DeviceAuth(connections.devices);
let selection = 0, selectionOp = 0, pendingSend = false;
const liveDesktop = createDesktopFollower({ home:codexHome, rpc, apply:applyDesktopTail, current() {
  if (!clients.size || !appReady || closing || pendingSend) return null;
  const t = T.get(state.currentThreadId);
  if (!t || !t.itemsLoaded || t.busy || t.attached || t.archived || isArchived(t.id) || pendingArchives.has(t.id)) return null;
  return { thread:t, version:selection, revision:t.contentRevision, active:remoteStatus.get(t.id) };
}});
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
function refreshIndex(force = false, deferSettings = false) {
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
  else { broadcastThreads(); if (!deferSettings && (changed || force)) publishSettings(); }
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
    t = { id, cwd: cwd || state.cwd, title: '', model: null, effort: null, items: [], itemIndex: new Map(), busy: false, turnId: null, startedAt: null, error: null, notice: null, tokenUsage: null, itemsLoaded: false, snapshotBefore: null, filesByTurn: state.threadFiles[id] || {}, liveFiles: [], liveMap: new Map(), anchors:new Map(), desktopFiles:new Map(), itemChanges:new Map(), liveTimer: null, hasTurnDiff: false, turnDiffFiles: [], attached: false, readOnly: false, hasRollout: false, releaseTimer: null };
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
    items: t.items, ...artifacts.snapshot(t) };
}
function pubState() { return { ...settingsPayload(), ...threadListsPayload() }; }
function activeCwd() { return cleanThreadCwd(T.get(state.currentThreadId)?.cwd || index.map[state.currentThreadId]?.cwd || state.cwd); }

// ---------------- 文件快照（用于识别任务产物） ----------------
const IGNORE_DIRS = new Set(['node_modules', '.git', '__pycache__', '.venv', 'venv', '.cache', '.idea', '.vscode', 'android-tools', 'cache']);
// Do not index private bridge state, deploy credentials or signing files as workspace artifacts.
function privateFile(name) {
  return /^(?:\.env(?:\..*)?|(?:state|relay-(?:config|client)|paired-devices|task-index)\.json(?:\..*)?|server\.log|remote-(?:fixed-)?url\.txt)$|\.(?:dpapi|keystore|jks|pfx|p12|pem|key|sqlite(?:-\w+)?)$/i.test(path.basename(name));
}
function childOf(root, file) {
  const r=path.relative(root,file);
  return r!=='' && r!=='..' && !r.startsWith('..'+path.sep) && !path.isAbsolute(r);
}
function exposedFile(file) {
  if (!file || typeof file!=='string' || privateFile(file)) return false;
  try { return fs.lstatSync(file).isFile() && !privateFile(fs.realpathSync(file)); } catch { return false; }
}
async function scanFiles(root, budgetMs = 6000) {
  const map = new Map();
  const start = Date.now();
  let slice = start;
  let visited = 0;
  let truncated = false;
  const stack = [{ dir: root, rel: '', depth: 0 }];
  while (stack.length) {
    const { dir, rel, depth } = stack.pop();
    if (visited > 40000 || Date.now() - start > budgetMs) { truncated = true; break; }
    let ents;
    try { ents = await fs.promises.readdir(dir, { withFileTypes: true }); } catch (e) { continue; }
    for (const e of ents) {
      // Long Windows directory walks must not starve app-server stdout, TLS or event streams.
      if (Date.now() - slice >= 8) { await new Promise(resolve => setImmediate(resolve)); slice = Date.now(); }
      if (closing || ++visited > 40000 || Date.now() - start > budgetMs) { truncated = true; stack.length = 0; break; }
      const full = path.join(dir, e.name);
      if (childOf(BRIDGE_DIR,full) || (e.isFile() && privateFile(e.name))) continue;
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
    const file=historyFile(cwd || state.cwd,e.rel,e.change);
    if(!file || seen.has(file.path))continue;
    seen.add(file.path);
    out.push(file);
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
function publishLive(t) {
  if(!t.turnId)return;
  const files=artifacts.bind(t.liveFiles,t.turnId,artifacts.replies(t.items),t.anchors,true);
  broadcast('livefiles',{threadId:t.id,turnId:t.turnId,files});
}
function saveTurnFiles(t,turnId,files) {
  if(!turnId || Object.hasOwn(Object.prototype,turnId))return;
  t.filesByTurn[turnId]=files;
  if (!state.threadFiles[t.id])state.threadFiles[t.id]={};
  state.threadFiles[t.id][turnId]=files;
  libraryCache.at=0;
}
function historyFile(cwd,name,change) {
  const full=path.resolve(cwd,name);
  if(!childOf(cwd,full) || !exposedFile(full))return null;
  try {
    if(!childOf(fs.realpathSync(cwd),fs.realpathSync(full)))return null;
    const st=fs.statSync(full);
    if(st.size>300*1024*1024)return null;
    const rel=path.relative(cwd,full).split(path.sep).join('/');
    if(rel.split('/').some(x=>IGNORE_DIRS.has(x) || x.startsWith('.')))return null;
    return {path:full,name:path.basename(full),rel,change,size:st.size,mtimeMs:st.mtimeMs};
  }catch{return null;}
}
function mergeChanges(t,changes,files,anchors) {
  const known=new Set(files.map(f=>f?.path));
  for(const [name,mark] of changes){
    const file=historyFile(t.cwd,name,mark.change);
    if(!file)continue;
    if(!anchors.get(file.path)?.owner)anchors.set(file.path,{...mark,size:file.size,mtimeMs:file.mtimeMs});
    if(!known.has(file.path) && files.length<80){files.push(file);known.add(file.path);}
  }
}
function syncDesktopFiles(t,turns,active) {
  let index,changed=false,persist=false;
  if(t.liveFiles.length && (!active || t.turnId!==turns.at(-1)?.id)){clearLive(t);changed=true;}
  for(const turn of turns){
    if(!turn.id || Object.hasOwn(Object.prototype,turn.id))continue;
    const live=active && turn===turns.at(-1);
    const changes=artifacts.changes(turn);
    if(!changes.size && !t.desktopFiles.has(turn.id))continue;
    const key=JSON.stringify([live,[...changes],(turn.items||[]).filter(it=>it.type==='agentMessage').map(it=>[it.id,it.phase])]);
    if(t.desktopFiles.get(turn.id)===key)continue;
    t.desktopFiles.set(turn.id,key);
    const anchors=new Map(),files=live?[]:[...(t.filesByTurn[turn.id]||[])];
    mergeChanges(t,changes,files,anchors);
    if(live){t.anchors=anchors;t.liveFiles=files;changed=true;continue;}
    if(!files.length)continue;
    index??=artifacts.replies(t.items);
    const bound=artifacts.bind(files,turn.id,index,anchors);
    if(JSON.stringify(bound)===JSON.stringify(t.filesByTurn[turn.id]))continue;
    saveTurnFiles(t,turn.id,bound);changed=persist=true;
  }
  if(persist)saveState();
  return changed;
}
function clearLive(t) {
  if (t.liveTimer) { clearInterval(t.liveTimer); t.liveTimer = null; }
  t.liveFiles = []; t.liveMap = new Map();
}
async function pollLive(t) {
  if (!t.busy || !t.snapshotBefore || t.snapshotBefore.complete === false) return;
  let after;
  if (t.scanInFlight || t.hasTurnDiff || t.hasFileChanges) return;
  const before = t.snapshotBefore, watch = t.liveTimer;
  t.scanInFlight = true;
  try { after = await scanFiles(t.cwd); } catch (e) { return; } finally { t.scanInFlight = false; }
  if (closing || !t.busy || watch !== t.liveTimer || before !== t.snapshotBefore || t.hasTurnDiff || t.hasFileChanges) return;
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
    artifacts.observe(t,t.liveFiles);
    publishLive(t);
    log('live files', t.id, t.liveFiles.length);
  }
}
function startLiveWatch(t) {
  if (t.liveTimer) { clearInterval(t.liveTimer); t.liveTimer = null; }
  t.liveFiles = []; t.liveMap = new Map();
  if (!t.busy || !t.snapshotBefore) return;
  t.liveTimer = setInterval(() => {
    if (!t.busy) { clearLive(t); return; }
    pollLive(t).catch(() => log('live scan failed'));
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
      try { msg = JSON.parse(line); } catch (e) { log('invalid desktop response'); continue; }
      onMessage(msg);
    }
  });
  child.stderr.on('data', d => { const s = d.toString(); if (s.trim()) log('desktop diagnostic'); });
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
    await rpc('initialize', { clientInfo: { name: 'codex-mobile', version: '1.10.0', title: 'Codex Remote' }, capabilities: {} }, 30000);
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
  const stream=fs.createReadStream(full);stream.on('error',()=>res.destroy());res.once('close',()=>stream.destroy());stream.pipe(res);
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
  if (key.startsWith('w|')) {
    const full=libraryExtras.get(key);
    if (!exposedFile(full))return null;
    try {return childOf(fs.realpathSync(state.cwd),fs.realpathSync(full))?full:null;} catch {return null;}
  }
  return null;
}
async function buildLibrary(force) {
  const workspace = state.cwd;
  if (!force && libraryCache.at && Date.now() - libraryCache.at < 12000) return libraryCache.items;
  const items = [];
  const nextExtras = new Map();
  const knownPaths = new Set();
  for (const [threadId, turns] of Object.entries(state.threadFiles || {})) {
    for (const [turnId, arr] of Object.entries(turns || {})) {
      (arr || []).forEach((f, idx) => {
        if (!f || !exposedFile(f.path)) return;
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
          source: 'artifact',threadId,turnId,assistantMessageId:f.assistantMessageId||'',
        });
      });
    }
  }
  try {
    const ws = await scanFiles(workspace);
    const extra = [];
    for (const [full, a] of ws) {
      if (knownPaths.has(full)) continue;
      const ext = path.extname(full).toLowerCase();
      const key = keyForWorkspace(full);
      extra.push({ full,
        key, name: path.basename(full), rel: a.rel, size: a.size, mtimeMs: a.mtimeMs,
        isImage: IMG_EXT.has(ext), isText: TEXT_EXT.has(ext), source: 'workspace',
      });
    }
    extra.sort((a, b) => (b.mtimeMs || 0) - (a.mtimeMs || 0));
    for (const { full, ...item } of extra.slice(0, 90)) { nextExtras.set(item.key,full); items.push(item); }
  } catch (e) { log('library scan fail', String(e)); }
  items.sort((a, b) => (b.mtimeMs || 0) - (a.mtimeMs || 0));
  const out = items.slice(0, 140);
  if (workspace !== state.cwd || closing) throw problem(409, '工作区已切换，请重新加载资料库');
  libraryExtras = nextExtras;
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

function itemKey(turnId,id){return JSON.stringify([turnId||'',id]);}
function upsertItem(t, raw, turnId) {
  const n = normItem(raw);
  if (!n) return null;
  if (turnId) n.turnId = turnId;
  const prev = t.itemIndex.get(itemKey(turnId,n.id));
  if (prev) {
    if (n.kind === 'assistant' && !n.text && prev.text) n.text = prev.text;
    if (n.kind === 'reasoning' && !n.text && prev.text) n.text = prev.text;
    if (n.kind === 'command' && !n.output && prev.output) n.output = prev.output;
    if (!n.turnId && prev.turnId) n.turnId = prev.turnId;
    Object.assign(prev, n);
    return prev;
  }
  t.items.push(n);
  t.itemIndex.set(itemKey(turnId,n.id), n);
  return n;
}

function deltaItem(t, itemId, kind, delta, turnId) {
  if (!itemId || !delta) return null;
  let it = t.itemIndex.get(itemKey(turnId,itemId));
  if (!it) {
    it = { id: itemId, kind, text: '', turnId: turnId || null };
    t.items.push(it);
    t.itemIndex.set(itemKey(turnId,itemId), it);
    // Some providers start with a delta. Older clients need an item before that first delta.
    broadcast('item', { threadId:t.id, turnId:it.turnId, item:it });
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

async function computeFiles(t, turnId) {
  const observed=t.liveFiles.slice();
  clearLive(t);
  broadcast('livefiles', { threadId: t.id, turnId, files: [] });
  const anchors=t.anchors, changes=t.itemChanges, hasDiff=t.hasTurnDiff;
  let diff = [];
  if (t.hasTurnDiff) {
    // 以 Codex 返回的回合 diff 为准：只包含这个会话这一轮真正改动的文件
    diff = (t.turnDiffFiles || []).slice(0, 80);
  } else if (t.hasFileChanges) {
    // If we have per-turn evidence, a scan could add files from another task in this workspace.
    mergeChanges(t,changes,diff,anchors);
  } else if (t.snapshotBefore && t.snapshotBefore.complete !== false) {
    let after;
    const before = t.snapshotBefore;
    try { after = await scanFiles(t.cwd); } catch { log('scan after fail'); return; }
    if (closing)return;
    if(t.busy || before!==t.snapshotBefore || (t.turnId && turnId!==t.turnId)){
      // A later turn owns the workspace now. Keep only evidence collected before that switch.
      const captured=observed.map(({snippet,isImage,...file})=>file);
      if(turnId && captured.length && !t.filesByTurn[turnId]?.length){
        const files=artifacts.bind(captured,turnId,artifacts.replies(t.items),anchors);
        saveTurnFiles(t,turnId,files);saveState();broadcast('files',{threadId:t.id,turnId,files});
      }
      return;
    }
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
  if(hasDiff){
    for(const [name,mark] of changes){
      const full=path.resolve(t.cwd,name);
      if(!anchors.get(full)?.owner)anchors.set(full,mark);
    }
  }
  if(!diff.length && t.filesByTurn[turnId]?.length)return;
  diff=artifacts.bind(diff,turnId,artifacts.replies(t.items),anchors);
  saveTurnFiles(t,turnId,diff);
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
      if (st === 'idle' && t.busy) { t.busy = false; clearLive(t); broadcast('livefiles', { threadId, turnId:t.turnId, files: [] }); broadcast('turn', { threadId, turnId:t.turnId,busy: false }); if (t.hasRollout) scheduleThreadRelease(t, 1800); }
      break;
    }
    case 'turn/started': {
      const t = threadRuntime(threadId);
      if(p.turn?.id && (t.notifiedTurn===p.turn.id || Object.hasOwn(t.filesByTurn,p.turn.id)))break;
      t.notifiedTurn=p.turn?.id;
      if (t.releaseTimer) { clearTimeout(t.releaseTimer); t.releaseTimer = null; }
      if(t.turnId && t.turnId!==p.turn?.id){clearLive(t);t.snapshotBefore=null;}
      t.anchors=new Map();t.itemChanges=new Map();t.hasFileChanges=false;
      t.busy = true; t.turnId = (p.turn && p.turn.id) || t.turnId; t.startedAt = Date.now(); t.error = null; t.notice = null; t.hasRollout = true; t.attached = true; t.readOnly = false;
      t.hasTurnDiff = false; t.turnDiffFiles = [];
      broadcast('turn', { threadId, busy: true, turnId: t.turnId, startedAt: t.startedAt });
      break;
    }
    case 'turn/completed': {
      const t = threadRuntime(threadId);
      const turn = p.turn || {};
      if(turn.id && t.turnId && turn.id!==t.turnId)break;
      if(!t.busy && t.filesByTurn[turn.id])break;
      if(!t.turnId && turn.id)t.turnId=turn.id;
      for(const raw of turn.items||[]){
        const it=upsertItem(t,raw,turn.id||t.turnId);
        if(it)broadcast('item',{threadId,turnId:it.turnId,item:it});
      }
      if(turn.items?.some(i=>i.type==='fileChange' && i.status==='completed')){
        t.hasFileChanges=true;
        artifacts.changes(turn,t.itemChanges);
      }
      t.busy = false; remoteStatus.delete(threadId);
      if (turn.status === 'failed' || turn.status === 'interrupted' || turn.error) {
        t.error = turn.error ? (turn.error.message || JSON.stringify(turn.error)) : (turn.status === 'interrupted' ? '已停止' : null);
      }
      const meta = metaOf(threadId); if (meta) { meta.updatedAt = Math.floor(Date.now() / 1000); saveState(); }
      broadcast('turn', { threadId, busy: false, turnId: turn.id || t.turnId, status: turn.status, error: t.error, durationMs: turn.durationMs || (t.startedAt ? Date.now() - t.startedAt : null) });
      computeFiles(t, turn.id || t.turnId).catch(() => log('computeFiles fail'));
      // 回合结束后释放 Codex 的单写者锁，电脑端 Codex 才能打开并继续这个手机创建的会话
      scheduleThreadRelease(t, 1500);
      break;
    }
    case 'item/started':
    case 'item/completed': {
      if (!threadId || !p.item) break;
      const t = threadRuntime(threadId);
      const it = upsertItem(t, p.item, p.turnId || (t.busy?t.turnId:null));
      if (it) broadcast('item', { threadId, turnId:it.turnId, item: it });
      if(t.busy && it?.turnId===t.turnId && it?.kind==='filechange' && m==='item/completed' && it.status==='completed'){
        t.hasFileChanges=true;
        const after=artifacts.replies(t.items).get(t.turnId)?.ids.length||0;
        artifacts.changes({items:[p.item]},t.itemChanges,after);
        if(!t.hasTurnDiff){
          const files=[];
          mergeChanges(t,t.itemChanges,files,t.anchors);
          t.liveFiles=files;
          publishLive(t);
        }
      }
      if(it?.kind==='assistant' && it.turnId===t.turnId && t.liveFiles.length)publishLive(t);
      break;
    }
    case 'item/agentMessage/delta': {
      const t = threadRuntime(threadId);
      const turnId=p.turnId || (t.busy?t.turnId:null);
      const fresh=!t.itemIndex.has(itemKey(turnId,p.itemId));
      const it = deltaItem(t, p.itemId, 'assistant', p.delta, turnId);
      if(fresh && it?.turnId===t.turnId && t.liveFiles.length)publishLive(t);
      if (it) broadcast('delta', { threadId, itemId: p.itemId, kind: it.kind, turnId: it.turnId, field: 'text', delta: p.delta });
      break;
    }
    case 'item/reasoning/summaryTextDelta':
    case 'item/reasoning/textDelta': {
      const t = threadRuntime(threadId);
      const it = deltaItem(t, p.itemId, 'reasoning', p.delta, p.turnId || (t.busy?t.turnId:null));
      if (it) broadcast('delta', { threadId, itemId: p.itemId, kind: it.kind, turnId: it.turnId, field: 'text', delta: p.delta });
      break;
    }
    case 'item/commandExecution/outputDelta': {
      const t = threadRuntime(threadId);
      const turnId=p.turnId || (t.busy?t.turnId:null);
      let it = t.itemIndex.get(itemKey(turnId,p.itemId));
      if (!it) { it = { id: p.itemId, kind: 'command', command: '', output: '', status: 'inProgress', turnId }; t.items.push(it); t.itemIndex.set(itemKey(turnId,p.itemId), it); broadcast('item', { threadId,turnId, item:it }); }
      it.output = (it.output || '') + (p.delta || '');
      broadcast('delta', { threadId, itemId: p.itemId, kind: 'command', turnId, field: 'output', delta: p.delta });
      break;
    }
    case 'turn/diff/updated': {
      const t = threadRuntime(threadId);
      if(!t.busy || !t.turnId || (p.turnId && p.turnId!==t.turnId))break;
      t.hasTurnDiff = true;
      const files = filesFromUnifiedDiff(p.diff || '', t.cwd);
      artifacts.observe(t,files,p.assistantMessageId);
      t.turnDiffFiles = files;
      // 过程文件也只用本回合真实改动，避免同文件夹里其他会话的构建产物混进来
      t.liveMap = new Map();
      for (const f of files) {
        let st; try { st = fs.statSync(f.path); } catch (e) { continue; }
        t.liveMap.set(f.path, makeLiveFile(f.path, { rel: f.rel, size: st.size, mtimeMs: st.mtimeMs }, f.change, p.turnId || t.turnId));
      }
      t.liveFiles = Array.from(t.liveMap.values()).sort((x, y) => y.mtimeMs - x.mtimeMs).slice(0, 60);
      publishLive(t);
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
      log('error notification');
      if (t) { t.notice = msgText.slice(0, 500); broadcast('notice', { threadId, text: msgText.slice(0, 500), level: 'error' }); }
      break;
    }
    case 'warning': {
      const text = typeof p.message === 'string' ? p.message : JSON.stringify(p).slice(0, 300);
      log('warning');
      if (threadId) broadcast('notice', { threadId, text, level: 'warn' });
      break;
    }
    default: break;
  }
}

// ---------------- SSE ----------------
function broadcast(event, data) {
  const t = data.threadId && T.get(data.threadId);
  if (t && ['turn','item','delta'].includes(event)) t.contentRevision = (t.contentRevision || 0) + 1;
  const payload = events.append(event, data);
  try { tasks.event(event, data, events.cursor); } catch { log('task metadata unavailable'); }
  for (const res of clients) {
    try {
      if (res.writableLength > 4 * 1024 * 1024) res.destroy();
      else { res.lastLiveWrite = Date.now(); res.write(payload); }
    } catch { res.destroy(); }
  }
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

// Use the latest persisted turns for desktop-owned work. Only send changed items. Rebuild on rollback.
function historyItems(turns, active = false) {
  const items = [];
  for (const turn of turns) for (const raw of turn.items || []) {
    const n = normItem(raw);
    if (!n || (n.kind === 'reasoning' && !n.text)) continue;
    if (n.kind === 'command' && n.status === 'inProgress' && turn.status !== 'inProgress' && !(active && turn === turns.at(-1))) n.status = 'failed';
    n.turnId = turn.id; items.push(n);
  }
  return items;
}
function applyDesktopTail(t, turns, full, active) {
  const last = turns.at(-1);
  const before = t.items;
  const ids = new Set(turns.map(turn => turn.id));
  let at = full ? 0 : before.length;
  while (at && ids.has(before[at-1].turnId)) at--;
  const tail = historyItems(turns, active);
  const changes = [];
  let replace = at + tail.length < before.length;
  for (let i=0; i<tail.length && !replace; i++) {
    const next = tail[i], old = before[at+i];
    if (!old) { changes.push(['item',{threadId:t.id,turnId:next.turnId,item:next}]); continue; }
    if (old.id !== next.id || old.kind !== next.kind || old.turnId !== next.turnId) { replace = true; break; }
    if (JSON.stringify(old) === JSON.stringify(next)) continue;
    const field = next.kind === 'command' ? 'output' : 'text';
    const a = old[field], b = next[field];
    if (typeof a === 'string' && typeof b === 'string' && b.length > a.length && b.startsWith(a) &&
        JSON.stringify({...next,[field]:a}) === JSON.stringify(old)) {
      changes.push(['delta',{threadId:t.id,turnId:next.turnId,itemId:next.id,kind:next.kind,field,delta:b.slice(a.length)}]);
    } else changes.push(['item',{threadId:t.id,turnId:next.turnId,item:next}]);
  }
  const transition = !!t.externalBusy !== active || (active && t.turnId !== last?.id);
  t.lastTurnId = last?.id || '';
  remoteStatus.set(t.id, active);
  if (replace || changes.length) {
    t.items = before.slice(0,at).concat(tail);
    t.itemIndex = new Map(t.items.map(n => [itemKey(n.turnId,n.id),n]));
  }
  const filesChanged=syncDesktopFiles(t,turns,active);
  if (!transition && !replace && !changes.length && !filesChanged) return;
  t.contentRevision = (t.contentRevision || 0) + 1;
  t.externalBusy = active;
  if (transition) {
    t.turnId = last?.id || null;
    t.startedAt = active ? (last?.startedAt ? last.startedAt * 1000 : Date.now()) : null;
    if (active) { t.notice = desktopNotice; t.error = null; }
    else if (t.notice === desktopNotice) t.notice = null;
    broadcastThreads();
  }
  if (replace || transition || filesChanged || changes.length > 48) {
    broadcast('init',{ready:appReady,state:pubState(),thread:pubThread(t),serverTime:Date.now(),liveSync:1});
  } else for (const [type,data] of changes) broadcast(type,data);
}
const desktopNotice = '电脑端正在运行，手机会同步可用的进度。任务结束后即可继续。';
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
    const startRevision = t?.contentRevision || 0;
    const r = await rpc('thread/read', { threadId, includeTurns: true }, 60000);
    const th = r.thread || {};
    if (th.id !== threadId || !Array.isArray(th.turns)) throw new Error('无法确认这条对话的历史');
    const saved = th.turns.at(-1);
    const external = !t?.attached && (th.status?.type === 'active' ||
      await desktopRunning(codexHome,th.path,threadId,saved,!!t?.externalBusy && t.turnId === saved?.id));
    const newer = T.get(threadId);
    if (newer && (newer.busy || (newer.contentRevision || 0) !== startRevision)) return newer;
    if (!t) t = threadRuntime(threadId, th.cwd || cwd);
    t.cwd = th.cwd || cwd;
    if (th.name) t.title = th.name; else if (!t.title || t.title === '新对话') t.title = th.preview || (meta && meta.title) || '新对话';
    t.hasRollout = true;
    if (!t.busy) {
      const turns = th.turns || [], last = turns.at(-1);
      t.rolloutPath = th.path || null;
      t.lastTurnId = last?.id || '';
      t.contentRevision = (t.contentRevision || 0) + 1;
      t.items = historyItems(turns,external);
      t.itemIndex = new Map(t.items.map(n => [itemKey(n.turnId,n.id),n]));
      const lastInProgress = last?.status === 'inProgress' ? last : null;
      t.itemsLoaded = true;
      t.filesByTurn = state.threadFiles[threadId] || {};
      t.externalBusy = !t.attached && external;
      syncDesktopFiles(t,turns,t.externalBusy);
      remoteStatus.set(threadId, t.externalBusy);
      if (!t.externalBusy && t.notice?.startsWith('电脑端正在运行')) t.notice = null;
      if (lastInProgress && t.attached) { t.busy = true; t.turnId = lastInProgress.id; t.startedAt = Date.now() - 1000; t.snapshotBefore = null; }
      else if (t.externalBusy) {
        t.busy = false; t.notice = desktopNotice; t.turnId = last?.id || null;
        t.startedAt = last?.startedAt ? last.startedAt*1000 : t.startedAt || Date.now();
      }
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

async function sendMessage(text, requestId) {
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
  tasks.attach(requestId, t.id);
  t.busy = true; t.startedAt = Date.now(); t.error = null; t.notice = null; t.turnId = null; t.readOnly = false;
  t.hasTurnDiff = false; t.turnDiffFiles = []; t.anchors=new Map();t.itemChanges=new Map();t.hasFileChanges=false;
  broadcast('turn', { threadId: t.id, busy: true, startedAt: t.startedAt });
  try { t.snapshotBefore = await scanFiles(t.cwd, 350); } catch (e) { t.snapshotBefore = null; }
  startLiveWatch(t);
  try {
    // summary:auto 请求模型返回可展示的思考摘要（不包含原始思维链）
    const r = await rpc('turn/start', { threadId: t.id, input: [{ type: 'text', text }], effort: t.effort || state.effort, model: t.model || state.model, summary: 'auto' }, 60000);
    if (r && r.turn && r.turn.id) t.turnId = r.turn.id;
    t.hasRollout = true; t.attached = true;
    return { ok: true, threadId: t.id, thread: pubThread(t) };
  } catch (e) {
    t.busy = false; t.error = String(e.message || e); t.snapshotBefore = null;
    clearLive(t); broadcast('livefiles', { threadId: t.id, turnId:t.turnId,files: [] });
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
  if (id && T.get(id)?.externalBusy && state.currentThreadId === id) throw problem(409, desktopNotice);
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
  return { liveSync:1, ready: appReady, state: pubState(), thread: pubThread(t), cursor: events.cursor, serverTime: Date.now() };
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
    const t = T.get(entry.id);
    remoteStatus.set(entry.id, entry.status.type === 'active' || (entry.id === state.currentThreadId && !!t?.externalBusy));
    if (t?.externalBusy && entry.id !== state.currentThreadId && entry.status.type === 'idle') {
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
        const live = await desktopRunning(codexHome,remote.path,id,remote.turns?.at(-1));
        if (busy() || live || remote.status?.type === 'active' || remote.turns?.some(t => t.status === 'inProgress') ||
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
      // saveSettings publishes the final settings once, after applying the whole form.
      if (!refreshIndex(false, true) || model && index.map[target]?.model !== model || effort && index.map[target]?.effort !== effort) {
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
  if (cwd !== null) { state.cwd = path.resolve(cwd); libraryExtras.clear(); libraryCache.at = 0; pluginCache.at = 0; }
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
  const raw = Buffer.concat(chunks, bytes);
  if (req.bodyDigest && !same(req.bodyDigest, digest(raw))) throw problem(400, '提交内容校验失败');
  if (!bytes) return {};
  try {
    const value = JSON.parse(raw.toString('utf8'));
    if (value && typeof value === 'object' && !Array.isArray(value)) return value;
  } catch {}
  throw problem(400, '请求格式不正确');
}
function json(res, code, obj) { const s = JSON.stringify(obj); res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }); res.end(s); }
function tokenOk(req, u) {
  if (req.deviceId) return !!connections.devices.keyHash(req.deviceId);
  const tk = u.searchParams.get('t') || req.headers['x-token'] || '';
  if (!tk) return false;
  if (connections.devices.valid(tk)) return true;
  try { return crypto.timingSafeEqual(Buffer.from(String(tk)), Buffer.from(state.token)); } catch (e) { return false; }
}
function primaryLanIps() {
  if (options.interfaces) return options.interfaces;
  const ifs = os.networkInterfaces();
  const out = [];
  for (const name of Object.keys(ifs)) {
    for (const a of ifs[name] || []) {
      if (a.family === 'IPv4' && !a.internal && /^(?:10\.|172\.(?:1[6-9]|2\d|3[01])\.|192\.168\.|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.|169\.254\.)/.test(a.address)) {
        const mask = a.netmask.split('.').map(Number);
        const network = a.address.split('.').map((n, i) => Number(n) & mask[i]).join('.');
        out.push({ name, address: a.address, subnet: network + '/' + (a.cidr?.split('/')[1] || 32) });
      }
    }
  }
  const good = out.filter(x => !/vgate|virtual|vmware|vbox|hyper-v|wsl|loopback|tun|tap|meta|mihomo|clash|zero/i.test(x.name));
  return (good.length ? good : out);
}
function resolveTurnFile(threadId, turnId, idx, liveId) {
  const t = T.get(threadId);
  if (turnId === '__live') {
    const f = t && t.liveFiles && t.liveFiles[idx];
    if (f && liveId!=null && artifacts.liveId(t.turnId,f)!==liveId)return null;
    return f ? f.path : null;
  }
  const list = (t && t.filesByTurn && t.filesByTurn[turnId]) || (((state.threadFiles || {})[threadId] || {})[turnId]);
  const f = list && list[idx];
  return f ? f.path : null;
}
function sendLocalFile(res, full, inline, nameHint) {
  if (!exposedFile(full))return false;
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
  const stream=fs.createReadStream(full);stream.on('error',()=>res.destroy());res.once('close',()=>stream.destroy());stream.pipe(res);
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
    if (req.method === 'GET' && u.pathname === '/health') {
      const local = ['127.0.0.1', '::1', '::ffff:127.0.0.1'].includes(req.socket.remoteAddress);
      json(res, 200, { ok: true, ready: appReady, pid: process.pid, version: '1.10.0', liveSync:1, ...(local ? { pairPort: pairServer.address()?.port } : {}) }); return;
    }
    if (req.method === 'GET' && u.pathname === '/pair-info') {
      if (!tokenOk(req, u)) { json(res, 401, { ok: false, error: '需先在电脑本机配对' }); return; }
      pairingInfo(res); return;
    }

    if (req.headers[deviceHeader] && u.pathname.startsWith('/api/')) deviceAuth.check(req);
    if (req.method === 'GET' && u.pathname === '/api/connect/probe') {
      const proof = connections.devices.probe(u.searchParams.get('id'), u.searchParams.get('nonce'));
      json(res, 200, { ok: true, proof, ready: appReady }); return;
    }
    if (req.method === 'POST' && u.pathname === '/api/connect/claim') {
      json(res, 200, connections.tickets.claim(await readBody(req, 4096))); return;
    }
    if (req.method === 'POST' && u.pathname === '/api/connect/answer') {
      json(res, 200, connections.answer((await readBody(req, 8192)).code, req.deviceId || '')); return;
    }
    if (u.pathname.startsWith('/api/')) {
      if (!tokenOk(req, u)) { json(res, 401, { ok: false, error: 'unauthorized', code: 'BAD_TOKEN' }); return; }

      if (req.method === 'GET' && u.pathname === '/api/connection') {
        json(res, 200, { ok: true, ready: appReady, serverTime: Date.now(), cursor: events.cursor, currentThreadId: state.currentThreadId }); return;
      }
      if (req.method === 'POST' && u.pathname === '/api/connect/offer') {
        const body = await readBody(req, 1024);
        if (!req.deviceId) throw problem(401, '请使用新版配对');
        const offer = await connections.create({ p2p: true, stun: body.stun === true }, req.deviceId);
        offer.proof = mac(connections.devices.keyHash(req.deviceId), 'offer:' + req.deviceNonce + ':' + offer.code);
        json(res, 200, offer); return;
      }
      const taskPath = /^\/api\/tasks\/([a-zA-Z0-9_-]{16,96})\/(status|events)$/.exec(u.pathname);
      if (req.method === 'GET' && taskPath) {
        const task = tasks.get(taskPath[1]);
        if (!task) throw problem(404, '未找到提交记录，请核对会话后再操作');
        const tail = taskPath[2] === 'events' ? tasks.events(task, events, u.searchParams.get('after')) : {};
        json(res, 200, { ok: true, task, ...tail }); return;
      }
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
        if (u.searchParams.get('poll') === '1') {
          // A bounded fallback for an open event stream buffered by the network. No thread/read or task mutation.
          const cursor = u.searchParams.get('after');
          const replay = (state.currentThreadId || '') === (u.searchParams.get('threadId') || '') ? events.after(cursor) : null;
          const frames = [];
          let bytes = 0;
          for (const record of replay || []) {
            if (frames.length && (bytes + record.size > 256 * 1024 || frames.length >= 128)) break;
            const [name, data, id] = record.frame.split('\n');
            frames.push({ type:name.slice(7), data:data.slice(6), id:id.slice(4) });
            bytes += record.size;
          }
          json(res,200,{ok:true,reset:!replay,more:!!replay && replay.length > frames.length,frames}); return;
        }
        req.socket.setNoDelay(true); req.socket.setKeepAlive(true, 15000);
        res.writeHead(200, { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache, no-transform', Connection: 'keep-alive', 'X-Accel-Buffering': 'no' });
        res.flushHeaders();
        res.write('retry: 1500\n\n');
        const live = u.searchParams.get('live') === '1';
        res.lastLiveWrite = Date.now();
        const hb = setInterval(() => {
          if (res.destroyed || res.writableNeedDrain) return;
          const active = pendingSend || isRunning(state.currentThreadId);
          if (!live || Date.now() - res.lastLiveWrite >= (active ? 145 : 665)) { res.write(': ping\n\n'); res.lastLiveWrite = Date.now(); }
        }, live ? 200 : 15000);
        hb.unref();
        res.once('close', () => { clearInterval(hb); clients.delete(res); });
        const key = req.headers['x-token'] || u.searchParams.get('t') || '';
        res.deviceId = req.deviceId || digest(key).slice(0, 16);
        const cursor = req.headers['last-event-id'] || u.searchParams.get('after');
        const replay = events.after(cursor);
        if (replay && (u.searchParams.get('threadId') || '') === (state.currentThreadId || '')) {
          for (const record of replay) res.write(record.frame);
          res.write(events.frame('resumed', { liveSync:1, ready: appReady, currentThreadId: state.currentThreadId }));
        } else {
          const snapshot = await currentSnapshot();
          if (res.destroyed || !tokenOk(req, u)) { res.end(); return; }
          res.write(events.frame('init', snapshot));
        }
        clients.add(res);
        return;
      }
      if (req.method === 'POST' && u.pathname === '/api/send') {
        const body = await readBody(req);
        const requestId = body.requestId ?? crypto.randomBytes(16).toString('hex');
        const prior = tasks.get(requestId);
        if (prior) { json(res, 200, { ok: true, duplicate: true, task: prior, threadId: prior.threadId }); return; }
        assertSelection(body);
        assertWritable(state.currentThreadId);
        const text = String(body.text || '').trim();
        if (!text) throw problem(400, '消息为空');
        if (pendingSend) throw problem(409, '消息正在提交，请稍候');
        tasks.begin(requestId, state.currentThreadId || '', events.cursor);
        pendingSend = true;
        try { json(res, 200, { ...await sendMessage(text, requestId), requestId }); }
        catch (err) { tasks.finish(requestId, err.status && err.status < 500 ? 'rejected' : 'unknown'); throw err; }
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
          const items = await buildLibrary(u.searchParams.get('refresh') === '1');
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
        try { fs.writeFileSync(target, buf, {flag:'wx',mode:0o600}); libraryCache.at=0; } catch (e) { json(res, 500, { ok: false, error: '保存失败：' + String(e.message || e) }); return; }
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
        const full = resolveTurnFile(threadId, turnId, idx, u.searchParams.get('liveId'));
        if (!full) { json(res, 404, { ok: false, error: '文件不存在或已过期' }); return; }
        if (!sendLocalFile(res, full, false)) { json(res, 404, { ok: false, error: '文件已被移动或删除' }); return; }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/preview') {
        const threadId = u.searchParams.get('threadId') || state.currentThreadId;
        const turnId = u.searchParams.get('turnId') || '';
        const idx = parseInt(u.searchParams.get('idx') || '-1', 10);
        const full = resolveTurnFile(threadId, turnId, idx, u.searchParams.get('liveId'));
        if (!full) { json(res, 404, { ok: false, error: '文件不存在或已过期' }); return; }
        if (!sendLocalFile(res, full, true)) { json(res, 404, { ok: false, error: '文件已被移动或删除' }); return; }
        return;
      }
      if (req.method === 'GET' && u.pathname === '/api/media') {
        const threadId = u.searchParams.get('threadId') || state.currentThreadId;
        const itemId = u.searchParams.get('itemId') || '';
        const t = T.get(threadId);
        const turnId=u.searchParams.get('turnId');
        const it = t && (turnId ? t.itemIndex.get(itemKey(turnId,itemId)) : t.items.findLast(x=>x.id===itemId));
        const full = it && (it.path || it.text);
        if (!full || it.kind !== 'image') { json(res, 404, { ok: false, error: '图片不存在' }); return; }
        if (!sendLocalFile(res, full, u.searchParams.get('dl') !== '1')) { json(res, 404, { ok: false, error: '图片文件已被移动或删除' }); return; }
        return;
      }
    }
    json(res, 404, { ok: false, error: 'not found' });
  } catch (e) {
    if (!e.status) log('http request failed', e.code || e.name || 'unknown');
    if (!res.headersSent) json(res, e.status || 500, { ok: false, error: e.status ? e.message : '处理请求失败，请稍后重试', code: e.code || undefined });
    else res.destroy();
  }
});

// This listener is never forwarded. A loopback source alone is ambiguous with SSH tunneling.
const pairServer = http.createServer(async (req, res) => {
  const host = req.headers.host?.toLowerCase();
  const port = pairServer.address()?.port;
  if (!['127.0.0.1:' + port, 'localhost:' + port].includes(host) || !['GET','POST'].includes(req.method)) {
    json(res, 403, { ok: false, error: '请在电脑本机打开配对页' }); return;
  }
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Cross-Origin-Resource-Policy', 'same-origin');
  res.setHeader('Content-Security-Policy', "default-src 'self'; script-src 'self'; media-src 'self' blob:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'");
  const filename = req.url.split('?')[0];
  if (req.method === 'POST') {
    if (req.headers['x-codex-pair'] !== '2' || (req.headers.origin && req.headers.origin !== 'http://' + host)) return json(res, 403, { ok: false });
    try { return json(res, 200, await connections.management(filename, await readBody(req, 8192))); }
    catch (err) { return json(res, err.status || 500, { ok: false, error: err.status ? err.message : '配对失败，请重新生成' }); }
  }
  if (filename === '/pair-info') return pairingInfo(res, true);
  if (filename === '/relay-guide' || filename === '/relay-admin') {
    try {
      const {renderGuide}=require('./desktop/connection/relay-guide');
      const html=renderGuide({admin:filename==='/relay-admin'});
      res.writeHead(200,{'content-type':'text/html; charset=utf-8','cache-control':'no-store','x-content-type-options':'nosniff'});
      res.end(html);
    } catch {json(res,404,{ok:false,error:'本机教程不完整，请重新解压完整电脑包'});}
    return;
  }
  const pages = new Map([['/', 'pair.html'], ['/pair', 'pair.html'], ['/qrcode.js', 'qrcode.js'], ['/codex-icon.png', 'codex-icon.png']]);
  if (/^\/docs\/images\/relay-[a-z-]+\.png$/.test(filename)) pages.set(filename,filename.slice(1));
  pages.set('/pairing-ui.js', 'desktop/connection/pairing-ui.js');
  if (filename === '/jsQR.js') {
    try { pages.set('/jsQR.js', path.relative(DIR, require.resolve('jsqr'))); } catch {}
  }
  const file = pages.get(filename);
  if (!file) return json(res, 404, { ok: false });
  fs.readFile(path.join(DIR, file), (err, data) => {
    if (err) return json(res, 404, { ok: false });
    const type = file.endsWith('.js') ? 'application/javascript' : file.endsWith('.png') ? 'image/png' : 'text/html; charset=utf-8';
    res.writeHead(200, { 'Cache-Control': 'no-store', 'Content-Type': type }); res.end(data);
  });
});
function pairingInfo(res, local = false) {
  json(res, 200, { ok: true, port: server.address()?.port || PORT, ips: primaryLanIps(), ready: appReady,
    ...(local ? { relayStatus: connections.relay.publicStatus(), remote: connections.relay.address(), stun: !!connections.stun.length, accepted: [...connections.tickets.accepted.keys()], devices: connections.devices.publicList(), pending: [...connections.tickets.pending.keys()] } : {}) });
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
  connections.relay.restore();
  watchDesktop(); liveDesktop.start();
  log('API listening', HOST, httpPort);
  log('Pair locally at http://127.0.0.1:' + pairPort + '/pair');
  if (options.rpc) { appReady = true; modelCache = options.models || []; }
  else boot().catch(e => log('boot failed', e.message));
  return { httpPort, pairPort };
}
async function close() {
  closing = true; liveDesktop.close();
  connections.close();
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
