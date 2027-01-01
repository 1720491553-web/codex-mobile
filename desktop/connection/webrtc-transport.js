'use strict';
// WebRTC terminates on this computer. Forward authenticated, bounded API calls only to this bridge.
const http = require('node:http');
const { setTimeout: delay } = require('node:timers/promises');
const { mac, same, fail } = require('./pairing-code');
const { sign, header } = require('./device-auth');
const CHUNK = 16384, WINDOW = 256 * 1024, UPLOAD_LIMIT = 16000000;
const label = 'codex-remote-control';
function validPath(path) {
  if (typeof path !== 'string' || path.length > 8192 || !/^\/api\/[a-zA-Z0-9_/-]+(?:\?[^\s#\\]*)?$/.test(path)) return false;
  const u = new URL(path, 'http://localhost');
  return !u.searchParams.has('t') && !u.pathname.startsWith('/api/connect/');
}
// One ordered DataChannel, independent streams. Reader credits prevent a stalled file from blocking SSE.
class Pipe {
  constructor(channel, hash, endpoint, onClose) {
    this.channel = channel; this.hash = hash; this.endpoint = endpoint; this.onClose = onClose;
    this.requests = new Map(); this.closed = false; this.reserved = 0;
  }
  send(value) { if (!this.closed) this.channel.sendMessage(JSON.stringify(value)); }
  abort(id) {
    const x = this.requests.get(id);
    if (!x) return;
    this.requests.delete(id); this.reserved -= x.reserved;
    clearTimeout(x.timer); x.cancelled = true; x.upstream?.destroy(); x.wake?.();
  }
  close() { this.closed = true; for (const id of this.requests.keys()) this.abort(id); }
  error(id) { this.abort(id); this.send({ type: 'error', id }); }
  receive(data) {
    if (this.closed) return;
    if (Buffer.isBuffer(data)) {
      if (data.length <= 4 || data.length > CHUNK + 4) return this.onClose();
      const id = data.readUInt32BE(0), x = this.requests.get(id);
      if (!x) return;
      if (x.started || x.used + data.length - 4 > x.length) return this.error(id);
      data.copy(x.body, x.used, 4); x.used += data.length - 4; return;
    }
    if (typeof data !== 'string' || data.length > 10000) return this.onClose();
    const msg = JSON.parse(data), { type, id } = msg;
    if (!Number.isInteger(id) || id <= 0 || id > 0x7fffffff) return this.onClose();
    const x = this.requests.get(id);
    if (type === 'request') {
      const { method, path, length } = msg;
      if (x || this.requests.size >= 16 || !['GET', 'POST'].includes(method) || !validPath(path) ||
        !Number.isInteger(length) || length < 0 || length > (method === 'GET' ? 0 : UPLOAD_LIMIT) || this.reserved + length > UPLOAD_LIMIT * 2) return this.error(id);
      const entry = { id, method, path, length, body: Buffer.alloc(length), used: 0, reserved: length, credit: WINDOW };
      entry.timer = setTimeout(() => this.error(id), 90000).unref();
      this.reserved += length; this.requests.set(id, entry); return;
    }
    if (!x) return;
    if (type === 'cancel') return this.abort(id);
    if (type === 'credit' && Number.isInteger(msg.bytes) && msg.bytes > 0 && x.credit + msg.bytes <= WINDOW) {
      x.credit += msg.bytes; x.wake?.(); return;
    }
    if (type === 'end' && !x.started && x.length === x.used) {
      x.started = true; clearTimeout(x.timer);
      this.forward(x).catch(() => { if (!x.cancelled) this.error(id); });
      return;
    }
    this.error(id);
  }
  async forward(x) {
    const headers = { [header]: sign(this.hash, x.method, x.path, x.body), 'content-type': 'application/json', 'accept-encoding': 'identity' };
    if (x.method === 'POST') headers['content-length'] = String(x.length);
    const response = await new Promise((resolve, reject) => {
      const req = http.request({ ...this.endpoint(), path: x.path, method: x.method, headers, agent: false }, resolve);
      x.upstream = req; req.on('error', reject); req.setTimeout(90000, () => req.destroy()); req.end(x.body);
      x.body = null;
    });
    if (x.cancelled) { response.destroy(); return; }
    this.send({ type: 'headers', id: x.id, status: response.statusCode, contentType: response.headers['content-type'] || '', length: Number(response.headers['content-length'] ?? -1) });
    for await (const part of response) {
      let offset = 0;
      while (!x.cancelled && offset < part.length) {
        if (x.credit === 0) {
          await new Promise(resolve => {
            const timer = setTimeout(() => { this.error(x.id); resolve(); }, 60000).unref();
            x.wake = () => { clearTimeout(timer); x.wake = null; resolve(); };
          });
          continue;
        }
        if (this.channel.bufferedAmount() > 524288) { await delay(8); continue; }
        const count = Math.min(CHUNK, part.length - offset, x.credit);
        const frame = Buffer.allocUnsafe(count + 4); frame.writeUInt32BE(x.id); part.copy(frame, 4, offset, offset + count);
        this.channel.sendMessageBinary(frame); offset += count; x.credit -= count;
      }
      if (x.cancelled) return;
    }
    if (!x.cancelled) { this.send({ type: 'end', id: x.id }); this.abort(x.id); }
  }
}
function validateDataSdp(sdp) {
  if (typeof sdp !== 'string' || sdp.length > 12000 || !/^v=0\r?\n/.test(sdp) || (sdp.match(/^m=/gm) || []).length !== 1 ||
    !/^m=application \d+ UDP\/DTLS\/SCTP webrtc-datachannel\s*$/mi.test(sdp) || !/^a=fingerprint:sha-256 [0-9a-f:]+\s*$/mi.test(sdp) ||
    !/^a=candidate:/mi.test(sdp) || /\btyp relay\b/i.test(sdp)) fail('仅支持直连的 WebRTC 数据通道');
}
class HostPeer {
  constructor(ticket, tickets, endpoint, ended) {
    this.ticket = ticket; this.tickets = tickets; this.endpoint = endpoint; this.ended = ended;
  }
  async create() {
    let rtc;
    try { rtc = require('node-datachannel'); } catch { fail('电脑缺少 WebRTC 组件，请重新安装 Codex 远程或 Codex 工作台', 503); }
    const cfg = { iceServers: this.ticket.offer.stun, enableIceTcp: false, maxMessageSize: 65536 };
    const pc = this.pc = new rtc.PeerConnection(label, cfg);
    const collected = new Promise(resolve => {
      const timer = setTimeout(resolve, 5000);
      pc.onGatheringStateChange(s => { if (s === 'complete') { clearTimeout(timer); resolve(); } });
    });
    pc.onStateChange(s => {
      if (s === 'failed' || s === 'closed') this.close();
      if (s === 'disconnected') {
        clearTimeout(this.grace);
        this.grace = setTimeout(() => { if (!this.closed && pc.state() !== 'connected') this.close(); }, 30000).unref();
      }
    });
    const dc = this.channel = pc.createDataChannel(label);
    dc.onClosed(() => this.close()); dc.onError(() => this.close());
    dc.onMessage(data => {
      if (this.closed) return;
      try {
        if (this.pipe) return this.pipe.receive(data);
        if (typeof data !== 'string' || data.length > 512) return this.close();
        const msg = JSON.parse(data), t = this.ticket, { sessionId, pairToken } = t.offer;
        if (!t.answer || msg.type !== 'hello') return this.close();
        const expected = t.device ? mac(this.tickets.devices.keyHash(t.device), 'resume:' + sessionId + ':' + t.answer.nonce + ':' + pairToken)
          : mac(pairToken, 'hello:' + sessionId + ':' + t.answer.nonce);
        if (!same(msg.proof, expected)) return this.close();
        const { hash, receipt } = this.tickets.accept(t, t.answer.nonce);
        this.pipe = new Pipe(dc, hash, this.endpoint, () => this.close());
        this.pipe.send({ type: 'paired', receipt }); this.ticket = null;
      } catch { this.close(); }
    });
    await collected;
    if (this.closed) fail('直连准备中断，请重试', 503);
    const sdp = pc.localDescription()?.sdp;
    validateDataSdp(sdp); return sdp;
  }
  apply(sdp) { validateDataSdp(sdp); this.pc.setRemoteDescription(sdp, 'answer'); }
  close() {
    if (this.closed) return;
    this.closed = true; clearTimeout(this.grace); this.pipe?.close();
    try { this.channel?.close(); } catch {}
    try { this.pc?.close(); } catch {}
    this.ended(this);
  }
}
module.exports = { HostPeer, Pipe, validateDataSdp, label, CHUNK, WINDOW };
