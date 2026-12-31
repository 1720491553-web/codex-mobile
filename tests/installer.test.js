'use strict';
// Local fixtures only. No real SSH, Docker, sudo, public DNS or cloud resources.
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),os=require('node:os');
const {spawnSync,execFileSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const {validate,deploy,sourceFile,validDomain}=require('../scripts/relay-setup.cjs');
const root=path.join(__dirname,'..');
const shell=process.env.CODEX_BASH||'bash';
const hasBash=spawnSync(shell,['--version'],{windowsHide:true}).status===0;
const sandbox=t=>{const p=fs.mkdtempSync(path.join(os.tmpdir(),'relay-check-'));t.after(()=>fs.rmSync(p,{recursive:true,force:true}));return p;};
function bundle(){execFileSync(process.execPath,[path.join(root,'scripts/bundle-relay.js')],{windowsHide:true});return sourceFile();}
const source=bundle();
const settings={action:'install',domain:'relay.example.org',user:'ubuntu',host:'example.org',port:'22',source};
test('standalone installer contains only reviewed files, LF endings, stable digest and text',()=>{
  const raw=fs.readFileSync(source.file,'utf8');
  assert.equal(raw.includes('\r'),false);assert.equal(raw.includes('# BEGIN SOURCES'),false);
  assert.equal(createHash('sha256').update(raw).digest('hex'),bundle().digest);
  const names=['relay/package.json','relay/package-lock.json','relay/Dockerfile','relay/Caddyfile','relay/server.js','shared/relay-protocol.js','LICENSE','licenses/v1.8.0-MIT.txt'];
  for(const n of names)assert.ok(raw.includes(fs.readFileSync(path.join(root,n),'utf8').trim().replaceAll('\r\n','\n')));
  assert.equal((raw.match(/<<'CODEX_RELAY_FILE_EOF'/g)||[]).length,names.length+16);
  assert.ok(raw.includes('relay/vendor/ws/lib/websocket-server.js'));
  assert.ok(raw.includes('RUN chmod -R a+rX relay shared node_modules\nUSER node'));
  assert.ok(raw.includes(fs.readFileSync(path.join(root,'node_modules/ws/LICENSE'),'utf8').replaceAll('\r\n','\n').trim()));
  assert.doesNotMatch(raw,/^\s*(?:curl|wget).*\|\s*(?:sh|bash)\b/m);
});
test('server prompts accept only a host, a login, a port and a DNS name',()=>{
  for(const s of ['relay.example.org','x-2.dev.org','x.xn--fiqs8s'])assert.equal(validDomain(s),true);
  for(const s of ['relay','a..org','-x.example.org','test.example-','a.test/hello','192.0.2.1','résumé.org','.host.tld','x.org:80','https://x.org','a.com\n','a.org;echo ab'])assert.equal(validDomain(s),false,s);
  for(const row of [['stop','-o','host.org','22',''],['export','me','-f','22',''],['status','me','host.org','0',''],['','me','host.org','22',''],['install','me','host.org','22','a.org q']])assert.throws(()=>validate(...row));
});
test('Windows install validates selected host, copies without exposing credentials and always cleans up',t=>{
  const local=sandbox(t);const calls=[];
  const opts={...settings,local,report(){},run(cmd,args){
    calls.push([cmd,args]);
    if(cmd==='scp' && args.at(-2).includes('/tmp/'))fs.writeFileSync(args.at(-1),JSON.stringify({url:'https://relay.example.org',version:1,secret:'ab'.repeat(32)}));
  }};
  const result=deploy(opts);assert.equal(path.basename(result),'relay-config.json');assert.ok(fs.existsSync(result));
  assert.deepEqual(calls.map(x=>x[0]),['scp','ssh','scp','ssh']);
  assert.match(calls[1][1].at(-1),/sha256sum --check --status - && sudo bash .* install relay.example.org && sudo bash .* export [0-9a-f]{32}$/);
  assert.match(calls[3][1].at(-1),/rmdir/);assert.equal(JSON.stringify(calls).includes('ab'.repeat(32)),false);
  for(const a of calls)assert.ok(a[1].includes('StrictHostKeyChecking=ask'));
  const downloaded=[];
  assert.throws(()=>deploy({...opts,domain:'wrong.example.org',run(cmd,args){opts.run(cmd,args);if(cmd==='scp')downloaded.push(args.at(-1));}}),/校验失败/);
  assert.ok(!fs.existsSync(downloaded.at(-1)));assert.match(calls.at(-1)[1].at(-1),/rmdir/);
  const actionLog=[];
  for(const action of ['status','stop','start','update','uninstall','recover']){
    assert.equal(deploy({...opts,action,domain:'',user:'root',run(tool,args){actionLog.push([tool,args]);}}),'');
    assert.doesNotMatch(actionLog.at(-2)[1].at(-1),/sudo/);assert.match(actionLog.at(-2)[1].at(-1),new RegExp(' '+action+'$'));
  }
  assert.equal(actionLog.length,18);
});
test('Bash preflight and management state machine with disposable Docker and filesystem doubles',{skip:!hasBash},t=>{
  const cwd=sandbox(t);const raw=fs.readFileSync(source.file,'utf8');
  // Exercise the exact service lifecycle, but map every absolute filesystem target to a fixture directory.
  const program=raw.replace('area=/opt/codex-remote-relay','area=./installation')
    .replace('/run/codex-remote-relay.lock','./lock').replaceAll('/tmp/codex-remote-', './transfer-')
    .replace('[[ "$EUID" == 0 && "$(uname -s)" == Linux ]]','true')
    .replace('export LC_ALL=C','export LC_ALL=C\nsource ./mock.sh');
  assert.ok(!program.includes('area=/opt/'));assert.ok(!program.includes('9>/run/'));
  fs.writeFileSync(path.join(cwd,'mock.sh'),fs.readFileSync(path.join(__dirname,'installer-mock.sh')));
  fs.writeFileSync(path.join(cwd,'installer.sh'),program);
  let stdin="",images="docker";
  function execute(ok,...args){
    const p=spawnSync(shell,['installer.sh',...args],{cwd,encoding:'utf8',timeout:30000,windowsHide:true,input:stdin,env:{...process.env,CODEX_RELAY_IMAGES:images,DOCKER_HOST:'',DOCKER_CONTEXT:'default',SUDO_UID:'0',SUDO_GID:'0'}});
    if(p.status===null || (p.status===0)!==ok)assert.fail('Unexpected '+args[0]+' result '+p.status+' '+String(p.stderr).slice(-400)+' '+p.stdout.slice(-220));
    assert.equal(p.stdout.includes('f'.repeat(64)),false);return p.stdout;
  }
  assert.equal(spawnSync(shell,['-n','installer.sh'],{cwd,windowsHide:true}).status,0);
  execute(true,'check','relay.example.org');for(const d of ['a..org','a.org/s','no-dot','a.org:443','a.org;id','192.0.2.1','.x.org'])execute(false,'check',d);
  assert.ok(!fs.existsSync(path.join(cwd,'installation')));
  execute(false,'status');execute(true,'install','relay.example.org');execute(true,'status');
  const conf=path.join(cwd,'installation/relay-config.json'),initial=fs.readFileSync(conf,'utf8');
  assert.equal(JSON.parse(initial).url,'https://relay.example.org');
  execute(true,'install','relay.example.org');execute(false,'install','other.example.org');
  const id='b'.repeat(32);execute(true,'export',id);const copy=path.join(cwd,'transfer-'+id,'relay-config.json');
  assert.equal(fs.readFileSync(copy,'utf8'),initial);execute(true,'finish',id);assert.ok(!fs.existsSync(copy));
  execute(true,'stop');execute(false,'update');execute(true,'start');
  fs.writeFileSync(path.join(cwd,'fail-next-https'),'1');execute(false,'update');execute(true,'status');
  fs.writeFileSync(path.join(cwd,'old-protocol'),'1');execute(false,'update');execute(true,'status');
  fs.unlinkSync(path.join(cwd,'old-protocol'));
  fs.writeFileSync(path.join(cwd,'no-download'),'1');
  stdin='no\n';execute(false,'update');execute(true,'status');
  stdin='yes\n';execute(true,'update');execute(true,'status');
  stdin='';images='local';execute(true,'update');execute(true,'status');
  images='docker';fs.unlinkSync(path.join(cwd,'no-download'));assert.equal(fs.readFileSync(conf,'utf8'),initial);
  execute(true,'recover');
  const marker=key=>path.join(cwd,'installation',key);
  const app=path.join(cwd,'container-codex-remote-relay'),edge=path.join(cwd,'container-codex-remote-https');
  fs.renameSync(conf,conf+'.saved');execute(false,'install','relay.example.org');execute(false,'update');
  assert.equal(fs.existsSync(conf),false);fs.renameSync(conf+'.saved',conf);
  fs.writeFileSync(conf,'{}');execute(false,'export',id);execute(false,'start');fs.writeFileSync(conf,initial);
  // Power loss between renaming the two containers, then another interruption during cleanup.
  fs.copyFileSync(marker('Caddyfile'),marker('Caddyfile.previous'));fs.writeFileSync(marker('.updating'),'');
  fs.renameSync(app,app+'-previous');execute(false,'update');execute(false,'uninstall');
  execute(true,'recover');execute(true,'status');assert.ok(!fs.existsSync(marker('.updating')));
  fs.writeFileSync(marker('.verified'),'');fs.copyFileSync(edge,edge+'-previous');
  execute(true,'recover');assert.ok(!fs.existsSync(edge+'-previous'));assert.ok(!fs.existsSync(marker('.verified')));
  fs.copyFileSync(app,app+'-previous');execute(false,'recover');assert.ok(fs.existsSync(app+'-previous'));fs.unlinkSync(app+'-previous');
  assert.equal(fs.readFileSync(conf,'utf8'),initial);
  fs.writeFileSync(path.join(cwd,'unmanaged'),'1');execute(false,'uninstall');fs.unlinkSync(path.join(cwd,'unmanaged'));
  execute(true,'uninstall');assert.equal(fs.readFileSync(conf,'utf8'),initial);execute(false,'status');
  assert.ok(fs.existsSync(path.join(cwd,'volume-codex-remote-https-data')));
});
