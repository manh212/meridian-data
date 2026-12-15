package com.khiemthi.dienthoai;

import android.annotation.TargetApi;
import android.app.Activity;
import android.os.Build;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

final class PhonePlatformBack {
    private PhonePlatformBack() {}

    static Runnable register(Activity activity, Runnable back) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? Api33.register(activity, back) : null;
    }

    @TargetApi(33)
    private static final class Api33 {
        static Runnable register(Activity activity, Runnable back) {
            OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
            OnBackInvokedCallback callback = back::run;
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
}
