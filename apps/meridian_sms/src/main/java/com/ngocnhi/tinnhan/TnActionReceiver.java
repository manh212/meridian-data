package com.ngocnhi.tinnhan;

import android.app.Activity;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/** Kết quả gửi tin, tin hẹn giờ, các nút trên thông báo, khởi động lại máy. */
public class TnActionReceiver extends BroadcastReceiver {

    static final String ACTION_SENT = "com.ngocnhi.tinnhan.SENT";
    static final String ACTION_SCHEDULED = "com.ngocnhi.tinnhan.SCHEDULED";
    static final String ACTION_REPLY = "com.ngocnhi.tinnhan.REPLY";
    static final String ACTION_READ = "com.ngocnhi.tinnhan.READ";
    static final String ACTION_COPY = "com.ngocnhi.tinnhan.COPY";

    @Override
    public void onReceive(final Context c, Intent i) {
        handleAction(c, i, getResultCode());
    }

    static void handleAction(final Context c, Intent i, int resultCode) {
        if (i == null) return;
        String a = i.getAction();
        if (a == null) return;
        try {
            if (ACTION_SENT.equals(a)) {
                boolean ok = resultCode == Activity.RESULT_OK;
                TnSms.setType(c, i.getStringExtra("uri"), ok ? TnSms.TYPE_SENT : TnSms.TYPE_FAILED);
                if (!ok) {
                    String who = Tn.display(c, i.getStringExtra("address"));
                    TnNotify.info(c, "Tin gửi tới " + who + " chưa gửi được. Mở cuộc trò chuyện để gửi lại");
                }
                if (i.getBooleanExtra("last", true) || !ok) changed(ok ? TnSound.SENT : TnSound.ERROR, c);
            } else if (ACTION_SCHEDULED.equals(a)) {
                TnSms.fireScheduled(c, i.getLongExtra("id", -1));
            } else if (ACTION_REPLY.equals(a)) {
                Bundle r = Build.VERSION.SDK_INT >= 20 ? RemoteInput.getResultsFromIntent(i) : null;
                CharSequence text = r == null ? null : r.getCharSequence("reply");
                long thread = i.getLongExtra("thread", -1);
                if (text != null && text.toString().trim().length() > 0) {
                    String err = TnSms.send(c, i.getStringExtra("address"), text.toString().trim(), TnSms.simSetting(c));
                    TnSms.markRead(c, thread);
                    if (err != null) TnNotify.info(c, err);
                }
            } else if (ACTION_READ.equals(a)) {
                TnSms.markRead(c, i.getLongExtra("thread", -1));
            } else if (ACTION_COPY.equals(a)) {
                TnNotify.copy(c, i.getStringExtra("code"));
                final String code = i.getStringExtra("code"); new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() { String msg = "Đã sao chép mã " + TnSmart.digits(code); if (!PluginHostBridge.speak(c, msg, true)) Toast.makeText(c, msg, Toast.LENGTH_SHORT).show(); } });
            } else if (Intent.ACTION_BOOT_COMPLETED.equals(a) || "android.intent.action.MY_PACKAGE_REPLACED".equals(a)) {
                TnSms.rearmAll(c);
            }
        } catch (Exception e) {
            TnInit.log(c, "Xử lý " + a, TnInit.stack(e), false);
        }
    }

    /** Báo màn hình đang mở để tải lại và phát âm báo. */
    private static void changed(final int sound, final Context c) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            public void run() {
                Tn.Listener t = Tn.threadListener, l = Tn.listListener;
                if (t != null) {
                    TnSound.play(c, sound);
                    t.onChanged();
                }
                if (l != null) l.onChanged();
            }
        });
    }
}
