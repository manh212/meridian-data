package com.google.android.accessibility.talkback.vietnameseime

import android.content.Context
import android.content.Intent
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.TwoStatePreference
import androidx.preference.SeekBarPreference
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.appstore.PluginToolProvider
import com.google.android.accessibility.talkback.preference.TalkBackPreferencesActivity
import com.google.android.accessibility.utils.SharedPreferencesUtils
import com.google.android.accessibility.utils.output.VoiceProfiles
import java.util.function.Consumer
import org.json.JSONArray
import org.json.JSONObject

class AssistantTools : PluginToolProvider {
  @Volatile private var generation = 0L
  override fun cancel() { generation++ }
  override fun catalog(context: Context): String = JSONArray()
    .put(PluginToolProvider.tool("settings", "Đọc và đổi mọi cài đặt bàn phím tiếng Việt", "key?:exact setting key from settings result; value?:typed boolean|integer|string|string array. Omit key to list names, current values, choices and numeric limits. UI-only items must use open_settings.", false))
    .put(PluginToolProvider.tool("symbols", "Đọc và chỉnh hàng ký hiệu bàn phím tiếng Việt", "position?:1..10; symbol?:one character from available; reset?:boolean. Omit position to read row and available symbols.", false))
    .put(PluginToolProvider.tool("shortcuts", "Quản lý gõ tắt bàn phím tiếng Việt", "operation:list|set|delete; code?:string; text?:string", false))
    .put(PluginToolProvider.tool("open_settings", "Mở cài đặt bàn phím tiếng Việt", "section?:main|typing|size|sound|timing|rows|symbols|shortcuts|gestures|android", false)).toString()

  private fun preferences(context: Context): List<Preference> {
    val themed = android.view.ContextThemeWrapper(context.createDeviceProtectedStorageContext(), R.style.TalkBackSettings)
    val manager = PreferenceManager(themed)
    manager.setStorageDeviceProtected()
    val output = mutableListOf<Preference>()
    fun collect(preference: Preference) {
      if (preference is PreferenceGroup) for (i in 0 until preference.preferenceCount) collect(preference.getPreference(i))
      else if (!preference.key.isNullOrBlank()) output += preference
    }
    for (xml in listOf(R.xml.vietnamese_keyboard_preferences, R.xml.vietnamese_keyboard_typing_preferences,
      R.xml.vietnamese_keyboard_size_preferences, R.xml.vietnamese_keyboard_sound_preferences,
      R.xml.vietnamese_keyboard_timing_preferences, R.xml.vietnamese_keyboard_rows_preferences,
      R.xml.vietnamese_keyboard_shortcuts_preferences, R.xml.vietnamese_keyboard_gestures_preferences)) {
      collect(manager.inflateFromResource(themed, xml, null))
    }
    output.filterIsInstance<ListPreference>().firstOrNull { it.key == context.getString(R.string.pref_vietnamese_keyboard_voice_profile_key) }?.let {
      val profiles = VoiceProfiles.names(SharedPreferencesUtils.getSharedPreferences(context), context.getString(R.string.voice_profile_default)) { index -> context.getString(R.string.voice_profile_new_name, index) }
      it.entries = (listOf(context.getString(R.string.vietnamese_ime_voice_profile_system_default)) + profiles.values).toTypedArray()
      it.entryValues = (listOf("") + profiles.keys).toTypedArray()
    }
    return output.distinctBy { it.key }
  }

  override fun execute(context: Context, tool: String, arguments: String, completion: Consumer<String>) {
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
      val token = ++generation
      android.os.Handler(android.os.Looper.getMainLooper()).post { if (token == generation) execute(context, tool, arguments, completion) }
      return
    }
    try {
      val args = JSONObject(arguments)
      val prefs = SharedPreferencesUtils.getSharedPreferences(context)
      val data: Any = when (tool) {
        "settings" -> {
          val settings = preferences(context)
          if (args.has("key")) {
            val setting = settings.firstOrNull { it.key == args.getString("key") } ?: error("Không tìm thấy cài đặt bàn phím")
            if (args.has("value")) {
              val value = args.get("value")
              val edit = prefs.edit()
              when (setting) {
                is TwoStatePreference -> { require(value is Boolean) { "Cần trạng thái bật hoặc tắt" }; edit.putBoolean(setting.key, value) }
                is ListPreference -> { require(value is String && setting.entryValues?.contains(value) == true) { "Giá trị không có trong danh sách lựa chọn" }; edit.putString(setting.key, value) }
                is MultiSelectListPreference -> {
                  require(value is JSONArray) { "Cần danh sách lựa chọn" }
                  val selected = (0 until value.length()).map { value.getString(it) }.toSet()
                  require(selected.all { setting.entryValues?.contains(it) == true }) { "Lựa chọn không hợp lệ" }
                  edit.putStringSet(setting.key, selected)
                }
                is SeekBarPreference -> { require(value is Number && value.toDouble() == value.toInt().toDouble() && value.toInt() in setting.min..setting.max) { "Giá trị nằm ngoài giới hạn" }; edit.putInt(setting.key, value.toInt()) }
                else -> error("Mục này cần mở giao diện để chọn tệp hoặc cấu hình chi tiết")
              }
              check(edit.commit()) { "Không lưu được cài đặt" }
            }
          }
          JSONArray(settings.filter { !args.has("key") || it.key == args.getString("key") }.map { setting ->
            JSONObject().put("key", setting.key).put("title", setting.title).put("type", when(setting) { is TwoStatePreference -> "boolean"; is ListPreference -> "choice"; is MultiSelectListPreference -> "choices"; is SeekBarPreference -> "integer"; else -> "ui" })
              .put("value", prefs.all[setting.key] ?: when(setting) { is TwoStatePreference -> setting.isChecked; is ListPreference -> setting.value; is SeekBarPreference -> setting.value; else -> JSONObject.NULL })
              .apply {
                if (setting is ListPreference && setting.entryValues != null) put("choices", JSONArray(setting.entryValues.mapIndexed { i, value -> JSONObject().put("value", value).put("title", setting.entries?.getOrNull(i)) }))
                if (setting is MultiSelectListPreference && setting.entryValues != null) put("choices", JSONArray(setting.entryValues.mapIndexed { i, value -> JSONObject().put("value", value).put("title", setting.entries?.getOrNull(i)) }))
                if (setting is SeekBarPreference) { put("min", setting.min); put("max", setting.max) }
              }
          })
        }
        "symbols" -> {
          var row = VietnameseKeyboardSymbols.read(context, prefs)
          if (args.optBoolean("reset")) row = VietnameseKeyboardSymbols.DEFAULT_ROW
          else if (args.has("position")) {
            val position = args.getInt("position")
            val symbol = args.getString("symbol")
            require(position in 1..VietnameseKeyboardSymbols.ROW_LENGTH && symbol.length == 1 && symbol[0] in VietnameseKeyboardSymbols.AVAILABLE_SYMBOLS) { "Vị trí hoặc ký hiệu không hợp lệ" }
            row = VietnameseKeyboardSymbols.placeSymbolAt(row, symbol[0], position)
          }
          if (args.has("position") || args.optBoolean("reset")) check(prefs.edit().putString(context.getString(R.string.pref_vietnamese_keyboard_symbols_row_key), row).commit())
          JSONObject().put("row", row).put("available", VietnameseKeyboardSymbols.AVAILABLE_SYMBOLS)
        }
        "shortcuts" -> {
          val entries = VietnameseKeyboardShortcuts.read(prefs).toMutableMap()
          when(args.getString("operation")) {
            "list" -> Unit
            "set" -> { val code = args.getString("code"); val text = args.getString("text"); require(VietnameseKeyboardShortcuts.isValidCode(code) && text.isNotBlank()) { "Mã gõ tắt hoặc nội dung chưa hợp lệ" }; entries[code] = text; VietnameseKeyboardShortcuts.write(prefs, entries) }
            "delete" -> { check(entries.remove(args.getString("code")) != null) { "Không có mã gõ tắt này" }; VietnameseKeyboardShortcuts.write(prefs, entries) }
            else -> error("Thao tác gõ tắt không hợp lệ")
          }
          JSONObject(entries)
        }
        "open_settings" -> {
          val fragment = when(args.optString("section", "main")) {
            "main" -> VietnameseKeyboardSettingsFragment::class.java.name
            "typing" -> VietnameseKeyboardTypingFragment::class.java.name
            "size" -> VietnameseKeyboardSizeFragment::class.java.name
            "sound" -> VietnameseKeyboardSoundFragment::class.java.name
            "timing" -> VietnameseKeyboardTimingFragment::class.java.name
            "rows" -> VietnameseKeyboardRowsFragment::class.java.name
            "symbols" -> VietnameseKeyboardSymbolsFragment::class.java.name
            "shortcuts" -> VietnameseKeyboardShortcutsFragment::class.java.name
            "gestures" -> VietnameseKeyboardGesturesFragment::class.java.name
            "android" -> null
            else -> error("Không có trang cài đặt này")
          }
          val intent = if(fragment == null) Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS) else
            Intent(context, TalkBackPreferencesActivity::class.java).putExtra(android.preference.PreferenceActivity.EXTRA_SHOW_FRAGMENT, fragment)
          context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
          completion.accept(PluginToolProvider.result("requires_ui", "Đã mở cài đặt bàn phím. Tiếp tục lựa chọn trên màn hình", null))
          return
        }
        else -> error("Không có lệnh bàn phím này")
      }
      completion.accept(PluginToolProvider.result("success", "Đã đối chiếu cài đặt bàn phím tiếng Việt", data))
    } catch (error: Exception) { completion.accept(PluginToolProvider.result("error", error.message ?: "Không đổi được cài đặt bàn phím", null)) }
  }
}
