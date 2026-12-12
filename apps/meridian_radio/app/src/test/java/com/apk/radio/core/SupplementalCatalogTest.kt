package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test

class SupplementalCatalogTest {
    private val rows = SupplementalCatalog.rows
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()
    private val combined by lazy {
        ChannelCatalog.build(listOf(
            ChannelCatalog.official(),
            ChannelCatalog.parse(fixture("catalog-main.m3u"), UrlVault.iptvUrl, ChannelCatalog.MAIN),
            ChannelCatalog.parse(fixture("catalog-iptvorg.m3u"), UrlVault.tvBackupUrl, ChannelCatalog.IPTV_ORG),
            ChannelCatalog.supplemental()
        ))
    }

    @Test fun allSourceIdsArePresentAndUnique() {
        assertEquals(250, rows.size)
        assertEquals(50, rows.count { it.radio })
        assertEquals(200, rows.count { !it.radio })
        assertEquals(rows.size, rows.map { it.id }.distinct().size)
        var hash = 2166136261L
        for (ch in rows.map { it.id }.sorted().joinToString("\n")) {
            hash = ((hash xor ch.code.toLong()) * 16777619L) and 0xffffffffL
        }
        assertEquals(2588743493L, hash)
        val collisions = rows.groupBy { it.key }.filterValues { it.size > 1 }
        assertTrue("Identity collisions: $collisions", collisions.isEmpty())
        rows.forEach {
            assertEquals("Identity of ${it.id}", it.id,
                SupplementalCatalog.match(it.name, it.epgId, it.radio)?.id)
        }
    }

    @Test fun mergedCatalogRetainsEverySupplementalChannelExactlyOnce() {
        val byKey = combined.groupBy { it.key }
        assertEquals(combined.size, byKey.size)
        rows.forEach { row ->
            val matching = byKey[row.key].orEmpty()
            assertEquals("Channel ${row.id}", 1, matching.size)
            assertEquals(row.radio, matching.single().radio)
            assertEquals("Group of ${row.id}", row.group, matching.single().group)
        }
        assertTrue(combined.flatMap { it.sources }.all { it.url.isNotBlank() })
        assertTrue(combined.any { it.sources.isEmpty() })
        val vov1 = byKey[ChannelCatalog.key("VOV1", true)]!!.single()
        assertEquals(ChannelCatalog.OFFICIAL, vov1.sources.first().server)
        println("Catalog audit: total=${combined.size}, supplemental=${rows.size}, supplementalWithoutSource=${rows.count { byKey[it.key]!!.single().sources.isEmpty() }}")
    }

    @Test fun aliasesMergeButDifferentStationsRemainSeparate() {
        fun tv(name: String) = ChannelCatalog.key(name, false)
        fun radio(name: String) = ChannelCatalog.key(name, true)
        assertEquals(tv("HanoiTV1"), tv("Hà Nội 1 HD"))
        assertEquals(tv("VTV10"), tv("VTV Cần Thơ"))
        assertEquals(tv("VTVcab 13 - ON Homeshopping"), tv("ON Home Shopping"))
        assertEquals(tv("BBC CBeebies"), tv("CBeebies"))
        assertEquals(tv("CNA"), tv("Channel News Asia"))
        assertNotEquals(tv("TTV Thanh Hóa"), tv("TTV Tuyên Quang"))
        assertNotEquals(tv("NTV Nghệ An"), tv("NBTV Ninh Bình"))
        assertNotEquals(tv("THVL Phim"), tv("THVL Giải Trí"))
        assertNotEquals(tv("TV360+ 1"), tv("TV360+ 2"))
        assertNotEquals(tv("SCTV4"), tv("SCTV 4K"))
        assertNotEquals(radio("Hà Nội FM 90"), radio("Hà Nội FM 96"))
        assertNotEquals(radio("VOV5"), radio("VOV5 English 24/7"))
        assertNotEquals(radio("VOV5"), radio("VOV5 Français"))
        assertNotEquals(radio("VOV4"), radio("VOV4 Tây Nguyên"))
        assertNotEquals(radio("VOV Giao thông Duyên Hải"), radio("VOV Giao thông Hà Nội"))
        assertNotEquals(radio("An Giang FM 99.4 MHz"), radio("An Giang FM 93.1 MHz"))
    }

    @Test fun sportsAliasesMergeIntoTheCorrectChannels() {
        val names = mapOf("SSport" to "SCTV17", "S Sport 1 HD" to "SCTV22", "S_Sport2" to "SCTV15",
            "VTVcab16" to "ON Football", "VTVcab18" to "ON Sports News")
        val entries = names.keys.mapIndexed { i, name ->
            ChannelCatalog.Entry(name, "https://example.org/sports/$i.m3u8", false, "Thể thao", ChannelCatalog.MAIN)
        }
        val catalog = ChannelCatalog.build(listOf(entries, ChannelCatalog.supplemental()))
        names.entries.forEachIndexed { i, (alias, name) ->
            val key = ChannelCatalog.key(name, false)
            assertEquals(key, ChannelCatalog.key(alias, false))
            val channel = catalog.single { it.key == key }
            assertEquals("Thể thao", channel.group)
            assertTrue(channel.sources.any { it.url == "https://example.org/sports/$i.m3u8" })
            assertTrue(ChannelCatalog.matchesQuery(channel, alias))
            assertNull(SportsTvCatalog.officialWatchPage(channel))
        }
        assertEquals(5, names.values.map { ChannelCatalog.key(it, false) }.distinct().size)
    }

    @Test fun protectedSportsChannelsRetainOfficialWatchOptionsWithoutFakePlayableSources() {
        val names = listOf("SCTV15", "SCTV17", "SCTV22", "ON Football", "ON Sports News")
        val entries = names.mapIndexed { i, name ->
            ChannelCatalog.Entry(name, "https://example.org/protected/$i.mpd", false, "Thể thao",
                ChannelCatalog.MAIN, requiresDrm = true)
        }
        val catalog = ChannelCatalog.build(listOf(entries, ChannelCatalog.supplemental()))
        val pages = names.map { name ->
            val channel = catalog.single { it.key == ChannelCatalog.key(name, false) }
            assertTrue(channel.sources.isEmpty())
            val page = SportsTvCatalog.officialWatchPage(channel)
            assertNotNull(page)
            assertTrue(page!!.startsWith("https://tv.onsports.vn/channel?") || page == "https://sctvonline.vn/")
            assertNull(SportsTvCatalog.officialWatchPage(ChannelCatalog.Channel(channel.key, channel.name, false,
                channel.group, emptyList(), origin = "custom")))
            page
        }
        assertEquals(5, pages.distinct().size)
        assertNull(SportsTvCatalog.officialWatchPage(catalog.single { it.key == ChannelCatalog.key("VTV1", false) }))
    }

    @Test fun unavailableChannelsDoNotShareEmptySourcesAndWrongFeedsAreExcluded() {
        val entries = listOf(
            ChannelCatalog.Entry("VOV Giao thông Duyên Hải", "https://example.org/gthn/live.m3u8", true, "VOV", ChannelCatalog.MAIN),
            ChannelCatalog.Entry("CGTN Documentary", "https://example.org/encgtn_0.m3u8", false, "Quốc tế", ChannelCatalog.MAIN)
        )
        val catalog = ChannelCatalog.build(listOf(entries, ChannelCatalog.supplemental()))
        val duyenHai = catalog.single { it.key == ChannelCatalog.key("VOV Giao thông Duyên Hải", true) }
        assertTrue(duyenHai.sources.none { it.url.contains("/gthn/") })
        val documentary = catalog.single { it.key == ChannelCatalog.key("CGTN Documentary", false) }
        assertTrue(documentary.sources.none { it.url.contains("encgtn_0") })
        val empty = catalog.filter { it.sources.isEmpty() }
        assertTrue(empty.size > 1)
        assertEquals(empty.size, empty.map { it.key }.distinct().size)
    }
}
