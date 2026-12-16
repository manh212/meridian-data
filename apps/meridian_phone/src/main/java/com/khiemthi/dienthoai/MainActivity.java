package com.khiemthi.dienthoai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Phone app for blind and low-vision users.
 * Top: menu (left), search (middle), more options (right).
 * Bottom: three equal tabs Bàn phím, Cuộc gọi, Danh bạ.
 */
public class MainActivity extends Activity {

    static final String EXTRA_TAB = "tab";
    private static final int TAB_KEYPAD = 0, TAB_CALLS = 1, TAB_CONTACTS = 2, TAB_SETTINGS = 3;
    private static final int REQ_PERMISSIONS = 1, REQ_DIALER = 2, REQ_RESTORE_CALLS = 3, REQ_RESTORE_CONTACTS = 4, REQ_VOICE = 5, REQ_RINGTONE = 6;
    private String ringtoneTargetNumber, ringtoneTargetLabel;

    // Lọc nhật ký cuộc gọi
    private static final int FILTER_ALL = 0, FILTER_OUTGOING = 1, FILTER_INCOMING = 2, FILTER_MISSED = 3, FILTER_REJECTED = 4;
    private static final String[] FILTER_NAMES = {"Tất cả cuộc gọi", "Cuộc gọi đi", "Cuộc gọi đến", "Cuộc gọi nhỡ", "Cuộc gọi bị từ chối"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private final PhoneBackNavigation selectionBack = new PhoneBackNavigation();

    private int tab = TAB_KEYPAD;
    private EditText search;
    private Button[] tabButtons;
    private PhoneAppearance ui;
    private View keypadView, settingsView;
    private LinearLayout callsView, contactsView, settingsBody;
    private TextView brandView;
    private Button moreButton, callFilterButton;
    private TextView callsEmpty, contactsEmpty;
    private ListView callsList, contactsList;

    // Bàn phím
    private EditText numberField;
    private TextView numberInfo;
    private ScrollView suggestionScroll;
    private LinearLayout suggestionRow;
    private View keypadSpacer;
    private Button newContactButton;
    private final DialSuggestions dialSuggestions = new DialSuggestions();
    private LinearLayout simRow;
    private boolean cleaning;

    // Dữ liệu
    private static final int CALL_WINDOW = 3000;
    private static final class CallPage extends ArrayList<CallEntry> {
        boolean older, unavailable;
    }
    private CallPage allCalls = new CallPage();
    private boolean callRemovalBusy;
    private List<Contact> allContacts = new ArrayList<>();
    private List<PhoneSearch.Contact<Contact>> searchContacts = Collections.emptyList();
    private final List<ContactResult> shownCallContacts = new ArrayList<>();
    private String historySearch;
    private String appliedQuery = "";

    private static final class ContactResult {
        final Contact contact;
        final List<String> numbers;

        ContactResult(Contact contact, List<String> numbers) {
            this.contact = contact;
            this.numbers = numbers;
        }
    }
    private final Map<String, String> nameByNumber = new HashMap<>();
    private final List<CallEntry> shownCalls = new ArrayList<>();
    private final List<Contact> shownContacts = new ArrayList<>();
    private RowAdapter callsAdapter, contactsAdapter;
    private int callFilter = FILTER_ALL;
    private boolean newestFirst = true;
    private boolean callSelectMode, contactSelectMode;
    private final Map<Long, Set<Long>> selectedCallGroups = new HashMap<>();
    private final Set<Long> selectedCallIds = selectedCallGroups.keySet();
    private final Set<Long> selectedContactIds = new LinkedHashSet<>();
    private ContentObserver observer;
    private boolean initialLoad = true;
    private boolean observingContacts;
    private boolean observingCalls;
    private final Runnable reloadContacts = this::refreshAll;

    static final class CallEntry {
        String searchName = "", searchNote = "";
        PhoneSearch.Number searchNumber;
        long id; String number = ""; String name = ""; String note = ""; int type; long date; long duration;
        boolean isRead = true; int unreadMissedCount = 0;
        int groupCount = 1; boolean groupSameType = true; final List<Long> groupIds = new ArrayList<>();
        final List<CallEntry> groupEntries = new ArrayList<>();
    }

    static final class Contact {
        long id; String lookup = ""; String name = ""; final List<String> numbers = new ArrayList<>();
        int sources;                                                    // SOURCE_PHONE | SOURCE_SIM | SOURCE_GOOGLE | SOURCE_OTHER
        final List<Long> ids = new ArrayList<>();                       // every phone contact merged into this one
        final List<Messengers.Link> links = new ArrayList<>();          // Zalo / Telegram actions
    }

    private final Map<String, Contact> contactByNumber = new HashMap<>();

    // ===================== KHỞI TẠO =====================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(savedInstanceState);
        try { setTaskDescription(new android.app.ActivityManager.TaskDescription("Điện thoại Meridian")); } catch (Throwable ignored) {}
        ui = new PhoneAppearance(this);
        prefs = getSharedPreferences("phone", MODE_PRIVATE);
        FakeTalk.restoreBeeps(this);   // sounds silenced by a fake call that was cut off
        callFilter = prefs.getInt("call_filter", FILTER_ALL);
        newestFirst = prefs.getBoolean("newest_first", true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        // Android 15 vẽ tràn dưới thanh trạng thái và thanh điều hướng: chừa chỗ cho hàng trên và hàng thẻ dưới
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                top = bars.top; bottom = bars.bottom; left = bars.left; right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop(); bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft(); right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });

        root.addView(topBar());
        FrameLayout content = new FrameLayout(this);
        keypadView = keypad();
        callsView = listPage(true);
        contactsView = listPage(false);
        settingsView = settingsTab();
        content.addView(keypadView);
        content.addView(callsView);
        content.addView(contactsView);
        content.addView(settingsView);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(bottomTabs());
        setContentView(root);
        ui.applyWindowBars(this, false);
        root.requestApplyInsets();

        int initialTab = savedInstanceState != null ? savedInstanceState.getInt("tab", TAB_KEYPAD) : TAB_KEYPAD;
        selectTab(initialTab, false);
        handleDialIntent(getIntent());
        background.execute(() -> {
            try { MissedCalls.update(getApplicationContext()); } catch (Throwable ignored) {}
        });
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (isFinishing() || isDestroyed()) return;
        PhoneBackNavigation.dispatch(isSelectModeForTab(), () -> exitSelectMode(true), super::onBackPressed);
    }

    private void updateSelectionBack() {
        selectionBack.update(isSelectModeForTab(), () -> PhonePlatformBack.register(this, this::onBackPressed));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", tab);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDialIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildSimRow();
        if (settingsBody != null) renderSettingsTab();
        if (initialLoad || observingContacts != granted(Manifest.permission.READ_CONTACTS)
                || observingCalls != granted(Manifest.permission.READ_CALL_LOG)) {
            initialLoad = false;
            refreshAll();
        }
        updateNumberInfo();
        maybeShowAfterCall();
    }

    @Override
    protected void onDestroy() {
        selectionBack.clear();
        CallRecordings.stop();
        if (observer != null) getContentResolver().unregisterContentObserver(observer);
        main.removeCallbacksAndMessages(null);
        background.shutdownNow();
        super.onDestroy();
    }

    /** Another app tapped a phone number: put it on the keypad, ready to call. */
    private void handleDialIntent(Intent intent) {
        if (intent == null) return;
        String extraTab = intent.getStringExtra(EXTRA_TAB);
        if (extraTab != null && !extraTab.trim().isEmpty()) {
            intent.removeExtra(EXTRA_TAB);
            switch (extraTab.trim().toLowerCase(Locale.ROOT)) {
                case "keypad":
                    selectTab(TAB_KEYPAD, true);
                    return;
                case "missed":
                    callFilter = FILTER_MISSED;
                    prefs.edit().putInt("call_filter", callFilter).apply();
                    applyFilters();
                    selectTab(TAB_CALLS, true);
                    return;
                case "calls":
                    selectTab(TAB_CALLS, true);
                    return;
                case "contacts":
                    selectTab(TAB_CONTACTS, true);
                    return;
                case "settings":
                    selectTab(TAB_SETTINGS, true);
                    return;
            }
        }
        String action = intent.getAction();
        if (CallbackAlarm.ACTION_CALL.equals(action)) {
            intent.setAction(null);
            String cbNumber = CallbackAlarm.takeCall(this, intent);
            if (cbNumber != null && !cbNumber.isEmpty()) {
                CallbackAlarm.cancel(this, cbNumber);
                callChoosingSim(cbNumber);
            }
            return;
        }
        if (AfterCall.ACTION_SHOW.equals(action)) {
            intent.setAction(null);
            maybeShowAfterCall();
            return;
        }
        String extraNumber = intent.getStringExtra(MissedCalls.EXTRA_NUMBER);
        if (MissedCalls.ACTION_SHOW.equals(action)) {
            // tapping the missed-call notification: open the call log showing missed calls
            intent.setAction(null);
            callFilter = FILTER_MISSED;
            prefs.edit().putInt("call_filter", callFilter).apply();
            applyFilters();
            selectTab(TAB_CALLS, true);
            return;
        }
        if (MissedCalls.ACTION_SPEED.equals(action)) { intent.setAction(null); main.post(this::showSpeedDials); return; }
        if (MissedCalls.ACTION_CALL_BACK.equals(action) && extraNumber != null) {
            intent.setAction(null);
            MissedCalls.clear(this);
            main.post(() -> callChoosingSim(extraNumber));
            return;
        }
        if (MissedCalls.ACTION_SMS.equals(action) && extraNumber != null) { intent.setAction(null); MissedCalls.clear(this); sms(extraNumber); return; }
        if (intent.getData() == null) return;
        if (!"tel".equals(intent.getData().getScheme())) return;
        String number = PhoneNumbers.clean(Uri.decode(intent.getData().getSchemeSpecificPart()));
        if (number.isEmpty()) return;
        selectTab(TAB_KEYPAD, false);
        numberField.setText(number);
        numberField.setSelection(number.length());
    }

    // ===================== GIAO DIỆN =====================

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    private Button button(String text, String description, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setContentDescription(description);
        b.setOnClickListener(click);
        b.setMinHeight(dp(56));
        return b;
    }

    private View topBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(6));

        brandView = new TextView(this);
        brandView.setText("MERIDIAN");
        brandView.setTextSize(13);
        brandView.setLetterSpacing(0.16f);
        brandView.setTextColor(ui.green);
        brandView.setTypeface(null, Typeface.BOLD);
        ui.decorative(brandView);

        search = new EditText(this);
        search.setHint("Tìm kiếm tên hoặc số");
        search.setSingleLine(true);
        search.setContentDescription("Tìm kiếm tên hoặc số điện thoại");
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        ui.styleEditText(search);
        search.addTextChangedListener(new SimpleWatcher(() -> {
            if (!search.getText().toString().trim().equals(historySearch)) historySearch = null;
            applyFilters();
        }));

        moreButton = button("⋮", "Tùy chọn khác", v -> showMoreOptions());
        ui.styleSoftButton(moreButton);
        moreButton.setTextSize(20);
        moreButton.setPadding(dp(10), dp(6), dp(10), dp(6));

        bar.addView(brandView, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -2, 1f);
        slp.rightMargin = dp(8);
        bar.addView(search, slp);
        bar.addView(moreButton, new LinearLayout.LayoutParams(dp(52), dp(48)));
        return bar;
    }

    private View bottomTabs() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(ui.surface);
        View divider = new View(this);
        divider.setBackgroundColor(ui.line);
        ui.decorative(divider);
        wrap.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));

        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        String[] names = {"Bàn phím", "Cuộc gọi", "Danh bạ", "Cài đặt"};
        tabButtons = new Button[4];
        for (int i = 0; i < 4; i++) {
            final int which = i;
            tabButtons[i] = button(names[i], names[i], v -> selectTab(which, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            bar.addView(tabButtons[i], lp);
        }
        wrap.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private void selectTab(int which, boolean announce) {
        if (which < 0 || which > 3) which = TAB_KEYPAD;
        if (tab != which) exitSelectMode(false);
        tab = which;
        keypadView.setVisibility(tab == TAB_KEYPAD ? View.VISIBLE : View.GONE);
        callsView.setVisibility(tab == TAB_CALLS ? View.VISIBLE : View.GONE);
        contactsView.setVisibility(tab == TAB_CONTACTS ? View.VISIBLE : View.GONE);
        settingsView.setVisibility(tab == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        boolean showSearch = tab == TAB_CALLS || tab == TAB_CONTACTS;
        search.setVisibility(showSearch ? View.VISIBLE : View.GONE);
        brandView.setVisibility(showSearch ? View.GONE : View.VISIBLE);
        moreButton.setVisibility(tab == TAB_SETTINGS ? View.GONE : View.VISIBLE);

        if (tab == TAB_SETTINGS) renderSettingsTab();

        String[] names = {"Bàn phím", "Cuộc gọi", "Danh bạ", "Cài đặt"};
        for (int i = 0; i < 4; i++) {
            boolean on = i == tab;
            tabButtons[i].setSelected(on);
            ui.styleTab(tabButtons[i], on);
            tabButtons[i].setContentDescription(names[i] + (on ? ", đang chọn" : ""));
        }
        if (tab == TAB_CALLS && prefs != null) MissedCalls.clear(getApplicationContext());
        if (announce) {
            String text = names[tab];
            if (tab == TAB_CALLS) text += ", " + callsCountText() + ", " + FILTER_NAMES[callFilter].toLowerCase(Locale.ROOT);
            if (tab == TAB_CONTACTS) text += ", " + shownContacts.size() + " liên hệ";
            announce(text);
        }
    }

    private void announce(String text) {
        View v = findViewById(android.R.id.content);
        PhoneHost.speak(this, v, text, true);
    }

    // ===================== BÀN PHÍM T9 =====================

    private View keypad() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(8), 0, dp(8), dp(4));

        numberField = new EditText(this);
        numberField.setTextSize(26);
        numberField.setTextColor(ui.ink);
        numberField.setHintTextColor(ui.secondary);
        numberField.setGravity(Gravity.CENTER);
        numberField.setSingleLine(true);
        numberField.setHint("Nhập số điện thoại");
        numberField.setInputType(InputType.TYPE_CLASS_PHONE);
        // bàn phím T9 bên dưới thay cho bàn phím hệ thống; nhấn giữ ô này để đọc số bằng giọng nói
        numberField.setShowSoftInputOnFocus(false);
        numberField.setOnLongClickListener(v -> { voiceFill(); return true; });
        numberField.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Nhập số bằng giọng nói"));
            }
        });
        numberField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (cleaning) return;
                String raw = s.toString();
                String clean = PhoneNumbers.extract(raw);
                if (!raw.equals(clean)) {
                    // Nếu dán cả đoạn tin nhắn có lẫn nhiều chữ/số, tự tách đúng số điện thoại hợp lệ
                    List<PastedNumbers.Candidate> pasted = raw.length() > clean.length() + 2
                            ? PastedNumbers.find(raw) : java.util.Collections.emptyList();
                    if (pasted.size() == 1) {
                        clean = pasted.get(0).number;
                    } else if (pasted.size() > 1) {
                        cleaning = true;
                        s.replace(0, s.length(), "");
                        cleaning = false;
                        choosePastedNumber(pasted);
                        updateNumberInfo();
                        return;
                    }
                    cleaning = true;
                    s.replace(0, s.length(), clean);
                    cleaning = false;
                }
                updateNumberInfo();
            }
        });
        page.addView(numberField, new LinearLayout.LayoutParams(-1, -2));

        numberInfo = new TextView(this);
        numberInfo.setGravity(Gravity.CENTER);
        numberInfo.setTextSize(16);
        numberInfo.setTextColor(ui.secondary);
        numberInfo.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(numberInfo, new LinearLayout.LayoutParams(-1, -2));

        suggestionScroll = new ScrollView(this);
        suggestionScroll.setVisibility(View.GONE);
        suggestionRow = new LinearLayout(this);
        suggestionRow.setOrientation(LinearLayout.VERTICAL);
        suggestionRow.setPadding(0, dp(2), 0, dp(4));
        suggestionScroll.addView(suggestionRow, new FrameLayout.LayoutParams(-1, -2));
        page.addView(suggestionScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        keypadSpacer = new View(this);
        page.addView(keypadSpacer, new LinearLayout.LayoutParams(-1, 0, 0.35f));

        newContactButton = button("＋ Tạo liên hệ mới", "Tạo liên hệ mới với số này", v -> addContact(numberField.getText().toString()));
        ui.styleSoftButton(newContactButton);
        newContactButton.setTextSize(15);
        newContactButton.setVisibility(View.GONE);
        page.addView(newContactButton, new LinearLayout.LayoutParams(-1, -2));

        String[][] keys = {{"1", ""}, {"2", "ABC"}, {"3", "DEF"}, {"4", "GHI"}, {"5", "JKL"}, {"6", "MNO"},
                {"7", "PQRS"}, {"8", "TUV"}, {"9", "WXYZ"}, {"*", ""}, {"0", "+"}, {"#", ""}};
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 3; c++) {
                String[] k = keys[r * 3 + c];
                row.addView(key(k[0], k[1]), new LinearLayout.LayoutParams(0, -1, 1f));
            }
            grid.addView(row, new LinearLayout.LayoutParams(-1, dp(56)));
        }
        page.addView(grid, new LinearLayout.LayoutParams(-1, -2));

        simRow = new LinearLayout(this);
        page.addView(simRow, new LinearLayout.LayoutParams(-1, dp(60)));
        buildSimRow();
        return page;
    }

    private Button key(final String digit, String letters) {
        String spoken = digit.equals("*") ? "Sao" : digit.equals("#") ? "Thăng" : digit;
        Button b = button(letters.isEmpty() ? digit : digit + "\n" + letters, spoken, null);
        KeyTouch.attach(b, () -> {
            KeyEffects.play(b, digit.charAt(0), true);
            // Một chạm: không nhấn giữ được, nên "00" ở đầu số thành dấu cộng (ở giữa hay cuối số vẫn là 00)
            if (digit.equals("0") && KeyTouch.oneTouch(this) && zerosToPlus()) { announce("Cộng"); return; }
            type(digit);
            String say = KeyEcho.text(Prefs.integer(this, Prefs.KEY_ECHO), digit.charAt(0), numberField.getText().toString());
            if (!say.isEmpty()) announce(say);
        });
        ui.styleKey(b);
        b.setTextSize(21);
        if (digit.equals("0")) {
            b.setContentDescription("0. Nhấn giữ để nhập dấu cộng");
            b.setOnLongClickListener(v -> { type("+"); announce("Cộng"); return true; });
        }
        return b;
    }

    /** The field holds only "0" before the cursor: a second 0 there makes "+" instead of "00". */
    private boolean zerosToPlus() {
        int start = Math.max(numberField.getSelectionStart(), 0), end = Math.max(numberField.getSelectionEnd(), 0);
        String before = numberField.getText().toString().substring(0, Math.min(start, end));
        if (!PhoneNumbers.zerosMakePlus(before)) return false;
        numberField.getText().replace(0, Math.max(start, end), "+");
        return true;
    }

    private void type(String s) {
        int start = Math.max(numberField.getSelectionStart(), 0), end = Math.max(numberField.getSelectionEnd(), 0);
        Editable text = numberField.getText();
        text.replace(Math.min(start, end), Math.max(start, end), s);
    }

    private void backspace() {
        Editable text = numberField.getText();
        int start = numberField.getSelectionStart(), end = numberField.getSelectionEnd();
        if (start < 0) start = end = text.length();
        if (start != end) { text.delete(Math.min(start, end), Math.max(start, end)); return; }
        if (start == 0) {
            if (text.length() == 0) { announce("Chưa có số"); return; }
            start = end = text.length();
        }
        char removed = text.charAt(start - 1);
        text.delete(start - 1, start);
        announce("Xóa " + (removed == '*' ? "sao" : removed == '#' ? "thăng" : removed == '+' ? "cộng" : String.valueOf(removed)));
    }

    private void updateNumberInfo() {
        String number = numberField.getText().toString();
        String digits = number.replaceAll("[^0-9]", "");
        boolean known = nameByNumber.containsKey(PhoneNumbers.key(number));
        if (newContactButton != null) newContactButton.setVisibility(digits.length() >= 3 && !known && !SpeedDial.isKey(number) ? View.VISIBLE : View.GONE);
        if (number.isEmpty()) { numberInfo.setText(""); return; }
        SpeedDial.Entry speed = SpeedDial.get(this, number);
        if (speed != null) { numberInfo.setText("Phím tắt nhanh " + speed.key + ": " + speed.label()); return; }
        String name = nameByNumber.get(PhoneNumbers.key(number));
        if (name == null || name.isEmpty()) name = CallerNotes.get(this, number);
        String origin = PhoneNumbers.origin(number);
        StringBuilder info = new StringBuilder();
        if (name != null && !name.isEmpty()) info.append(name);
        if (!origin.isEmpty()) info.append(info.length() > 0 ? " · " : "").append(origin);
        numberInfo.setText(info.toString());
        updateDialSuggestions(number);
    }

    private void updateDialSuggestions(String entered) {
        if (suggestionRow == null || suggestionScroll == null) return;
        suggestionRow.removeAllViews();
        if (!Prefs.bool(this, Prefs.DIAL_SUGGESTIONS) || entered == null || entered.isEmpty()) {
            suggestionScroll.setVisibility(View.GONE);
            if (keypadSpacer != null) keypadSpacer.setVisibility(View.VISIBLE);
            return;
        }
        List<DialSuggestions.Entry> matches = dialSuggestions.find(entered, 6);
        if (matches.isEmpty()) {
            suggestionScroll.setVisibility(View.GONE);
            if (keypadSpacer != null) keypadSpacer.setVisibility(View.VISIBLE);
            return;
        }
        for (DialSuggestions.Entry match : matches) {
            String pretty = PhoneNumbers.pretty(match.number);
            boolean hasName = !match.name.isEmpty() && !match.name.equals(pretty);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(ui.cardDrawable(false));
            card.setPadding(dp(12), dp(8), dp(12), dp(8));
            card.setClickable(true);
            card.setFocusable(true);

            TextView title = new TextView(this);
            title.setText(hasName ? match.name : pretty);
            title.setTextSize(17);
            title.setTypeface(null, Typeface.BOLD);
            title.setTextColor(ui.ink);
            card.addView(title);

            if (hasName) {
                TextView sub = new TextView(this);
                sub.setText(pretty);
                sub.setTextSize(14);
                sub.setTextColor(ui.secondary);
                card.addView(sub);
            }

            String spoken = hasName
                    ? match.name + ". Số " + PhoneNumbers.spoken(match.number)
                    : PhoneNumbers.spoken(match.number);
            card.setContentDescription(spoken);

            CallEntry fallbackEntry = match.contact == null ? match.callEntry : null;
            if (match.contact == null && fallbackEntry == null) {
                fallbackEntry = new CallEntry();
                fallbackEntry.number = match.number;
                fallbackEntry.name = match.name;
            }
            final CallEntry actionEntry = fallbackEntry;
            card.setAccessibilityDelegate(rowActions(actionEntry, match.contact));
            card.setOnClickListener(v -> callFromSuggestion(match));
            card.setOnLongClickListener(v -> {
                if (match.contact != null) showContactActions(match.contact);
                else showCallActions(actionEntry);
                return true;
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(4);
            suggestionRow.addView(card, lp);
        }
        suggestionScroll.setVisibility(View.VISIBLE);
        if (keypadSpacer != null) keypadSpacer.setVisibility(View.GONE);
    }

    private void callFromSuggestion(DialSuggestions.Entry match) {
        String target = match.number;
        String spokenTarget = !match.name.isEmpty() ? match.name : display(target);
        Runnable proceed = () -> {
            callChoosingSim(target);
            prefs.edit().putString("last_dialed", target).apply();
            if (!Prefs.bool(this, Prefs.KEEP_DIAL_NUMBER)) numberField.setText("");
        };
        if (Prefs.bool(this, Prefs.CONFIRM_DIAL)) {
            new AlertDialog.Builder(this)
                    .setTitle("Xác nhận gọi")
                    .setMessage("Gọi " + spokenTarget + "?")
                    .setPositiveButton("Gọi", (d, w) -> proceed.run())
                    .setNegativeButton("Hủy", null)
                    .show();
            return;
        }
        proceed.run();
    }

    private void choosePastedNumber(List<PastedNumbers.Candidate> candidates) {
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            PastedNumbers.Candidate c = candidates.get(i);
            String pretty = PhoneNumbers.pretty(c.number);
            labels[i] = c.context.isEmpty() || c.context.equals(c.number) ? pretty : pretty + " · " + c.context;
        }
        new AlertDialog.Builder(this)
                .setTitle("Chọn số vừa dán")
                .setItems(labels, (d, w) -> {
                    String num = candidates.get(w).number;
                    cleaning = true;
                    numberField.setText(num);
                    numberField.setSelection(num.length());
                    cleaning = false;
                    updateNumberInfo();
                    announce("Đã điền " + display(num));
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    /** Row between the keypad and the tabs: one call button per SIM with its network, and Xóa under "#". */
    private void buildSimRow() {
        if (simRow == null) return;
        simRow.removeAllViews();
        List<SimCards.Sim> sims = SimCards.list(this);
        if (sims.size() >= 2) {
            for (int i = 0; i < 2; i++) {
                SimCards.Sim sim = sims.get(i);
                simRow.addView(callButton(sim.label(true), sim), new LinearLayout.LayoutParams(0, -1, 1f));
            }
        } else {
            SimCards.Sim sim = sims.isEmpty() ? null : sims.get(0);
            String label = sim == null ? "Gọi" : sim.label(false);
            simRow.addView(callButton(label, sim), new LinearLayout.LayoutParams(0, -1, 2f));
        }
        Button erase = button("⌫ Xóa", "Xóa lùi. Nhấn giữ để xóa hết", v -> backspace());
        ui.styleSoftButton(erase);
        erase.setTextSize(17);
        erase.setOnLongClickListener(v -> { numberField.setText(""); announce("Đã xóa hết số"); return true; });
        simRow.addView(erase, new LinearLayout.LayoutParams(0, -1, 1f));
    }

    private Button callButton(String label, SimCards.Sim sim) {
        Button b = button("📞 " + label, label, v -> callFromKeypad(sim));
        ui.styleButton(b, true);
        b.setTextSize(17);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        b.setLayoutParams(lp);
        return b;
    }

    private void callFromKeypad(SimCards.Sim sim) {
        String number = PhoneNumbers.clean(numberField.getText().toString());
        if (number.isEmpty()) {
            // giống điện thoại thông thường: bấm gọi khi chưa có số thì đưa số vừa gọi gần nhất lên
            String last = prefs.getString("last_dialed", "");
            if (!last.isEmpty()) {
                numberField.setText(last);
                numberField.setSelection(last.length());
                announce("Số vừa gọi: " + display(last) + ". Bấm gọi lần nữa để gọi.");
                return;
            }
            for (CallEntry c : allCalls) {
                if (c.type == CallLog.Calls.OUTGOING_TYPE && !c.number.isEmpty()) {
                    numberField.setText(c.number);
                    numberField.setSelection(c.number.length());
                    announce("Số vừa gọi: " + display(c.number) + ". Bấm gọi lần nữa để gọi.");
                    return;
                }
            }
            announce("Chưa có số điện thoại");
            return;
        }
        SpeedDial.Entry speed = SpeedDial.get(this, number);
        String target = speed != null ? speed.number : number;
        String spokenTarget = speed != null
                ? (speed.name.isEmpty() ? PhoneNumbers.spoken(speed.number) : speed.name)
                : display(target);
        Runnable proceed = () -> {
            if (speed != null) announce("Gọi nhanh " + spokenTarget);
            if (call(target, sim)) {
                prefs.edit().putString("last_dialed", target).apply();
                if (!Prefs.bool(this, Prefs.KEEP_DIAL_NUMBER)) numberField.setText("");
            }
        };
        if (Prefs.bool(this, Prefs.CONFIRM_DIAL)) {
            new AlertDialog.Builder(this)
                    .setTitle("Xác nhận gọi")
                    .setMessage("Gọi " + spokenTarget + "?")
                    .setPositiveButton("Gọi", (d, w) -> proceed.run())
                    .setNegativeButton("Hủy", null)
                    .show();
            return;
        }
        proceed.run();
    }

    private boolean call(String number, SimCards.Sim sim) {
        if (BlockList.isBlocked(this, number)) {
            announce("Số " + PhoneNumbers.spoken(number) + " đang bị chặn. Bỏ chặn trong Cài đặt cuộc gọi, Chặn cuộc gọi.");
            return false;
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            announce("Chưa cấp quyền gọi điện cho Meridian.");
            return false;
        }
        try {
            SimCards.call(this, number, sim);
            return true;
        } catch (Exception e) {
            announce("Không gọi được: " + e.getMessage());
            return false;
        }
    }

    /** Asks which SIM to use when there are two, then calls. */
    private void callChoosingSim(String number) {
        List<SimCards.Sim> sims = SimCards.list(this);
        if (sims.size() < 2) { call(number, sims.isEmpty() ? null : sims.get(0)); return; }
        SimCards.Sim fixed = SimCards.fixed(this, sims);
        if (fixed != null) { call(number, fixed); return; }
        String[] labels = {sims.get(0).label(true), sims.get(1).label(true)};
        new AlertDialog.Builder(this).setTitle("Gọi " + display(number))
                .setItems(labels, (d, w) -> call(number, sims.get(w)))
                .setNegativeButton("Hủy", null).show();
    }

    // ===================== DANH SÁCH: CUỘC GỌI VÀ DANH BẠ =====================

    private LinearLayout listPage(boolean calls) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(12), dp(4), dp(12), dp(4));
        if (calls) {
            callFilterButton = new Button(this);
            ui.styleCardButton(callFilterButton);
            callFilterButton.setOnClickListener(v -> showCallFilterDropdown());
            updateCallFilterLabel();
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
            flp.bottomMargin = dp(8);
            page.addView(callFilterButton, flp);
        }
        TextView empty = new TextView(this);
        empty.setTextSize(17);
        empty.setTextColor(ui.secondary);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(16), dp(24), dp(16), dp(24));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        RowAdapter adapter = new RowAdapter(calls);
        list.setAdapter(adapter);
        list.setItemsCanFocus(true);
        page.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        if (calls) { callsEmpty = empty; callsList = list; callsAdapter = adapter; }
        else { contactsEmpty = empty; contactsList = list; contactsAdapter = adapter; }
        return page;
    }

    private void updateCallFilterLabel() {
        if (callFilterButton == null) return;
        int idx = Math.max(0, Math.min(FILTER_NAMES.length - 1, callFilter));
        callFilterButton.setText("Lọc: " + FILTER_NAMES[idx] + " ▾");
        callFilterButton.setContentDescription("Lọc cuộc gọi, đang chọn " + FILTER_NAMES[idx] + ", hộp thả xuống");
    }

    private void showCallFilterDropdown() {
        String[] display = FILTER_NAMES.clone();
        int cur = Math.max(0, Math.min(display.length - 1, callFilter));
        display[cur] = display[cur] + " — đang chọn";
        ui.dialog().setTitle("Lọc cuộc gọi")
                .setSingleChoiceItems(display, cur, (d, which) -> {
                    callFilter = which;
                    prefs.edit().putInt("call_filter", which).apply();
                    updateCallFilterLabel();
                    applyFilters();
                    d.dismiss();
                    announce(FILTER_NAMES[which] + ", " + callsCountText());
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    // ===================== TAB CÀI ĐẶT =====================

    private View settingsTab() {
        ScrollView scroll = new ScrollView(this);
        settingsBody = new LinearLayout(this);
        settingsBody.setOrientation(LinearLayout.VERTICAL);
        settingsBody.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(settingsBody, new FrameLayout.LayoutParams(-1, -2));
        return scroll;
    }

    private void renderSettingsTab() {
        if (settingsBody == null) return;
        settingsBody.removeAllViews();

        TextView title = new TextView(this);
        title.setText("Cài đặt");
        ui.styleHeading(title);
        title.setPadding(dp(4), dp(4), dp(4), dp(12));
        settingsBody.addView(title);

        boolean needDialer = !SettingsActivity.isDefaultDialer(this);
        boolean needFullScreen = !PhoneHost.canUseFullScreenIntent(this);
        if (needDialer || needFullScreen) {
            addSettingsSection("Thiết lập hệ thống");
            if (needDialer) {
                addSettingsItem("Đặt làm ứng dụng Điện thoại mặc định", () -> SettingsActivity.requestDefaultDialer(this, REQ_DIALER));
            }
            if (needFullScreen) {
                addSettingsItem("Cấp quyền hiện cuộc gọi toàn màn hình", () -> {
                    if (!PhoneHost.requestFullScreenIntentPermission(this)) announce("Không mở được trang cấp quyền toàn màn hình");
                });
            }
        }

        addSettingsSection("Điện thoại");
        addSettingsItem("Âm thanh, đọc tên và phản hồi", () -> SettingsActivity.open(this, SettingsActivity.GENERAL));
        addSettingsItem("Bàn phím và phím tắt nhanh", () -> SettingsActivity.open(this, SettingsActivity.SPEED));
        addSettingsItem("Cuộc gọi, chặn số và SIM", () -> SettingsActivity.open(this, SettingsActivity.CALL));

        List<FakeCalls.Call> fakes = FakeCalls.saved(this);
        int activeFakes = 0;
        for (FakeCalls.Call f : fakes) if (f.on) activeFakes++;
        String fakeSummary = FakeCalls.isReady(this)
                ? "Đang bật" + (fakes.isEmpty() ? "" : " · " + fakes.size() + " kịch bản, " + activeFakes + " đang hẹn")
                : "Đang tắt";
        addSettingsItem("Cuộc gọi giả: " + fakeSummary, () -> { if (ReaderAccess.allow(this)) SettingsActivity.open(this, SettingsActivity.FAKE); });

        addSettingsSection("Tiện ích và dữ liệu");
        addSettingsItem("Ghi âm cuộc gọi (Mở Ghi âm Meridian)", () -> {
            if (!MeridianRecorderBridge.openRecorderApp(this)) {
                announce("Hãy cài Ghi âm Meridian trong Cửa hàng Meridian để quản lý bản ghi âm cuộc gọi.");
            }
        });
        addSettingsItem("Khẩn cấp SOS", () -> startActivity(new Intent(this, SosActivity.class)));
        addSettingsItem("Sao lưu và khôi phục", this::showBackup);
        addSettingsItem("Hướng dẫn sử dụng", this::showHelp);
    }

    private void addSettingsSection(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        ui.styleSection(t);
        settingsBody.addView(t);
    }

    private void addSettingsItem(String label, Runnable click) {
        Button b = new Button(this);
        b.setText(label);
        ui.styleCardButton(b);
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        settingsBody.addView(b, lp);
    }

    /** Rows: name or number and details on the left (tap for all actions), a "Gọi" button on the right. */
    private final class RowAdapter extends BaseAdapter {
        final boolean calls;
        RowAdapter(boolean calls) { this.calls = calls; }
        @Override public int getCount() {
            return calls ? shownCalls.size() + displayedContactResultCount() : shownContacts.size();
        }
        @Override public Object getItem(int i) {
            if (!calls) return shownContacts.get(i);
            return i < shownCalls.size() ? shownCalls.get(i) : shownCallContacts.get(i - shownCalls.size());
        }
        @Override public long getItemId(int i) {
            Object item = getItem(i);
            if (item instanceof CallEntry) return ((CallEntry) item).id;
            return item instanceof ContactResult ? ~((ContactResult) item).contact.id : ((Contact) item).id;
        }
        @Override public boolean hasStableIds() { return true; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }   // the parts of the row are buttons of their own
        @Override public View getView(int i, View convert, ViewGroup parent) {
            LinearLayout row, textPart;
            TextView title, detail;
            Button callNow;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                textPart = (LinearLayout) row.getChildAt(0);
                title = (TextView) textPart.getChildAt(0);
                detail = (TextView) textPart.getChildAt(1);
                callNow = (Button) row.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(ui.cardDrawable(false));
                row.setPadding(dp(4), dp(4), dp(8), dp(4));
                textPart = new LinearLayout(MainActivity.this);
                textPart.setOrientation(LinearLayout.VERTICAL);
                textPart.setPadding(dp(12), dp(10), dp(8), dp(10));
                textPart.setMinimumHeight(dp(60));
                textPart.setClickable(true);
                textPart.setFocusable(true);
                title = new TextView(MainActivity.this);
                title.setTextSize(18);
                title.setTypeface(null, Typeface.BOLD);
                title.setTextColor(ui.ink);
                detail = new TextView(MainActivity.this);
                detail.setTextSize(14);
                detail.setTextColor(ui.secondary);
                textPart.addView(title);
                textPart.addView(detail);
                callNow = button("Gọi", "Gọi", null);
                ui.styleButton(callNow, true);
                callNow.setTextSize(15);
                row.addView(textPart, new LinearLayout.LayoutParams(0, -2, 1f));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(84), dp(48));
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(callNow, lp);
            }
            String top, bottom, spoken, who;
            final String number;
            Object item = getItem(i);
            boolean historyRow = item instanceof CallEntry;
            if (historyRow) {
                CallEntry c = (CallEntry) item;
                String labelName = !c.name.isEmpty() ? c.name : c.note;
                who = labelName.isEmpty() ? display(c.number) : labelName;
                String origin = PhoneNumbers.origin(c.number);
                StringBuilder d = new StringBuilder();
                if (c.unreadMissedCount > 0) {
                    d.append(c.unreadMissedCount).append(" cuộc gọi chưa đọc · ");
                }
                if (c.groupCount > 1) {
                    if (c.groupSameType) {
                        d.append(c.groupCount).append(" ").append(typeName(c.type).toLowerCase(Locale.ROOT))
                                .append(" · gần nhất ").append(when(c.date));
                    } else {
                        d.append(c.groupCount).append(" cuộc gọi · gần nhất ")
                                .append(typeName(c.type).toLowerCase(Locale.ROOT)).append(" ").append(when(c.date));
                    }
                } else {
                    d.append(typeName(c.type)).append(" · ").append(when(c.date));
                    if (c.duration > 0) d.append(" · ").append(PhoneNumbers.duration(c.duration));
                }
                if (!labelName.isEmpty()) d.append(" · ").append(PhoneNumbers.pretty(c.number));
                if (!origin.isEmpty()) d.append(" · ").append(origin);
                top = who;
                bottom = d.toString();
                String spokenWho = labelName.isEmpty() ? PhoneNumbers.spoken(c.number) : labelName;
                String unreadPrefix = c.unreadMissedCount > 0 ? c.unreadMissedCount + " cuộc gọi chưa đọc, " : "";
                if (c.groupCount > 1) {
                    spoken = spokenWho + ", " + unreadPrefix
                            + (c.groupSameType ? c.groupCount + " " + typeName(c.type).toLowerCase(Locale.ROOT) : c.groupCount + " cuộc gọi")
                            + ", gần nhất " + (!c.groupSameType ? typeName(c.type).toLowerCase(Locale.ROOT) + " " : "") + when(c.date)
                            + (!labelName.isEmpty() ? ". Số " + PhoneNumbers.spoken(c.number) : "")
                            + (origin.isEmpty() ? "" : ". " + origin);
                } else {
                    spoken = spokenWho + ", " + unreadPrefix + typeName(c.type) + ". " + when(c.date)
                            + (c.duration > 0 ? ". " + PhoneNumbers.duration(c.duration) : "")
                            + (!labelName.isEmpty() ? ". Số " + PhoneNumbers.spoken(c.number) : "")
                            + (origin.isEmpty() ? "" : ". " + origin);
                }
                number = c.number;
                if (callSelectMode) {
                    boolean sel = selectedCallIds.contains(c.id);
                    top = (sel ? "☑ " : "☐ ") + top;
                    spoken = (sel ? "Đã chọn. " : "Chưa chọn. ") + spoken;
                    textPart.setOnClickListener(v -> toggleCallSelection(c));
                    textPart.setOnLongClickListener(v -> { showBulkActions(); return true; });
                } else {
                    textPart.setOnClickListener(v -> {
                        markCallGroupRead(c);
                        if (c.groupCount > 1) showCallGroupHistory(c);
                        else showCallActions(c);
                    });
                    textPart.setOnLongClickListener(v -> {
                        markCallGroupRead(c);
                        showCallActions(c);
                        return true;
                    });
                }
                textPart.setAccessibilityDelegate(rowActions(c, null));
            } else {
                ContactResult result = item instanceof ContactResult ? (ContactResult) item : null;
                Contact c = result == null ? (Contact) item : result.contact;
                List<String> numbers = result == null ? c.numbers : result.numbers;
                List<String> pretty = new ArrayList<>();
                for (String n : numbers) pretty.add(PhoneNumbers.pretty(n));
                who = c.name;
                top = c.name;
                bottom = (result == null ? "" : "Liên hệ · ") + String.join(", ", pretty);
                spoken = (result == null ? "" : "Liên hệ. ") + c.name;
                if (prefs.getBoolean("contacts_read_number", true) && !numbers.isEmpty()) {
                    spoken += numbers.size() > 1 ? ". " + numbers.size() + " số" : ". Số " + PhoneNumbers.spoken(numbers.get(0));
                }
                number = numbers.isEmpty() ? "" : numbers.get(0);
                if (!calls && contactSelectMode) {
                    boolean sel = selectedContactIds.contains(c.id);
                    top = (sel ? "☑ " : "☐ ") + top;
                    spoken = (sel ? "Đã chọn. " : "Chưa chọn. ") + spoken;
                    textPart.setOnClickListener(v -> toggleContactSelection(c));
                    textPart.setOnLongClickListener(v -> { showBulkActions(); return true; });
                } else {
                    textPart.setOnClickListener(v -> showContactActions(c));
                    textPart.setOnLongClickListener(v -> { showContactActions(c); return true; });
                }
                textPart.setAccessibilityDelegate(rowActions(null, c));
            }
            title.setText(top);
            detail.setText(bottom);
            textPart.setContentDescription(spoken);
            callNow.setContentDescription("Gọi " + who);
            callNow.setVisibility((!historyRow || callSelectMode) ? View.GONE : number.isEmpty() ? View.INVISIBLE : View.VISIBLE);
            callNow.setOnClickListener(historyRow ? v -> {
                clearSearchIfActive();
                callChoosingSim(number);
            } : null);
            return row;
        }
    }

    /** TalkBack actions on a row: 100% synced with tap & long-press menus, plus multi-select support. */
    private View.AccessibilityDelegate rowActions(CallEntry entry, Contact contact) {
        final String number = entry != null ? entry.number : contact.numbers.isEmpty() ? "" : contact.numbers.get(0);
        return new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                boolean inSelect = entry != null ? callSelectMode : contactSelectMode;
                if (inSelect) {
                    boolean sel = entry != null ? selectedCallIds.contains(entry.id) : selectedContactIds.contains(contact.id);
                    int count = entry != null ? selectedCallIds.size() : selectedContactIds.size();
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                            PhoneIds.ACTION_TOGGLE_SELECT, sel ? "Bỏ chọn mục này" : "Chọn mục này"));
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                            PhoneIds.ACTION_SELECT_ALL, "Chọn tất cả"));
                    if (count > 0) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                                PhoneIds.ACTION_CLEAR_SELECT, "Bỏ chọn tất cả"));
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                                PhoneIds.ACTION_BULK_ACTIONS, "Thao tác với " + count + " mục đã chọn"));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                            PhoneIds.ACTION_MULTI_SELECT, "Thoát chọn nhiều"));
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                            android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Thao tác với các mục đã chọn"));
                    return;
                }
                if (entry != null) {
                    // Nhật ký cuộc gọi: chỉ giữ các thao tác hay dùng nhất khi vuốt lên/xuống; bấm vào mục sẽ hiện đầy đủ.
                    if (!number.isEmpty()) {
                        List<SimCards.Sim> sims = SimCards.list(MainActivity.this);
                        if (sims.size() >= 2) {
                            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALL_SIM1, sims.get(0).label(true)));
                            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALL_SIM2, sims.get(1).label(true)));
                        } else {
                            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALL, sims.isEmpty() ? "Gọi" : sims.get(0).label(false)));
                        }
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_SMS, "Nhắn tin"));
                        if (!nameByNumber.containsKey(PhoneNumbers.key(number))) {
                            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_ADD_CONTACT, "Thêm vào danh bạ"));
                        }
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_COPY, "Sao chép số"));
                    }
                    if (granted(Manifest.permission.WRITE_CALL_LOG)) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_DELETE, "Xóa khỏi nhật ký"));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                            android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Tất cả thao tác"));
                    return;
                }
                if (!number.isEmpty()) {
                    List<SimCards.Sim> sims = SimCards.list(MainActivity.this);
                    if (sims.size() >= 2) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALL_SIM1, sims.get(0).label(true)));
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALL_SIM2, sims.get(1).label(true)));
                    } else {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALL, sims.isEmpty() ? "Gọi" : sims.get(0).label(false)));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_SMS, "Nhắn tin"));
                    if (entry != null) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_EDIT_BEFORE_CALL, "Sửa số trước khi gọi"));
                    } else {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_HISTORY, "Xem lịch sử gọi với người này"));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_PLAY_RECORDING, "Nghe lại bản ghi cuộc gọi"));
                    if (entry != null && !nameByNumber.containsKey(PhoneNumbers.key(number))) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CALLER_NOTE,
                                CallerNotes.get(MainActivity.this, number).isEmpty() ? "Ghi chú cho số này" : "Sửa ghi chú số lạ"));
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_ADD_CONTACT, "Thêm vào danh bạ"));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_CUSTOM_ALERT, "Nhạc chuông và rung riêng"));
                    if (contact != null) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_SPEED_DIAL, "Gán phím gọi nhanh"));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_COPY, "Sao chép số"));
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_SHARE,
                            contact != null ? "Chia sẻ liên hệ" : "Chia sẻ số"));
                    if (entry != null) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_HISTORY, "Xem lịch sử gọi với số này"));
                    }
                    if (Messengers.isValidForMessenger(number)) {
                        List<Messengers.Link> links = linksFor(entry, contact);
                        for (int k = 0; k < Math.min(LINK_ACTIONS.length, links.size()); k++)
                            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(LINK_ACTIONS[k], links.get(k).label));
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_ZALO_FIND, "Tìm người này trong Zalo"));
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_TELEGRAM_FIND, "Tìm người này trong Telegram"));
                    }
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_BLOCK,
                            BlockList.isBlocked(MainActivity.this, number) ? (contact != null ? "Bỏ chặn liên hệ này" : "Bỏ chặn số này")
                                    : (contact != null ? "Chặn liên hệ này" : "Chặn số này")));
                }
                if (contact != null) {
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_EDIT_CONTACT, "Sửa liên hệ"));
                }
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_MULTI_SELECT,
                        entry != null ? "Chọn nhiều, bắt đầu từ mục này" : "Chọn nhiều, bắt đầu từ liên hệ này"));
                if (entry != null) {
                    if (granted(Manifest.permission.WRITE_CALL_LOG)) {
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_DELETE, "Xóa khỏi nhật ký"));
                        if (!CallLogRemoval.identity(number).isEmpty()) {
                            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_DELETE_ALL_NUM, "Xóa các cuộc gọi đã tải của số này"));
                        }
                    }
                } else {
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(PhoneIds.ACTION_DELETE, "Xóa liên hệ"));
                }
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Mở danh sách thao tác"));
            }

            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                boolean inSelect = entry != null ? callSelectMode : contactSelectMode;
                if (inSelect) {
                    if (action == PhoneIds.ACTION_TOGGLE_SELECT) {
                        if (entry != null) toggleCallSelection(entry); else toggleContactSelection(contact);
                        return true;
                    }
                    if (action == PhoneIds.ACTION_SELECT_ALL) { selectAllInCurrentTab(); return true; }
                    if (action == PhoneIds.ACTION_CLEAR_SELECT) { clearSelectionInCurrentTab(); return true; }
                    if (action == PhoneIds.ACTION_BULK_ACTIONS) { showBulkActions(); return true; }
                    if (action == PhoneIds.ACTION_MULTI_SELECT) { exitSelectMode(true); return true; }
                    return super.performAccessibilityAction(host, action, args);
                }
                List<SimCards.Sim> sims = SimCards.list(MainActivity.this);
                if (action == PhoneIds.ACTION_CALL_SIM1 && sims.size() >= 2) { clearSearchIfActive(); callWhich(contact, number, sims.get(0)); return true; }
                if (action == PhoneIds.ACTION_CALL_SIM2 && sims.size() >= 2) { clearSearchIfActive(); callWhich(contact, number, sims.get(1)); return true; }
                if (action == PhoneIds.ACTION_CALL) { clearSearchIfActive(); callWhich(contact, number, sims.isEmpty() ? null : sims.get(0)); return true; }
                if (action == PhoneIds.ACTION_SMS) { clearSearchIfActive(); if (contact != null) pickNumber(contact, MainActivity.this::sms); else sms(number); return true; }
                if (action == PhoneIds.ACTION_EDIT_BEFORE_CALL && !number.isEmpty()) { clearSearchIfActive(); editNumberBeforeCall(number); return true; }
                if (action == PhoneIds.ACTION_COPY) { clearSearchIfActive(); if (contact != null) pickNumber(contact, MainActivity.this::copy); else copy(number); return true; }
                if (action == PhoneIds.ACTION_SHARE) {
                    clearSearchIfActive();
                    if (contact != null) shareContact(contact);
                    else shareNumber(number, entry != null ? entry.name : "");
                    return true;
                }
                if (action == PhoneIds.ACTION_SPEED_DIAL && contact != null) { clearSearchIfActive(); assignSpeedDialForContact(contact); return true; }
                if (action == PhoneIds.ACTION_PLAY_RECORDING) {
                    clearSearchIfActive();
                    String nm = contact != null ? contact.name : (entry != null ? entry.name : "");
                    long dt = entry != null ? entry.date : 0L;
                    openCallRecordings(number, nm, dt);
                    return true;
                }
                if (action == PhoneIds.ACTION_CALLER_NOTE) { clearSearchIfActive(); editCallerNote(number); return true; }
                if (action == PhoneIds.ACTION_CUSTOM_ALERT) {
                    clearSearchIfActive();
                    String lbl = contact != null ? contact.name : (entry != null && !entry.name.isEmpty() ? entry.name : PhoneNumbers.pretty(number));
                    showCustomAlertDialog(number, lbl);
                    return true;
                }
                if (action == PhoneIds.ACTION_ADD_CONTACT) { clearSearchIfActive(); addContact(number); return true; }
                if (action == PhoneIds.ACTION_BLOCK) {
                    clearSearchIfActive();
                    List<String> nums = contact != null ? contact.numbers : Collections.singletonList(number);
                    String nm = contact != null ? contact.name : entry != null ? entry.name : "";
                    if (BlockList.isBlocked(MainActivity.this, number)) { for (String n : nums) BlockList.remove(MainActivity.this, n); announce("Đã bỏ chặn"); }
                    else confirmBlock(nums, nm);
                    return true;
                }
                if (action == PhoneIds.ACTION_HISTORY) {
                    if (contact != null) pickNumber(contact, MainActivity.this::showHistoryForNumber);
                    else showHistoryForNumber(number);
                    return true;
                }
                if (action == PhoneIds.ACTION_MULTI_SELECT) {
                    if (entry != null) startCallSelectMode(entry);
                    else startContactSelectMode(contact);
                    return true;
                }
                if (action == PhoneIds.ACTION_DELETE && entry != null) { clearSearchIfActive(); deleteCall(entry); return true; }
                if (action == PhoneIds.ACTION_DELETE_ALL_NUM && entry != null && !number.isEmpty()) { clearSearchIfActive(); deleteAllCallsForNumber(number); return true; }
                if (action == PhoneIds.ACTION_EDIT_CONTACT && contact != null) { clearSearchIfActive(); editContact(contact); return true; }
                if (action == PhoneIds.ACTION_DELETE && contact != null) { clearSearchIfActive(); deleteContact(contact); return true; }
                if (action == PhoneIds.ACTION_ZALO_FIND) { clearSearchIfActive(); withNumber(contact, number, MainActivity.this::openZalo); return true; }
                if (action == PhoneIds.ACTION_TELEGRAM_FIND) { clearSearchIfActive(); withNumber(contact, number, MainActivity.this::openTelegram); return true; }
                List<Messengers.Link> links = linksFor(entry, contact);
                for (int k = 0; k < Math.min(LINK_ACTIONS.length, links.size()); k++) {
                    if (action == LINK_ACTIONS[k]) { clearSearchIfActive(); openLink(links.get(k)); return true; }
                }
                return super.performAccessibilityAction(host, action, args);
            }
        };
    }

    private static final int[] LINK_ACTIONS = {PhoneIds.ACTION_LINK_0, PhoneIds.ACTION_LINK_1, PhoneIds.ACTION_LINK_2, PhoneIds.ACTION_LINK_3, PhoneIds.ACTION_LINK_4, PhoneIds.ACTION_LINK_5};

    private List<Messengers.Link> linksFor(CallEntry entry, Contact contact) {
        Contact c = contact != null ? contact : entry == null ? null : contactByNumber.get(PhoneNumbers.key(entry.number));
        return c == null ? new ArrayList<>() : c.links;
    }

    private void withNumber(Contact contact, String number, NumberAction action) {
        if (contact != null && contact.numbers.size() > 1) pickNumber(contact, action);
        else if (number != null && !number.isEmpty()) action.run(number);
    }

    private void openLink(Messengers.Link link) {
        if (!Messengers.open(this, link)) announce("Không mở được: " + link.label);
    }

    private void openZalo(String number) {
        if (!Messengers.findInZalo(this, number)) announce("Không mở được Zalo cho số này");
    }

    private void openTelegram(String number) {
        if (!Messengers.findInTelegram(this, number)) announce("Không mở được Telegram cho số này");
    }

    private void addMessengerChoices(String number, Contact contact, List<String> labels, List<Runnable> actions) {
        Contact c = contact != null ? contact : number == null ? null : contactByNumber.get(PhoneNumbers.key(number));
        String first = contact != null ? (contact.numbers.isEmpty() ? "" : contact.numbers.get(0)) : number;
        if (!Messengers.isValidForMessenger(first)) return;
        if (c != null) for (Messengers.Link l : c.links) { labels.add(l.label); actions.add(() -> openLink(l)); }
        labels.add("Tìm người này trong Zalo"); actions.add(() -> withNumber(contact, first, this::openZalo));
        labels.add("Tìm người này trong Telegram"); actions.add(() -> withNumber(contact, first, this::openTelegram));
    }

    private void callWhich(Contact contact, String number, SimCards.Sim sim) {
        if (contact != null && contact.numbers.size() > 1) pickNumber(contact, n -> call(n, sim));
        else call(number, sim);
    }

    private String display(String number) {
        String name = nameByNumber.get(PhoneNumbers.key(number));
        return name != null ? name : PhoneNumbers.pretty(number);
    }

    static String typeName(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE: return "Cuộc gọi đến";
            case CallLog.Calls.OUTGOING_TYPE: return "Cuộc gọi đi";
            case CallLog.Calls.MISSED_TYPE: return "Cuộc gọi nhỡ";
            case CallLog.Calls.VOICEMAIL_TYPE: return "Thư thoại";
            case CallLog.Calls.REJECTED_TYPE: return "Đã từ chối";
            case CallLog.Calls.BLOCKED_TYPE: return "Đã chặn";
            case CallLog.Calls.ANSWERED_EXTERNALLY_TYPE: return "Trả lời trên thiết bị khác";
            default: return "Cuộc gọi";
        }
    }

    /** "Hôm nay 14:32", "Hôm qua 09:10", "Thứ hai 03/12 08:00" or "03/12/2025 08:00". */
    private static String when(long time) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(time);
        String hour = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(time));
        Calendar startToday = (Calendar) now.clone();
        startToday.set(Calendar.HOUR_OF_DAY, 0); startToday.set(Calendar.MINUTE, 0); startToday.set(Calendar.SECOND, 0); startToday.set(Calendar.MILLISECOND, 0);
        long day = 86_400_000L;
        if (time >= startToday.getTimeInMillis()) return "Hôm nay " + hour;
        if (time >= startToday.getTimeInMillis() - day) return "Hôm qua " + hour;
        if (time >= startToday.getTimeInMillis() - 6 * day) {
            String[] days = {"Chủ nhật", "Thứ hai", "Thứ ba", "Thứ tư", "Thứ năm", "Thứ sáu", "Thứ bảy"};
            return days[then.get(Calendar.DAY_OF_WEEK) - 1] + " " + new SimpleDateFormat("dd/MM", Locale.US).format(new Date(time)) + " " + hour;
        }
        return new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(new Date(time));
    }

    // ===================== NẠP DỮ LIỆU =====================

    private boolean granted(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    private void refreshAll() {
        if (isFinishing() || isDestroyed() || background.isShutdown()) return;
        final boolean contactsOk = granted(Manifest.permission.READ_CONTACTS), callsOk = granted(Manifest.permission.READ_CALL_LOG);
        background.execute(() -> {
            List<Contact> contacts;
            try { contacts = contactsOk ? readContacts() : new ArrayList<>(); } catch (Throwable ignored) { contacts = new ArrayList<>(); }
            final CallPage finalCalls = callsOk ? readCalls() : new CallPage();
            resolveCallNames(contacts, finalCalls);
            List<PhoneSearch.Contact<Contact>> indexedContacts = new ArrayList<>();
            for (Contact contact : contacts) {
                indexedContacts.add(new PhoneSearch.Contact<>(contact, contact.name, contact.numbers));
            }
            for (CallEntry call : finalCalls) {
                call.note = CallerNotes.get(this, call.number);
                call.searchName = PhoneSearch.nameKey(call.name);
                call.searchNote = PhoneSearch.nameKey(call.note);
                call.searchNumber = new PhoneSearch.Number(call.number);
            }
            final List<Contact> finalContacts = contacts;
            main.post(() -> {
                if (isFinishing() || isDestroyed() || background.isShutdown()) return;
                if (granted(Manifest.permission.READ_CONTACTS) != contactsOk
                        || granted(Manifest.permission.READ_CALL_LOG) != callsOk) {
                    refreshAll();
                    return;
                }
                allContacts = finalContacts;
                searchContacts = indexedContacts;
                allCalls = finalCalls;
                nameByNumber.clear();
                contactByNumber.clear();
                for (Contact c : finalContacts) for (String n : c.numbers) { nameByNumber.put(PhoneNumbers.key(n), c.name); contactByNumber.put(PhoneNumbers.key(n), c); }
                dialSuggestions.clear();
                for (Contact c : finalContacts) dialSuggestions.addContact(c);
                for (CallEntry c : allCalls) {
                    dialSuggestions.addCall(c);
                }
                callsEmpty.setTag(callsOk ? null : "no-permission");
                contactsEmpty.setTag(contactsOk ? null : "no-permission");
                applyFilters();
                updateNumberInfo();
                watchChanges(contactsOk, callsOk);
            });
        });
    }

    static final int SOURCE_PHONE = 1, SOURCE_SIM = 2, SOURCE_GOOGLE = 4, SOURCE_OTHER = 8;
    static final String[] SHOW_NAMES = {"Hiển thị toàn bộ danh bạ", "Danh bạ lưu trong máy", "Danh bạ lưu trong SIM", "Danh bạ Google"};
    static final int[] SHOW_MASKS = {0, SOURCE_PHONE, SOURCE_SIM, SOURCE_GOOGLE};

    static int sourceOf(String accountType) {
        if (ContactStore.isSimType(accountType)) return SOURCE_SIM;
        if (ContactStore.isPhoneType(accountType)) return SOURCE_PHONE;
        if ("com.google".equals(accountType)) return SOURCE_GOOGLE;
        return SOURCE_OTHER;
    }

    /** Whether a contact stored in these places is shown for the "Hiển thị danh bạ" choice. */
    static boolean shownFor(int show, int sources) {
        if (show <= 0 || show >= SHOW_MASKS.length) return true;
        return (sources & SHOW_MASKS[show]) != 0;
    }

    private Map<Long, Integer> rawSources() {
        Map<Long, Integer> out = new HashMap<>();
        String[] cols = {ContactsContract.RawContacts._ID, ContactsContract.RawContacts.ACCOUNT_TYPE};
        try (Cursor c = getContentResolver().query(ContactsContract.RawContacts.CONTENT_URI, cols, ContactsContract.RawContacts.DELETED + "=0", null, null)) {
            while (c != null && c.moveToNext()) out.put(c.getLong(0), sourceOf(c.getString(1)));
        } catch (Exception ignored) {}
        return out;
    }

    private List<Contact> readContacts() {
        Map<Long, Contact> byId = new HashMap<>();
        Map<Long, Integer> raw = rawSources();
        String[] cols = {ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID};
        try (Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null, null)) {
            while (c != null && c.moveToNext()) {
                long id = c.getLong(0);
                Contact contact = byId.get(id);
                if (contact == null) {
                    contact = new Contact();
                    contact.id = id;
                    contact.ids.add(id);
                    contact.name = c.getString(1) == null ? "" : c.getString(1).trim();
                    contact.lookup = c.getString(3) == null ? "" : c.getString(3);
                    byId.put(id, contact);
                }
                Integer src = raw.get(c.getLong(4));
                contact.sources |= src == null ? SOURCE_PHONE : src;
                String number = PhoneNumbers.clean(c.getString(2));
                boolean known = false;
                for (String n : contact.numbers) if (PhoneNumbers.key(n).equals(PhoneNumbers.key(number))) known = true;
                if (!number.isEmpty() && !known) contact.numbers.add(number);
            }
        } catch (Exception ignored) {
        }
        Map<Long, List<Messengers.Link>> links = Messengers.load(this);
        List<Contact> out = new ArrayList<>(byId.values());
        for (Contact c : out) {
            if (c.name.isEmpty()) c.name = c.numbers.isEmpty() ? "Không tên" : PhoneNumbers.pretty(c.numbers.get(0));
            List<Messengers.Link> l = links.get(c.id);
            if (l != null) c.links.addAll(l);
        }
        out = merge(out);
        Collator vi = Collator.getInstance(new Locale("vi", "VN"));
        vi.setStrength(Collator.SECONDARY);
        Collections.sort(out, (a, b) -> vi.compare(a.name, b.name));
        return out;
    }

    /**
     * The same person imported from several places (SIM, Google, Zalo…) shows once:
     * contacts with the same name sharing a number become one, with every number and action of the copies.
     */
    static List<Contact> merge(List<Contact> in) {
        Map<String, Contact> byNameAndNumber = new HashMap<>();
        List<Contact> out = new ArrayList<>();
        for (Contact c : in) {
            String name = fold(c.name).trim().replaceAll("\\s+", " ");
            Contact target = null;
            for (String n : c.numbers) {
                target = byNameAndNumber.get(name + "|" + PhoneNumbers.key(n));
                if (target != null) break;
            }
            if (target == null) {
                target = c;
                out.add(c);
            } else {
                for (String n : c.numbers) {
                    boolean known = false;
                    for (String t : target.numbers) if (PhoneNumbers.key(t).equals(PhoneNumbers.key(n))) known = true;
                    if (!known) target.numbers.add(n);
                }
                for (Long id : c.ids) if (!target.ids.contains(id)) target.ids.add(id);
                target.sources |= c.sources;
                for (Messengers.Link l : c.links) {
                    boolean known = false;
                    for (Messengers.Link t : target.links) if (t.label.equals(l.label)) known = true;
                    if (!known) target.links.add(l);
                }
            }
            for (String n : target.numbers) byNameAndNumber.put(name + "|" + PhoneNumbers.key(n), target);
        }
        return out;
    }

    private CallPage readCalls() {
        CallPage out = new CallPage();
        Set<String> seenMissed = prefs.getStringSet("seen_missed_ids", Collections.emptySet());
        String[] cols = {CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.IS_READ};
        try (Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")) {
            if (c == null) { out.unavailable = true; return out; }
            while (c.moveToNext()) {
                if (out.size() == CALL_WINDOW) { out.older = true; break; }
                CallEntry e = new CallEntry();
                e.id = CallLogRemoval.readId(c);
                e.number = c.getString(1) == null ? "" : c.getString(1);
                e.name = c.getString(2) == null ? "" : c.getString(2).trim();
                e.type = c.getInt(3);
                e.date = c.getLong(4);
                e.duration = c.getLong(5);
                int readFlag = c.getColumnCount() > 6 && !c.isNull(6) ? c.getInt(6) : 1;
                e.isRead = e.type != CallLog.Calls.MISSED_TYPE || readFlag != 0 || seenMissed.contains(String.valueOf(e.id));
                out.add(e);
            }
        } catch (Exception failed) {
            out.unavailable = true;
        }
        return out;
    }

    /** Reloads when calls end or contacts change while the app is open. */
    private void watchChanges(boolean contactsOk, boolean callsOk) {
        if (observingContacts == contactsOk && observingCalls == callsOk) return;
        if (observer != null) getContentResolver().unregisterContentObserver(observer);
        observingContacts = contactsOk;
        observingCalls = callsOk;
        observer = null;
        if (!contactsOk && !callsOk) return;
        observer = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) {
                if (isDestroyed() || background.isShutdown()) return;
                main.removeCallbacks(reloadContacts);
                main.postDelayed(reloadContacts, 800);
            }
        };
        try {
            if (callsOk) getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer);
            if (contactsOk) getContentResolver().registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer);
        } catch (Exception ignored) {
        }
    }

    private static void resolveCallNames(List<Contact> contacts, List<CallEntry> calls) {
        Map<String, Set<String>> names = new HashMap<>();
        for (Contact contact : contacts) {
            for (String number : contact.numbers) {
                String key = PhoneSearch.numberKey(number);
                if (key.isEmpty() || contact.name.isEmpty()
                        || contact.name.equals(PhoneNumbers.pretty(number))) continue;
                names.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(contact.name);
            }
        }
        for (CallEntry call : calls) {
            Set<String> current = names.get(PhoneSearch.numberKey(call.number));
            if (current != null) call.name = String.join(" / ", current);
        }
    }

    static String fold(String s) {
        return PhoneSearch.fold(s);
    }

    private int displayedContactResultCount() {
        return callSelectMode ? 0 : shownCallContacts.size();
    }

    private String callsCountText() {
        int contacts = displayedContactResultCount();
        return shownCalls.size() + " cuộc gọi" + (contacts == 0 ? "" : ", " + contacts + " liên hệ");
    }

    private void showHistoryForNumber(String number) {
        historySearch = PhoneNumbers.national(number).trim();
        search.setText(historySearch);
        selectTab(TAB_CALLS, true);
    }

    private void applyFilters() {
        String query = search == null ? "" : search.getText().toString().trim();
        PhoneSearch match = new PhoneSearch(query);
        boolean queryChanged = !query.equals(appliedQuery);
        appliedQuery = query;
        List<CallEntry> filtered = new ArrayList<>();
        for (CallEntry c : allCalls) {
            boolean type;
            switch (callFilter) {
                case FILTER_OUTGOING: type = c.type == CallLog.Calls.OUTGOING_TYPE; break;
                case FILTER_INCOMING: type = c.type == CallLog.Calls.INCOMING_TYPE || c.type == CallLog.Calls.ANSWERED_EXTERNALLY_TYPE; break;
                case FILTER_MISSED: type = c.type == CallLog.Calls.MISSED_TYPE; break;
                case FILTER_REJECTED: type = c.type == CallLog.Calls.REJECTED_TYPE || c.type == CallLog.Calls.BLOCKED_TYPE; break;
                default: type = true;
            }
            if (type && (match.name(c.searchName) || match.number(c.searchNumber) || (!c.searchNote.isEmpty() && match.name(c.searchNote)))) {
                filtered.add(c);
            }
        }
        shownCalls.clear();
        if (query.isEmpty()) {
            shownCalls.addAll(ContactCallHistory.groupByPerson(filtered, contactByNumber, newestFirst));
        } else {
            if (!newestFirst) Collections.reverse(filtered);
            shownCalls.addAll(filtered);
        }
        shownContacts.clear();
        shownCallContacts.clear();
        int show = prefs.getInt("contacts_show", 0);
        boolean includeContacts = !match.isEmpty() && !query.equals(historySearch);
        Set<String> visibleHistoryNumbers = new LinkedHashSet<>();
        if (includeContacts) {
            for (CallEntry call : shownCalls) {
                if (!call.searchNumber.identity.isEmpty()) visibleHistoryNumbers.add(call.searchNumber.identity);
            }
        }
        for (PhoneSearch.Contact<Contact> indexed : searchContacts) {
            Contact c = indexed.value;
            if (shownFor(show, c.sources) && match.contact(indexed)) shownContacts.add(c);
            if (includeContacts) {
                List<String> extra = match.extraNumbers(indexed, visibleHistoryNumbers);
                if (!extra.isEmpty()) shownCallContacts.add(new ContactResult(c, extra));
            }
        }
        callsAdapter.notifyDataSetChanged();
        contactsAdapter.notifyDataSetChanged();
        if (queryChanged) {
            callsList.setSelection(0);
            contactsList.setSelection(0);
        }

        updateCallsSummary();
        if ("no-permission".equals(contactsEmpty.getTag())) showEmpty(contactsEmpty, "Chưa cấp quyền đọc danh bạ cho Meridian.");
        else if (shownContacts.isEmpty()) showEmpty(contactsEmpty, query.isEmpty() ? (show == 0 ? "Danh bạ trống." : SHOW_NAMES[show] + ": không có liên hệ nào.") : "Không tìm thấy liên hệ phù hợp.");
        else showEmpty(contactsEmpty, (show == 0 ? "" : SHOW_NAMES[show] + ". ") + shownContacts.size() + " liên hệ, xếp theo chữ cái A đến Z.");
    }

    private void updateCallsSummary() {
        String filterText = FILTER_NAMES[callFilter] + ", " + (newestFirst ? "mới nhất trước" : "cũ nhất trước");
        String warning = "no-permission".equals(callsEmpty.getTag())
                ? "Chưa cấp quyền đọc nhật ký cuộc gọi cho Meridian."
                : allCalls.unavailable ? "Không đọc được đầy đủ nhật ký cuộc gọi. Hãy làm mới." : "";
        String result;
        if (displayedContactResultCount() > 0) result = callsCountText() + ".";
        else if (shownCalls.isEmpty()) {
            result = appliedQuery.isEmpty() ? "Không có cuộc gọi. " + filterText + "."
                    : callSelectMode || appliedQuery.equals(historySearch) ? "Không tìm thấy cuộc gọi phù hợp."
                    : "Không tìm thấy cuộc gọi hoặc liên hệ phù hợp.";
            if (!warning.isEmpty()) result = "";
        } else {
            result = filterText + ". " + callsCountText() + ".";
        }
        showEmpty(callsEmpty, warning.isEmpty() ? result : result.isEmpty() ? warning : result + " " + warning);
    }

    private void showEmpty(TextView view, String text) {
        view.setText(text);
        view.setVisibility(View.VISIBLE);
    }

    // ===================== THAO TÁC TRÊN MỤC =====================

    private void clearSearchIfActive() {
        if (search != null && search.length() > 0) {
            search.setText("");
            search.clearFocus();
        }
    }

    private void showCallActions(CallEntry c) {
        // Keep a search row ungrouped when entering multi-select from its menu.
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (!c.number.isEmpty()) {
            addCallChoices(c.number, labels, actions);
            labels.add("Nhắn tin"); actions.add(() -> sms(c.number));
            String cbName = !c.name.isEmpty() ? c.name : c.note;
            labels.add("Hẹn nhắc gọi lại"); actions.add(() -> showCallbackReminderDialog(c.number, cbName));
            labels.add("Sửa số trước khi gọi"); actions.add(() -> editNumberBeforeCall(c.number));
            labels.add("Nghe lại bản ghi cuộc gọi"); actions.add(() -> openCallRecordings(c.number, !c.name.isEmpty() ? c.name : c.note, c.date));
        }
        if (!c.number.isEmpty() && !nameByNumber.containsKey(PhoneNumbers.key(c.number))) {
            String curNote = CallerNotes.get(this, c.number);
            labels.add(curNote.isEmpty() ? "Ghi chú nhanh cho số lạ" : "Sửa ghi chú số lạ (" + curNote + ")");
            actions.add(() -> editCallerNote(c.number));
            labels.add("Thêm vào danh bạ"); actions.add(() -> addContact(c.number));
        }
        if (!c.number.isEmpty()) {
            labels.add("Nhạc chuông và rung riêng");
            actions.add(() -> showCustomAlertDialog(c.number, !c.name.isEmpty() ? c.name : (!c.note.isEmpty() ? c.note : PhoneNumbers.pretty(c.number))));
            labels.add("Sao chép số"); actions.add(() -> copy(c.number));
            labels.add("Chia sẻ số"); actions.add(() -> shareNumber(c.number, c.name));
            labels.add("Xem lịch sử gọi với số này"); actions.add(() -> showCallGroupHistory(c));
            addMessengerChoices(c.number, null, labels, actions);
            addBlockChoice(c.number, c.name, labels, actions);
        }
        labels.add("Chọn nhiều, bắt đầu từ mục này"); actions.add(() -> startCallSelectMode(c));
        if (granted(Manifest.permission.WRITE_CALL_LOG)) {
            labels.add("Xóa khỏi nhật ký"); actions.add(() -> deleteCall(c));
            if (!CallLogRemoval.identity(c.number).isEmpty()) {
                labels.add("Xóa các cuộc gọi đã tải của số này"); actions.add(() -> deleteAllCallsForNumber(c.number));
            }
        }
        String origin = PhoneNumbers.origin(c.number);
        String displayName = !c.name.isEmpty() ? c.name : (!c.note.isEmpty() ? c.note : PhoneNumbers.pretty(c.number));
        String title = displayName + (origin.isEmpty() ? "" : " (" + origin + ")");
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Đóng", null).show();
    }

    private void showContactActions(Contact c) {
        clearSearchIfActive();
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (String n : c.numbers) {
            if (c.numbers.size() > 1) { labels.add("Số " + PhoneNumbers.pretty(n)); actions.add(() -> callChoosingSim(n)); }
            else addCallChoices(n, labels, actions);
        }
        if (!c.numbers.isEmpty()) {
            labels.add("Nhắn tin"); actions.add(() -> pickNumber(c, this::sms));
            labels.add("Xem lịch sử gọi với người này"); actions.add(() -> showContactCallHistory(c));
            labels.add("Nghe lại bản ghi cuộc gọi"); actions.add(() -> openCallRecordings(c.numbers.get(0), c.name, 0L));
            labels.add("Nhạc chuông và rung riêng"); actions.add(() -> pickNumber(c, n -> showCustomAlertDialog(n, c.name)));
            labels.add("Gán phím gọi nhanh"); actions.add(() -> assignSpeedDialForContact(c));
            labels.add("Sao chép số"); actions.add(() -> pickNumber(c, this::copy));
            labels.add("Chia sẻ liên hệ"); actions.add(() -> shareContact(c));
        }
        addMessengerChoices(null, c, labels, actions);
        labels.add("Sửa liên hệ"); actions.add(() -> editContact(c));
        if (!c.numbers.isEmpty()) {
            boolean allBlocked = true;
            for (String n : c.numbers) if (!BlockList.isBlocked(this, n)) allBlocked = false;
            if (allBlocked) { labels.add("Bỏ chặn liên hệ này"); actions.add(() -> { for (String n : c.numbers) BlockList.remove(this, n); announce("Đã bỏ chặn " + c.name); }); }
            else { labels.add("Chặn liên hệ này"); actions.add(() -> confirmBlock(c.numbers, c.name)); }
        }
        labels.add("Chọn nhiều, bắt đầu từ liên hệ này"); actions.add(() -> startContactSelectMode(c));
        labels.add("Xóa liên hệ"); actions.add(() -> deleteContact(c));
        String title = c.name + (c.numbers.size() == 1 && !c.name.equals(PhoneNumbers.pretty(c.numbers.get(0))) ? ", " + PhoneNumbers.pretty(c.numbers.get(0)) : "");
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Đóng", null).show();
    }

    private void markCallGroupRead(CallEntry c) {
        if (c == null || c.unreadMissedCount <= 0) return;
        final Set<Long> ids = new LinkedHashSet<>();
        if (c.groupIds.isEmpty()) ids.add(c.id);
        else ids.addAll(c.groupIds);

        Set<String> seen = new LinkedHashSet<>(prefs.getStringSet("seen_missed_ids", Collections.emptySet()));
        for (Long id : ids) seen.add(String.valueOf(id));
        if (seen.size() > 250) {
            List<String> list = new ArrayList<>(seen);
            seen = new LinkedHashSet<>(list.subList(list.size() - 200, list.size()));
        }
        prefs.edit().putStringSet("seen_missed_ids", seen).apply();

        c.unreadMissedCount = 0;
        c.isRead = true;
        for (CallEntry e : c.groupEntries) e.isRead = true;
        for (CallEntry e : allCalls) {
            if (ids.contains(e.id)) e.isRead = true;
        }
        callsAdapter.notifyDataSetChanged();

        if (granted(Manifest.permission.WRITE_CALL_LOG) && !ids.isEmpty()) {
            final Context appCtx = getApplicationContext();
            background.execute(() -> {
                try {
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put(CallLog.Calls.IS_READ, 1);
                    cv.put(CallLog.Calls.NEW, 0);
                    for (Long id : ids) {
                        appCtx.getContentResolver().update(
                                CallLog.Calls.CONTENT_URI,
                                cv,
                                CallLog.Calls._ID + "=?",
                                new String[]{String.valueOf(id)});
                    }
                    MissedCalls.update(appCtx);
                } catch (Exception ignored) {}
            });
        }
    }

    private void showCallGroupHistory(CallEntry c) {
        List<CallEntry> history = !c.groupEntries.isEmpty()
                ? c.groupEntries
                : ContactCallHistory.forEntry(allCalls, c, contactByNumber);
        if (history.isEmpty()) {
            showCallActions(c);
            return;
        }
        String who = !c.name.isEmpty() ? c.name : (!c.note.isEmpty() ? c.note : PhoneNumbers.pretty(c.number));
        boolean multiNumber = ContactCallHistory.hasMultipleNumbers(history);
        String[] items = new String[history.size() + 1];
        items[0] = "Thao tác (Gọi, Nhắn tin, Hẹn gọi lại...)";
        for (int i = 0; i < history.size(); i++) {
            items[i + 1] = ContactCallHistory.rowLabel(history.get(i), multiNumber);
        }
        new AlertDialog.Builder(this)
                .setTitle(who + " (" + history.size() + " cuộc gọi)")
                .setItems(items, (d, w) -> {
                    if (w == 0) showCallActions(c);
                    else showCallActions(history.get(w - 1));
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showContactCallHistory(Contact c) {
        List<CallEntry> history = ContactCallHistory.forContact(allCalls, c);
        if (history.isEmpty()) {
            announce("Chưa có cuộc gọi nào với " + c.name);
            return;
        }
        boolean multi = c.numbers.size() > 1;
        String[] items = new String[history.size()];
        for (int i = 0; i < history.size(); i++) {
            items[i] = ContactCallHistory.rowLabel(history.get(i), multi);
        }
        new AlertDialog.Builder(this)
                .setTitle("Lịch sử gọi: " + c.name + " (" + history.size() + ")")
                .setItems(items, (d, w) -> showCallActions(history.get(w)))
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showCallbackReminderDialog(String number, String name) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (int i = 0; i < CallbackAlarm.PRESET_MINUTES.length; i++) {
            final int mins = CallbackAlarm.PRESET_MINUTES[i];
            labels.add(CallbackAlarm.PRESET_LABELS[i]);
            actions.add(() -> {
                CallbackAlarm.schedule(this, number, name, System.currentTimeMillis() + mins * 60_000L);
                announce("Đã hẹn nhắc gọi lại " + (name != null && !name.isEmpty() ? name : display(number)) + " sau " + mins + " phút");
            });
        }
        CallbackAlarm.Reminder existing = CallbackAlarm.findForNumber(this, number);
        if (existing != null) {
            labels.add("Hủy lời nhắc đang hẹn");
            actions.add(() -> {
                CallbackAlarm.cancel(this, number);
                announce("Đã hủy nhắc gọi lại");
            });
        }
        new AlertDialog.Builder(this)
                .setTitle("Hẹn nhắc gọi lại: " + (name != null && !name.isEmpty() ? name : PhoneNumbers.pretty(number)))
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void maybeShowAfterCall() {
        if (!Prefs.bool(this, Prefs.AFTER_CALL)) return;
        AfterCall.Summary s = AfterCall.consumePending(System.currentTimeMillis());
        if (s == null || s.number.isEmpty()) return;
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Gọi lại"); actions.add(() -> callChoosingSim(s.number));
        labels.add("Nhắn tin"); actions.add(() -> sms(s.number));
        if (!nameByNumber.containsKey(PhoneNumbers.key(s.number))) {
            labels.add("Thêm vào danh bạ"); actions.add(() -> addContact(s.number));
            String curNote = CallerNotes.get(this, s.number);
            labels.add(curNote.isEmpty() ? "Ghi chú nhanh cho số lạ" : "Sửa ghi chú số lạ (" + curNote + ")");
            actions.add(() -> editCallerNote(s.number));
        }
        labels.add("Hẹn nhắc gọi lại"); actions.add(() -> showCallbackReminderDialog(s.number, s.name));
        new AlertDialog.Builder(this)
                .setTitle(s.title())
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Đóng", null)
                .show();
    }

    private interface NumberAction { void run(String number); }

    private void pickNumber(Contact c, NumberAction action) {
        if (c.numbers.size() == 1) { action.run(c.numbers.get(0)); return; }
        String[] items = new String[c.numbers.size()];
        for (int i = 0; i < items.length; i++) items[i] = PhoneNumbers.pretty(c.numbers.get(i));
        new AlertDialog.Builder(this).setTitle("Chọn số").setItems(items, (d, w) -> action.run(c.numbers.get(w))).show();
    }

    /** "Gọi bằng SIM 1 Viettel" and "Gọi bằng SIM 2 Vinaphone" when there are two SIMs, otherwise "Gọi". */
    private void addCallChoices(String number, List<String> labels, List<Runnable> actions) {
        List<SimCards.Sim> sims = SimCards.list(this);
        if (sims.size() >= 2) {
            for (int i = 0; i < 2; i++) {
                SimCards.Sim sim = sims.get(i);
                labels.add(sim.label(true));
                actions.add(() -> call(number, sim));
            }
        } else {
            SimCards.Sim sim = sims.isEmpty() ? null : sims.get(0);
            labels.add(sim == null ? "Gọi" : sim.label(false));
            actions.add(() -> call(number, sim));
        }
    }

    private void sms(String number) {
        if (!PhoneHost.openSms(this, number)) {
            announce("Không mở được ứng dụng nhắn tin");
        }
    }

    private void copy(String number) {
        PhoneHost.setClipboard(this, "Số điện thoại", number);
        announce("Đã sao chép số " + PhoneNumbers.spoken(number));
    }

    /** Thêm liên hệ: tên, số, và nơi lưu (Điện thoại, SIM, Google). */
    private void addContact(String number) {
        if (!granted(Manifest.permission.WRITE_CONTACTS)) { openSystemAddContact(number); return; }
        List<ContactStore.Place> places = ContactStore.places(this);
        int sims = 0;
        for (ContactStore.Place p : places) if (p.simSlot >= 0) sims++;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        EditText name = new EditText(this);
        name.setHint("Tên");
        name.setContentDescription("Tên");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        EditText num = new EditText(this);
        num.setHint("Số điện thoại");
        num.setContentDescription("Số điện thoại");
        num.setInputType(InputType.TYPE_CLASS_PHONE);
        if (number != null) num.setText(number);
        TextView where = new TextView(this);
        where.setText("Lưu vào");
        where.setTextSize(18);
        where.setPadding(0, dp(12), 0, dp(4));
        android.widget.RadioGroup group = new android.widget.RadioGroup(this);
        for (int i = 0; i < places.size(); i++) {
            android.widget.RadioButton r = new android.widget.RadioButton(this);
            r.setId(1000 + i);
            r.setText(ContactStore.placeLabel(places.get(i), sims));
            r.setTextSize(18);
            r.setMinHeight(dp(52));
            group.addView(r);
        }
        int last = Math.max(0, Math.min(places.size() - 1, prefs.getInt("save_place", 0)));
        group.check(1000 + last);
        box.addView(name);
        box.addView(num);
        box.addView(where);
        box.addView(group);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this).setTitle("Thêm liên hệ mới").setView(scroll)
                .setPositiveButton("Lưu", (d, w) -> {
                    String n = name.getText().toString().trim(), phone = PhoneNumbers.clean(num.getText().toString());
                    int at = Math.max(0, group.getCheckedRadioButtonId() - 1000);
                    ContactStore.Place place = places.get(Math.min(at, places.size() - 1));
                    if (n.isEmpty() && phone.isEmpty()) { announce("Chưa nhập tên và số"); return; }
                    if (place.simSlot >= 0 && phone.isEmpty()) { announce("Lưu vào SIM cần có số điện thoại"); return; }
                    String label = ContactStore.placeLabel(place, places.size());
                    prefs.edit().putInt("save_place", at).apply();
                    background.execute(() -> {
                        boolean ok = ContactStore.add(this, place, n.isEmpty() ? phone : n, phone);
                        main.post(() -> {
                            announce(ok ? "Đã lưu " + (n.isEmpty() ? PhoneNumbers.spoken(phone) : n) + " vào " + ContactStore.placeLabel(place, 2)
                                    : "Không lưu được vào " + label + ". Hãy thử nơi lưu khác.");
                            refreshAll();
                        });
                    });
                })
                .setNeutralButton("Trình của máy", (d, w) -> openSystemAddContact(num.getText().toString()))
                .setNegativeButton("Hủy", null).show();
    }

    private void openSystemAddContact(String number) {
        Intent i = new Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE);
        if (number != null && !number.isEmpty()) i.putExtra(ContactsContract.Intents.Insert.PHONE, number);
        try { startActivity(i); } catch (Exception e) { announce("Không mở được trình thêm liên hệ"); }
    }

    /** Xóa liên hệ khỏi một nơi lưu do người dùng chọn; bản lưu ở nơi khác vẫn còn. */
    private void deleteContact(Contact c) {
        if (!granted(Manifest.permission.WRITE_CONTACTS)) { announce("Chưa có quyền sửa danh bạ"); return; }
        List<Long> ids = c.ids.isEmpty() ? Collections.singletonList(c.id) : c.ids;
        background.execute(() -> {
            List<ContactStore.Copy> copies = ContactStore.copies(this, ids);
            main.post(() -> {
                if (copies.isEmpty()) { announce("Không tìm thấy liên hệ này trong danh bạ của máy"); return; }
                String[] items = new String[copies.size()];
                for (int i = 0; i < items.length; i++) items[i] = "Xóa khỏi " + copies.get(i).label;
                new AlertDialog.Builder(this).setTitle("Xóa " + c.name + " khỏi đâu?")
                        .setItems(items, (d, w) -> confirmDeleteCopy(c, copies.get(w)))
                        .setNegativeButton("Hủy", null).show();
            });
        });
    }

    private void confirmDeleteCopy(Contact c, ContactStore.Copy copy) {
        new AlertDialog.Builder(this).setTitle("Xóa " + c.name + " khỏi " + copy.label + "?")
                .setMessage("Chỉ xóa bản lưu ở " + copy.label + ". Nếu người này còn được lưu ở nơi khác thì vẫn giữ nguyên.")
                .setPositiveButton("Xóa", (d, w) -> background.execute(() -> {
                    boolean ok = ContactStore.delete(this, copy, c.name, c.numbers);
                    main.post(() -> { announce(ok ? "Đã xóa khỏi " + copy.label : "Không xóa được"); refreshAll(); });
                }))
                .setNegativeButton("Hủy", null).show();
    }

    private void chooseContactsShown() {
        int cur = Math.max(0, Math.min(SHOW_NAMES.length - 1, prefs.getInt("contacts_show", 0)));
        new AlertDialog.Builder(this).setTitle("Hiển thị danh bạ").setSingleChoiceItems(SHOW_NAMES, cur, (d, w) -> {
            d.dismiss();
            prefs.edit().putInt("contacts_show", w).apply();
            applyFilters();
            announce(SHOW_NAMES[w] + ", " + shownContacts.size() + " liên hệ");
        }).setNegativeButton("Hủy", null).show();
    }

    /** Đồng bộ danh bạ: ask every account (Google…) to sync now, then reload. */
    private void syncContacts() {
        announce("Đang đồng bộ danh bạ");
        background.execute(() -> {
            int n = ContactStore.sync(this);
            main.post(() -> {
                if (isFinishing() || isDestroyed() || background.isShutdown()) return;
                refreshAll();
                main.postDelayed(reloadContacts, 8000);
                announce(n > 0 ? "Đã yêu cầu đồng bộ " + n + " tài khoản. Danh bạ sẽ tự cập nhật khi đồng bộ xong." : "Đã tải lại danh bạ");
            });
        });
    }

    private void editContact(Contact c) {
        Uri uri = ContactsContract.Contacts.getLookupUri(c.id, c.lookup);
        try { startActivity(new Intent(Intent.ACTION_EDIT, uri)); }
        catch (Exception e) { announce("Không mở được trình sửa liên hệ"); }
    }

    private void voiceFill() {
        if (!ReaderAccess.allow(this)) return;
        try { startActivityForResult(new Intent(this, VoiceDialActivity.class).setAction(VoiceDialActivity.ACTION_FILL), REQ_VOICE); }
        catch (Exception e) { announce("Không mở được nhập bằng giọng nói"); }
    }

    private void addBlockChoice(String number, String name, List<String> labels, List<Runnable> actions) {
        if (BlockList.isBlocked(this, number)) {
            labels.add("Bỏ chặn số này");
            actions.add(() -> { BlockList.remove(this, number); announce("Đã bỏ chặn " + PhoneNumbers.spoken(number)); });
        } else {
            labels.add("Chặn số này");
            actions.add(() -> confirmBlock(Collections.singletonList(number), name));
        }
    }

    private void confirmBlock(List<String> numbers, String name) {
        List<String> nums = new ArrayList<>();
        for (String n : numbers) if (!BlockList.isEmergency(n)) nums.add(n);
        if (nums.isEmpty()) { announce("Không chặn được số khẩn cấp"); return; }
        String who = name == null || name.isEmpty() ? PhoneNumbers.pretty(nums.get(0)) : name;
        new AlertDialog.Builder(this).setTitle("Chặn " + who + "?")
                .setMessage("Số bị chặn không gọi đến được và bạn cũng không gọi đi được. Xem và bỏ chặn trong Trình đơn, Chặn cuộc gọi.")
                .setPositiveButton("Chặn", (d, w) -> {
                    for (String n : nums) BlockList.add(this, n, name);
                    announce("Đã chặn " + who);
                    applyFilters();
                })
                .setNegativeButton("Hủy", null).show();
    }

    /** Quay số nhanh: the numbers set on keys 1–9 and 11–99. Tap one to call at once. */
    private void showSpeedDials() {
        List<SpeedDial.Entry> all = SpeedDial.all(this);
        if (all.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Quay số nhanh").setMessage("Chưa có số nào được gán phím tắt nhanh.")
                    .setPositiveButton("Gán số", (d, w) -> SettingsActivity.open(this, SettingsActivity.SPEED))
                    .setNegativeButton("Đóng", null).show();
            return;
        }
        String[] items = new String[all.size()];
        for (int i = 0; i < items.length; i++) {
            SpeedDial.Entry e = all.get(i);
            items[i] = e.key + ". " + (e.name.isEmpty() ? PhoneNumbers.pretty(e.number) : e.name + ", " + PhoneNumbers.pretty(e.number));
        }
        new AlertDialog.Builder(this).setTitle("Quay số nhanh")
                .setItems(items, (d, w) -> {
                    SpeedDial.Entry e = all.get(w);
                    prefs.edit().putString("last_dialed", e.number).apply();
                    callChoosingSim(e.number);
                })
                .setNegativeButton("Đóng", null).show();
    }

    private static Set<Long> callIds(List<CallEntry> entries) {
        Set<Long> ids = new LinkedHashSet<>();
        for (CallEntry entry : entries) {
            if (entry.groupIds.isEmpty()) ids.add(entry.id);
            else ids.addAll(entry.groupIds);
        }
        return ids;
    }

    private void deleteCall(CallEntry c) {
        confirmRemoval(callIds(Collections.singletonList(c)),
                c.groupCount > 1 ? "Chỉ các cuộc gọi trong nhóm đã chọn." : "Chỉ cuộc gọi đã chọn.", false);
    }

    private boolean readyForRemoval() {
        if (callRemovalBusy) { announce("Đang xử lý nhật ký cuộc gọi. Hãy đợi."); return false; }
        if (allCalls.unavailable || !granted(Manifest.permission.READ_CALL_LOG)
                || !granted(Manifest.permission.WRITE_CALL_LOG)) {
            announce("Không thể kiểm tra và sửa nhật ký cuộc gọi. Hãy làm mới.");
            return false;
        }
        return true;
    }

    private void confirmRemoval(Set<Long> snapshot, String scope, boolean exitSelection) {
        if (!readyForRemoval()) return;
        if (snapshot.isEmpty()) { announce("Không có cuộc gọi nào để xóa"); return; }
        // Snapshot is private to this confirmation. A later refresh cannot add new calls.
        new AlertDialog.Builder(this).setTitle("Xóa " + snapshot.size() + " cuộc gọi?")
                .setMessage(scope + " Không thể hoàn tác.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Xóa", (d, w) -> {
                    if (!readyForRemoval()) return;
                    callRemovalBusy = true;
                    if (snapshot.size() > 20) announce("Đang xóa " + snapshot.size() + " cuộc gọi.");
                    background.execute(() -> {
                        CallLogRemoval.Result result = CallLogRemoval.remove(getContentResolver(), snapshot);
                        main.post(() -> {
                            callRemovalBusy = false;
                            if (isFinishing() || isDestroyed()) return;
                            if (exitSelection) exitSelectMode(false);
                            refreshAll();
                            String message = result.message();
                            if (!result.complete()) {
                                new AlertDialog.Builder(this).setTitle("Kết quả xóa nhật ký")
                                        .setMessage(message).setPositiveButton("Đóng", null).show();
                            }
                            announce(message);
                        });
                    });
                }).show();
    }

    // ===================== BẢN GHI CUỘC GỌI, GHI CHÚ SỐ LẠ, NHẠC CHUÔNG & RUNG RIÊNG =====================

    private void openCallRecordings(String number, String name, long callDateMs) {
        background.execute(() -> {
            List<CallRecordings.Item> list = CallRecordings.findFor(this, number, name, callDateMs);
            main.post(() -> {
                if (isFinishing()) return;
                if (list.isEmpty()) {
                    announce("Chưa có bản ghi âm cuộc gọi nào cho liên hệ này");
                    return;
                }
                if (list.size() == 1 && !CallRecordings.isPlaying()) {
                    announce(CallRecordings.togglePlay(this, list.get(0)));
                    return;
                }
                List<String> items = new ArrayList<>();
                boolean playing = CallRecordings.isPlaying();
                if (playing) items.add("Dừng phát bản ghi hiện tại");
                for (CallRecordings.Item it : list) {
                    items.add((CallRecordings.isPlaying(it.id) ? "[Đang phát] " : "") + it.label());
                }
                new AlertDialog.Builder(this)
                        .setTitle("Bản ghi âm cuộc gọi (" + list.size() + ")")
                        .setItems(items.toArray(new String[0]), (d, w) -> {
                            if (playing && w == 0) {
                                CallRecordings.stop();
                                announce("Đã dừng phát bản ghi");
                                return;
                            }
                            int idx = playing ? w - 1 : w;
                            if (idx >= 0 && idx < list.size()) {
                                announce(CallRecordings.togglePlay(this, list.get(idx)));
                            }
                        })
                        .setNegativeButton("Đóng", null)
                        .show();
            });
        });
    }

    private void editCallerNote(String number) {
        if (number == null || number.isEmpty()) return;
        String current = CallerNotes.get(this, number);
        EditText input = new EditText(this);
        input.setText(current);
        input.setHint("Ví dụ: Shipper Shopee, Thợ điều hòa, Phòng khám");
        input.setTextSize(18);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Ghi chú cho số " + PhoneNumbers.pretty(number))
                .setView(input)
                .setPositiveButton("Lưu", (d, w) -> {
                    String note = input.getText().toString().trim();
                    CallerNotes.set(this, number, note);
                    announce(note.isEmpty() ? "Đã xóa ghi chú" : "Đã lưu ghi chú " + note);
                    refreshAll();
                })
                .setNegativeButton("Hủy", null);
        if (!current.isEmpty()) {
            b.setNeutralButton("Xóa ghi chú", (d, w) -> {
                CallerNotes.remove(this, number);
                announce("Đã xóa ghi chú cho số này");
                refreshAll();
            });
        }
        b.show();
    }

    private void showCustomAlertDialog(String number, String label) {
        if (number == null || number.isEmpty()) return;
        String[] options = {
                "Chọn nhạc chuông riêng (" + ContactAlerts.getRingtoneTitle(this, number) + ")",
                "Chọn kiểu rung riêng (" + ContactAlerts.VIBRATION_NAMES[ContactAlerts.getVibrationPreset(this, number)] + ")",
                "Đặt lại về mặc định"
        };
        new AlertDialog.Builder(this)
                .setTitle("Chuông & rung riêng: " + label)
                .setItems(options, (d, w) -> {
                    if (w == 0) {
                        ringtoneTargetNumber = number;
                        ringtoneTargetLabel = label;
                        Intent pick = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
                        pick.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_RINGTONE);
                        pick.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
                        pick.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false);
                        String existing = ContactAlerts.getRingtoneUri(this, number);
                        if (!existing.isEmpty()) {
                            pick.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(existing));
                        }
                        try { startActivityForResult(pick, REQ_RINGTONE); }
                        catch (Exception e) { announce("Không mở được danh sách nhạc chuông"); }
                    } else if (w == 1) {
                        pickVibrationPreset(number, label);
                    } else {
                        ContactAlerts.clear(this, number);
                        announce("Đã đặt lại chuông và rung mặc định cho " + label);
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void pickVibrationPreset(String number, String label) {
        int current = ContactAlerts.getVibrationPreset(this, number);
        final int[] chosen = {current};
        new AlertDialog.Builder(this)
                .setTitle("Kiểu rung riêng cho " + label)
                .setSingleChoiceItems(ContactAlerts.VIBRATION_NAMES, current, (d, w) -> {
                    chosen[0] = w;
                    ContactAlerts.previewVibration(this, w);
                })
                .setPositiveButton("Lưu", (d, w) -> {
                    ContactAlerts.setVibrationPreset(this, number, chosen[0]);
                    announce("Đã đặt kiểu rung " + ContactAlerts.VIBRATION_NAMES[chosen[0]] + " cho " + label);
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // ===================== TRÌNH ĐƠN VÀ TÙY CHỌN KHÁC =====================

    private void showMainMenu() {
        String[] items = {"Cài đặt", "Danh sách tổng đài", "Sao lưu và chuyển máy", "SOS khẩn cấp", "Hướng dẫn sử dụng"};
        new AlertDialog.Builder(this).setTitle("Trình đơn")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: SettingsActivity.open(this, SettingsActivity.ROOT); break;
                        case 1: showEmergency(); break;
                        case 2: showBackup(); break;
                        case 3: startActivity(new Intent(this, SosActivity.class)); break;
                        default: showHelp();
                    }
                })
                .setNegativeButton("Đóng", null).show();
    }

    /** Help lines by group: choose a group, tap one, choose the SIM, and it calls. */
    private void showEmergency() {
        String[] groups = new String[Emergency.GROUPS.length];
        for (int i = 0; i < groups.length; i++) groups[i] = Emergency.GROUPS[i] + " (" + Emergency.LINES[i].length + " số)";
        new AlertDialog.Builder(this).setTitle("Danh sách tổng đài")
                .setItems(groups, (d, g) -> {
                    String[][] lines = Emergency.LINES[g];
                    String[] items = new String[lines.length];
                    for (int i = 0; i < items.length; i++) items[i] = PhoneNumbers.pretty(lines[i][0]) + " – " + lines[i][1];
                    new AlertDialog.Builder(this).setTitle("Tổng đài " + Emergency.GROUPS[g].toLowerCase())
                            .setItems(items, (x, w) -> callChoosingSim(lines[w][0]))
                            .setNegativeButton("Quay lại", (x, w) -> showEmergency()).show();
                })
                .setNegativeButton("Đóng", null).show();
    }

    /** Sao lưu và chuyển máy: automatic backups, a backup now, and sending the latest to Google Drive. */
    private void showBackup() {
        int mode = AutoBackup.mode(this);
        long last = AutoBackup.last(this);
        String[] items = {
                "Sao lưu tự động: " + AutoBackup.NAMES[mode] + (last > 0 ? ", lần gần nhất " + Sos.when(last) : ""),
                "Sao lưu ngay cuộc gọi và danh bạ",
                "Gửi bản sao lưu mới nhất lên Google Drive",
                "Khôi phục cuộc gọi từ tệp sao lưu",
                "Khôi phục danh bạ từ tệp sao lưu"};
        new AlertDialog.Builder(this).setTitle("Sao lưu và chuyển máy")
                .setItems(items, (d, w) -> {
                    if (w == 0) new AlertDialog.Builder(this).setTitle("Sao lưu tự động").setSingleChoiceItems(AutoBackup.NAMES, mode, (x, k) -> {
                        x.dismiss();
                        if (k != AutoBackup.OFF && (!granted(Manifest.permission.READ_CALL_LOG) || !granted(Manifest.permission.READ_CONTACTS))) announce("Chưa cấp đủ quyền danh bạ hoặc nhật ký cuộc gọi cho Meridian.");
                        AutoBackup.setMode(this, k);
                        announce(k == AutoBackup.OFF ? "Đã tắt sao lưu tự động" : "Sẽ tự sao lưu " + AutoBackup.NAMES[k].toLowerCase() + ", giữ " + AutoBackup.KEEP + " bản mới nhất");
                    }).setNegativeButton("Hủy", null).show();
                    else if (w == 1) runJob("Đang sao lưu", () -> AutoBackup.run(this) + WHERE, false);
                    else if (w == 2) shareLatestBackup();
                    else chooseRestore(w == 4);
                })
                .setNegativeButton("Đóng", null).show();
    }

    /** Hands the newest backup files to the share sheet, where Google Drive offers “Lưu vào Drive”. */
    private void shareLatestBackup() {
        ArrayList<Uri> uris = new ArrayList<>();
        uris.addAll(AutoBackup.latest(this, BackupStore.CALLS_PREFIX, 1));
        uris.addAll(AutoBackup.latest(this, BackupStore.CONTACTS_PREFIX, 1));
        if (uris.isEmpty()) { announce("Chưa có bản sao lưu nào. Hãy chọn Sao lưu ngay trước."); return; }
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(send, "Chia sẻ bản sao lưu")); }
        catch (Exception x) { announce("Không có ứng dụng nào nhận tệp"); }
    }

    private void showMoreOptions() {
        if (isSelectModeForTab()) {
            showBulkActions();
            return;
        }
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (tab == TAB_KEYPAD) {
            labels.add("Danh sách tổng đài"); actions.add(this::showEmergency);
            labels.add("Thêm số này vào danh bạ"); actions.add(() -> addContact(numberField.getText().toString()));
            labels.add("Nhắn tin tới số này"); actions.add(() -> { String n = numberField.getText().toString(); if (n.isEmpty()) announce("Chưa có số"); else sms(n); });
        } else if (tab == TAB_CALLS) {
            labels.add("Chọn nhiều"); actions.add(() -> startCallSelectMode(null));
            labels.add((newestFirst ? "✓ " : "") + "Sắp xếp từ mới tới cũ"); actions.add(() -> setOrder(true));
            labels.add((!newestFirst ? "✓ " : "") + "Sắp xếp từ cũ tới mới"); actions.add(() -> setOrder(false));
            labels.add("Đánh dấu đã xem tất cả cuộc gọi nhỡ"); actions.add(this::markAllMissedSeen);
            if (granted(Manifest.permission.WRITE_CALL_LOG)) {
                boolean unfiltered = unfilteredCalls();
                labels.add(unfiltered && !allCalls.older ? "Xóa toàn bộ nhật ký cuộc gọi"
                        : "Xóa các cuộc gọi đang hiển thị");
                actions.add(this::confirmClearFilteredCalls);
                if (unfiltered && allCalls.older) {
                    labels.add("Xóa toàn bộ nhật ký, kể cả cuộc gọi cũ chưa hiển thị");
                    actions.add(this::previewEntireLog);
                }
            }
            labels.add("Sao lưu tất cả cuộc gọi"); actions.add(this::backupCalls);
            labels.add("Khôi phục cuộc gọi từ tệp sao lưu"); actions.add(() -> chooseRestore(false));
            labels.add("Làm mới"); actions.add(this::refreshAll);
        } else if (tab == TAB_CONTACTS) {
            labels.add("Chọn nhiều"); actions.add(() -> startContactSelectMode(null));
            labels.add("Thêm liên hệ mới"); actions.add(() -> addContact(""));
            boolean readNumber = prefs.getBoolean("contacts_read_number", true);
            labels.add("Đọc số sau tên: " + (readNumber ? "Đang bật, bấm để tắt" : "Đang tắt, bấm để bật"));
            actions.add(() -> {
                prefs.edit().putBoolean("contacts_read_number", !readNumber).apply();
                contactsAdapter.notifyDataSetChanged();
                announce(readNumber ? "Đã tắt đọc số sau tên. Bấm vào liên hệ để nghe số." : "Đã bật đọc số sau tên");
            });
            labels.add("Hiển thị danh bạ: " + SHOW_NAMES[Math.max(0, Math.min(SHOW_NAMES.length - 1, prefs.getInt("contacts_show", 0)))]);
            actions.add(this::chooseContactsShown);
            labels.add("Chuyển tới chữ cái"); actions.add(this::jumpToLetter);
            labels.add("Sao lưu tất cả danh bạ"); actions.add(this::backupContacts);
            labels.add("Khôi phục danh bạ từ tệp sao lưu"); actions.add(() -> chooseRestore(true));
            labels.add("Đồng bộ danh bạ"); actions.add(this::syncContacts);
        } else {
            return;
        }
        new AlertDialog.Builder(this).setTitle("Tùy chọn khác")
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Đóng", null).show();
    }

    // ===================== CHỌN NHIỀU & THAO TÁC MỞ RỘNG =====================

    private boolean isSelectModeForTab() {
        return (tab == TAB_CALLS && callSelectMode) || (tab == TAB_CONTACTS && contactSelectMode);
    }

    private void exitSelectMode(boolean speak) {
        boolean had = callSelectMode || contactSelectMode;
        callSelectMode = false;
        contactSelectMode = false;
        updateSelectionBack();
        selectedCallIds.clear();
        selectedContactIds.clear();
        if (callsAdapter != null) {
            callsAdapter.notifyDataSetChanged();
            updateCallsSummary();
        }
        if (contactsAdapter != null) contactsAdapter.notifyDataSetChanged();
        if (speak && had) announce("Đã thoát chế độ chọn nhiều");
    }

    private void rememberPickedCall(CallEntry c) {
        selectedCallGroups.put(c.id, callIds(Collections.singletonList(c)));
    }

    private void startCallSelectMode(CallEntry first) {
        callSelectMode = true;
        updateSelectionBack();
        selectedCallIds.clear();
        if (first != null) rememberPickedCall(first);
        if (callsAdapter != null) {
            callsAdapter.notifyDataSetChanged();
            updateCallsSummary();
        }
        announce(first != null ? "Chọn nhiều, đã chọn 1 mục. Chạm vào cuộc gọi để chọn thêm, hoặc mở Tùy chọn khác." : "Chọn nhiều, đã chọn 0 mục");
    }

    private void startContactSelectMode(Contact first) {
        if (tab != TAB_CONTACTS) {
            if (first != null && !shownFor(prefs.getInt("contacts_show", 0), first.sources)) {
                announce("Liên hệ này đang bị ẩn bởi bộ lọc Danh bạ");
                return;
            }
            selectTab(TAB_CONTACTS, false);
        }
        contactSelectMode = true;
        updateSelectionBack();
        selectedContactIds.clear();
        if (first != null) selectedContactIds.add(first.id);
        if (contactsAdapter != null) contactsAdapter.notifyDataSetChanged();
        announce(first != null ? "Chọn nhiều, đã chọn 1 liên hệ. Chạm vào liên hệ để chọn thêm, hoặc mở Tùy chọn khác." : "Chọn nhiều, đã chọn 0 liên hệ");
    }

    private void toggleCallSelection(CallEntry c) {
        if (c == null) return;
        boolean added = !selectedCallIds.remove(c.id);
        if (added) rememberPickedCall(c);
        if (callsAdapter != null) callsAdapter.notifyDataSetChanged();
        String who = !c.name.isEmpty() ? c.name : PhoneNumbers.pretty(c.number);
        announce((added ? "Đã chọn " : "Đã bỏ chọn ") + who + ", tổng " + selectedCallIds.size() + " mục");
    }

    private void toggleContactSelection(Contact c) {
        if (c == null) return;
        boolean added = selectedContactIds.add(c.id);
        if (!added) selectedContactIds.remove(c.id);
        if (contactsAdapter != null) contactsAdapter.notifyDataSetChanged();
        announce((added ? "Đã chọn " : "Đã bỏ chọn ") + c.name + ", tổng " + selectedContactIds.size() + " liên hệ");
    }

    private void selectAllInCurrentTab() {
        if (tab == TAB_CALLS) {
            selectedCallIds.clear();
            for (CallEntry c : shownCalls) rememberPickedCall(c);
            if (callsAdapter != null) callsAdapter.notifyDataSetChanged();
            announce("Đã chọn tất cả " + selectedCallIds.size() + " mục");
        } else if (tab == TAB_CONTACTS) {
            selectedContactIds.clear();
            for (Contact c : shownContacts) selectedContactIds.add(c.id);
            if (contactsAdapter != null) contactsAdapter.notifyDataSetChanged();
            announce("Đã chọn tất cả " + selectedContactIds.size() + " liên hệ");
        }
    }

    private void clearSelectionInCurrentTab() {
        if (tab == TAB_CALLS) {
            selectedCallIds.clear();
            if (callsAdapter != null) callsAdapter.notifyDataSetChanged();
            announce("Đã bỏ chọn tất cả");
        } else if (tab == TAB_CONTACTS) {
            selectedContactIds.clear();
            if (contactsAdapter != null) contactsAdapter.notifyDataSetChanged();
            announce("Đã bỏ chọn tất cả");
        }
    }

    private void showBulkActions() {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (tab == TAB_CALLS && callSelectMode) {
            int count = selectedCallIds.size();
            labels.add("Chọn tất cả (" + shownCalls.size() + ")"); actions.add(this::selectAllInCurrentTab);
            if (count > 0) {
                labels.add("Bỏ chọn tất cả"); actions.add(this::clearSelectionInCurrentTab);
                if (granted(Manifest.permission.WRITE_CALL_LOG)) {
                    labels.add("Xóa " + count + " mục đã chọn"); actions.add(this::confirmDeleteSelectedCalls);
                }
                labels.add("Chặn các số đã chọn"); actions.add(this::confirmBlockSelectedCalls);
                labels.add("Sao chép các số đã chọn"); actions.add(this::copySelectedCallNumbers);
            }
            labels.add("Thoát chọn nhiều"); actions.add(() -> exitSelectMode(true));
            new AlertDialog.Builder(this).setTitle("Chọn nhiều: đã chọn " + count + " mục")
                    .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                    .setNegativeButton("Đóng", null).show();
        } else if (tab == TAB_CONTACTS && contactSelectMode) {
            int count = selectedContactIds.size();
            labels.add("Chọn tất cả (" + shownContacts.size() + ")"); actions.add(this::selectAllInCurrentTab);
            if (count > 0) {
                labels.add("Bỏ chọn tất cả"); actions.add(this::clearSelectionInCurrentTab);
                if (granted(Manifest.permission.WRITE_CONTACTS)) {
                    labels.add("Xóa " + count + " liên hệ đã chọn"); actions.add(this::confirmDeleteSelectedContacts);
                }
                labels.add("Chặn các liên hệ đã chọn"); actions.add(this::confirmBlockSelectedContacts);
                labels.add("Chia sẻ các liên hệ đã chọn"); actions.add(this::shareSelectedContacts);
            }
            labels.add("Thoát chọn nhiều"); actions.add(() -> exitSelectMode(true));
            new AlertDialog.Builder(this).setTitle("Chọn nhiều: đã chọn " + count + " liên hệ")
                    .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                    .setNegativeButton("Đóng", null).show();
        }
    }

    private void confirmDeleteSelectedCalls() {
        List<CallEntry> picked = new ArrayList<>();
        // A refresh can regroup calls under an unchanged leading ID.
        for (CallEntry c : shownCalls) if (selectedCallIds.contains(c.id)
                && selectedCallGroups.get(c.id).equals(callIds(Collections.singletonList(c)))) picked.add(c);
        if (picked.isEmpty() || picked.size() != selectedCallIds.size()) {
            exitSelectMode(false);
            announce("Danh sách đã thay đổi. Hãy chọn lại cuộc gọi.");
            return;
        }
        confirmRemoval(callIds(picked), "Chỉ các cuộc gọi thuộc " + picked.size() + " mục đã chọn.", true);
    }

    private void confirmBlockSelectedCalls() {
        Map<String, String> toBlock = new java.util.LinkedHashMap<>();
        for (CallEntry c : shownCalls) {
            if (!selectedCallIds.contains(c.id) || c.number.isEmpty() || BlockList.isEmergency(c.number)) continue;
            toBlock.put(PhoneNumbers.key(c.number), c.number + "|" + c.name);
        }
        if (toBlock.isEmpty()) { announce("Không có số hợp lệ để chặn"); return; }
        new AlertDialog.Builder(this).setTitle("Chặn " + toBlock.size() + " số đã chọn?")
                .setPositiveButton("Chặn", (d, w) -> {
                    for (String val : toBlock.values()) {
                        int sep = val.indexOf('|');
                        String num = sep >= 0 ? val.substring(0, sep) : val;
                        String nm = sep >= 0 ? val.substring(sep + 1) : "";
                        BlockList.add(this, num, nm);
                    }
                    int count = toBlock.size();
                    exitSelectMode(false);
                    announce("Đã chặn " + count + " số");
                    applyFilters();
                })
                .setNegativeButton("Hủy", null).show();
    }

    private void copySelectedCallNumbers() {
        Set<String> seen = new LinkedHashSet<>();
        for (CallEntry c : shownCalls) {
            if (selectedCallIds.contains(c.id) && !c.number.isEmpty()) seen.add(PhoneNumbers.pretty(c.number));
        }
        if (seen.isEmpty()) { announce("Không có số nào để sao chép"); return; }
        PhoneHost.setClipboard(this, "Số điện thoại", String.join("\n", seen));
        announce("Đã sao chép " + seen.size() + " số điện thoại");
        exitSelectMode(false);
    }

    private void confirmDeleteSelectedContacts() {
        List<Contact> picked = new ArrayList<>();
        for (Contact c : shownContacts) if (selectedContactIds.contains(c.id)) picked.add(c);
        if (picked.isEmpty()) { announce("Chưa chọn liên hệ nào"); return; }
        new AlertDialog.Builder(this).setTitle("Xóa " + picked.size() + " liên hệ đã chọn?")
                .setMessage("Toàn bộ bản lưu của các liên hệ này trên máy sẽ bị xóa.")
                .setPositiveButton("Xóa", (d, w) -> background.execute(() -> {
                    int deleted = 0;
                    for (Contact c : picked) {
                        List<Long> ids = c.ids.isEmpty() ? Collections.singletonList(c.id) : c.ids;
                        List<ContactStore.Copy> copies = ContactStore.copies(this, ids);
                        boolean any = false;
                        for (ContactStore.Copy copy : copies) {
                            if (ContactStore.delete(this, copy, c.name, c.numbers)) any = true;
                        }
                        if (any) deleted++;
                    }
                    final int total = deleted;
                    main.post(() -> {
                        exitSelectMode(false);
                        announce(total > 0 ? "Đã xóa " + total + " liên hệ" : "Không xóa được liên hệ nào");
                        refreshAll();
                    });
                }))
                .setNegativeButton("Hủy", null).show();
    }

    private void confirmBlockSelectedContacts() {
        List<Contact> picked = new ArrayList<>();
        for (Contact c : shownContacts) if (selectedContactIds.contains(c.id) && !c.numbers.isEmpty()) picked.add(c);
        if (picked.isEmpty()) { announce("Chưa chọn liên hệ nào có số điện thoại"); return; }
        new AlertDialog.Builder(this).setTitle("Chặn " + picked.size() + " liên hệ đã chọn?")
                .setPositiveButton("Chặn", (d, w) -> {
                    int blocked = 0;
                    for (Contact c : picked) {
                        for (String n : c.numbers) if (!BlockList.isEmergency(n)) { BlockList.add(this, n, c.name); blocked++; }
                    }
                    exitSelectMode(false);
                    announce("Đã chặn " + blocked + " số từ các liên hệ đã chọn");
                    applyFilters();
                })
                .setNegativeButton("Hủy", null).show();
    }

    private void shareSelectedContacts() {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Contact c : shownContacts) {
            if (!selectedContactIds.contains(c.id)) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(c.name);
            if (!c.numbers.isEmpty()) {
                sb.append(": ");
                for (int i = 0; i < c.numbers.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(PhoneNumbers.pretty(c.numbers.get(i)));
                }
            }
            count++;
        }
        if (count == 0) { announce("Chưa chọn liên hệ nào"); return; }
        sharePlainText("Chia sẻ liên hệ", sb.toString());
        exitSelectMode(false);
    }

    private void editNumberBeforeCall(String number) {
        String clean = PhoneNumbers.clean(number);
        selectTab(TAB_KEYPAD, false);
        numberField.setText(clean);
        numberField.setSelection(clean.length());
        announce("Đã đưa số " + PhoneNumbers.spoken(clean) + " ra bàn phím để chỉnh sửa");
    }

    private void shareNumber(String number, String name) {
        if (number == null || number.isEmpty()) { announce("Không có số để chia sẻ"); return; }
        String text = (name != null && !name.isEmpty() ? name + ": " : "") + PhoneNumbers.pretty(number);
        sharePlainText("Chia sẻ số điện thoại", text);
    }

    private void shareContact(Contact c) {
        if (c == null) return;
        StringBuilder sb = new StringBuilder(c.name);
        if (!c.numbers.isEmpty()) {
            sb.append(": ");
            for (int i = 0; i < c.numbers.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(PhoneNumbers.pretty(c.numbers.get(i)));
            }
        }
        sharePlainText("Chia sẻ liên hệ", sb.toString());
    }

    private void sharePlainText(String chooserTitle, String text) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        try { startActivity(Intent.createChooser(send, chooserTitle)); }
        catch (Exception e) { announce("Không có ứng dụng nào để chia sẻ"); }
    }

    private void assignSpeedDialForContact(Contact c) {
        if (c == null || c.numbers.isEmpty()) { announce("Liên hệ chưa có số điện thoại"); return; }
        pickNumber(c, num -> {
            String[] keys = new String[9];
            for (int i = 1; i <= 9; i++) {
                SpeedDial.Entry cur = SpeedDial.get(this, String.valueOf(i));
                keys[i - 1] = "Phím " + i + (cur == null ? " (trống)" : " (đang gán: " + cur.label() + ")");
            }
            new AlertDialog.Builder(this).setTitle("Gán phím gọi nhanh cho " + c.name)
                    .setItems(keys, (d, w) -> {
                        int key = w + 1;
                        SpeedDial.put(this, key, num, c.name);
                        announce("Đã gán phím " + key + " cho " + c.name);
                    })
                    .setNegativeButton("Hủy", null).show();
        });
    }

    private void deleteAllCallsForNumber(String number) {
        String identity = CallLogRemoval.identity(number);
        if (identity.isEmpty()) { announce("Không xác định được số. Hãy chọn từng cuộc gọi."); return; }
        Set<Long> ids = new LinkedHashSet<>();
        for (CallEntry entry : allCalls) {
            if (identity.equals(CallLogRemoval.identity(entry.number))) ids.add(entry.id);
        }
        confirmRemoval(ids, "Các cuộc gọi đã tải của số " + number + ", không giới hạn theo bộ lọc."
                + (allCalls.older ? " Chỉ xét 3.000 cuộc gọi mới nhất." : ""), false);
    }

    private void markAllMissedSeen() {
        MissedCalls.clear(getApplicationContext());
        if (granted(Manifest.permission.WRITE_CALL_LOG)) {
            background.execute(() -> {
                try {
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put(CallLog.Calls.NEW, 0);
                    cv.put(CallLog.Calls.IS_READ, 1);
                    getContentResolver().update(CallLog.Calls.CONTENT_URI, cv,
                            CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND (" + CallLog.Calls.NEW + "=1 OR " + CallLog.Calls.IS_READ + "=0)", null);
                } catch (Exception ignored) {}
                main.post(() -> announce("Đã đánh dấu đã xem tất cả cuộc gọi nhỡ"));
            });
        } else {
            announce("Đã xóa thông báo cuộc gọi nhỡ");
        }
    }

    private boolean unfilteredCalls() {
        return callFilter == FILTER_ALL && (search == null || search.getText().toString().trim().isEmpty());
    }

    private void confirmClearFilteredCalls() {
        String scope = unfilteredCalls() && !allCalls.older
                ? "Toàn bộ nhật ký cuộc gọi đã tải."
                : "Chỉ các cuộc gọi đang hiển thị. Bộ lọc: " + FILTER_NAMES[callFilter] + "."
                        + (search != null && search.getText().toString().trim().length() > 0
                            ? " Chỉ trong kết quả tìm kiếm." : "")
                        + (allCalls.older ? " Chỉ xét 3.000 cuộc gọi mới nhất." : "");
        confirmRemoval(callIds(shownCalls), scope, false);
    }

    private void previewEntireLog() {
        if (!unfilteredCalls() || !readyForRemoval()) return;
        callRemovalBusy = true;
        announce("Đang đếm toàn bộ nhật ký cuộc gọi.");
        background.execute(() -> {
            Set<Long> ids = CallLogRemoval.snapshotAll(getContentResolver());
            main.post(() -> {
                callRemovalBusy = false;
                if (isFinishing() || isDestroyed()) return;
                if (ids == null || !unfilteredCalls() || tab != TAB_CALLS || callSelectMode) {
                    announce("Không thể xác nhận toàn bộ nhật ký. Chưa xóa cuộc gọi nào.");
                    return;
                }
                confirmRemoval(ids, "Toàn bộ nhật ký cuộc gọi, kể cả cuộc gọi cũ chưa hiển thị."
                        + " Không xóa các cuộc gọi mới phát sinh sau khi đếm.", false);
            });
        });
    }

    // ===================== SAO LƯU VÀ KHÔI PHỤC =====================

    private interface Job { String run() throws Exception; }

    private void runJob(String working, Job job, boolean reload) {
        announce(working);
        background.execute(() -> {
            String result;
            try { result = job.run(); } catch (Exception e) { result = "Không thực hiện được: " + e.getMessage(); }
            final String text = result;
            main.post(() -> {
                if (isFinishing()) return;
                announce(text);
                new AlertDialog.Builder(this).setTitle("Sao lưu và khôi phục").setMessage(text).setPositiveButton("Đóng", null).show();
                if (reload) refreshAll();
            });
        });
    }

    private static final String WHERE = "\n\nTệp nằm trong thư mục " + BackupStore.dirLabel()
            + ", có thêm bản sao trong Download/" + BackupStore.DOWNLOAD_FOLDER + " để không mất khi gỡ ứng dụng.";

    private void backupCalls() {
        if (!granted(Manifest.permission.READ_CALL_LOG)) { announce("Chưa cấp quyền đọc nhật ký cuộc gọi cho Meridian."); return; }
        runJob("Đang sao lưu cuộc gọi", () -> BackupStore.backupCalls(this) + WHERE, false);
    }

    private void backupContacts() {
        if (!granted(Manifest.permission.READ_CONTACTS)) { announce("Chưa cấp quyền đọc danh bạ cho Meridian."); return; }
        List<Backup.Card> cards = new ArrayList<>();
        for (Contact c : allContacts) {
            Backup.Card card = new Backup.Card();
            card.name = c.name;
            card.numbers.addAll(c.numbers);
            cards.add(card);
        }
        runJob("Đang sao lưu danh bạ", () -> BackupStore.backupContacts(this, cards) + WHERE, false);
    }

    private void chooseRestore(boolean contacts) {
        String need = contacts ? Manifest.permission.WRITE_CONTACTS : Manifest.permission.WRITE_CALL_LOG;
        if (!granted(need)) { announce("Chưa cấp quyền ghi dữ liệu cho Meridian."); return; }
        List<java.io.File> files = BackupStore.files(this, contacts ? BackupStore.CONTACTS_PREFIX : BackupStore.CALLS_PREFIX);
        String[] items = new String[files.size() + 1];
        for (int i = 0; i < files.size(); i++) items[i] = files.get(i).getName();
        items[files.size()] = "Chọn tệp khác (ví dụ trong Tải xuống)";
        new AlertDialog.Builder(this).setTitle(contacts ? "Khôi phục danh bạ từ tệp" : "Khôi phục cuộc gọi từ tệp")
                .setItems(items, (d, w) -> {
                    if (w < files.size()) restore(contacts, Uri.fromFile(files.get(w)));
                    else {
                        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                        try { startActivityForResult(pick, contacts ? REQ_RESTORE_CONTACTS : REQ_RESTORE_CALLS); }
                        catch (Exception e) { announce("Không mở được trình chọn tệp"); }
                    }
                })
                .setNegativeButton("Hủy", null).show();
    }

    private void restore(boolean contacts, Uri uri) {
        if (contacts) {
            java.util.Set<String> keys = new java.util.HashSet<>(), names = new java.util.HashSet<>();
            for (Contact c : allContacts) { names.add(fold(c.name)); for (String n : c.numbers) keys.add(PhoneNumbers.key(n)); }
            runJob("Đang khôi phục danh bạ", () -> BackupStore.restoreContacts(this, BackupStore.read(this, uri), keys, names), true);
        } else {
            runJob("Đang khôi phục cuộc gọi", () -> BackupStore.restoreCalls(this, BackupStore.read(this, uri)), true);
        }
    }

    private void setOrder(boolean newest) {
        newestFirst = newest;
        prefs.edit().putBoolean("newest_first", newest).apply();
        applyFilters();
        announce(newest ? "Mới nhất trước" : "Cũ nhất trước");
    }

    private void jumpToLetter() {
        Set<String> letters = new LinkedHashSet<>();
        for (Contact c : shownContacts) if (!c.name.isEmpty()) letters.add(fold(c.name.substring(0, 1)).toUpperCase(Locale.ROOT));
        if (letters.isEmpty()) { announce("Danh bạ trống"); return; }
        final String[] items = letters.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Chuyển tới chữ cái")
                .setItems(items, (d, w) -> {
                    for (int i = 0; i < shownContacts.size(); i++) {
                        String name = shownContacts.get(i).name;
                        if (!name.isEmpty() && fold(name.substring(0, 1)).toUpperCase(Locale.ROOT).equals(items[w])) {
                            contactsList.setSelection(i);
                            announce("Chữ " + items[w] + ", " + name);
                            return;
                        }
                    }
                }).show();
    }

    private void showHelp() {
        String text = "Hàng trên cùng: Trình đơn bên trái, ô Tìm kiếm ở giữa, Tùy chọn khác bên phải.\n\n"
                + "Ba thẻ dưới cùng: Bàn phím, Cuộc gọi, Danh bạ.\n\n"
                + "Bàn phím: bấm số trên bàn phím lớn. Ô số ở trên cùng; nhấn giữ ô số để nhập số bằng giọng nói. "
                + "Nút Xóa nằm dưới phím thăng, nhấn giữ để xóa hết. Nút gọi ghi rõ SIM và nhà mạng. Nhấn giữ phím 0 để nhập dấu cộng.\n\n"
                + "Cuộc gọi: cuộc gọi mới nhất ở trên cùng. Tùy chọn khác để lọc cuộc gọi đi, đến, nhỡ, bị từ chối và đổi thứ tự.\n\n"
                + "Danh bạ: xếp theo chữ cái A đến Z. Tùy chọn khác có Chuyển tới chữ cái.\n\n"
                + "Mỗi dòng có nút Gọi bên phải; nếu máy có hai SIM sẽ hỏi gọi bằng SIM nào. Với Meridian, dùng thao tác nhanh trên dòng để gọi bằng SIM 1, SIM 2, nhắn tin, sao chép.\n\n"
                + "Phím tắt nhanh: gán số 1 đến 9 hoặc 11 đến 99 trong Cài đặt chung; trên bàn phím bấm số đó rồi bấm Gọi.\n\n"
                + "Vào Trình đơn, Cài đặt, Cài đặt cuộc gọi để đặt làm ứng dụng Điện thoại mặc định khi muốn dùng màn hình cuộc gọi đến, đọc tên người gọi, lắc điện thoại và ghi âm cuộc gọi qua Meridian Recorder.\n\n"
                + "Dưới mỗi số có nhà mạng gốc (theo đầu số) hoặc tỉnh của số máy bàn.\n\n"
                + "SOS khẩn cấp (Trình đơn): thêm số người thân rồi gắn lệnh “Điện thoại: Bật hoặc dừng gọi khẩn cấp SOS” vào cử chỉ, lệnh giọng nói hoặc Menu Meridian. "
                + "Khi kích hoạt, máy đếm ngược, gọi lần lượt từng người, mỗi người 3 lần cho tới khi có người nghe máy và gửi tin nhắn vị trí sau mỗi cuộc gọi. Bấm Dừng SOS để dừng.\n\n"
                + "Sao lưu và chuyển máy (Trình đơn): sao lưu tự động hằng ngày hoặc hằng tuần, và gửi bản sao lưu lên Google Drive để khôi phục trên máy mới.";
        new AlertDialog.Builder(this).setTitle("Hướng dẫn sử dụng").setMessage(text).setPositiveButton("Đóng", null).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK && data != null) {
            if (!ReaderAccess.allow(this)) return;
            String n = PhoneNumbers.clean(data.getStringExtra(VoiceDialActivity.EXTRA_NUMBER));
            if (!n.isEmpty()) {
                selectTab(TAB_KEYPAD, false);
                numberField.setText(n);
                numberField.setSelection(numberField.getText().length());
                main.postDelayed(() -> announce("Đã nhập " + PhoneNumbers.spoken(n) + (nameByNumber.containsKey(PhoneNumbers.key(n)) ? ", " + nameByNumber.get(PhoneNumbers.key(n)) : "")), 500);
            }
        }
        if (requestCode == REQ_DIALER) {
            boolean ok = SettingsActivity.isDefaultDialer(this);
            announce(ok ? "Đã đặt làm ứng dụng Điện thoại mặc định" : "Chưa đặt làm ứng dụng Điện thoại mặc định");
        }
        if ((requestCode == REQ_RESTORE_CALLS || requestCode == REQ_RESTORE_CONTACTS) && resultCode == RESULT_OK && data != null && data.getData() != null) {
            restore(requestCode == REQ_RESTORE_CONTACTS, data.getData());
        }
        if (requestCode == REQ_RINGTONE && resultCode == RESULT_OK && data != null && ringtoneTargetNumber != null) {
            @SuppressWarnings("deprecation")
            Uri picked = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            ContactAlerts.setRingtone(this, ringtoneTargetNumber, picked);
            String title = ContactAlerts.getRingtoneTitle(this, ringtoneTargetNumber);
            announce("Đã đặt nhạc chuông " + title + " cho " + (ringtoneTargetLabel == null ? PhoneNumbers.pretty(ringtoneTargetNumber) : ringtoneTargetLabel));
            ringtoneTargetNumber = null;
            ringtoneTargetLabel = null;
        }
    }

    /** TextWatcher that only needs "after change". */
    private static final class SimpleWatcher implements TextWatcher {
        final Runnable after;
        SimpleWatcher(Runnable after) { this.after = after; }
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void afterTextChanged(Editable s) { after.run(); }
    }
}
