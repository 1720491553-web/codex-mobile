'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { DatabaseSync } = require('node:sqlite');

function cleanThreadCwd(value) {
  const cwd = String(value || '');
  if (cwd.startsWith('\\\\?\\UNC\\')) return '\\\\' + cwd.slice(8);
  return cwd.startsWith('\\\\?\\') ? cwd.slice(4) : cwd;
}

// Use a single consistent snapshot for both lists. Never mistake a busy/missing DB for an unarchive.
function createThreadStore(home, log = () => {}) {
  let lastIndex = null;
  let lastError = '';
  function dbFile() {
    const names = fs.readdirSync(home).filter(name => /^state_\d+\.sqlite$/.test(name));
    names.sort((a, b) => Number(b.match(/\d+/)[0]) - Number(a.match(/\d+/)[0]));
    return names.length ? path.join(home, names[0]) : null;
  }
  function withDb(write, fn) {
    const file = dbFile();
    if (!file) throw new Error('Codex 会话数据库不可用');
    const db = new DatabaseSync(file, { readOnly: !write });
    try {
      db.exec(write ? 'PRAGMA busy_timeout=4000' : 'PRAGMA busy_timeout=100');
      return fn(db);
    } finally { db.close(); }
  }
  function readIndex() {
    try {
      const rows = withDb(false, db => {
        const columns = new Set(db.prepare('PRAGMA table_info(threads)').all().map(x => x.name));
        if (!['id', 'archived', 'cwd'].every(k => columns.has(k))) throw new Error('不兼容的 Codex 会话表');
        const fields = ['name', 'title', 'preview'].filter(k => columns.has(k)).map(k => "NULLIF(" + k + ",'')");
        const title = fields.length ? "COALESCE(" + fields.join(',') + ",'新对话')" : "'新对话'";
        const optional = ['updated_at', 'created_at', 'archived_at', 'model', 'reasoning_effort']
          .map(k => columns.has(k) ? k : 'NULL AS ' + k);
        const where = columns.has('thread_source') ? " WHERE thread_source IS NULL OR thread_source != 'guardian_review'" : '';
        return db.prepare('SELECT id, substr(' + title + ',1,180) AS title, cwd, archived, ' + optional.join(',') +
          ' FROM threads' + where + ' ORDER BY updated_at DESC, id').all();
      });
      const map = Object.create(null), archived = [], active = [];
      for (const row of rows) {
        const item = {
          id: row.id, title: row.title || '新对话', cwd: cleanThreadCwd(row.cwd),
          updatedAt: row.updated_at || 0, createdAt: row.created_at || 0,
          archived: !!row.archived, archivedAt: row.archived_at || 0,
          model: row.model || null, effort: row.reasoning_effort || null,
        };
        map[item.id] = item;
        (item.archived ? archived : active).push(item);
      }
      archived.sort((a, b) => (b.archivedAt || b.updatedAt) - (a.archivedAt || a.updatedAt));
      lastError = '';
      return (lastIndex = { map, active, archived, available: true });
    } catch (err) {
      if (lastError !== err.message) log('thread index unavailable', err.message);
      lastError = err.message;
      return { ...(lastIndex || { map: Object.create(null), active: [], archived: [] }), available: false };
    }
  }
  function update(sql, ...params) {
    try { return withDb(true, db => db.prepare(sql).run(...params).changes === 1); }
    catch (err) { log('thread update failed', err.message); return false; }
  }
  function setArchived(id, archived) {
    return archived
      ? update('UPDATE threads SET archived=1, archived_at=CASE WHEN archived=1 THEN COALESCE(archived_at,?) ELSE ? END WHERE id=?',
          Math.floor(Date.now() / 1000), Math.floor(Date.now() / 1000), id)
      : update('UPDATE threads SET archived=0, archived_at=NULL WHERE id=?', id);
  }
  function writePrefs(id, { effort, model }) {
    const sets = [], values = [];
    if (effort) { sets.push('reasoning_effort=?'); values.push(effort); }
    if (model) { sets.push('model=?'); values.push(model); }
    return !!sets.length && update('UPDATE threads SET ' + sets.join(', ') + ' WHERE id=? AND archived=0', ...values, id);
  }
  return { readIndex, writePrefs, setArchived };
}

module.exports = { createThreadStore, cleanThreadCwd };
