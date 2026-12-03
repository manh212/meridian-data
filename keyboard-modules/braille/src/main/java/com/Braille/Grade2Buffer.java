package com.Braille;

import android.content.Context;
import android.text.TextUtils;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Grade 2 & Grade 3 Vietnamese Braille contraction buffer.
 *
 * <p>Uses {@link BraillePluginAssets#open(Context, String)} for Meridian {@code .mpk} plugin
 * compatibility and supports non-blocking background preloading via {@link #preloadAsync(Context)}
 * so opening the IME never stalls the main UI thread.
 */
public final class Grade2Buffer {
    private static final String TABLE_ASSET = "braille_vi_g2.properties";
    private static final Object TABLE_LOCK = new Object();
    private static final ExecutorService PRELOAD_EXECUTOR =
            Executors.newSingleThreadExecutor(
                    runnable -> {
                        Thread thread = new Thread(runnable, "braille-grade2-preload");
                        thread.setDaemon(true);
                        return thread;
                    });

    private static volatile Properties table;
    private static volatile boolean preloadScheduled;

    private final ArrayList<String> cells = new ArrayList<>();
    private int choice = -1;

    /**
     * Triggers lazy background loading of {@code braille_vi_g2.properties} when Grade 2 or Grade 3
     * is enabled. Safe to call repeatedly from the main thread.
     */
    public static void preloadAsync(Context context) {
        if (context == null || table != null || preloadScheduled) {
            return;
        }
        final Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        synchronized (TABLE_LOCK) {
            if (table != null || preloadScheduled) {
                return;
            }
            preloadScheduled = true;
        }
        PRELOAD_EXECUTOR.execute(() -> loadTableLocked(appContext));
    }

    private static Properties loadTableLocked(Context context) {
        Properties existing = table;
        if (existing != null) {
            return existing;
        }
        synchronized (TABLE_LOCK) {
            if (table != null) {
                return table;
            }
            Properties loaded = new Properties();
            try (InputStream stream = BraillePluginAssets.open(context, TABLE_ASSET);
                    InputStreamReader reader =
                            new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                loaded.load(reader);
                table = loaded;
                return loaded;
            } catch (Exception e) {
                preloadScheduled = false;
                return null;
            }
        }
    }

    public static String lookup(Context context, String sequence) {
        String custom = Grade2Editor.lookup(context, sequence);
        if (custom != null) {
            return custom;
        }
        Properties properties = table;
        if (properties == null) {
            properties = loadTableLocked(context);
            if (properties == null) {
                return null;
            }
        }
        return Grade3Table.addCandidates(context, sequence, properties.getProperty(sequence));
    }

    public void add(String cell) {
        this.cells.add(cell);
        this.choice = -1;
    }

    public String[] candidates(Context context) {
        String lookup = lookup(context, TextUtils.join("-", this.cells));
        if (lookup == null || lookup.isEmpty()) {
            return null;
        }
        return lookup.split("\\|");
    }

    public String[] cells() {
        return this.cells.toArray(new String[0]);
    }

    public void choose(int index) {
        this.choice = index;
    }

    public int getChoice() {
        return this.choice;
    }

    public void removeLast() {
        int size = size();
        if (size > 0) {
            this.cells.remove(size - 1);
            this.choice = -1;
        }
    }

    public int size() {
        return this.cells.size();
    }
}
