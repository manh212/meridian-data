package com.google.android.accessibility.talkback.plugins

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AssistantRegionsTest {
  @Test fun separateFuelGradeAndRegionWithNoFallbackToAnotherPrice() {
    for (grade in listOf("ron95", "e5", "dau do", "dau hoa", "")) {
      val one = AssistantRegions.fuel("gia xang $grade vung 1")
      val two = AssistantRegions.fuel("gia xang $grade vung hai")
      assertNotEquals(one.key, two.key)
      assertEquals(two.key, AssistantRegions.fuel("gia xang $grade vung 2").key)
      val rows = JSONArray().put(JSONObject().put("name", grade.ifEmpty { "E5" })
        .put("priceRegionOne", 12000).put("priceRegionTwo", 14000))
      assertTrue(AssistantExtendedFetchers.fuelPrices(JSONObject(), rows, one).contains("vùng 1"))
      assertTrue(AssistantExtendedFetchers.fuelPrices(JSONObject(), rows, two).contains("vùng 2"))
      assertTrue(runCatching { AssistantExtendedFetchers.fuelPrices(JSONObject(), JSONArray(), two) }.isFailure)
    }
  }

  @Test fun stationFeedsTakePriorityOverGenericRegion() {
    assertEquals("an-giang-xsag", AssistantRegions.lotteryFeed("xo so an giang"))
    assertEquals("quang-ngai-xsqng", AssistantRegions.lotteryFeed("xo so mien trung quang ngai"))
    assertEquals("dong-thap-xsdt", AssistantRegions.lotteryFeed("xo so dong thap"))
    assertEquals("mien-bac-xsmb", AssistantRegions.lotteryFeed("xo so mien bac"))
    assertEquals("mien-trung-xsmt", AssistantRegions.lotteryFeed("xsmt"))
    assertEquals("mien-nam-xsmn", AssistantRegions.lotteryFeed("xsmn"))
  }

  @Test fun districtIsNotItsProvinceCapital() {
    val location = AssistantQueries.weather("Thời tiết ở Ba Vì Hà Nội")!!.location
    assertEquals("Ba Vì Hà Nội", location)
    val q = AssistantPlaces.qualified(location!!)!!
    assertEquals("ba vi", q.first)
    val point = JSONObject().put("admin1", "Hanoi").put("country_code", "VN").put("name", "Ba Vì")
    assertTrue(AssistantPlaces.matches(point, q))
    assertFalse(AssistantPlaces.matches(point.put("name", "Hà Nội"), q))
    assertFalse(AssistantPlaces.matches(point.put("name", "Ba Vì").put("admin1", "Quảng Ngãi"), q))
    assertEquals("Hà Nội", AssistantQueries.weather("Thời tiết ở Hà Nội hôm nay")!!.location)
  }

  @Test fun explicitNearbyAndImplicitQueriesAreSeparated() {
    assertEquals("da nang", AssistantRegions.nearbyPlace("tram xe buyt o da nang"))
    assertEquals("ba vi ha noi", AssistantRegions.nearbyPlace("nha thuoc gan ba vi ha noi"))
    assertNull(AssistantRegions.nearbyPlace("tram xe buyt gan nhat"))
    assertNull(AssistantRegions.nearbyPlace("nha thuoc gan day"))
    assertNull(AssistantRegions.nearbyPlace("quanh day co gi"))
    assertNotEquals(AssistantRegions.nearbyKey("tram xe buyt", "10_105"),
      AssistantRegions.nearbyKey("tram xe buyt", "20_105"))
  }

  @Test fun legacyTimeIsNotReportedAsFresh() {
    val p = AssistantPlaces.fromJson("""{"lat":10,"lon":105,"label":"Cần Thơ","timestamp":500,"saved":true,"verifiedSample":false}""", 800)!!
    assertTrue(p.notice().contains("chưa rõ thời điểm"))
  }

  @Test fun outageUsesOnlyKnownRegionAndMatchingGps() {
    fun get(norm: String = "lich cat dien", mode: String = "weather", gps: Boolean = true, saved: Long = 55) =
      AssistantOutages.selection(norm, mode, gps, "Đà Nẵng", "Cần Thơ", saved, "ho-chi-minh", 55, 100)
    assertEquals("ha-noi", get("lich cat dien ha noi", "da-nang"))
    assertEquals("da-nang", get(gps = false))
    assertEquals("ho-chi-minh", get())
    assertEquals("can-tho", get(saved = 80))
    assertEquals("ha-tinh", get(mode = "ha-tinh"))
    assertEquals("ho-chi-minh", get(saved = 0))
    assertNull(AssistantOutages.selection("lich cat dien", "gps", true, "", "", 0, "", 0))
    assertNull(get("lich cat dien o paris", mode = "ha-noi"))
    assertEquals("da-nang", AssistantOutages.resolve("Quảng Nam, Việt Nam"))
    assertEquals("thua-thien-hue", AssistantOutages.resolve("Huế"))
  }

  @Test fun rejectStaleWrongProvinceOrBlockedPages() {
    val date = "14/12/2026"
    val html = "<h1>Lịch cắt điện Cần Thơ</h1><div>Hôm nay $date, Cần Thơ chưa ghi nhận lịch cúp điện theo kế hoạch</div>"
    assertTrue(AssistantOutages.parse("can-tho", html, date, "").contains("chưa ghi nhận"))
    assertTrue(runCatching { AssistantOutages.parse("da-nang", html, date, "") }.isFailure)
    assertTrue(runCatching { AssistantOutages.parse("can-tho", html, "15/12/2026", "") }.isFailure)
    assertTrue(runCatching { AssistantOutages.parse("can-tho", "403", date, "") }.isFailure)
  }
}
