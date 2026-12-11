package com.ngocnhi.tinnhan;

import android.content.Context;
import android.content.Intent;

/**
 * Ánh xạ các Intent nội bộ của plugin Tin nhắn sang các thành phần vỏ tĩnh
 * được khai báo trong AndroidManifest của Meridian (tương tự meridian_launcher).
 */
final class TnComponents {
    static final String HOST_CONVERSATIONS =
            "com.google.android.accessibility.talkback.appstore.MeridianSmsActivity";
    static final String HOST_THREAD =
            "com.google.android.accessibility.talkback.appstore.MeridianSmsThreadActivity";
    static final String HOST_ACTION_RECEIVER =
            "com.google.android.accessibility.talkback.appstore.MeridianSmsActionReceiver";

    static Intent conversationsIntent(Context c) {
        return new Intent().setClassName(c.getPackageName(), HOST_CONVERSATIONS);
    }

    static Intent threadIntent(Context c) {
        return new Intent().setClassName(c.getPackageName(), HOST_THREAD);
    }

    static Intent actionReceiverIntent(Context c) {
        return new Intent().setClassName(c.getPackageName(), HOST_ACTION_RECEIVER);
    }

    private TnComponents() {}
}
