package com.xiaoyu.codexmobile;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Handler;
import android.os.Looper;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.TreeSet;

/** Observe routes, not Wi-Fi names. This avoids location permissions and works on cellular and VPNs. */
final class NetworkMonitor implements AutoCloseable {
    private final ConnectivityManager cm;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable changed;
    private final String host;
    private volatile boolean closed;
    private volatile String signature;
    private final Runnable recheck=()->update();
    private final ConnectivityManager.NetworkCallback listener=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network n){queue();}
        @Override public void onLost(Network n){queue();}
        @Override public void onLinkPropertiesChanged(Network n,LinkProperties lp){queue();}
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities cap){queue();}
    };
    NetworkMonitor(Context context,String lan,Runnable changed){
        cm=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.changed=changed;host=lan.isEmpty()?"":URI.create(lan).getHost();signature=read().key;
        try{cm.registerDefaultNetworkCallback(listener);}catch(RuntimeException ignored){}
    }
    private void queue(){if(!closed){ui.removeCallbacks(recheck);ui.postDelayed(recheck,350);}}
    private void update(){if(closed)return;String now=read().key;if(!now.equals(signature)){signature=now;changed.run();}}
    static final class Snapshot {
        final Network network;final String label,key,networkId;final boolean lanPossible,localSubnet;
        Snapshot(Network network,String kind,String routes,boolean lan,boolean subnet){
            this.network=network;label=kind;networkId=PairingCode.digest(PairingCode.utf8(kind+routes));key=String.valueOf(network)+networkId;lanPossible=lan;localSubnet=subnet;
        }
    }
    static boolean includes(byte[] own,byte[] other,int bits){
        if(own.length!=other.length || bits<1 || bits>own.length*8)return false;
        for(int i=0;i<bits;i++)if(((own[i/8]^other[i/8])&(128>>(i%8)))!=0)return false;
        return true;
    }
    Snapshot read(){
        try {
            Network n=cm.getActiveNetwork(); NetworkCapabilities caps=n==null?null:cm.getNetworkCapabilities(n);
            if(caps==null)return new Snapshot(n,"无网络","",false,false);
            boolean wifi=caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),cell=caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            boolean vpn=caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),eth=caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            String kind=vpn?"VPN":wifi?"Wi-Fi":eth?"以太网":cell?"移动数据":"其他网络";
            LinkProperties lp=cm.getLinkProperties(n);TreeSet<String> routes=new TreeSet<>();boolean subnet=false;
            if(lp!=null){
                routes.add(String.valueOf(lp.getInterfaceName()));
                byte[] ip=PairingCode.localIp(host)?InetAddress.getByName(host).getAddress():null;
                for(LinkAddress l:lp.getLinkAddresses())if(l.getAddress() instanceof Inet4Address){
                    routes.add(l.toString()); if(ip!=null && includes(l.getAddress().getAddress(),ip,l.getPrefixLength()))subnet=true;
                }
                for(RouteInfo r:lp.getRoutes())if(r.isDefaultRoute() && r.getGateway()!=null)routes.add(r.getGateway().getHostAddress());
            }
            return new Snapshot(n,kind,routes.toString(),!host.isEmpty()&&(vpn || wifi || eth || !cell),subnet);
        } catch(Exception e){return new Snapshot(null,"网络暂不可用","",false,false);}
    }
    @Override public void close(){closed=true;ui.removeCallbacks(recheck);try{cm.unregisterNetworkCallback(listener);}catch(RuntimeException ignored){}}
}
