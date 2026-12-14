package com.audiobook.blind;

import android.content.Context;
import android.content.Intent;

import com.google.android.accessibility.talkback.appstore.PluginReceiverHost;

/**
 * Báo thức của Đọc Báo (tổng hợp bản tin, kiểm tra tin nóng mỗi 30 phút) và các sự kiện máy vừa khởi động,
 * vừa cập nhật ứng dụng, đổi giờ: chạy việc nền và đặt báo thức kế tiếp qua PluginProxyReceiver/PluginBootReceiver.
 */
public final class DailyReceiver implements PluginReceiverHost {
    static final String ALARM = "vn.docbao.DAILY_ALARM";

    @Override
    public void onReceive(Context c, Intent intent) {
        if (!ReaderAccess.enabled(c)) return;
        if (c == null || intent == null) return;
        Context app = c.getApplicationContext();
        String a = intent.getAction();
        if (Hot.ALARM.equals(a)) {
            Prefs prefs = new Prefs(app);
            boolean need = prefs.hotOn() || prefs.weekOn() || prefs.dailyAuto();
            Hot.alarm(app, need, true);
            Daily.schedule(app);
            if (need && !DailyService.start(app, true)) Hot.expedited(app);
            return;
        }
        if (ALARM.equals(a)) Daily.log(app, "Báo thức tổng hợp bản tin");
        Daily.schedule(app);
        Hot.schedule(app);
        if (ALARM.equals(a) || Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a)) Daily.kick(app);
    }
}
