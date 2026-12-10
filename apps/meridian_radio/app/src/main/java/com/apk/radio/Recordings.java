package com.apk.radio;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;


import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Where finished recordings live: Music/Radio ghi âm (Android 10+), or the app's own Music folder on older phones. */
final class Recordings {
    static final String FOLDER = "Radio ghi âm";

    static final class Item {
        final String name; final Uri uri; final long size; final long date; final File file;
        Item(String name, Uri uri, long size, long date, File file) { this.name = name; this.uri = uri; this.size = size; this.date = date; this.file = file; }
        @Override public String toString() {
            return name.replaceAll("\\.m4a$", "") + " — " + String.format(java.util.Locale.US, "%.1f MB", size / 1048576.0);
        }
    }

    /** Files being written. */
    static File workFolder(Context c) {
        File base = c.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        if (base == null) base = new File(c.getFilesDir(), "music");
        return new File(base, FOLDER);
    }

    /** Moves a finished file to the shared Music folder when the phone allows it. Returns a display location. */
    static String publish(Context c, File file) {
        if (Build.VERSION.SDK_INT < 29) return "Bộ nhớ ứng dụng/Music/" + FOLDER;
        ContentResolver resolver = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + FOLDER);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = null;
        try {
            uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (uri == null) return "Bộ nhớ ứng dụng/Music/" + FOLDER;
            try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("no output");
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return "Music/" + FOLDER;
        } catch (Exception e) {
            if (uri != null) try { resolver.delete(uri, null, null); } catch (Exception ignored) {}
            return "Bộ nhớ ứng dụng/Music/" + FOLDER;
        }
    }

    static List<Item> list(Context c) {
        List<Item> out = new ArrayList<>();
        File[] files = workFolder(c).listFiles();
        if (files != null) for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".m4a") && f.length() > 0)
                out.add(new Item(f.getName(), null, f.length(), f.lastModified(), f));
        }
        if (Build.VERSION.SDK_INT >= 29) {
            Uri collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String[] cols = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED};
            try (Cursor cur = c.getContentResolver().query(collection, cols,
                    MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?", new String[]{Environment.DIRECTORY_MUSIC + "/" + FOLDER + "%"},
                    null)) {
                if (cur != null) while (cur.moveToNext()) {
                    long id = cur.getLong(0);
                    out.add(new Item(cur.getString(1), ContentUris.withAppendedId(collection, id), cur.getLong(2), cur.getLong(3) * 1000L, null));
                }
            } catch (Exception ignored) {}
        }
        Collections.sort(out, (a, b) -> Long.compare(b.date, a.date));
        return out;
    }

    static Uri shareUri(Context c, Item item) {
        if (item.uri != null) return item.uri;
        return RadioHost.getUriForFile(c, item.file);
    }

    static boolean delete(Context c, Item item) {
        try {
            if (item.file != null) return item.file.delete();
            return c.getContentResolver().delete(item.uri, null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }
}
