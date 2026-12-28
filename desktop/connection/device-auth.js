'use strict';
// V2 device requests carry a short-lived, single-use proof. No reusable device token travels over HTTP.
const {randomBytes} = require('node:crypto');
const {digest,mac,same,fail} = require('./pairing-code');
const EMPTY = digest(''), TIMEOUT = 180000;
const header = 'x-codex-device';
function sign(hash, method, route, body, stamp=Date.now(), nonce=randomBytes(16).toString('hex')) {
  const bodyHash = body?.length ? digest(body) : EMPTY;
  const proof = mac(hash, ['request',method,route,stamp,nonce,bodyHash].join('\n'));
  return [hash.slice(0,16),stamp,nonce,bodyHash,proof].join('.');
}
class DeviceAuth {
  constructor(devices) { this.devices=devices; this.seen=new Map(); }
  check(req, now=Date.now()) {
    const value=req.headers[header];
    if (typeof value!=='string' || !/^[a-f0-9]{16}\.\d{13}\.[a-f0-9]{32}\.[a-f0-9]{64}\.[a-f0-9]{64}$/.test(value)) fail('设备验证失败',401);
    const [id,stamp,nonce,bodyHash,proof]=value.split('.');
    const hash=this.devices.keyHash(id);
    if (!hash) fail('配对已撤销，请重新配对',401);
    if (Math.abs(now-Number(stamp)) > TIMEOUT) fail('电脑和手机的时间相差过大，请自动校时',401);
    if (req.method==='GET' && bodyHash!==EMPTY) fail('无效的读取请求',400);
    if (!same(proof,mac(hash,['request',req.method,req.url,stamp,nonce,bodyHash].join('\n')))) fail('设备验证失败',401);
    const key=id+nonce;
    if (this.seen.has(key)) fail('请求已处理，请检查当前任务',409);
    for(const [k,until] of this.seen) { if(until>now)break;this.seen.delete(k); }
    if (this.seen.size>=32000) fail('请求过多，稍后重试',429);
    this.seen.set(key,now+TIMEOUT*2+1);
    req.deviceId=id; req.bodyDigest=bodyHash; req.deviceNonce=nonce;
  }
}
module.exports = { DeviceAuth, sign, header };
