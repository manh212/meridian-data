package com.google.android.accessibility.talkback.plugins

import com.google.android.accessibility.talkback.plugins.runtime.OfflineCommandParser
import com.google.android.accessibility.talkback.taskassistant.OfflineTaskCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    assertTrue(OfflineCommandParser.isToolDomainCommand("bật chia sẻ tệp qua Wi-Fi"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("mở kênh VOV1"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("kênh VOV Giao thông hiện đang phát gì"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("đọc tin nhắn chưa đọc"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("lấy mã OTP mới nhất"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("tìm tin nhắn có từ tiền điện"))
    assertTrue(OfflineCommandParser.isToolDomainCommand("mở hộp thư chưa đọc"))
    assertNull(OfflineCommandParser.parse("mở kênh VOV1"))
    assertNull(OfflineCommandParser.parse("tìm tin nhắn có từ tiền điện"))
  }

  @Test
  fun regularAppOpenCommandsAreNotBlocked() {
    assertFalse(OfflineCommandParser.isToolDomainCommand("mở YouTube"))
    assertFalse(OfflineCommandParser.isToolDomainCommand("mở Zalo"))
    assertFalse(OfflineCommandParser.isToolDomainCommand("mở Camera"))
  }

  @Test
  fun mediaMusicCommandsParseProperly() {
    assertEquals(OfflineTaskCommand.Media(false), OfflineCommandParser.parse("Tạm dừng nhạc"))
    assertEquals(OfflineTaskCommand.Media(true), OfflineCommandParser.parse("Phát nhạc"))
    assertEquals(OfflineTaskCommand.Media(true), OfflineCommandParser.parse("Tiếp tục phát nhạc"))
  }
}
