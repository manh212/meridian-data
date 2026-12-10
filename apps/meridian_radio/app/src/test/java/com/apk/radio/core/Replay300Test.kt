package com.apk.radio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class Replay300Test {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    @Test fun vovTrafficRowsCarryTheirRecording() {
        val guide = TrafficOfficialEpg.parse(fixture("vovgt-hn-20261207.html"), "hn", LocalDate.of(2026, 12, 7))
        val rows = guide.programmes.values.flatten()
        assertTrue(rows.size > 8)
        val withReplay = rows.filter { it.replay.isNotBlank() }
        assertTrue("rows with replay: ${withReplay.size}", withReplay.size >= 8)
        assertTrue(withReplay.all { it.replay.startsWith("https://nghelai.vovgiaothong.vn/") && it.replay.contains("_20261207_") })
        val morning = rows.first { it.title == "GIỜ CAO ĐIỂM SÁNG" }
        assertEquals("https://nghelai.vovgiaothong.vn/GCD_SANG1/vovgthn_4_20261207_063000_000.mp4", morning.replay)
    }

    @Test fun vovTrafficTriesBothFileNames() {
        assertEquals(listOf("https://nghelai.vovgiaothong.vn/A/vovgthn_6_20261207_091500.mp4", "https://nghelai.vovgiaothong.vn/A/vovgthn_6_20261207_091500_000.mp4"),
            Replay.vovTrafficVariants("https://nghelai.vovgiaothong.vn/A/vovgthn_6_20261207_091500.mp4"))
        assertEquals("https://nghelai.vovgiaothong.vn/A/x_000.mp4", Replay.vovTrafficVariants("https://nghelai.vovgiaothong.vn/A/x_000.mp4")[0])
        assertEquals("https://nghelai.vovgiaothong.vn/A/x.mp4", Replay.vovTrafficVariants("https://nghelai.vovgiaothong.vn/A/x_000.mp4")[1])
    }

    @Test fun vohScheduleLinksToProgrammePage() {
        val guide = RadioOfficialEpg.parseVoh(fixture("voh-999-schedule-20261207.html"), "999", LocalDate.of(2026, 12, 7))
        val rows = guide.programmes.values.flatten()
        assertTrue(rows.isNotEmpty())
        val night = rows.first { it.title.startsWith("Trò chuyện đêm khuya") }
        assertEquals("voh:/radio/tro-chuyen-dem-khuya-02220519000000014.html", night.replay)
    }

    @Test fun vohEpisodeIsMatchedByBroadcastTime() {
        val start = LocalDateTime.of(2026, 12, 4, 22, 0, 1).atZone(zone).toInstant().toEpochMilli()
        assertEquals("https://voh.com.vn/radio-episode-nuoi-con-chung-co-cuu-duoc-hon-nhan-nguoi-lanh-NjM5MzEwMzE2MDg4.html",
            Replay.vohEpisode(fixture("voh-tro-chuyen-dem-khuya.html"), start))
        val farAway = LocalDateTime.of(2026, 12, 4, 12, 0).atZone(zone).toInstant().toEpochMilli()
        assertNull(Replay.vohEpisode(fixture("voh-tro-chuyen-dem-khuya.html"), farAway))
        assertEquals("https://cms.voh.com.vn/vohdata/default/2026/11/23/tro-chuyen-dem-khuya-04122026-final_20261123115958.mp3",
            Replay.vohAudio(fixture("voh-episode.html")))
    }

    @Test fun replayIsOfferedOnlyAfterTheProgrammeEnds() {
        val p = EpgGuide.Programme("x", "A", 1_000, 2_000, "", "voh:/radio/a.html")
        assertFalse(Replay.available(p, 1_500))
        assertTrue(Replay.available(p, 2_000))
        assertFalse(Replay.available(p.copy(replay = ""), 5_000))
    }

    @Test fun replayLinkSurvivesTheScheduleCache() {
        val g = EpgGuide.Guide(mapOf("k" to listOf("VOH")), mapOf("k" to listOf(EpgGuide.Programme("k", "A", 1_000, 2_000, "", "voh:/radio/a.html"))))
        val back = EpgGuide.restoreCache(EpgGuide.cacheBytes(g))
        assertEquals("voh:/radio/a.html", back.programmes.getValue("k")[0].replay)
    }

    @Test fun scheduleNotesAboutSourcesAreHidden() {
        assertEquals("", EpgDialog.usefulDescription("Lịch VOH ngày 2026-12-07."))
        assertEquals("", EpgDialog.usefulDescription("Theo bảng lịch VOV Giao thông ngày 2026-12-07"))
        assertEquals("Phim truyện Việt Nam", EpgDialog.usefulDescription("Phim truyện Việt Nam"))
    }

    @Test fun namesAndGroupsAreTidy() {
        assertEquals("HTV7", ChannelCatalog.displayName("HTV7 - Báo và PTTH Thành Phố Hồ Chí Minh"))
        assertEquals("ON Vie Dramas", ChannelCatalog.displayName("ON Vie Dramas (1080i)"))
        assertEquals("Cinemax", ChannelCatalog.displayName("Cinemax Asia Vietnam (720p)"))
        assertEquals("ANTV HD", ChannelCatalog.displayName("An Ninh TV HD (1080p)"))
        assertEquals("VOV", ChannelCatalog.displayGroup("VOV Giao thông Hà Nội", "Radio VOV", true))
        assertEquals("VOH", ChannelCatalog.displayGroup("VOH FM 99.9Mhz", "Radio", true))
        assertEquals("Radio địa phương", ChannelCatalog.displayGroup("Hà Nội FM 90", "Radio", true))
        assertEquals("Radio quốc tế", ChannelCatalog.displayGroup("Heart FM UK", "Radio quốc tế", true))
        assertEquals("Thiếu nhi & giáo dục", ChannelCatalog.displayGroup("Cartoon Network", "Animation;Kids", false))
        assertEquals("Phim & giải trí", ChannelCatalog.displayGroup("AXN", "Movies;Series", false))
        assertEquals("VTV", ChannelCatalog.displayGroup("VTV6", "Thể thao", false))
    }
}
