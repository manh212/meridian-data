package com.loibaihat;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;
import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.lang.ref.WeakReference;

public final class LyricsPlugin implements PluginAppHost {
    static final String ID = "meridian_lyrics";
    private static WeakReference<LyricsScreen> visible = new WeakReference<>(null);
    private static Dialog panel;
    private static LyricsScreen overlay;

    @Override public View onCreateView(Activity host, Bundle state) {
        if (!ReaderAccess.allow(host)) { host.finish(); return new View(host); }
        PluginHostBridge.launchProxyActivity(host, ID, Screen.class.getName(), null, false);
        host.finish();
        return new View(host);
    }

    public static final class Screen implements PluginActivityDelegate {
        private LyricsScreen screen;

        @Override public void onCreate(Activity host, Bundle state) {
            if (!ReaderAccess.allow(host)) { host.finish(); return; }
            if (panel != null) panel.dismiss();
            host.setTitle("Nhắc lời Meridian");
            screen = new LyricsScreen(host, host, host::finish);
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
        }

        @Override public void onPause() {
            if (screen == null) return;
            if (visible.get() == screen) visible.clear();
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
            if (screen != null) screen.dispose();
        }
    }

    private static void toggle(Context context, Command command) {
        if (panel != null && panel.isShowing()) {
            panel.dismiss();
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
            screen.dispose();
            if (dialog == panel) {
                panel = null;
                overlay = null;
            }
        });
        try {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            dialog.show();
            dialog.getWindow().setLayout(-1, -1);
            panel = dialog;
            overlay = screen;
            screen.start(null);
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
