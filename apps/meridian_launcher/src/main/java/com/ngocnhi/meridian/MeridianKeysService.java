package com.ngocnhi.meridian;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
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
    private ComponentName launcherActivity;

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
        launcherActivity = launcher;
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
        recSteps.clear();
        confirmedClicks.clear();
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
    private final ArrayDeque<ConfirmedClick> confirmedClicks = new ArrayDeque<>();
    private boolean enteredRecordingApp;
    private ComponentName defaultHomeActivity;
    private static final long CLICK_CONFIRMATION_MS = 400;

    private static final class ConfirmedClick {
        final String step;
        final int windowId;
        final long time;

        ConfirmedClick(String step, int windowId, long time) {
            this.step = step;
            this.windowId = windowId;
            this.time = time;
        }
    }

    private final Runnable announceRecording = () -> {
        if (recPkg != null) speak("Bắt đầu ghi. Chạm đúp lần lượt các nút. Xong thì nhấn Home");
    };

    @Override
    public void startRecording(String pkg, String name) {
        handler.removeCallbacks(announceRecording);
        recPkg = pkg;
        recName = name.replace('\u001D', ' ');
        recSteps.clear();
        confirmedClicks.clear();
        enteredRecordingApp = false;
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        defaultHomeActivity = home.resolveActivity(getPackageManager());
        handler.postDelayed(announceRecording, 1500);
    }

    public boolean isRecording() {
        return recPkg != null;
    }

    public void onUserClick(AccessibilityNodeInfo node) {
        if (node == null || recPkg == null || !recPkg.equals(String.valueOf(node.getPackageName()))) return;
        enteredRecordingApp = true;
        String step = stepFor(node, null);
        if (step == null) return;
        long now = SystemClock.uptimeMillis();
        discardOldClicks(now);
        confirmedClicks.addLast(new ConfirmedClick(step, node.getWindowId(), now));
        addStep(step);
    }

    private void onRecordEvent(AccessibilityEvent e) {
        String pkg = String.valueOf(e.getPackageName());
        int type = e.getEventType();
        if (recPkg.equals(pkg) && (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_VIEW_CLICKED)) {
            enteredRecordingApp = true;
        }
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED && recPkg.equals(pkg)) {
            AccessibilityNodeInfo node = e.getSource();
            String step;
            try {
                step = stepFor(node, e);
            } finally {
                if (node != null) node.recycle();
            }
            if (step != null && !consumeClickConfirmation(step, e.getWindowId(), e.getEventTime())) {
                addStep(step);
            }
            return;
        }
        String activity = String.valueOf(e.getClassName());
        if (enteredRecordingApp && type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && (matchesActivity(launcherActivity, pkg, activity)
                    || matchesActivity(defaultHomeActivity, pkg, activity))) {
            finishRecording();
        }
    }

    private static String stepFor(AccessibilityNodeInfo node, AccessibilityEvent event) {
        String id = "";
        String label = "";
        if (node != null) {
            if (node.isPassword() || node.isEditable()) return null;
            if (node.getViewIdResourceName() != null) id = node.getViewIdResourceName();
            label = nodeLabel(node);
            if (label.isEmpty()) label = rowText(node).trim();
        }
        if (label.isEmpty() && event != null) {
            CharSequence description = event.getContentDescription();
            if (description != null) label = description.toString();
            else if (!event.getText().isEmpty()) label = String.valueOf(event.getText().get(0));
        }
        label = label.replace('\u001C', ' ').replace('\u001D', ' ')
                .replace('\u001E', ' ').replace('\u001F', ' ').replace('\n', ' ').trim();
        return id.isEmpty() && label.isEmpty() ? null : id + "\u001F" + label;
    }

    private boolean consumeClickConfirmation(String step, int windowId, long eventTime) {
        discardOldClicks(eventTime);
        String label = stepLabel(step);
        int idEnd = step.indexOf('\u001F');
        for (Iterator<ConfirmedClick> it = confirmedClicks.iterator(); it.hasNext(); ) {
            ConfirmedClick click = it.next();
            if (click.windowId != windowId || Math.abs(eventTime - click.time) > CLICK_CONFIRMATION_MS) {
                continue;
            }
            boolean sameId = idEnd > 0 && click.step.indexOf('\u001F') == idEnd
                    && step.regionMatches(0, click.step, 0, idEnd);
            if (sameId || (!label.isEmpty() && label.equals(stepLabel(click.step)))) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    private void discardOldClicks(long now) {
        while (!confirmedClicks.isEmpty() && now - confirmedClicks.peekFirst().time > CLICK_CONFIRMATION_MS) {
            confirmedClicks.removeFirst();
        }
    }

    private static String stepLabel(String step) {
        return step.substring(step.indexOf('\u001F') + 1);
    }

    private void addStep(String step) {
        recSteps.add(step);
        buzz(20);
        String label = stepLabel(step);
        String message = "Bước " + recSteps.size() + ", " + (label.isEmpty() ? "nút không có tên" : label);
        handler.postDelayed(() -> speak(message), 700);
    }

    private static boolean matchesActivity(ComponentName component, String pkg, String activity) {
        return component != null && component.getPackageName().equals(pkg)
                && component.getClassName().equals(activity);
    }

    private void finishRecording() {
        handler.removeCallbacks(announceRecording);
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
        confirmedClicks.clear();
        if (prefs != null) {
            try {
                String pending = MacroPayloads.storeRecording(this, pkg + "\u001D" + name + "\u001D" + sb);
                prefs.edit().putString("rec_pending", pending).apply();
            } catch (IOException e) {
                speak("Không lưu được bản ghi thao tác");
            }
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
        final String[] steps;
        try {
            steps = MacroPayloads.read(this, payload).split("\u001E");
        } catch (IOException e) {
            speak("Không đọc được các bước của thao tác " + name);
            return;
        }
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
                if (token != playToken || waitTone == null) return;
                try {
                    waitTone.startTone(ToneGenerator.TONE_PROP_BEEP, 40);
                } catch (Exception ignored) {
                }
                handler.postDelayed(this, 450);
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
