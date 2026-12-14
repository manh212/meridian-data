package vn.ghiam.cuocgoi;

import android.content.Context;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

final class Capture implements Runnable {
    interface Listener{void ended(Capture capture,String result);}
    final boolean automatic;final String label,kind;
    final List<String> saved=new ArrayList<>();
    private final Context context;private final RecordingStore store;private final AudioInputs.Input input;private final Listener listener;
    private final Thread worker;private final int rate,bitrate;private final double gain;private final String extension;
    private final SpeechDsp speech;
    private boolean usedSpeakerMic;
    private final long maximum,splitBytes;private long segmentBytes,bytes;private int peak,partIndex;private String id;private File part;private PcmOutput output;private JSONObject metadata;
    volatile boolean running=true,paused;
    Capture(Context c,boolean auto,String name,String mode,Listener callback)throws Exception{this(c,auto,name,mode,"call",null,callback);}
    Capture(Context c,boolean auto,String name,String mode,String type,AudioInputs.Input supplied,Listener callback)throws Exception{
        context=c;automatic=auto;label=name;kind=type;listener=callback;store=new RecordingStore(c);
        if(store.dir.getUsableSpace()<20*1024*1024)throw new IOException("Cần ít nhất 20 MB chỗ trống");
        input=supplied!=null?supplied:("audio".equals(kind)?AudioInputs.microphone(c):AudioInputs.open(c,mode));rate=input.sampleRate();
        android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);int db=p.getInt("audio".equals(kind)?"audio_gain":"call_gain",0);gain=Math.pow(10,db/20.0);
        speech="call".equals(kind)?new SpeechDsp(rate,1,SpeechDsp.call(c)):null;maximum=MediaPrefs.limit(c,kind);extension="call".equals(kind)?CallOutput.format(c):MediaPrefs.extension(c,false);
        bitrate="call".equals(kind)?CallOutput.bitrate(c):p.getInt("audio_bitrate",128)*1000;
        int split=p.getInt("audio_split_seconds",0);splitBytes="audio".equals(kind)&&supplied==null&&split>0?(long)split*rate*2L:0;
        DebugJournal.event("capture.open","kind="+kind+"; automatic="+automatic+"; supplied="+(supplied!=null)+"; rate="+rate+"; "+AudioDiagnostics.settings(c));
        worker=new Thread(this,"GhiAm-Audio");
    }
    boolean directCall(){return input.directCall();}
    String sourceLabel(){return input.label();}
    private Runnable firstFrame;
    void onFirstFrame(Runnable callback){firstFrame = callback;}
    void start(){worker.start();}void stop(){running=false;input.stop();}void cancel(){running=false;try{input.close();}catch(Throwable ignored){}}long duration(){return bytes*1000/(rate*2L);}
    List<String> savedIds(){return new ArrayList<>(saved);}
    private void openPart()throws Exception{
        id=UUID.randomUUID().toString();part=new File(store.dir,id+"."+extension+".part");segmentBytes=0;peak=0;partIndex++;
        metadata=new JSONObject().put("id",id).put("created",System.currentTimeMillis()).put("title",label+(splitBytes>0?" (phần "+partIndex+")":"")).put("kind",kind).put("automatic",automatic).put("source",input.label()).put("sample_rate",rate).put("extension",extension).put("duration",0);
        store.save(metadata);output=PcmOutput.create(part,rate,extension,bitrate);
    }
    private void closePart(String error)throws Exception{
        if (usedSpeakerMic && metadata != null) metadata.put("speaker_mic", true);
        if(output!=null){output.close();output=null;}
        if(segmentBytes>0&&part.renameTo(store.file(id,extension))){store.save(metadata.put("duration",segmentBytes*1000/(rate*2L)).put("peak",peak).put("quiet",peak<32).put("error",error));saved.add(id);}else{part.delete();store.meta(id).delete();}
    }
    public void run(){String error="";try{openPart();byte[] buffer=new byte[4096];long lastStorage=SystemClock.elapsedRealtime();int empty=0;
        while(running){int n=input.read(buffer);if(n<0){if(running)throw new IOException("Nguồn âm thanh ngừng trả dữ liệu");break;}n&=~1;if(n==0){if(++empty>100)throw new IOException("Nguồn không trả âm thanh");Thread.sleep(10);continue;}empty=0;
            if(!paused){
                // Avoid gating quiet far-end speech or pumping the gain on loudspeaker.
                if (input.speakerMic()) {
                    usedSpeakerMic = true;
                    if (gain != 1) WavEdits.gain(buffer, n, gain);
                } else if (speech != null) speech.process(buffer, n);
                else if (gain != 1) WavEdits.gain(buffer, n, gain);
                int offset=0;while(offset<n&&running){long remaining=splitBytes>0?splitBytes-segmentBytes:n-offset;if(maximum>0)remaining=Math.min(remaining,maximum*rate*2/1000-bytes);int count=(int)Math.min(n-offset,remaining)&~1;if(count<=0){if(maximum>0&&duration()>=maximum){running=false;error="Đã dừng theo thời gian đã chọn";break;}closePart("");openPart();continue;}
                byte[] data=offset==0&&count==n?buffer:Arrays.copyOfRange(buffer,offset,offset+count);for(int i=0;i<count;i+=2)peak=Math.max(peak,Math.abs((short)((data[i]&255)|(data[i+1]<<8))));output.write(data,count);bytes+=count;segmentBytes+=count;offset+=count;
                if(firstFrame!=null){firstFrame.run();firstFrame=null;}
                if(maximum>0&&duration()>=maximum){running=false;error="Đã dừng theo thời gian đã chọn";break;}
            }}
            long now=SystemClock.elapsedRealtime();if(now-lastStorage>3000){lastStorage=now;if(store.dir.getUsableSpace()<10*1024*1024){error="Đã dừng vì gần hết bộ nhớ";break;}}
        }
    }catch(Throwable e){DebugJournal.failure("capture",e);if(running)error="Không tiếp tục ghi được: "+e.getMessage();}
    finally{running=false;try{input.close();}catch(Throwable ignored){}try{if(part!=null)closePart(error);}catch(Exception e){try{if(output!=null)output.close();}catch(Exception ignored){}error="Không hoàn tất tệp: "+e.getMessage();}DebugJournal.event("capture.finish","kind="+kind+"; duration_ms="+duration()+"; saved="+saved.size()+"; has_error="+!error.isEmpty());listener.ended(this,saved.isEmpty()?(error.isEmpty()?"Chưa thu được dữ liệu":error):(error.isEmpty()?"Đã lưu "+saved.size()+" tệp":error));}}
}
