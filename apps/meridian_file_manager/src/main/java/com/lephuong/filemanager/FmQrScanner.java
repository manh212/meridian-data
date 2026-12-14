package com.lephuong.filemanager;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Quét mã QR / mã vạch trực tiếp từ tệp ảnh có sẵn trên máy (tận dụng mô-đun live_qr_barcode),
 * phân loại nội dung (link web, chuyển khoản VietQR, Wi-Fi, số điện thoại, văn bản)
 * và hỗ trợ đẩy thẳng ảnh mã QR lên khu vực QR của Meridian Launcher.
 */
public final class FmQrScanner {

    public static final String KIND_URL = "url";
    public static final String KIND_WIFI = "wifi";
    public static final String KIND_VIETQR = "vietqr";
    public static final String KIND_PHONE = "phone";
    public static final String KIND_EMAIL = "email";
    public static final String KIND_TEXT = "text";

    public static final class QrResult {
        public final String format;
        public final String content;
        public final String kind;
        public final String friendlyLabel;

        public QrResult(String format, String content, String kind, String friendlyLabel) {
            this.format = format;
            this.content = content;
            this.kind = kind;
            this.friendlyLabel = friendlyLabel;
        }
    }

    public static boolean isModuleInstalled(Context ctx) {
        return ReaderAccess.enabled(ctx) && PluginHostBridge.isFeatureInstalled(ctx, "live_qr_barcode");
    }

    /**
     * Quét mã QR / mã vạch từ một tệp ảnh trên máy.
     * Trả về danh sách kết quả (rỗng nếu không có mã hoặc chưa cài mô-đun live_qr_barcode).
     */
    public static List<QrResult> scanImageFile(Context ctx, File imgFile) {
        List<QrResult> out = new ArrayList<>();
        if (!ReaderAccess.enabled(ctx)) return out;
        if (ctx == null || imgFile == null || !imgFile.isFile()) return out;
        Bitmap bmp = null;
        try {
            Object engine = PluginHostBridge.loadFeatureEngine(
                    ctx,
                    "live_qr_barcode",
                    "com.google.android.accessibility.talkback.plugins.QrBarcodePluginEngine",
                    Object.class);
            if (engine == null) return out;

            bmp = decodeScaledBitmap(imgFile, 1600);
            if (bmp == null) return out;

            Method readMethod = engine.getClass().getMethod("read", Bitmap.class);
            Object raw = readMethod.invoke(engine, bmp);
            if (raw instanceof String[][]) {
                String[][] rows = (String[][]) raw;
                for (String[] row : rows) {
                    if (row == null || row.length < 2) continue;
                    String fmt = row[0] == null ? "QR_CODE" : row[0];
                    String content = row[1] == null ? "" : row[1].trim();
                    if (content.isEmpty()) continue;
                    String kind = classify(content);
                    out.add(new QrResult(fmt, content, kind, friendlyLabel(kind, content)));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (bmp != null) {
                try { bmp.recycle(); } catch (Throwable ignored) {}
            }
        }
        return out;
    }

    public static String classify(String content) {
        if (content == null) return KIND_TEXT;
        String t = content.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return KIND_URL;
        if (lower.startsWith("wifi:")) return KIND_WIFI;
        if (lower.startsWith("tel:")) return KIND_PHONE;
        if (lower.startsWith("mailto:")) return KIND_EMAIL;
        // Chuẩn EMVCo / VietQR ngân hàng bắt đầu bằng "000201" và thường chứa A000000727
        if (t.startsWith("000201") && (t.contains("A000000727") || t.contains("5802VN"))) return KIND_VIETQR;
        return KIND_TEXT;
    }

    public static String friendlyLabel(String kind, String content) {
        if (KIND_URL.equals(kind)) return "Liên kết web";
        if (KIND_WIFI.equals(kind)) {
            String ssid = extractWifiField(content, "S");
            return ssid.isEmpty() ? "Mạng Wi-Fi" : ("Wi-Fi: " + ssid);
        }
        if (KIND_VIETQR.equals(kind)) return "Mã QR chuyển khoản ngân hàng (VietQR)";
        if (KIND_PHONE.equals(kind)) return "Số điện thoại";
        if (KIND_EMAIL.equals(kind)) return "Địa chỉ email";
        return "Mã văn bản";
    }

    public static String extractWifiField(String wifiQr, String key) {
        if (wifiQr == null) return "";
        String prefix = key + ":";
        int idx = wifiQr.indexOf(prefix);
        if (idx < 0) return "";
        int start = idx + prefix.length();
        int end = wifiQr.indexOf(';', start);
        if (end < 0) end = wifiQr.length();
        return wifiQr.substring(start, end).trim();
    }

    /**
     * Đẩy thẳng ảnh mã QR lên khu vực QR của Meridian Launcher (chia sẻ cùng filesDir & SharedPreferences).
     * Trả về tên đã lưu nếu thành công, null nếu lỗi.
     */
    public static String pushQrImageToLauncher(Context ctx, File imgFile, String label) {
        if (!ReaderAccess.enabled(ctx)) return null;
        if (ctx == null || imgFile == null || !imgFile.isFile()) return null;
        Bitmap bmp = null;
        try {
            bmp = decodeScaledBitmap(imgFile, 1600);
            if (bmp == null) return null;
            String id = String.valueOf(System.currentTimeMillis());
            File dest = new File(ctx.getFilesDir(), "qr_" + id + ".png");
            try (FileOutputStream fos = new FileOutputStream(dest)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
            String cleanName = (label == null || label.trim().isEmpty())
                    ? stripExt(imgFile.getName()) : label.trim();
            cleanName = cleanName.replace('\u001E', ' ').replace('\u001F', ' ');

            SharedPreferences lp = ctx.getSharedPreferences("meridian_launcher", Context.MODE_PRIVATE);
            String existing = lp.getString("qr_list", "");
            String record = id + "\u001F0\u001F" + cleanName;
            String updated = (existing == null || existing.isEmpty()) ? record : (existing + "\u001E" + record);
            lp.edit().putString("qr_list", updated).apply();
            return cleanName;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bmp != null) {
                try { bmp.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    static Bitmap decodeScaledBitmap(File f, int maxSide) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
