package com.khiemthi.dienthoai;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;

/**
 * Keypad keys that type either with a normal activation (double-tap under TalkBack)
 * or, in "một chạm" mode, as soon as the finger exploring the screen is lifted over a key.
 */
final class KeyTouch {
    private KeyTouch() {}

    static boolean exploring(Context c) {
        AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return am != null && am.isEnabled() && am.isTouchExplorationEnabled();
    }

    static boolean oneTouch(Context c) { return Prefs.integer(c, Prefs.KEY_INPUT) == 1; }

    /** Wires a key: press runs on click, or on lift in one-touch mode. */
    static void attach(View key, Runnable press) {
        key.setOnClickListener(v -> {
            // in one-touch mode with TalkBack, lifting the finger already typed the key; a double-tap would type it twice
            if (oneTouch(v.getContext()) && exploring(v.getContext())) return;
            press.run();
        });
        key.setOnHoverListener((v, e) -> {
            if (e.getAction() != MotionEvent.ACTION_HOVER_EXIT || !oneTouch(v.getContext())) return false;
            float x = e.getX(), y = e.getY();
            boolean inside = x >= 0 && y >= 0 && x < v.getWidth() && y < v.getHeight();
            Object last = v.getTag(PhoneIds.KEY_LAST_LIFT);
            long now = SystemClock.uptimeMillis();
            if (inside && (!(last instanceof Long) || now - (Long) last > 150)) {
                v.setTag(PhoneIds.KEY_LAST_LIFT, now);
                press.run();
            }
            return false;   // TalkBack still reads the key while the finger moves
        });
    }
}
