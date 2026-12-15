package com.ngocnhi.meridianmusic;

import android.content.ContentUris;
import android.content.Intent;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.Switch;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MERIDIAN MUSIC: trình phát nhạc cho người dùng trình đọc màn hình.
 * Ba thẻ duyệt nhạc; trình phát, tìm kiếm và cài đặt là các màn hình con.
 * Mọi mục trong danh sách đều có menu Thao tác của trình đọc màn hình.
 */
public class MusicActivity extends MmBase implements MusicService.Listener {

    static final int TAB_NOW = 0, TAB_FOLDER = 1, TAB_LIB = 2, TAB_LISTS = 3, TAB_SET = 4;
    // Preserve the old route IDs for intents and restored instances, not visual indices.
    static final int SEARCH = 5;
    static final int[] BROWSE = {TAB_LIB, TAB_FOLDER, TAB_LISTS};
    static final String[] TAB_NAMES = {"Thư viện", "Thư mục", "Danh sách"};
    static final String[] GROUPS = {"Phát nhạc", "Âm thanh", "Tai nghe và điều khiển", "Thư viện và lưu trữ"};
    private int settingsGroup = -1, searchSource = TAB_LIB;
    private final ArrayList<Bundle> history = new ArrayList<>();
    private static final int LOCAL = 0, GLOBAL = 1, NETWORK = 2;
    private int scope = GLOBAL;
    private boolean restoring;
    private Button mini, find, options, scopeBtn, backPage;
    private boolean returnToOptions;
    private Object backRegistration;
    private LinearLayout controls, tabBar;
    private View divider;
    private int screenGeneration, playRequest;
    private boolean waitingToPlay;
    private String pendingSpatialExport;
    private static final int REQ_PERM = 1;
    private static final int REQ_DELETE = 2;
    private static final int REQ_WRITE = 3;
    private static final int REQ_WRITE_PERM = 4;

    private int tab = TAB_LIB;
    private TextView titleTv, emptyTv;
    private LinearLayout nowPane, listPane, toolbar;
    private final Button[] tabBtns = new Button[TAB_NAMES.length];
    private Button permBtn;

    // Đang phát
    private TextView infoTv;
    private SeekBar seek;
    private Button playBtn, repeatBtn, shuffleBtn, queueBtn, downloadOnlineBtn;
    private boolean userSeeking = false;

    // Danh sách dùng chung cho Thư mục, Thư viện, Danh sách, Cài đặt
    private ListView list;
    private LinearLayout searchRow;
    private EditText searchEd;
    private final MmOnlineExtractor.FilterOptions onlineFilter = new MmOnlineExtractor.FilterOptions();
    private final List<MmOnlineExtractor.OnlineTrack> onlineResults = new ArrayList<>();
    private volatile int onlineSearchGen = 0;
    private boolean onlineSearching = false;
    private String lastOnlineQuery = "";
    private final Runnable onlineSearchDebounce = new Runnable() {
        public void run() { triggerOnlineSearch(false); }
    };
    private final List<Item> items = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private int lastRow = -1;
    MmOptionSheet optionSheet;
    String stemSource; // Explicit separation input, independent of the play queue.

    void childClosed() {
        if (returnToOptions) {
            returnToOptions = false;
            if (options.isShown()) focus(options);
        } else if (tab == TAB_SET) reloadList(lastRow);
    }

    private static boolean isLocalFile(String path) {
        return path != null && !path.startsWith("content:") && !MmOnlineExtractor.isOnlineUri(path);
    }

    // Thư mục
    private File curDir = null; // null: danh sách bộ nhớ

    // Thư viện
    static final String[] LIB_MODES = {"Tất cả bài", "Nghệ sĩ", "Album", "Mới thêm", "Đang nghe dở", "Có dấu trang", "Bài dài trên 10 phút", "Theo định dạng"};
    private int libMode = 0;
    private String libGroup = null;

    // Danh sách phát
    static final String RECENT = "__gan_day", MOST = "__nhieu_nhat";
    private String openList = null;

    /** Một dòng trong danh sách. */
    static class Item {
        static final int FOLDER = 1, TRACK = 2, GROUP = 3, LIST = 4, SETTING = 5, VOLUME = 6;
        static final int SEL_ALL = 7, SEL_ACTS = 8, SEL_EXIT = 9, ONLINE = 10; // các dòng chọn nhiều và kết quả trực tuyến
        int kind;
        String label, path, key;
        List<String> tracks; // nhóm, danh sách: các bài bên trong
        Act act;              // dòng cài đặt
        MmOnlineExtractor.OnlineTrack onlineTrack;
        Boolean checked;
        int queuePosition = -1;

        Item(int k, String l) {
            kind = k;
            label = l;
        }
    }

    // =====================================================================
    //  KHỞI ĐỘNG
    // =====================================================================

    @Override
    protected void onCreate(Bundle b) {
        setTitle("Meridian Music");
        try { getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); } catch (Throwable ignored) {}
        MusicService.ensure(this);
        buildUi();
        // last_tab used to point at the old player after pressing Back. Do not interpret
        // that legacy index as a launch preference. Restore only an actual Android session.
        if (b != null) {
            ArrayList<Bundle> pages = b.getParcelableArrayList("music_pages");
            if (pages != null) history.addAll(pages);
            stemSource = b.getString("music_stem_source");
            restorePage(b);
        } else {
            String last = prefs.getString("last_dir", null);
            if (last != null && new File(last).isDirectory()) curDir = new File(last);
            showTab(TAB_LIB, false);
        }
        if (!prefs.getBoolean("asked_audio", false)) askPermissions();
        updatePermBtn();
        handleOpen(getIntent());
        rescan(false);
    }

    @Override
    public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (out == null) return;
        savePage(out);
        if (stemSource != null) out.putString("music_stem_source", stemSource);
        out.putParcelableArrayList("music_pages", history);
    }

    @Override
    public void onNewIntent(Intent i) {
        if (!initialized) return;
        super.onNewIntent(i);
        setIntent(i);
        handleOpen(i);
    }

    // PluginProxyActivity forwards legacy Back. Like the news reader, route Android
    // 13+ system gestures through the same stack as the on-screen Back button.
    @android.annotation.TargetApi(33)
    private static final class PlatformBack {
        static Object register(MusicActivity page) {
            android.app.Activity owner = page.host;
            android.window.OnBackInvokedCallback callback = new android.window.OnBackInvokedCallback() {
                @Override public void onBackInvoked() {
                    if (page.backRegistration == this && owner == page.host
                            && !owner.isFinishing() && !owner.isDestroyed()) page.onBackPressed();
                }
            };
            owner.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return callback;
        }

        static void unregister(android.app.Activity owner, Object callback) {
            owner.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) callback);
        }
    }

    private void detachBack() {
        Object previous = backRegistration;
        backRegistration = null;
        if (Build.VERSION.SDK_INT >= 33 && previous != null && host != null)
            PlatformBack.unregister(host, previous);
    }

    @Override
    public void onResume() {
        if (!initialized || isFinishing() || isDestroyed()) return;
        if (Build.VERSION.SDK_INT >= 33 && backRegistration == null)
            backRegistration = PlatformBack.register(this);
        MusicService.listener = this;
        String export = pendingSpatialExport;
        pendingSpatialExport = null;
        if (export != null) {
            if (optionSheet != null) optionSheet.close();
            int request = ++playRequest;
            waitingToPlay = true;
            whenReady(() -> {
                if (request != playRequest || MusicService.listener != this || isFinishing() || isDestroyed()) return;
                waitingToPlay = false;
                MusicService music = MusicService.inst;
                if (music == null) return;
                MmSpatialBridge.rememberOutput(this, export);
                boolean first = music.queue.isEmpty();
                music.addNext(one(export));
                if (!first) music.playIndex(music.index + 1, true);
            });
        }
        updatePermBtn();
        refreshNow();
        if (optionSheet != null) optionSheet.refresh(true);
        h.removeCallbacks(progress);
        h.post(progress);
    }

    @Override
    public void onPause() {
        detachBack();
        if (!initialized) return;
        super.onPause();
        playRequest++;
        waitingToPlay = false;
        if (MusicService.listener == this) MusicService.listener = null;
        h.removeCallbacks(progress);
        MusicService s = MusicService.inst;
        if (s != null) s.saveQueue();
    }

    /** Mở tệp nhạc từ ứng dụng khác (Quản lý tệp, Zalo...) hoặc chuyển tab từ Trợ lý. */
    /** Nhận tệp BRIR (.wav), HRTF (.sofa), AutoEQ (.txt), hoặc Model AI (.onnx) trả về từ Quản lý tệp Meridian. */
    void applyPickedAsset(String key, String filePath) {
        File f = new File(filePath);
        if (!f.isFile()) {
            say("Không tìm thấy tệp đã chọn");
            return;
        }
        MmSpatialConfig next = MmSpatialMenus.config(this).copy();
        if ("brir".equals(key)) {
            next.brirPreset = MmSpatialConfig.BRIR_CUSTOM;
            next.customBrirPath = f.getAbsolutePath();
            next.enabled = true;
            MmSpatialMenus.apply(this, next);
            say("Đã nạp tệp phòng loa BRIR " + f.getName());
        } else if ("sofa".equals(key)) {
            next.customSofaPath = f.getAbsolutePath();
            next.enabled = true;
            MmSpatialMenus.apply(this, next);
            say("Đã nạp tệp HRTF " + f.getName());
        } else if ("autoeq".equals(key)) {
            MmHeadphoneEq.Profile prof = MmHeadphoneEq.resolve(MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ, f.getAbsolutePath());
            if (!prof.isActive()) {
                say("Tệp " + f.getName() + " không chứa bộ lọc AutoEQ hợp lệ");
                return;
            }
            next.headphoneEqPreset = MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ;
            next.customEqPath = f.getAbsolutePath();
            MmSpatialMenus.apply(this, next);
            say("Đã nạp AutoEQ " + f.getName() + " với " + prof.bands.size() + " băng tần");
        } else if ("onnx".equals(key)) {
            // A stale callback from the old file picker is never an authorization
            // to use an unverified checkpoint with a registry descriptor.
            say("Chọn tệp mô hình gốc trong Tách nhạc trên bản Meridian mới.");
        }
        if (optionSheet != null) optionSheet.refresh(true);
        else childClosed();
    }

    private void handleOpen(Intent i) {
        if (i == null) return;
        final String pickedKey = i.getStringExtra(MusicHost.EXTRA_PICKED_KEY);
        final String pickedPath = i.getStringExtra(MusicHost.EXTRA_PICKED_PATH);
        if (pickedKey != null && !pickedKey.isEmpty() && pickedPath != null && !pickedPath.isEmpty()) {
            i.removeExtra(MusicHost.EXTRA_PICKED_KEY);
            i.removeExtra(MusicHost.EXTRA_PICKED_PATH);
            if (MmSpatialMenus.STEM_SOURCE.equals(pickedKey)) {
                MmSpatialMenus.pickedSource(this, pickedPath);
            } else {
                applyPickedAsset(pickedKey, pickedPath);
            }
            return;
        }
        String wantTab = i.getStringExtra(MusicHost.EXTRA_TAB);
        if (wantTab != null && !wantTab.isEmpty()) {
            i.removeExtra(MusicHost.EXTRA_TAB);
            if ("now".equals(wantTab)) showTab(TAB_NOW, true);
            else if ("folder".equals(wantTab)) showTab(TAB_FOLDER, true);
            else if ("library".equals(wantTab)) showTab(TAB_LIB, true);
            else if ("lists".equals(wantTab)) showTab(TAB_LISTS, true);
            else if ("settings".equals(wantTab)) showTab(TAB_SET, true);
        }
        long seekMs = i.getLongExtra(MusicHost.EXTRA_SEEK_MS, -1L);
        if (seekMs >= 0L) i.removeExtra(MusicHost.EXTRA_SEEK_MS);
        boolean queueAdd = i.getBooleanExtra(MusicHost.EXTRA_QUEUE_ADD, false);
        if (queueAdd) i.removeExtra(MusicHost.EXTRA_QUEUE_ADD);
        String openTitle = i.getStringExtra(MusicHost.EXTRA_OPEN_TITLE);
        if (openTitle != null) i.removeExtra(MusicHost.EXTRA_OPEN_TITLE);
        ArrayList<String> multiPaths = i.getStringArrayListExtra(MusicHost.EXTRA_OPEN_PATHS);
        if (multiPaths != null && !multiPaths.isEmpty()) {
            i.removeExtra(MusicHost.EXTRA_OPEN_PATHS);
            final List<String> valid = new ArrayList<>();
            for (String mp : multiPaths) {
                if (mp != null && !mp.isEmpty()) valid.add(mp);
            }
            if (!valid.isEmpty()) {
                if (queueAdd) {
                    whenReady(new Runnable() {
                        public void run() {
                            svc().addToQueue(valid);
                            say("Đã thêm " + valid.size() + " bài vào hàng đợi");
                        }
                    });
                } else {
                    String title = (openTitle != null && !openTitle.isEmpty()) ? openTitle : "Từ Quản lý tệp";
                    playAt(valid, 0, title, false, seekMs);
                }
                showTab(TAB_NOW, true);
                return;
            }
        }
        String path = i.getStringExtra(MusicHost.EXTRA_OPEN_PATH);
        if (path != null && !path.isEmpty()) {
            i.removeExtra(MusicHost.EXTRA_OPEN_PATH);
        } else if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            Uri u = i.getData();
            path = "file".equals(u.getScheme()) ? u.getPath() : u.toString();
            i.setData(null);
        } else {
            return;
        }
        if (path == null || path.isEmpty()) return;
        final List<String> one = new ArrayList<>();
        // Mở tệp trong một thư mục: phát cả thư mục, bắt đầu từ tệp đó
        if (!path.startsWith("content:") && new File(path).exists()) {
            File parent = new File(path).getParentFile();
            if (parent != null) {
                List<String> folder = Mm.audioIn(parent);
                int at = folder.indexOf(path);
                if (at >= 0) {
                    playAt(folder, at, parent.getName(), true, seekMs);
                    showTab(TAB_NOW, true);
                    return;
                }
            }
        }
        one.add(path);
        if (queueAdd) {
            whenReady(new Runnable() {
                public void run() {
                    svc().addToQueue(one);
                    say("Đã thêm vào hàng đợi");
                }
            });
        } else {
            playAt(one, 0, (openTitle != null && !openTitle.isEmpty()) ? openTitle : "Tệp được mở", false, seekMs);
        }
        showTab(TAB_NOW, true);
    }

    // =====================================================================
    //  QUYỀN
    // =====================================================================

    private String audioPerm() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE";
    }

    private boolean hasAudioPerm() {
        return Build.VERSION.SDK_INT < 23 || PluginHostBridge.hasPermission(host, audioPerm());
    }

    private void askPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> need = new ArrayList<>();
        if (!hasAudioPerm()) need.add(audioPerm());
        if (Build.VERSION.SDK_INT >= 33 && !PluginHostBridge.hasPermission(host, "android.permission.READ_MEDIA_VIDEO")
                && !prefs.getBoolean("asked_video", false)) {
            need.add("android.permission.READ_MEDIA_VIDEO");
            prefs.edit().putBoolean("asked_video", true).apply();
        }
        if (Build.VERSION.SDK_INT >= 33 && !PluginHostBridge.hasPermission(host, "android.permission.POST_NOTIFICATIONS")
                && !prefs.getBoolean("asked_notif", false)) {
            need.add("android.permission.POST_NOTIFICATIONS");
            prefs.edit().putBoolean("asked_notif", true).apply();
        }
        if (need.isEmpty()) return;
        if (!hasAudioPerm() && prefs.getBoolean("asked_audio", false) && !shouldShowRequestPermissionRationale(audioPerm())) {
            say("Máy không cho hỏi lại. Vào Quyền, chọn Nhạc và âm thanh, chọn Cho phép");
            openAppSettings();
            return;
        }
        prefs.edit().putBoolean("asked_audio", true).apply();
        requestPermissions(need.toArray(new String[0]), REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_WRITE_PERM) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && pendingWritePath != null) {
                doWrite(pendingWritePath, pendingWriteMeta);
            } else if (pendingWritePath != null) {
                say("Chưa cấp quyền ghi. Thông tin chỉ đổi trong ứng dụng");
            }
            pendingWritePath = null;
            return;
        }
        updatePermBtn();
        if (hasAudioPerm()) rescan(false);
    }

    private void updatePermBtn() {
        boolean needed = tab == TAB_LIB || tab == TAB_FOLDER || tab == TAB_LISTS || (tab == SEARCH && scope != NETWORK);
        permBtn.setVisibility(!needed || hasAudioPerm() ? View.GONE : View.VISIBLE);
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
        }
    }

    /** Chọn thư mục nào được đưa vào thư viện. Chạm để lấy hoặc bỏ, menu vẫn mở. */
    private void libFoldersMenu() {
        if (Mm.folderStats().isEmpty() && Mm.stringList(this, "lib_excluded").isEmpty()) {
            say("Thư viện chưa có thư mục");
            return;
        }
        MmOptionSheet.open(this, "Thư mục cho thư viện", s -> {
            List<String[]> dirs = Mm.folderStats();
            List<String> ex = Mm.stringList(this, "lib_excluded");
            if (!ex.isEmpty()) s.action("all", "Lấy tất cả", () ->
                    setExcluded(new ArrayList<>(), "Đã lấy tất cả"));
            List<String> all = new ArrayList<>();
            for (String[] d : dirs) all.add(d[0]);
            if (!ex.containsAll(all)) s.action("none", "Bỏ tất cả", () ->
                    setExcluded(all, "Đã bỏ tất cả"));
            for (String[] d : dirs) {
                boolean off = ex.contains(d[0]);
                String label = new File(d[0]).getName() + ", " + d[1] + " bài, " + Mm.shortDir(d[0]);
                s.toggle(d[0], label, !off, () -> {
                    List<String> next = Mm.stringList(this, "lib_excluded");
                    if (off) next.remove(d[0]);
                    else next.add(d[0]);
                    setExcluded(next, off ? "Đã lấy" : "Đã bỏ");
                });
            }
        });
    }

    private void setExcluded(List<String> l, String msg) {
        Mm.saveStringList(this, "lib_excluded", l);
        int n = Mm.applyFilter(this).size();
        say(msg + ". Thư viện còn " + n + " bài");
        if (tab == TAB_LIB || tab == TAB_LISTS || tab == TAB_SET) reloadList(-1);
    }

    /** Quét lại thư viện nhạc ở luồng nền. */
    private void rescan(final boolean speak) {
        if (!hasAudioPerm()) return;
        new Thread(new Runnable() {
            public void run() {
                final List<Mm.Track> l = Mm.scan(MusicActivity.this);
                h.post(new Runnable() {
                    public void run() {
                        if (speak) say("Thư viện có " + l.size() + " bài");
                        if (tab != TAB_NOW && tab != TAB_SET && !isOnlineSearch() && !isDestroyed()) reloadList(-1);
                    }
                });
            }
        }).start();
    }

    // =====================================================================
    //  GIAO DIỆN
    // =====================================================================

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));

        titleTv = new TextView(this);
        ui.styleTitle(titleTv);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(6));
        backPage = button("‹", v -> onBackPressed());
        backPage.setContentDescription("Quay lại");
        backPage.setMinimumWidth(dp(48));
        backPage.setMinWidth(dp(48));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT);
        backLp.rightMargin = dp(6);
        header.addView(backPage, backLp);
        header.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        find = button("Tìm", v -> openSearch());
        find.setContentDescription("Tìm kiếm");
        header.addView(find);
        options = button("⋮", v -> nowMenu());
        options.setContentDescription("Tùy chọn khác");
        options.setMinWidth(dp(48));
        options.setMinimumWidth(dp(48));
        LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        optLp.leftMargin = dp(6);
        header.addView(options, optLp);
        root.addView(header);

        permBtn = primaryButton("Cho phép đọc nhạc trong máy", new View.OnClickListener() {
            public void onClick(View v) { askPermissions(); }
        });
        LinearLayout.LayoutParams permLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        permLp.bottomMargin = dp(8);
        root.addView(permBtn, permLp);

        // ----- Đang phát -----
        nowPane = new LinearLayout(this);
        nowPane.setOrientation(LinearLayout.VERTICAL);
        nowPane.setPadding(0, dp(4), 0, dp(8));

        LinearLayout nowCard = ui.surfaceCard();
        infoTv = new TextView(this);
        ui.styleInfo(infoTv);
        nowCard.addView(infoTv);

        seek = new SeekBar(this);
        ui.seekBar(seek);
        seek.setPadding(dp(12), dp(12), dp(12), dp(10));
        if (Build.VERSION.SDK_INT >= 19) {
            seek.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        }
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {}

            public void onStartTrackingTouch(SeekBar s) { userSeeking = true; }

            public void onStopTrackingTouch(SeekBar s) {
                userSeeking = false;
                MusicService m = MusicService.inst;
                if (m != null) m.seekTo(s.getProgress());
            }
        });
        // Trình đọc màn hình: đọc vị trí; vuốt lên/xuống (hoặc phím âm lượng khi đang đứng ở đây) để tua
        seek.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setContentDescription("Vị trí: " + positionText());
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                MusicService m = MusicService.inst;
                if (m != null && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                    m.seekBy(action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? m.seekStep() : -m.seekStep());
                    say(Mm.spoken(m.position()));
                    return true;
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });
        nowCard.addView(seek);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(10);
        nowPane.addView(nowCard, cardLp);

        LinearLayout r3 = new LinearLayout(this);
        r3.setPadding(0, 0, 0, dp(8));
        repeatBtn = button("Lặp", new View.OnClickListener() {
            public void onClick(View v) {
                MusicService m = svc();
                m.setRepeat((m.repeat + 1) % 4);
                say(MusicService.REPEAT_NAMES[m.repeat]);
            }
        });
        r3.addView(repeatBtn, weight());
        shuffleBtn = button("Ngẫu nhiên", new View.OnClickListener() {
            public void onClick(View v) {
                MusicService m = svc();
                m.setShuffle(!m.shuffle);
                say(m.shuffle ? "Đã bật phát ngẫu nhiên" : "Đã tắt phát ngẫu nhiên");
            }
        });
        r3.addView(shuffleBtn, weight());
        nowPane.addView(r3);

        LinearLayout r4 = new LinearLayout(this);
        queueBtn = button("Hàng đợi", new View.OnClickListener() {
            public void onClick(View v) { showQueue(); }
        });
        r4.addView(queueBtn, weight());
        downloadOnlineBtn = primaryButton("Tải xuống", new View.OnClickListener() {
            public void onClick(View v) { svc().downloadCurrentOnlineTrack(); }
        });
        downloadOnlineBtn.setVisibility(View.GONE);
        r4.addView(downloadOnlineBtn, weight());
        nowPane.addView(r4);

        ScrollView nowScroll = new ScrollView(this);
        nowScroll.addView(nowPane);
        root.addView(nowScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ----- Danh sách -----
        listPane = new LinearLayout(this);
        listPane.setOrientation(LinearLayout.VERTICAL);
        toolbar = new LinearLayout(this);
        toolbar.setPadding(0, dp(2), 0, dp(8));
        searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        searchRow.setPadding(0, 0, 0, dp(8));
        searchEd = new EditText(this);
        ui.input(searchEd);
        searchEd.setHint("Tìm bài, nghệ sĩ, album");
        // Keep the native editable value accessible; use a dynamic hint for its purpose.
        searchEd.setSingleLine(true);
        searchEd.setInputType(InputType.TYPE_CLASS_TEXT);
        searchEd.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEd.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    hideKeyboard();
                    if (isOnlineSearch()) {
                        h.removeCallbacks(onlineSearchDebounce);
                        triggerOnlineSearch(true);
                    } else if (!items.isEmpty()) focusListItem(list, 0);
                    else say(emptyTv.getText().toString());
                    return true;
                }
                return false;
            }
        });
        searchEd.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            public void afterTextChanged(Editable s) {
                if (tab != SEARCH || restoring) return;
                if (selMode) { selMode = false; selected.clear(); }
                lastRow = -1;
                if (isOnlineSearch()) {
                    onlineSearchGen++;
                    onlineResults.clear();
                    h.removeCallbacks(onlineSearchDebounce);
                    String cur = s == null ? "" : s.toString().trim();
                    if (cur.isEmpty()) {
                        onlineSearching = false;
                        lastOnlineQuery = "";
                        onlineResults.clear();
                        reloadList(-1);
                    } else {
                        onlineSearching = true;
                        reloadList(-1);
                        h.postDelayed(onlineSearchDebounce, 650);
                    }
                } else {
                    reloadList(-1);
                }
            }
        });
        searchRow.addView(searchEd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scopeBtn = button("Phạm vi", v -> chooseScope());
        searchRow.addView(scopeBtn);
        listPane.addView(searchRow);
        listPane.addView(toolbar);
        emptyTv = new TextView(this);
        ui.styleEmpty(emptyTv);
        listPane.addView(emptyTv);
        list = new ListView(this);
        ui.styleListView(list, 8);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, final int pos, long id) {
                safely(new Runnable() {
                    public void run() { clicked(pos); }
                });
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < items.size() && items.get(pos).kind != Item.SETTING && items.get(pos).queuePosition < 0)
                    showActs("Thao tác", rowActs(items.get(pos)));
                else return false;
                return true;
            }
        });
        listPane.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(listPane, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Đường phân tách mảnh trước thanh điều khiển (ẩn khỏi trình đọc màn hình)
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(4);
        divLp.bottomMargin = dp(6);
        divider = ui.divider();
        root.addView(divider, divLp);
        mini = button("", v -> showTab(TAB_NOW, true));
        mini.setSingleLine(true);
        mini.setEllipsize(android.text.TextUtils.TruncateAt.END);
        root.addView(mini, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        controls = new LinearLayout(this);
        controls.setPadding(0, 0, 0, dp(6));
        Button prevBtn = small(button("Bài trước", new View.OnClickListener() {
            public void onClick(View v) { svc().prev(); }
        }));
        attachActions(prevBtn, new Acts() {
            public List<Act> get() { return folderActs(-1); }
        }, 0);
        controls.addView(prevBtn, weight());
        Button backBtn = small(button("Tua lùi", new View.OnClickListener() {
            public void onClick(View v) {
                MusicService m = svc();
                m.seekBy(-m.seekStep());
            }
        }));
        attachActions(backBtn, new Acts() {
            public List<Act> get() { return seekActs(-1); }
        }, 0);
        controls.addView(backBtn, weight());
        playBtn = button("Phát", true, new View.OnClickListener() {
            public void onClick(View v) { togglePlayback(); }
        });
        ui.controlButton(playBtn, true);
        attachActions(playBtn, new Acts() {
            public List<Act> get() { return quickActs(); }
        }, 0);
        controls.addView(playBtn, weight());
        Button fwdBtn = small(button("Tua tới", new View.OnClickListener() {
            public void onClick(View v) {
                MusicService m = svc();
                m.seekBy(m.seekStep());
            }
        }));
        attachActions(fwdBtn, new Acts() {
            public List<Act> get() { return seekActs(1); }
        }, 0);
        controls.addView(fwdBtn, weight());
        Button nextBtn = small(button("Bài tiếp", new View.OnClickListener() {
            public void onClick(View v) { svc().next(false); }
        }));
        attachActions(nextBtn, new Acts() {
            public List<Act> get() { return folderActs(1); }
        }, 0);
        controls.addView(nextBtn, weight());
        root.addView(controls);

        tabBar = new LinearLayout(this);
        tabBar.setPadding(0, dp(2), 0, dp(2));
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int k = BROWSE[i];
            tabBtns[i] = button(TAB_NAMES[i], new View.OnClickListener() {
                public void onClick(View v) { showTab(k, true); }
            });
            ui.tabButton(tabBtns[i], k == tab);
            tabBtns[i].setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setSelected(tab == k);
                }
            });
            tabBar.addView(tabBtns[i], weight());
        }
        root.addView(tabBar);
        setContentView(root);
    }

    private Button small(Button b) {
        if (ui != null) ui.controlButton(b, false);
        else {
            b.setTextSize(12);
            b.setPadding(dp(2), b.getPaddingTop(), dp(2), b.getPaddingBottom());
        }
        return b;
    }

    private void togglePlayback() {
        if (waitingToPlay) {
            ++playRequest;
            waitingToPlay = false;
            MusicService m = MusicService.inst;
            if (m != null) m.pause();
            refreshNow();
        } else {
            MusicService m = MusicService.inst;
            if (m != null) m.toggle();
        }
    }

    private void setPlayLabel(String action) {
        if (!action.contentEquals(playBtn.getText())) playBtn.setText(action);
    }

    /** Trình phát chưa khởi động xong. */
    static class NotReady extends IllegalStateException {
    }

    MusicService svc() {
        MusicService.ensure(this);
        MusicService m = MusicService.inst;
        if (m == null) throw new NotReady();
        return m;
    }

    // Thao tác bấm lúc trình phát đang khởi động: giữ lại, làm ngay khi trình phát sẵn sàng (không báo gì)
    private final List<Runnable> pendingActs = new ArrayList<>();
    private long pendingSince;
    private final Runnable pendingPoll = new Runnable() {
        public void run() {
            if (MusicService.inst != null) {
                List<Runnable> l = new ArrayList<>(pendingActs);
                pendingActs.clear();
                for (Runnable r : l) {
                    try {
                        r.run();
                    } catch (Exception ignored) {
                    }
                }
            } else if (System.currentTimeMillis() - pendingSince < 8000) {
                h.postDelayed(this, 30);
            } else {
                pendingActs.clear();
                if (waitingToPlay && MusicService.listener == MusicActivity.this) {
                    waitingToPlay = false;
                    refreshNow();
                    say("Không mở được trình phát nhạc");
                }
            }
        }
    };

    private void whenReady(Runnable r) {
        MusicService.ensure(this);
        if (pendingActs.isEmpty()) {
            pendingSince = System.currentTimeMillis();
            h.postDelayed(pendingPoll, 30);
        }
        pendingActs.add(r);
    }

    @Override
    void safely(final Runnable r) {
        try {
            r.run();
        } catch (NotReady e) {
            whenReady(r);
        } catch (IllegalStateException ignored) {
        }
    }

    /** Nút bấm: nếu trình phát chưa sẵn sàng thì chờ rồi làm, không làm ứng dụng bị đóng. */
    @Override
    Button button(String label, final View.OnClickListener l) {
        return super.button(label, new View.OnClickListener() {
            public void onClick(final View v) {
                try {
                    l.onClick(v);
                } catch (NotReady e) {
                    whenReady(new Runnable() {
                        public void run() { l.onClick(v); }
                    });
                } catch (IllegalStateException ignored) {
                }
            }
        });
    }

    @Override
    void run(final Act a) {
        try {
            a.run.run();
        } catch (NotReady e) {
            whenReady(new Runnable() {
                public void run() { MusicActivity.super.run(a); }
            });
        } catch (IllegalStateException e) {
            // bỏ qua như trước
        } catch (Exception e) {
            MmInit.log(this, "Thao tác: " + a.label, MmInit.stack(e), false);
            say("Không thực hiện được");
        }
    }

    private void savePage(Bundle state) {
        state.putInt("st_tab", tab);
        if (curDir != null) state.putString("st_dir", curDir.getPath());
        state.putInt("st_lib_mode", libMode);
        state.putString("st_lib_group", libGroup);
        state.putString("st_open_list", openList);
        state.putInt("st_group", settingsGroup);
        state.putInt("st_last_row", lastRow);
        state.putInt("st_first", list.getFirstVisiblePosition());
        View top = list.getChildAt(0);
        if (top != null) state.putInt("st_top", top.getTop());
        if (tab == SEARCH) {
            state.putInt("st_origin", searchSource);
            state.putInt("st_scope", scope);
            state.putString("st_query", searchEd.getText().toString());
        }
    }

    private void restorePage(Bundle state) {
        String dir = state.getString("st_dir");
        curDir = dir == null ? null : new File(dir);
        if (curDir != null && !curDir.isDirectory()) curDir = null;
        libMode = state.getInt("st_lib_mode", 0);
        if (libMode < 0 || libMode >= LIB_MODES.length) libMode = 0;
        libGroup = state.getString("st_lib_group");
        openList = state.getString("st_open_list");
        settingsGroup = state.getInt("st_group", -1);
        if (settingsGroup >= GROUPS.length) settingsGroup = -1;
        int target = state.getInt("st_tab", TAB_LIB);
        restoring = true;
        try {
            if (target == SEARCH) {
                searchSource = state.getInt("st_origin", TAB_LIB);
                scope = state.getInt("st_scope", GLOBAL);
                String query = state.getString("st_query", "");
                searchEd.setText(query);
                searchEd.setSelection(query.length());
                if (!query.equals(lastOnlineQuery)) onlineResults.clear();
            }
            showTab(target, false);
        } finally {
            restoring = false;
        }
        if (isOnlineSearch() && onlineResults.isEmpty() && searchEd.length() > 0)
            triggerOnlineSearch(false);
        lastRow = state.getInt("st_last_row", -1);
        if (tab != TAB_NOW) {
            list.setSelectionFromTop(state.getInt("st_first", 0), state.getInt("st_top", 0));
            if (lastRow >= 0 && lastRow < items.size() && !returning) {
                final int row = lastRow, generation = screenGeneration;
                list.post(() -> {
                    if (screenGeneration != generation) return;
                    View v = list.getChildAt(row - list.getFirstVisiblePosition());
                    if (v != null) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                });
            }
        }
    }

    private boolean returning;

    private void closePage() {
        int from = tab;
        if (history.isEmpty()) showTab(TAB_LIB, true);
        else {
            returning = true;
            try { restorePage(history.remove(history.size() - 1)); }
            finally { returning = false; }
            if (from == TAB_NOW && mini.isShown()) focus(mini);
            else if (from == SEARCH && find.isShown()) focus(find);
            else if (from == TAB_SET && options.isShown()) focus(options);
            else if (lastRow < 0) focus(titleTv);
        }
    }

    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(searchEd.getWindowToken(), 0);
        searchEd.clearFocus();
    }

    void showTab(int t, boolean speak) {
        boolean changed = t != tab;
        if (changed && !restoring) {
            if (t == TAB_SET || t == TAB_NOW || t == SEARCH) {
                if (history.size() >= 16) history.remove(0);
                Bundle previous = new Bundle();
                savePage(previous);
                history.add(previous);
            } else history.clear();
            if (t == TAB_SET) settingsGroup = -1;
            if (t == SEARCH) {
                searchSource = tab;
                scope = hasLocalScope() ? LOCAL : GLOBAL;
                searchEd.setText("");
                onlineResults.clear();
                lastOnlineQuery = "";
            }
        }
        if (changed && tab == SEARCH) {
            stopSearch();
            hideKeyboard();
        }
        if (changed) {
            selMode = false;
            selected.clear();
            lastRow = -1;
            screenGeneration++;
        }
        tab = t;
        updatePermBtn();
        ((View) nowPane.getParent()).setVisibility(t == TAB_NOW ? View.VISIBLE : View.GONE);
        listPane.setVisibility(t == TAB_NOW ? View.GONE : View.VISIBLE);
        searchRow.setVisibility(t == SEARCH ? View.VISIBLE : View.GONE);
        backPage.setVisibility(t == TAB_SET || t == TAB_NOW || t == SEARCH ? View.VISIBLE : View.GONE);
        find.setVisibility(t == TAB_SET || t == SEARCH ? View.GONE : View.VISIBLE);
        options.setVisibility(t == TAB_SET ? View.GONE : View.VISIBLE);
        tabBar.setVisibility(t == TAB_LIB || t == TAB_FOLDER || t == TAB_LISTS ? View.VISIBLE : View.GONE);
        for (int i = 0; i < tabBtns.length; i++) {
            tabBtns[i].setSelected(BROWSE[i] == t);
            ui.tabButton(tabBtns[i], BROWSE[i] == t);
        }
        if (t != TAB_NOW) {
            reloadList(-1);
            if (changed && !restoring) list.setSelection(0);
        }
        refreshNow();
        if (speak && changed) focus(titleTv);
    }

    private void openSearch() {
        if (tab == TAB_SET) return;
        if (tab != SEARCH) showTab(SEARCH, false);
        searchEd.requestFocus();
        focus(searchEd);
        searchEd.post(() -> {
            if (tab != SEARCH || !searchEd.hasFocus()) return;
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(searchEd, 0);
        });
    }

    private void stopSearch() {
        h.removeCallbacks(onlineSearchDebounce);
        onlineSearchGen++;
        onlineSearching = false;
    }

    @Override public void onDestroy() {
        detachBack();
        if (optionSheet != null) optionSheet.dispose();
        stopSearch();
        super.onDestroy();
    }

    private boolean isOnlineSearch() { return tab == SEARCH && scope == NETWORK; }

    private boolean hasLocalScope() {
        return (searchSource == TAB_NOW && MusicService.inst != null && !MusicService.inst.queue.isEmpty()) ||
                searchSource == TAB_FOLDER || searchSource == TAB_LISTS ||
                (searchSource == TAB_LIB && (libMode != 0 || libGroup != null));
    }

    private String contextLabel() {
        if (searchSource == TAB_NOW) return "Hàng đợi";
        if (searchSource == TAB_FOLDER) return curDir == null ? "Bộ nhớ" : "Thư mục này";
        if (searchSource == TAB_LISTS) return openList == null ? "Danh sách phát" : "Danh sách này";
        return libGroup == null ? LIB_MODES[libMode] : "Nhóm này";
    }

    private void chooseScope() {
        List<Act> choices = new ArrayList<>();
        if (hasLocalScope()) choices.add(new Act(contextLabel(), () -> setScope(LOCAL)));
        choices.add(new Act("Toàn bộ thư viện", () -> setScope(GLOBAL)));
        choices.add(new Act("Trực tuyến", () -> setScope(NETWORK)));
        showActs("Phạm vi tìm kiếm", choices);
    }

    private void setScope(int next) {
        if (tab != SEARCH || next == scope) return;
        stopSearch();
        selMode = false;
        selected.clear();
        lastRow = -1;
        scope = next;
        updatePermBtn();
        onlineResults.clear();
        reloadList(-1);
        if (scope == NETWORK && searchEd.length() != 0) triggerOnlineSearch(true);
        else focus(searchEd);
    }

    private int browseContext() {
        return tab == SEARCH ? (scope == LOCAL ? searchSource : TAB_LIB) : tab;
    }

    // =====================================================================
    //  TAB ĐANG PHÁT
    // =====================================================================

    public void onState() {
        if (optionSheet != null) optionSheet.refreshIfNeeded();
        refreshNow(); // nút Phát nằm ở mọi tab
        if (tab == SEARCH && scope == LOCAL && searchSource == TAB_NOW) reloadList(-1);
        else if (tab != TAB_NOW) adapter.notifyDataSetChanged(); // cập nhật chữ "đang phát"
    }

    public void onSay(String text) {
        say(text);
    }

    private String positionText() {
        MusicService m = MusicService.inst;
        if (m == null || m.current() == null) return "chưa có bài";
        return Mm.spoken(m.position()) + " trên " + Mm.spoken(m.duration());
    }

    private void refreshNow() {
        MusicService m = MusicService.inst;
        boolean hasTrack = m != null && m.current() != null;
        boolean show = hasTrack || waitingToPlay;
        controls.setVisibility(show ? View.VISIBLE : View.GONE);
        for (int i = 0; i < controls.getChildCount(); i++) {
            View v = controls.getChildAt(i);
            if (v != playBtn) v.setEnabled(hasTrack && !waitingToPlay);
        }
        setPlayLabel(waitingToPlay ? "Hủy phát" : m == null ? "Phát" : m.playbackAction());
        divider.setVisibility(show ? View.VISIBLE : View.GONE);
        mini.setVisibility(hasTrack && tab != TAB_SET && tab != TAB_NOW ? View.VISIBLE : View.GONE);
        if (hasTrack) {
            String label = m.title;
            if (label == null || label.isEmpty()) label = Mm.title(m.current());
            if (!label.contentEquals(mini.getText())) {
                mini.setText(label);
                mini.setContentDescription("Mở trình phát: " + label);
            }
        }
        if (tab == TAB_NOW) titleTv.setText(hasTrack ? mini.getText() : "Chưa phát bài nào");
        if (m == null) {
            infoTv.setText("Chọn bài trong Thư viện, Thư mục hoặc Danh sách");
            if (downloadOnlineBtn != null) downloadOnlineBtn.setVisibility(View.GONE);
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (m.current() == null) {
            sb.append("Chọn bài trong Thư viện, Thư mục hoặc Danh sách");
        } else {
            if (m.artist.length() > 0) sb.append(m.artist).append(". ");
            sb.append("Bài ").append(m.index + 1).append(" trên ").append(m.queue.size());
            if (m.queueName.length() > 0) sb.append(", ").append(m.queueName);
            sb.append(".");
            if (Math.abs(m.speed - 1f) > 0.01f) sb.append(" Tốc độ ").append(m.speed).append(".");
            if (m.sleepAt > 0) sb.append(" Hẹn tắt sau ").append(Mm.spoken(m.sleepAt - System.currentTimeMillis())).append(".");
            if (m.sleepEndOfTrack) sb.append(" Hẹn tắt khi hết bài.");
        }
        infoTv.setText(sb.toString());
        repeatBtn.setText(MusicService.REPEAT_NAMES[m.repeat]);
        shuffleBtn.setText("Ngẫu nhiên: " + (m.shuffle ? "bật" : "tắt"));
        queueBtn.setText("Hàng đợi, " + m.queue.size() + " bài");
        if (downloadOnlineBtn != null) {
            downloadOnlineBtn.setVisibility(MmOnlineExtractor.isOnlineUri(m.current()) ? View.VISIBLE : View.GONE);
        }
        updateSeek();
    }

    private void updateSeek() {
        MusicService m = MusicService.inst;
        if (m == null || userSeeking) return;
        int d = (int) m.duration();
        seek.setMax(Math.max(1, d));
        seek.setProgress((int) m.position());
    }

    private final Runnable progress = new Runnable() {
        public void run() {
            if (tab == TAB_NOW) updateSeek();
            h.postDelayed(this, 1000);
        }
    };

    /** Menu Thao tác của nút Phát: các chế độ lặp lại, đọc thời gian. */
    private List<Act> quickActs() {
        List<Act> a = new ArrayList<>();
        // Đọc từ cài đặt đã lưu: hàm này chạy cả khi trình đọc màn hình hỏi thao tác lúc dịch vụ chưa sẵn sàng
        MusicService ms = MusicService.inst;
        int cur = ms != null ? ms.repeat : prefs.getInt("repeat", MusicService.REPEAT_OFF);
        // Thứ tự: Dừng khi hết bài, Tắt lặp lại, Lặp lại bài đang phát, Lặp lại cả danh sách
        int[] order = {MusicService.REPEAT_STOP, MusicService.REPEAT_OFF, MusicService.REPEAT_ONE, MusicService.REPEAT_ALL};
        for (int i : order) {
            final int k = i;
            a.add(new Act((k == cur ? "Đang dùng: " : "") + MusicService.REPEAT_NAMES[i], new Runnable() {
                public void run() {
                    MusicService m = MusicService.inst;
                    if (m != null) m.setRepeat(k);
                    else prefs.edit().putInt("repeat", k).apply(); // trình phát đọc lại khi khởi động xong
                    say(MusicService.REPEAT_NAMES[k]);
                }
            }));
        }
        a.add(new Act("Đọc thời gian", new Runnable() {
            public void run() { say(positionText()); }
        }));
        return a;
    }

    private static final int[] SEEK_SECS = {5, 10, 15, 30, 60};

    /** Thao tác của nút Tua lùi (dir=-1) và Tua tới (dir=1). */
    private List<Act> seekActs(final int dir) {
        List<Act> a = new ArrayList<>();
        for (int i = 0; i < SEEK_SECS.length; i++) {
            final int sec = SEEK_SECS[i];
            String amount = sec < 60 ? sec + " giây" : "1 phút";
            a.add(new Act((dir > 0 ? "Tua tới " : "Tua lùi ") + amount, new Runnable() {
                public void run() {
                    MusicService m = svc();
                    m.seekBy(dir * sec * 1000L);
                    say(Mm.spoken(m.position()));
                }
            }));
        }
        return a;
    }

    /** Thao tác của nút Bài trước (dir=-1) và Bài tiếp (dir=1). */
    private List<Act> folderActs(final int dir) {
        List<Act> a = new ArrayList<>();
        if (MusicService.inst == null || !isLocalFile(MusicService.inst.current())) return a;
        a.add(new Act(dir > 0 ? "Thư mục tiếp" : "Thư mục trước", new Runnable() {
            public void run() { svc().nextFolder(dir, svc().playing); }
        }));
        return a;
    }

    /** Menu chung; cài đặt không phụ thuộc vào dịch vụ phát nhạc. */
    private void nowMenu() {
        returnToOptions = true;
        MmOptionSheet.open(this, "Tùy chọn khác", sheet -> {
            // Always available, even if the queue is empty or the service is starting.
            MmSpatialMenus.addEntry(this, sheet);
            for (Act action : nowActions()) {
                sheet.action(action.label, action.label, () -> {
                    if (!action.keep) {
                        returnToOptions = false;
                        sheet.close();
                    }
                    run(action);
                });
            }
        });
    }

    private List<Act> nowActions() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Cài đặt", () -> showTab(TAB_SET, true)));
        final MusicService m = MusicService.inst;
        if (m == null || m.current() == null) return a;
        a.add(new Act("Tốc độ: " + m.speed, new Runnable() {
            public void run() { speedMenu(); }
        }));
        a.add(new Act("Hẹn giờ tắt" + sleepState(m), new Runnable() {
            public void run() { sleepMenu(); }
        }));
        final String cur = m.current();
        if (cur != null) {
            a.add(new Act("Đánh dấu vị trí này", new Runnable() {
                public void run() { promptAddBookmark(cur, m.position()); }
            }));
            int markCount = MmMarks.list(prefs, cur).size();
            if (markCount > 0) a.add(new Act("Dấu trang âm thanh (" + markCount + ")", new Runnable() {
                public void run() { bookmarksMenu(cur, null, null, false); }
            }));
            if (m.position() > 5000 || m.savedResumeOf(cur) > 5000) {
                a.add(new Act("Phát lại từ đầu", new Runnable() {
                    public void run() {
                        m.clearResume(cur);
                        m.seekTo(0);
                        if (!m.playing) m.toggle();
                        say("Phát lại từ đầu");
                    }
                }));
            }
            final boolean fav = Mm.isFav(MusicActivity.this, cur);
            a.add(new Act(fav ? "Bỏ khỏi Yêu thích" : "Thêm vào Yêu thích", new Runnable() {
                public void run() {
                    say(Mm.toggleFav(MusicActivity.this, cur) ? "Đã thêm vào Yêu thích" : "Đã bỏ khỏi Yêu thích");
                }
            }, true));
            a.add(new Act("Thêm vào danh sách phát", new Runnable() {
                public void run() { addToPlaylist(one(cur)); }
            }));
        }
        List<Act> more = new ArrayList<>();
        more.add(new Act("Tua đến phút", new Runnable() {
            public void run() { jumpTo(); }
        }));
        more.add(new Act("Đường ra âm thanh", new Runnable() {
            public void run() { outputMenu(); }
        }));
        if (cur != null) {
            more.add(new Act("Thông tin bài", new Runnable() {
                public void run() { info(cur); }
            }));
            if (hasLyricsPlugin() && findLyricsText(cur) != null) {
                more.add(new Act("Mở lời bài hát", new Runnable() {
                    public void run() { openInLyricsApp(cur, null, null, false); }
                }));
            }
            more.add(new Act("Tự tìm thông tin bài", new Runnable() {
                public void run() { autoInfo(cur); }
            }));
            more.add(new Act("Sửa thông tin bài", new Runnable() {
                public void run() { editForm(cur, currentMeta(cur), null); }
            }));
            if (!cur.startsWith("content:") && !MmOnlineExtractor.isOnlineUri(cur)) more.add(new Act("Mở thư mục chứa bài", new Runnable() {
                public void run() {
                    if (cur.startsWith("content:")) return;
                    curDir = new File(cur).getParentFile();
                    showTab(TAB_FOLDER, true);
                }
            }));
            if (!MmOnlineExtractor.isOnlineUri(cur)) more.add(new Act("Chia sẻ", new Runnable() {
                public void run() { share(one(cur)); }
            }));
            if (isLocalFile(cur)) more.add(new Act("Xoá tệp", new Runnable() {
                public void run() { askDelete(one(cur)); }
            }));
        }
        addGroup(a, "Chi tiết và thao tác với bài", more);
        return a;
    }

    private String sleepState(MusicService m) {
        if (m.sleepEndOfTrack) return ", hết bài này";
        if (m.sleepTracksLeft > 0) return ", sau " + m.sleepTracksLeft + " bài";
        if (m.sleepEndOfFolder) return m.folderQueue ? ", hết thư mục" : ", hết hàng đợi";
        if (m.sleepAt > 0) return ", còn " + Mm.spoken(m.sleepAt - System.currentTimeMillis());
        return ", tắt";
    }

    private void speedMenu() {
        MmOptionSheet.open(this, "Tốc độ phát", s -> {
            MusicService music = svc();
            int current = Math.round(music.selectedSpeed() * 10);
            int max = music.usesOriginalTransport() ? 20 : 30;
            for (int i = 5; i <= max; i++) {
                int k = i;
                s.radio(k == 10 ? "Bình thường" : k / 10f + "×", k == current, () -> {
                    if (k != current) svc().setSpeed(k / 10f);
                    s.close();
                });
            }
        });
    }

    private void sleepMenu() {
        MmOptionSheet.open(this, "Hẹn giờ tắt", s -> {
            MusicService m = svc();
            if (m.sleepAt > 0 || m.sleepEndOfTrack || m.sleepTracksLeft > 0 || m.sleepEndOfFolder) {
                s.action("cancel", "Hủy hẹn giờ" + sleepState(m), () -> {
                    svc().sleepIn(0);
                    say("Đã hủy hẹn giờ");
                });
            }
            if (m.current() == null) return;
            s.child("Theo thời gian", "", sub -> {
                for (int minutes : new int[]{10, 15, 20, 30, 45, 60, 90, 120}) {
                    sub.action("m" + minutes, minutes + " phút", () -> {
                        svc().sleepIn(minutes);
                        sub.close();
                    });
                }
            });
            // Track counters run in onTrackEnd, which crossfade bypasses. Repeat-stop
            // already stops after this track. An active timer can always be cancelled.
            if (m.repeat == MusicService.REPEAT_STOP) return;
            boolean crossfade = m.repeat != MusicService.REPEAT_ONE && m.queue.size() > 1
                    && prefs.getInt("crossfade_sec", 0) > 0;
            if (!crossfade) s.child("Theo số bài", "", sub -> {
                MusicService current = svc();
                if (current.current() == null || current.repeat == MusicService.REPEAT_STOP) return;
                boolean continues = current.repeat != MusicService.REPEAT_OFF
                        || (current.folderQueue && prefs.getBoolean("next_folder", true));
                for (int count : new int[]{1, 2, 3, 5}) {
                    if (!continues && count > 1 && count > current.queue.size() - current.index) continue;
                    boolean selected = count == 1 ? current.sleepEndOfTrack || current.sleepTracksLeft == 1
                            : current.sleepTracksLeft == count;
                    String unit = current.repeat == MusicService.REPEAT_ONE ? " lượt" : " bài";
                    sub.radio(count == 1 ? "Hết bài này" : "Sau " + count + unit, selected, () -> {
                        if (count == 1) svc().sleepAfterTrack();
                        else svc().sleepAfterTracks(count);
                        sub.close();
                    });
                }
            });
            if (!m.sleepEndOfFolder && m.repeat == MusicService.REPEAT_OFF)
                s.action("end", m.folderQueue ? "Hết thư mục" : "Hết hàng đợi", () -> svc().sleepAfterFolder());
        });
    }

    private void jumpTo() {
        askText("Tua đến phút thứ mấy? Ví dụ 2 hoặc 2 30", "Phút", "", false, new Input() {
            public void done(String t) {
                String[] p = t.trim().split("[^0-9]+");
                try {
                    long ms = Long.parseLong(p[0]) * 60000L + (p.length > 1 ? Long.parseLong(p[1]) * 1000L : 0);
                    svc().seekTo(ms);
                    say("Đến " + Mm.spoken(ms));
                } catch (Exception e) {
                    say("Không hiểu thời gian");
                }
            }
        });
    }

    private void outputMenu() {
        if (Build.VERSION.SDK_INT < 23) {
            say("Cần Android 6 trở lên");
            return;
        }
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        List<Act> a = new ArrayList<>();
        a.add(new Act("Theo máy, tự chọn", new Runnable() {
            public void run() {
                svc().setOutput(null);
                say("Đã để máy tự chọn");
            }
        }));
        for (final AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            String name;
            if (t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) name = "Loa ngoài điện thoại";
            else if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) name = "Tai nghe có dây";
            else if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) name = "Bluetooth, " + d.getProductName();
            else if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET) name = "Thiết bị USB, soundcard";
            else continue;
            final String n = name;
            a.add(new Act(name, new Runnable() {
                public void run() { say(svc().setOutput(d) ? "Đã chuyển sang " + n : "Máy không cho chọn đường ra này"); }
            }));
        }
        showActs("Phát nhạc ra đâu", a);
    }

    private void preferenceMenu(String title, String key, int current, String[] labels, int[] values) {
        MmOptionSheet.open(this, title, s -> {
            for (int i = 0; i < labels.length; i++) {
                int value = values == null ? i : values[i];
                s.radio(labels[i], value == current, () -> {
                    if (value != current) prefs.edit().putInt(key, value).apply();
                    s.close();
                });
            }
        });
    }

    private void boostMenu() {
        MmOptionSheet.open(this, "Tăng âm lượng", s -> {
            int cur = prefs.getInt("boost", 0);
            for (int i = 0; i < MusicService.BOOST_NAMES.length; i++) {
                int k = i;
                s.radio(MusicService.BOOST_NAMES[k], k == cur, () -> {
                    if (k != cur) {
                        MusicService m = svc();
                        prefs.edit().putInt("boost", k).apply();
                        m.applyEffects();
                    }
                    s.close();
                });
            }
        });
    }

    /** Tìm kiếm trực tuyến đồng thời trên YouTube và SoundCloud với bộ lọc hiện tại. */
    private void triggerOnlineSearch(final boolean announce) {
        if (!isOnlineSearch() || isDestroyed() || isFinishing()) return;
        h.removeCallbacks(onlineSearchDebounce);
        final String q = searchEd.getText().toString().trim();
        if (q.isEmpty()) {
            if (announce) say("Hãy nhập từ khóa tìm kiếm trước");
            return;
        }
        final int gen = ++onlineSearchGen;
        final MmOnlineExtractor.FilterOptions snap = effectiveFilter();
        onlineSearching = true;
        lastOnlineQuery = q;
        onlineResults.clear();
        reloadList(-1);
        if (announce) say("Đang tìm " + q + " trên YouTube và SoundCloud...");
        new Thread(new Runnable() {
            public void run() {
                final List<MmOnlineExtractor.OnlineTrack> results =
                        MmOnlineExtractor.searchWithFilter(MusicActivity.this, q, snap);
                h.post(new Runnable() {
                    public void run() {
                        if (gen != onlineSearchGen || !isOnlineSearch() || isDestroyed() || isFinishing()) return;
                        onlineSearching = false;
                        onlineResults.clear();
                        onlineResults.addAll(results);
                        reloadList(-1);
                        if (MusicService.listener != MusicActivity.this) return;
                        if (results.isEmpty()) {
                            say("Không tìm thấy kết quả phù hợp");
                        } else {
                            String unit = snap.type == MmOnlineExtractor.TYPE_PLAYLIST ? " danh sách phát" : " bài hát";
                            say("Tìm thấy " + results.size() + unit);
                        }
                    }
                });
            }
        }, "MmOnlineSearch").start();
    }

    // Playlist results have neither track duration nor publication dates. Keep the song
    // preferences for the next switch back, but never apply or announce them here.
    private MmOnlineExtractor.FilterOptions effectiveFilter() {
        MmOnlineExtractor.FilterOptions f = onlineFilter.copy();
        if (f.type == MmOnlineExtractor.TYPE_PLAYLIST) {
            f.duration = MmOnlineExtractor.DUR_ALL;
            f.age = MmOnlineExtractor.AGE_ALL;
            f.sort = MmOnlineExtractor.SORT_RELEVANCE;
        }
        return f;
    }

    private void filterChanged() {
        if (!searchEd.getText().toString().trim().isEmpty()) triggerOnlineSearch(true);
        else reloadList(-1);
    }

    private void onlineFilterMenu() {
        MmOptionSheet.open(this, "Bộ lọc trực tuyến", s -> {
            MmOnlineExtractor.FilterOptions f = effectiveFilter();
            s.choice("Loại", MmOnlineExtractor.TYPE_NAMES, f.type,
                    k -> { onlineFilter.type = k; filterChanged(); });
            s.choice("Nguồn", MmOnlineExtractor.SOURCE_NAMES, f.source,
                    k -> { onlineFilter.source = k; filterChanged(); });
            if (f.type == MmOnlineExtractor.TYPE_SONG) {
                s.choice("Thời lượng", MmOnlineExtractor.DUR_NAMES, f.duration,
                        k -> { onlineFilter.duration = k; filterChanged(); });
                s.choice("Thời gian", MmOnlineExtractor.AGE_NAMES, f.age,
                        k -> { onlineFilter.age = k; filterChanged(); });
                s.choice("Sắp xếp", MmOnlineExtractor.SORT_NAMES, f.sort,
                        k -> { onlineFilter.sort = k; filterChanged(); });
            }
            if (f.type != MmOnlineExtractor.TYPE_SONG || f.source != MmOnlineExtractor.SOURCE_ALL
                    || f.age != MmOnlineExtractor.AGE_ALL || f.duration != MmOnlineExtractor.DUR_ALL
                    || f.sort != MmOnlineExtractor.SORT_RELEVANCE) {
                s.action("reset", "Đặt lại bộ lọc", () -> { onlineFilter.reset(); filterChanged(); });
            }
        });
    }

    private void playOnlineItem(final MmOnlineExtractor.OnlineTrack t) {
        if (t == null) return;
        final int request = ++playRequest;
        if (t.isPlaylist) {
            waitingToPlay = true;
            refreshNow();
            say("Đang mở danh sách phát " + t.title + "...");
            new Thread(new Runnable() {
                public void run() {
                    final List<MmOnlineExtractor.OnlineTrack> tracks =
                            MmOnlineExtractor.extractPlaylistTracks(MusicActivity.this, t);
                    h.post(new Runnable() {
                        public void run() {
                            if (request != playRequest || isFinishing() || isDestroyed()) return;
                            waitingToPlay = false;
                            if (tracks.isEmpty()) {
                                refreshNow();
                                say("Không tải được bài hát nào trong danh sách phát này");
                                return;
                            }
                            List<String> uris = new ArrayList<>();
                            for (MmOnlineExtractor.OnlineTrack tr : tracks) uris.add(tr.uri);
                            play(uris, 0, t.title, false);
                        }
                    });
                }
            }, "MmOnlinePlaylist").start();
            return;
        }
        List<String> allUris = new ArrayList<>();
        int idx = 0;
        for (MmOnlineExtractor.OnlineTrack r : onlineResults) {
            if (!r.isPlaylist) {
                if (r.uri.equals(t.uri)) idx = allUris.size();
                allUris.add(r.uri);
            }
        }
        if (allUris.isEmpty()) allUris.add(t.uri);
        play(allUris, idx, "Trực tuyến: " + lastOnlineQuery, false);
    }

    private void downloadOnlinePlaylist(final MmOnlineExtractor.OnlineTrack playlist) {
        if (playlist == null || !playlist.isPlaylist) return;
        say("Đang tải danh sách phát " + playlist.title + "...");
        new Thread(new Runnable() {
            public void run() {
                final List<MmOnlineExtractor.OnlineTrack> tracks =
                        MmOnlineExtractor.extractPlaylistTracks(MusicActivity.this, playlist);
                if (tracks.isEmpty()) {
                    h.post(new Runnable() {
                        public void run() { say("Không lấy được bài hát nào trong danh sách phát này"); }
                    });
                    return;
                }
                int ok = 0;
                final int total = tracks.size();
                for (MmOnlineExtractor.OnlineTrack tr : tracks) {
                    try {
                        File saved = MmOnlineCache.saveToOfflineMusic(MusicActivity.this, tr.uri);
                        if (saved != null && saved.isFile()) {
                            ok++;
                            try {
                                MediaScannerConnection.scanFile(MusicActivity.this,
                                        new String[]{saved.getAbsolutePath()}, null, null);
                            } catch (Throwable ignored) {}
                        }
                    } catch (Throwable ignored) {}
                }
                final int doneCount = ok;
                h.post(new Runnable() {
                    public void run() {
                        if (doneCount > 0) {
                            say("Đã tải xong " + doneCount + " trên " + total + " bài trong danh sách phát " + playlist.title);
                            rescan(false);
                        } else {
                            say("Không tải được bài hát nào trong danh sách phát " + playlist.title);
                        }
                    }
                });
            }
        }, "MmOnlinePlaylistDl").start();
    }

    private String onlineRowLabel(MmOnlineExtractor.OnlineTrack t) {
        StringBuilder sb = new StringBuilder(t.title);
        if (t.artist.length() > 0) sb.append(", ").append(t.artist);
        if (t.isPlaylist) {
            sb.append(", danh sách phát");
            if (t.streamCount > 0) sb.append(" ").append(t.streamCount).append(" bài");
        } else if (t.durationMs > 0) {
            sb.append(", ").append(shortTime(t.durationMs));
        }
        sb.append(", ").append(t.sourceName());
        MusicService m = MusicService.inst;
        if (!t.isPlaylist && m != null && t.uri.equals(m.current())) {
            sb.append(m.playing ? ", đang phát" : ", đang tạm dừng");
        }
        return sb.toString();
    }

    /** Hàng đợi: chạm đúp một bài để phát. */
    private void showQueue() {
        final MusicService m = svc();
        if (m.queue.isEmpty()) {
            say("Hàng đợi trống");
            return;
        }
        menu("Hàng đợi, " + m.queue.size() + " bài", new Menu() {
            public List<Act> build() {
                List<Act> a = new ArrayList<>();
                if (m.queue.size() >= 2) {
                    a.add(new Act("Trộn theo nhịp độ (BPM)", new Runnable() {
                        public void run() { m.autoMixQueueByBpm(null); }
                    }));
                }
                for (int i = 0; i < m.queue.size(); i++) {
                    final int k = i;
                    a.add(new Act((k == m.index ? "Đang phát: " : "") + (k + 1) + ". " + Mm.title(m.queue.get(i)), new Runnable() {
                        public void run() { m.playIndex(k, true); }
                    }));
                }
                return a;
            }
        }, m.index + (m.queue.size() >= 2 ? 1 : 0));
    }

    // =====================================================================
    //  CÁC TAB DANH SÁCH
    // =====================================================================

    private void setToolbar(Button... bs) {
        toolbar.removeAllViews();
        for (Button b : bs) toolbar.addView(b, weight());
        toolbar.setVisibility(bs.length == 0 ? View.GONE : View.VISIBLE);
    }

    /** Dựng lại danh sách của tab đang mở. focusAt: đứng vào dòng này. */
    void reloadList(int focusAt) {
        items.clear();
        String empty = "";
        if (tab == SEARCH) {
            buildSearch();
            if (isOnlineSearch() && onlineSearching) empty = "Đang tìm kiếm";
            else if (isOnlineSearch() && searchEd.length() == 0) empty = "Nhập tên bài hát hoặc danh sách phát";
            else empty = "Không tìm thấy kết quả phù hợp";
        } else if (tab == TAB_FOLDER) {
            buildFolder();
            empty = curDir == null ? "Không thấy bộ nhớ" : "Thư mục này không có nhạc";
        } else if (tab == TAB_LIB) {
            buildLibrary();
            empty = hasAudioPerm() ? "Không có bài nào" : "";
        } else if (tab == TAB_LISTS) {
            buildLists();
            empty = "Danh sách trống";
        } else if (tab == TAB_SET) {
            buildSettings();
        }
        if (selMode) addSelectionRows();
        emptyTv.setText(empty);
        emptyTv.setVisibility(items.isEmpty() && !empty.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
        if (focusAt >= 0 && !items.isEmpty()) focusListItem(list, Math.min(focusAt, items.size() - 1));
    }

    private String trackLabel(String path) {
        Mm.Track t = Mm.track(path);
        StringBuilder sb = new StringBuilder(t != null ? t.title : Mm.nameOf(path));
        if (t != null && t.artist.length() > 0) sb.append(", ").append(t.artist);
        if (t != null && t.duration > 0) sb.append(", ").append(shortTime(t.duration));
        MusicService m = MusicService.inst;
        if (m != null && path.equals(m.current())) sb.append(m.playing ? ", đang phát" : ", đang tạm dừng");
        return sb.toString();
    }

    /** "3 phút 20" cho ngắn khi đọc danh sách. */
    static String shortTime(long ms) {
        long s = ms / 1000;
        if (s >= 3600) return (s / 3600) + " giờ " + ((s % 3600) / 60) + " phút";
        return (s / 60) + " phút " + (s % 60);
    }

    // ----- Thư mục -----

    private void buildFolder() {
        if (curDir != null && !curDir.isDirectory()) curDir = null;
        if (curDir == null) {
            titleTv.setText("Bộ nhớ");
            setToolbar();
            File in = Mm.storageRoot();
            List<File> roots = Mm.storageRoots(this);
            int extIdx = 0;
            for (File r : roots) {
                String label;
                if (r.getPath().equals(in.getPath())) {
                    label = "Bộ nhớ trong";
                } else {
                    extIdx++;
                    label = r.getName().length() > 0 ? ("Thẻ nhớ / USB: " + r.getName()) : ("Thẻ nhớ ngoài " + extIdx);
                }
                Item it = new Item(Item.VOLUME, label);
                it.path = r.getPath();
                items.add(it);
            }
            Item music = new Item(Item.VOLUME, "Thư mục Music");
            music.path = new File(Mm.storageRoot(), "Music").getPath();
            if (new File(music.path).isDirectory()) items.add(music);
            Item dl = new Item(Item.VOLUME, "Thư mục Download");
            dl.path = new File(Mm.storageRoot(), "Download").getPath();
            if (new File(dl.path).isDirectory()) items.add(dl);
            return;
        }
        prefs.edit().putString("last_dir", curDir.getPath()).apply();
        final List<String> songs = Mm.audioIn(curDir);
        List<File> dirs = Mm.subDirs(curDir);
        titleTv.setText(curDir.getName() + ", " + dirs.size() + " thư mục, " + songs.size() + " bài");
        Button up = button("Lên trên", new View.OnClickListener() {
            public void onClick(View v) { folderUp(); }
        });
        if (songs.isEmpty()) setToolbar(up);
        else setToolbar(up, button("Phát cả thư mục", new View.OnClickListener() {
            public void onClick(View v) { play(songs, 0, curDir.getName(), true); }
        }));
        for (File d : dirs) {
            Item it = new Item(Item.FOLDER, d.getName() + ", thư mục");
            it.path = d.getPath();
            items.add(it);
        }
        for (String s : songs) {
            Item it = new Item(Item.TRACK, trackLabel(s));
            it.path = s;
            it.tracks = songs;
            it.key = curDir.getName();
            items.add(it);
        }
    }

    private void folderUp() {
        if (curDir == null) return;
        File root = Mm.storageRoot();
        File parent = curDir.getParentFile();
        String from = curDir.getPath();
        if (curDir.getPath().equals(root.getPath()) || parent == null || !parent.canRead()) curDir = null;
        else curDir = parent;
        reloadList(-1);
        // Đứng lại đúng thư mục vừa rời
        for (int i = 0; i < items.size(); i++) if (from.equals(items.get(i).path)) focusListItem(list, i);
    }

    // ----- Thư viện -----

    private void buildSearch() {
        String label = isOnlineSearch() ? "Trực tuyến" : scope == GLOBAL ? "Thư viện" : contextLabel();
        scopeBtn.setText(label);
        scopeBtn.setContentDescription("Phạm vi: " + label);
        searchEd.setHint(isOnlineSearch() ? "YouTube, SoundCloud" : "Tìm nhạc");
        if (isOnlineSearch()) {
            titleTv.setText("Tìm kiếm");
            Button filterBtn = button("Bộ lọc", new View.OnClickListener() {
                public void onClick(View v) { onlineFilterMenu(); }
            });
            filterBtn.setContentDescription("Bộ lọc: " + effectiveFilter().summary());
            Button searchBtn = button("Tìm", new View.OnClickListener() {
                public void onClick(View v) {
                    h.removeCallbacks(onlineSearchDebounce);
                    triggerOnlineSearch(true);
                }
            });
            setToolbar(filterBtn, searchBtn);
            for (MmOnlineExtractor.OnlineTrack t : onlineResults) {
                Item it = new Item(Item.ONLINE, onlineRowLabel(t));
                it.path = t.uri;
                it.onlineTrack = t;
                items.add(it);
            }
            return;
        }
        String q = Mm.fold(searchEd.getText().toString().trim());
        if (scope == GLOBAL) {
            List<String> paths = new ArrayList<>();
            for (Mm.Track t : Mm.library()) {
                if (matches(t.path, q)) paths.add(t.path);
            }
            for (String p : paths) items.add(trackItem(p, paths, "Thư viện"));
        } else {
            if (searchSource == TAB_NOW) {
                MusicService current = MusicService.inst;
                if (current != null) {
                    List<String> queue = new ArrayList<>(current.queue);
                    for (int i = 0; i < queue.size(); i++) {
                        Item it = trackItem(queue.get(i), queue, "Hàng đợi");
                        it.queuePosition = i;
                        items.add(it);
                    }
                }
            } else if (searchSource == TAB_FOLDER) buildFolder();
            else if (searchSource == TAB_LISTS) buildLists();
            else buildLibrary();
            List<String> paths = new ArrayList<>();
            List<Item> filtered = new ArrayList<>();
            for (Item it : items) {
                if (it.kind == Item.TRACK ? !matches(it.path, q) : !Mm.fold(it.label).contains(q)) {
                    continue;
                } else {
                    if (it.kind == Item.TRACK) {
                        paths.add(it.path);
                        if (it.queuePosition < 0) it.tracks = paths;
                    }
                    filtered.add(it);
                }
            }
            items.clear();
            items.addAll(filtered);
        }
        titleTv.setText("Tìm kiếm");
        setToolbar();
    }

    private boolean matches(String path, String query) {
        if (query.isEmpty()) return true;
        Mm.Track t = Mm.track(path);
        String meta = t == null ? Mm.title(path) : t.title + " " + t.artist + " " + t.album;
        return Mm.fold(meta + " " + Mm.nameOf(path) + " " + trackExt(path)).contains(query);
    }

    private void buildLibrary() {
        final List<Mm.Track> lib = Mm.library();
        if (libGroup != null) {
            titleTv.setText(libGroup);
            final List<String> paths = new ArrayList<>();
            for (Mm.Track t : lib) {
                String g = libMode == 1 ? t.artist : libMode == 2 ? t.album : trackExt(t.path);
                if (libGroup.equals(groupName(g))) paths.add(t.path);
            }
            setToolbar(button("Quay lại", new View.OnClickListener() {
                public void onClick(View v) { libBack(); }
            }), button("Phát tất cả", new View.OnClickListener() {
                public void onClick(View v) { play(paths, 0, libGroup, false); }
            }));
            for (String p : paths) items.add(trackItem(p, paths, libGroup));
            return;
        }
        titleTv.setText("Thư viện");
        setToolbar(button("Xem: " + LIB_MODES[libMode], new View.OnClickListener() {
            public void onClick(View v) { chooseLibMode(); }
        }), button("Quét lại", new View.OnClickListener() {
            public void onClick(View v) { rescan(true); }
        }));
        if (libMode == 0 || libMode == 3 || libMode == 4 || libMode == 5 || libMode == 6) {
            org.json.JSONObject resMap = null;
            if (libMode == 4) {
                try { resMap = new org.json.JSONObject(prefs.getString("resume", "{}")); } catch (Exception ignored) {}
            }
            List<Mm.Track> l = new ArrayList<>();
            for (Mm.Track t : lib) {
                if (libMode == 4 && (resMap == null || resMap.optLong(t.path, 0L) <= 0L)) continue;
                if (libMode == 5 && MmMarks.list(prefs, t.path).isEmpty()) continue;
                if (libMode == 6 && t.duration < 600000L) continue;
                l.add(t);
            }
            if (libMode == 3) {
                Collections.sort(l, new Comparator<Mm.Track>() {
                    public int compare(Mm.Track a, Mm.Track b) { return a.added == b.added ? 0 : a.added > b.added ? -1 : 1; }
                });
                if (l.size() > 100) l = new ArrayList<>(l.subList(0, 100));
            }
            final List<String> paths = new ArrayList<>();
            for (Mm.Track t : l) {
                paths.add(t.path);
            }
            for (String p : paths) items.add(trackItem(p, paths, LIB_MODES[libMode]));
            return;
        }
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (Mm.Track t : lib) {
            String g = groupName(libMode == 1 ? t.artist : libMode == 2 ? t.album : trackExt(t.path));
            List<String> l = groups.get(g);
            if (l == null) {
                l = new ArrayList<>();
                groups.put(g, l);
            }
            l.add(t.path);
        }
        List<String> names = new ArrayList<>(groups.keySet());
        Collections.sort(names, Mm.NATURAL);
        for (String n : names) {
            Item it = new Item(Item.GROUP, n + ", " + groups.get(n).size() + " bài");
            it.key = n;
            it.tracks = groups.get(n);
            items.add(it);
        }
    }

    private String groupName(String g) {
        return g == null || g.trim().length() == 0 ? "Không rõ" : g.trim();
    }

    private String trackExt(String path) {
        if (path == null) return "Khác";
        int d = path.lastIndexOf('.');
        if (d < 0 || d == path.length() - 1) return "Khác";
        return path.substring(d + 1).toUpperCase();
    }

    private Item trackItem(String p, List<String> context, String name) {
        Item it = new Item(Item.TRACK, trackLabel(p));
        it.path = p;
        it.tracks = context;
        it.key = name;
        return it;
    }

    private void chooseLibMode() {
        List<Act> a = new ArrayList<>();
        for (int i = 0; i < LIB_MODES.length; i++) {
            final int k = i;
            a.add(new Act((k == libMode ? "Đang xem: " : "") + LIB_MODES[i], new Runnable() {
                public void run() {
                    libMode = k;
                    libGroup = null;
                    reloadList(-1);
                    focus(titleTv);
                }
            }));
        }
        showActs("Xem thư viện theo", a);
    }

    private void libBack() {
        String from = libGroup;
        libGroup = null;
        reloadList(-1);
        for (int i = 0; i < items.size(); i++) if (from != null && from.equals(items.get(i).key)) focusListItem(list, i);
    }

    // ----- Danh sách phát -----

    private void buildLists() {
        if (openList != null) {
            final List<String> paths = listTracks(openList);
            titleTv.setText(listTitle(openList) + ", " + paths.size() + " bài");
            setToolbar(button("Quay lại", new View.OnClickListener() {
                public void onClick(View v) { listBack(); }
            }), button("Phát tất cả", new View.OnClickListener() {
                public void onClick(View v) { play(paths, 0, listTitle(openList), false); }
            }));
            for (String p : paths) items.add(trackItem(p, paths, listTitle(openList)));
            return;
        }
        titleTv.setText("Danh sách phát");
        setToolbar(button("Tạo danh sách mới", new View.OnClickListener() {
            public void onClick(View v) { newPlaylist(null); }
        }));
        for (String n : Mm.playlistNames(this)) items.add(listItem(n, n));
        items.add(listItem(RECENT, "Nghe gần đây"));
        items.add(listItem(MOST, "Nghe nhiều nhất"));
    }

    private Item listItem(String key, String title) {
        List<String> t = listTracks(key);
        Item it = new Item(Item.LIST, title + ", " + t.size() + " bài");
        it.key = key;
        it.tracks = t;
        return it;
    }

    private List<String> listTracks(String key) {
        if (RECENT.equals(key)) return Mm.existing(Mm.recent(this));
        if (MOST.equals(key)) return Mm.existing(Mm.mostPlayed(this));
        return Mm.existing(Mm.playlist(this, key));
    }

    private String listTitle(String key) {
        if (RECENT.equals(key)) return "Nghe gần đây";
        if (MOST.equals(key)) return "Nghe nhiều nhất";
        return key;
    }

    private boolean isUserList(String key) {
        return !RECENT.equals(key) && !MOST.equals(key);
    }

    private void listBack() {
        String from = openList;
        openList = null;
        reloadList(-1);
        for (int i = 0; i < items.size(); i++) if (from != null && from.equals(items.get(i).key)) focusListItem(list, i);
    }

    private void newPlaylist(final List<String> addPaths) {
        askText("Tên danh sách mới", "Ví dụ: Nhạc buổi sáng", "", false, new Input() {
            public void done(String n) {
                if (Mm.playlistNames(MusicActivity.this).contains(n)) {
                    say("Đã có danh sách tên này");
                    return;
                }
                Mm.savePlaylist(MusicActivity.this, n, addPaths == null ? new ArrayList<String>() : addPaths);
                say("Đã tạo " + n + (addPaths != null ? ", có " + addPaths.size() + " bài" : ""));
                if (browseContext() == TAB_LISTS) reloadList(-1);
            }
        });
    }

    void addToPlaylist(final List<String> paths) {
        List<Act> a = new ArrayList<>();
        for (final String n : Mm.playlistNames(this)) {
            a.add(new Act(n, new Runnable() {
                public void run() {
                    say(Mm.addTo(MusicActivity.this, n, paths) ? "Đã thêm vào " + n : "Đã có trong " + n);
                }
            }));
        }
        a.add(new Act("Tạo danh sách mới", new Runnable() {
            public void run() { newPlaylist(new ArrayList<>(paths)); }
        }));
        showActs("Thêm vào danh sách nào", a);
    }

    // ----- Cài đặt -----

    private void addSwitch(String label, final String key, boolean def) {
        final boolean on = prefs.getBoolean(key, def);
        Item row = new Item(Item.SETTING, label);
        row.checked = on;
        row.act = new Act(label, () -> {
            prefs.edit().putBoolean(key, !on).apply();
            if ("auto_play_headset".equals(key)) MusicService.syncBootReceiver(MusicActivity.this);
            if ("lib_video".equals(key)) rescan(false);
        }, true);
        items.add(row);
    }

    private void addSettingAct(Act x) {
        Item it = new Item(Item.SETTING, x.label);
        it.act = x;
        items.add(it);
    }

    private void buildSettings() {
        setToolbar();
        if (settingsGroup < 0) {
            titleTv.setText("Cài đặt");
            for (int i = 0; i < GROUPS.length; i++) {
                final int group = i;
                addSettingAct(new Act(GROUPS[i], () -> {
                    settingsGroup = group;
                    lastRow = -1;
                    reloadList(-1);
                    list.setSelection(0);
                    focus(titleTv);
                }));
            }
            return;
        }
        titleTv.setText(GROUPS[settingsGroup]);
        if (settingsGroup == 0) {
            final int step = prefs.getInt("seek_step", 10);
            addSettingAct(new Act("Mỗi lần tua: " + step + " giây", new Runnable() {
                public void run() {
                    String[] names = new String[SEEK_SECS.length];
                    for (int i = 0; i < names.length; i++) names[i] = SEEK_SECS[i] + " giây";
                    preferenceMenu("Mỗi lần tua", "seek_step", step, names, SEEK_SECS);
                }
            }));
            final int rm = prefs.getInt("resume_mode", 1);
            final String[] rmNames = {"Tắt", "Bài dài trên 10 phút", "Mọi bài"};
            addSettingAct(new Act("Nhớ chỗ nghe dở: " + rmNames[rm], new Runnable() {
                public void run() {
                    preferenceMenu("Nhớ chỗ nghe dở", "resume_mode", rm, rmNames, null);
                }
            }));
            addSwitch("Hết thư mục thì tự sang thư mục tiếp", "next_folder", true);
            addSwitch("Đọc tên bài khi chuyển bài", "announce", true);
            addSwitch("Âm lượng tăng, giảm dần khi phát, dừng", "fade", true);
            final int cfSec = prefs.getInt("crossfade_sec", 0);
            addSettingAct(new Act("Nối bài mượt (Crossfade): " + (cfSec == 0 ? "Tắt, liền mạch" : cfSec + " giây"), new Runnable() {
                public void run() {
                    preferenceMenu("Nối bài mượt", "crossfade_sec", cfSec,
                            new String[]{"Tắt", "2 giây", "4 giây"}, new int[]{0, 2, 4});
                }
            }));

        } else if (settingsGroup == 1) {
            final MusicService msSet = MusicService.inst;
            addSettingAct(new Act("Tăng âm lượng: " + MusicService.BOOST_NAMES[prefs.getInt("boost", 0)], new Runnable() {
                public void run() { boostMenu(); }
            }));
            addSwitch("Cân bằng âm lượng giữa các bài (ReplayGain)", "replay_gain", true);
            if (MmSpatialMenus.canOpenAudioControls(this)) {
                addSettingAct(new Act("Bộ chỉnh âm, tốc độ và cao độ", new Runnable() {
                    public void run() { MmSpatialMenus.openAudioControls(MusicActivity.this); }
                }));
            } else {
                int pitch = msSet == null ? 0 : Math.round(msSet.selectedPitchSemitones());
                String pitchLabel = pitch == 0 ? "Bình thường" : (pitch > 0 ? "+" : "") + pitch + " nửa cung";
                addSettingAct(new Act("Cao độ: " + pitchLabel, new Runnable() {
                    public void run() { MmSpatialMenus.pitchMenu(MusicActivity.this); }
                }));
                addSettingAct(new Act("Bù tai nghe: " + MmSpatialMenus.eqLabel(this), new Runnable() {
                    public void run() { MmSpatialMenus.headphoneEqMenu(MusicActivity.this); }
                }));
            }
            addSettingAct(new Act("Đưa âm thanh về mặc định: Tốc độ, cao độ, 3D, EQ", new Runnable() {
                public void run() {
                    confirm("Đưa tốc độ, cao độ, tăng âm lượng, bộ chỉnh âm, phòng âm thanh 3D và tư thế nghe về mặc định?", "Đồng ý", new Runnable() {
                        public void run() {
                            say(svc().resetSound()
                                    ? "Đã đưa âm thanh về mặc định"
                                    : "Không đưa được âm thanh về mặc định");
                            reloadList(lastRow);
                        }
                    });
                }
            }));

        } else if (settingsGroup == 2) {
            final int hm = prefs.getInt("headset_mode", 0);
            final String[] hmNames = {"Chuyển bài tiếp / trước", "Đánh dấu trang / Đọc tên bài"};
            addSettingAct(new Act("Bấm đúp, bấm ba nút tai nghe: " + hmNames[Math.max(0, Math.min(1, hm))], new Runnable() {
                public void run() {
                    preferenceMenu("Chế độ nút tai nghe", "headset_mode", hm, hmNames, null);
                }
            }));
            addSwitch("Dừng khi rút tai nghe", "pause_unplug", true);
            addSwitch("Tự phát khi kết nối tai nghe hoặc Bluetooth", "auto_play_headset", false);
            addSwitch("Tự phát tiếp sau cuộc gọi", "resume_after_call", true);
            addSwitch("Lắc máy gia hạn hẹn giờ thêm 10 phút", "shake_extend_sleep", true);

        } else {
            addSwitch("Thêm video vào thư viện", "lib_video", true);
            int exN = Mm.stringList(this, "lib_excluded").size();
            addSettingAct(new Act("Thư mục cho thư viện: " + (exN == 0 ? "Lấy tất cả" : "Bỏ " + exN + " thư mục"), new Runnable() {
                public void run() { libFoldersMenu(); }
            }));
            long cacheBytes = MmOnlineCache.cacheSizeBytes(this);
            String cacheMb = String.format(Locale.US, "%.1f MB", cacheBytes / 1048576.0);
            addSettingAct(new Act("Bộ nhớ đệm nhạc trực tuyến: " + cacheMb + " / 200 MB", new Runnable() {
                public void run() {
                    confirm("Xóa toàn bộ bộ nhớ đệm phát nhanh nhạc trực tuyến (không ảnh hưởng các bài đã tải về thư mục Music)?", "Xóa bộ nhớ đệm", new Runnable() {
                        public void run() {
                            long freed = MmOnlineCache.clearCache(MusicActivity.this);
                            say(String.format(Locale.US, "Đã xóa %.1f MB bộ nhớ đệm nhạc trực tuyến", freed / 1048576.0));
                            reloadList(lastRow);
                        }
                    });
                }
            }));
            addSettingAct(new Act("Đặt làm trình phát nhạc mặc định: Mở cài đặt", new Runnable() {
                public void run() { openDefaultPlayerSettings(); }
            }));
        }
    }

    // =====================================================================
    //  CHẠM VÀ MENU THAO TÁC CỦA TỪNG DÒNG
    // =====================================================================

    private void clicked(int pos) {
        if (pos >= items.size()) return;
        Item it = items.get(pos);
        lastRow = pos;
        if (tab == SEARCH && (it.kind == Item.FOLDER || it.kind == Item.VOLUME ||
                it.kind == Item.GROUP || it.kind == Item.LIST)) {
            hideKeyboard();
            int source = searchSource;
            if (!history.isEmpty()) history.remove(history.size() - 1);
            showTab(source, false);
        }
        if (selMode) {
            if (it.kind == Item.TRACK) {
                toggleSel(it.path);
                return;
            }
            if (it.kind == Item.SEL_ALL) {
                selectAll();
                return;
            }
            if (it.kind == Item.SEL_ACTS) {
                showActs(selected.size() + " bài đã chọn", selActs());
                return;
            }
            if (it.kind == Item.SEL_EXIT) {
                exitSel(true);
                return;
            }
            // Đi sang thư mục, nhóm, danh sách khác: thôi chọn nhiều
            exitSel(false);
        }
        switch (it.kind) {
            case Item.VOLUME:
            case Item.FOLDER:
                curDir = new File(it.path);
                reloadList(-1);
                focus(titleTv);
                break;
            case Item.TRACK:
                if (it.queuePosition >= 0) {
                    MusicService player = svc();
                    if (it.queuePosition < player.queue.size() && it.path.equals(player.queue.get(it.queuePosition)))
                        player.playIndex(it.queuePosition, true);
                    else reloadList(-1);
                } else play(it.tracks, it.tracks.indexOf(it.path), it.key, browseContext() == TAB_FOLDER);
                break;
            case Item.GROUP:
                libGroup = it.key;
                reloadList(-1);
                focus(titleTv);
                break;
            case Item.LIST:
                openList = it.key;
                reloadList(-1);
                focus(titleTv);
                break;
            case Item.SETTING:
                run(it.act);
                if (it.act.keep) reloadList(pos);
                break;
            case Item.ONLINE:
                playOnlineItem(it.onlineTrack);
                break;
        }
    }

    void play(List<String> l, int start, String name, boolean folder) {
        playAt(l, start, name, folder, -1L);
    }

    void playAt(List<String> l, int start, String name, boolean folder, long seekMs) {
        if (l == null || l.isEmpty()) return;
        final int request = ++playRequest;
        waitingToPlay = false;
        final List<String> queue = new ArrayList<>(l);
        try {
            svc().playListAt(queue, Math.max(0, start), name, folder, seekMs);
        } catch (NotReady loading) {
            waitingToPlay = true;
            refreshNow();
            whenReady(() -> {
                if (request != playRequest || MusicService.listener != MusicActivity.this ||
                        isDestroyed() || isFinishing() || MusicService.inst == null) return;
                waitingToPlay = false;
                MusicService.inst.playListAt(queue, Math.max(0, start), name, folder, seekMs);
            });
        } catch (IllegalStateException ignored) {
        }
    }

    private void openDefaultPlayerSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 31) {
                intent = new Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
            } else {
                intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
            }
            host.startActivity(intent);
            say("Đã mở cài đặt mặc định. Khi mở tệp âm thanh từ ứng dụng khác, chọn Meridian Music rồi chọn Luôn chọn để đặt làm mặc định.");
        } catch (Exception e) {
            try {
                host.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
                say("Đã mở thông tin ứng dụng Meridian. Hãy chọn Mở theo mặc định.");
            } catch (Exception ignored) {
                say("Khi mở tệp âm thanh bất kỳ, hãy chọn Meridian Music rồi chọn Luôn chọn để đặt làm mặc định.");
            }
        }
    }

    private void promptAddBookmark(final String path, final long posMs) {
        final String suggested = "Dấu trang " + Mm.clock(posMs);
        askText("Đặt tên dấu trang tại " + Mm.clock(posMs), "Tên dấu trang", suggested, false, new Input() {
            public void done(String t) {
                if (MmMarks.save(prefs, path, null, posMs, t)) {
                    say("Đã lưu dấu trang tại " + Mm.spoken(posMs));
                } else {
                    say("Đã đạt tối đa " + MmMarks.LIMIT + " dấu trang cho bài này");
                }
            }
        });
    }

    private void bookmarksMenu(final String path, final List<String> tracks, final String listName, final boolean isFolder) {
        final List<MmMarks.Mark> marks = MmMarks.list(prefs, path);
        List<Act> a = new ArrayList<>();
        final MusicService m = svc();
        if (path.equals(m.current())) {
            a.add(new Act("Thêm dấu trang tại " + Mm.clock(m.position()), new Runnable() {
                public void run() { promptAddBookmark(path, m.position()); }
            }));
        }
        if (marks.isEmpty()) {
            if (a.isEmpty()) {
                say("Bài này chưa có dấu trang nào");
                return;
            }
        } else {
            for (final MmMarks.Mark mk : marks) {
                a.add(new Act(Mm.clock(mk.positionMs) + " — " + mk.title, new Runnable() {
                    public void run() { bookmarkItemMenu(path, mk, tracks, listName, isFolder); }
                }));
            }
        }
        showActs("Dấu trang âm thanh (" + marks.size() + ")", a);
    }

    private void bookmarkItemMenu(final String path, final MmMarks.Mark mk, final List<String> tracks, final String listName, final boolean isFolder) {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Phát từ dấu trang này (" + Mm.clock(mk.positionMs) + ")", new Runnable() {
            public void run() {
                MusicService m = svc();
                if (path.equals(m.current())) {
                    m.seekTo(mk.positionMs);
                    if (!m.playing) m.toggle();
                    say("Đến " + mk.title + ", " + Mm.spoken(mk.positionMs));
                } else if (tracks != null && !tracks.isEmpty()) {
                    playAt(tracks, Math.max(0, tracks.indexOf(path)), listName, isFolder, mk.positionMs);
                } else {
                    playAt(one(path), 0, Mm.nameOf(path), false, mk.positionMs);
                }
            }
        }));
        a.add(new Act("Đổi tên dấu trang", new Runnable() {
            public void run() {
                askText("Đổi tên dấu trang", "Tên mới", mk.title, false, new Input() {
                    public void done(String t) {
                        if (MmMarks.save(prefs, path, mk, mk.positionMs, t)) {
                            say("Đã đổi tên dấu trang");
                        }
                    }
                });
            }
        }));
        a.add(new Act("Xoá dấu trang", new Runnable() {
            public void run() {
                if (MmMarks.remove(prefs, path, mk)) {
                    say("Đã xoá dấu trang");
                }
            }
        }));
        showActs(mk.title + " (" + Mm.clock(mk.positionMs) + ")", a);
    }

    // =====================================================================
    //  CHỌN NHIỀU
    // =====================================================================

    private boolean selMode;
    private final java.util.LinkedHashSet<String> selected = new java.util.LinkedHashSet<>();

    /** Các bài đang hiện trong danh sách (phạm vi chọn). */
    private List<String> shownTracks() {
        List<String> l = new ArrayList<>();
        for (Item i : items) if (i.kind == Item.TRACK) l.add(i.path);
        return l;
    }

    private void addSelectionRows() {
        List<String> shown = shownTracks();
        boolean all = !shown.isEmpty() && selected.containsAll(shown);
        List<Item> top = new ArrayList<>();
        top.add(new Item(Item.SEL_ALL, all ? "Bỏ chọn tất cả" : "Chọn tất cả " + shown.size() + " bài"));
        top.add(new Item(Item.SEL_ACTS, "Thao tác với " + selected.size() + " bài đã chọn"));
        top.add(new Item(Item.SEL_EXIT, "Thoát chọn nhiều"));
        items.addAll(0, top);
    }

    private void enterSel(String first) {
        selMode = true;
        selected.clear();
        if (first != null) selected.add(first);
        reloadList(-1);
        focusTrackRow(first);
        say("Chọn nhiều. Đã chọn 1 bài");
    }

    private void exitSel(boolean speak) {
        if (!selMode) return;
        selMode = false;
        selected.clear();
        reloadList(Math.max(0, lastRow - 3));
        if (speak) say("Đã thoát chọn nhiều");
    }

    private void toggleSel(String p) {
        if (selected.contains(p)) selected.remove(p);
        else selected.add(p);
        boolean on = selected.contains(p);
        reloadList(-1);
        focusTrackRow(p);
        say((on ? "Đã chọn" : "Bỏ chọn") + ", " + selected.size() + " bài");
    }

    /** Đưa con trỏ trình đọc về đúng dòng bài p sau khi danh sách vẽ lại. */
    private void focusTrackRow(String p) {
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.kind == Item.TRACK && it.path.equals(p)) {
                lastRow = i;
                focusListItem(list, i);
                return;
            }
        }
    }

    private void selectAll() {
        List<String> shown = shownTracks();
        if (!shown.isEmpty() && selected.containsAll(shown)) {
            selected.removeAll(shown);
            reloadList(0);
            say("Đã bỏ chọn tất cả");
        } else {
            selected.addAll(shown);
            reloadList(0);
            say("Đã chọn " + selected.size() + " bài");
        }
    }

    /** Thao tác với các bài đã chọn. */
    private List<Act> selActs() {
        final List<String> sel = new ArrayList<>(selected);
        List<Act> a = new ArrayList<>();
        if (sel.isEmpty()) {
            a.add(new Act("Chưa chọn bài nào", new Runnable() {
                public void run() {}
            }));
            return a;
        }
        final int n = sel.size();
        a.add(new Act("Phát " + n + " bài", new Runnable() {
            public void run() {
                play(sel, 0, n + " bài đã chọn", false);
                exitSel(false);
            }
        }));
        a.add(new Act("Phát tiếp theo", new Runnable() {
            public void run() {
                svc().addNext(sel);
                say("Sẽ phát tiếp " + n + " bài");
                exitSel(false);
            }
        }));
        a.add(new Act("Thêm vào hàng đợi", new Runnable() {
            public void run() {
                svc().addToQueue(sel);
                say("Đã thêm " + n + " bài vào hàng đợi");
                exitSel(false);
            }
        }));
        a.add(new Act("Thêm vào Yêu thích", new Runnable() {
            public void run() {
                for (String p : sel) if (!Mm.isFav(MusicActivity.this, p)) Mm.toggleFav(MusicActivity.this, p);
                say("Đã thêm " + n + " bài vào Yêu thích");
                exitSel(false);
            }
        }));
        a.add(new Act("Thêm vào danh sách phát", new Runnable() {
            public void run() {
                addToPlaylist(sel);
                exitSel(false);
            }
        }));
        if (browseContext() == TAB_LISTS && openList != null && isUserList(openList)) {
            final String ln = openList;
            a.add(new Act("Bỏ " + n + " bài khỏi danh sách này", new Runnable() {
                public void run() {
                    List<String> l = Mm.playlist(MusicActivity.this, ln);
                    l.removeAll(sel);
                    Mm.savePlaylist(MusicActivity.this, ln, l);
                    say("Đã bỏ " + n + " bài");
                    exitSel(false);
                }
            }));
        }
        boolean canShare = true, canDelete = true;
        for (String path : sel) {
            if (MmOnlineExtractor.isOnlineUri(path)) canShare = false;
            if (!isLocalFile(path)) canDelete = false;
        }
        if (canShare) a.add(new Act("Chia sẻ", new Runnable() {
            public void run() { share(sel); }
        }));
        if (canDelete) a.add(new Act("Xoá " + n + " tệp", new Runnable() {
            public void run() {
                confirm("Xoá hẳn " + n + " tệp khỏi máy?", "Xoá", new Runnable() {
                    public void run() {
                        selMode = false;
                        selected.clear();
                        delete(sel);
                    }
                });
            }
        }));
        a.add(new Act("Thoát chọn nhiều", new Runnable() {
            public void run() { exitSel(true); }
        }));
        return a;
    }

    private List<String> one(String p) {
        List<String> l = new ArrayList<>();
        l.add(p);
        return l;
    }

    private List<Act> rowActs(final Item it) {
        List<Act> a = new ArrayList<>();
        if (selMode && it.kind == Item.TRACK) {
            final String sp = it.path;
            a.add(new Act(selected.contains(sp) ? "Bỏ chọn" : "Chọn", new Runnable() {
                public void run() { toggleSel(sp); }
            }));
            a.add(new Act("Thao tác với các bài đã chọn", new Runnable() {
                public void run() { showActs(selected.size() + " bài đã chọn", selActs()); }
            }));
            a.add(new Act("Thoát chọn nhiều", new Runnable() {
                public void run() { exitSel(true); }
            }));
            return a;
        }
        if (it.kind == Item.ONLINE && it.onlineTrack != null) {
            final MmOnlineExtractor.OnlineTrack ot = it.onlineTrack;
            a.add(new Act(ot.isPlaylist ? "Phát danh sách phát" : "Phát", new Runnable() {
                public void run() { playOnlineItem(ot); }
            }));
            if (!ot.isPlaylist) {
                a.add(new Act("Phát tiếp theo", new Runnable() {
                    public void run() {
                        svc().addNext(one(ot.uri));
                        say("Sẽ phát tiếp theo " + ot.title);
                    }
                }));
                a.add(new Act("Thêm vào hàng đợi", new Runnable() {
                    public void run() {
                        svc().addToQueue(one(ot.uri));
                        say("Đã thêm " + ot.title + " vào hàng đợi");
                    }
                }));
                a.add(new Act("Thêm vào danh sách phát", new Runnable() {
                    public void run() { addToPlaylist(one(ot.uri)); }
                }));
            }
            a.add(new Act("Tải xuống", new Runnable() {
                public void run() {
                    if (ot.isPlaylist) downloadOnlinePlaylist(ot);
                    else svc().downloadOnlineTrack(ot.uri);
                }
            }));
            return a;
        }
        if (it.kind == Item.TRACK) {
            final String p = it.path;
            a.add(new Act("Phát", new Runnable() {
                public void run() { play(it.tracks, it.tracks.indexOf(p), it.key, browseContext() == TAB_FOLDER); }
            }));
            if (svc().savedResumeOf(p) > 5000) {
                a.add(new Act("Phát lại từ đầu", new Runnable() {
                    public void run() {
                        svc().clearResume(p);
                        playAt(it.tracks, it.tracks.indexOf(p), it.key, browseContext() == TAB_FOLDER, 0L);
                    }
                }));
            }
            int markCount = MmMarks.list(prefs, p).size();
            if (markCount > 0) {
                a.add(new Act("Dấu trang âm thanh (" + markCount + ")", new Runnable() {
                    public void run() { bookmarksMenu(p, it.tracks, it.key, browseContext() == TAB_FOLDER); }
                }));
            }
            a.add(new Act("Phát tiếp theo", new Runnable() {
                public void run() {
                    svc().addNext(one(p));
                    say("Sẽ phát tiếp theo");
                }
            }));
            a.add(new Act("Thêm vào hàng đợi", new Runnable() {
                public void run() {
                    svc().addToQueue(one(p));
                    say("Đã thêm vào hàng đợi");
                }
            }));
            final boolean fav = Mm.isFav(this, p);
            a.add(new Act(fav ? "Bỏ khỏi Yêu thích" : "Thêm vào Yêu thích", new Runnable() {
                public void run() {
                    say(Mm.toggleFav(MusicActivity.this, p) ? "Đã thêm vào Yêu thích" : "Đã bỏ khỏi Yêu thích");
                    if (browseContext() == TAB_LISTS) reloadList(lastRow);
                }
            }));
            a.add(new Act("Chọn nhiều bài", new Runnable() {
                public void run() { enterSel(p); }
            }));
            List<Act> more = new ArrayList<>();
            more.add(new Act("Thêm vào danh sách phát", new Runnable() {
                public void run() { addToPlaylist(one(p)); }
            }));
            if (browseContext() == TAB_LISTS && openList != null && isUserList(openList)) {
                final String ln = openList;
                more.add(new Act("Bỏ khỏi danh sách này", new Runnable() {
                    public void run() {
                        List<String> l = Mm.playlist(MusicActivity.this, ln);
                        l.remove(p);
                        Mm.savePlaylist(MusicActivity.this, ln, l);
                        say("Đã bỏ");
                        reloadList(lastRow);
                    }
                }));
                List<String> playlist = Mm.playlist(this, ln);
                int slot = playlist.indexOf(p);
                if (slot > 0) more.add(new Act("Đưa lên một bậc", new Runnable() {
                    public void run() { moveInList(ln, p, -1); }
                }));
                if (slot >= 0 && slot + 1 < playlist.size()) more.add(new Act("Đưa xuống một bậc", new Runnable() {
                    public void run() { moveInList(ln, p, 1); }
                }));
            }
            more.add(new Act("Thông tin bài", new Runnable() {
                public void run() { info(p); }
            }));
            if (hasLyricsPlugin() && findLyricsText(p) != null) {
                more.add(new Act("Mở lời bài hát", new Runnable() {
                    public void run() { openInLyricsApp(p, it.tracks, it.key, browseContext() == TAB_FOLDER); }
                }));
            }
            more.add(new Act("Tự tìm thông tin bài", new Runnable() {
                public void run() { autoInfo(p); }
            }));
            more.add(new Act("Sửa thông tin bài", new Runnable() {
                public void run() { editForm(p, currentMeta(p), null); }
            }));
            if (browseContext() != TAB_FOLDER && isLocalFile(p)) {
                more.add(new Act("Mở thư mục chứa bài", new Runnable() {
                    public void run() {
                        curDir = new File(p).getParentFile();
                        showTab(TAB_FOLDER, true);
                    }
                }));
            }
            if (!MmOnlineExtractor.isOnlineUri(p)) more.add(new Act("Chia sẻ", new Runnable() {
                public void run() { share(one(p)); }
            }));
            if (isLocalFile(p)) more.add(new Act("Xoá tệp", new Runnable() {
                public void run() { askDelete(one(p)); }
            }));
            addGroup(a, "Thao tác khác", more);
        } else if (it.kind == Item.FOLDER || it.kind == Item.GROUP || it.kind == Item.LIST) {
            final List<String> tracks = it.kind == Item.FOLDER ? Mm.audioIn(new File(it.path)) : it.tracks;
            final String name = it.kind == Item.FOLDER ? new File(it.path).getName() : it.kind == Item.LIST ? listTitle(it.key) : it.key;
            final boolean isFolder = it.kind == Item.FOLDER;
            if (tracks.isEmpty()) {
                a.add(new Act(isFolder ? "Thư mục này không có bài nào ở ngay bên trong" : "Chưa có bài nào", new Runnable() {
                    public void run() {}
                }));
            } else {
                a.add(new Act("Phát " + tracks.size() + " bài", new Runnable() {
                    public void run() { play(tracks, 0, name, isFolder); }
                }));
                a.add(new Act("Phát ngẫu nhiên", new Runnable() {
                    public void run() {
                        List<String> l = new ArrayList<>(tracks);
                        Collections.shuffle(l);
                        play(l, 0, name, false);
                    }
                }));
                a.add(new Act("Thêm vào hàng đợi", new Runnable() {
                    public void run() {
                        svc().addToQueue(tracks);
                        say("Đã thêm " + tracks.size() + " bài vào hàng đợi");
                    }
                }));
                a.add(new Act("Thêm vào danh sách phát", new Runnable() {
                    public void run() { addToPlaylist(tracks); }
                }));
                if (isFolder) {
                    a.add(new Act("Xoá tất cả " + tracks.size() + " bài trong thư mục", new Runnable() {
                        public void run() { askDelete(new ArrayList<>(tracks)); }
                    }));
                }
            }
            if (it.kind == Item.LIST && isUserList(it.key) && !Mm.FAV.equals(it.key)) {
                final String key = it.key;
                List<Act> more = new ArrayList<>();
                more.add(new Act("Đổi tên danh sách", new Runnable() {
                    public void run() {
                        askText("Tên mới", "Tên danh sách", key, false, new Input() {
                            public void done(String n) {
                                Mm.renamePlaylist(MusicActivity.this, key, n);
                                say("Đã đổi tên");
                                reloadList(lastRow);
                            }
                        });
                    }
                }));
                more.add(new Act("Xoá danh sách", new Runnable() {
                    public void run() {
                        confirm("Xoá danh sách " + key + "? Các bài nhạc không bị xoá", "Xoá", new Runnable() {
                            public void run() {
                                Mm.deletePlaylist(MusicActivity.this, key);
                                say("Đã xoá danh sách");
                                reloadList(lastRow);
                            }
                        });
                    }
                }));
                addGroup(a, "Thao tác khác", more);
            }
        }
        return a;
    }

    private void moveInList(String name, String p, int dir) {
        List<String> l = Mm.playlist(this, name);
        int i = l.indexOf(p), j = i + dir;
        if (i < 0 || j < 0 || j >= l.size()) {
            say(dir < 0 ? "Đã ở đầu" : "Đã ở cuối");
            return;
        }
        Collections.swap(l, i, j);
        Mm.savePlaylist(this, name, l);
        say("Đã chuyển, vị trí " + (j + 1));
        reloadList(-1);
        for (int k = 0; k < items.size(); k++) if (p.equals(items.get(k).path)) focusListItem(list, k);
    }

    // ----- Thông tin, chia sẻ, xoá -----

    private void info(String p) {
        Mm.Track t = Mm.track(p);
        StringBuilder sb = new StringBuilder();
        sb.append("Tên: ").append(t != null ? t.title : Mm.nameOf(p));
        if (t != null && t.artist.length() > 0) sb.append("\nNghệ sĩ: ").append(t.artist);
        MmTag.Meta cm = currentMeta(p);
        if (cm.composer.length() > 0) sb.append("\nSáng tác: ").append(cm.composer);
        if (cm.year.length() > 0) sb.append("\nNăm: ").append(cm.year);
        if (cm.genre.length() > 0) sb.append("\nThể loại: ").append(cm.genre);
        if (t != null && t.album.length() > 0) sb.append("\nAlbum: ").append(t.album);
        if (t != null && t.duration > 0) sb.append("\nThời lượng: ").append(Mm.spoken(t.duration));
        if (isLocalFile(p)) {
            File f = new File(p);
            sb.append("\nDung lượng: ").append(String.format(java.util.Locale.US, "%.1f MB", f.length() / 1048576.0));
            sb.append("\nThư mục: ").append(f.getParent());
            sb.append("\nTệp: ").append(f.getName());
        }
        showText("Thông tin bài", sb.toString());
    }

    /** Đường dẫn tệp sang địa chỉ chia sẻ được (content://) qua thư viện nhạc của máy. */
    private Uri shareUri(String p) {
        if (p.startsWith("content:")) return Uri.parse(p);
        Cursor c = null;
        try {
            c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, new String[]{MediaStore.Audio.Media._ID},
                    MediaStore.Audio.Media.DATA + " = ?", new String[]{p}, null);
            if (c != null && c.moveToFirst()) return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private void share(List<String> paths) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (String p : paths) {
            Uri u = null;
            if (!p.startsWith("content:")) {
                u = PluginHostBridge.getUriForFile(host, new File(p));
            }
            if (u == null) u = shareUri(p);
            if (u != null) uris.add(u);
        }
        if (uris.isEmpty()) {
            say("Bài này chưa có trong thư viện nhạc của máy nên chưa chia sẻ được. Thử Quét lại thư viện");
            return;
        }
        Intent i = uris.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        i.setType("audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Chia sẻ qua"));
        } catch (Exception e) {
            say("Không mở được chia sẻ");
        }
    }

    private void askDelete(final List<String> paths) {
        String what = paths.size() == 1 ? Mm.title(paths.get(0)) : paths.size() + " bài";
        confirm("Xoá hẳn tệp " + what + " khỏi máy?", "Xoá", new Runnable() {
            public void run() { delete(paths); }
        });
    }

    private void delete(List<String> paths) {
        int ok = 0;
        List<String> left = new ArrayList<>();
        for (String p : paths) {
            if (p.startsWith("content:")) continue;
            if (new File(p).delete()) {
                ok++;
                afterDeleted(p);
            } else {
                left.add(p);
            }
        }
        // Android 11 trở lên: nhờ hệ thống xoá, không cần quyền quản lý tất cả tệp
        if (!left.isEmpty() && Build.VERSION.SDK_INT >= 30) {
            List<Uri> uris = new ArrayList<>();
            pendingDelete = new ArrayList<>();
            for (String p : left) {
                Uri u = mediaUri(p);
                if (u != null) {
                    uris.add(u);
                    pendingDelete.add(p);
                }
            }
            if (!uris.isEmpty()) {
                try {
                    android.app.PendingIntent pi = MediaStore.createDeleteRequest(getContentResolver(), uris);
                    startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
                    return;
                } catch (Exception e) {
                    pendingDelete = null;
                }
            }
        }
        if (ok == 0 && !left.isEmpty() && Build.VERSION.SDK_INT >= 30 && !PluginHostBridge.hasAllFilesAccess()) {
            say("Không xoá được tệp ngoài thư viện. Hãy cấp quyền Quản lý tất cả tệp cho Meridian hoặc xoá qua Quản lý tệp");
            return;
        }
        finishDelete(ok);
    }

    private List<String> pendingDelete;

    // =====================================================================
    //  SỬA THÔNG TIN BÀI: TỰ TÌM TRÊN MẠNG HOẶC TỰ GÕ
    // =====================================================================

    private String pendingWritePath;
    private MmTag.Meta pendingWriteMeta;

    /** Thông tin hiện có của bài: trong tệp, rồi đến thư viện. */
    private MmTag.Meta currentMeta(String p) {
        MmTag.Meta m = new MmTag.Meta();
        if (isLocalFile(p)) m = MmTag.read(new File(p));
        MmTag.Meta o = Mm.override(p);
        if (o != null) {
            boolean art = m.hasArt;
            String ly = m.lyrics;
            m = o.copy();
            m.hasArt = art;
            if (m.lyrics.length() == 0) m.lyrics = ly;
        }
        Mm.Track t = Mm.track(p);
        if (t != null) {
            if (m.title.length() == 0) m.title = t.title;
            if (m.artist.length() == 0) m.artist = t.artist;
            if (m.album.length() == 0) m.album = t.album;
        }
        if (m.title.length() == 0) m.title = Mm.nameOf(p);
        return m;
    }

    private void autoInfo(final String p) {
        MmTag.Meta m = currentMeta(p);
        String file = p.startsWith("content:") ? "" : new File(p).getName();
        askText("Tìm thông tin cho bài. Gõ tên bài, có thể thêm tên ca sĩ", "Tên bài, ca sĩ",
                MmLookup.guessQuery(m.title, m.artist, file), false, new Input() {
            public void done(String q) { lookup(p, q); }
        });
    }

    private void lookup(final String p, final String q) {
        say("Đang tìm " + q);
        new Thread(new Runnable() {
            public void run() {
                final List<MmTag.Meta> res = MmLookup.search(q);
                h.post(new Runnable() {
                    public void run() { showResults(p, q, res); }
                });
            }
        }).start();
    }

    private void showResults(final String p, final String q, final List<MmTag.Meta> res) {
        if (isFinishing()) return;
        if (res.isEmpty()) {
            List<Act> a = new ArrayList<>();
            a.add(new Act("Tìm lại với chữ khác", new Runnable() {
                public void run() { autoInfo(p); }
            }));
            a.add(new Act("Sửa thông tin bài thủ công", new Runnable() {
                public void run() { editForm(p, currentMeta(p), null); }
            }));
            say("Không tìm thấy, hoặc máy chưa kết nối mạng");
            showActs("Không tìm thấy " + q, a);
            return;
        }
        if (res.size() == 1) {
            withComposer(p, res.get(0), "Tìm thấy 1 kết quả, đã điền sẵn. Kiểm tra rồi bấm Lưu");
            return;
        }
        List<Act> a = new ArrayList<>();
        for (final MmTag.Meta m : res) {
            a.add(new Act(m.spoken(), new Runnable() {
                public void run() { withComposer(p, m, "Đã điền sẵn. Kiểm tra rồi bấm Lưu"); }
            }));
        }
        a.add(new Act("Tìm lại với chữ khác", new Runnable() {
            public void run() { autoInfo(p); }
        }));
        showActs(res.size() + " kết quả, chọn thông tin đúng", a);
    }

    /** Tìm thêm người sáng tác và lời bài hát cho kết quả đã chọn, rồi mở ô sửa. */
    private void withComposer(final String p, final MmTag.Meta found, final String note) {
        final MmTag.Meta old = currentMeta(p);
        final boolean needC = found.composer.length() == 0;
        final boolean needL = found.lyrics.length() == 0 && old.lyrics.length() == 0;
        if (!needC && !needL) {
            editForm(p, merge(p, found), note);
            return;
        }
        say("Đang tìm người sáng tác và lời bài hát");
        new Thread(new Runnable() {
            public void run() {
                final String c = needC ? MmLookup.composer(found.title, found.artist) : found.composer;
                final String ly = found.lyrics;
                h.post(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        MmTag.Meta m = found.copy();
                        m.composer = c;
                        m.lyrics = ly;
                        String extra = "";
                        if (c.length() == 0) extra += ". Chưa tìm được người sáng tác";
                        if (needL && ly.length() == 0) extra += ". Chưa tìm được lời bài hát";
                        editForm(p, merge(p, m), note + extra);
                    }
                });
            }
        }).start();
    }

    /** Kết quả tìm được; ô nào kết quả để trống thì giữ thông tin cũ. */
    private MmTag.Meta merge(String p, MmTag.Meta found) {
        MmTag.Meta old = currentMeta(p);
        MmTag.Meta m = found.copy();
        if (m.composer.length() == 0) m.composer = old.composer;
        if (m.albumArtist.length() == 0) m.albumArtist = old.albumArtist;
        if (m.lyrics.length() == 0) m.lyrics = old.lyrics;
        m.hasArt = old.hasArt;
        if (m.album.length() == 0) m.album = old.album;
        if (m.year.length() == 0) m.year = old.year;
        if (m.genre.length() == 0) m.genre = old.genre;
        if (m.track.length() == 0) m.track = old.track;
        return m;
    }

    /** Ô sửa thông tin: Tên bài, Ca sĩ, Album, Năm, Thể loại, Số thứ tự. */
    private void editForm(final String p, final MmTag.Meta m, String note) {
        LinearLayout box = ui.dialogContainer();
        if (note != null) {
            TextView n = new TextView(this);
            n.setText(note);
            n.setTextSize(14);
            n.setTextColor(ui.green);
            n.setPadding(dp(2), dp(2), dp(2), dp(8));
            box.addView(n);
            say(note);
        }
        final EditText title = field(box, "Tên bài", m.title, false);
        final EditText artist = field(box, "Ca sĩ, nghệ sĩ", m.artist, false);
        final EditText composer = field(box, "Sáng tác", m.composer, false);
        final EditText album = field(box, "Album", m.album, false);
        final EditText albumArtist = field(box, "Nghệ sĩ album", m.albumArtist, false);
        final EditText year = field(box, "Năm", m.year, true);
        final EditText genre = field(box, "Thể loại", m.genre, false);
        final EditText track = field(box, "Số thứ tự bài trong album", m.track, true);
        final EditText lyrics = field(box, "Lời bài hát", m.lyrics, false);
        lyrics.setSingleLine(false);
        lyrics.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        lyrics.setMinLines(3);
        lyrics.setMaxLines(8);
        chainFields(new EditText[]{title, artist, composer, album, albumArtist, year, genre, track, lyrics});
        final android.widget.CheckBox artBox = new android.widget.CheckBox(this);
        ui.checkBox(artBox);
        if (m.artUrl.length() > 0 && isLocalFile(p) && MmTag.isMp3(p)) {
            artBox.setText(m.hasArt ? "Thay ảnh bìa bằng ảnh tìm được" : "Thêm ảnh bìa tìm được");
            artBox.setChecked(true);
            box.addView(artBox);
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(ui.background);
        sv.addView(box);
        ui.showStyled(ui.dialogBuilder(host, "Sửa thông tin bài").setView(sv)
                .setPositiveButton("Lưu", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        MmTag.Meta n = new MmTag.Meta();
                        n.title = title.getText().toString().trim();
                        n.artist = artist.getText().toString().trim();
                        n.composer = composer.getText().toString().trim();
                        n.album = album.getText().toString().trim();
                        n.year = year.getText().toString().trim();
                        n.genre = genre.getText().toString().trim();
                        n.track = track.getText().toString().trim();
                        n.albumArtist = albumArtist.getText().toString().trim();
                        n.lyrics = lyrics.getText().toString().trim();
                        n.hasArt = m.hasArt;
                        if (m.artUrl.length() > 0 && artBox.isChecked()) n.artUrl = m.artUrl;
                        if (n.title.length() == 0) {
                            say("Tên bài không được để trống");
                            return;
                        }
                        saveMeta(p, n);
                    }
                })
                .setNeutralButton("Tự tìm", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        lookup(p, MmLookup.guessQuery(title.getText().toString(), artist.getText().toString(), null));
                    }
                })
                .setNegativeButton("Huỷ", null));
    }

    /** Bấm Enter ở một ô thì sang ô tiếp theo, trình đọc màn hình cũng nhảy theo. */
    private void chainFields(final EditText[] f) {
        for (int i = 0; i < f.length - 1; i++) {
            final EditText next = f[i + 1];
            f[i].setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
            f[i].setOnEditorActionListener(new TextView.OnEditorActionListener() {
                public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent e) {
                    boolean enter = e != null && e.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER;
                    if (enter && e.getAction() != android.view.KeyEvent.ACTION_DOWN) return true;
                    if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT || enter) {
                        next.requestFocus();
                        next.setSelection(next.getText().length());
                        next.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                        return true;
                    }
                    return false;
                }
            });
        }
    }

    private EditText field(LinearLayout box, String label, String value, boolean number) {
        TextView l = new TextView(this);
        l.setText(label);
        ui.styleFieldLabel(l);
        EditText e = new EditText(this);
        ui.input(e);
        e.setId(View.generateViewId());
        e.setSingleLine(true);
        e.setHint(label);
        e.setText(value);
        if (number) e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        l.setLabelFor(e.getId());
        box.addView(l);
        box.addView(e);
        return e;
    }

    /** Lưu: luôn đổi trong ứng dụng; tệp MP3 thì ghi thẳng vào tệp. */
    private void saveMeta(String p, MmTag.Meta m) {
        Mm.saveOverride(this, p, m);
        afterInfoChanged(p);
        if (p.startsWith("content:") || !MmTag.isMp3(p)) {
            say("Đã lưu trong ứng dụng. Loại tệp này chưa ghi được vào tệp");
            return;
        }
        pendingWritePath = p;
        pendingWriteMeta = m;
        if (Build.VERSION.SDK_INT >= 30) {
            Uri u = mediaUri(p);
            if (u != null) {
                try {
                    List<Uri> l = new ArrayList<>();
                    l.add(u);
                    android.app.PendingIntent pi = MediaStore.createWriteRequest(getContentResolver(), l);
                    startIntentSenderForResult(pi.getIntentSender(), REQ_WRITE, null, 0, 0, 0);
                    return;
                } catch (Exception ignored) {
                }
            }
        } else if (Build.VERSION.SDK_INT >= 23
                && !PluginHostBridge.hasPermission(host, "android.permission.WRITE_EXTERNAL_STORAGE")) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, REQ_WRITE_PERM);
            return;
        }
        doWrite(p, m);
        pendingWritePath = null;
    }

    private void doWrite(final String p, final MmTag.Meta m) {
        final MusicService s = MusicService.inst;
        final boolean isCur = s != null && p.equals(s.current());
        final boolean was = isCur && s.playing;
        if (was) s.pause();
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try {
                    if (m.artUrl.length() > 0 && m.art == null) m.art = MmLookup.download(m.artUrl);
                    MmTag.write(new File(p), m, getCacheDir());
                } catch (Exception e) {
                    err = e.getMessage();
                    MmInit.log(MusicActivity.this, "Ghi thông tin " + p, MmInit.stack(e), false);
                }
                final boolean ok = err == null;
                h.post(new Runnable() {
                    public void run() {
                        if (isCur && MusicService.inst != null) MusicService.inst.reloadCurrent(was);
                        if (ok) {
                            MediaScannerConnection.scanFile(MusicActivity.this, new String[]{p}, null, null);
                            say("Đã lưu thông tin vào tệp");
                        } else {
                            say("Không ghi được vào tệp. Thông tin chỉ đổi trong ứng dụng");
                        }
                    }
                });
            }
        }).start();
    }

    private boolean hasLyricsPlugin() {
        try {
            List<String> ids = PluginHostBridge.getInstalledPluginIds(this);
            return ids != null && ids.contains("meridian_lyrics");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Tìm lời bài hát của tệp: ưu tiên tệp .lrc cùng thư mục, sau đó tới lời nhúng trong thẻ nhạc. */
    private String findLyricsText(String path) {
        if (path == null || path.isEmpty()) return null;
        if (!path.startsWith("content:")) {
            int dot = path.lastIndexOf('.');
            if (dot > 0) {
                File lrc = new File(path.substring(0, dot) + ".lrc");
                if (lrc.isFile() && lrc.length() > 0 && lrc.length() <= 256 * 1024) {
                    try {
                        java.io.FileInputStream in = new java.io.FileInputStream(lrc);
                        try {
                            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[4096];
                            int r;
                            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                            String txt = bo.toString("UTF-8").trim();
                            if (!txt.isEmpty()) return txt;
                        } finally {
                            in.close();
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        MmTag.Meta m = currentMeta(path);
        if (m != null && m.lyrics != null && !m.lyrics.trim().isEmpty()) {
            return m.lyrics.trim();
        }
        return null;
    }

    /** Chuyển hẳn lời bài hát sang Nhắc lời Meridian; vẫn giữ phát ở Meridian Music để chạm câu là tua nhạc. */
    private void openInLyricsApp(String path, List<String> tracks, String listName, boolean isFolder) {
        String raw = findLyricsText(path);
        if (raw == null || raw.isEmpty()) {
            say("Bài này chưa có lời bài hát");
            return;
        }
        if (!hasLyricsPlugin()) {
            say("Hãy cài đặt Nhắc lời Meridian trong Kho ứng dụng");
            return;
        }
        MusicService m = svc();
        if (!path.equals(m.current())) {
            if (tracks != null && !tracks.isEmpty()) {
                play(tracks, Math.max(0, tracks.indexOf(path)), listName, isFolder);
            } else {
                play(one(path), 0, Mm.nameOf(path), false);
            }
        } else if (!m.playing) {
            m.toggle();
        }
        MmTag.Meta meta = currentMeta(path);
        long dur = path.equals(m.current()) ? m.duration() : 0L;
        if (dur <= 0L) {
            Mm.Track tr = Mm.track(path);
            if (tr != null) dur = tr.duration;
        }
        Bundle extras = new Bundle();
        extras.putString("lyrics.ext_title", meta != null && !meta.title.isEmpty() ? meta.title : Mm.nameOf(path));
        extras.putString("lyrics.ext_artist", meta != null ? meta.artist : "");
        extras.putString("lyrics.ext_author", meta != null ? meta.composer : "");
        extras.putString("lyrics.ext_raw", raw);
        extras.putString("lyrics.ext_audio_path", path);
        extras.putLong("lyrics.ext_duration_ms", Math.max(0L, dur));
        boolean ok = PluginHostBridge.launchProxyActivity(
                this, "meridian_lyrics", "com.loibaihat.LyricsPlugin$Screen", extras, false);
        if (!ok) say("Không mở được Nhắc lời Meridian");
    }

    private void afterInfoChanged(String p) {
        MusicService s = MusicService.inst;
        if (s != null && p.equals(s.current())) s.refreshInfo();
        if (tab != TAB_NOW) reloadList(lastRow);
        else refreshNow();
    }

    /** Tìm mục của tệp trong kho nhạc, video của máy. */
    private Uri mediaUri(String path) {
        Uri[] bases = {MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI};
        for (Uri base : bases) {
            android.database.Cursor c = null;
            try {
                c = getContentResolver().query(base, new String[]{MediaStore.MediaColumns._ID},
                        MediaStore.MediaColumns.DATA + "=?", new String[]{path}, null);
                if (c != null && c.moveToFirst()) return android.content.ContentUris.withAppendedId(base, c.getLong(0));
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        }
        return null;
    }

    private void afterDeleted(String p) {
        MediaScannerConnection.scanFile(this, new String[]{p}, null, null);
        MusicService m = MusicService.inst;
        if (m != null) {
            int qi = m.queue.indexOf(p);
            if (qi >= 0) m.removeFromQueue(qi);
        }
        for (String n : Mm.playlistNames(this)) {
            List<String> l = Mm.playlist(this, n);
            if (l.remove(p)) Mm.savePlaylist(this, n, l);
        }
    }

    private void finishDelete(int ok) {
        say(ok > 0 ? "Đã xoá " + ok + " tệp" : "Không xoá được");
        rescan(false);
        if (tab != TAB_NOW) reloadList(lastRow);
    }

    @Override
    public void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == MmSpatialBridge.REQUEST) {
            MusicService music = MusicService.inst;
            if (music != null) music.returnFromSpatial();
            if (result == android.app.Activity.RESULT_OK && data != null) {
                pendingSpatialExport = MmSpatialBridge.validOutput(data.getStringExtra("music.spatial.output"));
                if (pendingSpatialExport == null) say("Không tìm thấy bản đã xuất");
            }
            return;
        }
        if (code == REQ_WRITE) {
            if (result == RESULT_OK && pendingWritePath != null) doWrite(pendingWritePath, pendingWriteMeta);
            else if (pendingWritePath != null) say("Chưa cho phép ghi vào tệp. Thông tin chỉ đổi trong ứng dụng");
            pendingWritePath = null;
            return;
        }
        if (code != REQ_DELETE) return;
        int ok = 0;
        if (result == RESULT_OK && pendingDelete != null) {
            for (String p : pendingDelete) {
                afterDeleted(p);
                ok++;
            }
        }
        pendingDelete = null;
        finishDelete(ok);
    }

    // =====================================================================
    //  NÚT QUAY LẠI, BÀN PHÍM
    // =====================================================================

    @Override
    public boolean onBackPressed() {
        if (optionSheet != null) {
            optionSheet.close();
            return true;
        }
        if (selMode) {
            exitSel(true);
            return true;
        }
        if (tab == TAB_SET && settingsGroup >= 0) {
            lastRow = settingsGroup;
            settingsGroup = -1;
            reloadList(lastRow);
            return true;
        }
        if (tab == TAB_NOW || tab == TAB_SET || tab == SEARCH) {
            closePage();
            return true;
        }
        if (tab == TAB_FOLDER && curDir != null) {
            folderUp();
            return true;
        }
        if (tab == TAB_LIB && libGroup != null) {
            libBack();
            return true;
        }
        if (tab == TAB_LISTS && openList != null) {
            listBack();
            return true;
        }
        if (tab != TAB_LIB) {
            showTab(TAB_LIB, true);
            return true;
        }
        // Đóng giao diện, dịch vụ phát nhạc vẫn chạy nền
        finish();
        return true;
    }

    /** Bàn phím rời (Bluetooth/USB) & giữ nút âm lượng chuyển bài. */
    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
        if (getCurrentFocus() instanceof EditText) return false;
        MusicService m = MusicService.inst;
        if (m == null) return false;
        boolean ctrl = e != null && e.isCtrlPressed();
        switch (k) {
            case KeyEvent.KEYCODE_SPACE:
                m.toggle();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (ctrl || tab != TAB_NOW) m.next(false);
                else m.seekBy(m.seekStep());
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (ctrl || tab != TAB_NOW) m.prev();
                else m.seekBy(-m.seekStep());
                return true;
            case KeyEvent.KEYCODE_2:
                m.next(false);
                return true;
            case KeyEvent.KEYCODE_1:
                m.prev();
                return true;
            case KeyEvent.KEYCODE_3:
                m.seekBy(-m.seekStep());
                return true;
            case KeyEvent.KEYCODE_4:
                m.seekBy(m.seekStep());
                return true;
            case KeyEvent.KEYCODE_B:
                m.quickBookmark();
                return true;
            case KeyEvent.KEYCODE_LEFT_BRACKET:
                m.setSpeed(m.speed - 0.1f);
                say("Tốc độ " + m.speed);
                return true;
            case KeyEvent.KEYCODE_RIGHT_BRACKET:
                m.setSpeed(m.speed + 0.1f);
                say("Tốc độ " + m.speed);
                return true;
            case KeyEvent.KEYCODE_L:
                if (m.current() != null) {
                    openInLyricsApp(m.current(), m.queue, m.queueName, m.folderQueue);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_I:
                if (m.current() != null) {
                    info(m.current());
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_F:
                if (tab == TAB_SET) return false;
                openSearch();
                return true;
            case KeyEvent.KEYCODE_VOLUME_UP:
                if (e != null && e.getRepeatCount() == 0 && m.extendSleepIfFading()) return true;
                if (e != null && e.getRepeatCount() == 3) {
                    m.next(false);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                if (e != null && e.getRepeatCount() == 0 && m.extendSleepIfFading()) return true;
                if (e != null && e.getRepeatCount() == 3) {
                    m.prev();
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (tab == TAB_NOW) {
                    m.nextFolder(1, m.playing);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (tab == TAB_NOW) {
                    m.nextFolder(-1, m.playing);
                    return true;
                }
                break;
        }
        return false;
    }

    // =====================================================================
    //  DANH SÁCH
    // =====================================================================

    private class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }

        public Object getItem(int p) { return p; }

        public long getItemId(int p) { return p; }

        @Override
        public int getViewTypeCount() { return 3; }

        @Override
        public int getItemViewType(int pos) {
            if (pos >= items.size()) return 0;
            int k = items.get(pos).kind;
            if (items.get(pos).checked != null) return 2;
            if (k == Item.SETTING) return 1;
            return 0;
        }

        @Override
        public boolean isEnabled(int pos) {
            return pos < items.size();
        }

        public View getView(final int pos, View cv, ViewGroup parent) {
            final Item it = items.get(pos);
            if (it.checked != null) {
                Switch sw = cv instanceof Switch ? (Switch) cv : new Switch(host);
                sw.setText(it.label);
                sw.setTextColor(ui.ink);
                sw.setTextSize(16);
                sw.setPadding(dp(12), dp(8), dp(12), dp(8));
                sw.setMinimumHeight(dp(56));
                sw.setChecked(it.checked);
                sw.setFocusable(false);
                sw.setClickable(false); // The ListView owns the single activation, including TalkBack.
                sw.setLongClickable(false);
                return sw;
            }
            if (it.kind == Item.SETTING) {
                LinearLayout card = ui.settingsCard(cv, it.act.label);
                card.setAccessibilityDelegate(null);
                return card;
            }
            TextView t = cv instanceof TextView ? (TextView) cv : new TextView(MusicActivity.this);
            // Nhãn dòng bài hát / trực tuyến tính lại để đọc đúng "đang phát"
            String label;
            if (it.kind == Item.TRACK) label = trackLabel(it.path);
            else if (it.kind == Item.ONLINE && it.onlineTrack != null) label = onlineRowLabel(it.onlineTrack);
            else label = it.label;
            boolean isSel = selMode && it.kind == Item.TRACK && selected.contains(it.path);
            if (isSel) label = "Đã chọn, " + label;
            MusicService m = MusicService.inst;
            boolean isPlaying = m != null && it.path != null && it.path.equals(m.current())
                    && (it.kind == Item.TRACK || (it.kind == Item.ONLINE && it.onlineTrack != null && !it.onlineTrack.isPlaylist));
            ui.cardRow(t, isPlaying, isSel);
            t.setText(label);
            if (it.queuePosition >= 0 || it.kind == Item.VOLUME || (it.kind >= Item.SEL_ALL && it.kind != Item.ONLINE)) {
                t.setAccessibilityDelegate(null);
            } else {
                attachActions(t, new Acts() {
                    public List<Act> get() { return rowActs(it); }
                }, 0);
            }
            return t;
        }
    }
}
