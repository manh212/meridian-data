package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OfficialEpg518Test {
    private val date=LocalDate.of(2026,10,25)
    private val now=EpgGuide.time("20261025100000 +0700")!!
    @Test fun correctChannelAndDayWinsOverAnEarlierSourceWithOtherDates() {
        val yesterday=EpgGuide.Guide(mapOf("x" to listOf("VTV9")),mapOf("x" to listOf(EpgGuide.Programme("x","Hôm qua",now-86_400_000,now-85_000_000))))
        val today=EpgGuide.Guide(mapOf("y" to listOf("VTV9")),mapOf("y" to listOf(EpgGuide.Programme("y","Hôm nay",now,now+3600_000))))
        assertEquals("Hôm nay",EpgGuide.selectDay(listOf(yesterday,today),"","VTV9",now,now+86_400_000).single().title)
    }
    @Test fun sourceSelectionUsesVerifiedNamesAndDoesNotRelabelVtv10AsVtv6() {
        assertTrue(OfficialEpg.sources("VTV9 HD",date=date).single().contains("39"))
        assertTrue(OfficialEpg.sources("VTV10",date=date).isNotEmpty())
        assertTrue(OfficialEpg.sources("VTV6",date=date).isEmpty())
        assertTrue(OfficialEpg.sources("VTVCab 3 - ON Sports HD",date=date).single().contains("vtvcab3"))
        assertTrue(OfficialEpg.sources("VTVCab 123",date=date).isEmpty())
        assertTrue(OfficialEpg.sources("THVL2 HD",date=date).single().contains("kenh=THVL2"))
    }
    @Test fun changingTheSelectedDayChangesProviderRequestDates() {
        val url=OfficialEpg.sources("HTV7",date=date).single()
        assertTrue(OfficialEpg.forDate(url,date.plusDays(1)).endsWith("date=2026-10-26"))
        val vtv=OfficialEpg.sources("VTV1",date=date).single()
        assertTrue(OfficialEpg.forDate(vtv,date.plusDays(2)).contains("from=2026-10-26&to=2026-10-28"))
        assertEquals("https://custom.example/epg.xml",OfficialEpg.forDate("https://custom.example/epg.xml",date))
    }
    @Test fun vtvParserValidatesMetadataAndUsesIsoOffsets() {
        val body="""{"data":{"39":[{"date":"2026-10-25","programs":[{"channelId":"39","title":"Tin mẫu","startTime":"2026-10-25T02:00:00Z","endTime":"2026-10-25T04:00:00Z"},{"channelId":"1","title":"Sai kênh","startTime":"2026-10-25T02:00:00Z","endTime":"2026-10-25T04:00:00Z"}]}]}}"""
        val meta="""{"data":{"39":{"id":"39","name":"VTV9"}}}"""
        val guide=OfficialEpg.parseVtv(body,meta,listOf("39"))
        assertEquals("Tin mẫu",guide.current("","VTV9",now)?.title)
        assertEquals(1,guide.schedule("","VTV9").size)
        assertTrue(OfficialEpg.parseVtv(body,meta.replace("VTV9","VTV1"),listOf("39")).channels.isEmpty())
    }
    @Test fun htvDerivesEndFromNextProgrammeIncludingNextDay() {
        val a="""{"code":200,"data":[{"ProgramChannelId":2221,"ScheduleTime":"2026-10-25T23:50:00","Title":"Cuối ngày"}]}"""
        val b="""{"code":200,"data":[{"ProgramChannelId":2221,"ScheduleTime":"2026-10-26T00:30:00","Title":"Ngày mới"}]}"""
        val guide=OfficialEpg.parseHtv(a,b,"2221")
        val item=guide.current("","HTV7",EpgGuide.time("20261026001000 +0700")!!)!!
        assertEquals("Cuối ngày",item.title)
        assertEquals(EpgGuide.time("20261026003000 +0700"),item.stop)
    }
    @Test fun thvlFloatingLocalEpochsAreVerifiedAgainstTheVisibleClock() {
        val raw=java.time.LocalDateTime.of(2026,10,25,9,0).toEpochSecond(java.time.ZoneOffset.UTC)
        val html="""<li start="$raw" end="${raw+7200}"><span class="title">Bản tin</span><span class="time">09:00</span></li>"""
        val guide=OfficialEpg.parseThvl(html,"THVL1",date)
        assertEquals("Bản tin",guide.current("","THVL1",now)?.title)
        assertTrue(OfficialEpg.parseThvl(html.replace("09:00","08:00"),"THVL1",date).programmes.values.flatten().isEmpty())
        assertEquals(guide.current("","THVL1",now),EpgGuide.restoreCache(EpgGuide.cacheBytes(guide)).current("","THVL1",now))
        val roundTrip=EpgGuide.parse(OfficialEpg.xml(guide),now)
        assertEquals(guide.current("","THVL1",now),roundTrip.current("","THVL1",now))
    }
}
