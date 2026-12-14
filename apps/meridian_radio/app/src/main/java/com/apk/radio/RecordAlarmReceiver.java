package com.apk.radio;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginReceiverHost;

/**
 * Nhận lịch hẹn ghi âm, báo thức mở Radio và nhắc lịch chương trình qua PluginProxyReceiver của Meridian.
 */
@Keep
public final class RecordAlarmReceiver implements PluginReceiverHost {
    static final String ACTION = "com.apk.radio.RECORD_PLAN";
    static final String ACTION_WAKE_UP = "com.apk.radio.WAKE_UP_ALARM";
    static final String ACTION_REMIND_PROGRAMME = "com.apk.radio.REMIND_PROGRAMME";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ReaderAccess.enabled(context)) return;
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (ACTION.equals(action)) {
            String id = intent.getStringExtra("id");
            if (id == null) return;
            try {
                Bundle extras = new Bundle();
                extras.putString("id", id);
                RadioHost.startService(context, RadioService.ACTION_START_PLAN, extras);
            } catch (Exception e) {
                RecordPlans.Plan p = RecordPlans.find(context, id);
                NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.notify(id.hashCode(), RadioService.simpleNotice(
                            context,
                            "Không bắt đầu được ghi âm theo lịch",
                            (p == null ? "" : p.label() + ". ")
                                    + "Hãy cho phép Meridian đặt báo thức chính xác trong Cài đặt."));
                }
            }
            return;
        }
        if (ACTION_WAKE_UP.equals(action)) {
            String id = intent.getStringExtra("id");
            if (id == null) return;
            Bundle extras = new Bundle();
            extras.putString("id", id);
            RadioHost.startService(context, RadioService.ACTION_WAKE_UP, extras);
            return;
        }
        if (ACTION_REMIND_PROGRAMME.equals(action)) {
            String id = intent.getStringExtra("id");
            if (id == null) return;
            Bundle extras = new Bundle();
            extras.putString("id", id);
            RadioHost.startService(context, RadioService.ACTION_REMIND_PROGRAMME, extras);
            return;
        }
        // Khởi động lại máy: đặt lại toàn bộ lịch ghi âm, báo thức Radio và nhắc lịch chương trình
        RecordPlans.armAll(context);
        RadioAlarms.armAll(context);
        ProgrammeReminders.armAll(context);
    }
}
