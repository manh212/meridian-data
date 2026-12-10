package com.apk.radio.core
import org.junit.Assert.*
import org.junit.Test
class RadioDirectoryTest {
    @Test fun sortedListClassifiesEachRowOnceAndMatchesLegacyOrder() {
        data class Row(val name: String,val url: String,val group: String)
        val rows=listOf(Row("BBC Radio","https://example.org/bbc","Quốc tế"),Row("Huế FM","https://example.org/hue","Địa phương"),Row("VOV1","https://vov.vn/live","Radio"),Row("An Giang FM","https://example.org/ag","Radio"))
        val order=RadioDirectory.ordering()
        val expected=rows.sortedWith(Comparator { a,b -> order(a.name,a.url,a.group,b.name,b.url,b.group) })
        var names=0;var urls=0;var groups=0
        val actual=RadioDirectory.sorted(rows,{names++;it.name},{urls++;it.url},{groups++;it.group})
        assertEquals(expected,actual)
        assertEquals(rows.size,names);assertEquals(rows.size,urls);assertEquals(rows.size,groups)
    }

    @Test fun all34ProvincesHaveUniqueCurrentNamesAndOldAliases() {
        assertEquals(34,RadioDirectory.provinces.size)
        assertEquals(34,RadioDirectory.provinces.map { it.name }.distinct().size)
        for (p in RadioDirectory.provinces) assertEquals(p.name,RadioDirectory.province(p.name))
        assertEquals("Lâm Đồng",RadioDirectory.province("Đắk Nông Radio"))
        assertEquals("TP. Hồ Chí Minh",RadioDirectory.province("VOH FM 99.9 MHz"))
    }
    @Test fun domesticStationsStayAboveForeignStationsAndKeepVietnameseAlphabeticalOrder() {
        val names=listOf("SomaFM Groove Salad","VOV1","An Giang FM 99.4 MHz","Capital Radio UK","Đồng Nai","Radio Paradise","Hải Phòng FM 93.7 MHz")
        val order=RadioDirectory.ordering()
        val sorted=names.sortedWith(Comparator { a,b -> order(a,"","",b,"","") })
        assertEquals(listOf("An Giang FM 99.4 MHz","Đồng Nai","Hải Phòng FM 93.7 MHz","VOV1","Capital Radio UK","Radio Paradise","SomaFM Groove Salad"),sorted)
    }
    @Test fun domesticZenoStreamsAndEnglishVovStayDomestic() {
        assertTrue(RadioDirectory.isDomestic("Radio Nhạc Vàng Xưa","https://stream.zeno.fm/abc"))
        assertTrue(RadioDirectory.isDomestic("VOV5 English"))
        assertTrue(RadioDirectory.isDomestic("Radio DJ","https://stream.zeno.fm/ehbutdfccm0uv"))
        assertFalse(RadioDirectory.isDomestic("BBC Tiếng Việt"))
        assertFalse(RadioDirectory.isDomestic("Heart FM UK"))
    }
    @Test fun backupLabelsMergeButDifferentFrequenciesAndNumberedChannelsDoNot() {
        assertEquals(RadioStreams.stationId("VOV1 – Thời sự"),RadioStreams.stationId("VOV 1 (Server 2)"))
        assertEquals(RadioStreams.stationId("An Giang FM 99,4Mhz"),RadioStreams.stationId("An Giang FM 99.4 MHz [server 2]"))
        assertNotEquals(RadioStreams.stationId("Cần Thơ Radio 1"),RadioStreams.stationId("Cần Thơ Radio 2"))
        assertNotEquals(RadioStreams.stationId("Khánh Hòa FM 106.5"),RadioStreams.stationId("Khánh Hòa FM 95"))
        assertNotEquals(RadioStreams.stationId("VOV4 Tây Nguyên"),RadioStreams.stationId("VOV4 Tây Bắc"))
    }
}
