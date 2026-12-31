'use strict';
// Endpoint only. No device records, tickets or decryption code go into the relay image.
const { createHmac, timingSafeEqual, hkdfSync, createCipheriv, createDecipheriv } = require('node:crypto');
const { E2E, FRAME, allowed, send } = require('../../shared/relay-protocol');
const MAGIC = Buffer.from(E2E.magic), PREFIX = 36, TAG = 16, WINDOW = 180000;
const MAX_DATA = FRAME - 4 - 1 - TAG;
function check(ok) { if (!ok) throw new Error('Invalid encrypted exchange'); }
function word(n) { const b=Buffer.alloc(4); b.writeUInt32BE(n); return b; }
function key(material, epoch, prefix, direction) {
  const info=Buffer.concat([Buffer.from('codex-remote/e2e/v1/'+direction),prefix]);
  return hkdfSync('sha256',material,epoch,info,32);
}
// A per-request selector hides both the device ID and the ticket ID from the relay.
function identify(prefix, epoch, devices, tickets) {
  check(prefix.length===PREFIX && prefix.subarray(0,4).equals(MAGIC));
  const random=prefix.subarray(4,20), tag=prefix.subarray(20);
  const matches=material=>timingSafeEqual(createHmac('sha256',material).update('codex-remote/e2e/v1/select')
    .update(epoch).update(random).digest().subarray(0,16),tag);
  for (const entry of devices.items) {
    const material=Buffer.from(entry.hash,'hex');
    if (matches(material)) return {material,device:entry.hash.slice(0,16)};
  }
  for (const {offer,device} of tickets.pending.values()) {
    if (device || offer.webrtc || offer.relay.e2e!==E2E.version) continue;
    const material=Buffer.from(offer.pairToken,'hex');
    if (matches(material)) return {material,ticket:offer.sessionId};
  }
  check(false);
}
class ReplayWindow {
  constructor() { this.seen=new Map(); this.high=0; }
  accept(prefix, stamp, now=Date.now()) {
    // A clock rollback must never make an already expired request valid again.
    this.high=Math.max(now,this.high);
    check(Number.isSafeInteger(stamp) && Math.abs(this.high-stamp)<=WINDOW);
    for(const [k,until] of this.seen) {
      if(until>=this.high) break;
      this.seen.delete(k);
    }
    const id=prefix.toString('hex');
    check(!this.seen.has(id) && this.seen.size<32000);
    this.seen.set(id,this.high+2*WINDOW);
  }
}
function request(wire, session) {
  check(wire.length>=E2E.minWire && wire.length<=E2E.maxWire);
  const prefix=Buffer.from(wire.subarray(0,PREFIX));
  const {epoch,devices,tickets,replay}=session;
  const {material,device,ticket}=identify(prefix,epoch,devices,tickets);
  const cipher=createDecipheriv('aes-256-gcm',key(material,epoch,prefix,'request'),Buffer.alloc(12),{authTagLength:TAG});
  cipher.setAAD(prefix); cipher.setAuthTag(wire.subarray(-TAG));
  const plain=cipher.update(wire.subarray(PREFIX,-TAG));
  cipher.final(); // Authenticate the entire bounded upload before any local side effect.
  const n=plain.readUInt32BE(); check(n>0 && n<=24576 && n<=plain.length-4);
  const {method,path,headers,length,time}=JSON.parse(plain.toString('utf8',4,n+4));
  const body=plain.subarray(n+4);
  const proof=headers?.['x-codex-device'] || '';
  check(length===body.length && allowed({method,path,proof,length}));
  // Never proxy arbitrary headers, credentials, hosts or hop-by-hop HTTP options.
  check(headers && Object.keys(headers).every(k=>['x-codex-device','content-type','accept'].includes(k)));
  check(!headers['content-type'] || headers['content-type']==='application/json; charset=utf-8');
  check(['*/*','text/event-stream'].includes(headers.accept));
  const url=new URL(path,'http://localhost');
  if (ticket) {
    check(url.pathname==='/api/connect/claim' && !proof && tickets.get(ticket).offer.sessionId===JSON.parse(body).sessionId);
  } else if (url.pathname==='/api/connect/probe') {
    check(!proof && url.searchParams.get('id')===device);
  } else {
    check(url.pathname!=='/api/connect/claim' && proof.startsWith(device+'.'));
  }
  replay.accept(prefix,time);
  return {method,path,headers,body,device,prefix,responseKey:key(material,epoch,prefix,'response')};
}
// Each record authenticates its size, exchange and implicit sequence. Kind 2 is mandatory.
async function respond(ws,res,exchange) {
  let seq=0;
  async function record(kind,data=Buffer.alloc(0)) {
    check(seq<0xffffffff && data.length<=MAX_DATA);
    const size=word(1+data.length+TAG), iv=Buffer.alloc(12);iv.writeUInt32BE(seq++,8);
    const cipher=createCipheriv('aes-256-gcm',exchange.responseKey,iv,{authTagLength:TAG});
    cipher.setAAD(Buffer.concat([exchange.prefix,size]));
    await send(ws,Buffer.concat([size,cipher.update(Buffer.from([kind])),cipher.update(data),cipher.final(),cipher.getAuthTag()]));
  }
  const length=Number(res.headers['content-length']??-1);
  const meta={status:res.statusCode,type:res.headers['content-type']||'application/octet-stream',length};
  await record(0,Buffer.from(JSON.stringify(meta)));
  let total=0;
  for await (const bytes of res) {
    total+=bytes.length; check(length<0 || total<=length);
    for(let p=0;p<bytes.length;p+=MAX_DATA) await record(1,bytes.subarray(p,p+MAX_DATA));
  }
  check(res.complete && (length<0 || total===length));
  await record(2); await send(ws,'end');
}
module.exports={ ReplayWindow, request, respond };
