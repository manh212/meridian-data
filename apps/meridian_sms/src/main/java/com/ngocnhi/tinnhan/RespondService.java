package com.ngocnhi.tinnhan;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;

/**
 * Trả lời nhanh bằng tin nhắn khi từ chối cuộc gọi.
 * Bắt buộc phải có để Android cho phép làm ứng dụng tin nhắn mặc định.
 */
public class RespondService extends Service {
    static void handleRespond(Context app, Intent intent) {
        try {
            if (intent != null && "android.intent.action.RESPOND_VIA_MESSAGE".equals(intent.getAction())) {
                Uri u = intent.getData();
                String to = u == null ? null : u.getSchemeSpecificPart();
                if (to != null && to.contains("?")) to = to.substring(0, to.indexOf('?'));
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (to != null && text != null) TnSms.send(app, to.split("[,;]")[0], text, -1);
            }
        } catch (Exception e) {
            TnInit.log(app, "Trả lời khi từ chối cuộc gọi", TnInit.stack(e), false);
        }
    }


    @Override
    public int onStartCommand(final Intent intent, int flags, final int startId) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (intent != null && "android.intent.action.RESPOND_VIA_MESSAGE".equals(intent.getAction())) {
                        Uri u = intent.getData();
                        String to = u == null ? null : u.getSchemeSpecificPart();
                        if (to != null && to.contains("?")) to = to.substring(0, to.indexOf('?'));
                        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                        if (to != null && text != null) TnSms.send(getApplicationContext(), to.split("[,;]")[0], text, -1);
                    }
                } catch (Exception e) {
                    TnInit.log(getApplicationContext(), "Trả lời khi từ chối cuộc gọi", TnInit.stack(e), false);
                }
                stopSelf(startId);
            }
        }).start();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
