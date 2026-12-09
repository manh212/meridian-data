package com.google.android.accessibility.talkback.plugins

import com.google.android.accessibility.talkback.plugins.runtime.OfflineCommandParser
import com.google.android.accessibility.talkback.taskassistant.OfflineTaskCommand
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCommandParserToolGuardTest {

  @Test
  fun toolDomainCommandsAreNotHijackedByOfflineUiAutomation() {
    assertNull(OfflineCommandParser.parse("mở các tệp tin gần đây"))
    assertNull(OfflineCommandParser.parse("mở các tệp gần đây"))
    assertNull(OfflineCommandParser.parse("mở thư mục tải xuống"))
    assertNull(OfflineCommandParser.parse("vào bộ nhớ trong rồi vào thư mục video"))
    assertNull(OfflineCommandParser.parse("tìm tệp hợp đồng"))
    assertNull(OfflineCommandParser.parse("mở cài đặt màn hình chính"))
    assertNull(OfflineCommandParser.parse("bật chép tệp qua wifi"))
  }

  @Test
  fun regularAppOpenCommandsStillWorkInOfflineUiAutomation() {
    val cmd = OfflineCommandParser.parse("mở YouTube")
    assertTrue(cmd is OfflineTaskCommand.Open)
  }
}
