package com.apk.radio.core
import org.junit.Assert.*
import org.junit.Test
class RadioStreamsTest {
    @Test fun staleCanThoPlaylistUsesCurrentStation() {
        assertEquals("https://live.canthotv.vn/live/radio1.stream/playlist.m3u8", RadioStreams.replacement("https://live.canthotv.vn/live/radio/chunklist_w123.m3u8"))
    }
    @Test fun differentCanThoStationsRemainSeparate() {
        assertNotEquals(RadioStreams.feedId("https://live.canthotv.vn/live/radio/chunklist_w1.m3u8"), RadioStreams.feedId("https://live.canthotv.vn/live/radiocs2/chunklist_w2.m3u8"))
    }
    @Test fun sessionChunklistsCollapseWithinSameFeed() {
        assertEquals(RadioStreams.feedId("https://example.org/live/abc/playlist.m3u8"), RadioStreams.feedId("https://example.org/live/abc/chunklist_w111.m3u8"))
    }
    @Test fun frequenciesAreNotMergedByProvince() {
        assertNotEquals(RadioStreams.normalizedName("An Giang FM 99,4 MHz"), RadioStreams.normalizedName("An Giang FM 93.1 MHz"))
        assertEquals(RadioStreams.normalizedName("An Giang FM 99,4 MHz"), RadioStreams.normalizedName("Radio An Giang FM 99.4 MHz"))
    }
    @Test fun replacementsAreScopedAndDoNotTouchCustomSignedFeeds() {
        val url="https://my.example/stream.m3u8?token=secret"
        assertEquals(url,RadioStreams.replacement(url))
        assertEquals("https://cohauw9bgpvod.vcdn.cloud/voht/index.m3u8",RadioStreams.replacement("https://wse.hatinhtv.net/radio/voht/playlist.m3u8"))
        assertEquals("https://cfg.truyenhinhdaknong.vn/audio/daknong_radio/playlist.m3u8",RadioStreams.replacement("https://cloudstreamthdn.tek4tv.vn/audio/daknong_radio/chunklist_w1.m3u8"))
    }
}
