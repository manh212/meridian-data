package com.apk.radio.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URLEncoder

class LicensedSportsCatalogTest {
    private val ids = listOf("sctv15", "sctv17", "sctv22", "onfootball", "onsportsnews")
    private val catalog = ChannelCatalog.build(listOf(ChannelCatalog.supplemental()))
    private fun key(id: String) = ChannelCatalog.key(SportsTvCatalog.channels.single { it.id == id }.name, false)
    private fun source(id: String, n: Int) = JSONObject()
        .put("provider", "direct").put("url", "https://example.org/" + id + "/" + n + ".mpd")
    private fun body(ids: List<String> = this.ids): String {
        val rows = JSONArray()
        ids.forEach { id ->
            rows.put(JSONObject().put("id", id).put("urls", JSONArray().put(source(id, 0)).put(source(id, 1))))
        }
        return JSONObject().put("channels", rows).toString()
    }

    @Test fun bundledSourceWorksWithoutImportAndKeepsOriginalSnapshot() {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(BundledSportsCatalog.snapshot.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("216e47fc579278a5e749fa2fbb14479539e4ac9a7fef7eb1fa07aaf567b7c0d0", hash)
        val config = LicensedSportsCatalog.validatedCatalog(BundledSportsCatalog.body)!!
        val merged = LicensedSportsCatalog.attach(catalog, config)
        assertEquals(catalog.map { it.key }, merged.map { it.key })
        val manifests = mutableSetOf<String>()
        ids.forEach { id ->
            val channel = merged.single { it.key == key(id) }
            val sources = channel.sources.filter { LicensedSportsCatalog.isReference(it.resolveId) }
            assertEquals(if (id in listOf("onfootball", "onsportsnews")) 2 else 1, sources.size)
            val original = SportsTvCatalog.parseSources(BundledSportsCatalog.snapshot, id).single()
            sources.forEachIndexed { index, source ->
                val resolved = LicensedSportsCatalog.resolve(config, source.resolveId, channel.key)!!
                assertTrue(resolved.url.endsWith(".mpd"))
                assertTrue(resolved.clearKeys.isNotEmpty())
                if (index == 0) {
                    assertTrue(original.url == resolved.url)
                    assertTrue(original.clearKeys == resolved.clearKeys)
                }
                manifests.add(resolved.url)
                assertTrue(LicensedSportsCatalog.licenseResponse(resolved.clearKeys).isNotEmpty())
            }
        }
        assertEquals(6, manifests.size)
    }

    @Test fun importRequiresAllFiveAndRejectsDuplicateOrInvalidRows() {
        assertNotNull(LicensedSportsCatalog.validatedCatalog(body()))
        assertNull(LicensedSportsCatalog.validatedCatalog(body(ids.dropLast(1))))
        assertNull(LicensedSportsCatalog.validatedCatalog(body(ids + ids.first())))
        assertNull(LicensedSportsCatalog.validatedCatalog("{\"channels\":[]}"))
        assertNull(LicensedSportsCatalog.validatedCatalog("not json"))
    }

    @Test fun attachesEverySourceToExactlyTheRightExistingChannel() {
        val config = LicensedSportsCatalog.validatedCatalog(body())!!
        val merged = LicensedSportsCatalog.attach(catalog, config)
        assertEquals(catalog.map { it.key }, merged.map { it.key })
        for (id in ids) {
            val channel = merged.single { it.key == key(id) }
            val references = channel.sources.filter { LicensedSportsCatalog.isReference(it.resolveId) }
            assertEquals(2, references.size)
            references.forEachIndexed { index, reference ->
                assertEquals(reference.resolveId, reference.url)
                assertTrue(reference.headers.isEmpty())
                assertEquals("https://example.org/" + id + "/" + index + ".mpd",
                    LicensedSportsCatalog.resolve(config, reference.resolveId, channel.key)?.url)
                assertNull(LicensedSportsCatalog.resolve(config, reference.resolveId, "wrong-channel"))
            }
        }
        assertEquals(10, merged.flatMap { it.sources }.count { LicensedSportsCatalog.isReference(it.resolveId) })
        assertEquals(10, LicensedSportsCatalog.attach(merged, config).flatMap { it.sources }
            .count { LicensedSportsCatalog.isReference(it.resolveId) })
        assertTrue(LicensedSportsCatalog.attach(merged, "").flatMap { it.sources }
            .none { LicensedSportsCatalog.isReference(it.resolveId) })
    }

    @Test fun syntheticLicensedSourceProducesTemporaryClearKeyResponse() {
        val kid = "00".repeat(16)
        val secret = "11".repeat(16)
        val row = JSONObject().put("id", "sctv15").put("urls", JSONArray().put(
            JSONObject().put("provider", "webview").put("url",
                "https://freem3u.xyz/shaka.html?videoUrl=" +
                    URLEncoder.encode("https://example.org/authorized.mpd", "UTF-8") +
                    "&keys=" + kid + ":" + secret)))
        val rows = JSONObject(body()).getJSONArray("channels")
        rows.put(0, row)
        val config = LicensedSportsCatalog.validatedCatalog(JSONObject().put("channels", rows).toString())!!
        val channel = LicensedSportsCatalog.attach(catalog, config).single { it.key == key("sctv15") }
        val source = channel.sources.single { LicensedSportsCatalog.isReference(it.resolveId) }
        assertFalse(source.toString().contains(secret))
        assertFalse(source.url.contains(secret))
        val resolved = LicensedSportsCatalog.resolve(config, source.resolveId, channel.key)!!
        val license = JSONObject(String(LicensedSportsCatalog.licenseResponse(resolved.clearKeys), Charsets.UTF_8))
        assertEquals("temporary", license.getString("type"))
        val entry = license.getJSONArray("keys").getJSONObject(0)
        assertEquals("oct", entry.getString("kty"))
        assertEquals("AAAAAAAAAAAAAAAAAAAAAA", entry.getString("kid"))
        assertEquals(16, java.util.Base64.getUrlDecoder().decode(entry.getString("k")).size)
        assertFalse(resolved.toString().contains(secret))
    }
}
