package com.xiaoyu.codexmobile;

import android.content.Context;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import livekit.org.webrtc.*;
import org.json.JSONObject;

/** Direct, ordered WebRTC data channel. No microphone, camera, TURN or external signaling client. */
final class WebRtcTransport implements RemoteTransport, PeerConnection.Observer, DataChannel.Observer {
    private static final String LABEL="codex-remote-control";
    private static final int CHUNK=16384, WINDOW=262144;
    private static final ExecutorService CLEANUP=Executors.newSingleThreadExecutor();
    private static PeerConnectionFactory sharedFactory;
    private static synchronized PeerConnectionFactory factory(Context context) {
        if(sharedFactory==null){
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.getApplicationContext())
                .setNativeLibraryName("lkjingle_peerconnection_so").setEnableInternalTracer(false)
                .setInjectableLogger((message,severity,tag)->{},Logging.Severity.LS_NONE).createInitializationOptions());
            sharedFactory=PeerConnectionFactory.builder().createPeerConnectionFactory();
        }
        return sharedFactory;
    }
    private final Object nativeLock=new Object();
    private volatile PeerConnection peer;
    private volatile DataChannel channel;
    private final AtomicBoolean closed=new AtomicBoolean(), helloSent=new AtomicBoolean();
    private final AtomicInteger counter=new AtomicInteger();
    private final ConcurrentHashMap<Integer,Stream> streams=new ConcurrentHashMap<>();
    private final CountDownLatch gathered=new CountDownLatch(1);
    private final CompletableFuture<DeviceProfile> confirmed=new CompletableFuture<>();
    private volatile PairingCode invite;
    private volatile DeviceProfile device;
    private final String nonce=PairingCode.nonce();
    private volatile boolean connected;
    private volatile Runnable onLost;
    private volatile String candidates="等待协商";
    private volatile boolean disconnected;
    private static final class SdpResult implements SdpObserver {
        final CompletableFuture<SessionDescription> result=new CompletableFuture<>();
        @Override public void onCreateSuccess(SessionDescription x){result.complete(x);}
        @Override public void onSetSuccess(){result.complete(null);}
        @Override public void onCreateFailure(String ignored){onSetFailure(ignored);}
        @Override public void onSetFailure(String ignored){result.completeExceptionally(new IOException("无法协商直连"));}
        SessionDescription await(long end) throws Exception {return result.get(remaining(end),TimeUnit.MILLISECONDS);}
    }
    static int remaining(long end) throws SocketTimeoutException {
        long left=end-SystemClock.elapsedRealtime();if(left<1)throw new SocketTimeoutException("直连超时");return (int)Math.min(600000,left);
    }
    String prepare(Context context,PairingCode offer,DeviceProfile existing,long end) throws Exception {
        if(offer.sdp.isEmpty() || offer.expires<=System.currentTimeMillis())throw new IOException("直连码已过期");
        invite=offer;device=existing;
        List<PeerConnection.IceServer> servers=new ArrayList<>();
        for(String url:offer.stun)servers.add(PeerConnection.IceServer.builder(url).createIceServer());
        PeerConnection.RTCConfiguration cfg=new PeerConnection.RTCConfiguration(servers);
        cfg.tcpCandidatePolicy=PeerConnection.TcpCandidatePolicy.DISABLED;
        cfg.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
        cfg.continualGatheringPolicy=PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
        cfg.iceTransportsType=PeerConnection.IceTransportsType.ALL;
        SdpResult remote=new SdpResult(),answer=new SdpResult(),local=new SdpResult();
        synchronized(nativeLock){
            checkAlive();peer=factory(context).createPeerConnection(cfg,this);
            if(peer==null)throw new IOException("本机无法启动 WebRTC");
            peer.setRemoteDescription(remote,new SessionDescription(SessionDescription.Type.OFFER,offer.sdp));
        }
        remote.await(end);
        synchronized(nativeLock){checkAlive();peer.createAnswer(answer,new MediaConstraints());}
        SessionDescription response=answer.await(end);
        synchronized(nativeLock){checkAlive();peer.setLocalDescription(local,response);}
        local.await(end);
        gathered.await(Math.min(servers.isEmpty()?850:2800,remaining(end)),TimeUnit.MILLISECONDS);
        SessionDescription ready;
        synchronized(nativeLock){checkAlive();ready=peer.getLocalDescription();}
        if(ready==null || !ready.description.contains("a=candidate:") || ready.description.contains("typ relay")) throw new IOException("当前网络没有可用的直连地址");
        return offer.answer(nonce,ready.description);
    }
    DeviceProfile awaitPair(long timeout) throws Exception {return confirmed.get(Math.max(1,timeout),TimeUnit.MILLISECONDS);}
    private void checkAlive() throws IOException {if(closed.get())throw new IOException("点对点连接已关闭");}
    boolean available(){return connected&&!closed.get()&&!disconnected;}
    boolean isClosed(){return closed.get();}
    String candidates(){return candidates;}
    void listen(Runnable callback){onLost=callback;}
    @Override public String label(){return "WebRTC 直连";}
    private static String type(IceCandidate candidate){
        String text=candidate==null?"":candidate.sdp;
        for(String k:new String[]{"host","srflx","prflx","relay"})if(text.contains("typ "+k))return k;
        return "未知";
    }
    @Override public void onSelectedCandidatePairChanged(CandidatePairChangeEvent event){
        candidates=type(event.local)+" / "+type(event.remote);
        if(candidates.contains("relay"))close();
    }
    @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state){if(state==PeerConnection.IceGatheringState.COMPLETE)gathered.countDown();}
    @Override public void onIceCandidate(IceCandidate c){}
    @Override public void onIceCandidatesRemoved(IceCandidate[] unused){}
    @Override public void onSignalingChange(PeerConnection.SignalingState state){}
    @Override public void onRenegotiationNeeded(){}
    @Override public void onIceConnectionReceivingChange(boolean receiving){}
    @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state){
        if(state==PeerConnection.IceConnectionState.FAILED || state==PeerConnection.IceConnectionState.CLOSED){close();return;}
        if(state==PeerConnection.IceConnectionState.DISCONNECTED){disconnected=true;notifyChange();}
        if(state==PeerConnection.IceConnectionState.CONNECTED || state==PeerConnection.IceConnectionState.COMPLETED){boolean was=disconnected;disconnected=false;if(was)notifyChange();}
    }
    private void notifyChange(){Runnable cb=onLost;if(cb!=null)cb.run();}
    @Override public void onAddStream(MediaStream ignored){}
    @Override public void onRemoveStream(MediaStream ignored){}
    @Override public void onDataChannel(DataChannel dc){
        if(closed.get() || channel!=null || !LABEL.equals(dc.label())) {CLEANUP.execute(()->{dc.close();dc.dispose();});return;}
        channel=dc;dc.registerObserver(this);onStateChange();
    }
    @Override public void onStateChange(){
        DataChannel dc=channel;if(dc==null || closed.get())return;
        DataChannel.State s=dc.state();
        if(s==DataChannel.State.CLOSED || s==DataChannel.State.CLOSING){close();return;}
        if(s==DataChannel.State.OPEN && helloSent.compareAndSet(false,true))CLEANUP.execute(()->{
            try {
                PairingCode t=invite;
                String proof=device==null? PairingCode.mac(t.secret,"hello:"+t.session+":"+nonce)
                    :PairingCode.mac(device.hash,"resume:"+t.session+":"+nonce+":"+t.secret);
                control(new JSONObject().put("type","hello").put("proof",proof));
            } catch(Exception e){close();}
        });
    }
    @Override public void onBufferedAmountChange(long previous){}
    @Override public void onMessage(DataChannel.Buffer buffer){
        if(closed.get())return;
        try {
            ByteBuffer data=buffer.data;
            if(buffer.binary){
                if(!connected || data.remaining()<=4 || data.remaining()>CHUNK+4)throw new IOException();
                Stream stream=streams.get(data.getInt());if(stream==null)return;
                byte[] chunk=new byte[data.remaining()];data.get(chunk);stream.offer(chunk);return;
            }
            if(data.remaining()>4096)throw new IOException();
            JSONObject msg=new JSONObject(StandardCharsets.UTF_8.decode(data).toString());String type=msg.getString("type");
            if(!connected){
                PairingCode t=invite;
                if(!"paired".equals(type) || t==null)throw new IOException();
                DeviceProfile next=t.accept(nonce,msg.getString("receipt"));
                if(device==null)device=next;
                invite=null;connected=true;confirmed.complete(device);return;
            }
            Stream stream=streams.get(msg.getInt("id"));if(stream==null)return;
            if("headers".equals(type))stream.headers.complete(msg);
            else if("end".equals(type))stream.end(false);
            else if("error".equals(type))stream.end(true);
            else throw new IOException();
        } catch(Exception e){close();}
    }
    private void frame(byte[] bytes,boolean binary) throws IOException {
        synchronized(nativeLock){checkAlive();DataChannel dc=channel;
            if(dc==null || !dc.send(new DataChannel.Buffer(ByteBuffer.wrap(bytes),binary)))throw new IOException("直连已中断");}
    }
    private void control(JSONObject value) throws IOException {frame(PairingCode.utf8(value.toString()),false);}
    private JSONObject command(String type,int id) throws Exception {return new JSONObject().put("type",type).put("id",id);}
    @Override public RemoteResponse open(String path,byte[] body,int timeoutMs) throws IOException {
        if(!available() || streams.size()>=16)throw new IOException("直连暂不可用");
        int size=body==null?0:body.length;
        if(size>16000000 || path.length()>8192 || !path.startsWith("/api/"))throw new IOException("请求过大");
        int id=counter.updateAndGet(old->old==Integer.MAX_VALUE?1:old+1);
        Stream stream=new Stream(id,timeoutMs);streams.put(id,stream);
        long end=SystemClock.elapsedRealtime()+timeoutMs;
        try {
            control(command("request",id).put("method",body==null?"GET":"POST").put("path",path).put("length",size));
            for(int pos=0;pos<size;pos+=CHUNK){
                for(;;){
                    synchronized(nativeLock){checkAlive();if(channel.bufferedAmount()<=524288)break;}
                    remaining(end); Thread.sleep(6);
                }
                int n=Math.min(CHUNK,size-pos);byte[] part=new byte[n+4];ByteBuffer.wrap(part).putInt(id).put(body,pos,n);frame(part,true);
            }
            control(command("end",id));
            JSONObject h=stream.headers.get(remaining(end),TimeUnit.MILLISECONDS);
            return new RemoteResponse(h.getInt("status"),h.optString("contentType"),h.optLong("length",-1),stream,stream::close);
        } catch (Exception e) {stream.close();if(e instanceof InterruptedException) Thread.currentThread().interrupt();throw new IOException("点对点请求中断");}
    }
    private final class Stream extends InputStream {
        final int id,timeout;final CompletableFuture<JSONObject> headers=new CompletableFuture<>();
        private final ArrayDeque<byte[]> chunks=new ArrayDeque<>();
        private boolean finished,failed,cancelled;
        private int offset,queued,credit;
        Stream(int id,int timeout){this.id=id;this.timeout=timeout;}
        synchronized void offer(byte[] chunk)throws IOException {
            if(cancelled)return;
            if(finished || queued+chunk.length>WINDOW)throw new IOException();
            chunks.addLast(chunk);queued+=chunk.length;notifyAll();
        }
        synchronized void end(boolean error){
            finished=true;failed=error;
            if(!headers.isDone())headers.completeExceptionally(new IOException());
            notifyAll();
        }
        @Override public int read()throws IOException{byte[] one=new byte[1];return read(one,0,1)<0?-1:(one[0]&255);}
        @Override public int read(byte[] dst,int at,int len)throws IOException {
            if(len==0)return 0;
            int n,returned=0;long end=SystemClock.elapsedRealtime()+timeout;
            synchronized(this){
                while(chunks.isEmpty()&&!finished&&!cancelled){
                    try {wait(remaining(end));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
                }
                if(cancelled||failed)throw new IOException("点对点传输已中断");
                if(chunks.isEmpty())return -1;
                byte[] part=chunks.peekFirst();n=Math.min(len,part.length-offset);System.arraycopy(part,offset,dst,at,n);
                offset+=n;queued-=n;credit+=n;
                if(offset==part.length){chunks.removeFirst();offset=0;}
                if(!finished && credit>=CHUNK){returned=credit;credit=0;}
            }
            if(returned>0)try{control(command("credit",id).put("bytes",returned));}catch(Exception e){throw new IOException("直连中断");}
            return n;
        }
        @Override public void close(){
            boolean stop;
            synchronized(this){if(cancelled)return;cancelled=true;stop=!finished;chunks.clear();notifyAll();}
            streams.remove(id,this);if(stop&&!closed.get())try{control(command("cancel",id));}catch(Exception ignored){}
        }
    }
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;
        connected=false;gathered.countDown();confirmed.completeExceptionally(new IOException("直连未建立"));
        for(Stream stream:streams.values())stream.end(true);
        streams.clear();notifyChange();onLost=null;
        // Native dispose cannot run on the signaling thread that invoked a callback.
        CLEANUP.execute(()->{synchronized(nativeLock){
            if(channel!=null){channel.unregisterObserver();channel.close();channel.dispose();channel=null;}
            if(peer!=null){peer.close();peer.dispose();peer=null;}
        }});
    }
}
