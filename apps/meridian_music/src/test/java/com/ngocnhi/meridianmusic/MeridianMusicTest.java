package com.ngocnhi.meridianmusic;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Bộ kiểm thử toàn diện cho Meridian Music:
 * AutoEQ 10 băng tần, SpatialHissProtection, MmSpatialConfig, 4 tệp BRIR thực,
 * MmSpatialDsp (Full-Mix & Multi-Stem AI), MmTag (ID3v2 Unsync + FLAC + ReplayGain),
 * Mm (tiếng Việt, sắp xếp tự nhiên, định dạng), MmStemSeparator và store-meta.json.
 */
public class MeridianMusicTest {

    @Test public void replayGainDefaultsOffAndRespectsExistingChoices() {
        assertFalse(MmUserPrefs.REPLAY_GAIN_DEFAULT);
        assertFalse(MmUserPrefs.replayGainEnabled(replayGainPrefs(null)));
        assertTrue(MmUserPrefs.replayGainEnabled(replayGainPrefs(true)));
        assertFalse(MmUserPrefs.replayGainEnabled(replayGainPrefs(false)));
    }

    private static SharedPreferences replayGainPrefs(Boolean value) {
        return (SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> {
                    assertEquals("getBoolean", method.getName());
                    assertEquals("replay_gain", args[0]);
                    return value == null ? args[1] : value;
                });
    }

    @Test public void oldToneRoutesOpenTheSameEqualizerWithoutASubmenu() {
        assertTrue(MmUserPrefs.opensEqualizer("eq"));
        assertTrue(MmUserPrefs.opensEqualizer("audio"));
        assertTrue(MmUserPrefs.opensEqualizer("speed_pitch"));
        assertTrue(MmUserPrefs.opensEqualizer("bass_treble"));
        assertFalse(MmUserPrefs.opensEqualizer(null));
        assertFalse(MmUserPrefs.opensEqualizer("spatial"));
    }

    @Test public void staleNotificationCannotReviveOrStopAReplacementSelection() {
        MmMediaOwnership state = new MmMediaOwnership();
        assertFalse(state.acceptsNotification(0L));
        state.renewNotification(281L);
        assertTrue(state.acceptsNotification(281L));
        state.releaseMediaControls();
        assertFalse(state.acceptsNotification(281L));
        state.renewNotification(546L);
        assertFalse(state.acceptsNotification(281L));
        assertTrue(state.acceptsNotification(546L));
    }

    @Test public void queuedHeadsetPressCannotActAfterCloseOrExternalTakeover() {
        MmMediaOwnership state = new MmMediaOwnership();
        state.audiblePlaybackStarted();
        state.renewNotification(78L);
        long queued = state.notificationEpoch();
        assertTrue(state.canRunQueuedHeadset(queued, state.permitsGeneric(true, false, false)));
        assertFalse(state.canRunQueuedHeadset(queued, state.permitsGeneric(true, false, true)));
        assertTrue(state.releaseIfCompeting(true));
        assertFalse(state.canRunQueuedHeadset(queued, state.permitsGeneric(true, false, false)));
        state.audiblePlaybackStarted();
        state.renewNotification(79L);
        assertFalse(state.canRunQueuedHeadset(queued, state.permitsGeneric(true, true, false)));
        assertTrue(state.canRunQueuedHeadset(79L, state.permitsGeneric(true, true, false)));
    }

    @Test public void queuedTransientGainRechecksOwnershipTrackAndCompetingAudioAtDelivery() {
        MmMediaOwnership state = new MmMediaOwnership();
        int ticket = state.newFocusRequest();
        state.transientLoss(true);
        assertTrue(state.takeResume(ticket));
        assertTrue(state.canRunQueuedFocusResume(ticket, 21, 21, false));
        assertFalse(state.canRunQueuedFocusResume(ticket, 21, 21, true));
        assertFalse(state.canRunQueuedFocusResume(ticket, 21, 22, false));
        state.abandonFocus();
        assertFalse(state.canRunQueuedFocusResume(ticket, 21, 21, false));
        int nextOwner = state.newFocusRequest();
        assertFalse(state.takeResume(nextOwner));
    }

    @Test public void olderOnlinePrepareYieldsToNewButNotPreexistingExternalAudio() {
        MmMediaOwnership state = new MmMediaOwnership();
        state.beginPreparation(false);
        assertFalse(state.newCompetitionDuringPreparation(false));
        state.beginPreparation(true);
        assertTrue(state.newCompetitionDuringPreparation(true));
        state.releaseMediaControls();
        assertFalse(state.newCompetitionDuringPreparation(true));
        state.beginPreparation(true);
        assertFalse(state.newCompetitionDuringPreparation(true));
        state.finishPreparation();
        state.beginPreparation(false);
        assertTrue(state.newCompetitionDuringPreparation(true));
    }

    @Test public void restoredQueueDoesNotClaimMediaButtonsOrPublishMediaSession() {
        MmMediaOwnership state = new MmMediaOwnership();
        assertFalse(state.advertises(true, false));
        assertFalse(state.permitsGeneric(true, false, false));
        assertFalse(state.permitsGeneric(true, false, true));
        assertTrue(state.permitsGeneric(true, true, false));
        assertFalse(state.permitsGeneric(false, true, false));
    }

    @Test public void homeAndLegitimatePauseKeepTheCurrentSessionUntilExternalPlayback() {
        MmMediaOwnership state = new MmMediaOwnership();
        state.audiblePlaybackStarted();
        assertTrue(state.permitsGeneric(true, true, false));
        assertTrue(state.permitsGeneric(true, false, false));
        assertFalse(state.permitsGeneric(true, false, true));
        assertTrue(state.releaseIfCompeting(true));
        assertFalse(state.permitsGeneric(true, false, false));
        state.audiblePlaybackStarted();
        assertTrue(state.permitsGeneric(true, false, false));
    }

    @Test public void pausedCardClosedOrStoppedCannotBeReactivatedBySystemPlay() {
        MmMediaOwnership state = new MmMediaOwnership();
        state.audiblePlaybackStarted();
        assertTrue(state.advertises(true, false));
        state.releaseMediaControls();
        assertFalse(state.advertises(true, false));
        assertFalse(state.permitsGeneric(true, false, false));
    }

    @Test public void onlyConfirmedTransientLossCanResumeAndGainIsConsumedOnce() {
        MmMediaOwnership state = new MmMediaOwnership();
        int initial = state.newFocusRequest();
        assertFalse(state.takeResume(initial));
        state.transientLoss(false);
        assertFalse(state.takeResume(initial));
        state.transientLoss(true);
        assertTrue(state.takeResume(initial));
        assertFalse(state.takeResume(initial));
    }

    @Test public void explicitPausePermanentLossAndNewRequestClearOlderFocusGain() {
        MmMediaOwnership state = new MmMediaOwnership();
        int previous = state.newFocusRequest();
        state.transientLoss(true);
        state.abandonFocus();
        assertFalse(state.matches(previous));
        assertFalse(state.takeResume(previous));
        int active = state.newFocusRequest();
        state.transientLoss(true);
        assertFalse(state.takeResume(previous));
        state.cancelResume();
        assertFalse(state.takeResume(active));
        state.transientLoss(true);
        assertTrue(state.takeResume(active));
    }

    @Test public void onlineTracksStayInSavedListsWithoutNetworkOrFiles() throws Exception {
        File local = File.createTempFile("music-present", ".mp3");
        try {
            String youtube = "yt://dQw4w9WgXcQ";
            String soundCloud = MmOnlineExtractor.toOnlineUri(MmOnlineExtractor.SOURCE_SOUNDCLOUD, "https://soundcloud.com/artist/track");
            String content = "content://documents/track";
            String missing = local.getAbsolutePath() + ".removed";
            assertEquals(Arrays.asList(youtube, local.getAbsolutePath(), soundCloud, content),
                    Mm.existing(Arrays.asList(youtube, missing, local.getAbsolutePath(), soundCloud, content, null, "")));
            assertTrue(Mm.isAvailableEntry(youtube));
            assertTrue(Mm.isAvailableEntry(soundCloud));
            assertFalse(Mm.isAvailableEntry(missing));
        } finally {
            local.delete();
        }
    }

    @Test public void beatMixPreservesPlayedPrefixAndRejectsStaleResults() {
        List<String> original = Arrays.asList("played.mp3", "current.mp3", "far.mp3", "close.mp3", "yt://online");
        java.util.Map<String, Float> bpm = new java.util.HashMap<>();
        bpm.put("current.mp3", 65f);
        bpm.put("far.mp3", 130f);
        bpm.put("close.mp3", 67f);
        List<String> mixed = MmBpmAnalyzer.buildRemainingMix(original, 1, bpm);
        assertEquals(Arrays.asList("played.mp3", "current.mp3", "close.mp3", "far.mp3", "yt://online"), mixed);
        assertTrue(MmBpmAnalyzer.sameQueueForMix(original, 1, 3, original, 1, 3));
        assertFalse(MmBpmAnalyzer.sameQueueForMix(original, 1, 3, mixed, 1, 3));
        assertFalse(MmBpmAnalyzer.sameQueueForMix(original, 1, 3, original, 1, 4));
        assertFalse(MmBpmAnalyzer.sameQueueForMix(original, 1, 3, original, 2, 3));
        assertEquals(4, MmBpmAnalyzer.mixCrossfade(mixed, 1, bpm, 0));
        assertEquals(0, MmBpmAnalyzer.mixCrossfade(mixed, 3, bpm, 0));
    }

    @Test
    public void testHeadphoneEqParseAutoEqTxt() {
        String sample = "Preamp: -4.2 dB\n"
                + "Filter 1: ON LSC Fc 105 Hz Gain 3.5 dB Q 0.70\n"
                + "Filter 2: ON PK Fc 250 Hz Gain -1.8 dB Q 1.41\n"
                + "Filter 3: ON HSC Fc 9500 Hz Gain -2.0 dB Q 0.71\n"
                + "Filter 4: ON PK Fc 16000 Hz Gain 25.0 dB Q 0.01\n"; // vượt biên -> phải clamp
        MmHeadphoneEq.Profile p = MmHeadphoneEq.parse(sample);
        assertTrue(p.isActive());
        assertEquals(-4.2f, p.preampDb, 0.01f);
        assertEquals(4, p.bands.size());
        assertEquals(MmHeadphoneEq.TYPE_LOW_SHELF, p.bands.get(0).type);
        assertEquals(MmHeadphoneEq.TYPE_PEAKING, p.bands.get(1).type);
        assertEquals(MmHeadphoneEq.TYPE_HIGH_SHELF, p.bands.get(2).type);
        assertEquals(18.0f, p.bands.get(3).gainDb, 0.01f);
        assertEquals(0.1f, p.bands.get(3).q, 0.001f);
    }

    @Test
    public void testHeadphoneEqAllPresetsFrequencyResponse() {
        int sr = 48000;
        for (int preset = 0; preset < MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ; preset++) {
            MmHeadphoneEq.Profile prof = MmHeadphoneEq.resolve(preset, "");
            if (preset == MmHeadphoneEq.PRESET_OFF) {
                assertFalse(prof.isActive());
                continue;
            }
            assertTrue("Preset " + preset + " phải hoạt động", prof.isActive());
            float lowGain = measureSineGain(prof, 60.0, sr);
            float midGain = measureSineGain(prof, 3000.0, sr);
            assertFalse(Float.isNaN(lowGain) || Float.isInfinite(lowGain));
            assertFalse(Float.isNaN(midGain) || Float.isInfinite(midGain));
            if (preset == MmHeadphoneEq.PRESET_BASS_BOOST) {
                assertTrue("Bass Boost phải tăng dải 60 Hz mạnh hơn 3 kHz", lowGain > midGain * 1.4f);
            } else if (preset == MmHeadphoneEq.PRESET_VOICE_AUDIOBOOK) {
                assertTrue("Giọng nói phải ưu tiên dải 3 kHz hơn 60 Hz", midGain > lowGain * 1.4f);
            }
        }
    }

    private static float measureSineGain(MmHeadphoneEq.Profile prof, double freqHz, int sr) {
        MmHeadphoneEq.BiquadStereo[] bqs = new MmHeadphoneEq.BiquadStereo[prof.bands.size()];
        for (int i = 0; i < prof.bands.size(); i++) {
            bqs[i] = new MmHeadphoneEq.BiquadStereo(prof.bands.get(i), sr);
        }
        float pre = (float) Math.pow(10.0, prof.preampDb / 20.0);
        double outSq = 0.0;
        int n = 4096;
        for (int i = 0; i < n; i++) {
            float x = (float) Math.sin(2.0 * Math.PI * freqHz * i / sr) * pre;
            for (MmHeadphoneEq.BiquadStereo b : bqs) x = b.processL(x);
            if (i >= 1024) outSq += x * x;
        }
        return (float) Math.sqrt(outSq / (n - 1024));
    }

    @Test
    public void testHissProtectionThreeModes() {
        int frames = 512;
        float[] hissOff = makeHighFreqTone(frames, 9500.0, 48000);
        float[] hissAuto = Arrays.copyOf(hissOff, hissOff.length);
        float[] hissStrong = Arrays.copyOf(hissOff, hissOff.length);
        float origRms = rms(hissOff);

        MmHissProtection pOff = new MmHissProtection();
        pOff.configure(48000, MmHissProtection.MODE_OFF);
        for (int b = 0; b < 30; b++) pOff.processWetInPlace(hissOff, frames);

        MmHissProtection pAuto = new MmHissProtection();
        pAuto.configure(48000, MmHissProtection.MODE_AUTO);
        for (int b = 0; b < 30; b++) {
            hissAuto = makeHighFreqTone(frames, 9500.0, 48000);
            pAuto.processWetInPlace(hissAuto, frames);
        }

        MmHissProtection pStrong = new MmHissProtection();
        pStrong.configure(48000, MmHissProtection.MODE_STRONG);
        for (int b = 0; b < 30; b++) {
            hissStrong = makeHighFreqTone(frames, 9500.0, 48000);
            pStrong.processWetInPlace(hissStrong, frames);
        }

        assertEquals("Chế độ Tắt không được thay đổi tín hiệu", origRms, rms(hissOff), 1e-5f);
        assertTrue("Chế độ Tự động phải giảm tiếng xì cao tần", rms(hissAuto) < origRms * 0.92f);
        assertTrue("Chế độ Mạnh phải giảm mạnh hơn Tự động", rms(hissStrong) < rms(hissAuto));
    }

    @Test
    public void testSpatialConfigCopyTrajectoriesAndPostures() {
        MmSpatialConfig c = new MmSpatialConfig();
        assertFalse(c.needsDspEngine());
        c.preGainDb = 6f;
        assertTrue(c.needsDspEngine());

        c.applyPosturePreset(1);
        assertTrue(c.enabled);
        assertEquals(-55f, c.azimuthDeg, 0.01f);
        c.applyPosturePreset(2);
        assertEquals(55f, c.azimuthDeg, 0.01f);
        c.applyPosturePreset(3);
        assertEquals(35f, c.elevationDeg, 0.01f);

        MmSpatialConfig cp = c.copy();
        cp.layers[0].azimuthDeg = 42f;
        assertNotEquals("copy() phải sao chép sâu LayerPose", c.layers[0].azimuthDeg, cp.layers[0].azimuthDeg, 0.01f);

        float[] pose = new float[3];
        for (int tr = 0; tr < MmSpatialConfig.TRAJ_NAMES.length; tr++) {
            c.trajectory = tr;
            for (float t = 0f; t <= 12f; t += 1.5f) {
                c.evaluateTrajectory(t, pose);
                assertFalse(Float.isNaN(pose[0]) || Float.isNaN(pose[1]) || Float.isNaN(pose[2]));
                assertTrue("Khoảng cách phải >= 0.5m", pose[2] >= 0.5f && pose[2] <= 6.0f);
            }
        }
    }

    @Test
    public void testBrirWavAssetsIntegrity() throws Exception {
        File brirDir = new File("apps/meridian_music/src/main/assets/brir");
        assertTrue("Thư mục assets/brir phải tồn tại", brirDir.isDirectory());
        String[] expected = {
                "wdr_control_room_ku100.wav",
                "binaural_listening_room.wav",
                "ku100_anechoic_stereo.wav",
                "fabian_studio_stereo.wav"
        };
        for (String name : expected) {
            File f = new File(brirDir, name);
            assertTrue("Thiếu tệp BRIR " + name, f.isFile() && f.length() > 1024L);
            byte[] hdr = Files.readAllBytes(f.toPath());
            ByteBuffer bb = ByteBuffer.wrap(hdr, 0, 36).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals("RIFF", new String(hdr, 0, 4, StandardCharsets.US_ASCII));
            assertEquals("WAVE", new String(hdr, 8, 4, StandardCharsets.US_ASCII));
            short fmtTag = bb.getShort(20);
            short channels = bb.getShort(22);
            int sampleRate = bb.getInt(24);
            short bits = bb.getShort(34);
            assertEquals("BRIR phải là IEEE Float 32-bit", 3, fmtTag);
            assertEquals("BRIR phải là 4 kênh True-Stereo", 4, channels);
            assertEquals("BRIR phải là 48000 Hz", 48000, sampleRate);
            assertEquals(32, bits);
        }
    }

    @Test
    public void testSpatialDspFullMixAllModesRoomsAndLimiter() {
        MmSpatialDsp dsp = new MmSpatialDsp(null);
        MmSpatialConfig cfg = new MmSpatialConfig();
        cfg.enabled = true;
        cfg.preserveBass = true;
        cfg.preGainDb = 12f; // Tăng +12 dB để thử tải Soft-Knee Limiter -1.0 dBFS
        cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_HARMAN_BALANCED;
        cfg.hissProtection = MmHissProtection.MODE_AUTO;

        int frames = 512;
        float[] in = new float[frames * 2];
        float[] out = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            in[i * 2] = 0.7f * (float) Math.sin(2.0 * Math.PI * 440.0 * i / 48000.0);
            in[i * 2 + 1] = 0.7f * (float) Math.sin(2.0 * Math.PI * 660.0 * i / 48000.0);
        }

        for (int room = 0; room < MmSpatialConfig.ROOM_NAMES.length; room++) {
            for (int sm = 0; sm < MmSpatialConfig.STEREO_NAMES.length; sm++) {
                cfg.roomPreset = room;
                cfg.stereoMode = sm;
                dsp.configure(48000, frames, cfg);
                dsp.process(in, out, frames, 1.25);
                float peak = 0f;
                for (float v : out) {
                    assertFalse("DSP đầu ra không được NaN/Inf", Float.isNaN(v) || Float.isInfinite(v));
                    peak = Math.max(peak, Math.abs(v));
                }
                assertTrue("Đầu ra phải có tín hiệu", peak > 0.05f);
                assertTrue("Soft-Knee Limiter phải giữ đỉnh <= 0.995f", peak <= 0.995f);
            }
        }
        dsp.release();
    }

    @Test
    public void testSpatialDspMultiStemsAiSyncMuteSolo() {
        MmSpatialDsp dsp = new MmSpatialDsp(null);
        MmSpatialConfig cfg = new MmSpatialConfig();
        cfg.enabled = true;
        cfg.mode = MmSpatialConfig.MODE_MULTI_LAYER;
        cfg.roomPreset = MmSpatialConfig.ROOM_STUDIO;

        int frames = 512;
        float[] vocals = makeHighFreqTone(frames, 1000.0, 48000);
        float[] drums = makeHighFreqTone(frames, 3000.0, 48000);
        float[] bass = makeHighFreqTone(frames, 80.0, 48000);
        float[] other = makeHighFreqTone(frames, 500.0, 48000);
        float[] out = new float[frames * 2];

        // 1. Phát đầy đủ 4 lớp
        dsp.configure(48000, frames, cfg);
        dsp.processMultiStems(vocals, drums, bass, other, out, frames, 0.5);
        assertTrue("Phát 4 stem phải có âm thanh", rms(out) > 0.05f);

        // 2. Tắt tiếng (Mute) cả 4 lớp -> phải im lặng hoàn toàn
        for (int i = 0; i < 4; i++) cfg.layers[i].muted = true;
        dsp.updateConfig(cfg);
        dsp.reset();
        dsp.processMultiStems(vocals, drums, bass, other, out, frames, 0.5);
        assertEquals("Mute cả 4 lớp phải im lặng", 0f, rms(out), 1e-5f);

        // 3. Bật Solo lớp Giọng hát (dù đang muted) -> phải phát đúng lớp Giọng hát
        cfg.layers[0].solo = true;
        dsp.updateConfig(cfg);
        dsp.processMultiStems(vocals, drums, bass, other, out, frames, 0.5);
        assertTrue("Solo lớp Giọng hát phải phát tiếng", rms(out) > 0.02f);
        dsp.release();
    }

    @Test
    public void testTagReaderId3v2UnsyncAndReplayGain() throws Exception {
        File tmp = File.createTempFile("mm_unsync_", ".mp3");
        tmp.deleteOnExit();

        // Tạo payload ID3v2.3 gồm khung TIT2, TPE1 và TXXX (REPLAYGAIN_TRACK_GAIN)
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        writeId3Frame(frames, "TIT2", buildIsoText("Bài Hát Kiểm Thử"));
        writeId3Frame(frames, "TPE1", buildIsoText("Ca Sĩ Meridian"));
        ByteArrayOutputStream txxx = new ByteArrayOutputStream();
        txxx.write(0x00); // ISO-8859-1
        txxx.write("REPLAYGAIN_TRACK_GAIN".getBytes(StandardCharsets.ISO_8859_1));
        txxx.write(0x00);
        txxx.write("-6.50 dB".getBytes(StandardCharsets.ISO_8859_1));
        writeId3Frame(frames, "TXXX", txxx.toByteArray());

        // Áp dụng Unsynchronization (chèn 0x00 sau mọi byte 0xFF)
        byte[] raw = frames.toByteArray();
        ByteArrayOutputStream unsynced = new ByteArrayOutputStream();
        for (byte b : raw) {
            unsynced.write(b);
            if ((b & 0xFF) == 0xFF) unsynced.write(0x00);
        }
        byte[] body = unsynced.toByteArray();
        int sz = body.length;

        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(new byte[]{'I', 'D', '3', 3, 0, (byte) 0x80}); // ID3v2.3 + cờ Unsync 0x80
            fos.write(new byte[]{
                    (byte) ((sz >> 21) & 0x7F),
                    (byte) ((sz >> 14) & 0x7F),
                    (byte) ((sz >> 7) & 0x7F),
                    (byte) (sz & 0x7F)
            });
            fos.write(body);
        }

        MmTag.Meta m = MmTag.read(tmp);
        assertEquals("Bài Hát Kiểm Thử", m.title);
        assertEquals("Ca Sĩ Meridian", m.artist);
        assertEquals(-6.5f, m.replayGainDb, 0.01f);
        assertEquals(-6.5f, MmTag.replayGainDb(tmp), 0.01f);
    }

    @Test
    public void testTagReaderFlacVorbisComments() throws Exception {
        File tmp = File.createTempFile("mm_flac_", ".flac");
        tmp.deleteOnExit();

        ByteArrayOutputStream vc = new ByteArrayOutputStream();
        writeLe32(vc, 4);
        vc.write("test".getBytes(StandardCharsets.UTF_8));
        String[] comments = {
                "TITLE=Bản Nhạc Lossless",
                "ARTIST=Nghệ Sĩ Phòng Thu",
                "ALBUM=Album 3D",
                "REPLAYGAIN_TRACK_GAIN=-4.25 dB"
        };
        writeLe32(vc, comments.length);
        for (String c : comments) {
            byte[] b = c.getBytes(StandardCharsets.UTF_8);
            writeLe32(vc, b.length);
            vc.write(b);
        }
        byte[] vcBytes = vc.toByteArray();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(new byte[]{'f', 'L', 'a', 'C'});
            fos.write(0x80 | 4); // last-metadata-block flag + type 4 (VORBIS_COMMENT)
            fos.write((vcBytes.length >> 16) & 0xFF);
            fos.write((vcBytes.length >> 8) & 0xFF);
            fos.write(vcBytes.length & 0xFF);
            fos.write(vcBytes);
        }

        MmTag.Meta m = MmTag.read(tmp);
        assertEquals("Bản Nhạc Lossless", m.title);
        assertEquals("Nghệ Sĩ Phòng Thu", m.artist);
        assertEquals("Album 3D", m.album);
        assertEquals(-4.25f, m.replayGainDb, 0.01f);
    }

    @Test
    public void testVietnameseFoldClockSpokenAndAudioExts() {
        assertEquals("duong ve que huong", Mm.fold("Đường Về Quê Hương"));
        assertEquals("2:05", Mm.clock(125_000L));
        assertEquals("1:01:05", Mm.clock(3_665_000L));
        assertTrue(Mm.isAudio("track.flac"));
        assertTrue(Mm.isAudio("audiobook.m4b"));
        assertTrue(Mm.isAudio("lossless.ape"));
        assertTrue(Mm.isAudio("music.dsf"));
        assertFalse(Mm.isAudio("document.pdf"));
        assertTrue("Sắp xếp tự nhiên: Bài 2 phải đứng trước Bài 10",
                Mm.NATURAL.compare("/music/Bai 2.mp3", "/music/Bai 10.mp3") < 0);
    }

    @Test
    public void testStemSeparatorConstants() {
        assertEquals(44100, MmStemSeparator.MODEL_SR);
        assertEquals(48000, MmStemSeparator.OUT_SR);
        assertEquals(343_980, MmStemSeparator.CHUNK_FRAMES);
        assertEquals(85_995, MmStemSeparator.OVERLAP_FRAMES);
        assertEquals(257_985, MmStemSeparator.STEP_FRAMES);
        assertEquals(64, MmStemSeparator.MODEL_SHA256.length());
        assertEquals(4, MmStemSeparator.STEM_FILES.length);
    }

    @Test
    public void testStoreMetaJsonAndRepositoryCleanliness() throws Exception {
        File metaFile = new File("apps/meridian_music/store-meta.json");
        String raw = new String(Files.readAllBytes(metaFile.toPath()), StandardCharsets.UTF_8);
        JSONObject meta = new JSONObject(raw);
        assertEquals("meridian_music", meta.getString("id"));
        assertTrue(meta.getInt("versionCode") >= 3);
        assertEquals("com.ngocnhi.meridianmusic.MusicToolProvider", meta.getString("toolProviderClass"));
        JSONArray cmds = meta.getJSONArray("commands");
        assertEquals(16, cmds.length());
        for (int i = 0; i < cmds.length(); i++) {
            assertFalse(cmds.getJSONObject(i).getString("id").startsWith("speed_"));
        }

        // Đảm bảo đã xóa tệp trùng lặp MmHrtfData.java và vẫn giữ MmLookup.java
        assertFalse("MmHrtfData.java phải đã bị xóa",
                new File("apps/meridian_music/src/main/java/com/ngocnhi/meridianmusic/MmHrtfData.java").exists());
        assertTrue("MmLookup.java phải được giữ nguyên",
                new File("apps/meridian_music/src/main/java/com/ngocnhi/meridianmusic/MmLookup.java").isFile());
    }

    // ---- Helpers ----

    @Test
    public void testSonicWsolaSpeedAndPitchIndependent() {
        int sr = 48000;
        int inFrames = sr; // 1.0 second
        float[] tone440 = makeHighFreqTone(inFrames, 440.0, sr);

        // 1. Tốc độ 2.5x (vượt giới hạn 2.0x của HAL Android) -> độ dài ra ~0.40s
        MmSonicPitch fast = new MmSonicPitch();
        fast.configure(sr);
        fast.setSpeed(2.5f);
        fast.setPitch(1.0f);
        fast.write(tone440, inFrames);
        int availFast = fast.availableFrames();
        float[] outFast = new float[Math.max(2, availFast * 2)];
        int gotFast = fast.read(outFast, availFast);
        assertTrue("Tốc độ 2.5x phải rút ngắn khung (nhận " + gotFast + ")", gotFast > inFrames * 0.25 && gotFast < inFrames * 0.55);
        assertTrue("Tín hiệu ra 2.5x phải có năng lượng hữu hạn", rms(outFast) > 0.05f && Float.isFinite(rms(outFast)));

        // 2. Tốc độ 0.5x -> độ dài ra ~2.0s
        MmSonicPitch slow = new MmSonicPitch();
        slow.configure(sr);
        slow.setSpeed(0.5f);
        slow.setPitch(1.0f);
        slow.write(tone440, inFrames);
        int availSlow = slow.availableFrames();
        assertTrue("Tốc độ 0.5x phải kéo dài khung (nhận " + availSlow + ")", availSlow > inFrames * 1.6 && availSlow < inFrames * 2.3);

        // 3. Dịch cao độ +12 nửa cung (2.0x) nhưng giữ tốc độ 1.0x -> thời lượng giữ nguyên ~1.0s, tần số tăng gấp đôi
        MmSonicPitch upOctave = new MmSonicPitch();
        upOctave.configure(sr);
        upOctave.setSpeed(1.0f);
        upOctave.setSemitones(12f);
        assertEquals(2.0f, upOctave.getPitch(), 0.01f);
        assertEquals(12.0f, MmSonicPitch.semitonesFromPitch(2.0f), 0.01f);
        assertEquals(-12.0f, MmSonicPitch.semitonesFromPitch(0.5f), 0.01f);
        upOctave.write(tone440, inFrames);
        int availUp = upOctave.availableFrames();
        assertTrue("Đổi pitch +12 nửa cung ở speed 1.0x phải giữ gần đúng thời lượng gốc (nhận " + availUp + ")",
                availUp > inFrames * 0.75 && availUp < inFrames * 1.25);
        float[] outUp = new float[availUp * 2];
        upOctave.read(outUp, availUp);
        int zcIn = countZeroCrossingsLeft(tone440, Math.min(inFrames, availUp));
        int zcOut = countZeroCrossingsLeft(outUp, Math.min(inFrames, availUp));
        assertTrue("Tần số sau +12 nửa cung phải tăng gần gấp đôi (in=" + zcIn + ", out=" + zcOut + ")",
                zcOut > zcIn * 1.75 && zcOut < zcIn * 2.25);
    }

    @Test
    public void testBpmAnalyzerSyntheticBeatsAndAutoMix() {
        int sr = 44100;
        // 1. Tạo chuỗi xung trống 120 BPM (0.5 giây / phách) dài 12 giây
        float[] beats120 = makeBeatTrain(sr, 12.0, 120.0);
        MmBpmAnalyzer.Result r120 = MmBpmAnalyzer.estimateFromMono(beats120, sr);
        assertTrue("Phải phát hiện đúng ~120 BPM (nhận " + r120.bpm + ")", Math.abs(r120.bpm - 120f) <= 3.0f);

        // 2. Tạo chuỗi xung trống 90 BPM dài 12 giây
        float[] beats90 = makeBeatTrain(sr, 12.0, 90.0);
        MmBpmAnalyzer.Result r90 = MmBpmAnalyzer.estimateFromMono(beats90, sr);
        assertTrue("Phải phát hiện đúng ~90 BPM (nhận " + r90.bpm + ")", Math.abs(r90.bpm - 90f) <= 3.0f);

        // 3. Kiểm tra Beat-Matched Crossfade (120 BPM -> 8 phách = 4 giây)
        assertEquals(2, MmBpmAnalyzer.beatMatchedCrossfadeSec(120f));
        assertEquals(4, MmBpmAnalyzer.beatMatchedCrossfadeSec(65f));

        // 4. Kiểm tra sắp xếp hàng đợi Auto-Mix Nearest-Neighbor giữ bài đang phát ở đầu
        java.util.List<String> q = java.util.Arrays.asList("a.mp3", "b.mp3", "c.mp3", "d.mp3");
        java.util.Map<String, Float> bpmMap = new java.util.HashMap<>();
        bpmMap.put("a.mp3", 100f);
        bpmMap.put("b.mp3", 130f);
        bpmMap.put("c.mp3", 104f);
        bpmMap.put("d.mp3", 118f);
        java.util.List<String> ordered = MmBpmAnalyzer.buildAutoMixOrder(q, 0, bpmMap);
        assertEquals("a.mp3", ordered.get(0));
        assertEquals("c.mp3", ordered.get(1)); // gần 100 BPM nhất (104)
        assertEquals("d.mp3", ordered.get(2)); // gần 104 BPM nhất (118)
        assertEquals("b.mp3", ordered.get(3)); // gần 118 BPM nhất (130)
    }


    @Test
    public void testOnlineExtractorUrisAndCacheHelpers() {
        // 1. Khởi tạo NewPipeExtractor v0.27.1 an toàn trên JVM
        MmOnlineExtractor.ensureInit();

        // 2. Định danh ảo bền vững YouTube & SoundCloud
        String ytUri = MmOnlineExtractor.toOnlineUri(MmOnlineExtractor.SOURCE_YOUTUBE, "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12");
        assertEquals("yt://dQw4w9WgXcQ", ytUri);
        assertTrue(MmOnlineExtractor.isOnlineUri(ytUri));
        assertTrue(MmOnlineExtractor.isYouTubeUri(ytUri));
        assertFalse(MmOnlineExtractor.isSoundCloudUri(ytUri));
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", MmOnlineExtractor.toPageUrl(ytUri));

        String scUrl = "https://soundcloud.com/artist-name/track-title";
        String scUri = MmOnlineExtractor.toOnlineUri(MmOnlineExtractor.SOURCE_SOUNDCLOUD, scUrl);
        assertTrue(MmOnlineExtractor.isOnlineUri(scUri));
        assertTrue(MmOnlineExtractor.isSoundCloudUri(scUri));
        assertEquals(scUrl, MmOnlineExtractor.toPageUrl(scUri));

        // 3. Làm sạch tên tệp & mã băm bộ đệm ổn định
        assertEquals("Son Tung MTP Lac Troi", MmOnlineCache.sanitizeFileName("Son Tung: MTP / Lac*Troi?"));
        assertEquals(MmOnlineCache.hashKey(ytUri), MmOnlineCache.hashKey("yt://dQw4w9WgXcQ"));
    }


    @Test
    public void testOnlineCacheRangeAndHlsDownload() throws Exception {
        // Tạo dữ liệu 4.5 MB (> 2 MB Range chunk -> buộc chia 3 đoạn HTTP 206)
        final byte[] bigPayload = new byte[4 * 1024 * 1024 + 512 * 1024];
        for (int i = 0; i < bigPayload.length; i++) bigPayload[i] = (byte) ((i * 31 + 7) & 0xFF);

        final byte[] hlsInit = "FTYP_INIT_HEADER".getBytes(StandardCharsets.UTF_8);
        final byte[] hlsSeg1 = "AUDIO_SEG_1_DATA".getBytes(StandardCharsets.UTF_8);
        final byte[] hlsSeg2 = "AUDIO_SEG_2_DATA".getBytes(StandardCharsets.UTF_8);

        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        int port = srv.getAddress().getPort();

        srv.createContext("/prog.m4a", exchange -> {
            String range = exchange.getRequestHeaders().getFirst("Range");
            if (range != null && range.startsWith("bytes=")) {
                String[] parts = range.substring(6).split("-");
                int start = Integer.parseInt(parts[0]);
                int end = (parts.length > 1 && !parts[1].isEmpty())
                        ? Math.min(bigPayload.length - 1, Integer.parseInt(parts[1]))
                        : (bigPayload.length - 1);
                int len = end - start + 1;
                exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + end + "/" + bigPayload.length);
                exchange.sendResponseHeaders(206, len);
                try (java.io.OutputStream os = exchange.getResponseBody()) {
                    os.write(bigPayload, start, len);
                }
            } else {
                exchange.sendResponseHeaders(200, bigPayload.length);
                try (java.io.OutputStream os = exchange.getResponseBody()) {
                    os.write(bigPayload);
                }
            }
        });

        srv.createContext("/master.m3u8", exchange -> {
            byte[] body = ("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=64000\nlow.m3u8\n"
                    + "#EXT-X-STREAM-INF:BANDWIDTH=160000\nhigh.m3u8\n").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        srv.createContext("/high.m3u8", exchange -> {
            byte[] body = ("#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4.0,\nseg1.m4s\n#EXTINF:4.0,\nseg2.m4s\n#EXT-X-ENDLIST\n")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        srv.createContext("/init.mp4", exchange -> {
            exchange.sendResponseHeaders(200, hlsInit.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) { os.write(hlsInit); }
        });
        srv.createContext("/seg1.m4s", exchange -> {
            exchange.sendResponseHeaders(200, hlsSeg1.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) { os.write(hlsSeg1); }
        });
        srv.createContext("/seg2.m4s", exchange -> {
            exchange.sendResponseHeaders(200, hlsSeg2.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) { os.write(hlsSeg2); }
        });
        srv.start();
        try {
            // 1. Kiểm thử tải phân đoạn HTTP Range 2MB
            File rangeOut = File.createTempFile("mm_range_", ".m4a");
            rangeOut.deleteOnExit();
            MmOnlineCache.downloadProgressiveRange("http://127.0.0.1:" + port + "/prog.m4a", rangeOut, -1L);
            byte[] gotBig = java.nio.file.Files.readAllBytes(rangeOut.toPath());
            assertArrayEquals("Tải phân đoạn Range 4.5MB phải khớp từng byte", bigPayload, gotBig);

            // 2. Kiểm thử tải & ghép HLS Master + #EXT-X-MAP + 2 phân đoạn
            File hlsOut = File.createTempFile("mm_hls_", ".part");
            hlsOut.deleteOnExit();
            String ext = MmOnlineCache.downloadHlsToFile("http://127.0.0.1:" + port + "/master.m3u8", hlsOut);
            assertEquals("m4a", ext);
            String merged = new String(java.nio.file.Files.readAllBytes(hlsOut.toPath()), StandardCharsets.UTF_8);
            assertEquals("FTYP_INIT_HEADERAUDIO_SEG_1_DATAAUDIO_SEG_2_DATA", merged);
        } finally {
            srv.stop(0);
        }
    }

    @Test
    public void testFfPcmNativeSafeFallbackOnJvm() {
        // Trên JVM host không có libmeridian_spatial.so: isAvailable() phải trả false an toàn, không crash
        assertFalse(MmFfPcmNative.isAvailable());
    }

    private static int countZeroCrossingsLeft(float[] stereo, int frames) {
        int c = 0;
        for (int i = 1; i < frames; i++) {
            float prev = stereo[(i - 1) * 2];
            float cur = stereo[i * 2];
            if ((prev <= 0f && cur > 0f) || (prev >= 0f && cur < 0f)) c++;
        }
        return c;
    }

    @Test
    public void testOnlineFilterAndSortOptions() {
        long now = System.currentTimeMillis();
        long dayMs = 86400000L;
        List<MmOnlineExtractor.OnlineTrack> raw = new java.util.ArrayList<>();
        raw.add(new MmOnlineExtractor.OnlineTrack("yt://a", "https://www.youtube.com/watch?v=a",
                "Short Recent", "A", 180000L, MmOnlineExtractor.SOURCE_YOUTUBE, "", now - 5L * dayMs, false, 0));
        raw.add(new MmOnlineExtractor.OnlineTrack("sc://b", "https://soundcloud.com/b",
                "Medium Year", "B", 600000L, MmOnlineExtractor.SOURCE_SOUNDCLOUD, "", now - 120L * dayMs, false, 0));
        raw.add(new MmOnlineExtractor.OnlineTrack("yt://c", "https://www.youtube.com/watch?v=c",
                "Long Old", "C", 1500000L, MmOnlineExtractor.SOURCE_YOUTUBE, "", now - 500L * dayMs, false, 0));

        MmOnlineExtractor.FilterOptions f = new MmOnlineExtractor.FilterOptions();
        f.duration = MmOnlineExtractor.DUR_SHORT;
        List<MmOnlineExtractor.OnlineTrack> shortRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals(1, shortRes.size());
        assertEquals("yt://a", shortRes.get(0).uri);

        f.reset();
        f.duration = MmOnlineExtractor.DUR_MEDIUM;
        List<MmOnlineExtractor.OnlineTrack> medRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals(1, medRes.size());
        assertEquals("sc://b", medRes.get(0).uri);

        f.reset();
        f.duration = MmOnlineExtractor.DUR_LONG;
        List<MmOnlineExtractor.OnlineTrack> longRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals(1, longRes.size());
        assertEquals("yt://c", longRes.get(0).uri);

        f.reset();
        f.age = MmOnlineExtractor.AGE_RECENT;
        List<MmOnlineExtractor.OnlineTrack> recentRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals(1, recentRes.size());
        assertEquals("yt://a", recentRes.get(0).uri);

        f.reset();
        f.age = MmOnlineExtractor.AGE_OLDER;
        List<MmOnlineExtractor.OnlineTrack> oldRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals(1, oldRes.size());
        assertEquals("yt://c", oldRes.get(0).uri);

        f.reset();
        f.sort = MmOnlineExtractor.SORT_LONGEST;
        List<MmOnlineExtractor.OnlineTrack> longestRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals("yt://c", longestRes.get(0).uri);
        assertEquals("yt://a", longestRes.get(2).uri);

        f.sort = MmOnlineExtractor.SORT_OLDEST;
        List<MmOnlineExtractor.OnlineTrack> oldestRes = MmOnlineExtractor.applyFiltersAndSort(raw, f, now);
        assertEquals("yt://c", oldestRes.get(0).uri);
        assertEquals("yt://a", oldestRes.get(2).uri);
        assertTrue(f.summary().contains("Cũ nhất trước"));
    }

    private static float[] makeBeatTrain(int sr, double sec, double bpm) {
        int n = (int) (sr * sec);
        float[] mono = new float[n];
        double step = 60.0 / bpm * sr;
        for (double pos = 0.0; pos < n; pos += step) {
            int p0 = (int) pos;
            int burst = Math.min(1800, n - p0);
            for (int k = 0; k < burst; k++) {
                double env = Math.exp(-k / 320.0);
                mono[p0 + k] += (float) (env * Math.sin(2.0 * Math.PI * 110.0 * k / sr));
            }
        }
        return mono;
    }

    private static float[] makeHighFreqTone(int frames, double freqHz, int sr) {
        float[] buf = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            float v = 0.4f * (float) Math.sin(2.0 * Math.PI * freqHz * i / sr);
            buf[i * 2] = v;
            buf[i * 2 + 1] = v;
        }
        return buf;
    }

    private static float rms(float[] buf) {
        double sq = 0.0;
        for (float v : buf) sq += v * v;
        return (float) Math.sqrt(sq / Math.max(1, buf.length));
    }

    private static byte[] buildIsoText(String s) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x03); // UTF-8
        out.write(s.getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static void writeId3Frame(ByteArrayOutputStream out, String id, byte[] payload) throws Exception {
        out.write(id.getBytes(StandardCharsets.US_ASCII));
        int len = payload.length;
        out.write((len >> 24) & 0xFF);
        out.write((len >> 16) & 0xFF);
        out.write((len >> 8) & 0xFF);
        out.write(len & 0xFF);
        out.write(0);
        out.write(0);
        out.write(payload);
    }

    private static void writeLe32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
        out.write((v >> 16) & 0xFF);
        out.write((v >> 24) & 0xFF);
    }

    @Test public void playbackIconWorksWithActivityOnlyHost() {
        assertNotEquals(0, MmPlaybackGuard.smallIcon(0));
        assertEquals(android.R.drawable.ic_media_play, MmPlaybackGuard.smallIcon(0));
        assertEquals(1234, MmPlaybackGuard.smallIcon(1234));
    }

    @Test public void playbackPreservesLocalAndContentSources() throws Exception {
        for (String path : new String[]{"/Music/test.mp3", "content://media/123"}) {
            assertEquals(path, MmPlaybackGuard.source(path, false, uri -> {
                throw new AssertionError("No network request for local playback");
            }));
        }
    }

    @Test public void playbackPassesThroughCachedAndStreamingSources() throws Exception {
        assertEquals("/cache/audio.m4a", MmPlaybackGuard.source("yt://a", true, uri -> "/cache/audio.m4a"));
        assertEquals("https://example.org/index.m3u8",
                MmPlaybackGuard.source("sc://b", true, uri -> "https://example.org/index.m3u8"));
    }

    @Test public void failedOnlineSourceNeverReachesDecoder() {
        for (MmPlaybackGuard.Resolver resolver : new MmPlaybackGuard.Resolver[]{
                uri -> null, uri -> "", uri -> { throw new java.io.IOException("timeout"); },
                uri -> { throw new NoClassDefFoundError("extractor"); }}) {
            try {
                MmPlaybackGuard.source("yt://a", true, resolver);
                fail("A source failure must be distinct from a codec failure");
            } catch (MmPlaybackGuard.SourceUnavailable expected) {
                assertNotNull(expected.getCause());
            }
        }
    }

    private static final String MUSIC_TRACK = "yt://MRQMyHV8L0Q";

    private static AudioStream audioVariant(String name, MediaFormat format, int bitrate) {
        return new AudioStream.Builder().setId(name).setMediaFormat(format)
                .setContent("https://example.org/" + name, true).setAverageBitrate(bitrate).build();
    }

    @Test public void youtubeTriesDistinctFormatsForOnlyTheSelectedTrack() throws Exception {
        AudioStream aac = audioVariant("main", MediaFormat.M4A, 128);
        AudioStream low = audioVariant("low", MediaFormat.M4A, 64);
        AudioStream opus = audioVariant("opus", MediaFormat.WEBMA_OPUS, 160);
        AudioStream hls = new AudioStream.Builder().setId("playlist")
                .setContent("https://example.org/list", true).setMediaFormat(MediaFormat.M4A)
                .setDeliveryMethod(DeliveryMethod.HLS).setAverageBitrate(160).build();
        MmYouTubeMusic music = MmYouTubeMusic.open(MUSIC_TRACK, () -> false, page -> {
            assertEquals("https://www.youtube.com/watch?v=MRQMyHV8L0Q", page);
            return Arrays.asList(low, opus, hls, aac, aac);
        });
        assertEquals(aac.getContent(), music.current().streamUrl);
        assertFalse(music.advance("yt://3bJkVSMs4dw"));
        assertEquals(aac.getContent(), music.current().streamUrl);
        assertTrue(music.advance(MUSIC_TRACK));
        assertEquals(opus.getContent(), music.current().streamUrl);
        assertTrue(music.advance(MUSIC_TRACK));
        assertTrue(music.current().isHls);
        assertFalse(music.advance(MUSIC_TRACK));
    }

    @Test public void youtubeCanRetryLowerBitrateWithoutRepeatingUrls() throws Exception {
        AudioStream high = audioVariant("high", MediaFormat.M4A, 128);
        AudioStream low = audioVariant("low", MediaFormat.M4A, 64);
        MmYouTubeMusic music = MmYouTubeMusic.open(MUSIC_TRACK, () -> false,
                page -> Arrays.asList(low, high, high));
        assertEquals(high.getContent(), music.current().streamUrl);
        assertTrue(music.advance(MUSIC_TRACK));
        assertEquals(low.getContent(), music.current().streamUrl);
        assertFalse(music.advance(MUSIC_TRACK));
    }

    @Test public void youtubeRejectsUnplayableAndUnrelatedInput() {
        for (String id : Arrays.asList("sc://artist", "yt://", "yt://MRQMyHV8L0Q&list=other")) {
            assertThrows(IllegalArgumentException.class, () ->
                    MmYouTubeMusic.open(id, () -> false, page -> { throw new AssertionError(); }));
        }
        AudioStream inline = new AudioStream.Builder().setId("inline").setContent("<MPD/>", false).build();
        AudioStream local = new AudioStream.Builder().setId("local").setContent("file:///song", true).build();
        AudioStream secondary = new AudioStream.Builder().setId("other")
                .setAudioTrackType(AudioTrackType.SECONDARY).setContent("https://example.org/other", true).build();
        assertThrows(MmYouTubeMusic.NoPlayableAudio.class, () ->
                MmYouTubeMusic.open(MUSIC_TRACK, () -> false, page -> Arrays.asList(inline, local, secondary)));
    }

    @Test public void youtubeLimitsConnectionRetryAndPreservesSourceErrors() throws Exception {
        int[] calls = {0};
        MmYouTubeMusic session = MmYouTubeMusic.open(MUSIC_TRACK, () -> false, page -> {
            if (++calls[0] == 1) throw new java.net.SocketTimeoutException();
            return Arrays.asList(audioVariant("main", MediaFormat.M4A, 128));
        });
        assertEquals(2, calls[0]);
        assertEquals("m4a", session.current().ext);
        calls[0] = 0;
        assertThrows(java.net.ConnectException.class, () ->
                MmYouTubeMusic.open(MUSIC_TRACK, () -> false, page -> {
                    calls[0]++;
                    throw new java.net.ConnectException();
                }));
        assertEquals(2, calls[0]);
        calls[0] = 0;
        java.io.IOException denied = new java.io.IOException("Unavailable");
        assertSame(denied, assertThrows(java.io.IOException.class, () ->
                MmYouTubeMusic.open(MUSIC_TRACK, () -> false, page -> {
                    calls[0]++;
                    throw denied;
                })));
        assertEquals(1, calls[0]);
    }

    @Test public void youtubeDropsCanceledResultsBeforePlaybackOrRetry() {
        boolean[] canceled = {false};
        assertThrows(java.io.InterruptedIOException.class, () ->
                MmYouTubeMusic.open(MUSIC_TRACK, () -> canceled[0], page -> {
                    canceled[0] = true;
                    return Arrays.asList(audioVariant("main", MediaFormat.M4A, 128));
                }));
        canceled[0] = false;
        assertThrows(java.io.InterruptedIOException.class, () ->
                MmYouTubeMusic.open(MUSIC_TRACK, () -> canceled[0], page -> {
                    assertFalse(canceled[0]);
                    canceled[0] = true;
                    throw new java.net.SocketTimeoutException();
                }));
    }

    @Test public void skipInlineManifestEvenWhenItHasHigherBitrate() {
        AudioStream inline = new AudioStream.Builder().setId("inline")
                .setContent("<MPD>not a media file</MPD>", false)
                .setDeliveryMethod(DeliveryMethod.DASH).setAverageBitrate(1600).build();
        AudioStream hls = new AudioStream.Builder().setId("hls")
                .setContent("https://example.org/play?format=hls", true)
                .setDeliveryMethod(DeliveryMethod.HLS).setAverageBitrate(128).build();
        assertSame(hls, MmOnlineExtractor.pickBestAudioStream(Arrays.asList(inline, hls)));
        assertNull(MmOnlineExtractor.pickBestAudioStream(Arrays.asList(inline)));
    }

    @Test public void networkErrorsDoNotSelectNativeFileDecoder() {
        for (String s : new String[]{"https://example.org/play.m3u8", "https://example.org/audio.m4a",
                "HTTP://example.org/song", "https://example.org/playback?part=1"}) {
            assertTrue(MmPlaybackGuard.remote(s));
            assertFalse(MmPlaybackGuard.allowNative(s));
        }
        for (String s : new String[]{"/Music/test.mp3", "content://media/123", "/cache/online_cache/id.m4a"}) {
            assertFalse(MmPlaybackGuard.remote(s));
            assertTrue(MmPlaybackGuard.allowNative(s));
        }
        assertFalse(MmPlaybackGuard.allowNative(null));
    }

    @Test public void rejectInvalidResolvedStreamBeforePlayerOrNativeRetry() {
        for (String s : new String[]{"<MPD/>", "#EXTM3U", "yt://id", "https://", "file:///data/test"}) {
            try {
                MmPlaybackGuard.source("yt://id", true, ignored -> s);
                fail("unexpected source type");
            } catch (MmPlaybackGuard.SourceUnavailable expected) {
                assertTrue(expected.getCause() instanceof java.io.IOException);
            }
        }
    }

    @Test public void aSavedResumePositionCannotStartAnotherTrackAtItsEnd() {
        assertEquals(110_000L, MmPlaybackGuard.validResumePosition(110_000L, 300_000L));
        assertEquals(0L, MmPlaybackGuard.validResumePosition(110_000L, 60_000L));
        assertEquals(0L, MmPlaybackGuard.validResumePosition(50_000L, 60_000L));
        assertEquals(0L, MmPlaybackGuard.validResumePosition(50_000L, -1L));
    }

    @Test public void doNotPrecacheUnboundedOrOversizedStreams() {
        assertFalse(MmOnlineCache.shouldPrecache(-1));
        assertFalse(MmOnlineCache.shouldPrecache(0));
        assertTrue(MmOnlineCache.shouldPrecache(4L * 1024L * 1024L));
        assertTrue(MmOnlineCache.shouldPrecache(25L * 1024L * 1024L));
        assertFalse(MmOnlineCache.shouldPrecache(25L * 1024L * 1024L + 1L));
    }

    @Test public void partialResponseRetryDoesNotDuplicateAudio() throws Exception {
        byte[] audio = new byte[8200];
        for (int i = 0; i < audio.length; i++) audio[i] = (byte)i;
        java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/song", exchange -> {
            int count = attempts.getAndIncrement() == 0 ? 4300 : audio.length;
            exchange.sendResponseHeaders(200, count);
            try (java.io.OutputStream out = exchange.getResponseBody()) {
                out.write(audio, 0, count);
            }
        });
        server.start();
        File f = File.createTempFile("music-retry", ".m4a");
        try {
            MmOnlineCache.downloadProgressiveRange(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/song", f, audio.length);
            assertArrayEquals(audio, Files.readAllBytes(f.toPath()));
            assertEquals(2, attempts.get());
        } finally {
            server.stop(0);
            f.delete();
        }
    }

    @Test public void stemWriterPreservesSamplesAcrossOverlapAndFinalShortBlock() throws Exception {
        File dir = Files.createTempDirectory("music-layers").toFile();
        final int total = 29, chunk = 9, step = 6;
        try {
            try (MmStemSeparator.StemWriter writer = new MmStemSeparator.StemWriter(dir, total)) {
                float[][] layers = new float[4][chunk * 2];
                float[] weights = new float[chunk];
                for (int start = 0; start < total; start += step) {
                    int valid = Math.min(chunk, total - start);
                    for (int i = 0; i < valid; i++) {
                        float w = i < step ? 0.75f : 0.25f;
                        weights[i] += w;
                        for (int k = 0; k < 4; k++) {
                            float v = k * 100 + start + i;
                            layers[k][2 * i] += w * v;
                            layers[k][2 * i + 1] -= w * v;
                        }
                    }
                    writer.write(layers, weights, start, Math.min(valid, step));
                    assertFalse(new File(dir, ".ready").exists());
                }
                writer.finish();
            }
            assertTrue(new File(dir, ".ready").isFile());
            for (int k = 0; k < 4; k++) {
                byte[] data = Files.readAllBytes(new File(dir, MmStemSeparator.STEM_FILES[k]).toPath());
                ByteBuffer samples = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
                int frames = (int) Math.round(total * 48000.0 / 44100.0);
                assertEquals(frames * 8, data.length);
                for (int i = 0; i < frames; i++) {
                    double pos = i * (44100.0 / 48000.0);
                    int left = Math.min(total - 1, (int) pos);
                    int right = Math.min(total - 1, left + 1);
                    float v = (k * 100 + left) + (float) (pos - left) * (right - left);
                    assertEquals(v, samples.getFloat(), 0f);
                    assertEquals(-v, samples.getFloat(), 0f);
                }
            }
        } finally {
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    @Test public void incompleteStemWriterDoesNotPublishOrRemoveOldOutput() throws Exception {
        File dir = Files.createTempDirectory("music-abort").toFile();
        File original = new File(dir, MmStemSeparator.STEM_FILES[0]);
        try {
            Files.write(original.toPath(), new byte[]{1, 2, 3});
            try (MmStemSeparator.StemWriter writer = new MmStemSeparator.StemWriter(dir, 30)) {
                writer.write(new float[4][8], new float[]{1,1,1,1}, 0, 4);
                try { writer.finish(); fail("incomplete output"); } catch (java.io.IOException expected) {}
            }
            assertEquals(1, dir.listFiles().length);
            assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(original.toPath()));
        } finally {
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    @Test public void separationFailureReportsMemoryAndAccessInsteadOfGenericError() {
        assertTrue(MmStemSeparator.failureMessage(new OutOfMemoryError()).contains("bộ nhớ"));
        assertTrue(MmStemSeparator.failureMessage(new SecurityException()).contains("chọn lại"));
        Throwable wrapped = new java.lang.reflect.InvocationTargetException(new Exception("private path"));
        assertTrue(MmStemSeparator.failureMessage(wrapped).contains("Demucs"));
        assertFalse(MmStemSeparator.failureMessage(wrapped).contains("private path"));
    }
}
