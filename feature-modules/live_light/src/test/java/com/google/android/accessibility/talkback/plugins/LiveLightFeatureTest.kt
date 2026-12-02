package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLightFeatureTest {
  @Test fun preservesTheEngineBehavior() {
    val fDark = LiveLightPluginEngine.frequencyForLux(0f)
    val fBright = LiveLightPluginEngine.frequencyForLux(1000f)
    assertTrue(fDark in 255.0..265.0)
    assertTrue(fBright in 1315.0..1325.0)
    assertTrue(fBright > fDark)
  }
}
