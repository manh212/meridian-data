package com.apk.radio.core

import java.text.Normalizer
import java.net.URI
import java.net.URLDecoder
import org.json.JSONObject

/** Stable IDs only; short-lived media URLs and DRM material are never stored in the APK. */
object SportsTvCatalog {
    const val group = "Thể thao"
    const val endpoint = "https://freem3u.xyz/api/channels/x_1.0.1/app.json"
    data class Channel(val id: String, val name: String, val aliases: Set<String>)
    val channels = listOf(
        Channel("vtv6", "VTV6", setOf("vtv6", "vtv6hd")),
        Channel("onsports", "VTVCab 3 - ON Sports HD", setOf("vtvcab3", "onsports", "onsportshd", "vtvcab3onsportshd")),
        Channel("onsportsplus", "VTVCab 6 - ON Sports+", setOf("vtvcab6", "onsportsplus", "vtvcab6onsportsplus")),
        Channel("onfootball", "VTVCab 16 - ON Football HD", setOf("vtvcab16", "onfootball", "onfootballhd", "vtvcab16onfootballhd")),
        Channel("onsportsnews", "VTVCab 18 - ON Sports News", setOf("vtvcab18", "onsportsnews", "vtvcab18onsportsnews")),
        Channel("vtvcab23hd-vtv-cab", "VTVCab 23 - Golf Channel", setOf("vtvcab23", "vtvcab23golfchannel", "golfchannel", "ongolf")),
        Channel("htv-the-thao", "HTV Thể Thao", setOf("htvthethao", "htvsports", "htvthethaohd")),
        Channel("sctv15", "SCTV15", setOf("sctv15", "sctv15hd", "ssport2", "sctv15ssport2")),
        Channel("sctv17", "SCTV17", setOf("sctv17", "sctv17hd", "ssport", "sctv17ssport")),
        Channel("sctv22", "SCTV22", setOf("sctv22", "sctv22hd", "ssport1", "sctv22ssport1")),
        Channel("spotv-1", "SPOTV 1 - Tiếng Anh", setOf("spotv1", "spotv1tienganh")),
        Channel("spotv-2", "SPOTV 2 - Tiếng Anh", setOf("spotv2", "spotv2tienganh"))
    )
    fun idForName(name: String): String? {
        val n=Normalizer.normalize(name.lowercase().replace(Regex("\\b\\d+\\s*fps\\b",RegexOption.IGNORE_CASE),"").replace("+","plus"),Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"),"").replace("đ","d").replace(Regex("[^a-z0-9]"),"")
        Regex("^vtvcab(\\d+)").find(n)?.groupValues?.get(1)?.let { number ->
            mapOf("3" to "onsports","6" to "onsportsplus","16" to "onfootball","18" to "onsportsnews","23" to "vtvcab23hd-vtv-cab")[number]?.let { return it }
        }
        return channels.firstOrNull { channel -> channel.aliases.any { it.removeSuffix("hd") == n.removeSuffix("hd") } }?.id
    }
    @JvmStatic fun officialWatchPage(channel: ChannelCatalog.Channel): String? {
        if (channel.radio || channel.origin != "catalog" || channel.sources.isNotEmpty()) return null
        return when (channel.key) {
            "tv:sports:sctv15" -> "https://tv.onsports.vn/channel?id=342775b9-7c03-4332-a7c5-54a4e7bf23c3"
            "tv:sports:sctv17" -> "https://tv.onsports.vn/channel?id=a7f11eb9-aef0-4c33-b277-6cb5b83c038f"
            "tv:sports:sctv22" -> "https://sctvonline.vn/"
            "tv:sports:onfootball" -> "https://tv.onsports.vn/channel?id=1a8ca8c8-1754-4c02-ae49-146374f3a567"
            "tv:sports:onsportsnews" -> "https://tv.onsports.vn/channel?id=812a139b-1a74-498e-bc92-06a3117d3114"
            else -> null
        }
    }
    data class Source(val url: String, val headers: Map<String,String> = emptyMap(), val clearKeys: Map<String,String> = emptyMap()) {
        // Do not let a crash report or debug print expose a media token/key.
        override fun toString() = "SportsSource(host=${runCatching { URI(url).host }.getOrNull()}, drm=${clearKeys.isNotEmpty()})"
    }
    fun isPlaceholderPlaylist(body: String): Boolean = listOf("no-signal", "signal_low", "signal_high", "signal_medium").any { body.contains(it,true) }
    private fun mediaUrl(url: String): Boolean = runCatching {
        val u=URI(url); u.scheme=="https" && !u.host.isNullOrBlank() && u.userInfo==null &&
            (u.path.endsWith(".m3u8",true) || u.path.endsWith(".mpd",true))
    }.getOrDefault(false)
    fun parseSources(body: String, id: String): List<Source> {
        require(channels.any { it.id==id })
        val list=JSONObject(body).getJSONArray("channels")
        val row=(0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.optString("id")==id } ?: return emptyList()
        val urls=row.optJSONArray("urls") ?: return emptyList()
        return (0 until urls.length()).mapNotNull { i ->
            val item=urls.optJSONObject(i) ?: return@mapNotNull null
            val raw=item.optString("url"); val provider=item.optString("provider","direct")
            val headers=mutableMapOf<String,String>()
            item.optJSONObject("headers")?.let { h -> h.keys().forEach { k ->
                if(k.lowercase() in setOf("user-agent","referer","origin","accept")) {
                    val v=h.optString(k);if(!v.contains('\r') && !v.contains('\n'))headers[k]=v
                }
            } }
            if(provider=="webview") {
                val uri=runCatching { URI(raw) }.getOrNull() ?: return@mapNotNull null
                if(uri.scheme!="https" || uri.host!="freem3u.xyz" || uri.path!="/shaka.html")return@mapNotNull null
                val query=uri.rawQuery.orEmpty().split('&').mapNotNull { pair ->
                    val p=pair.split('=',limit=2); if(p.size!=2)null else runCatching { URLDecoder.decode(p[0],"UTF-8") to URLDecoder.decode(p[1],"UTF-8") }.getOrNull()
                }.toMap()
                val url=query["videoUrl"].orEmpty();if(!mediaUrl(url))return@mapNotNull null
                val pairs=query["keys"].orEmpty().split(',').filter { it.isNotBlank() }
                val keys=linkedMapOf<String,String>()
                for(p in pairs) {
                    val k=p.split(':');if(k.size!=2 || k.any { !it.matches(Regex("[0-9a-fA-F]{32}")) })return@mapNotNull null
                    keys[k[0].lowercase()]=k[1].lowercase()
                }
                Source(url,headers,keys)
            } else if(provider=="direct" && mediaUrl(raw))Source(raw,headers) else null
        }.distinctBy { it.url to it.clearKeys }
    }
}
