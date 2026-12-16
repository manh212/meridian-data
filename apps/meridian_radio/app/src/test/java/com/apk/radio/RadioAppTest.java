package com.apk.radio;

import static org.junit.Assert.*;

import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.BroadcastVoice;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RadioAppTest {
    @Test public void savedExcludedRadioChannelIsNotRestored() throws Exception {
        ChannelCatalog.Channel blocked = new ChannelCatalog.Channel("radio:bolsa vn", "Bolsa Radio VN", true, "Radio",
                Collections.singletonList(new ChannelCatalog.Source("https://example.org/radio.mp3", "Radio", new HashMap<>(), "")),
                "", Collections.emptyList(), "catalog");
        assertNull(RecentChannels.fromJson(RecordPlans.toJson(blocked)));
        ChannelCatalog.Channel retained = new ChannelCatalog.Channel("radio:other", "VOV1", true, "Radio",
                blocked.sources, "", Collections.emptyList(), "catalog");
        assertNotNull(RecentChannels.fromJson(RecordPlans.toJson(retained)));
    }

    @Test public void broadcastVoiceRecognisesVietnameseRadioAliases() {
        assertEquals("vov1", BroadcastVoice.INSTANCE.normalizeSpokenChannel("Tiếng nói Việt Nam"));
        assertEquals("vov1", BroadcastVoice.INSTANCE.normalizeSpokenChannel("Đài Tiếng nói Việt Nam"));
        assertEquals("vtv3", BroadcastVoice.INSTANCE.normalizeSpokenChannel("vê tê vê ba"));
    }

    @Test public void hlsIsRecognisedFromTheAddress() {
        assertEquals("application/x-mpegURL", RadioSession.mimeOf("https://a.b/live/vov1.m3u8"));
        assertEquals("application/x-mpegURL", RadioSession.mimeOf("https://a.b/api/live/play.m3u8?vid=2"));
        assertEquals("application/dash+xml", RadioSession.mimeOf("https://a.b/x/manifest.mpd"));
        assertNull(RadioSession.mimeOf("https://a.b/stream.mp3"));
        assertNull(RadioSession.mimeOf("https://vmttv.dpdns.org/tv360/?id=vtv3"));
    }

    @Test public void fileNamesAreSafe() {
        assertEquals("VOV1 Thời sự 18 00", RadioSession.safe("VOV1/Thời sự: 18:00"));
        assertEquals("Ghi âm", RadioSession.safe("///"));
    }

    @Test public void oldExpiredVtvSeedsAreRecognised() {
        assertTrue(RadioPlaylistPolicy.isExpiredSeed("https://vtvgolive-vtv02.vtvdigital.vn/Xi2TxQCT05Nl74PU13SM_A/1786945276/hls/vtv/live/vtv1/free/master.m3u8"));
        assertTrue(RadioPlaylistPolicy.isExpiredSeed("https://vtvgolive-vtv02.vtvdigital.vn/QtBkDrVj3NDv8n9F3KuIig/1787004610/hls/vtv/live/vtv2/free/master.m3u8"));
        assertTrue(RadioPlaylistPolicy.isExpiredSeed("https://vtvgolive-vtv02.vtvdigital.vn/_MFlsgKgFHceMYBiH4Kzvg/1787005118/hls/vtv/live/vtv4/free/master.m3u8"));
        assertFalse(RadioPlaylistPolicy.isExpiredSeed("https://vtvgolive-vtv02.vtvdigital.vn/abc/1799999999/hls/vtv/live/vtv1/free/master.m3u8"));
        assertFalse(RadioPlaylistPolicy.isExpiredSeed("https://example.com/vtv1.m3u8"));
    }

    @Test public void aptvPlaylistParsingIsUnchanged() {
        List<RadioPlaylistPolicy.Station> s = RadioPlaylistPolicy.parseM3uPlaylist("#EXTM3U\n#EXTINF:-1 tvg-id=\"x\",Kênh A\nhttp://a/1.m3u8\n\nhttp://a/2.m3u8\n");
        assertEquals(2, s.size());
        assertEquals("Kênh A", s.get(0).name);
        assertEquals("APtv 2", s.get(1).name);
    }

    @Test public void pcmIsConvertedTo16BitStereo() {
        ByteBuffer f = ByteBuffer.allocate(3 * 4 * 2).order(ByteOrder.nativeOrder());
        f.putFloat(1.5f).putFloat(-1f).putFloat(0.5f).putFloat(0f).putFloat(0f).putFloat(-0.25f);
        ByteBuffer out = ByteBuffer.wrap(AacRecorder.pcm16(f.array(), 2, true, 2)).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(32767, out.getShort(0));
        assertEquals(-32767, out.getShort(2));
        assertEquals(16383, out.getShort(4));
        assertEquals(-8191, out.getShort(10));
        // 6 channels (5.1) keep only the first two
        ByteBuffer six = ByteBuffer.allocate(6 * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 6; i++) six.putShort((short) (i + 1));
        ByteBuffer o2 = ByteBuffer.wrap(AacRecorder.pcm16(six.array(), 6, false, 2)).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(4, o2.capacity());
        assertEquals(1, o2.getShort(0));
        assertEquals(2, o2.getShort(2));
    }

    @Test public void scheduledChannelSurvivesSaving() throws Exception {
        Map<String, String> h = new HashMap<>();
        h.put("Referer", "https://vov.vn/");
        ChannelCatalog.Channel c = new ChannelCatalog.Channel("radio:vov1", "VOV1", true, "Radio VOV",
                Arrays.asList(new ChannelCatalog.Source("https://a/1.m3u8", "Nguồn chính thức của đài", h, ""),
                        new ChannelCatalog.Source("https://b/2.m3u8", "Nguồn chính", new HashMap<>(), "nghean")),
                "vov1", Collections.singletonList("https://epg/x.xml"), "catalog");
        ChannelCatalog.Channel back = RecordPlans.fromJson(RecordPlans.toJson(c));
        assertEquals(c.key, back.key);
        assertEquals(c.name, back.name);
        assertTrue(back.radio);
        assertEquals(2, back.sources.size());
        assertEquals("https://b/2.m3u8", back.sources.get(1).url);
        assertEquals("nghean", back.sources.get(1).resolveId);
        assertEquals("https://vov.vn/", back.sources.get(0).headers.get("Referer"));
        assertEquals("https://epg/x.xml", back.epgUrls.get(0));
    }

    @Test public void hardwareCommandsNeedARealRadioSelectionEvenWhileRecordingInBackground() {
        assertFalse(RadioPlaybackPolicy.ownsMediaSession(true, null));
        assertFalse(RadioPlaybackPolicy.ownsMediaSession(true, ""));
        assertFalse(RadioPlaybackPolicy.ownsMediaSession(false, "vov1"));
        assertTrue(RadioPlaybackPolicy.ownsMediaSession(true, "vov1"));
        assertTrue(RadioPlaybackPolicy.isSameSelection("vov1", "vov1"));
        assertFalse(RadioPlaybackPolicy.isSameSelection("vov1", "vov3"));
        assertFalse(RadioPlaybackPolicy.isSameSelection("vov1", null));
    }

    @Test public void lateHeadsetTapCannotResumeRadioAcrossAppsOrSelections() {
        RadioPlaybackPolicy.Ownership ownership = new RadioPlaybackPolicy.Ownership();
        assertFalse(ownership.matches(ownership.generation()));
        ownership.grant();
        long active = ownership.generation();
        assertTrue(ownership.matches(active));
        ownership.interrupt();
        assertFalse(ownership.matches(active));
        ownership.grant();
        assertFalse(ownership.matches(active));
        long current = ownership.generation();
        assertTrue(ownership.matches(current));
        ownership.selectionChanged();
        assertFalse(ownership.matches(current));
        ownership.revoke();
        assertFalse(ownership.matches(ownership.generation()));
    }

    @Test public void seekingReplayDoesNotMakePausedOrFinishedRadioAudible() {
        assertFalse(RadioPlaybackPolicy.keepPlayingAfterSeek(false, false));
        assertFalse(RadioPlaybackPolicy.keepPlayingAfterSeek(false, true));
        assertFalse(RadioPlaybackPolicy.keepPlayingAfterSeek(true, true));
        assertTrue(RadioPlaybackPolicy.keepPlayingAfterSeek(true, false));
    }

    @Test public void aForegroundStartExecutesOnlyItsStillPendingPlaybackRequest() {
        RadioPlaybackPolicy.ForegroundRequest requests = new RadioPlaybackPolicy.ForegroundRequest();
        Runnable selected = () -> {};
        long stale = requests.request(() -> {});
        long active = requests.request(selected);
        assertNull(requests.take(stale));
        assertSame(selected, requests.take(active));
        assertNull(requests.take(active));
        long immediatelyStopped = requests.request(selected);
        requests.clear();
        assertNull(requests.take(immediatelyStopped));
    }

    @Test public void aLateSourceCannotStartAnAudibleStationAfterPauseOrFocusLoss() {
        assertTrue(RadioPlaybackPolicy.mayPlayPreparedSource(false, true));
        assertFalse(RadioPlaybackPolicy.mayPlayPreparedSource(false, false));
        assertTrue(RadioPlaybackPolicy.mayPlayPreparedSource(true, false));
    }

    @Test public void idleRadioToolReturnsStatusWithoutHumanSpeechOrStartingAnything() throws Exception {
        org.json.JSONObject data = RadioPlaybackPolicy.idleData();
        assertEquals(1, data.length());
        assertEquals("idle", data.getString("radio_playback"));
        assertFalse(data.has("text"));
    }
}
