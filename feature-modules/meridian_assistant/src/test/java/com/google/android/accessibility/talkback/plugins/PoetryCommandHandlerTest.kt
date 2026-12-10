package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PoetryCommandHandlerTest {
  @Test
  fun poetryIntentDetectionAvoidsWeatherAndBreathWords() {
    assertTrue(PoetryCommandHandler.isPoetryQuery("Đọc một bài thơ", "doc mot bai tho"))
    assertTrue(PoetryCommandHandler.isPoetryQuery("Xuân Diệu có bao nhiêu thơ", "xuan dieu co bao nhieu tho"))
    assertTrue(PoetryCommandHandler.isPoetryQuery("Câu Dữ dội và dịu êm là của bài nào", "cau du doi va diu em la cua bai nao"))
    assertFalse(PoetryCommandHandler.isPoetryQuery("Thời tiết Hà Nội hôm nay", "thoi tiet ha noi hom nay"))
    assertFalse(PoetryCommandHandler.isPoetryQuery("Mấy giờ rồi", "may gio roi"))
  }

  @Test
  fun normalizeSearchKeyFoldsVietnameseDiacriticsAndDStroke() {
    assertEquals("xuan dieu", PoetryRepository.normalizeSearchKey("Xuân Diệu"))
    assertEquals("dat nuoc", PoetryRepository.normalizeSearchKey("Đất nước"))
    assertEquals("du doi va diu em", PoetryRepository.normalizeSearchKey("Dữ dội và dịu êm!"))
  }
}
