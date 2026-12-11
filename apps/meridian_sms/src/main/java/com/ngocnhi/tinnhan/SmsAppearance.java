package com.ngocnhi.tinnhan;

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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/**
 * Hệ thống giao diện thống nhất theo ngôn ngữ thiết kế Meridian (đồng bộ 100% với Radio & Quản lý tệp):
 * tự động thích ứng Sáng/Tối, bảng màu xanh ngọc Meridian, thẻ bo góc 14-18dp viền mảnh 1dp,
 * vùng chạm tối thiểu 48-52dp và hộp thoại danh sách dạng thẻ thân thiện với trình đọc màn hình.
 */
final class SmsAppearance {
    final Context context;
    final boolean dark;
    final int background, surface, ink, secondary, green, onGreen, soft, line, danger, badgeBg;

    SmsAppearance(Context context) {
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
            w.setNavigationBarColor(background);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            View decor = w.getDecorView();
            if (decor != null) {
                decor.post(new Runnable() {
                    @Override
                    public void run() {
                        WindowInsetsController ctrl = decor.getWindowInsetsController();
                        if (ctrl == null) return;
                        int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                        ctrl.setSystemBarsAppearance(dark ? 0 : mask, mask);
                    }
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

    GradientDrawable shape(int fillColor, int strokeColor, int radiusDp, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0 && strokeDp > 0) {
            d.setStroke(dp(strokeDp), strokeColor);
        }
        return d;
    }

    void button(Button b, boolean primary) {
        b.setTextSize(14);
        b.setTextColor(primary ? onGreen : ink);
        b.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) b.setForceDarkAllowed(false);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(primary ? green : surface, primary ? 0 : line, 14),
                null));
    }

    void dangerButton(Button b) {
        b.setTextSize(15);
        b.setTextColor(danger);
        b.setTypeface(null, Typeface.BOLD);
        b.setAllCaps(false);
        b.setMinHeight(dp(50));
        b.setMinimumHeight(dp(50));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) b.setForceDarkAllowed(false);
        int ripple = (danger & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(soft, danger, 14, 1),
                null));
    }

    void tabButton(Button b, boolean selected) {
        b.setTextSize(15);
        b.setTextColor(selected ? onGreen : ink);
        b.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(52));
        b.setMinimumHeight(dp(52));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(10), dp(10), dp(10));
        b.setBackgroundTintList(null);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 29) b.setForceDarkAllowed(false);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(selected ? green : soft, selected ? 0 : line, 16),
                null));
    }

    void input(EditText e) {
        e.setTextSize(15);
        e.setTextColor(ink);
        e.setHintTextColor(secondary);
        e.setMinHeight(dp(48));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setBackground(shape(surface, line, 14));
        if (Build.VERSION.SDK_INT >= 29) e.setForceDarkAllowed(false);
    }

    void checkBox(CheckBox cb) {
        cb.setTextSize(15);
        cb.setTextColor(ink);
        cb.setMinHeight(dp(48));
        cb.setPadding(dp(8), dp(8), dp(8), dp(8));
    }

    void styleListView(ListView lv, int dividerDp) {
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(dividerDp));
        lv.setClipToPadding(false);
        lv.setPadding(0, dp(4), 0, dp(8));
        lv.setSelector(new ColorDrawable(Color.TRANSPARENT));
    }

    void styleTitle(TextView tv) {
        tv.setTextSize(21);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(ink);
        tv.setPadding(dp(4), dp(6), dp(4), dp(4));
    }

    void styleSubtitle(TextView tv) {
        tv.setTextSize(14);
        tv.setTextColor(secondary);
        tv.setPadding(dp(4), 0, dp(4), dp(8));
    }

    void styleEmpty(TextView tv) {
        tv.setTextSize(15);
        tv.setTextColor(secondary);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(24), dp(16), dp(24));
    }

    void cardRow(TextView tv) {
        tv.setTextSize(16);
        tv.setTextColor(ink);
        tv.setMinHeight(dp(54));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        tv.setBackground(shape(surface, line, 14));
    }

    void styleConversationCard(TextView tv, boolean unread, boolean selected, boolean failed) {
        tv.setTextSize(16);
        tv.setTextColor(ink);
        tv.setTypeface(null, unread ? Typeface.BOLD : Typeface.NORMAL);
        tv.setMinHeight(dp(58));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(16), dp(13), dp(16), dp(13));
        int fill = selected ? soft : (unread ? badgeBg : surface);
        int stroke = failed ? danger : (selected || unread ? green : line);
        int strokeW = (selected || failed) ? 2 : 1;
        tv.setBackground(shape(fill, stroke, 16, strokeW));
    }

    void styleMessageBubble(LinearLayout wrap, TextView tv, boolean incoming, boolean selected, boolean failed, boolean important) {
        int padSide = dp(24);
        if (incoming) {
            wrap.setPadding(0, 0, padSide, 0);
        } else {
            wrap.setPadding(padSide, 0, 0, 0);
        }
        tv.setTextSize(16);
        tv.setTextColor(ink);
        tv.setTypeface(null, Typeface.NORMAL);
        tv.setMinHeight(dp(52));
        tv.setPadding(dp(15), dp(12), dp(15), dp(12));
        int fill = selected ? soft : (incoming ? surface : soft);
        int stroke = failed ? danger : ((selected || important) ? green : line);
        int strokeW = (selected || failed) ? 2 : 1;
        tv.setBackground(shape(fill, stroke, 16, strokeW));
    }

    /** Tạo/cập nhật thẻ Cài đặt & Quản lý: tiêu đề trái + huy hiệu trạng thái phải (gộp 1 nút trợ năng). */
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
            titleTv.setTextSize(16);
            titleTv.setTextColor(ink);
            titleTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            badgeTv = new TextView(context);
            badgeTv.setTextSize(13);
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
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(shape(background, line, 20));
        }
        Button pos = d.getButton(DialogInterface.BUTTON_POSITIVE);
        if (pos != null) {
            pos.setTextColor(green);
            pos.setTypeface(null, Typeface.BOLD);
            pos.setAllCaps(false);
            pos.setTextSize(15);
        }
        Button neg = d.getButton(DialogInterface.BUTTON_NEGATIVE);
        if (neg != null) {
            neg.setTextColor(secondary);
            neg.setAllCaps(false);
            neg.setTextSize(15);
        }
        Button neu = d.getButton(DialogInterface.BUTTON_NEUTRAL);
        if (neu != null) {
            neu.setTextColor(ink);
            neu.setAllCaps(false);
            neu.setTextSize(15);
        }
    }

    /** Hộp thoại danh sách dạng thẻ Meridian (thay cho AlertDialog.setItems mặc định). */
    AlertDialog showCardListDialog(
            Activity host,
            String title,
            String[] items,
            final DialogInterface.OnClickListener onItemClick,
            String negativeText,
            ListView[] outListView) {
        LinearLayout container = dialogContainer();
        ListView lv = new ListView(context);
        styleListView(lv, 8);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) cardRow((TextView) v);
                return v;
            }
        };
        lv.setAdapter(adapter);
        container.addView(lv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = dialogBuilder(host, title).setView(container);
        if (negativeText != null) b.setNegativeButton(negativeText, null);
        final AlertDialog dlg = showStyled(b);
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                dlg.dismiss();
                if (onItemClick != null) onItemClick.onClick(dlg, position);
            }
        });
        if (outListView != null && outListView.length > 0) outListView[0] = lv;
        return dlg;
    }
}
