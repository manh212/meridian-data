package com.khiemthi.dienthoai;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.Locale;

/** Text-to-speech with the engine, voice, speed, pitch, volume and sound channel the user chose. */
final class Speaker implements TextToSpeech.OnInitListener {
    private final TextToSpeech tts;
    private boolean ready, dead;
    private String voice;
    private float rate = 1f, pitch = 1f, volume = 1f;
    private int stream;
    private String pendingText;
    private int pendingRepeats;
    private final Runnable onReady;

    Speaker(Context c, String engine, Runnable onReady) {
        this.onReady = onReady;
        this.stream = android.media.AudioManager.STREAM_MUSIC;
        tts = engine == null || engine.isEmpty() ? new TextToSpeech(c.getApplicationContext(), this)
                : new TextToSpeech(c.getApplicationContext(), this, engine);
    }

    TextToSpeech engine() { return tts; }
    boolean isReady() { return ready; }

    void configure(String voice, float rate, float pitch, float volume, int stream) {
        this.voice = voice; this.rate = rate; this.pitch = pitch; this.volume = volume; this.stream = stream;
        if (ready) apply();
    }

    @Override public void onInit(int status) {
        if (dead) return;
        ready = status == TextToSpeech.SUCCESS;
        if (!ready) return;
        apply();
        if (onReady != null) onReady.run();
        if (pendingText != null) { say(pendingText, pendingRepeats); pendingText = null; }
    }

    private void apply() {
        try {
            boolean set = false;
            if (voice != null && !voice.isEmpty() && tts.getVoices() != null) {
                for (Voice v : tts.getVoices()) if (v.getName().equals(voice)) { tts.setVoice(v); set = true; break; }
            }
            if (!set) {
                Locale vi = new Locale("vi", "VN");
                if (tts.isLanguageAvailable(vi) >= TextToSpeech.LANG_AVAILABLE) tts.setLanguage(vi);
            }
            tts.setSpeechRate(rate);
            tts.setPitch(pitch);
        } catch (Exception ignored) {
            // a broken engine must not stop the phone ringing
        }
    }

    /** Says the text the given number of times with a short pause between. */
    void say(String text, int repeats) {
        if (dead) return;
        if (!ready) { pendingText = text; pendingRepeats = repeats; return; }
        Bundle params = new Bundle();
        params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, stream);
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume);
        int times = Math.max(1, repeats);
        for (int i = 0; i < times; i++) {
            tts.speak(text, i == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, params, "say" + i);
            if (i < times - 1) tts.playSilentUtterance(1200, TextToSpeech.QUEUE_ADD, "gap" + i);
        }
    }

    void stop() { pendingText = null; if (ready) tts.stop(); }

    void shutdown() { dead = true; pendingText = null; try { tts.stop(); tts.shutdown(); } catch (Exception ignored) {} }
}
