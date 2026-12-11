package com.khiemthi.dienthoai;

import android.os.Build;
import android.telecom.Call;
import android.telecom.CallScreeningService;
import android.telecom.TelecomManager;

/** Refuses blocked and filtered incoming calls before the phone rings. */
public class Screener extends CallScreeningService {
    @Override public void onScreenCall(Call.Details details) {
        boolean incoming = Build.VERSION.SDK_INT < 29 || details.getCallDirection() == Call.Details.DIRECTION_INCOMING;
        String reason = null;
        String number = details.getHandle() == null ? "" : details.getHandle().getSchemeSpecificPart();
        if (incoming && !FakeConnectionService.isOurs(this, details.getAccountHandle())) {
            boolean hidden = number == null || number.isEmpty();
            if (Build.VERSION.SDK_INT >= 30) {
                int p = details.getHandlePresentation();
                if (p == TelecomManager.PRESENTATION_RESTRICTED || p == TelecomManager.PRESENTATION_UNKNOWN) hidden = true;
            }
            try { reason = BlockList.reason(this, number, hidden); } catch (Exception ignored) {}
        }
        CallResponse.Builder r = new CallResponse.Builder();
        if (reason != null) {
            r.setDisallowCall(true).setRejectCall(true).setSkipNotification(true).setSkipCallLog(false);
            CallManager.noteBlocked(this, number, reason);
        }
        respondToCall(details, r.build());
    }
}
