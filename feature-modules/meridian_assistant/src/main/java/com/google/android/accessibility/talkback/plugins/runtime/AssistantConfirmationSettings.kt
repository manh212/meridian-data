package com.google.android.accessibility.talkback.plugins.runtime

import android.content.Context
import com.google.android.accessibility.utils.SharedPreferencesUtils

object AssistantConfirmationSettings {
  fun enabled(context: Context): Boolean =
    SharedPreferencesUtils.getSharedPreferences(context).getBoolean("pref_assistant_confirm_before_send", true)
}
