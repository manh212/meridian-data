package com.ngocnhi.tinnhan;

import android.content.Context;
import android.content.Intent;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

/**
 * 9 lệnh nhanh của Tin nhắn Meridian hiển thị trong Danh sách lệnh Meridian
 * (gắn được vào cử chỉ màn hình, phím tắt bàn phím, Menu Meridian và lệnh giọng nói),
 * bao gồm cả Cửa sổ nổi chọn mã OTP và Trả lời nhanh (A2 + A3).
 */
@Keep
public final class SmsQuickCommands implements PluginCommandHost {
    public SmsQuickCommands() {}

    @Override
    public String execute(Context context, String focusedText, String clipboardText) {
        Intent i = TnComponents.conversationsIntent(context)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(i);
        return "Đang mở Tin nhắn Meridian";
    }

    static String ageText(long dateMs) {
        long diffMin = Math.max(0L, (System.currentTimeMillis() - dateMs) / 60000L);
        if (diffMin < 1) return "vừa xong";
        if (diffMin < 60) return diffMin + " phút trước";
        long h = diffMin / 60;
        if (h < 24) return h + " giờ trước";
        return Tn.time(dateMs);
    }

    /** Tìm danh sách mã OTP gần nhất (tối đa maxItems) trong khoảng hours giờ. */
    static List<TnSms.Msg> recentOtps(Context context, int hours, int maxItems) {
        long cutoff = System.currentTimeMillis() - hours * 3600000L;
        List<TnSms.Msg> out = new ArrayList<>();
        LinkedHashSet<String> seenCodes = new LinkedHashSet<>();
        for (TnSms.Msg m : TnSms.recent(context, 150)) {
            if (m.date < cutoff) break;
            if (!m.incoming()) continue;
            String code = TnSmart.otp(m.body);
            if (code != null && seenCodes.add(code)) {
                out.add(m);
                if (out.size() >= maxItems) break;
            }
        }
        return out;
    }

    /** Mở cửa sổ nổi chọn mã OTP ngay trên ứng dụng hiện tại (A3). */
    static String launchOverlayOtp(final Context context) {
        final List<TnSms.Msg> otps = recentOtps(context, 24, 6);
        if (otps.isEmpty()) {
            return "Không có mã OTP nào trong 24 giờ qua";
        }
        List<String> labels = new ArrayList<>();
        for (TnSms.Msg m : otps) {
            String code = TnSmart.otp(m.body);
            labels.add("Mã " + TnSmart.digits(code) + " — " + Tn.display(context, m.address)
                    + " (" + ageText(m.date) + ")");
        }
        PluginHostBridge.showOverlayChooser(context, "Chọn mã OTP để sao chép", labels, new Consumer<Integer>() {
            @Override
            public void accept(Integer idx) {
                if (idx == null || idx < 0 || idx >= otps.size()) return;
                TnSms.Msg chosen = otps.get(idx);
                String code = TnSmart.otp(chosen.body);
                if (code == null) return;
                TnNotify.copy(context, code);
                PluginHostBridge.speak(context,
                        "Đã sao chép mã " + TnSmart.digits(code) + " của " + Tn.display(context, chosen.address),
                        true);
            }
        });
        return "Đã mở cửa sổ chọn " + otps.size() + " mã OTP";
    }

    /** Mở cửa sổ nổi trả lời nhanh bằng tin mẫu cho tin nhắn đến gần nhất (A3). */
    static String launchOverlayQuickReply(final Context context) {
        List<TnSms.Conv> convs = TnSms.conversations(context);
        TnSms.Conv target = null;
        for (TnSms.Conv v : convs) {
            if (v.unread > 0 && Tn.isPhone(v.address)) {
                target = v;
                break;
            }
        }
        if (target == null) {
            for (TnSms.Conv v : convs) {
                if (Tn.isPhone(v.address)) {
                    target = v;
                    break;
                }
            }
        }
        if (target == null) {
            return "Không tìm thấy cuộc trò chuyện nào để trả lời nhanh";
        }
        final TnSms.Conv finalTarget = target;
        final String displayName = Tn.display(context, target.address);
        final List<String> templates = new ArrayList<>(Tn.list(context, "templates", ConversationsActivity.TEMPLATES));
        List<String> labels = new ArrayList<>(templates);
        labels.add("Mở cuộc trò chuyện để soạn tin...");

        PluginHostBridge.showOverlayChooser(context, "Trả lời nhanh " + displayName, labels, new Consumer<Integer>() {
            @Override
            public void accept(Integer idx) {
                if (idx == null || idx < 0) return;
                if (idx >= templates.size()) {
                    Intent open = TnComponents.threadIntent(context)
                            .putExtra("thread", finalTarget.thread)
                            .putExtra("address", finalTarget.address)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(open);
                    return;
                }
                final String body = templates.get(idx);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String err = TnSms.send(context.getApplicationContext(),
                                finalTarget.address, body, TnSms.simSetting(context));
                        if (err == null) {
                            TnSms.markRead(context.getApplicationContext(), finalTarget.thread);
                            TnSound.play(context.getApplicationContext(), TnSound.SENT);
                            PluginHostBridge.speak(context.getApplicationContext(),
                                    "Đã gửi tới " + displayName + ": " + body, true);
                        } else {
                            TnSound.play(context.getApplicationContext(), TnSound.ERROR);
                            PluginHostBridge.speak(context.getApplicationContext(),
                                    "Không gửi được tin cho " + displayName + ": " + err, true);
                        }
                    }
                }, "TnQuickReply").start();
            }
        });
        return "Mở trả lời nhanh cho " + displayName;
    }

    @Keep
    public static final class CopyLatestOtp implements PluginCommandHost {
        public CopyLatestOtp() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            List<TnSms.Msg> otps = recentOtps(context, 24, 1);
            if (otps.isEmpty()) {
                return "Không có mã OTP nào trong 24 giờ qua";
            }
            TnSms.Msg m = otps.get(0);
            String code = TnSmart.otp(m.body);
            TnNotify.copy(context, code);
            return "Đã sao chép mã " + TnSmart.digits(code) + " của "
                    + Tn.display(context, m.address) + ", " + ageText(m.date);
        }
    }

    @Keep
    public static final class ReadLatestUnread implements PluginCommandHost {
        public ReadLatestUnread() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            List<TnSms.Msg> all = TnSms.recent(context, 150);
            TnSms.Msg unread = null;
            TnSms.Msg latestIn = null;
            for (TnSms.Msg m : all) {
                if (!m.incoming()) continue;
                if (latestIn == null) latestIn = m;
                if (!m.read) {
                    unread = m;
                    break;
                }
            }
            TnSms.Msg target = unread != null ? unread : latestIn;
            if (target == null) return "Chưa có tin nhắn nào";
            String prefix = unread != null ? "Tin chưa đọc mới nhất từ " : "Không có tin chưa đọc. Tin mới nhất từ ";
            return prefix + Tn.display(context, target.address) + ", " + ageText(target.date) + ": "
                    + TnSmart.spoken(target.address, target.body);
        }
    }

    @Keep
    public static final class OpenCompose implements PluginCommandHost {
        public OpenCompose() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            Intent i = TnComponents.threadIntent(context)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);
            return "Đang mở Soạn tin nhắn mới";
        }
    }

    @Keep
    public static final class ReadLatestBank implements PluginCommandHost {
        public ReadLatestBank() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            for (TnSms.Msg m : TnSms.recent(context, 150)) {
                if (!m.incoming()) continue;
                String sum = TnSmart.bankSummary(m.address, m.body);
                if (sum != null) {
                    return Tn.display(context, m.address) + ", " + Tn.time(m.date) + ": " + sum;
                }
            }
            return "Chưa có tin nhắn biến động số dư ngân hàng nào";
        }
    }

    @Keep
    public static final class OpenUnread implements PluginCommandHost {
        public OpenUnread() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            int unread = TnSms.unreadTotal(context);
            Intent i = TnComponents.conversationsIntent(context)
                    .putExtra("do", "unread")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(i);
            return unread > 0 ? "Đang mở Tin nhắn, có " + unread + " tin chưa đọc" : "Đang mở Tin nhắn, không có tin chưa đọc";
        }
    }

    @Keep
    public static final class CheckUssd implements PluginCommandHost {
        public CheckUssd() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            Intent i = TnComponents.conversationsIntent(context)
                    .putExtra("do", "ussd")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(i);
            return "Đang kiểm tra tài khoản nhà mạng";
        }
    }

    @Keep
    public static final class OverlayOtpPicker implements PluginCommandHost {
        public OverlayOtpPicker() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            return launchOverlayOtp(context);
        }
    }

    @Keep
    public static final class OverlayQuickReply implements PluginCommandHost {
        public OverlayQuickReply() {}

        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            return launchOverlayQuickReply(context);
        }
    }
}
