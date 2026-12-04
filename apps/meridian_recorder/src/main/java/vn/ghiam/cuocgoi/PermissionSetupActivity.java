package vn.ghiam.cuocgoi;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;

/** Thiết lập quyền lần đầu (từ bản 1.0): lần lượt từng quyền bắt buộc, mỗi bước một nút "Cấp quyền". */
public final class PermissionSetupActivity extends Activity {
    private boolean requestedRuntime, systemPage;
    private int step;
    private static final String[] NAMES = {"Micro, camera và thông báo", "Thông báo điều khiển ghi", "Trợ năng nhận diện cuộc gọi (Meridian)",
            "Nhận tên người gọi (đã tích hợp Meridian)", "Hiển thị cửa sổ camera kết hợp", "Điều chỉnh độ sáng màn hình",
            "Điều chỉnh chế độ Không làm phiền", "Cho phép hoạt động nền", "Hẹn giờ chính xác"};

    static boolean completed(Context c) { return c.getSharedPreferences("recorder", 0).getBoolean("setup_complete10", false); }

    private boolean listener() {
        String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        ComponentName name = new ComponentName(this, CallerNotices.class);
        if (enabled != null) for (String item : enabled.split(":"))
            if (item.equalsIgnoreCase(name.flattenToString()) || item.equalsIgnoreCase(name.flattenToShortString())) return true;
        return false;
    }

    private String[] missingRuntime() {
        ArrayList<String> out = new ArrayList<>();
        for (String p : new String[]{android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CAMERA})
            if (checkSelfPermission(p) != 0) out.add(p);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) out.add("android.permission.POST_NOTIFICATIONS");
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != 0) out.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        return out.toArray(new String[0]);
    }

    private void open(Intent intent) { systemPage = true; startActivity(intent); }

    private void requestCurrent() {
        try {
            if (step == 0) {
                String[] missing = missingRuntime();
                if (missing.length == 0) { showNext(); return; }
                boolean denied = false;
                for (String p : missing)
                    if (getSharedPreferences("permission_requests", 0).getBoolean(p, false) && !shouldShowRequestPermissionRationale(p)) denied = true;
                if (denied) { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); return; }
                for (String p : missing) getSharedPreferences("permission_requests", 0).edit().putBoolean(p, true).apply();
                requestPermissions(missing, 1);
                return;
            }
            Intent intent;
            switch (step) {
                case 1: intent = Build.VERSION.SDK_INT >= 26 ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())); break;
                case 2: intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS); break;
                case 3: intent = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"); break;
                case 4: intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())); break;
                case 5: intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())); break;
                case 6: intent = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); break;
                case 7: intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())); break;
                default:
                    if (Build.VERSION.SDK_INT < 31) { showNext(); return; }
                    intent = new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM", Uri.parse("package:" + getPackageName()));
            }
            open(intent);
        } catch (Exception e) {
            systemPage = false;
            Toast.makeText(this, "Hãy cấp quyền trong Cài đặt Android của Meridian Recorder", Toast.LENGTH_LONG).show();
        }
    }

    private void showNext() {
        step = missingRuntime().length > 0 ? 0 : !RecordService.notificationsAllowed(this) ? 1 : !AutoRecording.accessibility(this) ? 2
                : !Settings.canDrawOverlays(this) ? 4 : !ScreenLight.allowed(this) ? 5 : !QuietMode.allowed(this) ? 6
                : !((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()) ? 7
                : (Build.VERSION.SDK_INT < 31 || DailySchedule.exactAllowed(this)) ? 9 : 8;
        if (step == 9) {
            getSharedPreferences("recorder", 0).edit().putBoolean("setup_complete10", true).putBoolean("permissions_seen", true).apply();
            AutoRecording.restore(this);
            setResult(RESULT_OK);
            finish();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(24, 32, 24, 24);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft() + 24, insets.getSystemWindowInsetTop() + 32, insets.getSystemWindowInsetRight() + 24, insets.getSystemWindowInsetBottom() + 24);
            return insets;
        });
        TextView title = new TextView(this);
        title.setText("Thiết lập Meridian Recorder");
        title.setTextSize(26);
        box.addView(title);
        TextView info = new TextView(this);
        info.setText("Quyền bắt buộc: " + NAMES[step] + "\nCho phép quyền này để hoàn tất thiết lập. Quyền do Android quản lý; ứng dụng không tự cấp thay bạn.");
        info.setTextSize(21);
        info.setPadding(0, 24, 0, 24);
        box.addView(info);
        Button grant = new Button(this);
        grant.setText("Cấp quyền");
        grant.setTextSize(22);
        grant.setMinHeight(72);
        grant.setOnClickListener(v -> requestCurrent());
        box.addView(grant);
        Button close = new Button(this);
        close.setText("Đóng thiết lập");
        close.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
        box.addView(close);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    @Override public void onBackPressed() { setResult(RESULT_CANCELED); finish(); }
    @Override public void onCreate(Bundle state) { super.onCreate(state); showNext(); }

    @Override protected void onPostResume() {
        super.onPostResume();
        if (systemPage) { systemPage = false; showNext(); }
        else if (step == 0 && !requestedRuntime) { requestedRuntime = true; requestCurrent(); }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        showNext();
    }
}
