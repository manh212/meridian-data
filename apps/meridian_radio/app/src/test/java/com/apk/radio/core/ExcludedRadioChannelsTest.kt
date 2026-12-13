package com.apk.radio.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class ExcludedRadioChannelsTest {
    private val names = listOf(
        "Bolsa Radio VN",
        "KALI SAIGON",
        "KC Radio Asia 80s & 90s",
        "Little Saigon Radio",
        "Quran in Vietnamese",
        "RFI Tiếng Việt",
        "REPLAY NEWS - Tiếng Việt Radio tin tức mỗi 5 phút",
        "RVA Vietnamese",
        "Saigon Houston AM900",
        "Viet Washington DC",
        "VIET RADIO 1560",
        "Vietnamese National People"
    )
    private val retained = listOf("VOV1", "VOH FM 99.9 MHz", "Radio Nhạc Vàng Xưa",
        "Saigon Radio", "RFI English", "Viet Radio 1600", "Vietnamese Music Radio")

    @Test fun onlyRequestedRadioIdentitiesAreExcluded() {
        names.forEach { name ->
            assertTrue(name, ExcludedRadioChannels.contains(name, true))
            assertTrue(name, ExcludedRadioChannels.contains(name.uppercase(Locale.ROOT), true))
            assertTrue(name, ExcludedRadioChannels.contains("  " + name + " (Server 2)", true))
            assertTrue(name, ExcludedRadioChannels.contains(SearchText.normalize(name), true))
            assertFalse(name, ExcludedRadioChannels.contains(name, false))
        }
        assertTrue(ExcludedRadioChannels.contains("Saigon Houston AM 900", true))
        assertTrue(ExcludedRadioChannels.contains("VietRadio1560", true))
        retained.forEach { assertFalse(it, ExcludedRadioChannels.contains(it, true)) }
    }

    @Test fun cachedAndRefreshedDirectoryEntriesCannotRestoreExcludedChannels() {
        val rows = JSONArray()
        (names + retained).forEachIndexed { i, name ->
            rows.put(JSONObject().put("name", name).put("url_resolved", "https://example.org/radio/" + i + ".mp3"))
        }
        val directory = ChannelCatalog.radioBrowser(rows.toString(), emptyList())
        assertEquals(retained, directory.map { it.name })
        val playlist = "#EXTM3U\n" + (names + retained).mapIndexed { i, name ->
            "#EXTINF:-1 group-title=\"Radio\"," + name + "\nhttps://example.org/other/" + i + ".mp3\n"
        }.joinToString("")
        val entries = ChannelCatalog.parse(playlist, "https://example.org/catalog.m3u", ChannelCatalog.MAIN)
        val merged = ChannelCatalog.build(listOf(directory, entries))
        assertEquals(retained.map { ChannelCatalog.key(it, true) }.toSet(), merged.map { it.key }.toSet())
    }

    @Test fun importedUserSourcesCannotRestoreRemovedRadioChannels() {
        val user = (names + retained).mapIndexed { i, name -> name to "https://example.org/user/" + i + ".mp3" }
        val channels = ChannelCatalog.withUser(emptyList(), user, true, "custom")
        assertEquals(retained, channels.map { it.name })
        val tv = ChannelCatalog.withUser(emptyList(), user, false, "custom")
        assertEquals(user.size, tv.size)
    }
}
