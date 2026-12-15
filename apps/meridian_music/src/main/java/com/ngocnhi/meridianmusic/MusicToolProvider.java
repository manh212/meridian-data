package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Cung cấp bộ 21 công cụ đầy đủ của Meridian Music cho Trợ lý Meridian.
 */
public final class MusicToolProvider implements PluginToolProvider {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public MusicToolProvider() {}

    @Override
    public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        try {
            tools.put(PluginToolProvider.tool(
                    "music_open",
                    "Meridian Music: Mở trình phát nhạc (tùy chọn tab: now|folder|library|lists|settings)",
                    "tab?:string (now|folder|library|lists|settings); path?:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_play_pause",
                    "Meridian Music: Phát hoặc tạm dừng nhạc",
                    "action?:string (toggle|play|pause)",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_next",
                    "Meridian Music: Chuyển sang bài hát tiếp theo",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_previous",
                    "Meridian Music: Quay lại bài hát trước",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_stop",
                    "Meridian Music: Dừng phát nhạc",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_now_playing",
                    "Meridian Music: Đọc thông tin bài hát đang phát, tốc độ và hẹn giờ tắt",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_play_query",
                    "Meridian Music: Tìm và phát bài hát theo tên bài hoặc nghệ sĩ trong thư viện",
                    "query:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_sleep_timer",
                    "Meridian Music: Hẹn giờ tắt nhạc theo số phút (0 để hủy), theo số bài (tracks), hoặc khi hết thư mục (end_of_folder)",
                    "minutes?:integer; tracks?:integer; end_of_folder?:boolean",
                    false));
            tools.put(PluginToolProvider.tool(
                    "music_add_bookmark",
                    "Meridian Music: Đánh dấu vị trí hiện tại trong bài đang phát",
                    "title?:string",
                    false));
            tools.put(PluginToolProvider.tool(
                    "music_list_bookmarks",
                    "Meridian Music: Đọc danh sách dấu trang của bài đang phát",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_seek",
                    "Meridian Music: Tua nhạc tương đối (+ hoặc - giây) hoặc đến mốc giây cụ thể",
                    "seconds:integer; mode?:string (relative|absolute)",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_set_speed",
                    "Meridian Music: Đặt tốc độ phát nhạc (từ 0.5 đến 3.0, ví dụ 1.0 là bình thường, 1.5 là nhanh hơn)",
                    "speed:number",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_jump_bookmark",
                    "Meridian Music: Nhảy đến dấu trang tiếp theo, trước đó, hoặc theo tên dấu trang",
                    "direction?:string (next|prev); query?:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_delete_bookmark",
                    "Meridian Music: Xóa một dấu trang theo tên trên bài đang phát",
                    "query:string",
                    false));
            tools.put(PluginToolProvider.tool(
                    "music_play_folder",
                    "Meridian Music: Tìm và phát tất cả bài hát trong một thư mục theo tên thư mục",
                    "folder:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_play_playlist",
                    "Meridian Music: Mở và phát một danh sách phát tự tạo theo tên",
                    "playlist:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_play_favorites",
                    "Meridian Music: Phát danh sách bài hát Yêu thích",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_set_playback_mode",
                    "Meridian Music: Bật/tắt phát ngẫu nhiên (shuffle) hoặc đổi chế độ lặp (off|one|all|folder)",
                    "shuffle?:boolean; repeat?:string (off|one|all|folder)",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_resume_last",
                    "Meridian Music: Phát tiếp bài hát nghe gần đây nhất",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_set_pitch",
                    "Meridian Music: Chỉnh cao độ (Pitch) độc lập với tốc độ phát (từ 0.5 đến 2.0, 1.0 là bình thường)",
                    "pitch:number",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_search_online",
                    "Meridian Music: Tìm kiếm và phát nhạc trực tuyến trên YouTube hoặc SoundCloud",
                    "query:string; source?:string (all|youtube|soundcloud); auto_play?:boolean",
                    true));
            tools.put(PluginToolProvider.tool(
                    "music_set_soundstage",
                    "Meridian Music: Bật/tắt hoặc cấu hình Phòng âm thanh 3D, Sân khấu Đa lớp 3D, loa kiểm âm BRIR, quỹ đạo và Bù tai nghe AutoEQ",
                    "enabled?:boolean; mode?:string (full|multi); posture?:string (normal|left|right|back); room?:string (off|studio|living|concert); brir?:string (none|wdr|binaural|ku100|fabian); hiss?:string (off|auto|strong); headphone_eq?:string (off|studio|harman|bass|voice|treble|pop|classical); trajectory?:integer (0..9); stereo_mode?:string (mid_side|shared|dual)",
                    true));
        } catch (Throwable ignored) {}
        return tools.toString();
    }

    @Override
    public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        if (!ReaderAccess.enabled(context)) {
            completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null));
            return;
        }
        WORKER.execute(() -> {
            if (!ReaderAccess.enabled(context)) {
                completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null));
                return;
            }
            try {
                JSONObject args = arguments == null || arguments.trim().isEmpty()
                        ? new JSONObject()
                        : new JSONObject(arguments);
                switch (tool) {
                    case "music_open":
                        completion.accept(handleOpen(context, args));
                        break;
                    case "music_play_pause":
                        completion.accept(handlePlayPause(context, args));
                        break;
                    case "music_next":
                        completion.accept(handleNext(context));
                        break;
                    case "music_previous":
                        completion.accept(handlePrev(context));
                        break;
                    case "music_stop":
                        completion.accept(handleStop(context));
                        break;
                    case "music_now_playing":
                        completion.accept(handleNowPlaying());
                        break;
                    case "music_play_query":
                        completion.accept(handlePlayQuery(context, args));
                        break;
                    case "music_sleep_timer":
                        completion.accept(handleSleepTimer(args));
                        break;
                    case "music_add_bookmark":
                        completion.accept(handleAddBookmark(context, args));
                        break;
                    case "music_list_bookmarks":
                        completion.accept(handleListBookmarks(context));
                        break;
                    case "music_seek":
                        completion.accept(handleSeek(args));
                        break;
                    case "music_set_speed":
                        completion.accept(handleSetSpeed(args));
                        break;
                    case "music_jump_bookmark":
                        completion.accept(handleJumpBookmark(context, args));
                        break;
                    case "music_delete_bookmark":
                        completion.accept(handleDeleteBookmark(context, args));
                        break;
                    case "music_play_folder":
                        completion.accept(handlePlayFolder(context, args));
                        break;
                    case "music_play_playlist":
                        completion.accept(handlePlayPlaylist(context, args));
                        break;
                    case "music_play_favorites":
                        completion.accept(handlePlayFavorites(context));
                        break;
                    case "music_set_playback_mode":
                        completion.accept(handleSetPlaybackMode(args));
                        break;
                    case "music_resume_last":
                        completion.accept(handleResumeLast(context));
                        break;
                    case "music_set_pitch":
                        completion.accept(handleSetPitch(args));
                        break;
                    case "music_set_soundstage":
                        completion.accept(handleSetSoundstage(args));
                        break;
                    case "music_search_online":
                        completion.accept(handleSearchOnline(context, args));
                        break;
                    default:
                        completion.accept(PluginToolProvider.result("error", "Không hỗ trợ công cụ: " + tool, null));
                }
            } catch (Throwable t) {
                completion.accept(PluginToolProvider.result("error",
                        "Chưa thực hiện được lệnh Meridian Music. Hãy thử lại.", null));
            }
        });
    }

    private static String handleOpen(Context context, JSONObject args) {
        Bundle extras = new Bundle();
        String tab = args.optString("tab", "").trim().toLowerCase(Locale.ROOT);
        if (!tab.isEmpty()) extras.putString(MusicHost.EXTRA_TAB, tab);
        String path = args.optString("path", "").trim();
        if (!path.isEmpty()) extras.putString(MusicHost.EXTRA_OPEN_PATH, path);
        boolean ok = PluginHostBridge.launchProxyActivity(
                context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        return ok
                ? PluginToolProvider.result("success", "Đã mở Meridian Music.", null)
                : PluginToolProvider.result("error", "Chưa mở được Meridian Music.", null);
    }

    private static String handlePlayPause(Context context, JSONObject args) {
        String action = args.optString("action", "toggle").trim().toLowerCase(Locale.ROOT);
        MusicService m = MusicService.inst;
        if (m == null) {
            if ("pause".equals(action)) {
                return PluginToolProvider.result("success", "Hiện chưa có bài nhạc nào đang phát.", null);
            }
            MusicService.sendAction(context, MusicService.ACT_TOGGLE);
            return PluginToolProvider.result("success", "Đã gửi lệnh phát nhạc.", null);
        }
        if ("play".equals(action)) {
            MAIN.post(() -> { if (!m.playbackRequested()) m.start(true); });
            return PluginToolProvider.result("success", "Đã tiếp tục phát nhạc.", null);
        }
        if ("pause".equals(action)) {
            MAIN.post(m::pause);
            return PluginToolProvider.result("success", "Đã tạm dừng nhạc.", null);
        }
        boolean wasPlaying = m.playbackRequested();
        MAIN.post(m::toggle);
        return PluginToolProvider.result("success", wasPlaying ? "Đã tạm dừng nhạc." : "Đã tiếp tục phát nhạc.", null);
    }

    private static String handleNext(Context context) {
        MusicService m = MusicService.inst;
        if (m == null) {
            MusicService.sendAction(context, MusicService.ACT_NEXT);
            return PluginToolProvider.result("success", "Đã chuyển bài tiếp theo.", null);
        }
        MAIN.post(() -> m.next(false));
        return PluginToolProvider.result("success", "Đã chuyển sang bài tiếp theo.", null);
    }

    private static String handlePrev(Context context) {
        MusicService m = MusicService.inst;
        if (m == null) {
            MusicService.sendAction(context, MusicService.ACT_PREV);
            return PluginToolProvider.result("success", "Đã quay lại bài trước.", null);
        }
        MAIN.post(m::prev);
        return PluginToolProvider.result("success", "Đã quay lại bài trước.", null);
    }

    private static String handleStop(Context context) {
        MusicService.sendAction(context, MusicService.ACT_STOP);
        return PluginToolProvider.result("success", "Đã dừng phát nhạc.", null);
    }

    private static String handleNowPlaying() throws Exception {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) {
            return PluginToolProvider.result("success", "Hiện chưa có bài hát nào đang phát trong Meridian Music.", null);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(m.playing ? "Đang phát: " : "Đang tạm dừng: ");
        sb.append(m.title != null && !m.title.isEmpty() ? m.title : Mm.nameOf(m.current()));
        if (m.artist != null && !m.artist.isEmpty()) sb.append(" - ").append(m.artist);
        sb.append(". Vị trí ").append(Mm.spoken(m.position()));
        long dur = m.duration();
        if (dur > 0) sb.append(" trên ").append(Mm.spoken(dur));
        sb.append(".");
        if (Math.abs(m.speed - 1f) > 0.01f) {
            sb.append(" Tốc độ ").append(m.speed).append("x.");
        }
        if (Math.abs(m.pitch - 1f) > 0.01f) {
            sb.append(" Cao độ ").append(String.format(Locale.US, "%.2fx.", m.pitch));
        }
        if (m.sleepAt > System.currentTimeMillis()) {
            long mins = Math.max(1, (m.sleepAt - System.currentTimeMillis() + 59999) / 60000);
            sb.append(" Hẹn tắt sau ").append(mins).append(" phút.");
        } else if (m.sleepTracksLeft > 0) {
            sb.append(" Sẽ tắt sau ").append(m.sleepTracksLeft).append(" bài nữa.");
        } else if (m.sleepEndOfTrack) {
            sb.append(" Sẽ tắt khi hết bài này.");
        } else if (m.sleepEndOfFolder) {
            sb.append(" Sẽ tắt khi hết thư mục.");
        }
        JSONObject data = new JSONObject()
                .put("playing", m.playing)
                .put("title", m.title)
                .put("artist", m.artist)
                .put("path", m.current())
                .put("position_ms", m.position())
                .put("duration_ms", dur)
                .put("speed", m.speed)
                .put("pitch", m.pitch);
        return PluginToolProvider.result("success", sb.toString(), data);
    }

    private static String handlePlayQuery(Context context, JSONObject args) throws Exception {
        String query = args.optString("query", "").trim();
        if (query.isEmpty()) {
            return PluginToolProvider.result("error", "Thiếu tên bài hát hoặc nghệ sĩ cần tìm.", null);
        }
        List<Mm.Track> lib = Mm.library();
        if (lib.isEmpty()) {
            Mm.scan(context);
            lib = Mm.library();
        }
        String needle = Mm.fold(query);
        ArrayList<String> matched = new ArrayList<>();
        String firstTitle = "";
        for (Mm.Track t : lib) {
            String hay = Mm.fold(t.title + " " + t.artist + " " + t.album + " " + Mm.nameOf(t.path));
            if (hay.contains(needle)) {
                if (firstTitle.isEmpty()) firstTitle = t.title;
                matched.add(t.path);
            }
        }
        if (matched.isEmpty()) {
            return PluginToolProvider.result("error", "Không tìm thấy bài hát nào khớp với \"" + query + "\".", null);
        }
        Bundle extras = new Bundle();
        if (matched.size() == 1) {
            extras.putString(MusicHost.EXTRA_OPEN_PATH, matched.get(0));
        } else {
            extras.putStringArrayList(MusicHost.EXTRA_OPEN_PATHS, matched);
            extras.putString(MusicHost.EXTRA_OPEN_TITLE, "Tìm: " + query);
        }
        extras.putString(MusicHost.EXTRA_TAB, "now");
        PluginHostBridge.launchProxyActivity(
                context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        JSONObject data = new JSONObject()
                .put("matched_count", matched.size())
                .put("title", firstTitle)
                .put("path", matched.get(0));
        return PluginToolProvider.result("success", "Đang mở bài " + firstTitle + " trong Meridian Music.", data);
    }

    private static String handleSleepTimer(JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null) {
            return PluginToolProvider.result("error", "Meridian Music chưa chạy nên chưa đặt được hẹn giờ tắt.", null);
        }
        if (args.optBoolean("end_of_folder", false)) {
            MAIN.post(m::sleepAfterFolder);
            return PluginToolProvider.result("success", "Đã hẹn dừng nhạc khi hết thư mục hiện tại.", null);
        }
        int tracks = args.optInt("tracks", 0);
        if (tracks > 0) {
            if (tracks == 1) {
                MAIN.post(m::sleepAfterTrack);
                return PluginToolProvider.result("success", "Đã hẹn dừng nhạc khi hết bài này.", null);
            }
            MAIN.post(() -> m.sleepAfterTracks(tracks));
            return PluginToolProvider.result("success", "Đã hẹn dừng nhạc sau " + tracks + " bài nữa.", null);
        }
        int minutes = args.optInt("minutes", 0);
        if (minutes <= 0) {
            MAIN.post(() -> m.sleepIn(0));
            return PluginToolProvider.result("success", "Đã hủy hẹn giờ tắt nhạc.", null);
        }
        MAIN.post(() -> m.sleepIn(minutes));
        return PluginToolProvider.result("success", "Đã hẹn tắt nhạc sau " + minutes + " phút.", null);
    }

    private static String handleAddBookmark(Context context, JSONObject args) throws Exception {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) {
            return PluginToolProvider.result("error", "Hiện chưa có bài hát nào đang phát để đánh dấu.", null);
        }
        String cur = m.current();
        long pos = m.position();
        String title = args.optString("title", "").trim();
        if (title.isEmpty()) title = "Dấu trang " + Mm.clock(pos);
        boolean ok = MmMarks.save(Mm.prefs(context), cur, null, pos, title);
        if (!ok) {
            return PluginToolProvider.result("error", "Đã đạt tối đa " + MmMarks.LIMIT + " dấu trang cho bài này.", null);
        }
        JSONObject data = new JSONObject()
                .put("title", title)
                .put("position_ms", pos)
                .put("path", cur);
        return PluginToolProvider.result("success", "Đã đánh dấu \"" + title + "\" tại " + Mm.spoken(pos) + ".", data);
    }

    private static String handleListBookmarks(Context context) throws Exception {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) {
            return PluginToolProvider.result("success", "Hiện chưa có bài hát nào đang phát.", null);
        }
        List<MmMarks.Mark> marks = MmMarks.list(Mm.prefs(context), m.current());
        if (marks.isEmpty()) {
            return PluginToolProvider.result("success", "Bài đang phát chưa có dấu trang nào.", null);
        }
        StringBuilder sb = new StringBuilder("Có " + marks.size() + " dấu trang: ");
        JSONArray arr = new JSONArray();
        for (int i = 0; i < marks.size(); i++) {
            MmMarks.Mark mk = marks.get(i);
            if (i > 0) sb.append("; ");
            sb.append(Mm.clock(mk.positionMs)).append(" ").append(mk.title);
            arr.put(new JSONObject().put("title", mk.title).put("position_ms", mk.positionMs));
        }
        return PluginToolProvider.result("success", sb.toString() + ".", new JSONObject().put("bookmarks", arr));
    }

    private static String handleSeek(JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) {
            return PluginToolProvider.result("error", "Hiện chưa có bài hát nào đang phát để tua.", null);
        }
        int seconds = args.optInt("seconds", 10);
        String mode = args.optString("mode", "relative").trim().toLowerCase(Locale.ROOT);
        if ("absolute".equals(mode)) {
            long target = Math.max(0L, seconds * 1000L);
            MAIN.post(() -> m.seekTo(target));
            return PluginToolProvider.result("success", "Đã tua đến " + Mm.spoken(target) + ".", null);
        }
        long delta = seconds * 1000L;
        MAIN.post(() -> m.seekBy(delta));
        return PluginToolProvider.result("success",
                (seconds >= 0 ? "Đã tua tới " : "Đã tua lùi ") + Math.abs(seconds) + " giây.", null);
    }

    private static String handleSetSpeed(JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null) {
            return PluginToolProvider.result("error", "Meridian Music chưa chạy.", null);
        }
        float spd = (float) args.optDouble("speed", 1.0);
        if (spd < 0.5f) spd = 0.5f;
        if (spd > 3.0f) spd = 3.0f;
        final float clamped = Math.round(spd * 10f) / 10f;
        MAIN.post(() -> m.setSpeed(clamped));
        return PluginToolProvider.result("success", "Đã đặt tốc độ phát " + clamped + "x.", null);
    }

    private static String handleJumpBookmark(Context context, JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) {
            return PluginToolProvider.result("error", "Hiện chưa có bài hát nào đang phát.", null);
        }
        String query = args.optString("query", "").trim();
        if (!query.isEmpty()) {
            String needle = Mm.fold(query);
            List<MmMarks.Mark> marks = MmMarks.list(Mm.prefs(context), m.current());
            for (MmMarks.Mark mk : marks) {
                if (Mm.fold(mk.title).contains(needle)) {
                    final long target = mk.positionMs;
                    MAIN.post(() -> m.seekTo(target));
                    return PluginToolProvider.result("success",
                            "Đã chuyển tới dấu trang \"" + mk.title + "\" tại " + Mm.spoken(target) + ".", null);
                }
            }
            return PluginToolProvider.result("error", "Không tìm thấy dấu trang khớp với \"" + query + "\".", null);
        }
        String dir = args.optString("direction", "next").trim().toLowerCase(Locale.ROOT);
        int step = "prev".equals(dir) || "previous".equals(dir) ? -1 : 1;
        MAIN.post(() -> m.jumpBookmark(step));
        return PluginToolProvider.result("success",
                step > 0 ? "Đã nhảy tới dấu trang tiếp theo." : "Đã nhảy về dấu trang trước.", null);
    }

    private static String handleDeleteBookmark(Context context, JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) {
            return PluginToolProvider.result("error", "Hiện chưa có bài hát nào đang phát.", null);
        }
        String query = args.optString("query", "").trim();
        if (query.isEmpty()) {
            return PluginToolProvider.result("error", "Thiếu tên dấu trang cần xóa.", null);
        }
        String needle = Mm.fold(query);
        List<MmMarks.Mark> marks = MmMarks.list(Mm.prefs(context), m.current());
        for (MmMarks.Mark mk : marks) {
            if (Mm.fold(mk.title).contains(needle)) {
                MmMarks.remove(Mm.prefs(context), m.current(), mk);
                return PluginToolProvider.result("success", "Đã xóa dấu trang \"" + mk.title + "\".", null);
            }
        }
        return PluginToolProvider.result("error", "Không tìm thấy dấu trang khớp với \"" + query + "\".", null);
    }

    private static String handlePlayFolder(Context context, JSONObject args) {
        String folder = args.optString("folder", "").trim();
        if (folder.isEmpty()) {
            return PluginToolProvider.result("error", "Thiếu tên thư mục nhạc cần phát.", null);
        }
        List<Mm.Track> lib = Mm.library();
        if (lib.isEmpty()) {
            Mm.scan(context);
            lib = Mm.library();
        }
        String needle = Mm.fold(folder);
        ArrayList<String> tracks = new ArrayList<>();
        String matchedName = folder;
        for (Mm.Track t : lib) {
            File parent = new File(t.path).getParentFile();
            if (parent != null && Mm.fold(parent.getName()).contains(needle)) {
                matchedName = parent.getName();
                tracks.add(t.path);
            }
        }
        if (tracks.isEmpty()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục nhạc khớp với \"" + folder + "\".", null);
        }
        Bundle extras = new Bundle();
        extras.putStringArrayList(MusicHost.EXTRA_OPEN_PATHS, tracks);
        extras.putString(MusicHost.EXTRA_OPEN_TITLE, matchedName);
        extras.putString(MusicHost.EXTRA_TAB, "now");
        PluginHostBridge.launchProxyActivity(
                context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        return PluginToolProvider.result("success",
                "Đang phát thư mục " + matchedName + " gồm " + tracks.size() + " bài.", null);
    }

    private static String handlePlayPlaylist(Context context, JSONObject args) {
        String name = args.optString("playlist", "").trim();
        if (name.isEmpty()) {
            return PluginToolProvider.result("error", "Thiếu tên danh sách phát.", null);
        }
        String needle = Mm.fold(name);
        String found = null;
        for (String pl : Mm.playlistNames(context)) {
            if (Mm.fold(pl).contains(needle)) {
                found = pl;
                break;
            }
        }
        if (found == null) {
            return PluginToolProvider.result("error", "Không tìm thấy danh sách phát \"" + name + "\".", null);
        }
        ArrayList<String> tracks = new ArrayList<>(Mm.existing(Mm.playlist(context, found)));
        if (tracks.isEmpty()) {
            return PluginToolProvider.result("error", "Danh sách phát \"" + found + "\" hiện đang trống.", null);
        }
        Bundle extras = new Bundle();
        extras.putStringArrayList(MusicHost.EXTRA_OPEN_PATHS, tracks);
        extras.putString(MusicHost.EXTRA_OPEN_TITLE, found);
        extras.putString(MusicHost.EXTRA_TAB, "now");
        PluginHostBridge.launchProxyActivity(
                context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        return PluginToolProvider.result("success",
                "Đang phát danh sách " + found + " gồm " + tracks.size() + " bài.", null);
    }

    private static String handlePlayFavorites(Context context) {
        ArrayList<String> tracks = new ArrayList<>(Mm.existing(Mm.playlist(context, Mm.FAV)));
        if (tracks.isEmpty()) {
            return PluginToolProvider.result("error", "Danh sách Yêu thích hiện đang trống.", null);
        }
        Bundle extras = new Bundle();
        extras.putStringArrayList(MusicHost.EXTRA_OPEN_PATHS, tracks);
        extras.putString(MusicHost.EXTRA_OPEN_TITLE, Mm.FAV);
        extras.putString(MusicHost.EXTRA_TAB, "now");
        PluginHostBridge.launchProxyActivity(
                context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        return PluginToolProvider.result("success",
                "Đang phát danh sách Yêu thích gồm " + tracks.size() + " bài.", null);
    }

    private static String handleSetPlaybackMode(JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null) {
            return PluginToolProvider.result("error", "Meridian Music chưa chạy.", null);
        }
        List<String> notes = new ArrayList<>();
        if (args.has("shuffle")) {
            final boolean sh = args.optBoolean("shuffle", false);
            MAIN.post(() -> { m.setShuffle(sh); });
            notes.add(sh ? "đã bật phát ngẫu nhiên" : "đã tắt phát ngẫu nhiên");
        }
        if (args.has("repeat")) {
            String r = args.optString("repeat", "off").trim().toLowerCase(Locale.ROOT);
            final int mode = "one".equals(r) ? 1 : "all".equals(r) ? 2 : "folder".equals(r) ? 3 : 0;
            MAIN.post(() -> m.setRepeat(mode));
            String[] names = {"tắt lặp", "lặp một bài", "lặp tất cả", "lặp thư mục"};
            notes.add("chế độ " + names[mode]);
        }
        if (notes.isEmpty()) {
            return PluginToolProvider.result("error", "Cần chỉ rõ chế độ phát ngẫu nhiên hoặc lặp lại.", null);
        }
        return PluginToolProvider.result("success", "Đã cập nhật: " + String.join(", ", notes) + ".", null);
    }

    private static String handleResumeLast(Context context) {
        List<String> rec = Mm.existing(Mm.recent(context));
        if (rec.isEmpty()) {
            return PluginToolProvider.result("error", "Chưa có bài hát nghe gần đây nào.", null);
        }
        Bundle extras = new Bundle();
        extras.putString(MusicHost.EXTRA_OPEN_PATH, rec.get(0));
        extras.putString(MusicHost.EXTRA_TAB, "now");
        PluginHostBridge.launchProxyActivity(
                context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        return PluginToolProvider.result("success", "Đang phát tiếp bài " + Mm.title(rec.get(0)) + ".", null);
    }

    private static String handleSetPitch(JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null) {
            return PluginToolProvider.result("error", "Meridian Music chưa hoạt động.", null);
        }
        if (!args.has("pitch")) {
            return PluginToolProvider.result("error", "Thiếu giá trị cao độ (pitch từ 0.5 đến 2.0).", null);
        }
        final float p = Math.max(0.5f, Math.min(2.0f, (float) args.optDouble("pitch", 1.0)));
        MAIN.post(() -> m.setPitch(p));
        return PluginToolProvider.result("success",
                String.format(Locale.US, "Đã đặt cao độ nhạc %.2fx.", p), null);
    }

    private static String handleSetSoundstage(JSONObject args) {
        MusicService m = MusicService.inst;
        if (m == null) {
            return PluginToolProvider.result("error", "Meridian Music chưa hoạt động.", null);
        }
        final MmSpatialConfig cfg = m.spatialConfig.copy();
        List<String> changes = new ArrayList<>();
        if (args.has("enabled")) {
            cfg.enabled = args.optBoolean("enabled", false);
            changes.add(cfg.enabled ? "đã bật phòng âm thanh 3D" : "đã tắt phòng âm thanh 3D");
        }
        if (args.has("mode")) {
            String mode = args.optString("mode", "").trim().toLowerCase(Locale.ROOT);
            if ("multi".equals(mode) || "multilayer".equals(mode)) {
                cfg.mode = MmSpatialConfig.MODE_MULTI_LAYER;
                cfg.enabled = true;
                changes.add("chế độ sân khấu đa lớp 3D");
            } else if ("full".equals(mode) || "single".equals(mode)) {
                cfg.mode = MmSpatialConfig.MODE_FULL_MIX;
                changes.add("chế độ phòng âm thanh 3D toàn bài");
            }
        }
        if (args.has("room")) {
            String room = args.optString("room", "").trim().toLowerCase(Locale.ROOT);
            switch (room) {
                case "off": cfg.roomPreset = MmSpatialConfig.ROOM_OFF; break;
                case "studio": cfg.roomPreset = MmSpatialConfig.ROOM_STUDIO; cfg.enabled = true; break;
                case "living": cfg.roomPreset = MmSpatialConfig.ROOM_LIVING; cfg.enabled = true; break;
                case "concert": cfg.roomPreset = MmSpatialConfig.ROOM_CONCERT; cfg.enabled = true; break;
                default: break;
            }
            changes.add("phòng " + MmSpatialConfig.ROOM_NAMES[cfg.roomPreset]);
        }
        if (args.has("brir")) {
            String brir = args.optString("brir", "").trim().toLowerCase(Locale.ROOT);
            switch (brir) {
                case "none":
                case "off": cfg.brirPreset = MmSpatialConfig.BRIR_NONE; break;
                case "wdr": cfg.brirPreset = MmSpatialConfig.BRIR_WDR; cfg.enabled = true; break;
                case "binaural": cfg.brirPreset = MmSpatialConfig.BRIR_BINAURAL; cfg.enabled = true; break;
                case "ku100": cfg.brirPreset = MmSpatialConfig.BRIR_KU100; cfg.enabled = true; break;
                case "fabian": cfg.brirPreset = MmSpatialConfig.BRIR_FABIAN; cfg.enabled = true; break;
                default: break;
            }
            changes.add("BRIR " + MmSpatialConfig.BRIR_NAMES[cfg.brirPreset]);
        }
        if (args.has("headphone_eq")) {
            String eq = args.optString("headphone_eq", "").trim().toLowerCase(Locale.ROOT);
            switch (eq) {
                case "off": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_OFF; break;
                case "studio": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_STUDIO_NEUTRAL; break;
                case "harman": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_HARMAN_BALANCED; break;
                case "bass": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_BASS_BOOST; break;
                case "voice": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_VOICE_AUDIOBOOK; break;
                case "treble": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_TREBLE_CLEAR; break;
                case "pop": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_POP; break;
                case "classical": cfg.headphoneEqPreset = MmHeadphoneEq.PRESET_CLASSICAL; break;
                default: break;
            }
            changes.add("bù tai nghe " + MmHeadphoneEq.PRESET_NAMES[cfg.headphoneEqPreset]);
        }
        if (args.has("posture")) {
            String po = args.optString("posture", "").trim().toLowerCase(Locale.ROOT);
            if ("left".equals(po)) { cfg.applyPosturePreset(1); changes.add("tư thế nằm nghiêng trái"); }
            else if ("right".equals(po)) { cfg.applyPosturePreset(2); changes.add("tư thế nằm nghiêng phải"); }
            else if ("back".equals(po)) { cfg.applyPosturePreset(3); changes.add("tư thế nằm ngửa"); }
            else { cfg.applyPosturePreset(0); changes.add("tư thế ngồi thẳng mặc định"); }
        }
        if (args.has("hiss")) {
            String hi = args.optString("hiss", "").trim().toLowerCase(Locale.ROOT);
            if ("off".equals(hi)) cfg.hissProtection = MmHissProtection.MODE_OFF;
            else if ("strong".equals(hi)) cfg.hissProtection = MmHissProtection.MODE_STRONG;
            else cfg.hissProtection = MmHissProtection.MODE_AUTO;
            changes.add("bảo vệ tiếng xì " + MmHissProtection.MODE_NAMES[cfg.hissProtection]);
        }
        if (args.has("trajectory")) {
            int tr = Math.max(0, Math.min(MmSpatialConfig.TRAJ_NAMES.length - 1, args.optInt("trajectory", 0)));
            cfg.trajectory = tr;
            cfg.enabled = true;
            changes.add("quỹ đạo " + MmSpatialConfig.TRAJ_NAMES[tr]);
        }
        if (args.has("stereo_mode")) {
            String sm = args.optString("stereo_mode", "").trim().toLowerCase(Locale.ROOT);
            if ("mid_side".equals(sm)) cfg.stereoMode = MmSpatialConfig.STEREO_MID_SIDE;
            else if ("shared".equals(sm)) cfg.stereoMode = MmSpatialConfig.STEREO_SHARED;
            else if ("dual".equals(sm)) cfg.stereoMode = MmSpatialConfig.STEREO_DUAL_OBJECT;
            changes.add("stereo " + MmSpatialConfig.STEREO_NAMES[cfg.stereoMode]);
        }
        MAIN.post(() -> m.updateSpatialConfig(cfg));
        String msg = changes.isEmpty()
                ? "Đã giữ nguyên cấu hình phòng âm thanh 3D."
                : "Đã cập nhật: " + String.join(", ", changes) + ".";
        return PluginToolProvider.result("success", msg, null);
    }

    private static String handleSearchOnline(Context context, JSONObject args) {
        String query = args.optString("query", "").trim();
        if (query.isEmpty()) {
            return PluginToolProvider.result("error", "Vui lòng cung cấp tên bài hát hoặc ca sĩ cần tìm.", null);
        }
        String srcStr = args.optString("source", "all").trim().toLowerCase(Locale.ROOT);
        int src = "youtube".equals(srcStr) ? MmOnlineExtractor.SOURCE_YOUTUBE
                : "soundcloud".equals(srcStr) ? MmOnlineExtractor.SOURCE_SOUNDCLOUD
                : MmOnlineExtractor.SOURCE_ALL;
        boolean autoPlay = args.optBoolean("auto_play", true);
        List<MmOnlineExtractor.OnlineTrack> list = MmOnlineExtractor.search(context, query, src);
        if (list.isEmpty()) {
            return PluginToolProvider.result("empty", "Không tìm thấy bài hát phù hợp cho '" + query + "' trên mạng.", null);
        }
        if (autoPlay) {
            ArrayList<String> uris = new ArrayList<>();
            for (MmOnlineExtractor.OnlineTrack t : list) uris.add(t.uri);
            Bundle extras = new Bundle();
            extras.putStringArrayList(MusicHost.EXTRA_OPEN_PATHS, uris);
            extras.putString(MusicHost.EXTRA_OPEN_TITLE, "Trực tuyến: " + query);
            extras.putString(MusicHost.EXTRA_TAB, "now");
            PluginHostBridge.launchProxyActivity(
                    context, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        }
        MmOnlineExtractor.OnlineTrack top = list.get(0);
        try {
            JSONObject data = new JSONObject();
            data.put("count", list.size());
            data.put("top_title", top.title);
            data.put("top_artist", top.artist);
            data.put("top_source", top.sourceName());
            String msg = (autoPlay ? "Đang phát: " : "Tìm thấy: ") + top.title
                    + (top.artist.isEmpty() ? "" : " - " + top.artist)
                    + " (" + top.sourceName() + ", tổng " + list.size() + " kết quả).";
            return PluginToolProvider.result("ok", msg, data);
        } catch (Exception e) {
            return PluginToolProvider.result("ok", "Đã tìm thấy " + list.size() + " bài trực tuyến.", null);
        }
    }

}
