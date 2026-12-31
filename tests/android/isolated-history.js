'use strict';
// Optional integration fixture. A dedicated stdio reader sees only generated records in an empty CODEX_HOME.
// It cannot submit turns. No account configuration, real history, model call or user workspace is used.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const {spawn} = require('node:child_process');
const {createInterface} = require('node:readline');
const {randomUUID} = require('node:crypto');
const {once} = require('node:events');

async function historyFixture() {
  const uid=randomUUID(), tid=randomUUID();
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'mobile-isolated-reader-'));
  const cwd=path.join(home,'workspace'), codex=path.join(home,'codex'),dir=path.join(codex,'sessions','2026','01','02');
  for(const d of [cwd,dir,'tmp','local','app'])fs.mkdirSync(path.resolve(home,d),{recursive:true});
  const env=Object.fromEntries(Object.entries(process.env).filter(([k])=>/^(SystemRoot|SYSTEMDRIVE|WINDIR|COMSPEC|NUMBER_OF_PROCESSORS|PROCESSOR_ARCHITECTURE|PROGRAMFILES|PATHEXT|PATH|OS)$/i.test(k)));
  Object.assign(env,{USERPROFILE:home,HOME:home,LOCALAPPDATA:path.join(home,'local'),APPDATA:path.join(home,'app'),
    TMP:path.join(home,'tmp'),TEMP:path.join(home,'tmp'),CODEX_HOME:codex,HTTPS_PROXY:'http://127.0.0.1:1',HTTP_PROXY:'http://127.0.0.1:1',ALL_PROXY:'http://127.0.0.1:1'});
  const file=path.join(dir,'rollout-2026-01-02T01-02-03-'+uid+'.jsonl');
  let i=0, pendingLines='', copy;const stamp='2026-01-02T01:02:03.000Z';
  const add=(type,payload)=>{pendingLines+=JSON.stringify({type,timestamp:new Date(Date.parse(stamp)+i++*150).toISOString(),payload})+'\n';};
  const flush=()=>{fs.appendFileSync(file,pendingLines);if(copy)fs.appendFileSync(copy,pendingLines);pendingLines='';};
  add('session_meta',{id:uid,timestamp:stamp,cwd,originator:'fixture',cli_version:'0.0.1',source:'cli',model_provider:'local-demo'});
  const event=(type,data)=>add('event_msg',{type,...data});
  const msg=(role,text)=>add('response_item',{type:'message',role,content:[{type:role==='user'?'input_text':'output_text',text}],...(role==='assistant'?{phase:'commentary'}:{})});
  const turn=id=>{event('task_started',{turn_id:id,model_context_window:10000,collaboration_mode_kind:'default'});msg('user','示例任务');event('user_message',{message:'示例任务',images:[],local_images:[],text_elements:[]});};
  const note=txt=>{msg('assistant',txt);event('agent_message',{message:txt,phase:'commentary'});};
  const end=id=>event('task_complete',{turn_id:id,last_agent_message:'End'});
  for(let j=0;j<500;j++){const nt=randomUUID();turn(nt);note(j===499?'准备测试':'历史样例 '+j);end(nt);}
  flush();
  const child=spawn(process.platform==='win32'?'codex.exe':'codex',['app-server','--listen','stdio://'],{windowsHide:true,cwd,env,stdio:['pipe','pipe','ignore']});
  const pending=new Map();let seq=0,reads=0;
  child.on('error',()=>{});child.stdin.on('error',()=>{});
  createInterface({input:child.stdout}).on('line',s=>{let x;try{x=JSON.parse(s);}catch{return;}
    if(pending.has(x.id)){pending.get(x.id)(x);pending.delete(x.id);}});
  function rpc(method,params){
    if(!['initialize','thread/read','thread/turns/list'].includes(method)||method!=='initialize' && params.threadId!==uid)throw Error('Fixture scope');
    const id=++seq;return new Promise((resolve,reject)=>{
      const timer=setTimeout(()=>{pending.delete(id);reject(Error('Fixture reader timeout'));},7000);
      pending.set(id,x=>{clearTimeout(timer);if(x.error)return reject(Error('Fixture reader error'));resolve(x.result);});
      child.stdin.write(JSON.stringify({id,method,params})+'\n');
    });
  }
  async function close(){
    if(child.exitCode===null && child.pid){const exit=once(child,'close');child.stdin.end();await exit;}
    if(path.dirname(home)===path.resolve(os.tmpdir()) && path.basename(home).startsWith('mobile-isolated-reader-'))fs.rmSync(home,{recursive:true,force:true,maxRetries:6});
  }
  try {
    await rpc('initialize',{clientInfo:{name:'mobile-test',title:'Offline fixture',version:'1.10.0'},capabilities:{}});
    child.stdin.write('{"method":"initialized","params":{}}\n');
    const {thread}=await rpc('thread/read',{threadId:uid,includeTurns:true});
    if(thread.id!==uid || thread.turns.length!==500 || thread.turns.at(-1).items.at(-1)?.text!=='准备测试')throw Error('Unexpected synthetic data');
    return {close,
      install(f){
        const dest=path.join(f.dataDir,'desktop','sessions');fs.mkdirSync(dest,{recursive:true});
        copy=path.join(dest,'rollout-isolated-alpha.jsonl');fs.copyFileSync(file,copy,fs.constants.COPYFILE_EXCL);
        f.updates.set('alpha',{...f.thread('alpha'),turns:thread.turns,status:thread.status,path:copy});
        console.log('Isolated app-server: 500 generated turns, 1000 messages');
      },
      async tail(params){
        if(params.threadId!=='alpha')throw Error('Unexpected selection');
        const page=await rpc('thread/turns/list',{...params,threadId:uid});
        if(!Array.isArray(page.data) || !page.data.length)throw Error('Missing turns');
        if(page.data[0].id===tid && ++reads===1)console.log('Detached running turn reported as',page.data[0].status);
        return page;
      },
      advance(k){if(k===1)turn(tid);if(k<=8)note('电脑进度 '+'12345678'.slice(0,k));else end(tid);flush();},
    };
  }catch(e){await close();throw e;}
}
module.exports={historyFixture};
