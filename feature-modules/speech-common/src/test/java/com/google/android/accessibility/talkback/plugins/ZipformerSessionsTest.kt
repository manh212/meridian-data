package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.*
import org.junit.Test

class ZipformerSessionsTest {
  private class Session(private val name: String, private val closed: MutableList<String>) : AutoCloseable {
    override fun close() { closed += name }
  }

  @Test fun decoderInitializationFailureClosesTheEncoder() {
    val closed = mutableListOf<String>()
    val failure = IllegalStateException("decoder")
    val result = runCatching {
      withZipformerSessions(
        { Session("encoder", closed) },
        { throw failure },
        { fail("Joiner must not open"); Session("joiner", closed) },
      ) { _, _, _ -> fail("Recognition must not start") }
    }
    assertSame(failure, result.exceptionOrNull())
    assertEquals(listOf("encoder"), closed)
  }

  @Test fun joinerInitializationFailureClosesBothEarlierSessions() {
    val closed = mutableListOf<String>()
    val failure = IllegalStateException("joiner")
    val result = runCatching {
      withZipformerSessions(
        { Session("encoder", closed) },
        { Session("decoder", closed) },
        { throw failure },
      ) { _, _, _ -> fail("Recognition must not start") }
    }
    assertSame(failure, result.exceptionOrNull())
    assertEquals(listOf("decoder", "encoder"), closed)
  }

  @Test fun recognitionFailureClosesEverySession() {
    val closed = mutableListOf<String>()
    val failure = IllegalStateException("recognition")
    val result = runCatching {
      withZipformerSessions(
        { Session("encoder", closed) },
        { Session("decoder", closed) },
        { Session("joiner", closed) },
      ) { _, _, _ -> throw failure }
    }
    assertSame(failure, result.exceptionOrNull())
    assertEquals(listOf("joiner", "decoder", "encoder"), closed)
  }

  @Test fun successfulRecognitionReturnsItsValueAndClosesEverySession() {
    val closed = mutableListOf<String>()
    val value = withZipformerSessions(
      { Session("encoder", closed) },
      { Session("decoder", closed) },
      { Session("joiner", closed) },
    ) { _, _, _ -> "Xin chào" }
    assertEquals("Xin chào", value)
    assertEquals(listOf("joiner", "decoder", "encoder"), closed)
  }
}
