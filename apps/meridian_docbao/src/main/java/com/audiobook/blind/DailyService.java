package com.audiobook.blind;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Chạy nền đúng giờ: gom tin cho bản tin đến hạn và tạo sẵn giọng đọc, có thông báo tiến độ.
 * Khi máy không cho chạy (thiếu quyền) thì Daily.kick chuyển sang việc chờ mạng (DailyJob).
 */
public final class DailyService extends ContextWrapper {
    private static final String CHANNEL = "doc_bao_tong_hop";
    private static final int NOTE = DocBaoHost.NOTE_DAILY;
    private Service host;
    private DocBaoServiceHost coordinator;

    public DailyService() { super(null); }

    void attachHost(Service host, DocBaoServiceHost coordinator) {
        this.host = host;
        this.coordinator = coordinator;
        attachBaseContext(host);
    }
    private static volatile DailyService instance;
    private final AtomicBoolean stop = new AtomicBoolean();
    private Thread thread;
    private PowerManager.WakeLock wake;
    private volatile boolean wantWork, wantHot, wantAudio, preparingAudio;
    static final String EXTRA_AUDIO = "vn.docbao.AUDIO_ONLY";
    static final String EXTRA_HOT = "vn.docbao.HOT_ONLY";

    /** Khởi động dịch vụ; trả false nếu máy không cho chạy nền lúc này. */
    static boolean start(Context c) { return start(c, false); }

    /**
     * hot = true: chỉ kiểm tra tin nóng (và tổng hợp bù bản tin bị lỡ), dùng cho báo thức 30 phút;
     * hot = false: tổng hợp bản tin đến hạn.
     */
    static boolean start(Context c, boolean hot) { return start(c, hot, false); }

    static boolean start(Context c, boolean hot, boolean audioOnly) {
        if (!ReaderAccess.enabled(c)) return false;
        DailyService s = instance;
        if (s != null) { s.enqueue(hot, audioOnly); return true; }
        try {
            Intent i = DocBaoHost.serviceIntent(c, DocBaoHost.SVC_DAILY).putExtra(EXTRA_HOT, hot).putExtra(EXTRA_AUDIO, audioOnly);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
            return true;
        } catch (RuntimeException e) {   // ForegroundServiceStartNotAllowedException và lỗi tương tự
            return false;
        }
    }

    private void enqueue(boolean hot, boolean audioOnly) {
        if (hot) wantHot = true; else if (audioOnly) wantAudio = true; else wantWork = true;
    }

    static void progress(String message) {
        DailyService s = instance;
        if (s == null || message == null) return;
        NotificationManager nm = s.getSystemService(NotificationManager.class);
        if (nm != null) try { nm.notify(NOTE, s.note(message)); } catch (RuntimeException ignored) { }
    }

    public void onCreate() {
        instance = this;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Đang tổng hợp bản tin", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "docbao:tonghop");
        wake.setReferenceCounted(false);
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean hot = intent != null && intent.getBooleanExtra(EXTRA_HOT, false);
        boolean audioOnly = intent != null && intent.getBooleanExtra(EXTRA_AUDIO, false);
        if (!hot && !Daily.allowed(this, audioOnly)) {
            if (thread == null && !wantAudio && !wantHot) stopSelf();
            return Service.START_NOT_STICKY;
        }
        String first = hot ? "Đang xem có tin nóng không…" : "Đang chuẩn bị bản tin…";
        try {
            coordinator.promoteForeground(DocBaoHost.SVC_DAILY, NOTE, note(first));
        } catch (RuntimeException e) {
            if (hot) Hot.expedited(this); else Daily.later(this, audioOnly);
            stopSelf();
            return Service.START_NOT_STICKY;
        }
        enqueue(hot, audioOnly);
        if (thread == null) {
            wake.acquire(3 * 60 * 60 * 1000L);
            thread = new Thread(() -> {
                Context c = getApplicationContext();
                boolean ok = true;
                while ((wantWork || wantHot || wantAudio) && !stop.get()) {
                    if (wantAudio) {
                        preparingAudio = true;
                        wantAudio = false;
                        boolean prepared;
                        try { prepared = Daily.prepare(c, stop, true) >= 0; }
                        catch (Throwable t) { prepared = false; }
                        finally { preparingAudio = false; }
                        if (!prepared && !stop.get()) Daily.later(c, true);
                    } else if (wantWork) {
                        wantWork = false;
                        try { ok = Daily.work(c, stop); } catch (Throwable t) { ok = false; }
                    } else {
                        wantHot = false;
                        try {
                            Hot.check(c, stop);
                            long now = System.currentTimeMillis();
                            // dự phòng: lỡ giờ bản tin (máy tắt, ứng dụng bị dừng) thì tổng hợp bù ngay
                            if (!stop.get() && (Daily.weekMissing(c, now) || Daily.slotMissing(c, now))) {
                                Daily.log(c, "Kiểm tra định kỳ phát hiện bản tin chưa tổng hợp");
                                progress("Đang tổng hợp bù bản tin…");
                                ok = Daily.work(c, stop);
                            }
                        } catch (Throwable t) { /* lần sau thử lại */ }
                    }
                }
                if (!ok && !stop.get()) Daily.later(c, false);   // thử lại khi có mạng
                stopSelf();
            }, "tong-hop-ban-tin");
            thread.start();
        }
        return Service.START_NOT_STICKY;
    }

    public void onTimeout(int startId) {   // Android 15: hết thời lượng chạy nền cho phép
        stop.set(true);
        Daily.later(this, preparingAudio || wantAudio);
        stopSelf();
    }

    public void onDestroy() {
        stop.set(true);
        if (thread != null) thread.interrupt();
        if (wake.isHeld()) wake.release();
        instance = null;
    }

    private void stopSelf() { if (coordinator != null) coordinator.stopSubService(DocBaoHost.SVC_DAILY); }

    private Notification note(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 16032, DocBaoHost.activityIntent(this, DocBaoActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Đọc Báo đang chạy nền")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }
}
