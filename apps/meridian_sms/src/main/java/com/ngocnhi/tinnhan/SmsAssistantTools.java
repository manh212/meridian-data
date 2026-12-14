package com.ngocnhi.tinnhan;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bộ 16 công cụ Trợ lý giọng nói Meridian (PluginToolProvider) thuần Việt cho Tin nhắn Meridian.
 * Hỗ trợ đầy đủ đọc tin chưa đọc/mới nhất, đếm tin chưa đọc, lấy & sao chép OTP, gửi tin theo tên/số,
 * trả lời tin mới nhất, tìm kiếm tin nhắn, tóm tắt ngân hàng, đánh dấu đã đọc, mở app/cuộc trò chuyện,
 * kiểm tra tài khoản nhà mạng (USSD), quản lý biệt danh đọc riêng và cửa sổ nổi OTP / trả lời nhanh.
 */
@Keep
public final class SmsAssistantTools implements PluginToolProvider {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static volatile Handler mainHandler;

    private static Handler main() {
        Handler h = mainHandler;
        if (h == null) {
            h = new Handler(Looper.getMainLooper());
            mainHandler = h;
        }
        return h;
    }

    public SmsAssistantTools() {}

    @Override
    public String catalog(Context context) {
        if (!ReaderAccess.enabled(context)) return "[]";
        JSONArray arr = new JSONArray();
        arr.put(PluginToolProvider.tool("unread_count",
                "Kiểm tra nhanh số lượng tin nhắn chưa đọc và người gửi",
                "{}", false));
        arr.put(PluginToolProvider.tool("read_unread",
                "Đọc các tin nhắn SMS chưa đọc mới nhất",
                "limit?: số lượng tin tối đa từ 1 đến 20 (mặc định 5)", false));
        arr.put(PluginToolProvider.tool("read_latest",
                "Đọc các tin nhắn SMS mới nhất (toàn bộ hoặc lọc theo tên, biệt danh, số người gửi)",
                "limit?: số lượng tin từ 1 đến 20 (mặc định 5); sender?: tên, biệt danh hoặc số người gửi", false));
        arr.put(PluginToolProvider.tool("get_latest_otp",
                "Lấy, đọc từng chữ số và sao chép mã OTP mới nhất trong tin nhắn",
                "hours?: số giờ gần đây từ 1 đến 168 (mặc định 24); copy?: có tự sao chép hay không (mặc định true)", false));
        arr.put(PluginToolProvider.tool("send_sms",
                "Gửi tin nhắn SMS tới người nhận theo tên danh bạ, biệt danh hoặc số điện thoại",
                "recipient: tên, biệt danh hoặc số điện thoại người nhận; body: nội dung tin nhắn cần gửi", true));
        arr.put(PluginToolProvider.tool("reply_latest",
                "Trả lời nhanh tin nhắn đến gần nhất (ưu tiên tin chưa đọc gần nhất)",
                "body: nội dung câu trả lời", true));
        arr.put(PluginToolProvider.tool("search_messages",
                "Tìm tin nhắn SMS theo từ khóa nội dung hoặc tên, biệt danh, số người gửi",
                "query: từ khóa cần tìm; limit?: số kết quả tối đa từ 1 đến 25 (mặc định 10)", false));
        arr.put(PluginToolProvider.tool("bank_summary",
                "Tóm tắt tin nhắn ngân hàng và biến động số dư gần đây",
                "days?: số ngày gần đây từ 1 đến 30 (mặc định 1)", false));
        arr.put(PluginToolProvider.tool("mark_all_read",
                "Đánh dấu tất cả tin nhắn SMS là đã đọc",
                "{}", false));
        arr.put(PluginToolProvider.tool("mark_thread_read",
                "Đánh dấu đã đọc cuộc trò chuyện của một người gửi cụ thể",
                "sender: tên, biệt danh hoặc số điện thoại người gửi", false));
        arr.put(PluginToolProvider.tool("open_sms",
                "Mở ứng dụng Tin nhắn Meridian hoặc bất kỳ mục, hộp thư, tab quản lý, cài đặt hay cuộc trò chuyện nào",
                "mode?: inbox | unread | compose | manage | settings | trash | blocked | important | templates | scheduled | aliases | backup | restore | box_personal | box_otp | box_bank | box_carrier | box_promo; sender?: tên, biệt danh hoặc số để mở thẳng cuộc trò chuyện", false));
        arr.put(PluginToolProvider.tool("check_ussd",
                "Kiểm tra nhanh tài khoản nhà mạng qua mã USSD đã cấu hình",
                "{}", false));
        arr.put(PluginToolProvider.tool("set_alias",
                "Đặt hoặc xóa biệt danh giọng đọc riêng cho một số điện thoại hoặc đầu số tổng đài",
                "address: số điện thoại hoặc đầu số tổng đài; alias: biệt danh cần đặt (để trống để xóa)", false));
        arr.put(PluginToolProvider.tool("list_aliases",
                "Đọc danh sách các biệt danh giọng đọc riêng đã lưu",
                "{}", false));
        arr.put(PluginToolProvider.tool("open_overlay_otp",
                "Mở cửa sổ nổi chọn và sao chép mã OTP ngay trên màn hình hiện tại",
                "{}", false));
        arr.put(PluginToolProvider.tool("open_overlay_reply",
                "Mở cửa sổ nổi trả lời nhanh bằng tin mẫu cho tin nhắn đến gần nhất",
                "{}", false));
        arr.put(PluginToolProvider.tool("read_category",
                "Đọc tin nhắn SMS theo phân loại thông minh (cá nhân, mã OTP, ngân hàng, nhà mạng, khuyến mãi)",
                "category: personal | otp | bank | carrier | promo; limit?: số tin tối đa 1..20 (mặc định 5)", false));
        arr.put(PluginToolProvider.tool("important_messages",
                "Đọc danh sách các tin nhắn đã đánh dấu quan trọng",
                "limit?: số tin tối đa 1..20 (mặc định 10)", false));
        arr.put(PluginToolProvider.tool("manage_block",
                "Quản lý chặn số/người gửi, từ khóa chặn và đọc danh sách tin bị chặn",
                "action: list_senders | block_sender | unblock_sender | list_keywords | add_keyword | remove_keyword | list_blocked_messages; target?: số, tên người gửi hoặc từ khóa", false));
        arr.put(PluginToolProvider.tool("manage_trash",
                "Xem số lượng, đọc danh sách, khôi phục tất cả hoặc dọn sạch thùng rác tin nhắn",
                "action: count | list | restore_all | empty; limit?: số tin đọc khi action=list (mặc định 10)", false));
        arr.put(PluginToolProvider.tool("manage_templates",
                "Đọc, thêm mới hoặc xóa tin nhắn mẫu trả lời nhanh",
                "action: list | add | remove; text?: nội dung tin nhắn mẫu", false));
        arr.put(PluginToolProvider.tool("list_scheduled",
                "Đọc danh sách tin nhắn hẹn giờ đang chờ gửi hoặc hủy tất cả tin hẹn giờ",
                "action?: list | cancel_all (mặc định list)", false));
        arr.put(PluginToolProvider.tool("manage_settings",
                "Đọc hoặc bật/tắt các cài đặt trong Tin nhắn Meridian (tự sao chép OTP, đọc lại trước khi gửi, âm báo, thời gian hủy gửi, tự xóa OTP/khuyến mãi)",
                "setting?: all | auto_copy_otp | read_back | focus_sounds | sounds | undo_seconds | clean_otp_days | clean_promo_days; enabled?: boolean; value?: integer", false));
        arr.put(PluginToolProvider.tool("pin_thread",
                "Ghim lên đầu hoặc bỏ ghim cuộc trò chuyện với một người gửi",
                "sender: tên, biệt danh hoặc số điện thoại; pin?: true để ghim, false để bỏ ghim (mặc định true)", false));
        return arr.toString();
    }

    @Override
    public void execute(final Context context, final String tool, final String arguments, final Consumer<String> completion) {
        if (!ReaderAccess.enabled(context)) { postCallback(completion, PluginToolProvider.result("error", ReaderAccess.MESSAGE, null)); return; }
        final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        WORKER.execute(new Runnable() {
            @Override
            public void run() {
                String out;
                try {
                    JSONObject args = (arguments == null || arguments.trim().isEmpty())
                            ? new JSONObject()
                            : new JSONObject(arguments);
                    out = dispatch(app, tool == null ? "" : tool.trim(), args);
                } catch (Throwable t) {
                    TnInit.log(app, "AssistantTool:" + tool, TnInit.stack(t), false);
                    out = PluginToolProvider.result("error",
                            "Không thực hiện được lệnh tin nhắn: " + (t.getMessage() == null ? "lỗi không xác định" : t.getMessage()),
                            null);
                }
                final String resultJson = out;
                postCallback(completion, resultJson);
            }
        });
    }

    /** Cho phép chạy trực tiếp đồng bộ trong môi trường kiểm thử không có Android Looper. */
    String executeSyncForTest(Context c, String tool, String arguments) {
        try {
            JSONObject args = (arguments == null || arguments.trim().isEmpty())
                    ? new JSONObject()
                    : new JSONObject(arguments);
            return dispatch(c, tool == null ? "" : tool.trim(), args);
        } catch (Throwable t) {
            return PluginToolProvider.result("error",
                    "Không thực hiện được lệnh tin nhắn: " + (t.getMessage() == null ? "lỗi không xác định" : t.getMessage()),
                    null);
        }
    }

    private static void postCallback(final Consumer<String> completion, final String resultJson) {
        try {
            main().post(new Runnable() {
                @Override
                public void run() {
                    completion.accept(resultJson);
                }
            });
        } catch (Throwable noLooper) {
            completion.accept(resultJson);
        }
    }

    private String dispatch(Context c, String tool, JSONObject args) throws Exception {
        if (!ReaderAccess.enabled(c)) return PluginToolProvider.result("error", ReaderAccess.MESSAGE, null);
        switch (tool) {
            case "unread_count":
                return handleUnreadCount(c);
            case "read_unread":
                return handleReadUnread(c, args);
            case "read_latest":
                return handleReadLatest(c, args);
            case "get_latest_otp":
                return handleGetLatestOtp(c, args);
            case "send_sms":
                return handleSendSms(c, args);
            case "reply_latest":
                return handleReplyLatest(c, args);
            case "search_messages":
                return handleSearch(c, args);
            case "bank_summary":
                return handleBankSummary(c, args);
            case "mark_all_read":
                TnSms.markAllRead(c);
                TnNotify.updateBadge(c);
                return PluginToolProvider.result("success", "Đã đánh dấu tất cả tin nhắn là đã đọc.", null);
            case "mark_thread_read":
                return handleMarkThreadRead(c, args);
            case "open_sms":
                return handleOpenSms(c, args);
            case "check_ussd":
                return handleCheckUssd(c);
            case "set_alias":
                return handleSetAlias(c, args);
            case "list_aliases":
                return handleListAliases(c);
            case "open_overlay_otp":
                return handleOpenOverlayOtp(c);
            case "open_overlay_reply":
                return handleOpenOverlayReply(c);
            case "read_category":
                return handleReadCategory(c, args);
            case "important_messages":
                return handleImportantMessages(c, args);
            case "manage_block":
                return handleManageBlock(c, args);
            case "manage_trash":
                return handleManageTrash(c, args);
            case "manage_templates":
                return handleManageTemplates(c, args);
            case "list_scheduled":
                return handleListScheduled(c, args);
            case "manage_settings":
                return handleManageSettings(c, args);
            case "pin_thread":
                return handlePinThread(c, args);
            default:
                return PluginToolProvider.result("error", "Không có công cụ tin nhắn: " + tool, null);
        }
    }

    private String handleUnreadCount(Context c) throws Exception {
        List<TnSms.Msg> recent = TnSms.recent(c, 200);
        int total = 0;
        Map<String, Integer> bySender = new LinkedHashMap<>();
        for (TnSms.Msg m : recent) {
            if (!m.incoming() || m.read) continue;
            total++;
            String who = Tn.display(c, m.address);
            Integer cur = bySender.get(who);
            bySender.put(who, cur == null ? 1 : cur + 1);
        }
        if (total == 0) {
            return PluginToolProvider.result("success", "Hiện bạn không có tin nhắn chưa đọc nào.",
                    new JSONObject().put("total_unread", 0).put("text", ""));
        }
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        for (Map.Entry<String, Integer> e : bySender.entrySet()) {
            if (idx >= 5) break;
            if (idx > 0) sb.append(", ");
            sb.append(e.getKey());
            if (e.getValue() > 1) sb.append(" (").append(e.getValue()).append(" tin)");
            idx++;
        }
        if (bySender.size() > 5) sb.append(" và ").append(bySender.size() - 5).append(" người khác");
        String summary = "Gồm tin từ: " + sb + ".";
        return PluginToolProvider.result("success",
                "Bạn có " + total + " tin nhắn chưa đọc.",
                new JSONObject().put("total_unread", total).put("text", summary));
    }

    private String handleReadUnread(Context c, JSONObject args) throws Exception {
        int limit = Math.max(1, Math.min(20, args.optInt("limit", 5)));
        JSONArray items = new JSONArray();
        StringBuilder speech = new StringBuilder();
        int totalUnread = 0;
        for (TnSms.Msg m : TnSms.recent(c, 250)) {
            if (!m.incoming() || m.read) continue;
            totalUnread++;
            if (items.length() < limit) {
                JSONObject item = msgJson(c, m);
                items.put(item);
                appendSpokenItem(speech, items.length(), item);
            }
        }
        if (totalUnread == 0) {
            return PluginToolProvider.result("success", "Hiện không có tin nhắn chưa đọc nào.",
                    new JSONObject().put("total_unread", 0).put("messages", items));
        }
        String header = totalUnread == items.length()
                ? "Có " + totalUnread + " tin nhắn chưa đọc"
                : "Có " + totalUnread + " tin nhắn chưa đọc, đọc " + items.length() + " tin mới nhất";
        JSONObject data = new JSONObject()
                .put("total_unread", totalUnread)
                .put("shown", items.length())
                .put("text", speech.toString().trim())
                .put("messages", items);
        return PluginToolProvider.result("success", header, data);
    }

    private String handleReadLatest(Context c, JSONObject args) throws Exception {
        int limit = Math.max(1, Math.min(20, args.optInt("limit", 5)));
        String senderRaw = args.optString("sender", "").trim();
        String senderFilter = Tn.fold(senderRaw);
        JSONArray items = new JSONArray();
        StringBuilder speech = new StringBuilder();
        for (TnSms.Msg m : TnSms.recent(c, senderFilter.isEmpty() ? Math.max(limit * 3, 30) : 300)) {
            if (!senderFilter.isEmpty()) {
                String disp = Tn.fold(Tn.display(c, m.address));
                String addr = Tn.fold(m.address);
                if (!disp.contains(senderFilter) && !addr.contains(senderFilter)) continue;
            }
            JSONObject item = msgJson(c, m);
            items.put(item);
            appendSpokenItem(speech, items.length(), item);
            if (items.length() >= limit) break;
        }
        if (items.length() == 0) {
            return PluginToolProvider.result("success",
                    senderFilter.isEmpty() ? "Chưa có tin nhắn nào." : "Không tìm thấy tin nhắn nào của " + senderRaw + ".",
                    new JSONObject().put("messages", items));
        }
        String header = senderFilter.isEmpty()
                ? items.length() + " tin nhắn mới nhất"
                : items.length() + " tin nhắn mới nhất của " + senderRaw;
        return PluginToolProvider.result("success", header,
                new JSONObject().put("text", speech.toString().trim()).put("messages", items));
    }

    private String handleGetLatestOtp(Context c, JSONObject args) throws Exception {
        int hours = Math.max(1, Math.min(168, args.optInt("hours", 24)));
        boolean copy = args.optBoolean("copy", true);
        List<TnSms.Msg> otps = SmsQuickCommands.recentOtps(c, hours, 3);
        if (otps.isEmpty()) {
            return PluginToolProvider.result("success", "Không có mã OTP nào trong " + hours + " giờ qua.", null);
        }
        TnSms.Msg latest = otps.get(0);
        String code = TnSmart.otp(latest.body);
        if (copy && code != null) TnNotify.copy(c, code);
        String sender = Tn.display(c, latest.address);
        String age = SmsQuickCommands.ageText(latest.date);
        String digits = TnSmart.digits(code);
        JSONObject data = new JSONObject()
                .put("code", code)
                .put("digits", digits)
                .put("sender", sender)
                .put("age", age)
                .put("copied", copy);
        return PluginToolProvider.result("success",
                (copy ? "Đã sao chép mã " : "Mã OTP là ") + digits + " của " + sender + ", " + age + ".", data);
    }

    private String handleSendSms(Context c, JSONObject args) throws Exception {
        String recipient = args.optString("recipient", "").trim();
        String body = args.optString("body", "").trim();
        if (recipient.isEmpty() || body.isEmpty()) {
            return PluginToolProvider.result("error", "Cần nêu rõ người nhận và nội dung tin nhắn.", null);
        }
        String phone;
        String displayName;
        if (Tn.isPhone(recipient)) {
            phone = Tn.norm(recipient);
            displayName = Tn.display(c, phone);
        } else {
            List<String[]> matches = resolveRecipients(c, recipient);
            if (matches.isEmpty()) {
                return PluginToolProvider.result("error",
                        "Không tìm thấy số điện thoại nào cho \"" + recipient + "\" trong danh bạ hoặc biệt danh.", null);
            }
            if (matches.size() > 1) {
                JSONArray cands = new JSONArray();
                StringBuilder names = new StringBuilder();
                for (int i = 0; i < Math.min(5, matches.size()); i++) {
                    cands.put(new JSONObject().put("name", matches.get(i)[0]).put("phone", matches.get(i)[1]));
                    if (i > 0) names.append(", ");
                    names.append(matches.get(i)[0]).append(" (").append(Tn.spokenNumber(matches.get(i)[1])).append(")");
                }
                return PluginToolProvider.result("error",
                        "Có nhiều người trùng tên \"" + recipient + "\": " + names + ". Hãy nói rõ tên đầy đủ hoặc số điện thoại.",
                        new JSONObject().put("candidates", cands));
            }
            displayName = matches.get(0)[0];
            phone = matches.get(0)[1];
        }
        String err = TnSms.send(c, phone, body, TnSms.simSetting(c));
        if (err != null) {
            return PluginToolProvider.result("error", "Không gửi được tin tới " + displayName + ": " + err, null);
        }
        TnSound.play(c, TnSound.SENT);
        return PluginToolProvider.result("success",
                "Đã gửi tin nhắn tới " + displayName + " (" + Tn.spokenNumber(phone) + ").",
                new JSONObject().put("recipient", displayName).put("phone", phone).put("body", body));
    }

    private String handleReplyLatest(Context c, JSONObject args) throws Exception {
        String body = args.optString("body", "").trim();
        if (body.isEmpty()) {
            return PluginToolProvider.result("error", "Cần nêu rõ nội dung câu trả lời.", null);
        }
        TnSms.Msg target = null;
        TnSms.Msg fallback = null;
        for (TnSms.Msg m : TnSms.recent(c, 100)) {
            if (!m.incoming() || !Tn.isPhone(m.address)) continue;
            if (fallback == null) fallback = m;
            if (!m.read) {
                target = m;
                break;
            }
        }
        if (target == null) target = fallback;
        if (target == null) {
            return PluginToolProvider.result("error", "Không tìm thấy tin nhắn đến nào có số điện thoại để trả lời.", null);
        }
        String displayName = Tn.display(c, target.address);
        String err = TnSms.send(c, target.address, body, TnSms.simSetting(c));
        if (err != null) {
            return PluginToolProvider.result("error", "Không trả lời được tin cho " + displayName + ": " + err, null);
        }
        TnSms.markRead(c, target.thread);
        TnNotify.updateBadge(c);
        TnSound.play(c, TnSound.SENT);
        return PluginToolProvider.result("success",
                "Đã trả lời tin nhắn của " + displayName + ".",
                new JSONObject().put("recipient", displayName).put("phone", target.address).put("body", body));
    }

    private String handleSearch(Context c, JSONObject args) throws Exception {
        String query = args.optString("query", "").trim();
        int limit = Math.max(1, Math.min(25, args.optInt("limit", 10)));
        if (query.isEmpty()) {
            return PluginToolProvider.result("error", "Hãy nêu từ khóa cần tìm trong tin nhắn.", null);
        }
        List<TnSms.Msg> found = TnSms.search(c, query, limit);
        JSONArray items = new JSONArray();
        StringBuilder speech = new StringBuilder();
        for (TnSms.Msg m : found) {
            JSONObject item = msgJson(c, m);
            items.put(item);
            if (items.length() <= 5) appendSpokenItem(speech, items.length(), item);
        }
        if (found.isEmpty()) {
            return PluginToolProvider.result("success",
                    "Không tìm thấy tin nhắn nào khớp với \"" + query + "\".",
                    new JSONObject().put("query", query).put("count", 0).put("messages", items));
        }
        return PluginToolProvider.result("success",
                "Tìm thấy " + found.size() + " tin nhắn khớp với \"" + query + "\"",
                new JSONObject()
                        .put("query", query)
                        .put("count", found.size())
                        .put("text", speech.toString().trim())
                        .put("messages", items));
    }

    private String handleBankSummary(Context c, JSONObject args) throws Exception {
        int days = Math.max(1, Math.min(30, args.optInt("days", 1)));
        long cutoff = System.currentTimeMillis() - days * 86400000L;
        JSONArray items = new JSONArray();
        StringBuilder speech = new StringBuilder();
        for (TnSms.Msg m : TnSms.recent(c, 300)) {
            if (m.date < cutoff) break;
            if (!m.incoming()) continue;
            String sum = TnSmart.bankSummary(m.address, m.body);
            if (sum == null && !TnSmart.isBankSender(m.address)) continue;
            String bank = Tn.display(c, m.address);
            String time = Tn.time(m.date);
            String text = sum != null ? sum : TnSmart.spoken(m.address, m.body);
            items.put(new JSONObject()
                    .put("bank", bank)
                    .put("time", time)
                    .put("summary", text));
            if (items.length() <= 5) {
                if (speech.length() > 0) speech.append(" ");
                speech.append(items.length()).append(". ").append(bank).append(", ").append(time).append(": ").append(text);
                if (!text.endsWith(".")) speech.append(".");
            }
            if (items.length() >= 15) break;
        }
        String period = days == 1 ? "hôm nay" : days + " ngày qua";
        if (items.length() == 0) {
            return PluginToolProvider.result("success",
                    "Không có tin nhắn ngân hàng nào trong " + period + ".",
                    new JSONObject().put("days", days).put("transactions", items));
        }
        return PluginToolProvider.result("success",
                "Có " + items.length() + " tin nhắn ngân hàng trong " + period,
                new JSONObject()
                        .put("days", days)
                        .put("text", speech.toString().trim())
                        .put("transactions", items));
    }

    private String handleMarkThreadRead(Context c, JSONObject args) throws Exception {
        String senderRaw = args.optString("sender", "").trim();
        String sender = Tn.fold(senderRaw);
        if (sender.isEmpty()) {
            return PluginToolProvider.result("error", "Cần nêu tên, biệt danh hoặc số người gửi.", null);
        }
        int marked = 0;
        for (TnSms.Conv v : TnSms.conversations(c)) {
            if (Tn.fold(v.name).contains(sender)
                    || Tn.fold(Tn.display(c, v.address)).contains(sender)
                    || Tn.fold(v.address).contains(sender)) {
                TnSms.markRead(c, v.thread);
                marked++;
            }
        }
        TnNotify.updateBadge(c);
        return PluginToolProvider.result("success",
                marked > 0 ? "Đã đánh dấu đã đọc " + marked + " cuộc trò chuyện của " + senderRaw + "."
                        : "Không tìm thấy cuộc trò chuyện nào của " + senderRaw + ".", null);
    }

    private String handleOpenSms(Context c, JSONObject args) throws Exception {
        String mode = args.optString("mode", "inbox").trim().toLowerCase();
        String senderRaw = args.optString("sender", "").trim();
        if (!senderRaw.isEmpty()) {
            String f = Tn.fold(senderRaw);
            for (TnSms.Conv v : TnSms.conversations(c)) {
                if (Tn.fold(v.name).contains(f)
                        || Tn.fold(Tn.display(c, v.address)).contains(f)
                        || Tn.fold(v.address).contains(f)) {
                    Intent open = TnComponents.threadIntent(c)
                            .putExtra("thread", v.thread)
                            .putExtra("address", v.address)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(open);
                    return PluginToolProvider.result("success",
                            "Đang mở cuộc trò chuyện với " + Tn.display(c, v.address) + ".", null);
                }
            }
            return PluginToolProvider.result("error", "Không tìm thấy cuộc trò chuyện nào của " + senderRaw + ".", null);
        }
        if ("compose".equals(mode)) {
            Intent i = TnComponents.threadIntent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return PluginToolProvider.result("success", "Đang mở màn hình Soạn tin nhắn mới.", null);
        }
        Intent i = TnComponents.conversationsIntent(c)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String label = "Tin nhắn Meridian";
        switch (mode) {
            case "unread":
                i.putExtra("do", "unread");
                label = "Hộp thư chưa đọc";
                break;
            case "manage":
                i.putExtra("do", "manage");
                label = "mục Quản lý và dọn dẹp tin nhắn";
                break;
            case "settings":
                i.putExtra("do", "settings");
                label = "Cài đặt Tin nhắn Meridian";
                break;
            case "trash":
                i.putExtra("do", "trash");
                label = "Thùng rác tin nhắn";
                break;
            case "blocked":
                i.putExtra("do", "blocked");
                label = "danh sách Tin bị chặn";
                break;
            case "important":
                i.putExtra("do", "important");
                label = "danh sách Tin quan trọng";
                break;
            case "templates":
                i.putExtra("do", "templates");
                label = "danh sách Tin nhắn mẫu";
                break;
            case "scheduled":
                i.putExtra("do", "scheduled");
                label = "danh sách Tin nhắn hẹn giờ";
                break;
            case "aliases":
                i.putExtra("do", "aliases");
                label = "danh sách Biệt danh đọc riêng";
                break;
            case "backup":
                i.putExtra("do", "backup");
                label = "mục Sao lưu tin nhắn";
                break;
            case "restore":
                i.putExtra("do", "restore");
                label = "mục Khôi phục tin nhắn";
                break;
            case "box_personal":
                i.putExtra("do", "box_personal");
                label = "Hộp thư Cá nhân";
                break;
            case "box_otp":
                i.putExtra("do", "box_otp");
                label = "Hộp thư Mã OTP";
                break;
            case "box_bank":
                i.putExtra("do", "box_bank");
                label = "Hộp thư Ngân hàng";
                break;
            case "box_carrier":
                i.putExtra("do", "box_carrier");
                label = "Hộp thư Nhà mạng";
                break;
            case "box_promo":
                i.putExtra("do", "box_promo");
                label = "Hộp thư Khuyến mãi";
                break;
            default:
                i.putExtra("do", "inbox");
                break;
        }
        c.startActivity(i);
        return PluginToolProvider.result("success", "Đang mở " + label + ".", new JSONObject().put("mode", mode));
    }

    private String handleCheckUssd(Context c) {
        Intent i = TnComponents.conversationsIntent(c)
                .putExtra("do", "ussd")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        c.startActivity(i);
        return PluginToolProvider.result("success", "Đang kiểm tra tài khoản nhà mạng.", null);
    }

    private String handleSetAlias(Context c, JSONObject args) throws Exception {
        String address = args.optString("address", "").trim();
        String alias = args.optString("alias", "").trim();
        if (address.isEmpty()) {
            return PluginToolProvider.result("error", "Cần cung cấp số điện thoại hoặc đầu số tổng đài.", null);
        }
        Tn.setAlias(c, address, alias);
        String msg = alias.isEmpty()
                ? "Đã xóa biệt danh đọc riêng của " + Tn.spokenNumber(address) + "."
                : "Đã đặt biệt danh đọc riêng cho " + Tn.spokenNumber(address) + " là \"" + alias + "\".";
        return PluginToolProvider.result("success", msg,
                new JSONObject().put("address", Tn.norm(address)).put("alias", alias));
    }

    private String handleListAliases(Context c) throws Exception {
        List<String[]> list = Tn.allAliases(c);
        JSONArray arr = new JSONArray();
        StringBuilder speech = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            String[] pair = list.get(i);
            arr.put(new JSONObject().put("address", pair[0]).put("alias", pair[1]));
            if (i < 8) {
                if (speech.length() > 0) speech.append(", ");
                speech.append(Tn.spokenNumber(pair[0])).append(" là ").append(pair[1]);
            }
        }
        if (list.isEmpty()) {
            return PluginToolProvider.result("success", "Hiện chưa có biệt danh đọc riêng nào.",
                    new JSONObject().put("aliases", arr));
        }
        return PluginToolProvider.result("success",
                "Có " + list.size() + " biệt danh đọc riêng",
                new JSONObject().put("text", speech.toString() + ".").put("aliases", arr));
    }

    private String handleOpenOverlayOtp(final Context c) {
        List<TnSms.Msg> otps = SmsQuickCommands.recentOtps(c, 24, 6);
        if (otps.isEmpty()) {
            return PluginToolProvider.result("success", "Không có mã OTP nào trong 24 giờ qua.", null);
        }
        try {
            main().post(new Runnable() {
                @Override
                public void run() {
                    SmsQuickCommands.launchOverlayOtp(c);
                }
            });
        } catch (Throwable ignored) {
        }
        return PluginToolProvider.result("success",
                "Đã mở cửa sổ nổi chọn " + otps.size() + " mã OTP gần đây.", null);
    }

    private String handleOpenOverlayReply(final Context c) {
        List<TnSms.Conv> convs = TnSms.conversations(c);
        TnSms.Conv target = null;
        for (TnSms.Conv v : convs) {
            if (v.unread > 0 && Tn.isPhone(v.address)) { target = v; break; }
        }
        if (target == null) {
            for (TnSms.Conv v : convs) {
                if (Tn.isPhone(v.address)) { target = v; break; }
            }
        }
        if (target == null) {
            return PluginToolProvider.result("success", "Không tìm thấy cuộc trò chuyện nào để trả lời nhanh.", null);
        }
        final String displayName = Tn.display(c, target.address);
        try {
            main().post(new Runnable() {
                @Override
                public void run() {
                    SmsQuickCommands.launchOverlayQuickReply(c);
                }
            });
        } catch (Throwable ignored) {
        }
        return PluginToolProvider.result("success",
                "Đã mở cửa sổ nổi trả lời nhanh cho " + displayName + ".", null);
    }

    private String handleReadCategory(Context c, JSONObject args) throws Exception {
        String catRaw = args.optString("category", "").trim().toLowerCase();
        int limit = Math.max(1, Math.min(20, args.optInt("limit", 5)));
        int targetCat;
        String catLabel;
        switch (catRaw) {
            case "personal":
                targetCat = TnSmart.CAT_PERSONAL;
                catLabel = "Cá nhân";
                break;
            case "otp":
                targetCat = TnSmart.CAT_OTP;
                catLabel = "Mã OTP";
                break;
            case "bank":
                targetCat = TnSmart.CAT_BANK;
                catLabel = "Ngân hàng";
                break;
            case "carrier":
                targetCat = TnSmart.CAT_CARRIER;
                catLabel = "Nhà mạng";
                break;
            case "promo":
                targetCat = TnSmart.CAT_PROMO;
                catLabel = "Khuyến mãi";
                break;
            default:
                return PluginToolProvider.result("error", "Phân loại không hợp lệ. Hãy chọn cá nhân, mã OTP, ngân hàng, nhà mạng hoặc khuyến mãi.", null);
        }
        JSONArray items = new JSONArray();
        StringBuilder speech = new StringBuilder();
        for (TnSms.Msg m : TnSms.recent(c, 250)) {
            if (!m.incoming()) continue;
            if (TnSmart.category(m.address, m.body) != targetCat) continue;
            JSONObject item = msgJson(c, m);
            items.put(item);
            appendSpokenItem(speech, items.length(), item);
            if (items.length() >= limit) break;
        }
        if (items.length() == 0) {
            return PluginToolProvider.result("success", "Không có tin nhắn nào thuộc nhóm " + catLabel + ".",
                    new JSONObject().put("category", catRaw).put("count", 0).put("messages", items));
        }
        return PluginToolProvider.result("success",
                "Có " + items.length() + " tin nhắn nhóm " + catLabel + " gần đây: " + speech,
                new JSONObject().put("category", catRaw).put("count", items.length()).put("messages", items));
    }

    private String handleImportantMessages(Context c, JSONObject args) throws Exception {
        int limit = Math.max(1, Math.min(20, args.optInt("limit", 10)));
        List<TnSms.Msg> all = TnTrash.importantMessages(c);
        if (all.isEmpty()) {
            return PluginToolProvider.result("success", "Chưa có tin nhắn nào được đánh dấu quan trọng.",
                    new JSONObject().put("count", 0).put("messages", new JSONArray()));
        }
        JSONArray items = new JSONArray();
        StringBuilder speech = new StringBuilder();
        for (int i = 0; i < Math.min(limit, all.size()); i++) {
            JSONObject item = msgJson(c, all.get(i));
            items.put(item);
            appendSpokenItem(speech, items.length(), item);
        }
        return PluginToolProvider.result("success",
                "Có " + all.size() + " tin nhắn quan trọng: " + speech,
                new JSONObject().put("count", all.size()).put("messages", items));
    }

    private String handleManageBlock(Context c, JSONObject args) throws Exception {
        String action = args.optString("action", "list_senders").trim().toLowerCase();
        String target = args.optString("target", "").trim();
        switch (action) {
            case "block_sender": {
                if (target.isEmpty()) return PluginToolProvider.result("error", "Cần nêu số điện thoại hoặc tên người gửi muốn chặn.", null);
                TnBlock.setBlocked(c, target, true);
                String name = Tn.display(c, target);
                return PluginToolProvider.result("success", "Đã chặn người gửi " + name + ".",
                        new JSONObject().put("target", target).put("blocked", true));
            }
            case "unblock_sender": {
                if (target.isEmpty()) return PluginToolProvider.result("error", "Cần nêu số điện thoại hoặc tên người gửi muốn bỏ chặn.", null);
                TnBlock.setBlocked(c, target, false);
                String name = Tn.display(c, target);
                return PluginToolProvider.result("success", "Đã bỏ chặn người gửi " + name + ".",
                        new JSONObject().put("target", target).put("blocked", false));
            }
            case "list_senders": {
                List<String> who = TnBlock.senderList(c);
                if (who.isEmpty()) {
                    return PluginToolProvider.result("success", "Chưa có số hay người gửi nào bị chặn.",
                            new JSONObject().put("count", 0).put("senders", new JSONArray()));
                }
                JSONArray arr = new JSONArray();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < who.size(); i++) {
                    String name = Tn.display(c, who.get(i));
                    arr.put(name);
                    if (i > 0) sb.append(", ");
                    sb.append(name);
                }
                return PluginToolProvider.result("success",
                        "Đang chặn " + who.size() + " người gửi: " + sb + ".",
                        new JSONObject().put("count", who.size()).put("senders", arr));
            }
            case "list_keywords": {
                List<String> kw = TnBlock.keywords(c);
                if (kw.isEmpty()) {
                    return PluginToolProvider.result("success", "Chưa có từ khóa chặn nào.",
                            new JSONObject().put("count", 0).put("keywords", new JSONArray()));
                }
                JSONArray arr = new JSONArray();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < kw.size(); i++) {
                    arr.put(kw.get(i));
                    if (i > 0) sb.append(", ");
                    sb.append(kw.get(i));
                }
                return PluginToolProvider.result("success",
                        "Đang chặn " + kw.size() + " từ khóa: " + sb + ".",
                        new JSONObject().put("count", kw.size()).put("keywords", arr));
            }
            case "add_keyword": {
                if (target.isEmpty()) return PluginToolProvider.result("error", "Cần nêu từ khóa muốn chặn.", null);
                List<String> kw = new ArrayList<>(TnBlock.keywords(c));
                String ft = Tn.fold(target);
                for (String existing : kw) {
                    if (Tn.fold(existing).equals(ft)) {
                        return PluginToolProvider.result("success", "Từ khóa " + target + " đã có sẵn trong danh sách chặn.", null);
                    }
                }
                kw.add(target);
                TnBlock.saveKeywords(c, kw);
                return PluginToolProvider.result("success", "Đã thêm từ khóa chặn " + target + ".",
                        new JSONObject().put("keyword", target));
            }
            case "remove_keyword": {
                if (target.isEmpty()) return PluginToolProvider.result("error", "Cần nêu từ khóa muốn bỏ chặn.", null);
                List<String> kw = new ArrayList<>(TnBlock.keywords(c));
                String ft = Tn.fold(target);
                boolean removed = false;
                for (int i = kw.size() - 1; i >= 0; i--) {
                    if (Tn.fold(kw.get(i)).equals(ft)) {
                        kw.remove(i);
                        removed = true;
                    }
                }
                if (!removed) return PluginToolProvider.result("error", "Không tìm thấy từ khóa chặn " + target + ".", null);
                TnBlock.saveKeywords(c, kw);
                return PluginToolProvider.result("success", "Đã bỏ chặn từ khóa " + target + ".",
                        new JSONObject().put("keyword", target));
            }
            case "list_blocked_messages": {
                List<TnTrash.Entry> blocked = TnBlock.list(c);
                if (blocked.isEmpty()) {
                    return PluginToolProvider.result("success", "Chưa có tin nhắn bị chặn nào.",
                            new JSONObject().put("count", 0).put("messages", new JSONArray()));
                }
                int limit = Math.max(1, Math.min(15, args.optInt("limit", 5)));
                JSONArray arr = new JSONArray();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(limit, blocked.size()); i++) {
                    TnTrash.Entry e = blocked.get(i);
                    String sender = Tn.display(c, e.address);
                    String body = e.body == null ? "" : e.body.trim();
                    arr.put(new JSONObject().put("sender", sender).put("body", body));
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(i + 1).append(". ").append(sender).append(": ").append(body).append(".");
                }
                return PluginToolProvider.result("success",
                        "Có " + blocked.size() + " tin bị chặn: " + sb,
                        new JSONObject().put("count", blocked.size()).put("messages", arr));
            }
            default:
                return PluginToolProvider.result("error", "Thao tác chặn không hợp lệ: " + action, null);
        }
    }

    private String handleManageTrash(Context c, JSONObject args) throws Exception {
        String action = args.optString("action", "count").trim().toLowerCase();
        switch (action) {
            case "count": {
                int n = TnTrash.count(c);
                return PluginToolProvider.result("success",
                        n == 0 ? "Thùng rác tin nhắn đang trống." : "Thùng rác tin nhắn đang có " + n + " tin nhắn.",
                        new JSONObject().put("count", n));
            }
            case "list": {
                List<TnTrash.Entry> list = TnTrash.list(c);
                if (list.isEmpty()) {
                    return PluginToolProvider.result("success", "Thùng rác tin nhắn đang trống.",
                            new JSONObject().put("count", 0).put("messages", new JSONArray()));
                }
                int limit = Math.max(1, Math.min(15, args.optInt("limit", 5)));
                JSONArray arr = new JSONArray();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(limit, list.size()); i++) {
                    TnTrash.Entry e = list.get(i);
                    String sender = Tn.display(c, e.address);
                    String body = e.body == null ? "" : e.body.trim();
                    arr.put(new JSONObject().put("sender", sender).put("body", body));
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(i + 1).append(". ").append(sender).append(": ").append(body).append(".");
                }
                return PluginToolProvider.result("success",
                        "Thùng rác có " + list.size() + " tin: " + sb,
                        new JSONObject().put("count", list.size()).put("messages", arr));
            }
            case "restore_all": {
                int n = TnTrash.restore(c, new TnTrash.Pick() {
                    public boolean ok(TnTrash.Entry e) { return true; }
                });
                return PluginToolProvider.result("success",
                        n == 0 ? "Thùng rác đang trống, không có tin để khôi phục." : "Đã khôi phục " + n + " tin nhắn từ thùng rác.",
                        new JSONObject().put("restored", n));
            }
            case "empty": {
                int n = TnTrash.forget(c, new TnTrash.Pick() {
                    public boolean ok(TnTrash.Entry e) { return true; }
                });
                return PluginToolProvider.result("success",
                        n == 0 ? "Thùng rác tin nhắn vốn đã trống." : "Đã dọn sạch " + n + " tin nhắn trong thùng rác.",
                        new JSONObject().put("deleted", n));
            }
            default:
                return PluginToolProvider.result("error", "Thao tác thùng rác không hợp lệ: " + action, null);
        }
    }

    private String handleManageTemplates(Context c, JSONObject args) throws Exception {
        String action = args.optString("action", "list").trim().toLowerCase();
        String text = args.optString("text", "").trim();
        List<String> list = new ArrayList<>(Tn.list(c, "templates", ConversationsActivity.TEMPLATES));
        switch (action) {
            case "list": {
                if (list.isEmpty()) {
                    return PluginToolProvider.result("success", "Chưa có tin nhắn mẫu nào.",
                            new JSONObject().put("count", 0).put("templates", new JSONArray()));
                }
                JSONArray arr = new JSONArray();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < list.size(); i++) {
                    arr.put(list.get(i));
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(i + 1).append(". ").append(list.get(i));
                }
                return PluginToolProvider.result("success",
                        "Có " + list.size() + " tin nhắn mẫu: " + sb,
                        new JSONObject().put("count", list.size()).put("templates", arr));
            }
            case "add": {
                if (text.isEmpty()) return PluginToolProvider.result("error", "Cần nêu nội dung tin nhắn mẫu muốn thêm.", null);
                list.add(text);
                Tn.saveList(c, "templates", list);
                return PluginToolProvider.result("success", "Đã thêm tin nhắn mẫu: " + text,
                        new JSONObject().put("text", text).put("count", list.size()));
            }
            case "remove": {
                if (text.isEmpty()) return PluginToolProvider.result("error", "Cần nêu nội dung tin nhắn mẫu muốn xóa.", null);
                String ft = Tn.fold(text);
                boolean removed = false;
                for (int i = list.size() - 1; i >= 0; i--) {
                    if (Tn.fold(list.get(i)).contains(ft)) {
                        list.remove(i);
                        removed = true;
                        break;
                    }
                }
                if (!removed) return PluginToolProvider.result("error", "Không tìm thấy tin nhắn mẫu khớp với " + text + ".", null);
                Tn.saveList(c, "templates", list);
                return PluginToolProvider.result("success", "Đã xóa tin nhắn mẫu.",
                        new JSONObject().put("count", list.size()));
            }
            default:
                return PluginToolProvider.result("error", "Thao tác tin nhắn mẫu không hợp lệ: " + action, null);
        }
    }

    private String handleListScheduled(Context c, JSONObject args) throws Exception {
        String action = args.optString("action", "list").trim().toLowerCase();
        JSONArray s = Tn.jsonArray(c, "scheduled");
        if ("cancel_all".equals(action)) {
            int count = s.length();
            for (int i = 0; i < count; i++) {
                JSONObject o = s.optJSONObject(i);
                if (o != null) TnSms.cancelScheduled(c, o.optLong("id"));
            }
            return PluginToolProvider.result("success",
                    count == 0 ? "Không có tin nhắn hẹn giờ nào để hủy." : "Đã hủy " + count + " tin nhắn hẹn giờ.",
                    new JSONObject().put("cancelled", count));
        }
        if (s.length() == 0) {
            return PluginToolProvider.result("success", "Không có tin nhắn hẹn giờ nào đang chờ gửi.",
                    new JSONObject().put("count", 0).put("items", new JSONArray()));
        }
        JSONArray arr = new JSONArray();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            JSONObject o = s.optJSONObject(i);
            if (o == null) continue;
            String who = Tn.display(c, o.optString("address"));
            String when = Tn.whenSpoken(o.optLong("at"));
            String body = o.optString("body", "");
            arr.put(new JSONObject().put("recipient", who).put("when", when).put("body", body));
            if (sb.length() > 0) sb.append(" ");
            sb.append(arr.length()).append(". Gửi ").append(who).append(" lúc ").append(when).append(": ").append(body).append(".");
        }
        return PluginToolProvider.result("success",
                "Có " + arr.length() + " tin nhắn hẹn giờ: " + sb,
                new JSONObject().put("count", arr.length()).put("items", arr));
    }

    private String handleManageSettings(Context c, JSONObject args) throws Exception {
        android.content.SharedPreferences p = Tn.prefs(c);
        String setting = args.optString("setting", "all").trim().toLowerCase();
        if ("all".equals(setting) || setting.isEmpty()) {
            boolean autoOtp = p.getBoolean("auto_copy_otp", false);
            boolean readBack = p.getBoolean("read_back", false);
            boolean focusSounds = p.getBoolean("focus_sounds", true);
            boolean sounds = p.getBoolean("sounds", true);
            int undo = p.getInt("undo_seconds", 0);
            int cleanOtp = p.getInt("clean_otp_days", 0);
            int cleanPromo = p.getInt("clean_promo_days", 0);
            String summary = "Cài đặt Tin nhắn Meridian: "
                    + "Tự sao chép mã OTP " + (autoOtp ? "đang bật" : "đang tắt")
                    + "; Đọc lại tin trước khi gửi " + (readBack ? "đang bật" : "đang tắt")
                    + "; Âm khi vuốt " + (focusSounds ? "đang bật" : "đang tắt")
                    + "; Âm báo tin mới " + (sounds ? "đang bật" : "đang tắt")
                    + "; Thời gian hủy gửi " + (undo == 0 ? "gửi ngay" : undo + " giây")
                    + "; Tự xóa mã OTP " + (cleanOtp == 0 ? "đang tắt" : "sau " + cleanOtp + " ngày")
                    + "; Tự xóa khuyến mãi " + (cleanPromo == 0 ? "đang tắt" : "sau " + cleanPromo + " ngày") + ".";
            return PluginToolProvider.result("success", summary, new JSONObject()
                    .put("auto_copy_otp", autoOtp)
                    .put("read_back", readBack)
                    .put("focus_sounds", focusSounds)
                    .put("sounds", sounds)
                    .put("undo_seconds", undo)
                    .put("clean_otp_days", cleanOtp)
                    .put("clean_promo_days", cleanPromo));
        }
        switch (setting) {
            case "auto_copy_otp":
            case "read_back":
            case "focus_sounds":
            case "sounds": {
                boolean def = "focus_sounds".equals(setting) || "sounds".equals(setting);
                boolean next = args.has("enabled") ? args.optBoolean("enabled") : !p.getBoolean(setting, def);
                p.edit().putBoolean(setting, next).apply();
                String label = "auto_copy_otp".equals(setting) ? "Tự sao chép mã OTP"
                        : "read_back".equals(setting) ? "Đọc lại tin trước khi gửi"
                        : "focus_sounds".equals(setting) ? "Âm khi vuốt qua tin nhắn"
                        : "Âm báo tin nhắn";
                return PluginToolProvider.result("success",
                        "Đã " + (next ? "bật" : "tắt") + " " + label + ".",
                        new JSONObject().put("setting", setting).put("enabled", next));
            }
            case "undo_seconds": {
                int v = Math.max(0, Math.min(15, args.optInt("value", 0)));
                p.edit().putInt("undo_seconds", v).apply();
                return PluginToolProvider.result("success",
                        v == 0 ? "Đã đặt gửi tin ngay, không chờ hủy." : "Đã đặt thời gian hủy gửi là " + v + " giây.",
                        new JSONObject().put("setting", setting).put("value", v));
            }
            case "clean_otp_days": {
                int v = Math.max(0, Math.min(30, args.optInt("value", 0)));
                p.edit().putInt("clean_otp_days", v).apply();
                return PluginToolProvider.result("success",
                        v == 0 ? "Đã tắt tự xóa mã OTP." : "Đã đặt tự xóa mã OTP sau " + v + " ngày.",
                        new JSONObject().put("setting", setting).put("value", v));
            }
            case "clean_promo_days": {
                int v = Math.max(0, Math.min(365, args.optInt("value", 0)));
                p.edit().putInt("clean_promo_days", v).apply();
                return PluginToolProvider.result("success",
                        v == 0 ? "Đã tắt tự xóa tin khuyến mãi." : "Đã đặt tự xóa tin khuyến mãi sau " + v + " ngày.",
                        new JSONObject().put("setting", setting).put("value", v));
            }
            default:
                return PluginToolProvider.result("error", "Không có cài đặt tin nhắn tên " + setting + ".", null);
        }
    }

    private String handlePinThread(Context c, JSONObject args) throws Exception {
        String senderRaw = args.optString("sender", "").trim();
        boolean pin = args.optBoolean("pin", true);
        if (senderRaw.isEmpty()) {
            return PluginToolProvider.result("error", "Cần nêu tên, biệt danh hoặc số điện thoại cần " + (pin ? "ghim" : "bỏ ghim") + ".", null);
        }
        String f = Tn.fold(senderRaw);
        String matchedAddress = null;
        String matchedName = null;
        for (TnSms.Conv v : TnSms.conversations(c)) {
            if (Tn.fold(v.name).contains(f)
                    || Tn.fold(Tn.display(c, v.address)).contains(f)
                    || Tn.fold(v.address).contains(f)) {
                matchedAddress = v.address;
                matchedName = Tn.display(c, v.address);
                break;
            }
        }
        if (matchedAddress == null) {
            if (Tn.isPhone(senderRaw)) {
                matchedAddress = senderRaw;
                matchedName = Tn.display(c, senderRaw);
            } else {
                return PluginToolProvider.result("error", "Không tìm thấy cuộc trò chuyện nào của " + senderRaw + ".", null);
            }
        }
        Tn.prefs(c).edit().putBoolean("pin_" + Tn.norm(matchedAddress), pin).apply();
        return PluginToolProvider.result("success",
                "Đã " + (pin ? "ghim" : "bỏ ghim") + " cuộc trò chuyện với " + matchedName + ".",
                new JSONObject().put("sender", matchedName).put("address", matchedAddress).put("pinned", pin));
    }

    private void appendSpokenItem(StringBuilder speech, int index, JSONObject item) {
        if (speech.length() > 0) speech.append(" ");
        String sender = item.optString("sender", "");
        boolean incoming = item.optBoolean("incoming", true);
        String age = item.optString("age", item.optString("time", ""));
        String spoken = item.optString("spoken", item.optString("body", ""));
        speech.append(index).append(". ");
        if (!incoming) speech.append("Bạn gửi tới ");
        speech.append(sender);
        if (!age.isEmpty()) speech.append(", ").append(age);
        speech.append(": ").append(spoken);
        if (!spoken.endsWith(".") && !spoken.endsWith("?") && !spoken.endsWith("!")) speech.append(".");
    }

    private JSONObject msgJson(Context c, TnSms.Msg m) throws Exception {
        return new JSONObject()
                .put("sender", Tn.display(c, m.address))
                .put("address", m.address)
                .put("incoming", m.incoming())
                .put("read", m.read)
                .put("time", Tn.time(m.date))
                .put("age", SmsQuickCommands.ageText(m.date))
                .put("spoken", m.incoming() ? TnSmart.spoken(m.address, m.body) : m.body)
                .put("body", m.body);
    }

    /** Tìm số điện thoại theo biệt danh hoặc danh bạ. */
    private List<String[]> resolveRecipients(Context c, String query) {
        String fq = Tn.fold(query);
        Map<String, String> byPhone = new LinkedHashMap<>();
        // 1. Khớp biệt danh đọc riêng (C6)
        for (String[] pair : Tn.allAliases(c)) {
            if (Tn.isPhone(pair[0]) && Tn.fold(pair[1]).contains(fq)) {
                byPhone.put(Tn.norm(pair[0]), pair[1]);
            }
        }
        // 2. Khớp danh bạ
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            while (cu != null && cu.moveToNext()) {
                String name = cu.getString(0);
                String num = cu.getString(1);
                if (name == null || num == null) continue;
                if (Tn.fold(name).contains(fq) && Tn.isPhone(num)) {
                    String norm = Tn.norm(num);
                    if (!byPhone.containsKey(norm)) byPhone.put(norm, name);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        List<String[]> out = new ArrayList<>();
        for (Map.Entry<String, String> e : byPhone.entrySet()) {
            out.add(new String[]{e.getValue(), e.getKey()});
        }
        return out;
    }
}
