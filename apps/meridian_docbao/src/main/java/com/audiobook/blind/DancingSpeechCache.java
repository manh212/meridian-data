package com.audiobook.blind;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/** Shared on-device WAV cache for active playback and sequential background prefetch. */
public final class DancingSpeechCache {
    private static final long MAX_CACHE_BYTES = 100L * 1024L * 1024L;
    private static final ConcurrentHashMap<String, ReentrantLock> LOCKS = new ConcurrentHashMap<>();
    private static final ReentrantLock PROVIDER_REQUEST_LOCK = new ReentrantLock(true);

    private DancingSpeechCache() {}

    public static File folder(Context context) {
        return new File(context.getCacheDir(), "aidancing-speech");
    }

    public static String key(int voice, String text) {
        return AiDancingClient.digest(voice + "|" + text);
    }

    public static File file(Context context, int voice, String text) {
        return new File(folder(context), key(voice, text) + ".wav");
    }

    public static boolean valid(File file) {
        if (file == null || !file.isFile() || file.length() <= 0 || file.length() > 12000000L) return false;
        try {
            WavAudio.inspect(read(file));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Waits on the same cache-key lock in both workers, then reuses or atomically writes the WAV. */
    public static byte[] getOrCreate(Context context, int voice, String text, AiDancingClient client) throws Exception {
        File directory = folder(context);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Không tạo được thư mục lưu giọng đọc.");
        File target = file(context, voice, text);
        ReentrantLock lock = LOCKS.computeIfAbsent(target.getAbsolutePath(), unused -> new ReentrantLock(true));
        try {
            while (!lock.tryLock(200, TimeUnit.MILLISECONDS)) checkInterrupted();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Đã hủy chờ cache AI Dancing.");
        }
        File staging = null;
        try {
            checkInterrupted();
            if (valid(target)) {
                target.setLastModified(System.currentTimeMillis());
                return read(target);
            }
            byte[] audio;
            try {
                while (!PROVIDER_REQUEST_LOCK.tryLock(200, TimeUnit.MILLISECONDS)) checkInterrupted();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Đã hủy chờ yêu cầu AI Dancing.");
            }
            try { audio = client.audio(text, voice); }
            finally { PROVIDER_REQUEST_LOCK.unlock(); }
            WavAudio.inspect(audio);
            checkInterrupted();
            staging = File.createTempFile("part-", ".wav", directory);
            try (FileOutputStream out = new FileOutputStream(staging)) {
                out.write(audio);
                out.getFD().sync();
            }
            checkInterrupted();
            if (target.exists() && !target.delete()) throw new IOException("Không thay được cache giọng đọc lỗi.");
            if (!staging.renameTo(target)) throw new IOException("Không lưu được đoạn giọng đọc.");
            staging = null;
            target.setLastModified(System.currentTimeMillis());
            return audio;
        } finally {
            if (staging != null) staging.delete();
            lock.unlock();
        }
    }

    public static byte[] read(File file) throws IOException {
        if (file.length() > 12000000L) throw new IOException("Âm thanh quá lớn.");
        try (InputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    /** Keeps the existing bounded cache policy while protecting files still used by playback. */
    public static void prune(Context context, Iterable<File> protectedFiles) {
        File directory = folder(context);
        File[] files = directory.listFiles(file -> file.isFile() && file.getName().endsWith(".wav"));
        if (files == null) return;
        Set<String> protectedPaths = new HashSet<>();
        if (protectedFiles != null) for (File file : protectedFiles) if (file != null) protectedPaths.add(file.getAbsolutePath());
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        long total = 0;
        for (File file : files) total += file.length();
        for (File file : files) {
            if (total <= MAX_CACHE_BYTES) break;
            if (protectedPaths.contains(file.getAbsolutePath())) continue;
            long size = file.length();
            if (file.delete()) total -= size;
        }
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Đã hủy tác vụ AI Dancing.");
    }
}
