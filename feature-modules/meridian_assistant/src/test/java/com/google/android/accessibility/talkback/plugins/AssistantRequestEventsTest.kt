package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.*
import org.junit.Test

class AssistantRequestEventsTest {
  @Test fun asyncSuccessStartsProcessingOnceAndCompletesOnce() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.processing(1)
    request.processing(1)
    assertTrue(request.complete(1, "success"))
    assertFalse(request.complete(1, "success"))
    assertFalse(request.cancel())
    assertEquals(listOf("processing", "success"), events)
  }

  @Test fun cachedRepliesFinishWithoutAProcessingPulse() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.complete(1, "success")
    assertEquals(listOf("success"), events)
  }

  @Test fun errorsAndTimeoutsStopProcessingWithoutAnExtraCancellation() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.processing(1)
    request.complete(1, "error")
    request.cancel()
    assertEquals(listOf("processing", "error"), events)
  }

  @Test fun clarificationEndsProcessingWithoutReportingFailureOrSuccess() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.processing(1)
    request.complete(1, "waiting")
    request.cancel()
    assertEquals(listOf("processing", "waiting"), events)
  }

  @Test fun cancellationStopsProcessingAndRejectsLateSuccess() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.processing(1)
    assertTrue(request.cancel())
    assertFalse(request.complete(1, "success"))
    assertFalse(request.cancel())
    assertEquals(listOf("processing", "cancel"), events)
  }

  @Test fun supersededCallbacksCannotFinishANewerRequest() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.processing(1)
    request.begin(2) { events += it }
    request.processing(2)
    assertFalse(request.complete(1, "error"))
    request.abandon(1)
    assertTrue(request.complete(2, "success"))
    assertEquals(listOf("processing", "cancel", "processing", "success"), events)
  }

  @Test fun unhandledCommandsDoNotReportFalseSuccessOrCancellation() {
    val events = mutableListOf<String>()
    val request = AssistantRequestEvents()
    request.begin(1) { events += it }
    request.abandon(1)
    assertFalse(request.complete(1, "success"))
    assertEquals(emptyList<String>(), events)
  }
}
