package com.audiobook.blind;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.function.Consumer;

public final class UtilityChrome {
    public static final int BG = 0xfff7faf9, INK = 0xff1b2a2e, ACCENT = 0xff00695c;
    public static final int LAW = 0, DRAFT = 1, LETTER = 2, TCVN = 3, CRIMINAL = 4, FOOTBALL = 5;
    static final int READING = 10;
    static final String EXTRA_KIND = "docbao.utility.kind";
    private static final String CHOICE = "selected_utility_v2";
    static final String TAB = "vn.docbao.tab";
    private static final String PREF = "selected_utility";

    private UtilityChrome() {}

    // Both the dropdown labels and launch targets come from this list.
    private static final class Tool {
        final String name;
        final Class<? extends DocBaoScreen> screen;
        Tool(String name, Class<? extends DocBaoScreen> screen) { this.name = name; this.screen = screen; }
    }
    private static final Tool[] TOOLS = {
            new Tool("Pháp luật: Tất cả văn bản", vn.docphapluat.LawActivity.class),
            new Tool("Pháp luật: Dự thảo", vn.docphapluat.LawActivity.class),
            new Tool("Pháp luật: Công văn", vn.docphapluat.LawActivity.class),
            new Tool("Pháp luật: Tiêu chuẩn Việt Nam (TCVN)", vn.docphapluat.LawActivity.class),
            new Tool("Pháp luật: Trách nhiệm hình sự", vn.docphapluat.LawActivity.class),
            new Tool("Bóng đá: Hôm nay", FootballScoresActivity.class),
            // Follow DigitalFootballData.SCHEDULE, LIVE, RESULTS, TABLE.
            new Tool("Bóng đá: Lịch thi đấu", FootballScoresActivity.class),
            new Tool("Bóng đá: Tỷ số trực tiếp", FootballScoresActivity.class),
            new Tool("Bóng đá: Kết quả", FootballScoresActivity.class),
            new Tool("Bóng đá: Bảng xếp hạng", FootballScoresActivity.class),
            new Tool("Đọc báo", DocBaoActivity.class)
    };

    static int selected(Context activity) {
        android.content.SharedPreferences prefs = activity.getSharedPreferences("docbao", 0);
        int legacy = !prefs.contains(PREF) ? READING : prefs.getInt(PREF, 0) == 1 ? FOOTBALL : LAW;
        int kind = prefs.getInt(CHOICE, legacy);
        return kind >= 0 && kind < TOOLS.length ? kind : legacy;
    }

    public static int requested(DocBaoScreen screen, int fallback) {
        int kind = screen.getIntent().getIntExtra(EXTRA_KIND, selected(screen));
        return kind >= 0 && kind < TOOLS.length && target(kind) == target(fallback) ? kind : fallback;
    }

    // Also reflect an explicit voice command changing the football section. A programmatic
    // change must not trigger a second load or replace this screen.
    static void reflect(Spinner picker, int kind) {
        if (Integer.valueOf(kind).equals(picker.getTag())) return;
        picker.setTag(kind);
        android.content.SharedPreferences.Editor editor = picker.getContext().getSharedPreferences("docbao", 0).edit();
        if (kind != READING) editor.putInt(PREF, kind < FOOTBALL ? 0 : 1);
        editor.putInt(CHOICE, kind).apply();
        picker.setContentDescription("Chọn tiện ích, " + TOOLS[kind].name);
        picker.setSelection(kind, false);
    }

    static Class<? extends DocBaoScreen> target(int kind) { return TOOLS[kind].screen; }

    public static Intent intent(DocBaoScreen activity, int kind) {
        return DocBaoHost.activityIntent(activity, target(kind)).putExtra(EXTRA_KIND, kind);
    }

    public static Spinner picker(DocBaoScreen activity, int selected) {
        DocBaoAppearance app = new DocBaoAppearance(activity);
        String[] names = new String[TOOLS.length];
        for (int i = 0; i < TOOLS.length; i++) names[i] = TOOLS[i].name;
        Spinner picker = new Spinner(activity, Spinner.MODE_DROPDOWN);
        picker.setSaveEnabled(false);
        picker.setFocusableInTouchMode(true);
        picker.setMinimumHeight(app.dp(48));
        picker.setPrompt("Chọn tiện ích");
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, names) {
            @Override public View getView(int position, View old, ViewGroup parent) {
                TextView label = (TextView) super.getView(position, old, parent);
                label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                label.setTextColor(app.ink);
                label.setTextSize(17);
                label.setSingleLine(false);
                return label;
            }
            @Override public View getDropDownView(int position, View old, ViewGroup parent) {
                TextView label = (TextView) super.getDropDownView(position, old, parent);
                label.setSingleLine(false);
                label.setMinimumHeight(app.dp(48));
                label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                return label;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        reflect(picker, selected);
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View child, int pos, long id) {
                if (Integer.valueOf(pos).equals(picker.getTag()) || pos != picker.getSelectedItemPosition() || pos < 0 || pos >= TOOLS.length || !picker.isAttachedToWindow()
                        || activity.isFinishing() || activity.isDestroyed()) return;
                if (activity instanceof DocBaoActivity) {
                    picker.setSelection(READING, false);
                } else picker.setOnItemSelectedListener(null);
                activity.startActivity(intent(activity, pos));
                if (!(activity instanceof DocBaoActivity)) activity.finish();
            }
        });
        return picker;
    }

    public static LinearLayout searchBar(DocBaoScreen screen, EditText input, String hint,
                                          Consumer<String> submit, Runnable speech) {
        LinearLayout row = new LinearLayout(screen);
        row.setPadding(dp(screen,4), 0, dp(screen,4), 0);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setTextSize(15);
        input.setMinimumHeight(dp(screen,48));
        row.addView(input, new LinearLayout.LayoutParams(0,-2,2.4f));
        Runnable run = () -> {
            android.view.inputmethod.InputMethodManager keyboard = screen.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
            submit.accept(input.getText().toString().trim());
        };
        button(row, "Tìm", run, 0.8f).setContentDescription("Tìm bằng văn bản");
        button(row, "Nói", speech, 0.8f).setContentDescription("Tìm bằng giọng nói");
        input.setOnEditorActionListener((field, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            run.run();
            return true;
        });
        return row;
    }

    /** Same title/menu placement as the article reader; no extra spoken toolbar title. */
    public static LinearLayout readerHeader(DocBaoScreen activity, TextView title, Button options) {
        DocBaoAppearance app = new DocBaoAppearance(activity);
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(app.dp(14), app.dp(10), app.dp(10), app.dp(6));
        app.stylePageHeading(title);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        app.styleToolbarButton(options);
        options.setText("Tùy chọn khác");
        options.setSingleLine(false);
        options.setMaxLines(Integer.MAX_VALUE);
        options.setEllipsize(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1.2f);
        lp.setMargins(app.dp(3), app.dp(2), app.dp(3), app.dp(2));
        row.addView(options, lp);
        return row;
    }

    public static LinearLayout readerFooter(DocBaoScreen activity, LinearLayout controls) {
        DocBaoAppearance app = new DocBaoAppearance(activity);
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(app.dp(6), app.dp(6), app.dp(6), app.dp(6));
        footer.setBackgroundColor(app.surface);
        footer.addView(app.divider());
        footer.addView(controls);
        return footer;
    }

    public static void restoreReaderFocus(View target) {
        if (target == null) return;
        target.post(() -> {
            if (!target.isShown() || !target.isEnabled() || !target.isAttachedToWindow()) return;
            if (!target.isInTouchMode()) target.requestFocus();
            android.view.accessibility.AccessibilityManager am = target.getContext()
                    .getSystemService(android.view.accessibility.AccessibilityManager.class);
            if (am != null && am.isTouchExplorationEnabled())
                target.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }

    public static void settings(DocBaoScreen activity) {
        activity.startActivity(DocBaoHost.activityIntent(activity, UtilitySettingsActivity.class));
    }

    public static LinearLayout navigation(DocBaoScreen activity, Spinner picker) {
        DocBaoAppearance app = new DocBaoAppearance(activity);
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(app.surface);
        wrap.addView(app.divider());

        LinearLayout row = new LinearLayout(activity);
        row.setPadding(app.dp(6), app.dp(6), app.dp(6), app.dp(6));
        tabButton(row, app, "Trang chủ", false, () -> go(activity, 0));
        tabButton(row, app, "Điểm tin nhanh", false, () -> go(activity, 1));
        tabButton(row, app, "Tiện ích", true, picker::performClick);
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
