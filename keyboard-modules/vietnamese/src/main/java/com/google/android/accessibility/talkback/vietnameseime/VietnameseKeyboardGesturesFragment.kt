package com.google.android.accessibility.talkback.vietnameseime

import com.google.android.accessibility.talkback.R
import io.meridian.keyboards.vietnamese.R as KeyboardResources
import com.google.android.accessibility.talkback.preference.base.TalkBackPreferenceFragment

class VietnameseKeyboardGesturesFragment :
  TalkBackPreferenceFragment(KeyboardResources.xml.vietnamese_keyboard_gestures_preferences) {

  override fun getTitle(): CharSequence = getText(R.string.vietnamese_ime_gestures)
}
