package com.apk.radio.core

import java.io.ByteArrayInputStream
import java.net.URI
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.*
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

object EpgGuide {
    private val marks=Regex("\\p{M}+")
    private val quality=Regex("\\b(hd|sd|fhd|4k)\\b")
    private val nonWord=Regex("[^a-z0-9]")
    private val trailingQuality=Regex("(hd|fhd|sd)$")
    private val xmlClock=Regex("[0-9]{14}(?: [+-][0-9]{4})?")
    private val clocks=object: ThreadLocal<Pair<SimpleDateFormat,SimpleDateFormat>>() {
        override fun initialValue()=Pair("yyyyMMddHHmmss","yyyyMMddHHmmss Z").let {(a,b)->
            fun format(pattern: String)=SimpleDateFormat(pattern,Locale.US).apply {isLenient=false;timeZone=TimeZone.getTimeZone("UTC")}
            format(a) to format(b)
        }
    }

    /** replay: a recording of this programme published by the station (direct https link, or "voh:/path" looked up on demand). */
    data class Programme(val channel: String,val title: String,val start: Long,val stop: Long,val description: String="",val replay: String="")
    data class Guide(val channels: Map<String,List<String>>,val programmes: Map<String,List<Programme>>) {
        val programmeCount=programmes.values.sumOf {it.size}
        private val aliases: Map<String,Set<String>> = run {
            val result=mutableMapOf<String,MutableSet<String>>()
            channels.forEach { (id,names) -> (names+id).forEach { name ->
                val key=normalized(name);if(key.isNotEmpty())result.getOrPut(key){mutableSetOf()}.add(id)
            } }; result
        }
        fun channel(id: String,name: String): String? {
            if(id.isNotBlank() && channels.containsKey(id))return id
            // Ambiguous normalized names never select an arbitrary channel.
            val key=if(id.isNotBlank()) normalized(id) else ""
            aliases[key]?.singleOrNull()?.let { return it }
            aliases[normalized(name)]?.singleOrNull()?.let {return it}
            for(candidate in listOf(name,id)) {
                BroadcastVoice.channelIdentity(candidate)?.let {aliases[normalized(it)]?.singleOrNull()}?.let {return it}
            }
            val cable=Regex("(?i)^vtv\\s*cab\\s*([0-9]{1,2})\\b").find(name)?.groupValues?.get(1)
            return cable?.let {aliases["vtvcab$it"]?.singleOrNull()}
        }
        fun schedule(id: String,name: String)=channel(id,name)?.let { programmes[it] }.orEmpty()
        fun current(id: String,name: String,now: Long)=schedule(id,name).firstOrNull { it.start<=now && now<it.stop }
    }
    fun normalized(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT).replace('đ','d'),Normalizer.Form.NFD)
        .replace(marks,"").replace(quality,"")
        .replace("+","plus").replace(nonWord,"").replace(trailingQuality,"")
    fun selectDay(guides: List<Guide>,id: String,name: String,start: Long,end: Long): List<Programme> =
        guides.firstNotNullOfOrNull {g ->g.schedule(id,name).filter {it.start<end && it.stop>start}.takeIf {it.isNotEmpty()} }.orEmpty()
    fun time(value: String): Long? = runCatching {
        val raw=value.trim();require(raw.matches(xmlClock))
        val formats=clocks.get()!!
        (if(raw.length==14)formats.first else formats.second).parse(raw)?.time
    }.getOrNull()
    fun label(p: Programme,withDate: Boolean=false): String {
        val fmt=SimpleDateFormat(if(withDate)"HH:mm dd/MM" else "HH:mm",Locale("vi","VN")).apply { timeZone=TimeZone.getTimeZone("Asia/Ho_Chi_Minh") }
        return "${fmt.format(Date(p.start))} – ${fmt.format(Date(p.stop))}. ${p.title}"
    }
    fun url(value: String): Boolean=runCatching { val u=URI(value.trim());u.scheme in setOf("http","https") && !u.host.isNullOrBlank() && u.userInfo==null && value.length<=2048 }.getOrDefault(false)
    fun sourcesFromHeader(body: String): List<String> {
        val header=body.lineSequence().map { it.trim().removePrefix("\uFEFF") }.firstOrNull { it.startsWith("#EXTM3U",true) }.orEmpty()
        return listOf("url-tvg","x-tvg-url","tvg-url").flatMap { key -> PlaylistInput.attribute(header,key).split(',') }.map { it.trim() }.filter(::url).distinct().take(8)
    }
    fun cacheBytes(guide: Guide): ByteArray {
        val names=org.json.JSONObject();guide.channels.forEach {(key,value)->names.put(key,org.json.JSONArray(value))}
        val rows=org.json.JSONArray();guide.programmes.values.flatten().forEach {p->rows.put(org.json.JSONArray(listOf(p.channel,p.title,p.start,p.stop,p.description,p.replay)))}
        return org.json.JSONObject().put("format","radio-epg-v1").put("channels",names).put("programmes",rows).toString().toByteArray(Charsets.UTF_8)
    }
    fun restoreCache(bytes: ByteArray): Guide {
        require(bytes.size<=16_000_000)
        if(!bytes.toString(Charsets.UTF_8).trimStart().startsWith("{"))return parse(bytes)
        val root=org.json.JSONObject(bytes.toString(Charsets.UTF_8));require(root.getString("format")=="radio-epg-v1")
        val channelData=root.getJSONObject("channels");require(channelData.length()<=5000)
        val names=channelData.keys().asSequence().associateWith {key->val a=channelData.getJSONArray(key);(0 until a.length()).map {a.getString(it)}}
        val a=root.getJSONArray("programmes");require(a.length()<=100_000)
        val rows=(0 until a.length()).map {i->val r=a.getJSONArray(i);val p=Programme(r.getString(0),r.getString(1),r.getLong(2),r.getLong(3),r.getString(4),r.optString(5,""));require(p.stop>p.start);p}
        return Guide(names,rows.groupBy {it.channel}.mapValues {(_,programs)->programs.sortedBy {it.start}})
    }
    fun parse(bytes: ByteArray, now: Long=System.currentTimeMillis(),daysAhead: Int=8): Guide {
        require(bytes.size<=16_000_000)
        require(daysAhead in 1..8)
        // Validate the entire byte stream without making several full-size string copies.
        val forbidden=listOf("<!DOCTYPE","<!ENTITY")
        val states=IntArray(forbidden.size)
        bytes.forEachIndexed {index,value->
            if(index%65536==0 && Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Đã hủy đọc lịch")
            val raw=value.toInt() and 255
            if(raw!=0) {
                val c=(if(raw in 97..122)raw-32 else raw).toChar()
                forbidden.forEachIndexed {i,pattern->
                    states[i]=if(c==pattern[states[i]])states[i]+1 else if(c==pattern[0])1 else 0
                    require(states[i]<pattern.length) {"EPG chứa khai báo XML không được hỗ trợ"}
                }
            }
        }
        val today=java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate()
        val windowStart=today.minusDays(1).atStartOfDay(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli()
        val windowEnd=today.plusDays(daysAhead.toLong()).atStartOfDay(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli()
        val names=linkedMapOf<String,List<String>>()
        val programmes=mutableMapOf<String,MutableList<Programme>>()
        val handler=object: DefaultHandler() {
            var channel="";var programChannel="";var start: Long?=null;var stop: Long?=null
            var title="";var description="";var field="";var text=StringBuilder();var display=mutableListOf<String>();var inProgramme=false
            var count=0;var rootSeen=false
            override fun startElement(uri: String?,local: String?,q: String?,a: Attributes) {
                if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Đã hủy đọc lịch")
                val tag=q.orEmpty().ifBlank { local.orEmpty() }
                if(!rootSeen) { require(tag=="tv"){"Nguồn chưa trả XMLTV"};rootSeen=true }
                when(tag) {
                    "channel" -> {channel=a.getValue("id").orEmpty();display=mutableListOf();require(names.size<5000)}
                    "programme" -> {inProgramme=true;programChannel=a.getValue("channel").orEmpty();start=time(a.getValue("start").orEmpty());stop=time(a.getValue("stop").orEmpty());title="";description="";require(++count<=100_000)}
                    "display-name","title","desc" -> {field=tag;text=StringBuilder()}
                }
            }
            override fun characters(ch: CharArray,s: Int,n: Int) { if(field.isNotEmpty() && text.length<12_000)text.append(ch,s,minOf(n,12_000-text.length)) }
            override fun endElement(uri: String?,local: String?,q: String?) {
                val tag=q.orEmpty().ifBlank { local.orEmpty() }
                if(tag==field) {
                    when(tag){"display-name" -> display.add(text.toString().trim());"title" -> if(title.isBlank())title=text.toString().trim();"desc" -> if(description.isBlank())description=text.toString().trim()};field=""
                }
                when(tag) {
                    "channel" -> if(channel.isNotBlank())names[channel]=display.toList()
                    "programme" -> { val a=start;val b=stop
                        if(inProgramme && a!=null && b!=null && b>a && b>windowStart && a<windowEnd && title.isNotBlank() && programChannel.isNotBlank()) {
                            programmes.getOrPut(programChannel){mutableListOf()}.add(Programme(programChannel,title,a,b,description))
                        };inProgramme=false
                    }
                }
            }
            override fun resolveEntity(publicId: String?,systemId: String?): InputSource { throw SAXException("Không cho phép tài nguyên XML bên ngoài") }
        }
        val factory=SAXParserFactory.newInstance().apply { isNamespaceAware=false;isValidating=false }
        for(feature in listOf("http://xml.org/sax/features/external-general-entities","http://xml.org/sax/features/external-parameter-entities","http://apache.org/xml/features/nonvalidating/load-external-dtd"))runCatching {factory.setFeature(feature,false)}
        factory.newSAXParser().parse(ByteArrayInputStream(bytes),handler)
        require(handler.rootSeen && names.isNotEmpty()) { "Nguồn không có danh sách kênh EPG" }
        return Guide(names,programmes.mapValues { (_,rows)->rows.distinctBy { Triple(it.start,it.stop,it.title) }.sortedBy { it.start } })
    }
}
