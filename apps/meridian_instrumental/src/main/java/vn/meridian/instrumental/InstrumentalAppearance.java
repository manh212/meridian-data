package vn.meridian.instrumental;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/**
 * Hệ thống giao diện thống nhất theo ngôn ngữ thiết kế Meridian
 * (đồng bộ với Meridian Music, Recorder, Radio, SMS, Đọc Báo & Quản lý tệp):
 * - Tự động thích ứng Sáng/Tối theo hệ thống với bảng màu xanh ngọc Meridian.
 * - Thẻ bo góc 14-18dp, viền mảnh 1dp, hiệu ứng chạm RippleDrawable, vùng chạm tối thiểu 48-54dp.
 * - Hộp thoại danh sách dạng thẻ, thẻ Cài đặt có huy hiệu trạng thái gộp 1 tiêu điểm duy nhất.
 */
final class InstrumentalAppearance {
    final Context context;
    final boolean dark;
    final int background, surface, ink, secondary, green, onGreen, soft, line, danger, badgeBg;

    InstrumentalAppearance(Context context) {
        this.context = context;
        this.dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = Color.parseColor(dark ? "#101B18" : "#F6FAF8");
        surface = Color.parseColor(dark ? "#192620" : "#FFFFFF");
        ink = Color.parseColor(dark ? "#E6EEE8" : "#172C25");
        secondary = Color.parseColor(dark ? "#B0C2B7" : "#52665D");
        green = Color.parseColor(dark ? "#A2D8BA" : "#12684D");
        onGreen = Color.parseColor(dark ? "#113A28" : "#FFFFFF");
        soft = Color.parseColor(dark ? "#263D30" : "#E3F1E9");
        line = Color.parseColor(dark ? "#34483D" : "#DCE7DF");
        danger = Color.parseColor(dark ? "#FFB3B6" : "#A92D32");
        badgeBg = Color.parseColor(dark ? "#22342B" : "#EAF4EE");
    }

    int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    @SuppressWarnings("deprecation")
    void applyWindow(Activity host) {
        if (host == null) return;
        Window w = host.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(background));
        if (Build.VERSION.SDK_INT >= 21) {
            w.setStatusBarColor(background);
            w.setNavigationBarColor(surface);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            final View decor = w.getDecorView();
            if (decor != null) {
                decor.post(() -> {
                    try {
                        WindowInsetsController ctrl = decor.getWindowInsetsController();
                        if (ctrl == null) return;
                        int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                        ctrl.setSystemBarsAppearance(dark ? 0 : mask, mask);
                    } catch (Throwable ignored) {}
                });
            }
        } else if (Build.VERSION.SDK_INT >= 23 && w.getDecorView() != null) {
            int flags = w.getDecorView().getSystemUiVisibility();
            if (!dark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    GradientDrawable shape(int fillColor, int strokeColor, int radiusDp) {
        return shape(fillColor, strokeColor, radiusDp, 1);
    }

    GradientDrawable shape(int fillColor, int strokeColor, int radiusDp, int strokeWidthDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(dp(strokeWidthDp), strokeColor);
        return d;
    }

    void button(Button b, boolean primary) {
        b.setTextSize(15);
        b.setTextColor(primary ? onGreen : ink);
        b.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(50));
        b.setMinimumHeight(dp(50));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(primary ? green : surface, primary ? 0 : line, 16),
                null));
    }

    void controlButton(Button b, boolean primary) {
        b.setTextSize(14);
        b.setTextColor(primary ? onGreen : ink);
        b.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        b.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(primary ? green : soft, primary ? 0 : line, 14),
                null));
    }

    void tabButton(Button b, boolean selected) {
        b.setTextSize(14);
        b.setTextColor(selected ? onGreen : secondary);
        b.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        b.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(selected ? green : surface, selected ? 0 : line, 14),
                null));
    }

    void input(EditText e) {
        e.setTextSize(16);
        e.setTextColor(ink);
        e.setHintTextColor(secondary);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setBackground(shape(surface, line, 14));
    }

    void styleTitle(TextView tv) {
        tv.setTextSize(20);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(ink);
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    }

    void styleInfo(TextView tv) {
        tv.setTextSize(14);
        tv.setTextColor(secondary);
    }

    void styleSectionTitle(TextView tv) {
        tv.setTextSize(16);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(green);
        tv.setPadding(dp(4), dp(10), dp(4), dp(6));
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
    }

    LinearLayout surfaceCard() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(surface, line, 16));
        card.setPadding(dp(10), dp(8), dp(10), dp(8));
        return card;
    }

    void cardRow(TextView tv, boolean active, boolean selected) {
        tv.setTextSize(15);
        tv.setTextColor(ink);
        tv.setTypeface(null, (active || selected) ? Typeface.BOLD : Typeface.NORMAL);
        tv.setMinHeight(dp(52));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(14), dp(11), dp(14), dp(11));
        int fill = selected ? soft : (active ? badgeBg : surface);
        int stroke = (active || selected) ? green : line;
        int strokeW = (active || selected) ? 2 : 1;
        tv.setBackground(shape(fill, stroke, 15, strokeW));
    }

    LinearLayout settingsCard(View convertView, String fullLabel) {
        LinearLayout card;
        TextView titleTv, badgeTv;
        if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
            card = (LinearLayout) convertView;
            TextView[] parts = (TextView[]) convertView.getTag();
            titleTv = parts[0];
            badgeTv = parts[1];
        } else {
            card = new LinearLayout(context);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setMinimumHeight(dp(56));
            card.setPadding(dp(16), dp(12), dp(14), dp(12));
            card.setBackground(shape(surface, line, 16));

            titleTv = new TextView(context);
            titleTv.setTextSize(15);
            titleTv.setTextColor(ink);
            titleTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            badgeTv = new TextView(context);
            badgeTv.setTextSize(13);
            badgeTv.setMaxWidth((int) (context.getResources().getDisplayMetrics().widthPixels * 0.44f));
            badgeTv.setTypeface(null, Typeface.BOLD);
            badgeTv.setPadding(dp(10), dp(5), dp(10), dp(5));
            badgeTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(10);
            card.addView(badgeTv, blp);

            card.setTag(new TextView[]{titleTv, badgeTv});
        }
        card.setContentDescription(fullLabel);
        titleTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        badgeTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int colon = fullLabel.indexOf(": ");
        if (colon > 0 && colon + 2 < fullLabel.length()) {
            String left = fullLabel.substring(0, colon);
            String right = fullLabel.substring(colon + 2).trim();
            titleTv.setText(left);
            badgeTv.setVisibility(View.VISIBLE);
            if ("bật".equalsIgnoreCase(right)) {
                badgeTv.setText("Bật");
                badgeTv.setTextColor(onGreen);
                badgeTv.setBackground(shape(green, 0, 12));
            } else if ("tắt".equalsIgnoreCase(right)) {
                badgeTv.setText("Tắt");
                badgeTv.setTextColor(secondary);
                badgeTv.setBackground(shape(soft, line, 12));
            } else {
                badgeTv.setText(right);
                badgeTv.setTextColor(green);
                badgeTv.setBackground(shape(badgeBg, line, 12));
            }
        } else {
            titleTv.setText(fullLabel);
            badgeTv.setVisibility(View.GONE);
        }
        return card;
    }

    View divider() {
        View v = new View(context);
        v.setBackgroundColor(line);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setFocusable(false);
        return v;
    }

    LinearLayout dialogContainer() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(background);
        box.setPadding(dp(16), dp(14), dp(16), dp(10));
        return box;
    }

    TextView dialogTitleView(String title) {
        TextView tv = new TextView(context);
        tv.setText(title);
        tv.setTextSize(18);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(ink);
        tv.setBackgroundColor(background);
        tv.setPadding(dp(20), dp(18), dp(20), dp(10));
        if (Build.VERSION.SDK_INT >= 28) tv.setAccessibilityHeading(true);
        return tv;
    }

    AlertDialog.Builder dialogBuilder(Activity host, String title) {
        AlertDialog.Builder b = new AlertDialog.Builder(host);
        if (title != null && !title.isEmpty()) {
            b.setCustomTitle(dialogTitleView(title));
        }
        return b;
    }

    AlertDialog showStyled(AlertDialog.Builder builder) {
        AlertDialog d = builder.create();
        d.show();
        styleDialog(d);
        return d;
    }

    void styleDialog(AlertDialog d) {
        if (d == null) return;
        Window w = d.getWindow();
        if (w != null) w.setBackgroundDrawable(shape(background, line, 20));
        int[] ids = {DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_NEUTRAL};
        for (int id : ids) {
            Button b = d.getButton(id);
            if (b != null) {
                b.setAllCaps(false);
                b.setTextSize(15);
                b.setTypeface(null, id == DialogInterface.BUTTON_POSITIVE ? Typeface.BOLD : Typeface.NORMAL);
                b.setTextColor(id == DialogInterface.BUTTON_POSITIVE ? green : secondary);
            }
        }
    }

    AlertDialog showCardListDialog(Activity host, String title, final String[] items,
                                   final DialogInterface.OnClickListener onPick) {
        return showCardListDialog(host, title, items, onPick, null, null);
    }

    AlertDialog showCardListDialog(Activity host, String title, final String[] items,
                                   final DialogInterface.OnClickListener onPick,
                                   String negLabel, DialogInterface.OnClickListener onNeg) {
        LinearLayout box = dialogContainer();
        ListView lv = new ListView(host);
        lv.setBackgroundColor(background);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(8));
        lv.setSelector(android.R.color.transparent);
        lv.setAdapter(new ArrayAdapter<String>(host, 0, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = convertView instanceof TextView ? (TextView) convertView : new TextView(host);
                String text = getItem(position);
                tv.setText(text);
                boolean active = text != null && (text.startsWith("★ ") || text.startsWith("▶ "));
                cardRow(tv, active, false);
                return tv;
            }
        });
        box.addView(lv);
        AlertDialog.Builder b = dialogBuilder(host, title).setView(box);
        if (negLabel != null) b.setNegativeButton(negLabel, onNeg);
        else b.setNegativeButton("Đóng", null);
        final AlertDialog d = showStyled(b);
        lv.setOnItemClickListener((parent, view, position, id) -> {
            d.dismiss();
            if (onPick != null) onPick.onClick(d, position);
        });
        return d;
    }
}
