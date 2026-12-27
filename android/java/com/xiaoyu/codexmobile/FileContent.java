package com.xiaoyu.codexmobile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Bounded file operations shared by the document picker and camera. */
final class FileContent {
    static final int MAX_UPLOAD = 11 * 1024 * 1024;
    static final int PREVIEW = 65536;
    private FileContent() {}

    static final class InvalidFile extends IOException {
        InvalidFile(String message) { super(message); }
    }

    // Stream Base64 straight into the UTF-8 request. Avoid simultaneous raw, Base64 and JSON strings.
    static byte[] upload(InputStream input, String quotedName) throws IOException {
        if (input == null) throw new InvalidFile("无法读取文件，请重新选择");
        ByteArrayOutputStream payload = new ByteArrayOutputStream(16 * 1024);
        payload.write(("{\"name\":" + quotedName + ",\"dataBase64\":\"").getBytes(StandardCharsets.UTF_8));
        int size = 0;
        byte[] chunk = new byte[16384];
        try (OutputStream encoder = Base64.getEncoder().wrap(payload)) {
            int n;
            while ((n = input.read(chunk)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new IOException();
                size += n;
                if (size > MAX_UPLOAD) throw new InvalidFile("单个文件不能超过 11 MB");
                encoder.write(chunk, 0, n);
            }
        }
        if (size == 0) throw new InvalidFile("无法上传空文件");
        payload.write('"'); payload.write('}');
        return payload.toByteArray();
    }

    static String preview(InputStream input) throws IOException {
        InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8);
        char[] buf = new char[PREVIEW + 1];
        int read = 0, n;
        while (read < buf.length && (n = reader.read(buf, read, buf.length - read)) > 0) read += n;
        int begin = read > 0 && buf[0] == 0xfeff ? 1 : 0;
        if (read <= begin) return "空文件";
        int end = Math.min(PREVIEW, read);
        if (Character.isHighSurrogate(buf[end - 1])) --end;
        String shown = new String(buf, begin, end - begin);
        if (shown.indexOf(0) >= 0) return "无法按 UTF-8 文本预览此文件";
        if (read > PREVIEW) shown += "\n\n仅预览前 65,536 个字符，请下载查看全文。";
        return shown;
    }
}
