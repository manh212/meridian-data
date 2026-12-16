package com.ngocnhi.meridianmusic;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;

/**
 * Cầu nối trung tâm giúp Meridian Music chạy trong gói plugin meridian_music (.mpk)
 * qua PluginProxyActivity và dịch vụ phát nhạc riêng của Meridian host.
 * Host cũ chỉ hỗ trợ PluginProxyService.
 */
public final class MusicHost {
    public static final String PLUGIN_ID = "meridian_music";
    public static final String PROXY_ACTIVITY =
            "com.google.android.accessibility.talkback.appstore.PluginProxyActivity";
    public static final String PROXY_SERVICE =
            "com.google.android.accessibility.talkback.appstore.PluginProxyService";
    private static final String MUSIC_SERVICE =
            "com.google.android.accessibility.talkback.appstore.MusicPlaybackService";

    public static final String EXTRA_PLUGIN_ID = "meridian.plugin.id";
    public static final String EXTRA_TARGET_CLASS = "meridian.plugin.target_class";
    public static final String EXTRA_OPEN_PATH = "music.open_path";
    public static final String EXTRA_TAB = "music.tab";
    public static final String EXTRA_SEEK_MS = "music.seek_ms";
    public static final String EXTRA_OPEN_PATHS = "music.open_paths";
    public static final String EXTRA_OPEN_TITLE = "music.open_title";
    public static final String EXTRA_QUEUE_ADD = "music.queue_add";
    public static final String EXTRA_PICKED_KEY = "meridian.music.picked_key";
    public static final String EXTRA_PICKED_PATH = "meridian.music.picked_path";

    public static final String FM_PLUGIN_ID = "meridian_file_manager";
    public static final String FM_ACTIVITY_CLASS = "com.lephuong.filemanager.FileActivity";
    public static final String FM_EXTRA_PICK_MODE = "meridian.fm.pick_mode";
    public static final String FM_EXTRA_PICK_EXTS = "meridian.fm.pick_exts";
    public static final String FM_EXTRA_PICK_TITLE = "meridian.fm.pick_title";
    public static final String FM_EXTRA_PICK_CALLBACK_PLUGIN = "meridian.fm.pick_callback_plugin";
    public static final String FM_EXTRA_PICK_CALLBACK_CLASS = "meridian.fm.pick_callback_class";
    public static final String FM_EXTRA_PICK_CALLBACK_KEY = "meridian.fm.pick_callback_key";

    public static final int NOTE_MUSIC = 17101;
    public static final String CHANNEL_ID = "meridian_music_playback";

    private MusicHost() {}

    static boolean supportsNotificationEpoch() {
        try {
            Class<?> type = Class.forName(MUSIC_SERVICE, false,
                    com.google.android.accessibility.talkback.appstore.PluginHostBridge.class.getClassLoader());
            return Boolean.TRUE.equals(type.getMethod("supportsNotificationEpoch").invoke(null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    public static Intent activityIntent(Context c) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PROXY_ACTIVITY);
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.putExtra(EXTRA_TARGET_CLASS, MusicActivity.class.getName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return i;
    }

    public static Intent serviceIntent(Context c) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), serviceClass(c));
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.putExtra(EXTRA_TARGET_CLASS, MusicService.class.getName());
        return i;
    }

    static boolean compatibleService(boolean enabled, boolean exported, int uid, int appUid,
                                     String process, String appProcess) {
        return enabled && !exported && uid == appUid && appProcess != null && appProcess.equals(process);
    }

    private static String serviceClass(Context c) {
        try {
            ServiceInfo info = c.getPackageManager().getServiceInfo(new ComponentName(c.getPackageName(), MUSIC_SERVICE), 0);
            if (info.applicationInfo != null && compatibleService(info.enabled, info.exported,
                    info.applicationInfo.uid, c.getApplicationInfo().uid,
                    info.processName, c.getApplicationInfo().processName)
                    && (Build.VERSION.SDK_INT < 29 || (info.getForegroundServiceType()
                    & ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) != 0)) return MUSIC_SERVICE;
        } catch (PackageManager.NameNotFoundException | SecurityException oldHost) {
            // Installed MPKs must also work before the host gains the new manifest component.
        }
        return PROXY_SERVICE;
    }
}
