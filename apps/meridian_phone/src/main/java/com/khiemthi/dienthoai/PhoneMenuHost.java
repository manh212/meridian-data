package com.khiemthi.dienthoai;

import android.content.Context;
import com.google.android.accessibility.talkback.appstore.PluginMenuHost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Đóng góp nhóm thao tác nhanh của Điện thoại lên đầu Menu Meridian khi đang trong cuộc gọi.
 */
public final class PhoneMenuHost implements PluginMenuHost {
    @Override
    public List<MenuItemSpec> getContextMenuItems(Context context) {
        if (!CallManager.hasCalls()) {
            return Collections.emptyList();
        }
        List<MenuItemSpec> items = new ArrayList<>();
        items.add(new MenuItemSpec(
                "phone_toggle_call_recording",
                MeridianRecorderBridge.isRecording() ? "Điện thoại: Dừng ghi âm cuộc gọi" : "Điện thoại: Ghi âm cuộc gọi ngay",
                1));
        items.add(new MenuItemSpec(
                "phone_toggle_speaker",
                CallManager.speakerOn() ? "Điện thoại: Tắt loa ngoài" : "Điện thoại: Bật loa ngoài",
                2));
        items.add(new MenuItemSpec(
                "phone_toggle_mute",
                CallManager.muted() ? "Điện thoại: Bật micrô" : "Điện thoại: Tắt micrô",
                3));
        items.add(new MenuItemSpec(
                "phone_read_call_status",
                "Điện thoại: Đọc tên người gọi & thời lượng",
                4));
        items.add(new MenuItemSpec(
                "phone_add_call_note",
                "Điện thoại: Thêm ghi chú cuộc gọi bằng giọng nói",
                5));
        items.add(new MenuItemSpec(
                "phone_cycle_audio_output",
                "Điện thoại: Chuyển đầu ra âm thanh",
                6));
        return items;
    }
}
