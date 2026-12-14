package com.audiobook.blind;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.function.Consumer;

public final class UtilityChrome {
    public static final int BG = 0xfff7faf9, INK = 0xff1b2a2e, ACCENT = 0xff00695c;
    public static final int LAW = 0, FOOTBALL = 1;
    static final String TAB = "vn.docbao.tab";
    private static final String PREF = "selected_utility";

    private UtilityChrome() {}

    static int selected(DocBaoScreen activity) {
        return activity.getSharedPreferences("docbao", 0).getInt(PREF, LAW);
    }

    public static Intent intent(DocBaoScreen activity, int kind) {
        activity.getSharedPreferences("docbao", 0).edit().putInt(PREF, kind).apply();
        return DocBaoHost.activityIntent(activity, kind == LAW ? vn.docphapluat.LawActivity.class : FootballScoresActivity.class);
    }

    public static LinearLayout toolbar(DocBaoScreen activity, int selected, Runnable settings, Runnable search,
                                        String section, Runnable sections) {
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(dp(activity, 6), dp(activity, 5), dp(activity, 6), 0);
        button(row, "Cài đặt", settings, 1f);
        button(row, "Tìm kiếm", search, 1.15f);
        Button utilities = button(row, "Chọn tiện ích", () -> choose(activity, choice -> {
            if (selected == choice) return;
            activity.startActivity(intent(activity, choice));
            if (!(activity instanceof DocBaoActivity)) activity.finish();
        }), 1f);
        if (selected >= 0) utilities.setContentDescription("Chọn tiện ích, đang chọn "
                + (selected == LAW ? "Tra cứu văn bản pháp luật" : "Bóng đá trực tiếp"));
        if (sections != null) {
            Button category = button(row, "Chọn mục", sections, 1f);
            category.setContentDescription("Chọn mục bóng đá" + (section.isEmpty() ? "" : ", đang xem " + section));
        }
        return row;
    }

    public static void choose(DocBaoScreen activity, Consumer<Integer> chosen) {
        new AlertDialog.Builder(activity).setTitle("Chọn tiện ích")
                .setItems(new String[]{"Tra cứu văn bản pháp luật", "Bóng đá trực tiếp"},
                        (dialog, index) -> chosen.accept(index))
                .setNegativeButton("Đóng", null).show();
    }

    public static void settings(DocBaoScreen activity) {
        activity.startActivity(DocBaoHost.activityIntent(activity, UtilitySettingsActivity.class));
    }

    public static LinearLayout navigation(DocBaoScreen activity) {
        LinearLayout row = new LinearLayout(activity);
        row.setBackgroundColor(0xffdfe9e7);
        button(row, "Trang chủ", () -> go(activity, 0), 1f);
        button(row, "Điểm tin nhanh", () -> go(activity, 1), 1f);
        Button utility = button(row, "Tiện ích", () -> {}, 1f);
        utility.setSelected(true);
        utility.setTypeface(Typeface.DEFAULT_BOLD);
        return row;
    }

    private static void go(DocBaoScreen activity, int tab) {
        activity.startActivity(DocBaoHost.activityIntent(activity, DocBaoActivity.class).putExtra(TAB, tab)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    public static void search(DocBaoScreen activity, String hint, String current, Consumer<String> submit, Runnable voice) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setText(current);
        input.setSelectAllOnFocus(true);
        input.setHint(hint);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(activity, 16), dp(activity, 6), dp(activity, 16), 0);
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));
        Button microphone = new Button(activity);
        microphone.setAllCaps(false);
        microphone.setText("Tìm bằng giọng nói");
        microphone.setMinHeight(dp(activity, 50));
        form.addView(microphone, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Tìm kiếm").setView(form)
                .setPositiveButton("Tìm bằng văn bản", (d, index) -> submit.accept(input.getText().toString()))
                .setNegativeButton("Hủy", null).create();
        microphone.setOnClickListener(view -> { dialog.dismiss(); voice.run(); });
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            dialog.dismiss();
            submit.accept(input.getText().toString());
            return true;
        });
        dialog.show();
    }

    public static Button button(LinearLayout row, String title, Runnable action, float weight) {
        Context activity = row.getContext();
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextSize(13);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(activity, 50));
        button.setPadding(dp(activity, 3), dp(activity, 4), dp(activity, 3), dp(activity, 4));
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{0xff62777b, ACCENT}));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xffe5f2ef);
        background.setCornerRadius(dp(activity, 10));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0xffbadbd5), background, null));
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(dp(activity, 2), dp(activity, 2), dp(activity, 2), dp(activity, 2));
        row.addView(button, lp);
        return button;
    }

    static int dp(Context a, int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }
}
