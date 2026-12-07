package com.google.android.accessibility.talkback.plugins

internal fun <T : AutoCloseable, R> withZipformerSessions(
  openEncoder: () -> T,
  openDecoder: () -> T,
  openJoiner: () -> T,
  block: (T, T, T) -> R,
): R = openEncoder().use { encoder ->
  openDecoder().use { decoder ->
    openJoiner().use { joiner -> block(encoder, decoder, joiner) }
  }
}
