package com.khiemthi.dienthoai;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.tts.Voice;
import android.telecom.TelecomManager;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Cài đặt: chung, cuộc gọi, ghi âm cuộc gọi, and the pages under them. One page per screen; Back goes up. */
public class SettingsActivity extends Activity {
    static final String PAGE = "page", ENGINE = "engine";
    static final int ROOT = 0, GENERAL = 1, CALL = 2, SPEED = 4, TIMERS = 9, BLOCKS = 10, FORWARD = 11, FAKE = 12;
    private static final int REQ_PICK_CONTACT = 10, REQ_DIALER = 11, REQ_RINGTONE = 12, REQ_RING_FILE = 13, REQ_TIMER_CONTACT = 14, REQ_BLOCK_CONTACT = 15, REQ_FORWARD_CONTACT = 16;

    private PhoneAppearance ui;
    private int page;
    private LinearLayout list;
    private TextView heading;
    private String focusAfterRender;
    private int pendingSpeedKey;

    // giọng đọc


    static void open(Context c, int page) { c.startActivity(new Intent(c, SettingsActivity.class).putExtra(PAGE, page)); }

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle savedInstanceState) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(savedInstanceState);
        ui = new PhoneAppearance(this);
        ui.applyWindowBars(this, false);
        page = getIntent().getIntExtra(PAGE, ROOT);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(10), dp(12), dp(8));
        Button back = new Button(this);
        back.setText("Trở về");
        back.setContentDescription("Trở về");
        ui.styleSoftButton(back);
        back.setOnClickListener(v -> finish());
        heading = new TextView(this);
        ui.styleHeading(heading);
        heading.setPadding(dp(12), 0, dp(4), 0);
        bar.addView(back, new LinearLayout.LayoutParams(-2, dp(48)));
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(bar);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(28));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        root.requestApplyInsets();

    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
    }

    private void render() {
        list.removeAllViews();
        switch (page) {
            case GENERAL: general(); break;
            case CALL: callPage(); break;
            case SPEED: speedPage(); break;
            case TIMERS: timersPage(); break;
            case BLOCKS: blocksPage(); break;
            case FORWARD: forwardPage(); break;
            case FAKE: fakePage(); break;
            default: rootPage();
        }
        setTitle(heading.getText());
        if (focusAfterRender != null) {
            View v = list.findViewWithTag(focusAfterRender);
            focusAfterRender = null;
            if (v != null) v.post(() -> v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        }
    }

    // ---------- building blocks ----------

    private Button link(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        ui.styleCardButton(b);
        b.setTag(label.split(":")[0]);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        list.addView(b, lp);
        return b;
    }

    private void toggle(String label, String key) {
        Switch s = new Switch(this);
        s.setText(label);
        ui.styleSwitch(s);
        s.setTag(key);
        s.setChecked(Prefs.bool(this, key));
        s.setOnCheckedChangeListener((v, on) -> {
            Prefs.get(this).edit().putBoolean(key, on).apply();
            focusAfterRender = key;
            render();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        list.addView(s, lp);
    }

    /** "Label: current value" that opens a single-choice list. */
    private void choice(String label, String key, String[] names) {
        int current = Math.max(0, Math.min(names.length - 1, Prefs.integer(this, key)));
        link(label + ": " + names[current], () -> new AlertDialog.Builder(this).setTitle(label)
                .setSingleChoiceItems(names, current, (d, w) -> {
                    Prefs.get(this).edit().putInt(key, w).apply();
                    d.dismiss();
                    focusAfterRender = label;
                    render();
                })
                .setNegativeButton("Hủy", null).show());
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleNote(t);
        list.addView(t);
    }

    private void section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleSection(t);
        list.addView(t);
    }

    private void say(String text) { PhoneHost.speak(this, list, text, true); }

    // ---------- pages ----------

    private void rootPage() {
        heading.setText("Cài đặt");
        link("Cài đặt chung", () -> open(this, GENERAL));
        link("Cài đặt cuộc gọi", () -> open(this, CALL));
        link("Ghi âm cuộc gọi (Mở Ghi âm Meridian)", () -> {
            if (!MeridianRecorderBridge.openRecorderApp(this)) {
                say("Chưa cài ứng dụng Ghi âm Meridian. Hãy cài trong Kho ứng dụng Meridian.");
            }
        });
    }

    private void general() {
        heading.setText("Cài đặt chung");
        section("Đọc to tên người gọi");
        toggle("Đọc to tên người gọi (dùng giọng đọc Meridian)", Prefs.ANNOUNCE);
        if (Prefs.bool(this, Prefs.ANNOUNCE)) {
            choice("Số lần đọc lặp lại", Prefs.ANNOUNCE_REPEAT, Prefs.REPEAT_NAMES);
            link("Câu đọc: " + Prefs.announceText(Prefs.text(this, Prefs.ANNOUNCE_TEXT), "Nguyễn Văn An"), this::chooseAnnounceText);
        }

        section("Lắc điện thoại");
        toggle("Lắc điện thoại để thao tác cuộc gọi", Prefs.SHAKE);
        if (Prefs.bool(this, Prefs.SHAKE)) {
            choice("Cường độ lắc", Prefs.SHAKE_STRENGTH, Prefs.STRENGTH_NAMES);
            choice("Khi có cuộc gọi đến, lắc để", Prefs.SHAKE_RINGING, Prefs.SHAKE_RINGING_NAMES);
            choice("Trong cuộc gọi, lắc để", Prefs.SHAKE_IN_CALL, Prefs.SHAKE_IN_CALL_NAMES);
        }

        section("Bàn phím");
        link("Phím tắt nhanh: " + SpeedDial.all(this).size() + " số đã gán", () -> open(this, SPEED));
        choice("Cách nhập bàn phím", Prefs.KEY_INPUT, Prefs.KEY_INPUT_NAMES);
        choice("Cách đọc khi bấm phím", Prefs.KEY_ECHO, Prefs.KEY_ECHO_NAMES);
        choice("Âm thanh khi bấm phím", Prefs.KEY_SOUND, Prefs.KEY_SOUND_NAMES);
        choice("Rung khi bấm phím", Prefs.KEY_VIBRATE, Prefs.KEY_VIBRATE_NAMES);
        toggle("Gợi ý số khi bấm bàn phím", Prefs.DIAL_SUGGESTIONS);
        toggle("Xác nhận trước khi gọi từ bàn phím", Prefs.CONFIRM_DIAL);
        toggle("Giữ số trên bàn phím sau khi gọi", Prefs.KEEP_DIAL_NUMBER);
    }

    private void callPage() {
        heading.setText("Cài đặt cuộc gọi");
        section("Nhạc chuông");
        link("Nhạc chuông: " + Ringtones.currentName(this), this::chooseRingtone);
        link("Thời gian đổ chuông tối đa", () -> new AlertDialog.Builder(this).setTitle("Thời gian đổ chuông")
                .setMessage(Ringtones.DURATION_INFO).setPositiveButton("Đóng", null).show());
        section("Hẹn giờ tắt cuộc gọi");
        toggle("Hẹn giờ tắt cuộc gọi", Prefs.TIMER_ON);
        if (Prefs.bool(this, Prefs.TIMER_ON)) {
            choice("Áp dụng cho", Prefs.TIMER_SCOPE, Prefs.TIMER_SCOPE_NAMES);
            if (Prefs.integer(this, Prefs.TIMER_SCOPE) == 0) {
                int m = Prefs.integer(this, Prefs.TIMER_MINUTES);
                link("Tự kết thúc sau: " + m + " phút", () -> chooseMinutes("Tự kết thúc sau", m, v -> {
                    Prefs.get(this).edit().putInt(Prefs.TIMER_MINUTES, v).apply();
                    focusAfterRender = "Tự kết thúc sau";
                    render();
                }));
            }
            link("Số và liên hệ có giờ riêng: " + CallTimer.all(this).size(), () -> open(this, TIMERS));
        }
        section("SIM cho cuộc gọi");
        choice("SIM mặc định khi gọi", Prefs.DEFAULT_SIM, SimCards.DEFAULT_NAMES);
        section("Chặn và chuyển hướng");
        link("Chặn cuộc gọi: " + BlockList.all(this).size() + " số bị chặn", () -> open(this, BLOCKS));
        link("Chuyển hướng cuộc gọi: " + (Prefs.bool(this, Prefs.FORWARD_ON) ? "Đang bật" : "Đang tắt"), () -> open(this, FORWARD));
        section("Loa ngoài");
        toggle("Tự bật loa ngoài khi gọi đi", Prefs.SPEAKER_OUT);
        toggle("Tự bật loa ngoài khi nghe cuộc gọi đến", Prefs.SPEAKER_IN);
        section("Trong cuộc gọi");
        toggle("Rung khi cuộc gọi được kết nối", Prefs.VIBRATE_CONNECT);
        toggle("Rung khi cuộc gọi kết thúc", Prefs.VIBRATE_END);
        toggle("Tắt màn hình khi áp tai (cảm biến tiệm cận)", Prefs.PROXIMITY);
        toggle("Bảng thao tác nhanh sau cuộc gọi", Prefs.AFTER_CALL);
        link("Thông tin SIM", () -> {
            List<SimCards.Sim> sims = SimCards.list(this);
            StringBuilder t = new StringBuilder();
            for (SimCards.Sim s : sims) t.append(s.name(true)).append('\n');
            if (sims.isEmpty()) t.append("Không tìm thấy SIM, hoặc chưa có quyền đọc thông tin SIM.");
            new AlertDialog.Builder(this).setTitle("Thông tin SIM").setMessage(t.toString().trim()).setPositiveButton("Đóng", null).show();
        });
    }

    private void fakePage() {
        heading.setText("Cuộc gọi giả");
        if (!ReaderAccess.enabled(this)) { note(ReaderAccess.MESSAGE); return; }
        note("Tạo cuộc gọi đến giả lập hoạt động giống hệt cuộc gọi thật qua hệ thống cuộc gọi Android (Telecom).");
        FakeConnectionService.register(this);
        boolean featureOn = FakeCalls.isFeatureEnabled(this);
        boolean telecomOn = FakeConnectionService.enabled(this);
        boolean active = featureOn && telecomOn;

        Button toggleBtn = link("Cuộc gọi giả: " + (active ? "Đang bật (bấm để tắt)" : "Đang tắt (bấm để bật)"), () -> {
            if (active) {
                FakeCalls.setFeatureEnabled(this, false);
                say("Đã tắt Cuộc gọi giả");
                focusAfterRender = "Bật tắt cuộc gọi giả";
                render();
                return;
            }
            if (FakeConnectionService.enabled(this)) {
                FakeCalls.setFeatureEnabled(this, true);
                say("Đã bật Cuộc gọi giả");
                focusAfterRender = "Bật tắt cuộc gọi giả";
                render();
                return;
            }
            showConnectFakeCallDialog();
        });
        toggleBtn.setTag("Bật tắt cuộc gọi giả");

        if (!active) {
            if (featureOn && !telecomOn) {
                note("Bạn chưa bật mục Trợ lý gọi trong Tài khoản gọi của máy. Cuộc gọi giả chỉ hoạt động sau khi bật kết nối này.");
                link("Mở Tài khoản gọi để bật Trợ lý gọi", this::showConnectFakeCallDialog);
            } else {
                note("Cuộc gọi giả đang tắt. Bật công tắc ở trên và kết nối tài khoản gọi Trợ lý gọi để sử dụng.");
            }
            return;
        }

        Button create = link("＋ Tạo cuộc gọi mới", () -> startActivity(new Intent(this, FakeCallEditActivity.class)));
        create.setTag("Tạo cuộc gọi mới");
        List<FakeCalls.Call> all = FakeCalls.saved(this);
        if (all.isEmpty()) {
            note("Chưa có cuộc gọi nào.");
        } else {
            section("Các cuộc gọi đã tạo");
            long now = System.currentTimeMillis();
            for (FakeCalls.Call c : all) {
                long next = c.on ? c.nextRing(now) : 0;
                String text = c.who() + " · " + (c.on ? "Bật" : "Tắt") + "\n" + c.schedule()
                        + (next > 0 ? "\nLần tới: " + FakeSchedule.when(next) : "")
                        + (c.reminderMode ? "\nNhắc việc có xác nhận (gọi lại sau " + c.reminderSnoozeMin + " phút)" : "");
                Button b = link(text, () -> fakeActions(c));
                b.setTag("fake" + c.id);
            }
        }
        section("Kết nối hệ thống");
        link("Quản lý Tài khoản gọi (Trợ lý gọi đang bật)", () -> {
            if (!FakeConnectionService.openSettings(this)) say("Máy này không mở được Tài khoản gọi.");
        });
    }

    private void showConnectFakeCallDialog() {
        if (!ReaderAccess.allow(this)) return;
        new AlertDialog.Builder(this)
                .setTitle("Bật Cuộc gọi giả")
                .setMessage("Cuộc gọi giả sẽ đi qua hệ thống cuộc gọi của máy để hoạt động giống hệt cuộc gọi thật: mở toàn màn hình, nhạc chuông và rung của máy, chạm đúp hai ngón tay để trả lời hoặc kết thúc, dùng được tai nghe, phím nguồn và trình đọc màn hình. Trợ lý gọi không bao giờ dùng để gọi đi.\n\n"
                        + "Bấm Đồng ý để mở Tài khoản gọi và bật mục Trợ lý gọi, rồi quay lại đây.")
                .setPositiveButton("Đồng ý", (d, w) -> {
                    if (!ReaderAccess.allow(this)) return;
                    FakeCalls.setFeatureEnabled(this, true);
                    if (!FakeConnectionService.openSettings(this)) {
                        say("Máy này không mở được Tài khoản gọi. Hãy tìm mục Tài khoản gọi trong Cài đặt của máy.");
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void fakeActions(FakeCalls.Call c) {
        if (!ReaderAccess.allow(this)) return;
        String[] items = {"Gọi ngay", "Sửa", c.on ? "Tắt lịch gọi" : "Bật lịch gọi", "Nhân bản", "Xóa"};
        new AlertDialog.Builder(this).setTitle(c.who()).setItems(items, (d, w) -> {
            if (!ReaderAccess.allow(this)) return;
            switch (w) {
                case 0:
                    if (FakeCallService.busy()) { say("Đang có một cuộc gọi giả lập"); break; }
                    say("Cuộc gọi sẽ đổ chuông sau 3 giây");
                    list.postDelayed(() -> FakeCallService.ring(getApplicationContext(), c.id, true), 3000);
                    break;
                case 1: startActivity(new Intent(this, FakeCallEditActivity.class).putExtra(FakeCallEditActivity.EXTRA_ID, c.id)); break;
                case 2: {
                    FakeCalls.Call x = FakeCalls.call(this, c.id);
                    if (x == null) break;
                    x.on = !x.on;
                    if (x.on && x.type == FakeSchedule.AFTER) x.at = System.currentTimeMillis() + x.after * 60_000L;
                    FakeCalls.put(this, x);
                    if (x.on) {
                        long at = FakeCalls.schedule(this, x);
                        say(at > 0 ? "Đã bật. Gọi lúc " + FakeSchedule.when(at) : "Đã bật nhưng không còn lần gọi nào theo thời gian này");
                    } else { FakeCalls.cancel(this, x.id); FakeCalls.cancelRedial(this, x.id); say("Đã tắt lịch gọi"); }
                    focusAfterRender = "fake" + c.id;
                    render();
                    break;
                }
                case 3: startActivity(new Intent(this, FakeCallEditActivity.class).putExtra(FakeCallEditActivity.EXTRA_ID, c.id).putExtra(FakeCallEditActivity.EXTRA_COPY, true)); break;
                default: {
                    AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Xóa cuộc gọi " + c.who() + "?")
                            .setPositiveButton("Xóa", (x, k) -> { FakeCalls.delete(this, c, false); say("Đã xóa"); focusAfterRender = "Tạo cuộc gọi mới"; render(); })
                            .setNegativeButton("Hủy", null);
                    if (!c.logIds.isEmpty()) b.setMessage("Cuộc gọi này đã ghi " + c.logIds.size() + " dòng vào nhật ký cuộc gọi.")
                            .setNeutralButton("Xóa cả nhật ký", (x, k) -> { FakeCalls.delete(this, c, true); say("Đã xóa cả nhật ký"); focusAfterRender = "Tạo cuộc gọi mới"; render(); });
                    b.show();
                }
            }
        }).setNegativeButton("Đóng", null).show();
    }

    static boolean isDefaultDialer(Context c) {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = c.getSystemService(RoleManager.class);
            return rm != null && rm.isRoleHeld(RoleManager.ROLE_DIALER);
        }
        TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
        return t != null && c.getPackageName().equals(t.getDefaultDialerPackage());
    }

    /** Shows the system question "Đặt Điện thoại làm ứng dụng điện thoại mặc định?". */
    static void requestDefaultDialer(Activity a, int requestCode) {
        if (isDefaultDialer(a)) { PhoneHost.speakDirect(a, "Meridian đã là ứng dụng Điện thoại mặc định", true); return; }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = a.getSystemService(RoleManager.class);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) { a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), requestCode); return; }
            }
            a.startActivityForResult(new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, a.getPackageName()), requestCode);
        } catch (Exception e) {
            try { a.startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); }
            catch (Exception ignored) { PhoneHost.speakDirect(a, "Hãy mở Cài đặt, Ứng dụng mặc định, Ứng dụng điện thoại", true); }
        }
    }

    // ---------- phím tắt nhanh ----------

    private void speedPage() {
        heading.setText("Phím tắt nhanh");
        note("Gán một số từ 1 đến 9 hoặc từ 11 đến 99. Trên bàn phím, bấm số đó rồi bấm Gọi là gọi ngay.");
        link("Thêm phím tắt nhanh", this::askSpeedKey);
        for (SpeedDial.Entry e : SpeedDial.all(this)) {
            Button b = link("Phím " + e.key + ": " + e.label() + (e.name.isEmpty() ? "" : ", " + PhoneNumbers.pretty(e.number)), () ->
                    new AlertDialog.Builder(this).setTitle("Phím " + e.key)
                            .setItems(new String[]{"Đổi số", "Xóa phím tắt"}, (d, w) -> {
                                if (w == 0) chooseSpeedTarget(e.key);
                                else { SpeedDial.remove(this, e.key); say("Đã xóa phím " + e.key); render(); }
                            }).setNegativeButton("Đóng", null).show());
            b.setContentDescription("Phím " + e.key + ", " + (e.name.isEmpty() ? PhoneNumbers.spoken(e.number) : e.name + ", số " + PhoneNumbers.spoken(e.number)));
        }
    }

    private void askSpeedKey() {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setHint("Số phím, ví dụ 1 hoặc 25");
        field.setContentDescription("Số phím, từ 1 đến 9 hoặc từ 11 đến 99");
        new AlertDialog.Builder(this).setTitle("Phím tắt số mấy?").setView(field)
                .setPositiveButton("Tiếp", (d, w) -> {
                    String k = field.getText().toString().trim();
                    if (!SpeedDial.isKey(k)) { say("Chỉ dùng 1 đến 9 hoặc 11 đến 99"); return; }
                    chooseSpeedTarget(Integer.parseInt(k));
                })
                .setNegativeButton("Hủy", null).show();
        field.requestFocus();
    }

    private void chooseSpeedTarget(int key) {
        pendingSpeedKey = key;
        new AlertDialog.Builder(this).setTitle("Phím " + key + " gọi cho")
                .setItems(new String[]{"Chọn từ danh bạ", "Nhập hoặc dán số điện thoại"}, (d, w) -> {
                    if (w == 0) {
                        try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_PICK_CONTACT); }
                        catch (Exception e) { say("Không mở được danh bạ"); }
                    } else typeSpeedNumber(key);
                }).setNegativeButton("Hủy", null).show();
    }

    private void typeSpeedNumber(int key) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_PHONE);
        field.setHint("Số điện thoại");
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Số cho phím " + key).setView(field)
                .setNeutralButton("Dán", null)
                .setPositiveButton("Lưu", (x, w) -> {
                    String n = PhoneNumbers.clean(field.getText().toString());
                    if (n.isEmpty()) { say("Chưa có số"); return; }
                    saveSpeed(key, n, CallManager.lookupName(this, n));
                })
                .setNegativeButton("Hủy", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            CharSequence t = cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0 ? cm.getPrimaryClip().getItemAt(0).coerceToText(this) : null;
            String n = t == null ? "" : PhoneNumbers.clean(t.toString());
            if (n.isEmpty()) say("Bộ nhớ tạm không có số điện thoại");
            else { field.setText(n); say("Đã dán " + PhoneNumbers.spoken(n)); }
        }));
        d.show();
    }

    private void saveSpeed(int key, String number, String name) {
        SpeedDial.put(this, key, number, name);
        say("Đã gán phím " + key + " cho " + (name == null || name.isEmpty() ? PhoneNumbers.spoken(number) : name));
        render();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_CONTACT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String[] cols = {ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
            try (Cursor c = getContentResolver().query(data.getData(), cols, null, null, null)) {
                if (c != null && c.moveToFirst()) saveSpeed(pendingSpeedKey, PhoneNumbers.clean(c.getString(0)), c.getString(1));
            } catch (Exception e) {
                say("Không đọc được liên hệ đã chọn");
            }
        }
        if (requestCode == REQ_TIMER_CONTACT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String[] cols = {ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
            try (Cursor c = getContentResolver().query(data.getData(), cols, null, null, null)) {
                if (c != null && c.moveToFirst()) askRuleMinutes(PhoneNumbers.clean(c.getString(0)), c.getString(1));
            } catch (Exception e) {
                say("Không đọc được liên hệ đã chọn");
            }
        }
        if ((requestCode == REQ_BLOCK_CONTACT || requestCode == REQ_FORWARD_CONTACT) && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String[] cols = {ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
            try (Cursor c = getContentResolver().query(data.getData(), cols, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    String n = PhoneNumbers.clean(c.getString(0)), name = c.getString(1);
                    if (requestCode == REQ_BLOCK_CONTACT) blockNumber(n, name);
                    else { Prefs.get(this).edit().putString(Prefs.FORWARD_NUMBER, n).apply(); focusAfterRender = "Số nhận cuộc gọi chuyển hướng"; render(); say("Đã chọn " + name); }
                }
            } catch (Exception e) {
                say("Không đọc được liên hệ đã chọn");
            }
        }
        if (requestCode == REQ_RINGTONE && resultCode == RESULT_OK && data != null) {
            Uri u = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            applyRingtone(u);
        }
        if (requestCode == REQ_RING_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri src = data.getData();
            say("Đang chép tệp vào thư mục nhạc chuông");
            new Thread(() -> {
                Uri u;
                try { u = Ringtones.importFile(this, src); } catch (Exception e) { u = null; }
                final Uri done = u;
                runOnUiThread(() -> {
                    if (done == null) say("Không chép được tệp này");
                    else applyRingtone(done);
                });
            }).start();
        }
        if (requestCode == REQ_DIALER) say(isDefaultDialer(this) ? "Đã đặt làm ứng dụng Điện thoại mặc định" : "Chưa đặt làm ứng dụng Điện thoại mặc định");
    }

    // ---------- chọn giọng đọc ----------

    private void chooseAnnounceText() {
        String[] names = new String[Prefs.ANNOUNCE_PRESETS.length + 1];
        String cur = Prefs.text(this, Prefs.ANNOUNCE_TEXT);
        int sel = -1;
        for (int i = 0; i < Prefs.ANNOUNCE_PRESETS.length; i++) {
            names[i] = Prefs.announceText(Prefs.ANNOUNCE_PRESETS[i], "Nguyễn Văn An");
            if (Prefs.ANNOUNCE_PRESETS[i].equals(cur) || (cur.isEmpty() && i == 0)) sel = i;
        }
        names[names.length - 1] = "Tự nhập câu đọc…";
        if (sel < 0) sel = names.length - 1;
        new AlertDialog.Builder(this).setTitle("Câu đọc khi có cuộc gọi đến").setSingleChoiceItems(names, sel, (d, w) -> {
            d.dismiss();
            if (w < Prefs.ANNOUNCE_PRESETS.length) saveAnnounce(Prefs.ANNOUNCE_PRESETS[w]);
            else typeAnnounce(cur);
        }).setNegativeButton("Hủy", null).show();
    }

    private void typeAnnounce(String current) {
        EditText e = new EditText(this);
        e.setHint("Ví dụ: Vương ơi, có cuộc gọi đến từ {tên}");
        e.setText(current);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        TextView hint = new TextView(this);
        hint.setText("Viết {tên} ở chỗ muốn đọc tên hoặc số người gọi. Nếu không viết {tên}, tên sẽ được đọc ở cuối câu.");
        hint.setTextSize(16);
        box.addView(hint);
        box.addView(e);
        new AlertDialog.Builder(this).setTitle("Tự nhập câu đọc").setView(box)
                .setPositiveButton("Lưu", (d, w) -> saveAnnounce(e.getText().toString().trim()))
                .setNeutralButton("Nghe thử", (d, w) -> {
                    sayPreview(Prefs.announceText(e.getText().toString(), "Nguyễn Văn An"));
                    typeAnnounce(e.getText().toString());
                })
                .setNegativeButton("Hủy", null).show();
    }

    private void saveAnnounce(String t) {
        Prefs.get(this).edit().putString(Prefs.ANNOUNCE_TEXT, t).apply();
        focusAfterRender = "Câu đọc";
        render();
        sayPreview(Prefs.announceText(t, "Nguyễn Văn An"));
    }

    private void sayPreview(String text) {
        PhoneHost.speak(this, list, text, true);
    }

    // ---------- nhạc chuông ----------

    private void chooseRingtone() {
        new AlertDialog.Builder(this).setTitle("Chọn nhạc chuông")
                .setItems(new String[]{"Nhạc chuông của hệ thống", "Chọn tệp nhạc trong máy", "Mở cài đặt âm thanh của máy"}, (d, w) -> {
                    if (!Ringtones.canWrite(this)) { say("Cần quyền sửa đổi cài đặt hệ thống cho Meridian để đổi nhạc chuông."); return; }
                    if (w == 0) {
                        Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_RINGTONE)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "Chọn nhạc chuông")
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Ringtones.current(this));
                        try { startActivityForResult(i, REQ_RINGTONE); } catch (Exception e) { say("Máy không có trình chọn nhạc chuông"); }
                    } else if (w == 1) {
                        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), REQ_RING_FILE); }
                        catch (Exception e) { say("Máy không có trình chọn tệp"); }
                    } else {
                        try { startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS)); } catch (Exception ignored) {}
                    }
                }).setNegativeButton("Hủy", null).show();
    }



    private void applyRingtone(Uri u) {
        if (u == null) return;
        boolean ok = Ringtones.setDefault(this, u);
        focusAfterRender = "Nhạc chuông";
        render();
        say(ok ? "Đã đặt nhạc chuông " + Ringtones.currentName(this) : "Không đặt được nhạc chuông");
    }

    // ---------- hẹn giờ tắt cuộc gọi ----------

    private interface IntSetter { void set(int v); }

    private void chooseMinutes(String title, int current, IntSetter setter) {
        String[] names = new String[Prefs.TIMER_CHOICES.length];
        int sel = -1;
        for (int i = 0; i < names.length; i++) {
            names[i] = Prefs.TIMER_CHOICES[i] + " phút";
            if (Prefs.TIMER_CHOICES[i] == current) sel = i;
        }
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, sel, (d, w) -> {
            d.dismiss();
            setter.set(Prefs.TIMER_CHOICES[w]);
        }).setNegativeButton("Hủy", null).show();
    }

    private void timersPage() {
        heading.setText("Hẹn giờ cho số cụ thể");
        link("Thêm từ danh bạ", () -> {
            try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_TIMER_CONTACT); }
            catch (Exception e) { say("Không mở được danh bạ"); }
        });
        link("Thêm bằng cách nhập số", () -> {
            EditText e = new EditText(this);
            e.setInputType(InputType.TYPE_CLASS_PHONE);
            e.setHint("Số điện thoại");
            new AlertDialog.Builder(this).setTitle("Nhập số điện thoại").setView(e).setPositiveButton("Tiếp", (d, w) -> {
                String n = PhoneNumbers.clean(e.getText().toString());
                if (n.isEmpty()) say("Chưa nhập số");
                else askRuleMinutes(n, "");
            }).setNegativeButton("Hủy", null).show();
        });
        List<CallTimer.Rule> rules = CallTimer.all(this);
        if (rules.isEmpty()) { note("Chưa có số nào có giờ riêng."); return; }
        section("Đã hẹn giờ");
        for (CallTimer.Rule r : rules) {
            link(r.label() + ": " + r.minutes + " phút", () -> new AlertDialog.Builder(this).setTitle(r.label())
                    .setItems(new String[]{"Đổi số phút", "Bỏ hẹn giờ cho số này"}, (d, w) -> {
                        if (w == 0) askRuleMinutes(r.number, r.name);
                        else { CallTimer.remove(this, r.number); render(); say("Đã bỏ hẹn giờ cho " + r.label()); }
                    }).setNegativeButton("Đóng", null).show());
        }
    }

    private void askRuleMinutes(String number, String name) {
        String who = name == null || name.isEmpty() ? PhoneNumbers.pretty(number) : name;
        chooseMinutes("Gọi với " + who + " tự kết thúc sau", 10, v -> {
            CallTimer.put(this, number, name, v);
            render();
            say("Đã hẹn " + v + " phút cho " + who);
        });
    }

    // ---------- hiệu chỉnh giọng nói ----------



    // ---------- chặn cuộc gọi ----------

    private void blocksPage() {
        heading.setText("Chặn cuộc gọi");
        section("Lọc cuộc gọi đến");
        toggle("Chỉ nhận cuộc gọi từ số trong danh bạ", Prefs.BLOCK_UNKNOWN);
        toggle("Chặn số ẩn", Prefs.BLOCK_HIDDEN);
        toggle("Chặn số nước ngoài", Prefs.BLOCK_FOREIGN);
        toggle("Chặn theo đầu số", Prefs.BLOCK_PREFIX_ON);
        if (Prefs.bool(this, Prefs.BLOCK_PREFIX_ON)) {
            List<String> pre = BlockList.prefixes(Prefs.text(this, Prefs.BLOCK_PREFIXES));
            link("Đầu số bị chặn: " + (pre.isEmpty() ? "chưa có" : String.join(", ", pre)), this::editPrefixes);
        }
        toggle("Thông báo khi đã chặn một cuộc gọi", Prefs.BLOCK_NOTIFY);
        if (!isDefaultDialer(this)) note("Cần đặt ứng dụng này làm ứng dụng Điện thoại mặc định thì việc chặn mới hoạt động.");
        section("Số bị chặn");
        link("Thêm số từ danh bạ", () -> {
            try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_BLOCK_CONTACT); }
            catch (Exception e) { say("Không mở được danh bạ"); }
        });
        link("Thêm bằng cách nhập số", () -> {
            EditText e = new EditText(this);
            e.setInputType(InputType.TYPE_CLASS_PHONE);
            e.setHint("Số điện thoại");
            new AlertDialog.Builder(this).setTitle("Nhập số muốn chặn").setView(e).setPositiveButton("Chặn", (d, w) -> {
                String n = PhoneNumbers.extract(e.getText().toString());
                if (n.isEmpty()) say("Chưa nhập số"); else blockNumber(n, "");
            }).setNegativeButton("Hủy", null).show();
        });
        List<BlockList.Entry> all = BlockList.all(this);
        if (all.isEmpty()) { note("Chưa chặn số nào. Có thể chặn từ Nhật ký cuộc gọi hoặc Danh bạ: bấm vào số, chọn Chặn số này."); return; }
        for (BlockList.Entry e : all) {
            link(e.label(), () -> new AlertDialog.Builder(this).setTitle(e.label())
                    .setItems(new String[]{"Bỏ chặn"}, (d, w) -> { BlockList.remove(this, e.number); render(); say("Đã bỏ chặn " + e.label()); })
                    .setNegativeButton("Đóng", null).show());
        }
    }

    private void blockNumber(String number, String name) {
        if (BlockList.isEmergency(number)) { say("Không chặn được số khẩn cấp"); return; }
        BlockList.add(this, number, name);
        render();
        say("Đã chặn " + (name == null || name.isEmpty() ? PhoneNumbers.spoken(number) : name));
    }

    private void editPrefixes() {
        EditText e = new EditText(this);
        e.setText(String.join(", ", BlockList.prefixes(Prefs.text(this, Prefs.BLOCK_PREFIXES))));
        e.setHint("Ví dụ: 1900, 0247, +86");
        e.setInputType(InputType.TYPE_CLASS_PHONE);
        new AlertDialog.Builder(this).setTitle("Đầu số bị chặn").setMessage("Viết các đầu số, cách nhau bằng dấu phẩy hoặc dấu cách. Số trong danh bạ vẫn gọi được.")
                .setView(e).setPositiveButton("Lưu", (d, w) -> {
                    List<String> p = BlockList.prefixes(e.getText().toString());
                    Prefs.get(this).edit().putString(Prefs.BLOCK_PREFIXES, String.join(",", p)).apply();
                    focusAfterRender = "Đầu số bị chặn";
                    render();
                    say("Đã lưu " + p.size() + " đầu số");
                }).setNegativeButton("Hủy", null).show();
    }

    // ---------- chuyển hướng cuộc gọi ----------

    private void forwardPage() {
        heading.setText("Chuyển hướng cuộc gọi");
        toggle("Chuyển hướng cuộc gọi", Prefs.FORWARD_ON);
        boolean on = Prefs.bool(this, Prefs.FORWARD_ON);
        String number = Prefs.text(this, Prefs.FORWARD_NUMBER);
        if (on) {
            link("Số nhận cuộc gọi chuyển hướng: " + (number.isEmpty() ? "chưa chọn" : PhoneNumbers.pretty(number)), () ->
                    new AlertDialog.Builder(this).setTitle("Số nhận cuộc gọi chuyển hướng")
                            .setItems(new String[]{"Chọn từ danh bạ", "Nhập số"}, (d, w) -> {
                                if (w == 0) {
                                    try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_FORWARD_CONTACT); }
                                    catch (Exception e) { say("Không mở được danh bạ"); }
                                } else {
                                    EditText e = new EditText(this);
                                    e.setInputType(InputType.TYPE_CLASS_PHONE);
                                    e.setText(number);
                                    new AlertDialog.Builder(this).setTitle("Nhập số").setView(e).setPositiveButton("Lưu", (d2, w2) -> {
                                        Prefs.get(this).edit().putString(Prefs.FORWARD_NUMBER, PhoneNumbers.extract(e.getText().toString())).apply();
                                        focusAfterRender = "Số nhận cuộc gọi chuyển hướng";
                                        render();
                                    }).setNegativeButton("Hủy", null).show();
                                }
                            }).setNegativeButton("Hủy", null).show());
            int when = Prefs.integer(this, Prefs.FORWARD_WHEN);
            List<String> chosen = new ArrayList<>();
            for (int i = 0; i < Forwarding.BITS.length; i++) if ((when & Forwarding.BITS[i]) != 0) chosen.add(Forwarding.SITUATIONS[i].toLowerCase(Locale.ROOT));
            link("Chuyển khi: " + (chosen.isEmpty() ? "chưa chọn" : String.join("; ", chosen)), this::chooseSituations);
            if ((when & Forwarding.NO_REPLY) != 0 && (when & Forwarding.ALWAYS) == 0) {
                int delay = Prefs.integer(this, Prefs.FORWARD_DELAY);
                link("Chờ trước khi chuyển (khi không trả lời): " + delay + " giây", () -> {
                    String[] names = new String[Forwarding.DELAYS.length];
                    int sel = 0;
                    for (int i = 0; i < names.length; i++) { names[i] = Forwarding.DELAYS[i] + " giây"; if (Forwarding.DELAYS[i] == delay) sel = i; }
                    new AlertDialog.Builder(this).setTitle("Chờ trước khi chuyển").setSingleChoiceItems(names, sel, (d, w) -> {
                        d.dismiss();
                        Prefs.get(this).edit().putInt(Prefs.FORWARD_DELAY, Forwarding.DELAYS[w]).apply();
                        focusAfterRender = "Chờ trước khi chuyển (khi không trả lời)";
                        render();
                    }).setNegativeButton("Hủy", null).show();
                });
            }
        }
        List<SimCards.Sim> sims = SimCards.list(this);
        if (sims.size() >= 2) {
            String[] names = {sims.get(0).name(true), sims.get(1).name(true)};
            choice("Áp dụng cho", Prefs.FORWARD_SIM, names);
        }
        link(on ? "Áp dụng chuyển hướng" : "Tắt chuyển hướng trên SIM", () -> applyForwarding(sims));
        link("Kiểm tra trạng thái chuyển hướng", () -> {
            say("Đang hỏi nhà mạng, kết quả sẽ hiện lần lượt");
            Forwarding.send(this, Forwarding.statusCodes(), forwardSim(sims), null);
        });
        note("Chuyển hướng được cài trên nhà mạng nên vẫn hoạt động khi điện thoại tắt nguồn. Từ chối một cuộc gọi được nhà mạng tính là máy bận. "
                + "Nhà mạng có thể tính cước cho cuộc gọi được chuyển đi.");
    }

    private SimCards.Sim forwardSim(List<SimCards.Sim> sims) {
        if (sims.isEmpty()) return null;
        int i = Prefs.integer(this, Prefs.FORWARD_SIM);
        return sims.get(Math.max(0, Math.min(sims.size() - 1, i)));
    }

    private void chooseSituations() {
        int when = Prefs.integer(this, Prefs.FORWARD_WHEN);
        boolean[] checked = new boolean[Forwarding.BITS.length];
        for (int i = 0; i < checked.length; i++) checked[i] = (when & Forwarding.BITS[i]) != 0;
        new AlertDialog.Builder(this).setTitle("Chuyển hướng khi")
                .setMultiChoiceItems(Forwarding.SITUATIONS, checked, (d, w, on) -> checked[w] = on)
                .setPositiveButton("Lưu", (d, w) -> {
                    int v = 0;
                    for (int i = 0; i < checked.length; i++) if (checked[i]) v |= Forwarding.BITS[i];
                    Prefs.get(this).edit().putInt(Prefs.FORWARD_WHEN, v).apply();
                    focusAfterRender = "Chuyển khi";
                    render();
                }).setNegativeButton("Hủy", null).show();
    }

    private void applyForwarding(List<SimCards.Sim> sims) {
        boolean on = Prefs.bool(this, Prefs.FORWARD_ON);
        String number = Prefs.text(this, Prefs.FORWARD_NUMBER);
        int when = Prefs.integer(this, Prefs.FORWARD_WHEN);
        if (on && number.isEmpty()) { say("Chưa chọn số nhận cuộc gọi chuyển hướng"); return; }
        if (on && when == 0) { say("Chưa chọn tình huống chuyển hướng"); return; }
        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) != android.content.pm.PackageManager.PERMISSION_GRANTED) { say("Cần quyền gọi điện"); return; }
        List<String> codes = Forwarding.codes(on, number, when, Prefs.integer(this, Prefs.FORWARD_DELAY));
        say((on ? "Đang cài chuyển hướng, " : "Đang tắt chuyển hướng, ") + codes.size() + " bước, mỗi bước khoảng 6 giây. Nhà mạng sẽ trả lời từng bước.");
        Forwarding.send(this, codes, forwardSim(sims), null);
    }

}
