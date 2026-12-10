package com.apk.radio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelCatalogTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()
    private val main by lazy { ChannelCatalog.parse(fixture("catalog-main.m3u"), UrlVault.iptvUrl, ChannelCatalog.MAIN) }
    private val iptvOrg by lazy { ChannelCatalog.parse(fixture("catalog-iptvorg.m3u"), UrlVault.tvBackupUrl, ChannelCatalog.IPTV_ORG) }
    private val built by lazy { ChannelCatalog.build(listOf(ChannelCatalog.official(), main, iptvOrg)) }
    private fun find(name: String, radio: Boolean) = built.firstOrNull { it.key == ChannelCatalog.key(name, radio) }

    @Test fun parsesBothPlaylistsAndMarksProtectedStreams() {
        assertTrue("main list entries: ${main.size}", main.size > 300)
        assertTrue("iptv-org entries: ${iptvOrg.size}", iptvOrg.size > 80)
        assertTrue("DRM entries found", main.any { it.requiresDrm })
    }

    @Test fun protectedStreamsAreLeftOut() {
        val drmUrls = main.filter { it.requiresDrm }.map { it.url }.toSet()
        val playable = main.filter { !it.requiresDrm }.map { it.url }.toSet()
        val leaked = built.flatMap { it.sources }.map { it.url }.filter { it in drmUrls && it !in playable }
        assertTrue("DRM sources leaked: $leaked", leaked.isEmpty())
    }

    @Test fun vov1IsOneChannelWithBackupSourcesInOrder() {
        val vov1 = find("VOV1", true)
        assertNotNull(vov1)
        vov1!!
        assertEquals(1, built.count { it.key == vov1.key })
        assertTrue("VOV1 sources: ${vov1.sources}", vov1.sources.size >= 2)
        assertEquals(ChannelCatalog.OFFICIAL, vov1.sources[0].server)
        assertTrue(vov1.sources.any { it.server.startsWith(ChannelCatalog.MAIN) })
        assertEquals(vov1.sources.size, vov1.sources.map { it.url }.distinct().size)
        assertTrue(vov1.radio)
    }

    @Test fun vtv1MergesMainListAndIptvOrg() {
        val vtv1 = find("VTV1", false)
        assertNotNull(vtv1)
        vtv1!!
        assertFalse(vtv1.radio)
        assertTrue("VTV1 sources: ${vtv1.sources}", vtv1.sources.size >= 2)
        assertTrue(vtv1.sources.any { it.server == ChannelCatalog.IPTV_ORG })
        assertEquals("VTV", vtv1.group)
        // "VTV1 HD (720p)" from iptv-org must not become a second VTV1
        assertEquals(1, built.count { it.name.startsWith("VTV1") && !it.name.startsWith("VTV10") && !it.radio })
    }

    @Test fun keysAreUniqueAndEveryChannelHasASource() {
        assertEquals(built.size, built.map { it.key }.distinct().size)
        assertTrue(built.all { it.sources.isNotEmpty() })
        assertTrue(built.any { it.radio } && built.any { !it.radio })
    }

    @Test fun tvGroupsComeInBroadcasterOrder() {
        val groups = ChannelCatalog.groups(built.filter { !it.radio })
        assertEquals("VTV", groups.first())
        assertTrue(groups.indexOf("VTV") < groups.indexOf("HTV").let { if (it < 0) Int.MAX_VALUE else it })
        val radioGroups = ChannelCatalog.groups(built.filter { it.radio })
        assertEquals("VOV", radioGroups.first())
    }

    @Test fun userChannelWithSameNameBecomesExtraSource() {
        val tv = built.filter { !it.radio }
        val before = tv.first { it.key == ChannelCatalog.key("VTV1", false) }
        val merged = ChannelCatalog.withUser(tv, listOf(Pair("VTV1", "https://example.com/my-vtv1.m3u8"), Pair("Kênh nhà tôi", "https://example.com/home.m3u8")), false, "custom")
        val after = merged.first { it.key == before.key }
        assertEquals(before.sources.size + 1, after.sources.size)
        assertEquals("https://example.com/my-vtv1.m3u8", after.sources.last().url)
        assertEquals(ChannelCatalog.USER, after.sources.last().server)
        val own = merged.first { it.name == "Kênh nhà tôi" }
        assertEquals("custom", own.origin)
        assertEquals(tv.size + 1, merged.size)
    }

    @Test fun preferredSourceMovesFirstAndKeepsTheRest() {
        val vov1 = find("VOV1", true)!!
        val last = vov1.sources.last().url
        val ordered = ChannelCatalog.preferFirst(vov1.sources, last)
        assertEquals(last, ordered[0].url)
        assertEquals(vov1.sources.map { it.url }.toSet(), ordered.map { it.url }.toSet())
        assertEquals(vov1.sources.map { it.url }, ChannelCatalog.preferFirst(vov1.sources, "https://not-there").map { it.url })
    }

    @Test fun radioBrowserSkipsHiddenAndJoinsKnownStations() {
        val json = """[{"name":"VOV1 - Radio","url_resolved":"https://example.org/vov1.mp3"},
            {"name":"Đài ẩn","url_resolved":"https://example.org/hidden.mp3"},
            {"name":"","url_resolved":"https://example.org/noname.mp3"}]"""
        val entries = ChannelCatalog.radioBrowser(json, setOf("https://example.org/hidden.mp3"))
        assertEquals(1, entries.size)
        val all = ChannelCatalog.build(listOf(ChannelCatalog.official(), entries))
        val vov1 = all.first { it.key == ChannelCatalog.key("VOV1", true) }
        assertTrue("Radio Browser copy of VOV1 is a backup: ${vov1.sources}", vov1.sources.any { it.server == ChannelCatalog.BROWSER })
        assertEquals(ChannelCatalog.OFFICIAL, vov1.sources[0].server)
    }

    @Test fun cloudflarePageGivesNoChannels() {
        val page = "<!DOCTYPE html><html><head><title>Just a moment...</title></head><body>Checking your browser</body></html>"
        assertTrue(ChannelCatalog.parse(page, UrlVault.serverTwoIptvUrl, ChannelCatalog.SERVER2).isEmpty())
    }

    @Test fun headersFromPlaylistAreKept() {
        val m3u = "#EXTM3U\n#EXTINF:-1 group-title=\"VTV\",VTV3\n#EXTVLCOPT:http-referrer=https://example.com/\n#EXTVLCOPT:http-user-agent=TestAgent\nhttps://example.com/vtv3.m3u8\n"
        val e = ChannelCatalog.parse(m3u, "https://example.com/list", ChannelCatalog.MAIN).single()
        assertEquals("https://example.com/", e.headers["Referer"])
        assertEquals("TestAgent", e.headers["User-Agent"])
        val c = ChannelCatalog.build(listOf(listOf(e))).single()
        assertEquals("https://example.com/", c.sources[0].headers["Referer"])
    }
}
