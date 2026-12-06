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
import java.net.URLEncoder
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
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
  private val requestGeneration = AtomicLong()
  @Volatile private var activeConnection: HttpURLConnection? = null
  private var activeFetchToken = 0L
  @Volatile private var pendingDataToken = 0L
  private var lastWeatherQuery: AssistantQueries.WeatherQuery? = null
  private var weatherQueryAt = 0L
  private var awaitingWeatherPlace = false
  private var lastExchange: AssistantQueries.ExchangeQuery? = null
  private var exchangeAt = 0L
  private var dataTimeout: Runnable? = null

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
        entries = arrayOf("Hỏi mỗi lần", "Điện thoại (SIM)", "Zalo", "Messenger", "Telegram", "WhatsApp")
        entryValues = arrayOf("ask", "phone", "zalo", "messenger", "telegram", "whatsapp")
        value = prefs.getString(key, "ask").let { if (it == "sim") "phone" else it }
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
        entries = arrayOf("Hỏi mỗi lần", "Tin nhắn SMS", "Zalo", "Messenger", "Telegram", "WhatsApp")
        entryValues = arrayOf("ask", "sms", "zalo", "messenger", "telegram", "whatsapp")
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
    if (AssistantQueries.cancelCommand(trimmed)) {
      stop(context)
      clearConversation()
      host.speak(context, "Đã hủy yêu cầu")
      return true
    }
    val token = requestGeneration.incrementAndGet()
    pendingDataToken = 0L
    activeConnection?.disconnect()
    if (isScreenNavigationCommand(norm) && !trimmed.lowercase(Locale.ROOT).startsWith("mưa") &&
        !norm.startsWith("nhan dan te") || AssistantQueries.actionCommand(trimmed)) {
      lastWeatherQuery = null
      lastExchange = null
      awaitingWeatherPlace = false
      return false
    }

    val appCtx = context.applicationContext
    val launcherPrefs = appCtx.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE)
    if (AssistantQueries.incompleteQuestion(trimmed)) {
      host.speak(appCtx, "Bạn muốn hỏi ngày tháng hay thông tin nào khác?")
      return true
    }
    if (AssistantQueries.calendarQuery(trimmed)) {
      lastWeatherQuery = null
      awaitingWeatherPlace = false
      lastExchange = null
      val date = runCatching { AssistantQueries.calendarDate(trimmed) }.getOrElse {
        host.speak(appCtx, "Ngày tháng chưa hợp lệ. Hãy nêu ngày, tháng và năm")
        return true
      }
      host.speak(appCtx, date.format(java.time.format.DateTimeFormatter.ofPattern(
        "EEEE, 'ngày' d 'tháng' M 'năm' yyyy", Locale("vi", "VN"))))
      return true
    }
    val previous = lastWeatherQuery.takeIf { System.currentTimeMillis() - weatherQueryAt < 5 * 60_000L }
    val weather = try {
      AssistantQueries.weather(trimmed, previous, awaitingWeatherPlace && previous != null)
    } catch (error: java.time.DateTimeException) {
      host.speak(appCtx, "Ngày tháng chưa hợp lệ. Hãy nêu ngày, tháng và năm")
      return true
    } catch (error: IllegalArgumentException) {
      host.speak(appCtx, error.message ?: "Chưa xác định được ngày hoặc địa điểm")
      return true
    }
    if (weather != null) {
      lastExchange = null
      lastWeatherQuery = weather
      weatherQueryAt = System.currentTimeMillis()
      handleWeatherQuery(appCtx, launcherPrefs, host, weather, token)
      return true
    }
    lastWeatherQuery = null
    awaitingWeatherPlace = false

    // 1. Vietnamese Lunar Calendar (#lunar) — instant offline calculation
    if (isLunarQuery(norm)) {
      lastExchange = null
      playHostSound(appCtx, "SUCCESS")
      val answer = runCatching { computeLunarSummary(trimmed) }.getOrElse { "Ngày tháng chưa hợp lệ. Hãy nêu ngày, tháng và năm" }
      host.speak(appCtx, answer)
      return true
    }

    // 2. Tet Countdown (#countdown) — instant offline calculation
    if (isTetCountdownQuery(norm)) {
      lastExchange = null
      playHostSound(appCtx, "SUCCESS")
      host.speak(appCtx, runCatching { computeTetCountdown(trimmed) }.getOrElse { "Năm chưa hợp lệ. Hiện hỗ trợ năm từ 1900 đến 2199" })
      return true
    }

    val exchange = try {
      AssistantQueries.exchange(trimmed, lastExchange.takeIf { System.currentTimeMillis() - exchangeAt < 5 * 60_000L })
    } catch (error: IllegalArgumentException) {
      host.speak(appCtx, error.message ?: "Chưa xác định được số tiền")
      return true
    }
    if (exchange != null) {
      lastExchange = exchange
      exchangeAt = System.currentTimeMillis()
      if (Regex("\\b(hom qua|ngay mai|ngay kia|tuan sau|tuan truoc|nam \\d|ngay \\d|thang \\d)").containsMatchIn(norm)) {
        host.runTaskPrompt(appCtx, "Tra cứu $trimmed. Dùng nguồn đúng ngày được hỏi và nêu nguồn trong câu trả lời.")
        return true
      }
      runDataQuery(appCtx, launcherPrefs, host, "fx_${exchange.amount}_${exchange.from}_${exchange.to}", 60 * 60_000L, token) {
        fetchExchange(exchange)
      }
      return true
    }
    lastExchange = null

    // 7. Gold price (#gold)
    if (isGoldQuery(norm)) {
      if (Regex("\\b(sjc|nhan|trong nuoc|mua vao|ban ra|hom qua|ngay mai|ngay kia|tuan sau|tuan truoc|nam \\d|ngay \\d|thang \\d)").containsMatchIn(norm)) {
        host.runTaskPrompt(appCtx, "Tra cứu $trimmed. Đọc nguồn đang cập nhật, nêu loại vàng, đơn vị, thời điểm và nguồn dữ liệu trong câu trả lời.")
      } else {
        runDataQuery(appCtx, launcherPrefs, host, "gold_world", 15 * 60_000L, token, ::fetchGold)
      }
      return true
    }

    // 8. Current address (#address)
    if (isAddressQuery(norm)) {
      val summary = launcherPrefs.getString("w_addr_summary", null)
      val timestamp = launcherPrefs.getLong("w_addr_ts", 0)
      if (!summary.isNullOrBlank() && !summary.contains("chạm đúp")) {
        val age = System.currentTimeMillis() - timestamp
        host.speak(appCtx, if (timestamp > 0 && age in 0..15 * 60_000L) summary
          else "Vị trí đã lưu${if (timestamp > 0) " lúc ${formatTime(timestamp)}" else ""}. $summary")
      } else {
        host.speak(appCtx, "Chưa có dữ liệu địa chỉ hiện tại. Hãy cập nhật tiện ích Vị trí hiện tại trên màn hình chính.")
      }
      return true
    }

    // 9. On this day in history (#onthisday)
    if (isOnThisDayQuery(norm)) {
      val summary = launcherPrefs.getString("w_otd_summary", null)
      val date = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
      val dayKey = "${date.monthValue}-${date.dayOfMonth}"
      if (!summary.isNullOrBlank() && !summary.contains("chạm đúp") && launcherPrefs.getString("w_otd_day", "") == dayKey) {
        host.speak(appCtx, summary)
      } else {
        host.runTaskPrompt(appCtx, "Tra cứu các sự kiện ngày ${date.dayOfMonth} tháng ${date.monthValue} trong lịch sử từ Wikipedia. Đọc nguồn và nêu nguồn trong câu trả lời.")
      }
      return true
    }

    return false
  }

  fun hasPendingWork(): Boolean = pendingDataToken != 0L

  override fun stop(context: Context) {
    pendingDataToken = 0L
    requestGeneration.incrementAndGet()
    activeConnection?.disconnect()
    dataTimeout?.let(mainHandler::removeCallbacks)
    dataTimeout = null
  }

  fun clearConversation() {
    lastWeatherQuery = null
    awaitingWeatherPlace = false
    lastExchange = null
  }

  fun close(context: Context) {
    stop(context)
    clearConversation()
    mainHandler.removeCallbacksAndMessages(null)
    ioExecutor.shutdownNow()
  }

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
      "gui ", "goi ", "mua ", "thanh toan ", "chuyen tien ",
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

  private fun isGoldQuery(norm: String): Boolean = norm.contains("gia vang")

  private fun isAddressQuery(norm: String): Boolean = AssistantQueries.addressQuery(norm)

  private fun isOnThisDayQuery(norm: String): Boolean =
    norm.contains("ngay nay nam xua") || norm.contains("hom nay trong lich su")

  private fun handleWeatherQuery(
    ctx: Context,
    prefs: SharedPreferences,
    host: AssistantHostCallbacks,
    query: AssistantQueries.WeatherQuery,
    token: Long,
  ) {
    if (query.day !in 0..7 || query.kind == AssistantQueries.WeatherKind.AQI && query.day != 0) {
      host.speak(ctx, if (query.kind == AssistantQueries.WeatherKind.AQI) "Hiện chỉ có chất lượng không khí hiện tại" else "Hiện có dự báo trong tám ngày tới")
      return
    }
    val current = if (query.location == null) savedCoords(prefs, !query.useCurrentLocation) else null
    if (query.location == null && current == null) {
      awaitingWeatherPlace = true
      val question = "Bạn muốn xem ở địa điểm nào?"
      val listening = runCatching {
        val serviceClass = Class.forName("com.google.android.accessibility.talkback.TalkBackService")
        val service = serviceClass.getMethod("getInstance").invoke(null) ?: return@runCatching false
        val answer = java.util.function.Consumer<String?> { text ->
          if (text.isNullOrBlank()) { stop(ctx); clearConversation() }
          else if (!handleVoiceCommand(ctx, text, host)) {
            clearConversation()
            host.runHostVoiceCommand(ctx, text)
          }
        }
        serviceClass.getMethod("requestVoiceAnswer", String::class.java, java.util.function.Consumer::class.java)
          .invoke(service, question, answer) == true
      }.getOrDefault(false)
      if (!listening) host.speak(ctx, question)
      return
    }
    awaitingWeatherPlace = false
    val placeKey = query.location?.let(AssistantQueries::normalize) ?: "${current!!.first}_${current.second}"
    val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toString()
    val key = "weather_${placeKey}_${query.kind}_${query.day}_${query.detail}_$today"
    runDataQuery(ctx, prefs, host, key, TTL_WEATHER_MS, token) {
      val coords = current ?: findPlace(prefs, query.location!!)
      if (query.kind == AssistantQueries.WeatherKind.AQI) fetchAqi(coords) else fetchWeather(coords, query)
    }
  }

  private fun savedCoords(prefs: SharedPreferences, allowSelectedCity: Boolean): Triple<Double, Double, String>? {
    val lat = prefs.getString("w_last_gps_lat", null)?.toDoubleOrNull()
    val lon = prefs.getString("w_last_gps_lon", null)?.toDoubleOrNull()
    val age = System.currentTimeMillis() - prefs.getLong("w_last_gps_ts", 0)
    if (age in 0..15 * 60_000L && lat != null && lon != null && lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
      return Triple(lat, lon, prefs.getString("w_last_gps_place", null).orEmpty().ifBlank { "vị trí đã lưu" })
    }
    if (!allowSelectedCity || !prefs.contains("w_city_idx")) return null
    return CITIES.getOrNull(prefs.getInt("w_city_idx", -1))
  }

  private fun findPlace(prefs: SharedPreferences, query: String): Triple<Double, Double, String> {
    CITIES.firstOrNull { normalize(it.third).replace("tp. ", "") == normalize(query).replace("tp. ", "") }?.let { return it }
    val key = "assistant_place_${normalize(query)}"
    prefs.getString(key, null)?.let { raw ->
      runCatching {
        val cached = JSONObject(raw)
        return Triple(cached.getDouble("lat"), cached.getDouble("lon"), cached.getString("name"))
      }
    }
    val encoded = URLEncoder.encode(query, "UTF-8")
    val results = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=vi&format=json"))
      .optJSONArray("results") ?: throw IllegalArgumentException("Chưa tìm được $query. Hãy nêu thêm tỉnh hoặc quốc gia")
    val places = (0 until results.length()).map { results.getJSONObject(it) }
    val exact = places.filter { normalize(it.optString("name")) == normalize(query) }
    val matches = if (exact.isEmpty()) places else exact
    require(matches.size == 1) { "Có nhiều địa điểm tên $query. Hãy nêu thêm tỉnh hoặc quốc gia" }
    val result = matches.single()
    val lat = result.getDouble("latitude")
    val lon = result.getDouble("longitude")
    require(lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) { "Dữ liệu địa điểm chưa hợp lệ" }
    val name = listOf(result.getString("name"), result.optString("admin1"), result.optString("country"))
      .filter { it.isNotBlank() }.distinct().joinToString(", ")
    prefs.edit().putString(key, JSONObject().put("lat", lat).put("lon", lon).put("name", name).toString()).apply()
    trimCache(prefs, "assistant_place_")
    return Triple(lat, lon, name)
  }

  private fun runDataQuery(
    ctx: Context,
    prefs: SharedPreferences,
    host: AssistantHostCallbacks,
    key: String,
    ttl: Long,
    token: Long,
    fetch: () -> String,
  ) {
    val cacheKey = "assistant_data_$key"
    val cached = prefs.getString(cacheKey, null)
    val timestamp = prefs.getLong("${cacheKey}_time", 0)
    val age = System.currentTimeMillis() - timestamp
    if (!cached.isNullOrBlank() && age in 0 until ttl) {
      host.speak(ctx, cached)
      return
    }
    pendingDataToken = token
    val timedOut = Runnable {
      if (requestGeneration.get() == token && pendingDataToken == token) {
        stop(ctx)
        host.speak(ctx, "Lấy dữ liệu quá lâu. Yêu cầu đã dừng, hãy thử lại")
      }
    }
    dataTimeout?.let(mainHandler::removeCallbacks)
    dataTimeout = timedOut
    mainHandler.postDelayed(timedOut, 30_000L)
    ioExecutor.execute {
      if (requestGeneration.get() != token) return@execute
      activeFetchToken = token
      val result = runCatching(fetch)
      if (requestGeneration.get() != token) return@execute
      val response = result.getOrElse { failure ->
        when {
          failure is IllegalArgumentException -> failure.message ?: "Chưa xác định được yêu cầu"
          !cached.isNullOrBlank() && age in 0..86_400_000L -> "Chưa cập nhật được. Bản lưu lúc ${formatTime(timestamp)}. $cached"
          else -> "Chưa lấy được dữ liệu. Hãy thử lại"
        }
      }
      if (result.isSuccess) prefs.edit().putString(cacheKey, response).putLong("${cacheKey}_time", System.currentTimeMillis()).apply()
      mainHandler.post {
        if (requestGeneration.get() == token) {
          mainHandler.removeCallbacks(timedOut)
          if (dataTimeout === timedOut) dataTimeout = null
          pendingDataToken = 0L
          trimCache(prefs, "assistant_data_")
          if (key.startsWith("weather_") && result.exceptionOrNull() is IllegalArgumentException) awaitingWeatherPlace = true
          host.speak(ctx, response)
        }
      }
    }
  }

  private fun trimCache(prefs: SharedPreferences, prefix: String) {
    val keys = prefs.all.keys.filter { it.startsWith(prefix) && !it.endsWith("_time") }
    if (keys.size <= 64) return
    val editor = prefs.edit()
    keys.sortedBy { prefs.getLong("${it}_time", 0L) }.take(keys.size - 64).forEach {
      editor.remove(it).remove("${it}_time")
    }
    editor.apply()
  }

  private fun fetchWeather(coords: Triple<Double, Double, String>, query: AssistantQueries.WeatherQuery): String {
    val (lat, lon, city) = coords
    val json = JSONObject(httpGet(
      "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
        "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
        "&hourly=precipitation_probability,precipitation" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
        "&timezone=auto&forecast_days=8"
    ))
    val daily = json.getJSONObject("daily")
    fun daySummary(day: Int): String {
      val date = daily.getJSONArray("time").getString(day)
      val high = daily.getJSONArray("temperature_2m_max").getDouble(day)
      val low = daily.getJSONArray("temperature_2m_min").getDouble(day)
      val rain = daily.getJSONArray("precipitation_probability_max").getInt(day)
      require(high.isFinite() && low.isFinite() && rain in 0..100) { "Dữ liệu dự báo chưa hợp lệ" }
      val condition = weatherCodeVi(daily.getJSONArray("weather_code").getInt(day))
      return "$city ngày $date, $condition, từ ${Math.round(low)} đến ${Math.round(high)} độ C, khả năng mưa $rain%."
    }
    if (query.day > 0) return daySummary(query.day) + " Nguồn Open-Meteo."
    val current = json.getJSONObject("current")
    if (query.kind == AssistantQueries.WeatherKind.RAIN) {
      val hourly = json.getJSONObject("hourly")
      val times = hourly.getJSONArray("time")
      val nowHour = current.getString("time").take(13)
      val start = (0 until times.length()).firstOrNull { times.getString(it).take(13) >= nowHour }
        ?: error("Chưa có dữ liệu mưa cho giờ hiện tại")
      val range = start until minOf(start + 6, times.length())
      val chance = range.maxOf { hourly.getJSONArray("precipitation_probability").getInt(it) }
      val rain = range.sumOf { hourly.getJSONArray("precipitation").getDouble(it) }
      return String.format(Locale.forLanguageTag("vi-VN"), "Dự báo mưa %s, %d giờ tới, khả năng cao nhất %d%%, lượng khoảng %.1f mm. Nguồn Open-Meteo.", city, range.count(), chance, rain)
    }
    val temperature = Math.round(current.getDouble("temperature_2m"))
    val feels = Math.round(current.getDouble("apparent_temperature"))
    val humidity = current.getInt("relative_humidity_2m")
    val wind = Math.round(current.getDouble("wind_speed_10m"))
    val condition = weatherCodeVi(current.getInt("weather_code"))
    val summary = "Thời tiết $city, $temperature độ C, cảm giác $feels độ, $condition, độ ẩm $humidity%, gió $wind km/h."
    val detail = if (query.detail) " " + (0..2).joinToString(" ", transform = ::daySummary) else ""
    return "$summary$detail Nguồn Open-Meteo, lúc ${current.getString("time").replace('T', ' ')}."
  }

  private fun fetchAqi(coords: Triple<Double, Double, String>): String {
    val (lat, lon, city) = coords
    val current = JSONObject(httpGet(
      "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=us_aqi,pm2_5,pm10&timezone=auto"
    )).getJSONObject("current")
    val aqi = current.getInt("us_aqi")
    require(aqi >= 0) { "Dữ liệu chất lượng không khí chưa hợp lệ" }
    val level = when {
      aqi <= 50 -> "Tốt"
      aqi <= 100 -> "Trung bình"
      aqi <= 150 -> "Kém cho nhóm nhạy cảm"
      aqi <= 200 -> "Xấu"
      aqi <= 300 -> "Rất xấu"
      else -> "Nguy hại"
    }
    return "Chất lượng không khí $city, AQI $aqi, $level, PM2.5 ${Math.round(current.getDouble("pm2_5"))}, PM10 ${Math.round(current.getDouble("pm10"))}. Nguồn Open-Meteo, lúc ${current.getString("time").replace('T', ' ')}."
  }

  private fun fetchExchange(query: AssistantQueries.ExchangeQuery): String {
    val json = JSONObject(httpGet("https://open.er-api.com/v6/latest/USD"))
    val rates = json.getJSONObject("rates")
    val from = rates.getDouble(query.from)
    val to = rates.getDouble(query.to)
    require(from.isFinite() && from > 0 && to.isFinite() && to > 0) { "Dữ liệu tỷ giá chưa hợp lệ" }
    val result = query.amount.multiply(to.toBigDecimal()).divide(from.toBigDecimal(), 8, RoundingMode.HALF_UP)
    val amount = DecimalFormat("#,##0.########", DecimalFormatSymbols(Locale.forLanguageTag("vi-VN")))
    val output = if (query.to == "VND") result.setScale(0, RoundingMode.HALF_UP) else result.setScale(4, RoundingMode.HALF_UP)
    val updated = json.optLong("time_last_update_unix", 0).takeIf { it > 0 }?.times(1000)
    val timestamp = updated?.let { "cập nhật ${formatTime(it)}" } ?: "nguồn chưa ghi thời điểm cập nhật"
    return "${amount.format(query.amount)} ${query.from} bằng khoảng ${amount.format(output)} ${query.to}. Tỷ giá tham khảo từ ExchangeRate-API, $timestamp."
  }

  private fun fetchGold(): String {
    val response = runCatching {
      val price = JSONObject(httpGet("https://api.gold-api.com/price/XAU")).getDouble("price")
      require(price.isFinite() && price > 0)
      price to "Gold API"
    }.getOrElse {
      val item = JSONObject(httpGet("https://data-asg.goldprice.org/dbXRates/USD")).getJSONArray("items").getJSONObject(0)
      item.getDouble("xauPrice") to "GoldPrice.org"
    }
    require(response.first.isFinite() && response.first > 0) { "Dữ liệu giá vàng chưa hợp lệ" }
    val price = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.forLanguageTag("vi-VN"))).format(response.first)
    return "Giá vàng thế giới khoảng $price USD mỗi ounce. Nguồn ${response.second}, lấy dữ liệu ${formatTime(System.currentTimeMillis())}."
  }

  private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.forLanguageTag("vi-VN"))
      .apply { timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh") }.format(java.util.Date(timestamp))

  private fun httpGet(urlStr: String): String {
    check(requestGeneration.get() == activeFetchToken) { "Yêu cầu đã được hủy" }
    val conn = URL(urlStr).openConnection() as HttpURLConnection
    activeConnection = conn
    conn.connectTimeout = 8_000
    conn.readTimeout = 8_000
    conn.requestMethod = "GET"
    conn.setRequestProperty("User-Agent", "MeridianAssistant/1.0")
    try {
      BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
        return AssistantDataLimits.read(reader) { requestGeneration.get() == activeFetchToken }
      }
    } finally {
      if (activeConnection === conn) activeConnection = null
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
    56, 57 -> "Mưa phùn đóng băng"
    61 -> "Mưa nhẹ"
    63 -> "Mưa vừa"
    65 -> "Mưa to"
    66, 67 -> "Mưa đóng băng"
    71, 73, 75, 77 -> "Có tuyết"
    85, 86 -> "Tuyết rào"
    80, 81, 82 -> "Mưa rào"
    95 -> "Có dông"
    96, 99 -> "Dông kèm mưa đá"
    else -> "Chưa xác định trạng thái trời"
  }

  private fun normalize(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
      .replace(Regex("\\p{M}+"), "")
      .replace('đ', 'd')
      .replace(Regex("[^a-z0-9\\s]"), " ")
      .replace(Regex("\\s+"), " ")
      .trim()

  // ==================== Offline Vietnamese Lunar Calendar (Ho Ngoc Duc) ====================

  private fun computeLunarSummary(text: String): String {
    val date = AssistantQueries.calendarDate(text)
    val d = date.dayOfMonth
    val m = date.monthValue
    val y = date.year
    val lunar = toLunar(d, m, y)
    val leap = if (lunar.leap) " nhuận" else ""
    val canChiY = CAN[(lunar.year + 6) % 10] + " " + CHI[(lunar.year + 8) % 12]
    val canChiM = CAN[(lunar.year * 12 + lunar.month + 3) % 10] + " " + CHI[(lunar.month + 1) % 12]
    val canChiD = CAN[(lunar.jd + 9) % 10] + " " + CHI[(lunar.jd + 1) % 12]
    return "Dương lịch ngày $d tháng $m năm $y, tức âm lịch ngày ${lunar.day} tháng ${lunar.month}$leap năm $canChiY, ngày $canChiD, tháng $canChiM."
  }

  private fun computeTetCountdown(text: String): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))
    val d = cal.get(Calendar.DAY_OF_MONTH)
    val m = cal.get(Calendar.MONTH) + 1
    val y = cal.get(Calendar.YEAR)
    val todayJd = jdFromDate(d, m, y)
    val cur = toLunar(d, m, y)
    val explicitYear = Regex("\\b(\\d{4})\\b").find(normalize(text))?.groupValues?.get(1)?.toInt()
    val targetLunarYear = explicitYear ?: if (cur.month == 1 && cur.day == 1) cur.year else cur.year + 1
    require(targetLunarYear in 1900..2199)
    val tetJd = findLunarNewYearJd(targetLunarYear)
    val diff = tetJd - todayJd
    val canChi = CAN[(targetLunarYear + 6) % 10] + " " + CHI[(targetLunarYear + 8) % 12]
    return if (diff == 0) {
      "Hôm nay là mùng 1 Tết Nguyên Đán năm $canChi!"
    } else if (diff < 0) {
      "Tết Nguyên Đán năm $targetLunarYear đã qua ${-diff} ngày"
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
    error("Chưa xác định được ngày Tết")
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
