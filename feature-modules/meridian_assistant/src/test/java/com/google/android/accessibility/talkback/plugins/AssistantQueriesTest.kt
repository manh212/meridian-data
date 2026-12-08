package com.google.android.accessibility.talkback.plugins

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AssistantQueriesTest {
  @Test fun aNewTopicContainingACityDoesNotReuseTheWeatherIntent() {
    val previous = AssistantQueries.weather("Thời tiết Hà Nội")!!
    for (query in listOf("Dân số Hà Nội là bao nhiêu?", "Hà Nội có bao nhiêu quận?",
      "Lịch sử Hà Nội", "Còn dân số Hà Nội thì sao", "Tôi muốn biết diện tích Hà Nội")) {
      assertNull(query, AssistantQueries.weather(query, previous))
      assertNull(query, AssistantQueries.weather(query, previous, awaitingPlace = true))
    }
    assertNull(AssistantQueries.weather("Tôi muốn biết tác giả", previous))
  }

  @Test fun shortWeatherCorrectionsKeepTheTopicWithoutCarryingDatesIntoNewQuestions() {
    val previous = AssistantQueries.weather("Thời tiết Hà Nội ngày mai")!!
    assertEquals(1, AssistantQueries.weather("Còn Hải Phòng thì sao", previous)!!.day)
    assertEquals("Hải Phòng", AssistantQueries.weather("Còn Hải Phòng thì sao", previous)!!.location)
    assertEquals("Hà Giang", AssistantQueries.weather("Không, Hà Giang cơ", previous)!!.location)
    assertEquals(0, AssistantQueries.weather("Thời tiết Đà Nẵng", previous)!!.day)
    assertEquals(0, AssistantQueries.weather("Thời tiết Hà Giang", previous, awaitingPlace = true)!!.day)
    assertEquals(0, AssistantQueries.weather("Thời tiết ở đây", previous)!!.day)
    assertEquals(2, AssistantQueries.weather("Ngày kia thì sao", previous)!!.day)
    assertTrue(AssistantQueries.weather("Chi tiết", previous)!!.detail)
    for (place in listOf("Thanh Hóa", "Gia Lai", "Điện Biên", "Sơn La", "Bảo Lộc")) {
      assertEquals(place,
        AssistantQueries.weather(place, previous, awaitingPlace = true)!!.location)
    }
  }

  @Test(expected = AssistantQueries.LocationClarification::class)
  fun ambiguousLocationsAskForClarification() {
    AssistantQueries.weather("Thời tiết Hà Nội và Đà Nẵng")
  }

  @Test fun newWeatherQuestionsUseTheUserLocationInsteadOfThePreviousNamedCity() {
    val previous = AssistantQueries.weather("Thời tiết Hà Nội")!!
    assertNull(AssistantQueries.weather("Thời tiết hôm nay", previous)!!.location)
    assertNull(AssistantQueries.weather("Hôm nay có mưa không", previous)!!.location)
    assertEquals("Đà Nẵng", AssistantQueries.weather("Thời tiết Đà Nẵng", previous)!!.location)
    assertEquals("Hà Nội", AssistantQueries.weather("Ngày mai thì sao", previous)!!.location)
    assertNull(AssistantQueries.weather("Thời tiết ở đây", previous)!!.location)
  }

  @Test fun addressQueriesDistinguishTheUserFromAnExplicitPlaceAndOtherActions() {
    assertNull(AssistantQueries.address("Tôi đang ở đâu")!!.location)
    assertNull(AssistantQueries.address("Vị trí hiện tại của tôi")!!.location)
    assertEquals("Hà Nội", AssistantQueries.address("Vị trí Hà Nội")!!.location)
    assertEquals("Đà Nẵng", AssistantQueries.address("Đà Nẵng ở đâu")!!.location)
    for (text in listOf("Nhắn An tôi đang ở đâu", "Mở vị trí", "Địa chỉ IP", "Vị trí con trỏ", "Bạn đang ở đâu")) {
      assertNull(text, AssistantQueries.address(text))
    }
  }

  @Test fun commandsAndCancellationCannotBecomeDataQueryPayloads() {
    val previous = AssistantQueries.weather("thời tiết hôm nay")!!
    for (command in listOf("Tìm trên Google thời tiết Hà Nội", "Mở thời tiết", "Nhắn An hôm nay là ngày bao nhiêu")) {
      assertNull(command, AssistantQueries.weather(command, previous, awaitingPlace = true))
      assertFalse(command, AssistantQueries.calendarQuery(command))
    }
    assertNull(AssistantQueries.exchange("Tìm tỷ giá 100 USD"))
    assertNull(AssistantQueries.weather("hủy", previous, awaitingPlace = true))
    assertNull(AssistantQueries.weather("không làm nữa", previous, awaitingPlace = true))
    assertEquals("Kon Tum", AssistantQueries.weather("Kon Tum", previous, awaitingPlace = true)!!.location)
    assertNotNull(AssistantQueries.weather("Đọc thời tiết Hà Nội"))
    assertNull(AssistantQueries.weather("Đọc nội dung thời tiết Hà Nội"))
    assertEquals("CNY", AssistantQueries.exchange("Nhân dân tệ bằng bao nhiêu")!!.from)
  }

  @Test fun unfinishedQuestionsAskForTheMissingIntent() {
    assertTrue(AssistantQueries.incompleteQuestion("hôm nay là"))
    assertTrue(AssistantQueries.incompleteQuestion("hôm nay là ngày"))
    assertFalse(AssistantQueries.incompleteQuestion("hôm nay là ngày bao nhiêu"))
    assertFalse(AssistantQueries.incompleteQuestion("hôm nay thì sao"))
    assertFalse(AssistantQueries.incompleteQuestion("nhắn cho An hôm nay là"))
  }

  @Test fun calendarAndLocationQuestionsLeaveTheWeatherTopic() {
    val weather = AssistantQueries.weather("Thời tiết Kon Tum hôm nay bao nhiêu độ")!!
    assertEquals("Kon Tum", weather.location)
    assertEquals("Quảng Ngãi", AssistantQueries.weather("thời tiết Quảng Ngãi")!!.location)
    for (query in listOf("Hôm nay là ngày bao nhiêu", "Hôm nay thứ mấy", "Ngày mai là ngày mấy")) {
      assertTrue(query, AssistantQueries.calendarQuery(query))
      assertNull(query, AssistantQueries.weather(query, weather))
    }
    assertTrue(AssistantQueries.addressQuery("Vị trí của tôi hiện tại"))
    assertTrue(AssistantQueries.addressQuery("Tôi đang ở đâu"))
    assertNull(AssistantQueries.weather("Vị trí của tôi hiện tại", weather))
    assertFalse(AssistantQueries.calendarQuery("Thời tiết hôm nay thế nào"))
    assertFalse(AssistantQueries.calendarQuery("Âm lịch hôm nay là ngày mấy"))
  }

  @Test fun namedCitiesAndCorrectionsPreserveTheWeatherTopic() {
    val first = AssistantQueries.weather("Thời tiết ở thành phố Hồ Chí Minh hôm nay thế nào")!!
    assertEquals("TP. Hồ Chí Minh", first.location)
    val correction = AssistantQueries.weather("Không, tôi muốn biết Hải Phòng cơ", first)!!
    assertEquals("Hải Phòng", correction.location)
    val next = AssistantQueries.weather("Ngày mai thì sao", correction)!!
    assertEquals("Hải Phòng", next.location)
    assertEquals(1, next.day)
    val rain = AssistantQueries.weather("Cần Thơ có mưa không", next)!!
    assertEquals("Cần Thơ", rain.location)
    assertEquals(AssistantQueries.WeatherKind.RAIN, rain.kind)
    assertEquals("Hà Giang", AssistantQueries.weather("Không, Hà Giang cơ", next)!!.location)
    assertNull(AssistantQueries.weather("Không, tôi muốn biết tử vi", next))
  }

  @Test fun missingLocationsCanBeProvidedWithoutRepeatingTheQuestion() {
    val first = AssistantQueries.weather("Thời tiết hôm nay thế nào")!!
    assertNull(first.location)
    assertEquals("Hà Giang", AssistantQueries.weather("Hà Giang", first, awaitingPlace = true)!!.location)
    assertTrue(AssistantQueries.weather("Thời tiết ở đây", first)!!.useCurrentLocation)
    assertEquals("Hà Giang", AssistantQueries.weather("Thời tiết Hà Giang hôm nay")!!.location)
    assertNull(AssistantQueries.weather("Mưa đá là gì"))
  }

  @Test fun rainDoesNotInterceptPurchases() {
    assertNull(AssistantQueries.weather("Mua áo khoác ở Cần Thơ"))
    assertNull(AssistantQueries.weather("Mua áo mưa ở Cần Thơ"))
    assertNull(AssistantQueries.weather("Tìm mua áo khoác", AssistantQueries.weather("Thời tiết Cần Thơ")))
    assertEquals(AssistantQueries.WeatherKind.ADVICE,
      AssistantQueries.weather("Hôm nay ở Cần Thơ có cần mặc áo khoác không")!!.kind)
    assertEquals(AssistantQueries.WeatherKind.AQI,
      AssistantQueries.weather("Chất lượng không khí tại Hà Nội")!!.kind)
  }

  @Test fun dollarQuestionsUseTheRequestedCurrencyAndAmount() {
    val usd = AssistantQueries.exchange("1 đô la Mỹ hôm nay bằng bao nhiêu")!!
    val aud = AssistantQueries.exchange("1 đô la Úc hôm nay bao nhiêu")!!
    assertEquals("USD", usd.from)
    assertEquals("AUD", aud.from)
    assertEquals("VND", aud.to)
    assertEquals(BigDecimal("1"), aud.amount)
    assertEquals(BigDecimal("1000.50"), AssistantQueries.exchange("1.000,50 USD sang EUR")!!.amount)
    assertEquals("EUR", AssistantQueries.exchange("100 USD sang EUR")!!.to)
    assertEquals(BigDecimal.ONE, AssistantQueries.exchange("Tỷ giá hôm nay")!!.amount)
  }

  @Test fun currencyCorrectionsPreserveThePreviousAmount() {
    val first = AssistantQueries.exchange("100 đô la Mỹ bằng bao nhiêu")!!
    val corrected = AssistantQueries.exchange("Không, đô la Úc cơ", first)!!
    assertEquals(BigDecimal("100"), corrected.amount)
    assertEquals("AUD", corrected.from)
    assertEquals("EUR", AssistantQueries.exchange("Đổi sang EUR", corrected)!!.to)
    assertEquals("AUD", AssistantQueries.exchange("Đổi sang EUR", corrected)!!.from)
  }

  @Test fun groupedAmountsAndVietnameseUnitsKeepTheirValue() {
    assertEquals(BigDecimal("1000"), AssistantQueries.exchange("1,000 USD")!!.amount)
    assertEquals(BigDecimal("1000000"), AssistantQueries.exchange("1,000,000 USD")!!.amount)
    assertEquals(BigDecimal("1234.50"), AssistantQueries.exchange("1,234.50 USD")!!.amount)
    assertEquals(BigDecimal("1500000.0"), AssistantQueries.exchange("1,5 triệu VND sang USD")!!.amount)
    assertNull(AssistantQueries.exchange("Giải thích USD là gì"))
    assertNull(AssistantQueries.exchange("Tôi đồng ý"))
    assertEquals("VND", AssistantQueries.exchange("100 nghìn đồng sang USD")!!.from)
    assertEquals(BigDecimal("100000"), AssistantQueries.exchange("100 nghìn đồng sang USD")!!.amount)
  }

  @Test fun weatherHonorsExplicitDatesAcrossYearBoundaries() {
    val query = AssistantQueries.weather("Thời tiết Hà Nội ngày 1/1/2027", today = LocalDate.of(2026, 12, 31))!!
    assertEquals(1, query.day)
    assertEquals(-1, AssistantQueries.weather("Thời tiết Hà Nội ngày 30/12/2026", today = LocalDate.of(2026, 12, 31))!!.day)
  }

  @Test fun calendarQueriesHonorRelativeAndExplicitDates() {
    val today = LocalDate.of(2026, 12, 31)
    assertEquals(LocalDate.of(2027, 1, 1), AssistantQueries.calendarDate("Âm lịch ngày mai", today))
    assertEquals(LocalDate.of(2026, 12, 30), AssistantQueries.calendarDate("Âm lịch hôm qua", today))
    assertEquals(LocalDate.of(2024, 2, 29), AssistantQueries.calendarDate("Âm lịch ngày 29 tháng 2 năm 2024", today))
    assertEquals(LocalDate.of(2026, 12, 6), AssistantQueries.calendarDate("Âm lịch ngày 6/12/2026", today))
  }

  @Test(expected = java.time.DateTimeException::class)
  fun invalidCalendarDatesAreRejected() {
    AssistantQueries.calendarDate("Âm lịch ngày 30/2/2026")
  }

  @Test(expected = IllegalArgumentException::class)
  fun negativeMoneyCannotBecomeAPositiveQuote() {
    AssistantQueries.exchange("-10 USD bằng bao nhiêu")
  }
  @Test fun currentLocationVariantsAndUnknownPlacesPreserveAccents() {
    for (query in listOf("Thế vị trí của tôi hiện tại ở đâu", "Vậy thì địa chỉ hiện tại của mình ở đâu", "Tôi hiện tại đang ở đâu", "Mình bây giờ ở đâu")) {
      assertNull(query, AssistantQueries.address(query)!!.location)
    }
    assertEquals("Bệnh viện Chợ Rẫy", AssistantQueries.address("Bệnh viện Chợ Rẫy ở đâu")!!.location)
    assertEquals("Đắk Lắk", AssistantQueries.weather("Thời tiết ở Đắk Lắk ngày mai")!!.location)
  }
}

