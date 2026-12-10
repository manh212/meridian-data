package com.apk.radio.core

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.*
import com.google.android.accessibility.talkback.appstore.PluginHostBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicInteger

/** Broadcast schedule of one channel: the whole day from first to last programme, with AI summary and 5-min watchlist reminders. */
object EpgDialog {
    private val zone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    private val vi = Locale("vi", "VN")

    /** Descriptions written by the parsers only say where the schedule came from; they are not shown. */
    fun usefulDescription(text: String): String {
        val t = text.trim()
        if (t.startsWith("Lịch ") || t.startsWith("Theo bảng lịch")) return ""
        return t
    }

    fun show(
        activity: Activity,
        name: String,
        id: String,
        urls: List<String>,
        builder: AlertDialog.Builder = AlertDialog.Builder(activity),
        onRecord: ((EpgGuide.Programme) -> Unit)? = null,
        onReplay: ((EpgGuide.Programme) -> Unit)? = null,
        onRemind: ((EpgGuide.Programme, Boolean) -> Unit)? = null
    ) {
        val repository = EpgRepository(File(activity.cacheDir, "epg518"))
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density + 0.5f).toInt()
        val dark = (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bgColor = android.graphics.Color.parseColor(if (dark) "#101B18" else "#F6FAF8")
        val surfaceColor = android.graphics.Color.parseColor(if (dark) "#192620" else "#FFFFFF")
        val inkColor = android.graphics.Color.parseColor(if (dark) "#E6EEE8" else "#172C25")
        val secColor = android.graphics.Color.parseColor(if (dark) "#B0C2B7" else "#52665D")
        val greenColor = android.graphics.Color.parseColor(if (dark) "#A2D8BA" else "#12684D")
        val softColor = android.graphics.Color.parseColor(if (dark) "#263D30" else "#E3F1E9")
        val lineColor = android.graphics.Color.parseColor(if (dark) "#34483D" else "#DCE7DF")
        fun shape(fill: Int, stroke: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply {
            setColor(fill); cornerRadius = dp(radius).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }
        fun styleSub(dlg: AlertDialog) {
            dlg.window?.setBackgroundDrawable(shape(bgColor, lineColor, 20))
            dlg.findViewById<TextView>(android.R.id.message)?.apply { setTextColor(inkColor); textSize = 15f }
            listOf(android.content.DialogInterface.BUTTON_POSITIVE, android.content.DialogInterface.BUTTON_NEGATIVE, android.content.DialogInterface.BUTTON_NEUTRAL).forEach { which ->
                dlg.getButton(which)?.apply {
                    isAllCaps = false; textSize = 15f
                    setTextColor(if (which == android.content.DialogInterface.BUTTON_POSITIVE) greenColor else secColor)
                }
            }
        }
        fun subTitle(text: String) = TextView(activity).apply {
            this.text = text; textSize = 18f; setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(inkColor); setBackgroundColor(bgColor)
            setPadding(dp(20), dp(18), dp(20), dp(10))
        }
        fun showStyledSub(b: AlertDialog.Builder) { val d = b.create(); d.show(); styleSub(d) }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        val current = TextView(activity).apply {
            textSize = 16f; setTextColor(inkColor); isFocusable = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = shape(softColor, greenColor, 14)
        }
        val status = TextView(activity).apply {
            textSize = 15f; setTextColor(secColor); isFocusable = true; visibility = View.GONE
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        val dayLabel = TextView(activity).apply {
            textSize = 16f; setTextColor(inkColor); setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER; isFocusable = true
        }
        val list = ListView(activity).apply {
            divider = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            dividerHeight = dp(6)
            setPadding(0, dp(8), 0, dp(4))
            clipToPadding = false
        }
        var snapshots = emptyList<EpgRepository.Snapshot>()
        var day = 0
        var closed = false
        val jobs = DevicePerformance.backgroundPool(1, 1)
        var loading: java.util.concurrent.Future<*>? = null
        val request = AtomicInteger()
        var visible = emptyList<EpgGuide.Programme>()
        fun bounds(): Pair<Long, Long> {
            val date = OfficialEpg.day().plusDays(day.toLong()); val z = java.time.ZoneId.of("Asia/Ho_Chi_Minh")
            return date.atStartOfDay(z).toInstant().toEpochMilli() to date.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
        }
        fun updateCurrent() {
            val now = System.currentTimeMillis()
            val playing = snapshots.firstNotNullOfOrNull { it.guide.current(id, name, now) }
            current.text = playing?.let { "Đang phát: ${EpgGuide.label(it)}" } ?: ""
            current.visibility = if (playing == null) View.GONE else View.VISIBLE
        }
        fun itemText(p: EpgGuide.Programme, now: Long): String {
            val base = EpgGuide.label(p)
            return when {
                p.start <= now && now < p.stop -> "Đang phát: $base"
                onReplay != null && Replay.available(p, now) -> "$base. Nghe lại"
                else -> base
            }
        }
        val clock = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable { override fun run() { if (!closed) { updateCurrent(); clock.postDelayed(this, 60_000) } } }
        fun button(label: String, action: () -> Unit) = Button(activity).apply {
            text = label; isAllCaps = false; contentDescription = label; textSize = 15f
            setTextColor(inkColor); minimumHeight = dp(48); minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            backgroundTintList = null
            background = shape(surfaceColor, lineColor, 14)
            setOnClickListener { action() }
        }
        lateinit var previousDay: Button; lateinit var nextDay: Button
        lateinit var reload: () -> Unit

        fun summarizeWithAi() {
            if (visible.isEmpty()) {
                PluginHostBridge.speak(activity, "Chưa có lịch phát sóng để tóm tắt.", true)
                return
            }
            val now = System.currentTimeMillis()
            val upcoming = visible.filter { it.stop > now }.ifEmpty { visible }.take(24)
            val lines = upcoming.joinToString("\n") { "- ${EpgGuide.label(it)}" }
            val fallback = upcoming.take(4).joinToString("\n") { "• ${EpgGuide.label(it)}" }
            val prompt = "Bạn là trợ lý phát thanh tiếng Việt cho người khiếm thị. Hãy tóm gọn 3 đến 4 chương trình nổi bật nhất trong ngày trên kênh $name từ lịch sau (ngắn gọn, rõ giờ phát, không dùng ký hiệu thừa):\n$lines"
            PluginHostBridge.speak(activity, "Đang tóm tắt lịch phát sóng bằng AI…", true)
            try {
                PluginHostBridge.askLocalLlm(activity, prompt) { answer ->
                    activity.runOnUiThread {
                        if (closed || activity.isDestroyed) return@runOnUiThread
                        val text = answer?.trim().orEmpty().ifEmpty { "Các chương trình nổi bật:\n$fallback" }
                        showStyledSub(AlertDialog.Builder(activity)
                            .setCustomTitle(subTitle("Tóm tắt lịch phát sóng: $name"))
                            .setMessage(text)
                            .setPositiveButton("Đọc lại") { _, _ -> PluginHostBridge.speak(activity, text, true) }
                            .setNegativeButton("Đóng", null))
                        PluginHostBridge.speak(activity, text, true)
                    }
                }
            } catch (_: Throwable) {
                val text = "Các chương trình nổi bật:\n$fallback"
                showStyledSub(AlertDialog.Builder(activity)
                    .setCustomTitle(subTitle("Tóm tắt lịch phát sóng: $name"))
                    .setMessage(text)
                    .setNegativeButton("Đóng", null))
                PluginHostBridge.speak(activity, text, true)
            }
        }

        fun render() {
            val (a, b) = bounds()
            val today = EpgGuide.selectDay(snapshots.map { it.guide }, id, name, a, b)
            updateCurrent()
            val dateText = SimpleDateFormat("EEEE, dd/MM/yyyy", vi).apply { timeZone = zone }.format(Date(a))
            dayLabel.text = dateText.replaceFirstChar { it.uppercase() }
            visible = today
            val now = System.currentTimeMillis()
            list.adapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, today.map { itemText(it, now) }) {
                override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                    val v = super.getView(position, convertView, parent)
                    if (v is TextView) {
                        val p = today.getOrNull(position)
                        val live = p != null && p.start <= now && now < p.stop
                        v.textSize = 15f
                        v.setTextColor(inkColor)
                        v.setPadding(dp(14), dp(10), dp(14), dp(10))
                        v.background = shape(if (live) softColor else surfaceColor, if (live) greenColor else lineColor, 12)
                    }
                    return v
                }
            }
            if (day == 0) today.indexOfFirst { it.start <= now && now < it.stop }.takeIf { it > 0 }?.let { list.setSelection(it) }
            previousDay.isEnabled = day > -7; nextDay.isEnabled = day < 7
        }
        previousDay = button("Ngày trước") { day--; snapshots = emptyList(); render(); reload() }
        nextDay = button("Ngày sau") { day++; snapshots = emptyList(); render(); reload() }
        val btnAiSummary = button("Tóm tắt AI") { summarizeWithAi() }
        val dayRow = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(previousDay, LinearLayout.LayoutParams(-2, -2))
            addView(dayLabel, LinearLayout.LayoutParams(0, -2, 1f))
            addView(nextDay, LinearLayout.LayoutParams(-2, -2))
        }
        val aiRow = LinearLayout(activity).apply {
            setPadding(0, dp(6), 0, dp(4))
            addView(btnAiSummary, LinearLayout.LayoutParams(-1, -2))
        }
        box.addView(dayRow); box.addView(aiRow); box.addView(current); box.addView(status)
        box.addView(list, LinearLayout.LayoutParams(-1, (activity.resources.displayMetrics.heightPixels * 0.50).toInt()))
        reload = {
            val generation = request.incrementAndGet(); loading?.cancel(true); jobs.queue.clear(); repository.cancelRequests()
            val date = OfficialEpg.day().plusDays(day.toLong()); val (a, b) = bounds()
            val rawSources = (OfficialEpg.sources(name, id, date) + urls).map { OfficialEpg.forDate(it, date) }.filter(EpgGuide::url).distinct()
            val sources = EpgLoadPolicy.prioritize(rawSources).take(6)
            status.text = "Đang tải lịch phát sóng…"; status.visibility = View.VISIBLE
            loading = jobs.submit {
                val found = mutableListOf<EpgRepository.Snapshot>()
                for (url in sources) {
                    if (closed || generation != request.get()) break
                    runCatching { repository.load(url, false) }.getOrNull()?.let { found.add(it) }
                    if (found.any { s -> s.guide.schedule(id, name).any { it.start < b && it.stop > a } }) break
                }
                activity.runOnUiThread {
                    if (closed || generation != request.get() || activity.isDestroyed) return@runOnUiThread
                    snapshots = found.filter { s -> s.guide.schedule(id, name).any { it.start < b && it.stop > a } }.ifEmpty { found }.distinctBy { it.url }
                    render()
                    if (visible.isEmpty()) { status.text = "Chưa có lịch phát sóng cho ngày này."; status.visibility = View.VISIBLE }
                    else status.visibility = View.GONE
                }
            }
        }
        list.setOnItemClickListener { _, _, position, _ ->
            val p = visible.getOrNull(position) ?: return@setOnItemClickListener
            val now = System.currentTimeMillis()
            val text = EpgGuide.label(p, true) + usefulDescription(p.description).let { if (it.isBlank()) "" else "\n\n$it" }
            val detail = AlertDialog.Builder(activity).setCustomTitle(subTitle(p.title)).setMessage(text).setNegativeButton("Quay lại", null)
            when {
                onReplay != null && Replay.available(p, now) -> detail.setPositiveButton("Nghe lại") { _, _ -> onReplay(p) }
                onRecord != null && p.stop > now -> detail.setPositiveButton("Hẹn ghi âm") { _, _ -> onRecord(p) }
            }
            if (onRemind != null && p.start > now) {
                detail.setNeutralButton("Nhắc trước 5 phút") { _, _ ->
                    showStyledSub(AlertDialog.Builder(activity)
                        .setCustomTitle(subTitle("Nhắc lịch: ${p.title}"))
                        .setItems(arrayOf("Chỉ nhắc bằng giọng nói & thông báo", "Nhắc và tự bật kênh đúng giờ")) { _, which ->
                            onRemind(p, which == 1)
                        }
                        .setNegativeButton("Hủy", null))
                }
            }
            showStyledSub(detail)
        }
        val dialog = builder.setView(box).setNegativeButton("Đóng", null).create()
        dialog.setOnDismissListener { closed = true; request.incrementAndGet(); clock.removeCallbacksAndMessages(null); loading?.cancel(true); jobs.shutdownNow(); repository.close() }
        dialog.show()
        dialog.window?.setBackgroundDrawable(shape(bgColor, lineColor, 20))
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)?.apply {
            setTextColor(secColor); isAllCaps = false; textSize = 15f
        }
        render(); reload(); clock.postDelayed(tick, 60_000)
    }
}
