package com.ngocnhi.meridian;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import java.util.function.Consumer;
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
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (recPkg != null) onRecordEvent(event);
        if (playback != null) playback.onEvent(event);
    }

    @Override
    public void disconnect() {
        cancelMacro();
        recPkg = null;
        recSteps.clear();
        confirmedClicks.clear();
        macroFeedbackListener = null;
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

    private static final long STEP_POLL_MS = 70;
    private static final long STEP_MIN_SEARCH_INTERVAL_MS = 20;
    private static final long STEP_TIMEOUT_MS = 8000;
    private MacroPlayback playback;
    private Consumer<Boolean> macroFeedbackListener;

    public void setMacroFeedbackListener(Consumer<Boolean> listener) {
        macroFeedbackListener = listener;
    }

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
        cancelMacro();
        final String[] steps;
        try {
            steps = MacroPayloads.read(this, payload).split("\u001E");
            if (steps.length == 0 || steps[0].isEmpty()) {
                speak("Thao tác chưa có bước nào");
                return;
            }
        } catch (IOException e) {
            speak("Không đọc được các bước của thao tác " + name);
            return;
        }
        MacroPlayback next = new MacroPlayback(pkg, cls, steps);
        playback = next;
        if (macroFeedbackListener != null) macroFeedbackListener.accept(true);
        else buzz(35);
        if (!launchFor(pkg, cls, false)) {
            cancelMacro();
            speak("Không mở được ứng dụng");
            return;
        }
        next.schedule(SystemClock.uptimeMillis());
    }

    private boolean isPkgOnScreen(String pkg) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return false;
        try {
            return pkg.equals(String.valueOf(r.getPackageName()));
        } finally {
            r.recycle();
        }
    }

    public void cancelMacro() {
        MacroPlayback active = playback;
        if (active == null) return;
        playback = null;
        handler.removeCallbacks(active);
        if (macroFeedbackListener != null) macroFeedbackListener.accept(false);
    }

    private final class MacroPlayback implements Runnable {
        final String pkg;
        final String cls;
        final String[] steps;
        int index;
        String id;
        String label;
        boolean relaunched;
        long stepStarted;
        long lastSearch;
        long scheduledAt = Long.MAX_VALUE;

        MacroPlayback(String pkg, String cls, String[] steps) {
            this.pkg = pkg;
            this.cls = cls;
            this.steps = steps;
            prepareStep();
        }

        void prepareStep() {
            String[] fields = steps[index].split("\u001F", 2);
            id = fields[0];
            label = fields.length > 1 ? fields[1] : "";
            stepStarted = SystemClock.uptimeMillis();
        }

        void onEvent(AccessibilityEvent event) {
            int type = event.getEventType();
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                    || ((type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
                        && pkg.equals(String.valueOf(event.getPackageName())))) {
                schedule(Math.max(SystemClock.uptimeMillis(), lastSearch + STEP_MIN_SEARCH_INTERVAL_MS));
            }
        }

        void schedule(long when) {
            if (when >= scheduledAt) return;
            handler.removeCallbacks(this);
            scheduledAt = when;
            handler.postAtTime(this, when);
        }

        @Override
        public void run() {
            scheduledAt = Long.MAX_VALUE;
            if (playback != this) return;
            KeyguardManager keyguard = getSystemService(KeyguardManager.class);
            if (keyguard != null && keyguard.isKeyguardLocked()) {
                cancelMacro();
                return;
            }
            lastSearch = SystemClock.uptimeMillis();
            try {
                advance();
            } catch (RuntimeException e) {
                fail();
            }
        }

        private void advance() {
            AccessibilityNodeInfo node = findStepNode(pkg, id, label);
            if (node != null) {
                boolean clicked;
                try {
                    clicked = clickStep(node);
                } finally {
                    node.recycle();
                }
                if (clicked) {
                    if (++index == steps.length) {
                        cancelMacro();
                    } else {
                        prepareStep();
                        schedule(stepStarted + STEP_POLL_MS);
                    }
                    return;
                }
            }
            long now = SystemClock.uptimeMillis();
            if (node == null && index == 0 && !relaunched && now - stepStarted > 1200
                    && isPkgOnScreen(pkg)) {
                relaunched = true;
                if (launchFor(pkg, cls, true)) stepStarted = now;
            }
            if (now - stepStarted >= STEP_TIMEOUT_MS) fail();
            else schedule(Math.min(now + STEP_POLL_MS, stepStarted + STEP_TIMEOUT_MS));
        }

        private void fail() {
            cancelMacro();
            speak("Không thực hiện được bước " + (index + 1)
                    + (label.isEmpty() ? "" : ", " + label) + ". Đã dừng thao tác");
        }
    }

    private static boolean clickStep(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo target = node;
        try {
            for (int depth = 0; depth < 5 && !target.isClickable(); depth++) {
                AccessibilityNodeInfo parent = target.getParent();
                if (parent == null) break;
                if (target != node) target.recycle();
                target = parent;
            }
            AccessibilityNodeInfo clickable = target.isClickable() ? target : node;
            return clickable.isEnabled() && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } finally {
            if (target != node) target.recycle();
        }
    }

    private AccessibilityNodeInfo findStepNode(String pkg, String id, String label) {
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) {
            try {
                if (pkg.equals(String.valueOf(active.getPackageName()))) {
                    return findStepInWindow(active, id, label);
                }
            } finally {
                active.recycle();
            }
        }
        for (AccessibilityWindowInfo window : getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION
                    || (!window.isActive() && !window.isFocused())) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null) continue;
            try {
                if (pkg.equals(String.valueOf(root.getPackageName()))) {
                    AccessibilityNodeInfo match = findStepInWindow(root, id, label);
                    if (match != null) return match;
                }
            } finally {
                root.recycle();
            }
        }
        return null;
    }

    private static AccessibilityNodeInfo findStepInWindow(
            AccessibilityNodeInfo root, String id, String label) {
        String wanted = norm(label);
        if (!id.isEmpty()) {
            List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByViewId(id);
            if (matches != null) {
                AccessibilityNodeInfo found = null;
                for (AccessibilityNodeInfo node : matches) {
                    if (found == null && node.isVisibleToUser() && node.isEnabled()
                            && (matches.size() == 1 || wanted.isEmpty()
                                || norm(nodeLabel(node)).equals(wanted))) {
                        found = node;
                    } else {
                        node.recycle();
                    }
                }
                if (found != null) return found;
            }
        }
        if (wanted.isEmpty()) return null;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(AccessibilityNodeInfo.obtain(root));
        try {
            for (int visited = 0; !queue.isEmpty() && visited < 5000; visited++) {
                AccessibilityNodeInfo node = queue.removeFirst();
                if (node.isVisibleToUser() && node.isEnabled() && norm(nodeLabel(node)).equals(wanted)) {
                    return node;
                }
                for (int i = 0; i < node.getChildCount(); i++) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) queue.add(child);
                }
                node.recycle();
            }
        } finally {
            for (AccessibilityNodeInfo node : queue) node.recycle();
        }
        return null;
    }
}
