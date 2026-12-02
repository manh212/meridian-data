package com.google.android.accessibility.talkback.recognition

import android.content.Context
import android.graphics.Bitmap

interface LiveColorPlugin {
  fun detect(context: Context, bitmap: Bitmap): ColorSample?
}

data class ColorSample(val rgb: Int, val label: String, val lowLight: Boolean)

interface LiveLightPlugin {
  fun playForLux(lux: Float, nowMs: Long)
  fun reset()
}

interface DocumentLabelPlugin {
  fun formatDocumentSpeech(rawText: String, maxLength: Int): String
}
