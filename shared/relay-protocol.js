'use strict';
// Protocol shared by the optional VPS service and the outbound Windows client.
// One WebSocket per HTTP exchange keeps slow file downloads independent of SSE.
const { createHmac, timingSafeEqual } = require('node:crypto');
const { once } = require('node:events');
const LIMIT = 16000000, FRAME = 65536, MAX_STREAMS = 16;
// Public transport constants only. The relay never needs a device key or an inner HTTP parser for v1.
const E2E = Object.freeze({ version:1, magic:'CRE1', route:'/relay/e2e/v1', host:'/relay/host/e2e/v1',
  type:'application/octet-stream', ready:'ready:e2e:1', minWire:110, maxWire:LIMIT+32768 });
const phoneGate = secret => createHmac('sha256', secret).update('codex-remote/relay/mobile/v1').digest('hex');
function matches(a,b) {
  return typeof a === 'string' && typeof b === 'string' && /^[a-f0-9]{64}$/.test(a) && /^[a-f0-9]{64}$/.test(b) && timingSafeEqual(Buffer.from(a),Buffer.from(b));
}
function allowed({ method, path, proof, length }) {
  if (typeof path !== 'string' || path.length > 8192 || !/^\/api\/[a-zA-Z0-9_/-]+(?:\?[^\s#\\]*)?$/.test(path)) return false;
  const u = new URL(path, 'http://localhost');
  if (u.searchParams.has('t') || !Number.isInteger(length) || length < 0 || length > LIMIT) return false;
  if ((method === 'GET' && u.pathname === '/api/approvals' && length === 0) ||
      (method === 'POST' && u.pathname === '/api/approval' && length > 0 && length <= 4096)) {
    return typeof proof === 'string' && new RegExp('^[a-f0-9]{16}[.][0-9]{13}[.][a-f0-9]{32}[.][a-f0-9]{64}[.][a-f0-9]{64}$').test(proof);
  }
  if (method === 'GET' && length === 0) {
    if (u.pathname === '/api/connect/probe') return true;
    if (!/^\/api\/(?:connection|state|threads|events|library(?:\/file)?|preview|media|download|tasks\/[a-zA-Z0-9_-]{16,96}\/(?:status|events))$/.test(u.pathname)) return false;
  } else if (method === 'POST') {
    if (u.pathname === '/api/connect/claim') return length > 0 && length <= 4096;
    if (!/^\/api\/(?:connect\/(?:offer|answer)|archive|send|stop|new|switch|rename|upload|settings)$/.test(u.pathname)) return false;
  } else return false;
  return typeof proof === 'string' && /^[a-f0-9]{16}\.\d{13}\.[a-f0-9]{32}\.[a-f0-9]{64}\.[a-f0-9]{64}$/.test(proof);
}
function send(ws, data) {
  return new Promise((resolve,reject) => ws.send(data, {binary:Buffer.isBuffer(data),compress:false}, err => err ? reject(err) : resolve()));
}
async function move(source, ws, expected = -1) {
  let total = 0;
  for await (const bytes of source) {
    total += bytes.length;
    if (expected >= 0 && total > expected) throw new Error('Unexpected body length');
    for (let pos=0; pos<bytes.length; pos+=FRAME) await send(ws, bytes.subarray(pos,pos+FRAME));
  }
  if (expected >= 0 && total !== expected) throw new Error('Incomplete body');
  await send(ws, 'end');
}
function writeTo(sink, ws, bytes) {
  if (!sink.write(bytes)) {
    ws.pause();
    once(sink,'drain').then(()=>{ if (ws.readyState===1) ws.resume(); },()=>ws.terminate());
  }
}
module.exports = { E2E, LIMIT, FRAME, MAX_STREAMS, phoneGate, matches, allowed, send, move, writeTo };
