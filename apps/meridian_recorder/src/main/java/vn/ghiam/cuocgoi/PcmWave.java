package vn.ghiam.cuocgoi;
import java.io.*;
final class PcmWave implements AutoCloseable {
 final File file;final int rate,channels;private final RandomAccessFile out;long bytes;private boolean closed;
 PcmWave(File file,int rate,int channels)throws IOException{this.file=file;this.rate=rate;this.channels=channels;out=new RandomAccessFile(file,"rw");out.setLength(0);header();}
 void write(byte[] b,int n)throws IOException{if(n%(channels*2)!=0||bytes+n>0x7fffffffL-44)throw new IOException("Giới hạn PCM");out.write(b,0,n);bytes+=n;}
 private void le(long value,int count)throws IOException{for(int i=0;i<count;i++)out.write((int)(value>>>(8*i))&255);}
 private void header()throws IOException{out.seek(0);out.writeBytes("RIFF");le(bytes+36,4);out.writeBytes("WAVEfmt ");le(16,4);le(1,2);le(channels,2);le(rate,4);le(rate*channels*2L,4);le(channels*2,2);le(16,2);out.writeBytes("data");le(bytes,4);out.seek(44+bytes);}
 public void close()throws IOException{if(closed)return;closed=true;header();out.getFD().sync();out.close();}
 static int[] info(File file)throws IOException{try(RandomAccessFile r=new RandomAccessFile(file,"r")){if(r.readInt()!=0x52494646)throw new IOException("Không phải WAV PCM");r.seek(20);if(Short.reverseBytes(r.readShort())!=1)throw new IOException("WAV nén không hỗ trợ");int channels=Short.reverseBytes(r.readShort()),rate=Integer.reverseBytes(r.readInt());r.seek(34);if(Short.reverseBytes(r.readShort())!=16||r.readInt()!=0x64617461||channels<1||channels>2)throw new IOException("Cần PCM16 một hoặc hai kênh");return new int[]{rate,channels};}}
}
