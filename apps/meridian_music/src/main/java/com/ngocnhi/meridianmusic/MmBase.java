package com.ngocnhi.meridianmusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.util.List;

/**
 * Phần dùng chung cho màn hình Meridian Music chạy bên trong PluginProxyActivity của Meridian.
 */
public abstract class MmBase extends ContextWrapper implements PluginActivityDelegate {

    static final int ACTION_BASE = 0x7f0b0000;
    public static final int RESULT_OK = Activity.RESULT_OK;

    protected Activity host;
    protected SharedPreferences prefs;
    protected MmAppearance ui;
    protected boolean initialized;
    protected final Handler h = new Handler(Looper.getMainLooper());

    public MmBase() {
        super(null);
    }

    static class Act {
        final String label;
        final Runnable run;
        final boolean keep;

        Act(String l, Runnable r) {
            this(l, r, false);
        }

        Act(String l, Runnable r, boolean k) {
            label = l;
            run = r;
            keep = k;
        }
    }

    interface Menu {
        List<Act> build();
    }

    interface Acts {
        List<Act> get();
    }

    interface Input {
        void done(String text);
    }

    @Override
    public final void onCreate(Activity activity, Bundle savedInstanceState) {
        this.host = activity;
        attachBaseContext(activity);
        if (!ReaderAccess.allow(activity)) {
            activity.finish();
            return;
        }
        MmInit.clearLegacyLog(activity.getApplicationContext());
        prefs = Mm.prefs(activity);
        ui = new MmAppearance(activity);
        ui.applyWindow(activity);
        initialized = true;
        onCreate(savedInstanceState);
    }

    protected void onCreate(Bundle b) {}

    @Override public void onStart() {}
    @Override public void onResume() {}
    @Override public void onPause() {}
    @Override public void onStop() {}
    @Override public void onDestroy() {}
    @Override public void onNewIntent(Intent intent) {}
    @Override public boolean onBackPressed() { return false; }
    @Override public void onActivityResult(int requestCode, int resultCode, Intent data) {}
    public void onSaveInstanceState(Bundle outState) {}
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {}
    public boolean onKeyDown(int keyCode, KeyEvent event) { return false; }

    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event != null && event.getAction() == KeyEvent.ACTION_DOWN) {
            if (onKeyDown(event.getKeyCode(), event)) return true;
        }
        return false;
    }

    public Activity hostActivity() { return host; }
    public Window getWindow() { return host.getWindow(); }
    public Intent getIntent() { return host.getIntent(); }
    public void setIntent(Intent i) { host.setIntent(i); }
    public View getCurrentFocus() { return host.getCurrentFocus(); }
    public boolean moveTaskToBack(boolean nonRoot) { return host.moveTaskToBack(nonRoot); }
    public void setTitle(CharSequence title) { host.setTitle(title); }
    public void setContentView(View view) {
        if (view != null) view.setFitsSystemWindows(true);
        host.setContentView(view);
        if (view != null) view.requestApplyInsets();
    }
    public void runOnUiThread(Runnable action) { host.runOnUiThread(action); }
    public void finish() { host.finish(); }
    public boolean isFinishing() { return host == null || host.isFinishing(); }
    public boolean isDestroyed() { return host == null || host.isDestroyed(); }

    public boolean hasHostPermission(String permission) {
        return PluginHostBridge.hasPermission(host, permission);
    }

    public void requestPermissions(String[] permissions, int requestCode) {
        host.requestPermissions(permissions, requestCode);
    }

    public boolean shouldShowRequestPermissionRationale(String permission) {
        return host.shouldShowRequestPermissionRationale(permission);
    }

    @Override
    public void startActivity(Intent intent) {
        host.startActivity(intent);
    }

    public void startActivityForResult(Intent intent, int requestCode) {
        host.startActivityForResult(intent, requestCode);
    }

    public void startIntentSenderForResult(
            IntentSender intent, int requestCode, Intent fillInIntent,
            int flagsMask, int flagsValues, int extraFlags) throws IntentSender.SendIntentException {
        host.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags);
    }

    int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    Button button(String label, View.OnClickListener l) {
        return button(label, false, l);
    }

    Button primaryButton(String label, View.OnClickListener l) {
        return button(label, true, l);
    }

    Button button(String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(host);
        b.setText(label);
        if (ui != null) ui.button(b, primary);
        else b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    void say(String text) {
        if (text == null || text.isEmpty()) return;
        if (host != null && PluginHostBridge.speak(host, text, true)) return;
        if (host != null && host.getWindow() != null) {
            host.getWindow().getDecorView().announceForAccessibility(text);
        }
    }

    void feedback(String event, long vibMs) {
        try {
            if (host != null) {
                PluginHostBridge.playSound(host, event);
                if (vibMs > 0) PluginHostBridge.vibrateOneShot(host, vibMs, 110);
            }
        } catch (Throwable ignored) {}
    }

    void copyText(String text, String spoken) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Meridian Music", text));
        say(spoken);
    }

    // ----- Menu Thao tác -----

    void showActs(String title, final List<Act> acts) {
        if (isFinishing() || isDestroyed() || acts.isEmpty()) return;
        String[] labels = new String[acts.size()];
        for (int i = 0; i < acts.size(); i++) labels[i] = acts.get(i).label;
        ui.showCardListDialog(host, title, labels, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                run(acts.get(w));
            }
        }, "Đóng", null);
    }

    void menu(String title, Menu m) {
        menu(title, m, -1);
    }

    /** Cập nhật trực tiếp danh sách dạng thẻ bên trong hộp thoại khi keep=true, không đóng mở lại gây giật tiêu điểm. */
    void menu(final String title, final Menu m, int focusAt) {
        if (isFinishing() || isDestroyed()) return;
        final List<Act> currentActs = new java.util.ArrayList<>();
        try {
            currentActs.addAll(m.build());
        } catch (IllegalStateException e) {
            return;
        }
        if (currentActs.isEmpty()) return;
        final List<String> labels = new java.util.ArrayList<>();
        for (Act a : currentActs) labels.add(a.label);
        final android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<String>(
                host, android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) {
                    String lbl = (position >= 0 && position < labels.size()) ? labels.get(position) : "";
                    ui.cardRow((TextView) v, MmAppearance.isActiveLabel(lbl), false);
                }
                return v;
            }
        };
        LinearLayout container = ui.dialogContainer();
        final android.widget.ListView lv = new android.widget.ListView(host);
        ui.styleListView(lv, 8);
        lv.setAdapter(adapter);
        container.addView(lv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AlertDialog d = ui.showStyled(ui.dialogBuilder(host, title)
                .setView(container)
                .setNegativeButton("Đóng", null));
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        if (labels.size() > 7 && lv.getLayoutParams() != null) {
            lv.getLayoutParams().height = maxH;
            lv.requestLayout();
        }
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> parent, View view, final int w, long id) {
                if (w < 0 || w >= currentActs.size()) return;
                Act a = currentActs.get(w);
                MmBase.this.run(a);
                if (a.keep) {
                    try {
                        List<Act> next = m.build();
                        currentActs.clear();
                        currentActs.addAll(next);
                        labels.clear();
                        for (Act na : currentActs) labels.add(na.label);
                        adapter.notifyDataSetChanged();
                        if (w < currentActs.size()) focusListItem(lv, w);
                    } catch (IllegalStateException ignored) {
                        d.dismiss();
                    }
                } else {
                    d.dismiss();
                }
            }
        });
        if (focusAt >= 0) focusListItem(lv, Math.min(focusAt, currentActs.size() - 1));
    }

    void focusListItem(final android.widget.ListView lv, final int i) {
        if (lv == null) return;
        lv.setSelection(i);
        h.postDelayed(new Runnable() {
            public void run() {
                View v = lv.getChildAt(i - lv.getFirstVisiblePosition());
                if (v != null) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            }
        }, 350);
    }

    void run(Act a) {
        try {
            a.run.run();
        } catch (IllegalStateException e) {
        } catch (Exception e) {
            MmInit.log(this, "Thao tác: " + a.label, MmInit.stack(e), false);
            say("Không thực hiện được");
        }
    }

    void addGroup(List<Act> acts, final String title, final List<Act> sub) {
        if (sub.isEmpty()) return;
        acts.add(new Act(title, new Runnable() {
            public void run() { showActs(title, sub); }
        }));
    }

    void onA11yFocus(View host, boolean focused) {}

    void attachActions(View v, final Acts provider, final int focusSound) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            List<Act> last;

            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                last = provider.get();
                for (int i = 0; i < last.size(); i++) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + i, last.get(i).label));
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) onA11yFocus(host, true);
                else if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) onA11yFocus(host, false);
                if (last != null && action >= ACTION_BASE && action < ACTION_BASE + last.size()) {
                    MmBase.this.run(last.get(action - ACTION_BASE));
                    return true;
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    void focus(final View v) {
        if (v == null) return;
        h.postDelayed(new Runnable() {
            public void run() { v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null); }
        }, 300);
    }

    // ----- Hộp thoại -----

    void askText(String title, String hint, String initial, boolean multiLine, final Input cb) {
        if (isFinishing() || isDestroyed()) return;
        LinearLayout box = ui.dialogContainer();
        final EditText ed = new EditText(host);
        ui.input(ed);
        ed.setHint(hint);
        ed.setText(initial);
        if (multiLine) {
            ed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            ed.setMinLines(2);
        } else {
            ed.setSingleLine(true);
        }
        ed.setSelection(ed.getText().length());
        box.addView(ed, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AlertDialog dlg = ui.dialogBuilder(host, title).setView(box)
                .setPositiveButton("Đồng ý", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        final String t = ed.getText().toString().trim();
                        if (t.length() > 0) safely(new Runnable() {
                            public void run() { cb.done(t); }
                        });
                    }
                })
                .setNegativeButton("Huỷ", null).create();
        if (!multiLine) {
            ed.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            ed.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                    boolean enter = e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                    if (enter && e.getAction() != KeyEvent.ACTION_DOWN) return true;
                    if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE || enter) {
                        final String t = ed.getText().toString().trim();
                        if (t.length() == 0) return true;
                        dlg.dismiss();
                        safely(new Runnable() {
                            public void run() { cb.done(t); }
                        });
                        return true;
                    }
                    return false;
                }
            });
        }
        dlg.show();
        ui.styleDialog(dlg);
        ed.requestFocus();
    }

    void safely(Runnable r) {
        try {
            r.run();
        } catch (IllegalStateException ignored) {}
    }

    void confirm(String title, String yes, final Runnable r) {
        if (isFinishing() || isDestroyed()) return;
        ui.showStyled(ui.dialogBuilder(host, title)
                .setPositiveButton(yes, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { safely(r); }
                })
                .setNegativeButton("Huỷ", null));
    }

    void showText(String title, String text) {
        if (isFinishing() || isDestroyed()) return;
        LinearLayout box = ui.dialogContainer();
        android.widget.ScrollView sv = new android.widget.ScrollView(host);
        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextColor(ui.ink);
        tv.setLineSpacing(dp(3), 1f);
        tv.setPadding(dp(4), dp(4), dp(4), dp(8));
        sv.addView(tv);
        box.addView(sv);
        ui.showStyled(ui.dialogBuilder(host, title).setView(box)
                .setPositiveButton("Đóng", null));
    }
}
