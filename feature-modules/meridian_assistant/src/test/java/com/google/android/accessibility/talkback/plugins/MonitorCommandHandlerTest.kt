package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonitorCommandHandlerTest {
  private class FakeActions : MonitorCommandHandler.Actions {
    var mode: String? = null
    var region: String? = null
    val options = mutableMapOf<String, Boolean>()
    val vips = mutableListOf<String>()
    var history = listOf("An đã bình luận: Áo này bao nhiêu?", "Bình đã bình luận: Chốt đơn")

    override fun setMode(modeName: String): String {
      mode = modeName
      return when (modeName) {
        "SUBTITLE" -> "Phụ đề và lời bài hát"
        "STREAMING" -> "Đọc phần chữ mới thêm"
        "AUTO" -> "Tự động nhận diện"
        else -> modeName
      }
    }

    override fun setRegion(regionName: String): String {
      region = regionName
      return when (regionName) {
        "BOTTOM_THIRD" -> "Một phần ba cuối màn hình"
        "BOTTOM_HALF" -> "Nửa dưới màn hình"
        else -> regionName
      }
    }

    override fun setOption(option: String, enabled: Boolean): Boolean {
      options[option] = enabled
      return true
    }

    override fun addVipKeyword(keyword: String): Boolean {
      if (vips.any { it.equals(keyword, ignoreCase = true) }) return false
      vips.add(keyword)
      return true
    }

    override fun removeVipKeyword(keyword: String): Boolean =
      vips.removeIf { it.equals(keyword, ignoreCase = true) }

    override fun getHistory(count: Int): List<String> = history.take(count)
  }

  @Test
  fun switchesModesAndRegionsFromVietnameseVoiceCommands() {
    val actions = FakeActions()
    val subtitleReply = MonitorCommandHandler.handleWithActions(
      "Bật chế độ phụ đề",
      "bat che do phu de",
      actions,
    )
    assertEquals("SUBTITLE", actions.mode)
    assertTrue(subtitleReply!!.contains("Phụ đề và lời bài hát"))

    val regionReply = MonitorCommandHandler.handleWithActions(
      "Giám sát một phần ba cuối",
      "giam sat mot phan ba cuoi",
      actions,
    )
    assertEquals("BOTTOM_THIRD", actions.region)
    assertTrue(regionReply!!.contains("Một phần ba cuối màn hình"))
  }

  @Test
  fun togglesOptionsAndManagesVipKeywords() {
    val actions = FakeActions()
    val joinerReply = MonitorCommandHandler.handleWithActions(
      "Tắt đọc người tham gia",
      "tat doc nguoi tham gia",
      actions,
    )
    assertEquals(false, actions.options["read_joiner"])
    assertEquals("Đã tắt đọc người tham gia.", joinerReply)

    val addVip = MonitorCommandHandler.handleWithActions(
      "Thêm từ khóa ưu tiên chốt đơn",
      "them tu khoa uu tien chot don",
      actions,
    )
    assertEquals(listOf("chốt đơn"), actions.vips)
    assertEquals("Đã thêm từ khóa ưu tiên chốt đơn.", addVip)

    val removeVip = MonitorCommandHandler.handleWithActions(
      "Xóa từ khóa ưu tiên chốt đơn",
      "xoa tu khoa uu tien chot don",
      actions,
    )
    assertTrue(actions.vips.isEmpty())
    assertEquals("Đã xóa từ khóa ưu tiên chốt đơn.", removeVip)
  }

  @Test
  fun readsRecentMonitorHistoryAndIgnoresUnrelatedCommands() {
    val actions = FakeActions()
    val reply = MonitorCommandHandler.handleWithActions(
      "Đọc lại 2 bình luận gần nhất",
      "doc lai 2 binh luan gan nhat",
      actions,
    )
    assertTrue(reply!!.contains("1. An đã bình luận: Áo này bao nhiêu?"))
    assertTrue(reply.contains("2. Bình đã bình luận: Chốt đơn"))

    assertNull(
      MonitorCommandHandler.handleWithActions(
        "Hôm nay thời tiết thế nào",
        "hom nay thoi tiet the nao",
        actions,
      ),
    )
  }
}
