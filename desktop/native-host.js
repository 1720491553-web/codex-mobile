'use strict';
// Native desktop IPC only. Pairing and encrypted transports retain the v1.10 data format.
const readline=require('node:readline');
const fs=require('node:fs');
const path=require('node:path');
const os=require('node:os');
const {createBridge}=require('../server');
const config=require('../lib/config');
let bridge=null, mode='real', generation=0;
const write=obj=>process.stdout.write(JSON.stringify(obj)+'\n');
async function start(params) {
  if(bridge)throw new Error('远程服务已启动');
  mode=params.mode==='mock'?'mock':'real';
  const options={native:true,quiet:true,persistDefaults:false,port:params.port??8787,pairPort:params.pairPort??8788};
  if(mode==='mock') {
    const root=path.resolve(params.mockRoot);
    for(const name of ['data','codex','workspace'])fs.mkdirSync(path.join(root,name),{recursive:true});
    options.paths={dataDir:path.join(root,'data'),codexHome:path.join(root,'codex'),cwd:path.join(root,'workspace')};
    options.host='127.0.0.1'; options.port=0; options.pairPort=0; options.stun=[];
    options.interfaces=[{name:'离线模拟',address:'127.0.0.1',subnet:'127.0.0.0/8'}];
    options.models=[{id:'mock-model',displayName:'离线模拟模型',defaultEffort:'medium',efforts:['low','medium','high']}];
    const thread={id:'mock-thread',cwd:options.paths.cwd,turns:[],status:{type:'idle'}};
    options.rpc=async(method,params)=>{
      if(method==='thread/start'||method==='thread/resume'||method==='thread/read')return {thread};
      if(method==='thread/list'||method==='thread/turns/list')return {data:[]};
      if(method==='thread/settings/update')return {};
      if(method==='turn/start') {
        const turn={id:'mock-turn-'+Date.now(),status:'inProgress',items:[]};
        setTimeout(()=>bridge?.notify('turn/started',{threadId:thread.id,turn}),30).unref();
        setTimeout(()=>bridge?.notify('item/started',{threadId:thread.id,turnId:turn.id,item:{id:'mock-reply',type:'agentMessage',text:'这是离线模拟回复。'}}),150).unref();
        setTimeout(()=>bridge?.notify('turn/completed',{threadId:thread.id,turn:{...turn,status:'completed'}}),300).unref();
        return {turn};
      }
      return {};
    };
    options.reply=reply=>write({event:'approvalResult',data:reply.result});
  } else {
    options.paths=config.localPaths(path.resolve(__dirname,'..'));
    const dir=options.paths.dataDir;
    for(const name of ['state.json','paired-devices.json','relay-client.json','task-index.json']) {
      const file=path.join(dir,name);
      if(!fs.existsSync(file))continue;
      const dest=path.join(dir,'native-backups',name);
      fs.mkdirSync(path.dirname(dest),{recursive:true,mode:0o700});
      if(!fs.existsSync(dest))fs.copyFileSync(file,dest,fs.constants.COPYFILE_EXCL);
    }
  }
  const instance=createBridge(options);
  try {const ports=await instance.start();bridge=instance;return {...ports,...bridge.nativeStatus()};}
  catch(e) {await instance.close();throw e;}
}
async function call(method,params={}) {
  if(method==='start')return start(params);
  if(method==='stop') {if(bridge)await bridge.close();bridge=null;return {stopped:true};}
  if(!bridge)throw new Error('远程服务未启动');
  if(method==='status')return bridge.nativeStatus();
  if(method==='approval')return bridge.decideApproval(params);
  if(method==='mockPair' && mode==='mock'){
    const {decode,mac}=require('./connection/pairing-code');
    const offer=decode(params.code);
    const nonce=require('node:crypto').randomBytes(16).toString('hex');
    const claim={version:2,role:'phone',sessionId:offer.sessionId,nonce,
      proof:mac(offer.pairToken,['claim',offer.sessionId,nonce,''].join(':'))};
    const response=await fetch('http://127.0.0.1:'+bridge.nativeStatus().httpPort+'/api/connect/claim',{
      method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(claim)});
    if(!response.ok)throw new Error('配对失败');
    return bridge.nativeStatus();
  }
  if(method==='simulate') {
    if(mode!=='mock')throw new Error('仅离线模式可生成模拟事件');
    bridge.serverRequest({id:'mock-approval-'+(++generation),method:'item/commandExecution/requestApproval',params:{threadId:'mock-thread',command:'echo offline-validation'}});
    return bridge.nativeStatus();
  }
  const paths={create:'/connect/create',answer:'/connect/answer',cancel:'/connect/cancel',revoke:'/connect/revoke',relayStart:'/connect/relay/start',relayStop:'/connect/relay/stop'};
  if(!paths[method])throw new Error('未知本机操作');
  if(mode==='mock' && method==='relayStart')throw new Error('离线模式不连接中继');
  return bridge.management(paths[method],{...params,legacy:false});
}
const input=readline.createInterface({input:process.stdin,terminal:false});
let queue=Promise.resolve();
input.on('line',line=>{queue=queue.then(async()=>{
  let request;
  try {request=JSON.parse(line);write({id:request.id,result:await call(request.method,request.params)});}
  catch(e){write({id:request?.id,error:e.code==='EADDRINUSE'?'端口已占用，请停止旧实例或更换端口':e.status?e.message:'本机操作失败：'+(e.code||e.name||'unknown')});}
});});
input.on('close',()=>{queue.finally(async()=>{if(bridge)await bridge.close();process.exit(0);});});
