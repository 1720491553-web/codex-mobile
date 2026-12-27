package com.xiaoyu.codexmobile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class FileChecks {
 static int count=0;
 static void check(boolean yes){if(!yes)throw new AssertionError("file check "+(count+1));++count;}
 static String preview(String str) throws Exception{return FileContent.preview(new ByteArrayInputStream(str.getBytes(StandardCharsets.UTF_8)));}
 static void invalid(InputStream is) throws Exception {try{FileContent.upload(is,"\"a\"");throw new AssertionError();}catch(FileContent.InvalidFile e){check(!e.getMessage().isEmpty());}}
 public static void main(String[] args) throws Exception {
  invalid(null);invalid(new ByteArrayInputStream(new byte[0]));invalid(new ByteArrayInputStream(new byte[FileContent.MAX_UPLOAD+1]));
  check(preview("").equals("空文件"));check(preview("\uFEFF").equals("空文件"));check(preview("\uFEFF中文\n📎").equals("中文\n📎"));check(preview("A\000B").contains("无法"));
  String edge="文".repeat(FileContent.PREVIEW);check(preview(edge).equals(edge));check(preview(edge+"末").contains("仅预览"));check(!preview(edge.substring(1)+"📎").contains("\uD83D"));
  for(int size:new int[]{1,2,3,16383,16384,16385,FileContent.MAX_UPLOAD}){
   byte[] b=new byte[size];new Random(123).nextBytes(b);byte[] payload=FileContent.upload(new ByteArrayInputStream(b),"\"封面.bin\"");String json=new String(payload,StandardCharsets.UTF_8);
   String prefix="{\"name\":\"封面.bin\",\"dataBase64\":\"";check(json.startsWith(prefix)&&json.endsWith("\"}")&&json.length()<16000000);check(Arrays.equals(b,Base64.getDecoder().decode(json.substring(prefix.length(),json.length()-2))));
  }
  System.out.println("File content assertions passed: "+count);
 }
}
