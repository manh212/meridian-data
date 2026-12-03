package vn.ghiam.cuocgoi;

import java.io.*;

/** Lossless time selection for the app's mono PCM16 WAV files. Originals are never opened for writing. */
public final class WavEdits {
    public static final class Info {
        public final int rate;public final long bytes;
        Info(int r,long b){rate=r;bytes=b;}
        public long duration(){return bytes*1000/(rate*2L);}
    }
    public static Info inspect(File file)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            if(in.length()<44||in.readInt()!=0x52494646)throw new IOException("Không phải tệp WAV PCM");
            in.seek(8);if(in.readInt()!=0x57415645||in.readInt()!=0x666d7420||Integer.reverseBytes(in.readInt())!=16)throw new IOException("Chưa hỗ trợ cấu trúc WAV này");
            if(Short.reverseBytes(in.readShort())!=1||Short.reverseBytes(in.readShort())!=1)throw new IOException("Cần WAV PCM đơn kênh");
            int rate=Integer.reverseBytes(in.readInt());in.seek(34);if(Short.reverseBytes(in.readShort())!=16||in.readInt()!=0x64617461||rate<8000||rate>192000)throw new IOException("Cần PCM 16 bit");
            long bytes=(Integer.reverseBytes(in.readInt())&0xffffffffL);if(bytes>in.length()-44||(bytes&1)!=0)throw new IOException("Tệp WAV chưa hoàn tất");return new Info(rate,bytes);
        }
    }
    public static void gain(byte[] buffer,int count,double factor){
        for(int i=0;i+1<count;i+=2){int value=(short)((buffer[i]&255)|(buffer[i+1]<<8));int out=(int)Math.max(-32768,Math.min(32767,Math.round(value*factor)));buffer[i]=(byte)out;buffer[i+1]=(byte)(out>>8);}
    }
    public static long render(File source,File destination,long fromMs,long untilMs,double db,boolean normalize)throws IOException{
        if(source.getCanonicalPath().equals(destination.getCanonicalPath()))throw new IOException("Cần lưu thành bản sao");
        Info info=inspect(source);if(fromMs<0||untilMs<=fromMs||untilMs>info.duration())throw new IOException("Khoảng cắt chưa hợp lệ");
        if((Double.isNaN(db)||Double.isInfinite(db))||db < -24||db>24)throw new IOException("Mức âm lượng chưa hợp lệ");
        long start=fromMs*info.rate/1000*2,end=untilMs==info.duration()?info.bytes:Math.min(info.bytes,untilMs*info.rate/1000*2),length=end-start;
        if(length<2)throw new IOException("Khoảng âm thanh quá ngắn");
        if(destination.getParentFile().getUsableSpace()<length+20*1024*1024)throw new IOException("Không đủ chỗ lưu bản sao");
        double factor=Math.pow(10,db/20);byte[] buffer=new byte[16384];
        try(RandomAccessFile in=new RandomAccessFile(source,"r")){
            if(normalize){int peak=0;in.seek(44+start);long left=length;while(left>0){int n=(int)Math.min(buffer.length,left);in.readFully(buffer,0,n);for(int j=0;j<n;j+=2)peak=Math.max(peak,Math.abs((short)((buffer[j]&255)|(buffer[j+1]<<8))));left-=n;}if(peak>0)factor*=31128.0/peak;}
            in.seek(44+start);try(WavFile out=new WavFile(destination,info.rate)){long left=length;while(left>0){int n=(int)Math.min(buffer.length,left);in.readFully(buffer,0,n);gain(buffer,n,factor);out.write(buffer,n);left-=n;}}
        }catch(IOException e){destination.delete();throw e;}
        return length*1000/(info.rate*2L);
    }
}
