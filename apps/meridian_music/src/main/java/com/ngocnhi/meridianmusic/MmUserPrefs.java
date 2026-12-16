package com.ngocnhi.meridianmusic;

import android.content.SharedPreferences;

import java.util.List;

/**
 * Lưu và khôi phục các tùy chọn duyệt nhạc, tìm kiếm và bộ lọc cuối cùng của người dùng
 * (ví dụ: phạm vi tìm kiếm Trực tuyến, danh sách Nghe gần đây, chế độ Thư viện, bộ lọc trực tuyến).
 */
final class MmUserPrefs {

    static final String KEY_BROWSE_TAB = "last_browse_tab";
    static final String KEY_LIB_MODE = "last_lib_mode";
    static final String KEY_LIB_GROUP = "last_lib_group";
    static final String KEY_OPEN_LIST = "last_open_list";
    static final String KEY_LAST_DIR = "last_dir";
    static final String KEY_SEARCH_SCOPE = "last_search_scope";
    static final String KEY_SHUFFLE = "shuffle";
    static final String KEY_REPLAY_GAIN = "replay_gain";
    static final boolean REPLAY_GAIN_DEFAULT = false;

    static final String KEY_ONLINE_TYPE = "online_filter_type";
    static final String KEY_ONLINE_SOURCE = "online_filter_source";
    static final String KEY_ONLINE_DURATION = "online_filter_duration";
    static final String KEY_ONLINE_AGE = "online_filter_age";
    static final String KEY_ONLINE_SORT = "online_filter_sort";

    static final int SCOPE_UNSET = -1;
    static final int SCOPE_LOCAL = 0;
    static final int SCOPE_GLOBAL = 1;
    static final int SCOPE_NETWORK = 2;

    private MmUserPrefs() {}

    static boolean opensEqualizer(String panel) {
        return "eq".equals(panel) || "audio".equals(panel) || "speed_pitch".equals(panel)
                || "bass_treble".equals(panel);
    }

    static boolean replayGainEnabled(SharedPreferences prefs) {
        return prefs != null && prefs.getBoolean(KEY_REPLAY_GAIN, REPLAY_GAIN_DEFAULT);
    }

    /**
     * Khôi phục phạm vi tìm kiếm cuối cùng.
     * Nếu người dùng chọn Trực tuyến (SCOPE_NETWORK) hoặc Toàn bộ thư viện (SCOPE_GLOBAL),
     * luôn giữ nguyên lựa chọn đó ở mọi lần tìm kiếm sau.
     */
    static int resolveSearchScope(int savedScope, boolean hasLocalScope) {
        if (savedScope == SCOPE_NETWORK) return SCOPE_NETWORK;
        if (savedScope == SCOPE_GLOBAL) return SCOPE_GLOBAL;
        if (savedScope == SCOPE_LOCAL) return hasLocalScope ? SCOPE_LOCAL : SCOPE_GLOBAL;
        return hasLocalScope ? SCOPE_LOCAL : SCOPE_GLOBAL;
    }

    /** Chỉ khôi phục 3 thẻ duyệt chính (Thư viện, Thư mục, Danh sách). */
    static int resolveBrowseTab(int savedTab) {
        if (savedTab == MusicActivity.TAB_LIB
                || savedTab == MusicActivity.TAB_FOLDER
                || savedTab == MusicActivity.TAB_LISTS) {
            return savedTab;
        }
        return MusicActivity.TAB_LIB;
    }

    static int sanitizeLibMode(int savedMode, int modeCount) {
        if (savedMode < 0 || savedMode >= modeCount) return 0;
        return savedMode;
    }

    /**
     * Khôi phục danh sách đang mở cuối cùng (Nghe gần đây, Nghe nhiều nhất, hoặc danh sách tự tạo).
     * Trả về null nếu danh sách tự tạo đã bị xóa.
     */
    static String resolveOpenList(String savedList, List<String> userPlaylists) {
        if (savedList == null || savedList.isEmpty()) return null;
        if (MusicActivity.RECENT.equals(savedList) || MusicActivity.MOST.equals(savedList)) {
            return savedList;
        }
        if (userPlaylists != null && userPlaylists.contains(savedList)) {
            return savedList;
        }
        return null;
    }

    /** Kiểm tra tên mới hợp lệ khi đổi tên danh sách phát, tránh ghi đè danh sách đã có. */
    static boolean isValidRenameTarget(String from, String to, List<String> existingNames) {
        if (to == null) return false;
        String trimmed = to.trim();
        if (trimmed.isEmpty()) return false;
        if (trimmed.equals(from)) return false;
        if (MusicActivity.RECENT.equals(trimmed) || MusicActivity.MOST.equals(trimmed) || Mm.FAV.equals(trimmed)) {
            return false;
        }
        return existingNames == null || !existingNames.contains(trimmed);
    }

    static void applyOnlineFilter(
            MmOnlineExtractor.FilterOptions dst,
            int type,
            int source,
            int duration,
            int age,
            int sort
    ) {
        if (dst == null) return;
        dst.type = clampIndex(type, MmOnlineExtractor.TYPE_NAMES.length, MmOnlineExtractor.TYPE_SONG);
        dst.source = clampIndex(source, MmOnlineExtractor.SOURCE_NAMES.length, MmOnlineExtractor.SOURCE_ALL);
        dst.duration = clampIndex(duration, MmOnlineExtractor.DUR_NAMES.length, MmOnlineExtractor.DUR_ALL);
        dst.age = clampIndex(age, MmOnlineExtractor.AGE_NAMES.length, MmOnlineExtractor.AGE_ALL);
        dst.sort = clampIndex(sort, MmOnlineExtractor.SORT_NAMES.length, MmOnlineExtractor.SORT_RELEVANCE);
    }

    private static int clampIndex(int value, int length, int fallback) {
        return value >= 0 && value < length ? value : fallback;
    }

    static int readSearchScope(SharedPreferences prefs) {
        return prefs == null ? SCOPE_UNSET : prefs.getInt(KEY_SEARCH_SCOPE, SCOPE_UNSET);
    }

    static void saveSearchScope(SharedPreferences prefs, int scope) {
        if (prefs == null) return;
        prefs.edit().putInt(KEY_SEARCH_SCOPE, scope).apply();
    }

    static void saveBrowseTab(SharedPreferences prefs, int tab) {
        if (prefs == null) return;
        if (tab == MusicActivity.TAB_LIB
                || tab == MusicActivity.TAB_FOLDER
                || tab == MusicActivity.TAB_LISTS) {
            prefs.edit().putInt(KEY_BROWSE_TAB, tab).apply();
        }
    }

    static void saveLibState(SharedPreferences prefs, int libMode, String libGroup) {
        if (prefs == null) return;
        SharedPreferences.Editor ed = prefs.edit().putInt(KEY_LIB_MODE, libMode);
        if (libGroup == null || libGroup.isEmpty()) ed.remove(KEY_LIB_GROUP);
        else ed.putString(KEY_LIB_GROUP, libGroup);
        ed.apply();
    }

    static void saveOpenList(SharedPreferences prefs, String openList) {
        if (prefs == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        if (openList == null || openList.isEmpty()) ed.remove(KEY_OPEN_LIST);
        else ed.putString(KEY_OPEN_LIST, openList);
        ed.apply();
    }

    static void saveLastDir(SharedPreferences prefs, String dirPath) {
        if (prefs == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        if (dirPath == null || dirPath.isEmpty()) ed.remove(KEY_LAST_DIR);
        else ed.putString(KEY_LAST_DIR, dirPath);
        ed.apply();
    }

    static void loadOnlineFilter(SharedPreferences prefs, MmOnlineExtractor.FilterOptions dst) {
        if (prefs == null || dst == null) return;
        applyOnlineFilter(
                dst,
                prefs.getInt(KEY_ONLINE_TYPE, MmOnlineExtractor.TYPE_SONG),
                prefs.getInt(KEY_ONLINE_SOURCE, MmOnlineExtractor.SOURCE_ALL),
                prefs.getInt(KEY_ONLINE_DURATION, MmOnlineExtractor.DUR_ALL),
                prefs.getInt(KEY_ONLINE_AGE, MmOnlineExtractor.AGE_ALL),
                prefs.getInt(KEY_ONLINE_SORT, MmOnlineExtractor.SORT_RELEVANCE)
        );
    }

    static void saveOnlineFilter(SharedPreferences prefs, MmOnlineExtractor.FilterOptions src) {
        if (prefs == null || src == null) return;
        prefs.edit()
                .putInt(KEY_ONLINE_TYPE, src.type)
                .putInt(KEY_ONLINE_SOURCE, src.source)
                .putInt(KEY_ONLINE_DURATION, src.duration)
                .putInt(KEY_ONLINE_AGE, src.age)
                .putInt(KEY_ONLINE_SORT, src.sort)
                .apply();
    }
}
