package com.Braille;

import java.util.Map;

public final class ChordCommandNames {
    public static void add(Map map) {
        for (int i = 1; i < 8; i++) {
            for (int i2 = i + 1; i2 <= 8; i2++) {
                int i3 = (i * 10) + i2;
                put(map, i3);
                for (int i4 = i2 + 1; i4 <= 8; i4++) {
                    put(map, (i3 * 10) + i4);
                }
            }
        }
    }

    private static void put(Map map, int i) {
        String num = Integer.toString(i);
        String concat = "CHORD_".concat(num);
        StringBuilder sb = new StringBuilder("Chạm tổ hợp trong chế độ lệnh:");
        for (int i2 = 0; i2 < num.length(); i2++) {
            sb.append(' ');
            sb.append(num.charAt(i2));
        }
        map.put(concat, sb.toString());
    }
}
