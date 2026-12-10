package com.apk.radio.core

import org.jsoup.Jsoup
import org.json.JSONObject
import java.net.URI
import java.time.*

/** Date-aware schedules published on the stations' public websites. */
object RadioOfficialEpg {
    private val zone=ZoneId.of("Asia/Ho_Chi_Minh")
    private val vohPaths=mapOf(
        "999" to "fm-999-02221123001000999", "956" to "fm-956-02221123001000956",
        "925" to "fm-925-02251113001000925", "877" to "fm-877-02221123001000877",
        "610" to "am-610-02221123001000610")
    private val vohNames=mapOf("999" to "VOH FM 99.9 MHz","956" to "VOH FM 95.6 MHz","925" to "VOH-M FM 92 - 92.5 MHz","877" to "VOH FM 87.7 MHz","610" to "VOH AM 610 KHz")
    private fun query(url:String)=URI(url).rawQuery.orEmpty().split('&').mapNotNull {it.split('=',limit=2).takeIf {a->a.size==2}?.let {a->a[0] to a[1]}}.toMap()
    fun supports(url:String):Boolean=TrafficOfficialEpg.supports(url) || runCatching {val u=URI(url);u.scheme=="https" && u.userInfo==null && u.port in setOf(-1,443) && when(u.host) {
        "vov1.vov.vn","vov2.vov.vn" -> u.path=="/" && query(url)["epg-date"]!=null
        "vov3.vov.vn" -> u.path=="/lich-phat-song"
        "voh.com.vn" -> vohPaths.values.any {u.path=="/radio/lich-phat-song-$it.html"}
        else -> false
    }}.getOrDefault(false)
    fun label(url:String)=if(TrafficOfficialEpg.supports(url))"VOV Giao thông chính thức"else when(URI(url).host) {"voh.com.vn"->"VOH chính thức";else->"${URI(url).host.substringBefore('.').uppercase()} chính thức"}
    fun sources(name:String,id:String="",date:LocalDate=OfficialEpg.day()):List<String> {
        TrafficOfficialEpg.sources(name,id,date).takeIf {it.isNotEmpty()}?.let {return it}
        val names=listOf(EpgGuide.normalized(name),EpgGuide.normalized(id))
        val vov=listOf(name,id).firstNotNullOfOrNull(EpgChannelName::vov)
        if(vov!=null) {val i=vov;return listOf(if(i==3)"https://vov3.vov.vn/lich-phat-song?schedule-date=$date"else "https://vov$i.vov.vn/?epg-date=$date")}
        val code=names.firstNotNullOfOrNull {n->if(!n.startsWith("voh"))null else vohPaths.keys.firstOrNull {c->when(c){"925"->n.contains("925")||n.contains("92mhz");else->n.contains(c)}}}
        return code?.let {listOf("https://voh.com.vn/radio/lich-phat-song-${vohPaths.getValue(it)}.html?broardCastDate=$date")} ?: emptyList()
    }
    fun canonicalName(name:String):String? {
        TrafficOfficialEpg.canonicalName(name)?.let {return it}
        val url=sources(name).firstOrNull()?:return null
        val u=URI(url)
        return if(u.host=="voh.com.vn")vohPaths.entries.firstOrNull {u.path.contains(it.value)}?.key?.let {vohNames[it]} else "VOV"+u.host.substring(3,4)
    }
    fun forDate(url:String,date:LocalDate):String {
        if(TrafficOfficialEpg.supports(url))return TrafficOfficialEpg.forDate(url,date)
        val u=URI(url);val param=when(u.host){"voh.com.vn"->"broardCastDate";"vov3.vov.vn"->"schedule-date";else->"epg-date"}
        return "https://${u.host}${u.path}?$param=$date"
    }
    fun fetch(url:String,get:(String)->ByteArray):EpgGuide.Guide {
        if(TrafficOfficialEpg.supports(url))return TrafficOfficialEpg.fetch(url,get)
        require(supports(url));val u=URI(url);val q=query(url)
        val date=LocalDate.parse(q["broardCastDate"]?:q["schedule-date"]?:q.getValue("epg-date"))
        // VOV1/2 home pages only expose today's schedule. Never copy it to another day.
        if(u.host in setOf("vov1.vov.vn","vov2.vov.vn") && date!=OfficialEpg.day())return EpgGuide.Guide(emptyMap(),emptyMap())
        val body=get(url).toString(Charsets.UTF_8)
        return if(u.host=="voh.com.vn")parseVoh(body,vohPaths.entries.first {u.path.contains(it.value)}.key,date)
        else parseVov(body,u.host.substring(3,4).toInt(),date)
    }
    fun parseVov(body:String,number:Int,date:LocalDate):EpgGuide.Guide {
        require(number in 1..3)
        val d=Jsoup.parse(body);val name="VOV$number";val key="vov:$number"
        if(number==3 && d.selectFirst("input[name=schedule-date]")?.attr("value")!=date.toString())return EpgGuide.Guide(mapOf(key to listOf(name)),emptyMap())
        val rows=when(number){
            1->d.select(".broadcast-schedule-1 > div").map {it.selectFirst(".time-play-schedule")?.text().orEmpty() to it.selectFirst(".title-play-schedule")?.text().orEmpty()}
            2->d.select("#lich-phat-song-table .item").map {it.selectFirst(".time")?.text().orEmpty() to it.selectFirst("h4")?.text().orEmpty()}
            else->d.select(".page-broadcast-schedule table tbody tr").map {it.select("td").let {cells->cells.getOrNull(0)?.text().orEmpty() to cells.getOrNull(1)?.text().orEmpty()}}
        }
        val rx=Regex("^(\\d{1,2})[h:]\\s*(\\d{2})\\s*[-–—]\\s*(\\d{1,2})[h:]\\s*(\\d{2})$",RegexOption.IGNORE_CASE)
        val programs=rows.mapNotNull {(clock,title)->
            val m=rx.matchEntire(clock.trim())?:return@mapNotNull null
            val v=m.groupValues.drop(1).map {it.toInt()};val a=v[0]*60+v[1];val b=v[2]*60+v[3]
            if(v[1]>59 || v[3]>59 || a !in 0..1439 || b !in 0..1440 || (b<=a && b!=0) || title.isBlank())return@mapNotNull null
            val start=date.atStartOfDay(zone).toInstant().toEpochMilli()
            EpgGuide.Programme(key,title,start+a*60000L,start+(if(b==0)1440 else b)*60000L,if(number==3)"Lịch do VOV3 công bố cho ngày $date."else "Lịch trên trang chủ $name khi lấy ngày $date; nguồn chưa cung cấp tra cứu ngày khác.")
        }.distinctBy {Triple(it.start,it.stop,it.title)}.sortedBy {it.start}
        return EpgGuide.Guide(mapOf(key to listOf(name)),mapOf(key to programs))
    }
    fun parseVoh(body:String,code:String,date:LocalDate):EpgGuide.Guide {
        val name=vohNames.getValue(code);val key="voh:$code"
        val raw=Jsoup.parse(body).selectFirst("script#__NEXT_DATA__")?.data()?:error("Thiếu dữ liệu lịch VOH")
        val active=JSONObject(raw).getJSONObject("props").getJSONObject("pageProps").getJSONObject("pageData").getJSONObject("chanelActive")
        require(EpgGuide.normalized(active.getString("title"))==EpgGuide.normalized(name)) {"Lịch VOH trả nhầm kênh"}
        val rows=active.getJSONArray("radioScheduleList")
        val programs=(0 until rows.length()).mapNotNull {i->
            val p=rows.getJSONObject(i)
            if(!p.optString("broadcastDate").startsWith(date.toString()+"T"))return@mapNotNull null
            val a=runCatching {LocalDateTime.parse(p.getString("broadcastFrom")).atZone(zone).toInstant().toEpochMilli()}.getOrNull()?:return@mapNotNull null
            val b=runCatching {LocalDateTime.parse(p.getString("broadcastTo")).atZone(zone).toInstant().toEpochMilli()}.getOrNull()?:return@mapNotNull null
            val category=if(p.isNull("categoryTitle"))""else p.optString("categoryTitle").trim()
            val title=if(p.isNull("radioTitle"))""else p.optString("radioTitle").trim()
            if(b<=a || b-a>12*3600000L || category.isBlank()&&title.isBlank())return@mapNotNull null
            val pending=title.isBlank()||title.equals("Đang cập nhật",true)
            val path=if(p.isNull("categorySlugUsed"))""else p.optString("categorySlugUsed").trim()
            val replay=if(path.startsWith("/radio/") && path.endsWith(".html") && !path.contains(".."))"voh:$path"else ""
            EpgGuide.Programme(key,if(pending)"$category — chưa công bố nội dung"else if(category.isBlank())title else "$category: $title",a,b,"Lịch VOH ngày $date."+(if(pending)" Nguồn chỉ công bố tên chuyên mục, chưa cập nhật tên số phát sóng."else ""),replay)
        }.distinctBy {Triple(it.start,it.stop,it.title)}.sortedBy {it.start}
        return EpgGuide.Guide(mapOf(key to listOf(name,"VOH "+when(code){"610"->"AM 610";"925"->"FM 92.5";else->"FM ${code.dropLast(1)}.${code.last()}"})),mapOf(key to programs))
    }
}
