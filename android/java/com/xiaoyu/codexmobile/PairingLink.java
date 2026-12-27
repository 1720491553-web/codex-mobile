package com.xiaoyu.codexmobile;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.util.Locale;

/** A validated bridge origin and its pairing secret. Never log the original link. */
final class PairingLink {
    final String origin;
    final String token;

    private PairingLink(String origin, String token) {
        this.origin = origin;
        this.token = token;
    }

    static PairingLink parse(String raw) {
        if (raw == null || raw.length() > 4096) return null;
        try {
            URI uri = new URI(raw.trim());
            if (uri.isOpaque() || uri.getRawUserInfo() != null || uri.getHost() == null) return null;
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) return null;
            String route = uri.getRawPath();
            if (!("".equals(route) || "/".equals(route) || "/index.html".equals(route) || "/pair".equals(route))) return null;
            int port = uri.getPort();
            if (port == 0 || port > 65535 || uri.getRawAuthority().endsWith(":")) return null;
            String token = null;
            for (String values : new String[] {uri.getRawQuery(), uri.getRawFragment()}) {
                if (values == null) continue;
                for (String field : values.split("&")) {
                    int eq = field.indexOf('=');
                    if (eq < 0 || !"t".equals(URLDecoder.decode(field.substring(0, eq), "UTF-8"))) continue;
                    if (token != null) return null;
                    token = URLDecoder.decode(field.substring(eq + 1), "UTF-8");
                }
            }
            if (token == null || !token.matches("[A-Za-z0-9._~-]{1,512}")) return null;
            String host = uri.getHost();
            if (host.indexOf(':') >= 0 && !host.startsWith("[")) host = "[" + host + "]";
            boolean defaultPort = port == -1 || (scheme.equals("https") ? port == 443 : port == 80);
            return new PairingLink(scheme + "://" + host + (defaultPort ? "" : ":" + port), token);
        } catch (Exception malformed) {
            return null;
        }
    }

    String savedUrl() { return origin + "/?t=" + token; }

    HttpURLConnection open(String path) throws IOException {
        if (!path.startsWith("/api/") || path.indexOf('\\') >= 0) throw new IOException("Invalid API path");
        HttpURLConnection conn = (HttpURLConnection) new URL(origin + path).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setUseCaches(false);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("X-Token", token);
        conn.setRequestProperty("Accept", "application/json");
        return conn;
    }
}
