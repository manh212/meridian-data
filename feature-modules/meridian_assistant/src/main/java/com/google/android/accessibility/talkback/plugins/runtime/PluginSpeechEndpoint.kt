package com.google.android.accessibility.talkback.plugins.runtime

import com.google.android.accessibility.talkback.taskassistant.*

class PluginSpeechEndpoint(private val startedAt: Long) : AssistantSpeechTurn {
  private var lastSpeechAt = startedAt
  private var previousSpeechAt: Long? = null

  @Synchronized override fun speech(now: Long) {
    previousSpeechAt = now
    lastSpeechAt = now
  }

  @Synchronized override fun shouldFinish(now: Long): Boolean {
    if (previousSpeechAt == null) return now - startedAt >= 8000L
    val pause = 2000L
    return now - lastSpeechAt >= pause
  }
}
