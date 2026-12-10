package com.apk.radio.core

import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import org.brotli.dec.BrotliInputStream

/** Bounded, fresh requests. No cache of source catalogs, and no partial successful documents. */
object PublicHttp {
    fun requestUrl(url:String)=java.net.URI(url.replace(" ","%20")).toASCIIString()
    class HttpFailure(val code: Int) : java.io.IOException("HTTP $code")
    fun text(url: String, referer: String? = null, onHeaders: ((Map<String, List<String>>) -> Unit)? = null): String {
        var last: java.io.IOException? = null
        repeat(2) { attempt ->
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Đã hủy tải nguồn")
            try { return once(url, referer, onHeaders) } catch (e: java.io.IOException) {
                if (e is HttpFailure && e.code !in listOf(408, 502, 503, 504)) throw e
                last = e
                if (attempt == 1) throw e
            }
        }
        throw last ?: java.io.IOException("Nguồn chưa phản hồi")
    }
    private fun mergeCookies(existing: Map<String, String>, headers: List<String>): Map<String, String> {
        val result = existing.toMutableMap()
        headers.forEach { header ->
            val pair = header.substringBefore(';').trim()
            val separator = pair.indexOf('=')
            if (separator <= 0) return@forEach
            val name = pair.substring(0, separator).trim()
            val value = pair.substring(separator + 1).trim()
            val expired = header.split(';').any { it.trim().equals("Max-Age=0", ignoreCase = true) }
            if (name.isBlank() || value.isBlank() || expired) result.remove(name) else result[name] = value
        }
        return result
    }

    private fun once(url: String, referer: String?, onHeaders: ((Map<String, List<String>>) -> Unit)?, redirects:Int=0, visited:Set<String> = emptySet(), cookies:Map<String, String> = emptyMap()): String {
        require(URL(url).protocol in listOf("http", "https"))
        val c = URL(requestUrl(url)).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout = 12000; c.readTimeout = 25000; c.useCaches = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            c.setRequestProperty("Cache-Control", "no-cache")
            c.setRequestProperty("Pragma", "no-cache")
            if (!referer.isNullOrBlank()) c.setRequestProperty("Referer", referer)
            c.setRequestProperty("Accept", "application/rss+xml,application/atom+xml,application/json,text/html,*/*;q=0.8")
            c.setRequestProperty("Accept-Encoding", "gzip,deflate,br")
            cookies.takeIf { it.isNotEmpty() }?.entries?.joinToString("; ") { "${it.key}=${it.value}" }?.let { c.setRequestProperty("Cookie", it) }
            val code = c.responseCode
            if(code in setOf(301,302,303,307,308)) {
                val location=c.getHeaderField("Location").orEmpty()
                val target=runCatching {URL(URL(url),location).toString()}.getOrDefault("")
                val cookieHeaders = c.headerFields.entries.firstOrNull { it.key?.equals("Set-Cookie", ignoreCase = true) == true }?.value.orEmpty()
                val updatedCookies = mergeCookies(cookies, cookieHeaders)
                val sameHost = runCatching { URL(target).host.equals(URL(url).host, ignoreCase = true) }.getOrDefault(false)
                val sameUrl = target == url
                if(location.isBlank() || redirects>=4 || (sameUrl && (!sameHost || updatedCookies == cookies)) || (!sameUrl && target in visited) || runCatching {URL(target).protocol !in setOf("http","https")}.getOrDefault(true))throw HttpFailure(code)
                c.disconnect()
                return once(target,referer,onHeaders,redirects+1,if (sameUrl) visited else visited+url,if (sameHost) updatedCookies else emptyMap())
            }
            if (code !in 200..299) throw HttpFailure(code)
            onHeaders?.invoke(c.headerFields.filterKeys { it != null })
            val raw = java.io.PushbackInputStream(c.inputStream, 2)
            val a = raw.read(); val b = raw.read(); if (b >= 0) raw.unread(b); if (a >= 0) raw.unread(a)
            val encoding = c.contentEncoding.orEmpty().lowercase()
            val stream = when { a == 31 && b == 139 -> GZIPInputStream(raw); encoding.contains("br") -> BrotliInputStream(raw); encoding.contains("deflate") -> InflaterInputStream(raw); else -> raw }
            val bytes = stream.use { input ->
                val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) { if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Đã hủy tải nguồn");val n = input.read(buffer); if (n < 0) break; require(out.size() + n <= 6 * 1024 * 1024) { "Tài liệu vượt giới hạn 6 MB" }; out.write(buffer, 0, n) }; out.toByteArray()
            }
            val name = Regex("(?i)charset\\s*=\\s*[\"']?([^;\"'\\s]+)").find(c.contentType.orEmpty())?.groupValues?.get(1)
            val charset = name?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
            val decoded = String(bytes, charset)
            // Some publisher/CDN responses omit Content-Encoding for Brotli. Only
            // attempt recovery when UTF-8 is malformed; ordinary text stays untouched.
            if (encoding.isBlank() && charset == Charsets.UTF_8 && decoded.contains('\uFFFD')) {
                val recovered = runCatching {
                    BrotliInputStream(java.io.ByteArrayInputStream(bytes)).use { input ->
                        val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                        while (true) { if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Đã hủy tải nguồn");val n = input.read(buffer); if (n < 0) break; require(out.size() + n <= 6 * 1024 * 1024); out.write(buffer, 0, n) }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }
                }.getOrNull()
                if (!recovered.isNullOrBlank() && !recovered.contains('\uFFFD')) return recovered
            }
            return decoded
        } finally { c.disconnect() }
    }
}
