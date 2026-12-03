package com.Braille;

import android.content.Context;
import com.google.android.accessibility.talkback.appstore.PluginManager;
import java.io.IOException;
import java.io.InputStream;

/**
 * Opens data assets bundled inside the {@code braille_keyboard} {@code .mpk} plugin via
 * {@link PluginManager#openAsset}, with automatic fallback to {@link Context#getAssets()}
 * in unit tests or non-plugin environments.
 */
final class BraillePluginAssets {
    private static final String PLUGIN_ID = "braille_keyboard";

    private BraillePluginAssets() {}

    static InputStream open(Context context, String relativePath) throws IOException {
        try {
            return PluginManager.openAsset(context, PLUGIN_ID, relativePath);
        } catch (LinkageError | RuntimeException e) {
            return context.getAssets().open(relativePath);
        }
    }
}
