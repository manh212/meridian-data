package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.service.notification.StatusBarNotification;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Nhóm tiện ích Offline & Cảm biến cho Meridian Launcher:
 * Đếm bước chân (#steps), Bài tập thở (#breathe), Thông báo gần đây (#recent_notif),
 * Kỷ niệm & Sinh nhật Âm/Dương (#anniversary) và Tính tiền điện 5 bậc EVN.
 */
final class WellnessWidgets {

    interface Callback {
        void say(String text);
        void refresh();
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Callback cb;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Step counter state
    private SensorManager sensorManager;
    private SensorEventListener stepListener;

    // Breathing exercise state
    private boolean breathingActive = false;
    private int breathePattern = 0; // 0 = 4-7-8, 1 = 4-4-4
    private int breatheCycle = 0;
    private int breathePhase = 0;

    WellnessWidgets(Context context, SharedPreferences prefs, Callback cb) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        this.cb = cb;
    }

    void onResume(boolean stepsPinned) {
        if (stepsPinned) startStepSensor();
        else stopStepSensor();
    }

    void onPause() {
        stopStepSensor();
        stopBreathing(false);
    }

    void onDestroy() {
        stopStepSensor();
        stopBreathing(false);
    }

    // =========================================================================
    //  1. ĐẾM BƯỚC CHÂN HÔM NAY (#steps)
    // =========================================================================

    void startStepSensor() {
        if (!ReaderAccess.enabled(context)) return;
        try {
            if (stepListener != null) return;
            sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) return;
            Sensor stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
            if (stepSensor == null) return;
            stepListener = new SensorEventListener() {
                @Override public void onSensorChanged(SensorEvent event) {
                    if (!ReaderAccess.enabled(context)) { stopStepSensor(); return; }
                    if (event.values == null || event.values.length == 0) return;
                    long total = (long) event.values[0];
                    String today = todayKey();
                    String savedDay = prefs.getString("w_steps_day", "");
                    long base = prefs.getLong("w_steps_base", -1L);
                    if (!today.equals(savedDay) || base < 0 || total < base) {
                        prefs.edit()
                                .putString("w_steps_day", today)
                                .putLong("w_steps_base", total)
                                .putLong("w_steps_today", 0L)
                                .apply();
                    } else {
                        prefs.edit().putLong("w_steps_today", total - base).apply();
                    }
                    cb.refresh();
                }

                @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
            };
            sensorManager.registerListener(stepListener, stepSensor, SensorManager.SENSOR_DELAY_UI);
        } catch (Throwable ignored) {}
    }

    void stopStepSensor() {
        try {
            if (sensorManager != null && stepListener != null) {
                sensorManager.unregisterListener(stepListener);
            }
        } catch (Throwable ignored) {}
        stepListener = null;
    }

    String getStepsSummary() {
        String today = todayKey();
        long steps = today.equals(prefs.getString("w_steps_day", "")) ? prefs.getLong("w_steps_today", 0L) : 0L;
        int goal = prefs.getInt("w_steps_goal", 6000);
        double km = steps * 0.00072;
        int kcal = (int) Math.round(steps * 0.04);
        return String.format(Locale.getDefault(),
                "Bước chân hôm nay: %d / %d bước (%.2f km, ~%d kcal)", steps, goal, km, kcal);
    }

    void showStepsDialog(Context uiCtx) {
        startStepSensor();
        List<LauncherWidgets.Action> acts = new ArrayList<>();
        acts.add(new LauncherWidgets.Action("Đọc số bước hiện tại", () -> cb.say(getStepsSummary())));
        acts.add(new LauncherWidgets.Action("Đặt mục tiêu bước/ngày (hiện tại " + prefs.getInt("w_steps_goal", 6000) + ")", () -> {
            EditText et = new EditText(uiCtx);
            et.setInputType(InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(prefs.getInt("w_steps_goal", 6000)));
            new LauncherWidgets.WidgetDialog(uiCtx)
                    .setTitle("Mục tiêu bước chân mỗi ngày")
                    .setView(et)
                    .setPositiveButton("Lưu", (d, w) -> {
                        try {
                            int g = Integer.parseInt(et.getText().toString().trim());
                            if (g >= 500 && g <= 100000) {
                                prefs.edit().putInt("w_steps_goal", g).apply();
                                cb.refresh();
                                cb.say("Đã đặt mục tiêu " + g + " bước mỗi ngày");
                            }
                        } catch (Throwable ignored) {}
                    })
                    .setNegativeButton("Hủy", null)
                    .show();
        }));
        acts.add(new LauncherWidgets.Action("Đặt lại số bước hôm nay về 0", () -> {
            long curTotal = prefs.getLong("w_steps_base", 0L) + prefs.getLong("w_steps_today", 0L);
            prefs.edit().putString("w_steps_day", todayKey()).putLong("w_steps_base", curTotal).putLong("w_steps_today", 0L).apply();
            cb.refresh();
            cb.say("Đã đặt lại số bước hôm nay về 0");
        }));
        showActionsDialog(uiCtx, "Đếm bước chân hôm nay", acts);
    }

    // =========================================================================
    //  2. BÀI TẬP THỞ THƯ GIÃN (#breathe)
    // =========================================================================

    String getBreatheSummary() {
        String mode = breathePattern == 0 ? "4-7-8 thư giãn sâu" : "4-4-4 cân bằng";
        if (breathingActive) {
            String[] pNames = {"Hít vào", "Giữ hơi", "Thở ra"};
            return "Đang tập thở (" + mode + "): Nhịp " + (breatheCycle + 1) + "/4 — " + pNames[breathePhase];
        }
        return "Bài tập thở thư giãn (" + mode + "): Chạm đúp để bắt đầu";
    }

    void toggleBreathing() {
        if (!ReaderAccess.enabled(context)) return;
        if (breathingActive) {
            stopBreathing(true);
        } else {
            breathingActive = true;
            breatheCycle = 0;
            breathePhase = 0;
            runBreatheStep();
        }
    }

    void switchBreathePattern() {
        breathePattern = (breathePattern + 1) % 2;
        cb.refresh();
        cb.say("Đã chuyển sang nhịp thở " + (breathePattern == 0 ? "4 7 8 thư giãn sâu" : "4 4 4 cân bằng"));
    }

    private final Runnable breatheRunnable = this::runBreatheStep;

    private void runBreatheStep() {
        if (!ReaderAccess.enabled(context)) return;
        if (!breathingActive) return;
        if (breatheCycle >= 4) {
            stopBreathing(false);
            vibratePulse(180);
            cb.say("Hoàn thành 4 nhịp thở thư giãn. Chúc bạn thư thái.");
            cb.refresh();
            return;
        }
        int inhaleSec = 4;
        int holdSec = breathePattern == 0 ? 7 : 4;
        int exhaleSec = breathePattern == 0 ? 8 : 4;

        if (breathePhase == 0) {
            vibratePulse(60);
            cb.say("Hít vào chậm " + inhaleSec + " giây");
            breathePhase = 1;
            cb.refresh();
            handler.postDelayed(breatheRunnable, inhaleSec * 1000L);
        } else if (breathePhase == 1) {
            vibratePulse(40);
            cb.say("Giữ hơi " + holdSec + " giây");
            breathePhase = 2;
            cb.refresh();
            handler.postDelayed(breatheRunnable, holdSec * 1000L);
        } else {
            vibratePulse(90);
            cb.say("Thở ra từ từ " + exhaleSec + " giây");
            breathePhase = 0;
            breatheCycle++;
            cb.refresh();
            handler.postDelayed(breatheRunnable, exhaleSec * 1000L);
        }
    }

    void stopBreathing(boolean announce) {
        breathingActive = false;
        handler.removeCallbacks(breatheRunnable);
        cb.refresh();
        if (announce) cb.say("Đã dừng bài tập thở");
    }

    // =========================================================================
    //  3. ĐỌC LẠI THÔNG BÁO MỚI NHẤT (#recent_notif)
    // =========================================================================

    String getRecentNotifsSummary() {
        List<String> list = collectRecentNotifs();
        if (list.isEmpty()) {
            return "Thông báo gần đây: hiện không có thông báo mới";
        }
        return "Thông báo mới (" + list.size() + "): " + list.get(0);
    }

    void showRecentNotifsDialog(Context uiCtx) {
        if (!ReaderAccess.allow(uiCtx)) return;
        List<String> list = collectRecentNotifs();
        if (list.isEmpty()) {
            cb.say("Hiện không có thông báo mới nào");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            sb.append(i + 1).append(". ").append(list.get(i)).append("\n\n");
        }
        cb.say(list.get(0));
        new LauncherWidgets.WidgetDialog(uiCtx)
                .setTitle("Thông báo quan trọng mới nhất (" + list.size() + ")")
                .setMessage(sb.toString().trim())
                .setPositiveButton("Đọc tất cả", (d, w) -> { if (ReaderAccess.allow(uiCtx)) cb.say(sb.toString().replace("\n\n", ". ")); })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private List<String> collectRecentNotifs() {
        List<String> out = new ArrayList<>();
        if (!ReaderAccess.enabled(context)) return out;
        try {
            List<StatusBarNotification> copy = new ArrayList<>(MeridianNotificationService.active);
            copy.sort((a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
            SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.getDefault());
            for (StatusBarNotification sbn : copy) {
                if (sbn == null || sbn.getNotification() == null) continue;
                Notification n = sbn.getNotification();
                if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) continue;
                if (n.extras == null) continue;
                CharSequence tCs = n.extras.getCharSequence(Notification.EXTRA_TITLE);
                CharSequence bCs = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
                if (bCs == null) bCs = n.extras.getCharSequence(Notification.EXTRA_TEXT);
                String title = tCs != null ? tCs.toString().trim() : "";
                String body = bCs != null ? bCs.toString().trim() : "";
                if (title.isEmpty() && body.isEmpty()) continue;
                String time = hm.format(new Date(sbn.getPostTime()));
                String app = appLabel(sbn.getPackageName());
                String item = "[" + time + " · " + app + "] " + title + (body.isEmpty() ? "" : ": " + body);
                out.add(item);
                if (out.size() >= 5) break;
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private String appLabel(String pkg) {
        if (pkg == null) return "Ứng dụng";
        try {
            return context.getPackageManager().getApplicationLabel(
                    context.getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable e) {
            return pkg;
        }
    }

    // =========================================================================
    //  4. KỶ NIỆM & SINH NHẬT NGƯỜI THÂN (#anniversary - ÂM & DƯƠNG)
    // =========================================================================

    String getAnniversarySummary() {
        List<String> upcoming = computeUpcomingAnniversaries();
        if (upcoming.isEmpty()) {
            return "Sinh nhật & Kỷ niệm: chưa có sự kiện (chạm đúp để thêm)";
        }
        return upcoming.get(0);
    }

    void showAnniversaryDialog(Context uiCtx) {
        List<LauncherWidgets.Action> acts = new ArrayList<>();
        List<String> upcoming = computeUpcomingAnniversaries();
        if (!upcoming.isEmpty()) {
            for (String s : upcoming) {
                acts.add(new LauncherWidgets.Action(s, () -> cb.say(s)));
            }
        }
        acts.add(new LauncherWidgets.Action("Thêm sinh nhật / kỷ niệm mới", () -> showAddAnniversaryDialog(uiCtx)));
        if (loadAnniversaries().length() > 0) {
            acts.add(new LauncherWidgets.Action("Xóa một sự kiện đã lưu", () -> showDeleteAnniversaryDialog(uiCtx)));
        }
        showActionsDialog(uiCtx, "Sinh nhật & Kỷ niệm (Âm/Dương)", acts);
    }

    private void showAddAnniversaryDialog(Context uiCtx) {
        LinearLayout box = new LinearLayout(uiCtx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * uiCtx.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        final EditText nameEt = new EditText(uiCtx);
        nameEt.setHint("Tên sự kiện (vd: Sinh nhật Mẹ)");
        final EditText dateEt = new EditText(uiCtx);
        dateEt.setHint("Ngày/tháng (vd: 15/8)");
        box.addView(nameEt);
        box.addView(dateEt);

        new LauncherWidgets.WidgetDialog(uiCtx)
                .setTitle("Thêm Sinh nhật / Kỷ niệm")
                .setView(box)
                .setPositiveButton("Lưu theo Dương lịch", (d, w) -> saveAnniversary(nameEt.getText().toString(), dateEt.getText().toString(), false))
                .setNeutralButton("Lưu theo Âm lịch", (d, w) -> saveAnniversary(nameEt.getText().toString(), dateEt.getText().toString(), true))
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void saveAnniversary(String name, String dm, boolean lunar) {
        String cleanName = name == null ? "" : name.trim();
        String[] parts = dm == null ? new String[0] : dm.trim().split("[/-]");
        if (cleanName.isEmpty() || parts.length < 2) {
            cb.say("Vui lòng nhập tên và ngày tháng theo dạng ngày/tháng");
            return;
        }
        try {
            int day = Integer.parseInt(parts[0].trim());
            int month = Integer.parseInt(parts[1].trim());
            if (day < 1 || day > 31 || month < 1 || month > 12) throw new IllegalArgumentException();
            JSONArray arr = loadAnniversaries();
            JSONObject obj = new JSONObject();
            obj.put("name", cleanName);
            obj.put("day", day);
            obj.put("month", month);
            obj.put("lunar", lunar);
            arr.put(obj);
            prefs.edit().putString("w_anniversaries", arr.toString()).apply();
            cb.refresh();
            cb.say("Đã lưu " + cleanName + " ngày " + day + "/" + month + (lunar ? " âm lịch" : " dương lịch"));
        } catch (Throwable e) {
            cb.say("Ngày tháng không hợp lệ");
        }
    }

    private void showDeleteAnniversaryDialog(Context uiCtx) {
        JSONArray arr = loadAnniversaries();
        List<LauncherWidgets.Action> acts = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            final int idx = i;
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String label = o.optString("name") + " (" + o.optInt("day") + "/" + o.optInt("month")
                    + (o.optBoolean("lunar") ? " Âm" : " Dương") + ")";
            acts.add(new LauncherWidgets.Action("Xóa: " + label, () -> {
                JSONArray next = new JSONArray();
                for (int j = 0; j < arr.length(); j++) {
                    if (j != idx) next.put(arr.opt(j));
                }
                prefs.edit().putString("w_anniversaries", next.toString()).apply();
                cb.refresh();
                cb.say("Đã xóa " + label);
            }));
        }
        showActionsDialog(uiCtx, "Xóa sự kiện kỷ niệm", acts);
    }

    private JSONArray loadAnniversaries() {
        try {
            return new JSONArray(prefs.getString("w_anniversaries", "[]"));
        } catch (Throwable e) {
            return new JSONArray();
        }
    }

    private List<String> computeUpcomingAnniversaries() {
        JSONArray arr = loadAnniversaries();
        if (arr.length() == 0) return new ArrayList<>();
        Calendar today = Calendar.getInstance();
        int todayJd = VietnameseLunar.jdFromDate(
                today.get(Calendar.DAY_OF_MONTH), today.get(Calendar.MONTH) + 1, today.get(Calendar.YEAR));
        int curYear = today.get(Calendar.YEAR);
        VietnameseLunar.LunarDate curLunar = VietnameseLunar.toLunar(
                today.get(Calendar.DAY_OF_MONTH), today.get(Calendar.MONTH) + 1, curYear);

        List<long[]> diffs = new ArrayList<>();
        List<String> texts = new ArrayList<>();

        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String name = o.optString("name", "");
            int d = o.optInt("day", 1);
            int m = o.optInt("month", 1);
            boolean lunar = o.optBoolean("lunar", false);
            int targetJd;
            if (lunar) {
                int[] sol = VietnameseLunar.toSolar(d, m, curLunar.year, false);
                targetJd = VietnameseLunar.jdFromDate(sol[0], sol[1], sol[2]);
                if (targetJd < todayJd) {
                    sol = VietnameseLunar.toSolar(d, m, curLunar.year + 1, false);
                    targetJd = VietnameseLunar.jdFromDate(sol[0], sol[1], sol[2]);
                }
            } else {
                targetJd = VietnameseLunar.jdFromDate(d, m, curYear);
                if (targetJd < todayJd) {
                    targetJd = VietnameseLunar.jdFromDate(d, m, curYear + 1);
                }
            }
            int diff = targetJd - todayJd;
            String prefix = diff == 0 ? "HÔM NAY: " : (diff <= 3 ? "SẮP TỚI (" + diff + " ngày nữa): " : "Còn " + diff + " ngày: ");
            String txt = prefix + name + " (" + d + "/" + m + (lunar ? " Âm lịch" : " Dương lịch") + ")";
            diffs.add(new long[]{diff, texts.size()});
            texts.add(txt);
        }
        diffs.sort((a, b) -> Long.compare(a[0], b[0]));
        List<String> out = new ArrayList<>();
        for (long[] pair : diffs) out.add(texts.get((int) pair[1]));
        return out;
    }

    // =========================================================================
    //  5. TÍNH TIỀN ĐIỆN 5 BẬC EVN (CHO #outage)
    // =========================================================================

    static void showElectricityCalculator(Context uiCtx, Callback cb) {
        EditText et = new EditText(uiCtx);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setHint("Nhập số kWh tiêu thụ trong tháng (vd: 250)");
        new LauncherWidgets.WidgetDialog(uiCtx)
                .setTitle("Tính tiền điện sinh hoạt 5 bậc")
                .setView(et)
                .setPositiveButton("Tính tiền", (d, w) -> {
                    try {
                        int kwh = Integer.parseInt(et.getText().toString().trim());
                        if (kwh <= 0) return;
                        String res = calculateEvn5Tier(kwh);
                        cb.say(res);
                        new LauncherWidgets.WidgetDialog(uiCtx)
                                .setTitle("Ước tính tiền điện " + kwh + " kWh")
                                .setMessage(res)
                                .setPositiveButton("Đóng", null)
                                .show();
                    } catch (Throwable ignored) {}
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private static String calculateEvn5Tier(int kwh) {
        // Biểu giá bán lẻ điện sinh hoạt 5 bậc + 8% VAT
        int[] caps = {100, 100, 200, 300, Integer.MAX_VALUE};
        int[] rates = {1984, 2380, 2998, 3350, 3460};
        int rem = kwh;
        long preVat = 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < caps.length && rem > 0; i++) {
            int used = Math.min(rem, caps[i]);
            long sub = (long) used * rates[i];
            preVat += sub;
            rem -= used;
            sb.append("Bậc ").append(i + 1).append(" (").append(used).append(" kWh × ").append(rates[i]).append("đ): ")
                    .append(formatVnd(sub)).append("\n");
        }
        long vat = Math.round(preVat * 0.08);
        long total = preVat + vat;
        sb.append("\nChưa thuế: ").append(formatVnd(preVat))
                .append("\nVAT 8%: ").append(formatVnd(vat))
                .append("\nTổng cộng: ").append(formatVnd(total));
        return sb.toString();
    }

    private static String formatVnd(long v) {
        return new DecimalFormat("#,###").format(v) + " đồng";
    }

    private String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private void vibratePulse(int ms) {
        try {
            Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(ms);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void showActionsDialog(Context uiCtx, String title, List<LauncherWidgets.Action> actions) {
        String[] labels = new String[actions.size()];
        for (int i = 0; i < actions.size(); i++) labels[i] = actions.get(i).label;
        new LauncherWidgets.WidgetDialog(uiCtx)
                .setTitle(title)
                .setItems(labels, (d, which) -> actions.get(which).run.run())
                .setNegativeButton("Đóng", null)
                .show();
    }
}
