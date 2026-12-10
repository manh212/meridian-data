package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class CableLiveFixture520Test {
    @Test fun broadcasterMetadataAndProgrammesResolveVerifiedOnBrands() {
        val data=JSONObject(javaClass.getResource("/cable-brands-20261025.json")!!.readText())
        val ids=listOf("vtvcab2","vtvcab5","vtvcab23")
        val g=OfficialEpg.parseVtv(data.getJSONObject("body").toString(),data.getJSONObject("details").toString(),ids)
        for(name in listOf("ON Phim Việt","ON E Channel","ON Golf")) {
            val p=g.schedule("","$name HD").single()
            assertEquals(p,g.current("",name,p.start+1))
            assertTrue(OfficialEpg.sources(name).isNotEmpty())
        }
    }
}
