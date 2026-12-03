package com.Braille;

public final class LineEdge {
    public static int position(String str, int i, boolean z) {
        int max = Math.max(0, i);
        int length = str.length();
        int min = Math.min(length, max);
        if (!z) {
            return str.lastIndexOf(10, min - 1) + 1;
        }
        int indexOf = str.indexOf(10, min);
        return indexOf >= 0 ? indexOf : length;
    }
}
