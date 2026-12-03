package com.Braille;

/** Formats dot mask and simultaneous finger count for practice announcements (supports 8 dots). */
public final class PracticeSpeech {
    private PracticeSpeech() {}

    public static String describe(int dotMask, int fingerCount) {
        StringBuilder out = new StringBuilder("Nhận chấm");
        for (int dot = 1; dot <= 8; dot++) {
            if ((dotMask & (1 << dot)) != 0) {
                out.append(' ').append(dot);
            }
        }
        out.append(". Số ngón cùng lúc: ").append(fingerCount);
        return out.toString();
    }
}
