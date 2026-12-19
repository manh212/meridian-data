package com.ngocnhi.meridianmusic;

import android.content.Context;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import dalvik.system.DexClassLoader;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class MmYouTubeMusic {
    private static final String ENTRY = "com.metrolist.android.playback.MeridianEngine";
    private static final Pattern LIST = Pattern.compile("[?&]list=([A-Za-z0-9_-]+)(?:[&#]|$)");
    private static BiFunction<String, Object, Object> engine;

    @SuppressWarnings("unchecked")
    private static synchronized BiFunction<String, Object, Object> engine(Context context) throws IOException {
        if (engine != null) return engine;
        Context app = context.getApplicationContext();
        File apk = PluginHostBridge.getPluginAssetFile(app, MusicHost.PLUGIN_ID, "metrolist/runtime.apk");
        if (apk == null || !apk.isFile() || !apk.setReadOnly()) throw new IOException("Metrolist runtime");
        ClassLoader loader = new DexClassLoader(apk.getAbsolutePath(), app.getCodeCacheDir().getAbsolutePath(),
                apk.getParent(), Context.class.getClassLoader());
        Thread worker = Thread.currentThread();
        ClassLoader original = worker.getContextClassLoader();
        try {
            worker.setContextClassLoader(loader);
            engine = (BiFunction<String, Object, Object>) loader.loadClass(ENTRY)
                    .getConstructor(Context.class).newInstance(app);
            return engine;
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IOException("Metrolist " + MmInit.unwrap(e).getClass().getSimpleName(), e);
        } finally {
            worker.setContextClassLoader(original);
        }
    }

    @SuppressWarnings("unchecked")
    static BiFunction<String, Object, Object> session(Context context, Consumer<String> event) throws IOException {
        return (BiFunction<String, Object, Object>) engine(context).apply("session", event);
    }

    static String metadata(Context context, String uri) throws IOException {
        if (uri == null || !uri.matches("yt://[A-Za-z0-9_-]{11}")) throw new IOException("YouTube ID");
        MmOnlineExtractor.OnlineTrack track = MmOnlineExtractor.loadMeta(context, uri);
        try {
            JSONObject result = new JSONObject().put("id", uri.substring(5));
            if (track != null) result.put("title", track.title).put("artist", track.artist)
                    .put("duration", track.durationMs / 1000L);
            return result.toString();
        } catch (JSONException e) {
            throw new IOException("YouTube metadata", e);
        }
    }

    static File localFile(Context context, String uri, boolean save) throws IOException {
        try {
            return new File((String) engine(context).apply(save ? "save" : "cache", metadata(context, uri)));
        } catch (Exception | LinkageError e) {
            throw new IOException("Không lấy được bản nhạc từ YouTube Music.", e);
        }
    }

    static List<MmOnlineExtractor.OnlineTrack> search(Context context, String query, boolean lists, int limit) {
        return catalog(context, lists ? "lists" : "songs", query, limit);
    }

    static List<MmOnlineExtractor.OnlineTrack> playlist(Context context, String url) {
        Matcher id = LIST.matcher(url);
        if (!id.find()) return Collections.emptyList();
        List<MmOnlineExtractor.OnlineTrack> songs = catalog(context, "playlist", id.group(1), Integer.MAX_VALUE);
        for (MmOnlineExtractor.OnlineTrack song : songs) MmOnlineExtractor.saveMeta(context, song);
        return songs;
    }

    private static List<MmOnlineExtractor.OnlineTrack> catalog(Context context, String command, String query, int limit) {
        try {
            return tracks((String) engine(context).apply(command, query), command, limit);
        } catch (Exception | LinkageError e) {
            if (context != null) MmInit.log(context, "YouTube Music", command + " "
                    + MmInit.unwrap(e).getClass().getSimpleName(), false);
            return Collections.emptyList();
        }
    }

    static List<MmOnlineExtractor.OnlineTrack> tracks(String json, String command, int limit) throws JSONException {
        boolean lists = "lists".equals(command);
        List<MmOnlineExtractor.OnlineTrack> result = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        JSONArray items = new JSONArray(json);
        for (int i = 0; i < items.length() && result.size() < limit; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id");
            if (!id.matches(lists ? "[A-Za-z0-9_-]+" : "[A-Za-z0-9_-]{11}")) continue;
            if (!"playlist".equals(command) && !seen.add(id)) continue;
            String page = "https://music.youtube.com/" + (lists ? "playlist?list=" : "watch?v=") + id;
            result.add(new MmOnlineExtractor.OnlineTrack(lists ? page : MmOnlineExtractor.PREFIX_YT + id,
                    page, item.optString("title"), item.optString("artist"), item.optLong("duration") * 1000L,
                    MmOnlineExtractor.SOURCE_YOUTUBE, item.optString("image"), 0L, lists, item.optLong("count")));
        }
        return result;
    }
}
