package com.lephuong.filemanager;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.UserManager;
import android.provider.Settings;

import java.io.File;

/** Hands a single APK to Android for interactive installation; never commits a session. */
final class FmApkLauncher {
    private FmApkLauncher() {}

    /** Null means Android accepted the intent, not that installation succeeded. */
    static String open(Activity host, File file) {
        if (file == null || !"apk".equals(Fm.ext(file.getName()))) return "Đây không phải là tệp APK.";
        final Intent view;
        try {
            view = FmUri.viewIntent(host, file, null);
            view.setClipData(ClipData.newRawUri("APK", view.getData()));
        } catch (RuntimeException error) {
            return "Không đọc được tệp APK. Hãy kiểm tra tệp và quyền truy cập.";
        }
        try {
            UserManager user = host.getSystemService(UserManager.class);
            if (user != null && (user.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS)
                    || user.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                    || (Build.VERSION.SDK_INT >= 29
                    && user.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)))) {
                return "Chính sách thiết bị không cho phép cài đặt ứng dụng từ nguồn này.";
            }
            PackageManager pm = host.getPackageManager();
            if (Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls()) {
                try {
                    host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.fromParts("package", host.getPackageName(), null)));
                    return "Meridian chưa được phép cài ứng dụng. Nếu tin cậy nguồn này, hãy cấp quyền rồi mở lại tệp.";
                } catch (RuntimeException unavailable) {
                    return "Meridian chưa có quyền cài ứng dụng và không mở được cài đặt quyền trên máy này.";
                }
            }
            // Use the system installer/resolver. If a third-party viewer has claimed APKs,
            // let the user choose instead of giving that app the file automatically.
            ResolveInfo target = pm.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY);
            if (target != null && target.activityInfo != null && target.activityInfo.applicationInfo != null
                    && (target.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                Intent chooser = Intent.createChooser(view, "Chọn trình cài đặt gói");
                chooser.setClipData(view.getClipData());
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                host.startActivity(chooser);
            } else {
                // A null preflight can also be caused by Android package visibility.
                host.startActivity(view);
            }
            return null;
        } catch (ActivityNotFoundException unavailable) {
            return "Không tìm thấy trình cài đặt gói trên thiết bị này.";
        } catch (SecurityException denied) {
            return "Android không cho phép mở trình cài đặt gói từ Meridian.";
        } catch (RuntimeException error) {
            return "Không mở được trình cài đặt gói. Hãy thử Mở bằng ứng dụng khác.";
        }
    }
}
