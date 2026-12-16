package vn.meridian.instrumental;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java streaming SoundFont 2 (.sf2) and SoundFont 3 (.sf3) parser.
 * Reads only the compact metadata (INFO + pdta) into memory and streams
 * audio samples on demand from disk via RandomAccessFile with an LRU cache,
 * allowing multi-gigabyte SoundFont banks to load instantaneously.
 */
public final class SoundFontBank implements Closeable {

    // Generator IDs (SoundFont 2.01 spec)
    static final int GEN_START_ADDRS_OFFSET = 0;
    static final int GEN_END_ADDRS_OFFSET = 1;
    static final int GEN_STARTLOOP_ADDRS_OFFSET = 2;
    static final int GEN_ENDLOOP_ADDRS_OFFSET = 3;
    static final int GEN_START_ADDRS_COARSE_OFFSET = 4;
    static final int GEN_END_ADDRS_COARSE_OFFSET = 12;
    static final int GEN_PAN = 17;
    static final int GEN_ATTACK_VOL_ENV = 34;
    static final int GEN_HOLD_VOL_ENV = 35;
    static final int GEN_DECAY_VOL_ENV = 36;
    static final int GEN_SUSTAIN_VOL_ENV = 37;
    static final int GEN_RELEASE_VOL_ENV = 38;
    static final int GEN_INSTRUMENT = 41;
    static final int GEN_KEY_RANGE = 43;
    static final int GEN_VEL_RANGE = 44;
    static final int GEN_STARTLOOP_ADDRS_COARSE_OFFSET = 45;
    static final int GEN_INITIAL_ATTENUATION = 48;
    static final int GEN_ENDLOOP_ADDRS_COARSE_OFFSET = 50;
    static final int GEN_COARSE_TUNE = 51;
    static final int GEN_FINE_TUNE = 52;
    static final int GEN_SAMPLE_ID = 53;
    static final int GEN_SAMPLE_MODES = 54;
    static final int GEN_OVERRIDING_ROOT_KEY = 58;

    private static final int SAMPLE_TYPE_VORBIS_BIT = 0x10;
    private static final long MAX_SAMPLE_CACHE_BYTES = 24L * 1024L * 1024L;

    public static final class Preset {
        public final String name;
        public final int preset;
        public final int bank;
        final int bagIndex;
        final int bagEnd;

        Preset(String name, int preset, int bank, int bagIndex, int bagEnd) {
            this.name = name;
            this.preset = preset;
            this.bank = bank;
            this.bagIndex = bagIndex;
            this.bagEnd = bagEnd;
        }

        public String displayLabel() {
            return String.format("%03d:%03d · %s", bank, preset, name);
        }
    }

    static final class Instrument {
        final String name;
        final int bagIndex;
        final int bagEnd;

        Instrument(String name, int bagIndex, int bagEnd) {
            this.name = name;
            this.bagIndex = bagIndex;
            this.bagEnd = bagEnd;
        }
    }

    static final class SampleHeader {
        final String name;
        final long start;
        final long end;
        final long startLoop;
        final long endLoop;
        final int sampleRate;
        final int originalPitch;
        final int pitchCorrection;
        final int sampleLink;
        final int sampleType;

        SampleHeader(String name, long start, long end, long startLoop, long endLoop,
                     int sampleRate, int originalPitch, int pitchCorrection, int sampleLink, int sampleType) {
            this.name = name;
            this.start = start;
            this.end = end;
            this.startLoop = startLoop;
            this.endLoop = endLoop;
            this.sampleRate = sampleRate;
            this.originalPitch = originalPitch;
            this.pitchCorrection = pitchCorrection;
            this.sampleLink = sampleLink;
            this.sampleType = sampleType;
        }

        boolean isVorbis() {
            return (sampleType & SAMPLE_TYPE_VORBIS_BIT) != 0;
        }
    }

    static final class ResolvedZone {
        final SampleHeader sample;
        final int sampleIndex;
        final int rootKey;
        final int coarseTune;
        final int fineTune;
        final int sampleModes;
        final int startOffset;
        final int endOffset;
        final int startLoopOffset;
        final int endLoopOffset;
        final float attackSec;
        final float holdSec;
        final float decaySec;
        final float sustainGain;
        final float releaseSec;
        final float attenuationGain;
        final float pan;
        int minVelocity=0,maxVelocity=127;

        ResolvedZone(SampleHeader sample, int sampleIndex, int rootKey, int coarseTune, int fineTune,
                     int sampleModes, int startOffset, int endOffset, int startLoopOffset, int endLoopOffset,
                     float attackSec, float holdSec, float decaySec, float sustainGain, float releaseSec,
                     float attenuationGain, float pan) {
            this.sample = sample;
            this.sampleIndex = sampleIndex;
            this.rootKey = rootKey;
            this.coarseTune = coarseTune;
            this.fineTune = fineTune;
            this.sampleModes = sampleModes;
            this.startOffset = startOffset;
            this.endOffset = endOffset;
            this.startLoopOffset = startLoopOffset;
            this.endLoopOffset = endLoopOffset;
            this.attackSec = attackSec;
            this.holdSec = holdSec;
            this.decaySec = decaySec;
            this.sustainGain = sustainGain;
            this.releaseSec = releaseSec;
            this.attenuationGain = attenuationGain;
            this.pan = pan;
        }
    }

    private final File file;
    private final RandomAccessFile raf;
    private String bankName;
    private long smplOffset = -1L;
    private long smplSize = 0L;

    private final List<Preset> presets = new ArrayList<>();
    private final List<Instrument> instruments = new ArrayList<>();
    private final List<SampleHeader> samples = new ArrayList<>();
    private int[] pbagGenIdx = new int[0];
    private int[] pgenOper = new int[0];
    private int[] pgenAmount = new int[0];
    private int[] ibagGenIdx = new int[0];
    private int[] igenOper = new int[0];
    private int[] igenAmount = new int[0];

    private final LinkedHashMap<Integer, short[]> sampleCache = new LinkedHashMap<>(32, 0.75f, true);
    private long cachedSampleBytes = 0L;

    public SoundFontBank(File file) throws IOException {
        this.file = file;
        this.bankName = file.getName();
        this.raf = new RandomAccessFile(file, "r");
        try {
            parseRiff();
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    public File getFile() {
        return file;
    }

    public String getBankName() {
        return bankName;
    }

    public List<Preset> getPresets() {
        return Collections.unmodifiableList(presets);
    }

    public Preset findPreset(int bank, int presetNum) {
        for (Preset p : presets) {
            if (p.bank == bank && p.preset == presetNum) return p;
        }
        for (Preset p : presets) {
            if (p.preset == presetNum) return p;
        }
        return presets.isEmpty() ? null : presets.get(0);
    }

    List<ResolvedZone> resolveZones(Preset preset, int midiNote, int velocity) {
        List<ResolvedZone> out = new ArrayList<>();
        if (preset == null) return out;
        int vel = Math.max(0, Math.min(127, velocity));
        int note = Math.max(0, Math.min(127, midiNote));

        Map<Integer, Integer> globalPresetGens = Collections.emptyMap();
        for (int pb = preset.bagIndex; pb < preset.bagEnd; pb++) {
            int gStart = pbagGenIdx[pb];
            int gEnd = (pb + 1 < pbagGenIdx.length) ? pbagGenIdx[pb + 1] : pgenOper.length;
            Map<Integer, Integer> pGens = readGenMap(pgenOper, pgenAmount, gStart, gEnd);
            if (!pGens.containsKey(GEN_INSTRUMENT)) {
                if (pb == preset.bagIndex) globalPresetGens = pGens;
                continue;
            }
            if (!matchesRange(pGens, globalPresetGens, GEN_KEY_RANGE, note)) continue;
            if (velocity>=0 && !matchesRange(pGens, globalPresetGens, GEN_VEL_RANGE, vel)) continue;

            int instIdx = pGens.get(GEN_INSTRUMENT) & 0xFFFF;
            if (instIdx < 0 || instIdx >= instruments.size()) continue;
            Instrument inst = instruments.get(instIdx);

            Map<Integer, Integer> globalInstGens = Collections.emptyMap();
            for (int ib = inst.bagIndex; ib < inst.bagEnd; ib++) {
                int igStart = ibagGenIdx[ib];
                int igEnd = (ib + 1 < ibagGenIdx.length) ? ibagGenIdx[ib + 1] : igenOper.length;
                Map<Integer, Integer> iGens = readGenMap(igenOper, igenAmount, igStart, igEnd);
                if (!iGens.containsKey(GEN_SAMPLE_ID)) {
                    if (ib == inst.bagIndex) globalInstGens = iGens;
                    continue;
                }
                if (!matchesRange(iGens, globalInstGens, GEN_KEY_RANGE, note)) continue;
                if (velocity>=0 && !matchesRange(iGens, globalInstGens, GEN_VEL_RANGE, vel)) continue;

                int sampleIdx = iGens.get(GEN_SAMPLE_ID) & 0xFFFF;
                if (sampleIdx < 0 || sampleIdx >= samples.size()) continue;
                SampleHeader sh = samples.get(sampleIdx);
                if (sh.end <= sh.start) continue;

                int rootKey = getInstGen(iGens, globalInstGens, GEN_OVERRIDING_ROOT_KEY, -1);
                if (rootKey < 0 || rootKey > 127) {
                    rootKey = (sh.originalPitch >= 0 && sh.originalPitch <= 127) ? sh.originalPitch : 60;
                }
                int coarseTune = getSigned(iGens, globalInstGens, GEN_COARSE_TUNE, 0)
                        + getSigned(pGens, globalPresetGens, GEN_COARSE_TUNE, 0);
                int fineTune = getSigned(iGens, globalInstGens, GEN_FINE_TUNE, 0)
                        + getSigned(pGens, globalPresetGens, GEN_FINE_TUNE, 0) + sh.pitchCorrection;
                int sampleModes = getInstGen(iGens, globalInstGens, GEN_SAMPLE_MODES, 0) & 3;

                int startOff = getSigned(iGens, globalInstGens, GEN_START_ADDRS_OFFSET, 0)
                        + 32768 * getSigned(iGens, globalInstGens, GEN_START_ADDRS_COARSE_OFFSET, 0);
                int endOff = getSigned(iGens, globalInstGens, GEN_END_ADDRS_OFFSET, 0)
                        + 32768 * getSigned(iGens, globalInstGens, GEN_END_ADDRS_COARSE_OFFSET, 0);
                int startLoopOff = getSigned(iGens, globalInstGens, GEN_STARTLOOP_ADDRS_OFFSET, 0)
                        + 32768 * getSigned(iGens, globalInstGens, GEN_STARTLOOP_ADDRS_COARSE_OFFSET, 0);
                int endLoopOff = getSigned(iGens, globalInstGens, GEN_ENDLOOP_ADDRS_OFFSET, 0)
                        + 32768 * getSigned(iGens, globalInstGens, GEN_ENDLOOP_ADDRS_COARSE_OFFSET, 0);

                float attackSec = timecentsToSeconds(getSigned(iGens, globalInstGens, GEN_ATTACK_VOL_ENV, -12000)
                        + getSigned(pGens, globalPresetGens, GEN_ATTACK_VOL_ENV, 0));
                float holdSec = timecentsToSeconds(getSigned(iGens, globalInstGens, GEN_HOLD_VOL_ENV, -12000)
                        + getSigned(pGens, globalPresetGens, GEN_HOLD_VOL_ENV, 0));
                float decaySec = timecentsToSeconds(getSigned(iGens, globalInstGens, GEN_DECAY_VOL_ENV, -12000)
                        + getSigned(pGens, globalPresetGens, GEN_DECAY_VOL_ENV, 0));
                int sustainCb = Math.max(0, Math.min(1440,
                        getSigned(iGens, globalInstGens, GEN_SUSTAIN_VOL_ENV, 0)
                                + getSigned(pGens, globalPresetGens, GEN_SUSTAIN_VOL_ENV, 0)));
                float sustainGain = (float) Math.pow(10.0, -sustainCb / 200.0);
                float releaseSec = Math.max(0.02f, timecentsToSeconds(
                        getSigned(iGens, globalInstGens, GEN_RELEASE_VOL_ENV, -4000)
                                + getSigned(pGens, globalPresetGens, GEN_RELEASE_VOL_ENV, 0)));

                int attenCb = Math.max(0, getSigned(iGens, globalInstGens, GEN_INITIAL_ATTENUATION, 0)
                        + getSigned(pGens, globalPresetGens, GEN_INITIAL_ATTENUATION, 0));
                float attenGain = (float) Math.pow(10.0, -attenCb / 200.0);
                float pan = Math.max(-500, Math.min(500,
                        getSigned(iGens, globalInstGens, GEN_PAN, 0)
                                + getSigned(pGens, globalPresetGens, GEN_PAN, 0))) / 500.0f;

                ResolvedZone zone=new ResolvedZone(sh, sampleIdx, rootKey, coarseTune, fineTune, sampleModes,
                        startOff, endOff, startLoopOff, endLoopOff,
                        attackSec, holdSec, decaySec, sustainGain, releaseSec, attenGain, pan);
                int pr=getInstGen(pGens,globalPresetGens,GEN_VEL_RANGE,0x7f00);
                int ir=getInstGen(iGens,globalInstGens,GEN_VEL_RANGE,0x7f00);
                zone.minVelocity=Math.max(pr&255,ir&255);
                zone.maxVelocity=Math.min((pr>>8)&255,(ir>>8)&255);
                if(zone.minVelocity<=zone.maxVelocity)out.add(zone);
            }
        }
        return out;
    }

    synchronized short[] loadSamplePcm(int sampleIndex) throws IOException {
        short[] cached = sampleCache.get(sampleIndex);
        if (cached != null) return cached;
        if (smplOffset < 0 || sampleIndex < 0 || sampleIndex >= samples.size()) {
            return new short[0];
        }
        SampleHeader sh = samples.get(sampleIndex);
        short[] pcm;
        if (sh.isVorbis()) {
            // In SF3, dwStart and dwEnd are byte offsets within the smpl chunk.
            long byteLen = sh.end - sh.start;
            if (byteLen <= 0 || sh.start + byteLen > smplSize) return new short[0];
            byte[] encoded = new byte[(int) byteLen];
            raf.seek(smplOffset + sh.start);
            raf.readFully(encoded);
            pcm = OggVorbisDecoder.decode(encoded);
        } else {
            // In SF2, dwStart and dwEnd are 16-bit sample offsets within the smpl chunk.
            long sampleCount = sh.end - sh.start;
            long byteOffset = sh.start * 2L;
            long byteLen = sampleCount * 2L;
            if (sampleCount <= 0 || byteOffset + byteLen > smplSize) return new short[0];
            byte[] raw = new byte[(int) byteLen];
            raf.seek(smplOffset + byteOffset);
            raf.readFully(raw);
            pcm = new short[(int) sampleCount];
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
        }

        long pcmBytes = pcm.length * 2L;
        if (pcmBytes <= MAX_SAMPLE_CACHE_BYTES) {
            while (cachedSampleBytes + pcmBytes > MAX_SAMPLE_CACHE_BYTES && !sampleCache.isEmpty()) {
                Integer oldestKey = sampleCache.keySet().iterator().next();
                short[] removed = sampleCache.remove(oldestKey);
                if (removed != null) cachedSampleBytes -= removed.length * 2L;
            }
            sampleCache.put(sampleIndex, pcm);
            cachedSampleBytes += pcmBytes;
        }
        return pcm;
    }

    private void parseRiff() throws IOException {
        long fileLen = raf.length();
        if (fileLen < 12) throw new IOException("Tệp SoundFont quá ngắn.");
        String riff = readFourCC();
        long riffSize = readUInt32LE();
        String form = readFourCC();
        if (!"RIFF".equals(riff) || !"sfbk".equals(form)) {
            throw new IOException("Không phải tệp SoundFont (.sf2/.sf3) hợp lệ.");
        }
        long endPos = Math.min(fileLen, 8L + riffSize);
        while (raf.getFilePointer() + 8L <= endPos) {
            String chunkId = readFourCC();
            long chunkSize = readUInt32LE();
            long chunkStart = raf.getFilePointer();
            long nextChunk = chunkStart + chunkSize + (chunkSize & 1L);
            if ("LIST".equals(chunkId) && chunkSize >= 4) {
                String listType = readFourCC();
                if ("INFO".equals(listType)) {
                    parseInfoList(chunkStart + chunkSize);
                } else if ("sdta".equals(listType)) {
                    parseSdtaList(chunkStart + chunkSize);
                } else if ("pdta".equals(listType)) {
                    parsePdtaList(chunkStart + chunkSize);
                }
            }
            if (nextChunk > endPos || nextChunk <= chunkStart) break;
            raf.seek(nextChunk);
        }
        Collections.sort(presets, new Comparator<Preset>() {
            @Override
            public int compare(Preset a, Preset b) {
                if (a.bank != b.bank) return Integer.compare(a.bank, b.bank);
                return Integer.compare(a.preset, b.preset);
            }
        });
    }

    private void parseInfoList(long listEnd) throws IOException {
        while (raf.getFilePointer() + 8L <= listEnd) {
            String id = readFourCC();
            long size = readUInt32LE();
            long start = raf.getFilePointer();
            if ("INAM".equals(id) && size > 0 && size < 4096) {
                byte[] buf = new byte[(int) size];
                raf.readFully(buf);
                String name = readNullTerminated(buf, 0, buf.length).trim();
                if (!name.isEmpty()) bankName = name;
            }
            long next = start + size + (size & 1L);
            if (next > listEnd || next <= start) break;
            raf.seek(next);
        }
    }

    private void parseSdtaList(long listEnd) throws IOException {
        while (raf.getFilePointer() + 8L <= listEnd) {
            String id = readFourCC();
            long size = readUInt32LE();
            long start = raf.getFilePointer();
            if ("smpl".equals(id)) {
                smplOffset = start;
                smplSize = size;
            }
            long next = start + size + (size & 1L);
            if (next > listEnd || next <= start) break;
            raf.seek(next);
        }
    }

    private void parsePdtaList(long listEnd) throws IOException {
        byte[] phdr = null, pbag = null, pgen = null, inst = null, ibag = null, igen = null, shdr = null;
        while (raf.getFilePointer() + 8L <= listEnd) {
            String id = readFourCC();
            long size = readUInt32LE();
            long start = raf.getFilePointer();
            if (size > 0 && size <= 64L * 1024L * 1024L) {
                if ("phdr".equals(id)) phdr = readBytes((int) size);
                else if ("pbag".equals(id)) pbag = readBytes((int) size);
                else if ("pgen".equals(id)) pgen = readBytes((int) size);
                else if ("inst".equals(id)) inst = readBytes((int) size);
                else if ("ibag".equals(id)) ibag = readBytes((int) size);
                else if ("igen".equals(id)) igen = readBytes((int) size);
                else if ("shdr".equals(id)) shdr = readBytes((int) size);
            }
            long next = start + size + (size & 1L);
            if (next > listEnd || next <= start) break;
            raf.seek(next);
        }

        if (pbag != null) pbagGenIdx = parseBagGenIndices(pbag);
        if (pgen != null) {
            int n = pgen.length / 4;
            pgenOper = new int[n];
            pgenAmount = new int[n];
            parseGenList(pgen, pgenOper, pgenAmount);
        }
        if (ibag != null) ibagGenIdx = parseBagGenIndices(ibag);
        if (igen != null) {
            int n = igen.length / 4;
            igenOper = new int[n];
            igenAmount = new int[n];
            parseGenList(igen, igenOper, igenAmount);
        }

        if (phdr != null && phdr.length >= 76) {
            int count = phdr.length / 38;
            ByteBuffer bb = ByteBuffer.wrap(phdr).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < count - 1; i++) {
                int base = i * 38;
                String name = readNullTerminated(phdr, base, 20).trim();
                int presetNum = bb.getShort(base + 20) & 0xFFFF;
                int bankNum = bb.getShort(base + 22) & 0xFFFF;
                int bagIdx = bb.getShort(base + 24) & 0xFFFF;
                int nextBagIdx = bb.getShort((i + 1) * 38 + 24) & 0xFFFF;
                if (name.isEmpty()) name = "Preset " + bankNum + ":" + presetNum;
                if (bagIdx < nextBagIdx && bagIdx < pbagGenIdx.length) {
                    presets.add(new Preset(name, presetNum, bankNum, bagIdx, Math.min(nextBagIdx, pbagGenIdx.length)));
                }
            }
        }

        if (inst != null && inst.length >= 44) {
            int count = inst.length / 22;
            ByteBuffer bb = ByteBuffer.wrap(inst).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < count - 1; i++) {
                int base = i * 22;
                String name = readNullTerminated(inst, base, 20).trim();
                int bagIdx = bb.getShort(base + 20) & 0xFFFF;
                int nextBagIdx = bb.getShort((i + 1) * 22 + 20) & 0xFFFF;
                instruments.add(new Instrument(name, bagIdx, Math.min(nextBagIdx, ibagGenIdx.length)));
            }
        }

        if (shdr != null && shdr.length >= 92) {
            int count = shdr.length / 46;
            ByteBuffer bb = ByteBuffer.wrap(shdr).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < count - 1; i++) {
                int base = i * 46;
                String name = readNullTerminated(shdr, base, 20).trim();
                long start = bb.getInt(base + 20) & 0xFFFFFFFFL;
                long end = bb.getInt(base + 24) & 0xFFFFFFFFL;
                long startLoop = bb.getInt(base + 28) & 0xFFFFFFFFL;
                long endLoop = bb.getInt(base + 32) & 0xFFFFFFFFL;
                int sampleRate = bb.getInt(base + 36);
                int origPitch = shdr[base + 40] & 0xFF;
                int pitchCorr = shdr[base + 41];
                int sampleLink = bb.getShort(base + 42) & 0xFFFF;
                int sampleType = bb.getShort(base + 44) & 0xFFFF;
                samples.add(new SampleHeader(name, start, end, startLoop, endLoop,
                        sampleRate > 0 ? sampleRate : 44100, origPitch, pitchCorr, sampleLink, sampleType));
            }
        }
    }

    private static int[] parseBagGenIndices(byte[] bag) {
        int count = bag.length / 4;
        int[] out = new int[count];
        ByteBuffer bb = ByteBuffer.wrap(bag).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) {
            out[i] = bb.getShort(i * 4) & 0xFFFF;
        }
        return out;
    }

    private static void parseGenList(byte[] gen, int[] oper, int[] amount) {
        ByteBuffer bb = ByteBuffer.wrap(gen).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < oper.length; i++) {
            oper[i] = bb.getShort(i * 4) & 0xFFFF;
            amount[i] = bb.getShort(i * 4 + 2);
        }
    }

    private static Map<Integer, Integer> readGenMap(int[] oper, int[] amount, int start, int end) {
        Map<Integer, Integer> map = new LinkedHashMap<>();
        int lim = Math.min(end, oper.length);
        for (int i = Math.max(0, start); i < lim; i++) {
            map.put(oper[i], amount[i]);
        }
        return map;
    }

    private static boolean matchesRange(Map<Integer, Integer> local, Map<Integer, Integer> global, int genId, int val) {
        Integer raw = local.containsKey(genId) ? local.get(genId) : global.get(genId);
        if (raw == null) return true;
        int lo = raw & 0xFF;
        int hi = (raw >> 8) & 0xFF;
        return val >= lo && val <= hi;
    }

    private static int getInstGen(Map<Integer, Integer> local, Map<Integer, Integer> global, int genId, int def) {
        Integer v = local.containsKey(genId) ? local.get(genId) : global.get(genId);
        return v == null ? def : v;
    }

    private static int getSigned(Map<Integer, Integer> local, Map<Integer, Integer> global, int genId, int def) {
        Integer v = local.containsKey(genId) ? local.get(genId) : global.get(genId);
        return v == null ? def : v;
    }

    private static float timecentsToSeconds(int tc) {
        if (tc <= -11900) return 0.001f;
        return (float) Math.pow(2.0, tc / 1200.0);
    }

    private String readFourCC() throws IOException {
        byte[] b = new byte[4];
        raf.readFully(b);
        return new String(b, StandardCharsets.US_ASCII);
    }

    private long readUInt32LE() throws IOException {
        byte[] b = new byte[4];
        raf.readFully(b);
        return (b[0] & 0xFFL) | ((b[1] & 0xFFL) << 8) | ((b[2] & 0xFFL) << 16) | ((b[3] & 0xFFL) << 24);
    }

    private byte[] readBytes(int size) throws IOException {
        byte[] b = new byte[size];
        raf.readFully(b);
        return b;
    }

    private static String readNullTerminated(byte[] buf, int off, int len) {
        int end = off;
        int max = Math.min(buf.length, off + len);
        while (end < max && buf[end] != 0) end++;
        return new String(buf, off, end - off, StandardCharsets.UTF_8);
    }

    @Override
    public synchronized void close() {
        sampleCache.clear();
        cachedSampleBytes = 0L;
        try {
            raf.close();
        } catch (IOException ignored) {}
    }
}
