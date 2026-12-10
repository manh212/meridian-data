package com.apk.radio;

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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.List;

/**
 * Hệ thống giao diện thống nhất theo ngôn ngữ thiết kế Meridian (đồng bộ với Meridian Recorder & Quản lý tệp):
 * tự động thích ứng Sáng/Tối, bo góc mềm, độ tương phản cao, hộp thoại & danh sách dạng thẻ hiện đại
 * và vùng chạm tối thiểu 48-54dp thân thiện với trình đọc màn hình.
 */
final class RadioAppearance {
    final Context context;
    final boolean dark;
    final int background, surface, ink, secondary, green, onGreen, soft, line, danger;

    RadioAppearance(Context context) {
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
    }

    int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable shape(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) {
            d.setStroke(dp(1), strokeColor);
        }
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
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setBackgroundTintList(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(primary ? green : surface, primary ? 0 : line, 16),
                null));
    }

    void pillButton(Button b, boolean active) {
        b.setTextSize(14);
        b.setTextColor(active ? onGreen : ink);
        b.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(46));
        b.setMinimumHeight(dp(46));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        b.setBackgroundTintList(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(active ? green : soft, active ? 0 : line, 14),
                null));
    }

    void tabButton(Button b, boolean selected) {
        b.setTextSize(15);
        b.setTextColor(selected ? onGreen : ink);
        b.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setMinHeight(dp(52));
        b.setMinimumHeight(dp(52));
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setBackgroundTintList(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(selected ? green : soft, selected ? 0 : line, 16),
                null));
    }

    void nowPlayingBar(Button b, boolean recording) {
        b.setTextSize(15);
        b.setTextColor(recording ? danger : ink);
        b.setTypeface(null, Typeface.BOLD);
        b.setAllCaps(false);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setMinHeight(dp(52));
        b.setMinimumHeight(dp(52));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setBackgroundTintList(null);
        int ripple = (green & 0x00FFFFFF) | 0x26000000;
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ripple),
                shape(soft, recording ? danger : green, 16),
                null));
    }

    void input(EditText e) {
        e.setTextSize(15);
        e.setTextColor(ink);
        e.setHintTextColor(secondary);
        e.setMinHeight(dp(48));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setBackground(shape(surface, line, 14));
    }

    void checkBox(CheckBox cb) {
        cb.setTextSize(15);
        cb.setTextColor(ink);
        cb.setMinHeight(dp(48));
        cb.setPadding(dp(8), dp(8), dp(8), dp(8));
    }

    void spinner(Spinner s) {
        s.setMinimumHeight(dp(48));
        s.setPadding(dp(8), dp(4), dp(8), dp(4));
        s.setBackground(shape(surface, line, 14));
    }

    void cardRow(TextView tv) {
        tv.setTextSize(16);
        tv.setTextColor(ink);
        tv.setMinHeight(dp(54));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        tv.setBackground(shape(surface, line, 14));
    }

    LinearLayout dialogContainer() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(background);
        box.setPadding(dp(16), dp(14), dp(16), dp(10));
        return box;
    }

    LinearLayout surfaceCard() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(surface, line, 16));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        return card;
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

    TextView sectionLabel(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(secondary);
        tv.setPadding(dp(2), dp(6), dp(2), dp(6));
        return tv;
    }

    TextView bodyText(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextColor(ink);
        tv.setPadding(dp(2), dp(4), dp(2), dp(8));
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

    /** Hộp thoại danh sách dạng thẻ Meridian (thay cho AlertDialog.setItems mặc định cũ kỹ). */
    AlertDialog showCardListDialog(
            Activity host,
            String title,
            String[] items,
            DialogInterface.OnClickListener onItemClick,
            String neutralText,
            DialogInterface.OnClickListener onNeutral,
            String negativeText) {
        LinearLayout container = dialogContainer();
        ListView lv = new ListView(context);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(8));
        lv.setClipToPadding(false);
        lv.setPadding(0, dp(4), 0, dp(4));
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) cardRow((TextView) v);
                return v;
            }
        };
        lv.setAdapter(adapter);
        int maxH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.58f);
        container.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = dialogBuilder(host, title).setView(container);
        if (neutralText != null && onNeutral != null) {
            b.setNeutralButton(neutralText, onNeutral);
        }
        if (negativeText != null) {
            b.setNegativeButton(negativeText, null);
        }
        final AlertDialog d = b.create();
        lv.setOnItemClickListener((parent, view, position, id) -> {
            d.dismiss();
            if (onItemClick != null) onItemClick.onClick(d, position);
        });
        d.show();
        styleDialog(d);
        if (items.length > 7 && lv.getLayoutParams() != null) {
            lv.getLayoutParams().height = maxH;
            lv.requestLayout();
        }
        return d;
    }

    View divider() {
        View v = new View(context);
        v.setBackgroundColor(line);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setFocusable(false);
        return v;
    }
}
