package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TrafficEpg520Test {
    private val date=LocalDate.of(2026,10,25)
    private fun fixture()=javaClass.getResource("/traffic-hanoi-20261025.html")!!.readText()
    @Test fun broadcasterTableResolvesTodayWithoutCopyingItToOtherDates() {
        val g=TrafficOfficialEpg.parse(fixture(),"hn",date)
        assertTrue(g.schedule("","VOV Giao thông Hà Nội").size>=10)
        val at=EpgGuide.time("20261025083000 +0700")!!
        assertEquals("GIỜ CAO ĐIỂM SÁNG",g.current("","VOVGT Hà Nội",at)?.title)
        assertTrue(TrafficOfficialEpg.parse(fixture(),"hn",date.minusDays(1)).programmes.isEmpty())
        assertNull(g.current("","VOV Giao thông Hà Nội",EpgGuide.time("20261025020000 +0700")!!))
    }
    @Test fun regionAndArchiveDateMustAgreeWithTheRequestedSchedule() {
        assertTrue(runCatching {TrafficOfficialEpg.parse(fixture(),"hcm",date)}.isFailure)
        val invalid=fixture().replace("_20261025_","_20261024_")
        assertTrue(TrafficOfficialEpg.parse(invalid,"hn",date).programmes.values.flatten().isEmpty())
    }
    @Test fun officialSourceMappingIsSpecificAndFutureDaysStayEmpty() {
        val url=OfficialEpg.sources("VOV Giao thông Hà Nội",date=date).single()
        assertTrue(OfficialEpg.supports(url))
        assertTrue(OfficialEpg.forDate(url,date.plusDays(1)).endsWith("selected=2026/10/26"))
        assertTrue(TrafficOfficialEpg.sources("VOV Giao thông","",date).isEmpty())
        assertFalse(TrafficOfficialEpg.supports(url.replace("vovgiaothong.vn","unverified.example")))
        val next=OfficialEpg.forDate(url,OfficialEpg.day().plusDays(1))
        assertTrue(OfficialEpg.fetch(next){error("Must not fetch today's page for another day")}.programmes.isEmpty())
    }
}
