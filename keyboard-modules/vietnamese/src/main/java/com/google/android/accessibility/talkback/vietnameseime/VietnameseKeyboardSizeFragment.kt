package com.google.android.accessibility.talkback.vietnameseime

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.preference.PreferenceViewHolder
import androidx.preference.SeekBarPreference
import com.google.android.accessibility.material.preference.AccessibilitySeekBarPreference
import com.google.android.accessibility.talkback.R
import com.google.android.accessibility.talkback.preference.base.TalkbackBaseFragment
import com.google.android.accessibility.utils.SharedPreferencesUtils

class VietnameseKeyboardSizeFragment : TalkbackBaseFragment() {

  override fun getTitle(): CharSequence = getText(R.string.vietnamese_ime_keyboard_size)

  override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
    val context = requireContext()
    preferenceManager.setStorageDeviceProtected()
    val prefs = SharedPreferencesUtils.getSharedPreferences(context)
    val screen = preferenceManager.createPreferenceScreen(context)
    preferenceScreen = screen

    val portraitKey = context.getString(R.string.pref_vietnamese_keyboard_size_portrait_key)
    val portraitPref = KeyboardPercentSeekBarPreference(context).apply {
      key = portraitKey
      title = context.getString(R.string.vietnamese_ime_keyboard_size_portrait)
      max = 150
      min = 50
      seekBarIncrement = 5
      showSeekBarValue = true
      setDefaultValue(DEFAULT_PORTRAIT_SIZE)
    }
    screen.addPreference(portraitPref)
    showCurrentValue(portraitPref, prefs.getInt(portraitKey, DEFAULT_PORTRAIT_SIZE))

    val landscapeKey = context.getString(R.string.pref_vietnamese_keyboard_size_landscape_key)
    val landscapePref = KeyboardPercentSeekBarPreference(context).apply {
      key = landscapeKey
      title = context.getString(R.string.vietnamese_ime_keyboard_size_landscape)
      max = 150
      min = 50
      seekBarIncrement = 5
      showSeekBarValue = true
      setDefaultValue(DEFAULT_LANDSCAPE_SIZE)
    }
    screen.addPreference(landscapePref)
    showCurrentValue(landscapePref, prefs.getInt(landscapeKey, DEFAULT_LANDSCAPE_SIZE))

    val spacingKey = context.getString(R.string.pref_vietnamese_keyboard_bottom_spacing_key)
    val spacingDefault = resources.getInteger(R.integer.pref_vietnamese_keyboard_bottom_spacing_default)
    val spacingMax = resources.getInteger(R.integer.pref_vietnamese_keyboard_bottom_spacing_max)
    val spacingPref = KeyboardSpacingSeekBarPreference(context).apply {
      key = spacingKey
      title = context.getString(R.string.vietnamese_ime_keyboard_bottom_spacing)
      max = spacingMax
      min = 0
      seekBarIncrement = 4
      showSeekBarValue = true
      setDefaultValue(spacingDefault)
    }
    screen.addPreference(spacingPref)
    showCurrentValue(spacingPref, prefs.getInt(spacingKey, spacingDefault))
  }

  private fun showCurrentValue(pref: SeekBarPreference, currentValue: Int) {
    val wasPersistent = pref.isPersistent
    pref.isPersistent = false
    pref.value = currentValue
    pref.isPersistent = wasPersistent
  }

  private class KeyboardPercentSeekBarPreference(context: Context) :
    AccessibilitySeekBarPreference(context) {

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
      super.onBindViewHolder(holder)
      val slider = holder.findViewById(androidx.preference.R.id.seekbar) as? SeekBar ?: return
      ViewCompat.setAccessibilityDelegate(slider, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
          host: View,
          info: AccessibilityNodeInfoCompat,
        ) {
          super.onInitializeAccessibilityNodeInfo(host, info)
          info.stateDescription = "${slider.progress + min}%"
        }
      })
    }
  }

  companion object {
    private const val DEFAULT_PORTRAIT_SIZE = 65
    private const val DEFAULT_LANDSCAPE_SIZE = 100
  }
}
