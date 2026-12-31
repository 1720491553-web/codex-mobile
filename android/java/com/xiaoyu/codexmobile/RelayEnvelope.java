package com.xiaoyu.codexmobile;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** CRE1 framing shared with desktop/connection/relay-e2e.js. Pure JCA for JVM interoperability tests. */
final class RelayEnvelope {
    static final int VERSION = 1;
    static final String ROUTE = "/relay/e2e/v1", TYPE = "application/octet-stream";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] MAGIC = ascii("CRE1");
    private final byte[] prefix, requestKey, responseKey;
    private boolean sent, received;

    private static byte[] ascii(String s) {return s.getBytes(StandardCharsets.US_ASCII);}
    private static byte[] word(int n) {return ByteBuffer.allocate(4).putInt(n).array();}
    private static IOException invalid() {return new IOException("中继端到端验证失败或数据不完整，请核对版本、配对与时间");}
    private static byte[] mac(byte[] key, byte[]... data) throws GeneralSecurityException {
        Mac h=Mac.getInstance("HmacSHA256"); h.init(new SecretKeySpec(key,"HmacSHA256"));
        for(byte[] part:data)h.update(part);
        return h.doFinal();
    }
    // HKDF-SHA256, one output block per direction. A fresh random request ID is part of each key.
    RelayEnvelope(String hex,byte[] session) throws IOException {
        if(session.length!=36 || !Arrays.equals(MAGIC,Arrays.copyOf(session,4)) || !hex.matches("[a-f0-9]{64}"))throw invalid();
        byte[] raw=new byte[32], epoch=Arrays.copyOfRange(session,4,36), id=new byte[16];
        for(int i=0;i<32;i++)raw[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
        RANDOM.nextBytes(id);
        try {
            byte[] selector=mac(raw,ascii("codex-remote/e2e/v1/select"),epoch,id);
            prefix=ByteBuffer.allocate(36).put(MAGIC).put(id).put(selector,0,16).array();
            byte[] prk=mac(epoch,raw);
            requestKey=mac(prk,ascii("codex-remote/e2e/v1/request"),prefix,new byte[]{1});
            responseKey=mac(prk,ascii("codex-remote/e2e/v1/response"),prefix,new byte[]{1});
            Arrays.fill(prk,(byte)0);
        } catch(GeneralSecurityException e){throw invalid();}
        finally { Arrays.fill(raw,(byte)0); }
    }
    private Cipher cipher(int mode,byte[] key,long seq) throws GeneralSecurityException {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        byte[] iv=ByteBuffer.allocate(12).putInt(0).putLong(seq).array();
        c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));c.updateAAD(prefix);
        return c;
    }
    static int size(byte[] meta,byte[] body) throws IOException {
        if(meta.length<1 || meta.length>24576 || body!=null && body.length>16000000)throw invalid();
        return 36+4+meta.length+(body==null?0:body.length)+16;
    }
    private static void write(OutputStream out,byte[] part) throws IOException {if(part!=null && part.length>0)out.write(part);}
    synchronized void seal(OutputStream out,byte[] meta,byte[] body) throws IOException {
        size(meta,body);
        if(sent)throw invalid();sent=true;
        try {
            Cipher c=cipher(Cipher.ENCRYPT_MODE,requestKey,0);
            out.write(prefix);write(out,c.update(word(meta.length)));write(out,c.update(meta));
            if(body!=null)for(int i=0;i<body.length;i+=32768)write(out,c.update(body,i,Math.min(body.length-i,32768)));
            write(out,c.doFinal());
        } catch(GeneralSecurityException e){throw invalid();}
        finally {Arrays.fill(requestKey,(byte)0);}
    }
    synchronized Response open(InputStream in) throws IOException {
        if(!sent || received)throw invalid();received=true;
        return new Response(in);
    }
    final class Response extends InputStream {
        final byte[] metadata;
        private final DataInputStream in;
        private int offset;
        private long sequence, total, expected=-1;
        private byte[] chunk;
        private boolean ended,failed;
        private Response(InputStream source) throws IOException {
            in=new DataInputStream(source);
            byte[] first=record();
            if(first[0]!=0 || first.length<2 || first.length>4097)throw invalid();
            metadata=Arrays.copyOfRange(first,1,first.length);
        }
        void expect(long length) throws IOException {if(length< -1)throw invalid();expected=length;}
        private byte[] record() throws IOException {
            int size=in.readInt();
            if(size<17 || size>65532 || sequence>=0xffffffffL)throw invalid();
            byte[] bytes=new byte[size];in.readFully(bytes);
            try {
                Cipher c=cipher(Cipher.DECRYPT_MODE,responseKey,sequence++);
                c.updateAAD(word(size));return c.doFinal(bytes);
            } catch(GeneralSecurityException e){throw invalid();}
        }
        @Override public int read(byte[] dest,int pos,int count) throws IOException {
            if(pos<0 || count<0 || pos>dest.length-count)throw new IndexOutOfBoundsException();
            if(failed)throw invalid();
            if(count==0)return 0;
            if(ended)return -1;
            if(chunk==null || offset==chunk.length){
                try {
                    chunk=record();offset=1;
                    if(chunk[0]==2){
                        if(chunk.length!=1 || expected>=0 && total!=expected || in.read()!=-1)throw invalid();
                        ended=true;return -1;
                    }
                    if(chunk[0]!=1 || chunk.length<=1)throw invalid();
                    total+=chunk.length-1;
                    if(expected>=0 && total>expected)throw invalid();
                } catch(IOException e){failed=true;throw e;}
            }
            int n=Math.min(count,chunk.length-offset);System.arraycopy(chunk,offset,dest,pos,n);offset+=n;return n;
        }
        @Override public int read() throws IOException {byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
        @Override public void close() throws IOException {failed=true;Arrays.fill(responseKey,(byte)0);in.close();}
    }
}
