package com.ngocnhi.meridianmusic;

import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Small, state-driven settings pages. Parents stay on the dialog stack until Back. */
final class MmOptionSheet {
    interface Page { void build(MmOptionSheet sheet); }
    interface Pick { void apply(int index); }

    private static final int ACTION = 0, SWITCH = 1, CHOICE = 2;

    private static final class Row {
        final String key, label;
        final int type;
        final boolean checked;
        final Runnable run;

        Row(String key, String label, int type, boolean checked, Runnable run) {
            this.key = key;
            this.label = label;
            this.type = type;
            this.checked = checked;
            this.run = run;
        }
    }

    private final MusicActivity a;
    private final MmOptionSheet parent;
    private final Page builder;
    private final List<Row> rows = new ArrayList<>();
    private final ListView list;
    private final String title;
    private AlertDialog dialog;
    private String anchor;
    private int position, generation;
    private String track;
    private boolean busy;
    private boolean trackBound;

    static void open(MusicActivity a, String title, Page page) {
        new MmOptionSheet(a, null, title, page).show();
    }

    private MmOptionSheet(MusicActivity a, MmOptionSheet parent, String title, Page page) {
        this.a = a;
        this.parent = parent;
        this.title = title;
        this.builder = page;
        list = new ListView(a.host);
    }

    void action(String key, String label, Runnable run) {
        rows.add(new Row(key, label, ACTION, false, run));
    }

    void toggle(String label, boolean checked, Runnable run) {
        toggle(label, label, checked, run);
    }

    void toggle(String key, String label, boolean checked, Runnable run) {
        rows.add(new Row(key, label, SWITCH, checked, run));
    }

    void radio(String label, boolean checked, Runnable run) {
        rows.add(new Row(label, label, CHOICE, checked, run));
    }

    void child(String label, String value, Page page) {
        child(label, value, null, page);
    }

    void child(String label, String value, Runnable enter, Page page) {
        action(label, value.isEmpty() ? label : label + ": " + value, () -> {
            if (enter != null) enter.run();
            new MmOptionSheet(a, this, label, page).show();
        });
    }

    void note(String text) {
        rows.add(new Row(text, text, ACTION, false, null));
    }

    void custom(String label, String value, boolean selected, Page page) {
        radio(value.isEmpty() ? label : label + ": " + value, selected,
                () -> new MmOptionSheet(a, this, label, page).show());
    }

    void choice(String label, String[] names, int selected, Pick pick) {
        child(label, names[selected], sub -> {
            for (int i = 0; i < names.length; i++) {
                final int k = i;
                sub.radio(names[i], k == selected, () -> {
                    if (k != selected) pick.apply(k);
                    sub.close();
                });
            }
        });
    }

    // Keep the current value in the list even for imported or non-grid presets.
    void range(String label, int value, int min, int max, int step, String unit, Pick pick) {
        child(label, value + unit, sub -> {
            sub.trackBound = true;
            for (int i = min; i <= max; i++) {
                if (i != value && i != max && (i - min) % step != 0) continue;
                final int k = i;
                sub.radio(k + unit, k == value, () -> {
                    if (value != k) pick.apply(k);
                    sub.close();
                });
            }
        });
    }

    void close() {
        if (dialog != null) dialog.dismiss();
    }

    void dispose() {
        a.optionSheet = null;
        for (MmOptionSheet p = this; p != null; p = p.parent) {
            if (p.dialog != null) p.dialog.dismiss();
        }
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        public boolean areAllItemsEnabled() { return false; }
        public boolean isEnabled(int i) { return rows.get(i).run != null; }
        public int getViewTypeCount() { return 3; }
        public int getItemViewType(int i) { return rows.get(i).type; }
        public View getView(int i, View previous, ViewGroup parentView) {
            Row row = rows.get(i);
            TextView v;
            if (row.type == SWITCH) {
                Switch sw = previous instanceof Switch ? (Switch) previous : new Switch(a.host);
                sw.setChecked(row.checked);
                v = sw;
            } else if (row.type == CHOICE) {
                RadioButton radio = previous instanceof RadioButton ? (RadioButton) previous : new RadioButton(a.host);
                radio.setChecked(row.checked);
                v = radio;
            } else {
                v = previous instanceof TextView ? (TextView) previous : new TextView(a.host);
            }
            v.setText(row.label);
            a.ui.cardRow(v, row.checked, false);
            v.setMinimumHeight(a.dp(52));
            // One accessible target per row; activation belongs to the ListView.
            v.setClickable(false);
            v.setLongClickable(false);
            v.setFocusable(false);
            return v;
        }
    };

    private void show() {
        if (a.isFinishing() || a.isDestroyed()) return;
        build();
        if (rows.isEmpty()) return;
        LinearLayout container = a.ui.dialogContainer();
        a.ui.styleListView(list, 8);
        list.setAdapter(adapter);
        container.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listHeight()));
        dialog = a.ui.showStyled(a.ui.dialogBuilder(a.host, title).setView(container)
                .setNegativeButton(parent == null ? "Đóng" : "Quay lại", null));
        a.optionSheet = this;
        dialog.setOnDismissListener(d -> {
            if (a.optionSheet != this) return;
            a.optionSheet = parent;
            if (a.isFinishing() || a.isDestroyed()) return;
            if (parent != null) parent.refresh(true);
            else a.childClosed();
        });
        list.setOnItemClickListener((lv, view, i, id) -> {
            if (i < 0 || i >= rows.size() || a.optionSheet != this) return;
            Row row = rows.get(i);
            if (row.run == null) return;
            anchor = row.key;
            position = i;
            a.safely(row.run);
            if (a.optionSheet == this && dialog.isShowing()) refresh(true);
        });
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).type == CHOICE && rows.get(i).checked) {
                focus(i);
                break;
            }
        }
    }

    private void build() {
        MusicService service = MusicService.inst;
        track = service == null ? null : service.current();
        busy = MmStemSeparator.isBusy();
        rows.clear();
        builder.build(this);
    }

    private int listHeight() {
        return rows.size() > 6 ? (int) (a.getResources().getDisplayMetrics().heightPixels * 0.58f)
                : ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    void refreshIfNeeded() {
        MusicService s = MusicService.inst;
        if (s != null && (!java.util.Objects.equals(track, s.current()) || busy != MmStemSeparator.isBusy()))
            refresh(false);
    }

    void refresh(boolean restoreFocus) {
        if (a.optionSheet != this || dialog == null || !dialog.isShowing() ||
                a.isFinishing() || a.isDestroyed()) return;
        if (trackBound && MusicService.inst != null && !java.util.Objects.equals(track, MusicService.inst.current())) {
            close();
            return;
        }
        try { build(); } catch (MusicActivity.NotReady unavailable) { close(); return; }
        if (rows.isEmpty()) { close(); return; }
        list.getLayoutParams().height = listHeight();
        adapter.notifyDataSetChanged();
        list.requestLayout();
        if (restoreFocus && anchor != null) {
            int index = Math.min(position, rows.size() - 1);
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(anchor)) { index = i; break; }
            focus(index);
        }
    }

    private void focus(final int index) {
        int id = ++generation;
        if (index < list.getFirstVisiblePosition() || index > list.getLastVisiblePosition())
            list.setSelection(index);
        list.postDelayed(() -> {
            if (generation != id || a.optionSheet != this || !list.hasWindowFocus() || !dialog.isShowing()) return;
            View v = list.getChildAt(index - list.getFirstVisiblePosition());
            if (v != null) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        }, 120);
    }
}
