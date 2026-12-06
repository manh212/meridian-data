package com.google.android.accessibility.talkback.plugins

import java.io.StringReader
import org.junit.Assert.*
import org.junit.Test

class AssistantDataLimitsTest {
  @Test fun boundedResponsesAreReadAndOversizedBodiesAreRejected() {
    assertEquals("dữ liệu", AssistantDataLimits.read(StringReader("dữ liệu")) { true })
    try {
      AssistantDataLimits.read(StringReader("x".repeat(AssistantDataLimits.MAX_RESPONSE_CHARS + 1))) { true }
      fail("Oversized response was accepted")
    } catch (_: IllegalStateException) { }
  }

  @Test fun cancellationIsCheckedBetweenResponseChunks() {
    var checks = 0
    try {
      AssistantDataLimits.read(StringReader("x".repeat(12000))) { ++checks < 2 }
      fail("Cancelled response was accepted")
    } catch (_: IllegalStateException) { }
    assertEquals(2, checks)
  }
}
