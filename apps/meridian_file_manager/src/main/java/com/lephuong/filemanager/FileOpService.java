package com.lephuong.filemanager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Giữ cho việc chép, di chuyển, nén... tiếp tục chạy khi người dùng rời ứng dụng.
 * Hiện thông báo có thanh tiến độ, nút Tạm dừng và Huỷ. Việc xong thì báo kết quả.
 */
public class FileOpService extends Service {

    private static final String CHANNEL = "file_ops";
    public static final String ACTION_OP_CONTROL = "com.lephuong.filemanager.OP_CONTROL";
    static final int ID_RUN = 41, ID_DONE = 42;
    private static volatile Service hostService;
    private static volatile Context appCtx;
    private static FileOpService instance;

    static void attachHost(Service s) {
        hostService = s;
        if (s != null) {
            appCtx = s.getApplicationContext();
            channel(s);
        }
    }

    static void detachHost(Service s) {
        if (hostService == s) hostService = null;
    }

    public static void start(Context c) {
        start(c, FileOps.current != null ? FileOps.current.title : null);
    }

    public static void start(Context c, String title) {
        if (c != null) appCtx = c.getApplicationContext();
        Intent i = FileManagerServiceHost.buildIntent(c, FileManagerServiceHost.MODULE_OPS, null);
        if (title != null) i.putExtra("title", title);
        FileManagerServiceHost.startModule(c, i);
    }

    static void broadcastOpControl(Context c, String op) {
        if (c == null || op == null) return;
        try {
            Intent b = new Intent(ACTION_OP_CONTROL);
            b.setPackage(c.getPackageName());
            b.putExtra("op", op);
            c.sendBroadcast(b);
        } catch (Exception ignored) {
        }
    }

    static boolean handleStart(Service s, Intent intent) {
        if (s != null) {
            appCtx = s.getApplicationContext();
            channel(s);
        }
        String a = intent == null ? null : intent.getAction();
        FileOps.Job j = FileOps.current;
        if ("pause".equals(a)) {
            if (j != null) {
                j.paused = !j.paused;
                update(s, j);
            } else if (s != null) {
                broadcastOpControl(s, "pause");
            }
            return true;
        }
        if ("cancel".equals(a)) {
            if (j != null) {
                j.cancelled = true;
                j.answer(FileOps.CANCEL, false);
            } else if (s != null) {
                broadcastOpControl(s, "cancel");
            }
            return false;
        }
        String title = intent == null ? null : intent.getStringExtra("title");
        return (j != null && !j.finished) || (title != null && title.length() > 0);
    }

    static Notification buildNotification(Context c, FileOps.Job j, String fallbackTitle) {
        return build(c, j, fallbackTitle);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        channel(this);
        Notification n = build(this, FileOps.current);
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID_RUN, n, 1 /* DATA_SYNC */);
        else startForeground(ID_RUN, n);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        FileOps.Job j = FileOps.current;
        if (j != null && "pause".equals(a)) {
            j.paused = !j.paused;
            update(j);
        } else if (j != null && "cancel".equals(a)) {
            j.cancelled = true;
            j.answer(FileOps.CANCEL, false);
        }
        if (j == null || j.finished) stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        FileOps.Job j = FileOps.current;
        if (j != null) {
            j.cancelled = true;
            j.answer(FileOps.CANCEL, false);
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Chép và di chuyển tệp", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private static PendingIntent action(Context c, String a, int code) {
        Intent i = FileManagerServiceHost.buildIntent(c, FileManagerServiceHost.MODULE_OPS, a);
        int f = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        return PendingIntent.getService(c, code, i, f | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent openApp(Context c) {
        Intent i = FmUri.launcherIntent(c, null, null);
        int f = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        return PendingIntent.getActivity(c, 3, i, f | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification build(Context c, FileOps.Job j) {
        return build(c, j, null);
    }

    @SuppressWarnings("deprecation")
    private static Notification build(Context c, FileOps.Job j, String fallbackTitle) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(openApp(c));
        if (j == null) {
            b.setContentTitle(fallbackTitle != null && fallbackTitle.length() > 0 ? fallbackTitle : "Đang chuẩn bị");
            b.setProgress(100, 0, true);
            b.addAction(android.R.drawable.ic_media_pause, "Tạm dừng", action(c, "pause", 1));
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Huỷ", action(c, "cancel", 2));
            return b.build();
        }
        String text = j.conflictName != null ? "Trùng tên: " + j.conflictName + ". Mở ứng dụng để chọn"
                : (j.current.length() > 0 ? j.current : "") + (j.eta().length() > 0 ? ", " + j.eta() : "");
        b.setContentTitle(j.title + ", " + j.percent() + "%" + (j.paused ? ", đang tạm dừng" : ""))
                .setContentText(text)
                .setProgress(100, j.percent(), j.totalBytes == 0 && j.totalItems == 0);
        b.addAction(android.R.drawable.ic_media_pause, j.paused ? "Tiếp tục" : "Tạm dừng", action(c, "pause", 1));
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Huỷ", action(c, "cancel", 2));
        return b.build();
    }

    public static void update(FileOps.Job j) {
        Context c = hostService != null ? hostService : (instance != null ? instance : appCtx);
        update(c, j);
    }

    public static void update(Context c, FileOps.Job j) {
        if (c == null) return;
        try {
            channel(c);
            ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).notify(ID_RUN, build(c, j, null));
        } catch (Exception ignored) {
        }
    }

    /** Việc xong: bỏ thông báo tiến độ, hiện thông báo kết quả (khi người dùng không ở trong ứng dụng). */
    @SuppressWarnings("deprecation")
    public static void finish(Context c, FileOps.Job j) {
        FileManagerServiceHost.stopModule(FileManagerServiceHost.MODULE_OPS);
        try {
            c.startService(FileManagerServiceHost.buildIntent(c, FileManagerServiceHost.MODULE_OPS, "stop"));
        } catch (Exception ignored) {
        }
        try {
            ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).cancel(ID_RUN);
        } catch (Exception ignored) {
        }
        FileOpService s = instance;
        if (s != null) {
            if (Build.VERSION.SDK_INT >= 24) s.stopForeground(STOP_FOREGROUND_REMOVE);
            else s.stopForeground(true);
            s.stopSelf();
        }
        if (FileActivity.visible) return;
        try {
            channel(c);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            String t = j.ok ? j.message : (j.cancelled ? j.title + ": đã huỷ" : j.title + ": không thành công");
            b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(t).setAutoCancel(true)
                    .setContentIntent(openApp(c));
            if (!j.errors.isEmpty()) b.setContentText(j.errors.get(0));
            ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).notify(ID_DONE, b.build());
        } catch (Exception ignored) {
        }
    }
}
