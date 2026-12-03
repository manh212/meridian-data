package vn.ghiam.cuocgoi;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

public final class WavFile implements AutoCloseable {
    private final RandomAccessFile out;
    private final int rate;
    private long size;
    public WavFile(File file,int sampleRate) throws IOException { rate=sampleRate; out=new RandomAccessFile(file,"rw"); out.setLength(0); header(out,0,rate); }
    public synchronized void write(byte[] data,int n) throws IOException {
        if (n < 0 || n > data.length || n % 2 != 0) throw new IOException("Dữ liệu PCM không hợp lệ");
        if (size + n > 0x7fffffffL - 44) throw new IOException("Bản ghi đạt giới hạn WAV");
        out.write(data,0,n); size+=n;
    }
    public long bytes() { return size; }
    public synchronized void close() throws IOException { header(out,size,rate); out.getFD().sync(); out.close(); }
    private static void le(RandomAccessFile f,long value,int count) throws IOException { for(int i=0;i<count;i++) f.write((int)(value >>> (8*i)) & 255); }
    private static void header(RandomAccessFile f,long bytes,int rate) throws IOException {
        f.seek(0); f.writeBytes("RIFF");le(f,bytes+36,4);f.writeBytes("WAVEfmt ");le(f,16,4);le(f,1,2);le(f,1,2);
        le(f,rate,4);le(f,rate*2L,4);le(f,2,2);le(f,16,2);f.writeBytes("data");le(f,bytes,4);f.seek(44+bytes);
    }
    public static boolean recover(File file,int rate) throws IOException {
        if(file.length()<=44) return false;
        try(RandomAccessFile f=new RandomAccessFile(file,"rw")) {
            byte[] magic=new byte[4];f.readFully(magic);if(!new String(magic,"US-ASCII").equals("RIFF"))return false;
            f.seek(8);f.readFully(magic);if(!new String(magic,"US-ASCII").equals("WAVE"))return false;
            f.seek(12);if(f.readInt()!=0x666d7420||Integer.reverseBytes(f.readInt())!=16||Short.reverseBytes(f.readShort())!=1||Short.reverseBytes(f.readShort())!=1)return false;
            int storedRate=Integer.reverseBytes(f.readInt());f.seek(34);if(Short.reverseBytes(f.readShort())!=16||f.readInt()!=0x64617461||storedRate<8000||storedRate>192000)return false;rate=storedRate;
            long bytes=(f.length()-44)&~1L;f.setLength(bytes+44);header(f,bytes,rate);return true;
        }
    }
}
