package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream

class PlaylistInputTest {
    @Test fun aSourceRequestCanBeCancelledBeforeItConnects() {
        var called=false
        val failure=runCatching { PlaylistInput.document("https://example.org/not-requested") { called=true;it.cancel() } }.exceptionOrNull()
        assertTrue(called);assertTrue(failure is java.io.IOException)
    }
    @Test fun pastedGithubAndEncodedLinksResolveToActualCatalog() {
        assertEquals("https://raw.githubusercontent.com/user/repo/main/list.m3u", PlaylistInput.normalizeSource(" https://github.com/user/repo/blob/main/list.m3u?raw=true "))
        assertEquals("https://example.org/list?a=1&b=2", PlaylistInput.normalizeSource("example.org/list?a=1&amp;b=2"))
        assertNull(PlaylistInput.normalizeSource("javascript:alert(1)"))
        assertNull(PlaylistInput.normalizeSource("https://"))
        assertEquals("content://documents/item/1",PlaylistInput.normalizeSource("content://documents/item/1"))
    }
    @Test fun radioAndGroupAttributesAcceptBothQuoteStyles() {
        val row = "#EXTINF:-1 radio = 'true' group-title = \"Người Hà Nội's Radio\",Kênh"
        assertEquals("true",PlaylistInput.attribute(row,"radio"))
        assertEquals("Người Hà Nội's Radio",PlaylistInput.attribute(row,"group-title"))
        assertEquals("https://example.org/channels/a.m3u8", PlaylistInput.mediaUrl("../channels/a.m3u8","https://example.org/lists/all.m3u"))
        assertNull(PlaylistInput.mediaUrl("#EXTVLCOPT:http-referrer=x","https://example.org/"))
    }
    @Test fun mediaHlsIsDifferentFromAnIptvCatalog() {
        assertTrue(PlaylistInput.isHlsStream("#EXTM3U\n#EXT-X-TARGETDURATION:8\n#EXTINF:8,\na.ts"))
        assertFalse(PlaylistInput.isHlsStream("#EXTM3U\n#EXTINF:-1,VTV1\nhttps://example.org/live.m3u8"))
        assertFalse(PlaylistInput.isHlsStream("<html>Không phải playlist</html>"))
        assertEquals("Tiếng Việt",PlaylistInput.decode(byteArrayOf(0xFF.toByte(),0xFE.toByte())+"Tiếng Việt".toByteArray(Charsets.UTF_16LE)))
    }
    @Test fun transportFollowsRedirectAndDecodesGzipWithoutLeakingFailedLink() {
        val server = ServerSocket(0,8,java.net.InetAddress.getByName("127.0.0.1"))
        val text = "\uFEFF#EXTM3U\n#EXTINF:-1,Đài thử nghiệm\nhttps://example.org/live"
        val compressed = java.io.ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
        val worker = Thread {
            repeat(3) { i ->
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
                    val data = if(i == 1) compressed else ByteArray(0)
                    val extra = when(i) { 0 -> "Location: /list\r\n";1 -> "Content-Encoding: gzip\r\n";else -> "" }
                    val status = when(i) { 0 -> 302;1 -> 200;else -> 403 }
                    val head = "HTTP/1.1 $status Test\r\nContent-Length: ${data.size}\r\nConnection: close\r\n$extra\r\n"
                    socket.getOutputStream().apply { write(head.toByteArray());write(data);flush() }
                }
            }
        }.apply { isDaemon = true;start() }
        try {
            val base="http://127.0.0.1:${server.localPort}"
            val document=PlaylistInput.document("$base/redirect")
            assertEquals(text.removePrefix("\uFEFF"),document.text)
            assertEquals("$base/list",document.url)
            assertEquals("$base/channel.m3u8",PlaylistInput.mediaUrl("channel.m3u8",document.url))
            val error=runCatching { PlaylistInput.fetch("$base/denied?password=private") }.exceptionOrNull() as Exception
            assertTrue(PlaylistInput.errorMessage(error).contains("403"))
            assertFalse(PlaylistInput.errorMessage(error).contains("private"))
        } finally { server.close();worker.join(1000) }
    }
}
