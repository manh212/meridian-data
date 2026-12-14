package com.apk.radio;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginProxyActivity;
import com.google.android.accessibility.talkback.appstore.PluginProxyReceiver;
import com.google.android.accessibility.talkback.appstore.PluginProxyService;
import java.io.File;

/**
 * Cầu nối dùng chung các thành phần proxy, giọng nói, âm báo và FileProvider của ứng dụng chính Meridian.
 */
@Keep
final class RadioHost {
    static final String PLUGIN_ID = "meridian_radio";

    private RadioHost() {}

    static Intent activityIntent(Context context) {
        return new Intent(context, PluginProxyActivity.class)
                .putExtra(PluginProxyActivity.EXTRA_PLUGIN_ID, PLUGIN_ID)
                .putExtra(PluginProxyActivity.EXTRA_TARGET_CLASS, RadioActivityDelegate.class.getName())
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static void openMainScreen(Context context) {
        openMainScreen(context, -1);
    }

    static void openMainScreen(Context context, int initialMode) {
        if (!ReaderAccess.enabled(context)) return;
        if (context != null && (initialMode == 0 || initialMode == 1)) {
            context.getSharedPreferences("RadioAppPrefs", Context.MODE_PRIVATE)
                    .edit().putInt("view_mode", initialMode).apply();
        }
        PluginHostBridge.launchProxyActivity(
                context,
                PLUGIN_ID,
                RadioActivityDelegate.class.getName(),
                null,
                false);
    }

    static Intent serviceIntent(Context context, String action) {
        return new Intent(context, PluginProxyService.class)
                .setAction(action)
                .putExtra(PluginProxyService.EXTRA_PLUGIN_ID, PLUGIN_ID)
                .putExtra(PluginProxyService.EXTRA_TARGET_CLASS, RadioService.class.getName());
    }

    static void startService(Context context, String action, Bundle extras) {
        Intent intent = serviceIntent(context, action);
        if (extras != null) {
            intent.putExtras(extras);
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Throwable ignored) {
            // Fallback khi hệ thống hạn chế startForegroundService ở nền
        }
    }

    static Intent receiverIntent(Context context, String action) {
        return new Intent(context, PluginProxyReceiver.class)
                .setAction(action)
                .putExtra(PluginProxyReceiver.EXTRA_PLUGIN_ID, PLUGIN_ID)
                .putExtra(PluginProxyReceiver.EXTRA_TARGET_CLASS, RecordAlarmReceiver.class.getName());
    }

    static void speak(Context context, String text, boolean interrupt) {
        if (context == null || text == null || text.trim().isEmpty()) return;
        PluginHostBridge.speak(context, text, interrupt);
    }

    static boolean hasPermission(Context context, String permission) {
        return PluginHostBridge.hasPermission(context, permission);
    }

    static Uri getUriForFile(Context context, File file) {
        if (context == null || file == null) return null;
        return PluginHostBridge.getUriForFile(context, file);
    }
}
