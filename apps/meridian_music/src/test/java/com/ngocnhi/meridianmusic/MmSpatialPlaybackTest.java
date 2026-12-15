package com.ngocnhi.meridianmusic;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public final class MmSpatialPlaybackTest {
    @Test public void allThreeEffectsCanRequestACompleteOnlineCopy() {
        for (String mode : new String[]{"FULL_MIX", "BRIR_ROOM", "ENVIRONMENT_3D"}) {
            assertTrue(mode, MmSpatialRoute.buffer(true, true, mode, true));
            assertFalse(mode, MmSpatialRoute.buffer(false, true, mode, true));
            assertFalse(mode, MmSpatialRoute.buffer(true, false, mode, true));
            assertFalse(mode, MmSpatialRoute.buffer(true, true, mode, false));
        }
        assertFalse(MmSpatialRoute.buffer(true, true, "MULTI_LAYER", true));
        assertFalse(MmSpatialRoute.buffer(true, true, "MULTI_SPEAKER", true));
        assertFalse(MmSpatialRoute.buffer(true, true, "", true));
        assertFalse(MmSpatialRoute.buffer(true, true, null, true));
    }

    @Test public void onlyActualLocalSourcesReachNativeDecoder() {
        assertTrue(MmSpatialRoute.completeSource("/cache/completed.m4a"));
        assertTrue(MmSpatialRoute.completeSource("content://documents/sound"));
        for (String path : new String[]{null, "sc://fixture", "yt://fixture", "https://example.invalid/sound",
                "file:///cache/not-the-adapter-contract", "#EXTM3U", "content:incomplete"}) {
            assertFalse(path, MmSpatialRoute.completeSource(path));
        }
    }

    @Test public void stalledOnlineResolutionCannotBlockTheNextLocalStart() throws Exception {
        assertLocalStartsDespiteUninterruptibleOnlineWork(true);
    }

    @Test public void stalledNetworkDecodeCannotBlockTheNextLocalStart() throws Exception {
        assertLocalStartsDespiteUninterruptibleOnlineWork(false);
    }

    private void assertLocalStartsDespiteUninterruptibleOnlineWork(boolean stallResolver) throws Exception {
        MmPlaybackWorkers workers = new MmPlaybackWorkers();
        CountDownLatch blocked = new CountDownLatch(1), finish = new CountDownLatch(1);
        CountDownLatch localStarted = new CountDownLatch(1), staleReturned = new CountDownLatch(1);
        final AtomicInteger generation = new AtomicInteger(1), accepted = new AtomicInteger();
        final Object online = new Object(), local = new Object();
        try {
            Runnable stalled = () -> {
                blocked.countDown();
                boolean done = false;
                while (!done) try {
                    finish.await();
                    done = true;
                } catch (InterruptedException ignored) { /* uncooperative remote dependency */ }
                if (MmSpatialBridge.acceptResult(1, generation.get(), online, local))
                    accepted.incrementAndGet();
                staleReturned.countDown();
            };
            if (stallResolver) workers.resolve(stalled); else workers.decodeStream(stalled);
            assertTrue("A started", blocked.await(2, TimeUnit.SECONDS));
            generation.incrementAndGet();
            workers.cancel(); // Next/Stop invalidates A before scheduling the local track.
            workers.decodeLocal(() -> {
                if (MmSpatialBridge.acceptResult(2, generation.get(), local, local)) {
                    accepted.incrementAndGet();
                    localStarted.countDown(); // substitute local decoder's real start callback
                }
            });
            assertTrue("B must start while A has not returned", localStarted.await(2, TimeUnit.SECONDS));
            assertEquals("A still blocked", 1L, staleReturned.getCount());
            finish.countDown();
            assertTrue(staleReturned.await(2, TimeUnit.SECONDS));
            assertEquals("only B can publish playback", 1, accepted.get());
        } finally {
            finish.countDown();
            workers.close();
        }
    }

    @Test public void FailureReasonsDoNotConfuseBufferingAndRenderer() {
        String buffer = MmSpatialRoute.notice("buffer_limit");
        assertTrue(buffer.contains("đệm"));
        for (String stage : new String[]{"room_source", "room_native", "room_timeout", "room_output",
                "effect_timeout", "brir_unavailable", "hrtf_unavailable", "output_open", "effect_start"}) {
            String notice = MmSpatialRoute.notice(stage);
            assertTrue(stage, notice.endsWith("Đang phát thường."));
            assertFalse(stage, notice.contains("đệm"));
        }
        assertFalse(MmSpatialRoute.notice("source_unavailable").contains("Đang phát thường"));
        assertEquals("", MmSpatialRoute.notice("https://example.invalid/private-url"));
    }

    private static final class Queue implements MmRoomCommands.Transport {
        long position = 32000;
        int track = 1;
        boolean playing;
        Queue(boolean playing) { this.playing = playing; }
        public void seekByStep(int direction) { position += 15000L * direction; }
        public void previousTrack() { track--; }
        public void nextTrack() { track++; }
        public void togglePlayPause() { playing = !playing; }
    }

    @Test public void swipesUseExistingQueueAndSeekStep() {
        for (boolean playing : new boolean[]{false, true}) {
            Queue queue = new Queue(playing);
            assertTrue(MmRoomCommands.apply("seek_forward", queue));
            assertEquals(47000, queue.position);
            assertTrue(MmRoomCommands.apply("seek_back", queue));
            assertEquals(32000, queue.position);
            assertTrue(MmRoomCommands.apply("previous", queue));
            assertEquals(0, queue.track);
            assertTrue(MmRoomCommands.apply("next", queue));
            assertEquals(1, queue.track);
            assertEquals(playing, queue.playing);
            assertTrue(MmRoomCommands.apply("toggle_play_pause", queue));
            assertEquals(!playing, queue.playing);
            assertTrue(MmRoomCommands.apply("toggle_play_pause", queue));
            assertEquals(playing, queue.playing);
        }
    }

    @Test public void ignoresUnrecognisedOrEmptyCommands() {
        Queue queue = new Queue(false);
        assertFalse(MmRoomCommands.apply(null, queue));
        assertFalse(MmRoomCommands.apply("", queue));
        assertFalse(MmRoomCommands.apply("play", queue));
        assertEquals(32000, queue.position);
        assertEquals(1, queue.track);
    }
    @Test public void emptyRoomPreservesSelectionPlayIntentAndSeekUntilPlacement() {
        MmRoomSpeakerWait waiting = new MmRoomSpeakerWait();
        waiting.enter(true, 32000L);
        assertTrue(waiting.active());
        assertTrue(waiting.requested());
        assertEquals(32000, waiting.cursor());
        waiting.seek(waiting.cursor() + 15000L);
        assertEquals(47000, waiting.cursor());
        waiting.pause();
        assertTrue(waiting.active());
        assertFalse(waiting.requested());
        assertEquals(47000, waiting.cursor());
        waiting.enter(false, -1L); // Switch song while Room is silent and paused.
        assertFalse(waiting.requested());
        assertEquals(-1, waiting.cursor());
        waiting.clear();
        assertFalse(waiting.active());
    }

    @Test public void emptyRoomHintIsOnePerExplicitPlayOnly() {
        MmRoomSpeakerWait queue = new MmRoomSpeakerWait();
        queue.enter(false, 32000L); // auto select/open a room, nothing starts
        java.util.concurrent.atomic.AtomicInteger hints = new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(0, hints.get());
        Runnable toggle = () -> MmRoomCommands.explicitToggle(queue.requested(), true,
                queue::pause, () -> queue.enter(true, queue.cursor()), hints::incrementAndGet);
        toggle.run();
        assertTrue(queue.requested());
        assertEquals(1, hints.get());
        toggle.run(); // pause the request, not an extra hint
        assertFalse(queue.requested());
        assertEquals(1, hints.get());
        assertEquals(32000L, queue.cursor());
        toggle.run();
        assertEquals(2, hints.get());
        assertTrue(queue.requested());
    }

    @Test public void oldOrUntrustedHostComponentNeverBecomesTheMusicOwner() {
        String appProcess = "meridian";
        int uid = 10001;
        assertTrue(MusicHost.compatibleService(true, false, uid, uid, appProcess, appProcess));
        assertFalse(MusicHost.compatibleService(false, false, uid, uid, appProcess, appProcess));
        assertFalse(MusicHost.compatibleService(true, true, uid, uid, appProcess, appProcess));
        assertFalse(MusicHost.compatibleService(true, false, 10002, uid, appProcess, appProcess));
        assertFalse(MusicHost.compatibleService(true, false, uid, uid, "meridian:music", appProcess));
        assertFalse(MusicHost.compatibleService(true, false, uid, uid, null, null));
    }

    @Test public void pausedMusicAndRoomWaitKeepTheirOwnSelectedTrackButEmptyQueuesYield() {
        MmRoomSpeakerWait room = new MmRoomSpeakerWait();
        room.enter(false, 17000L);
        assertFalse(room.requested());
        assertTrue(MmPlaybackGuard.ownsMediaSession("/music/selected.mp3"));
        room.enter(true, room.cursor());
        assertTrue(MmPlaybackGuard.ownsMediaSession("content://audio/selected"));
        assertTrue(MmPlaybackGuard.ownsMediaSession(
                MmOnlineExtractor.toOnlineUri(MmOnlineExtractor.SOURCE_YOUTUBE, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")));
        assertFalse(MmPlaybackGuard.ownsMediaSession(""));
        assertFalse(MmPlaybackGuard.ownsMediaSession(null));
    }
}
