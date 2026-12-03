package com.Braille;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import com.google.android.accessibility.talkback.TalkBackService;
import com.google.android.accessibility.talkback.pause.PauseController;
import com.google.android.accessibility.utils.output.FeedbackItem;
import com.google.android.accessibility.utils.output.SpeechController;

/** The Braille IME may only work while Meridian's screen reader is active. */
public final class BrailleMeridianBridge {
    private static final String PREFERENCES_ACTIVITY =
            "com.google.android.accessibility.talkback.preference.TalkBackPreferencesActivity";
    private static final String BACKUP_RESET_FRAGMENT =
            "com.google.android.accessibility.talkback.preference.base.BackupResetFragment";
    private static final String EXTRA_FRAGMENT_NAME = "FragmentName";

    private BrailleMeridianBridge() {}

    public static boolean isAvailable() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && TalkBackService.isServiceActive()
                && !PauseController.isPaused();
    }

    /** Use the existing Meridian speech queue. Never construct a TextToSpeech instance. */
    public static void speak(String text, boolean interrupt) {
        if (!isAvailable() || text == null || text.isEmpty()) return;
        TalkBackService service = TalkBackService.getInstance();
        if (service == null) return;
        SpeechController.SpeakOptions options = SpeechController.SpeakOptions.create()
                .setFlags(FeedbackItem.FLAG_FORCE_FEEDBACK_EVEN_IF_AUDIO_PLAYBACK_ACTIVE
                        | FeedbackItem.FLAG_FORCE_FEEDBACK_EVEN_IF_MICROPHONE_ACTIVE)
                .setQueueMode(interrupt
                        ? SpeechController.QUEUE_MODE_INTERRUPT
                        : SpeechController.QUEUE_MODE_QUEUE);
        service.getSpeechController().speak(text, null, options);
    }

    /** Triggers Meridian's Vietnamese spell check across the currently focused editor. */
    public static boolean checkSpellingFullField() {
        if (!isAvailable()) return false;
        TalkBackService service = TalkBackService.getInstance();
        if (service == null) return false;
        try {
            Object res = service.getClass().getMethod("checkSpellingActiveEditor").invoke(service);
            return Boolean.TRUE.equals(res);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Jumps to the next or previous Vietnamese spelling error in the active editor via Meridian. */
    public static boolean navigateToSpellingError(boolean next) {
        if (!isAvailable()) return false;
        TalkBackService service = TalkBackService.getInstance();
        if (service == null) return false;
        try {
            Object res = service.getClass()
                    .getMethod("navigateSpellingErrorActiveEditor", boolean.class)
                    .invoke(service, next);
            return Boolean.TRUE.equals(res);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

        /** Opens Meridian's unified Backup & Reset screen instead of a standalone ZIP exporter. */
    public static boolean openBackupSettings(Context context) {
        if (context == null) return false;
        try {
            Intent intent = new Intent();
            intent.setClassName(context.getPackageName(), PREFERENCES_ACTIVITY);
            intent.putExtra(EXTRA_FRAGMENT_NAME, BACKUP_RESET_FRAGMENT);
            if (!(context instanceof android.app.Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
