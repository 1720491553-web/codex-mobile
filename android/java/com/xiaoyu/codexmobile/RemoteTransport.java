package com.xiaoyu.codexmobile;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** All calls, including file previews and SSE, use the same authenticated transport. */
interface RemoteTransport extends Closeable {
    String label();
    RemoteResponse open(String path, byte[] body, int timeoutMs) throws IOException;
    @Override void close();
}
final class RemoteResponse implements Closeable {
    final int status;
    final String type;
    final long length;
    final InputStream stream;
    private final Runnable release;
    private final java.util.concurrent.atomic.AtomicBoolean closed=new java.util.concurrent.atomic.AtomicBoolean();
    RemoteResponse(int status, String type, long length, InputStream stream, Runnable release) {
        this.status=status; this.type=type==null?"":type;this.length=length;this.stream=stream;this.release=release;
    }
    JSONObject json(int limit) throws IOException {
        if(length>limit || !type.startsWith("application/json")) throw new IOException("电脑返回的数据格式不正确");
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
        while((n=stream.read(buf))!=-1){ if (out.size()+n>limit) throw new IOException("电脑返回的数据过大"); out.write(buf,0,n); }
        if(length>=0 && length!=out.size()) throw new IOException("数据传输中断");
        try {return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));}
        catch (Exception e){ throw new IOException("无法读取电脑返回的内容"); }
    }
    @Override public void close() {
        if(closed.getAndSet(true))return;
        try {release.run();} catch(RuntimeException ignored){} finally {try {stream.close();}catch(Exception ignored){}}
    }
}
