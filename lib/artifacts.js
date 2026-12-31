'use strict';
const {createHash}=require('node:crypto');
// Live arrays may be reordered. A pending preview must never follow an index into another file or turn.
function liveId(turnId,file){
  return createHash('sha256').update(JSON.stringify([turnId,file.path,file.mtimeMs,file.size])).digest('hex').slice(0,32);
}
// The array position is part of the v1 download URL. Never sort or filter a stored turn to group cards.
function replies(items) {
  const byTurn=new Map();
  for(const item of items) {
    if(item.kind!=='assistant' || !item.turnId || !item.id)continue;
    let row=byTurn.get(item.turnId);
    if(!row)byTurn.set(item.turnId,row={ids:[],finals:[]});
    row.ids.push(item.id);
    if(item.phase==='final_answer')row.finals.push(item.id);
  }
  return byTurn;
}
function bind(files,turnId,index,anchors,live=false) {
  const {ids=[],finals=[]}=index.get(turnId)||{};
  return files.map((file,idx)=>{
    if(!file)return null;
    const mark=anchors?.get(file.path);
    // Prefer a recorded owner. Do not reassign an explicit but missing message after a rollback.
    let owner=file.assistantMessageId || mark?.owner || ids[mark?.after] || '';
    if(!owner && !live)owner=finals.length===1?finals[0]:ids.length===1?ids[0]:'';
    return {...file,turnId,idx,assistantMessageId:owner,...(live?{liveId:liveId(turnId,file)}:{})};
  });
}
function snapshot(t) {
  const index=replies(t.items), filesByTurn=Object.create(null);
  for(const [turn,files] of Object.entries(t.filesByTurn)) {
    if(Array.isArray(files))filesByTurn[turn]=bind(files,turn,index);
  }
  const liveFiles=(t.busy || t.externalBusy) && t.turnId ? bind(t.liveFiles,t.turnId,index,t.anchors,true) : [];
  return {filesByTurn,liveFiles};
}
// A cumulative diff can repeat older paths. Remember the first observation until the file changes again.
function observe(t,files,owner) {
  const after=replies(t.items).get(t.turnId)?.ids.length||0;
  for(const f of files) {
    const previous=t.anchors.get(f.path);
    // A cumulative diff's owner only applies to the newly changed paths.
    if(!previous || previous.size!==f.size || previous.mtimeMs!==f.mtimeMs)
      t.anchors.set(f.path,{after,owner,size:f.size,mtimeMs:f.mtimeMs});
    else if(owner && !previous.owner && previous.after===after)previous.owner=owner;
  }
}
// Persisted desktop fileChange entries carry ordering even when no mobile turn/diff event was seen.
function changes(turn,result=new Map(),after=0) {
  for(const item of turn.items || []) {
    if(item.type==='agentMessage' && item.id)after++;
    if(item.type!=='fileChange' || item.status!=='completed' || !Array.isArray(item.changes))continue;
    for(const file of item.changes) {
      if(!file || typeof file.path!=='string')continue;
      const kind=file.kind?.type || file.kind;
      const name=file.kind?.move_path || file.kind?.movePath || file.path;
      if(name!==file.path || kind==='delete')result.delete(file.path);
      if(kind!=='delete' && typeof name==='string' && (result.size<80 || result.has(name)))
        result.set(name,{after,owner:file.assistantMessageId || item.assistantMessageId,change:kind==='add'?'new':'modified'});
    }
  }
  return result;
}
module.exports={replies,bind,snapshot,observe,changes,liveId};
