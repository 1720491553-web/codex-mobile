'use strict';
// Short-lived, one-use equipment pairing. Nothing in the offer is a long-lived API bearer.
const crypto = require('node:crypto');
const fs = require('node:fs');
const zlib = require('node:zlib');
const { writeAtomic } = require('../../lib/config');
const hex = bytes => crypto.randomBytes(bytes).toString('hex');
const digest = value => crypto.createHash('sha256').update(value).digest('hex');
const mac = (key, value) => crypto.createHmac('sha256', key).update(value).digest('hex');
function same(a, b) {
  return typeof a === 'string' && typeof b === 'string' && /^[a-f0-9]{64}$/.test(a) && /^[a-f0-9]{64}$/.test(b) && crypto.timingSafeEqual(Buffer.from(a), Buffer.from(b));
}
function fail(message, status = 400) { throw Object.assign(new Error(message), { status }); }
function encode(obj) {
  const text = 'CR2.' + zlib.deflateRawSync(Buffer.from(JSON.stringify(obj)), { level: 9 }).toString('base64url');
  if (text.length > 2200) fail('连接码过长，请减少虚拟网卡后重试');
  return text;
}
function decode(raw) {
  try {
    if (typeof raw === 'string' && /^CR2\.[A-Za-z0-9_-]{8,4096}$/.test(raw)) {
      const v = JSON.parse(zlib.inflateRawSync(Buffer.from(raw.slice(4), 'base64url'), { maxOutputLength: 16384 }).toString());
      if (v?.version === 2 && /^[a-f0-9]{32}$/.test(v.sessionId)) return v;
    }
  } catch {}
  fail('连接码损坏或版本不匹配');
}
class Devices {
  constructor(file) {
    this.file = file;
    this.items = file && fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8')) : [];
    if (!Array.isArray(this.items) || this.items.some(x => !/^[a-f0-9]{64}$/.test(x.hash))) fail('配对记录无效，已停止读取');
  }
  add(key) {
    const hash = digest(key);
    if (this.items.some(x => x.hash === hash)) return;
    if (this.items.length >= 32) fail('已达到 32 台设备的上限，请先在电脑撤销旧设备', 409);
    const next = [...this.items, { hash, createdAt: Date.now() }];
    if (this.file) writeAtomic(this.file, JSON.stringify(next));
    this.items = next;
  }
  valid(key) { return !!key && typeof key === 'string' && key.length === 64 && this.items.some(d => same(d.hash, digest(key))); }
  keyHash(id) { return this.items.find(item => item.hash.slice(0,16) === id)?.hash || ''; }
  publicList() { return this.items.map(x => ({ id: x.hash.slice(0, 16), createdAt: x.createdAt })); }
  revoke(id) {
    if (!/^[a-f0-9]{16}$/.test(id)) fail('设备编号无效');
    const next = this.items.filter(x => x.hash.slice(0, 16) !== id);
    if (this.file) writeAtomic(this.file, JSON.stringify(next));
    this.items = next;
  }
  probe(id, challenge) {
    if (!/^[a-f0-9]{32}$/.test(challenge)) fail('无效的验证请求');
    const entry = this.items.find(item => item.hash.slice(0, 16) === id);
    if (!entry) fail('请重新配对', 401);
    return mac(entry.hash, 'probe:' + challenge);
  }
}
class PairTickets {
  constructor(devices, now = () => Date.now()) {
    this.devices = devices; this.now = now; this.pending = new Map(); this.accepted = new Map();
  }
  create({ lan, stun = [], relay = '', device = '', ttl = 600000 }) {
    this.sweep();
    if (this.pending.size >= 10) fail('配对请求较多，稍后重试', 429);
    const sessionId = hex(16), pairToken = hex(32), createdAt = this.now();
    const offer = { version: 2, role: 'host', sessionId, pairToken, lan, stun, relay: { url: relay, enabled: false }, createdAt, expiresAt: createdAt + ttl };
    const ticket = { offer, device, peer: null, answer: null };
    this.pending.set(sessionId, ticket);
    return ticket;
  }
  get(id) {
    const ticket = this.pending.get(id);
    if (!ticket || ticket.offer.expiresAt <= this.now()) { this.cancel(id); fail('连接码已使用或过期，请在电脑重新生成', 410); }
    return ticket;
  }
  sweep() { for (const [id, until] of this.accepted) if (until <= this.now()) this.accepted.delete(id);
    for (const [id, t] of this.pending) if (t.offer.expiresAt <= this.now()) this.cancel(id); }
  cancel(id) { const t = this.pending.get(id); this.pending.delete(id); t?.peer?.close(); }
  close() { for (const id of this.pending.keys()) this.cancel(id); }
  verify(payload, kind) {
    const { sessionId, nonce, proof, answer = '' } = payload;
    const t = this.get(sessionId);
    if (payload.role !== 'phone' || payload.version !== 2 || !/^[0-9a-f]{32}$/.test(nonce) || typeof answer !== 'string' || answer.length > 12000) fail('手机回传码无效');
    if (t.answer || (kind === 'answer') !== !!answer) fail('请重新生成配对码', 409);
    if (!same(proof, mac(t.offer.pairToken, [kind, sessionId, nonce, answer].join(':')))) fail('手机回传验证失败', 401);
    return t;
  }
  accept(t, nonce) {
    const { sessionId, pairToken } = t.offer;
    if (this.get(sessionId) !== t) fail('已过期', 410);
    const key = t.device ? '' : mac(pairToken, 'device:' + sessionId + ':' + nonce);
    if (t.device && !this.devices.keyHash(t.device)) fail('配对已撤销', 401);
    if (!t.device) this.devices.add(key);
    this.pending.delete(sessionId);
    if (!t.device) this.accepted.set(sessionId, this.now() + 60000);
    return { key, hash: t.device ? this.devices.keyHash(t.device) : digest(key), receipt: mac(pairToken, 'accepted:' + sessionId + ':' + nonce) };
  }
  claim(payload) {
    const t = this.verify(payload, 'claim');
    if (t.device || t.offer.webrtc) fail('请选择双向配对或重新生成局域网码', 409);
    return { ok: true, receipt: this.accept(t, payload.nonce).receipt };
  }
}
module.exports = { PairTickets, Devices, digest, mac, same, encode, decode, fail };
