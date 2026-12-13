package com.apk.radio;

import android.content.Context;
import android.content.SharedPreferences;

import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.ExcludedRadioChannels;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Kênh yêu thích, đồng bộ nguồn tự động khi làm mới danh sách và dùng cho lệnh nhanh Meridian. */
final class Favorites {
    private static final String KEY = "favorites";
    static final String ACTION_PLAY = "com.apk.radio.PLAY_FAVORITE";
    static final String EXTRA_KEY = "channel_key";

    private Favorites() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE);
    }

    static List<ChannelCatalog.Channel> load(Context c) {
        List<ChannelCatalog.Channel> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                ChannelCatalog.Channel ch = RecordPlans.fromJson(arr.getJSONObject(i));
                if (!ExcludedRadioChannels.contains(ch) && !ch.sources.isEmpty() && out.stream().noneMatch(existing -> existing.key.equals(ch.key))) out.add(ch);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void save(Context c, List<ChannelCatalog.Channel> list) {
        JSONArray arr = new JSONArray();
        for (ChannelCatalog.Channel ch : list) {
            try { arr.put(RecordPlans.toJson(ch)); } catch (Exception ignored) {}
        }
        prefs(c).edit().putString(KEY, arr.toString()).apply();
    }

    static boolean contains(Context c, String key) {
        for (ChannelCatalog.Channel ch : load(c)) if (ch.key.equals(key)) return true;
        return false;
    }

    static ChannelCatalog.Channel find(Context c, String key) {
        for (ChannelCatalog.Channel ch : load(c)) if (ch.key.equals(key)) return ch;
        return null;
    }

    /** Thêm hoặc bỏ kênh khỏi danh sách yêu thích; trả về true nếu kênh vừa được thêm. */
    static boolean toggle(Context c, ChannelCatalog.Channel channel) {
        if (ExcludedRadioChannels.contains(channel)) return false;
        List<ChannelCatalog.Channel> list = load(c);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key.equals(channel.key)) {
                list.remove(i);
                save(c, list);
                return false;
            }
        }
        list.add(channel);
        save(c, list);
        return true;
    }

    /** Cập nhật lại danh sách nguồn của các kênh yêu thích theo bảng kênh mới nhất. */
    static void refresh(Context c, List<ChannelCatalog.Channel> current) {
        List<ChannelCatalog.Channel> list = load(c);
        boolean changed = false;
        for (int i = 0; i < list.size(); i++) {
            for (ChannelCatalog.Channel now : current) {
                if (!now.key.equals(list.get(i).key) || now.sources.isEmpty()) continue;
                try {
                    if (!RecordPlans.toJson(now).toString().equals(RecordPlans.toJson(list.get(i)).toString())) {
                        list.set(i, now);
                        changed = true;
                    }
                } catch (Exception ignored) {}
                break;
            }
        }
        if (changed) save(c, list);
    }

    /** Không ghi đè lối tắt trên biểu tượng ứng dụng chính Meridian; dùng lệnh nhanh Meridian thay thế. */
    static void updateShortcuts(Context c, List<ChannelCatalog.Channel> list) {
        // No-op inside Meridian host
    }
}
