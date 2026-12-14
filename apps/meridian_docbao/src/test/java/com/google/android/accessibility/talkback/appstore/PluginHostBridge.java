package com.google.android.accessibility.talkback.appstore;

import android.content.Context;
import java.util.Collections;
import java.util.List;

/** Test substitute for the compile-only host ABI. Never packaged in the app. */
public final class PluginHostBridge {
    public static boolean installed;
    public static android.os.Bundle lastExtras;
    public static boolean launchProxyActivity(Context c, String id, String target, android.os.Bundle extras, boolean translucent) {
        lastExtras = extras;
        return true;
    }
    public static boolean isAssistantVoiceAvailable(Context c) { return false; }
    public static int speechCalls;
    public static boolean speak(Context c, String text, boolean interrupt) { speechCalls++; return true; }
    public static boolean listenForSpeech(java.util.function.Consumer<String> result) { return false; }
    public static List<String> getInstalledPluginIds(Context c) {
        return installed ? Collections.singletonList("meridian_launcher") : Collections.emptyList();
    }
    public static int remoteCalls, localCalls;
    public static String prompt, answer, error;
    public static java.util.function.BiConsumer<String, String> pending;
    public static void askAiText(Context c, String input, java.util.function.BiConsumer<String, String> result) {
        remoteCalls++;
        prompt = input;
        if (answer == null && error == null) pending = result;
        else result.accept(answer, error);
    }
    public static void askLocalLlm(Context c, String input, java.util.function.Consumer<String> result) {
        localCalls++;
        prompt = input;
        result.accept("");
    }
}
