package com.khiemthi.dienthoai;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.TelecomManager;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Cung cấp đầy đủ các công cụ Điện thoại cho Trợ lý AI Meridian (meridian_assistant):
 * từ điều khiển cuộc gọi trực tiếp (nghe, từ chối, cúp máy, loa ngoài, micro, cuộc gọi chờ,
 * ghi âm, trạng thái) đến nhật ký, danh bạ, gọi đi, chặn số, ghi chú, cuộc gọi giả và mở ứng dụng.
 */
public final class PhoneToolProvider implements PluginToolProvider {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    @Override
    public String catalog(Context context) {
        if (!ReaderAccess.enabled(context)) return "[]";
        JSONArray tools = new JSONArray();
        try {
            // --- Điều khiển cuộc gọi đang diễn ra ---
            tools.put(PluginToolProvider.tool(
                    "answer_call",
                    "Trả lời (nghe máy) cuộc gọi đang đổ chuông (hỗ trợ cả cuộc gọi thật và cuộc gọi giả)",
                    "",
                    false));
            tools.put(PluginToolProvider.tool(
                    "reject_call",
                    "Từ chối cuộc gọi đang đến, tùy chọn gửi kèm tin nhắn nhanh",
                    "sms_body?:string (nội dung tin nhắn nhanh gửi cho người gọi sau khi từ chối)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "end_call",
                    "Kết thúc (cúp máy) cuộc gọi hiện tại hoặc toàn bộ cuộc gọi đang mở",
                    "all?:boolean (true để kết thúc tất cả cuộc gọi đang giữ/đang nói, mặc định false)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "set_speaker",
                    "Bật, tắt hoặc đảo trạng thái loa ngoài trong cuộc gọi",
                    "enabled?:boolean (true bật loa ngoài, false về loa trong; bỏ trống để đảo trạng thái)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "set_mute",
                    "Bật, tắt hoặc đảo trạng thái tắt tiếng micro trong cuộc gọi",
                    "muted?:boolean (true tắt micro, false bật micro; bỏ trống để đảo trạng thái)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "call_status",
                    "Kiểm tra trạng thái cuộc gọi hiện tại (ai đang gọi, thời lượng, loa ngoài, micro, cuộc gọi chờ, ghi âm)",
                    "",
                    false));
            tools.put(PluginToolProvider.tool(
                    "call_waiting",
                    "Xử lý cuộc gọi chờ hoặc hai cuộc gọi song song (giữ máy và nghe, cúp máy và nghe, từ chối người mới, đổi cuộc gọi, gộp gọi nhóm)",
                    "action:hold_and_answer|end_and_answer|reject_waiting|swap|merge",
                    false));
            tools.put(PluginToolProvider.tool(
                    "toggle_recording",
                    "Bật, tắt hoặc đảo ghi âm cuộc gọi hiện tại qua Ghi âm Meridian",
                    "action?:start|stop|toggle (mặc định toggle)",
                    false));

            // --- Gọi đi, nhật ký, danh bạ, tiện ích ---
            tools.put(PluginToolProvider.tool(
                    "place_call",
                    "Thực hiện cuộc gọi đến số điện thoại, tên liên hệ hoặc phím tắt",
                    "target:string (số điện thoại, tên liên hệ hoặc số phím tắt 1-9); sim?:1|2 (tùy chọn chọn SIM 1 hoặc SIM 2)",
                    true));
            tools.put(PluginToolProvider.tool(
                    "redial",
                    "Gọi lại số vừa gọi gần nhất hoặc cuộc gọi nhỡ gần nhất",
                    "target?:last_dialed|last_missed|last_any (mặc định last_dialed); sim?:1|2 (tùy chọn chọn SIM 1 hoặc SIM 2)",
                    true));
            tools.put(PluginToolProvider.tool(
                    "missed_calls",
                    "Kiểm tra danh sách cuộc gọi nhỡ",
                    "only_new?:boolean (mặc định false); today_only?:boolean (mặc định false); limit?:number (1..30, mặc định 10)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "call_history",
                    "Tra cứu và tóm tắt lịch sử cuộc gọi",
                    "query?:string (tên, ghi chú hoặc số điện thoại); type?:all|missed|incoming|outgoing|rejected; days?:number (số ngày gần đây, mặc định 7, 0 là tất cả); limit?:number (1..50, mặc định 20)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "search_contacts",
                    "Tìm số điện thoại trong danh bạ và danh sách SIM",
                    "query:string (tên hoặc số cần tìm); limit?:number (1..20, mặc định 10)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "block_number",
                    "Chặn hoặc bỏ chặn một số điện thoại (có thể bỏ trống số để chặn số vừa gọi gần nhất)",
                    "number?:string (bỏ trống để dùng số gọi gần nhất trong nhật ký); action?:block|unblock (mặc định block); name?:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "caller_note",
                    "Xem hoặc gắn ghi chú nhanh cho số lạ mà không cần lưu danh bạ",
                    "number:string; note?:string (bỏ trống để đọc ghi chú hiện có, truyền chuỗi rỗng \"\" để xóa)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "schedule_fake_call",
                    "Tạo và hẹn một cuộc gọi giả bằng giọng Trợ lý Meridian theo kịch bản mẫu hoặc mô tả tự nhiên (hỗ trợ chế độ nhắc việc có xác nhận)",
                    "caller_name?:string (tên người gọi); template?:number (1..10 chọn kịch bản mẫu); scenario?:string (mô tả tình huống để thiết kế kịch bản); opening?:string (câu mở đầu); delay_seconds?:number (mặc định 10 giây); delay_minutes?:number; reminder_mode?:boolean (bật nhắc việc có xác nhận); snooze_minutes?:number (mặc định 10 phút)",
                    false));
            tools.put(PluginToolProvider.tool(
                    "open_phone",
                    "Mở ứng dụng Điện thoại Meridian tới thẻ hoặc màn hình mong muốn",
                    "tab?:keypad|calls|missed|contacts|settings|fake|sos (mặc định keypad)",
                    false));
        } catch (Throwable ignored) {}
        return tools.toString();
    }

    @Override
    public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        if (completion == null) return;
        if (!ReaderAccess.enabled(context)) { completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null)); return; }
        final Context app = context == null ? null : context.getApplicationContext();
        IO.execute(() -> {
            try {
                if (app == null) {
                    completion.accept(PluginToolProvider.result("error", "Thiếu ngữ cảnh ứng dụng", null));
                    return;
                }
                if (!ReaderAccess.enabled(app)) { completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null)); return; }
                JSONObject args = (arguments == null || arguments.trim().isEmpty()) ? new JSONObject() : new JSONObject(arguments);
                switch (tool == null ? "" : tool) {
                    case "answer_call":
                        completion.accept(runAnswerCall(app));
                        break;
                    case "reject_call":
                        completion.accept(runRejectCall(app, args));
                        break;
                    case "end_call":
                        completion.accept(runEndCall(app, args));
                        break;
                    case "set_speaker":
                        completion.accept(runSetSpeaker(args));
                        break;
                    case "set_mute":
                        completion.accept(runSetMute(args));
                        break;
                    case "call_status":
                        completion.accept(runCallStatus(app));
                        break;
                    case "call_waiting":
                        completion.accept(runCallWaiting(app, args));
                        break;
                    case "toggle_recording":
                        completion.accept(runToggleRecording(app, args));
                        break;
                    case "redial":
                        completion.accept(runRedial(app, args));
                        break;
                    case "open_phone":
                        completion.accept(runOpenPhone(app, args));
                        break;
                    case "missed_calls":
                        completion.accept(runMissedCalls(app, args));
                        break;
                    case "call_history":
                        completion.accept(runCallHistory(app, args));
                        break;
                    case "search_contacts":
                        completion.accept(runSearchContacts(app, args));
                        break;
                    case "place_call":
                        completion.accept(runPlaceCall(app, args));
                        break;
                    case "block_number":
                        completion.accept(runBlockNumber(app, args));
                        break;
                    case "caller_note":
                        completion.accept(runCallerNote(app, args));
                        break;
                    case "schedule_fake_call":
                        completion.accept(runScheduleFakeCall(app, args));
                        break;
                    default:
                        completion.accept(PluginToolProvider.result("error", "Không có công cụ điện thoại: " + tool, null));
                }
            } catch (Throwable e) {
                completion.accept(PluginToolProvider.result("error",
                        e.getMessage() == null ? "Không thực hiện được yêu cầu điện thoại" : e.getMessage(), null));
            }
        });
    }

    // ---------- điều khiển cuộc gọi trực tiếp ----------

    private static <T> T runOnMainSync(Callable<T> task) throws Exception {
        Looper main = Looper.getMainLooper();
        if (main == null || Looper.myLooper() == main) {
            return task.call();
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        new Handler(main).post(() -> {
            try {
                result.set(task.call());
            } catch (Throwable t) {
                error.set(t);
            } finally {
                latch.countDown();
            }
        });
        if (!latch.await(4000L, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("Hết thời gian chờ điều khiển cuộc gọi");
        }
        if (error.get() != null) {
            if (error.get() instanceof Exception) throw (Exception) error.get();
            throw new RuntimeException(error.get());
        }
        return result.get();
    }

    @SuppressWarnings("deprecation")
    private static String runAnswerCall(Context c) throws Exception {
        return runOnMainSync(() -> {
            Call waiting = CallManager.waiting();
            if (waiting != null) {
                String who = CallManager.title(c, waiting);
                CallManager.holdAndAnswerWaiting();
                return PluginToolProvider.result("success",
                        "Đã giữ cuộc gọi hiện tại và trả lời cuộc gọi chờ từ " + who,
                        new JSONObject().put("who", who).put("waiting", true));
            }
            Call ringing = CallManager.ringing();
            if (ringing != null) {
                String who = CallManager.title(c, ringing);
                CallManager.answer(ringing);
                return PluginToolProvider.result("success",
                        "Đã trả lời cuộc gọi từ " + who,
                        new JSONObject().put("who", who).put("waiting", false));
            }
            if (Build.VERSION.SDK_INT >= 26
                    && c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null && tm.isInCall()) {
                    tm.acceptRingingCall();
                    return PluginToolProvider.result("success", "Đã trả lời cuộc gọi đang đến.", null);
                }
            }
            return PluginToolProvider.result("error", "Hiện không có cuộc gọi nào đang đổ chuông.", null);
        });
    }

    @SuppressWarnings("deprecation")
    private static String runRejectCall(Context c, JSONObject args) throws Exception {
        final String smsBody = args.optString("sms_body", "").trim();
        return runOnMainSync(() -> {
            Call ringing = CallManager.ringing();
            if (ringing != null) {
                String who = CallManager.title(c, ringing);
                String number = CallManager.number(ringing);
                boolean fake = CallManager.isFake(ringing);
                CallManager.reject(ringing);
                boolean smsSent = false;
                if (!smsBody.isEmpty() && !fake && !number.isEmpty()) {
                    smsSent = PhoneHost.sendQuickSms(c, number, smsBody);
                }
                String msg = "Đã từ chối cuộc gọi từ " + who
                        + (smsSent ? " và gửi tin nhắn: \"" + smsBody + "\"." : ".");
                return PluginToolProvider.result("success", msg,
                        new JSONObject().put("who", who).put("number", number).put("sms_sent", smsSent));
            }
            if (Build.VERSION.SDK_INT >= 28
                    && c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null && tm.endCall()) {
                    return PluginToolProvider.result("success", "Đã từ chối cuộc gọi.", null);
                }
            }
            return PluginToolProvider.result("error", "Hiện không có cuộc gọi nào đang đổ chuông để từ chối.", null);
        });
    }

    @SuppressWarnings("deprecation")
    private static String runEndCall(Context c, JSONObject args) throws Exception {
        final boolean all = args.optBoolean("all", false);
        return runOnMainSync(() -> {
            if (all) {
                List<Call> activeCalls = CallManager.all();
                if (!activeCalls.isEmpty()) {
                    for (Call call : activeCalls) CallManager.end(call);
                    return PluginToolProvider.result("success",
                            "Đã kết thúc toàn bộ " + activeCalls.size() + " cuộc gọi.",
                            new JSONObject().put("ended", activeCalls.size()));
                }
            } else {
                Call target = CallManager.currentInCall();
                if (target == null) target = CallManager.primary();
                if (target != null) {
                    String who = CallManager.title(c, target);
                    CallManager.end(target);
                    return PluginToolProvider.result("success",
                            "Đã kết thúc cuộc gọi với " + who,
                            new JSONObject().put("who", who));
                }
            }
            if (Build.VERSION.SDK_INT >= 28
                    && c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null && tm.endCall()) {
                    return PluginToolProvider.result("success", "Đã kết thúc cuộc gọi.", null);
                }
            }
            return PluginToolProvider.result("error", "Hiện không có cuộc gọi nào đang diễn ra.", null);
        });
    }

    private static String runSetSpeaker(JSONObject args) throws Exception {
        return runOnMainSync(() -> {
            if (!CallManager.hasCalls()) {
                return PluginToolProvider.result("error", "Hiện không có cuộc gọi nào để chỉnh loa ngoài.", null);
            }
            boolean target = args.has("enabled") ? args.optBoolean("enabled") : !CallManager.speakerOn();
            CallManager.setSpeaker(target);
            String msg = target ? "Đã bật loa ngoài." : "Đã tắt loa ngoài, chuyển về loa trong.";
            return PluginToolProvider.result("success", msg, new JSONObject().put("speaker", target));
        });
    }

    private static String runSetMute(JSONObject args) throws Exception {
        return runOnMainSync(() -> {
            if (!CallManager.hasCalls()) {
                return PluginToolProvider.result("error", "Hiện không có cuộc gọi nào để chỉnh micro.", null);
            }
            boolean target = args.has("muted") ? args.optBoolean("muted") : !CallManager.muted();
            CallManager.setMuted(target);
            String msg = target ? "Đã tắt tiếng micro." : "Đã bật lại micro.";
            return PluginToolProvider.result("success", msg, new JSONObject().put("muted", target));
        });
    }

    private static String runCallStatus(Context c) throws Exception {
        return runOnMainSync(() -> {
            List<Call> all = CallManager.all();
            if (all.isEmpty()) {
                return PluginToolProvider.result("success", "Hiện không có cuộc gọi nào đang diễn ra.",
                        new JSONObject().put("in_call", false).put("count", 0));
            }
            JSONArray arr = new JSONArray();
            for (Call call : all) {
                int st = CallManager.state(call);
                long conn = CallManager.connectedAt(call);
                long durSec = conn > 0 ? Math.max(0L, (System.currentTimeMillis() - conn) / 1000L) : 0L;
                arr.put(new JSONObject()
                        .put("who", CallManager.title(c, call))
                        .put("number", CallManager.number(call))
                        .put("state", callStateLabel(st))
                        .put("duration_sec", durSec)
                        .put("is_fake", CallManager.isFake(call)));
            }
            Call p = CallManager.primary();
            String pWho = p == null ? "" : CallManager.title(c, p);
            String pState = p == null ? "" : callStateLabel(CallManager.state(p));
            boolean speaker = CallManager.speakerOn();
            boolean muted = CallManager.muted();
            boolean recording = MeridianRecorderBridge.isRecording();
            Call waiting = CallManager.waiting();
            StringBuilder msg = new StringBuilder();
            msg.append(pState).append(": ").append(pWho);
            if (waiting != null && waiting != p) {
                msg.append(". Có cuộc gọi chờ từ ").append(CallManager.title(c, waiting));
            }
            msg.append(". Loa ngoài: ").append(speaker ? "bật" : "tắt")
                    .append(", micro: ").append(muted ? "đang tắt tiếng" : "đang bật");
            if (recording) msg.append(", đang ghi âm");
            msg.append(".");
            return PluginToolProvider.result("success", msg.toString(), new JSONObject()
                    .put("in_call", true)
                    .put("count", all.size())
                    .put("speaker", speaker)
                    .put("muted", muted)
                    .put("recording", recording)
                    .put("has_waiting", waiting != null)
                    .put("calls", arr));
        });
    }

    private static String runCallWaiting(Context c, JSONObject args) throws Exception {
        final String action = args.optString("action", "").trim().toLowerCase(Locale.ROOT);
        return runOnMainSync(() -> {
            switch (action) {
                case "hold_and_answer": {
                    Call w = CallManager.waiting();
                    if (w == null) return PluginToolProvider.result("error", "Hiện không có cuộc gọi chờ.", null);
                    String who = CallManager.title(c, w);
                    CallManager.holdAndAnswerWaiting();
                    return PluginToolProvider.result("success", "Đã giữ cuộc gọi hiện tại và nghe " + who, null);
                }
                case "end_and_answer": {
                    Call w = CallManager.waiting();
                    if (w == null) return PluginToolProvider.result("error", "Hiện không có cuộc gọi chờ.", null);
                    String who = CallManager.title(c, w);
                    CallManager.endCurrentAndAnswerWaiting();
                    return PluginToolProvider.result("success", "Đã kết thúc cuộc gọi hiện tại và nghe " + who, null);
                }
                case "reject_waiting": {
                    Call w = CallManager.waiting();
                    if (w == null) return PluginToolProvider.result("error", "Hiện không có cuộc gọi chờ.", null);
                    String who = CallManager.title(c, w);
                    CallManager.rejectWaiting();
                    return PluginToolProvider.result("success", "Đã từ chối cuộc gọi chờ từ " + who, null);
                }
                case "swap": {
                    if (CallManager.held() == null) {
                        return PluginToolProvider.result("error", "Không có cuộc gọi đang giữ để chuyển đổi.", null);
                    }
                    CallManager.swap();
                    return PluginToolProvider.result("success", "Đã chuyển sang cuộc gọi đang giữ.", null);
                }
                case "merge": {
                    if (!CallManager.canMerge()) {
                        return PluginToolProvider.result("error", "Chưa có hai cuộc gọi sẵn sàng để gộp thành cuộc gọi nhóm.", null);
                    }
                    CallManager.merge();
                    return PluginToolProvider.result("success", "Đã gộp thành cuộc gọi nhóm.", null);
                }
                default:
                    return PluginToolProvider.result("error", "Thao tác cuộc gọi chờ không hợp lệ: " + action, null);
            }
        });
    }

    private static String runToggleRecording(Context c, JSONObject args) throws Exception {
        final String action = args.optString("action", "toggle").trim().toLowerCase(Locale.ROOT);
        return runOnMainSync(() -> {
            Call active = CallManager.primary();
            if ("stop".equals(action)) {
                if (!MeridianRecorderBridge.hasSession()) {
                    return PluginToolProvider.result("success", "Hiện không có phiên ghi âm cuộc gọi nào đang chạy.",
                            new JSONObject().put("recording", false));
                }
                String msg = MeridianRecorderBridge.stopCallRecording(c);
                return PluginToolProvider.result("success", msg, new JSONObject().put("recording", false));
            }
            if ("start".equals(action)) {
                if (MeridianRecorderBridge.isRecording()) {
                    return PluginToolProvider.result("success", "Đang ghi âm cuộc gọi rồi.",
                            new JSONObject().put("recording", true));
                }
                String msg = MeridianRecorderBridge.startCallRecording(c, active);
                boolean ready = MeridianRecorderBridge.isRecording();
                boolean session = MeridianRecorderBridge.hasSession();
                return PluginToolProvider.result(session ? "success" : "error", msg,
                        new JSONObject().put("recording", ready).put("pending", session && !ready));
            }
            String msg = MeridianRecorderBridge.toggleCallRecording(c, active);
            boolean rec = MeridianRecorderBridge.isRecording();
            return PluginToolProvider.result("success", msg, new JSONObject().put("recording", rec));
        });
    }

    private static String runRedial(Context c, JSONObject args) throws Exception {
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return PluginToolProvider.result("error", "Chưa có quyền đọc nhật ký cuộc gọi", null);
        }
        String targetMode = args.optString("target", "last_dialed").trim().toLowerCase(Locale.ROOT);
        String number = "";
        String who = "";
        String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE};
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")) {
            while (cur != null && cur.moveToNext()) {
                int type = cur.getInt(2);
                if ("last_missed".equals(targetMode) && type != CallLog.Calls.MISSED_TYPE) continue;
                if ("last_dialed".equals(targetMode) && type != CallLog.Calls.OUTGOING_TYPE) continue;
                String num = PhoneNumbers.clean(cur.getString(0));
                if (num.isEmpty()) continue;
                number = num;
                String nm = cur.getString(1) == null ? "" : cur.getString(1).trim();
                if (nm.isEmpty()) nm = CallManager.lookupName(c, num);
                if (nm.isEmpty()) nm = CallerNotes.get(c, num);
                who = nm.isEmpty() ? PhoneNumbers.pretty(num) : nm;
                break;
            }
        }
        if (number.isEmpty()) {
            String emptyMsg = "last_missed".equals(targetMode)
                    ? "Không tìm thấy cuộc gọi nhỡ gần đây để gọi lại."
                    : "Không tìm thấy cuộc gọi gần đây để gọi lại.";
            return PluginToolProvider.result("error", emptyMsg, null);
        }
        if (BlockList.isBlocked(c, number)) {
            return PluginToolProvider.result("error", "Số " + PhoneNumbers.pretty(number) + " đang bị chặn", null);
        }
        int simSlot = args.optInt("sim", 0);
        SimCards.Sim chosenSim = null;
        List<SimCards.Sim> sims = SimCards.list(c);
        if (simSlot >= 1 && simSlot <= sims.size()) {
            chosenSim = sims.get(simSlot - 1);
        }
        SimCards.call(c, number, chosenSim);
        String simText = chosenSim != null ? " bằng " + chosenSim.name(sims.size() >= 2) : "";
        return PluginToolProvider.result("success", "Đang gọi lại " + who + simText,
                new JSONObject().put("who", who).put("number", number).put("sim", simSlot));
    }

    private static String runOpenPhone(Context c, JSONObject args) throws Exception {
        String tab = args.optString("tab", "keypad").trim().toLowerCase(Locale.ROOT);
        Intent intent;
        String label;
        switch (tab) {
            case "fake":
                intent = new Intent(c, SettingsActivity.class)
                        .putExtra(SettingsActivity.PAGE, SettingsActivity.FAKE);
                label = "Cuộc gọi giả";
                break;
            case "sos":
                intent = new Intent(c, SosActivity.class);
                label = "Gọi khẩn cấp SOS";
                break;
            case "calls":
                intent = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, "calls");
                label = "Nhật ký cuộc gọi";
                break;
            case "missed":
                intent = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, "missed");
                label = "Cuộc gọi nhỡ";
                break;
            case "contacts":
                intent = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, "contacts");
                label = "Danh bạ";
                break;
            case "settings":
                intent = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, "settings");
                label = "Cài đặt Điện thoại";
                break;
            default:
                intent = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, "keypad");
                label = "Điện thoại Meridian";
                break;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        c.startActivity(intent);
        return PluginToolProvider.result("success", "Đã mở " + label + ".", new JSONObject().put("tab", tab));
    }

    private static String callStateLabel(int st) {
        switch (st) {
            case Call.STATE_RINGING: return "Đang đổ chuông";
            case Call.STATE_DIALING: return "Đang quay số";
            case Call.STATE_CONNECTING: return "Đang kết nối";
            case Call.STATE_ACTIVE: return "Đang nói chuyện";
            case Call.STATE_HOLDING: return "Đang giữ máy";
            case Call.STATE_DISCONNECTING: return "Đang kết thúc";
            default: return "Cuộc gọi";
        }
    }

    // ---------- nhật ký, danh bạ, gọi đi, chặn số, ghi chú, cuộc gọi giả ----------

    private static String runMissedCalls(Context c, JSONObject args) throws Exception {
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return PluginToolProvider.result("error", "Chưa có quyền đọc nhật ký cuộc gọi", null);
        }
        boolean onlyNew = args.optBoolean("only_new", false);
        boolean todayOnly = args.optBoolean("today_only", false);
        int limit = Math.max(1, Math.min(30, args.optInt("limit", 10)));
        List<MissedCalls.Entry> list = MissedCalls.list(c, onlyNew, 50);
        long startOfToday = startOfTodayMs();
        JSONArray arr = new JSONArray();
        for (MissedCalls.Entry e : list) {
            if (todayOnly && e.date < startOfToday) continue;
            if (arr.length() >= limit) break;
            String note = CallerNotes.get(c, e.number);
            String who = !e.name.isEmpty() ? e.name : (!note.isEmpty() ? note : (e.number.isEmpty() ? "Số ẩn" : PhoneNumbers.pretty(e.number)));
            arr.put(new JSONObject()
                    .put("who", who)
                    .put("number", e.number)
                    .put("time", MissedCalls.when(e.date))
                    .put("note", note));
        }
        String msg;
        if (arr.length() == 0) {
            msg = todayOnly ? "Hôm nay không có cuộc gọi nhỡ nào." : "Không có cuộc gọi nhỡ nào.";
        } else {
            JSONObject latest = arr.getJSONObject(0);
            msg = "Có " + arr.length() + " cuộc gọi nhỡ, gần nhất từ " + latest.getString("who") + " lúc " + latest.getString("time") + ".";
        }
        return PluginToolProvider.result("success", msg, new JSONObject().put("count", arr.length()).put("items", arr));
    }

    private static String runCallHistory(Context c, JSONObject args) throws Exception {
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return PluginToolProvider.result("error", "Chưa có quyền đọc nhật ký cuộc gọi", null);
        }
        String query = args.optString("query", "").trim();
        String foldedQuery = MainActivity.fold(query);
        String digitsQuery = PhoneNumbers.clean(query).replace("+", "");
        String typeFilter = args.optString("type", "all").trim().toLowerCase(Locale.ROOT);
        int days = args.optInt("days", 7);
        int limit = Math.max(1, Math.min(50, args.optInt("limit", 20)));
        long cutoff = days > 0 ? System.currentTimeMillis() - days * 24L * 3600_000L : 0L;

        JSONArray items = new JSONArray();
        int total = 0, incoming = 0, outgoing = 0, missed = 0, rejected = 0;
        long totalDurationSec = 0;
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.US);

        String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION};
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")) {
            while (cur != null && cur.moveToNext()) {
                long date = cur.getLong(3);
                if (cutoff > 0 && date < cutoff) break;
                int type = cur.getInt(2);
                if (!matchesType(type, typeFilter)) continue;
                String number = cur.getString(0) == null ? "" : cur.getString(0);
                String name = cur.getString(1) == null ? "" : cur.getString(1).trim();
                if (name.isEmpty() && !number.isEmpty()) name = CallManager.lookupName(c, number);
                String note = CallerNotes.get(c, number);

                if (!query.isEmpty()) {
                    boolean hit = (!foldedQuery.isEmpty() && (MainActivity.fold(name).contains(foldedQuery) || MainActivity.fold(note).contains(foldedQuery)))
                            || (!digitsQuery.isEmpty() && (PhoneNumbers.clean(number).contains(digitsQuery) || PhoneNumbers.national(number).contains(digitsQuery)));
                    if (!hit) continue;
                }

                long duration = cur.getLong(4);
                total++;
                totalDurationSec += Math.max(0, duration);
                if (type == CallLog.Calls.INCOMING_TYPE || type == CallLog.Calls.ANSWERED_EXTERNALLY_TYPE) incoming++;
                else if (type == CallLog.Calls.OUTGOING_TYPE) outgoing++;
                else if (type == CallLog.Calls.MISSED_TYPE) missed++;
                else rejected++;

                if (items.length() < limit) {
                    String who = !name.isEmpty() ? name : (!note.isEmpty() ? note : (number.isEmpty() ? "Số ẩn" : PhoneNumbers.pretty(number)));
                    items.put(new JSONObject()
                            .put("who", who)
                            .put("number", number)
                            .put("type", typeLabel(type))
                            .put("time", fmt.format(new Date(date)))
                            .put("duration_sec", duration)
                            .put("note", note));
                }
            }
        }
        JSONObject data = new JSONObject()
                .put("total", total)
                .put("incoming", incoming)
                .put("outgoing", outgoing)
                .put("missed", missed)
                .put("rejected", rejected)
                .put("total_duration_sec", totalDurationSec)
                .put("items", items);
        String msg = total == 0
                ? "Không tìm thấy cuộc gọi phù hợp."
                : "Tìm thấy " + total + " cuộc gọi (" + incoming + " đến, " + outgoing + " đi, " + missed + " nhỡ, tổng thời lượng " + PhoneNumbers.duration(totalDurationSec) + ").";
        return PluginToolProvider.result("success", msg, data);
    }

    private static String runSearchContacts(Context c, JSONObject args) throws Exception {
        String query = args.optString("query", "").trim();
        int limit = Math.max(1, Math.min(20, args.optInt("limit", 10)));
        if (query.isEmpty()) return PluginToolProvider.result("error", "Cần cung cấp tên hoặc số cần tìm", null);

        JSONArray matches = new JSONArray();
        String folded = MainActivity.fold(query);
        String digits = PhoneNumbers.clean(query).replace("+", "");
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            String[] cols = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
            try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null, null)) {
                while (cur != null && cur.moveToNext() && matches.length() < limit) {
                    String name = cur.getString(0) == null ? "" : cur.getString(0).trim();
                    String num = PhoneNumbers.clean(cur.getString(1));
                    if (num.isEmpty()) continue;
                    boolean hit = (!folded.isEmpty() && MainActivity.fold(name).contains(folded))
                            || (!digits.isEmpty() && (num.contains(digits) || PhoneNumbers.national(num).contains(digits)));
                    if (hit) {
                        matches.put(new JSONObject().put("name", name).put("number", num));
                    }
                }
            }
        }
        JSONArray simsArr = new JSONArray();
        List<SimCards.Sim> sims = SimCards.list(c);
        for (int i = 0; i < sims.size(); i++) {
            simsArr.put(new JSONObject().put("slot", i + 1).put("label", sims.get(i).name(sims.size() >= 2)));
        }
        JSONObject data = new JSONObject().put("contacts", matches).put("sims", simsArr);
        String msg = matches.length() == 0
                ? "Không tìm thấy liên hệ khớp với \"" + query + "\"."
                : "Tìm thấy " + matches.length() + " liên hệ khớp với \"" + query + "\".";
        return PluginToolProvider.result("success", msg, data);
    }

    private static String runPlaceCall(Context c, JSONObject args) throws Exception {
        String target = args.optString("target", "").trim();
        if (target.isEmpty()) target = args.optString("number_or_name", "").trim();
        if (target.isEmpty()) return PluginToolProvider.result("error", "Chưa có số điện thoại hoặc tên người cần gọi", null);

        String number = "";
        String who = target;
        if (SpeedDial.isKey(target)) {
            SpeedDial.Entry sd = SpeedDial.get(c, target);
            if (sd != null) {
                number = sd.number;
                who = sd.label();
            }
        }
        if (number.isEmpty()) {
            String cleaned = PhoneNumbers.clean(target);
            if (cleaned.replace("+", "").length() >= 3 && target.matches("[+0-9\\s().-]+")) {
                number = cleaned;
                String lookup = CallManager.lookupName(c, number);
                if (!lookup.isEmpty()) who = lookup;
            } else {
                String folded = MainActivity.fold(target);
                if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                    String[] cols = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
                    try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null, null)) {
                        while (cur != null && cur.moveToNext()) {
                            String nm = cur.getString(0) == null ? "" : cur.getString(0).trim();
                            String num = PhoneNumbers.clean(cur.getString(1));
                            if (!num.isEmpty() && MainActivity.fold(nm).contains(folded)) {
                                number = num;
                                who = nm;
                                break;
                            }
                        }
                    }
                }
            }
        }
        if (number.isEmpty()) {
            return PluginToolProvider.result("error", "Không tìm thấy số điện thoại cho \"" + target + "\"", null);
        }
        if (BlockList.isBlocked(c, number)) {
            return PluginToolProvider.result("error", "Số " + PhoneNumbers.pretty(number) + " đang bị chặn", null);
        }

        int simSlot = args.optInt("sim", 0);
        SimCards.Sim chosenSim = null;
        List<SimCards.Sim> sims = SimCards.list(c);
        if (simSlot >= 1 && simSlot <= sims.size()) {
            chosenSim = sims.get(simSlot - 1);
        }
        SimCards.call(c, number, chosenSim);
        String simText = chosenSim != null ? " bằng " + chosenSim.name(sims.size() >= 2) : "";
        return PluginToolProvider.result("success", "Đang gọi " + who + simText,
                new JSONObject().put("who", who).put("number", number).put("sim", simSlot));
    }

    private static String runBlockNumber(Context c, JSONObject args) throws Exception {
        String number = PhoneNumbers.clean(args.optString("number", ""));
        String name = args.optString("name", "").trim();
        String action = args.optString("action", "block").trim().toLowerCase(Locale.ROOT);
        if (number.isEmpty() && c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME};
            try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")) {
                if (cur != null && cur.moveToFirst()) {
                    number = PhoneNumbers.clean(cur.getString(0));
                    if (name.isEmpty() && cur.getString(1) != null) name = cur.getString(1).trim();
                }
            }
        }
        if (number.isEmpty()) return PluginToolProvider.result("error", "Không xác định được số cần xử lý", null);
        if (BlockList.isEmergency(number)) return PluginToolProvider.result("error", "Không thể chặn số khẩn cấp", null);

        if ("unblock".equals(action)) {
            BlockList.remove(c, number);
            return PluginToolProvider.result("success", "Đã bỏ chặn số " + PhoneNumbers.pretty(number),
                    new JSONObject().put("number", number).put("blocked", false));
        }
        BlockList.add(c, number, name);
        return PluginToolProvider.result("success", "Đã chặn số " + PhoneNumbers.pretty(number),
                new JSONObject().put("number", number).put("name", name).put("blocked", true));
    }

    private static String runCallerNote(Context c, JSONObject args) throws Exception {
        String number = PhoneNumbers.clean(args.optString("number", ""));
        if (number.isEmpty()) return PluginToolProvider.result("error", "Thiếu số điện thoại", null);
        if (!args.has("note")) {
            String existing = CallerNotes.get(c, number);
            String msg = existing.isEmpty()
                    ? "Số " + PhoneNumbers.pretty(number) + " chưa có ghi chú."
                    : "Ghi chú của số " + PhoneNumbers.pretty(number) + ": " + existing;
            return PluginToolProvider.result("success", msg, new JSONObject().put("number", number).put("note", existing));
        }
        String note = args.optString("note", "").trim();
        CallerNotes.set(c, number, note);
        String msg = note.isEmpty()
                ? "Đã xóa ghi chú của số " + PhoneNumbers.pretty(number)
                : "Đã lưu ghi chú \"" + note + "\" cho số " + PhoneNumbers.pretty(number);
        return PluginToolProvider.result("success", msg, new JSONObject().put("number", number).put("note", note));
    }

    private static String runScheduleFakeCall(Context c, JSONObject args) throws Exception {
        if (!FakeCalls.isReady(c)) {
            return PluginToolProvider.result("error", "Cuộc gọi giả đang tắt hoặc chưa bật kết nối tài khoản gọi Trợ lý gọi trong Cài đặt Điện thoại.", null);
        }
        int tpl = args.optInt("template", 0);
        String callerName = args.optString("caller_name", "").trim();
        String scenario = args.optString("scenario", "").trim();
        String opening = args.optString("opening", "").trim();
        boolean reminderMode = args.optBoolean("reminder_mode", false);
        int snoozeMin = Math.max(1, args.optInt("snooze_minutes", 10));

        int delaySec = args.optInt("delay_seconds", -1);
        int delayMin = args.optInt("delay_minutes", 0);
        if (delaySec < 0) {
            delaySec = delayMin > 0 ? delayMin * 60 : 10;
        }
        delaySec = Math.max(2, Math.min(24 * 3600, delaySec));

        FakeCalls.Call call;
        if (tpl >= 1 && tpl <= FakeScript.TEMPLATE_NAMES.length) {
            call = FakeCalls.createFromTemplate(tpl - 1);
        } else if (!scenario.isEmpty()) {
            FakeAi.GeneratedScript gen = FakeAi.generateScript(c, scenario);
            if (gen != null && !gen.pairs.isEmpty()) {
                call = new FakeCalls.Call();
                call.talk = FakeScript.SCRIPT;
                call.name = gen.callerName.isEmpty() ? "Người gọi" : gen.callerName;
                call.opening = gen.opening;
                call.silencePrompt = gen.silencePrompt;
                call.notUnderstood = gen.fallbackPrompt;
                call.pairs.addAll(gen.pairs);
                call.wait = 1;
                call.length = 0;
            } else {
                call = FakeCalls.createFromTemplate(reminderMode ? 5 : 0);
            }
        } else {
            call = FakeCalls.createFromTemplate(reminderMode ? 5 : 0);
        }

        if (!callerName.isEmpty()) call.name = callerName;
        if (!opening.isEmpty()) call.opening = opening;
        if (reminderMode) {
            call.reminderMode = true;
            call.reminderSnoozeMin = snoozeMin;
            if (call.redial <= 0) call.redial = snoozeMin;
            if (call.redialMax <= 0) call.redialMax = 3;
        }

        if (!ReaderAccess.enabled(c)) return PluginToolProvider.result("error", ReaderAccess.MESSAGE, null);
        FakeCalls.scheduleInSeconds(c, call, delaySec);
        String waitText = delaySec >= 60 && delaySec % 60 == 0
                ? (delaySec / 60) + " phút"
                : delaySec + " giây";
        String msg = "Đã hẹn cuộc gọi giả từ " + call.who() + " đổ chuông sau " + waitText
                + (call.reminderMode ? " (chế độ nhắc việc có xác nhận, tự gọi lại sau " + call.reminderSnoozeMin + " phút nếu chưa hoàn thành)." : ".");
        return PluginToolProvider.result("success", msg, new JSONObject()
                .put("id", call.id)
                .put("caller", call.who())
                .put("delay_seconds", delaySec)
                .put("reminder_mode", call.reminderMode));
    }

    private static boolean matchesType(int type, String filter) {
        switch (filter) {
            case "missed": return type == CallLog.Calls.MISSED_TYPE;
            case "incoming": return type == CallLog.Calls.INCOMING_TYPE || type == CallLog.Calls.ANSWERED_EXTERNALLY_TYPE;
            case "outgoing": return type == CallLog.Calls.OUTGOING_TYPE;
            case "rejected": return type == CallLog.Calls.REJECTED_TYPE || type == CallLog.Calls.BLOCKED_TYPE;
            default: return true;
        }
    }

    private static String typeLabel(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE:
            case CallLog.Calls.ANSWERED_EXTERNALLY_TYPE: return "Cuộc gọi đến";
            case CallLog.Calls.OUTGOING_TYPE: return "Cuộc gọi đi";
            case CallLog.Calls.MISSED_TYPE: return "Cuộc gọi nhỡ";
            case CallLog.Calls.REJECTED_TYPE: return "Từ chối";
            case CallLog.Calls.BLOCKED_TYPE: return "Đã chặn";
            default: return "Cuộc gọi";
        }
    }

    private static long startOfTodayMs() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }
}
