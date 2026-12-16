package vn.meridian.instrumental;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SoundFont 2/3 bridge backed 100% by the native C++17 streaming engine & C++ sample cache.
 */
public final class SoundFontSynth {
    private static final int MAX_OPEN_BANKS = 3;

    private final LinkedHashMap<String, SoundFontBank> openBanks = new LinkedHashMap<>(8, 0.75f, true);
    private final Map<String, Integer> sampleKeyToId = new HashMap<>();
    private int nextSampleId = 1;

    private boolean closed;
    public synchronized SoundFontBank getBank(File file) throws IOException {
        if (closed) throw new IOException("Đã đóng kho âm thanh");
        String key = file.getAbsolutePath();
        SoundFontBank bank = openBanks.get(key);
        if (bank != null) return bank;
        while (openBanks.size() >= MAX_OPEN_BANKS) {
            String oldest = openBanks.keySet().iterator().next();
            SoundFontBank evicted = openBanks.remove(oldest);
            if (evicted != null) evicted.close();
        }
        bank = new SoundFontBank(file);
        openBanks.put(key, bank);
        return bank;
    }

    public synchronized void closeAll() {
        closed=true;
        for (SoundFontBank b : openBanks.values()) b.close();
        openBanks.clear();
        sampleKeyToId.clear();
    }

    public synchronized void evict(File file) {
        if (file == null) return;
        SoundFontBank b = openBanks.remove(file.getAbsolutePath());
        if (b != null) b.close();
    }

    public synchronized boolean scheduleNoteToEngine(long engineHandle, File sfFile, int bankNum, int presetNum,
                                        int midiNote, int velocity, long startFrame, long numFrames,
                                        int outSampleRate, float layerGain, float layerPan,
                                        double bendSemitones) throws IOException {
        SoundFontBank bank = getBank(sfFile);
        SoundFontBank.Preset preset = bank.findPreset(bankNum, presetNum);
        if (preset == null) return false;
        List<SoundFontBank.ResolvedZone> zones = bank.resolveZones(preset, midiNote, velocity);
        if (zones.isEmpty()) return false;

        int sr = Math.max(8000, outSampleRate);
        float velGain = Math.max(0.05f, Math.min(1.0f, velocity / 127.0f));
        float zoneNorm = zones.size() > 1 ? (1.0f / (float) Math.sqrt(zones.size())) : 1.0f;
        boolean ok=false;
        String fileKey = sfFile.getAbsolutePath()+sfFile.lastModified();

        for (SoundFontBank.ResolvedZone z : zones) {
            String sKey = fileKey + "#" + z.sampleIndex + ":" + z.startOffset + ":" + z.endOffset;
            int sampleId;
            synchronized (this) {
                Integer existing = sampleKeyToId.get(sKey);
                if (existing == null) {
                    sampleId = nextSampleId++;
                    sampleKeyToId.put(sKey, sampleId);
                } else {
                    sampleId = existing;
                }
            }

            if (!NativeAudioEngine.hasSample(engineHandle, sampleId)) {
                short[] pcm = bank.loadSamplePcm(z.sampleIndex);
                if (pcm == null || pcm.length <= 1) continue;
                int sStart = Math.max(0, Math.min(pcm.length - 1, z.startOffset));
                int sEnd = Math.max(sStart + 1, Math.min(pcm.length, pcm.length + z.endOffset));
                short[] slice = pcm;
                if (sStart > 0 || sEnd < pcm.length) {
                    slice = new short[sEnd - sStart];
                    System.arraycopy(pcm, sStart, slice, 0, slice.length);
                }
                NativeAudioEngine.uploadSample(engineHandle, sampleId, slice, z.sample.sampleRate);
            }

            if(!NativeAudioEngine.hasSample(engineHandle,sampleId))throw new IllegalStateException("Không nạp được mẫu SoundFont. Hãy giảm số bộ tiếng hoặc xuất riêng từng lớp.");
            ok=true;
            int sStart = Math.max(0, z.startOffset);
            long rawLoopStart = z.sample.isVorbis()
                    ? (z.sample.startLoop + z.startLoopOffset - sStart)
                    : ((z.sample.startLoop - z.sample.start) + z.startLoopOffset - sStart);
            long rawLoopEnd = z.sample.isVorbis()
                    ? (z.sample.endLoop + z.endLoopOffset - sStart)
                    : ((z.sample.endLoop - z.sample.start) + z.endLoopOffset - sStart);

            double semitones = (midiNote - z.rootKey) + z.coarseTune + (z.fineTune / 100.0);
            double pitchRatio = Math.pow(2.0, semitones / 12.0);
            double step = ((double) z.sample.sampleRate / (double) sr) * pitchRatio;
            if (step <= 0.0001 || step > 64.0) step = 1.0;

            float gain = layerGain * velGain * z.attenuationGain * zoneNorm;
            NativeAudioEngine.scheduleSampleVoice(
                    engineHandle, sampleId, startFrame, numFrames, step,
                    z.sampleModes, (int) Math.max(0, rawLoopStart), (int) Math.max(0, rawLoopEnd),
                    Math.min(4.0f, z.attackSec), Math.min(6.0f, z.decaySec),
                    z.sustainGain, Math.min(1.5f, z.releaseSec), gain, Math.max(-1f,Math.min(1f,layerPan+z.pan)), bendSemitones);
        }
        return ok;
    }

    public short[] renderNote(File sfFile, int bankNum, int presetNum,
                              int midiNote, int velocity, int durationMs, int outSampleRate) throws IOException {
        return renderChord(sfFile, bankNum, presetNum, new int[]{midiNote}, velocity, durationMs, outSampleRate);
    }

    /**
     * Renders a mono 16-bit PCM chord or single note via the native C++17 engine (for instant preset auditioning).
     */
    public short[] renderChord(File sfFile, int bankNum, int presetNum,
                               int[] midiNotes, int velocity, int durationMs, int outSampleRate) throws IOException {
        int sr = Math.max(8000, outSampleRate);
        int holdFrames = Math.max(64, (int) ((long) Math.max(60, durationMs) * sr / 1000L));
        int totalFrames = holdFrames + Math.min(sr, sr / 2);

        long eng = NativeAudioEngine.createEngine(sr);
        try {
            boolean any = false;
            float normGain = midiNotes.length > 1 ? (1.0f / (float) Math.sqrt(midiNotes.length)) : 1.0f;
            for (int i = 0; i < midiNotes.length; i++) {
                long offset = i * (sr / 45L); // subtle natural arpeggiated chord preview
                if (scheduleNoteToEngine(eng, sfFile, bankNum, presetNum,
                        midiNotes[i], velocity, offset, holdFrames - offset, sr, normGain, 0.0f, 0.0)) {
                    any = true;
                }
            }
            if (!any) return null;
            NativeAudioEngine.prepareTimeline(eng);
            NativeAudioEngine.setMasterFx(eng, 0.95f, 0.12f, 0.0f, 0.25f, 0.0f);
            short[] stereoPcm = new short[totalFrames * 2];
            NativeAudioEngine.renderChunk(eng, 0L, totalFrames, stereoPcm);
            return stereoPcm;
        } finally {
            NativeAudioEngine.destroyEngine(eng);
        }
    }
}
