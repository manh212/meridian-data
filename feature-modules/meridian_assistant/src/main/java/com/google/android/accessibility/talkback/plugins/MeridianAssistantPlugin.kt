package com.google.android.accessibility.talkback.plugins

import android.content.Context
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import com.google.android.accessibility.talkback.appstore.AssistantHostCallbacks
import com.google.android.accessibility.talkback.appstore.AssistantPluginBridge

/**
 * Dynamically loaded full-stack Meridian Assistant plugin (UI + logic). Updates pushed to
 * meridian-data immediately update the Assistant Settings UI and voice/task behavior without
 * requiring a main Meridian APK update.
 */
class MeridianAssistantPlugin : AssistantPluginBridge {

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
    // Dynamic assistant commands can be added or patched directly in meridian_assistant.mpk
    // using PluginHostBridge (screen tree, QuickControls, AI, contacts, multi-turn speech)
    // with zero main-app APK update required. Return false to let the host handle built-ins.
    return false
  }

  override fun stop(context: Context) {}
}
