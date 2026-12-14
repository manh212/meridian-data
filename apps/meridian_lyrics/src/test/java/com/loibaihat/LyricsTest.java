package com.loibaihat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class LyricsTest {
    private static void expect(Object actual, Object expected) {
        if (!expected.equals(actual)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        expect(KhoLoi.chuanHoa("  ĐÊM   Trăng  "), "dem trang");
        expect(KhoLoi.tachCau("Một, hai...\r\nBa | bốn"), Arrays.asList("Một,", "hai.", "Ba | bốn"));
        expect(KhoLoi.boChamThua(Arrays.asList("…", "Một . . .", "Hai...")), Arrays.asList("Một .", "Hai."));
        List<String> lines = new ArrayList<>(Arrays.asList("Một,", "hai.", "Ba"));
        expect(KhoLoi.gopCauDuoi(lines, 2), false);
        expect(KhoLoi.gopCauDuoi(lines, 0), true);
        expect(lines, Arrays.asList("Một hai.", "Ba"));
        expect(KhoLoi.tachCauNgan(Arrays.asList("Một hai ba bốn năm sáu", "bảy")),
            Arrays.asList("Một hai ba", "bốn năm sáu bảy"));
        expect(KhoLoi.ghepTen("Bài", "Ca sĩ", "Tác giả"), "Bài - Ca sĩ - Sáng tác Tác giả");
        expect(Arrays.asList(KhoLoi.tachTen("Bài - Ca sĩ - Sáng tác Tác giả")),
            Arrays.asList("Bài", "Ca sĩ", "Tác giả"));
    }
}
