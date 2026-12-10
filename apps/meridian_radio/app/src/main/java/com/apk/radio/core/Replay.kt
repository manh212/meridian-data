package com.apk.radio.core

import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * "Nghe lại" & Podcast đài Việt Nam:
 * - VOV Giao thông: liên kết trực tiếp từ nghelai.vovgiaothong.vn
 * - VOH: lấy tệp âm thanh từ trang chương trình voh.com.vn
 * - VOV1 / VOV2 / VOV3 / VOV5 & chuyên mục nổi bật (Đọc truyện đêm khuya, Thời sự, Cửa sổ tình yêu,
 *   Bạn hãy nói với chúng tôi): trích xuất liên kết âm thanh chính thức từ cổng VOV/VOH.
 */
object Replay {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    data class FeaturedShow(
        val id: String,
        val title: String,
        val station: String,
        val pageUrl: String,
        val description: String
    )

    data class Episode(
        val title: String,
        val audioUrl: String,
        val dateLabel: String = ""
    )

    @JvmStatic
    fun featuredShows(): List<FeaturedShow> = listOf(
        FeaturedShow("vov2_doctruyen", "Đọc truyện đêm khuya", "VOV2",
            "https://vov2.vov.vn/van-hoa-giai-tri/doc-truyen-dem-khuya",
            "Chuyên mục đọc truyện văn học nổi tiếng phát sóng hằng đêm trên VOV2."),
        FeaturedShow("vov1_thoisu", "Thời sự tổng hợp", "VOV1",
            "https://vov1.vov.vn/thoi-su",
            "Bản tin Thời sự chính luận, trong nước và quốc tế của Đài Tiếng nói Việt Nam VOV1."),
        FeaturedShow("vov2_cuaso", "Cửa sổ tình yêu", "VOV2",
            "https://vov2.vov.vn/gia-dinh-xa-hoi/cua-so-tinh-yeu",
            "Chương trình tư vấn tâm lý, tình cảm và sức khỏe gia đình trên VOV2."),
        FeaturedShow("vov2_banhaynoi", "Bạn hãy nói với chúng tôi", "VOV2",
            "https://vov2.vov.vn/gia-dinh-xa-hoi/ban-hay-noi-voi-chung-toi",
            "Tâm sự, chia sẻ cùng thính giả của VOV2."),
        FeaturedShow("vov3_amnhac", "Âm nhạc & Ca khúc", "VOV3",
            "https://vov3.vov.vn/",
            "Hệ Âm nhạc - Thông tin - Giải trí VOV3."),
        FeaturedShow("vov5_doingoai", "Phát thanh Đối ngoại", "VOV5",
            "https://vovworld.vn/vi-VN.html",
            "Bản tin và chuyên mục văn hóa Việt Nam từ VOV5."),
        FeaturedShow("voh_doctruyen", "Đọc truyện đêm khuya (VOH)", "VOH FM 99.9",
            "https://voh.com.vn/radio/doc-truyen-dem-khuya-40.html",
            "Chuyên mục đọc truyện đêm khuya của Đài Tiếng nói Nhân dân TP.HCM.")
    )

    fun available(p: EpgGuide.Programme, now: Long = System.currentTimeMillis()) = p.replay.isNotBlank() && p.stop <= now

    /** Playable addresses, best first. Uses the network: call it off the main thread. */
    @JvmStatic fun resolve(p: EpgGuide.Programme): List<String> {
        val r = p.replay
        if (r.startsWith("https://nghelai.vovgiaothong.vn/")) return vovTrafficVariants(r)
        if (r.startsWith("voh:")) {
            val page = PublicHttp.text("https://voh.com.vn" + r.removePrefix("voh:"))
            val episode = vohEpisode(page, p.start) ?: return emptyList()
            return listOfNotNull(vohAudio(PublicHttp.text(episode)))
        }
        if (r.startsWith("https://") && isVovHost(r)) {
            return extractAudioUrls(PublicHttp.text(r), r)
        }
        return emptyList()
    }

    /** Tải danh sách tập mới nhất từ một chuyên mục Nghe lại / Podcast (chạy trên luồng nền). */
    @JvmStatic fun loadShowEpisodes(show: FeaturedShow): List<Episode> {
        val body = runCatching { PublicHttp.text(show.pageUrl) }.getOrNull() ?: return emptyList()
        // Trường hợp trang VOH Next.js
        if (isVoh(show.pageUrl)) {
            val out = mutableListOf<Episode>()
            runCatching {
                val list = nextData(body).optJSONObject("radioList")?.optJSONArray("data") ?: return@runCatching
                for (i in 0 until minOf(list.length(), 15)) {
                    val o = list.optJSONObject(i) ?: continue
                    val title = o.optString("title").ifBlank { show.title }
                    val slug = o.optString("slug")
                    val audio = o.optString("audioUrl")
                    val date = o.optString("broadcastTime").take(16).replace('T', ' ')
                    if (isVoh(audio)) {
                        out.add(Episode(title, audio, date))
                    } else if (isVoh(slug)) {
                        out.add(Episode(title, "voh_ep:$slug", date))
                    }
                }
            }
            if (out.isNotEmpty()) return out
        }
        // Trích xuất trực tiếp audio/mp3/m4a/m3u8 hoặc bài viết có âm thanh trên trang VOV
        val direct = extractAudioUrls(body, show.pageUrl)
        if (direct.isNotEmpty()) {
            return direct.take(15).mapIndexed { idx, url ->
                Episode("${show.title} - Tập ${idx + 1}", url, show.station)
            }
        }
        val doc = Jsoup.parse(body, show.pageUrl)
        val out = mutableListOf<Episode>()
        val seen = linkedSetOf<String>()
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href")
            val text = a.text().trim()
            if (text.length < 12 || href.isBlank() || !seen.add(href)) continue
            if (isVovHost(href) && (href.endsWith(".vov") || href.endsWith(".html") || href.contains("-post"))) {
                out.add(Episode(text, "page:$href", show.station))
                if (out.size >= 15) break
            }
        }
        return out
    }

    /** Giải mã URL phát thực tế cho một tập Podcast/Nghe lại (hỗ trợ cả link trực tiếp và link trang). */
    @JvmStatic fun resolveEpisodeAudio(episode: Episode): List<String> {
        val raw = episode.audioUrl
        if (raw.startsWith("voh_ep:")) {
            val url = raw.removePrefix("voh_ep:")
            val html = runCatching { PublicHttp.text(url) }.getOrNull() ?: return emptyList()
            return listOfNotNull(runCatching { vohAudio(html) }.getOrNull())
        }
        if (raw.startsWith("page:")) {
            val url = raw.removePrefix("page:")
            val html = runCatching { PublicHttp.text(url) }.getOrNull() ?: return emptyList()
            return extractAudioUrls(html, url)
        }
        return listOf(raw)
    }

    @JvmStatic fun extractAudioUrls(html: String, baseUrl: String): List<String> {
        val out = linkedSetOf<String>()
        val doc = Jsoup.parse(html, baseUrl)
        for (el in doc.select("audio[src], source[src], [data-src], [data-audio]")) {
            for (attr in listOf("abs:src", "src", "data-src", "data-audio")) {
                val v = el.attr(attr).trim()
                if (looksLikeAudio(v)) out.add(v)
            }
        }
        val regex = Regex("https?://[^\"'\\s<>]+\\.(?:mp3|m4a|aac|m3u8)(?:\\?[^\"'\\s<>]*)?", RegexOption.IGNORE_CASE)
        for (m in regex.findAll(html)) {
            out.add(m.value.replace("\\/", "/"))
        }
        return out.toList()
    }

    private fun looksLikeAudio(url: String): Boolean {
        val low = url.lowercase()
        return (low.startsWith("https://") || low.startsWith("http://")) &&
            (low.contains(".mp3") || low.contains(".m4a") || low.contains(".aac") || low.contains(".m3u8"))
    }

    /** The station's page names some files with a trailing "_000" and some without; try the given one first. */
    @JvmStatic fun vovTrafficVariants(url: String): List<String> {
        if (!url.endsWith(".mp4")) return listOf(url)
        val other = if (url.endsWith("_000.mp4")) url.removeSuffix("_000.mp4") + ".mp4" else url.removeSuffix(".mp4") + "_000.mp4"
        return listOf(url, other)
    }

    private fun nextData(body: String): JSONObject {
        val raw = Jsoup.parse(body).selectFirst("script#__NEXT_DATA__")?.data() ?: error("Thiếu dữ liệu trang VOH")
        return JSONObject(raw).getJSONObject("props").getJSONObject("pageProps").getJSONObject("pageData")
    }

    /** Episode page whose broadcast time is closest to the programme start (within 20 minutes). */
    @JvmStatic fun vohEpisode(categoryPage: String, start: Long): String? {
        val list = nextData(categoryPage).optJSONObject("radioList")?.optJSONArray("data") ?: return null
        var best: String? = null
        var bestGap = 20 * 60_000L
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val at = runCatching { LocalDateTime.parse(o.getString("broadcastTime")).atZone(zone).toInstant().toEpochMilli() }.getOrNull() ?: continue
            val slug = o.optString("slug")
            if (!isVoh(slug)) continue
            val gap = kotlin.math.abs(at - start)
            if (gap <= bestGap) { bestGap = gap; best = slug }
        }
        return best
    }

    @JvmStatic fun vohAudio(episodePage: String): String? {
        val url = nextData(episodePage).optJSONObject("radioDetail")?.optString("audioUrl").orEmpty()
        return url.takeIf { isVoh(it) }
    }

    private fun isVoh(url: String) = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.userInfo == null && (u.host == "voh.com.vn" || u.host.endsWith(".voh.com.vn"))
    }.getOrDefault(false)

    private fun isVovHost(url: String) = runCatching {
        val u = URI(url)
        val h = u.host?.lowercase().orEmpty()
        (u.scheme == "https" || u.scheme == "http") && u.userInfo == null &&
            (h == "vov.vn" || h.endsWith(".vov.vn") || h == "vovworld.vn" || h.endsWith(".vovworld.vn")
                || h == "vovlive.vn" || h.endsWith(".vovlive.vn"))
    }.getOrDefault(false)
}
