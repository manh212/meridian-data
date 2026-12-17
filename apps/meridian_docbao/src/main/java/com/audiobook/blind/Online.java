package com.audiobook.blind;

import android.content.Context;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;


import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Tổng hợp giọng đọc trên máy và bộ đệm WAV. */
final class Online {
    private Online() {}

    static final String ASSISTANT = "meridian_assistant", AI_VOICE = "internal.ai.voice";
    static final int QUALITY_LOW = 0, QUALITY_MEDIUM = 1, QUALITY_HIGH = 2;

    static int clampQuality(int q) {
        return (q < QUALITY_LOW || q > QUALITY_HIGH) ? QUALITY_MEDIUM : q;
    }

    static String[] aiQualityLabels() {
        return new String[] {"Thấp (nhanh nhất)", "Trung bình (cân bằng)", "Cao (mượt nhất)"};
    }

    static String aiQualityLabel(int q) {
        return aiQualityLabels()[clampQuality(q)];
    }

    static String encodeAiVoice(String voiceId, int quality) {
        String base = (voiceId == null || voiceId.isEmpty()) ? "default" : stripAiQuality(voiceId);
        return base + "|q=" + clampQuality(quality);
    }

    static String stripAiQuality(String voiceId) {
        if (voiceId == null) return "";
        int idx = voiceId.indexOf("|q=");
        return idx >= 0 ? voiceId.substring(0, idx) : voiceId;
    }

    static int parseAiQuality(String voiceId, int fallback) {
        if (voiceId != null) {
            int idx = voiceId.indexOf("|q=");
            if (idx >= 0) {
                try { return clampQuality(Integer.parseInt(voiceId.substring(idx + 3))); } catch (NumberFormatException ignored) {}
            }
        }
        return clampQuality(fallback);
    }
    private static volatile Context appContext;

    static void init(Context c) {
        if (c != null) appContext = c.getApplicationContext();
    }

    static boolean isAssistantAvailable(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return false;
        try {
            return PluginHostBridge.isAssistantVoiceAvailable(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isAiVoiceReady(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return false;
        try {
            Object r = PluginHostBridge.class.getMethod("isAiVoiceReady", Context.class).invoke(null, ctx);
            return Boolean.TRUE.equals(r);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void ensureAiVoiceDownloading(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return;
        try {
            PluginHostBridge.class.getMethod("ensureAiVoiceDownloading", Context.class).invoke(null, ctx);
        } catch (Throwable ignored) {}
    }

    static String aiVoiceDownloadStatus(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return null;
        try {
            Object r = PluginHostBridge.class.getMethod("getAiVoiceDownloadStatus", Context.class).invoke(null, ctx);
            return r instanceof String ? (String) r : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static List<VoiceInfo> aiVoices(Context c) {
        List<VoiceInfo> out = new ArrayList<>();
        Context ctx = c != null ? c : appContext;
        if (ctx != null) {
            try {
                Object raw = PluginHostBridge.class.getMethod("getAiVoiceIds", Context.class).invoke(null, ctx);
                if (raw instanceof List) {
                    for (Object item : (List<?>) raw) {
                        if (!(item instanceof String)) continue;
                        String id = (String) item;
                        out.add(new VoiceInfo(AI_VOICE, id, aiVoiceLabel(ctx, id)));
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (out.isEmpty()) {
            out.add(new VoiceInfo(AI_VOICE, "ai-nu", "Giọng nữ AI"));
        }
        return out;
    }

    static String aiVoiceLabel(Context c, String voiceId) {
        String cleanId = stripAiQuality(voiceId);
        if (cleanId.isEmpty() || "default".equals(cleanId)) return "Giọng nữ AI";
        Context ctx = c != null ? c : appContext;
        if (ctx != null) {
            try {
                Object r = PluginHostBridge.class.getMethod("getAiVoiceLabel", Context.class, String.class)
                        .invoke(null, ctx, cleanId);
                if (r instanceof String && !((String) r).isEmpty()) return (String) r;
            } catch (Throwable ignored) {}
        }
        return "Giọng nữ AI";
    }

    static boolean speakWithAiVoice(Context c, String text, String voiceId, float rate, float pitch, float volume, int stream, boolean flush, int quality) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null || text == null || text.trim().isEmpty()) return false;
        String cleanId = stripAiQuality(voiceId);
        String vid = (cleanId.isEmpty() || "default".equals(cleanId)) ? null : cleanId;
        int q = parseAiQuality(voiceId, quality);
        try {
            PluginHostBridge.class.getMethod(
                    "speakWithAiVoice", Context.class, String.class, String.class,
                    float.class, float.class, float.class, int.class, boolean.class, int.class)
                    .invoke(null, ctx, text, vid, rate, pitch, volume, stream, flush, q);
            return true;
        } catch (NoSuchMethodException fallback) {
            try {
                PluginHostBridge.class.getMethod(
                        "speakWithAiVoice", Context.class, String.class, String.class,
                        float.class, float.class, float.class, int.class, boolean.class)
                        .invoke(null, ctx, text, vid, rate, pitch, volume, stream, flush);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean synthesizeAiVoiceToWav(Context c, String text, String voiceId, File outFile, float speed, float pitch, int quality) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null || text == null || text.trim().isEmpty() || outFile == null) return false;
        String cleanId = stripAiQuality(voiceId);
        String vid = (cleanId.isEmpty() || "default".equals(cleanId)) ? null : cleanId;
        int q = parseAiQuality(voiceId, quality);
        try {
            Object r = PluginHostBridge.class.getMethod(
                    "synthesizeAiVoiceToWav", Context.class, String.class, String.class,
                    File.class, float.class, float.class, int.class)
                    .invoke(null, ctx, text, vid, outFile, speed, pitch, q);
            return Boolean.TRUE.equals(r);
        } catch (NoSuchMethodException fallback) {
            try {
                Object r = PluginHostBridge.class.getMethod(
                        "synthesizeAiVoiceToWav", Context.class, String.class, String.class,
                        File.class, float.class, float.class)
                        .invoke(null, ctx, text, vid, outFile, speed, pitch);
                return Boolean.TRUE.equals(r);
            } catch (Throwable ignored) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    static String serviceName(String id) {
        if (AI_VOICE.equals(id)) return "Giọng nói AI";
        if (ASSISTANT.equals(id)) return "Giọng Trợ lý Meridian";
        return "Giọng hệ thống";
    }

    // Legacy identifiers only, no network synthesis implementations.
    static final String AIDANCING = "aidancing", ZERO = "zerotts";
    static List<VoiceInfo> voices(String ignored) { return Collections.emptyList(); }

    static boolean local(String id) { return AI_VOICE.equals(id) || ASSISTANT.equals(id); }
    static boolean legacyRemote(String id) {
        return "aidancing".equalsIgnoreCase(id) || "zerotts".equalsIgnoreCase(id);
    }

    static final class VoiceInfo {
        final String service, id, name;
        VoiceInfo(String service, String id, String name) { this.service = service; this.id = id; this.name = name; }
    }

    /** Độ dài tối đa một đoạn gửi đi. */
    static int chunk(String service) {
        if (AI_VOICE.equals(service)) return 900;
        if (ASSISTANT.equals(service)) return 1200;
        return 1800;
    }

    // ---------- tạo âm thanh ----------

    /** Hủy được giữa chừng (khi người dùng bấm dừng hoặc qua bài). */
    static final class Call {
        volatile boolean cancelled;
        void cancel() { cancelled = true; }
        void check() throws IOException { if (cancelled || Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy."); }
    }

    /** Đọc đoạn text bằng giọng đã chọn, lưu WAV vào thư mục tạm; dùng lại tệp nếu đã có. */
    static File speak(File cacheDir, String service, String voice, String text, Call call) throws IOException {
        if (!ReaderAccess.enabled(appContext)) throw new IOException(ReaderAccess.MESSAGE);
        if (!local(service)) throw new IOException("Bộ đọc này không có sẵn.");
        File dir = new File(cacheDir, "voice-local");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không tạo được thư mục tạm.");
        File out = new File(dir, digest(service + "|" + voice + "|" + text) + ".wav");
        if (out.isFile() && out.length() > 100) { out.setLastModified(System.currentTimeMillis()); return out; }
        File part = new File(dir, out.getName() + ".part");
        if (AI_VOICE.equals(service)) {
            call.check();
            Context c = appContext;
            if (c == null) throw new IOException("Chưa khởi tạo Giọng nói AI.");
            if (!isAiVoiceReady(c)) {
                ensureAiVoiceDownloading(c);
                String st = aiVoiceDownloadStatus(c);
                throw new IOException(st != null && !st.isEmpty() ? st : "Đang tải xuống dữ liệu giọng nói. Vui lòng chờ hoàn tất.");
            }
            int q = parseAiQuality(voice, new Prefs(c).aiQuality());
            if (!synthesizeAiVoiceToWav(c, text, voice, part, 1.0f, 1.0f, q)
                    || !part.isFile() || part.length() < 100) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("Giọng nói AI chưa tạo được âm thanh.");
            }
        } else if (ASSISTANT.equals(service)) {
            call.check();
            Context c = appContext;
            if (c == null) throw new IOException("Chưa khởi tạo giọng Trợ lý Meridian.");
            if (!isAssistantAvailable(c)) throw new IOException("Chưa tải gói Giọng Trợ lý trong Meridian.");
            if (!PluginHostBridge.synthesizeAssistantVoiceToWav(c, text, part, 1.0f)
                    || !part.isFile() || part.length() < 100) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("Giọng Trợ lý Meridian chưa tạo được âm thanh.");
            }
        }
        if (!part.renameTo(out)) throw new IOException("Không lưu được âm thanh.");
        trim(dir);
        return out;
    }

    /** Giữ thư mục tạm dưới 80 MB. */
    private static void trim(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        List<File> list = new ArrayList<>();
        Collections.addAll(list, files);
        Collections.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        long total = 0;
        for (File f : list) { total += f.length(); if (total > 80L * 1024 * 1024) //noinspection ResultOfMethodCallIgnored
            f.delete(); }
    }

    static String digest(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 16; i++) b.append(String.format(Locale.ROOT, "%02x", d[i] & 255));
            return b.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
