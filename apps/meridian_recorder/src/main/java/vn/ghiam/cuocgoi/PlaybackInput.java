package vn.ghiam.cuocgoi;

import android.annotation.SuppressLint;
import android.content.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;

final class PlaybackInput implements AudioInputs.Input {
    private final AudioDiagnostics diagnostics=new AudioDiagnostics("playback_capture");private AudioRecord record;private final MediaProjection projection;private final boolean ownsProjection;private volatile boolean closed;private final int rate;
    public int sampleRate(){return rate;}
    PlaybackInput(Context context,Intent request)throws Exception{
        this(context,((MediaProjectionManager)context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(request.getIntExtra("resultCode",-1),request.getParcelableExtra("projection")),context.getSharedPreferences("recorder",0).getInt("audio_rate",16000),true);
    }
    @SuppressLint("MissingPermission")
    PlaybackInput(Context context,MediaProjection value,int sampleRate,boolean owner)throws Exception{
        if(Build.VERSION.SDK_INT<29)throw new UnsupportedOperationException("Âm thanh thiết bị cần Android 10 trở lên");
        if(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("Chưa có quyền micro");
        rate=sampleRate;projection=value;ownsProjection=owner;if(projection==null)throw new IllegalStateException("Chưa cho phép chia sẻ âm thanh");
        projection.registerCallback(new MediaProjection.Callback(){public void onStop(){DebugJournal.event("projection.stop", "stopped=true");stop();}},new Handler(Looper.getMainLooper()));
        String stage="configuration";
        try{
            // Explicit VOICE_COMMUNICATION matching requires a system-only permission
            // and can reject the entire policy, including otherwise capturable media.
            AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .excludeUid(android.os.Process.myUid()).build();
            stage="format";
            AudioFormat format=new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
            stage="audio_record_build";
            record=new AudioRecord.Builder().setAudioFormat(format)
                    .setBufferSizeInBytes(Math.max(32768,AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)*4))
                    .setAudioPlaybackCaptureConfig(config).build();
            stage="audio_record_start";
            record.startRecording();
            if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("Không mở được âm thanh thiết bị");
            DebugJournal.event("playback.open","stage=ready; rate="+rate);
        }catch(Throwable e){
            DebugJournal.event("playback.open","stage="+stage+"; error="+e.getClass().getSimpleName());
            if(record!=null)try{record.release();}catch(RuntimeException ignored){}
            if(ownsProjection)try{projection.stop();}catch(RuntimeException ignored){}
            throw e;
        }
    }
    public int read(byte[] buffer){int count=closed?-1:record.read(buffer,0,buffer.length);diagnostics.read(buffer,count,record);return count;}
    public void stop(){if(closed)return;closed=true;try{if(record!=null)record.stop();}catch(Exception ignored){}}
    public void close(){stop();if(record!=null){record.release();record=null;}if(ownsProjection)projection.stop();}
    public String label(){return "Âm thanh thiết bị";}
    static AudioInputs.Input mix(AudioInputs.Input system,AudioInputs.Input microphone){return new AudioInputs.Input(){private byte[] mic=new byte[4096];public int read(byte[] buffer)throws Exception{int n=system.read(buffer);if(n<=0)return n;if(mic.length!=n)mic=new byte[n];int m=microphone.read(mic);if(m<0)throw new java.io.IOException("Micro ngừng trả dữ liệu");for(int i=0;i+1<n;i+=2){int a=(short)((buffer[i]&255)|(buffer[i+1]<<8));int b=i+1<m?(short)((mic[i]&255)|(mic[i+1]<<8)):0;int sample=Math.max(-32768,Math.min(32767,a+b));buffer[i]=(byte)sample;buffer[i+1]=(byte)(sample>>8);}return n;}public void stop(){system.stop();microphone.stop();}public void close(){system.close();microphone.close();}public int sampleRate(){return system.sampleRate();}public boolean directCall(){return system.directCall();}public String label(){return system.label()+" + "+microphone.label();}};}
}
