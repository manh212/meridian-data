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
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.time.ZonedDateTime
import java.util.Locale
import java.util.regex.Pattern

/**
 * Live fetchers for Meridian Assistant covering fuel, domestic gold (SJC/9999),
 * horoscope, TV schedule (now/tonight/channel), stocks (indices & tickers),
 * power outages (all 63 provinces + district), bank interest (bank/term filter),
 * news briefs (all categories), lottery (region/special prize/province),
 * football (league filter), Wikipedia, On This Day (any date), FX summary,
 * and nearby places/bus stops (category filter) — all formatted for natural Vietnamese TTS.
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
    "Bọ Cạp" to listOf("bo cap", "thien yet", "ho cap", "than nong"),
    "Nhân Mã" to listOf("nhan ma"),
    "Ma Kết" to listOf("ma ket", "nam duong"),
    "Bảo Bình" to listOf("bao binh", "thuy binh"),
    "Song Ngư" to listOf("song ngu"),
  )

  private val NEWS_FEEDS = listOf(
    Triple("Tin mới nhất", listOf("tin moi", "tin nong", "diem tin", "doc bao"), "https://vnexpress.net/rss/tin-moi-nhat.rss"),
    Triple("Thời sự", listOf("thoi su"), "https://vnexpress.net/rss/thoi-su.rss"),
    Triple("Thế giới", listOf("the gioi", "quoc te"), "https://vnexpress.net/rss/the-gioi.rss"),
    Triple("Kinh doanh", listOf("kinh doanh", "kinh te", "tai chinh"), "https://vnexpress.net/rss/kinh-doanh.rss"),
    Triple("Công nghệ", listOf("cong nghe", "so hoa"), "https://vnexpress.net/rss/so-hoa.rss"),
    Triple("Sức khỏe", listOf("suc khoe", "y te"), "https://vnexpress.net/rss/suc-khoe.rss"),
    Triple("Đời sống", listOf("doi song", "gia dinh"), "https://vnexpress.net/rss/gia-dinh.rss"),
    Triple("Thể thao", listOf("the thao"), "https://vnexpress.net/rss/the-thao.rss"),
    Triple("Pháp luật", listOf("phap luat", "an ninh"), "https://vnexpress.net/rss/phap-luat.rss"),
    Triple("Giáo dục", listOf("giao duc"), "https://vnexpress.net/rss/giao-duc.rss"),
  )

  private val VN_PROVINCES = listOf(
    "Hà Nội" to "ha-noi", "TP. Hồ Chí Minh" to "thanh-pho-ho-chi-minh", "Đà Nẵng" to "da-nang",
    "Hải Phòng" to "hai-phong", "Cần Thơ" to "can-tho", "Huế" to "thua-thien-hue",
    "An Giang" to "an-giang", "Bà Rịa - Vũng Tàu" to "ba-ria-vung-tau", "Bắc Giang" to "bac-giang",
    "Bắc Kạn" to "bac-kan", "Bạc Liêu" to "bac-lieu", "Bắc Ninh" to "bac-ninh",
    "Bến Tre" to "ben-tre", "Bình Định" to "binh-dinh", "Bình Dương" to "binh-duong",
    "Bình Phước" to "binh-phuoc", "Bình Thuận" to "binh-thuan", "Cà Mau" to "ca-mau",
    "Cao Bằng" to "cao-bang", "Đắk Lắk" to "dak-lak", "Đắk Nông" to "dak-nong",
    "Điện Biên" to "dien-bien", "Đồng Nai" to "dong-nai", "Đồng Tháp" to "dong-thap",
    "Gia Lai" to "gia-lai", "Hà Giang" to "ha-giang", "Hà Nam" to "ha-nam",
    "Hà Tĩnh" to "ha-tinh", "Hải Dương" to "hai-duong", "Hậu Giang" to "hau-giang",
    "Hòa Bình" to "hoa-binh", "Hưng Yên" to "hung-yen", "Khánh Hòa" to "khanh-hoa",
    "Kiên Giang" to "kien-giang", "Kon Tum" to "kon-tum", "Lai Châu" to "lai-chau",
    "Lâm Đồng" to "lam-dong", "Lạng Sơn" to "lang-son", "Lào Cai" to "lao-cai",
    "Long An" to "long-an", "Nam Định" to "nam-dinh", "Nghệ An" to "nghe-an",
    "Ninh Bình" to "ninh-binh", "Ninh Thuận" to "ninh-thuan", "Phú Thọ" to "phu-tho",
    "Phú Yên" to "phu-yen", "Quảng Bình" to "quang-binh", "Quảng Nam" to "quang-nam",
    "Quảng Ngãi" to "quang-ngai", "Quảng Ninh" to "quang-ninh", "Quảng Trị" to "quang-tri",
    "Sóc Trăng" to "soc-trang", "Sơn La" to "son-la", "Tây Ninh" to "tay-ninh",
    "Thái Bình" to "thai-binh", "Thái Nguyên" to "thai-nguyen", "Thanh Hóa" to "thanh-hoa",
    "Tiền Giang" to "tien-giang", "Trà Vinh" to "tra-vinh", "Tuyên Quang" to "tuyen-quang",
    "Vĩnh Long" to "vinh-long", "Vĩnh Phúc" to "vinh-phuc", "Yên Bái" to "yen-bai",
  )

  fun fold(value: String?): String {
    val s = Normalizer.normalize((value ?: "").lowercase(Locale.ROOT), Normalizer.Form.NFD)
      .replace(Regex("\\p{M}+"), "")
      .replace('đ', 'd')
    return s.replace(Regex("[^a-z0-9]+"), " ").trim()
  }

  private fun vnNum(v: Long): String =
    DecimalFormat("#,##0", DecimalFormatSymbols(Locale.forLanguageTag("vi-VN"))).format(v)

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
    return next.optJSONObject("props")
      ?.optJSONObject("pageProps")
      ?.optJSONObject("resp")
      ?.optJSONObject("data")
      ?.optJSONObject("content")
      ?: throw IllegalStateException("Không đọc được dữ liệu từ Báo Mới.")
  }

  private fun formatPrice(raw: Any?): String {
    if (raw == null || raw === JSONObject.NULL) return "chưa rõ"
    val s = raw.toString().trim()
    if (s.isEmpty() || s == "0") return "chưa rõ"
    val num = s.replace(",", "").replace(".", "").toDoubleOrNull()
    return if (num != null && num > 0) vnNum(Math.round(num)) + " đồng" else s
  }

  // ==================== 1. Fuel (#fuel) ====================

  fun fetchFuel(norm: String = ""): String {
    val data = getBaoMoiContent("https://baomoi.com/tien-ich-gia-xang-dau.epi")
    val rows = data.optJSONArray("entries") ?: throw IllegalStateException("Chưa có bảng giá xăng dầu.")
    val wantRegion2 = norm.contains("vung 2") || norm.contains("vung hai")
    val filter = when {
      norm.contains("ron 95") || norm.contains("ron95") || norm.contains("95") -> "95"
      norm.contains("e5") || norm.contains("92") -> "e5"
      norm.contains("diesel") || norm.contains("dau do") -> "do"
      norm.contains("dau hoa") -> "hoa"
      else -> ""
    }
    val parts = mutableListOf<String>()
    for (i in 0 until rows.length()) {
      val row = rows.optJSONObject(i) ?: continue
      val name = row.optString("name", "").trim()
      if (name.isEmpty()) continue
      val nf = fold(name)
      if (filter.isNotEmpty() && !nf.contains(filter)) continue
      val price = formatPrice(if (wantRegion2) row.opt("priceRegionTwo") else row.opt("priceRegionOne"))
      val regionLabel = if (wantRegion2) "vùng 2" else "vùng 1"
      parts.add("$name $regionLabel giá $price một lít")
      if (filter.isEmpty() && parts.size >= 4) break
    }
    if (parts.isEmpty()) return fetchFuel("")
    val updated = data.optString("lastUpdateTime", "").trim()
    val suffix = if (updated.isNotEmpty()) ", cập nhật $updated" else ""
    return "Giá xăng dầu hôm nay$suffix: ${parts.joinToString(". ")}. Nguồn Báo Mới."
  }

  // ==================== 2. Domestic Gold SJC / 9999 (#gold) ====================

  fun fetchGoldDomestic(norm: String = ""): String {
    val data = getBaoMoiContent("https://baomoi.com/tien-ich-gia-vang.epi")
    val entries = data.optJSONArray("entries")
      ?: data.optJSONObject("activeBoard")?.optJSONArray("entries")
      ?: throw IllegalStateException("Chưa có bảng giá vàng trong nước.")
    val wantNhan = norm.contains("nhan") || norm.contains("9999") || norm.contains("24k")
    val parts = mutableListOf<String>()
    for (i in 0 until entries.length()) {
      val row = entries.optJSONObject(i) ?: continue
      val name = row.optString("name", row.optString("type", "")).trim()
      val nf = fold(name)
      if (name.isEmpty()) continue
      if (wantNhan && !nf.contains("nhan") && !nf.contains("9999") && !nf.contains("24k")) continue
      val buy = row.optString("buy", row.optString("buyPrice", "")).trim()
      val sell = row.optString("sell", row.optString("sellPrice", "")).trim()
      if (buy.isNotEmpty() || sell.isNotEmpty()) {
        parts.add("$name: mua vào $buy, bán ra $sell")
      }
      if (parts.size >= 3) break
    }
    if (parts.isEmpty() && wantNhan) return fetchGoldDomestic("")
    if (parts.isEmpty()) throw IllegalStateException("Bảng giá vàng trong nước đang trống.")
    return "Giá vàng trong nước hôm nay: ${parts.joinToString(". ")}. Nguồn Báo Mới."
  }

  // ==================== 3. Horoscope (#horoscope) ====================

  fun detectZodiacIndex(norm: String, defaultIdx: Int): Int {
    for ((i, pair) in ZODIAC.withIndex()) {
      if (pair.second.any { norm.contains(it) }) return i
    }
    return defaultIdx.coerceIn(0, ZODIAC.lastIndex)
  }

  fun zodiacName(idx: Int): String = ZODIAC[idx.coerceIn(0, ZODIAC.lastIndex)].first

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
    val speakBody = if (chosenBody.length > 380) chosenBody.substring(0, 377) + "..." else chosenBody
    return "Tử vi $chosenName hôm nay: $speakBody"
  }

  // ==================== 4. Stocks (#stocks) ====================

  fun fetchStocks(norm: String = ""): String {
    // Check if user asked for a specific 3-letter ticker (e.g. VCB, FPT, HPG, VNM, VIC)
    val ticker = Regex("\\b(vcb|fpt|hpg|vnm|vic|vhm|tcb|mbb|bid|ctg|acb|vpb|stb|ssi|mwg|msn|gas|sab|plx|pow|vjc|ree|pnj|vre|tpb|vib|shb|hdb)\\b")
      .find(norm)?.groupValues?.get(1)?.uppercase(Locale.ROOT)

    val parts = mutableListOf<String>()
    runCatching {
      val data = getBaoMoiContent("https://baomoi.com/tien-ich-gia-chung-khoan.epi")
      if (ticker != null) {
        val entries = data.optJSONArray("entries")
        if (entries != null) {
          for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            if (e.optString("code", "").equals(ticker, ignoreCase = true)) {
              val price = e.optString("price", "").trim()
              val chg = e.optString("change", "").trim()
              val name = e.optString("name", ticker).trim()
              parts.add("Cổ phiếu $ticker ($name) đang có giá $price, biến động $chg")
              break
            }
          }
        }
      }
      if (parts.isEmpty()) {
        val boards = data.optJSONArray("boards")
        if (boards != null) {
          for (i in 0 until boards.length()) {
            val b = boards.optJSONObject(i) ?: continue
            val name = b.optString("displayName", "").trim()
            val nf = fold(name)
            if (norm.contains("hnx") && !nf.contains("hnx")) continue
            if (norm.contains("upcom") && !nf.contains("upcom")) continue
            val idx = b.optString("Index", "").trim()
            val pct = b.optString("percentChange", "").trim()
            if (name.isNotEmpty() && idx.isNotEmpty()) {
              val pctText = if (pct.isNotEmpty()) ", thay đổi $pct phần trăm" else ""
              parts.add("$name đạt $idx điểm$pctText")
            }
            if (parts.size >= 3) break
          }
        }
      }
    }
    if (parts.isEmpty()) {
      val qCode = ticker ?: "VNINDEX,HNX,UPCOM"
      val endpoint = if (ticker != null) {
        "https://finfo-api.vndirect.com.vn/v4/stock_prices?sort=date&size=1&q=code:$qCode"
      } else {
        "https://finfo-api.vndirect.com.vn/v4/vnmarket_prices?sort=date&size=5&q=code:$qCode"
      }
      val root = JSONObject(httpGet(endpoint))
      val arr = root.optJSONArray("data")
      if (arr != null) {
        for (i in 0 until minOf(3, arr.length())) {
          val it = arr.getJSONObject(i)
          val code = it.optString("code", "")
          val close = it.optDouble("close", it.optDouble("index", 0.0))
          val pct = it.optDouble("pctChange", 0.0)
          if (close > 0) {
            val unit = if (ticker != null) "nghìn đồng" else "điểm"
            parts.add(String.format(Locale.forLanguageTag("vi-VN"), "%s %.2f %s, thay đổi %+.2f phần trăm", code, close, unit, pct))
          }
        }
      }
    }
    if (parts.isEmpty()) throw IllegalStateException("Chưa tải được dữ liệu chứng khoán.")
    return "Chứng khoán hôm nay: ${parts.joinToString(". ")}."
  }

  // ==================== 5. TV Schedule (#tv) ====================

  fun fetchTv(channelInput: String, norm: String = ""): String {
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

    val items = mutableListOf<Pair<String, String>>()
    for (i in 0 until rows.length()) {
      val r = rows.optJSONObject(i) ?: continue
      val time = r.optString("id", "").trim()
      val name = r.optString("name", "").trim()
      if (name.isNotEmpty()) items += time to name
    }
    if (items.isEmpty()) throw IllegalStateException("Lịch kênh $display đang trống.")

    val wantNow = norm.contains("dang chieu") || norm.contains("dang phat") || norm.contains("bay gio")
    val wantTonight = norm.contains("toi nay") || norm.contains("buoi toi")
    val now = ZonedDateTime.now(AssistantVietnameseDates.VN_ZONE)
    val nowMin = now.hour * 60 + now.minute

    fun parseMin(t: String): Int {
      val m = Regex("(\\d{1,2})[:h](\\d{2})").find(t) ?: return -1
      return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    }

    if (wantNow) {
      var currentIdx = -1
      for (i in items.indices) {
        val pm = parseMin(items[i].first)
        if (pm in 0..nowMin) currentIdx = i
      }
      if (currentIdx >= 0) {
        val cur = items[currentIdx]
        val next = items.getOrNull(currentIdx + 1)
        val nextPart = if (next != null) " Tiếp theo lúc ${next.first.replace(":", " giờ ")} là ${next.second}." else ""
        return "Trên kênh $display lúc này đang phát ${cur.second}, bắt đầu từ ${cur.first.replace(":", " giờ ")}.$nextPart"
      }
    }

    if (wantTonight) {
      val evening = items.filter { parseMin(it.first) in (18 * 60)..(23 * 60 + 59) }
      if (evening.isNotEmpty()) {
        val list = evening.take(5).joinToString(". ") { (t, n) -> "Lúc ${t.replace(":", " giờ ")}: $n" }
        return "Lịch phát sóng tối nay trên $display: $list."
      }
    }

    val progs = items.take(5).joinToString(". ") { (t, n) ->
      if (t.isEmpty()) n else "Lúc ${t.replace(":", " giờ ")}: $n"
    }
    return "Lịch phát sóng $display hôm nay: $progs."
  }

  // ==================== 6. Power Outages (#outage — all 63 provinces) ====================

  fun detectProvince(norm: String, defaultCity: String): Pair<String, String> {
    if (norm.contains("sai gon") || norm.contains("ho chi minh") || norm.contains("hcm")) {
      return "TP. Hồ Chí Minh" to "thanh-pho-ho-chi-minh"
    }
    for ((name, slug) in VN_PROVINCES) {
      val folded = fold(name)
      if (norm.contains(folded)) return name to slug
    }
    val defFold = fold(defaultCity)
    for ((name, slug) in VN_PROVINCES) {
      if (fold(name) == defFold || slug.replace('-', ' ') == defFold) return name to slug
    }
    return defaultCity.ifEmpty { "Hà Nội" } to "ha-noi"
  }

  fun fetchOutages(provinceName: String, slug: String, norm: String = ""): String {
    val html = httpGet("https://lichcupdien.org/lich-cup-dien-$slug")
    val items = mutableListOf<String>()
    val m = Pattern.compile("(?is)<div[^>]*class=\"[^\"]*lcd_item[^\"]*\"[^>]*>(.*?)</div>\\s*</div>").matcher(html)
    while (m.find() && items.size < 12) {
      val c = stripTags(m.group(1))
      if (c.isNotEmpty()) items.add(c)
    }
    // Optional district filter if user mentioned "quận X" or "huyện X"
    val distMatch = Regex("(?:quan|huyen|thi xa|phuong)\\s+([a-z0-9 ]{2,22})").find(norm)
    val district = distMatch?.groupValues?.get(1)?.trim().orEmpty()
      .replace(Regex("\\s+(hom nay|ngay mai|co cat dien|cat dien|cup dien).*$"), "").trim()
    val filtered = if (district.length >= 2) {
      items.filter { fold(it).contains(district) }
    } else items

    if (district.length >= 2 && filtered.isEmpty()) {
      return "Khu vực $district, $provinceName hiện chưa ghi nhận lịch cắt điện mới. Tổng đài chăm sóc khách hàng EVN là 1900 1288 hoặc 1558."
    }
    return if (filtered.isEmpty()) {
      "Lịch cắt điện $provinceName: hiện chưa ghi nhận thông báo cắt điện mới. Tổng đài EVN là 1900 1288 hoặc 1558."
    } else {
      "Lịch cắt điện $provinceName: ${filtered.take(3).joinToString(". ")}."
    }
  }

  // ==================== 7. Bank Interest Rates (#interest) ====================

  fun fetchInterest(norm: String = ""): String {
    val bankFilter = listOf(
      "vietcombank", "bidv", "agribank", "vietinbank", "techcombank",
      "mbbank", "mb", "vpbank", "acb", "sacombank", "tpbank", "vib", "hdbank", "shb", "ocb", "msb", "seabank",
    ).firstOrNull { Regex("(?<![a-z])$it(?![a-z])").containsMatchIn(norm) }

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
            val low = fold(bank)
            if (low.contains("ngan hang") || low.contains("ky han") || bank.length < 2) continue
            if (bankFilter != null && !low.contains(bankFilter)) continue
            val m1 = cells.getOrNull(1).orEmpty()
            val m3 = cells.getOrNull(2).orEmpty()
            val m6 = cells.getOrNull(3).orEmpty()
            val m12 = cells.getOrNull(5) ?: cells.last()
            if (m6.any(Char::isDigit) || m12.any(Char::isDigit)) {
              val detail = when {
                norm.contains("1 thang") || norm.contains("mot thang") -> "$bank kỳ hạn 1 tháng là $m1 phần trăm"
                norm.contains("3 thang") || norm.contains("ba thang") -> "$bank kỳ hạn 3 tháng là $m3 phần trăm"
                norm.contains("6 thang") || norm.contains("sau thang") -> "$bank kỳ hạn 6 tháng là $m6 phần trăm"
                norm.contains("12 thang") || norm.contains("1 nam") -> "$bank kỳ hạn 12 tháng là $m12 phần trăm"
                else -> "$bank kỳ hạn 6 tháng $m6 phần trăm, 12 tháng $m12 phần trăm"
              }
              rows.add(detail)
            }
          }
        }
      }
      if (rows.isNotEmpty() && (bankFilter != null || rows.size >= 3)) break
    }
    if (rows.isEmpty() && bankFilter != null) return fetchInterest("")
    if (rows.isEmpty()) throw IllegalStateException("Chưa tải được bảng lãi suất ngân hàng.")
    return "Lãi suất tiết kiệm tham khảo: ${rows.joinToString(". ")}."
  }

  // ==================== 8. News Brief (#news_brief) ====================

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
    val numbered = titles.mapIndexed { i, t -> "Tin ${i + 1}, $t" }.joinToString(". ")
    return "Điểm tin ${chosen.first} từ VnExpress. $numbered."
  }

  // ==================== 9. Lottery (#lottery) ====================

  fun fetchLottery(norm: String): String {
    val (region, url) = when {
      norm.contains("mien nam") || norm.contains("xsmn") || norm.contains("ho chi minh") || norm.contains("sai gon") || norm.contains("can tho") || norm.contains("dong nai") ->
        "Miền Nam" to "https://xskt.com.vn/rss-feed/mien-nam-xsmn.rss"
      norm.contains("mien trung") || norm.contains("xsmt") || norm.contains("da nang") || norm.contains("khanh hoa") || norm.contains("hue") ->
        "Miền Trung" to "https://xskt.com.vn/rss-feed/mien-trung-xsmt.rss"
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

    if (norm.contains("dac biet")) {
      val dbMatch = Regex("(?i)(?:ĐB|DB|Đặc biệt)[:\\s]*([0-9\\s-]+)").find(desc)
      if (dbMatch != null) {
        return "$title. Giải Đặc biệt là ${dbMatch.groupValues[1].trim()}."
      }
    }
    val spoken = desc
      .replace("ĐB:", "Giải Đặc biệt:")
      .replace("G.1:", "Giải Nhất:")
      .replace("G.2:", "Giải Nhì:")
      .replace("G.3:", "Giải Ba:")
    val clean = if (spoken.length > 280) spoken.substring(0, 277) + "..." else spoken
    return "$title. $clean"
  }

  // ==================== 10. Football (#football) ====================

  fun fetchFootball(norm: String = ""): String {
    val allLeagues = listOf(
      Triple("eng.1", "Ngoại hạng Anh", listOf("ngoai hang anh", "premier league", "anh")),
      Triple("uefa.champions", "Cúp C1", listOf("cup c1", "champions league", "c1")),
      Triple("esp.1", "La Liga", listOf("la liga", "tay ban nha")),
    )
    val chosen = allLeagues.filter { (_, _, keys) -> keys.any { norm.contains(it) } }
      .ifEmpty { allLeagues.take(2) }

    val lines = mutableListOf<String>()
    for ((code, label, _) in chosen) {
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
              lines.add("$label: $t1 gặp $t2, tỷ số $s1 đều".takeIf { s1 == s2 && s1 != "0" }
                ?: "$label: $t1 $s1, $t2 $s2, trạng thái $st")
            }
          }
        }
      }
    }
    return if (lines.isNotEmpty()) {
      "Kết quả và lịch bóng đá: ${lines.joinToString(". ")}."
    } else {
      fetchNewsBrief("the thao")
    }
  }

  // ==================== 11. Wikipedia & On This Day (#wiki, #onthisday) ====================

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
    val clipped = if (extract.length > 380) extract.substring(0, 377) + "..." else extract
    return "Theo Wikipedia tiếng Việt về $title: $clipped"
  }

  fun fetchOnThisDay(month: Int, day: Int): String {
    val mm = String.format(Locale.ROOT, "%02d", month)
    val dd = String.format(Locale.ROOT, "%02d", day)
    val url = "https://vi.wikipedia.org/api/rest_v1/feed/onthisday/events/$mm/$dd"
    val events = JSONObject(httpGet(url, UA_WIKI)).optJSONArray("events")
      ?: throw IllegalStateException("Chưa có dữ liệu lịch sử ngày $day tháng $month.")
    val items = mutableListOf<String>()
    for (i in 0 until minOf(4, events.length())) {
      val ev = events.optJSONObject(i) ?: continue
      val year = ev.optInt("year", 0)
      val text = ev.optString("text", "").trim()
      if (text.isNotEmpty()) {
        items += if (year > 0) "Năm $year: $text" else text
      }
    }
    if (items.isEmpty()) throw IllegalStateException("Không tìm thấy sự kiện lịch sử ngày $day tháng $month.")
    return "Ngày $day tháng $month trong lịch sử theo Wikipedia tiếng Việt. ${items.joinToString(". ")}."
  }

  // ==================== 12. FX Top-5 Summary (#fx) ====================

  fun fetchFxSummary(): String {
    val rates = JSONObject(httpGet("https://open.er-api.com/v6/latest/USD")).getJSONObject("rates")
    val vnd = rates.getDouble("VND")
    fun toVnd(code: String): Long {
      val r = rates.getDouble(code)
      return Math.round(vnd / r)
    }
    return "Tỷ giá tham khảo hôm nay: " +
      "1 đô la Mỹ bằng ${vnNum(Math.round(vnd))} đồng. " +
      "1 Euro bằng ${vnNum(toVnd("EUR"))} đồng. " +
      "1 Yên Nhật bằng ${vnNum(toVnd("JPY"))} đồng. " +
      "1 Won Hàn Quốc bằng ${vnNum(toVnd("KRW"))} đồng. " +
      "1 Nhân dân tệ bằng ${vnNum(toVnd("CNY"))} đồng. Nguồn ExchangeRate-API."
  }

  // ==================== 13. Nearby Places & Bus Stops (#nearby) ====================

  fun fetchNearby(lat: Double, lon: Double, norm: String = ""): String {
    val at = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon)
    val category = when {
      norm.contains("xe buyt") || norm.contains("bus") -> "bus"
      norm.contains("nha thuoc") || norm.contains("hieu thuoc") || norm.contains("tiem thuoc") -> "pharmacy"
      norm.contains("atm") || norm.contains("ngan hang") -> "bank"
      norm.contains("benh vien") || norm.contains("phong kham") -> "hospital"
      norm.contains("quan an") || norm.contains("nha hang") || norm.contains("ca phe") || norm.contains("cafe") -> "food"
      norm.contains("sieu thi") || norm.contains("cua hang tien loi") || norm.contains("tap hoa") -> "shop"
      else -> "all"
    }
    val filterBlock = when (category) {
      "bus" -> "node(around:900,$at)[highway=bus_stop];"
      "pharmacy" -> "nwr(around:900,$at)[amenity=pharmacy];"
      "bank" -> "nwr(around:900,$at)[amenity~\"^(atm|bank)$\"];"
      "hospital" -> "nwr(around:1500,$at)[amenity~\"^(hospital|clinic)$\"];"
      "food" -> "nwr(around:600,$at)[name][amenity~\"^(restaurant|cafe|fast_food)$\"];"
      "shop" -> "nwr(around:700,$at)[name][shop~\"^(supermarket|convenience)$\"];"
      else -> "node(around:650,$at)[highway=bus_stop];nwr(around:500,$at)[name][~\"^(amenity|shop)$\"~\"^(pharmacy|atm|bank|restaurant|cafe|convenience|supermarket|hospital|clinic)$\"];"
    }
    val query = "[out:json][timeout:16];($filterBlock);out center 20;"
    val json = httpPostForm("https://overpass-api.de/api/interpreter", "data=" + URLEncoder.encode(query, "UTF-8"))
    val els = JSONObject(json).optJSONArray("elements")
      ?: return "Chưa tìm thấy địa điểm phù hợp quanh vị trí của bạn."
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
        tags.optString("amenity") == "atm" -> "Cây ATM"
        tags.optString("amenity") == "bank" -> "Ngân hàng"
        tags.optString("amenity") == "hospital" -> "Bệnh viện"
        tags.optString("amenity") == "clinic" -> "Phòng khám"
        tags.optString("amenity") == "restaurant" || tags.optString("amenity") == "fast_food" -> "Quán ăn"
        tags.optString("amenity") == "cafe" -> "Quán cà phê"
        tags.optString("shop") == "supermarket" -> "Siêu thị"
        tags.optString("shop") == "convenience" -> "Cửa hàng tiện lợi"
        else -> "Địa điểm"
      }
      if (name.isEmpty() && type != "Trạm xe buýt" && type != "Cây ATM") continue
      val distStr = if (m >= 1000) String.format(Locale.forLanguageTag("vi-VN"), "%.1f kilômét", m / 1000.0) else "$m mét"
      items.add(m to (if (name.isEmpty()) "$type cách $distStr" else "$type $name cách $distStr"))
    }
    if (items.isEmpty()) return "Chưa tìm thấy địa điểm phù hợp quanh bạn."
    items.sortBy { it.first }
    return "Gần bạn nhất có: ${items.take(4).joinToString(". ") { it.second }}."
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
