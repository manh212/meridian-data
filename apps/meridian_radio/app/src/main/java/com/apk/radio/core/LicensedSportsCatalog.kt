package com.apk.radio.core

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

object LicensedSportsCatalog {
    private const val prefix = "licensed-sports:"
    private const val server = "TV Plus"
    private val ids = listOf("sctv15", "sctv17", "sctv22", "onfootball", "onsportsnews")
    private val channelKeys by lazy {
        ids.associateWith { id -> ChannelCatalog.key(SportsTvCatalog.channels.single { it.id == id }.name, false) }
    }

    private fun storage(context: Context): AtomicFile =
        AtomicFile(File(context.applicationContext.noBackupFilesDir, "meridian_radio_licensed_sources.json"))

    private fun read(context: Context): String = runCatching {
        storage(context).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("").takeIf { it.isNotBlank() } ?: BundledSportsCatalog.body

    internal fun validatedCatalog(body: String): String? = runCatching {
        val rows = JSONObject(body).getJSONArray("channels")
        val selected = JSONArray()
        for (id in ids) {
            val matching = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                .filter { it.optString("id") == id }
            if (matching.size != 1) return null
            val row = matching.single()
            val one = JSONObject().put("channels", JSONArray().put(row)).toString()
            if (SportsTvCatalog.parseSources(one, id).isEmpty()) return null
            selected.put(row)
        }
        JSONObject().put("channels", selected).toString()
    }.getOrNull()

    @JvmStatic fun importCatalog(context: Context, body: String): Boolean {
        val valid = validatedCatalog(body) ?: return false
        val target = storage(context)
        val output = target.startWrite()
        try {
            output.write(valid.toByteArray(Charsets.UTF_8))
            target.finishWrite(output)
        } catch (error: Exception) {
            target.failWrite(output)
            throw error
        }
        return true
    }

    @JvmStatic fun clear(context: Context) {
        runCatching { storage(context).delete() }
    }

    private fun sources(body: String, id: String): List<SportsTvCatalog.Source> =
        runCatching { SportsTvCatalog.parseSources(body, id) }.getOrDefault(emptyList())

    @JvmStatic fun isReference(value: String): Boolean = value.startsWith(prefix)

    internal fun attach(channels: List<ChannelCatalog.Channel>, body: String): List<ChannelCatalog.Channel> =
        channels.map { channel ->
            if (channel.radio || channel.origin != "catalog") return@map channel
            val id = channelKeys.entries.firstOrNull { it.value == channel.key }?.key ?: return@map channel
            val retained = channel.sources.filterNot { isReference(it.resolveId) }
            val additional = sources(body, id).mapIndexed { index, _ ->
                val ref = prefix + id + ":" + index
                ChannelCatalog.Source(ref, server, emptyMap(), ref)
            }
            channel.withSources(retained + additional)
        }

    @JvmStatic fun attach(context: Context, channels: List<ChannelCatalog.Channel>): List<ChannelCatalog.Channel> =
        attach(channels, read(context))

    internal fun resolve(body: String, reference: String, channelKey: String): SportsTvCatalog.Source? {
        if (!isReference(reference)) return null
        val parts = reference.removePrefix(prefix).split(':')
        if (parts.size != 2 || channelKeys[parts[0]] != channelKey) return null
        val index = parts[1].toIntOrNull() ?: return null
        return sources(body, parts[0]).getOrNull(index)
    }

    @JvmStatic fun resolve(context: Context, reference: String, channelKey: String): SportsTvCatalog.Source? =
        resolve(read(context), reference, channelKey)

    private fun keyEncoding(hex: String): String {
        require(hex.matches(Regex("[0-9a-fA-F]{32}")))
        val bytes = ByteArray(16) { index -> hex.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    @JvmStatic fun licenseResponse(keys: Map<String, String>): ByteArray {
        require(keys.isNotEmpty())
        val array = JSONArray()
        keys.forEach { (id, key) ->
            array.put(JSONObject().put("kty", "oct").put("kid", keyEncoding(id)).put("k", keyEncoding(key)))
        }
        return JSONObject().put("keys", array).put("type", "temporary").toString().toByteArray(Charsets.UTF_8)
    }
}
