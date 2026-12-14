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
    public static final int LAW = 0, FOOTBALL = 1;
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
            new Tool("Tra cứu văn bản pháp luật", vn.docphapluat.LawActivity.class),
            new Tool("Bóng đá trực tiếp", FootballScoresActivity.class)
    };

    static int selected(Context activity) {
        int kind = activity.getSharedPreferences("docbao", 0).getInt(PREF, LAW);
        return kind >= 0 && kind < TOOLS.length ? kind : LAW;
    }

    static Class<? extends DocBaoScreen> target(int kind) { return TOOLS[kind].screen; }

    public static Intent intent(DocBaoScreen activity, int kind) {
        return DocBaoHost.activityIntent(activity, target(kind));
    }

    public static Spinner picker(DocBaoScreen activity, int selected) {
        activity.getSharedPreferences("docbao", 0).edit().putInt(PREF, selected).apply();
        DocBaoAppearance app = new DocBaoAppearance(activity);
        String[] names = new String[TOOLS.length];
        for (int i = 0; i < TOOLS.length; i++) names[i] = TOOLS[i].name;
        Spinner picker = new Spinner(activity, Spinner.MODE_DROPDOWN);
        picker.setSaveEnabled(false);
        picker.setFocusableInTouchMode(true);
        picker.setMinimumHeight(app.dp(48));
        picker.setPrompt("Chọn tiện ích");
        picker.setContentDescription("Chọn tiện ích, " + names[selected]);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, names) {
            @Override public View getView(int position, View old, ViewGroup parent) {
                TextView label = (TextView) super.getView(position, old, parent);
                label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                label.setTextColor(app.ink);
                label.setTextSize(17);
                label.setSingleLine(false);
                return label;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        picker.setSelection(selected, false);
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View child, int pos, long id) {
                if (pos == selected || pos < 0 || pos >= TOOLS.length || !picker.isAttachedToWindow()
                        || activity.isFinishing() || activity.isDestroyed()) return;
                picker.setOnItemSelectedListener(null);
                activity.startActivity(intent(activity, pos));
                activity.finish();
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
