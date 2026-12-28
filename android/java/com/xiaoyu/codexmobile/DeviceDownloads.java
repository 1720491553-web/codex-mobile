package com.xiaoyu.codexmobile;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URLConnection;

/** Save a complete authenticated response. A failed transfer never leaves a visible partial download. */
final class DeviceDownloads {
    static String safe(String name){
        String result=name==null?"":name.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]","_").trim();
        if(result.isEmpty()||result.matches("\\.+"))result="codex-file";
        if(result.startsWith("."))result="file"+result;
        while(PairingCode.utf8(result).length>210)result=result.substring(0,result.offsetByCodePoints(result.length(),-1));
        return result;
    }
    private static void transfer(RemoteResponse source, OutputStream sink)throws IOException {
        if(sink==null)throw new IOException("设备无法创建下载文件");
        byte[] bytes=new byte[32768];long count=0;int n;
        while((n=source.stream.read(bytes))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            sink.write(bytes,0,n);count+=n;
        }
        if(source.length>=0 && count!=source.length)throw new IOException("下载不完整");sink.flush();
    }
    static String save(Context context,RemoteResponse data,String name)throws IOException{
        String safe=safe(name);
        if(Build.VERSION.SDK_INT>=29){
            ContentResolver resolver=context.getContentResolver();ContentValues v=new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME,safe);
            String type=URLConnection.guessContentTypeFromName(safe);
            v.put(MediaStore.MediaColumns.MIME_TYPE,type==null?"application/octet-stream":type);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Codex Remote");
            v.put(MediaStore.MediaColumns.IS_PENDING,1);
            Uri file=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
            if(file==null)throw new IOException("下载目录不可用");
            boolean complete=false;
            try {
                try(OutputStream out=resolver.openOutputStream(file,"w")){transfer(data,out);}
                v.clear();v.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(resolver.update(file,v,null,null)!=1)throw new IOException("下载未完成");
                complete=true;
                try(android.database.Cursor c=resolver.query(file,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
                    if(c!=null && c.moveToFirst())return c.getString(0);
                }catch(RuntimeException ignored){}
                return safe;
            }finally{if(!complete)try{resolver.delete(file,null,null);}catch(RuntimeException ignored){}}
        }
        File dir=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"Codex Remote");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("下载目录不可用");
        File part=File.createTempFile(".codex-",".part",dir);
        try {
            try(OutputStream out=new FileOutputStream(part)){transfer(data,out);}
            int dot=safe.lastIndexOf('.');String stem=dot<1?safe:safe.substring(0,dot), suffix=dot<1?"":safe.substring(dot);
            for(int n=0;n<1000;n++){
                File target=new File(dir,n==0?safe:stem+" ("+n+")"+suffix);
                if(!target.createNewFile())continue;
                if(!part.renameTo(target)){target.delete();throw new IOException("无法保存下载");}
                android.media.MediaScannerConnection.scanFile(context,new String[]{target.getAbsolutePath()},null,null);
                return target.getName();
            }
            throw new IOException("同名文件过多");
        }finally{if(part.exists())part.delete();}
    }
}
