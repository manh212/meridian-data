package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.Intent;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginReceiverHost;

/**
 * Bộ nhận sự kiện khởi động máy / cập nhật gói từ Meridian Host (item 3.9).
 * Tự khôi phục trạng thái nghe an toàn khi người dùng bật tự phát tai nghe/Bluetooth,
 * hoặc tự hủy đăng ký khi không cần thiết.
 */
public final class MusicBootReceiver implements PluginReceiverHost {
    public MusicBootReceiver() {}

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || !ReaderAccess.enabled(context)) return;
        boolean autoPlay = Mm.prefs(context).getBoolean("auto_play_headset", false);
        if (!autoPlay) {
            PluginHostBridge.unregisterBootReceiver(context, MusicHost.PLUGIN_ID);
            return;
        }
        // Khởi tạo sẵn trạng thái hàng đợi đã lưu để sẵn sàng khi cắm tai nghe/Bluetooth
        Mm.library();
    }
}
