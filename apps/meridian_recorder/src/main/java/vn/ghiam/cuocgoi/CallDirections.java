package vn.ghiam.cuocgoi;

import android.Manifest;
import android.app.Notification;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import android.view.accessibility.AccessibilityEvent;
import java.util.HashMap;
import java.util.Map;

/** Uses only Meridian's existing events and permissions. Never inspect chat, titles or caller identity. */
final class CallDirections {
    private static final CallDirectionPolicy.PhoneState phone = new CallDirectionPolicy.PhoneState();
    private static final Map<String, Evidence> notices = new HashMap<>();
    private static final long MAX_AGE = 120000;
    private static long observedAt;
    private static boolean live;
    private static final class Evidence {
        final long at;
        final int direction;
        Evidence(int direction, long now) { this.direction = direction; at = now; }
    }

    static int filter(Context context) {
        return CallDirectionPolicy.safeFilter(context.getSharedPreferences("recorder", 0)
                .getInt(CallDirectionPolicy.KEY, 0));
    }

    static void notice(Context context, AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
                || event.getPackageName() == null || filter(context) == 0) return;
        try {
            Object payload = event.getParcelableData();
            if (!(payload instanceof Notification)) return;
            Notification n = (Notification) payload;
            if (n.extras == null || (!Notification.CATEGORY_CALL.equals(n.category)
                    && !String.valueOf(n.extras.getString("android.template")).contains("CallStyle"))) return;
            StringBuilder status = new StringBuilder();
            for (String key : new String[]{Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT}) {
                CharSequence value = n.extras.getCharSequence(key);
                if (value != null) status.append(value).append(' ');
            }
            String pkg = event.getPackageName().toString();
            String text = status.toString();
            synchronized (CallDirections.class) {
                if (CallDirectionPolicy.terminal(text)) { notices.remove(pkg); return; }
                int direction = CallDirectionPolicy.notificationDirection(n.extras.getInt("android.callType", 0), text);
                if (direction != CallDirectionPolicy.UNKNOWN) notices.put(pkg, new Evidence(direction, SystemClock.elapsedRealtime()));
            }
        } catch (RuntimeException ignored) { /* Optional, not all Android builds deliver call metadata. */ }
    }

    static synchronized void reset() {
        phone.reset();
        notices.clear();
        live = false;
        observedAt = 0;
    }

    // Sample along with the existing call monitor. No long-lived telephony callback
    // retaining an obsolete plugin after an update. A first OFFHOOK is not proof of direction.
    @SuppressWarnings("deprecation")
    static synchronized void observe(Context c, int mode) {
        if (filter(c) == 0) { reset(); return; }
        long now = SystemClock.elapsedRealtime();
        if (observedAt != 0 && now - observedAt > 5000) {
            phone.reset();
            notices.values().removeIf(e -> e.at <= observedAt);
        }
        observedAt = now;
        boolean active = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION;
        if (live && !active) notices.clear();
        live = active;
        notices.values().removeIf(e -> now - e.at > MAX_AGE);
        try {
            if (c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
                if (tm != null) { phone.update(tm.getCallState()); return; }
            }
        } catch (RuntimeException ignored) {}
        phone.reset();
    }

    static synchronized boolean allowed(Context c, String pkg) {
        int selected = filter(c);
        if (selected == 0) return true;
        AudioManager manager = (AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        int mode = manager == null ? AudioManager.MODE_NORMAL : manager.getMode();
        observe(c, mode);
        int direction = CallDirectionPolicy.UNKNOWN;
        if (mode == AudioManager.MODE_IN_CALL) direction = phone.direction();
        if (pkg == null || pkg.isEmpty()) pkg = MeridianCallMonitor.activePackage;
        Evidence evidence = notices.get(pkg);
        if (live && evidence != null && direction == CallDirectionPolicy.UNKNOWN) direction = evidence.direction;
        return CallDirectionPolicy.allows(selected, direction);
    }

    private CallDirections() {}
}
