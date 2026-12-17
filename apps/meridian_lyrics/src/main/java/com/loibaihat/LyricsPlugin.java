package com.loibaihat;

import android.app.Activity;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;
import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.lang.ref.WeakReference;
import java.util.List;

public final class LyricsPlugin implements PluginAppHost {
    static final String ID = "meridian_lyrics";
    private static WeakReference<LyricsScreen> visible = new WeakReference<>(null);
    private static Dialog panel;
    private static LyricsScreen overlay;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Session current;
    private static Bundle savedPanel;

    private static boolean locked(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager guard = context.getSystemService(KeyguardManager.class);
        return (power != null && !power.isInteractive()) || (guard != null && guard.isKeyguardLocked());
    }

    private static boolean ownsScreen(LyricsScreen screen) {
        return screen != null && (overlay != null ? overlay == screen : visible.get() == screen);
    }

    private static void endSession() {
        if (current != null) current.close();
    }

    private static void refresh(LyricsScreen screen) {
        boolean same = current != null && current.source.get() == screen;
        if (!ownsScreen(screen) && !same) return;
        if (!screen.retainOnScreenOff()) {
            if (same) endSession();
            return;
        }
        if (!same || current.song != screen.sessionSongIdentity()) {
            if (same) endSession();
            if (!ownsScreen(screen) || locked(screen.root.getContext())) return;
            if (!same) endSession();
            Session session = new Session(screen);
            if (session.song == null || session.lines == null || session.lines.isEmpty()) return;
            session.release = PluginHostBridge.bindLyricsSession(session, session::acceptsKeys,
                    session::step, session::onEvent, session::stopped);
            if (session.release == null) return;
            current = session;
        }
        current.update(screen);
    }

    private static final class Session {
        final WeakReference<LyricsScreen> source;
        final Object song;
        final Context app;
        final List<String> lines;
        final LyricsAutoCue.Track track = new LyricsAutoCue.Track();
        final Runnable tick = () -> {
            try { onTimer(); }
            catch (RuntimeException | LinkageError failure) { close(); }
        };
        Runnable release;
        PowerManager.WakeLock timerLock;
        boolean volume, automatic, detached, firstTimerCue;
        long[] times;
        String path;
        int line;
        long interval, deadline, offset;

        Session(LyricsScreen screen) {
            source = new WeakReference<>(screen);
            app = screen.root.getContext().getApplicationContext();
            song = screen.sessionSongIdentity();
            lines = screen.sessionSentences();
            line = screen.sessionSentenceIndex();
        }

        void update(LyricsScreen screen) {
            boolean auto = screen.automaticEnabled();
            long delay = screen.automaticIntervalMs();
            int position = screen.sessionSentenceIndex();
            boolean reset = interval != delay || line != position || automatic != auto;
            if (auto != automatic) {
                track.reset();
                firstTimerCue = auto;
            }
            volume = screen.volumeKeysEnabled();
            automatic = auto;
            interval = delay;
            times = screen.sessionTimestamps();
            path = screen.sessionTrackPath();
            offset = screen.sessionLyricOffsetMs();
            line = position;
            if (reset) armTimer();
        }

        void close() {
            if (release != null) release.run();
            if (current == this) stopped();
        }

        void stopped() {
            if (current == this) current = null;
            MAIN.removeCallbacks(tick);
            releaseLock();
            release = null;
            source.clear();
        }

        void releaseLock() {
            if (timerLock != null && timerLock.isHeld()) timerLock.release();
        }

        void armTimer() {
            MAIN.removeCallbacks(tick);
            releaseLock();
            deadline = 0;
            if (current != this || !automatic || interval <= 0
                    || (!firstTimerCue && line + 1 >= lines.size())) return;
            deadline = LyricsAutoCue.deadlineAfter(SystemClock.elapsedRealtime(), interval);
            scheduleTimer();
        }

        void scheduleTimer() {
            if (current != this || deadline <= 0) return;
            MAIN.removeCallbacks(tick);
            releaseLock();
            long wait = Math.max(0L, deadline - SystemClock.elapsedRealtime());
            if (locked(app) && wait <= 120000L && PluginHostBridge.canSpeakLyrics(this)) {
                try {
                    PowerManager power = app.getSystemService(PowerManager.class);
                    if (power != null && timerLock == null) {
                        timerLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Meridian:LyricsCue");
                        timerLock.setReferenceCounted(false);
                    }
                    if (timerLock != null) timerLock.acquire(wait + 1500L);
                } catch (SecurityException unavailable) {
                    timerLock = null;
                }
            }
            MAIN.postDelayed(tick, Math.min(wait, 120000L));
        }

        boolean inScope() {
            if (current != this) return false;
            if (detached) return locked(app) && ReaderAccess.enabled(app);
            LyricsScreen screen = source.get();
            if (screen == null || screen.sessionSongIdentity() != song)
                return false;
            return locked(app) || (ownsScreen(screen) && screen.root.hasWindowFocus());
        }

        boolean acceptsKeys() { return volume && inScope(); }

        void step(int delta) {
            if (!acceptsKeys()) return;
            firstTimerCue = false;
            LyricsScreen screen = source.get();
            if (screen != null) screen.stepSentenceAndSpeak(delta);
            else if (line + delta < 0 || line + delta >= lines.size())
                PluginHostBridge.speak(delta < 0 ? "Đầu bài" : "Cuối bài", false);
            else showAndSpeak(line + delta, true);
            armTimer();
        }

        void showAndSpeak(int next, boolean interrupt) {
            if (next < 0 || next >= lines.size()) return;
            line = next;
            LyricsScreen screen = source.get();
            if (screen != null) screen.restoreSessionSentenceIndex(line);
            else if (savedPanel != null) {
                savedPanel.putInt("lyrics_line", line);
                savedPanel.putInt("lyrics_word_offset", 0);
            }
            if (current == this) PluginHostBridge.speak(lines.get(line), interrupt);
        }

        void onTimer() {
            releaseLock();
            if (current != this || !automatic || deadline <= 0) return;
            if ((!detached && source.get() == null) || !ReaderAccess.enabled(app)
                    || (detached && !locked(app))) { close(); return; }
            int next = LyricsAutoCue.nextTimerLine(
                    line, lines.size(), firstTimerCue, SystemClock.elapsedRealtime(), deadline);
            if (next == LyricsAutoCue.WAIT) { scheduleTimer(); return; }
            if (next == LyricsAutoCue.END) { deadline = 0; return; }
            if (inScope() && PluginHostBridge.canSpeakLyrics(this)) {
                firstTimerCue = false;
                showAndSpeak(next, false);
            }
            armTimer();
        }

        void onEvent(Intent event) {
            if (current != this) return;
            String action = event.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action) || Intent.ACTION_SCREEN_ON.equals(action)
                    || Intent.ACTION_USER_PRESENT.equals(action)) {
                if (!locked(app) && !ownsScreen(source.get())) close();
                else scheduleTimer();
                return;
            }
            if (!automatic || times == null || !inScope()) return;
            int next = track.nextIfDue(times, path, event.getStringExtra("path"),
                    event.getBooleanExtra("playing", false), event.getLongExtra("position_ms", -1L), offset);
            if (next >= 0 && PluginHostBridge.canSpeakLyrics(this)) showAndSpeak(next, false);
        }

        void detachPanel(LyricsScreen screen) {
            savedPanel = new Bundle();
            screen.saveState(savedPanel);
            screen.setSessionStateListener(null);
            source.clear();
            detached = true;
            scheduleTimer();
        }
    }

    @Override public View onCreateView(Activity host, Bundle state) {
        if (!ReaderAccess.allow(host)) { host.finish(); return new View(host); }
        PluginHostBridge.launchProxyActivity(host, ID, Screen.class.getName(), null, false);
        host.finish();
        return new View(host);
    }

    public static final class Screen implements PluginActivityDelegate {
        private LyricsScreen screen;
        private Activity activity;

        @Override public void onCreate(Activity host, Bundle state) {
            if (!ReaderAccess.allow(host)) { host.finish(); return; }
            activity = host;
            savedPanel = null;
            endSession();
            if (panel != null) panel.dismiss();
            host.setTitle("Nhắc lời Meridian");
            screen = new LyricsScreen(host, host, host::finish);
            screen.setSessionStateListener(() -> refresh(screen));
            host.setContentView(screen.root);
            screen.start(state, host.getIntent());
        }

        @Override public void onNewIntent(Intent intent) {
            if (screen != null && intent != null) screen.openExternalIntent(intent);
        }

        @Override public void onResume() {
            if (screen == null) return;
            visible = new WeakReference<>(screen);
            screen.resume();
            refresh(screen);
        }

        @Override public void onPause() {
            if (screen == null) return;
            if (visible.get() == screen) visible.clear();
            if (current != null && current.source.get() == screen) {
                if (activity.isFinishing() || !locked(activity)) endSession();
                else current.scheduleTimer();
            }
            screen.cancelSpeech();
        }

        @Override public boolean onBackPressed() {
            return screen != null && screen.back();
        }

        @Override public void onActivityResult(int request, int result, Intent intent) {
            if (screen == null) return;
            if (request == LyricsScreen.IMPORT && result == Activity.RESULT_OK && intent != null)
                screen.importText(intent);
        }

        @Override public void onSaveInstanceState(Bundle out) {
            if (screen == null) return;
            screen.saveState(out);
        }

        @Override public void onDestroy() {
            if (screen != null) {
                if (current != null && current.source.get() == screen) endSession();
                screen.dispose();
            }
        }
    }

    private static void toggle(Context context, Command command) {
        if (panel != null && panel.isShowing()) {
            panel.dismiss();
            return;
        }
        if (locked(context)) {
            if (current != null && current.detached) {
                endSession();
                savedPanel = null;
            }
            return;
        }
        Dialog dialog = PluginHostBridge.createLyricsPanel(command);
        if (dialog == null) {
            PluginHostBridge.speak(context, "Cần bật Meridian để nhắc lời", false);
            return;
        }
        LyricsScreen screen = new LyricsScreen(dialog.getContext(), null, dialog::dismiss);
        dialog.setContentView(screen.root);
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()
                    && !screen.back()) dialog.dismiss();
            return true;
        });
        dialog.setOnDismissListener(d -> {
            boolean retain = current != null && current.source.get() == screen && locked(context)
                    && screen.retainOnScreenOff();
            if (retain) current.detachPanel(screen);
            screen.dispose();
            if (dialog == panel) {
                panel = null;
                overlay = null;
                if (!retain && visible.get() != null) refresh(visible.get());
            }
        });
        try {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            dialog.show();
            dialog.getWindow().setLayout(-1, -1);
            panel = dialog;
            overlay = screen;
            screen.setSessionStateListener(() -> refresh(screen));
            screen.start(savedPanel);
            savedPanel = null;
        } catch (RuntimeException error) {
            if (dialog.isShowing()) dialog.dismiss();
            else screen.dispose();
            PluginHostBridge.speak(context, "Không mở được cửa sổ nhắc lời", false);
        }
    }

    public abstract static class Command implements PluginCommandHost {
        abstract int step();

        @Override public String execute(Context context, String focused, String clipboard) {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!ReaderAccess.enabled(context)) return;
                if (step() == 2) {
                    toggle(context, this);
                    return;
                }
                LyricsScreen screen = overlay == null ? visible.get() : overlay;
                if (screen == null || !screen.move(step()))
                    PluginHostBridge.speak(context, "Hãy mở một bài hát", false);
            });
            return null;
        }
    }
    public static final class Toggle extends Command { int step() { return 2; } }
    public static final class Previous extends Command { int step() { return -1; } }
    public static final class Repeat extends Command { int step() { return 0; } }
    public static final class Next extends Command { int step() { return 1; } }
}
