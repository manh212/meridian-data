package com.apk.radio.core

import org.jsoup.Jsoup
import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Only the broadcaster's visible, date-verified table is used, never inferred airtimes. */
object TrafficOfficialEpg {
    private val names=mapOf("hn" to "VOV Giao thông Hà Nội","hcm" to "VOV Giao thông Hồ Chí Minh","mk" to "VOV Mê Công (Mekong)")
    private val format=DateTimeFormatter.ofPattern("yyyy/MM/dd")
    private fun code(name: String): String? {
        val n=EpgGuide.normalized(name)
        if(!n.startsWith("vov"))return null
        if(n.contains("mekong") || n.contains("mecong"))return "mk"
        if(!n.contains("giaothong") && !n.startsWith("vovgt"))return null
        return when {n.contains("hanoi") || n.endsWith("hn")->"hn";n.contains("hochiminh") || n.contains("hcm")->"hcm";else->null}
    }
    fun canonicalName(name: String)=code(name)?.let {names[it]}
    fun supports(url: String)=runCatching {val u=URI(url);u.scheme=="https" && u.host=="vovgiaothong.vn" && u.userInfo==null && u.port in setOf(-1,443) && names.keys.any {u.path=="/lich-phat-song-$it/"}}.getOrDefault(false)
    fun sources(name: String,id: String,date: LocalDate): List<String> {
        val c=code(name) ?: code(id) ?: return emptyList()
        if(c!="hn")return emptyList() // Other regions await verification of their current payloads.
        return listOf("https://vovgiaothong.vn/lich-phat-song-$c/?selected=${format.format(date)}")
    }
    fun forDate(url: String,date: LocalDate)="https://vovgiaothong.vn${URI(url).path}?selected=${format.format(date)}"
    fun fetch(url: String,get: (String)->ByteArray): EpgGuide.Guide {
        require(supports(url))
        val date=LocalDate.parse(URI(url).query.substringAfter("selected="),format)
        val c=names.keys.single {URI(url).path=="/lich-phat-song-$it/"}
        // The public date selector posts a form; GET exposes only the current day.
        // Never label today's table as a selected historical or future date.
        if(date!=OfficialEpg.day())return EpgGuide.Guide(mapOf("vovgt:$c" to listOf(names.getValue(c))),emptyMap())
        return parse(get("https://vovgiaothong.vn${URI(url).path}").toString(Charsets.UTF_8),c,date)
    }
    fun parse(body: String,code: String,date: LocalDate): EpgGuide.Guide {
        val name=names.getValue(code);val key="vovgt:$code";val channels=mapOf(key to listOf(name))
        val d=Jsoup.parse(body)
        if(d.selectFirst("input#datepicker[name=selected]")?.attr("value")!=format.format(date))return EpgGuide.Guide(channels,emptyMap())
        val table=d.selectFirst("table.tg") ?: return EpgGuide.Guide(channels,emptyMap())
        val caption=EpgGuide.normalized(table.selectFirst("caption")?.text().orEmpty())
        require(when(code){"hn"->caption.endsWith("hanoi");"hcm"->caption.endsWith("hochiminh");else->caption.endsWith("mekong") || caption.endsWith("mecong")}) {"Bảng lịch không khớp khu vực"}
        val start=date.atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli()
        val clock=Regex("^(\\d{1,2})[h:](\\d{2})\\s*[-–—]\\s*(\\d{1,2})[h:](\\d{2})$",RegexOption.IGNORE_CASE)
        val rows=table.select("tbody tr").mapNotNull {row->
            val cells=row.select("td");val match=clock.matchEntire(cells.firstOrNull()?.text().orEmpty().trim()) ?: return@mapNotNull null
            val v=match.groupValues.drop(1).map {it.toInt()}
            val a=v[0]*60+v[1];var b=v[2]*60+v[3]
            if(v[1]>59 || v[3]>59 || a !in 0..1439 || b !in 0..1440 || a==b)return@mapNotNull null
            if(b<a)b+=1440
            val title=row.selectFirst(".titletable")?.text().orEmpty().ifBlank {cells.getOrNull(1)?.text().orEmpty()}.trim()
            if(title.isBlank() || b-a>12*60)return@mapNotNull null
            val link=row.selectFirst("[data-href]")?.attr("data-href").orEmpty()
            val archiveDate=Regex("_([0-9]{8})_[0-9]{5,6}(?:_[0-9]{3})?\\.").find(link)?.groupValues?.get(1)
            if(archiveDate!=null && archiveDate!=date.format(DateTimeFormatter.BASIC_ISO_DATE))return@mapNotNull null
            val replay=if(link.startsWith("https://nghelai.vovgiaothong.vn/") && link.contains("/vovgt") && archiveDate!=null && EpgGuide.url(link))link else ""
            EpgGuide.Programme(key,title,start+a*60_000L,start+b*60_000L,"Theo bảng lịch VOV Giao thông ngày $date, khu vực $name. Khoảng giờ không được công bố không được tự điền.",replay)
        }.distinctBy {Triple(it.start,it.stop,it.title)}.sortedBy {it.start}
        return EpgGuide.Guide(channels,mapOf(key to rows))
    }
}
