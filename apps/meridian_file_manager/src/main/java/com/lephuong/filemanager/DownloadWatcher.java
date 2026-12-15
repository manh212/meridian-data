package com.lephuong.filemanager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Theo dõi thông minh các thư mục tải về phổ biến (Download, Zalo, Messenger)
 * và hiển thị thông báo kèm hành động nhanh phù hợp với đúng loại tệp vừa xuất hiện:
 * - Ảnh: Đọc chữ (OCR), Mô tả AI, Quét mã QR
 * - PDF / EPUB / DOCX / TXT: Mở trong Trình soạn thảo, Tóm tắt ngay
 * - CSV / XLSX: Xem bảng ngay
 * - ZIP / RAR / 7Z: Giải nén ngay
 * Có thể bật/tắt trong Cài đặt Quản lý tệp, mặc định là BẬT (true).
 */
public final class DownloadWatcher {

    public static final String PREF_ENABLED = "smart_download_notif";
    public static final String CHANNEL_ID = "fm_smart_downloads";

    private static final List<FileObserver> observers = new ArrayList<>();
    private static final Map<String, Long> recentNotified = new HashMap<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean watching = false;

    public static boolean isEnabled(Context ctx) {
        if (ctx == null) return true;
        SharedPreferences p = ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(PREF_ENABLED, true);
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_ENABLED, enabled).apply();
        if (enabled) start(ctx);
        else stop();
    }

    public static synchronized void start(Context ctx) {
        if (ctx == null || !isEnabled(ctx)) return;
        if (watching) return;
        final Context appCtx = ctx.getApplicationContext();
        File root = Fm.internalRoot();
        String[] relDirs = {
                "Download",
                "Download/Zalo",
                "Pictures/Zalo",
                "Pictures/Messenger",
                "Documents/Zalo",
                "DCIM/Screenshots",
                "Pictures/Screenshots"
        };
        int mask = FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO;
        for (String rel : relDirs) {
            final File dir = new File(root, rel);
            if (!dir.isDirectory()) continue;
            try {
                FileObserver obs = new FileObserver(dir.getAbsolutePath(), mask) {
                    @Override
                    public void onEvent(int event, final String name) {
                        if (name == null || name.isEmpty()) return;
                        if (shouldIgnoreFileName(name)) return;
                        final File file = new File(dir, name);
                        main.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (!isEnabled(appCtx)) return;
                                if (!file.isFile() || file.length() <= 0) return;
                                notifyNewFile(appCtx, file, dir.getName());
                            }
                        }, 1200);
                    }
                };
                obs.startWatching();
                observers.add(obs);
            } catch (Throwable ignored) {
            }
        }
        watching = !observers.isEmpty();
    }

    public static synchronized void stop() {
        for (FileObserver obs : observers) {
            try { obs.stopWatching(); } catch (Throwable ignored) {}
        }
        observers.clear();
        watching = false;
    }

    public static boolean shouldIgnoreFileName(String name) {
        if (name == null || name.isEmpty()) return true;
        if (name.startsWith(".")) return true;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".tmp")
                || lower.endsWith(".part")
                || lower.endsWith(".crdownload")
                || lower.endsWith(".download")
                || lower.endsWith(".pending");
    }

    /** Phân loại nhanh nhóm hành động thông minh theo tên tệp. */
    public static String actionKindForFile(File f) {
        if (f == null) return "other";
        String cat = Fm.category(f);
        String ext = Fm.ext(f.getName());
        if (Fm.CAT_IMAGE.equals(cat) && !"svg".equals(ext)) return "image";
        if (FmTableReader.isTableFile(f)) return "table";
        if (FmDocumentReader.isSupported(f) || Fm.CAT_TEXT.equals(cat) || "docx".equals(ext) || "rtf".equals(ext)) return "doc";
        if ("zip".equals(ext) || FmArchive.kind(f.getName()) != null) return "archive";
        return "other";
    }

    private static synchronized boolean shouldDebounce(String path) {
        long now = System.currentTimeMillis();
        Long last = recentNotified.get(path);
        if (last != null && now - last < 15000L) return true;
        recentNotified.put(path, now);
        if (recentNotified.size() > 64) {
            recentNotified.clear();
            recentNotified.put(path, now);
        }
        return false;
    }

    private static void notifyNewFile(Context ctx, File f, String sourceFolder) {
        if (!isEnabled(ctx)) return;
        if (shouldDebounce(f.getAbsolutePath())) return;
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        String kind = actionKindForFile(f);
        if ("other".equals(kind)) return;

        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "Tệp mới tải về thông minh", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Đề xuất OCR, tóm tắt, xem bảng hoặc giải nén ngay khi có tệp mới tải về");
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }

            int notifId = 4100 + Math.abs(f.getAbsolutePath().hashCode() % 1000);
            String title = "Tệp mới ở " + sourceFolder + ": " + f.getName();
            String text;
            if ("image".equals(kind)) {
                text = "Ảnh mới (" + Fm.size(f.length()) + ") — Chạm để mở hoặc chọn đọc chữ, quét QR, mô tả AI.";
            } else if ("table".equals(kind)) {
                text = "Bảng tính mới (" + Fm.size(f.length()) + ") — Chạm để xem rõ từng cột trong Trình soạn thảo.";
            } else if ("doc".equals(kind)) {
                text = "Tài liệu mới (" + Fm.size(f.length()) + ") — Chạm để đọc trong Trình soạn thảo hoặc tóm tắt ngay.";
            } else {
                text = "Tệp nén mới (" + Fm.size(f.length()) + ") — Chạm để giải nén ngay.";
            }

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CHANNEL_ID)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setAutoCancel(true)
                    .setContentIntent(makeActionPendingIntent(ctx, f, "open_file", notifId * 10));

            if ("image".equals(kind)) {
                b.addAction(0, "Đọc chữ (OCR)", makeActionPendingIntent(ctx, f, "notif_ocr", notifId * 10 + 1));
                b.addAction(0, "Mô tả AI", makeActionPendingIntent(ctx, f, "notif_describe", notifId * 10 + 2));
                b.addAction(0, "Quét QR", makeActionPendingIntent(ctx, f, "notif_qr", notifId * 10 + 3));
            } else if ("table".equals(kind)) {
                b.addAction(0, "Xem bảng", makeActionPendingIntent(ctx, f, "notif_table", notifId * 10 + 1));
            } else if ("doc".equals(kind)) {
                b.addAction(0, "Mở Trình soạn thảo", makeActionPendingIntent(ctx, f, "notif_editor", notifId * 10 + 1));
                b.addAction(0, "Tóm tắt ngay", makeActionPendingIntent(ctx, f, "notif_summarize", notifId * 10 + 2));
            } else if ("archive".equals(kind)) {
                b.addAction(0, "Giải nén ngay", makeActionPendingIntent(ctx, f, "notif_extract", notifId * 10 + 1));
            }

            nm.notify(notifId, b.build());
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent makeActionPendingIntent(Context ctx, File f, String action, int reqCode) {
        String parent = f.getParentFile() != null ? f.getParentFile().getAbsolutePath() : Fm.internalRoot().getAbsolutePath();
        Intent i = FmUri.launcherIntent(ctx, parent, action);
        i.putExtra("focus_name", f.getName());
        i.putExtra("file_path", f.getAbsolutePath());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(ctx, reqCode, i, flags);
    }
}
