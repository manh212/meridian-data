package com.apk.radio.core

import org.json.JSONObject

/** Read the publisher's radio config, never the adjacent television live URL. */
object RadioSourceRefresh {
    const val dongThapPage = "https://thdt.vn/phat-thanh"
    const val dongThapPublished = "https://618b88f69e53b.streamlock.net/THDTR/thdtradio/playlist.m3u8"
    fun dongThapFromHtml(html: String): String? {
        val data = Regex("""(?s)<script\b[^>]*id=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""").find(html)?.groupValues?.get(1) ?: return null
        val queries = JSONObject(data).optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("dehydratedState")?.optJSONArray("queries") ?: return null
        for (i in 0 until queries.length()) {
            val row = queries.optJSONObject(i) ?: continue
            if (row.optJSONArray("queryKey")?.optString(0) != "useGetConfigradio_live_link") continue
            val url = row.optJSONObject("state")?.optString("data").orEmpty()
            if (url.startsWith("https://") && url.substringBefore('?').endsWith(".m3u8")) return url
        }
        return null
    }
    fun alternatives(url: String): List<String> = if (url.contains("/THDTR/thdtradio/") || url.contains("/thdtradio/thdtradio/"))
        listOf(dongThapPublished,"https://64d0d74b76158.streamlock.net/THDTR/thdtradio/playlist.m3u8") else emptyList()
    private fun readPublisherPage(): String {
        val connection = java.net.URL(dongThapPage).openConnection() as java.net.HttpURLConnection
        try {
            connection.connectTimeout = 6000; connection.readTimeout = 7000; connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            connection.setRequestProperty("Accept-Encoding", "identity")
            require(connection.responseCode in 200..299)
            return connection.inputStream.use { input ->
                val bytes = input.readBytesLimited(2 * 1024 * 1024)
                String(bytes, Charsets.UTF_8)
            }
        } finally { connection.disconnect() }
    }
    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer); if (count < 0) break
            require(output.size() + count <= limit); output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
    fun refresh(url: String): String = if (alternatives(url).isNotEmpty())
        runCatching { dongThapFromHtml(readPublisherPage()) }.getOrNull() ?: url else url
}
