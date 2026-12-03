package com.Braille;

import android.content.SharedPreferences;
import android.util.Log;

/** Type-safe SharedPreferences readers matching version 181 semantics. */
public final class SettingRead {
    private static final String TAG = "BrailleSettings";

    private SettingRead() {}

    public static boolean getBoolean(SharedPreferences prefs, String key, boolean fallback) {
        try {
            return prefs.getBoolean(key, fallback);
        } catch (ClassCastException e) {
            Log.w(TAG, key);
            return fallback;
        }
    }

    public static int getInt(SharedPreferences prefs, String key, int fallback) {
        try {
            return prefs.getInt(key, fallback);
        } catch (ClassCastException e) {
            Log.w(TAG, key);
            return fallback;
        }
    }

    public static float getFloat(SharedPreferences prefs, String key, float fallback) {
        try {
            return prefs.getFloat(key, fallback);
        } catch (ClassCastException e) {
            Log.w(TAG, key);
            return fallback;
        }
    }

    public static String getString(SharedPreferences prefs, String key, String fallback) {
        try {
            String value = prefs.getString(key, fallback);
            return value == null ? fallback : value;
        } catch (ClassCastException e) {
            Log.w(TAG, key);
            return fallback;
        }
    }
}
