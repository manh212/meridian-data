package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ChannelListPolicyTest {
    @Test fun customTopicsDoNotInheritDefaultGroupingOrExcludedBrands() {
        for((name,group) in listOf("VTV6" to "Giải bóng đá", "ON Football" to "Nguồn 3", "Sky Sport F1" to "Thể thao quốc tế", "Kênh 1" to "🔴 ⚽ 🏐 XÔI CHÈ TV"))
            assertEquals(group,ChannelListPolicy.custom(name,group,false).group)
        assertNull(ChannelListPolicy.classify("Kênh 1","🔴 ⚽ 🏐 XÔI CHÈ TV"))
    }
    @Test fun customVovRadioKeepsItsOwnTopicAndVovTvRemainsTelevision() {
        val radio=ChannelListPolicy.custom("VOV1","Radio của nguồn 2",false)
        assertTrue(radio.radio);assertEquals("Radio của nguồn 2",radio.group)
        assertFalse(ChannelListPolicy.custom("VOVTV","Kênh truyền hình",false).radio)
    }
    @Test fun requestedRelayGroupsAreExcludedWithEmojiAndCaseVariants() {
        for(g in listOf("🔴 ⚽ COLA TV","🔴 ⚽ GÀ VÀNG 33 SV2","🔴 ⚽ 🏐 GÀ VÀNG 24h","🔴 ⚽ 🏐 KHÁN ĐÀI Tv","🔴 ⚽ 🏐 XÔI CHÈ TV","xoi che tv sv2"))assertNull(ChannelListPolicy.classify("Kênh 1",g))
        assertNotNull(ChannelListPolicy.classify("VTVPrime 1","Sự Kiện VTVPrime"))
    }
    @Test fun eventProvidersRetainRecognizableSeparateGroups() {
        for(g in listOf("LIVE EVENTS 🔴", "Sự kiện trực tiếp", "LIVE EVENTS – Sự kiện trực tiếp"))
            assertEquals("LIVE EVENTS – Sự kiện trực tiếp", ChannelListPolicy.classify("Chương trình 1",g)!!.group)
        for(g in listOf("Sự Kiện FPT PLAY", "FPTPlay", "LIVE EVENTS FPT Play"))
            assertEquals("Sự kiện FPT Play", ChannelListPolicy.classify("Event 2",g)!!.group)
        assertEquals("Sự kiện VTVPrime", ChannelListPolicy.classify("VTVPrime 1","Sự Kiện VTVPrime")!!.group)
        assertEquals("Sự kiện TV360", ChannelListPolicy.classify("TV360+1","Sự Kiện TV360")!!.group)
    }
    @Test fun fptCdnAloneDoesNotMoveMoviesOutOfLiveEvents() {
        assertEquals("LIVE EVENTS – Sự kiện trực tiếp", ChannelListPolicy.classify("Phim 1","LIVE EVENTS 🔴","https://vodcdn.fptplay.net/movie/stream.mpd")!!.group)
    }
    @Test fun removedRelayNamesAreExcludedEvenInsideOtherGroups() {
        assertNull(ChannelListPolicy.classify("🔴 XÔI CHÈ TV SV3","Sự kiện trực tiếp"))
        assertNotNull(ChannelListPolicy.classify("FPT PLAY CHUỖI THỂ THAO - GIẢI TRÍ","Sự Kiện FPT PLAY"))
    }
    @Test fun tv360GenresBecomeOneEventGroup() {
        for((n,g) in listOf("360 Phim Việt" to "Giải Trí","360 C1 Châu Âu" to "Thể Thao","TV360+1" to "Sự Kiện TV360"))assertEquals("Sự kiện TV360",ChannelListPolicy.classify(n,g)!!.group)
    }
    @Test fun internationalTopicsShareOneGroupWithUsefulLabel() {
        for(g in listOf("Quốc Tế","⚽| Thể thao quốc tế","🇰🇷| Hàn Quốc","🇨🇳| Trung Quốc","Israel","KÊNH TIN TỨC","KÊNH ĐẶC SẮC"))assertEquals("Kênh quốc tế",ChannelListPolicy.classify("Một kênh",g)!!.group)
        assertEquals("Thể thao",ChannelListPolicy.classify("Sky Sport F1","THỂ THAO QUỐC TẾ")!!.topic)
    }
    @Test fun domesticBrandsAreNotMovedWithForeignGenreGroups() {
        assertEquals("SCTV",ChannelListPolicy.classify("SCTV2 - TodayTV HD","KÊNH GIẢI TRÍ")!!.group)
        assertEquals("HTV",ChannelListPolicy.classify("HTVC Phim","KÊNH HTVC - TPHCM")!!.group)
        assertEquals("VTVCab",ChannelListPolicy.classify("VTVCab 1 - ON Vie","KÊNH VTVcab")!!.group)
    }
    @Test fun knownGoodSportsGroupIsPreserved() {
        assertEquals("Thể thao",ChannelListPolicy.classify("ON Football HD","VTVcab")!!.group)
        assertEquals("Thể thao",ChannelListPolicy.classify("HTV Thể Thao","HTV")!!.group)
    }
    @Test fun vovMovesToRadioEvenWhenOldParserSaidTv() {
        for(n in listOf("VOV1","VOV4 MIỀN TRUNG","VOV ENGLISH 24/7","VOV Sonata")) {
            val d=ChannelListPolicy.classify(n,"KÊNH VOV")!!;assertTrue(d.radio);assertEquals("Radio VOV",d.group)
        }
    }
    @Test fun differentVovLanguagesAreNotMerged() {
        assertNotEquals(RadioStreams.stationId("VOV5 WORLD"),RadioStreams.stationId("VOV5 ENGLISH 24/7"))
        assertNotEquals(RadioStreams.stationId("VOV4 MIỀN TRUNG"),RadioStreams.stationId("VOV4 TÂY NGUYÊN"))
    }
    @Test fun brandedAndLocalQualityAliasesHaveSameIdentity() {
        assertEquals(ChannelListPolicy.identity("THVL1 HD | TH Vĩnh Long"),ChannelListPolicy.identity("THVL1 SD"))
        assertEquals(ChannelListPolicy.identity("THVL1 HD - Báo và PTTH Vĩnh Long"),ChannelListPolicy.identity("TH VĨNH LONG 1 HD"))
        assertEquals(ChannelListPolicy.identity("STV - Sơn La"),ChannelListPolicy.identity("SNews - TH Sơn La HD"))
        assertEquals(ChannelListPolicy.identity("HTVC Plus HD"),ChannelListPolicy.identity("HTVC+ HD"))
        assertEquals(ChannelListPolicy.identity("HTV 7 HD"),ChannelListPolicy.identity("HTV7"))
        assertEquals(ChannelListPolicy.identity("VTVCab 16 - ON Football HD"),ChannelListPolicy.identity("ON FOOTBALL"))
        assertEquals(ChannelListPolicy.identity("VTVCab 16 - ON Football HD"),ChannelListPolicy.identity("VTVCab 16 - ON Football"))
    }
    @Test fun differentRegionsAndChannelNumbersStaySeparate() {
        assertNotEquals(ChannelListPolicy.identity("VTV5 Tây Nguyên"),ChannelListPolicy.identity("VTV5 Tây Nam Bộ"))
        assertNotEquals(ChannelListPolicy.identity("TV360+1"),ChannelListPolicy.identity("TV360+2"))
        assertNotEquals(ChannelListPolicy.identity("THVL1"),ChannelListPolicy.identity("THVL2"))
        assertNotEquals(ChannelListPolicy.identity("KTV HD - TH Khánh Hòa"),ChannelListPolicy.identity("KTV1 HD - TH Khánh Hòa"))
        assertNotEquals(ChannelListPolicy.identity("TTV - TH Thanh Hóa"),ChannelListPolicy.identity("TTV - TH Tuyên Quang"))
        assertNotEquals(ChannelListPolicy.identity("LTV - Lai Châu"),ChannelListPolicy.identity("LTV1 - Lâm Đồng"))
    }
    @Test fun unicodeChannelNamesAndTopicLabelsRemainDistinct() {
        assertNotEquals(ChannelListPolicy.identity("Матч! Планета"),ChannelListPolicy.identity("Матч! Страна"))
        assertEquals(ChannelListPolicy.identity("Sky Sport F1"),ChannelListPolicy.identity("Sky Sport F1 — Quốc tế: Thể thao"))
    }
    @Test fun localGroupVariantsAreCollapsed() {
        assertEquals("Địa phương",ChannelListPolicy.classify("Đài tỉnh","KÊNH TRONG NƯỚC & ĐỊA PHƯƠNG")!!.group)
        assertEquals("Địa phương",ChannelListPolicy.classify("Đài tỉnh","Miền Bắc")!!.group)
    }
    @Test fun foreignRadioDoesNotBecomeTelevision() {
        val d=ChannelListPolicy.classify("BBC Radio","KÊNH RADIO NƯỚC NGOÀI")!!
        assertTrue(d.radio);assertEquals("Radio quốc tế",d.group)
    }
    @Test fun auditPublicGroupSnapshotWhenProvided() {
        val path=System.getenv("CHANNEL_GROUP_AUDIT");assumeTrue(!path.isNullOrBlank() && File(path!!).isFile)
        val rows=JSONArray(File(path!!).readText());val groups=linkedMapOf<String,MutableSet<String>>()
        val before=mutableSetOf<String>();var removed=0;var vov=0
        for(i in 0 until rows.length()) {
            val r=rows.getJSONObject(i);val n=r.getString("name");val g=r.getString("group")
            val radio=r.optBoolean("radio");if(!radio)before.add(g)
            val d=ChannelListPolicy.classify(n,g,"",radio)
            if(d==null){removed++;continue}
            if(d.radio){if(d.group=="Radio VOV")vov++;continue}
            groups.getOrPut(d.group){linkedSetOf()}.add(ChannelListPolicy.identity(n))
        }
        assertFalse(groups.keys.any { it.contains("VOV") || it.contains("COLA") || it.contains("GÀ VÀNG") || it.contains("XÔI CHÈ") })
        val result=JSONObject().put("before_tv_groups",before.size).put("after_tv_groups",groups.size)
            .put("removed_rows",removed).put("vov_radio_rows",vov).put("tv_groups",JSONObject(groups.mapValues { it.value.size }))
        File(File(path).parentFile,"group-preview.json").writeText(result.toString(2))
    }
}
