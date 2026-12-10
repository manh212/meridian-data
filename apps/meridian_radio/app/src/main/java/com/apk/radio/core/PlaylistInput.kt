package com.apk.radio.core

import java.io.InputStream
import java.net.URI
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import org.brotli.dec.BrotliInputStream

/** Playlist transport is independent of the active-source setting. A failure never selects default. */
object PlaylistInput {
    data class Document(val text: String, val url: String)
    class HttpFailure(val status: Int) : java.io.IOException("HTTP $status")

    class Request {
        @Volatile private var cancelled = false
        private var connection: HttpURLConnection? = null

        fun cancel() {
            val active = synchronized(this) {
                cancelled = true
                connection
            }
            active?.let { runCatching { it.disconnect() } }
        }

        internal fun ensureActive() {
            if (cancelled) throw java.io.IOException("Playlist request cancelled")
        }

        internal fun attach(value: HttpURLConnection) = synchronized(this) {
            ensureActive()
            connection = value
        }

        internal fun detach() = synchronized(this) { connection = null }
    }

    fun normalizeSource(input: String): String? = runCatching {
        var value = input.trim().trim('\uFEFF', '"', '\'', '<', '>').trim().replace("&amp;", "&")
        if (!value.contains("://") && Regex("^[A-Za-z0-9][A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?::\\d+)?(?:/.*)?$").matches(value)) value = "https://$value"
        val u = URI(value)
        val scheme = u.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme !in setOf("http", "https", "content", "file")) return null
        if (scheme in setOf("http", "https") && u.host.isNullOrBlank()) return null
        if (u.host.equals("github.com", true) && u.rawPath.contains("/blob/")) {
            value = "https://raw.githubusercontent.com" + u.rawPath.replaceFirst("/blob/", "/")
        } else value = scheme + value.substring(value.indexOf(':'))
        value
    }.getOrNull()

    fun isHlsStream(body: String): Boolean = body.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U") &&
        Regex("(?m)^#EXT-X-(?:TARGETDURATION|STREAM-INF|MEDIA-SEQUENCE|PLAYLIST-TYPE):").containsMatchIn(body)

    fun attribute(metadata: String, name: String): String =
        Regex("""(?i)\b${Regex.escape(name)}\s*=\s*(["'])(.*?)\1""").find(metadata)?.groupValues?.get(2).orEmpty()

    fun mediaUrl(value: String, baseUrl: String): String? = runCatching {
        val input = value.trim()
        if (input.isEmpty() || input.startsWith('#')) return null
        val url = if (input.startsWith("http://") || input.startsWith("https://")) input
            else URI(baseUrl).resolve(input).toString()
        val u = URI(url)
        url.takeIf { u.scheme in setOf("http", "https") && !u.host.isNullOrBlank() }
    }.getOrNull()

    fun decode(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private fun read(input: InputStream): ByteArray = input.use {
        val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(16384)
        while (true) {
            val n = it.read(buffer); if (n < 0) break
            check(out.size() + n <= 20 * 1024 * 1024) { "Playlist vượt 20 MB" }
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }

    fun fetch(source: String): String = document(source).text
    fun document(source: String): Document = document(source) {}

    fun document(source: String, onRequest: (Request) -> Unit): Document {
        val request = Request()
        onRequest(request)
        request.ensureActive()
        var current = normalizeSource(source) ?: throw IllegalArgumentException("Link chưa hợp lệ")
        var redirects = 0
        while (true) {
            request.ensureActive()
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                request.attach(conn)
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 12_000
                conn.readTimeout = 25_000
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36")
                conn.setRequestProperty("Accept", "application/vnd.apple.mpegurl,application/x-mpegURL,application/json,text/plain,*/*")
                conn.setRequestProperty("Accept-Encoding", "gzip,deflate,br")
                val code = conn.responseCode
                if (code in setOf(301, 302, 303, 307, 308) && redirects < 5) {
                    val loc = conn.getHeaderField("Location").orEmpty()
                    if (loc.isNotBlank()) {
                        current = URL(URL(current), loc).toString()
                        redirects++
                        continue
                    }
                }
                if (code !in 200..299) throw HttpFailure(code)
                val body = conn.inputStream ?: throw java.io.IOException("Nguồn trống")
                val raw = java.io.PushbackInputStream(body, 2)
                val a = raw.read(); val b = raw.read(); if (b >= 0) raw.unread(b); if (a >= 0) raw.unread(a)
                val encoding = conn.getHeaderField("Content-Encoding").orEmpty().lowercase(Locale.ROOT)
                val stream = when {
                    a == 31 && b == 139 -> GZIPInputStream(raw)
                    encoding.contains("br") -> BrotliInputStream(raw)
                    encoding.contains("deflate") -> InflaterInputStream(raw)
                    else -> raw
                }
                val document = Document(decode(read(stream)), current)
                request.ensureActive()
                return document
            } finally {
                request.detach()
                runCatching { conn.disconnect() }
            }
        }
    }

    fun errorMessage(error: Exception): String = when (error) {
        is HttpFailure -> "Máy chủ trả lỗi HTTP ${error.status}"
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "Nguồn phản hồi quá chậm, hãy thử lại"
        is IllegalStateException -> "Nguồn trống, quá lớn hoặc không chứa danh sách M3U/JSON hợp lệ"
        is IllegalArgumentException -> "Đường link chưa hợp lệ"
        is java.io.FileNotFoundException, is SecurityException -> "Không còn quyền đọc tệp, hãy chọn lại tệp"
        else -> "Không kết nối được nguồn, hãy kiểm tra mạng và quyền truy cập"
    }
}
