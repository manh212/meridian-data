package com.khiemthi.dienthoai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarms of Trợ lý gọi, "Hủy gọi lại", and putting the alarms back after a restart or an update. */
public class FakeCallReceiver extends BroadcastReceiver {
    static final String ACTION_CANCEL_REDIAL = "com.khiemthi.dienthoai.FAKE_CANCEL_REDIAL";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String a = intent.getAction();
        int id = intent.getIntExtra(FakeCalls.EXTRA_ID, 0);
        if (FakeCalls.ACTION_RING.equals(a) || FakeCalls.ACTION_REDIAL.equals(a)) {
            try {
                FakeCalls.Call c = FakeCalls.call(context, id);
                if (!ReaderAccess.enabled(context)) {
                    // Skip this occurrence, never call or speak. Preserve the user's recurring schedule.
                    if (c != null && c.on && FakeCalls.ACTION_RING.equals(a)) FakeCalls.schedule(context, c);
                    return;
                }
                if (c != null) FakeTalk.prewarm(context, c);
                FakeCallService.ring(context, id, FakeCalls.ACTION_REDIAL.equals(a));
            } catch (Exception ignored) {}
        } else if (ACTION_CANCEL_REDIAL.equals(a)) {
            FakeCalls.cancelRedial(context, id);
            FakeCalls.Call c = FakeCalls.call(context, id);
            if (c != null) { c.attempts = 0; FakeCalls.put(context, c); }
        } else {
            // BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIME_SET, TIMEZONE_CHANGED
            FakeTalk.restoreBeeps(context);
            AutoBackup.schedule(context);
            if (ReaderAccess.enabled(context) && !FakeCalls.saved(context).isEmpty()) FakeConnectionService.register(context);
            FakeCalls.rescheduleAll(context);
        }
    }
}
