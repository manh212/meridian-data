package com.khiemthi.dienthoai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** SOS khẩn cấp: the list of people and the settings; while SOS runs, what it is doing and a big Dừng SOS button. */
public class SosActivity extends Activity {
    private static final int REQ_CONTACT = 1, REQ_PERMS = 2, REQ_BACKGROUND = 3;

    private PhoneAppearance ui;
    private LinearLayout list;
    private TextView heading;
    private Sos.Setup s;
    private String focusAfter;
    private boolean sosView;

    static void show(Context c) {
        Intent i = new Intent(c, SosActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { c.startActivity(i); } catch (Exception ignored) {}   // the notification's full screen opens it otherwise
    }

    @Override protected void onCreate(Bundle b) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(b);
        ui = new PhoneAppearance(this);
        ui.applyWindowBars(this, false);
        if (SosService.running) overLock();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets x = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(x.left, x.top, x.right, x.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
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

    @SuppressWarnings("deprecation")
    private void overLock() {
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (SosService.running) overLock();
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        SosService.listen(this::render);
        render();
    }

    @Override protected void onPause() {
        SosService.listen(null);
        super.onPause();
    }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private void say(String t) { PhoneHost.speak(this, list, t, true); }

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

    private Button action(String label, String color, Runnable action) {
        Button b = link(label, action);
        b.setGravity(Gravity.CENTER);
        ui.styleCallButton(b, Color.parseColor(color), Color.WHITE);
        b.setTextSize(17);
        b.setMinHeight(dp(52));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
        lp.setMargins(0, dp(6), 0, dp(6));
        return b;
    }

    private void toggle(String label, boolean on, java.util.function.Consumer<Boolean> set) {
        Switch w = new Switch(this);
        w.setText(label);
        ui.styleSwitch(w);
        w.setTag(label);
        w.setChecked(on);
        w.setOnCheckedChangeListener((v, value) -> { set.accept(value); changed(label); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        list.addView(w, lp);
    }

    private void section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleSection(t);
        t.setTextColor(ui.danger);
        list.addView(t);
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleNote(t);
        list.addView(t);
    }

    private void pick(String title, String[] names, int selected, java.util.function.IntConsumer chosen) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, selected, (d, w) -> { d.dismiss(); chosen.accept(w); })
                .setNegativeButton("Hủy", null).show();
    }

    private void changed(String focus) { Sos.save(this, s); focusAfter = focus; render(); }

    private static int indexOf(int[] values, int v) { for (int i = 0; i < values.length; i++) if (values[i] == v) return i; return -1; }

    // ---------- the page ----------

    private void render() {
        if (list == null) return;
        list.removeAllViews();
        boolean nowSos = SosService.running || SosService.finished;
        if (nowSos) renderSos(); else renderSetup();
        if (nowSos != sosView) { sosView = nowSos; list.post(() -> { if (list.getChildCount() > 0) list.getChildAt(0).sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED); }); }
        if (focusAfter != null) {
            String f = focusAfter;
            focusAfter = null;
            list.post(() -> {
                View v = list.findViewWithTag(f);
                if (v != null) { v.requestFocus(); v.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED); }
            });
        }
    }

    private void renderSos() {
        heading.setText("SOS khẩn cấp");
        setTitle("SOS khẩn cấp");
        TextView t = new TextView(this);
        t.setText(SosService.status.isEmpty() ? "Đang bắt đầu SOS…" : SosService.status);
        t.setTextSize(26);
        t.setTextColor(Color.BLACK);
        t.setPadding(dp(8), dp(24), dp(8), dp(24));
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE);
        list.addView(t);
        if (SosService.running) {
            Button stop = action("Dừng SOS", "#B71C1C", () -> { SosService.stop(this); say("Đã dừng SOS"); });
            stop.setTextSize(30);
            stop.setMinHeight(dp(160));
            note("Màn hình được giữ sáng để các cuộc gọi không bị ngắt. Bấm Dừng SOS khi bạn đã an toàn.");
        } else {
            action("Đóng", "#37474F", () -> { SosService.finished = false; SosService.status = ""; render(); });
            link("Bắt đầu SOS lại", this::startNow);
        }
    }

    private void renderSetup() {
        s = Sos.setup(this);
        heading.setText("SOS khẩn cấp");
        setTitle("SOS khẩn cấp");
        note("Khi bật SOS, máy gọi lần lượt từng người trong danh sách, mỗi người tối đa " + s.tries + " lần, cho tới khi có người nghe máy. "
                + "Sau mỗi cuộc gọi, máy gửi tin nhắn có vị trí của bạn cho người đó. Màn hình luôn sáng trong lúc SOS.");
        action("Bắt đầu SOS ngay", "#B71C1C", this::startNow);

        section("Danh sách số khẩn cấp");
        if (s.people.isEmpty()) note("Chưa có số nào. Thêm số người thân để dùng SOS.");
        for (int i = 0; i < s.people.size(); i++) {
            final int at = i;
            Button b = link((i + 1) + ". " + s.people.get(i).label(), () -> personActions(at));
            b.setTag("người " + (i + 1));
        }
        link("＋ Thêm từ danh bạ", () -> {
            try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_CONTACT); }
            catch (Exception e) { say("Không mở được danh bạ"); }
        });
        link("＋ Nhập số điện thoại", () -> editPerson(-1));

        section("Cách gọi");
        link("Số lần gọi mỗi người: " + s.tries, () -> {
            String[] n = new String[Sos.TRIES.length];
            for (int i = 0; i < n.length; i++) n[i] = Sos.TRIES[i] + " lần";
            pick("Số lần gọi mỗi người", n, indexOf(Sos.TRIES, s.tries), w -> { s.tries = Sos.TRIES[w]; changed("Số lần gọi mỗi người"); });
        });
        link("Đếm ngược trước khi gọi: " + (s.countdown == 0 ? "không đếm ngược" : s.countdown + " giây"), () -> {
            String[] n = {"Không đếm ngược, gọi ngay", "3 giây", "5 giây", "10 giây"};
            pick("Đếm ngược trước khi gọi", n, indexOf(Sos.COUNTDOWNS, s.countdown), w -> { s.countdown = Sos.COUNTDOWNS[w]; changed("Đếm ngược trước khi gọi"); });
        });
        note("Trong lúc đếm ngược, máy rung mỗi giây; bạn có thể bấm Dừng SOS nếu lỡ bật nhầm.");

        section("Tin nhắn vị trí");
        link("Gửi tin nhắn: " + Sos.SMS_NAMES[s.sms], () -> pick("Gửi tin nhắn vị trí", Sos.SMS_NAMES, s.sms, w -> { s.sms = w; changed("Gửi tin nhắn"); }));
        link("Tên của bạn trong tin nhắn: " + (s.me.isEmpty() ? "chưa đặt (ghi là Tôi)" : s.me), () -> {
            EditText e = new EditText(this);
            e.setText(s.me);
            e.setHint("Ví dụ: Minh");
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            new AlertDialog.Builder(this).setTitle("Tên của bạn trong tin nhắn").setView(e)
                    .setPositiveButton("Xong", (d, w) -> { s.me = e.getText().toString().trim(); changed("Tên của bạn trong tin nhắn"); })
                    .setNegativeButton("Hủy", null).show();
        });
        link("Xem trước tin nhắn (không gửi)", this::preview);
        note("Có mạng hoặc GPS: gửi vị trí chính xác lúc đó kèm địa chỉ gần nhất. Không xác định được vị trí: gửi thời gian và vị trí gần nhất máy từng có mặt. "
                + "Tin nhắn được gửi bằng SIM nhắn tin mặc định và hiện trong ứng dụng Tin nhắn của máy.");

        section("Kích hoạt nhanh SOS trong Meridian");
        note("Để bật hoặc dừng SOS nhanh mọi lúc, hãy gắn lệnh “Điện thoại: Bật hoặc dừng gọi khẩn cấp SOS” vào cử chỉ, lệnh giọng nói hoặc Menu Meridian.");

        section("Người thân gọi nhỡ nhiều lần");
        toggle("Tự gửi vị trí khi người trong danh sách gọi nhỡ nhiều lần", s.missed, v -> s.missed = v);
        if (s.missed) {
            link("Số cuộc gọi nhỡ: " + s.missedCount + " lần", () -> {
                String[] n = new String[Sos.MISSED_COUNTS.length];
                for (int i = 0; i < n.length; i++) n[i] = Sos.MISSED_COUNTS[i] + " lần";
                pick("Số cuộc gọi nhỡ", n, indexOf(Sos.MISSED_COUNTS, s.missedCount), w -> { s.missedCount = Sos.MISSED_COUNTS[w]; changed("Số cuộc gọi nhỡ"); });
            });
            link("Trong khoảng: " + s.missedMinutes + " phút", () -> {
                String[] n = new String[Sos.MISSED_MINUTES.length];
                for (int i = 0; i < n.length; i++) n[i] = Sos.MISSED_MINUTES[i] + " phút";
                pick("Trong khoảng thời gian", n, indexOf(Sos.MISSED_MINUTES, s.missedMinutes), w -> { s.missedMinutes = Sos.MISSED_MINUTES[w]; changed("Trong khoảng"); });
            });
            note("Ví dụ: người thân gọi " + s.missedCount + " lần trong " + s.missedMinutes + " phút mà bạn không nghe máy, ứng dụng tự nhắn cho họ là bạn chưa nghe máy được, kèm vị trí, để họ yên tâm. "
                    + "Mỗi người nhận tối đa một tin trong khoảng thời gian đó. Cần đặt Điện thoại làm ứng dụng gọi điện mặc định.");
        }

    }

    private void startNow() {
        s = Sos.setup(this);
        if (s.people.isEmpty()) { say("Chưa có số nào trong danh sách SOS"); return; }
        new AlertDialog.Builder(this).setTitle("Bắt đầu SOS ngay?")
                .setMessage("Máy sẽ gọi thật cho " + s.people.get(0).label() + (s.people.size() > 1 ? " và những người tiếp theo" : "") + ", và gửi tin nhắn vị trí.")
                .setPositiveButton("Bắt đầu", (d, w) -> { overLock(); SosService.start(this, "Bấm Bắt đầu SOS"); render(); })
                .setNegativeButton("Hủy", null).show();
    }

    private void preview() {
        say("Đang lấy vị trí");
        Sos.Setup now = Sos.setup(this);
        new Thread(() -> {
            String text = SosLocation.compose(getApplicationContext(), 15_000, (f, a, b, t) -> Sos.message(now.me, f, a, b, t));
            runOnUiThread(() -> {
                if (isFinishing()) return;
                new AlertDialog.Builder(this).setTitle("Tin nhắn sẽ gửi").setMessage(text).setPositiveButton("Đóng", null).show();
            });
        }).start();
    }

    // ---------- people ----------

    private void personActions(int at) {
        Sos.Person p = s.people.get(at);
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        labels.add("Sửa tên và số"); acts.add(() -> editPerson(at));
        if (at > 0) { labels.add("Lên trên (gọi trước)"); acts.add(() -> { s.people.remove(at); s.people.add(at - 1, p); changed("người " + at); }); }
        if (at < s.people.size() - 1) { labels.add("Xuống dưới (gọi sau)"); acts.add(() -> { s.people.remove(at); s.people.add(at + 1, p); changed("người " + (at + 2)); }); }
        labels.add("Xóa khỏi danh sách"); acts.add(() -> { s.people.remove(at); changed(null); say("Đã xóa " + p.label()); });
        new AlertDialog.Builder(this).setTitle(p.label()).setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .setNegativeButton("Đóng", null).show();
    }

    private void editPerson(int at) {
        Sos.Person p = at < 0 ? new Sos.Person() : s.people.get(at);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        EditText name = new EditText(this);
        name.setHint("Tên, ví dụ Mẹ");
        name.setText(p.name);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText number = new EditText(this);
        number.setHint("Số điện thoại");
        number.setText(p.number);
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        box.addView(name);
        box.addView(number);
        new AlertDialog.Builder(this).setTitle(at < 0 ? "Thêm số khẩn cấp" : "Sửa số khẩn cấp").setView(box)
                .setPositiveButton("Xong", (d, w) -> {
                    String n = PhoneNumbers.clean(number.getText().toString());
                    if (n.isEmpty()) { say("Chưa nhập số"); return; }
                    p.name = name.getText().toString().trim();
                    p.number = n;
                    if (at < 0) s.people.add(p);
                    changed("người " + (at < 0 ? s.people.size() : at + 1));
                })
                .setNegativeButton("Hủy", null).show();
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_CONTACT || result != RESULT_OK || data == null || data.getData() == null) return;
        try (Cursor c = getContentResolver().query(data.getData(), new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                s = Sos.setup(this);
                String number = PhoneNumbers.clean(c.getString(1));
                if (Sos.find(s, number) >= 0) { say("Số này đã có trong danh sách"); return; }
                s.people.add(new Sos.Person(c.getString(0) == null ? "" : c.getString(0), number));
                changed("người " + s.people.size());
                say("Đã thêm " + s.people.get(s.people.size() - 1).label());
            }
        } catch (Exception e) { say("Không đọc được số trong danh bạ"); }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        render();
    }
}
