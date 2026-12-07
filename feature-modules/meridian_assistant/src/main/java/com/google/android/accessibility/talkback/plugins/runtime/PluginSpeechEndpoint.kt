package com.google.android.accessibility.talkback.plugins.runtime

import com.google.android.accessibility.talkback.taskassistant.*

class PluginSpeechEndpoint(private val startedAt: Long) : AssistantSpeechTurn {
  private var lastSpeechAt = startedAt
  private var speechMillis = 0L
  private var previousSpeechAt: Long? = null

  @Synchronized override fun speech(now: Long) {
    speechMillis += previousSpeechAt?.let { (now - it).coerceIn(0L, 200L) } ?: 100L
    previousSpeechAt = now
    lastSpeechAt = now
  }

  @Synchronized override fun shouldFinish(now: Long): Boolean {
    if (previousSpeechAt == null) return now - startedAt >= 8000L
    val pause = when {
      speechMillis < 1200L -> 750L
      speechMillis < 5000L -> 1200L
      else -> 1600L
    }
    return now - lastSpeechAt >= pause
  }
}
