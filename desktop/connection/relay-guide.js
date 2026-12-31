'use strict';
// Render the same small, local Markdown subset in the management page and the standalone offline guide.
const fs=require('node:fs');
const path=require('node:path');
const root=path.join(__dirname,'../..');
const esc=s=>s.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const slugs=new Map([['第一步','prepare'],['第二步','install'],['方式 A','windows'],['方式 B','linux'],['第三步','external'],['第四步','pc'],['第五步','phone'],['日常管理','manage'],['常见问题','help']]);
const style=`
:root{color-scheme:light dark;--bg:#fff;--ink:#1d2322;--dim:#5a6664;--line:#e0e8e5;--muted:#f4f7f6;--action:#006851;--pale:#e5f4ee}
@media(prefers-color-scheme:dark){:root{--bg:#161817;--ink:#f1f4f3;--dim:#b2bfbb;--line:#394540;--muted:#242b28;--action:#8be1c1;--pale:#1c3c32}}
*{box-sizing:border-box}html{scroll-padding-top:20px}body{margin:auto;max-width:890px;padding:24px clamp(16px,4vw,48px) 64px;background:var(--bg);color:var(--ink);font:16px/1.8 system-ui,'Microsoft YaHei',sans-serif;overflow-wrap:anywhere}
header,footer{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:8px 0 18px;color:var(--dim);font-size:14px;border-bottom:1px solid var(--line)}header b{color:var(--action);font-weight:700}h1,h2,h3{line-height:1.4;letter-spacing:-.02em}h1{font-size:clamp(25px,4vw,34px);margin:28px 0 16px}h2{font-size:23px;margin:40px 0 20px;padding-top:22px;border-top:1px solid var(--line)}h3{font-size:19px;color:var(--action);margin:28px 0 12px}p,ul,ol{margin:16px 0}li+li{margin-top:12px}li::marker{color:var(--action);font-weight:bold}ol,ul{padding-left:1.65em}
a{color:var(--action);text-underline-offset:3px}nav{display:flex;flex-wrap:wrap;gap:8px;margin:18px 0 24px}nav a{background:var(--pale);border-radius:24px;font-size:14px;font-weight:600;text-decoration:none;padding:7px 13px}a:hover{text-decoration:underline}a:focus-visible{outline:3px solid var(--action);outline-offset:3px}pre,code{font:normal .9em/1.7 Consolas,monospace;background:var(--muted);border-radius:5px;padding:.14em .32em;white-space:pre-wrap;overflow-wrap:anywhere}pre{border:1px solid var(--line);border-radius:12px;padding:12px 16px;margin:14px 0}pre code{padding:0;display:block;user-select:all;background:none;font-size:1em}pre code+code{margin-top:8px;border-top:1px solid var(--line);padding-top:8px}small{display:block;color:var(--dim);font:600 12px/1.5 system-ui;margin:0 0 8px}figure{margin:24px 0}img{max-width:100%;height:auto;border-radius:14px;display:block;margin:auto;border:1px solid var(--line)}figcaption{font-size:13px;text-align:center;color:var(--dim);margin-top:8px}footer{border-top:1px solid var(--line);border-bottom:none;margin-top:40px;padding-top:22px}
@media print{nav,header,footer{display:none}pre,figure,li{break-inside:avoid}h1,h2,h3{break-after:avoid}body{font-size:12pt}}
`;
function renderGuide({offline=false,admin=false}={}){
  const html=[];
  const link=admin?'/relay-guide':'/pair';
  const back=offline?'图文说明 · 本机离线阅读':('<a href="'+link+'">'+(admin?'返回部署教程':'返回配对页')+'</a>');
  html.push('<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="no-referrer"><title>自建中继'+(admin?'管理员手册':'部署教程')+' · Codex 远程</title><style>'+style+'</style></head><body id="top"><header><b>Codex 远程 · 1.10.0</b>'+back+'</header><main>');
  const inline=line=>esc(line).replace(/`([^`\n]+)`/g,'<code>$1</code>').replace(/\*\*([^*]+)\*\*/g,'<strong>$1</strong>')
    .replace('[管理员恢复说明](../relay/README.md)','<a href="'+(offline?'#admin':'/relay-admin')+'">管理员恢复说明</a>')
    .replace('[中文部署教程](../docs/relay.md)','<a href="'+(offline?'#top':'/relay-guide')+'">中文部署教程</a>');
  function page(file){
    let list='',inCode=false;
    const end=()=>{if(list)html.push('</'+list+'>');list='';};
    for(const line of fs.readFileSync(path.join(root,file),'utf8').split(/\r?\n/)){
      if(/^```/.test(line)){
        end();inCode=!inCode;html.push(inCode?'<pre><small>'+(line.includes('powershell')?'Windows · PowerShell':'Linux · Bash')+'</small>':'</pre>');continue;
      }
      if(inCode){html.push('<code>'+esc(line)+'</code>');continue;}
      const item=/^(\d+\. |\- )(.*)$/.exec(line);
      if(item){const kind=item[1]==='- '?'ul':'ol';if(list!==kind){end();list=kind;html.push('<'+kind+'>');}html.push('<li>'+inline(item[2])+'</li>');continue;}
      end();if(!line.trim())continue;
      const heading=/^(#{1,3}) (.+)$/.exec(line);
      if(heading){
        const n=heading[1].length, title=heading[2];let id='';
        for(const [prefix,slug] of slugs)if(title.startsWith(prefix))id=' id="'+slug+'"';
        html.push('<h'+n+id+'>'+esc(title)+'</h'+n+'>');
        if(n===1 && file==='docs/relay.md')html.push('<nav aria-label="快速跳转">'+[['prepare','准备资料'],['windows','Windows 双击部署'],['linux','Linux 命令'],['pc','电脑导入'],['phone','手机验证'],['manage','暂停与卸载'],['help','常见问题']].map(([id,text])=>'<a href="#'+id+'">'+text+'</a>').join('')+'</nav>');
        continue;
      }
      const image=/^!\[([^\]]*)\]\(images\/(relay-(?:steps|desktop|phone)\.png)\)$/.exec(line);
      if(image){
        const src=offline?'data:image/png;base64,'+fs.readFileSync(path.join(root,'docs/images',image[2])).toString('base64'):'/docs/images/'+image[2];
        html.push('<figure><img alt="'+esc(image[1])+'" src="'+src+'"><figcaption>'+esc(image[1])+'</figcaption></figure>');continue;
      }
      html.push('<p>'+inline(line)+'</p>');
    }
    end();if(inCode)throw Error('Unclosed code fence');
  }
  page(admin?'relay/README.md':'docs/relay.md');
  if(offline && !admin){html.push('<section id="admin">');page('relay/README.md');html.push('</section>');}
  html.push('</main><footer>私密配置请保存在自己的电脑上<a href="#top">回到顶部 ↑</a></footer></body></html>');
  return html.join('\n');
}
module.exports={renderGuide};
