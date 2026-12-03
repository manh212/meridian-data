package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import java.util.List;
import java.util.Map;

final class MultiSwipe {
    private static final String ENABLED = "enable_simultaneous_swipe";
    private static final String BY_DOTS_ENABLED = "enable_simultaneous_dot_swipe";
    private static final String LONG_DOT_PREFIX = "LONG_MULTIDOT_";
    private static final float LONG_SWIPE_DISTANCE_DP = 150;
    private static final String BY_DOTS_PREFIX = "MULTIDOT_";
    private static final String[] DOT_14_ACTIONS = {
        "MOVE_LINE_START", "MOVE_LINE_END", "READ_LINE", "SELECT_TABLE_MODE"
    };
    private static final String PREFIX = "MULTI_";
    private static final String[] DIRECTIONS = {"LEFT", "RIGHT", "UP", "DOWN"};
    private static final String[] DIRECTION_NAMES = {"sang trái", "sang phải", "lên", "xuống"};
    private static final String[][] ACTIONS = {
        {"MOVE_WORD_PREV", "MOVE_WORD_NEXT", "MOVE_LINE_PREV", "MOVE_LINE_NEXT"},
        {"MOVE_START", "MOVE_END", "READ_LINE", "UNDO_LAST_EDIT"}
    };

    interface Trace {
        int pointerId();
        int startDot();
        float startX();
        float startY();
        long startTime();
    }

    static boolean enabled(Context context) {
        return SettingRead.getBoolean(TableMode.prefs(context), ENABLED, false);
    }

    static boolean byDotsEnabled(Context context) {
        return SettingRead.getBoolean(TableMode.prefs(context), BY_DOTS_ENABLED, false);
    }

    static boolean isLongDotKey(String key) {
        return key.startsWith(LONG_DOT_PREFIX);
    }

    static boolean isDotKey(String key) {
        return key.startsWith(BY_DOTS_PREFIX) || isLongDotKey(key);
    }

    static boolean isKey(String key) {
        return key.startsWith(PREFIX) || (key.startsWith("GLOBAL_") && key.endsWith("_2"));
    }

    static void addOption(Context context, LinearLayout layout) {
        addOption(context, layout, ENABLED, "Vuốt đồng thời theo số ngón", enabled(context));
        addOption(context, layout, BY_DOTS_ENABLED, "Vuốt đồng thời theo tổ hợp chấm",
            byDotsEnabled(context));
    }

    private static void addOption(Context context, LinearLayout layout, String setting,
            String title, boolean enabled) {
        CheckBox box = new CheckBox(context);
        box.setText(title);
        box.setChecked(enabled);
        OptionSpeech.attach(box, (button, checked) ->
            TableMode.prefs(context).edit().putBoolean(setting, checked).apply());
        layout.addView(box);
    }

    private static String key(int count, String direction) {
        return count == 2 ? "GLOBAL_" + direction + "_2" : PREFIX + count + "_" + direction;
    }

    private static String dots(int mask, String separator) {
        StringBuilder label = new StringBuilder();
        for (int dot = 1; dot <= 8; dot++) {
            if ((mask & (1 << (dot - 1))) == 0) continue;
            if (label.length() > 0) label.append(separator);
            label.append(dot);
        }
        return label.toString();
    }

    private static String dotKey(String dots, String direction) {
        return BY_DOTS_PREFIX + dots + "_" + direction;
    }

    static void addNames(Map<String, String> names) {
        for (int count = 2; count <= 3; count++) {
            for (int direction = 0; direction < DIRECTIONS.length; direction++) {
                names.put(key(count, DIRECTIONS[direction]),
                    "Vuốt đồng thời " + count + " ngón " + DIRECTION_NAMES[direction]);
            }
        }
        for (int count = 2; count <= 3; count++) {
            for (int mask = 1; mask < 256; mask++) {
                if (Integer.bitCount(mask) != count) continue;
                String dots = dots(mask, "");
                String label = "Vuốt đồng thời chấm " + dots(mask, " + ") + " ";
                for (int direction = 0; direction < DIRECTIONS.length; direction++) {
                    String suffix = dots + "_" + DIRECTIONS[direction];
                    names.put(BY_DOTS_PREFIX + suffix, label + DIRECTION_NAMES[direction]);
                    names.put(LONG_DOT_PREFIX + suffix, "Vuốt dài đồng thời chấm "
                        + dots(mask, " + ") + " " + DIRECTION_NAMES[direction]);
                }
            }
        }
    }

    static void addDefaults(Map<String, String> assignments) {
        for (int direction = 0; direction < DIRECTIONS.length; direction++) {
            for (int count = 2; count <= 3; count++) {
                assignments.put(key(count, DIRECTIONS[direction]), ACTIONS[count - 2][direction]);
            }
            assignments.put(dotKey("14", DIRECTIONS[direction]), DOT_14_ACTIONS[direction]);
        }
    }

    static String action(SharedPreferences preferences, String key) {
        String fallback = "NONE";
        if (isKey(key)) {
            for (int count = 2; count <= 3; count++) {
                for (int direction = 0; direction < DIRECTIONS.length; direction++) {
                    if (key(count, DIRECTIONS[direction]).equals(key)) {
                        fallback = ACTIONS[count - 2][direction];
                    }
                }
            }
        }
        if (key.startsWith(BY_DOTS_PREFIX + "14_")) {
            for (int direction = 0; direction < DIRECTIONS.length; direction++) {
                if (dotKey("14", DIRECTIONS[direction]).equals(key)) {
                    fallback = DOT_14_ACTIONS[direction];
                    break;
                }
            }
        }
        return SettingRead.getString(preferences, "ges_" + key, fallback);
    }

    static String recognize(Context context, List<? extends Trace> traces, MotionEvent event) {
        int count = traces.size();
        if (count < 2 || count > 3 || count != event.getPointerCount()) return null;
        boolean byCount = enabled(context);
        boolean byDots = byDotsEnabled(context);
        if (!byCount && !byDots) return null;
        int dotLimit = byDots && EightDotMode.isEnabled(context) ? 8 : 6;
        int mask = 0;
        float density = context.getResources().getDisplayMetrics().density;
        long firstTime = traces.get(0).startTime();
        String commonDirection = null;
        boolean longSwipe = byDots && LongSwipeSettings.isEnabled(context);
        for (Trace trace : traces) {
            int index = event.findPointerIndex(trace.pointerId());
            long delay = trace.startTime() - firstTime;
            if (index < 0 || delay < 0 || delay > 220) return null;
            float dx = event.getX(index) - trace.startX();
            float dy = event.getY(index) - trace.startY();
            String direction = direction(dx, dy, density);
            if (direction == null || (commonDirection != null && !commonDirection.equals(direction))) {
                return null;
            }
            commonDirection = direction;
            longSwipe = longSwipe && Math.max(Math.abs(dx), Math.abs(dy))
                >= LONG_SWIPE_DISTANCE_DP * density;
            if (byDots) {
                int dot = trace.startDot();
                if (dot >= 1 && dot <= dotLimit) mask |= 1 << (dot - 1);
            }
        }
        if (byDots && Integer.bitCount(mask) == count) {
            String dots = dots(mask, "");
            SharedPreferences preferences = TableMode.prefs(context);
            if (longSwipe) {
                String longKey = LONG_DOT_PREFIX + dots + "_" + commonDirection;
                if (!"NONE".equals(action(preferences, longKey))) return longKey;
            }
            String specific = dotKey(dots, commonDirection);
            if (!byCount || !"NONE".equals(action(preferences, specific))) {
                return specific;
            }
        }
        return byCount ? key(count, commonDirection) : null;
    }

    static String direction(float dx, float dy, float density) {
        float horizontal = Math.abs(dx);
        float vertical = Math.abs(dy);
        float dominant = Math.max(horizontal, vertical);
        if (!(dominant >= 60 * density && dominant >= 1.25f * Math.min(horizontal, vertical))) {
            return null;
        }
        return horizontal > vertical ? (dx > 0 ? "RIGHT" : "LEFT") : (dy > 0 ? "DOWN" : "UP");
    }
}
