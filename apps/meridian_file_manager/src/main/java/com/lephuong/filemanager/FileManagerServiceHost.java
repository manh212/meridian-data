package com.lephuong.filemanager;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import com.google.android.accessibility.talkback.appstore.PluginServiceHost;

/**
 * Service điều phối duy nhất chạy trong PluginProxyService của Meridian.
 * Cho phép FileOpService (chép/nén/giải nén nền) và WifiShareService (máy chủ HTTP)
 * chạy song song mà không ghi đè delegate duy nhất của PluginProxyService.
 */
public final class FileManagerServiceHost implements PluginServiceHost {

    public static final String PROXY_SERVICE = "com.google.android.accessibility.talkback.appstore.PluginProxyService";
    public static final String EXTRA_PLUGIN_ID = "meridian.plugin.id";
    public static final String EXTRA_TARGET_CLASS = "meridian.plugin.target_class";
    public static final String EXTRA_MODULE = "fm_service_module";
    public static final String MODULE_OPS = "ops";
    public static final String MODULE_WIFI = "wifi";

    private static volatile FileManagerServiceHost instance;
    private Service host;
    private boolean opsActive;
    private boolean wifiActive;
    private boolean foregroundPromoted;

    public static Intent buildIntent(Context c, String module, String action) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PROXY_SERVICE);
        i.putExtra(EXTRA_PLUGIN_ID, FmUri.PLUGIN_ID);
        i.putExtra(EXTRA_TARGET_CLASS, FileManagerServiceHost.class.getName());
        i.putExtra(EXTRA_MODULE, module);
        if (action != null) i.setAction(action);
        return i;
    }

    public static void startModule(Context c, Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {
        }
    }

    public static void stopModule(String module) {
        FileManagerServiceHost h = instance;
        if (h == null) return;
        if (MODULE_OPS.equals(module)) h.opsActive = false;
        if (MODULE_WIFI.equals(module)) h.wifiActive = false;
        h.refreshOrStop();
    }

    @Override
    public void onCreate(Service host) {
        this.host = host;
        instance = this;
        FileOpService.attachHost(host);
        WifiShareService.attachHost(host);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String mod = intent == null ? null : intent.getStringExtra(EXTRA_MODULE);
        if (MODULE_WIFI.equals(mod)) {
            if (intent != null && "stop".equals(intent.getAction())) {
                WifiShareService.stopServer(host);
                wifiActive = false;
                ensureForegroundBeforeStop();
                refreshOrStop();
            } else {
                wifiActive = WifiShareService.handleStart(host, intent);
                if (wifiActive) {
                    promoteForeground(WifiShareService.ID, WifiShareService.buildNotification(host));
                } else {
                    ensureForegroundBeforeStop();
                    refreshOrStop();
                }
            }
        } else {
            String act = intent == null ? null : intent.getAction();
            if ("stop".equals(act)) {
                opsActive = false;
                ensureForegroundBeforeStop();
                refreshOrStop();
            } else {
                opsActive = FileOpService.handleStart(host, intent);
                if (opsActive) {
                    String title = intent == null ? null : intent.getStringExtra("title");
                    promoteForeground(FileOpService.ID_RUN, FileOpService.buildNotification(host, FileOps.current, title));
                } else {
                    ensureForegroundBeforeStop();
                    refreshOrStop();
                }
            }
        }
        return Service.START_NOT_STICKY;
    }

    private void ensureForegroundBeforeStop() {
        if (foregroundPromoted || host == null) return;
        Notification n = FileOpService.buildNotification(host, FileOps.current, "Quản lý tệp");
        promoteForeground(FileOpService.ID_RUN, n);
    }

    private void promoteForeground(int id, Notification n) {
        if (host == null || n == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 29) host.startForeground(id, n, 1 /* DATA_SYNC */);
            else host.startForeground(id, n);
            foregroundPromoted = true;
        } catch (Throwable ignored) {
        }
    }

    private void refreshOrStop() {
        if (host == null) return;
        if (opsActive) {
            promoteForeground(FileOpService.ID_RUN, FileOpService.buildNotification(host, FileOps.current, null));
        } else if (wifiActive) {
            promoteForeground(WifiShareService.ID, WifiShareService.buildNotification(host));
        } else {
            host.stopSelf();
        }
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        FileOps.Job j = FileOps.current;
        if (j != null) {
            j.cancelled = true;
            j.answer(FileOps.CANCEL, false);
        }
        if (host != null) {
            FileOpService.broadcastOpControl(host, "cancel");
        }
        WifiShareService.stopServer(host);
        opsActive = false;
        wifiActive = false;
        if (host != null) host.stopSelf(startId);
    }

    @Override
    public void onDestroy() {
        WifiShareService.stopServer(host);
        FileOpService.detachHost(host);
        WifiShareService.detachHost(host);
        opsActive = false;
        wifiActive = false;
        foregroundPromoted = false;
        if (instance == this) instance = null;
        host = null;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
