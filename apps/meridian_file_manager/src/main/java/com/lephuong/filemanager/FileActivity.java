package com.lephuong.filemanager;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.ProgressBar;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MÀN HÌNH QUẢN LÝ TỆP
 * Lấy File Explorer của Windows làm mẫu, làm cho người dùng trình đọc màn hình:
 *  - Mọi thao tác của một tệp nằm trong menu Thao tác của trình đọc màn hình (không cần nhấn giữ).
 *  - Nhớ tiêu điểm: quay lại thư mục cha thì đứng đúng thư mục vừa ra.
 *  - Quay lại, Tiến tới, Lên thư mục cha như Windows. Phím Back là lên thư mục cha.
 *  - Tự chọn cách đọc mỗi dòng: tên, loại, dung lượng, ngày sửa, vị trí.
 */
public class FileActivity extends ContextWrapper implements FileOps.Listener {

    static volatile boolean visible = false;
    private static FileActivity instance;

    private final Activity host;
    private View rootView;
    private boolean focusRestorePending = false;
    private String restoreTargetPath;
    private boolean allowInitialRow;
    // FileOps runs independently of the activity. Reconcile completion even if paused.
    private static FileOps.Job pendingMoveUndo;
    private BroadcastReceiver wifiReceiver;
    private static final int REQ_VOICE_INPUT = 7701;
    private EditText voiceTargetEd;
    private FileOps.Job lastMilestoneJob;
    private int lastSpokenMilestone = 0;
    private String pendingExportName;
    private String pendingExportText;
    private FmAppearance appStyle;
    private static final int TAB_HOME = 0, TAB_FILES = 1, TAB_TOOLS = 2, TAB_SETTINGS = 3;
    private int currentTab = TAB_HOME;
    private LinearLayout filesTabPanel, homeTabPanel, toolsTabPanel, settingsTabPanel;
    private LinearLayout homeBody, toolsBody, settingsBody;
    private LinearLayout bottomTabBar, filterChipsRow;
    private final TextView[] tabButtons = new TextView[4];

    public FileActivity(Activity host) {
        super(host);
        this.host = host;
    }

    public Intent getIntent() {
        return host.getIntent();
    }

    public void finish() {
        host.finish();
    }

    private boolean isHostDead() {
        return host == null || host.isFinishing() || (Build.VERSION.SDK_INT >= 17 && host.isDestroyed());
    }

    public void requestPermissions(String[] permissions, int requestCode) {
        if (Build.VERSION.SDK_INT >= 23) {
            host.requestPermissions(permissions, requestCode);
        }
    }

    private SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());

    // ----- Trạng thái -----
    private File cur;
    private final List<File> all = new ArrayList<>();
    private final List<File> shown = new ArrayList<>();
    // all is the unfiltered source on both directory and result pages; shown is only a view.
    private boolean resultsMode = false;
    private String resultFilter = "all";
    private int resultOrder = -1; // Preserve query ranking until the user explicitly changes it.
    private String resultSummary = "";
    private String resultsTitle = "";
    private final ArrayList<String> backStack = new ArrayList<>(), fwdStack = new ArrayList<>();
    private final Map<String, String> focusMem = new HashMap<>();
    private String pendingFocus = null, pendingPrefix = null;
    private int focusGen = 0;
    private int prefixPos = -1;
    private String lastFocusName = null;
    private String lastFocusPath;
    private String resumeFocusPath;
    private final FmPageHistory<PageState> pageHistory = new FmPageHistory<>();
    private final String[] lastCardKey = new String[4];
    private final int[] lastCardIndex = {-1, -1, -1, -1};
    private QuerySpec activeQuerySpec;
    private final Set<String> activeLazyPaths = new LinkedHashSet<>();

    private static final class QuerySpec {
        final String title;
        final Filter filter;
        final String order;
        final int limit;

        final boolean folders;

        QuerySpec(String title, Filter filter, String order, int limit, boolean folders) {
            this.folders = folders;
            this.title = title;
            this.filter = filter;
            this.order = order;
            this.limit = limit;
        }
    }

    private final class PageState {
        final int tab = currentTab;
        final File directory = cur;
        final String focusPath = lastFocusPath;
        final int focusIndex = focusedIndex();
        final String cardKey = lastCardKey[tab];
        final int cardIndex = lastCardIndex[tab];
        final boolean searchVisible = searchRow.getVisibility() == View.VISIBLE;
        final String searchText = searchEd.getText().toString();
        final String filter = prefs.getString("filter_cat", "all");
        final boolean results = tab == TAB_FILES && resultsMode;
        final String title = resultSummary;
        final String category = resultFilter;
        final int order = resultOrder;
        final List<File> files = results ? new ArrayList<>(all) : Collections.emptyList();
        final Map<String, String> notes = results ? new HashMap<>(resultNotes) : Collections.emptyMap();
        final QuerySpec query = results && activeLazyHasMore ? activeQuerySpec : null;
    }
    private final Set<String> selected = new LinkedHashSet<>();
    private boolean selectMode = false;
    private String rangeAnchor = null;
    private final List<File> clip = new ArrayList<>();
    private boolean clipMove = false;
    private final ArrayList<Undo> undo = new ArrayList<>();
    private final Map<String, Integer> countCache = new HashMap<>();
    private long lastProgressSay = 0;
    private boolean needReload = false;
    private boolean askedAccess = false;
    private long lastBackAtRoot = 0;

    // ----- Giao diện -----
    private LinearLayout root, searchRow, selBar, pasteBar;
    private TextView titleTv, pathTv, statusTv, selTv;
    private Button btnBack, btnUp, btnFwd, btnSearch, btnMenu, btnScope, btnPaste;
    private EditText searchEd;
    private ListView list;
    private Adapter adapter;

    private static final int ACTION_BASE = 0x7E7E0000;

    private static final int ACTION_LOCATION = ACTION_BASE + 96;

    private static void addLocationAction(AccessibilityNodeInfo info) {
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_LOCATION, "Đến vị trí"));
    }

    static class Act {
        final String label;
        final Runnable run;
        final Runnable location;
        Act(String l, Runnable r) { this(l, r, null); }
        private Act(String l, Runnable r, Runnable location) {
            label = l;
            run = r;
            this.location = location;
        }

        // Recheck the original local file at activation: a recent download can disappear or
        // be replaced by a directory while the card or the quick-access list is visible.
        static Act recent(String label, File file, java.util.function.Consumer<File> openFile,
                          java.util.function.BiConsumer<File, String> reveal, Runnable unavailable) {
            return new Act(label, () -> {
                if (readable(file)) openFile.accept(file);
                else unavailable.run();
            }, () -> {
                File parent = file == null ? null : file.getParentFile();
                if (readable(file) && parent != null && parent.isDirectory()) {
                    reveal.accept(parent, file.getName());
                } else unavailable.run();
            });
        }

        private static boolean readable(File file) {
            return file != null && file.isAbsolute() && file.isFile() && file.canRead();
        }
    }

    static class Undo {
        static final int RENAME = 1, MOVE = 2, TRASH = 3, CREATED = 4;
        int type;
        String label;
        final List<String[]> pairs = new ArrayList<>();
        final List<String> items = new ArrayList<>();
    }

    // =====================================================================
    //  KHỞI ĐỘNG
    // =====================================================================

    // Chế độ chọn tệp trả về cho ứng dụng trong hệ sinh thái Meridian (VD: meridian_music chọn .wav, .sofa, .txt, .onnx)
    private boolean pickMode = false;
    private String pickExts = "";
    private String pickTitle = "";
    private String pickCallbackPlugin = "";
    private String pickCallbackClass = "";
    private String pickCallbackKey = "";

    private void loadPickMode(Intent i) {
        if (i != null && i.getBooleanExtra("meridian.fm.pick_mode", false)) {
            pickMode = true;
            pickExts = i.getStringExtra("meridian.fm.pick_exts");
            if (pickExts == null) pickExts = "";
            pickTitle = i.getStringExtra("meridian.fm.pick_title");
            if (pickTitle == null || pickTitle.isEmpty()) pickTitle = "Chọn tệp " + pickExts;
            pickCallbackPlugin = i.getStringExtra("meridian.fm.pick_callback_plugin");
            if (pickCallbackPlugin == null) pickCallbackPlugin = "";
            pickCallbackClass = i.getStringExtra("meridian.fm.pick_callback_class");
            if (pickCallbackClass == null) pickCallbackClass = "";
            pickCallbackKey = i.getStringExtra("meridian.fm.pick_callback_key");
            if (pickCallbackKey == null) pickCallbackKey = "";
            i.removeExtra("meridian.fm.pick_mode");
        }
    }

    private boolean matchesPickExt(File f) {
        if (pickExts == null || pickExts.trim().isEmpty()) return true;
        String low = f.getName().toLowerCase(java.util.Locale.ROOT);
        for (String ext : pickExts.split(",")) {
            String e = ext.trim().toLowerCase(java.util.Locale.ROOT);
            if (!e.isEmpty() && low.endsWith(e)) return true;
        }
        return false;
    }

    public View onCreateView(Bundle b) {
        instance = this;
        prefs = getSharedPreferences(Fm.PREFS, MODE_PRIVATE);
        appStyle = new FmAppearance(this);
        buildUi();
        FileOps.Trash.purgeOld(this);
        String explicitPath = getIntent() != null ? getIntent().getStringExtra("path") : null;
        String explicitAction = getIntent() != null ? getIntent().getStringExtra("action") : null;
        String startFocus = getIntent() != null ? getIntent().getStringExtra("focus_name") : null;
        String start = explicitPath != null ? explicitPath : prefs.getString("last_path", Fm.internalRoot().getAbsolutePath());
        File f = new File(start);
        if (!f.isDirectory()) f = Fm.internalRoot();
        cur = f;
        exportPinnedForLauncher();
        loadTabs();
        loadPickMode(getIntent());
        selectTab((pickMode || explicitPath != null || explicitAction != null || startFocus != null) ? TAB_FILES : TAB_HOME, false);
        if (pickMode) {
            final String pt = pickTitle;
            h.postDelayed(new Runnable() {
                public void run() { say(pt + ". Chạm đúp tệp phù hợp để chọn."); }
            }, 350);
        }
        if (hasAccess()) open(f, false, startFocus, explicitPath != null || explicitAction != null || startFocus != null);
        else {
            updateHeader();
            askAccess();
        }
        final Intent startIntent = getIntent();
        if (startIntent != null && FmApk.ACTION_STATUS.equals(startIntent.getAction())) {
            h.post(new Runnable() {
                public void run() { installStatus(startIntent); }
            });
        } else {
            h.postDelayed(new Runnable() {
                public void run() { handleAction(startIntent); }
            }, 500);
        }
        return rootView;
    }

    public void onNewIntent(Intent i) {
        loadPickMode(i);
        if (pickMode) {
            selectTab(TAB_FILES, false);
            say(pickTitle + ". Chạm đúp tệp phù hợp để chọn.");
        }
        if (FmApk.ACTION_STATUS.equals(i.getAction())) {
            installStatus(i);
            return;
        }
        String p = i.getStringExtra("path");
        String fn = i.getStringExtra("focus_name");
        if (p != null && new File(p).isDirectory()) {
            pageHistory.clear();
            resumeFocusPath = null;
            selectTab(TAB_FILES, false);
            open(new File(p), true, fn, true);
        }
        handleAction(i);
    }

    /** Lối tắt từ màn hình chính (Meridian Launcher): tệp gần đây, tìm tệp, chép qua Wi-Fi. */
    private void handleAction(Intent i) {
        String a = i == null ? null : i.getStringExtra("action");
        if (a == null || !hasAccess()) return;
        i.removeExtra("action");
        selectTab(TAB_FILES, false);
        if ("recent".equals(a)) {
            final long since = System.currentTimeMillis() - 7L * 86400000L;
            queryFiles("Tệp gần đây", new Filter() {
                public boolean ok(String p, String n, long size, long mod) { return mod >= since; }
            }, BY_DATE, Integer.MAX_VALUE);
        } else if ("search".equals(a)) toggleSearch(true);
        else if ("wifi".equals(a)) wifiDialog();
        else if ("export_from_editor".equals(a)) {
            pendingExportName = i.getStringExtra("export_name");
            pendingExportText = i.getStringExtra("export_text");
            if (pendingExportText != null) {
                say("Chọn thư mục muốn lưu rồi mở Tùy chọn, chọn Lưu tài liệu từ Trình soạn thảo vào đây");
            }
        } else {
            String fp = i.getStringExtra("file_path");
            if (fp != null && !fp.isEmpty()) {
                File target = new File(fp);
                if (target.isFile()) {
                    if ("open_file".equals(a)) openFile(target);
                    else if ("notif_ocr".equals(a)) runOcrOnImage(target);
                    else if ("notif_describe".equals(a)) describeImageWithAi(target);
                    else if ("notif_qr".equals(a)) scanQrInImage(target);
                    else if ("notif_table".equals(a)) openTableInEditor(target, null);
                    else if ("notif_summarize".equals(a)) summarizeDocument(target);
                    else if ("notif_editor".equals(a)) {
                        if (FmDocumentReader.isSupported(target)) openPdfEpubPageInEditor(target, FmDocumentReader.getSavedPosition(this, target), true);
                        else openInMeridianEditor(target);
                    } else if ("notif_extract".equals(a)) {
                        if ("zip".equals(Fm.ext(target.getName()))) unzip(target);
                        else if (FmArchive.kind(target.getName()) != null) extractArchive(target, null);
                    }
                }
            }
        }
    }

    public void onActivityResult(int reqCode, int resCode, Intent data) {
        if (reqCode == REQ_VOICE_INPUT && !ReaderAccess.enabled(this)) { voiceTargetEd = null; return; }
        if (reqCode == REQ_VOICE_INPUT && resCode == Activity.RESULT_OK && data != null) {
            ArrayList<String> res = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if (res != null && !res.isEmpty() && voiceTargetEd != null) {
                String spoken = res.get(0).trim();
                voiceTargetEd.setText(spoken);
                voiceTargetEd.setSelection(spoken.length());
                say("Đã nhập: " + spoken);
            }
        }
    }

    public void onResume() {
        visible = true;
        instance = this;
        FileOps.setListener(this);
        if (pendingMoveUndo != null && pendingMoveUndo.finished) finishMoveUndo(pendingMoveUndo);
        // Nhận thông báo qua wifiReceiver (tránh gọi trùng 2 lần với WifiShareService.listener)
        if (wifiReceiver == null) {
            wifiReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    if (i == null) return;
                    String d = i.getStringExtra("dir");
                    int cnt = i.getIntExtra("count", 0);
                    if (d != null) onWifiReceived(new File(d), cnt);
                }
            };
            try {
                IntentFilter f = new IntentFilter(WifiShareService.ACTION_WIFI_RECEIVED);
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(wifiReceiver, f, Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(wifiReceiver, f);
            } catch (Exception ignored) {
            }
        }
        if (hasAccess() && (all.isEmpty() || needReload)) {
            needReload = false;
            reload(true);
        }
        if (currentTab == TAB_FILES && resumeFocusPath != null) {
            restoreFileFocus(resumeFocusPath, focusedIndex());
        }
        resumeFocusPath = null;
        updateOpStatus(FileOps.current);
        if (currentTab == TAB_HOME) renderHomeTab();
        else if (currentTab == TAB_TOOLS) renderToolsTab();
        else if (currentTab == TAB_SETTINGS) renderSettingsTab();
        if (hasAccess() && DownloadWatcher.isEnabled(this)) {
            DownloadWatcher.start(this);
        }
        if (Build.VERSION.SDK_INT >= 33 && hasAccess() && !prefs.getBoolean("asked_notif", false)
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("asked_notif", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        }
    }

    public void onPause() {
        visible = false;
        FileOps.setListener(null);
        WifiShareService.listener = null;
        if (wifiReceiver != null) {
            try { unregisterReceiver(wifiReceiver); } catch (Exception ignored) {}
            wifiReceiver = null;
        }
        if (cur != null) prefs.edit().putString("last_path", cur.getAbsolutePath()).apply();
        needReload = true;
    }

    private void onWifiReceived(File dir, int count) {
        if (count > 0) {
            beep(TONE_DONE);
            say("Máy tính vừa gửi " + count + " tệp vào " + Fm.folderTitle(FileActivity.this, dir));
        }
        if (cur != null && !resultsMode && Fm.canon(dir).equals(Fm.canon(cur))) reload(true);
    }

    public void onDestroy() {
        pageHistory.clear();
        invalidatePageWork();
        closeLazyQuery();
        h.removeCallbacksAndMessages(null);
        if (wifiReceiver != null) {
            try { unregisterReceiver(wifiReceiver); } catch (Exception ignored) {}
            wifiReceiver = null;
        }
        if (instance == this) instance = null;
    }

    // ----- Quyền truy cập tệp -----

    private boolean hasAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        if (Build.VERSION.SDK_INT >= 23)
            return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return true;
    }

    private void askAccess() {
        if (askedAccess) return;
        askedAccess = true;
        new AlertDialog.Builder(this)
                .setTitle("Cần quyền truy cập tệp")
                .setMessage(Build.VERSION.SDK_INT >= 30
                        ? "Để xem và quản lý mọi tệp trong máy, hãy bật quyền \"Cho phép quản lý tất cả các tệp\" cho Quản lý tệp ở trang tiếp theo, rồi nhấn Quay lại."
                        : "Để xem và quản lý tệp, hãy cho phép truy cập bộ nhớ ở hộp thoại tiếp theo.")
                .setPositiveButton("Mở trang cấp quyền", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { requestAccess(); }
                })
                .setNegativeButton("Để sau", null)
                .show();
    }

    private void requestAccess() {
        askedAccess = false;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 1 && hasAccess()) open(cur, false, null, true);
    }

    // =====================================================================
    //  GIAO DIỆN
    // =====================================================================

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        appStyle.styleButton(b, false);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(appStyle.background);
        if (Build.VERSION.SDK_INT >= 29) root.setForceDarkAllowed(false);
        try {
            if (host != null && host.getWindow() != null && Build.VERSION.SDK_INT >= 21) {
                host.getWindow().setStatusBarColor(appStyle.background);
                host.getWindow().setNavigationBarColor(appStyle.surface);
            }
        } catch (Throwable ignored) {
        }

        // ----- Khung nội dung Tab 1: Tệp -----
        filesTabPanel = new LinearLayout(this);
        filesTabPanel.setOrientation(LinearLayout.VERTICAL);
        filesTabPanel.setPadding(dp(12), dp(8), dp(12), 0);

        TextView brandFiles = new TextView(this);
        brandFiles.setText("MERIDIAN");
        brandFiles.setTextSize(11);
        brandFiles.setLetterSpacing(0.15f);
        brandFiles.setTextColor(appStyle.green);
        brandFiles.setTypeface(null, Typeface.BOLD);
        appStyle.decorative(brandFiles);
        filesTabPanel.addView(brandFiles);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(0, dp(2), 0, dp(6));
        titleTv = new TextView(this);
        appStyle.stylePageHeading(titleTv);
        titleTv.setPadding(dp(2), dp(4), dp(8), dp(4));
        titleTv.setClickable(true);
        titleTv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { goUp(); }
        });
        titleTv.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(hostView, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + 90, "Chọn thư mục cha trong đường dẫn"));
                if (!backStack.isEmpty() || resultsMode || pageHistory.hasReturnPage()) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + 91, "Quay lại lịch sử"));
                }
                if (!fwdStack.isEmpty() && !pageHistory.hasReturnPage()) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + 92, "Tiến tới lịch sử"));
                }
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + 93, "Thẻ đang mở"));
            }

            @Override
            public boolean performAccessibilityAction(View hostView, int action, Bundle args) {
                if (action == ACTION_BASE + 90) { showBreadcrumb(); return true; }
                if (action == ACTION_BASE + 91) { historyBack(); return true; }
                if (action == ACTION_BASE + 92) { historyForward(); return true; }
                if (action == ACTION_BASE + 93) { tabsMenu(); return true; }
                return super.performAccessibilityAction(hostView, action, args);
            }
        });
        btnSearch = button("Tìm", new View.OnClickListener() {
            public void onClick(View v) { toggleSearch(true); }
        });
        btnMenu = button("Tùy chọn", new View.OnClickListener() {
            public void onClick(View v) { showMenu(); }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.rightMargin = dp(6);
        topBar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(btnSearch, searchLp);
        topBar.addView(btnMenu, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        filesTabPanel.addView(topBar);

        // Thanh tìm kiếm bo tròn + nút Nói
        searchRow = new LinearLayout(this);
        searchRow.setVisibility(View.GONE);
        searchRow.setPadding(0, 0, 0, dp(6));
        searchEd = new EditText(this);
        searchEd.setHint("Tìm trong thư mục này...");
        searchEd.setTextColor(appStyle.ink);
        searchEd.setHintTextColor(appStyle.secondary);
        searchEd.setBackground(appStyle.cardDrawable(false));
        searchEd.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchEd.setSingleLine(true);
        searchEd.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEd.setInputType(InputType.TYPE_CLASS_TEXT);
        searchEd.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                h.removeCallbacks(filterRun);
                h.removeCallbacks(countSay);
                if (searchRow.getVisibility() != View.VISIBLE) return;
                if (pendingGlobal) {
                    ++searchGen;
                    pendingGlobal = false;
                    resumeLazyQuery();
                }
                h.postDelayed(filterRun, 250);
            }
        });
        searchEd.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                globalSearch(searchEd.getText().toString().trim(), false);
                return true;
            }
        });
        btnScope = button("Toàn máy", new View.OnClickListener() {
            public void onClick(View v) { globalSearch(searchEd.getText().toString().trim(), false); }
        });
        Button close = button("Đóng", new View.OnClickListener() {
            public void onClick(View v) { toggleSearch(false); }
        });
        Button btnVoiceSearch = button("Nói", new View.OnClickListener() {
            public void onClick(View v) {
                if (!ReaderAccess.allow(host)) return;
                voiceTargetEd = searchEd;
                if (!PluginHostBridge.startVoiceInput(host, REQ_VOICE_INPUT, "Nói tên tệp cần tìm")) {
                    say("Máy chưa có bộ nhập liệu giọng nói");
                }
            }
        });
        searchRow.addView(searchEd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.2f));
        searchRow.addView(btnVoiceSearch, weight());
        searchRow.addView(btnScope, weight());
        searchRow.addView(close, weight());
        filesTabPanel.addView(searchRow);

        // Sắp xếp và Lọc nằm gọn trong nút Tùy chọn của Tab Tệp.

        statusTv = new TextView(this);
        statusTv.setTextSize(14);
        statusTv.setTextColor(appStyle.green);
        statusTv.setBackground(appStyle.cardDrawable(true));
        statusTv.setPadding(dp(12), dp(8), dp(12), dp(8));
        statusTv.setVisibility(View.GONE);
        statusTv.setClickable(true);
        statusTv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showOpMenu(); }
        });
        filesTabPanel.addView(statusTv);

        selBar = new LinearLayout(this);
        selBar.setVisibility(View.GONE);
        selBar.setBackground(appStyle.cardDrawable(true));
        selBar.setPadding(dp(10), dp(6), dp(10), dp(6));
        selTv = new TextView(this);
        selTv.setTextSize(15);
        selTv.setTypeface(null, Typeface.BOLD);
        selTv.setTextColor(appStyle.green);
        selTv.setGravity(Gravity.CENTER_VERTICAL);
        selBar.addView(selTv, weight());
        Button selActBtn = button("Thao tác", new View.OnClickListener() {
            public void onClick(View v) { showActs("Thao tác với các mục đã chọn", selectionActs()); }
        });
        appStyle.styleButton(selActBtn, true);
        selBar.addView(selActBtn, weight());
        selBar.addView(button("Thoát", new View.OnClickListener() {
            public void onClick(View v) { exitSelect(true); }
        }), weight());
        filesTabPanel.addView(selBar);

        pasteBar = new LinearLayout(this);
        pasteBar.setVisibility(View.GONE);
        pasteBar.setBackground(appStyle.cardDrawable(true));
        pasteBar.setPadding(dp(10), dp(6), dp(10), dp(6));
        btnPaste = button("Dán vào đây", new View.OnClickListener() {
            public void onClick(View v) { paste(cur); }
        });
        appStyle.styleButton(btnPaste, true);
        pasteBar.addView(btnPaste, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        pasteBar.addView(button("Huỷ dán", new View.OnClickListener() {
            public void onClick(View v) {
                clip.clear();
                updateBars();
                adapter.notifyDataSetChanged();
                say("Đã huỷ, bộ nhớ tạm trống");
            }
        }), weight());
        filesTabPanel.addView(pasteBar);

        list = new ListView(this);
        list.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) cancelFileFocusRestore();
            return false;
        });
        list.setOnHoverListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_HOVER_ENTER) cancelFileFocusRestore();
            return false;
        });
        list.setOnKeyListener((v, code, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) cancelFileFocusRestore();
            return false;
        });
        list.setDivider(null);
        list.setDividerHeight(dp(6));
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, dp(8));
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (totalItemCount > 0 && firstVisibleItem + visibleItemCount >= totalItemCount - FmLazyScanner.PREFETCH_THRESHOLD) {
                    maybeLoadMoreLazyQuery();
                }
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos < shown.size()) itemClicked(shown.get(pos));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= shown.size()) return false;
                File f = shown.get(pos);
                showActs(f.getName(), itemActs(f));
                return true;
            }
        });
        list.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(hostView, info);
                info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(shown.size(), 1, false));
            }
        });
        filesTabPanel.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ----- Khung nội dung Tab 0 (Trang chủ), Tab 2 (Công cụ), Tab 3 (Cài đặt) -----
        homeBody = new LinearLayout(this);
        homeTabPanel = wrapScrollPanel(homeBody);
        toolsBody = new LinearLayout(this);
        toolsTabPanel = wrapScrollPanel(toolsBody);
        settingsBody = new LinearLayout(this);
        settingsTabPanel = wrapScrollPanel(settingsBody);

        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(homeTabPanel, panelLp);
        root.addView(filesTabPanel, panelLp);
        root.addView(toolsTabPanel, panelLp);
        root.addView(settingsTabPanel, panelLp);

        // ----- Thanh Tab dưới cùng (4 Tab chuẩn Meridian) -----
        View divider = new View(this);
        divider.setBackgroundColor(appStyle.line);
        appStyle.decorative(divider);
        root.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        bottomTabBar = new LinearLayout(this);
        bottomTabBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomTabBar.setBackgroundColor(appStyle.surface);
        bottomTabBar.setPadding(dp(6), dp(6), dp(6), dp(8));
        String[] tabLabels = {"Trang chủ", "Tệp", "Công cụ", "Cài đặt"};
        for (int i = 0; i < 4; i++) {
            final int tabIndex = i;
            TextView tb = new TextView(this);
            tb.setText(tabLabels[i]);
            tb.setClickable(true);
            tb.setFocusable(true);
            tb.setSingleLine(true);
            tb.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { selectTab(tabIndex, true); }
            });
            tabButtons[i] = tb;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(3);
            lp.rightMargin = dp(3);
            bottomTabBar.addView(tb, lp);
        }
        root.addView(bottomTabBar);

        // Xử lý WindowInsets (Android 15+ edge-to-edge) để không đè lên thanh trạng thái và thanh điều hướng
        if (Build.VERSION.SDK_INT >= 20) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                    int top = 0, bottom = 0, left = 0, right = 0;
                    if (Build.VERSION.SDK_INT >= 30) {
                        android.graphics.Insets sb = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                        top = sb.top;
                        bottom = sb.bottom;
                        left = sb.left;
                        right = sb.right;
                    } else {
                        top = insets.getSystemWindowInsetTop();
                        bottom = insets.getSystemWindowInsetBottom();
                        left = insets.getSystemWindowInsetLeft();
                        right = insets.getSystemWindowInsetRight();
                    }
                    v.setPadding(left, top, right, 0);
                    if (bottomTabBar != null) {
                        bottomTabBar.setPadding(dp(6), dp(6), dp(6), dp(8) + bottom);
                    }
                    return insets;
                }
            });
            root.requestApplyInsets();
        }

        rootView = root;
    }

    private LinearLayout wrapScrollPanel(LinearLayout body) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setVisibility(View.GONE);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(10), dp(14), dp(18));
        sv.addView(body);
        wrap.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    private void rebuildFilterChips() {
        if (true) return;
        if (filterChipsRow == null) return;
        filterChipsRow.removeAllViews();
        int sm = prefs.getInt("sort_mode", 0);
        String shortSort = SORT_NAMES[sm].split(",")[0];
        Button sortChip = new Button(this);
        sortChip.setText("Sắp xếp: " + shortSort);
        appStyle.styleChip(sortChip, sm != 0);
        sortChip.setContentDescription("Đổi sắp xếp, đang chọn " + SORT_NAMES[sm]);
        sortChip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { chooseSort(); }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.rightMargin = dp(8);
        filterChipsRow.addView(sortChip, slp);

        String active = prefs.getString("filter_cat", "all");
        String[][] chips = {
                {"all", "Tất cả"},
                {"folder", "Thư mục"},
                {"document", "Tài liệu"},
                {"image", "Ảnh"},
                {"media", "Nhạc & Video"},
                {"archive", "Tệp nén"}
        };
        for (final String[] c : chips) {
            Button b = new Button(this);
            boolean isOn = c[0].equals(active);
            b.setText(c[1]);
            appStyle.styleChip(b, isOn);
            b.setSelected(isOn);
            b.setContentDescription("Lọc " + c[1] + (isOn ? ", đang chọn" : ""));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    prefs.edit().putString("filter_cat", c[0]).apply();
                    rebuildFilterChips();
                    applyFilter();
                    updateHeader();
                    focusAfterLoad(titleSpoken());
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            filterChipsRow.addView(b, lp);
        }
    }

    private void selectTab(int tabIndex, boolean announce) {
        if (currentTab != tabIndex) {
            ++focusGen;
            focusRestorePending = false;
            pendingPrefix = null;
            prefixPos = -1;
            cancelSearchWork();
            pauseLazyQuery();
        }
        currentTab = tabIndex;
        homeTabPanel.setVisibility(tabIndex == TAB_HOME ? View.VISIBLE : View.GONE);
        filesTabPanel.setVisibility(tabIndex == TAB_FILES ? View.VISIBLE : View.GONE);
        toolsTabPanel.setVisibility(tabIndex == TAB_TOOLS ? View.VISIBLE : View.GONE);
        settingsTabPanel.setVisibility(tabIndex == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        String[] names = {"Trang chủ", "Tệp", "Công cụ", "Cài đặt"};
        for (int i = 0; i < 4; i++) {
            boolean sel = (i == tabIndex);
            TextView tb = tabButtons[i];
            if (tb != null) {
                appStyle.styleTab(tb, sel);
                tb.setSelected(sel);
                tb.setContentDescription(names[i] + ", tab " + (i + 1) + " trên 4" + (sel ? ", đang chọn" : ""));
            }
        }
        if (tabIndex == TAB_HOME) renderHomeTab();
        else if (tabIndex == TAB_TOOLS) renderToolsTab();
        else if (tabIndex == TAB_SETTINGS) renderSettingsTab();
        else if (tabIndex == TAB_FILES) {
            resumeLazyQuery();
            rebuildFilterChips();
            updateHeader();
        }
        if (Build.VERSION.SDK_INT >= 28 && rootView != null) {
            rootView.setAccessibilityPaneTitle(tabIndex == TAB_FILES && titleTv != null ? titleTv.getText() : names[tabIndex]);
        }
        if (announce) {
            beep(TONE_DIR);
            if (tabIndex == TAB_FILES) say(titleSpoken());
            else say("Tab " + names[tabIndex]);
        }
    }

    private void addSectionHeader(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        appStyle.styleSectionTitle(tv);
        parent.addView(tv);
    }

    private void addSpacedCard(LinearLayout parent, LinearLayout card) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(card, lp);
    }

    private Act recentAction(String label, File file) {
        return Act.recent(label, file, this::openFile,
                (dir, name) -> open(dir, true, name, true),
                () -> say("Tệp không còn tồn tại hoặc không thể đọc"));
    }

    private LinearLayout recentCard(File file, String subtitle) {
        final Act recent = recentAction(file.getName(), file);
        LinearLayout card = appStyle.makeActionCard(recent.label, subtitle, true, v -> recent.run.run());
        card.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                addLocationAction(info);
            }

            @Override public boolean performAccessibilityAction(View view, int action, Bundle args) {
                if (action != ACTION_LOCATION) return super.performAccessibilityAction(view, action, args);
                rememberCard(view);
                recent.location.run();
                return true;
            }
        });
        return card;
    }

    private void renderHomeTab() {
        if (homeBody == null) return;
        homeBody.removeAllViews();

        TextView brand = new TextView(this);
        brand.setText("MERIDIAN");
        brand.setTextSize(11);
        brand.setLetterSpacing(0.15f);
        brand.setTextColor(appStyle.green);
        brand.setTypeface(null, Typeface.BOLD);
        appStyle.decorative(brand);
        homeBody.addView(brand);

        TextView heading = new TextView(this);
        heading.setText("Quản lý tệp");
        appStyle.stylePageHeading(heading);
        heading.setPadding(0, dp(2), 0, dp(10));
        homeBody.addView(heading);

        if (!hasAccess()) {
            addSpacedCard(homeBody, appStyle.makeActionCard(
                    "Cần cấp quyền Quản lý tất cả tệp",
                    "Chạm đúp để mở cài đặt cấp quyền duyệt bộ nhớ",
                    true,
                    new View.OnClickListener() { public void onClick(View v) { requestAccess(); } }));
        }

        // Thẻ Dung lượng bộ nhớ kèm thanh tiến độ
        addSectionHeader(homeBody, "Bộ nhớ thiết bị");
        for (final Fm.Volume v : Fm.volumes(this)) {
            long total = Math.max(1L, v.root.getTotalSpace());
            long free = v.root.getUsableSpace();
            long used = Math.max(0L, total - free);
            int pct = (int) Math.min(100, Math.round(used * 100.0 / total));
            LinearLayout card = appStyle.makeActionCard(
                    v.label + " — Còn trống " + Fm.size(free),
                    "Đã dùng " + Fm.size(used) + " / " + Fm.size(total) + " (" + pct + "%). Chạm để phân tích dung lượng",
                    false,
                    new View.OnClickListener() {
                        public void onClick(View vw) {
                            showStorageAnalyzer(v.root);
                        }
                    });
            card.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(hostView, info);
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + 95, "Phân tích dung lượng ổ này"));
                }

                @Override
                public boolean performAccessibilityAction(View hostView, int action, Bundle args) {
                    if (action == ACTION_BASE + 95) {
                        showStorageAnalyzer(v.root);
                        return true;
                    }
                    return super.performAccessibilityAction(hostView, action, args);
                }
            });
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(pct);
            pb.setPadding(0, dp(8), 0, 0);
            appStyle.decorative(pb);
            card.addView(pb);
            addSpacedCard(homeBody, card);
        }

        // Khối Vừa xuất hiện (15 phút qua)
        List<File> arrivals = FmAnalyzer.recentArrivals(15L * 60000L, 4);
        if (!arrivals.isEmpty()) {
            addSectionHeader(homeBody, "Vừa tải về / Vừa xuất hiện");
            long nowMs = System.currentTimeMillis();
            for (final File rf : arrivals) {
                long mins = Math.max(1, (nowMs - rf.lastModified()) / 60000L);
                addSpacedCard(homeBody, recentCard(rf,
                        mins + " phút trước • " + Fm.size(rf.length()) + " • trong "
                                + (rf.getParentFile() != null ? rf.getParentFile().getName() : "")));
            }
        }

        // Khối Danh mục nhanh
        addSectionHeader(homeBody, "Danh mục nhanh");
        String[][] cats = {
                {"Tài liệu", "Văn bản, DOCX, PDF, bảng tính", Fm.CAT_DOC},
                {"Ảnh", "Ảnh chụp, ảnh tải về, ảnh màn hình", Fm.CAT_IMAGE},
                {"Âm thanh & Nhạc", "Bản ghi âm, nhạc MP3, WAV, M4A", Fm.CAT_AUDIO},
                {"Video", "Video quay và phim tải về", Fm.CAT_VIDEO},
                {"Tệp nén & APK", "ZIP, RAR, 7Z, gói cài đặt", Fm.CAT_ARCHIVE},
                {"Tệp gần đây (7 ngày)", "Mọi tệp mới sửa trong 7 ngày qua", "recent"}
        };
        for (final String[] c : cats) {
            addSpacedCard(homeBody, appStyle.makeActionCard(
                    c[0], c[1], false,
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            if ("recent".equals(c[2])) {
                                final long since = System.currentTimeMillis() - 7L * 86400000L;
                                queryFiles("Tệp gần đây", new Filter() {
                                    public boolean ok(String p, String n, long size, long mod) { return mod >= since; }
                                }, BY_DATE, Integer.MAX_VALUE);
                            } else {
                                queryFiles(c[0], new Filter() {
                                    public boolean ok(String p, String n, long size, long mod) {
                                        String fc = Fm.category(new File(p));
                                        if (Fm.CAT_DOC.equals(c[2])) return Fm.CAT_DOC.equals(fc) || Fm.CAT_TEXT.equals(fc);
                                        if (Fm.CAT_ARCHIVE.equals(c[2])) return Fm.CAT_ARCHIVE.equals(fc) || Fm.CAT_APK.equals(fc);
                                        return c[2].equals(fc);
                                    }
                                }, BY_DATE, Integer.MAX_VALUE);
                            }
                        }
                    }));
        }

        // Lối tắt thư mục đã ghim & Thư mục hệ thống hay dùng
        addSectionHeader(homeBody, "Thư mục đã ghim & Lối tắt");
        File dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dlDir != null && dlDir.isDirectory()) {
            final File df = dlDir;
            addSpacedCard(homeBody, appStyle.makeActionCard(
                    "Tải xuống (Download)",
                    df.getAbsolutePath(),
                    false,
                    new View.OnClickListener() {
                        public void onClick(View v) { open(df, true, null, true); }
                    }));
        }
        File docDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        if (docDir != null && docDir.isDirectory()) {
            final File dcf = docDir;
            addSpacedCard(homeBody, appStyle.makeActionCard(
                    "Tài liệu (Documents)",
                    dcf.getAbsolutePath(),
                    false,
                    new View.OnClickListener() {
                        public void onClick(View v) { open(dcf, true, null, true); }
                    }));
        }
        File recDir = new File(Fm.internalRoot(), "Recordings/Meridian");
        if (!recDir.isDirectory()) recDir = new File(Fm.internalRoot(), "Meridian/Recordings");
        if (recDir.isDirectory()) {
            final File rf = recDir;
            addSpacedCard(homeBody, appStyle.makeActionCard(
                    "Bản ghi âm Meridian",
                    rf.getAbsolutePath(),
                    false,
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            open(rf, true, null, true);
                        }
                    }));
        }
        for (final String p : pins()) {
            final File pf = new File(p);
            addSpacedCard(homeBody, appStyle.makeActionCard(
                    Fm.folderTitle(this, pf),
                    pf.isDirectory() ? Fm.spokenPath(this, pf) : "Thư mục không còn tồn tại",
                    false,
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            if (pf.isDirectory()) {
                                open(pf, true, null, true);
                            } else say("Thư mục không còn tồn tại");
                        }
                    }));
        }
    }

    private void renderToolsTab() {
        if (toolsBody == null) return;
        toolsBody.removeAllViews();

        TextView heading = new TextView(this);
        heading.setText("Công cụ quản lý");
        appStyle.stylePageHeading(heading);
        heading.setPadding(0, dp(4), 0, dp(10));
        toolsBody.addView(heading);

        boolean wifiOn = WifiShareService.running(this);
        String wifiSub = wifiOn
                ? "Đang bật tại " + WifiShareService.url(this) + " — Chạm để xem hoặc tắt"
                : "Mở trang web truyền tệp hai chiều với máy tính qua Wi-Fi";
        addSpacedCard(toolsBody, appStyle.makeActionCard(
                "Chép tệp qua Wi-Fi với máy tính", wifiSub, wifiOn,
                new View.OnClickListener() { public void onClick(View v) { wifiDialog(); } }));

        addSpacedCard(toolsBody, appStyle.makeActionCard(
                "Phân tích dung lượng bộ nhớ",
                "Xem các thư mục chiếm nhiều dung lượng nhất kèm tỷ lệ %",
                false,
                new View.OnClickListener() { public void onClick(View v) { showStorageAnalyzer(cur); } }));

        addSpacedCard(toolsBody, appStyle.makeActionCard(
                "Tìm tệp trùng lặp (SHA-256)",
                "Quét tệp giống hệt nội dung và dọn giữ 1 bản mới nhất",
                false,
                new View.OnClickListener() { public void onClick(View v) { showDuplicateFinder(cur); } }));

        int trashCount = FileOps.Trash.list(this).size();
        addSpacedCard(toolsBody, appStyle.makeActionCard(
                "Thùng rác (" + trashCount + " mục)",
                "Khôi phục tệp đã xoá hoặc dọn sạch vĩnh viễn",
                false,
                new View.OnClickListener() { public void onClick(View v) { trashDialog(); } }));

        addSpacedCard(toolsBody, appStyle.makeActionCard(
                "Dọn dẹp bộ nhớ",
                "Tìm tệp lớn, thư mục rỗng và gói APK cũ",
                false,
                new View.OnClickListener() { public void onClick(View v) { cleanupMenu(); } }));
    }

    private void renderSettingsTab() {
        if (settingsBody == null) return;
        settingsBody.removeAllViews();

        TextView heading = new TextView(this);
        heading.setText("Cài đặt Quản lý tệp");
        appStyle.stylePageHeading(heading);
        heading.setPadding(0, dp(4), 0, dp(8));
        settingsBody.addView(heading);

        addSectionHeader(settingsBody, "Hiển thị tệp ẩn");
        final boolean dot = prefs.getBoolean("show_dot", false);
        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Hiện tệp ẩn hệ thống (dấu chấm)",
                dot ? "Đang bật" : "Đang tắt",
                dot,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        prefs.edit().putBoolean("show_dot", !dot).apply();
                        reload(true);
                        renderSettingsTab();
                        say(dot ? "Đã ẩn tệp hệ thống" : "Đã hiện tệp hệ thống");
                    }
                }));

        final boolean uh = prefs.getBoolean("show_user_hidden", false);
        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Hiện các mục bạn đã ẩn",
                uh ? "Đang bật" : "Đang tắt",
                uh,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        prefs.edit().putBoolean("show_user_hidden", !uh).apply();
                        reload(true);
                        renderSettingsTab();
                        say(uh ? "Đã ngừng hiện các mục đã ẩn" : "Đã hiện các mục đã ẩn");
                    }
                }));

        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Quản lý các mục đã ẩn",
                "Xem lại và bỏ ẩn các tệp hoặc thư mục đã ẩn",
                false,
                new View.OnClickListener() { public void onClick(View v) { manageHidden(); } }));

        addSectionHeader(settingsBody, "Cách đọc thông tin tệp");
        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Mức chi tiết mỗi dòng",
                READ_NAMES[prefs.getInt("read_mode", 0)],
                false,
                new View.OnClickListener() { public void onClick(View v) { chooseReadMode(); } }));

        final boolean fm = prefs.getBoolean("friendly_media", true);
        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Đọc tự nhiên tên ảnh/video máy ảnh",
                fm ? "Đang bật (ví dụ: Ảnh chụp ngày 8 tháng 12 lúc 17 giờ 5 phút)" : "Đang tắt",
                fm,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        prefs.edit().putBoolean("friendly_media", !fm).apply();
                        adapter.notifyDataSetChanged();
                        renderSettingsTab();
                        say(fm ? "Đã tắt đọc tự nhiên tên ảnh máy ảnh" : "Đã bật đọc tự nhiên tên ảnh máy ảnh");
                    }
                }));

        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Đồng bộ trình đọc màn hình Meridian",
                "Âm báo, giọng nói và đọc vị trí danh sách tự động tuân theo cài đặt chung của trình đọc màn hình Meridian.",
                false,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        say("Âm báo, giọng nói và vị trí danh sách tự động theo cài đặt của trình đọc màn hình Meridian");
                    }
                }));

        addSectionHeader(settingsBody, "Thông báo thông minh");
        final boolean smartNotif = DownloadWatcher.isEnabled(this);
        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Thông báo thông minh khi có tệp mới tải về",
                smartNotif
                        ? "Đang bật — Tự nhận diện tệp mới ở Tải xuống, Zalo, Messenger để đọc chữ (OCR), tóm tắt hoặc mở nhanh"
                        : "Đang tắt",
                smartNotif,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        boolean next = !smartNotif;
                        DownloadWatcher.setEnabled(FileActivity.this, next);
                        renderSettingsTab();
                        say(next ? "Đã bật thông báo thông minh khi có tệp mới tải về"
                                : "Đã tắt thông báo thông minh khi có tệp mới tải về");
                    }
                }));

        addSectionHeader(settingsBody, "Quyền và hệ thống");
        boolean granted = hasAccess();
        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Quyền quản lý tất cả các tệp",
                granted ? "Đã cấp quyền đầy đủ" : "Chưa cấp quyền — Chạm để mở trang cấp quyền",
                !granted,
                new View.OnClickListener() { public void onClick(View v) { requestAccess(); } }));

        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Nhật ký sự cố",
                "Xem hoặc sao chép chi tiết lỗi kỹ thuật nội bộ",
                false,
                new View.OnClickListener() { public void onClick(View v) { incidentLog(); } }));

        addSpacedCard(settingsBody, appStyle.makeActionCard(
                "Tác giả Quản lý tệp Meridian",
                "Huỳnh Ngọc Nghi và Phương Lê",
                false,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        say("Tác giả Quản lý tệp Meridian: Huỳnh Ngọc Nghi và Phương Lê");
                    }
                }));
    }
    // =====================================================================
    //  DANH SÁCH
    // =====================================================================

    class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int p) { return shown.get(p); }
        public long getItemId(int p) { return p; }

        public View getView(final int pos, View cv, ViewGroup parent) {
            LinearLayout row;
            TextView badgeTv;
            TextView nameTv;
            TextView metaTv;
            if (cv instanceof LinearLayout && cv.getTag() instanceof TextView[]) {
                row = (LinearLayout) cv;
                TextView[] refs = (TextView[]) cv.getTag();
                badgeTv = refs[0];
                nameTv = refs[1];
                metaTv = refs[2];
            } else {
                row = new LinearLayout(FileActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(60));
                row.setPadding(dp(12), dp(10), dp(12), dp(10));

                badgeTv = appStyle.makeDecorativeBadge("TỆP");
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(42), dp(36));
                blp.rightMargin = dp(12);
                row.addView(badgeTv, blp);

                LinearLayout col = new LinearLayout(FileActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                nameTv = new TextView(FileActivity.this);
                nameTv.setTextSize(16);
                nameTv.setTypeface(null, Typeface.BOLD);
                metaTv = new TextView(FileActivity.this);
                metaTv.setTextSize(13);
                metaTv.setPadding(0, dp(2), 0, 0);
                col.addView(nameTv);
                col.addView(metaTv);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.setTag(new TextView[]{badgeTv, nameTv, metaTv});
            }

            final File f = shown.get(pos);
            String meta = meta(f);
            boolean sel = selected.contains(f.getAbsolutePath());
            row.setBackground(appStyle.cardDrawable(sel));
            badgeTv.setText(badgeOf(f));
            nameTv.setTextColor(sel ? appStyle.green : appStyle.ink);
            nameTv.setText((sel ? "✔ " : "") + f.getName());
            metaTv.setTextColor(appStyle.secondary);
            metaTv.setText(meta);

            String d = describe(f, pos);
            if (pos == prefixPos && pendingPrefix != null) d = pendingPrefix + d;
            row.setContentDescription(d);
            row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                List<Act> last;

                @Override
                public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(hostView, info);
                    boolean isSel = selected.contains(f.getAbsolutePath());
                    info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(pos, 1, 0, 1, false, isSel));
                    if (Build.VERSION.SDK_INT >= 30 && selectMode) {
                        info.setStateDescription(isSel ? "Đã chọn" : "Chưa chọn");
                    }
                    last = itemActs(f);
                    for (int i = 0; i < last.size(); i++) {
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + i, last.get(i).label));
                    }
                }

                @Override
                public boolean performAccessibilityAction(View hostView, int action, Bundle args) {
                    if (last != null && action >= ACTION_BASE && action < ACTION_BASE + last.size()) {
                        last.get(action - ACTION_BASE).run.run();
                        return true;
                    }
                    if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                        // A deliberate move to another item supersedes queued focus retries.
                        if (pos < shown.size() && f.equals(shown.get(pos))) {
                            // TalkBack may auto-focus the first visible row just after a
                            // reveal. Only allow that once, before our first request.
                            boolean initial = allowInitialRow && pos == list.getFirstVisiblePosition();
                            allowInitialRow = false;
                            if (!initial && !f.getAbsolutePath().equals(restoreTargetPath)) cancelFileFocusRestore();
                            lastFocusName = f.getName();
                            lastFocusPath = f.getAbsolutePath();
                            if (!resultsMode && cur != null) focusMem.put(cur.getAbsolutePath(), f.getName());
                        }
                        if (pos >= shown.size() - FmLazyScanner.PREFETCH_THRESHOLD) {
                            maybeLoadMoreLazyQuery();
                        }
                    }
                    return super.performAccessibilityAction(hostView, action, args);
                }
            });
            return row;
        }
    }

    private String badgeOf(File f) {
        if (f.isDirectory()) return "TM";
        String ext = Fm.ext(f.getName());
        if ("pdf".equals(ext)) return "PDF";
        if ("docx".equals(ext) || "doc".equals(ext)) return "DOC";
        if ("apk".equals(ext) || FmApk.isSplitPackage(f.getName())) return "APK";
        String cat = Fm.category(f);
        if (Fm.CAT_IMAGE.equals(cat)) return "ẢNH";
        if (Fm.CAT_AUDIO.equals(cat)) return "NHẠC";
        if (Fm.CAT_VIDEO.equals(cat)) return "VID";
        if (Fm.CAT_ARCHIVE.equals(cat) || "zip".equals(ext) || FmArchive.kind(f.getName()) != null) return "NÉN";
        if (Fm.CAT_TEXT.equals(cat)) return "TXT";
        return "TỆP";
    }

    private int childCount(File dir) {
        Integer c = countCache.get(dir.getAbsolutePath());
        if (c != null) return c;
        String[] l = dir.list();
        int n = 0;
        if (l != null) {
            boolean dot = prefs.getBoolean("show_dot", false);
            for (String s : l) if (dot || !s.startsWith(".")) n++;
        }
        countCache.put(dir.getAbsolutePath(), n);
        return n;
    }

    private String meta(File f) {
        StringBuilder b = new StringBuilder();
        if (f.isDirectory()) b.append(childCount(f)).append(" mục");
        else b.append(Fm.typeName(f)).append(", ").append(Fm.size(f.length()));
        b.append(", ").append(Fm.date(f.lastModified()));
        if (resultsMode && f.getParentFile() != null) b.append(", trong ").append(Fm.spokenPath(this, f.getParentFile()));
        String note = resultNotes.get(f.getAbsolutePath());
        if (resultsMode && note != null) b.append("\n").append(note);
        return b.toString();
    }

    /** Câu đọc của một dòng, theo cách đọc người dùng chọn. */
    private String describe(File f, int pos) {
        int mode = prefs.getInt("read_mode", 0);
        StringBuilder b = new StringBuilder();
        if (selectMode && selected.contains(f.getAbsolutePath())) b.append("Đã chọn, ");
        b.append(f.getName());
        if (!f.isDirectory() && prefs.getBoolean("friendly_media", true)) {
            String cam = FmQuickPeek.friendlyCameraName(f.getName());
            if (cam != null) b.append(", ").append(cam);
        }
        if (mode <= 2) {
            if (f.isDirectory()) b.append(", thư mục");
            else b.append(", ").append(Fm.typeName(f).toLowerCase());
        }
        if (mode <= 1) {
            if (f.isDirectory()) b.append(", ").append(childCount(f)).append(" mục");
            else b.append(", ").append(Fm.size(f.length()));
        }
        if (mode == 0) b.append(", sửa ").append(Fm.date(f.lastModified()));
        if (resultsMode && f.getParentFile() != null) b.append(", trong ").append(Fm.spokenPath(this, f.getParentFile()));
        String note = resultsMode ? resultNotes.get(f.getAbsolutePath()) : null;
        if (note != null) b.append(", ").append(note);
        if (!f.isDirectory()) {
            String docPos = FmDocumentReader.savedPositionLabel(this, f);
            if (docPos != null) b.append(", ").append(docPos);
            String aiNote = FmNotesStore.getSpokenSummary(this, f.getAbsolutePath());
            if (aiNote != null) b.append(", ").append(aiNote);
            if (Fm.CAT_AUDIO.equals(Fm.category(f))) {
                String musicHint = meridianMusicSpokenHint(f.getAbsolutePath());
                if (musicHint != null) b.append(", ").append(musicHint);
            }
        }
        if (clip.contains(f)) b.append(clipMove ? ", trong khay cắt" : ", trong khay sao chép");
        if (isUserHidden(f)) b.append(", đã ẩn");
        return b.toString();
    }

    private View rowView(int pos) {
        int first = list.getFirstVisiblePosition();
        if (pos < first || pos > list.getLastVisiblePosition()) return null;
        return list.getChildAt(pos - first);
    }

    // =====================================================================
    //  MỞ THƯ MỤC, LỊCH SỬ, NHỚ TIÊU ĐIỂM
    // =====================================================================

    /** Mở thư mục. focus: tên mục cần đặt tiêu điểm (null: mục đã nhớ của thư mục này). */
    void open(File dir, boolean addHistory, String focus, boolean announce) {
        if (!hasAccess()) {
            askAccess();
            return;
        }
        File[] test = dir.listFiles();
        if (test == null) {
            say("Không mở được " + dir.getName() + ". Thư mục không có quyền đọc");
            return;
        }
        boolean fromOtherTab = currentTab != TAB_FILES;
        if (addHistory && cur != null) {
            if (pageHistory.shouldTrackDirectory(fromOtherTab, resultsMode)) {
                rememberReturnPage();
            } else {
                backStack.add(cur.getAbsolutePath());
                if (backStack.size() > 100) backStack.remove(0);
                fwdStack.clear();
            }
        }
        invalidatePageWork();
        closeLazyQuery();
        boolean wasResults = resultsMode;
        cur = dir;
        resultsMode = false;
        if (addHistory && fromOtherTab) selectTab(TAB_FILES, false);
        if (focus != null || wasResults || (addHistory && fromOtherTab)) {
            searchRow.setVisibility(View.GONE);
            searchEd.setText("");
        } else if (searchRow.getVisibility() == View.VISIBLE && !wasResults) {
            searchEd.setText("");
        }
        lastFocusPath = null;
        lastFocusName = null;
        pendingFocus = focus != null ? focus : focusMem.get(dir.getAbsolutePath());
        countFrequent(dir);
        if (announce) beep(nextDirTone);
        nextDirTone = TONE_DIR;
        trackTab();
        loadList(announce);
    }

    void reload(boolean keepFocus) {
        if (cur == null) return;
        if (resultsMode) {
            String path = lastFocusPath;
            int index = focusedIndex();
            for (Iterator<File> it = all.iterator(); it.hasNext();) {
                File file = it.next();
                if (!file.exists() || isUserHidden(file)) {
                    it.remove();
                    activeLazyPaths.remove(file.getAbsolutePath());
                    resultNotes.remove(file.getAbsolutePath());
                }
            }
            applyFilter();
            updateHeader();
            if (keepFocus && currentTab == TAB_FILES && searchRow.getVisibility() != View.VISIBLE) {
                restoreFileFocus(path, index);
            }
            requestVisibleResults();
            return;
        }
        pendingFocus = keepFocus ? lastFocusName : null;
        loadList(false);
        if (keepFocus && pendingFocus != null) focusAfterLoad(null);
    }

    private void loadList(boolean announce) {
        countCache.clear();
        all.clear();
        File[] l = cur.listFiles();
        boolean dot = prefs.getBoolean("show_dot", false), showHid = prefs.getBoolean("show_user_hidden", false);
        if (l != null) {
            for (File f : l) {
                boolean isTarget = pendingFocus != null && f.getName().equalsIgnoreCase(pendingFocus);
                if (!isTarget && !dot && f.getName().startsWith(".")) continue;
                if (!isTarget && !showHid && isUserHidden(f)) continue;
                all.add(f);
            }
        }
        applyFilter();
        if (pendingFocus != null && !containsFileName(shown, pendingFocus) && containsFileName(all, pendingFocus)) {
            if (!"all".equals(prefs.getString("filter_cat", "all"))) {
                prefs.edit().putString("filter_cat", "all").apply();
                rebuildFilterChips();
                applyFilter();
            }
        }
        updateHeader();
        if (announce) focusAfterLoad(titleSpoken());
    }

    private final Runnable filterRun = new Runnable() {
        public void run() {
            if (currentTab != TAB_FILES || searchRow.getVisibility() != View.VISIBLE) return;
            applyFilter();
            updateHeader();
            requestVisibleResults();
            h.removeCallbacks(countSay);
            if (searchEd.getText().length() > 0) h.postDelayed(countSay, 700);
        }
    };

    private final Runnable countSay = new Runnable() {
        public void run() {
            say(shown.size() == 0 ? "Không có kết quả. Nhấn Tìm toàn máy để tìm trong cả máy"
                    : shown.size() + " kết quả");
        }
    };

    private String currentFilter() {
        return resultsMode ? resultFilter : prefs.getString("filter_cat", "all");
    }

    private int currentOrder() {
        return resultsMode ? resultOrder : prefs.getInt("sort_mode", 0);
    }

    private String sortLabel(int mode) {
        return mode < 0 ? "Thứ tự kết quả ban đầu" : SORT_NAMES[mode];
    }

    private void applyFilter() {
        shown.clear();
        project(all);
    }

    private void project(List<File> source) {
        String cat = currentFilter();
        String q = Fm.fold(searchRow.getVisibility() == View.VISIBLE ? searchEd.getText().toString().trim() : "");
        for (File f : source) {
            if (!matchCat(f, cat)) continue;
            if (!q.isEmpty() && !Fm.fold(f.getName()).contains(q)
                    && !FmNotesStore.matches(this, f.getAbsolutePath(), q)) continue;
            shown.add(f);
        }
        if (currentOrder() >= 0) sort(shown);
        if (resultsMode) {
            resultsTitle = resultSummary;
            if (!"all".equals(cat) || !q.isEmpty()) resultsTitle += ", đang hiện " + shown.size() + " mục";
        }
        adapter.notifyDataSetChanged();
    }

    private void refreshOrderOrFilter() {
        String path = lastFocusPath;
        int index = focusedIndex();
        applyFilter();
        updateHeader();
        if (currentTab == TAB_FILES) {
            restoreFileFocus(path, index);
            requestVisibleResults();
        }
    }

    private boolean matchCat(File f, String cat) {
        if ("all".equals(cat)) return true;
        String c = Fm.category(f);
        if ("folder".equals(cat)) return f.isDirectory();
        if ("media".equals(cat)) return Fm.CAT_AUDIO.equals(c) || Fm.CAT_VIDEO.equals(c);
        if ("document".equals(cat)) return Fm.CAT_DOC.equals(c) || Fm.CAT_TEXT.equals(c);
        if ("archive".equals(cat)) return Fm.CAT_ARCHIVE.equals(c) || Fm.CAT_APK.equals(c);
        return cat.equals(c);
    }

    static final String[] SORT_NAMES = {"Tên, A đến Z", "Tên, Z đến A", "Dung lượng, nhỏ đến lớn",
            "Dung lượng, lớn đến nhỏ", "Ngày sửa, mới nhất trước", "Ngày sửa, cũ nhất trước", "Loại tệp"};

    private void sort(List<File> l) {
        final int mode = currentOrder();
        final java.text.Collator col = java.text.Collator.getInstance(new java.util.Locale("vi"));
        Collections.sort(l, new Comparator<File>() {
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                int r;
                switch (mode) {
                    case 1: r = col.compare(b.getName(), a.getName()); break;
                    case 2: r = Long.compare(a.isDirectory() ? 0 : a.length(), b.isDirectory() ? 0 : b.length()); break;
                    case 3: r = Long.compare(b.isDirectory() ? 0 : b.length(), a.isDirectory() ? 0 : a.length()); break;
                    case 4: r = Long.compare(b.lastModified(), a.lastModified()); break;
                    case 5: r = Long.compare(a.lastModified(), b.lastModified()); break;
                    case 6: r = Fm.ext(a.getName()).compareTo(Fm.ext(b.getName())); break;
                    default: r = 0;
                }
                if (r == 0) r = col.compare(a.getName(), b.getName());
                return r != 0 ? r : a.getAbsolutePath().compareTo(b.getAbsolutePath());
            }
        });
    }

    private String titleSpoken() {
        if (resultsMode) return resultsTitle + ". ";
        String t = Fm.folderTitle(this, cur) + ", " + shown.size() + " mục";
        if (!"all".equals(prefs.getString("filter_cat", "all"))) t += ", đang lọc";
        return t + ". ";
    }

    private void updateHeader() {
        if (cur == null) return;
        boolean canUp = resultsMode || pageHistory.hasReturnPage() || (cur.getParentFile() != null && !Fm.isVolumeRoot(this, cur));
        if (resultsMode) {
            titleTv.setText(resultsTitle);
            titleTv.setContentDescription(resultsTitle + ". Chạm đúp để đóng kết quả");
        } else {
            String t = Fm.folderTitle(this, cur) + ", " + shown.size() + " mục";
            String cat = prefs.getString("filter_cat", "all");
            if (!"all".equals(cat)) t += ", lọc: " + catName(cat);
            titleTv.setText(t);
            titleTv.setContentDescription(t + (pageHistory.hasReturnPage()
                    ? ". Chạm đúp để quay lại" : (canUp ? ". Chạm đúp để lên thư mục cha" : "")));
        }
        if (Build.VERSION.SDK_INT >= 28 && rootView != null && currentTab == TAB_FILES) {
            rootView.setAccessibilityPaneTitle(titleTv.getText());
        }
        updateBars();
    }

    private void updateBars() {
        selBar.setVisibility(selectMode ? View.VISIBLE : View.GONE);
        selTv.setText("Đã chọn " + selected.size());
        pasteBar.setVisibility(!clip.isEmpty() && !resultsMode ? View.VISIBLE : View.GONE);
        btnPaste.setText((clipMove ? "Di chuyển " : "Dán ") + clip.size() + " mục vào đây");
    }

    private static boolean containsFileName(List<File> items, String name) {
        if (name == null || items == null) return false;
        for (File item : items) {
            if (item != null && name.equalsIgnoreCase(item.getName())) return true;
        }
        return false;
    }

    private void cancelFileFocusRestore() {
        if (!focusRestorePending) return;
        ++focusGen;
        focusRestorePending = false;
        clearFocusPrefix();
    }

    private void clearFocusPrefix() {
        pendingPrefix = null;
        int old = prefixPos;
        prefixPos = -1;
        View w = old >= 0 ? rowView(old) : null;
        if (w != null && old < shown.size()) w.setContentDescription(describe(shown.get(old), old));
    }

    private boolean stillRestoring(int gen, int pos) {
        if (gen != focusGen || !focusRestorePending) return false;
        if (currentTab != TAB_FILES || pos >= shown.size()
                || !shown.get(pos).getAbsolutePath().equals(restoreTargetPath)) {
            cancelFileFocusRestore();
            return false;
        }
        return true;
    }

    /** Đặt tiêu điểm vào mục đã nhớ (hoặc mục đầu), đọc kèm tên thư mục trong cùng một câu. */
    private void focusAfterLoad(final String prefix) {
        if (currentTab != TAB_FILES) return;
        final int gen = ++focusGen;
        if (shown.isEmpty()) {
            focusRestorePending = false;
            clearFocusPrefix();
            if (prefix != null) say(prefix + (resultsMode ? "Không có kết quả" : "Thư mục trống"));
            pendingFocus = null;
            return;
        }
        int pos = 0;
        if (pendingFocus != null) {
            for (int i = 0; i < shown.size(); i++) {
                if (shown.get(i).getName().equals(pendingFocus)) {
                    pos = i;
                    break;
                }
            }
            if (pos == 0 && !shown.get(0).getName().equals(pendingFocus)) {
                for (int i = 0; i < shown.size(); i++) {
                    if (shown.get(i).getName().equalsIgnoreCase(pendingFocus)) {
                        pos = i;
                        break;
                    }
                }
            }
        }
        allowInitialRow = pendingFocus != null;
        pendingFocus = null;
        final int p = pos;
        pendingPrefix = prefix;
        prefixPos = prefix == null ? -1 : p;
        focusRestorePending = true;
        restoreTargetPath = shown.get(p).getAbsolutePath();
        adapter.notifyDataSetChanged();
        list.post(new Runnable() {
            public void run() {
                if (stillRestoring(gen, p)) list.setSelectionFromTop(p, dp(48));
            }
        });
        scheduleAccessibilityFocus(gen, p, prefix, 0);
    }

    private void scheduleAccessibilityFocus(final int gen, final int p, final String prefix, final int attempt) {
        long delay = attempt == 0 ? 220L : 320L;
        h.postDelayed(new Runnable() {
            public void run() {
                if (!stillRestoring(gen, p)) return;
                View v = rowView(p);
                if (v == null) {
                    list.setSelectionFromTop(p, dp(48));
                    if (attempt < 2) {
                        scheduleAccessibilityFocus(gen, p, prefix, attempt + 1);
                        return;
                    }
                    if (prefix != null) say(prefix);
                    cancelFileFocusRestore();
                    return;
                }
                allowInitialRow = false;
                v.requestFocus();
                if (!stillRestoring(gen, p)) return;
                boolean accepted = v.isAccessibilityFocused() ||
                        v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                if (!stillRestoring(gen, p)) return;
                // Retry only a failed request, never steal focus back after a successful one.
                if (!accepted && attempt == 0) {
                    scheduleAccessibilityFocus(gen, p, prefix, 1);
                    return;
                }
                focusRestorePending = false;
                lastFocusName = shown.get(p).getName();
                lastFocusPath = restoreTargetPath;
                if (!resultsMode && cur != null) focusMem.put(cur.getAbsolutePath(), lastFocusName);
                if (prefix != null) h.postDelayed(() -> {
                    if (gen == focusGen) clearFocusPrefix();
                }, 2500);
            }
        }, delay);
    }

    void rememberCard(View view) {
        if (currentTab == TAB_FILES || view.getTag() == null) return;
        LinearLayout body = bodyForTab(currentTab);
        if (body == null || view.getParent() != body) return;
        lastCardKey[currentTab] = view.getTag().toString();
        lastCardIndex[currentTab] = body.indexOfChild(view);
    }

    private LinearLayout bodyForTab(int tab) {
        if (tab == TAB_HOME) return homeBody;
        if (tab == TAB_TOOLS) return toolsBody;
        if (tab == TAB_SETTINGS) return settingsBody;
        return null;
    }

    private int focusedIndex() {
        if (lastFocusPath != null) {
            for (int i = 0; i < shown.size(); i++) {
                if (lastFocusPath.equals(shown.get(i).getAbsolutePath())) return i;
            }
        }
        return Math.max(0, list.getFirstVisiblePosition());
    }

    private void rememberExternalFocus() {
        if (lastFocusPath != null) {
            resumeFocusPath = lastFocusPath;
            return;
        }
        File item = focusedFile();
        resumeFocusPath = item == null ? null : item.getAbsolutePath();
    }

    private void cancelSearchWork() {
        ++searchGen;
        pendingGlobal = false;
        contentRunning = false;
        h.removeCallbacks(filterRun);
        h.removeCallbacks(countSay);
    }

    private void invalidatePageWork() {
        cancelSearchWork();
        ++focusGen;
        focusRestorePending = false;
        pendingFocus = null;
        pendingPrefix = null;
        prefixPos = -1;
        resumeFocusPath = null;
    }

    private void rememberReturnPage() {
        if (currentTab != TAB_FILES) pageHistory.clear();
        pageHistory.push(new PageState());
    }

    private void beginResults() {
        rememberReturnPage();
        invalidatePageWork();
        closeLazyQuery();
        resultFilter = "all";
        resultOrder = -1;
        searchRow.setVisibility(View.GONE);
        searchEd.setText("");
        lastFocusPath = null;
        lastFocusName = null;
        selectTab(TAB_FILES, false);
    }

    private boolean returnToPreviousPage() {
        PageState page = pageHistory.pop();
        if (page == null) return false;
        invalidatePageWork();
        closeLazyQuery();
        if (selectMode) exitSelect(false);
        cur = page.directory;
        resultsMode = false;
        resultNotes.clear();
        lastFocusName = null;
        lastFocusPath = null;
        searchRow.setVisibility(page.searchVisible && page.tab == TAB_FILES ? View.VISIBLE : View.GONE);
        searchEd.setText(page.searchText);
        h.removeCallbacks(filterRun);
        prefs.edit().putString("filter_cat", page.filter).apply();
        if (cur == null || !cur.isDirectory()) cur = Fm.internalRoot();
        if (page.results) {
            resultFilter = page.category;
            resultOrder = page.order;
            if (page.query != null) startLazyQuery(page.query, page.files);
            else {
                resultsMode = true;
                resultSummary = page.title;
                all.clear();
                for (File file : page.files) if (file.exists() && !isUserHidden(file)) all.add(file);
                applyFilter();
            }
            resultNotes.putAll(page.notes);
            updateHeader();
        } else {
            trackTab();
            loadList(false);
        }
        selectTab(page.tab, false);
        if (page.tab == TAB_FILES) {
            restoreFileFocus(page.focusPath, page.focusIndex);
        } else {
            restoreCardFocus(page);
        }
        lastBackAtRoot = 0;
        return true;
    }

    private void restoreCardFocus(PageState page) {
        LinearLayout body = bodyForTab(page.tab);
        View target = null;
        if (body != null && page.cardKey != null) {
            if (page.cardIndex >= 0 && page.cardIndex < body.getChildCount()) {
                View candidate = body.getChildAt(page.cardIndex);
                if (page.cardKey.equals(candidate.getTag())) target = candidate;
            }
            if (target == null) for (int i = 0; i < body.getChildCount(); i++) {
                View candidate = body.getChildAt(i);
                if (page.cardKey.equals(candidate.getTag())) {
                    target = candidate;
                    break;
                }
            }
        }
        final View view = target != null ? target : tabButtons[page.tab];
        final int generation = ++focusGen;
        if (view != null) view.post(() -> {
            if (generation != focusGen || currentTab != page.tab || isHostDead()) return;
            view.requestRectangleOnScreen(new android.graphics.Rect(0, 0, view.getWidth(), view.getHeight()));
            view.requestFocus();
            view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }

    private void restoreFileFocus(String path, int fallback) {
        if (currentTab != TAB_FILES) return;
        clearFocusPrefix();
        if (shown.isEmpty()) {
            final int generation = ++focusGen;
            focusRestorePending = false;
            titleTv.post(() -> {
                if (generation == focusGen && currentTab == TAB_FILES && shown.isEmpty() && !isHostDead()) {
                    titleTv.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                }
            });
            return;
        }
        int position = Math.max(0, Math.min(fallback, shown.size() - 1));
        if (path != null) for (int i = 0; i < shown.size(); i++) {
            if (path.equals(shown.get(i).getAbsolutePath())) {
                position = i;
                break;
            }
        }
        final int index = position;
        lastFocusPath = shown.get(index).getAbsolutePath();
        lastFocusName = shown.get(index).getName();
        final int generation = ++focusGen;
        focusRestorePending = true;
        allowInitialRow = true;
        restoreTargetPath = lastFocusPath;
        list.post(() -> {
            if (stillRestoring(generation, index)) list.setSelectionFromTop(index, dp(48));
        });
        scheduleAccessibilityFocus(generation, index, null, 0);
    }

    private void goUp() {
        if (returnToPreviousPage()) return;
        if (resultsMode) {
            toggleSearch(false);
            return;
        }
        File p = cur.getParentFile();
        if (p == null || Fm.isVolumeRoot(this, cur) || p.listFiles() == null) {
            say("Đang ở cấp cao nhất của " + Fm.folderTitle(this, cur));
            return;
        }
        nextDirTone = TONE_UP;
        open(p, true, cur.getName(), true);
    }

    private void historyBack() {
        if (returnToPreviousPage()) return;
        if (resultsMode) {
            toggleSearch(false);
            return;
        }
        if (backStack.isEmpty()) {
            say("Không có thư mục trước");
            return;
        }
        String path = backStack.remove(backStack.size() - 1);
        fwdStack.add(cur.getAbsolutePath());
        String from = cur.getAbsolutePath();
        File to = new File(path);
        String focus = from.startsWith(path + "/") ? from.substring(path.length() + 1).split("/")[0] : null;
        if (focus != null) nextDirTone = TONE_UP;
        open(to, false, focus, true);
    }

    private void historyForward() {
        if (pageHistory.hasReturnPage() || fwdStack.isEmpty()) {
            say("Không có thư mục tiếp theo");
            return;
        }
        String path = fwdStack.remove(fwdStack.size() - 1);
        backStack.add(cur.getAbsolutePath());
        open(new File(path), false, null, true);
    }

    /** Thanh địa chỉ: chọn một cấp cha để nhảy tới. */
    private void showBreadcrumb() {
        List<Act> acts = new ArrayList<>();
        Fm.Volume v = Fm.volumeOf(this, cur);
        File f = cur;
        while (f != null) {
            final File target = f;
            boolean top = v != null && Fm.canon(f).equals(Fm.canon(v.root));
            acts.add(new Act((top ? v.label : f.getName()) + (f.equals(cur) ? ", đang ở đây" : ""), new Runnable() {
                public void run() {
                    String focus = null;
                    String c = cur.getAbsolutePath(), t = target.getAbsolutePath();
                    if (c.startsWith(t + "/")) focus = c.substring(t.length() + 1).split("/")[0];
                    open(target, true, focus, true);
                }
            }));
            if (top) break;
            f = f.getParentFile();
        }
        acts.add(new Act("Sao chép đường dẫn thư mục này", new Runnable() {
            public void run() { copyText(cur.getAbsolutePath(), "Đã sao chép đường dẫn"); }
        }));
        showActs("Đi tới thư mục cha", acts);
    }

    private void countFrequent(File dir) {
        try {
            JSONObject o = new JSONObject(prefs.getString("freq", "{}"));
            String k = dir.getAbsolutePath();
            o.put(k, o.optInt(k, 0) + 1);
            if (o.length() > 300) o = new JSONObject();
            prefs.edit().putString("freq", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public boolean onBackPressed() {
        if (contentRunning) {
            stopContentSearch();
            return true;
        }
        if (currentTab != TAB_FILES) {
            if (currentTab != TAB_HOME) {
                selectTab(TAB_HOME, true);
                return true;
            }
            long now = System.currentTimeMillis();
            if (now - lastBackAtRoot < 2500) {
                finish();
                return true;
            }
            lastBackAtRoot = now;
            say("Nhấn Quay lại lần nữa để thoát Quản lý tệp");
            return true;
        }
        if (selectMode) {
            exitSelect(true);
            return true;
        }
        if (searchRow.getVisibility() == View.VISIBLE || resultsMode) {
            toggleSearch(false);
            return true;
        }
        if (returnToPreviousPage()) return true;
        File p = cur == null ? null : cur.getParentFile();
        if (p != null && !Fm.isVolumeRoot(this, cur) && p.listFiles() != null) {
            nextDirTone = TONE_UP;
            open(p, true, cur.getName(), true);
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackAtRoot < 2500) {
            finish();
            return true;
        }
        lastBackAtRoot = now;
        say("Nhấn Quay lại lần nữa để thoát Quản lý tệp");
        return true;
    }

    // =====================================================================
    //  CHẠM VÀO MỤC
    // =====================================================================

    private void itemClicked(File f) {
        if (selectMode) {
            toggleSelected(f);
            return;
        }
        lastFocusName = f.getName();
        lastFocusPath = f.getAbsolutePath();
        if (f.isDirectory()) {
            if (!resultsMode) focusMem.put(cur.getAbsolutePath(), f.getName());
            open(f, true, null, true);
        } else openFile(f);
    }

    void openFile(final File f) {
        if (!f.exists()) {
            say(f.getName() + " không còn tồn tại");
            reload(false);
            return;
        }
        if (pickMode && !pickCallbackPlugin.isEmpty()) {
            if (!matchesPickExt(f)) {
                say("Vui lòng chọn tệp có định dạng " + pickExts);
                return;
            }
            Bundle extras = new Bundle();
            extras.putString("meridian.music.picked_key", pickCallbackKey);
            extras.putString("meridian.music.picked_path", f.getAbsolutePath());
            String cbPlugin = pickCallbackPlugin;
            String cbClass = pickCallbackClass;
            pickMode = false;
            PluginHostBridge.launchProxyActivity(this, cbPlugin, cbClass, extras, false);
            finish();
            return;
        }
        String cat = Fm.category(f), e = Fm.ext(f.getName());
        if (FmApk.isSplitPackage(f.getName())) {
            showActs(f.getName(), splitApkActs(f));
            return;
        }
        if (FmArchive.kind(f.getName()) != null) {
            showActs(f.getName(), list(
                    new Act("Xem bên trong và giải nén chọn lọc", new Runnable() {
                        public void run() { browseArchive(f); }
                    }),
                    new Act("Giải nén toàn bộ vào thư mục mới tại đây", new Runnable() {
                        public void run() { extractArchive(f, null); }
                    }),
                    new Act("Mở bằng ứng dụng khác", new Runnable() {
                        public void run() { openExternal(f, true); }
                    })));
            return;
        }
        if (FmDocumentReader.isSupported(f)) {
            openPdfEpubMenu(f);
        } else if (FmTableReader.isTableFile(f)) {
            openTableInEditor(f, null);
        } else if (Fm.CAT_TEXT.equals(cat) || "docx".equals(e) || "rtf".equals(e)) {
            openInMeridianEditor(f);
        } else if (Fm.CAT_IMAGE.equals(cat) && !"svg".equals(e)) {
            FmViewers.showImage(host, f);
        } else if (Fm.CAT_AUDIO.equals(cat)) {
            if (musicReady()) openMediaInMeridianMusic(f);
            else openExternal(f, false);
        } else if ("zip".equals(e)) {
            showActs(f.getName(), list(
                    new Act("Xem bên trong", new Runnable() {
                        public void run() { browseZip(f, "", null); }
                    }),
                    new Act("Giải nén vào thư mục mới tại đây", new Runnable() {
                        public void run() { unzip(f); }
                    }),
                    new Act("Mở bằng ứng dụng khác", new Runnable() {
                        public void run() { openExternal(f, true); }
                    })));
        } else if (Fm.CAT_APK.equals(cat)) {
            install(f);
        } else {
            openExternal(f, false);
        }
    }

    private void openExternal(File f, boolean chooser) {
        try {
            Intent i = FmUri.viewIntent(host, f, null);
            rememberExternalFocus();
            host.startActivity(chooser ? Intent.createChooser(i, "Mở " + f.getName() + " bằng") : i);
        } catch (ActivityNotFoundException ex) {
            if (!chooser) {
                try {
                    Intent any = FmUri.viewIntent(host, f, "*/*");
                    host.startActivity(Intent.createChooser(any, "Mở " + f.getName() + " bằng"));
                    return;
                } catch (Throwable error) {
                    FmLog.log(this, "openExternal", FmLog.stack(error), false);
                }
            }
            resumeFocusPath = null;
            say("Không có ứng dụng nào mở được " + Fm.typeName(f).toLowerCase());
        } catch (Throwable ex) {
            resumeFocusPath = null;
            FmLog.log(this, "openExternal", FmLog.stack(ex), false);
            say("Không mở được tệp này bằng ứng dụng ngoài");
        }
    }

    private void install(final File f) {
        // A single APK goes straight to Android. Only split packages need an install session.
        String message = FmApkLauncher.open(host, f);
        resumeFocusPath = message == null ? f.getAbsolutePath() : null;
        if (message != null) say(message);
    }

    // =====================================================================
    //  THAO TÁC CỦA MỘT MỤC (menu Thao tác của trình đọc màn hình và nhấn giữ)
    // =====================================================================

    /** Một mục mở ra nhóm thao tác con. Không có thao tác con thì không thêm. */
    private void addGroup(List<Act> to, final String title, final List<Act> sub) {
        if (sub.isEmpty()) return;
        to.add(new Act(title, new Runnable() {
            public void run() { showActs(title, sub); }
        }));
    }

    /**
     * Thao tác của một mục: chỉ giữ các việc cần nhất ở trên (sao chép, cắt, dán, chia sẻ, đổi tên, xoá).
     * Không có mục Mở: chạm đúp vào mục là mở. Mọi việc khác nằm trong nhóm "Thao tác khác".
     */
    private List<Act> itemActs(final File f) {
        List<Act> a = new ArrayList<>();
        final String p = f.getAbsolutePath();
        if (selectMode) {
            if (rangeAnchor != null && !rangeAnchor.equals(p)) {
                a.add(new Act("Chọn liền một dải đến mục này", new Runnable() {
                    public void run() { selectRange(f); }
                }));
            }
            a.addAll(selectionActs());
            return a;
        }

        if (resultsMode && f.getParentFile() != null) {
            a.add(new Act("Mở thư mục chứa mục này", new Runnable() {
                public void run() {
                    lastFocusName = f.getName();
                    lastFocusPath = f.getAbsolutePath();
                    open(f.getParentFile(), true, f.getName(), true);
                }
            }));
        }

        List<Act> more = new ArrayList<>();

        // ----- 1. THƯ MỤC -----
        if (f.isDirectory()) {
            if (!clip.isEmpty()) {
                a.add(new Act((clipMove ? "Di chuyển " : "Dán ") + clip.size() + " mục vào thư mục này", new Runnable() {
                    public void run() { paste(f); }
                }));
            }
            if (musicReady()) {
                final ArrayList<String> dirAudio = audioPathsInDir(f);
                if (!dirAudio.isEmpty()) {
                    a.add(new Act("Phát cả thư mục bằng Meridian Music (" + dirAudio.size() + " bài)", new Runnable() {
                        public void run() { openPathsInMeridianMusic(dirAudio, f.getName(), false); }
                    }));
                    more.add(new Act("Thêm thư mục vào hàng đợi Meridian Music", new Runnable() {
                        public void run() { openPathsInMeridianMusic(dirAudio, f.getName(), true); }
                    }));
                }
            }
            a.add(new Act("Hỏi đáp AI trên thư mục này", new Runnable() { public void run() { askAboutFolderOrFiles(list(f), "thư mục " + f.getName()); } }));
            a.add(new Act("Sao chép", new Runnable() { public void run() { setClip(list(f), false); } }));
            a.add(new Act("Cắt", new Runnable() { public void run() { setClip(list(f), true); } }));
            if (!clip.isEmpty()) {
                a.add(new Act((clipMove ? "Thêm vào khay cắt (đang có " : "Thêm vào khay sao chép (đang có ") + clip.size() + " mục)", new Runnable() {
                    public void run() { appendClip(list(f), clipMove); }
                }));
                more.add(new Act("Xem khay chờ (" + clip.size() + " mục)", new Runnable() {
                    public void run() { showClipTrayDialog(); }
                }));
            }
            a.add(new Act("Đổi tên", new Runnable() { public void run() { rename(f); } }));
            a.add(new Act("Xoá", new Runnable() { public void run() { confirmDelete(list(f)); } }));
            final boolean pinned = pins().contains(p);
            a.add(new Act(pinned ? "Bỏ ghim khỏi Truy cập nhanh" : "Ghim vào Truy cập nhanh", new Runnable() {
                public void run() { setPinned(p, !pinned); }
            }));

            more.add(new Act("Phân tích dung lượng thư mục này", new Runnable() { public void run() { showStorageAnalyzer(f); } }));
            more.add(new Act("Mở trong thẻ mới", new Runnable() { public void run() { newTab(f); } }));
            if (hasZipTargetInCurrentDir(f)) {
                a.add(new Act("Thêm vào tệp ZIP có sẵn", new Runnable() { public void run() { pickZipAndAdd(list(f)); } }));
            } else {
                more.add(new Act("Thêm vào tệp ZIP có sẵn", new Runnable() { public void run() { pickZipAndAdd(list(f)); } }));
            }
            more.add(new Act("Nén thành ZIP", new Runnable() { public void run() { zip(list(f)); } }));
            more.add(new Act("Nén thành ZIP có mật khẩu", new Runnable() { public void run() { zip(list(f), true); } }));
            addCommonMoreActs(more, f, p, false, false);
            more.add(new Act("Đặt thư mục này ra màn hình chính", new Runnable() { public void run() { pinToHome(f); } }));
            addGroup(a, "Thao tác khác", more);
            return a;
        }

        // ----- 2. TỆP (thao tác động theo đúng định dạng) -----
        final String cat = Fm.category(f), ext = Fm.ext(f.getName());
        final boolean isTable = FmTableReader.isTableFile(f);
        final boolean isPdfOrEpub = FmDocumentReader.isSupported(f);
        final boolean isTextDoc = !isTable && (Fm.CAT_TEXT.equals(cat) || "docx".equals(ext) || "rtf".equals(ext));
        final boolean isImg = Fm.CAT_IMAGE.equals(cat) && !"svg".equals(ext);
        final boolean isAudio = Fm.CAT_AUDIO.equals(cat);
        final boolean isMedia = isAudio || Fm.CAT_VIDEO.equals(cat);
        final boolean isZip = "zip".equals(ext);
        final boolean isArchive = FmArchive.kind(f.getName()) != null;
        final boolean isSplitApk = FmApk.isSplitPackage(f.getName());
        final boolean isApk = "apk".equals(ext);

        if (isPdfOrEpub) {
            int savedPos = FmDocumentReader.getSavedPosition(this, f);
            String unit = FmDocumentReader.isPdf(f) ? "trang" : "chương";
            a.add(new Act(savedPos > 0
                    ? ("Đọc tiếp " + unit + " " + (savedPos + 1) + " trong Trình soạn thảo")
                    : "Đọc trong Trình soạn thảo Meridian",
                    new Runnable() { public void run() { openPdfEpubPageInEditor(f, FmDocumentReader.getSavedPosition(FileActivity.this, f), true); } }));
            a.add(new Act("Nhảy tới " + unit + "...", new Runnable() { public void run() { jumpPdfEpubPosition(f); } }));
            a.add(new Act("Tóm tắt nhanh tài liệu", new Runnable() { public void run() { summarizeDocument(f); } }));
            a.add(new Act("Hỏi đáp về tệp này", new Runnable() { public void run() { askAboutFile(f); } }));
            more.add(new Act("Xuất toàn bộ sang tệp văn bản (.txt)", new Runnable() { public void run() { exportPdfEpubToTxt(f); } }));
            more.add(new Act("Xem trước nhanh", new Runnable() { public void run() { quickPeekFile(f); } }));
        } else if (isTable) {
            a.add(new Act("Xem bảng trong Trình soạn thảo Meridian", new Runnable() { public void run() { openTableInEditor(f, null); } }));
            a.add(new Act("Tìm dữ liệu trong bảng", new Runnable() { public void run() { searchInTable(f); } }));
            a.add(new Act("Hỏi đáp về bảng này", new Runnable() { public void run() { askAboutFile(f); } }));
            more.add(new Act("Xuất bảng sang tệp văn bản (.txt)", new Runnable() { public void run() { exportTableToTxt(f); } }));
        } else if (isTextDoc) {
            a.add(new Act("Xem trước nhanh", new Runnable() { public void run() { quickPeekFile(f); } }));
            a.add(new Act("Tóm tắt nhanh tài liệu", new Runnable() { public void run() { summarizeDocument(f); } }));
            a.add(new Act("Hỏi đáp về tệp này", new Runnable() { public void run() { askAboutFile(f); } }));
            if (PluginHostBridge.isFeatureInstalled(this, "offline_translation")) {
                a.add(new Act("Dịch nội dung tệp", new Runnable() { public void run() { translateFileToEditor(f); } }));
            }
        } else if (isImg) {
            a.add(new Act("Mô tả ảnh bằng AI", new Runnable() { public void run() { describeImageWithAi(f); } }));
            a.add(new Act("Quét mã QR / mã vạch trong ảnh", new Runnable() { public void run() { scanQrInImage(f); } }));
            if (PluginHostBridge.isFeatureInstalled(this, "offline_ocr")) {
                a.add(new Act("Đọc chữ trong ảnh (OCR)", new Runnable() { public void run() { runOcrOnImage(f); } }));
                more.add(new Act("Hỏi đáp về chữ trong ảnh", new Runnable() { public void run() { askAboutFile(f); } }));
            }
            more.add(new Act("Đẩy ảnh mã QR này lên Màn hình chính Meridian", new Runnable() { public void run() { promptPushQrToLauncher(f, null); } }));
            more.add(new Act("Xem trước nhanh", new Runnable() { public void run() { quickPeekFile(f); } }));
        } else if (isMedia) {
            if (musicReady()) {
                a.add(new Act("Phát bằng Meridian Music", new Runnable() {
                    public void run() { openMediaInMeridianMusic(f); }
                }));
                a.add(new Act("Thêm vào hàng đợi Meridian Music", new Runnable() {
                    public void run() {
                        ArrayList<String> one = new ArrayList<>();
                        one.add(f.getAbsolutePath());
                        openPathsInMeridianMusic(one, f.getName(), true);
                    }
                }));
            }
            a.add(new Act("Xem trước nhanh", new Runnable() { public void run() { quickPeekFile(f); } }));
        } else if (isZip) {
            a.add(new Act("Xem bên trong ZIP", new Runnable() { public void run() { browseZip(f, "", null); } }));
            a.add(new Act("Giải nén vào thư mục mới tại đây", new Runnable() { public void run() { unzip(f); } }));
            if (!clip.isEmpty()) {
                a.add(new Act("Sao chép " + clip.size() + " mục trong khay vào ZIP này", new Runnable() {
                    public void run() { confirmAddToZip(new ArrayList<>(clip), f, ""); }
                }));
            }
            more.add(new Act("Xem trước nhanh", new Runnable() { public void run() { quickPeekFile(f); } }));
        } else if (isArchive) {
            a.add(new Act("Xem bên trong và giải nén chọn lọc", new Runnable() { public void run() { browseArchive(f); } }));
            a.add(new Act("Giải nén vào thư mục mới tại đây", new Runnable() { public void run() { extractArchive(f, null); } }));
        } else if (isSplitApk) {
            a.addAll(splitApkActs(f));
        } else if (isApk) {
            a.add(new Act("Cài đặt ứng dụng", new Runnable() { public void run() { install(f); } }));
            a.add(new Act("Xem trước nhanh", new Runnable() { public void run() { quickPeekFile(f); } }));
        }

        if (hasZipTargetInCurrentDir(f)) {
            a.add(new Act("Thêm vào tệp ZIP có sẵn", new Runnable() { public void run() { pickZipAndAdd(list(f)); } }));
        } else {
            more.add(new Act("Thêm vào tệp ZIP có sẵn", new Runnable() { public void run() { pickZipAndAdd(list(f)); } }));
        }

        // Thao tác cốt lõi cho mọi tệp
        a.add(new Act("Sao chép", new Runnable() { public void run() { setClip(list(f), false); } }));
        a.add(new Act("Cắt", new Runnable() { public void run() { setClip(list(f), true); } }));
        if (!clip.isEmpty()) {
            a.add(new Act((clipMove ? "Thêm vào khay cắt (đang có " : "Thêm vào khay sao chép (đang có ") + clip.size() + " mục)", new Runnable() {
                public void run() { appendClip(list(f), clipMove); }
            }));
            more.add(new Act("Xem khay chờ (" + clip.size() + " mục)", new Runnable() {
                public void run() { showClipTrayDialog(); }
            }));
        }
        a.add(new Act("Chia sẻ", new Runnable() { public void run() { share(list(f)); } }));
        a.add(new Act("Đổi tên", new Runnable() { public void run() { rename(f); } }));
        a.add(new Act("Xoá", new Runnable() { public void run() { confirmDelete(list(f)); } }));

        // Nhóm phụ phù hợp theo loại tệp
        final boolean filePinned = pins().contains(p);
        more.add(new Act(filePinned ? "Bỏ ghim khỏi Truy cập nhanh" : "Ghim vào Truy cập nhanh", new Runnable() {
            public void run() { setPinned(p, !filePinned); }
        }));
        more.add(new Act("Đặt tệp này ra màn hình chính", new Runnable() { public void run() { pinToHome(f); } }));
        more.add(new Act("Ghi chú tìm kiếm cho tệp này", new Runnable() { public void run() { editFileNote(f); } }));
        more.add(new Act("Mở bằng ứng dụng khác", new Runnable() { public void run() { openExternal(f, true); } }));
        boolean offerZip = !(isZip || isArchive || isApk || isSplitApk);
        addCommonMoreActs(more, f, p, offerZip, !(isZip || isArchive || isApk || isSplitApk));
        addGroup(a, "Thao tác khác", more);
        return a;
    }

    private void addCommonMoreActs(List<Act> more, final File f, final String p, boolean offerZip, boolean offerDup) {
        more.add(new Act("Chọn nhiều, bắt đầu từ mục này", new Runnable() {
            public void run() {
                selectMode = true;
                selected.clear();
                selected.add(p);
                rangeAnchor = p;
                updateBars();
                adapter.notifyDataSetChanged();
                beep(TONE_SEL);
                say("Đã chọn 1 mục");
            }
        }));
        if (offerZip) {
            more.add(new Act("Nén thành ZIP", new Runnable() { public void run() { zip(list(f)); } }));
            more.add(new Act("Nén thành ZIP có mật khẩu", new Runnable() { public void run() { zip(list(f), true); } }));
        }
        if (offerDup) {
            more.add(new Act("Tạo bản sao tại đây", new Runnable() { public void run() { duplicate(f); } }));
        }
        more.add(new Act("Thuộc tính", new Runnable() { public void run() { properties(f); } }));
        more.add(new Act("Sao chép tên", new Runnable() {
            public void run() { copyText(f.getName(), "Đã sao chép tên " + f.getName()); }
        }));
        more.add(new Act("Sao chép đường dẫn đầy đủ", new Runnable() {
            public void run() { copyText(p, "Đã sao chép đường dẫn"); }
        }));
        final boolean hid = isUserHidden(f);
        more.add(new Act(hid ? "Bỏ ẩn khỏi danh sách" : "Ẩn khỏi danh sách", new Runnable() {
            public void run() { setUserHidden(f, !hid); }
        }));
    }


    @SafeVarargs
    private static <T> List<T> list(T... xs) {
        List<T> l = new ArrayList<>();
        Collections.addAll(l, xs);
        return l;
    }

    // Preserve ListView's own accessibility delegate for normal clicks and selection.
    private static final class ActionRow extends TextView {
        Runnable location;
        ActionRow(Context context) { super(context); }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (location != null) addLocationAction(info);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            if (action != ACTION_LOCATION || location == null) return super.performAccessibilityAction(action, args);
            location.run();
            return true;
        }
    }

    void showActs(String title, final List<Act> acts) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(14), dp(16), dp(6));

        TextView head = new TextView(this);
        head.setText(title);
        head.setTextSize(18);
        head.setTypeface(null, Typeface.BOLD);
        head.setTextColor(appStyle.ink);
        head.setPadding(dp(4), 0, dp(4), dp(10));
        if (Build.VERSION.SDK_INT >= 28) head.setAccessibilityHeading(true);
        wrap.addView(head);

        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(dp(6));
        wrap.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (isHostDead()) return;
        final AlertDialog d = new AlertDialog.Builder(this)
                .setView(wrap)
                .setNegativeButton("Đóng", null)
                .create();
        lv.setAdapter(new BaseAdapter() {
            public int getCount() { return acts.size(); }
            public Object getItem(int p) { return acts.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(int pos, View cv, ViewGroup parent) {
                ActionRow tv = cv instanceof ActionRow ? (ActionRow) cv : new ActionRow(FileActivity.this);
                final Act act = acts.get(pos);
                tv.location = act.location == null ? null : () -> {
                    d.dismiss();
                    act.location.run();
                };
                tv.setText(act.label);
                tv.setTextSize(15);
                tv.setTextColor(appStyle.ink);
                tv.setPadding(dp(14), dp(12), dp(14), dp(12));
                tv.setMinHeight(dp(48));
                tv.setGravity(Gravity.CENTER_VERTICAL);
                tv.setBackground(appStyle.cardDrawable(false));
                return tv;
            }
        });
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int w, long id) {
                d.dismiss();
                try {
                    acts.get(w).run.run();
                } catch (Exception e) {
                    FmLog.log(FileActivity.this, "Thao tác: " + acts.get(w).label, FmLog.stack(e), false);
                    say("Không thực hiện được: " + e.getMessage());
                }
            }
        });
        d.show();
        appStyle.styleDialog(d);
    }

    // =====================================================================
    //  CHỌN NHIỀU
    // =====================================================================

    private void toggleSelected(File f) {
        String p = f.getAbsolutePath();
        if (selected.contains(p)) {
            selected.remove(p);
            beep(TONE_UNSEL);
            say("Đã chọn " + selected.size() + " mục");
        } else {
            selected.add(p);
            rangeAnchor = p;
            beep(TONE_SEL);
            say("Đã chọn " + selected.size() + " mục");
        }
        updateBars();
        adapter.notifyDataSetChanged();
    }

    private void selectRange(File to) {
        int a = -1, b = -1;
        for (int i = 0; i < shown.size(); i++) {
            String p = shown.get(i).getAbsolutePath();
            if (p.equals(rangeAnchor)) a = i;
            if (p.equals(to.getAbsolutePath())) b = i;
        }
        if (a < 0 || b < 0) return;
        int n = 0;
        for (int i = Math.min(a, b); i <= Math.max(a, b); i++) {
            if (selected.add(shown.get(i).getAbsolutePath())) n++;
        }
        updateBars();
        adapter.notifyDataSetChanged();
        say("Đã chọn " + selected.size() + " mục");
    }

    private void exitSelect(boolean announce) {
        selectMode = false;
        selected.clear();
        rangeAnchor = null;
        updateBars();
        adapter.notifyDataSetChanged();
        if (announce) say("Đã thoát chế độ chọn nhiều");
    }

    private List<File> selectedFiles() {
        List<File> l = new ArrayList<>();
        for (String p : selected) {
            File f = new File(p);
            if (f.exists()) l.add(f);
        }
        return l;
    }

    private List<Act> selectionActs() {
        List<Act> a = new ArrayList<>();
        final int n = selected.size();
        // ----- Cần nhất -----
        if (n > 0) {
            final List<File> selFiles = selectedFiles();
            final List<File> selImages = new ArrayList<>();
            for (File sf : selFiles) {
                if (!sf.isDirectory() && Fm.CAT_IMAGE.equals(Fm.category(sf)) && !"svg".equals(Fm.ext(sf.getName()))) {
                    selImages.add(sf);
                }
            }
            if (musicReady()) {
                final ArrayList<String> selAudio = new ArrayList<>();
                for (File sf : selFiles) {
                    if (!sf.isDirectory() && Fm.CAT_AUDIO.equals(Fm.category(sf))) {
                        selAudio.add(sf.getAbsolutePath());
                    }
                }
                if (!selAudio.isEmpty()) {
                    a.add(new Act("Phát " + selAudio.size() + " tệp âm thanh bằng Meridian Music", new Runnable() {
                        public void run() { openPathsInMeridianMusic(selAudio, "Tệp đã chọn", false); exitSelect(false); }
                    }));
                    a.add(new Act("Thêm " + selAudio.size() + " tệp âm thanh vào hàng đợi Meridian Music", new Runnable() {
                        public void run() { openPathsInMeridianMusic(selAudio, "Tệp đã chọn", true); exitSelect(false); }
                    }));
                }
            }
            if (selImages.size() >= 2) {
                a.add(new Act("Phân tích & mô tả AI cho " + selImages.size() + " ảnh đã chọn", new Runnable() {
                    public void run() { batchAnalyzeImages(selImages); exitSelect(false); }
                }));
            }
            if (n >= 2) {
                a.add(new Act("Hỏi đáp AI trên " + n + " mục đã chọn", new Runnable() {
                    public void run() { askAboutFolderOrFiles(selFiles, n + " mục đã chọn"); exitSelect(false); }
                }));
            }
            a.add(new Act("Sao chép " + n + " mục", new Runnable() {
                public void run() { setClip(selFiles, false); exitSelect(false); }
            }));
            a.add(new Act("Cắt " + n + " mục", new Runnable() {
                public void run() { setClip(selFiles, true); exitSelect(false); }
            }));
            if (!clip.isEmpty()) {
                a.add(new Act((clipMove ? "Thêm " : "Thêm ") + n + (clipMove ? " mục vào khay cắt" : " mục vào khay sao chép"), new Runnable() {
                    public void run() { appendClip(selFiles, clipMove); exitSelect(false); }
                }));
            }
            a.add(new Act("Chia sẻ " + n + " mục", new Runnable() {
                public void run() { share(selFiles); }
            }));
            a.add(new Act("Xoá " + n + " mục", new Runnable() {
                public void run() { confirmDelete(selFiles); }
            }));
        }

        // ----- Thao tác khác -----
        List<Act> more = new ArrayList<>();
        more.add(new Act("Chọn tất cả", new Runnable() {
            public void run() {
                selectMode = true;
                for (File f : shown) selected.add(f.getAbsolutePath());
                updateBars();
                adapter.notifyDataSetChanged();
                say("Đã chọn " + selected.size() + " mục");
            }
        }));
        more.add(new Act("Đảo chọn", new Runnable() {
            public void run() {
                for (File f : shown) {
                    String p = f.getAbsolutePath();
                    if (!selected.remove(p)) selected.add(p);
                }
                updateBars();
                adapter.notifyDataSetChanged();
                say("Đã chọn " + selected.size() + " mục");
            }
        }));
        if (n > 0) {
            more.add(new Act("Bỏ chọn tất cả", new Runnable() {
                public void run() {
                    selected.clear();
                    updateBars();
                    adapter.notifyDataSetChanged();
                    say("Đã bỏ chọn tất cả");
                }
            }));
            a.add(new Act("Đổi tên hàng loạt (có xem trước)", new Runnable() {
                public void run() { batchRename(selectedFiles()); }
            }));
            a.add(new Act("Thêm " + n + " mục vào tệp ZIP có sẵn", new Runnable() {
                public void run() { pickZipAndAdd(selectedFiles()); }
            }));
            more.add(new Act("Nén " + n + " mục thành ZIP", new Runnable() {
                public void run() { zip(selectedFiles()); }
            }));
            more.add(new Act("Nén " + n + " mục thành ZIP có mật khẩu", new Runnable() {
                public void run() { zip(selectedFiles(), true); }
            }));
            boolean allApk = n >= 2;
            for (File x : selectedFiles()) if (!"apk".equals(Fm.ext(x.getName()))) allApk = false;
            if (allApk) {
                more.add(new Act("Cài " + n + " tệp APK cùng lúc, như một ứng dụng phân mảnh", new Runnable() {
                    public void run() { installSplit(selectedFiles()); }
                }));
            }
            more.add(new Act("Thuộc tính " + n + " mục, tổng dung lượng", new Runnable() {
                public void run() { selectionProperties(selectedFiles()); }
            }));
        }
        addGroup(a, "Thao tác khác", more);
        a.add(new Act("Thoát chọn nhiều", new Runnable() {
            public void run() { exitSelect(true); }
        }));
        return a;
    }

    // =====================================================================
    //  SAO CHÉP, CẮT, DÁN
    // =====================================================================

    private void setClip(List<File> files, boolean move) {
        clip.clear();
        clip.addAll(files);
        clipMove = move;
        updateBars();
        adapter.notifyDataSetChanged();
        String what = files.size() == 1 ? files.get(0).getName() : files.size() + " mục";
        say((move ? "Đã cắt " : "Đã sao chép ") + what + ". Mở thư mục đích rồi chọn "
                + (move ? "Di chuyển" : "Dán") + " vào đây");
    }

    private void paste(File dest) {
        if (clip.isEmpty()) {
            say("Bộ nhớ tạm trống");
            return;
        }
        FileOps.Job j = new FileOps.Job();
        j.type = clipMove ? FileOps.MOVE : FileOps.COPY;
        j.title = (clipMove ? "Di chuyển " : "Chép ") + clip.size() + " mục vào " + Fm.folderTitle(this, dest);
        j.sources.addAll(clip);
        j.dest = dest;
        if (startJob(j) && clipMove) {
            clip.clear();
            updateBars();
        }
    }

    private boolean startJob(FileOps.Job j) {
        if (!FileOps.start(this, j)) {
            say("Đang có việc khác chạy. Hãy chờ xong hoặc huỷ việc đó");
            return false;
        }
        lastProgressSay = System.currentTimeMillis();
        say("Bắt đầu " + j.title.substring(0, 1).toLowerCase() + j.title.substring(1));
        updateOpStatus(j);
        return true;
    }

    // ----- Theo dõi việc đang chạy -----

    @Override
    public void onProgress(FileOps.Job j) {
        updateOpStatus(j);
        if (j == null || j.conflictName != null) return;
        if (lastMilestoneJob != j) {
            lastMilestoneJob = j;
            lastSpokenMilestone = 0;
        }
        int pct = j.percent();
        int milestone = pct >= 100 ? 100 : (pct >= 75 ? 75 : (pct >= 50 ? 50 : (pct >= 25 ? 25 : 0)));
        if (milestone > lastSpokenMilestone) {
            lastSpokenMilestone = milestone;
            say(j.title + ", " + milestone + " phần trăm");
        }
    }

    private void updateOpStatus(FileOps.Job j) {
        if (j == null || j.finished) {
            statusTv.setVisibility(View.GONE);
            return;
        }
        statusTv.setVisibility(View.VISIBLE);
        statusTv.setText(j.status() + (j.current.length() > 0 ? "\nĐang xử lý: " + j.current : ""));
        statusTv.setContentDescription(j.status() + ". Chạm đúp để tạm dừng hoặc huỷ");
    }

    private void showOpMenu() {
        final FileOps.Job j = FileOps.current;
        if (j == null || j.finished) {
            say("Không có việc nào đang chạy");
            return;
        }
        List<Act> a = new ArrayList<>();
        String sp = j.speed();
        a.add(new Act(j.status() + (sp.length() > 0 ? ", " + sp : ""), new Runnable() {
            public void run() { say(j.status()); }
        }));
        a.add(new Act(j.paused ? "Tiếp tục" : "Tạm dừng", new Runnable() {
            public void run() {
                j.paused = !j.paused;
                say(j.paused ? "Đã tạm dừng" : "Đã tiếp tục");
                updateOpStatus(j);
            }
        }));
        a.add(new Act("Huỷ việc này", new Runnable() {
            public void run() {
                j.cancelled = true;
                j.answer(FileOps.CANCEL, false);
                say("Đang huỷ");
            }
        }));
        showActs(j.title, a);
    }

    @Override
    public void onConflict(final FileOps.Job j) {
        if (j.conflictName == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView msg = new TextView(this);
        msg.setTextSize(16);
        msg.setText("Thư mục đích đã có " + (j.conflictIsDir ? "thư mục " : "tệp ") + j.conflictName + ". Bạn muốn làm gì?");
        box.addView(msg);
        final CheckBox all = new CheckBox(this);
        if (j.conflictTypeMismatch) msg.append(" Không thể thay thế tệp bằng thư mục hoặc ngược lại.");
        all.setText("Áp dụng cho các mục trùng tên tương tự");
        box.addView(all);
        final AlertDialog[] d = new AlertDialog[1];
        String[][] opts = {
                {j.conflictIsDir ? "Gộp vào thư mục có sẵn" : "Thay thế tệp ở đích", String.valueOf(FileOps.REPLACE)},
                {"Bỏ qua mục này", String.valueOf(FileOps.SKIP)},
                {"Giữ cả hai, đặt tên mới", String.valueOf(FileOps.KEEP_BOTH)},
                {"Huỷ toàn bộ", String.valueOf(FileOps.CANCEL)}};
        for (final String[] o : opts) {
            if (j.conflictTypeMismatch && o[1].equals(String.valueOf(FileOps.REPLACE))) continue;
            box.addView(button(o[0], new View.OnClickListener() {
                public void onClick(View v) {
                    j.answer(Integer.parseInt(o[1]), all.isChecked());
                    if (d[0] != null) d[0].dismiss();
                }
            }));
        }
        d[0] = new AlertDialog.Builder(this).setTitle("Trùng tên").setView(box).setCancelable(false).create();
        d[0].show();
    }

    @Override
    public void onDone(final FileOps.Job j) {
        updateOpStatus(null);
        if (!j.undoTargets.isEmpty()) {
            if (pendingMoveUndo == j) finishMoveUndo(j);
            return;
        }
        if (!j.ok && j.type == FileOps.UNZIP && !j.errors.isEmpty() && j.errors.get(0).startsWith("Sai mật khẩu")) {
            FmZip.discardEmptyDestination(j);
            beep(TONE_ERR);
            say("Sai mật khẩu");
            askPassword("Sai mật khẩu. Nhập lại mật khẩu của " + j.sources.get(0).getName(), false, new Input() {
                public void done(String pw) { unzip(j.sources.get(0), pw); }
            });
            return;
        }
        if (!j.ok && j.type == FileOps.EXTRACT && !j.errors.isEmpty()
                && (j.errors.get(0).startsWith("Sai mật khẩu") || j.errors.get(0).startsWith("Cần mật khẩu"))) {
            FmZip.discardEmptyDestination(j);
            beep(TONE_ERR);
            final File src = j.sources.get(0);
            askPassword((j.errors.get(0).startsWith("Sai") ? "Sai mật khẩu. " : "") + "Mật khẩu của " + src.getName(), false, new Input() {
                public void done(String pw) { extractArchive(src, pw); }
            });
            return;
        }
        beep(j.ok ? TONE_DONE : TONE_ERR);
        String msg;
        if (j.cancelled) msg = j.title + ": đã huỷ";
        else if (j.ok) msg = j.message + (j.skipped > 0 ? ", bỏ qua " + j.skipped + " mục" : "");
        else msg = "Không thành công. " + (j.errors.isEmpty() ? "" : j.errors.get(0));
        say(msg);
        if (!j.ok && !j.cancelled && !j.errors.isEmpty() && !isHostDead()) {
            new AlertDialog.Builder(this).setTitle(j.title).setMessage(msg + "\nĐã ghi vào Nhật ký sự cố.")
                    .setPositiveButton("Đóng", null).show();
        }
        rememberUndo(j);
        if (j.shareAfter && j.ok) share(list(j.dest));
        if (j.type == FileOps.TRASH || j.type == FileOps.DELETE || j.type == FileOps.BATCH_RENAME || j.type == FileOps.UPDATE_ZIP) exitSelect(false);
        reload(true);
    }

    // =====================================================================
    //  ĐỔI TÊN, XOÁ, TẠO MỚI, BẢN SAO
    // =====================================================================

    interface Input {
        void done(String text);
    }

    private void askText(final String title, String hint, String initial, boolean selectBase, final Input cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), dp(8), dp(12), 0);
        final EditText ed = new EditText(this);
        ed.setSingleLine(true);
        ed.setHint(hint);
        ed.setText(initial);
        if (initial.length() > 0) {
            int dot = initial.lastIndexOf('.');
            ed.setSelection(0, selectBase && dot > 0 ? dot : initial.length());
        }
        Button voiceBtn = button("Nói", new View.OnClickListener() {
            public void onClick(View v) {
                if (!ReaderAccess.allow(host)) return;
                voiceTargetEd = ed;
                if (!PluginHostBridge.startVoiceInput(host, REQ_VOICE_INPUT, title)) {
                    say("Máy chưa có bộ nhập liệu giọng nói");
                }
            }
        });
        row.addView(ed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f));
        row.addView(voiceBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        new AlertDialog.Builder(this).setTitle(title).setView(row)
                .setPositiveButton("Đồng ý", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { cb.done(ed.getText().toString().trim()); }
                })
                .setNegativeButton("Huỷ", null).show();
        ed.requestFocus();
    }

    private void rename(final File f) {
        askText("Đổi tên " + f.getName(), "Tên mới", f.getName(), !f.isDirectory(), new Input() {
            public void done(String n) {
                if (!Fm.validName(n)) {
                    say("Tên không hợp lệ");
                    return;
                }
                if (n.equals(f.getName())) return;
                File to = new File(f.getParentFile(), n);
                if (to.exists() && !n.equalsIgnoreCase(f.getName())) {
                    say("Đã có mục tên " + n);
                    return;
                }
                if (!f.renameTo(to)) {
                    say("Không đổi tên được");
                    return;
                }
                Undo u = new Undo();
                u.type = Undo.RENAME;
                u.label = "đổi tên " + n + " về " + f.getName();
                u.pairs.add(new String[]{f.getAbsolutePath(), to.getAbsolutePath()});
                pushUndo(u);
                lastFocusName = n;
                reload(true);
                say("Đã đổi tên thành " + n);
            }
        });
    }

    private boolean hasZipTargetInCurrentDir(File exclude) {
        return !zipTargets(list(exclude)).isEmpty();
    }

    private List<File> zipTargets(List<File> sources) {
        List<File> zips = new ArrayList<>();
        if (shown == null || cur == null || resultsMode) return zips;
        for (File x : shown) {
            if (!x.isFile() || !cur.equals(x.getParentFile()) || !"zip".equals(Fm.ext(x.getName()))) continue;
            boolean self = false;
            for (File s : sources) {
                if (Fm.inside(x, s)) { self = true; break; }
            }
            if (!self) zips.add(x);
        }
        return zips;
    }

    private void pickZipAndAdd(final List<File> sources) {
        if (sources == null || sources.isEmpty()) return;
        final List<File> zips = zipTargets(sources);
        if (zips.isEmpty()) {
            say("Thư mục hiện tại chưa có tệp ZIP nào. Hãy sao chép mục này rồi mở thư mục chứa tệp ZIP và chọn Thêm vào ZIP này");
            return;
        }
        String[] labels = new String[zips.size()];
        for (int i = 0; i < zips.size(); i++) {
            labels[i] = zips.get(i).getName() + " (" + Fm.size(zips.get(i).length()) + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Chọn tệp ZIP để thêm " + sources.size() + " mục")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        confirmAddToZip(sources, zips.get(which), "");
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void confirmAddToZip(final List<File> sources, final File zipFile, final String zipFolder) {
        if (sources == null || sources.isEmpty() || zipFile == null) return;
        for (File source : sources) {
            if (Fm.inside(zipFile, source)) {
                say("Không thể thêm ZIP đích hoặc thư mục chứa nó");
                return;
            }
        }
        String destLabel = zipFolder == null || zipFolder.isEmpty()
                ? zipFile.getName()
                : (zipFile.getName() + "/" + zipFolder);
        new AlertDialog.Builder(this)
                .setTitle("Thêm vào tệp ZIP")
                .setMessage("Thêm " + sources.size() + " mục vào " + destLabel + "?\nMục trùng tên trong ZIP sẽ tự động đổi tên. Tệp gốc được giữ nguyên; chỉ hỗ trợ ZIP không có mật khẩu.")
                .setPositiveButton("Thêm vào ZIP", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        FileOps.Job j = new FileOps.Job();
                        j.type = FileOps.UPDATE_ZIP;
                        j.title = "Thêm " + sources.size() + " mục vào " + zipFile.getName();
                        j.sources.addAll(sources);
                        j.dest = zipFile;
                        j.zipFolder = zipFolder == null ? "" : zipFolder;
                        startJob(j);
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void batchRename(final List<File> files) {
        if (files == null || files.isEmpty()) return;
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(8));
        final EditText find = new EditText(this);
        final EditText rep = new EditText(this);
        final EditText prefix = new EditText(this);
        final EditText suffix = new EditText(this);
        final android.widget.CheckBox number = new android.widget.CheckBox(this);
        find.setHint("Tìm chữ trong tên (tùy chọn)");
        rep.setHint("Thay bằng chữ này (để trống là xoá)");
        prefix.setHint("Tiền tố thêm vào đầu tên (tùy chọn)");
        suffix.setHint("Hậu tố thêm vào cuối tên (tùy chọn)");
        number.setText("Đánh số thứ tự ở đầu tên (01, 02...)");
        find.setSingleLine(true);
        rep.setSingleLine(true);
        prefix.setSingleLine(true);
        suffix.setSingleLine(true);
        box.addView(find);
        box.addView(rep);
        box.addView(prefix);
        box.addView(suffix);
        box.addView(number);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Đổi tên hàng loạt " + files.size() + " mục")
                .setMessage("Phần đuôi tệp luôn được giữ nguyên. Bấm Xem trước để kiểm tra danh sách tên mới.")
                .setView(sv)
                .setPositiveButton("Xem trước", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String a = find.getText().toString();
                        String b = rep.getText().toString();
                        String pre = prefix.getText().toString();
                        String suf = suffix.getText().toString();
                        boolean num = number.isChecked();
                        if (a.isEmpty() && pre.isEmpty() && suf.isEmpty() && !num) {
                            say("Chưa nhập quy tắc đổi tên nào");
                            return;
                        }
                        List<FmReview.Rename> plan = FmReview.planRenames(files, a, b, pre, suf, num);
                        previewRenames(plan);
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void previewRenames(final List<FmReview.Rename> plan) {
        if (plan.isEmpty()) {
            say("Không có mục nào thay đổi tên theo quy tắc vừa nhập");
            return;
        }
        final List<FmReview.Rename> ready = new ArrayList<>();
        int blocked = 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < plan.size(); i++) {
            FmReview.Rename r = plan.get(i);
            if (r.issue == null) ready.add(r);
            else blocked++;
            sb.append(i + 1).append(". ").append(r.from.getName())
                    .append(" → ").append(r.to.getName());
            if (r.issue != null) sb.append(" [Cảnh báo: ").append(r.issue).append("]");
            sb.append("\n");
        }
        String header = ready.size() + " mục có thể đổi tên"
                + (blocked > 0 ? (", " + blocked + " mục có cảnh báo sẽ bỏ qua") : "") + ".\n\n";
        AlertDialog.Builder dlg = new AlertDialog.Builder(this)
                .setTitle("Xem trước đổi tên hàng loạt")
                .setMessage(header + sb.toString().trim())
                .setNegativeButton("Huỷ", null);
        if (!ready.isEmpty()) {
            dlg.setPositiveButton("Đổi tên " + ready.size() + " mục", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    FileOps.Job j = new FileOps.Job();
                    j.type = FileOps.BATCH_RENAME;
                    j.title = "Đổi tên hàng loạt " + ready.size() + " mục";
                    j.renames.addAll(ready);
                    startJob(j);
                }
            });
        }
        dlg.show();
    }

    private void trash(List<File> files) {
        if (files.isEmpty()) return;
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.TRASH;
        j.title = "Xoá " + (files.size() == 1 ? files.get(0).getName() : files.size() + " mục");
        j.sources.addAll(files);
        startJob(j);
    }

    /** Hỏi trước khi xoá: chuyển vào thùng rác (khôi phục được), xoá vĩnh viễn, hoặc huỷ. */
    private void confirmDelete(final List<File> files) {
        if (files.isEmpty()) return;
        String what = files.size() == 1 ? files.get(0).getName() : files.size() + " mục";
        new AlertDialog.Builder(this).setTitle("Xoá " + what + "?")
                .setPositiveButton("Chuyển vào thùng rác", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { trash(files); }
                })
                .setNeutralButton("Xoá vĩnh viễn", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { deleteForeverNow(files); }
                })
                .setNegativeButton("Huỷ", null).show();
    }

    private void deleteForeverNow(List<File> files) {
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.DELETE;
        j.title = "Xoá vĩnh viễn " + (files.size() == 1 ? files.get(0).getName() : files.size() + " mục");
        j.sources.addAll(files);
        startJob(j);
    }

    private void deleteForever(final List<File> files) {
        if (files.isEmpty()) return;
        String what = files.size() == 1 ? files.get(0).getName() : files.size() + " mục";
        new AlertDialog.Builder(this).setTitle("Xoá vĩnh viễn " + what + "?")
                .setMessage("Không đưa vào thùng rác và không khôi phục được.")
                .setPositiveButton("Xoá vĩnh viễn", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        FileOps.Job j = new FileOps.Job();
                        j.type = FileOps.DELETE;
                        j.title = "Xoá vĩnh viễn " + (files.size() == 1 ? files.get(0).getName() : files.size() + " mục");
                        j.sources.addAll(files);
                        startJob(j);
                    }
                })
                .setNegativeButton("Huỷ", null).show();
    }

    private void newItem(final boolean folder) {
        askText(folder ? "Thư mục mới" : "Tệp văn bản mới", folder ? "Tên thư mục" : "Tên tệp, ví dụ ghi chú.txt",
                folder ? "Thư mục mới" : "Văn bản mới.txt", true, new Input() {
                    public void done(String n) {
                        if (!Fm.validName(n)) {
                            say("Tên không hợp lệ");
                            return;
                        }
                        File f = new File(cur, n);
                        if (f.exists()) {
                            say("Đã có mục tên " + n);
                            return;
                        }
                        boolean ok;
                        try {
                            ok = folder ? f.mkdir() : f.createNewFile();
                        } catch (Exception e) {
                            ok = false;
                        }
                        if (!ok) {
                            say("Không tạo được " + n);
                            return;
                        }
                        Undo u = new Undo();
                        u.type = Undo.CREATED;
                        u.label = "tạo " + n;
                        u.items.add(f.getAbsolutePath());
                        pushUndo(u);
                        lastFocusName = n;
                        reload(true);
                        say("Đã tạo " + n);
                    }
                });
    }

    private void duplicate(File f) {
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.COPY;
        j.title = "Tạo bản sao " + f.getName();
        j.sources.add(f);
        j.dest = f.getParentFile();
        startJob(j);
    }

    // =====================================================================
    //  NÉN, GIẢI NÉN, CHIA SẺ
    // =====================================================================

    private void zip(final List<File> files) {
        zip(files, false);
    }

    private void zip(final List<File> files, final boolean withPassword) {
        if (files.isEmpty()) return;
        String base = files.size() == 1 ? files.get(0).getName().replaceAll("\\.[^.]+$", "") : Fm.folderTitle(this, cur);
        askText("Tên tệp ZIP", "Tên tệp nén", base + ".zip", true, new Input() {
            public void done(String n) {
                if (!n.toLowerCase().endsWith(".zip")) n += ".zip";
                if (!Fm.validName(n)) {
                    say("Tên không hợp lệ");
                    return;
                }
                final File parent = files.get(0).getParentFile();
                final String name = n;
                if (!withPassword) {
                    FileOps.Job j = new FileOps.Job();
                    j.type = FileOps.ZIP;
                    j.title = "Nén thành " + name;
                    j.sources.addAll(files);
                    j.dest = Fm.unique(parent, name);
                    if (startJob(j)) exitSelect(false);
                    return;
                }
                askPassword("Đặt mật khẩu cho " + name, true, new Input() {
                    public void done(String pw) {
                        FileOps.Job j = new FileOps.Job();
                        j.type = FileOps.ZIP;
                        j.title = "Nén có mật khẩu thành " + name;
                        j.sources.addAll(files);
                        j.dest = Fm.unique(parent, name);
                        j.password = pw;
                        if (startJob(j)) exitSelect(false);
                    }
                });
            }
        });
    }

    private void unzip(final File zip) {
        if (FmZip.hasAes(zip)) {
            say("Tệp nén này dùng mã hoá AES, bản này chưa giải nén được. Hãy mở bằng ứng dụng khác như ZArchiver");
            return;
        }
        if (FmZip.isEncrypted(zip)) {
            askPassword("Mật khẩu của " + zip.getName(), false, new Input() {
                public void done(String pw) { unzip(zip, pw); }
            });
            return;
        }
        unzip(zip, null);
    }

    private void unzip(File zip, String password) {
        String base = zip.getName().replaceAll("(?i)\\.zip$", "");
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.UNZIP;
        j.title = "Giải nén " + zip.getName();
        j.sources.add(zip);
        j.dest = Fm.unique(zip.getParentFile(), base);
        j.password = password;
        startJob(j);
    }

    /** Hỏi mật khẩu. confirm: hỏi 2 lần cho chắc (khi đặt mật khẩu mới). */
    private void askPassword(String title, final boolean confirm, final Input cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText a = new EditText(this), b = new EditText(this);
        a.setHint("Mật khẩu");
        b.setHint("Nhập lại mật khẩu");
        final CheckBox show = new CheckBox(this);
        show.setText("Hiện mật khẩu khi gõ");
        for (EditText e : new EditText[]{a, b}) {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        show.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean on) {
                int t = InputType.TYPE_CLASS_TEXT | (on ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        : InputType.TYPE_TEXT_VARIATION_PASSWORD);
                a.setInputType(t);
                b.setInputType(t);
            }
        });
        box.addView(a);
        if (confirm) box.addView(b);
        box.addView(show);
        new AlertDialog.Builder(this).setTitle(title).setView(box)
                .setPositiveButton("Đồng ý", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String pw = a.getText().toString();
                        if (pw.length() == 0) {
                            say("Chưa nhập mật khẩu");
                            return;
                        }
                        if (confirm && !pw.equals(b.getText().toString())) {
                            say("Hai lần nhập mật khẩu không giống nhau");
                            return;
                        }
                        cb.done(pw);
                    }
                })
                .setNegativeButton("Huỷ", null).show();
        a.requestFocus();
    }

    private void share(List<File> files) {
        final List<File> plain = new ArrayList<>();
        boolean hasDir = false;
        for (File f : files) {
            if (f.isDirectory()) hasDir = true;
            else plain.add(f);
        }
        if (hasDir) {
            // Thư mục: nén vào bộ nhớ tạm rồi chia sẻ tệp ZIP
            File cache = new File(new File(getCacheDir(), "chia_se"), java.util.UUID.randomUUID().toString());
            if (!cache.mkdirs()) {
                FmLog.log(this, "share", "Could not create temporary archive directory", false);
                say("Không tạo được tệp nén để chia sẻ");
                return;
            }
            String name = (files.size() == 1 ? files.get(0).getName() : Fm.folderTitle(this, cur)) + ".zip";
            FileOps.Job j = new FileOps.Job();
            j.type = FileOps.ZIP;
            j.title = "Nén để chia sẻ " + name;
            j.sources.addAll(files);
            j.dest = new File(cache, name);
            j.shareAfter = true;
            startJob(j);
            return;
        }
        if (plain.isEmpty()) return;
        try {
            rememberExternalFocus();
            host.startActivity(FmUri.shareChooser(host, plain, "Chia sẻ"));
        } catch (Exception e) {
            resumeFocusPath = null;
            FmLog.log(this, "share", FmLog.stack(e), false);
            say("Không chia sẻ được");
        }
    }

    // =====================================================================
    //  THUỘC TÍNH
    // =====================================================================

    private void properties(final File f) {
        final AlertDialog d = new AlertDialog.Builder(this).setTitle("Thuộc tính " + f.getName())
                .setMessage("Đang tính, vui lòng chờ")
                .setPositiveButton("Đóng", null)
                .setNeutralButton("Tính mã băm", null)
                .show();
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(f.isFile() ? View.VISIBLE : View.GONE);
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { hashDialog(f); }
        });
        background(new Runnable() {
            public void run() {
                final String t = FmInfo.properties(FileActivity.this, f);
                h.post(new Runnable() {
                    public void run() {
                        if (d.isShowing()) {
                            d.setMessage(t);
                            say(t.replace('\n', '.'));
                        }
                    }
                });
            }
        });
    }

    private void hashDialog(final File f) {
        say("Đang tính mã băm " + f.getName());
        background(new Runnable() {
            public void run() {
                String t;
                try {
                    t = "MD5: " + FmInfo.hash(f, "MD5") + "\nSHA-256: " + FmInfo.hash(f, "SHA-256");
                } catch (Exception e) {
                    t = "Không tính được: " + e.getMessage();
                }
                final String text = t;
                h.post(new Runnable() {
                    public void run() {
                        new AlertDialog.Builder(FileActivity.this).setTitle("Mã băm " + f.getName()).setMessage(text)
                                .setPositiveButton("Sao chép", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d, int w) { copyText(text, "Đã sao chép mã băm"); }
                                })
                                .setNegativeButton("Đóng", null).show();
                    }
                });
            }
        });
    }

    private void selectionProperties(final List<File> files) {
        say("Đang tính dung lượng " + files.size() + " mục");
        background(new Runnable() {
            public void run() {
                long[] c = new long[2];
                long total = 0;
                for (File f : files) {
                    if (f.isDirectory()) {
                        c[1]++;
                        total += Fm.folderSize(f, c, 0);
                    } else {
                        c[0]++;
                        total += f.length();
                    }
                }
                final String t = files.size() + " mục đã chọn, tổng " + Fm.size(total) + ", gồm " + c[0] + " tệp và " + c[1] + " thư mục";
                h.post(new Runnable() {
                    public void run() {
                        new AlertDialog.Builder(FileActivity.this).setTitle("Thuộc tính").setMessage(t)
                                .setPositiveButton("Đóng", null).show();
                        say(t);
                    }
                });
            }
        });
    }

    private void background(Runnable r) {
        new Thread(r, "FileManagerBg").start();
    }

    // =====================================================================
    //  TÌM KIẾM
    // =====================================================================

    private void toggleSearch(boolean on) {
        if (on) {
            searchRow.setVisibility(View.VISIBLE);
            searchEd.setHint(resultsMode ? "Lọc trong kết quả..." : "Tìm trong thư mục này...");
            searchEd.requestFocus();
            say(resultsMode ? "Gõ tên để lọc kết quả. Nhấn Tìm để tìm trong cả máy."
                    : "Gõ tên để lọc thư mục này. Nhấn Tìm trên bàn phím hoặc nút Tìm toàn máy để tìm trong cả máy");
            return;
        }
        if (resultsMode && searchRow.getVisibility() == View.VISIBLE) {
            cancelSearchWork();
            pauseLazyQuery();
            searchRow.setVisibility(View.GONE);
            searchEd.setText("");
            refreshOrderOrFilter();
            resumeLazyQuery();
            return;
        }
        if (resultsMode && returnToPreviousPage()) return;
        boolean wasResults = resultsMode;
        invalidatePageWork();
        closeLazyQuery();
        searchRow.setVisibility(View.GONE);
        searchEd.setText("");
        resultsMode = false;
        if (wasResults) open(cur, false, null, true);
        else {
            applyFilter();
            updateHeader();
            say("Đã đóng tìm kiếm");
        }
    }

    private volatile int searchGen;
    private boolean pendingGlobal;

    private int beginSearchWork() {
        cancelSearchWork();
        pauseLazyQuery();
        return searchGen;
    }

    /** Tìm toàn máy qua chỉ mục của Android (nhanh), không phân biệt dấu tiếng Việt. */
    private void globalSearch(final String q, final boolean deep) {
        if (q.length() == 0) {
            say("Hãy gõ tên cần tìm");
            return;
        }
        final int gen = beginSearchWork();
        pendingGlobal = true;
        final boolean dot = prefs.getBoolean("show_dot", false);
        final File scope = deep ? cur : Fm.internalRoot();
        say(deep ? "Đang tìm kỹ trong " + Fm.folderTitle(this, cur) : "Đang tìm " + q + " trong cả máy");
        background(new Runnable() {
            public void run() {
                final List<File> found = new ArrayList<>();
                String fq = Fm.fold(q);
                if (deep) deepSearch(scope, fq, found, dot, 0, gen);
                else {
                    Cursor c = null;
                    try {
                        c = getContentResolver().query(MediaStore.Files.getContentUri("external"),
                                new String[]{MediaStore.MediaColumns.DATA}, null, null,
                                MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
                        while (gen == searchGen && found.size() < 1000 && c != null && c.moveToNext()) {
                            String p = c.getString(0);
                            if (p == null) continue;
                            if ((!dot && p.contains("/.")) || p.contains("/Android/data/") || p.contains("/Android/obb/")) continue;
                            String n = p.substring(p.lastIndexOf('/') + 1);
                            if (Fm.fold(n).contains(fq)) {
                                File f = new File(p);
                                if (f.exists() && !skipSearchPath(f)) found.add(f);
                            }
                        }
                    } catch (Exception ignored) {
                    } finally {
                        if (c != null) c.close();
                    }
                }
                h.post(new Runnable() {
                    public void run() {
                        if (gen != searchGen || !pendingGlobal || isHostDead()) return;
                        pendingGlobal = false;
                        showResults("Kết quả tìm " + q + ", " + found.size() + " mục" + (found.size() >= 1000 ? ", chỉ hiện 1000 mục đầu" : ""), found, q);
                    }
                });
            }
        });
    }

    private void deepSearch(File dir, String fq, List<File> out, boolean dot, int depth, int gen) {
        if (depth > 40 || out.size() >= 1000 || gen != searchGen || skipSearchPath(dir)) return;
        File[] l = dir.listFiles();
        if (l == null) return;
        for (File f : l) {
            if (gen != searchGen || out.size() >= 1000) return;
            if ((!dot && f.getName().startsWith(".")) || skipSearchPath(f)) continue;
            if (Fm.fold(f.getName()).contains(fq)) out.add(f);
            if (f.isDirectory()) deepSearch(f, fq, out, dot, depth + 1, gen);
        }
    }

    private void showResults(String title, List<File> found, final String q) {
        showResultsWithNotes(title, found, q, Collections.emptyMap());
    }

    private void showResultsWithNotes(String title, List<File> found, final String q, Map<String, String> notes) {
        beginResults();
        resultNotes.clear();
        resultNotes.putAll(notes);
        resultsMode = true;
        resultSummary = title;
        all.clear();
        all.addAll(found);
        countCache.clear();
        applyFilter();
        updateHeader();
        if (found.isEmpty() && q == null) {
            say(title);
            return;
        }
        if (found.isEmpty()) {
            final int request = searchGen;
            showActs("Không tìm thấy " + q, list(
                    new Act("Tìm kỹ trong " + Fm.folderTitle(this, cur) + " (chậm hơn, tìm cả tệp mới tạo)", new Runnable() {
                        public void run() { if (request == searchGen && !isHostDead()) globalSearch(q, true); }
                    }),
                    new Act("Đóng", new Runnable() {
                        public void run() { }
                    })));
            return;
        }
        focusAfterLoad(title + ". ");
    }

    // =====================================================================
    //  MENU TÙY CHỌN
    // =====================================================================

    /**
     * Menu Tùy chọn: việc hay dùng nhất ở trên cùng, các việc khác gom thành nhóm.
     */
    private void showMenu() {
        List<Act> a = new ArrayList<>();

        // ----- Tầng 1: Ngữ cảnh tức thì (chỉ hiện khi có) -----
        if (!hasAccess()) {
            a.add(new Act("Cấp quyền truy cập tệp", new Runnable() { public void run() { requestAccess(); } }));
        }
        if (pendingExportText != null && !resultsMode) {
            a.add(new Act("Lưu tài liệu từ Trình soạn thảo vào thư mục này", new Runnable() {
                public void run() { commitEditorExport(); }
            }));
        }
        final FileOps.Job j = FileOps.current;
        if (j != null && !j.finished) {
            a.add(new Act("Việc đang chạy: " + j.status(), new Runnable() { public void run() { showOpMenu(); } }));
        }
        if (!clip.isEmpty() && !resultsMode) {
            a.add(new Act((clipMove ? "Di chuyển " : "Dán ") + clip.size() + " mục vào đây", new Runnable() {
                public void run() { paste(cur); }
            }));
        }
        if (!undo.isEmpty()) {
            a.add(new Act("Hoàn tác: " + undo.get(undo.size() - 1).label, new Runnable() {
                public void run() { doUndo(); }
            }));
        }

        // ----- Tầng 2: 4 lối tắt chính -----
        if (!resultsMode) {
            List<Act> newG = new ArrayList<>();
            newG.add(new Act("Thư mục mới", new Runnable() { public void run() { newItem(true); } }));
            newG.add(new Act("Tệp văn bản mới", new Runnable() { public void run() { newItem(false); } }));
            newG.add(new Act("Lưu bảng nhớ tạm thành tệp văn bản", new Runnable() { public void run() { saveClipboardToFile(); } }));
            newG.add(new Act("Ghép lịch sử bảng nhớ tạm thành tệp văn bản", new Runnable() { public void run() { mergeClipboardHistoryToFile(); } }));
            addGroup(a, "Tạo mới", newG);
        }
        a.add(new Act(selectMode ? "Thao tác với các mục đã chọn" : "Chọn nhiều", new Runnable() {
            public void run() {
                if (selectMode) showActs("Các mục đã chọn", selectionActs());
                else {
                    selectMode = true;
                    updateBars();
                    adapter.notifyDataSetChanged();
                    say("Chọn nhiều, đã chọn 0 mục");
                }
            }
        }));

        // ----- Tầng 3: 3 nhóm chức năng gọn -----
        List<Act> goFindG = new ArrayList<>();
        goFindG.add(new Act("Ổ lưu trữ", new Runnable() { public void run() { volumes(); } }));
        goFindG.add(new Act("Thẻ, " + tabs.size() + " thẻ, đang ở thẻ " + (tabIdx + 1), new Runnable() { public void run() { tabsMenu(); } }));
        if (!shown.isEmpty()) {
            goFindG.add(new Act("Nhảy nhanh trong danh sách", new Runnable() { public void run() { jumpMenu(); } }));
        }
        goFindG.add(new Act("Đi tới đường dẫn", new Runnable() { public void run() { goToPath(); } }));
        goFindG.add(new Act("Tìm nâng cao: theo loại, dung lượng, ngày", new Runnable() { public void run() { advancedSearch(); } }));
        final boolean stopping = contentRunning;
        final int menuGen = searchGen;
        goFindG.add(new Act(stopping ? "Dừng tìm chữ bên trong tệp" : "Tìm chữ bên trong tệp", () -> {
            if (menuGen != searchGen) return;
            if (stopping) stopContentSearch();
            else contentSearchAsk();
        }));
        addGroup(a, "Đi tới và Tìm kiếm", goFindG);

        a.add(new Act("Sắp xếp: " + sortLabel(currentOrder()), new Runnable() { public void run() { chooseSort(); } }));
        a.add(new Act("Lọc theo loại: " + catName(currentFilter()), new Runnable() { public void run() { chooseFilter(); } }));
        if (!resultsMode) {
            a.add(new Act("Thuộc tính thư mục này", new Runnable() { public void run() { properties(cur); } }));
        }

        a.add(new Act("Thoát Quản lý tệp", new Runnable() { public void run() { finish(); } }));
        showActs("Tùy chọn", a);
    }

    static final String[] READ_NAMES = {"tên, loại, dung lượng, ngày sửa", "tên, loại, dung lượng", "tên và loại", "chỉ đọc tên"};
    static final String[] CAT_KEYS = {"all", "folder", "image", "audio", "video", "media", "document", "archive"};
    static final String[] CAT_NAMES = {"Tất cả", "Chỉ thư mục", "Ảnh", "Âm thanh", "Video", "Âm thanh và video",
            "Tài liệu và văn bản", "Tệp nén và ứng dụng"};

    private String catName(String k) {
        for (int i = 0; i < CAT_KEYS.length; i++) if (CAT_KEYS[i].equals(k)) return CAT_NAMES[i];
        return "Tất cả";
    }

    private void chooseSort() {
        List<Act> a = new ArrayList<>();
        final int curMode = currentOrder();
        for (int i = resultsMode ? -1 : 0; i < SORT_NAMES.length; i++) {
            final int m = i;
            a.add(new Act(sortLabel(i) + (i == curMode ? ", đang dùng" : ""), new Runnable() {
                public void run() {
                    if (resultsMode) resultOrder = m;
                    else if (m >= 0) prefs.edit().putInt("sort_mode", m).apply();
                    rebuildFilterChips();
                    refreshOrderOrFilter();
                    if (currentTab == TAB_SETTINGS) renderSettingsTab();
                    say("Sắp xếp theo " + sortLabel(m));
                }
            }));
        }
        showActs("Sắp xếp", a);
    }

    private void chooseFilter() {
        List<Act> a = new ArrayList<>();
        final String c = currentFilter();
        for (int i = 0; i < CAT_KEYS.length; i++) {
            final String k = CAT_KEYS[i];
            a.add(new Act(CAT_NAMES[i] + (k.equals(c) ? ", đang dùng" : ""), new Runnable() {
                public void run() {
                    if (resultsMode) resultFilter = k;
                    else prefs.edit().putString("filter_cat", k).apply();
                    refreshOrderOrFilter();
                    say("Lọc: " + catName(k) + ", " + shown.size() + " mục");
                }
            }));
        }
        showActs("Lọc theo loại", a);
    }

    private void chooseReadMode() {
        List<Act> a = new ArrayList<>();
        final int c = prefs.getInt("read_mode", 0);
        for (int i = 0; i < READ_NAMES.length; i++) {
            final int m = i;
            a.add(new Act(READ_NAMES[i] + (i == c ? ", đang dùng" : ""), new Runnable() {
                public void run() {
                    prefs.edit().putInt("read_mode", m).apply();
                    adapter.notifyDataSetChanged();
                    say("Mỗi dòng đọc: " + READ_NAMES[m]);
                }
            }));
        }
        showActs("Cách đọc mỗi dòng", a);
    }

    // ----- Truy cập nhanh, ổ lưu trữ, đi tới đường dẫn -----

    private List<String> pins() {
        List<String> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("pins", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return l;
    }

    private void exportPinnedForLauncher() {
        try {
            File out = new File(getFilesDir(), "fm_pinned_export.json");
            FmViewers.writeTextAtomic(out, new JSONArray(pins()).toString());
        } catch (Exception ignored) {
        }
    }

    private void setPinned(String path, boolean on) {
        List<String> l = pins();
        l.remove(path);
        if (on) l.add(path);
        prefs.edit().putString("pins", new JSONArray(l).toString()).apply();
        exportPinnedForLauncher();
        updateShortcuts();
        say(on ? "Đã ghim " + new File(path).getName() + " vào Truy cập nhanh" : "Đã bỏ ghim " + new File(path).getName());
    }

    private void quickAccess() {
        List<Act> a = new ArrayList<>();
        List<File> arrivals = FmAnalyzer.recentArrivals(15L * 60000L, 5);
        long nowMs = System.currentTimeMillis();
        for (final File rf : arrivals) {
            long mins = Math.max(1, (nowMs - rf.lastModified()) / 60000L);
            a.add(recentAction("Vừa xuất hiện (" + mins + " phút trước): " + rf.getName(), rf));
        }
        final List<String> pinned = pins();
        for (final String p : pinned) {
            final File f = new File(p);
            a.add(new Act("Đã ghim: " + Fm.folderTitle(this, f) + (f.isDirectory() ? "" : ", không còn tồn tại"), new Runnable() {
                public void run() {
                    if (f.isDirectory()) open(f, true, null, true);
                    else say("Thư mục không còn tồn tại");
                }
            }));
        }
        try {
            final JSONObject o = new JSONObject(prefs.getString("freq", "{}"));
            List<String> keys = new ArrayList<>();
            Iterator<String> it = o.keys();
            while (it.hasNext()) keys.add(it.next());
            Collections.sort(keys, new Comparator<String>() {
                public int compare(String x, String y) { return o.optInt(y) - o.optInt(x); }
            });
            int n = 0;
            for (final String k : keys) {
                File f = new File(k);
                if (pinned.contains(k) || !f.isDirectory() || Fm.isVolumeRoot(this, f)) continue;
                final File ff = f;
                a.add(new Act("Hay dùng: " + f.getName() + ", trong " + Fm.spokenPath(this, f.getParentFile()), new Runnable() {
                    public void run() { open(ff, true, null, true); }
                }));
                if (++n >= 6) break;
            }
        } catch (Exception ignored) {
        }
        File recDir = new File(Fm.internalRoot(), "Recordings/Meridian");
        if (!recDir.isDirectory()) recDir = new File(Fm.internalRoot(), "Meridian/Recordings");
        if (recDir.isDirectory()) {
            final File rf = recDir;
            a.add(new Act("Bản ghi âm Meridian", new Runnable() {
                public void run() { open(rf, true, null, true); }
            }));
        }
        for (final Fm.Volume v : Fm.volumes(this)) {
            a.add(new Act(v.label, new Runnable() {
                public void run() { open(v.root, true, null, true); }
            }));
        }
        if (!resultsMode) {
            final String cp = cur.getAbsolutePath();
            final boolean is = pinned.contains(cp);
            a.add(new Act(is ? "Bỏ ghim thư mục đang mở" : "Ghim thư mục đang mở", new Runnable() {
                public void run() { setPinned(cp, !is); }
            }));
        }
        if (!pinned.isEmpty()) {
            a.add(new Act("Bỏ ghim một thư mục", new Runnable() {
                public void run() {
                    List<Act> b = new ArrayList<>();
                    for (final String p : pins()) {
                        b.add(new Act(new File(p).getName(), new Runnable() {
                            public void run() { setPinned(p, false); }
                        }));
                    }
                    showActs("Bỏ ghim", b);
                }
            }));
        }
        showActs("Truy cập nhanh", a);
    }

    private void volumes() {
        List<Act> a = new ArrayList<>();
        for (final Fm.Volume v : Fm.volumes(this)) {
            long free = v.root.getUsableSpace(), total = v.root.getTotalSpace();
            a.add(new Act(v.label + ", còn trống " + Fm.size(free) + " trên " + Fm.size(total), new Runnable() {
                public void run() { open(v.root, true, null, true); }
            }));
        }
        showActs("Ổ lưu trữ", a);
    }

    private void goToPath() {
        String clipText = "";
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm.hasPrimaryClip()) clipText = String.valueOf(cm.getPrimaryClip().getItemAt(0).getText());
        } catch (Exception ignored) {
        }
        String init = clipText.startsWith("/") ? clipText.trim() : cur.getAbsolutePath();
        askText("Đi tới đường dẫn", "Ví dụ /storage/emulated/0/Download", init, false, new Input() {
            public void done(String p) {
                File f = new File(p);
                if (f.isDirectory()) open(f, true, null, true);
                else if (f.isFile()) open(f.getParentFile(), true, f.getName(), true);
                else say("Không tìm thấy đường dẫn này");
            }
        });
    }

    // ----- Ẩn khỏi danh sách (chỉ ẩn trong ứng dụng, không đổi tên tệp) -----

    private Set<String> hiddenSet() {
        Set<String> s = new LinkedHashSet<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("user_hidden", "[]"));
            for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return s;
    }

    private volatile Set<String> hiddenCache;

    private boolean isUserHidden(File f) {
        Set<String> hidden = hiddenCache;
        if (hidden == null) hiddenCache = hidden = hiddenSet();
        if (hidden.isEmpty()) return false;
        String p = f.getAbsolutePath();
        for (String h : hidden) if (p.equals(h) || p.startsWith(h + "/")) return true;
        return false;
    }

    private void setUserHidden(File f, boolean on) {
        Set<String> s = hiddenSet();
        if (on) s.add(f.getAbsolutePath());
        else s.remove(f.getAbsolutePath());
        prefs.edit().putString("user_hidden", new JSONArray(s).toString()).apply();
        hiddenCache = null;
        reload(false);
        say(on ? "Đã ẩn " + f.getName() + " khỏi danh sách. Tên tệp không đổi. Xem lại trong Tùy chọn, Quản lý các mục đã ẩn"
                : "Đã bỏ ẩn " + f.getName());
        if (!on) focusAfterLoad(null);
    }

    private void manageHidden() {
        final Set<String> s = hiddenSet();
        if (s.isEmpty()) {
            say("Chưa ẩn mục nào");
            return;
        }
        List<Act> a = new ArrayList<>();
        for (final String p : s) {
            a.add(new Act(new File(p).getName() + ", trong " + Fm.spokenPath(this, new File(p).getParentFile()) + ". Chạm đúp để bỏ ẩn",
                    new Runnable() {
                        public void run() { setUserHidden(new File(p), false); }
                    }));
        }
        showActs("Các mục đã ẩn", a);
    }

    // =====================================================================
    //  THÙNG RÁC
    // =====================================================================

    private void trashDialog() {
        final List<FileOps.Trash.Item> items = FileOps.Trash.list(this);
        if (items.isEmpty()) {
            say("Thùng rác trống");
            return;
        }
        List<Act> a = new ArrayList<>();
        a.add(new Act("Khôi phục tất cả " + items.size() + " mục", new Runnable() {
            public void run() { restore(items); }
        }));
        a.add(new Act("Dọn sạch thùng rác", new Runnable() {
            public void run() {
                new AlertDialog.Builder(FileActivity.this).setTitle("Dọn sạch thùng rác?")
                        .setMessage(items.size() + " mục sẽ bị xoá vĩnh viễn.")
                        .setPositiveButton("Dọn sạch", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                FileOps.Job j = new FileOps.Job();
                                j.type = FileOps.EMPTY_TRASH;
                                j.title = "Dọn sạch thùng rác";
                                for (FileOps.Trash.Item it : items) j.ids.add(it.id);
                                startJob(j);
                            }
                        })
                        .setNegativeButton("Huỷ", null).show();
            }
        }));
        for (final FileOps.Trash.Item it : items) {
            final String name = FileOps.Trash.name(it);
            a.add(new Act(name + ", " + (it.dir ? "thư mục" : Fm.size(it.size)) + ", xoá " + Fm.date(it.time)
                    + ", từ " + Fm.spokenPath(this, new File(it.orig).getParentFile()), new Runnable() {
                public void run() {
                    showActs(name, list(
                            new Act("Khôi phục về chỗ cũ", new Runnable() {
                                public void run() { restore(list(it)); }
                            }),
                            new Act("Xoá vĩnh viễn", new Runnable() {
                                public void run() {
                                    FileOps.Job j = new FileOps.Job();
                                    j.type = FileOps.EMPTY_TRASH;
                                    j.title = "Xoá vĩnh viễn " + name;
                                    j.ids.add(it.id);
                                    startJob(j);
                                }
                            })));
                }
            }));
        }
        showActs("Thùng rác, " + items.size() + " mục. Tự xoá sau 30 ngày", a);
    }

    private void restore(List<FileOps.Trash.Item> items) {
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.RESTORE;
        j.title = "Khôi phục " + (items.size() == 1 ? FileOps.Trash.name(items.get(0)) : items.size() + " mục");
        for (FileOps.Trash.Item it : items) j.ids.add(it.id);
        startJob(j);
    }

    // =====================================================================
    //  HOÀN TÁC
    // =====================================================================

    private void pushUndo(Undo u) {
        undo.add(u);
        if (undo.size() > 20) undo.remove(0);
    }

    private void rememberUndo(FileOps.Job j) {
        if (j.cancelled && j.created.isEmpty() && j.moved.isEmpty() && j.trashed.isEmpty()) return;
        Undo u = new Undo();
        switch (j.type) {
            case FileOps.MOVE:
                if (j.moved.isEmpty()) return;
                u.type = Undo.MOVE;
                u.pairs.addAll(j.moved);
                u.label = "di chuyển " + j.moved.size() + " mục về chỗ cũ";
                break;
            case FileOps.BATCH_RENAME:
                if (j.moved.isEmpty()) return;
                u.type = Undo.RENAME;
                u.pairs.addAll(j.moved);
                u.label = "đổi tên hàng loạt " + j.moved.size() + " mục về tên cũ";
                break;
            case FileOps.TRASH:
                if (j.trashed.isEmpty()) return;
                u.type = Undo.TRASH;
                u.items.addAll(j.trashed);
                u.label = "khôi phục " + j.trashed.size() + " mục vừa xoá";
                break;
            case FileOps.COPY:
            case FileOps.ZIP:
            case FileOps.UNZIP:
                if (j.created.isEmpty() || j.shareAfter) return;
                u.type = Undo.CREATED;
                u.items.addAll(j.created);
                u.label = "xoá " + j.created.size() + " mục vừa tạo ra";
                break;
            default:
                return;
        }
        pushUndo(u);
    }

    static FileOps.Job makeMoveUndo(Undo u) {
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.MOVE;
        j.title = "Hoàn tác di chuyển";
        for (String[] pair : u.pairs) {
            j.sources.add(new File(pair[1]));
            j.undoTargets.add(new File(pair[0]));
        }
        return j;
    }

    // Only the exact completed reverse pair counts. Never create another undo for
    // the reverse move itself; retain collisions, failures and unstarted items.
    static Undo remainingMoveUndo(FileOps.Job j) {
        Map<String, String> completed = new HashMap<>();
        for (String[] moved : j.moved) completed.put(moved[0], moved[1]);
        Undo retry = new Undo();
        retry.type = Undo.MOVE;
        for (int i = 0; i < j.sources.size(); i++) {
            String from = j.sources.get(i).getAbsolutePath();
            String to = j.undoTargets.get(i).getAbsolutePath();
            if (!to.equals(completed.get(from))) retry.pairs.add(new String[]{to, from});
        }
        retry.label = "di chuyển " + retry.pairs.size() + " mục về chỗ cũ";
        return retry;
    }

    private void finishMoveUndo(FileOps.Job j) {
        pendingMoveUndo = null;
        Undo retry = remainingMoveUndo(j);
        int pending = retry.pairs.size();
        if (pending > 0) pushUndo(retry);
        reload(true);
        beep(pending == 0 ? TONE_DONE : TONE_ERR);
        String message = (j.cancelled ? "Đã huỷ. " : "") + "Đã đưa "
                + (j.sources.size() - pending) + " trên " + j.sources.size() + " mục về chỗ cũ.";
        if (pending > 0) {
            if (j.skipped == 0 && !j.errors.isEmpty()) message += " " + j.errors.get(0);
            message += " Còn " + pending + " mục chưa chuyển. Có thể thử Hoàn tác lại.";
        }
        say(message);
    }

    private void doUndo() {
        if (pendingMoveUndo != null || FileOps.busy()) {
            say("Đang có việc khác chạy. Hãy chờ xong hoặc huỷ việc đó");
            return;
        }
        if (undo.isEmpty()) {
            say("Không có gì để hoàn tác");
            return;
        }
        Undo u = undo.remove(undo.size() - 1);
        switch (u.type) {
            case Undo.RENAME: {
                int ok = 0;
                for (int i = u.pairs.size() - 1; i >= 0; i--) {
                    String[] p = u.pairs.get(i);
                    if (FmReview.renameWithoutOverwrite(new File(p[1]), new File(p[0]))) ok++;
                }
                reload(false);
                say("Đã hoàn tác: " + u.label + (ok < u.pairs.size() ? ", " + (u.pairs.size() - ok) + " mục không hoàn tác được" : ""));
                break;
            }
            case Undo.MOVE: {
                FileOps.Job j = makeMoveUndo(u);
                if (startJob(j)) pendingMoveUndo = j;
                else pushUndo(u);
                break;
            }
            case Undo.TRASH: {
                FileOps.Job j = new FileOps.Job();
                j.type = FileOps.RESTORE;
                j.title = "Hoàn tác xoá";
                j.ids.addAll(u.items);
                startJob(j);
                break;
            }
            case Undo.CREATED: {
                List<File> l = new ArrayList<>();
                for (String p : u.items) if (new File(p).exists()) l.add(new File(p));
                trash(l);
                break;
            }
        }
    }

    // =====================================================================
    //  NHẬT KÝ SỰ CỐ, BỘ NHỚ TẠM, ĐỌC
    // =====================================================================

    private void incidentLog() {
        final String t = prefs.getString("incident_log", "");
        if (t.length() == 0) {
            say("Nhật ký sự cố trống");
            return;
        }
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(16), dp(8), dp(16), dp(8));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this).setTitle("Nhật ký sự cố").setView(sv)
                .setPositiveButton("Sao chép", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { copyText(t, "Đã sao chép nhật ký sự cố"); }
                })
                .setNeutralButton("Xoá nhật ký", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.edit().remove("incident_log").apply();
                        say("Đã xoá nhật ký sự cố");
                    }
                })
                .setNegativeButton("Đóng", null).show();
    }

    private void copyText(String text, String msg) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Quản lý tệp", text));
            say(msg);
        } catch (Exception e) {
            say("Không sao chép được");
        }
    }

    void say(String s) {
        if (s == null || s.length() == 0) return;
        if (PluginHostBridge.speak(this, s, true)) return;
        if (root != null && visible) root.announceForAccessibility(s);
        else Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show();
    }

    static void say(Context c, String s) {
        FileActivity a = instance;
        if (a != null) a.say(s);
        else if (c != null && PluginHostBridge.speak(c, s, true)) return;
        else if (c != null) Toast.makeText(c.getApplicationContext(), s, Toast.LENGTH_SHORT).show();
    }

    private void openInMeridianEditor(File f) {
        if (PluginHostBridge.openFileInEditor(host, f)) {
            beep(TONE_DIR);
            return;
        }
        openExternal(f, false);
    }

    private void runOcrOnImage(final File f) {
        if (!ReaderAccess.allow(host)) return;
        say("Đang nhận dạng chữ trong " + f.getName());
        background(new Runnable() {
            public void run() {
                if (!ReaderAccess.enabled(FileActivity.this)) return;
                final String text = PluginHostBridge.recognizeImageText(FileActivity.this, f);
                h.post(new Runnable() {
                    public void run() {
                        if (text == null || text.trim().isEmpty()) {
                            beep(TONE_ERR);
                            say("Không tìm thấy chữ trong ảnh " + f.getName());
                            return;
                        }
                        FmNotesStore.saveOcr(FileActivity.this, f.getAbsolutePath(), text);
                        adapter.notifyDataSetChanged();
                        beep(TONE_DONE);
                        if (!PluginHostBridge.openTextInEditor(host, "OCR - " + f.getName(), text)) {
                            copyText(text, "Đã chép chữ nhận dạng được vào bảng nhớ tạm");
                        }
                    }
                });
            }
        });
    }

    private void translateFileToEditor(final File f) {
        if (!ReaderAccess.allow(host)) return;
        say("Đang dịch " + f.getName());
        background(new Runnable() {
            public void run() {
                try {
                    String raw = "docx".equals(Fm.ext(f.getName()))
                            ? FmViewers.docxText(f)
                            : FmViewers.readText(f, FmViewers.MAX_READ);
                    if (raw == null || raw.trim().isEmpty()) {
                        h.post(new Runnable() { public void run() { say("Tệp không có nội dung để dịch"); } });
                        return;
                    }
                    final String body = raw;
                    if (!ReaderAccess.enabled(FileActivity.this)) return;
                    PluginHostBridge.translateText(FileActivity.this, body, new java.util.function.Consumer<String>() {
                        public void accept(final String translated) {
                            h.post(new Runnable() {
                                public void run() {
                                    if (translated == null || translated.trim().isEmpty()) {
                                        beep(TONE_ERR);
                                        say("Không dịch được nội dung tệp");
                                        return;
                                    }
                                    beep(TONE_DONE);
                                    PluginHostBridge.openTextInEditor(host, "Bản dịch - " + f.getName(), translated);
                                }
                            });
                        }
                    });
                } catch (Exception e) {
                    h.post(new Runnable() {
                        public void run() {
                            beep(TONE_ERR);
                            say("Không đọc được tệp để dịch");
                        }
                    });
                }
            }
        });
    }

    private void saveClipboardToFile() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData cd = cm == null ? null : cm.getPrimaryClip();
            CharSequence cs = (cd != null && cd.getItemCount() > 0) ? cd.getItemAt(0).coerceToText(this) : null;
            final String text = cs == null ? "" : cs.toString();
            if (text.trim().isEmpty()) {
                say("Bảng nhớ tạm đang trống");
                return;
            }
            String defName = "ghichu_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".txt";
            askText("Lưu bảng nhớ tạm thành tệp", "Tên tệp", defName, true, new Input() {
                public void done(String n) {
                    if (!n.contains(".")) n += ".txt";
                    if (!Fm.validName(n)) { say("Tên tệp không hợp lệ"); return; }
                    try {
                        File out = Fm.unique(cur, n);
                        FmViewers.writeTextAtomic(out, text);
                        pendingFocus = out.getName();
                        beep(TONE_DONE);
                        reload(false);
                        focusAfterLoad("Đã lưu " + out.getName() + ". ");
                    } catch (Exception e) {
                        beep(TONE_ERR);
                        say("Không lưu được tệp: " + e.getMessage());
                    }
                }
            });
        } catch (Exception e) {
            say("Không đọc được bảng nhớ tạm");
        }
    }


    private void quickPeekFile(final File f) {
        say("Đang đọc xem trước " + f.getName());
        background(new Runnable() {
            public void run() {
                final String info = FmQuickPeek.peek(FileActivity.this, f);
                h.post(new Runnable() {
                    public void run() { say(info); }
                });
            }
        });
    }

    private void summarizeDocument(final File f) {
        if (!ReaderAccess.allow(host)) return;
        say("Đang tóm tắt " + f.getName());
        background(new Runnable() {
            public void run() {
                final String text = FmQuickPeek.readDocumentText(FileActivity.this, f, Integer.MAX_VALUE);
                if (text.isEmpty()) {
                    h.post(new Runnable() { public void run() { beep(TONE_ERR); say("Không đọc được chữ trong " + f.getName()); } });
                    return;
                }
                String prompt = "Hãy tóm tắt ngắn gọn tài liệu sau thành 3 đến 5 ý chính bằng tiếng Việt dễ nghe:\n\n" + text;
                if (!ReaderAccess.enabled(FileActivity.this)) return;
                PluginHostBridge.askLocalLlm(FileActivity.this, prompt, new java.util.function.Consumer<String>() {
                    public void accept(final String llmOut) {
                        final String summary = (llmOut != null && !llmOut.trim().isEmpty())
                                ? llmOut.trim() : FmQuickPeek.extractiveSummary(text, 5);
                        h.post(new Runnable() {
                            public void run() {
                                if (isHostDead()) return;
                                beep(TONE_DONE);
                                new AlertDialog.Builder(FileActivity.this)
                                        .setTitle("Tóm tắt: " + f.getName())
                                        .setMessage(summary)
                                        .setPositiveButton("Mở trong Trình soạn thảo", new DialogInterface.OnClickListener() {
                                            public void onClick(DialogInterface d, int w) {
                                                PluginHostBridge.openTextInEditor(host, "Tóm tắt - " + f.getName(), summary);
                                            }
                                        })
                                        .setNeutralButton("Sao chép", new DialogInterface.OnClickListener() {
                                            public void onClick(DialogInterface d, int w) { copyText(summary, "Đã sao chép bản tóm tắt"); }
                                        })
                                        .setNegativeButton("Đóng", null).show();
                            }
                        });
                    }
                });
            }
        });
    }

    private void askAboutFile(final File f) {
        if (!ReaderAccess.allow(host)) return;
        askText("Hỏi về " + f.getName(), "Ví dụ: Tổng số tiền là bao nhiêu?", "", false, new Input() {
            public void done(final String q) {
                if (q.isEmpty()) return;
                say("Đang tìm câu trả lời trong " + f.getName());
                background(new Runnable() {
                    public void run() {
                        final String text = FmQuickPeek.readDocumentText(FileActivity.this, f, Integer.MAX_VALUE);
                        if (text.isEmpty()) {
                            h.post(new Runnable() { public void run() { beep(TONE_ERR); say("Không đọc được nội dung tệp"); } });
                            return;
                        }
                        String prompt = "Dựa vào nội dung tài liệu sau, hãy trả lời ngắn gọn bằng tiếng Việt cho câu hỏi: "
                                + q + "\n\nNội dung:\n" + text;
                        if (!ReaderAccess.enabled(FileActivity.this)) return;
                        PluginHostBridge.askLocalLlm(FileActivity.this, prompt, new java.util.function.Consumer<String>() {
                            public void accept(final String llmOut) {
                                final String ans = (llmOut != null && !llmOut.trim().isEmpty())
                                        ? llmOut.trim() : FmQuickPeek.answerLocalFallback(text, q);
                                h.post(new Runnable() {
                                    public void run() {
                                        if (isHostDead()) return;
                                        beep(TONE_DONE);
                                        new AlertDialog.Builder(FileActivity.this)
                                                .setTitle("Trả lời: " + f.getName())
                                                .setMessage(ans)
                                                .setPositiveButton("Mở trong Trình soạn thảo", new DialogInterface.OnClickListener() {
                                                    public void onClick(DialogInterface d, int w) {
                                                        PluginHostBridge.openTextInEditor(host, "Hỏi đáp - " + f.getName(), "Câu hỏi: " + q + "\n\n" + ans);
                                                    }
                                                })
                                                .setNegativeButton("Đóng", null).show();
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }

    private void browseArchive(final File f) {
        say("Đang đọc danh sách tệp trong " + f.getName());
        background(new Runnable() {
            public void run() {
                try {
                    final List<FmArchive.ArchiveEntry> entries = FmArchive.listEntries(f);
                    h.post(new Runnable() {
                        public void run() {
                            if (entries.isEmpty()) {
                                say("Không đọc được danh sách mục bên trong " + f.getName());
                                return;
                            }
                            List<Act> acts = new ArrayList<>();
                            for (final FmArchive.ArchiveEntry en : entries) {
                                if (en.dir) continue;
                                acts.add(new Act(en.name + ", " + Fm.size(en.size), new Runnable() {
                                    public void run() {
                                        say("Đang giải nén " + en.name);
                                        background(new Runnable() {
                                            public void run() {
                                                try {
                                                    final File out = FmArchive.extractSingle(f, en.name, cur);
                                                    h.post(new Runnable() {
                                                        public void run() {
                                                            pendingFocus = out.getName();
                                                            beep(TONE_DONE);
                                                            reload(false);
                                                            focusAfterLoad("Đã giải nén " + out.getName() + ". ");
                                                        }
                                                    });
                                                } catch (final Exception e) {
                                                    h.post(new Runnable() {
                                                        public void run() { beep(TONE_ERR); say("Không giải nén được: " + e.getMessage()); }
                                                    });
                                                }
                                            }
                                        });
                                    }
                                }));
                                if (acts.size() >= 150) break;
                            }
                            showActs("Bên trong " + f.getName() + " (" + acts.size() + " tệp)", acts);
                        }
                    });
                } catch (final Exception e) {
                    h.post(new Runnable() {
                        public void run() { beep(TONE_ERR); say("Không xem được tệp nén: " + e.getMessage()); }
                    });
                }
            }
        });
    }

    private void showStorageAnalyzer(final File rootDir) {
        say("Đang phân tích dung lượng trong " + Fm.folderTitle(this, rootDir));
        background(new Runnable() {
            public void run() {
                final List<FmAnalyzer.UsageEntry> list = FmAnalyzer.analyzeStorage(rootDir);
                h.post(new Runnable() {
                    public void run() {
                        if (list.isEmpty()) { say("Thư mục trống"); return; }
                        List<Act> acts = new ArrayList<>();
                        for (final FmAnalyzer.UsageEntry u : list) {
                            String lbl = u.file.getName() + (u.file.isDirectory() ? " (Thư mục)" : "")
                                    + ", " + Fm.size(u.bytes) + ", " + u.percent + "%";
                            acts.add(new Act(lbl, new Runnable() {
                                public void run() {
                                    if (u.file.isDirectory()) open(u.file, true, null, true);
                                    else open(rootDir, true, u.file.getName(), true);
                                }
                            }));
                        }
                        showActs("Phân tích dung lượng: " + Fm.folderTitle(FileActivity.this, rootDir), acts);
                    }
                });
            }
        });
    }

    private void showDuplicateFinder(final File rootDir) {
        say("Đang quét tìm tệp trùng lặp bằng SHA-256 trong " + Fm.folderTitle(this, rootDir));
        background(new Runnable() {
            public void run() {
                final List<FmAnalyzer.DuplicateGroup> groups = FmAnalyzer.findDuplicates(rootDir, 1024L);
                h.post(new Runnable() {
                    public void run() {
                        if (groups.isEmpty()) {
                            beep(TONE_DONE);
                            say("Không tìm thấy tệp trùng lặp nào");
                            return;
                        }
                        long reclaim = 0;
                        int extraCount = 0;
                        final List<File> allExtras = new ArrayList<>();
                        for (FmAnalyzer.DuplicateGroup g : groups) {
                            reclaim += g.reclaimableBytes();
                            for (int i = 1; i < g.files.size(); i++) {
                                allExtras.add(g.files.get(i));
                                extraCount++;
                            }
                        }
                        final int totalExtras = extraCount;
                        final long totalReclaim = reclaim;
                        List<Act> acts = new ArrayList<>();
                        acts.add(new Act("Giữ 1 bản mới nhất mỗi nhóm, chuyển " + totalExtras + " bản trùng (" + Fm.size(totalReclaim) + ") vào thùng rác", new Runnable() {
                            public void run() {
                                confirmDelete(allExtras);
                            }
                        }));
                        for (final FmAnalyzer.DuplicateGroup g : groups) {
                            acts.add(new Act(g.files.get(0).getName() + ": " + g.files.size() + " bản giống nhau, tiết kiệm " + Fm.size(g.reclaimableBytes()), new Runnable() {
                                public void run() {
                                    List<Act> sub = new ArrayList<>();
                                    final List<File> extras = g.files.subList(1, g.files.size());
                                    sub.add(new Act("Giữ bản mới nhất, xoá " + extras.size() + " bản trùng", new Runnable() {
                                        public void run() { confirmDelete(new ArrayList<>(extras)); }
                                    }));
                                    for (final File f : g.files) {
                                        sub.add(new Act(f.getName() + " trong " + Fm.spokenPath(FileActivity.this, f.getParentFile()), new Runnable() {
                                            public void run() {
                                                if (f.getParentFile() != null) open(f.getParentFile(), true, f.getName(), true);
                                            }
                                        }));
                                    }
                                    showActs("Nhóm trùng lặp", sub);
                                }
                            }));
                        }
                        showActs("Tìm thấy " + groups.size() + " nhóm trùng lặp (" + Fm.size(totalReclaim) + ")", acts);
                    }
                });
            }
        });
    }

    private void mergeClipboardHistoryToFile() {
        final List<String> entries = PluginHostBridge.getClipboardHistory(this);
        if (entries.isEmpty()) {
            say("Lịch sử bảng nhớ tạm Meridian đang trống");
            return;
        }
        int limit = Math.min(entries.size(), 25);
        final String[] labels = new String[limit];
        final boolean[] checked = new boolean[limit];
        for (int i = 0; i < limit; i++) {
            String e = entries.get(i).replace('\n', ' ').trim();
            labels[i] = e.length() > 80 ? e.substring(0, 80) + "..." : e;
            checked[i] = i < 3;
        }
        new AlertDialog.Builder(this)
                .setTitle("Chọn các mục lịch sử bảng nhớ tạm để ghép")
                .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    public void onClick(DialogInterface d, int w, boolean isChecked) { checked[w] = isChecked; }
                })
                .setPositiveButton("Ghép thành tệp", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        final StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < checked.length; i++) {
                            if (checked[i]) {
                                if (sb.length() > 0) sb.append("\n\n");
                                sb.append(entries.get(i));
                            }
                        }
                        if (sb.length() == 0) { say("Chưa chọn mục nào"); return; }
                        String defName = "ghep_ghichu_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".txt";
                        askText("Tên tệp sau khi ghép", "Tên tệp", defName, true, new Input() {
                            public void done(String n) {
                                if (!n.contains(".")) n += ".txt";
                                if (!Fm.validName(n)) { say("Tên tệp không hợp lệ"); return; }
                                try {
                                    File out = Fm.unique(cur, n);
                                    FmViewers.writeTextAtomic(out, sb.toString());
                                    pendingFocus = out.getName();
                                    beep(TONE_DONE);
                                    reload(false);
                                    focusAfterLoad("Đã ghép và lưu " + out.getName() + ". ");
                                } catch (Exception e) {
                                    beep(TONE_ERR);
                                    say("Không lưu được tệp: " + e.getMessage());
                                }
                            }
                        });
                    }
                })
                .setNegativeButton("Huỷ", null).show();
    }

    private void commitEditorExport() {
        if (pendingExportText == null) return;
        final String body = pendingExportText;
        String defName = pendingExportName != null && !pendingExportName.trim().isEmpty()
                ? pendingExportName.trim() : "tailieu.txt";
        askText("Lưu tài liệu từ Trình soạn thảo vào " + Fm.folderTitle(this, cur), "Tên tệp", defName, true, new Input() {
            public void done(String n) {
                if (!Fm.validName(n)) { say("Tên tệp không hợp lệ"); return; }
                try {
                    File out = Fm.unique(cur, n);
                    FmViewers.writeTextAtomic(out, body);
                    pendingExportName = null;
                    pendingExportText = null;
                    pendingFocus = out.getName();
                    beep(TONE_DONE);
                    reload(false);
                    focusAfterLoad("Đã xuất tài liệu thành " + out.getName() + ". ");
                } catch (Exception e) {
                    beep(TONE_ERR);
                    say("Không xuất được tài liệu: " + e.getMessage());
                }
            }
        });
    }

    // =====================================================================
    //  GIAI ĐOẠN 2
    // =====================================================================

    private final Map<String, String> resultNotes = new HashMap<>();

    // ----- Âm báo đồng bộ hoàn toàn theo trình đọc màn hình Meridian -----

    static final int TONE_DIR = 0, TONE_DONE = 1, TONE_ERR = 2,
            TONE_UP = 3, TONE_SEL = 4, TONE_UNSEL = 5;
    private int nextDirTone = TONE_DIR;

    private void beep(int kind) {
        String key;
        switch (kind) {
            case TONE_UP: key = "navigation_boundary"; break;
            case TONE_DONE: key = "photo_saved"; break;
            case TONE_ERR: key = "action_failed"; break;
            default: key = "vietnamese_key"; break;
        }
        PluginHostBridge.playSound(this, key);
    }

    // ----- Đặt tiêu điểm vào một vị trí -----

    private void focusPos(final int pos) {
        if (pos < 0 || pos >= shown.size()) return;
        list.setSelection(Math.max(0, pos - 2));
        h.postDelayed(new Runnable() {
            public void run() {
                View v = rowView(pos);
                if (v != null) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                else say(shown.get(pos).getName());
            }
        }, 250);
    }

    // =====================================================================
    //  THẺ (mở nhiều thư mục cùng lúc, như Windows 11)
    // =====================================================================

    private final List<String> tabs = new ArrayList<>();
    private int tabIdx = 0;

    private void loadTabs() {
        tabs.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString("tabs", "[]"));
            for (int i = 0; i < a.length(); i++) if (new File(a.getString(i)).isDirectory()) tabs.add(a.getString(i));
        } catch (Exception ignored) {
        }
        tabIdx = Math.max(0, Math.min(prefs.getInt("tab_idx", 0), tabs.size() - 1));
        if (tabs.isEmpty()) tabs.add(cur.getAbsolutePath());
        else tabs.set(tabIdx, cur.getAbsolutePath());
    }

    private void saveTabs() {
        prefs.edit().putString("tabs", new JSONArray(tabs).toString()).putInt("tab_idx", tabIdx).apply();
    }

    private void trackTab() {
        if (tabs.isEmpty()) tabs.add(cur.getAbsolutePath());
        tabIdx = Math.max(0, Math.min(tabIdx, tabs.size() - 1));
        tabs.set(tabIdx, cur.getAbsolutePath());
        saveTabs();
    }

    private void newTab(File dir) {
        if (tabs.size() >= 10) {
            say("Đã mở tối đa 10 thẻ. Hãy đóng bớt");
            return;
        }
        tabs.add(dir.getAbsolutePath());
        tabIdx = tabs.size() - 1;
        say("Thẻ mới, thẻ " + (tabIdx + 1) + " trên " + tabs.size());
        pageHistory.clear();
        backStack.clear();
        fwdStack.clear();
        open(dir, false, null, true);
    }

    private void closeTab() {
        if (tabs.size() <= 1) {
            say("Chỉ còn một thẻ");
            return;
        }
        tabs.remove(tabIdx);
        tabIdx = Math.max(0, Math.min(tabIdx, tabs.size() - 1));
        say("Đã đóng thẻ, còn " + tabs.size() + " thẻ");
        pageHistory.clear();
        backStack.clear();
        fwdStack.clear();
        open(new File(tabs.get(tabIdx)), false, null, true);
    }

    private void switchTab(int delta) {
        if (tabs.size() <= 1) {
            say("Chỉ có một thẻ");
            return;
        }
        tabIdx = (tabIdx + delta + tabs.size()) % tabs.size();
        say("Thẻ " + (tabIdx + 1) + " trên " + tabs.size());
        pageHistory.clear();
        backStack.clear();
        fwdStack.clear();
        open(new File(tabs.get(tabIdx)), false, null, true);
    }

    private void tabsMenu() {
        List<Act> a = new ArrayList<>();
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            File f = new File(tabs.get(i));
            a.add(new Act("Thẻ " + (i + 1) + ": " + Fm.folderTitle(this, f) + (i == tabIdx ? ", đang mở" : ""), new Runnable() {
                public void run() {
                    if (idx == tabIdx) return;
                    tabIdx = idx;
                    pageHistory.clear();
                    backStack.clear();
                    fwdStack.clear();
                    open(new File(tabs.get(idx)), false, null, true);
                }
            }));
        }
        a.add(new Act("Mở thẻ mới ở thư mục này", new Runnable() {
            public void run() { newTab(cur); }
        }));
        if (tabs.size() > 1) {
            a.add(new Act("Đóng thẻ đang mở", new Runnable() {
                public void run() { closeTab(); }
            }));
        }
        showActs("Thẻ", a);
    }

    // =====================================================================
    //  NHẢY NHANH: theo chữ cái, theo ngày, theo dung lượng, theo loại
    // =====================================================================

    private String groupOf(File f) {
        int mode = currentOrder();
        if (mode == 4 || mode == 5) {
            long age = System.currentTimeMillis() - f.lastModified();
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(java.util.Calendar.HOUR_OF_DAY, 0);
            c.set(java.util.Calendar.MINUTE, 0);
            c.set(java.util.Calendar.SECOND, 0);
            long today = c.getTimeInMillis();
            if (f.lastModified() >= today) return "Hôm nay";
            if (f.lastModified() >= today - 86400000L) return "Hôm qua";
            if (age < 7 * 86400000L) return "Tuần này";
            if (age < 30 * 86400000L) return "Tháng này";
            if (age < 365 * 86400000L) return "Năm nay";
            return "Cũ hơn";
        }
        if (mode == 2 || mode == 3) {
            if (f.isDirectory()) return "Thư mục";
            long s = f.length();
            if (s >= 1L << 30) return "Rất lớn, trên 1 GB";
            if (s >= 100L << 20) return "Lớn, 100 MB đến 1 GB";
            if (s >= 1L << 20) return "Vừa, 1 đến 100 MB";
            return "Nhỏ, dưới 1 MB";
        }
        if (mode == 6) return f.isDirectory() ? "Thư mục" : Fm.typeName(f);
        if (f.isDirectory()) return "Thư mục";
        String n = Fm.fold(f.getName());
        char c = n.length() > 0 ? Character.toUpperCase(n.charAt(0)) : '#';
        return Character.isLetter(c) ? String.valueOf(c) : "Số và ký hiệu";
    }

    private void jumpMenu() {
        final List<String> names = new ArrayList<>();
        final List<Integer> firsts = new ArrayList<>();
        final List<Integer> counts = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            String g = groupOf(shown.get(i));
            int k = names.indexOf(g);
            if (k < 0) {
                names.add(g);
                firsts.add(i);
                counts.add(1);
            } else counts.set(k, counts.get(k) + 1);
        }
        List<Act> a = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            final int pos = firsts.get(i);
            a.add(new Act(names.get(i) + ", " + counts.get(i) + " mục", new Runnable() {
                public void run() { focusPos(pos); }
            }));
        }
        a.add(new Act("Mục đầu danh sách", new Runnable() {
            public void run() { focusPos(0); }
        }));
        a.add(new Act("Mục cuối danh sách", new Runnable() {
            public void run() { focusPos(shown.size() - 1); }
        }));
        showActs("Nhảy nhanh, theo " + sortLabel(currentOrder()).split(",")[0].toLowerCase(), a);
    }

    private String typeBuf = "";
    private long typeTime = 0;

    /** Gõ chữ trên bàn phím: nhảy tới mục có tên bắt đầu bằng các chữ vừa gõ (như Windows). */
    private void typeAhead(char c) {
        long now = System.currentTimeMillis();
        typeBuf = (now - typeTime > 1200 ? "" : typeBuf) + Fm.fold(String.valueOf(c));
        typeTime = now;
        for (int i = 0; i < shown.size(); i++) {
            if (Fm.fold(shown.get(i).getName()).startsWith(typeBuf)) {
                focusPos(i);
                return;
            }
        }
        beep(TONE_ERR);
    }

    // =====================================================================
    //  TRUY VẤN DANH MỤC TỆP CỦA ANDROID (thư viện, tìm nâng cao, dọn dẹp)
    // =====================================================================

    interface Filter {
        boolean ok(String path, String name, long size, long modMs);
    }

    private volatile FmLazyScanner activeLazyQuery;
    private boolean activeLazyHasMore;

    // An in-flight worker must not render over another pane or a replacement search.
    // Keep the loaded source and resume from the same query, deduplicating restored paths.
    private void pauseLazyQuery() {
        if (activeLazyQuery == null) return;
        QuerySpec resume = activeLazyHasMore ? activeQuerySpec : null;
        closeLazyQuery();
        activeQuerySpec = resume;
        activeLazyHasMore = resume != null;
    }

    private void resumeLazyQuery() {
        if (currentTab == TAB_FILES && resultsMode && activeLazyQuery == null
                && activeQuerySpec != null && !contentRunning && !pendingGlobal) {
            startLazyQuery(activeQuerySpec, new ArrayList<>(all));
            requestVisibleResults();
        }
    }

    private void requestVisibleResults() {
        if (activeQuerySpec == null || !activeLazyHasMore) return;
        // Do not page through the entire file index looking for directories (or vice versa).
        if (activeQuerySpec.folders ? !("all".equals(resultFilter) || "folder".equals(resultFilter))
                : "folder".equals(resultFilter)) return;
        if (shown.isEmpty() || list.getLastVisiblePosition() >= shown.size() - FmLazyScanner.PREFETCH_THRESHOLD) {
            maybeLoadMoreLazyQuery();
        }
    }
    private int activeLazyGen = -1;
    private String activeLazyTitle = "";
    private boolean activeLazyLoading = false;
    private boolean activeLazyFocused = false;

    private void closeLazyQuery() {
        final FmLazyScanner old = activeLazyQuery;
        activeLazyQuery = null;
        activeQuerySpec = null;
        activeLazyPaths.clear();
        activeLazyGen = -1;
        activeLazyHasMore = false;
        activeLazyTitle = "";
        activeLazyLoading = false;
        activeLazyFocused = false;
        if (old != null) {
            background(new Runnable() {
                public void run() { old.close(); }
            });
        }
    }

    private void queryFiles(final String title, final Filter fl, final String order, final int limit) {
        queryFiles(title, fl, order, limit, false);
    }

    private void queryFiles(String title, Filter fl, String order, int limit, boolean folders) {
        beginResults();
        startLazyQuery(new QuerySpec(title, fl, order, limit, folders), Collections.emptyList());
    }

    private void startLazyQuery(QuerySpec spec, List<File> restored) {
        closeLazyQuery();
        activeQuerySpec = spec;
        final String title = spec.title;
        final Filter fl = spec.filter;
        final String order = spec.order;
        final int limit = spec.limit;
        final int gen = ++searchGen;
        final boolean dot = prefs.getBoolean("show_dot", false);
        resultsMode = true;
        resultSummary = title;
        activeLazyTitle = title;
        activeLazyHasMore = true;
        activeLazyGen = gen;
        activeLazyFocused = false;
        all.clear();
        for (File file : restored) {
            if (file.exists() && !isUserHidden(file) && activeLazyPaths.add(file.getAbsolutePath())) all.add(file);
        }
        resultNotes.clear();
        countCache.clear();
        applyFilter();
        activeLazyFocused = !shown.isEmpty();
        updateHeader();

        FmLazyScanner scanner = new FmLazyScanner(
                new FmLazyScanner.CursorFactory() {
                    public Cursor openCursor() {
                        return getContentResolver().query(
                                MediaStore.Files.getContentUri("external"),
                                new String[]{MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE,
                                        MediaStore.MediaColumns.DATE_MODIFIED},
                                null, null, order);
                    }
                },
                Fm.internalRoot(),
                new FmLazyScanner.FileMatcher() {
                    public boolean matches(String path, String name, long size, long modMs) {
                        return fl.ok(path, name, size, modMs);
                    }
                },
                new FmLazyScanner.HiddenCheck() {
                    public boolean isHidden(File file) {
                        return isUserHidden(file);
                    }
                },
                dot,
                limit, spec.folders);
        activeLazyQuery = scanner;
        if (all.isEmpty()) loadLazyQueryBatch(scanner, gen, true);
        else requestVisibleResults();
    }

    private void maybeLoadMoreLazyQuery() {
        FmLazyScanner scanner = activeLazyQuery;
        if (currentTab != TAB_FILES || !resultsMode || scanner == null || activeLazyLoading || activeLazyGen != searchGen) return;
        if (!activeLazyHasMore || !scanner.hasMore()) return;
        loadLazyQueryBatch(scanner, activeLazyGen, false);
    }

    private void loadLazyQueryBatch(final FmLazyScanner scanner, final int gen, final boolean isFirstBatch) {
        if (activeLazyLoading) return;
        activeLazyLoading = true;
        background(new Runnable() {
            public void run() {
                FmLazyScanner.CancelCheck cancel = new FmLazyScanner.CancelCheck() {
                    public boolean isCancelled() {
                        return gen != searchGen || scanner != activeLazyQuery;
                    }
                };
                FmLazyScanner.BatchSink sink = isFirstBatch ? new FmLazyScanner.BatchSink() {
                    public void onChunk(final List<File> chunk) {
                        if (chunk == null || chunk.isEmpty()) return;
                        h.post(new Runnable() {
                            public void run() {
                                if (gen != searchGen || scanner != activeLazyQuery || !resultsMode || currentTab != TAB_FILES || isHostDead()) return;
                                appendLazyItems(chunk, true);
                            }
                        });
                    }
                } : null;
                final FmLazyScanner.BatchResult res = scanner.loadNextBatch(
                        FmLazyScanner.BATCH_SIZE, isFirstBatch, cancel, sink);
                h.post(new Runnable() {
                    public void run() {
                        if (gen != searchGen || scanner != activeLazyQuery || !resultsMode || currentTab != TAB_FILES || isHostDead()) return;
                        activeLazyLoading = false;
                        appendLazyItems(res.remaining, res.hasMore);
                        if (!res.hasMore && shown.isEmpty()) say(resultsTitle + ", không có kết quả");
                        if (res.hasMore) requestVisibleResults();
                    }
                });
            }
        });
    }

    private void appendLazyItems(List<File> items, boolean hasMore) {
        int previousSize = all.size();
        String path = lastFocusPath;
        int previousIndex = path == null ? -1 : focusedIndex();
        for (File item : items) {
            if (!isUserHidden(item) && activeLazyPaths.add(item.getAbsolutePath())) all.add(item);
        }
        activeLazyHasMore = hasMore;
        String unit = activeQuerySpec.folders ? " thư mục" : " tệp";
        resultSummary = hasMore ? activeLazyTitle : activeLazyTitle + ", " + all.size() + unit;
        if (activeLazyQuery.reachedFolderLimit()) resultSummary += ", đã giới hạn phạm vi tìm";
        // Only re-filter new records. If sorted, re-merge them into the current projection.
        project(all.subList(previousSize, all.size()));
        if (!activeLazyFocused && !shown.isEmpty()) {
            activeLazyFocused = true;
            updateHeader();
            if (searchRow.getVisibility() != View.VISIBLE) focusAfterLoad(activeLazyTitle + ". ");
        } else {
            titleTv.setText(resultsTitle);
            titleTv.setContentDescription(resultsTitle + ". Chạm đúp để đóng danh sách kết quả");
            if (path != null && resultOrder >= 0 && searchRow.getVisibility() != View.VISIBLE
                    && previousIndex != focusedIndex()) restoreFileFocus(path, previousIndex);
        }
    }

    private Filter catFilter(final String cat) {
        return new Filter() {
            public boolean ok(String p, String n, long size, long mod) {
                String c = Fm.category(new File(n)) ;
                if ("document".equals(cat)) return Fm.CAT_DOC.equals(c) || Fm.CAT_TEXT.equals(c);
                if ("archive".equals(cat)) return Fm.CAT_ARCHIVE.equals(c) || Fm.CAT_APK.equals(c);
                if ("media".equals(cat)) return Fm.CAT_AUDIO.equals(c) || Fm.CAT_VIDEO.equals(c);
                if ("folder".equals(cat)) return new File(p).isDirectory();
                if ("all".equals(cat)) return true;
                return cat.equals(c);
            }
        };
    }

    private static final String BY_DATE = MediaStore.MediaColumns.DATE_MODIFIED + " DESC";

    private void libraries() {
        List<Act> a = new ArrayList<>();
        String[][] libs = {{"image", "Ảnh"}, {"audio", "Nhạc và âm thanh"}, {"video", "Video"},
                {"document", "Tài liệu và văn bản"}, {"archive", "Tệp nén và tệp cài đặt"}};
        for (final String[] l : libs) {
            a.add(new Act(l[1], new Runnable() {
                public void run() { queryFiles("Thư viện " + l[1], catFilter(l[0]), BY_DATE, Integer.MAX_VALUE); }
            }));
        }
        a.add(new Act("Gần đây, tệp sửa trong 7 ngày qua", new Runnable() {
            public void run() {
                final long since = System.currentTimeMillis() - 7L * 86400000L;
                queryFiles("Tệp gần đây", new Filter() {
                    public boolean ok(String p, String n, long size, long mod) { return mod >= since; }
                }, BY_DATE, Integer.MAX_VALUE);
            }
        }));
        a.add(new Act("Thư mục Tải xuống", new Runnable() {
            public void run() {
                File d = new File(Fm.internalRoot(), Environment.DIRECTORY_DOWNLOADS);
                if (d.isDirectory()) open(d, true, null, true);
                else say("Không tìm thấy thư mục Tải xuống");
            }
        }));
        showActs("Thư viện", a);
    }

    // ----- Tìm nâng cao -----

    private void advancedSearch() {
        final int request = searchGen;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText name = new EditText(this);
        name.setHint("Tên cần tìm, để trống là mọi tên");
        name.setSingleLine(true);
        box.addView(name);
        final String[] sizeNames = {"Mọi dung lượng", "Lớn hơn 1 MB", "Lớn hơn 10 MB", "Lớn hơn 100 MB", "Lớn hơn 1 GB", "Nhỏ hơn 100 KB"};
        final String[] dateNames = {"Mọi lúc", "Hôm nay", "7 ngày qua", "30 ngày qua", "Năm nay", "Cũ hơn 1 năm"};
        final int[] sel = {0, 0, 0};
        final Button type = button("", null), size = button("", null), date = button("", null);
        final Runnable upd = new Runnable() {
            public void run() {
                boolean folder = "folder".equals(CAT_KEYS[sel[0]]);
                if (folder) sel[1] = 0;
                size.setEnabled(!folder);
                type.setText("Loại: " + CAT_NAMES[sel[0]]);
                size.setText("Dung lượng: " + sizeNames[sel[1]]);
                date.setText("Ngày sửa: " + dateNames[sel[2]]);
            }
        };
        View.OnClickListener cyc = new View.OnClickListener() {
            public void onClick(View v) {
                int k = v == type ? 0 : v == size ? 1 : 2;
                int max = k == 0 ? CAT_NAMES.length : k == 1 ? sizeNames.length : dateNames.length;
                sel[k] = (sel[k] + 1) % max;
                upd.run();
                say(((Button) v).getText().toString());
            }
        };
        type.setOnClickListener(cyc);
        size.setOnClickListener(cyc);
        date.setOnClickListener(cyc);
        upd.run();
        box.addView(type);
        box.addView(size);
        box.addView(date);
        new AlertDialog.Builder(this).setTitle("Tìm nâng cao trong cả máy")
                .setMessage("Chạm đúp từng nút để đổi điều kiện.")
                .setView(box)
                .setPositiveButton("Tìm", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (request != searchGen || isHostDead()) return;
                        final String q = Fm.fold(name.getText().toString().trim());
                        final boolean folders = "folder".equals(CAT_KEYS[sel[0]]);
                        final Filter cat = catFilter(CAT_KEYS[sel[0]]);
                        final long[] sizes = {0, 1L << 20, 10L << 20, 100L << 20, 1L << 30};
                        final int si = sel[1], di = sel[2];
                        java.util.Calendar c = java.util.Calendar.getInstance();
                        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
                        c.set(java.util.Calendar.MINUTE, 0);
                        c.set(java.util.Calendar.SECOND, 0);
                        c.set(java.util.Calendar.MILLISECOND, 0);
                        final long today = c.getTimeInMillis();
                        c.set(java.util.Calendar.DAY_OF_YEAR, 1);
                        final long yearStart = c.getTimeInMillis();
                        final long now = System.currentTimeMillis();
                        queryFiles("Kết quả tìm nâng cao", new Filter() {
                            public boolean ok(String p, String n, long s, long m) {
                                if (q.length() > 0 && !Fm.fold(n).contains(q)) return false;
                                if (!cat.ok(p, n, s, m)) return false;
                                if (si == 5) {
                                    if (s >= 100 * 1024) return false;
                                } else if (si > 0 && s <= sizes[si]) return false;
                                switch (di) {
                                    case 1: return m >= today;
                                    case 2: return m >= now - 7L * 86400000L;
                                    case 3: return m >= now - 30L * 86400000L;
                                    case 4: return m >= yearStart;
                                    case 5: return m < now - 365L * 86400000L;
                                }
                                return true;
                            }
                        }, si >= 1 && si <= 4 ? MediaStore.MediaColumns.SIZE + " DESC" : BY_DATE,
                                Integer.MAX_VALUE, folders);
                    }
                })
                .setNegativeButton("Huỷ", null).show();
    }

    // ----- Tìm chữ bên trong tệp -----

    private volatile boolean contentRunning = false;

    private boolean skipSearchPath(File file) {
        String p = file.getAbsolutePath() + "/";
        return p.contains("/Android/data/") || p.contains("/Android/obb/")
                || isUserHidden(file) || java.nio.file.Files.isSymbolicLink(file.toPath());
    }

    private void stopContentSearch() {
        if (!contentRunning) return;
        cancelSearchWork();
        resumeLazyQuery();
        say("Đã dừng tìm chữ trong tệp");
    }

    private void contentSearchAsk() {
        if (contentRunning) {
            stopContentSearch();
            return;
        }
        final int request = searchGen;
        askText("Tìm chữ bên trong tệp", "Chữ cần tìm", "", false, new Input() {
            public void done(String q) {
                if (request != searchGen || isHostDead()) return;
                if (q.length() < 2) {
                    say("Hãy gõ ít nhất 2 ký tự");
                    return;
                }
                contentSearch(q);
            }
        });
    }

    private void contentSearch(final String q) {
        final int gen = beginSearchWork();
        final File scope = cur;
        contentRunning = true;
        say("Đang tìm " + q + " bên trong các tệp văn bản và Word trong " + Fm.folderTitle(this, cur)
                + ". Muốn dừng, mở Tùy chọn, chọn Tìm chữ bên trong tệp");
        background(new Runnable() {
            int seen = 0;
            long lastSay = System.currentTimeMillis();
            final List<File> found = new ArrayList<>();
            final Map<String, String> notes = new HashMap<>();
            final String lq = q.toLowerCase(), fq = Fm.fold(q);

            void walk(File dir, int depth) {
                if (depth > 64 || gen != searchGen || skipSearchPath(dir)) return;
                File[] l = dir.listFiles();
                if (l == null) return;
                for (File f : l) {
                    if (gen != searchGen) return;
                    if (f.getName().startsWith(".") || skipSearchPath(f)) continue;
                    if (f.isDirectory()) {
                        walk(f, depth + 1);
                        continue;
                    }
                    if (!f.isFile() || !f.canRead()) continue;
                    String cat = Fm.category(f), e = Fm.ext(f.getName());
                    boolean txt = Fm.CAT_TEXT.equals(cat);
                    boolean docx = "docx".equals(e);
                    if (!txt && !docx) continue;
                    seen++;
                    try {
                        String t = txt ? FmViewers.readText(f, FmViewers.MAX_READ) : FmViewers.docxText(f);
                        if (gen != searchGen) return;
                        String snip = snippet(t, lq, fq);
                        if (snip != null) {
                            found.add(f);
                            notes.put(f.getAbsolutePath(), "có đoạn: " + snip);
                        }
                    } catch (Throwable ignored) {
                    }
                    if (System.currentTimeMillis() - lastSay > 6000) {
                        lastSay = System.currentTimeMillis();
                        final String m = "Đã xem " + seen + " tệp, thấy " + found.size();
                        h.post(() -> {
                            if (gen == searchGen && contentRunning && !isHostDead()) say(m);
                        });
                    }
                }
            }

            public void run() {
                walk(scope, 0);
                if (gen != searchGen) return;
                h.post(new Runnable() {
                    public void run() {
                        if (gen != searchGen || !contentRunning || isHostDead()) return;
                        contentRunning = false;
                        showResultsWithNotes("Tệp có chữ " + q + ", " + found.size() + " tệp, đã xem " + seen + " tệp", found, null, notes);
                    }
                });
            }
        });
    }

    /** Đoạn chữ quanh chỗ tìm thấy (khoảng 60 ký tự), hoặc null. */
    private static String snippet(String t, String lq, String fq) {
        String low = t.toLowerCase();
        int i = low.indexOf(lq);
        String src = t;
        if (i < 0) {
            src = Fm.fold(t);
            i = src.indexOf(fq);
            if (i < 0) return null;
        }
        int a = Math.max(0, i - 25), b = Math.min(src.length(), i + lq.length() + 35);
        return src.substring(a, b).replaceAll("\\s+", " ").trim();
    }

    // =====================================================================
    //  DỌN DẸP BỘ NHỚ
    // =====================================================================

    private void cleanupMenu() {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Tệp lớn nhất trong máy", new Runnable() {
            public void run() {
                queryFiles("Tệp lớn nhất", new Filter() {
                    public boolean ok(String p, String n, long s, long m) { return s > 0; }
                }, MediaStore.MediaColumns.SIZE + " DESC", 100);
            }
        }));
        if (!resultsMode) {
            a.add(new Act("Thư mục lớn nhất trong " + Fm.folderTitle(this, cur), new Runnable() {
                public void run() { biggestFolders(); }
            }));
        }
        a.add(new Act("Tệp trùng nhau, giống hệt nhau về nội dung", new Runnable() {
            public void run() { duplicates(); }
        }));
        a.add(new Act("Tệp trong Tải xuống cũ hơn 90 ngày", new Runnable() {
            public void run() {
                final String dl = new File(Fm.internalRoot(), Environment.DIRECTORY_DOWNLOADS).getAbsolutePath() + "/";
                final long before = System.currentTimeMillis() - 90L * 86400000L;
                queryFiles("Tệp tải về cũ", new Filter() {
                    public boolean ok(String p, String n, long s, long m) { return p.startsWith(dl) && m < before; }
                }, MediaStore.MediaColumns.SIZE + " DESC", Integer.MAX_VALUE);
            }
        }));
        showActs("Dọn dẹp bộ nhớ. Kết quả hiện thành danh sách, dùng Chọn nhiều rồi Xoá để dọn", a);
    }

    private void biggestFolders() {
        final File dir = cur;
        final int gen = beginSearchWork();
        say("Đang tính dung lượng các thư mục trong " + Fm.folderTitle(this, dir));
        background(new Runnable() {
            public void run() {
                File[] l = dir.listFiles();
                final List<File> dirs = new ArrayList<>();
                final Map<String, Long> sizes = new HashMap<>();
                final Map<String, String> notes = new HashMap<>();
                if (l != null) {
                    for (File f : l) {
                        if (gen != searchGen) return;
                        if (!f.isDirectory()) continue;
                        long[] c = new long[2];
                        long s = Fm.folderSize(f, c, 0);
                        dirs.add(f);
                        sizes.put(f.getAbsolutePath(), s);
                        notes.put(f.getAbsolutePath(), "tổng " + Fm.size(s) + ", " + c[0] + " tệp");
                    }
                }
                Collections.sort(dirs, new Comparator<File>() {
                    public int compare(File a, File b) {
                        return Long.compare(sizes.get(b.getAbsolutePath()), sizes.get(a.getAbsolutePath()));
                    }
                });
                h.post(new Runnable() {
                    public void run() {
                        if (gen != searchGen) return;
                        showResultsWithNotes("Thư mục lớn nhất trong " + Fm.folderTitle(FileActivity.this, dir) + ", " + dirs.size() + " thư mục", dirs, null, notes);
                    }
                });
            }
        });
    }

    private void duplicates() {
        final int gen = beginSearchWork();
        final boolean dot = prefs.getBoolean("show_dot", false);
        say("Đang tìm tệp trùng nhau. Việc này có thể mất vài phút");
        background(new Runnable() {
            public void run() {
                Map<Long, List<String>> bySize = new HashMap<>();
                Cursor c = null;
                try {
                    c = getContentResolver().query(MediaStore.Files.getContentUri("external"),
                            new String[]{MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE},
                            MediaStore.MediaColumns.SIZE + " >= ?", new String[]{"10240"}, null);
                    while (gen == searchGen && c != null && c.moveToNext()) {
                        String p = c.getString(0);
                        if (p == null || (!dot && (p.contains("/.") || p.contains("/Android/data/")))) continue;
                        long s = c.getLong(1);
                        List<String> l = bySize.get(s);
                        if (l == null) bySize.put(s, l = new ArrayList<>());
                        l.add(p);
                    }
                } catch (Exception ignored) {
                } finally {
                    if (c != null) c.close();
                }
                final List<File> extra = new ArrayList<>();
                final Map<String, String> notes = new HashMap<>();
                long wasted = 0, lastSay = System.currentTimeMillis();
                int hashed = 0;
                for (Map.Entry<Long, List<String>> e : bySize.entrySet()) {
                    if (gen != searchGen) return;
                    if (e.getValue().size() < 2) continue;
                    Map<String, List<File>> byHash = new HashMap<>();
                    for (String p : e.getValue()) {
                        if (gen != searchGen) return;
                        File f = new File(p);
                        if (!f.isFile()) continue;
                        try {
                            String hsh = FmInfo.hash(f, "MD5");
                            hashed++;
                            List<File> l = byHash.get(hsh);
                            if (l == null) byHash.put(hsh, l = new ArrayList<>());
                            l.add(f);
                        } catch (Exception ignored) {
                        }
                        if (System.currentTimeMillis() - lastSay > 8000) {
                            lastSay = System.currentTimeMillis();
                            final String m = "Đã so " + hashed + " tệp, thấy " + extra.size() + " bản trùng";
                            h.post(new Runnable() {
                                public void run() { if (gen == searchGen && !isHostDead()) say(m); }
                            });
                        }
                    }
                    for (List<File> g : byHash.values()) {
                        if (g.size() < 2) continue;
                        Collections.sort(g, new Comparator<File>() {
                            public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
                        });
                        File orig = g.get(0);
                        for (int i = 1; i < g.size(); i++) {
                            extra.add(g.get(i));
                            wasted += g.get(i).length();
                            notes.put(g.get(i).getAbsolutePath(), "trùng với " + orig.getName() + " trong "
                                    + Fm.spokenPath(FileActivity.this, orig.getParentFile()));
                        }
                    }
                }
                final long w = wasted;
                h.post(new Runnable() {
                    public void run() {
                        if (gen != searchGen) return;
                        showResultsWithNotes("Tệp trùng nhau, " + extra.size() + " bản thừa, tổng " + Fm.size(w)
                                + ". Bản cũ nhất của mỗi nhóm không nằm trong danh sách", extra, null, notes);
                    }
                });
            }
        });
    }

    // =====================================================================
    //  XEM BÊN TRONG ZIP NHƯ MỘT THƯ MỤC
    // =====================================================================

    private void browseZip(final File zip, final String prefix, final String password) {
        final List<FmZip.Entry> entries;
        try {
            entries = FmZip.list(zip);
        } catch (Exception e) {
            say("Không đọc được tệp nén: " + e.getMessage());
            return;
        }
        final Map<String, Integer> dirCount = new java.util.TreeMap<>(java.text.Collator.getInstance(new java.util.Locale("vi")));
        final List<FmZip.Entry> files = new ArrayList<>();
        for (FmZip.Entry e : entries) {
            if (!e.name.startsWith(prefix) || e.name.equals(prefix)) continue;
            String rest = e.name.substring(prefix.length());
            int k = rest.indexOf('/');
            if (k >= 0) {
                String d = rest.substring(0, k);
                Integer n = dirCount.get(d);
                dirCount.put(d, (n == null ? 0 : n) + (k == rest.length() - 1 ? 0 : 1));
            } else files.add(e);
        }
        Collections.sort(files, new Comparator<FmZip.Entry>() {
            public int compare(FmZip.Entry a, FmZip.Entry b) { return a.name.compareToIgnoreCase(b.name); }
        });
        List<Act> a = new ArrayList<>();
        if (prefix.length() > 0) {
            final String up = prefix.substring(0, prefix.length() - 1).contains("/")
                    ? prefix.substring(0, prefix.substring(0, prefix.length() - 1).lastIndexOf('/') + 1) : "";
            a.add(new Act("Lên thư mục trên", new Runnable() {
                public void run() { browseZip(zip, up, password); }
            }));
        }
        a.add(new Act("Giải nén toàn bộ vào thư mục mới", new Runnable() {
            public void run() {
                if (password != null) unzip(zip, password);
                else unzip(zip);
            }
        }));
        if (!clip.isEmpty() && !FmZip.isEncrypted(zip)) {
            a.add(new Act("Sao chép " + clip.size() + " mục trong khay vào thư mục ZIP này", new Runnable() {
                public void run() { confirmAddToZip(new ArrayList<>(clip), zip, prefix); }
            }));
        }
        for (final Map.Entry<String, Integer> d : dirCount.entrySet()) {
            a.add(new Act(d.getKey() + ", thư mục", new Runnable() {
                public void run() { browseZip(zip, prefix + d.getKey() + "/", password); }
            }));
        }
        for (final FmZip.Entry e : files) {
            String n = e.name.substring(prefix.length());
            a.add(new Act(n + ", " + Fm.typeName(new File(n)).toLowerCase() + ", " + Fm.size(e.usize)
                    + (e.encrypted() ? ", có mật khẩu" : ""), new Runnable() {
                public void run() { zipEntryMenu(zip, e, prefix, password); }
            }));
        }
        String where = prefix.length() == 0 ? "" : " › " + prefix.substring(0, prefix.length() - 1).replace("/", " › ");
        showActs(zip.getName() + where + ", " + (dirCount.size() + files.size()) + " mục", a);
    }

    private void zipEntryMenu(final File zip, final FmZip.Entry e, final String prefix, final String password) {
        final String name = e.name.substring(e.name.lastIndexOf('/') + 1);
        showActs(name, list(
                new Act("Mở", new Runnable() {
                    public void run() { zipExtractEntry(zip, e, prefix, password, true); }
                }),
                new Act("Giải nén tệp này vào " + Fm.folderTitle(this, cur), new Runnable() {
                    public void run() { zipExtractEntry(zip, e, prefix, password, false); }
                }),
                new Act("Quay lại danh sách trong ZIP", new Runnable() {
                    public void run() { browseZip(zip, prefix, password); }
                })));
    }

    private void zipExtractEntry(final File zip, final FmZip.Entry e, final String prefix, final String password, final boolean open) {
        if (e.encrypted() && password == null) {
            askPassword("Mật khẩu của " + zip.getName(), false, new Input() {
                public void done(String pw) { zipExtractEntry(zip, e, prefix, pw, open); }
            });
            return;
        }
        final String name = e.name.substring(e.name.lastIndexOf('/') + 1);
        final File dest = Fm.unique(open ? new File(getCacheDir(), "xem_zip") : cur, name);
        say(open && !"apk".equals(Fm.ext(name)) ? "Đang mở " + name : "Đang giải nén " + name);
        background(new Runnable() {
            public void run() {
                String err = null;
                try {
                    FmZip.extractOne(zip, e, password, dest);
                } catch (FmZip.WrongPassword wp) {
                    err = "wrong";
                } catch (Exception ex) {
                    err = ex.getMessage() != null ? ex.getMessage() : name;
                }
                final String fe = err;
                h.post(new Runnable() {
                    public void run() {
                        if ("wrong".equals(fe)) {
                            beep(TONE_ERR);
                            askPassword("Sai mật khẩu. Nhập lại mật khẩu của " + zip.getName(), false, new Input() {
                                public void done(String pw) { zipExtractEntry(zip, e, prefix, pw, open); }
                            });
                            return;
                        }
                        if (fe != null) {
                            say("Không giải nén được: " + fe);
                            return;
                        }
                        if (open) openFile(dest);
                        else {
                            lastFocusName = dest.getName();
                            reload(true);
                            say("Đã giải nén " + dest.getName() + " vào " + Fm.folderTitle(FileActivity.this, cur));
                        }
                    }
                });
            }
        });
    }

    // =====================================================================
    //  GIAI ĐOẠN 3: LỐI TẮT CHO MÀN HÌNH CHÍNH, CHÉP QUA WI-FI
    // =====================================================================

    private Intent shortcutIntent(String path, String action) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setClassName(getPackageName(), "com.google.android.accessibility.talkback.appstore.PluginAppActivity");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra("meridian_plugin_id", FmUri.PLUGIN_ID);
        if (path != null) i.putExtra("path", path);
        if (action != null) i.putExtra("action", action);
        return i;
    }

    private android.content.pm.ShortcutInfo shortcut(String id, String shortLabel, String longLabel, Intent intent, int rank) {
        String sl = shortLabel.length() > 24 ? shortLabel.substring(0, 24) : shortLabel;
        android.content.pm.ShortcutInfo.Builder b = new android.content.pm.ShortcutInfo.Builder(this, id)
                .setShortLabel(sl).setLongLabel(longLabel).setIntent(intent).setRank(rank);
        try {
            b.setIcon(android.graphics.drawable.Icon.createWithResource(this, getApplicationInfo().icon));
        } catch (Exception ignored) {
        }
        return b.build();
    }

    /**
     * Lối tắt hiện trong menu Thao tác của biểu tượng Quản lý tệp ở màn hình chính
     * (Meridian Launcher đọc được): các thư mục đã ghim, Tệp gần đây, Tìm tệp, Chép qua Wi-Fi.
     */
    private void updateShortcuts() {
        // Không gọi ShortcutManager.setDynamicShortcuts() trong chế độ plugin để tránh ghi đè lối tắt của trình đọc màn hình Meridian.
        // Lối tắt nhanh được tích hợp qua FileManagerQuickCommand và pinToHome().
    }

    /** Xin màn hình chính (Meridian Launcher hoặc launcher khác) đặt lối tắt mở thẳng thư mục hoặc tệp riêng lẻ. */
    private void pinToHome(File target) {
        if (Build.VERSION.SDK_INT < 26) {
            say("Máy này chưa hỗ trợ đặt lối tắt ra màn hình chính");
            return;
        }
        try {
            android.content.pm.ShortcutManager sm = (android.content.pm.ShortcutManager) getSystemService(SHORTCUT_SERVICE);
            if (!sm.isRequestPinShortcutSupported()) {
                say("Màn hình chính đang dùng không nhận lối tắt");
                return;
            }
            boolean isDir = target.isDirectory();
            String name = isDir ? Fm.folderTitle(this, target) : target.getName();
            Intent si;
            if (isDir) {
                si = shortcutIntent(target.getAbsolutePath(), null);
            } else {
                String parent = target.getParentFile() != null ? target.getParentFile().getAbsolutePath() : Fm.internalRoot().getAbsolutePath();
                si = shortcutIntent(parent, "open_file");
                si.putExtra("focus_name", target.getName());
                si.putExtra("file_path", target.getAbsolutePath());
            }
            sm.requestPinShortcut(shortcut("home_" + Math.abs(target.getAbsolutePath().hashCode()), name,
                    (isDir ? "Mở thư mục " : "Mở tệp ") + name, si, 0), null);
            say("Đã gửi lối tắt " + name + " ra màn hình chính");
        } catch (Exception e) {
            say("Không đặt được lối tắt: " + e.getMessage());
        }
    }

    private int wifiTries = 0;

    private void wifiDialog() {
        if (!WifiShareService.running(this)) {
            if (!ReaderAccess.allow(host)) { wifiTries = 0; return; }
            if (wifiTries == 0) {
                if (WifiShareService.localIp() == null) {
                    say("Điện thoại chưa kết nối Wi-Fi. Hãy kết nối cùng mạng Wi-Fi với máy tính, hoặc bật điểm phát sóng, rồi thử lại");
                    return;
                }
                WifiShareService.start(this, cur);
                say("Đang mở chép qua Wi-Fi");
            }
            if (++wifiTries > 8) {
                wifiTries = 0;
                say("Không mở được chép qua Wi-Fi. Xem Nhật ký sự cố");
                return;
            }
            h.postDelayed(new Runnable() {
                public void run() { wifiDialog(); }
            }, 400);
            return;
        }
        wifiTries = 0;
        final String url = WifiShareService.url(this);
        String msg = "Trên máy tính dùng cùng mạng Wi-Fi, mở trình duyệt và gõ địa chỉ:\n\n" + url
                + "\n\nĐọc từng phần: " + WifiShareService.spoken(this)
                + "\n\nTrang web cho phép xem thư mục, tải tệp về máy tính, tải cả thư mục dạng ZIP, "
                + "gửi tệp từ máy tính lên điện thoại và tạo thư mục. Tệp gửi lên sẽ vào thư mục đang mở trên trang web. "
                + "Nhớ dừng khi xong để tiết kiệm pin.";
        new AlertDialog.Builder(this).setTitle("Chép tệp qua Wi-Fi đang mở").setMessage(msg)
                .setPositiveButton("Sao chép địa chỉ", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { copyText(url, "Đã sao chép địa chỉ"); }
                })
                .setNeutralButton("Dừng chép qua Wi-Fi", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        WifiShareService.stop(FileActivity.this);
                        say("Đã dừng chép qua Wi-Fi");
                    }
                })
                .setNegativeButton("Đóng", null).show();
    }

    // =====================================================================
    //  GIẢI NÉN NHIỀU ĐỊNH DẠNG, APK PHÂN MẢNH
    // =====================================================================

    private void extractArchive(File f, String password) {
        String lib = FmArchive.missingLibrary(FmArchive.kind(f.getName()));
        if (lib != null) {
            say(FmArchive.libraryHelp(lib));
            return;
        }
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.EXTRACT;
        j.title = "Giải nén " + f.getName();
        j.sources.add(f);
        j.dest = Fm.unique(f.getParentFile(), FmArchive.baseName(f.getName()));
        j.password = password;
        startJob(j);
    }

    private List<Act> splitApkActs(final File f) {
        List<Act> a = new ArrayList<>();
        a.add(new Act("Cài đặt", new Runnable() {
            public void run() { installSplit(list(f)); }
        }));
        a.add(new Act("Hợp nhất thành một tệp APK", new Runnable() {
            public void run() { mergeApk(f); }
        }));
        a.add(new Act("Xem các mảnh bên trong", new Runnable() {
            public void run() { browseZip(f, "", null); }
        }));
        return a;
    }

    private void installSplit(final List<File> files) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            say("Hãy bật Cho phép cài ứng dụng từ nguồn này, rồi nhấn Quay lại và thử lại");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
            return;
        }
        say("Đang chuẩn bị cài, vui lòng chờ");
        background(new Runnable() {
            public void run() {
                final String err = FmApk.install(host, files);
                h.post(new Runnable() {
                    public void run() {
                        if (err != null) {
                            beep(TONE_ERR);
                            say(err);
                        }
                    }
                });
            }
        });
    }

    /** Kết quả cài từ Android gửi về. */
    private void installStatus(Intent i) {
        int st = i.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999);
        String note = i.getStringExtra("note");
        if (st == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(confirm);
                } catch (Exception e) {
                    say("Không mở được hộp xác nhận cài đặt");
                }
            }
            return;
        }
        if (st == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
            beep(TONE_DONE);
            say("Đã cài xong" + (note != null && note.length() > 0 ? ". " + note : ""));
            return;
        }
        String msg = i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE);
        beep(TONE_ERR);
        String why = st == android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED ? "đã huỷ"
                : st == android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT ? "xung đột với ứng dụng đang có, có thể khác chữ ký"
                : st == android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ? "ứng dụng không hợp với máy này"
                : st == android.content.pm.PackageInstaller.STATUS_FAILURE_STORAGE ? "không đủ chỗ trống"
                : st == android.content.pm.PackageInstaller.STATUS_FAILURE_INVALID ? "tệp không hợp lệ"
                : st == android.content.pm.PackageInstaller.STATUS_FAILURE_BLOCKED ? "bị chặn" : "lỗi";
        say("Cài không thành công, " + why);
        if (msg != null) FmLog.log(this, "Cài APK", msg, false);
    }

    private void mergeApk(final File f) {
        String miss = FmApk.mergeMissing();
        if (miss != null) {
            say("Thiếu thư viện hợp nhất APK (" + miss + ") trong gói plugin");
            return;
        }
        String base = f.getName().replaceAll("(?i)\\.(apks|xapk|apkm)$", "");
        askText("Tên tệp APK sau khi hợp nhất", "Tên tệp", base + "_hop_nhat.apk", true, new Input() {
            public void done(String n) {
                if (!n.toLowerCase().endsWith(".apk")) n += ".apk";
                if (!Fm.validName(n)) {
                    say("Tên không hợp lệ");
                    return;
                }
                FileOps.Job j = new FileOps.Job();
                j.type = FileOps.MERGE_APK;
                j.title = "Hợp nhất " + f.getName();
                j.sources.add(f);
                j.dest = Fm.unique(f.getParentFile(), n);
                startJob(j);
            }
        });
    }

    // =====================================================================
    //  BÀN PHÍM (bàn phím Bluetooth hoặc cắm cáp), phím tắt như Windows
    // =====================================================================

    private File focusedFile() {
        int p = list.getSelectedItemPosition();
        if (p >= 0 && p < shown.size()) return shown.get(p);
        if (lastFocusPath != null) for (File f : shown) if (f.getAbsolutePath().equals(lastFocusPath)) return f;
        if (lastFocusName != null) for (File f : shown) if (f.getName().equals(lastFocusName)) return f;
        return null;
    }

    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (currentTab != TAB_FILES || e == null || e.getAction() != KeyEvent.ACTION_DOWN || searchEd.hasFocus()) return false;
        cancelFileFocusRestore();
        int k = keyCode;
        boolean ctrl = e.isCtrlPressed(), alt = e.isAltPressed();
        File f = focusedFile();
        List<File> targets = selectMode && !selected.isEmpty() ? selectedFiles() : (f != null ? list(f) : new ArrayList<File>());
        if (ctrl && k == KeyEvent.KEYCODE_C && !targets.isEmpty()) { setClip(targets, false); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_X && !targets.isEmpty()) { setClip(targets, true); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_V) { paste(cur); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_A) {
            selectMode = true;
            for (File x : shown) selected.add(x.getAbsolutePath());
            updateBars();
            adapter.notifyDataSetChanged();
            say("Đã chọn " + selected.size() + " mục");
            return true;
        }
        if (ctrl && k == KeyEvent.KEYCODE_Z) { doUndo(); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_F) { toggleSearch(true); return true; }
        if (ctrl && e.isShiftPressed() && k == KeyEvent.KEYCODE_N) { newItem(true); return true; }
        if (k == KeyEvent.KEYCODE_FORWARD_DEL && !targets.isEmpty()) {
            if (e.isShiftPressed()) deleteForever(targets);
            else confirmDelete(targets);
            return true;
        }
        if (k == KeyEvent.KEYCODE_F2 && f != null) { rename(f); return true; }
        if (alt && k == KeyEvent.KEYCODE_ENTER && f != null) { properties(f); return true; }
        if (alt && k == KeyEvent.KEYCODE_DPAD_LEFT) { historyBack(); return true; }
        if (alt && k == KeyEvent.KEYCODE_DPAD_RIGHT) { historyForward(); return true; }
        if (alt && k == KeyEvent.KEYCODE_DPAD_UP) { goUp(); return true; }
        if (k == KeyEvent.KEYCODE_DEL) { goUp(); return true; }
        if (k == KeyEvent.KEYCODE_F5) { reload(true); say("Đã làm mới"); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_T) { newTab(cur); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_W) { closeTab(); return true; }
        if (ctrl && k == KeyEvent.KEYCODE_TAB) { switchTab(e.isShiftPressed() ? -1 : 1); return true; }
        if (!ctrl && !alt && e.getUnicodeChar() > 32 && Character.isLetterOrDigit(e.getUnicodeChar())) {
            typeAhead((char) e.getUnicodeChar());
            return true;
        }
        if (k == KeyEvent.KEYCODE_MENU || (e.isShiftPressed() && k == KeyEvent.KEYCODE_F10)) {
            if (f != null) showActs(f.getName(), itemActs(f));
            else showMenu();
            return true;
        }
        return false;
    }

    // =====================================================================
    //  GIAI ĐOẠN 1: TRÌNH ĐỌC PDF / EPUB & TRÌNH XEM BẢNG CSV / XLSX
    // =====================================================================

    private void openPdfEpubMenu(final File f) {
        final boolean isPdf = FmDocumentReader.isPdf(f);
        final String unit = isPdf ? "trang" : "chương";
        final int saved = FmDocumentReader.getSavedPosition(this, f);
        List<Act> acts = new ArrayList<>();
        acts.add(new Act(saved > 0
                ? ("Đọc tiếp " + unit + " " + (saved + 1) + " trong Trình soạn thảo Meridian")
                : ("Đọc từ " + unit + " 1 trong Trình soạn thảo Meridian"),
                new Runnable() { public void run() { openPdfEpubPageInEditor(f, saved, true); } }));
        acts.add(new Act("Nhảy tới " + unit + " bất kỳ...", new Runnable() {
            public void run() { jumpPdfEpubPosition(f); }
        }));
        acts.add(new Act("Đọc toàn bộ trong Trình soạn thảo Meridian", new Runnable() {
            public void run() { openFullPdfEpubInEditor(f); }
        }));
        try {
            if (docBaoReady()) {
                acts.add(new Act("Mở bằng Đọc Báo (nghe hoặc xuất âm thanh)", new Runnable() {
                    public void run() { openPdfEpubInDocBao(f); }
                }));
            } else if (PluginHostBridge.getInstalledPluginIds(this).contains("meridian_docbao")) {
                acts.add(new Act("Cần cập nhật Đọc Báo", () -> say("Cập nhật Đọc Báo trong Kho để mở tài liệu này.")));
            }
        } catch (Throwable ignored) {}
        acts.add(new Act("Xuất toàn bộ sang tệp văn bản (.txt)", new Runnable() {
            public void run() { exportPdfEpubToTxt(f); }
        }));
        acts.add(new Act("Mở bằng ứng dụng khác", new Runnable() {
            public void run() { openExternal(f, true); }
        }));
        showActs(f.getName(), acts);
    }

    private void openPdfEpubPageInEditor(final File f, final int zeroBasedIndex, final boolean allowOcr) {
        final boolean isPdf = FmDocumentReader.isPdf(f);
        final String unit = isPdf ? "trang" : "chương";
        say("Đang đọc " + unit + " " + (zeroBasedIndex + 1) + " của " + f.getName());
        background(new Runnable() {
            public void run() {
                String title;
                String body;
                int clamped = zeroBasedIndex;
                if (isPdf) {
                    int total = FmDocumentReader.pdfPageCount(f);
                    if (total <= 0) {
                        h.post(new Runnable() { public void run() { say("Không đọc được tệp PDF này"); } });
                        return;
                    }
                    clamped = Math.max(0, Math.min(zeroBasedIndex, total - 1));
                    body = FmDocumentReader.extractPdfPageText(FileActivity.this, f, clamped, allowOcr);
                    title = f.getName() + " — Trang " + (clamped + 1) + "/" + total;
                } else {
                    List<FmDocumentReader.Chapter> chs = FmDocumentReader.listEpubChapters(f);
                    if (chs.isEmpty()) {
                        h.post(new Runnable() { public void run() { say("Không đọc được danh sách chương của tệp EPUB"); } });
                        return;
                    }
                    clamped = Math.max(0, Math.min(zeroBasedIndex, chs.size() - 1));
                    FmDocumentReader.Chapter ch = chs.get(clamped);
                    body = FmDocumentReader.extractEpubChapterText(f, ch);
                    title = f.getName() + " — Chương " + (clamped + 1) + "/" + chs.size() + ": " + ch.title;
                }
                FmDocumentReader.savePosition(FileActivity.this, f, clamped);
                final String finalTitle = title;
                final String finalBody = body;
                h.post(new Runnable() {
                    public void run() {
                        adapter.notifyDataSetChanged();
                        if (finalBody == null || finalBody.trim().isEmpty()) {
                            beep(TONE_ERR);
                            say("Trang này trống hoặc chưa nhận dạng được chữ");
                            return;
                        }
                        beep(TONE_DONE);
                        if (!PluginHostBridge.openTextInEditor(host, finalTitle, finalBody)) {
                            copyText(finalBody, "Đã chép nội dung vào bảng nhớ tạm");
                        }
                    }
                });
            }
        });
    }

    private void jumpPdfEpubPosition(final File f) {
        final boolean isPdf = FmDocumentReader.isPdf(f);
        background(new Runnable() {
            public void run() {
                if (isPdf) {
                    final int total = FmDocumentReader.pdfPageCount(f);
                    final int saved = FmDocumentReader.getSavedPosition(FileActivity.this, f);
                    h.post(new Runnable() {
                        public void run() {
                            if (total <= 0) { say("Không đọc được số trang PDF"); return; }
                            askText("Nhảy tới trang (1 đến " + total + ")", "Nhập số trang", String.valueOf(saved + 1), true, new Input() {
                                public void done(String val) {
                                    try {
                                        int p = Integer.parseInt(val.trim());
                                        if (p < 1 || p > total) { say("Số trang phải từ 1 đến " + total); return; }
                                        openPdfEpubPageInEditor(f, p - 1, true);
                                    } catch (Exception e) {
                                        say("Hãy nhập một số trang hợp lệ");
                                    }
                                }
                            });
                        }
                    });
                } else {
                    final List<FmDocumentReader.Chapter> chs = FmDocumentReader.listEpubChapters(f);
                    h.post(new Runnable() {
                        public void run() {
                            if (chs.isEmpty()) { say("Không tìm thấy chương nào trong EPUB"); return; }
                            List<Act> acts = new ArrayList<>();
                            for (final FmDocumentReader.Chapter ch : chs) {
                                acts.add(new Act("Chương " + (ch.index + 1) + ": " + ch.title, new Runnable() {
                                    public void run() { openPdfEpubPageInEditor(f, ch.index, false); }
                                }));
                            }
                            showActs("Chọn chương (" + chs.size() + " chương)", acts);
                        }
                    });
                }
            }
        });
    }

    private boolean musicReady() {
        try {
            return PluginManager.isInstalled(this, "meridian_music");
        } catch (LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    private void openMediaInMeridianMusic(File f) {
        if (f == null || !f.exists()) {
            say("Không tìm thấy tệp để phát.");
            return;
        }
        Bundle extras = new Bundle();
        extras.putString("music.open_path", f.getAbsolutePath());
        try {
            if (PluginHostBridge.launchProxyActivity(
                    FileActivity.this,
                    "meridian_music",
                    "com.ngocnhi.meridianmusic.MusicActivity",
                    extras,
                    false)) {
                return;
            }
        } catch (LinkageError | RuntimeException unavailable) {}
        say("Không mở được Meridian Music. Hãy thử lại.");
    }

    private void openPathsInMeridianMusic(ArrayList<String> paths, String title, boolean queueAdd) {
        if (paths == null || paths.isEmpty()) {
            say("Không có tệp âm thanh nào để phát.");
            return;
        }
        Bundle extras = new Bundle();
        extras.putStringArrayList("music.open_paths", paths);
        if (title != null && !title.isEmpty()) extras.putString("music.open_title", title);
        if (queueAdd) extras.putBoolean("music.queue_add", true);
        extras.putString("music.tab", "now");
        try {
            if (PluginHostBridge.launchProxyActivity(
                    FileActivity.this,
                    "meridian_music",
                    "com.ngocnhi.meridianmusic.MusicActivity",
                    extras,
                    false)) {
                return;
            }
        } catch (LinkageError | RuntimeException unavailable) {}
        say("Không mở được Meridian Music. Hãy thử lại.");
    }

    private ArrayList<String> audioPathsInDir(File dir) {
        ArrayList<String> out = new ArrayList<>();
        if (dir == null || !dir.isDirectory()) return out;
        File[] children = dir.listFiles();
        if (children == null) return out;
        java.util.Arrays.sort(children, new java.util.Comparator<File>() {
            public int compare(File a, File b) { return a.getName().compareToIgnoreCase(b.getName()); }
        });
        for (File c : children) {
            if (c != null && c.isFile() && Fm.CAT_AUDIO.equals(Fm.category(c))) {
                out.add(c.getAbsolutePath());
            }
        }
        return out;
    }

    private String meridianMusicSpokenHint(String path) {
        if (path == null || path.isEmpty() || !musicReady()) return null;
        try {
            android.content.SharedPreferences mp = getSharedPreferences("meridian_music", MODE_PRIVATE);
            StringBuilder sb = new StringBuilder();
            long pos = new org.json.JSONObject(mp.getString("resume", "{}")).optLong(path, 0L);
            if (pos >= 1000L) {
                long mins = pos / 60000L;
                long secs = (pos / 1000L) % 60L;
                sb.append("đang nghe dở ").append(mins > 0 ? (mins + " phút " + secs + " giây") : (secs + " giây"));
            }
            org.json.JSONArray marks = new org.json.JSONArray(mp.getString("audio_marks_" + path, "[]"));
            if (marks.length() > 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append("có ").append(marks.length()).append(" dấu trang");
            }
            return sb.length() > 0 ? sb.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean docBaoReady() {
        try {
            return PluginManager.installedVersion(this, "meridian_docbao") >= 5
                    && PluginManager.isInstalled(this, "meridian_docbao");
        } catch (LinkageError | RuntimeException unavailable) { return false; }
    }

    // Only send selected text to the explicit in-app reader; never expose a file path or URI.
    static final int DOCBAO_LIMIT = 24000;
    static String textForDocBao(Context context, File file) throws java.io.IOException {
        boolean pdf = FmDocumentReader.isPdf(file);
        if (!pdf && !FmDocumentReader.isEpub(file)) throw new java.io.IOException();
        List<FmDocumentReader.Chapter> chapters = pdf ? null : FmDocumentReader.listEpubChapters(file);
        int count = pdf ? FmDocumentReader.pdfPageCount(file) : chapters.size();
        if (count > (pdf ? 40 : 100)) throw new IllegalArgumentException();
        StringBuilder body = new StringBuilder();
        try (java.util.zip.ZipFile zip = pdf ? null : new java.util.zip.ZipFile(file)) {
            for (int i = 0; i < count; i++) {
                if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                if (!pdf) {
                    java.util.zip.ZipEntry item = zip.getEntry(chapters.get(i).entryPath);
                    if (item == null) throw new java.io.IOException();
                    if (item.getSize() < 0 || item.getSize() > 512 * 1024) throw new IllegalArgumentException();
                }
                String part = pdf ? FmDocumentReader.extractPdfPageText(context, file, i, true)
                        : FmDocumentReader.extractEpubChapterText(file, chapters.get(i));
                if (part == null || part.trim().isEmpty()) continue;
                if (body.length() + part.length() + (body.length() == 0 ? 0 : 2) > DOCBAO_LIMIT)
                    throw new IllegalArgumentException();
                if (body.length() > 0) body.append((char)10).append((char)10);
                body.append(part.trim());
            }
        }
        if (body.length() == 0) throw new java.io.IOException();
        return body.toString();
    }

    private void openPdfEpubInDocBao(final File f) {
        if (!ReaderAccess.allow(host)) return;
        if (!docBaoReady()) { say("Cần cập nhật Đọc Báo trong Kho."); return; }
        say("Đang trích văn bản để mở trong Đọc Báo.");
        background(() -> {
            final String text;
            try {
                text = textForDocBao(FileActivity.this, f);
            } catch (IllegalArgumentException tooLarge) {
                h.post(() -> say("Tài liệu quá dài. Giới hạn 24.000 ký tự, 40 trang PDF hoặc 100 chương EPUB. Hãy mở từng phần trong Trình soạn thảo."));
                return;
            } catch (Exception unavailable) {
                h.post(() -> say("Không trích được văn bản. Hãy mở từng trang hoặc chương."));
                return;
            }
            h.post(() -> {
                if (!docBaoReady()) { say("Cần cập nhật Đọc Báo trong Kho."); return; }
                Bundle extras = new Bundle();
                extras.putString("docbao.screen", "com.audiobook.blind.DocBaoActivity");
                extras.putString("docbao.custom_title", f.getName().length() <= 160 ? f.getName() : "Tài liệu");
                extras.putString("docbao.custom_text", text);
                try {
                    if (PluginHostBridge.launchProxyActivity(FileActivity.this, "meridian_docbao",
                            "com.audiobook.blind.DocBaoRouterActivity", extras, false)) return;
                } catch (LinkageError | RuntimeException unavailable) { }
                say("Không mở được Đọc Báo. Hãy thử lại.");
            });
        });
    }

    private void openFullPdfEpubInEditor(final File f) {
        say("Đang trích toàn bộ nội dung " + f.getName());
        background(new Runnable() {
            public void run() {
                final String text = FmDocumentReader.isPdf(f)
                        ? FmDocumentReader.extractFullPdfText(FileActivity.this, f, true, 40)
                        : FmDocumentReader.extractFullEpubText(f, 100);
                h.post(new Runnable() {
                    public void run() {
                        if (text == null || text.trim().isEmpty()) {
                            beep(TONE_ERR);
                            say("Không trích được văn bản từ " + f.getName());
                            return;
                        }
                        beep(TONE_DONE);
                        if (!PluginHostBridge.openTextInEditor(host, f.getName(), text)) {
                            copyText(text, "Đã chép văn bản vào bảng nhớ tạm");
                        }
                    }
                });
            }
        });
    }

    private void exportPdfEpubToTxt(final File f) {
        say("Đang xuất " + f.getName() + " sang tệp văn bản");
        background(new Runnable() {
            public void run() {
                try {
                    String text = FmDocumentReader.isPdf(f)
                            ? FmDocumentReader.extractFullPdfText(FileActivity.this, f, true, 60)
                            : FmDocumentReader.extractFullEpubText(f, 200);
                    if (text == null || text.trim().isEmpty()) {
                        h.post(new Runnable() { public void run() { beep(TONE_ERR); say("Không có nội dung để xuất"); } });
                        return;
                    }
                    final File out = FmDocumentReader.exportToTxt(f, text);
                    h.post(new Runnable() {
                        public void run() {
                            pendingFocus = out.getName();
                            beep(TONE_DONE);
                            reload(false);
                            say("Đã xuất toàn bộ sang " + out.getName());
                        }
                    });
                } catch (final Exception e) {
                    h.post(new Runnable() { public void run() { beep(TONE_ERR); say("Không xuất được: " + e.getMessage()); } });
                }
            }
        });
    }

    private void openTableInEditor(final File f, final String searchQuery) {
        if (FmTableReader.isXlsx(f)) {
            say("Đang đọc danh sách trang tính của " + f.getName());
            background(new Runnable() {
                public void run() {
                    final List<FmTableReader.SheetInfo> sheets = FmTableReader.listXlsxSheets(f);
                    h.post(new Runnable() {
                        public void run() {
                            if (sheets.isEmpty()) {
                                beep(TONE_ERR);
                                say("Không đọc được bảng tính " + f.getName());
                            } else if (sheets.size() == 1) {
                                openXlsxSheetInEditor(f, sheets.get(0), searchQuery);
                            } else {
                                List<Act> acts = new ArrayList<>();
                                for (final FmTableReader.SheetInfo sh : sheets) {
                                    acts.add(new Act("Trang tính " + (sh.index + 1) + ": " + sh.name, new Runnable() {
                                        public void run() { openXlsxSheetInEditor(f, sh, searchQuery); }
                                    }));
                                }
                                showActs("Chọn trang tính trong " + f.getName(), acts);
                            }
                        }
                    });
                }
            });
        } else {
            say("Đang đọc bảng " + f.getName());
            background(new Runnable() {
                public void run() {
                    final String text = FmTableReader.readTableText(f, 0, searchQuery, 2000);
                    h.post(new Runnable() {
                        public void run() {
                            if (text == null || text.trim().isEmpty()) {
                                beep(TONE_ERR);
                                say("Bảng tính trống hoặc không đọc được");
                                return;
                            }
                            beep(TONE_DONE);
                            String title = searchQuery == null ? f.getName() : ("Tìm \"" + searchQuery + "\" — " + f.getName());
                            if (!PluginHostBridge.openTextInEditor(host, title, text)) {
                                copyText(text, "Đã chép nội dung bảng vào bảng nhớ tạm");
                            }
                        }
                    });
                }
            });
        }
    }

    private void openXlsxSheetInEditor(final File f, final FmTableReader.SheetInfo sh, final String searchQuery) {
        say("Đang đọc trang tính " + sh.name);
        background(new Runnable() {
            public void run() {
                List<List<String>> rows = FmTableReader.parseXlsxSheet(f, sh, 2000);
                final String text = FmTableReader.formatForEditor(f.getName(), sh.name, rows, searchQuery);
                h.post(new Runnable() {
                    public void run() {
                        beep(TONE_DONE);
                        String title = f.getName() + " — " + sh.name;
                        if (!PluginHostBridge.openTextInEditor(host, title, text)) {
                            copyText(text, "Đã chép nội dung bảng vào bảng nhớ tạm");
                        }
                    }
                });
            }
        });
    }

    private void searchInTable(final File f) {
        askText("Tìm dữ liệu trong " + f.getName(), "Nhập từ khóa cần tìm trong bảng", "", false, new Input() {
            public void done(String q) {
                if (q == null || q.trim().isEmpty()) return;
                openTableInEditor(f, q.trim());
            }
        });
    }

    private void exportTableToTxt(final File f) {
        say("Đang xuất bảng " + f.getName() + " sang tệp văn bản");
        background(new Runnable() {
            public void run() {
                try {
                    String text = FmTableReader.readTableText(f, 0, null, 3000);
                    final File out = FmDocumentReader.exportToTxt(f, text);
                    h.post(new Runnable() {
                        public void run() {
                            pendingFocus = out.getName();
                            beep(TONE_DONE);
                            reload(false);
                            say("Đã xuất bảng sang " + out.getName());
                        }
                    });
                } catch (final Exception e) {
                    h.post(new Runnable() { public void run() { beep(TONE_ERR); say("Không xuất được bảng: " + e.getMessage()); } });
                }
            }
        });
    }

    // =====================================================================
    //  GIAI ĐOẠN 2: KHAY SAO CHÉP / CẮT CỘNG DỒN NHIỀU THƯ MỤC & ĐẨY MÃ QR
    // =====================================================================

    private void appendClip(List<File> files, boolean move) {
        if (files == null || files.isEmpty()) return;
        if (clip.isEmpty()) {
            setClip(files, move);
            return;
        }
        int added = 0;
        for (File f : files) {
            String cp = Fm.canon(f);
            boolean exists = false;
            for (File c : clip) {
                if (Fm.canon(c).equals(cp)) { exists = true; break; }
            }
            if (!exists) {
                clip.add(f);
                added++;
            }
        }
        updateBars();
        adapter.notifyDataSetChanged();
        say("Đã thêm " + added + " mục vào khay " + (clipMove ? "cắt" : "sao chép")
                + ". Tổng cộng " + clip.size() + " mục đang chờ");
    }

    private void showClipTrayDialog() {
        if (clip.isEmpty()) {
            say("Khay chờ đang trống");
            return;
        }
        List<Act> acts = new ArrayList<>();
        for (int i = 0; i < clip.size(); i++) {
            final File item = clip.get(i);
            String parentName = item.getParentFile() != null ? item.getParentFile().getName() : "";
            acts.add(new Act("Bỏ khỏi khay: " + item.getName() + " (từ " + parentName + ")", new Runnable() {
                public void run() {
                    clip.remove(item);
                    updateBars();
                    adapter.notifyDataSetChanged();
                    say("Đã bỏ " + item.getName() + " khỏi khay. Còn " + clip.size() + " mục");
                }
            }));
        }
        acts.add(new Act("Xóa toàn bộ khay chờ", new Runnable() {
            public void run() {
                clip.clear();
                updateBars();
                adapter.notifyDataSetChanged();
                say("Đã xóa sạch khay chờ");
            }
        }));
        showActs((clipMove ? "Khay cắt (" : "Khay sao chép (") + clip.size() + " mục)", acts);
    }

    private void promptPushQrToLauncher(final File imgFile, String suggested) {
        if (!ReaderAccess.allow(host)) return;
        String defName = (suggested != null && !suggested.trim().isEmpty())
                ? suggested.trim() : imgFile.getName();
        int dot = defName.lastIndexOf('.');
        if (dot > 0 && suggested == null) defName = defName.substring(0, dot);
        askText("Đặt tên mã QR trên Màn hình chính", "Ví dụ: Vietcombank, Wi-Fi nhà", defName, true, new Input() {
            public void done(final String label) {
                background(new Runnable() {
                    public void run() {
                        final String saved = FmQrScanner.pushQrImageToLauncher(FileActivity.this, imgFile, label);
                        h.post(new Runnable() {
                            public void run() {
                                if (saved != null) {
                                    beep(TONE_DONE);
                                    say("Đã gửi ảnh mã QR " + saved + " lên khu vực QR của Màn hình chính Meridian");
                                } else {
                                    beep(TONE_ERR);
                                    say("Không gửi được ảnh mã QR lên màn hình chính");
                                }
                            }
                        });
                    }
                });
            }
        });
    }

    // =====================================================================
    //  GIAI ĐOẠN 3: MÔ TẢ ẢNH AI + CHÚ THÍCH, QUÉT QR TỪ ẢNH, HỎI ĐÁP THƯ MỤC
    // =====================================================================

    private void editFileNote(final File f) {
        org.json.JSONObject entry = FmNotesStore.getEntry(this, f.getAbsolutePath());
        String existing = entry == null ? "" : entry.optString("note", "");
        askText("Ghi chú cho " + f.getName(), "Nhập ghi chú tìm kiếm được (để trống để xóa)", existing, true, new Input() {
            public void done(String text) {
                FmNotesStore.saveUserNote(FileActivity.this, f.getAbsolutePath(), text);
                adapter.notifyDataSetChanged();
                say(text.trim().isEmpty() ? "Đã xóa ghi chú" : "Đã lưu ghi chú cho " + f.getName());
            }
        });
    }

    private void describeImageWithAi(final File f) {
        if (!ReaderAccess.allow(host)) return;
        say("Đang phân tích và mô tả ảnh " + f.getName());
        background(new Runnable() {
            public void run() {
                if (!ReaderAccess.enabled(FileActivity.this)) return;
                String ocr = PluginHostBridge.recognizeImageText(FileActivity.this, f);
                if (ocr != null && !ocr.trim().isEmpty()) {
                    FmNotesStore.saveOcr(FileActivity.this, f.getAbsolutePath(), ocr.trim());
                }
                List<FmQrScanner.QrResult> qrs = FmQrScanner.scanImageFile(FileActivity.this, f);
                String qrInfo = "";
                if (!qrs.isEmpty()) {
                    qrInfo = qrs.get(0).friendlyLabel + ": " + qrs.get(0).content;
                    FmNotesStore.saveQr(FileActivity.this, f.getAbsolutePath(), qrInfo);
                }
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                String meta = "Tên tệp: " + f.getName()
                        + ", kích thước ảnh: " + o.outWidth + "x" + o.outHeight
                        + ", dung lượng: " + Fm.size(f.length())
                        + ", ngày sửa: " + Fm.date(f.lastModified());
                String cam = FmQuickPeek.friendlyCameraName(f.getName());
                if (cam != null) meta += ", chụp: " + cam;

                final String fallbackDesc;
                if (ocr != null && !ocr.trim().isEmpty()) {
                    fallbackDesc = "Ảnh có chữ: " + (ocr.trim().length() > 180 ? ocr.trim().substring(0, 177) + "..." : ocr.trim());
                } else if (!qrInfo.isEmpty()) {
                    fallbackDesc = "Ảnh chứa " + qrInfo;
                } else {
                    fallbackDesc = (cam != null ? cam : "Ảnh") + " (" + o.outWidth + "x" + o.outHeight + ", " + Fm.size(f.length()) + ")";
                }

                String prompt = "Hãy viết một mô tả ngắn gọn, rõ ràng bằng tiếng Việt (1-3 câu) cho người khiếm thị về tệp ảnh sau để lưu làm chú thích tìm kiếm.\n"
                        + "Thông tin ảnh: " + meta + "\n"
                        + (ocr != null && !ocr.trim().isEmpty() ? ("Chữ nhận dạng được (OCR): " + ocr.trim().substring(0, Math.min(ocr.trim().length(), 1500)) + "\n") : "Không có chữ trong ảnh.\n")
                        + (!qrInfo.isEmpty() ? ("Mã QR trong ảnh: " + qrInfo + "\n") : "");

                if (!ReaderAccess.enabled(FileActivity.this)) return;
                PluginHostBridge.askLocalLlm(FileActivity.this, prompt, new java.util.function.Consumer<String>() {
                    public void accept(final String aiOut) {
                        final String finalDesc = (aiOut != null && !aiOut.trim().isEmpty()) ? aiOut.trim() : fallbackDesc;
                        FmNotesStore.saveDescription(FileActivity.this, f.getAbsolutePath(), finalDesc);
                        h.post(new Runnable() {
                            public void run() {
                                adapter.notifyDataSetChanged();
                                beep(TONE_DONE);
                                say("Đã lưu mô tả AI: " + finalDesc);
                                new AlertDialog.Builder(FileActivity.this)
                                        .setTitle("Mô tả AI — " + f.getName())
                                        .setMessage(finalDesc)
                                        .setPositiveButton("Mở trong Trình soạn thảo", new DialogInterface.OnClickListener() {
                                            public void onClick(DialogInterface d, int w) {
                                                PluginHostBridge.openTextInEditor(host, "Mô tả AI - " + f.getName(), finalDesc);
                                            }
                                        })
                                        .setNeutralButton("Sao chép", new DialogInterface.OnClickListener() {
                                            public void onClick(DialogInterface d, int w) { copyText(finalDesc, "Đã sao chép mô tả"); }
                                        })
                                        .setNegativeButton("Đóng", null).show();
                            }
                        });
                    }
                });
            }
        });
    }

    private void batchAnalyzeImages(final List<File> images) {
        if (!ReaderAccess.allow(host)) return;
        if (images == null || images.isEmpty()) return;
        say("Đang phân tích " + images.size() + " ảnh đã chọn");
        background(new Runnable() {
            public void run() {
                final StringBuilder report = new StringBuilder();
                report.append("Báo cáo phân tích ").append(images.size()).append(" ảnh\n\n");
                for (int i = 0; i < images.size(); i++) {
                    File img = images.get(i);
                    if (!ReaderAccess.enabled(FileActivity.this)) return;
                    String ocr = PluginHostBridge.recognizeImageText(FileActivity.this, img);
                    List<FmQrScanner.QrResult> qrs = FmQrScanner.scanImageFile(FileActivity.this, img);
                    report.append("=== ").append(i + 1).append(". ").append(img.getName()).append(" ===\n");
                    StringBuilder noteSummary = new StringBuilder();
                    if (!qrs.isEmpty()) {
                        String qrText = qrs.get(0).friendlyLabel + ": " + qrs.get(0).content;
                        FmNotesStore.saveQr(FileActivity.this, img.getAbsolutePath(), qrText);
                        report.append("Mã QR: ").append(qrText).append("\n");
                        noteSummary.append(qrText);
                    }
                    if (ocr != null && !ocr.trim().isEmpty()) {
                        FmNotesStore.saveOcr(FileActivity.this, img.getAbsolutePath(), ocr.trim());
                        report.append("Chữ nhận dạng (OCR):\n").append(ocr.trim()).append("\n");
                        if (noteSummary.length() == 0) {
                            String t = ocr.trim();
                            noteSummary.append(t.length() > 120 ? t.substring(0, 117) + "..." : t);
                        }
                    } else if (qrs.isEmpty()) {
                        report.append("(Không phát hiện chữ hoặc mã QR)\n");
                    }
                    if (noteSummary.length() > 0) {
                        FmNotesStore.saveDescription(FileActivity.this, img.getAbsolutePath(), noteSummary.toString());
                    }
                    report.append("\n");
                }
                final String body = report.toString().trim();
                h.post(new Runnable() {
                    public void run() {
                        adapter.notifyDataSetChanged();
                        beep(TONE_DONE);
                        say("Đã phân tích xong " + images.size() + " ảnh và lưu chú thích tìm kiếm");
                        PluginHostBridge.openTextInEditor(host, "Phân tích " + images.size() + " ảnh", body);
                    }
                });
            }
        });
    }

    private void scanQrInImage(final File f) {
        if (!ReaderAccess.allow(host)) return;
        if (!FmQrScanner.isModuleInstalled(this)) {
            say("Chưa cài mô-đun Quét mã QR trực tiếp (live_qr_barcode). Hãy cài từ Kho tính năng Meridian");
            return;
        }
        say("Đang quét mã QR trong " + f.getName());
        background(new Runnable() {
            public void run() {
                final List<FmQrScanner.QrResult> res = FmQrScanner.scanImageFile(FileActivity.this, f);
                h.post(new Runnable() {
                    public void run() {
                        if (res.isEmpty()) {
                            beep(TONE_ERR);
                            say("Không tìm thấy mã QR hoặc mã vạch nào trong " + f.getName());
                            return;
                        }
                        final FmQrScanner.QrResult first = res.get(0);
                        FmNotesStore.saveQr(FileActivity.this, f.getAbsolutePath(), first.friendlyLabel + ": " + first.content);
                        adapter.notifyDataSetChanged();
                        beep(TONE_DONE);
                        say("Tìm thấy " + first.friendlyLabel + ": " + first.content);

                        List<Act> acts = new ArrayList<>();
                        if (FmQrScanner.KIND_URL.equals(first.kind)) {
                            acts.add(new Act("Mở liên kết: " + first.content, new Runnable() {
                                public void run() {
                                    try {
                                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(first.content))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                                    } catch (Exception e) {
                                        say("Không mở được liên kết");
                                    }
                                }
                            }));
                        }
                        acts.add(new Act("Sao chép nội dung mã", new Runnable() {
                            public void run() { copyText(first.content, "Đã sao chép nội dung mã QR"); }
                        }));
                        acts.add(new Act("Mở nội dung trong Trình soạn thảo Meridian", new Runnable() {
                            public void run() {
                                StringBuilder full = new StringBuilder();
                                for (int i = 0; i < res.size(); i++) {
                                    FmQrScanner.QrResult r = res.get(i);
                                    full.append(i + 1).append(". ").append(r.friendlyLabel)
                                            .append(" (").append(r.format).append("):\n")
                                            .append(r.content).append("\n\n");
                                }
                                PluginHostBridge.openTextInEditor(host, "Mã QR - " + f.getName(), full.toString().trim());
                            }
                        }));
                        acts.add(new Act("Đẩy ảnh mã QR này lên Màn hình chính Meridian", new Runnable() {
                            public void run() { promptPushQrToLauncher(f, first.friendlyLabel); }
                        }));
                        showActs(first.friendlyLabel + " — " + f.getName(), acts);
                    }
                });
            }
        });
    }

    private void askAboutFolderOrFiles(final List<File> targets, final String label) {
        if (!ReaderAccess.allow(host)) return;
        askText("Hỏi đáp AI trên " + label, "Ví dụ: Tệp nào nhắc đến hạn nộp hồ sơ?", "", false, new Input() {
            public void done(final String q) {
                if (q == null || q.trim().isEmpty()) return;
                say("Đang đọc và tìm câu trả lời trên " + label);
                background(new Runnable() {
                    public void run() {
                        List<File> files = new ArrayList<>();
                        for (File t : targets) {
                            if (t.isDirectory()) {
                                File[] ch = t.listFiles();
                                if (ch != null) {
                                    for (File c : ch) if (c.isFile() && !c.getName().startsWith(".")) files.add(c);
                                }
                            } else if (t.isFile()) {
                                files.add(t);
                            }
                        }
                        StringBuilder corpus = new StringBuilder();
                        int scanned = 0;
                        for (File cf : files) {
                            if (scanned >= 25 || corpus.length() >= 18000) break;
                            String content = FmQuickPeek.readDocumentText(FileActivity.this, cf, 2500);
                            if (content == null || content.trim().isEmpty()) continue;
                            scanned++;
                            corpus.append("\n--- TỆP: ").append(cf.getName()).append(" ---\n");
                            corpus.append(content.trim()).append("\n");
                        }
                        if (corpus.length() == 0) {
                            h.post(new Runnable() {
                                public void run() {
                                    beep(TONE_ERR);
                                    say("Không đọc được nội dung văn bản nào trong " + label);
                                }
                            });
                            return;
                        }
                        final String combined = corpus.toString();
                        final int finalScanned = scanned;
                        String prompt = "Dựa trên nội dung các tệp sau (luôn nêu rõ tên tệp chứa thông tin), hãy trả lời ngắn gọn, chính xác bằng tiếng Việt cho câu hỏi: "
                                + q.trim() + "\n\n" + combined;
                        if (!ReaderAccess.enabled(FileActivity.this)) return;
                        PluginHostBridge.askLocalLlm(FileActivity.this, prompt, new java.util.function.Consumer<String>() {
                            public void accept(final String llmOut) {
                                final String answer = (llmOut != null && !llmOut.trim().isEmpty())
                                        ? llmOut.trim()
                                        : FmQuickPeek.answerLocalFallback(combined, q.trim());
                                h.post(new Runnable() {
                                    public void run() {
                                        beep(TONE_DONE);
                                        say(answer);
                                        new AlertDialog.Builder(FileActivity.this)
                                                .setTitle("Hỏi đáp trên " + label + " (" + finalScanned + " tệp)")
                                                .setMessage("Câu hỏi: " + q.trim() + "\n\nTrả lời:\n" + answer)
                                                .setPositiveButton("Mở trong Trình soạn thảo", new DialogInterface.OnClickListener() {
                                                    public void onClick(DialogInterface d, int w) {
                                                        PluginHostBridge.openTextInEditor(host, "Hỏi đáp - " + label,
                                                                "Câu hỏi: " + q.trim() + "\n\nTrả lời:\n" + answer);
                                                    }
                                                })
                                                .setNeutralButton("Sao chép", new DialogInterface.OnClickListener() {
                                                    public void onClick(DialogInterface d, int w) { copyText(answer, "Đã sao chép câu trả lời"); }
                                                })
                                                .setNegativeButton("Đóng", null).show();
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }
}
