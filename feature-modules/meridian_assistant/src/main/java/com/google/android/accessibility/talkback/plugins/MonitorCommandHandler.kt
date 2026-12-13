package com.google.android.accessibility.talkback.plugins

import android.content.Context
import java.util.Locale

object MonitorCommandHandler {
  interface Actions {
    fun setMode(modeName: String): String?
    fun setRegion(regionName: String): String?
    fun setOption(option: String, enabled: Boolean): Boolean?
    fun addVipKeyword(keyword: String): Boolean?
    fun removeVipKeyword(keyword: String): Boolean?
    fun getHistory(count: Int): List<String>?
  }

  private class HostBridgeActions(private val context: Context) : Actions {
    private fun bridgeClass(): Class<*>? =
      runCatching {
        Class.forName("com.google.android.accessibility.talkback.appstore.PluginHostBridge")
      }.getOrNull()

    override fun setMode(modeName: String): String? =
      runCatching {
        val cls = bridgeClass() ?: return null
        val method = cls.getMethod("setMonitorMode", Context::class.java, String::class.java)
        method.invoke(null, context, modeName) as? String
      }.getOrNull()

    override fun setRegion(regionName: String): String? =
      runCatching {
        val cls = bridgeClass() ?: return null
        val method = cls.getMethod("setMonitorRegion", Context::class.java, String::class.java)
        method.invoke(null, context, regionName) as? String
      }.getOrNull()

    override fun setOption(option: String, enabled: Boolean): Boolean? =
      runCatching {
        val cls = bridgeClass() ?: return null
        val method = cls.getMethod(
          "setMonitorOption",
          Context::class.java,
          String::class.java,
          Boolean::class.javaPrimitiveType,
        )
        method.invoke(null, context, option, enabled) as? Boolean
      }.getOrNull()

    override fun addVipKeyword(keyword: String): Boolean? =
      runCatching {
        val cls = bridgeClass() ?: return null
        val method = cls.getMethod("addMonitorVipKeyword", Context::class.java, String::class.java)
        method.invoke(null, context, keyword) as? Boolean
      }.getOrNull()

    override fun removeVipKeyword(keyword: String): Boolean? =
      runCatching {
        val cls = bridgeClass() ?: return null
        val method = cls.getMethod("removeMonitorVipKeyword", Context::class.java, String::class.java)
        method.invoke(null, context, keyword) as? Boolean
      }.getOrNull()

    @Suppress("UNCHECKED_CAST")
    override fun getHistory(count: Int): List<String>? =
      runCatching {
        val cls = bridgeClass() ?: return null
        val method = cls.getMethod("getMonitorHistory", Int::class.javaPrimitiveType)
        method.invoke(null, count) as? List<String>
      }.getOrNull()
  }

  private val HISTORY_REGEX = Regex(
    "(?:doc lai|xem lai|nghe lai|nhat ky)\\s*(?:(\\d+)\\s*)?(?:binh luan|phu de|loi bai hat|giam sat|muc|cau)?\\s*(?:giam sat|gan nhat|moi nhat|vua doc)?",
  )

  private val ADD_VIP_PREFIXES = listOf(
    "thêm từ khóa ưu tiên",
    "them tu khoa uu tien",
    "ưu tiên từ khóa",
    "uu tien tu khoa",
    "thêm từ khóa vip",
    "them tu khoa vip",
  )

  private val REMOVE_VIP_PREFIXES = listOf(
    "xóa từ khóa ưu tiên",
    "xoa tu khoa uu tien",
    "bỏ từ khóa ưu tiên",
    "bo tu khoa uu tien",
    "xóa từ khóa vip",
    "xoa tu khoa vip",
  )

  fun handle(context: Context, rawText: String, normText: String): String? =
    handleWithActions(rawText, normText, HostBridgeActions(context.applicationContext))

  internal fun handleWithActions(rawText: String, normText: String, actions: Actions): String? {
    val norm = normText.trim()
    if (norm.isEmpty()) return null

    extractVipKeyword(rawText, ADD_VIP_PREFIXES)?.let { keyword ->
      val added = actions.addVipKeyword(keyword) ?: return upgradeRequiredMessage()
      return if (added) {
        "Đã thêm từ khóa ưu tiên $keyword."
      } else {
        "Từ khóa ưu tiên $keyword đã có trong danh sách."
      }
    }

    extractVipKeyword(rawText, REMOVE_VIP_PREFIXES)?.let { keyword ->
      val removed = actions.removeVipKeyword(keyword) ?: return upgradeRequiredMessage()
      return if (removed) {
        "Đã xóa từ khóa ưu tiên $keyword."
      } else {
        "Không tìm thấy từ khóa ưu tiên $keyword."
      }
    }

    if (isHistoryCommand(norm)) {
      val count = extractCount(norm).coerceIn(1, 20)
      val items = actions.getHistory(count) ?: return upgradeRequiredMessage()
      if (items.isEmpty()) {
        return "Chưa có nội dung nào trong nhật ký giám sát màn hình."
      }
      return items.mapIndexed { index, item -> "${index + 1}. $item" }.joinToString(". ")
    }

    detectModeCommand(norm)?.let { mode ->
      val label = actions.setMode(mode) ?: return upgradeRequiredMessage()
      return "Đã chuyển giám sát màn hình sang chế độ $label."
    }

    detectRegionCommand(norm)?.let { region ->
      val label = actions.setRegion(region) ?: return upgradeRequiredMessage()
      return "Đã chuyển vùng giám sát sang $label."
    }

    detectOptionCommand(norm)?.let { (option, enabled, label) ->
      val ok = actions.setOption(option, enabled) ?: return upgradeRequiredMessage()
      if (!ok) return "Không thể thay đổi tùy chọn $label."
      val state = if (enabled) "Đã bật" else "Đã tắt"
      return "$state $label."
    }

    return null
  }

  private fun extractVipKeyword(rawText: String, prefixes: List<String>): String? {
    val lower = rawText.trim().lowercase(Locale.ROOT)
    for (prefix in prefixes) {
      val idx = lower.indexOf(prefix)
      if (idx >= 0) {
        val value = rawText.trim().substring(idx + prefix.length).trim(' ', ':', '"', '\'', '.', ',')
        if (value.isNotEmpty()) return value
      }
    }
    return null
  }

  private fun isHistoryCommand(norm: String): Boolean {
    val mentionsMonitorContent =
      norm.contains("binh luan") ||
        norm.contains("phu de") ||
        norm.contains("nhat ky giam sat") ||
        norm.contains("giam sat gan nhat")
    val asksRecall =
      norm.contains("doc lai") ||
        norm.contains("xem lai") ||
        norm.contains("nghe lai") ||
        norm.contains("nhat ky giam sat")
    return mentionsMonitorContent && asksRecall
  }

  private fun extractCount(norm: String): Int {
    val match = HISTORY_REGEX.find(norm)
    val explicit = match?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (explicit != null) return explicit
    val anyDigits = Regex("\\b(\\d{1,2})\\b").find(norm)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return anyDigits ?: 5
  }

  private fun detectModeCommand(norm: String): String? {
    val asksMode =
      norm.contains("che do") ||
        norm.contains("giam sat") ||
        norm.contains("chuyen sang")
    if (!asksMode) return null
    return when {
      norm.contains("phu de") || norm.contains("loi bai hat") -> "SUBTITLE"
      norm.contains("streaming") || norm.contains("chu moi them") || norm.contains("doc chu moi") ->
        "STREAMING"
      norm.contains("phat truc tiep") || norm.contains("che do live") -> "LIVE"
      norm.contains("che do tu dong") || norm.contains("giam sat tu dong") -> "AUTO"
      norm.contains("che do thong thuong") || norm.contains("giam sat thong thuong") -> "GENERAL"
      else -> null
    }
  }

  private fun detectRegionCommand(norm: String): String? {
    val asksRegion =
      norm.contains("vung giam sat") ||
        norm.contains("giam sat") ||
        norm.contains("chi doc")
    if (!asksRegion) return null
    return when {
      norm.contains("mot phan ba cuoi") || norm.contains("mot phan ba duoi") || norm.contains("1/3 cuoi") ->
        "BOTTOM_THIRD"
      norm.contains("nua duoi") -> "BOTTOM_HALF"
      norm.contains("nua tren") -> "TOP_HALF"
      norm.contains("vung toan man hinh") || norm.contains("giam sat ca man hinh") -> "FULL"
      else -> null
    }
  }

  private fun detectOptionCommand(norm: String): Triple<String, Boolean, String>? {
    val turnOn = norm.startsWith("bat ") || norm.contains(" bat ") || norm.startsWith("mo ")
    val turnOff = norm.startsWith("tat ") || norm.contains(" tat ") || norm.startsWith("ngung ")
    if (!turnOn && !turnOff) return null
    val enabled = turnOn && !turnOff
    return when {
      norm.contains("nguoi tham gia") -> Triple("read_joiner", enabled, "đọc người tham gia")
      norm.contains("nguoi xem") || norm.contains("luot thich") ->
        Triple("read_viewers", enabled, "đọc số người xem và lượt thích")
      norm.contains("tu dich") || norm.contains("dich phu de") || norm.contains("dich ngoai ngu") ->
        Triple("auto_translate", enabled, "tự dịch ngoại ngữ ngoại tuyến")
      norm.contains("ngat cau cu") || norm.contains("ngat phu de cu") ->
        Triple("interrupt_subtitle", enabled, "ngắt câu cũ khi có phụ đề mới")
      norm.contains("hoan thong bao") ->
        Triple("defer_notifications", enabled, "tạm hoãn thông báo thường khi xem phụ đề hoặc phát trực tiếp")
      norm.contains("loc quang cao") || norm.contains("loc nhieu") ->
        Triple("filter_noise", enabled, "lọc thành phần giao diện và quảng cáo")
      norm.contains("giam sat toan man hinh") || norm.contains("giam sat man hinh") ->
        Triple("manual", enabled, "giám sát toàn màn hình")
      else -> null
    }
  }

  private fun upgradeRequiredMessage(): String =
    "Tính năng này cần bản Meridian mới hơn để điều khiển Giám sát toàn màn hình."
}
