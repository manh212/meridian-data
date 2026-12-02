package com.ngocnhi.meridian;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.Locale;

/**
 * Compatibility shim for floating-key metadata in `.mpk` plugin mode.
 * Does not register a duplicate AccessibilityService alongside Meridian TalkBack.
 */
public final class MeridianKeysService {

    public static volatile MeridianKeysService instance = null;

    public static final String[] BRAND_IDS = {"samsung", "xiaomi", "oppo", "vivo", "pixel", "other"};
    public static final String[] BRAND_NAMES = {
        "Samsung", "Xiaomi / Redmi / Poco", "Oppo / Realme / OnePlus", "Vivo / iQOO", "Google Pixel", "Hãng khác"
    };
    public static final String[] FN_IDS = {
        "none", "torch", "wifi", "bt", "mobile", "hotspot", "dnd", "rotate", "screenshot", "app"
    };

    public static String detectBrand() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("samsung")) return "samsung";
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return "xiaomi";
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) return "oppo";
        if (m.contains("vivo") || m.contains("iqoo")) return "vivo";
        if (m.contains("google")) return "pixel";
        return "other";
    }

    public static String brandOf(SharedPreferences p) {
        String b = p.getString("keys_brand", "auto");
        return "auto".equals(b) ? detectBrand() : b;
    }

    public static String brandName(String b) {
        for (int i = 0; i < BRAND_IDS.length; i++) {
            if (BRAND_IDS[i].equals(b)) return BRAND_NAMES[i];
        }
        return "Tự nhận";
    }

    public static boolean fnAvailable(String fn, String brand) {
        return fn != null && !fn.isEmpty();
    }

    public static String fnDisplayName(String fn, String brand) {
        if ("torch".equals(fn)) return "Bật/tắt đèn pin";
        if ("wifi".equals(fn)) return "Bật/tắt Wi-Fi";
        if ("bt".equals(fn)) return "Bật/tắt Bluetooth";
        if ("mobile".equals(fn)) return "Dữ liệu di động";
        if ("hotspot".equals(fn)) return "Điểm phát sóng";
        if ("dnd".equals(fn)) return "Không làm phiền";
        if ("rotate".equals(fn)) return "Xoay màn hình";
        if ("screenshot".equals(fn)) return "Chụp màn hình";
        if ("app".equals(fn)) return "Mở ứng dụng";
        return "Không làm gì";
    }

    public static String defaultFn(String keyId) {
        return "none";
    }

    public static String keyName(String keyId) {
        if ("back".equals(keyId)) return "Quay lại";
        if ("home".equals(keyId)) return "Màn hình chính";
        if ("recents".equals(keyId)) return "Ứng dụng gần đây";
        if ("power".equals(keyId)) return "Nguồn";
        return keyId == null ? "" : keyId;
    }

    public static boolean canWriteSecure(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    public void startImport(String targetPkg) {}

    public void cancelImport() {}

    public void playMacro(String packageName, String className, String name, String steps) {}

    public void startRecording(String packageName, String name) {}

    public boolean performGlobalAction(int action) {
        return false;
    }
}
