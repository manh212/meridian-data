package com.ngocnhi.meridian;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Compatibility fallback runtime for Meridian Launcher's multi-step macro shortcuts.
 * On current Meridian hosts, LauncherRuntimeBridge routes RECORD and PLAY directly to the core
 * TapTextSequenceRunner; this class preserves backwards compatibility for older hosts with the
 * same auto-scroll, clean-title recording, and gesture-click fallback improvements.
 */
public class MeridianKeysService extends ContextWrapper implements MeridianLauncherRuntime {
    private static final int MAX_FORWARD_SCROLLS = 8;
    private static final int MAX_BACKWARD_SCROLLS = 6;
    private static final long SCROLL_SETTLE_MS = 500L;
    private static final long CLICK_DEDUP_MS = 350L;

    private AccessibilityService reader;
    private Vibrator vibrator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Consumer<Boolean> macroFeedbackListener;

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
    public void setMacroFeedbackListener(Consumer<Boolean> listener) {
        macroFeedbackListener = listener;
    }

    private void notifyFeedbackSuppressed(boolean suppressed) {
        Consumer<Boolean> listener = macroFeedbackListener;
        if (listener != null) {
            try {
                listener.accept(suppressed);
            } catch (Exception ignored) {
            }
        }
    }

    private Runnable stopRecordingWatch;

    private void clearRecording() {
        if (stopRecordingWatch != null) stopRecordingWatch.run();
        stopRecordingWatch = null;
        handler.removeCallbacks(recTimeout);
        recPkg = null;
        recSteps.clear();
    }

    @Override
    public boolean isRecording() {
        return recPkg != null && ReaderAccess.enabled(this);
    }

    @Override
    public void onUserClick(AccessibilityNodeInfo node) {
        if (recPkg == null || node == null) return;
        if (!ReaderAccess.enabled(this)) { clearRecording(); return; }
        String pkg = String.valueOf(node.getPackageName());
        if (!recPkg.equals(pkg)) return;
        if (node.isPassword() || node.isEditable()) return;
        String id = node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName();
        String label = cleanRecordLabel(node);
        captureStep(id, label);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && recPkg != null) {
            if (!ReaderAccess.enabled(this)) { clearRecording(); return; }
            onRecordEvent(event);
        }
    }

    @Override
    public void disconnect() {
        playToken++;
        clearRecording();
        stopWaitTicks();
        notifyFeedbackSuppressed(false);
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
        if (!ReaderAccess.enabled(this)) return;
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

    private static String cleanRecordLabel(AccessibilityNodeInfo n) {
        String own = nodeLabel(n);
        if (own.length() > 0) return own;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        int count = Math.min(n.getChildCount(), 12);
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo ch = n.getChild(i);
            if (ch != null) q.addLast(ch);
        }
        String fallback = "";
        int guard = 0;
        while (!q.isEmpty() && guard++ < 24) {
            AccessibilityNodeInfo ch = q.pollFirst();
            if (ch == null) continue;
            String lbl = nodeLabel(ch);
            if (lbl.length() > 0) {
                String resId = ch.getViewIdResourceName();
                if ("android:id/title".equals(resId) || (resId != null && resId.endsWith(":id/title"))) {
                    return lbl;
                }
                if (fallback.isEmpty()) fallback = lbl;
            }
            int childCount = Math.min(ch.getChildCount(), 8);
            for (int i = 0; i < childCount; i++) {
                AccessibilityNodeInfo sub = ch.getChild(i);
                if (sub != null) q.addLast(sub);
            }
        }
        return fallback;
    }

    private static String rowText(AccessibilityNodeInfo row) {
        StringBuilder sb = new StringBuilder(nodeLabel(row));
        int childCount = Math.min(row.getChildCount(), 12);
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo ch = row.getChild(i);
            if (ch != null) {
                String lbl = nodeLabel(ch);
                if (lbl.length() > 0) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(lbl);
                }
                ch.recycle();
            }
        }
        return sb.toString().trim();
    }

    // =====================================================================
    //  GHI THAO TÁC VÀ BẤM HỘ (TÁC VỤ NHIỀU BƯỚC)
    // =====================================================================

    private String recPkg = null;
    private String recName = null;
    private final List<String> recSteps = new ArrayList<>();
    private long recStart = 0;
    private String lastStepKey = "";
    private long lastStepAt = 0;

    @Override
    public void startRecording(String pkg, String name) {
        if (!ReaderAccess.allow(this)) return;
        clearRecording();
        stopRecordingWatch = ReaderAccess.watch(this, this::clearRecording);
        recPkg = pkg;
        recName = name;
        recStart = SystemClock.uptimeMillis();
        lastStepKey = "";
        lastStepAt = 0;
        handler.postDelayed(recTimeout, 5 * 60 * 1000);
        handler.postDelayed(
                () -> speak("Bắt đầu ghi. Chạm đúp lần lượt các nút. Xong thì nhấn Home"),
                1500);
    }

    private final Runnable recTimeout = () -> {
        if (recPkg != null) finishRecording();
    };

    private void captureStep(String id, String label) {
        if (id == null) id = "";
        if (label == null) label = "";
        label = label.replace('\u001E', ' ').replace('\u001F', ' ').replace('\n', ' ').trim();
        if (label.length() > 60) label = label.substring(0, 60);
        if (id.isEmpty() && label.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        String key = id + "|" + label;
        if (key.equals(lastStepKey) && now - lastStepAt < CLICK_DEDUP_MS) return;
        lastStepKey = key;
        lastStepAt = now;
        if (recSteps.size() >= 100) {
            finishRecording();
            return;
        }
        recSteps.add(id + "\u001F" + label);
        buzz(20);
        final String say =
                "Bước " + recSteps.size() + ", " + (label.length() > 0 ? label : "nút không có tên");
        handler.postDelayed(() -> speak(say), 650);
    }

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
                    label = cleanRecordLabel(n);
                } finally {
                    n.recycle();
                }
            }
            if (label.length() == 0) {
                CharSequence d = e.getContentDescription();
                if (d != null) label = d.toString();
                else if (!e.getText().isEmpty()) label = String.valueOf(e.getText().get(0));
            }
            captureStep(id, label);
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
        if (!ReaderAccess.enabled(this)) { clearRecording(); return; }
        if (stopRecordingWatch != null) stopRecordingWatch.run();
        stopRecordingWatch = null;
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
        if (!ReaderAccess.allow(this)) return;
        final String[] steps = payload.split("\u001E");
        final int token = ++playToken;
        notifyFeedbackSuppressed(true);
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
            long lastScrollAt = 0;
            int forwardScrolls = 0;
            int backwardScrolls = 0;
            boolean scrollingBack = false;
            boolean scrollExhausted = false;

            @Override
            public void run() {
                if (token != playToken) return;
                if (!ReaderAccess.enabled(MeridianKeysService.this)) { cancelMacro(); return; }
                if (i >= steps.length) {
                    finishSuccess();
                    return;
                }
                String[] f = steps[i].split("\u001F", -1);
                String id = f.length > 0 ? f[0] : "";
                String label = f.length > 1 ? f[1] : "";
                AccessibilityNodeInfo n = findStepNode(pkg, id, label);
                if (n != null && activateNode(n)) {
                    i++;
                    stepStart = SystemClock.uptimeMillis();
                    lastScrollAt = 0;
                    forwardScrolls = 0;
                    backwardScrolls = 0;
                    scrollingBack = false;
                    scrollExhausted = false;
                    if (i < steps.length) {
                        handler.postDelayed(this, 450);
                    } else {
                        handler.postDelayed(this::finishSuccess, 350);
                    }
                    return;
                }

                long now = SystemClock.uptimeMillis();
                long elapsed = now - stepStart;
                boolean readyToScroll =
                        (lastScrollAt == 0 && elapsed >= 650)
                                || (lastScrollAt > 0 && now - lastScrollAt >= SCROLL_SETTLE_MS);
                if (readyToScroll && !scrollExhausted && isPkgOnScreen(pkg)) {
                    if (scrollNext(pkg)) {
                        lastScrollAt = SystemClock.uptimeMillis();
                        handler.postDelayed(this, SCROLL_SETTLE_MS);
                        return;
                    }
                }

                if (elapsed < 15000 && !(scrollExhausted && now - lastScrollAt >= 1500)) {
                    handler.postDelayed(this, 140);
                    return;
                }

                playToken++;
                stopWaitTicks();
                notifyFeedbackSuppressed(false);
                final String msg = "Không tìm thấy nút "
                        + (label.length() > 0 ? label : "bước " + (i + 1)) + ", đã dừng";
                handler.postDelayed(() -> speak(msg), 300);
            }

            private boolean scrollNext(String targetPkg) {
                List<AccessibilityNodeInfo> scrollables = findScrollables(targetPkg);
                if (!scrollables.isEmpty()) {
                    if (!scrollingBack && forwardScrolls < MAX_FORWARD_SCROLLS) {
                        if (performScroll(scrollables, true)) {
                            forwardScrolls++;
                            return true;
                        }
                        scrollingBack = true;
                    }
                    if (scrollingBack && backwardScrolls < MAX_BACKWARD_SCROLLS) {
                        if (performScroll(scrollables, false)) {
                            backwardScrolls++;
                            return true;
                        }
                    }
                }
                if (i == 0 && !relaunched) {
                    relaunched = true;
                    forwardScrolls = 0;
                    backwardScrolls = 0;
                    scrollingBack = false;
                    launchFor(pkg, cls, true);
                    stepStart = SystemClock.uptimeMillis();
                    return true;
                }
                scrollExhausted = true;
                return false;
            }

            private void finishSuccess() {
                if (token != playToken) return;
                playToken++;
                stopWaitTicks();
                notifyFeedbackSuppressed(false);
            }
        }, 250);
    }

    private boolean activateNode(AccessibilityNodeInfo target) {
        if (!ReaderAccess.enabled(this)) return false;
        AccessibilityNodeInfo c = target;
        int up = 0;
        while (c != null && up++ < 12) {
            if (c.isEnabled() && c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true;
            }
            c = c.getParent();
        }
        if (reader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Rect r = new Rect();
            target.getBoundsInScreen(r);
            if (!r.isEmpty()) {
                Path p = new Path();
                p.moveTo(r.centerX(), r.centerY());
                GestureDescription gd = new GestureDescription.Builder()
                        .addStroke(new GestureDescription.StrokeDescription(p, 0, 75))
                        .build();
                return reader.dispatchGesture(gd, null, null);
            }
        }
        return false;
    }

    private boolean isPkgOnScreen(String pkg) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r != null && pkg.equals(String.valueOf(r.getPackageName()))) return true;
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo wr = w.getRoot();
                if (wr != null && pkg.equals(String.valueOf(wr.getPackageName()))) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public void cancelMacro() {
        playToken++;
        stopWaitTicks();
        notifyFeedbackSuppressed(false);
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
                if (!ReaderAccess.enabled(MeridianKeysService.this)) { cancelMacro(); return; }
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

    private List<AccessibilityNodeInfo> collectRoots(String pkg) {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        AccessibilityNodeInfo ar = getRootInActiveWindow();
        if (ar != null && pkg.equals(String.valueOf(ar.getPackageName()))) roots.add(ar);
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && pkg.equals(String.valueOf(r.getPackageName()))) roots.add(r);
            }
        } catch (Exception ignored) {
        }
        return roots;
    }

    private List<AccessibilityNodeInfo> findScrollables(String pkg) {
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        for (AccessibilityNodeInfo root : collectRoots(pkg)) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(root);
            int guard = 0;
            while (!q.isEmpty() && guard++ < 4000) {
                AccessibilityNodeInfo n = q.poll();
                if (n == null || !n.isVisibleToUser()) continue;
                if (n.isScrollable()) result.add(n);
                for (int k = 0; k < n.getChildCount(); k++) q.add(n.getChild(k));
            }
        }
        Collections.sort(result, new Comparator<AccessibilityNodeInfo>() {
            private final Rect a = new Rect();
            private final Rect b = new Rect();
            @Override
            public int compare(AccessibilityNodeInfo o1, AccessibilityNodeInfo o2) {
                o1.getBoundsInScreen(a);
                o2.getBoundsInScreen(b);
                return Integer.compare(b.width() * b.height(), a.width() * a.height());
            }
        });
        return result;
    }

    private boolean performScroll(List<AccessibilityNodeInfo> scrollables, boolean forward) {
        int action = forward
                ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        for (AccessibilityNodeInfo s : scrollables) {
            if (s.performAction(action)) return true;
        }
        return false;
    }

    private AccessibilityNodeInfo findStepNode(String pkg, String id, String label) {
        List<AccessibilityNodeInfo> roots = collectRoots(pkg);
        String want = norm(label);
        if (want.isEmpty() && id.length() > 0) {
            for (AccessibilityNodeInfo root : roots) {
                List<AccessibilityNodeInfo> byId = root.findAccessibilityNodeInfosByViewId(id);
                if (byId != null) {
                    for (AccessibilityNodeInfo n : byId) {
                        if (n != null && n.isVisibleToUser()) return n;
                    }
                }
            }
            return null;
        }
        if (want.isEmpty()) return null;

        AccessibilityNodeInfo exactOwn = null;
        AccessibilityNodeInfo exactRow = null;
        AccessibilityNodeInfo fuzzy = null;
        for (AccessibilityNodeInfo root : roots) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(root);
            int guard = 0;
            while (!q.isEmpty() && guard++ < 4000) {
                AccessibilityNodeInfo n = q.poll();
                if (n == null || !n.isVisibleToUser()) continue;
                for (int k = 0; k < n.getChildCount(); k++) q.add(n.getChild(k));
                String ownNorm = norm(nodeLabel(n));
                if (ownNorm.equals(want)) {
                    if (id.length() > 0 && id.equals(n.getViewIdResourceName())) return n;
                    if (exactOwn == null) exactOwn = n;
                    continue;
                }
                String titleNorm = norm(cleanRecordLabel(n));
                String rowNorm = norm(rowText(n));
                if (titleNorm.equals(want) || rowNorm.equals(want)) {
                    if (exactRow == null) exactRow = n;
                    continue;
                }
                if (fuzzy == null
                        && ((ownNorm.length() >= 3 && (ownNorm.contains(want) || want.startsWith(ownNorm)))
                                || (rowNorm.length() >= 3 && rowNorm.contains(want)))) {
                    fuzzy = n;
                }
            }
        }
        if (exactOwn != null) return exactOwn;
        if (exactRow != null) return exactRow;
        return fuzzy;
    }
}
