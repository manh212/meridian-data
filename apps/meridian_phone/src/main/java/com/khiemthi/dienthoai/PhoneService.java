package com.khiemthi.dienthoai;

import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

/** The system binds this once the app is the default phone app: every incoming and outgoing call comes here. */
public class PhoneService extends InCallService {
    @Override public void onCallAdded(Call call) { CallManager.added(this, call); }

    @Override public void onCallRemoved(Call call) { CallManager.removed(call); }

    @SuppressWarnings("deprecation")
    @Override public void onCallAudioStateChanged(CallAudioState audioState) { CallManager.notifyChanged(); }

    @Override public void onBringToForeground(boolean showDialpad) { CallManager.showScreen(); }

    @Override public void onDestroy() {
        if (CallManager.service == this) CallManager.service = null;
        super.onDestroy();
    }
}
