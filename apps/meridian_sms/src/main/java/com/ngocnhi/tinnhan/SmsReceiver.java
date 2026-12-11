package com.ngocnhi.tinnhan;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Map;

/** Nhận tin SMS (chỉ chạy khi Tin nhắn là ứng dụng tin nhắn mặc định). */
public class SmsReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        final PendingResult pr = goAsync();
        final Context app = c.getApplicationContext();
        final Intent in = intent;
        new Thread(new Runnable() {
            public void run() {
                try {
                    handle(app, in);
                    TnTrash.autoClean(app); // tự dọn (tối đa 6 giờ một lần)
                } catch (Throwable e) {
                    TnInit.log(app, "Nhận tin", TnInit.stack(e), true);
                } finally {
                    pr.finish();
                }
            }
        }, "TnNhanTin").start();
    }

    static void handleDeliver(Context app, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        try {
            handle(app, intent);
            TnTrash.autoClean(app);
        } catch (Throwable e) {
            TnInit.log(app, "Nhận tin", TnInit.stack(e), true);
        }
    }

    private static void handle(final Context c, Intent intent) {
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;
        int sub = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1));
        // Tin dài đến thành nhiều phần: ghép lại theo người gửi
        Map<String, StringBuilder> bodies = new LinkedHashMap<>();
        Map<String, Long> times = new LinkedHashMap<>();
        for (SmsMessage m : parts) {
            if (m == null) continue;
            String a = m.getDisplayOriginatingAddress();
            if (a == null) a = "";
            StringBuilder sb = bodies.get(a);
            if (sb == null) {
                sb = new StringBuilder();
                bodies.put(a, sb);
                times.put(a, m.getTimestampMillis());
            }
            if (m.getDisplayMessageBody() != null) sb.append(m.getDisplayMessageBody());
        }
        for (Map.Entry<String, StringBuilder> e : bodies.entrySet()) {
            final String address = e.getKey(), body = e.getValue().toString();
            String why = TnBlock.reason(c, address, body);
            if (why != null) { // tin bị chặn: cất riêng, không vào hộp thư, không thông báo
                TnBlock.keep(c, address, body, why);
                continue;
            }
            final long thread = TnSms.insertIncoming(c, address, body, times.get(address), sub);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                public void run() {
                    boolean shown = false;
                    Tn.Listener t = Tn.threadListener;
                    if (t != null) shown = t.onNewMessage(thread, address, body);
                    Tn.Listener l = Tn.listListener;
                    if (!shown && l != null) l.onNewMessage(thread, address, body);
                    if (!shown) TnNotify.newMessage(c, thread, address, body);
                    else TnNotify.updateBadge(c);
                }
            });
        }
    }
}
