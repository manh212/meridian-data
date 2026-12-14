package com.audiobook.blind;

import android.app.job.JobInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Cầu nối trung tâm giúp Đọc Báo chạy trong gói plugin meridian_docbao (.mpk)
 * thông qua các thành phần proxy của Meridian host.
 */
public final class DocBaoHost {
    public static final String PLUGIN_ID = "meridian_docbao";
    public static final String PROXY_ACTIVITY =
            "com.google.android.accessibility.talkback.appstore.PluginProxyActivity";
    public static final String PROXY_SERVICE =
            "com.google.android.accessibility.talkback.appstore.PluginProxyService";
    public static final String PROXY_RECEIVER =
            "com.google.android.accessibility.talkback.appstore.PluginProxyReceiver";
    public static final String PROXY_JOB_SERVICE =
            "com.google.android.accessibility.talkback.appstore.PluginProxyJobService";

    public static final String EXTRA_PLUGIN_ID = "meridian.plugin.id";
    public static final String EXTRA_TARGET_CLASS = "meridian.plugin.target_class";
    public static final String EXTRA_SCREEN = "docbao.screen";
    public static final String EXTRA_SERVICE = "docbao.service";
    public static final String EXTRA_SHARED_URL = "docbao.shared_url";
    public static final String EXTRA_CUSTOM_TITLE = "docbao.custom_title";
    public static final String EXTRA_CUSTOM_TEXT = "docbao.custom_text";

    public static final String SVC_NEWS = "news";
    public static final String SVC_FOOTBALL = "football";
    public static final String SVC_DAILY = "daily";

    // Offset Notification / Job IDs để không bao giờ trùng với Meridian core hay plugin khác
    public static final int NOTE_NEWS = 16101;
    public static final int NOTE_DAILY = 16102;
    public static final int NOTE_FOOTBALL = 16103;
    public static final int JOB_DAILY = 16401;
    public static final int JOB_HOT = 16420;

    private DocBaoHost() {}

    public static Intent activityIntent(Context c, Class<?> screenClass) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PROXY_ACTIVITY);
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.putExtra(EXTRA_TARGET_CLASS, DocBaoRouterActivity.class.getName());
        i.putExtra(EXTRA_SCREEN, screenClass.getName());
        return i;
    }

    public static Intent serviceIntent(Context c, String serviceModule) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PROXY_SERVICE);
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.putExtra(EXTRA_TARGET_CLASS, DocBaoServiceHost.class.getName());
        i.putExtra(EXTRA_SERVICE, serviceModule);
        return i;
    }

    public static Intent receiverIntent(Context c, String action) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PROXY_RECEIVER);
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.putExtra(EXTRA_TARGET_CLASS, DailyReceiver.class.getName());
        if (action != null) i.setAction(action);
        return i;
    }

    public static JobInfo.Builder jobBuilder(Context c, int jobId, Class<?> jobHostClass) {
        PersistableBundle extras = new PersistableBundle();
        extras.putString(EXTRA_PLUGIN_ID, PLUGIN_ID);
        extras.putString(EXTRA_TARGET_CLASS, jobHostClass.getName());
        return new JobInfo.Builder(jobId, new ComponentName(c.getPackageName(), PROXY_JOB_SERVICE))
                .setExtras(extras);
    }

    public static void ensureBootReceiverRegistered(Context c) {
        try {
            PluginHostBridge.registerBootReceiver(c, PLUGIN_ID, DailyReceiver.class.getName());
        } catch (Throwable ignored) {
            // Host cũ hơn API 22 không có registerBootReceiver: bỏ qua an toàn
        }
    }
}
