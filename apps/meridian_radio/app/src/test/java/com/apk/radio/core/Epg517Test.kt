package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class Epg517Test {
    private val now=EpgGuide.time("20261024233000 +0700")!!
    private val xml="""<?xml version="1.0" encoding="UTF-8"?><tv>
      <channel id="vtv1hd"><display-name>VTV1 HD</display-name></channel>
      <channel id="sports"><display-name>ON Sports+</display-name></channel>
      <programme channel="vtv1hd" start="20261024230000 +0700" stop="20261025001000 +0700"><title>Tin cuối ngày</title><desc>Nội dung mẫu.</desc></programme>
      <programme channel="vtv1hd" start="20261025001000 +0700" stop="20261025010000 +0700"><title>Chương trình kế tiếp</title></programme>
      <programme channel="sports" start="20261024230000 +0700" stop="20261025000000 +0700"><title>Thể thao</title></programme>
    </tv>""".trimIndent()
    @Test fun localTimeCrossesMidnightAndStopBoundaryIsExclusive() {
        val guide=EpgGuide.parse(xml.toByteArray(),now)
        assertEquals("Tin cuối ngày",guide.current("vtv1hd","",now)?.title)
        val boundary=EpgGuide.time("20261025001000 +0700")!!
        assertEquals("Chương trình kế tiếp",guide.current("vtv1hd","",boundary)?.title)
        assertEquals(2,guide.schedule("","VTV1").size)
        assertEquals("sports",guide.channel("","ON Sports+"))
        assertNull(guide.channel("","ON Sports"))
        assertEquals(now,EpgGuide.time("20261024163000 +0000"))
        assertNull(EpgGuide.time("20260230000000 +0700"))
    }
    @Test fun duplicateNamesCannotSilentlyChooseWrongChannel() {
        val text="""<tv><channel id="a"><display-name>Kênh HD</display-name></channel><channel id="b"><display-name>Kênh SD</display-name></channel></tv>"""
        val guide=EpgGuide.parse(text.toByteArray(),now)
        assertNull(guide.channel("","Kênh"));assertEquals("b",guide.channel("b","Kênh"))
    }
    @Test fun staleDatesAndBadEntriesCannotBeCalledCurrent() {
        val old=EpgGuide.parse(xml.toByteArray(),now+10*86_400_000L)
        assertNull(old.current("vtv1hd","",now+10*86_400_000L))
        assertTrue(old.schedule("vtv1hd","").isEmpty())
        val invalid=xml.replace("20261025001000 +0700","20261024001000 +0700").replace("20261025010000 +0700","20261024010000 +0700")
        assertNull(EpgGuide.parse(invalid.toByteArray(),now).current("vtv1hd","",now))
    }
    @Test fun headerOnlyUsesDeclaredEpgSourcesAndRejectsCredentials() {
        assertEquals(listOf("https://guide.example/one.xml","https://guide.example/two.xml.gz"),EpgGuide.sourcesFromHeader("""#EXTM3U x-tvg-url="https://guide.example/one.xml,https://guide.example/two.xml.gz"
          #EXTINF:-1 tvg-id="vtv1hd",VTV1
          https://stream.example/main.m3u8
        """))
        assertTrue(EpgGuide.sourcesFromHeader("#EXTM3U\n#EXTINF:-1,VTV1\nhttps://stream.example/live").isEmpty())
        assertFalse(EpgGuide.url("https://user:secret@guide.example/epg.xml"))
    }
    @Test fun unsafeXmlAndWrongDocumentsAreRejected() {
        for(text in listOf("<html>Không phải lịch</html>","<!DOCTYPE tv [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]><tv><channel id='a'><display-name>&xxe;</display-name></channel></tv>")) {
            try { EpgGuide.parse(text.toByteArray(),now);fail() } catch(_:Exception) { }
        }
    }
    @Test fun gzipSourceIsCachedAndFailureKeepsLastValidGuide() {
        val dir=Files.createTempDirectory("epg517").toFile()
        val server=java.net.ServerSocket(0,4,java.net.InetAddress.getByName("127.0.0.1"))
        val fail=java.util.concurrent.atomic.AtomicBoolean(false)
        val current=xml.replace("20261024230000 +0700",java.text.SimpleDateFormat("yyyyMMddHHmmss Z").format(java.util.Date(System.currentTimeMillis()-1000)))
            .replace("20261025001000 +0700",java.text.SimpleDateFormat("yyyyMMddHHmmss Z").format(java.util.Date(System.currentTimeMillis()+3600000)))
        val compressed=java.io.ByteArrayOutputStream().also { out->GZIPOutputStream(out).use {it.write(current.toByteArray())} }.toByteArray()
        val worker=kotlin.concurrent.thread(isDaemon=true) {
            while(!server.isClosed) {
                val socket=runCatching {server.accept()}.getOrNull() ?: break
                socket.use { connection ->
                    val reader=connection.getInputStream().bufferedReader()
                    while(true) {val line=reader.readLine() ?: break;if(line.isEmpty())break}
                    val bytes=if(fail.get())"Unavailable".toByteArray()else compressed
                    val code=if(fail.get())"503 Unavailable"else "200 OK"
                    connection.getOutputStream().apply {write("HTTP/1.1 $code\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray());write(bytes);flush()}
                }
            }
        }
        val repo=EpgRepository(dir)
        try {
            val url="http://127.0.0.1:${server.localPort}/guide.xml.gz"
            val first=repo.load(url);assertFalse(first.offline);assertNotNull(first.guide.current("vtv1hd","",System.currentTimeMillis()))
            fail.set(true);val saved=repo.load(url,true);assertTrue(saved.offline);assertEquals(first.fetchedAt,saved.fetchedAt)
            assertEquals(1,dir.listFiles()!!.size)
        }finally {repo.close();server.close();worker.join(2000);dir.deleteRecursively()}
    }
}
