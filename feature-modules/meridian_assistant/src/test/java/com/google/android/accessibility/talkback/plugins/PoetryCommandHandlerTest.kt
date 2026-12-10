package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PoetryCommandHandlerTest {
  @Test
  fun poetryIntentDetectionAvoidsWeatherAndBreathWords() {
    assertTrue(PoetryCommandHandler.isPoetryQuery("Đọc một bài thơ", "doc mot bai tho"))
    assertTrue(PoetryCommandHandler.isPoetryQuery("Nhà thơ Xuân Quỳnh có bao nhiêu bài thơ", "nha tho xuan quynh co bao nhieu bai tho"))
    assertTrue(PoetryCommandHandler.isPoetryQuery("Câu Dữ dội và dịu êm là của bài nào", "cau du doi va diu em la cua bai nao"))
    assertTrue(PoetryCommandHandler.isPoetryQuery("Ai viết câu Dữ dội và dịu êm", "ai viet cau du doi va diu em"))
    assertFalse(PoetryCommandHandler.isPoetryQuery("Thời tiết Hà Nội hôm nay", "thoi tiet ha noi hom nay"))
    assertFalse(PoetryCommandHandler.isPoetryQuery("Mấy giờ rồi", "may gio roi"))
  }

  @Test
  fun normalizeSearchKeyFoldsVietnameseDiacriticsAndDStroke() {
    assertEquals("xuan dieu", PoetryRepository.normalizeSearchKey("Xuân Diệu"))
    assertEquals("dat nuoc", PoetryRepository.normalizeSearchKey("Đất nước"))
    assertEquals("du doi va diu em", PoetryRepository.normalizeSearchKey("Dữ dội và dịu êm!"))
  }

  @Test
  fun formatPoetryForSpeechAddsRhythmicCommasAndPreservesLineBreaks() {
    val raw = "Cây bút gẫy trong tay\n\nCặn mực khô đáy lọ\n\nÁnh điện tắt trong phòng"
    val formatted = Poem.formatPoetryForSpeech(raw)
    assertEquals(
      "Cây bút gẫy trong tay,\nCặn mực khô đáy lọ,\nÁnh điện tắt trong phòng.",
      formatted,
    )
  }
}
