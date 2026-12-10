package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test

class Performance521Test {
    @Test fun repeatedMissesAreMemoizedAndRefreshReleasesTheOldDirectory() {
        val cache=BoundedCache<String,String?>(2)
        var scans=0
        repeat(10000) {assertNull(cache.getOrPut("unavailable"){scans++;null})}
        assertEquals(1,scans)
        cache.clear()
        assertEquals("new source",cache.getOrPut("unavailable"){scans++;"new source"})
        assertEquals(2,scans)
    }
    @Test fun cacheEvictsByWeightAndRecencyAndDoesNotRetainOversizedFeeds() {
        val c=BoundedCache<String,String>(3,8){it.length}
        c["a"]="aaa";c["b"]="bbb";assertEquals("aaa",c["a"])
        c["c"]="ccc";assertNull(c["b"]);assertEquals(2,c.size())
        c["huge"]="0123456789";assertNull(c["huge"]);assertEquals(2,c.size())
        c["a"]="a";c["d"]="ddd";assertEquals(3,c.size())
    }
    @Test fun backgroundGuideKeepsShortWindowWhileFullScheduleRetainsFutureDays() {
        val now=EpgGuide.time("20261025080000 +0700")!!
        val data="""<tv><channel id="x"><display-name>VTV1</display-name></channel>
          <programme channel="x" start="20261025070000 +0700" stop="20261025090000 +0700"><title>Hôm nay</title></programme>
          <programme channel="x" start="20261030070000 +0700" stop="20261030090000 +0700"><title>Ngày sau</title></programme></tv>""".toByteArray()
        assertEquals(1,EpgGuide.parse(data,now,2).programmeCount)
        assertEquals(2,EpgGuide.parse(data,now,8).programmeCount)
        assertEquals("Hôm nay",EpgGuide.parse(data,now,2).current("","VTV1",now)?.title)
    }
    @Test fun declarationChecksRemainCompleteIncludingUtf16AndMixedCase() {
        val padding=" ".repeat(70_000)
        for(charset in listOf(Charsets.UTF_8,Charsets.UTF_16LE,Charsets.UTF_16BE)) {
            val bytes=(padding+"<!DoCtYpE tv><tv/>").toByteArray(charset)
            assertTrue(runCatching {EpgGuide.parse(bytes)}.isFailure)
        }
    }
    @Test fun cancelledParserStopsAndClockParsersStayThreadLocal() {
        Thread.currentThread().interrupt()
        try {assertTrue(runCatching {EpgGuide.parse("<tv/>".toByteArray())}.exceptionOrNull() is java.io.InterruptedIOException)}
        finally {Thread.interrupted()}
        val pool=java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val jobs=(1..100).map {pool.submit<Long?> {EpgGuide.time("20261025080000 +0700")}}
            val expected=EpgGuide.time("20261025010000 +0000")
            jobs.forEach {assertEquals(expected,it.get())}
        } finally {pool.shutdownNow()}
    }
}
