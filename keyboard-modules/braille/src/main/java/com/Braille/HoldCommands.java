package com.Braille;

import java.util.Map;

final class HoldCommands {
    private static final long MIN_HOLD_MS = 600;

    static boolean held(long latestDown, long firstUp) {
        return firstUp >= latestDown && firstUp - latestDown >= MIN_HOLD_MS;
    }

    static int includeDot(int mask, int dot, float dx, float dy, float density) {
        if (mask < 0 || dot < 1 || dot > 8) return -1;
        float limit = 24 * density;
        int bit = 1 << (dot - 1);
        if (!(dx * dx + dy * dy <= limit * limit) || (mask & bit) != 0) return -1;
        return mask | bit;
    }

    static String key(int mask) {
        return "HOLD_" + dots(mask, "");
    }

    private static String dots(int mask, String separator) {
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if ((mask & (1 << i)) == 0) continue;
            if (value.length() != 0) value.append(separator);
            value.append(i + 1);
        }
        return value.toString();
    }

    static void addNames(Map<String, String> names) {
        for (int mask = 1; mask < 256; mask++) {
            int count = Integer.bitCount(mask);
            if (count <= 3) {
                names.put(key(mask), "Chạm và giữ trong chế độ lệnh: " + dots(mask, " "));
            }
        }
    }
}
