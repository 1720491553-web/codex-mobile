package com.xiaoyu.codexmobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Select one route per exchange. Failures never cause a business POST to be replayed. */
final class ConnectionManager implements AutoCloseable {
    static final String[] MODES={"auto","lan_only","p2p_only","relay_only"};
    static final String[] NAMES={"自动","仅局域网","仅 P2P","仅中继"};
    static final String HELP="直连未建立。切网后可能需要重新交换双向码。运营商 NAT 或防火墙也可能阻止 UDP。";
    private static WebRtcTransport handoff;
    private static String handoffId;
    static synchronized void handoff(DeviceProfile profile, WebRtcTransport fresh){
        if(handoff!=null)handoff.close();handoff=fresh;handoffId=profile.id();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
            synchronized(ConnectionManager.class){if(handoff==fresh){fresh.close();handoff=null;}}
        },30000);
    }
    private static synchronized WebRtcTransport take(DeviceProfile p){
        if(handoff==null || !p.id().equals(handoffId))return null;
        WebRtcTransport result=handoff;handoff=null;return result;
    }
    final DeviceProfile device;
    private final Context app;
    private final SharedPreferences prefs;
    private final Runnable change;
    private final NetworkMonitor monitor;
    private final ScheduledExecutorService watcher=Executors.newSingleThreadScheduledExecutor();
    private final Object chooseLock=new Object();
    private final AtomicInteger generation=new AtomicInteger();
    private volatile boolean closed, paused;
    private volatile RemoteTransport selected;
    private volatile WebRtcTransport direct;
    // Never wait for a network operation under this lock. A mode change also cancels unfinished handshakes.
    private final Object lifecycle=new Object();
    private HttpTransport checking;
    private WebRtcTransport preparing;
    private volatile long lastRtcTry;
    volatile String phase="正在检测网络",problem="";
    volatile long lastPing, latency=-1;
    volatile int retries;
    private volatile String activeNetwork="";
    ConnectionManager(Context context,SharedPreferences prefs,DeviceProfile p,Runnable change){
        this.app=context.getApplicationContext(); this.prefs=prefs;device=p;this.change=change;
        direct=take(p);if(direct!=null)direct.listen(this::peerChanged);
        monitor=new NetworkMonitor(app,p.lan,()->{
            lastRtcTry=0;
            if(automatic())reset(false);else pause();
        });
        watcher.scheduleWithFixedDelay(this::heartbeat,30,30,TimeUnit.SECONDS);
    }
    boolean automatic(){return prefs.getBoolean("autoReconnect",true);}
    boolean relayAllowed(){return device.legacy==null && !device.legacyRelay && !device.relay.isEmpty() && prefs.getBoolean("relayAllowed",false);}
    boolean stun(){return prefs.getBoolean("stunAllowed",device.stun);}
    int timeout(){return Math.min(30,Math.max(4,prefs.getInt("p2pTimeout",8)));}
    int mode(){String choice=prefs.getString("mode","auto");for(int i=1;i<MODES.length;i++)if(MODES[i].equals(choice))return i;return 0;}
    String label(){RemoteTransport transport=selected;return transport==null?phase:transport.label();}
    String address(){
        RemoteTransport t=selected;
        if(t instanceof HttpTransport)return ((HttpTransport)t).origin;
        if(t instanceof WebRtcTransport)return "已配对的电脑 · 端到端直连";
        if(mode()==3 && relayAllowed())return device.relay;
        return device.lan.isEmpty()?"已配对的电脑":device.lan;
    }
    boolean paused(){return paused;}
    void pause(){if(closed)return;paused=true;drop();change.run();}
    String network(){NetworkMonitor.Snapshot n=monitor.read();return n.label+(n.localSubnet?" · 同一网段":"");}
    String candidates(){WebRtcTransport rtc=direct;return rtc!=null&&rtc.available()?rtc.candidates():"未连接";}
    static long backoff(int attempt){return Math.min(15000L,350L<<Math.min(6,Math.max(0,attempt)));}
    private void peerChanged(){
        if(closed)return;
        try {watcher.schedule(()->{
            WebRtcTransport rtc=direct;if(closed||paused||rtc==null)return;
            if((selected==rtc&&!rtc.available()) || (selected==null&&rtc.available())) {if(automatic())reset(false);else pause();}
        },450,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    private void heartbeat(){
        RemoteTransport transport=selected;if(closed||transport==null)return;
        try {
            long before=SystemClock.elapsedRealtime();
            if(device.legacy!=null){try(RemoteResponse r=transport.open("/api/threads",null,5000)){if(r.status!=200)throw new IOException();}}
            else try(RemoteResponse r=transport.open("/api/connection",null,7000)){if(r.status!=200||!r.json(8192).optBoolean("ok"))throw new IOException();}
            if(transport!=selected)return;
            lastPing=SystemClock.elapsedRealtime();latency=lastPing-before;
            if(transport instanceof RelayTransport && mode()==0 && automatic()){
                WebRtcTransport candidate=direct;
                if(candidate!=null && candidate.available())reset(false);
                else if(SystemClock.elapsedRealtime()-lastRtcTry>60000)warm((HttpTransport)transport,generation.get());
            }
        }catch(Exception e){if(selected==transport&&!closed){problem="心跳超时";if(automatic())reset(false);else pause();}}
    }
    private void drop(){
        synchronized(lifecycle){
            generation.incrementAndGet();RemoteTransport old=selected;selected=null;activeNetwork="";phase="连接已中断";
            if(old instanceof HttpTransport)((HttpTransport)old).cancel();
            if(checking!=null && checking!=old)checking.cancel();
            checking=null;
            if(preparing!=null)preparing.close();preparing=null;
        }
    }
    private void clearPeer(){
        synchronized(lifecycle){
            WebRtcTransport rtc=direct;direct=null;
            if(rtc!=null){rtc.listen(null);rtc.close();}
        }
    }
    private void check(int g) throws IOException {
        if(closed || paused || generation.get()!=g)throw new IOException("网络已切换");
    }
    private void verify(HttpTransport candidate,int g) throws IOException {
        synchronized(lifecycle){check(g);checking=candidate;}
        candidate.verify();check(g);
    }
    void resetPeer(){
        if(closed)return;
        paused=false;retries=0;lastRtcTry=0;
        synchronized(lifecycle){drop();clearPeer();}
        change.run();
    }
    void reset(boolean force){
        if(closed)return;
        if(!force&&!automatic()){pause();return;}
        paused=false;
        if(force){retries=0;lastRtcTry=0;}
        synchronized(lifecycle){
            drop();
            if(mode()==1 || mode()==3)clearPeer();
        }
        change.run();
    }
    void streamFailed(RemoteTransport owner){if(!closed && (owner==null || owner==selected)){
            if(!automatic())paused=true;else retries++;
            if(owner!=null)drop();
        }}
    RemoteTransport route() throws IOException {
        RemoteTransport cached=selected;
        if(cached!=null && !closed && !paused && activeNetwork.equals(monitor.read().key))return cached;
        synchronized(chooseLock){
            if(closed||paused)throw new IOException("连接已中断，请手动重新连接");
            NetworkMonitor.Snapshot net=monitor.read();
            if(selected!=null && activeNetwork.equals(net.key))return selected;
            if(selected!=null)drop();
            int g=generation.get(),choice=mode();long before=SystemClock.elapsedRealtime();problem="";
            if(net.network==null)throw failure("网络不可用，请检查 Wi-Fi 或移动数据");
            boolean legacy=device.legacy!=null;
            boolean canLan=net.lanPossible && choice!=3 && (!legacy||choice!=2);
            if(legacy && device.lan.isEmpty())throw failure("旧版跨网已停用。请在电脑打开 Codex 远程，再扫码或粘贴新码。");
            if(choice==3 && !relayAllowed())throw failure("请先确认并允许 HTTPS 中继");
            if(legacy && choice==2)throw failure("旧配对不支持 WebRTC，请更新电脑端并重新配对");
            if(legacy && canLan){
                String last=prefs.getString("legacyNetwork","");
                if(!net.localSubnet || !last.isEmpty()&&!last.equals(net.networkId)) throw failure("旧版局域网配对无法确认当前网络，请核对地址后重新配对");
            }
            WebRtcTransport rtc=direct;
            if(choice==2 && rtc!=null && rtc.available())return use(rtc,net,g,before);
            if(canLan){
                phase=choice==2?"正在协商直连":"正在验证局域网";
                LanTransport lan=new LanTransport(device,net.network);
                try {
                    verify(lan,g);
                    if(legacy)prefs.edit().putString("legacyNetwork",net.networkId).apply();
                    if(choice!=2){
                        RemoteTransport accepted=use(lan,net,g,before);
                        WebRtcTransport candidate=direct;
                        if(choice==0 && !legacy && stun() && (candidate==null || !candidate.available()))warm(lan,g);
                        return accepted;
                    }
                    try {rtc=negotiate(lan,g);return use(rtc,net,g,before);} finally{lan.close();}
                }catch(Exception|LinkageError e){lan.close();check(g);problem=choice==2?HELP:"局域网验证失败，请核对电脑地址和配对状态";}
            }
            if(g!=generation.get() || closed)throw new IOException("网络已切换");
            if(choice==1)throw failure(quiet(problem,"当前网络无法访问电脑，请连接同一局域网"));
            if(choice!=3 && !legacy){
                phase="正在检查点对点直连";rtc=direct;
                if(rtc!=null && rtc.available())return use(rtc,net,g,before);
            }
            if(choice!=2 && relayAllowed()){
                RelayTransport relay=new RelayTransport(device,net.network);phase="正在验证中继";
                try {
                    verify(relay,g);
                    if(choice==0 && !legacy && (lastRtcTry==0 || SystemClock.elapsedRealtime()-lastRtcTry>60000)){
                        try {rtc=negotiate(relay,g);RemoteTransport active=use(rtc,net,g,before);relay.close();return active;}
                        catch(Exception|LinkageError ignored){}
                    }
                    if(!relayAllowed() || g!=generation.get())throw new IOException();
                    return use(relay,net,g,before);
                }catch(Exception e){relay.close();check(g);throw failure(device.legacyRelay?"旧中继未端到端加密，连接失败":"端到端中继不可用，请核对三端版本、配对和时间。未降级");}
            }
            if(legacy)throw failure(device.relay.isEmpty()?quiet(problem,"请连接原来的局域网，或重新扫码"):"旧版远程地址已暂停，请使用新版连接码配对");
            throw failure(HELP+(!relayAllowed()?" 中继未启用。":""));
        }
    }
    private static String quiet(String text,String fallback){return text.isEmpty()?fallback:text;}
    private IOException failure(String reason){phase="连接失败";problem=reason;return new IOException(reason);}
    private RemoteTransport use(RemoteTransport transport,NetworkMonitor.Snapshot network,int g,long before)throws IOException{
        synchronized(lifecycle){
            if(closed || paused || generation.get()!=g || (transport instanceof RelayTransport && !relayAllowed())){
                transport.close();throw new IOException("网络已切换");
            }
            phase="已连接";problem="";activeNetwork=network.key;lastPing=SystemClock.elapsedRealtime();latency=lastPing-before;
            selected=transport;checking=null;
            return transport;
        }
    }
    private void warm(HttpTransport signal,int g){
        if(lastRtcTry!=0 && SystemClock.elapsedRealtime()-lastRtcTry<30000)return;
        try{watcher.execute(()->{synchronized(chooseLock){
            if(closed || signal!=selected || generation.get()!=g || mode()!=0)return;
            try{
                negotiate(signal,g);
                if(signal instanceof RelayTransport && selected==signal && generation.get()==g && automatic())reset(false);
            }catch(Exception|LinkageError ignored){}
        }});}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    private WebRtcTransport negotiate(HttpTransport signal,int g) throws Exception {
        if(device.legacy!=null || closed || g!=generation.get())throw new IOException();
        lastRtcTry=SystemClock.elapsedRealtime();long end=lastRtcTry+timeout()*1000L;
        PairingCode offer=signal.offer(stun(),WebRtcTransport.remaining(end));
        WebRtcTransport fresh=new WebRtcTransport();boolean ok=false;
        try {
            synchronized(lifecycle){check(g);preparing=fresh;}
            String code=fresh.prepare(app,offer,device,end);
            check(g);
            signal.answer(code,WebRtcTransport.remaining(end));fresh.awaitPair(WebRtcTransport.remaining(end));
            synchronized(lifecycle){
                check(g);if(!fresh.available())throw new IOException();
                WebRtcTransport old=direct;direct=fresh;fresh.listen(this::peerChanged);ok=true;preparing=null;
                if(old!=null&&old!=fresh){old.listen(null);old.close();}return fresh;
            }
        }finally{
            synchronized(lifecycle){if(preparing==fresh)preparing=null;}
            if(!ok)fresh.close();
        }
    }
    RemoteResponse open(String path,byte[] body,int readMs)throws IOException {
        RemoteTransport selectedRoute=route();
        if(closed || selectedRoute!=selected)throw new IOException("连接已变化，请重试");
        return selectedRoute.open(path,body,readMs);
    }
    @Override public void close(){
        closed=true;drop();clearPeer();monitor.close();watcher.shutdownNow();
    }
}
