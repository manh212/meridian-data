package com.ngocnhi.meridianmusic;

import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public final class MmSpatialBridgeTest {
    @Test public void restoreOnlyTheUnreplacedCustomBrir() {
        assertTrue(MmSpatialBridge.restoreCustomRoom("BRIR_ROOM", null, "/room.wav"));
        assertFalse(MmSpatialBridge.restoreCustomRoom("BRIR_ROOM", "builtin_a", "/room.wav"));
        assertFalse(MmSpatialBridge.restoreCustomRoom("FULL_MIX", null, "/room.wav"));
        assertFalse(MmSpatialBridge.restoreCustomRoom("ENVIRONMENT_3D", null, "/room.wav"));
        assertFalse(MmSpatialBridge.restoreCustomRoom("BRIR_ROOM", null, " "));
    }

    @Test public void exactOriginalModelContractRequired() {
        assertTrue(MmSpatialBridge.matches("meridian-spatial/v1:5581135300e51288fa08d23e49cbeb5a81fcc13184f53008a9dfda7453260254"));
        assertFalse(MmSpatialBridge.matches(null));
        assertFalse(MmSpatialBridge.matches("meridian-spatial/v1"));
        assertFalse(MmSpatialBridge.matches(MmSpatialBridge.CONTRACT + "-custom"));
    }

    @Test public void useOnlyEnabledPrivateSameAppDestination() {
        assertTrue(MmSpatialBridge.internalDestination(true, false, 202, 202));
        assertFalse(MmSpatialBridge.internalDestination(false, false, 202, 202));
        assertFalse(MmSpatialBridge.internalDestination(true, true, 202, 202));
        assertFalse(MmSpatialBridge.internalDestination(true, false, 202, 303));
    }

    @Test public void ordinaryTrackUsesOnlyTheTwoSingleSourceProcessors() {
        for (String mode : new String[] {"FULL_MIX", "BRIR_ROOM", "MULTI_LAYER", "MULTI_SPEAKER", "ENVIRONMENT_3D", null}) {
            boolean single = "FULL_MIX".equals(mode) || "BRIR_ROOM".equals(mode);
            for (String path : new String[] {"/music/test.wav", "content://local/a"}) {
                assertEquals(single, MmSpatialBridge.supports(true, mode, path, false));
                assertFalse(MmSpatialBridge.supports(false, mode, path, false));
                assertFalse(MmSpatialBridge.supports(true, mode, path, true));
            }
            for (String path : new String[] {null, "", "yt://abc", "sc://abc", "https://example.invalid/file.wav"}) {
                assertFalse(MmSpatialBridge.supports(true, mode, path, false));
            }
        }
    }

    @Test public void stalePrepareCompletionCannotChangeTheCurrentQueue() {
        Object first = new Object(), current = new Object();
        assertTrue(MmSpatialBridge.acceptResult(30, 30, current, current));
        assertFalse(MmSpatialBridge.acceptResult(29, 30, first, current));
        assertFalse(MmSpatialBridge.acceptResult(29, 30, current, current)); // stop/cancel with same handle
        assertFalse(MmSpatialBridge.acceptResult(30, 30, first, current)); // engine replaced
        assertFalse(MmSpatialBridge.acceptResult(30, 30, null, null));
    }

    @Test public void originalControlsOnlyOnLocalUnrenderedMedia() {
        assertTrue(MmSpatialBridge.controlSource(null, false)); // Safe preferences before selecting a track.
        assertTrue(MmSpatialBridge.controlSource("/music/a.wav", false));
        assertTrue(MmSpatialBridge.controlSource("content://library/a", false));
        assertFalse(MmSpatialBridge.controlSource("/music/already-processed.wav", true));
        assertFalse(MmSpatialBridge.controlSource("content://media/already-processed", true));
        assertFalse(MmSpatialBridge.controlSource("yt://abc", false));
        assertFalse(MmSpatialBridge.controlSource("sc://abc", false));
        assertFalse(MmSpatialBridge.controlSource("https://example.invalid/input.m3u", false));
    }

    @Test public void outputMustBeAnActualLocalRender() throws Exception {
        assertNull(MmSpatialBridge.validOutput(null));
        assertNull(MmSpatialBridge.validOutput("https://example.invalid/result.mp3"));
        assertNull(MmSpatialBridge.validOutput("yt://audio"));
        File out = File.createTempFile("soundstage", ".wav");
        try {
            assertNull(MmSpatialBridge.validOutput(out.getAbsolutePath()));
            try (FileOutputStream stream = new FileOutputStream(out)) { stream.write(1); }
            assertEquals(out.getAbsolutePath(), MmSpatialBridge.validOutput(out.getAbsolutePath()));
        } finally { out.delete(); }
    }
}
