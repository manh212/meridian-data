package com.audiobook.blind;
import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

final class PublicNewsHttp {
 private static final int LIMIT=6*1024*1024;
 static final class Response{final String url,body;final int totalPages;Response(String u,String b){this(u,b,0);}Response(String u,String b,int pages){url=u;body=b;totalPages=pages;}}
 static final class Status extends IOException{final int code;Status(int c){super("Nguồn trả về HTTP "+c+".");code=c;}}
 static Response fetch(String requested,String referer)throws IOException{
  IOException last=null;
  for(int attempt=0;attempt<2;attempt++)try{return once(requested,referer,attempt);}catch(IOException e){
   if(e instanceof Status&&!Arrays.asList(408,502,503,504).contains(((Status)e).code))throw e;
   if(Thread.currentThread().isInterrupted())throw e;last=e;
  }
  throw last;
 }
 private static Response once(String requested,String referer,int attempt)throws IOException{
  String current=requested;Set<String> seen=new HashSet<>();
  for(int redirects=0;redirects<=4&&seen.add(current);redirects++){
   if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
   HttpURLConnection c=(HttpURLConnection)new URL(current).openConnection();
   try{
    c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setUseCaches(false);
    c.setRequestProperty("User-Agent",attempt==0?"Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36":NewsSources.AGENT);
    c.setRequestProperty("Accept","application/rss+xml,application/atom+xml,application/json,text/html,*/*;q=0.8");
    c.setRequestProperty("Accept-Encoding","gzip,deflate,br");c.setRequestProperty("Cache-Control","no-cache");c.setRequestProperty("Pragma","no-cache");
    if(referer!=null&&!referer.isEmpty()&&NewsCatalog.publisher(referer,current))c.setRequestProperty("Referer",referer);
    int code=c.getResponseCode();
    if(Arrays.asList(301,302,303,307,308).contains(code)){
     String location=c.getHeaderField("Location");
     String target=location==null?"":NewsSources.cleanUrl(current,location);
     if(target.isEmpty()||(current.startsWith("https:")&&!target.startsWith("https:")))throw new Status(code);
     current=target;continue;
    }
    if(code<200||code>=300)throw new Status(code);
    String type=c.getContentType(),encoding=c.getContentEncoding();
    try(InputStream raw=c.getInputStream()){
     byte[] bytes=NewsResponseDecoder.read(raw);
     String body=NewsResponseDecoder.decode(bytes,encoding,type);
     int pages=0;try{pages=Integer.parseInt(c.getHeaderField("X-WP-TotalPages"));}catch(Exception ignored){}
     return new Response(current,body,pages);
    }
   }finally{c.disconnect();}
  }
  throw new IOException("Nguồn chuyển địa chỉ quá nhiều lần.");
 }
}
