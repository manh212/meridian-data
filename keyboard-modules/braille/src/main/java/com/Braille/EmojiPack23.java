package com.Braille;

import java.util.Map;

public final class EmojiPack23 {
    private static void addIfFree(Map map, String str, String str2) {
        if (map.containsKey(str)) {
            return;
        }
        if (map.containsValue(str2) && (str2 = freeKey(map)) == null) {
            return;
        }
        map.put(str, str2);
    }

    public static void addMissing(Map map) {
        addIfFree(map, "😀", "1");
        addIfFree(map, "😂", "2");
        addIfFree(map, "😢", "3");
        addIfFree(map, "😡", "4");
        addIfFree(map, "👍", "5");
        addIfFree(map, "❤️", "6");
        addIfFree(map, "😊", "7");
        addIfFree(map, "🙏", "8");
        addIfFree(map, "🎉", "78");
        addIfFree(map, "👍🏻", "17");
        addIfFree(map, "👎", "18");
        addIfFree(map, "🤝", "27");
        addIfFree(map, "👏", "28");
        addIfFree(map, "🤔", "37");
        addIfFree(map, "😅", "38");
        addIfFree(map, "😍", "48");
        addIfFree(map, "🔥", "57");
        addIfFree(map, "✅", "58");
        addIfFree(map, "❌", "67");
        addIfFree(map, "💯", "68");
        addIfFree(map, "🎂", "178");
        addIfFree(map, "💪", "278");
        addIfFree(map, "🙌", "378");
        addIfFree(map, "🥰", "478");
        addIfFree(map, "🤣", "578");
    }

    private static String freeKey(Map map) {
        for (int i = 64; i < 256; i++) {
            StringBuilder sb = new StringBuilder();
            for (int i2 = 0; i2 < 8; i2++) {
                if (((1 << i2) & i) != 0) {
                    sb.append(i2 + 1);
                }
            }
            String sb2 = sb.toString();
            if (!map.containsValue(sb2)) {
                return sb2;
            }
        }
        return null;
    }

    public static String label(String str) {
        if ("😊".equals(str)) {
            return "Mỉm cười";
        }
        if ("🙏".equals(str)) {
            return "Chắp tay";
        }
        if ("🎉".equals(str)) {
            return "Chúc mừng";
        }
        if ("👍🏻".equals(str)) {
            return "Ngón cái hướng lên, da sáng";
        }
        if ("👎".equals(str)) {
            return "Không đồng ý";
        }
        if ("🤝".equals(str)) {
            return "Bắt tay";
        }
        if ("👏".equals(str)) {
            return "Vỗ tay";
        }
        if ("🤔".equals(str)) {
            return "Đang suy nghĩ";
        }
        if ("😅".equals(str)) {
            return "Cười gượng";
        }
        if ("😍".equals(str)) {
            return "Mắt hình trái tim";
        }
        if ("🔥".equals(str)) {
            return "Lửa";
        }
        if ("✅".equals(str)) {
            return "Dấu tích xanh";
        }
        if ("❌".equals(str)) {
            return "Dấu nhân đỏ";
        }
        if ("💯".equals(str)) {
            return "Một trăm điểm";
        }
        if ("🎂".equals(str)) {
            return "Bánh sinh nhật";
        }
        if ("💪".equals(str)) {
            return "Cánh tay khỏe";
        }
        if ("🙌".equals(str)) {
            return "Giơ hai tay";
        }
        if ("🥰".equals(str)) {
            return "Mặt cười có trái tim";
        }
        if ("🤣".equals(str)) {
            return "Cười lăn";
        }
        return null;
    }
}
