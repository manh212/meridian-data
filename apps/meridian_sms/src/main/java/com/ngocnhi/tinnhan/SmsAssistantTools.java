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
                "Mở ứng dụng Tin nhắn Meridian, hộp thư chưa đọc, màn hình soạn tin hoặc cuộc trò chuyện cụ thể",
                "mode?: inbox (hộp thư) | unread (chưa đọc) | compose (soạn tin mới); sender?: tên hoặc số để mở thẳng cuộc trò chuyện", false));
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
        return arr.toString();
    }

    @Override
    public void execute(final Context context, final String tool, final String arguments, final Consumer<String> completion) {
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
        if ("unread".equals(mode)) {
            i.putExtra("do", "unread");
            c.startActivity(i);
            return PluginToolProvider.result("success", "Đang mở Hộp thư chưa đọc.", null);
        }
        c.startActivity(i);
        return PluginToolProvider.result("success", "Đang mở Tin nhắn Meridian.", null);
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
