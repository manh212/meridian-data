package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveColorFeatureTest {
  @Test fun preservesTheEngineBehavior() {
    assertEquals("Màu đen", LiveColorPluginEngine().describeColor(null, 0, floatArrayOf(0f, 0f, 0.05f)))
    assertEquals("Màu trắng", LiveColorPluginEngine().describeColor(null, 0, floatArrayOf(0f, 0.05f, 0.95f)))
    assertTrue(LiveColorPluginEngine().describeColor(null, 0, floatArrayOf(220f, 0.8f, 0.7f)).contains("xanh dương"))
  }
}
