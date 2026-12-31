'use strict';
// Used only by the two reviewed release ZIPs. Never launch a bridge or touch existing runtime data.
const fs=require('node:fs'), path=require('node:path'), os=require('node:os');
const {createHash}=require('node:crypto');
const {spawnSync}=require('node:child_process');
const ID='codex-mobile@codex-remote-local', NAME='codex-remote-local', VERSION='1.10.0';
const pluginDir='plugins/codex-mobile/',skillDir='skills/codex-mobile/';
const digest=f=>createHash('sha256').update(fs.readFileSync(f)).digest('hex');
function verify(base,files){
  const root=fs.realpathSync(base);
  for(const [name,hash] of Object.entries(files)){
    if(!/^[a-f0-9]{64}$/.test(hash)||name.split('/').some(n=>!n||n==='.'||n==='..'||/[\\:*?"<>|\x00-\x1f]|[ .]$/.test(n)))throw Error('安装清单无效。');
    const file=path.join(base,name);
    if(!fs.existsSync(file)||!fs.statSync(file).isFile()||fs.realpathSync(file)!==path.join(root,name)||digest(file)!==hash)throw Error('缺少或已更改 '+name+'。请从发布页下载并完整解压到新文件夹。');
  }
}
function findCodex(){
  const {LOCALAPPDATA,PATH,CODEX_MOBILE_BIN}=process.env;
  const list=[CODEX_MOBILE_BIN,path.join(LOCALAPPDATA||os.homedir(),'Programs','OpenAI','Codex','bin','codex.exe'),
    ...(PATH||'').split(path.delimiter).filter(p=>path.isAbsolute(p)).map(p=>path.join(p,'codex.exe'))];
  const file=list.find(p=>p && path.isAbsolute(p) && fs.existsSync(p) && fs.statSync(p).isFile());
  if(!file)throw Error('未找到 codex.exe。请先安装电脑端 Codex，或设置 CODEX_MOBILE_BIN 为完整路径。');
  return file;
}
function checkBridge(base){
  const result=spawnSync(process.execPath,[path.join(base,'start.cjs'),'--check'],{cwd:base,windowsHide:true,encoding:'utf8',timeout:30000});
  if(result.status!==0)throw Error('电脑端自检失败。请确认 Windows x64、Node.js 24 和文件完整性。');
}
function installSkill(src,files){
  const user=os.homedir(),codex=process.env.CODEX_HOME||path.join(user,'.codex');
  const dest=path.join(user,'.agents','skills','codex-mobile');
  const prior=path.join(codex,'skills','codex-mobile');
  if(fs.existsSync(path.join(codex,'plugins','cache',NAME,'codex-mobile',VERSION,'.codex-plugin','plugin.json')))throw Error('发现同名本地插件。请保留原插件或按安装指南迁移，只需一种电脑包。');
  const manifest=Object.fromEntries(Object.entries(files).filter(([n])=>n.startsWith('codex-mobile/')).map(([n,h])=>[n.slice(13),h]));
  if(!manifest['SKILL.md']||!manifest['bridge/server.js']||!manifest['start.cmd'])throw Error('技能包不完整。');
  const existing=[dest,prior].filter(d=>fs.existsSync(d));
  if(existing.length){
    if(existing.length>1)throw Error('检测到两份同名 Skill。请核对安装位置，已保留两份文件。');
    try{verify(existing[0],manifest);}catch{throw Error('发现旧版或自定义 Skill，未覆盖。旧任务在运行时可从新解压的 codex-mobile 文件夹双击 start-parallel.cmd。升级步骤见安装指南。');}
    return existing[0];
  }
  const parent=path.dirname(dest);fs.mkdirSync(parent,{recursive:true});
  const stage=fs.mkdtempSync(path.join(parent,'.codex-remote-staging-'));
  try{
    for(const n of Object.keys(manifest)){
      const out=path.join(stage,n);fs.mkdirSync(path.dirname(out),{recursive:true});
      fs.copyFileSync(path.join(src,n),out,fs.constants.COPYFILE_EXCL);
    }
    verify(stage,manifest);checkBridge(stage);
    if(fs.existsSync(dest))throw Error('已存在同名目录，请检查安装位置。');
    fs.renameSync(stage,dest);
  }finally{
    if(fs.existsSync(stage) && path.dirname(stage)===parent && path.basename(stage).startsWith('.codex-remote-staging-'))fs.rmSync(stage,{recursive:true,force:true});
  }
  return dest;
}
function installPlugin(cli,base,files){
  const run=(args,message)=>{
    const r=spawnSync(cli,['plugin',...args,'--json'],{cwd:base,windowsHide:true,timeout:60000,encoding:'utf8',stdio:['ignore','pipe','pipe']});
    if(r.status!==0)throw Error(message);
    try{return JSON.parse(r.stdout);}catch{throw Error('无法核对插件状态。请在终端运行 codex plugin list -m '+NAME+' --json。');}
  };
  // Codex copies the whole plugin directory. Reject additions, symlinks and local state.
  const source=path.join(base,pluginDir);
  function audit(root){for(const item of fs.readdirSync(root,{withFileTypes:true})){
    const p=path.join(root,item.name),name=path.relative(base,p).split(path.sep).join('/');
    if(item.isSymbolicLink()||(!item.isDirectory()&&(!item.isFile()||!Object.hasOwn(files,name))))throw Error('插件目录含额外内容。请重新解压到空目录。');
    if(item.isDirectory())audit(p);
  }}
  audit(source);
  const places=run(['marketplace','list'],'无法读取插件源。请先确认 Codex 支持本地插件。');
  if(!Array.isArray(places.marketplaces))throw Error('无法核对本地插件源。');
  const prior=places.marketplaces.find(x=>x.name===NAME);
  if(prior && (!prior.root || !fs.existsSync(prior.root) || fs.realpathSync(prior.root)!==fs.realpathSync(base)))throw Error('已有其他位置的同名插件源，未修改。请先检查原目录，或按安装指南迁移。');
  const add=prior?{marketplaceName:NAME,installedRoot:prior.root}:run(['marketplace','add',base],'无法添加本地插件源。请确认当前 Codex 支持 plugin marketplace add，并保留原有插件源。');
  if(add.marketplaceName!==NAME || !add.installedRoot || fs.realpathSync(add.installedRoot)!==fs.realpathSync(base))throw Error('已有其他位置的同名插件源，已停止。请核对来源。');
  const existing=run(['list','-m',NAME],'无法核对已有插件。').installed?.find(p=>p.pluginId===ID && p.installed);
  if(existing && (existing.version!==VERSION || !existing.enabled))throw Error('发现其他版本或已停用的插件，已保留现有设置。请检查插件列表。');
  // plugin list may omit installedPath. source.path is the marketplace source, not the installed copy.
  const home=process.env.CODEX_HOME||path.join(os.homedir(),'.codex');
  const cache=path.join(home,'plugins','cache',NAME,'codex-mobile',VERSION);
  const installed=existing?{...existing,installedPath:existing.installedPath||cache}:run(['add',ID],'插件未安装成功。可先从当前文件夹直接运行 start.cmd，稍后核对插件源和电脑端版本。');
  if(installed.pluginId!==ID||installed.version!==VERSION||!installed.installedPath)throw Error('安装结果的插件名称或版本不符。');
  if(!path.isAbsolute(installed.installedPath)||!fs.existsSync(installed.installedPath)||!fs.statSync(installed.installedPath).isDirectory()||fs.realpathSync(installed.installedPath)===fs.realpathSync(source))throw Error('未找到独立的已安装插件副本。请核对 Codex 插件目录，按安装指南迁移。');
  const list=run(['list','-m',NAME],'无法确认 Codex 中的插件状态。');
  if(!list.installed?.some(p=>p.pluginId===ID && p.version===VERSION && p.installed && p.enabled))throw Error('插件未启用，请核对 Codex 插件列表。');
  verify(installed.installedPath,Object.fromEntries(Object.entries(files).filter(([n])=>n.startsWith(pluginDir)).map(([n,h])=>[n.slice(pluginDir.length),h])));
  checkBridge(path.join(installed.installedPath,skillDir));
  console.log('已在 Codex 中注册并启用插件 '+ID+'。请保留当前文件夹，它是本地插件源。');
  return base;
}
function main(){
  if(process.platform!=='win32'||process.arch!=='x64')throw Error('发布包需要 Windows x64。');
  const manifest=path.join(__dirname,'setup-files.json');
  if(!fs.existsSync(manifest))throw Error('请在完整解压的 v1.10.0 发布包内运行 install.cmd。');
  const {mode,version,files}=JSON.parse(fs.readFileSync(manifest,'utf8'));
  if(!['skill','plugin'].includes(mode)||version!==VERSION||!files)throw Error('安装清单与程序版本不符。');
  verify(__dirname,files);
  const plugin=mode==='plugin', src=path.join(__dirname,plugin?pluginDir+skillDir:'codex-mobile');
  const exe=findCodex();checkBridge(src);
  if(plugin && (!files['.agents/plugins/marketplace.json'] || !files[pluginDir+'.codex-plugin/plugin.json'] || !files[pluginDir+skillDir+'SKILL.md']))throw Error('插件包不完整。');
  console.log('Codex 远程 v'+VERSION+' · '+(plugin?'插件包':'完整 Skill')+' · 文件和运行环境自检通过。');
  if(process.argv.includes('--check'))return;
  if(plugin){
    const home=os.homedir();
    if([path.join(home,'.agents','skills','codex-mobile'),path.join(process.env.CODEX_HOME||path.join(home,'.codex'),'skills','codex-mobile')].some(d=>fs.existsSync(d)))throw Error('已有同名 Skill。只需安装一种电脑包。请保留正在使用的版本，按说明迁移后再安装插件。');
  }
  const installed=plugin?installPlugin(exe,__dirname,files):installSkill(src,files);
  console.log('安装完成。未启动服务。\n启动文件夹  '+installed+'\n双击 start.cmd 并保留窗口。旧桥接仍在运行时用 start-parallel.cmd。\n在电脑页面确认 v1.10.0 和「电脑已就绪」，再用手机扫码或粘贴连接码。');
}
module.exports={verify,installSkill,installPlugin};
if(require.main===module)try{main();}catch(e){console.error('安装未完成 · '+(e.code?'请检查解压位置、路径长度和写入权限（'+e.code+'）。':e.message));process.exitCode=1;}
