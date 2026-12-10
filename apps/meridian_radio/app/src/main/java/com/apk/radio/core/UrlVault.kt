package com.apk.radio.core

/** Public source addresses recovered from the supplied 4.94.0 APK. */
object UrlVault {
    val iptvUrl = "https://raw.githubusercontent.com/vuminhthanh12/vuminhthanh12/refs/heads/main/vmttv"
    val tvBackupUrl = "https://iptv-org.github.io/iptv/countries/vn.m3u"
    val serverTwoIptvUrl = "https://tinyurl.vn/TXdX"
    val radioBrowserVovUrl = "https://all.api.radio-browser.info/json/stations/search?name=VOV&limit=100&hidebroken=true&countrycode=VN"
    val vovMekongUrl = "https://play.vovgiaothong.vn/live/mekong3/playlist.m3u8"
    val vovMekongBackupUrl = "https://play.vovgiaothong.vn/live/mekong/playlist.m3u8"
    fun officialVovStreams(): LinkedHashMap<String, String> = linkedMapOf(
        "vovmekong" to vovMekongUrl,
        "vov1" to "https://audio-lss.vov.vn/live/vov1.m3u8",
        "vov2" to "https://audio-lss.vov.vn/live/vov2.m3u8",
        "vov3" to "https://audio-lss.vov.vn/live/vov3.m3u8",
        "vov5" to "https://audio-lss.vov.vn/live/vov5.m3u8",
        "vovgthn" to "https://audio-lss.vov.vn/live/giao_thong_ha_noi.m3u8",
        "vovgthcm" to "https://str.vov.gov.vn/vovlive/vovGTHCM.sdp_aac/playlist.m3u8"
    )
}
