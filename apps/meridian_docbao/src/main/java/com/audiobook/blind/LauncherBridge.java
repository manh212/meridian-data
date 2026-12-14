package com.audiobook.blind;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.List;

/**
 * Đẩy thẻ tóm tắt "Tin tiêu điểm & Bản tin chưa nghe" lên dữ liệu dùng chung cho Meridian Launcher.
 */
final class LauncherBridge {
    private LauncherBridge() {}

    private static final String LAUNCHER_PREFS = "meridian_launcher";
    private static final String SUMMARY_PREFS = "meridian_docbao_summary";
    static final String ACTION_SUMMARY_UPDATED = "com.audiobook.blind.ACTION_SUMMARY_UPDATED";

    static void publishSummary(Context c) {
        if (c == null) return;
        Context app = c.getApplicationContext();
        try {
            List<Daily.Bulletin> unheard = Daily.unheard(app);
            int unheardCount = unheard.size();
            List<Hot.Entry> hot = Hot.entries(app);
            String hotTitle = "";
            String hotSource = "";
            String hotUrl = "";
            long hotTime = 0L;
            if (!hot.isEmpty()) {
                Hot.Entry latest = hot.get(hot.size() - 1);
                if (latest != null && latest.story != null) {
                    hotTitle = latest.story.title;
                    hotSource = latest.story.source;
                    hotUrl = latest.story.url;
                    hotTime = latest.story.time;
                }
            }
            StringBuilder summary = new StringBuilder();
            if (!hotTitle.isEmpty()) {
                summary.append("Tin nóng: ").append(hotTitle);
                if (!hotSource.isEmpty()) summary.append(" (").append(hotSource).append(")");
                summary.append(". ");
            }
            if (unheardCount > 0) {
                summary.append("Có ").append(unheardCount).append(" bản tin chưa nghe.");
            } else if (summary.length() == 0) {
                summary.append("Chưa có bản tin mới chưa nghe.");
            }
            String text = summary.toString().trim();
            long now = System.currentTimeMillis();

            writePrefs(app.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE),
                    text, unheardCount, hotTitle, hotSource, hotUrl, hotTime, now);
            writePrefs(app.getSharedPreferences(SUMMARY_PREFS, Context.MODE_PRIVATE),
                    text, unheardCount, hotTitle, hotSource, hotUrl, hotTime, now);

            Intent broadcast = new Intent(ACTION_SUMMARY_UPDATED);
            broadcast.setPackage(app.getPackageName());
            broadcast.putExtra("summary", text);
            broadcast.putExtra("unheard_count", unheardCount);
            broadcast.putExtra("breaking_title", hotTitle);
            broadcast.putExtra("breaking_url", hotUrl);
            app.sendBroadcast(broadcast);
        } catch (Throwable ignored) { }
    }

    private static void writePrefs(SharedPreferences sp, String summary, int unheardCount,
                                   String hotTitle, String hotSource, String hotUrl, long hotTime, long now) {
        sp.edit()
                .putString("docbao_summary_text", summary)
                .putInt("docbao_unheard_count", unheardCount)
                .putString("docbao_breaking_title", hotTitle)
                .putString("docbao_breaking_source", hotSource)
                .putString("docbao_breaking_url", hotUrl)
                .putLong("docbao_breaking_time", hotTime)
                .putLong("docbao_updated_at", now)
                .apply();
    }
}
