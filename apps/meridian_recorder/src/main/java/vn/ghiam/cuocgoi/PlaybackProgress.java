package vn.ghiam.cuocgoi;

import android.content.Context;
import android.view.accessibility.AccessibilityEvent;
import android.widget.SeekBar;
import android.widget.TextView;

/** Only the visible clock and slider move. User seeks and the read-time action announce once. */
final class PlaybackProgress extends SeekBar {
    PlaybackProgress(Context context) {
        super(context);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_NONE);
    }

    void tick(long position, long total) {
        if (isPressed()) return;
        int next = total > 0 ? (int) (Math.min(total, Math.max(0, position)) * getMax() / total) : 0;
        if (next != getProgress()) setProgress(next);
    }

    static String spoken(long position, long total) {
        if (total <= 0) return "Chưa có thời gian phát";
        return time(Math.min(total, Math.max(0, position))) + " trên " + time(total);
    }

    private static String time(long ms) {
        long seconds = ms / 1000;
        return (seconds >= 3600 ? seconds / 3600 + " giờ " : "")
            + (seconds >= 60 ? seconds / 60 % 60 + " phút " : "") + seconds % 60 + " giây";
    }

    @Override public void sendAccessibilityEventUnchecked(AccessibilityEvent event) {
        // Android can post progress events after setProgress() returns. A flag during the setter
        // cannot suppress those delayed ticks. Explicit changes use a spoken time, not a percent.
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_SELECTED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return;
        super.sendAccessibilityEventUnchecked(event);
    }

    static final class Clock extends TextView {
        Clock(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_NONE);
        }

        @Override public void sendAccessibilityEventUnchecked(AccessibilityEvent event) {
            int type = event.getEventType();
            if (type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
                    || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    || type == AccessibilityEvent.TYPE_VIEW_SELECTED) return;
            super.sendAccessibilityEventUnchecked(event);
        }
    }
}
