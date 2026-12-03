package com.Braille;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Iterator;
import java.util.Map;

public final class BrailleSequenceController implements Runnable {
    private static final long PREFIX_WINDOW_MS = 1000;
    private static final long SEQUENCE_IDLE_MS = 1000;
    private String activeKey;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String lastExactChar;
    private String lastPrefix;
    private long lastPrefixAt;
    private Map<?, ?> mappings;
    private final BrailleKeyboardService service;
    private static final String[][] DEFAULT_SYMBOLS = {new String[]{"(", "4-4-126"}, new String[]{")", "4-4-135"}, new String[]{"[", "4-4-13"}, new String[]{"]", "4-4-24"}, new String[]{"{", "4-4-246"}, new String[]{"}", "4-4-1356"}, new String[]{"<", "4-4-26"}, new String[]{">", "4-4-35"}, new String[]{"\"", "4-4-1456"}, new String[]{"'", "4-4-3"}, new String[]{"@", "4-4-4"}, new String[]{"#", "4-4-5"}, new String[]{"↔", "4-4-123"}, new String[]{"↕", "4-4-124"}, new String[]{"⇐", "4-4-125"}, new String[]{"⇒", "4-4-134"}, new String[]{"⇑", "4-4-136"}, new String[]{"⇓", "4-4-145"}, new String[]{"⇔", "4-4-146"}, new String[]{"⇕", "4-4-156"}, new String[]{"≈", "4-4-234"}, new String[]{"≠", "4-4-235"}, new String[]{"≤", "4-4-236"}, new String[]{"≥", "4-4-245"}, new String[]{"∞", "4-4-256"}, new String[]{"√", "4-4-345"}, new String[]{"∑", "4-4-346"}, new String[]{"π", "4-4-356"}, new String[]{"µ", "4-4-1234"}, new String[]{"†", "4-4-1235"}, new String[]{"‡", "4-4-1236"}, new String[]{"$", "5-5-1"}, new String[]{"%", "5-5-12"}, new String[]{"^", "5-5-14"}, new String[]{"&", "5-5-145"}, new String[]{"*", "5-5-15"}, new String[]{"+", "5-5-124"}, new String[]{"=", "5-5-1245"}, new String[]{"/", "5-5-125"}, new String[]{"\\", "5-5-24"}, new String[]{"_", "5-5-245"}, new String[]{"~", "5-5-16"}, new String[]{"«", "5-5-26"}, new String[]{"»", "5-5-35"}, new String[]{"☆", "5-5-136"}, new String[]{"✗", "5-5-146"}, new String[]{"✕", "5-5-156"}, new String[]{"●", "5-5-235"}, new String[]{"○", "5-5-236"}, new String[]{"■", "5-5-256"}, new String[]{"□", "5-5-345"}, new String[]{"◆", "5-5-346"}, new String[]{"◇", "5-5-356"}, new String[]{"♠", "5-5-123"}, new String[]{"♥", "5-5-126"}, new String[]{"♦", "5-5-1345"}, new String[]{"♣", "5-5-1346"}, new String[]{"☐", "5-5-1356"}, new String[]{"☑", "5-5-1456"}, new String[]{"☒", "5-5-1246"}, new String[]{"⚠", "5-5-1256"}, new String[]{"☎", "5-5-2346"}, new String[]{"€", "6-6-1"}, new String[]{"£", "6-6-12"}, new String[]{"¥", "6-6-14"}, new String[]{"©", "6-6-145"}, new String[]{"®", "6-6-15"}, new String[]{"™", "6-6-124"}, new String[]{"°", "6-6-1245"}, new String[]{"±", "6-6-125"}, new String[]{"×", "6-6-24"}, new String[]{"÷", "6-6-245"}, new String[]{"•", "6-6-13"}, new String[]{"…", "6-6-134"}, new String[]{"—", "6-6-1236"}, new String[]{"–", "6-6-26"}, new String[]{"§", "6-6-35"}, new String[]{"¶", "6-6-13456"}, new String[]{"¿", "6-6-236"}, new String[]{"¡", "6-6-235"}, new String[]{"¢", "6-6-234"}, new String[]{"¤", "6-6-136"}, new String[]{"‰", "6-6-146"}, new String[]{"★", "6-6-2456"}, new String[]{"✓", "6-6-1346"}, new String[]{"→", "6-6-135"}, new String[]{"←", "6-6-246"}, new String[]{"↑", "6-6-1246"}, new String[]{"↓", "6-6-156"}, new String[]{"♪", "6-6-1234"}, new String[]{"♫", "6-6-1235"}, new String[]{"⌘", "6-6-2345"}, new String[]{"☀", "6-6-12456"}};
    private static final String[][] ADDITIONAL_SYMBOLS_V2 = {new String[]{"↔", "4-4-123"}, new String[]{"↕", "4-4-124"}, new String[]{"⇐", "4-4-125"}, new String[]{"⇒", "4-4-134"}, new String[]{"⇑", "4-4-136"}, new String[]{"⇓", "4-4-145"}, new String[]{"⇔", "4-4-146"}, new String[]{"⇕", "4-4-156"}, new String[]{"≈", "4-4-234"}, new String[]{"≠", "4-4-235"}, new String[]{"≤", "4-4-236"}, new String[]{"≥", "4-4-245"}, new String[]{"∞", "4-4-256"}, new String[]{"√", "4-4-345"}, new String[]{"∑", "4-4-346"}, new String[]{"π", "4-4-356"}, new String[]{"µ", "4-4-1234"}, new String[]{"†", "4-4-1235"}, new String[]{"‡", "4-4-1236"}, new String[]{"«", "5-5-26"}, new String[]{"»", "5-5-35"}, new String[]{"☆", "5-5-136"}, new String[]{"✗", "5-5-146"}, new String[]{"✕", "5-5-156"}, new String[]{"●", "5-5-235"}, new String[]{"○", "5-5-236"}, new String[]{"■", "5-5-256"}, new String[]{"□", "5-5-345"}, new String[]{"◆", "5-5-346"}, new String[]{"◇", "5-5-356"}, new String[]{"♠", "5-5-123"}, new String[]{"♥", "5-5-126"}, new String[]{"♦", "5-5-1345"}, new String[]{"♣", "5-5-1346"}, new String[]{"☐", "5-5-1356"}, new String[]{"☑", "5-5-1456"}, new String[]{"☒", "5-5-1246"}, new String[]{"⚠", "5-5-1256"}, new String[]{"☎", "5-5-2346"}, new String[]{"♪", "6-6-1234"}, new String[]{"♫", "6-6-1235"}, new String[]{"⌘", "6-6-2345"}, new String[]{"☀", "6-6-12456"}};

    public static int removeDefaultSymbols(Map map) {
        if (map != null) {
            return removeSymbolsFromMap(map, DEFAULT_SYMBOLS) + removeSymbolsFromMap(map, ADDITIONAL_SYMBOLS_V2);
        }
        return 0;
    }

    private static int removeSymbolsFromMap(Map map, String[][] strArr) {
        String str;
        String str2;
        Object obj;
        if (map == null || strArr == null) {
            return 0;
        }
        int i = 0;
        for (String[] strArr2 : strArr) {
            if (strArr2 != null && strArr2.length >= 2 && (str = strArr2[0]) != null && (str2 = strArr2[1]) != null && (obj = map.get(str)) != null && str2.equals(obj)) {
                map.remove(str);
                i++;
            }
        }
        return i;
    }

    public static int seedAdditionalSymbolsV2(Map map) {
        return 0;
    }

    public static int seedDefaultSymbols(Map map) {
        return 0;
    }

    public BrailleSequenceController(BrailleKeyboardService brailleKeyboardService) {
        this.service = brailleKeyboardService;
    }

    public static String normalizeMapping(String str) {
        if (str == null) {
            return "";
        }
        String trim = str.trim();
        if (trim.length() == 0) {
            return "";
        }
        if (trim.indexOf(45) < 0) {
            return normalizeChord(trim);
        }
        String[] split = trim.split("-", -1);
        if (split.length < 3 || split.length > 32) {
            return "";
        }
        String normalizeChord = normalizeChord(split[0]);
        String normalizeChord2 = normalizeChord(split[1]);
        if ((!normalizeChord.equals("4") && !normalizeChord.equals("5")) || !normalizeChord.equals(normalizeChord2)) {
            return "";
        }
        StringBuilder append = new StringBuilder(normalizeChord).append('-').append(normalizeChord2);
        for (int i = 2; i < split.length; i++) {
            String normalizeChord3 = normalizeChord(split[i]);
            if (normalizeChord3.length() == 0) {
                return "";
            }
            append.append('-').append(normalizeChord3);
        }
        return append.toString();
    }

    private static int seedSymbols(Map<Object, Object> map, String[][] strArr) {
        boolean z;
        int i = 0;
        for (String[] strArr2 : strArr) {
            String str = strArr2[1];
            if (!str.startsWith("4-") && !str.startsWith("5-") && !str.startsWith("6-") && !map.containsKey(strArr2[0])) {
                Iterator<Object> it = map.values().iterator();
                while (true) {
                    if (!it.hasNext()) {
                        z = false;
                        break;
                    }
                    if (strArr2[1].equals(it.next())) {
                        z = true;
                        break;
                    }
                }
                if (!z) {
                    map.put(strArr2[0], strArr2[1]);
                    i++;
                }
            }
        }
        return i;
    }

        public static String speechLabelFor(String str) {
        if (str == null) {
            return null;
        }
        switch (str) {
            case "\u00a3": return "b\u1ea3ng Anh";
            case "\u00a5": return "y\u00ean Nh\u1eadt";
            case "\u00a9": return "b\u1ea3n quy\u1ec1n";
            case "\u00ae": return "\u0111\u00e3 \u0111\u0103ng k\u00fd";
            case "\u2122": return "nh\u00e3n hi\u1ec7u";
            case "\u00b0": return "\u0111\u1ed9";
            case "\u00b1": return "c\u1ed9ng tr\u1eeb";
            case "\u00d7": return "nh\u00e2n";
            case "\u00f7": return "chia";
            case "\u2022": return "d\u1ea5u \u0111\u1ea7u d\u00f2ng";
            case "\u2026": return "d\u1ea5u ba ch\u1ea5m";
            case "\u2014": return "g\u1ea1ch ngang d\u00e0i";
            case "\u2013": return "g\u1ea1ch ngang ng\u1eafn";
            case "\u00a7": return "k\u00fd hi\u1ec7u m\u1ee5c";
            case "\u00b6": return "k\u00fd hi\u1ec7u \u0111o\u1ea1n";
            case "\u00bf": return "d\u1ea5u h\u1ecfi m\u1edf";
            case "\u00a1": return "d\u1ea5u ch\u1ea5m than m\u1edf";
            case "\u00a2": return "xu";
            case "\u00a4": return "k\u00fd hi\u1ec7u ti\u1ec1n t\u1ec7";
            case "\u2030": return "ph\u1ea7n ngh\u00ecn";
            case "\u2605": return "ng\u00f4i sao";
            case "\u2713": return "d\u1ea5u t\u00edch";
            case "\u2192": return "m\u0169i t\u00ean sang ph\u1ea3i";
            case "\u2190": return "m\u0169i t\u00ean sang tr\u00e1i";
            case "\u2191": return "m\u0169i t\u00ean l\u00ean";
            case "\u2193": return "m\u0169i t\u00ean xu\u1ed1ng";
            case "\u2194": return "m\u0169i t\u00ean tr\u00e1i ph\u1ea3i";
            case "\u2195": return "m\u0169i t\u00ean l\u00ean xu\u1ed1ng";
            case "\u21d0": return "m\u0169i t\u00ean k\u00e9p sang tr\u00e1i";
            case "\u21d2": return "m\u0169i t\u00ean k\u00e9p sang ph\u1ea3i";
            case "\u21d1": return "m\u0169i t\u00ean k\u00e9p l\u00ean";
            case "\u21d3": return "m\u0169i t\u00ean k\u00e9p xu\u1ed1ng";
            case "\u21d4": return "m\u0169i t\u00ean k\u00e9p hai chi\u1ec1u";
            case "\u21d5": return "m\u0169i t\u00ean k\u00e9p l\u00ean xu\u1ed1ng";
            case "\u2248": return "x\u1ea5p x\u1ec9 b\u1eb1ng";
            case "\u2260": return "kh\u00e1c";
            case "\u2264": return "nh\u1ecf h\u01a1n ho\u1eb7c b\u1eb1ng";
            case "\u2265": return "l\u1edbn h\u01a1n ho\u1eb7c b\u1eb1ng";
            case "\u221e": return "v\u00f4 c\u1ef1c";
            case "\u221a": return "c\u0103n b\u1eadc hai";
            case "\u2211": return "t\u1ed5ng";
            case "\u03c0": return "pi";
            case "\u00b5": return "micr\u00f4";
            case "\u2020": return "d\u1ea5u th\u1eadp";
            case "\u2021": return "d\u1ea5u th\u1eadp k\u00e9p";
            case "\u266a": return "n\u1ed1t nh\u1ea1c";
            case "\u266b": return "hai n\u1ed1t nh\u1ea1c";
            case "\u2318": return "ph\u00edm l\u1ec7nh";
            case "\u2600": return "m\u1eb7t tr\u1eddi";
            case "\u00ab": return "ngo\u1eb7c k\u00e9p m\u1edf";
            case "\u00bb": return "ngo\u1eb7c k\u00e9p \u0111\u00f3ng";
            case "\u2606": return "ng\u00f4i sao r\u1ed7ng";
            case "\u2717": return "d\u1ea5u nh\u00e2n";
            case "\u2715": return "d\u1ea5u ch\u00e9o";
            case "\u25cf": return "h\u00ecnh tr\u00f2n \u0111en";
            case "\u25cb": return "h\u00ecnh tr\u00f2n r\u1ed7ng";
            case "\u25a0": return "h\u00ecnh vu\u00f4ng \u0111en";
            case "\u25a1": return "h\u00ecnh vu\u00f4ng r\u1ed7ng";
            case "\u25c6": return "h\u00ecnh thoi \u0111en";
            case "\u25c7": return "h\u00ecnh thoi r\u1ed7ng";
            case "\u2660": return "b\u00edch";
            case "\u2665": return "c\u01a1";
            case "\u2666": return "r\u00f4";
            case "\u2663": return "t\u00e9p";
            case "\u2610": return "\u00f4 ch\u01b0a \u0111\u00e1nh d\u1ea5u";
            case "\u2611": return "\u00f4 \u0111\u00e3 \u0111\u00e1nh d\u1ea5u";
            case "\u2612": return "\u00f4 \u0111\u00e1nh d\u1ea5u ch\u00e9o";
            case "\u26a0": return "c\u1ea3nh b\u00e1o";
            case "\u260e": return "\u0111i\u1ec7n tho\u1ea1i";
            default: return null;
        }
    }

    private static String normalizeChord(String chord) {
        if (chord == null) {
            return "";
        }
        boolean[] present = new boolean[7];
        for (int i = 0; i < chord.length(); i++) {
            char ch = chord.charAt(i);
            if (ch < '1' || ch > '6') {
                return "";
            }
            present[ch - '0'] = true;
        }
        StringBuilder out = new StringBuilder();
        for (int dot = 1; dot <= 6; dot++) {
            if (present[dot]) {
                out.append(dot);
            }
        }
        return out.toString();
    }

    private boolean isPrefixChord(String str) {
        boolean equals = "4".equals(str);
        return !equals ? "5".equals(str) : equals;
    }

    private boolean hasLongerMapping(String str, Map<?, ?> map) {
        if (map == null) {
            return false;
        }
        for (Object obj : map.values()) {
            if ((obj instanceof String) && ((String) obj).startsWith(str + "-")) {
                return true;
            }
        }
        return false;
    }

    private String exactMapping(String str, Map<?, ?> map) {
        if (map == null) {
            return null;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object value = entry.getValue();
            if ((value instanceof String) && str.equals(value) && (entry.getKey() instanceof String)) {
                return (String) entry.getKey();
            }
        }
        return null;
    }

    private void armTimeout(long j) {
        this.handler.removeCallbacks(this);
        this.handler.postDelayed(this, j);
    }

    private void clearState() {
        this.handler.removeCallbacks(this);
        this.lastPrefix = null;
        this.lastPrefixAt = 0L;
        this.activeKey = null;
        this.lastExactChar = null;
    }

    public boolean accept(String str, Map<?, ?> map) {
        this.mappings = map;
        long uptimeMillis = SystemClock.uptimeMillis();
        if (this.activeKey != null) {
            String str2 = this.activeKey + "-" + str;
            if (!hasLongerMapping(str2, this.mappings) && exactMapping(str2, this.mappings) == null) {
                String str3 = this.lastExactChar;
                clearState();
                if (str3 != null) {
                    this.service.commitCustomSequenceForSequence(str3);
                }
                return false;
            }
            this.activeKey = str2;
            String exactMapping = exactMapping(str2, this.mappings);
            if (exactMapping != null) {
                this.lastExactChar = exactMapping;
            }
            if (exactMapping != null && !hasLongerMapping(str2, this.mappings)) {
                clearState();
                this.service.commitCustomSequenceForSequence(exactMapping);
                return true;
            }
            if (this.lastExactChar != null) {
                armTimeout(1000L);
            } else {
                this.handler.removeCallbacks(this);
            }
            return true;
        }
        String str4 = this.lastPrefix;
        if (str4 != null) {
            long j = uptimeMillis - this.lastPrefixAt;
            this.lastPrefix = null;
            this.lastPrefixAt = 0L;
            String str5 = str4 + "-" + str;
            if (str4.equals(str) && j <= this.service.getBranchPrefixWindowMs() && hasLongerMapping(str5, this.mappings) && this.service.rollbackLastPrefixChordForSequence()) {
                this.handler.removeCallbacks(this);
                this.activeKey = str5;
                String exactMapping2 = exactMapping(str5, this.mappings);
                this.lastExactChar = exactMapping2;
                if (exactMapping2 != null) {
                    armTimeout(1000L);
                }
                return true;
            }
        }
        if (!isPrefixChord(str) || !hasLongerMapping(str + "-" + str, this.mappings)) {
            return false;
        }
        this.service.processSinglePrefixChordForSequence(str);
        this.lastPrefix = str;
        this.lastPrefixAt = uptimeMillis;
        return true;
    }

    @Override // java.lang.Runnable
    public void run() {
        if (this.activeKey != null) {
            String str = this.lastExactChar;
            clearState();
            if (str != null) {
                this.service.commitCustomSequenceForSequence(str);
            }
        }
    }

    public void cancel() {
        clearState();
    }
}
