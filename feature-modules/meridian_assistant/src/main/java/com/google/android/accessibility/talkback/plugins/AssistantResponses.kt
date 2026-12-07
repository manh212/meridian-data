package com.google.android.accessibility.talkback.plugins

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal object AssistantResponses {
  data class Forecast(val city: String, val date: String, val condition: String,
    val low: Double, val high: Double, val rainChance: Int) {
    fun spoken(): String {
      require(low.isFinite() && high.isFinite() && rainChance in 0..100) { "Dữ liệu dự báo chưa hợp lệ" }
      return "$city ngày $date, $condition, từ ${Math.round(low)} đến ${Math.round(high)} độ C, khả năng mưa $rainChance%."
    }
  }

  data class CurrentWeather(val city: String, val temperature: Double, val feels: Double,
    val condition: String, val humidity: Int, val wind: Double, val time: String)

  fun weather(current: CurrentWeather, today: Forecast, following: List<Forecast>): String {
    require(current.temperature.isFinite() && current.feels.isFinite() && current.wind.isFinite() &&
      current.humidity in 0..100) { "Dữ liệu thời tiết chưa hợp lệ" }
    val summary = "Thời tiết ${current.city}, ${Math.round(current.temperature)} độ C, cảm giác ${Math.round(current.feels)} độ, ${current.condition}, độ ẩm ${current.humidity}%, gió ${Math.round(current.wind)} km/h."
    val forecast = (listOf(today) + following).joinToString(" ") { it.spoken() }
    return "$summary $forecast Nguồn Open-Meteo, lúc ${current.time.replace('T', ' ')}."
  }

  fun history(raw: String?, cachedDay: String?, cachedAt: Long, today: LocalDate, now: Long): String? {
    if (raw.isNullOrBlank() || raw.contains("chạm đúp", ignoreCase = true) || cachedAt <= 0L ||
      now - cachedAt !in 0 until 86_400_000L || cachedDay != "${today.monthValue}-${today.dayOfMonth}") return null
    if (Instant.ofEpochMilli(cachedAt).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate() != today) return null
    val events = raw.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()
    if (events.isEmpty()) return null
    return "Ngày ${today.dayOfMonth} tháng ${today.monthValue} trong lịch sử, ${events.size} sự kiện.\n" +
      events.mapIndexed { index, event -> "${index + 1}. $event" }.joinToString("\n") + "\nNguồn Wikipedia tiếng Việt."
  }
}
