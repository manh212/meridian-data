package com.khiemthi.dienthoai;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.telecom.Call;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import java.util.List;

/**
 * Cầu nối gọi trực tiếp lệnh ghi âm cuộc gọi của ứng dụng Ghi âm Meridian (meridian_recorder)
 * chạy ngầm ngay lập tức mà không mở giao diện của ứng dụng Ghi âm.
 */
final class MeridianRecorderBridge {
    private static final String RECORDER_PLUGIN_ID = "meridian_recorder";
    private static final String RECORDER_SERVICE = "vn.ghiam.cuocgoi.RecordService";
    private static final String RECORDER_ACTIVITY = "vn.ghiam.cuocgoi.MainActivity";
    private static final String CMD_TOGGLE_CALL = "toggle_call_recording";
    private static final String CMD_STOP = "stop_recording";

    private static final long START_GRACE_MS = 2000L;
    private static volatile boolean startedByDialer = false;
    private static volatile long startedAtMs = 0L;
    private static Context recorderContext;

    private MeridianRecorderBridge() {}

    /** Kiểm tra xem ứng dụng Ghi âm Meridian đã cài và sẵn sàng trong hệ sinh thái chưa. */
    static boolean isAvailable(Context c) {
        if (c == null) return false;
        try {
            List<String> installed = PluginHostBridge.getInstalledPluginIds(c);
            if (installed != null && installed.contains(RECORDER_PLUGIN_ID)) return true;
        } catch (Throwable ignored) {}
        try {
            PackageManager pm = c.getPackageManager();
            Intent probe = new Intent().setClassName(c.getPackageName(), RECORDER_SERVICE);
            if (pm.resolveService(probe, 0) != null) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean query(String command) {
        try {
            Context app = CallManager.service != null
                    ? CallManager.service.getApplicationContext() : recorderContext;
            return app != null && RecorderHostBridge.isRecordingOrStarting()
                    && RecorderHostBridge.dispatchCommand(app, command);
        } catch (RuntimeException | LinkageError error) {
            return false;
        }
    }

    static boolean isRecording() {
        return query("call_recording_ready");
    }

    static boolean hasSession() {
        if (query("call_recording_session")) {
            startedAtMs = 0L;
            return true;
        }
        if (startedByDialer) {
            if (RecorderHostBridge.isRecordingOrStarting()) {
                if (!query("call_session_api")) return true;
            } else if (startedAtMs > 0 && android.os.SystemClock.elapsedRealtime() - startedAtMs < START_GRACE_MS) {
                return true;
            }
        }
        startedByDialer = false;
        return false;
    }

    /**
     * Nút Ghi âm trên màn hình cuộc gọi: gọi thẳng lệnh ghi âm cuộc gọi trong danh sách lệnh
     * của Meridian Recorder để bắt đầu/dừng ghi ngầm ngay lập tức (không mở giao diện Ghi âm).
     */
    static String toggleCallRecording(Context c, Call call) {
        if (c == null) return "Chưa thể kết nối ứng dụng Ghi âm Meridian";
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        if (hasSession()) {
            return stopCallRecording(app);
        }
        return startCallRecording(app, call);
    }

    static String startCallRecording(Context c, Call call) {
        if (!isAvailable(c)) {
            return "Chưa cài ứng dụng Ghi âm Meridian. Hãy cài Ghi âm trong Kho ứng dụng Meridian.";
        }
        if (hasSession()) return "Đã có phiên ghi cuộc gọi";
        if (RecorderHostBridge.isRecordingOrStarting()) return "Bộ ghi đang bận";
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            try { RecorderHostBridge.dispatchCommand(c, CMD_TOGGLE_CALL); }
            catch (RuntimeException | LinkageError ignored) {}
            return "Cần cấp quyền micro cho Ghi âm";
        }
        String callerName = call == null ? "" : CallManager.name(c, call);
        String callerNum = call == null ? "" : CallManager.number(call);
        String caller = !callerName.isEmpty() ? callerName : callerNum;
        try {
            RecorderHostBridge.notifyCallerHint(c.getPackageName(), caller);
        } catch (Throwable ignored) {}

        boolean dispatched = false;
        try {
            dispatched = RecorderHostBridge.dispatchCommand(c, CMD_TOGGLE_CALL);
        } catch (Throwable ignored) {}

        if (dispatched) {
            recorderContext = c.getApplicationContext();
            startedByDialer = true;
            startedAtMs = android.os.SystemClock.elapsedRealtime();
            CallManager.notifyChanged();
            return "Đang chuẩn bị ghi âm cuộc gọi";
        }
        startedByDialer = false;
        return "Không gọi được lệnh ghi âm cuộc gọi lúc này";
    }

    static String stopCallRecording(Context c) {
        if (!hasSession()) return "Không có phiên ghi cuộc gọi";
        startedByDialer = false;
        startedAtMs = 0L;
        boolean dispatched = false;
        try {
            boolean scoped = RecorderHostBridge.dispatchCommand(c, "call_session_api");
            dispatched = RecorderHostBridge.dispatchCommand(c, scoped ? "stop_phone_call_recording" : CMD_STOP);
        } catch (Throwable ignored) {}
        CallManager.notifyChanged();
        return dispatched ? "Đã yêu cầu dừng ghi âm cuộc gọi" : "Không dừng được ghi âm lúc này";
    }

    /** Tự dừng ghi âm khi kết thúc cuộc gọi nếu phiên ghi được bấm từ màn hình Điện thoại. */
    static void stopIfStarted(Context c) {
        if (c == null || !startedByDialer) return;
        stopCallRecording(c.getApplicationContext() != null ? c.getApplicationContext() : c);
    }

    /** Mở ứng dụng Ghi âm Meridian từ phần Cài đặt để cấu hình ghi tự động hoặc nghe lại bản ghi. */
    static boolean openRecorderApp(Context c) {
        if (c == null || !isAvailable(c)) return false;
        try {
            Intent i = new Intent()
                    .setComponent(new ComponentName(c.getPackageName(), RECORDER_ACTIVITY))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }
}
