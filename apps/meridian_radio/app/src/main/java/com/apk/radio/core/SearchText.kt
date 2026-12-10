package com.apk.radio.core

import java.text.Normalizer
import java.util.Locale

object SearchText {
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT).replace('đ', 'd')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    fun tokens(query: String): List<String> = normalize(query.take(200)).split(' ').filter { it.isNotBlank() }.distinct()
    fun matches(value: String, query: String): Boolean {
        val tokens = tokens(query)
        val text = normalize(value)
        return tokens.isNotEmpty() && tokens.all { text.contains(it) }
    }
}
