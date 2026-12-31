'use strict';
// Feed each Java-sealed request straight into the desktop parser and return desktop response frames.
const {execFileSync,spawn}=require('node:child_process');
const {once}=require('node:events');
const {createInterface}=require('node:readline');
const {Readable}=require('node:stream');
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {ReplayWindow,request,respond}=require('../../desktop/connection/relay-e2e');
const {sign}=require('../../desktop/connection/device-auth');
const dest=fs.mkdtempSync(path.join(os.tmpdir(),'mobile-relay-check-'));
const tool=n=>process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',n+(process.platform==='win32'?'.exe':'')):n;
const cases=['ok','unknown length','bad tag','missing end','partial body','reorder','duplicate','trailing bytes','size mismatch','bad metadata','wrong exchange'];
async function run(){
  execFileSync(tool('javac'),['--release','8','-encoding','UTF-8','-d',dest,path.resolve(__dirname,'../../android/java/com/xiaoyu/codexmobile/RelayEnvelope.java'),path.join(__dirname,'RelayChecks.java')],{windowsHide:true});
  const child=spawn(tool('java'),['-cp',dest,'com.xiaoyu.codexmobile.RelayChecks'],{windowsHide:true,stdio:['pipe','pipe','inherit']});
  const exited=once(child,'exit');
  const lines=createInterface({input:child.stdout,crlfDelay:Infinity})[Symbol.asyncIterator]();
  const read=async()=>{const line=await lines.next();assert.ok(!line.done);return line.value;};
  const hash=crypto.randomBytes(32).toString('hex'),epoch=crypto.randomBytes(32);
  const session={devices:{items:[{hash}]},epoch,replay:new ReplayWindow()};
  const body=crypto.randomBytes(169000),route='/api/upload';let previous;
  try{
    for (const test of cases){
      const meta=Buffer.from(JSON.stringify({method:'POST',path:route,time:Date.now(),length:body.length,headers:{accept:'*/*','x-codex-device':sign(hash,'POST',route,body)}}));
      const length=test==='unknown length'?-1:body.length;
      child.stdin.write([hash,Buffer.concat([Buffer.from('CRE1'),epoch]).toString('base64'),meta.toString('base64'),body.toString('base64'),test==='size mismatch'?length-1:length].join(' ')+'\n');
      const wire=Buffer.from(await read(),'base64');const exchange=request(wire,session);
      assert.ok(body.equals(exchange.body));assert.throws(()=>request(wire,session));
      const res=Readable.from([body]);Object.assign(res,{complete:true,statusCode:200,headers:{'content-length':length}});
      const frames=[];
      await respond({send(data,options,done){if(Buffer.isBuffer(data))frames.push(data);done();}},res,exchange);
      assert.equal(frames.length,5);
      if(test==='bad tag')frames[1][12]^=1;
      if(test==='bad metadata')frames[0][6]^=1;
      if(test==='missing end')frames.pop();
      if(test==='partial body')frames[2]=frames[2].subarray(0,12);
      if(test==='duplicate')frames.splice(2,0,frames[1]);
      if(test==='reorder')[frames[1],frames[2]]=[frames[2],frames[1]];
      if(test==='trailing bytes')frames.push(Buffer.from([1]));
      if(test==='wrong exchange')frames[1]=previous;
      previous=frames[1];
      child.stdin.write(Buffer.concat(frames).toString('base64')+'\n');
      assert.equal(await read(),['ok','unknown length'].includes(test)?'accepted':'rejected',test);
    }
  }finally{child.stdin.end();assert.equal((await exited)[0],0);}
  console.log('Android JCA ↔ Node relay checks passed:',cases.length);
}
run().finally(()=>fs.rmSync(dest,{recursive:true,force:true})).catch(e=>{console.error(e.message);process.exitCode=1;});
