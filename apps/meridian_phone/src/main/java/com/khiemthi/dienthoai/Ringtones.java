package com.khiemthi.dienthoai;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Nhạc chuông chung của máy. The app sets the phone's own default ringtone, so the system keeps ringing:
 * chế độ rung chỉ rung, Không làm phiền được tôn trọng, and every app (and the phone's Settings) shows the same tone.
 */
final class Ringtones {
    private Ringtones() {}

    static final String DURATION_INFO =
            "Thời gian đổ chuông do nhà mạng quyết định, không phải do điện thoại. Ở Việt Nam thường khoảng 30 đến 60 giây, "
            + "sau đó cuộc gọi chuyển sang hộp thư thoại hoặc báo không liên lạc được. "
            + "Nếu bật chuyển hướng cuộc gọi khi không trả lời, có thể chỉnh thời gian chờ bằng mã **61*số chuyển tới**giây# , "
            + "giây là 5, 10, 15, 20, 25 hoặc 30; tối đa 30 giây là giới hạn của mạng. "
            + "Bản nhạc chuông ngắn hơn thời gian đổ chuông sẽ được phát lặp lại.";

    static boolean canWrite(Context c) { return Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(c); }

    static Uri current(Context c) {
        try { return RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE); } catch (Exception e) { return null; }
    }

    static String currentName(Context c) {
        Uri u = current(c);
        if (u == null) return "Im lặng";
        try {
            Ringtone r = RingtoneManager.getRingtone(c, u);
            String t = r == null ? null : r.getTitle(c);
            return t == null || t.isEmpty() ? "Mặc định" : t;
        } catch (Exception e) {
            return "Mặc định";
        }
    }

    static boolean setDefault(Context c, Uri u) {
        if (!canWrite(c)) return false;
        try { RingtoneManager.setActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE, u); return true; }
        catch (Exception e) { return false; }
    }

    /** Copies a chosen audio file into the phone's Ringtones folder and marks it as a ringtone. */
    static Uri importFile(Context c, Uri source) throws Exception {
        String name = displayName(c, source);
        String mime = c.getContentResolver().getType(source);
        if (mime == null || !mime.startsWith("audio/")) mime = "audio/mpeg";
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES);
            v.put(MediaStore.Audio.Media.IS_RINGTONE, 1);
            v.put(MediaStore.Audio.Media.IS_MUSIC, 0);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri out = c.getContentResolver().insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (out == null) throw new IllegalStateException("insert");
            try (InputStream in = c.getContentResolver().openInputStream(source); OutputStream os = c.getContentResolver().openOutputStream(out)) {
                copy(in, os);
            } catch (Exception e) {
                c.getContentResolver().delete(out, null, null);
                throw e;
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            c.getContentResolver().update(out, done, null, null);
            return out;
        }
        // Android 9 and older: needs storage write; fall back to the file as it is.
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File f = new File(dir, name);
            try (InputStream in = c.getContentResolver().openInputStream(source); OutputStream os = new FileOutputStream(f)) { copy(in, os); }
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DATA, f.getAbsolutePath());
            v.put(MediaStore.MediaColumns.TITLE, name.replaceAll("\\.[^.]*$", ""));
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.Audio.Media.IS_RINGTONE, true);
            Uri out = c.getContentResolver().insert(MediaStore.Audio.Media.getContentUriForPath(f.getAbsolutePath()), v);
            return out != null ? out : Uri.fromFile(f);
        } catch (Exception e) {
            return source;
        }
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        if (in == null || out == null) throw new IllegalStateException("stream");
        byte[] b = new byte[64 * 1024];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }

    private static String displayName(Context c, Uri u) {
        try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && cur.getString(0) != null) return cur.getString(0).replace('/', '_');
        } catch (Exception ignored) {}
        return "Nhac chuong " + System.currentTimeMillis() + ".mp3";
    }
}
