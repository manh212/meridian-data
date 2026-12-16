package com.khiemthi.dienthoai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telecom.Call;

/** Notification for a ringing call (CallStyle + full-screen intent) and for a call in progress. */
final class CallNotifications {
    private CallNotifications() {}

    static final int ID = 1;
    static final String INCOMING = "incoming", ONGOING = "ongoing";
    static final String ACTION_ANSWER = "com.khiemthi.dienthoai.ANSWER", ACTION_REJECT = "com.khiemthi.dienthoai.REJECT", ACTION_END = "com.khiemthi.dienthoai.END",
            ACTION_MUTE = "com.khiemthi.dienthoai.MUTE", ACTION_SPEAKER = "com.khiemthi.dienthoai.SPEAKER";

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel(INCOMING) == null) {
            NotificationChannel ch = new NotificationChannel(INCOMING, "Cuộc gọi đến", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);   // the phone's own ringtone already plays
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            try { ch.setBypassDnd(true); } catch (Exception ignored) {}
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(ONGOING) == null) {
            NotificationChannel ch = new NotificationChannel(ONGOING, "Cuộc gọi đang diễn ra", NotificationManager.IMPORTANCE_LOW);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    static void update(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Call call = CallManager.primary();
        if (call == null) { nm.cancel(ID); return; }
        channels(c);
        boolean ringing = CallManager.state(call) == Call.STATE_RINGING;
        String title = CallManager.title(c, call);
        if (title == null || title.trim().isEmpty()) title = "Số ẩn";
        Intent screenIntent = new Intent(c, CallActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        PendingIntent screen = PendingIntent.getActivity(c, 0, screenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, ringing ? INCOMING : ONGOING)
                : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call)
                .setOngoing(true)
                .setOnlyAlertOnce(!ringing)
                .setCategory(Notification.CATEGORY_CALL)
                .setContentIntent(screen)
                .setVisibility(Notification.VISIBILITY_PUBLIC);

        if (ringing) {
            b.setContentTitle("Cuộc gọi đến")
                    .setContentText(title)
                    .setPriority(Notification.PRIORITY_MAX)
                    .setFullScreenIntent(screen, true);
            if (Build.VERSION.SDK_INT >= 31) {
                Person caller = new Person.Builder().setName(title).setImportant(true).build();
                b.setStyle(Notification.CallStyle.forIncomingCall(caller, action(c, ACTION_REJECT, 1), action(c, ACTION_ANSWER, 2)));
            } else {
                b.addAction(android.R.drawable.stat_sys_phone_call, "Từ chối", action(c, ACTION_REJECT, 1))
                        .addAction(android.R.drawable.stat_sys_phone_call, "Trả lời", action(c, ACTION_ANSWER, 2));
            }
        } else {
            boolean muted = CallManager.muted(), speaker = CallManager.speakerOn();
            b.setContentTitle("Đang gọi: " + title);
            if (Build.VERSION.SDK_INT >= 31) {
                Person caller = new Person.Builder().setName(title).setImportant(true).build();
                b.setStyle(Notification.CallStyle.forOngoingCall(caller, action(c, ACTION_END, 3)));
                b.addAction(android.R.drawable.stat_sys_phone_call, muted ? "Bật micrô" : "Tắt micrô", action(c, ACTION_MUTE, 4))
                        .addAction(android.R.drawable.stat_sys_phone_call, speaker ? "Tắt loa ngoài" : "Bật loa ngoài", action(c, ACTION_SPEAKER, 5));
            } else {
                b.addAction(android.R.drawable.stat_sys_phone_call, muted ? "Bật micrô" : "Tắt micrô", action(c, ACTION_MUTE, 4))
                        .addAction(android.R.drawable.stat_sys_phone_call, speaker ? "Tắt loa ngoài" : "Bật loa ngoài", action(c, ACTION_SPEAKER, 5))
                        .addAction(android.R.drawable.stat_sys_phone_call, "Kết thúc", action(c, ACTION_END, 3));
            }
            long at = CallManager.connectedAt(call);
            if (at > 0) b.setWhen(at).setUsesChronometer(true).setShowWhen(true);
            else b.setContentText("Đang kết nối");
        }
        try {
            Notification n = b.build();
            if (ringing) n.flags |= Notification.FLAG_INSISTENT;
            nm.notify(ID, n);
        } catch (Exception ignored) {}
    }

    private static PendingIntent action(Context c, String action, int code) {
        return PendingIntent.getBroadcast(c, code, new Intent(c, Receiver.class).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Buttons on the notification. */
    public static class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String a = intent.getAction();
            if (CallbackAlarm.handleAction(context, intent)) return;
            if (ACTION_ANSWER.equals(a)) { CallManager.answer(CallManager.ringing()); CallManager.showScreen(); }
            else if (ACTION_REJECT.equals(a)) CallManager.reject(CallManager.ringing());
            else if (ACTION_END.equals(a)) CallManager.end(CallManager.primary());
            else if (ACTION_MUTE.equals(a)) { CallManager.setMuted(!CallManager.muted()); CallManager.postChanged(); }
            else if (ACTION_SPEAKER.equals(a)) { CallManager.setSpeaker(!CallManager.speakerOn()); CallManager.postChanged(); }
        }
    }
}
