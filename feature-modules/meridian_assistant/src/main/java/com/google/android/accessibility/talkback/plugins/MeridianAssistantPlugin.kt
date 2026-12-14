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

  internal var nearbyPost: (String,String,Int) -> String = AssistantNearby::post
  private val ioExecutor = Executors.newSingleThreadExecutor()
  private val mainHandler = Handler(Looper.getMainLooper())
  private val requestGeneration = AtomicLong()
  private val requestEvents = AssistantRequestEvents()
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
    PoetryDownloader.ensureStarted(ctx)
    val prefs = host.getPrefs(ctx)

    fun group(key: String, name: String) = PreferenceCategory(ctx).apply {
      this.key = key
      title = name
      screen.addPreference(this)
    }
    fun entry(category: PreferenceCategory, key: String, name: String, value: String? = null, action: () -> Unit) {
      category.addPreference(Preference(ctx).apply {
        this.key = key
        title = name
        summary = value
        setOnPreferenceClickListener { action(); true }
      })
    }
    fun toggle(category: PreferenceCategory, key: String, name: String, default: Boolean) {
      category.addPreference(SwitchPreferenceCompat(ctx).apply {
        this.key = key
        title = name
        isChecked = prefs.getBoolean(key, default)
        setOnPreferenceChangeListener { _, value -> prefs.edit().putBoolean(key, value as Boolean).apply(); true }
      })
    }
    val voice = group("assistant_category_behavior", "Giọng nói")
    entry(voice, "assistant_voice", "Giọng nói trợ lý", host.getAssistantVoiceSummary(ctx)) {
      host.handleAssistantVoiceClick(ctx) {
        fragment.findPreference<Preference>("assistant_voice")?.summary = host.getAssistantVoiceSummary(ctx)
      }
    }
    toggle(voice, "pref_voice_commands_continuous", "Nghe lệnh liên tục", false)
    toggle(voice, "pref_echo_recognized_text_speech_key", "Đọc lại lời đã nhận", false)
    val ai = group("assistant_category_ai", "AI")
    entry(ai, "task_assistant_ai", "Mô hình và dịch vụ AI", host.getAiSummary(ctx)) {
      host.openAiPicker(ctx) {
        fragment.findPreference<Preference>("task_assistant_ai")?.summary = host.getAiSummary(ctx)
      }
    }
    toggle(ai, "pref_voice_command_ai_fallback", "Dùng AI khi chưa nhận ra lệnh", false)
    val commands = group("assistant_category_communication", "Lệnh và liên lạc")
    fun platform(key: String, name: String, entries: Array<String>, values: Array<String>) {
      commands.addPreference(ListPreference(ctx).apply {
        this.key = key
        title = name
        this.entries = entries
        entryValues = values
        value = prefs.getString(key, "ask").let { if (it == "sim") "phone" else it }
        summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        setOnPreferenceChangeListener { _, value -> prefs.edit().putString(key, value.toString()).apply(); true }
      })
    }
    platform("pref_assistant_default_call_platform", "Ứng dụng gọi mặc định",
      arrayOf("Hỏi mỗi lần", "Điện thoại (SIM)", "Zalo", "Messenger", "Telegram", "WhatsApp"),
      arrayOf("ask", "phone", "zalo", "messenger", "telegram", "whatsapp"))
    platform("pref_assistant_default_message_platform", "Ứng dụng nhắn tin mặc định",
      arrayOf("Hỏi mỗi lần", "Tin nhắn SMS", "Zalo", "Messenger", "Telegram", "WhatsApp"),
      arrayOf("ask", "sms", "zalo", "messenger", "telegram", "whatsapp"))
    toggle(commands, "pref_assistant_confirm_before_send", "Xác nhận trước khi làm việc quan trọng", true)
    entry(commands, "assistant_voice_phrases", "Cụm từ kích hoạt lệnh thoại") { host.openPhraseList(fragment) }
    entry(commands, "assistant_voice_fixed_commands", "Danh sách câu nói cố định") { host.openFixedList(fragment) }
    entry(commands, "assistant_voice_keywords", "Từ khóa thay thế giọng nói") { host.openKeywordList(fragment) }
    val system = group("assistant_category_customize", "Trợ lý hệ thống")
    entry(system, "assistant_default_system", "Chọn trợ lý mặc định") { host.openSystemAssistantSettings(ctx) }
    entry(system, "task_assistant_open", "Mở trợ lý") { host.openAssistantDialog(ctx) }
  }

  override fun onSettingsResume(
    fragment: PreferenceFragmentCompat,
    host: AssistantHostCallbacks,
  ) {
    val ctx = fragment.context ?: return
    fragment.findPreference<Preference>("task_assistant_ai")?.summary = host.getAiSummary(ctx)
    fragment.findPreference<Preference>("assistant_voice")?.summary =
      host.getAssistantVoiceSummary(ctx)
  }

  override fun handleAssistantTrigger(
    context: Context,
    initialQuery: String?,
    host: AssistantHostCallbacks,
  ): Boolean {
    PoetryDownloader.ensureStarted(context)
    if (!initialQuery.isNullOrBlank()) {
      return handleVoiceCommand(context, initialQuery, host) ||
        host.runHostVoiceCommand(context, initialQuery.trim())
    }
    host.openAssistantDialog(context)
    return true
  }

  private val recovery = com.google.android.accessibility.talkback.plugins.runtime.AssistantRetryDialogue()
  private var lastUserCommand = ""
  private var automaticRecoveryAttempts = 0
  private var retryingAutomatically = false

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
      val reported = requestEvents.cancel()
      stop(context)
      clearConversation()
      if (!reported) host.reportAssistantEvent(context, "cancel")
      host.speak(context, "Đã hủy yêu cầu")
      return true
    }
    if (recovery.handle(requestGeneration.get(), trimmed) { host.speak(context, it) }) return true
    if (!retryingAutomatically) automaticRecoveryAttempts = 0
    lastUserCommand = trimmed
    val token = requestGeneration.incrementAndGet()
    pendingDataToken = 0L
    activeConnection?.disconnect()
    requestEvents.begin(token) { host.reportAssistantEvent(context.applicationContext, it) }
    val appCtx = context.applicationContext
    PoetryDownloader.ensureStarted(appCtx)
    when (val poetryResult = PoetryCommandHandler.handle(appCtx, trimmed, norm)) {
      is PoetryCommandHandler.HandleResult.Answer -> {
        lastWeatherQuery = null
        lastExchange = null
        awaitingWeatherPlace = false
        reply(appCtx, host, token, poetryResult.text)
        return true
      }
      is PoetryCommandHandler.HandleResult.EnrichWithAi -> {
        lastWeatherQuery = null
        lastExchange = null
        awaitingWeatherPlace = false
        requestEvents.abandon(token)
        host.runTaskPrompt(appCtx, poetryResult.prompt)
        return true
      }
      PoetryCommandHandler.HandleResult.NotHandled -> Unit
    }
    MonitorCommandHandler.handle(appCtx, trimmed, norm)?.let { answer ->
      lastWeatherQuery = null
      lastExchange = null
      awaitingWeatherPlace = false
      reply(appCtx, host, token, answer)
      return true
    }
    if (isScreenNavigationCommand(norm) && !trimmed.lowercase(Locale.ROOT).startsWith("mưa") &&
        !norm.startsWith("nhan dan te") || AssistantQueries.actionCommand(trimmed)) {
      lastWeatherQuery = null
      lastExchange = null
      awaitingWeatherPlace = false
      requestEvents.abandon(token)
      return false
    }

    val launcherPrefs = appCtx.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE)
    if (AssistantQueries.incompleteQuestion(trimmed)) {
      reply(appCtx, host, token, "Bạn muốn hỏi ngày tháng hay thông tin nào khác?", "waiting")
      return true
    }
    // 0a. Current time & world clock (#time)
    AssistantVietnameseDates.handleTimeOrWorldClock(trimmed)?.let { answer ->
      lastWeatherQuery = null
      awaitingWeatherPlace = false
      lastExchange = null
      reply(appCtx, host, token, answer)
      return true
    }

    // 0b. Enhanced solar calendar, relative weekdays, week number, days in month, date diff
    runCatching { AssistantVietnameseDates.handleSolarCalendarQuery(trimmed) }.fold(
      onSuccess = { answer ->
        if (answer != null) {
          lastWeatherQuery = null
          awaitingWeatherPlace = false
          lastExchange = null
          reply(appCtx, host, token, answer)
          return true
        }
      },
      onFailure = {
        reply(appCtx, host, token, "Ngày tháng chưa hợp lệ. Bạn hãy nêu rõ ngày, tháng và năm.", "error")
        return true
      }
    )

    // 0c. Offline device/system, personal/wellness widgets & calculators
    AssistantPersonalHandlers.handle(appCtx, launcherPrefs, trimmed)?.let { answer ->
      lastWeatherQuery = null
      awaitingWeatherPlace = false
      lastExchange = null
      reply(appCtx, host, token, answer)
      return true
    }
    AssistantQueries.address(trimmed)?.takeUnless { norm.contains("tram xe buyt") }?.let { query ->
      lastWeatherQuery = null
      lastExchange = null
      awaitingWeatherPlace = false
      if (query.location != null) {
        runDataQuery(appCtx, launcherPrefs, host, "address_place_${AssistantQueries.normalize(query.location)}", TTL_WEATHER_MS, token) {
          val (lat, lon, name) = findPlace(launcherPrefs, query.location)
          "Vị trí $name: vĩ độ $lat, kinh độ $lon"
        }
      } else {
        resolveUserLocation(appCtx, launcherPrefs, token, true) { point ->
          if (point == null) reply(appCtx, host, token, "Chưa lấy được vị trí. Hãy bật định vị và cấp quyền vị trí, hoặc nói tên địa điểm", "error")
          else reply(appCtx, host, token, point.notice() + point.address.ifBlank {
            "${point.label}: vĩ độ ${point.latitude}, kinh độ ${point.longitude}. Chưa lấy được địa chỉ chi tiết"
          })
        }
      }
      return true
    }
    val previous = lastWeatherQuery.takeIf { System.currentTimeMillis() - weatherQueryAt < 5 * 60_000L }
    val weather = try {
      AssistantQueries.weather(trimmed, previous, awaitingWeatherPlace && previous != null)
    } catch (error: java.time.DateTimeException) {
      reply(appCtx, host, token, "Ngày tháng chưa hợp lệ. Hãy nêu ngày, tháng và năm", "error")
      return true
    } catch (error: IllegalArgumentException) {
      reply(appCtx, host, token, error.message ?: "Chưa xác định được ngày hoặc địa điểm",
        if (error is AssistantQueries.LocationClarification) "waiting" else "error")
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

    // 1. Vietnamese Lunar Calendar (#lunar) — bidirectional Solar <-> Lunar, relative weekdays, Rằm/Mùng 1, Tiết khí, Can Chi
    runCatching { AssistantVietnameseDates.handleLunarQuery(trimmed) }.fold(
      onSuccess = { answer ->
        if (answer != null) {
          lastExchange = null
          reply(appCtx, host, token, answer)
          return true
        }
      },
      onFailure = {
        reply(appCtx, host, token, "Ngày tháng chưa hợp lệ. Bạn hãy nêu rõ ngày, tháng và năm.", "error")
        return true
      }
    )

    // 2. Countdown (#countdown) — Tết, Vietnamese holidays, custom launcher countdown
    runCatching { AssistantVietnameseDates.handleCountdownQuery(trimmed, launcherPrefs) }.fold(
      onSuccess = { answer ->
        if (answer != null) {
          lastExchange = null
          reply(appCtx, host, token, answer)
          return true
        }
      },
      onFailure = {
        reply(appCtx, host, token, "Năm hoặc ngày chưa hợp lệ.", "error")
        return true
      }
    )

    // 2b. FX top-5 summary ("bảng tỷ giá hôm nay", "tỷ giá ngoại tệ hôm nay")
    if (Regex("\\b(bang ty gia|ty gia ngoai te|ty gia hom nay|cac ngoai te)\\b").containsMatchIn(norm)) {
      lastExchange = null
      runDataQuery(appCtx, launcherPrefs, host, "ext_fx_summary", 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchFxSummary()
      }
      return true
    }

    val exchange = try {
      AssistantQueries.exchange(trimmed, lastExchange.takeIf { System.currentTimeMillis() - exchangeAt < 5 * 60_000L })
    } catch (error: IllegalArgumentException) {
      reply(appCtx, host, token, error.message ?: "Chưa xác định được số tiền", "error")
      return true
    }
    if (exchange != null) {
      lastExchange = exchange
      exchangeAt = System.currentTimeMillis()
      if (Regex("\\b(hom qua|ngay mai|ngay kia|tuan sau|tuan truoc|nam \\d|ngay \\d|thang \\d)").containsMatchIn(norm)) {
        requestEvents.abandon(token)
        host.runTaskPrompt(appCtx, "Tra cứu $trimmed. Dùng nguồn đúng ngày được hỏi và nêu nguồn trong câu trả lời.")
        return true
      }
      runDataQuery(appCtx, launcherPrefs, host, "fx_${exchange.amount}_${exchange.from}_${exchange.to}", 60 * 60_000L, token) {
        fetchExchange(exchange)
      }
      return true
    }
    lastExchange = null

    // 7. Gold price (#gold) — direct live fetch for both SJC/9999 domestic & world XAU/USD
    if (isGoldQuery(norm)) {
      val wantsDomestic = Regex("\\b(sjc|nhan|9999|24k|trong nuoc|mua vao|ban ra|viet nam|pnj|doji)\\b").containsMatchIn(norm)
      if (wantsDomestic) {
        runDataQuery(appCtx, launcherPrefs, host, "gold_dom_${if (norm.contains("nhan") || norm.contains("9999")) "nhan" else "sjc"}", 15 * 60_000L, token) {
          AssistantExtendedFetchers.fetchGoldDomestic(norm)
        }
      } else {
        runDataQuery(appCtx, launcherPrefs, host, "gold_world", 15 * 60_000L, token, fetch = ::fetchGold)
      }
      return true
    }

    // 9. On this day in history (#onthisday) — live Wikipedia VN for today or any date
    if (isOnThisDayQuery(norm) || (norm.contains("trong lich su") && norm.contains("ngay"))) {
      val date = runCatching { AssistantVietnameseDates.resolveSolarDate(trimmed) }.getOrNull()
        ?: java.time.LocalDate.now(AssistantVietnameseDates.VN_ZONE)
      runDataQuery(appCtx, launcherPrefs, host, "ext_otd_${date.monthValue}_${date.dayOfMonth}", 12 * 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchOnThisDay(date.monthValue, date.dayOfMonth)
      }
      return true
    }

    // 10. Extended Meridian Launcher widgets — live fetch even if NOT pinned on home screen
    if (handleExtendedLiveQuery(appCtx, launcherPrefs, host, norm, trimmed, token)) {
      return true
    }

    requestEvents.abandon(token)
    return false
  }

  private fun handleExtendedLiveQuery(
    appCtx: Context,
    launcherPrefs: SharedPreferences,
    host: AssistantHostCallbacks,
    norm: String,
    raw: String,
    token: Long,
  ): Boolean {
    val clean = AssistantVietnameseDates.stripPoliteness(norm)

    // 1. Giá xăng dầu (hỗ trợ RON 95, E5, dầu DO, dầu hỏa, vùng 2)
    if (listOf("gia xang", "xang dau", "gia dau", "ron 95", "ron95", "e5 ron", "xang e5", "dau diesel", "dau do", "dau hoa").any { clean.contains(it) }) {
      runDataQuery(appCtx, launcherPrefs, host, AssistantRegions.fuel(clean).key, 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchFuel(clean)
      }
      return true
    }

    // 2. Tử vi 12 cung hoàng đạo + đổi cung mặc định
    val zodiacNames = listOf(
      "bach duong", "kim nguu", "song tu", "cu giai", "su tu", "xu nu",
      "thien binh", "bo cap", "thien yet", "ho cap", "than nong",
      "nhan ma", "ma ket", "nam duong", "bao binh", "thuy binh", "song ngu",
    )
    if (clean.contains("tu vi") || clean.contains("cung hoang dao") || zodiacNames.any { clean.contains(it) }) {
      val defaultIdx = launcherPrefs.getInt("w_horo_sign", 0)
      val idx = AssistantExtendedFetchers.detectZodiacIndex(clean, defaultIdx)
      if (clean.contains("doi cung") || clean.contains("mac dinh")) {
        launcherPrefs.edit().putInt("w_horo_sign", idx).apply()
        reply(appCtx, host, token, "Đã đặt cung hoàng đạo mặc định của bạn là cung ${AssistantExtendedFetchers.zodiacName(idx)}.")
        return true
      }
      runDataQuery(appCtx, launcherPrefs, host, "ext_horo_$idx", 4 * 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchHoroscope(idx)
      }
      return true
    }

    // 3. Chứng khoán (VN-Index, HNX, UPCoM, hoặc từng mã cổ phiếu VCB, FPT, HPG...)
    if (listOf("chung khoan", "vn index", "vnindex", "hnx index", "hnx", "upcom", "co phieu", "thi truong chung khoan").any { clean.contains(it) }) {
      runDataQuery(appCtx, launcherPrefs, host, "ext_stocks_${clean.hashCode()}", 10 * 60_000L, token) {
        AssistantExtendedFetchers.fetchStocks(clean)
      }
      return true
    }

    // 4. Lịch truyền hình VTV (kênh VTV1-VTV9, đang chiếu gì, tối nay chiếu gì)
    if (listOf("lich truyen hinh", "lich phat song", "dang chieu", "chieu phim gi", "vtv1", "vtv2", "vtv3", "vtv4", "vtv5", "vtv7", "vtv8", "vtv9", "vtv 1", "vtv 2", "vtv 3").any { clean.contains(it) }) {
      val chMatch = Regex("vtv\\s*([1-9])").find(clean)
      val channel = if (chMatch != null) "VTV${chMatch.groupValues[1]}" else launcherPrefs.getString("w_tv_channel", "VTV1").orEmpty().ifEmpty { "VTV1" }
      val mode = when {
        clean.contains("dang chieu") || clean.contains("dang phat") -> "now"
        clean.contains("toi nay") || clean.contains("buoi toi") -> "eve"
        else -> "day"
      }
      val ttl = if (mode == "now") 5 * 60_000L else 2 * 60 * 60_000L
      runDataQuery(appCtx, launcherPrefs, host, "ext_tv_${channel}_$mode", ttl, token) {
        AssistantExtendedFetchers.fetchTv(channel, clean)
      }
      return true
    }

    // 5. Lịch cắt điện hôm nay, cùng tỉnh/thành với tiện ích Launcher
    if (listOf("lich cat dien", "cat dien", "cup dien", "lich cup dien", "mat dien").any { clean.contains(it) }) {
      if (Regex("""\b(?:ngay mai|ngay kia|hom qua|tuan sau|ngay \d+)\b""").containsMatchIn(clean)) {
        reply(appCtx, host, token, "Nguồn này chỉ cung cấp tóm tắt lịch cắt điện hôm nay.")
        return true
      }
      fun province() = AssistantOutages.selection(clean,
        launcherPrefs.getString("w_outage_mode_v2", "weather") ?: "weather",
        launcherPrefs.getBoolean("w_use_gps", !launcherPrefs.contains("w_city_name")),
        launcherPrefs.getString("w_city_name", null).orEmpty(), launcherPrefs.getString("w_last_gps_place", null).orEmpty(),
        launcherPrefs.getLong("w_last_gps_ts", 0), launcherPrefs.getString("w_outage_gps_province", null).orEmpty(),
        launcherPrefs.getLong("w_outage_gps_at", 0))
      val slug = province()
      if (slug == null) {
        reply(appCtx, host, token, "Bạn muốn xem lịch cắt điện ở tỉnh, thành phố nào?", "waiting")
        return true
      }
      val day = AssistantOutages.day()
      runDataQuery(appCtx, launcherPrefs, host, "ext_outage_v2_${slug}_${day}_$clean", 30 * 60_000L, token,
        valid = { province() == slug && day == AssistantOutages.day() }) {
        AssistantExtendedFetchers.fetchOutages(slug, day, clean)
      }
      return true
    }

    // 6. Lãi suất tiết kiệm (lọc theo ngân hàng hoặc kỳ hạn)
    if (listOf("lai suat tiet kiem", "lai suat ngan hang", "gui tiet kiem", "lai suat").any { clean.contains(it) }) {
      runDataQuery(appCtx, launcherPrefs, host, "ext_interest_${clean.hashCode()}", 4 * 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchInterest(clean)
      }
      return true
    }

    // 7. Điểm tin nhanh (đủ 10 chuyên mục VnExpress)
    if (listOf(
      "diem tin", "tin nong", "tin tuc", "doc bao", "tin moi",
      "tin thoi su", "tin cong nghe", "tin kinh doanh", "tin the thao",
      "tin suc khoe", "tin the gioi", "tin doi song", "tin phap luat", "tin giao duc",
    ).any { clean.contains(it) }) {
      runDataQuery(appCtx, launcherPrefs, host, "ext_news_${clean.hashCode()}", 15 * 60_000L, token) {
        AssistantExtendedFetchers.fetchNewsBrief(clean)
      }
      return true
    }

    // 8. Kết quả Xổ số 3 miền (hỗ trợ giải đặc biệt & tên tỉnh)
    if (listOf("ket qua xo so", "xo so", "xsmb", "xsmn", "xsmt", "giai dac biet").any { clean.contains(it) }) {
      runDataQuery(appCtx, launcherPrefs, host, "ext_lottery_v2_${AssistantRegions.lotteryFeed(clean)}_$clean", 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchLottery(clean)
      }
      return true
    }

    // 9. Lịch & Tỷ số Bóng đá (Ngoại hạng Anh, Cúp C1, La Liga)
    if (listOf("ty so bong da", "lich thi dau", "bong da", "ngoai hang anh", "cup c1", "la liga", "v league").any { clean.contains(it) }) {
      runDataQuery(appCtx, launcherPrefs, host, "ext_football_${clean.hashCode()}", 10 * 60_000L, token) {
        AssistantExtendedFetchers.fetchFootball(clean)
      }
      return true
    }

    // 10. Tra cứu Wikipedia (tự nhiên: "wikipedia...", "wiki...", "tra cứu về...", "tiểu sử...")
    if (clean.contains("wikipedia") || clean.startsWith("tra wiki ") || clean.startsWith("wiki ") ||
      clean.startsWith("tra cuu ve ") || clean.startsWith("tieu su ")
    ) {
      val q = raw
        .replace(Regex("(?i)^(?:hãy\\s+)?(?:tra\\s+cứu|tra|tìm|hỏi|xem)?\\s*(?:trên\\s+)?(?:wikipedia|wiki|tiểu\\s+sử)?\\s*(?:về|là)?\\s*"), "")
        .trim()
        .ifEmpty { "Việt Nam" }
      runDataQuery(appCtx, launcherPrefs, host, "ext_wiki_${AssistantExtendedFetchers.fold(q)}", 6 * 60 * 60_000L, token) {
        AssistantExtendedFetchers.fetchWiki(q)
      }
      return true
    }

    // 11. Địa điểm quanh đây & Trạm xe buýt (lọc theo loại: xe buýt, nhà thuốc, ATM, bệnh viện, quán ăn, siêu thị)
    if (listOf(
      "quanh day", "gan day", "xung quanh", "tram xe buyt", "xe buyt gan nhat",
      "nha thuoc gan", "hieu thuoc gan", "atm gan", "ngan hang gan",
      "benh vien gan", "phong kham gan", "quan an gan", "sieu thi gan", "ca phe gan",
    ).any { clean.contains(it) }) {
      val place = AssistantRegions.nearbyPlace(clean)
      if (place != null) {
        runDataQuery(appCtx, launcherPrefs, host, AssistantRegions.nearbyKey(clean, "place_$place"), 5 * 60_000L, token) {
          val (lat, lon, label) = findPlace(launcherPrefs, place)
          "$label. " + AssistantNearby.fetch(lat, lon, clean,
            active = { requestGeneration.get() == token && pendingDataToken == token }, network = nearbyPost)
        }
      } else {
        val useCurrent = Regex("""\b(?:vi tri hien tai|gan toi|gan minh|cho toi|cho minh)\b""").containsMatchIn(clean)
        resolveSelectedLocation(appCtx, launcherPrefs, token, useCurrent) { point ->
          if (point == null) {
            reply(appCtx, host, token, "Chưa xác định được vị trí. Hãy chọn khu vực hoặc bật định vị.", "waiting")
          } else {
            val source = "${point.latitude}_${point.longitude}_${point.label}_${if (point.saved) point.timestamp else 0}_${point.verifiedSample}"
            val selection = nearbySelection(launcherPrefs, useCurrent)
            runDataQuery(appCtx, launcherPrefs, host, AssistantRegions.nearbyKey(clean, source), 5 * 60_000L, token,
              valid = { selection == nearbySelection(launcherPrefs, useCurrent) }) {
              point.notice() + point.label + ". " + AssistantNearby.fetch(point.latitude, point.longitude, clean,
                active = { requestGeneration.get() == token && pendingDataToken == token &&
                  selection == nearbySelection(launcherPrefs, useCurrent) }, network = nearbyPost)
            }
          }
        }
      }
      return true
    }

    return false
  }

  fun hasPendingWork(): Boolean = pendingDataToken != 0L || recovery.active

  override fun stop(context: Context) {
    recovery.clear()
    requestEvents.cancel()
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
    PoetryCommandHandler.closeRepo()
    stop(context)
    clearConversation()
    mainHandler.removeCallbacksAndMessages(null)
    ioExecutor.shutdownNow()
  }

  private fun reply(ctx: Context, host: AssistantHostCallbacks, token: Long, text: String,
    event: String = "success") {
    if (requestGeneration.get() != token) return
    if (event == "error" && lastUserCommand.isNotBlank()) {
      offerRecovery(ctx, host, token, text)
      return
    }
    if (requestEvents.complete(token, event)) host.speak(ctx, text)
  }


  private fun offerRecovery(ctx: Context, host: AssistantHostCallbacks, token: Long, reason: String) {
    if (!requestEvents.complete(token, "waiting")) return
    val command = lastUserCommand
    val recoveryToken = requestGeneration.incrementAndGet()
    pendingDataToken = 0L
    activeConnection?.disconnect()
    dataTimeout?.let(mainHandler::removeCallbacks)
    dataTimeout = null
    if (!com.google.android.accessibility.talkback.plugins.runtime.AssistantConfirmationSettings.enabled(ctx)) {
      if (automaticRecoveryAttempts++ == 0) {
        retryingAutomatically = true
        try { handleVoiceCommand(ctx, command, host) }
        finally { retryingAutomatically = false }
      } else {
        host.reportAssistantEvent(ctx, "error")
        host.speak(ctx, reason)
      }
      return
    }
    val service = com.google.android.accessibility.talkback.TalkBackService.getInstance()
    val question = recovery.offer(recoveryToken, reason, {
      if (requestGeneration.get() == recoveryToken) handleVoiceCommand(ctx, command, host)
    }, {
      if (requestGeneration.get() == recoveryToken) {
        val followUp = "Bạn muốn đổi yêu cầu như thế nào?"
        val listening = service?.requestVoiceAnswer(followUp) { answer ->
          if (requestGeneration.get() == recoveryToken && !answer.isNullOrBlank()) handleVoiceCommand(ctx, answer, host)
        } == true
        if (!listening) host.speak(ctx, followUp)
      }
    })
    val listening = service?.requestVoiceConfirmation(question,
      { if (requestGeneration.get() == recoveryToken) recovery.accept(recoveryToken) },
      { if (requestGeneration.get() == recoveryToken) recovery.reject(recoveryToken) }) == true
    if (!listening) host.speak(ctx, question)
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
      reply(ctx, host, token, if (query.kind == AssistantQueries.WeatherKind.AQI) "Hiện chỉ có chất lượng không khí hiện tại" else "Hiện có dự báo trong tám ngày tới", "error")
      return
    }
    fun fetchAt(current: AssistantPlaces.Point?) {
      if (query.location == null && current == null) {
        awaitingWeatherPlace = true
        requestEvents.complete(token, "waiting")
        val question = "Bạn muốn xem ở địa điểm nào?"
        val listening = runCatching {
          val serviceClass = Class.forName("com.google.android.accessibility.talkback.TalkBackService")
          val service = serviceClass.getMethod("getInstance").invoke(null) ?: return@runCatching false
          val answer = java.util.function.Consumer<String?> { text ->
            if (requestGeneration.get() != token) return@Consumer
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
      val placeKey = query.location?.let(AssistantQueries::normalize) ?: "${current!!.latitude}_${current.longitude}"
      val sourceKey = current?.let { "${it.label}_${if (it.saved) it.timestamp else 0}_${it.verifiedSample}" }.orEmpty()
      val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toString()
      val key = "weather_v4_${placeKey}_${query.kind}_${query.day}_${query.detail}_${today}_$sourceKey"
      runDataQuery(ctx, prefs, host, key, TTL_WEATHER_MS, token) {
        val coords = current?.coordinates() ?: findPlace(prefs, query.location!!)
        current?.notice().orEmpty() +
          if (query.kind == AssistantQueries.WeatherKind.AQI) fetchAqi(coords) else fetchWeather(coords, query)
      }
    }
    if (query.location != null) fetchAt(null)
    else resolveSelectedLocation(ctx, prefs, token, query.useCurrentLocation, ::fetchAt)
  }

  private fun resolveSelectedLocation(ctx: Context, prefs: SharedPreferences, token: Long,
    useCurrent: Boolean, done: (AssistantPlaces.Point?) -> Unit) {
    if (useCurrent || prefs.getBoolean("w_use_gps", !prefs.contains("w_city_name"))) {
      resolveUserLocation(ctx, prefs, token, false, done)
      return
    }
    val name = prefs.getString("w_city_name", null).orEmpty()
    done(if (name.isBlank()) null else AssistantPlaces.point(
      prefs.getString("w_city_lat", null)?.toDoubleOrNull(), prefs.getString("w_city_lon", null)?.toDoubleOrNull(),
      name, System.currentTimeMillis(), false))
  }

  private fun savedCoords(prefs: SharedPreferences): AssistantPlaces.Point? = AssistantPlaces.point(
    prefs.getString("w_last_gps_lat", null)?.toDoubleOrNull(),
    prefs.getString("w_last_gps_lon", null)?.toDoubleOrNull(),
    prefs.getString("w_last_gps_place", null).orEmpty(), prefs.getLong("w_last_gps_ts", 0L), true)?.let {
      it.copy(verifiedSample = it.timestamp == prefs.getLong("w_last_gps_sample_ts", 0L))
    }

  private fun resolveUserLocation(ctx: Context, prefs: SharedPreferences, token: Long,
    address: Boolean, done: (AssistantPlaces.Point?) -> Unit) {
    pendingDataToken = token
    requestEvents.processing(token)
    val callback = java.util.function.Consumer<String> { raw ->
      mainHandler.post {
        if (requestGeneration.get() == token && pendingDataToken == token) {
          pendingDataToken = 0L
          if (runCatching { JSONObject(raw).optBoolean("blocked") }.getOrDefault(false)) {
            requestEvents.abandon(token)
            return@post
          }
          done(AssistantPlaces.fromJson(raw) ?: savedCoords(prefs))
        }
      }
    }
    val started = runCatching {
      Class.forName("com.google.android.accessibility.talkback.taskassistant.AssistantLocations")
        .getMethod("resolve", Context::class.java, Boolean::class.javaPrimitiveType, java.util.function.Consumer::class.java)
        .invoke(null, ctx, address, callback)
    }.isSuccess
    if (!started) callback.accept("")
  }

  private fun findPlace(prefs: SharedPreferences, query: String): Triple<Double, Double, String> {
    val simple = normalize(query).removePrefix("tp ").removePrefix("thanh pho ")
    val city = if (simple in listOf("hcm", "tphcm", "sai gon")) "ho chi minh" else simple
    CITIES.firstOrNull { normalize(it.third).removePrefix("tp ") == city }?.let { return it }
    val key = "assistant_place_v2_${normalize(query)}"
    prefs.getString(key, null)?.let { raw ->
      runCatching {
        val cached = JSONObject(raw)
        return Triple(cached.getDouble("lat"), cached.getDouble("lon"), cached.getString("name"))
      }
    }
    val qualified = AssistantPlaces.qualified(query)
    val encoded = URLEncoder.encode(qualified?.first ?: query, "UTF-8")
    val scope = if (qualified != null) "&count=20&countryCode=VN" else "&count=5"
    val results = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$encoded$scope&language=vi&format=json"))
      .optJSONArray("results") ?: throw AssistantQueries.LocationClarification("Chưa tìm được $query. Hãy nêu thêm tỉnh hoặc quốc gia")
    val places = (0 until results.length()).map { results.getJSONObject(it) }
    val exact = places.filter { normalize(it.optString("name")) == normalize(query) }
    val matches = if (qualified != null) places.filter { AssistantPlaces.matches(it, qualified) }
      else if (exact.isEmpty()) places else exact
    if (matches.isEmpty()) throw AssistantQueries.LocationClarification("Chưa tìm được $query. Hãy nêu rõ địa điểm")
    if (matches.size != 1) throw AssistantQueries.LocationClarification("Có nhiều địa điểm tên $query. Hãy nêu thêm tỉnh hoặc quốc gia")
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

  private fun nearbySelection(prefs: SharedPreferences, current: Boolean): List<String?> {
    val gps = current || prefs.getBoolean("w_use_gps", !prefs.contains("w_city_name"))
    val prefix = if (gps) "w_last_gps_" else "w_city_"
    return listOf(prefix, prefs.getString(prefix + "lat",null), prefs.getString(prefix + "lon",null),
      if (gps) null else prefs.getString("w_city_name",null))
  }

  private fun runDataQuery(
    ctx: Context,
    prefs: SharedPreferences,
    host: AssistantHostCallbacks,
    key: String,
    ttl: Long,
    token: Long,
    valid: () -> Boolean = { true },
    fetch: () -> String,
  ) {
    val cacheKey = "assistant_data_$key"
    val nearby = key.startsWith("ext_nearby_")
    // The map path has its own single fallback. A generic automatic retry could
    // send four requests, including after a 403/429, and delay useful feedback.
    fun mapFailure(reason: String) {
      if (requestEvents.complete(token, "error")) host.speak(ctx, reason)
    }
    val cached = prefs.getString(cacheKey, null)
    val timestamp = prefs.getLong("${cacheKey}_time", 0)
    val age = System.currentTimeMillis() - timestamp
    if (!cached.isNullOrBlank() && age in 0 until ttl) {
      reply(ctx, host, token, cached)
      return
    }
    pendingDataToken = token
    requestEvents.processing(token)
    val timedOut = Runnable {
      if (requestGeneration.get() == token && pendingDataToken == token) {
        if (nearby) {
          pendingDataToken = 0L
          mapFailure("Máy chủ bản đồ phản hồi quá lâu. Hãy thử lại.")
        } else reply(ctx, host, token, "Lấy dữ liệu quá lâu", "error")
      }
    }
    dataTimeout?.let(mainHandler::removeCallbacks)
    dataTimeout = timedOut
    mainHandler.postDelayed(timedOut, 30_000L)
    ioExecutor.execute {
      if (requestGeneration.get() != token) return@execute
      activeFetchToken = token
      val result = runCatching(fetch)
      if (requestGeneration.get() != token || nearby && pendingDataToken != token) return@execute
      val response = result.getOrElse { failure ->
        when {
          failure is AssistantNearby.Failure -> failure.message ?: "Không tải được bản đồ."
          nearby && failure is java.net.SocketTimeoutException -> "Máy chủ bản đồ phản hồi quá lâu. Hãy thử lại."
          nearby && failure is java.io.IOException -> "Không kết nối được bản đồ. Kiểm tra mạng rồi thử lại."
          failure is IllegalArgumentException -> failure.message ?: "Chưa xác định được yêu cầu"
          nearby -> "Không tải được bản đồ. Hãy thử lại."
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
          if (!valid()) {
            reply(ctx, host, token, "Khu vực hoặc ngày đã thay đổi. Hãy hỏi lại.", "waiting")
            return@post
          }
          trimCache(prefs, "assistant_data_")
          val needsPlace = result.exceptionOrNull() is AssistantQueries.LocationClarification
          if (key.startsWith("weather_") && needsPlace) awaitingWeatherPlace = true
          if (nearby && result.isFailure && !needsPlace) {
            mapFailure(response)
            return@post
          }
          reply(ctx, host, token, response, when {
            result.isSuccess -> "success"
            needsPlace -> "waiting"
            else -> "error"
          })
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
        "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,uv_index" +
        "&hourly=precipitation_probability,precipitation" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max,sunrise,sunset" +
        "&timezone=auto&forecast_days=8"
    ))
    val daily = json.getJSONObject("daily")
    val dayIdx = query.day.coerceIn(0, daily.getJSONArray("time").length() - 1)
    fun forecast(day: Int): AssistantResponses.Forecast = AssistantResponses.Forecast(city,
      daily.getJSONArray("time").getString(day),
      weatherCodeVi(daily.getJSONArray("weather_code").getInt(day)),
      daily.getJSONArray("temperature_2m_min").getDouble(day),
      daily.getJSONArray("temperature_2m_max").getDouble(day),
      daily.getJSONArray("precipitation_probability_max").getInt(day))

    val current = json.getJSONObject("current")

    when (query.kind) {
      AssistantQueries.WeatherKind.UV -> {
        val uvCur = current.optDouble("uv_index", -1.0)
        val uvMax = daily.optJSONArray("uv_index_max")?.optDouble(dayIdx, -1.0) ?: -1.0
        val level = when {
          uvMax >= 11 -> "rất nguy hại"
          uvMax >= 8 -> "rất cao, nên tránh nắng gắt"
          uvMax >= 6 -> "cao, nên che chắn kỹ"
          uvMax >= 3 -> "trung bình"
          else -> "thấp"
        }
        val curPart = if (dayIdx == 0 && uvCur >= 0) String.format(Locale.forLanguageTag("vi-VN"), "hiện tại là %.1f, ", uvCur) else ""
        return String.format(Locale.forLanguageTag("vi-VN"), "Chỉ số tia UV tại %s %smức cao nhất trong ngày khoảng %.1f, mức %s. Nguồn Open-Meteo.", city, curPart, uvMax.coerceAtLeast(0.0), level)
      }
      AssistantQueries.WeatherKind.WIND -> {
        val wind = current.getDouble("wind_speed_10m")
        val desc = when {
          wind >= 40 -> "gió rất mạnh"
          wind >= 25 -> "gió khá mạnh"
          wind >= 12 -> "gió vừa"
          else -> "gió nhẹ"
        }
        return String.format(Locale.forLanguageTag("vi-VN"), "Gió tại %s hiện tại khoảng %.1f kilômét mỗi giờ, %s. Nguồn Open-Meteo.", city, wind, desc)
      }
      AssistantQueries.WeatherKind.HUMIDITY -> {
        val hum = current.getInt("relative_humidity_2m")
        return "Độ ẩm không khí tại $city hiện tại là $hum phần trăm. Nguồn Open-Meteo."
      }
      AssistantQueries.WeatherKind.SUN -> {
        val rise = daily.optJSONArray("sunrise")?.optString(dayIdx, "").orEmpty().substringAfter('T').replace(":", " giờ ")
        val set = daily.optJSONArray("sunset")?.optString(dayIdx, "").orEmpty().substringAfter('T').replace(":", " giờ ")
        return "Tại $city, mặt trời mọc lúc $rise phút và lặn lúc $set phút. Nguồn Open-Meteo."
      }
      AssistantQueries.WeatherKind.ADVICE -> {
        val f = forecast(dayIdx)
        val curTemp = Math.round(current.getDouble("temperature_2m"))
        val rainAdvice = if (f.rainChance >= 50) "Khả năng mưa cao tới ${f.rainChance} phần trăm, bạn nên mang theo ô hoặc áo mưa."
          else if (f.rainChance >= 25) "Khả năng mưa khoảng ${f.rainChance} phần trăm, nên mang ô dự phòng."
          else "Khả năng mưa thấp, chỉ khoảng ${f.rainChance} phần trăm, không cần mang áo mưa."
        val tempAdvice = when {
          f.low <= 18 -> "Trời lạnh, nhiệt độ thấp nhất ${Math.round(f.low)} độ, bạn nên mặc áo khoác ấm."
          f.high >= 34 -> "Trời khá nóng, cao nhất ${Math.round(f.high)} độ, nhớ uống đủ nước và che nắng."
          else -> "Nhiệt độ dễ chịu, khoảng ${Math.round(f.low)} đến ${Math.round(f.high)} độ, hiện tại $curTemp độ."
        }
        return "Thời tiết tại $city: $rainAdvice $tempAdvice"
      }
      AssistantQueries.WeatherKind.MULTI_DAY -> {
        val count = minOf(4, daily.getJSONArray("time").length())
        val items = (0 until count).map { idx ->
          val f = forecast(idx)
          val dLabel = when (idx) {
            0 -> "Hôm nay"
            1 -> "Ngày mai"
            2 -> "Ngày kia"
            else -> "Ngày " + f.date.substring(8, 10) + " tháng " + f.date.substring(5, 7)
          }
          "$dLabel: ${f.condition}, từ ${Math.round(f.low)} đến ${Math.round(f.high)} độ, mưa ${f.rainChance} phần trăm"
        }
        return "Dự báo thời tiết $city những ngày tới. ${items.joinToString(". ")}. Nguồn Open-Meteo."
      }
      else -> {}
    }

    if (query.day > 0) return forecast(dayIdx).spoken() + " Nguồn Open-Meteo."
    if (query.kind == AssistantQueries.WeatherKind.RAIN) {
      val hourly = json.getJSONObject("hourly")
      val times = hourly.getJSONArray("time")
      val nowHour = current.getString("time").take(13)
      val start = (0 until times.length()).firstOrNull { times.getString(it).take(13) >= nowHour }
        ?: error("Chưa có dữ liệu mưa cho giờ hiện tại")
      val range = start until minOf(start + 6, times.length())
      val chance = range.maxOf { hourly.getJSONArray("precipitation_probability").getInt(it) }
      val rain = range.sumOf { hourly.getJSONArray("precipitation").getDouble(it) }
      return String.format(Locale.forLanguageTag("vi-VN"), "Dự báo mưa %s trong %d giờ tới: khả năng cao nhất %d phần trăm, lượng mưa khoảng %.1f milimét. Nguồn Open-Meteo.", city, range.count(), chance, rain)
    }
    return AssistantResponses.weather(AssistantResponses.CurrentWeather(city,
      current.getDouble("temperature_2m"), current.getDouble("apparent_temperature"),
      weatherCodeVi(current.getInt("weather_code")), current.getInt("relative_humidity_2m"),
      current.getDouble("wind_speed_10m"), current.getString("time")), forecast(0),
      if (query.detail) (1..2).map(::forecast) else emptyList())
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

