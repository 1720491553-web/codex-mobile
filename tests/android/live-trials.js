'use strict';
// Host timestamps both ends. Results include a UI draw and the return trip back to the host, no clock sync.
const {performance}=require('node:perf_hooks');
function liveTrials(f,transport,finish,history){
  if(!['lan','p2p','relay'].includes(transport))throw Error('Unknown lab transport');
  const th=f.thread('alpha');
  const old=th.turns[0];old.items=Array.from({length:1000},(_,i)=>({type:'userMessage',id:'old'+i,content:[{type:'text',text:'历史样例 '+i}]}));
  old.items.push({type:'agentMessage',id:'seed',text:'准备测试'});
  if(history)history.install(f);else f.updates.set('alpha',th);
  const live={id:'fixture-desktop',status:'inProgress',items:[{type:'agentMessage',id:'desktop-live',text:'电脑进度 '}]};
  let expected=0, before=0;const samples=[];
  const labels={lan:'局域网直连',p2p:'WebRTC 直连',relay:'HTTPS 中继'};
  const push=(type,obj)=>f.notify(type,{threadId:'alpha',turnId:'fixture-mobile',...obj});
  const advance=k=>{
    before=performance.now();
    if(history && k<=9)return history.advance(k);
    if(k===1)th.turns.push(live);
    if(k<=8)live.items[0].text+=k;
    else if(k===9)live.status='completed';
    else if(k<=18){
      if(k===10)push('turn/started',{turn:{id:'fixture-mobile'}});
      push('item/agentMessage/delta',{itemId:'mobile-live',delta:(k===10?'手机进度 ':'')+(k-9)});
    }else push('turn/completed',{turn:{id:'fixture-mobile',status:'completed'}});
  };
  return data=>{
    const k=data.index;
    if(k!==expected || data.via!==labels[transport] || data.window>64)return finish({ok:false,step:'wrong route, draw order or history size'});
    if(k){
      const elapsed=Math.ceil(performance.now()-before);samples.push(elapsed);
      console.log(transport,'draw',k,k<=9?'desktop':k===15?'stall':k>=16&&k<19?'overlap':'mobile',elapsed,'ms');
    }
    if(k===19){
      const max=values=>Math.max(...values);
      return finish({ok:max(samples)<1000,step:'Draws '+samples.length+' | desktop max '+max(samples.slice(0,9))+' ms | mobile max '+max(samples.slice(9,14))+' ms | stalled SSE '+samples[14]+' ms | all max '+max(samples)+' ms'});
    }
    expected++;
    // Pause once after recovery so delayed frames overlap before the last two fresh tokens.
    setTimeout(()=>advance(k+1),k===16?1400:k===0?450:55);
  };
}
module.exports={liveTrials};
