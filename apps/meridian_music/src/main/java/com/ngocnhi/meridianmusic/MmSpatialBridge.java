package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.net.Uri;
import java.io.File;
import java.lang.reflect.Constructor;
import java.util.HashSet;
import java.util.Set;

/** No static references to Media3 or Kotlin: a previous Meridian host can still load this MPK. */
final class MmSpatialBridge {
    static final String ACTIVITY = "com.aistudio.mediatool.MeridianSpatialActivity";
    private static final String PLAYER = "com.aistudio.mediatool.MusicSpatialPlayer";
    private static final String RENDERED = "spatial_rendered_outputs";
    static final int REQUEST = 56;
    // Match the exact upstream registry (URLs, weights, formats and inference profiles).
    static final String CONTRACT = "meridian-spatial/v1:5581135300e51288fa08d23e49cbeb5a81fcc13184f53008a9dfda7453260254";
    static boolean matches(Object value) { return CONTRACT.equals(value); }
    private final Context app;
    private final Constructor<? extends MediaPlayer> factory;
    private final SharedPreferences config;
    private final java.lang.reflect.Method resetControls, roomNeedsSpeaker;
    private final java.lang.reflect.Method reload, effectState, effectLayers, effectNote, effectFailure;
    private final boolean global, separatedSettings;

    MmSpatialBridge(Context context) {
        app = context.getApplicationContext();
        Constructor<? extends MediaPlayer> found = null;
        if (hasInternalEditor(app)) try {
            Class<? extends MediaPlayer> type = app.getClassLoader().loadClass(PLAYER).asSubclass(MediaPlayer.class);
            if (!matches(type.getMethod("spatialContract").invoke(null)))
                throw new NoSuchMethodException("Incompatible spatial model contract");
            type.getMethod("initialize", Context.class).invoke(null, app);
            found = type.getConstructor(Context.class);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // No host module on old Meridian builds. Preserve the installed plugin's original path.
        }
        factory = found;
        java.lang.reflect.Method optional = null;
        if (factory != null) {
            try {
                optional = factory.getDeclaringClass().getMethod("resetSoundstageControls", Context.class);
            } catch (NoSuchMethodException | SecurityException unavailable) { /* Matching earlier host. */ }
        }
        resetControls = optional;
        java.lang.reflect.Method live = null, state = null, layers = null, note = null, failure = null;
        if (factory != null) {
            try {
                Class<?> type = factory.getDeclaringClass();
                Object version = type.getMethod("transportVersion").invoke(null);
                if (version instanceof Integer && ((Integer) version) >= 3) {
                    live = type.getMethod("reloadSoundstage");
                    state = type.getMethod("effectState");
                    layers = type.getMethod("effectLayers");
                    note = type.getMethod("effectNote");
                    try { failure = type.getMethod("effectFailure"); }
                    catch (NoSuchMethodException previousHost) { /* v3 without typed diagnostics. */ }
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException previousHost) {
                // No global route on this host.
            }
        }
        reload = live;
        effectState = state;
        effectLayers = layers;
        effectNote = note;
        effectFailure = failure;
        global = reload != null && effectState != null && effectLayers != null;
        boolean separated = false;
        if (global) try {
            Object version = factory.getDeclaringClass().getMethod("settingsVersion").invoke(null);
            separated = version instanceof Integer && ((Integer) version) >= 1;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException previousHost) {
            // Older hosts implement only the combined audio screen.
        }
        separatedSettings = separated;
        java.lang.reflect.Method speakerCheck = null;
        if (global) try {
            speakerCheck = factory.getDeclaringClass().getMethod("roomNeedsSpeaker", Context.class);
        } catch (NoSuchMethodException | LinkageError | SecurityException previousHost) {
            // Earlier hosts do not expose the chosen Room layout.
        }
        roomNeedsSpeaker = speakerCheck;
        config = app.getSharedPreferences("soundstage_3d_prefs", Context.MODE_PRIVATE);
        // Earlier hosts may still consult these legacy keys when opening the native adapter.
        if (config.contains("playback_speed") || config.contains("pitch_semitones")) {
            config.edit().remove("playback_speed").remove("pitch_semitones").apply();
        }
    }

    static boolean acceptResult(int generation, int active, Object requestPlayer, Object currentPlayer) {
        return generation == active && requestPlayer != null && requestPlayer == currentPlayer;
    }

    static boolean internalDestination(boolean enabled, boolean exported, int uid, int appUid) {
        return enabled && !exported && uid == appUid;
    }

    private static boolean hasInternalEditor(Context app) {
        try {
            ComponentName target = new ComponentName(app.getPackageName(), ACTIVITY);
            ActivityInfo info = app.getPackageManager().getActivityInfo(target, 0);
            return info.applicationInfo != null && internalDestination(info.enabled, info.exported,
                    info.applicationInfo.uid, app.getApplicationInfo().uid);
        } catch (PackageManager.NameNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    static boolean restoreCustomRoom(String mode, String selected, String customPath) {
        return "BRIR_ROOM".equals(mode) && selected == null && customPath != null && !customPath.trim().isEmpty();
    }

    static String importAsset(Context app, File file, boolean brir) throws ReflectiveOperationException {
        Class<?> type = app.getClassLoader().loadClass(PLAYER);
        if (!matches(type.getMethod("spatialContract").invoke(null))) throw new NoSuchMethodException();
        return (String) type.getMethod("importMusicAsset", Context.class, String.class, boolean.class)
                .invoke(null, app, file.getAbsolutePath(), brir);
    }

    boolean paired() { return factory != null; }
    boolean owns(MediaPlayer m) { return m != null && paired() && factory.getDeclaringClass().isInstance(m); }
    MediaPlayer create() throws ReflectiveOperationException { return factory.newInstance(app); }

    static boolean supports(boolean enabled, String mode, String path, boolean rendered) {
        if (!enabled || path == null || rendered) return false;
        if (!path.startsWith("/") && !path.startsWith("content://")) return false;
        // Only these two original modes use the current track as a standalone audio source.
        return "FULL_MIX".equals(mode) || "BRIR_ROOM".equals(mode);
    }

    boolean hasControls() { return resetControls != null; }
    boolean hasGlobalSettings() { return global; }
    boolean hasSeparatedSettings() { return separatedSettings; }
    boolean waitsForRoomSpeaker() {
        if (roomNeedsSpeaker == null) return false;
        try { return Boolean.TRUE.equals(roomNeedsSpeaker.invoke(null, app)); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return false; }
    }
    boolean spatialEnabled() { return config.getBoolean("enabled", false); }
    String mode() { return config.getString("mode", "FULL_MIX"); }
    SharedPreferences configPrefs() { return config; }

    boolean canBufferSpatial(String path) {
        return MmSpatialRoute.buffer(global, spatialEnabled(), mode(), MmOnlineExtractor.isOnlineUri(path));
    }

    boolean refresh(MediaPlayer player) {
        if (!global || !owns(player)) return false;
        try { return Boolean.TRUE.equals(reload.invoke(player)); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return false; }
    }

    String state(MediaPlayer player) { return capture(effectState, player, spatialEnabled() ? "fallback" : "off"); }
    String layers(MediaPlayer player) { return capture(effectLayers, player, ""); }
    String note(MediaPlayer player) { return capture(effectNote, player, ""); }
    String failure(MediaPlayer player) { return capture(effectFailure, player, ""); }

    private String capture(java.lang.reflect.Method method, MediaPlayer player, String fallback) {
        if (!global || method == null || !owns(player)) return fallback;
        try {
            Object result = method.invoke(player);
            return result instanceof String ? (String) result : fallback;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return fallback; }
    }

    static boolean controlSource(String path, boolean rendered) {
        return !rendered && (path == null || path.startsWith("/") || path.startsWith("content://"));
    }

    boolean canUseControls(String path) { return hasControls() && controlSource(path, rendered(path)); }

    boolean reset() {
        if (!hasControls()) return !paired();
        try {
            resetControls.invoke(null, app);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    boolean wants(String path) {
        if (!paired() || path == null) return false;
        if (global && spatialEnabled() && controlSource(path, rendered(path))) return true;
        if (supports(config.getBoolean("enabled", false), config.getString("mode", null), path, rendered(path)))
            return true;
        if (!canUseControls(path)) return false;
        if (Math.abs(config.getFloat("bass_boost_db", 0f)) >= .05f ||
                Math.abs(config.getFloat("treble_boost_db", 0f)) >= .05f) return true;
        if (!config.getBoolean("graphic_eq_enabled", false))
            return !"OFF".equals(config.getString("headphone_eq_preset", "OFF"));
        String gains = config.getString("graphic_eq_gains_db", "");
        if (gains == null || gains.length() > 128) return false;
        for (String v : gains.split(",")) {
            try { if (Math.abs(Integer.parseInt(v)) > 0) return true; }
            catch (NumberFormatException invalid) { /* Safe neutral band. */ }
        }
        return false;
    }

    boolean rendered(String path) {
        return path != null && paired() && Mm.prefs(app).getStringSet(RENDERED, java.util.Collections.emptySet()).contains(path);
    }

    static String validOutput(String output) {
        if (output == null || output.isEmpty()) return null;
        if (output.startsWith("content://")) return Uri.parse(output).getAuthority() == null ? null : output;
        if (output.startsWith("file://")) output = Uri.parse(output).getPath();
        if (output == null || !output.startsWith("/")) return null;
        File file = new File(output);
        return file.isFile() && file.length() > 0 ? output : null;
    }

    static void rememberOutput(Context c, String path) {
        SharedPreferences p = Mm.prefs(c);
        Set<String> set = new HashSet<>(p.getStringSet(RENDERED, java.util.Collections.emptySet()));
        set.add(path);
        p.edit().putStringSet(RENDERED, set).apply();
    }


}
