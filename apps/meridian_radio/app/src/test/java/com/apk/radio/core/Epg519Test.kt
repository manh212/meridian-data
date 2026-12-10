package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Epg519Test {
    private val day=LocalDate.of(2026,10,25)
    private val now=EpgGuide.time("20261025083000 +0700")!!
    @Test fun descriptivePlaylistNamesResolveTheSameScheduleInListAndDialog() {
        val names=listOf("VTV 1 - Thời sự", "VTV1 HD - Tổng hợp", "VTV1HD (Hà Nội)")
        val g=EpgGuide.Guide(mapOf("vtvgo:1" to listOf("VTV1")), mapOf("vtvgo:1" to listOf(EpgGuide.Programme("vtvgo:1","Bản tin",now-60_000,now+60_000))))
        for(name in names) {
            assertTrue(name,OfficialEpg.sources(name,date=day).isNotEmpty())
            assertEquals(name,"Bản tin",g.current("provider.unrelated",name,now)?.title)
        }
        assertNull(g.current("","VTV10",now))
        assertTrue(OfficialEpg.sources("VTV12",date=day).isEmpty())
        assertTrue(OfficialEpg.sources("VTV1plus",date=day).isEmpty())
        assertTrue(OfficialEpg.sources("VTV5 Tây Nguyên",date=day).isEmpty())
        assertFalse(OfficialEpg.sources("VTV5 Tây Nam Bộ",date=day).isEmpty())
    }
    @Test fun vovFrequencySuffixesAndIdAliasesMatchWithoutConfusingNumbers() {
        val g=EpgGuide.Guide(mapOf("vov:1" to listOf("VOV1")),emptyMap())
        assertEquals("vov:1",g.channel("","VOV 1 - FM 100 MHz"))
        assertEquals("vov:1",g.channel("VOV1 - Thời sự","Tên tùy chỉnh"))
        assertFalse(RadioOfficialEpg.sources("VOV1 100 MHz",date=day).isEmpty())
        assertTrue(RadioOfficialEpg.sources("VOV12",date=day).isEmpty())
        assertTrue(RadioOfficialEpg.sources("VOV1plus",date=day).isEmpty())
    }
    @Test fun officialSchedulesBeyondTheOldLimitRemainAheadOfSharedFeeds() {
        val radio=RadioOfficialEpg.sources("VOH FM 99.9",date=day).single()
        val shared=(1..30).map {"https://example.com/$it.xml"}
        val urls=EpgLoadPolicy.prioritize(shared+radio+shared)
        assertEquals(radio,urls.first())
        assertEquals(31,urls.size)
    }
    @Test fun failedAndEmptySchedulesRetryInAMinuteInsteadOfHalfAnHour() {
        assertFalse(EpgLoadPolicy.shouldRetry(now,now-59_999,null))
        assertTrue(EpgLoadPolicy.shouldRetry(now,now-60_000,null))
        val g=EpgGuide.Guide(mapOf("x" to listOf("VTV1")),mapOf("x" to listOf(EpgGuide.Programme("x","Tin",now-60_000,now+60_000))))
        val saved=EpgRepository.Snapshot("https://example.com/epg.xml",g,now-60_000)
        assertFalse(EpgLoadPolicy.shouldRetry(now,now-60_000,saved))
        assertTrue(EpgLoadPolicy.shouldRetry(now,now-60_000,saved.copy(offline=true)))
        assertTrue(EpgLoadPolicy.shouldRetry(now,now+60_000,saved))
    }
    @Test fun vovAcceptsColonClocksAndEndAtMidnightWithoutInventingMissingSlots() {
        val html="""<input name="schedule-date" value="$day"><section class="page-broadcast-schedule"><table><tbody>
            <tr><td>08:00 — 09:00</td><td>Buổi sáng</td></tr>
            <tr><td>23h00-00h00</td><td>Cuối ngày</td></tr>
            </tbody></table></section>"""
        val g=RadioOfficialEpg.parseVov(html,3,day)
        assertEquals("Buổi sáng",g.current("","VOV3",now)?.title)
        assertEquals(EpgGuide.time("20261026000000 +0700"),g.schedule("","VOV3").last().stop)
        assertNull(g.current("","VOV3",now+3_600_000))
    }
}
