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
import com.google.android.accessibility.talkback.TalkBackService;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;

public final class LyricsPlugin implements PluginAppHost {
    static final String ID = "meridian_lyrics";
    private static WeakReference<LyricsScreen> visible = new WeakReference<>(null);
    private static Dialog panel;
    private static LyricsScreen overlay;

    @Override public View onCreateView(Activity host, Bundle state) {
        PluginHostBridge.launchProxyActivity(host, ID, Screen.class.getName(), null, false);
        host.finish();
        return new View(host);
    }

    public static final class Screen implements PluginActivityDelegate {
        private LyricsScreen screen;

        @Override public void onCreate(Activity host, Bundle state) {
            if (panel != null) panel.dismiss();
            host.setTitle("Nhắc lời Meridian");
            screen = new LyricsScreen(host, host, host::finish);
            host.setContentView(screen.root);
            screen.start(state);
        }

        @Override public void onResume() {
            visible = new WeakReference<>(screen);
            screen.resume();
        }

        @Override public void onPause() {
            if (visible.get() == screen) visible.clear();
            screen.cancelSpeech();
        }

        @Override public boolean onBackPressed() {
            return screen.back();
        }

        @Override public void onActivityResult(int request, int result, Intent intent) {
            if (request == LyricsScreen.IMPORT && result == Activity.RESULT_OK && intent != null)
                screen.importText(intent);
        }

        @Override public void onSaveInstanceState(Bundle out) {
            screen.saveState(out);
        }

        @Override public void onDestroy() {
            if (screen != null) screen.dispose();
        }
    }

    private static void toggle(Context context) {
        if (panel != null && panel.isShowing()) {
            panel.dismiss();
            return;
        }
        TalkBackService reader = TalkBackService.getInstance();
        if (reader == null || !RecorderHostBridge.isScreenReaderActive()) {
            PluginHostBridge.speak(context, "Cần bật Meridian để nhắc lời", false);
            return;
        }
        Dialog dialog = new Dialog(reader, android.R.style.Theme_DeviceDefault_NoActionBar);
        if (dialog.getWindow() == null) return;
        dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
        LyricsScreen screen = new LyricsScreen(dialog.getContext(), null, dialog::dismiss);
        dialog.setContentView(screen.root);
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()
                    && !screen.back()) dialog.dismiss();
            return true;
        });
        dialog.setOnDismissListener(d -> {
            reader.unregisterDialog(dialog);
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
            reader.registerDialog(dialog, true);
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
                if (step() == 2) {
                    toggle(context);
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
