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
        config = app.getSharedPreferences("soundstage_3d_prefs", Context.MODE_PRIVATE);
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

    boolean paired() { return factory != null; }
    boolean owns(MediaPlayer m) { return m != null && paired() && factory.getDeclaringClass().isInstance(m); }
    MediaPlayer create() throws ReflectiveOperationException { return factory.newInstance(app); }

    static boolean supports(boolean enabled, String mode, String path, boolean rendered) {
        if (!enabled || path == null || rendered) return false;
        if (!path.startsWith("/") && !path.startsWith("content://")) return false;
        // Only these two original modes use the current track as a standalone audio source.
        return "FULL_MIX".equals(mode) || "BRIR_ROOM".equals(mode);
    }

    boolean wants(String path) {
        return paired() && supports(config.getBoolean("enabled", false), config.getString("mode", null),
                path, rendered(path));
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

    float speed() { return config.getFloat("playback_speed", 1f); }
    float pitch() { return (float) Math.pow(2.0, config.getFloat("pitch_semitones", 0f) / 12.0); }
    void speed(float value) { config.edit().putFloat("playback_speed", Math.min(2f, value)).apply(); }
    void pitch(float value) { config.edit().putFloat("pitch_semitones", (float) (12 * Math.log(value) / Math.log(2))).apply(); }
}
