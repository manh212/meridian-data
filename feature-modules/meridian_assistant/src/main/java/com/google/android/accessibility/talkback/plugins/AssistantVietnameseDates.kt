package com.google.android.accessibility.talkback.plugins

import android.content.SharedPreferences
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.floor
import kotlin.math.sin

/**
 * Natural Vietnamese date, time, world clock, bidirectional Solar <-> Lunar calendar
 * (Ho Ngoc Duc algorithm), solar terms, zodiac year, and holiday countdown engine.
 * Designed for forgiving voice ASR inputs and clear Vietnamese TTS spoken output.
 */
internal object AssistantVietnameseDates {

  val VN_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

  private val CAN = arrayOf("Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý")
  private val CHI = arrayOf("Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi")
  private val CON_GIAP = arrayOf("Chuột", "Trâu", "Hổ", "Mèo", "Rồng", "Rắn", "Ngựa", "Dê", "Khỉ", "Gà", "Chó", "Lợn")

  private val SOLAR_TERMS = arrayOf(
    "Xuân Phân", "Thanh Minh", "Cốc Vũ", "Lập Hạ", "Tiểu Mãn", "Mang Chủng",
    "Hạ Chí", "Tiểu Thử", "Đại Thử", "Lập Thu", "Xử Thử", "Bạch Lộ",
    "Thu Phân", "Hàn Lộ", "Sương Giáng", "Lập Đông", "Tiểu Tuyết", "Đại Tuyết",
    "Đông Chí", "Tiểu Hàn", "Đại Hàn", "Lập Xuân", "Vũ Thủy", "Kinh Trập",
  )

  private val WORLD_CITIES = listOf(
    Triple(listOf("tokyo", "nhat ban", "nhat"), "Tokyo, Nhật Bản", "Asia/Tokyo"),
    Triple(listOf("seoul", "han quoc", "han"), "Seoul, Hàn Quốc", "Asia/Seoul"),
    Triple(listOf("bac kinh", "trung quoc", "thuong hai"), "Bắc Kinh, Trung Quốc", "Asia/Shanghai"),
    Triple(listOf("dai loan", "dai bac"), "Đài Bắc, Đài Loan", "Asia/Taipei"),
    Triple(listOf("singapore"), "Singapore", "Asia/Singapore"),
    Triple(listOf("bangkok", "thai lan"), "Bangkok, Thái Lan", "Asia/Bangkok"),
    Triple(listOf("london", "luan don", "nuoc anh", "anh quoc"), "Luân Đôn, Anh", "Europe/London"),
    Triple(listOf("paris", "nuoc phap", "phap"), "Paris, Pháp", "Europe/Paris"),
    Triple(listOf("berlin", "nuoc duc", "duc"), "Berlin, Đức", "Europe/Berlin"),
    Triple(listOf("moscow", "matxcova", "nuoc nga", "nga"), "Moscow, Nga", "Europe/Moscow"),
    Triple(listOf("sydney", "melbourne", "nuoc uc", "uc"), "Sydney, Úc", "Australia/Sydney"),
    Triple(listOf("new york", "washington", "nuoc my", "my"), "New York, Mỹ", "America/New_York"),
    Triple(listOf("california", "los angeles", "san francisco", "cali"), "California, Mỹ", "America/Los_Angeles"),
    Triple(listOf("canada", "toronto"), "Toronto, Canada", "America/Toronto"),
  )

  data class LunarDate(val day: Int, val month: Int, val year: Int, val leap: Boolean, val jd: Int)

  fun fold(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
      .replace(Regex("\\p{M}+"), "")
      .replace('đ', 'd')
      .replace(Regex("[^a-z0-9/\\-\\s]"), " ")
      .replace(Regex("\\s+"), " ")
      .trim()

  fun stripPoliteness(norm: String): String {
    var s = norm
    val prefixes = listOf(
      "chi oi ", "anh oi ", "em oi ", "ban oi ", "tro ly oi ", "meridian oi ",
      "cho toi hoi ", "cho em hoi ", "cho minh hoi ", "cho hoi ",
      "cho toi biet ", "cho em biet ", "cho minh biet ",
      "hay cho toi biet ", "hay doc ", "hay xem ", "hay kiem tra ", "hay tinh ", "hay doi ",
      "giup toi ", "gium toi ", "xem giup toi ", "xem gium ", "doc giup toi ", "doc gium ",
      "ban oi ", "lam on ", "vui long ",
    )
    var changed = true
    while (changed) {
      changed = false
      for (p in prefixes) {
        if (s.startsWith(p)) {
          s = s.removePrefix(p).trim()
          changed = true
        }
      }
    }
    val suffixes = listOf(
      " giup toi", " gium toi", " giup minh", " gium minh", " ho toi", " ho minh",
      " duoc khong", " khong vay", " voi nhe", " nhe", " nha", " voi", " di", " a",
    )
    changed = true
    while (changed) {
      changed = false
      for (suf in suffixes) {
        if (s.endsWith(suf) && s.length > suf.length + 2) {
          s = s.removeSuffix(suf).trim()
          changed = true
        }
      }
    }
    return s
  }

  /** Converts common Vietnamese spoken numbers (1..31, months) into digits so date regexes match easily. */
  fun normalizeSpokenDates(norm: String): String {
    var s = " $norm "
    // Special lunar/month names
    s = s.replace(" thang gieng ", " thang 1 ")
      .replace(" thang mot ", " thang 1 ")
      .replace(" thang chap ", " thang 12 ")
      .replace(" ram thang ", " ngay 15 thang ")
      .replace(" ngay ram ", " ngay 15 ")
      .replace(" mong ", " mung ")
      .replace(" thu hai ", " thu 2 ")
      .replace(" thu ba ", " thu 3 ")
      .replace(" thu tu ", " thu 4 ")
      .replace(" thu nam ", " thu 5 ")
      .replace(" thu sau ", " thu 6 ")
      .replace(" thu bay ", " thu 7 ")
      .replace(" chu nhat ", " thu 8 ")
      .replace(" cn ", " thu 8 ")

    val tens = listOf(
      "ba muoi mot" to "31", "ba mot" to "31", "ba muoi" to "30",
      "hai muoi chin" to "29", "hai chin" to "29",
      "hai muoi tam" to "28", "hai tam" to "28",
      "hai muoi bay" to "27", "hai bay" to "27",
      "hai muoi sau" to "26", "hai sau" to "26",
      "hai muoi lam" to "25", "hai lam" to "25", "hai muoi nam" to "25",
      "hai muoi tu" to "24", "hai muoi bon" to "24", "hai tu" to "24",
      "hai muoi ba" to "23", "hai ba" to "23",
      "hai muoi hai" to "22", "hai hai" to "22",
      "hai muoi mot" to "21", "hai mot" to "21",
      "hai muoi" to "20",
      "muoi chin" to "19", "muoi tam" to "18", "muoi bay" to "17",
      "muoi sau" to "16", "muoi lam" to "15", "muoi nam" to "15",
      "muoi bon" to "14", "muoi tu" to "14", "muoi ba" to "13",
      "muoi hai" to "12", "muoi mot" to "11", "muoi" to "10",
    )
    for ((w, d) in tens) {
      s = s.replace(" $w ", " $d ")
    }
    val singles = mapOf(
      "mot" to "1", "hai" to "2", "ba" to "3", "bon" to "4", "tu" to "4",
      "nam" to "5", "sau" to "6", "bay" to "7", "tam" to "8", "chin" to "9",
    )
    for ((w, d) in singles) {
      s = s.replace(" ngay $w ", " ngay $d ")
      s = s.replace(" mung $w ", " mung $d ")
      s = s.replace(" thang $w ", " thang $d ")
      s = s.replace(" $w ngay ", " $d ngay ")
      s = s.replace(" $w tuan ", " $d tuan ")
    }
    return s.trim()
  }

  /**
   * Resolves a natural Vietnamese solar date reference:
   * - hôm nay, ngày mai, ngày kia, ngày mốt, hôm qua, hôm kia
   * - thứ 2..7 / chủ nhật + tuần này / tuần sau / tuần tới / tuần trước
   * - cuối tuần này / cuối tuần sau
   * - N ngày nữa / sau N ngày / N ngày trước / N tuần nữa
   * - dd/MM(/yyyy), dd-MM(-yyyy), ngày dd tháng MM (năm yyyy), ngày dd tháng này/sau
   */
  fun resolveSolarDate(text: String, today: LocalDate = LocalDate.now(VN_ZONE)): LocalDate? {
    val s = normalizeSpokenDates(stripPoliteness(fold(text)))

    // 1. Explicit dd/MM/yyyy or dd-MM-yyyy or ngày dd tháng MM năm yyyy
    Regex("(?:ngay |mung )?(\\d{1,2})\\s*(?:/|-|thang)\\s*(\\d{1,2})(?:\\s*(?:/|-|nam)\\s*(\\d{4}))?")
      .find(s)?.let { m ->
        val day = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val year = m.groupValues[3].toIntOrNull() ?: today.year
        require(year in 1900..2199) { "Hiện hỗ trợ năm từ 1900 đến 2199." }
        return LocalDate.of(year, month, day)
      }

    // 2. Relative weekday: thứ 2..7 / chủ nhật (thu 8) + tuần này/sau/tới/trước
    Regex("thu\\s+([2-8])(?:\\s+(tuan\\s+(?:nay|sau|toi|truoc)))?").find(s)?.let { m ->
      val dowNum = m.groupValues[1].toInt() // 2=Mon .. 7=Sat, 8=Sun
      val targetDow = if (dowNum == 8) DayOfWeek.SUNDAY else DayOfWeek.of(dowNum - 1)
      val weekQualifier = m.groupValues[2]
      val mondayThisWeek = today.with(DayOfWeek.MONDAY)
      val baseMonday = when {
        weekQualifier.contains("sau") || weekQualifier.contains("toi") -> mondayThisWeek.plusWeeks(1)
        weekQualifier.contains("truoc") -> mondayThisWeek.minusWeeks(1)
        weekQualifier.contains("nay") -> mondayThisWeek
        else -> {
          val candidate = mondayThisWeek.with(targetDow)
          if (candidate.isBefore(today)) candidate.plusWeeks(1) else candidate
        }
      }
      return if (weekQualifier.isBlank()) baseMonday else baseMonday.with(targetDow)
    }

    // 3. Cuối tuần này / sau -> Saturday of that week
    if (s.contains("cuoi tuan sau") || s.contains("cuoi tuan toi")) {
      return today.with(DayOfWeek.MONDAY).plusWeeks(1).with(DayOfWeek.SATURDAY)
    }
    if (s.contains("cuoi tuan nay") || s.contains("cuoi tuan")) {
      return today.with(DayOfWeek.MONDAY).with(DayOfWeek.SATURDAY)
    }

    // 4. Relative offsets: N ngày nữa / sau N ngày / N ngày trước / N tuần nữa
    Regex("(?:sau\\s+)?(\\d{1,3})\\s+ngay\\s*(?:nua|toi)").find(s)?.let {
      return today.plusDays(it.groupValues[1].toLong())
    }
    Regex("sau\\s+(\\d{1,3})\\s+ngay").find(s)?.let {
      return today.plusDays(it.groupValues[1].toLong())
    }
    Regex("(?:cach day\\s+)?(\\d{1,3})\\s+ngay\\s+truoc").find(s)?.let {
      return today.minusDays(it.groupValues[1].toLong())
    }
    Regex("(?:sau\\s+)?(\\d{1,2})\\s+tuan\\s*(?:nua|toi)").find(s)?.let {
      return today.plusWeeks(it.groupValues[1].toLong())
    }
    Regex("(\\d{1,2})\\s+tuan\\s+truoc").find(s)?.let {
      return today.minusWeeks(it.groupValues[1].toLong())
    }

    // 5. Simple relative keywords
    if (s.contains("hom kia")) return today.minusDays(2)
    if (s.contains("hom qua")) return today.minusDays(1)
    if (s.contains("ngay kia") || s.contains("ngay mot")) return today.plusDays(2)
    if (s.contains("ngay mai") || s.contains("sang mai") || s.contains("chieu mai") || s.contains("toi mai")) return today.plusDays(1)
    if (s.contains("tuan sau") || s.contains("tuan toi")) return today.plusWeeks(1)
    if (s.contains("tuan truoc")) return today.minusWeeks(1)
    if (s.contains("hom nay") || s.contains("bay gio") || s.contains("hien tai")) return today

    // 6. Day of current/next month: ngày 25 tháng này / tháng sau
    Regex("(?:ngay|mung)\\s+(\\d{1,2})\\s+thang\\s+(nay|sau|toi)").find(s)?.let { m ->
      val d = m.groupValues[1].toInt()
      val base = if (m.groupValues[2] == "nay") today else today.plusMonths(1)
      return base.withDayOfMonth(d)
    }
    Regex("(?:ngay|mung)\\s+(\\d{1,2})(?:\\b|$)").find(s)?.let { m ->
      val d = m.groupValues[1].toInt()
      if (d in 1..31) return today.withDayOfMonth(d)
    }

    return null
  }

  fun dowVi(date: LocalDate): String = when (date.dayOfWeek) {
    DayOfWeek.MONDAY -> "thứ Hai"
    DayOfWeek.TUESDAY -> "thứ Ba"
    DayOfWeek.WEDNESDAY -> "thứ Tư"
    DayOfWeek.THURSDAY -> "thứ Năm"
    DayOfWeek.FRIDAY -> "thứ Sáu"
    DayOfWeek.SATURDAY -> "thứ Bảy"
    DayOfWeek.SUNDAY -> "Chủ Nhật"
  }

  fun formatSolarSpoken(date: LocalDate): String =
    "${dowVi(date)}, ngày ${date.dayOfMonth} tháng ${date.monthValue} năm ${date.year}"

  fun formatLunarSpoken(lunar: LunarDate): String {
    val dayStr = if (lunar.day <= 10) "mùng ${lunar.day}" else "ngày ${lunar.day}"
    val leap = if (lunar.leap) " nhuận" else ""
    val canChiY = canChiYear(lunar.year)
    return "$dayStr tháng ${lunar.month}$leap năm $canChiY"
  }

  fun canChiYear(year: Int): String = CAN[(year + 6) % 10] + " " + CHI[(year + 8) % 12]
  fun conGiapYear(year: Int): String = CON_GIAP[(year + 8) % 12]

  // ==================== High-Level Voice Handlers ====================

  /** Handles current time & world clock queries. Returns null if not a time query. */
  fun handleTimeOrWorldClock(raw: String): String? {
    val s = stripPoliteness(fold(raw))
    if (Regex("\\b(hen gio|bam gio|bao thuc|thoi tiet|lich|mua|xang|vang|tu vi|bong da|xo so)\\b").containsMatchIn(s)) {
      return null
    }
    val asksTime = Regex("\\b(may gio|gio hien tai|xem gio|doc gio|bay gio la may gio|gio bay gio)\\b").containsMatchIn(s)
    if (!asksTime) return null

    // Check world clock city
    for ((aliases, label, zoneId) in WORLD_CITIES) {
      if (aliases.any { Regex("(?<![a-z])${Regex.escape(it)}(?![a-z])").containsMatchIn(s) }) {
        val zdt = ZonedDateTime.now(ZoneId.of(zoneId))
        return "Bây giờ ở $label là ${zdt.hour} giờ ${zdt.minute} phút, ${formatSolarSpoken(zdt.toLocalDate())}."
      }
    }

    val now = ZonedDateTime.now(VN_ZONE)
    return "Bây giờ là ${now.hour} giờ ${now.minute} phút, ${formatSolarSpoken(now.toLocalDate())}."
  }

  /**
   * Handles ALL solar calendar, relative weekday, date-difference, week-of-year,
   * and days-in-month questions. Returns null if not a solar calendar question.
   */
  fun handleSolarCalendarQuery(raw: String, today: LocalDate = LocalDate.now(VN_ZONE)): String? {
    val s = normalizeSpokenDates(stripPoliteness(fold(raw)))
    if (Regex("\\b(thoi tiet|nhiet do|mua|am lich|lich am|mung|ram|can chi|con giap|tiet khi|thang nhuan|lich su|ngay nay nam xua|lich hen|su kien|cat dien|xo so|bong da|tu vi|truyen hinh|vtv)\\b").containsMatchIn(s)) {
      return null
    }

    // 1. Tuần thứ mấy trong năm
    if (s.contains("tuan thu may") || s.contains("tuan bao nhieu")) {
      val weekNum = today.get(WeekFields.ISO.weekOfWeekBasedYear())
      return "Hôm nay là tuần thứ $weekNum của năm ${today.year}, ${formatSolarSpoken(today)}."
    }

    // 2. Tháng này / tháng X có bao nhiêu ngày
    if (Regex("thang\\s+(nay|sau|toi|truoc|\\d{1,2})\\s+co\\s+(?:bao nhieu|may)\\s+ngay").containsMatchIn(s)) {
      val m = Regex("thang\\s+(nay|sau|toi|truoc|\\d{1,2})").find(s)!!.groupValues[1]
      val target = when (m) {
        "nay" -> today
        "sau", "toi" -> today.plusMonths(1)
        "truoc" -> today.minusMonths(1)
        else -> LocalDate.of(today.year, m.toInt().coerceIn(1, 12), 1)
      }
      return "Tháng ${target.monthValue} năm ${target.year} có ${target.lengthOfMonth()} ngày."
    }

    // 3. Khoảng cách đến ngày X ("từ hôm nay đến 2/9 còn bao nhiêu ngày")
    if (Regex("(?:con|cach)\\s+(?:bao nhieu|may)\\s+ngay").containsMatchIn(s) &&
      !Regex("\\b(tet|trung thu|gio to|giang sinh|noel|su kien|sinh nhat|ngay gio)\\b").containsMatchIn(s)
    ) {
      val target = resolveSolarDate(raw, today) ?: return null
      var adjusted = target
      if (adjusted.isBefore(today) && !Regex("\\b\\d{4}\\b").containsMatchIn(s)) {
        adjusted = adjusted.plusYears(1)
      }
      val diff = ChronoUnit.DAYS.between(today, adjusted)
      return when {
        diff == 0L -> "Hôm nay chính là ${formatSolarSpoken(adjusted)}."
        diff > 0L -> "Còn $diff ngày nữa là đến ${formatSolarSpoken(adjusted)}."
        else -> "${formatSolarSpoken(adjusted)} đã qua ${-diff} ngày."
      }
    }

    // 4. General solar date/weekday question
    val asksDateOrDow = Regex("\\b(ngay bao nhieu|ngay may|ngay nao|ngay gi|thu may|ngay thang|ngay duong|duong lich)\\b").containsMatchIn(s)
    if (!asksDateOrDow) return null
    val resolved = resolveSolarDate(raw, today) ?: return null
    return formatSolarSpoken(resolved) + "."
  }

  /**
   * Handles ALL Lunar calendar questions:
   * - Solar -> Lunar (today, tomorrow, relative weekday like "thứ hai tuần sau là ngày bao nhiêu âm lịch", specific solar date)
   * - Lunar -> Solar ("ngày 15 tháng 8 âm lịch là ngày mấy dương", "mùng 1 tháng 7 âm lịch là thứ mấy")
   * - Rằm / Mùng 1 upcoming
   * - Leap month of year
   * - Solar term (Tiết khí)
   * - Birth year / Can Chi / Con Giáp ("năm 1995 là năm con gì")
   */
  fun handleLunarQuery(raw: String, today: LocalDate = LocalDate.now(VN_ZONE)): String? {
    val s = normalizeSpokenDates(stripPoliteness(fold(raw)))

    // A. Năm XXXX là năm con gì / Can Chi gì
    Regex("nam\\s+(\\d{4})\\s+(?:la\\s+)?(?:nam\\s+)?(?:con gi|tuoi gi|can chi)").find(s)?.let { m ->
      val y = m.groupValues[1].toInt()
      if (y !in 1900..2199) return "Hiện hỗ trợ tra cứu năm từ 1900 đến 2199."
      return "Năm $y là năm ${canChiYear(y)}, cầm tinh con ${conGiapYear(y)}."
    }

    // B. Năm nay / năm XXXX có tháng nhuận không
    if (s.contains("thang nhuan") || s.contains("nam nhuan am")) {
      val y = Regex("\\b(\\d{4})\\b").find(s)?.groupValues?.get(1)?.toInt() ?: today.year
      val leapMonth = findLeapMonthOfLunarYear(y)
      return if (leapMonth > 0) {
        "Năm âm lịch $y (${canChiYear(y)}) có tháng nhuận là tháng $leapMonth nhuận."
      } else {
        "Năm âm lịch $y (${canChiYear(y)}) không có tháng nhuận."
      }
    }

    // C. Tiết khí hiện tại
    if (s.contains("tiet khi")) {
      val jd = jdFromDate(today.dayOfMonth, today.monthValue, today.year)
      val termIdx = getSolarTermIndex(jd)
      return "Hôm nay ${formatSolarSpoken(today)} đang thuộc tiết khí ${SOLAR_TERMS[termIdx]}."
    }

    // D. Rằm / Mùng 1 tháng này hoặc sắp tới
    if (Regex("\\b(ram thang nay|ngay ram|mung 1 thang toi|mung 1 thang sau|mung 1 thang nay|den ram)\\b").containsMatchIn(s) &&
      !Regex("thang\\s+\\d{1,2}").containsMatchIn(s)
    ) {
      val curLunar = toLunar(today.dayOfMonth, today.monthValue, today.year)
      val askMung1 = s.contains("mung 1")
      val targetDay = if (askMung1) 1 else 15
      var tMonth = curLunar.month
      var tYear = curLunar.year
      if (s.contains("thang toi") || s.contains("thang sau") || curLunar.day > targetDay) {
        tMonth += 1
        if (tMonth > 12) {
          tMonth = 1
          tYear += 1
        }
      }
      val solar = toSolar(targetDay, tMonth, tYear, false)
        ?: return "Chưa tra được ngày âm lịch tương ứng."
      val diff = ChronoUnit.DAYS.between(today, solar)
      val label = if (askMung1) "Mùng 1 tháng $tMonth âm lịch" else "Rằm tháng $tMonth âm lịch"
      val extra = when {
        diff == 0L -> "chính là hôm nay"
        diff > 0L -> "còn $diff ngày nữa"
        else -> "đã qua ${-diff} ngày"
      }
      return "$label rơi vào ${formatSolarSpoken(solar)}, $extra."
    }

    val isLunarTopic = Regex("\\b(am lich|lich am|ngay am|mung may|can chi|doi ngay am|sang duong|sang am)\\b").containsMatchIn(s)
    if (!isLunarTopic) return null

    // E. Lunar -> Solar conversion!
    // Triggered when user says: "15/8 âm lịch là ngày mấy dương", "đổi ngày 1 tháng 5 âm sang dương",
    // "ngày 15 tháng 8 âm lịch năm nay là thứ mấy"
    val explicitLunarToSolar =
      (Regex("(?:ngay|mung)?\\s*(\\d{1,2})\\s*(?:/|-|thang)\\s*(\\d{1,2})(?:\\s*(?:/|-|nam)\\s*(\\d{4}))?\\s*(?:nhuan\\s*)?(?:am lich|am)").containsMatchIn(s)) ||
        (s.contains("am") && (s.contains("sang duong") || s.contains("duong lich") || s.contains("ngay may duong") || s.contains("ngay bao nhieu duong")))

    if (explicitLunarToSolar) {
      val m = Regex("(?:ngay |mung )?(\\d{1,2})\\s*(?:/|-|thang)\\s*(\\d{1,2})(?:\\s*(?:/|-|nam)\\s*(\\d{4}))?").find(s)
      if (m != null) {
        val lDay = m.groupValues[1].toInt()
        val lMonth = m.groupValues[2].toInt()
        val curLunar = toLunar(today.dayOfMonth, today.monthValue, today.year)
        val lYear = m.groupValues[3].toIntOrNull() ?: curLunar.year
        val isLeap = s.contains("nhuan")
        if (lDay !in 1..30 || lMonth !in 1..12 || lYear !in 1900..2199) {
          return "Ngày âm lịch chưa hợp lệ. Bạn hãy nêu rõ ngày, tháng và năm."
        }
        val solar = toSolar(lDay, lMonth, lYear, isLeap)
          ?: return "Không tìm thấy ngày $lDay tháng $lMonth${if (isLeap) " nhuận" else ""} âm lịch năm $lYear."
        val dayStr = if (lDay <= 10) "Mùng $lDay" else "Ngày $lDay"
        return "$dayStr tháng $lMonth${if (isLeap) " nhuận" else ""} âm lịch năm ${canChiYear(lYear)} là ${formatSolarSpoken(solar)}."
      }
    }

    // F. Solar -> Lunar conversion (supports today, tomorrow, relative weekday like "thứ hai tuần sau", explicit date)
    val solar = resolveSolarDate(raw, today) ?: today
    val lunar = toLunar(solar.dayOfMonth, solar.monthValue, solar.year)
    val canChiM = CAN[(lunar.year * 12 + lunar.month + 3) % 10] + " " + CHI[(lunar.month + 1) % 12]
    val canChiD = CAN[(lunar.jd + 9) % 10] + " " + CHI[(lunar.jd + 1) % 12]
    return "${formatSolarSpoken(solar)} là ${formatLunarSpoken(lunar)}, ngày $canChiD, tháng $canChiM."
  }

  /**
   * Handles countdown queries for Tết, Vietnamese holidays, custom launcher countdown, and any future date.
   */
  fun handleCountdownQuery(raw: String, prefs: SharedPreferences, today: LocalDate = LocalDate.now(VN_ZONE)): String? {
    val s = normalizeSpokenDates(stripPoliteness(fold(raw)))
    val isCountdown = Regex("\\b(con bao nhieu ngay|con may ngay|bao lau nua|dem nguoc|tet am|tet nguyen dan|tet duong|trung thu|gio to|giang sinh|noel)\\b").containsMatchIn(s)
    if (!isCountdown) return null
    if (Regex("\\b(sinh nhat|ngay gio|ky niem)\\b").containsMatchIn(s)) return null

    // 1. Custom launcher event countdown
    if (s.contains("su kien cua toi") || s.contains("su kien tu dat") || s.contains("dem nguoc cua toi")) {
      val title = prefs.getString("w_cd_title", "").orEmpty().trim()
      val dateStr = prefs.getString("w_cd_date", "").orEmpty().trim()
      if (title.isBlank() || dateStr.isBlank()) {
        return "Bạn chưa đặt sự kiện đếm ngược riêng trên trình khởi chạy."
      }
      val parsed = runCatching { LocalDate.parse(dateStr) }.getOrNull()
        ?: return "Sự kiện $title chưa có ngày hợp lệ."
      val diff = ChronoUnit.DAYS.between(today, parsed)
      return when {
        diff == 0L -> "Hôm nay chính là ngày $title."
        diff > 0L -> "Còn $diff ngày nữa đến $title, vào ${formatSolarSpoken(parsed)}."
        else -> "Sự kiện $title đã qua ${-diff} ngày."
      }
    }

    // 2. Tết Nguyên Đán
    if (s.contains("tet") && !s.contains("tet duong") && !s.contains("tet tay")) {
      val cur = toLunar(today.dayOfMonth, today.monthValue, today.year)
      val explicitYear = Regex("\\b(\\d{4})\\b").find(s)?.groupValues?.get(1)?.toInt()
      val targetLunarYear = explicitYear ?: if (cur.month == 1 && cur.day == 1) cur.year else cur.year + 1
      if (targetLunarYear !in 1900..2199) return "Hiện hỗ trợ năm từ 1900 đến 2199."
      val tetDate = toSolar(1, 1, targetLunarYear, false) ?: return "Chưa xác định được ngày Tết."
      val diff = ChronoUnit.DAYS.between(today, tetDate)
      val cc = canChiYear(targetLunarYear)
      return when {
        diff == 0L -> "Hôm nay là mùng 1 Tết Nguyên Đán năm $cc. Chúc mừng năm mới!"
        diff > 0L -> "Còn $diff ngày nữa đến Tết Nguyên Đán năm $cc, rơi vào ${formatSolarSpoken(tetDate)}."
        else -> "Tết Nguyên Đán năm $cc đã qua ${-diff} ngày."
      }
    }

    // 3. Tết Trung Thu (15/8 âm)
    if (s.contains("trung thu")) {
      return lunarHolidayCountdown("Tết Trung Thu", 15, 8, today)
    }
    // 4. Giỗ Tổ Hùng Vương (10/3 âm)
    if (s.contains("gio to") || s.contains("hung vuong")) {
      return lunarHolidayCountdown("Giỗ Tổ Hùng Vương", 10, 3, today)
    }
    // 5. Fixed solar holidays
    val solarHolidays = listOf(
      Triple(listOf("tet duong", "tet tay", "nam moi duong"), "Tết Dương lịch", 1 to 1),
      Triple(listOf("30/4", "30 thang 4", "giai phong"), "ngày Giải phóng miền Nam 30 tháng 4", 30 to 4),
      Triple(listOf("1/5", "1 thang 5", "quoc te lao dong"), "ngày Quốc tế Lao động 1 tháng 5", 1 to 5),
      Triple(listOf("2/9", "2 thang 9", "quoc khanh"), "ngày Quốc khánh 2 tháng 9", 2 to 9),
      Triple(listOf("20/11", "20 thang 11", "nha giao"), "ngày Nhà giáo Việt Nam 20 tháng 11", 20 to 11),
      Triple(listOf("giang sinh", "noel", "25/12", "25 thang 12"), "lễ Giáng sinh", 25 to 12),
    )
    for ((keys, name, dm) in solarHolidays) {
      if (keys.any { s.contains(it) }) {
        var target = LocalDate.of(today.year, dm.second, dm.first)
        if (target.isBefore(today)) target = target.plusYears(1)
        val diff = ChronoUnit.DAYS.between(today, target)
        return if (diff == 0L) "Hôm nay chính là $name."
        else "Còn $diff ngày nữa đến $name, rơi vào ${formatSolarSpoken(target)}."
      }
    }

    return null
  }

  private fun lunarHolidayCountdown(name: String, lDay: Int, lMonth: Int, today: LocalDate): String {
    val cur = toLunar(today.dayOfMonth, today.monthValue, today.year)
    var target = toSolar(lDay, lMonth, cur.year, false)
    if (target == null || target.isBefore(today)) {
      target = toSolar(lDay, lMonth, cur.year + 1, false)
    }
    if (target == null) return "Chưa tính được ngày $name."
    val diff = ChronoUnit.DAYS.between(today, target)
    return if (diff == 0L) "Hôm nay chính là $name."
    else "Còn $diff ngày nữa đến $name, rơi vào ${formatSolarSpoken(target)}."
  }

  // ==================== Ho Ngoc Duc Lunar Calendar Core ====================

  fun toSolar(lunarDay: Int, lunarMonth: Int, lunarYear: Int, leap: Boolean): LocalDate? {
    val startJd = jdFromDate(1, 1, lunarYear) - 10
    val endJd = jdFromDate(28, 2, lunarYear + 1) + 10
    for (jd in startJd..endJd) {
      val solar = jdToDate(jd)
      val l = toLunar(solar[0], solar[1], solar[2])
      if (l.year == lunarYear && l.month == lunarMonth && l.day == lunarDay && l.leap == leap) {
        return LocalDate.of(solar[2], solar[1], solar[0])
      }
    }
    // Fallback if user forgot whether it's leap
    if (leap) return toSolar(lunarDay, lunarMonth, lunarYear, false)
    return null
  }

  fun findLeapMonthOfLunarYear(lunarYear: Int): Int {
    val startJd = jdFromDate(1, 1, lunarYear)
    val endJd = jdFromDate(28, 2, lunarYear + 1)
    var jd = startJd
    while (jd <= endJd) {
      val s = jdToDate(jd)
      val l = toLunar(s[0], s[1], s[2])
      if (l.year == lunarYear && l.leap) return l.month
      jd += 14
    }
    return 0
  }

  private fun getSolarTermIndex(jd: Int): Int {
    val lon = sunLongitude(jd - 0.5 - 7.0 / 24.0)
    val deg = lon * 180.0 / Math.PI
    return (floor(deg / 15.0).toInt() % 24 + 24) % 24
  }

  fun jdFromDate(dd: Int, mm: Int, yy: Int): Int {
    val a = (14 - mm) / 12
    val y = yy + 4800 - a
    val m = mm + 12 * a - 3
    var jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    if (jd < 2299161) {
      jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083
    }
    return jd
  }

  fun jdToDate(jd: Int): IntArray {
    val a: Int
    val b: Int
    val c: Int
    if (jd > 2299160) {
      a = jd + 32044
      b = (4 * a + 3) / 146097
      c = a - (b * 146097) / 4
    } else {
      b = 0
      c = jd + 32082
    }
    val d = (4 * c + 3) / 1461
    val e = c - (1461 * d) / 4
    val m = (5 * e + 2) / 153
    val day = e - (153 * m + 2) / 5 + 1
    val month = m + 3 - 12 * (m / 10)
    val year = b * 100 + d - 4800 + m / 10
    return intArrayOf(day, month, year)
  }

  private fun newMoon(k: Int): Double {
    val t = k / 1236.85
    val t2 = t * t
    val t3 = t2 * t
    val dr = Math.PI / 180.0
    var jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3
    jd1 += 0.00033 * sin((166.56 + 132.87 * t - 0.009173 * t2) * dr)
    val m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3
    val mpr = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3
    val f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3
    var c1 = (0.1734 - 0.000393 * t) * sin(m * dr) + 0.0021 * sin(2 * dr * m)
    c1 -= 0.4068 * sin(mpr * dr) + 0.0161 * sin(dr * 2 * mpr)
    c1 -= 0.0004 * sin(dr * 3 * mpr)
    c1 += 0.0104 * sin(dr * 2 * f) - 0.0051 * sin(dr * (m + mpr))
    c1 -= 0.0074 * sin(dr * (m - mpr)) + 0.0004 * sin(dr * (2 * f + m))
    c1 -= 0.0004 * sin(dr * (2 * f - m)) - 0.0006 * sin(dr * (2 * f + mpr))
    c1 += 0.0010 * sin(dr * (2 * f - mpr)) + 0.0005 * sin(dr * (2 * mpr + m))
    val deltaT = if (t < -11) {
      0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3
    } else {
      -0.000278 + 0.000265 * t + 0.000262 * t2
    }
    return jd1 + c1 - deltaT
  }

  private fun getNewMoonDay(k: Int, tz: Double): Int = floor(newMoon(k) + 0.5 + tz / 24.0).toInt()

  private fun sunLongitude(jdn: Double): Double {
    val t = (jdn - 2451545.0) / 36525.0
    val t2 = t * t
    val dr = Math.PI / 180.0
    val m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t * t2
    val l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2
    var dl = (1.914600 - 0.004817 * t - 0.000014 * t2) * sin(dr * m)
    dl += (0.019993 - 0.000101 * t) * sin(dr * 2 * m) + 0.000290 * sin(dr * 3 * m)
    var l = (l0 + dl) * dr
    l -= Math.PI * 2 * floor(l / (Math.PI * 2))
    return l
  }

  private fun getSunLongitude(dayNumber: Int, tz: Double): Int =
    floor(sunLongitude(dayNumber - 0.5 - tz / 24.0) / Math.PI * 6).toInt()

  private fun getLunarMonth11(yy: Int, tz: Double): Int {
    val off = jdFromDate(31, 12, yy) - 2415021
    val k = floor(off / 29.530588853).toInt()
    var nm = getNewMoonDay(k, tz)
    val sunLong = getSunLongitude(nm, tz)
    if (sunLong >= 9) nm = getNewMoonDay(k - 1, tz)
    return nm
  }

  private fun getLeapMonthOffset(a11: Int, tz: Double): Int {
    val k = floor((a11 - 2415021.076998695) / 29.530588853 + 0.5).toInt()
    var last = 0
    var i = 1
    var arc = getSunLongitude(getNewMoonDay(k + i, tz), tz)
    do {
      last = arc
      i++
      arc = getSunLongitude(getNewMoonDay(k + i, tz), tz)
    } while (arc != last && i < 14)
    return i - 1
  }

  fun toLunar(dd: Int, mm: Int, yy: Int): LunarDate {
    val tz = 7.0
    val dayNumber = jdFromDate(dd, mm, yy)
    val k = floor((dayNumber - 2415021.076998695) / 29.530588853).toInt()
    var monthStart = getNewMoonDay(k + 1, tz)
    if (monthStart > dayNumber) monthStart = getNewMoonDay(k, tz)
    var a11 = getLunarMonth11(yy, tz)
    var b11 = a11
    val lunarYear: Int
    if (a11 >= monthStart) {
      lunarYear = yy
      a11 = getLunarMonth11(yy - 1, tz)
    } else {
      lunarYear = yy + 1
      b11 = getLunarMonth11(yy + 1, tz)
    }
    val lunarDay = dayNumber - monthStart + 1
    val diff = floor((monthStart - a11) / 29.0).toInt()
    var lunarLeap = false
    var lunarMonth = diff + 11
    if (b11 - a11 > 365) {
      val leapMonthDiff = getLeapMonthOffset(a11, tz)
      if (diff >= leapMonthDiff) {
        lunarMonth = diff + 10
        if (diff == leapMonthDiff) lunarLeap = true
      }
    }
    if (lunarMonth > 12) lunarMonth -= 12
    val adjustedYear = if (lunarMonth >= 11 && diff < 4) lunarYear - 1 else lunarYear
    return LunarDate(lunarDay, lunarMonth, adjustedYear, lunarLeap, dayNumber)
  }
}
