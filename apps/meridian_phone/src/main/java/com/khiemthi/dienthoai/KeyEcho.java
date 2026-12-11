package com.khiemthi.dienthoai;

/** Phản hồi đọc lại khi bấm số trên bàn phím (mặc định tắt để không đọc đè lên Meridian). */
final class KeyEcho {
    private KeyEcho() {}

    static String word(char c) {
        switch (c) {
            case '*': return "sao";
            case '#': return "thăng";
            case '+': return "cộng";
            default: return String.valueOf(c);
        }
    }

    /** mode 0 = không đọc đè (dùng tiếng đọc của Meridian), mode 1 = đọc lại cả dãy số đã bấm. */
    static String text(int mode, char pressed, String whole) {
        if (mode == 1) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < whole.length(); i++) {
                if (out.length() > 0) out.append(' ');
                out.append(word(whole.charAt(i)));
            }
            return out.toString();
        }
        return "";
    }
}
