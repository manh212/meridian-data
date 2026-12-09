package com.google.android.accessibility.talkback.plugins

import com.google.android.accessibility.talkback.plugins.runtime.OfflineCommandParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCommandParserToolGuardTest {

  @Test
  fun toolDomainCommandsAreGuardedFromOfflineUiAutomation() {
    assertTrue(OfflineCommandParser.isToolDomainCommand("mở các tệp tin gần đây"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("mở các tệp gần đây"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("mở thư mục tải xuống"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("vào bộ nhớ trong rồi vào thư mục video"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("tìm tệp hợp đồng"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("mở cài đặt màn hình chính"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("bật chép tệp qua wifi"))
  }

  @Test
  fun regularAppOpenCommandsAreNotBlocked() {
    assertFalse(OfflineCommandParser.isToolDomainCommand("mở YouTube"))
    assertFalse(OfflineCommandParser.isToolDomainCommand("mở Zalo"))
  }
}
