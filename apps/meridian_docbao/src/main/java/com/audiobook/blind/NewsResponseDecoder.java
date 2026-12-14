package com.audiobook.blind;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Decoder shared by every news request; mirrors Radio's Brotli recovery. */
final class NewsResponseDecoder {
 static final int LIMIT=6*1024*1024;
 static byte[] read(InputStream in)throws IOException{
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[16384];int n;
  while((n=in.read(buf))!=-1){
   if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
   if(out.size()+n>LIMIT)throw new IOException("Tài liệu vượt giới hạn 6 MB.");
   out.write(buf,0,n);
  }
  return out.toByteArray();
 }
 private static byte[] brotli(byte[] bytes)throws IOException{
  // Reflection also gives old offline builds a clear missing-decoder error.
  try{
   InputStream in=(InputStream)Class.forName("org.brotli.dec.BrotliInputStream")
     .getConstructor(InputStream.class).newInstance(new ByteArrayInputStream(bytes));
   try(InputStream decoded=in){return read(decoded);}
  }catch(ReflectiveOperationException|LinkageError e){throw new IOException("Không giải nén được Brotli; hãy biên dịch với thư viện org.brotli:dec:0.1.2.",e);}
 }
 private static byte[] inflate(byte[] bytes,boolean raw)throws IOException{
  Inflater inflater=new Inflater(raw);
  try(InputStream in=new InflaterInputStream(new ByteArrayInputStream(bytes),inflater)){return read(in);}
  finally{inflater.end();}
 }
 static String decode(byte[] input,String encoding,String type)throws IOException{
  Charset charset=StandardCharsets.UTF_8;
  Matcher match=Pattern.compile("(?i)charset\\s*=\\s*[\"']?([^;\"'\\s]+)").matcher(type==null?"":type);
  if(match.find())try{charset=Charset.forName(match.group(1));}catch(Exception ignored){}
  String header=encoding==null?"":encoding.trim().toLowerCase(Locale.ROOT);
  byte[] bytes=input;
  if(header.isEmpty()||header.equals("identity")){
   if(gzip(bytes))try(InputStream in=new GZIPInputStream(new ByteArrayInputStream(bytes))){bytes=read(in);}
   else if(charset.equals(StandardCharsets.UTF_8)){
    try{return strictUtf8(bytes);}
    catch(CharacterCodingException malformed){
     try{return strictUtf8(brotli(bytes));}
     catch(CharacterCodingException bad){throw new IOException("Nguồn trả dữ liệu lỗi sau khi giải nén.",bad);}
    }
   }
  }else{
   String[] encodings=header.split(",");
   for(int i=encodings.length-1;i>=0;i--){
    switch(encodings[i].trim()){
     case "identity":break;
     case "gzip":case "x-gzip":
      try(InputStream in=new GZIPInputStream(new ByteArrayInputStream(bytes))){bytes=read(in);}break;
     case "br":bytes=brotli(bytes);break;
     case "deflate":try{bytes=inflate(bytes,false);}catch(IOException zlib){bytes=inflate(bytes,true);}break;
     default:throw new IOException("Định dạng nén chưa hỗ trợ: "+encodings[i].trim());
    }
   }
  }
  if(charset.equals(StandardCharsets.UTF_8))try{return strictUtf8(bytes);}
   catch(CharacterCodingException e){throw new IOException("Nguồn trả UTF-8 không hợp lệ.",e);}
  return new String(bytes,charset);
 }
 private static boolean gzip(byte[] bytes){return bytes.length>=2&&(bytes[0]&255)==31&&(bytes[1]&255)==139;}
 private static String strictUtf8(byte[] bytes)throws CharacterCodingException{
  return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
 }
}
