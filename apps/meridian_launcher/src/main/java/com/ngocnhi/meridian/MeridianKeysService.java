package com.ngocnhi.meridian;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.service.notification.StatusBarNotification;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import com.google.android.accessibility.talkback.appstore.MeridianLauncherRuntime;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Runtime service for Meridian Launcher's multi-step macro recording and playback.
 * Floating keys have been merged directly into Meridian's core screen reader.
 */
public class MeridianKeysService extends ContextWrapper implements MeridianLauncherRuntime {
    private AccessibilityService reader;
    private Vibrator vibrator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    public MeridianKeysService(Context context) {
        super(context);
    }

    private AccessibilityNodeInfo getRootInActiveWindow() {
        return reader == null ? null : reader.getRootInActiveWindow();
    }

    private List<AccessibilityWindowInfo> getWindows() {
        return reader == null ? Collections.emptyList() : reader.getWindows();
    }

    @Override
    public void connect(
            AccessibilityService service,
            ComponentName launcher,
            SharedPreferences preferences,
            Supplier<List<StatusBarNotification>> notificationSource) {
        reader = service;
        prefs = preferences;
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        stopWaitTicks();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && recPkg != null) {
            onRecordEvent(event);
        }
    }

    @Override
    public void disconnect() {
        playToken++;
        recPkg = null;
        stopWaitTicks();
        handler.removeCallbacksAndMessages(null);
        reader = null;
    }

    private void buzz(long ms) {
        try {
            if (vibrator != null) vibrator.vibrate(ms);
        } catch (Exception ignored) {
        }
    }

    private void speak(String text) {
        if (text == null || text.isEmpty()) return;
        try {
            AccessibilityManager am = (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null && am.isEnabled()) {
                AccessibilityEvent ev = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT);
                ev.setPackageName(getPackageName());
                ev.getText().add(text);
                am.sendAccessibilityEvent(ev);
            }
        } catch (Exception ignored) {
        }
    }

    private static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").replace('đ', 'd').replace("-", "").trim();
    }

    private static String nodeLabel(AccessibilityNodeInfo n) {
        CharSequence d = n.getContentDescription();
        CharSequence t = n.getText();
        String s = (d != null && d.length() > 0) ? d.toString() : (t != null ? t.toString() : "");
        return s.trim();
    }

    private static String rowText(AccessibilityNodeInfo row) {
        StringBuilder sb = new StringBuilder(nodeLabel(row));
        for (int i = 0; i < row.getChildCount(); i++) {
            AccessibilityNodeInfo ch = row.getChild(i);
            if (ch != null) {
                sb.append(' ').append(nodeLabel(ch));
                ch.recycle();
            }
        }
        return sb.toString();
    }

    // =====================================================================
    //  GHI THAO TÁC VÀ BẤM HỘ (TÁC VỤ NHIỀU BƯỚC)
    // =====================================================================

    private String recPkg = null;
    private String recName = null;
    private final List<String> recSteps = new ArrayList<>();
    private long recStart = 0;

    @Override
    public void startRecording(String pkg, String name) {
        handler.removeCallbacks(recTimeout);
        recPkg = pkg;
        recName = name;
        recSteps.clear();
        recStart = SystemClock.uptimeMillis();
        handler.postDelayed(recTimeout, 5 * 60 * 1000);
        handler.postDelayed(
                () -> speak("Bắt đầu ghi. Chạm đúp lần lượt các nút. Xong thì nhấn Home"),
                1500);
    }

    private final Runnable recTimeout = () -> {
        if (recPkg != null) finishRecording();
    };

    private void onRecordEvent(AccessibilityEvent e) {
        String pkg = String.valueOf(e.getPackageName());
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED && recPkg.equals(pkg)) {
            AccessibilityNodeInfo n = e.getSource();
            String id = "";
            String label = "";
            if (n != null) {
                try {
                    if (n.isPassword() || n.isEditable()) return;
                    id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
                    label = nodeLabel(n);
                    if (label.length() == 0) label = rowText(n).trim();
                } finally {
                    n.recycle();
                }
            }
            if (label.length() == 0) {
                CharSequence d = e.getContentDescription();
                if (d != null) label = d.toString();
                else if (!e.getText().isEmpty()) label = String.valueOf(e.getText().get(0));
            }
            if (id.length() == 0 && label.length() == 0) return;
            label = label.replace('\u001E', ' ').replace('\u001F', ' ').replace('\n', ' ').trim();
            if (label.length() > 60) label = label.substring(0, 60);
            if (recSteps.size() >= 100) {
                finishRecording();
                return;
            }
            recSteps.add(id + "\u001F" + label);
            buzz(20);
            final String say =
                    "Bước " + recSteps.size() + ", " + (label.length() > 0 ? label : "nút không có tên");
            handler.postDelayed(() -> speak(say), 700);
            return;
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && SystemClock.uptimeMillis() - recStart > 2500
                && (getPackageName().equals(pkg) || isHomePackage(pkg))) {
            finishRecording();
        }
    }

    private boolean isHomePackage(String pkg) {
        try {
            Intent h = new Intent(Intent.ACTION_MAIN);
            h.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    private void finishRecording() {
        handler.removeCallbacks(recTimeout);
        String pkg = recPkg;
        String name = recName;
        recPkg = null;
        if (pkg == null) return;
        StringBuilder sb = new StringBuilder();
        for (String st : recSteps) {
            if (sb.length() > 0) sb.append('\u001E');
            sb.append(st);
        }
        recSteps.clear();
        if (prefs != null) {
            prefs.edit().putString("rec_pending", pkg + "\u001D" + name + "\u001D" + sb).apply();
        }
    }

    // ----- Bấm hộ -----

    private int playToken = 0;

    private boolean launchFor(String pkg, String cls, boolean fresh) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(pkg, cls);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | (fresh ? Intent.FLAG_ACTIVITY_CLEAR_TASK : Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void playMacro(final String pkg, final String cls, final String name, String payload) {
        final String[] steps = payload.split("\u001E");
        final int token = ++playToken;
        startWaitTicks(token);
        if (!launchFor(pkg, cls, false)) {
            cancelMacro();
            speak("Không mở được ứng dụng");
            return;
        }
        handler.postDelayed(new Runnable() {
            int i = 0;
            boolean relaunched = false;
            long stepStart = SystemClock.uptimeMillis();

            @Override
            public void run() {
                if (token != playToken) return;
                if (i >= steps.length) return;
                String[] f = steps[i].split("\u001F", -1);
                String id = f.length > 0 ? f[0] : "";
                String label = f.length > 1 ? f[1] : "";
                AccessibilityNodeInfo n = findStepNode(pkg, id, label);
                if (n == null && i == 0 && !relaunched
                        && SystemClock.uptimeMillis() - stepStart > 1200
                        && isPkgOnScreen(pkg)) {
                    relaunched = true;
                    launchFor(pkg, cls, true);
                    stepStart = SystemClock.uptimeMillis();
                    handler.postDelayed(this, 150);
                    return;
                }
                if (n == null) {
                    if (SystemClock.uptimeMillis() - stepStart < 8000) {
                        handler.postDelayed(this, 120);
                        return;
                    }
                    playToken++;
                    stopWaitTicks();
                    final String msg = "Không tìm thấy nút "
                            + (label.length() > 0 ? label : "bước " + (i + 1)) + ", đã dừng";
                    handler.postDelayed(() -> speak(msg), 300);
                    return;
                }
                AccessibilityNodeInfo c = n;
                int up = 0;
                while (c != null && !c.isClickable() && up++ < 5) c = c.getParent();
                if (c == null) c = n;
                c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                i++;
                stepStart = SystemClock.uptimeMillis();
                if (i < steps.length) {
                    handler.postDelayed(this, 250);
                } else {
                    playToken++;
                    handler.postDelayed(MeridianKeysService.this::stopWaitTicks, 350);
                }
            }
        }, 250);
    }

    private boolean isPkgOnScreen(String pkg) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        return r != null && pkg.equals(String.valueOf(r.getPackageName()));
    }

    public void cancelMacro() {
        playToken++;
        stopWaitTicks();
    }

    // ----- Tiếng "tích" chờ -----

    private ToneGenerator waitTone;
    private Runnable waitTick;

    private void startWaitTicks(final int token) {
        stopWaitTicks();
        try {
            waitTone = new ToneGenerator(AudioManager.STREAM_MUSIC, 35);
        } catch (Exception e) {
            waitTone = null;
            return;
        }
        waitTick = new Runnable() {
            @Override
            public void run() {
                if (token != playToken) return;
                try {
                    if (!LauncherThemeSounds.play("launcher_macro_wait") && waitTone != null) {
                        waitTone.startTone(ToneGenerator.TONE_PROP_BEEP, 40);
                    }
                } catch (Exception ignored) {
                }
                handler.postDelayed(this, 1500);
            }
        };
        handler.post(waitTick);
    }

    private void stopWaitTicks() {
        if (waitTick != null) handler.removeCallbacks(waitTick);
        waitTick = null;
        if (waitTone != null) {
            try {
                waitTone.release();
            } catch (Exception ignored) {
            }
            waitTone = null;
        }
    }

    private AccessibilityNodeInfo findStepNode(String pkg, String id, String label) {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && pkg.equals(String.valueOf(r.getPackageName()))) roots.add(r);
            }
        } catch (Exception ignored) {
        }
        AccessibilityNodeInfo ar = getRootInActiveWindow();
        if (ar != null && pkg.equals(String.valueOf(ar.getPackageName()))) roots.add(ar);
        String want = norm(label);
        for (AccessibilityNodeInfo root : roots) {
            if (id.length() > 0) {
                List<AccessibilityNodeInfo> byId = root.findAccessibilityNodeInfosByViewId(id);
                if (byId != null && !byId.isEmpty()) {
                    if (byId.size() == 1 || want.length() == 0) {
                        if (byId.get(0).isVisibleToUser()) return byId.get(0);
                    }
                    for (AccessibilityNodeInfo n : byId) {
                        if (n.isVisibleToUser() && norm(nodeLabel(n)).equals(want)) return n;
                    }
                }
            }
            if (want.length() > 0) {
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.add(root);
                int guard = 0;
                while (!q.isEmpty() && guard++ < 5000) {
                    AccessibilityNodeInfo n = q.poll();
                    if (n == null) continue;
                    for (int k = 0; k < n.getChildCount(); k++) q.add(n.getChild(k));
                    if (n.isVisibleToUser() && norm(nodeLabel(n)).equals(want)) return n;
                }
            }
        }
        return null;
    }
}
