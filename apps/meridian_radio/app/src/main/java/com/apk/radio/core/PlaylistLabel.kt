package com.apk.radio.core

/** EXTINF is delimited by the first comma outside quoted attributes, not the last comma. */
object PlaylistLabel {
    fun title(metadata: String): String {
        var quoted=false
        for(index in metadata.indices) {
            when(metadata[index]) {
                '"' -> quoted=!quoted
                ',' -> if(!quoted) return metadata.substring(index+1).trim().ifEmpty { "Kênh không tên" }
            }
        }
        return metadata.substringAfterLast(',').trim().ifEmpty { "Kênh không tên" }
    }
    fun stableKey(name: String,url: String,known: (String)->Boolean): String {
        val canonical="$name|$url"
        val legacy="${name.substringAfterLast(',').trim()}|$url"
        return if(legacy!=canonical && !known(canonical) && known(legacy)) legacy else canonical
    }
}
