package com.apk.radio;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import androidx.annotation.Keep;
import com.apk.radio.core.BroadcastVoice;
import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.ExcludedRadioChannels;
import com.apk.radio.core.LicensedSportsCatalog;
import com.apk.radio.core.EpgGuide;
import com.apk.radio.core.EpgLoadPolicy;
import com.apk.radio.core.EpgRepository;
import com.apk.radio.core.FootballCatalog;
import com.apk.radio.core.OfficialEpg;
import com.apk.radio.core.PublicHttp;
import com.apk.radio.core.Replay;
import com.apk.radio.core.SearchText;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Consumer;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import kotlin.Pair;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bộ 24 công cụ hoàn chỉnh cho Trợ lý giọng nói Meridian điều khiển 100% ứng dụng Radio & Tivi Meridian:
 * - Mở ứng dụng (tab Tivi hoặc Radio), mở bất kỳ kênh Tivi (VTV1, VTV3, HTV9, THVL1, ON Football...)
 *   hay Radio (VOV1, VOV Giao thông, đài tỉnh...), chuyển kênh tiếp/trước, tạm dừng/phát/tắt,
 *   đổi nguồn dự phòng, tua nghe lại, yêu thích.
 * - Xem nhóm kênh, danh sách kênh, làm mới kho kênh, thêm/xóa/hiện lại kênh tự thêm & danh sách APtv.
 * - Ghi âm kênh đang phát (tự giữ ghi âm nền an toàn khi chuyển kênh), hẹn giờ/xem/hủy lịch ghi âm,
 *   xem/nghe lại/xóa bản ghi âm đã lưu.
 * - Tra cứu lịch phát sóng nhiều ngày (hôm nay/hôm qua/ngày mai), tìm chương trình xuyên nhiều kênh
 *   ("tối nay kênh nào chiếu phim/ca nhạc"), tra cứu & nghe trực tiếp bóng đá, nghe lại Podcast VOV/VOH
 *   hoặc chương trình đã phát theo EPG, hẹn giờ tắt, báo thức (thêm/xem/bật/tắt/xóa) và nhắc lịch 5 phút.
 */
@Keep
public final class RadioAssistantTools implements PluginToolProvider {
    @Override
    public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        tools.put(PluginToolProvider.tool(
                "radio_open",
                "Mở ứng dụng Radio & Tivi Meridian (có thể mở thẳng tab Truyền hình / Tivi hoặc tab Radio)",
                "tab?:string (tv|radio; bỏ trống để mở tab gần nhất)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_play_channel",
                "Mở và phát bất kỳ kênh Tivi (Truyền hình) hoặc Radio nào theo tên (ví dụ: mở kênh VTV3, bật VTV1, xem HTV9, nghe đài VOV1, VOV giao thông, đài Huế, ON Football)",
                "query:string (tên kênh Tivi hoặc Radio cần mở); type?:string (tv|radio, tùy chọn)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_toggle_pause",
                "Tạm dừng hoặc tiếp tục phát kênh Tivi / Radio đang nghe",
                "action?:string (pause|resume|toggle, mặc định toggle)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_stop",
                "Tắt hoặc dừng phát kênh Tivi / Radio đang nghe",
                "{}",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_next_channel",
                "Chuyển sang kênh Tivi hoặc Radio tiếp theo",
                "type?:string (tv|radio; bỏ trống để chuyển theo Yêu thích/Gần đây)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_previous_channel",
                "Quay lại kênh Tivi hoặc Radio trước đó",
                "type?:string (tv|radio; bỏ trống để lùi theo Yêu thích/Gần đây)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_switch_source",
                "Đổi sang nguồn phát hoặc máy chủ dự phòng khác cho kênh Tivi / Radio đang nghe khi luồng bị giật hoặc lỗi",
                "index?:integer (số thứ tự nguồn từ 1; bỏ trống để chuyển sang nguồn kế tiếp)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_seek",
                "Tua tới hoặc tua lùi khi đang phát bản nghe lại chương trình, bản ghi âm hoặc Podcast",
                "seconds:integer (số dương để tua tới, số âm để tua lùi, ví dụ 30 hoặc -30)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_toggle_favorite",
                "Thêm hoặc bỏ kênh Tivi / Radio đang nghe (hoặc kênh chỉ định) khỏi danh sách Yêu thích",
                "query?:string (bỏ trống để áp dụng cho kênh đang nghe); action?:string (add|remove|toggle, mặc định toggle)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_list_channels",
                "Xem danh sách kênh Tivi (Truyền hình), kênh Radio, danh sách các nhóm kênh, kênh Yêu thích, kênh Gần đây hoặc tìm kênh theo tên",
                "scope?:string (tv|radio|groups|favorites|recent|all); query?:string (từ khóa lọc như VTV, HTV, VOV, thể thao)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_refresh_catalog",
                "Làm mới và tải lại toàn bộ danh sách kênh Tivi và Radio mới nhất từ máy chủ",
                "{}",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_manage_custom_channel",
                "Thêm kênh Tivi/Radio tự nhập bằng đường dẫn (.m3u8, .mp3), nạp danh sách APtv, xóa/ẩn kênh hoặc hiện lại các kênh đã xóa",
                "action:string (add|add_aptv|delete|unhide); name?:string; url?:string; type?:string (tv|radio)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_toggle_record",
                "Bật hoặc tắt ghi âm kênh Tivi / Radio đang phát",
                "action?:string (start|stop|toggle, mặc định toggle)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_manage_recording",
                "Xem danh sách, mở nghe lại hoặc xóa bản ghi âm Tivi / Radio đã lưu trên máy",
                "action?:string (list|play|delete, mặc định list); query?:string (tên hoặc số thứ tự bản ghi từ 1)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_schedule_record",
                "Đặt lịch hẹn giờ ghi âm một kênh Tivi/Radio, xem danh sách lịch hẹn ghi âm hoặc hủy/dừng một lịch ghi âm",
                "action?:string (add|list|delete, mặc định add khi có hour, ngược lại list); channel?:string; hour?:integer (0..23); minute?:integer (0..59); durationMinutes?:integer; title?:string; id?:string",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_now_playing",
                "Cho biết kênh Tivi / Radio đang phát, chương trình đang chiếu, trạng thái ghi âm và hẹn giờ tắt còn lại",
                "{}",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_schedule_query",
                "Tra cứu lịch phát sóng hôm nay, hôm qua hoặc ngày mai của một kênh Tivi / Radio (ví dụ: VTV3 đang chiếu gì, lịch phát sóng VTV1 ngày mai, lịch VOV1 hôm nay)",
                "query?:string (tên kênh hoặc câu hỏi; bỏ trống để xem kênh đang phát); dayOffset?:integer (0 hôm nay, 1 ngày mai, -1 hôm qua, phạm vi -7..7)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_search_epg",
                "Tìm chương trình theo từ khóa xuyên qua nhiều kênh Tivi và Radio trong ngày (ví dụ: tối nay kênh nào chiếu phim, ca nhạc, thời sự, thể thao)",
                "query:string (từ khóa chương trình như phim, ca nhạc, thời sự, bóng đá, cải lương); dayOffset?:integer (0 hôm nay, 1 ngày mai)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_football_query",
                "Tra cứu lịch và danh sách các trận bóng đá trực tiếp hoặc sắp đá hôm nay theo đội bóng hoặc giải đấu",
                "query?:string (tên đội bóng hoặc câu hỏi, ví dụ MU, Barca, trận bóng đá hôm nay)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_play_football",
                "Mở nghe trực tiếp bình luận trận bóng đá theo tên đội bóng hoặc tên trận đấu",
                "query:string (tên đội bóng hoặc trận đấu cần nghe)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_play_replay",
                "Mở nghe lại chương trình đã phát của một kênh (ví dụ nghe lại Thời sự trên VOV1) hoặc Podcast VOV/VOH nổi bật (Đọc truyện đêm khuya, Cửa sổ tình yêu...)",
                "query?:string (tên chuyên mục hoặc tên chương trình; bỏ trống để liệt kê chuyên mục nổi bật); channel?:string (tên kênh nếu muốn nghe lại theo lịch EPG); dayOffset?:integer (0 hôm nay, -1 hôm qua)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_sleep_timer",
                "Hẹn giờ tự tắt Tivi / Radio chạy nền (vẫn chạy chính xác khi tắt màn hình; đặt 0 phút để hủy hẹn giờ)",
                "minutes:integer (số phút hẹn tắt; 0 để hủy)",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_wake_alarm",
                "Đặt, xem danh sách, bật/tắt hoặc xóa báo thức tự mở kênh Radio / Tivi theo giờ với âm lượng tăng dần êm ái",
                "action?:string (add|list|enable|disable|delete); hour?:integer (0..23); minute?:integer (0..59); channel?:string; repeat?:boolean; autoStopMinutes?:integer; id?:string",
                false));
        tools.put(PluginToolProvider.tool(
                "radio_programme_reminder",
                "Đặt nhắc lịch trước 5 phút cho chương trình sắp chiếu trên Tivi / Radio (ví dụ: nhắc Thời sự trên VTV1), xem danh sách hoặc xóa nhắc lịch",
                "action?:string (add|list|delete); channel?:string; programme?:string; autoTune?:boolean; id?:string",
                false));
        return tools.toString();
    }

    @Override
    public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        if (!ReaderAccess.enabled(context) && !"radio_stop".equals(tool)) {
            completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null));
            return;
        }
        try {
            JSONObject args = parseJson(arguments);
            if ("radio_open".equals(tool)) {
                String tab = args.optString("tab", "").trim().toLowerCase(Locale.ROOT);
                int mode = "tv".equals(tab) || "tivi".equals(tab) || "truyền hình".equals(tab) ? 1
                        : ("radio".equals(tab) ? 0 : -1);
                RadioHost.openMainScreen(context, mode);
                String label = mode == 1 ? "tab Truyền hình (Tivi)" : (mode == 0 ? "tab Radio" : "Radio & Tivi Meridian");
                completion.accept(ok("Đã mở " + label + ".", null));
                return;
            }
            if ("radio_toggle_pause".equals(tool)) {
                completion.accept(onMain(() -> handlePlaybackAction(context, args)));
                return;
            }
            if ("radio_stop".equals(tool)) {
                completion.accept(onMain(() -> {
                    RadioEngine engine = RadioEngine.peek();
                    if (engine == null || !engine.hasListening()) return ok("", RadioPlaybackPolicy.idleData());
                    engine.stopListening();
                    return ok("Đã dừng phát", null);
                }));
                return;
            }
            if ("radio_next_channel".equals(tool)) {
                String type = args.optString("type", "").trim().toLowerCase(Locale.ROOT);
                new Thread(() -> {
                    try { completion.accept(stepChannel(context, +1, type)); }
                    catch (Throwable t) { completion.accept(err("Không chuyển được kênh: " + t.getMessage())); }
                }, "radio-next-voice").start();
                return;
            }
            if ("radio_previous_channel".equals(tool)) {
                String type = args.optString("type", "").trim().toLowerCase(Locale.ROOT);
                new Thread(() -> {
                    try { completion.accept(stepChannel(context, -1, type)); }
                    catch (Throwable t) { completion.accept(err("Không chuyển được kênh: " + t.getMessage())); }
                }, "radio-prev-voice").start();
                return;
            }
            if ("radio_switch_source".equals(tool)) {
                completion.accept(onMain(() -> handleSwitchSource(context, args)));
                return;
            }
            if ("radio_seek".equals(tool)) {
                completion.accept(onMain(() -> handleSeek(context, args)));
                return;
            }
            if ("radio_toggle_favorite".equals(tool)) {
                new Thread(() -> completion.accept(handleToggleFavorite(context, args)), "radio-fav-voice").start();
                return;
            }
            if ("radio_list_channels".equals(tool)) {
                new Thread(() -> completion.accept(handleListChannels(context, args)), "radio-list-voice").start();
                return;
            }
            if ("radio_refresh_catalog".equals(tool)) {
                new Thread(() -> completion.accept(handleRefreshCatalog(context)), "radio-refresh-voice").start();
                return;
            }
            if ("radio_manage_custom_channel".equals(tool)) {
                new Thread(() -> completion.accept(handleManageCustomChannel(context, args)), "radio-custom-voice").start();
                return;
            }
            if ("radio_toggle_record".equals(tool)) {
                completion.accept(onMain(() -> handleRecordAction(context, args)));
                return;
            }
            if ("radio_manage_recording".equals(tool) || "radio_list_recordings".equals(tool)) {
                new Thread(() -> handleManageRecording(context, args, completion), "radio-rec-manage").start();
                return;
            }
            if ("radio_schedule_record".equals(tool)) {
                new Thread(() -> completion.accept(handleScheduleRecord(context, args)), "radio-sched-rec").start();
                return;
            }
            if ("radio_now_playing".equals(tool)) {
                completion.accept(onMain(() -> handleNowPlaying(context)));
                return;
            }
            if ("radio_sleep_timer".equals(tool)) {
                int minutes = args.has("minutes") ? args.optInt("minutes", 30) : parseIntArg(arguments, "minutes", 30);
                RadioEngine engine = RadioEngine.get(context);
                if (minutes <= 0) {
                    completion.accept(onMain(() -> {
                        engine.cancelSleepTimer();
                        return ok("Đã hủy hẹn giờ tắt.", null);
                    }));
                } else {
                    completion.accept(onMain(() -> {
                        engine.setSleepTimer(minutes * 60_000L);
                        return ok("Đã đặt hẹn giờ tự tắt sau " + minutes + " phút.", minutes);
                    }));
                }
                return;
            }
            if ("radio_wake_alarm".equals(tool)) {
                new Thread(() -> completion.accept(handleWakeAlarm(context, args)), "radio-alarm-voice").start();
                return;
            }
            if ("radio_programme_reminder".equals(tool)) {
                new Thread(() -> handleProgrammeReminder(context, args, completion), "radio-rem-voice").start();
                return;
            }
            if ("radio_play_channel".equals(tool) || "radio_play_favorite".equals(tool)) {
                String rawQuery = args.optString("query", "").trim();
                if (rawQuery.isEmpty() && arguments != null && !arguments.trim().startsWith("{")) {
                    rawQuery = arguments.trim();
                }
                String typeHint = args.optString("type", "").trim().toLowerCase(Locale.ROOT);
                final String qFinal = rawQuery;
                final String tFinal = typeHint;
                new Thread(() -> handlePlayChannel(context, qFinal, tFinal, completion), "radio-play-voice").start();
                return;
            }
            if ("radio_schedule_query".equals(tool)) {
                String rawQuery = parseStringArg(arguments, "query");
                int dayOffset = Math.max(-7, Math.min(7, args.optInt("dayOffset", 0)));
                new Thread(() -> handleScheduleQuery(context, rawQuery, dayOffset, completion), "radio-epg-voice").start();
                return;
            }
            if ("radio_search_epg".equals(tool)) {
                String rawQuery = parseStringArg(arguments, "query");
                int dayOffset = Math.max(-7, Math.min(7, args.optInt("dayOffset", 0)));
                new Thread(() -> handleSearchEpg(context, rawQuery, dayOffset, completion), "radio-epg-search").start();
                return;
            }
            if ("radio_football_query".equals(tool)) {
                String rawQuery = parseStringArg(arguments, "query");
                new Thread(() -> handleFootballQuery(rawQuery, completion), "radio-football-voice").start();
                return;
            }
            if ("radio_play_football".equals(tool)) {
                String rawQuery = parseStringArg(arguments, "query");
                new Thread(() -> handlePlayFootball(context, rawQuery, completion), "radio-football-play").start();
                return;
            }
            if ("radio_play_replay".equals(tool)) {
                String rawQuery = args.optString("query", "").trim();
                if (rawQuery.isEmpty() && arguments != null && !arguments.trim().startsWith("{")) {
                    rawQuery = arguments.trim();
                }
                String chQuery = args.optString("channel", "").trim();
                int dayOffset = Math.max(-7, Math.min(0, args.optInt("dayOffset", 0)));
                final String qFinal = rawQuery;
                new Thread(() -> handlePlayReplay(context, qFinal, chQuery, dayOffset, completion), "radio-replay-voice").start();
                return;
            }
            completion.accept(err("Không hỗ trợ công cụ: " + tool));
        } catch (Throwable t) {
            completion.accept(err("Không thực hiện được lệnh: " + t.getMessage()));
        }
    }

    private static String ok(String msg, Object data) {
        return PluginToolProvider.result("success", msg, data);
    }

    private static String err(String msg) {
        return PluginToolProvider.result("error", msg, null);
    }

    /** Chuyển kênh an toàn: nếu kênh cũ đang ghi âm thì tự tách ghi âm sang nền để không mất dữ liệu. */
    private static String playWithRecordingSafety(Context context, ChannelCatalog.Channel target) {
        try {
            return onMain(() -> playWithRecordingSafetyOnMain(context, target));
        } catch (Exception e) {
            throw new IllegalStateException("Không mở được kênh", e);
        }
    }

    private static String playWithRecordingSafetyOnMain(Context context, ChannelCatalog.Channel target) {
        if (target.sources.isEmpty()) throw new IllegalArgumentException("Kênh " + target.name + " chưa có nguồn phát.");
        RadioEngine engine = RadioEngine.get(context);
        String bgNote = "";
        if (engine.hasListening() && engine.listening().recording()
                && engine.listening().channel != null
                && !engine.listening().channel.key.equals(target.key)) {
            String recName = engine.listening().channel.name;
            engine.detachListeningRecordingToBackground();
            bgNote = " (đã giữ ghi âm " + recName + " chạy nền)";
        }
        engine.play(engine.ordered(target), 0);
        if (!target.key.startsWith(RadioSession.REPLAY)) {
            RecentChannels.record(context, target);
        }
        return bgNote;
    }

    private static String stepChannel(Context context, int delta, String typeHint) {
        Boolean wantRadio = "radio".equals(typeHint) ? Boolean.TRUE
                : ("tv".equals(typeHint) || "tivi".equals(typeHint) ? Boolean.FALSE : null);
        List<ChannelCatalog.Channel> pool;
        String listName;
        if (wantRadio != null) {
            pool = filterByRadio(loadFullCatalog(context, true), wantRadio);
            listName = wantRadio ? "Radio" : "Truyền hình";
        } else {
            pool = Favorites.load(context);
            listName = "Yêu thích";
            if (pool.isEmpty()) {
                pool = RecentChannels.load(context);
                listName = "Gần đây";
            }
            if (pool.isEmpty()) {
                pool = loadFullCatalog(context, true);
                listName = "danh sách kênh";
            }
        }
        List<ChannelCatalog.Channel> playable = new ArrayList<>();
        for (ChannelCatalog.Channel c : pool) if (!c.sources.isEmpty()) playable.add(c);
        pool = playable;
        if (pool.isEmpty()) return err("Chưa có kênh có nguồn phát để chuyển.");
        RadioEngine engine = RadioEngine.get(context);
        int idx = delta > 0 ? 0 : pool.size() - 1;
        if (engine.hasListening() && engine.listening().channel != null) {
            String curKey = engine.listening().channel.key;
            for (int i = 0; i < pool.size(); i++) {
                if (pool.get(i).key.equals(curKey)) {
                    idx = (i + delta + pool.size()) % pool.size();
                    break;
                }
            }
        }
        ChannelCatalog.Channel target = pool.get(idx);
        String bgNote = playWithRecordingSafety(context, target);
        return ok("Đang chuyển sang " + target.name + " (" + listName + ")" + bgNote + ".", target.name);
    }

    private static List<ChannelCatalog.Channel> filterByRadio(List<ChannelCatalog.Channel> all, boolean radio) {
        List<ChannelCatalog.Channel> out = new ArrayList<>();
        for (ChannelCatalog.Channel c : all) if (c.radio == radio) out.add(c);
        return out;
    }

    private static String handleSwitchSource(Context context, JSONObject args) {
        RadioEngine engine = RadioEngine.get(context);
        if (!engine.hasListening() || engine.listening().channel == null) {
            return err("Hiện chưa có kênh nào đang phát để đổi nguồn.");
        }
        RadioSession s = engine.listening();
        int count = s.sourceCount();
        if (count <= 1) {
            return ok(s.channel.name + " chỉ có 1 nguồn phát duy nhất.", null);
        }
        int targetIndex;
        if (args.has("index")) {
            targetIndex = Math.max(0, Math.min(count - 1, args.optInt("index", 1) - 1));
        } else {
            targetIndex = (s.index + 1) % count;
        }
        engine.switchListeningSource(targetIndex);
        return ok("Đã chuyển " + s.channel.name + " sang nguồn số " + (targetIndex + 1) + "/" + count + ".", targetIndex + 1);
    }

    private static String onMain(Callable<String> action) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) return action.call();
        FutureTask<String> task = new FutureTask<>(action);
        if (!new Handler(Looper.getMainLooper()).post(task)) throw new IllegalStateException("Không thể thực hiện lệnh");
        try {
            return task.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            task.cancel(false);
            throw e;
        }
    }

    private static String handlePlaybackAction(Context context, JSONObject args) {
        String action = args.optString("action", "toggle");
        if (!"toggle".equals(action) && !"pause".equals(action) && !"resume".equals(action)) {
            return err("Lệnh phát không hợp lệ.");
        }
        boolean explicitStart = args.optBoolean("start_if_idle", false);
        RadioEngine engine = RadioEngine.peek();
        if (engine == null || !engine.hasListening()) {
            if ("toggle".equals(action) && explicitStart) {
                return ok(new RadioQuickCommands.PlayPause().execute(context, null, null), null);
            }
            return ok("", RadioPlaybackPolicy.idleData());
        }
        boolean paused = engine.listening().isPaused();
        if ("pause".equals(action) || ("toggle".equals(action) && !explicitStart && !paused)) {
            if (!paused) engine.pauseListening();
            return ok("Đã tạm dừng phát.", null);
        }
        if (paused) engine.resumeListening();
        return ok("Đang phát.", null);
    }

    private static String handleRecordAction(Context context, JSONObject args) {
        String action = args.optString("action", "toggle");
        RadioEngine engine = RadioEngine.get(context);
        if (!engine.hasListening() || engine.listening().channel == null || engine.listening().isReplay()) {
            return err("Chưa có kênh trực tiếp đang phát để ghi âm.");
        }
        boolean recording = engine.listening().recording();
        if (!"toggle".equals(action) && !"start".equals(action) && !"stop".equals(action)) return err("Lệnh ghi âm không hợp lệ.");
        boolean target = "toggle".equals(action) ? !recording : "start".equals(action);
        if (target != recording) engine.toggleRecording();
        return ok(target ? "Đang ghi âm kênh hiện tại." : "Đã dừng ghi âm.", null);
    }

    private static String handleSeek(Context context, JSONObject args) {
        RadioEngine engine = RadioEngine.get(context);
        if (!engine.hasListening()) return err("Hiện chưa có bản nghe lại nào đang phát.");
        RadioSession s = engine.listening();
        if (!s.isReplay()) return err("Chỉ tua được khi đang phát bản nghe lại, bản ghi âm hoặc Podcast.");
        int seconds = args.optInt("seconds", 30);
        engine.seekListeningBy(seconds * 1000L);
        return ok((seconds >= 0 ? "Đã tua tới " : "Đã tua lùi ") + Math.abs(seconds) + " giây.", seconds);
    }

    private static String handleToggleFavorite(Context context, JSONObject args) {
        String q = args.optString("query", "").trim();
        ChannelCatalog.Channel target = null;
        if (!q.isEmpty()) {
            target = findChannelAnywhere(context, q, null);
        } else {
            RadioEngine engine = RadioEngine.get(context);
            if (engine.hasListening()) target = engine.listening().channel;
        }
        if (target == null) return err("Chưa có kênh đang phát hoặc không tìm thấy kênh để đánh dấu yêu thích.");
        String action = args.optString("action", "toggle");
        if (target.sources.isEmpty() && !Favorites.contains(context, target.key)) return err(target.name + " chưa có nguồn phát.");
        if (!"toggle".equals(action) && !"add".equals(action) && !"remove".equals(action)) return err("Lệnh yêu thích không hợp lệ.");
        boolean nowFav;
        synchronized (Favorites.class) {
            boolean current = Favorites.contains(context, target.key);
            nowFav = "toggle".equals(action) ? !current : "add".equals(action);
            if (nowFav != current) Favorites.toggle(context, target);
        }
        return ok(nowFav ? "Đã thêm " + target.name + " vào danh sách Yêu thích." : "Đã bỏ " + target.name + " khỏi danh sách Yêu thích.", nowFav);
    }

    private static String handleListChannels(Context context, JSONObject args) {
        String scope = normalizeScope(args.optString("scope", "favorites"), "favorites");
        String query = args.optString("query", "").trim();
        if ("groups".equals(scope)) {
            List<ChannelCatalog.Channel> all = loadFullCatalog(context, true);
            Set<String> tvGroups = new LinkedHashSet<>();
            Set<String> radioGroups = new LinkedHashSet<>();
            for (ChannelCatalog.Channel c : all) {
                if (c.radio) radioGroups.add(c.group);
                else tvGroups.add(c.group);
            }
            JSONObject data = new JSONObject();
            try {
                data.put("tv_groups", new JSONArray(tvGroups));
                data.put("radio_groups", new JSONArray(radioGroups));
            } catch (Throwable ignored) {}
            String msg = "Nhóm Truyền hình (Tivi): " + TextUtils.join(", ", tvGroups)
                    + ". Nhóm Radio: " + TextUtils.join(", ", radioGroups) + ".";
            return ok(msg, data);
        }
        List<ChannelCatalog.Channel> pool;
        String label;
        if (!query.isEmpty() || "all".equals(scope) || "radio".equals(scope) || "tv".equals(scope) || "tivi".equals(scope)) {
            pool = loadFullCatalog(context, true);
            if ("radio".equals(scope)) {
                pool = filterByRadio(pool, true);
                label = "kênh Radio";
            } else if ("tv".equals(scope) || "tivi".equals(scope)) {
                pool = filterByRadio(pool, false);
                label = "kênh Truyền hình (Tivi)";
            } else {
                label = "kênh";
            }
            if (!query.isEmpty()) {
                String norm = SearchText.INSTANCE.normalize(query);
                List<ChannelCatalog.Channel> matched = new ArrayList<>();
                for (ChannelCatalog.Channel c : pool) {
                    if (BroadcastVoice.INSTANCE.channelMatches(c.name, c.epgId == null ? "" : c.epgId, query)
                            || ChannelCatalog.matchesQuery(c, query)) {
                        matched.add(c);
                    }
                }
                pool = matched;
            }
        } else if ("recent".equals(scope)) {
            pool = RecentChannels.load(context);
            label = "kênh Gần đây";
        } else {
            pool = Favorites.load(context);
            label = "kênh Yêu thích";
        }
        if (pool.isEmpty()) {
            return ok("Không tìm thấy " + label + (query.isEmpty() ? " nào." : " khớp với \"" + query + "\"."), new JSONArray());
        }
        JSONArray arr = new JSONArray();
        List<String> preview = new ArrayList<>();
        for (int i = 0; i < pool.size(); i++) {
            ChannelCatalog.Channel c = pool.get(i);
            arr.put(c.name + " (" + c.group + ")" + (c.sources.isEmpty() ? ", chưa có nguồn phát" : ""));
            if (i < 12) preview.add(c.name);
        }
        String msg = "Có " + pool.size() + " " + label + ": " + TextUtils.join(", ", preview)
                + (pool.size() > 12 ? "…" : "") + ".";
        return ok(msg, arr);
    }

    private static String handleRefreshCatalog(Context context) {
        File dir = new File(context.getFilesDir(), "catalog");
        if (!dir.exists()) dir.mkdirs();
        int okCount = 0;
        for (Pair<String, String> p : ChannelCatalog.playlists()) {
            try {
                String body = PublicHttp.INSTANCE.text(p.getSecond(), null, null);
                if (body != null && !body.isEmpty()) {
                    File file = new File(dir, p.getFirst().replaceAll("[^A-Za-z0-9]+", "_") + ".txt");
                    try (FileOutputStream out = new FileOutputStream(file)) {
                        out.write(body.getBytes(StandardCharsets.UTF_8));
                    }
                    okCount++;
                }
            } catch (Throwable ignored) {}
        }
        List<ChannelCatalog.Channel> all = loadFullCatalog(context, false);
        int tv = 0, radio = 0;
        for (ChannelCatalog.Channel c : all) {
            if (c.radio) radio++; else tv++;
        }
        return ok("Đã làm mới kho kênh (" + okCount + " nguồn). Hiện có " + tv + " kênh Truyền hình và " + radio + " kênh Radio.", all.size());
    }

    private static String handleManageCustomChannel(Context context, JSONObject args) {
        String action = normalizeAction(args.optString("action", ""), "");
        SharedPreferences prefs = context.getSharedPreferences("RadioAppPrefs", Context.MODE_PRIVATE);
        if ("unhide".equals(action)) {
            prefs.edit().putString("hidden_channel_keys", "[]").putString("hidden_radio_urls", "[]").apply();
            return ok("Đã hiện lại tất cả các kênh đã xóa/ẩn khỏi danh sách chung.", null);
        }
        if ("add_aptv".equals(action)) {
            String url = args.optString("url", "").trim();
            if (url.isEmpty()) return err("Cần cung cấp đường dẫn (url) danh sách APtv.");
            String body = "";
            try { body = PublicHttp.INSTANCE.text(url, null, null); } catch (Throwable ignored) {}
            if (body == null || body.isEmpty()) return err("Không tải được đường dẫn APtv này.");
            List<RadioPlaylistPolicy.Station> parsed = RadioPlaylistPolicy.parseM3uPlaylist(body);
            if (parsed.isEmpty()) return err("Không tìm thấy kênh nào trong danh sách APtv này.");
            JSONArray arr = new JSONArray();
            try {
                for (RadioPlaylistPolicy.Station s : parsed) {
                    arr.put(new JSONObject().put("name", s.name).put("url", s.url));
                }
            } catch (Throwable ignored) {}
            prefs.edit().putString("aptv_stations", arr.toString()).apply();
            return ok("Đã nạp " + parsed.size() + " kênh APtv vào mục Truyền hình.", parsed.size());
        }
        if ("add".equals(action)) {
            String name = args.optString("name", "").trim();
            String url = args.optString("url", "").trim();
            if (name.isEmpty() || url.isEmpty()) return err("Cần nhập đủ tên kênh (name) và đường dẫn (url).");
            boolean radio = "radio".equalsIgnoreCase(args.optString("type", "tv").trim());
            if (ExcludedRadioChannels.contains(name, radio)) return err("Kênh này không còn trong danh mục.");
            String prefKey = radio ? "custom_radio" : "custom_stations";
            try {
                JSONArray arr = new JSONArray(prefs.getString(prefKey, "[]"));
                arr.put(new JSONObject().put("name", name).put("url", url));
                prefs.edit().putString(prefKey, arr.toString()).apply();
            } catch (Throwable t) {
                return err("Không lưu được kênh mới: " + t.getMessage());
            }
            return ok("Đã thêm kênh " + (radio ? "Radio " : "Truyền hình ") + name + ".", name);
        }
        if ("delete".equals(action) || "remove".equals(action)) {
            String name = args.optString("name", "").trim();
            if (name.isEmpty()) return err("Cần cung cấp tên kênh (name) muốn xóa.");
            ChannelCatalog.Channel ch = findChannelAnywhere(context, name, null);
            if (ch == null) return err("Không tìm thấy kênh \"" + name + "\".");
            try {
                JSONArray keys = new JSONArray(prefs.getString("hidden_channel_keys", "[]"));
                keys.put(ch.key);
                prefs.edit().putString("hidden_channel_keys", keys.toString()).apply();
            } catch (Throwable ignored) {}
            return ok("Đã ẩn kênh " + ch.name + " khỏi danh sách (có thể khôi phục bất cứ lúc nào).", ch.name);
        }
        return err("Thao tác không hợp lệ. Dùng add, add_aptv, delete hoặc unhide.");
    }

    private static void handleManageRecording(Context context, JSONObject args, Consumer<String> completion) {
        try {
            String action = normalizeAction(args.optString("action", "list"), "list");
            List<Recordings.Item> items = Recordings.list(context);
            if (items.isEmpty()) {
                completion.accept(ok("Chưa có bản ghi âm nào trên máy.", new JSONArray()));
                return;
            }
            if ("list".equals(action)) {
                JSONArray arr = new JSONArray();
                List<String> preview = new ArrayList<>();
                for (int i = 0; i < items.size(); i++) {
                    String s = (i + 1) + ". " + items.get(i).toString();
                    arr.put(s);
                    if (i < 8) preview.add(s);
                }
                completion.accept(ok("Có " + items.size() + " bản ghi âm: " + TextUtils.join("; ", preview) + ".", arr));
                return;
            }
            String query = args.optString("query", "").trim();
            Recordings.Item chosen = pickRecording(items, query);
            if (chosen == null) {
                completion.accept(err("Không tìm thấy bản ghi âm khớp \"" + query + "\"."));
                return;
            }
            if ("delete".equals(action) || "remove".equals(action)) {
                boolean deleted = Recordings.delete(context, chosen);
                completion.accept(deleted
                        ? ok("Đã xóa bản ghi âm " + chosen.name + ".", chosen.name)
                        : err("Không xóa được bản ghi âm " + chosen.name + "."));
                return;
            }
            if ("play".equals(action)) {
                Uri uri = Recordings.shareUri(context, chosen);
                if (uri == null) {
                    completion.accept(err("Không mở được tệp ghi âm " + chosen.name + "."));
                    return;
                }
                List<ChannelCatalog.Source> srcs = Collections.singletonList(
                        new ChannelCatalog.Source(uri.toString(), "Bản ghi âm", new HashMap<>(), ""));
                ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                        RadioSession.REPLAY + "rec:" + chosen.name.hashCode(),
                        chosen.name, true, "Bản ghi âm", srcs, "", Collections.emptyList(), "replay");
                playWithRecordingSafety(context, ch);
                completion.accept(ok("Đang mở nghe lại bản ghi âm: " + chosen.name + ".", chosen.name));
                return;
            }
            completion.accept(err("Thao tác bản ghi không hợp lệ. Dùng list, play hoặc delete."));
        } catch (Throwable t) {
            completion.accept(err("Không xử lý được bản ghi âm: " + t.getMessage()));
        }
    }

    private static Recordings.Item pickRecording(List<Recordings.Item> items, String query) {
        if (query == null || query.isEmpty()) return items.get(0);
        try {
            int idx = Integer.parseInt(query) - 1;
            if (idx >= 0 && idx < items.size()) return items.get(idx);
        } catch (Throwable ignored) {}
        String norm = SearchText.INSTANCE.normalize(query);
        for (Recordings.Item it : items) {
            if (SearchText.INSTANCE.normalize(it.name).contains(norm)) return it;
        }
        return null;
    }

    private static String handleScheduleRecord(Context context, JSONObject args) {
        String action = normalizeAction(args.optString("action", args.has("hour") ? "add" : "list"), args.has("hour") ? "add" : "list");
        RadioEngine engine = RadioEngine.get(context);
        if ("list".equals(action)) {
            List<RecordPlans.Plan> plans = RecordPlans.load(context);
            if (plans.isEmpty()) return ok("Chưa có lịch hẹn ghi âm nào.", new JSONArray());
            JSONArray arr = new JSONArray();
            List<String> lines = new ArrayList<>();
            for (RecordPlans.Plan p : plans) {
                String label = (engine.isRunning(p.id) ? "Đang ghi: " : "") + p.label();
                arr.put(p.id + ": " + label);
                lines.add(label);
            }
            return ok("Có " + plans.size() + " lịch hẹn ghi âm: " + TextUtils.join("; ", lines) + ".", arr);
        }
        if ("delete".equals(action) || "remove".equals(action) || "cancel".equals(action)) {
            List<RecordPlans.Plan> plans = RecordPlans.load(context);
            if (plans.isEmpty()) return ok("Không có lịch hẹn ghi âm nào để hủy.", null);
            String id = args.optString("id", "").trim();
            RecordPlans.Plan target = null;
            if (!id.isEmpty()) {
                for (RecordPlans.Plan p : plans) if (p.id.equals(id)) { target = p; break; }
            }
            if (target == null) target = plans.get(plans.size() - 1);
            if (engine.isRunning(target.id)) {
                engine.finishPlan(target.id);
                return ok("Đã dừng ghi và đang lưu bản ghi: " + target.label() + ".", target.id);
            }
            RecordPlans.remove(context, target.id);
            return ok("Đã hủy lịch hẹn ghi âm: " + target.label() + ".", target.id);
        }
        String chQuery = args.optString("channel", "").trim();
        ChannelCatalog.Channel ch = chQuery.isEmpty()
                ? (engine.hasListening() ? engine.listening().channel : null)
                : findChannelAnywhere(context, chQuery, null);
        if (ch == null) return err("Không tìm thấy kênh \"" + chQuery + "\" để hẹn giờ ghi âm.");
        if (ch.sources.isEmpty()) return err(ch.name + " chưa có nguồn phát.");
        int hour = Math.max(0, Math.min(23, args.optInt("hour", -1)));
        int minute = Math.max(0, Math.min(59, args.optInt("minute", 0)));
        if (!args.has("hour")) return err("Cần cung cấp giờ bắt đầu (hour) để hẹn ghi âm.");
        int durationMin = Math.max(5, Math.min(360, args.optInt("durationMinutes", 30)));
        String title = args.optString("title", "").trim();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long nowMs = System.currentTimeMillis();
        if (cal.getTimeInMillis() < nowMs - 60_000L) cal.add(Calendar.DAY_OF_MONTH, 1);
        long start = Math.max(cal.getTimeInMillis(), nowMs);
        long stop = cal.getTimeInMillis() + durationMin * 60_000L;
        RecordPlans.Plan clash = RecordPlans.overlapping(context, ch, start, stop);
        if (clash != null) return err("Đã có lịch ghi trùng giờ: " + clash.label());
        RecordPlans.Plan added = RecordPlans.add(context, ch, title, start, stop);
        if (added == null) return err("Thời gian hẹn ghi âm không hợp lệ.");
        return ok("Đã hẹn ghi âm " + added.label() + ".", added.label());
    }

    private static String handleNowPlaying(Context context) {
        String msg = new RadioQuickCommands.AnnounceNowPlaying().execute(context, null, null);
        if (msg == null || msg.trim().isEmpty()) return ok("", RadioPlaybackPolicy.idleData());
        RadioEngine engine = RadioEngine.peek();
        if (engine != null && engine.hasListening() && engine.currentProgrammeLabel != null
                && !engine.currentProgrammeLabel.isEmpty()) {
            msg = msg + " — Chương trình: " + engine.currentProgrammeLabel + ".";
        }
        return ok(msg, null);
    }

    private static String handleWakeAlarm(Context context, JSONObject args) {
        String action = normalizeAction(args.optString("action", "add"), "add");
        if ("list".equals(action)) {
            List<RadioAlarms.Alarm> list = RadioAlarms.list(context);
            if (list.isEmpty()) return ok("Chưa có báo thức nào.", new JSONArray());
            JSONArray arr = new JSONArray();
            List<String> lines = new ArrayList<>();
            for (RadioAlarms.Alarm a : list) {
                arr.put(a.id + ": " + a.summary());
                lines.add(a.summary());
            }
            return ok("Có " + list.size() + " báo thức: " + TextUtils.join("; ", lines) + ".", arr);
        }
        if ("enable".equals(action) || "disable".equals(action)) {
            List<RadioAlarms.Alarm> list = RadioAlarms.list(context);
            if (list.isEmpty()) return ok("Chưa có báo thức nào.", null);
            String id = args.optString("id", "").trim();
            String targetId = id.isEmpty() ? list.get(list.size() - 1).id : id;
            boolean on = "enable".equals(action);
            RadioAlarms.setEnabled(context, targetId, on);
            return ok(on ? "Đã bật báo thức." : "Đã tắt báo thức.", targetId);
        }
        if ("delete".equals(action) || "remove".equals(action)) {
            String id = args.optString("id", "").trim();
            List<RadioAlarms.Alarm> list = RadioAlarms.list(context);
            if (list.isEmpty()) return ok("Không có báo thức nào để xóa.", null);
            if (id.isEmpty()) {
                RadioAlarms.Alarm last = list.get(list.size() - 1);
                RadioAlarms.remove(context, last.id);
                return ok("Đã xóa báo thức " + last.summary() + ".", last.id);
            }
            RadioAlarms.remove(context, id);
            return ok("Đã xóa báo thức.", id);
        }
        int hour = Math.max(0, Math.min(23, args.optInt("hour", 6)));
        int minute = Math.max(0, Math.min(59, args.optInt("minute", 0)));
        boolean repeat = args.optBoolean("repeat", true);
        int autoStop = Math.max(0, args.optInt("autoStopMinutes", 0));
        String chQuery = args.optString("channel", "VOV1").trim();
        ChannelCatalog.Channel ch = findChannelAnywhere(context, chQuery, null);
        if (ch == null) {
            return err("Chưa tìm thấy kênh " + chQuery + " để đặt báo thức.");
        }
        if (ch.sources.isEmpty()) return err(ch.name + " chưa có nguồn phát.");
        RadioAlarms.Alarm alarm = RadioAlarms.add(context, hour, minute, repeat, 30, autoStop, "Báo thức", ch);
        return ok("Đã đặt " + alarm.summary() + ".", alarm.id);
    }

    private static void handleProgrammeReminder(Context context, JSONObject args, Consumer<String> completion) {
        try {
            String action = normalizeAction(args.optString("action", "list"), "list");
            if ("list".equals(action) && !args.has("channel") && !args.has("programme")) {
                List<ProgrammeReminders.Reminder> list = ProgrammeReminders.list(context);
                if (list.isEmpty()) {
                    completion.accept(ok("Chưa có nhắc lịch chương trình nào.", new JSONArray()));
                    return;
                }
                JSONArray arr = new JSONArray();
                List<String> lines = new ArrayList<>();
                for (ProgrammeReminders.Reminder r : list) {
                    arr.put(r.id + ": " + r.label());
                    lines.add(r.label());
                }
                completion.accept(ok("Có " + list.size() + " nhắc lịch: " + TextUtils.join("; ", lines) + ".", arr));
                return;
            }
            if ("delete".equals(action) || "remove".equals(action)) {
                String id = args.optString("id", "").trim();
                List<ProgrammeReminders.Reminder> list = ProgrammeReminders.list(context);
                if (list.isEmpty()) {
                    completion.accept(ok("Không có nhắc lịch nào để xóa.", null));
                    return;
                }
                String targetId = id.isEmpty() ? list.get(list.size() - 1).id : id;
                ProgrammeReminders.remove(context, targetId);
                completion.accept(ok("Đã xóa nhắc lịch chương trình.", targetId));
                return;
            }
            String chQuery = args.optString("channel", "").trim();
            String progQuery = args.optString("programme", "").trim();
            boolean autoTune = args.optBoolean("autoTune", true);
            ChannelCatalog.Channel ch = chQuery.isEmpty()
                    ? (RadioEngine.get(context).hasListening() ? RadioEngine.get(context).listening().channel : null)
                    : findChannelAnywhere(context, chQuery, null);
            if (ch == null) {
                completion.accept(err("Không tìm thấy kênh \"" + chQuery + "\" để đặt nhắc lịch."));
                return;
            }
            if (autoTune && ch.sources.isEmpty()) {
                completion.accept(err(ch.name + " chưa có nguồn phát."));
                return;
            }
            List<EpgGuide.Programme> dayList = loadScheduleForDay(context, ch.name, 0);
            long now = System.currentTimeMillis();
            String normProg = SearchText.INSTANCE.normalize(progQuery);
            EpgGuide.Programme chosen = null;
            for (EpgGuide.Programme p : dayList) {
                if (p.getStart() <= now) continue;
                if (normProg.isEmpty() || SearchText.INSTANCE.normalize(p.getTitle()).contains(normProg)) {
                    chosen = p;
                    break;
                }
            }
            if (chosen == null) {
                completion.accept(err("Không tìm thấy chương trình sắp phát khớp \"" + progQuery + "\" trên " + ch.name + " hôm nay."));
                return;
            }
            ProgrammeReminders.Reminder rem = ProgrammeReminders.add(context, ch, chosen, autoTune);
            completion.accept(ok("Đã đặt nhắc trước 5 phút: " + rem.label() + ".", rem.id));
        } catch (Throwable t) {
            completion.accept(err("Không đặt được nhắc lịch chương trình: " + t.getMessage()));
        }
    }

    private static void handlePlayChannel(Context context, String rawQuery, String typeHint, Consumer<String> completion) {
        try {
            BroadcastVoice.StationRequest req = BroadcastVoice.INSTANCE.stationRequest(rawQuery);
            String q = req.getQuery().isEmpty() ? rawQuery : req.getQuery();
            Boolean wantRadio = null;
            if ("radio".equals(typeHint)) wantRadio = Boolean.TRUE;
            else if ("tv".equals(typeHint) || "tivi".equals(typeHint)) wantRadio = Boolean.FALSE;
            else if (req.getKind() == BroadcastVoice.ChannelKind.RADIO) wantRadio = Boolean.TRUE;
            else if (req.getKind() == BroadcastVoice.ChannelKind.TV) wantRadio = Boolean.FALSE;

            ChannelCatalog.Channel chosen = findChannelAnywhere(context, q, wantRadio);
            if (chosen == null && wantRadio != null) {
                chosen = findChannelAnywhere(context, q, null);
            }
            if (chosen == null) {
                RadioHost.openMainScreen(context, Boolean.FALSE.equals(wantRadio) ? 1 : (Boolean.TRUE.equals(wantRadio) ? 0 : -1));
                completion.accept(err("Không tìm thấy kênh \"" + rawQuery + "\". Đã mở Radio & Tivi Meridian để bạn chọn."));
                return;
            }
            if (chosen.sources.isEmpty()) {
                completion.accept(err(chosen.name + " chưa có nguồn phát."));
                return;
            }
            String bgNote = playWithRecordingSafety(context, chosen);
            String kindLabel = chosen.radio ? "kênh Radio " : "kênh Truyền hình ";
            completion.accept(ok("Đang mở " + kindLabel + chosen.name + bgNote + ".", chosen.name));
        } catch (Throwable t) {
            completion.accept(err("Không mở được kênh: " + t.getMessage()));
        }
    }

    private static void handleScheduleQuery(Context context, String rawQuery, int dayOffset, Consumer<String> completion) {
        try {
            String parsed = BroadcastVoice.INSTANCE.schedule(rawQuery);
            String channelName = (parsed != null && !parsed.isEmpty()) ? parsed : rawQuery.trim();
            if (channelName.isEmpty()) {
                RadioEngine engine = RadioEngine.get(context);
                if (engine.hasListening() && engine.listening().channel != null) {
                    channelName = engine.listening().channel.name;
                }
            }
            if (channelName.isEmpty()) {
                completion.accept(err("Bạn muốn xem lịch phát sóng của kênh Tivi hay Radio nào?"));
                return;
            }
            String canonical = BroadcastVoice.INSTANCE.channelIdentity(channelName);
            String lookupName = canonical != null ? canonical : channelName;
            List<EpgGuide.Programme> dayList = loadScheduleForDay(context, lookupName, dayOffset);
            long now = System.currentTimeMillis();
            EpgGuide.Programme current = null;
            List<String> upcoming = new ArrayList<>();
            JSONArray full = new JSONArray();
            for (EpgGuide.Programme p : dayList) {
                String lbl = EpgGuide.INSTANCE.label(p, false);
                full.put(lbl);
                if (dayOffset == 0 && p.getStart() <= now && now < p.getStop()) {
                    current = p;
                } else if ((dayOffset != 0 || p.getStart() > now) && upcoming.size() < 6) {
                    upcoming.add(lbl);
                }
            }
            String dayTitle = dayOffset == 0 ? "hôm nay" : (dayOffset == 1 ? "ngày mai" : (dayOffset == -1 ? "hôm qua" : "ngày " + OfficialEpg.INSTANCE.day(System.currentTimeMillis()).plusDays(dayOffset)));
            StringBuilder sb = new StringBuilder();
            if (current != null) {
                sb.append(lookupName).append(" đang phát: ").append(EpgGuide.INSTANCE.label(current, false)).append(". ");
            }
            if (!upcoming.isEmpty()) {
                sb.append(dayOffset == 0 ? "Tiếp theo: " : ("Lịch " + lookupName + " " + dayTitle + ": "))
                        .append(TextUtils.join("; ", upcoming)).append(".");
            } else if (sb.length() == 0) {
                sb.append("Hiện chưa có dữ liệu lịch phát sóng ").append(dayTitle).append(" cho ").append(lookupName).append(".");
            }
            completion.accept(ok(sb.toString().trim(), full));
        } catch (Throwable t) {
            completion.accept(err("Không tra cứu được lịch phát sóng: " + t.getMessage()));
        }
    }

    private static void handleSearchEpg(Context context, String rawQuery, int dayOffset, Consumer<String> completion) {
        try {
            if (rawQuery == null || rawQuery.trim().isEmpty()) {
                completion.accept(err("Bạn muốn tìm chương trình gì trên Tivi và Radio?"));
                return;
            }
            String norm = SearchText.INSTANCE.normalize(rawQuery);
            String[] majorChannels = {"VTV1", "VTV2", "VTV3", "VTV5", "HTV7", "HTV9", "THVL1", "VOV1", "VOV2", "VOV3"};
            long now = System.currentTimeMillis();
            List<String> hits = new ArrayList<>();
            JSONArray arr = new JSONArray();
            for (String chName : majorChannels) {
                List<EpgGuide.Programme> progs = loadScheduleForDay(context, chName, dayOffset);
                for (EpgGuide.Programme p : progs) {
                    if (dayOffset == 0 && p.getStop() <= now) continue;
                    String titleNorm = SearchText.INSTANCE.normalize(p.getTitle() + " " + p.getDescription());
                    if (titleNorm.contains(norm)) {
                        String line = chName + " — " + EpgGuide.INSTANCE.label(p, false);
                        hits.add(line);
                        arr.put(line);
                        if (hits.size() >= 10) break;
                    }
                }
                if (hits.size() >= 10) break;
            }
            if (hits.isEmpty()) {
                completion.accept(ok("Không tìm thấy chương trình khớp \"" + rawQuery + "\" trên các kênh chính.", arr));
                return;
            }
            completion.accept(ok("Tìm thấy " + hits.size() + " chương trình khớp \"" + rawQuery + "\": " + TextUtils.join("; ", hits) + ".", arr));
        } catch (Throwable t) {
            completion.accept(err("Không tìm được trong lịch phát sóng: " + t.getMessage()));
        }
    }

    private static List<EpgGuide.Programme> loadScheduleForDay(Context context, String lookupName, int dayOffset) {
        LocalDate date = OfficialEpg.INSTANCE.day(System.currentTimeMillis()).plusDays(dayOffset);
        List<String> rawUrls = new ArrayList<>(OfficialEpg.INSTANCE.sources(lookupName, lookupName, date));
        rawUrls.add(EpgRepository.defaultSource);
        List<String> prioritized = EpgLoadPolicy.INSTANCE.prioritize(rawUrls);
        EpgRepository repo = new EpgRepository(new File(context.getCacheDir(), "epg518"), 8, 6);
        List<EpgGuide.Guide> guides = new ArrayList<>();
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        long dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli();
        long dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        try {
            int checked = 0;
            for (String url : prioritized) {
                if (!EpgGuide.INSTANCE.url(url)) continue;
                checked++;
                if (checked > 5) break;
                try {
                    EpgRepository.Snapshot snap = repo.load(OfficialEpg.INSTANCE.forDate(url, date), false);
                    if (snap != null) {
                        guides.add(snap.getGuide());
                        if (!EpgGuide.INSTANCE.selectDay(Collections.singletonList(snap.getGuide()), lookupName, lookupName, dayStart, dayEnd).isEmpty()) {
                            break;
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } finally {
            repo.close();
        }
        if (guides.isEmpty()) return Collections.emptyList();
        return EpgGuide.INSTANCE.selectDay(guides, lookupName, lookupName, dayStart, dayEnd);
    }

    private static void handleFootballQuery(String rawQuery, Consumer<String> completion) {
        try {
            String qText = (rawQuery == null || rawQuery.trim().isEmpty()) ? "trận bóng đá trực tiếp hôm nay" : rawQuery.trim();
            BroadcastVoice.FootballQuery fq = BroadcastVoice.INSTANCE.football(qText);
            if (fq == null) {
                fq = new BroadcastVoice.FootballQuery(qText, null, false);
            }
            List<FootballCatalog.Match> all = fetchLiveFootballMatches();
            List<FootballCatalog.Match> matched = BroadcastVoice.INSTANCE.matches(all, fq);
            if (matched.isEmpty() && fq.getLiveOnly()) {
                matched = BroadcastVoice.INSTANCE.matches(all, new BroadcastVoice.FootballQuery(fq.getQuery(), fq.getProvider(), false));
            }
            if (matched.isEmpty()) {
                completion.accept(ok("Hiện chưa có trận bóng đá trực tiếp nào khớp yêu cầu \"" + qText + "\".", new JSONArray()));
                return;
            }
            StringBuilder sb = new StringBuilder();
            JSONArray arr = new JSONArray();
            int limit = Math.min(matched.size(), 5);
            sb.append("Tìm thấy ").append(matched.size()).append(" trận bóng đá. ");
            SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
            hm.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
            for (int i = 0; i < limit; i++) {
                FootballCatalog.Match m = matched.get(i);
                arr.put(m.label());
                sb.append(i + 1).append(". ").append(m.getPhase().getLabel()).append(": ").append(m.getTitle());
                if (!m.getScore().isEmpty()) sb.append(", ").append(m.getScore());
                if (m.getStartMs() > 0) sb.append(" lúc ").append(hm.format(new Date(m.getStartMs())));
                if (!m.getLeague().isEmpty()) sb.append(" (").append(m.getLeague()).append(")");
                sb.append(". ");
            }
            completion.accept(ok(sb.toString().trim(), arr));
        } catch (Throwable t) {
            completion.accept(err("Không tải được danh sách bóng đá: " + t.getMessage()));
        }
    }

    private static void handlePlayFootball(Context context, String rawQuery, Consumer<String> completion) {
        try {
            List<FootballCatalog.Match> all = fetchLiveFootballMatches();
            if (all.isEmpty()) {
                completion.accept(err("Hiện chưa có trận bóng đá trực tiếp nào."));
                return;
            }
            FootballCatalog.Match chosen = null;
            if (rawQuery != null && !rawQuery.trim().isEmpty()) {
                BroadcastVoice.FootballQuery fq = BroadcastVoice.INSTANCE.football(rawQuery);
                if (fq == null) fq = new BroadcastVoice.FootballQuery(rawQuery, null, false);
                List<FootballCatalog.Match> matched = BroadcastVoice.INSTANCE.matches(all, fq);
                if (!matched.isEmpty()) chosen = matched.get(0);
            }
            if (chosen == null) chosen = all.get(0);
            List<ChannelCatalog.Source> sources = new ArrayList<>();
            for (FootballCatalog.Commentator blv : chosen.getCommentators()) {
                for (FootballCatalog.Stream st : blv.getStreams()) {
                    sources.add(new ChannelCatalog.Source(st.getUrl(), blv.getName() + " - " + st.getLabel(), new HashMap<>(), ""));
                }
            }
            if (sources.isEmpty()) {
                completion.accept(err("Trận " + chosen.getTitle() + " hiện chưa có luồng phát âm thanh."));
                return;
            }
            ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                    chosen.getKey(), chosen.getTitle(), false, "Bóng đá trực tiếp",
                    sources, "", Collections.emptyList(), "football");
            String bgNote = playWithRecordingSafety(context, ch);
            completion.accept(ok("Đang mở trận bóng đá: " + chosen.getTitle() + bgNote + ".", chosen.getTitle()));
        } catch (Throwable t) {
            completion.accept(err("Không mở được trận bóng đá: " + t.getMessage()));
        }
    }

    private static void handlePlayReplay(Context context, String rawQuery, String channelQuery, int dayOffset, Consumer<String> completion) {
        try {
            // 1. Nếu người dùng chỉ định tên kênh (vd: nghe lại Thời sự trên VOV1 hôm nay/hôm qua), ưu tiên tìm bản nghe lại trong EPG
            if (channelQuery != null && !channelQuery.isEmpty()) {
                String canonical = BroadcastVoice.INSTANCE.channelIdentity(channelQuery);
                String lookupName = canonical != null ? canonical : channelQuery;
                List<EpgGuide.Programme> dayList = loadScheduleForDay(context, lookupName, dayOffset);
                long now = System.currentTimeMillis();
                String norm = SearchText.INSTANCE.normalize(rawQuery == null ? "" : rawQuery);
                EpgGuide.Programme chosenProg = null;
                for (int i = dayList.size() - 1; i >= 0; i--) {
                    EpgGuide.Programme p = dayList.get(i);
                    if (!Replay.INSTANCE.available(p, now)) continue;
                    if (norm.isEmpty() || SearchText.INSTANCE.normalize(p.getTitle()).contains(norm)) {
                        chosenProg = p;
                        break;
                    }
                }
                if (chosenProg != null) {
                    List<String> urls = Replay.resolve(chosenProg);
                    if (!urls.isEmpty()) {
                        List<ChannelCatalog.Source> srcs = new ArrayList<>();
                        for (String u : urls) srcs.add(new ChannelCatalog.Source(u, "Nghe lại", new HashMap<>(), ""));
                        ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                                RadioSession.REPLAY + lookupName + ":" + chosenProg.getStart(),
                                chosenProg.getTitle(), true, lookupName, srcs, "", Collections.emptyList(), "replay");
                        String bgNote = playWithRecordingSafety(context, ch);
                        completion.accept(ok("Đang mở nghe lại: " + chosenProg.getTitle() + " (" + lookupName + ")" + bgNote + ".", chosenProg.getTitle()));
                        return;
                    }
                }
                completion.accept(err("Chưa có bản nghe lại cho chương trình \"" + rawQuery + "\" trên " + lookupName + "."));
                return;
            }
            // 2. Nghe lại chuyên mục Podcast VOV/VOH nổi bật
            List<Replay.FeaturedShow> shows = Replay.featuredShows();
            if (rawQuery == null || rawQuery.trim().isEmpty()) {
                JSONArray arr = new JSONArray();
                List<String> names = new ArrayList<>();
                for (Replay.FeaturedShow s : shows) {
                    String label = s.getTitle() + " (" + s.getStation() + ")";
                    arr.put(label);
                    names.add(label);
                }
                completion.accept(ok("Các chuyên mục Nghe lại & Podcast VOV/VOH: " + TextUtils.join(", ", names) + ".", arr));
                return;
            }
            String norm = SearchText.INSTANCE.normalize(rawQuery);
            Replay.FeaturedShow chosen = null;
            for (Replay.FeaturedShow s : shows) {
                if (SearchText.INSTANCE.normalize(s.getTitle()).contains(norm)
                        || SearchText.INSTANCE.normalize(s.getStation()).contains(norm)
                        || norm.contains(SearchText.INSTANCE.normalize(s.getTitle()))) {
                    chosen = s;
                    break;
                }
            }
            if (chosen == null) chosen = shows.get(0);
            List<Replay.Episode> eps = Replay.loadShowEpisodes(chosen);
            if (eps.isEmpty()) {
                completion.accept(err("Chưa tải được danh sách tập mới của " + chosen.getTitle() + "."));
                return;
            }
            Replay.Episode ep = eps.get(0);
            List<String> urls = Replay.resolveEpisodeAudio(ep);
            if (urls.isEmpty()) {
                completion.accept(err("Chưa tìm thấy tệp âm thanh cho tập " + ep.getTitle() + "."));
                return;
            }
            List<ChannelCatalog.Source> srcs = new ArrayList<>();
            for (String u : urls) srcs.add(new ChannelCatalog.Source(u, chosen.getStation(), new HashMap<>(), ""));
            ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                    RadioSession.REPLAY + chosen.getId() + ":" + ep.getTitle().hashCode(),
                    ep.getTitle(), true, chosen.getStation(), srcs, "", Collections.emptyList(), "replay");
            String bgNote = playWithRecordingSafety(context, ch);
            completion.accept(ok("Đang mở nghe lại: " + ep.getTitle() + " (" + chosen.getStation() + ")" + bgNote + ".", ep.getTitle()));
        } catch (Throwable t) {
            completion.accept(err("Không mở được bản nghe lại: " + t.getMessage()));
        }
    }

    /** Tải nhanh danh sách trận bóng đá từ các nguồn công khai đã được FootballCatalog phân tích an toàn. */
    static List<FootballCatalog.Match> fetchLiveFootballMatches() {
        List<FootballCatalog.Match> out = new ArrayList<>();
        String[] chuoiEndpoints = {
                "https://api.chuoichien.com/api/matches?sport=football&page=1",
                "https://chuoichien.com/api/matches?sport=football&page=1"
        };
        for (String url : chuoiEndpoints) {
            try {
                String body = PublicHttp.INSTANCE.text(url, null, null);
                List<FootballCatalog.Match> parsed = FootballCatalog.INSTANCE.parseChuoi(body);
                if (!parsed.isEmpty()) {
                    out.addAll(parsed);
                    break;
                }
            } catch (Throwable ignored) {}
        }
        return FootballCatalog.INSTANCE.sorted(out);
    }

    /**
     * Tải toàn bộ danh sách kênh cả Tivi (VTV1, VTV3, HTV, THVL, ON Sports...) lẫn Radio (VOV, VOH, đài tỉnh):
     * ưu tiên Yêu thích -> Gần đây -> Kênh tự thêm/APtv -> Kho Radio chuẩn -> Toàn bộ danh sách M3U Tivi/Radio
     * (đọc từ bộ đệm catalog/ trước, tự tải trực tuyến nếu máy chưa có bộ đệm).
     */
    static List<ChannelCatalog.Channel> loadFullCatalog(Context context, boolean fetchIfMissing) {
        Map<String, ChannelCatalog.Channel> merged = new LinkedHashMap<>();
        for (ChannelCatalog.Channel c : Favorites.load(context)) merged.put(c.key, c);
        for (ChannelCatalog.Channel c : RecentChannels.load(context)) merged.putIfAbsent(c.key, c);
        SharedPreferences prefs = context.getSharedPreferences("RadioAppPrefs", Context.MODE_PRIVATE);
        addCustomFromPrefs(prefs, "custom_radio", true, "Kênh của tôi", "custom", merged);
        addCustomFromPrefs(prefs, "custom_stations", false, "Kênh của tôi", "custom", merged);
        addCustomFromPrefs(prefs, "aptv_stations", false, "APtv", "aptv", merged);
        try {
            List<List<ChannelCatalog.Entry>> lists = new ArrayList<>();
            lists.add(ChannelCatalog.official());
            File dir = new File(context.getFilesDir(), "catalog");
            for (Pair<String, String> p : ChannelCatalog.playlists()) {
                String body = readOrFetchCatalog(dir, p.getFirst(), p.getSecond(), fetchIfMissing);
                if (!body.isEmpty()) {
                    lists.add(ChannelCatalog.parse(body, p.getSecond(), p.getFirst()));
                }
            }
            String browser = readFileUtf8(new File(dir, "radiobrowser.txt"));
            if (!browser.isEmpty()) {
                lists.add(ChannelCatalog.radioBrowser(browser, Collections.emptyList()));
            }
            lists.add(ChannelCatalog.supplemental());
            for (ChannelCatalog.Channel c : LicensedSportsCatalog.attach(context, ChannelCatalog.build(lists))) {
                ChannelCatalog.Channel saved = merged.get(c.key);
                if (saved == null) {
                    merged.put(c.key, c);
                } else if (!c.sources.isEmpty()) {
                    List<ChannelCatalog.Source> sources = new ArrayList<>(c.sources);
                    for (ChannelCatalog.Source source : saved.sources) {
                        if ("custom".equals(saved.origin) || ChannelCatalog.USER.equals(source.server)) {
                            boolean exists = false;
                            for (ChannelCatalog.Source current : sources) {
                                if (current.url.equals(source.url) && current.resolveId.equals(source.resolveId)) {
                                    exists = true; break;
                                }
                            }
                            if (!exists) sources.add(source);
                        }
                    }
                    merged.put(c.key, c.withSources(sources));
                }
            }
        } catch (Throwable ignored) {}
        return new ArrayList<>(merged.values());
    }

    private static String readOrFetchCatalog(File dir, String name, String url, boolean fetchIfMissing) {
        File file = new File(dir, name.replaceAll("[^A-Za-z0-9]+", "_") + ".txt");
        String cached = readFileUtf8(file);
        if (!cached.isEmpty()) return cached;
        if (!fetchIfMissing || url == null || url.isEmpty()) return "";
        try {
            String fetched = PublicHttp.INSTANCE.text(url, null, null);
            if (fetched != null && !fetched.isEmpty()) {
                if (!dir.exists()) dir.mkdirs();
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(fetched.getBytes(StandardCharsets.UTF_8));
                } catch (Throwable ignored) {}
                return fetched;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static String readFileUtf8(File file) {
        if (file == null || !file.exists() || file.length() <= 0) return "";
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) Math.min(file.length(), 4 * 1024 * 1024)];
            int read = 0;
            while (read < data.length) {
                int n = in.read(data, read, data.length - read);
                if (n < 0) break;
                read += n;
            }
            return new String(data, 0, read, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void addCustomFromPrefs(SharedPreferences prefs, String prefKey, boolean radio, String group, String origin, Map<String, ChannelCatalog.Channel> out) {
        try {
            JSONArray arr = new JSONArray(prefs.getString(prefKey, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String name = o.optString("name", "").trim();
                String url = o.optString("url", "").trim();
                if (name.isEmpty() || url.isEmpty() || ExcludedRadioChannels.contains(name, radio)) continue;
                String key = ChannelCatalog.key(name, radio);
                out.putIfAbsent(key, new ChannelCatalog.Channel(
                        key, name, radio, group,
                        Collections.singletonList(new ChannelCatalog.Source(url, group, new HashMap<>(), "")),
                        "", Collections.emptyList(), origin));
            }
        } catch (Throwable ignored) {}
    }

    private static ChannelCatalog.Channel findChannelAnywhere(Context context, String query, Boolean wantRadio) {
        ChannelCatalog.Channel found = matchInPool(loadFullCatalog(context, false), query, wantRadio);
        if (found != null && !found.sources.isEmpty()) return found;
        ChannelCatalog.Channel refreshed = matchInPool(loadFullCatalog(context, true), query, wantRadio);
        return refreshed == null ? found : refreshed;
    }

    /** Chuẩn hóa từ đồng nghĩa tiếng Việt cho tham số action/scope/type khi người dùng hoặc trợ lý nói tự nhiên. */
    static String normalizeAction(String raw, String defVal) {
        String s = SearchText.INSTANCE.normalize(raw == null ? "" : raw);
        if (s.isEmpty()) return defVal;
        if (s.equals("list") || s.equals("xem") || s.equals("danh sach") || s.equals("xem danh sach") || s.equals("liet ke")) return "list";
        if (s.equals("add") || s.equals("them") || s.equals("dat") || s.equals("tao")) return "add";
        if (s.equals("add_aptv") || s.equals("aptv") || s.equals("them aptv")) return "add_aptv";
        if (s.equals("delete") || s.equals("remove") || s.equals("cancel") || s.equals("xoa") || s.equals("huy") || s.equals("bo")) return "delete";
        if (s.equals("play") || s.equals("nghe") || s.equals("mo") || s.equals("phat") || s.equals("chay")) return "play";
        if (s.equals("pause") || s.equals("tam dung") || s.equals("dung lai") || s.equals("ngung")) return "pause";
        if (s.equals("stop") || s.equals("dung") || s.equals("dung han") || s.equals("tat di")) return "stop";
        if (s.equals("next") || s.equals("tiep") || s.equals("ke tiep") || s.equals("sau") || s.equals("tiep theo")) return "next";
        if (s.equals("previous") || s.equals("prev") || s.equals("truoc") || s.equals("lui") || s.equals("quay lai")) return "previous";
        if (s.equals("enable") || s.equals("bat") || s.equals("mo lai")) return "enable";
        if (s.equals("disable") || s.equals("tat") || s.equals("tam tat")) return "disable";
        if (s.equals("unhide") || s.equals("hien lai") || s.equals("khoi phuc")) return "unhide";
        return s;
    }

    static String normalizeScope(String raw, String defVal) {
        String s = SearchText.INSTANCE.normalize(raw == null ? "" : raw);
        if (s.isEmpty()) return defVal;
        if (s.equals("tv") || s.equals("tivi") || s.equals("truyen hinh") || s.equals("kenh tivi")) return "tv";
        if (s.equals("radio") || s.equals("dai") || s.equals("phat thanh") || s.equals("kenh radio")) return "radio";
        if (s.equals("favorites") || s.equals("fav") || s.equals("yeu thich")) return "favorites";
        if (s.equals("recent") || s.equals("gan day") || s.equals("vua nghe") || s.equals("lich su")) return "recent";
        if (s.equals("groups") || s.equals("nhom") || s.equals("danh muc") || s.equals("the loai")) return "groups";
        if (s.equals("all") || s.equals("tat ca")) return "all";
        return s;
    }

    static ChannelCatalog.Channel matchInPool(List<ChannelCatalog.Channel> pool, String query, Boolean wantRadio) {
        if (query != null && !Boolean.FALSE.equals(wantRadio) && ExcludedRadioChannels.contains(query, true)) return null;
        if (pool.isEmpty()) return null;
        List<ChannelCatalog.Channel> filtered = wantRadio == null ? pool : filterByRadio(pool, wantRadio);
        if (filtered.isEmpty()) filtered = pool;
        if (query == null || query.trim().isEmpty()) return filtered.get(0);
        String spoken = BroadcastVoice.INSTANCE.normalizeSpokenChannel(query);
        for (ChannelCatalog.Channel ch : filtered) {
            if (ch.key.equals(ChannelCatalog.key(query, ch.radio))
                    || ch.key.equals(ChannelCatalog.key(spoken, ch.radio))) return ch;
        }
        for (ChannelCatalog.Channel ch : filtered) {
            if (BroadcastVoice.INSTANCE.channelMatches(ch.name, ch.epgId == null ? "" : ch.epgId, spoken)) {
                return ch;
            }
        }
        String norm = SearchText.INSTANCE.normalize(spoken);
        String compact = norm.replace(" ", "");
        for (ChannelCatalog.Channel ch : filtered) {
            String cn = SearchText.INSTANCE.normalize(ch.name);
            if (cn.equals(norm) || cn.replace(" ", "").equals(compact)) return ch;
        }
        for (ChannelCatalog.Channel ch : filtered) {
            String cn = SearchText.INSTANCE.normalize(ch.name);
            if (cn.contains(norm) || cn.replace(" ", "").contains(compact)) return ch;
        }
        // Chịu lỗi gõ/nhận dạng giọng nói nhẹ (Levenshtein <= 1 cho tên ngắn, <= 2 cho tên dài >= 6 ký tự)
        // Tránh nhầm giữa hai mã kênh khác họ hoặc khác số (ví dụ VOV1 vs VTV1, VTV2 vs VTV3)
        ChannelCatalog.Channel best = null;
        int bestDist = Integer.MAX_VALUE;
        int maxAllowed = compact.length() >= 6 ? 2 : 1;
        String qLetters = compact.replaceAll("[0-9]+", "");
        String qDigits = compact.replaceAll("[^0-9]+", "");
        for (ChannelCatalog.Channel ch : filtered) {
            String cc = SearchText.INSTANCE.normalize(ch.name).replace(" ", "");
            if (!qDigits.isEmpty()) {
                String cDigits = cc.replaceAll("[^0-9]+", "");
                String qDedup = qDigits.replaceAll("(.)\\1+", "$1");
                String cDedup = cDigits.replaceAll("(.)\\1+", "$1");
                if (!qDedup.equals(cDedup)) continue;
                String cLetters = cc.replaceAll("[0-9]+", "");
                if (qLetters.length() <= 4 && cLetters.length() <= 4 && !qLetters.equals(cLetters)) continue;
            }
            int d = levenshtein(compact, cc);
            if (d <= maxAllowed && d < bestDist) {
                bestDist = d;
                best = ch;
            }
        }
        return best;
    }

    static int levenshtein(String a, String b) {
        if (a.equals(b)) return 0;
        if (a.isEmpty()) return b.length();
        if (b.isEmpty()) return a.length();
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = curr; curr = tmp;
        }
        return prev[b.length()];
    }

    private static JSONObject parseJson(String arguments) {
        if (arguments == null || arguments.trim().isEmpty()) return new JSONObject();
        try {
            return new JSONObject(arguments);
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static String parseStringArg(String arguments, String key) {
        if (arguments == null || arguments.trim().isEmpty()) return "";
        try {
            return new JSONObject(arguments).optString(key, "").trim();
        } catch (Throwable ignored) {
            return arguments.trim();
        }
    }

    private static int parseIntArg(String arguments, String key, int defVal) {
        if (arguments == null || arguments.trim().isEmpty()) return defVal;
        try {
            return new JSONObject(arguments).optInt(key, defVal);
        } catch (Throwable ignored) {
            try { return Integer.parseInt(arguments.trim()); } catch (Throwable e) { return defVal; }
        }
    }
}
