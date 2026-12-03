package vn.ghiam.cuocgoi;

import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;

/** PCM16-mono input; WAV preserves samples, AAC creates a real MPEG-4 audio track. */
interface PcmOutput extends AutoCloseable {
    void write(byte[] bytes,int count)throws Exception;
    void close()throws Exception;
    static PcmOutput create(File file,int rate,String extension,int bitrate)throws Exception{
        if("m4a".equals(extension))return new AacOutput(file,rate,bitrate);
        WavFile wav=new WavFile(file,rate);return new PcmOutput(){public void write(byte[] bytes,int count)throws Exception{wav.write(bytes,count);}public void close()throws Exception{wav.close();}};
    }
}
final class AacOutput implements PcmOutput {
    private final MediaCodec codec;private final MediaMuxer muxer;private final int rate;private int track=-1;private boolean muxing,closed;private long samples;
    AacOutput(File file,int rate,int bitrate)throws Exception{
        this.rate=rate;codec=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);MediaMuxer next=null;
        try{MediaFormat format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,rate,1);format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);format.setInteger(MediaFormat.KEY_BIT_RATE,Math.max(32000,Math.min(256000,bitrate)));format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,16384);codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);next=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);codec.start();muxer=next;}catch(Exception e){codec.release();if(next!=null)next.release();throw e;}
    }
    public void write(byte[] bytes,int count)throws Exception{
        int offset=0;while(offset<count){int index=codec.dequeueInputBuffer(10000);if(index>=0){ByteBuffer input=codec.getInputBuffer(index);if(input==null)throw new IOException("Không có bộ đệm AAC");int n=Math.min(input.capacity(),count-offset)&~1;input.clear();input.put(bytes,offset,n);codec.queueInputBuffer(index,0,n,samples*1_000_000/rate,0);samples+=n/2;offset+=n;}drain(false);}
    }
    private boolean drain(boolean finishing)throws Exception{
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int empty=0;
        while(true){int index=codec.dequeueOutputBuffer(info,finishing?10000:0);if(index==MediaCodec.INFO_TRY_AGAIN_LATER){if(!finishing||++empty>100)return false;continue;}if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(muxing)throw new IOException("Định dạng AAC thay đổi");track=muxer.addTrack(codec.getOutputFormat());muxer.start();muxing=true;continue;}if(index<0)continue;ByteBuffer output=codec.getOutputBuffer(index);if(output!=null&&info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){if(!muxing)throw new IOException("AAC chưa sẵn sàng");output.position(info.offset);output.limit(info.offset+info.size);muxer.writeSampleData(track,output,info);}boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(index,false);if(eos)return true;}
    }
    public void close()throws Exception{
        if(closed)return;closed=true;Exception error=null;
        try{int index=-1;for(int n=0;n<100&&index<0;n++){index=codec.dequeueInputBuffer(10000);if(index<0)drain(false);}if(index<0)throw new IOException("AAC không kết thúc được");codec.queueInputBuffer(index,0,0,samples*1_000_000/rate,MediaCodec.BUFFER_FLAG_END_OF_STREAM);if(!drain(true))throw new IOException("AAC chưa xuất hết dữ liệu");if(muxing)muxer.stop();}catch(Exception e){error=e;}finally{try{codec.stop();}catch(Exception ignored){}codec.release();muxer.release();}if(error!=null)throw error;
    }
}
