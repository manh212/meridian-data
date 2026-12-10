package com.apk.radio.core

/** Keep channel numbers intact, allowing quality tags and descriptive suffixes. */
object EpgChannelName {
    fun television(value: String): String? {
        val normalized=EpgGuide.normalized(value)
        val regional=mapOf("vtv5tnb" to "VTV5 Tây Nam Bộ", "vtv5taynambo" to "VTV5 Tây Nam Bộ")
        regional[normalized]?.let {return it}
        // Regional VTV5 must never be confused with the national VTV5 schedule.
        if(normalized.startsWith("vtv5") && (normalized.contains("taynambo") || normalized.contains("tnb")))return "VTV5 Tây Nam Bộ"
        if(normalized.startsWith("vtv5") && (normalized.contains("taynguyen") || normalized.contains("tn") || normalized.contains("mien")))return null
        Regex("^(vtv|htv|thvl)([0-9]{1,2})$").matchEntire(normalized)?.let {return it.groupValues[1].uppercase()+it.groupValues[2].toInt()}
        val match=Regex("^(vtv|htv|thvl)\\s*([0-9]{1,2})(?=$|[\\s._:/()–—-]|(?:fhd|hd|sd|4k)(?:$|[\\s._:/()–—-]))",RegexOption.IGNORE_CASE).find(value.trim()) ?: return null
        return match.groupValues[1].uppercase()+match.groupValues[2].toInt()
    }
    fun vov(value: String): Int? {
        val n=EpgGuide.normalized(value)
        Regex("^vov([1-3])$").matchEntire(n)?.let {return it.groupValues[1].toInt()}
        return Regex("^vov\\s*([1-3])(?=$|[\\s._:/()–—-])",RegexOption.IGNORE_CASE).find(value.trim())?.groupValues?.get(1)?.toInt()
    }
}
