package com.ngocnhi.tinnhan;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.InputType;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import com.google.android.accessibility.talkback.appstore.MeridianSmsHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Phần dùng chung cho các màn hình: nút, hộp thoại, menu Thao tác của trình đọc màn hình. */
public abstract class TnBase extends ContextWrapper implements MeridianSmsHost.Delegate {

    protected static final int RESULT_OK = Activity.RESULT_OK;
    protected static final int RESULT_CANCELED = Activity.RESULT_CANCELED;

    protected Activity host;

    protected TnBase() { super(null); }

    static final int ACTION_BASE = 0x7f0b0000;

    protected SharedPreferences prefs;
    protected SmsAppearance ui;
    protected final Handler h = new Handler(Looper.getMainLooper());

    static class Act {
        final String label;
        final Runnable run;
        /** true: chọn xong thì menu mở lại tại chỗ (bật/tắt, chọn/bỏ chọn), không về màn hình chính. */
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

    /** Menu dựng lại được mỗi lần mở (để đọc đúng trạng thái mới). */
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
    public void onCreate(Activity host, Bundle b) {
        attachBaseContext(host);
        this.host = host;
        prefs = Tn.prefs(this);
        ui = new SmsAppearance(this);
        ui.applyWindow(host);
        onCreate(b);
    }

    protected void onCreate(Bundle b) {}

    @Override public void onResume() {}
    @Override public void onPause() {}
    @Override public void onDestroy() { h.removeCallbacksAndMessages(null); }
    @Override public void onNewIntent(Intent intent) {}
    @Override public void onActivityResult(int requestCode, int resultCode, Intent data) {}
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {}
    @Override public boolean onBackPressed() { return false; }

    @SuppressWarnings("deprecation")
    protected void setContentView(View v) {
        if (host == null) return;
        if (v != null && Build.VERSION.SDK_INT >= 21) {
            final int baseL = v.getPaddingLeft();
            final int baseT = v.getPaddingTop();
            final int baseR = v.getPaddingRight();
            final int baseB = v.getPaddingBottom();
            v.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public android.view.WindowInsets onApplyWindowInsets(View view, android.view.WindowInsets insets) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        android.graphics.Insets sys = insets.getInsets(
                                android.view.WindowInsets.Type.systemBars()
                                        | android.view.WindowInsets.Type.ime()
                                        | android.view.WindowInsets.Type.displayCutout());
                        view.setPadding(baseL + sys.left, baseT + sys.top, baseR + sys.right, baseB + sys.bottom);
                        return android.view.WindowInsets.CONSUMED;
                    }
                    view.setPadding(
                            baseL + insets.getSystemWindowInsetLeft(),
                            baseT + insets.getSystemWindowInsetTop(),
                            baseR + insets.getSystemWindowInsetRight(),
                            baseB + insets.getSystemWindowInsetBottom());
                    return insets.consumeSystemWindowInsets();
                }
            });
        }
        host.setContentView(v);
        if (v != null && Build.VERSION.SDK_INT >= 21) {
            v.post(new Runnable() {
                @Override
                public void run() {
                    if (v.isAttachedToWindow()) v.requestApplyInsets();
                }
            });
        }
    }
    protected Window getWindow() { return host != null ? host.getWindow() : null; }
    protected Intent getIntent() { return host != null ? host.getIntent() : new Intent(); }
    protected void setIntent(Intent i) { if (host != null) host.setIntent(i); }
    protected void finish() { if (host != null) host.finish(); }
    protected boolean isFinishing() { return host == null || host.isFinishing(); }
    protected boolean isDestroyed() { return host == null || (Build.VERSION.SDK_INT >= 17 && host.isDestroyed()); }
    protected void runOnUiThread(Runnable r) { if (host != null) host.runOnUiThread(r); }
    protected void startActivityForResult(Intent i, int req) { if (host != null) host.startActivityForResult(i, req); }
    protected void requestPermissions(String[] perms, int req) { if (host != null && Build.VERSION.SDK_INT >= 23) host.requestPermissions(perms, req); }
    protected View getCurrentFocus() { return host != null ? host.getCurrentFocus() : null; }
    protected WindowManager getWindowManager() { return host != null ? host.getWindowManager() : null; }
    public boolean shouldShowRequestPermissionRationale(String p) { return host != null && Build.VERSION.SDK_INT >= 23 && host.shouldShowRequestPermissionRationale(p); }
    protected boolean moveTaskToBack(boolean nonRoot) { return host != null && host.moveTaskToBack(nonRoot); }
    @Override public void onWindowFocusChanged(boolean hasFocus) {}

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
        Button b = new Button(this);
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
        if (PluginHostBridge.speak(this, text, true)) return;
        Window w = getWindow();
        if (w != null && w.getDecorView() != null) w.getDecorView().announceForAccessibility(text);
    }

    /** Đọc nối tiếp không cắt ngang câu trình đọc màn hình đang đọc. */
    void sayQueue(String text) {
        if (text == null || text.isEmpty()) return;
        if (PluginHostBridge.speak(this, text, false)) return;
        Window w = getWindow();
        if (w != null && w.getDecorView() != null) w.getDecorView().announceForAccessibility(text);
    }

    void beep(int kind) {
        if (prefs.getBoolean("sounds", true)) TnSound.play(this, kind);
    }

    void copyText(String text, String spoken) {
        if (!PluginHostBridge.setClipboardText(this, text)) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Tin nhắn", text));
        }
        say(spoken);
    }

    // ----- Dòng trong danh sách: chữ + nút (nút Sao chép mã OTP) -----

    static class Row {
        LinearLayout root;
        TextView text;
        Button btn;
    }

    /** Dòng có chữ và một nút bên cạnh. Trình đọc màn hình đứng riêng vào chữ và vào nút. */
    Row row(View cv) {
        if (cv != null && cv.getTag() instanceof Row) return (Row) cv.getTag();
        Row r = new Row();
        r.root = new LinearLayout(this);
        r.root.setGravity(android.view.Gravity.CENTER_VERTICAL);
        r.text = new TextView(this);
        r.text.setTextSize(17);
        r.btn = new Button(this);
        r.btn.setAllCaps(false);
        r.btn.setFocusable(false); // để vẫn chạm được vào dòng
        r.root.addView(r.text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.root.addView(r.btn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (Build.VERSION.SDK_INT >= 16) r.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.root.setTag(r);
        return r;
    }

    /** Hiện nút Sao chép mã cạnh tin nếu tin có mã OTP. */
    void otpButton(Row r, final String code) {
        if (code == null) {
            r.btn.setVisibility(View.GONE);
            return;
        }
        r.btn.setVisibility(View.VISIBLE);
        r.btn.setText("Sao chép mã " + code);
        if (ui != null) ui.button(r.btn, true);
        LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) r.btn.getLayoutParams();
        if (blp != null) blp.leftMargin = dp(8);
        r.btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { copyText(code, "Đã sao chép mã " + code); }
        });
    }

    // ----- Menu Thao tác -----

    void showActs(String title, final List<Act> acts) {
        if (isFinishing() || isDestroyed()) return;
        if (acts.isEmpty()) return;
        String[] labels = new String[acts.size()];
        for (int i = 0; i < acts.size(); i++) labels[i] = acts.get(i).label;
        ui.showCardListDialog(host, title, labels, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                run(acts.get(w));
            }
        }, "Đóng", null);
    }

    /**
     * Menu ở lại: chọn mục bật/tắt hoặc chọn/bỏ chọn thì menu mở lại ngay, trình đọc đứng đúng mục vừa chọn
     * và đọc trạng thái mới. Chỉ nút Đóng (hoặc Quay lại) mới thoát.
     */
    void menu(String title, Menu m) {
        menu(title, m, -1);
    }

    void menu(final String title, final Menu m, int focusAt) {
        if (isFinishing() || isDestroyed()) return;
        final List<Act> acts = m.build();
        if (acts.isEmpty()) return;
        String[] labels = new String[acts.size()];
        for (int i = 0; i < acts.size(); i++) labels[i] = acts.get(i).label;
        android.widget.ListView[] lvOut = new android.widget.ListView[1];
        ui.showCardListDialog(host, title, labels, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dlg, final int w) {
                Act a = acts.get(w);
                TnBase.this.run(a);
                if (a.keep) {
                    h.postDelayed(new Runnable() {
                        public void run() { menu(title, m, w); }
                    }, 600); // chờ một chút để kịp đọc lời báo (nếu có)
                }
            }
        }, "Đóng", lvOut);
        if (focusAt >= 0 && lvOut[0] != null) focusListItem(lvOut[0], Math.min(focusAt, acts.size() - 1));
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
        } catch (Exception e) {
            TnInit.log(this, "Thao tác: " + a.label, TnInit.stack(e), false);
            say("Không thực hiện được");
        }
    }

    /** Gom thao tác ít dùng vào một mục. */
    void addGroup(List<Act> acts, final String title, final List<Act> sub) {
        if (sub.isEmpty()) return;
        acts.add(new Act(title, new Runnable() {
            public void run() { showActs(title, sub); }
        }));
    }

    /** Gắn menu Thao tác của trình đọc màn hình vào một mục. focusSound: âm phát khi trình đọc đứng vào mục (0: không). */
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
                if (last != null && action >= ACTION_BASE && action < ACTION_BASE + last.size()) {
                    TnBase.this.run(last.get(action - ACTION_BASE));
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS && focusSound > 0
                        && prefs.getBoolean("focus_sounds", true)) {
                    TnSound.play(TnBase.this, focusSound);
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
        final EditText ed = new EditText(this);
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
        ui.showStyled(ui.dialogBuilder(host, title).setView(box)
                .setPositiveButton("Đồng ý", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String t = ed.getText().toString().trim();
                        if (t.length() > 0) cb.done(t);
                    }
                })
                .setNegativeButton("Huỷ", null));
        ed.requestFocus();
    }

    void confirm(String title, String yes, final Runnable r) {
        if (isFinishing() || isDestroyed()) return;
        ui.showStyled(ui.dialogBuilder(host, title)
                .setPositiveButton(yes, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { r.run(); }
                })
                .setNegativeButton("Huỷ", null));
    }

    void showText(String title, String text) {
        if (isFinishing() || isDestroyed()) return;
        LinearLayout box = ui.dialogContainer();
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTextColor(ui.ink);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(4), dp(4), dp(4), dp(8));
        box.addView(tv);
        ui.showStyled(ui.dialogBuilder(host, title).setView(box)
                .setPositiveButton("Đóng", null));
    }

    // ----- Xoá an toàn: xem trước, thùng rác, hoàn tác -----

    protected Button undoDelBtn;
    private long undoBatch = 0;
    private int undoLeft = 0, undoCount = 0;
    private final Runnable undoTick = new Runnable() {
        public void run() {
            undoLeft--;
            if (undoLeft <= 0 || undoDelBtn == null) {
                if (undoDelBtn != null) undoDelBtn.setVisibility(View.GONE);
                undoBatch = 0;
                return;
            }
            undoDelBtn.setText("Hoàn tác xoá " + undoCount + " tin, còn " + undoLeft + " giây");
            h.postDelayed(this, 1000);
        }
    };

    /** Nút Hoàn tác (màn hình tự đặt vào bố cục). */
    Button makeUndoDelete() {
        undoDelBtn = button("Hoàn tác", new View.OnClickListener() {
            public void onClick(View v) { undoDelete(); }
        });
        if (ui != null) ui.dangerButton(undoDelBtn);
        undoDelBtn.setVisibility(View.GONE);
        return undoDelBtn;
    }

    /** Màn hình tải lại sau khi xoá hoặc khôi phục. */
    void onDataChanged() {
    }

    /** Ghi, xoá tin chỉ làm được khi là ứng dụng tin nhắn mặc định. */
    boolean canWrite() {
        if (Tn.isDefault(this)) return true;
        say("Cần đặt Tin nhắn làm ứng dụng tin nhắn mặc định trước");
        return false;
    }

    /**
     * Xoá các tin vào thùng rác. ask: đọc trước số tin, số nơi gửi, số tin quan trọng được giữ, rồi hỏi lại.
     * what: mô tả ngắn, ví dụ "tin khuyến mãi".
     */
    void deleteMessages(final List<TnSms.Msg> msgs, String what, boolean ask) {
        if (!canWrite()) return;
        if (msgs.isEmpty()) {
            say("Không có tin nào để xoá");
            return;
        }
        if (!ask) {
            doDelete(msgs);
            return;
        }
        java.util.Set<String> senders = new java.util.HashSet<>();
        int imp = 0;
        for (TnSms.Msg m : msgs) {
            senders.add(Tn.norm(m.address));
            if (TnTrash.important(this, m.address, m.date)) imp++;
        }
        int n = msgs.size() - imp;
        if (n == 0) {
            say("Các tin này đều là tin quan trọng, không xoá");
            return;
        }
        String title = "Sẽ xoá " + n + " " + what + (senders.size() > 1 ? " của " + senders.size() + " nơi gửi" : "")
                + (imp > 0 ? ". Giữ lại " + imp + " tin quan trọng" : "") + ". Tin vào thùng rác 30 ngày";
        confirm(title, "Xoá", new Runnable() {
            public void run() { doDelete(msgs); }
        });
    }

    private void doDelete(final List<TnSms.Msg> msgs) {
        new Thread(new Runnable() {
            public void run() {
                final TnTrash.Result r = TnTrash.trash(getApplicationContext(), msgs, false);
                h.post(new Runnable() {
                    public void run() { afterDelete(r); }
                });
            }
        }).start();
    }

    void afterDelete(TnTrash.Result r) {
        onDataChanged();
        if (r.deleted == 0) {
            say(r.keptImportant > 0 ? "Tin quan trọng không bị xoá" : "Không xoá được");
            return;
        }
        say("Đã xoá " + r.deleted + " tin" + (r.keptImportant > 0 ? ", giữ lại " + r.keptImportant + " tin quan trọng" : ""));
        if (undoDelBtn == null) return;
        undoBatch = r.batch;
        undoCount = r.deleted;
        undoLeft = 10;
        undoDelBtn.setText("Hoàn tác xoá " + undoCount + " tin, còn " + undoLeft + " giây");
        undoDelBtn.setVisibility(View.VISIBLE);
        focus(undoDelBtn);
        h.removeCallbacks(undoTick);
        h.postDelayed(undoTick, 1000);
    }

    private void undoDelete() {
        final long b = undoBatch;
        h.removeCallbacks(undoTick);
        if (undoDelBtn != null) undoDelBtn.setVisibility(View.GONE);
        undoBatch = 0;
        if (b == 0) return;
        new Thread(new Runnable() {
            public void run() {
                final int n = TnTrash.restoreBatch(getApplicationContext(), b);
                h.post(new Runnable() {
                    public void run() {
                        say("Đã khôi phục " + n + " tin");
                        onDataChanged();
                    }
                });
            }
        }).start();
    }

    // ----- Tin mẫu -----

    void saveTemplate(String text) {
        text = text == null ? "" : text.trim();
        if (text.length() == 0) {
            say("Chưa có nội dung");
            return;
        }
        List<String> t = Tn.list(this, "templates", ConversationsActivity.TEMPLATES);
        if (t.contains(text)) {
            say("Tin mẫu này đã có");
            return;
        }
        t.add(text);
        Tn.saveList(this, "templates", t);
        say("Đã lưu làm tin mẫu");
    }

    // ----- Chặn tin nhắn -----

    /** Hỏi chặn một người gửi: chặn và chuyển tin cũ vào thùng rác, hoặc chỉ chặn. */
    void askBlock(final String address, final long thread) {
        final String name = Tn.display(this, address);
        List<Act> a = new ArrayList<>();
        a.add(new Act("Chặn và chuyển tin cũ vào thùng rác", new Runnable() {
            public void run() {
                TnBlock.setBlocked(TnBase.this, address, true);
                new Thread(new Runnable() {
                    public void run() {
                        final List<TnSms.Msg> l = thread >= 0 ? TnSms.messages(TnBase.this, thread) : new ArrayList<TnSms.Msg>();
                        h.post(new Runnable() {
                            public void run() {
                                if (l.isEmpty() || !Tn.isDefault(TnBase.this)) {
                                    say("Đã chặn " + name);
                                    onDataChanged();
                                } else {
                                    deleteMessages(l, "tin", false);
                                }
                            }
                        });
                    }
                }).start();
            }
        }));
        a.add(new Act("Chỉ chặn, giữ tin cũ", new Runnable() {
            public void run() {
                TnBlock.setBlocked(TnBase.this, address, true);
                say("Đã chặn " + name);
                onDataChanged();
            }
        }));
        showActs("Chặn " + name + "? Tin mới của người này không vào hộp thư, không thông báo", a);
    }

    void unblock(String address) {
        TnBlock.setBlocked(this, address, false);
        say("Đã bỏ chặn " + Tn.display(this, address));
        onDataChanged();
    }

    // ----- Gọi điện, danh bạ -----

    void call(String number) {
        if (number == null || number.trim().isEmpty()) return;
        try {
            if (PluginHostBridge.placeCall(this, number.trim())) return;
        } catch (Throwable ignored) {
        }
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number.trim()))));
        } catch (Exception e) {
            say("Không mở được trình gọi điện");
        }
    }

    /** Hộp thoại đặt, sửa hoặc xoá biệt danh đọc riêng cho một số điện thoại / đầu số tổng đài (C6). */
    void editAlias(final String address, final Runnable onDone) {
        if (isFinishing() || isDestroyed() || address == null || address.trim().isEmpty()) return;
        final String cur = Tn.alias(this, address);
        LinearLayout box = ui.dialogContainer();
        final EditText ed = new EditText(this);
        ui.input(ed);
        ed.setHint("Ví dụ: Tổng đài điện lực, Viettel, Chú Minh");
        ed.setText(cur != null ? cur : "");
        ed.setSingleLine(true);
        ed.setSelection(ed.getText().length());
        box.addView(ed, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = ui.dialogBuilder(host, "Biệt danh đọc cho " + Tn.spokenNumber(address))
                .setView(box)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String val = ed.getText().toString().trim();
                        Tn.setAlias(TnBase.this, address, val);
                        say(val.isEmpty() ? "Đã xoá biệt danh đọc" : "Đã đặt biệt danh đọc là " + val);
                        if (onDone != null) onDone.run();
                    }
                })
                .setNegativeButton("Huỷ", null);
        if (cur != null) {
            b.setNeutralButton("Xoá biệt danh", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    Tn.setAlias(TnBase.this, address, "");
                    say("Đã xoá biệt danh đọc");
                    if (onDone != null) onDone.run();
                }
            });
        }
        ui.showStyled(b);
        ed.requestFocus();
    }

    void saveContact(String number) {
        try {
            Intent i = new Intent(ContactsContract.Intents.Insert.ACTION);
            i.setType(ContactsContract.RawContacts.CONTENT_TYPE);
            i.putExtra(ContactsContract.Intents.Insert.PHONE, number);
            startActivity(i);
        } catch (Exception e) {
            say("Không mở được danh bạ");
        }
    }

    void openLink(String link) {
        if (!link.matches("(?i)^https?://.*")) link = "http://" + link;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
        } catch (Exception e) {
            say("Không mở được liên kết");
        }
    }

    /** Âm báo riêng cho một người. */
    void chooseTone(final String address) {
        menu("Âm báo khi " + Tn.display(this, address) + " nhắn tới", new Menu() {
            public List<Act> build() {
                List<Act> a = new ArrayList<>();
                final int cur = Tn.toneOf(TnBase.this, address);
                a.add(new Act((cur < 0 ? "Đang dùng: " : "") + "Âm báo mặc định của máy", new Runnable() {
                    public void run() { prefs.edit().remove("tone_" + Tn.norm(address)).apply(); }
                }, true));
                for (int i = 0; i < TnSound.MELODY_NAMES.length; i++) {
                    final int k = i;
                    a.add(new Act((cur == i ? "Đang dùng: " : "") + TnSound.MELODY_NAMES[i], new Runnable() {
                        public void run() {
                            prefs.edit().putInt("tone_" + Tn.norm(address), k).apply();
                            TnSound.play(TnBase.this, TnSound.RIENG + k);
                        }
                    }, true));
                }
                return a;
            }
        });
    }

    /** Đặt cuộc trò chuyện ra màn hình chính (Meridian Launcher nhận được). */
    void pinToHome(String address, long thread) {
        if (Build.VERSION.SDK_INT < 26) {
            say("Cần Android 8 trở lên");
            return;
        }
        try {
            android.content.pm.ShortcutManager sm = getSystemService(android.content.pm.ShortcutManager.class);
            Intent i = TnComponents.threadIntent(this).setAction(Intent.ACTION_VIEW)
                    .putExtra("address", address).putExtra("thread", thread);
            String name = Tn.display(this, address);
            android.content.pm.ShortcutInfo si = new android.content.pm.ShortcutInfo.Builder(this, "tn_" + Tn.norm(address))
                    .setShortLabel(name).setLongLabel("Tin nhắn " + name)
                    .setIcon(android.graphics.drawable.Icon.createWithResource(this, getApplicationInfo().icon))
                    .setIntent(i).build();
            if (sm.isRequestPinShortcutSupported()) {
                sm.requestPinShortcut(si, null);
                say("Đã gửi yêu cầu đặt " + name + " ra màn hình chính");
            } else {
                say("Màn hình chính không hỗ trợ");
            }
        } catch (Exception e) {
            TnInit.log(this, "Đặt ra màn hình chính", TnInit.stack(e), false);
            say("Không đặt được");
        }
    }
}
