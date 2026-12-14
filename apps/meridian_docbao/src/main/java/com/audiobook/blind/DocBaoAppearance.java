package com.audiobook.blind;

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
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Hệ thống giao diện thống nhất của Đọc Báo Meridian, đồng bộ với Meridian Phone,
 * Meridian SMS và Quản lý tệp Meridian:
 * - Tự động Sáng / Tối theo hệ thống.
 * - Thẻ bo góc 14-18dp, viền mảnh 1dp, hiệu ứng chạm RippleDrawable, nút chạm tối thiểu 48-54dp.
 * - Các thành phần trang trí gắn IMPORTANT_FOR_ACCESSIBILITY_NO để trình đọc màn hình không đọc thừa.
 */
public final class DocBaoAppearance {

    final Context context;
    final boolean dark;
    public final int background;
    public final int surface;
    public final int ink;
    public final int secondary;
    public final int green;
    final int onGreen;
    final int soft;
    public final int line;
    final int danger;
    final int badgeBg;
    final int translated;

    public DocBaoAppearance(Context context) {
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
        this.badgeBg = Color.parseColor(dark ? "#22342B" : "#EAF4EE");
        this.translated = Color.parseColor(dark ? "#8AB4F8" : "#0B4A8F");
    }

    static boolean isDark(Context c) {
        return (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    @SuppressWarnings("deprecation")
    public void applyWindowBars(Activity activity) {
        if (activity == null) return;
        try {
            Window w = activity.getWindow();
            if (w == null) return;
            w.setStatusBarColor(background);
            w.setNavigationBarColor(surface);
            if (Build.VERSION.SDK_INT >= 30) {
                final View decor = w.getDecorView();
                if (decor != null) {
                    final int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    final int appearance = dark ? 0 : light;
                    decor.post(() -> {
                        try {
                            WindowInsetsController ctrl = decor.getWindowInsetsController();
                            if (ctrl != null) ctrl.setSystemBarsAppearance(appearance, light);
                        } catch (Throwable ignored) {}
                    });
                }
            } else if (Build.VERSION.SDK_INT >= 23) {
                View decor = w.getDecorView();
                int flags = decor.getSystemUiVisibility();
                if (dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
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

    void styleTab(Button button, String label, boolean selected) {
        button.setText(label);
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
        button.setSelected(selected);
        button.setContentDescription(label + (selected ? ", đang chọn" : ""));
    }

    void styleToolbarButton(Button button) {
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTypeface(null, Typeface.BOLD);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(6), dp(6), dp(6), dp(6));
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{secondary, green}));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        button.setBackground(ripple(soft, line, 12));
    }

    void styleCardButton(Button button) {
        button.setTextSize(16);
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

    void stylePrimaryButton(Button button) {
        button.setTextSize(15);
        button.setTextColor(onGreen);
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
        button.setBackground(ripple(green, 0, 14));
    }

    void styleSwitch(Switch s) {
        s.setTextSize(16);
        s.setTextColor(ink);
        s.setMinHeight(dp(54));
        s.setPadding(dp(16), dp(12), dp(16), dp(12));
        s.setBackground(cardDrawable(false));
    }

    void styleSectionTitle(TextView tv) {
        tv.setTextColor(green);
        tv.setTextSize(14);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(4), dp(16), dp(4), dp(6));
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    }

    void stylePageHeading(TextView tv) {
        tv.setTextColor(ink);
        tv.setTextSize(21);
        tv.setTypeface(null, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    }

    View divider() {
        View d = new View(context);
        d.setBackgroundColor(line);
        d.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        decorative(d);
        return d;
    }

    void decorative(View v) {
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setFocusable(false);
    }

    void styleDialog(AlertDialog d) {
        if (d == null) return;
        try {
            if (d.getWindow() != null) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(surface);
                bg.setCornerRadius(dp(18));
                bg.setStroke(dp(1), line);
                d.getWindow().setBackgroundDrawable(bg);
            }
            int titleId = context.getResources().getIdentifier("alertTitle", "id", "android");
            if (titleId != 0) {
                View tv = d.findViewById(titleId);
                if (tv instanceof TextView) ((TextView) tv).setTextColor(ink);
            }
            View msg = d.findViewById(android.R.id.message);
            if (msg instanceof TextView) ((TextView) msg).setTextColor(ink);
            android.widget.ListView lv = d.getListView();
            if (lv != null) {
                lv.setDivider(new android.graphics.drawable.ColorDrawable(line));
                lv.setDividerHeight(Math.max(1, dp(1)));
            }
            Button pos = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (pos != null) pos.setTextColor(green);
            Button neg = d.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (neg != null) neg.setTextColor(secondary);
            Button neu = d.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) neu.setTextColor(green);
        } catch (Throwable ignored) {}
    }
}
