package com.khiemthi.dienthoai;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Tạo cuộc gọi mới / sửa cuộc gọi của Trợ lý gọi: người gọi, thời gian, câu nói, thời lượng, gọi lại, hiển thị. */
public class FakeCallEditActivity extends Activity {
    static final String EXTRA_ID = "id", EXTRA_COPY = "copy";
    private static final int REQ_CONTACT = 1, REQ_UPLOAD = 2, REQ_LINE = 3, REQ_PAIR_LINE = 4, REQ_PAIR_UPLOAD = 5, REQ_VOICE = 6, REQ_MIC = 7;
    private int pairAt = -1;   // the pair whose reply audio is being made

    private PhoneAppearance ui;
    private FakeCalls.Call draft;
    private boolean dirty, isNew;
    private LinearLayout list;
    private String focusAfter;
    private boolean showAdvanced;
    private MediaPlayer player;

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle savedInstanceState) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(savedInstanceState);
        ui = new PhoneAppearance(this);
        ui.applyWindowBars(this, false);
        int id = getIntent().getIntExtra(EXTRA_ID, 0);
        FakeCalls.Call saved = id == 0 ? null : FakeCalls.call(this, id);
        if (saved == null) { draft = new FakeCalls.Call(); isNew = true; }
        else if (getIntent().getBooleanExtra(EXTRA_COPY, false)) {
            draft = saved.copy(); draft.id = 0; draft.logIds.clear(); draft.contactSaved = false; draft.attempts = 0;
            draft.name = draft.name + " (bản sao)"; isNew = true; dirty = true;
        } else draft = saved.copy();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, b.bottom);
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
        back.setOnClickListener(v -> onBackPressed());
        TextView heading = new TextView(this);
        heading.setText(isNew ? "Tạo cuộc gọi mới" : "Sửa cuộc gọi");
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
        setTitle(heading.getText());
        render();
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
        Switch s = new Switch(this);
        s.setText(label);
        ui.styleSwitch(s);
        s.setTag(label);
        s.setChecked(on);
        s.setOnCheckedChangeListener((v, value) -> { set.accept(value); dirty = true; focusAfter = label; render(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        list.addView(s, lp);
    }

    private void section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleSection(t);
        list.addView(t);
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleNote(t);
        list.addView(t);
    }

    private void say(String t) { PhoneHost.speak(this, list, t, true); }

    private void changed(String focus) { dirty = true; focusAfter = focus; render(); }

    private void pick(String title, String[] names, int selected, java.util.function.IntConsumer chosen) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, selected, (d, w) -> { d.dismiss(); chosen.accept(w); })
                .setNegativeButton("Hủy", null).show();
    }

    private void ask(String title, String value, int inputType, String hint, java.util.function.Consumer<String> done) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSelection(e.getText().length());
        new AlertDialog.Builder(this).setTitle(title).setView(e)
                .setPositiveButton("Xong", (d, w) -> done.accept(e.getText().toString().trim()))
                .setNegativeButton("Hủy", null).show();
    }

    private static String seconds(int s) { return s >= 60 && s % 60 == 0 ? (s / 60) + " phút" : s + " giây"; }

    // ---------- the page ----------

    private void render() {
        list.removeAllViews();
        FakeCalls.Call d = draft;

        // ===== TẦNG 1: CƠ BẢN (Mặc định luôn hiện — gọn nhẹ cho trình đọc màn hình) =====
        section("Thiết lập nhanh");
        action("Chọn từ 10 kịch bản mẫu có sẵn", "#1565C0", this::chooseTemplate);
        action("Nhờ Trợ lý AI thiết kế kịch bản theo ý bạn", "#6A1B9A", this::designScriptWithAi);

        section("Người gọi và thời gian");
        link("Tên người gọi: " + (d.name.isEmpty() ? "chưa đặt" : d.name), () -> {
            EditText e = new EditText(this);
            e.setText(d.name);
            e.setHint("Ví dụ: Mẹ, Sếp, Nhắc uống thuốc");
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            new AlertDialog.Builder(this).setTitle("Tên người gọi").setView(e)
                    .setPositiveButton("Xong", (x, w) -> { d.name = e.getText().toString().trim(); changed("Tên người gọi"); })
                    .setNeutralButton("Chọn từ danh bạ", (x, w) -> {
                        try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_CONTACT); }
                        catch (Exception ex) { say("Không mở được danh bạ"); }
                    })
                    .setNegativeButton("Hủy", null).show();
        });
        link("Thời gian gọi: " + d.schedule(), this::chooseSchedule);
        if (!isNew || d.type != FakeSchedule.AFTER) {
            long next = d.type == FakeSchedule.AFTER ? (d.on ? d.at : 0) : FakeSchedule.next(d.type, d.hour, d.minute, d.date, d.week, d.month, System.currentTimeMillis());
            note(d.on && next > 0 ? "Lần gọi tới: " + FakeSchedule.when(next) : d.on ? "Không còn lần gọi nào theo thời gian này." : "Lịch gọi đang tắt.");
        }

        if (d.talk == FakeScript.SCRIPT) {
            section("Kịch bản đàm thoại (giọng Trợ lý Meridian)");
            link("Câu mở đầu khi nghe máy: " + (d.opening.isEmpty() ? "chưa có (bấm để nhập)" : "“" + d.opening + "”"), () ->
                    ask("Câu mở đầu khi bạn bấm nghe máy", d.opening, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                            "Ví dụ: Alo, em đang ở đâu đấy? Anh có việc gấp cần trao đổi.",
                            v -> { d.opening = v; changed("Câu mở đầu"); FakeTalk.prewarm(this, d); }));
            if (d.pairs.isEmpty()) note("Chưa có cặp câu nào. Bạn có thể chọn kịch bản mẫu, nhờ AI viết kịch bản hoặc tự thêm cặp câu.");
            for (int i = 0; i < d.pairs.size(); i++) {
                final int at = i;
                FakeScript.Pair p = d.pairs.get(i);
                FakeCalls.Line audio = p.line == 0 ? null : FakeCalls.line(this, p.line);
                String reply = audio != null ? audio.label() + " (" + audio.detail() + ")" : "“" + p.reply + "”";
                Button b = link("Cặp " + (i + 1) + ". Tôi nói: " + p.heard + ". " + whoSays() + ": " + reply + (p.hangUp ? ". Rồi cúp máy" : ""), () -> pairActions(at));
                b.setTag("cặp " + (i + 1));
            }
            action("＋ Thêm cặp câu", "#2E7D32", () -> editPair(-1));
        } else {
            section("Câu nói ghi âm / soạn sẵn");
            if (d.lines.isEmpty()) note("Chưa có câu nói nào. Thêm câu mới hoặc chọn câu đã tạo.");
            for (int i = 0; i < d.lines.size(); i++) {
                final int at = i;
                FakeCalls.Ref r = d.lines.get(i);
                FakeCalls.Line l = FakeCalls.line(this, r.line);
                String label = (i + 1) + ". " + (l == null ? "Câu đã bị xóa" : l.label() + " (" + l.detail() + ")")
                        + (i < d.lines.size() - 1 || d.loop ? ", lặng " + seconds(r.gap) + " sau câu" : "");
                Button b = link(label, () -> lineActions(at));
                b.setTag("câu " + (i + 1));
            }
            action("＋ Thêm câu mới", "#2E7D32", this::addLine);
            link("Chọn câu đã tạo", this::chooseFromStore);
        }

        section("Chế độ nhắc việc có xác nhận");
        toggle("Hỏi xác nhận và tự gọi lại nếu chưa xong", d.reminderMode, v -> {
            d.reminderMode = v;
            if (v && d.redial <= 0) { d.redial = d.reminderSnoozeMin; d.redialMax = 3; }
            changed("Chế độ nhắc việc có xác nhận");
        });
        if (d.reminderMode) {
            int[] snoozeVals = {5, 10, 15, 30};
            String[] snoozeNames = {"Sau 5 phút", "Sau 10 phút", "Sau 15 phút", "Sau 30 phút"};
            int ssel = 1;
            for (int i = 0; i < snoozeVals.length; i++) if (snoozeVals[i] == d.reminderSnoozeMin) ssel = i;
            final int fs = ssel;
            link("Tự gọi nhắc lại nếu bạn nói chưa xong hoặc nhỡ máy: sau " + d.reminderSnoozeMin + " phút", () ->
                    pick("Gọi nhắc lại sau bao lâu", snoozeNames, fs, w -> {
                        d.reminderSnoozeMin = snoozeVals[w];
                        d.redial = snoozeVals[w];
                        changed("Thời gian gọi nhắc lại");
                    }));
            note("Khi nghe máy, nói “đã uống rồi” hoặc “xong rồi” để đánh dấu hoàn thành; nói “chưa” hoặc “tí nữa” để máy tự gọi lại.");
        }

        section("Lưu và gọi thử");
        toggle("Bật lịch gọi", d.on, v -> d.on = v);
        action("Lưu cuộc gọi", "#1B5E20", this::save);
        action("Gọi thử ngay", "#37474F", this::tryNow);
        if (!isNew) action("Xóa cuộc gọi", "#C62828", this::confirmDelete);

        // ===== TẦNG 2: TÙY CHỌN NÂNG CAO (Thu gọn mặc định) =====
        section("Tùy chọn nâng cao");
        Button advToggle = action(
                showAdvanced ? "▼ Thu gọn tùy chọn nâng cao" : "▶ Mở rộng tùy chọn nâng cao (số ảo, SIM, đường truyền, gọi lại, hiển thị…)",
                "#455A64",
                () -> {
                    showAdvanced = !showAdvanced;
                    say(showAdvanced ? "Đã mở rộng tùy chọn nâng cao" : "Đã thu gọn tùy chọn nâng cao");
                    render();
                });
        advToggle.setTag("nâng cao");

        if (showAdvanced) {
            renderAdvancedSection(d);
        }

        if (focusAfter != null) {
            View v = list.findViewWithTag(focusAfter);
            focusAfter = null;
            if (v != null) v.post(() -> v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        }
    }

    private void renderAdvancedSection(FakeCalls.Call d) {
        section("Thông tin cuộc gọi ảo");
        link("Số điện thoại ảo: " + (d.number.isEmpty() ? "để trống, hiện Số ẩn" : PhoneNumbers.pretty(d.number)), () ->
                ask("Số điện thoại ảo", d.number, InputType.TYPE_CLASS_PHONE, "Để trống để hiện Số ẩn", v -> { d.number = PhoneNumbers.extract(v); changed("Số điện thoại ảo"); }));
        String guess = d.number.isEmpty() ? "" : PhoneNumbers.origin(d.number);
        String carrierLabel = "-".equals(d.carrier) ? "Không hiển thị" : d.carrier.isEmpty() ? "Tự đoán theo đầu số" + (guess.isEmpty() ? "" : " (" + guess + ")") : d.carrier;
        link("Nhà mạng ảo: " + carrierLabel, () -> {
            int sel = "-".equals(d.carrier) ? 9 : 0;
            for (int i = 1; i < 9; i++) if (FakeCalls.CARRIERS[i].equals(d.carrier)) sel = i;
            pick("Nhà mạng ảo", FakeCalls.CARRIERS, sel, w -> { d.carrier = w == 0 ? "" : w == 9 ? "-" : FakeCalls.CARRIERS[w]; changed("Nhà mạng ảo"); });
        });
        List<SimCards.Sim> sims = SimCards.list(this);
        String[] simNames = {"Không hiển thị", sims.size() > 0 ? sims.get(0).name(true) : "SIM 1", sims.size() > 1 ? sims.get(1).name(true) : "SIM 2"};
        link("SIM nhận cuộc gọi: " + simNames[d.sim + 1], () -> pick("SIM nhận cuộc gọi", simNames, d.sim + 1, w -> { d.sim = w - 1; changed("SIM nhận cuộc gọi"); }));

        talkSection();

        section("Nhịp nói và câu ghi âm mở đầu");
        link("Chờ trước câu đầu tiên: " + seconds(d.wait), () -> chooseSeconds("Chờ trước câu đầu tiên", FakeCalls.WAITS, d.wait, v -> { d.wait = v; changed("Chờ trước câu đầu tiên"); }));
        if (d.talk == FakeScript.SCRIPT) {
            for (int i = 0; i < d.lines.size(); i++) {
                final int at = i;
                FakeCalls.Ref r = d.lines.get(i);
                FakeCalls.Line l = FakeCalls.line(this, r.line);
                String label = "Câu ghi âm " + (i + 1) + ". " + (l == null ? "Câu đã bị xóa" : l.label() + " (" + l.detail() + ")");
                link(label, () -> lineActions(at));
            }
            link("Thêm câu ghi âm mở đầu", this::addLine);
            link("Chọn câu ghi âm đã tạo", this::chooseFromStore);
        } else {
            toggle("Khi hết câu, nói lại từ câu đầu", d.loop, v -> d.loop = v);
        }

        section("Thời lượng và gọi lại");
        String[] lengthNames = new String[FakeCalls.LENGTHS.length];
        int lsel = 0;
        for (int i = 0; i < lengthNames.length; i++) {
            lengthNames[i] = FakeCalls.LENGTHS[i] == 0 ? (d.talk == FakeScript.ONLY_LINES ? "Ngay khi hết câu cuối" : "Khi hết chuyện (tối đa 10 phút)") : "Sau " + seconds(FakeCalls.LENGTHS[i]);
            if (FakeCalls.LENGTHS[i] == d.length) lsel = i;
        }
        final int lengthSel = lsel;
        link("Bên kia tự kết thúc: " + lengthNames[lsel], () -> pick("Nếu bạn không tắt máy, bên kia tự kết thúc", lengthNames, lengthSel,
                w -> { d.length = FakeCalls.LENGTHS[w]; changed("Bên kia tự kết thúc"); }));

        link("Gọi lại khi từ chối/nhỡ: " + (d.redial == 0 ? "Không gọi lại" : "sau " + d.redial + " phút"), () -> {
            String[] names = new String[FakeCalls.REDIALS.length + 1];
            int sel = -1;
            for (int i = 0; i < FakeCalls.REDIALS.length; i++) {
                names[i] = FakeCalls.REDIALS[i] == 0 ? "Không gọi lại" : "Sau " + FakeCalls.REDIALS[i] + " phút";
                if (FakeCalls.REDIALS[i] == d.redial) sel = i;
            }
            names[names.length - 1] = "Tự nhập số phút…";
            if (sel < 0) sel = names.length - 1;
            pick("Gọi lại sau khi từ chối", names, sel, w -> {
                if (w < FakeCalls.REDIALS.length) { d.redial = FakeCalls.REDIALS[w]; changed("Gọi lại"); }
                else ask("Gọi lại sau bao nhiêu phút", d.redial > 0 ? String.valueOf(d.redial) : "", InputType.TYPE_CLASS_NUMBER, "Số phút, 1 đến 720", v -> {
                    try { d.redial = Math.max(1, Math.min(720, Integer.parseInt(v))); changed("Gọi lại"); } catch (NumberFormatException e) { say("Số phút không hợp lệ"); }
                });
            });
        });
        if (d.redial > 0) {
            String[] names = {"1 lần", "2 lần", "3 lần", "5 lần", "Đến khi nghe máy"};
            int sel = 4;
            for (int i = 0; i < FakeCalls.REDIAL_MAX.length; i++) if (FakeCalls.REDIAL_MAX[i] == d.redialMax) sel = i;
            final int s2 = sel;
            link("Số lần gọi lại tối đa: " + names[sel], () -> pick("Số lần gọi lại tối đa", names, s2, w -> { d.redialMax = FakeCalls.REDIAL_MAX[w]; changed("Số lần gọi lại tối đa"); }));
        }

        section("Hiển thị và danh bạ");
        toggle("Ghi vào nhật ký cuộc gọi", d.log, v -> d.log = v);
        toggle("Báo cuộc gọi nhỡ khi không nghe máy", d.missedNotice, v -> d.missedNotice = v);
        if (d.contactSaved) note("Người gọi đã được lưu vào danh bạ (" + d.contact + ").");
        else {
            List<ContactStore.Place> places = ContactStore.places(this);
            int simCount = 0;
            for (ContactStore.Place p : places) if (p.simSlot >= 0) simCount++;
            String[] names = new String[places.size() + 1];
            names[0] = "Không lưu";
            int sel = 0;
            for (int i = 0; i < places.size(); i++) {
                names[i + 1] = ContactStore.placeLabel(places.get(i), simCount);
                if (names[i + 1].equals(d.contact)) sel = i + 1;
            }
            final int s3 = sel;
            link("Lưu người gọi vào danh bạ: " + names[sel], () -> pick("Lưu người gọi vào danh bạ", names, s3,
                    w -> { d.contact = w == 0 ? "" : names[w]; changed("Lưu người gọi vào danh bạ"); }));
        }
        if (!d.number.isEmpty()) {
            toggle("Khi tôi gọi số này, người gọi giả nghe máy", d.answerOut, v -> d.answerOut = v);
        }
    }

    private void chooseSeconds(String title, int[] values, int current, java.util.function.IntConsumer set) {
        String[] names = new String[values.length + 1];
        int sel = -1;
        for (int i = 0; i < values.length; i++) { names[i] = values[i] == 0 ? "Không chờ" : seconds(values[i]); if (values[i] == current) sel = i; }
        names[values.length] = "Tự nhập số giây…";
        if (sel < 0) sel = values.length;
        pick(title, names, sel, w -> {
            if (w < values.length) set.accept(values[w]);
            else ask(title, String.valueOf(current), InputType.TYPE_CLASS_NUMBER, "Số giây, 0 đến 120", v -> {
                try { set.accept(Math.max(0, Math.min(120, Integer.parseInt(v)))); } catch (NumberFormatException e) { say("Số giây không hợp lệ"); }
            });
        });
    }

    // ---------- thời gian gọi ----------

    private void chooseSchedule() {
        String[] names = {"Sau 1 phút", "Sau 5 phút", "Sau 10 phút", "Giờ cụ thể vào một ngày…", "Theo thứ trong tuần…", "Theo ngày trong tháng…"};
        new AlertDialog.Builder(this).setTitle("Thời gian gọi").setItems(names, (dlg, w) -> {
            FakeCalls.Call d = draft;
            if (w <= 2) {
                d.type = FakeSchedule.AFTER;
                d.after = w == 0 ? 1 : w == 1 ? 5 : 10;
                changed("Thời gian gọi");
            } else if (w == 3) {
                Calendar now = Calendar.getInstance();
                new DatePickerDialog(this, (v, y, m, day) -> pickTime(() -> { d.type = FakeSchedule.ONCE; d.date = y * 10000 + (m + 1) * 100 + day; }),
                        now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show();
            } else if (w == 4) {
                boolean[] checked = new boolean[7];
                for (int i = 0; i < 7; i++) checked[i] = (d.week & (1 << i)) != 0;
                new AlertDialog.Builder(this).setTitle("Gọi vào các thứ").setMultiChoiceItems(FakeSchedule.DAY_NAMES, checked, (x, i, on) -> checked[i] = on)
                        .setPositiveButton("Tiếp: chọn giờ", (x, i) -> {
                            int bits = 0;
                            for (int k = 0; k < 7; k++) if (checked[k]) bits |= 1 << k;
                            if (bits == 0) { say("Chưa chọn thứ nào"); return; }
                            final int b = bits;
                            pickTime(() -> { d.type = FakeSchedule.WEEKLY; d.week = b; });
                        }).setNegativeButton("Hủy", null).show();
            } else {
                String[] days = new String[32];
                boolean[] checked = new boolean[32];
                for (int i = 1; i <= 31; i++) { days[i - 1] = "Ngày " + i; checked[i - 1] = (d.month & (1L << i)) != 0; }
                days[31] = "Ngày cuối tháng";
                checked[31] = (d.month & FakeSchedule.LAST_DAY) != 0;
                new AlertDialog.Builder(this).setTitle("Gọi vào các ngày").setMultiChoiceItems(days, checked, (x, i, on) -> checked[i] = on)
                        .setPositiveButton("Tiếp: chọn giờ", (x, i) -> {
                            long bits = 0;
                            for (int k = 0; k < 31; k++) if (checked[k]) bits |= 1L << (k + 1);
                            if (checked[31]) bits |= FakeSchedule.LAST_DAY;
                            if (bits == 0) { say("Chưa chọn ngày nào"); return; }
                            final long b = bits;
                            pickTime(() -> { d.type = FakeSchedule.MONTHLY; d.month = b; });
                        }).setNegativeButton("Hủy", null).show();
            }
        }).setNegativeButton("Hủy", null).show();
    }

    private void pickTime(Runnable apply) {
        new TimePickerDialog(this, (v, h, m) -> { apply.run(); draft.hour = h; draft.minute = m; changed("Thời gian gọi"); say("Đã đặt " + draft.schedule()); },
                draft.hour, draft.minute, true).show();
    }

    // ---------- câu nói ----------

    private void lineActions(int at) {
        FakeCalls.Ref r = draft.lines.get(at);
        FakeCalls.Line l = FakeCalls.line(this, r.line);
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (l != null) { labels.add("Nghe thử"); acts.add(() -> play(l)); }
        if (l != null && l.kind == FakeCalls.TTS) { labels.add("Sửa câu"); acts.add(() -> openLine(FakeLineActivity.MODE_TTS, l.id)); }
        labels.add("Khoảng lặng sau câu: " + seconds(r.gap));
        acts.add(() -> chooseSeconds("Khoảng lặng sau câu " + (at + 1), FakeCalls.GAPS, r.gap, v -> { r.gap = v; changed("câu " + (at + 1)); }));
        if (at > 0) { labels.add("Lên trên"); acts.add(() -> { draft.lines.remove(at); draft.lines.add(at - 1, r); changed("câu " + at); say("Đã chuyển lên vị trí " + at); }); }
        if (at < draft.lines.size() - 1) { labels.add("Xuống dưới"); acts.add(() -> { draft.lines.remove(at); draft.lines.add(at + 1, r); changed("câu " + (at + 2)); say("Đã chuyển xuống vị trí " + (at + 2)); }); }
        labels.add("Bỏ khỏi cuộc gọi");
        acts.add(() -> { draft.lines.remove(at); changed(null); say("Đã bỏ câu " + (at + 1)); });
        new AlertDialog.Builder(this).setTitle("Câu " + (at + 1)).setItems(labels.toArray(new String[0]), (x, w) -> acts.get(w).run())
                .setNegativeButton("Đóng", null).show();
    }

    private void addLine() {
        new AlertDialog.Builder(this).setTitle("Thêm câu mới")
                .setItems(new String[]{"Giọng đọc của máy", "Tải tệp âm thanh có sẵn"}, (x, w) -> {
                    if (w == 0) openLine(FakeLineActivity.MODE_TTS, 0);
                    else {
                        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), REQ_UPLOAD); }
                        catch (Exception e) { say("Máy không có trình chọn tệp"); }
                    }
                }).setNegativeButton("Hủy", null).show();
    }

    private void openLine(int mode, int lineId) {
        startActivityForResult(new Intent(this, FakeLineActivity.class).putExtra(FakeLineActivity.EXTRA_MODE, mode).putExtra(FakeLineActivity.EXTRA_LINE, lineId), REQ_LINE);
    }

    private void addRef(int lineId) {
        for (FakeCalls.Ref r : draft.lines) if (r.line == lineId) { changed(null); return; }   // edited sentence already in the call
        draft.lines.add(new FakeCalls.Ref(lineId, 2));
        changed("câu " + draft.lines.size());
        say("Đã thêm câu " + draft.lines.size());
    }

    private void chooseFromStore() {
        List<FakeCalls.Line> all = FakeCalls.lines(this);
        if (all.isEmpty()) { say("Kho câu đang trống. Hãy thêm câu mới."); return; }
        String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) names[i] = all.get(i).label() + " (" + all.get(i).detail() + ")";
        new AlertDialog.Builder(this).setTitle("Câu đã tạo").setItems(names, (x, w) -> {
            FakeCalls.Line l = all.get(w);
            new AlertDialog.Builder(this).setTitle(l.label()).setItems(new String[]{"Thêm vào cuộc gọi", "Nghe thử", "Xóa khỏi kho câu"}, (y, k) -> {
                if (k == 0) addRef(l.id);
                else if (k == 1) { play(l); chooseFromStore(); }
                else if (FakeCalls.lineUsed(this, l.id, -1)) say("Câu này đang dùng trong một cuộc gọi đã lưu, chưa xóa được");
                else { FakeCalls.removeLine(this, l.id); for (int i = draft.lines.size() - 1; i >= 0; i--) if (draft.lines.get(i).line == l.id) draft.lines.remove(i); changed(null); say("Đã xóa khỏi kho câu"); }
            }).setNegativeButton("Đóng", null).show();
        }).setNegativeButton("Đóng", null).show();
    }

    private void play(FakeCalls.Line l) {
        stopPlaying();
        if (l.file.isEmpty() || !new File(l.file).exists()) { say("Không tìm thấy âm thanh của câu này"); return; }
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(l.file);
            player.setVolume(l.volume, l.volume);
            player.prepare();
            player.start();
        } catch (Exception e) { say("Không phát được"); }
    }

    private void stopPlaying() { if (player != null) { try { player.stop(); } catch (Exception ignored) {} player.release(); player = null; } }

    private void importUpload(Uri src) { importUpload(src, this::addRef); }

    private void importUpload(Uri src, java.util.function.IntConsumer done) {
        say("Đang chép tệp");
        new Thread(() -> {
            FakeCalls.Line l = new FakeCalls.Line();
            String name = "Giọng tải lên";
            try (Cursor c = getContentResolver().query(src, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
            } catch (Exception ignored) {}
            String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')) : ".mp3";
            File out = new File(FakeCalls.lineDir(this), "tai_len_" + System.currentTimeMillis() + ext.replaceAll("[^.A-Za-z0-9]", ""));
            boolean ok = false;
            try (InputStream in = getContentResolver().openInputStream(src); OutputStream os = new FileOutputStream(out)) {
                byte[] b = new byte[65536];
                int n;
                while (in != null && (n = in.read(b)) > 0) os.write(b, 0, n);
                ok = in != null;
            } catch (Exception ignored) {}
            long ms = ok ? FakeCalls.durationMs(out.getAbsolutePath()) : 0;
            if (!ok || ms <= 0) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                runOnUiThread(() -> say("Không đọc được tệp âm thanh này"));
                return;
            }
            l.kind = FakeCalls.UPLOAD; l.text = name.replaceAll("\\.[^.]*$", ""); l.file = out.getAbsolutePath(); l.ms = ms;
            FakeCalls.putLine(this, l);
            runOnUiThread(() -> done.accept(l.id));
        }).start();
    }

    // ---------- lưu ----------

    private String problem() {
        if (draft.name.isEmpty() && draft.number.isEmpty()) return "Chưa đặt tên hoặc số người gọi";
        if (draft.talk == FakeScript.ONLY_LINES && draft.lines.isEmpty()) return "Chưa có câu nói nào";
        if (draft.talk == FakeScript.SCRIPT && draft.lines.isEmpty() && draft.pairs.isEmpty()) return "Chưa có cặp câu nào trong kịch bản";
        if (draft.type == FakeSchedule.ONCE && FakeSchedule.next(draft.type, draft.hour, draft.minute, draft.date, 0, 0, System.currentTimeMillis()) == 0 && draft.on)
            return "Thời gian đã chọn đã qua";
        return null;
    }

    private void save() {
        String p = problem();
        if (p != null) { say(p); new AlertDialog.Builder(this).setTitle("Chưa lưu được").setMessage(p).setPositiveButton("Đóng", null).show(); return; }
        FakeCalls.Call d = draft;
        if (d.type == FakeSchedule.AFTER && d.on && (dirty || d.at <= System.currentTimeMillis())) d.at = System.currentTimeMillis() + d.after * 60_000L;
        if (!d.contact.isEmpty() && !d.contactSaved && !d.number.isEmpty() && checkSelfPermission(android.Manifest.permission.WRITE_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            List<ContactStore.Place> places = ContactStore.places(this);
            int simCount = 0;
            for (ContactStore.Place pl : places) if (pl.simSlot >= 0) simCount++;
            for (ContactStore.Place pl : places) {
                if (ContactStore.placeLabel(pl, simCount).equals(d.contact)) {
                    final ContactStore.Place place = pl;
                    final String name = d.name.isEmpty() ? d.number : d.name, number = d.number;
                    d.contactSaved = true;
                    new Thread(() -> ContactStore.add(getApplicationContext(), place, name, number)).start();
                    break;
                }
            }
        }
        FakeCalls.put(this, d);
        FakeCalls.cancelRedial(this, d.id);
        long at = FakeCalls.schedule(this, d);
        dirty = false;
        isNew = false;
        String msg = "Đã lưu. " + (at > 0 ? d.who() + " sẽ gọi lúc " + FakeSchedule.when(at) + "." : "Lịch gọi đang tắt.");
        if (d.redial > 0) msg += " Từ chối thì gọi lại sau " + d.redial + " phút" + (d.redialMax > 0 ? ", tối đa " + d.redialMax + " lần." : ", đến khi nghe máy.");
        say(msg);
        if (at > 0 && !FakeCalls.exactAllowed(this)) {
            say("Lịch gọi đã lưu. Nếu cuộc gọi chưa đúng giờ, hãy bật quyền Báo thức cho Meridian trong cài đặt máy.");
        }
        render();
    }

    private void tryNow() {
        String p = problem();
        if (p != null && p.startsWith("Chưa đặt tên")) p = null;
        if (p != null) { say(p); return; }
        if (FakeCallService.busy()) { say("Đang có một cuộc gọi giả lập"); return; }
        // ring a copy, so trying does not use up or change the saved call
        FakeCalls.Call t = draft.copy();
        t.id = -1; t.log = false; t.missedNotice = false; t.redial = 0; t.on = false;
        FakeCalls.remove(this, -1);
        FakeCalls.put(this, t);
        say("Cuộc gọi thử sẽ đổ chuông sau 3 giây");
        list.postDelayed(() -> FakeCallService.ring(getApplicationContext(), -1, true), 3000);
    }

    private void confirmDelete() {
        FakeCalls.Call d = FakeCalls.call(this, draft.id);
        if (d == null) { finish(); return; }
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Xóa cuộc gọi " + d.who() + "?")
                .setPositiveButton("Xóa", (x, w) -> { FakeCalls.delete(this, d, false); say("Đã xóa"); dirty = false; finish(); })
                .setNegativeButton("Hủy", null);
        if (!d.logIds.isEmpty()) b.setNeutralButton("Xóa cả nhật ký", (x, w) -> { FakeCalls.delete(this, d, true); dirty = false; finish(); })
                .setMessage("Cuộc gọi này đã ghi " + d.logIds.size() + " dòng vào nhật ký cuộc gọi. Chọn Xóa cả nhật ký để xóa luôn các dòng đó.");
        b.show();
    }

    @Override public void onBackPressed() {
        if (!dirty) { super.onBackPressed(); return; }
        new AlertDialog.Builder(this).setTitle("Lưu thay đổi?")
                .setPositiveButton("Lưu", (x, w) -> { save(); if (!dirty) finish(); })
                .setNeutralButton("Không lưu", (x, w) -> { dirty = false; finish(); })
                .setNegativeButton("Hủy", null).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_CONTACT && data.getData() != null) {
            try (Cursor c = getContentResolver().query(data.getData(), new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
                if (c != null && c.moveToFirst()) { draft.name = c.getString(0) == null ? "" : c.getString(0); draft.number = PhoneNumbers.clean(c.getString(1)); changed("Tên người gọi"); }
            } catch (Exception e) { say("Không đọc được liên hệ"); }
        } else if (requestCode == REQ_UPLOAD && data.getData() != null) {
            importUpload(data.getData());
        } else if (requestCode == REQ_LINE) {
            int id = data.getIntExtra(FakeLineActivity.EXTRA_LINE, 0);
            if (id != 0) addRef(id);
        } else if (requestCode == REQ_PAIR_LINE) {
            setPairLine(data.getIntExtra(FakeLineActivity.EXTRA_LINE, 0));
        } else if (requestCode == REQ_PAIR_UPLOAD && data.getData() != null) {
            importUpload(data.getData(), this::setPairLine);
        }
    }

    private static String str(String s) { return s == null ? "" : s; }

    // ---------- đàm thoại ----------

    private String whoSays() { return (draft.name.isEmpty() ? "Người gọi" : draft.name) + " nói"; }

    private void talkSection() {
        FakeCalls.Call d = draft;
        section("Chế độ đàm thoại và âm thanh");
        link("Chế độ đàm thoại: " + FakeScript.MODE_NAMES[d.talk], this::chooseMode);
        link("Âm thanh đường truyền: " + PhoneLineDsp.NAMES[d.sound], this::chooseSound);
        note(PhoneLineDsp.DESCRIPTIONS[d.sound]);
        link("Nghe thử âm thanh đường truyền", this::hearSample);
        if (d.talk == FakeScript.ONLY_LINES) return;
        link("Khi nghe chưa rõ, " + whoSays().toLowerCase() + ": " + (d.notUnderstood.isEmpty() ? "tự động xoay vòng câu tiếp mạch tự nhiên" : "“" + d.notUnderstood + "”"), () ->
                ask("Câu tiếp mạch khi nghe chưa rõ", d.notUnderstood, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                        "Để trống để tự động xoay vòng câu tiếp mạch tự nhiên",
                        v -> { d.notUnderstood = v; changed("Khi nghe chưa rõ"); FakeTalk.prewarm(this, d); }));
        link("Khi tôi im lặng " + d.silence + " giây, " + whoSays().toLowerCase() + ": " + (d.silencePrompt.isEmpty() ? "chờ tiếp" : "“" + d.silencePrompt + "”"), () -> {
            String[] items = {"Câu nói khi tôi im lặng", "Số giây im lặng: " + d.silence};
            new AlertDialog.Builder(this).setTitle("Khi tôi im lặng").setItems(items, (x, w) -> {
                if (w == 0) ask("Câu nói khi bạn im lặng", d.silencePrompt, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, "Để trống thì chờ tiếp",
                        v -> { d.silencePrompt = v; changed("Khi tôi im lặng"); });
                else pick("Số giây im lặng", new String[]{"5 giây", "8 giây", "10 giây", "15 giây"}, -1,
                        k -> { d.silence = new int[]{5, 8, 10, 15}[k]; changed("Khi tôi im lặng"); });
            }).setNegativeButton("Đóng", null).show();
        });
        link("Thử hiểu câu nói", this::tryUnderstand);
        note(PhoneHost.isAssistantVoiceAvailable(this)
                ? "Giọng nói trong cuộc gọi giả sử dụng trực tiếp giọng riêng Kokoro của Trợ lý Meridian."
                : "Giọng nói dùng giọng Trợ lý Meridian (tự dự phòng giọng mặc định khi chưa tải gói giọng).");
    }

    private void chooseMode() {
        String[] names = {
                "Chỉ nói: bên kia phát các câu đã soạn sẵn",
                "Kịch bản thông minh: đối thoại phản hồi tức thì, chạy ngoại tuyến bằng giọng Trợ lý"
        };
        int cur = draft.talk == FakeScript.ONLY_LINES ? 0 : 1;
        pick("Chế độ đàm thoại", names, cur, w -> {
            draft.talk = w == 0 ? FakeScript.ONLY_LINES : FakeScript.SCRIPT;
            if (draft.talk == FakeScript.SCRIPT && draft.pairs.isEmpty()) say("Hãy chọn một trong 10 kịch bản mẫu hoặc nhờ AI thiết kế kịch bản");
            changed("Chế độ đàm thoại");
        });
    }

    private void editPair(int at) {
        FakeScript.Pair p = at < 0 ? new FakeScript.Pair() : draft.pairs.get(at);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        TextView l1 = new TextView(this);
        l1.setText("Tôi nói (nhiều cách nói cách nhau bằng dấu phẩy)");
        EditText heard = new EditText(this);
        heard.setText(p.heard);
        heard.setHint("Ví dụ: em đã ăn cơm chưa, ăn gì chưa");
        heard.setContentDescription("Tôi nói");
        TextView l2 = new TextView(this);
        l2.setText(whoSays());
        EditText reply = new EditText(this);
        reply.setText(p.reply);
        reply.setHint("Ví dụ: Em ăn rồi, anh ăn chưa?");
        reply.setContentDescription(whoSays());
        reply.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(l1); box.addView(heard); box.addView(l2); box.addView(reply);
        new AlertDialog.Builder(this).setTitle(at < 0 ? "Cặp câu mới" : "Sửa cặp " + (at + 1)).setView(box)
                .setPositiveButton("Lưu cặp câu", (x, w) -> {
                    String h = heard.getText().toString().trim(), r = reply.getText().toString().trim();
                    if (FakeScript.phrases(h).isEmpty()) { say("Chưa nhập ô Tôi nói"); return; }
                    if (r.isEmpty() && p.line == 0) { say("Chưa nhập ô " + whoSays()); return; }
                    p.heard = h; p.reply = r;
                    if (at < 0) draft.pairs.add(p);
                    int n = at < 0 ? draft.pairs.size() : at + 1;
                    changed("cặp " + n);
                    say("Đã lưu cặp " + n);
                }).setNegativeButton("Hủy", null).show();
    }

    private void pairActions(int at) {
        FakeScript.Pair p = draft.pairs.get(at);
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        labels.add("Sửa hai ô Tôi nói và " + whoSays()); acts.add(() -> editPair(at));
        labels.add("Nghe thử câu trả lời"); acts.add(() -> previewPair(p));
        labels.add(p.hangUp ? "Bỏ cúp máy sau câu này" : "Cúp máy sau câu này");
        acts.add(() -> { p.hangUp = !p.hangUp; changed("cặp " + (at + 1)); say(p.hangUp ? "Bên kia sẽ cúp máy sau câu này" : "Bên kia sẽ nghe tiếp"); });
        labels.add(p.line == 0 ? "Dùng ghi âm hoặc tệp thay cho giọng đọc" : "Bỏ âm thanh, quay về giọng đọc");
        acts.add(() -> {
            if (p.line != 0) { p.line = 0; changed("cặp " + (at + 1)); return; }
            pairAt = at;
            new AlertDialog.Builder(this).setTitle("Âm thanh cho câu trả lời")
                    .setItems(new String[]{"Tải tệp âm thanh có sẵn", "Chọn câu đã tạo"}, (x, w) -> {
                        if (w == 0) {
                            try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), REQ_PAIR_UPLOAD); }
                            catch (Exception e) { say("Máy không có trình chọn tệp"); }
                        } else {
                            List<FakeCalls.Line> all = FakeCalls.lines(this);
                            if (all.isEmpty()) { say("Kho câu đang trống"); return; }
                            String[] names = new String[all.size()];
                            for (int i = 0; i < names.length; i++) names[i] = all.get(i).label() + " (" + all.get(i).detail() + ")";
                            pick("Câu đã tạo", names, -1, k -> setPairLine(all.get(k).id));
                        }
                    }).setNegativeButton("Hủy", null).show();
        });
        if (at > 0) { labels.add("Lên trên"); acts.add(() -> { draft.pairs.remove(at); draft.pairs.add(at - 1, p); changed("cặp " + at); }); }
        if (at < draft.pairs.size() - 1) { labels.add("Xuống dưới"); acts.add(() -> { draft.pairs.remove(at); draft.pairs.add(at + 1, p); changed("cặp " + (at + 2)); }); }
        labels.add("Xóa cặp câu"); acts.add(() -> { draft.pairs.remove(at); changed(null); say("Đã xóa cặp " + (at + 1)); });
        new AlertDialog.Builder(this).setTitle("Cặp " + (at + 1)).setItems(labels.toArray(new String[0]), (x, w) -> acts.get(w).run())
                .setNegativeButton("Đóng", null).show();
    }

    private void setPairLine(int lineId) {
        if (lineId == 0 || pairAt < 0 || pairAt >= draft.pairs.size()) return;
        draft.pairs.get(pairAt).line = lineId;
        changed("cặp " + (pairAt + 1));
        say("Đã gắn âm thanh cho cặp " + (pairAt + 1));
        pairAt = -1;
    }

    private Speaker pairVoice;

    private void previewPair(FakeScript.Pair p) {
        FakeCalls.Line l = p.line == 0 ? null : FakeCalls.line(this, p.line);
        if (draft.sound != PhoneLineDsp.NATURAL) {
            if (l != null) hearFile(l.file, l.volume); else hearText(p.reply);
            return;
        }
        if (l != null) { play(l); return; }
        hearText(p.reply);
    }

    private void chooseTemplate() {
        pick("10 kịch bản mẫu đời thường", FakeScript.TEMPLATE_NAMES, -1, k -> {
            Runnable apply = () -> {
                FakeScript.Template t = FakeScript.templateFull(k);
                if (draft.name.isEmpty()) draft.name = t.callerName;
                draft.opening = t.opening;
                draft.silencePrompt = t.silencePrompt;
                draft.notUnderstood = t.fallbackPrompt;
                draft.pairs.clear();
                draft.pairs.addAll(t.pairs);
                if (k == 5) { draft.reminderMode = true; draft.reminderSnoozeMin = 10; if (draft.redial <= 0) { draft.redial = 10; draft.redialMax = 3; } }
                FakeTalk.prewarm(this, draft);
                changed("cặp 1");
                say("Đã áp dụng kịch bản " + t.title + " với " + draft.pairs.size() + " nhánh đối thoại và đang dựng sẵn giọng Trợ lý.");
            };
            if (draft.pairs.isEmpty()) apply.run();
            else new AlertDialog.Builder(this).setTitle("Thay kịch bản hiện có?").setMessage("Kịch bản mẫu sẽ thay " + draft.pairs.size() + " cặp câu đang có.")
                    .setPositiveButton("Thay", (x, w) -> apply.run()).setNegativeButton("Hủy", null).show();
        });
    }

    /** Dùng AI Meridian thiết kế sẵn kịch bản chất lượng cao trước cuộc gọi, rồi dựng sẵn giọng Kokoro. */
    private void designScriptWithAi() {
        EditText input = new EditText(this);
        input.setHint("Ví dụ: Sếp gọi bảo khách đến sớm, cần tôi về công ty gấp trong 15 phút");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        new AlertDialog.Builder(this)
                .setTitle("Mô tả tình huống để AI viết kịch bản")
                .setView(input)
                .setPositiveButton("Tạo kịch bản", (d, w) -> {
                    String desc = input.getText().toString().trim();
                    if (desc.isEmpty()) { say("Hãy nhập mô tả tình huống trước"); return; }
                    say("Đang nhờ Trợ lý AI thiết kế kịch bản, vui lòng đợi vài giây");
                    new Thread(() -> {
                        FakeAi.GeneratedScript gen = FakeAi.generateScript(this, desc);
                        runOnUiThread(() -> {
                            if (isFinishing()) return;
                            if (gen == null) {
                                say("Không tạo được kịch bản lúc này. Hãy kiểm tra mạng hoặc chọn từ 10 kịch bản mẫu.");
                                return;
                            }
                            if (draft.name.isEmpty() && !gen.callerName.isEmpty()) draft.name = gen.callerName;
                            if (!gen.opening.isEmpty()) draft.opening = gen.opening;
                            if (!gen.silencePrompt.isEmpty()) draft.silencePrompt = gen.silencePrompt;
                            if (!gen.fallbackPrompt.isEmpty()) draft.notUnderstood = gen.fallbackPrompt;
                            if (!gen.pairs.isEmpty()) {
                                draft.pairs.clear();
                                draft.pairs.addAll(gen.pairs);
                            }
                            FakeTalk.prewarm(this, draft);
                            changed("cặp 1");
                            say("Đã thiết kế xong kịch bản với " + draft.pairs.size() + " cặp câu và đang dựng sẵn giọng Trợ lý.");
                        });
                    }).start();
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    /** Type what you would say and see which pair answers, without calling. */
    private void tryUnderstand() {
        ask("Thử hiểu câu nói", "", InputType.TYPE_CLASS_TEXT, "Gõ câu bạn sẽ nói, ví dụ: bây giờ em đã ăn cơm chưa", v -> {
            if (v.isEmpty()) return;
            java.util.List<String> one = java.util.Collections.singletonList(v);
            int i = FakeScript.match(draft.pairs, one);
            String msg;
            if (i >= 0) {
                msg = "Khớp cặp " + (i + 1) + ". " + whoSays() + ": " + draft.pairs.get(i).reply + (draft.pairs.get(i).hangUp ? ". Rồi cúp máy." : "");
            } else {
                FakeScript.Pair common = FakeScript.universalReply(one);
                if (common != null) {
                    msg = "Nhận diện ý phổ thông. " + whoSays() + ": " + common.reply + (common.hangUp ? ". Rồi cúp máy." : "");
                } else {
                    msg = "Chưa khớp từ khóa. Câu tiếp mạch tự nhiên: " + FakeScript.naturalFallback(draft.notUnderstood, 0);
                }
            }
            say(msg);
            new AlertDialog.Builder(this).setTitle("Kết quả").setMessage(msg).setPositiveButton("Thử câu khác", (x, w) -> tryUnderstand())
                    .setNegativeButton("Đóng", null).show();
        });
    }



    // ---------- âm thanh đường truyền ----------

    private TextToSpeech previewTts;
    private final PhoneVoice.Player previewPlayer = new PhoneVoice.Player(new Handler(Looper.getMainLooper()));
    private int previewJob;

    private void chooseSound() {
        String[] items = new String[PhoneLineDsp.NAMES.length];
        for (int i = 0; i < items.length; i++) items[i] = PhoneLineDsp.NAMES[i] + ". " + PhoneLineDsp.DESCRIPTIONS[i];
        pick("Âm thanh đường truyền", items, draft.sound, w -> { draft.sound = w; changed("Âm thanh đường truyền"); hearSample(); });
    }

    /** The caller's first sentence, as it will sound in the call. */
    private void hearSample() {
        if (draft.talk == FakeScript.ONLY_LINES || !draft.lines.isEmpty()) {
            for (FakeCalls.Ref r : draft.lines) {
                FakeCalls.Line l = FakeCalls.line(this, r.line);
                if (l != null && !l.file.isEmpty() && new File(l.file).exists()) { hearFile(l.file, l.volume); return; }
            }
        }
        String text = !draft.opening.trim().isEmpty() ? draft.opening.trim() : "Alo, anh đấy à? Em gọi mãi mới được. Anh đang ở đâu thế?";
        for (FakeScript.Pair p : draft.pairs) if (p.line == 0 && !p.reply.trim().isEmpty()) { text = p.reply; break; }
        hearText(text);
    }

    private void stopPreview() {
        previewJob++;
        stopPlaying();
        previewPlayer.stop();
        if (pairVoice != null) { pairVoice.shutdown(); pairVoice = null; }
        if (previewTts != null) { try { previewTts.shutdown(); } catch (Exception ignored) {} previewTts = null; }
    }

    /** Reads the words with the caller's voice into a file, then plays it through the phone line. */
    private void hearText(String text) {
        stopPreview();
        int mine = previewJob;
        File wav = new File(getCacheDir(), "line_preview.wav");
        if (PhoneHost.isAssistantVoiceAvailable(this)) {
            new Thread(() -> {
                //noinspection ResultOfMethodCallIgnored
                wav.delete();
                boolean ok = PhoneHost.synthesizeAssistantVoiceToWav(this, text, wav, draft.rate);
                runOnUiThread(() -> {
                    if (mine != previewJob || isFinishing()) return;
                    if (ok && wav.length() > 44) hearFile(wav.getAbsolutePath(), draft.volume, mine);
                    else hearTextFallbackTts(text, wav, mine);
                });
            }).start();
            return;
        }
        hearTextFallbackTts(text, wav, mine);
    }

    private void hearTextFallbackTts(String text, File wav, int mine) {
        TextToSpeech[] t = new TextToSpeech[1];
        TextToSpeech.OnInitListener init = status -> runOnUiThread(() -> {
            if (mine != previewJob || t[0] == null) return;
            if (status != TextToSpeech.SUCCESS) { say("Không đọc được câu thử"); return; }
            try {
                t[0].setLanguage(new java.util.Locale("vi", "VN"));
                t[0].setSpeechRate(draft.rate);
                t[0].setPitch(draft.pitch);
            } catch (Exception ignored) {}
            t[0].setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { runOnUiThread(() -> { if (mine == previewJob) hearFile(wav.getAbsolutePath(), draft.volume, mine); }); }
                @Override @SuppressWarnings("deprecation") public void onError(String id) { runOnUiThread(() -> say("Không đọc được câu thử")); }
            });
            //noinspection ResultOfMethodCallIgnored
            wav.delete();
            if (t[0].synthesizeToFile(text, new Bundle(), wav, "preview") != TextToSpeech.SUCCESS) say("Không đọc được câu thử");
        });
        previewTts = t[0] = new TextToSpeech(this, init);
    }

    private void hearFile(String file, float volume) {
        stopPreview();
        hearFile(file, volume, previewJob);
    }

    private void hearFile(String file, float volume, int mine) {
        int sound = draft.sound;
        new Thread(() -> {
            PhoneLineDsp.Pcm in = PhoneVoice.decode(file);
            PhoneLineDsp.Pcm out = in == null ? null : PhoneLineDsp.process(in.data, in.rate, sound, file.hashCode());
            runOnUiThread(() -> {
                if (mine != previewJob || isFinishing()) return;
                if (out == null || !previewPlayer.play(out, AudioAttributes.USAGE_MEDIA, volume, null)) say("Không phát được âm thanh");
            });
        }).start();
    }

    @Override protected void onDestroy() {
        stopPreview();
        if (pairVoice != null) pairVoice.shutdown();
        stopPlaying();
        super.onDestroy();
    }
}
