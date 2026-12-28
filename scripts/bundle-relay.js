'use strict';
// Reproducible standalone Linux installer: embed only reviewed text files in quoted here-documents.
const fs=require('node:fs'), path=require('node:path');
const root=path.resolve(__dirname,'..');
require('./check-license.cjs')(root);
const read=name=>fs.readFileSync(path.join(root,name),'utf8').replace(/\r\n/g,'\n').trimEnd()+'\n';
const sources=['relay/package.json','relay/package-lock.json','relay/server.js','relay/Dockerfile','relay/Caddyfile','shared/relay-protocol.js','LICENSE','licenses/v1.8.0-MIT.txt'];
// Use a fixed list rather than copying the install tree, which might contain local additions.
const ws=['index.js','package.json','LICENSE',...['buffer-util','constants','event-target','extension','limiter','permessage-deflate','receiver','sender','stream','subprotocol','validation','websocket-server','websocket'].map(name=>'lib/'+name+'.js')];
const hash=require('node:crypto').createHash('sha256');
for(const name of ws)hash.update(name).update(Buffer.from([0])).update(read('node_modules/ws/'+name));
if(hash.digest('hex')!=='361b108e72f354fe24cfd92880df6907917e199b3ffe37aba88a232c617792e0')throw Error('Unexpected ws files. Run npm ci --ignore-scripts in a clean checkout.');
const parts=[...sources,...ws.map(name=>'relay/vendor/ws/'+name)].map(file=>{
  const body=read(file.replace(/^relay\/vendor\/ws\//,'node_modules/ws/')); if (body.includes('CODEX_RELAY_FILE_EOF')) throw Error('Delimiter collision');
  return 'cat > "$stage/'+file+'" <<\'CODEX_RELAY_FILE_EOF\'\n'+body+'CODEX_RELAY_FILE_EOF\n';
});
const script=read('scripts/deploy-relay.sh');
const output=script.replace(/^# BEGIN SOURCES\n[\s\S]*?^# END SOURCES$/m,()=>'mkdir -p \"$stage/relay/vendor/ws/lib\" \"$stage/licenses\"\n'+parts.join(''));
if(output===script)throw Error('Source block not found');
const version=JSON.parse(read('relay/package.json')).version;
const folder=path.join(root,'dist');fs.mkdirSync(folder,{recursive:true});
const result=path.join(folder,'CodexRemote-Relay-v'+version+'.sh');fs.writeFileSync(result,output,{mode:0o755});console.log(result);
const {renderGuide}=require('../desktop/connection/relay-guide');
const guide=path.join(folder,'中继部署教程.html');
fs.writeFileSync(guide,renderGuide({offline:true}),'utf8');console.log(guide);
