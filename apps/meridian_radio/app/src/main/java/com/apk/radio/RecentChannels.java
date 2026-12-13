package com.apk.radio;

import android.content.Context;
import android.content.SharedPreferences;
import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.ExcludedRadioChannels;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lưu lịch sử tối đa 10 kênh nghe gần đây nhất trong RadioAppPrefs
 * để người dùng quay lại nhanh mà không cần đánh dấu yêu thích hay tìm lại.
 */
final class RecentChannels {
    private static final String KEY = "recent_channels_v1";
    private static final int MAX_ITEMS = 10;

    private RecentChannels() {}

    static synchronized void record(Context context, ChannelCatalog.Channel channel) {
        if (context == null || channel == null || channel.key == null || ExcludedRadioChannels.contains(channel)) return;
        if (channel.key.startsWith(RadioSession.REPLAY) || channel.key.startsWith("football:")) return;
        if (channel.sources == null || channel.sources.isEmpty()) return;
        List<ChannelCatalog.Channel> list = load(context);
        List<ChannelCatalog.Channel> next = new ArrayList<>();
        next.add(channel);
        for (ChannelCatalog.Channel item : list) {
            if (!channel.key.equals(item.key)) {
                next.add(item);
                if (next.size() >= MAX_ITEMS) break;
            }
        }
        save(context, next);
    }

    static synchronized List<ChannelCatalog.Channel> load(Context context) {
        List<ChannelCatalog.Channel> out = new ArrayList<>();
        if (context == null) return out;
        SharedPreferences prefs = context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                ChannelCatalog.Channel ch = fromJson(o);
                if (ch != null && out.stream().noneMatch(existing -> existing.key.equals(ch.key))) out.add(ch);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    static synchronized void clear(Context context) {
        if (context == null) return;
        context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY).apply();
    }

    static JSONObject toJson(ChannelCatalog.Channel c) {
        try {
            return RecordPlans.toJson(c);
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    static ChannelCatalog.Channel fromJson(JSONObject o) {
        if (o == null) return null;
        try {
            ChannelCatalog.Channel c = RecordPlans.fromJson(o);
            if (c.key == null || c.key.isEmpty() || c.sources == null || c.sources.isEmpty() || ExcludedRadioChannels.contains(c)) return null;
            return c;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void save(Context context, List<ChannelCatalog.Channel> list) {
        JSONArray arr = new JSONArray();
        for (ChannelCatalog.Channel c : list) arr.put(toJson(c));
        context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, arr.toString()).apply();
    }
}
