package com.apk.radio.core

import org.json.JSONArray
import org.json.JSONObject

internal object BundledSportsCatalog {
    const val snapshot = """{"channels":[{"id":"sctv15","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https://liveatmvng.vtvprime.vn/live/data8/SCTV15HD/Live_DASHDRM/SCTV15HD.mpd&keys=9121ebe293bc46cd89e5d83a78c1a53c:9285615a491a424fb025f9e8d571bcd5","provider":"webview"}]},{"id":"sctv17","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https://liveatmvng.vtvprime.vn/live/data8/SCTV17/Live_DASHDRM/SCTV17.mpd&keys=9121ebe293bc46cd89e5d83a78c1a53c:9285615a491a424fb025f9e8d571bcd5","provider":"webview"}]},{"id":"sctv22","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https://liveatmvng.vtvprime.vn/live/data8/SCTV22/Live_DASHDRM/SCTV22.mpd&keys=883fe37e69254f0db1a9c8908e5ab56f:8f0762de62f849039420b513068aca40","provider":"webview"}]},{"id":"onfootball","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https://livevliatmcdw.seenow.vn/live/data8/BONGDA_HD/Live_DASHDRM/BONGDA_HD.mpd&keys=f3d73b3a9b89462ebf7911004ea3b3b9:2e547a81ff90aa02648cb9e3f79e7339,5184162e30134a44afa1d591ffc2e736:09b20d5f9bbf41fdb8d3916c409470a8","provider":"webview"}]},{"id":"onsportsnews","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https://livevlisctcdnw.seenow.vn/mean/THETHAO_TINTUC_HD/manifest.mpd&keys=f3d73b3a9b89462ebf7911004ea3b3b9:2e547a81ff90aa02648cb9e3f79e7339,cafb6e60c1504dfc858fd3dddc6fd20c:92061ffeb13f47c4d8879316dbc9521d","provider":"webview"}]}]}"""
    private const val fallback = """{"channels":[{"id":"onfootball","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https%3A%2F%2Flivevliatmcdw.seenow.vn%2Flive%2Fdata8%2FBONGDA_HD%2FLive_DASHDRM%2FBONGDA_HD.mpd&keys=f3d73b3a9b89462ebf7911004ea3b3b9%3A2e547a81ff90aa02648cb9e3f79e7339","provider":"webview","headers":{"User-Agent":"Dalvik/2.1.0"}}]},{"id":"onsportsnews","urls":[{"url":"https://freem3u.xyz/shaka.html?videoUrl=https%3A%2F%2Flivevlisctcdnw.seenow.vn%2FLive_DASHDRM1%2FTHETHAO_TINTUC_HD%2Fmanifest.mpd&keys=f3d73b3a9b89462ebf7911004ea3b3b9%3A2e547a81ff90aa02648cb9e3f79e7339","provider":"webview","headers":{"User-Agent":"Dalvik/2.1.0"}}]}]}"""
    val body: String by lazy {
        val root = JSONObject(snapshot)
        val extra = JSONObject(fallback).getJSONArray("channels")
        val rows = root.getJSONArray("channels")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            for (j in 0 until extra.length()) {
                val candidate = extra.getJSONObject(j)
                if (candidate.getString("id") != row.getString("id")) continue
                val sources = row.getJSONArray("urls")
                val additions = candidate.getJSONArray("urls")
                for (k in 0 until additions.length()) sources.put(additions.getJSONObject(k))
            }
        }
        root.toString()
    }
}
