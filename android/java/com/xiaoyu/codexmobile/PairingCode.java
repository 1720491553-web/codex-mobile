package com.xiaoyu.codexmobile;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Short-lived CR2 offer. Neither the offer nor the SDP belongs in preferences or logs. */
final class PairingCode {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] DIGITS = "0123456789abcdef".toCharArray();
    final String session, secret, lan, subnet, relay, access, sdp;
    final long expires;
    final boolean legacyRelay;
    final List<String> stun = new ArrayList<>();
    static byte[] utf8(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    static String hex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2]; int k = 0;
        for (byte b : bytes) { chars[k++] = DIGITS[(b >>> 4) & 15]; chars[k++] = DIGITS[b & 15]; }
        return new String(chars);
    }
    static String nonce() { byte[] value = new byte[16]; RANDOM.nextBytes(value); return hex(value); }
    static String digest(byte[] value) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(value)); }
        catch (Exception e) { throw new IllegalStateException("设备不支持 SHA-256"); }
    }
    static String mac(String key, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(utf8(key),"HmacSHA256"));
            return hex(mac.doFinal(utf8(message)));
        } catch (Exception e) { throw new IllegalStateException("设备不支持连接验证"); }
    }
    static boolean equal(String expected, String received) {
        return received != null && MessageDigest.isEqual(utf8(expected), utf8(received));
    }
    static String signature(String hash, String path, byte[] body, String nonce) {
        String time = String.valueOf(System.currentTimeMillis());
        String sha = digest(body == null ? new byte[0] : body);
        String message = "request\n" + (body == null ? "GET" : "POST") + "\n" + path + "\n" + time + "\n" + nonce + "\n" + sha;
        return hash.substring(0,16) + "." + time + "." + nonce + "." + sha + "." + mac(hash,message);
    }
    static String normalize(String text) {
        if (text == null || text.length() > 4096) return null;
        String raw = text.trim();
        if (raw.startsWith("CR2.")) {
            try { parse(raw); return raw; } catch (Exception ignored) { return null; }
        }
        PairingLink legacy = PairingLink.parse(raw); return legacy == null ? null : legacy.savedUrl();
    }
    static PairingCode parse(String raw) throws IOException {
        if (raw == null || raw.length() > 4096 || !raw.matches("CR2\\.[a-zA-Z0-9_-]{8,4092}")) throw invalid();
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(Base64.getUrlDecoder().decode(raw.substring(4)));
            byte[] bytes = new byte[16385]; int count = 0;
            while (!inflater.finished()) {
                int n = inflater.inflate(bytes, count, bytes.length-count);
                if (n == 0 || (count += n) > 16384) throw invalid();
            }
            if (inflater.getRemaining() != 0) throw invalid();
            return new PairingCode(new JSONObject(new String(bytes,0,count,StandardCharsets.UTF_8)));
        } catch (IOException e) { throw e; } catch (Exception e) { throw invalid(); }
        finally { inflater.end(); }
    }
    private static IOException invalid() { return new IOException("连接码不完整，请在电脑重新生成"); }
    private PairingCode(JSONObject data) throws Exception {
        session = data.getString("sessionId"); secret = data.getString("pairToken");
        if (data.getInt("version") != 2 || !"host".equals(data.getString("role")) || !session.matches("[a-f0-9]{32}") || !secret.matches("[a-f0-9]{64}")) throw invalid();
        long start = data.getLong("createdAt"), now = System.currentTimeMillis(); expires = data.getLong("expiresAt");
        if (expires <= start || expires - start > 600000 || start > now + 180000 || expires <= now) throw new IOException("连接码已过期或时间不一致，请校时后重新生成");
        JSONObject network = data.optJSONObject("lan"), remote = data.optJSONObject("relay"), webrtc = data.optJSONObject("webrtc");
        if (network != null) {
            String host = network.getString("ip"); int port = network.getInt("port");
            if (!localIp(host) || port <= 0 || port > 65535) throw invalid();
            lan = "http://" + host + ":" + port; subnet = network.optString("subnet", "");
        } else { lan = ""; subnet = ""; }
        boolean sealed=remote!=null && remote.has("e2e");
        if(sealed && (!Integer.valueOf(RelayEnvelope.VERSION).equals(remote.get("e2e")) || remote.has("url") || remote.has("access") || remote.has("legacy")))
            throw new IOException("此中继加密版本不受支持，请更新手机和电脑");
        if(!sealed && remote!=null && (remote.has("origin") || remote.has("gate") || remote.has("legacy") && !Boolean.TRUE.equals(remote.get("legacy"))))throw invalid();
        relay = remote == null ? "" : remote.optString(sealed?"origin":"url", "");
        access = remote == null ? "" : remote.optString(sealed?"gate":"access", "");
        if (sealed && relay.isEmpty() || !relay.isEmpty() && (!httpsOrigin(relay) || !access.matches("[a-f0-9]{64}")) || relay.isEmpty() && !access.isEmpty())throw invalid();
        legacyRelay = !sealed && !relay.isEmpty();
        sdp = webrtc == null ? "" : webrtc.getString("offer");
        if (!sdp.isEmpty() && (!sdp.startsWith("v=0") || sdp.length() > 12000 || !sdp.contains("webrtc-datachannel") || !sdp.contains("a=fingerprint:sha-256 ")
                || sdp.contains("typ relay") || sdp.split("\\nm=",-1).length != 2 || !sdp.contains("\nm=application "))) throw invalid();
        if (sdp.isEmpty() && lan.isEmpty() && relay.isEmpty()) throw invalid();
        JSONArray servers = data.optJSONArray("stun");
        if (servers != null) for (int i=0; i<servers.length(); i++) {
            String entry = servers.getString(i);
            if (i >= 3 || !entry.matches("stun:[A-Za-z0-9.-]{1,253}:[0-9]{1,5}")) throw invalid();
            stun.add(entry);
        }
    }
    static boolean localIp(String ip) {
        if (ip == null || !ip.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) return false;
        String[] parts = ip.split("\\.");
        for (String part : parts) if (Integer.parseInt(part)>255 || (part.length()>1 && part.charAt(0)=='0')) return false;
        int a=Integer.parseInt(parts[0]), b=Integer.parseInt(parts[1]);
        return a==10 || a==172 && b>=16 && b<=31 || a==192 && b==168 || a==100 && b>=64 && b<=127 || a==169 && b==254;
    }
    static boolean httpsOrigin(String value) {
        try {
            URI u = new URI(value);
            return "https".equals(u.getScheme()) && u.getHost()!=null && u.getUserInfo()==null && u.getPort()!=0 && u.getPort()<=65535
                    && u.getRawPath().isEmpty() && u.getRawQuery()==null && u.getRawFragment()==null;
        } catch (Exception e) { return false; }
    }
    JSONObject proof(String nonce, String answer) throws Exception {
        String kind = answer.isEmpty() ? "claim" : "answer";
        JSONObject data = new JSONObject().put("role","phone").put("version",2).put("sessionId",session).put("nonce",nonce);
        if (!answer.isEmpty()) data.put("answer",answer);
        return data.put("proof",mac(secret,kind+":"+session+":"+nonce+":"+answer));
    }
    String answer(String nonce, String sdp) throws Exception {
        byte[] source = utf8(proof(nonce,sdp).toString());
        if (source.length > 16384 || sdp.length() > 12000) throw invalid();
        Deflater deflater = new Deflater(9,true);
        try {
            deflater.setInput(source); deflater.finish(); byte[] buf = new byte[256];
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            while (!deflater.finished()) { int n = deflater.deflate(buf); if (n<=0) throw invalid(); out.write(buf,0,n); }
            String code = "CR2." + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
            if (code.length()>4096) throw new IOException("回传码过长，请精简网络连接后重试");
            return code;
        } finally { deflater.end(); }
    }
    DeviceProfile accept(String nonce, String receipt) throws IOException {
        if (!equal(mac(secret,"accepted:"+session+":"+nonce),receipt)) throw new IOException("电脑确认失败，请重新配对");
        return new DeviceProfile(lan,subnet,relay,access,digest(utf8(mac(secret,"device:"+session+":"+nonce))),!stun.isEmpty(),null,legacyRelay);
    }
}
