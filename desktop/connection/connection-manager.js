'use strict';
// Owns the local pairing lifecycle and direct peers. No tunnel is started by this module.
const path = require('node:path');
const { PairTickets, Devices, encode, decode, fail } = require('./pairing-code');
const { E2E } = require('../../shared/relay-protocol');
const { RelayClient } = require('./relay-client');
const { HostPeer } = require('./webrtc-transport');
class ConnectionManager {
  constructor({ dataDir, endpoint, interfaces, stun, onRevoke, testOrigin }) {
    this.endpoint = endpoint; this.interfaces = interfaces; this.onRevoke = onRevoke;
    this.devices = new Devices(path.join(dataDir, 'paired-devices.json'));
    this.tickets = new PairTickets(this.devices); this.peers = new Set();
    this.relay = new RelayClient({ dataDir, endpoint, testOrigin, devices:this.devices, tickets:this.tickets });
    const configured=(process.env.CODEX_MOBILE_STUN||'').trim();
    this.stun = stun ?? (!configured || configured==='off' ? [] : configured.split(',').map(x=>x.trim()));
    if(this.stun.length>3 || this.stun.some(s=>!/^stun:[A-Za-z0-9.-]{1,253}:\d{1,5}$/.test(s) || +s.split(':').pop()<1 || +s.split(':').pop()>65535))
      fail('请检查手动配置的 STUN 地址与端口');
    this.timer = setInterval(() => this.tickets.sweep(), 15000).unref();
  }
  async create(body, key = '') {
    const ips = this.interfaces();
    const info = body.ip ? ips.find(x => x.address === body.ip) : ips[0];
    if (!info && body.ip) fail('网卡已变化，请刷新后再试');
    const lan = info ? { ip: info.address, port: this.endpoint().port, subnet: info.subnet || '' } : null;
    const relay = body.relay === true ? this.relay.address() : '';
    if (body.relay && !relay) fail('尚未配置可信 HTTPS 中继');
    const p2p = body.p2p === true;
    if (!lan && !relay && !p2p) fail('未检测到局域网网卡');
    if (key && !this.devices.keyHash(key)) fail('需要新版配对', 401);
    if (key && !p2p) fail('只允许重新协商直连');
    if (p2p && this.peers.size >= 10) fail('直连会话繁忙，稍后重试', 429);
    const ticket = this.tickets.create({ lan, relay, stun: p2p && body.stun !== false ? this.stun : [], device: key, ttl: key ? 60000 : 600000 });
    const offer = ticket.offer;
    if (relay && this.relay.address() === relay) {
      // Older phones ignore origin/gate, so they cannot accidentally send plaintext to an E2E relay.
      offer.relay=this.relay.legacy ? {enabled:false,url:relay,access:this.relay.gate(),legacy:true} :
        {enabled:false,origin:relay,gate:this.relay.gate(),e2e:E2E.version};
    }
    try {
      if (p2p) {
        const peer = new HostPeer(ticket, this.tickets, this.endpoint, peer => {
          this.peers.delete(peer);
          if (this.tickets.pending.get(offer.sessionId)?.peer === peer) this.tickets.pending.delete(offer.sessionId);
        });
        ticket.peer = peer; this.peers.add(peer);
        offer.webrtc = { offer: await peer.create() };
      }
      return { ok: true, code: encode(offer), sessionId: offer.sessionId, expiresAt: offer.expiresAt };
    } catch (e) { this.tickets.cancel(offer.sessionId); if (e.status) throw e; fail('无法准备直连，请检查网卡和 WebRTC 组件', 503); }
  }
  answer(code, key = '', expected = '') {
    const answer = decode(code), ticket = this.tickets.verify(answer, 'answer');
    if (!ticket.peer || (expected && answer.sessionId !== expected) || ticket.device !== key) fail('该直连请求已经失效', 409);
    try { ticket.peer.apply(answer.answer); ticket.answer = { nonce: answer.nonce }; }
    catch { this.tickets.cancel(answer.sessionId); fail('无法应用手机回传码，请重新配对'); }
    return { ok: true };
  }
  revoke(id) {
    this.devices.revoke(id);
    this.relay.revoke(id);
    for (const p of this.peers) if (p.pipe && p.pipe.hash.slice(0,16) === id) p.close();
    this.onRevoke(id);
    return { ok: true };
  }
  async management(route, body) {
    switch (route) {
      case '/connect/relay/start': return this.relay.start(body.config,body.remember===true,false,body.legacy===true);
      case '/connect/relay/stop': return this.relay.stop();
      case '/connect/create': return this.create(body);
      case '/connect/answer': return this.answer(body.code, '', body.sessionId);
      case '/connect/cancel': this.tickets.cancel(body.sessionId); return { ok: true };
      case '/connect/revoke': return this.revoke(body.id);
      default: fail('未找到配对操作', 404);
    }
  }
  close() { this.relay.stop(false); clearInterval(this.timer); this.tickets.close(); for (const p of this.peers) p.close(); }
}
module.exports = { ConnectionManager };
