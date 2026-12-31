'use strict';
// Lab-only temporary ports. All adb reverse mappings are removed in finally. No real Codex processes.
const {fixture}=require('../fixture');
const {net,management}=require('../rtc-fixture');
const {execFileSync:run}=require('node:child_process');
const {once}=require('node:events');
const http=require('node:http');
const path=require('node:path');
const pkg='com.xiaoyu.codexmobile.lab';
const fs=require('node:fs');
const {spawn}=require('node:child_process');
const {setTimeout:wait}=require('node:timers/promises');
const {createRelay}=require('../../relay/server');
const crypto=require('node:crypto');
const tls=process.env.CODEX_LAB_HTTPS;
async function listen(server){server.listen(0,'127.0.0.1');await once(server,'listening');return server.address().port;}
async function until(check){for(let i=0;i<100;i++){if(await check())return;await wait(80);}throw Error('Setup timeout');}
async function main(){
  const serial=process.argv[2];if(!/^emulator-\d+$/.test(serial))throw Error('Pass an emulator serial explicitly');
  const adb=(...args)=>run('adb',['-s',serial,...args],{timeout:90000,windowsHide:true}).toString();
  const live=process.env.CODEX_LAB_LIVE;
  const history=live && process.env.CODEX_LAB_PERSISTED==='1' ? await require('./isolated-history').historyFixture() : null;
  const f=await fixture({interfaces:net,tail:history?.tail,seed({state}){if(live)state.threadFiles={};}});const routes=[];
  // This process only owns the disposable bridge. Simulate a desktop unable to offer an ICE route.
  const {HostPeer}=require('../../desktop/connection/webrtc-transport');
  const prepare=HostPeer.prototype.create;
  let peerMode='ok',started=false;
  HostPeer.prototype.create=async function(){
    if(peerMode==='ok')return prepare.call(this);
    started=true;
    if(peerMode==='slow')await wait(1600);
    throw Error('No peer candidates in fixture');
  };
  let service,edge,publicPort,config;
  async function attach(legacy=false){
    await management(f,'relay/start',{config,remember:false,legacy});
    await until(async()=>service.connected() && (await fetch(f.pair+'/pair-info').then(r=>r.json())).relayStatus.state==='online');
  }
  let finish;const done=new Promise(r=>{finish=r;});let timer;
  const drawn=live?require('./live-trials').liveTrials(f,live,finish,history):null;
  const control=http.createServer(async(req,res)=>{
    const send=(code,obj)=>{res.writeHead(code,{'content-type':'application/json'});res.end(JSON.stringify(obj));};
    try {
      if(req.url==='/api/fixture/lan' || req.url==='/api/fixture/p2p')return send(200,await management(f,'create',{p2p:req.url.endsWith('p2p'),stun:false}));
      if(req.url==='/api/fixture/tls')return send(200,{enabled:!!tls});
      if(tls && req.url==='/api/fixture/offers')return send(200,{started});
      if(tls && ['/api/fixture/slow','/api/fixture/unavailable','/api/fixture/ok'].includes(req.url)){
        peerMode=req.url.split('/').at(-1);started=false;return send(200,{ok:true});
      }
      if(tls && req.url==='/api/fixture/relay')return send(200,await management(f,'create',{relay:true}));
      if(tls && req.url==='/api/fixture/unplug'){await management(f,'relay/stop',{});await until(()=>!service.connected());return send(200,{ok:true});}
      if(tls && req.url==='/api/fixture/restore'){await attach();return send(200,{ok:true});}
      if(tls && req.url==='/api/fixture/compat'){
        await management(f,'relay/stop',{});await until(()=>!service.connected());await attach(true);
        return send(200,await management(f,'create',{relay:true}));
      }
      const chunks=[];for await(const chunk of req){if(chunk.length>8192)throw Error();chunks.push(chunk);}
      const value=JSON.parse(Buffer.concat(chunks).toString());
      if(drawn && req.url==='/api/fixture/draw'){send(200,{ok:true});drawn(value);return;}
      if(req.url==='/api/fixture/answer')return send(200,await management(f,'answer',{code:value.code}));
      if(req.url==='/api/fixture/result'){
        send(200,{ok:true});finish({ok:value.ok===true,step:String(value.step).replace(/[^\w /#\n.+·-]/g,'').slice(0,120)});return;
      }
      send(404,{});
    }catch{send(400,{});}
  });
  try {
    if(tls){
      const secret=crypto.randomBytes(32).toString('hex');service=createRelay(secret);
      const httpPort=await listen(service.server);
      const free=http.createServer();publicPort=await listen(free);await new Promise(r=>free.close(r));
      const url='https://127.0.0.1:'+publicPort;config={version:1,secret,url};
      const settings=fs.readFileSync(path.join(__dirname,'../../relay/Caddyfile'),'utf8')
        .replace('admin off','admin off\n    auto_https off').replace('{$RELAY_DOMAIN} {',url+' {\n    bind 127.0.0.1\n    tls server.crt server.key')
        .replace('codex-remote-relay:8080','127.0.0.1:'+httpPort);
      fs.writeFileSync(path.join(tls,'Caddyfile'),settings);
      edge=spawn(process.env.CADDY_BIN,['run','--config','Caddyfile','--adapter','caddyfile'],{cwd:tls,env:{...process.env,APPDATA:tls,XDG_CONFIG_HOME:tls,XDG_DATA_HOME:tls},windowsHide:true,stdio:'ignore'});
      await until(async()=>fetch(url+'/healthz',{signal:AbortSignal.timeout(800)}).then(r=>r.json()).then(r=>r.ok===true).catch(()=>false));
      if((await fetch(url+'/pair-info')).status!==404)throw Error('Unexpected management route');
      await attach();console.log('Caddy HTTPS and outbound WSS ready on loopback');
    }
    control.listen(0,'127.0.0.1');await once(control,'listening');
    const port=control.address().port;
    run(process.env.PYTHON||'python',[path.join(__dirname,'build-lab.py'),String(port)],{stdio:'inherit',windowsHide:true,timeout:120000});
    for(const p of [port,Number(new URL(f.url).port),...(tls?[publicPort]:[])]){
      const target='tcp:'+p;adb('reverse','--no-rebind',target,target);routes.push(target);
    }
    adb('shell','input','keyevent','KEYCODE_HOME');
    if(!adb('install','-r',path.resolve(__dirname,'../../android/build/lab/transport-lab.apk')).includes('Success'))throw Error('Unable to install lab');
    adb('shell','am','start','-W','-S','-n',pkg+'/com.xiaoyu.codexmobile.MainActivity');
    timer=setTimeout(()=>finish({ok:false,step:'timeout'}),75000);
    const result=await done;console.log(result.step);
    if(!result.ok || f.calls.includes('turn/start') || f.calls.includes('thread/resume'))throw Error('Transport smoke failed');
  }finally{
    HostPeer.prototype.create=prepare;
    clearTimeout(timer);
    for(const t of routes)try{adb('reverse','--remove',t);}catch{}
    control.close();control.closeAllConnections();
    try{await f.close();if(service)await service.close();}finally{
      if(history)await history.close();
      if(edge && edge.exitCode===null){const exited=once(edge,'exit');edge.kill();await exited;}
      require('node-datachannel').cleanup();
    }
  }
}
main().catch(e=>{console.error('Lab test failed',e.code||e.name);process.exitCode=1;});
