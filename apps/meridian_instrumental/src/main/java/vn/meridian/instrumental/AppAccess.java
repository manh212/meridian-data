package vn.meridian.instrumental;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

final class AppAccess {
    private static final int STORAGE_REQUEST = 201;
    private static final int NOTIFICATION_REQUEST = 202;
    private static final String EXPORT_CHANNEL = "music_exports";
    private static final int EXPORT_NOTIFICATION = 203;
    private static final String PREFS_NAME = "meridian_instrumental_access";

    private final MainActivity main;
    private final Activity host;
    private final SharedPreferences prefs;
    private final NotificationManager notifications;
    private final WindowManager windows;
    private final Runnable playToggle;
    private Runnable afterStorage;
    private Runnable afterNotifications;
    private Runnable afterSettings;
    private View overlay;

    AppAccess(MainActivity main, Runnable playToggle) {
        this.main = main;
        this.host = main.hostActivity();
        this.playToggle = playToggle;
        this.prefs = host.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.notifications = host.getSystemService(NotificationManager.class);
        this.windows = host.getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= 26 && notifications != null) {
            notifications.createNotificationChannel(new NotificationChannel(EXPORT_CHANNEL,
                    "Kết quả xuất nhạc", NotificationManager.IMPORTANCE_DEFAULT));
        }
    }

    private static final String EXPORT_NOTICE_OFFERED = "export_notice_offered";

    boolean storageGranted() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return granted(Manifest.permission.READ_EXTERNAL_STORAGE)
                && granted(Manifest.permission.WRITE_EXTERNAL_STORAGE);
    }

    private boolean granted(String permission) {
        return host.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean channelBlocked() {
        if (Build.VERSION.SDK_INT < 26 || notifications == null) return false;
        NotificationChannel channel = notifications.getNotificationChannel(EXPORT_CHANNEL);
        return channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
    }

    private boolean notificationsGranted() {
        return notifications != null
                && (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))
                && (Build.VERSION.SDK_INT < 24 || notifications.areNotificationsEnabled()) && !channelBlocked();
    }

    boolean hasMissingPermissions() {
        return !storageGranted() || !notificationsGranted();
    }

    private String storageName() {
        return Build.VERSION.SDK_INT >= 30 ? "quyền quản lý mọi tệp" : "quyền truy cập bộ nhớ";
    }

    private static final String STORAGE_REASON = "Mở và lưu tệp nhạc hoặc SoundFont trong bộ nhớ dùng chung.";
    private static final String NOTICE_REASON = "Báo khi xuất tệp thành công hoặc gặp lỗi.";
    private static final String OVERLAY_REASON = "Dùng nút nghe, dừng và mở lại ứng dụng trong cửa sổ điều khiển nổi.";

    void center() {
        List<String> rows = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (!storageGranted()) {
            rows.add("Bộ nhớ. " + STORAGE_REASON);
            actions.add(() -> explainStorage("", this::center, this::center));
        }
        if (!notificationsGranted()) {
            rows.add("Thông báo. " + NOTICE_REASON);
            actions.add(() -> explainNotifications(this::center, false));
        }
        if (!Settings.canDrawOverlays(host)) {
            rows.add("Hiển thị trên ứng dụng khác. " + OVERLAY_REASON);
            actions.add(() -> explainOverlay(this::center, this::center));
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(host)
                .setTitle("Lý do cần cấp quyền")
                .setNegativeButton("Đóng", null);
        if (rows.isEmpty()) dialog.setMessage("Tất cả quyền cho các chức năng hiện tại đã được cấp.");
        else dialog.setItems(rows.toArray(new String[0]), (window, selected) -> actions.get(selected).run());
        dialog.show();
    }

    void explainStorage(String operation, Runnable grantedAction) {
        explainStorage(operation, grantedAction, () -> main.showMessage("Quyền truy cập bộ nhớ chưa được cấp."));
    }

    private void explainStorage(String operation, Runnable grantedAction, Runnable deniedAction) {
        if (storageGranted()) {
            grantedAction.run();
            return;
        }
        boolean allFiles = Build.VERSION.SDK_INT >= 30;
        Runnable completed = () -> {
            if (storageGranted()) grantedAction.run();
            else deniedAction.run();
        };
        String reason = operation.isEmpty() ? STORAGE_REASON : operation + "\n" + STORAGE_REASON;
        new AlertDialog.Builder(host).setTitle("Lý do cần " + storageName())
                .setMessage(reason)
                .setNegativeButton("Để sau", (dialog, which) -> deniedAction.run())
                .setOnCancelListener(dialog -> deniedAction.run())
                .setPositiveButton(allFiles ? "Mở cài đặt" : "Cấp quyền", (dialog, which) -> {
                    if (allFiles) {
                        if (openStorageSettings()) afterSettings = completed;
                        else deniedAction.run();
                    } else if (prefs.getBoolean("storage_requested", false)
                            && !host.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            && !host.shouldShowRequestPermissionRationale(Manifest.permission.READ_EXTERNAL_STORAGE)) {
                        if (openApplicationSettings()) afterSettings = completed;
                        else deniedAction.run();
                    } else {
                        afterStorage = completed;
                        prefs.edit().putBoolean("storage_requested", true).apply();
                        host.requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_REQUEST);
                    }
                }).show();
    }

    private boolean openStorageSettings() {
        Intent app = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri());
        if (launch(app)) return true;
        if (launch(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))) return true;
        main.showMessage("Thiết bị chưa mở được cài đặt quản lý mọi tệp.");
        return false;
    }

    void offerExportNotices(Runnable continueExport) {
        if (notificationsGranted() || prefs.getBoolean(EXPORT_NOTICE_OFFERED, false)) {
            continueExport.run();
            return;
        }
        explainNotifications(continueExport, true);
    }

    private void explainNotifications(Runnable complete, boolean exporting) {
        Runnable skip = () -> {
            if (exporting) prefs.edit().putBoolean(EXPORT_NOTICE_OFFERED, true).apply();
            complete.run();
        };
        new AlertDialog.Builder(host).setTitle("Lý do cần quyền thông báo")
                .setMessage(NOTICE_REASON)
                .setNegativeButton(exporting ? "Xuất tệp và bỏ qua thông báo" : "Để sau",
                        (dialog, which) -> skip.run())
                .setOnCancelListener(dialog -> {
                    if (!exporting) complete.run();
                })
                .setPositiveButton("Cho phép thông báo", (dialog, which) -> {
                    if (exporting) prefs.edit().putBoolean(EXPORT_NOTICE_OFFERED, true).apply();
                    requestNotifications(complete);
                }).show();
    }

    private void requestNotifications(Runnable complete) {
        if (notificationsGranted()) {
            complete.run();
        } else if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)
                && (!prefs.getBoolean("notifications_requested", false)
                || host.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            afterNotifications = complete;
            prefs.edit().putBoolean("notifications_requested", true).apply();
            host.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_REQUEST);
        } else {
            boolean opened = false;
            if (Build.VERSION.SDK_INT >= 26) {
                Intent settings = new Intent(channelBlocked() && notifications.areNotificationsEnabled()
                        ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, host.getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, EXPORT_CHANNEL);
                opened = launch(settings);
            }
            if (opened || openApplicationSettings()) afterSettings = complete;
            else complete.run();
        }
    }

    void toggleOverlay() {
        if (overlay != null) removeOverlay();
        else explainOverlay(this::showOverlay, () -> main.showMessage("Quyền hiển thị trên ứng dụng khác chưa được cấp."));
    }

    private void explainOverlay(Runnable grantedAction, Runnable deniedAction) {
        if (Settings.canDrawOverlays(host)) {
            grantedAction.run();
            return;
        }
        new AlertDialog.Builder(host).setTitle("Lý do cần quyền hiển thị trên ứng dụng khác")
                .setMessage(OVERLAY_REASON)
                .setNegativeButton("Để sau", (dialog, which) -> deniedAction.run())
                .setOnCancelListener(dialog -> deniedAction.run())
                .setPositiveButton("Mở cài đặt", (dialog, which) -> {
                    Intent app = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri());
                    if (launch(app) || launch(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))) {
                        afterSettings = () -> {
                            if (Settings.canDrawOverlays(host)) grantedAction.run();
                            else deniedAction.run();
                        };
                    } else {
                        main.showMessage("Thiết bị chưa mở được cài đặt hiển thị nổi.");
                        deniedAction.run();
                    }
                }).show();
    }

    private Uri packageUri() {
        return Uri.fromParts("package", host.getPackageName(), null);
    }

    private boolean openApplicationSettings() {
        boolean opened = launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()));
        if (!opened) main.showMessage("Thiết bị chưa mở được cài đặt quyền ứng dụng.");
        return opened;
    }

    private boolean launch(Intent intent) {
        try {
            host.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException failure) {
            return false;
        }
    }

    void resume() {
        if (!Settings.canDrawOverlays(host)) removeOverlay();
        Runnable callback = afterSettings;
        afterSettings = null;
        if (callback != null) callback.run();
    }

    void onPermissionsResult(int code) {
        Runnable callback = null;
        if (code == STORAGE_REQUEST) {
            callback = afterStorage;
            afterStorage = null;
        } else if (code == NOTIFICATION_REQUEST) {
            callback = afterNotifications;
            afterNotifications = null;
        }
        if (callback != null) callback.run();
    }

    private void showOverlay() {
        if (windows == null || overlay != null || !Settings.canDrawOverlays(host)) return;
        LinearLayout strip = new LinearLayout(host);
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setBackgroundColor(Color.rgb(11, 18, 32));
        Button play = new Button(host);
        play.setText("Nghe / Dừng");
        play.setOnClickListener(view -> playToggle.run());
        strip.addView(play);
        Button hide = new Button(host);
        hide.setText("Ẩn điều khiển");
        hide.setOnClickListener(view -> removeOverlay());
        strip.addView(hide);
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams position = new WindowManager.LayoutParams(-2, -2, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        position.gravity = Gravity.BOTTOM | Gravity.END;
        position.y = Math.round(64 * host.getResources().getDisplayMetrics().density);
        try {
            windows.addView(strip, position);
            overlay = strip;
        } catch (WindowManager.BadTokenException | SecurityException failure) {
            main.showMessage("Chưa hiện được cửa sổ điều khiển nổi.");
        }
    }

    void removeOverlay() {
        if (overlay == null) return;
        try {
            windows.removeViewImmediate(overlay);
        } catch (IllegalArgumentException ignored) {
        } finally {
            overlay = null;
        }
    }

    void exportNotice(boolean success, String description) {
        if (!notificationsGranted()) return;
        Notification.Builder note = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(host, EXPORT_CHANNEL) : new Notification.Builder(host);
        note.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(success ? "Đã xuất tệp" : "Xuất tệp gặp lỗi")
                .setContentText(description)
                .setStyle(new Notification.BigTextStyle().bigText(description))
                .setAutoCancel(true);
        try {
            notifications.notify(EXPORT_NOTIFICATION, note.build());
        } catch (SecurityException ignored) {}
    }
}
