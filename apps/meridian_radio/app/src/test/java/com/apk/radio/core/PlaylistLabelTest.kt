package com.apk.radio.core
import org.junit.Test
import org.junit.Assert.*
class PlaylistLabelTest {
    @Test fun keepsDecimalCommaInVietnameseFrequency() {
        assertEquals("An Giang FM 99,4 Mhz",PlaylistLabel.title("""#EXTINF:-1 tvg-id="angiangradio1" group-title="Radio", An Giang FM 99,4 Mhz"""))
    }
    @Test fun commasInQuotedAttributesDoNotStartTitle() {
        assertEquals("Đài A, kênh 2",PlaylistLabel.title("""#EXTINF:-1 tvg-logo="https://example.org/logo?w=64,64" group-title="Radio",Đài A, kênh 2"""))
    }
    @Test fun emptyAndOrdinaryTitlesStillWork() {
        assertEquals("Kênh không tên",PlaylistLabel.title("#EXTINF:-1,"));assertEquals("VOV1",PlaylistLabel.title("#EXTINF:-1,VOV1"))
    }
    @Test fun renamedChannelRetainsOldQuickNumberAndFavoriteIdentity() {
        val old=setOf("4 Mhz|https://example.org/radio.m3u8")
        assertEquals(old.single(),PlaylistLabel.stableKey("An Giang FM 99,4 Mhz","https://example.org/radio.m3u8") { it in old })
    }
    @Test fun canonicalIdentityWinsWhenAlreadySaved() {
        val url="https://example.org/radio.m3u8";val name="An Giang FM 99,4 Mhz"
        val keys=setOf("$name|$url","4 Mhz|$url")
        assertEquals("$name|$url",PlaylistLabel.stableKey(name,url) { it in keys })
    }
    @Test fun sameSuffixFromDifferentUrlDoesNotInheritSavedIdentity() {
        assertEquals("A, B|https://example.org/new",PlaylistLabel.stableKey("A, B","https://example.org/new") { it=="B|https://example.org/old" })
    }
}
