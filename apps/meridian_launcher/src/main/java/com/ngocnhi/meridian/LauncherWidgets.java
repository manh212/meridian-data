package com.ngocnhi.meridian;

import android.Manifest;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Kho tiện ích (Widget Hub) cho Meridian Launcher: quản lý tập trung toàn bộ tiện ích
 * Offline và Online, cài đặt từng tiện ích, và hộp thoại "Quản lý tiện ích màn hình chính".
 */
final class LauncherWidgets {

    static final String W_TIME = "#time";
    static final String W_BATTERY = "#battery";
    static final String W_STATUS = "#status";
    static final String W_LUNAR = "#lunar";
    static final String W_COUNTDOWN = "#countdown";
    static final String W_ALARM = "#alarm";
    static final String W_STOPWATCH = "#stopwatch";
    static final String W_TIMER = "#timer";
    static final String W_WEATHER = "#weather";
    static final String W_RAIN = "#rain";
    static final String W_AQI = "#aqi";
    static final String W_FLASHLIGHT = "#flashlight";
    static final String W_RINGER = "#ringer";
    static final String W_CALENDAR = "#calendar";
    static final String W_NOTE_PREFIX = "#note_";
    static final String W_NOTE_DEFAULT = "#note";
    static final String W_CHECKLIST = "#checklist";
    static final String W_WATER = "#water";
    static final String W_CONTACT_PREFIX = "#contact_";
    static final String W_ADDRESS = "#address";
    static final String W_FX = "#fx";
    static final String W_GOLD = "#gold";
    static final String W_ONTHISDAY = "#onthisday";
    static final String W_OUTAGE = "#outage";
    static final String W_FUEL = "#fuel";
    static final String W_STOCKS = "#stocks";
    static final String W_NEARBY = "#nearby";
    static final String W_INTEREST = "#interest";
    static final String W_HOROSCOPE = "#horoscope";
    static final String W_TV = "#tv";
    static final String W_RECENT_NOTIF = "#recent_notif";
    static final String W_STEPS = "#steps";
    static final String W_BREATHE = "#breathe";
    static final String W_NEWS_BRIEF = "#news_brief";
    static final String W_WIKI = "#wiki";
    static final String W_LOTTERY = "#lottery";
    static final String W_FOOTBALL = "#football";
    static final String W_ANNIVERSARY = "#anniversary";

    /** A visible widget editor / result must not survive disabling the reader. */
    static final class WidgetDialog extends AlertDialog.Builder {
        WidgetDialog(Context context) { super(context); }
        @Override public AlertDialog show() {
            AlertDialog dialog = super.show();
            Runnable stopWatch = ReaderAccess.watch(dialog.getContext(), dialog::dismiss);
            dialog.setOnDismissListener(ignored -> stopWatch.run());
            return dialog;
        }
    }

    static final class Action {
        final String label;
        final Runnable run;
        final LauncherSettingsNavigation.Selection behavior;

        Action(String label, Runnable run) {
            this(label, run, LauncherSettingsNavigation.Selection.STAY);
        }

        Action(String label, Runnable run, LauncherSettingsNavigation.Selection behavior) {
            this.label = label;
            this.run = run;
            this.behavior = behavior;
        }
    }

    static final class WidgetDef {
        final String key;
        final String title;
        final String category;
        final boolean online;
        final boolean multiInstance;
        final String desc;

        WidgetDef(String key, String title, String category, boolean online, boolean multiInstance, String desc) {
            this.key = key;
            this.title = title;
            this.category = category;
            this.online = online;
            this.multiInstance = multiInstance;
            this.desc = desc;
        }
    }

    interface Host {
        Context getUiContext();
        SharedPreferences getPrefs();
        void say(String text);
        void refreshInfoViews();
        boolean addWidgetToScreen(String key, String title);
        void removeWidgetFromScreen(String key);
        boolean isWidgetOnCurrentPage(String key);
        List<String> getAllPinnedWidgetKeys();
        void showActions(String title, Supplier<List<Action>> actions);
        default void showActions(String title, List<Action> actions) {
            showActions(title, () -> actions);
        }
        boolean isSettingsMenuActive();
        void showSearchPinCommand();
        void startActivitySafe(Intent intent, String failMsg);
        String getBatteryText();
        String getCombinedStatusText();
    }

    private static final String CAT_TIME = "Thời gian và lịch";
    private static final String CAT_WEATHER = "Thời tiết và môi trường (Online)";
    private static final String CAT_SYSTEM = "Hệ thống và điều khiển";
    private static final String CAT_LIFE = "Công việc và đời sống";
    private static final String CAT_CONTACT = "Liên lạc và vị trí";
    private static final String CAT_FINANCE = "Tài chính và kiến thức (Online)";

    private static final List<WidgetDef> CATALOG = new ArrayList<>();
    static {
        CATALOG.add(new WidgetDef(W_TIME, "Giờ và ngày dương", CAT_TIME, false, false, "Đọc giờ, ngày dương, tùy chọn giây và tuần"));
        CATALOG.add(new WidgetDef(W_LUNAR, "Lịch Âm – Dương Việt Nam", CAT_TIME, false, false, "Ngày âm, Can Chi, tiết khí, lễ Tết, tra đổi ngày"));
        CATALOG.add(new WidgetDef(W_COUNTDOWN, "Đếm ngược sự kiện & Tết", CAT_TIME, false, false, "Đếm ngày đến Tết Nguyên Đán hoặc sự kiện tự đặt"));
        CATALOG.add(new WidgetDef(W_ALARM, "Báo thức sắp tới", CAT_TIME, false, false, "Đọc báo thức kế tiếp của hệ thống"));
        CATALOG.add(new WidgetDef(W_STOPWATCH, "Đồng hồ bấm giờ", CAT_TIME, false, false, "Chạm đúp bắt đầu/tạm dừng, ghi vòng"));
        CATALOG.add(new WidgetDef(W_TIMER, "Hẹn giờ đếm ngược nhanh", CAT_TIME, false, false, "Chọn nhanh 1–30 phút, báo rung và giọng nói"));

        CATALOG.add(new WidgetDef(W_WEATHER, "Thời tiết hiện tại", CAT_WEATHER, true, false, "Nhiệt độ, cảm giác, độ ẩm, gió và dự báo 7 ngày"));
        CATALOG.add(new WidgetDef(W_RAIN, "Cảnh báo mưa sắp tới", CAT_WEATHER, true, false, "Xác suất và lượng mưa trong 6 giờ tới"));
        CATALOG.add(new WidgetDef(W_AQI, "Chất lượng không khí (AQI)", CAT_WEATHER, true, false, "Chỉ số AQI, bụi mịn PM2.5, PM10"));

        CATALOG.add(new WidgetDef(W_STATUS, "Trạng thái tổng hợp", CAT_SYSTEM, false, false, "Giờ, pin, mạng và thông báo chưa đọc"));
        CATALOG.add(new WidgetDef(W_BATTERY, "Pin", CAT_SYSTEM, false, false, "Phần trăm pin và trạng thái sạc"));
        CATALOG.add(new WidgetDef(W_FLASHLIGHT, "Đèn pin bật/tắt nhanh", CAT_SYSTEM, false, false, "Chạm đúp bật/tắt đèn pin tức thì"));
        CATALOG.add(new WidgetDef(W_RINGER, "Chế độ chuông & Không làm phiền", CAT_SYSTEM, false, false, "Chạm đúp xoay vòng Chuông / Rung / Im lặng"));

        CATALOG.add(new WidgetDef(W_CALENDAR, "Lịch hẹn hôm nay", CAT_LIFE, false, false, "Đọc sự kiện lịch hôm nay và ngày mai"));
        CATALOG.add(new WidgetDef(W_NOTE_DEFAULT, "Ghi chú nhanh", CAT_LIFE, false, true, "Ghim 1 hoặc nhiều thẻ ghi chú lên màn hình chính"));
        CATALOG.add(new WidgetDef(W_CHECKLIST, "Danh sách việc cần làm", CAT_LIFE, false, false, "Đếm việc chưa xong, đánh dấu hoàn thành"));
        CATALOG.add(new WidgetDef(W_WATER, "Nhắc uống nước / uống thuốc", CAT_LIFE, false, false, "Đếm cốc nước và liều thuốc sáng/trưa/tối"));

        CATALOG.add(new WidgetDef(W_CONTACT_PREFIX, "Nút gọi / nhắn nhanh người thân", CAT_CONTACT, false, true, "Chạm đúp gọi ngay, vuốt nhắn tin hoặc mở Zalo"));
        CATALOG.add(new WidgetDef(W_ADDRESS, "Địa chỉ vị trí hiện tại", CAT_CONTACT, true, false, "Đọc tên đường, phường, quận đang đứng"));

        CATALOG.add(new WidgetDef(W_FX, "Tỷ giá ngoại tệ", CAT_FINANCE, true, false, "USD, EUR, JPY, KRW, CNY sang VND và quy đổi nhanh"));
        CATALOG.add(new WidgetDef(W_GOLD, "Giá vàng & Thị trường", CAT_FINANCE, true, false, "Giá vàng thế giới XAU/USD quy đổi triệu/lượng"));
        CATALOG.add(new WidgetDef(W_ONTHISDAY, "Ngày này năm xưa (Wikipedia VN)", CAT_FINANCE, true, false, "Sự kiện lịch sử nổi bật hôm nay"));

        CATALOG.add(new WidgetDef(W_OUTAGE, "Lịch cắt điện & Tính tiền điện", CAT_LIFE, true, false, "Lịch cắt điện theo tỉnh, tính tiền điện 5 bậc và gọi EVN 1558"));
        CATALOG.add(new WidgetDef(W_ANNIVERSARY, "Sinh nhật & Kỷ niệm (Âm/Dương)", CAT_LIFE, false, false, "Nhắc sinh nhật, ngày kỷ niệm theo cả lịch Âm và Dương"));
        CATALOG.add(new WidgetDef(W_STEPS, "Đếm bước chân hôm nay", CAT_LIFE, false, false, "Đếm bước đi bộ, quãng đường và calo ngoại tuyến"));
        CATALOG.add(new WidgetDef(W_BREATHE, "Bài tập thở thư giãn", CAT_LIFE, false, false, "Hướng dẫn thở 4-7-8 hoặc 4-4-4 bằng giọng nói và rung"));
        CATALOG.add(new WidgetDef(W_RECENT_NOTIF, "Đọc lại thông báo mới nhất", CAT_SYSTEM, false, false, "Lưu và đọc lại 5 thông báo quan trọng vừa đến"));
        CATALOG.add(new WidgetDef(W_NEARBY, "Quanh đây & Trạm xe buýt", CAT_CONTACT, true, false, "Tìm trạm xe buýt, nhà thuốc, ATM, quán ăn gần bạn"));

        CATALOG.add(new WidgetDef(W_FUEL, "Giá xăng dầu hôm nay", CAT_FINANCE, true, false, "Bảng giá xăng RON95, E5, dầu DO Petrolimex"));
        CATALOG.add(new WidgetDef(W_STOCKS, "Chỉ số chứng khoán", CAT_FINANCE, true, false, "VN-Index, HNX và mã cổ phiếu theo dõi"));
        CATALOG.add(new WidgetDef(W_INTEREST, "Lãi suất tiết kiệm ngân hàng", CAT_FINANCE, true, false, "Lãi suất kỳ hạn 6–12 tháng cao nhất"));
        CATALOG.add(new WidgetDef(W_NEWS_BRIEF, "Điểm tin nhanh trong ngày", CAT_FINANCE, true, false, "Đọc 5 tiêu đề nóng nhất theo chuyên mục RSS"));
        CATALOG.add(new WidgetDef(W_WIKI, "Tra cứu Wikipedia tức thì", CAT_FINANCE, true, false, "Tìm và nghe tóm tắt Wikipedia tiếng Việt"));
        CATALOG.add(new WidgetDef(W_LOTTERY, "Kết quả Xổ số 3 miền", CAT_FINANCE, true, false, "Cập nhật kết quả xổ số Bắc, Trung, Nam"));
        CATALOG.add(new WidgetDef(W_FOOTBALL, "Lịch & Tỷ số Bóng đá", CAT_FINANCE, true, false, "Tỷ số và lịch thi đấu các giải bóng đá lớn"));
        CATALOG.add(new WidgetDef(W_HOROSCOPE, "Tử vi 12 cung hôm nay", CAT_FINANCE, true, false, "Xem tổng quan tử vi theo cung hoàng đạo"));
        CATALOG.add(new WidgetDef(W_TV, "Lịch phát sóng truyền hình", CAT_FINANCE, true, false, "Lịch phát sóng VTV1, VTV3... hôm nay"));
    }

    private final Host host;
    private OnlineWidgetClient online;
    private Runnable stopReaderWatch;
    private final WellnessWidgets wellness;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Stopwatch state
    private boolean swRunning = false;
    private long swStartElapsed = 0L;
    private long swAccumMs = 0L;
    private final List<String> swLaps = new ArrayList<>();

    // Timer state
    private long timerEndElapsed = 0L;
    private String timerLabel = "";
    private final Runnable timerDoneRunnable = new Runnable() {
        @Override public void run() {
            if (!enabled() || timerEndElapsed == 0L) return;
            long rem = timerEndElapsed - SystemClock.elapsedRealtime();
            if (rem > 200) {
                handler.postDelayed(this, Math.min(rem, 1000L));
                host.refreshInfoViews();
                return;
            }
            timerEndElapsed = 0L;
            String finishedName = timerLabel.isEmpty() ? "Hẹn giờ" : timerLabel;
            timerLabel = "";
            vibrateAlert();
            host.say("Hết giờ! " + finishedName + " đã xong.");
            host.refreshInfoViews();
        }
    };

    // Periodic tick for stopwatch/seconds/timer
    private final Runnable tickRunnable = new Runnable() {
        @Override public void run() {
            if (!enabled()) return;
            if (swRunning || timerEndElapsed > 0L || host.getPrefs().getBoolean("w_time_seconds", false)) {
                host.refreshInfoViews();
                handler.postDelayed(this, 1000L);
            }
        }
    };

    // Flashlight state
    private boolean torchOn = false;
    private String torchCameraId = null;
    private CameraManager.TorchCallback torchCallback;

    private LotteryDialog lotteryDialog;
    private NearbyDialog nearbyDialog;

    LauncherWidgets(Host host) {
        this.host = host;
        this.online = new OnlineWidgetClient(host.getUiContext(), host.getPrefs());
        this.wellness = new WellnessWidgets(host.getUiContext(), host.getPrefs(), new WellnessWidgets.Callback() {
            @Override public void say(String text) { host.say(text); }
            @Override public void refresh() { host.refreshInfoViews(); }
        });
        if (enabled()) activate();
    }

    private boolean enabled() { return ReaderAccess.enabled(host.getUiContext()); }

    private void activate() {
        if (stopReaderWatch != null) return;
        if (online.isClosed()) online = new OnlineWidgetClient(host.getUiContext(), host.getPrefs());
        initFlashlight();
        stopReaderWatch = ReaderAccess.watch(host.getUiContext(), () -> {
            suspend();
            host.refreshInfoViews();
        });
    }

    void onResume() {
        if (!enabled()) { suspend(); return; }
        activate();
        refreshOnlineIfPinned(false);
        scheduleTickIfNeeded();
        wellness.onResume(host.getAllPinnedWidgetKeys().contains(W_STEPS));
    }

    void onPause() {
        wellness.onPause();
    }

    void onDestroy() { suspend(); }

    private void suspend() {
        if (stopReaderWatch != null) { stopReaderWatch.run(); stopReaderWatch = null; }
        handler.removeCallbacksAndMessages(null);
        timerEndElapsed = 0;
        if (swRunning) { swAccumMs = currentStopwatchMs(); swRunning = false; }
        if (lotteryDialog != null) lotteryDialog.dismiss();
        if (nearbyDialog != null) nearbyDialog.dismiss();
        online.shutdown();
        wellness.onDestroy();
        try {
            if (torchCallback != null) {
                CameraManager cm = (CameraManager) host.getUiContext().getSystemService(Context.CAMERA_SERVICE);
                if (cm != null) cm.unregisterTorchCallback(torchCallback);
            }
        } catch (Throwable ignored) {}
        torchCallback = null;
    }

    private void scheduleTickIfNeeded() {
        handler.removeCallbacks(tickRunnable);
        if (swRunning || timerEndElapsed > 0L || host.getPrefs().getBoolean("w_time_seconds", false)) {
            handler.postDelayed(tickRunnable, 1000L);
        }
    }

    static boolean isWidgetKey(String key) {
        if (key == null || !key.startsWith("#")) return false;
        if (key.startsWith(W_NOTE_PREFIX) || key.startsWith(W_CONTACT_PREFIX)) return true;
        for (WidgetDef d : CATALOG) {
            if (d.key.equals(key)) return true;
        }
        return false;
    }

    String getTitle(String key) {
        if (key == null) return "Tiện ích";
        if (key.startsWith(W_NOTE_PREFIX)) {
            String title = host.getPrefs().getString("w_note_title_" + key, "");
            return title.isEmpty() ? "Ghi chú nhanh" : ("Ghi chú: " + title);
        }
        if (key.startsWith(W_CONTACT_PREFIX)) {
            String name = host.getPrefs().getString("w_contact_name_" + key, "");
            return name.isEmpty() ? "Gọi nhanh người thân" : ("Gọi nhanh " + name);
        }
        for (WidgetDef d : CATALOG) {
            if (d.key.equals(key)) return d.title;
        }
        return "Tiện ích";
    }

    // =========================================================================
    //  VĂN BẢN HIỂN THỊ & ĐỌC TRÊN MÀN HÌNH CHÍNH
    // =========================================================================

    String getDisplayText(String key) {
        if (!enabled()) {
            String label = key != null && key.startsWith(W_NOTE_PREFIX) ? "Ghi chú nhanh"
                    : key != null && key.startsWith(W_CONTACT_PREFIX) ? "Gọi nhanh người thân" : getTitle(key);
            return label + ". " + ReaderAccess.MESSAGE;
        }
        if (W_TIME.equals(key)) return timeText();
        if (W_BATTERY.equals(key)) return host.getBatteryText();
        if (W_STATUS.equals(key)) return host.getCombinedStatusText();
        if (W_LUNAR.equals(key)) return VietnameseLunar.summaryForToday();
        if (W_COUNTDOWN.equals(key)) return countdownText();
        if (W_ALARM.equals(key)) return nextAlarmText();
        if (W_STOPWATCH.equals(key)) return stopwatchText();
        if (W_TIMER.equals(key)) return timerText();
        if (W_WEATHER.equals(key)) return online.getWeatherSummary();
        if (W_RAIN.equals(key)) return online.getRainSummary();
        if (W_AQI.equals(key)) return online.getAqiSummary();
        if (W_FLASHLIGHT.equals(key)) return "Đèn pin: " + (torchOn ? "Đang bật" : "Đang tắt");
        if (W_RINGER.equals(key)) return ringerText();
        if (W_CALENDAR.equals(key)) return calendarSummaryText();
        if (W_NOTE_DEFAULT.equals(key) || (key != null && key.startsWith(W_NOTE_PREFIX))) return noteText(key);
        if (W_CHECKLIST.equals(key)) return checklistSummaryText();
        if (W_WATER.equals(key)) return waterSummaryText();
        if (key != null && key.startsWith(W_CONTACT_PREFIX)) return contactText(key);
        if (W_ADDRESS.equals(key)) return online.getAddressSummary();
        if (W_FX.equals(key)) return online.getFxSummary();
        if (W_GOLD.equals(key)) return online.getGoldSummary();
        if (W_ONTHISDAY.equals(key)) return online.getOnThisDaySummary();
        if (W_OUTAGE.equals(key)) return online.getOutageSummary();
        if (W_FUEL.equals(key)) return online.getFuelSummary();
        if (W_STOCKS.equals(key)) return online.getStocksSummary();
        if (W_NEARBY.equals(key)) return online.getNearbySummary();
        if (W_INTEREST.equals(key)) return online.getInterestSummary();
        if (W_HOROSCOPE.equals(key)) return online.getHoroscopeSummary();
        if (W_TV.equals(key)) return online.getTvSummary();
        if (W_NEWS_BRIEF.equals(key)) return online.getNewsBriefSummary();
        if (W_WIKI.equals(key)) return online.getWikiSummary();
        if (W_LOTTERY.equals(key)) return online.getLotterySummary();
        if (W_FOOTBALL.equals(key)) return online.getFootballSummary();
        if (W_RECENT_NOTIF.equals(key)) return wellness.getRecentNotifsSummary();
        if (W_STEPS.equals(key)) return wellness.getStepsSummary();
        if (W_BREATHE.equals(key)) return wellness.getBreatheSummary();
        if (W_ANNIVERSARY.equals(key)) return wellness.getAnniversarySummary();
        return getTitle(key);
    }

    // =========================================================================
    //  CHẠM ĐÚP (HÀNH ĐỘNG CHÍNH CỦA TỪNG TIỆN ÍCH)
    // =========================================================================

    void onWidgetClick(String key) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        if (W_TIME.equals(key)) {
            host.refreshInfoViews();
            host.say(timeText());
        } else if (W_BATTERY.equals(key) || W_STATUS.equals(key)) {
            host.refreshInfoViews();
            host.say(getDisplayText(key));
        } else if (W_LUNAR.equals(key)) {
            showLunarMenu();
        } else if (W_COUNTDOWN.equals(key)) {
            showCountdownMenu();
        } else if (W_ALARM.equals(key)) {
            openAlarmApp();
        } else if (W_STOPWATCH.equals(key)) {
            toggleStopwatch();
        } else if (W_TIMER.equals(key)) {
            showTimerPicker();
        } else if (W_WEATHER.equals(key)) {
            showScoped("Dự báo thời tiết 7 ngày", online::getWeatherDetail, cb -> online.refreshWeather(true, cb));
        } else if (W_RAIN.equals(key)) {
            showScoped("Cảnh báo mưa 6 giờ tới", online::getRainDetail, cb -> online.refreshWeather(true, cb));
        } else if (W_AQI.equals(key)) {
            host.say("Đang cập nhật chất lượng không khí...");
            online.refreshAqi(true, k -> {
                host.refreshInfoViews();
                host.say(online.getAqiSummary());
            });
        } else if (W_FLASHLIGHT.equals(key)) {
            toggleFlashlight();
        } else if (W_RINGER.equals(key)) {
            cycleRingerMode();
        } else if (W_CALENDAR.equals(key)) {
            showCalendarDetailDialog();
        } else if (W_NOTE_DEFAULT.equals(key) || (key != null && key.startsWith(W_NOTE_PREFIX))) {
            showEditNoteDialog(key);
        } else if (W_CHECKLIST.equals(key)) {
            showChecklistDialog();
        } else if (W_WATER.equals(key)) {
            incrementWaterOrMedMenu();
        } else if (key != null && key.startsWith(W_CONTACT_PREFIX)) {
            callContact(key);
        } else if (W_ADDRESS.equals(key)) {
            showAddressActionsDialog();
        } else if (W_FX.equals(key)) {
            online.refreshFx(false, k -> host.refreshInfoViews());
            showFxConverterDialog();
        } else if (W_GOLD.equals(key)) {
            online.refreshGold(true, k -> host.refreshInfoViews());
            showTextDialog("Giá vàng & Thị trường", online.getGoldDetail(), () -> {
                online.refreshGold(true, k -> {
                    host.refreshInfoViews();
                    host.say(online.getGoldSummary());
                });
            });
        } else if (W_ONTHISDAY.equals(key)) {
            online.refreshOnThisDay(false, k -> host.refreshInfoViews());
            showOnThisDayDialog();
        } else if (W_OUTAGE.equals(key)) {
            openOutage();
        } else if (W_FUEL.equals(key)) {
            openOnlineWidget("w_fuel_sum", "Giá xăng dầu hôm nay",
                    online::getFuelSummary, online::getFuelDetail, cb -> online.refreshFuel(true, cb));
        } else if (W_STOCKS.equals(key)) {
            openOnlineWidget("w_stocks_sum", "Chỉ số Chứng khoán",
                    online::getStocksSummary, online::getStocksDetail, cb -> online.refreshStocks(true, cb));
        } else if (W_NEARBY.equals(key)) {
            if (nearbyDialog != null) nearbyDialog.dismiss();
            nearbyDialog = new NearbyDialog(host, online);
            nearbyDialog.show();
        } else if (W_INTEREST.equals(key)) {
            openOnlineWidget("w_interest_sum", "Lãi suất tiết kiệm",
                    online::getInterestSummary, online::getInterestDetail, cb -> online.refreshInterest(true, cb));
        } else if (W_HOROSCOPE.equals(key)) {
            openOnlineWidget("w_horo_sum", "Tử vi 12 cung hôm nay",
                    online::getHoroscopeSummary, online::getHoroscopeDetail, cb -> online.refreshHoroscope(true, cb));
        } else if (W_TV.equals(key)) {
            openOnlineWidget("w_tv_sum", "Lịch phát sóng truyền hình",
                    online::getTvSummary, online::getTvDetail, cb -> online.refreshTv(true, cb));
        } else if (W_NEWS_BRIEF.equals(key)) {
            openOnlineWidget("w_news_sum", "Điểm tin nhanh trong ngày",
                    online::getNewsBriefSummary, online::getNewsBriefDetail, cb -> online.refreshNewsBrief(true, cb));
        } else if (W_WIKI.equals(key)) {
            showWikiSearchDialog();
        } else if (W_LOTTERY.equals(key)) {
            if (lotteryDialog == null) lotteryDialog = new LotteryDialog(host, online);
            lotteryDialog.show();
        } else if (W_FOOTBALL.equals(key)) {
            openOnlineWidget("w_fb_sum", "Lịch & Tỷ số Bóng đá",
                    online::getFootballSummary, online::getFootballDetail, cb -> online.refreshFootball(true, cb));
        } else if (W_RECENT_NOTIF.equals(key)) {
            wellness.showRecentNotifsDialog(host.getUiContext());
        } else if (W_STEPS.equals(key)) {
            wellness.showStepsDialog(host.getUiContext());
        } else if (W_BREATHE.equals(key)) {
            wellness.toggleBreathing();
        } else if (W_ANNIVERSARY.equals(key)) {
            wellness.showAnniversaryDialog(host.getUiContext());
        }
    }

    // =========================================================================
    //  THAO TÁC VUỐT LÊN / XUỐNG RIÊNG CHO TỪNG THẺ TIỆN ÍCH
    // =========================================================================

    List<Action> getWidgetActions(final String key) {
        if (!enabled()) return java.util.Collections.emptyList();
        List<Action> acts = new ArrayList<>();
        if (W_TIME.equals(key)) {
            acts.add(new Action("Cài đặt đọc giây và tuần", this::showTimeSettingsDialog));
        } else if (W_LUNAR.equals(key)) {
            acts.add(new Action("Xem lịch âm 7 ngày tới", this::showLunarWeekDialog));
            acts.add(new Action("Tra đổi ngày Dương sang Âm", () -> showLunarConvertDialog(true)));
            acts.add(new Action("Tra đổi ngày Âm sang Dương", () -> showLunarConvertDialog(false)));
        } else if (W_COUNTDOWN.equals(key)) {
            acts.add(new Action("Đặt sự kiện đếm ngược riêng", this::showCustomCountdownDialog));
            acts.add(new Action("Quay về đếm ngược Tết Nguyên Đán", () -> {
                host.getPrefs().edit().remove("w_cd_title").remove("w_cd_date").apply();
                host.refreshInfoViews();
                host.say(countdownText());
            }));
        } else if (W_STOPWATCH.equals(key)) {
            acts.add(new Action(swRunning ? "Tạm dừng bấm giờ" : "Bắt đầu bấm giờ", this::toggleStopwatch));
            acts.add(new Action("Ghi vòng (Lap)", this::recordStopwatchLap));
            acts.add(new Action("Đặt lại về 0", this::resetStopwatch));
            if (!swLaps.isEmpty()) {
                acts.add(new Action("Xem các vòng đã ghi (" + swLaps.size() + ")", this::showStopwatchLapsDialog));
            }
        } else if (W_TIMER.equals(key)) {
            acts.add(new Action("Chọn thời gian hẹn giờ", this::showTimerPicker));
            if (timerEndElapsed > 0L) {
                acts.add(new Action("Hủy hẹn giờ đang chạy", () -> {
                    timerEndElapsed = 0L;
                    timerLabel = "";
                    handler.removeCallbacks(timerDoneRunnable);
                    host.refreshInfoViews();
                    host.say("Đã hủy hẹn giờ");
                }));
            }
        } else if (W_WEATHER.equals(key) || W_RAIN.equals(key) || W_AQI.equals(key) || W_NEARBY.equals(key)) {
            acts.add(new Action("Làm mới dữ liệu ngay", () -> {
                host.say("Đang tải dữ liệu mới...");
                if (W_NEARBY.equals(key)) {
                    online.refreshNearby(true, k -> {
                        host.refreshInfoViews();
                        if (host.isWidgetOnCurrentPage(key)) host.say(online.getNearbySummary());
                    });
                    host.refreshInfoViews();
                } else if (W_AQI.equals(key)) {
                    online.refreshAqi(true, k -> { host.refreshInfoViews(); host.say(online.getAqiSummary()); });
                } else {
                    online.refreshWeather(true, k -> { host.refreshInfoViews(); host.say(getDisplayText(key)); });
                }
            }));
            acts.add(new Action("Chọn tỉnh/thành hoặc dùng GPS", () -> showCityPickerDialog(key)));
        } else if (W_NOTE_DEFAULT.equals(key) || (key != null && key.startsWith(W_NOTE_PREFIX))) {
            acts.add(new Action("Sửa ghi chú", () -> showEditNoteDialog(key)));
            acts.add(new Action("Thêm thẻ ghi chú mới", this::createNewNoteWidget));
        } else if (W_CHECKLIST.equals(key)) {
            acts.add(new Action("Thêm việc cần làm mới", this::showAddChecklistItemDialog));
            acts.add(new Action("Xóa các việc đã xong", this::clearDoneChecklistItems));
        } else if (W_WATER.equals(key)) {
            acts.add(new Action("Uống thêm 1 cốc nước", this::addWaterCup));
            acts.add(new Action("Đánh dấu uống thuốc (Sáng/Trưa/Tối)", this::showMedicineDialog));
            acts.add(new Action("Đặt mục tiêu số cốc nước", this::showWaterGoalDialog));
            acts.add(new Action("Đặt lại hôm nay về 0", this::resetWaterToday));
        } else if (key != null && key.startsWith(W_CONTACT_PREFIX)) {
            acts.add(new Action("Gọi điện ngay", () -> callContact(key)));
            acts.add(new Action("Nhắn tin SMS", () -> smsContact(key)));
            acts.add(new Action("Mở Zalo", () -> openZaloForContact(key)));
            acts.add(new Action("Sửa tên và số điện thoại", () -> showEditContactDialog(key, false)));
        } else if (W_ADDRESS.equals(key)) {
            acts.add(new Action("Cập nhật lại vị trí", () -> {
                host.say("Đang định vị...");
                online.refreshAddress(true, k -> { host.refreshInfoViews(); host.say(online.getAddressSummary()); });
            }));
            acts.add(new Action("Sao chép địa chỉ", this::copyAddressToClipboard));
        } else if (W_FX.equals(key)) {
            acts.add(new Action("Quy đổi số tiền", this::showFxConverterDialog));
            acts.add(new Action("Cập nhật tỷ giá mới", () -> {
                host.say("Đang cập nhật tỷ giá...");
                online.refreshFx(true, k -> { host.refreshInfoViews(); host.say(online.getFxSummary()); });
            }));
        } else if (W_GOLD.equals(key)) {
            acts.add(new Action("Cập nhật giá vàng mới", () -> {
                host.say("Đang cập nhật giá vàng...");
                online.refreshGold(true, k -> { host.refreshInfoViews(); host.say(online.getGoldSummary()); });
            }));
        } else if (W_ONTHISDAY.equals(key)) {
            acts.add(new Action("Xem danh sách sự kiện hôm nay", this::showOnThisDayDialog));
            acts.add(new Action("Tải lại từ Wikipedia", () -> {
                host.say("Đang tải lại...");
                online.refreshOnThisDay(true, k -> { host.refreshInfoViews(); host.say(online.getOnThisDaySummary()); });
            }));
        } else if (W_OUTAGE.equals(key)) {
            acts.add(new Action("Tính tiền điện 5 bậc EVN", () -> WellnessWidgets.showElectricityCalculator(host.getUiContext(), new WellnessWidgets.Callback() {
                @Override public void say(String t) { host.say(t); }
                @Override public void refresh() { host.refreshInfoViews(); }
            })));
            acts.add(new Action("Gọi tổng đài EVN 1558", () -> {
                Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:1558"));
                host.startActivitySafe(i, "Không mở được trình quay số");
            }));
            acts.add(new Action("Chọn tỉnh/thành theo dõi", this::showOutagePicker));
        } else if (W_STOCKS.equals(key)) {
            acts.add(new Action("Đổi mã cổ phiếu theo dõi", this::showStocksWatchDialog));
            acts.add(new Action("Làm mới ngay", () -> online.refreshStocks(true, k -> { host.refreshInfoViews(); host.say(online.getStocksSummary()); })));
        } else if (W_HOROSCOPE.equals(key)) {
            acts.add(new Action("Chọn cung hoàng đạo", this::showHoroscopePickerDialog));
        } else if (W_TV.equals(key)) {
            acts.add(new Action("Chọn kênh VTV", this::showTvChannelPickerDialog));
        } else if (W_NEWS_BRIEF.equals(key)) {
            acts.add(new Action("Chọn chuyên mục tin tức", this::showNewsCategoryPickerDialog));
        } else if (W_WIKI.equals(key)) {
            acts.add(new Action("Tra từ khóa mới trên Wikipedia", this::showWikiSearchDialog));
        } else if (W_LOTTERY.equals(key)) {
            acts.add(new Action("Chọn miền (Bắc / Trung / Nam)", this::showLotteryRegionPickerDialog));
        } else if (W_BREATHE.equals(key)) {
            acts.add(new Action("Bắt đầu / Dừng tập thở", wellness::toggleBreathing));
            acts.add(new Action("Đổi nhịp thở (4-7-8 / 4-4-4)", wellness::switchBreathePattern));
        } else if (W_STEPS.equals(key)) {
            acts.add(new Action("Cài đặt bước chân", () -> wellness.showStepsDialog(host.getUiContext())));
        } else if (W_ANNIVERSARY.equals(key)) {
            acts.add(new Action("Quản lý sinh nhật & kỷ niệm", () -> wellness.showAnniversaryDialog(host.getUiContext())));
        }
        return acts;
    }

    // =========================================================================
    //  GIAO DIỆN KHO TIỆN ÍCH (QUẢN LÝ TIỆN ÍCH MÀN HÌNH CHÍNH)
    // =========================================================================

    void showWidgetManager() {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        host.showActions("Quản lý tiện ích màn hình chính", () -> {
            List<Action> acts = new ArrayList<>();
            List<String> pinned = host.getAllPinnedWidgetKeys();
            acts.add(new Action("Tiện ích đang ghim trên màn hình (" + pinned.size() + ")", this::showPinnedWidgetsManager));
    
            Map<String, List<WidgetDef>> byCat = new LinkedHashMap<>();
            for (WidgetDef d : CATALOG) {
                byCat.computeIfAbsent(d.category, k -> new ArrayList<>()).add(d);
            }
            for (final Map.Entry<String, List<WidgetDef>> entry : byCat.entrySet()) {
                acts.add(new Action(entry.getKey() + " (" + entry.getValue().size() + ")",
                        () -> showCategoryWidgets(entry.getKey(), entry.getValue())));
            }
            acts.add(new Action("Tìm và ghim lệnh Meridian", host::showSearchPinCommand));
            return acts;
        });
    }

    private void showPinnedWidgetsManager() {
        if (host.getAllPinnedWidgetKeys().isEmpty()) {
            host.say("Chưa có tiện ích nào trên màn hình chính");
            return;
        }
        host.showActions("Tiện ích đang ghim", this::pinnedWidgetsActions);
    }

    private List<Action> pinnedWidgetsActions() {
        List<Action> acts = new ArrayList<>();
        for (final String key : host.getAllPinnedWidgetKeys()) {
            acts.add(new Action(getTitle(key) + " — chạm để tùy chọn hoặc bỏ",
                    () -> showPinnedWidgetActions(key)));
        }
        return acts;
    }

    private void showPinnedWidgetActions(String key) {
        host.showActions(getTitle(key), () -> {
            List<Action> actions = new ArrayList<>(getWidgetActions(key));
            actions.add(new Action("Bỏ khỏi màn hình chính", () -> {
                host.removeWidgetFromScreen(key);
                host.say("Đã bỏ " + getTitle(key));
            }, LauncherSettingsNavigation.Selection.RETURN));
            return actions;
        });
    }

    private void showCategoryWidgets(String category, List<WidgetDef> defs) {
        host.showActions(category, () -> {
            List<Action> acts = new ArrayList<>();
            for (final WidgetDef d : defs) {
                if (d.multiInstance) {
                    String tag = d.online ? " [Online]" : " [Offline]";
                    acts.add(new Action("Thêm: " + d.title + tag + " — " + d.desc, () -> {
                        if (W_NOTE_DEFAULT.equals(d.key)) {
                            createNewNoteWidget();
                        } else if (W_CONTACT_PREFIX.equals(d.key)) {
                            String newKey = W_CONTACT_PREFIX + System.currentTimeMillis();
                            showEditContactDialog(newKey, true);
                        }
                    }));
                } else {
                    final boolean onPage = host.isWidgetOnCurrentPage(d.key);
                    String status = onPage ? " (đã có trên trang)" : "";
                    String tag = d.online ? " [Online]" : " [Offline]";
                    acts.add(new Action(d.title + tag + status + " — " + d.desc, () -> {
                        if (onPage) {
                            host.removeWidgetFromScreen(d.key);
                            host.say("Đã bỏ " + d.title + " khỏi màn hình");
                        } else if (host.addWidgetToScreen(d.key, d.title)) {
                            host.say("Đã thêm " + d.title);
                            refreshSingleOnline(d.key, true);
                        }
                    }));
                }
            }
            return acts;
        });
    }

    void refreshOnlineIfPinned(boolean force) {
        if (!enabled()) return;
        List<String> pinned = host.getAllPinnedWidgetKeys();
        boolean needWeather = pinned.contains(W_WEATHER) || pinned.contains(W_RAIN);
        if (needWeather) online.refreshWeather(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_AQI)) online.refreshAqi(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_FX)) online.refreshFx(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_GOLD)) online.refreshGold(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_ONTHISDAY)) online.refreshOnThisDay(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_ADDRESS)) online.refreshAddress(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_OUTAGE)) online.refreshOutage(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_FUEL)) online.refreshFuel(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_STOCKS)) online.refreshStocks(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_NEARBY)) online.refreshNearby(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_INTEREST)) online.refreshInterest(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_HOROSCOPE)) online.refreshHoroscope(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_TV)) online.refreshTv(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_NEWS_BRIEF)) online.refreshNewsBrief(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_LOTTERY)) online.refreshLottery(force, k -> host.refreshInfoViews());
        if (pinned.contains(W_FOOTBALL)) online.refreshFootball(force, k -> host.refreshInfoViews());
    }

    private void refreshSingleOnline(String key, boolean force) {
        if (!enabled()) return;
        if (W_WEATHER.equals(key) || W_RAIN.equals(key)) online.refreshWeather(force, k -> host.refreshInfoViews());
        else if (W_AQI.equals(key)) online.refreshAqi(force, k -> host.refreshInfoViews());
        else if (W_FX.equals(key)) online.refreshFx(force, k -> host.refreshInfoViews());
        else if (W_GOLD.equals(key)) online.refreshGold(force, k -> host.refreshInfoViews());
        else if (W_ONTHISDAY.equals(key)) online.refreshOnThisDay(force, k -> host.refreshInfoViews());
        else if (W_ADDRESS.equals(key)) online.refreshAddress(force, k -> host.refreshInfoViews());
        else if (W_OUTAGE.equals(key)) online.refreshOutage(force, k -> host.refreshInfoViews());
        else if (W_FUEL.equals(key)) online.refreshFuel(force, k -> host.refreshInfoViews());
        else if (W_STOCKS.equals(key)) online.refreshStocks(force, k -> host.refreshInfoViews());
        else if (W_NEARBY.equals(key)) online.refreshNearby(force, k -> host.refreshInfoViews());
        else if (W_INTEREST.equals(key)) online.refreshInterest(force, k -> host.refreshInfoViews());
        else if (W_HOROSCOPE.equals(key)) online.refreshHoroscope(force, k -> host.refreshInfoViews());
        else if (W_TV.equals(key)) online.refreshTv(force, k -> host.refreshInfoViews());
        else if (W_NEWS_BRIEF.equals(key)) online.refreshNewsBrief(force, k -> host.refreshInfoViews());
        else if (W_LOTTERY.equals(key)) online.refreshLottery(force, k -> host.refreshInfoViews());
        else if (W_FOOTBALL.equals(key)) online.refreshFootball(force, k -> host.refreshInfoViews());
        else if (W_STEPS.equals(key)) wellness.startStepSensor();
    }

    // =========================================================================
    //  1. GIỜ VÀ NGÀY DƯƠNG (NÂNG CẤP ĐỌC GIÂY & TUẦN)
    // =========================================================================

    private String timeText() {
        Calendar c = Calendar.getInstance();
        boolean showSec = host.getPrefs().getBoolean("w_time_seconds", false);
        boolean showWeek = host.getPrefs().getBoolean("w_time_week", false);
        String pattern = showSec ? "HH:mm:ss, EEEE 'ngày' d 'tháng' M 'năm' yyyy"
                : "HH:mm, EEEE 'ngày' d 'tháng' M 'năm' yyyy";
        String base = new SimpleDateFormat(pattern, new Locale("vi", "VN")).format(c.getTime());
        if (showWeek) {
            base += ", tuần thứ " + c.get(Calendar.WEEK_OF_YEAR);
        }
        return base;
    }

    private void showTimeSettingsDialog() {
        host.showActions("Cài đặt Giờ và ngày dương", () -> {
            final boolean sec = host.getPrefs().getBoolean("w_time_seconds", false);
            final boolean wk = host.getPrefs().getBoolean("w_time_week", false);
            List<Action> acts = new ArrayList<>();
            acts.add(new Action("Đọc cả giây: " + (sec ? "Bật" : "Tắt"), () -> {
                host.getPrefs().edit().putBoolean("w_time_seconds", !sec).apply();
                scheduleTickIfNeeded();
                host.refreshInfoViews();
                host.say(sec ? "Đã tắt đọc giây" : "Đã bật đọc giây");
            }));
            acts.add(new Action("Đọc tuần thứ mấy trong năm: " + (wk ? "Bật" : "Tắt"), () -> {
                host.getPrefs().edit().putBoolean("w_time_week", !wk).apply();
                host.refreshInfoViews();
                host.say(wk ? "Đã tắt đọc số tuần" : "Đã bật đọc số tuần");
            }));
            return acts;
        });
    }

    // =========================================================================
    //  2. LỊCH ÂM – DƯƠNG VIỆT NAM
    // =========================================================================

    private void showLunarMenu() {
        host.showActions("Lịch Âm – Dương Việt Nam", () -> {
            List<Action> acts = new ArrayList<>();
            acts.add(new Action("Đọc chi tiết hôm nay", () -> host.say(VietnameseLunar.summaryForToday())));
            acts.add(new Action("Xem lịch âm 7 ngày tới", this::showLunarWeekDialog));
            acts.add(new Action("Đổi ngày Dương sang Âm", () -> showLunarConvertDialog(true)));
            acts.add(new Action("Đổi ngày Âm sang Dương", () -> showLunarConvertDialog(false)));
            return acts;
        });
    }

    private void showLunarWeekDialog() {
        Calendar c = Calendar.getInstance();
        SimpleDateFormat df = new SimpleDateFormat("EEEE dd/MM", new Locale("vi", "VN"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            int d = c.get(Calendar.DAY_OF_MONTH);
            int m = c.get(Calendar.MONTH) + 1;
            int y = c.get(Calendar.YEAR);
            VietnameseLunar.LunarDate l = VietnameseLunar.toLunar(d, m, y);
            String hol = VietnameseLunar.holidayName(d, m, l);
            sb.append("• ").append(df.format(c.getTime()))
                    .append(" → Âm ").append(l.day).append("/").append(l.month)
                    .append(l.leap ? " nhuận" : "")
                    .append(" (ngày ").append(VietnameseLunar.canChiDay(l.jd)).append(")");
            if (!hol.isEmpty()) sb.append(" — ").append(hol);
            sb.append("\n");
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        showTextDialog("Lịch âm 7 ngày tới", sb.toString().trim(), null);
    }

    /**
     * Parses a Vietnamese date entered either as 8 digits (ddMMyyyy, e.g. 20011999)
     * or separated by /, -, ., or space (e.g. 20/01/1999).
     */
    private static int[] parseDateInput(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        String digitsOnly = trimmed.replaceAll("\\s+", "");
        int d;
        int m;
        int y;
        try {
            if (digitsOnly.matches("\\d{8}")) {
                d = Integer.parseInt(digitsOnly.substring(0, 2));
                m = Integer.parseInt(digitsOnly.substring(2, 4));
                y = Integer.parseInt(digitsOnly.substring(4, 8));
            } else {
                String[] p = trimmed.split("[/\\-.\\s]+");
                if (p.length != 3) return null;
                d = Integer.parseInt(p[0].trim());
                m = Integer.parseInt(p[1].trim());
                y = Integer.parseInt(p[2].trim());
            }
        } catch (NumberFormatException e) {
            return null;
        }
        if (d < 1 || d > 31 || m < 1 || m > 12 || y < 1800 || y > 2200) return null;
        return new int[]{d, m, y};
    }

    private void showLunarConvertDialog(final boolean solarToLunar) {
        final EditText input = new EditText(host.getUiContext());
        input.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        input.setHint("Nhập 8 số (vd: 20011999) hoặc 20/01/1999");
        new WidgetDialog(host.getUiContext())
                .setTitle(solarToLunar ? "Đổi ngày Dương sang Âm" : "Đổi ngày Âm sang Dương")
                .setView(input)
                .setPositiveButton("Tra cứu", (dlg, which) -> {
                    int[] parsed = parseDateInput(input.getText().toString());
                    if (parsed == null) {
                        host.say("Hãy nhập 8 chữ số ngày tháng năm, ví dụ 20011999 hoặc 20/01/1999");
                        return;
                    }
                    int d = parsed[0];
                    int m = parsed[1];
                    int y = parsed[2];
                    try {
                        if (solarToLunar) {
                            String res = "Dương " + d + "/" + m + "/" + y + " là " + VietnameseLunar.summaryForDate(d, m, y);
                            showTextDialog("Kết quả đổi lịch", res, null);
                            host.say(res);
                        } else {
                            int[] sol = VietnameseLunar.toSolar(d, m, y, false);
                            if (sol == null) {
                                host.say("Ngày âm không hợp lệ");
                            } else {
                                String res = "Âm " + d + "/" + m + "/" + y + " là Dương lịch ngày "
                                        + sol[0] + "/" + sol[1] + "/" + sol[2];
                                showTextDialog("Kết quả đổi lịch", res, null);
                                host.say(res);
                            }
                        }
                    } catch (Exception e) {
                        host.say("Không đọc được ngày vừa nhập");
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    // =========================================================================
    //  3. ĐẾM NGƯỢC SỰ KIỆN & TẾT NGUYÊN ĐÁN
    // =========================================================================

    private String countdownText() {
        String customTitle = host.getPrefs().getString("w_cd_title", "");
        String customDate = host.getPrefs().getString("w_cd_date", "");
        if (!customTitle.isEmpty() && !customDate.isEmpty()) {
            String[] p = customDate.split("/");
            if (p.length == 3) {
                try {
                    int d = Integer.parseInt(p[0]);
                    int m = Integer.parseInt(p[1]);
                    int y = Integer.parseInt(p[2]);
                    Calendar now = Calendar.getInstance();
                    int todayJd = VietnameseLunar.jdFromDate(
                            now.get(Calendar.DAY_OF_MONTH), now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR));
                    int diff = VietnameseLunar.jdFromDate(d, m, y) - todayJd;
                    if (diff > 0) return "Còn " + diff + " ngày nữa đến " + customTitle + " (" + customDate + ")";
                    if (diff == 0) return "Hôm nay là " + customTitle + "!";
                    return customTitle + " đã qua " + (-diff) + " ngày";
                } catch (Exception ignored) {}
            }
        }
        int[] tet = VietnameseLunar.nextTetCountdown();
        if (tet[0] == 0) return "Chúc mừng năm mới " + VietnameseLunar.canChiYear(tet[1]) + "!";
        return "Còn " + tet[0] + " ngày đến Tết Nguyên Đán " + VietnameseLunar.canChiYear(tet[1]);
    }

    private void showCountdownMenu() {
        host.showActions("Đếm ngược sự kiện", () -> {
            List<Action> acts = new ArrayList<>();
            acts.add(new Action("Đọc lại: " + countdownText(), () -> host.say(countdownText())));
            acts.add(new Action("Đặt sự kiện đếm ngược riêng", this::showCustomCountdownDialog));
            acts.add(new Action("Đếm ngược Tết Nguyên Đán", () -> {
                host.getPrefs().edit().remove("w_cd_title").remove("w_cd_date").apply();
                host.refreshInfoViews();
                host.say(countdownText());
            }));
            return acts;
        });
    }

    private void showCustomCountdownDialog() {
        LinearLayout box = new LinearLayout(host.getUiContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(32, 16, 32, 16);
        final EditText etTitle = new EditText(host.getUiContext());
        etTitle.setHint("Tên sự kiện (ví dụ: Sinh nhật, Kỳ thi)");
        etTitle.setText(host.getPrefs().getString("w_cd_title", ""));
        final EditText etDate = new EditText(host.getUiContext());
        etDate.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        etDate.setHint("Nhập 8 số (vd: 20102026) hoặc 20/10/2026");
        etDate.setText(host.getPrefs().getString("w_cd_date", ""));
        box.addView(etTitle);
        box.addView(etDate);
        new WidgetDialog(host.getUiContext())
                .setTitle("Đặt sự kiện đếm ngược")
                .setView(box)
                .setPositiveButton("Lưu", (d, w) -> {
                    String t = etTitle.getText().toString().trim();
                    int[] parsed = parseDateInput(etDate.getText().toString());
                    if (t.isEmpty() || parsed == null) {
                        host.say("Hãy nhập đủ tên và ngày 8 chữ số (vd 20102026) hoặc ngày/tháng/năm");
                        return;
                    }
                    String normalized = String.format(Locale.US, "%02d/%02d/%04d", parsed[0], parsed[1], parsed[2]);
                    host.getPrefs().edit().putString("w_cd_title", t).putString("w_cd_date", normalized).apply();
                    host.refreshInfoViews();
                    host.say(countdownText());
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // =========================================================================
    //  4. BÁO THỨC SẮP TỚI
    // =========================================================================

    private String nextAlarmText() {
        try {
            AlarmManager am = (AlarmManager) host.getUiContext().getSystemService(Context.ALARM_SERVICE);
            if (am == null) return "Báo thức: không có";
            AlarmManager.AlarmClockInfo info = am.getNextAlarmClock();
            if (info == null) return "Báo thức: chưa đặt báo thức nào";
            long t = info.getTriggerTime();
            long diffMin = Math.max(0, (t - System.currentTimeMillis()) / 60_000L);
            String hm = new SimpleDateFormat("HH:mm EEEE dd/MM", new Locale("vi", "VN")).format(new Date(t));
            long h = diffMin / 60;
            long m = diffMin % 60;
            String rem = h > 0 ? (h + " giờ " + m + " phút") : (m + " phút");
            return "Báo thức sắp tới: " + hm + " (còn " + rem + ")";
        } catch (Throwable e) {
            return "Báo thức: không đọc được";
        }
    }

    private void openAlarmApp() {
        Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        host.startActivitySafe(i, "Không mở được ứng dụng Đồng hồ");
    }

    // =========================================================================
    //  5. ĐỒNG HỒ BẤM GIỜ (STOPWATCH)
    // =========================================================================

    private long currentStopwatchMs() {
        return swAccumMs + (swRunning ? (SystemClock.elapsedRealtime() - swStartElapsed) : 0L);
    }

    private String stopwatchText() {
        long ms = currentStopwatchMs();
        if (!swRunning && ms == 0L) return "Bấm giờ: 00:00 (chạm đúp để bắt đầu)";
        return "Bấm giờ: " + formatDuration(ms) + (swRunning ? ", đang chạy" : ", tạm dừng");
    }

    private void toggleStopwatch() {
        if (swRunning) {
            swAccumMs += SystemClock.elapsedRealtime() - swStartElapsed;
            swRunning = false;
            host.say("Đã tạm dừng bấm giờ ở " + formatDuration(swAccumMs));
        } else {
            swStartElapsed = SystemClock.elapsedRealtime();
            swRunning = true;
            scheduleTickIfNeeded();
            host.say("Bắt đầu bấm giờ");
        }
        host.refreshInfoViews();
    }

    private void recordStopwatchLap() {
        long ms = currentStopwatchMs();
        String lap = "Vòng " + (swLaps.size() + 1) + ": " + formatDuration(ms);
        swLaps.add(lap);
        host.say("Đã ghi " + lap);
    }

    private void resetStopwatch() {
        swRunning = false;
        swAccumMs = 0L;
        swLaps.clear();
        host.refreshInfoViews();
        host.say("Đã đặt lại bấm giờ về 0");
    }

    private void showStopwatchLapsDialog() {
        StringBuilder sb = new StringBuilder();
        for (String l : swLaps) sb.append("• ").append(l).append("\n");
        showTextDialog("Các vòng đã ghi", sb.toString().trim(), null);
    }

    // =========================================================================
    //  6. HẸN GIỜ ĐẾM NGƯỢC NHANH (TIMER)
    // =========================================================================

    private String timerText() {
        if (timerEndElapsed <= 0L) return "Hẹn giờ nhanh: chưa chạy (chạm đúp để đặt)";
        long rem = Math.max(0L, timerEndElapsed - SystemClock.elapsedRealtime());
        return "Hẹn giờ (" + timerLabel + "): còn " + formatDuration(rem);
    }

    private void showTimerPicker() {
        host.showActions("Hẹn giờ đếm ngược nhanh", () -> {
            List<Action> acts = new ArrayList<>();
            int[] mins = {1, 3, 5, 10, 15, 30, 45, 60};
            for (final int m : mins) {
                acts.add(new Action(m + " phút", () -> startTimerMinutes(m),
                        LauncherSettingsNavigation.Selection.RETURN));
            }
            acts.add(new Action("Nhập số phút tùy chỉnh", () -> {
                final EditText et = new EditText(host.getUiContext());
                et.setInputType(InputType.TYPE_CLASS_NUMBER);
                et.setHint("Nhập số phút");
                new WidgetDialog(host.getUiContext())
                        .setTitle("Hẹn giờ tùy chỉnh")
                        .setView(et)
                        .setPositiveButton("Bắt đầu", (d, w) -> {
                            try {
                                int m = Integer.parseInt(et.getText().toString().trim());
                                if (m > 0) startTimerMinutes(m);
                            } catch (Exception ignored) {}
                        })
                        .setNegativeButton("Hủy", null)
                        .show();
            }));
            if (timerEndElapsed > 0L) {
                acts.add(new Action("Hủy hẹn giờ đang chạy", () -> {
                    timerEndElapsed = 0L;
                    timerLabel = "";
                    handler.removeCallbacks(timerDoneRunnable);
                    host.refreshInfoViews();
                    host.say("Đã hủy hẹn giờ");
                }));
            }
            return acts;
        });
    }

    private void startTimerMinutes(int minutes) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        timerLabel = minutes + " phút";
        timerEndElapsed = SystemClock.elapsedRealtime() + minutes * 60_000L;
        handler.removeCallbacks(timerDoneRunnable);
        handler.postDelayed(timerDoneRunnable, 1000L);
        scheduleTickIfNeeded();
        host.refreshInfoViews();
        host.say("Đã bắt đầu hẹn giờ " + minutes + " phút");
    }

    // =========================================================================
    //  7-9. THỜI TIẾT / MƯA / AQI — CHỌN THÀNH PHỐ HOẶC GPS
    // =========================================================================

    private void openOutage() {
        host.say("Đang kiểm tra lịch cắt điện...");
        online.refreshOutage(true,k -> {
            host.refreshInfoViews();
            new WidgetDialog(host.getUiContext())
                    .setTitle(online.outageTitle())
                    .setMessage(online.getOutageDetail())
                    .setPositiveButton("Đóng",null)
                    .setNegativeButton("Chọn tỉnh/thành", (d,w) -> showOutagePicker())
                    .setNeutralButton("Làm mới",(d,w) -> openOutage()).show();
        });
    }

    private Action outageChoice(String mode,String label) {
        boolean current = mode.equals(online.outageMode());
        return new Action(label+(current ? " (đang chọn)" : ""),() -> {
            online.selectOutage(mode);
            online.refreshOutage(true,k -> {
                host.refreshInfoViews();
                host.say(online.getOutageSummary());
            });
            host.refreshInfoViews();
            host.say("Đã chọn "+label+". Đang tải lịch cắt điện.");
        },LauncherSettingsNavigation.Selection.RETURN);
    }

    private void showOutagePicker() {
        List<Action> modes = new ArrayList<>(), provinces = new ArrayList<>();
        modes.add(outageChoice(OnlineWidgetClient.OUTAGE_FOLLOW,"Theo địa điểm thời tiết"));
        modes.add(outageChoice(OnlineWidgetClient.OUTAGE_GPS,"Tự động theo GPS"));
        for (String[] c : OnlineWidgetClient.VN_CITIES) provinces.add(outageChoice(OutageProvince.resolve(c[0]),c[0]));
        new ProvincePicker(host.getUiContext(),"Chọn nơi xem lịch cắt điện",
                "Lịch toàn tỉnh/thành theo thông báo đã đăng. Không có thông báo không có nghĩa là chắc chắn có điện.",
                modes,provinces,java.util.Collections.emptyList(),this::searchOutage);
    }

    private void searchOutage(String initial) {
        EditText input = new EditText(host.getUiContext());
        input.setHint("Tên tỉnh/thành hoặc địa danh");
        input.setText(initial);
        new WidgetDialog(host.getUiContext()).setTitle("Tìm nơi xem lịch cắt điện")
                .setView(input).setNegativeButton("Hủy",null)
                .setPositiveButton("Tìm",(d,w) -> {
                    String query = input.getText().toString().trim();
                    if (query.isEmpty()) return;
                    String slug = OutageProvince.resolve(query);
                    if (slug != null) {
                        host.showActions("Lịch theo tỉnh/thành",java.util.Collections.singletonList(
                                outageChoice(slug,OutageProvince.NAMES.get(slug))));
                        return;
                    }
                    host.say("Đang tìm địa điểm...");
                    online.searchCity(query,results -> {
                        List<Action> options = new ArrayList<>();
                        for (String[] row : results) {
                            String province = OutageProvince.resolve(row[0]);
                            if (province != null) options.add(outageChoice(province,
                                    row[0]+". Lịch toàn tỉnh/thành: "+OutageProvince.NAMES.get(province)));
                        }
                        if (options.isEmpty()) host.say("Không tìm được tỉnh/thành phù hợp. Hãy chọn từ danh sách.");
                        else host.showActions("Lịch theo tỉnh/thành",options);
                    });
                }).show();
    }

    private void showCityPickerDialog(String key) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        List<Action> modes = new ArrayList<>(), provinces = new ArrayList<>(), extras = new ArrayList<>();
        modes.add(new Action("Tự động theo GPS" + (online.isUseGps() ? " (đang chọn)" : ""), () -> {
            online.setCity(null, 0, 0, true);
            host.say("Đã chọn định vị tự động theo GPS");
            cityChanged(key);
        }));
        for (String[] c : OnlineWidgetClient.VN_CITIES) {
            String point = c[3].isEmpty() ? c[0] : c[3]+", "+c[0];
            String label = c[3].isEmpty() ? c[0] : c[0]+", điểm "+c[3];
            provinces.add(pointChoice(key,label,point,Double.parseDouble(c[1]),Double.parseDouble(c[2])));
        }
        // The two other old presets are still selectable at their original coordinates.
        extras.add(pointChoice(key,"Địa danh: Vũng Tàu, Hồ Chí Minh","Vũng Tàu, Hồ Chí Minh",10.3460,107.0843));
        extras.add(pointChoice(key,"Địa danh: Nam Định, Ninh Bình","Nam Định, Ninh Bình",20.4388,106.1621));
        String note = W_NEARBY.equals(key) ? "Chỉ tìm quanh điểm đã chọn. Bản đồ có thể thiếu địa điểm hoặc trạm."
                : W_AQI.equals(key) ? "AQI ước tính tại điểm đã chọn, không phải số đo của từng trạm."
                : W_RAIN.equals(key) ? "Dự báo mưa tại một điểm, không phải toàn tỉnh/thành."
                : "Dự báo tại một điểm, không phải toàn tỉnh/thành.";
        String current = online.isUseGps() ? "GPS" : online.getSelectedCityName();
        if (!current.isEmpty()) note = "Đang chọn: "+current+". "+note;
        new ProvincePicker(host.getUiContext(),getTitle(key),note+" Dùng chung cho thời tiết, mưa, AQI và quanh đây.",
                modes,provinces,extras,query -> showSearchCityDialog(key,query));
    }

    private Action pointChoice(String key, String label, String name, double lat, double lon) {
        WidgetLocation current = WidgetLocation.selected(host.getPrefs(),false);
        boolean selected = !online.isUseGps() && current != null && current.lat == lat && current.lon == lon;
        return new Action(label+(selected ? " (đang chọn)" : ""), () -> {
            online.setCity(name,lat,lon,false);
            host.say("Đã chọn "+name);
            cityChanged(key);
        });
    }

    private void cityChanged(String key) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        host.refreshInfoViews();
        online.refreshWeather(true, k -> {
            host.refreshInfoViews();
            if (W_WEATHER.equals(key) || W_RAIN.equals(key)) host.say(getDisplayText(key));
        });
        online.refreshAqi(true, k -> {
            host.refreshInfoViews();
            if (W_AQI.equals(key)) host.say(online.getAqiSummary());
        });
        List<String> pinned = host.getAllPinnedWidgetKeys();
        if (W_NEARBY.equals(key) || pinned.contains(W_NEARBY)) online.refreshNearby(true, k -> {
            host.refreshInfoViews();
            if (W_NEARBY.equals(key)) host.say(online.getNearbySummary());
        });
        if (pinned.contains(W_OUTAGE) && OnlineWidgetClient.OUTAGE_FOLLOW.equals(online.outageMode())) {
            online.refreshOutage(false, k -> host.refreshInfoViews());
        }
    }

    private void showSearchCityDialog(String key,String initial) {
        final EditText et = new EditText(host.getUiContext());
        et.setHint("Nhập tên thành phố (ví dụ: Biên Hòa, Bắc Ninh)");
        et.setText(initial);
        new WidgetDialog(host.getUiContext())
                .setTitle("Tìm địa điểm")
                .setView(et)
                .setPositiveButton("Tìm", (d, w) -> {
                    String q = et.getText().toString().trim();
                    if (q.isEmpty()) return;
                    host.say("Đang tìm " + q + "...");
                    online.searchCity(q, results -> {
                        if (results.isEmpty()) {
                            host.say("Chưa có kết quả cho " + q + ". Kiểm tra tên hoặc kết nối mạng.");
                            return;
                        }
                        List<Action> found = new ArrayList<>();
                        for (final String[] r : results) {
                            found.add(new Action(r[0], () -> {
                                online.setCity(r[0], Double.parseDouble(r[1]), Double.parseDouble(r[2]), false);
                                host.say("Đã chọn " + r[0]);
                                cityChanged(key);
                            }));
                        }
                        host.showActions("Kết quả tìm kiếm", found);
                    });
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // =========================================================================
    //  10. ĐÈN PIN BẬT / TẮT NHANH
    // =========================================================================

    private void initFlashlight() {
        try {
            CameraManager cm = (CameraManager) host.getUiContext().getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Boolean flash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(flash) && (facing == null || facing == CameraCharacteristics.LENS_FACING_BACK)) {
                    torchCameraId = id;
                    break;
                }
            }
            torchCallback = new CameraManager.TorchCallback() {
                @Override public void onTorchModeChanged(String cameraId, boolean enabled) {
                    if (cameraId.equals(torchCameraId)) {
                        torchOn = enabled;
                        host.refreshInfoViews();
                    }
                }
            };
            cm.registerTorchCallback(torchCallback, handler);
        } catch (Throwable ignored) {}
    }

    private void toggleFlashlight() {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        try {
            CameraManager cm = (CameraManager) host.getUiContext().getSystemService(Context.CAMERA_SERVICE);
            if (cm == null || torchCameraId == null) {
                host.say("Máy không hỗ trợ bật đèn pin");
                return;
            }
            boolean next = !torchOn;
            cm.setTorchMode(torchCameraId, next);
            torchOn = next;
            host.refreshInfoViews();
            host.say(next ? "Đã bật đèn pin" : "Đã tắt đèn pin");
        } catch (Throwable e) {
            host.say("Không thể điều khiển đèn pin lúc này");
        }
    }

    // =========================================================================
    //  11. CHẾ ĐỘ CHUÔNG & KHÔNG LÀM PHIỀN
    // =========================================================================

    private String ringerText() {
        try {
            AudioManager am = (AudioManager) host.getUiContext().getSystemService(Context.AUDIO_SERVICE);
            NotificationManager nm = (NotificationManager) host.getUiContext().getSystemService(Context.NOTIFICATION_SERVICE);
            String dnd = "";
            if (nm != null && nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) {
                dnd = ", Không làm phiền đang bật";
            }
            if (am == null) return "Chế độ chuông" + dnd;
            int mode = am.getRingerMode();
            String mStr = mode == AudioManager.RINGER_MODE_SILENT ? "Im lặng"
                    : mode == AudioManager.RINGER_MODE_VIBRATE ? "Rung" : "Chuông";
            return "Chế độ chuông: " + mStr + dnd;
        } catch (Throwable e) {
            return "Chế độ chuông";
        }
    }

    private void cycleRingerMode() {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        try {
            AudioManager am = (AudioManager) host.getUiContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int cur = am.getRingerMode();
            int next = (cur == AudioManager.RINGER_MODE_NORMAL) ? AudioManager.RINGER_MODE_VIBRATE
                    : (cur == AudioManager.RINGER_MODE_VIBRATE) ? AudioManager.RINGER_MODE_SILENT
                    : AudioManager.RINGER_MODE_NORMAL;
            am.setRingerMode(next);
            host.refreshInfoViews();
            host.say(ringerText());
        } catch (SecurityException e) {
            host.say("Cần quyền Không làm phiền để chuyển sang chế độ Im lặng");
            host.startActivitySafe(new Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Không mở được cài đặt Không làm phiền");
        } catch (Throwable e) {
            host.say("Không đổi được chế độ chuông");
        }
    }

    // =========================================================================
    //  12. LỊCH HẸN HÔM NAY (READ_CALENDAR)
    // =========================================================================

    private List<String> queryCalendarEvents(int daysAhead) {
        List<String> out = new ArrayList<>();
        if (host.getUiContext().checkSelfPermission(Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        Calendar start = Calendar.getInstance();
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        Calendar end = (Calendar) start.clone();
        end.add(Calendar.DAY_OF_MONTH, daysAhead);
        Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(builder, start.getTimeInMillis());
        ContentUris.appendId(builder, end.getTimeInMillis());
        String[] proj = {CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY};
        SimpleDateFormat tf = new SimpleDateFormat("HH:mm dd/MM", new Locale("vi", "VN"));
        try (Cursor c = host.getUiContext().getContentResolver().query(
                builder.build(), proj, null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    String title = c.getString(0);
                    long begin = c.getLong(1);
                    boolean allDay = c.getInt(2) != 0;
                    if (title == null || title.trim().isEmpty()) continue;
                    String when = allDay ? "Cả ngày" : tf.format(new Date(begin));
                    out.add(when + ": " + title.trim());
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private String calendarSummaryText() {
        List<String> today = queryCalendarEvents(1);
        if (today == null) return "Lịch hẹn hôm nay: chưa có quyền đọc Lịch";
        if (today.isEmpty()) return "Lịch hẹn hôm nay: không có sự kiện nào";
        return "Lịch hôm nay: " + today.size() + " sự kiện, gần nhất " + today.get(0);
    }

    private void showCalendarDetailDialog() {
        List<String> twoDays = queryCalendarEvents(2);
        if (twoDays == null) {
            host.say("Ứng dụng chưa được cấp quyền đọc Lịch");
            return;
        }
        if (twoDays.isEmpty()) {
            host.say("Hôm nay và ngày mai không có lịch hẹn nào");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String e : twoDays) sb.append("• ").append(e).append("\n");
        showTextDialog("Lịch hẹn hôm nay và ngày mai", sb.toString().trim(), null);
    }

    // =========================================================================
    //  13. GHI CHÚ NHANH (HỖ TRỢ NHIỀU THẺ)
    // =========================================================================

    private String noteText(String key) {
        String title = host.getPrefs().getString("w_note_title_" + key, "");
        String body = host.getPrefs().getString("w_note_body_" + key, "");
        if (title.isEmpty() && body.isEmpty()) return "Ghi chú nhanh: trống (chạm đúp để viết)";
        if (title.isEmpty()) return "Ghi chú: " + body;
        if (body.isEmpty()) return "Ghi chú " + title;
        return "Ghi chú " + title + ": " + body;
    }

    private void createNewNoteWidget() {
        String key = W_NOTE_PREFIX + System.currentTimeMillis();
        if (host.addWidgetToScreen(key, "Ghi chú nhanh")) {
            showEditNoteDialog(key);
        }
    }

    private void showEditNoteDialog(final String key) {
        LinearLayout box = new LinearLayout(host.getUiContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(32, 16, 32, 16);
        final EditText etTitle = new EditText(host.getUiContext());
        etTitle.setHint("Tiêu đề ngắn (không bắt buộc)");
        etTitle.setText(host.getPrefs().getString("w_note_title_" + key, ""));
        final EditText etBody = new EditText(host.getUiContext());
        etBody.setHint("Nội dung ghi chú");
        etBody.setText(host.getPrefs().getString("w_note_body_" + key, ""));
        box.addView(etTitle);
        box.addView(etBody);
        new WidgetDialog(host.getUiContext())
                .setTitle("Ghi chú nhanh")
                .setView(box)
                .setPositiveButton("Lưu", (d, w) -> {
                    host.getPrefs().edit()
                            .putString("w_note_title_" + key, etTitle.getText().toString().trim())
                            .putString("w_note_body_" + key, etBody.getText().toString().trim())
                            .apply();
                    host.refreshInfoViews();
                    host.say("Đã lưu ghi chú");
                })
                .setNeutralButton("Xóa nội dung", (d, w) -> {
                    host.getPrefs().edit()
                            .remove("w_note_title_" + key)
                            .remove("w_note_body_" + key)
                            .apply();
                    host.refreshInfoViews();
                    host.say("Đã xóa nội dung ghi chú");
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    // =========================================================================
    //  14. DANH SÁCH VIỆC CẦN LÀM (CHECKLIST)
    // =========================================================================

    private List<String> loadChecklist() {
        List<String> list = new ArrayList<>();
        String raw = host.getPrefs().getString("w_checklist_items", "");
        if (!raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                if (!line.trim().isEmpty()) list.add(line);
            }
        }
        return list;
    }

    private void saveChecklist(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(items.get(i));
        }
        host.getPrefs().edit().putString("w_checklist_items", sb.toString()).apply();
        host.refreshInfoViews();
    }

    private String checklistSummaryText() {
        List<String> items = loadChecklist();
        if (items.isEmpty()) return "Việc cần làm: chưa có (chạm đúp để thêm)";
        int undone = 0;
        String firstUndone = "";
        for (String it : items) {
            if (!it.startsWith("[x] ")) {
                undone++;
                if (firstUndone.isEmpty()) firstUndone = it.replaceFirst("^\\[ \\] ", "");
            }
        }
        if (undone == 0) return "Việc cần làm: đã hoàn thành cả " + items.size() + " việc!";
        return "Việc cần làm: còn " + undone + " trên " + items.size() + " việc (" + firstUndone + ")";
    }

    private void showChecklistDialog() {
        host.showActions("Danh sách việc cần làm", () -> {
            final List<String> items = loadChecklist();
            List<Action> acts = new ArrayList<>();
            acts.add(new Action("+ Thêm việc mới", this::showAddChecklistItemDialog));
            for (int i = 0; i < items.size(); i++) {
                final int idx = i;
                String raw = items.get(i);
                final boolean done = raw.startsWith("[x] ");
                final String text = raw.replaceFirst("^\\[[ x]\\] ", "");
                acts.add(new Action((done ? "Đã xong: " : "Chưa xong: ") + text, () -> {
                    items.set(idx, (done ? "[ ] " : "[x] ") + text);
                    saveChecklist(items);
                    host.say((done ? "Đã bỏ đánh dấu " : "Đã hoàn thành ") + text);
                    if (!host.isSettingsMenuActive()) showChecklistDialog();
                }));
            }
            if (!items.isEmpty()) {
                acts.add(new Action("Xóa các việc đã hoàn thành", this::clearDoneChecklistItems));
            }
            return acts;
        });
    }

    private void showAddChecklistItemDialog() {
        final EditText et = new EditText(host.getUiContext());
        et.setHint("Nhập việc cần làm");
        new WidgetDialog(host.getUiContext())
                .setTitle("Thêm việc cần làm")
                .setView(et)
                .setPositiveButton("Thêm", (d, w) -> {
                    String t = et.getText().toString().trim();
                    if (t.isEmpty()) return;
                    List<String> items = loadChecklist();
                    items.add("[ ] " + t);
                    saveChecklist(items);
                    host.say("Đã thêm việc: " + t);
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void clearDoneChecklistItems() {
        List<String> items = loadChecklist();
        List<String> keep = new ArrayList<>();
        for (String it : items) {
            if (!it.startsWith("[x] ")) keep.add(it);
        }
        saveChecklist(keep);
        host.say("Đã xóa các việc hoàn thành");
    }

    // =========================================================================
    //  15. NHẮC UỐNG NƯỚC & UỐNG THUỐC (TỰ ĐẶT LẠI MỖI NGÀY)
    // =========================================================================

    private void ensureWaterDayFresh() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (!today.equals(host.getPrefs().getString("w_water_day", ""))) {
            host.getPrefs().edit()
                    .putString("w_water_day", today)
                    .putInt("w_water_cups", 0)
                    .putBoolean("w_med_m", false)
                    .putBoolean("w_med_n", false)
                    .putBoolean("w_med_e", false)
                    .apply();
        }
    }

    private String waterSummaryText() {
        ensureWaterDayFresh();
        int cups = host.getPrefs().getInt("w_water_cups", 0);
        int goal = host.getPrefs().getInt("w_water_goal", 8);
        boolean m = host.getPrefs().getBoolean("w_med_m", false);
        boolean n = host.getPrefs().getBoolean("w_med_n", false);
        boolean e = host.getPrefs().getBoolean("w_med_e", false);
        int medDone = (m ? 1 : 0) + (n ? 1 : 0) + (e ? 1 : 0);
        return "Nước & Thuốc hôm nay: " + cups + "/" + goal + " cốc nước, thuốc " + medDone + "/3 bữa";
    }

    private void incrementWaterOrMedMenu() {
        host.showActions("Nhắc uống nước & uống thuốc", () -> {
            ensureWaterDayFresh();
            List<Action> acts = new ArrayList<>();
            acts.add(new Action("Uống thêm 1 cốc nước (+1)", this::addWaterCup));
            acts.add(new Action("Thuốc buổi sáng: " + (host.getPrefs().getBoolean("w_med_m", false) ? "Đã uống" : "Chưa uống"),
                    () -> toggleMed("w_med_m", "buổi sáng")));
            acts.add(new Action("Thuốc buổi trưa: " + (host.getPrefs().getBoolean("w_med_n", false) ? "Đã uống" : "Chưa uống"),
                    () -> toggleMed("w_med_n", "buổi trưa")));
            acts.add(new Action("Thuốc buổi tối: " + (host.getPrefs().getBoolean("w_med_e", false) ? "Đã uống" : "Chưa uống"),
                    () -> toggleMed("w_med_e", "buổi tối")));
            acts.add(new Action("Đặt mục tiêu số cốc nước", this::showWaterGoalDialog));
            acts.add(new Action("Đặt lại hôm nay về 0", this::resetWaterToday));
            return acts;
        });
    }

    private void addWaterCup() {
        ensureWaterDayFresh();
        int next = host.getPrefs().getInt("w_water_cups", 0) + 1;
        int goal = host.getPrefs().getInt("w_water_goal", 8);
        host.getPrefs().edit().putInt("w_water_cups", next).apply();
        host.refreshInfoViews();
        host.say("Đã ghi " + next + " trên " + goal + " cốc nước hôm nay");
    }

    private void toggleMed(String prefKey, String label) {
        ensureWaterDayFresh();
        boolean next = !host.getPrefs().getBoolean(prefKey, false);
        host.getPrefs().edit().putBoolean(prefKey, next).apply();
        host.refreshInfoViews();
        host.say(next ? ("Đã đánh dấu uống thuốc " + label) : ("Đã bỏ đánh dấu thuốc " + label));
    }

    private void showMedicineDialog() {
        incrementWaterOrMedMenu();
    }

    private void showWaterGoalDialog() {
        final EditText et = new EditText(host.getUiContext());
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(host.getPrefs().getInt("w_water_goal", 8)));
        new WidgetDialog(host.getUiContext())
                .setTitle("Mục tiêu số cốc nước mỗi ngày")
                .setView(et)
                .setPositiveButton("Lưu", (d, w) -> {
                    try {
                        int g = Math.max(1, Integer.parseInt(et.getText().toString().trim()));
                        host.getPrefs().edit().putInt("w_water_goal", g).apply();
                        host.refreshInfoViews();
                        host.say("Đã đặt mục tiêu " + g + " cốc nước mỗi ngày");
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void resetWaterToday() {
        host.getPrefs().edit()
                .putInt("w_water_cups", 0)
                .putBoolean("w_med_m", false)
                .putBoolean("w_med_n", false)
                .putBoolean("w_med_e", false)
                .apply();
        host.refreshInfoViews();
        host.say("Đã đặt lại nước và thuốc hôm nay về 0");
    }

    // =========================================================================
    //  16. NÚT GỌI / NHẮN NHANH NGƯỜI THÂN (HỖ TRỢ NHIỀU THẺ)
    // =========================================================================

    private String contactText(String key) {
        String name = host.getPrefs().getString("w_contact_name_" + key, "");
        String phone = host.getPrefs().getString("w_contact_phone_" + key, "");
        if (name.isEmpty() && phone.isEmpty()) return "Gọi nhanh người thân (chạm đúp để cài đặt)";
        return "Gọi nhanh " + (name.isEmpty() ? phone : name);
    }

    private void callContact(String key) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        String phone = host.getPrefs().getString("w_contact_phone_" + key, "").trim();
        if (phone.isEmpty()) {
            showEditContactDialog(key, false);
            return;
        }
        boolean canCall = host.getUiContext().checkSelfPermission(Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED;
        Intent i = new Intent(canCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + phone));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        host.startActivitySafe(i, "Không mở được cuộc gọi");
    }

    private void smsContact(String key) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        String phone = host.getPrefs().getString("w_contact_phone_" + key, "").trim();
        if (phone.isEmpty()) return;
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + phone));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        host.startActivitySafe(i, "Không mở được ứng dụng Tin nhắn");
    }

    private void openZaloForContact(String key) {
        if (!ReaderAccess.allow(host.getUiContext())) return;
        String phone = host.getPrefs().getString("w_contact_phone_" + key, "").replaceAll("[^0-9+]", "");
        if (phone.isEmpty()) return;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://zalo.me/" + phone));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        host.startActivitySafe(i, "Không mở được Zalo cho số này");
    }

    private void showEditContactDialog(final String key, final boolean pinAfterSave) {
        LinearLayout box = new LinearLayout(host.getUiContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(32, 16, 32, 16);
        final EditText etName = new EditText(host.getUiContext());
        etName.setHint("Tên người thân (ví dụ: Mẹ, Bố)");
        etName.setText(host.getPrefs().getString("w_contact_name_" + key, ""));
        final EditText etPhone = new EditText(host.getUiContext());
        etPhone.setInputType(InputType.TYPE_CLASS_PHONE);
        etPhone.setHint("Số điện thoại");
        etPhone.setText(host.getPrefs().getString("w_contact_phone_" + key, ""));
        box.addView(etName);
        box.addView(etPhone);
        new WidgetDialog(host.getUiContext())
                .setTitle("Nút gọi nhanh người thân")
                .setView(box)
                .setPositiveButton("Lưu", (d, w) -> {
                    String name = etName.getText().toString().trim();
                    String phone = etPhone.getText().toString().trim();
                    if (phone.isEmpty()) {
                        host.say("Cần nhập số điện thoại");
                        return;
                    }
                    host.getPrefs().edit()
                            .putString("w_contact_name_" + key, name)
                            .putString("w_contact_phone_" + key, phone)
                            .apply();
                    if (pinAfterSave) {
                        host.addWidgetToScreen(key, "Gọi nhanh " + (name.isEmpty() ? phone : name));
                    }
                    host.refreshInfoViews();
                    host.say("Đã lưu liên hệ gọi nhanh " + (name.isEmpty() ? phone : name));
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // =========================================================================
    //  17. ĐỊA CHỈ VỊ TRÍ HIỆN TẠI
    // =========================================================================

    private void showAddressActionsDialog() {
        host.showActions(online.getAddressSummary(), () -> {
            List<Action> acts = new ArrayList<>();
            acts.add(new Action("Cập nhật lại vị trí ngay", () -> {
                host.say("Đang định vị địa chỉ hiện tại...");
                online.refreshAddress(true, k -> { host.refreshInfoViews(); host.say(online.getAddressSummary()); });
            }));
            acts.add(new Action("Sao chép địa chỉ vào bộ nhớ tạm", this::copyAddressToClipboard));
            return acts;
        });
    }

    private void copyAddressToClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) host.getUiContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Địa chỉ", online.getAddressSummary()));
                host.say("Đã sao chép địa chỉ");
            }
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    //  18. TỶ GIÁ NGOẠI TỆ & QUY ĐỔI NHANH
    // =========================================================================

    private void showFxConverterDialog() {
        host.showActions("Tỷ giá ngoại tệ", () -> {
            final String[] codes = {"USD", "EUR", "JPY", "KRW", "CNY"};
            List<Action> acts = new ArrayList<>();
            for (final String code : codes) {
                final double rate = online.getRateToVnd(code);
                String label = rate > 0
                        ? ("Đổi " + code + " sang VND (1 " + code + " = " + new DecimalFormat("#,###.#").format(rate) + "đ)")
                        : ("Đổi " + code + " sang VND");
                acts.add(new Action(label, () -> showFxAmountInput(code)));
            }
            acts.add(new Action("Cập nhật tỷ giá mới", () -> {
                host.say("Đang cập nhật tỷ giá...");
                online.refreshFx(true, k -> { host.refreshInfoViews(); host.say(online.getFxSummary()); });
            }));
            return acts;
        });
    }

    private void showFxAmountInput(final String code) {
        final EditText et = new EditText(host.getUiContext());
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setHint("Nhập số tiền " + code + " cần đổi");
        new WidgetDialog(host.getUiContext())
                .setTitle("Đổi " + code + " sang VND")
                .setView(et)
                .setPositiveButton("Tính", (d, w) -> {
                    try {
                        double amt = Double.parseDouble(et.getText().toString().trim());
                        double rate = online.getRateToVnd(code);
                        if (rate <= 0) {
                            host.say("Chưa có tỷ giá, hãy cập nhật trước");
                            return;
                        }
                        long vnd = Math.round(amt * rate);
                        String res = new DecimalFormat("#,##0.##").format(amt) + " " + code
                                + " tương đương " + new DecimalFormat("#,###").format(vnd) + " đồng";
                        showTextDialog("Kết quả quy đổi", res, null);
                        host.say(res);
                    } catch (Exception e) {
                        host.say("Số tiền không hợp lệ");
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    // =========================================================================
    //  20. NGÀY NÀY NĂM XƯA (WIKIPEDIA VN)
    // =========================================================================

    private void showOnThisDayDialog() {
        List<String> list = online.getOnThisDayList();
        if (list.isEmpty()) {
            host.say("Đang tải sự kiện từ Wikipedia tiếng Việt...");
            online.refreshOnThisDay(true, k -> {
                host.refreshInfoViews();
                host.say(online.getOnThisDaySummary());
            });
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String item : list) sb.append("• ").append(item).append("\n\n");
        showTextDialog("Ngày này năm xưa", sb.toString().trim(), () -> {
            online.refreshOnThisDay(true, k -> {
                host.refreshInfoViews();
                host.say("Đã tải lại sự kiện hôm nay");
            });
        });
    }

    // =========================================================================
    //  HELPERS
    // =========================================================================

    private void showScoped(String title, Supplier<String> detail,
                            java.util.function.Consumer<OnlineWidgetClient.UpdateCallback> refresh) {
        AlertDialog dialog = new WidgetDialog(host.getUiContext()).setTitle(title)
                .setMessage("Đang cập nhật…").setPositiveButton("Đóng", null)
                .setNeutralButton("Làm mới", null).show();
        Runnable update = () -> {
            dialog.setMessage("Đang cập nhật…");
            refresh.accept(k -> {
                host.refreshInfoViews();
                if (dialog.isShowing()) dialog.setMessage(detail.get());
            });
        };
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> update.run());
        update.run();
    }

    private void showTextDialog(String title, String message, final Runnable onRefresh) {
        AlertDialog.Builder b = new WidgetDialog(host.getUiContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đóng", null);
        if (onRefresh != null) {
            b.setNeutralButton("Làm mới", (d, w) -> onRefresh.run());
        }
        b.show();
    }

    private void vibrateAlert() {
        try {
            Vibrator v = (Vibrator) host.getUiContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createWaveform(new long[]{0, 300, 150, 300, 150, 400}, -1));
            } else {
                v.vibrate(new long[]{0, 300, 150, 300}, -1);
            }
        } catch (Throwable ignored) {}
    }

    private static String formatDuration(long ms) {
        long sec = ms / 1000L;
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
    org.json.JSONArray assistantCatalog() throws org.json.JSONException {
        org.json.JSONArray list = new org.json.JSONArray();
        for (WidgetDef def : CATALOG) list.put(new org.json.JSONObject().put("key", def.key).put("title", def.title).put("description", def.desc).put("online", def.online));
        return list;
    }

    org.json.JSONObject assistantRead(String key) throws org.json.JSONException {
        if (!isWidgetKey(key)) throw new IllegalArgumentException("Không có tiện ích này");
        org.json.JSONArray actions = new org.json.JSONArray();
        for (Action action : getWidgetActions(key)) actions.put(action.label);
        return new org.json.JSONObject().put("key", key).put("title", getTitle(key)).put("text", getDisplayText(key)).put("actions", actions);
    }

    String assistantAction(String key, String title) throws org.json.JSONException {
        if (!enabled()) throw new IllegalStateException(ReaderAccess.MESSAGE);
        if (!isWidgetKey(key)) throw new IllegalArgumentException("Không có tiện ích này");
        for (Action action : getWidgetActions(key)) {
            if (action.label.equals(title)) {
                action.run.run();
                return com.google.android.accessibility.talkback.appstore.PluginToolProvider.result("requires_ui", "Đã thực hiện thao tác tiện ích. Kiểm tra trạng thái hoặc hoàn tất hộp thoại đang mở", assistantRead(key));
            }
        }
        throw new IllegalArgumentException("Thao tác tiện ích không còn khả dụng");
    }


    // =========================================================================
    //  HỘP THOẠI TÙY CHỌN CHO CÁC TIỆN ÍCH MỞ RỘNG
    // =========================================================================


    private void openOnlineWidget(
            final String sumKey,
            final String dialogTitle,
            final java.util.function.Supplier<String> summaryFn,
            final java.util.function.Supplier<String> detailFn,
            final java.util.function.Consumer<OnlineWidgetClient.UpdateCallback> fetcher) {
        if (!online.hasCachedKey(sumKey)) {
            host.say("Đang tải " + dialogTitle + "...");
            fetcher.accept(k -> {
                host.refreshInfoViews();
                host.say(summaryFn.get());
                showTextDialog(dialogTitle, detailFn.get(), () -> {
                    host.say("Đang cập nhật " + dialogTitle + "...");
                    fetcher.accept(k2 -> {
                        host.refreshInfoViews();
                        host.say(summaryFn.get());
                    });
                });
            });
        } else {
            fetcher.accept(k -> host.refreshInfoViews());
            showTextDialog(dialogTitle, detailFn.get(), () -> {
                host.say("Đang cập nhật " + dialogTitle + "...");
                fetcher.accept(k2 -> {
                    host.refreshInfoViews();
                    host.say(summaryFn.get());
                });
            });
        }
    }

    private void showWikiSearchDialog() {
        final EditText et = new EditText(host.getUiContext());
        et.setHint("Nhập từ khóa cần tra Wikipedia (vd: Hà Nội, Trái Đất)");
        new WidgetDialog(host.getUiContext())
                .setTitle("Tra cứu Wikipedia tiếng Việt")
                .setView(et)
                .setPositiveButton("Tra cứu", (d, w) -> {
                    String q = et.getText().toString().trim();
                    if (q.isEmpty()) return;
                    host.say("Đang tra cứu " + q + " trên Wikipedia...");
                    online.searchWiki(q, k -> {
                        host.refreshInfoViews();
                        host.say(online.getWikiSummary());
                        showTextDialog("Wikipedia: " + q, online.getWikiDetail(), null);
                    });
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showStocksWatchDialog() {
        final EditText et = new EditText(host.getUiContext());
        et.setText(host.getPrefs().getString("w_stocks_watch", "FPT,VNM,VCB"));
        et.setHint("Nhập mã cổ phiếu cách nhau bởi dấu phẩy (vd: FPT,VNM,VCB)");
        new WidgetDialog(host.getUiContext())
                .setTitle("Mã cổ phiếu theo dõi")
                .setView(et)
                .setPositiveButton("Lưu", (d, w) -> {
                    String v = et.getText().toString().trim().toUpperCase(Locale.ROOT);
                    if (!v.isEmpty()) {
                        host.getPrefs().edit().putString("w_stocks_watch", v).apply();
                        online.refreshStocks(true, k -> { host.refreshInfoViews(); host.say(online.getStocksSummary()); });
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void showHoroscopePickerDialog() {
        host.showActions("Chọn cung hoàng đạo", () -> {
            List<Action> acts = new ArrayList<>();
            for (int i = 0; i < OnlineExtraFetchers.ZODIAC_SIGNS.length; i++) {
                final int idx = i;
                acts.add(new Action(OnlineExtraFetchers.ZODIAC_SIGNS[i][0], () -> {
                    host.getPrefs().edit().putInt("w_horo_sign", idx).apply();
                    host.say("Đang tải tử vi " + OnlineExtraFetchers.ZODIAC_SIGNS[idx][0] + "...");
                    online.refreshHoroscope(true, k -> { host.refreshInfoViews(); host.say(online.getHoroscopeSummary()); });
                }, LauncherSettingsNavigation.Selection.RETURN));
            }
            return acts;
        });
    }

    private void showTvChannelPickerDialog() {
        host.showActions("Chọn kênh truyền hình VTV", () -> {
            String[] channels = {"VTV1", "VTV2", "VTV3", "VTV4", "VTV5", "VTV7", "VTV8", "VTV9"};
            List<Action> acts = new ArrayList<>();
            for (final String ch : channels) {
                acts.add(new Action(ch, () -> {
                    host.getPrefs().edit().putString("w_tv_channel", ch).apply();
                    host.say("Đang tải lịch " + ch + "...");
                    online.refreshTv(true, k -> { host.refreshInfoViews(); host.say(online.getTvSummary()); });
                }, LauncherSettingsNavigation.Selection.RETURN));
            }
            return acts;
        });
    }

    private void showNewsCategoryPickerDialog() {
        host.showActions("Chọn chuyên mục điểm tin", () -> {
            List<Action> acts = new ArrayList<>();
            for (int i = 0; i < OnlineExtraFetchers.NEWS_FEEDS.length; i++) {
                final int idx = i;
                acts.add(new Action(OnlineExtraFetchers.NEWS_FEEDS[i][0], () -> {
                    host.getPrefs().edit().putInt("w_news_cat", idx).apply();
                    host.say("Đang tải điểm tin " + OnlineExtraFetchers.NEWS_FEEDS[idx][0] + "...");
                    online.refreshNewsBrief(true, k -> { host.refreshInfoViews(); host.say(online.getNewsBriefSummary()); });
                }, LauncherSettingsNavigation.Selection.RETURN));
            }
            return acts;
        });
    }

    private void showLotteryRegionPickerDialog() {
        host.showActions("Chọn miền Xổ số", () -> {
            List<Action> acts = new ArrayList<>();
            for (int i = 0; i < OnlineExtraFetchers.LOTTERY_FEEDS.length; i++) {
                final int idx = i;
                acts.add(new Action(OnlineExtraFetchers.LOTTERY_FEEDS[i][0], () -> {
                    if (lotteryDialog != null) lotteryDialog.dismiss();
                    online.setLotteryRegion(idx);
                    host.refreshInfoViews();
                    host.say("Đang tải kết quả xổ số " + OnlineExtraFetchers.LOTTERY_FEEDS[idx][0] + "...");
                    online.refreshLottery(true, k -> { host.refreshInfoViews(); host.say(online.getLotterySummary()); });
                }, LauncherSettingsNavigation.Selection.RETURN));
            }
            return acts;
        });
    }
}
