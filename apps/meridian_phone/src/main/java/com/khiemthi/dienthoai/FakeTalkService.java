package com.khiemthi.dienthoai;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Keeps the microphone usable for the fake call's conversation while the screen is off. */
public class FakeTalkService extends Service {
    private static final int NOTICE_ID = 6;

    static void start(Context c) {
        if (!ReaderAccess.enabled(c)) return;
        try {
            Intent i = new Intent(c, FakeTalkService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) {
            // the call screen is open, so the microphone works without it
        }
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, FakeTalkService.class)); } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @SuppressWarnings("deprecation")
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!ReaderAccess.enabled(this)) { stopSelf(); return START_NOT_STICKY; }
        CallNotifications.channels(this);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CallNotifications.ONGOING) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle("Đang trong cuộc gọi").setOngoing(true)
                .setCategory(Notification.CATEGORY_CALL).build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NOTICE_ID, n);
        } catch (Exception e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        stopForeground(true);
        super.onDestroy();
    }
}
