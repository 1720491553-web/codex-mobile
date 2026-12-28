'use strict';
// Outbound only. No connections are made until the owner imports a VPS configuration locally.
const http=require('node:http');
const fs=require('node:fs');
const path=require('node:path');
const { writeAtomic }=require('../../lib/config');
const { fail }=require('./pairing-code');
const { FRAME, MAX_STREAMS, allowed, phoneGate, send, move, writeTo }=require('../../shared/relay-protocol');
function parseConfig(raw, testOrigin) {
  try {
    const u=new URL(raw.url);
    if (u.protocol!=='https:' && !(testOrigin && u.origin===testOrigin && u.hostname==='127.0.0.1' && u.protocol==='http:')) throw new Error();
    if (u.username||u.password||u.search||u.hash||u.pathname!=='/'||raw.version!==1||typeof raw.secret!=='string'||!/^[a-f0-9]{64}$/.test(raw.secret)) throw new Error();
    return {url:u.origin,secret:raw.secret,version:1};
  } catch {fail('请选择服务器生成的 relay-config.json，并检查 HTTPS 地址');}
}
class RelayClient {
  constructor({dataDir,endpoint,testOrigin}) {
    this.file=path.join(dataDir,'relay-client.json');this.endpoint=endpoint;this.testOrigin=testOrigin;
    this.links=new Set();this.state='off';this.attempts=0;
  }
  restore() {
    if (!fs.existsSync(this.file)) return;
    try {this.start(JSON.parse(fs.readFileSync(this.file,'utf8')),true,true);}
    catch {this.state='invalid';}
  }
  start(raw,remember=false,restoring=false){
    const config=parseConfig(raw,this.testOrigin);
    let WebSocket;
    try { WebSocket=require('ws'); } catch {fail('电脑缺少中继组件，请完整解压新版 Skill',503);}
    if (!restoring) {
      if (remember) writeAtomic(this.file,JSON.stringify(config));
      else if (fs.existsSync(this.file)) fs.unlinkSync(this.file);
    }
    this.stop(false);this.WebSocket=WebSocket;this.config=config;this.remember=remember;this.connect();
    return this.publicStatus();
  }
  stop(forget=true) {
    this.config=null; clearTimeout(this.retry);this.state='off';this.attempts=0;this.remember=false;
    if(this.ctrl) {this.ctrl.terminate();this.ctrl=null;}
    for (const ws of this.links) ws.terminate();this.links.clear();
    if (forget && fs.existsSync(this.file)) fs.unlinkSync(this.file);
    return this.publicStatus();
  }
  publicStatus() { return {ok:true,state:this.state,url:this.config?.url || '',remember:!!this.remember}; }
  address() { return this.state==='online'? this.config.url : ''; }
  gate() { return this.address()?phoneGate(this.config.secret):''; }
  open(route) {
    return new this.WebSocket(this.config.url.replace(/^http/,'ws')+route, {
      headers:{'x-codex-host':this.config.secret}, followRedirects:false, perMessageDeflate:false, handshakeTimeout:10000, maxPayload:FRAME,
    });
  }
  connect(){
    this.state=this.attempts?'retry':'connecting';
    const ctrl=this.ctrl=this.open('/relay/host');
    const timer=setTimeout(()=>ctrl.terminate(),13000).unref();
    const heartbeat=setTimeout(()=>ctrl.terminate(),55000).unref();
    ctrl.on('ping',()=>heartbeat.refresh());
    ctrl.on('message',(data,binary)=>{
      if(this.ctrl!==ctrl||binary)return;
      const id=data.toString();
      if(id==='ready') {clearTimeout(timer);this.attempts=0;this.state='online';return;}
      if(this.state==='online'&&/^[a-f0-9]{32}$/.test(id)&&this.links.size<MAX_STREAMS) this.exchange(id);
    });
    ctrl.on('error',()=>ctrl.terminate());
    ctrl.on('close',()=>{
      clearTimeout(timer);clearTimeout(heartbeat);if(this.ctrl!==ctrl)return;
      for(const ws of this.links)ws.terminate();this.links.clear();
      this.ctrl=null;this.state='retry';const wait=Math.min(30,2**Math.min(5,this.attempts++));
      this.retry=setTimeout(()=>{if(this.config)this.connect();},wait*1000).unref();
    });
  }
  exchange(id){
    const ws=this.open('/relay/stream/'+id);this.links.add(ws);
    let req,remaining=0,ended=false;
    const timer=setTimeout(()=>ws.terminate(),95000).unref();
    ws.on('error',()=>ws.terminate());
    ws.on('close',()=>{clearTimeout(timer);req?.destroy();this.links.delete(ws);});
    ws.on('message',(data,binary)=>{
      try {
        if(ended || this.state!=='online'|| !this.links.has(ws))return ws.terminate();
        if(!req){
          if(binary || data.length>10000) return ws.terminate();
          const start=JSON.parse(data.toString());if(!allowed(start))return ws.terminate();
          remaining=start.length;
          const headers={'accept-encoding':'identity','content-type':'application/json','content-length':String(remaining)};
          if(start.proof)headers['x-codex-device']=start.proof;
          req=http.request({...this.endpoint(),method:start.method,path:start.path,headers,agent:false}, res=>{
            clearTimeout(timer);
            const meta={status:res.statusCode,type:res.headers['content-type']||'application/octet-stream',length:Number(res.headers['content-length']??-1)};
            send(ws,JSON.stringify(meta)).then(()=>move(res,ws,meta.length)).catch(()=>ws.terminate());
          });
          req.on('error',()=>ws.terminate());req.setTimeout(90000,()=>req.destroy());return;
        }
        if(binary){ if((remaining-=data.length)<0)return ws.terminate();writeTo(req,ws,data);return; }
        if(data.toString()!=='end'||remaining!==0)return ws.terminate();
        ended=true;req.end();
      }catch {ws.terminate();}
    });
  }
}
module.exports={RelayClient,parseConfig};
