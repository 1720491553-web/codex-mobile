package com.xiaoyu.codexmobile;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.TextView;
import android.view.Gravity;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.Arrays;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Disposable LDPlayer transport fixture. No desktop user state and no task submission. */
public class MainActivity extends Activity {
    private TextView view;
    private static final String TEST="http://127.0.0.1:LAB_PORT";
    private volatile String step="startup";
    private void show(String message) {step=message;runOnUiThread(()->view.setText(message));}
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);view=new TextView(this);view.setTextSize(19);view.setGravity(Gravity.CENTER);setContentView(view);
        new Thread(this::runChecks).start();
    }
    private JSONObject fixture(String endpoint,JSONObject data)throws Exception {
        try(RemoteResponse r=HttpTransport.call(null,TEST,"/api/fixture/"+endpoint,data==null?null:PairingCode.utf8(data.toString()),3000,9000,"","","",null)){
            if(r.status!=200)throw new IOException("fixture");return r.json(32768);
        }
    }
    private JSONObject get(RemoteTransport t,String path,JSONObject data)throws Exception{
        try(RemoteResponse r=t.open(path,data==null?null:PairingCode.utf8(data.toString()),15000)){
            if(r.status!=200)throw new IOException("response");return r.json(4000000);
        }
    }
    private static void require(boolean value){if(!value)throw new IllegalStateException();}
    private void routing(DeviceProfile profile,byte[] bytes)throws Exception {
        android.content.SharedPreferences prefs=getSharedPreferences("lab",MODE_PRIVATE);
        prefs.edit().clear().apply();
        final java.util.concurrent.atomic.AtomicInteger changes=new java.util.concurrent.atomic.AtomicInteger();
        try(ConnectionManager cm=new ConnectionManager(this,prefs,profile,changes::incrementAndGet)){
            show("Automatic LAN");require(!cm.relayAllowed() && cm.route() instanceof LanTransport);
            require(ConnectionManager.backoff(0)==350 && ConnectionManager.backoff(4)==5600 && ConnectionManager.backoff(8)==15000);
            show("Only P2P");prefs.edit().putString("mode","p2p_only").apply();cm.reset(true);
            require(cm.route() instanceof WebRtcTransport);require(get(cm.route(),"/api/connection",null).getBoolean("ok"));
            show("Only LAN");prefs.edit().putString("mode","lan_only").apply();cm.reset(true);require(cm.route() instanceof LanTransport);
            show("No automatic retry");prefs.edit().putBoolean("autoReconnect",false).apply();cm.streamFailed(cm.route());require(cm.paused());
            try{cm.route();throw new IllegalStateException();}catch(IOException expected){}
            cm.reset(true);require(!cm.paused() && cm.route() instanceof LanTransport);
            prefs.edit().putBoolean("autoReconnect",true).putString("mode","relay_only").apply();cm.reset(true);
            try{cm.route();throw new IllegalStateException();}catch(IOException expected){}
            if(profile.relay.isEmpty())return;
            show("HTTPS opt in");prefs.edit().putBoolean("relayAllowed",true).apply();cm.reset(true);
            require(cm.route() instanceof RelayTransport);
            String cursor=get(cm.route(),"/api/state",null).getString("cursor");
            show("HTTPS upload");get(cm.route(),"/api/upload",new JSONObject().put("name","mobile.bin").put("dataBase64",java.util.Base64.getEncoder().encodeToString(bytes)));
            JSONArray entries=get(cm.route(),"/api/library?refresh=1",null).getJSONArray("items");String key="";
            for(int i=0;i<entries.length();i++)if("mobile.bin".equals(entries.getJSONObject(i).optString("name")))key=entries.getJSONObject(i).getString("key");
            show("HTTPS download");require(!key.isEmpty());ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(RemoteResponse r=cm.open("/api/library/file?key="+java.net.URLEncoder.encode(key,"UTF-8")+"&dl=1",null,15000)){
                byte[] buf=new byte[12007];int n;while((n=r.stream.read(buf))!=-1)out.write(buf,0,n);
            }
            require(Arrays.equals(out.toByteArray(),bytes));
            show("HTTPS SSE replay");get(cm.route(),"/api/settings",new JSONObject().put("threadId","alpha").put("effort","medium"));
            try(RemoteResponse stream=cm.open("/api/events?after="+cursor+"&threadId=alpha",null,10000)){
                BufferedReader in=new BufferedReader(new InputStreamReader(stream.stream,StandardCharsets.UTF_8));String line;int count=0;
                while((line=in.readLine())!=null&&!line.equals("event: resumed"))if(line.equals("event: settings"))count++;
                show("HTTPS SSE replay HTTP "+stream.status+" settings "+count+" resumed "+(line==null?0:1));
                require(line!=null && count==1);
            }
            show("Disconnect relay");fixture("unplug",null);cm.reset(true);
            try{cm.route();throw new IllegalStateException();}catch(IOException expected){}
            show("Restore relay");fixture("restore",null);cm.reset(true);require(cm.route() instanceof RelayTransport);
            prefs.edit().putString("mode","auto").apply();cm.reset(true);require(cm.route() instanceof LanTransport);
            require(changes.get()>=6);
        }
        if(!profile.relay.isEmpty()){
            DeviceProfile noLan=new DeviceProfile("","",profile.relay,profile.access,profile.hash,false,null);
            show("Automatic relay fallback");fixture("unavailable",null);
            try(ConnectionManager cm=new ConnectionManager(this,prefs,noLan,()->{})){
                require(cm.route() instanceof RelayTransport);
                require(get(cm.route(),"/api/connection",null).getBoolean("ok"));
                prefs.edit().putString("mode","p2p_only").apply();cm.reset(true);
                try{cm.route();throw new IllegalStateException();}catch(IOException expected){}
            }
            require(fixture("offers",null).getBoolean("started"));
            prefs.edit().putString("mode","auto").apply();
            show("Cancel in-flight relay negotiation");fixture("slow",null);
            try(ConnectionManager cm=new ConnectionManager(this,prefs,noLan,()->{})){
                java.util.concurrent.FutureTask<Boolean> attempt=new java.util.concurrent.FutureTask<>(()->{
                    try{cm.route();return false;}catch(IOException expected){return true;}
                });
                new Thread(attempt).start();
                int wait=0;
                while(!fixture("offers",null).getBoolean("started") && wait++<65)Thread.sleep(35);
                require(wait<=65);
                prefs.edit().putBoolean("relayAllowed",false).apply();cm.reset(true);
                require(attempt.get(8,java.util.concurrent.TimeUnit.SECONDS));
                require(!cm.relayAllowed());
                try{cm.route();throw new IllegalStateException();}catch(IOException expected){}
            }
            show("P2P via HTTPS signaling");fixture("ok",null);prefs.edit().putBoolean("relayAllowed",true).apply();
            try(ConnectionManager cm=new ConnectionManager(this,prefs,noLan,()->{})){
                require(cm.route() instanceof WebRtcTransport);require(get(cm.route(),"/api/connection",null).optBoolean("ok"));
            }
        }
    }
    private void runChecks(){
        WebRtcTransport rtc=null,again=null;LanTransport lan=null;
        try {
            show("LAN claim"); PairingCode offer=PairingCode.parse(fixture("lan",null).getString("code"));
            DeviceProfile profile=HttpTransport.pair(offer,null,false);
            lan=new LanTransport(DeviceProfile.parse(profile.encode()),null);lan.verify();
            require(get(lan,"/api/connection",null).optBoolean("ok"));
            show("Native WebRTC offer");PairingCode peer=PairingCode.parse(fixture("p2p",null).getString("code"));
            require(peer.stun.isEmpty());rtc=new WebRtcTransport();
            show("Native WebRTC prepare");String answer=rtc.prepare(this,peer,null,SystemClock.elapsedRealtime()+10000);
            show("Native WebRTC return");fixture("answer",new JSONObject().put("code",answer));
            show("ICE and DataChannel");DeviceProfile paired=rtc.awaitPair(16000);
            show("Peer state");require("alpha".equals(get(rtc,"/api/state",null).getJSONObject("state").getString("currentThreadId")));
            show("Peer SSE");
            try(RemoteResponse s=rtc.open("/api/events",null,10000)){
                BufferedReader in=new BufferedReader(new InputStreamReader(s.stream,StandardCharsets.UTF_8));String line;
                while((line=in.readLine())!=null&&!line.equals("event: init")){}require(line!=null);
            }
            show("Peer upload");byte[] payload=new byte[620000];for(int i=0;i<payload.length;i++)payload[i]=(byte)(i*3);
            require(get(rtc,"/api/upload",new JSONObject().put("name","sample.bin").put("dataBase64",java.util.Base64.getEncoder().encodeToString(payload))).has("path"));
            show("Peer download");JSONArray items=get(rtc,"/api/library?refresh=1",null).getJSONArray("items");String key="";
            for(int i=0;i<items.length();i++)if("sample.bin".equals(items.getJSONObject(i).optString("name")))key=items.getJSONObject(i).getString("key");
            require(!key.isEmpty());ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(RemoteResponse f=rtc.open("/api/library/file?key="+java.net.URLEncoder.encode(key,"UTF-8")+"&dl=1",null,16000)){
                byte[] chunk=new byte[7777];int n;while((n=f.stream.read(chunk))>=0)out.write(chunk,0,n);
            }
            require(Arrays.equals(out.toByteArray(),payload));
            show("Peer preferences");get(rtc,"/api/settings",new JSONObject().put("threadId","alpha").put("effort","low"));
            require("low".equals(get(lan,"/api/state",null).getJSONObject("state").getString("effort")));
            String candidates=rtc.candidates();rtc.close();
            show("Signed renegotiation");again=new WebRtcTransport();
            PairingCode next=lan.offer(false,7000);String response=again.prepare(this,next,profile,SystemClock.elapsedRealtime()+9000);
            lan.answer(response,5000);require(again.awaitPair(15000).id().equals(profile.id()));
            require(get(again,"/api/connection",null).optBoolean("ok"));
            again.close();
            boolean https=fixture("tls",null).getBoolean("enabled");
            if(https){show("HTTPS pairing");profile=HttpTransport.pair(PairingCode.parse(fixture("relay",null).getString("code")),null,true);}
            if(https){
                require(!profile.legacyRelay);
                JSONObject saved=new JSONObject(profile.encode());saved.remove("relayVersion");
                require(!DeviceProfile.parse(saved.toString()).legacyRelay);
                for(Object version:new Object[]{2,0.5,"0",JSONObject.NULL}){
                    saved.put("relayVersion",version);require(DeviceProfile.parse(saved.toString())==null);
                }
            }
            routing(profile,payload);
            if(https){
                show("Require E2E before compatibility opt-in");
                PairingCode compat=PairingCode.parse(fixture("compat",null).getString("code"));
                require(compat.legacyRelay);
                try(RelayTransport sealed=new RelayTransport(profile,null)){
                    try{sealed.verify();throw new IllegalStateException();}catch(IOException expected){}
                }
                show("Explicit legacy approval");
                DeviceProfile legacy=HttpTransport.pair(compat,null,true);
                require(legacy.legacyRelay);
                try(RelayTransport client=new RelayTransport(DeviceProfile.parse(legacy.encode()),null)){
                    require(client.label().contains("未端到端加密"));client.verify();
                    require(get(client,"/api/connection",null).optBoolean("ok"));
                }
            }
            show("PASS · LAN + WebRTC · SSE · 620000 B · reconnect\n"+candidates+(https?"\nE2E + legacy · routing · SSE resume · files\nAuto fallback · revoke during setup":""));
            fixture("result",new JSONObject().put("ok",true).put("step",step));
        } catch(Throwable error){
            String name=error.getClass().getSimpleName();String stage=step;
            String location="";for(StackTraceElement f:error.getStackTrace())if(f.getClassName().startsWith("com.xiaoyu")){location=f.getFileName()+"#"+f.getLineNumber();break;}
            show("FAIL "+stage+" "+name+" "+location);
            try{fixture("result",new JSONObject().put("ok",false).put("step",step));}catch(Exception ignored){}
        }finally{if(rtc!=null)rtc.close();if(again!=null)again.close();if(lan!=null)lan.close();}
    }
}
