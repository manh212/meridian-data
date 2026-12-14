package com.google.android.accessibility.talkback.plugins

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

/** Same low-cost node/way map tiles and bus-first limits as Launcher. No precise fix in requests. */
internal object AssistantNearby {
  private const val MAIN = "https://overpass-api.de/api/interpreter"
  private const val ASIA = "https://ovp.dresel.systems/api-as/interpreter"

  class Failure(val status: Int = 0) : IOException(when {
    status == 0 -> "Dữ liệu bản đồ chưa đầy đủ. Hãy thử lại."
    status >= 500 -> "Máy chủ bản đồ tạm thời không đáp ứng (HTTP $status). Hãy thử lại."
    else -> "Máy chủ bản đồ từ chối yêu cầu (HTTP $status)."
  })

  fun post(url: String, query: String, timeout: Int): String {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
      c.requestMethod = "POST"
      c.doOutput = true
      c.instanceFollowRedirects = false
      c.connectTimeout = 2500
      c.readTimeout = timeout
      c.setRequestProperty("User-Agent", "MeridianAssistant/1.0 (https://github.com/manh212/meridian-data; Android)")
      c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
      val bytes = ("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray()
      c.setFixedLengthStreamingMode(bytes.size)
      c.outputStream.use { it.write(bytes) }
      val code = c.responseCode
      if (code != 200) throw Failure(code)
      return c.inputStream.bufferedReader().use { reader ->
        val buf = CharArray(4096)
        val result = StringBuilder()
        while (true) {
          val n = reader.read(buf)
          if (n < 0) break
          if (result.length + n > 2_000_000) throw Failure()
          result.append(buf,0,n)
        }
        result.toString()
      }
    } finally { c.disconnect() }
  }

  private const val BUS = "(node[highway=bus_stop];nw[public_transport=platform][bus=yes];nw[amenity=bus_station];);out center qt 120;"
  private const val PLACES = "(nw[amenity~\"^(pharmacy|atm|bank|restaurant|cafe|hospital|clinic)$\"];nw[shop~\"^(convenience|supermarket)$\"];);out center qt 500;"

  private enum class Group(val radius: Int, val query: String) {
    ALL(650, BUS + PLACES), STOPS(900, BUS),
    PHARMACY(900, "nw[amenity=pharmacy];out center qt 500;"),
    BANK(900, "nw[amenity~\"^(atm|bank)$\"];out center qt 500;"),
    HEALTH(1500, "nw[amenity~\"^(hospital|clinic)$\"];out center qt 500;"),
    FOOD(600, "nw[amenity~\"^(restaurant|cafe|fast_food)$\"];out center qt 500;"),
    SHOP(700, "nw[shop~\"^(supermarket|convenience)$\"];out center qt 500;")
  }

  fun fetch(lat: Double, lon: Double, norm: String, active: () -> Boolean = { true },
            network: (String,String,Int) -> String = ::post): String {
    if (abs(lat) > 89 || abs(lon) > 179 || !lat.isFinite() || !lon.isFinite()) throw Failure()
    val group = when {
      "xe buyt" in norm || "bus" in norm -> Group.STOPS
      "thuoc" in norm -> Group.PHARMACY
      "atm" in norm || "ngan hang" in norm -> Group.BANK
      "benh vien" in norm || "phong kham" in norm -> Group.HEALTH
      "quan an" in norm || "nha hang" in norm || "ca phe" in norm || "cafe" in norm -> Group.FOOD
      "sieu thi" in norm || "cua hang tien loi" in norm || "tap hoa" in norm -> Group.SHOP
      else -> Group.ALL
    }
    val x = Math.round(lon*200)/200.0
    val y = Math.round(lat*200)/200.0
    val radius = group.radius + 400
    val dy = ceil(radius / 11.0) / 10000
    val dx = ceil(radius / (11 * cos(Math.toRadians(abs(y) + dy)))) / 10000
    val q = String.format(Locale.ROOT,"[out:json][timeout:11][bbox:%.4f,%.4f,%.4f,%.4f];", y-dy, x-dx, y+dy, x+dx) + group.query
    val asia = lat in 8.0..24.0 && lon in 101.0..110.0
    fun send(url: String, timeout: Int): String {
      // The first server can fail after a cancellation, timeout or change of location.
      if (!active()) throw java.util.concurrent.CancellationException()
      return parse(network(url,q,timeout),lat,lon,group)
    }
    return try {
      send(MAIN, if (asia) 4500 else 14000)
    } catch (e: IOException) {
      if (!asia || Thread.currentThread().isInterrupted || e is javax.net.ssl.SSLException ||
        e is Failure && e.status != 0 && e.status < 500) throw e
      send(ASIA,15000)
    }
  }

  private fun parse(raw: String, lat: Double, lon: Double, group: Group): String {
    val root = try { JSONObject(raw) } catch (_: JSONException) { throw Failure() }
    if (root.optString("remark","").isNotBlank()) throw Failure()
    val rows = root.optJSONArray("elements") ?: throw Failure()
    val items = mutableListOf<Triple<Double,Boolean,String>>()
    var stops = 0
    for (i in 0 until rows.length()) {
      val row = rows.optJSONObject(i) ?: throw Failure()
      val t = row.optJSONObject("tags") ?: throw Failure()
      val p = if (row.has("lat")) row else row.optJSONObject("center") ?: throw Failure()
      val y = p.optDouble("lat",Double.NaN)
      val x = p.optDouble("lon",Double.NaN)
      if (y !in -90.0..90.0 || x !in -180.0..180.0) throw Failure()
      val bus = t.optString("highway") == "bus_stop" || t.optString("amenity") == "bus_station" ||
        t.optString("public_transport") == "platform" && t.optString("bus") == "yes"
      if (bus) stops++
      if (group == Group.STOPS && !bus) continue
      val a = sin(Math.toRadians(y-lat)/2).pow(2) +
        cos(Math.toRadians(lat))*cos(Math.toRadians(y))*sin(Math.toRadians(x-lon)/2).pow(2)
      val d = 12742000 * asin(sqrt(a.coerceIn(0.0,1.0)))
      if (d > (if (group == Group.ALL && !bus) 500 else group.radius)) continue
      val type = when {
        t.optString("amenity") == "bus_station" -> "Bến xe buýt"
        bus -> "Trạm xe buýt"
        t.optString("shop") == "supermarket" -> "Siêu thị"
        t.optString("shop") == "convenience" -> "Cửa hàng tiện lợi"
        else -> when (t.optString("amenity")) {
          "pharmacy" -> "Nhà thuốc"
          "atm" -> "Cây ATM"
          "bank" -> "Ngân hàng"
          "hospital" -> "Bệnh viện"
          "clinic" -> "Phòng khám"
          "restaurant", "fast_food" -> "Quán ăn"
          "cafe" -> "Quán cà phê"
          else -> "Địa điểm"
        }
      }
      val name = t.optString("name:vi",t.optString("name","")).ifBlank { if(bus) t.optString("ref","") else "" }
      val label = "$type $name".trim()
      items.add(Triple(d,bus,"$label cách "+Math.round(d)+" mét"))
    }
    items.sortBy { it.first }
    val firstStop = items.firstOrNull { it.second }
    val chosen = items.take(4).toMutableList()
    if (group == Group.ALL && firstStop != null && firstStop !in chosen) chosen[3] = firstStop
    val limited = stops >= 120 || rows.length()-stops >= 500
    val radius = if (group == Group.ALL) "650 mét cho xe buýt và 500 mét cho địa điểm khác"
      else group.radius.toString() + " mét"
    val summary = when {
      chosen.isNotEmpty() -> chosen.joinToString(". ") { it.third } + "."
      limited -> "Chưa thấy điểm trong bán kính $radius ở phần dữ liệu đã nhận."
      rows.length() == 0 -> "Chưa thấy dữ liệu phù hợp trên bản đồ khu vực này. Bản đồ có thể còn thiếu."
      else -> "Chưa thấy điểm phù hợp trong bán kính $radius. Bản đồ có thể còn thiếu."
    }
    // This voice result has no destination-action contract. Never infer a spoken
    // choice or open a map without the user selecting an actual result.
    val hint = when {
      group != Group.ALL && group != Group.STOPS -> ""
      chosen.isEmpty() -> " Trong tiện ích Quanh đây của Launcher, chọn đúng khu vực rồi thử Tìm rộng hơn hoặc Mở bản đồ khu vực."
      group == Group.STOPS -> " Mở tiện ích Quanh đây của Launcher ở cùng khu vực. Nếu trạm ở xa hơn 650 mét, chọn Tìm rộng hơn. Chọn Chỉ đường đến trạm cần tìm."
      else -> " Để xem đường đi, mở tiện ích Quanh đây của Launcher ở cùng khu vực và chọn Chỉ đường đến điểm cần tìm."
    }
    return summary + (if (limited) " Danh sách có thể chưa đầy đủ." else "") + hint + " Nguồn: cộng đồng OpenStreetMap."
  }
}
