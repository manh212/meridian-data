package com.Braille;

import java.util.Arrays;

public final class EmojiDots {
    public static String normalize(String str) {
        if (str == null) {
            return "";
        }
        String trim = str.trim();
        if (!trim.matches("[1-8]+")) {
            return "";
        }
        char[] charArray = trim.toCharArray();
        Arrays.sort(charArray);
        StringBuilder sb = new StringBuilder();
        char c = 0;
        for (char c2 : charArray) {
            if (c2 != c) {
                sb.append(c2);
                c = c2;
            }
        }
        return sb.toString();
    }
}
