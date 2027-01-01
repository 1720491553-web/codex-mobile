package com.xiaoyu.codexmobile;

import android.net.Network;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONObject;

/** Bind validation and requests to the same Android network. Never follow an authenticated redirect. */
abstract class HttpTransport implements RemoteTransport {
    final DeviceProfile profile;
    final String origin;
    final Network network;
    final boolean relay;
    final int timeout;
    // Mark invalid immediately. Physical disconnects can block and must run off Android's UI thread.
    static final class Requests {
        final Set<HttpURLConnection> calls=ConcurrentHashMap.newKeySet();
        volatile boolean closed;
        void add(HttpURLConnection c) throws IOException {
            calls.add(c);
            if(closed){calls.remove(c);c.disconnect();throw new IOException("连接已切换");}
        }
        void remove(HttpURLConnection c){calls.remove(c);}
    }
    private final Requests live=new Requests();
    HttpTransport(DeviceProfile profile,Network network,boolean relay) {
        this.profile=profile;this.network=network;this.relay=relay; origin=relay?profile.relay:profile.lan;timeout=relay?10000:2000;
    }
    static RemoteResponse call(Network network,String origin,String path,byte[] body,int connect,int read,String proof,String access,String legacy,Requests live) throws IOException {
        if (origin.isEmpty() || !path.startsWith("/api/") || path.indexOf('\\')>=0 || path.indexOf('#')>=0 || path.matches(".*[?&]t=.*")) throw new IOException("请求地址无效");
        URL url=new URL(origin+path);
        HttpURLConnection conn=(HttpURLConnection)(network==null?url.openConnection(Proxy.NO_PROXY):network.openConnection(url,Proxy.NO_PROXY));
        if(live!=null)live.add(conn);
        Runnable close=()->{ if(live!=null)live.remove(conn);conn.disconnect(); };
        try {
            conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);conn.setConnectTimeout(connect);conn.setReadTimeout(read);
            conn.setRequestProperty("Accept-Encoding","identity");
            conn.setRequestProperty("Accept",path.startsWith("/api/events")?"text/event-stream":"*/*");
            conn.setRequestProperty("Cache-Control","no-cache");
            if(proof!=null&&!proof.isEmpty())conn.setRequestProperty("X-Codex-Device",proof);
            if(access!=null&&!access.isEmpty())conn.setRequestProperty("X-Codex-Relay",access);
            if(legacy!=null&&!legacy.isEmpty())conn.setRequestProperty("X-Token",legacy);
            if(body!=null){
                conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(body.length);
                conn.setRequestProperty("Content-Type","application/json; charset=utf-8");
                try(OutputStream out=conn.getOutputStream()){out.write(body);}
            }
            int status=conn.getResponseCode();
            if(status<200 || status>=300 && status<400) throw new IOException("电脑地址发生变化，请核对后重新配对");
            InputStream in=status>=400?conn.getErrorStream():conn.getInputStream();
            if(in==null)in=new ByteArrayInputStream(new byte[0]);
            return new RemoteResponse(status,conn.getContentType(),conn.getContentLengthLong(),in,close);
        } catch(IOException|RuntimeException e){close.run();throw e;}
    }
    private static HttpURLConnection outer(Network network,String origin,String route,String access,int connect,int read,Requests live) throws IOException {
        if(!PairingCode.httpsOrigin(origin) || !access.matches("[a-f0-9]{64}"))throw new IOException("中继配置无效，请重新配对");
        URL url=new URL(origin+route);
        HttpURLConnection conn=(HttpURLConnection)(network==null?url.openConnection(Proxy.NO_PROXY):network.openConnection(url,Proxy.NO_PROXY));
        if(live!=null)live.add(conn);
        conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);conn.setConnectTimeout(connect);conn.setReadTimeout(read);
        conn.setRequestProperty("Accept-Encoding","identity");conn.setRequestProperty("Cache-Control","no-store");
        conn.setRequestProperty("User-Agent","CodexRemote/CRE1");
        conn.setRequestProperty("Accept",RelayEnvelope.TYPE);conn.setRequestProperty("X-Codex-Relay",access);
        return conn;
    }
    private static void checkOuter(HttpURLConnection c) throws IOException {
        if(c.getResponseCode()!=200 || !RelayEnvelope.TYPE.equals(c.getContentType()))
            throw new IOException("中继端到端连接失败，请更新服务器、电脑和手机并核对配对。未降级");
    }
    private static byte[] session(Network net,String origin,String access,int timeout,Requests live) throws IOException {
        HttpURLConnection c=outer(net,origin,RelayEnvelope.ROUTE+"/session",access,timeout,timeout,live);
        try {
            checkOuter(c);
            byte[] result=new byte[36];
            try(DataInputStream in=new DataInputStream(c.getInputStream())){
                in.readFully(result);if(in.read()!=-1)throw new IOException("中继协议不匹配");
            }
            return result;
        } finally {if(live!=null)live.remove(c);c.disconnect();}
    }
    private static RemoteResponse encrypted(Network net,String origin,String access,String key,byte[] epoch,String path,byte[] body,
                                            String proof,int timeout,int read,Requests live) throws IOException {
        RelayEnvelope envelope=new RelayEnvelope(key,epoch);
        HttpURLConnection c=outer(net,origin,RelayEnvelope.ROUTE,access,timeout,read,live);
        Runnable close=()->{if(live!=null)live.remove(c);c.disconnect();};
        try {
            JSONObject headers=new JSONObject().put("accept",path.startsWith("/api/events")?"text/event-stream":"*/*");
            if(!proof.isEmpty())headers.put("x-codex-device",proof);
            if(body!=null)headers.put("content-type","application/json; charset=utf-8");
            byte[] meta=PairingCode.utf8(new JSONObject().put("method",body==null?"GET":"POST").put("path",path)
                .put("headers",headers).put("length",body==null?0:body.length).put("time",System.currentTimeMillis()).toString());
            c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type",RelayEnvelope.TYPE);
            c.setFixedLengthStreamingMode(RelayEnvelope.size(meta,body));
            try(OutputStream out=c.getOutputStream()){envelope.seal(out,meta,body);}
            checkOuter(c);
            RelayEnvelope.Response stream=envelope.open(c.getInputStream());
            JSONObject result=new JSONObject(new String(stream.metadata,java.nio.charset.StandardCharsets.UTF_8));
            int status=result.getInt("status");long length=result.getLong("length");stream.expect(length);
            if(status<200 || status>599 || (status>=300 && status<400))throw new IOException("电脑返回的状态无效");
            return new RemoteResponse(status,result.getString("type"),length,stream,close);
        } catch(IOException e){close.run();throw e;}
        catch(Exception e){close.run();throw new IOException("中继端到端验证失败");}
    }
    private volatile byte[] epoch;
    private RemoteResponse deviceCall(String path,byte[] body,int read,String proof) throws IOException {
        if(relay && profile.legacyRelay)throw new IOException("旧中继已停用，请重新配对");
        if(!relay){
            return call(network,origin,path,body,timeout,read,proof,relay?profile.access:"",profile.legacy==null?"":profile.legacy.token,live);
        }
        byte[] current=epoch;
        if(current==null)epoch=current=session(network,origin,profile.access,timeout,live);
        try {return encrypted(network,origin,profile.access,profile.hash,current,path,body,proof,timeout,read,live);}
        catch(IOException e){epoch=null;throw e;} // A later call may renegotiate. Never resubmit a write here.
    }
    static DeviceProfile pair(PairingCode code, Network network, boolean useRelay) throws Exception {
        String nonce=PairingCode.nonce();
        byte[] claim=PairingCode.utf8(code.proof(nonce,"").toString());
        String origin=useRelay?code.relay:code.lan;
        if(useRelay && code.legacyRelay)throw new IOException("旧中继已停用，请重新配对");
        try(RemoteResponse res=useRelay ?
            encrypted(network,origin,code.access,code.secret,session(network,origin,code.access,10000,null),"/api/connect/claim",claim,"",10000,12000,null) :
            call(network,origin,"/api/connect/claim",claim,useRelay?10000:3500,12000,"",useRelay?code.access:"","",null)){
            if(res.status==410)throw new IOException("连接码已使用或过期，请在电脑重新生成");
            if(res.status!=200)throw new IOException("电脑未接受配对，请检查服务与连接码");
            return code.accept(nonce,res.json(4096).optString("receipt"));
        }
    }
    void verify() throws IOException {
        if(live.closed)throw new IOException("连接已切换");
        if(profile.legacy!=null) {
            try(RemoteResponse res=open("/api/threads",null,timeout)) { if(res.status!=200 || !res.type.startsWith("application/json")) throw new IOException("旧版配对已失效，请更新电脑端并重新配对"); }
            return;
        }
        String nonce=PairingCode.nonce(), query="/api/connect/probe?id="+profile.id()+"&nonce="+nonce;
        try(RemoteResponse res=deviceCall(query,null,timeout,"")) {
            if (res.status==401)throw new IOException("电脑未识别此设备，请重新配对");
            if(res.status!=200 || !PairingCode.equal(PairingCode.mac(profile.hash,"probe:"+nonce),res.json(4096).optString("proof"))) throw new IOException("电脑身份验证未通过");
        }
    }
    private RemoteResponse signed(String path,byte[] body,int readMs,String nonce) throws IOException {
        if (live.closed)throw new IOException("连接已切换");
        boolean old=profile.legacy!=null;
        RemoteResponse r=deviceCall(path,body,readMs,old?"":PairingCode.signature(profile.hash,path,body,nonce));
        if (live.closed){ r.close(); throw new IOException("连接已切换"); }
        return r;
    }
    PairingCode offer(boolean stun,int budget) throws Exception {
        String nonce=PairingCode.nonce();
        try(RemoteResponse res=signed("/api/connect/offer",PairingCode.utf8(new JSONObject().put("stun",stun).toString()),budget,nonce)){
            if(res.status!=200)throw new IOException("电脑未能准备点对点直连");
            JSONObject j=res.json(16384);String raw=j.getString("code");
            if(!PairingCode.equal(PairingCode.mac(profile.hash,"offer:"+nonce+":"+raw),j.getString("proof")))throw new IOException("直连邀请验证失败");
            return PairingCode.parse(raw);
        }
    }
    void answer(String code,int timeoutMs) throws Exception {
        try(RemoteResponse res=open("/api/connect/answer",PairingCode.utf8(new JSONObject().put("code",code).toString()),timeoutMs)){
            if(res.status!=200 || !res.json(2048).optBoolean("ok"))throw new IOException("电脑未接受回传码");
        }
    }
    @Override public RemoteResponse open(String path,byte[] body,int timeoutMs) throws IOException {
        return signed(path,body,timeoutMs,PairingCode.nonce());
    }
    void cancel(){
        live.closed=true;
        if(!live.calls.isEmpty())new Thread(this::close,"codex-http-close").start();
    }
    @Override public void close(){live.closed=true;for(HttpURLConnection c:live.calls){try{c.disconnect();}catch(Exception ignored){}}live.calls.clear();}
}
final class LanTransport extends HttpTransport {
    LanTransport(DeviceProfile p,Network n){super(p,n,false);}
    @Override public String label(){return "局域网直连";}
}
final class RelayTransport extends HttpTransport {
    RelayTransport(DeviceProfile p,Network n){super(p,n,true);}
    @Override public String label(){return profile.legacyRelay?"旧中继 · 未端到端加密":"端到端加密中继";}
}
