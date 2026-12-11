package com.ngocnhi.tinnhan;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Tin MMS (có hình ảnh). Ứng dụng chưa tải được loại tin này, chỉ báo cho người dùng biết là có tin.
 * Bắt buộc phải có để Android cho phép làm ứng dụng tin nhắn mặc định.
 */
public class MmsReceiver extends BroadcastReceiver {
    static void handleDeliver(Context c, Intent intent) {
        TnNotify.info(c, "Có một tin nhắn hình ảnh (MMS). Ứng dụng Tin nhắn chưa mở được loại tin này");
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        TnNotify.info(c, "Có một tin nhắn hình ảnh (MMS). Ứng dụng Tin nhắn chưa mở được loại tin này");
    }
}
