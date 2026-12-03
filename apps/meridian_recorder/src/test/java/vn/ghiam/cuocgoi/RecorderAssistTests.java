package vn.ghiam.cuocgoi;

import static org.junit.Assert.*;

import java.io.File;
import java.io.RandomAccessFile;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class RecorderAssistTests {

    @Test
    public void transcriptSearchFindsSegmentTimestamp() throws Exception {
        JSONObject item = new JSONObject();
        item.put("title", "Ghi âm cuộc họp");
        item.put("note", "Dự án mới");
        item.put("transcript", "Chào mọi người hôm nay nói về ngân sách");
        JSONArray segs = new JSONArray();
        segs.put(new JSONObject().put("t", 1200L).put("text", "Chào mọi người"));
        segs.put(new JSONObject().put("t", 42500L).put("text", "hôm nay nói về ngân sách"));
        item.put("transcript_segments", segs);

        assertTrue(RecorderAssist.matchesSearch(item, "ngân sách", true));
        assertFalse(RecorderAssist.matchesSearch(item, "ngân sách", false));
        assertEquals(42500L, RecorderAssist.findMatchTimestampMs(item, "ngân sách", true));
        assertEquals(-1L, RecorderAssist.findMatchTimestampMs(item, "ngân sách", false));
    }

    @Test
    public void skipSilenceDetectsNextVoiceInWav() throws Exception {
        File wav = File.createTempFile("assist_test_", ".wav");
        wav.deleteOnExit();
        int sampleRate = 16000;
        int totalSeconds = 4;
        int totalSamples = sampleRate * totalSeconds;
        int dataBytes = totalSamples * 2;
        try (RandomAccessFile raf = new RandomAccessFile(wav, "rw")) {
            raf.writeBytes("RIFF");
            raf.writeInt(Integer.reverseBytes(36 + dataBytes));
            raf.writeBytes("WAVEfmt ");
            raf.writeInt(Integer.reverseBytes(16));
            raf.writeShort(Short.reverseBytes((short) 1));
            raf.writeShort(Short.reverseBytes((short) 1));
            raf.writeInt(Integer.reverseBytes(sampleRate));
            raf.writeInt(Integer.reverseBytes(sampleRate * 2));
            raf.writeShort(Short.reverseBytes((short) 2));
            raf.writeShort(Short.reverseBytes((short) 16));
            raf.writeBytes("data");
            raf.writeInt(Integer.reverseBytes(dataBytes));
            byte[] buf = new byte[dataBytes];
            // 0..2.2s silent, 2.2s..4s loud signal
            int onsetSample = (int) (2.2 * sampleRate);
            for (int i = onsetSample; i < totalSamples; i++) {
                short s = (short) ((i % 2 == 0) ? 4500 : -4500);
                buf[i * 2] = (byte) (s & 0xff);
                buf[i * 2 + 1] = (byte) ((s >> 8) & 0xff);
            }
            raf.write(buf);
        }
        long foundMs = RecorderAssist.findNextVoiceMs(wav, 0L, 4000L);
        assertTrue("Expected voice onset >= 2000ms, got " + foundMs, foundMs >= 2000L && foundMs <= 2600L);
    }

    @Test
    public void editOptionsAcceptsABKeepAndRemove() {
        EditOptions keep = new EditOptions();
        keep.startMs = 2000L;
        keep.endMs = 8000L;
        keep.validate(10000L);

        EditOptions remove = new EditOptions();
        remove.startMs = 0L;
        remove.endMs = 10000L;
        remove.removeSegment = true;
        remove.removeStartMs = 3000L;
        remove.removeEndMs = 6000L;
        remove.validate(10000L);
    }
}
