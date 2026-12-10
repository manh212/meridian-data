package com.apk.radio.core

import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

class EpgRepository(private val directory: File,private val windowDays: Int=8,cacheEntries: Int=6) {
    data class Snapshot(val url: String,val guide: EpgGuide.Guide,val fetchedAt: Long,val offline: Boolean=false,val problem: String="")
    private val memory=BoundedCache<String,Snapshot>(cacheEntries,40_000) {it.guide.programmeCount.coerceAtLeast(1)}
    private val connections=ConcurrentHashMap.newKeySet<HttpURLConnection>()
    @Volatile private var closed=false
    private val locks=Array(16){Any()}
    fun load(url: String,force: Boolean=false): Snapshot = synchronized(locks[(url.hashCode() and Int.MAX_VALUE)%locks.size]) { loadLocked(url,force) }
    private fun loadLocked(url: String,force: Boolean): Snapshot {
        require(EpgGuide.url(url))
        check(!closed)
        val now=System.currentTimeMillis()
        memory[url]?.let { if(!force && !it.offline && it.guide.programmes.values.any {rows->rows.isNotEmpty()} && now-it.fetchedAt in 0..1_800_000L)return it }
        directory.mkdirs()
        val name=MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString(""){"%02x".format(it)}
        val cache=File(directory,"$name.xml")
        var saved=memory[url] ?: runCatching {
            if(cache.isFile && cache.length()<=16_000_000)Snapshot(url,EpgGuide.restoreCache(cache.readBytes()),cache.lastModified(),true) else null
        }.getOrNull()
        if(!force && saved!=null && saved.problem.isBlank() && saved.guide.programmes.values.any {it.isNotEmpty()} && now-saved.fetchedAt in 0..1_800_000L)return saved.also { memory[url]=it }
        try {
            check(!closed)
            val guide=if(OfficialEpg.supports(url))OfficialEpg.fetch(url,::download) else EpgGuide.parse(download(url),daysAhead=windowDays)
            check(!closed)
            if(guide.programmes.values.none {it.isNotEmpty()})return Snapshot(url,guide,now)
            val bytes=EpgGuide.cacheBytes(guide)
            val temp=File(directory,"$name-${java.util.UUID.randomUUID()}.tmp")
            temp.writeBytes(bytes);if(!temp.renameTo(cache)) { cache.writeBytes(bytes);temp.delete() }
            cache.setLastModified(now)
            directory.listFiles()?.filter { it.extension=="xml" }?.sortedByDescending { it.lastModified() }?.drop(32)?.forEach { it.delete() }
            return Snapshot(url,guide,now).also { memory[url]=it }
        } catch(e: Exception) {
            if(closed)throw e
            saved?.let { return it.copy(offline=true,problem=errorMessage(e)).also { item->memory[url]=item } }
            throw e
        }
    }
    private fun download(url: String): ByteArray {
        check(!closed)
        var current = url
        var redirects = 0
        while (true) {
            val conn = URL(current).openConnection() as HttpURLConnection
            connections.add(conn)
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 8_000
                conn.readTimeout = 12_000
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 RadioKhiemThi/5.21")
                val host = java.net.URI(current).host
                if (host == "api.vtvdigital.org") conn.setRequestProperty("Referer", "https://vtvgo.vn/")
                if (host == "htv.vn") conn.setRequestProperty("Referer", "https://htv.vn/truc-tuyen.htm")
                if (host == "www.thvl.vn") conn.setRequestProperty("Referer", "https://www.thvl.vn/lich-phat-song")
                val code = conn.responseCode
                if (code in setOf(301, 302, 303, 307, 308) && redirects < 5) {
                    val loc = conn.getHeaderField("Location").orEmpty()
                    if (loc.isNotBlank()) {
                        current = URL(URL(current), loc).toString()
                        redirects++
                        continue
                    }
                }
                if (code !in 200..299) throw java.io.IOException("HTTP $code")
                val input = java.io.PushbackInputStream(conn.inputStream ?: error("Nguồn trả dữ liệu trống"), 2)
                val first = input.read(); val second = input.read()
                if (second >= 0) input.unread(second)
                if (first >= 0) input.unread(first)
                return bounded(if (first == 0x1f && second == 0x8b) GZIPInputStream(input) else input)
            } finally {
                connections.remove(conn)
                runCatching { conn.disconnect() }
            }
        }
    }
    fun clearMemory() {memory.clear()}
    fun cancelRequests() {connections.forEach {runCatching { it.disconnect() }}}
    fun close() {closed=true;cancelRequests();memory.clear()}
    companion object {
        fun errorMessage(e: Throwable): String {
            val causes=generateSequence(e){it.cause}.take(6).toList()
            return when {
                causes.any {it is javax.net.ssl.SSLException}->"Kết nối bảo mật SSL chưa thành công"
                causes.any {it is java.net.UnknownHostException}->"Không phân giải được tên miền nguồn lịch"
                causes.any {it is java.net.SocketTimeoutException || it is java.io.InterruptedIOException}->"Nguồn lịch phản hồi quá chậm"
                causes.any {it.message?.matches(Regex("HTTP [0-9]{3}"))==true}->causes.first {it.message?.matches(Regex("HTTP [0-9]{3}"))==true}.message.orEmpty()
                causes.any {it is org.xml.sax.SAXException || it is org.json.JSONException}->"Nguồn chưa trả đúng cấu trúc lịch"
                else->"Chưa đọc được dữ liệu lịch hợp lệ"
            }
        }
        const val defaultSource="https://trada.info/epg.xml"
        fun bounded(input: InputStream): ByteArray {
            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true) {val n=input.read(buffer);if(n<0)break;require(out.size()+n<=16_000_000){"Lịch phát sóng vượt giới hạn 16 MB"};out.write(buffer,0,n)}
            return out.toByteArray()
        }
    }
}
