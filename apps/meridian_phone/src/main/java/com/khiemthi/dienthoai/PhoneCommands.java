package com.khiemthi.dienthoai;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CallLog;
import android.telecom.Call;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Các lệnh Meridian cho plugin Điện thoại, có thể gắn vào cử chỉ, lệnh giọng nói hoặc Menu Meridian.
 */
public final class PhoneCommands {
    private PhoneCommands() {}

    private static void launch(Context context, Class<?> activityClass) {
        if (context == null) return;
        Intent intent = new Intent()
                .setComponent(new ComponentName(context.getPackageName(), activityClass.getName()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private static String callSpeedDial(Context context, int key) {
        if (context == null) return "Không thể quay số nhanh lúc này";
        SpeedDial.Entry entry = SpeedDial.get(context, String.valueOf(key));
        if (entry == null || entry.number == null || entry.number.isEmpty()) {
            return "Phím tắt " + key + " chưa được gán số";
        }
        if (BlockList.isBlocked(context, entry.number)) {
            return "Số ở phím tắt " + key + " đang bị chặn";
        }
        try {
            SimCards.call(context, entry.number, null);
            return "Đang gọi phím tắt " + key + ": " + entry.label();
        } catch (Throwable e) {
            return "Không thực hiện được cuộc gọi phím tắt " + key;
        }
    }

    public static final class OpenPhone implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            launch(context, MainActivity.class);
            return "Đã mở Điện thoại";
        }
    }

    /** No longer registered. Old gesture bindings must not start a second voice dialer. */
    @Deprecated
    public static final class VoiceDial implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            return "Hãy dùng Trợ lý Meridian để gọi điện bằng giọng nói.";
        }
    }

    public static final class ToggleCallRecording implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            return MeridianRecorderBridge.toggleCallRecording(context, CallManager.primary());
        }
    }

    public static final class StartSos implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (context == null) return "Không thể kích hoạt SOS lúc này";
            if (SosService.running) {
                SosService.stop(context);
                return "Đã dừng gọi khẩn cấp SOS";
            }
            SosService.start(context, "lệnh Meridian");
            return "Đang kích hoạt gọi khẩn cấp SOS";
        }
    }

    // ---------- Lệnh đọc nhanh cuộc gọi nhỡ & gọi lại một chạm ----------

    public static final class ReadMissedCalls implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (context == null) return "Không kiểm tra được cuộc gọi nhỡ";
            if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                return "Chưa cấp quyền đọc nhật ký cuộc gọi cho Meridian";
            }
            List<MissedCalls.Entry> fresh = MissedCalls.list(context, true, 50);
            if (!fresh.isEmpty()) {
                MissedCalls.Entry latest = fresh.get(0);
                String who = latest.who();
                if (latest.name.isEmpty()) {
                    String note = CallerNotes.get(context, latest.number);
                    if (!note.isEmpty()) who = note;
                }
                return "Bạn có " + fresh.size() + " cuộc gọi nhỡ mới, gần nhất từ " + who + " lúc " + MissedCalls.when(latest.date);
            }
            List<MissedCalls.Entry> all = MissedCalls.list(context, false, 1);
            if (all.isEmpty()) return "Bạn không có cuộc gọi nhỡ nào";
            MissedCalls.Entry latest = all.get(0);
            String who = latest.who();
            if (latest.name.isEmpty()) {
                String note = CallerNotes.get(context, latest.number);
                if (!note.isEmpty()) who = note;
            }
            return "Không có cuộc gọi nhỡ mới. Cuộc gọi nhỡ gần nhất từ " + who + " lúc " + MissedCalls.when(latest.date);
        }
    }

    public static final class CallBackLastMissed implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (context == null) return "Không thể gọi lại lúc này";
            if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                return "Chưa cấp quyền đọc nhật ký cuộc gọi cho Meridian";
            }
            List<MissedCalls.Entry> list = MissedCalls.list(context, true, 1);
            if (list.isEmpty()) list = MissedCalls.list(context, false, 1);
            if (list.isEmpty()) return "Không có cuộc gọi nhỡ nào để gọi lại";
            MissedCalls.Entry latest = list.get(0);
            if (latest.number.isEmpty()) return "Cuộc gọi nhỡ gần nhất là số ẩn, không thể gọi lại";
            if (BlockList.isBlocked(context, latest.number)) return "Số gọi nhỡ gần nhất đang bị chặn";
            String who = latest.who();
            if (latest.name.isEmpty()) {
                String note = CallerNotes.get(context, latest.number);
                if (!note.isEmpty()) who = note;
            }
            try {
                SimCards.call(context, latest.number, null);
                return "Đang gọi lại người gọi nhỡ gần nhất: " + who;
            } catch (Throwable e) {
                return "Không gọi lại được cho " + who;
            }
        }
    }

    // ---------- Lệnh gọi lại số gần nhất & quay số nhanh 1–9 ----------

    public static final class RedialLast implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (context == null) return "Không thể gọi lại lúc này";
            if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                return "Chưa cấp quyền đọc nhật ký cuộc gọi cho Meridian";
            }
            String number = "";
            String name = "";
            String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME};
            try (Cursor cur = context.getContentResolver().query(
                    CallLog.Calls.CONTENT_URI, cols,
                    CallLog.Calls.TYPE + "=" + CallLog.Calls.OUTGOING_TYPE,
                    null, CallLog.Calls.DATE + " DESC")) {
                if (cur != null && cur.moveToFirst()) {
                    number = cur.getString(0) == null ? "" : cur.getString(0).trim();
                    name = cur.getString(1) == null ? "" : cur.getString(1).trim();
                }
            } catch (Throwable ignored) {}
            if (number.isEmpty()) {
                try (Cursor cur = context.getContentResolver().query(
                        CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")) {
                    if (cur != null && cur.moveToFirst()) {
                        number = cur.getString(0) == null ? "" : cur.getString(0).trim();
                        name = cur.getString(1) == null ? "" : cur.getString(1).trim();
                    }
                } catch (Throwable ignored) {}
            }
            if (number.isEmpty()) return "Không có số gần nhất để gọi lại";
            if (BlockList.isBlocked(context, number)) return "Số gần nhất đang bị chặn";
            if (name.isEmpty()) name = CallManager.lookupName(context, number);
            if (name.isEmpty()) name = CallerNotes.get(context, number);
            String who = name.isEmpty() ? PhoneNumbers.pretty(number) : name;
            try {
                SimCards.call(context, number, null);
                return "Đang gọi lại số gần nhất: " + who;
            } catch (Throwable e) {
                return "Không gọi lại được cho " + who;
            }
        }
    }

    public static final class SpeedDial1 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 1); }
    }
    public static final class SpeedDial2 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 2); }
    }
    public static final class SpeedDial3 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 3); }
    }
    public static final class SpeedDial4 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 4); }
    }
    public static final class SpeedDial5 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 5); }
    }
    public static final class SpeedDial6 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 6); }
    }
    public static final class SpeedDial7 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 7); }
    }
    public static final class SpeedDial8 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 8); }
    }
    public static final class SpeedDial9 implements PluginCommandHost {
        @Override public String execute(Context c, String f, String cb) { return callSpeedDial(c, 9); }
    }

    // ---------- Các lệnh thao tác nhanh trong cuộc gọi (dùng cho Menu ngữ cảnh Meridian) ----------

    public static final class ToggleSpeaker implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!CallManager.hasCalls()) return "Hiện không có cuộc gọi nào";
            boolean next = !CallManager.speakerOn();
            CallManager.setSpeaker(next);
            CallManager.postChanged();
            return next ? "Đã bật loa ngoài" : "Đã tắt loa ngoài";
        }
    }

    public static final class ToggleMute implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!CallManager.hasCalls()) return "Hiện không có cuộc gọi nào";
            boolean next = !CallManager.muted();
            CallManager.setMuted(next);
            CallManager.postChanged();
            return next ? "Đã tắt micrô" : "Đã bật micrô";
        }
    }

    public static final class ReadCallStatus implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            Call c = CallManager.primary();
            if (c == null) return "Hiện không có cuộc gọi nào";
            String who = CallManager.title(context, c);
            int st = CallManager.state(c);
            StringBuilder sb = new StringBuilder();
            if (st == Call.STATE_RINGING) {
                sb.append("Cuộc gọi đến từ ").append(who);
            } else if (st == Call.STATE_ACTIVE) {
                long at = CallManager.connectedAt(c);
                long sec = at == 0 ? 0 : Math.max(0, (System.currentTimeMillis() - at) / 1000);
                sb.append("Đang nói chuyện với ").append(who).append(", thời lượng ").append(PhoneNumbers.duration(sec));
            } else if (st == Call.STATE_HOLDING) {
                sb.append("Đang giữ máy với ").append(who);
            } else {
                sb.append("Đang gọi ").append(who);
            }
            if (MeridianRecorderBridge.isRecording()) sb.append(", đang ghi âm");
            if (CallManager.speakerOn()) sb.append(", loa ngoài đang bật");
            if (CallManager.muted()) sb.append(", micrô đang tắt");
            return sb.toString();
        }
    }

    public static final class AddCallVoiceNote implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (context == null) return "Không thể ghi chú lúc này";
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final Context app = context.getApplicationContext();
            Call c = CallManager.primary();
            final String who = c == null ? "Cuộc gọi" : CallManager.title(app, c);
            final String stamp = new SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.US).format(new Date());
            boolean started = PhoneHost.listenForSpeech(app, text -> {
                String clean = text == null ? "" : text.trim();
                if (clean.isEmpty()) {
                    PhoneHost.speakDirect(app, "Chưa nghe rõ nội dung ghi chú", true);
                    return;
                }
                String title = "Ghi chú cuộc gọi - " + who + " (" + stamp + ")";
                boolean saved = PhoneHost.saveToEditorDocument(app, title, clean);
                PhoneHost.speakDirect(app, saved
                        ? "Đã lưu ghi chú cuộc gọi vào Trình soạn thảo Meridian"
                        : "Không lưu được ghi chú cuộc gọi", true);
            });
            return started ? "Hãy đọc nội dung ghi chú cho cuộc gọi với " + who : "Không bật được nhận dạng giọng nói";
        }
    }

    public static final class CycleAudioOutput implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (context == null) return "Không chuyển được đầu ra âm thanh";
            if (PhoneHost.cycleAudioOutput(context)) {
                return "Đã chuyển đầu ra âm thanh";
            }
            if (CallManager.hasCalls()) {
                String label = CallManager.cycleAudioRoute();
                if (label != null) {
                    CallManager.postChanged();
                    return "Đã chuyển sang " + label;
                }
                boolean next = !CallManager.speakerOn();
                CallManager.setSpeaker(next);
                CallManager.postChanged();
                return next ? "Đã chuyển sang loa ngoài" : "Đã chuyển về loa trong";
            }
            return "Không chuyển được đầu ra âm thanh";
        }
    }

    /** Lệnh Meridian 1 chạm: Gọi giả thoát thân sau 5 giây với giọng Trợ lý Kokoro đã dựng sẵn. */
    public static final class QuickEscapeFakeCall implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            if (context == null) return "Không thể tạo cuộc gọi giả lúc này";
            Context app = context.getApplicationContext();
            if (!FakeCalls.isReady(app)) {
                return "Cuộc gọi giả đang tắt hoặc chưa bật kết nối Trợ lý gọi trong Cài đặt Điện thoại.";
            }
            FakeCalls.Call chosen = null;
            List<FakeCalls.Call> saved = FakeCalls.saved(app);
            for (FakeCalls.Call c : saved) {
                String folded = MainActivity.fold(c.name + " " + c.opening);
                if (folded.contains("sep") || folded.contains("thoat") || folded.contains("gap")) {
                    chosen = c;
                    break;
                }
            }
            if (chosen == null && !saved.isEmpty()) chosen = saved.get(0);
            if (chosen == null) {
                chosen = FakeCalls.createFromTemplate(0); // Sếp gọi gấp về công ty (Thoát cuộc hẹn)
            }
            FakeCalls.scheduleInSeconds(app, chosen, 5);
            return "Sẽ có cuộc gọi giả từ " + chosen.who() + " đổ chuông sau 5 giây";
        }
    }
}
