package com.khiemthi.dienthoai;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Truy vấn và phát lại bản ghi âm cuộc gọi của meridian_recorder ngay trong lịch sử Điện thoại.
 * meridian_recorder lưu metadata <uuid>.json và tệp âm thanh trong thư mục dùng chung getFilesDir()/recordings.
 */
final class CallRecordings {
    private CallRecordings() {}

    static final class Item {
        final String id;
        final String title;
        final long created;
        final long durationMs;
        final File mediaFile;
        final boolean locked;

        Item(String id, String title, long created, long durationMs, File mediaFile, boolean locked) {
            this.id = id;
            this.title = title;
            this.created = created;
            this.durationMs = durationMs;
            this.mediaFile = mediaFile;
            this.locked = locked;
        }

        String label() {
            String time = new SimpleDateFormat("HH:mm dd/MM", Locale.US).format(new Date(created));
            String dur = durationMs > 0 ? " · " + PhoneNumbers.duration(Math.max(1, durationMs / 1000)) : "";
            String lock = locked ? " (đang khóa)" : "";
            return title + " · " + time + dur + lock;
        }
    }

    private static MediaPlayer player;
    private static String playingId;

    private static File resolveMedia(File dir, String id) {
        String[] exts = {"wav", "m4a", "mp4", "webm", "3gp", "vault"};
        for (String ext : exts) {
            File f = new File(dir, id + "." + ext);
            if (f.isFile()) return f;
        }
        return null;
    }

    private static String readUtf8(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    /**
     * Tìm các bản ghi âm cuộc gọi khớp theo tên người gọi, số điện thoại hoặc thời điểm gọi gần nhất.
     */
    static List<Item> findFor(Context c, String number, String name, long callDateMs) {
        List<Item> matched = new ArrayList<>();
        if (c == null) return matched;
        File dir = new File(c.getFilesDir(), "recordings");
        if (!dir.isDirectory()) return matched;
        File[] files = dir.listFiles((d, fn) -> fn.endsWith(".json"));
        if (files == null || files.length == 0) return matched;

        String cleanDigits = PhoneNumbers.clean(number == null ? "" : number).replace("+", "");
        String nationalDigits = PhoneNumbers.national(number == null ? "" : number).replace("+", "");
        String foldedName = MainActivity.fold(name == null ? "" : name).trim();
        String note = CallerNotes.get(c, number);
        String foldedNote = MainActivity.fold(note).trim();

        for (File meta : files) {
            try {
                JSONObject row = new JSONObject(readUtf8(meta));
                String kind = row.optString("kind", "call");
                if (!"call".equals(kind)) continue;
                String id = row.optString("id", "");
                if (id.isEmpty()) continue;
                File media = resolveMedia(dir, id);
                if (media == null) continue;
                String title = row.optString("title", "Bản ghi cuộc gọi");
                String recNote = row.optString("note", "");
                long created = row.optLong("created", meta.lastModified());
                long duration = row.optLong("duration", 0L);

                String hayFolded = MainActivity.fold(title + " " + recNote);
                String hayDigits = (title + " " + recNote).replaceAll("[^0-9]", "");

                boolean hit = false;
                if (nationalDigits.length() >= 6 && hayDigits.contains(nationalDigits)) hit = true;
                else if (cleanDigits.length() >= 6 && hayDigits.contains(cleanDigits)) hit = true;
                else if (foldedName.length() >= 2 && hayFolded.contains(foldedName)) hit = true;
                else if (foldedNote.length() >= 2 && hayFolded.contains(foldedNote)) hit = true;
                else if (callDateMs > 0 && Math.abs(created - callDateMs) <= 15 * 60_000L) hit = true;

                if (hit) {
                    boolean locked = media.getName().endsWith(".vault");
                    matched.add(new Item(id, title, created, duration, media, locked));
                }
            } catch (Throwable ignored) {}
        }

        Collections.sort(matched, (a, b) -> {
            if (callDateMs > 0) {
                long da = Math.abs(a.created - callDateMs);
                long db = Math.abs(b.created - callDateMs);
                boolean nearA = da <= 15 * 60_000L;
                boolean nearB = db <= 15 * 60_000L;
                if (nearA != nearB) return nearA ? -1 : 1;
            }
            return Long.compare(b.created, a.created);
        });
        return matched;
    }

    static synchronized boolean isPlaying() {
        return player != null && player.isPlaying();
    }

    static synchronized boolean isPlaying(String id) {
        return isPlaying() && id != null && id.equals(playingId);
    }

    static synchronized void stop() {
        if (player != null) {
            try { player.stop(); } catch (Throwable ignored) {}
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
        playingId = null;
    }

    /** Phát hoặc dừng nếu đang phát cùng bản ghi. Trả về câu phản hồi đọc cho người dùng. */
    static synchronized String togglePlay(Context c, Item item) {
        if (c == null || item == null) return "Không có bản ghi để phát";
        if (item.locked) return "Bản ghi này đang khóa bảo mật. Hãy mở trong Ghi âm Meridian.";
        if (item.mediaFile == null || !item.mediaFile.isFile()) return "Không tìm thấy tệp âm thanh của bản ghi.";
        if (isPlaying(item.id)) {
            stop();
            return "Đã dừng phát bản ghi";
        }
        stop();
        try {
            MediaPlayer mp = new MediaPlayer();
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
            }
            mp.setDataSource(item.mediaFile.getAbsolutePath());
            final Context app = c.getApplicationContext();
            mp.setOnCompletionListener(p -> {
                stop();
                PhoneHost.speakDirect(app, "Đã phát xong bản ghi", false);
            });
            mp.setOnErrorListener((p, what, extra) -> {
                stop();
                PhoneHost.speakDirect(app, "Không phát được bản ghi này", true);
                return true;
            });
            mp.prepare();
            mp.start();
            player = mp;
            playingId = item.id;
            return "Đang phát: " + item.title;
        } catch (Throwable e) {
            stop();
            return "Không phát được bản ghi: " + (e.getMessage() == null ? "lỗi đọc tệp" : e.getMessage());
        }
    }
}
