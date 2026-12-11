package com.ngocnhi.tinnhan;

import android.content.Context;
import android.content.pm.PackageManager;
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
 * Toàn bộ nhật ký chẩn đoán của Tin nhắn Meridian được chuyển hoàn toàn sang trình đọc màn hình Meridian.
 * Plugin không có màn hình nhật ký riêng và chỉ ghi sự kiện khi người dùng bật ghi nhật ký trong
 * cài đặt trình đọc màn hình Meridian (pref_log_level <= 4).
 */
@Keep
public final class SmsDiagnostics implements PluginDiagnosticsHost {
    private static final int MAX_EVENTS = 60;
    private static final String PREF_LOG_LEVEL = "pref_log_level";
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static volatile Context appContext;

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

    public static void log(Context context, String category, String detail) {
        if (context != null && appContext == null) appContext = context.getApplicationContext();
        if (!isScreenReaderLoggingEnabled(context)) {
            synchronized (EVENTS) {
                if (!EVENTS.isEmpty()) EVENTS.clear();
            }
            return;
        }
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = "[" + ts + "] " + sanitize(category) + ": " + sanitize(detail);
        synchronized (EVENTS) {
            while (EVENTS.size() >= MAX_EVENTS) EVENTS.removeFirst();
            EVENTS.addLast(line);
        }
    }

    public static String sanitize(String s) {
        if (s == null) return "";
        // Che số điện thoại và gộp dòng để tránh lọt thông tin nhạy cảm
        String clean = s.replaceAll("\\b(?:\\+?84|0)\\d{8,10}\\b", "<phone>")
                .replace('\n', ' ').replace('\r', ' ').trim();
        return clean.length() > 240 ? clean.substring(0, 240) : clean;
    }

    @Override
    public String exportDiagnostics(Context context) {
        if (context != null) appContext = context.getApplicationContext();
        if (!isScreenReaderLoggingEnabled(context)) {
            synchronized (EVENTS) { EVENTS.clear(); }
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== Tin nhan Meridian Diagnostics ===\n");
        sb.append("ScreenReaderLoggingEnabled: true\n");
        if (context == null) return sb.toString();
        try {
            sb.append("DefaultSmsApp: ").append(Tn.isDefault(context)).append('\n');
            boolean hasSms = Build.VERSION.SDK_INT < 23
                    || context.checkSelfPermission("android.permission.READ_SMS") == PackageManager.PERMISSION_GRANTED;
            sb.append("ReadSmsGranted: ").append(hasSms).append('\n');
            sb.append("ScheduledCount: ").append(Tn.jsonArray(context, "scheduled").length()).append('\n');
            sb.append("TrashCount: ").append(TnTrash.count(context)).append('\n');
            sb.append("BlockedSendersCount: ").append(TnBlock.senderList(context).size()).append('\n');
            sb.append("BlockedMessagesCount: ").append(TnBlock.count(context)).append('\n');
            List<String> snapshot;
            synchronized (EVENTS) {
                snapshot = new ArrayList<>(EVENTS);
            }
            sb.append("RecentEvents (").append(snapshot.size()).append("):\n");
            for (String ev : snapshot) {
                sb.append("  ").append(ev).append('\n');
            }
        } catch (Throwable t) {
            sb.append("DiagnosticsError: ").append(t.getClass().getSimpleName()).append('\n');
        }
        return sb.toString();
    }
}
