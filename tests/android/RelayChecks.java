package com.xiaoyu.codexmobile;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Synthetic single-use exchanges over stdin/stdout. Real Android crypto, no Android runtime. */
public final class RelayChecks {
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    static byte[] raw(String text){return Base64.getDecoder().decode(text);}
    public static void main(String[] args) throws Exception {
        BufferedReader src=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.US_ASCII));
        for(String line;(line=src.readLine())!=null;){
            String[] fields=line.split(" ");
            RelayEnvelope e=new RelayEnvelope(fields[0],raw(fields[1]));
            byte[] meta=raw(fields[2]),body=raw(fields[3]);
            ByteArrayOutputStream request=new ByteArrayOutputStream();e.seal(request,meta,body);
            require(request.size()==RelayEnvelope.size(meta,body));
            try{e.seal(request,meta,body);throw new AssertionError();}catch(IOException expected){}
            System.out.println(Base64.getEncoder().encodeToString(request.toByteArray()));
            byte[] wire=raw(src.readLine());
            boolean accepted=false;
            try (RelayEnvelope.Response r=e.open(new ByteArrayInputStream(wire))){
                require(new String(r.metadata,StandardCharsets.UTF_8).contains("application/octet-stream"));
                r.expect(Long.parseLong(fields[4]));ByteArrayOutputStream result=new ByteArrayOutputStream();
                byte[] buffer=new byte[701];int n;
                while((n=r.read(buffer,0,buffer.length))!=-1)result.write(buffer,0,n);
                accepted=Arrays.equals(body,result.toByteArray());
                require(accepted);
            } catch(IOException expected){}
            try{e.open(new ByteArrayInputStream(wire));throw new AssertionError();}catch(IOException expected){}
            System.out.println(accepted?"accepted":"rejected");
        }
    }
}
