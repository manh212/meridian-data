package com.apk.radio.core

import java.net.URI
import java.text.Normalizer
import java.util.Locale

/** Only known identical feeds are aliases; different frequencies stay separate. */
object RadioStreams {
    fun normalizedName(name: String): String = Normalizer.normalize(name.lowercase(Locale.ROOT).replace('đ','d'), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("(?<=\\d),(?=\\d)"), ".")
        .replace(Regex("(?<=\\d)\\s*(mhz|khz)\\b"), "")
        .replace(Regex("(?:\\(|\\[)\\s*(?:server|sv|nguon|backup|du phong)\\s*[0-9]*\\s*(?:\\)|\\])"), "")
        .replace(Regex("\\b(radio|mhz|kenh)\\b"), "").replace(Regex("\\s+"), " ").trim()
    fun stationId(name: String): String {
        val value = normalizedName(name)
        if(value.contains("vov") && value.contains("english")) return "vovenglish247"
        if(value.contains("vov") && value.contains("duyen hai")) return "vovgtduyenhai"
        Regex("\\bvov\\s*([123])\\b").find(value)?.let { return "vov${it.groupValues[1]}" }
        if (value.matches(Regex("^vov\\s*5(?:\\s+world)?(?:\\s*-)?$"))) return "vov5"
        if (value.contains("vov") && value.contains("giao thong")) {
            if (value.contains("ha noi") || value.contains("gthn")) return "vovgthn"
            if (value.contains("ho chi minh") || value.contains("hcm")) return "vovgthcm"
        }
        if (value.contains("vov") && (value.contains("mekong") || value.contains("me cong") || value.contains("me kong"))) return "vovmekong"
        if (value.contains("voh")) Regex("\\b(99[.]9|95[.]6|87[.]7|92[.]5|610)\\b").find(value)?.let { return "voh${it.value}" }
        return value
    }
    fun replacement(url: String): String = when {
        url.contains("live.canthotv.vn/live/radio/") -> "https://live.canthotv.vn/live/radio1.stream/playlist.m3u8"
        url.contains("live.canthotv.vn/live/radiocs2/") -> "https://live.canthotv.vn/live/radiocs2/playlist.m3u8"
        url.contains("daknong_radio/") -> "https://cfg.truyenhinhdaknong.vn/audio/daknong_radio/playlist.m3u8"
        url.contains("wse.hatinhtv.net/radio/voht/") -> "https://cohauw9bgpvod.vcdn.cloud/voht/index.m3u8"
        else -> url
    }
    fun feedId(url: String): String {
        val corrected = replacement(url)
        val uri = runCatching { URI(corrected) }.getOrNull() ?: return corrected
        // Session-specific Wowza chunklists are children of the same live feed.
        val path = uri.path.orEmpty().replace(Regex("/(chunklist[^/]*|playlist)\\.m3u8$"), "/playlist.m3u8")
        return "${uri.host?.lowercase(Locale.ROOT)}:${uri.port}$path${uri.rawQuery?.let { "?$it" }.orEmpty()}"
    }
}
