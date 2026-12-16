package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;

/** Every setting of the app, in one place. */
final class Prefs {
    private Prefs() {}

    // Cài đặt chung
    static final String ANNOUNCE = "announce_caller";
    static final String ANNOUNCE_REPEAT = "announce_repeat";       // 0 = lặp đến khi nghe máy
    static final String ANNOUNCE_TEXT = "announce_text";           // câu đọc, {tên} là chỗ đọc tên hoặc số
    static final String TTS_ENGINE = "tts_engine";                 // "" = mặc định của máy
    static final String TTS_VOICE = "tts_voice";                   // "" = giọng mặc định của công cụ
    static final String TTS_RATE = "tts_rate";
    static final String TTS_PITCH = "tts_pitch";
    static final String TTS_VOLUME = "tts_volume";
    static final String SHAKE = "shake";
    static final String SHAKE_STRENGTH = "shake_strength";         // 0 nhẹ, 1 vừa, 2 mạnh
    static final String SHAKE_RINGING = "shake_ringing";           // 0 không làm gì, 1 trả lời, 2 từ chối
    static final String SHAKE_IN_CALL = "shake_in_call";           // 0 không làm gì, 1 kết thúc, 2 bật/tắt loa ngoài
    static final String KEY_INPUT = "key_input";                   // 0 nhấp đúp (bình thường), 1 một chạm
    static final String KEY_ECHO = "key_echo";                     // 0 không đọc, 1 đọc ký tự, 2 đọc cả dãy số
    static final String KEY_SOUND = "key_sound";                   // 0 tắt, 1 âm phím điện thoại, 2 tiếng gõ của máy
    static final String KEY_VIBRATE = "key_vibrate";               // 0 tắt, 1 nhẹ, 2 vừa, 3 mạnh
    static final String DIAL_SUGGESTIONS = "dial_suggestions";     // gợi ý số và tên T9 khi bấm bàn phím
    static final String CONFIRM_DIAL = "confirm_dial";             // xác nhận trước khi gọi từ bàn phím
    static final String KEEP_DIAL_NUMBER = "keep_dial_number";     // giữ số trên bàn phím sau khi gọi

    // Cài đặt cuộc gọi
    static final String VIBRATE_CONNECT = "vibrate_connect";
    static final String VIBRATE_END = "vibrate_end";
    static final String PROXIMITY = "proximity";
    static final String AFTER_CALL = "after_call";                 // bảng thao tác nhanh sau cuộc gọi (mặc định tắt)
    static final String SPEAKER_OUT = "speaker_out";               // tự bật loa ngoài khi gọi đi
    static final String SPEAKER_IN = "speaker_in";                 // tự bật loa ngoài khi nghe cuộc gọi đến
    static final String DEFAULT_SIM = "default_sim";               // 0 luôn hỏi, 1 SIM 1, 2 SIM 2
    static final String BLOCK_HIDDEN = "block_hidden";             // chặn số ẩn
    static final String BLOCK_FOREIGN = "block_foreign";           // chặn số nước ngoài
    static final String BLOCK_UNKNOWN = "block_unknown";           // chỉ nhận cuộc gọi từ số trong danh bạ
    static final String BLOCK_PREFIX_ON = "block_prefix_on";       // chặn theo đầu số
    static final String BLOCK_PREFIXES = "block_prefixes";         // "1900,0247,+86"
    static final String BLOCK_NOTIFY = "block_notify";             // báo khi đã chặn một cuộc gọi
    static final String FORWARD_ON = "forward_on";
    static final String FORWARD_NUMBER = "forward_number";
    static final String FORWARD_WHEN = "forward_when";             // bit 1 bận/từ chối, 2 không trả lời, 4 tắt máy, 8 luôn chuyển
    static final String FORWARD_DELAY = "forward_delay";           // giây chờ khi không trả lời: 5..30
    static final String FORWARD_SIM = "forward_sim";               // 0 SIM 1, 1 SIM 2
    static final String TIMER_ON = "timer_on";                     // hẹn giờ tự kết thúc cuộc gọi
    static final String TIMER_MINUTES = "timer_minutes";
    static final String TIMER_SCOPE = "timer_scope";               // 0 mọi cuộc gọi, 1 chỉ các số đã chọn

    // Cài đặt ghi âm

    static final String[] REPEAT_NAMES = {"Lặp đến khi nghe máy", "1 lần", "2 lần", "3 lần", "4 lần", "5 lần"};
    static final String[] STRENGTH_NAMES = {"Nhẹ", "Vừa", "Mạnh"};
    static final String[] SHAKE_RINGING_NAMES = {"Không làm gì", "Trả lời", "Từ chối"};
    static final String[] SHAKE_IN_CALL_NAMES = {"Không làm gì", "Kết thúc cuộc gọi", "Bật hoặc tắt loa ngoài"};
    static final String[] KEY_INPUT_NAMES = {"Nhấp đúp (bình thường)", "Một chạm (nhấc ngón tay là nhập)"};
    static final String[] KEY_ECHO_NAMES = {"Không đọc (dùng tiếng đọc của Meridian)", "Đọc cả dãy số đã bấm"};
    static final String[] KEY_SOUND_NAMES = {"Tắt", "Âm phím điện thoại (tút)", "Tiếng gõ phím của máy"};
    static final String[] KEY_VIBRATE_NAMES = {"Tắt", "Nhẹ", "Vừa", "Mạnh"};
    static final String[] ANNOUNCE_PRESETS = {"{tên} đang gọi", "Bạn đang có một cuộc gọi đến từ {tên}", "Có cuộc gọi đến từ {tên}", "Cuộc gọi từ {tên}"};
    static final String[] TIMER_SCOPE_NAMES = {"Mọi cuộc gọi", "Chỉ các số và liên hệ đã chọn"};
    static final int[] TIMER_CHOICES = {1, 2, 3, 5, 10, 15, 20, 30, 45, 60, 90, 120};

    /** The sentence read for an incoming call: the template with {tên} replaced, or the name added at the end. */
    static String announceText(String template, String who) {
        String t = template == null || template.trim().isEmpty() ? ANNOUNCE_PRESETS[0] : template.trim();
        if (t.contains("{tên}")) return t.replace("{tên}", who);
        if (t.contains("{ten}")) return t.replace("{ten}", who);
        return t + " " + who;
    }

    static final float[] RATES = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f};
    static final float[] PITCHES = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
    static final float[] VOLUMES = {0.2f, 0.4f, 0.6f, 0.8f, 1f};

    static SharedPreferences get(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    static boolean bool(Context c, String key) { return get(c).getBoolean(key, defaultBool(key)); }
    static int integer(Context c, String key) { return get(c).getInt(key, defaultInt(key)); }
    static float number(Context c, String key) { return get(c).getFloat(key, 1f); }
    static String text(Context c, String key) { return get(c).getString(key, ""); }

    static boolean defaultBool(String key) {
        switch (key) {
            case ANNOUNCE: case VIBRATE_CONNECT: case VIBRATE_END: case PROXIMITY: case BLOCK_NOTIFY: case DIAL_SUGGESTIONS: return true;
            default: return false;
        }
    }

    static int defaultInt(String key) {
        switch (key) {
            case ANNOUNCE_REPEAT: return 3;
            case SHAKE_STRENGTH: return 1;
            case SHAKE_RINGING: return 1;
            case SHAKE_IN_CALL: return 1;
            case KEY_VIBRATE: return 1;
            case TIMER_MINUTES: return 10;
            case FORWARD_WHEN: return 7;
            case FORWARD_DELAY: return 20;
            case KEY_SOUND: return 1;
            default: return 0;
        }
    }

    /** "1,5×" style label for a rate, pitch or volume value. */
    static String percent(float v) { return Math.round(v * 100) + "%"; }
}
