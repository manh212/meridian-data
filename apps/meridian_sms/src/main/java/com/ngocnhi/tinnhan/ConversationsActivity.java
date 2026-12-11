package com.ngocnhi.tinnhan;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.TelephonyManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Màn hình chính: danh sách cuộc trò chuyện. */
public class ConversationsActivity extends TnBase implements Tn.Listener {

    private static final int REQ_DEFAULT = 1, REQ_PERMS = 2, REQ_BACKUP = 3, REQ_RESTORE = 4;

    private TextView titleTv, emptyTv;
    private Button defaultBtn, boxBtn;
    private LinearLayout searchRow;
    private EditText searchEd;
    private ListView list;
    private final Adapter adapter = new Adapter();

    private List<TnSms.Conv> all = new ArrayList<>();
    /** Tổng số tin chưa đọc, đếm ngay khi mở màn hình (trước khi danh sách tải xong) để tiêu đề đọc đúng. */
    private int unreadNow = 0;

    // 3 tab gọn dưới đáy màn hình
    static final int TAB_MSG = 0, TAB_MANAGE = 1, TAB_SETTINGS = 2;
    static final String[] TAB_NAMES = {"Tin nhắn", "Quản lý", "Cài đặt"};
    static final String[] TAB_TITLES = {"Tin nhắn", "Quản lý và dọn dẹp", "Cài đặt"};
    private int tab = TAB_MSG;
    private LinearLayout msgPane;
    private ListView pageList;
    private BaseAdapter pageAdapter;
    private final List<Act> pageActs = new ArrayList<>();
    private final Button[] tabBtns = new Button[TAB_NAMES.length];
    private int lastRow = -1;
    private Button optBtn;
    private final List<TnSms.Conv> shown = new ArrayList<>();
    private List<TnSms.Msg> results = null; // đang xem kết quả tìm trong toàn bộ tin, hoặc tin quan trọng
    private boolean importantMode = false;
    private List<TnTrash.Entry> trashList = null; // đang xem thùng rác, hoặc tin bị chặn
    private boolean blockMode = false; // trashList đang là tin bị chặn

    // Chọn nhiều cuộc trò chuyện
    private boolean selectMode = false;
    private final java.util.LinkedHashSet<Long> sel = new java.util.LinkedHashSet<>();
    private int anchor = -1;
    private LinearLayout selBar;
    private TextView selTv;
    private int box = TnSmart.CAT_ALL;
    private boolean unreadOnly = false;
    private boolean loadedOnce = false, visible = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TnNotify.channels(this);
        buildUi();
        showTab(TAB_MSG);
        handleDo(getIntent());
        if (prefs.contains("incident_log") || prefs.contains("setup_done")) {
            prefs.edit().remove("incident_log").remove("setup_done").apply();
        }
        if (!Tn.isDefault(this) && !granted(G_SMS) && Build.VERSION.SDK_INT >= 23) {
            requestPermissions(G_SMS, REQ_PERMS);
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));

        titleTv = new TextView(this);
        ui.styleTitle(titleTv);
        titleTv.setText("Tin nhắn");
        if (Build.VERSION.SDK_INT >= 28) titleTv.setAccessibilityHeading(true);
        root.addView(titleTv);

        defaultBtn = primaryButton("Đặt làm ứng dụng tin nhắn mặc định", new View.OnClickListener() {
            public void onClick(View v) { requestDefault(); }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = dp(8);
        root.addView(defaultBtn, dlp);

        msgPane = new LinearLayout(this);
        msgPane.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nav = new LinearLayout(this);
        nav.setPadding(0, dp(2), 0, dp(8));
        nav.addView(primaryButton("Soạn tin", new View.OnClickListener() {
            public void onClick(View v) { startActivity(TnComponents.threadIntent(ConversationsActivity.this)); }
        }), weight());
        nav.addView(button("Tìm", new View.OnClickListener() {
            public void onClick(View v) { toggleSearch(true); }
        }), weight());
        boxBtn = button("Hộp thư", new View.OnClickListener() {
            public void onClick(View v) { chooseBox(); }
        });
        nav.addView(boxBtn, weight());
        optBtn = button("Tùy chọn khác", new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        });
        nav.addView(optBtn, weight());
        msgPane.addView(nav);

        searchRow = new LinearLayout(this);
        searchRow.setVisibility(View.GONE);
        searchRow.setPadding(0, 0, 0, dp(8));
        searchEd = new EditText(this);
        ui.input(searchEd);
        searchEd.setHint("Gõ tên, số hoặc nội dung");
        searchEd.setSingleLine(true);
        searchEd.setInputType(InputType.TYPE_CLASS_TEXT);
        searchEd.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEd.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                if (results == null) applyFilter();
            }
        });
        searchEd.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                searchAll();
                return true;
            }
        });
        searchRow.addView(searchEd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f));
        searchRow.addView(button("Đóng tìm", new View.OnClickListener() {
            public void onClick(View v) { toggleSearch(false); }
        }), weight());
        msgPane.addView(searchRow);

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
                menu("Các cuộc trò chuyện đã chọn", new Menu() {
                    public List<Act> build() { return selActs(-1); }
                });
            }
        }), weight());
        selBar.addView(button("Thoát chọn", new View.OnClickListener() {
            public void onClick(View v) { exitSelect(true); }
        }), weight());
        msgPane.addView(selBar);
        msgPane.addView(makeUndoDelete());

        emptyTv = new TextView(this);
        ui.styleEmpty(emptyTv);
        emptyTv.setVisibility(View.GONE);
        msgPane.addView(emptyTv);

        list = new ListView(this);
        ui.styleListView(list, 8);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) { clicked(pos); }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                showActs("Thao tác", rowActs(pos));
                return true;
            }
        });
        msgPane.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(msgPane, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Trang của các tab Quản lý và Cài đặt dạng thẻ hiện đại Meridian
        pageList = new ListView(this);
        ui.styleListView(pageList, 8);
        pageAdapter = new BaseAdapter() {
            public int getCount() { return pageActs.size(); }

            public Object getItem(int p) { return p; }

            public long getItemId(int p) { return p; }

            public View getView(int pos, View cv, ViewGroup parent) {
                return ui.settingsCard(cv, pageActs.get(pos).label);
            }
        };
        pageList.setAdapter(pageAdapter);
        pageList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= pageActs.size()) return;
                lastRow = pos;
                Act a = pageActs.get(pos);
                ConversationsActivity.this.run(a);
                if (a.keep) refreshPage(pos);
            }
        });
        pageList.setVisibility(View.GONE);
        root.addView(pageList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Thanh 3 tab dưới đáy màn hình theo chuẩn Meridian
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setPadding(0, dp(8), 0, dp(2));
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int k = i;
            tabBtns[i] = button(TAB_NAMES[i], new View.OnClickListener() {
                public void onClick(View v) { showTab(k); }
            });
            tabBtns[i].setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setSelected(tab == k);
                    if (Build.VERSION.SDK_INT >= 30) info.setStateDescription(tab == k ? "đang mở" : "");
                }
            });
            tabBar.addView(tabBtns[i], weight());
        }
        root.addView(tabBar);
        setContentView(root);
    }

    @Override
    public void onResume() {
        super.onResume();
        visible = true;
        Tn.listListener = this;
        updateDefaultBtn();
        Tn.clearNames();
        // Đếm ngay số chưa đọc (rất nhanh) để tiêu đề "Tin nhắn, … chưa đọc" đúng ngay lúc trình đọc đọc,
        // không phải đợi danh sách tải xong
        unreadNow = TnSms.unreadTotal(this);
        applyFilter();
        TnNotify.cancelInfo(this);   // thông báo kết quả gửi đã xem rồi, không để màn hình chính đếm nhầm là tin mới
        TnNotify.updateBadge(this);  // đồng bộ lại số trên biểu tượng
        reload();
        new Thread(new Runnable() {
            public void run() {
                int before = TnTrash.count(ConversationsActivity.this);
                TnTrash.autoClean(ConversationsActivity.this);
                if (TnTrash.count(ConversationsActivity.this) != before) {
                    h.post(new Runnable() {
                        public void run() { reload(); }
                    });
                }
            }
        }).start();
    }

    /** Ẩn nút "Đặt làm ứng dụng tin nhắn mặc định" ngay khi đã là mặc định. */
    private void updateDefaultBtn() {
        defaultBtn.setVisibility(Tn.isDefault(this) ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            updateDefaultBtn();
            if (tab != TAB_MSG) { // cập nhật số đếm, trạng thái sau khi đóng hộp thoại; không dời chỗ trình đọc đang đứng
                pageActs.clear();
                pageActs.addAll(pageItems(tab));
                pageAdapter.notifyDataSetChanged();
            }
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        visible = false;
        if (Tn.listListener == this) Tn.listListener = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }

    // ----- Tin mới -----

    public boolean onNewMessage(long thread, String address, String body) {
        if (visible) beep(TnSound.NEW);
        reload();
        return false;
    }

    public void onChanged() {
        reload();
    }

    // ----- Quyền SMS và ứng dụng mặc định (dùng chung các quyền Meridian đã có) -----

    static final String[] G_SMS = {"android.permission.READ_SMS", "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS"};

    boolean granted(String[] g) {
        if (Build.VERSION.SDK_INT < 23) return true;
        for (String p : g) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        Tn.clearNames();
        reload();
    }

    private void requestDefault() {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = getSystemService(RoleManager.class);
                i = rm.createRequestRoleIntent(RoleManager.ROLE_SMS);
            } else {
                i = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                        .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName());
            }
            startActivityForResult(i, REQ_DEFAULT);
        } catch (Exception e) {
            say("Hãy vào Cài đặt, Ứng dụng mặc định, Ứng dụng SMS, chọn Tin nhắn");
        }
    }

    // ----- Tải danh sách -----

    private void reload() {
        new Thread(new Runnable() {
            public void run() {
                final List<TnSms.Conv> l = TnSms.conversations(ConversationsActivity.this);
                h.post(new Runnable() {
                    public void run() {
                        all = l;
                        int u = 0;
                        for (TnSms.Conv v : l) u += v.unread;
                        unreadNow = u;
                        applyFilter();
                        updateShortcuts();
                        loadedOnce = true;
                    }
                });
            }
        }, "TnTai").start();
    }

    private void applyFilter() {
        String q = Tn.fold(searchEd.getText().toString().trim());
        shown.clear();
        for (TnSms.Conv v : all) {
            if (box != TnSmart.CAT_ALL && v.category != box) continue;
            if (unreadOnly && v.unread <= 0) continue;
            if (q.length() > 0 && !Tn.fold(v.name + " " + v.address + " " + v.snippet).contains(q)) continue;
            shown.add(v);
        }
        int unread = unreadNow;
        titleTv.setText("Tin nhắn" + (unreadOnly ? ", Chưa đọc" : (box != TnSmart.CAT_ALL ? ", " + TnSmart.CAT_NAMES[box] : ""))
                + (unread > 0 ? ", " + unread + " chưa đọc" : ""));
        boxBtn.setText("Hộp thư: " + (unreadOnly ? "Chưa đọc" : TnSmart.CAT_NAMES[box]));
        optBtn.setVisibility(View.VISIBLE);
        optBtn.setText(trashList != null ? (blockMode ? "Tùy chọn tin bị chặn" : "Tùy chọn thùng rác") : "Tùy chọn khác");
        if (trashList != null) {
            titleTv.setText((blockMode ? "Tin bị chặn, " : "Thùng rác, ") + trashList.size() + " tin");
            emptyTv.setVisibility(trashList.isEmpty() ? View.VISIBLE : View.GONE);
            emptyTv.setText(blockMode ? "Chưa có tin bị chặn" : "Thùng rác trống");
        } else if (importantMode) {
            titleTv.setText("Tin quan trọng, " + results.size() + " tin");
            emptyTv.setVisibility(results.isEmpty() ? View.VISIBLE : View.GONE);
            emptyTv.setText("Chưa có tin quan trọng. Đánh dấu trong Thao tác khác của một tin");
        } else if (results == null) {
            emptyTv.setVisibility(shown.isEmpty() && loadedOnce ? View.VISIBLE : View.GONE);
            emptyTv.setText(q.length() > 0 ? "Không có cuộc trò chuyện nào khớp" : "Chưa có tin nhắn");
        }
        if (tab != TAB_MSG) titleTv.setText(TAB_TITLES[tab]);
        adapter.notifyDataSetChanged();
    }

    private String rowText(int pos) {
        if (trashList != null) {
            TnTrash.Entry e = trashList.get(pos);
            if (blockMode) {
                return Tn.display(this, e.address) + ": " + cut(e.body, 140) + ", " + Tn.time(e.date)
                        + (e.why != null && e.why.length() > 0 ? ", chặn vì " + e.why : "");
            }
            String who = e.type == TnSms.TYPE_IN ? Tn.display(this, e.address) : "Bạn gửi " + Tn.display(this, e.address);
            return who + ": " + cut(e.body, 140) + ", xoá " + Tn.time(e.deleted) + (e.auto ? ", tự dọn" : "");
        }
        if (results != null) {
            TnSms.Msg m = results.get(pos);
            String who = m.incoming() ? Tn.display(this, m.address) : "Bạn gửi " + Tn.display(this, m.address);
            return who + ": " + cut(m.body, 160) + ", " + Tn.time(m.date);
        }
        TnSms.Conv v = shown.get(pos);
        StringBuilder sb = new StringBuilder();
        if (selectMode && sel.contains(v.thread)) sb.append("Đã chọn, ");
        if (v.lastFailed) sb.append("Chưa gửi được, ");
        sb.append(v.name);
        if (v.unread > 0) sb.append(", ").append(v.unread).append(" chưa đọc");
        if (v.pinned) sb.append(", đã ghim");
        sb.append(": ");
        if (v.lastOut) sb.append("Bạn: ");
        sb.append(cut(v.lastOut ? v.snippet : TnSmart.spoken(v.address, v.snippet), 95));
        sb.append(", ").append(Tn.time(v.date));
        if (TnBlock.isBlockedSender(this, v.address)) sb.append(", đã chặn");
        return sb.toString();
    }

    static String cut(String s, int n) {
        if (s == null) return "";
        s = s.replace('\n', ' ');
        return s.length() > n ? s.substring(0, n) + "…" : s;
    }

    private void clicked(int pos) {
        if (trashList != null) {
            if (pos < trashList.size()) showActs(blockMode ? "Tin bị chặn" : "Tin trong thùng rác", trashActs(trashList.get(pos)));
            return;
        }
        if (selectMode && results == null) {
            if (pos < shown.size()) toggle(pos);
            return;
        }
        if (results != null) {
            TnSms.Msg m = results.get(pos);
            startActivity(TnComponents.threadIntent(this).putExtra("thread", m.thread)
                    .putExtra("address", m.address).putExtra("focus_id", m.id));
            return;
        }
        if (pos >= shown.size()) return;
        TnSms.Conv v = shown.get(pos);
        startActivity(TnComponents.threadIntent(this).putExtra("thread", v.thread).putExtra("address", v.address));
    }

    /** Mã OTP trong tin cuối của dòng (chỉ tin đến), hoặc null. */
    private String rowOtp(int pos) {
        if (trashList != null || selectMode) return null;
        if (results != null) {
            if (pos >= results.size()) return null;
            TnSms.Msg m = results.get(pos);
            return m.incoming() ? TnSmart.otp(m.body) : null;
        }
        if (pos >= shown.size()) return null;
        TnSms.Conv v = shown.get(pos);
        return v.lastOut ? null : TnSmart.otp(v.snippet);
    }

    private List<Act> rowActs(int pos) {
        List<Act> a = new ArrayList<>();
        if (trashList != null) return pos < trashList.size() ? trashActs(trashList.get(pos)) : a;
        if (importantMode && pos < results.size()) {
            final TnSms.Msg m = results.get(pos);
            final String icode = m.incoming() ? TnSmart.otp(m.body) : null;
            if (icode != null) {
                a.add(new Act("Sao chép mã " + icode, new Runnable() {
                    public void run() { copyText(icode, "Đã sao chép mã " + icode); }
                }));
            }
            a.add(new Act("Sao chép nội dung", new Runnable() {
                public void run() { copyText(m.body, "Đã sao chép"); }
            }));
            if (Tn.isPhone(m.address)) {
                a.add(new Act("Gọi " + Tn.display(this, m.address), new Runnable() {
                    public void run() { call(m.address); }
                }));
            }
            a.add(new Act("Bỏ đánh dấu quan trọng", new Runnable() {
                public void run() {
                    TnTrash.setImportant(ConversationsActivity.this, m.address, m.date, false);
                    results.remove(m);
                    applyFilter();
                    say("Đã bỏ quan trọng");
                }
            }));
            a.add(new Act("Xoá tin này", new Runnable() {
                public void run() {
                    List<TnSms.Msg> one = new ArrayList<>();
                    one.add(m);
                    deleteMessages(one, "tin", false);
                }
            }));
            return a;
        }
        if (results != null && pos < results.size()) {
            final TnSms.Msg m = results.get(pos);
            final String scode = rowOtp(pos);
            if (scode != null) {
                a.add(new Act("Sao chép mã " + scode, new Runnable() {
                    public void run() { copyText(scode, "Đã sao chép mã " + scode); }
                }));
            }
            a.add(new Act("Sao chép nội dung", new Runnable() {
                public void run() { copyText(m.body, "Đã sao chép"); }
            }));
            if (Tn.isPhone(m.address)) {
                a.add(new Act("Gọi " + Tn.display(this, m.address), new Runnable() {
                    public void run() { call(m.address); }
                }));
            }
            final boolean imp = TnTrash.important(this, m.address, m.date);
            a.add(new Act(imp ? "Bỏ đánh dấu quan trọng" : "Đánh dấu quan trọng", new Runnable() {
                public void run() {
                    TnTrash.setImportant(ConversationsActivity.this, m.address, m.date, !imp);
                    say(imp ? "Đã bỏ quan trọng" : "Đã đánh dấu quan trọng");
                    adapter.notifyDataSetChanged();
                }
            }));
            a.add(new Act("Xoá tin này", new Runnable() {
                public void run() {
                    List<TnSms.Msg> one = new ArrayList<>();
                    one.add(m);
                    deleteMessages(one, "tin", false);
                }
            }));
            return a;
        }
        if (pos >= shown.size()) return a;
        if (selectMode) return selActs(pos);
        final TnSms.Conv v = shown.get(pos);
        final String code = rowOtp(pos);
        if (code != null) {
            a.add(new Act("Sao chép mã " + code, new Runnable() {
                public void run() { copyText(code, "Đã sao chép mã " + code); }
            }));
        }
        if (v.unread > 0) {
            a.add(new Act("Đánh dấu đã đọc", new Runnable() {
                public void run() {
                    TnSms.markRead(ConversationsActivity.this, v.thread);
                    say("Đã đọc");
                    reload();
                }
            }));
        } else {
            a.add(new Act("Đánh dấu chưa đọc", new Runnable() {
                public void run() {
                    TnSms.markUnread(ConversationsActivity.this, v.thread);
                    say("Đã đánh dấu chưa đọc");
                    reload();
                }
            }));
        }
        if (Tn.isPhone(v.address)) {
            a.add(new Act("Gọi " + v.name, new Runnable() {
                public void run() { call(v.address); }
            }));
        }
        a.add(new Act(v.pinned ? "Bỏ ghim" : "Ghim lên đầu", new Runnable() {
            public void run() {
                prefs.edit().putBoolean("pin_" + Tn.norm(v.address), !v.pinned).apply();
                say(v.pinned ? "Đã bỏ ghim" : "Đã ghim");
                reload();
            }
        }));
        a.add(new Act("Xoá cuộc trò chuyện", new Runnable() {
            public void run() { confirmDelete(v); }
        }));
        final int p0 = pos;
        List<Act> more = new ArrayList<>();
        more.add(new Act("Chọn nhiều cuộc trò chuyện", new Runnable() {
            public void run() { enterSelect(p0); }
        }));
        if (TnBlock.isBlockedSender(this, v.address)) {
            more.add(new Act("Bỏ chặn", new Runnable() {
                public void run() { unblock(v.address); }
            }));
        } else {
            more.add(new Act("Chặn người gửi này", new Runnable() {
                public void run() { askBlock(v.address, v.thread); }
            }));
        }
        final String curAlias = Tn.alias(this, v.address);
        more.add(new Act(curAlias != null ? "Sửa biệt danh đọc (" + curAlias + ")" : "Đặt biệt danh đọc riêng", new Runnable() {
            public void run() {
                editAlias(v.address, new Runnable() {
                    public void run() { reload(); }
                });
            }
        }));
        more.add(new Act("Âm báo riêng cho người này", new Runnable() {
            public void run() { chooseTone(v.address); }
        }));
        more.add(new Act("Đặt ra màn hình chính", new Runnable() {
            public void run() { pinToHome(v.address, v.thread); }
        }));
        if (Tn.isPhone(v.address) && Tn.contactName(this, v.address) == null) {
            more.add(new Act("Lưu vào danh bạ", new Runnable() {
                public void run() { saveContact(v.address); }
            }));
        }
        more.add(new Act("Sao chép số", new Runnable() {
            public void run() { copyText(v.address, "Đã sao chép"); }
        }));
        addGroup(a, "Thao tác khác", more);
        return a;
    }

    private void confirmDelete(final TnSms.Conv v) {
        if (!needDefault()) return;
        collect(new Collector() {
            public List<TnSms.Msg> get() { return TnSms.messages(ConversationsActivity.this, v.thread); }
        }, "tin với " + v.name);
    }

    interface Collector {
        List<TnSms.Msg> get();
    }

    /** Gom tin ở luồng nền, rồi đọc trước và hỏi trước khi xoá. */
    private void collect(final Collector c, final String what) {
        if (!needDefault()) return;
        new Thread(new Runnable() {
            public void run() {
                final List<TnSms.Msg> l = c.get();
                h.post(new Runnable() {
                    public void run() { deleteMessages(l, what, true); }
                });
            }
        }).start();
    }

    @Override
    void onDataChanged() {
        sel.clear();
        if (selectMode) updateSelBar();
        if (trashList != null) {
            if (blockMode) openBlocked(false);
            else openTrash(false);
        }
        if (importantMode) openImportant(false);
        reload();
    }

    // =====================================================================
    //  CHỌN NHIỀU CUỘC TRÒ CHUYỆN
    // =====================================================================

    private void enterSelect(int pos) {
        if (tab != TAB_MSG) showTab(TAB_MSG);
        selectMode = true;
        sel.clear();
        anchor = -1;
        if (pos >= 0 && pos < shown.size()) {
            sel.add(shown.get(pos).thread);
            anchor = pos;
        }
        updateSelBar();
        adapter.notifyDataSetChanged();
        say("Chọn nhiều, đã chọn " + sel.size() + " tin nhắn");
    }

    private void exitSelect(boolean speak) {
        selectMode = false;
        sel.clear();
        selBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
        if (speak) say("Thoát chọn nhiều");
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
        long t = shown.get(pos).thread;
        if (!sel.remove(t)) sel.add(t);
        anchor = pos;
        selChanged();
    }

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
                    for (TnSms.Conv v : shown) sel.add(v.thread);
                    selChanged();
                }
            }, true));
        }
        if (pos >= 0 && pos < shown.size()) {
            final boolean on = sel.contains(shown.get(pos).thread);
            a.add(new Act(on ? "Bỏ chọn" : "Chọn", new Runnable() {
                public void run() { toggle(pos); }
            }));
            if (anchor >= 0 && anchor != pos) {
                a.add(new Act("Chọn liền một dải đến đây", new Runnable() {
                    public void run() {
                        for (int i = Math.min(anchor, pos); i <= Math.max(anchor, pos) && i < shown.size(); i++) {
                            sel.add(shown.get(i).thread);
                        }
                        selChanged();
                    }
                }));
            }
        }
        final int n = sel.size();
        if (n > 0) {
            a.add(new Act("Gửi tin cho " + n + " người đã chọn", new Runnable() {
                public void run() {
                    List<String> to = new ArrayList<>();
                    for (TnSms.Conv v : all) if (sel.contains(v.thread) && Tn.isPhone(v.address)) to.add(v.address);
                    if (to.isEmpty()) {
                        say("Các mục đã chọn là tổng đài, không gửi tin được");
                        return;
                    }
                    exitSelect(false);
                    startActivity(TnComponents.threadIntent(ConversationsActivity.this)
                            .putExtra("recipients", to.toArray(new String[0])));
                }
            }));
            a.add(new Act("Xoá " + n + " cuộc trò chuyện", new Runnable() {
                public void run() {
                    final List<Long> threads = new ArrayList<>(sel);
                    exitSelect(false);
                    collect(new Collector() {
                        public List<TnSms.Msg> get() {
                            List<TnSms.Msg> l = new ArrayList<>();
                            for (long t : threads) l.addAll(TnSms.messages(ConversationsActivity.this, t));
                            return l;
                        }
                    }, "tin");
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
            more.add(new Act("Đánh dấu đã đọc " + n + " cuộc", new Runnable() {
                public void run() {
                    for (long t : sel) TnSms.markRead(ConversationsActivity.this, t);
                    say("Đã đọc");
                    reload();
                }
            }));
        }
        addGroup(a, "Thao tác khác", more);
        a.add(new Act("Thoát chọn nhiều", new Runnable() {
            public void run() { exitSelect(true); }
        }));
        return a;
    }

    // =====================================================================
    //  CHẶN TIN NHẮN
    // =====================================================================

    private void blockSettings(int focusAt) {
        menu("Chặn tin nhắn và tin rác", new Menu() {
            public List<Act> build() { return blockMenuItems(); }
        }, focusAt);
    }

    private List<Act> blockMenuItems() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Tin bị chặn, " + TnBlock.count(this) + " tin", new Runnable() {
            public void run() { openBlocked(true); }
        }));
        final List<String> who = TnBlock.senderList(this);
        a.add(new Act("Người gửi đã chặn, " + who.size(), new Runnable() {
            public void run() {
                if (who.isEmpty()) {
                    say("Chưa chặn ai");
                    return;
                }
                menu("Người gửi đã chặn", new Menu() {
                    public List<Act> build() {
                        List<Act> l = new ArrayList<>();
                        for (final String k : TnBlock.senderList(ConversationsActivity.this)) {
                            l.add(new Act(Tn.display(ConversationsActivity.this, k) + ". Chạm đúp để bỏ chặn", new Runnable() {
                                public void run() { unblock(k); }
                            }, true));
                        }
                        return l;
                    }
                });
            }
        }));
        a.add(new Act("Chặn một số hoặc tên nơi gửi", new Runnable() {
            public void run() {
                askText("Số điện thoại hoặc tên nơi gửi cần chặn, ví dụ Shopee", "Số hoặc tên", "", false, new Input() {
                    public void done(String t) {
                        TnBlock.setBlocked(ConversationsActivity.this, t, true);
                        say("Đã chặn " + Tn.display(ConversationsActivity.this, t));
                        reload();
                    }
                });
            }
        }));
        final List<String> words = TnBlock.keywords(this);
        a.add(new Act("Từ khoá chặn, " + words.size(), new Runnable() {
            public void run() { manageBlockWords(); }
        }));
        a.add(toggle("Tự chặn tin rác có thể lừa đảo", "spam_scam", true));
        a.add(toggle("Tự chặn số lạ gửi liên kết", "spam_link", false));
        a.add(toggle("Tự chặn tin quảng cáo", "spam_promo", false));
        return a;
    }

    private void manageBlockWords() {
        manageBlockWords(-1);
    }

    private void manageBlockWords(int focusAt) {
        menu("Từ khoá chặn", new Menu() {
            public List<Act> build() {
                final List<String> w = TnBlock.keywords(ConversationsActivity.this);
                List<Act> a = new ArrayList<>();
                a.add(new Act("Thêm từ khoá", new Runnable() {
                    public void run() {
                        askText("Tin có từ này sẽ bị chặn, ví dụ vay tiền, trúng thưởng. Người trong danh bạ không bị chặn theo từ khoá",
                                "Từ khoá", "", false, new Input() {
                                    public void done(String t) {
                                        w.add(t);
                                        TnBlock.saveKeywords(ConversationsActivity.this, w);
                                        manageBlockWords(w.size());
                                    }
                                });
                    }
                }));
                for (final String k : w) {
                    a.add(new Act(k + ". Chạm đúp để xoá từ này", new Runnable() {
                        public void run() {
                            w.remove(k);
                            TnBlock.saveKeywords(ConversationsActivity.this, w);
                            say("Đã xoá " + k);
                        }
                    }, true));
                }
                return a;
            }
        }, focusAt);
    }

    private void openBlocked(final boolean speak) {
        if (tab != TAB_MSG) showTab(TAB_MSG);
        new Thread(new Runnable() {
            public void run() {
                final List<TnTrash.Entry> l = TnBlock.list(ConversationsActivity.this);
                h.post(new Runnable() {
                    public void run() {
                        if (selectMode) exitSelect(false);
                        results = null;
                        importantMode = false;
                        blockMode = true;
                        trashList = l;
                        applyFilter();
                        if (speak) say("Tin bị chặn, " + l.size() + " tin");
                    }
                });
            }
        }).start();
    }

    private List<Act> blockActs(final TnTrash.Entry e) {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Đưa vào hộp thư", new Runnable() {
            public void run() {
                unblockWhere(new TnTrash.Pick() {
                    public boolean ok(TnTrash.Entry x) { return x.tid == e.tid; }
                }, null);
            }
        }));
        if (TnBlock.isBlockedSender(this, e.address)) {
            a.add(new Act("Bỏ chặn " + Tn.display(this, e.address) + " và đưa mọi tin của người này vào hộp thư", new Runnable() {
                public void run() {
                    final String k = Tn.norm(e.address);
                    unblockWhere(new TnTrash.Pick() {
                        public boolean ok(TnTrash.Entry x) { return Tn.norm(x.address).equals(k); }
                    }, e.address);
                }
            }));
        }
        a.add(new Act("Nghe toàn bộ nội dung", new Runnable() {
            public void run() { showText(Tn.display(ConversationsActivity.this, e.address) + ", " + Tn.timeFull(e.date), e.body); }
        }));
        a.add(new Act("Xoá tin này", new Runnable() {
            public void run() {
                TnBlock.forget(ConversationsActivity.this, new TnTrash.Pick() {
                    public boolean ok(TnTrash.Entry x) { return x.tid == e.tid; }
                });
                say("Đã xoá");
                openBlocked(false);
            }
        }));
        return a;
    }

    private void unblockWhere(final TnTrash.Pick p, final String unblockAddress) {
        if (!needDefault()) return;
        if (unblockAddress != null) TnBlock.setBlocked(this, unblockAddress, false);
        new Thread(new Runnable() {
            public void run() {
                final int n = TnBlock.restore(ConversationsActivity.this, p);
                h.post(new Runnable() {
                    public void run() {
                        say((unblockAddress != null ? "Đã bỏ chặn. " : "") + "Đã đưa " + n + " tin vào hộp thư");
                        openBlocked(false);
                        reload();
                    }
                });
            }
        }).start();
    }

    private void blockMenu() {
        List<Act> a = new ArrayList<>();
        if (!trashList.isEmpty()) {
            a.add(new Act("Xoá hết " + trashList.size() + " tin bị chặn", new Runnable() {
                public void run() {
                    confirm("Xoá hết tin bị chặn?", "Xoá hết", new Runnable() {
                        public void run() {
                            TnBlock.forget(ConversationsActivity.this, new TnTrash.Pick() {
                                public boolean ok(TnTrash.Entry x) { return true; }
                            });
                            say("Đã xoá hết");
                            openBlocked(false);
                        }
                    });
                }
            }));
        }
        List<Act> items = blockMenuItems();
        a.addAll(items.subList(1, items.size()));
        a.add(new Act("Đóng tin bị chặn", new Runnable() {
            public void run() {
                closeModes();
                say("Đã đóng");
            }
        }));
        showActs("Tin bị chặn", a);
    }

    // =====================================================================
    //  THÙNG RÁC, TIN QUAN TRỌNG, XOÁ THEO LOẠI, TỰ DỌN
    // =====================================================================

    private void openTrash(final boolean speak) {
        if (tab != TAB_MSG) showTab(TAB_MSG);
        new Thread(new Runnable() {
            public void run() {
                TnTrash.purgeOld(ConversationsActivity.this);
                final List<TnTrash.Entry> l = TnTrash.list(ConversationsActivity.this);
                h.post(new Runnable() {
                    public void run() {
                        if (selectMode) exitSelect(false);
                        results = null;
                        importantMode = false;
                        blockMode = false;
                        trashList = l;
                        applyFilter();
                        if (speak) say("Thùng rác, " + l.size() + " tin");
                    }
                });
            }
        }).start();
    }

    private void closeModes() {
        trashList = null;
        blockMode = false;
        importantMode = false;
        results = null;
        applyFilter();
    }

    private List<Act> trashActs(final TnTrash.Entry e) {
        if (blockMode) return blockActs(e);
        List<Act> a = new ArrayList<>();
        a.add(new Act("Khôi phục tin này", new Runnable() {
            public void run() {
                restoreWhere(new TnTrash.Pick() {
                    public boolean ok(TnTrash.Entry x) { return x.tid == e.tid; }
                });
            }
        }));
        int same = 0;
        for (TnTrash.Entry x : trashList) if (Tn.norm(x.address).equals(Tn.norm(e.address))) same++;
        if (same > 1) {
            a.add(new Act("Khôi phục cả " + same + " tin với " + Tn.display(this, e.address), new Runnable() {
                public void run() {
                    final String k = Tn.norm(e.address);
                    restoreWhere(new TnTrash.Pick() {
                        public boolean ok(TnTrash.Entry x) { return Tn.norm(x.address).equals(k); }
                    });
                }
            }));
        }
        a.add(new Act("Nghe toàn bộ nội dung", new Runnable() {
            public void run() { showText(Tn.display(ConversationsActivity.this, e.address) + ", " + Tn.timeFull(e.date), e.body); }
        }));
        a.add(new Act("Xoá vĩnh viễn tin này", new Runnable() {
            public void run() {
                confirm("Xoá vĩnh viễn tin này? Không khôi phục được nữa", "Xoá vĩnh viễn", new Runnable() {
                    public void run() {
                        TnTrash.forget(ConversationsActivity.this, new TnTrash.Pick() {
                            public boolean ok(TnTrash.Entry x) { return x.tid == e.tid; }
                        });
                        say("Đã xoá vĩnh viễn");
                        openTrash(false);
                    }
                });
            }
        }));
        return a;
    }

    private void restoreWhere(final TnTrash.Pick p) {
        if (!needDefault()) return;
        new Thread(new Runnable() {
            public void run() {
                final int n = TnTrash.restore(ConversationsActivity.this, p);
                h.post(new Runnable() {
                    public void run() {
                        say("Đã khôi phục " + n + " tin");
                        openTrash(false);
                        reload();
                    }
                });
            }
        }).start();
    }

    private void trashMenu() {
        List<Act> a = new ArrayList<>();
        if (!trashList.isEmpty()) {
            a.add(new Act("Khôi phục tất cả " + trashList.size() + " tin", new Runnable() {
                public void run() {
                    restoreWhere(new TnTrash.Pick() {
                        public boolean ok(TnTrash.Entry x) { return true; }
                    });
                }
            }));
            a.add(new Act("Dọn sạch thùng rác", new Runnable() {
                public void run() {
                    confirm("Xoá vĩnh viễn " + trashList.size() + " tin trong thùng rác? Không khôi phục được nữa", "Dọn sạch", new Runnable() {
                        public void run() {
                            TnTrash.forget(ConversationsActivity.this, new TnTrash.Pick() {
                                public boolean ok(TnTrash.Entry x) { return true; }
                            });
                            say("Đã dọn sạch thùng rác");
                            openTrash(false);
                        }
                    });
                }
            }));
        }
        a.add(new Act("Đóng thùng rác", new Runnable() {
            public void run() {
                closeModes();
                say("Đã đóng thùng rác");
            }
        }));
        showActs("Thùng rác", a);
    }

    private void openImportant(final boolean speak) {
        if (tab != TAB_MSG) showTab(TAB_MSG);
        new Thread(new Runnable() {
            public void run() {
                final List<TnSms.Msg> l = TnTrash.importantMessages(ConversationsActivity.this);
                h.post(new Runnable() {
                    public void run() {
                        if (selectMode) exitSelect(false);
                        trashList = null;
                        importantMode = true;
                        results = l;
                        applyFilter();
                        if (speak) say("Tin quan trọng, " + l.size() + " tin");
                    }
                });
            }
        }).start();
    }

    /** Xoá một lần cả nhóm tin. */
    private void deleteByKind() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Tất cả tin khuyến mãi", new Runnable() {
            public void run() {
                collect(new Collector() {
                    public List<TnSms.Msg> get() {
                        List<TnSms.Msg> l = new ArrayList<>();
                        for (TnSms.Msg m : TnSms.all(ConversationsActivity.this)) {
                            if (TnSmart.category(m.address, m.body) == TnSmart.CAT_PROMO) l.add(m);
                        }
                        return l;
                    }
                }, "tin khuyến mãi");
            }
        }));
        a.add(new Act("Mã OTP cũ hơn 1 ngày", new Runnable() {
            public void run() {
                collect(new Collector() {
                    public List<TnSms.Msg> get() {
                        long cut = System.currentTimeMillis() - 86400000L;
                        List<TnSms.Msg> l = new ArrayList<>();
                        for (TnSms.Msg m : TnSms.all(ConversationsActivity.this)) {
                            if (m.date < cut && TnTrash.isOtpMessage(m)) l.add(m);
                        }
                        return l;
                    }
                }, "tin mã OTP");
            }
        }));
        a.add(olderThan("Tin cũ hơn 6 tháng", 182));
        a.add(olderThan("Tin cũ hơn 1 năm", 365));
        a.add(new Act("Tin của một nơi gửi", new Runnable() {
            public void run() {
                List<Act> s = new ArrayList<>();
                for (final TnSms.Conv v : all) {
                    s.add(new Act(v.name + ", " + v.count + " tin", new Runnable() {
                        public void run() { confirmDelete(v); }
                    }));
                }
                showActs("Xoá tin của nơi gửi nào", s);
            }
        }));
        showActs("Xoá theo loại", a);
    }

    private Act olderThan(String label, final int days) {
        return new Act(label, new Runnable() {
            public void run() {
                collect(new Collector() {
                    public List<TnSms.Msg> get() {
                        long cut = System.currentTimeMillis() - days * 86400000L;
                        List<TnSms.Msg> l = new ArrayList<>();
                        for (TnSms.Msg m : TnSms.all(ConversationsActivity.this)) if (m.date < cut) l.add(m);
                        return l;
                    }
                }, "tin cũ");
            }
        });
    }

    private void autoCleanSettings() {
        autoCleanSettings(-1);
    }

    private void autoCleanSettings(int focusAt) {
        if (tab == TAB_MANAGE) {
            pageChanged();
            return;
        }
        menu("Tự dọn dẹp", new Menu() {
            public List<Act> build() {
                List<Act> a = new ArrayList<>();
                final int otp = prefs.getInt("clean_otp_days", 0), promo = prefs.getInt("clean_promo_days", 0);
                a.add(new Act("Tự xoá mã OTP: " + (otp == 0 ? "tắt" : "sau " + otp + " ngày"), new Runnable() {
                    public void run() { pickDays("Tự xoá mã OTP sau", "clean_otp_days", new int[]{0, 1, 7}, 0); }
                }));
                a.add(new Act("Tự xoá tin khuyến mãi: " + (promo == 0 ? "tắt" : "sau " + promo + " ngày"), new Runnable() {
                    public void run() { pickDays("Tự xoá tin khuyến mãi sau", "clean_promo_days", new int[]{0, 30, 90}, 1); }
                }));
                return a;
            }
        }, focusAt);
    }

    private void pickDays(String title, final String key, int[] opts, final int backAt) {
        final int cur = prefs.getInt(key, 0);
        List<Act> a = new ArrayList<>();
        for (final int d : opts) {
            a.add(new Act((d == cur ? "Đang dùng: " : "") + (d == 0 ? "Tắt" : d + " ngày"), new Runnable() {
                public void run() {
                    prefs.edit().putInt(key, d).putLong("clean_last", 0).apply();
                    autoCleanSettings(backAt);
                }
            }));
        }
        showActs(title, a);
    }

    /** Việc ghi, xoá tin chỉ làm được khi là ứng dụng tin nhắn mặc định. */
    boolean needDefault() {
        if (Tn.isDefault(this)) return true;
        say("Cần đặt Tin nhắn làm ứng dụng tin nhắn mặc định trước");
        requestDefault();
        return false;
    }

    // ----- Tìm -----

    private void toggleSearch(boolean on) {
        searchRow.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            searchEd.requestFocus();
            focus(searchEd);
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .showSoftInput(searchEd, 0);
        } else {
            searchEd.setText("");
            results = null;
            applyFilter();
            focus(titleTv);
        }
    }

    private void searchAll() {
        final String q = searchEd.getText().toString().trim();
        if (q.length() == 0) return;
        say("Đang tìm");
        new Thread(new Runnable() {
            public void run() {
                final List<TnSms.Msg> r = TnSms.search(ConversationsActivity.this, q, 300);
                h.post(new Runnable() {
                    public void run() {
                        results = r;
                        emptyTv.setVisibility(r.isEmpty() ? View.VISIBLE : View.GONE);
                        emptyTv.setText("Không thấy tin nào có " + q);
                        adapter.notifyDataSetChanged();
                        say(r.isEmpty() ? "Không thấy" : "Thấy " + r.size() + " tin");
                        if (!r.isEmpty()) list.setSelection(0);
                    }
                });
            }
        }).start();
    }

    @Override
    public boolean onBackPressed() {
        if (tab != TAB_MSG) {
            showTab(TAB_MSG);
            return true;
        }
        if (selectMode) {
            exitSelect(true);
            return true;
        }
        if (trashList != null || importantMode) {
            closeModes();
            say("Tin nhắn");
            return true;
        }
        if (searchRow.getVisibility() == View.VISIBLE) {
            toggleSearch(false);
            return true;
        }
        if (unreadOnly || box != TnSmart.CAT_ALL) {
            unreadOnly = false;
            box = TnSmart.CAT_ALL;
            applyFilter();
            say("Hộp thư Tất cả");
            return true;
        }
        return false;
    }

    // ----- Hộp thư -----

    private void chooseBox() {
        List<Act> a = new ArrayList<>();
        for (int i = 0; i < TnSmart.CAT_NAMES.length; i++) {
            final int k = i;
            int convs = 0, unread = 0;
            for (TnSms.Conv v : all) {
                if (k == TnSmart.CAT_ALL || v.category == k) {
                    convs++;
                    unread += v.unread;
                }
            }
            a.add(new Act(TnSmart.CAT_NAMES[i] + (unread > 0 ? ", " + unread + " chưa đọc" : convs == 0 ? ", trống" : ""),
                    new Runnable() {
                        public void run() {
                            unreadOnly = false;
                            box = k;
                            trashList = null;
                            importantMode = false;
                            results = null;
                            applyFilter();
                            say(TnSmart.CAT_NAMES[k] + ", " + shown.size() + " cuộc trò chuyện");
                        }
                    }));
        }
        a.add(new Act("Tin quan trọng", new Runnable() {
            public void run() { openImportant(true); }
        }));
        showActs("Chọn hộp thư", a);
    }

    // ----- Tùy chọn -----

    /** Nút Tùy chọn khác ở đầu màn hình: gom các thao tác ít dùng / toàn cục trước khi vuốt danh sách. */
    private void showMenu() {
        if (trashList != null) {
            if (blockMode) blockMenu();
            else trashMenu();
            return;
        }
        List<Act> a = new ArrayList<>();
        a.add(new Act("Đánh dấu tất cả đã đọc", new Runnable() {
            public void run() {
                TnSms.markAllRead(ConversationsActivity.this);
                say("Đã đọc tất cả");
                reload();
            }
        }));
        a.add(new Act("Chọn nhiều cuộc trò chuyện", new Runnable() {
            public void run() { enterSelect(-1); }
        }));
        a.add(new Act("Gửi tin cho nhiều người", new Runnable() {
            public void run() {
                say("Thêm nhiều người nhận bằng nút Thêm hoặc Danh bạ");
                startActivity(TnComponents.threadIntent(ConversationsActivity.this));
            }
        }));
        a.add(new Act("Tin quan trọng", new Runnable() {
            public void run() { openImportant(true); }
        }));
        a.add(new Act("Nhà mạng: kiểm tra tài khoản, gói cước", new Runnable() {
            public void run() { carrierMenu(); }
        }));
        showActs("Tùy chọn khác", a);
    }

    // =====================================================================
    //  TAB DƯỚI ĐÁY MÀN HÌNH
    // =====================================================================

    void showTab(int t) {
        boolean changed = t != tab;
        tab = t;
        msgPane.setVisibility(t == TAB_MSG ? View.VISIBLE : View.GONE);
        pageList.setVisibility(t == TAB_MSG ? View.GONE : View.VISIBLE);
        for (int i = 0; i < tabBtns.length; i++) {
            tabBtns[i].setSelected(i == t);
            ui.tabButton(tabBtns[i], i == t);
        }
        lastRow = -1;
        if (t == TAB_MSG) {
            applyFilter();
        } else {
            titleTv.setText(TAB_TITLES[t]);
            refreshPage(-1);
        }
        if (changed) focus(titleTv);
    }

    /** Dựng lại trang của tab đang mở (để đọc đúng trạng thái mới). focusAt: đứng vào dòng này. */
    void refreshPage(int focusAt) {
        if (tab == TAB_MSG) return;
        pageActs.clear();
        pageActs.addAll(pageItems(tab));
        pageAdapter.notifyDataSetChanged();
        if (focusAt >= 0) focusListItem(pageList, Math.min(focusAt, pageActs.size() - 1));
    }

    /** Đổi một cài đặt từ hộp thoại con: cập nhật trang, đứng lại dòng vừa chọn. */
    private void pageChanged() {
        refreshPage(lastRow);
    }

    private List<Act> pageItems(int t) {
        List<Act> a = new ArrayList<>();
        if (t == TAB_MANAGE) {
            a.add(new Act("Biệt danh đọc riêng, " + Tn.allAliases(this).size(), new Runnable() {
                public void run() { manageAliases(); }
            }));
            a.add(new Act("Tin nhắn mẫu, " + Tn.list(this, "templates", TEMPLATES).size(), new Runnable() {
                public void run() { manageTemplates(); }
            }));
            a.add(new Act("Tin hẹn giờ, " + Tn.jsonArray(this, "scheduled").length(), new Runnable() {
                public void run() { scheduledList(); }
            }));
            a.add(new Act("Thùng rác, " + TnTrash.count(this) + " tin", new Runnable() {
                public void run() { openTrash(true); }
            }));
            a.add(new Act("Xoá theo loại", new Runnable() {
                public void run() { deleteByKind(); }
            }));
            final int otp = prefs.getInt("clean_otp_days", 0), promo = prefs.getInt("clean_promo_days", 0);
            a.add(new Act("Tự xoá mã OTP: " + (otp == 0 ? "tắt" : "sau " + otp + " ngày"), new Runnable() {
                public void run() { pickDays("Tự xoá mã OTP sau", "clean_otp_days", new int[]{0, 1, 7}, 0); }
            }));
            a.add(new Act("Tự xoá tin khuyến mãi: " + (promo == 0 ? "tắt" : "sau " + promo + " ngày"), new Runnable() {
                public void run() { pickDays("Tự xoá tin khuyến mãi sau", "clean_promo_days", new int[]{0, 30, 90}, 1); }
            }));
            a.addAll(blockMenuItems());
        } else if (t == TAB_SETTINGS) {
            a.addAll(settingsActs());
            a.add(new Act("Sao lưu tin nhắn ra tệp", new Runnable() {
                public void run() { backup(); }
            }));
            a.add(new Act("Khôi phục tin nhắn từ tệp sao lưu", new Runnable() {
                public void run() { restore(); }
            }));
        }
        return a;
    }

    private void settings() {
        settings(-1);
    }

    /** Cài đặt: bật/tắt xong vẫn ở lại; chọn trong danh sách con xong thì quay về Cài đặt. */
    private void settings(int focusAt) {
        if (tab == TAB_SETTINGS) {
            pageChanged();
            return;
        }
        menu("Cài đặt", new Menu() {
            public List<Act> build() { return settingsActs(); }
        }, focusAt);
    }

    private Act toggle(String label, final String key, final boolean def) {
        final boolean on = prefs.getBoolean(key, def);
        return new Act(label + ": " + (on ? "bật" : "tắt"), new Runnable() {
            public void run() { prefs.edit().putBoolean(key, !on).apply(); }
        }, true);
    }

    private List<Act> settingsActs() {
        final List<Act> a = new ArrayList<>();
        a.add(toggle("Đọc lại tin trước khi gửi", "read_back", false));
        final int undo = prefs.getInt("undo_seconds", 0);
        final int undoAt = a.size();
        a.add(new Act("Thời gian huỷ gửi: " + (undo == 0 ? "gửi ngay" : undo + " giây"), new Runnable() {
            public void run() {
                final int[] v = {0, 5, 10, 15};
                List<Act> c = new ArrayList<>();
                for (final int s : v) {
                    c.add(new Act((s == undo ? "Đang dùng: " : "") + (s == 0 ? "Gửi ngay, không chờ" : s + " giây"), new Runnable() {
                        public void run() {
                            prefs.edit().putInt("undo_seconds", s).apply();
                            settings(undoAt);
                        }
                    }));
                }
                showActs("Thời gian huỷ gửi", c);
            }
        }));
        a.add(toggle("Tự sao chép mã OTP khi có tin", "auto_copy_otp", false));
        a.add(toggle("Âm khi vuốt qua tin đến và tin đi", "focus_sounds", true));
        a.add(toggle("Âm báo gửi xong, có tin mới", "sounds", true));
        if (prefs.getBoolean("focus_sounds", true) || prefs.getBoolean("sounds", true)) {
            final int styleAt = a.size();
            a.add(new Act("Kiểu tiếng: " + TnSound.STYLE_NAMES[prefs.getInt("sound_style", 0)], new Runnable() {
                public void run() {
                    menu("Kiểu tiếng, chọn để nghe thử", new Menu() {
                        public List<Act> build() {
                            List<Act> c = new ArrayList<>();
                            int cur = prefs.getInt("sound_style", 0);
                            for (int i = 0; i < TnSound.STYLE_NAMES.length; i++) {
                                final int k = i;
                                c.add(new Act((k == cur ? "Đang dùng: " : "") + TnSound.STYLE_NAMES[i], new Runnable() {
                                    public void run() {
                                        prefs.edit().putInt("sound_style", k).apply();
                                        TnSound.play(ConversationsActivity.this, TnSound.SENT);
                                    }
                                }, true));
                            }
                            c.add(new Act("Xong, về Cài đặt", new Runnable() {
                                public void run() { settings(styleAt); }
                            }));
                            return c;
                        }
                    });
                }
            }));
        }
        final List<Object[]> sims = TnSms.sims(this);
        if (sims.size() > 1) {
            int cur = TnSms.simSetting(this);
            String curName = "hỏi mỗi lần gửi";
            for (Object[] s : sims) if ((Integer) s[0] == cur) curName = (String) s[1];
            final int simAt = a.size();
            a.add(new Act("SIM gửi tin: " + curName, new Runnable() {
                public void run() { chooseSim(sims, simAt); }
            }));
        }
        return a;
    }

    private void chooseSim(List<Object[]> sims, final int backAt) {
        List<Act> c = new ArrayList<>();
        c.add(new Act("Hỏi mỗi lần gửi", new Runnable() {
            public void run() {
                prefs.edit().putBoolean("sim_remember", false).apply();
                settings(backAt);
            }
        }));
        for (final Object[] s : sims) {
            c.add(new Act((String) s[1], new Runnable() {
                public void run() {
                    prefs.edit().putInt("send_sim", (Integer) s[0]).putBoolean("sim_remember", true).apply();
                    settings(backAt);
                }
            }));
        }
        showActs("SIM gửi tin", c);
    }

    // ----- Nhà mạng (mã USSD) -----

    private static final String[] USSD_DEFAULT = {"Kiểm tra tài khoản|*101#"};

    private void carrierMenu() {
        final List<String> codes = Tn.list(this, "ussd", USSD_DEFAULT);
        List<Act> a = new ArrayList<>();
        for (final String line : codes) {
            final String[] p = line.split("\\|", 2);
            if (p.length < 2) continue;
            a.add(new Act(p[0] + ", " + p[1], new Runnable() {
                public void run() { ussd(p[0], p[1]); }
            }));
        }
        a.add(new Act("Thêm mã mới", new Runnable() {
            public void run() {
                askText("Tên của mã, ví dụ Kiểm tra data", "Tên", "", false, new Input() {
                    public void done(final String name) {
                        askText("Mã, ví dụ *102#", "Mã", "*", false, new Input() {
                            public void done(String code) {
                                codes.add(name.replace("|", " ") + "|" + code);
                                Tn.saveList(ConversationsActivity.this, "ussd", codes);
                                carrierMenu();
                            }
                        });
                    }
                });
            }
        }));
        if (!codes.isEmpty()) {
            a.add(new Act("Xoá một mã", new Runnable() {
                public void run() {
                    List<Act> d = new ArrayList<>();
                    for (final String line : codes) {
                        d.add(new Act(line.replace("|", ", "), new Runnable() {
                            public void run() {
                                codes.remove(line);
                                Tn.saveList(ConversationsActivity.this, "ussd", codes);
                                carrierMenu();
                            }
                        }));
                    }
                    showActs("Xoá mã nào", d);
                }
            }));
        }
        showActs("Nhà mạng", a);
    }

    /** Gửi mã USSD. Android 8 trở lên: kết quả hiện ngay trong ứng dụng để trình đọc đọc được. */
    private void ussd(final String name, String code) {
        if (Build.VERSION.SDK_INT >= 26 && checkSelfPermission("android.permission.CALL_PHONE") == PackageManager.PERMISSION_GRANTED) {
            try {
                TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
                int sim = TnSms.simSetting(this);
                if (sim >= 0) tm = tm.createForSubscriptionId(sim);
                say("Đang hỏi nhà mạng");
                tm.sendUssdRequest(code, new TelephonyManager.UssdResponseCallback() {
                    @Override
                    public void onReceiveUssdResponse(TelephonyManager t, String req, CharSequence res) {
                        showText(name, String.valueOf(res));
                    }

                    @Override
                    public void onReceiveUssdResponseFailed(TelephonyManager t, String req, int failure) {
                        say("Nhà mạng không trả lời. Thử lại sau");
                    }
                }, h);
                return;
            } catch (Exception e) {
                TnInit.log(this, "Mã nhà mạng", TnInit.stack(e), false);
            }
        }
        if (Build.VERSION.SDK_INT >= 26 && checkSelfPermission("android.permission.CALL_PHONE") != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("asked_call", false)) {
            prefs.edit().putBoolean("asked_call", true).apply();
            requestPermissions(new String[]{"android.permission.CALL_PHONE"}, REQ_PERMS);
            say("Hãy cho phép gọi điện, rồi chọn lại mã để nghe kết quả ngay trong ứng dụng");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(code))));
        } catch (Exception e) {
            say("Không mở được trình gọi điện");
        }
    }

    // ----- Tin mẫu -----

    static final String[] TEMPLATES = {"Mình đang bận, lát nữa mình gọi lại nhé.", "Mình đang trên đường tới.",
            "Ok bạn.", "Cảm ơn bạn nhiều.", "Bạn gọi lại cho mình nhé."};

    private void manageAliases() {
        menu("Biệt danh đọc riêng cho số và tổng đài", new Menu() {
            public List<Act> build() {
                List<Act> a = new ArrayList<>();
                a.add(new Act("Thêm biệt danh cho số hoặc tổng đài", new Runnable() {
                    public void run() {
                        askText("Nhập số điện thoại hoặc đầu số tổng đài (ví dụ 8177, 191)", "Số hoặc tổng đài", "", false, new Input() {
                            public void done(final String addr) {
                                editAlias(addr, new Runnable() {
                                    public void run() {
                                        reload();
                                        refreshPage(lastRow);
                                    }
                                });
                            }
                        });
                    }
                }));
                for (final String[] pair : Tn.allAliases(ConversationsActivity.this)) {
                    a.add(new Act(pair[1] + " (" + Tn.spokenNumber(pair[0]) + "). Chạm đúp để sửa hoặc xoá", new Runnable() {
                        public void run() {
                            editAlias(pair[0], new Runnable() {
                                public void run() {
                                    reload();
                                    refreshPage(lastRow);
                                }
                            });
                        }
                    }));
                }
                return a;
            }
        });
    }

    private void manageTemplates() {
        manageTemplates(-1);
    }

    private void manageTemplates(int focusAt) {
        menu("Tin nhắn mẫu", new Menu() {
            public List<Act> build() {
                final List<String> t = Tn.list(ConversationsActivity.this, "templates", TEMPLATES);
                List<Act> a = new ArrayList<>();
                a.add(new Act("Thêm tin mẫu", new Runnable() {
                    public void run() {
                        askText("Tin mẫu mới", "Nội dung", "", true, new Input() {
                            public void done(String s) {
                                t.add(s);
                                Tn.saveList(ConversationsActivity.this, "templates", t);
                                manageTemplates(t.size());
                            }
                        });
                    }
                }));
                for (final String s : t) {
                    a.add(new Act("Xoá: " + s, new Runnable() {
                        public void run() {
                            t.remove(s);
                            Tn.saveList(ConversationsActivity.this, "templates", t);
                            say("Đã xoá");
                        }
                    }, true));
                }
                return a;
            }
        }, focusAt);
    }

    // ----- Tin hẹn giờ -----

    private void scheduledList() {
        JSONArray s = Tn.jsonArray(this, "scheduled");
        List<Act> a = new ArrayList<>();
        for (int i = 0; i < s.length(); i++) {
            final JSONObject o = s.optJSONObject(i);
            if (o == null) continue;
            String label = Tn.display(this, o.optString("address")) + ", lúc " + Tn.whenSpoken(o.optLong("at")) + ": "
                    + cut(o.optString("body"), 80) + ". Chạm đúp để huỷ";
            a.add(new Act(label, new Runnable() {
                public void run() {
                    confirm("Huỷ tin hẹn giờ này?", "Huỷ tin", new Runnable() {
                        public void run() {
                            TnSms.cancelScheduled(ConversationsActivity.this, o.optLong("id"));
                            say("Đã huỷ tin hẹn giờ");
                        }
                    });
                }
            }));
        }
        if (a.isEmpty()) {
            say("Chưa có tin hẹn giờ. Hẹn giờ trong Tùy chọn của một cuộc trò chuyện");
            return;
        }
        showActs("Tin hẹn giờ", a);
    }

    // ----- Sao lưu -----

    private void backup() {
        String name = "TinNhan_SaoLuu_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".json";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(i, REQ_BACKUP);
        } catch (Exception e) {
            say("Máy không hỗ trợ chọn nơi lưu");
        }
    }

    private void restore() {
        if (!needDefault()) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(i, REQ_RESTORE);
        } catch (Exception e) {
            say("Máy không hỗ trợ chọn tệp");
        }
    }

    @Override
    public void onActivityResult(int code, int res, final Intent data) {
        super.onActivityResult(code, res, data);
        if (code == REQ_DEFAULT) {
            updateDefaultBtn();
            reload();
            say(Tn.isDefault(this) ? "Tin nhắn đã là ứng dụng tin nhắn mặc định" : "Chưa đặt làm mặc định");
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        if (code == REQ_BACKUP) {
            say("Đang sao lưu");
            new Thread(new Runnable() {
                public void run() {
                    String msg;
                    try {
                        String json = TnSms.backupJson(ConversationsActivity.this);
                        OutputStream os = getContentResolver().openOutputStream(u);
                        os.write(json.getBytes("UTF-8"));
                        os.close();
                        msg = "Đã sao lưu " + new JSONObject(json).getJSONArray("messages").length() + " tin";
                    } catch (Exception e) {
                        TnInit.log(ConversationsActivity.this, "Sao lưu", TnInit.stack(e), false);
                        msg = "Sao lưu không được";
                    }
                    final String m = msg;
                    h.post(new Runnable() {
                        public void run() { say(m); }
                    });
                }
            }).start();
        } else if (code == REQ_RESTORE) {
            say("Đang khôi phục, vui lòng chờ");
            new Thread(new Runnable() {
                public void run() {
                    String msg;
                    try {
                        InputStream in = getContentResolver().openInputStream(u);
                        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line).append('\n');
                        r.close();
                        int[] n = TnSms.restore(ConversationsActivity.this, sb.toString());
                        msg = "Đã khôi phục " + n[0] + " tin" + (n[1] > 0 ? ", " + n[1] + " tin đã có sẵn" : "");
                    } catch (Exception e) {
                        TnInit.log(ConversationsActivity.this, "Khôi phục", TnInit.stack(e), false);
                        msg = "Tệp không đúng hoặc bị hỏng";
                    }
                    final String m = msg;
                    h.post(new Runnable() {
                        public void run() {
                            say(m);
                            reload();
                        }
                    });
                }
            }).start();
        }
    }



    // ----- Lối tắt (Meridian Launcher hiện thành thao tác nhanh) -----

    private void updateShortcuts() {
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            android.content.pm.ShortcutManager sm = getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) return;
            List<android.content.pm.ShortcutInfo> kept = new ArrayList<>();
            for (android.content.pm.ShortcutInfo existing : sm.getDynamicShortcuts()) {
                if (existing != null && existing.getId() != null && !existing.getId().startsWith("tn_")) {
                    kept.add(existing);
                }
            }
            List<android.content.pm.ShortcutInfo> l = new ArrayList<>();
            int max = Math.min(5, Math.max(0, sm.getMaxShortcutCountPerActivity() - kept.size()));
            if (max <= 0) return;
            l.add(shortcut("tn_soan", "Soạn tin mới", "Soạn tin nhắn mới",
                    TnComponents.threadIntent(this).setAction(Intent.ACTION_VIEW), 0));
            l.add(shortcut("tn_otp", "Sao chép mã OTP", "Sao chép mã OTP mới nhất",
                    TnComponents.conversationsIntent(this).setAction(Intent.ACTION_VIEW).putExtra("do", "otp"), 1));
            l.add(shortcut("tn_tk", "Kiểm tra tài khoản", "Kiểm tra tài khoản điện thoại",
                    TnComponents.conversationsIntent(this).setAction(Intent.ACTION_VIEW).putExtra("do", "ussd"), 2));
            for (TnSms.Conv v : all) {
                if (l.size() >= max) break;
                if (v.category != TnSmart.CAT_PERSONAL) continue;
                Intent i = TnComponents.threadIntent(this).setAction(Intent.ACTION_VIEW)
                        .putExtra("address", v.address).putExtra("thread", v.thread);
                l.add(new android.content.pm.ShortcutInfo.Builder(this, "tn_" + Tn.norm(v.address))
                        .setShortLabel(v.name).setLongLabel("Nhắn tin " + v.name)
                        .setIcon(android.graphics.drawable.Icon.createWithResource(this, getApplicationInfo().icon))
                        .setIntent(i).setRank(l.size()).build());
            }
            kept.addAll(l);
            sm.setDynamicShortcuts(kept);
        } catch (Exception ignored) {
        }
    }

    private android.content.pm.ShortcutInfo shortcut(String id, String shortLabel, String longLabel, Intent i, int rank) {
        return new android.content.pm.ShortcutInfo.Builder(this, id)
                .setShortLabel(shortLabel).setLongLabel(longLabel)
                .setIcon(android.graphics.drawable.Icon.createWithResource(this, getApplicationInfo().icon))
                .setIntent(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).setRank(rank).build();
    }

    @Override
    public void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleDo(i);
    }

    /** Lối tắt trên màn hình chính: sao chép mã OTP mới nhất, kiểm tra tài khoản. */
    private void handleDo(Intent i) {
        String d = i == null ? null : i.getStringExtra("do");
        if (d == null) return;
        i.removeExtra("do");
        if ("otp".equals(d)) {
            new Thread(new Runnable() {
                public void run() {
                    TnSms.Msg found = null;
                    long since = System.currentTimeMillis() - 86400000L;
                    for (TnSms.Msg m : TnSms.recent(ConversationsActivity.this, 80)) {
                        if (m.date < since) break;
                        if (m.incoming() && TnSmart.otp(m.body) != null) {
                            found = m;
                            break;
                        }
                    }
                    final TnSms.Msg f = found;
                    h.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            if (f == null) {
                                String msg = "Không có mã OTP nào trong 24 giờ qua";
                                if (!PluginHostBridge.speak(ConversationsActivity.this, msg, true)) {
                                    android.widget.Toast.makeText(ConversationsActivity.this, msg,
                                            android.widget.Toast.LENGTH_LONG).show();
                                }
                                return;
                            }
                            String code = TnSmart.otp(f.body);
                            TnNotify.copy(ConversationsActivity.this, code);
                            String msg = "Đã sao chép mã " + TnSmart.digits(code) + " của "
                                    + Tn.display(ConversationsActivity.this, f.address);
                            if (!PluginHostBridge.speak(ConversationsActivity.this, msg, true)) {
                                android.widget.Toast.makeText(ConversationsActivity.this, msg,
                                        android.widget.Toast.LENGTH_LONG).show();
                            }
                            moveTaskToBack(true); // quay lại màn hình trước để dán mã
                        }
                    });
                }
            }).start();
        } else if ("ussd".equals(d)) {
            List<String> codes = Tn.list(this, "ussd", USSD_DEFAULT);
            if (codes.isEmpty()) {
                carrierMenu();
                return;
            }
            String[] p = codes.get(0).split("\\|", 2);
            if (p.length == 2) ussd(p[0], p[1]);
        } else if ("inbox".equals(d)) {
            closeModes();
            unreadOnly = false;
            box = TnSmart.CAT_ALL;
            showTab(TAB_MSG);
            applyFilter();
        } else if ("unread".equals(d)) {
            closeModes();
            unreadOnly = true;
            box = TnSmart.CAT_ALL;
            showTab(TAB_MSG);
            applyFilter();
            say("Hộp thư chưa đọc, " + shown.size() + " cuộc trò chuyện");
        } else if ("manage".equals(d)) {
            showTab(TAB_MANAGE);
            say("Quản lý và dọn dẹp");
        } else if ("settings".equals(d)) {
            showTab(TAB_SETTINGS);
            say("Cài đặt Tin nhắn Meridian");
        } else if ("trash".equals(d)) {
            openTrash(true);
        } else if ("blocked".equals(d)) {
            openBlocked(true);
        } else if ("important".equals(d)) {
            openImportant(true);
        } else if ("templates".equals(d)) {
            showTab(TAB_MANAGE);
            manageTemplates();
        } else if ("scheduled".equals(d)) {
            showTab(TAB_MANAGE);
            scheduledList();
        } else if ("aliases".equals(d)) {
            showTab(TAB_MANAGE);
            manageAliases();
        } else if ("backup".equals(d)) {
            showTab(TAB_SETTINGS);
            backup();
        } else if ("restore".equals(d)) {
            showTab(TAB_SETTINGS);
            restore();
        } else if ("box_personal".equals(d) || "box_otp".equals(d) || "box_bank".equals(d)
                || "box_carrier".equals(d) || "box_promo".equals(d)) {
            closeModes();
            unreadOnly = false;
            box = "box_personal".equals(d) ? TnSmart.CAT_PERSONAL
                    : "box_otp".equals(d) ? TnSmart.CAT_OTP
                    : "box_bank".equals(d) ? TnSmart.CAT_BANK
                    : "box_carrier".equals(d) ? TnSmart.CAT_CARRIER
                    : TnSmart.CAT_PROMO;
            showTab(TAB_MSG);
            applyFilter();
            say(TnSmart.CAT_NAMES[box] + ", " + shown.size() + " cuộc trò chuyện");
        }
    }

    // ----- Danh sách -----

    private class Adapter extends BaseAdapter {
        public int getCount() {
            return trashList != null ? trashList.size() : results != null ? results.size() : shown.size();
        }

        public Object getItem(int p) { return p; }

        public long getItemId(int p) { return p; }

        public View getView(final int pos, View cv, ViewGroup parent) {
            Row r = row(cv);
            TextView t = r.text;
            boolean unread = false, isSel = false, failed = false;
            if (trashList == null && results == null && pos < shown.size()) {
                TnSms.Conv v = shown.get(pos);
                unread = v.unread > 0;
                isSel = selectMode && sel.contains(v.thread);
                failed = v.lastFailed;
            }
            ui.styleConversationCard(t, unread, isSel, failed);
            t.setText(rowText(pos));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { clicked(pos); }
            });
            t.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    showActs("Thao tác", rowActs(pos));
                    return true;
                }
            });
            attachActions(t, new Acts() {
                public List<Act> get() { return rowActs(pos); }
            }, 0);
            otpButton(r, null);
            return r.root;
        }
    }
}
