package com.google.android.accessibility.talkback.appstore;

import android.content.Context;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/** Test-only host. Never opens consent UI, invokes speech or accesses the microphone. */
public final class RecorderHostBridge {
    public interface CallMonitor {
        void onAccessibilityEvent(Context context, AccessibilityEvent event);
        default void start(Context context) {}
    }
    public interface RecorderController {
        boolean executeCommand(Context context,String command);
        String statusSummary(Context context);
        boolean isRecordingOrStarting();
        boolean isCameraInUse();
        void releaseCameraIfActive(Context context);
        void updateCallerHint(String pkg,String caller);
        String diagnosticLogs(Context context);
    }
    public static void registerController(RecorderController c) {}
    public static void launchPluginActivity(Context context,Intent i) {}
    public static boolean isScreenReaderActive(){return true;}
    public static boolean isScreenReaderPaused(){return false;}
    public static boolean speak(String text,boolean interrupt){return false;}
    public static void setPlaybackActive(boolean value) {}
    public static boolean isDimScreenEnabled(Context c){return false;}
    public static void setDimScreenEnabled(Context c,boolean value) {}
}
