'use strict';
// Read only the currently displayed, detached desktop thread. Never resume it or acquire a writer.
const fs = require('node:fs/promises');
const path = require('node:path');
const { performance } = require('node:perf_hooks');
const { cleanThreadCwd } = require('../../lib/thread-store');

function sessionFile(home, file, id) {
  if (typeof file !== 'string' || !path.isAbsolute(file) || !/^[A-Za-z0-9_-]{1,96}$/.test(id)) return null;
  const root = path.resolve(home, 'sessions');
  const absolute = path.resolve(cleanThreadCwd(file));
  const rel = path.relative(root, absolute);
  if (path.isAbsolute(rel) || rel.split(path.sep).includes('..') || !path.basename(absolute).startsWith('rollout-') ||
      !path.basename(absolute).endsWith('-' + id + '.jsonl')) return null;
  return absolute;
}

// An independent app-server can label an unfinished, detached history "interrupted".
// Use only lifecycle markers for the matching turn. All display text still comes from the read APIs.
async function desktopRunning(home, file, id, turn, previous = false) {
  if (turn?.status === 'inProgress') return true;
  if (turn?.status !== 'interrupted' || !turn.id || turn.completedAt != null) return false;
  const target = sessionFile(home, file, id);
  if (!target) return false;
  let handle;
  try {
    const root = await fs.realpath(path.join(home, 'sessions'));
    const resolved = await fs.realpath(target);
    if (!sessionFile(path.dirname(root), resolved, id) || path.relative(root, resolved) !== path.relative(path.resolve(home,'sessions'), target)) return false;
    handle = await fs.open(resolved, 'r');
    const stat = await handle.stat();
    if (!stat.isFile() || Date.now() - stat.mtimeMs > 180000) return false;
    const length = Math.min(128 * 1024, stat.size);
    const chunk = Buffer.alloc(length);
    const {bytesRead} = await handle.read(chunk,0,length,stat.size-length);
    const lines = chunk.toString('utf8',0,bytesRead).split('\n');
    for (let i = lines.length - 1; i >= (length < stat.size ? 1 : 0); i--) {
      const line = lines[i];
      if (line.length > 8192 || !/"(?:task_started|task_complete|turn_aborted|task_aborted)"/.test(line)) continue;
      let entry;
      try { entry = JSON.parse(line); } catch { continue; }
      if (entry.type !== 'event_msg') continue;
      const marker = entry.payload;
      if (!marker || (marker.turn_id && marker.turn_id !== turn.id)) continue;
      if (marker.type === 'task_started') return marker.turn_id === turn.id;
      if (['task_complete','turn_aborted','task_aborted'].includes(marker.type)) return false;
    }
    // A long block of tool output can push the start marker out of the bounded tail.
    return previous && stat.size > length;
  } catch { return previous; }
  finally { if (handle) await handle.close().catch(()=>{}); }
}

function createDesktopFollower({ home, current, rpc, apply }) {
  let stopped = false, timer, polling = false, last = null, noTail = false;
  const valid = sample => {
    const now = current();
    return !stopped && now && now.thread === sample.thread && now.version === sample.version && now.revision === sample.revision;
  };
  async function poll() {
    if (stopped || polling) return;
    const watching = current();
    if (!watching) { last = null; return; }
    const sample = { ...watching };
    const t = sample.thread;
    polling = true;
    try {
      let file = sessionFile(home,t.rolloutPath,t.id);
      let mark = null;
      if (file) {
        try { const stat = await fs.stat(file); mark = stat.size + ':' + stat.mtimeMs; } catch {}
      }
      if (!valid(sample)) return;
      const previous = last && last.id === t.id && last.version === sample.version ? last : null;
      const now = performance.now();
      // Some filesystems coalesce timestamps. Never let a stale mark delay discovery for seconds.
      if (previous && mark === previous.mark && !t.externalBusy && !t.readOnly && !sample.active && now - previous.at < 410) return;
      let turns, full = false, active;
      if (!noTail && t.hasRollout !== false) {
        try {
          const page = await rpc('thread/turns/list', { threadId:t.id, limit:2, sortDirection:'desc', itemsView:'full' }, 3000);
          if (!Array.isArray(page.data) || page.data.some(turn => !Array.isArray(turn.items) || (turn.itemsView && turn.itemsView !== 'full'))) noTail = true;
          else turns = page.data.slice().reverse();
        } catch (err) {
          if (!/unsupported|unknown (?:method|request)|method not found|invalid (?:params|request)|experimental|not supported|-32601/i.test(String(err?.message))) throw err;
          noTail = true;
        }
      }
      if (!valid(sample)) return;
      // A gap (including a rollback) needs a fresh history. Never concatenate unrelated turns.
      if (!turns || (t.lastTurnId && !turns.some(v => v.id === t.lastTurnId)) || (!t.lastTurnId && turns.length > 1)) {
        if (t.hasRollout === false) last = {id:t.id, version:sample.version, mark, at:now};
        const {thread} = await rpc('thread/read', {threadId:t.id, includeTurns:true}, 4500);
        if (!valid(sample) || thread?.id !== t.id || !Array.isArray(thread.turns)) return;
        full = true; turns = thread.turns; active = thread.status?.type === 'active';
        file = sessionFile(home,thread.path,t.id) || file;
      }
      if (!valid(sample) || turns.some(turn => !turn.id || !Array.isArray(turn.items))) return;
      const latest = turns.at(-1);
      const running = !!active || await desktopRunning(home,file,t.id,latest,!!t.externalBusy && t.turnId === latest?.id);
      if (!valid(sample)) return;
      if (full) { t.hasRollout = true; t.rolloutPath = file; }
      apply(t, turns, full, running);
      last = { id:t.id, version:sample.version, mark, at:now };
    } catch {
      // A busy desktop or unavailable history must not terminate the stream or clear read-only state.
    } finally { polling = false; }
  }
  return {
    start() { if (!timer) timer = setInterval(poll, 240).unref(); },
    close() { stopped = true; clearInterval(timer); },
    poll,
  };
}
module.exports = {createDesktopFollower, desktopRunning};
