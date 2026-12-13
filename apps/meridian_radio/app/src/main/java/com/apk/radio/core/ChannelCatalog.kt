package com.apk.radio.core

import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.util.Locale

/**
 * Builds one channel list from several playlists (taken from Tổng Hợp Giải Trí).
 * Channels with the same identity (e.g. VOV1 from three lists) become ONE channel whose
 * sources are tried in order: source 1, then source 2, then source 3…
 * DRM-protected entries are left out: this app does not decrypt protected streams.
 */
object ChannelCatalog {
    class Source(
        @JvmField val url: String,
        @JvmField val server: String,
        @JvmField val headers: Map<String, String> = emptyMap(),
        /** Non-empty when the stream address must be looked up at play time (LocalRadioCatalog.resolve). */
        @JvmField val resolveId: String = ""
    ) {
        override fun toString() = "$server: $url"
    }

    class Channel(
        @JvmField val key: String,
        @JvmField val name: String,
        @JvmField val radio: Boolean,
        @JvmField val group: String,
        @JvmField val sources: List<Source>,
        @JvmField val epgId: String = "",
        @JvmField val epgUrls: List<String> = emptyList(),
        /** "catalog", "custom" (Truyền hình của bạn) or "aptv". */
        @JvmField val origin: String = "catalog"
    ) {
        fun withSources(list: List<Source>) = Channel(key, name, radio, group, list, epgId, epgUrls, origin)
        override fun toString() = name
    }

    data class Entry(
        val name: String,
        val url: String,
        val radio: Boolean,
        val group: String,
        val server: String,
        val headers: Map<String, String> = emptyMap(),
        val requiresDrm: Boolean = false,
        val epgId: String = "",
        val epgUrls: List<String> = emptyList(),
        val backups: List<String> = emptyList(),
        val resolveId: String = ""
    )

    const val MAIN = "Nguồn chính"
    const val OFFICIAL = "Nguồn chính thức của đài"
    const val IPTV_ORG = "Nguồn iptv-org"
    const val SERVER2 = "Server 2 - Coban"
    const val BROWSER = "Radio Browser"
    const val USER = "Nguồn bạn thêm"
    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"

    /** Remote playlists in priority order. */
    @JvmStatic fun playlists(): List<Pair<String, String>> = listOf(
        MAIN to UrlVault.iptvUrl,
        IPTV_ORG to UrlVault.tvBackupUrl,
        SERVER2 to UrlVault.serverTwoIptvUrl
    )

    // ---------- Parsing ----------

    @JvmStatic fun parse(body: String, baseUrl: String, server: String): List<Entry> {
        val trimmed = body.trimStart('﻿', ' ', '\t', '\r', '\n')
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching { parseJson(trimmed, server) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return parseM3u(body, baseUrl, server)
    }

    @JvmStatic fun parseM3u(body: String, baseUrl: String, server: String): List<Entry> {
        val lines = body.lines()
        val epgSources = EpgGuide.sourcesFromHeader(body)
        val result = mutableListOf<Entry>()
        for (index in lines.indices) {
            val metadata = lines[index].trim()
            if (!metadata.startsWith("#EXTINF:", ignoreCase = true)) continue
            var cursor = index + 1
            val urls = mutableListOf<String>()
            var drm = false
            val headers = linkedMapOf<String, String>()
            while (cursor < lines.size) {
                val value = lines[cursor].trim()
                if (value.startsWith("#EXTINF:", ignoreCase = true)) break
                when {
                    value.startsWith("#EXTVLCOPT:http-user-agent=", true) || value.startsWith("#EXTHTTP:User-Agent=", true) ->
                        headers["User-Agent"] = value.substringAfter('=').trim()
                    value.startsWith("#EXTVLCOPT:http-referrer=", true) || value.startsWith("#EXTHTTP:Referer=", true) ->
                        headers["Referer"] = value.substringAfter('=').trim()
                    value.startsWith("#KODIPROP:inputstream.adaptive.license", true) || value.contains("manifest_type=mpd", true) -> drm = true
                }
                PlaylistInput.mediaUrl(value, baseUrl)?.let(urls::add)
                cursor++
            }
            val primary = urls.firstOrNull() ?: continue
            val group = normalizeGroup(PlaylistInput.attribute(metadata, "group-title"))
            val title = PlaylistLabel.title(metadata)
            val lower = (group + " " + title + " " + primary).lowercase(Locale.ROOT)
            val radio = PlaylistInput.attribute(metadata, "radio").equals("true", true) || lower.contains("radio") || primary.lowercase(Locale.ROOT).contains("/radio/")
            result += Entry(title, primary, radio, group, server, headers, drm, PlaylistInput.attribute(metadata, "tvg-id"), epgSources, urls.drop(1).distinct())
        }
        return result
    }

    private fun parseJson(body: String, server: String): List<Entry> {
        val root: Any = if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body)
        val result = mutableListOf<Entry>()
        fun text(o: JSONObject, vararg keys: String): String {
            for (k in keys) { val v = o.optString(k, "").trim(); if (v.isNotBlank() && v != "null") return v }
            return ""
        }
        fun urls(v: Any?): List<String> = when (v) {
            is JSONArray -> (0 until v.length()).mapNotNull { i ->
                when (val item = v.opt(i)) { is JSONObject -> text(item, "url", "src", "uri", "streamUrl", "stream_url"); else -> item?.toString()?.trim() }
            }
            is JSONObject -> listOf(text(v, "url", "src", "uri", "streamUrl", "stream_url"))
            is String -> listOf(v.trim())
            else -> emptyList()
        }.filter { it.startsWith("http://") || it.startsWith("https://") }.distinct()
        fun headers(v: Any?): Map<String, String> {
            val o = v as? JSONObject ?: return emptyMap()
            val out = linkedMapOf<String, String>()
            o.keys().forEach { k ->
                val canonical = when (k.lowercase(Locale.ROOT)) { "user-agent" -> "User-Agent"; "referer" -> "Referer"; "origin" -> "Origin"; else -> null }
                val value = o.optString(k, "").trim()
                if (canonical != null && value.isNotBlank()) out[canonical] = value
            }
            return out
        }
        fun add(o: JSONObject, inheritedGroup: String) {
            if (result.size >= 10_000 || o.optBoolean("isHidden") || o.optBoolean("hidden")) return
            val nested = o.optJSONArray("items") ?: o.optJSONArray("channels")
            val group = text(o, "group", "group-title", "groupTitle", "category", "categoryName").ifBlank { inheritedGroup }
            if (nested != null && nested.length() > 0) { for (i in 0 until nested.length()) nested.optJSONObject(i)?.let { add(it, group) }; return }
            val title = text(o, "title", "name", "channelName", "channel_name", "tvg-name").ifBlank { return }
            val list = (urls(o.opt("urls")) + urls(o.opt("url")) + urls(o.opt("streamUrl")) + urls(o.opt("stream_url")) + urls(o.opt("link"))).distinct()
            val primary = list.firstOrNull() ?: return
            val g = normalizeGroup(group)
            val lower = "$g $title $primary".lowercase(Locale.ROOT)
            val drm = o.optBoolean("requiresDrm") || o.optBoolean("requires_drm") || text(o, "drm", "license_key", "licenseKey", "manifest_type").isNotBlank()
            result += Entry(title, primary, o.optBoolean("radio") || lower.contains("radio"), g, server, headers(o.opt("headers")), drm,
                text(o, "tvg-id", "tvg_id", "tvgId", "epgId", "epg_id"), emptyList(), list.drop(1))
        }
        when (root) {
            is JSONArray -> for (i in 0 until root.length()) root.optJSONObject(i)?.let { add(it, "") }
            is JSONObject -> {
                val channels = root.optJSONArray("channels") ?: root.optJSONObject("data")?.optJSONArray("channels")
                    ?: root.optJSONArray("items") ?: root.optJSONArray("list") ?: root.optJSONArray("data")
                if (channels != null) for (i in 0 until channels.length()) channels.optJSONObject(i)?.let { add(it, text(root, "group", "category")) }
                else add(root, "")
            }
        }
        return result
    }

    @JvmStatic fun normalizeGroup(raw: String): String {
        val compact = raw.trim().replace(Regex("\\s+"), " ")
        if (compact.isBlank()) return "Chưa phân nhóm"
        val aliases = mapOf("chua phan nhom" to "Chưa phân nhóm", "general" to "Tổng hợp", "undefined" to "Chưa phân nhóm",
            "entertainment" to "Giải trí", "news" to "Tin tức", "sports" to "Thể thao", "music" to "Âm nhạc",
            "education" to "Giáo dục", "culture" to "Văn hóa", "radio" to "Radio", "tv" to "Truyền hình")
        return aliases[compact.lowercase(Locale.ROOT)] ?: compact
    }

    /** Official station streams bundled with the app (VOV, VOV Mekong and provincial radios). */
    @JvmStatic fun official(): List<Entry> {
        val labels = mapOf("vov1" to "VOV1", "vov2" to "VOV2", "vov3" to "VOV3", "vov5" to "VOV5",
            "vovgthn" to "VOV Giao thông Hà Nội", "vovgthcm" to "VOV Giao thông Hồ Chí Minh", "vovmekong" to "VOV Mê Công (Mekong)")
        val out = mutableListOf<Entry>()
        UrlVault.officialVovStreams().forEach { (id, url) ->
            val backups = if (id == "vovmekong") listOf(UrlVault.vovMekongBackupUrl) else emptyList()
            out += Entry(labels[id] ?: id.uppercase(Locale.ROOT), url, true, "Radio VOV", OFFICIAL, backups = backups)
        }
        LocalRadioCatalog.channels.forEach {
            val resolve = if (it.id == "vinhlong" || it.id == "nghean") it.id else ""
            out += Entry(it.name, it.url, true, "Radio địa phương", OFFICIAL,
                mapOf("Referer" to it.page, "User-Agent" to BROWSER_UA), backups = it.backupUrls, resolveId = resolve)
        }
        return out
    }

    /** Vietnamese stations from the Radio Browser directory (same API the original app used). */
    @JvmStatic fun radioBrowser(json: String, hiddenUrls: Collection<String>): List<Entry> {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Entry>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val url = o.optString("url_resolved").trim()
            val name = o.optString("name").trim()
            if (url.isEmpty() || name.isEmpty() || url in hiddenUrls || ExcludedRadioChannels.contains(name, true)) continue
            out += Entry(name, url, true, "Radio", BROWSER)
        }
        return out
    }

    // ---------- Identity ----------

    /** Same key = same channel. Radio uses the THGT station id (VOV1, VOH 99.9…); TV the THGT channel identity. */
    private fun legacyKey(name: String, radio: Boolean): String =
        if (radio) "radio:" + RadioStreams.stationId(name) else "tv:" + ChannelListPolicy.identity(name)

    @JvmStatic fun key(name: String, radio: Boolean): String =
        SupplementalCatalog.match(name, "", radio)?.key ?: legacyKey(name, radio)

    @JvmStatic fun restoreIdentity(channel: Channel): Channel {
        if (channel.origin != "catalog") return channel
        val row = SupplementalCatalog.match(channel.name, channel.epgId, channel.radio) ?: return channel
        return Channel(row.key, row.name, row.radio, row.group, channel.sources,
            channel.epgId.ifBlank { row.epgId }, channel.epgUrls, channel.origin)
    }

    @JvmStatic fun matchesQuery(channel: Channel, query: String): Boolean {
        if (SearchText.matches(channel.name + " " + channel.group, query)) return true
        if (channel.origin != "catalog") return false
        val row = SupplementalCatalog.match(channel.name, channel.epgId, channel.radio) ?: return false
        return row.aliases.any { SearchText.matches(it, query) } ||
            SearchText.matches(row.id, query) ||
            key(query, channel.radio) == channel.key
    }

    @JvmStatic fun supplemental(): List<Entry> = SupplementalCatalog.entries()

    @JvmStatic fun migrateKey(oldKey: String): String = SupplementalCatalog.migrateKey(oldKey)

    private fun sourceIdentity(source: Source, radio: Boolean): String =
        if (source.resolveId.isNotBlank()) "resolver:" + source.resolveId
        else if (radio) RadioStreams.feedId(source.url) else source.url

    // ---------- Merge ----------

    /**
     * Lists must be given in priority order. The first list that has a channel names it;
     * every other copy becomes a backup source in the same order.
     */
    @JvmStatic fun build(lists: List<List<Entry>>): List<Channel> {
        class Draft(val key: String, val name: String, val radio: Boolean, val group: String,
            var epgId: String, val epgUrls: LinkedHashSet<String>) {
            val sources = mutableListOf<Source>()
            fun add(s: Source) { if (sources.none { sourceIdentity(it, radio) == sourceIdentity(s, radio) }) sources += s }
        }
        data class Candidate(val raw: Entry, val decision: ChannelListPolicy.Decision,
            val row: SupplementalCatalog.Row?, val sources: List<Source>)
        val candidates = lists.flatten().mapNotNull { raw ->
            if (raw.requiresDrm) return@mapNotNull null
            val decision = ChannelListPolicy.classify(raw.name, raw.group, raw.url, raw.radio) ?: return@mapNotNull null
            if (ExcludedRadioChannels.contains(raw.name, decision.radio)) return@mapNotNull null
            val row = SupplementalCatalog.match(raw.name, raw.epgId, decision.radio)
                ?: SupplementalCatalog.byKey(legacyKey(displayName(raw.name), decision.radio))
            val sources = sourcesOf(raw, decision.radio).filter { source ->
                row == null || SupplementalCatalog.acceptsSource(row, source.url)
            }
            if (sources.isEmpty() && (raw.server != SupplementalCatalog.SERVER || row == null)) return@mapNotNull null
            Candidate(raw, decision, row, sources)
        }
        val knownFeeds = candidates.filter { it.decision.radio && it.row != null }.flatMap { candidate ->
            candidate.sources.filter { it.resolveId.isBlank() && it.url.isNotBlank() }
                .map { RadioStreams.feedId(it.url) to candidate.row!! }
        }.groupBy({ it.first }, { it.second }).mapValues { (_, rows) -> rows.distinctBy { it.id } }
            .filterValues { it.size == 1 }.mapValues { it.value.single() }
        val drafts = linkedMapOf<String, Draft>()
        val feeds = hashMapOf<String, String>()
        for (candidate in candidates) {
            val raw = candidate.raw
            val radio = candidate.decision.radio
            val sources = candidate.sources
            val feed = sources.firstOrNull { it.resolveId.isBlank() && it.url.isNotBlank() }?.let {
                if (radio) RadioStreams.feedId(it.url) else null
            }
            val row = candidate.row ?: feed?.let { knownFeeds[it] }
            val label = row?.name ?: displayName(raw.name)
            val id = row?.key ?: (feed?.let { feeds[it] } ?: legacyKey(label, radio))
            val draft = drafts.getOrPut(id) {
                Draft(id, label, radio, row?.group ?: displayGroup(label, candidate.decision.group, radio),
                    raw.epgId.ifBlank { row?.epgId.orEmpty() }, linkedSetOf())
            }
            if (draft.epgId.isBlank()) draft.epgId = raw.epgId.ifBlank { row?.epgId.orEmpty() }
            draft.epgUrls.addAll(raw.epgUrls)
            sources.forEach(draft::add)
            if (radio) sources.filter { it.resolveId.isBlank() && it.url.isNotBlank() }
                .forEach { feeds.putIfAbsent(RadioStreams.feedId(it.url), id) }
        }
        val collator = Collator.getInstance(Locale("vi", "VN"))
        return drafts.values
            .map { draft ->
                val row = SupplementalCatalog.byKey(draft.key)
                val sources = if (row == null) draft.sources.toList() else draft.sources.filter {
                    SupplementalCatalog.acceptsSource(row, it.url)
                }
                Channel(draft.key, row?.name ?: draft.name, draft.radio, row?.group ?: draft.group, sources,
                    draft.epgId.ifBlank { row?.epgId.orEmpty() }, draft.epgUrls.toList())
            }
            .sortedWith(compareBy<Channel>({ groupRank(it.group, it.radio) }, { it.group.lowercase(Locale.ROOT) })
                .thenComparator { a, b -> natural(a.name, b.name, collator) })
    }

    private fun sourcesOf(e: Entry, radio: Boolean): List<Source> {
        val urls = (listOf(e.url) + e.backups).distinct()
        val out = mutableListOf<Source>()
        urls.forEachIndexed { i, original ->
            if (original.isBlank()) return@forEachIndexed
            val url = if (radio) RadioStreams.replacement(original) else original
            val referer = if (radio) officialReferer(url) else null
            val headers = if (referer != null) e.headers + mapOf("Referer" to referer, "User-Agent" to BROWSER_UA) else e.headers
            val server = if (i == 0) e.server else e.server + " (dự phòng)"
            out += Source(url, server, headers, if (i == 0) e.resolveId else "")
            if (radio) RadioSourceRefresh.alternatives(url).forEach { out += Source(it, e.server + " (dự phòng)", headers) }
        }
        return out.distinctBy { sourceIdentity(it, radio) }
    }

    private fun officialReferer(url: String): String? = when {
        url.contains("118.107.85.5:1935/radio/dongnai_aac/") -> "https://baodongnai.com.vn/"
        url.contains("/THDTR/thdtradio/") || url.contains("/thdtradio/thdtradio/") -> "https://thdt.vn/"
        url.contains("tv.angiangtv.vn/") -> "https://angiangtv.vn/"
        url.contains("live.canthotv.vn/") -> "https://canthotv.vn/"
        url.contains("daknong_radio/") -> "https://lamdongtv.vn/"
        url.contains("/voht/") -> "https://baohatinh.vn/"
        else -> null
    }

    @JvmField val TV_GROUPS = listOf("VTV", "HTV", "VTVcab", "SCTV", "Thiết yếu", "Địa phương", "Thể thao", "Phim & giải trí",
        "Thiếu nhi & giáo dục", "Sự kiện trực tiếp", "Quốc tế", "Kênh khác", "Kênh của bạn")
    @JvmField val RADIO_GROUPS = listOf("VOV", "VOH", "Radio địa phương", "Radio quốc tế", "Kênh của bạn")
    private val tvOrder = TV_GROUPS
    private val radioOrder = RADIO_GROUPS
    private val noise = Regex("\\s*[(\\[]\\s*(\\d{3,4}[pi]|not 24/7|geo-blocked)\\s*[)\\]]", RegexOption.IGNORE_CASE)
    private val pressSuffix = Regex("\\s+[-–|]\\s+Báo( và PTTH)?\\b.*$", RegexOption.IGNORE_CASE)

    /** Short name for the list: no resolution tags, no "– Báo và PTTH …" suffix, no international topic. */
    @JvmStatic fun displayName(raw: String): String {
        var n = ChannelListPolicy.baseName(raw).replace(noise, "").replace(pressSuffix, "").replace(Regex("\\s+"), " ").trim()
        // iptv-org thêm "Asia Vietnam" vào tên kênh quốc tế: bỏ đi để gộp với cùng kênh ở danh sách khác
        n = n.replace(Regex("(\\s+Asia)?\\s+Vietnam$"), "").replace(Regex("^(HBO|Cinemax|AXN)\\s+Asia$"), "$1")
        if (SearchText.normalize(n).replace(" ", "").startsWith("anninhtv")) n = "ANTV" + n.substring(n.indexOf("TV", ignoreCase = true) + 2)
        return n.trim().ifBlank { raw.trim() }
    }

    /** One group per channel, without overlapping categories (Kids / Animation;Kids, Movies / Movies;Series…). */
    @JvmStatic fun displayGroup(name: String, raw: String, radio: Boolean): String {
        val n = SearchText.normalize(name)
        val c = n.replace(" ", "")
        val g = SearchText.normalize(raw)
        fun has(vararg words: String) = words.any { w -> (" $n ").contains(" $w ") || (" $n ").contains(" $w") && w.length > 4 }
        if (radio) return when {
            c.startsWith("vov") -> "VOV"
            c.startsWith("voh") -> "VOH"
            g.contains("quoc te") -> "Radio quốc tế"
            else -> "Radio địa phương"
        }
        when (g) {
            "vtv" -> return "VTV"
            "htv" -> return "HTV"
            "vtvcab" -> return "VTVcab"
            "sctv" -> return "SCTV"
            "thiet yeu" -> return "Thiết yếu"
            "dia phuong" -> return "Địa phương"
        }
        return when {
            Regex("^vtv\\d").containsMatchIn(c) || c.startsWith("vietnamtoday") -> "VTV"
            c.startsWith("htv") -> "HTV"
            c.startsWith("sctv") -> "SCTV"
            Regex("^on[a-z]").containsMatchIn(c) && !g.contains("quoc te") -> "VTVcab"
            has("antv", "an ninh", "qpvn", "quoc phong", "vnews", "nhan dan", "quoc hoi") -> "Thiết yếu"
            g.contains("quoc te") || g == "shop" -> "Quốc tế"
            g.contains("live events") -> "Sự kiện trực tiếp"
            c.startsWith("hanoitv") -> "Địa phương"
            has("sport", "sports", "the thao", "golf", "tennis", "bundesliga", "c1", "c2", "c3", "cong thuc 1", "bong da") || g.contains("sport") || g.contains("the thao") -> "Thể thao"
            has("kids", "cartoon", "cbeebies", "babytv", "thieu nhi", "hoat hinh", "doraemon", "anime", "da vinci") || g.contains("kids") || g.contains("animation") || g.contains("giao duc") -> "Thiếu nhi & giáo dục"
            g.contains("su kien") && !has("phim", "drama", "hai", "movie") -> "Sự kiện trực tiếp"
            g.contains("movie") || g.contains("series") || g.contains("giai tri") || g.contains("entertainment") || g.contains("am nhac") || g.contains("music") ||
                g.contains("cooking") || g.contains("outdoor") || has("phim", "movie", "movies", "drama", "music", "cinema", "hbo", "axn", "hai", "hanh dong", "mr bean") -> "Phim & giải trí"
            RadioDirectory.province(name) != null -> "Địa phương"
            else -> "Kênh khác"
        }
    }
    private fun groupRank(group: String, radio: Boolean): Int {
        val order = if (radio) radioOrder else tvOrder
        val i = order.indexOf(group)
        return if (i >= 0) i else order.size + if (group.startsWith("Kênh quốc tế") || group.startsWith("Radio quốc tế")) 1 else 0
    }

    /** "VTV2" before "VTV10". */
    @JvmStatic fun natural(a: String, b: String, collator: Collator = Collator.getInstance(Locale("vi", "VN"))): Int {
        val ra = Regex("^(\\D*?)(\\d+)").find(a); val rb = Regex("^(\\D*?)(\\d+)").find(b)
        if (ra != null && rb != null && ra.groupValues[1].equals(rb.groupValues[1], true)) {
            val na = ra.groupValues[2].toBigInteger(); val nb = rb.groupValues[2].toBigInteger()
            if (na != nb) return na.compareTo(nb)
        }
        return collator.compare(a, b)
    }

    /** Groups that exist in a list, in display order. */
    @JvmStatic fun groups(channels: List<Channel>): List<String> = channels.map { it.group }.distinct()

    /** Puts the source that played last time first, keeping the rest in order. */
    @JvmStatic fun preferFirst(sources: List<Source>, url: String?): List<Source> {
        if (url.isNullOrBlank()) return sources
        val hit = sources.firstOrNull { it.url == url } ?: return sources
        return listOf(hit) + sources.filter { it !== hit }
    }

    /** Adds the user's own channels: a name that matches a catalog channel becomes an extra source of it. */
    @JvmStatic fun withUser(catalog: List<Channel>, user: List<Pair<String, String>>, radio: Boolean, origin: String): List<Channel> {
        val out = catalog.filterNot(ExcludedRadioChannels::contains).toMutableList()
        for ((name, url) in user) {
            if (url.isBlank() || ExcludedRadioChannels.contains(name, radio)) continue
            val k = key(name, radio)
            val at = out.indexOfFirst { it.key == k }
            val source = Source(url.trim(), USER)
            if (at >= 0) {
                val c = out[at]
                if (c.sources.none { it.url == source.url }) out[at] = c.withSources(c.sources + source)
            } else out += Channel(k, name, radio, "Kênh của bạn", listOf(source), origin = origin)
        }
        return out
    }
}
