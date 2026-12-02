package com.ngocnhi.meridian;

import android.accessibilityservice.AccessibilityService;
import static android.accessibilityservice.AccessibilityService.*;

import android.content.ComponentName;
import android.content.ContextWrapper;
import android.service.notification.StatusBarNotification;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import com.google.android.accessibility.talkback.appstore.MeridianLauncherRuntime;
import java.util.Collections;
import java.util.function.Supplier;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * MERIDIAN PHÍM NỔI
 * 3 phím nổi ở cạnh phải màn hình, vị trí chuẩn theo Samsung Galaxy S26:
 *   Tăng âm lượng (trên), Giảm âm lượng (giữa), Nguồn (dưới).
 *
 * Các phím KHÔNG nằm trong cây trợ năng, nên khi vuốt bằng trình đọc màn hình
 * sẽ không bao giờ đi qua chúng. Chỉ khi ngón tay chạm (rê) lên phím thì mới đọc tên.
 *
 * Khi BẬT trình đọc màn hình (rê ngón tay):
 *   - Chạm lên phím: đọc tên phím và rung nhẹ.
 *   - Giữ ngón tay trên phím âm lượng khoảng 1 giây: bắt đầu tăng/giảm, giữ tiếp thì lặp lại.
 *   - Giữ trên phím Nguồn hơn 1 giây rồi nhấc tay: khoá màn hình.
 *   - Giữ trên phím Nguồn hơn 3 giây rồi nhấc tay: mở menu nguồn (tắt máy, khởi động lại).
 * Khi TẮT trình đọc màn hình:
 *   - Chạm phím âm lượng: tăng/giảm ngay, giữ thì lặp lại.
 *   - Chạm phím Nguồn: khoá màn hình. Giữ hơn 3 giây: menu nguồn.
 */
public class MeridianKeysService extends ContextWrapper implements MeridianLauncherRuntime {
    private AccessibilityService reader;
    private ComponentName launcherComponent;
    private Supplier<List<StatusBarNotification>> notifications;

    public MeridianKeysService(Context context) {
        super(context);
    }

    private boolean performGlobalAction(int action) {
        return reader != null && reader.performGlobalAction(action);
    }

    private AccessibilityNodeInfo getRootInActiveWindow() {
        return reader == null ? null : reader.getRootInActiveWindow();
    }

    private List<AccessibilityWindowInfo> getWindows() {
        return reader == null ? Collections.emptyList() : reader.getWindows();
    }

    private static final int KEY_VOL_UP = 1;
    private static final int KEY_VOL_DOWN = 2;
    private static final int KEY_POWER = 3;

    private static final long DWELL_START_MS = 900;   // giữ bao lâu thì bắt đầu chỉnh âm lượng
    private static final long REPEAT_MS = 450;        // nhịp lặp khi tiếp tục giữ
    private static final long LOCK_MS = 1000;         // giữ phím Nguồn để khoá
    private static final long POWER_MENU_MS = 3000;   // giữ phím Nguồn để mở menu nguồn

    private WindowManager wm;
    private AudioManager am;
    private Vibrator vibrator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<View> keyViews = new ArrayList<>();
    private SharedPreferences prefs;
    private boolean refreshSideRequested;


    // ----- Vị trí chuẩn theo Galaxy S26 (tính bằng mm, đo từ mép trên màn hình) -----
    // Số đo ước lượng theo bố cục phím S24/S25/S26: cụm âm lượng ở trên, phím nguồn ngay dưới.
    // Người dùng dời lên/xuống trong Cài đặt Meridian Launcher.
    public static final String KEY_OFFSET_MM = "keys_offset_mm";
    private static final float VOL_UP_CENTER_MM = 38f;
    private static final float VOL_DOWN_CENTER_MM = 50f;
    private static final float POWER_CENTER_MM = 67f;
    private static final float VOL_HEIGHT_MM = 11f;
    private static final float POWER_HEIGHT_MM = 12f;
    private static final float KEY_WIDTH_MM = 6f;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    boolean sideChanged = "keys_runtime_enabled".equals(key) || KEY_OFFSET_MM.equals(key)
                            || "keys_side_enabled".equals(key);
                    if (!sideChanged && (key == null || !key.startsWith("nav_"))) return;
                    refreshSideRequested |= sideChanged;
                    handler.removeCallbacks(refreshKeys);
                    handler.post(refreshKeys);
                }
            };
    private final Runnable refreshKeys = () -> {
        boolean includeSide = refreshSideRequested;
        refreshSideRequested = false;
        try {
            if (includeSide) addKeys();
            else addNavKeys();
        } catch (RuntimeException | LinkageError e) {
            Log.w("MeridianKeys", "Could not update floating keys", e);
        }
    };

    @Override
    public void connect(AccessibilityService service, ComponentName launcher,
            SharedPreferences preferences, Supplier<List<StatusBarNotification>> notificationSource) {
        reader = service;
        launcherComponent = launcher;
        notifications = notificationSource;
        prefs = preferences;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        setupTorch();
        checkKeyboard();
        addKeys();
        quietOff();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && recPkg != null) onRecordEvent(event);
        // Theo dõi bàn phím hiện/ẩn để tự ẩn phím điều hướng
        if (event != null && (event.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)) {
            checkKeyboard();
        }
    }

    @Override
    public void disconnect() {
        playToken++;
        recPkg = null;
        quietOff();
        handler.removeCallbacksAndMessages(null);
        refreshSideRequested = false;
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        if (torchCallback != null) {
            try {
                getSystemService(android.hardware.camera2.CameraManager.class).unregisterTorchCallback(torchCallback);
            } catch (RuntimeException ignored) {
            }
            torchCallback = null;
        }
        removeNavKeys();
        removeKeys();
        reader = null;
    }

    // ---------------------------------------------------------------------
    //  VẼ 3 PHÍM
    // ---------------------------------------------------------------------

    /** Đổi mm thật ra điểm ảnh, dựa vào mật độ điểm ảnh thật của màn hình. */
    private int mm(float mm) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float ppi = dm.ydpi;
        if (ppi < 200 || ppi > 800) ppi = dm.densityDpi; // phòng khi máy báo sai
        return Math.round(mm * ppi / 25.4f);
    }

    private void addKeys() {
        removeKeys();
        addNavKeys();
        if (!pref("keys_runtime_enabled", false) || !pref("keys_side_enabled", true)) return;
        float off = prefs != null ? prefs.getFloat(KEY_OFFSET_MM, 0f) : 0f;
        addKey(KEY_VOL_UP, "Tăng âm lượng",
                mm(VOL_UP_CENTER_MM + off - VOL_HEIGHT_MM / 2), mm(VOL_HEIGHT_MM));
        addKey(KEY_VOL_DOWN, "Giảm âm lượng",
                mm(VOL_DOWN_CENTER_MM + off - VOL_HEIGHT_MM / 2), mm(VOL_HEIGHT_MM));
        addKey(KEY_POWER, "Nguồn",
                mm(POWER_CENTER_MM + off - POWER_HEIGHT_MM / 2), mm(POWER_HEIGHT_MM));
    }

    private void addKey(int type, String label, int y, int height) {
        FloatKey v = new FloatKey(this, type == KEY_VOL_UP ? "vol_up" : type == KEY_VOL_DOWN ? "vol_down" : "power");
        v.setBackgroundColor(type == KEY_POWER ? 0x66FF5555 : 0x55FFFFFF);
        // Không đưa vào cây trợ năng: vuốt bằng trình đọc màn hình sẽ không gặp phím này
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                mm(KEY_WIDTH_MM), height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.x = 0;
        lp.y = y;
        try {
            wm.addView(v, lp);
            keyViews.add(v);
        } catch (Exception ignored) {
        }
    }

    private void removeKeys() {
        for (View v : keyViews) {
            try {
                wm.removeView(v);
            } catch (Exception ignored) {
            }
        }
        keyViews.clear();
    }

    // ---------------------------------------------------------------------
    //  HÀNH ĐỘNG
    // ---------------------------------------------------------------------

    private void buzz(long ms) {
        try {
            if (vibrator != null) vibrator.vibrate(ms);
        } catch (Exception ignored) {
        }
    }

    private static final int STREAM_ACCESSIBILITY = 10; // AudioManager.STREAM_ACCESSIBILITY (Android 8+)

    /**
     * Chọn loại âm lượng để chỉnh, theo Cài đặt Meridian Launcher:
     *  "auto"  : đang gọi thì cuộc gọi, đang phát thì nhạc, còn lại thì chuông
     *  "music" : nhạc và sách nói;  "ring": chuông;  "a11y": giọng trình đọc màn hình
     */
    private int pickStream() {
        String mode = prefs != null ? prefs.getString("keys_stream", "auto") : "auto";
        if ("music".equals(mode)) return AudioManager.STREAM_MUSIC;
        if ("ring".equals(mode)) return AudioManager.STREAM_RING;
        if ("a11y".equals(mode)) return Build.VERSION.SDK_INT >= 26 ? STREAM_ACCESSIBILITY : AudioManager.STREAM_MUSIC;
        int m = am.getMode();
        if (m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION) return AudioManager.STREAM_VOICE_CALL;
        if (am.isMusicActive()) return AudioManager.STREAM_MUSIC;
        return AudioManager.STREAM_RING;
    }

    private static String streamName(int stream) {
        if (stream == AudioManager.STREAM_MUSIC) return "Nhạc";
        if (stream == AudioManager.STREAM_RING) return "Chuông";
        if (stream == AudioManager.STREAM_VOICE_CALL) return "Cuộc gọi";
        if (stream == STREAM_ACCESSIBILITY) return "Trợ năng";
        return "Âm lượng";
    }

    private void changeVolume(boolean up, View speaker) {
        int stream = pickStream();
        try {
            // Chỉnh đúng loại âm lượng đã chọn, không hiện bảng âm lượng của hệ thống
            // (bảng đó làm trình đọc đọc chen, gây đọc sai).
            am.adjustStreamVolume(stream, up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        } catch (SecurityException e) {
            buzz(20);
            speaker.announceForAccessibility("Không chỉnh được " + streamName(stream).toLowerCase()
                    + " khi đang bật chế độ Không làm phiền");
            return;
        } catch (Exception ignored) {
        }
        try {
            int max = am.getStreamMaxVolume(stream);
            int cur = am.getStreamVolume(stream);
            int pct = max > 0 ? Math.round(cur * 100f / max) : 0;
            buzz(20);
            String msg = streamName(stream) + " " + pct + " phần trăm";
            if (cur >= max) msg = streamName(stream) + " tối đa";
            else if (cur <= 0) msg = streamName(stream) + " tắt tiếng";
            speaker.announceForAccessibility(msg);
        } catch (Exception ignored) {
        }
    }

    private void lockScreen(View speaker) {
        if (Build.VERSION.SDK_INT >= 28) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
        } else {
            speaker.announceForAccessibility("Máy này chưa hỗ trợ khoá màn hình, cần Android 9 trở lên");
        }
    }

    private void powerMenu() {
        buzz(100);
        performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
    }

    // ---------------------------------------------------------------------
    //  CHỨC NĂNG PHỤ (KHI GIỮ) – NGƯỜI DÙNG TỰ CHỌN CHO TỪNG PHÍM
    // ---------------------------------------------------------------------

    /** Mã chức năng. "app:<gói>" = mở một ứng dụng do người dùng chọn. */
    public static final String[] FN_IDS = {
            "none", "vol_repeat", "lock", "power_menu", "home", "back", "recents", "last_app",
            "meridian_notifs", "meridian_apps", "notifications", "quick_settings", "screenshot",
            "torch", "time_battery", "ringer_toggle", "media_play_pause", "media_next", "media_prev",
            "assistant", "split_screen", "settings", "a11y_settings",
            "wifi", "bluetooth", "mobile_data", "airplane", "battery_saver", "dnd", "auto_rotate",
            "location", "hotspot", "nfc", "dark_mode", "eye_comfort",
            "current_app", "volume_info", "latest_notif", "camera", "dialer", "a11y_menu",
            "wifi_settings", "bluetooth_settings", "app_info_current",
            "screen_record", "quick_share", "dolby_atmos", "qs_list"};
    public static final String[] FN_NAMES = {
            "Không làm gì", "Tăng hoặc giảm âm lượng liên tục khi giữ", "Khoá màn hình", "Menu nguồn (tắt máy, khởi động lại)",
            "Màn hình chính", "Quay lại", "Ứng dụng gần đây", "Về ứng dụng vừa dùng",
            "Trung tâm thông báo Meridian", "Danh sách ứng dụng Meridian", "Màn hình thông báo của hệ thống",
            "Cài đặt nhanh của hệ thống", "Chụp màn hình", "Bật hoặc tắt đèn pin", "Đọc giờ, ngày và pin",
            "Chuyển chuông sang rung hoặc ngược lại", "Phát hoặc tạm dừng nhạc", "Bài tiếp theo", "Bài trước",
            "Trợ lý giọng nói", "Chia đôi màn hình", "Mở Cài đặt điện thoại", "Mở cài đặt Trợ năng",
            "Bật hoặc tắt Wi-Fi", "Bật hoặc tắt Bluetooth", "Bật hoặc tắt dữ liệu di động",
            "Bật hoặc tắt chế độ máy bay", "Bật hoặc tắt tiết kiệm pin", "Bật hoặc tắt Không làm phiền",
            "Bật hoặc tắt tự động xoay màn hình", "Bật hoặc tắt vị trí", "Bật hoặc tắt điểm phát sóng di động",
            "Bật hoặc tắt NFC", "Bật hoặc tắt chế độ tối", "Bật hoặc tắt bảo vệ mắt",
            "Cho biết đang ở ứng dụng nào", "Đọc mức âm lượng hiện tại", "Đọc thông báo mới nhất",
            "Mở camera", "Mở bàn phím gọi điện", "Mở menu trợ năng của hệ thống",
            "Mở cài đặt Wi-Fi", "Mở cài đặt Bluetooth", "Mở thông tin của ứng dụng đang dùng",
            "Bắt đầu hoặc dừng ghi màn hình", "Bật hoặc tắt Quick Share", "Bật hoặc tắt Dolby Atmos",
            "Đọc và sao chép tên các nút trong Cài đặt nhanh"};

    // =====================================================================
    //  NHÓM CHỨC NĂNG THEO HÃNG
    //  Mỗi hãng đặt tên nút Cài đặt nhanh khác nhau, và có vài nút riêng.
    //  Meridian tìm theo tên của đúng hãng trước, rồi mới thử tên chung.
    // =====================================================================

    public static final String[] BRAND_IDS = {"samsung", "xiaomi", "oppo", "vivo", "pixel", "other"};
    public static final String[] BRAND_NAMES = {
            "Samsung", "Xiaomi, Redmi, POCO", "Oppo, Realme, OnePlus", "Vivo, iQOO",
            "Google Pixel và Android gốc", "Hãng khác"};

    /** Hãng nhận ra từ máy. */
    public static String detectBrand() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(java.util.Locale.ROOT);
        if (m.contains("samsung")) return "samsung";
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return "xiaomi";
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) return "oppo";
        if (m.contains("vivo") || m.contains("iqoo")) return "vivo";
        if (m.contains("google")) return "pixel";
        return "other";
    }

    /** Hãng đang dùng: người dùng chọn, hoặc tự nhận. */
    public static String brandOf(SharedPreferences p) {
        String b = p == null ? "auto" : p.getString("phone_brand", "auto");
        return "auto".equals(b) ? detectBrand() : b;
    }

    public static String brandName(String b) {
        for (int i = 0; i < BRAND_IDS.length; i++) if (BRAND_IDS[i].equals(b)) return BRAND_NAMES[i];
        return "Hãng khác";
    }

    /** Chức năng có dùng được trên hãng này không. */
    public static boolean fnAvailable(String fn, String brand) {
        if ("quick_share".equals(fn) || "dolby_atmos".equals(fn)) return "samsung".equals(brand);
        return true;
    }

    /** Tên chức năng hiển thị theo hãng (cùng một chức năng, mỗi hãng gọi một kiểu). */
    public static String fnDisplayName(String fn, String brand) {
        if ("eye_comfort".equals(fn)) {
            switch (brand) {
                case "xiaomi": return "Bật hoặc tắt chế độ đọc (bảo vệ mắt)";
                case "oppo": return "Bật hoặc tắt chế độ thoải mái cho mắt";
                case "pixel": return "Bật hoặc tắt ánh sáng ban đêm";
                default: return "Bật hoặc tắt bảo vệ mắt";
            }
        }
        if ("auto_rotate".equals(fn) && "xiaomi".equals(brand)) return "Bật hoặc tắt khoá xoay màn hình";
        if ("wifi".equals(fn) && "pixel".equals(brand)) return "Bật hoặc tắt Wi-Fi (qua nút Internet)";
        if ("mobile_data".equals(fn) && "pixel".equals(brand)) return "Bật hoặc tắt dữ liệu di động (qua nút Internet)";
        for (int i = 0; i < FN_IDS.length; i++) if (FN_IDS[i].equals(fn)) return FN_NAMES[i];
        return fn;
    }

    /** Tên nút Cài đặt nhanh: tên riêng của hãng trước, tên chung sau. */
    public static String[] tileNames(String fn, String brand) {
        List<String> out = new ArrayList<>();
        switch (fn) {
            case "wifi":
                if ("pixel".equals(brand)) out.add("Internet");
                out.add("Wi-Fi"); out.add("WLAN"); out.add("Internet");
                break;
            case "bluetooth": out.add("Bluetooth"); break;
            case "mobile_data":
                if ("pixel".equals(brand)) out.add("Internet");
                out.add("Dữ liệu di động"); out.add("Dữ liệu"); out.add("Mobile data");
                out.add("Dữ liệu di động 4G"); out.add("Internet");
                break;
            case "airplane":
                if ("pixel".equals(brand)) out.add("Chế độ trên máy bay");
                out.add("Chế độ máy bay"); out.add("Chế độ trên máy bay"); out.add("Máy bay");
                out.add("Airplane mode"); out.add("Flight mode");
                break;
            case "battery_saver":
                if ("samsung".equals(brand)) out.add("Tiết kiệm pin");
                if ("xiaomi".equals(brand)) { out.add("Trình tiết kiệm pin"); out.add("Tiết kiệm pin"); }
                if ("oppo".equals(brand)) { out.add("Chế độ tiết kiệm pin"); out.add("Tiết kiệm pin"); }
                if ("vivo".equals(brand)) { out.add("Tiết kiệm năng lượng"); out.add("Chế độ tiết kiệm điện"); }
                if ("pixel".equals(brand)) out.add("Trình tiết kiệm pin");
                out.add("Tiết kiệm pin"); out.add("Chế độ tiết kiệm pin"); out.add("Trình tiết kiệm pin");
                out.add("Tiết kiệm năng lượng"); out.add("Power saving"); out.add("Battery saver");
                break;
            case "dnd":
                out.add("Không làm phiền"); out.add("Do not disturb");
                break;
            case "auto_rotate":
                if ("samsung".equals(brand)) { out.add("Xoay tự động"); out.add("Dọc"); out.add("Ngang"); }
                if ("xiaomi".equals(brand)) { out.add("Khóa xoay"); out.add("Khoá xoay"); out.add("Xoay tự động"); }
                out.add("Tự động xoay"); out.add("Xoay tự động"); out.add("Tự động xoay màn hình");
                out.add("Khóa xoay màn hình"); out.add("Auto rotate"); out.add("Portrait");
                break;
            case "location":
                out.add("Vị trí"); out.add("GPS"); out.add("Location");
                break;
            case "hotspot":
                if ("samsung".equals(brand)) out.add("Điểm truy cập di động");
                if ("oppo".equals(brand) || "vivo".equals(brand)) out.add("Điểm phát sóng cá nhân");
                out.add("Điểm phát sóng"); out.add("Điểm truy cập di động"); out.add("Điểm phát sóng cá nhân");
                out.add("Điểm truy cập"); out.add("Mobile Hotspot"); out.add("Hotspot");
                break;
            case "nfc": out.add("NFC"); break;
            case "dark_mode":
                if ("pixel".equals(brand)) out.add("Giao diện tối");
                out.add("Chế độ tối"); out.add("Giao diện tối"); out.add("Dark mode");
                break;
            case "eye_comfort":
                if ("samsung".equals(brand)) out.add("Bảo vệ mắt");
                if ("xiaomi".equals(brand)) { out.add("Chế độ đọc"); out.add("Chế độ đọc sách"); }
                if ("oppo".equals(brand)) { out.add("Chế độ thoải mái cho mắt"); out.add("Bảo vệ mắt"); }
                if ("vivo".equals(brand)) { out.add("Bảo vệ mắt"); out.add("Chế độ bảo vệ mắt"); }
                if ("pixel".equals(brand)) out.add("Ánh sáng ban đêm");
                out.add("Bảo vệ mắt"); out.add("Chế độ bảo vệ mắt"); out.add("Chế độ đọc");
                out.add("Chế độ thoải mái cho mắt"); out.add("Ánh sáng ban đêm"); out.add("Lọc ánh sáng xanh");
                out.add("Eye comfort shield"); out.add("Night Light"); out.add("Reading mode");
                break;
            case "screen_record":
                out.add("Ghi màn hình"); out.add("Trình ghi màn hình"); out.add("Quay màn hình");
                out.add("Screen recorder"); out.add("Screen record");
                break;
            case "quick_share":
                out.add("Quick Share"); out.add("Chia sẻ nhanh");
                break;
            case "dolby_atmos":
                out.add("Dolby Atmos");
                break;
        }
        // Bỏ tên trùng, giữ thứ tự
        List<String> uniq = new ArrayList<>();
        for (String n : out) if (!uniq.contains(n)) uniq.add(n);
        return uniq.toArray(new String[0]);
    }

    /** Trang cài đặt mở khi không tìm thấy nút. */
    private static String tileFallback(String fn) {
        switch (fn) {
            case "wifi": return android.provider.Settings.ACTION_WIFI_SETTINGS;
            case "bluetooth": return android.provider.Settings.ACTION_BLUETOOTH_SETTINGS;
            case "mobile_data": return android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS;
            case "airplane": return android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS;
            case "battery_saver": return android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS;
            case "dnd": return "android.settings.ZEN_MODE_SETTINGS";
            case "location": return android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS;
            case "hotspot": return android.provider.Settings.ACTION_WIRELESS_SETTINGS;
            case "nfc": return android.provider.Settings.ACTION_NFC_SETTINGS;
            case "quick_share": return android.provider.Settings.ACTION_WIRELESS_SETTINGS;
            case "dolby_atmos": return android.provider.Settings.ACTION_SOUND_SETTINGS;
            case "screen_record": return null;
            default: return android.provider.Settings.ACTION_DISPLAY_SETTINGS;
        }
    }

    /** Tên ngắn đọc lên sau khi bật tắt. */
    private static String tileTitle(String fn, String brand) {
        String n = fnDisplayName(fn, brand);
        n = n.replace("Bật hoặc tắt ", "").replace("Bắt đầu hoặc dừng ", "");
        int k = n.indexOf(" (");
        if (k > 0) n = n.substring(0, k);
        return n.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + n.substring(1);
    }

    /** Chức năng phụ mặc định của từng phím. */
    public static String defaultFn(String keyId) {
        if ("vol_up".equals(keyId) || "vol_down".equals(keyId)) return "vol_repeat";
        if ("power".equals(keyId)) return "power_menu";
        if ("home".equals(keyId)) return "meridian_notifs";
        if ("recents".equals(keyId)) return "last_app";
        if ("back".equals(keyId)) return "quick_settings";
        if ("a11y".equals(keyId)) return "a11y_settings";
        return "none";
    }

    public static String keyName(String keyId) {
        if ("vol_up".equals(keyId)) return "Tăng âm lượng";
        if ("vol_down".equals(keyId)) return "Giảm âm lượng";
        if ("power".equals(keyId)) return "Nguồn";
        if ("home".equals(keyId)) return "Màn hình chính";
        if ("back".equals(keyId)) return "Quay lại";
        if ("a11y".equals(keyId)) return "Trình đọc màn hình";
        return "Gần đây";
    }

    private String fnOf(String keyId) {
        return prefs != null ? prefs.getString("fn_" + keyId, defaultFn(keyId)) : defaultFn(keyId);
    }

    private android.hardware.camera2.CameraManager.TorchCallback torchCallback;
    private boolean torchOn = false;
    private String torchCamera = null;

    private void setupTorch() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            android.hardware.camera2.CameraManager cm =
                    (android.hardware.camera2.CameraManager) getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id)
                        .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) {
                    torchCamera = id;
                    break;
                }
            }
            torchCallback = new android.hardware.camera2.CameraManager.TorchCallback() {
                @Override
                public void onTorchModeChanged(String cameraId, boolean enabled) {
                    if (cameraId.equals(torchCamera)) torchOn = enabled;
                }
            };
            cm.registerTorchCallback(torchCallback, handler);
        } catch (Exception ignored) {
        }
    }

    private void mediaKey(int code) {
        try {
            long t = android.os.SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, code, 0));
            am.dispatchMediaKeyEvent(new android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_UP, code, 0));
        } catch (Exception ignored) {
        }
    }

    private void startSafely(android.content.Intent i) {
        try {
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    /** Thực hiện một chức năng. speaker: phím để đọc thông báo. */
    private void runFn(String fn, View speaker) {
        if (fn == null || "none".equals(fn) || "vol_repeat".equals(fn)) return;
        buzz(40);
        if (fn.startsWith("app:")) {
            android.content.Intent li = getPackageManager().getLaunchIntentForPackage(fn.substring(4));
            if (li != null) startSafely(li);
            return;
        }
        switch (fn) {
            case "lock": lockScreen(speaker); break;
            case "power_menu": performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); break;
            case "home": performGlobalAction(GLOBAL_ACTION_HOME); break;
            case "back": performGlobalAction(GLOBAL_ACTION_BACK); break;
            case "recents": performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case "last_app":
                performGlobalAction(GLOBAL_ACTION_RECENTS);
                handler.postDelayed(new Runnable() {
                    public void run() { performGlobalAction(GLOBAL_ACTION_RECENTS); }
                }, 350);
                break;
            case "meridian_notifs": {
                android.content.Intent i = new android.content.Intent().setComponent(launcherComponent);
                i.setAction(LauncherActivity.ACTION_OPEN_NOTIFS);
                startSafely(i);
                break;
            }
            case "meridian_apps": {
                android.content.Intent i = new android.content.Intent().setComponent(launcherComponent);
                i.setAction(LauncherActivity.ACTION_OPEN_APPS);
                startSafely(i);
                break;
            }
            case "notifications": performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
            case "quick_settings": performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); break;
            case "screenshot":
                if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
                else speaker.announceForAccessibility("Chụp màn hình cần Android 9 trở lên");
                break;
            case "torch":
                if (Build.VERSION.SDK_INT >= 23 && torchCamera != null) {
                    try {
                        android.hardware.camera2.CameraManager cm =
                                (android.hardware.camera2.CameraManager) getSystemService(Context.CAMERA_SERVICE);
                        cm.setTorchMode(torchCamera, !torchOn);
                        speaker.announceForAccessibility(torchOn ? "Đèn pin tắt" : "Đèn pin bật");
                    } catch (Exception e) {
                        speaker.announceForAccessibility("Không bật được đèn pin, có thể camera đang được dùng");
                    }
                } else {
                    speaker.announceForAccessibility("Máy không có đèn pin");
                }
                break;
            case "time_battery": {
                java.util.Locale vi = new java.util.Locale("vi", "VN");
                java.util.Date now = new java.util.Date();
                String t = new java.text.SimpleDateFormat("HH:mm", vi).format(now) + ", "
                        + new java.text.SimpleDateFormat("EEEE, 'ngày' d 'tháng' M", vi).format(now);
                try {
                    android.os.BatteryManager bm = (android.os.BatteryManager) getSystemService(Context.BATTERY_SERVICE);
                    int pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
                    if (pct >= 0) t += ". Pin " + pct + " phần trăm" + (bm.isCharging() ? ", đang sạc" : "");
                } catch (Exception ignored) {
                }
                speaker.announceForAccessibility(t);
                break;
            }
            case "ringer_toggle":
                try {
                    if (am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
                        am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
                        speaker.announceForAccessibility("Đã chuyển sang rung");
                    } else {
                        am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
                        speaker.announceForAccessibility("Đã bật chuông");
                    }
                } catch (Exception e) {
                    speaker.announceForAccessibility("Không đổi được chế độ chuông khi đang bật Không làm phiền");
                }
                break;
            case "media_play_pause": mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); break;
            case "media_next": mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT); break;
            case "media_prev": mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS); break;
            case "assistant": {
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND);
                if (getPackageManager().resolveActivity(i, 0) == null) {
                    i = new android.content.Intent(android.content.Intent.ACTION_ASSIST);
                }
                startSafely(i);
                break;
            }
            case "split_screen":
                if (Build.VERSION.SDK_INT >= 24) performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN);
                break;
            case "settings": startSafely(new android.content.Intent(android.provider.Settings.ACTION_SETTINGS)); break;
            case "a11y_settings":
                startSafely(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                break;
            case "wifi": case "bluetooth": case "mobile_data": case "airplane": case "battery_saver":
            case "dnd": case "auto_rotate": case "location": case "hotspot": case "nfc": case "dark_mode":
            case "eye_comfort": case "screen_record": case "quick_share": case "dolby_atmos": {
                String b = brandOf(prefs);
                if (!fnAvailable(fn, b)) {
                    speaker.announceForAccessibility(tileTitle(fn, b) + " chỉ có trên máy Samsung");
                    break;
                }
                toggleTile(fn, tileTitle(fn, b), tileNames(fn, b), tileFallback(fn));
                break;
            }
            case "qs_list":
                listTiles();
                break;
            case "current_app": {
                String n = currentAppName();
                speaker.announceForAccessibility(n == null ? "Không biết ứng dụng đang mở" : "Đang ở " + n);
                break;
            }
            case "volume_info": {
                StringBuilder sb = new StringBuilder();
                int[] st = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, STREAM_ACCESSIBILITY};
                for (int x : st) {
                    if (x == STREAM_ACCESSIBILITY && Build.VERSION.SDK_INT < 26) continue;
                    int mx = am.getStreamMaxVolume(x), cu = am.getStreamVolume(x);
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(streamName(x)).append(" ").append(mx > 0 ? Math.round(cu * 100f / mx) : 0).append(" phần trăm");
                }
                speaker.announceForAccessibility(sb.toString());
                break;
            }
            case "latest_notif": {
                List<StatusBarNotification> list = notifications.get();
                if (list == null || list.isEmpty()) {
                    speaker.announceForAccessibility("Không có thông báo nào");
                    break;
                }
                android.service.notification.StatusBarNotification sbn = list.get(0);
                android.os.Bundle ex = sbn.getNotification().extras;
                String app;
                try {
                    PackageManager pm = getPackageManager();
                    app = pm.getApplicationLabel(pm.getApplicationInfo(sbn.getPackageName(), 0)).toString();
                } catch (Exception e) {
                    app = sbn.getPackageName();
                }
                CharSequence t = ex != null ? ex.getCharSequence(android.app.Notification.EXTRA_TITLE) : null;
                CharSequence x = ex != null ? ex.getCharSequence(android.app.Notification.EXTRA_TEXT) : null;
                speaker.announceForAccessibility("Thông báo mới nhất, " + app
                        + (t != null ? ", " + t : "") + (x != null ? ": " + x : ""));
                break;
            }
            case "camera":
                startSafely(new android.content.Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
                break;
            case "dialer":
                startSafely(new android.content.Intent(android.content.Intent.ACTION_DIAL));
                break;
            case "a11y_menu":
                if (Build.VERSION.SDK_INT >= 31) performGlobalAction(14); // GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS
                else startSafely(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                break;
            case "wifi_settings":
                startSafely(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
                break;
            case "bluetooth_settings":
                startSafely(new android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
                break;
            case "app_info_current": {
                android.view.accessibility.AccessibilityNodeInfo r = getRootInActiveWindow();
                if (r != null) {
                    startSafely(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + r.getPackageName())));
                }
                break;
            }
        }
    }

    /** Chức năng chính của từng phím (không đổi). */
    private void runPrimary(String keyId, View speaker) {
        switch (keyId) {
            case "vol_up": changeVolume(true, speaker); break;
            case "vol_down": changeVolume(false, speaker); break;
            case "power": lockScreen(speaker); break;
            case "home": buzz(20); performGlobalAction(GLOBAL_ACTION_HOME); break;
            case "back": buzz(20); performGlobalAction(GLOBAL_ACTION_BACK); break;
            case "a11y": toggleScreenReader(); break;
            default: buzz(20); performGlobalAction(GLOBAL_ACTION_RECENTS); break;
        }
    }

    // ---------------------------------------------------------------------
    //  PHÍM TRÌNH ĐỌC MÀN HÌNH
    // ---------------------------------------------------------------------

    private void toggleScreenReader() {
        buzz(40);
        if (Build.VERSION.SDK_INT >= 31) {
            performGlobalAction(13);
        } else if (Build.VERSION.SDK_INT >= 30) {
            performGlobalAction(11);
        } else {
            speak("Máy này chưa hỗ trợ phím tắt trợ năng.");
        }
    }

    // ---------------------------------------------------------------------
    //  BẬT TẮT QUA CÀI ĐẶT NHANH (Wi-Fi, Bluetooth, dữ liệu di động, máy bay...)
    //  Android 10 trở lên không cho ứng dụng tự bật tắt các mục này. Dịch vụ trợ năng
    //  mở Cài đặt nhanh, tìm đúng nút, chạm vào, đọc trạng thái mới rồi đóng lại.
    //  Không tìm thấy nút: mở trang cài đặt tương ứng.
    // ---------------------------------------------------------------------

    private static String norm(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").replace('đ', 'd').replace("-", "").trim();
    }

    private void speak(String text) {
        View v = !keyViews.isEmpty() ? keyViews.get(0) : (!navViews.isEmpty() ? navViews.get(0) : null);
        if (v != null) v.announceForAccessibility(text);
    }

    /** Tìm nút trong Cài đặt nhanh theo tên (nhiều ngôn ngữ). */
    private String lastTileWord = "";

    private android.view.accessibility.AccessibilityNodeInfo findTile(String[] names) {
        List<android.view.accessibility.AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo r = w.getRoot();
                if (r != null && String.valueOf(r.getPackageName()).contains("systemui")) roots.add(r);
            }
        } catch (Exception ignored) {
        }
        android.view.accessibility.AccessibilityNodeInfo ar = getRootInActiveWindow();
        if (ar != null && String.valueOf(ar.getPackageName()).contains("systemui")) roots.add(ar);
        for (String name : names) {
            String want = norm(name);
            for (android.view.accessibility.AccessibilityNodeInfo root : roots) {
                java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
                q.add(root);
                int guard = 0;
                while (!q.isEmpty() && guard++ < 5000) {
                    android.view.accessibility.AccessibilityNodeInfo n = q.poll();
                    if (n == null) continue;
                    for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
                    if (!n.isVisibleToUser()) continue;
                    String label = norm(nodeLabel(n));
                    if (label.length() == 0) continue;
                    if (label.equals(want) || label.startsWith(want + ",") || label.startsWith(want + " ")
                            || label.startsWith(want + ".")) {
                        android.view.accessibility.AccessibilityNodeInfo c = n;
                        int up = 0;
                        while (c != null && !c.isClickable() && up++ < 4) c = c.getParent();
                        if (c != null) {
                            lastTileWord = want;
                            return c;
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Đọc trạng thái bật/tắt của nút sau khi chạm. null: không rõ. */
    private static Boolean tileState(android.view.accessibility.AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isCheckable()) return n.isChecked();
        String l = norm(nodeLabel(n));
        CharSequence sd = Build.VERSION.SDK_INT >= 30 ? n.getStateDescription() : null;
        if (sd != null) l = l + " " + norm(sd.toString());
        if (l.contains("dang tat") || l.contains(" tat") || l.contains(" off")) return false;
        if (l.contains("dang bat") || l.contains(" bat") || l.contains(" on")) return true;
        return null;
    }

    private void closeShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(15); // GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
        else performGlobalAction(GLOBAL_ACTION_BACK);
    }

    private void toggleTile(final String fn, final String title, final String[] names, final String fallbackAction) {
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
        handler.postDelayed(new Runnable() {
            int attempt = 0;
            public void run() {
                android.view.accessibility.AccessibilityNodeInfo tile = findTile(names);
                if (tile == null && attempt == 0) {
                    // Có thể nút nằm ở trang sau của Cài đặt nhanh: lật trang rồi tìm lại
                    attempt = 1;
                    try {
                        for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                            android.view.accessibility.AccessibilityNodeInfo r = w.getRoot();
                            if (r == null || !String.valueOf(r.getPackageName()).contains("systemui")) continue;
                            android.view.accessibility.AccessibilityNodeInfo p = findPagerAny(r);
                            if (p != null) p.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                        }
                    } catch (Exception ignored) {
                    }
                    handler.postDelayed(this, 700);
                    return;
                }
                if (tile == null) {
                    closeShade();
                    speak("Không tìm thấy nút " + title + " trong Cài đặt nhanh, đã mở cài đặt " + title);
                    if (fallbackAction != null) startSafely(new android.content.Intent(fallbackAction));
                    return;
                }
                // Pixel và Android gốc: Wi-Fi và dữ liệu di động nằm chung trong nút Internet
                if (("wifi".equals(fn) || "mobile_data".equals(fn)) && "internet".equals(lastTileWord)) {
                    tile.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                    handler.postDelayed(new Runnable() {
                        public void run() { toggleInInternetPanel(fn, title); }
                    }, 1200);
                    return;
                }
                final Boolean before = tileState(tile);
                tile.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                handler.postDelayed(new Runnable() {
                    public void run() {
                        Boolean after = tileState(findTile(names));
                        if (after == null && before != null) after = !before;
                        closeShade();
                        final String msg = after == null ? "Đã chạm " + title : title + (after ? " bật" : " tắt");
                        handler.postDelayed(new Runnable() {
                            public void run() { speak(msg); }
                        }, 500);
                    }
                }, 800);
            }
        }, 900);
    }

    /** Trong bảng Internet (Pixel): chạm công tắc Wi-Fi hoặc dữ liệu di động. */
    private void toggleInInternetPanel(String fn, String title) {
        String[] want = "wifi".equals(fn) ? new String[]{"wifi", "wlan"}
                : new String[]{"du lieu di dong", "mobile data", "du lieu"};
        android.view.accessibility.AccessibilityNodeInfo sw = null;
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
                q.add(r);
                int guard = 0;
                while (!q.isEmpty() && guard++ < 4000 && sw == null) {
                    android.view.accessibility.AccessibilityNodeInfo n = q.poll();
                    if (n == null) continue;
                    for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
                    if (!n.isCheckable() || !n.isVisibleToUser()) continue;
                    // Nhãn của công tắc, hoặc của hàng chứa nó
                    String l = norm(nodeLabel(n));
                    android.view.accessibility.AccessibilityNodeInfo par = n.getParent();
                    if (par != null) l = l + " " + norm(rowText(par));
                    for (String k : want) if (l.contains(k)) { sw = n; break; }
                }
                if (sw != null) break;
            }
        } catch (Exception ignored) {
        }
        if (sw == null) {
            performGlobalAction(GLOBAL_ACTION_BACK);
            closeShade();
            speak("Không tìm thấy công tắc " + title + ", đã mở cài đặt " + title);
            String fb = tileFallback(fn);
            if (fb != null) startSafely(new android.content.Intent(fb));
            return;
        }
        final boolean before = sw.isChecked();
        android.view.accessibility.AccessibilityNodeInfo c = sw;
        if (!c.isClickable() && c.getParent() != null && c.getParent().isClickable()) c = c.getParent();
        c.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
        final String t = title;
        handler.postDelayed(new Runnable() {
            public void run() {
                performGlobalAction(GLOBAL_ACTION_BACK);
                closeShade();
                handler.postDelayed(new Runnable() {
                    public void run() { speak(t + (!before ? " bật" : " tắt")); }
                }, 500);
            }
        }, 900);
    }

    /** Ghép chữ của một hàng (để biết công tắc thuộc mục nào). */
    private static String rowText(android.view.accessibility.AccessibilityNodeInfo row) {
        StringBuilder sb = new StringBuilder(nodeLabel(row));
        for (int i = 0; i < row.getChildCount() && i < 8; i++) {
            android.view.accessibility.AccessibilityNodeInfo ch = row.getChild(i);
            if (ch != null) sb.append(' ').append(nodeLabel(ch));
        }
        return sb.toString();
    }

    /** Đọc tên mọi nút trong Cài đặt nhanh, sao chép vào bộ nhớ tạm để gửi cho người phát triển. */
    private void listTiles() {
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
        final java.util.LinkedHashSet<String> found = new java.util.LinkedHashSet<>();
        handler.postDelayed(new Runnable() {
            int page = 0;
            public void run() {
                try {
                    for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                        android.view.accessibility.AccessibilityNodeInfo r = w.getRoot();
                        if (r == null || !String.valueOf(r.getPackageName()).contains("systemui")) continue;
                        java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
                        q.add(r);
                        int guard = 0;
                        while (!q.isEmpty() && guard++ < 5000) {
                            android.view.accessibility.AccessibilityNodeInfo n = q.poll();
                            if (n == null) continue;
                            for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
                            if (!n.isClickable() || !n.isVisibleToUser()) continue;
                            String l = nodeLabel(n);
                            if (l.length() == 0) l = rowText(n).trim();
                            if (l.length() > 0 && l.length() < 80) found.add(l.replace('\n', ' '));
                        }
                        if (page < 3) {
                            android.view.accessibility.AccessibilityNodeInfo p = findPagerAny(r);
                            if (p != null) p.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                        }
                    }
                } catch (Exception ignored) {
                }
                if (++page <= 3) {
                    handler.postDelayed(this, 700);
                    return;
                }
                closeShade();
                StringBuilder sb = new StringBuilder();
                sb.append("Máy: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                        .append(", Android ").append(Build.VERSION.RELEASE)
                        .append(", hãng Meridian dùng: ").append(brandName(brandOf(prefs))).append('\n');
                for (String l : found) sb.append("- ").append(l).append('\n');
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Cài đặt nhanh", sb.toString()));
                } catch (Exception ignored) {
                }
                final int count = found.size();
                handler.postDelayed(new Runnable() {
                    public void run() {
                        speak("Đã sao chép tên " + count + " nút trong Cài đặt nhanh. Bạn có thể dán để gửi đi");
                    }
                }, 500);
            }
        }, 1000);
    }

    // =====================================================================
    //  GHI THAO TÁC VÀ BẤM HỘ
    //  Ghi: người dùng chạm đúp các nút trong một ứng dụng; mỗi lần ứng dụng báo "đã bấm",
    //  dịch vụ ghi lại mã nút và tên nút. Về màn hình chính là lưu.
    //  Bấm hộ: mở ứng dụng từ đầu, tìm lần lượt từng nút theo mã hoặc tên rồi bấm.
    // =====================================================================

    private String recPkg = null, recName = null;
    private final List<String> recSteps = new ArrayList<>();
    private long recStart = 0;

    @Override
    public void startRecording(String pkg, String name) {
        handler.removeCallbacks(recTimeout);
        recPkg = pkg;
        recName = name;
        recSteps.clear();
        recStart = android.os.SystemClock.uptimeMillis();
        handler.postDelayed(recTimeout, 5 * 60 * 1000);
        handler.postDelayed(new Runnable() {
            public void run() { speak("Bắt đầu ghi. Chạm đúp lần lượt các nút. Xong thì nhấn Home"); }
        }, 1500);
    }

    private final Runnable recTimeout = new Runnable() {
        public void run() { if (recPkg != null) finishRecording(); }
    };

    private void onRecordEvent(AccessibilityEvent e) {
        String pkg = String.valueOf(e.getPackageName());
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED && recPkg.equals(pkg)) {
            android.view.accessibility.AccessibilityNodeInfo n = e.getSource();
            String id = "", label = "";
            if (n != null) {
                try {
                    if (n.isPassword() || n.isEditable()) return;
                    id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
                    label = nodeLabel(n);
                    if (label.length() == 0) label = rowText(n).trim();
                } finally {
                    n.recycle();
                }
            }
            if (label.length() == 0) {
                CharSequence d = e.getContentDescription();
                if (d != null) label = d.toString();
                else if (!e.getText().isEmpty()) label = String.valueOf(e.getText().get(0));
            }
            if (id.length() == 0 && label.length() == 0) return;
            label = label.replace('\u001E', ' ').replace('\u001F', ' ').replace('\n', ' ').trim();
            if (label.length() > 60) label = label.substring(0, 60);
            if (recSteps.size() >= 100) {
                finishRecording();
                return;
            }
            recSteps.add(id + "\u001F" + label);
            buzz(20);
            final String say = "Bước " + recSteps.size() + ", " + (label.length() > 0 ? label : "nút không có tên");
            // Chờ trình đọc màn hình đọc xong phản hồi của nút rồi mới đọc bước
            handler.postDelayed(new Runnable() {
                public void run() { speak(say); }
            }, 700);
            return;
        }
        // Về màn hình chính (Meridian hoặc launcher khác): lưu
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && android.os.SystemClock.uptimeMillis() - recStart > 2500
                && (getPackageName().equals(pkg) || isHomePackage(pkg))) {
            finishRecording();
        }
    }

    private boolean isHomePackage(String pkg) {
        try {
            android.content.Intent h = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            h.addCategory(android.content.Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /** Ghi xong: để kết quả lại cho launcher hỏi lưu (đọc lại từng bước để kiểm tra). */
    private void finishRecording() {
        handler.removeCallbacks(recTimeout);
        String pkg = recPkg, name = recName;
        recPkg = null;
        if (pkg == null) return;
        StringBuilder sb = new StringBuilder();
        for (String st : recSteps) {
            if (sb.length() > 0) sb.append('\u001E');
            sb.append(st);
        }
        recSteps.clear();
        prefs.edit().putString("rec_pending", pkg + "\u001D" + name + "\u001D" + sb).apply();
    }

    // ----- Bấm hộ -----

    private int playToken = 0;

    /**
     * Bấm hộ thật nhanh và yên lặng:
     *  - Tắt tiếng trình đọc màn hình (âm lượng trợ năng) trong lúc bấm, chỉ phát tiếng "tích" chờ nhẹ.
     *  - Dò nút liên tục mỗi 120 ms, thấy là bấm ngay.
     *  - Bấm xong nút cuối thì trả lại tiếng trình đọc, để nghe ngay màn hình cuối (ví dụ khung nói).
     */
    /**
     * Mở nhanh trước: ứng dụng đang chạy ngầm thì chỉ đưa lên, không khởi động lại.
     * Sau 1,2 giây chưa thấy nút đầu tiên (ứng dụng đang ở màn hình khác) thì mở lại từ đầu.
     */
    private boolean launchFor(String pkg, String cls, boolean fresh) {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            i.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
            i.setClassName(pkg, cls);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | (fresh ? android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
                             : android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void playMacro(final String pkg, final String cls, final String name, String payload) {
        final String[] steps = payload.split("\u001E");
        final int token = ++playToken;
        quietOn();
        startWaitTicks(token);
        if (!launchFor(pkg, cls, false)) {
            cancelMacro();
            speak("Không mở được ứng dụng");
            return;
        }
        handler.postDelayed(new Runnable() {
            int i = 0;
            boolean relaunched = false;
            long stepStart = android.os.SystemClock.uptimeMillis();
            public void run() {
                if (token != playToken) return;
                if (i >= steps.length) return;
                String[] f = steps[i].split("\u001F", -1);
                String id = f.length > 0 ? f[0] : "", label = f.length > 1 ? f[1] : "";
                android.view.accessibility.AccessibilityNodeInfo n = findStepNode(pkg, id, label);
                if (n == null && i == 0 && !relaunched
                        && android.os.SystemClock.uptimeMillis() - stepStart > 1200
                        && isPkgOnScreen(pkg)) {
                    // Ứng dụng đã lên nhưng không có nút đầu: đang ở màn hình khác, mở lại từ đầu
                    relaunched = true;
                    launchFor(pkg, cls, true);
                    stepStart = android.os.SystemClock.uptimeMillis();
                    handler.postDelayed(this, 150);
                    return;
                }
                if (n == null) {
                    // Chờ tối đa 8 giây cho mỗi bước (ứng dụng mở chậm)
                    if (android.os.SystemClock.uptimeMillis() - stepStart < 8000) {
                        handler.postDelayed(this, 120);
                        return;
                    }
                    playToken++;
                    quietOff();
                    final String msg = "Không tìm thấy nút " + (label.length() > 0 ? label : "bước " + (i + 1)) + ", đã dừng";
                    handler.postDelayed(new Runnable() {
                        public void run() { speak(msg); }
                    }, 300);
                    return;
                }
                android.view.accessibility.AccessibilityNodeInfo c = n;
                int up = 0;
                while (c != null && !c.isClickable() && up++ < 5) c = c.getParent();
                if (c == null) c = n;
                c.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                i++;
                stepStart = android.os.SystemClock.uptimeMillis();
                handler.removeCallbacks(quietSafety);
                handler.postDelayed(quietSafety, 20000);
                if (i < steps.length) {
                    handler.postDelayed(this, 250);
                } else {
                    // Xong: trả tiếng sau một chút, bỏ qua tiếng đọc của nút vừa bấm
                    playToken++;
                    handler.postDelayed(new Runnable() {
                        public void run() { quietOff(); }
                    }, 350);
                }
            }
        }, 250);
    }

    private boolean isPkgOnScreen(String pkg) {
        android.view.accessibility.AccessibilityNodeInfo r = getRootInActiveWindow();
        return r != null && pkg.equals(String.valueOf(r.getPackageName()));
    }

    public void cancelMacro() {
        playToken++;
        quietOff();
    }

    // ----- Tắt tiếng trình đọc khi bấm hộ -----

    private static final String KEY_QUIET_VOL = "macro_saved_a11y_vol";

    private void quietOn() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            int st = AudioManager.STREAM_ACCESSIBILITY;
            if (prefs.getInt(KEY_QUIET_VOL, -1) < 0) {
                prefs.edit().putInt(KEY_QUIET_VOL, am.getStreamVolume(st)).commit();
            }
            int min = Build.VERSION.SDK_INT >= 28 ? am.getStreamMinVolume(st) : 0;
            am.setStreamVolume(st, min, 0);
        } catch (Exception ignored) {
        }
        // Lỡ có trục trặc: tối đa 20 giây là trả lại tiếng
        handler.removeCallbacks(quietSafety);
        handler.postDelayed(quietSafety, 20000);
    }

    private final Runnable quietSafety = new Runnable() {
        public void run() {
            playToken++;
            quietOff();
        }
    };

    private void quietOff() {
        handler.removeCallbacks(quietSafety);
        stopWaitTicks();
        if (Build.VERSION.SDK_INT < 26 || prefs == null) return;
        int v = prefs.getInt(KEY_QUIET_VOL, -1);
        if (v < 0) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            am.setStreamVolume(AudioManager.STREAM_ACCESSIBILITY, v, 0);
        } catch (Exception ignored) {
        }
        prefs.edit().remove(KEY_QUIET_VOL).apply();
    }

    // ----- Tiếng "tích" chờ -----

    private android.media.ToneGenerator waitTone;
    private Runnable waitTick;

    private void startWaitTicks(final int token) {
        stopWaitTicks();
        try {
            waitTone = new android.media.ToneGenerator(AudioManager.STREAM_MUSIC, 35);
        } catch (Exception e) {
            waitTone = null;
            return;
        }
        waitTick = new Runnable() {
            public void run() {
                if (token != playToken || waitTone == null) return;
                try {
                    waitTone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 40);
                } catch (Exception ignored) {
                }
                handler.postDelayed(this, 450);
            }
        };
        handler.post(waitTick);
    }

    private void stopWaitTicks() {
        if (waitTick != null) handler.removeCallbacks(waitTick);
        waitTick = null;
        if (waitTone != null) {
            try {
                waitTone.release();
            } catch (Exception ignored) {
            }
            waitTone = null;
        }
    }

    private android.view.accessibility.AccessibilityNodeInfo findStepNode(String pkg, String id, String label) {
        List<android.view.accessibility.AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo r = w.getRoot();
                if (r != null && pkg.equals(String.valueOf(r.getPackageName()))) roots.add(r);
            }
        } catch (Exception ignored) {
        }
        android.view.accessibility.AccessibilityNodeInfo ar = getRootInActiveWindow();
        if (ar != null && pkg.equals(String.valueOf(ar.getPackageName()))) roots.add(ar);
        String want = norm(label);
        for (android.view.accessibility.AccessibilityNodeInfo root : roots) {
            // Theo mã nút trước; nhiều nút cùng mã thì chọn nút đúng tên
            if (id.length() > 0) {
                List<android.view.accessibility.AccessibilityNodeInfo> byId = root.findAccessibilityNodeInfosByViewId(id);
                if (byId != null && !byId.isEmpty()) {
                    if (byId.size() == 1 || want.length() == 0) {
                        if (byId.get(0).isVisibleToUser()) return byId.get(0);
                    }
                    for (android.view.accessibility.AccessibilityNodeInfo n : byId) {
                        if (n.isVisibleToUser() && norm(nodeLabel(n)).equals(want)) return n;
                    }
                }
            }
            // Theo tên nút
            if (want.length() > 0) {
                java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
                q.add(root);
                int guard = 0;
                while (!q.isEmpty() && guard++ < 5000) {
                    android.view.accessibility.AccessibilityNodeInfo n = q.poll();
                    if (n == null) continue;
                    for (int k = 0; k < n.getChildCount(); k++) q.add(n.getChild(k));
                    if (n.isVisibleToUser() && norm(nodeLabel(n)).equals(want)) return n;
                }
            }
        }
        return null;
    }

    /** Vùng cuộn lớn nhất (dùng cho trang Cài đặt nhanh). */
    private android.view.accessibility.AccessibilityNodeInfo findPagerAny(android.view.accessibility.AccessibilityNodeInfo root) {
        android.view.accessibility.AccessibilityNodeInfo best = null;
        long bestArea = 0;
        java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(root);
        int guard = 0;
        while (!q.isEmpty() && guard++ < 3000) {
            android.view.accessibility.AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            if (n.isScrollable() && n.isVisibleToUser()) {
                android.graphics.Rect r = new android.graphics.Rect();
                n.getBoundsInScreen(r);
                long a = (long) r.width() * r.height();
                if (a > bestArea) {
                    best = n;
                    bestArea = a;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
        }
        return best;
    }

    /** Ứng dụng đang mở. */
    private String currentAppName() {
        try {
            android.view.accessibility.AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null) return null;
            String pkg = String.valueOf(r.getPackageName());
            if (pkg.equals(getPackageName())) return "Meridian Launcher";
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------
    //  MỘT PHÍM NỔI (dùng chung cho cả 6 phím)
    //  Chạm hoặc rê lên: rung nhẹ, đọc tên.
    //  Nhấc tay ngay trên phím: chức năng chính, ngay lập tức.
    //  Giữ 0,8 giây: rung báo hiệu, nhấc tay là chức năng phụ người dùng đã chọn.
    //  Rê ra khỏi phím rồi mới nhấc: không làm gì.
    // ---------------------------------------------------------------------

    private static final long HOLD_MS = 800;

    /** Phím âm lượng và nguồn dùng cách bấm cũ (giữ để kích hoạt)? Mặc định: có. */
    private boolean classicSide(String id) {
        boolean side = "vol_up".equals(id) || "vol_down".equals(id) || "power".equals(id);
        return side && (prefs == null || !"instant".equals(prefs.getString("side_mode", "classic")));
    }

    // Phím điều hướng ở chế độ "chạm là chạy ngay"
    private boolean navTouch(String id) {
        boolean nav = "recents".equals(id) || "home".equals(id) || "back".equals(id);
        return nav && prefs != null && "touch".equals(prefs.getString("nav_mode", "lift"));
    }

    private String fnName(String fn) {
        if (fn.startsWith("app:")) {
            try {
                PackageManager pm = getPackageManager();
                return "mở " + pm.getApplicationLabel(pm.getApplicationInfo(fn.substring(4), 0));
            } catch (Exception e) {
                return "mở ứng dụng";
            }
        }
        String dn = fnDisplayName(fn, brandOf(prefs));
        if (!dn.equals(fn)) return dn.substring(0, 1).toLowerCase() + dn.substring(1);
        return fn;
    }

    private class FloatKey extends View {
        final String id;
        boolean down = false;
        boolean longArmed = false;
        boolean repeating = false;

        // ----- Cách bấm cũ cho phím âm lượng và nguồn -----
        // Âm lượng: giữ khoảng 1 giây (có trình đọc) thì bắt đầu chỉnh, giữ tiếp thì lặp lại.
        // Nguồn: giữ hơn 1 giây rồi nhấc: khoá màn hình. Giữ hơn 3 giây rồi nhấc: chức năng phụ.
        boolean lockArmed = false, fnArmed = false;

        final Runnable classicRepeat = new Runnable() {
            public void run() {
                if (!down) return;
                changeVolume("vol_up".equals(id), FloatKey.this);
                handler.postDelayed(this, 450);
            }
        };

        final Runnable classicArmLock = new Runnable() {
            public void run() {
                if (!down) return;
                lockArmed = true;
                buzz(40); // rung 2 lần, không nói
                handler.postDelayed(new Runnable() {
                    public void run() { if (down && !fnArmed) buzz(40); }
                }, 150);
            }
        };

        final Runnable classicArmFn = new Runnable() {
            public void run() {
                if (!down) return;
                String fn = fnOf(id);
                if ("none".equals(fn)) return;
                fnArmed = true;
                buzz(80);
                announceForAccessibility("Nhấc tay để " + fnName(fn));
            }
        };

        private void classicBegin(boolean screenReader) {
            down = true;
            lockArmed = false;
            fnArmed = false;
            if (screenReader) {
                buzz(15);
                announceForAccessibility(keyName(id));
            }
            if ("power".equals(id)) {
                handler.postDelayed(classicArmLock, screenReader ? 1000 : 0);
                handler.postDelayed(classicArmFn, 3000);
            } else {
                handler.postDelayed(classicRepeat, screenReader ? 900 : 0);
            }
        }

        private void classicEnd() {
            handler.removeCallbacks(classicRepeat);
            handler.removeCallbacks(classicArmLock);
            handler.removeCallbacks(classicArmFn);
            boolean wasDown = down;
            down = false;
            if (!wasDown || !"power".equals(id)) return;
            if (fnArmed) runFn(fnOf(id), this);
            else if (lockArmed) lockScreen(this);
        }

        final Runnable arm = new Runnable() {
            public void run() {
                if (!down) return;
                String fn = fnOf(id);
                if ("vol_repeat".equals(fn) && ("vol_up".equals(id) || "vol_down".equals(id))) {
                    repeating = true;
                    handler.post(repeat);
                } else {
                    longArmed = true;
                    buzz(40);
                }
            }
        };

        final Runnable repeat = new Runnable() {
            public void run() {
                if (!down || !repeating) return;
                changeVolume("vol_up".equals(id), FloatKey.this);
                handler.postDelayed(this, REPEAT_MS);
            }
        };

        FloatKey(Context c, String id) {
            super(c);
            this.id = id;
            if ("a11y".equals(id)) {
                // Phím trình đọc màn hình: phải chạm hai lần mới bật hoặc tắt
                setContentDescription("Trình đọc màn hình");
                setClickable(true);
                setLongClickable(true);
                setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { toggleScreenReader(); }
                });
                setOnLongClickListener(new View.OnLongClickListener() {
                    public boolean onLongClick(View v) {
                        String fn = fnOf("a11y");
                        if (!"none".equals(fn)) runFn(fn, FloatKey.this);
                        return true;
                    }
                });
            }
        }

        // ----- Phím trình đọc màn hình: chạm hai lần -----
        // Có trình đọc: khi ngón tay chạm vào, phím tạm hiện với trình đọc để nhận tiêu điểm.
        // Trình đọc tự đọc tên phím, chạm hai lần là bật tắt, chạm hai lần và giữ là chức năng phụ.
        // Vài giây sau khi rời phím, phím ẩn lại để vuốt không đi qua.
        // Không có trình đọc: chạm hai lần nhanh là bật tắt, giữ 0,8 giây là chức năng phụ.
        long lastTapUp = 0;
        boolean a11yLongDone = false;

        final Runnable hideFromReader = new Runnable() {
            public void run() {
                setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
        };

        final Runnable a11yHold = new Runnable() {
            public void run() {
                a11yLongDone = true;
                lastTapUp = 0;
                buzz(40);
                String fn = fnOf("a11y");
                if (!"none".equals(fn)) runFn(fn, FloatKey.this);
            }
        };

        private boolean a11yHover(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_HOVER_ENTER:
                    handler.removeCallbacks(hideFromReader);
                    buzz(15);
                    if (getImportantForAccessibility() != View.IMPORTANT_FOR_ACCESSIBILITY_YES) {
                        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    }
                    sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_HOVER_ENTER);
                    break;
                case MotionEvent.ACTION_HOVER_EXIT:
                    sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                    handler.removeCallbacks(hideFromReader);
                    handler.postDelayed(hideFromReader, 5000);
                    break;
            }
            return true;
        }

        private boolean a11yTouch(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    a11yLongDone = false;
                    buzz(15);
                    handler.postDelayed(a11yHold, HOLD_MS);
                    break;
                case MotionEvent.ACTION_UP: {
                    handler.removeCallbacks(a11yHold);
                    if (a11yLongDone || !inside(e)) break;
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - lastTapUp < 500) {
                        lastTapUp = 0;
                        toggleScreenReader();
                    } else {
                        lastTapUp = now;
                    }
                    break;
                }
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(a11yHold);
                    break;
            }
            return true;
        }

        private void begin(boolean speak) {
            down = true;
            longArmed = false;
            repeating = false;
            if (speak) {
                buzz(15);
                announceForAccessibility(keyName(id));
            }
            if (!"none".equals(fnOf(id))) handler.postDelayed(arm, HOLD_MS);
        }

        private void end(boolean activate) {
            handler.removeCallbacks(arm);
            handler.removeCallbacks(repeat);
            boolean wasDown = down, wasRepeating = repeating, armed = longArmed;
            down = false;
            repeating = false;
            if (!wasDown || !activate || wasRepeating) return;
            if (armed) runFn(fnOf(id), this);
            else runPrimary(id, this);
        }

        private boolean inside(MotionEvent e) {
            return e.getX() >= 0 && e.getY() >= 0 && e.getX() <= getWidth() && e.getY() <= getHeight();
        }

        // Chạm là chạy ngay: chạy một lần khi ngón tay vừa chạm hoặc rê vào phím
        private void touchNow() {
            if (down) return;
            down = true;
            buzz(25);
            runPrimary(id, this);
        }

        @Override
        public boolean onHoverEvent(MotionEvent e) {
            if ("a11y".equals(id)) return a11yHover(e);
            if (navTouch(id)) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_HOVER_ENTER) touchNow();
                else if (a == MotionEvent.ACTION_HOVER_EXIT) down = false;
                return true;
            }
            boolean classic = classicSide(id);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_HOVER_ENTER:
                    if (classic) classicBegin(true);
                    else begin(true);
                    return true;
                case MotionEvent.ACTION_HOVER_EXIT:
                    if (classic) classicEnd();
                    else end(inside(e));
                    return true;
            }
            return true;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if ("a11y".equals(id)) return a11yTouch(e);
            if (navTouch(id)) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) touchNow();
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) down = false;
                return true;
            }
            boolean classic = classicSide(id);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (classic) classicBegin(false);
                    else begin(false);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (classic) classicEnd();
                    else end(inside(e));
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (classic) {
                        down = false;
                        classicEnd();
                    } else end(false);
                    return true;
            }
            return true;
        }
    }

    // =====================================================================
    //  NHẬP BỐ CỤC TỪ MÀN HÌNH CHÍNH CŨ
    //  Dịch vụ đọc cây trợ năng của màn hình chính cũ (ví dụ One UI Home):
    //  lật về trang đầu, đọc từng trang, mở từng thư mục, rồi ghi kết quả
    //  để Meridian Launcher dựng lại bố cục.
    // =====================================================================

    private static String nodeLabel(android.view.accessibility.AccessibilityNodeInfo n) {
        CharSequence d = n.getContentDescription();
        CharSequence t = n.getText();
        String s = (d != null && d.length() > 0) ? d.toString() : (t != null ? t.toString() : "");
        return s.trim();
    }


    // =====================================================================
    //  PHÍM ĐIỀU HƯỚNG NỔI: Gần đây, Màn hình chính, Quay lại (sát mép dưới)
    //  Chạm: đọc tên. Nhấc tay: hoạt động ngay. Giữ 0,8 giây: chức năng phụ (nếu bật).
    //  Không nằm trong cây trợ năng: vuốt bằng trình đọc màn hình không đi qua.
    // =====================================================================

    private static final int NAV_RECENTS = 0, NAV_HOME = 1, NAV_BACK = 2;
    private static final long NAV_LONG_MS = 800;
    private final List<View> navViews = new ArrayList<>();
    private boolean keyboardShown = false;

    private boolean pref(String key, boolean def) {
        return prefs != null && prefs.getBoolean(key, def);
    }

    private void addNavKeys() {
        removeNavKeys();
        if (!pref("keys_runtime_enabled", false) || !pref("nav_enabled", false)) return;
        if (keyboardShown && pref("nav_hide_keyboard", true)) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels;
        float hMm = prefs.getFloat("nav_height_mm", 9f);
        float upMm = prefs.getFloat("nav_offset_mm", 0f);
        int h = mm(hMm);
        int y = Math.max(0, mm(upMm));
        boolean reversed = pref("nav_reversed", false);
        List<String> ids = new ArrayList<>();
        if (reversed) { ids.add("back"); ids.add("home"); ids.add("recents"); }
        else { ids.add("recents"); ids.add("home"); ids.add("back"); }
        // Phím trình đọc màn hình: thêm vào đầu hoặc cuối hàng
        if (pref("nav_a11y_key", false)) {
            if (pref("nav_a11y_left", false)) ids.add(0, "a11y");
            else ids.add("a11y");
        }
        int count = ids.size();
        int each = w / count;
        for (int i = 0; i < count; i++) {
            String kid = ids.get(i);
            FloatKey v = new FloatKey(this, kid);
            v.setBackgroundColor("home".equals(kid) ? 0x66FFFFFF : "a11y".equals(kid) ? 0x553399FF : 0x44FFFFFF);
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    i == count - 1 ? w - each * (count - 1) : each, h,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM | Gravity.LEFT;
            lp.x = each * i;
            lp.y = y;
            try {
                wm.addView(v, lp);
                navViews.add(v);
            } catch (Exception ignored) {
            }
        }
    }

    private void removeNavKeys() {
        for (View v : navViews) {
            try {
                wm.removeView(v);
            } catch (Exception ignored) {
            }
        }
        navViews.clear();
    }

    /** Bàn phím hiện hay ẩn: tự ẩn phím điều hướng để không che hàng phím cuối. */
    private void checkKeyboard() {
        boolean shown = false;
        try {
            for (android.view.accessibility.AccessibilityWindowInfo wi : getWindows()) {
                if (wi.getType() == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) shown = true;
            }
        } catch (Exception ignored) {
        }
        if (shown != keyboardShown) {
            keyboardShown = shown;
            if (pref("nav_enabled", false) && pref("nav_hide_keyboard", true)) addNavKeys();
        }
    }

}
