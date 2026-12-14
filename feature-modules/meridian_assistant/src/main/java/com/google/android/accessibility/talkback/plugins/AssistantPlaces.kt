package com.google.android.accessibility.talkback.plugins

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

internal object AssistantPlaces {
  data class Point(val latitude: Double, val longitude: Double, val label: String,
    val timestamp: Long, val saved: Boolean, val address: String = "", val verifiedSample: Boolean = true) {
    fun coordinates() = Triple(latitude, longitude, label)
    fun notice(): String = if (!saved) "" else if (!verifiedSample)
      "Theo vị trí đã lưu, chưa rõ thời điểm. " else "Theo vị trí đã lưu lúc ${Instant.ofEpochMilli(timestamp)
      .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm 'ngày' d/M/yyyy", Locale("vi", "VN")))}. "
  }

  fun point(latitude: Double?, longitude: Double?, label: String, timestamp: Long, saved: Boolean,
    now: Long = System.currentTimeMillis(), address: String = ""): Point? {
    if (latitude == null || longitude == null || !latitude.isFinite() || !longitude.isFinite() ||
      latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || timestamp <= 0 || timestamp > now) return null
    return Point(latitude, longitude, label.ifBlank { "vị trí đã lưu" }, timestamp, saved, address)
  }

  /** Match a qualified search to both the exact place and its administrative area. */
  fun qualified(query: String): Pair<String, String>? {
    val name = AssistantExtendedFetchers.fold(query)
    val area = listOf("thanh pho ho chi minh", "tp ho chi minh", "ho chi minh", "tp hcm", "hcm",
      "sai gon", "ha noi", "hai phong", "da nang", "can tho", "hue", "nha trang")
      .firstOrNull { name.endsWith(" $it") } ?: return null
    val locality = name.removeSuffix(" $area").replace(Regex("""^(?:quan|huyen|phuong|thi xa|xa) """), "")
    return if (locality.isBlank() || locality in listOf("tp", "thanh pho", "thu do", "tinh")) null
      else locality to area
  }

  fun matches(point: JSONObject, qualified: Pair<String,String>): Boolean {
    val (locality, area) = qualified
    val expected = when (area) {
      "thanh pho ho chi minh", "tp ho chi minh", "sai gon", "hcm", "tp hcm" -> "hochiminh"
      "nha trang" -> "khanhhoa"
      else -> area.replace(" ", "")
    }
    val admin = AssistantExtendedFetchers.fold(point.optString("admin1"))
      .replace(Regex("""^(?:thanh pho|tinh|tp) | (?:province|city|municipality)$"""), "").replace(" ", "")
    return point.optString("country_code") == "VN" && admin == expected &&
      AssistantExtendedFetchers.fold(point.optString("name")).replace(Regex("""^(?:quan|huyen|phuong|thi xa|xa) """), "") == locality
  }

  fun fromJson(raw: String, now: Long = System.currentTimeMillis()): Point? = runCatching {
    val json = JSONObject(raw)
    // Older hosts may refresh a saved point's timestamp without taking a GPS sample.
    // Lack of provenance must never turn that point into a verified live location.
    val verified = json.optBoolean("verifiedSample", false)
    val saved = !verified || json.optBoolean("saved", true)
    val label = json.optString("label").takeUnless { saved && it == "vị trí hiện tại" }.orEmpty()
    point(json.getDouble("lat"), json.getDouble("lon"), label,
      json.getLong("timestamp"), saved, now, json.optString("address"))?.copy(verifiedSample = verified)
  }.getOrNull()
}
