package vn.ghiam.cuocgoi;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import com.catalinagroup.callrecorder.service.recorders.AndroidAudioRecord;
import java.io.IOException;

public final class AudioInputs {
    public static final int RATE=16000;
    public interface Input extends AutoCloseable, CallInputOptions.Stream { int read(byte[] bytes) throws Exception; void stop(); void close(); String label(); default int sampleRate(){return RATE;} default boolean directCall(){return false;} default boolean speakerMic(){return false;} }
    public static Input open(Context context,String mode) throws Exception {
        if ("AUTO".equals(mode)) return automatic(context);
        if(CallInputOptions.remote(mode)){android.media.AudioManager audio=(android.media.AudioManager)context.getSystemService(Context.AUDIO_SERVICE);int source=CallInputOptions.remoteSource(mode,audio==null?0:audio.getMode());return AudioDiagnostics.observe(remote(source),"shell_"+source,null);}
        final int source="MIC".equals(mode)?1:"CALL".equals(mode)?4:"COMMUNICATION".equals(mode)?7:6;
        if("NATIVE".equals(mode)) {
            try { return AudioDiagnostics.observe(nativeInput(context,source),"native_"+source,null); }
            catch(Throwable e) { DebugJournal.failure("native_source",e);throw new IOException("Bộ ghi tương thích chưa mở được trên máy này",e); }
        }
        try { return platform(source); }
        catch(IOException e) {
            DebugJournal.failure("platform_source_"+source,e);
            if ("CALL".equals(mode)) throw e;
            if(source!=1) return platform(1);
            throw e;
        }
    }
    private static Input automatic(Context context) throws IOException {
        android.media.AudioManager audio = (android.media.AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        boolean cellular = audio != null && audio.getMode() == android.media.AudioManager.MODE_IN_CALL;
        boolean privileged = context.checkSelfPermission("android.permission.CAPTURE_AUDIO_OUTPUT")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        DebugJournal.event("call.auto", "cellular=" + cellular + "; direct_permission=" + privileged);
        for (int source : CallInputOptions.directSources(cellular, privileged)) {
            Input input = null;
            try {
                input = platform(source, RATE, false, false, null, 0, true);
                if (source == 3) {
                    Input mic = platform(1, RATE, false, false, null, 0, true);
                    return PlaybackInput.mix(input, mic);
                }
                return input;
            } catch (IOException | RuntimeException error) {
                if (input != null) input.close();
                DebugJournal.failure("auto_input_" + source, error);
            }
        }
        return new RoutedMicrophone(context, audio);
    }

    private static final class RoutedMicrophone implements Input {
        private final android.media.AudioManager audio;
        private final CallInputOptions.AutoMic<Input> mic;
        private long checkAfter;
        private volatile String description;

        RoutedMicrophone(Context context, android.media.AudioManager audio) throws IOException {
            this.audio = audio;
            boolean speaker = Boolean.TRUE.equals(route());
            mic = new CallInputOptions.AutoMic<>((source, hz, loud) -> {
                try {
                    if (source == CallInputOptions.NATIVE_MIC)
                        return AudioDiagnostics.observe(nativeInput(context, 6), "native_6", null);
                    int device = loud ? builtInMic() : 0;
                    return platform(source, hz, false, false, context, device, true);
                } catch (Exception | LinkageError error) {
                    DebugJournal.failure("auto_input_" + source + "_" + hz, error);
                    throw new IOException("Không mở được nguồn micro", error);
                }
            }, speaker);
            describe(speaker);
        }

        private int builtInMic() {
            try {
                if (audio != null) {
                    for (android.media.AudioDeviceInfo device :
                            audio.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS)) {
                        if (device.getType() == android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC)
                            return device.getId();
                    }
                }
            } catch (RuntimeException error) { DebugJournal.failure("auto_builtin_mic", error); }
            return 0;
        }

        private Boolean route() {
            try { return CallSpeaker.speakerRoute(audio); }
            catch (RuntimeException error) { DebugJournal.failure("auto_route", error); return null; }
        }

        private void describe(boolean loud) {
            description = mic.input().label() + (mic.speaker() ? ", micro loa ngoài" : "");
            DebugJournal.event("call.mic", "speaker=" + loud + "; speaker_mic=" + mic.speaker()
                    + "; rate=" + mic.rate() + "; restored=" + (mic.speaker() != loud));
        }

        public int read(byte[] bytes) throws Exception {
            long now = android.os.SystemClock.elapsedRealtime();
            if (now >= checkAfter) {
                checkAfter = now + 200;
                Boolean loud = route();
                if (loud != null && mic.route(loud)) describe(loud);
            }
            Input active = mic.input();
            return active == null ? -1 : active.read(bytes);
        }

        public int sampleRate() { return mic.rate(); }
        public boolean speakerMic() { return mic.speaker(); }
        public void stop() { mic.stop(); }
        public void close() { mic.close(); }
        public String label() { return description; }
    }

    private static int probe(AudioRecord record, byte[] prefix) throws IOException {
        long deadline = android.os.SystemClock.elapsedRealtime() + 450;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            int count = record.read(prefix, 0, prefix.length, AudioRecord.READ_NON_BLOCKING);
            if (count < 0) throw new IOException("Không đọc được nguồn âm thanh");
            if (count > 0) {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    android.media.AudioRecordingConfiguration config = record.getActiveRecordingConfiguration();
                    if (config != null && config.isClientSilenced()) {
                        throw new IOException("Android đã tắt tiếng nguồn ghi");
                    }
                }
                return count;
            }
            android.os.SystemClock.sleep(12);
        }
        throw new IOException("Nguồn ghi chưa trả dữ liệu");
    }

    static Input nativeInput(Context c,int source) throws Exception {
        AndroidAudioRecord record=new AndroidAudioRecord(c,source,RATE);
        return new Input() {
            public int read(byte[] b) { return record.read(b); }
            public void stop() { record.stop(); }
            public void close() { record.close(); }
            public String label() { return "Bộ ghi tương thích, nguồn "+source; }
        };
    }
    static Input microphone(Context context)throws IOException {
        android.content.SharedPreferences prefs=context.getSharedPreferences("recorder",0);
        int source=prefs.getInt("mic_source",1);if(source==9&&android.os.Build.VERSION.SDK_INT<24)throw new IOException("Nguồn không xử lý cần Android 7 trở lên");if(source==10&&android.os.Build.VERSION.SDK_INT<29)throw new IOException("Nguồn biểu diễn cần Android 10 trở lên");
        return microphone(context,prefs.getInt("audio_rate",16000),"audio");
    }
    static Input microphone(Context context,int rate,String scope)throws IOException {
        android.content.SharedPreferences p=context.getSharedPreferences("recorder",0);
        return platform(p.getInt("video".equals(scope)?"video_source":"mic_source",1),rate,p.getBoolean(scope+"_noise",false),p.getBoolean(scope+"_agc",false),context,p.getInt(scope+"_device",0));
    }
    static Input platform(int source)throws IOException{return platform(source,RATE,false,false);}
    static Input platform(int source,int rate,boolean noise,boolean agc)throws IOException{return platform(source,rate,noise,agc,null,0);}
    static Input platform(int source,int rate,boolean noise,boolean agc,Context context,int preferredDevice)throws IOException {
        return platform(source, rate, noise, agc, context, preferredDevice, false);
    }
    private static Input platform(int source, int rate, boolean noise, boolean agc, Context context,
                                  int preferredDevice, boolean check) throws IOException {
        byte[] prefix = check ? new byte[1024] : null;
        final int length;
        int minimum=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(minimum<=0)throw new IOException("Thiết bị không hỗ trợ tần số lấy mẫu đã chọn");
        final AudioRecord record;
        try {record=new AudioRecord(source,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minimum*4,16384));}
        catch(SecurityException e){throw new IOException("Android chưa cấp quyền cho nguồn âm thanh này",e);}
        String route="";if(context!=null&&preferredDevice!=0)try{for(android.media.AudioDeviceInfo device:((android.media.AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).getDevices(android.media.AudioManager.GET_DEVICES_INPUTS))if(device.getId()==preferredDevice){boolean accepted=record.setPreferredDevice(device);route=accepted?"; ưu tiên "+device.getProductName():"; không áp dụng được thiết bị ưu tiên";break;}}catch(Exception ignored){}
        java.util.List<android.media.audiofx.AudioEffect> effects=new java.util.ArrayList<>();String applied="";
        try {
            if(record.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Không khởi tạo được nguồn âm thanh "+source);
            if(noise&&android.media.audiofx.NoiseSuppressor.isAvailable())try{android.media.audiofx.NoiseSuppressor fx=android.media.audiofx.NoiseSuppressor.create(record.getAudioSessionId());if(fx!=null){effects.add(fx);if(fx.setEnabled(true)==android.media.audiofx.AudioEffect.SUCCESS)applied+="; lọc tạp âm";}}catch(Exception ignored){}
            if(agc&&android.media.audiofx.AutomaticGainControl.isAvailable())try{android.media.audiofx.AutomaticGainControl fx=android.media.audiofx.AutomaticGainControl.create(record.getAudioSessionId());if(fx!=null){effects.add(fx);if(fx.setEnabled(true)==android.media.audiofx.AudioEffect.SUCCESS)applied+="; tự cân bằng âm";}}catch(Exception ignored){}
            record.startRecording();if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Android chưa cho thu nguồn âm thanh này");
            length = check ? probe(record, prefix) : 0;
        }catch(Exception e){for(android.media.audiofx.AudioEffect fx:effects)fx.release();record.release();throw new IOException(e.getMessage(),e);}
        final String description="Nguồn Android "+source+", "+rate+" Hz"+route+applied+((noise&&!applied.contains("lọc tạp"))?"; thiết bị không bật được lọc tạp âm":"")+((agc&&!applied.contains("tự cân"))?"; thiết bị không bật được cân bằng âm":"");
        return AudioDiagnostics.observe(new Input(){
            private int offset;
            public boolean directCall() { return source == 4 || source == 3; }
            public int read(byte[] bytes){
                if (offset < length) {
                    int count = Math.min(bytes.length, length - offset);
                    System.arraycopy(prefix, offset, bytes, 0, count);
                    offset += count;
                    return count;
                }
                return record.read(bytes,0,bytes.length);
            }
            public void stop(){try{record.stop();}catch(Exception ignored){}}
            public void close(){stop();for(android.media.audiofx.AudioEffect fx:effects)fx.release();record.release();}
            public String label(){return description;}
            public int sampleRate(){return rate;}
        },"android_"+source,record);
    }
    public static final String DESCRIPTOR="vn.ghiam.cuocgoi.audio";
    public static final int OPEN=IBinder.FIRST_CALL_TRANSACTION, READ=OPEN+1, STOP=OPEN+2, PING=OPEN+3, DIAGNOSTICS=OPEN+4;
    public static volatile IBinder bridge;
    static void disconnect(){IBinder current=bridge;bridge=null;if(current!=null)try{transact(current,STOP,0);}catch(Exception ignored){}}
    static Input remote(int source) throws Exception {
        final IBinder binder=bridge;
        if(binder==null || !binder.isBinderAlive())throw new IOException("Chưa kết nối ADB. Mở Trợ giúp ADB để thiết lập");
        transact(binder,OPEN,source);
        return new Input() {
            private long lastDiagnostics;
            public int read(byte[] bytes) throws Exception { byte[] data=transact(binder,READ,bytes.length);if(DebugJournal.enabled()&&android.os.SystemClock.elapsedRealtime()-lastDiagnostics>=5000){lastDiagnostics=android.os.SystemClock.elapsedRealtime();try{byte[] status=transact(binder,DIAGNOSTICS,0);if(status!=null)DebugJournal.event("shell.input",new String(status,"UTF-8"));}catch(Exception e){DebugJournal.failure("shell_diagnostics",e);}}if(data==null)return -1;System.arraycopy(data,0,bytes,0,Math.min(bytes.length,data.length));return data.length; }
            public void stop() { try { transact(binder,STOP,0); }catch(Exception ignored) {} }
            public void close() { stop(); }
            public String label() { return "Nguồn shell "+source+" qua phiên do bạn cấp quyền"; }
        };
    }
    private static byte[] transact(IBinder binder,int code,int value) throws Exception {
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try { in.writeInterfaceToken(DESCRIPTOR);in.writeInt(value);if(!binder.transact(code,in,out,0))throw new IOException("Phiên ADB không phản hồi");out.readException();String error=out.readString();if(error!=null && !error.isEmpty())throw new IOException(error);return out.createByteArray(); }
        finally { in.recycle();out.recycle(); }
    }
}
