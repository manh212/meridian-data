package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.*
import org.junit.Test

class AssistantPlacesTest {
  @Test fun oldSavedLocationsRemainUsableWithAnExplicitTimestampNotice() {
    val point = AssistantPlaces.point(10.7, 106.6, "Hồ Chí Minh", 1_800_000_000_000L, true, 1_800_086_400_000L)!!
    assertTrue(point.notice().startsWith("Theo vị trí đã lưu lúc "))
    assertEquals(Triple(10.7, 106.6, "Hồ Chí Minh"), point.coordinates())
    assertEquals("", point.copy(saved = false).notice())
  }

  @Test fun invalidCoordinatesAndFutureTimestampsAreNeverUsed() {
    assertNull(AssistantPlaces.point(Double.NaN, 106.6, "", 1000, true, 2000))
    assertNull(AssistantPlaces.point(10.7, 181.0, "", 1000, true, 2000))
    assertNull(AssistantPlaces.point(10.7, 106.6, "", 3000, true, 2000))
    assertNull(AssistantPlaces.fromJson("not a point"))
    val live = AssistantPlaces.fromJson("""{"lat":21,"lon":105.8,"label":"Hà Nội","timestamp":1000,"saved":false,"verifiedSample":true,"address":"Địa chỉ"}""", 2000)!!
    assertEquals("Địa chỉ", live.address)
    assertFalse(live.saved)
  }

  @Test fun hostWithoutSampleProvenanceNeverClaimsADeviceFix() {
    val older = AssistantPlaces.fromJson("""{"lat":21,"lon":105.8,"timestamp":1000,"label":"vị trí hiện tại","saved":false}""", 2000)!!
    assertTrue(older.saved)
    assertFalse(older.verifiedSample)
    assertEquals("vị trí đã lưu", older.label)
    assertTrue(older.notice().contains("chưa rõ thời điểm"))
  }
}
