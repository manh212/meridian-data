package com.ngocnhi.meridianmusic;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Kiểm thử việc ghi nhớ tùy chọn cuối cùng trong Meridian Music:
 * phạm vi tìm kiếm (Trực tuyến / Thư viện / Cục bộ), danh sách Nghe gần đây,
 * thẻ duyệt, chế độ thư viện, bộ lọc trực tuyến và bảo vệ đổi tên danh sách.
 */
public final class MmUserPrefsTest {

    @Test
    public void onlineSearchScopeIsAlwaysRemembered() {
        assertEquals(MmUserPrefs.SCOPE_NETWORK,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_NETWORK, true));
        assertEquals(MmUserPrefs.SCOPE_NETWORK,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_NETWORK, false));
    }

    @Test
    public void globalAndLocalSearchScopesResolveSafely() {
        assertEquals(MmUserPrefs.SCOPE_GLOBAL,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_GLOBAL, true));
        assertEquals(MmUserPrefs.SCOPE_GLOBAL,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_GLOBAL, false));
        assertEquals(MmUserPrefs.SCOPE_LOCAL,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_LOCAL, true));
        assertEquals(MmUserPrefs.SCOPE_GLOBAL,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_LOCAL, false));
        assertEquals(MmUserPrefs.SCOPE_LOCAL,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_UNSET, true));
        assertEquals(MmUserPrefs.SCOPE_GLOBAL,
                MmUserPrefs.resolveSearchScope(MmUserPrefs.SCOPE_UNSET, false));
    }

    @Test
    public void recentMostAndUserPlaylistsAreRememberedAndValidated() {
        List<String> playlists = Arrays.asList("Yêu thích", "Nhạc buổi sáng");
        assertEquals(MusicActivity.RECENT,
                MmUserPrefs.resolveOpenList(MusicActivity.RECENT, Collections.<String>emptyList()));
        assertEquals(MusicActivity.MOST,
                MmUserPrefs.resolveOpenList(MusicActivity.MOST, Collections.<String>emptyList()));
        assertEquals("Nhạc buổi sáng",
                MmUserPrefs.resolveOpenList("Nhạc buổi sáng", playlists));
        assertNull(MmUserPrefs.resolveOpenList("Danh sách đã xóa", playlists));
        assertNull(MmUserPrefs.resolveOpenList("", playlists));
        assertNull(MmUserPrefs.resolveOpenList(null, playlists));
    }

    @Test
    public void browseTabAndLibModeAreRememberedAndSanitized() {
        assertEquals(MusicActivity.TAB_LIB, MmUserPrefs.resolveBrowseTab(MusicActivity.TAB_LIB));
        assertEquals(MusicActivity.TAB_FOLDER, MmUserPrefs.resolveBrowseTab(MusicActivity.TAB_FOLDER));
        assertEquals(MusicActivity.TAB_LISTS, MmUserPrefs.resolveBrowseTab(MusicActivity.TAB_LISTS));
        // Không bao giờ khởi động thẳng vào màn hình phụ
        assertEquals(MusicActivity.TAB_LIB, MmUserPrefs.resolveBrowseTab(MusicActivity.TAB_NOW));
        assertEquals(MusicActivity.TAB_LIB, MmUserPrefs.resolveBrowseTab(MusicActivity.TAB_SET));
        assertEquals(MusicActivity.TAB_LIB, MmUserPrefs.resolveBrowseTab(MusicActivity.SEARCH));

        assertEquals(3, MmUserPrefs.sanitizeLibMode(3, MusicActivity.LIB_MODES.length));
        assertEquals(0, MmUserPrefs.sanitizeLibMode(-1, MusicActivity.LIB_MODES.length));
        assertEquals(0, MmUserPrefs.sanitizeLibMode(99, MusicActivity.LIB_MODES.length));
    }

    @Test
    public void onlineFilterOptionsAreAppliedAndClamped() {
        MmOnlineExtractor.FilterOptions f = new MmOnlineExtractor.FilterOptions();
        MmUserPrefs.applyOnlineFilter(
                f,
                MmOnlineExtractor.TYPE_PLAYLIST,
                MmOnlineExtractor.SOURCE_SOUNDCLOUD,
                MmOnlineExtractor.DUR_LONG,
                MmOnlineExtractor.AGE_RECENT,
                MmOnlineExtractor.SORT_NEWEST
        );
        assertEquals(MmOnlineExtractor.TYPE_PLAYLIST, f.type);
        assertEquals(MmOnlineExtractor.SOURCE_SOUNDCLOUD, f.source);
        assertEquals(MmOnlineExtractor.DUR_LONG, f.duration);
        assertEquals(MmOnlineExtractor.AGE_RECENT, f.age);
        assertEquals(MmOnlineExtractor.SORT_NEWEST, f.sort);

        // Giá trị ngoài biên phải quay về mặc định an toàn
        MmUserPrefs.applyOnlineFilter(f, -5, 99, -1, 100, 42);
        assertEquals(MmOnlineExtractor.TYPE_SONG, f.type);
        assertEquals(MmOnlineExtractor.SOURCE_ALL, f.source);
        assertEquals(MmOnlineExtractor.DUR_ALL, f.duration);
        assertEquals(MmOnlineExtractor.AGE_ALL, f.age);
        assertEquals(MmOnlineExtractor.SORT_RELEVANCE, f.sort);
    }

    @Test
    public void playlistRenameRejectsDuplicatesAndReservedNames() {
        List<String> existing = Arrays.asList(Mm.FAV, "Nhạc trẻ", "Nhạc thiền");
        assertTrue(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", "Nhạc nhẹ", existing));
        assertFalse(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", "Nhạc thiền", existing));
        assertFalse(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", "Nhạc trẻ", existing));
        assertFalse(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", Mm.FAV, existing));
        assertFalse(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", MusicActivity.RECENT, existing));
        assertFalse(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", MusicActivity.MOST, existing));
        assertFalse(MmUserPrefs.isValidRenameTarget("Nhạc trẻ", "   ", existing));
    }
}
