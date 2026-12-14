package com.apk.radio;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.PluginAppHost;

/**
 * Điểm vào của gói plugin meridian_radio (.mpk).
 * Chuyển sang PluginProxyActivity (chạy cùng tiến trình chính với PluginProxyService và PluginProxyReceiver)
 * để giao diện, trình phát nền, ghi âm và các lệnh nhanh dùng chung một phiên RadioEngine duy nhất.
 */
@Keep
public final class RadioPlugin implements PluginAppHost {
    @Override
    public View onCreateView(Activity host, Bundle savedInstanceState) {
        if (!ReaderAccess.allow(host)) { host.finish(); return new View(host); }
        RadioHost.openMainScreen(host);
        host.finish();
        return new View(host);
    }
}
