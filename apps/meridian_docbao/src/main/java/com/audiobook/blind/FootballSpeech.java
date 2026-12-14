package com.audiobook.blind;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;

final class FootballSpeech {
    private FootballSpeech() {}

    static TextToSpeech create(Context context, TextToSpeech.OnInitListener listener) {
        String engine = profile(context).androidEngine();
        return new TextToSpeech(context, listener, engine);
    }

    static boolean apply(Context context, TextToSpeech speech) {
        return profile(context).apply(speech, VoiceProfile.VIETNAMESE);
    }

    static Bundle audio(Context context) {
        return profile(context).params();
    }

    private static VoiceProfile profile(Context context) {
        Prefs prefs = new Prefs(context);
        return new VoiceProfile(prefs.engine(), prefs.voiceVi(), prefs.rate(), prefs.pitch(), 1f,
                java.util.Collections.emptyList());
    }
}
