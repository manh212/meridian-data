package com.lephuong.filemanager;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.app.AlertDialog;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Ngôn ngữ thiết kế thống nhất với Meridian (Cài đặt Meridian & Meridian Recorder):
 * - Tự động Sáng / Tối theo hệ thống.
 * - Thẻ bo góc 14-18dp, viền mảnh 1dp, khoảng đệm thoáng, nút chạm tối thiểu 48-52dp.
 * - Các thành phần trang trí (nhãn MERIDIAN, huy hiệu loại tệp) gắn IMPORTANT_FOR_ACCESSIBILITY_NO
 *   để trình đọc màn hình không đọc thừa.
 */
final class FmAppearance {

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
    final int badgeBg;

    FmAppearance(Context context) {
        this.context = context;
        this.dark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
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
    }

    int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable cardDrawable(boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(selected ? soft : surface);
        d.setCornerRadius(dp(14));
        d.setStroke(dp(selected ? 2 : 1), selected ? green : line);
        return d;
    }

    GradientDrawable pillDrawable(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    void styleButton(Button button, boolean primary) {
        button.setTextSize(14);
        button.setTextColor(primary ? onGreen : ink);
        button.setAllCaps(false);
        button.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        button.setMinHeight(dp(44));
        button.setMinimumHeight(dp(44));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        GradientDrawable bg = pillDrawable(primary ? green : surface, 14);
        if (!primary) bg.setStroke(dp(1), line);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf((green & 0x00FFFFFF) | 0x22000000), bg, null));
    }

    void styleChip(Button button, boolean active) {
        button.setTextSize(13);
        button.setTextColor(active ? onGreen : ink);
        button.setAllCaps(false);
        button.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        button.setMinHeight(dp(36));
        button.setMinimumHeight(dp(36));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(12), dp(6), dp(12), dp(6));
        button.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) button.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) button.setForceDarkAllowed(false);
        GradientDrawable bg = pillDrawable(active ? green : surface, 18);
        if (!active) bg.setStroke(dp(1), line);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf((green & 0x00FFFFFF) | 0x22000000), bg, null));
    }


    void styleTab(TextView tv, boolean selected) {
        tv.setTextSize(13);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(selected ? onGreen : ink);
        tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        tv.setMinHeight(dp(44));
        tv.setPadding(dp(6), dp(10), dp(6), dp(10));
        if (Build.VERSION.SDK_INT >= 29) tv.setForceDarkAllowed(false);
        GradientDrawable bg = pillDrawable(selected ? green : Color.TRANSPARENT, 14);
        tv.setBackground(new RippleDrawable(
                ColorStateList.valueOf((green & 0x00FFFFFF) | 0x22000000), bg, null));
    }

    void styleSectionTitle(TextView tv) {
        tv.setTextColor(green);
        tv.setTextSize(13);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(4), dp(14), dp(4), dp(6));
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    }

    void stylePageHeading(TextView tv) {
        tv.setTextColor(ink);
        tv.setTextSize(21);
        tv.setTypeface(null, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    }

    LinearLayout makeActionCard(String title, String subtitle, boolean highlight, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setClickable(true);
        card.setFocusable(true);
        GradientDrawable bg = cardDrawable(highlight);
        card.setBackground(new RippleDrawable(
                ColorStateList.valueOf((green & 0x00FFFFFF) | 0x22000000), bg, null));

        TextView t = new TextView(context);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(highlight ? green : ink);
        card.addView(t);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(context);
            sub.setText(subtitle);
            sub.setTextSize(13);
            sub.setTextColor(secondary);
            sub.setPadding(0, dp(3), 0, 0);
            card.addView(sub);
        }

        card.setContentDescription(subtitle == null || subtitle.isEmpty() ? title : title + ", " + subtitle);
        card.setTag(title);
        card.setOnClickListener(v -> {
            if (context instanceof FileActivity) ((FileActivity) context).rememberCard(v);
            if (onClick != null) onClick.onClick(v);
        });
        return card;
    }

    TextView makeDecorativeBadge(String label) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(11);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(green);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillDrawable(badgeBg, 10));
        tv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tv.setFocusable(false);
        return tv;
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
            Button pos = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (pos != null) pos.setTextColor(green);
            Button neg = d.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (neg != null) neg.setTextColor(secondary);
            Button neu = d.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) neu.setTextColor(green);
        } catch (Throwable ignored) {
        }
    }
}
