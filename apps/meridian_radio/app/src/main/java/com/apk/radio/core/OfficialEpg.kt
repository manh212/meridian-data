package com.apk.radio.core

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.time.*
import java.time.format.DateTimeFormatter

/** Public schedule interfaces observed on the broadcasters' own websites. */
object OfficialEpg {
    private val zone=ZoneId.of("Asia/Ho_Chi_Minh")
    private val vtvNames=linkedMapOf("1" to "VTV1","2" to "VTV2","3" to "VTV3","4" to "VTV4","5" to "VTV5","6" to "VTV10","7" to "VTV5 Tây Nam Bộ","27" to "VTV7","36" to "VTV8","39" to "VTV9")
    private val cableNames=mapOf("ON Vie Giải Trí" to 1,"ON CINE" to 10,"ON Style" to 12,"ON Phim Việt" to 2,"ON Sports" to 3,"ON Movies" to 4,"ON E Channel" to 5,"ON Sport+" to 6,"ON O2TV" to 7,"ON BiBi" to 8,"ON Info TV" to 9,"ON Home Shopping" to 13,"ON MUSIC" to 15,"ON Football" to 16,"ON Trending TV" to 17,"ON Sport News" to 18,"Vie Dramas" to 19,"ON Kids" to 21,"ON Life" to 22,"ON Golf" to 23,"ON Sports Plus" to 6,"ON Sports News" to 18,"Golf Channel" to 23)
    private val htvNames=mapOf("2221" to "HTV7","2223" to "HTV9","22214" to "HTV4")
    fun day(now: Long=System.currentTimeMillis())=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    private fun query(url: String)=URI(url).rawQuery.orEmpty().split('&').mapNotNull {p ->p.split('=',limit=2).takeIf {it.size==2}?.let {java.net.URLDecoder.decode(it[0],"UTF-8") to java.net.URLDecoder.decode(it[1],"UTF-8")} }.toMap()
    fun supports(url: String): Boolean=RadioOfficialEpg.supports(url) || runCatching {val u=URI(url);u.scheme=="https" && u.userInfo==null && u.port in setOf(-1,443) && when(u.host) {
        "api.vtvdigital.org" -> u.path=="/display/v21.0/epg"
        "htv.vn" -> u.path=="/ajax/programchannel.api"
        "www.thvl.vn" -> u.path=="/lichphatsong.php"
        else -> false
    }}.getOrDefault(false)
    fun label(url: String)=if(RadioOfficialEpg.supports(url))RadioOfficialEpg.label(url)else when(runCatching {URI(url).host}.getOrNull()) {"api.vtvdigital.org"->"VTVgo chính thức";"htv.vn"->"HTV chính thức";"www.thvl.vn"->"THVL chính thức";else->runCatching {URI(url).host}.getOrDefault("Nguồn XMLTV")}
    fun sources(name: String,id: String="",date: LocalDate=day()): List<String> {
        RadioOfficialEpg.sources(name,id,date).takeIf {it.isNotEmpty()}?.let {return it}
        val names=(listOf(name,id)+listOfNotNull(EpgChannelName.television(name),EpgChannelName.television(id))).map(EpgGuide::normalized)
        vtvNames.entries.firstOrNull {(_,v)->EpgGuide.normalized(v) in names}?.let {
            return listOf(vtvUrl(vtvNames.keys.toList(),date))
        }
        htvNames.entries.firstOrNull {(_,v)->EpgGuide.normalized(v) in names}?.let {
            return listOf("https://htv.vn/ajax/programchannel.api?id=${it.key}&date=$date")
        }
        val thvl=names.firstNotNullOfOrNull { Regex("^thvl([1-5])$").find(it)?.groupValues?.get(1) }
        if(thvl!=null)return listOf("https://www.thvl.vn/lichphatsong.php?ngay=$date&kenh=THVL$thvl")
        val cable=names.firstNotNullOfOrNull {Regex("^(?:vtvcab)([0-9]{1,2})(?:[^0-9].*)?$").find(it)?.groupValues?.get(1)?.toIntOrNull()}
            ?: cableNames.entries.firstOrNull {EpgGuide.normalized(it.key) in names}?.value
        if(cable!=null && cable in 1..23)return listOf(vtvUrl((if(cable<=12)1..12 else 13..23).map {"vtvcab$it"},date))
        val sctv=names.firstNotNullOfOrNull {Regex("^sctv([0-9]{1,2})(?:[^0-9].*)?$").find(it)?.groupValues?.get(1)?.toIntOrNull()}
        if(sctv!=null && sctv in 1..22)return listOf(vtvUrl((if(sctv<=11)1..11 else 12..22).map {"sctv$it"},date))
        return emptyList()
    }
    private fun vtvUrl(ids: List<String>,date: LocalDate)="https://api.vtvdigital.org/display/v21.0/epg?channelIDs=${ids.joinToString(",")}&from=${date.minusDays(1)}&to=${date.plusDays(1)}"
    fun forDate(url: String,date: LocalDate): String {
        if(RadioOfficialEpg.supports(url))return RadioOfficialEpg.forDate(url,date)
        if(!supports(url))return url
        val q=query(url)
        return when(URI(url).host) {
            "api.vtvdigital.org"->vtvUrl(q["channelIDs"].orEmpty().split(','),date)
            "htv.vn"->"https://htv.vn/ajax/programchannel.api?id=${q["id"]}&date=$date"
            else->"https://www.thvl.vn/lichphatsong.php?ngay=$date&kenh=${q["kenh"]}"
        }
    }
    fun fetch(url: String,get: (String)->ByteArray): EpgGuide.Guide {
        if(RadioOfficialEpg.supports(url))return RadioOfficialEpg.fetch(url,get)
        require(supports(url))
        val q=query(url)
        val guide=when(URI(url).host) {
            "api.vtvdigital.org"->{
                val ids=q["channelIDs"].orEmpty().split(',');require(ids.size<=20 && ids.all {it.matches(Regex("[a-z0-9]{1,16}"))})
                val details=get("https://api.vtvdigital.org/display/v21.0/channels/details?channelIDs=${ids.joinToString(",")}").toString(Charsets.UTF_8)
                parseVtv(get(url).toString(Charsets.UTF_8),details,ids)
            }
            "htv.vn"->{
                val id=q["id"].orEmpty();require(id in htvNames)
                val date=LocalDate.parse(q.getValue("date"))
                val first=get(url).toString(Charsets.UTF_8)
                val extra=optionalPages(listOf(forDate(url,date.minusDays(1)),forDate(url,date.plusDays(1))),get)
                parseHtvDays(listOf(first)+extra,id)
            }
            else->{
                val channel=q["kenh"].orEmpty();require(channel.matches(Regex("THVL[1-5]")))
                val date=LocalDate.parse(q.getValue("ngay"))
                val current=parseThvl(get(url).toString(Charsets.UTF_8),channel,date)
                val previous=optionalPages(listOf(forDate(url,date.minusDays(1))),get).firstOrNull()?.let {parseThvl(it,channel,date.minusDays(1))}
                EpgGuide.Guide(current.channels,(current.programmes.keys+previous?.programmes.orEmpty().keys).associateWith {key->(current.programmes[key].orEmpty()+previous?.programmes?.get(key).orEmpty()).distinctBy {Triple(it.start,it.stop,it.title)}.sortedBy {it.start}})
            }
        }
        require(guide.channels.isNotEmpty()) {"Trang chính thức chưa trả tên kênh đã xác minh"}
        return guide
    }
    private fun optionalPages(urls: List<String>,get: (String)->ByteArray): List<String> {
        val pool=java.util.concurrent.Executors.newFixedThreadPool(urls.size.coerceIn(1,2))
        try {
            val jobs=urls.map {url->pool.submit<String> {get(url).toString(Charsets.UTF_8)}}
            val deadline=System.nanoTime()+22_000_000_000L
            return jobs.mapNotNull {job->runCatching {val left=deadline-System.nanoTime();if(left>0)job.get(left,java.util.concurrent.TimeUnit.NANOSECONDS)else null}.getOrNull()}
        } finally {pool.shutdownNow()}
    }
    private fun rows(a: JSONArray?)=if(a==null)emptyList()else(0 until a.length()).mapNotNull {a.optJSONObject(it)}
    private fun iso(value: String): Long?=runCatching {Instant.parse(value).toEpochMilli()}.getOrNull()
        ?: runCatching {LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()}.getOrNull()
    fun parseVtv(body: String,details: String,requested: List<String>): EpgGuide.Guide {
        val data=JSONObject(body).getJSONObject("data");val metadata=JSONObject(details).getJSONObject("data")
        val names=linkedMapOf<String,List<String>>();val programs=mutableMapOf<String,List<EpgGuide.Programme>>()
        for(id in requested) {
            val meta=metadata.optJSONObject(id) ?: continue
            if(meta.optString("id")!=id)continue
            val name=if(meta.isNull("name"))""else meta.optString("name");if(name.isBlank())continue
            if(id in vtvNames && EpgGuide.normalized(EpgChannelName.television(name).orEmpty())!=EpgGuide.normalized(vtvNames.getValue(id)))continue
            val key="vtvgo:$id"
            names[key]=listOf(name)+if(id.startsWith("vtvcab")||id.startsWith("sctv"))listOf(id)else listOfNotNull(vtvNames[id])
            programs[key]=rows(data.optJSONArray(id)).flatMap {rows(it.optJSONArray("programs"))}.mapNotNull {p ->
                if(p.optString("channelId",id)!=id)return@mapNotNull null
                val a=iso(p.optString("startTime").ifBlank {p.optString("startDate")}) ?: return@mapNotNull null
                val b=iso(p.optString("endTime").ifBlank {p.optString("endDate")}) ?: return@mapNotNull null
                val title=if(p.isNull("title"))""else p.optString("title").trim();if(b<=a || title.isBlank())return@mapNotNull null
                EpgGuide.Programme(key,title,a,b,if(p.isNull("description"))""else p.optString("description"))
            }.distinctBy {Triple(it.start,it.stop,it.title)}.sortedBy {it.start}
        }
        return EpgGuide.Guide(names,programs)
    }
    fun parseHtv(body: String,next: String,id: String)=parseHtvDays(listOf(body,next),id)
    fun parseHtvDays(bodies: List<String>,id: String): EpgGuide.Guide {
        val name=htvNames.getValue(id);val key="htv:$id"
        val items=bodies.flatMap {raw ->val r=JSONObject(raw);require(r.optInt("code")==200);rows(r.optJSONArray("data"))}
            .filter {it.optString("ProgramChannelId")==id}.mapNotNull {p ->iso(p.optString("ScheduleTime"))?.let {it to p}}
            .distinctBy {it.first}.sortedBy {it.first}
        val programs=items.zipWithNext().mapNotNull { (a,b) ->
            val title=a.second.optString("Title").trim()
            if(title.isEmpty() || b.first<=a.first || b.first-a.first>12*3600_000L)null else EpgGuide.Programme(key,title,a.first,b.first,a.second.optString("Description"))
        }
        return EpgGuide.Guide(mapOf(key to listOf(name)),mapOf(key to programs))
    }
    fun parseThvl(body: String,channel: String,date: LocalDate): EpgGuide.Guide {
        val key="thvl:$channel"
        val programs=Jsoup.parse(body).select("li[start][end]").mapNotNull {row ->
            val raw=row.attr("start").toLongOrNull() ?: return@mapNotNull null
            val end=row.attr("end").toLongOrNull() ?: return@mapNotNull null
            val clock=runCatching {LocalTime.parse(row.selectFirst(".time")?.text().orEmpty(),DateTimeFormatter.ofPattern("HH:mm"))}.getOrNull() ?: return@mapNotNull null
            val expected=date.atTime(clock).atZone(zone).toInstant().toEpochMilli()
            val offset=expected-raw*1000
            // The site publishes floating local epochs; check against its visible date/time.
            if(offset !in setOf(0L,-7*3600_000L))return@mapNotNull null
            val stop=end*1000+offset;val title=row.selectFirst(".title")?.text().orEmpty()
            if(stop<=expected || stop-expected>12*3600_000L || title.isBlank())null else EpgGuide.Programme(key,title,expected,stop)
        }.distinctBy {Triple(it.start,it.stop,it.title)}.sortedBy {it.start}
        return EpgGuide.Guide(mapOf(key to listOf(channel)),mapOf(key to programs))
    }
    fun xml(guide: EpgGuide.Guide): ByteArray {
        fun escape(s: String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;")
        val fmt=DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(zone)
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
            guide.channels.forEach {(id,names)->append("<channel id=\"").append(escape(id)).append("\">");names.forEach {append("<display-name>").append(escape(it)).append("</display-name>")};append("</channel>")}
            guide.programmes.values.flatten().forEach {p->append("<programme channel=\"").append(escape(p.channel)).append("\" start=\"").append(fmt.format(Instant.ofEpochMilli(p.start))).append("\" stop=\"").append(fmt.format(Instant.ofEpochMilli(p.stop))).append("\"><title>").append(escape(p.title)).append("</title><desc>").append(escape(p.description)).append("</desc></programme>")}
            append("</tv>")
        }.toByteArray(Charsets.UTF_8)
    }
}
