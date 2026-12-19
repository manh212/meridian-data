package com.apk.radio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Keep;
import androidx.annotation.OptIn;
import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;
import androidx.media3.common.util.UnstableApi;

import com.apk.radio.RadioPlaylistPolicy.Station;
import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.ExcludedRadioChannels;
import com.apk.radio.core.EpgDialog;
import com.apk.radio.core.EpgLoadPolicy;
import com.apk.radio.core.FootballCatalog;
import com.apk.radio.core.SportsTvCatalog;
import com.apk.radio.core.LicensedSportsCatalog;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.apk.radio.core.EpgGuide;
import com.apk.radio.core.EpgRepository;
import com.apk.radio.core.OfficialEpg;
import com.apk.radio.core.Replay;
import com.apk.radio.core.PublicHttp;
import com.apk.radio.core.SearchText;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kotlin.Pair;
import kotlin.Unit;

@OptIn(markerClass = UnstableApi.class)
@Keep
public final class RadioActivityDelegate extends ContextWrapper implements PluginActivityDelegate {
    private static final int A11Y_EPG = 0x7e000101;
    private static final int A11Y_PLAN = 0x7e000102;
    private static final int A11Y_FAVORITE = 0x7e000103;
    private static final int A11Y_MENU = 0x7e000104;
    private static final int A11Y_DOCK_PLAY_PAUSE = 0x7e000105;
    private static final int A11Y_DOCK_RECORD = 0x7e000106;
    private static final int A11Y_DOCK_STOP = 0x7e000107;

    private Activity host;
    private RadioAppearance appearance;

    public RadioActivityDelegate() {
        super(null);
    }

    private boolean isFinishing() { return host == null || host.isFinishing() || host.isDestroyed(); }
    private void runOnUiThread(Runnable r) { if (host != null) host.runOnUiThread(r); }
    private void finish() { if (host != null) host.finish(); }
    private void setContentView(View v) { if (host != null) host.setContentView(v); }
    private void startActivityForResult(Intent intent, int req) { if (host != null) host.startActivityForResult(intent, req); }
    private void requestPermissions(String[] perms, int req) { if (host != null && Build.VERSION.SDK_INT >= 23) host.requestPermissions(perms, req); }

    private SharedPreferences prefs;
    private SharedPreferences.Editor editor;
    private RadioEngine engine;

    private final String[] apiServers = {
            "https://de1.api.radio-browser.info/json",
            "https://nl1.api.radio-browser.info/json",
            "https://at1.api.radio-browser.info/json",
            "https://all.api.radio-browser.info/json"
    };

    // Danh mục kênh (gộp nhiều danh sách, mỗi kênh có nhiều nguồn dự phòng)
    private List<ChannelCatalog.Channel> radioCatalog = new ArrayList<>();
    private List<ChannelCatalog.Channel> tvCatalog = new ArrayList<>();
    private boolean catalogReady = false;
    private boolean catalogLoading = false;
    private final ExecutorService background = Executors.newSingleThreadExecutor();

    // Dữ liệu người dùng
    private final List<Station> customStations = new ArrayList<>();
    private final List<Station> customRadio = new ArrayList<>();
    private final List<Station> aptvStations = new ArrayList<>();
    private final List<Station> exclusiveStations = new ArrayList<>();
    private static final String EXCLUSIVE_GROUP = "Kênh độc quyền";
    private final List<String> hiddenRadioUrls = new ArrayList<>();
    private final Set<String> hiddenKeys = new LinkedHashSet<>();

    private List<ChannelCatalog.Channel> stationList = new ArrayList<>();
    private int currentStationIndex = 0;
    private static final int REQ_EXPORT_DATA = 8001;
    private static final int REQ_IMPORT_DATA = 8002;

    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private Runnable timerRunnable;
    private NumberPicker timerHourPicker, timerMinutePicker;
    private long timerEndAtMillis = 0;
    private Handler timerCountdownHandler;
    private Runnable timerCountdownRunnable;

    // UI
    private int mode = 0; // 0 = Radio, 1 = Truyền hình
    private Button btnTabRadio, btnTabTv;
    private Spinner spinGroup;
    private EditText edtSearch;
    private TextView tvLoading;
    private ListView lvStations;
    private Button btnNowPlaying;
    private ArrayAdapter<String> listAdapter;
    private final List<String> listNames = new ArrayList<>();
    private final List<String> groupNames = new ArrayList<>();
    private final List<String> groupKeys = new ArrayList<>();
    private static final String FAVORITES = "Yêu thích";
    private static final String RECENT = "Gần đây";
    private static final int A11Y_DOCK_MODE = 0x7e000108;
    private String focusedChannelKey = "";
    private int readingControlMode = 0;
    private String lastAnnouncedState = "";
    private long lastAnnouncedAt = 0L;
    private final Set<String> favoriteKeys = new LinkedHashSet<>();
    private ArrayAdapter<String> groupAdapter;
    private boolean groupSpinnerUpdating = false;

    // Player UI
    private TextView playerStatusTv;
    private Button btnPlayPause, btnRecord, btnPrevious, btnNextOne;
    private AlertDialog playerDlg;
    private final Handler tickHandler = new Handler(Looper.getMainLooper());
    private Runnable tickRunnable;
    private String spokenKey = "";
    private int spokenIndex = -1;
    private boolean spokenFailure = false;
    private final Runnable engineListener = this::refreshPlayerUi;


    // Chương trình đang phát cho từng kênh trong danh sách
    private EpgRepository nowRepo;
    private final Map<String, EpgRepository.Snapshot> nowSnapshots = new ConcurrentHashMap<>();
    private final Map<String, Long> nowRequested = new ConcurrentHashMap<>();
    private final ExecutorService epgPool = Executors.newFixedThreadPool(2);
    private final Handler labelHandler = new Handler(Looper.getMainLooper());
    private final Runnable labelRefresh = this::refreshLabels;
    private final Runnable minuteTick = new Runnable() {
        @Override public void run() { refreshLabels(); labelHandler.postDelayed(this, 60_000); }
    };

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_DATA) exportDataToUri(uri);
        else if (requestCode == REQ_IMPORT_DATA) importDataFromUri(uri);
    }

    @Override
    public void onCreate(Activity host, Bundle savedInstanceState) {
        attachBaseContext(host);
        this.host = host;
        if (!ReaderAccess.allow(host)) { host.finish(); return; }
        unwatch = ReaderAccess.watch(host, host::finish);
        host.setTitle("Radio Meridian");
        prefs = getSharedPreferences("RadioAppPrefs", MODE_PRIVATE);
        editor = prefs.edit();
        engine = RadioEngine.get(this);
        loadStations("custom_stations", customStations);
        loadStations("custom_radio", customRadio);
        loadStations("aptv_stations", aptvStations);
        loadStations("exclusive_stations", exclusiveStations);
        loadHidden();
        migrateFromOldVersion();
        RecordPlans.armAll(this);
        RadioAlarms.armRepeating(this);
        ProgrammeReminders.armAll(this);

        appearance = new RadioAppearance(host);

        LinearLayout mainLayout = new LinearLayout(this);
        mainLayout.setOrientation(LinearLayout.VERTICAL);
        mainLayout.setBackgroundColor(appearance.background);
        mainLayout.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Hàng trên theo phong cách Meridian: Tìm kiếm (trái), Bộ lọc nhóm (giữa), Tùy chọn khác (phải)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(appearance.surface);
        top.setPadding(appearance.dp(10), appearance.dp(10), appearance.dp(10), appearance.dp(10));

        edtSearch = new EditText(this);
        edtSearch.setHint("Tìm kiếm");
        edtSearch.setSingleLine(true);
        edtSearch.setContentDescription("Tìm kiếm kênh");
        appearance.input(edtSearch);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        searchLp.rightMargin = appearance.dp(8);
        edtSearch.setLayoutParams(searchLp);

        spinGroup = new Spinner(this);
        spinGroup.setContentDescription("Bộ lọc nhóm kênh");
        appearance.spinner(spinGroup);
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        spinLp.rightMargin = appearance.dp(8);
        spinGroup.setLayoutParams(spinLp);
        groupAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, groupNames) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) {
                    TextView tv = (TextView) v;
                    tv.setTextColor(appearance.ink);
                    tv.setTextSize(15);
                }
                return v;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                View v = super.getDropDownView(position, convertView, parent);
                if (v instanceof TextView) {
                    TextView tv = (TextView) v;
                    tv.setTextColor(appearance.ink);
                    tv.setBackgroundColor(appearance.surface);
                    tv.setPadding(appearance.dp(16), appearance.dp(12), appearance.dp(16), appearance.dp(12));
                }
                return v;
            }
        };
        groupAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinGroup.setAdapter(groupAdapter);
        spinGroup.setAccessibilityDelegate(groupActions);

        Button btnMenu = new Button(this);
        btnMenu.setText("⋮");
        btnMenu.setContentDescription("Tùy chọn khác");
        appearance.button(btnMenu, false);
        btnMenu.setMinWidth(appearance.dp(48));
        btnMenu.setMinimumWidth(appearance.dp(48));
        btnMenu.setOnClickListener(v -> showOtherOptionsMenu());

        top.addView(edtSearch);
        top.addView(spinGroup);
        top.addView(btnMenu, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mainLayout.addView(top);
        mainLayout.addView(appearance.divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, appearance.dp(1)));

        tvLoading = new TextView(this);
        tvLoading.setText("Đang khởi tạo...");
        tvLoading.setTextSize(16);
        tvLoading.setTextColor(appearance.secondary);
        tvLoading.setGravity(Gravity.CENTER);
        tvLoading.setPadding(appearance.dp(20), appearance.dp(20), appearance.dp(20), appearance.dp(20));
        tvLoading.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        mainLayout.addView(tvLoading);

        lvStations = new ListView(this);
        lvStations.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        lvStations.setVisibility(View.GONE);
        lvStations.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        lvStations.setDividerHeight(appearance.dp(8));
        lvStations.setClipToPadding(false);
        lvStations.setPadding(appearance.dp(12), appearance.dp(10), appearance.dp(12), appearance.dp(10));
        listAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, listNames) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) appearance.cardRow((TextView) v);
                if (position >= 0 && position < stationList.size()) {
                    v.setTag(stationList.get(position).key);
                }
                v.setAccessibilityDelegate(channelActions);
                return v;
            }
        };
        lvStations.setAdapter(listAdapter);
        mainLayout.addView(lvStations);

        // Thanh phát thu gọn (Now Playing dock) kèm thao tác nhanh TalkBack
        btnNowPlaying = new Button(this);
        appearance.nowPlayingBar(btnNowPlaying, false);
        btnNowPlaying.setVisibility(View.GONE);
        btnNowPlaying.setOnClickListener(v -> showPlayerDialog(false));
        btnNowPlaying.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(hostView, info);
                if (engine == null || !engine.active()) return;
                if (engine.hasListening()) {
                    RadioSession s = engine.listening();
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            A11Y_DOCK_PLAY_PAUSE, s.isPaused() ? "Tiếp tục phát" : "Tạm dừng"));
                    if (!s.isReplay()) {
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                                A11Y_DOCK_RECORD, s.recording() ? "Tắt ghi âm" : "Bật ghi âm"));
                    }
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            A11Y_DOCK_MODE, "Đổi chế độ vuốt lên xuống (" + readingControlLabel() + ")"));
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                }
                boolean hasPlans = !engine.runningPlans().isEmpty() || engine.backgroundRecordingCount() > 0;
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        A11Y_DOCK_STOP, hasPlans ? "Dừng tất cả" : "Dừng phát"));
            }
            @Override public boolean performAccessibilityAction(View hostView, int action, Bundle args) {
                if (action == A11Y_DOCK_PLAY_PAUSE && engine.hasListening()) { togglePlayPause(); return true; }
                if (action == A11Y_DOCK_RECORD && engine.hasListening() && !engine.listening().isReplay()) {
                    boolean was = engine.listening().recording();
                    engine.toggleRecording();
                    announceStateChange("rec_" + (!was), was ? "Đã dừng ghi âm, đang lưu tệp" : "Đã bật ghi âm", true);
                    return true;
                }
                if (action == A11Y_DOCK_MODE) {
                    cycleReadingControlMode();
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    performReadingControlStep(1);
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    performReadingControlStep(-1);
                    return true;
                }
                if (action == A11Y_DOCK_STOP && engine.active()) { engine.stopAll(); announceStateChange("stop", "Đã dừng phát", true); return true; }
                return super.performAccessibilityAction(hostView, action, args);
            }
        });
        LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dockLp.setMargins(appearance.dp(12), appearance.dp(4), appearance.dp(12), appearance.dp(6));
        mainLayout.addView(btnNowPlaying, dockLp);

        // Thanh thẻ dưới cùng theo phong cách Meridian: Radio (trái), Truyền hình (phải)
        mainLayout.addView(appearance.divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, appearance.dp(1)));
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackgroundColor(appearance.surface);
        tabs.setPadding(appearance.dp(10), appearance.dp(8), appearance.dp(10), appearance.dp(8));
        btnTabRadio = new Button(this);
        btnTabRadio.setText("Radio");
        btnTabTv = new Button(this);
        btnTabTv.setText("Truyền hình");
        LinearLayout.LayoutParams radioTabLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        radioTabLp.rightMargin = appearance.dp(8);
        LinearLayout.LayoutParams tvTabLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        tabs.addView(btnTabRadio, radioTabLp);
        tabs.addView(btnTabTv, tvTabLp);
        mainLayout.addView(tabs);

        // Android 15 vẽ tràn dưới thanh trạng thái và thanh điều hướng: chừa chỗ để hàng trên và hàng thẻ dưới luôn thấy
        mainLayout.setFitsSystemWindows(false);
        mainLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(mainLayout);
        mainLayout.requestApplyInsets();
        reloadFavoriteKeys();
        Favorites.updateShortcuts(this, Favorites.load(this));
        nowRepo = new EpgRepository(new File(getCacheDir(), "epg518"), 8, 48);
        setupEvents();
        engine.addListener(engineListener);
        labelHandler.postDelayed(minuteTick, 60_000);
        loadCatalog(false);
    }

    private Runnable unwatch;

    @Override
    public void onResume() {
        if (host == null || host.isFinishing()) return;
        if (!ReaderAccess.enabled(host)) { host.finish(); return; }
        refreshPlayerUi();
    }

    @Override
    public void onNewIntent(Intent intent) {
        if (!ReaderAccess.enabled(host)) return;
        refreshPlayerUi();
    }

    @Override
    public boolean onBackPressed() {
        if (edtSearch != null && edtSearch.getText().length() > 0) {
            edtSearch.setText("");
            return true;
        }
        return false;
    }

    @Override
    public void onDestroy() {
        if (unwatch != null) unwatch.run();
        if (engine != null) engine.removeListener(engineListener);
        if (playerDlg != null && playerDlg.isShowing()) playerDlg.dismiss();
        background.shutdownNow();
        labelHandler.removeCallbacksAndMessages(null);
        epgPool.shutdownNow();
        if (nowRepo != null) nowRepo.close();
    }

    private void setupEvents() {
        int saved = prefs.getInt("view_mode", 0);
        if (saved == 2) { // bản cũ có nhóm APtv riêng: nay nằm trong Truyền hình
            editor.putString("group_1", "APtv").apply();
            saved = 1;
        }
        mode = saved == 1 ? 1 : 0;
        btnTabRadio.setOnClickListener(v -> selectTab(0));
        btnTabTv.setOnClickListener(v -> selectTab(1));
        updateTabs();
        spinGroup.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (groupSpinnerUpdating) return;
                String g = pos <= 0 || pos >= groupKeys.size() ? "" : groupKeys.get(pos);
                if (g.equals(prefs.getString("group_" + mode, ""))) return;
                editor.putString("group_" + mode, g).apply();
                reloadData(edtSearch.getText().toString());
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        lvStations.setOnItemClickListener((parent, view, position, id) -> {
            currentStationIndex = position;
            showPlayerDialog(true);
        });
        lvStations.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position < stationList.size()) showChannelMenu(stationList.get(position), position);
            return true;
        });
        edtSearch.addTextChangedListener(new TextWatcher() {
            final Handler handler = new Handler(Looper.getMainLooper());
            Runnable runnable;
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (runnable != null) handler.removeCallbacks(runnable);
                final String query = edtSearch.getText().toString();
                runnable = () -> reloadData(query);
                handler.postDelayed(runnable, 1000);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        reloadData("", false);
    }

    private void selectTab(int newMode) {
        if (mode == newMode) return;
        mode = newMode;
        editor.putInt("view_mode", mode).apply();
        updateTabs();
        reloadData(edtSearch.getText().toString());
    }

    private void updateTabs() {
        btnTabRadio.setSelected(mode == 0);
        btnTabTv.setSelected(mode == 1);
        if (appearance != null) {
            appearance.tabButton(btnTabRadio, mode == 0);
            appearance.tabButton(btnTabTv, mode == 1);
        }
        btnTabRadio.setContentDescription(mode == 0 ? "Radio, đang chọn" : "Radio");
        btnTabTv.setContentDescription(mode == 1 ? "Truyền hình, đang chọn" : "Truyền hình");
    }

    // ===================== DANH MỤC KÊNH =====================

    /** Loads the merged channel catalog: cached copy first (fast), then fresh lists from the network. */
    private void loadCatalog(final boolean force) {
        if (catalogLoading) return;
        catalogLoading = true;
        if (!catalogReady) toggleLoading(true, "Đang tải danh sách kênh...");
        background.execute(() -> {
            boolean stale = buildCatalog(true, force);
            if (stale || force) buildCatalog(false, force);
            runOnUiThread(() -> {
                catalogLoading = false;
                if (force) Toast.makeText(this, "Đã làm mới danh sách kênh", Toast.LENGTH_SHORT).show();
            });
        });
    }

    /** Returns true when some lists came from an old cache (or none was cached) and should be fetched. */
    private boolean buildCatalog(boolean cacheOnly, boolean force) {
        boolean[] stale = {false};
        List<List<ChannelCatalog.Entry>> lists = new ArrayList<>();
        lists.add(ChannelCatalog.official());
        for (Pair<String, String> p : ChannelCatalog.playlists()) {
            String body = cachedOrFetch(p.getFirst(), p.getSecond(), cacheOnly, force, stale);
            if (!body.isEmpty()) lists.add(ChannelCatalog.parse(body, p.getSecond(), p.getFirst()));
        }
        String browser = cachedOrFetch("radiobrowser", null, cacheOnly, force, stale);
        if (!browser.isEmpty()) lists.add(ChannelCatalog.radioBrowser(browser, new HashSet<>(hiddenRadioUrls)));
        lists.add(ChannelCatalog.supplemental());
        List<ChannelCatalog.Channel> all = LicensedSportsCatalog.attach(this, ChannelCatalog.build(lists));
        final List<ChannelCatalog.Channel> radio = new ArrayList<>();
        final List<ChannelCatalog.Channel> tv = new ArrayList<>();
        for (ChannelCatalog.Channel c : all) (c.radio ? radio : tv).add(c);
        runOnUiThread(() -> {
            if (isFinishing()) return;
            radioCatalog = radio;
            tvCatalog = tv;
            List<ChannelCatalog.Channel> current = new ArrayList<>(channelsOfMode(0));
            current.addAll(channelsOfMode(1));
            Favorites.refresh(this, current);
            boolean first = !catalogReady;
            catalogReady = true;
            reloadData(edtSearch.getText().toString(), first);
        });
        return stale[0];
    }

    private String cachedOrFetch(String name, String url, boolean cacheOnly, boolean force, boolean[] stale) {
        File dir = new File(getFilesDir(), "catalog");
        File file = new File(dir, name.replaceAll("[^A-Za-z0-9]+", "_") + ".txt");
        boolean fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < 6 * 3600_000L && !force;
        if (cacheOnly || fresh) {
            if (!fresh) stale[0] = true;
            return readFile(file);
        }
        String body = "";
        if (url != null) {
            try { body = PublicHttp.INSTANCE.text(url, null, null); } catch (Exception ignored) {}
        } else {
            for (String server : apiServers) {
                try {
                    body = PublicHttp.INSTANCE.text(server + "/stations/search?order=clickcount&reverse=true&limit=1000&hidebroken=true&countrycode=VN", null, null);
                    if (body.trim().startsWith("[")) break;
                } catch (Exception ignored) {}
                body = "";
            }
        }
        if (body.isEmpty()) return readFile(file);
        try {
            if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            try (OutputStream out = new FileOutputStream(file)) { out.write(body.getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {}
        return body;
    }

    private static String readFile(File f) {
        if (!f.exists()) return "";
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    /** All channels of the selected kind (before group filter and search). */
    private List<ChannelCatalog.Channel> exclusiveChannels() {
        List<ChannelCatalog.Channel> out = new ArrayList<>();
        for (int i = 0; i < exclusiveStations.size(); i++) {
            Station s = exclusiveStations.get(i);
            out.add(new ChannelCatalog.Channel("exclusive:" + i + ":" + s.url, s.name, false, EXCLUSIVE_GROUP,
                    Arrays.asList(new ChannelCatalog.Source(s.url, EXCLUSIVE_GROUP, new java.util.HashMap<>(), "")), "", new ArrayList<>(), "exclusive"));
        }
        return out;
    }

    private List<ChannelCatalog.Channel> aptvChannels() {
        List<ChannelCatalog.Channel> out = new ArrayList<>();
        for (int i = 0; i < aptvStations.size(); i++) {
            Station s = aptvStations.get(i);
            out.add(new ChannelCatalog.Channel("aptv:" + i + ":" + s.url, s.name, false, "APtv",
                    Arrays.asList(new ChannelCatalog.Source(s.url, "APtv", new java.util.HashMap<>(), "")), "", new ArrayList<>(), "aptv"));
        }
        return out;
    }

    /** All channels of the selected tab (before group filter and search). APtv is a group of Truyền hình. */
    private List<ChannelCatalog.Channel> channelsOfMode(int mode) {
        boolean radio = mode == 0;
        List<ChannelCatalog.Channel> base = ChannelCatalog.withUser(radio ? radioCatalog : tvCatalog, pairs(radio ? customRadio : customStations), radio, "custom");
        List<ChannelCatalog.Channel> out = new ArrayList<>();
        for (ChannelCatalog.Channel c : base) {
            if (hiddenKeys.contains(c.key)) continue;
            boolean allHidden = !c.sources.isEmpty();
            for (ChannelCatalog.Source s : c.sources) if (!hiddenRadioUrls.contains(s.url)) { allHidden = false; break; }
            if (allHidden) continue;
            out.add(c);
        }
        if (!radio) {
            out.addAll(aptvChannels());
            out.addAll(exclusiveChannels());
        }
        return out;
    }

    private static List<Pair<String, String>> pairs(List<Station> list) {
        List<Pair<String, String>> out = new ArrayList<>();
        for (Station s : list) out.add(new Pair<>(s.name, s.url));
        return out;
    }

    // ===================== THAO TÁC NHANH (TalkBack) VÀ YÊU THÍCH =====================

    /** Quick actions of the group filter: one per group, choosing it jumps straight to that group. */
    private final View.AccessibilityDelegate groupActions = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(hostView, info);
            if (groupNames.size() <= 1) return;
            int selected = spinGroup.getSelectedItemPosition();
            for (int i = 0; i < groupNames.size() && i < GROUP_ACTION_IDS.length; i++) {
                if (i == selected) continue;
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(GROUP_ACTION_IDS[i], groupSpoken(i)));
            }
        }
        @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
            for (int i = 0; i < GROUP_ACTION_IDS.length; i++) {
                if (GROUP_ACTION_IDS[i] != action) continue;
                if (i < groupNames.size()) {
                    if (spinGroup.getSelectedItemPosition() == i) speak("Đang ở nhóm " + groupSpoken(i));
                    else spinGroup.setSelection(i);
                }
                return true;
            }
            return super.performAccessibilityAction(host, action, args);
        }
    };

    private static final int[] GROUP_ACTION_IDS = groupActionIds();

    private static int[] groupActionIds() {
        // ids outside the app's and Android's resource ranges, one per group
        int[] ids = new int[40];
        for (int i = 0; i < ids.length; i++) ids[i] = 0x7e000000 + i;
        return ids;
    }

    /** "VOV, 12 kênh" instead of "VOV (12)". */
    private String groupSpoken(int i) {
        String label = groupNames.get(i);
        int cut = label.lastIndexOf(" (");
        if (cut <= 0 || !label.endsWith(")")) return label;
        return label.substring(0, cut) + ", " + label.substring(cut + 2, label.length() - 1) + " kênh";
    }

    private boolean supportsEpg(ChannelCatalog.Channel c) {
        if (c == null || "aptv".equals(c.origin) || "exclusive".equals(c.origin)) return false;
        if (!c.epgId.isEmpty() || !c.epgUrls.isEmpty()) return true;
        try {
            return !OfficialEpg.INSTANCE.sources(c.name, c.epgId, OfficialEpg.INSTANCE.day(System.currentTimeMillis())).isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Thao tác nhanh TalkBack tinh gọn, chỉ hiện đúng thao tác có tác dụng với từng kênh. */
    private final View.AccessibilityDelegate channelActions = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(hostView, info);
            ChannelCatalog.Channel c = channelAt(hostView);
            if (c == null) return;
            if (supportsEpg(c)) {
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(A11Y_EPG, "Lịch phát sóng"));
            }
            if (!c.sources.isEmpty()) {
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(A11Y_PLAN, "Hẹn giờ ghi âm"));
            }
            if (!c.sources.isEmpty() || favoriteKeys.contains(c.key)) {
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(A11Y_FAVORITE,
                        favoriteKeys.contains(c.key) ? "Bỏ khỏi yêu thích" : "Thêm vào yêu thích"));
            }
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(A11Y_MENU, "Tùy chọn kênh"));
        }
        @Override public boolean performAccessibilityAction(View hostView, int action, Bundle args) {
            int pos = lvStations.getPositionForView(hostView);
            ChannelCatalog.Channel c = channelAt(hostView);
            if (c != null) {
                if (action == A11Y_EPG && supportsEpg(c)) { showEpg(c); return true; }
                if (action == A11Y_PLAN && !c.sources.isEmpty()) { showManualPlanDialog(c); return true; }
                if (action == A11Y_FAVORITE) { toggleFavorite(c); return true; }
                if (action == A11Y_MENU) { showChannelMenu(c, pos); return true; }
            }
            return super.performAccessibilityAction(hostView, action, args);
        }
    };

    private ChannelCatalog.Channel channelAt(View host) {
        int pos = lvStations.getPositionForView(host);
        return pos >= 0 && pos < stationList.size() ? stationList.get(pos) : null;
    }

    /** The channel the player shows (for a replay: the channel it came from). */
    private ChannelCatalog.Channel playerChannel() {
        RadioSession s = engine.hasListening() ? engine.listening() : null;
        if (s == null || s.channel == null) return null;
        return s.isReplay() ? replayOrigin : s.channel;
    }

    private void reloadFavoriteKeys() {
        favoriteKeys.clear();
        for (ChannelCatalog.Channel c : Favorites.load(this)) favoriteKeys.add(c.key);
    }

    private void toggleFavorite(ChannelCatalog.Channel c) {
        if (c.sources.isEmpty() && !favoriteKeys.contains(c.key)) { reportUnavailable(c); return; }
        int savedPos = lvStations != null ? lvStations.getFirstVisiblePosition() : 0;
        View firstChild = lvStations != null ? lvStations.getChildAt(0) : null;
        int savedTop = firstChild != null ? firstChild.getTop() : 0;
        focusedChannelKey = c.key;
        boolean added = Favorites.toggle(this, c);
        reloadFavoriteKeys();
        String msg = added ? "Đã thêm " + c.name + " vào yêu thích" : "Đã bỏ " + c.name + " khỏi yêu thích";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        announceStateChange("fav_" + c.key + "_" + added, msg, true);
        reloadData(edtSearch.getText().toString(), false);
        restoreListFocus(savedPos, savedTop, c.key);
    }

    private void reloadData(String query) { reloadData(query, true); }

    private void reloadData(String query, boolean announce) {
        if (query == null) query = "";
        if (!catalogReady && (mode == 0 || (aptvStations.isEmpty() && exclusiveStations.isEmpty()))) { toggleLoading(true, "Đang tải danh sách kênh..."); return; }
        List<ChannelCatalog.Channel> all = channelsOfMode(mode);

        // nhóm
        String wanted = prefs.getString("group_" + mode, "");
        List<String> groups = ChannelCatalog.groups(all);
        groupSpinnerUpdating = true;
        groupNames.clear();
        groupKeys.clear();
        groupNames.add("Tất cả nhóm (" + all.size() + ")");
        groupKeys.add("");
        int selected = 0;
        int favorites = 0;
        for (ChannelCatalog.Channel c : all) if (favoriteKeys.contains(c.key)) favorites++;
        if (favorites > 0) {
            groupNames.add(FAVORITES + " (" + favorites + ")");
            groupKeys.add(FAVORITES);
            if (FAVORITES.equals(wanted)) selected = groupNames.size() - 1;
        }
        List<ChannelCatalog.Channel> recentsOfMode = new ArrayList<>();
        for (ChannelCatalog.Channel rc : RecentChannels.load(this)) {
            if ((mode == 0) == rc.radio) recentsOfMode.add(rc);
        }
        if (!recentsOfMode.isEmpty()) {
            groupNames.add(RECENT + " (" + recentsOfMode.size() + ")");
            groupKeys.add(RECENT);
            if (RECENT.equals(wanted)) selected = groupNames.size() - 1;
        }
        for (String g : groups) {
            int n = 0;
            for (ChannelCatalog.Channel c : all) if (c.group.equals(g)) n++;
            groupNames.add(g + " (" + n + ")");
            groupKeys.add(g);
            if (g.equals(wanted)) selected = groupNames.size() - 1;
        }
        groupAdapter.notifyDataSetChanged();
        spinGroup.setSelection(selected, false);
        spinGroup.setVisibility(groupNames.size() > 2 ? View.VISIBLE : View.GONE);
        spinGroup.post(() -> groupSpinnerUpdating = false);
        String group = groupKeys.get(selected);

        List<ChannelCatalog.Channel> filtered = new ArrayList<>();
        if (RECENT.equals(group)) {
            for (ChannelCatalog.Channel c : recentsOfMode) {
                if (!query.trim().isEmpty() && !ChannelCatalog.matchesQuery(c, query)) continue;
                filtered.add(c);
            }
        } else {
            for (ChannelCatalog.Channel c : all) {
                if (FAVORITES.equals(group)) { if (!favoriteKeys.contains(c.key)) continue; }
                else if (!group.isEmpty() && !c.group.equals(group)) continue;
                if (!query.trim().isEmpty() && !ChannelCatalog.matchesQuery(c, query)) continue;
                filtered.add(c);
            }
        }
        toggleLoading(false, "");
        String label = mode == 0 ? " kênh radio" : " kênh truyền hình";
        renderList(filtered, announce ? "Đã tải " + filtered.size() + label : null);
        if (filtered.isEmpty()) toggleLoading(true, "APtv".equals(group) ? "Chưa có kênh APtv. Mở Tùy chọn khác, chọn Thêm danh sách APtv." : "Không có kênh phù hợp");
    }

    private void toggleLoading(boolean isLoading, String msg) {
        if (isLoading) {
            tvLoading.setText(msg);
            tvLoading.setVisibility(View.VISIBLE);
            lvStations.setVisibility(View.GONE);
        } else {
            tvLoading.setVisibility(View.GONE);
            lvStations.setVisibility(View.VISIBLE);
        }
    }

    private void renderList(List<ChannelCatalog.Channel> data, String msg) {
        stationList = data;
        listNames.clear();
        long now = System.currentTimeMillis();
        for (ChannelCatalog.Channel c : data) listNames.add(listLabel(c, now));
        listAdapter.notifyDataSetChanged();
        if (msg != null) speak(msg);
        loadNowPlaying(data);
    }

    // ===================== CHƯƠNG TRÌNH ĐANG PHÁT TRONG DANH SÁCH =====================

    /** "VOV1. Thời sự sáng. 06:00 – 06:28" when the schedule is known, otherwise just the name. */
    private String listLabel(ChannelCatalog.Channel c, long now) {
        if (c.sources.isEmpty()) return c.name + ", chưa có nguồn phát";
        EpgGuide.Programme p = currentProgramme(c, now);
        if (p == null) return c.name;
        SimpleDateFormat h = new SimpleDateFormat("HH:mm", Locale.US);
        h.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return c.name + ". " + p.getTitle() + ". " + h.format(new Date(p.getStart())) + " – " + h.format(new Date(p.getStop()));
    }

    private List<String> epgUrls(ChannelCatalog.Channel c) {
        List<String> urls = new ArrayList<>();
        if (("aptv".equals(c.origin) || "exclusive".equals(c.origin)) && c.epgUrls.isEmpty()) {
            urls.add(EpgRepository.defaultSource);
            return urls;
        }
        try { urls.addAll(OfficialEpg.INSTANCE.sources(c.name, c.epgId, OfficialEpg.INSTANCE.day(System.currentTimeMillis()))); } catch (Exception ignored) {}
        urls.addAll(c.epgUrls);
        urls.add(EpgRepository.defaultSource);
        return new ArrayList<>(new LinkedHashSet<>(urls));
    }

    private EpgGuide.Programme currentProgramme(ChannelCatalog.Channel c, long now) {
        for (String url : epgUrls(c)) {
            EpgRepository.Snapshot snap = nowSnapshots.get(url);
            if (snap == null) continue;
            EpgGuide.Programme p = snap.getGuide().current(c.epgId, c.name, now);
            if (p != null) return p;
        }
        return null;
    }

    /** Loads the schedules needed by the channels on screen using EpgLoadPolicy (OfficialEpg first, 60s retry on failure). */
    private void loadNowPlaying(List<ChannelCatalog.Channel> channels) {
        if (nowRepo == null) return;
        long now = System.currentTimeMillis();
        Set<String> wanted = new LinkedHashSet<>();
        for (ChannelCatalog.Channel c : channels) wanted.addAll(epgUrls(c));
        for (ChannelCatalog.Channel c : channels) wanted.addAll(c.epgUrls);
        wanted.add(EpgRepository.defaultSource);
        List<String> prioritized = EpgLoadPolicy.INSTANCE.prioritize(new ArrayList<>(wanted));
        for (final String url : prioritized) {
            Long at = nowRequested.get(url);
            if (!EpgLoadPolicy.INSTANCE.shouldRetry(now, at, nowSnapshots.get(url))) continue;
            nowRequested.put(url, now);
            epgPool.execute(() -> {
                try {
                    EpgRepository.Snapshot snap = nowRepo.load(url, false);
                    if (snap.getGuide().getProgrammes().isEmpty()) return;
                    nowSnapshots.put(url, snap);
                    labelHandler.removeCallbacks(labelRefresh);
                    labelHandler.postDelayed(labelRefresh, 700);
                } catch (Throwable t) {
                    RadioDiagnostics.log("EpgFetch", "Failed " + url);
                }
            });
        }
    }

    /** Ghim tiêu điểm thông minh: cập nhật nhãn chương trình tại chỗ trên các hàng đang hiển thị để TalkBack không bị nhảy về đầu danh sách. */
    private void refreshLabels() {
        if (stationList == null || listAdapter == null || lvStations == null) return;
        long now = System.currentTimeMillis();
        boolean changed = false;
        int first = lvStations.getFirstVisiblePosition();
        int last = lvStations.getLastVisiblePosition();
        for (int i = 0; i < stationList.size() && i < listNames.size(); i++) {
            String label = listLabel(stationList.get(i), now);
            if (!label.equals(listNames.get(i))) {
                listNames.set(i, label);
                changed = true;
                if (i >= first && i <= last) {
                    View child = lvStations.getChildAt(i - first);
                    if (child instanceof TextView) {
                        ((TextView) child).setText(label);
                    }
                }
            }
        }
        if (changed && !hasListAccessibilityFocus()) {
            View topView = lvStations.getChildAt(0);
            int topOffset = topView != null ? topView.getTop() : 0;
            listAdapter.notifyDataSetChanged();
            lvStations.setSelectionFromTop(first, topOffset);
        }
    }

    private boolean hasListAccessibilityFocus() {
        if (lvStations == null) return false;
        for (int i = 0; i < lvStations.getChildCount(); i++) {
            View child = lvStations.getChildAt(i);
            if (child != null && child.isAccessibilityFocused()) return true;
        }
        return false;
    }

    private void restoreListFocus(int firstPos, int topOffset, String targetKey) {
        if (lvStations == null) return;
        lvStations.post(() -> {
            if (isFinishing() || lvStations == null) return;
            if (firstPos >= 0 && firstPos < stationList.size()) {
                lvStations.setSelectionFromTop(firstPos, topOffset);
            }
            if (targetKey == null || targetKey.isEmpty()) return;
            lvStations.post(() -> {
                if (isFinishing() || lvStations == null) return;
                for (int i = 0; i < lvStations.getChildCount(); i++) {
                    View child = lvStations.getChildAt(i);
                    if (child != null && targetKey.equals(child.getTag())) {
                        child.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                        break;
                    }
                }
            });
        });
    }

    // ===================== MENU KÊNH =====================

    private void showChannelMenu(final ChannelCatalog.Channel c, final int position) {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        if (c.sources.size() > 1) { labels.add("Chọn server"); actions.add(() -> showServerDialog(c, position)); }
        if (!c.sources.isEmpty()) { labels.add("Phát"); actions.add(() -> { currentStationIndex = position; showPlayerDialog(true); }); }
        if (supportsEpg(c)) { labels.add("Lịch phát sóng"); actions.add(() -> showEpg(c)); }
        if (!c.sources.isEmpty()) { labels.add("Hẹn giờ ghi âm"); actions.add(() -> showManualPlanDialog(c)); }
        if (!c.sources.isEmpty() || favoriteKeys.contains(c.key)) {
            labels.add(favoriteKeys.contains(c.key) ? "Bỏ khỏi yêu thích" : "Thêm vào yêu thích"); actions.add(() -> toggleFavorite(c));
        }
        boolean userOwned = "aptv".equals(c.origin) || "exclusive".equals(c.origin) || "custom".equals(c.origin);
        if (userOwned) { labels.add("Sửa kênh"); actions.add(() -> showEditStationDialog(c)); }
        if (!"aptv".equals(c.origin) && !"exclusive".equals(c.origin)) { labels.add("Thêm nguồn cho kênh này"); actions.add(() -> showAddDialog(c.name)); }
        labels.add("Xóa kênh"); actions.add(() -> confirmDeleteStation(c, position));
        appearance.showCardListDialog(host, c.name, labels.toArray(new String[0]),
                (d, which) -> actions.get(which).run(), null, null, "Đóng");
    }

    private void showServerDialog(final ChannelCatalog.Channel c, final int position) {
        final ChannelCatalog.Channel ordered = engine.ordered(c);
        RadioSession s = engine.hasListening() ? engine.listening() : null;
        String playingUrl = s != null && s.channel != null && s.channel.key.equals(c.key) && s.source() != null ? s.source().url : null;
        String[] items = new String[ordered.sources.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = "Server " + (i + 1) + (ordered.sources.get(i).url.equals(playingUrl) ? " (đang phát)" : "");
        }
        appearance.showCardListDialog(host, "Chọn server: " + c.name, items, (d, which) -> {
            ChannelCatalog.Source chosen = ordered.sources.get(which);
            engine.choose(c, chosen.url);
            RadioSession cur = engine.hasListening() ? engine.listening() : null;
            if (cur != null && cur.channel != null && cur.channel.key.equals(c.key)) {
                int at = indexOfUrl(cur.channel, chosen.url);
                spokenIndex = at < 0 ? 0 : at;
                cur.switchTo(spokenIndex);
            } else {
                currentStationIndex = position;
                showPlayerDialog(true);
            }
        }, null, null, "Quay lại");
    }

    private static int indexOfUrl(ChannelCatalog.Channel c, String url) {
        for (int i = 0; i < c.sources.size(); i++) if (c.sources.get(i).url.equals(url)) return i;
        return -1;
    }

    /** The channel whose schedule the player's "Lịch phát sóng" opens (for a replay: the channel it came from). */
    private ChannelCatalog.Channel replayOrigin;

    private void showEpg(final ChannelCatalog.Channel c) {
        List<String> urls = new ArrayList<>(c.epgUrls);
        urls.add(EpgRepository.defaultSource);
        List<String> distinct = new ArrayList<>(new LinkedHashSet<>(urls));
        EpgDialog.INSTANCE.show(host, c.name, c.epgId, distinct, appearance.dialogBuilder(host, "Lịch phát sóng: " + c.name), p -> {
            confirmProgrammePlan(c, p);
            return Unit.INSTANCE;
        }, p -> {
            playReplay(c, p);
            return Unit.INSTANCE;
        }, (p, autoTune) -> {
            if (autoTune && c.sources.isEmpty()) { reportUnavailable(c); return Unit.INSTANCE; }
            ProgrammeReminders.Reminder r = ProgrammeReminders.add(this, c, p, autoTune);
            String msg = "Đã đặt nhắc trước 5 phút: " + r.label();
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            announceStateChange("rem_" + r.id, msg, true);
            return Unit.INSTANCE;
        });
    }

    /** Looks up the station's recording of a past programme and plays it in the player. */
    private void playReplay(final ChannelCatalog.Channel c, final EpgGuide.Programme p) {
        Toast.makeText(this, "Đang mở bản nghe lại…", Toast.LENGTH_SHORT).show();
        background.execute(() -> {
            List<String> urls;
            try { urls = Replay.resolve(p); } catch (Exception e) { urls = new ArrayList<>(); }
            final List<String> found = urls;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (found.isEmpty()) {
                    Toast.makeText(this, "Chưa có bản nghe lại cho chương trình này", Toast.LENGTH_LONG).show();
                    speak("Chưa có bản nghe lại cho chương trình này");
                    return;
                }
                List<ChannelCatalog.Source> sources = new ArrayList<>();
                for (String u : found) sources.add(new ChannelCatalog.Source(u, "Nghe lại", new java.util.HashMap<>(), ""));
                ChannelCatalog.Channel replay = new ChannelCatalog.Channel(RadioSession.REPLAY + c.key + ":" + p.getStart(), p.getTitle(), true, c.group,
                        sources, c.epgId, c.epgUrls, "replay");
                replayOrigin = c;
                if (playerDlg == null || !playerDlg.isShowing()) showPlayerDialog(false);
                RadioSession s = engine.listening();
                s.setVolume(1.0f);
                s.setVideo(false);
                spokenKey = replay.key;
                spokenFailure = false;
                engine.play(replay, 0);
            });
        });
    }
    // ===================== HẸN GIỜ GHI ÂM =====================

    private static final long BEFORE = 60_000, AFTER = 120_000;

    private void confirmProgrammePlan(final ChannelCatalog.Channel c, final EpgGuide.Programme p) {
        if (c.sources.isEmpty()) { reportUnavailable(c); return; }
        long now = System.currentTimeMillis();
        final long start = Math.max(p.getStart() - BEFORE, now);
        final long stop = p.getStop() + AFTER;
        SimpleDateFormat f = new SimpleDateFormat("HH:mm dd/MM", Locale.US);
        SimpleDateFormat h = new SimpleDateFormat("HH:mm", Locale.US);
        String msg = "Ghi âm \"" + p.getTitle() + "\" trên " + c.name + " từ " + f.format(new Date(start)) + " đến " + h.format(new Date(stop))
                + ".\nGhi sớm 1 phút và thêm 2 phút sau để không bị hụt đầu, hụt cuối."
                + (p.getStart() <= now ? "\nChương trình đang phát nên sẽ bắt đầu ghi ngay." : "");
        appearance.showStyled(appearance.dialogBuilder(host, "Hẹn ghi âm chương trình")
                .setMessage(msg)
                .setPositiveButton("Hẹn ghi âm", (d, w) -> addPlan(c, p.getTitle(), start, stop))
                .setNegativeButton("Hủy", null));
    }

    private void showManualPlanDialog(final ChannelCatalog.Channel c) {
        LinearLayout box = appearance.dialogContainer();
        box.addView(appearance.sectionLabel("Giờ bắt đầu"));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        Calendar now = Calendar.getInstance();
        now.add(Calendar.MINUTE, 1);
        final NumberPicker hour = new NumberPicker(this);
        hour.setMinValue(0); hour.setMaxValue(23); hour.setValue(now.get(Calendar.HOUR_OF_DAY));
        hour.setContentDescription("Giờ bắt đầu");
        final NumberPicker minute = new NumberPicker(this);
        minute.setMinValue(0); minute.setMaxValue(59); minute.setValue(now.get(Calendar.MINUTE));
        minute.setContentDescription("Phút bắt đầu");
        TextView colon = new TextView(this); colon.setText(" : "); colon.setTextSize(18); colon.setTextColor(appearance.ink);
        row.addView(hour); row.addView(colon); row.addView(minute);
        box.addView(row);
        box.addView(appearance.sectionLabel("Thời lượng ghi (phút)"));
        final String[] durations = new String[60];
        for (int i = 0; i < durations.length; i++) durations[i] = String.valueOf((i + 1) * 5);
        final NumberPicker duration = new NumberPicker(this);
        duration.setMinValue(0); duration.setMaxValue(durations.length - 1); duration.setDisplayedValues(durations); duration.setValue(5);
        duration.setContentDescription("Thời lượng ghi, phút");
        box.addView(duration);
        final EditText title = new EditText(this);
        title.setHint("Tên chương trình (không bắt buộc)");
        appearance.input(title);
        box.addView(title);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(appearance.background);
        sv.addView(box);
        appearance.showStyled(appearance.dialogBuilder(host, "Hẹn giờ ghi âm: " + c.name)
                .setView(sv)
                .setPositiveButton("Hẹn ghi âm", (d, w) -> {
                    Calendar s = Calendar.getInstance();
                    s.set(Calendar.HOUR_OF_DAY, hour.getValue());
                    s.set(Calendar.MINUTE, minute.getValue());
                    s.set(Calendar.SECOND, 0);
                    s.set(Calendar.MILLISECOND, 0);
                    long nowMs = System.currentTimeMillis();
                    // giờ đã qua quá 1 phút: hiểu là ngày mai
                    if (s.getTimeInMillis() < nowMs - 60_000) s.add(Calendar.DAY_OF_MONTH, 1);
                    long start = Math.max(s.getTimeInMillis(), nowMs);
                    long stop = s.getTimeInMillis() + (duration.getValue() + 1) * 5L * 60_000L;
                    addPlan(c, title.getText().toString(), start, stop);
                })
                .setNegativeButton("Hủy", null));
    }

    private void addPlan(ChannelCatalog.Channel c, String title, long start, long stop) {
        if (c.sources.isEmpty()) { reportUnavailable(c); return; }
        RecordPlans.Plan clash = RecordPlans.overlapping(this, c, start, stop);
        if (clash != null) {
            Toast.makeText(this, "Đã có lịch ghi trùng giờ: " + clash.label(), Toast.LENGTH_LONG).show();
            return;
        }
        RecordPlans.Plan p = RecordPlans.add(this, c, title, start, stop);
        if (p == null) { Toast.makeText(this, "Giờ này đã qua", Toast.LENGTH_SHORT).show(); return; }
        String msg = "Đã hẹn ghi âm " + p.label();
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        speak(msg);
        askNotificationPermission();
        if (!RecordPlans.exactAllowed(this)) {
            appearance.showStyled(appearance.dialogBuilder(host, "Cần quyền báo thức chính xác")
                    .setMessage("Để ghi âm đúng giờ khi màn hình tắt, hãy bật \"Báo thức và lời nhắc\" cho ứng dụng này.")
                    .setPositiveButton("Mở cài đặt", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            Toast.makeText(this, "Không mở được cài đặt", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Để sau", null));
        }
    }

    private void showPlansDialog() {
        final List<RecordPlans.Plan> plans = RecordPlans.load(this);
        if (plans.isEmpty()) {
            appearance.showStyled(appearance.dialogBuilder(host, "Lịch hẹn ghi âm")
                    .setMessage("Chưa có lịch hẹn nào. Nhấn giữ một kênh và chọn Hẹn giờ ghi âm, hoặc mở Lịch phát sóng rồi chọn một chương trình.")
                    .setPositiveButton("Đóng", null));
            return;
        }
        String[] items = new String[plans.size()];
        for (int i = 0; i < items.length; i++) items[i] = (engine.isRunning(plans.get(i).id) ? "Đang ghi: " : "") + plans.get(i).label();
        appearance.showCardListDialog(host, "Lịch hẹn ghi âm", items, (d, which) -> {
            final RecordPlans.Plan p = plans.get(which);
            boolean running = engine.isRunning(p.id);
            appearance.showStyled(appearance.dialogBuilder(host, p.channel.name)
                    .setMessage(p.label())
                    .setPositiveButton(running ? "Dừng ghi và lưu" : "Hủy lịch này", (d2, w2) -> {
                        if (running) engine.finishPlan(p.id);
                        else RecordPlans.remove(this, p.id);
                        Toast.makeText(this, running ? "Đã dừng ghi, đang lưu" : "Đã hủy lịch", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Quay lại", null));
        }, null, null, "Đóng");
    }

    private void showRecordingsDialog() {
        background.execute(() -> {
            final List<Recordings.Item> items = Recordings.list(this);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (items.isEmpty()) {
                    appearance.showStyled(appearance.dialogBuilder(host, "Bản ghi âm").setMessage("Chưa có bản ghi âm nào.").setPositiveButton("Đóng", null));
                    return;
                }
                String[] labels = new String[items.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = items.get(i).toString();
                boolean hasFm = PluginHostBridge.isFeatureInstalled(this, "meridian_file_manager");
                appearance.showCardListDialog(
                        host,
                        "Bản ghi âm (" + items.size() + ")",
                        labels,
                        (d, which) -> showRecordingActions(items.get(which)),
                        hasFm ? "Mở Quản lý tệp Meridian" : null,
                        hasFm ? (d, w) -> {
                            PluginHostBridge.executePluginCommand(this, "meridian_file_manager", "open_file_manager");
                            speak("Đang mở thư mục bản ghi trong Quản lý tệp Meridian");
                        } : null,
                        "Đóng");
            });
        });
    }

    private void showRecordingActions(final Recordings.Item item) {
        final boolean hasRecorder = PluginHostBridge.isFeatureInstalled(this, "meridian_recorder");
        final boolean hasFileMgr = PluginHostBridge.isFeatureInstalled(this, "meridian_file_manager");
        final List<String> opts = new ArrayList<>();
        opts.add("Nghe");
        opts.add("Chia sẻ");
        if (hasRecorder) opts.add("Biên tập trong Meridian Recorder");
        if (hasFileMgr) opts.add("Mở trong Quản lý tệp Meridian");
        opts.add("Xóa");
        appearance.showCardListDialog(host, item.name, opts.toArray(new String[0]), (d, which) -> {
            String chosen = opts.get(which);
            if ("Xóa".equals(chosen)) {
                appearance.showStyled(appearance.dialogBuilder(host, "Xóa bản ghi âm")
                        .setMessage("Xóa \"" + item.name + "\"? Không thể khôi phục.")
                        .setPositiveButton("Xóa", (d2, w2) -> {
                            boolean ok = Recordings.delete(this, item);
                            Toast.makeText(this, ok ? "Đã xóa bản ghi âm" : "Không xóa được", Toast.LENGTH_SHORT).show();
                            if (ok) announceStateChange("del_" + item.name, "Đã xóa " + item.name, true);
                        })
                        .setNegativeButton("Hủy", null));
                return;
            }
            if ("Mở trong Quản lý tệp Meridian".equals(chosen)) {
                PluginHostBridge.executePluginCommand(this, "meridian_file_manager", "open_file_manager");
                speak("Đã mở Quản lý tệp Meridian. Tệp nằm trong Music, Radio ghi âm.");
                return;
            }
            if ("Biên tập trong Meridian Recorder".equals(chosen)) {
                boolean opened = PluginHostBridge.launchProxyActivity(
                        this, "meridian_recorder", "vn.ghiam.cuocgoi.MainActivity", null, false);
                Toast.makeText(this, opened
                        ? "Đã mở Meridian Recorder để cắt đoạn, lọc nhiễu hoặc khóa PIN."
                        : "Không mở được Meridian Recorder.", Toast.LENGTH_LONG).show();
                return;
            }
            Uri uri;
            try { uri = Recordings.shareUri(this, item); }
            catch (Exception e) { uri = null; }
            if (uri == null) { Toast.makeText(this, "Không mở được tệp", Toast.LENGTH_SHORT).show(); return; }
            if ("Nghe".equals(chosen)) {
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "audio/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(i); } catch (ActivityNotFoundException e) { Toast.makeText(this, "Không có ứng dụng nghe nhạc", Toast.LENGTH_SHORT).show(); }
            } else if ("Chia sẻ".equals(chosen)) {
                Intent i = new Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Chia sẻ bản ghi âm"));
            }
        }, null, null, "Đóng");
    }

    // ===================== THÊM / SỬA / XÓA KÊNH =====================

    /** presetName != null: adds another source to an existing channel (same name = same channel). */
    private void showAddDialog(final String presetName) {
        final boolean radio = mode == 0;
        LinearLayout layout = appearance.dialogContainer();
        final EditText edtName = new EditText(this);
        edtName.setHint(radio ? "Tên kênh (VD: VOV1)" : "Tên kênh (VD: VTV1)");
        if (presetName != null) edtName.setText(presetName);
        appearance.input(edtName);
        final EditText edtUrl = new EditText(this);
        edtUrl.setHint("Link kênh (.m3u8, .mp3...)");
        edtUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        appearance.input(edtUrl);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.bottomMargin = appearance.dp(10);
        layout.addView(edtName, nameLp);
        layout.addView(edtUrl);
        appearance.showStyled(appearance.dialogBuilder(host, presetName == null ? "Thêm kênh của tôi" : "Thêm nguồn cho " + presetName)
                .setView(layout)
                .setPositiveButton("Lưu", (dialog, which) -> {
                    String n = edtName.getText().toString().trim();
                    String u = edtUrl.getText().toString().trim();
                    if (ExcludedRadioChannels.contains(n, radio)) {
                        Toast.makeText(this, "Kênh này không còn trong danh mục", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!n.isEmpty() && !u.isEmpty()) {
                        (radio ? customRadio : customStations).add(new Station(n, u));
                        saveStations(radio ? "custom_radio" : "custom_stations", radio ? customRadio : customStations);
                        hiddenKeys.remove(ChannelCatalog.key(n, radio));
                        saveHidden();
                        Toast.makeText(this, presetName == null ? "Đã thêm kênh" : "Đã thêm nguồn", Toast.LENGTH_SHORT).show();
                        reloadData(edtSearch.getText().toString(), false);
                    } else Toast.makeText(this, "Vui lòng nhập đủ", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Hủy", null));
    }

    private void showAddAptvDialog() {
        LinearLayout layout = appearance.dialogContainer();
        final EditText edtUrl = new EditText(this);
        edtUrl.setHint("Dán đường liên kết API APtv (danh sách kênh)");
        appearance.input(edtUrl);
        layout.addView(edtUrl);
        appearance.showStyled(appearance.dialogBuilder(host, "Thêm nguồn APtv")
                .setView(layout)
                .setPositiveButton("Lưu", (dialog, which) -> {
                    final String u = edtUrl.getText().toString().trim();
                    if (u.isEmpty()) { Toast.makeText(this, "Vui lòng nhập đường liên kết", Toast.LENGTH_SHORT).show(); return; }
                    Toast.makeText(this, "Đang tải danh sách kênh APtv...", Toast.LENGTH_SHORT).show();
                    background.execute(() -> {
                        String body = "";
                        try { body = PublicHttp.INSTANCE.text(u, null, null); } catch (Exception ignored) {}
                        final List<Station> parsed = parseM3uPlaylist(body);
                        final boolean failed = body.isEmpty();
                        runOnUiThread(() -> {
                            if (failed) { Toast.makeText(this, "Lỗi tải liên kết APtv", Toast.LENGTH_SHORT).show(); return; }
                            if (parsed.isEmpty()) { Toast.makeText(this, "Không tìm thấy kênh nào trong liên kết này", Toast.LENGTH_SHORT).show(); return; }
                            aptvStations.clear();
                            aptvStations.addAll(parsed);
                            saveStations("aptv_stations", aptvStations);
                            Toast.makeText(this, "Đã cập nhật " + parsed.size() + " kênh APtv", Toast.LENGTH_SHORT).show();
                            if (mode == 1) reloadData(edtSearch.getText().toString(), false);
                        });
                    });
                })
                .setNegativeButton("Hủy", null));
    }


    private void showExclusivePasswordDialog() {
        LinearLayout layout = appearance.dialogContainer();
        final EditText edtPass = new EditText(this);
        edtPass.setHint("Nhập mật khẩu mở Kênh độc quyền");
        edtPass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        appearance.input(edtPass);
        layout.addView(edtPass);

        AlertDialog.Builder builder = appearance.dialogBuilder(host, "Mở khóa Kênh độc quyền")
                .setView(layout)
                .setPositiveButton("OK", (dialog, which) -> {
                    final String pass = edtPass.getText().toString().trim();
                    if (pass.isEmpty()) {
                        Toast.makeText(this, "Vui lòng nhập mật khẩu", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    final String url = ExclusivePlaylistVault.decryptUrl(pass);
                    if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                        Toast.makeText(this, "Mật khẩu không đúng", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(this, "Đang tải danh sách kênh độc quyền...", Toast.LENGTH_SHORT).show();
                    background.execute(() -> {
                        String body = "";
                        try { body = PublicHttp.INSTANCE.text(url, null, null); } catch (Exception ignored) {}
                        final List<Station> parsed = RadioPlaylistPolicy.parseExclusivePlaylist(body);
                        final boolean failed = body.isEmpty();
                        runOnUiThread(() -> {
                            if (failed) {
                                Toast.makeText(this, "Không tải được danh sách kênh độc quyền", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            if (parsed.isEmpty()) {
                                Toast.makeText(this, "Không tìm thấy kênh nào trong danh sách", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            exclusiveStations.clear();
                            exclusiveStations.addAll(parsed);
                            saveStations("exclusive_stations", exclusiveStations);
                            editor.putInt("view_mode", 1)
                                    .putString("group_1", EXCLUSIVE_GROUP)
                                    .apply();
                            mode = 1;
                            updateTabs();
                            edtSearch.setText("");
                            reloadData("", true);
                            Toast.makeText(this, "Đã mở " + parsed.size() + " kênh trong mục " + EXCLUSIVE_GROUP, Toast.LENGTH_LONG).show();
                        });
                    });
                })
                .setNegativeButton("Hủy", null);
        appearance.showStyled(builder);
    }

    private void confirmLockExclusiveChannels() {
        if (exclusiveStations.isEmpty()) return;
        appearance.showStyled(appearance.dialogBuilder(host, "Khóa & xóa kênh")
                .setMessage("Xóa các kênh độc quyền đã mở khỏi thiết bị này?")
                .setPositiveButton("Khóa & xóa kênh", (dialog, which) -> {
                    exclusiveStations.clear();
                    saveStations("exclusive_stations", exclusiveStations);
                    if (EXCLUSIVE_GROUP.equals(prefs.getString("group_1", ""))) {
                        editor.putString("group_1", "").apply();
                    }
                    Toast.makeText(this, "Đã khóa và xóa danh sách kênh độc quyền", Toast.LENGTH_SHORT).show();
                    reloadData(edtSearch.getText().toString(), false);
                })
                .setNegativeButton("Hủy", null));
    }

    static List<Station> parseM3uPlaylist(String content) {
        return RadioPlaylistPolicy.parseM3uPlaylist(content);
    }

    private void confirmDeleteStation(final ChannelCatalog.Channel c, final int position) {
        appearance.showStyled(appearance.dialogBuilder(host, "Xóa kênh")
                .setMessage("Bạn có muốn xóa kênh \"" + c.name + "\" không? Có thể hiện lại trong Tùy chọn khác, mục Hiện lại kênh đã xóa.")
                .setPositiveButton("Xóa", (dialog, which) -> deleteStation(c, position))
                .setNegativeButton("Hủy", null));
    }

    private void deleteStation(ChannelCatalog.Channel c, int position) {
        if ("exclusive".equals(c.origin)) {
            String url = c.sources.get(0).url;
            for (int i = 0; i < exclusiveStations.size(); i++) {
                Station s = exclusiveStations.get(i);
                if (s.url.equals(url) && s.name.equals(c.name)) { exclusiveStations.remove(i); break; }
            }
            saveStations("exclusive_stations", exclusiveStations);
        } else if ("aptv".equals(c.origin)) {
            String url = c.sources.get(0).url;
            for (int i = 0; i < aptvStations.size(); i++) {
                Station s = aptvStations.get(i);
                if (s.url.equals(url) && s.name.equals(c.name)) { aptvStations.remove(i); break; }
            }
            saveStations("aptv_stations", aptvStations);
        } else {
            boolean radio = mode == 0;
            List<Station> own = radio ? customRadio : customStations;
            boolean removedOwn = false;
            for (int i = own.size() - 1; i >= 0; i--) {
                if (ChannelCatalog.key(own.get(i).name, radio).equals(c.key)) { own.remove(i); removedOwn = true; }
            }
            if (removedOwn) saveStations(radio ? "custom_radio" : "custom_stations", own);
            if (!"custom".equals(c.origin) || !removedOwn) { hiddenKeys.add(c.key); saveHidden(); }
        }
        if (position < stationList.size()) {
            stationList.remove(position);
            listNames.remove(position);
            listAdapter.notifyDataSetChanged();
        }
        Toast.makeText(this, "Đã xóa kênh", Toast.LENGTH_SHORT).show();
        speak("Đã xóa " + c.name);
    }

    private void showEditStationDialog(final ChannelCatalog.Channel c) {
        final boolean aptv = "aptv".equals(c.origin);
        final boolean exclusive = "exclusive".equals(c.origin);
        final boolean radio = mode == 0;
        final List<Station> own = exclusive ? exclusiveStations : aptv ? aptvStations : radio ? customRadio : customStations;
        Station found = null;
        for (Station s : own) {
            boolean match = (aptv || exclusive) ? s.url.equals(c.sources.get(0).url) && s.name.equals(c.name) : ChannelCatalog.key(s.name, radio).equals(c.key);
            if (match) { found = s; break; }
        }
        if (found == null) { Toast.makeText(this, "Kênh này lấy từ danh sách chung, hãy dùng Thêm nguồn", Toast.LENGTH_SHORT).show(); return; }
        final Station target = found;
        LinearLayout layout = appearance.dialogContainer();
        final EditText edtName = new EditText(this);
        edtName.setHint("Tên kênh");
        edtName.setText(target.name);
        appearance.input(edtName);
        final EditText edtUrl = new EditText(this);
        edtUrl.setHint("Link kênh (.m3u8, .mp3...)");
        edtUrl.setText(target.url);
        appearance.input(edtUrl);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.bottomMargin = appearance.dp(10);
        layout.addView(edtName, nameLp);
        layout.addView(edtUrl);
        appearance.showStyled(appearance.dialogBuilder(host, "Sửa kênh")
                .setView(layout)
                .setPositiveButton("Lưu", (dialog, which) -> {
                    String newName = edtName.getText().toString().trim();
                    String newUrl = edtUrl.getText().toString().trim();
                    if (newName.isEmpty() || newUrl.isEmpty()) { Toast.makeText(this, "Vui lòng nhập đủ", Toast.LENGTH_SHORT).show(); return; }
                    if (ExcludedRadioChannels.contains(newName, radio)) {
                        Toast.makeText(this, "Kênh này không còn trong danh mục", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    target.name = newName;
                    target.url = newUrl;
                    saveStations(exclusive ? "exclusive_stations" : aptv ? "aptv_stations" : radio ? "custom_radio" : "custom_stations", own);
                    reloadData(edtSearch.getText().toString(), false);
                    Toast.makeText(this, "Đã lưu kênh", Toast.LENGTH_SHORT).show();
                    speak("Đã lưu " + newName);
                })
                .setNegativeButton("Hủy", null));
    }

    // ===================== LƯU TRỮ =====================

    private void loadStations(String key, List<Station> into) {
        into.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                String name = obj.getString("name");
                if (ExcludedRadioChannels.contains(name, "custom_radio".equals(key))) continue;
                into.add(new Station(name, obj.getString("url")));
            }
        } catch (Exception ignored) {}
    }

    private static JSONArray stationsJson(List<Station> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Station s : list) arr.put(new JSONObject().put("name", s.name).put("url", s.url));
        } catch (Exception ignored) {}
        return arr;
    }

    private void saveStations(String key, List<Station> list) {
        editor.putString(key, stationsJson(list).toString()).apply();
    }

    private void loadHidden() {
        hiddenRadioUrls.clear();
        hiddenKeys.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString("hidden_radio_urls", "[]"));
            for (int i = 0; i < arr.length(); i++) hiddenRadioUrls.add(arr.getString(i));
            JSONArray keys = new JSONArray(prefs.getString("hidden_channel_keys", "[]"));
            for (int i = 0; i < keys.length(); i++) hiddenKeys.add(ChannelCatalog.migrateKey(keys.getString(i)));
        } catch (Exception ignored) {}
    }

    private void saveHidden() {
        JSONArray urls = new JSONArray();
        for (String u : hiddenRadioUrls) urls.put(u);
        JSONArray keys = new JSONArray();
        for (String k : hiddenKeys) keys.put(k);
        editor.putString("hidden_radio_urls", urls.toString()).putString("hidden_channel_keys", keys.toString()).apply();
    }

    /** Bản cũ tự thêm VTV1–VTV10 bằng link có mã hết hạn; các link đó không còn phát được nên bỏ đi một lần. */
    private void migrateFromOldVersion() {
        if (prefs.getBoolean("migrated_v2", false)) return;
        boolean changed = false;
        for (int i = customStations.size() - 1; i >= 0; i--) {
            if (isExpiredSeed(customStations.get(i).url)) { customStations.remove(i); changed = true; }
        }
        if (changed) saveStations("custom_stations", customStations);
        editor.putBoolean("migrated_v2", true).apply();
    }

    static boolean isExpiredSeed(String url) {
        return RadioPlaylistPolicy.isExpiredSeed(url);
    }

    // ===================== TÙY CHỌN KHÁC =====================

    private void showOtherOptionsMenu() {
        final String[] items = {
                "Bóng đá trực tiếp",
                "Nghe lại & Podcast VOV/VOH",
                "Hỏi AI lịch phát sóng",
                "Bản ghi âm",
                "Lịch hẹn ghi âm",
                "Báo thức & Nhắc lịch",
                "Nhập mật khẩu mở kênh độc quyền",
                "Quản lý kênh",
                "Thoát"
        };
        appearance.showCardListDialog(host, "Tùy chọn khác", items, (dialog, which) -> {
            switch (which) {
                case 0: showFootballDialog(); break;
                case 1: showFeaturedReplayDialog(); break;
                case 2: showAiEpgQuestionDialog(); break;
                case 3: showRecordingsDialog(); break;
                case 4: showPlansDialog(); break;
                case 5: showAlarmsAndRemindersDialog(); break;
                case 6: showExclusivePasswordDialog(); break;
                case 7: showChannelManagementDialog(); break;
                default: finish();
            }
        }, null, null, "Đóng");
    }

    private void showAlarmsAndRemindersDialog() {
        final String[] items = {
                "Báo thức bằng Radio",
                "Nhắc lịch chương trình"
        };
        appearance.showCardListDialog(host, "Báo thức & Nhắc lịch", items, (dialog, which) -> {
            if (which == 0) showRadioAlarmsDialog();
            else showProgrammeRemindersDialog();
        }, null, null, "Quay lại");
    }

    private void showChannelManagementDialog() {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        labels.add("Thêm kênh mới");
        actions.add(() -> showAddDialog(null));
        labels.add("Nhập mật khẩu mở kênh độc quyền");
        actions.add(this::showExclusivePasswordDialog);
        if (!exclusiveStations.isEmpty()) {
            labels.add("Khóa & xóa kênh");
            actions.add(this::confirmLockExclusiveChannels);
        }
        labels.add("Thêm danh sách APtv");
        actions.add(this::showAddAptvDialog);
        labels.add("Làm mới danh sách kênh");
        actions.add(() -> {
            loadCatalog(true);
            Toast.makeText(this, "Đang làm mới danh sách kênh...", Toast.LENGTH_SHORT).show();
        });
        if (!hiddenKeys.isEmpty() || !hiddenRadioUrls.isEmpty()) {
            labels.add("Hiện lại kênh đã xóa");
            actions.add(this::confirmUnhide);
        }
        labels.add("Xuất dữ liệu");
        actions.add(this::startExportData);
        labels.add("Nhập dữ liệu");
        actions.add(this::startImportData);
        labels.add("Xóa tất cả kênh trong nhóm này");
        actions.add(this::confirmDeleteAllInCurrentGroup);
        appearance.showCardListDialog(host, "Quản lý kênh", labels.toArray(new String[0]),
                (dialog, which) -> actions.get(which).run(), null, null, "Quay lại");
    }

    private void confirmUnhide() {
        int n = hiddenKeys.size() + hiddenRadioUrls.size();
        if (n == 0) { Toast.makeText(this, "Không có kênh nào đã xóa", Toast.LENGTH_SHORT).show(); return; }
        appearance.showStyled(appearance.dialogBuilder(host, "Hiện lại kênh đã xóa")
                .setMessage("Hiện lại " + n + " kênh đã xóa khỏi danh sách chung?")
                .setPositiveButton("Hiện lại", (d, w) -> {
                    hiddenKeys.clear();
                    hiddenRadioUrls.clear();
                    saveHidden();
                    loadCatalog(false);
                    reloadData(edtSearch.getText().toString());
                })
                .setNegativeButton("Hủy", null));
    }

    private void startExportData() {
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "radio_app_backup.json");
            startActivityForResult(intent, REQ_EXPORT_DATA);
        } catch (Exception e) {
            Toast.makeText(this, "Không thể mở hộp thoại xuất dữ liệu", Toast.LENGTH_SHORT).show();
        }
    }

    private void startImportData() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_IMPORT_DATA);
        } catch (Exception e) {
            Toast.makeText(this, "Không thể mở hộp thoại nhập dữ liệu", Toast.LENGTH_SHORT).show();
        }
    }

    private void exportDataToUri(final Uri uri) {
        final String content;
        try {
            JSONObject root = new JSONObject();
            root.put("custom_stations", stationsJson(customStations));
            root.put("custom_radio", stationsJson(customRadio));
            root.put("aptv_stations", stationsJson(aptvStations));
            root.put("exclusive_stations", stationsJson(exclusiveStations));
            JSONArray hiddenArr = new JSONArray();
            for (String u : hiddenRadioUrls) hiddenArr.put(u);
            root.put("hidden_radio_urls", hiddenArr);
            JSONArray keys = new JSONArray();
            for (String k : hiddenKeys) keys.put(k);
            root.put("hidden_channel_keys", keys);
            content = root.toString();
        } catch (Exception e) {
            Toast.makeText(this, "Lỗi khi xuất dữ liệu", Toast.LENGTH_SHORT).show();
            return;
        }
        background.execute(() -> {
            boolean ok;
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException();
                out.write(content.getBytes(StandardCharsets.UTF_8));
                ok = true;
            } catch (Exception e) { ok = false; }
            final boolean done = ok;
            runOnUiThread(() -> Toast.makeText(this, done ? "Đã xuất dữ liệu thành công" : "Lỗi khi xuất dữ liệu", Toast.LENGTH_SHORT).show());
        });
    }

    private void importDataFromUri(final Uri uri) {
        background.execute(() -> {
            try {
                String content;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("Không mở được tệp");
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    byte[] chunk = new byte[4096];
                    int len;
                    while ((len = in.read(chunk)) != -1) {
                        if (buffer.size() + len > 20 * 1024 * 1024) throw new IllegalArgumentException();
                        buffer.write(chunk, 0, len);
                    }
                    content = buffer.toString("UTF-8");
                }
                final JSONObject root = new JSONObject(content);
                if (root.has("channels")) {
                    if (!LicensedSportsCatalog.importCatalog(this, content)) throw new IllegalArgumentException();
                    buildCatalog(true, false);
                    runOnUiThread(() -> Toast.makeText(this, "Đã nhập dữ liệu thành công", Toast.LENGTH_SHORT).show());
                    return;
                }
                runOnUiThread(() -> {
                    try {
                        importList(root, "custom_stations", customStations);
                        importList(root, "custom_radio", customRadio);
                        importList(root, "aptv_stations", aptvStations);
                        importList(root, "exclusive_stations", exclusiveStations);
                        hiddenRadioUrls.clear();
                        JSONArray h = root.optJSONArray("hidden_radio_urls");
                        if (h != null) for (int i = 0; i < h.length(); i++) hiddenRadioUrls.add(h.getString(i));
                        hiddenKeys.clear();
                        JSONArray k = root.optJSONArray("hidden_channel_keys");
                        if (k != null) for (int i = 0; i < k.length(); i++) hiddenKeys.add(ChannelCatalog.migrateKey(k.getString(i)));
                        saveHidden();
                        migrateAfterImport();
                        Toast.makeText(this, "Đã nhập dữ liệu thành công", Toast.LENGTH_SHORT).show();
                        reloadData(edtSearch.getText().toString());
                    } catch (Exception e) {
                        Toast.makeText(this, "Lỗi khi nhập dữ liệu: tệp không đúng định dạng", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (final Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Lỗi khi nhập dữ liệu: tệp không đúng định dạng", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void importList(JSONObject root, String key, List<Station> into) throws Exception {
        if (!root.has(key)) { into.clear(); saveStations(key, into); return; }
        JSONArray arr = root.getJSONArray(key);
        into.clear();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.getJSONObject(i);
            String name = obj.getString("name");
            if (ExcludedRadioChannels.contains(name, "custom_radio".equals(key))) continue;
            into.add(new Station(name, obj.getString("url")));
        }
        saveStations(key, into);
    }

    private void migrateAfterImport() {
        boolean changed = false;
        for (int i = customStations.size() - 1; i >= 0; i--) {
            if (isExpiredSeed(customStations.get(i).url)) { customStations.remove(i); changed = true; }
        }
        if (changed) saveStations("custom_stations", customStations);
    }

    private void confirmDeleteAllInCurrentGroup() {
        appearance.showStyled(appearance.dialogBuilder(host, "Xóa tất cả kênh")
                .setMessage("Bạn có muốn xóa tất cả các kênh đang hiện trong nhóm này không? Kênh bạn tự thêm sẽ bị xóa hẳn; kênh của danh sách chung có thể hiện lại trong Tùy chọn khác.")
                .setPositiveButton("Xóa tất cả", (dialog, which) -> deleteAllInCurrentGroup())
                .setNegativeButton("Hủy", null));
    }

    private void deleteAllInCurrentGroup() {
        if (mode == 1 && EXCLUSIVE_GROUP.equals(prefs.getString("group_1", ""))) {
            exclusiveStations.clear();
            saveStations("exclusive_stations", exclusiveStations);
        } else if (mode == 1 && "APtv".equals(prefs.getString("group_1", ""))) {
            aptvStations.clear();
            saveStations("aptv_stations", aptvStations);
        } else {
            boolean radio = mode == 0;
            List<Station> own = radio ? customRadio : customStations;
            Set<String> shown = new HashSet<>();
            for (ChannelCatalog.Channel c : stationList) shown.add(c.key);
            for (int i = own.size() - 1; i >= 0; i--) if (shown.contains(ChannelCatalog.key(own.get(i).name, radio))) own.remove(i);
            saveStations(radio ? "custom_radio" : "custom_stations", own);
            hiddenKeys.addAll(shown);
            saveHidden();
        }
        Toast.makeText(this, "Đã xóa tất cả kênh trong nhóm này", Toast.LENGTH_SHORT).show();
        reloadData(edtSearch.getText().toString());
    }

    // ===================== TRÌNH PHÁT =====================

    private void showPlayerDialog(boolean startNew) {
        if (startNew && currentStationIndex >= 0 && currentStationIndex < stationList.size()
                && stationList.get(currentStationIndex).sources.isEmpty()) {
            reportUnavailable(stationList.get(currentStationIndex));
            return;
        }
        if (playerDlg != null && playerDlg.isShowing()) playerDlg.dismiss();
        AlertDialog.Builder builder = appearance.dialogBuilder(host, "Trình phát");
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(appearance.background);
        layout.setPadding(appearance.dp(18), appearance.dp(14), appearance.dp(18), appearance.dp(14));

        playerStatusTv = new TextView(this);
        playerStatusTv.setText("Đang tải...");
        playerStatusTv.setTextSize(16);
        playerStatusTv.setTextColor(appearance.ink);
        playerStatusTv.setPadding(appearance.dp(12), appearance.dp(10), appearance.dp(12), appearance.dp(10));
        playerStatusTv.setBackground(appearance.shape(appearance.surface, appearance.line, 14));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.bottomMargin = appearance.dp(12);
        layout.addView(playerStatusTv, statusLp);

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        btnPrevious = new Button(this); btnPrevious.setText("Trước"); appearance.button(btnPrevious, false);
        btnPlayPause = new Button(this); btnPlayPause.setText("Tạm dừng"); appearance.button(btnPlayPause, true);
        btnNextOne = new Button(this); btnNextOne.setText("Tiếp"); appearance.button(btnNextOne, false);
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f); c1.rightMargin = appearance.dp(6);
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f); c2.rightMargin = appearance.dp(6);
        LinearLayout.LayoutParams c3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        controls.addView(btnPrevious, c1);
        controls.addView(btnPlayPause, c2);
        controls.addView(btnNextOne, c3);
        LinearLayout.LayoutParams ctrlRowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctrlRowLp.bottomMargin = appearance.dp(10);
        layout.addView(controls, ctrlRowLp);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setGravity(Gravity.CENTER);
        btnRecord = new Button(this); btnRecord.setText("Ghi âm"); appearance.button(btnRecord, false);
        Button btnMore = new Button(this); btnMore.setText("Tùy chọn khác"); appearance.button(btnMore, false);
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f); a1.rightMargin = appearance.dp(6);
        LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        actionRow.addView(btnRecord, a1);
        actionRow.addView(btnMore, a2);
        layout.addView(actionRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        builder.setView(scroll);
        builder.setPositiveButton("Đóng", null);
        playerDlg = builder.create();
        playerDlg.setOnDismissListener(dialog -> onPlayerClosed());

        btnPrevious.setOnClickListener(v -> {
            RadioSession s = engine.listening();
            if (s.isReplay()) engine.seekListeningBy(-30_000);
            else { int index = nextPlayableIndex(-1, false); if (index >= 0) playStation(index); }
        });
        btnNextOne.setOnClickListener(v -> {
            RadioSession s = engine.listening();
            if (s.isReplay()) engine.seekListeningBy(30_000);
            else { int index = nextPlayableIndex(1, false); if (index >= 0) playStation(index); }
        });
        btnPlayPause.setOnClickListener(v -> togglePlayPause());
        btnRecord.setOnClickListener(v -> {
            RadioSession s = engine.listening();
            if (s.channel == null || s.stopped || s.isReplay()) return;
            boolean was = s.recording();
            if (!was) askNotificationPermission();
            engine.toggleRecording();
            speak(was ? "Đã dừng ghi âm, đang lưu tệp" : "Đã bật ghi âm");
            refreshPlayerUi();
        });
        btnMore.setOnClickListener(v -> showPlayerMoreDialog());

        playerDlg.show();
        appearance.styleDialog(playerDlg);
        if (playerDlg.getWindow() != null)
            playerDlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        RadioSession s = engine.listening();
        s.setVolume(1.0f);
        s.setVideo(false);
        startTicker();
        if (engine.sleepTimerRemainingMs() > 0) startTimerCountdownUpdater();
        if (startNew) playStation(currentStationIndex);
        else refreshPlayerUi();
    }

    private void showPlayerMoreDialog() {
        final RadioSession s = engine.hasListening() ? engine.listening() : null;
        final ChannelCatalog.Channel ch = playerChannel();
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        if (ch != null) {
            boolean fav = favoriteKeys.contains(ch.key);
            labels.add(fav ? "Bỏ khỏi yêu thích" : "Thêm vào yêu thích");
            actions.add(() -> toggleFavorite(ch));
        }
        ChannelCatalog.Channel epgTarget = (s != null && s.isReplay() && replayOrigin != null) ? replayOrigin : (s != null ? s.channel : null);
        if (epgTarget != null && supportsEpg(epgTarget)) {
            labels.add("Lịch phát sóng");
            actions.add(() -> showEpg(epgTarget));
        }
        if (s != null && !s.isReplay() && s.channel != null && s.channel.sources.size() >= 2) {
            labels.add("Đổi server");
            actions.add(() -> showServerDialog(s.channel, currentStationIndex));
        }
        long remMs = engine.sleepTimerRemainingMs();
        labels.add(remMs > 0 ? String.format(Locale.getDefault(), "Hẹn giờ dừng (còn %d phút)", Math.max(1, (remMs + 59_999) / 60_000)) : "Hẹn giờ dừng");
        actions.add(this::showTimerDialog);
        if (engine.active()) {
            labels.add("Dừng phát hẳn");
            actions.add(() -> {
                engine.stopListening();
                announceStateChange("stop", "Đã dừng phát", true);
                if (playerDlg != null && playerDlg.isShowing()) playerDlg.dismiss();
            });
        }
        appearance.showCardListDialog(host, "Tùy chọn khác", labels.toArray(new String[0]),
                (d, which) -> actions.get(which).run(), null, null, "Đóng");
    }

    private void reportUnavailable(ChannelCatalog.Channel channel) {
        String msg = channel.name + " chưa có nguồn phát. Bạn có thể thêm nguồn trong tùy chọn kênh.";
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        speak(msg);
    }

    private int nextPlayableIndex(int delta, boolean wrap) {
        int size = stationList.size();
        for (int offset = 1; offset <= size; offset++) {
            int index = currentStationIndex + delta * offset;
            if (!wrap && (index < 0 || index >= size)) return -1;
            index = Math.floorMod(index, size);
            if (!stationList.get(index).sources.isEmpty()) return index;
        }
        return -1;
    }

    private void playStation(int index) {
        if (index < 0 || index >= stationList.size()) return;
        final ChannelCatalog.Channel target = engine.ordered(stationList.get(index));
        if (target.sources.isEmpty()) { reportUnavailable(target); return; }
        if (engine.hasListening() && engine.listening().recording()
                && engine.listening().channel != null
                && !engine.listening().channel.key.equals(target.key)) {
            final String recName = engine.listening().channel.name;
            appearance.showStyled(appearance.dialogBuilder(host, "Đang ghi âm " + recName)
                    .setMessage("Bạn đang ghi âm kênh " + recName + ". Khi chuyển sang " + target.name + ", bạn muốn xử lý bản ghi thế nào?")
                    .setPositiveButton("Giữ ghi âm ở nền & nghe kênh mới", (d, w) -> {
                        engine.detachListeningRecordingToBackground();
                        announceStateChange("bg_rec", "Tiếp tục ghi âm " + recName + " ở nền và chuyển sang " + target.name, true);
                        playStationNow(index, target);
                    })
                    .setNeutralButton("Dừng ghi âm & chuyển kênh", (d, w) -> {
                        engine.listening().stopRecording();
                        playStationNow(index, target);
                    })
                    .setNegativeButton("Hủy", null));
            return;
        }
        playStationNow(index, target);
    }

    private void playStationNow(int index, ChannelCatalog.Channel c) {
        currentStationIndex = index;
        spokenKey = c.key;
        spokenIndex = 0;
        spokenFailure = false;
        askNotificationPermission();
        RadioSession s = engine.listening();
        s.setVolume(1.0f);
        s.setVideo(false);
        engine.play(c, 0);
    }

    private void togglePlayPause() {
        RadioSession s = engine.listening();
        if (s.channel == null) return;
        if (s.ended) { engine.resumeListening(); refreshPlayerUi(); return; }
        if (s.stopped || s.failedAll) {
            if (s.isReplay()) { engine.play(s.channel, 0); return; }
            playStation(currentStationIndex);
            return;
        }
        if (s.isPaused()) engine.resumeListening(); else engine.pauseListening();
        refreshPlayerUi();
    }

    private void onPlayerClosed() {
        stopTicker();
        stopTimerCountdownUpdater();
        RadioSession s = engine.hasListening() ? engine.listening() : null;
        if (s != null && (s.recording() || engine.sleepTimerRemainingMs() > 0 || engine.backgroundRecordingCount() > 0)) {
            Toast.makeText(this, "Trình phát vẫn tiếp tục chạy nền. Bấm thanh Đang phát phía dưới để mở lại.", Toast.LENGTH_LONG).show();
        } else if (s != null && !s.stopped) {
            Toast.makeText(this, "Đang phát nền. Bấm thanh Đang phát phía dưới để mở lại hoặc dừng.", Toast.LENGTH_SHORT).show();
        }
        playerStatusTv = null;
        refreshPlayerUi();
    }

    /** Updates the player dialog and the "now playing" button from the engine state. */
    private void refreshPlayerUi() {
        if (btnNowPlaying != null) {
            RadioSession s = engine.hasListening() ? engine.listening() : null;
            boolean show = s != null && s.channel != null && (playerDlg == null || !playerDlg.isShowing());
            btnNowPlaying.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                appearance.nowPlayingBar(btnNowPlaying, s.recording());
                String dockText = (s.recording() ? "Đang ghi âm: " : (s.isPaused() ? "Đang tạm dừng: " : "Đang phát: "))
                        + s.channel.name + ". Mở trình phát";
                if (!dockText.equals(btnNowPlaying.getText().toString())) btnNowPlaying.setText(dockText);
            }
        }
        if (playerStatusTv == null || playerDlg == null || !playerDlg.isShowing()) return;
        RadioSession s = engine.listening();
        ChannelCatalog.Channel c = s.channel;
        if (c == null) return;
        long now = System.currentTimeMillis();
        boolean replay = s.isReplay();
        String text;
        if (s.stopped) text = "Đã dừng";
        else if (s.failedAll) text = s.status;
        else if (s.ended) text = s.status;
        else if (s.isPaused()) text = "Đã tạm dừng " + c.name;
        else if (s.ready && replay) {
            text = "Đang nghe lại: " + c.name + ". " + clock(s.player.getCurrentPosition()) + (s.player.getDuration() > 0 ? " / " + clock(s.player.getDuration()) : "");
        } else if (s.ready) {
            EpgGuide.Programme p = currentProgramme(c, now);
            engine.currentProgrammeLabel = p != null ? p.getTitle() : "";
            text = "Đang phát " + c.name + (p != null ? ": " + p.getTitle() : "") + (s.buffering ? " (đang đệm mạng…)" : "");
        } else text = s.status;
        if (s.recording()) {
            long sec = s.recordingMs() / 1000;
            text += String.format(Locale.US, " · Đang ghi âm %d:%02d", sec / 60, sec % 60);
        }
        long remMs = engine.sleepTimerRemainingMs();
        if (remMs > 0) {
            text += String.format(Locale.getDefault(), " · Hẹn tắt còn %d phút %02d giây", remMs / 60000, (remMs / 1000) % 60);
        }
        if (!text.equals(playerStatusTv.getText().toString())) playerStatusTv.setText(text);
        btnPlayPause.setText(s.stopped || s.failedAll || s.ended || s.isPaused() ? "Phát" : "Tạm dừng");
        btnPrevious.setText(replay ? "Lùi 30 giây" : "Trước");
        btnNextOne.setText(replay ? "Tới 30 giây" : "Tiếp");
        btnRecord.setVisibility(replay ? View.GONE : View.VISIBLE);
        if (!replay) btnRecord.setText(s.recording() ? "Dừng ghi" : "Ghi âm");
        // Chỉ đọc khi không phát được (không đọc tên nguồn hay số server)
        if (c.key.equals(spokenKey)) {
            if (s.failedAll && !spokenFailure) {
                spokenFailure = true;
                speak(replay ? "Chưa có bản nghe lại cho chương trình này" : "Không phát được kênh này");
            }
            if (s.ready) spokenFailure = false;
        }
    }

    private static String clock(long ms) {
        long sec = Math.max(0, ms) / 1000;
        return sec >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60)
                : String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }

    private void startTicker() {
        stopTicker();
        tickRunnable = new Runnable() {
            @Override public void run() {
                refreshPlayerUi();
                tickHandler.postDelayed(this, 500);
            }
        };
        tickHandler.post(tickRunnable);
    }

    private void stopTicker() {
        if (tickRunnable != null) tickHandler.removeCallbacks(tickRunnable);
        tickRunnable = null;
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !RadioHost.hasPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                && !prefs.getBoolean("asked_notifications", false)) {
            editor.putBoolean("asked_notifications", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9001);
        }
    }

    // ===================== HẸN GIỜ DỪNG =====================

    private void showTimerDialog() {
        Calendar nowInit = Calendar.getInstance();
        LinearLayout dialogLayout = appearance.dialogContainer();
        dialogLayout.addView(appearance.sectionLabel("Chọn nhanh"));
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] presets = {15, 30, 45, 60};
        final AlertDialog[] holder = new AlertDialog[1];
        for (int i = 0; i < presets.length; i++) {
            final int min = presets[i];
            Button b = new Button(this);
            b.setText(min + " phút");
            appearance.pillButton(b, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < presets.length - 1) lp.rightMargin = appearance.dp(6);
            b.setOnClickListener(v -> {
                engine.setSleepTimer(min * 60_000L);
                startTimerCountdownUpdater();
                String msg = "Đã đặt hẹn giờ tắt sau " + min + " phút (vẫn chạy khi tắt màn hình)";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                announceStateChange("timer_set_" + min, msg, true);
                if (holder[0] != null) holder[0].dismiss();
            });
            presetRow.addView(b, lp);
        }
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = appearance.dp(12);
        dialogLayout.addView(presetRow, prLp);

        dialogLayout.addView(appearance.sectionLabel("Hoặc chọn giờ tắt cụ thể"));
        LinearLayout pickerRow = new LinearLayout(this);
        pickerRow.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        timerHourPicker = new NumberPicker(this);
        timerHourPicker.setMinValue(0); timerHourPicker.setMaxValue(23);
        timerHourPicker.setValue(nowInit.get(Calendar.HOUR_OF_DAY));
        TextView colonTv = new TextView(this);
        colonTv.setText(" : "); colonTv.setTextSize(18); colonTv.setTextColor(appearance.ink);
        timerMinutePicker = new NumberPicker(this);
        timerMinutePicker.setMinValue(0); timerMinutePicker.setMaxValue(59);
        timerMinutePicker.setValue(nowInit.get(Calendar.MINUTE));
        pickerRow.addView(timerHourPicker);
        pickerRow.addView(colonTv);
        pickerRow.addView(timerMinutePicker);
        dialogLayout.addView(pickerRow);

        AlertDialog.Builder b = appearance.dialogBuilder(host, "Hẹn giờ dừng phát")
                .setView(dialogLayout)
                .setPositiveButton("Đặt theo giờ chọn", (dialog, which) -> {
                    final int targetHour = timerHourPicker.getValue();
                    final int targetMinute = timerMinutePicker.getValue();
                    Calendar targetCal = Calendar.getInstance();
                    targetCal.set(Calendar.HOUR_OF_DAY, targetHour);
                    targetCal.set(Calendar.MINUTE, targetMinute);
                    targetCal.set(Calendar.SECOND, 0);
                    targetCal.set(Calendar.MILLISECOND, 0);
                    long delayMs = targetCal.getTimeInMillis() - System.currentTimeMillis();
                    if (delayMs <= 0) {
                        Toast.makeText(this, "Thời gian không hợp lệ! Vui lòng chọn thời điểm sau hiện tại.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    engine.setSleepTimer(delayMs);
                    startTimerCountdownUpdater();
                    String msg = "Đã đặt hẹn giờ dừng lúc " + String.format(Locale.getDefault(), "%02d:%02d", targetHour, targetMinute) + " (vẫn chạy khi tắt màn hình)";
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    announceStateChange("timer_set", msg, true);
                })
                .setNegativeButton("Đóng", null);
        if (engine.sleepTimerRemainingMs() > 0) {
            b.setNeutralButton("Hủy hẹn giờ", (d, w) -> {
                cancelTimer();
                announceStateChange("timer_cancel", "Đã hủy hẹn giờ dừng", true);
            });
        }
        holder[0] = appearance.showStyled(b);
    }

    private void cancelTimer() {
        engine.cancelSleepTimer();
        stopTimerCountdownUpdater();
        refreshPlayerUi();
    }

    private void startTimerCountdownUpdater() {
        if (timerCountdownHandler == null) timerCountdownHandler = new Handler(Looper.getMainLooper());
        stopTimerCountdownUpdater();
        timerCountdownRunnable = new Runnable() {
            @Override public void run() {
                long remainingMs = engine.sleepTimerRemainingMs();
                refreshPlayerUi();
                if (timerCountdownHandler != null && timerCountdownRunnable != null && remainingMs > 0)
                    timerCountdownHandler.postDelayed(timerCountdownRunnable, 1000);
            }
        };
        timerCountdownHandler.postDelayed(timerCountdownRunnable, 0);
    }

    private void stopTimerCountdownUpdater() {
        if (timerCountdownHandler != null && timerCountdownRunnable != null) timerCountdownHandler.removeCallbacks(timerCountdownRunnable);
        timerCountdownRunnable = null;
    }

    // ===================== GIỌNG NÓI =====================

    private void speak(String text) {
        RadioHost.speak(this, text, true);
    }

    /** Chống nhiễu thông báo trạng thái: chỉ đọc chuyển trạng thái có ý nghĩa, không đọc lặp liên tục. */
    private void announceStateChange(String stateKey, String text, boolean interrupt) {
        long now = System.currentTimeMillis();
        if (stateKey != null && stateKey.equals(lastAnnouncedState) && (now - lastAnnouncedAt) < 2500L) {
            return;
        }
        lastAnnouncedState = stateKey == null ? "" : stateKey;
        lastAnnouncedAt = now;
        RadioHost.speak(this, text, interrupt);
    }

    // ===================== THANH ĐIỀU KHIỂN ĐỌC NHANH MERIDIAN =====================

    private String readingControlLabel() {
        switch (readingControlMode) {
            case 1: return "Chuyển nhóm";
            case 2: return "Tua nghe lại";
            default: return "Chuyển kênh";
        }
    }

    private void cycleReadingControlMode() {
        readingControlMode = (readingControlMode + 1) % 3;
        announceStateChange("rc_mode_" + readingControlMode, "Chế độ điều khiển nhanh: " + readingControlLabel(), true);
    }

    private void performReadingControlStep(int delta) {
        if (readingControlMode == 0) {
            if (!stationList.isEmpty()) {
                int nextIdx = nextPlayableIndex(delta, true);
                if (nextIdx >= 0) {
                    playStation(nextIdx);
                    announceStateChange("rc_ch_" + nextIdx, "Chuyển sang " + stationList.get(nextIdx).name, true);
                } else speak("Chưa có kênh có nguồn phát trong danh sách này");
            }
        } else if (readingControlMode == 1) {
            if (groupKeys.size() > 1) {
                int cur = Math.max(0, spinGroup.getSelectedItemPosition());
                int nextG = (cur + delta + groupKeys.size()) % groupKeys.size();
                spinGroup.setSelection(nextG);
                prefs.edit().putString("group_" + mode, groupKeys.get(nextG)).apply();
                reloadData(edtSearch.getText().toString(), false);
                announceStateChange("rc_grp_" + nextG, "Nhóm " + groupNames.get(nextG), true);
            }
        } else if (readingControlMode == 2) {
            if (engine.hasListening() && engine.listening().isReplay()) {
                engine.listening().seekBy(delta * 30_000L);
                announceStateChange("rc_seek_" + delta, delta > 0 ? "Tới 30 giây" : "Lùi 30 giây", true);
            } else {
                announceStateChange("rc_seek_na", "Chỉ tua được khi đang phát bản nghe lại", true);
            }
        }
    }

    // ===================== BÓNG ĐÁ TRỰC TIẾP (FootballCatalog + SportsTvCatalog) =====================

    private void showFootballDialog() {
        Toast.makeText(this, "Đang tải danh sách trận bóng đá trực tiếp…", Toast.LENGTH_SHORT).show();
        background.execute(() -> {
            final List<FootballCatalog.Match> matches = RadioAssistantTools.fetchLiveFootballMatches();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (matches.isEmpty()) {
                    appearance.showStyled(appearance.dialogBuilder(host, "Bóng đá trực tiếp")
                            .setMessage("Hiện chưa tải được trận đấu trực tiếp từ nguồn bóng đá. Bạn có thể chuyển sang nhóm Thể thao trong tab Truyền hình để nghe các kênh ON Sports / ON Football.")
                            .setPositiveButton("Mở nhóm Thể thao", (d, w) -> {
                                selectTab(1);
                                prefs.edit().putString("group_1", SportsTvCatalog.group).apply();
                                reloadData("", true);
                            })
                            .setNegativeButton("Đóng", null));
                    return;
                }
                String[] labels = new String[matches.size()];
                for (int i = 0; i < matches.size(); i++) labels[i] = matches.get(i).label();
                appearance.showCardListDialog(
                        host,
                        "Bóng đá trực tiếp (" + matches.size() + " trận)",
                        labels,
                        (d, which) -> openFootballMatch(matches.get(which)),
                        "Kênh TV Thể thao",
                        (d, w) -> {
                            selectTab(1);
                            prefs.edit().putString("group_1", SportsTvCatalog.group).apply();
                            reloadData("", true);
                        },
                        "Đóng");
            });
        });
    }

    private void openFootballMatch(final FootballCatalog.Match match) {
        List<ChannelCatalog.Source> sources = new ArrayList<>();
        for (FootballCatalog.Commentator blv : match.getCommentators()) {
            for (FootballCatalog.Stream st : blv.getStreams()) {
                sources.add(new ChannelCatalog.Source(st.getUrl(), blv.getName() + " - " + st.getLabel(), new HashMap<>(), ""));
            }
        }
        if (sources.isEmpty()) {
            Toast.makeText(this, "Trận này chưa có luồng phát âm thanh trực tiếp.", Toast.LENGTH_LONG).show();
            speak("Trận " + match.getTitle() + " chưa có luồng phát.");
            return;
        }
        ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                match.getKey(),
                match.getTitle(),
                false,
                "Bóng đá trực tiếp",
                sources,
                "",
                Collections.emptyList(),
                "football");
        askNotificationPermission();
        engine.play(ch, 0);
        showPlayerDialog(false);
    }

    // ===================== NGHE LẠI & PODCAST ĐÀI VIỆT NAM =====================

    private void showFeaturedReplayDialog() {
        final List<Replay.FeaturedShow> shows = Replay.featuredShows();
        String[] labels = new String[shows.size()];
        for (int i = 0; i < shows.size(); i++) {
            Replay.FeaturedShow s = shows.get(i);
            labels[i] = s.getTitle() + " (" + s.getStation() + ")";
        }
        appearance.showCardListDialog(host, "Nghe lại & Podcast đài Việt Nam", labels,
                (d, which) -> loadFeaturedEpisodes(shows.get(which)), null, null, "Đóng");
    }

    private void loadFeaturedEpisodes(final Replay.FeaturedShow show) {
        Toast.makeText(this, "Đang tải các tập " + show.getTitle() + "…", Toast.LENGTH_SHORT).show();
        background.execute(() -> {
            final List<Replay.Episode> eps = Replay.loadShowEpisodes(show);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (eps.isEmpty()) {
                    Toast.makeText(this, "Chưa tải được danh sách tập của " + show.getTitle(), Toast.LENGTH_LONG).show();
                    return;
                }
                String[] labels = new String[eps.size()];
                for (int i = 0; i < eps.size(); i++) {
                    Replay.Episode ep = eps.get(i);
                    labels[i] = ep.getTitle() + (ep.getDateLabel().isEmpty() ? "" : " (" + ep.getDateLabel() + ")");
                }
                appearance.showCardListDialog(host, show.getTitle() + " - " + show.getStation(), labels,
                        (d, which) -> playFeaturedEpisode(show, eps.get(which)), null, null, "Quay lại");
            });
        });
    }

    private void playFeaturedEpisode(final Replay.FeaturedShow show, final Replay.Episode ep) {
        Toast.makeText(this, "Đang mở " + ep.getTitle() + "…", Toast.LENGTH_SHORT).show();
        background.execute(() -> {
            final List<String> urls = Replay.resolveEpisodeAudio(ep);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (urls.isEmpty()) {
                    Toast.makeText(this, "Không tìm thấy tệp âm thanh cho tập này.", Toast.LENGTH_LONG).show();
                    return;
                }
                List<ChannelCatalog.Source> srcs = new ArrayList<>();
                for (String u : urls) srcs.add(new ChannelCatalog.Source(u, show.getStation(), new HashMap<>(), ""));
                ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                        RadioSession.REPLAY + show.getId() + ":" + ep.getTitle().hashCode(),
                        ep.getTitle(),
                        true,
                        show.getStation(),
                        srcs,
                        "",
                        Collections.emptyList(),
                        "replay");
                askNotificationPermission();
                engine.play(ch, 0);
                showPlayerDialog(false);
            });
        });
    }

    // ===================== HỎI AI LỊCH PHÁT SÓNG =====================

    private void showAiEpgQuestionDialog() {
        LinearLayout box = appearance.dialogContainer();
        box.addView(appearance.bodyText("Nhập câu hỏi về lịch phát sóng hôm nay:"));
        final EditText input = new EditText(this);
        input.setHint("Ví dụ: Tối nay kênh nào có ca nhạc hoặc phim Việt Nam?");
        appearance.input(input);
        box.addView(input);
        appearance.showStyled(appearance.dialogBuilder(host, "Hỏi AI lịch phát sóng")
                .setView(box)
                .setPositiveButton("Hỏi ngay", (d, w) -> {
                    String q = input.getText().toString().trim();
                    if (q.isEmpty()) q = "Tối nay có những chương trình nổi bật nào?";
                    askLocalAiAboutEpg(q);
                })
                .setNegativeButton("Hủy", null));
    }

    private void askLocalAiAboutEpg(final String question) {
        long now = System.currentTimeMillis();
        StringBuilder context = new StringBuilder();
        int count = 0;
        for (ChannelCatalog.Channel c : stationList) {
            EpgGuide.Programme p = currentProgramme(c, now);
            if (p != null) {
                context.append("- ").append(c.name).append(": ").append(EpgGuide.INSTANCE.label(p, false)).append("\n");
                count++;
                if (count >= 25) break;
            }
        }
        final String fallback = count > 0
                ? "Các chương trình đang phát trên danh sách hiện tại:\n" + context.toString()
                : "Chưa có đủ dữ liệu lịch phát sóng đang tải. Hãy mở một kênh hoặc chờ vài giây để tải lịch.";
        String prompt = "Bạn là trợ lý phát thanh tiếng Việt cho người khiếm thị. Dựa trên lịch phát sóng hiện có dưới đây, hãy trả lời ngắn gọn, rõ ràng câu hỏi: \"" + question + "\"\n\nDữ liệu lịch:\n" + context;
        speak("Đang hỏi AI cục bộ về lịch phát sóng…");
        try {
            PluginHostBridge.askLocalLlm(this, prompt, answer -> runOnUiThread(() -> {
                if (isFinishing()) return;
                String text = (answer != null && !answer.trim().isEmpty()) ? answer.trim() : fallback;
                appearance.showStyled(appearance.dialogBuilder(host, "Trả lời lịch phát sóng")
                        .setMessage(text)
                        .setPositiveButton("Đọc lại", (d, w) -> speak(text))
                        .setNegativeButton("Đóng", null));
                speak(text);
            }));
        } catch (Throwable t) {
            appearance.showStyled(appearance.dialogBuilder(host, "Trả lời lịch phát sóng")
                    .setMessage(fallback)
                    .setNegativeButton("Đóng", null));
            speak(fallback);
        }
    }

    // ===================== BÁO THỨC BẰNG RADIO & NHẮC LỊCH CHƯƠNG TRÌNH =====================

    private void showRadioAlarmsDialog() {
        final List<RadioAlarms.Alarm> alarms = RadioAlarms.list(this);
        List<String> labels = new ArrayList<>();
        labels.add("+ Thêm báo thức Radio mới");
        for (RadioAlarms.Alarm a : alarms) labels.add(a.summary());
        appearance.showCardListDialog(host, "Báo thức bằng Radio", labels.toArray(new String[0]), (d, which) -> {
            if (which == 0) {
                showAddRadioAlarmDialog();
                return;
            }
            final RadioAlarms.Alarm a = alarms.get(which - 1);
            appearance.showStyled(appearance.dialogBuilder(host, a.channel.name)
                    .setMessage(a.summary())
                    .setPositiveButton(a.enabled ? "Tắt báo thức" : "Bật báo thức", (d2, w2) -> {
                        RadioAlarms.setEnabled(this, a.id, !a.enabled);
                        showRadioAlarmsDialog();
                    })
                    .setNeutralButton("Xóa", (d2, w2) -> {
                        RadioAlarms.remove(this, a.id);
                        showRadioAlarmsDialog();
                    })
                    .setNegativeButton("Đóng", null));
        }, null, null, "Đóng");
    }

    private void showAddRadioAlarmDialog() {
        List<ChannelCatalog.Channel> pool = new ArrayList<>(Favorites.load(this));
        if (pool.isEmpty()) pool.addAll(stationList.subList(0, Math.min(20, stationList.size())));
        if (pool.isEmpty()) {
            Toast.makeText(this, "Chưa có danh sách kênh để đặt báo thức.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] chNames = new String[pool.size()];
        for (int i = 0; i < pool.size(); i++) chNames[i] = pool.get(i).name;
        appearance.showCardListDialog(host, "Chọn kênh cho báo thức Radio", chNames, (d, which) -> {
            final ChannelCatalog.Channel chosen = pool.get(which);
            LinearLayout layout = appearance.dialogContainer();
            layout.addView(appearance.sectionLabel("Chọn giờ tự bật (tăng âm dần 30 giây)"));
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            NumberPicker hp = new NumberPicker(this);
            hp.setMinValue(0); hp.setMaxValue(23); hp.setValue(6);
            NumberPicker mp = new NumberPicker(this);
            mp.setMinValue(0); mp.setMaxValue(59); mp.setValue(0);
            TextView sep = new TextView(this); sep.setText(" : "); sep.setTextSize(18); sep.setTextColor(appearance.ink);
            row.addView(hp); row.addView(sep); row.addView(mp);
            layout.addView(row);
            CheckBox cbRepeat = new CheckBox(this);
            cbRepeat.setText("Lặp lại hằng ngày");
            cbRepeat.setChecked(true);
            appearance.checkBox(cbRepeat);
            layout.addView(cbRepeat);
            CheckBox cbAutoStop = new CheckBox(this);
            cbAutoStop.setText("Tự tắt sau 45 phút (phù hợp kịch bản nghe đêm)");
            appearance.checkBox(cbAutoStop);
            layout.addView(cbAutoStop);
            appearance.showStyled(appearance.dialogBuilder(host, "Báo thức: " + chosen.name)
                    .setView(layout)
                    .setPositiveButton("Lưu báo thức", (d2, w2) -> {
                        RadioAlarms.Alarm a = RadioAlarms.add(
                                this, hp.getValue(), mp.getValue(),
                                cbRepeat.isChecked(), 30,
                                cbAutoStop.isChecked() ? 45 : 0,
                                "", chosen);
                        Toast.makeText(this, "Đã đặt " + a.summary(), Toast.LENGTH_LONG).show();
                        announceStateChange("alarm_add", "Đã đặt báo thức " + a.summary(), true);
                    })
                    .setNegativeButton("Hủy", null));
        }, null, null, "Hủy");
    }

    private void showProgrammeRemindersDialog() {
        final List<ProgrammeReminders.Reminder> list = ProgrammeReminders.list(this);
        if (list.isEmpty()) {
            appearance.showStyled(appearance.dialogBuilder(host, "Nhắc lịch chương trình")
                    .setMessage("Chưa có nhắc lịch nào. Hãy mở Lịch phát sóng của một kênh bất kỳ, chọn chương trình sắp phát rồi bấm Nhắc trước 5 phút.")
                    .setPositiveButton("Đóng", null));
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) labels[i] = list.get(i).label();
        appearance.showCardListDialog(host, "Nhắc lịch chương trình (" + list.size() + ")", labels, (d, which) -> {
            final ProgrammeReminders.Reminder r = list.get(which);
            appearance.showStyled(appearance.dialogBuilder(host, "Xóa nhắc lịch?")
                    .setMessage(r.label())
                    .setPositiveButton("Xóa", (d2, w2) -> {
                        ProgrammeReminders.remove(this, r.id);
                        showProgrammeRemindersDialog();
                    })
                    .setNegativeButton("Giữ lại", null));
        }, null, null, "Đóng");
    }
}
