package com.google.android.accessibility.talkback.plugins

internal object AssistantDataLimits {
  const val MAX_RESPONSE_CHARS = 524288

  fun read(reader: java.io.Reader, current: () -> Boolean): String {
    val output = StringBuilder()
    val buffer = CharArray(4096)
    while (true) {
      check(current()) { "Yêu cầu đã được hủy" }
      val count = reader.read(buffer)
      if (count < 0) return output.toString()
      check(output.length + count <= MAX_RESPONSE_CHARS) { "Dữ liệu trả về quá lớn" }
      output.append(buffer, 0, count)
    }
  }
}
