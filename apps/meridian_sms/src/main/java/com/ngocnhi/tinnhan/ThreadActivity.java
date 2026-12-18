package com.ngocnhi.tinnhan;

import static com.ngocnhi.tinnhan.SmsRecipients.addRecipient;
import static com.ngocnhi.tinnhan.SmsRecipients.recipientIndex;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Một cuộc trò chuyện, và cũng là màn hình soạn tin mới. */
public class ThreadActivity extends TnBase implements Tn.Listener {

    private static final int REQ_VOICE = 11;

    private long thread = -1;
    private String address = null;
    private long focusId = -1;

    private TextView titleTv, subTv, emptyTv;
    private LinearLayout recipientRow, navRow;
    private final List<String> recips = new ArrayList<>(); // gửi cho nhiều người
    private Button recipBtn;
    private EditText recipientEd, input;
    private Button callBtn, undoBtn, sendBtn;
    private ListView list;
    private final Adapter adapter = new Adapter();

    private List<TnSms.Msg> all = new ArrayList<>();
    private final List<TnSms.Msg> shown = new ArrayList<>();
    private boolean onlyUseful = false, visible = false, firstLoad = true;

    // Chọn nhiều
    private boolean selectMode = false;
    private final java.util.LinkedHashSet<Long> sel = new java.util.LinkedHashSet<>();
    private int anchor = -1;
    private LinearLayout selBar;
    private TextView selTv;
    private int firstUnread = -1;

    // Tin đang chờ gửi (có thể huỷ)
    private PendingSend pending;

    private final class PendingSend implements Runnable {
        final String body;
        final Runnable submit;
        final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
        int left;

        PendingSend(String body, int seconds, Runnable submit) {
            this.body = body;
            this.left = seconds;
            this.submit = submit;
        }

        public void run() {
            if (--left <= 0) {
                if (pending == this) detachPending();
                submit.run();
                return;
            }
            if (pending == this && !isDestroyed()) {
                undoBtn.setText("Huỷ gửi, còn " + left + " giây");
            }
            timer.postDelayed(this, 1000);
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        readIntent(getIntent());
    }

    @Override
    public void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        detachPending();
        saveDraft();
        recipientEd.setText("");
        readIntent(i);
    }

    /** Mở từ danh sách, thông báo, lối tắt, hoặc ứng dụng khác (sms:, smsto:). */
    private void readIntent(Intent i) {
        thread = i.getLongExtra("thread", -1);
        address = i.getStringExtra("address");
        focusId = i.getLongExtra("focus_id", -1);
        String body = i.getStringExtra("sms_body");
        if (body == null) body = i.getStringExtra(Intent.EXTRA_TEXT);
        Uri d = i.getData();
        if (d != null) {
            String ssp = d.getSchemeSpecificPart();
            if (ssp != null) {
                int q = ssp.indexOf('?');
                if (body == null && q >= 0 && q + 1 < ssp.length()) {
                    String query = ssp.substring(q + 1);
                    for (String pair : query.split("&")) {
                        int eq = pair.indexOf('=');
                        if (eq > 0 && "body".equalsIgnoreCase(pair.substring(0, eq))) {
                            body = Uri.decode(pair.substring(eq + 1));
                            break;
                        }
                    }
                }
                if (address == null) {
                    String to = q >= 0 ? ssp.substring(0, q) : ssp;
                    to = to.split("[,;]")[0].trim();
                    if (to.length() > 0) address = to;
                }
            }
        }
        if (thread < 0 && address != null) thread = TnSms.threadFor(this, address);
        if (address == null && thread >= 0) address = TnSms.addressOf(this, thread);
        recips.clear();
        String[] many = i.getStringArrayExtra("recipients");
        if (address == null && many != null) {
            for (String m : many) addRecipient(recips, m);
        }
        updateRecipBtn();
        boolean newMode = address == null;
        recipientRow.setVisibility(newMode ? View.VISIBLE : View.GONE);
        navRow.setVisibility(newMode ? View.GONE : View.VISIBLE);
        firstLoad = true;
        if (newMode) {
            input.setHint("Nhập tin nhắn");
            titleTv.setText("Tin nhắn mới");
            subTv.setText("Nhập số điện thoại hoặc tìm trong danh bạ");
            all = new ArrayList<>();
            applyFilter();
            recipientEd.requestFocus();
        } else {
            updateTitle();
            reload();
        }
        String draft = address == null ? null : prefs.getString("draft_" + Tn.norm(address), null);
        if (body != null) input.setText(body);
        else if (draft != null) input.setText(draft);
        else input.setText("");
        input.setSelection(input.getText().length());
    }

    private void updateTitle() {
        String name = Tn.display(this, address);
        titleTv.setText(name);
        String c = Tn.alias(this, address) != null ? Tn.alias(this, address) : Tn.contactName(this, address);
        subTv.setText((c != null ? Tn.spokenNumber(address) + ", " : "") + all.size() + " tin"
                + (TnBlock.isBlockedSender(this, address) ? ", đã chặn" : "")
                + (onlyUseful ? ", chỉ hiện tin có số hoặc liên kết" : ""));
        callBtn.setVisibility(Tn.isPhone(address) ? View.VISIBLE : View.GONE);
        callBtn.setText("Gọi " + name);
        input.setHint(Tn.isPhone(address) ? "Nhập tin nhắn" : "Tổng đài này có thể không nhận tin trả lời");
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));

        titleTv = new TextView(this);
        ui.styleTitle(titleTv);
        if (Build.VERSION.SDK_INT >= 28) titleTv.setAccessibilityHeading(true);
        root.addView(titleTv);
        subTv = new TextView(this);
        ui.styleSubtitle(subTv);
        root.addView(subTv);

        recipientRow = new LinearLayout(this);
        recipientRow.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r1 = new LinearLayout(this);
        recipientEd = new EditText(this);
        ui.input(recipientEd);
        recipientEd.setHint("Nhập số điện thoại người nhận");
        recipientEd.setSingleLine(true);
        recipientEd.setInputType(InputType.TYPE_CLASS_PHONE);
        recipientEd.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        recipientEd.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) {
                String q = recipientEd.getText().toString().trim();
                if (q.length() == 0) return false;
                addTyped();
                return true;
            }
        });
        r1.addView(recipientEd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        r1.addView(button("Thêm", new View.OnClickListener() {
            public void onClick(View v) { addTyped(); }
        }), weight());
        r1.addView(button("Danh bạ", new View.OnClickListener() {
            public void onClick(View v) { pickContact(); }
        }), weight());
        recipientRow.addView(r1);
        recipBtn = button("Người nhận: chưa có", new View.OnClickListener() {
            public void onClick(View v) { manageRecips(); }
        });
        recipientRow.addView(recipBtn);
        root.addView(recipientRow);

        navRow = new LinearLayout(this);
        navRow.setPadding(0, dp(2), 0, dp(8));
        callBtn = primaryButton("Gọi", new View.OnClickListener() {
            public void onClick(View v) { call(address); }
        });
        navRow.addView(callBtn, weight());
        navRow.addView(button("Tùy chọn khác", new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        }), weight());
        root.addView(navRow);

        selBar = new LinearLayout(this);
        selBar.setVisibility(View.GONE);
        selBar.setBackground(ui.shape(ui.soft, ui.green, 14));
        selBar.setPadding(dp(10), dp(6), dp(8), dp(6));
        selTv = new TextView(this);
        selTv.setTextSize(15);
        selTv.setTextColor(ui.ink);
        selTv.setTypeface(null, android.graphics.Typeface.BOLD);
        selTv.setGravity(android.view.Gravity.CENTER_VERTICAL);
        selBar.addView(selTv, weight());
        selBar.addView(button("Thao tác", new View.OnClickListener() {
            public void onClick(View v) {
                menu("Các tin đã chọn", new Menu() {
                    public List<Act> build() { return selActs(-1); }
                });
            }
        }), weight());
        selBar.addView(button("Thoát chọn", new View.OnClickListener() {
            public void onClick(View v) { exitSelect(); }
        }), weight());
        root.addView(selBar);

        emptyTv = new TextView(this);
        ui.styleEmpty(emptyTv);
        emptyTv.setVisibility(View.GONE);
        root.addView(emptyTv);

        list = new ListView(this);
        ui.styleListView(list, 8);
        list.setAdapter(adapter);
        list.setStackFromBottom(true);
        list.setTranscriptMode(ListView.TRANSCRIPT_MODE_NORMAL);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) { itemClick(pos); }
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(makeUndoDelete());

        undoBtn = button("Huỷ gửi", new View.OnClickListener() {
            public void onClick(View v) { cancelPending(); }
        });
        ui.dangerButton(undoBtn);
        undoBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = dp(4);
        ulp.bottomMargin = dp(4);
        root.addView(undoBtn, ulp);

        LinearLayout compose = new LinearLayout(this);
        compose.setPadding(0, dp(8), 0, dp(2));
        compose.setGravity(android.view.Gravity.BOTTOM);
        input = new EditText(this);
        ui.input(input);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(5);
        input.setHint("Nhập tin nhắn"); // nhãn cho trình đọc màn hình, kể cả khi soạn tin mới
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.6f);
        ilp.rightMargin = dp(4);
        compose.addView(input, ilp);
        compose.addView(button("Giọng nói", new View.OnClickListener() {
            public void onClick(View v) { voiceInput(); }
        }), weight());
        sendBtn = primaryButton("Gửi", new View.OnClickListener() {
            public void onClick(View v) { sendPressed(); }
        });
        attachActions(sendBtn, new Acts() {
            public List<Act> get() { return composeActs(); }
        }, 0);
        compose.addView(sendBtn, weight());
        root.addView(compose);
        setContentView(root);
    }

    @Override
    public void onResume() {
        super.onResume();
        visible = true;
        Tn.threadListener = this;
        if (address != null && !firstLoad) reload();
    }

    @Override
    public void onPause() {
        super.onPause();
        visible = false;
        if (Tn.threadListener == this) Tn.threadListener = null;
        if (voiceOn) finishVoice();
        saveDraft();
    }

    @Override public void onDestroy() {
        if (voiceOn) discardVoice();
        super.onDestroy();
    }

    private void saveDraft() {
        if (address == null) return;
        String t = input.getText().toString();
        if (t.trim().length() > 0) prefs.edit().putString("draft_" + Tn.norm(address), t).apply();
        else prefs.edit().remove("draft_" + Tn.norm(address)).apply();
    }

    // ----- Tin mới, trạng thái gửi -----

    public boolean onNewMessage(long t, String addr, String body) {
        if (!visible || address == null || (t != thread && !Tn.norm(addr).equals(Tn.norm(address)))) return false;
        if (thread < 0) thread = t;
        TnSms.markRead(this, thread);
        beep(TnSound.NEW);
        sayQueue(shortName(addr) + ": " + TnSmart.spoken(addr, body));
        reload();
        return true;
    }

    public void onChanged() {
        if (address != null) reload();
    }

    // ----- Tải tin -----

    private void reload() {
        final long t = thread;
        new Thread(new Runnable() {
            public void run() {
                final List<TnSms.Msg> l = t >= 0 ? TnSms.messages(ThreadActivity.this, t) : new ArrayList<TnSms.Msg>();
                h.post(new Runnable() {
                    public void run() {
                        if (t != thread) return;
                        all = l;
                        if (firstLoad) {
                            firstUnread = -1;
                            for (int i = 0; i < l.size(); i++) {
                                if (l.get(i).incoming() && !l.get(i).read) {
                                    firstUnread = i;
                                    break;
                                }
                            }
                            if (thread >= 0) TnSms.markRead(ThreadActivity.this, thread);
                        }
                        applyFilter();
                        updateTitle();
                        if (firstLoad) {
                            firstLoad = false;
                            focusStart();
                        }
                    }
                });
            }
        }, "TnTaiTin").start();
    }

    /** Mới mở: đứng ở tin chưa đọc đầu tiên, hoặc tin cần tìm, hoặc tin mới nhất. */
    private void focusStart() {
        int target = shown.size() - 1;
        if (focusId >= 0) {
            for (int i = 0; i < shown.size(); i++) if (shown.get(i).id == focusId) target = i;
            focusId = -1;
        } else if (firstUnread >= 0 && firstUnread < shown.size()) {
            target = firstUnread;
        }
        if (target >= 0) focusItem(target);
    }

    private void focusItem(final int pos) {
        if (pos < 0 || pos >= shown.size()) return;
        list.setSelection(pos);
        h.postDelayed(new Runnable() {
            public void run() {
                View v = list.getChildAt(pos - list.getFirstVisiblePosition());
                if (v != null) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            }
        }, 350);
    }

    private void applyFilter() {
        shown.clear();
        for (TnSms.Msg m : all) {
            if (onlyUseful && TnSmart.phones(m.body).isEmpty() && TnSmart.links(m.body).isEmpty()) continue;
            shown.add(m);
        }
        emptyTv.setVisibility(shown.isEmpty() && address != null ? View.VISIBLE : View.GONE);
        emptyTv.setText(onlyUseful ? "Không có tin nào có số điện thoại hoặc liên kết" : "Chưa có tin nhắn");
        adapter.notifyDataSetChanged();
    }

    /** Tên gọi ngắn: ưu tiên biệt danh riêng, tránh cắt cụt tên có ngoặc hoặc tên tổ chức dài. */
    private String shortName(String addr) {
        String alias = Tn.alias(this, addr);
        if (alias != null) return alias;
        String c = Tn.contactName(this, addr);
        if (c != null) {
            String t = c.trim();
            if (t.length() <= 16 || t.contains("(") || t.contains("-")) return t;
            String[] p = t.split("\\s+");
            return p.length <= 2 ? t : p[p.length - 1];
        }
        return Tn.isPhone(addr) ? "Tin đến" : addr;
    }

    private String rowText(int pos) {
        TnSms.Msg m = shown.get(pos);
        StringBuilder sb = new StringBuilder();
        if (selectMode && sel.contains(m.id)) sb.append("Đã chọn. ");
        if (!m.incoming()) {
            if (m.type == TnSms.TYPE_FAILED) sb.append("Chưa gửi được. ");
            else if (m.type == TnSms.TYPE_OUTBOX || m.type == TnSms.TYPE_QUEUED) sb.append("Đang gửi. ");
        }
        TnSms.Msg prev = pos > 0 ? shown.get(pos - 1) : null;
        if (prev == null || m.date - prev.date > 30 * 60000L) sb.append(Tn.time(m.date)).append(". ");
        if (m.incoming()) {
            sb.append(shortName(m.address)).append(": ").append(TnSmart.spoken(m.address, m.body));
        } else {
            sb.append("Bạn: ").append(m.body);
        }
        if (TnTrash.important(this, m.address, m.date)) sb.append(", quan trọng");
        return sb.toString();
    }

    // ----- Thao tác trên một tin -----

    private List<Act> msgActs(final TnSms.Msg m) {
        List<Act> a = new ArrayList<>();
        final String code = TnSmart.otp(m.body);
        if (code != null) {
            a.add(new Act("Sao chép mã " + code, new Runnable() {
                public void run() { copyText(code, "Đã sao chép mã"); }
            }));
        }
        a.add(new Act("Sao chép nội dung", new Runnable() {
            public void run() { copyText(m.body, "Đã sao chép"); }
        }));
        for (final String p : TnSmart.phones(m.body)) {
            a.add(new Act("Gọi số " + Tn.spokenNumber(p), new Runnable() {
                public void run() { call(p); }
            }));
        }
        for (final String l : TnSmart.links(m.body)) {
            a.add(new Act("Mở liên kết " + l, new Runnable() {
                public void run() {
                    String warn = TnSmart.scam(m.address, m.body);
                    if (warn != null) {
                        confirm("Tin này có thể lừa đảo: " + warn + ". Vẫn mở liên kết?", "Vẫn mở", new Runnable() {
                            public void run() { openLink(l); }
                        });
                    } else {
                        openLink(l);
                    }
                }
            }));
        }
        if (m.type == TnSms.TYPE_FAILED) {
            a.add(new Act("Gửi lại", new Runnable() {
                public void run() {
                    TnSms.deleteMessage(ThreadActivity.this, m.id);
                    queueSend(address, m.body);
                }
            }));
        }
        a.add(new Act("Chuyển tiếp", new Runnable() {
            public void run() {
                startActivity(TnComponents.threadIntent(ThreadActivity.this).putExtra("sms_body", m.body));
            }
        }));
        final boolean imp = TnTrash.important(this, m.address, m.date);
        a.add(new Act(imp ? "Bỏ đánh dấu quan trọng" : "Đánh dấu quan trọng", new Runnable() {
            public void run() {
                TnTrash.setImportant(ThreadActivity.this, m.address, m.date, !imp);
                say(imp ? "Đã bỏ quan trọng" : "Đã đánh dấu quan trọng");
                adapter.notifyDataSetChanged();
            }
        }));
        a.add(new Act("Chọn nhiều tin nhắn", new Runnable() {
            public void run() { enterSelect(shown.indexOf(m)); }
        }));
        a.add(new Act("Xoá tin này", new Runnable() {
            public void run() {
                List<TnSms.Msg> one = new ArrayList<>();
                one.add(m);
                deleteMessages(one, "tin", false);
            }
        }));
        List<Act> more = new ArrayList<>();
        more.add(new Act("Lưu làm tin mẫu", new Runnable() {
            public void run() { saveTemplate(m.body); }
        }));
        if (m.incoming() && !TnBlock.isBlockedSender(this, m.address)) {
            more.add(new Act("Báo tin rác và chặn người gửi", new Runnable() {
                public void run() { askBlock(m.address, thread); }
            }));
        }
        final List<String> sent = TnSmart.sentences(m.body);
        if (sent.size() > 1) {
            more.add(new Act("Đọc từng câu", new Runnable() {
                public void run() {
                    List<Act> s = new ArrayList<>();
                    for (final String x : sent) {
                        s.add(new Act(x, new Runnable() {
                            public void run() { copyText(x, "Đã sao chép câu này"); }
                        }));
                    }
                    showActs("Từng câu, chạm đúp để sao chép", s);
                }
            }));
        }
        for (final String p : TnSmart.phones(m.body)) {
            more.add(new Act("Nhắn tin tới số " + Tn.spokenNumber(p), new Runnable() {
                public void run() { startActivity(TnComponents.threadIntent(ThreadActivity.this).putExtra("address", p)); }
            }));
            if (Tn.contactName(this, p) == null) {
                more.add(new Act("Lưu số " + Tn.spokenNumber(p) + " vào danh bạ", new Runnable() {
                    public void run() { saveContact(p); }
                }));
            }
        }
        more.add(new Act("Chi tiết", new Runnable() {
            public void run() {
                String st = m.incoming() ? "Tin đến" : m.type == TnSms.TYPE_SENT ? "Đã gửi"
                        : m.type == TnSms.TYPE_FAILED ? "Chưa gửi được" : "Đang gửi";
                showText("Chi tiết", st + "\nLúc: " + Tn.timeFull(m.date) + "\nSố: " + Tn.spokenNumber(m.address)
                        + "\nĐộ dài: " + m.body.length() + " ký tự, " + TnSms.parts(m.body) + " tin");
            }
        }));
        addGroup(a, "Thao tác khác", more);
        return a;
    }

    private void itemClick(int pos) {
        if (pos >= shown.size()) return;
        if (selectMode) toggle(pos);
        else showActs("Thao tác với tin này", msgActs(shown.get(pos)));
    }

    // ----- Chọn nhiều tin -----

    @Override
    void onDataChanged() {
        sel.clear();
        if (selectMode) updateSelBar();
        reload();
    }

    private void enterSelect(int pos) {
        selectMode = true;
        sel.clear();
        anchor = -1;
        if (pos >= 0 && pos < shown.size()) {
            sel.add(shown.get(pos).id);
            anchor = pos;
        }
        updateSelBar();
        adapter.notifyDataSetChanged();
        say("Chọn nhiều, đã chọn " + sel.size() + " tin nhắn");
    }

    private void exitSelect() {
        selectMode = false;
        sel.clear();
        selBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
        say("Thoát chọn nhiều");
    }

    private void updateSelBar() {
        selBar.setVisibility(selectMode ? View.VISIBLE : View.GONE);
        selTv.setText("Đã chọn " + sel.size() + " tin nhắn");
    }

    private void selChanged() {
        selChanged("Đã chọn " + sel.size() + " tin nhắn");
    }

    private void selChanged(String spoken) {
        updateSelBar();
        adapter.notifyDataSetChanged();
        say(spoken);
    }

    private void toggle(int pos) {
        long id = shown.get(pos).id;
        if (!sel.remove(id)) sel.add(id);
        anchor = pos;
        selChanged();
    }

    private void selectRange(int from, int to) {
        for (int i = Math.min(from, to); i <= Math.max(from, to) && i < shown.size(); i++) sel.add(shown.get(i).id);
        selChanged();
    }

    private List<TnSms.Msg> selectedMsgs() {
        List<TnSms.Msg> out = new ArrayList<>();
        for (TnSms.Msg m : shown) if (sel.contains(m.id)) out.add(m);
        return out;
    }

    /** Thao tác khi đang chọn nhiều. pos: tin trình đọc đang đứng (-1: từ thanh chọn). */
    private List<Act> selActs(final int pos) {
        List<Act> a = new ArrayList<>();
        final boolean allOn = !shown.isEmpty() && sel.size() >= shown.size();
        if (allOn) {
            a.add(new Act("Bỏ chọn tất cả", new Runnable() {
                public void run() {
                    sel.clear();
                    selChanged("Đã bỏ chọn tất cả");
                }
            }, true));
        } else {
            a.add(new Act("Chọn tất cả", new Runnable() {
                public void run() {
                    for (TnSms.Msg m : shown) sel.add(m.id);
                    selChanged();
                }
            }, true));
        }
        if (pos >= 0 && pos < shown.size()) {
            final boolean on = sel.contains(shown.get(pos).id);
            a.add(new Act(on ? "Bỏ chọn tin này" : "Chọn tin này", new Runnable() {
                public void run() { toggle(pos); }
            }));
            if (anchor >= 0 && anchor != pos) {
                a.add(new Act("Chọn liền một dải đến tin này", new Runnable() {
                    public void run() { selectRange(anchor, pos); }
                }));
            }
            a.add(new Act("Chọn từ tin này đến tin mới nhất", new Runnable() {
                public void run() { selectRange(pos, shown.size() - 1); }
            }));
        }
        final int n = sel.size();
        if (n > 0) {
            a.add(new Act("Xoá " + n + " tin", new Runnable() {
                public void run() {
                    List<TnSms.Msg> l = selectedMsgs();
                    exitSelectQuiet();
                    deleteMessages(l, "tin", n > 1);
                }
            }));
        }
        List<Act> more = new ArrayList<>();
        if (n > 0) {
            if (!allOn) {
                more.add(new Act("Bỏ chọn tất cả", new Runnable() {
                    public void run() {
                        sel.clear();
                        selChanged("Đã bỏ chọn tất cả");
                    }
                }, true));
            }
            more.add(new Act("Đánh dấu quan trọng " + n + " tin", new Runnable() {
                public void run() {
                    for (TnSms.Msg m : selectedMsgs()) TnTrash.setImportant(ThreadActivity.this, m.address, m.date, true);
                    say("Đã đánh dấu quan trọng");
                    adapter.notifyDataSetChanged();
                }
            }));
            more.add(new Act("Bỏ quan trọng " + n + " tin", new Runnable() {
                public void run() {
                    for (TnSms.Msg m : selectedMsgs()) TnTrash.setImportant(ThreadActivity.this, m.address, m.date, false);
                    say("Đã bỏ quan trọng");
                    adapter.notifyDataSetChanged();
                }
            }));
            more.add(new Act("Sao chép " + n + " tin", new Runnable() {
                public void run() {
                    StringBuilder sb = new StringBuilder();
                    for (TnSms.Msg m : selectedMsgs()) {
                        sb.append(m.incoming() ? Tn.display(ThreadActivity.this, m.address) : "Bạn")
                                .append(" (").append(Tn.timeFull(m.date)).append("): ").append(m.body).append("\n");
                    }
                    copyText(sb.toString().trim(), "Đã sao chép " + n + " tin");
                }
            }));
        }
        addGroup(a, "Thao tác khác", more);
        a.add(new Act("Thoát chọn nhiều", new Runnable() {
            public void run() { exitSelect(); }
        }));
        return a;
    }

    private void exitSelectQuiet() {
        selectMode = false;
        sel.clear();
        selBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    @Override
    public boolean onBackPressed() {
        if (selectMode) {
            exitSelect();
            return true;
        }
        return false;
    }

    // ----- Tùy chọn của cuộc trò chuyện -----

    private void showMenu() {
        List<Act> a = new ArrayList<>();
        if (firstUnread >= 0 && firstUnread < shown.size()) {
            a.add(new Act("Đến tin chưa đọc đầu tiên", new Runnable() {
                public void run() { focusItem(firstUnread); }
            }));
        }
        a.add(new Act("Đến tin mới nhất", new Runnable() {
            public void run() { focusItem(shown.size() - 1); }
        }));
        a.add(new Act("Tìm trong cuộc trò chuyện", new Runnable() {
            public void run() { searchHere(); }
        }));
        a.add(new Act(onlyUseful ? "Hiện lại tất cả tin" : "Chỉ hiện tin có số điện thoại hoặc liên kết", new Runnable() {
            public void run() {
                onlyUseful = !onlyUseful;
                applyFilter();
                updateTitle();
                say(onlyUseful ? shown.size() + " tin có số hoặc liên kết" : "Đã hiện tất cả");
            }
        }));
        a.add(new Act("Chọn nhiều tin nhắn", new Runnable() {
            public void run() { enterSelect(-1); }
        }));
        List<Act> more = new ArrayList<>(composeMore());
        if (Tn.isPhone(address) && Tn.contactName(this, address) == null) {
            more.add(new Act("Lưu vào danh bạ", new Runnable() {
                public void run() { saveContact(address); }
            }));
        }
        final String curAlias = Tn.alias(this, address);
        more.add(new Act(curAlias != null ? "Sửa biệt danh đọc (" + curAlias + ")" : "Đặt biệt danh đọc riêng", new Runnable() {
            public void run() {
                editAlias(address, new Runnable() {
                    public void run() {
                        updateTitle();
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }));
        more.add(new Act("Âm báo riêng cho người này", new Runnable() {
            public void run() { chooseTone(address); }
        }));
        more.add(new Act("Đặt ra màn hình chính", new Runnable() {
            public void run() { pinToHome(address, thread); }
        }));
        final boolean pin = Tn.pinned(this, address);
        more.add(new Act(pin ? "Bỏ ghim" : "Ghim lên đầu danh sách", new Runnable() {
            public void run() {
                prefs.edit().putBoolean("pin_" + Tn.norm(address), !pin).apply();
                say(pin ? "Đã bỏ ghim" : "Đã ghim");
            }
        }));
        if (TnBlock.isBlockedSender(this, address)) {
            more.add(new Act("Bỏ chặn", new Runnable() {
                public void run() { unblock(address); }
            }));
        } else {
            more.add(new Act("Chặn người gửi này", new Runnable() {
                public void run() { askBlock(address, thread); }
            }));
        }
        more.add(new Act("Xoá cả cuộc trò chuyện", new Runnable() {
            public void run() {
                deleteMessages(new ArrayList<>(all), "tin với " + Tn.display(ThreadActivity.this, address), true);
            }
        }));
        addGroup(a, "Thao tác khác", more);
        showActs("Tùy chọn khác", a);
    }

    /** Thao tác khi soạn tin (cũng có trong menu Thao tác của nút Gửi). */
    /** Thao tác của nút Gửi: mục cần thiết ở trên, còn lại trong Thao tác khác. */
    private List<Act> composeActs() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Hẹn giờ gửi", new Runnable() {
            public void run() { scheduleCurrent(); }
        }));
        a.addAll(composeMore());
        a.add(new Act("Nhập bằng giọng nói", new Runnable() {
            public void run() { voiceInput(); }
        }));
        return a;
    }

    private List<Act> composeMain() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Nhập bằng giọng nói", new Runnable() {
            public void run() { voiceInput(); }
        }));
        a.add(new Act("Hẹn giờ gửi", new Runnable() {
            public void run() { scheduleCurrent(); }
        }));
        return a;
    }

    private List<Act> composeMore() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Gửi ngay một tin mẫu", new Runnable() {
            public void run() { sendTemplate(); }
        }));
        a.add(new Act("Chèn tin mẫu vào ô nhập", new Runnable() {
            public void run() { insertTemplate(); }
        }));
        a.add(new Act("Lưu nội dung đang soạn làm tin mẫu", new Runnable() {
            public void run() { saveTemplate(input.getText().toString()); }
        }));
        return a;
    }

    private void searchHere() {
        askText("Tìm trong cuộc trò chuyện", "Gõ chữ cần tìm, không dấu cũng được", "", false, new Input() {
            public void done(String q) {
                String f = Tn.fold(q);
                List<Act> r = new ArrayList<>();
                for (int i = 0; i < shown.size(); i++) {
                    if (!Tn.fold(shown.get(i).body).contains(f)) continue;
                    final int k = i;
                    r.add(new Act(rowText(i), new Runnable() {
                        public void run() { focusItem(k); }
                    }));
                }
                if (r.isEmpty()) say("Không thấy");
                else showActs("Thấy " + r.size() + " tin, chạm đúp để đến tin đó", r);
            }
        });
    }

    private void sendTemplate() {
        List<Act> a = new ArrayList<>();
        for (final String s : Tn.list(this, "templates", ConversationsActivity.TEMPLATES)) {
            a.add(new Act(s, new Runnable() {
                public void run() { sendBody(s); }
            }));
        }
        if (a.isEmpty()) say("Chưa có tin mẫu");
        else showActs("Gửi ngay tin mẫu nào", a);
    }

    private void insertTemplate() {
        List<Act> a = new ArrayList<>();
        for (final String s : Tn.list(this, "templates", ConversationsActivity.TEMPLATES)) {
            a.add(new Act(s, new Runnable() {
                public void run() {
                    int at = Math.max(0, input.getSelectionStart());
                    input.getText().insert(at, s);
                    input.requestFocus();
                    say("Đã chèn");
                }
            }));
        }
        showActs("Chèn tin mẫu", a);
    }

    // =====================================================================
    //  NHẬP BẰNG GIỌNG NÓI: nghe liên tục, chạm vào màn hình là dừng ngay
    // =====================================================================

    private static final int REQ_MIC = 12;
    private android.speech.SpeechRecognizer sr;
    private android.app.Dialog voiceDlg;
    private final StringBuilder voiceText = new StringBuilder();
    private String voicePartial = "";
    private boolean voiceOn = false, voiceStopping = false;
    private Runnable stopVoiceWatch;

    private void voiceInput() {
        if (!ReaderAccess.allow(this)) return;
        input.requestFocus();
        input.setSelection(input.getText().length());
        input.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed() || !ReaderAccess.allow(ThreadActivity.this)) return;
                if (!startScreenReaderDictation()) {
                    voiceInputSystem();
                }
            }
        }, 80);
    }

    /** Gọi trực tiếp tính năng nhập giọng nói của trình đọc màn hình Meridian để điền vào ô nhập liệu. */
    private boolean startScreenReaderDictation() {
        if (host == null) return false;
        try {
            java.lang.reflect.Method m = PluginHostBridge.class.getMethod("startDictation", android.content.Context.class);
            Object res = m.invoke(null, host);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Nếu Meridian chưa có quyền micrô thì xin một lần, hoặc chuyển sang nhập giọng nói qua trình đọc màn hình. */
    private void askMic() {
        if (!ReaderAccess.allow(this)) return;
        boolean asked = prefs.getBoolean("asked_mic", false);
        if (asked && !shouldShowRequestPermissionRationale("android.permission.RECORD_AUDIO")) {
            voiceInputSystem();
            return;
        }
        prefs.edit().putBoolean("asked_mic", true).apply();
        requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_MIC);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != REQ_MIC) return;
        if (!ReaderAccess.allow(this)) return;
        if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) startVoice();
        else say("Chưa cho phép micrô nên chưa nhập bằng giọng nói được");
    }

    private void startVoice() {
        if (!ReaderAccess.allow(this)) return;
        voiceText.setLength(0);
        voicePartial = "";
        voiceOn = true;
        stopVoiceWatch = ReaderAccess.watch(this, this::discardVoice);
        voiceStopping = false;
        // Lớp phủ toàn màn hình: chạm (hoặc lướt tay khi trình đọc màn hình đang bật) là dừng nghe
        TextView cover = new TextView(this) {
            @Override
            public boolean onTouchEvent(android.view.MotionEvent e) {
                if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) stopVoice();
                return true;
            }

            @Override
            public boolean onHoverEvent(android.view.MotionEvent e) {
                if (e.getAction() == android.view.MotionEvent.ACTION_HOVER_ENTER) stopVoice();
                return true;
            }
        };
        cover.setText("Đang nghe…\n\nChạm vào màn hình để dừng");
        cover.setTextSize(26);
        cover.setGravity(android.view.Gravity.CENTER);
        cover.setBackgroundColor(0xFF101820);
        cover.setTextColor(0xFFFFFFFF);
        // Không để trình đọc đọc chữ này lúc đang nghe (micrô sẽ thu cả tiếng trình đọc)
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        voiceDlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        voiceDlg.setContentView(cover);
        voiceDlg.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
            public void onCancel(android.content.DialogInterface d) { stopVoice(); }
        });
        voiceDlg.show();
        try {
            sr = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(voiceListener);
        } catch (Exception e) {
            finishVoice();
            voiceInputSystem();
            return;
        }
        // Lần đầu: hướng dẫn ngắn, chờ đọc xong mới nghe
        int told = prefs.getInt("voice_told", 0);
        if (told < 3) {
            prefs.edit().putInt("voice_told", told + 1).apply();
            say("Nói nội dung tin nhắn. Xong thì chạm vào màn hình");
            h.postDelayed(new Runnable() {
                public void run() { if (voiceOn) listen(); }
            }, 3200);
        } else {
            beep(TnSound.TICK);
            h.postDelayed(new Runnable() {
                public void run() { if (voiceOn) listen(); }
            }, 250);
        }
    }

    private void listen() {
        if (!ReaderAccess.enabled(this)) { discardVoice(); return; }
        if (sr == null) return;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 10000)
                .putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", 10000)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try {
            sr.startListening(i);
        } catch (Exception e) {
            finishVoice();
        }
    }

    /** Người dùng chạm màn hình: dừng nghe, chờ kết quả cuối (tối đa 1,5 giây). */
    private void stopVoice() {
        if (!voiceOn || voiceStopping) return;
        voiceStopping = true;
        try {
            if (sr != null) sr.stopListening();
        } catch (Exception ignored) {
        }
        h.postDelayed(new Runnable() {
            public void run() { if (voiceOn) finishVoice(); }
        }, 1500);
    }

    private void appendVoice(String t) {
        if (t == null) return;
        t = t.trim();
        if (t.length() == 0) return;
        if (voiceText.length() > 0) voiceText.append(' ');
        voiceText.append(t);
    }

    private void discardVoice() { finishVoice(false); }

    private void finishVoice() { finishVoice(ReaderAccess.enabled(this)); }

    private void finishVoice(boolean keep) {
        if (!voiceOn) return;
        voiceOn = false;
        if (stopVoiceWatch != null) { stopVoiceWatch.run(); stopVoiceWatch = null; }
        if (keep) appendVoice(voicePartial); // phần đang nói dở lúc chạm
        voicePartial = "";
        try {
            if (sr != null) {
                sr.cancel();
                sr.destroy();
            }
        } catch (Exception ignored) {
        }
        sr = null;
        if (voiceDlg != null && voiceDlg.isShowing()) voiceDlg.dismiss();
        voiceDlg = null;
        if (!keep) {
            voiceText.setLength(0);
            if (!isFinishing()) say(ReaderAccess.MESSAGE);
            return;
        }
        String add = voiceText.toString().trim();
        if (add.length() == 0) {
            say("Không nghe được gì");
            return;
        }
        String t = input.getText().toString();
        input.setText(t.length() > 0 ? t + " " + add : add.substring(0, 1).toUpperCase() + add.substring(1));
        input.setSelection(input.getText().length());
        // Không mở lại ô nhập: đưa trình đọc màn hình tới nút Gửi để chạm đúp là gửi luôn
        final String heard = add;
        h.postDelayed(new Runnable() {
            public void run() {
                sendBtn.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                h.postDelayed(new Runnable() {
                    public void run() { say("Đã nhập: " + heard); }
                }, 500);
            }
        }, 300);
    }

    private final android.speech.RecognitionListener voiceListener = new android.speech.RecognitionListener() {
        public void onReadyForSpeech(Bundle b) {}

        public void onBeginningOfSpeech() {}

        public void onRmsChanged(float v) {}

        public void onBufferReceived(byte[] b) {}

        public void onEndOfSpeech() {}

        public void onEvent(int t, Bundle b) {}

        public void onPartialResults(Bundle b) {
            if (!voiceOn || !ReaderAccess.enabled(ThreadActivity.this)) { discardVoice(); return; }
            ArrayList<String> r = b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && !r.isEmpty()) voicePartial = r.get(0);
        }

        public void onResults(Bundle b) {
            if (!voiceOn || !ReaderAccess.enabled(ThreadActivity.this)) { discardVoice(); return; }
            ArrayList<String> r = b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
            voicePartial = "";
            if (r != null && !r.isEmpty()) appendVoice(r.get(0));
            if (voiceStopping) finishVoice();
            else if (voiceOn) listen(); // nghe tiếp cho tới khi người dùng chạm màn hình
        }

        public void onError(int err) {
            if (!voiceOn || !ReaderAccess.enabled(ThreadActivity.this)) { discardVoice(); return; }
            if (voiceStopping) {
                finishVoice();
                return;
            }
            // Im lặng hoặc chưa nghe rõ: nghe tiếp. Lỗi khác (mạng, micrô bận): dừng và báo.
            if (err == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                    || err == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                appendVoice(voicePartial);
                voicePartial = "";
                listen();
            } else if (err == android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                h.postDelayed(new Runnable() {
                    public void run() { if (voiceOn && !voiceStopping) listen(); }
                }, 400);
            } else {
                finishVoice();
                if (err == android.speech.SpeechRecognizer.ERROR_NETWORK || err == android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                    say("Mất kết nối mạng, nhận dạng giọng nói dừng lại");
                }
            }
        }
    };

    /** Dùng cơ chế nhập giọng nói của Meridian (fallback sang RecognizerIntent hệ thống). */
    private void voiceInputSystem() {
        if (!ReaderAccess.allow(this)) return;
        if (host != null && PluginHostBridge.startVoiceInput(host, REQ_VOICE, "Nói nội dung tin nhắn")) {
            return;
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói nội dung tin nhắn");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) {
            say("Máy chưa có nhận dạng giọng nói");
        }
    }

    @Override
    public void onActivityResult(int code, int res, Intent data) {
        super.onActivityResult(code, res, data);
        if (code == REQ_VOICE && res == RESULT_OK && data != null) {
            if (!ReaderAccess.allow(this)) return;
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) {
                String t = input.getText().toString();
                String add = r.get(0);
                if (add.length() == 0) return;
                input.setText(t.length() > 0 ? t + " " + add : add.substring(0, 1).toUpperCase() + add.substring(1));
                input.setSelection(input.getText().length());
                say("Đã nhập: " + add);
            }
        }
    }

    // ----- Người nhận (tin mới) -----

    private List<String> composeTargets() {
        List<String> targets = new ArrayList<>(recips);
        String typed = recipientEd.getText().toString().trim();
        if (Tn.isSmsRecipient(typed)) addRecipient(targets, typed);
        return targets;
    }

    private void pickContact() {
        final String q = recipientEd.getText().toString().trim();
        new Thread(new Runnable() {
            public void run() {
                final List<String[]> found = new ArrayList<>();
                Cursor cu = null;
                try {
                    cu = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                            null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
                    String f = Tn.fold(q), digits = q.replaceAll("\\D", "");
                    List<String> seen = new ArrayList<>();
                    while (cu != null && cu.moveToNext() && found.size() < 80) {
                        String n = cu.getString(0), num = cu.getString(1);
                        if (n == null || num == null) continue;
                        boolean ok = f.length() == 0 || Tn.fold(n).contains(f)
                                || (digits.length() >= 3 && Tn.norm(num).contains(digits));
                        String key = Tn.norm(num);
                        if (ok && !seen.contains(key)) {
                            seen.add(key);
                            found.add(new String[]{n, num});
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (cu != null) cu.close();
                }
                h.post(new Runnable() {
                    public void run() {
                        if (found.isEmpty()) {
                            say(q.length() > 0 ? "Không thấy " + q + " trong danh bạ" : "Danh bạ trống hoặc chưa cho phép đọc danh bạ");
                            return;
                        }
                        final String[] labels = new String[found.size()];
                        final boolean[] checked = new boolean[found.size()];
                        for (int k = 0; k < found.size(); k++) {
                            labels[k] = found.get(k)[0] + ", " + Tn.spokenNumber(found.get(k)[1]);
                            checked[k] = recipientIndex(recips, found.get(k)[1]) >= 0;
                        }
                        if (isFinishing() || isDestroyed()) return;
                        ui.showStyled(ui.dialogBuilder(host, "Chọn người nhận, chọn được nhiều người")
                                .setMultiChoiceItems(labels, checked, new android.content.DialogInterface.OnMultiChoiceClickListener() {
                                    public void onClick(android.content.DialogInterface d, int w, boolean on) { checked[w] = on; }
                                })
                                .setPositiveButton("Xong", new android.content.DialogInterface.OnClickListener() {
                                    public void onClick(android.content.DialogInterface d, int w) {
                                        for (int k = 0; k < found.size(); k++) {
                                            String num = found.get(k)[1];
                                            int index = recipientIndex(recips, num);
                                            if (checked[k]) addRecipient(recips, num);
                                            else if (index >= 0) recips.remove(index);
                                        }
                                        recipientEd.setText("");
                                        updateRecipBtn();
                                        say(recips.size() + " người nhận");
                                        goToMessage();
                                    }
                                })
                                .setNegativeButton("Huỷ", null));
                    }
                });
            }
        }).start();
    }

    private void setRecipient(String number) {
        address = number;
        thread = TnSms.threadFor(this, number);
        recipientRow.setVisibility(View.GONE);
        navRow.setVisibility(View.VISIBLE);
        firstLoad = true;
        updateTitle();
        reload();
        say("Nhắn tới " + Tn.display(this, number));
        input.requestFocus();
        focus(input);
    }

    private void addTyped() {
        String t = recipientEd.getText().toString().trim();
        if (Tn.isSmsRecipient(t)) {
            String clean = Tn.cleanDialable(t);
            addRecipient(recips, clean);
            recipientEd.setText("");
            updateRecipBtn();
            say("Đã thêm " + Tn.display(this, clean) + ", " + recips.size() + " người nhận");
            goToMessage();
        } else {
            say("Hãy nhập số điện thoại hợp lệ hoặc chọn Danh bạ");
            recipientEd.requestFocus();
        }
    }

    /** Đã có người nhận: chuyển sang ô nhập nội dung tin nhắn (cả bàn phím lẫn trình đọc màn hình). */
    private void goToMessage() {
        if (recips.isEmpty()) return;
        input.requestFocus();
        h.postDelayed(new Runnable() {
            public void run() {
                input.requestFocus();
                input.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                        .showSoftInput(input, 0);
            }
        }, 700); // chờ hộp thoại danh bạ đóng hẳn và lời báo đọc xong
    }

    private void updateRecipBtn() {
        if (recipBtn == null) return;
        if (recips.isEmpty()) {
            recipBtn.setVisibility(View.GONE);
            recipBtn.setText("Người nhận: chưa có");
            return;
        }
        recipBtn.setVisibility(View.VISIBLE);
        StringBuilder sb = new StringBuilder("Người nhận, " + recips.size() + ": ");
        for (int k = 0; k < recips.size(); k++) {
            if (k > 0) sb.append(", ");
            if (k == 3) {
                sb.append("và ").append(recips.size() - 3).append(" người nữa");
                break;
            }
            sb.append(Tn.display(this, recips.get(k)));
        }
        recipBtn.setText(sb.toString());
    }

    private void manageRecips() {
        if (recips.isEmpty()) {
            say("Chưa có người nhận. Gõ số rồi chọn Thêm, hoặc chọn Danh bạ");
            return;
        }
        menu("Người nhận, chạm đúp để bỏ", new Menu() {
            public List<Act> build() {
                List<Act> a = new ArrayList<>();
                for (final String r : new ArrayList<>(recips)) {
                    a.add(new Act("Bỏ " + Tn.display(ThreadActivity.this, r), new Runnable() {
                        public void run() {
                            recips.remove(r);
                            updateRecipBtn();
                        }
                    }, true));
                }
                return a;
            }
        });
    }

    /** Máy 2 SIM: hỏi SIM (trừ khi đã ghi nhớ). */
    interface SimCb {
        void go(int sub);
    }

    private void pickSim(final SimCb cb) {
        List<Object[]> sims = TnSms.sims(this);
        if (sims.size() < 2 || prefs.getBoolean("sim_remember", false)) {
            cb.go(TnSms.simSetting(this));
            return;
        }
        LinearLayout box = ui.dialogContainer();
        final android.widget.CheckBox remember = new android.widget.CheckBox(this);
        ui.checkBox(remember);
        remember.setText("Ghi nhớ SIM này, lần sau không hỏi");
        final android.app.AlertDialog[] dlg = new android.app.AlertDialog[1];
        for (final Object[] s : sims) {
            Button sb = button("Gửi bằng " + s[1], new View.OnClickListener() {
                public void onClick(View v) {
                    int sub = (Integer) s[0];
                    if (remember.isChecked()) {
                        prefs.edit().putInt("send_sim", sub).putBoolean("sim_remember", true).apply();
                    }
                    if (dlg[0] != null) dlg[0].dismiss();
                    cb.go(sub);
                }
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = dp(8);
            box.addView(sb, slp);
        }
        box.addView(remember);
        dlg[0] = ui.showStyled(ui.dialogBuilder(host, "Gửi bằng SIM nào?").setView(box)
                .setNegativeButton("Huỷ", null));
    }

    /** Gửi cùng một nội dung cho nhiều người: mỗi người nhận một tin riêng. */
    private void sendMany(final List<String> to, final String body) {
        pickSim(new SimCb() {
            public void go(final int sub) {
                deferSend(body, () -> submitMany(to, body, sub));
            }
        });
    }

    private void submitMany(final List<String> to, final String body, final int sub) {
        if (visible && !isDestroyed()) say("Đang gửi tới " + to.size() + " người");
        new Thread(new Runnable() {
            public void run() {
                int ok = 0;
                final List<String> fail = new ArrayList<>();
                for (String r : to) {
                    if (TnSms.send(getApplicationContext(), r, body, sub) == null) ok++;
                    else fail.add(Tn.display(getApplicationContext(), r));
                }
                final int n = ok;
                h.post(new Runnable() {
                    public void run() {
                        String msg = "Đã gửi tới " + n + " người"
                                + (fail.isEmpty() ? "" : ". Chưa gửi được tới " + android.text.TextUtils.join(", ", fail));
                        if (!PluginHostBridge.speak(getApplicationContext(), msg, true)) {
                            android.widget.Toast.makeText(ThreadActivity.this, msg, android.widget.Toast.LENGTH_LONG).show();
                        }
                        beep(fail.isEmpty() ? TnSound.SENT : TnSound.ERROR);
                        if (!isDestroyed() && address == null && input.length() == 0 && pending == null) finish();
                    }
                });
            }
        }).start();
    }

    // ----- Gửi -----

    private void sendPressed() {
        sendBody(input.getText().toString().trim());
    }

    private void sendBody(final String body) {
        if (body.length() == 0) {
            say("Hãy nhập nội dung tin nhắn");
            input.requestFocus();
            return;
        }
        String to = address;
        if (to == null) {
            List<String> targets = composeTargets();
            if (targets.isEmpty()) {
                say("Hãy nhập số điện thoại rồi chọn Thêm, hoặc chọn Danh bạ");
                recipientEd.requestFocus();
                return;
            }
            if (targets.size() > 1) {
                sendMany(targets, body);
                return;
            }
            to = targets.get(0);
        }
        final String dest = to;
        if (prefs.getBoolean("read_back", false)) {
            int parts = TnSms.parts(body);
            LinearLayout box = ui.dialogContainer();
            TextView msgTv = new TextView(this);
            msgTv.setText(body + (parts > 1 ? "\n\nTin dài, sẽ gửi thành " + parts + " tin." : ""));
            msgTv.setTextSize(16);
            msgTv.setTextColor(ui.ink);
            box.addView(msgTv);
            ui.showStyled(ui.dialogBuilder(host, "Gửi tới " + Tn.display(this, dest) + "?")
                    .setView(box)
                    .setPositiveButton("Gửi", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d, int w) { queueSend(dest, body); }
                    })
                    .setNegativeButton("Sửa lại", null));
        } else {
            queueSend(dest, body);
        }
    }

    /** Máy 2 SIM: hỏi gửi bằng SIM nào (trừ khi đã ghi nhớ), rồi gửi. */
    private void queueSend(final String to, final String body) {
        pickSim(new SimCb() {
            public void go(int sub) { queueSend(to, body, sub); }
        });
    }

    /** Gửi ngay, hoặc chờ vài giây để kịp huỷ nếu đã bật trong Cài đặt. */
    private void queueSend(String to, String body, int sub) {
        if (address == null) setRecipient(to);
        deferSend(body, () -> sendNow(to, body, sub));
    }

    private void deferSend(String body, Runnable submit) {
        if (pending != null) {
            say("Vui lòng chờ tin trước gửi xong hoặc chọn Huỷ gửi");
            focus(undoBtn);
            return;
        }
        input.setText("");
        if (address != null) prefs.edit().remove("draft_" + Tn.norm(address)).apply();
        int wait = prefs.getInt("undo_seconds", 0);
        if (wait <= 0) {
            submit.run();
            return;
        }
        pending = new PendingSend(body, wait, submit);
        undoBtn.setText("Huỷ gửi, còn " + wait + " giây");
        undoBtn.setVisibility(View.VISIBLE);
        focus(undoBtn);
        say("Gửi sau " + wait + " giây");
        pending.timer.postDelayed(pending, 1000);
    }

    private void detachPending() {
        pending = null;
        if (!isDestroyed()) undoBtn.setVisibility(View.GONE);
    }

    private void cancelPending() {
        if (pending == null) return;
        pending.timer.removeCallbacks(pending);
        String draft = input.getText().toString();
        input.setText(pending.body + (draft.isEmpty() ? "" : "\n" + draft));
        input.setSelection(input.getText().length());
        detachPending();
        say("Đã huỷ gửi, tin trả lại ô nhập");
        input.requestFocus();
    }

    private void sendNow(final String to, final String body, final int sub) {
        new Thread(new Runnable() {
            public void run() {
                final String err = TnSms.send(getApplicationContext(), to, body, sub);
                h.post(new Runnable() {
                    public void run() {
                        if (err != null) {
                            beep(TnSound.ERROR);
                            say(err);
                        }
                        if (!isFinishing() && !isDestroyed() && Tn.norm(to).equals(Tn.norm(address))) reload();
                    }
                });
            }
        }).start();
    }

    // ----- Hẹn giờ -----

    private void scheduleCurrent() {
        final String body = input.getText().toString().trim();
        // Người nhận: cuộc trò chuyện đang mở, hoặc danh sách người nhận khi soạn tin mới (có thể nhiều người)
        List<String> targets = new ArrayList<>();
        if (address != null) {
            targets.add(address);
        } else {
            targets.addAll(composeTargets());
        }
        if (body.length() == 0 || targets.isEmpty()) {
            say(body.length() == 0 ? "Hãy nhập nội dung trước" : "Hãy chọn người nhận trước");
            return;
        }
        final String to = android.text.TextUtils.join(",", targets);
        pickDateTime(to, body);
    }

    /**
     * Chọn ngày giờ cho người dùng trình đọc màn hình: không dùng bánh xe cuộn của Android.
     * Mỗi nút tăng hoặc giảm một bước; dòng trên cùng đọc lại ngay thời điểm gửi sau mỗi lần bấm.
     */
    private void pickDateTime(final String to, final String body) {
        final Calendar c = Calendar.getInstance();
        // Mặc định khoảng 30 phút nữa, làm tròn lên bội số của 5 phút
        c.add(Calendar.MINUTE, 30);
        int mi = c.get(Calendar.MINUTE);
        if (mi % 5 != 0) c.add(Calendar.MINUTE, 5 - mi % 5);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), 0);
        final TextView sum = new TextView(this);
        sum.setTextSize(18);
        sum.setPadding(0, 0, 0, dp(8));
        if (Build.VERSION.SDK_INT >= 19) sum.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(sum);
        final Runnable upd = new Runnable() {
            public void run() {
                boolean past = c.getTimeInMillis() <= System.currentTimeMillis() + 30000;
                sum.setText((past ? "Giờ này đã qua. " : "Gửi lúc ") + Tn.whenSpoken(c.getTimeInMillis()));
            }
        };
        upd.run();
        // Mỗi hàng: bớt và thêm
        String[][] rows = {{"Ngày trước", "Ngày sau"}, {"Bớt 1 giờ", "Thêm 1 giờ"}, {"Bớt 5 phút", "Thêm 5 phút"}};
        final int[][] steps = {{Calendar.DAY_OF_YEAR, 1}, {Calendar.HOUR_OF_DAY, 1}, {Calendar.MINUTE, 5}};
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int k = 0; k < 2; k++) {
                final int field = steps[r][0], amount = (k == 0 ? -1 : 1) * steps[r][1];
                final boolean isDay = r == 0;
                row.addView(button(rows[r][k], new View.OnClickListener() {
                    public void onClick(View v) {
                        Calendar test = (Calendar) c.clone();
                        test.add(field, amount);
                        if (isDay && amount < 0 && test.getTimeInMillis() < System.currentTimeMillis() - 86400000L) {
                            say("Không lùi về trước hôm nay được");
                            return;
                        }
                        c.add(field, amount);
                        upd.run();
                    }
                }), weight());
            }
            box.addView(row);
        }
        // Gõ nhanh giờ, ví dụ 7 30 hoặc 19:45
        final EditText typed = new EditText(this);
        typed.setHint("Hoặc gõ giờ, ví dụ 7 30 hoặc 19 45");
        typed.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
        typed.setSingleLine(true);
        box.addView(typed);
        box.addView(button("Dùng giờ vừa gõ", new View.OnClickListener() {
            public void onClick(View v) {
                String[] p = typed.getText().toString().trim().split("[^0-9]+");
                try {
                    int hh = Integer.parseInt(p[0]), mm = p.length > 1 ? Integer.parseInt(p[1]) : 0;
                    if (hh < 0 || hh > 23 || mm < 0 || mm > 59) throw new NumberFormatException();
                    c.set(Calendar.HOUR_OF_DAY, hh);
                    c.set(Calendar.MINUTE, mm);
                    upd.run();
                } catch (Exception e) {
                    say("Giờ không đúng. Gõ giờ rồi phút, ví dụ 19 45");
                }
            }
        }));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        sv.setBackgroundColor(ui.background);
        final android.app.AlertDialog d = ui.dialogBuilder(host, "Chọn giờ gửi")
                .setView(sv)
                .setPositiveButton("Hẹn giờ", null)
                .setNegativeButton("Huỷ", null).create();
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            public void onShow(android.content.DialogInterface di) {
                ui.styleDialog(d);
                d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        if (c.getTimeInMillis() <= System.currentTimeMillis() + 30000) {
                            say("Giờ này đã qua, hãy chọn giờ sau");
                            return;
                        }
                        d.dismiss();
                        doSchedule(to, body, c.getTimeInMillis());
                    }
                });
                focus(sum);
            }
        });
        d.show();
    }

    private Act after(String label, final long delay, final String to, final String body) {
        return new Act(label, new Runnable() {
            public void run() { doSchedule(to, body, System.currentTimeMillis() + delay); }
        });
    }

    private void doSchedule(String to, String body, long when) {
        String[] many = to.split(",");
        for (String r : many) TnSms.schedule(this, r, body, when + 0);
        input.setText("");
        if (address != null) prefs.edit().remove("draft_" + Tn.norm(address)).apply();
        say("Đã hẹn gửi lúc " + Tn.whenSpoken(when) + (many.length > 1 ? " cho " + many.length + " người" : ""));
        if (address == null) {
            recips.clear();
            recipientEd.setText("");
            updateRecipBtn();
        }
    }

    // ----- Danh sách tin -----

    private class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }

        public Object getItem(int p) { return p; }

        public long getItemId(int p) { return p; }

        public View getView(final int pos, View cv, ViewGroup parent) {
            Row r = row(cv);
            TextView t = r.text;
            final TnSms.Msg m = shown.get(pos);
            String code = m.incoming() && !selectMode ? TnSmart.otp(m.body) : null;
            boolean isSel = selectMode && sel.contains(m.id);
            boolean failed = m.type == TnSms.TYPE_FAILED;
            boolean imp = TnTrash.important(ThreadActivity.this, m.address, m.date);
            ui.styleMessageBubble(r.root, t, m.incoming(), isSel, failed, imp);
            t.setText(rowText(pos));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { itemClick(pos); }
            });
            t.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    if (pos < shown.size()) showActs("Thao tác với tin này", selectMode ? selActs(pos) : msgActs(shown.get(pos)));
                    return true;
                }
            });
            attachActions(t, new Acts() {
                public List<Act> get() { return selectMode ? selActs(pos) : msgActs(m); }
            }, m.incoming() ? TnSound.IN : TnSound.OUT);
            otpButton(r, code);
            return r.root;
        }
    }
}
