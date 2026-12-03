package com.Braille;

import java.util.Map;

public final class ExtraSwipes {
    public static void addNames(Map map) {
        String str;
        String[] strArr = {"UP", "DOWN", "LEFT", "RIGHT"};
        String[] strArr2 = {"lên", "xuống", "trái", "phải"};
        for (int i = 0; i <= 8; i++) {
            for (int i2 = 1; i2 <= 8; i2++) {
                if (i != i2) {
                    for (int i3 = 0; i3 < strArr.length; i3++) {
                        String key = key(i, i2, strArr[i3]);
                        StringBuilder sb = new StringBuilder();
                        if (i == 0) {
                            str = "Vuốt dài chấm ";
                        } else {
                            sb.append("Giữ chấm ");
                            sb.append(i);
                            str = ", vuốt chấm ";
                        }
                        sb.append(str);
                        sb.append(i2);
                        sb.append(" ");
                        sb.append(strArr2[i3]);
                        map.put(key, sb.toString());
                    }
                }
            }
        }
        for (int i4 = 1; i4 <= 8; i4++) {
            String num = Integer.toString(i4);
            map.put("TAP_".concat(num), "Chạm chấm trong chế độ lệnh: ".concat(num));
        }
    }

    public static String direction(float f, float f2) {
        return Math.abs(f2) >= Math.abs(f) ? f2 > 0.0f ? "DOWN" : "UP" : f > 0.0f ? "RIGHT" : "LEFT";
    }

    public static float distance(float f, float f2) {
        return Math.max(Math.abs(f), Math.abs(f2));
    }

    public static String key(int i, int i2, String str) {
        StringBuilder sb = new StringBuilder();
        if (i == 0) {
            sb.append("LONG_");
        } else {
            sb.append("HOLD_");
            sb.append(i);
            sb.append("_");
        }
        sb.append(i2);
        sb.append("_");
        sb.append(str);
        return sb.toString();
    }
}
