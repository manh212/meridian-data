package com.apk.radio.core
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
class RadioEpg518Test {
 private val date=LocalDate.of(2026,10,25)
 @Test fun radioMappingIsSpecificAndChangesDates() {
  assertTrue(OfficialEpg.sources("VOV1 - Thời sự",date=date).single().contains("vov1.vov.vn"))
  assertTrue(OfficialEpg.sources("VOV12",date=date).isEmpty())
  val url=OfficialEpg.sources("VOH 99.9 MHz",date=date).single()
  assertTrue(OfficialEpg.forDate(url,date.minusDays(1)).endsWith("broardCastDate=2026-10-24"))
  assertTrue(OfficialEpg.supports(url));assertFalse(OfficialEpg.supports(url.replace("voh.com.vn","fake.example")))
 }
 @Test fun vovTableUsesVerifiedDateAndCorrectMidnight() {
  val body="""<input name="schedule-date" value="$date"><section class="page-broadcast-schedule"><table><tbody><tr><td>23h00-24h00</td><td>Đêm nhạc</td></tr></tbody></table></section>"""
  val guide=RadioOfficialEpg.parseVov(body,3,date)
  assertEquals(1,guide.schedule("","VOV3 - Âm nhạc").size)
  assertEquals(EpgGuide.time("20261026000000 +0700"),guide.schedule("","VOV3").single().stop)
  assertTrue(RadioOfficialEpg.parseVov(body,3,date.plusDays(1)).programmes.isEmpty())
 }
 @Test fun vovHomeDoesNotInventHistoricalOrFutureSchedules() {
  val tomorrow=OfficialEpg.day().plusDays(1)
  val url=RadioOfficialEpg.sources("VOV2",date=tomorrow).single()
  val g=RadioOfficialEpg.fetch(url){error("Must not request today's homepage for another day")}
  assertTrue(g.programmes.isEmpty())
 }
 @Test fun vohRejectsWrongDateAndLabelsUnpublishedContent() {
  val body="""<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"chanelActive":{"title":"VOH FM 99.9 MHz","radioScheduleList":[{"broadcastDate":"2026-10-25T00:00:00","broadcastFrom":"2026-10-25T09:00:00","broadcastTo":"2026-10-25T10:00:00","categoryTitle":"Âm nhạc","radioTitle":""}]}}}}}</script>"""
  val g=RadioOfficialEpg.parseVoh(body,"999",date)
  assertTrue(g.schedule("","VOH 99.9 MHz").single().title.contains("chưa công bố"))
  assertTrue(RadioOfficialEpg.parseVoh(body,"999",date.minusDays(1)).programmes.values.flatten().isEmpty())
  assertTrue(runCatching {RadioOfficialEpg.parseVoh(body,"610",date)}.isFailure)
 }
}
