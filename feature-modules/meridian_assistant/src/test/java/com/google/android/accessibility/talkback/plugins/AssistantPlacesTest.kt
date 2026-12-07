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
    val live = AssistantPlaces.fromJson("""{"lat":21,"lon":105.8,"label":"Hà Nội","timestamp":1000,"saved":false,"address":"Địa chỉ"}""", 2000)!!
    assertEquals("Địa chỉ", live.address)
    assertFalse(live.saved)
  }
}
