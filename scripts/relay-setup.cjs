'use strict';
// Interactive Windows deployment helper. Only OpenSSH reads passwords and verifies the server identity.
const fs = require('node:fs');
const path = require('node:path');
const {spawnSync} = require('node:child_process');
const {randomBytes,createHash} = require('node:crypto');
const readline = require('node:readline/promises');
const filename = 'CodexRemote-Relay-v1.10.0.sh';
const actions = ['install','status','export','stop','start','update','uninstall','recover'];
function validDomain(name) {
  const labels = name.split('.');
  return name.length<=253 && labels.length>=2 && /^(?:[a-z]{2,63}|xn--[a-z0-9-]+)$/.test(labels.at(-1)) &&
    labels.every(x=>/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(x));
}
function validate(action,user,host,port,domain) {
  if (!actions.includes(action)) throw Error('请选择 1 至 8。');
  if (!/^[a-z_][a-z0-9_-]{0,31}$/i.test(user)) throw Error('请输入 SSH 用户名，例如 ubuntu 或 root。');
  if (!validDomain(host) && require('node:net').isIP(host)!==4) throw Error('请使用服务器的公网 IPv4 或完整域名。');
  if (!/^[1-9][0-9]{0,4}$/.test(port) || Number(port)>65535) throw Error('SSH 端口应为 1 到 65535。');
  if (action==='install' && !validDomain(domain)) throw Error('请填写已解析到服务器的域名，不含 https:// 和端口。');
}
function sourceFile() {
  for(const folder of [__dirname,path.resolve(__dirname,'../dist')]){
    const file=path.join(folder,filename);
    if(fs.existsSync(file)){
      const bytes=fs.readFileSync(file);
      if(!bytes.toString().startsWith('#!/usr/bin/env bash\n') || bytes.includes('\r') || !bytes.includes('CODEX_RELAY_FILE_EOF')) throw Error('部署脚本格式异常，请重新完整解压发布包。');
      return {file,digest:createHash('sha256').update(bytes).digest('hex')};
    }
  }
  throw Error('缺少 '+filename+'。请完整解压发布包，源码用户先运行 node scripts/bundle-relay.js。');
}
function deploy({action,user,host,port,domain,source,run,local,report=console.log}){
  validate(action,user,host,port,domain);
  const id=randomBytes(16).toString('hex'), name='.codex-remote-'+id+'.sh',target=user+'@'+host;
  const remote='/tmp/codex-remote-'+id+'/relay-config.json';
  const flags=['-o','StrictHostKeyChecking=ask','-o','ForwardAgent=no','-o','ClearAllForwardings=yes','-o','ConnectTimeout=15'];
  const ssh=command=>run('ssh',['-t','-p',port,...flags,target,command]);
  const scp=(from,to)=>run('scp',['-P',port,...flags,from,to]);
  const copy=action==='install'||action==='export';
  const admin=(user==='root'?'':'sudo ')+'bash '+name+' ';
  const destination=path.resolve(local,'CodexRemote','relay-import',id,'relay-config.json');
  const verify='printf '+"'%s  %s\\n' "+source.digest+' '+name+' | sha256sum --check --status -';
  if(!/^[a-f0-9]{64}$/.test(source.digest))throw Error('无法校验部署脚本。');
  const commands=[verify];
  if(action!=='export')commands.push(admin+action+(action==='install'?' '+domain:''));
  if(copy)commands.push(admin+'export '+id);
  let uploaded=false,verified=false;
  try{
    report('正在上传并校验部署脚本。首次连接请向服务器提供商核对 SSH 主机指纹。');
    scp(source.file,target+':'+name);uploaded=true;
    report('请按 SSH 和 sudo 的提示输入密码。输入时屏幕不显示字符。');
    ssh(commands.join(' && '));
    if(!copy)return '';
    fs.mkdirSync(path.dirname(destination),{recursive:true,mode:0o700});
    scp(target+':'+remote,destination);
    try {
      if(fs.statSync(destination).size>4096)throw Error();
      const data=JSON.parse(fs.readFileSync(destination,'utf8'));
      const url=new URL(data.url);
      if(data.version!==1||url.protocol!=='https:'||url.origin!==data.url||!validDomain(url.hostname)||
         (domain && url.hostname!==domain)||!/^[0-9a-f]{64}$/.test(data.secret))throw Error();
      verified=true;
    }catch{throw Error('下载的配置校验失败，请检查服务器，再选择「重新下载配置」。');}
    return destination;
  } finally {
    if(uploaded){
      // Use fixed commands so cleanup never executes an unverified upload.
      const clean='if [ -d /tmp/codex-remote-'+id+' ] && [ ! -L /tmp/codex-remote-'+id+' ]; then rm -f -- '+remote+' && rmdir -- /tmp/codex-remote-'+id+' || exit 1; fi; rm -f -- '+name;
      try {ssh(clean);}catch{report('临时副本清理未确认。请用同一登录用户清理服务器上的 '+remote+' 和主目录中的 '+name+'。');}
    }
    if(copy && !verified && fs.existsSync(destination))fs.unlinkSync(destination);
  }
}
function command(tool,args){
  const result=spawnSync(tool+'.exe',args,{stdio:'inherit',shell:false});
  if(result.error?.code==='ENOENT')throw Error('请先安装 Windows 可选功能中的 OpenSSH 客户端。');
  if(result.error||result.status!==0)throw Error('操作未完成。请检查域名解析、SSH 登录、sudo 权限及 80、443 端口。已装好时可选 2 查看状态，选 3 重新下载配置。');
}
async function main(){
  const source=sourceFile();
  if(process.argv.includes('--check')){console.log('就绪 · 单文件中继安装包 '+source.digest+' · 未连接服务器');return;}
  if(process.platform!=='win32' || !process.env.LOCALAPPDATA)throw Error('请在 Windows 上运行，Linux 可直接使用 .sh 脚本。');
  const reader=readline.createInterface({input:process.stdin,output:process.stdout});
  const ask=async(text,def='')=>(await reader.question(text+' ')).trim()||def;
  let settings;
  try{
    console.log('\nCodex 远程 · 自建中继助手\n仅适用于你能管理的专用 Linux 服务器。无需输入模型密钥。\n先将域名解析到公网 IPv4，开放 TCP 80、443，确认没有其他网站占用。\n详细图文说明见同目录的「中继部署教程.html」或电脑配对页。\n');
    console.log('1 安装并下载配置    2 检查状态    3 重新下载配置\n4 暂停服务          5 恢复服务    6 更新服务    7 卸载（保留配置）\n8 恢复意外中断的更新');
    const action=actions[Number(await ask('选择操作，回车默认 1','1'))-1];
    if(!action)throw Error('请选择 1 至 8。');
    if(action==='install')console.log('\n下面的四项从服务器和域名控制台查看，不能填电脑的局域网地址或模型中转地址。');
    const host=(await ask('服务器公网 IPv4 或 SSH 域名')).toLowerCase();
    const port=await ask('SSH 端口，回车默认 22','22');
    const user=await ask('SSH 登录用户名，例如 ubuntu 或 root');
    const domain=action==='install'?(await ask('已经指向服务器的中继域名，例如 relay.example.org')).toLowerCase():'';
    validate(action,user,host,port,domain);
    console.log('\n服务器 '+user+'@'+host+'（端口 '+port+'）'+(domain?'  中继域名 '+domain:''));
    if(action==='install')console.log('将使用 Docker 启动专用中继和 Caddy，占用 TCP 80、443。缺少系统组件时会在服务器再次提示。\nv1.10.0 默认端到端加密，服务器可见地址与流量信息。旧协议未端到端加密。请核对域名。');
    if(action==='recover'||action==='update'||action==='stop'||action==='uninstall')console.log('执行期间，依赖中继的设备会断开连接。');
    if((await ask('核对无误输入 yes 继续，其他输入退出'))!=='yes')return console.log('已取消，未连接服务器。');
    settings={action,user,host,port,domain,source,run:command,local:process.env.LOCALAPPDATA};
  }finally{reader.close();}
  const result=deploy(settings);
  if(result){
    console.log('\n已下载并校验私密配置。请勿发给别人。\n'+result+'\n在电脑配对页展开「自建服务器中继」，点「导入配置并连接」。');
    console.log('电脑显示「中继已连接」后，点「生成含中继的连接码」。手机扫码核对域名，允许中继，再选「仅中继」检查。');
    spawnSync('explorer.exe',[path.dirname(result)],{windowsHide:false});
  }else console.log('操作完成。');
}
module.exports={validDomain,validate,sourceFile,deploy};
if(require.main===module)main().catch(e=>{console.error('操作失败 · '+e.message);process.exitCode=1;});
