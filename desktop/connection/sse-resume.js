'use strict';
// A bounded, process-local SSE journal. An old epoch or a gap requires a fresh snapshot.
const crypto = require('node:crypto');
const fs = require('node:fs');
const { writeAtomic } = require('../../lib/config');
const requestKey = /^[a-zA-Z0-9_-]{16,96}$/;
class EventJournal {
  constructor({ entries = 1024, bytes = 2 * 1024 * 1024 } = {}) {
    this.epoch = crypto.randomBytes(9).toString('hex');
    this.seq = 0; this.buffer = []; this.bytes = 0;
    this.entryLimit = entries; this.byteLimit = bytes;
  }
  get cursor() { return this.epoch + '.' + this.seq; }
  frame(type, data) { return 'event: ' + type + '\ndata: ' + JSON.stringify(data) + '\nid: ' + this.cursor + '\n\n'; }
  append(type, data) {
    ++this.seq;
    const frame = this.frame(type, data), size = Buffer.byteLength(frame);
    this.buffer.push({ seq: this.seq, frame, size, threadId: data.threadId || '', turnId: data.turnId || '' });
    this.bytes += size;
    while (this.bytes > this.byteLimit || this.buffer.length > this.entryLimit) this.bytes -= this.buffer.shift().size;
    return frame;
  }
  after(cursor) {
    if (!cursor || !/^([0-9a-f]{18})\.(0|[1-9]\d{0,14})$/.test(cursor)) return null;
    const [epoch, seq] = cursor.split('.');
    if (epoch !== this.epoch || Number(seq) > this.seq || Number(seq) < this.seq - this.buffer.length) return null;
    return this.buffer.slice(this.buffer.length - (this.seq - Number(seq)));
  }
}

// Only metadata goes to disk. No messages, attachments or generated text are stored here.
class TaskIndex {
  constructor(file, capacity = 512) {
    this.file = file; this.capacity = capacity; this.tasks = new Map(); this.active = new Map();
    if (file && fs.existsSync(file)) {
      for (const task of JSON.parse(fs.readFileSync(file, 'utf8')).slice(-capacity)) {
        if (!requestKey.test(task.requestId)) continue;
        if (['running', 'submitting'].includes(task.status)) task.status = 'unknown';
        this.tasks.set(task.requestId, task);
      }
    }
  }
  save() { if (this.file) writeAtomic(this.file, JSON.stringify([...this.tasks.values()])); }
  get(id) { return this.tasks.get(id); }
  begin(requestId, threadId, cursor) {
    if (!requestKey.test(requestId)) throw Object.assign(new Error('请求编号无效'), { status: 400 });
    if (this.tasks.has(requestId)) return false;
    while (this.tasks.size >= this.capacity) {
      const expired = [...this.tasks.values()].find(x => !['submitting', 'running'].includes(x.status));
      if (!expired) throw Object.assign(new Error('请等待现有任务完成'), { status: 429 });
      this.tasks.delete(expired.requestId);
    }
    const task = { requestId, threadId, status: 'submitting', turnId: '', createdAt: Date.now(), startEventId: cursor, lastEventId: cursor };
    this.tasks.set(requestId, task);
    try { this.save(); } catch (e) { this.tasks.delete(requestId); throw e; }
    return true;
  }
  attach(id, threadId) {
    const task = this.get(id);
    if (!task || task.status !== 'submitting') return;
    task.threadId = threadId; task.status = 'running'; this.active.set(threadId, task); this.save();
  }
  finish(id, status) {
    const task = this.get(id);
    if (!task || !['running', 'submitting'].includes(task.status)) return;
    task.status = status;
    if (this.active.get(task.threadId) === task) this.active.delete(task.threadId);
    this.save();
  }
  event(type, data, cursor) {
    const task = this.active.get(data.threadId);
    if (!task || (data.turnId && task.turnId && data.turnId !== task.turnId)) return;
    task.lastEventId = cursor;
    if (type !== 'turn') return;
    if (data.turnId) task.turnId = data.turnId;
    if (data.busy === false) this.finish(task.requestId, data.error || data.status === 'failed' ? 'failed' : data.status === 'interrupted' ? 'interrupted' : 'completed');
    else this.save();
  }
  events(task, journal, after) {
    const since = after || task.startEventId;
    const records = journal.after(since);
    if (!records || task.startEventId.split('.')[0] !== journal.epoch) return { reset: true, events: [] };
    const start = Number(task.startEventId.split('.')[1]), end = Number(task.lastEventId.split('.')[1]);
    return { reset: false, events: records.filter(r => r.seq > start && r.seq <= end && r.threadId === task.threadId && (!task.turnId || !r.turnId || r.turnId === task.turnId)).map(r => r.frame) };
  }
}
module.exports = { EventJournal, TaskIndex };
