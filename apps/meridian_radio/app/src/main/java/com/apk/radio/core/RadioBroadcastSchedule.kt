package com.apk.radio.core

import java.util.Calendar
import java.util.TimeZone

/** Published terrestrial windows are guidance, not a reason to block online playback. */
object RadioBroadcastSchedule {
    private val hueWindows = listOf(330 until 388, 660 until 777, 1020 until 1245)
    fun hueWithinPublishedHours(minute: Int) = hueWindows.any { minute in it }
    private fun vietnamMinute(): Int = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).let {
        it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
    }
    @JvmOverloads fun notice(id: String, minute: Int = vietnamMinute()): String = when(id) {
        "hue" -> "Lịch Huế công bố theo giờ Việt Nam: 05:30 đến 06:28, 11:00 đến 12:57, 17:00 đến 20:45. " +
            if (hueWithinPublishedHours(minute)) "Hiện trong khung giờ công bố; nếu chưa có âm thanh thì chưa xác định được nguyên nhân kết nối." else
                "Hiện ngoài các khung giờ công bố, có thể chưa có tín hiệu. Ứng dụng vẫn thử kết nối vì lịch trực tuyến có thể thay đổi."
        "laichau", "gialai" -> "Đài có lịch phát riêng. Chưa có tín hiệu có thể do ngoài giờ phát hoặc kết nối nguồn. Chưa xác minh được khung giờ cụ thể."
        else -> ""
    }
}
