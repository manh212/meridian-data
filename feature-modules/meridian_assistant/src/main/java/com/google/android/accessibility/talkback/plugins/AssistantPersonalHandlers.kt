package com.google.android.accessibility.talkback.plugins

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.provider.CalendarContract
import org.json.JSONArray
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Offline voice handlers for device/system status (#battery, #status, #ringer, #alarm),
 * personal & wellness widgets (#water, #steps, #checklist, #note, #anniversary, #calendar),
 * and practical Vietnamese offline calculators (EVN 6-tier electricity bill, savings interest, zodiac sign).
 */
internal object AssistantPersonalHandlers {

  private fun vnNum(v: Long): String =
    DecimalFormat("#,##0", DecimalFormatSymbols(Locale.forLanguageTag("vi-VN"))).format(v)

  private fun todayKey(): String =
    LocalDate.now(AssistantVietnameseDates.VN_ZONE).toString()

  /**
   * Tries to handle any offline device, personal, wellness, or calculator voice command.
   * Returns a spoken Vietnamese response, or null if the query does not match.
   */
  fun handle(ctx: Context, prefs: SharedPreferences, raw: String): String? {
    val s = AssistantVietnameseDates.stripPoliteness(AssistantVietnameseDates.fold(raw))

    // 1. EVN 6-tier electricity bill calculator
    handleEvnCalculator(s)?.let { return it }

    // 2. Savings interest calculator
    handleSavingsCalculator(s)?.let { return it }

    // 3. Zodiac sign from birthday ("sinh ngày 15 tháng 5 là cung gì")
    handleZodiacFromBirthday(raw, s)?.let { return it }

    // 4. Device Status (#status)
    if (listOf("tinh trang may", "trang thai may", "kiem tra may", "thong tin may").any { s.contains(it) }) {
      return readSystemStatus(ctx)
    }

    // 5. Battery (#battery)
    if (Regex("\\b(pin con|bao nhieu pin|phan tram pin|may co dang sac|dang sac pin|tinh trang pin|kiem tra pin|xem pin)\\b").containsMatchIn(s)) {
      return readBattery(ctx)
    }

    // 6. Ringer mode (#ringer)
    if (Regex("\\b(che do chuong|dang de chuong|dang im lang|dang rung|chuong hay im lang)\\b").containsMatchIn(s)) {
      return readRingerMode(ctx)
    }

    // 7. Next Alarm (#alarm)
    if (Regex("\\b(bao thuc tiep theo|bao thuc sap toi|co bao thuc nao|may gio bao thuc|kiem tra bao thuc)\\b").containsMatchIn(s)) {
      return readNextAlarm(ctx)
    }

    // 8. Water & Medicine tracker (#water)
    handleWaterAndMedicine(prefs, s)?.let { return it }

    // 9. Steps tracker (#steps)
    handleSteps(prefs, s)?.let { return it }

    // 10. Checklist (#checklist)
    handleChecklist(prefs, raw, s)?.let { return it }

    // 11. Quick Notes (#note)
    handleNotes(prefs, raw, s)?.let { return it }

    // 12. Anniversaries & Birthdays (#anniversary)
    handleAnniversaries(prefs, s)?.let { return it }

    // 13. Calendar events (#calendar)
    if (Regex("\\b(lich hen|cuoc hen|lich trinh|hom nay co lich gi|ngay mai co lich|su kien hom nay|su kien ngay mai)\\b").containsMatchIn(s) &&
      !s.contains("lich su") && !s.contains("truyen hinh") && !s.contains("cat dien") && !s.contains("bong da")
    ) {
      return readCalendarEvents(ctx, s)
    }

    return null
  }

  // ==================== Calculators ====================

  private fun handleEvnCalculator(s: String): String? {
    if (!Regex("\\b(tien dien|so dien|kwh|ky dien|chu dien)\\b").containsMatchIn(s)) return null
    val m = Regex("(\\d{1,5})\\s*(?:so dien|kwh|ky dien|chu dien|so)").find(s)
      ?: Regex("tien dien\\s+(?:cho\\s+)?(\\d{1,5})").find(s)
      ?: return null
    val kwh = m.groupValues[1].toIntOrNull() ?: return null
    if (kwh <= 0) return "Số điện cần lớn hơn 0."

    // EVN 6-tier household retail tariff (VND/kWh, before 8% VAT)
    val tiers = arrayOf(50 to 1893, 50 to 1956, 100 to 2271, 100 to 2860, 100 to 3197, Int.MAX_VALUE to 3302)
    var rem = kwh
    var subtotal = 0L
    for ((limit, rate) in tiers) {
      if (rem <= 0) break
      val used = minOf(rem, limit)
      subtotal += used.toLong() * rate.toLong()
      rem -= used
    }
    val vat = (subtotal * 0.08).roundToLong()
    val total = subtotal + vat
    return "Dùng $kwh số điện sinh hoạt, tiền điện trước thuế khoảng ${vnNum(subtotal)} đồng, cộng 8 phần trăm thuế VAT là khoảng ${vnNum(total)} đồng."
  }

  private fun handleSavingsCalculator(s: String): String? {
    if (!s.contains("gui") || (!s.contains("lai") && !s.contains("tiet kiem"))) return null
    val amtMatch = Regex("(\\d+(?:[.,]\\d+)?)\\s*(trieu|ty|nghin|ngan)").find(s) ?: return null
    val rawAmt = amtMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val mult = when (amtMatch.groupValues[2]) {
      "ty" -> 1_000_000_000.0
      "trieu" -> 1_000_000.0
      else -> 1_000.0
    }
    val principal = rawAmt * mult
    val months = Regex("(\\d{1,3})\\s*thang").find(s)?.groupValues?.get(1)?.toIntOrNull()
      ?: Regex("(\\d{1,2})\\s*nam").find(s)?.groupValues?.get(1)?.toIntOrNull()?.times(12)
      ?: 12
    val rate = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:phan tram|%|nam)").find(s)?.groupValues?.get(1)
      ?.replace(',', '.')?.toDoubleOrNull()
      ?: return null
    val interest = (principal * (rate / 100.0) * (months / 12.0)).roundToLong()
    val total = principal.roundToLong() + interest
    return "Gửi ${vnNum(principal.roundToLong())} đồng kỳ hạn $months tháng, lãi suất $rate phần trăm một năm, tiền lãi ước tính khoảng ${vnNum(interest)} đồng, tổng nhận về khoảng ${vnNum(total)} đồng."
  }

  private fun handleZodiacFromBirthday(raw: String, s: String): String? {
    if (!Regex("\\b(la cung gi|cung hoang dao nao|thuoc cung nao|cung gi)\\b").containsMatchIn(s)) return null
    val norm = AssistantVietnameseDates.normalizeSpokenDates(s)
    val m = Regex("(?:ngay )?(\\d{1,2})\\s*(?:/|-|thang)\\s*(\\d{1,2})").find(norm) ?: return null
    val d = m.groupValues[1].toIntOrNull() ?: return null
    val mo = m.groupValues[2].toIntOrNull() ?: return null
    if (d !in 1..31 || mo !in 1..12) return "Ngày sinh chưa hợp lệ."
    val sign = when (mo) {
      1 -> if (d <= 19) "Ma Kết" else "Bảo Bình"
      2 -> if (d <= 18) "Bảo Bình" else "Song Ngư"
      3 -> if (d <= 20) "Song Ngư" else "Bạch Dương"
      4 -> if (d <= 19) "Bạch Dương" else "Kim Ngưu"
      5 -> if (d <= 20) "Kim Ngưu" else "Song Tử"
      6 -> if (d <= 20) "Song Tử" else "Cự Giải"
      7 -> if (d <= 22) "Cự Giải" else "Sư Tử"
      8 -> if (d <= 22) "Sư Tử" else "Xử Nữ"
      9 -> if (d <= 22) "Xử Nữ" else "Thiên Bình"
      10 -> if (d <= 22) "Thiên Bình" else "Bọ Cạp"
      11 -> if (d <= 21) "Bọ Cạp" else "Nhân Mã"
      else -> if (d <= 21) "Nhân Mã" else "Ma Kết"
    }
    return "Sinh ngày $d tháng $mo thuộc cung hoàng đạo $sign. Bạn có thể nói tử vi cung $sign để nghe dự báo hôm nay."
  }

  // ==================== Device / System ====================

  private fun readBattery(ctx: Context): String {
    val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      ?: return "Chưa đọc được thông tin pin."
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val pct = if (level >= 0) (level * 100 / scale) else -1
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val state = when (status) {
      BatteryManager.BATTERY_STATUS_CHARGING -> "đang sạc"
      BatteryManager.BATTERY_STATUS_FULL -> "đã sạc đầy"
      else -> "không sạc"
    }
    return if (pct >= 0) "Pin hiện tại còn $pct phần trăm, $state." else "Chưa đọc được phần trăm pin."
  }

  private fun readSystemStatus(ctx: Context): String {
    val now = ZonedDateTime.now(AssistantVietnameseDates.VN_ZONE)
    val timePart = "Bây giờ là ${now.hour} giờ ${now.minute} phút"
    val batPart = readBattery(ctx).removeSuffix(".")
    val netPart = runCatching {
      val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
      val caps = cm.getNetworkCapabilities(cm.activeNetwork)
      when {
        caps == null -> "chưa kết nối mạng"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "đang kết nối Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "đang dùng mạng di động"
        else -> "đang có kết nối mạng"
      }
    }.getOrDefault("chưa rõ trạng thái mạng")
    return "$timePart, $batPart, $netPart."
  }

  private fun readRingerMode(ctx: Context): String {
    val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      ?: return "Chưa kiểm tra được chế độ chuông."
    return when (am.ringerMode) {
      AudioManager.RINGER_MODE_SILENT -> "Điện thoại đang ở chế độ im lặng."
      AudioManager.RINGER_MODE_VIBRATE -> "Điện thoại đang ở chế độ rung."
      else -> "Điện thoại đang bật chuông bình thường."
    }
  }

  private fun readNextAlarm(ctx: Context): String {
    val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
      ?: return "Chưa kiểm tra được báo thức."
    val info = am.nextAlarmClock ?: return "Hiện bạn chưa đặt báo thức nào."
    val sdf = SimpleDateFormat("HH 'giờ' mm 'phút', EEEE 'ngày' d 'tháng' M", Locale.forLanguageTag("vi-VN"))
    sdf.timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    return "Báo thức tiếp theo vào lúc ${sdf.format(Date(info.triggerTime))}."
  }

  // ==================== Personal & Wellness Widgets ====================

  private fun ensureWaterDay(prefs: SharedPreferences) {
    val today = todayKey()
    if (today != prefs.getString("w_water_day", "")) {
      prefs.edit()
        .putString("w_water_day", today)
        .putInt("w_water_cups", 0)
        .putBoolean("w_med_m", false)
        .putBoolean("w_med_n", false)
        .putBoolean("w_med_e", false)
        .apply()
    }
  }

  private fun handleWaterAndMedicine(prefs: SharedPreferences, s: String): String? {
    // Log drinking water
    if (Regex("\\b(vua uong|da uong them|them 1 coc|them mot coc|ghi nhan uong nuoc|uong them nuoc)\\b").containsMatchIn(s) &&
      (s.contains("nuoc") || s.contains("coc"))
    ) {
      ensureWaterDay(prefs)
      val add = Regex("(\\d+)\\s*(?:coc|ly)").find(s)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 5) ?: 1
      val cups = prefs.getInt("w_water_cups", 0) + add
      val goal = prefs.getInt("w_water_goal", 8)
      prefs.edit().putInt("w_water_cups", cups).apply()
      val rem = (goal - cups).coerceAtLeast(0)
      return if (rem == 0) "Đã ghi nhận. Hôm nay bạn đã uống $cups cốc nước, hoàn thành mục tiêu $goal cốc!"
      else "Đã ghi nhận. Hôm nay bạn đã uống $cups trên $goal cốc nước, còn thiếu $rem cốc."
    }

    // Query water count
    if (Regex("\\b(uong may coc nuoc|uong bao nhieu nuoc|so coc nuoc|con thieu may coc nuoc)\\b").containsMatchIn(s)) {
      ensureWaterDay(prefs)
      val cups = prefs.getInt("w_water_cups", 0)
      val goal = prefs.getInt("w_water_goal", 8)
      val rem = (goal - cups).coerceAtLeast(0)
      return if (rem == 0) "Hôm nay bạn đã uống $cups cốc nước, đã đạt mục tiêu $goal cốc."
      else "Hôm nay bạn đã uống $cups trên $goal cốc nước, còn thiếu $rem cốc."
    }

    // Log medicine taken
    if (Regex("\\b(danh dau|ghi nhan|da uong|vua uong)\\b").containsMatchIn(s) && s.contains("thuoc") && !s.contains("chua")) {
      ensureWaterDay(prefs)
      val key = when {
        s.contains("sang") -> "w_med_m" to "buổi sáng"
        s.contains("trua") -> "w_med_n" to "buổi trưa"
        s.contains("toi") || s.contains("chieu") -> "w_med_e" to "buổi tối"
        else -> {
          val h = ZonedDateTime.now(AssistantVietnameseDates.VN_ZONE).hour
          when {
            h < 11 -> "w_med_m" to "buổi sáng"
            h < 16 -> "w_med_n" to "buổi trưa"
            else -> "w_med_e" to "buổi tối"
          }
        }
      }
      prefs.edit().putBoolean(key.first, true).apply()
      return "Đã đánh dấu bạn đã uống thuốc ${key.second} hôm nay."
    }

    // Query medicine status
    if (s.contains("uong thuoc") && (s.contains("chua") || s.contains("kiem tra") || s.contains("xem"))) {
      ensureWaterDay(prefs)
      val m = if (prefs.getBoolean("w_med_m", false)) "đã uống" else "chưa uống"
      val n = if (prefs.getBoolean("w_med_n", false)) "đã uống" else "chưa uống"
      val e = if (prefs.getBoolean("w_med_e", false)) "đã uống" else "chưa uống"
      return "Tình trạng uống thuốc hôm nay: buổi sáng $m, buổi trưa $n, buổi tối $e."
    }

    return null
  }

  private fun handleSteps(prefs: SharedPreferences, s: String): String? {
    // Set step goal
    if (s.contains("muc tieu") && s.contains("buoc")) {
      val goal = Regex("(\\d{3,6})").find(s)?.groupValues?.get(1)?.toIntOrNull()
      if (goal != null && goal in 500..100_000) {
        prefs.edit().putInt("w_steps_goal", goal).apply()
        return "Đã đặt mục tiêu đi bộ mỗi ngày là ${vnNum(goal.toLong())} bước."
      }
    }
    if (Regex("\\b(buoc chan|di bo bao nhieu|di duoc may cay so|dot bao nhieu calo|con thieu bao nhieu buoc)\\b").containsMatchIn(s)) {
      val steps = if (todayKey() == prefs.getString("w_steps_day", "")) prefs.getLong("w_steps_today", 0L) else 0L
      val goal = prefs.getInt("w_steps_goal", 6000)
      val km = steps * 0.00072
      val kcal = (steps * 0.04).roundToInt()
      val rem = (goal - steps).coerceAtLeast(0L)
      val kmStr = String.format(Locale.forLanguageTag("vi-VN"), "%.2f", km)
      return if (rem == 0L) {
        "Hôm nay bạn đã đi ${vnNum(steps)} bước, khoảng $kmStr kilômét, tiêu hao khoảng $kcal calo. Bạn đã đạt mục tiêu ${vnNum(goal.toLong())} bước."
      } else {
        "Hôm nay bạn đã đi ${vnNum(steps)} trên ${vnNum(goal.toLong())} bước, khoảng $kmStr kilômét, tiêu hao khoảng $kcal calo. Còn thiếu ${vnNum(rem)} bước nữa đạt mục tiêu."
      }
    }
    return null
  }

  private fun handleChecklist(prefs: SharedPreferences, raw: String, s: String): String? {
    // Add checklist item
    if (Regex("^(?:them|tao)\\s+(?:viec can lam|viec|cong viec)\\s+(.+)$").containsMatchIn(s)) {
      val cleanRaw = raw.replace(Regex("(?i)^(?:hãy\\s+)?(?:thêm|tạo)\\s+(?:việc\\s+cần\\s+làm|việc|công\\s+việc)\\s*[:,-]?\\s*"), "").trim()
      if (cleanRaw.isNotEmpty()) {
        val existing = prefs.getString("w_checklist_items", "").orEmpty()
        val updated = if (existing.isBlank()) "0|$cleanRaw" else "$existing\n0|$cleanRaw"
        prefs.edit().putString("w_checklist_items", updated).apply()
        return "Đã thêm việc cần làm: $cleanRaw."
      }
    }

    // Mark checklist item done
    if (Regex("\\b(danh dau xong|da xong viec|hoan thanh viec)\\b").containsMatchIn(s)) {
      val target = s.replace(Regex("^.*?(?:danh dau xong|da xong viec|hoan thanh viec)\\s*(?:viec)?\\s*"), "").trim()
      val lines = prefs.getString("w_checklist_items", "").orEmpty().split("\n").filter { it.isNotBlank() }.toMutableList()
      val idx = lines.indexOfFirst { line ->
        line.startsWith("0|") && AssistantVietnameseDates.fold(line.substring(2)).contains(target)
      }
      if (idx >= 0 && target.isNotEmpty()) {
        val text = lines[idx].substring(2)
        lines[idx] = "1|$text"
        prefs.edit().putString("w_checklist_items", lines.joinToString("\n")).apply()
        return "Đã đánh dấu hoàn thành việc: $text."
      }
    }

    // Read checklist
    if (Regex("\\b(viec can lam|danh sach viec|con may viec|cong viec hom nay)\\b").containsMatchIn(s)) {
      val lines = prefs.getString("w_checklist_items", "").orEmpty().split("\n").filter { it.isNotBlank() }
      val pending = lines.filter { it.startsWith("0|") }.map { it.substring(2).trim() }
      if (pending.isEmpty()) {
        return if (lines.isEmpty()) "Danh sách việc cần làm hiện đang trống."
        else "Chúc mừng, bạn đã hoàn thành tất cả ${lines.size} việc cần làm."
      }
      val preview = pending.take(6).mapIndexed { i, item -> "${i + 1}, $item" }.joinToString(". ")
      return "Bạn còn ${pending.size} việc chưa làm: $preview."
    }

    return null
  }

  private fun handleNotes(prefs: SharedPreferences, raw: String, s: String): String? {
    // Create a new quick note
    if (Regex("^(?:tao ghi chu|ghi chu moi|luu ghi chu)\\b").containsMatchIn(s)) {
      val body = raw.replace(Regex("(?i)^(?:hãy\\s+)?(?:tạo\\s+ghi\\s+chú|ghi\\s+chú\\s+mới|lưu\\s+ghi\\s+chú)\\s*[:,-]?\\s*"), "").trim()
      if (body.isNotEmpty()) {
        val key = "#note_${System.currentTimeMillis()}"
        prefs.edit()
          .putString("w_note_title_$key", "Ghi chú giọng nói")
          .putString("w_note_body_$key", body)
          .apply()
        return "Đã lưu ghi chú mới: $body."
      }
    }

    // Read notes
    if (Regex("\\b(doc ghi chu|xem ghi chu|ghi chu cua toi|co ghi chu nao)\\b").containsMatchIn(s)) {
      val noteKeys = prefs.all.keys.filter { it.startsWith("w_note_body_") }.sortedDescending()
      if (noteKeys.isEmpty()) return "Hiện bạn chưa có ghi chú nhanh nào trên trình khởi chạy."
      val items = noteKeys.take(5).mapNotNull { bodyKey ->
        val suffix = bodyKey.removePrefix("w_note_body_")
        val title = prefs.getString("w_note_title_$suffix", "").orEmpty().trim()
        val body = prefs.getString(bodyKey, "").orEmpty().trim()
        if (body.isBlank() && title.isBlank()) null
        else if (title.isNotBlank() && body.isNotBlank()) "$title: $body"
        else title.ifBlank { body }
      }
      if (items.isEmpty()) return "Hiện bạn chưa có ghi chú nhanh nào."
      return "Bạn có ${items.size} ghi chú gần đây. " + items.mapIndexed { i, t -> "Ghi chú ${i + 1}, $t" }.joinToString(". ") + "."
    }

    return null
  }

  private fun handleAnniversaries(prefs: SharedPreferences, s: String): String? {
    if (!Regex("\\b(sinh nhat|ngay gio|ky niem)\\b").containsMatchIn(s)) return null
    val arr = runCatching { JSONArray(prefs.getString("w_anniversaries", "[]")) }.getOrNull()
      ?: return "Chưa đọc được danh sách kỷ niệm và sinh nhật."
    if (arr.length() == 0) {
      return "Bạn chưa lưu ngày sinh nhật hay ngày giỗ nào trong tiện ích Kỷ niệm trên trình khởi chạy."
    }
    val today = LocalDate.now(AssistantVietnameseDates.VN_ZONE)
    val upcoming = mutableListOf<Triple<Long, String, LocalDate>>()
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      val title = o.optString("title", "").trim()
      val day = o.optInt("day", 1)
      val month = o.optInt("month", 1)
      val isLunar = o.optBoolean("lunar", false)
      if (title.isBlank()) continue
      val nextDate = if (isLunar) {
        val cur = AssistantVietnameseDates.toLunar(today.dayOfMonth, today.monthValue, today.year)
        val d1 = AssistantVietnameseDates.toSolar(day, month, cur.year, false)
        if (d1 != null && !d1.isBefore(today)) d1 else AssistantVietnameseDates.toSolar(day, month, cur.year + 1, false)
      } else {
        var d1 = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()
        if (d1 != null && d1.isBefore(today)) d1 = d1.plusYears(1)
        d1
      } ?: continue
      val diff = ChronoUnit.DAYS.between(today, nextDate)
      upcoming += Triple(diff, title + if (isLunar) " (âm lịch)" else "", nextDate)
    }
    if (upcoming.isEmpty()) return "Chưa có ngày kỷ niệm hợp lệ nào."
    upcoming.sortBy { it.first }
    val top = upcoming.take(4).joinToString(". ") { (diff, label, date) ->
      val whenStr = if (diff == 0L) "chính là hôm nay" else "còn $diff ngày nữa, vào ${AssistantVietnameseDates.formatSolarSpoken(date)}"
      "$label: $whenStr"
    }
    return "Các ngày sinh nhật và kỷ niệm sắp tới: $top."
  }

  private fun readCalendarEvents(ctx: Context, s: String): String {
    val today = LocalDate.now(AssistantVietnameseDates.VN_ZONE)
    val targetDay = if (s.contains("ngay mai")) today.plusDays(1) else today
    val startMs = targetDay.atStartOfDay(AssistantVietnameseDates.VN_ZONE).toInstant().toEpochMilli()
    val endMs = targetDay.plusDays(1).atStartOfDay(AssistantVietnameseDates.VN_ZONE).toInstant().toEpochMilli() - 1L
    val label = if (targetDay == today) "hôm nay" else "ngày mai"

    return runCatching {
      val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        .appendPath(startMs.toString())
        .appendPath(endMs.toString())
        .build()
      val proj = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY)
      val list = mutableListOf<String>()
      val timeFmt = SimpleDateFormat("HH 'giờ' mm", Locale.forLanguageTag("vi-VN")).apply {
        timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
      }
      ctx.contentResolver.query(uri, proj, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { cur ->
        while (cur.moveToNext() && list.size < 6) {
          val title = cur.getString(0)?.trim().orEmpty()
          if (title.isBlank()) continue
          val begin = cur.getLong(1)
          val allDay = cur.getInt(2) == 1
          list += if (allDay) "$title (cả ngày)" else "$title lúc ${timeFmt.format(Date(begin))}"
        }
      }
      if (list.isEmpty()) "Bạn không có lịch hẹn nào vào $label."
      else "Lịch hẹn $label có ${list.size} sự kiện: " + list.joinToString(". ") + "."
    }.getOrElse {
      "Chưa đọc được lịch hẹn. Bạn hãy cấp quyền Lịch cho Meridian trong cài đặt ứng dụng."
    }
  }
}
