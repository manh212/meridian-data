package com.google.android.accessibility.talkback.appstore;

import android.content.Context;

/** Compile-only host substitute for pre-existing reader-on scenarios. */
public final class MeridianReaderGate {
    public static boolean enabled = true;
    public static boolean isEnabled(Context context) { return enabled; }
}
