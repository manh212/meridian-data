package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.Intent;

/**
 * Bảng thao tác nhanh sau cuộc gọi (mặc định tắt trong Cài đặt cuộc gọi).
 * Khi bật và kết thúc cuộc gọi thật, mở nhanh bảng chọn: Gọi lại, Nhắn tin, Lưu số, Ghi chú số lạ, Hẹn gọi lại.
 */
final class AfterCall {
    private AfterCall() {}

    static final String ACTION_SHOW = "com.khiemthi.dienthoai.AFTER_CALL";
    private static final long MAX_AGE_MS = 120_000L;

    static final class Summary {
        final String number;
        final String name;
        final boolean connected;
        final long durationSec;
        final long endedAt;

        Summary(String number, String name, boolean connected, long durationSec, long endedAt) {
            this.number = number == null ? "" : number;
            this.name = name == null ? "" : name;
            this.connected = connected;
            this.durationSec = Math.max(0L, durationSec);
            this.endedAt = endedAt;
        }

        String title() {
            String who = !name.isEmpty() ? name : PhoneNumbers.pretty(number);
            if (connected && durationSec > 0) return who + " · " + PhoneNumbers.duration(durationSec);
            return who + (connected ? " · Đã kết thúc" : " · Không kết nối");
        }
    }

    private static Summary pending;

    static void record(String number, String name, boolean connected, long durationSec, long now) {
        if (number == null || number.trim().isEmpty()) {
            pending = null;
            return;
        }
        pending = new Summary(PhoneNumbers.clean(number), name == null ? "" : name.trim(), connected, durationSec, now);
    }

    static void onCallEnded(Context context, String number, String name, boolean connected, long durationSec) {
        if (context == null || number == null || number.trim().isEmpty()) return;
        record(number, name, connected, durationSec, System.currentTimeMillis());
        try {
            Intent i = new Intent(context, MainActivity.class)
                    .setAction(ACTION_SHOW)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(i);
        } catch (Exception ignored) {}
    }

    static Summary consumePending(long now) {
        Summary s = pending;
        pending = null;
        if (s == null || now - s.endedAt > MAX_AGE_MS) return null;
        return s;
    }
}
