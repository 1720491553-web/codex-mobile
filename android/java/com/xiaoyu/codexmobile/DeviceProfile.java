package com.xiaoyu.codexmobile;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.net.URI;

/** Only a verified profile is committed. A new pairing resets relay consent and pending task metadata. */
final class DeviceProfile {
    final String lan, subnet, relay, access, hash;
    final PairingLink legacy;
    final boolean stun,legacyRelay;
    DeviceProfile(String lan,String subnet,String relay,String access,String hash,boolean stun,PairingLink legacy){
        this(lan,subnet,relay,access,hash,stun,legacy,false);
    }
    DeviceProfile(String lan,String subnet,String relay,String access,String hash,boolean stun,PairingLink legacy,boolean legacyRelay){
        this.legacyRelay=legacyRelay;
        this.lan=lan;this.subnet=subnet;this.relay=relay;this.access=access;this.hash=hash;this.stun=stun;this.legacy=legacy;
    }
    String id() { return hash.substring(0,16); }
    String primary() { return !lan.isEmpty() ? lan : !relay.isEmpty() ? relay : "WebRTC 直连"; }
    String encode() throws Exception {
        return new JSONObject().put("lan",lan).put("subnet",subnet).put("relay",relay).put("access",access).put("hash",hash).put("stun",stun).put("relayVersion",legacyRelay?0:RelayEnvelope.VERSION).toString();
    }
    static DeviceProfile parse(String raw) {
        try {
            JSONObject j=new JSONObject(raw);String lan=j.getString("lan"), relay=j.getString("relay"), hash=j.getString("hash"), access=j.getString("access");
            if (!lan.isEmpty()) {
                URI uri=new URI(lan);
                if (!PairingCode.localIp(uri.getHost()) || uri.getPort()<1 || uri.getPort()>65535 || !lan.equals("http://"+uri.getHost()+":"+uri.getPort())) return null;
            }
            if ((!relay.isEmpty() && !PairingCode.httpsOrigin(relay)) || !hash.matches("[a-f0-9]{64}") || (!access.isEmpty() && !access.matches("[a-f0-9]{64}"))) return null;
            // Old saved profiles upgrade to sealed mode. Only an explicitly confirmed legacy code opts out.
            Object stored=j.opt("relayVersion");
            if(j.has("relayVersion") && !(stored instanceof Integer))return null;
            int version=stored==null ? RelayEnvelope.VERSION : (int)stored;
            if((version!=RelayEnvelope.VERSION && version!=0) || relay.isEmpty()!=access.isEmpty())return null;
            return new DeviceProfile(lan,j.optString("subnet",""),relay,access,hash,j.optBoolean("stun"),null,version==0);
        } catch(Exception e){return null;}
    }
    static DeviceProfile load(SharedPreferences prefs) {
        if(prefs.contains("pairedDevice"))return parse(prefs.getString("pairedDevice",""));
        PairingLink link=PairingLink.parse(prefs.getString("url",null));
        if (link==null) return null;
        boolean https=link.origin.startsWith("https://");
        return new DeviceProfile(https?"":link.origin,"",https?link.origin:"","",PairingCode.digest(PairingCode.utf8(link.token)),false,link);
    }
    static void clearOptions(SharedPreferences.Editor editor) {
        editor.remove("url").remove("pairedDevice").remove("relayAllowed").remove("mode").remove("pendingRequest").remove("pendingOwner").remove(PendingTasks.KEY).remove("legacyNetwork").remove("stunAllowed");
    }
}
