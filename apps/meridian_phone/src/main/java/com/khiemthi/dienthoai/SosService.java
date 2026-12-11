package com.khiemthi.dienthoai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.CallLog;
import android.telecom.TelecomManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SOS khẩn cấp running: a short countdown to cancel, then the people of the list one by one, each up to the set
 * number of tries, until one answers. After each call a text message with your position goes to that person.
 * The screen stays on the whole time so the calls keep going. Also sends your position to a relative who keeps
 * calling while you do not answer.
 */
public class SosService extends Service {
    static final String ACTION_START = "com.khiemthi.dienthoai.SOS_START", ACTION_STOP = "com.khiemthi.dienthoai.SOS_STOP",
            ACTION_MISSED = "com.khiemthi.dienthoai.SOS_MISSED";
    static final String EXTRA_FROM = "from", EXTRA_NUMBER = "number";
    private static final int NOTICE_ID = 7;
    private static final String CHANNEL = "sos";

    interface Listener { void changed(); }

    static volatile boolean running, finished;
    static volatile String status = "";
    static volatile int secondsLeft;
    private static Listener listener;
    private static final Handler main = new Handler(Looper.getMainLooper());

    static void listen(Listener l) { listener = l; }

    private volatile boolean cancelled;
    private Thread worker;
    private PowerManager.WakeLock wake;
    private int jobs;

    static void start(Context c, String from) {
        if (running) { SosActivity.show(c); return; }
        Intent i = new Intent(c, SosService.class).setAction(ACTION_START).putExtra(EXTRA_FROM, from);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            // Android refused a service from the background: the SOS screen starts it instead
        }
        SosActivity.show(c);
    }

    static void stop(Context c) {
        try { c.startService(new Intent(c, SosService.class).setAction(ACTION_STOP)); } catch (Exception ignored) {}
    }

    /** A call from this number was not answered (from the call screen, a moment after the call ended). */
    static void missedCall(Context c, String number) {
        Sos.Setup s = Sos.setup(c);
        if (!s.missed || Sos.find(s, number) < 0) return;
        Intent i = new Intent(c, SosService.class).setAction(ACTION_MISSED).putExtra(EXTRA_NUMBER, number);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            // no foreground service allowed now: do it without one
            new Thread(() -> reassure(c.getApplicationContext(), number)).start();
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(a)) {
            cancelled = true;
            if (worker != null) worker.interrupt();
            if (running) set("Đã dừng SOS.");
            running = false;
            finished = true;
            done();
            return START_NOT_STICKY;
        }
        boolean sos = running || !ACTION_MISSED.equals(a);
        foreground(sos ? "SOS khẩn cấp đang chạy" : "Đang gửi vị trí cho người thân", sos);
        if (ACTION_MISSED.equals(a)) {
            String number = intent.getStringExtra(EXTRA_NUMBER);
            jobs++;
            new Thread(() -> { reassure(getApplicationContext(), number); main.post(this::done); }).start();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        running = true;
        finished = false;
        cancelled = false;
        jobs++;
        keepScreenOn();
        worker = new Thread(this::run, "sos");
        worker.start();
        return START_NOT_STICKY;
    }

    private void done() {
        if (--jobs > 0) return;
        jobs = 0;
        if (wake != null && wake.isHeld()) wake.release();
        wake = null;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    private void foreground(String text, boolean sos) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "SOS khẩn cấp", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, SosActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SosService.class).setAction(ACTION_STOP), flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(text).setContentIntent(open).setOngoing(true)
                .setCategory(Notification.CATEGORY_ALARM);
        if (sos) {
            b.addAction(new Notification.Action.Builder(null, "Dừng SOS", stop).build());
            b.setFullScreenIntent(open, true);
        }
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                int type = SosLocation.allowed(this) ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
                try { startForeground(NOTICE_ID, n, type); }
                catch (Exception e) { startForeground(NOTICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); }
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTICE_ID, n, SosLocation.allowed(this) ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : 0);
            } else startForeground(NOTICE_ID, n);
        } catch (Exception ignored) {}
    }

    /** Keeps the screen on (and turns it on) so Android does not put the phone to sleep between calls. */
    @SuppressWarnings("deprecation")
    private void keepScreenOn() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            wake = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "dienthoai:sos");
            wake.acquire(60 * 60 * 1000L);
        } catch (Exception ignored) {}
    }

    private static void set(String s) {
        status = s;
        main.post(() -> { if (listener != null) listener.changed(); });
    }

    // ---------- the calls ----------

    private void run() {
        Context c = getApplicationContext();
        Sos.Setup s = Sos.setup(c);
        try {
            for (int left = s.countdown; left > 0; left--) {
                if (cancelled) return;
                secondsLeft = left;
                set("SOS sẽ gọi sau " + left + " giây. Bấm Dừng SOS để hủy.");
                vibrate(c, 400);
                Thread.sleep(1000);
            }
            secondsLeft = 0;
            if (s.people.isEmpty()) { set("Chưa có số nào trong danh sách SOS. Hãy thêm số người thân."); return; }
            Set<Integer> texted = new HashSet<>();
            Message msg = new Message();
            List<Sos.Step> plan = Sos.plan(s.people.size(), s.tries);
            boolean answered = false;
            Sos.Person who = null;
            for (int i = 0; i < plan.size() && !cancelled; i++) {
                Sos.Step st = plan.get(i);
                who = s.people.get(st.person);
                waitWhileInCall(c, 10 * 60_000);
                if (cancelled) return;
                set("Đang gọi " + who.label() + ", lần " + st.attempt + " trên " + s.tries + ".");
                long start = System.currentTimeMillis();
                String number = who.number;
                main.post(() -> {
                    List<SimCards.Sim> sims = SimCards.list(c);
                    SimCards.Sim sim = SimCards.fixed(c, sims);
                    if (sim == null && !sims.isEmpty()) sim = sims.get(0);
                    try { SimCards.callReal(c, number, sim); } catch (Exception ignored) {}
                });
                // the call starts, then ends (no answer, busy, or a talk)
                long until = System.currentTimeMillis() + 15_000;
                while (!inCall(c) && System.currentTimeMillis() < until && !cancelled) Thread.sleep(500);
                waitWhileInCall(c, 5 * 60_000);
                if (cancelled) return;
                answered = answered(c, number, start);
                if (s.sms == Sos.SMS_EVERY_CALL || (s.sms == Sos.SMS_ONCE && !texted.contains(st.person))) {
                    set((answered ? who.label() + " đã nghe máy. " : "") + "Đang gửi tin nhắn vị trí cho " + who.label() + ".");
                    boolean sent = SosLocation.sms(c, number, msg.text(c, s));
                    if (sent) texted.add(st.person);
                }
                if (answered) break;
                if (!cancelled) Thread.sleep(2000);
            }
            if (cancelled) return;
            set(answered && who != null ? who.label() + " đã nghe máy. SOS đã dừng gọi." : "Đã gọi hết danh sách SOS mà chưa ai nghe máy.");
        } catch (InterruptedException ignored) {
        } finally {
            running = false;
            finished = true;
            set(status);
            main.post(this::done);
        }
    }

    /** The message is made again only when the last position is over a minute old, so it does not delay each call. */
    private static final class Message {
        private String text;
        private long at;

        String text(Context c, Sos.Setup s) {
            if (text == null || System.currentTimeMillis() - at > 60_000) {
                text = SosLocation.compose(c, 20_000, (f, a, b, now) -> Sos.message(s.me, f, a, b, now));
                at = System.currentTimeMillis();
            }
            return text;
        }
    }

    private boolean inCall(Context c) {
        try {
            TelecomManager t = c.getSystemService(TelecomManager.class);
            return t != null && t.isInCall();
        } catch (SecurityException e) {
            return false;
        }
    }

    private void waitWhileInCall(Context c, long max) throws InterruptedException {
        long until = System.currentTimeMillis() + max;
        while (inCall(c) && System.currentTimeMillis() < until && !cancelled) Thread.sleep(700);
    }

    /** The call log tells: an outgoing call to this number since `start` with talk time was answered. */
    private static boolean answered(Context c, String number, long start) throws InterruptedException {
        String key = PhoneNumbers.key(number);
        for (int i = 0; i < 8; i++) {
            try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.NUMBER, CallLog.Calls.DURATION},
                    CallLog.Calls.TYPE + "=? AND " + CallLog.Calls.DATE + ">=?",
                    new String[]{String.valueOf(CallLog.Calls.OUTGOING_TYPE), String.valueOf(start - 5000)}, CallLog.Calls.DATE + " DESC")) {
                boolean seen = false;
                while (cur != null && cur.moveToNext()) {
                    if (!key.equals(PhoneNumbers.key(cur.getString(0)))) continue;
                    seen = true;
                    if (cur.getLong(1) > 0) return true;
                }
                if (seen) return false;
            } catch (Exception e) {
                return false;
            }
            Thread.sleep(1000);   // the call log is written a moment after the call
        }
        return false;
    }

    static void vibrate(Context c, long ms) {
        if (PhoneHost.vibrate(c, ms, 200)) return;
        try {
            Vibrator v = c.getSystemService(Vibrator.class);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        } catch (Exception ignored) {}
    }

    // ---------- a relative keeps calling ----------

    private static void reassure(Context c, String number) {
        try {
            Thread.sleep(3000);   // the call log is written a moment after the call
            Sos.Setup s = Sos.setup(c);
            int who = Sos.find(s, number);
            if (who < 0) return;
            long now = System.currentTimeMillis();
            String key = PhoneNumbers.key(number);
            List<Long> times = new ArrayList<>();
            try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls.NUMBER, CallLog.Calls.DATE},
                    "(" + CallLog.Calls.TYPE + "=? OR " + CallLog.Calls.TYPE + "=?) AND " + CallLog.Calls.DATE + ">=?",
                    new String[]{String.valueOf(CallLog.Calls.MISSED_TYPE), String.valueOf(CallLog.Calls.REJECTED_TYPE),
                            String.valueOf(now - s.missedMinutes * 60_000L)}, null)) {
                while (cur != null && cur.moveToNext()) if (key.equals(PhoneNumbers.key(cur.getString(0)))) times.add(cur.getLong(1));
            }
            if (!Sos.missedEnough(times, now, s.missedCount, s.missedMinutes)) return;
            // once per period for each person
            String sentKey = "reassured_" + key;
            if (now - Sos.state(c).getLong(sentKey, 0) < s.missedMinutes * 60_000L) return;
            String text = SosLocation.compose(c, 20_000, (f, a, b, t) -> Sos.reassure(s.me, f, a, b, t));
            if (SosLocation.sms(c, s.people.get(who).number, text)) Sos.state(c).edit().putLong(sentKey, now).apply();
        } catch (Exception ignored) {}
    }
}
