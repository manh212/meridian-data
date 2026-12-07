package com.google.android.accessibility.talkback.plugins

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

internal object AssistantPlaces {
  data class Point(val latitude: Double, val longitude: Double, val label: String,
    val timestamp: Long, val saved: Boolean, val address: String = "") {
    fun coordinates() = Triple(latitude, longitude, label)
    fun notice(): String = if (!saved) "" else "Theo vị trí đã lưu lúc ${Instant.ofEpochMilli(timestamp)
      .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm 'ngày' d/M/yyyy", Locale("vi", "VN")))}. "
  }

  fun point(latitude: Double?, longitude: Double?, label: String, timestamp: Long, saved: Boolean,
    now: Long = System.currentTimeMillis(), address: String = ""): Point? {
    if (latitude == null || longitude == null || !latitude.isFinite() || !longitude.isFinite() ||
      latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || timestamp <= 0 || timestamp > now) return null
    return Point(latitude, longitude, label.ifBlank { "vị trí đã lưu" }, timestamp, saved, address)
  }

  fun fromJson(raw: String, now: Long = System.currentTimeMillis()): Point? = runCatching {
    val json = JSONObject(raw)
    point(json.getDouble("lat"), json.getDouble("lon"), json.optString("label"),
      json.getLong("timestamp"), json.optBoolean("saved", true), now, json.optString("address"))
  }.getOrNull()
}
