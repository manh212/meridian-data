package com.ngocnhi.tinnhan;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import android.service.notification.StatusBarNotification;

/**
 * THÔNG BÁO TIN MỚI
 *  - Nội dung đọc gọn: cảnh báo lừa đảo, mã OTP, số dư được đặt lên trước.
 *  - Nút: Trả lời ngay trong thông báo, Đã đọc, Sao chép mã OTP.
 *  - Người có âm báo riêng: thông báo im lặng và ứng dụng tự phát giai điệu của người đó.
 *  - Báo số tin chưa đọc cho Meridian Launcher.
 */
public class TnNotify {

    static final String CH_MSG = "tin_moi", CH_QUIET = "tin_moi_am_rieng", CH_INFO = "thong_tin";
    private static final String TAG = "meridian_sms";
    private static final int INFO_ID = 1;

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel a = new NotificationChannel(CH_MSG, "Tin nhắn mới", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(a);
        NotificationChannel b = new NotificationChannel(CH_QUIET, "Tin nhắn mới của người có âm báo riêng", NotificationManager.IMPORTANCE_HIGH);
        b.setSound(null, null);
        nm.createNotificationChannel(b);
        NotificationChannel i = new NotificationChannel(CH_INFO, "Kết quả gửi tin", NotificationManager.IMPORTANCE_DEFAULT);
        nm.createNotificationChannel(i);
    }

    private static Notification.Builder builder(Context c, String ch) {
        channels(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, ch) : new Notification.Builder(c);
        // The host declares icons on components, so ApplicationInfo.icon may be zero.
        return b.setSmallIcon(android.R.drawable.stat_notify_chat);
    }

    private static int immutable() {
        return Build.VERSION.SDK_INT >= 23 ? 0x04000000 : 0;
    }

    private static int mutable() {
        return Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0;
    }

    /** Có tin mới. */
    static void newMessage(Context c, long thread, String address, String body) {
        String name = Tn.display(c, address);
        String text = TnSmart.spoken(address, body);
        String code = TnSmart.otp(body);
        int tone = Tn.toneOf(c, address);
        Notification.Builder b = builder(c, tone >= 0 ? CH_QUIET : CH_MSG)
                .setContentTitle(name)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH);
        if (tone < 0 && Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_ALL);
        Intent open = TnComponents.threadIntent(c).putExtra("thread", thread).putExtra("address", address)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        b.setContentIntent(PendingIntent.getActivity(c, (int) thread, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable()));
        if (code != null) {
            Intent cp = TnComponents.actionReceiverIntent(c).setAction(TnActionReceiver.ACTION_COPY)
                    .putExtra("code", code).putExtra("thread", thread);
            b.addAction(new Notification.Action.Builder(0, "Sao chép mã " + code,
                    PendingIntent.getBroadcast(c, (int) thread * 10 + 1, cp, PendingIntent.FLAG_UPDATE_CURRENT | immutable())).build());
        }
        if (Build.VERSION.SDK_INT >= 24 && Tn.isPhone(address)) {
            Intent rp = TnComponents.actionReceiverIntent(c).setAction(TnActionReceiver.ACTION_REPLY)
                    .putExtra("thread", thread).putExtra("address", address);
            RemoteInput ri = new RemoteInput.Builder("reply").setLabel("Nhập câu trả lời").build();
            b.addAction(new Notification.Action.Builder(0, "Trả lời",
                    PendingIntent.getBroadcast(c, (int) thread * 10 + 2, rp, PendingIntent.FLAG_UPDATE_CURRENT | mutable()))
                    .addRemoteInput(ri).build());
        }
        Intent rd = TnComponents.actionReceiverIntent(c).setAction(TnActionReceiver.ACTION_READ).putExtra("thread", thread);
        b.addAction(new Notification.Action.Builder(0, "Đã đọc",
                PendingIntent.getBroadcast(c, (int) thread * 10 + 3, rd, PendingIntent.FLAG_UPDATE_CURRENT | immutable())).build());
        try {
            nm(c).notify(TAG, (int) thread + 100, b.build());
        } catch (Exception e) {
            TnInit.log(c, "Hiện thông báo", TnInit.stack(e), false);
        }
        if (tone >= 0) TnSound.play(c, TnSound.RIENG + tone);
        if (code != null && Tn.prefs(c).getBoolean("auto_copy_otp", false)) copy(c, code);
        updateBadge(c);
    }

    static void copy(final Context c, final String text) {
        if (c == null || text == null || text.isEmpty()) return;
        Runnable r = new Runnable() {
            public void run() {
                try {
                    if (!PluginHostBridge.setClipboardText(c, text)) {
                        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Mã", text));
                    }
                } catch (Exception ignored) {
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else new Handler(Looper.getMainLooper()).post(r);
    }

    /** Thông báo kết quả (gửi lỗi, tin hẹn giờ đã gửi). */
    static void info(Context c, String text) {
        Intent open = TnComponents.conversationsIntent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Notification.Builder b = builder(c, CH_INFO)
                .setContentTitle("Tin nhắn")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable()));
        try {
            nm(c).notify(TAG, INFO_ID, b.build());
        } catch (Exception ignored) {
        }
    }

    static void cancelInfo(Context c) {
        try {
            nm(c).cancel(TAG, INFO_ID);
        } catch (Exception ignored) {
        }
    }

    static void cancel(Context c, long thread) {
        try {
            nm(c).cancel(TAG, (int) thread + 100);
        } catch (Exception ignored) {
        }
    }

    static void cancelAll(Context c) {
        try {
            NotificationManager m = nm(c);
            if (m == null) return;
            if (Build.VERSION.SDK_INT >= 23) {
                StatusBarNotification[] active = m.getActiveNotifications();
                if (active != null) {
                    for (StatusBarNotification sbn : active) {
                        if (TAG.equals(sbn.getTag())) m.cancel(TAG, sbn.getId());
                    }
                }
            } else {
                m.cancel(TAG, INFO_ID);
            }
        } catch (Exception ignored) {
        }
    }

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /** Báo số tin chưa đọc cho màn hình chính (Meridian Launcher nghe kiểu báo này). */
    static void updateBadge(Context c) {
        try {
            Intent i = new Intent("android.intent.action.BADGE_COUNT_UPDATE");
            i.putExtra("badge_count", TnSms.unreadTotal(c));
            i.putExtra("badge_count_package_name", c.getPackageName());
            i.putExtra("badge_count_class_name", TnComponents.HOST_CONVERSATIONS);
            c.sendBroadcast(i);
        } catch (Exception ignored) {
        }
    }
}
