package com.audiobook.blind;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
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
        DocBaoAppearance app = new DocBaoAppearance(activity);
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(app.dp(6), app.dp(6), app.dp(6), app.dp(4));
        button(row, app, "Tìm kiếm", search, 1.15f);
        Button utilities = button(row, app, "Chọn tiện ích", () -> choose(activity, choice -> {
            if (selected == choice) return;
            activity.startActivity(intent(activity, choice));
            if (!(activity instanceof DocBaoActivity)) activity.finish();
        }), 1f);
        if (selected >= 0) utilities.setContentDescription("Chọn tiện ích, đang chọn "
                + (selected == LAW ? "Tra cứu văn bản pháp luật" : "Bóng đá trực tiếp"));
        if (sections != null) {
            Button category = button(row, app, "Chọn mục", sections, 1f);
            category.setContentDescription("Chọn mục bóng đá" + (section.isEmpty() ? "" : ", đang xem " + section));
        }
        return row;
    }

    public static void choose(DocBaoScreen activity, Consumer<Integer> chosen) {
        AlertDialog d = new AlertDialog.Builder(activity).setTitle("Chọn tiện ích")
                .setItems(new String[]{"Tra cứu văn bản pháp luật", "Bóng đá trực tiếp"},
                        (dialog, index) -> chosen.accept(index))
                .setNegativeButton("Đóng", null).create();
        d.show();
        new DocBaoAppearance(activity).styleDialog(d);
    }

    public static void settings(DocBaoScreen activity) {
        activity.startActivity(DocBaoHost.activityIntent(activity, UtilitySettingsActivity.class));
    }

    public static LinearLayout navigation(DocBaoScreen activity) {
        DocBaoAppearance app = new DocBaoAppearance(activity);
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(app.surface);
        wrap.addView(app.divider());

        LinearLayout row = new LinearLayout(activity);
        row.setPadding(app.dp(6), app.dp(6), app.dp(6), app.dp(6));
        tabButton(row, app, "Trang chủ", false, () -> go(activity, 0));
        tabButton(row, app, "Điểm tin nhanh", false, () -> go(activity, 1));
        tabButton(row, app, "Tiện ích", true, () -> go(activity, 2));
        tabButton(row, app, "Cài đặt", false, () -> {
            if (activity instanceof DocBaoActivity) go(activity, 3);
            else settings(activity);
        });
        wrap.addView(row);
        return wrap;
    }

    private static Button tabButton(LinearLayout row, DocBaoAppearance app, String title, boolean selected, Runnable action) {
        Button button = new Button(app.context);
        app.styleTab(button, title, selected);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(app.dp(3), 0, app.dp(3), 0);
        row.addView(button, lp);
        return button;
    }

    private static void go(DocBaoScreen activity, int tab) {
        activity.startActivity(DocBaoHost.activityIntent(activity, DocBaoActivity.class).putExtra(TAB, tab)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        // A shortcut may have opened the utility without a previous main screen.
        if (!(activity instanceof DocBaoActivity)) activity.finish();
    }

    public static void search(DocBaoScreen activity, String hint, String current, Consumer<String> submit, Runnable voice) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setText(current);
        input.setSelectAllOnFocus(true);
        input.setId(android.view.View.generateViewId());
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(activity, 16), dp(activity, 6), dp(activity, 16), 0);
        android.widget.TextView label = new android.widget.TextView(activity);
        label.setText(hint);
        label.setLabelFor(input.getId());
        form.addView(label);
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
        input.requestFocus();
        new DocBaoAppearance(activity).styleDialog(dialog);
    }

    public static Button button(LinearLayout row, String title, Runnable action, float weight) {
        return button(row, new DocBaoAppearance(row.getContext()), title, action, weight);
    }

    private static Button button(LinearLayout row, DocBaoAppearance app, String title, Runnable action, float weight) {
        Button button = new Button(app.context);
        button.setText(title);
        app.styleToolbarButton(button);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(app.dp(3), app.dp(2), app.dp(3), app.dp(2));
        row.addView(button, lp);
        return button;
    }

    static int dp(Context a, int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }
}
