'use strict';
// Single-PC optional HTTPS relay. Caddy terminates TLS. Never log URLs, headers or request bodies.
const http = require('node:http');
const crypto = require('node:crypto');
const fs = require('node:fs');
const { WebSocketServer } = require('ws');
const { E2E, FRAME, MAX_STREAMS, phoneGate, matches, allowed, send, move, writeTo } = require('../shared/relay-protocol');
function createRelay(secret) {
  if (!/^[a-f0-9]{64}$/.test(secret)) throw new Error('Missing local relay configuration');
  const gate = phoneGate(secret), streams = new Map();
  const wss = new WebSocketServer({ noServer:true, perMessageDeflate:false, maxPayload:FRAME });
  let control;
  function reply(res,status,body={ok:false,error:'中继不可用，请检查电脑端和配对设置'}) {
    if (res.destroyed || res.writableEnded) return;
    if (res.headersSent) return res.destroy();
    res.writeHead(status,{'content-type':'application/json; charset=utf-8','cache-control':'no-store','x-content-type-options':'nosniff'}); res.end(JSON.stringify(body));
  }
  function stop(x, status=502) {
    if (!streams.delete(x.id)) return;
    clearTimeout(x.timer);
    if (status) reply(x.res, status);
    if (x.ws) { if(status) x.ws.terminate(); else x.ws.close(); }
  }
  const server = http.createServer({ maxHeaderSize:16384,requestTimeout:90000,headersTimeout:10000 }, (req,res) => {
    if (req.method==='GET' && req.url==='/healthz') return reply(res,200,{ok:true,service:'codex-remote-relay',version:1,e2e:[E2E.version]});
    if (!matches(req.headers['x-codex-relay'],gate)) return reply(res,403);
    if (req.headers['transfer-encoding']) return reply(res,400);
    const length=Number(req.headers['content-length'] || 0);
    const session=req.url===E2E.route+'/session', sealed=session || req.url===E2E.route;
    let start;
    if (sealed) {
      if (req.headers['x-codex-device'] || req.headers['x-token'] || req.headers.authorization || req.headers.cookie) return reply(res,400);
      if (session ? (req.method!=='GET' || length!==0) : (req.method!=='POST' || req.headers['content-type']!==E2E.type ||
          !Number.isSafeInteger(length) || length<E2E.minWire || length>E2E.maxWire)) return reply(res,400);
      start={e2e:E2E.version,length};
    } else {
      start={method:req.method,path:req.url,proof:req.headers['x-codex-device']||'',length};
      if (!allowed(start)) return reply(res,400);
    }
    if (!control || control.readyState !== 1) return reply(res,503);
    if (sealed!==!!control.epoch) return reply(res,426);
    if (session) {
      res.writeHead(200,{'content-type':E2E.type,'cache-control':'no-store, no-transform','content-length':36});
      return res.end(Buffer.concat([Buffer.from(E2E.magic),control.epoch]));
    }
    if (streams.size>=MAX_STREAMS) return reply(res,429);
    const id=crypto.randomBytes(16).toString('hex');
    const x={id,start,req,res,sealed,timer:setTimeout(()=>stop(x,504),12000).unref()}; streams.set(id,x);
    res.on('close',()=>stop(x,502)); req.on('error',()=>stop(x,502));res.on('error',()=>stop(x,502));
    send(control,id).catch(()=>stop(x));
  });
  function open(ws,x) {
    x.ws=ws; clearTimeout(x.timer); x.timer=setTimeout(()=>stop(x,504),100000).unref();
    const {res}=x; let remaining=-1;
    ws.on('error',()=>stop(x)); ws.on('close',()=>stop(x));
    ws.on('message',(data,binary)=>{
      try {
        if (!streams.has(x.id)) return;
        if (x.sealed) {
          if (!binary) {
            if (!res.headersSent || data.toString()!=='end') return stop(x);
            res.end(); return stop(x,0);
          }
          if (!res.headersSent) {
            clearTimeout(x.timer);
            res.writeHead(200,{'content-type':E2E.type,'cache-control':'no-store, no-transform',
              'x-content-type-options':'nosniff','x-accel-buffering':'no'});
            res.flushHeaders();
          }
          return writeTo(res,ws,data);
        }
        if (!res.headersSent) {
          if (binary || data.length>1024) return stop(x);
          const {status,type,length}=JSON.parse(data.toString());
          if (!Number.isInteger(status)||status<200||status>599||!Number.isSafeInteger(length)||length< -1||typeof type!=='string') return stop(x);
          remaining=length; clearTimeout(x.timer);
          const headers={'content-type':type,'cache-control':'no-store, no-transform','x-content-type-options':'nosniff','content-security-policy':"default-src 'none'; frame-ancestors 'none'",'x-accel-buffering':'no'};
          if (length>=0) headers['content-length']=String(length);
          res.writeHead(status,headers); res.flushHeaders(); return;
        }
        if (binary) {
          if(remaining>=0 && (remaining-=data.length)<0) return stop(x);
          writeTo(res,ws,data); return;
        }
        if (data.toString()!=='end' || remaining>0) return stop(x);
        res.end(); stop(x,0);
      } catch { stop(x); }
    });
    send(ws,JSON.stringify(x.start)).then(()=>move(x.req,ws,x.start.length)).catch(()=>stop(x));
  }
  function attach(ws) {
    control=ws; let alive=true;
    const ping=setInterval(()=>{ if(!alive) return ws.terminate(); alive=false;ws.ping(); },20000).unref();
    ws.on('pong',()=>{alive=true;}); ws.on('error',()=>ws.terminate());
    ws.on('message',()=>ws.terminate());
    ws.on('close',()=>{ clearInterval(ping); if(control===ws){control=null;for(const x of streams.values())stop(x);} });
    send(ws,ws.epoch ? E2E.ready : 'ready').catch(()=>ws.terminate());
  }
  server.on('upgrade',(req,socket,head)=>{
    socket.on('error',()=>socket.destroy());
    const deny=()=>socket.end('HTTP/1.1 403 Forbidden\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
    if (!matches(req.headers['x-codex-host'],secret) || req.headers.origin) return deny();
    if (req.url===E2E.host && !control) {
      const epoch=req.headers['x-codex-epoch'];
      if (typeof epoch!=='string' || !/^[0-9a-f]{64}$/.test(epoch)) return deny();
      return wss.handleUpgrade(req,socket,head,ws=>{ws.epoch=Buffer.from(epoch,'hex');attach(ws);});
    }
    // Only a deliberate, session-local opt-in on the PC enables the old plaintext API.
    if (req.url==='/relay/host' && !control && req.headers['x-codex-mode']==='legacy') return wss.handleUpgrade(req,socket,head,attach);
    const id=/^\/relay\/stream\/([a-f0-9]{32})$/.exec(req.url)?.[1]; const x=streams.get(id);
    if (!x || x.ws || !control) return deny();
    wss.handleUpgrade(req,socket,head,ws=>open(ws,x));
  });
  async function close(){
    for(const x of streams.values())stop(x);for(const ws of wss.clients)ws.terminate();wss.close();
    await new Promise(resolve=>{server.close(resolve);server.closeAllConnections();});
  }
  return {server,close,connected:()=>control?.readyState===1};
}
if(require.main===module){
  const settings=JSON.parse(fs.readFileSync('/run/secrets/relay-config.json','utf8'));
  const service=createRelay(settings.secret);
  service.server.listen(8080,'0.0.0.0');
  process.once('SIGTERM',()=>service.close());
}
module.exports={createRelay};
