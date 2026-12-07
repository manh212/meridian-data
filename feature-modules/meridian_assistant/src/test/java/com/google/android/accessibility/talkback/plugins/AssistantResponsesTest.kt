package com.google.android.accessibility.talkback.plugins

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AssistantResponsesTest {
  private val date = LocalDate.of(2026, 12, 7)
  private val now = date.atTime(10, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli()

  @Test fun ordinaryWeatherIncludesCurrentConditionsAndTheWholeDayForecast() {
    val day = AssistantResponses.Forecast("Hà Nội", "2026-12-07", "có mưa", 18.0, 26.0, 80)
    val current = AssistantResponses.CurrentWeather("Hà Nội", 23.0, 24.0, "nhiều mây", 75, 12.0, "2026-12-07T10:00")
    val answer = AssistantResponses.weather(current, day, emptyList())
    for (detail in listOf("23 độ C", "cảm giác 24", "nhiều mây", "75%", "12 km/h", "18 đến 26", "80%", "10:00", "Open-Meteo")) {
      assertTrue(detail, answer.contains(detail))
    }
    val following = day.copy(date = "2026-12-08", rainChance = 40)
    assertTrue(AssistantResponses.weather(current, day, listOf(following)).contains("2026-12-08"))
    assertFalse(answer.contains("2026-12-08"))
  }

  @Test fun historyReadsEveryCachedEventInOrderInsteadOfTheWidgetSummary() {
    val events = (1..15).map { "Năm ${1900 + it}: sự kiện thứ $it" }
    val answer = AssistantResponses.history(events.joinToString("\n"), "12-7", now - 60_000, date, now)!!
    assertTrue(answer.contains("15 sự kiện"))
    var previous = -1
    for (event in events) {
      val position = answer.indexOf(event)
      assertTrue(event, position > previous)
      previous = position
    }
    assertTrue(answer.contains("Wikipedia tiếng Việt"))
  }

  @Test fun summaryOnlyOrStaleHistoryCannotMasqueradeAsTheFullCurrentList() {
    assertNull(AssistantResponses.history(null, "12-7", now, date, now))
    assertNull(AssistantResponses.history("Chạm đúp để tải", "12-7", now, date, now))
    assertNull(AssistantResponses.history("Sự kiện cũ", "12-7", now - 86_400_000, date, now))
    assertNull(AssistantResponses.history("Sai ngày", "12-6", now, date, now))
    assertNull(AssistantResponses.history("Chưa đến thời điểm", "12-7", now + 1, date, now))
  }

  @Test fun weatherRejectsMissingOrImpossibleMeasurements() {
    val day = AssistantResponses.Forecast("Hà Nội", "2026-12-07", "mây", 18.0, 26.0, 80)
    val missing = AssistantResponses.CurrentWeather("Hà Nội", Double.NaN, 24.0, "mây", 75, 12.0, "10:00")
    assertTrue(runCatching { AssistantResponses.weather(missing, day, emptyList()) }.isFailure)
    assertTrue(runCatching { day.copy(rainChance = 101).spoken() }.isFailure)
  }
}
