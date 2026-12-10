package com.apk.radio.core

/** Official schedules must not wait behind a slow shared XMLTV feed. */
object EpgLoadPolicy {
    fun prioritize(urls: List<String>): List<String> =
        urls.distinct().sortedBy { if(OfficialEpg.supports(it)) 0 else 1 }

    fun shouldRetry(now: Long, triedAt: Long?, snapshot: EpgRepository.Snapshot?): Boolean {
        if(triedAt==null || now<triedAt)return true
        val usable=snapshot!=null && !snapshot.offline && snapshot.guide.programmes.values.any {rows->rows.any {it.start<=now && now<it.stop}}
        return now-triedAt >= if(usable)1_800_000L else 60_000L
    }
}
