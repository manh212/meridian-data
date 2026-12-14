package com.audiobook.blind;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

public final class UtilityExport {
    public static final int REQUEST_STORAGE = 7230;
    private static final ArticleFiles.Format[] FORMATS = {ArticleFiles.Format.TXT, ArticleFiles.Format.DOCX,
            ArticleFiles.Format.PDF, ArticleFiles.Format.WAV, ArticleFiles.Format.MP3, ArticleFiles.Format.M4A};
    private static final String[] LABELS = {"Văn bản TXT", "Word DOCX", "Tài liệu PDF",
            "Âm thanh WAV", "Âm thanh MP3", "Âm thanh M4A"};

    private final DocBaoScreen activity;
    private final ExecutorService worker;
    private Future<?> job;
    private AlertDialog progress;
    private Runnable pendingDownload;

    private final java.util.function.Consumer<AlertDialog> onMenu;

    public UtilityExport(DocBaoScreen activity, ExecutorService worker) {
        this(activity, worker, ignored -> {});
    }

    public UtilityExport(DocBaoScreen activity, ExecutorService worker, java.util.function.Consumer<AlertDialog> onMenu) {
        this.activity = activity;
        this.worker = worker;
        this.onMenu = onMenu;
    }

    public void share(String title, String source, String url, List<String> rows) {
        onMenu.accept(new AlertDialog.Builder(activity).setTitle("Chia sẻ")
                .setItems(new String[]{"Chia sẻ đường link gốc", "Chia sẻ nội dung dưới dạng tệp", "Mở trong Trình soạn thảo Meridian"}, (dialog, index) -> {
                    if (index == 0) {
                        if (url.isEmpty()) { notifyUser("Nguồn chưa cung cấp đường link gốc."); return; }
                        openShare(new Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, url));
                    } else if (index == 1) {
                        formats(title, source, url, rows, true);
                    } else {
                        ArticleFiles file = new ArticleFiles(title, source, url, "", rows);
                        if (!PluginHostBridge.openTextInEditor(activity, title, file.plain())) {
                            notifyUser("Chưa mở được Trình soạn thảo Meridian.");
                        }
                    }
                }).setNegativeButton("Đóng", null).show());
    }

    public void download(String title, String source, String url, List<String> rows) {
        formats(title, source, url, rows, false);
    }

    private void formats(String title, String source, String url, List<String> rows, boolean share) {
        onMenu.accept(new AlertDialog.Builder(activity).setTitle(share ? "Chọn định dạng chia sẻ" : "Tải xuống")
                .setItems(LABELS, (dialog, index) -> {
                    Runnable action = () -> export(title, source, url, rows, FORMATS[index], share);
                    if (!share && Build.VERSION.SDK_INT <= 28 && activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            != PackageManager.PERMISSION_GRANTED) {
                        pendingDownload = action;
                        activity.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
                    } else action.run();
                }).setNegativeButton("Đóng", null).show());
    }

    public void storagePermission(boolean granted) {
        Runnable download = pendingDownload;
        pendingDownload = null;
        if (granted && download != null) download.run();
        else if (!granted) notifyUser("Cần quyền lưu tệp vào Download.");
    }

    private void export(String title, String source, String url, List<String> rows,
                        ArticleFiles.Format format, boolean share) {
        cancel();
        TextView message = new TextView(activity);
        message.setPadding(UtilityChrome.dp(activity, 24), UtilityChrome.dp(activity, 12), UtilityChrome.dp(activity, 24), 0);
        message.setText(format.audio() ? "Đang chuẩn bị giọng đọc…" : "Đang tạo tệp…");
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(share ? "Tạo tệp chia sẻ" : "Lưu vào Download")
                .setView(message).setCancelable(false).setNegativeButton("Hủy", (d, which) -> cancel()).show();
        progress = dialog;

        Prefs prefs = new Prefs(activity);
        List<Prefs.Voice> voices = prefs.activeVoices();
        Prefs.Voice online = prefs.online() && !voices.isEmpty() ? voices.get(0) : null;
        VoiceProfile profile = new VoiceProfile(prefs.engine(), prefs.voiceVi(), prefs.rate() * prefs.playSpeed(),
                prefs.pitch(), 1f, Collections.emptyList());
        job = worker.submit(() -> {
            try {
                ArticleFiles file = new ArticleFiles(title, source, url, "", rows);
                ArticleAudio.Destination destination = writer -> share
                        ? saveToShare(file.name(format), writer)
                        : ArticleFiles.publish(activity, file.name(format), format, writer);
                String result = format.audio()
                        ? ArticleAudio.export(activity, file, format, profile, VoiceProfile.VIETNAMESE, online,
                            text -> activity.runOnUiThread(() -> { if (progress == dialog) message.setText(text); }), destination)
                        : destination.write(out -> file.write(format, out));
                activity.runOnUiThread(() -> {
                    if (progress != dialog || activity.isFinishing() || activity.isDestroyed()) return;
                    progress = null;
                    dialog.dismiss();
                    if (share) {
                        Uri uri = ShareFiles.uri(activity, new File(result));
                        Intent intent = new Intent(Intent.ACTION_SEND).setType(format.mime)
                                .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        intent.setClipData(ClipData.newRawUri(title, uri));
                        openShare(intent);
                    } else notifyUser("Đã lưu trong Download. " + result);
                });
            } catch (Exception failure) {
                activity.runOnUiThread(() -> {
                    if (progress != dialog || activity.isFinishing() || activity.isDestroyed()) return;
                    progress = null;
                    dialog.dismiss();
                    notifyUser(failure.getMessage() == null ? "Chưa tạo được tệp." : failure.getMessage());
                });
            }
        });
    }

    private String saveToShare(String name, ArticleFiles.Writer writer) throws IOException {
        File folder = new File(activity.getCacheDir(), "share");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Không mở được thư mục chia sẻ.");
        long expiry = System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(7);
        File[] old = folder.listFiles(file -> file.isFile() && file.getName().matches("[0-9]{13} - .*") && file.lastModified() < expiry);
        if (old != null) for (File file : old) file.delete();
        File file = new File(folder, System.currentTimeMillis() + " - " + name);
        boolean complete = false;
        try {
            try (FileOutputStream output = new FileOutputStream(file)) { writer.write(output); }
            if (Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy.");
            complete = true;
            return file.getAbsolutePath();
        } finally {
            if (!complete) file.delete();
        }
    }

    private void openShare(Intent intent) {
        try { activity.startActivity(Intent.createChooser(intent, "Chia sẻ")); }
        catch (RuntimeException error) { notifyUser("Máy chưa có ứng dụng phù hợp để chia sẻ."); }
    }

    private void notifyUser(String message) {
        if (!PluginHostBridge.speak(activity, message, true)) {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        }
    }

    public void cancel() {
        if (job != null) job.cancel(true);
        job = null;
        if (progress != null) progress.dismiss();
        progress = null;
    }
}
