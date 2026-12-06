package com.ngocnhi.meridian;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;
import com.google.android.accessibility.talkback.appstore.MeridianLauncherHost;

/**
 * Entry point for the `meridian_launcher` `.mpk` plugin loaded by Meridian's
 * {@code MeridianLauncherActivity} and {@code MeridianLauncherPinShortcutActivity}.
 */
public class MeridianLauncherPlugin implements MeridianLauncherHost {
    public boolean supportsVoiceLayout() { return true; }


    private LauncherActivity launcher;

    @Override
    public View onCreateView(Activity host, Bundle savedInstanceState) {
        launcher = new LauncherActivity(host);
        launcher.onCreate(savedInstanceState);
        View root = launcher.getRootView();
        return root != null ? root : new View(host);
    }

    @Override
    public void onResume() {
        if (launcher != null) launcher.onResume();
    }

    @Override
    public void onPause() {
        if (launcher != null) launcher.onPause();
    }

    @Override
    public void onDestroy() {
        if (launcher != null) {
            launcher.onDestroy();
            launcher = null;
        }
    }

    @Override
    public void onNewIntent(Intent intent) {
        if (launcher != null) launcher.onNewIntent(intent);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        if (launcher != null) launcher.onWindowFocusChanged(hasFocus);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return launcher != null && launcher.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onBackPressed() {
        if (launcher != null) {
            launcher.onBackPressed();
            return true;
        }
        return false;
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (launcher != null) launcher.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onPinShortcutIntent(Activity host, Intent intent) {
        String msg = "Không thêm được lối tắt";
        try {
            if (Build.VERSION.SDK_INT >= 26 && intent != null) {
                LauncherApps la = (LauncherApps) host.getSystemService(Context.LAUNCHER_APPS_SERVICE);
                LauncherApps.PinItemRequest req = la.getPinItemRequest(intent);
                if (req != null && req.isValid()
                        && req.getRequestType() == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
                    ShortcutInfo si = req.getShortcutInfo();
                    if (si != null && req.accept()) {
                        CharSequence l = si.getShortLabel();
                        if (l == null || l.length() == 0) l = si.getLongLabel();
                        String label = l == null ? "Lối tắt" : l.toString();
                        String key = LauncherActivity.SHORTCUT_PREFIX + si.getPackage() + "/" + si.getId();
                        host.getSharedPreferences(LauncherActivity.PREFS, Context.MODE_PRIVATE).edit()
                                .putString("pin_label_" + key, label).apply();
                        LauncherActivity.addPending(host, key);
                        msg = "Đã thêm lối tắt " + label + " vào màn hình chính";
                    }
                } else if (req != null && req.getRequestType() == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET) {
                    msg = "Meridian chưa hỗ trợ tiện ích màn hình chính";
                }
            }
        } catch (Exception ignored) {
        }
        Toast.makeText(host.getApplicationContext(), msg, Toast.LENGTH_LONG).show();
    }
}
