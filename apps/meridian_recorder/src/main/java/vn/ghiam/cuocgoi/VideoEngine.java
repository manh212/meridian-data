package vn.ghiam.cuocgoi;

import android.content.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.Surface;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Encodes a camera or MediaProjection surface and optional microphone/playback PCM into one container. */
final class VideoEngine {
    interface Listener{void ended(String result);default void ready(){}}
    private final Context context;private final RecordingStore store;private final Listener listener;private final Handler main=new Handler(Looper.getMainLooper());
    private final String id=UUID.randomUUID().toString();private File part;private JSONObject metadata;private String extension,error="";
    private volatile boolean running=true,paused,started,requestSync,waitSync;private volatile long began,pauseAt,pausedTime;
    private MediaCodec videoCodec,audioCodec;private MediaProjection projection;private VirtualDisplay display;private Surface surface;private CameraFeed camera;private AudioInputs.Input audioInput;private Thread worker,audioWorker;private Mux mux;
    private int width,height,fps,audioRate;private long audioSamples,originUs=-1,lastVideoPts=-1;private volatile long finalDuration=-1;private boolean saved;
    VideoEngine(Context c,Listener l){context=c;store=new RecordingStore(c);listener=l;}
    String id(){return id;}boolean saved(){return saved;}
    long duration(){if(finalDuration>=0)return finalDuration;return started?Math.max(0,(paused?pauseAt:SystemClock.elapsedRealtime())-began-pausedTime):0;}
    void start(Intent request){worker=new Thread(()->run(request),"GhiAm-Video");worker.start();}
    Boolean togglePause(){if(!started||!running)return null;synchronized(this){if(paused){pausedTime+=SystemClock.elapsedRealtime()-pauseAt;paused=false;requestSync=true;}else{pauseAt=SystemClock.elapsedRealtime();paused=true;waitSync=true;}}return paused;}
    void stop(String message){if(started&&finalDuration<0)finalDuration=duration();if(message!=null&&!message.isEmpty())error=message;running=false;if(audioInput!=null)audioInput.stop();}
    private void run(Intent request){try{
        if(store.dir.getUsableSpace()<30*1024*1024)throw new IOException("Cần ít nhất 30 MB chỗ trống");
        android.content.SharedPreferences p=context.getSharedPreferences("recorder",0);int mode=request.getIntExtra("video_mode",request.getBooleanExtra("screen",false)?0:1),audioType=p.getInt("video_audio_type",request.getBooleanExtra("mic",true)?1:0);boolean screen=mode!=1,combined=mode==2,systemAudio=audioType>=2;
        extension=MediaPrefs.extension(context,true);String mime=p.getString("video_encoder","video/avc");if("webm".equals(extension))mime=MediaFormat.MIMETYPE_VIDEO_VP8;if("3gp".equals(extension))mime=MediaFormat.MIMETYPE_VIDEO_AVC;
        int cap=p.getInt("video_height",720);fps=p.getInt("video_fps",30);int orientation=0;
        if(!screen||combined){camera=new CameraFeed(context,p.getBoolean("front",false),request.getIntExtra("rotation",0),cap,fps,text->stop(text));if(!screen){width=camera.size.getWidth();height=camera.size.getHeight();fps=camera.fps;orientation=camera.orientation;}}
        if(screen){android.util.DisplayMetrics metrics=context.getResources().getDisplayMetrics();int longEdge=Math.min(Math.max(metrics.widthPixels,metrics.heightPixels),cap*16/9);String ratio=p.getString("video_ratio","auto");float aspect="16:9".equals(ratio)?16f/9:"9:16".equals(ratio)?9f/16:"4:3".equals(ratio)?4f/3:"1:1".equals(ratio)?1:metrics.widthPixels/(float)metrics.heightPixels;if(aspect>=1){width=longEdge&~1;height=((int)(longEdge/aspect))&~1;}else{height=longEdge&~1;width=((int)(longEdge*aspect))&~1;}}
        part=new File(store.dir,id+"."+extension+".part");metadata=new JSONObject().put("id",id).put("created",System.currentTimeMillis()).put("kind","video").put("extension",extension).put("title",combined?"Màn hình kèm camera":screen?"Quay màn hình":"Quay video").put("source",combined?"Màn hình + camera":screen?"Màn hình":"Camera").put("width",width).put("height",height).put("fps",fps).put("encoder",mime).put("audio_type",audioType).put("duration",0);store.save(metadata);
        int format="webm".equals(extension)?MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM:"3gp".equals(extension)&&Build.VERSION.SDK_INT>=26?MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP:MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4;
        mux=new Mux(part,format,audioType!=0,orientation);videoCodec=MediaCodec.createEncoderByType(mime);MediaFormat videoFormat=MediaFormat.createVideoFormat(mime,width,height);videoFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);videoFormat.setInteger(MediaFormat.KEY_BIT_RATE,p.getInt("video_mbps",4)*1_000_000);videoFormat.setInteger(MediaFormat.KEY_FRAME_RATE,fps);videoFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);videoCodec.configure(videoFormat,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);surface=videoCodec.createInputSurface();videoCodec.start();
        if(screen||systemAudio){projection=((MediaProjectionManager)context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(request.getIntExtra("resultCode",-1),request.getParcelableExtra("projection"));if(projection==null)throw new IOException("Chưa được chia sẻ màn hình hoặc âm thanh");projection.registerCallback(new MediaProjection.Callback(){public void onStop(){stop("");}},main);}
        if(!running)throw new IOException("Đã hủy quay");
        if(audioType!=0){audioRate="webm".equals(extension)?48000:p.getInt("video_audio_rate",44100);String audioMime="webm".equals(extension)?MediaFormat.MIMETYPE_AUDIO_OPUS:MediaFormat.MIMETYPE_AUDIO_AAC;audioCodec=MediaCodec.createEncoderByType(audioMime);MediaFormat audioFormat=MediaFormat.createAudioFormat(audioMime,audioRate,1);audioFormat.setInteger(MediaFormat.KEY_BIT_RATE,p.getInt("video_audio_kbps",96)*1000);audioFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,16384);if(MediaFormat.MIMETYPE_AUDIO_AAC.equals(audioMime))audioFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);audioCodec.configure(audioFormat,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);audioCodec.start();
            if(systemAudio){audioInput=new PlaybackInput(context,projection,audioRate,false);if(audioType==3)try{audioInput=PlaybackInput.mix(audioInput,AudioInputs.microphone(context,audioRate,"video"));}catch(Exception e){audioInput.close();throw e;}}
            else audioInput=AudioInputs.microphone(context,audioRate,"video");metadata.put("audio_source",audioInput.label()).put("audio_sample_rate",audioRate).put("audio_bitrate",p.getInt("video_audio_kbps",96)*1000);
        }
        if(!running)throw new IOException("Đã hủy quay");began=SystemClock.elapsedRealtime();started=true;main.post(listener::ready);
        if(audioInput!=null){audioWorker=new Thread(this::audioLoop,"GhiAm-VideoAudio");audioWorker.start();}
        if(screen)display=projection.createVirtualDisplay("Ghi âm cuộc gọi",width,height,context.getResources().getDisplayMetrics().densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,surface,null,main);
        if(camera!=null){if(combined)camera.overlay();else camera.direct(surface);}
        long lastSpace=began,limit=MediaPrefs.limit(context,"video");while(running){if(requestSync){requestSync=false;try{Bundle b=new Bundle();b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);videoCodec.setParameters(b);}catch(Exception ignored){}}drainVideo(false);if(limit>0&&duration()>=limit){error="Đã dừng theo thời gian đã chọn";break;}long now=SystemClock.elapsedRealtime();if(now-lastSpace>2000){lastSpace=now;if(store.dir.getUsableSpace()<15*1024*1024){error="Đã dừng vì gần hết bộ nhớ";break;}}}
    }catch(Throwable e){DebugJournal.failure("video",e);error="Không hoàn tất quay: "+e.getMessage();}
    finally{if(finalDuration<0)finalDuration=duration();running=false;if(audioInput!=null)audioInput.stop();if(camera!=null)camera.close();if(display!=null){display.release();display=null;}
        if(videoCodec!=null){try{videoCodec.signalEndOfInputStream();drainVideo(true);}catch(Exception ignored){}}
        if(audioWorker!=null)try{audioWorker.join(5000);}catch(InterruptedException ignored){}
        if(audioInput!=null)try{audioInput.close();}catch(Exception ignored){}
        try{if(mux!=null&&mux.finish()&&part!=null&&RecordingStore.validVideo(part)&&part.renameTo(store.file(id,extension))){store.save(metadata.put("duration",Math.max(1,duration())).put("error",error));saved=true;}else if(part!=null){part.delete();store.meta(id).delete();}}catch(Exception e){error="Không lưu được video: "+e.getMessage();}
        release(videoCodec);release(audioCodec);if(surface!=null)surface.release();if(projection!=null)projection.stop();String result=saved?(error.isEmpty()?"Đã lưu video":error):(error.isEmpty()?"Chưa thu được video":error);main.post(()->listener.ended(result));}
    }
    private void release(MediaCodec codec){if(codec!=null){try{codec.stop();}catch(Exception ignored){}try{codec.release();}catch(Exception ignored){}}}
    private void drainVideo(boolean ending)throws Exception{
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int empty=0;
        while(true){int index=videoCodec.dequeueOutputBuffer(info,ending?10000:10000);if(index==MediaCodec.INFO_TRY_AGAIN_LATER){if(!ending||++empty>100)return;continue;}if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){mux.format(false,videoCodec.getOutputFormat());continue;}if(index<0)continue;ByteBuffer buffer=videoCodec.getOutputBuffer(index);boolean config=(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0;
            if(buffer!=null&&info.size>0&&!config&&originUs<0)originUs=info.presentationTimeUs;
            if(buffer!=null&&info.size>0&&!config&&!paused){boolean key=(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0;if(!waitSync||key){waitSync=false;long pts=Math.max(lastVideoPts+1,Math.max(0,info.presentationTimeUs-originUs-pausedTime*1000));lastVideoPts=pts;MediaCodec.BufferInfo sample=new MediaCodec.BufferInfo();sample.set(info.offset,info.size,pts,info.flags);mux.sample(false,buffer,sample);}}
            boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;videoCodec.releaseOutputBuffer(index,false);if(eos||!ending)return;
        }
    }
    private void audioLoop(){try{byte[] bytes=new byte[4096];while(running){int count=audioInput.read(bytes);if(count<0){if(running)throw new IOException("Nguồn âm thanh dừng");break;}count&=~1;if(count<=0||paused)continue;int at=0;while(at<count&&running){int input=audioCodec.dequeueInputBuffer(10000);if(input>=0){ByteBuffer buffer=audioCodec.getInputBuffer(input);if(buffer==null)throw new IOException("Không có bộ đệm âm thanh");int n=Math.min(buffer.capacity(),count-at)&~1;buffer.clear();buffer.put(bytes,at,n);audioCodec.queueInputBuffer(input,0,n,audioSamples*1_000_000/audioRate,0);audioSamples+=n/2;at+=n;}drainAudio(false);}}
        int index=-1;for(int attempt=0;attempt<100&&index<0;attempt++){index=audioCodec.dequeueInputBuffer(10000);if(index<0)drainAudio(false);}if(index>=0){audioCodec.queueInputBuffer(index,0,0,audioSamples*1_000_000/audioRate,MediaCodec.BUFFER_FLAG_END_OF_STREAM);drainAudio(true);}
    }catch(Throwable e){if(running)stop("Không thu được âm thanh video: "+e.getMessage());}}
    private void drainAudio(boolean ending)throws Exception{MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int empty=0;while(true){int index=audioCodec.dequeueOutputBuffer(info,ending?10000:0);if(index==MediaCodec.INFO_TRY_AGAIN_LATER){if(!ending||++empty>100)return;continue;}if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){mux.format(true,audioCodec.getOutputFormat());continue;}if(index<0)continue;ByteBuffer buffer=audioCodec.getOutputBuffer(index);if(buffer!=null&&info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)mux.sample(true,buffer,info);boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;audioCodec.releaseOutputBuffer(index,false);if(eos)return;}}
    private static final class Mux {
        final MediaMuxer writer;final boolean audio;int videoTrack=-1,audioTrack=-1;boolean started,closed;long buffered;final List<Packet> pending=new ArrayList<>();
        Mux(File file,int format,boolean hasAudio,int orientation)throws Exception{writer=new MediaMuxer(file.getAbsolutePath(),format);audio=hasAudio;if(format==MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)writer.setOrientationHint(orientation);}
        synchronized void format(boolean sound,MediaFormat format){if(closed)return;if(sound){if(audioTrack<0)audioTrack=writer.addTrack(format);}else if(videoTrack<0)videoTrack=writer.addTrack(format);if(!started&&videoTrack>=0&&(!audio||audioTrack>=0)){writer.start();started=true;Collections.sort(pending,(a,b)->Long.compare(a.info.presentationTimeUs,b.info.presentationTimeUs));for(Packet packet:pending)write(packet);pending.clear();buffered=0;}}
        synchronized void sample(boolean sound,ByteBuffer bytes,MediaCodec.BufferInfo info)throws IOException{if(closed)return;ByteBuffer copy=ByteBuffer.allocate(info.size);ByteBuffer source=bytes.duplicate();source.position(info.offset);source.limit(info.offset+info.size);copy.put(source);copy.flip();MediaCodec.BufferInfo value=new MediaCodec.BufferInfo();value.set(0,info.size,info.presentationTimeUs,info.flags);Packet packet=new Packet(sound,copy,value);if(started)write(packet);else{buffered+=info.size;if(buffered>8*1024*1024)throw new IOException("Nguồn hình hoặc âm chưa sẵn sàng");pending.add(packet);}}
        private void write(Packet packet){writer.writeSampleData(packet.audio?audioTrack:videoTrack,packet.data,packet.info);}
        synchronized boolean finish(){if(closed)return false;closed=true;boolean valid=started;try{if(started)writer.stop();}catch(Exception e){valid=false;}finally{writer.release();}return valid;}
        static final class Packet{final boolean audio;final ByteBuffer data;final MediaCodec.BufferInfo info;Packet(boolean a,ByteBuffer b,MediaCodec.BufferInfo i){audio=a;data=b;info=i;}}
    }
}
