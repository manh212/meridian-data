package com.apk.radio.core

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Provider data only. Never execute JSONP, page scripts, chat or advertising content. */
object FootballCatalog {
    enum class Provider(val id: String, val group: String) {
        SOCO("soco", "Xem bóng đá 1"), CHUOI("chuoi", "Xem bóng đá 2"), XOI("xoi", "Xem bóng đá 3");
        companion object { fun fromGroup(group: String) = entries.firstOrNull { it.group == group || (it==SOCO && group=="SoCoLive") || (it==CHUOI && group=="Chuối Chiên") } }
    }
    @JvmStatic
    fun tvGroupNames(existing: List<String>, includeDefault: Boolean): List<String> {
        val defaults = if (includeDefault) Provider.entries.map { it.group } + SportsTvCatalog.group else emptyList()
        return (existing + defaults).distinct().sortedBy { it.lowercase(Locale.ROOT) }
    }
    enum class Phase(val label: String) {
        LIVE("Đang diễn ra"), UPCOMING("Sắp diễn ra"), ENDED("Đã kết thúc"), UNKNOWN("Chưa xác nhận tín hiệu")
    }
    data class Stream(val label: String, val url: String) {
        override fun toString() = "Stream($label)"
    }
    data class Commentator(val id: String, val name: String, val room: String = "", val streams: List<Stream> = emptyList())
    data class Match(val provider: Provider, val id: String, val title: String, val league: String,
        val startMs: Long, val phase: Phase, val commentators: List<Commentator>, val score: String = "") {
        val key get() = "football:${provider.id}:$id"
        fun label(): String {
            val time = if (startMs > 0) SimpleDateFormat("HH:mm dd/MM/yyyy", Locale("vi", "VN")).apply {
                timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            }.format(Date(startMs)) + " giờ Việt Nam" else "Nguồn chưa cung cấp giờ thi đấu"
            val blv = commentators.map { it.name }.distinct().joinToString(", ").ifBlank { "Chưa công bố" }
            return listOf(phase.label, title, league, time, score, "Bình luận viên: $blv").filter { it.isNotBlank() }.joinToString(". ")
        }
    }
    fun json(body: String): JSONObject {
        val s = body.trim().removePrefix("\uFEFF")
        val payload = if(s.startsWith("{")) s else {
            require(Regex("^[A-Za-z_$][A-Za-z0-9_$.]*\\s*\\(").containsMatchIn(s))
            val end = s.lastIndexOf(')'); require(end > s.indexOf('('))
            require(s.substring(end + 1).trim().let { it.isEmpty() || it == ";" })
            s.substring(s.indexOf('(') + 1, end)
        }
        val tokener = JSONTokener(payload)
        val root = tokener.nextValue() as? JSONObject ?: throw IllegalArgumentException("Nguồn không trả đối tượng JSON")
        require(tokener.nextClean() == '\u0000') { "Nguồn chứa dữ liệu thừa sau JSON" }
        return root
    }
    private fun JSONArray?.rows(): List<JSONObject> = if (this == null) emptyList() else
        (0 until length()).mapNotNull { optJSONObject(it) }
    fun safeMedia(url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme in setOf("https", "http") && !u.host.isNullOrBlank() && u.userInfo == null &&
            u.path.orEmpty().lowercase(Locale.ROOT).let { it.endsWith(".m3u8") || it.endsWith(".flv") || it.endsWith(".mpd") }
    }.getOrDefault(false)
    fun chuoiPhase(status: String) = when(status.lowercase(Locale.ROOT)) {
        "live", "ht", "1h", "2h", "et", "bt", "p", "pen", "inprogress", "in_progress" -> Phase.LIVE
        "ns", "scheduled", "upcoming", "not_started", "tbd" -> Phase.UPCOMING
        "ft", "aet", "finished", "ended", "canc", "cancelled", "postponed", "pst", "abd" -> Phase.ENDED
        else -> Phase.UNKNOWN
    }
    fun parseChuoi(body: String): List<Match> {
        val root = json(body); require(root.optBoolean("success"))
        val rows = root.optJSONArray("matches")?.rows() ?: listOfNotNull(root.optJSONObject("data"))
        return rows.filter { it.optString("sport") == "football" }.mapNotNull { r ->
            val id = r.optString("externalId").takeIf { it.matches(Regex("[0-9]+")) } ?: return@mapNotNull null
            val teams = r.optJSONObject("teams") ?: return@mapNotNull null
            val home = teams.optJSONObject("home")?.optString("name").orEmpty()
            val away = teams.optJSONObject("away")?.optString("name").orEmpty()
            if(home.isBlank() || away.isBlank()) return@mapNotNull null
            val commentators = r.optJSONArray("blvs").rows().map { b ->
                Commentator(b.optString("username").ifBlank { b.optString("_id") }, b.optString("name").ifBlank { "Chưa rõ tên" },
                    streams = b.optJSONArray("streams").rows().mapNotNull { s ->
                        s.optString("url").takeIf(::safeMedia)?.let { Stream(s.optString("label", "Nguồn phát"), it) }
                    }.distinctBy { it.url })
            }.distinctBy { it.id }
            val phase = chuoiPhase(r.optString("status"))
            val score = r.optJSONObject("score")?.let { s ->
                if(phase != Phase.UPCOMING && s.has("home") && s.has("away")) "Tỉ số ${s.optInt("home")} – ${s.optInt("away")}" else ""
            }.orEmpty()
            Match(Provider.CHUOI, id, "$home gặp $away", r.optJSONObject("league")?.optString("name").orEmpty(),
                runCatching { Instant.parse(r.optString("matchTime")).toEpochMilli() }.getOrDefault(0L), phase, commentators, score)
        }.distinctBy { it.key }
    }
    fun chuoiPages(body: String) = json(body).optJSONObject("pagination")?.optInt("totalPages",1)?.coerceAtLeast(1) ?: 1
    /** Persist only identity/labels for pinned matches, never expiring media URLs or room sessions. */
    fun saved(match: Match) = JSONObject().put("provider",match.provider.id).put("id",match.id)
        .put("title",match.title).put("league",match.league).put("startMs",match.startMs)
    fun restored(row: JSONObject): Match? {
        val provider=Provider.entries.firstOrNull { it.id==row.optString("provider") } ?: return null
        val id=row.optString("id"); val title=row.optString("title")
        if(!id.matches(Regex("(?:room-)?[0-9]+")) || title.isBlank() || title.length>1000) return null
        return Match(provider,id,title,row.optString("league"),row.optLong("startMs"),Phase.UNKNOWN,emptyList())
    }
    private fun folded(s: String) = ChannelListPolicy.fold(s).replace(" ", "")
    fun parseSoco(scheduleBody: String, roomsBody: String, now: Long): List<Match> {
        val schedule = json(scheduleBody); val rooms = json(roomsBody)
        require(schedule.optInt("code") == 200 && rooms.optInt("code") == 200)
        val roomData = rooms.optJSONObject("data") ?: error("Thiếu danh sách phòng")
        val active = roomData.keys().asSequence().flatMap { roomData.optJSONArray(it).rows().asSequence() }
            .filter { it.optInt("liveStatus") == 1 && it.optInt("liveType") == 13 }
            .filter { it.optString("roomNum").matches(Regex("[0-9]+")) }
            .distinctBy { it.optString("roomNum") }.toList()
        val used = mutableSetOf<String>()
        val matches = schedule.optJSONObject("data")?.optJSONArray("matches").rows().filter { it.optInt("categoryId") == 1 }.mapNotNull { r ->
            val home = r.optString("hostName"); val away = r.optString("guestName")
            val id = r.optString("scheduleId"); if(home.isBlank() || away.isBlank() || !id.matches(Regex("[0-9]+"))) return@mapNotNull null
            // One BLV can move to another match; match titles too, never join by room number alone.
            val found = active.filter { room ->
                val title = folded(room.optString("title"))
                title.contains(folded(home)) && title.contains(folded(away))
            }
            val live = found.map { room ->
                val num = room.optString("roomNum"); used.add(num)
                Commentator(num, room.optJSONObject("anchor")?.optString("nickName").orEmpty().ifBlank { "Chưa rõ tên" }, room = num)
            }
            val planned = r.optJSONArray("anchors").rows().mapNotNull { a ->
                val num = a.optJSONObject("anchor")?.optString("roomNum").orEmpty()
                if(!num.matches(Regex("[0-9]+"))) null else Commentator(num,a.optString("nickName").ifBlank { "Chưa rõ tên" },room=num)
            }
            val start = r.optLong("matchTime")
            val phase = when { live.isNotEmpty() -> Phase.LIVE; start > now -> Phase.UPCOMING; start > 0 && now-start > 4*60*60*1000L -> Phase.ENDED; else -> Phase.UNKNOWN }
            Match(Provider.SOCO,id,"$home gặp $away",r.optString("subCateName"),start,phase,if(live.isEmpty()) planned else live)
        }.toMutableList()
        // Rooms can already be live while the recommendation schedule has not been updated.
        active.filter { it.optString("roomNum") !in used }.groupBy { folded(it.optString("title")) }.forEach { (_, group) ->
            val title = group.first().optString("title").takeIf { it.isNotBlank() } ?: return@forEach
            matches.add(Match(Provider.SOCO,"room-"+group.first().optString("roomNum"),title,"",0,Phase.LIVE,group.map {
                val num=it.optString("roomNum");Commentator(num,it.optJSONObject("anchor")?.optString("nickName").orEmpty().ifBlank { "Chưa rõ tên" },room=num)
            }))
        }
        return sorted(matches)
    }
    fun parseSocoStreams(body: String): List<Stream> {
        val root=json(body); require(root.optInt("code") == 200)
        val data=root.optJSONObject("data") ?: return emptyList()
        if(data.optJSONObject("room")?.optInt("liveStatus") != 1) return emptyList()
        val s=data.optJSONObject("stream") ?: return emptyList()
        return listOf("m3u8" to "HLS", "hdM3u8" to "HLS HD", "flv" to "FLV", "hdFlv" to "FLV HD").mapNotNull { (k,label) ->
            s.optString(k).takeIf(::safeMedia)?.let { Stream(label,it) }
        }.distinctBy { it.url }
    }
    fun sorted(matches: List<Match>) = matches.distinctBy { it.key }.sortedWith(compareBy<Match>({ it.phase.ordinal }, { if(it.startMs==0L) Long.MAX_VALUE else it.startMs }, { it.title }))
}
