package com.google.android.accessibility.talkback.plugins

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import com.google.android.accessibility.talkback.appstore.AssistantHostCallbacks
import com.google.android.accessibility.talkback.appstore.AssistantPluginBridge
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.sin
import org.json.JSONObject

/**
 * Dynamically loaded full-stack Meridian Assistant plugin (UI + logic). Updates pushed to
 * meridian-data immediately update the Assistant Settings UI and voice/task behavior without
 * requiring a main Meridian APK update.
 */
class MeridianAssistantPlugin : AssistantPluginBridge {

  private val ioExecutor = Executors.newSingleThreadExecutor()
  private val mainHandler = Handler(Looper.getMainLooper())

  override fun buildSettingsScreen(
    fragment: PreferenceFragmentCompat,
    screen: PreferenceScreen,
    host: AssistantHostCallbacks,
  ) {
    val ctx = fragment.requireContext()
    val prefs = host.getPrefs(ctx)

    // Group 1: Assistant & System Integration
    val catGeneral = PreferenceCategory(ctx).apply { title = "Trợ lý Meridian" }
    screen.addPreference(catGeneral)

    catGeneral.addPreference(
      Preference(ctx).apply {
        key = "task_assistant_open"
        title = "Mở Trợ lý Meridian"
        summary = "Nghe lệnh thoại, gọi tiện ích hoặc giao việc bằng AI"
        setOnPreferenceClickListener {
          host.openAssistantDialog(ctx)
          true
        }
      }
    )

    catGeneral.addPreference(
      Preference(ctx).apply {
        key = "assistant_default_system"
        title = "Đặt làm trợ lý mặc định của điện thoại"
        summary = "Mở cài đặt hệ thống để chọn Meridian làm trợ lý kỹ thuật số"
        setOnPreferenceClickListener {
          host.openSystemAssistantSettings(ctx)
          true
        }
      }
    )

    catGeneral.addPreference(
      SwitchPreferenceCompat(ctx).apply {
        key = "pref_voice_commands_continuous"
        title = "Nghe lệnh liên tục"
        summary = "Tự động nghe lệnh tiếp theo sau khi thực hiện xong"
        isChecked = prefs.getBoolean(key, false)
        setOnPreferenceChangeListener { _, newValue ->
          prefs.edit().putBoolean(key, newValue as Boolean).apply()
          true
        }
      }
    )

    // Group 2: Calls & Messaging Defaults
    val catComms = PreferenceCategory(ctx).apply { title = "Gọi điện và nhắn tin" }
    screen.addPreference(catComms)

    catComms.addPreference(
      ListPreference(ctx).apply {
        key = "pref_assistant_default_call_platform"
        title = "Ứng dụng gọi mặc định"
        entries = arrayOf("Hỏi mỗi lần", "Điện thoại (SIM)", "Zalo", "Messenger", "Telegram")
        entryValues = arrayOf("ask", "sim", "zalo", "messenger", "telegram")
        value = prefs.getString(key, "ask")
        summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        setOnPreferenceChangeListener { _, newValue ->
          prefs.edit().putString(key, newValue.toString()).apply()
          true
        }
      }
    )

    catComms.addPreference(
      ListPreference(ctx).apply {
        key = "pref_assistant_default_message_platform"
        title = "Ứng dụng nhắn tin mặc định"
        entries = arrayOf("Hỏi mỗi lần", "Tin nhắn SMS", "Zalo", "Messenger", "Telegram")
        entryValues = arrayOf("ask", "sms", "zalo", "messenger", "telegram")
        value = prefs.getString(key, "ask")
        summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        setOnPreferenceChangeListener { _, newValue ->
          prefs.edit().putString(key, newValue.toString()).apply()
          true
        }
      }
    )

    catComms.addPreference(
      SwitchPreferenceCompat(ctx).apply {
        key = "pref_assistant_confirm_before_send"
        title = "Xác nhận trước khi gửi tin nhắn"
        summary = "Đọc lại nội dung và chờ xác nhận trước khi gửi"
        isChecked = prefs.getBoolean(key, true)
        setOnPreferenceChangeListener { _, newValue ->
          prefs.edit().putBoolean(key, newValue as Boolean).apply()
          true
        }
      }
    )

    // Group 3: AI & Offline Speech
    val catAi = PreferenceCategory(ctx).apply { title = "Trí tuệ nhân tạo và nhận dạng giọng nói" }
    screen.addPreference(catAi)

    val aiPref =
      Preference(ctx).apply {
        key = "task_assistant_ai"
        title = "Mô hình và dịch vụ AI"
        summary = host.getAiSummary(ctx)
        setOnPreferenceClickListener {
          host.openAiPicker(ctx) { summary = host.getAiSummary(ctx) }
          true
        }
      }
    catAi.addPreference(aiPref)

    val offlineVoicePref =
      Preference(ctx).apply {
        key = "assistant_offline_voice"
        title = "Nhận dạng giọng nói tiếng Việt ngoại tuyến"
        summary = host.getOfflineVoiceSummary(ctx)
        setOnPreferenceClickListener {
          host.handleOfflineVoiceClick(ctx) { summary = host.getOfflineVoiceSummary(ctx) }
          true
        }
      }
    catAi.addPreference(offlineVoicePref)

    val assistantVoicePref =
      Preference(ctx).apply {
        key = "assistant_voice"
        title = "Giọng nói trợ lý"
        summary = host.getAssistantVoiceSummary(ctx)
        setOnPreferenceClickListener {
          host.handleAssistantVoiceClick(ctx) { summary = host.getAssistantVoiceSummary(ctx) }
          true
        }
      }
    catAi.addPreference(assistantVoicePref)

    // Group 4: Command Customization & Help
    val catCmds = PreferenceCategory(ctx).apply { title = "Tùy chỉnh lệnh và trợ giúp" }
    screen.addPreference(catCmds)

    catCmds.addPreference(
      Preference(ctx).apply {
        key = "assistant_phrase_list"
        title = "Cụm từ kích hoạt lệnh thoại"
        summary = "Xem và tùy chỉnh câu nói cho từng lệnh"
        setOnPreferenceClickListener {
          host.openPhraseList(fragment)
          true
        }
      }
    )

    catCmds.addPreference(
      Preference(ctx).apply {
        key = "assistant_fixed_list"
        title = "Danh sách câu nói cố định"
        setOnPreferenceClickListener {
          host.openFixedList(fragment)
          true
        }
      }
    )

    catCmds.addPreference(
      Preference(ctx).apply {
        key = "assistant_keyword_list"
        title = "Từ khóa thay thế giọng nói"
        setOnPreferenceClickListener {
          host.openKeywordList(fragment)
          true
        }
      }
    )

    catCmds.addPreference(
      Preference(ctx).apply {
        key = "assistant_help"
        title = "Hướng dẫn lệnh thoại và trợ lý"
        setOnPreferenceClickListener {
          host.openVoiceCommandHelp(ctx)
          true
        }
      }
    )
  }

  override fun onSettingsResume(
    fragment: PreferenceFragmentCompat,
    host: AssistantHostCallbacks,
  ) {
    val ctx = fragment.context ?: return
    fragment.findPreference<Preference>("task_assistant_ai")?.summary = host.getAiSummary(ctx)
    fragment.findPreference<Preference>("assistant_offline_voice")?.summary =
      host.getOfflineVoiceSummary(ctx)
    fragment.findPreference<Preference>("assistant_voice")?.summary =
      host.getAssistantVoiceSummary(ctx)
  }

  override fun handleAssistantTrigger(
    context: Context,
    initialQuery: String?,
    host: AssistantHostCallbacks,
  ): Boolean {
    if (!initialQuery.isNullOrBlank()) {
      return handleVoiceCommand(context, initialQuery, host) ||
        host.runHostVoiceCommand(context, initialQuery.trim())
    }
    host.openAssistantDialog(context)
    return true
  }

  override fun handleVoiceCommand(
    context: Context,
    text: String,
    host: AssistantHostCallbacks,
  ): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    // Do not intercept explicit screen navigation / click / focus commands
    // (e.g. "về màn hình chính và di chuyển tiêu điểm đến lịch âm").
    val norm = normalize(trimmed)
    if (isScreenNavigationCommand(norm)) return false

    val appCtx = context.applicationContext
    val launcherPrefs = appCtx.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE)

    // 1. Vietnamese Lunar Calendar (#lunar) — instant offline calculation
    if (isLunarQuery(norm)) {
      playHostSound(appCtx, "SUCCESS")
      host.speak(appCtx, computeLunarSummaryToday())
      return true
    }

    // 2. Tet Countdown (#countdown) — instant offline calculation
    if (isTetCountdownQuery(norm)) {
      playHostSound(appCtx, "SUCCESS")
      host.speak(appCtx, computeTetCountdown())
      return true
    }

    // 3. Weather (#weather) — reads Meridian Launcher cache or fetches fresh Open-Meteo data
    if (isWeatherQuery(norm)) {
      handleWeatherWidget(appCtx, launcherPrefs, host, wantDetail = norm.contains("du bao") || norm.contains("chi tiet"))
      return true
    }

    // 4. Rain forecast (#rain)
    if (isRainQuery(norm)) {
      handleRainWidget(appCtx, launcherPrefs, host)
      return true
    }

    // 5. Air quality AQI (#aqi)
    if (isAqiQuery(norm)) {
      handleAqiWidget(appCtx, launcherPrefs, host)
      return true
    }

    // 6. Currency exchange (#fx)
    if (isFxQuery(norm)) {
      val summary = launcherPrefs.getString("w_fx_summary", null)
      if (!summary.isNullOrBlank() && !summary.contains("chạm đúp")) {
        host.speak(appCtx, summary)
      } else {
        host.speak(appCtx, "Chưa có dữ liệu tỷ giá. Hãy thêm hoặc chạm đúp tiện ích Tỷ giá ngoại tệ trên màn hình chính để cập nhật.")
      }
      return true
    }

    // 7. Gold price (#gold)
    if (isGoldQuery(norm)) {
      val summary = launcherPrefs.getString("w_gold_summary", null)
      if (!summary.isNullOrBlank() && !summary.contains("chạm đúp")) {
        host.speak(appCtx, summary)
      } else {
        host.speak(appCtx, "Chưa có dữ liệu giá vàng. Hãy thêm hoặc chạm đúp tiện ích Giá vàng trên màn hình chính để cập nhật.")
      }
      return true
    }

    // 8. Current address (#address)
    if (isAddressQuery(norm)) {
      val summary = launcherPrefs.getString("w_addr_summary", null)
      if (!summary.isNullOrBlank() && !summary.contains("chạm đúp")) {
        host.speak(appCtx, summary)
      } else {
        host.speak(appCtx, "Chưa có dữ liệu địa chỉ hiện tại. Hãy cập nhật tiện ích Vị trí hiện tại trên màn hình chính.")
      }
      return true
    }

    // 9. On this day in history (#onthisday)
    if (isOnThisDayQuery(norm)) {
      val summary = launcherPrefs.getString("w_otd_summary", null)
      if (!summary.isNullOrBlank() && !summary.contains("chạm đúp")) {
        host.speak(appCtx, summary)
      } else {
        host.speak(appCtx, "Chưa có dữ liệu Ngày này năm xưa. Hãy chạm đúp tiện ích trên màn hình chính để tải.")
      }
      return true
    }

    return false
  }

  override fun stop(context: Context) {}

  private fun playHostSound(ctx: Context, soundName: String) {
    runCatching {
      val sfxClass = Class.forName("com.google.android.accessibility.talkback.assistantvoice.AssistantSoundEffects")
      val enumClass = Class.forName("com.google.android.accessibility.talkback.assistantvoice.AssistantSoundEffects\$Sound")
      @Suppress("UNCHECKED_CAST")
      val enumVal = java.lang.Enum.valueOf(enumClass as Class<out Enum<*>>, soundName)
      val playMethod = sfxClass.getMethod("play", Context::class.java, enumClass)
      playMethod.invoke(null, ctx.applicationContext, enumVal)
    }
  }


  private fun isScreenNavigationCommand(norm: String): Boolean {
    val navPrefixes = listOf(
      "nhan ", "bam ", "cham ", "chon ", "di chuyen ", "dat tieu diem",
      "chuyen tieu diem", "ve man hinh chinh", "mo ung dung", "nhap ", "viet ", "soan ",
    )
    return navPrefixes.any { norm.startsWith(it) } ||
      norm.contains("di chuyen tieu diem") ||
      norm.contains("dat tieu diem")
  }

  private fun isLunarQuery(norm: String): Boolean =
    (norm.contains("am lich") || norm.contains("lich am") || norm.contains("mung may") || norm.contains("can chi")) &&
      !norm.startsWith("mo ")

  private fun isTetCountdownQuery(norm: String): Boolean =
    norm.contains("dem nguoc tet") ||
      (norm.contains("bao nhieu ngay") && norm.contains("tet")) ||
      norm.contains("bao gio den tet") ||
      norm.contains("may ngay nua den tet")

  private fun isWeatherQuery(norm: String): Boolean =
    (norm.contains("thoi tiet") || norm.contains("nhiet do hom nay") || norm.contains("troi hom nay the nao") ||
      norm.contains("troi co nong") || norm.contains("troi co lanh")) &&
      !norm.startsWith("mo ung dung")

  private fun isRainQuery(norm: String): Boolean =
    norm.contains("canh bao mua") || norm.contains("troi co mua") ||
      norm.contains("hom nay co mua") || norm.contains("sap mua khong")

  private fun isAqiQuery(norm: String): Boolean =
    norm.contains("chat luong khong khi") || norm.contains("chi so aqi") ||
      norm.contains("bui min") || norm.contains("o nhiem khong khi") || norm == "aqi"

  private fun isFxQuery(norm: String): Boolean =
    norm.contains("ty gia") || norm.contains("gia do la") || norm.contains("gia usd")

  private fun isGoldQuery(norm: String): Boolean =
    norm.contains("gia vang")

  private fun isAddressQuery(norm: String): Boolean =
    norm.contains("toi dang o dau") || norm.contains("dia chi hien tai") || norm.contains("vi tri hien tai")

  private fun isOnThisDayQuery(norm: String): Boolean =
    norm.contains("ngay nay nam xua") || norm.contains("hom nay trong lich su")

  private fun handleWeatherWidget(
    ctx: Context,
    prefs: SharedPreferences,
    host: AssistantHostCallbacks,
    wantDetail: Boolean,
  ) {
    val ts = prefs.getLong("w_weather_ts", 0L)
    val cached = if (wantDetail) prefs.getString("w_weather_detail", null) else prefs.getString("w_weather_summary", null)
    val fresh = !cached.isNullOrBlank() && !cached.contains("chạm đúp") && (System.currentTimeMillis() - ts) < TTL_WEATHER_MS
    if (fresh) {
      host.speak(ctx, cached!!)
      return
    }
    playHostSound(ctx, "ACTION_EXEC")
    host.speak(ctx, "Đang cập nhật thời tiết")
    ioExecutor.execute {
      val result = fetchWeatherAndSave(prefs, wantRain = false, wantDetail = wantDetail)
      mainHandler.post {
        host.speak(ctx, result)
      }
    }
  }

  private fun handleRainWidget(ctx: Context, prefs: SharedPreferences, host: AssistantHostCallbacks) {
    val ts = prefs.getLong("w_weather_ts", 0L)
    val cached = prefs.getString("w_rain_summary", null)
    val fresh = !cached.isNullOrBlank() && !cached.contains("chạm đúp") && (System.currentTimeMillis() - ts) < TTL_WEATHER_MS
    if (fresh) {
      host.speak(ctx, cached!!)
      return
    }
    playHostSound(ctx, "ACTION_EXEC")
    host.speak(ctx, "Đang kiểm tra dự báo mưa")
    ioExecutor.execute {
      val result = fetchWeatherAndSave(prefs, wantRain = true, wantDetail = false)
      mainHandler.post {
        host.speak(ctx, result)
      }
    }
  }

  private fun handleAqiWidget(ctx: Context, prefs: SharedPreferences, host: AssistantHostCallbacks) {
    val ts = prefs.getLong("w_aqi_ts", 0L)
    val cached = prefs.getString("w_aqi_summary", null)
    val fresh = !cached.isNullOrBlank() && !cached.contains("chạm đúp") && (System.currentTimeMillis() - ts) < TTL_AQI_MS
    if (fresh) {
      host.speak(ctx, cached!!)
      return
    }
    playHostSound(ctx, "ACTION_EXEC")
    host.speak(ctx, "Đang cập nhật chất lượng không khí")
    ioExecutor.execute {
      val result = fetchAqiAndSave(prefs)
      mainHandler.post {
        host.speak(ctx, result)
      }
    }
  }

  private fun resolveCoords(prefs: SharedPreferences): Triple<Double, Double, String> {
    val latStr = prefs.getString("w_last_gps_lat", "").orEmpty()
    val lonStr = prefs.getString("w_last_gps_lon", "").orEmpty()
    val lat = latStr.toDoubleOrNull()
    val lon = lonStr.toDoubleOrNull()
    if (lat != null && lon != null && lat != 0.0 && lon != 0.0) {
      val city = prefs.getString("w_last_gps_city", "").orEmpty().ifBlank { "vị trí hiện tại" }
      return Triple(lat, lon, city)
    }
    val idx = prefs.getInt("w_city_idx", 0).coerceIn(0, CITIES.lastIndex)
    return CITIES[idx]
  }

  private fun fetchWeatherAndSave(prefs: SharedPreferences, wantRain: Boolean, wantDetail: Boolean): String {
    return try {
      val (lat, lon, city) = resolveCoords(prefs)
      val url =
        "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
          "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
          "&hourly=precipitation_probability,precipitation" +
          "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
          "&timezone=Asia%2FHo_Chi_Minh&forecast_days=3"
      val body = httpGet(url)
      val json = JSONObject(body)
      val cur = json.getJSONObject("current")
      val temp = Math.round(cur.optDouble("temperature_2m", 0.0)).toInt()
      val feels = Math.round(cur.optDouble("apparent_temperature", temp.toDouble())).toInt()
      val hum = Math.round(cur.optDouble("relative_humidity_2m", 0.0)).toInt()
      val wind = Math.round(cur.optDouble("wind_speed_10m", 0.0)).toInt()
      val cond = weatherCodeVi(cur.optInt("weather_code", 0))

      val summary = "Thời tiết $city: ${temp} độ C, cảm giác ${feels} độ, $cond, độ ẩm ${hum}%, gió ${wind} km/h."

      val hourly = json.optJSONObject("hourly")
      val probs = hourly?.optJSONArray("precipitation_probability")
      val precs = hourly?.optJSONArray("precipitation")
      var maxProb = 0
      var totalRain = 0.0
      if (probs != null && precs != null) {
        val nowHour = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).get(Calendar.HOUR_OF_DAY)
        val end = minOf(nowHour + 6, probs.length())
        for (i in nowHour until end) {
          val p = probs.optInt(i, 0)
          if (p > maxProb) maxProb = p
          totalRain += precs.optDouble(i, 0.0)
        }
      }
      val rainSummary =
        if (maxProb >= 50 || totalRain >= 1.0) {
          String.format(Locale.US, "Cảnh báo mưa %s: khả năng mưa %d%% trong 6 giờ tới, lượng khoảng %.1f mm.", city, maxProb, totalRain)
        } else {
          "Dự báo mưa $city: 6 giờ tới ít khả năng mưa, xác suất cao nhất $maxProb%."
        }

      val detailSb = StringBuilder(summary)
      val daily = json.optJSONObject("daily")
      if (daily != null) {
        val tMax = daily.optJSONArray("temperature_2m_max")
        val tMin = daily.optJSONArray("temperature_2m_min")
        val codes = daily.optJSONArray("weather_code")
        val pMax = daily.optJSONArray("precipitation_probability_max")
        if (tMax != null && tMin != null && tMax.length() >= 2) {
          val hi = Math.round(tMax.optDouble(0, 0.0)).toInt()
          val lo = Math.round(tMin.optDouble(0, 0.0)).toInt()
          val p0 = pMax?.optInt(0, 0) ?: 0
          detailSb.append(" Hôm nay từ $lo đến $hi độ, khả năng mưa $p0%.")
          val hi1 = Math.round(tMax.optDouble(1, 0.0)).toInt()
          val lo1 = Math.round(tMin.optDouble(1, 0.0)).toInt()
          val c1 = weatherCodeVi(codes?.optInt(1, 0) ?: 0)
          detailSb.append(" Ngày mai $c1, từ $lo1 đến $hi1 độ.")
        }
      }
      val detail = detailSb.toString()

      prefs.edit()
        .putString("w_weather_summary", summary)
        .putString("w_weather_detail", detail)
        .putString("w_rain_summary", rainSummary)
        .putLong("w_weather_ts", System.currentTimeMillis())
        .apply()

      when {
        wantRain -> rainSummary
        wantDetail -> detail
        else -> summary
      }
    } catch (e: Exception) {
      val fallback = if (wantRain) prefs.getString("w_rain_summary", null) else prefs.getString("w_weather_summary", null)
      if (!fallback.isNullOrBlank() && !fallback.contains("chạm đúp")) {
        "Không cập nhật được mạng, đọc dữ liệu gần nhất: $fallback"
      } else {
        "Không thể tải dữ liệu thời tiết. Hãy kiểm tra kết nối mạng."
      }
    }
  }

  private fun fetchAqiAndSave(prefs: SharedPreferences): String {
    return try {
      val (lat, lon, city) = resolveCoords(prefs)
      val url =
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
          "&current=us_aqi,pm2_5,pm10&timezone=Asia%2FHo_Chi_Minh"
      val json = JSONObject(httpGet(url))
      val cur = json.getJSONObject("current")
      val aqi = cur.optInt("us_aqi", 0)
      val pm25 = Math.round(cur.optDouble("pm2_5", 0.0)).toInt()
      val pm10 = Math.round(cur.optDouble("pm10", 0.0)).toInt()
      val level = when {
        aqi <= 50 -> "Tốt"
        aqi <= 100 -> "Trung bình"
        aqi <= 150 -> "Kém cho nhóm nhạy cảm"
        aqi <= 200 -> "Xấu"
        aqi <= 300 -> "Rất xấu"
        else -> "Nguy hại"
      }
      val summary = "Chất lượng không khí $city: AQI $aqi ($level), bụi mịn PM2.5 là $pm25, PM10 là $pm10."
      prefs.edit()
        .putString("w_aqi_summary", summary)
        .putLong("w_aqi_ts", System.currentTimeMillis())
        .apply()
      summary
    } catch (_: Exception) {
      val fallback = prefs.getString("w_aqi_summary", null)
      if (!fallback.isNullOrBlank() && !fallback.contains("chạm đúp")) {
        "Không cập nhật được mạng, đọc dữ liệu gần nhất: $fallback"
      } else {
        "Không thể tải dữ liệu chất lượng không khí. Hãy kiểm tra kết nối mạng."
      }
    }
  }

  private fun httpGet(urlStr: String): String {
    val conn = URL(urlStr).openConnection() as HttpURLConnection
    conn.connectTimeout = 8_000
    conn.readTimeout = 8_000
    conn.requestMethod = "GET"
    conn.setRequestProperty("User-Agent", "MeridianAssistant/1.0")
    try {
      BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
        return reader.readText()
      }
    } finally {
      conn.disconnect()
    }
  }

  private fun weatherCodeVi(code: Int): String = when (code) {
    0 -> "Trời quang"
    1 -> "Ít mây"
    2 -> "Có mây rải rác"
    3 -> "Nhiều mây"
    45, 48 -> "Có sương mù"
    51, 53, 55 -> "Mưa phùn"
    61 -> "Mưa nhẹ"
    63 -> "Mưa vừa"
    65 -> "Mưa to"
    80, 81, 82 -> "Mưa rào"
    95 -> "Có dông"
    96, 99 -> "Dông kèm mưa đá"
    else -> "Có mây"
  }

  private fun normalize(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
      .replace(Regex("\\p{M}+"), "")
      .replace('đ', 'd')
      .replace(Regex("[^a-z0-9\\s]"), " ")
      .replace(Regex("\\s+"), " ")
      .trim()

  // ==================== Offline Vietnamese Lunar Calendar (Ho Ngoc Duc) ====================

  private fun computeLunarSummaryToday(): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))
    val d = cal.get(Calendar.DAY_OF_MONTH)
    val m = cal.get(Calendar.MONTH) + 1
    val y = cal.get(Calendar.YEAR)
    val lunar = toLunar(d, m, y)
    val leap = if (lunar.leap) " nhuận" else ""
    val canChiY = CAN[(lunar.year + 6) % 10] + " " + CHI[(lunar.year + 8) % 12]
    val canChiM = CAN[(lunar.year * 12 + lunar.month + 3) % 10] + " " + CHI[(lunar.month + 1) % 12]
    val canChiD = CAN[(lunar.jd + 9) % 10] + " " + CHI[(lunar.jd + 1) % 12]
    return "Hôm nay dương lịch là ngày $d tháng $m năm $y, tức âm lịch ngày ${lunar.day} tháng ${lunar.month}$leap năm $canChiY, ngày $canChiD, tháng $canChiM."
  }

  private fun computeTetCountdown(): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))
    val d = cal.get(Calendar.DAY_OF_MONTH)
    val m = cal.get(Calendar.MONTH) + 1
    val y = cal.get(Calendar.YEAR)
    val todayJd = jdFromDate(d, m, y)
    val cur = toLunar(d, m, y)
    val targetLunarYear = if (cur.month == 1 && cur.day == 1) cur.year else cur.year + 1
    val tetJd = findLunarNewYearJd(targetLunarYear)
    val diff = tetJd - todayJd
    val canChi = CAN[(targetLunarYear + 6) % 10] + " " + CHI[(targetLunarYear + 8) % 12]
    return if (diff <= 0) {
      "Hôm nay là mùng 1 Tết Nguyên Đán năm $canChi!"
    } else {
      "Còn $diff ngày nữa đến Tết Nguyên Đán năm $canChi."
    }
  }

  private fun findLunarNewYearJd(lunarYear: Int): Int {
    val jan1 = jdFromDate(1, 1, lunarYear)
    for (offset in 0..60) {
      val jd = jan1 + offset
      val solar = jdToDate(jd)
      val l = toLunar(solar[0], solar[1], solar[2])
      if (l.year == lunarYear && l.month == 1 && l.day == 1 && !l.leap) return jd
    }
    return jan1
  }

  private data class LunarDate(val day: Int, val month: Int, val year: Int, val leap: Boolean, val jd: Int)

  private fun jdFromDate(dd: Int, mm: Int, yy: Int): Int {
    val a = (14 - mm) / 12
    val y = yy + 4800 - a
    val m = mm + 12 * a - 3
    var jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    if (jd < 2299161) {
      jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083
    }
    return jd
  }

  private fun jdToDate(jd: Int): IntArray {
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

  private fun toLunar(dd: Int, mm: Int, yy: Int): LunarDate {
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

  companion object {
    private const val LAUNCHER_PREFS = "meridian_launcher"
    private const val TTL_WEATHER_MS = 30 * 60 * 1000L
    private const val TTL_AQI_MS = 60 * 60 * 1000L

    private val CAN = arrayOf("Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý")
    private val CHI = arrayOf("Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi")

    private val CITIES = listOf(
      Triple(21.0285, 105.8542, "Hà Nội"),
      Triple(10.8231, 106.6297, "TP. Hồ Chí Minh"),
      Triple(16.0544, 108.2022, "Đà Nẵng"),
      Triple(20.8449, 106.6881, "Hải Phòng"),
      Triple(10.0452, 105.7469, "Cần Thơ"),
      Triple(16.4637, 107.5909, "Huế"),
      Triple(12.2388, 109.1967, "Nha Trang"),
    )
  }
}
