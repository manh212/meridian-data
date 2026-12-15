package com.ngocnhi.meridianmusic;

import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class MmRoomBufferTest {
    private final URL base = new URL("https://example.invalid/music/set.m3u8");

    public MmRoomBufferTest() throws Exception {}

    @Test public void finiteHlsRetainsMapAndMediaOrder() throws Exception {
        List<URL> paths = parse("#EXT-X-MAP:URI=\"init.mp4\"", "#EXTINF:1,", "001.m4s",
                "#EXTINF:2,", "002.m4s", "#EXT-X-ENDLIST");
        assertEquals(3, paths.size());
        assertEquals("/music/init.mp4", paths.get(0).getPath());
        assertEquals("/music/001.m4s", paths.get(1).getPath());
        assertEquals("/music/002.m4s", paths.get(2).getPath());
    }

    @Test public void liveOrTruncatedPlaylistsNeverBecomeFiles() throws Exception {
        invalid("#EXTINF:1,", "001.ts");
        invalid("#EXTINF:1,", "#EXT-X-ENDLIST");
        invalid("#EXT-X-ENDLIST");
        invalid("#EXT-X-ENDLIST", "#EXTINF:1,", "001.ts");
    }

    @Test public void rejectNonSequentialEncryptedAndInsecureSources() throws Exception {
        invalid("#EXT-X-KEY:METHOD=AES-128,URI=\"key\"", "#EXTINF:1,", "001.ts", "#EXT-X-ENDLIST");
        invalid("#EXT-X-BYTERANGE:5000@0", "#EXTINF:1,", "001.ts", "#EXT-X-ENDLIST");
        invalid("#EXTINF:1,", "http://example.invalid/001.ts", "#EXT-X-ENDLIST");
        invalid("#EXTINF:1,", "https://user:secret@example.invalid/001.ts", "#EXT-X-ENDLIST");
    }

    @Test public void honorCancellation() throws Exception {
        MmRoomBuffer.checkCanceled(() -> false);
        try {
            MmRoomBuffer.checkCanceled(() -> true);
            fail("expected canceled");
        } catch (InterruptedIOException expected) {}
    }

    private List<URL> parse(String... entries) throws IOException {
        String[] lines = new String[entries.length + 1];
        lines[0] = "#EXTM3U";
        System.arraycopy(entries, 0, lines, 1, entries.length);
        return MmRoomBuffer.media(base, Arrays.asList(lines));
    }

    private void invalid(String... lines) throws Exception {
        try {
            parse(lines);
            fail("Invalid HLS was accepted");
        } catch (IOException expected) {}
    }
}
