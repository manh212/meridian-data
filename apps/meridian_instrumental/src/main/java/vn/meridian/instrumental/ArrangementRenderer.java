package vn.meridian.instrumental;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Chunked-streaming multi-layer audio renderer, Loop A-B player, and multi-format exporter:
 * - WAV 16-bit 44.1 kHz (C++17 streaming)
 * - WAV 24-bit 48 kHz (C++17 streaming)
 * - FLAC Lossless 16-bit 44.1 kHz (C++17 native RFC 9639 encoder)
 * - M4A (AAC 256 kbps) & OGG (Opus via Android MediaCodec/MediaMuxer when supported)
 */
public final class ArrangementRenderer {
    public static final int SAMPLE_RATE_PLAYBACK = 44100;
    public static final int STREAM_CHUNK_FRAMES = 4096;

    public enum ExportFormat {
        WAV_16_44K("WAV 16-bit · 44.1 kHz (Chuẩn)", ".wav"),
        WAV_24_48K("WAV 24-bit · 48 kHz (Phòng thu)", ".wav"),
        FLAC_16_44K("FLAC Lossless · 44.1 kHz (Không mất dữ liệu)", ".flac"),
        M4A_AAC("M4A (AAC 256 kbps)", ".m4a"),
        OGG_OPUS("OGG (Opus, Android 10 trở lên)", ".ogg");

        public final String label;
        public final String ext;
        ExportFormat(String label, String ext) { this.label = label; this.ext = ext; }
    }

    private final SoundFontSynth sfSynth;
    private final long playbackEngine;
    private final ExecutorService playExec = Executors.newSingleThreadExecutor();
    private volatile AtomicBoolean stopFlag = new AtomicBoolean(false);
    private final ExecutorService monitor=Executors.newSingleThreadExecutor();
    private volatile AtomicBoolean previewStop=new AtomicBoolean(false);
    private volatile boolean closed;
    volatile String failure="";
    private final long previewEngine=NativeAudioEngine.createEngine(SAMPLE_RATE_PLAYBACK);
    private volatile AudioTrack activeTrack;
    private volatile boolean playing;

    private volatile float masterGain = 0.88f;
    private volatile float reverbWet = 0.12f;
    private volatile float delayWet = 0.0f;
    private volatile float delayTimeSec = 0.30f;
    private volatile float delayFeedback = 0.30f;

    public ArrangementRenderer(SoundFontSynth sfSynth) {
        this.sfSynth = sfSynth;
        this.playbackEngine = NativeAudioEngine.createEngine(SAMPLE_RATE_PLAYBACK);
        applyMasterFx(playbackEngine);
    }

    public void setMasterFx(float masterGain, float reverbWet, float delayWet, float delayTimeSec, float delayFeedback) {
        this.masterGain = masterGain;
        this.reverbWet = reverbWet;
        this.delayWet = delayWet;
        this.delayTimeSec = delayTimeSec;
        this.delayFeedback = delayFeedback;
    }

    public float getReverbWet() { return reverbWet; }
    public float getDelayWet() { return delayWet; }

    private void applyMasterFx(long eng) {
        NativeAudioEngine.setMasterFx(eng, masterGain, reverbWet, delayWet, delayTimeSec, delayFeedback);
    }

    public boolean isPlaying() { return playing; }

    public void stop() {
        previewStop.set(true);
        stopFlag.set(true);
        AudioTrack t = activeTrack;
        if (t != null) {
            try { t.pause(); } catch (Throwable ignored) {}
            try { t.flush(); } catch (Throwable ignored) {}
            try { t.stop(); } catch (Throwable ignored) {}
        }
        playing = false;
    }

    public void shutdown() {
        stop();
        closed=true;previewStop.set(true);
        playExec.execute(()->NativeAudioEngine.destroyEngine(playbackEngine));
        monitor.execute(()->NativeAudioEngine.destroyEngine(previewEngine));
        monitor.shutdown();playExec.shutdown();
    }

    private long scheduleProjectToNative(long eng, int sr, ArrangementProject project,
                                         ArrangementProject.Layer singleLayer,
                                         double startBeat, double endBeatLimit,
                                         boolean metronome, boolean addTail) {
        NativeAudioEngine.clearVoices(eng);
        NativeAudioEngine.clearSampleCache(eng);
        NativeAudioEngine.setMasterFx(eng,.88f,project.reverb,project.delay,.30f,.30f);

        double totalBeats = (endBeatLimit > startBeat) ? endBeatLimit : project.totalBeats();
        double rangeBeats = Math.max(0.25, totalBeats - startBeat);
        double origin=project.seconds(startBeat);
        double fxTailSec = addTail ? ((project.reverb > 0.01f || project.delay > 0.01f) ? 2.5 : 1.5) : 0.0;
        long totalFrames = Math.max(sr / 4L, (long) Math.ceil((project.seconds(startBeat+rangeBeats)-origin + fxTailSec) * sr));

        if (addTail && endBeatLimit <= startBeat) {
            double last=totalBeats;
            for (ArrangementProject.Layer l:project.layers)
                for (ArrangementProject.NoteEvent n:l.notes) last=Math.max(last,n.startBeat+n.length());
            totalFrames=Math.max(totalFrames,(long)Math.ceil((project.seconds(last)-origin+fxTailSec)*sr));
        }
        if (metronome && singleLayer == null) {
            int totalWholeBeats = (int) Math.ceil(rangeBeats);
            for (int b = 0; b < totalWholeBeats; b++) {
                long sf = Math.round((project.seconds(startBeat+b)-origin)*sr);
                boolean accent = (((int) startBeat + b) % (project.denominator==8&&project.beatsPerBar==6?3:project.beatsPerBar)) == 0;
                NativeAudioEngine.scheduleBuiltInVoice(eng, sf, sr / 25L,
                        accent ? 88 : 76, accent ? 95 : 68,
                        NativeAudioEngine.INST_ELECTRIC_PIANO, 0.25f, 0.0f, 0.0);
            }
        }

        for (ArrangementProject.Layer layer : project.layers) {
            if (singleLayer != null) {
                if (layer != singleLayer) continue;
            } else {
                if (!project.isLayerAudible(layer)) continue;
            }
            if (layer.notes.isEmpty()) continue;

            boolean useSf = layer.hasSoundFont();
            boolean useSf2 = useSf && layer.hasSecondSoundFont();
            File sfFile = useSf ? new File(layer.sfPath) : null;
            File sfFile2 = useSf2 ? new File(layer.sfPath2) : null;
            boolean isDrum=layer.drum();
            NativeAudioEngine.bus(eng,layer.fx);
            if(isDrum)NativeAudioEngine.markBusDrum(eng);
            int lastWet=100;
            float baseGain = Math.max(0.0f, Math.min(1.5f, layer.volume));
            float weight=Math.max(0f,Math.min(1f,layer.sfLayer2Mix));
            float main=useSf2?baseGain*(1-weight):baseGain;
            float second=baseGain*weight;
            float layerPan = Math.max(-1.0f, Math.min(1.0f, layer.pan));

            ArrangementProject.NoteEvent prevNote = null;
            for (ArrangementProject.NoteEvent n : layer.notes) {
                double end=n.startBeat+n.length();
                if(end<=startBeat || n.startBeat>=totalBeats)continue;
                double from=Math.max(startBeat,n.startBeat);
                long sf=Math.round((project.seconds(from)-origin)*sr);
                long nf=Math.max(1,Math.round((project.seconds(end)-project.seconds(from))*sr));
                if(!addTail)nf=Math.min(nf,totalFrames-sf);
                int midi=isDrum?n.midi:Math.max(0,Math.min(127,n.midi+layer.transpose));
                java.util.Map.Entry<Integer,int[]> auto=layer.automation.floorEntry((int)(n.startBeat/project.beatsPerBar));
                int wet=auto==null?100:auto.getValue()[2];
                if(wet!=lastWet){
                    int[] params=layer.fx.clone();params[8]=params[8]*wet/100;params[9]=params[9]*wet/100;
                    NativeAudioEngine.bus(eng,params);lastWet=wet;
                }
                float level=auto==null?1:auto.getValue()[0]*.01f;
                float pan=Math.max(-1,Math.min(1,layerPan+(auto==null?0:auto.getValue()[1]*.01f)));
                float gain1=main*level,gain2=second*level;
                double slideSemis = 0.0;
                if (n.slideFromPrev && prevNote != null && !isDrum && (n.startBeat - prevNote.startBeat) < 4.0) {
                    int prevMidi = Math.max(0, Math.min(127, prevNote.midi + layer.transpose));
                    slideSemis = prevMidi - midi;
                }
                NativeAudioEngine.expression(eng,n.art,n.vibrato,n.tremolo,n.rate);
                NativeAudioEngine.expressionEx(eng,n.bendShape,slideSemis);
                if(!n.audio.isEmpty()){
                    AudioClips.schedule(eng,n,sf,nf,sr,baseGain*level*n.velocity/100f,pan,project.seconds(from)-project.seconds(n.startBeat));
                    prevNote = n;
                    continue;
                }
                if(addTail && endBeatLimit>startBeat && end>totalBeats)totalFrames=Math.max(totalFrames,sf+nf+sr);
                boolean scheduledSf = false;
                if (useSf && sfSynth != null) {
                    File voiceFile=sfFile;
                    int useBank = layer.sfBank;
                    int usePreset = layer.sfPreset;
                    if (n.sfTechPreset >= 0 && (n.techPath.isEmpty()||layer.sfPath.equals(n.techPath))) {
                        useBank = n.sfTechBank >= 0 ? n.sfTechBank : layer.sfBank;
                        usePreset = n.sfTechPreset;
                    } else if ((n.art == 2 || n.art == 4) && layer.sfArtLegatoPreset >= 0) {
                        useBank = layer.sfArtLegatoBank >= 0 ? layer.sfArtLegatoBank : layer.sfBank;
                        usePreset = layer.sfArtLegatoPreset;
                        if(!layer.legatoPath.isEmpty())voiceFile=new File(layer.legatoPath);
                    } else if ((n.art == 1 || n.art == 3) && layer.sfArtPizzPreset >= 0) {
                        useBank = layer.sfArtPizzBank >= 0 ? layer.sfArtPizzBank : layer.sfBank;
                        usePreset = layer.sfArtPizzPreset;
                        if(!layer.pizzPath.isEmpty())voiceFile=new File(layer.pizzPath);
                    }
                    try {
                        scheduledSf = sfSynth.scheduleNoteToEngine(eng, voiceFile, useBank, usePreset,
                                midi, n.force(), sf, nf, sr, gain1, pan, n.bendSemis);
                    } catch (IOException ignored) {
                        scheduledSf = false;
                    }
                    if (useSf2) {
                        try {
                            scheduledSf |= sfSynth.scheduleNoteToEngine(eng, sfFile2, layer.sfBank2, layer.sfPreset2,
                                    midi, n.force(), sf, nf, sr, gain2, pan, n.bendSemis);
                        } catch (IOException ignored) {}
                    }
                }
                if (!scheduledSf) {
                    NativeAudioEngine.scheduleBuiltInVoice(eng, sf, nf,
                            midi, n.force(), layer.builtInInstrument, baseGain*level, pan, n.bendSemis);
                }
                prevNote = n;
            }
        }

        NativeAudioEngine.prepareTimeline(eng);
        return totalFrames;
    }

    public synchronized boolean exportAudio(ArrangementProject project,
                                            ArrangementProject.Layer singleLayer,
                                            File outFile,
                                            ExportFormat fmt) throws IOException {
        if (fmt == ExportFormat.WAV_24_48K) {
            return exportWav24(project, singleLayer, outFile, 48000);
        }
        if (fmt == ExportFormat.FLAC_16_44K) {
            return exportFlac16(project, singleLayer, outFile, SAMPLE_RATE_PLAYBACK);
        }
        if (fmt == ExportFormat.M4A_AAC) {
            return exportCompressedMediaCodec(project, singleLayer, outFile,
                    MediaFormat.MIMETYPE_AUDIO_AAC, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, 256_000);
        }
        if (fmt == ExportFormat.OGG_OPUS) {
            return exportCompressedMediaCodec(project, singleLayer, outFile,
                    MediaFormat.MIMETYPE_AUDIO_OPUS, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG, 192_000);
        }
        return exportWav16(project, singleLayer, outFile, SAMPLE_RATE_PLAYBACK);
    }

    public synchronized boolean exportWav(ArrangementProject project, ArrangementProject.Layer singleLayer, File outFile) {
        return exportWav16(project, singleLayer, outFile, SAMPLE_RATE_PLAYBACK);
    }

    private boolean exportWav16(ArrangementProject project, ArrangementProject.Layer singleLayer, File outFile, int sr) {
        long eng = NativeAudioEngine.createEngine(sr);
        try {
            long totalFrames = scheduleProjectToNative(eng, sr, project, singleLayer, 0.0, 0.0, false, true);
            long wav = NativeAudioEngine.openWavWriter(outFile, sr, 16);
            if (wav == 0L) return false;
            boolean ok = true;
            short[] buf = new short[STREAM_CHUNK_FRAMES * 2];
            try {
                for (long f = 0; f < totalFrames; f += STREAM_CHUNK_FRAMES) {
                    int cnt = (int) Math.min(STREAM_CHUNK_FRAMES, totalFrames - f);
                    NativeAudioEngine.renderChunk(eng, f, cnt, buf);
                    if (!NativeAudioEngine.writeWavChunk(wav, buf, cnt * 2)) { ok = false; break; }
                }
            } finally {
                if (!NativeAudioEngine.closeWavWriter(wav)) ok = false;
            }
            return ok;
        } finally {
            NativeAudioEngine.destroyEngine(eng);
        }
    }

    private boolean exportWav24(ArrangementProject project, ArrangementProject.Layer singleLayer, File outFile, int sr) {
        long eng = NativeAudioEngine.createEngine(sr);
        try {
            long totalFrames = scheduleProjectToNative(eng, sr, project, singleLayer, 0.0, 0.0, false, true);
            long wav = NativeAudioEngine.openWavWriter(outFile, sr, 24);
            if (wav == 0L) return false;
            boolean ok = true;
            int[] buf = new int[STREAM_CHUNK_FRAMES * 2];
            try {
                for (long f = 0; f < totalFrames; f += STREAM_CHUNK_FRAMES) {
                    int cnt = (int) Math.min(STREAM_CHUNK_FRAMES, totalFrames - f);
                    NativeAudioEngine.renderChunk24(eng, f, cnt, buf);
                    if (!NativeAudioEngine.writeWav24Chunk(wav, buf, cnt * 2)) { ok = false; break; }
                }
            } finally {
                if (!NativeAudioEngine.closeWavWriter(wav)) ok = false;
            }
            return ok;
        } finally {
            NativeAudioEngine.destroyEngine(eng);
        }
    }

    private boolean exportFlac16(ArrangementProject project, ArrangementProject.Layer singleLayer, File outFile, int sr) {
        long eng = NativeAudioEngine.createEngine(sr);
        try {
            long totalFrames = scheduleProjectToNative(eng, sr, project, singleLayer, 0.0, 0.0, false, true);
            long flac = NativeAudioEngine.openFlacWriter(outFile, sr, 16);
            if (flac == 0L) return false;
            boolean ok = true;
            short[] buf = new short[STREAM_CHUNK_FRAMES * 2];
            try {
                for (long f = 0; f < totalFrames; f += STREAM_CHUNK_FRAMES) {
                    int cnt = (int) Math.min(STREAM_CHUNK_FRAMES, totalFrames - f);
                    NativeAudioEngine.renderChunk(eng, f, cnt, buf);
                    if (!NativeAudioEngine.writeFlacChunk16(flac, buf, cnt)) { ok = false; break; }
                }
            } finally {
                if (!NativeAudioEngine.closeFlacWriter(flac)) ok = false;
            }
            return ok;
        } finally {
            NativeAudioEngine.destroyEngine(eng);
        }
    }

    private boolean exportCompressedMediaCodec(ArrangementProject project,
                                               ArrangementProject.Layer singleLayer,
                                               File outFile,
                                               String mime,
                                               int muxerFormat,
                                               int bitrate) throws IOException {
        int sr = MediaFormat.MIMETYPE_AUDIO_OPUS.equals(mime)?48000:SAMPLE_RATE_PLAYBACK;
        long eng = NativeAudioEngine.createEngine(sr);
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        try {
            long totalFrames = scheduleProjectToNative(eng, sr, project, singleLayer, 0.0, 0.0, false, true);
            MediaFormat fmt = MediaFormat.createAudioFormat(mime, sr, 2);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            if (MediaFormat.MIMETYPE_AUDIO_AAC.equals(mime)) {
                fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            }
            codec = MediaCodec.createEncoderByType(mime);
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();

            muxer = new MediaMuxer(outFile.getAbsolutePath(), muxerFormat);
            int trackIdx = -1;
            boolean muxerStarted = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            short[] chunkBuf = new short[1024 * 2];
            long frameCursor = 0;
            boolean inputDone = false;
            boolean outputDone = false;

            while (!outputDone) {
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        inBuf.clear();
                        if (frameCursor >= totalFrames) {
                            codec.queueInputBuffer(inIdx, 0, 0,
                                    frameCursor * 1_000_000L / sr, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            int maxFrames = Math.min(1024, Math.min(inBuf.remaining() / 4, (int) (totalFrames - frameCursor)));
                            NativeAudioEngine.renderChunk(eng, frameCursor, maxFrames, chunkBuf);
                            for (int i = 0; i < maxFrames * 2; i++) {
                                short s = chunkBuf[i];
                                inBuf.put((byte) (s & 0xFF));
                                inBuf.put((byte) ((s >> 8) & 0xFF));
                            }
                            codec.queueInputBuffer(inIdx, 0, maxFrames * 4,
                                    frameCursor * 1_000_000L / sr, 0);
                            frameCursor += maxFrames;
                        }
                    }
                }

                int outIdx = codec.dequeueOutputBuffer(info, 10_000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIdx = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                } else if (outIdx >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        muxer.writeSampleData(trackIdx, outBuf, info);
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
            if(!muxerStarted)throw new IOException("Thiếu dữ liệu âm thanh");
            muxer.stop();muxer.release();muxer=null;
            return true;
        } catch (Exception e) {
            throw new IOException("Thiết bị không hỗ trợ mã hóa " + mime + ": " + e.getMessage(), e);
        } finally {
            if (codec != null) { try { codec.stop(); } catch (Throwable ignored) {} try { codec.release(); } catch (Throwable ignored) {} }
            if (muxer != null) { try { muxer.stop(); } catch (Throwable ignored) {} try { muxer.release(); } catch (Throwable ignored) {} }
            NativeAudioEngine.destroyEngine(eng);
        }
    }

    public void playArrangementAsync(final ArrangementProject project,
                                     final double startBeat,
                                     final double endBeatLoop,
                                     final boolean loopAb,
                                     final boolean metronome,
                                     final Runnable onFinished) {
        stop();
        if(closed)return;
        ArrangementProject data=project.snapshot();
        AtomicBoolean token=new AtomicBoolean(false);
        stopFlag=token;playing=true;failure="";
        playExec.execute(()->{
            try{
                if(token.get())return;
                long frames=scheduleProjectToNative(playbackEngine,SAMPLE_RATE_PLAYBACK,data,null,startBeat,endBeatLoop,metronome,!loopAb);
                if(!token.get())stream(playbackEngine,frames,token,loopAb,false);
            }catch(RuntimeException e){failure="Không phát được. "+e.getMessage();}
            finally{if(stopFlag==token){playing=false;if(onFinished!=null)onFinished.run();}}
        });
    }

    public void auditionNoteAsync(ArrangementProject.Layer layer,int midi){
        audition(new ArrangementProject(),layer,new ArrangementProject.NoteEvent(0,1,Math.max(0,midi-layer.transpose),100));
    }

    public void audition(ArrangementProject p,ArrangementProject.Layer layer,ArrangementProject.NoteEvent note){
        if(closed)return;
        previewStop.set(true);
        AtomicBoolean token=new AtomicBoolean(false);
        previewStop=token;
        ArrangementProject data=new ArrangementProject();
        data.bpm=p.bpm;data.denominator=p.denominator;data.beatsPerBar=p.beatsPerBar;
        data.reverb=p.reverb;data.delay=p.delay;
        ArrangementProject.Layer l=layer.settingsCopy(layer.name);
        l.muted=false;
        int bar=(int)(note.startBeat/p.beatsPerBar);
        java.util.Map.Entry<Integer,Integer> tempo=p.tempos.floorEntry(bar);
        if(tempo!=null)data.bpm=tempo.getValue();
        java.util.Map.Entry<Integer,int[]> params=l.automation.floorEntry(bar);
        l.automation.clear();
        if(params!=null)l.automation.put(0,params.getValue());
        final ArrangementProject.NoteEvent preview=note.at(0);
        l.notes.add(preview);data.layers.add(l);
        monitor.execute(()->{
            if(token.get())return;
            try{
                double length=Math.min(preview.length(),data.beatAt(4));
                long frames=scheduleProjectToNative(previewEngine,SAMPLE_RATE_PLAYBACK,data,l,0,length,false,true);
                if(!token.get())stream(previewEngine,Math.min(frames,(long)((data.seconds(length)+.22)*SAMPLE_RATE_PLAYBACK)),token,false,true);
            }catch(RuntimeException e){failure="Không nghe thử được. "+e.getMessage();}
        });
    }

    private void stream(long engine,long totalFrames,AtomicBoolean cancel,boolean loop,boolean preview) {
        int chunk=256;
        int minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE_PLAYBACK, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        int bufBytes = Math.max(minBuf,chunk*4);
        AudioTrack.Builder builder = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE_PLAYBACK)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufBytes);
        if(android.os.Build.VERSION.SDK_INT>=26)builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        AudioTrack track=builder.build();
        if(!preview)activeTrack=track;
        short[] buf=new short[chunk*2];
        try{
            track.play();
            do{
                for(long f=0;f<totalFrames&&!cancel.get();f+=chunk){
                    int count=(int)Math.min(chunk,totalFrames-f);
                    NativeAudioEngine.renderChunk(engine,f,count,buf);
                    int off=0;
                    while(off<count*2&&!cancel.get()){
                        int n=track.write(buf,off,count*2-off);
                        if(n<=0)return;
                        off+=n;
                    }
                }
            }while(loop&&!cancel.get());
        }finally{
            if(cancel.get()){try{track.pause();track.flush();}catch(RuntimeException ignored){}}
            try { track.stop(); } catch (Throwable ignored) {}
            try { track.release(); } catch (Throwable ignored) {}
            if (activeTrack == track) activeTrack = null;
        }
    }
}
