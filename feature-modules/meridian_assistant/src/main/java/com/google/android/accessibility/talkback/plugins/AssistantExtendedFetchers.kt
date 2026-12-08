package com.google.android.accessibility.talkback.plugins

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.DecimalFormat
import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

/**
 * Live fetchers for Meridian Assistant so users can ask directly by voice for
 * fuel prices, horoscope, TV schedule, stocks, power outages, savings interest,
 * news briefs, lottery, football, Wikipedia, and nearby places/bus stops
 * even without pinning any widget to the home screen.
 */
internal object AssistantExtendedFetchers {

  private const val UA_MOBILE =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"
  private const val UA_WIKI =
    "MeridianLauncher/1.3 (https://github.com/manh212/meridian-data; Android)"

  private val ZODIAC = listOf(
    "Bạch Dương" to listOf("bach duong"),
    "Kim Ngưu" to listOf("kim nguu"),
    "Song Tử" to listOf("song tu"),
    "Cự Giải" to listOf("cu giai"),
    "Sư Tử" to listOf("su tu"),
    "Xử Nữ" to listOf("xu nu"),
    "Thiên Bình" to listOf("thien binh"),
    "Bọ Cạp" to listOf("bo cap", "thien yet", "ho cap"),
    "Nhân Mã" to listOf("nhan ma"),
    "Ma Kết" to listOf("ma ket"),
    "Bảo Bình" to listOf("bao binh"),
    "Song Ngư" to listOf("song ngu"),
  )

  private val NEWS_FEEDS = listOf(
    Triple("Tin mới nhất", listOf("tin moi"), "https://vnexpress.net/rss/tin-moi-nhat.rss"),
    Triple("Thời sự", listOf("thoi su"), "https://vnexpress.net/rss/thoi-su.rss"),
    Triple("Thế giới", listOf("the gioi", "quoc te"), "https://vnexpress.net/rss/the-gioi.rss"),
    Triple("Kinh doanh", listOf("kinh doanh", "kinh te"), "https://vnexpress.net/rss/kinh-doanh.rss"),
    Triple("Công nghệ", listOf("cong nghe", "so hoa"), "https://vnexpress.net/rss/so-hoa.rss"),
    Triple("Sức khỏe", listOf("suc khoe", "y te"), "https://vnexpress.net/rss/suc-khoe.rss"),
    Triple("Đời sống", listOf("doi song", "gia dinh"), "https://vnexpress.net/rss/gia-dinh.rss"),
    Triple("Thể thao", listOf("the thao"), "https://vnexpress.net/rss/the-thao.rss"),
  )

  fun fold(value: String?): String {
    val s = Normalizer.normalize((value ?: "").lowercase(Locale.ROOT), Normalizer.Form.NFD)
      .replace(Regex("\\p{M}+"), "")
      .replace('đ', 'd')
    return s.replace(Regex("[^a-z0-9]+"), " ").trim()
  }

  private fun stripTags(html: String?): String {
    if (html.isNullOrEmpty()) return ""
    return html
      .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
      .replace(Regex("<[^>]+>"), " ")
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .replace("&#x27;", "'")
      .replace(Regex("\\s+"), " ")
      .trim()
  }

  private fun httpGet(urlStr: String, ua: String = UA_MOBILE): String {
    val conn = URL(urlStr).openConnection() as HttpURLConnection
    conn.connectTimeout = 12_000
    conn.readTimeout = 16_000
    conn.instanceFollowRedirects = true
    conn.setRequestProperty("User-Agent", ua)
    conn.setRequestProperty("Accept", "text/html,application/json,application/xml;q=0.9,*/*;q=0.8")
    conn.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.7")
    try {
      val code = conn.responseCode
      if (code !in 200..299) throw IllegalStateException("HTTP $code")
      BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { br ->
        val sb = StringBuilder()
        val buf = CharArray(8192)
        while (true) {
          val n = br.read(buf)
          if (n == -1) break
          if (sb.length + n > 6 * 1024 * 1024) break
          sb.append(buf, 0, n)
        }
        return sb.toString()
      }
    } finally {
      conn.disconnect()
    }
  }

  private fun httpPostForm(urlStr: String, body: String): String {
    val conn = URL(urlStr).openConnection() as HttpURLConnection
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.connectTimeout = 10_000
    conn.readTimeout = 15_000
    conn.setRequestProperty("User-Agent", UA_WIKI)
    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
    conn.outputStream.use { os: OutputStream -> os.write(body.toByteArray(StandardCharsets.UTF_8)) }
    try {
      val code = conn.responseCode
      if (code !in 200..299) throw IllegalStateException("HTTP $code")
      BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { br ->
        return br.readText()
      }
    } finally {
      conn.disconnect()
    }
  }

  private fun getBaoMoiContent(url: String): JSONObject {
    val html = httpGet(url, UA_MOBILE)
    val m = Pattern.compile(
      "<script[^>]*id=[\"']__NEXT_DATA__[\"'][^>]*>(.*?)</script>",
      Pattern.CASE_INSENSITIVE or Pattern.DOTALL,
    ).matcher(html)
    if (!m.find()) throw IllegalStateException("Nguồn Báo Mới chưa trả về dữ liệu.")
    val next = JSONObject(m.group(1) ?: "")
    val content = next.optJSONObject("props")
      ?.optJSONObject("pageProps")
      ?.optJSONObject("resp")
      ?.optJSONObject("data")
      ?.optJSONObject("content")
      ?: throw IllegalStateException("Không đọc được dữ liệu từ Báo Mới.")
    return content
  }

  private fun formatPrice(raw: Any?): String {
    if (raw == null || raw === JSONObject.NULL) return "chưa rõ"
    val s = raw.toString().trim()
    if (s.isEmpty() || s == "0") return "chưa rõ"
    val num = s.replace(",", "").replace(".", "").toDoubleOrNull()
    return if (num != null && num > 0) DecimalFormat("#,###").format(Math.round(num)) + " đồng" else s
  }

  fun fetchFuel(): String {
    val data = getBaoMoiContent("https://baomoi.com/tien-ich-gia-xang-dau.epi")
    val rows = data.optJSONArray("entries") ?: throw IllegalStateException("Chưa có bảng giá xăng dầu.")
    val parts = mutableListOf<String>()
    for (i in 0 until rows.length()) {
      val row = rows.optJSONObject(i) ?: continue
      val name = row.optString("name", "").trim()
      val r1 = formatPrice(row.opt("priceRegionOne"))
      if (name.isNotEmpty()) parts.add("$name vùng 1 giá $r1")
      if (parts.size >= 4) break
    }
    if (parts.isEmpty()) throw IllegalStateException("Bảng giá xăng dầu đang trống.")
    val updated = data.optString("lastUpdateTime", "").trim()
    val suffix = if (updated.isNotEmpty()) " (cập nhật $updated)" else ""
    return "Giá xăng dầu hôm nay$suffix: ${parts.joinToString("; ")}. Nguồn Báo Mới."
  }

  fun detectZodiacIndex(norm: String, defaultIdx: Int): Int {
    for ((i, pair) in ZODIAC.withIndex()) {
      if (pair.second.any { norm.contains(it) }) return i
    }
    return defaultIdx.coerceIn(0, ZODIAC.lastIndex)
  }

  fun fetchHoroscope(signIndex: Int): String {
    val idx = signIndex.coerceIn(0, ZODIAC.lastIndex)
    val (wantedName, aliases) = ZODIAC[idx]
    val data = getBaoMoiContent("https://baomoi.com/tien-ich-tu-vi-cung-hoang-dao.epi")
    val rows = data.optJSONArray("entries") ?: throw IllegalStateException("Chưa có dữ liệu tử vi.")
    var chosenName = wantedName
    var chosenBody = ""
    for (i in 0 until rows.length()) {
      val row = rows.optJSONObject(i) ?: continue
      val n = row.optString("name", row.optString("shortName", "")).trim()
      val body = stripTags(row.optString("content", ""))
      if (body.isEmpty()) continue
      val nf = fold(n)
      if (aliases.any { nf.contains(it) } || (chosenBody.isEmpty() && i == idx)) {
        chosenName = n.ifEmpty { wantedName }
        chosenBody = body
        if (aliases.any { nf.contains(it) }) break
      }
    }
    if (chosenBody.isEmpty()) {
      val first = rows.optJSONObject(0)
      chosenName = first?.optString("name", wantedName).orEmpty().ifEmpty { wantedName }
      chosenBody = stripTags(first?.optString("content", ""))
    }
    if (chosenBody.isEmpty()) throw IllegalStateException("Nội dung tử vi hôm nay trống.")
    val speakBody = if (chosenBody.length > 360) chosenBody.substring(0, 357) + "..." else chosenBody
    return "Tử vi $chosenName hôm nay: $speakBody"
  }

  fun fetchStocks(): String {
    val parts = mutableListOf<String>()
    runCatching {
      val data = getBaoMoiContent("https://baomoi.com/tien-ich-gia-chung-khoan.epi")
      val boards = data.optJSONArray("boards")
      if (boards != null) {
        for (i in 0 until minOf(3, boards.length())) {
          val b = boards.optJSONObject(i) ?: continue
          val name = b.optString("displayName", "").trim()
          val idx = b.optString("Index", "").trim()
          val pct = b.optString("percentChange", "").trim()
          if (name.isNotEmpty() && idx.isNotEmpty()) {
            parts.add("$name đạt $idx điểm" + if (pct.isNotEmpty()) " ($pct%)" else "")
          }
        }
      }
    }
    if (parts.isEmpty()) {
      val root = JSONObject(httpGet("https://finfo-api.vndirect.com.vn/v4/vnmarket_prices?sort=date&size=5&q=code:VNINDEX,HNX,UPCOM"))
      val arr = root.optJSONArray("data")
      if (arr != null) {
        for (i in 0 until minOf(3, arr.length())) {
          val it = arr.getJSONObject(i)
          val code = it.optString("code", "")
          val close = it.optDouble("close", it.optDouble("index", 0.0))
          val pct = it.optDouble("pctChange", 0.0)
          if (close > 0) parts.add(String.format(Locale.US, "%s %.2f điểm (%+.2f%%)", code, close, pct))
        }
      }
    }
    if (parts.isEmpty()) throw IllegalStateException("Chưa tải được chỉ số chứng khoán.")
    return "Chỉ số chứng khoán hôm nay: ${parts.joinToString("; ")}."
  }

  fun fetchTv(channelInput: String): String {
    val wanted = channelInput.trim().ifEmpty { "VTV1" }
    val wantedFold = fold(wanted).replace(" ", "")
    val index = getBaoMoiContent("https://baomoi.com/tien-ich-lich-truyen-hinh.epi")
    val boards = index.optJSONArray("boards") ?: throw IllegalStateException("Chưa tải được danh sách kênh.")
    var slug = ""
    var display = wanted
    for (i in 0 until boards.length()) {
      val b = boards.optJSONObject(i) ?: continue
      val s = b.optString("shortName", "").trim()
      val d = b.optString("displayName", "").trim()
      if (slug.isEmpty()) { slug = s; display = d }
      if (fold(s).replace(" ", "") == wantedFold || fold(d).replace(" ", "").contains(wantedFold)) {
        slug = s
        display = d.ifEmpty { wanted }
        break
      }
    }
    val data = getBaoMoiContent("https://baomoi.com/tien-ich-lich-truyen-hinh-$slug.epi")
    val active = data.optJSONObject("activeBoard")
    val rows = active?.optJSONArray("entries") ?: data.optJSONArray("entries")
      ?: throw IllegalStateException("Kênh $display chưa có lịch phát sóng.")
    val progs = mutableListOf<String>()
    for (i in 0 until minOf(5, rows.length())) {
      val r = rows.optJSONObject(i) ?: continue
      val time = r.optString("id", "").trim()
      val name = r.optString("name", "").trim()
      if (name.isNotEmpty()) progs.add(if (time.isEmpty()) name else "$time $name")
    }
    if (progs.isEmpty()) throw IllegalStateException("Lịch kênh $display đang trống.")
    return "Lịch phát sóng $display hôm nay: ${progs.joinToString("; ")}."
  }

  fun fetchOutages(province: String): String {
    var slug = fold(province).replace(' ', '-').replaceFirst(Regex("^(tinh|thanh-pho|tp)-"), "")
    slug = when (slug) {
      "ho-chi-minh", "hcm", "sai-gon" -> "thanh-pho-ho-chi-minh"
      "hue" -> "thua-thien-hue"
      "" -> "ha-noi"
      else -> slug
    }
    val html = httpGet("https://lichcupdien.org/lich-cup-dien-$slug")
    val items = mutableListOf<String>()
    val m = Pattern.compile("(?is)<div[^>]*class=\"[^\"]*lcd_item[^\"]*\"[^>]*>(.*?)</div>\\s*</div>").matcher(html)
    while (m.find() && items.size < 3) {
      val c = stripTags(m.group(1))
      if (c.isNotEmpty()) items.add(c)
    }
    return if (items.isEmpty()) {
      "Lịch cắt điện $province: hiện chưa ghi nhận thông báo cắt điện mới. Tổng đài EVN là 1558."
    } else {
      "Lịch cắt điện $province: ${items.joinToString(" ; ")}."
    }
  }

  fun fetchInterest(): String {
    val urls = listOf(
      "https://m.cafef.vn/du-lieu/lai-suat-ngan-hang.chn",
      "https://s.cafef.vn/lai-suat-ngan-hang.chn",
    )
    val rows = mutableListOf<String>()
    for (url in urls) {
      runCatching {
        val html = httpGet(url)
        val trM = Pattern.compile("(?is)<tr[^>]*>(.*?)</tr>").matcher(html)
        while (trM.find() && rows.size < 5) {
          val cells = mutableListOf<String>()
          val tdM = Pattern.compile("(?is)<t[dh][^>]*>(.*?)</t[dh]>").matcher(trM.group(1) ?: "")
          while (tdM.find()) {
            val c = stripTags(tdM.group(1))
            if (c.isNotEmpty()) cells.add(c)
          }
          if (cells.size >= 5) {
            val bank = cells[0]
            val low = bank.lowercase(Locale.ROOT)
            if (low.contains("ngân hàng") || low.contains("kỳ hạn") || bank.length < 2) continue
            val m6 = cells.getOrNull(3).orEmpty()
            val m12 = cells.getOrNull(5) ?: cells.last()
            if (m6.any(Char::isDigit) || m12.any(Char::isDigit)) {
              rows.add("$bank kỳ hạn 6 tháng $m6%, 12 tháng $m12%")
            }
          }
        }
      }
      if (rows.size >= 3) break
    }
    if (rows.isEmpty()) throw IllegalStateException("Chưa tải được bảng lãi suất ngân hàng.")
    return "Lãi suất tiết kiệm tham khảo: ${rows.joinToString("; ")}."
  }

  fun fetchNewsBrief(norm: String): String {
    val chosen = NEWS_FEEDS.firstOrNull { (_, keys, _) -> keys.any { norm.contains(it) } } ?: NEWS_FEEDS[0]
    val xml = httpGet(chosen.third)
    val titles = mutableListOf<String>()
    val itemM = Pattern.compile("(?is)<item>(.*?)</item>").matcher(xml)
    while (itemM.find() && titles.size < 5) {
      val tm = Pattern.compile("(?is)<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</title>").matcher(itemM.group(1) ?: "")
      if (tm.find()) {
        val t = stripTags(tm.group(1))
        if (t.isNotEmpty()) titles.add(t)
      }
    }
    if (titles.isEmpty()) throw IllegalStateException("Chưa tải được tin tức.")
    val numbered = titles.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString(". ")
    return "Điểm tin ${chosen.first} từ VnExpress: $numbered."
  }

  fun fetchLottery(norm: String): String {
    val (region, url) = when {
      norm.contains("mien nam") || norm.contains("xsmn") -> "Miền Nam" to "https://xskt.com.vn/rss-feed/mien-nam-xsmn.rss"
      norm.contains("mien trung") || norm.contains("xsmt") -> "Miền Trung" to "https://xskt.com.vn/rss-feed/mien-trung-xsmt.rss"
      else -> "Miền Bắc" to "https://xskt.com.vn/rss-feed/mien-bac-xsmb.rss"
    }
    val xml = httpGet(url)
    val itemM = Pattern.compile("(?is)<item>(.*?)</item>").matcher(xml)
    if (!itemM.find()) throw IllegalStateException("Chưa có dữ liệu xổ số $region.")
    val block = itemM.group(1) ?: ""
    val tm = Pattern.compile("(?is)<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</title>").matcher(block)
    val dm = Pattern.compile("(?is)<description>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</description>").matcher(block)
    val title = if (tm.find()) stripTags(tm.group(1)) else "Xổ số $region"
    val desc = if (dm.find()) stripTags(dm.group(1)) else ""
    val clean = if (desc.length > 260) desc.substring(0, 257) + "..." else desc
    return "$title: $clean"
  }

  fun fetchFootball(): String {
    val leagues = listOf("eng.1" to "Ngoại hạng Anh", "uefa.champions" to "Cúp C1")
    val lines = mutableListOf<String>()
    for ((code, label) in leagues) {
      runCatching {
        val events = JSONObject(httpGet("https://site.api.espn.com/apis/site/v2/sports/soccer/$code/scoreboard")).optJSONArray("events")
        if (events != null) {
          for (i in 0 until minOf(3, events.length())) {
            val ev = events.getJSONObject(i)
            val comp = ev.optJSONArray("competitions")?.optJSONObject(0)
            val teams = comp?.optJSONArray("competitors")
            if (teams != null && teams.length() == 2) {
              val t1 = teams.getJSONObject(0).getJSONObject("team").optString("shortDisplayName", "")
              val s1 = teams.getJSONObject(0).optString("score", "0")
              val t2 = teams.getJSONObject(1).getJSONObject("team").optString("shortDisplayName", "")
              val s2 = teams.getJSONObject(1).optString("score", "0")
              val st = comp.optJSONObject("status")?.optJSONObject("type")?.optString("shortDetail", "").orEmpty()
              lines.add("$label: $t1 $s1 - $s2 $t2 ($st)")
            }
          }
        }
      }
    }
    return if (lines.isNotEmpty()) {
      "Bóng đá hôm nay: ${lines.joinToString("; ")}."
    } else {
      fetchNewsBrief("the thao")
    }
  }

  fun fetchWiki(query: String): String {
    val q = query.trim().ifEmpty { "Việt Nam" }
    val searchUrl = "https://vi.wikipedia.org/w/api.php?action=opensearch&limit=1&namespace=0&format=json&search=" +
      URLEncoder.encode(q, "UTF-8")
    val sr = JSONArray(httpGet(searchUrl, UA_WIKI))
    val titles = sr.optJSONArray(1)
    val best = if (titles != null && titles.length() > 0) titles.getString(0) else q
    val sumUrl = "https://vi.wikipedia.org/api/rest_v1/page/summary/" + URLEncoder.encode(best.replace(' ', '_'), "UTF-8")
    val obj = JSONObject(httpGet(sumUrl, UA_WIKI))
    val title = obj.optString("title", best)
    val extract = obj.optString("extract", "").trim()
    if (extract.isEmpty()) throw IllegalStateException("Không tìm thấy bài viết Wikipedia cho $q.")
    val clipped = if (extract.length > 360) extract.substring(0, 357) + "..." else extract
    return "Theo Wikipedia tiếng Việt về $title: $clipped"
  }

  fun fetchNearby(lat: Double, lon: Double): String {
    val at = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon)
    val query = "[out:json][timeout:16];(" +
      "node(around:650,$at)[highway=bus_stop];" +
      "nwr(around:500,$at)[name][~\"^(amenity|shop)$\"~\"^(pharmacy|atm|bank|restaurant|cafe|convenience|supermarket|hospital|clinic)$\"];" +
      ");out center 20;"
    val json = httpPostForm("https://overpass-api.de/api/interpreter", "data=" + URLEncoder.encode(query, "UTF-8"))
    val els = JSONObject(json).optJSONArray("elements") ?: return "Chưa tìm thấy địa điểm nổi bật quanh bạn trong bán kính 500 mét."
    val items = mutableListOf<Pair<Int, String>>()
    for (i in 0 until els.length()) {
      val e = els.getJSONObject(i)
      val tags = e.optJSONObject("tags") ?: continue
      val elat = if (e.has("lat")) e.optDouble("lat", lat) else e.optJSONObject("center")?.optDouble("lat", lat) ?: lat
      val elon = if (e.has("lon")) e.optDouble("lon", lon) else e.optJSONObject("center")?.optDouble("lon", lon) ?: lon
      val m = Math.round(haversine(lat, lon, elat, elon)).toInt()
      val name = tags.optString("name", "")
      val type = when {
        tags.optString("highway") == "bus_stop" -> "Trạm xe buýt"
        tags.optString("amenity") == "pharmacy" -> "Nhà thuốc"
        tags.optString("amenity") == "atm" -> "ATM"
        tags.optString("amenity") == "bank" -> "Ngân hàng"
        tags.optString("amenity") == "restaurant" -> "Quán ăn"
        tags.optString("amenity") == "cafe" -> "Quán cà phê"
        tags.optString("shop") == "supermarket" -> "Siêu thị"
        tags.optString("shop") == "convenience" -> "Cửa hàng tiện lợi"
        else -> "Địa điểm"
      }
      if (name.isEmpty() && type != "Trạm xe buýt") continue
      items.add(m to (if (name.isEmpty()) "$type cách $m mét" else "$type $name cách $m mét"))
    }
    if (items.isEmpty()) return "Chưa tìm thấy trạm xe buýt hay địa điểm nổi bật quanh bạn."
    items.sortBy { it.first }
    return "Quanh bạn có: ${items.take(4).joinToString("; ") { it.second }}."
  }

  private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
      Math.sin(dLon / 2) * Math.sin(dLon / 2)
    return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
  }
}
