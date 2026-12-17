package com.audiobook.blind;

import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.net.URI;
import java.util.Locale;

/** Shared by the reader, tool entry point and audio export. No file paths or persistent payloads. */
final class DocumentRequest {
    // Keep the complete UTF-16 extra below 48 KiB, including room for the other extras.
    static final int LIMIT = 24000;
    static final String TOO_LONG = "Văn bản quá dài. Hãy chọn từng phần, tối đa 24.000 ký tự.";
    static final String FORMAT = "docbao.export_format";
    static final String SERVICE = "docbao.export_service";
    static final String VOICE = "docbao.export_voice";
    static boolean custom(String url) { return url != null && url.startsWith("docbao://custom/"); }
    static String title(String title) {
        if (title == null || title.trim().isEmpty() || title.length() > 160 || title.contains("/") ||
                title.contains("\\") || title.contains("\n")) return "Văn bản";
        return title.trim();
    }

    static String link(String raw) {
        try {
            if (raw == null || raw.length() > 8192) return "";
            URI uri = new URI(raw.trim());
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return "";
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443)) return "";
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (!host.contains(".") || host.endsWith(".local") || host.endsWith(".localhost")
                    || host.endsWith(".internal") || !host.substring(host.lastIndexOf('.') + 1).matches(".*[a-z].*")) return "";
            String url = uri.toASCIIString();
            int fragment = url.indexOf('#');
            if (fragment >= 0) url = url.substring(0, fragment);
            return url.length() <= 8192 ? url : "";
        } catch (Exception badUrl) { return ""; }
    }

    /** Settings are authoritative, including choices saved before 3.2.0. A tool cannot switch sources. */
    static Prefs.Voice selected(Prefs prefs, String service, String id) {
        if (!prefs.online()) {
            if (Online.AI_VOICE.equals(prefs.engine()) &&
                    (service.isEmpty() || Online.AI_VOICE.equals(service))) {
                String vid = prefs.voiceVi().isEmpty() ? "default" : prefs.voiceVi();
                if (id.isEmpty() || id.equals(vid) || id.equals("default"))
                    return new Prefs.Voice(Online.AI_VOICE, Online.encodeAiVoice(vid, prefs.aiQuality()), "Giọng nói AI", true);
            }
            if (Online.ASSISTANT.equals(prefs.engine()) &&
                    (service.isEmpty() || Online.ASSISTANT.equals(service)) && (id.isEmpty() || id.equals("default")))
                return new Prefs.Voice(Online.ASSISTANT, "default", "Trợ lý Meridian", true);
            return null;
        }
        for (Prefs.Voice v : prefs.activeVoices()) {
            if (!service.isEmpty() && !v.service.equals(service)) continue;
            if (!id.isEmpty() && !v.id.equals(id)) continue;
            if (!Online.ZERO.equals(v.service) && !Online.AIDANCING.equals(v.service)) continue;
            for (Online.VoiceInfo voice : Online.voices(v.service))
                if (voice.id.equals(v.id)) return new Prefs.Voice(v.service, v.id, voice.name, true);
        }
        return null;
    }

    static boolean offline(TextToSpeech tts) {
        try {
            Voice voice = tts.getVoice();
            return voice != null && !voice.isNetworkConnectionRequired();
        } catch (RuntimeException unavailable) { return false; }
    }
    private DocumentRequest() {}
}
