package com.apk.radio.core

import java.net.URI
import org.json.JSONObject

/** Public THVLaudio live radio. CDN access is restricted by the publisher to Vietnam. */
object ThvlRadioResolver {
    const val page = "https://audio.thvl.vn/radio/phat-thanh"
    fun fromHtml(html: String): String? = runCatching {
        val raw = Regex("""(?s)<script\b[^>]*id=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""").find(html)?.groupValues?.get(1) ?: return null
        val data = JSONObject(raw).optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("dataDetail")?.optJSONObject("data") ?: return null
        val candidates = listOf(data.optJSONObject("play_info")?.optJSONObject("data")?.optString("hls_link_play"),data.optString("link_play"))
        candidates.firstOrNull { value ->
            if (value.isNullOrBlank()) false else runCatching {
                val uri = URI(value)
                uri.scheme == "https" && uri.host == "catchup.thvli.vn" && uri.rawUserInfo == null && uri.path.endsWith("/radio/playlist.m3u8")
            }.getOrDefault(false)
        }
    }.getOrNull()
    fun resolve(): String? = runCatching {
        fromHtml(PublicHttp.text("$page?_radio_ts=${System.currentTimeMillis()}",page))
    }.getOrNull()
}
