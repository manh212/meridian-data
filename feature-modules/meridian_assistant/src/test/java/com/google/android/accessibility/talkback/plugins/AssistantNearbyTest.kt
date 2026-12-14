package com.google.android.accessibility.talkback.plugins

import org.junit.Assert.*
import org.junit.Test

class AssistantNearbyTest {
  @Test fun limitedTileAndFallbackKeepBusCoverage() {
    val requests = mutableListOf<String>()
    val response = AssistantNearby.fetch(21.0242,105.8576,"tram xe buyt") { url, q, _ ->
      requests += q
      if ("overpass-api.de" in url) throw AssistantNearby.Failure(502)
      """{"elements":[{"center":{"lat":21.0322,"lon":105.8576},"tags":{"public_transport":"platform","bus":"yes","name":"A1"}},
        {"lat":21.0324,"lon":105.8576,"tags":{"highway":"bus_stop","name":"Out"}},
        {"lat":21.0243,"lon":105.8576,"tags":{"amenity":"bank"}}]}"""
    }
    assertEquals(2,requests.size)
    assertEquals(requests[0],requests[1])
    assertFalse(requests[0].contains("21.0242") || requests[0].contains("105.8576"))
    assertTrue(response.contains("Trạm xe buýt A1"))
    assertFalse(response.contains("Out") || response.contains("Ngân hàng"))
  }

  @Test fun neverRetryDeniedOrValidEmpty() {
    for (code in listOf(403,429)) {
      var count = 0
      try {
        AssistantNearby.fetch(21.0,105.0,"quanh day") { _,_,_ -> count++; throw AssistantNearby.Failure(code) }
        fail()
      } catch (e: AssistantNearby.Failure) { assertEquals(code,e.status) }
      assertEquals(1,count)
    }
    var count = 0
    val text=AssistantNearby.fetch(21.0,105.0,"tram xe buyt") { _,_,_ -> count++; """{"elements":[]}""" }
    assertTrue(text.contains("Chưa thấy"))
    assertEquals(1,count)
  }

  @Test fun missingCoordinatesAndPartialResponsesMustNotBecomeResults() {
    for (invalid in listOf("{}", "<html>error", """{"elements":[],"remark":"timeout"}""", """{"elements":[{"tags":{"amenity":"bank"}}]}""")) {
      var count = 0
      try {
        AssistantNearby.fetch(21.0,105.0,"ngan hang gan") { _,_,_ -> count++; invalid }
        fail()
      } catch (e: AssistantNearby.Failure) { assertEquals(0,e.status) }
      assertEquals(2,count)
    }
  }

  @Test fun cancelledCommandDoesNotSendTileToSecondProvider() {
    var count = 0
    try {
      AssistantNearby.fetch(21.0,105.0,"tram xe buyt", active = { count == 0 }) { _,_,_ ->
        count++
        throw AssistantNearby.Failure(502)
      }
      fail()
    } catch (_: java.util.concurrent.CancellationException) { assertEquals(1,count) }
  }

  @Test fun outsideVietnamDoesNotUseRegionalFallback() {
    var count = 0
    try {
      AssistantNearby.fetch(48.0,2.0,"quanh day") { _,_,_ -> count++; throw AssistantNearby.Failure(502) }
      fail()
    } catch (e: AssistantNearby.Failure) { assertEquals(502,e.status) }
    assertEquals(1,count)
  }

  @Test fun guidanceIsTiedToResultsAndDoesNotPromiseAnAutomaticRoute() {
    fun answer(rows: String) = AssistantNearby.fetch(21.0,105.0,"tram xe buyt") { _,_,_ -> """{"elements":$rows}""" }
    val empty = answer("[]")
    assertTrue(empty.contains("Mở bản đồ khu vực") && !empty.contains("Chỉ đường"))
    val outside = answer("""[{"tags":{"highway":"bus_stop"},"lat":21.009,"lon":105}]""")
    assertTrue(outside.contains("900 mét") && !outside.contains("Chỉ đường"))
    val real = answer("""[{"tags":{"highway":"bus_stop","name":"Test A"},"lat":21.001,"lon":105}]""")
    assertTrue(real.contains("Test A") && real.contains("Chỉ đường") && real.contains("Launcher"))
  }
}
