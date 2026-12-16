package vn.meridian.instrumental;

import android.app.Activity;
import android.media.midi.*;
import android.os.Handler;
import android.os.Looper;
import java.util.*;

final class LiveKeys extends MidiReceiver {
    interface Listener {
        void press(int pitch,int velocity,long time);
        void release(int pitch,long time);
        void problem(String detail);
    }
    static native long openSynth(int instrument);
    static native int getSampleRate(long h);
    static native int uploadSample(long h,short[] pcm,int sampleRate);
    static native void bindNote(long h,int midi,int low,int high,int slot,double step,int loopMode,int loopStart,int loopEnd,float gain,float attackSec,float releaseSec);
    static native void key(long h,int midi,int velocity);
    static native void shutdown(long h);
    private final Listener listener;
    private volatile long handle;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean closed;
    private boolean pedal;
    private final boolean[] held=new boolean[128],down=new boolean[128];
    private MidiDevice device;
    private MidiOutputPort port;
    private int status,first=-1;

    LiveKeys(int instrument,Listener l){listener=l;handle=openSynth(instrument);}
    boolean available(){return handle!=0;}
    void loadSoundFont(SoundFontSynth synth, java.io.File sfFile, int bankNum, int presetNum) {
        long h = handle;
        if (closed || h == 0 || synth == null || sfFile == null || !sfFile.isFile()) return;
        try {
            int outSr;
            synchronized(this) {
                if (closed || handle != h) return;
                outSr = Math.max(8000, getSampleRate(h));
            }
            try (SoundFontBank bank = new SoundFontBank(sfFile)) {
            SoundFontBank.Preset preset = bank.findPreset(bankNum, presetNum);
            if (preset == null) return;
            Map<String, Integer> slotCache = new HashMap<>();
            int lo = (bankNum == 128) ? 35 : 21;
            int hi = (bankNum == 128) ? 81 : 108;
            for (int m = lo; m <= hi; m++) {
                if (closed || handle == 0) return;
                List<SoundFontBank.ResolvedZone> zones = bank.resolveZones(preset, m, -1);
                if (zones.isEmpty()) continue;
                for(SoundFontBank.ResolvedZone z:zones){
                String sKey = z.sampleIndex + ":" + z.startOffset + ":" + z.endOffset;
                Integer slotObj = slotCache.get(sKey);
                int slot;
                if (slotObj == null) {
                    short[] pcm = bank.loadSamplePcm(z.sampleIndex);
                    if (pcm == null || pcm.length <= 1) continue;
                    int sStart = Math.max(0, Math.min(pcm.length - 1, z.startOffset));
                    int sEnd = Math.max(sStart + 1, Math.min(pcm.length, pcm.length + z.endOffset));
                    short[] slice = pcm;
                    if (sStart > 0 || sEnd < pcm.length) {
                        slice = new short[sEnd - sStart];
                        System.arraycopy(pcm, sStart, slice, 0, slice.length);
                    }
                    if (closed || handle == 0) return;
                    synchronized(this) {
                        if (closed || handle != h) return;
                        slot = uploadSample(h, slice, z.sample.sampleRate);
                    }
                    if (slot < 0) throw new java.io.IOException("Vượt giới hạn bộ nhớ chơi trực tiếp");
                    slotCache.put(sKey, slot);
                } else {
                    slot = slotObj;
                }
                int sStart = Math.max(0, z.startOffset);
                long rawLoopStart = z.sample.isVorbis()
                        ? (z.sample.startLoop + z.startLoopOffset - sStart)
                        : ((z.sample.startLoop - z.sample.start) + z.startLoopOffset - sStart);
                long rawLoopEnd = z.sample.isVorbis()
                        ? (z.sample.endLoop + z.endLoopOffset - sStart)
                        : ((z.sample.endLoop - z.sample.start) + z.endLoopOffset - sStart);
                double semitones = (m - z.rootKey) + z.coarseTune + (z.fineTune / 100.0);
                double pitchRatio = Math.pow(2.0, semitones / 12.0);
                double step = ((double) z.sample.sampleRate / (double) outSr) * pitchRatio;
                if (step <= 0.0001 || step > 64.0) step = 1.0;
                synchronized(this) {
                if (closed || handle != h) return;
                bindNote(h, m, z.minVelocity, z.maxVelocity, slot, step, z.sampleModes,
                        (int) Math.max(0, rawLoopStart), (int) Math.max(0, rawLoopEnd),
                        Math.max(0.1f, Math.min(1.5f, z.attenuationGain)),
                        Math.min(1.0f, z.attackSec), Math.min(1.5f, z.releaseSec));
                }
                }
            }
            }
        } catch (Exception error) { main.post(()->{if(!closed)listener.problem("Chưa nạp đủ tiếng đàn. "+error.getMessage());}); }
    }
    void click(){key(handle,115,60);main.postDelayed(()->{if(!closed)key(handle,115,0);},35);}
    void connect(MidiManager manager,MidiDeviceInfo info,int index){
        manager.openDevice(info,d->{
            if(closed){if(d!=null)try{d.close();}catch(Exception ignored){}return;}
            device=d;
            if(d!=null)port=d.openOutputPort(index);
            if(port==null){listener.problem("Không mở được cổng MIDI");return;}
            port.connect(this);
        },main);
    }
    void note(int m,int v,long t){
        if(closed||m<0||m>127)return;
        if(v>0){
            if(down[m])release(m,t);
            held[m]=down[m]=true;
            key(handle,m,v);
            listener.press(m,v,t);
        }else{
            held[m]=false;
            if(!pedal)release(m,t);
        }
    }
    private void release(int m,long t){
        if(!down[m])return;
        down[m]=false;key(handle,m,0);listener.release(m,t);
    }
    private void control(int num,int v,long t){
        if(closed)return;
        if(num==64)pedal=v>=64;
        if(num==123||num==120){Arrays.fill(held,false);pedal=false;}
        if(!pedal)for(int i=0;i<128;i++)if(!held[i])release(i,t);
    }
    @Override public synchronized void onSend(byte[] bytes,int offset,int count,long stamp){
        long time=stamp>0?stamp:System.nanoTime();
        for(int i=offset;i<offset+count;i++){
            int b=bytes[i]&255;
            if(b>=248)continue;
            if(b>=128){status=b>=240?0:b;first=-1;continue;}
            int type=status&240;
            if(type==0||type==192||type==208)continue;
            if(first<0){first=b;continue;}
            int m=first;first=-1;
            if(type==144||type==128)main.post(()->note(m,type==128?0:b,time));
            if(type==176)main.post(()->control(m,b,time));
        }
    }
    void close(){
        if(closed)return;
        control(123,0,System.nanoTime());closed=true;
        if(port!=null)try{port.close();}catch(Exception ignored){}
        if(device!=null)try{device.close();}catch(Exception ignored){}
        synchronized(this) { if(handle!=0)shutdown(handle);handle=0; }
    }
}
