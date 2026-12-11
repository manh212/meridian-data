package com.khiemthi.dienthoai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Hệ thống giao diện thống nhất của Điện thoại Meridian, đồng bộ với Meridian Recorder
 * và Quản lý tệp Meridian:
 * - Tự động Sáng / Tối theo hệ thống.
 * - Thẻ bo góc 14-18dp, viền mảnh 1dp, hiệu ứng chạm RippleDrawable, nút chạm tối thiểu 48-52dp.
 * - Các thành phần trang trí gắn IMPORTANT_FOR_ACCESSIBILITY_NO để trình đọc màn hình không đọc thừa.
 */
final class PhoneAppearance {
    final Context context;
    final boolean dark;
    final int background;
    final int surface;
    final int ink;
    final int secondary;
    final int green;
    final int onGreen;
    final int soft;
    final int line;
    final int danger;
    final int onDanger;
    final int warn;

    // Bảng màu riêng cho màn hình cuộc gọi (nền tối dịu đồng bộ tông xanh ngọc Meridian)
    final int callBg;
    final int callSurface;
    final int callSurfaceActive;
    final int callAnswer;
    final int callDanger;
    final int callWarn;

    PhoneAppearance(Context context) {
        this.context = context;
        this.dark = isDark(context);
        this.background = Color.parseColor(dark ? "#101B18" : "#F6FAF8");
        this.surface = Color.parseColor(dark ? "#192620" : "#FFFFFF");
        this.ink = Color.parseColor(dark ? "#E6EEE8" : "#172C25");
        this.secondary = Color.parseColor(dark ? "#B0C2B7" : "#52665D");
        this.green = Color.parseColor(dark ? "#A2D8BA" : "#12684D");
        this.onGreen = Color.parseColor(dark ? "#113A28" : "#FFFFFF");
        this.soft = Color.parseColor(dark ? "#263D30" : "#E3F1E9");
        this.line = Color.parseColor(dark ? "#34483D" : "#DCE7DF");
        this.danger = Color.parseColor(dark ? "#FFB3B6" : "#A92D32");
        this.onDanger = Color.parseColor(dark ? "#4A0B0E" : "#FFFFFF");
        this.warn = Color.parseColor(dark ? "#FFCC80" : "#B25E09");

        this.callBg = Color.parseColor("#101B18");
        this.callSurface = Color.parseColor("#1D2E27");
        this.callSurfaceActive = Color.parseColor("#12684D");
        this.callAnswer = Color.parseColor("#1B7A54");
        this.callDanger = Color.parseColor("#C62828");
        this.callWarn = Color.parseColor("#D86312");
    }

    static boolean isDark(Context c) {
        return (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Gọi trước super.onCreate() để đồng bộ AlertDialog, Switch, EditText theo Sáng/Tối hệ thống. */
    static void applyDayNightTheme(Activity activity) {
        try {
            activity.setTheme(isDark(activity)
                    ? android.R.style.Theme_Material_NoActionBar
                    : android.R.style.Theme_Material_Light_NoActionBar);
        } catch (Throwable ignored) {}
    }

    int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    @SuppressWarnings("deprecation")
    void applyWindowBars(Activity activity, boolean forceDark) {
        try {
            Window w = activity.getWindow();
            if (w == null) return;
            boolean useDark = forceDark || dark;
            int bg = forceDark ? callBg : background;
            w.setStatusBarColor(bg);
            w.setNavigationBarColor(forceDark ? callBg : surface);
            if (Build.VERSION.SDK_INT >= 30) {
                final View decor = w.getDecorView();
                if (decor != null) {
                    final int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    final int appearance = useDark ? 0 : light;
                    decor.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                WindowInsetsController ctrl = decor.getWindowInsetsController();
                                if (ctrl != null) {
                                    ctrl.setSystemBarsAppearance(appearance, light);
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                }
            } else if (Build.VERSION.SDK_INT >= 23) {
                View decor = w.getDecorView();
                int flags = decor.getSystemUiVisibility();
                if (useDark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }

    GradientDrawable pillDrawable(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    GradientDrawable cardDrawable(boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(selected ? soft : surface);
        d.setCornerRadius(dp(14));
        d.setStroke(dp(selected ? 2 : 1), selected ? green : line);
        return d;
    }

    RippleDrawable ripple(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable bg = pillDrawable(fillColor, radiusDp);
        if (strokeColor != 0) bg.setStroke(dp(1), strokeColor);
        return new RippleDrawable(ColorStateList.valueOf((green & 0x00FFFFFF) | 0x26000000), bg, null);
    }

    void styleButton(Button button, boolean primary) {
        button.setTextSize(16);
        button.setTextColor(primary ? onGreen : ink);
        button.setAllCaps(false);
        button.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(16), dp(12), dp(16), dp(12));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(primary ? green : surface, primary ? 0 : line, 16));
    }

    void styleDangerButton(Button button) {
        button.setTextSize(16);
        button.setTextColor(onDanger);
        button.setAllCaps(false);
        button.setTypeface(null, Typeface.BOLD);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(16), dp(12), dp(16), dp(12));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(danger, 0, 16));
    }

    void styleSoftButton(Button button) {
        button.setTextSize(15);
        button.setTextColor(ink);
        button.setAllCaps(false);
        button.setTypeface(null, Typeface.BOLD);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(14), dp(10), dp(14), dp(10));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(soft, line, 14));
    }

    /** Nút thẻ rộng toàn chiều ngang (cho cài đặt, bộ lọc sổ xuống, mục chọn). */
    void styleCardButton(Button button) {
        button.setTextSize(17);
        button.setTextColor(ink);
        button.setAllCaps(false);
        button.setTypeface(null, Typeface.NORMAL);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setMinHeight(dp(54));
        button.setMinimumHeight(dp(54));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(16), dp(12), dp(16), dp(12));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(surface, line, 14));
    }

    /** Phím số bàn phím T9 dạng thẻ bo góc hiện đại. */
    void styleKey(Button button) {
        button.setTextColor(ink);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(surface, line, 16));
    }

    /** Nút lớn trên màn hình cuộc gọi (CallActivity / VoiceDialActivity). */
    void styleCallButton(Button button, int fillColor, int textColor) {
        button.setTextColor(textColor);
        button.setAllCaps(false);
        button.setTypeface(null, Typeface.BOLD);
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        GradientDrawable bg = pillDrawable(fillColor, 20);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null));
    }

    /** Tab dưới cùng dạng viên thuốc chuẩn kho Meridian. */
    void styleTab(Button button, boolean selected) {
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setTextColor(selected ? onGreen : secondary);
        button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(6), dp(10), dp(6), dp(10));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(selected ? green : Color.TRANSPARENT, 0, 14));
    }

    void styleSwitch(Switch s) {
        s.setTextSize(17);
        s.setTextColor(ink);
        s.setMinHeight(dp(54));
        s.setPadding(dp(16), dp(12), dp(16), dp(12));
        s.setBackground(cardDrawable(false));
    }

    void styleEditText(EditText e) {
        e.setTextColor(ink);
        e.setHintTextColor(secondary);
        e.setTextSize(16);
        e.setMinHeight(dp(48));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setBackground(cardDrawable(false));
    }

    void styleHeading(TextView view) {
        view.setTextColor(ink);
        view.setTextSize(24);
        view.setTypeface(null, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    void styleSection(TextView view) {
        view.setTextColor(green);
        view.setTextSize(15);
        view.setTypeface(null, Typeface.BOLD);
        view.setPadding(dp(4), dp(18), dp(4), dp(8));
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    void styleNote(TextView view) {
        view.setTextColor(secondary);
        view.setTextSize(15);
        view.setPadding(dp(6), dp(4), dp(6), dp(10));
    }

    void decorative(View view) {
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setFocusable(false);
    }

    AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(context);
    }
}
