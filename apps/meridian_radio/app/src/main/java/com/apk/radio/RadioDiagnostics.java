package com.apk.radio;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Build;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginDiagnosticsHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Toàn bộ nhật ký chẩn đoán của Radio Meridian được chuyển hoàn toàn sang trình đọc màn hình Meridian.
 * Ứng dụng Radio không có màn hình nhật ký riêng và không ghi nhật ký khi người dùng chưa bật
 * mức ghi nhật ký trong cài đặt của trình đọc màn hình Meridian (pref_log_level).
 */
@Keep
public final class RadioDiagnostics implements PluginDiagnosticsHost {
    private static final int MAX_EVENTS = 60;
    private static final String PREF_LOG_LEVEL = "pref_log_level";
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static volatile Context appContext;

    static void init(Context context) {
        if (context != null) appContext = context.getApplicationContext();
    }

    /**
     * Chỉ trả về true khi người dùng đã chủ động bật ghi nhật ký trong cài đặt trình đọc màn hình Meridian
     * (mức log <= Log.INFO = 4; mặc định khi tắt là Log.ERROR = 6).
     */
    static boolean isScreenReaderLoggingEnabled(Context context) {
        Context ctx = context != null ? context : appContext;
        if (ctx == null) return false;
        try {
            String raw = PluginHostBridge.getStringSetting(ctx, PREF_LOG_LEVEL, "6");
            int level = Integer.parseInt(raw == null ? "6" : raw.trim());
            return level <= 4; // VERBOSE(2), DEBUG(3), INFO(4)
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void log(String category, String detail) {
        log(appContext, category, detail);
    }

    static void log(Context context, String category, String detail) {
        if (context != null && appContext == null) appContext = context.getApplicationContext();
        if (!isScreenReaderLoggingEnabled(context)) {
            synchronized (EVENTS) {
                if (!EVENTS.isEmpty()) EVENTS.clear();
            }
            return;
        }
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String cleanDetail = sanitize(detail);
        String line = "[" + ts + "] " + category + ": " + cleanDetail;
        synchronized (EVENTS) {
            while (EVENTS.size() >= MAX_EVENTS) EVENTS.removeFirst();
            EVENTS.addLast(line);
        }
    }

    private static String sanitize(String s) {
        if (s == null) return "";
        return s.replaceAll("(\\?[^\\s]+)", "?<redacted>").replace('\n', ' ').trim();
    }

    @Override
    public String exportDiagnostics(Context context) {
        if (context != null) appContext = context.getApplicationContext();
        if (!isScreenReaderLoggingEnabled(context)) {
            synchronized (EVENTS) { EVENTS.clear(); }
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== Radio Meridian Diagnostics ===\n");
        sb.append("ScreenReaderLoggingEnabled: true\n");
        if (context == null) return sb.toString();
        try {
            RadioEngine engine = RadioEngine.get(context);
            sb.append("ListeningActive: ").append(engine.hasListening()).append('\n');
            if (engine.hasListening()) {
                RadioSession s = engine.listening();
                sb.append("Channel: ").append(s.channel != null ? s.channel.name : "none")
                        .append(" (radio=").append(s.channel != null && s.channel.radio).append(")\n");
                sb.append("SourceIndex: ").append(s.index + 1).append('/').append(s.sourceCount()).append('\n');
                sb.append("State: ready=").append(s.ready)
                        .append(", buffering=").append(s.buffering)
                        .append(", paused=").append(s.isPaused())
                        .append(", failedAll=").append(s.failedAll)
                        .append(", recording=").append(s.recording()).append('\n');
                sb.append("StatusText: ").append(sanitize(s.status)).append('\n');
                sb.append("Volume: ").append(Math.round(s.volume * 100)).append("%\n");
            }
            long sleepRem = engine.sleepTimerRemainingMs();
            sb.append("SleepTimerRemainingSec: ").append(sleepRem > 0 ? sleepRem / 1000 : 0).append('\n');
            sb.append("BackgroundRecordings: ").append(engine.backgroundRecordingCount()).append('\n');
            sb.append("RunningScheduledPlans: ").append(engine.runningPlans().size()).append('\n');
            sb.append("SavedRecordPlans: ").append(RecordPlans.load(context).size()).append('\n');
            sb.append("SavedWakeAlarms: ").append(RadioAlarms.list(context).size()).append('\n');
            sb.append("SavedProgrammeReminders: ").append(ProgrammeReminders.list(context).size()).append('\n');
            sb.append("FavoritesCount: ").append(Favorites.load(context).size()).append('\n');
            sb.append("RecentChannelsCount: ").append(RecentChannels.load(context).size()).append('\n');

            boolean exactAlarm = true;
            if (Build.VERSION.SDK_INT >= 31) {
                AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
                exactAlarm = am != null && am.canScheduleExactAlarms();
            }
            sb.append("CanScheduleExactAlarms: ").append(exactAlarm).append('\n');
            sb.append("ServiceRunning: ").append(RadioService.running != null).append('\n');

            List<String> snapshot;
            synchronized (EVENTS) {
                snapshot = new ArrayList<>(EVENTS);
            }
            sb.append("\n--- Recent Events (").append(snapshot.size()).append(") ---\n");
            for (String line : snapshot) {
                sb.append(line).append('\n');
            }
        } catch (Throwable t) {
            sb.append("DiagnosticsError: ").append(t.getClass().getSimpleName()).append('\n');
        }
        return sb.toString();
    }
}
