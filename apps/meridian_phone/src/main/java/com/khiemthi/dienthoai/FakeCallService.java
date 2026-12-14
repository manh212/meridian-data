package com.khiemthi.dienthoai;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.CallLog;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * One fake call at a time: rings with the phone's own ringtone and vibration (following the ringer mode and
 * Do Not Disturb), reads the caller's name like a real call, then plays the sentences through the earpiece
 * with their silences, and hangs up by itself. Rejected or unanswered calls ring again later if asked.
 */
public class FakeCallService extends Service {
    static final int RINGING = 1, ACTIVE = 2, ENDED = 3;
    static final int NOTICE_ID = 5, REDIAL_NOTICE_BASE = 1000, MISSED_NOTICE_BASE = 3000;
    static final String ACTION_START = "start", ACTION_ANSWER = "answer", ACTION_REJECT = "reject", ACTION_END = "end",
            ACTION_MUTE = "mute", ACTION_SPEAKER = "speaker", ACTION_HOLD = "hold";
    static final long RING_MS = 30_000;

    interface Listener { void onFakeChanged(); }

    static FakeCallService instance;
    static FakeCalls.Call call;
    static int state;
    static long ringAt, answeredAt;
    static boolean muted, speaker, held, redialRun;
    private static final List<Listener> listeners = new ArrayList<>();

    static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    static void removeListener(Listener l) { listeners.remove(l); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Ringtone ringtone;
    private Vibrator vibrator;
    private final PhoneHost.Repeater announcer = new PhoneHost.Repeater();
    private FakeTalk talk;
    private Runnable stopReaderWatch;
    private ShakeDetector shake;
    private PowerManager.WakeLock wake;
    private int savedMode = -1;

    static boolean busy() { return state == RINGING || state == ACTIVE || FakeConnectionService.busy(); }

    /** Starts a fake call strictly through Android Telecom (no standalone fallback). */
    static void ring(Context c, int id, boolean redial) {
        if (!ReaderAccess.enabled(c)) return;
        if (!FakeCalls.isFeatureEnabled(c)) return;
        if (!FakeConnectionService.enabled(c)) {
            PhoneHost.speakDirect(c, "Cuộc gọi giả chưa kết nối tài khoản gọi Trợ lý gọi nên không thể đổ chuông.", true);
            return;
        }
        FakeConnectionService.ring(c, id, redial);
    }

    static void command(Context c, String action) {
        if (instance != null) instance.handle(action);
        else c.startService(new Intent(c, FakeCallService.class).setAction(action));
    }

    /** A real call came in or went out: the fake call steps aside. */
    static void yieldToRealCall() {
        FakeConnectionService.yieldToRealCall();
        if (instance == null) return;
        if (state == RINGING) instance.missed();
        else if (state == ACTIVE) instance.hangUp(false);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(a)) start(intent.getIntExtra(FakeCalls.EXTRA_ID, 0), intent.getBooleanExtra("redial", false));
        else if (a != null) handle(a);
        if (state != RINGING && state != ACTIVE && state != ENDED) stopSelf();
        return START_NOT_STICKY;
    }

    private void foreground(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTICE_ID, n);
        } catch (Exception e) {
            try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE_ID, n); } catch (Exception ignored) {}
        }
    }

    private void start(int id, boolean redial) {
        if (!ReaderAccess.enabled(this)) { stopSelf(); return; }
        FakeCalls.Call c = FakeCalls.call(this, id);
        if (c == null) { if (state != RINGING && state != ACTIVE) stopSelf(); return; }
        boolean self = state == RINGING || state == ACTIVE;
        if (self || busy() || realCallInProgress(this)) {
            // another call is on: ring a minute after
            if (!self) foreground(notice(c, true));
            FakeCalls.postpone(this, id, redial, 60_000);
            if (!self) { stopForeground(true); stopSelf(); }
            return;
        }
        call = c;
        redialRun = redial;
        state = RINGING;
        stopReaderWatch = ReaderAccess.watch(this, this::stopSelf);
        ringAt = System.currentTimeMillis();
        muted = false; speaker = false; held = false;
        FakeTalk.prewarm(this, c);
        prepare(this, c, redial);
        foreground(notice(c, true));
        wakeScreen();
        startRinging();
        startWatchers();
        try { startActivity(new Intent(this, FakeCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
        main.postDelayed(this::missed, RING_MS);
        changed();
    }

    /** Before a ring: no redial pending any more; the next ring of a repeating call; a one-off call is used up. */
    static void prepare(Context ctx, FakeCalls.Call c, boolean redial) {
        FakeCalls.cancelRedial(ctx, c.id);
        if (redial) return;
        if (c.type == FakeSchedule.AFTER || c.type == FakeSchedule.ONCE) { c.on = false; FakeCalls.put(ctx, c); }
        FakeCalls.schedule(ctx, c);
    }

    static boolean realCallInProgress(Context ctx) {
        for (android.telecom.Call x : CallManager.all()) if (!CallManager.isFake(x)) return true;
        try {
            TelephonyManager t = (TelephonyManager) ctx.getSystemService(TELEPHONY_SERVICE);
            //noinspection deprecation
            return t != null && SimCards.allowed(ctx) && !FakeConnectionService.busy() && t.getCallState() != TelephonyManager.CALL_STATE_IDLE;
        } catch (Exception e) { return false; }
    }

    void handle(String a) {
        switch (a) {
            case ACTION_ANSWER: answer(); break;
            case ACTION_REJECT: reject(); break;
            case ACTION_END: if (state == RINGING) reject(); else hangUp(true); break;
            case ACTION_MUTE: muted = !muted; changed(); break;
            case ACTION_SPEAKER: setSpeaker(!speaker); break;
            case ACTION_HOLD: held = !held; changed(); break;
            default:
        }
    }

    // ---------- ringing ----------

    private boolean mayRing() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return false;
        return dndAllows();
    }

    private boolean dndAllows() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL) return true;
        if (Build.VERSION.SDK_INT >= 33 && call != null && !call.number.isEmpty()) {
            try { return nm.matchesCallFilter(Uri.fromParts("tel", call.number, null)); } catch (Exception e) { return false; }
        }
        return false;
    }

    private boolean mayVibrate() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null || !dndAllows()) return false;
        int mode = am.getRingerMode();
        if (mode == AudioManager.RINGER_MODE_VIBRATE) return true;
        if (mode != AudioManager.RINGER_MODE_NORMAL) return false;
        return Settings.System.getInt(getContentResolver(), "vibrate_when_ringing", 0) == 1;
    }

    @SuppressWarnings("deprecation")
    private void startRinging() {
        if (mayRing()) {
            try {
                Uri u = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE);
                if (u == null) u = Settings.System.DEFAULT_RINGTONE_URI;
                ringtone = RingtoneManager.getRingtone(this, u);
                if (ringtone != null) {
                    ringtone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                    if (Build.VERSION.SDK_INT >= 28) ringtone.setLooping(true);
                    ringtone.play();
                }
            } catch (Exception ignored) {}
            if (Prefs.bool(this, Prefs.ANNOUNCE)) {
                int repeats = Prefs.integer(this, Prefs.ANNOUNCE_REPEAT);
                announcer.start(this, announcement(), repeats <= 0 ? 30 : repeats);
            }
        }
        if (mayVibrate() && vibrator != null) {
            long[] pattern = {0, 1000, 1000};
            if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
            else vibrator.vibrate(pattern, 0);
        }
    }

    /** Same sentence as for a real call: "Mẹ đang gọi, vào SIM 1 Viettel". */
    private String announcement() {
        StringBuilder who = new StringBuilder();
        if (!call.name.isEmpty()) who.append(call.name);
        else if (call.number.isEmpty()) who.append("Số ẩn");
        else {
            who.append("số ").append(PhoneNumbers.spoken(call.number));
            if (!call.network().isEmpty()) who.append(", ").append(call.network());
        }
        StringBuilder t = new StringBuilder(Prefs.announceText(Prefs.text(this, Prefs.ANNOUNCE_TEXT), who.toString()));
        if (t.length() > 0) t.setCharAt(0, Character.toUpperCase(t.charAt(0)));
        String sim = simName(this);
        if (!sim.isEmpty() && SimCards.list(this).size() >= 2) t.append(", vào ").append(sim);
        return t.toString();
    }

    static String simName(Context c) {
        if (call == null || call.sim < 0) return "";
        List<SimCards.Sim> sims = SimCards.list(c);
        for (SimCards.Sim s : sims) if (s.slot == call.sim) return s.name(sims.size() >= 2);
        return "SIM " + (call.sim + 1);
    }

    /** A short press of a volume key: quiet, still ringing on screen. */
    static void silence() { if (instance != null) instance.stopRinging(); }

    private void stopRinging() {
        main.removeCallbacksAndMessages(null);
        if (state == RINGING) main.postDelayed(this::missed, Math.max(1000, RING_MS - (System.currentTimeMillis() - ringAt)));
        if (ringtone != null) try { ringtone.stop(); } catch (Exception ignored) {}
        ringtone = null;
        if (vibrator != null) vibrator.cancel();
        announcer.stop();
    }

    private void wakeScreen() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm == null || pm.isInteractive()) return;
            //noinspection deprecation
            wake = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "dienthoai:fake");
            wake.acquire(15000);
        } catch (Exception ignored) {}
    }

    // ---------- answer, talk, hang up ----------

    void answer() {
        if (!ReaderAccess.enabled(this)) { stopSelf(); return; }
        if (state != RINGING) return;
        stopRinging();
        main.removeCallbacksAndMessages(null);
        state = ACTIVE;
        answeredAt = System.currentTimeMillis();
        call.attempts = 0;
        FakeCalls.Call saved = FakeCalls.call(this, call.id);
        if (saved != null) { saved.attempts = 0; FakeCalls.put(this, saved); }
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) { savedMode = am.getMode(); try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Exception ignored) {} }
        setSpeaker(Prefs.bool(this, Prefs.SPEAKER_IN));
        if (Prefs.bool(this, Prefs.VIBRATE_CONNECT)) CallManager.vibrate(this, new long[]{0, 120});
        talk = new FakeTalk(this, call, new FakeTalk.Host() {
            @Override public void remoteHangUp() { hangUp(false); }
            @Override public boolean muted() { return muted || held; }
        });
        talk.start();
        int length = call.length > 0 ? call.length : talk.talks() ? 600 : 0;   // a conversation ends by itself after 10 minutes at most
        if (length > 0) main.postDelayed(() -> hangUp(false), length * 1000L);
        foreground(notice(call, false));
        changed();
    }

    private void releasePlayer() {
        if (talk != null) talk.stop();
        talk = null;
    }

    @SuppressWarnings("deprecation")
    void setSpeaker(boolean on) {
        speaker = on;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) {
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    if (on) {
                        for (AudioDeviceInfo d : am.getAvailableCommunicationDevices())
                            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) { am.setCommunicationDevice(d); break; }
                    } else am.clearCommunicationDevice();
                } else am.setSpeakerphoneOn(on);
            } catch (Exception ignored) {}
        }
        if (state == ACTIVE) foreground(notice(call, false));
        changed();
    }

    /** byUser: you pressed Kết thúc; otherwise the other side hung up (time is up) or a real call came. */
    void hangUp(boolean byUser) {
        if (state != ACTIVE) return;
        main.removeCallbacksAndMessages(null);
        boolean needReminderSnooze = call != null && call.reminderMode && call.id > 0
                && (talk == null || (!talk.isReminderConfirmed() && !talk.isReminderSnoozed()));
        releasePlayer();
        held = false;
        long seconds = (System.currentTimeMillis() - answeredAt) / 1000;
        if (needReminderSnooze) planRedial();
        if (!byUser) beep();
        restoreAudio();
        FakeCalls.writeLog(this, call, CallLog.Calls.INCOMING_TYPE, answeredAt, seconds);
        if (Prefs.bool(this, Prefs.VIBRATE_END)) CallManager.vibrate(this, new long[]{0, 120, 120, 120});
        finishCall();
    }

    void reject() {
        if (state != RINGING) return;
        stopRinging();
        main.removeCallbacksAndMessages(null);
        FakeCalls.writeLog(this, call, CallLog.Calls.REJECTED_TYPE, ringAt, 0);
        planRedial();
        finishCall();
    }

    void missed() {
        if (state != RINGING) return;
        stopRinging();
        main.removeCallbacksAndMessages(null);
        FakeCalls.writeLog(this, call, CallLog.Calls.MISSED_TYPE, ringAt, 0);
        if (call.missedNotice) {
            if (call.log) new Thread(() -> MissedCalls.update(getApplicationContext())).start();
            else missedNotice(this, call, ringAt);
        }
        planRedial();
        finishCall();
    }

    /** "Từ chối hoặc không nghe máy: gọi lại sau … phút, tối đa … lần". */
    private void planRedial() { planRedial(this, call.id); }

    static void planRedial(Context ctx, int id) {
        if (!ReaderAccess.enabled(ctx)) return;
        FakeCalls.Call saved = FakeCalls.call(ctx, id);
        if (saved == null) return;
        int intervalMin = saved.redial > 0 ? saved.redial : (saved.reminderMode ? Math.max(1, saved.reminderSnoozeMin) : 0);
        if (intervalMin <= 0) return;
        saved.attempts++;
        int maxTries = saved.redial > 0 ? saved.redialMax : 3;
        if (maxTries > 0 && saved.attempts > maxTries) { saved.attempts = 0; FakeCalls.put(ctx, saved); return; }
        FakeCalls.put(ctx, saved);
        long at = System.currentTimeMillis() + intervalMin * 60_000L;
        FakeCalls.scheduleRedial(ctx, saved, at);
        CallNotifications.channels(ctx);
        PendingIntent cancel = PendingIntent.getBroadcast(ctx, 5000 + saved.id,
                new Intent(ctx, FakeCallReceiver.class).setAction(FakeCallReceiver.ACTION_CANCEL_REDIAL).putExtra(FakeCalls.EXTRA_ID, saved.id),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, CallNotifications.ONGOING) : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle(saved.who() + " sẽ gọi lại lúc " + FakeSchedule.time(hourOf(at), minuteOf(at)))
                .setContentText("Trợ lý gọi").setAutoCancel(true)
                .addAction(android.R.drawable.stat_sys_phone_call, "Hủy gọi lại", cancel);
        try { ((NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE)).notify(REDIAL_NOTICE_BASE + saved.id, b.build()); } catch (Exception ignored) {}
    }

    private static int hourOf(long t) { java.util.Calendar c = java.util.Calendar.getInstance(); c.setTimeInMillis(t); return c.get(java.util.Calendar.HOUR_OF_DAY); }
    private static int minuteOf(long t) { java.util.Calendar c = java.util.Calendar.getInstance(); c.setTimeInMillis(t); return c.get(java.util.Calendar.MINUTE); }

    static void missedNotice(Context ctx, FakeCalls.Call call, long ringAt) {
        MissedCalls.channels(ctx);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, MissedCalls.CHANNEL) : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle("Cuộc gọi nhỡ từ " + call.who())
                .setContentText((call.name.isEmpty() || call.number.isEmpty() ? "" : PhoneNumbers.pretty(call.number) + ", ") + MissedCalls.when(ringAt))
                .setCategory(Notification.CATEGORY_MISSED_CALL).setNumber(1).setAutoCancel(true).setWhen(ringAt).setShowWhen(true);
        try { ((NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE)).notify(MISSED_NOTICE_BASE + call.id, b.build()); } catch (Exception ignored) {}
    }

    private void beep() {
        try {
            ToneGenerator t = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 80);
            t.startTone(ToneGenerator.TONE_PROP_PROMPT, 400);
            SystemClock.sleep(450);
            t.release();
        } catch (Exception ignored) {}
    }

    private void restoreAudio() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            else //noinspection deprecation
                am.setSpeakerphoneOn(false);
            am.setMode(savedMode >= 0 ? savedMode : AudioManager.MODE_NORMAL);
        } catch (Exception ignored) {}
        savedMode = -1;
    }

    private void finishCall() {
        state = ENDED;
        stopWatchers();
        if (wake != null && wake.isHeld()) wake.release();
        changed();
        main.postDelayed(() -> {
            if (state == ENDED) { state = 0; call = null; }
            stopForeground(true);
            stopSelf();
        }, 1600);
    }

    // ---------- shake and power key, as in a real call ----------

    private void startWatchers() {
        if (Prefs.bool(this, Prefs.SHAKE)) {
            shake = new ShakeDetector(Prefs.integer(this, Prefs.SHAKE_STRENGTH), this::onShake);
            shake.start(this);
        }

    }

    private void stopWatchers() {
        if (shake != null) shake.stop();
        shake = null;

    }

    private void onShake() {
        if (state == RINGING) {
            int a = Prefs.integer(this, Prefs.SHAKE_RINGING);
            if (a == 1) answer(); else if (a == 2) reject();
        } else if (state == ACTIVE) {
            int a = Prefs.integer(this, Prefs.SHAKE_IN_CALL);
            if (a == 1) hangUp(true); else if (a == 2) setSpeaker(!speaker);
        }
    }

    // ---------- notification, same as for a real call ----------

    @SuppressWarnings("deprecation")
    private Notification notice(FakeCalls.Call c, boolean ringing) {
        CallNotifications.channels(this);
        PendingIntent screen = PendingIntent.getActivity(this, 40, new Intent(this, FakeCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ringing ? CallNotifications.INCOMING : CallNotifications.ONGOING)
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_CALL)
                .setContentIntent(screen).setVisibility(Notification.VISIBILITY_PUBLIC);
        if (ringing) {
            b.setContentTitle("Cuộc gọi đến").setContentText(c.who()).setPriority(Notification.PRIORITY_MAX).setFullScreenIntent(screen, true)
                    .addAction(android.R.drawable.stat_sys_phone_call, "Từ chối", act(ACTION_REJECT, 41))
                    .addAction(android.R.drawable.stat_sys_phone_call, "Trả lời", act(ACTION_ANSWER, 42));
        } else {
            b.setContentTitle("Đang gọi: " + c.who())
                    .addAction(android.R.drawable.stat_sys_phone_call, muted ? "Bật micrô" : "Tắt micrô", act(ACTION_MUTE, 43))
                    .addAction(android.R.drawable.stat_sys_phone_call, speaker ? "Tắt loa ngoài" : "Bật loa ngoài", act(ACTION_SPEAKER, 44))
                    .addAction(android.R.drawable.stat_sys_phone_call, "Kết thúc", act(ACTION_END, 45));
            if (answeredAt > 0) b.setWhen(answeredAt).setUsesChronometer(true).setShowWhen(true);
        }
        return b.build();
    }

    private PendingIntent act(String action, int code) {
        return PendingIntent.getService(this, code, new Intent(this, FakeCallService.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void changed() {
        if (state == ACTIVE && call != null) {
            try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE_ID, notice(call, false)); } catch (Exception ignored) {}
        }
        for (Listener l : new ArrayList<>(listeners)) l.onFakeChanged();
    }

    @Override public void onDestroy() {
        if (stopReaderWatch != null) stopReaderWatch.run();
        main.removeCallbacksAndMessages(null);
        if (state == RINGING || state == ACTIVE) { stopRinging(); releasePlayer(); restoreAudio(); }
        stopWatchers();
        if (state != 0) { state = 0; call = null; for (Listener l : new ArrayList<>(listeners)) l.onFakeChanged(); }
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
