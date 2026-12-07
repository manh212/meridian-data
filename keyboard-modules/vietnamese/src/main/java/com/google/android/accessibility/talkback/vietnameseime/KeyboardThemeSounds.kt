package com.google.android.accessibility.talkback.vietnameseime

internal object KeyboardThemeSounds {
  private val method by lazy {
    runCatching {
      Class.forName("com.google.android.accessibility.talkback.appstore.PluginHostBridge")
        .getMethod("playSound", String::class.java)
    }.getOrNull()
  }

  fun play(event: String): Boolean =
    runCatching { method?.invoke(null, event) == true }.getOrDefault(false)
}
