package com.khiemthi.dienthoai;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.TelecomManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Chuyển hướng cuộc gọi: set on the network with the standard GSM codes (the same ones typed on any phone),
 * so it works even when this phone is switched off. One code at a time; the phone shows the network's answer.
 *   bận / từ chối: **67*số#     không trả lời: **61*số**giây#     tắt máy / ngoài vùng phủ sóng: **62*số#
 *   luôn chuyển: **21*số#       tắt tất cả: ##002#
 */
final class Forwarding {
    private Forwarding() {}

    static final int BUSY = 1, NO_REPLY = 2, UNREACHABLE = 4, ALWAYS = 8;
    static final String[] SITUATIONS = {"Khi máy bận hoặc khi bạn từ chối cuộc gọi", "Khi không trả lời",
            "Khi tắt máy hoặc ngoài vùng phủ sóng", "Luôn chuyển mọi cuộc gọi"};
    static final int[] BITS = {BUSY, NO_REPLY, UNREACHABLE, ALWAYS};
    static final int[] DELAYS = {5, 10, 15, 20, 25, 30};

    /** The codes to send, in order. Pure, so it is checked without a phone. */
    static List<String> codes(boolean on, String number, int when, int delaySeconds) {
        List<String> out = new ArrayList<>();
        out.add("##002#");                      // clear every earlier forwarding first
        String n = PhoneNumbers.clean(number);
        if (!on || n.isEmpty() || when == 0) return out;
        if ((when & ALWAYS) != 0) { out.add("**21*" + n + "#"); return out; }
        if ((when & BUSY) != 0) out.add("**67*" + n + "#");
        if ((when & NO_REPLY) != 0) {
            int d = Math.max(5, Math.min(30, delaySeconds / 5 * 5));
            out.add("**61*" + n + "**" + d + "#");
        }
        if ((when & UNREACHABLE) != 0) out.add("**62*" + n + "#");
        return out;
    }

    static List<String> statusCodes() {
        List<String> out = new ArrayList<>();
        out.add("*#21#"); out.add("*#67#"); out.add("*#61#"); out.add("*#62#");
        return out;
    }

    interface Done { void step(int index, int total, String code); }

    /** Sends the codes one by one, 6 seconds apart so each network answer can be read. */
    static void send(Context c, List<String> codes, SimCards.Sim sim, Done progress) {
        Handler h = new Handler(Looper.getMainLooper());
        for (int i = 0; i < codes.size(); i++) {
            final int at = i;
            h.postDelayed(() -> {
                dial(c, codes.get(at), sim);
                if (progress != null) progress.step(at, codes.size(), codes.get(at));
            }, i * 6000L);
        }
    }

    static void dial(Context c, String code, SimCards.Sim sim) {
        TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
        if (t == null) return;
        try {
            if (sim != null ? t.handleMmi(code, sim.handle) : t.handleMmi(code)) return;
        } catch (Exception ignored) {
            // not allowed on this phone: dial the code like a number instead
        }
        try {
            Bundle extras = new Bundle();
            if (sim != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim.handle);
            t.placeCall(Uri.fromParts("tel", code, null), extras);
        } catch (SecurityException ignored) {}
    }

    /** A code like *101# or **67*…# is not a call: the screen for a call must not open for it. */
    static boolean isCode(String number) {
        String n = number == null ? "" : number.trim();
        return (n.startsWith("*") || n.startsWith("#")) && n.endsWith("#");
    }
}
