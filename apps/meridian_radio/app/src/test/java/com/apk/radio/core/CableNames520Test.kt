package com.apk.radio.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CableNames520Test {
    @Test fun verifiedBrandNamesSelectTheirCableScheduleGroups() {
        val names=mapOf("ON Vie Giải Trí" to 1,"ON Phim Việt" to 2,"ON Movies" to 4,"ON E Channel" to 5,"ON Sport+" to 6,"ON O2TV" to 7,"ON BiBi" to 8,"ON Info TV" to 9,"ON CINE" to 10,"ON Style" to 12,"ON Home Shopping" to 13,"ON MUSIC" to 15,"ON Football" to 16,"ON Trending TV" to 17,"ON Sport News" to 18,"Vie Dramas" to 19,"ON Kids" to 21,"ON Life" to 22,"ON Golf" to 23)
        for((name,id) in names)assertTrue(name,OfficialEpg.sources("$name HD",date=LocalDate.of(2026,10,25)).single().contains("vtvcab$id"))
        assertTrue(OfficialEpg.sources("ON Kênh chưa xác minh").isEmpty())
    }
}
