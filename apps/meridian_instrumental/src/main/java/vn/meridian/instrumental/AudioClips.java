package vn.meridian.instrumental;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import java.io.*;
import java.nio.*;

final class AudioClips {
    static native boolean insert(long handle,String file,long start,long duration,int rate,float gain,float pan,double skip);
    static void schedule(long h,ArrangementProject.NoteEvent n,long start,long duration,int rate,float gain,float pan,double extra){
        if(!insert(h,n.audio,start,duration,rate,gain,pan,n.trim+extra))throw new IllegalStateException("Không đọc được đoạn âm thanh");
    }

    static double decode(Context context,Uri uri,File dest) throws IOException{
        MediaExtractor ex=new MediaExtractor();
        MediaCodec decoder=null;
        boolean done=false;
        try(RandomAccessFile out=new RandomAccessFile(dest,"rw")){
            if("file".equals(uri.getScheme()))ex.setDataSource(uri.getPath());
            else ex.setDataSource(context,uri,null);
            MediaFormat fmt=null;
            for(int k=0;k<ex.getTrackCount();k++){
                MediaFormat f=ex.getTrackFormat(k);
                if(f.getString(MediaFormat.KEY_MIME).startsWith("audio/")){fmt=f;ex.selectTrack(k);break;}
            }
            if(fmt==null)throw new IOException("Không có âm thanh");
            decoder=MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            decoder.configure(fmt,null,null,0);decoder.start();
            int channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT),sr=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            out.seek(8);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean eos=false;
            int waits=0;
            while(!done){
                if(Thread.currentThread().isInterrupted()||++waits>500)throw new IOException("Đã ngừng giải mã");
                if(!eos){
                    int i=decoder.dequeueInputBuffer(5000);
                    if(i>=0){
                        ByteBuffer buf=decoder.getInputBuffer(i);buf.clear();
                        int n=ex.readSampleData(buf,0);eos=n<0;
                        decoder.queueInputBuffer(i,0,Math.max(0,n),Math.max(0,ex.getSampleTime()),eos?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                        if(!eos)ex.advance();
                    }
                }
                int i=decoder.dequeueOutputBuffer(info,10000);
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat f=decoder.getOutputFormat();channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);sr=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if(channels<1||channels>2||(f.containsKey("pcm-encoding")&&f.getInteger("pcm-encoding")!=2))throw new IOException("Cần âm thanh mono hoặc stereo 16 bit");
                }else if(i>=0){
                    waits=0;
                    if(info.size>0){
                        ByteBuffer pcm=decoder.getOutputBuffer(i);pcm.position(info.offset);pcm.limit(info.offset+info.size);
                        while(pcm.hasRemaining())out.getChannel().write(pcm);
                        if(out.length()>1024L*1024*1024)throw new IOException("Đoạn giải mã vượt 1 GB");
                    }
                    decoder.releaseOutputBuffer(i,false);
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
                }
            }
            if(out.length()<16||sr<8000||channels<1||channels>2)throw new IOException("Tệp không hợp lệ");
            out.seek(0);out.writeInt(Integer.reverseBytes(sr));out.writeInt(Integer.reverseBytes(channels));
            done=true;return (out.length()-8)/(2.*sr*channels);
        }finally{
            if(decoder!=null)decoder.release();ex.release();if(!done)dest.delete();
        }
    }
}
