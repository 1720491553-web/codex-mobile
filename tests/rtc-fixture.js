'use strict';
// In-process peer and a temporary bridge only. Never use a configured desktop or public STUN.
const assert=require('node:assert/strict');
const rtc=require('node-datachannel');
const { once, EventEmitter }=require('node:events');
const { setTimeout: wait }=require('node:timers/promises');
const { decode, encode, mac }=require('../desktop/connection/pairing-code');
const net=[{ name:'Demo',address:'127.0.0.1',subnet:'127.0.0.0/8' }];
async function management(f, action, body) {
  const res=await fetch(f.pair+'/connect/'+action,{method:'POST',headers:{'x-codex-pair':'2'},body:JSON.stringify(body)});
  const data=await res.json(); if (!res.ok) throw new Error(data.error || 'No answer'); return data;
}
function makeQR(text,qr) { const q=qr(0,'M');q.addData(text);q.make();assert.ok(q.getModuleCount()<=177); }
async function connect(f,t,qr) {
  const result=await management(f,'create',{p2p:true,stun:false});const offer=decode(result.code);makeQR(result.code,qr);
  assert.deepEqual(offer.stun,[]);assert.ok(!offer.webrtc.offer.includes('typ relay'));
  const id=offer.sessionId,nonce='ae'.repeat(16);
  const pc=new rtc.PeerConnection('fixture-phone',{iceServers:[]});
  let dc, serial=0, channelError;const events=new EventEmitter(),streams=new Map();
  t.after(async()=>{try { dc?.close(); pc.close(); } finally { await wait(40);rtc.cleanup(); } });
  const send=value=>dc.sendMessage(JSON.stringify(value));
  pc.onGatheringStateChange(x=>{if(x==='complete')events.emit('gathered');});
  pc.onDataChannel(ch=>{
    dc=ch;
    ch.onError(()=>{channelError=true;});
    ch.onMessage(data=>{
      if(Buffer.isBuffer(data)){
        const id=data.readUInt32BE(), s=streams.get(id);if(!s)return;
        s.parts.push(data.subarray(4));send({id,type:'credit',bytes:data.length-4});
        if(s.stream && Buffer.concat(s.parts).toString().includes('event: init')){send({id,type:'cancel'});s.done();}
        return;
      }
      const msg=JSON.parse(data);if(msg.type==='paired')return events.emit('paired',msg.receipt);
      const x=streams.get(msg.id);if(!x)return;
      if(msg.type==='headers')x.status=msg.status;
      if(msg.type==='end')x.done();if(msg.type==='error')x.reject(new Error('Stream failed'));
    });
    let sent=false;const hello=()=>{if(!sent){sent=true;send({type:'hello',proof:mac(offer.pairToken,'hello:'+id+':'+nonce)});}};
    ch.onOpen(hello);if(ch.isOpen())hello();
  });
  const gathered=once(events,'gathered',{signal:AbortSignal.timeout(5500)});
  pc.setRemoteDescription(offer.webrtc.offer,'offer');await gathered;
  const answer=pc.localDescription().sdp;
  const payload={version:2,role:'phone',sessionId:id,nonce,answer,proof:mac(offer.pairToken,'answer:'+id+':'+nonce+':'+answer)};
  const code=encode(payload);makeQR(code,qr);
  const accepted=once(events,'paired',{signal:AbortSignal.timeout(9000)});
  await management(f,'answer',{code});
  const [receipt]=await accepted;assert.equal(receipt,mac(offer.pairToken,'accepted:'+id+':'+nonce));
  assert.equal(channelError,undefined);
  async function request(path,body,stream=false) {
    assert.match(path,/^\/api\/(state|connection|threads|events|archive|library|upload|settings|download|preview)\b/);
    const id=++serial, b=body?Buffer.from(JSON.stringify(body)):Buffer.alloc(0);
    const result=new Promise((resolve,reject)=>{
      const s={parts:[],reject,stream,done(){streams.delete(id); const bytes=Buffer.concat(s.parts);resolve({bytes,status:s.status,text:()=>bytes.toString(),json:()=>JSON.parse(bytes.toString())});}};streams.set(id,s);
    });
    send({type:'request',id,method:body?'POST':'GET',path,length:b.length});
    for(let pos=0;pos<b.length;pos+=16384){const chunk=b.subarray(pos,pos+16384);const frame=Buffer.alloc(chunk.length+4);frame.writeUInt32BE(id);chunk.copy(frame,4);dc.sendMessageBinary(frame);if(dc.bufferedAmount()>300000) await wait(10);}
    send({type:'end',id});return result;
  }
  return {request};
}
module.exports={management, net,connect};
