package com.xiaoyu.codexmobile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

/** Pure JVM checks. The optional local bridge check accepts a link via stdin only. */
public final class PairingCheck {
    private static int passed;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        passed++;
    }
    public static void main(String[] args) throws Exception {
        String[] valid = {"http://192.168.1.11:8787/?t=abc123", "https://host.example/?t=abc123",
                "http://[::1]:8787/?t=abc123", "https://host.example:80/?t=abc123", "http://localhost:443/?t=abc123"};
        for (String u : valid) {
            PairingLink link = PairingLink.parse(" \n" + u + "\r\n");
            check(link != null && link.savedUrl().equals(u), "origin or token changed");
        }
        check(PairingLink.parse("https://HOST.example:443/#t=abc%31%32%33").token.equals("abc123"), "encoded fragment");
        for (String bad : new String[]{null, "", "http://127.0.0.1:8787/pair", "file:///tmp/?t=a", "ftp://foo/?t=a",
                "http://user@host/?t=abc", "https://foo/?t=", "https://foo/?t=abc&t=def", "https://foo/?t=a#t=b",
                "https://foo/?t=aa%0abb", "https://foo/?t=aa%26bb", "http://foo:99999/?t=a", "http://foo:0/?t=a",
                "https://foo/api/state?t=a", "http://foo/?t=••••••", "https://host/?t=bad value"}) {
            check(PairingLink.parse(bad) == null, "invalid link accepted");
        }
        for (String arg : args) {
            if (arg.equals("--local")) {
                String line = new BufferedReader(new InputStreamReader(System.in, "UTF-8")).readLine();
                PairingLink link = PairingLink.parse(line);
                check(link != null && link.origin.equals("http://127.0.0.1:8787"), "local test requires loopback");
                HttpURLConnection conn = link.open("/api/state");
                try {
                    check(conn.getURL().getQuery() == null && !conn.getInstanceFollowRedirects(), "unsafe transport");
                    check(conn.getResponseCode() == 200 && conn.getContentType().startsWith("application/json"), "local API response");
                    check(conn.getInputStream().read() == '{', "no JSON body");
                } finally { conn.disconnect(); }
                continue;
            }
            List<String> rows = Files.readAllLines(Paths.get(arg));
            String url = rows.remove(0);
            int n = rows.size();
            for (int scale : new int[]{2, 3, 4, 5, 6, 7, 8}) {
                int w = 1440, h = 900, side = (n + 8) * scale;
                int[] image = new int[w*h];
                Arrays.fill(image, 0xff212121);
                int left = (w - side)/2, top = (h - side)/2;
                for (int y = 0; y < side; ++y) for (int x = 0; x < side; ++x) {
                    int i = x/scale - 4, j = y/scale - 4;
                    boolean black = i >= 0 && j >= 0 && i < n && j < n && rows.get(j).charAt(i) == '1';
                    image[(y+top)*w + x+left] = black ? 0xff000000 : 0xffffffff;
                }
                check(url.equals(PairingQr.decode(w,h,image)), "QR screenshot decoding " + n + " x " + scale);
                for (int i = 0; i < image.length; i++) image[i] ^= 0x00ffffff;
                check(url.equals(PairingQr.decode(w,h,image)), "inverted QR decoding " + n + " x " + scale);
            }
        }
        System.out.println("Pairing checks passed: " + passed);
    }
}
