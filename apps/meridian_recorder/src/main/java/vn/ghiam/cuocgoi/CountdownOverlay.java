package vn.ghiam.cuocgoi;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

/** Số đếm ngược lớn ở giữa màn hình (cần quyền hiển thị trên ứng dụng khác); tự gỡ trước khi bắt đầu ghi. */
final class CountdownOverlay {
    private static TextView view;

    static void show(Context c, int seconds, String what) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(c)) return;
        try {
            WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            if (view == null) {
                view = new TextView(c.getApplicationContext());
                view.setTextColor(Color.WHITE);
                view.setGravity(Gravity.CENTER);
                view.setPadding(60, 40, 60, 40);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xCC000000);
                bg.setCornerRadius(48);
                view.setBackground(bg);
                view.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                        Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.CENTER;
                wm.addView(view, p);
            }
            view.setText(what + "\n" + seconds);
            view.setTextSize(28);
        } catch (Exception e) { DebugJournal.failure("countdown_overlay", e); view = null; }
    }

    static void hide(Context c) {
        if (view == null) return;
        try { ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(view); } catch (Exception ignored) { }
        view = null;
    }
}
