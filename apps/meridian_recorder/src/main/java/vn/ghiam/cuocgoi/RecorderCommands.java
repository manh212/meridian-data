package vn.ghiam.cuocgoi;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import java.util.List;
import org.json.JSONObject;

/**
 * Exposes all Meridian Recorder actions as native Meridian screen reader commands via
 * {@link PluginCommandHost}.
 */
@Keep
public final class RecorderCommands {
    private RecorderCommands() {}

    @Keep public static final class ToggleAudio implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "toggle_audio"); }
    }
    @Keep public static final class ToggleCallRecording implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "toggle_call_recording"); }
    }
    @Keep public static final class StopRecording implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "stop_recording"); }
    }
    @Keep public static final class PauseResume implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "pause_resume"); }
    }
    @Keep public static final class QuickRecord implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "quick_record"); }
    }
    @Keep public static final class QuickStart implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "quick_start"); }
    }
    @Keep public static final class CycleRecorder implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "cycle_recorder"); }
    }
    @Keep public static final class RecordScreen implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "record_screen"); }
    }
    @Keep public static final class RecordCamera implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "record_camera"); }
    }
    @Keep public static final class RecordCombined implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "record_combined"); }
    }
    @Keep public static final class ToggleAutoCall implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "toggle_auto_call"); }
    }
    @Keep public static final class ReadStatus implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "read_status"); }
    }
    @Keep public static final class PlayLatest implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "play_latest"); }
    }
    @Keep public static final class PlaybackToggle implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "playback_toggle"); }
    }
    @Keep public static final class PlaybackRewind implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "playback_rewind"); }
    }
    @Keep public static final class PlaybackForward implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "playback_forward"); }
    }
    @Keep public static final class PlaybackNext implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "playback_next"); }
    }
    @Keep public static final class PlaybackPrevious implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "playback_previous"); }
    }
    @Keep public static final class SwitchAudioOutput implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "switch_audio_output"); }
    }
    @Keep public static final class SaveLatestToEditor implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "save_latest_to_editor"); }
    }
    @Keep public static final class PlaybackSkipSilence implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "playback_skip_silence"); }
    }
    @Keep public static final class MarkStartA implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "mark_start_a"); }
    }
    @Keep public static final class MarkEndB implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "mark_end_b"); }
    }
    @Keep public static final class TrimKeepAB implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "trim_keep_ab"); }
    }
    @Keep public static final class TrimRemoveAB implements PluginCommandHost {
        @Override public String execute(Context c, String f, String clip) { return executeAndDescribe(c, "trim_remove_ab"); }
    }

    @Keep
    public static boolean dispatch(Context context, String commandId) {
        if ("call_session_api".equals(commandId)) return true;
        if ("stop_phone_call_recording".equals(commandId)) {
            startServiceIntent(context, new Intent(context, RecordService.class)
                    .setAction(RecordService.STOP).putExtra("only_call", true));
            return true;
        }
        if ("call_recording_ready".equals(commandId)) {
            return RecordService.callReady && RecordService.recording && !RecordService.paused
                    && "call".equals(RecordService.activeKind);
        }
        if ("call_recording_session".equals(commandId)) {
            return (RecordService.starting || RecordService.recording) && "call".equals(RecordService.activeKind);
        }
        if ("toggle_call_recording".equals(commandId) && !RecordService.starting && !RecordService.recording
                && !ensureMicrophonePermission(context)) {
            RecorderHostBridge.speak("Chưa có quyền micro, đang mở màn hình cấp quyền", true);
            return false;
        }
        String message = executeAndDescribe(context, commandId);
        if (message != null && !message.isEmpty()) {
            RecorderHostBridge.speak(message, true);
            return true;
        }
        return false;
    }

    private static boolean ensureMicrophonePermission(Context context) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        RecorderHostBridge.launchPluginActivity(context, new Intent(context, PermissionSetupActivity.class));
        return false;
    }

    static String executeAndDescribe(Context context, String commandId) {
        if (context == null || commandId == null) {
            return null;
        }
        RecorderInit.ensureInitialized(context);
        if (!ReaderAccess.enabled(context)) {
            switch (commandId) {
                case "toggle_audio":
                case "toggle_call_recording":
                    if (!RecordService.recording && !RecordService.starting) return ReaderAccess.MESSAGE;
                    break; // already active means STOP
                case "toggle_auto_call":
                    if (!RecordService.armed) return ReaderAccess.MESSAGE;
                    break;
                case "quick_record": case "quick_start": case "cycle_recorder":
                case "record_screen": case "record_camera": case "record_combined":
                case "trim_keep_ab": case "trim_remove_ab": return ReaderAccess.MESSAGE;
            }
        }
        switch (commandId) {
            case "toggle_call_recording":
                if (RecordService.recording || RecordService.starting) {
                    boolean wasCountdown = RecordService.starting;
                    startServiceAction(context, RecordService.STOP);
                    return wasCountdown ? "Đã hủy đếm ngược ghi âm" : "Đang dừng ghi âm cuộc gọi và lưu";
                }
                if (!ensureMicrophonePermission(context)) {
                    return "Chưa có quyền micro, đang mở màn hình cấp quyền";
                }
                startServiceIntent(
                        context,
                        new Intent(context, RecordService.class)
                                .setAction(RecordService.START)
                                .putExtra("automatic", false)
                                .putExtra("kind", "call")
                                .putExtra("label", "Ghi âm cuộc gọi"));
                return "Đang chuẩn bị ghi âm cuộc gọi";
            case "toggle_audio":
                if (RecordService.recording || RecordService.starting) {
                    boolean wasCountdown = RecordService.starting;
                    startServiceAction(context, RecordService.STOP);
                    return wasCountdown ? "Đã hủy đếm ngược ghi âm" : "Đang dừng ghi âm và lưu";
                }
                if (!ensureMicrophonePermission(context)) {
                    return "Chưa có quyền micro, đang mở màn hình cấp quyền";
                }
                startServiceIntent(
                        context,
                        new Intent(context, RecordService.class)
                                .setAction(RecordService.START)
                                .putExtra("kind", "audio")
                                .putExtra("label", "Ghi âm"));
                return "Bắt đầu ghi âm";
            case "stop_recording":
                if (!RecordService.recording && !RecordService.starting) {
                    return "Hiện không có phiên ghi nào đang chạy";
                }
                boolean countdown = RecordService.starting;
                startServiceAction(context, RecordService.STOP);
                return countdown ? "Đã hủy đếm ngược ghi âm" : "Đang dừng ghi âm và lưu";
            case "pause_resume":
                if (RecordService.starting) {
                    return "Đang chuẩn bị ghi, chưa thể tạm dừng";
                }
                if (!RecordService.recording) {
                    return "Hiện không có phiên ghi nào đang chạy";
                }
                boolean willResume = RecordService.paused;
                startServiceAction(context, RecordService.PAUSE);
                return willResume ? "Tiếp tục ghi" : "Đã tạm dừng ghi";
            case "quick_record":
                RecorderHostBridge.launchPluginActivity(
                        context, new Intent(context, QuickRecordActivity.class).setAction("choose_recorder"));
                return null;
            case "quick_start":
                if (!ensureMicrophonePermission(context)) {
                    return "Chưa có quyền micro, đang mở màn hình cấp quyền";
                }
                startServiceAction(context, RecordService.QUICK_START);
                return "Bắt đầu ghi theo chế độ mặc định";
            case "cycle_recorder":
                startServiceAction(context, RecordService.CYCLE_RECORDER);
                return null;
            case "record_screen":
                RecorderHostBridge.launchPluginActivity(
                        context, new Intent(context, QuickRecordActivity.class).setAction("record_choice_1"));
                return null;
            case "record_camera":
                RecorderHostBridge.launchPluginActivity(
                        context, new Intent(context, QuickRecordActivity.class).setAction("record_choice_2"));
                return null;
            case "record_combined":
                RecorderHostBridge.launchPluginActivity(
                        context, new Intent(context, QuickRecordActivity.class).setAction("record_choice_3"));
                return null;
            case "toggle_auto_call":
                if (RecordService.armed) {
                    startServiceAction(context, RecordService.DISARM);
                    return "Đã tắt tự động ghi âm cuộc gọi";
                }
                if (!ensureMicrophonePermission(context)) {
                    return "Chưa có quyền micro, đang mở màn hình cấp quyền";
                }
                startServiceAction(context, RecordService.ARM);
                return "Đã bật tự động ghi âm cuộc gọi";
            case "read_status":
                return statusSummary(context);
            case "play_latest": {
                RecordingStore store = new RecordingStore(context);
                List<JSONObject> items = store.list();
                if (items.isEmpty()) {
                    return "Chưa có bản ghi nào";
                }
                String latestId = items.get(0).optString("id", "");
                RecorderHostBridge.launchPluginActivity(
                        context,
                        new Intent(context, MainActivity.class)
                                .setAction("play_recording")
                                .putExtra("id", latestId));
                return "Mở bản ghi gần nhất: " + items.get(0).optString("title", "Bản ghi");
            }
            case "playback_toggle":
                return PlaybackDock.toggleActive() ? null : "Hiện không có bản ghi nào đang phát";
            case "playback_rewind":
                return PlaybackDock.seekActive(-10000) ? "Lùi 10 giây" : "Hiện không có bản ghi nào đang phát";
            case "playback_forward":
                return PlaybackDock.seekActive(10000) ? "Tới 10 giây" : "Hiện không có bản ghi nào đang phát";
            case "playback_next":
                return PlaybackDock.adjacentActive(1) ? "Bản ghi tiếp theo" : "Không có bản ghi tiếp theo";
            case "playback_previous":
                return PlaybackDock.adjacentActive(-1) ? "Bản ghi trước" : "Không có bản ghi trước";
            case "switch_audio_output":
                return "Đầu ra âm thanh: " + RecorderHostBridge.cycleAudioOutput(context);
            case "playback_skip_silence":
                return PlaybackDock.skipSilenceActive() ? null : "Hiện không có bản ghi nào đang phát";
            case "mark_start_a":
                return PlaybackDock.markStartAActive() ? null : "Hiện không có bản ghi nào đang phát";
            case "mark_end_b":
                return PlaybackDock.markEndBActive() ? null : "Hiện không có bản ghi nào đang phát";
            case "trim_keep_ab":
                return PlaybackDock.trimMarkedActive(false) ? null : "Hiện không có bản ghi nào đang phát";
            case "trim_remove_ab":
                return PlaybackDock.trimMarkedActive(true) ? null : "Hiện không có bản ghi nào đang phát";
            case "save_latest_to_editor": {
                RecordingStore store = new RecordingStore(context);
                List<JSONObject> items = store.list();
                if (items.isEmpty()) {
                    return "Chưa có bản ghi nào";
                }
                JSONObject row = items.get(0);
                String id = row.optString("id", "");
                String title = row.optString("title", "Bản ghi");
                long ms = row.optLong("duration", 0L);
                StringBuilder body = new StringBuilder(title)
                        .append("\nThời lượng: ")
                        .append(String.format(java.util.Locale.US, "%02d:%02d", ms / 60000L, (ms / 1000L) % 60L))
                        .append("\nĐịnh dạng: ")
                        .append(store.extension(id).toUpperCase(java.util.Locale.ROOT));
                String note = row.optString("note", "").trim();
                if (!note.isEmpty()) {
                    body.append("\n\nGhi chú:\n").append(note);
                }
                return RecorderHostBridge.saveToEditorDocument(context, title, body.toString())
                        ? "Đã lưu bản ghi gần nhất sang Trình soạn thảo Meridian"
                        : "Không lưu được sang Trình soạn thảo";
            }
            default:
                return null;
        }
    }

    static String statusSummary(Context context) {
        if (RecordService.starting) {
            return "Đang chuẩn bị ghi";
        }
        if (RecordService.recording) {
            long sec = Math.max(0L, RecordService.durationMs / 1000L);
            String dur = String.format(java.util.Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
            return (RecordService.paused ? "Đang tạm dừng " : "Đang ghi ") + dur;
        }
        return RecordService.armed
                ? "Sẵn sàng tự động ghi âm cuộc gọi"
                : "Máy ghi âm đang chờ";
    }

    private static void startServiceAction(Context context, String action) {
        startServiceIntent(context, new Intent(context, RecordService.class).setAction(action));
    }

    private static void startServiceIntent(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }
}
