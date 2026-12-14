package com.google.android.accessibility.talkback.plugins

/** Canonical provider requests; the region in a cache key must match the one actually fetched. */
internal object AssistantRegions {
  data class Fuel(val grade: String, val region: Int) {
    val key get() = "ext_fuel_v2_${grade.ifEmpty { "all" }}_r$region"
  }

  fun fuel(norm: String): Fuel {
    val grade = when {
      norm.contains("95") -> "95"
      norm.contains("e5") || norm.contains("92") -> "e5"
      norm.contains("diesel") || norm.contains("dau do") -> "do"
      norm.contains("dau hoa") -> "hoa"
      else -> ""
    }
    return Fuel(grade, if (Regex("""\bvung (2|hai|ii)\b""").containsMatchIn(norm)) 2 else 1)
  }

  // These are station identifiers from https://xskt.com.vn/rss, not administrative province IDs.
  private val stationFeeds = listOf(
    "an-giang-xsag", "bac-lieu-xsbl", "ben-tre-xsbt", "binh-dinh-xsbdi", "binh-duong-xsbd",
    "binh-phuoc-xsbp", "binh-thuan-xsbth", "ca-mau-xscm", "can-tho-xsct", "da-nang-xsdng",
    "dak-lak-xsdlk", "dak-nong-xsdno", "dong-nai-xsdn", "dong-thap-xsdt", "gia-lai-xsgl",
    "hau-giang-xshg", "ho-chi-minh-xshcm", "khanh-hoa-xskh", "kien-giang-xskg", "kon-tum-xskt",
    "lam-dong-xsld", "long-an-xsla", "ninh-thuan-xsnt", "phu-yen-xspy", "quang-binh-xsqb",
    "quang-nam-xsqnm", "quang-ngai-xsqng", "quang-tri-xsqt", "soc-trang-xsst", "tay-ninh-xstn",
    "thua-thien-hue-xstth", "tien-giang-xstg", "tra-vinh-xstv", "vinh-long-xsvl", "vung-tau-xsvt"
  ).associateBy { it.substringBeforeLast("-").replace('-', ' ') } + mapOf(
    "hue" to "thua-thien-hue-xstth", "da lat" to "lam-dong-xsld", "sai gon" to "ho-chi-minh-xshcm",
    "hcm" to "ho-chi-minh-xshcm", "tphcm" to "ho-chi-minh-xshcm"
  )

  fun lotteryFeed(norm: String): String {
    val words = " $norm "
    return stationFeeds.entries.firstOrNull { words.contains(" ${it.key} ") }?.value ?: when {
      " mien nam " in words || " xsmn " in words -> "mien-nam-xsmn"
      " mien trung " in words || " xsmt " in words -> "mien-trung-xsmt"
      else -> "mien-bac-xsmb"
    }
  }

  fun nearbyPlace(norm: String): String? {
    if (Regex("""\b(?:gan day|quanh day|gan nhat|xung quanh)\b""").containsMatchIn(norm) &&
      !Regex("""\b(?:o|tai) (?!dau\b|day\b)""").containsMatchIn(norm)) return null
    val tail = Regex("""(?:^| )(?:o|tai|gan|quanh) (.+)$""").find(norm)?.groupValues?.get(1)
      ?: norm.substringAfter("tram xe buyt ", "")
    return tail.removePrefix("nhat ").removePrefix("day ").removePrefix("o ").removePrefix("tai ")
      .replace(Regex(""" (?:o dau|nao|gan nhat|gan day|quanh day|co gi|co nhung gi|nao gan day)$"""), "")
      .trim().takeUnless { it.isEmpty() || it in setOf("day", "nhat", "toi", "minh", "dau", "co gi",
        "vi tri hien tai", "cho toi", "cho minh", "co gi khong", "o dau", "toi nhat", "minh nhat") }
  }

  fun nearbyKey(query: String, source: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest("$source|$query".toByteArray())
    return "ext_nearby_v4_" + java.math.BigInteger(1, digest).toString(16)
  }
}
