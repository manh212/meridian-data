package com.ngocnhi.meridian;

import android.app.Activity;
import android.content.ContextWrapper;
import android.view.Window;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.AbsListView;
import android.widget.GridView;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.accessibility.talkback.appstore.MeridianLauncherImportHost;
import com.google.android.accessibility.talkback.appstore.MeridianLauncherRuntimeHost;

import java.io.PrintWriter;
import java.io.StringWriter;
import com.google.android.accessibility.talkback.appstore.PluginManager;
import java.text.Collator;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * MERIDIAN LAUNCHER - phiên bản 5
 *
 * Màn hình chính có 2 vùng, mỗi vùng có nhiều trang và đặt tên được:
 *   1. Màn hình (phía trên): tối đa 12 mục mỗi trang. Mục có thể là ứng dụng,
 *      hoặc thông tin "Giờ và ngày", "Pin" (người dùng tự thêm trong Cài đặt).
 *   2. Thanh dưới: tối đa 5 ứng dụng mỗi trang.
 * Chuyển trang ở vùng nào thì chỉ vùng đó đổi trang.
 * Danh sách tất cả ứng dụng ẩn sẵn, mở bằng vuốt hai ngón lên.
 * Cài đặt: chạm đúp và giữ vào một mục, hoặc menu Thao tác, chọn "Cài đặt Meridian Launcher".
 */
public class LauncherActivity extends ContextWrapper {

    private final Activity host;
    private final MeridianLauncherRuntimeHost runtime;
    private final Handler runtimeHandler = new Handler(Looper.getMainLooper());
    private final LauncherRuntimeRefresh runtimeRefresh = new LauncherRuntimeRefresh();
    private final LauncherUnreadAnnouncement unreadAnnouncement = new LauncherUnreadAnnouncement();
    private final Runnable announceUnread = this::announceFocusedUnread;
    private final Runnable refreshRuntime = this::requestRuntimeState;
    private final BroadcastReceiver unreadReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!resumed || destroyed || !ReaderAccess.enabled(LauncherActivity.this)) return;
            shortcutCache.clear();
            runtimeRefresh.request();
            runtimeHandler.removeCallbacks(announceUnread);
            runtimeHandler.removeCallbacks(refreshRuntime);
            runtimeHandler.postDelayed(refreshRuntime, 100);
        }
    };
    private Runnable runtimeTimeout;
    private View rootView;
    private final LauncherSettingsNavigation<SettingsMenu> settingsNavigation = new LauncherSettingsNavigation<>();

    private void requestRuntimeState() {
        if (!ReaderAccess.enabled(this)) return;
        if (!resumed || destroyed) return;
        int request = runtimeRefresh.begin();
        if (request == 0) return;
        runtimeTimeout = () -> finishRuntimeRequest(request, false);
        runtimeHandler.postDelayed(runtimeTimeout, 6000);
        try {
            runtime.getLauncherRuntimeState(new ResultReceiver(runtimeHandler) {
                @Override protected void onReceiveResult(int code, Bundle data) {
                    if (destroyed || !runtimeRefresh.accepts(request)) return;
                    boolean successful = false;
                    try {
                        if (code != 1 || data == null) return;
                        successful = true;
                        if (!ReaderAccess.enabled(LauncherActivity.this)) return;
                        String recording = data.getString(MeridianLauncherRuntimeHost.RECORDING);
                        if (recording != null) {
                            prefs.edit().putString("rec_pending", recording).apply();
                            if (resumed && layoutImportResult == 0) reviewPendingRecording();
                        }
                        if (!resumed || !ReaderAccess.enabled(LauncherActivity.this)) return;
                        Bundle layout = data.getBundle("launcher_voice_layout");
                        if (layout != null) applyVoiceLayout(layout);
                        String ts = data.getString("timer_status", "");
                        if (ts != null && !ts.equals(timerStatus)) {
                            timerStatus = ts;
                            refreshInfoViews();
                        }
                        if (runtimeRefresh.hasQueuedRefresh()) return;
                        boolean ready = data.getBoolean(MeridianLauncherRuntimeHost.NOTIFICATIONS_READY);
                        ArrayList<android.service.notification.StatusBarNotification> snapshot =
                                data.getParcelableArrayList(MeridianLauncherRuntimeHost.NOTIFICATIONS);
                        Bundle countsBundle = data.getBundle("notification_counts");
                        MeridianNotificationService.applyBadges(data.getBundle("launcher_badge_counts"),
                                data.getBundle("launcher_badge_times"), data.getBundle("launcher_notification_times"));
                        MeridianNotificationService.update(ready,
                                snapshot != null ? snapshot : Collections.emptyList(), countsBundle);
                    } catch (RuntimeException | LinkageError e) {
                        successful = false;
                        Log.w("MeridianLauncher", "Could not read runtime state", e);
                    } finally {
                        finishRuntimeRequest(request, successful);
                    }
                }
            });
        } catch (RuntimeException | LinkageError e) {
            Log.w("MeridianLauncher", "Could not request runtime state", e);
            finishRuntimeRequest(request, false);
        }
    }

    private void finishRuntimeRequest(int request, boolean successful) {
        long delay = runtimeRefresh.complete(request, successful);
        if (delay < 0) return;
        if (runtimeTimeout != null) runtimeHandler.removeCallbacks(runtimeTimeout);
        runtimeHandler.removeCallbacks(refreshRuntime);
        if (resumed && !destroyed && ReaderAccess.enabled(this)) runtimeHandler.postDelayed(refreshRuntime, delay);
    }

    private boolean canAnnounceUnread(View view) {
        return resumed && !destroyed && view instanceof TextView
                && host.hasWindowFocus() && view.isShown() && view.isAccessibilityFocused()
                && drawer != null && drawer.getVisibility() != View.VISIBLE
                && !restorePending && !selectMode && !isMoving()
                && prefs.getBoolean("show_unread_count", true) && ReaderAccess.enabled(this);
    }

    private int focusedUnreadCount(View view) {
        if (view == null || !(view.getTag() instanceof String)) return -1;
        String key = (String) view.getTag();
        if (key.startsWith(FOLDER_PREFIX)) {
            Folder f = folders.get(key.substring(FOLDER_PREFIX.length()));
            return f != null ? folderNotifCount(f) : -1;
        }
        if (INFO_STATUS.equals(key) || LauncherWidgets.W_RECENT_NOTIF.equals(key)) {
            if (!ReaderAccess.enabled(this)) return -1;
            return totalUnreadNotifications();
        }
        AppItem item = appsByKey.get(key);
        return item != null ? notifCount(item) : -1;
    }

    private boolean isFocusedAppItem(View view) {
        return view != null && view.getTag() instanceof String
                && appsByKey.containsKey((String) view.getTag());
    }

    private void updateUnreadAnnouncement() {
        runtimeHandler.removeCallbacks(announceUnread);
        int count = focusedUnreadCount(srFocus);
        if (count >= 0 && canAnnounceUnread(srFocus)
                && unreadAnnouncement.update(srFocus, count,
                        android.os.SystemClock.uptimeMillis())) {
            runtimeHandler.postDelayed(announceUnread, 250);
        }
    }

    private void announceFocusedUnread() {
        int count = focusedUnreadCount(srFocus);
        if (count < 0 || !canAnnounceUnread(srFocus)
                || !unreadAnnouncement.take(srFocus, android.os.SystemClock.uptimeMillis())) return;
        restorePhraseViews();
        String label = String.valueOf(((TextView) srFocus).getText());
        if (isFocusedAppItem(srFocus) && count == 0) {
            say(label + ", không có tin chưa đọc");
        } else {
            say(label);
        }
    }

    public LauncherActivity(Activity host) {
        super(host);
        this.host = host;
        this.runtime = (MeridianLauncherRuntimeHost) host;
    }

    public View getRootView() {
        return rootView;
    }

    private void registerSafeReceiver(BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
    }

    private void setContentView(View view) {
        this.rootView = view;
        host.setContentView(view);
    }

    private Window getWindow() {
        return host.getWindow();
    }

    private CharSequence getTitle() {
        return host.getTitle();
    }

    private void setTitle(CharSequence title) {
        host.setTitle(title);
    }

    private Intent getIntent() {
        return host.getIntent();
    }

    private void runOnUiThread(Runnable action) {
        host.runOnUiThread(action);
    }

    private void startActivityForResult(Intent intent, int requestCode) {
        host.startActivityForResult(intent, requestCode);
    }


    // ---------- Khoá lưu trữ ----------
    static final String PREFS = "meridian_launcher";
    private static final String KEY_FAV = "favorites";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_LOCKED = "locked_items";
    static final String CMD_PREFIX = "@mcmd:";
    private static final String KEY_NAME_PREFIX = "name_";
    private static final String KEY_GREETING = "home_greeting";
    /** Lệnh cho trình đọc màn hình Meridian: mở thẳng danh sách ứng dụng. */
    public static final String ACTION_OPEN_APPS = "com.ngocnhi.meridian.OPEN_APPS";

    private static final String INFO_TIME = "#time";
    private static final String INFO_BATTERY = "#battery";
    private static final String INFO_STATUS = "#status";

    private static final int DOCK_MAX = 5;
    private static final int SCREEN_MAX = 12;
    private static final int ACTION_BASE = 0x7F7F0000;

    // ---------- Giao diện ----------
    private HomeLayout home;
    private PagedLayout screenArea;
    private PagedLayout dock;
    private LinearLayout drawer;
    private EditText search;
    private LauncherDrawerSurface appSurface;
    private final LauncherDrawerReturn drawerReturn = new LauncherDrawerReturn();
    private int drawerRestoreFrames;
    private GridView list;
    private ListView drawerListView;
    private ScrollView folderScroll;
    private LinearLayout folderRows;
    private final List<TextView> folderCells = new ArrayList<>();
    private final TextView[] dockButtons = new TextView[DOCK_MAX];
    private final List<TextView> infoViews = new ArrayList<>();

    // ---------- Dữ liệu ----------
    private final List<AppItem> allApps = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private final Map<String, AppItem> appsByKey = new HashMap<>();
    private ArrayAdapter<AppItem> adapter;

    private PageSet screens;   // các trang màn hình phía trên
    private PageSet docks;     // các trang thanh dưới
    private boolean homeLayoutLoaded;
    private boolean primaryAppsLoaded;
    private final String[] dockKeysOnScreen = new String[DOCK_MAX];

    private final Map<String, List<QuickAction>> shortcutCache = new HashMap<>();

    // ---------- Thư mục, chọn nhiều, nhập bố cục ----------
    public static final String ACTION_OPEN_NOTIFS = "com.ngocnhi.meridian.OPEN_NOTIFS";
    static final String ACTION_OPEN_SETTINGS = "com.ngocnhi.meridian.ACTION_OPEN_SETTINGS";
    private static final String FOLDER_PREFIX = "#f:";
    /** Ô trống trong lưới (giữ chỗ để mỗi ô có vị trí cố định). */
    static final String EMPTY = "_";
    private final Map<String, Folder> folders = new java.util.LinkedHashMap<>();
    private final Set<String> selected = new java.util.LinkedHashSet<>();
    private boolean selectMode = false;
    private String openFolderId = null;   // khác null: danh sách đang hiện nội dung một thư mục
    private TextView drawerTitle;
    private LinearLayout drawerTopBar;
    private static final String KEY_DRAWER_SEARCH_POSITION = "drawer_search_position";
    private android.widget.Button allAppsButton;
    private android.widget.Button clearSearchBtn;
    private android.widget.Button drawerMoreBtn;
    private static final int TAG_GRID_POS = 0x7f0b7001;
    private static final int TAG_SELECTED_STATE = 0x7f0b7002;
    private static final int REQ_BACKUP = 7103;
    private static final int REQ_RESTORE = 7104;
    private static final int REQ_UNLOCK = 7105;
    private static final int MAX_LAYOUT_BACKUP_BYTES = 512 * 1024;
    private String timerStatus = "";
    private List<AppItem> commandSearchResults = Collections.emptyList();
    private final Runnable searchCommands = this::searchMeridianCommands;
    private int commandSearchGeneration;
    private Runnable pendingUnlockAction = null;

    static class Folder {
        String id;
        String name;
        final List<String> items = new ArrayList<>();
    }

    private SharedPreferences prefs;
    private LauncherWidgets widgets;
    private int batteryLevel = -1;
    private boolean charging = false;

    // =====================================================================
    //  CÁC LỚP NHỎ
    // =====================================================================

    static class AppItem {
        String label;
        String origLabel;
        String packageName;
        String className;
        String key;
        boolean favorite;
        boolean isSettingsEntry;
        boolean systemSettingsAction;
        boolean isSectionHeader;
        String filePath;
        String pluginId;
        String meridianCommand;
        String shortcutId;   // lối tắt ghim ra màn hình chính (ví dụ từ Chrome, Zalo)
        android.os.UserHandle userHandle;
        long userSerial;

        @Override
        public String toString() {
            if (isSettingsEntry) return label;
            return favorite ? label + ", yêu thích" : label;
        }
    }

    static class QuickAction {
        final String label;
        final Runnable run;
        final LauncherSettingsNavigation.Selection behavior;

        QuickAction(String label, Runnable run) {
            this(label, run, LauncherSettingsNavigation.Selection.STAY);
        }

        QuickAction(String label, Runnable run, LauncherSettingsNavigation.Selection behavior) {
            this.label = label;
            this.run = run;
            this.behavior = behavior;
        }
    }

    private final class SettingsMenu {
        final Supplier<List<QuickAction>> provider;
        final ArrayAdapter<String> adapter;
        final AlertDialog dialog;
        List<QuickAction> actions;
        List<String> labels;
        boolean restoreFocus;

        SettingsMenu(String title, Supplier<List<QuickAction>> provider) {
            this.provider = provider;
            actions = provider.get();
            labels = actionLabels(actions);
            AlertDialog.Builder builder = new AlertDialog.Builder(LauncherActivity.this);
            adapter = new ArrayAdapter<>(builder.getContext(), android.R.layout.select_dialog_item,
                    new ArrayList<>(labels));
            dialog = builder.setTitle(title).setAdapter(adapter, null)
                    .setNegativeButton("Quay lại", null).create();
        }
    }

    interface ActionProvider {
        List<QuickAction> get();
    }

    /** Một bộ trang (dùng cho cả màn hình phía trên và thanh dưới). */
    class PageSet {
        final String keyItems;
        final String keyNames;
        final String defaultPrefix; // "Màn hình " hoặc "Trang "
        int max;
        final List<List<String>> pages = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        int current = 0;

        PageSet(String keyItems, String keyNames, String defaultPrefix, int max) {
            this.keyItems = keyItems;
            this.keyNames = keyNames;
            this.defaultPrefix = defaultPrefix;
            this.max = max;
        }

        void load(List<String> defaultFirstPage, String legacyFirstName) {
            pages.clear();
            names.clear();
            String saved = prefs.getString(keyItems, null);
            if (saved == null) {
                pages.add(defaultFirstPage);
                names.add(legacyFirstName == null ? "" : legacyFirstName);
                save();
                return;
            }
            boolean overflow = LauncherLayoutBackup.loadPages(saved, prefs.getString(keyNames, ""),
                    max, pages, names);
            if (overflow) save();
        }

        void save() {
            while (names.size() < pages.size()) names.add("");
            for (List<String> pg : pages) {
                while (!pg.isEmpty() && EMPTY.equals(pg.get(pg.size() - 1))) pg.remove(pg.size() - 1);
            }
            StringBuilder sb = new StringBuilder();
            StringBuilder nb = new StringBuilder();
            for (int p = 0; p < pages.size(); p++) {
                if (p > 0) {
                    sb.append('|');
                    nb.append('|');
                }
                List<String> page = pages.get(p);
                for (int i = 0; i < page.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append(page.get(i));
                }
                nb.append(names.get(p).replace("|", "/"));
            }
            prefs.edit().putString(keyItems, sb.toString()).putString(keyNames, nb.toString()).apply();
        }

        List<String> page() {
            if (pages.isEmpty()) pages.add(new ArrayList<String>());
            if (current >= pages.size()) current = pages.size() - 1;
            if (current < 0) current = 0;
            return pages.get(current);
        }

        String title(int i) {
            if (i >= 0 && i < names.size()) {
                String n = names.get(i);
                if (n != null && n.trim().length() > 0) return n.trim();
            }
            return defaultPrefix + (i + 1);
        }

        String title() {
            page();
            return title(current);
        }

        boolean isFull() {
            return filled(page()) >= max;
        }
    }

    /** Vùng có nhiều trang: vuốt ngang (khi tắt trình đọc) hoặc lệnh cuộn (khi bật trình đọc). */
    static class PagedLayout extends LinearLayout {
        interface PageListener {
            void nextPage();
            void prevPage();
            boolean canScrollForward();
            boolean canScrollBackward();
        }

        PageListener listener;
        private final GestureDetector detector;

        PagedLayout(Context c) {
            super(c);
            detector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                    if (e1 == null || e2 == null || listener == null) return false;
                    float dx = e2.getX() - e1.getX();
                    float dy = e2.getY() - e1.getY();
                    if (Math.abs(dx) > 120 && Math.abs(dx) > Math.abs(dy)) {
                        if (dx < 0) listener.nextPage();
                        else listener.prevPage();
                        return true;
                    }
                    return false;
                }
            });
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            boolean flung = ev.getPointerCount() == 1 && detector.onTouchEvent(ev);
            if (flung && ev.getAction() == MotionEvent.ACTION_UP) {
                ev.setAction(MotionEvent.ACTION_CANCEL);
            }
            boolean handled = super.dispatchTouchEvent(ev);
            // Nhận cả cú chạm ở chỗ trống, để vuốt ngang đổi trang ở đâu cũng được.
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
            return handled;
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return "android.widget.HorizontalScrollView";
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            boolean canForward = listener != null && listener.canScrollForward();
            boolean canBackward = listener != null && listener.canScrollBackward();
            info.setScrollable(canForward || canBackward);
            if (canForward) {
                info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            }
            if (canBackward) {
                info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            }
        }

        @Override
        public boolean performAccessibilityAction(int action, Bundle args) {
            if (listener != null) {
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    if (!listener.canScrollForward()) return false;
                    listener.nextPage();
                    sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED);
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    if (!listener.canScrollBackward()) return false;
                    listener.prevPage();
                    sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED);
                    return true;
                }
            }
            return super.performAccessibilityAction(action, args);
        }
    }

    /**
     * Toàn màn hình chính: vuốt lên ở BẤT KỲ ĐÂU để mở danh sách ứng dụng.
     * - Có trình đọc màn hình: Android đổi cú vuốt hai ngón thành cú kéo một ngón.
     * - Không có trình đọc màn hình: vuốt hai ngón (hoặc một ngón) lên.
     * Mở NGAY khi ngón tay vừa đi lên khoảng 5 mm, không chờ nhấc tay.
     */
    static class HomeLayout extends LinearLayout {
        interface SwipeUpListener {
            void onSwipeUp();
            void onSwipeDown();
        }

        interface DragListener {
            boolean dragging();
            void dragMove(float rawX, float rawY);
            void dragEnd(float rawX, float rawY);
            void dragCancel();
        }

        SwipeUpListener listener;
        DragListener dragListener;
        boolean touchDown = false;          // có ngón tay đang chạm màn hình chính
        private boolean childrenCancelled = false;
        private float startX, startY;
        private int startPointers = 0;
        private boolean tracking = false;
        private boolean triggered = false;
        private final float threshold;

        HomeLayout(Context c) {
            super(c);
            threshold = 32 * c.getResources().getDisplayMetrics().density; // khoảng 5 mm
        }

        private float avgX(MotionEvent ev) {
            float sum = 0;
            for (int i = 0; i < ev.getPointerCount(); i++) sum += ev.getX(i);
            return sum / ev.getPointerCount();
        }

        private float avgY(MotionEvent ev) {
            float sum = 0;
            for (int i = 0; i < ev.getPointerCount(); i++) sum += ev.getY(i);
            return sum / ev.getPointerCount();
        }

        private void restart(MotionEvent ev) {
            startX = avgX(ev);
            startY = avgY(ev);
            startPointers = ev.getPointerCount();
            tracking = true;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                touchDown = true;
                childrenCancelled = false;
            }

            // Đang kéo một mục: mọi chuyển động thuộc về việc kéo
            if (dragListener != null && dragListener.dragging()) {
                if (!childrenCancelled) {
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    childrenCancelled = true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    dragListener.dragMove(ev.getRawX(), ev.getRawY());
                } else if (action == MotionEvent.ACTION_UP) {
                    touchDown = false;
                    dragListener.dragEnd(ev.getRawX(), ev.getRawY());
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    touchDown = false;
                    dragListener.dragCancel();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchDown = false;
            }

            if (action == MotionEvent.ACTION_DOWN) {
                triggered = false;
                restart(ev);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN
                    || action == MotionEvent.ACTION_POINTER_UP) {
                // Số ngón thay đổi: đo lại từ vị trí hiện tại để không nhảy vị trí.
                tracking = false;
            } else if (action == MotionEvent.ACTION_MOVE && !triggered) {
                if (!tracking || ev.getPointerCount() != startPointers) {
                    restart(ev);
                } else {
                    float up = startY - avgY(ev);
                    float side = Math.abs(avgX(ev) - startX);
                    boolean goUp = up > threshold && up > side * 1.2f;
                    boolean goDown = -up > threshold && -up > side * 1.2f;
                    if ((goUp || goDown) && listener != null) {
                        triggered = true;
                        if (goUp) listener.onSwipeUp();
                        else listener.onSwipeDown();
                        // Huỷ cú chạm với các ô bên dưới để không mở nhầm ứng dụng.
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        return true;
                    }
                }
            }

            if (triggered) {
                // Phần còn lại của cú vuốt thuộc về cử chỉ mở danh sách.
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    triggered = false;
                    tracking = false;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                tracking = false;
            }
            boolean handled = super.dispatchTouchEvent(ev);
            // Chỗ trống không có ô nào nhận cú chạm. Nếu không nhận ACTION_DOWN ở đây,
            // Android sẽ không gửi tiếp chuyển động, nên vuốt ở chỗ trống bị mất.
            if (action == MotionEvent.ACTION_DOWN) return true;
            return handled;
        }
    }

    // =====================================================================
    //  KHỞI TẠO
    // =====================================================================

    void onCreate(Bundle savedInstanceState) {
        origTitle = String.valueOf(getTitle());
        try {
            setupUi();
        } catch (Throwable t) {
            showError(t);
        }
    }

    // ----- Sao chép, chia sẻ lỗi -----

    private void copyText(String text) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Lỗi Meridian Launcher", text));
            say("Đã sao chép nội dung lỗi. Bạn có thể dán vào tin nhắn để gửi cho người phát triển.");
        } catch (Exception e) {
            say("Không sao chép được");
        }
    }

    private void shareText(String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "Lỗi Meridian Launcher");
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, "Gửi lỗi qua"));
        } catch (Exception e) {
            say("Không mở được chia sẻ");
        }
    }

    /** Hộp thoại lỗi: đọc được, sao chép được, chia sẻ được. afterCrash: lỗi từ lần chạy trước. */
    private void showCrashDialog(final String text, boolean afterCrash) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextIsSelectable(true);
        tv.setPadding(32, 16, 32, 16);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(afterCrash ? "Lần trước Meridian Launcher bị lỗi" : "Lỗi gần nhất")
                .setView(sv)
                .setPositiveButton("Sao chép lỗi", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { copyText(text); }
                })
                .setNeutralButton("Chia sẻ", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { shareText(text); }
                })
                .setNegativeButton("Xoá lỗi", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        getSharedPreferences(MeridianInit.PREFS, MODE_PRIVATE).edit()
                                .remove(MeridianInit.KEY_CRASH).apply();
                        say("Đã xoá lỗi đã lưu");
                    }
                })
                .show();
    }

    private void showError(Throwable t) {
        final String text = MeridianInit.describe(this, t);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(24, 24, 24, 24);

        android.widget.Button copy = new android.widget.Button(this);
        copy.setText("Sao chép lỗi");
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { copyText(text); }
        });
        box.addView(copy);

        android.widget.Button share = new android.widget.Button(this);
        share.setText("Chia sẻ lỗi");
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { shareText(text); }
        });
        box.addView(share);

        TextView err = new TextView(this);
        err.setTextSize(16);
        err.setTextIsSelectable(true);
        err.setPadding(0, 24, 0, 0);
        err.setText(text);
        box.addView(err);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        setContentView(sv);
        err.announceForAccessibility("Meridian Launcher gặp lỗi. Có nút Sao chép lỗi và Chia sẻ lỗi ở đầu màn hình.");
    }

    private void setupUi() {
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        widgets = new LauncherWidgets(new LauncherWidgets.Host() {
            @Override public Context getUiContext() { return LauncherActivity.this; }
            @Override public SharedPreferences getPrefs() { return prefs; }
            @Override public void say(String text) { LauncherActivity.this.say(text); }
            @Override public void refreshInfoViews() { LauncherActivity.this.refreshInfoViews(); }
            @Override public boolean addWidgetToScreen(String key, String title) { return ReaderAccess.allow(LauncherActivity.this) && addToScreen(key, title); }
            @Override public void removeWidgetFromScreen(String key) {
                for (List<String> p : screens.pages) removeFromScreenPage(p, key);
                screens.save();
                renderScreen();
            }
            @Override public boolean isWidgetOnCurrentPage(String key) {
                return screens != null && screens.page().contains(key);
            }
            @Override public List<String> getAllPinnedWidgetKeys() {
                List<String> out = new ArrayList<>();
                if (screens == null) return out;
                for (List<String> p : screens.pages) {
                    for (String k : p) {
                        if (isInfoKey(k) && !out.contains(k)) out.add(k);
                    }
                }
                return out;
            }
            @Override public void showActions(String title, Supplier<List<LauncherWidgets.Action>> actions) {
                Supplier<List<QuickAction>> provider = () -> {
                    List<QuickAction> qa = new ArrayList<>();
                    for (LauncherWidgets.Action action : actions.get()) {
                        qa.add(new QuickAction(action.label, () -> { if (ReaderAccess.allow(LauncherActivity.this)) action.run.run(); }, action.behavior));
                    }
                    return qa;
                };
                if (settingsNavigation.current() != null) showSettingsMenu(title, provider);
                else showActionDialog(title, provider.get());
            }
            @Override public boolean isSettingsMenuActive() {
                return settingsNavigation.current() != null;
            }
            @Override public void showSearchPinCommand() { showSearchPinCommandDialog(); }
            @Override public void startActivitySafe(Intent intent, String failMsg) {
                if (!ReaderAccess.allow(LauncherActivity.this)) return;
                try {
                    startActivity(intent);
                } catch (Exception e) {
                    LauncherActivity.this.say(failMsg);
                }
            }
            @Override public String getBatteryText() { return batteryText(); }
            @Override public String getCombinedStatusText() { return combinedStatusText(); }
        });
        screens = new PageSet("screen", "screen_names", "Màn hình ", screenCap());
        docks = new PageSet("dock", "dock_names", "Trang ", DOCK_MAX);

        FrameLayout frame = new LauncherFrame(this);

        // ================= MÀN HÌNH CHÍNH =================
        home = new HomeLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(24, 24, 24, 8);
        applySystemBarInsets(home, 24, 24, 24, 8);
        home.listener = new HomeLayout.SwipeUpListener() {
            public void onSwipeUp() { openDrawer(); }
            public void onSwipeDown() { openNotifications(); }
        };


        // Vùng màn hình phía trên
        screenArea = new PagedLayout(this);
        screenArea.setOrientation(LinearLayout.VERTICAL);
        screenArea.listener = new PagedLayout.PageListener() {
            public void nextPage() { changeScreenPage(+1); }
            public void prevPage() { changeScreenPage(-1); }
            public boolean canScrollForward() {
                return screens != null && screens.pages.size() > 1 && screens.current < screens.pages.size() - 1;
            }
            public boolean canScrollBackward() {
                return screens != null && screens.pages.size() > 1 && screens.current > 0;
            }
        };
        home.addView(screenArea, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Thanh dưới
        dock = new PagedLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        // Không canh theo dòng chữ: tên dài xuống 2 dòng làm ô bị lệch lên/xuống,
        // khiến trình đọc màn hình đọc sai thứ tự. Mọi ô cùng chiều cao, thẳng hàng.
        dock.setBaselineAligned(false);
        dock.setBackgroundColor(0x33FFFFFF);
        dock.setPadding(8, 8, 8, 8);
        for (int i = 0; i < DOCK_MAX; i++) {
            TextView b = new TextView(this);
            b.setTextSize(16);
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(150);
            b.setPadding(4, 8, 4, 8);
            b.setFocusable(true);
            b.setClickable(true);
            b.setLongClickable(true);
            b.setMaxLines(2);
            final int slot = i;
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (isMoving()) {
                        moveTapDock(slot);
                        return;
                    }
                    AppItem a = appsByKey.get(dockKeysOnScreen[slot]);
                    if (a == null) return;
                    if (selectMode) toggleSelect(a);
                    else {
                        rememberFocusDirect(v);
                        launchApp(a);
                    }
                }
            });
            b.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    final AppItem a = appsByKey.get(dockKeysOnScreen[slot]);
                    beginDragOrMenu(a != null ? a.key : null, SRC_DOCK, a != null ? a.label : docks.title(),
                            new ActionProvider() {
                                public List<QuickAction> get() { return actionsForDockItem(a); }
                            });
                    return true;
                }
            });
            attachActions(b, new ActionProvider() {
                public List<QuickAction> get() {
                    return actionsForDockItem(appsByKey.get(dockKeysOnScreen[slot]));
                }
            });
            dockButtons[i] = b;
            b.setId(View.generateViewId());
            if (i > 0 && Build.VERSION.SDK_INT >= 22) {
                // Khoá thứ tự đọc: luôn từ trái sang phải
                b.setAccessibilityTraversalAfter(dockButtons[i - 1].getId());
            }
            int h = Math.round(64 * getResources().getDisplayMetrics().density);
            dock.addView(b, new LinearLayout.LayoutParams(0, h, 1f));
        }
        dock.listener = new PagedLayout.PageListener() {
            public void nextPage() { changeDockPage(+1); }
            public void prevPage() { changeDockPage(-1); }
            public boolean canScrollForward() {
                return docks != null && docks.pages.size() > 1 && docks.current < docks.pages.size() - 1;
            }
            public boolean canScrollBackward() {
                return docks != null && docks.pages.size() > 1 && docks.current > 0;
            }
        };
        home.addView(dock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        frame.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ================= DANH SÁCH ỨNG DỤNG (ẩn sẵn) =================
        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setPadding(24, 24, 24, 8);
        applySystemBarInsets(drawer, 24, 24, 24, 8);
        drawer.setBackgroundColor(0xFF000000);
        drawer.setClickable(true);

        drawerTitle = new TextView(this);
        drawerTitle.setId(View.generateViewId());
        drawerTitle.setTextSize(22);
        drawerTitle.setFocusable(true);
        drawerTitle.setPadding(8, 8, 8, 16);
        drawerTitle.setVisibility(View.GONE);
        markAsHeading(drawerTitle);
        drawer.addView(drawerTitle);

        allAppsButton = new android.widget.Button(this);
        allAppsButton.setText("Tất cả ứng dụng");
        allAppsButton.setAllCaps(false);
        allAppsButton.setVisibility(View.GONE);
        allAppsButton.setOnClickListener(v -> openDrawer());
        allAppsButton.setId(View.generateViewId());
        drawer.addView(allAppsButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        drawerMoreBtn = new android.widget.Button(this);
        drawerMoreBtn.setId(View.generateViewId());
        drawerMoreBtn.setText("Tùy chọn khác");
        drawerMoreBtn.setAllCaps(false);
        drawerMoreBtn.setOnClickListener(v -> showDrawerMoreOptions());
        drawer.addView(drawerMoreBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        appSurface = new LauncherDrawerSurface(this);
        drawer.addView(appSurface, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        list = new GridView(this);
        list.setId(View.generateViewId());
        drawerListView = new ListView(this);
        drawerListView.setId(View.generateViewId());
        drawerListView.setDividerHeight(0);
        syncDrawerGrid();
        adapter = new ArrayAdapter<AppItem>(this, android.R.layout.simple_list_item_1, shown) {
            @Override
            public int getViewTypeCount() {
                return 2;
            }

            @Override
            public int getItemViewType(int position) {
                return (position >= 0 && position < shown.size() && shown.get(position).isSectionHeader) ? 0 : 1;
            }

            @Override
            public boolean isEnabled(int position) {
                return position >= 0 && position < shown.size() && !shown.get(position).isSectionHeader;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                final AppItem item = shown.get(position);
                tv.setTag(drawerItemKey(item));
                if (item.isSectionHeader) {
                    tv.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                    tv.setMaxLines(1);
                    tv.setEllipsize(null);
                    tv.setTextSize(13);
                    tv.setMinHeight(44);
                    tv.setPadding(16, 4, 16, 4);
                    tv.setTextColor(0xFFBBBBBB);
                    tv.setText(item.label);
                    tv.setTag(TAG_GRID_POS, new int[]{position, 0});
                    tv.setTag(TAG_SELECTED_STATE, null);
                    markAsHeadingWithRow(tv, position);
                    return tv;
                }
                boolean isGrid = gridMode();
                if (isGrid) {
                    int gridH = list.getHeight() > 0 ? list.getHeight()
                            : Math.round(getResources().getDisplayMetrics().heightPixels * 0.72f);
                    int minCell = Math.round(68 * getResources().getDisplayMetrics().density);
                    int cellH = Math.max(minCell, gridH / Math.max(1, gridRows()));
                    tv.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, cellH));
                    tv.setGravity(Gravity.CENTER);
                    tv.setMaxLines(2);
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    tv.setTextSize(14);
                    tv.setPadding(6, 8, 6, 8);
                } else {
                    tv.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                    tv.setMaxLines(3);
                    tv.setEllipsize(null);
                    tv.setTextSize(16);
                    tv.setMinHeight(64);
                    tv.setPadding(16, 8, 16, 8);
                }
                tv.setTextColor(0xFFFFFFFF);
                int cols = isGrid ? Math.max(1, gridCols()) : 1;
                tv.setTag(TAG_GRID_POS, new int[]{position / cols, position % cols});
                if (item.isSettingsEntry) {
                    tv.setAccessibilityDelegate(null);
                } else {
                    tv.setText(labelFor(item));
                    tv.setTag(TAG_SELECTED_STATE, selectMode && selected.contains(item.key));
                    attachActions(tv, new ActionProvider() {
                        public List<QuickAction> get() {
                            return openFolderId != null ? actionsForFolderItem(item) : actionsForListItem(item);
                        }
                    });
                }
                return tv;
            }
        };
        list.setAdapter(adapter);
        drawerListView.setAdapter(adapter);
        drawer.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        drawer.addView(drawerListView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        folderScroll = new ScrollView(this);
        folderScroll.setId(View.generateViewId());
        folderScroll.setFillViewport(true);
        folderScroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        folderScroll.setVisibility(View.GONE);
        folderRows = new LinearLayout(this);
        folderRows.setOrientation(LinearLayout.VERTICAL);
        folderRows.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        folderScroll.addView(folderRows, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        drawer.addView(folderScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        drawerTopBar = new LinearLayout(this);
        drawerTopBar.setOrientation(LinearLayout.HORIZONTAL);
        drawerTopBar.setGravity(Gravity.CENTER_VERTICAL);
        drawerTopBar.setPadding(0, 8, 0, 4);
        drawerTopBar.setBackgroundColor(0xFF121212);

        search = new EditText(this);
        search.setId(View.generateViewId());
        search.setHint("Tìm ứng dụng");
        search.setHintTextColor(0xFFAAAAAA);
        search.setTextColor(0xFFFFFFFF);
        search.setBackgroundColor(0xFF242424);
        search.setPadding(20, 16, 20, 16);
        search.setSingleLine(true);
        search.setTextSize(17);
        drawerTopBar.addView(search, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearSearchBtn = new android.widget.Button(this);
        clearSearchBtn.setId(View.generateViewId());
        clearSearchBtn.setText("Xóa");
        clearSearchBtn.setContentDescription("Xóa tìm kiếm");
        clearSearchBtn.setAllCaps(false);
        clearSearchBtn.setVisibility(View.GONE);
        clearSearchBtn.setOnClickListener(v -> {
            search.setText("");
            focus(search);
        });
        drawerTopBar.addView(clearSearchBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        applyDrawerSearchPlacement();
        drawer.setVisibility(View.GONE);
        frame.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);

        AdapterView.OnItemClickListener drawerClick = new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= shown.size()) return;
                AppItem item = shown.get(pos);
                if (item.isSectionHeader) return;
                if (item.isSettingsEntry) showLauncherSettings();
                else if (selectMode) toggleSelect(item);
                else launchApp(item);
            }
        };
        AdapterView.OnItemLongClickListener drawerLongClick = new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= shown.size()) return true;
                final AppItem item = shown.get(pos);
                if (item.isSectionHeader) return true;
                if (item.isSettingsEntry) {
                    showLauncherSettings();
                    return true;
                }
                final boolean inFolder = openFolderId != null;
                beginDragOrMenu(item.key, inFolder ? SRC_FOLDER : SRC_DRAWER, item.label, new ActionProvider() {
                    public List<QuickAction> get() {
                        return inFolder ? actionsForFolderItem(item) : actionsForListItem(item);
                    }
                });
                return true;
            }
        };
        list.setOnItemClickListener(drawerClick);
        list.setOnItemLongClickListener(drawerLongClick);
        drawerListView.setOnItemClickListener(drawerClick);
        drawerListView.setOnItemLongClickListener(drawerLongClick);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                cancelDrawerReturn();
                if (clearSearchBtn != null) {
                    clearSearchBtn.setVisibility(s != null && s.length() > 0 ? View.VISIBLE : View.GONE);
                    updateDrawerTraversal();
                }
                scheduleMeridianCommandSearch();
                applyFilter();
                if (s.length() > 0) {
                    int count = shown.size();
                    search.announceForAccessibility(count == 0
                            ? "Không tìm thấy ứng dụng" : "Tìm thấy " + count + " ứng dụng");
                }
            }
        });

        registerSafeReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerSafeReceiver(timeReceiver, new IntentFilter(Intent.ACTION_TIME_TICK));
        registerSafeReceiver(unreadReceiver, new IntentFilter("io.github.aaron_gh.meridian.LAUNCHER_UNREAD_CHANGED"));
        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addDataScheme("package");
        registerSafeReceiver(packageReceiver, pkgFilter);

        loadApps();
        loadFolders();
        addPinnedShortcutItems(); // lối tắt nằm trong thư mục
        addPinnedCommandItems();
        syncMacrosToMeridian();
        attachNotificationBridge();
        lastFocus = prefs.getString(KEY_LAST_FOCUS, null);
        if (autoAddEnabled() && LauncherHomeAutoAdd.fresh(prefs.contains("screen"),
                prefs.contains("dock"), prefs.contains("folders"), prefs.contains(HOME_SINCE))) {
            prefs.edit().putBoolean(HOME_SEED, true).apply();
        }
        screens.load(new ArrayList<String>(), prefs.getString("screen_name", ""));
        docks.load(defaultDockPage(), "");
        homeLayoutLoaded = true;
        addPinnedShortcutItems();
        addPinnedCommandItems();
        syncStoreApps(storeApps);
        syncNativeHome(null);
        renderScreen();
        renderDock();
        if (getIntent() != null && ACTION_OPEN_APPS.equals(getIntent().getAction())) {
            home.post(new Runnable() {
                public void run() { openDrawer(); }
            });
        }
        if (getIntent() != null && ACTION_OPEN_NOTIFS.equals(getIntent().getAction())) {
            home.postDelayed(new Runnable() {
                public void run() { openNotifications(); }
            }, 500);
        }
        if (getIntent() != null && ACTION_OPEN_SETTINGS.equals(getIntent().getAction())) {
            home.post(new Runnable() {
                public void run() { showLauncherSettings(); }
            });
        }

    }

    private Runnable stopRuntimeWatch;

    private void attachNotificationBridge() {
        if (stopRuntimeWatch != null || !ReaderAccess.enabled(this)) return;
        stopRuntimeWatch = ReaderAccess.watch(this, this::suspendRuntime);
        MeridianNotificationService.setHostPackage(getPackageName());
        MeridianNotificationService.attach(runtime, getSharedPreferences(LauncherBadgeSeen.STORE, MODE_PRIVATE));
        MeridianNotificationService.listener = new MeridianNotificationService.Listener() {
            public void onCountsChanged() {
                runOnUiThread(new Runnable() {
                    public void run() {
                        shortcutCache.clear(); // thứ tự "chưa đọc" của lối tắt thay đổi theo thông báo
                        updateSelectionTexts();
                        refreshInfoViews();
                        updateUnreadAnnouncement();
                    }
                });
            }
        };
    }

    private void suspendRuntime() {
        if (stopRuntimeWatch != null) stopRuntimeWatch.run();
        stopRuntimeWatch = null;
        runtimeRefresh.cancel();
        runtimeHandler.removeCallbacks(announceUnread);
        runtimeHandler.removeCallbacks(refreshRuntime);
        if (runtimeTimeout != null) runtimeHandler.removeCallbacks(runtimeTimeout);
        MeridianNotificationService.detach(); // drop only the in-memory snapshot, never dismiss notices
        shortcutCache.clear();
        unreadAnnouncement.focus(null, 0);
        timerStatus = "";
        commandSearchGeneration++;
        commandSearchResults = Collections.emptyList();
        runtimeHandler.removeCallbacks(searchCommands);
        if (destroyed || home == null) return;
        updateSelectionTexts();
        refreshInfoViews();
        if (drawer != null && drawer.getVisibility() == View.VISIBLE) applyFilter();
    }

    void onResume() {
        resumed = true;
        consumeAssistantTool(host.getIntent());
        if (home == null || screens == null) return;
        if (ReaderAccess.enabled(this)) attachNotificationBridge();
        else if (stopRuntimeWatch != null) suspendRuntime();
        unreadAnnouncement.returnedHome(android.os.SystemClock.uptimeMillis());
        showLayoutImportResult();
        runtimeRefresh.request();
        runtimeHandler.removeCallbacks(refreshRuntime);
        runtimeHandler.post(refreshRuntime);
        scheduleMeridianCommandSearch();
        shortcutCache.clear();
        boolean retry = !primaryAppsLoaded;
        if (retry) loadApps();
        boolean layoutChanged = syncStoreApps(discoverStoreApps());
        if (syncNativeHome(null) || layoutChanged || retry) {
            renderScreen();
            renderDock();
        }
        placePendingItems();
        scheduleDrawerReturn();
        if (widgets != null) widgets.onResume();
        refreshInfoViews();
        updateSelectionTexts(); // cập nhật số thông báo
        if (!uninstallQueue.isEmpty()) {
            home.postDelayed(new Runnable() {
                public void run() { startNextUninstall(); }
            }, 600);
            return;
        }
        // Về màn hình chính: trình đọc màn hình đọc tên cửa sổ. Thay tên cửa sổ bằng
        // "tên trang, lời chào" để chỉ nghe một câu gọn, rồi đặt tiêu điểm vào mục đã nhớ.
        if (drawer.getVisibility() != View.VISIBLE && settingsNavigation.current() == null) {
            pendingRestoreFocus = lastFocus;
            restoreFocusPage();
            restorePending = true;
            if (host.hasWindowFocus()) {
                scheduleRestoreFocus();
            }
        }
        // Đã đặt tên trang hoặc lời chào: bỏ tên cửa sổ "Meridian Launcher" để không đọc lặp.
        // Câu chào được ghép vào mục nhận tiêu điểm, nên trình đọc nào cũng đọc đúng thứ tự.
        String phrase = homePhrase();
        setTitle(phrase.length() > 0 ? "\u200B" : origTitle);
    }

    void onPause() {
        resumed = false;
        drawerReturn.onPause();
        if (drawer != null) drawer.removeCallbacks(restoreDrawerItem);
        if (search != null) search.removeCallbacks(focusDrawerSearch);
        if (home != null) home.removeCallbacks(restoreFocusRunnable);
        restorePending = false;
        pendingRestoreFocus = null;
        if (widgets != null) widgets.onPause();
        runtimeHandler.removeCallbacks(refreshRuntime);
        runtimeHandler.removeCallbacks(announceUnread);
        unreadAnnouncement.focus(null, 0);
        scheduleMeridianCommandSearch();
        restorePhraseViews();
    }

    public void onWindowFocusChanged(boolean hasFocus) {
        if (home == null) return;
        home.removeCallbacks(restoreFocusRunnable);
        if (hasFocus && restorePending) scheduleRestoreFocus();
        if (hasFocus) scheduleDrawerReturn();
    }

    private int restoreFrames;
    private long restoreStarted;

    private void scheduleRestoreFocus() {
        if (home == null || !restorePending) return;
        home.removeCallbacks(restoreFocusRunnable);
        restoreFrames = 0;
        restoreStarted = android.os.SystemClock.uptimeMillis();
        home.post(restoreFocusRunnable);
    }

    private final Runnable restoreFocusRunnable = new Runnable() {
        @Override public void run() {
            if (!restorePending) return;
            if (destroyed || !resumed || home == null || settingsNavigation.current() != null) {
                restorePending = false;
                pendingRestoreFocus = null;
                return;
            }
            if (drawer != null && drawer.getVisibility() == View.VISIBLE) {
                restorePending = false;
                pendingRestoreFocus = null;
                return;
            }
            if (restoreFrames == 0 && reviewPendingRecording()) {
                restorePending = false;
                pendingRestoreFocus = null;
                return;
            }
            String targetKey = pendingRestoreFocus != null ? pendingRestoreFocus : lastFocus;
            View v = rememberedView(targetKey);
            String phrase = homePhrase();
            if (v == null && phrase.length() > 0) v = firstHomeView();
            boolean ready = v != null && v.isAttachedToWindow() && v.isLaidOut()
                    && !v.isLayoutRequested() && v.isShown() && v.getWidth() > 0 && v.getHeight() > 0;
            int decision = LauncherRuntimeRefresh.restoreDecision(host.hasWindowFocus(),
                    ready, v != null && v.isAccessibilityFocused(), restoreFrames,
                    android.os.SystemClock.uptimeMillis() - restoreStarted);
            if (decision == LauncherRuntimeRefresh.WAIT && (v != null || targetKey != null)) {
                restoreFrames++;
                home.postOnAnimation(this);
                return;
            }
            restorePending = false;
            pendingRestoreFocus = null;
            if (v == null || decision != LauncherRuntimeRefresh.RESTORE) return;
            if (phrase.length() > 0) focusWithPhrase(v, phrase);
            else focus(v);
        }
    };

    private View firstHomeView() {
        if (qrView != null && "top".equals(prefs.getString("qr_pos", "top"))) return qrView;
        if (!screenCells.isEmpty()) return screenCells.get(0);
        return firstDockButton();
    }

    /**
     * Đặt tiêu điểm và đọc "tên trang, lời chào, tên mục" trong một câu.
     * Tên gốc của mục được cất riêng và luôn được trả lại (sau 2,5 giây, khi rời màn hình,
     * hoặc trước lần ghép tiếp theo), để chạm vào mục sau đó chỉ nghe tên mục.
     */
    private final java.util.WeakHashMap<View, CharSequence> phraseOriginal = new java.util.WeakHashMap<>();
    private final Runnable phraseRestore = new Runnable() {
        public void run() { restorePhraseViews(); }
    };

    private void restorePhraseViews() {
        if (home != null) home.removeCallbacks(phraseRestore);
        for (Map.Entry<View, CharSequence> e : phraseOriginal.entrySet()) {
            if (e.getKey() != null) e.getKey().setContentDescription(e.getValue());
        }
        phraseOriginal.clear();
    }

    private void focusWithPhrase(final View v, String phrase) {
        restorePhraseViews();
        CharSequence orig = v.getContentDescription();
        phraseOriginal.put(v, orig);
        String label = orig != null ? orig.toString()
                : (v instanceof TextView ? String.valueOf(((TextView) v).getText()) : "");
        v.setContentDescription(phrase + ", " + label);
        focus(v);
        home.postDelayed(phraseRestore, 2500);
    }

    /** Câu đọc khi về màn hình chính. Rỗng: chưa đặt tên trang và lời chào. */
    private String homePhrase() {
        String named = screens.names.size() > screens.current
                ? screens.names.get(screens.current).trim() : "";
        String greeting = prefs.getString(KEY_GREETING, "").trim();
        if (greeting.length() > 0) return screens.title() + ", " + greeting;
        return named;
    }

    // ----- Nhớ tiêu điểm của trình đọc màn hình -----
    // Ghi lại mục trình đọc đang đứng (vùng, trang, mục). Khi quay về, mở đúng trang và đặt lại tiêu điểm.
    private static final String KEY_LAST_FOCUS = "last_focus";
    private String lastFocus = null;
    private String pendingRestoreFocus = null;
    private View srFocus;
    private boolean restorePending = false;
    private String origTitle = "Meridian Launcher";
    private static final String QR_TAG = "__meridian_qr__";

    private void setLastFocus(String value) {
        lastFocus = value;
        if (prefs == null) return;
        if (value == null) prefs.edit().remove(KEY_LAST_FOCUS).apply();
        else prefs.edit().putString(KEY_LAST_FOCUS, value).apply();
    }

    private void rememberFocus(View v) {
        if (restorePending) return;
        rememberFocusDirect(v);
    }

    private void rememberFocusDirect(View v) {
        if (v == null || drawer == null || drawer.getVisibility() == View.VISIBLE) return;
        if (isMoving() || selectMode) return;
        Object tag = v.getTag();
        if (tag instanceof String && ((String) tag).startsWith(QR_TAG)) {
            setLastFocus("q|" + screens.current + "|" + ((String) tag).substring(QR_TAG.length()));
            return;
        }
        if (screenCells.contains(v) && tag instanceof String) {
            setLastFocus("s|" + screens.current + "|" + tag);
            return;
        }
        for (int i = 0; i < dockButtons.length; i++) {
            if (dockButtons[i] == v && dockKeysOnScreen[i] != null) {
                setLastFocus("d|" + docks.current + "|" + dockKeysOnScreen[i]);
                return;
            }
        }
    }

    /** Mục đã nhớ nằm ở trang khác: mở trang đó trước khi đọc tên trang. */
    private void restoreFocusPage() {
        if (lastFocus == null) return;
        String[] f = lastFocus.split("\\|", 3);
        if (f.length < 3) return;
        int p;
        try {
            p = Integer.parseInt(f[1]);
        } catch (Exception e) {
            return;
        }
        if ("s".equals(f[0]) || "q".equals(f[0])) {
            boolean ok = p >= 0 && p < screens.pages.size()
                    && ("q".equals(f[0]) ? (qrById(f[2]) != null && qrById(f[2]).page == p)
                                        : screens.pages.get(p).contains(f[2]));
            if (!ok) {
                setLastFocus(null);
                return;
            }
            if (p != screens.current) {
                screens.current = p;
                renderScreen();
            }
        } else if ("d".equals(f[0])) {
            if (p < 0 || p >= docks.pages.size() || !docks.pages.get(p).contains(f[2])) {
                setLastFocus(null);
                return;
            }
            if (p != docks.current) {
                docks.current = p;
                renderDock();
            }
        }
    }

    private View rememberedView(String focusSpec) {
        if (focusSpec == null) return null;
        String[] f = focusSpec.split("\\|", 3);
        if (f.length < 3) return null;
        if ("q".equals(f[0])) return qrViews.get(f[2]);
        if ("s".equals(f[0])) {
            for (View v : screenCells) if (f[2].equals(v.getTag())) return v;
        } else if ("d".equals(f[0])) {
            for (int i = 0; i < dockButtons.length; i++) {
                if (f[2].equals(dockKeysOnScreen[i])) return dockButtons[i];
            }
        }
        return null;
    }

    // ----- Cài đặt phím nổi (âm lượng, nguồn, điều hướng) -----

    private boolean prefOn(String key, boolean def) {
        return prefs.getBoolean(key, def);
    }

    private void showGreetingDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Ví dụ: Huỳnh Ngọc Nhi");
        input.setText(prefs.getString(KEY_GREETING, ""));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("Lời đọc khi về màn hình chính")
                .setView(input)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String g = input.getText().toString().trim();
                        prefs.edit().putString(KEY_GREETING, g).apply();
                        say(g.length() == 0 ? "Đã tắt lời chào"
                                : "Khi về màn hình chính sẽ đọc: " + screens.title() + ", " + g);
                    }
                })
                .setNeutralButton("Tắt lời chào", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.edit().remove(KEY_GREETING).apply();
                        say("Đã tắt lời chào");
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    void onDestroy() {
        resumed = false;
        destroyed = true;
        cancelDrawerReturn();
        closeSettingsMenus();
        runtimeHandler.removeCallbacksAndMessages(null);
        if (widgets != null) widgets.onDestroy();
        if (stopRuntimeWatch != null) stopRuntimeWatch.run();
        MeridianNotificationService.detach();
        try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(timeReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(unreadReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) {}
    }

    public void onBackPressed() {
        LauncherSettingsNavigation.Page<SettingsMenu> page = settingsNavigation.current();
        if (page != null) {
            if (page.value.dialog.getListView().hasWindowFocus()) page.value.dialog.dismiss();
            return;
        }
        if (drawer == null) return;
        if (isMoving()) {
            cancelMove(true);
            return;
        }
        if (drawer.getVisibility() == View.VISIBLE && openFolderId == null
                && search.getText().length() > 0) {
            search.setText("");
        } else if (drawer.getVisibility() == View.VISIBLE) {
            closeDrawer(true);   // thư mục hoặc danh sách: đóng, vẫn giữ các mục đã chọn
        } else if (selectMode) {
            exitSelect(true);
        }
    }

    void onNewIntent(Intent intent) {
        if (consumeAssistantTool(intent)) return;
        if (home == null || screens == null) return;
        if (intent != null && "com.ngocnhi.meridian.APPLY_VOICE_LAYOUT".equals(intent.getAction())) {
            runtimeHandler.post(refreshRuntime);
            return;
        }
        closeSettingsMenus();
        if (intent != null && ACTION_OPEN_APPS.equals(intent.getAction())) {
            openDrawer();
            return;
        }
        if (intent != null && ACTION_OPEN_NOTIFS.equals(intent.getAction())) {
            openNotifications();
            return;
        }
        if (intent != null && ACTION_OPEN_SETTINGS.equals(intent.getAction())) {
            showLauncherSettings();
            return;
        }

        boolean alreadyHome = resumed;
        closeDrawer(false);
        cancelMove(false);
        if (selectMode) exitSelect(false);
        if (alreadyHome) {
            screens.current = 0; // đang ở màn hình chính mà nhấn Home: về trang 1
            docks.current = 0;
            renderScreen();
            renderDock();
        }
    }

    // =====================================================================
    //  THÔNG TIN GIỜ VÀ PIN
    // =====================================================================

    private String timeText() {
        Locale vi = new Locale("vi", "VN");
        Date now = new Date();
        return new SimpleDateFormat("HH:mm", vi).format(now) + ", "
                + new SimpleDateFormat("EEEE, 'ngày' d 'tháng' M", vi).format(now);
    }

    private String batteryText() {
        if (batteryLevel < 0) return "Pin";
        return "Pin " + batteryLevel + " phần trăm" + (charging ? ", đang sạc" : "");
    }

    private static boolean isInfoKey(String key) {
        return LauncherWidgets.isWidgetKey(key);
    }

    private String networkStatusText() {
        try {
            android.net.ConnectivityManager cm =
                    (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "";
            if (Build.VERSION.SDK_INT >= 23) {
                android.net.Network nw = cm.getActiveNetwork();
                android.net.NetworkCapabilities caps = nw != null ? cm.getNetworkCapabilities(nw) : null;
                if (caps == null) return "Không có mạng";
                if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
                if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mạng di động";
                return "Đã kết nối mạng";
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private int totalUnreadNotifications() {
        if (!ReaderAccess.enabled(this)) return 0;
        int sum = 0;
        for (Integer c : MeridianNotificationService.counts.values()) {
            if (c != null && c > 0) sum += c;
        }
        return sum;
    }

    private String combinedStatusText() {
        StringBuilder sb = new StringBuilder();
        sb.append(timeText()).append(", ").append(batteryText());
        String net = networkStatusText();
        if (!net.isEmpty()) sb.append(", ").append(net);
        int unread = totalUnreadNotifications();
        if (unread > 0) sb.append(", ").append(unread).append(" thông báo chưa đọc");
        if (timerStatus != null && !timerStatus.isEmpty()) sb.append(", ").append(timerStatus);
        return sb.toString();
    }

    private String infoText(String key) {
        if (widgets != null) return widgets.getDisplayText(key);
        if (INFO_TIME.equals(key)) return timeText();
        if (INFO_STATUS.equals(key)) return combinedStatusText();
        return batteryText();
    }

    private String infoName(String key) {
        if (widgets != null) return widgets.getTitle(key);
        if (INFO_TIME.equals(key)) return "Giờ và ngày";
        if (INFO_STATUS.equals(key)) return "Trạng thái tổng hợp";
        return "Pin";
    }

    /** Cập nhật chữ tại chỗ, không dựng lại màn hình (giữ nguyên tiêu điểm). */
    private void refreshInfoViews() {
        for (TextView tv : infoViews) {
            Object k = tv.getTag();
            if (!(k instanceof String)) continue;
            String text = infoText((String) k);
            // The spoken page greeting can temporarily override the actual
            // TextView. Don't leave its old "no hits" label over a new result.
            if (LauncherWidgets.W_NEARBY.equals(k) && !text.contentEquals(tv.getText())
                    && phraseOriginal.containsKey(tv)) {
                tv.setContentDescription(phraseOriginal.remove(tv));
            }
            tv.setText(text);
        }
    }

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            batteryLevel = (level >= 0 && scale > 0) ? level * 100 / scale : -1;
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            refreshInfoViews();
        }
    };

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            refreshInfoViews();
        }
    };

    private static final String HOME_SEED = "auto_home_first_setup";
    private static final String HOME_SINCE = "auto_home_since";
    private static final String HOME_SEEN = "auto_home_seen";
    private static final String HOME_PENDING = "auto_home_pending";

    private boolean autoAddEnabled() {
        return prefs.getBoolean("auto_add_new", true);
    }

    private void setAutoAddEnabled(boolean enabled) {
        if (autoAddEnabled() == enabled) return;
        // Re-enabling covers future installs only, never a request to refill the desktop.
        prefs.edit().putBoolean("auto_add_new", enabled).remove(HOME_SEED).remove(HOME_PENDING)
                .putLong(HOME_SINCE, System.currentTimeMillis()).apply();
    }

    private boolean nativeHomeApp(AppItem app) {
        return app.className != null && app.packageName != null && app.pluginId == null
                && !getPackageName().equals(app.packageName)
                && android.os.Process.myUserHandle().equals(app.userHandle);
    }

    private long firstInstall(String pkg) {
        try { return getPackageManager().getPackageInfo(pkg, 0).firstInstallTime; }
        catch (PackageManager.NameNotFoundException | RuntimeException missing) { return -1; }
    }

    private boolean syncNativeHome(Intent event) {
        if (!homeLayoutLoaded) return false;
        boolean enabled = autoAddEnabled();
        Set<String> seen = prefs.getStringSet(HOME_SEEN, Collections.emptySet());
        Set<String> pending = prefs.getStringSet(HOME_PENDING, Collections.emptySet());
        LauncherHomeAutoAdd policy = new LauncherHomeAutoAdd(seen, pending);
        String pkg = event == null || event.getData() == null ? null : event.getData().getSchemeSpecificPart();
        if (pkg != null && !getPackageName().equals(pkg)
                && (Intent.ACTION_PACKAGE_ADDED.equals(event.getAction())
                    || Intent.ACTION_PACKAGE_REMOVED.equals(event.getAction()))) {
            policy.packageEvent(pkg, Intent.ACTION_PACKAGE_ADDED.equals(event.getAction()),
                    event.getBooleanExtra(Intent.EXTRA_REPLACING, false), enabled);
        }
        SharedPreferences.Editor edit = prefs.edit();
        boolean changed = false;
        android.os.UserManager user = getSystemService(android.os.UserManager.class);
        // An unavailable launcher query must not consume the first-run opportunity.
        if (user != null && !user.isUserUnlocked()) primaryAppsLoaded = false;
        if (primaryAppsLoaded) {
            Set<String> installed = new HashSet<>(), placed = new HashSet<>();
            Map<String,String> visible = new java.util.LinkedHashMap<>();
            for (AppItem app : appsByKey.values()) if (nativeHomeApp(app)) installed.add(app.packageName);
            for (AppItem app : allApps) if (nativeHomeApp(app)) visible.putIfAbsent(app.packageName, app.key);
            for (String key : allPlacedKeys()) {
                if (key == null || key.indexOf('#') >= 0 || key.indexOf(':') >= 0) continue;
                ComponentName component = ComponentName.unflattenFromString(key);
                if (component != null) placed.add(component.getPackageName());
            }
            if (!installed.isEmpty()) {
                long since = prefs.getLong(HOME_SINCE, 0);
                boolean seed = prefs.getBoolean(HOME_SEED, false);
                List<String> additions = policy.plan(visible, installed, placed, seed, since,
                        enabled, layoutLocked(), this::firstInstall);
                for (String key : additions) insertHomeIcon(key);
                if (!additions.isEmpty()) {
                    screens.save();
                    changed = true;
                    if (pkg != null && additions.size() == 1) say("Đã thêm " + nameOf(additions.get(0)) + " vào màn hình chính");
                }
                if (since == 0) edit.putLong(HOME_SINCE, System.currentTimeMillis());
                if (seed) edit.remove(HOME_SEED);
            }
        }
        if (!seen.equals(policy.seen)) edit.putStringSet(HOME_SEEN, policy.seen);
        if (!pending.equals(policy.pending)) edit.putStringSet(HOME_PENDING, policy.pending);
        edit.apply();
        return changed;
    }

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            shortcutCache.clear();
            loadApps();
            syncNativeHome(i);
            renderScreen();
            renderDock();
            placePendingItems();
        }
    };

    // =====================================================================
    //  DANH SÁCH ỨNG DỤNG
    // =====================================================================

    private void loadApps() {
        loadApps(discoverStoreApps());
        // A drawer refresh can be the first successful query after an empty initial result.
        if (homeLayoutLoaded && primaryAppsLoaded && prefs.getBoolean(HOME_SEED, false)
                && syncNativeHome(null)) renderScreen();
    }

    private void loadApps(Map<String, String> installed) {
        storeApps = installed;
        Set<String> favs = prefs.getStringSet(KEY_FAV, new HashSet<String>());
        Set<String> hidden = prefs.getStringSet(KEY_HIDDEN, new HashSet<String>());

        PackageManager pm = getPackageManager();
        LauncherDrawerQuery query = new LauncherDrawerQuery(this);
        query.collect(appsByKey.values(), allPlacedKeys());
        primaryAppsLoaded = query.primaryLoaded;
        allApps.clear();
        appsByKey.clear();
        for (AppItem a : query.entries.values()) {
            boolean current = android.os.Process.myUserHandle().equals(a.userHandle);
            if (current && isStoreComponent(a.packageName, a.className)) continue;
            String custom = prefs.getString(KEY_NAME_PREFIX + a.key, null);
            if ((custom == null || custom.isEmpty()) && current) {
                custom = prefs.getString(KEY_NAME_PREFIX + a.packageName, null);
            }
            a.label = custom != null && !custom.isEmpty() ? custom : a.origLabel;
            a.favorite = favs.contains(a.key) || (current && favs.contains(a.packageName));
            appsByKey.put(a.key, a);
            if (!hidden.contains(a.key) && !(current && hidden.contains(a.packageName))) allApps.add(a);
        }
        for (Map.Entry<String, String> entry : storeApps.entrySet()) {
            String id = entry.getKey();
            addInstalledPluginApp(id, storeKey(id), entry.getValue(), favs, hidden);
        }
        addPinnedShortcutItems();
        addPinnedCommandItems();

        final String sortMode = prefs.getString("drawer_sort", "fav_name");
        final Map<String, Long> installTimes = new HashMap<>();
        if ("recent".equals(sortMode)) {
            for (AppItem item : allApps) {
                if (item.packageName != null && !installTimes.containsKey(item.packageName)) {
                    long t = 0L;
                    try {
                        t = pm.getPackageInfo(item.packageName, 0).firstInstallTime;
                    } catch (Exception ignored) {
                    }
                    installTimes.put(item.packageName, t);
                } else if (item.pluginId != null && !installTimes.containsKey(item.key)) {
                    installTimes.put(item.key, getPluginInstallTime(item.pluginId));
                }
            }
        }
        final Collator collator = Collator.getInstance(new Locale("vi", "VN"));
        Collections.sort(allApps, new Comparator<AppItem>() {
            public int compare(AppItem x, AppItem y) {
                if ("recent".equals(sortMode)) {
                    long tx = x.packageName != null ? installTimes.getOrDefault(x.packageName, 0L)
                            : (x.pluginId != null ? installTimes.getOrDefault(x.key, 0L) : 0L);
                    long ty = y.packageName != null ? installTimes.getOrDefault(y.packageName, 0L)
                            : (y.pluginId != null ? installTimes.getOrDefault(y.key, 0L) : 0L);
                    if (tx != ty) return Long.compare(ty, tx);
                } else if ("fav_name".equals(sortMode)) {
                    if (x.favorite != y.favorite) return x.favorite ? -1 : 1;
                }
                return collator.compare(x.label, y.label);
            }
        });
        applyFilter();
    }

    private void applyFilter() {
        shown.clear();
        if (openFolderId != null) {
            Folder f = folders.get(openFolderId);
            if (f != null) shown.addAll(folderItems(f));
            renderFolderContents(f, shown);
            adapter.notifyDataSetChanged();
            return;
        }
        String q = normalize(search.getText().toString().trim());
        String sortMode = prefs.getString("drawer_sort", "fav_name");
        boolean useAlphaHeaders = q.isEmpty() && !"recent".equals(sortMode) && !gridMode();
        String lastHeader = null;
        for (AppItem a : allApps) {
            if (q.isEmpty() || normalize(a.label).contains(q) || normalize(a.origLabel).contains(q)) {
                if (useAlphaHeaders) {
                    String hdr = ("fav_name".equals(sortMode) && a.favorite)
                            ? "Yêu thích" : sectionLetterOf(a.label);
                    if (!hdr.equals(lastHeader)) {
                        AppItem h = new AppItem();
                        h.isSectionHeader = true;
                        h.label = hdr;
                        shown.add(h);
                        lastHeader = hdr;
                    }
                }
                shown.add(a);
            }
        }
        if (!q.isEmpty() && prefs.getBoolean("universal_search", true) && !commandSearchResults.isEmpty() && ReaderAccess.enabled(this)) {
            AppItem heading = new AppItem();
            heading.isSectionHeader = true;
            heading.label = "Lệnh Meridian";
            shown.add(heading);
            shown.addAll(commandSearchResults);
        }
        if (q.length() >= 2 && prefs.getBoolean("universal_search", true) && ReaderAccess.enabled(this)) {
            List<AppItem> fileHits = searchFilesAndPinned(q);
            if (!fileHits.isEmpty()) {
                AppItem heading = new AppItem();
                heading.isSectionHeader = true;
                heading.label = "Tệp và thư mục";
                shown.add(heading);
                shown.addAll(fileHits);
            }
        }
        adapter.notifyDataSetChanged();
        syncDrawerContent();
        renderAllApps();
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        n = n.replaceAll("\\p{M}", "");
        return n.replace('đ', 'd');
    }

    private void launchApp(final AppItem a) {
        String lockKey = appLockKey(a);
        if (lockKey != null && isLockedKey(lockKey)) {
            authenticateThen("Mở " + a.label, () -> launchUnlockedApp(a));
            return;
        }
        launchUnlockedApp(a);
    }

    private List<AppItem> searchFilesAndPinned(String q) {
        List<AppItem> out = new ArrayList<>();
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        try {
            java.io.File pinFile = new java.io.File(getFilesDir(), "fm_pinned_export.json");
            if (pinFile.isFile()) {
                byte[] b = new byte[(int) Math.min(pinFile.length(), 65536)];
                try (java.io.FileInputStream in = new java.io.FileInputStream(pinFile)) {
                    int n = in.read(b);
                    if (n > 0) {
                        org.json.JSONArray arr = new org.json.JSONArray(new String(b, 0, n, "UTF-8"));
                        for (int i = 0; i < arr.length(); i++) {
                            String fp = arr.optString(i, "");
                            java.io.File f = new java.io.File(fp);
                            if (f.exists() && normalize(f.getName()).contains(q) && seen.add(f.getAbsolutePath())) {
                                AppItem it = new AppItem();
                                it.label = f.getName() + (f.isDirectory() ? " (Thư mục đã ghim)" : " (Tệp đã ghim)");
                                it.origLabel = f.getName();
                                it.filePath = f.getAbsolutePath();
                                out.add(it);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        java.io.File extRoot = android.os.Environment.getExternalStorageDirectory();
        java.io.File[] dirs = new java.io.File[]{
            new java.io.File(extRoot, "Download"),
            new java.io.File(extRoot, "Documents"),
            new java.io.File(extRoot, "Recordings/Meridian")
        };
        for (java.io.File d : dirs) {
            if (!d.isDirectory()) continue;
            java.io.File[] list = d.listFiles();
            if (list == null) continue;
            for (java.io.File f : list) {
                if (f.getName().startsWith(".")) continue;
                if (normalize(f.getName()).contains(q) && seen.add(f.getAbsolutePath())) {
                    AppItem it = new AppItem();
                    it.label = f.getName() + (f.isDirectory() ? " (Thư mục)" : " (Tệp trong " + d.getName() + ")");
                    it.origLabel = f.getName();
                    it.filePath = f.getAbsolutePath();
                    out.add(it);
                }
            }
        }
        return out;
    }

    private static final String PHONE_CLASS = "com.khiemthi.dienthoai.MainActivity";
    private static final String SMS_CLASS = "com.google.android.accessibility.talkback.appstore.MeridianSmsActivity";
    private static final String PHONE_ID = "meridian_phone";
    private static final String SMS_ID = "meridian_sms";
    private static final String FILES_ID = "meridian_file_manager";
    private Map<String, String> storeApps = Collections.emptyMap();

    private boolean isStoreComponent(String pkg, String cls) {
        return getPackageName().equals(pkg) && cls != null
                && (cls.endsWith(".MeridianLauncherActivity") || SMS_CLASS.equals(cls) || PHONE_CLASS.equals(cls));
    }

    private String storeKey(String id) {
        if (PHONE_ID.equals(id)) return new ComponentName(getPackageName(), PHONE_CLASS).flattenToString();
        return "plugin:" + id;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> discoverStoreApps() {
        try {
            return (Map<String, String>) PluginManager.class.getMethod("launcherApps", Context.class)
                    .invoke(null, this);
        } catch (NoSuchMethodException legacy) {
            Map<String, String> apps = new java.util.LinkedHashMap<>();
            apps.put(PHONE_ID, "Điện thoại Meridian");
            apps.put(SMS_ID, "Tin nhắn Meridian");
            apps.put(FILES_ID, "Quản lý tệp");
            apps.put("meridian_radio", "Radio Meridian");
            apps.put("meridian_recorder", "Ghi âm và quay video");
            apps.put("casio_calculator", "Máy tính");
            apps.keySet().removeIf(id -> !PluginManager.isInstalled(this, id));
            return apps;
        } catch (ReflectiveOperationException | RuntimeException error) {
            return storeApps;
        }
    }

    private Intent storeIntent(String id) throws ReflectiveOperationException {
        try {
            return (Intent) PluginManager.class.getMethod("launcherIntent", Context.class, String.class)
                    .invoke(null, this, id);
        } catch (NoSuchMethodException legacy) {
            Intent intent = new Intent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (SMS_ID.equals(id)) return intent.setClassName(getPackageName(), SMS_CLASS);
            if (PHONE_ID.equals(id)) return intent.setClassName(getPackageName(), PHONE_CLASS);
            return intent.setClassName(getPackageName(), "com.google.android.accessibility.talkback.appstore.PluginAppActivity")
                    .putExtra("meridian_plugin_id", id).setData(Uri.parse("meridian-plugin://" + id))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT);
        }
    }

    private static String appPrefKey(AppItem a) {
        if (a == null) return null;
        if (a.shortcutId != null || a.pluginId != null || a.meridianCommand != null) return a.key;
        if (!LauncherShortcutProfile.personal(a.userHandle)) return a.key;
        return a.packageName != null && !a.packageName.isEmpty() ? a.packageName : a.key;
    }

    private static String appLockKey(AppItem a) {
        String pk = appPrefKey(a);
        return pk != null && !pk.isEmpty() ? ("app:" + pk) : null;
    }

    private long getPluginInstallTime(String pluginId) {
        java.io.File dir = PluginManager.activePluginDir(this, pluginId);
        return dir == null ? 0L : dir.lastModified();
    }

    private void addInstalledPluginApp(
            String pluginId, String key, String defaultLabel, Set<String> favs, Set<String> hidden) {
        AppItem fm = new AppItem();
        fm.key = key;
        fm.origLabel = defaultLabel;
        String custom = prefs.getString(KEY_NAME_PREFIX + key, null);
        fm.label = (custom != null && custom.length() > 0) ? custom : fm.origLabel;
        fm.pluginId = pluginId;
        fm.favorite = favs.contains(key);
        appsByKey.put(key, fm);
        if (!hidden.contains(key) && !(PHONE_ID.equals(pluginId) && hidden.contains(getPackageName()))) allApps.add(fm);
    }

    private boolean isKeyPlacedAnywhere(String key) {
        if (docks != null) {
            for (List<String> page : docks.pages) {
                if (page.contains(key)) return true;
            }
        }
        if (screens != null) {
            for (List<String> page : screens.pages) {
                if (page.contains(key)) return true;
            }
        }
        if (folders != null) {
            for (Folder f : folders.values()) {
                if (f.items.contains(key)) return true;
            }
        }
        return false;
    }

    private void insertHomeIcon(String key) {
        int targetScreen = -1;
        for (int i = 0; i < screens.pages.size(); i++) {
            if (filled(screens.pages.get(i)) < screens.max) {
                targetScreen = i;
                break;
            }
        }
        if (targetScreen < 0) {
            screens.pages.add(new ArrayList<String>());
            screens.names.add("");
            targetScreen = screens.pages.size() - 1;
        }
        placeInScreen(screens.pages.get(targetScreen), key);
    }

    private boolean migrateSmsShortcut(String oldKey) {
        String key = storeKey(SMS_ID);
        boolean placed = isKeyPlacedAnywhere(key);
        boolean changed = false;
        for (List<String> page : screens.pages) {
            changed |= LauncherPluginHomePlacement.migrateShortcut(
                    page, oldKey, key, placed, gridMode() ? EMPTY : null);
            placed |= page.contains(key);
        }
        for (List<String> page : docks.pages) {
            changed |= LauncherPluginHomePlacement.migrateShortcut(page, oldKey, key, placed, null);
            placed |= page.contains(key);
        }
        for (Folder folder : folders.values()) {
            changed |= LauncherPluginHomePlacement.migrateShortcut(folder.items, oldKey, key, placed, null);
            placed |= folder.items.contains(key);
        }
        return changed;
    }

    private boolean syncStoreApps(Map<String, String> installed) {
        android.os.UserManager user = getSystemService(android.os.UserManager.class);
        if (user != null && !user.isUserUnlocked()) return false;
        boolean changed = !installed.equals(storeApps);
        if (changed) loadApps(installed);
        Set<String> placed = new HashSet<>();
        for (List<String> page : screens.pages) placed.addAll(page);
        for (List<String> page : docks.pages) placed.addAll(page);
        for (Folder folder : folders.values()) placed.addAll(folder.items);
        String oldSms = new ComponentName(getPackageName(), SMS_CLASS).flattenToString();
        boolean layoutChanged = false;
        if (placed.contains(oldSms) && installed.containsKey(SMS_ID)) {
            layoutChanged = migrateSmsShortcut(oldSms);
            placed.add(storeKey(SMS_ID));
        }
        for (String key : placed) {
            if (key == null) continue;
            String id = key.startsWith("plugin:") ? key.substring(7)
                    : key.equals(storeKey(PHONE_ID)) ? PHONE_ID : key.equals(oldSms) ? SMS_ID : null;
            if (id == null || installed.containsKey(id)) continue;
            if (PluginManager.activePluginDir(this, id) != null) continue;
            while (isKeyPlacedAnywhere(key)) removeEverywhere(key);
            layoutChanged = true;
        }
        if (layoutChanged) {
            screens.save();
            docks.save();
            saveFolders();
        }
        Set<String> hidden = prefs.getStringSet(KEY_HIDDEN, Collections.emptySet());
        boolean autoAdd = autoAddEnabled();
        for (String id : installed.keySet()) {
            String key = storeKey(id);
            java.io.File dir = PluginManager.activePluginDir(this, id);
            java.io.File marker = LauncherPluginHomePlacement.marker(dir, LauncherPluginHomePlacement.markerName(id));
            if (marker == null || marker.isFile()) continue;
            boolean skipped = hidden.contains(key) || (PHONE_ID.equals(id) && hidden.contains(getPackageName()))
                    || (SMS_ID.equals(id) && hidden.contains(oldSms));
            if (FILES_ID.equals(id)) {
                skipped |= prefs.getBoolean("fm_home_pinned_v2", false) || prefs.getBoolean("fm_dock_pinned_v1", false);
            }
            LauncherPluginHomePlacement.Action action = LauncherPluginHomePlacement.plan(
                    true, false, placed.contains(key), skipped, autoAdd, layoutLocked());
            if (action == LauncherPluginHomePlacement.Action.NONE) continue;
            if (action == LauncherPluginHomePlacement.Action.ADD) {
                insertHomeIcon(key);
                screens.save();
                changed = true;
            }
            try {
                marker.createNewFile();
            } catch (java.io.IOException ignored) {
            }
        }
        if (prefs.contains("fm_home_pinned_v2") || prefs.contains("fm_dock_pinned_v1")) {
            prefs.edit().remove("fm_home_pinned_v2").remove("fm_dock_pinned_v1").apply();
        }
        return changed || layoutChanged;
    }

    /** Call only after Android accepted the launch. A counter refresh must never retry a launch. */
    private void appOpened(AppItem app) {
        if (!ReaderAccess.enabled(this)) return;
        if (!LauncherShortcutProfile.personal(app.userHandle)) return;
        runtimeRefresh.request(); // Discard a snapshot that was already in flight.
        try {
            MeridianNotificationService.opened(notifKey(app),System.currentTimeMillis());
        } catch (RuntimeException ignored) {
            Log.w("MeridianLauncher","Could not refresh Launcher counters");
        }
    }

    private static String drawerItemKey(AppItem item) {
        return item.filePath == null ? item.key : "file:" + item.filePath;
    }

    private void launchedFromDrawer(AppItem item) {
        if (search != null) search.removeCallbacks(focusDrawerSearch);
        if (drawerReturn.closeAfterLaunch(drawer != null && drawer.getVisibility() == View.VISIBLE,
                openFolderId != null, drawerItemKey(item))) closeDrawer(false);
    }

    private void cancelDrawerReturn() {
        drawerReturn.clear();
        if (drawer != null) drawer.removeCallbacks(restoreDrawerItem);
        if (search != null) search.removeCallbacks(focusDrawerSearch);
    }

    private void scheduleDrawerReturn() {
        if (drawer == null || drawerReturn.target(resumed, host.hasWindowFocus()) == null) return;
        drawer.removeCallbacks(restoreDrawerItem);
        drawerRestoreFrames = 0;
        drawer.post(restoreDrawerItem);
    }

    private final Runnable restoreDrawerItem = new Runnable() {
        @Override public void run() {
            String key = drawerReturn.target(resumed, host.hasWindowFocus());
            if (key == null || destroyed) return;
            if (drawer.getVisibility() != View.VISIBLE || openFolderId != null
                    || settingsNavigation.current() != null) {
                drawerReturn.clear();
                return;
            }
            View target = null;
            if (showingAllApps()) {
                for (View cell : appSurface.cells()) {
                    if (key.equals(cell.getTag())) {
                        target = cell;
                        break;
                    }
                }
            } else {
                AbsListView active = activeDrawerList();
                for (int i = 0; i < shown.size(); i++) {
                    if (!key.equals(drawerItemKey(shown.get(i)))) continue;
                    View row = active.getChildAt(i - active.getFirstVisiblePosition());
                    if (row != null && key.equals(row.getTag())) target = row;
                    else if (drawerRestoreFrames == 0) active.setSelection(i);
                    break;
                }
            }
            if (target != null && target.isShown() && target.isLaidOut() && !target.isLayoutRequested()) {
                drawerReturn.clear();
                if (!target.isAccessibilityFocused()) focus(target);
            } else if (++drawerRestoreFrames < 8) {
                drawer.postOnAnimation(this);
            } else {
                drawerReturn.clear();
            }
        }
    };

    private final Runnable focusDrawerSearch = this::focusDrawerSearchIfVisible;

    private void focusDrawerSearchIfVisible() {
        if (!destroyed && resumed && drawer.getVisibility() == View.VISIBLE && openFolderId == null
                && settingsNavigation.current() == null) {
            for (View cell : appSurface.cells()) if (cell.isAccessibilityFocused()) return;
            focus(search);
        }
    }

    private void launchUnlockedApp(final AppItem a) {
        if (a.pluginId != null) {
            try {
                if (!PluginManager.isInstalled(this, a.pluginId)) {
                    syncStoreApps(discoverStoreApps());
                    say("Ứng dụng chưa được cài đặt");
                    return;
                }
                startActivity(storeIntent(a.pluginId));
                launchedFromDrawer(a);
            } catch (Exception e) {
                say("Không mở được " + a.origLabel);
            }
            return;
        }
        if (a.filePath != null) {
            try {
                java.io.File f = new java.io.File(a.filePath);
                java.io.File targetDir = f.isDirectory() ? f : f.getParentFile();
                Intent i = storeIntent(FILES_ID);
                if (targetDir != null) i.putExtra("path", targetDir.getAbsolutePath());
                if (!f.isDirectory()) {
                    i.putExtra("focus_name", f.getName());
                    i.putExtra("action", "open_file");
                    i.putExtra("file_path", f.getAbsolutePath());
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
                launchedFromDrawer(a);
            } catch (Exception e) {
                say("Không mở được " + a.origLabel + " trong Quản lý tệp");
            }
            return;
        }
        if (a.meridianCommand != null) {
            try {
                if (!ReaderAccess.allow(this)) return;
                runtime.runMeridianCommand(a.meridianCommand);
                if (drawer != null && drawer.getVisibility() == View.VISIBLE) closeDrawer(false);
            } catch (RuntimeException | LinkageError e) {
                say("Không chạy được lệnh " + a.origLabel);
            }
            return;
        }
        if (a.shortcutId != null) {
            launchPinnedShortcut(a);
            return;
        }
        try {
            if (a.userHandle != null && !android.os.Process.myUserHandle().equals(a.userHandle)) {
                LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
                if (la == null) return;
                la.startMainActivity(new ComponentName(a.packageName, a.className), a.userHandle, null, null);
            } else {
                Intent i = a.systemSettingsAction ? new Intent(Settings.ACTION_SETTINGS)
                        : new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(a.packageName, a.className);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
                appOpened(a);
            }
            launchedFromDrawer(a);
        } catch (Exception e) {
            say("Không mở được " + a.label);
        }
    }

    private boolean showingAllApps() {
        return openFolderId == null && search != null && search.getText().toString().trim().isEmpty();
    }

    private void syncDrawerContent() {
        if (appSurface == null || search == null) return;
        boolean all = showingAllApps();
        boolean filtered = openFolderId == null && !all;
        list.setVisibility(filtered && gridMode() ? View.VISIBLE : View.GONE);
        drawerListView.setVisibility(filtered && !gridMode() ? View.VISIBLE : View.GONE);
        appSurface.setVisibility(all ? View.VISIBLE : View.GONE);
        if (!all) appSurface.clear();
        updateDrawerTraversal();
    }

    private void renderAllApps() {
        if (!showingAllApps() || drawer.getVisibility() != View.VISIBLE) return;
        boolean grid = gridMode();
        int columns = grid ? Math.max(1,gridCols()) : 1;
        String focused = null;
        for (LauncherDrawerSurface.Cell cell : appSurface.cells()) {
            if (cell.isAccessibilityFocused() && cell.getTag() instanceof String) focused = (String)cell.getTag();
        }
        appSurface.begin(columns, grid ? Math.max(1,gridRows()) : 0);
        for (int i = 0; i < shown.size(); i++) {
            AppItem item = shown.get(i);
            LauncherDrawerSurface.Cell cell = appSurface.addItem();
            if (item.isSectionHeader) {
                cell.setText(item.label);
                cell.setTextSize(13);
                cell.setMinHeight(44);
                cell.setTextColor(0xFFBBBBBB);
                markAsHeadingWithRow(cell,i);
                continue;
            }
            cell.setTag(item.key);
            cell.setTag(TAG_GRID_POS,new int[]{i/columns,i%columns});
            cell.setTag(TAG_SELECTED_STATE,selectMode && selected.contains(item.key));
            cell.setText(labelFor(item));
            cell.setOnClickListener(v -> {
                if (item.isSettingsEntry) showLauncherSettings();
                else if (selectMode) toggleSelect(item);
                else launchApp(item);
            });
            cell.setOnLongClickListener(v -> {
                if (item.isSettingsEntry) showLauncherSettings();
                else beginDragOrMenu(item.key,SRC_DRAWER,item.label,() -> actionsForListItem(item));
                return true;
            });
            if (!item.isSettingsEntry) attachActions(cell, () -> actionsForListItem(item));
            if (focused != null && focused.equals(item.key)) {
                cell.post(() -> {
                    if (!destroyed && cell.isShown() && cell.hasWindowFocus() && !search.isAccessibilityFocused())
                        focus(cell);
                });
            }
        }
    }


    private void openDrawer() {
        if (drawer == null) return;
        cancelDrawerReturn();
        openFolderId = null;
        syncDrawerGrid();
        if (search.getText().length() > 0) search.setText("");
        loadApps();
        updateDrawerHeader();
        setPaneTitle(drawer, "Danh sách ứng dụng");
        boolean opening = drawer.getVisibility() != View.VISIBLE;
        drawer.setVisibility(View.VISIBLE);
        if (opening) renderAllApps();
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        resetDrawerScrollToTop();
        search.postDelayed(focusDrawerSearch, 150);
    }

    private void resetDrawerScrollToTop() {
        if (showingAllApps()) { appSurface.scrollTo(0,0); return; }
        final AbsListView active = activeDrawerList();
        if (active == null) return;
        if (active instanceof ListView) {
            ((ListView) active).setSelectionFromTop(0, 0);
        } else {
            active.setSelection(0);
        }
        active.scrollTo(0, 0);
        active.post(() -> {
            if (destroyed || drawer == null || drawer.getVisibility() != View.VISIBLE || openFolderId != null) {
                return;
            }
            AbsListView current = activeDrawerList();
            if (current instanceof ListView) {
                ((ListView) current).setSelectionFromTop(0, 0);
            } else if (current != null) {
                current.setSelection(0);
            }
            if (current != null) {
                current.scrollTo(0, 0);
            }
        });
    }

    private void updateDrawerHeader() {
        boolean inFolder = openFolderId != null;
        drawerTitle.setVisibility(inFolder ? View.VISIBLE : View.GONE);
        allAppsButton.setVisibility(inFolder ? View.VISIBLE : View.GONE);
        drawerMoreBtn.setVisibility(inFolder ? View.GONE : View.VISIBLE);
        drawerTopBar.setVisibility(inFolder ? View.GONE : View.VISIBLE);
        folderScroll.setVisibility(inFolder ? View.VISIBLE : View.GONE);
        syncDrawerContent();
    }

    private AbsListView activeDrawerList() {
        return gridMode() ? list : drawerListView;
    }

    private LauncherDrawerSearchPlacement drawerSearchPlacement() {
        return LauncherDrawerSearchPlacement.fromPreference(
                prefs.getString(KEY_DRAWER_SEARCH_POSITION, ""));
    }

    private void applyDrawerSearchPlacement() {
        if (drawer == null || drawerTopBar == null || drawerMoreBtn == null) return;
        LauncherDrawerSearchPlacement placement = drawerSearchPlacement();
        int current = drawer.indexOfChild(drawerTopBar);
        int desired = placement.insertionIndex(drawer.indexOfChild(drawerMoreBtn),
                drawer.getChildCount() - (current >= 0 ? 1 : 0));
        if (current != desired) {
            if (current >= 0) drawer.removeView(drawerTopBar);
            drawer.addView(drawerTopBar, desired, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        updateDrawerTraversal();
    }

    private void updateDrawerTraversal() {
        if (openFolderId != null) {
            if (allAppsButton != null && drawerTitle != null) {
                allAppsButton.setAccessibilityTraversalAfter(drawerTitle.getId());
            }
            if (folderScroll != null && allAppsButton != null) {
                folderScroll.setAccessibilityTraversalAfter(allAppsButton.getId());
            }
        } else {
            View active = showingAllApps() ? appSurface : activeDrawerList();
            if (active == null || drawerMoreBtn == null || search == null || clearSearchBtn == null) return;
            LauncherDrawerSearchPlacement placement = drawerSearchPlacement();
            boolean clearVisible = clearSearchBtn.getVisibility() == View.VISIBLE;
            int moreId = drawerMoreBtn.getId();
            int searchId = search.getId();
            int clearId = clearSearchBtn.getId();
            int previousForApps = placement.previousForApps(moreId, searchId, clearId, clearVisible);
            active.setAccessibilityTraversalAfter(previousForApps);
            search.setAccessibilityTraversalAfter(placement.previousForSearch(moreId, active.getId()));
            clearSearchBtn.setAccessibilityTraversalAfter(searchId);
        }
    }

    private void closeDrawer(boolean announce) {
        cancelDrawerReturn();
        if (drawer == null || drawer.getVisibility() != View.VISIBLE) return;
        drawer.setVisibility(View.GONE);
        appSurface.clear();
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        openFolderId = null;
        updateDrawerHeader();
        if (search.getText().length() > 0) search.setText("");
        AbsListView active = activeDrawerList();
        if (active instanceof ListView) {
            ((ListView) active).setSelectionFromTop(0, 0);
        } else if (active != null) {
            active.setSelection(0);
        }
        if (active != null) active.scrollTo(0, 0);
        if (announce) say(screens.title());
        focusFirstOnHome();
    }

    // =====================================================================
    //  MÀN HÌNH PHÍA TRÊN
    // =====================================================================

    private void renderScreen() {
        if (screenArea == null) return;
        restorePhraseViews();
        screenArea.removeAllViews();
        infoViews.clear();
        screenCells.clear();
        gridSlots.clear();
        final boolean grid = gridMode();
        final View[] slotViews = new View[grid ? screenCap() : 0];
        final List<String> page = screens.page();
        int added = 0;
        for (int idx = 0; idx < page.size(); idx++) {
            final String key = page.get(idx);
            final boolean isInfo = isInfoKey(key);
            final boolean isFolder = key.startsWith(FOLDER_PREFIX);
            final Folder folder = isFolder ? folders.get(key.substring(FOLDER_PREFIX.length())) : null;
            final AppItem a = (isInfo || isFolder) ? null : appsByKey.get(key);
            if (!isInfo && !isFolder && a == null) continue; // ứng dụng đã bị gỡ
            if (isFolder && folder == null) continue;

            TextView tv = new TextView(this);
            if (grid) {
                tv.setTextSize(16);
                tv.setGravity(Gravity.CENTER);
                tv.setMaxLines(3);
            } else {
                tv.setTextSize(22);
                tv.setMinHeight(110);
                tv.setGravity(Gravity.CENTER_VERTICAL);
            }
            tv.setPadding(8, 8, 8, 8);
            tv.setFocusable(true);
            tv.setClickable(true);
            tv.setLongClickable(true);
            tv.setTag(key);
            int gCols = gridCols();
            int cellRow = grid ? (idx / gCols) : idx;
            int cellCol = grid ? (idx % gCols) : 0;
            tv.setTag(TAG_GRID_POS, new int[]{cellRow, cellCol});
            tv.setTag(TAG_SELECTED_STATE, a != null && selectMode && selected.contains(a.key));
            if (isInfo) {
                tv.setText(infoText(key));
                infoViews.add(tv);
            } else if (isFolder) {
                tv.setText(folderLabel(folder));
            } else {
                tv.setText(labelFor(a));
            }
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (isMoving()) {
                        moveTapScreenItem(key);
                        return;
                    }
                    if (isInfo) {
                        rememberFocusDirect(v);
                        if (widgets != null) widgets.onWidgetClick(key);
                        else {
                            refreshInfoViews();
                            say(infoText(key));
                        }
                    } else if (isFolder) {
                        rememberFocusDirect(v);
                        openFolder(folder.id);
                    } else if (selectMode) {
                        toggleSelect(a);
                    } else {
                        rememberFocusDirect(v);
                        launchApp(a);
                    }
                }
            });
            tv.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    String title = isInfo ? infoName(key) : (isFolder ? folder.name : a.label);
                    beginDragOrMenu(key, SRC_SCREEN, title, new ActionProvider() {
                        public List<QuickAction> get() { return actionsForScreenItem(key); }
                    });
                    return true;
                }
            });
            attachActions(tv, new ActionProvider() {
                public List<QuickAction> get() { return actionsForScreenItem(key); }
            });
            screenCells.add(tv);
            if (grid && idx < slotViews.length) slotViews[idx] = tv;
            added++;
        }
        if (isMoving()) {
            // Đang di chuyển: cho chọn cả ô trống (lưới) hoặc chỗ cuối trang (danh sách)
            if (grid) {
                for (int i = 0; i < slotViews.length; i++) {
                    if (slotViews[i] == null) slotViews[i] = makeMoveSlot(posText(i) + ", ô trống", SLOT_TAG + i);
                }
            } else if (!screens.isFull() || page.contains(moveKey)) {
                int n = page.contains(moveKey) ? filled(page) : filled(page) + 1;
                screenCells.add(makeMoveSlot("Cuối trang, vị trí " + n, END_TAG));
            }
            added = Math.max(added, 1);
        }
        if (added == 0) {
            // Trang trống: vẫn cần một chỗ để trình đọc màn hình đứng vào mở Thao tác.
            TextView empty = new TextView(this);
            empty.setTextSize(20);
            empty.setMinHeight(110);
            empty.setPadding(8, 8, 8, 8);
            empty.setFocusable(true);
            empty.setLongClickable(true);
            empty.setText(screens.title() + ", trống");
            empty.setClickable(true);
            empty.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (isMoving()) placeAt(DROP_SCREEN, 0, null);
                }
            });
            empty.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    showActionDialog(screens.title(), actionsForScreenItem(null));
                    return true;
                }
            });
            attachActions(empty, new ActionProvider() {
                public List<QuickAction> get() { return actionsForScreenItem(null); }
            });
            screenCells.add(empty);
            if (grid && slotViews.length > 0) slotViews[0] = empty;
        }
        setPaneTitle(home, screens.title());
        layoutScreenCells(grid, slotViews);
    }

    // ----- Màn hình dạng lưới -----

    /** Số ô đã có mục (không tính ô trống). */
    static int filled(List<String> page) {
        int n = 0;
        for (String k : page) if (!EMPTY.equals(k)) n++;
        return n;
    }

    /** Đặt mục vào ô trống đầu tiên của trang màn hình; không có ô trống thì thêm vào cuối. */
    private void placeInScreen(List<String> page, String key) {
        int i = page.indexOf(EMPTY);
        if (i >= 0) page.set(i, key);
        else page.add(key);
    }

    /** Bỏ mục khỏi trang màn hình. Dạng lưới để lại ô trống, các mục khác giữ nguyên vị trí. */
    private void removeFromScreenPage(List<String> page, String key) {
        int i = page.indexOf(key);
        if (i < 0) return;
        if (gridMode()) page.set(i, EMPTY);
        else page.remove(i);
    }

    /** Bỏ hết ô trống (khi chuyển về dạng danh sách). */
    private void compactScreens() {
        for (List<String> page : screens.pages) {
            for (int i = page.size() - 1; i >= 0; i--) if (EMPTY.equals(page.get(i))) page.remove(i);
        }
        screens.save();
    }

    private final List<View> gridSlots = new ArrayList<>();   // mọi ô của lưới, theo vị trí

    private final List<View> screenCells = new ArrayList<>();   // các ô, theo thứ tự đọc

    private void syncDrawerGrid() {
        boolean grid = gridMode();
        if (list != null) list.setNumColumns(grid ? gridCols() : 1);
        if (list != null && drawerListView != null && openFolderId == null) syncDrawerContent();
    }

    private boolean gridMode() {
        return prefs != null && prefs.getBoolean("grid_mode", false);
    }

    private int gridCols() {
        return prefs == null ? 4 : prefs.getInt("grid_cols", 4);
    }

    private int gridRows() {
        return prefs == null ? 5 : prefs.getInt("grid_rows", 5);
    }

    /** Số mục tối đa mỗi trang màn hình: dạng lưới = cột x hàng, dạng danh sách = 12. */
    private int screenCap() {
        return gridMode() ? gridCols() * gridRows() : 12;
    }

    /** Vị trí đọc lên: dạng lưới "hàng 2, cột 3", dạng danh sách "vị trí 7". */
    private String posText(int idx) {
        if (gridMode()) {
            int c = gridCols();
            return "hàng " + (idx / c + 1) + ", cột " + (idx % c + 1);
        }
        return "vị trí " + (idx + 1);
    }

    /** Xếp các ô: danh sách thì một cột; lưới thì các hàng ngang đều nhau, đủ cột. */
    private void layoutScreenCells(boolean grid, View[] slotViews) {
        ViewGroup target = prepareQrArea();
        setCollectionInfo(target, grid ? gridRows() : Math.max(screenCells.size(), 1), grid ? gridCols() : 1);
        if (!grid) {
            for (View v : screenCells) {
                target.addView(v, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            return;
        }
        int cols = gridCols(), rows = gridRows();
        View prev = null;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false); // các ô trong hàng luôn thẳng hàng
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                View cell;
                if (i < slotViews.length && slotViews[i] != null) {
                    cell = slotViews[i];
                    cell.setId(View.generateViewId());
                    if (prev != null && Build.VERSION.SDK_INT >= 22) {
                        // Khoá thứ tự đọc: trái sang phải, hết hàng xuống hàng
                        cell.setAccessibilityTraversalAfter(prev.getId());
                    }
                    prev = cell;
                } else {
                    cell = new View(this); // ô trống, không đọc khi vuốt
                    cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                }
                gridSlots.add(cell);
                row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            }
            target.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
    }

    /** Sau khi thu nhỏ lưới: trang nào dư mục thì chuyển phần dư sang trang mới ngay sau nó. */
    private int reflowScreens() {
        int cap = screens.max, added = 0;
        for (int p = 0; p < screens.pages.size(); p++) {
            List<String> page = screens.pages.get(p);
            if (page.size() <= cap) continue;
            List<String> extra = new ArrayList<>();
            for (String k : page.subList(cap, page.size())) if (!EMPTY.equals(k)) extra.add(k);
            while (page.size() > cap) page.remove(page.size() - 1);
            if (extra.isEmpty()) continue;
            screens.pages.add(p + 1, extra);
            screens.names.add(Math.min(p + 1, screens.names.size()), "");
            added++;
        }
        screens.save();
        return added;
    }

    private void applyGridSettings(String message) {
        screens.max = screenCap();
        syncDrawerGrid();
        if (!gridMode()) compactScreens();
        int added = reflowScreens();
        renderScreen();
        if (openFolderId != null || drawer.getVisibility() == View.VISIBLE) applyFilter();
        say(message + (added > 0 ? ". Có " + added + " trang mới được thêm cho các mục không còn đủ chỗ." : ""));
    }

    private void chooseGridSize() {
        final List<QuickAction> acts = new ArrayList<>();
        for (int c = 1; c <= 9; c++) {
            final int cols = c;
            acts.add(new QuickAction(c + " ứng dụng mỗi hàng" + (c == gridCols() ? ", đang dùng" : ""), new Runnable() {
                public void run() {
                    final List<QuickAction> rowActs = new ArrayList<>();
                    for (int r = 1; r <= 10; r++) {
                        final int rows = r;
                        rowActs.add(new QuickAction(r + " hàng mỗi trang, tổng " + (cols * r) + " mục"
                                + (r == gridRows() ? ", đang dùng" : ""), new Runnable() {
                            public void run() {
                                prefs.edit().putInt("grid_cols", cols).putInt("grid_rows", rows)
                                        .putBoolean("grid_mode", true).apply();
                                applyGridSettings("Đã đặt lưới " + cols + " cột, " + rows + " hàng");
                            }
                        }));
                    }
                    showActionDialog("Mỗi trang có mấy hàng?", rowActs);
                }
            }));
        }
        showActionDialog("Mỗi hàng có mấy ứng dụng?", acts);
    }

    private void changeScreenPage(int delta) {
        int n = screens.pages.size();
        if (n <= 1) {
            if (prefs != null && prefs.getBoolean("announce_single_page", false)) say("Màn hình chỉ có 1 trang. Thêm trang trong Cài đặt Meridian Launcher.");
            return;
        }
        screens.current = (screens.current + delta + n) % n;
        renderScreen();
        StringBuilder sb = new StringBuilder(screens.title());
        for (String key : screens.page()) {
            if (isInfoKey(key)) sb.append(", ").append(infoName(key));
            else if (key.startsWith(FOLDER_PREFIX) && folders.get(key.substring(FOLDER_PREFIX.length())) != null)
                sb.append(", thư mục ").append(folders.get(key.substring(FOLDER_PREFIX.length())).name);
            else if (appsByKey.get(key) != null) sb.append(", ").append(appsByKey.get(key).label);
        }
        if (screens.page().isEmpty()) sb.append(", trống");
        say(sb.toString());
        if (!screenCells.isEmpty()) focusLater(screenCells.get(0));
    }

    private boolean addToScreen(String key, String spokenName) {
        List<String> page = screens.page();
        if (page.contains(key)) {
            say(spokenName + " đã có trên " + screens.title());
            return false;
        }
        if (screens.isFull()) {
            say(screens.title() + " đã đủ " + screens.max + " mục. Hãy chuyển sang trang khác hoặc thêm trang mới.");
            return false;
        }
        placeInScreen(page, key);
        screens.save();
        renderScreen();
        return true;
    }

    private void removeFromScreen(String key) {
        removeFromScreenPage(screens.page(), key);
        screens.save();
        unpinHomeShortcutIfUnused(key);
        renderScreen();
    }

    private void moveInScreen(String key, int delta) {
        List<String> page = screens.page();
        int i = page.indexOf(key);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= page.size()) {
            say(delta < 0 ? "Đã ở đầu trang" : "Đã ở cuối trang");
            return;
        }
        Collections.swap(page, i, j);
        screens.save();
        renderScreen();
        say("Đã chuyển sang " + posText(j));
        for (View v : screenCells) if (key.equals(v.getTag())) focusLater(v);
    }

    // =====================================================================
    //  THANH DƯỚI
    // =====================================================================

    /** Trang 1 mặc định: Điện thoại, Tin nhắn, Nhạc, Cài đặt, Camera. */
    private List<String> defaultDockPage() {
        List<String> page = new ArrayList<>();
        Intent[] intents = {
                new Intent(Intent.ACTION_DIAL),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
                new Intent(Settings.ACTION_SETTINGS),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        };
        PackageManager pm = getPackageManager();
        for (Intent it : intents) {
            try {
                ResolveInfo ri = pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri == null || ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if ("android".equals(pkg)) continue;
                if (getPackageName().equals(pkg) && (PHONE_CLASS.equals(ri.activityInfo.name)
                        || SMS_CLASS.equals(ri.activityInfo.name))) {
                    String id = PHONE_CLASS.equals(ri.activityInfo.name) ? PHONE_ID : SMS_ID;
                    String key = storeKey(id);
                    if (storeApps.containsKey(id) && !page.contains(key) && page.size() < DOCK_MAX) page.add(key);
                    continue;
                }
                Intent li = pm.getLaunchIntentForPackage(pkg);
                if (li == null || li.getComponent() == null) continue;
                String key = li.getComponent().flattenToString();
                if (!page.contains(key) && page.size() < DOCK_MAX) page.add(key);
            } catch (Exception ignored) {}
        }
        return page;
    }

    private View firstDockButton() {
        for (TextView v : dockButtons) if (v != null && v.getVisibility() == View.VISIBLE) return v;
        return null;
    }

    private static boolean clearDockSlot(List<String> page, String key) {
        int index = page.indexOf(key);
        if (index < 0) return false;
        page.set(index, EMPTY);
        return true;
    }

    private void renderDock() {
        if (dock == null) return;
        List<String> page = docks.page();
        boolean movingApp = isMoving() && appsByKey.get(moveKey) != null;
        int previous = View.NO_ID;
        for (int slot=0; slot<DOCK_MAX; slot++) {
            String key = slot < page.size() ? page.get(slot) : EMPTY;
            AppItem app = appsByKey.get(key);
            boolean available = EMPTY.equals(key) && movingApp;
            boolean show = app != null || available;
            TextView button = dockButtons[slot];
            dockKeysOnScreen[slot] = app == null ? null : key;
            button.setText(app != null ? labelFor(app) : available ? "Thanh dưới, ô trống, vị trí " + (slot+1) : "");
            button.setTag(TAG_GRID_POS, show ? new int[]{0,slot} : null);
            button.setTag(TAG_SELECTED_STATE, app != null && selectMode && selected.contains(key));
            // Preserve physical spacing without giving a blank or unavailable icon focus.
            button.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
            button.setAccessibilityTraversalAfter(previous);
            if (show) previous = button.getId();
        }
        if (previous == View.NO_ID) {
            dockButtons[0].setText(docks.title() + ", trống");
            dockButtons[0].setTag(TAG_GRID_POS, new int[]{0,0});
            dockButtons[0].setVisibility(View.VISIBLE);
        }
        setCollectionInfo(dock, 1, DOCK_MAX);
    }

    /** Point drops use real slot numbers, even if an earlier slot is empty. */
    private static int putDockSlot(List<String> page, String key, int requested) {
        int old = page.indexOf(key);
        int pos = requested;
        if (pos < 0 || pos >= DOCK_MAX) {
            pos = page.indexOf(EMPTY);
            if (pos < 0) pos = old >= 0 ? old : page.size();
        }
        if (pos >= DOCK_MAX || (old < 0 && filled(page) >= DOCK_MAX)) return -1;
        if (old == pos) return pos;
        while (page.size() <= pos) page.add(EMPTY);
        String displaced = page.set(pos,key);
        if (old >= 0) page.set(old,displaced);
        else if (!EMPTY.equals(displaced)) {
            int gap = page.indexOf(EMPTY);
            if (gap >= 0) page.set(gap,displaced);
            else page.add(displaced);
        }
        return pos;
    }


    private void changeDockPage(int delta) {
        int n = docks.pages.size();
        if (n <= 1) {
            if (prefs != null && prefs.getBoolean("announce_single_page", false)) say("Thanh dưới chỉ có 1 trang. Thêm trang trong Cài đặt Meridian Launcher.");
            return;
        }
        docks.current = (docks.current + delta + n) % n;
        renderDock();
        StringBuilder sb = new StringBuilder(docks.title());
        boolean any = false;
        for (int i = 0; i < DOCK_MAX; i++) {
            AppItem a = dockKeysOnScreen[i] == null ? null : appsByKey.get(dockKeysOnScreen[i]);
            if (a != null) {
                sb.append(", ").append(a.label);
                any = true;
            }
        }
        if (!any) sb.append(", trống");
        say(sb.toString());
        focusLater(firstDockButton());
    }

    private boolean addToDock(AppItem a) {
        List<String> page = docks.page();
        if (page.contains(a.key)) {
            say(a.label + " đã có trên " + docks.title());
            return false;
        }
        if (docks.isFull()) {
            say(docks.title() + " đã đủ " + DOCK_MAX + " ứng dụng. Hãy chuyển sang trang khác hoặc thêm trang mới.");
            return false;
        }
        placeInScreen(page, a.key);
        docks.save();
        renderDock();
        return true;
    }

    private void removeFromDock(AppItem a) {
        clearDockSlot(docks.page(), a.key);
        docks.save();
        unpinHomeShortcutIfUnused(a.key);
        renderDock();
    }

    private void moveInDock(AppItem a, int delta) {
        List<String> page = docks.page();
        int i = page.indexOf(a.key);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= page.size()) {
            say(delta < 0 ? "Đã ở đầu trang" : "Đã ở cuối trang");
            return;
        }
        Collections.swap(page, i, j);
        docks.save();
        renderDock();
        say("Đã chuyển " + a.label + " sang vị trí " + (j + 1));
    }

    // =====================================================================
    //  THƯ MỤC
    // =====================================================================

    private void loadFolders() {
        folders.clear();
        String ids = prefs.getString("folders", "");
        if (ids.length() == 0) return;
        for (String id : ids.split(",")) {
            if (id.length() == 0) continue;
            Folder f = new Folder();
            f.id = id;
            f.name = prefs.getString("folder_name_" + id, "Thư mục");
            String items = prefs.getString("folder_items_" + id, "");
            for (String k : items.split(",")) if (k.length() > 0) f.items.add(k);
            folders.put(id, f);
        }
    }

    private void saveFolders() {
        SharedPreferences.Editor e = prefs.edit();
        StringBuilder ids = new StringBuilder();
        for (Folder f : folders.values()) {
            if (ids.length() > 0) ids.append(',');
            ids.append(f.id);
            e.putString("folder_name_" + f.id, f.name);
            StringBuilder it = new StringBuilder();
            for (String k : f.items) {
                if (it.length() > 0) it.append(',');
                it.append(k);
            }
            e.putString("folder_items_" + f.id, it.toString());
        }
        e.putString("folders", ids.toString());
        e.apply();
    }

    private Folder createFolder(String name) {
        Folder f = new Folder();
        f.id = "f" + System.currentTimeMillis();
        f.name = name.length() > 0 ? name : "Thư mục";
        folders.put(f.id, f);
        return f;
    }

    private List<AppItem> folderItems(Folder f) {
        List<AppItem> items = new ArrayList<>();
        if (f == null) return items;
        for (String key : new java.util.LinkedHashSet<>(f.items)) {
            AppItem item = appsByKey.get(key);
            if (item != null) items.add(item);
        }
        return items;
    }

    private int folderAppCount(Folder f) {
        return folderItems(f).size();
    }

    private void renderFolderContents(Folder folder, List<AppItem> items) {
        String focusedKey = null;
        for (TextView cell : folderCells) {
            if (cell.isAccessibilityFocused()) focusedKey = (String) cell.getTag();
        }
        folderCells.clear();
        folderRows.removeAllViews();
        if (folder == null) return;
        drawerTitle.setText("Thư mục " + folder.name + ", " + items.size() + " ứng dụng");
        boolean grid = gridMode();
        int columns = grid ? Math.max(1, gridCols()) : 1;
        int minHeight = Math.round((grid ? 68 : 64) * getResources().getDisplayMetrics().density);
        LinearLayout row = null;
        int previousId = allAppsButton.getId();
        for (int index = 0; index < items.size(); index++) {
            final AppItem item = items.get(index);
            if (index % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                folderRows.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            TextView cell = new TextView(this);
            cell.setId(View.generateViewId());
            cell.setTag(item.key);
            cell.setTag(TAG_GRID_POS, new int[]{index / columns, index % columns});
            cell.setTag(TAG_SELECTED_STATE, selectMode && selected.contains(item.key));
            cell.setText(labelFor(item));
            cell.setTextColor(0xFFFFFFFF);
            cell.setTextSize(grid ? 14 : 16);
            cell.setMinHeight(minHeight);
            cell.setPadding(grid ? 6 : 16, 8, grid ? 6 : 16, 8);
            cell.setGravity(grid ? Gravity.CENTER : Gravity.CENTER_VERTICAL | Gravity.START);
            cell.setFocusable(true);
            cell.setClickable(true);
            cell.setLongClickable(true);
            cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            cell.setAccessibilityTraversalAfter(previousId);
            previousId = cell.getId();
            cell.setOnClickListener(v -> {
                if (selectMode) toggleSelect(item);
                else launchApp(item);
            });
            cell.setOnLongClickListener(v -> {
                beginDragOrMenu(item.key, SRC_FOLDER, item.label, () -> actionsForFolderItem(item));
                return true;
            });
            attachActions(cell, () -> actionsForFolderItem(item));
            row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            folderCells.add(cell);
        }
        int remainder = items.size() % columns;
        if (row != null && remainder != 0) {
            View spacer = new View(this);
            spacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, columns - remainder));
        }
        setCollectionInfo(folderScroll, (items.size() + columns - 1) / columns, columns);
        if (focusedKey != null) {
            View target = drawerTitle;
            for (TextView cell : folderCells) if (focusedKey.equals(cell.getTag())) target = cell;
            final View focusTarget = target;
            final String folderId = folder.id;
            folderRows.post(() -> {
                if (!destroyed && folderId.equals(openFolderId) && drawer.getVisibility() == View.VISIBLE) {
                    focus(focusTarget);
                }
            });
        }
    }

    private int folderNotifCount(Folder f) {
        int notif = 0;
        Set<String> seenPkgs = new HashSet<>();
        for (AppItem item : folderItems(f)) {
            if (item != null && item.packageName != null && seenPkgs.add(LauncherShortcutProfile.owner(item))) {
                notif += notifCount(item);
            }
        }
        return notif;
    }

    private String folderLabel(Folder f) {
        int notif = folderNotifCount(f);
        return f.name + ", thư mục, " + folderAppCount(f) + " ứng dụng"
                + (notif > 0 ? ", có " + notif + " thông báo" : "");
    }

    private void openFolder(final String id) {
        final Folder f = folders.get(id);
        if (f == null) return;
        if (isLockedKey("folder:" + id)) {
            authenticateThen("Mở khóa thư mục " + f.name, () -> openFolderUnlocked(id));
            return;
        }
        openFolderUnlocked(id);
    }

    private void openFolderUnlocked(String id) {
        Folder f = folders.get(id);
        if (f == null) return;
        cancelDrawerReturn();
        syncDrawerGrid();
        openFolderId = id;
        updateDrawerHeader();
        applyFilter();
        folderScroll.scrollTo(0, 0);
        setPaneTitle(drawer, "Thư mục " + f.name);
        drawer.setVisibility(View.VISIBLE);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        folderScroll.postDelayed(new Runnable() {
            public void run() {
                if (!destroyed && id.equals(openFolderId) && drawer.getVisibility() == View.VISIBLE) {
                    focus(drawerTitle);
                }
            }
        }, 150);
    }

    /** Hỏi tên rồi tạo thư mục trên trang màn hình đang mở. moveSelected: đưa luôn các mục đã chọn vào. */
    private void showNewFolderDialog(final boolean moveSelected) {
        if (screens.isFull()) {
            say(screens.title() + " đã đủ " + screens.max + " mục, không đặt thêm thư mục được. Hãy chuyển sang trang khác.");
            return;
        }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Ví dụ: Ngân hàng, Mạng xã hội");
        new AlertDialog.Builder(this)
                .setTitle("Tên thư mục mới")
                .setView(input)
                .setPositiveButton("Tạo", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Folder f = createFolder(input.getText().toString().trim());
                        placeInScreen(screens.page(), FOLDER_PREFIX + f.id);
                        screens.save();
                        saveFolders();
                        if (moveSelected) {
                            moveSelectedToFolder(f.id);
                        } else {
                            renderScreen();
                            say("Đã tạo thư mục " + f.name + " trên " + screens.title());
                        }
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void showFolderRenameDialog(final Folder f) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(f.name);
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("Đổi tên thư mục")
                .setView(input)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String n = input.getText().toString().trim();
                        if (n.length() > 0) f.name = n;
                        saveFolders();
                        renderScreen();
                        say("Đã đổi tên thư mục thành " + f.name);
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    /** Thao tác trên một thư mục nằm ở màn hình phía trên. */
    private List<QuickAction> actionsForFolderOnScreen(final String key) {
        if (isMoving()) return moveModeActions();
        List<QuickAction> acts = new ArrayList<>();
        final Folder f = folders.get(key.substring(FOLDER_PREFIX.length()));
        if (f == null) return commonActions();
        if (selectMode && !selected.isEmpty()) {
            acts.add(new QuickAction("Đưa " + selected.size() + " mục đã chọn vào thư mục này", () -> {
                moveSelectedToFolder(f.id);
            }));
            acts.add(new QuickAction("Thoát chế độ chọn", () -> exitSelect(true)));
            return acts;
        }
        if (!layoutLocked()) acts.add(moveAction(key, SRC_SCREEN, "Di chuyển"));
        acts.add(new QuickAction("Đổi tên thư mục", () -> showFolderRenameDialog(f)));
        final boolean fLocked = isLockedKey("folder:" + f.id);
        acts.add(new QuickAction(fLocked ? "Mở khóa thư mục" : "Khóa thư mục bằng sinh trắc học", () -> {
            toggleLockedKey("folder:" + f.id, "thư mục " + f.name);
        }));
        acts.add(new QuickAction("Xóa thư mục", () -> {
            List<String> removedItems = new ArrayList<>(f.items);
            for (List<String> page : screens.pages) removeFromScreenPage(page, key);
            folders.remove(f.id);
            screens.save();
            saveFolders();
            for (String itemKey : removedItems) unpinHomeShortcutIfUnused(itemKey);
            renderScreen();
            say("Đã xóa thư mục " + f.name);
            focusFirstOnHome();
        }));
        acts.add(new QuickAction("Quản lý trang và màn hình", this::showPageAndHomeManager));
        return acts;
    }

    /** Ứng dụng bên trong một thư mục đang mở. */
    private List<QuickAction> actionsForFolderItem(final AppItem a) {
        if (selectMode) return selectionActions(a);
        final Folder f = folders.get(openFolderId);
        List<QuickAction> acts = quickActionsForApp(a);
        if (!layoutLocked()) {
            acts.add(new QuickAction("Di chuyển", () -> moveFromListToPage(a.key, SRC_FOLDER)));
        }
        acts.add(startSelectAction(a));
        if (f != null) {
            acts.add(new QuickAction("Bỏ khỏi thư mục", () -> {
                f.items.remove(a.key);
                saveFolders();
                unpinHomeShortcutIfUnused(a.key);
                applyFilter();
                renderScreen();
                say("Đã bỏ " + a.label + " khỏi thư mục " + f.name);
            }));
        }
        acts.add(new QuickAction("Tùy chọn ứng dụng", () -> showActionDialog(a.label, systemActions(a))));
        return acts;
    }

    private void moveInFolder(Folder f, AppItem a, int delta) {
        int i = f.items.indexOf(a.key);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= f.items.size()) {
            say(delta < 0 ? "Đã ở đầu thư mục" : "Đã ở cuối thư mục");
            return;
        }
        Collections.swap(f.items, i, j);
        saveFolders();
        applyFilter();
        say("Đã chuyển " + a.label + " sang vị trí " + (j + 1));
    }

    // =====================================================================
    //  CHỌN NHIỀU MỤC
    // =====================================================================

    /** Tên đọc lên của một ứng dụng, kèm "đã chọn" khi đang ở chế độ chọn. */
    private String labelFor(AppItem a) {
        if (a == null) return "";
        StringBuilder sb = new StringBuilder(a.label);
        if (prefs.getBoolean("show_unread_count", true)) {
            int n = notifCount(a);
            if (n > 0) sb.append(", ").append(n).append(" chưa đọc");
        }
        if (a.favorite) sb.append(", yêu thích");
        if (Build.VERSION.SDK_INT < 30 && selectMode && selected.contains(a.key)) {
            sb.append(", đã chọn");
        }
        return sb.toString();
    }

    private String notifKey(AppItem item) {
        if (item == null) return null;
        if (item.pluginId != null && !item.pluginId.isEmpty()) return "plugin:" + item.pluginId;
        if (item.packageName == null || getPackageName().equals(item.packageName)) return null;
        return item.packageName;
    }

    /** Số thông báo chưa đọc của một ứng dụng (cần bật quyền Truy cập thông báo). */
    private int notifCount(AppItem item) {
        if (!ReaderAccess.enabled(this)) return 0;
        // Aggregate counts have no profile identifier. Never copy them to another profile.
        if (!LauncherShortcutProfile.personal(item.userHandle)) return 0;
        String key = notifKey(item);
        if (key == null) return 0;
        Integer n = MeridianNotificationService.counts.get(key);
        return n == null ? 0 : n;
    }

    private QuickAction startSelectAction(final AppItem a) {
        return new QuickAction("Chọn nhiều", new Runnable() {
            public void run() { enterSelect(a); }
        });
    }

    private void enterSelect(AppItem first) {
        selectMode = true;
        selected.clear();
        if (first != null) selected.add(first.key);
        updateSelectionTexts();
        say("Chế độ chọn nhiều. " + (first != null ? "Đã chọn sẵn mục đầu tiên là " + first.label + " (1 mục). " : "")
                + "Chạm đúp vào các mục tiếp theo để chọn thêm. Mở menu Thao tác để đưa các mục đã chọn đi.");
    }

    private void toggleSelect(AppItem a) {
        if (selected.contains(a.key)) {
            selected.remove(a.key);
            say("Bỏ chọn " + a.label + ", còn " + selected.size() + " mục");
        } else {
            selected.add(a.key);
            say("Đã chọn " + a.label + ", " + selected.size() + " mục");
        }
        updateSelectionTexts();
    }

    private void exitSelect(boolean announce) {
        selectMode = false;
        selected.clear();
        updateSelectionTexts();
        if (announce) say("Đã thoát chế độ chọn");
    }

    /** Cập nhật chữ tại chỗ, không dựng lại màn hình, để tiêu điểm trình đọc không bị nhảy. */
    private void updateSelectionTexts() {
        if (!phraseOriginal.isEmpty()) restorePhraseViews();
        if (screenArea != null) {
            for (int i = 0; i < screenCells.size(); i++) {
                View v = screenCells.get(i);
                Object tag = v.getTag();
                if (v instanceof TextView && tag instanceof String) {
                    String key = (String) tag;
                    if (key.startsWith(FOLDER_PREFIX)) {
                        Folder f = folders.get(key.substring(FOLDER_PREFIX.length()));
                        if (f != null) ((TextView) v).setText(folderLabel(f));
                        continue;
                    }
                    AppItem a = appsByKey.get(key);
                    if (a != null) ((TextView) v).setText(labelFor(a));
                }
            }
        }
        for (int i = 0; i < DOCK_MAX; i++) {
            AppItem a = dockKeysOnScreen[i] == null ? null : appsByKey.get(dockKeysOnScreen[i]);
            if (a != null) dockButtons[i].setText(labelFor(a));
        }
        for (TextView cell : folderCells) {
            AppItem item = appsByKey.get((String) cell.getTag());
            if (item != null) {
                cell.setText(labelFor(item));
                cell.setTag(TAG_SELECTED_STATE, selectMode && selected.contains(item.key));
            }
        }
        if (appSurface != null) for (LauncherDrawerSurface.Cell cell : appSurface.cells()) {
            AppItem item = appsByKey.get(cell.getTag());
            if (item == null) continue;
            String text = labelFor(item);
            if (!android.text.TextUtils.equals(text,cell.getText())) cell.setText(text);
            cell.setTag(TAG_SELECTED_STATE,selectMode && selected.contains(item.key));
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    /** Menu Thao tác khi đang ở chế độ chọn. */
    private List<QuickAction> selectionActions(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>();
        if (a != null) {
            boolean on = selected.contains(a.key);
            acts.add(new QuickAction((on ? "Bỏ chọn " : "Chọn ") + a.label, new Runnable() {
                public void run() { toggleSelect(a); }
            }));
        }
        final int n = selected.size();
        if (n > 0) {
            acts.add(new QuickAction("Đưa " + n + " mục ra " + screens.title(), new Runnable() {
                public void run() { moveSelectedToScreen(screens.current); }
            }));
            acts.add(new QuickAction("Đưa " + n + " mục vào " + docks.title() + " thanh dưới", new Runnable() {
                public void run() { moveSelectedToDock(docks.current); }
            }));
            acts.add(new QuickAction("Đưa " + n + " mục vào thư mục", new Runnable() {
                public void run() { chooseFolderForSelected(); }
            }));
            acts.add(new QuickAction("Đưa " + n + " mục sang trang màn hình khác", new Runnable() {
                public void run() { choosePageForSelected(screens, true); }
            }));
            acts.add(new QuickAction("Đưa " + n + " mục sang trang khác của thanh dưới", new Runnable() {
                public void run() { choosePageForSelected(docks, false); }
            }));
            acts.add(new QuickAction("Xoá " + n + " mục khỏi màn hình chính", new Runnable() {
                public void run() { confirmRemoveSelected(); }
            }));
            acts.add(new QuickAction("Ẩn " + n + " ứng dụng khỏi danh sách", new Runnable() {
                public void run() { hideSelected(); }
            }));
            if (canUninstallSelection(selected)) {
                acts.add(new QuickAction("Gỡ cài đặt " + n + " ứng dụng", new Runnable() {
                    public void run() { confirmUninstallSelected(); }
                }));
            }
            acts.add(new QuickAction("Bỏ chọn tất cả", new Runnable() {
                public void run() {
                    selected.clear();
                    updateSelectionTexts();
                    say("Đã bỏ chọn tất cả");
                }
            }));
        }
        acts.add(new QuickAction("Thoát chế độ chọn", new Runnable() {
            public void run() { exitSelect(true); }
        }));
        acts.addAll(commonActions());
        return acts;
    }

    /** Danh sách ứng dụng đã chọn, theo thứ tự đã chọn, bỏ ứng dụng đã gỡ. */
    private List<String> selectedKeys() {
        List<String> keys = new ArrayList<>();
        for (String k : selected) if (appsByKey.get(k) != null) keys.add(k);
        return keys;
    }

    /** Gỡ một ứng dụng khỏi mọi vị trí trên màn hình chính (màn hình, thanh dưới, thư mục). */
    private void removeEverywhere(String key) {
        for (List<String> page : screens.pages) removeFromScreenPage(page, key);
        for (List<String> page : docks.pages) clearDockSlot(page, key);
        for (Folder f : folders.values()) f.items.remove(key);
    }

    private void applyVoiceLayout(Bundle request) {
        if (!ReaderAccess.enabled(this)) return;
        if (!resumed || layoutLocked()) { say("Bố cục đang khóa. Hãy mở khóa bố cục trước"); return; }
        String label = normalize(request.getString("label", ""));
        if (label.isEmpty()) return;
        List<AppItem> matches = new ArrayList<>();
        for (AppItem item : appsByKey.values()) {
            if (label.equals(normalize(item.label)) || label.equals(normalize(item.origLabel))
                    || label.equals(item.packageName)) matches.add(item);
        }
        if (matches.size() != 1) {
            say(matches.isEmpty() ? "Không tìm thấy ứng dụng " + request.getString("label", "")
                    : "Có nhiều ứng dụng cùng tên. Hãy đổi tên để phân biệt trước khi di chuyển");
            return;
        }
        AppItem item = matches.get(0);
        int row = request.getInt("row", 0), column = request.getInt("column", 0);
        int columns = gridMode() ? Math.max(1, gridCols()) : 1;
        int rows = gridMode() ? Math.max(1, gridRows()) : screenCap();
        if (row < 0 || column < 0 || row > rows || column > columns || (row == 0) != (column == 0)) {
            say("Hàng hoặc cột nằm ngoài bố cục hiện tại");
            return;
        }
        int page = request.getInt("page", 0);
        page = page == 0 ? screens.current : page - 1;
        int position = row == 0 ? -1 : (row - 1) * columns + column - 1;
        boolean move = request.getBoolean("move", false);
        LauncherLayoutPlacement.Result result = LauncherLayoutPlacement.plan(
                screens.pages, item.key, page, position, screenCap(), move, EMPTY);
        if (result.error != null) { say(result.error); return; }
        if (move) {
            for (List<String> dockPage : docks.pages) clearDockSlot(dockPage, item.key);
            for (Folder folder : folders.values()) folder.items.remove(item.key);
        }
        screens.pages.clear();
        screens.pages.addAll(result.pages);
        screens.current = result.page;
        screens.save();
        docks.save();
        saveFolders();
        closeDrawer(false);
        renderScreen();
        renderDock();
        applyFilter();
        say("Đã đặt " + item.label + " ở " + screens.title() + ", " + posText(result.position));
    }

    private void afterBulkMove(String message) {
        screens.save();
        docks.save();
        saveFolders();
        addPinnedShortcutItems();
        selectMode = false;
        selected.clear();
        closeDrawer(false);
        renderScreen();
        renderDock();
        applyFilter();
        say(message);
    }

    // ----- Xoá, ẩn, gỡ cài đặt nhiều mục -----

    private final List<String> uninstallQueue = new ArrayList<>();

    private void confirmRemoveSelected() {
        final List<String> keys = selectedKeys();
        new AlertDialog.Builder(this)
                .setTitle("Xoá " + keys.size() + " mục khỏi màn hình chính?")
                .setMessage("Các mục sẽ được bỏ khỏi màn hình, thanh dưới và thư mục. "
                        + "Ứng dụng không bị gỡ, vẫn còn trong danh sách ứng dụng.")
                .setPositiveButton("Xoá", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        for (String k : keys) removeEverywhere(k);
                        afterBulkMove("Đã xoá " + keys.size()
                                + " mục khỏi màn hình chính. Ứng dụng vẫn còn trong danh sách ứng dụng.");
                        focusFirstOnHome();
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void hideSelected() {
        List<String> keys = selectedKeys();
        Set<String> hidden = new HashSet<>(prefs.getStringSet(KEY_HIDDEN, new HashSet<String>()));
        for (String k : keys) {
            AppItem a = appsByKey.get(k);
            String pk = appPrefKey(a);
            if (pk != null && !pk.isEmpty()) hidden.add(pk);
        }
        prefs.edit().putStringSet(KEY_HIDDEN, hidden).apply();
        loadApps();
        afterBulkMove("Đã ẩn " + keys.size() + " ứng dụng khỏi danh sách. Ứng dụng đang ở màn hình chính vẫn giữ nguyên.");
    }

    // The uninstall queue carries package names only. Do not silently target
    // the personal copy for a mixed, unknown or secondary-profile selection.
    private boolean canUninstallSelection(Iterable<String> keys) {
        for (String key : keys) {
            AppItem item = appsByKey.get(key);
            if (item == null || !LauncherShortcutProfile.personal(item.userHandle)
                    || item.shortcutId != null || item.pluginId != null || item.meridianCommand != null
                    || item.packageName == null || item.packageName.isEmpty()) return false;
        }
        return true;
    }

    private void confirmUninstallSelected() {
        if (selected.isEmpty() || !canUninstallSelection(selected)) return;
        final List<String> keys = selectedKeys();
        new AlertDialog.Builder(this)
                .setTitle("Gỡ cài đặt " + keys.size() + " ứng dụng?")
                .setMessage("Android sẽ hỏi xác nhận lần lượt từng ứng dụng. "
                        + "Chọn Gỡ cài đặt hoặc Huỷ cho từng cái, xong cái này sẽ chuyển sang cái tiếp theo.")
                .setPositiveButton("Bắt đầu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (!canUninstallSelection(keys)) return;
                        uninstallQueue.clear();
                        for (String k : keys) {
                            AppItem a = appsByKey.get(k);
                            if (a != null && a.shortcutId == null && a.pluginId == null && a.meridianCommand == null
                                    && a.packageName != null && !a.packageName.isEmpty()
                                    && !uninstallQueue.contains(a.packageName))
                                uninstallQueue.add(a.packageName);
                        }
                        selectMode = false;
                        selected.clear();
                        updateSelectionTexts();
                        closeDrawer(false);
                        startNextUninstall();
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    /** Mở hộp gỡ cài đặt của ứng dụng kế tiếp; gọi lại mỗi lần quay về launcher. */
    private void startNextUninstall() {
        if (uninstallQueue.isEmpty()) return;
        String pkg = uninstallQueue.remove(0);
        AppItem it = appByPackage(pkg);
        if (!uninstallPackage(pkg, it != null ? it.label : pkg)) startNextUninstall();
    }

    /**
     * Gỡ cài đặt. Từ Android 9, phải khai báo quyền REQUEST_DELETE_PACKAGES thì hộp gỡ mới hiện.
     * Thiếu quyền: mở trang thông tin ứng dụng để người dùng tự chọn Gỡ cài đặt.
     */
    private boolean uninstallPackage(String pkg, String label) {
        boolean canAsk = Build.VERSION.SDK_INT < 28
                || checkSelfPermission("android.permission.REQUEST_DELETE_PACKAGES") == PackageManager.PERMISSION_GRANTED;
        if (canAsk) {
            try {
                Intent i = new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:" + pkg));
                i.putExtra(Intent.EXTRA_RETURN_RESULT, false);
                startActivity(i);
                return true;
            } catch (Exception ignored) {
            }
            try {
                startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)));
                return true;
            } catch (Exception ignored) {
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
            say("Đã mở thông tin " + label + ". Chọn nút Gỡ cài đặt");
            return true;
        } catch (Exception e) {
            say("Không gỡ được " + label);
            return false;
        }
    }

    private void moveSelectedToScreen(int pageIndex) {
        List<String> keys = selectedKeys();
        List<String> target = screens.pages.get(pageIndex);
        int placed = 0, left = 0;
        for (String k : keys) {
            boolean already = target.contains(k);
            if (!already && filled(target) >= screens.max) {
                left++;
                continue;
            }
            removeEverywhere(k);
            placeInScreen(target, k);
            placed++;
        }
        screens.current = pageIndex;
        afterBulkMove("Đã đưa " + placed + " mục ra " + screens.title(pageIndex)
                + (left > 0 ? ". " + left + " mục không đủ chỗ, vẫn giữ nguyên chỗ cũ" : ""));
    }

    private void moveSelectedToDock(int pageIndex) {
        List<String> keys = selectedKeys();
        List<String> target = docks.pages.get(pageIndex);
        int placed = 0, left = 0;
        for (String k : keys) {
            boolean already = target.contains(k);
            if (already) continue;
            if (filled(target) >= DOCK_MAX) {
                left++;
                continue;
            }
            removeEverywhere(k);
            placeInScreen(target, k);
            placed++;
        }
        docks.current = pageIndex;
        afterBulkMove("Đã đưa " + placed + " mục vào " + docks.title(pageIndex) + " thanh dưới"
                + (left > 0 ? ". " + left + " mục không đủ chỗ, vẫn giữ nguyên chỗ cũ" : ""));
    }

    private void moveSelectedToFolder(String folderId) {
        Folder f = folders.get(folderId);
        if (f == null) return;
        List<String> keys = selectedKeys();
        for (String k : keys) {
            removeEverywhere(k);
            f.items.add(k);
        }
        afterBulkMove("Đã đưa " + keys.size() + " mục vào thư mục " + f.name);
    }

    private void chooseFolderForSelected() {
        final List<QuickAction> acts = new ArrayList<>();
        for (final Folder f : folders.values()) {
            acts.add(new QuickAction(f.name + ", " + folderAppCount(f) + " ứng dụng", new Runnable() {
                public void run() { moveSelectedToFolder(f.id); }
            }));
        }
        acts.add(new QuickAction("Thư mục mới trên " + screens.title(), new Runnable() {
            public void run() { showNewFolderDialog(true); }
        }));
        showActionDialog("Chọn thư mục", acts);
    }

    private void choosePageForSelected(final PageSet set, final boolean isScreen) {
        final List<QuickAction> acts = new ArrayList<>();
        for (int i = 0; i < set.pages.size(); i++) {
            final int page = i;
            int free = set.max - filled(set.pages.get(i));
            acts.add(new QuickAction(set.title(i) + ", còn " + free + " chỗ", new Runnable() {
                public void run() {
                    if (isScreen) moveSelectedToScreen(page);
                    else moveSelectedToDock(page);
                }
            }));
        }
        acts.add(new QuickAction("Trang mới", new Runnable() {
            public void run() {
                set.pages.add(new ArrayList<String>());
                set.names.add("");
                set.save();
                int page = set.pages.size() - 1;
                if (isScreen) moveSelectedToScreen(page);
                else moveSelectedToDock(page);
            }
        }));
        showActionDialog(isScreen ? "Chọn trang màn hình" : "Chọn trang thanh dưới", acts);
    }

    // =====================================================================
    //  NHẬP BỐ CỤC TỪ MÀN HÌNH CHÍNH CŨ
    // =====================================================================

    private boolean resumed;
    private boolean destroyed;
    private boolean importingLayout;
    private int layoutImportResult;
    private Bundle layoutImportData;

    private void startImportFlow() {
        if (layoutLocked()) {
            say("Hãy mở khóa bố cục trước khi nhập.");
            return;
        }
        if (importingLayout) {
            say("Meridian đang đọc bố cục màn hình chính cũ.");
            return;
        }
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        PackageManager pm = getPackageManager();
        final List<ResolveInfo> homes = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(homeIntent, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || "com.android.settings".equals(pkg)) continue;
            homes.add(ri);
        }
        if (homes.isEmpty()) {
            say("Không tìm thấy màn hình chính nào khác trên máy.");
            return;
        }
        if (homes.size() == 1) {
            confirmImport(homes.get(0));
            return;
        }
        List<QuickAction> acts = new ArrayList<>();
        for (final ResolveInfo ri : homes) {
            acts.add(new QuickAction(ri.loadLabel(pm).toString(), new Runnable() {
                public void run() { confirmImport(ri); }
            }));
        }
        showActionDialog("Chọn màn hình chính cũ", acts);
    }

    private void confirmImport(ResolveInfo info) {
        String label = info.loadLabel(getPackageManager()).toString();
        ComponentName previousLauncher = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
        new AlertDialog.Builder(this)
                .setTitle("Nhập bố cục từ " + label)
                .setMessage("Meridian sẽ dùng trình đọc màn hình đang bật để đọc các trang và thư mục "
                        + "mà màn hình chính cũ cho phép truy cập. Vui lòng chờ quá trình đọc hoàn tất. "
                        + "Nếu máy vẫn ở màn hình chính cũ, hãy mở lại Meridian Launcher để xem kết quả.")
                .setPositiveButton("Bắt đầu", (dialog, button) -> requestLayoutImport(previousLauncher))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void requestLayoutImport(ComponentName previousLauncher) {
        if (importingLayout || !(host instanceof MeridianLauncherImportHost)) return;
        importingLayout = true;
        ((MeridianLauncherImportHost) host).importLayout(previousLauncher,
                new ResultReceiver(new Handler(Looper.getMainLooper())) {
                    @Override
                    protected void onReceiveResult(int result, Bundle data) {
                        if (destroyed) return;
                        importingLayout = false;
                        layoutImportResult = result;
                        layoutImportData = data;
                        showLayoutImportResult();
                    }
                });
    }

    private void showLayoutImportResult() {
        if (!resumed || layoutImportResult == 0) return;
        int result = layoutImportResult;
        Bundle data = layoutImportData;
        layoutImportResult = 0;
        layoutImportData = null;
        if (result == MeridianLauncherImportHost.RESULT_SERVICE_OFF) {
            say("Trình đọc màn hình Meridian chưa chạy. Hãy bật lại Meridian rồi thử nhập bố cục.");
            return;
        }
        if (result == MeridianLauncherImportHost.RESULT_NO_APPS) {
            say("Meridian chưa đọc được ứng dụng nào từ màn hình chính cũ.");
            return;
        }
        if (result != MeridianLauncherImportHost.RESULT_OK || data == null) {
            say("Chưa thể nhập bố cục. Hãy thử lại.");
            return;
        }
        String screen = data.getString(MeridianLauncherImportHost.KEY_SCREEN, "");
        String dock = data.getString(MeridianLauncherImportHost.KEY_DOCK, "");
        int pages = screen.isEmpty() ? 0 : screen.split("\u001E", -1).length;
        int foldersFound = 0;
        for (int i = 0; i < screen.length(); i++) {
            if (screen.charAt(i) == '\u0001') foldersFound++;
        }
        int dockApps = dock.isEmpty() ? 0 : dock.split("\u001F", -1).length;
        new AlertDialog.Builder(this)
                .setTitle("Áp dụng bố cục đã đọc?")
                .setMessage("Đã đọc được " + pages + " trang, " + foldersFound + " thư mục và "
                        + dockApps + " ứng dụng ở thanh dưới. Các phần đọc được sẽ thay thế "
                        + "phần tương ứng trong bố cục Meridian.")
                .setPositiveButton("Áp dụng", (dialog, button) -> applyImport(screen, dock))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Tìm ứng dụng khớp với tên đọc được trên màn hình chính cũ. */
    private AppItem matchLabel(String raw) {
        if (raw == null) return null;
        String n = normalize(raw.trim());
        if (n.length() == 0) return null;
        AppItem best = null;
        int bestLen = 0;
        for (AppItem a : appsByKey.values()) {
            String[] names = {a.origLabel, a.label};
            for (String name : names) {
                String m = normalize(name.trim());
                if (m.length() == 0) continue;
                if (n.equals(m)) return a;
                // Tên kèm thông tin thêm, ví dụ "Telegram, 3 tin nhắn chưa đọc"
                if ((n.startsWith(m + ",") || n.startsWith(m + " ,") || n.startsWith(m + ".")) && m.length() > bestLen) {
                    best = a;
                    bestLen = m.length();
                }
            }
        }
        return best;
    }

    private static String cleanFolderName(String raw) {
        String s = raw.replaceAll("(?i)th(ư|u) m(ụ|u)c|folder", "").replace(",", " ").trim();
        s = s.replaceAll("\\s+", " ");
        return s.length() > 0 ? s : "Thư mục";
    }

    private void applyImport(String screensRaw, String dockRaw) {
        if (layoutLocked()) {
            say("Hãy mở khóa bố cục trước khi nhập.");
            return;
        }
        Set<String> used = new HashSet<>();
        List<List<String>> newPages = new ArrayList<>();
        Map<String, Folder> newFolders = new java.util.LinkedHashMap<>();
        int apps = 0, unknown = 0, folderCount = 0;

        // Thanh dưới
        List<String> newDock = new ArrayList<>();
        for (String raw : dockRaw.split("\u001F", -1)) {
            if (raw.length() == 0) continue;
            AppItem a = matchLabel(raw);
            if (a == null) { unknown++; continue; }
            if (used.add(a.key) && newDock.size() < DOCK_MAX) newDock.add(a.key);
        }

        // Các trang màn hình
        for (String pageRaw : screensRaw.split("\u001E", -1)) {
            if (pageRaw.length() == 0) continue;
            List<String> page = new ArrayList<>();
            for (String raw : pageRaw.split("\u001F", -1)) {
                if (raw.length() == 0) continue;
                if (raw.charAt(0) == '\u0001') {
                    String[] parts = raw.substring(1).split("\u0002", -1);
                    Folder f = new Folder();
                    f.id = "f" + System.currentTimeMillis() + "_" + newFolders.size();
                    f.name = cleanFolderName(parts[0]);
                    if (parts.length > 1) {
                        for (String item : parts[1].split("\u0003", -1)) {
                            AppItem a = matchLabel(item);
                            if (a == null) { if (item.length() > 0) unknown++; continue; }
                            if (!f.items.contains(a.key)) { used.add(a.key); f.items.add(a.key); }
                        }
                    }
                    if (f.items.size() == 1) {
                        page.add(f.items.get(0));
                        apps++;
                    } else if (f.items.size() > 1) {
                        newFolders.put(f.id, f);
                        page.add(FOLDER_PREFIX + f.id);
                        folderCount++;
                        apps += f.items.size();
                    }
                    continue;
                }
                AppItem a = matchLabel(raw);
                if (a == null) { unknown++; continue; }
                if (used.add(a.key)) {
                    page.add(a.key);
                    apps++;
                }
            }
            // Chia thành các trang tối đa 12 mục
            for (int i = 0; i < page.size(); i += screens.max) {
                newPages.add(new ArrayList<>(page.subList(i, Math.min(page.size(), i + screens.max))));
            }
        }

        if (newPages.isEmpty() && newDock.isEmpty()) {
            say("Không nhận ra ứng dụng nào trên màn hình chính cũ. Bố cục của Meridian được giữ nguyên.");
            return;
        }

        // Xoá các thư mục cũ đang nằm trên màn hình, thay bằng bố cục mới
        if (!newPages.isEmpty()) {
            Set<String> replacedFolders = new HashSet<>();
            for (List<String> page : screens.pages) {
                for (String key : page) {
                    if (key.startsWith(FOLDER_PREFIX)) replacedFolders.add(key.substring(FOLDER_PREFIX.length()));
                }
            }
            for (List<String> page : docks.pages) {
                for (String key : page) {
                    if (key.startsWith(FOLDER_PREFIX)) replacedFolders.remove(key.substring(FOLDER_PREFIX.length()));
                }
            }
            for (String id : replacedFolders) folders.remove(id);
            folders.putAll(newFolders);
            screens.pages.clear();
            screens.names.clear();
            for (List<String> p : newPages) {
                screens.pages.add(p);
                screens.names.add("");
            }
            screens.current = 0;
        }
        if (!newDock.isEmpty()) {
            docks.pages.set(0, newDock);
            docks.current = 0;
        }
        screens.save();
        docks.save();
        saveFolders();
        renderScreen();
        renderDock();
        prefs.edit().remove(HOME_SEED).remove(HOME_PENDING).apply();
        say("Đã nhập xong. " + screens.pages.size() + " trang màn hình, " + apps + " ứng dụng, "
                + folderCount + " thư mục, thanh dưới " + newDock.size() + " ứng dụng."
                + (unknown > 0 ? " Có " + unknown + " mục không nhận ra, như tiện ích hoặc lối tắt, đã bỏ qua." : ""));
        focusFirstOnHome();
    }

    // =====================================================================
    //  KÉO THẢ CÓ ĐỌC VỊ TRÍ
    //  Nhấn giữ một mục rồi kéo: mỗi khi qua vị trí mới, launcher đọc vị trí và rung nhẹ.
    //  Nhấc tay: đặt mục vào vị trí cuối cùng và đọc kết quả.
    //  Nhấn giữ mà không kéo: mở menu Thao tác như cũ.
    // =====================================================================

    private static final int DROP_NONE = 0, DROP_SCREEN = 1, DROP_DOCK = 2, DROP_FOLDER = 3;

    private static final int SRC_SCREEN = 0, SRC_DOCK = 1, SRC_DRAWER = 2, SRC_FOLDER = 3;
    private String dragKey = null;
    private int dragSource = SRC_SCREEN;
    private String dragFolderId = null;     // thư mục nguồn khi kéo từ trong thư mục
    private boolean fingerDown = false;     // có ngón tay đang chạm màn hình
    private boolean childrenCancelled = false;
    private boolean dragStarted = false;
    private float dragOriginX, dragOriginY;
    private boolean dragHasOrigin = false;
    private String dragMenuTitle;
    private ActionProvider dragMenu;
    private int dropArea = DROP_NONE;
    private int dropIndex = 0;
    private String dropFolderId = null;
    private String dropDesc = null;

    /** Gọi khi nhấn giữ một mục ở màn hình chính. */
    private boolean layoutLocked() {
        return prefs != null && prefs.getBoolean("layout_locked", false);
    }

    private void setLayoutLocked(boolean on) {
        prefs.edit().putBoolean("layout_locked", on).apply();
        if (on) {
            say("Đã khoá bố cục màn hình chính. Không thể kéo các mục cho đến khi mở khoá.");
            return;
        }
        boolean layoutChanged = syncStoreApps(discoverStoreApps());
        if (syncNativeHome(null) || layoutChanged) {
            renderScreen();
            renderDock();
        }
        say("Đã mở khoá bố cục màn hình chính. Có thể kéo để đổi chỗ.");
    }

    private void beginDragOrMenu(String key, int source, String title, ActionProvider menu) {
        if (key == null || !fingerDown || layoutLocked()) {
            // Bố cục đang khoá (chống kéo nhầm khi bỏ túi): chỉ mở menu
            // Nhấn giữ bằng lệnh của trình đọc (không có ngón tay trên màn hình): mở menu ngay
            showActionDialog(title, menu.get());
            return;
        }
        dragKey = key;
        dragSource = source;
        dragFolderId = source == SRC_FOLDER ? openFolderId : null;
        dragStarted = false;
        dragHasOrigin = false;
        dragMenuTitle = title;
        dragMenu = menu;
        dropArea = DROP_NONE;
        dropDesc = null;
        buzz(25);
    }

    private boolean isDragging() {
        return dragKey != null;
    }

    private String nameOf(String key) {
        if (isInfoKey(key)) return infoName(key);
        if (key.startsWith(FOLDER_PREFIX)) {
            Folder f = folders.get(key.substring(FOLDER_PREFIX.length()));
            return f != null ? "thư mục " + f.name : "thư mục";
        }
        AppItem a = appsByKey.get(key);
        return a != null ? a.label : "";
    }

    private static boolean hit(View v, float rx, float ry) {
        return v != null && v.getVisibility() == View.VISIBLE && withinBounds(v,rx,ry);
    }

    private static boolean withinBounds(View v, float rx, float ry) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return rx >= loc[0] && rx < loc[0] + v.getWidth() && ry >= loc[1] && ry < loc[1] + v.getHeight();
    }

    private void dragMove(float rx, float ry) {
        if (dragKey == null) return;
        if (!dragHasOrigin) {
            dragOriginX = rx;
            dragOriginY = ry;
            dragHasOrigin = true;
            return;
        }
        if (!dragStarted) {
            float slop = 12 * getResources().getDisplayMetrics().density;
            if (Math.abs(rx - dragOriginX) < slop && Math.abs(ry - dragOriginY) < slop) return;
            dragStarted = true;
            if (dragSource == SRC_DRAWER || dragSource == SRC_FOLDER) {
                // Đóng danh sách để thấy màn hình chính, tiếp tục kéo
                drawer.setVisibility(View.GONE);
                home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                drawerTitle.setVisibility(View.GONE);
                search.setVisibility(View.VISIBLE);
                say("Đang kéo " + nameOf(dragKey) + " ra màn hình chính");
            } else {
                say("Đang kéo " + nameOf(dragKey));
            }
        }
        computeDropTarget(rx, ry);
    }

    /** Tìm vị trí dưới ngón tay; đọc lên khi vị trí thay đổi. */
    private void computeDropTarget(float rx, float ry) {
        int area = DROP_NONE, index = 0;
        String folderId = null, desc;
        boolean dragIsApp = appsByKey.get(dragKey) != null;

        if (hit(dock, rx, ry)) {
            area = DROP_DOCK;
            List<String> page = docks.page();
            boolean same = page.contains(dragKey);
            index = page.indexOf(EMPTY);
            if (index < 0) index = same ? page.indexOf(dragKey) : Math.min(DOCK_MAX - 1, page.size());
            desc = "Thanh dưới, " + docks.title() + ", cuối trang, vị trí " + (index + 1);
            for (int j = 0; j < DOCK_MAX; j++) {
                if (!withinBounds(dockButtons[j], rx, ry)) continue;
                String k = dockKeysOnScreen[j];
                if (k == null) {
                    index = j;
                    desc = "Thanh dưới, " + docks.title() + ", vị trí " + (j + 1);
                } else {
                    index = page.indexOf(k);
                    desc = "Thanh dưới, " + docks.title() + ", vị trí " + (index + 1)
                            + (k.equals(dragKey) ? ", vị trí hiện tại" : ", chỗ của " + nameOf(k));
                }
                break;
            }
        } else if (gridMode() && hit(screenArea, rx, ry)) {
            // Lưới: đọc đúng ô dưới ngón tay, kể cả ô trống
            area = DROP_SCREEN;
            List<String> page = screens.page();
            index = -1;
            desc = "Ngoài vùng đặt";
            for (int i = 0; i < gridSlots.size(); i++) {
                if (!hit(gridSlots.get(i), rx, ry)) continue;
                index = i;
                String k = i < page.size() ? page.get(i) : EMPTY;
                boolean occupied = !EMPTY.equals(k) && (appsByKey.get(k) != null
                        || isInfoKey(k)
                        || (k.startsWith(FOLDER_PREFIX) && folders.get(k.substring(FOLDER_PREFIX.length())) != null));
                if (!occupied) {
                    desc = screens.title() + ", " + posText(i) + ", ô trống";
                } else if (k.equals(dragKey)) {
                    desc = screens.title() + ", " + posText(i) + ", vị trí hiện tại";
                } else if (k.startsWith(FOLDER_PREFIX) && dragIsApp
                        && !k.substring(FOLDER_PREFIX.length()).equals(dragFolderId)) {
                    area = DROP_FOLDER;
                    folderId = k.substring(FOLDER_PREFIX.length());
                    desc = screens.title() + ", " + posText(i) + ", vào " + nameOf(k);
                } else {
                    desc = screens.title() + ", " + posText(i) + ", "
                            + (page.contains(dragKey) ? "đổi chỗ với " : "chỗ của ") + nameOf(k);
                }
                break;
            }
            if (index < 0) area = DROP_NONE;
        } else if (hit(screenArea, rx, ry)) {
            area = DROP_SCREEN;
            List<String> page = screens.page();
            boolean same = page.contains(dragKey);
            index = same ? page.size() - 1 : page.size();
            desc = screens.title() + ", cuối trang, " + posText(index);
            for (int i = 0; i < screenCells.size(); i++) {
                View c = screenCells.get(i);
                if (!hit(c, rx, ry)) continue;
                Object tag = c.getTag();
                if (!(tag instanceof String)) {
                    index = 0;
                    desc = screens.title() + ", " + posText(0);
                } else {
                    String k = (String) tag;
                    if (k.startsWith(FOLDER_PREFIX) && dragIsApp && !k.equals(dragKey)
                            && !k.substring(FOLDER_PREFIX.length()).equals(dragFolderId)) {
                        area = DROP_FOLDER;
                        folderId = k.substring(FOLDER_PREFIX.length());
                        desc = "Vào " + nameOf(k);
                    } else {
                        index = page.indexOf(k);
                        desc = screens.title() + ", " + posText(index)
                                + (k.equals(dragKey) ? ", vị trí hiện tại" : ", chỗ của " + nameOf(k));
                    }
                }
                break;
            }
        } else {
            desc = "Ngoài vùng đặt";
        }

        dropArea = area;
        dropIndex = index;
        dropFolderId = folderId;
        if (!desc.equals(dropDesc)) {
            dropDesc = desc;
            buzz(12);
            say(desc);
        }
    }

    private void dragEnd(float rx, float ry) {
        if (dragKey == null) return;
        String key = dragKey;
        boolean started = dragStarted;
        String title = dragMenuTitle;
        ActionProvider menu = dragMenu;
        // Không tính lại ở lúc nhấc tay: khi bật trình đọc màn hình, toạ độ nhấc tay
        // có thể lệch. Đặt đúng vào vị trí vừa đọc cho người dùng nghe.
        dragKey = null;
        dragMenu = null;
        if (!started) {
            showActionDialog(title, menu.get()); // chỉ nhấn giữ, không kéo
            return;
        }
        drop(key);
        if (drawer.getVisibility() != View.VISIBLE) {
            openFolderId = null;
        }
    }

    private void dragCancel() {
        if (dragKey != null && dragStarted) say("Đã huỷ kéo, giữ nguyên vị trí");
        dragKey = null;
        dragMenu = null;
    }

    private void drop(String key) {
        boolean isApp = appsByKey.get(key) != null;
        String name = nameOf(key);
        if (dropArea == DROP_NONE) {
            say("Giữ nguyên vị trí " + name);
            return;
        }
        // Danh sách nguồn: nơi mục đang nằm. Kéo từ danh sách ứng dụng thì không có nguồn (là thêm mới).
        List<String> source = null;
        if (dragSource == SRC_SCREEN) source = screens.page();
        else if (dragSource == SRC_DOCK) source = docks.page();
        else if (dragSource == SRC_FOLDER && folders.get(dragFolderId) != null) source = folders.get(dragFolderId).items;

        if (dropArea == DROP_FOLDER) {
            Folder f = folders.get(dropFolderId);
            if (f == null || !isApp) return;
            if (dragSource == SRC_SCREEN) {
                for (List<String> p : screens.pages) removeFromScreenPage(p, key);
            } else if (dragSource == SRC_DOCK) {
                for (List<String> p : docks.pages) clearDockSlot(p, key);
            } else if (source != null) {
                source.remove(key);
            }
            if (!f.items.contains(key)) f.items.add(key);
            screens.save();
            docks.save();
            saveFolders();
            renderScreen();
            renderDock();
            say("Đã đưa " + name + " vào thư mục " + f.name);
            return;
        }

        if (dropArea == DROP_DOCK && !isApp) {
            say("Chỉ ứng dụng mới đặt được ở thanh dưới. Giữ nguyên vị trí.");
            return;
        }
        if (dropArea == DROP_SCREEN && gridMode()) {
            dropIntoGrid(key, name, source);
            return;
        }
        boolean toDock = dropArea == DROP_DOCK;
        PageSet set = toDock ? docks : screens;
        List<String> target = set.page();
        boolean inTarget = target.contains(key);
        if (!inTarget && filled(target) >= set.max) {
            say((toDock ? "Thanh dưới, " : "") + set.title() + " đã đủ " + set.max + " mục. Giữ nguyên vị trí.");
            return;
        }
        int idx = dropIndex;
        if (toDock) {
            idx = putDockSlot(target, key, idx);
            if (idx < 0) { say("Thanh dưới đã đầy"); return; }
            if (dragSource == SRC_DOCK && !inTarget) {
                for (List<String> page : docks.pages) {
                    if (page != target && clearDockSlot(page,key)) break;
                }
            }
        } else if (inTarget) {
            int old = target.indexOf(key);
            if (old == idx && (source == null || source == target)) {
                say("Giữ nguyên vị trí " + name);
                return;
            }
            target.remove(old);
        }
        if (source != null && source != target) {
            if (dragSource == SRC_SCREEN) removeFromScreenPage(source, key);
            else if (dragSource == SRC_DOCK) clearDockSlot(source,key);
            else source.remove(key);
        }
        if (!toDock) {
            if (idx < 0) idx = 0;
            if (idx > target.size()) idx = target.size();
            target.add(idx, key);
        }
        screens.save();
        docks.save();
        saveFolders();
        renderScreen();
        renderDock();
        say("Đã đặt " + name + " ở " + (toDock ? "thanh dưới, " + set.title() + ", vị trí " + (idx + 1)
                : set.title() + ", " + posText(idx)));

        // Đưa tiêu điểm về mục vừa đặt
        View moved = null;
        if (toDock) {
            for (int j = 0; j < DOCK_MAX; j++) if (key.equals(dockKeysOnScreen[j])) moved = dockButtons[j];
        } else {
            for (int i = 0; i < screenCells.size(); i++) {
                if (key.equals(screenCells.get(i).getTag())) moved = screenCells.get(i);
            }
        }
        focusLater(moved);
    }

    /**
     * Thả vào một ô của lưới:
     *  - Ô trống: mục nằm đúng ô đó.
     *  - Ô đã có mục, và mục đang kéo cũng ở trang này: hai mục đổi chỗ.
     *  - Ô đã có mục, mục đến từ nơi khác: mục cũ dời sang ô trống kế tiếp.
     */
    private void dropIntoGrid(String key, String name, List<String> source) {
        List<String> page = screens.page();
        int pos = dropIndex;
        while (page.size() <= pos) page.add(EMPTY);
        String occ = page.get(pos);
        boolean occValid = !EMPTY.equals(occ) && (appsByKey.get(occ) != null || isInfoKey(occ)
                || (occ.startsWith(FOLDER_PREFIX) && folders.get(occ.substring(FOLDER_PREFIX.length())) != null));
        if (!occValid) occ = EMPTY;
        if (key.equals(occ)) {
            say("Giữ nguyên vị trí " + name);
            screens.save();
            return;
        }
        boolean samePage = page.contains(key);
        if (!samePage && filled(page) >= screens.max) {
            say(screens.title() + " đã đủ " + screens.max + " mục. Giữ nguyên vị trí.");
            screens.save();
            return;
        }
        String extra = "";
        if (samePage) {
            int old = page.indexOf(key);
            page.set(old, occ);          // đổi chỗ (hoặc để lại ô trống)
            page.set(pos, key);
            if (!EMPTY.equals(occ)) extra = ", đổi chỗ với " + nameOf(occ);
        } else {
            if (source != null && source != page) {
                if (dragSource == SRC_DOCK) clearDockSlot(source,key);
                else source.remove(key);
            }
            page.set(pos, key);
            if (!EMPTY.equals(occ)) {
                int free = -1;
                for (int i = pos + 1; i < page.size() && free < 0; i++) if (EMPTY.equals(page.get(i))) free = i;
                for (int i = 0; i < pos && free < 0; i++) if (EMPTY.equals(page.get(i))) free = i;
                if (free >= 0) page.set(free, occ);
                else {
                    page.add(occ);
                    free = page.size() - 1;
                }
                extra = ", " + nameOf(occ) + " dời sang " + posText(free);
            }
        }
        screens.save();
        docks.save();
        saveFolders();
        renderScreen();
        renderDock();
        say("Đã đặt " + name + " ở " + screens.title() + ", " + posText(pos) + extra);
        for (View v : screenCells) if (key.equals(v.getTag())) focusLater(v);
    }

    private final class LauncherFrame extends FrameLayout {
        LauncherFrame(Context context) {
            super(context);
        }

        /** Nhận mọi cú chạm của cửa sổ: theo dõi ngón tay và điều khiển việc kéo ở mọi nơi. */
        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                fingerDown = true;
                childrenCancelled = false;
            }
            if (isDragging()) {
                if (!childrenCancelled) {
                    // Báo cho danh sách và các ô bên dưới là cú chạm đã bị huỷ
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    childrenCancelled = true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    dragMove(ev.getRawX(), ev.getRawY());
                } else if (action == MotionEvent.ACTION_UP) {
                    fingerDown = false;
                    dragEnd(ev.getRawX(), ev.getRawY());
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    fingerDown = false;
                    dragCancel();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) fingerDown = false;
            return super.dispatchTouchEvent(ev);
        }
    }

    private void buzz(long ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(ms);
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  TRUNG TÂM THÔNG BÁO
    //  Mở: vuốt hai ngón xuống ở màn hình chính, hoặc menu Thao tác.
    //  Mỗi thông báo: chạm đúp để mở; menu Thao tác: trả lời, các nút của thông báo, xoá.
    // =====================================================================

    private void openNotifications() {
        if (!ReaderAccess.allow(this)) return;
        closeDrawer(false);
        if (!((MeridianLauncherImportHost) host).openMeridianNotifications()) {
            say("Chưa mở được danh sách thông báo của Meridian.");
        }
    }

    /** Gửi PendingIntent; Android 14 trở lên cần cho phép mở màn hình từ launcher đang hiện. */
    private void sendPending(android.app.PendingIntent pi, Intent fill) throws Exception {
        Bundle opts = null;
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
                java.lang.reflect.Method m = o.getClass().getMethod(
                        "setPendingIntentBackgroundActivityStartMode", int.class);
                m.invoke(o, 1); // MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                opts = o.toBundle();
            } catch (Exception ignored) {}
        }
        if (opts != null) pi.send(this, 0, fill, null, null, null, opts);
        else pi.send(this, 0, fill);
    }

    // =====================================================================
    //  DI CHUYỂN BẰNG CHẠM (không cần kéo)
    //  Chọn "Di chuyển" trong menu Thao tác → vuốt đến vị trí mới → chạm đúp để đặt.
    //  Trong lúc di chuyển, các ô trống của lưới và chỗ cuối trang cũng được đọc để chọn.
    // =====================================================================

    private String moveKey = null;
    private int moveSource = SRC_SCREEN;
    private String moveFolderId = null;
    static final String SLOT_TAG = "@slot:";
    static final String END_TAG = "@end";

    private boolean isMoving() {
        return moveKey != null;
    }

    private QuickAction moveAction(final String key, final int source, String label) {
        return new QuickAction(label, new Runnable() {
            public void run() { startMove(key, source); }
        });
    }

    private void startMove(String key, int source) {
        if (layoutLocked()) {
            say("Bố cục màn hình chính đang khoá. Hãy mở khoá trước khi di chuyển.");
            return;
        }
        moveFolderId = source == SRC_FOLDER ? openFolderId : null;
        moveKey = key;
        moveSource = source;
        if (source == SRC_DRAWER || source == SRC_FOLDER) closeDrawer(false);
        renderScreen();
        renderDock();
        say("Đang di chuyển " + nameOf(key) + (screens.pages.size() > 1 ? ", đang ở " + screens.title() : "")
                + ". Vuốt đến vị trí mới rồi chạm đúp để đặt. "
                + "Ô trống cũng được đọc. Muốn đổi trang, mở menu Thao tác và chọn trang. Nhấn Quay lại để huỷ.");
        focusFirstOnHome();
    }

    private void cancelMove(boolean announce) {
        if (moveKey == null) return;
        moveKey = null;
        renderScreen();
        renderDock();
        if (announce) say("Đã huỷ di chuyển");
    }

    /** Đặt mục đang di chuyển vào vị trí đã chọn (dùng chung cách đặt của kéo thả). */
    private void placeAt(int area, int index, String folderId) {
        String key = moveKey;
        if (key == null) return;
        moveKey = null;
        renderScreen();   // bỏ các ô chọn vị trí
        renderDock();
        dragSource = moveSource;
        dragFolderId = moveFolderId;
        dropArea = area;
        dropIndex = index;
        dropFolderId = folderId;
        drop(key);
    }

    /** Chạm đúp vào một mục ở màn hình phía trên khi đang di chuyển. */
    private void moveTapScreenItem(final String key) {
        if (key.equals(moveKey)) {
            cancelMove(false);
            say("Giữ nguyên vị trí " + nameOf(key));
            return;
        }
        final String targetName = nameOf(key);
        final List<QuickAction> acts = new ArrayList<>();
        boolean movingApp = appsByKey.get(moveKey) != null;
        if (key.startsWith(FOLDER_PREFIX) && movingApp
                && !key.substring(FOLDER_PREFIX.length()).equals(moveFolderId)) {
            final String fid = key.substring(FOLDER_PREFIX.length());
            acts.add(new QuickAction("Đưa vào " + targetName, () -> placeAt(DROP_FOLDER, 0, fid)));
        }
        acts.add(new QuickAction("Đặt trước " + targetName, () -> insertMovingRelativeToScreen(key, false)));
        acts.add(new QuickAction("Đặt sau " + targetName, () -> insertMovingRelativeToScreen(key, true)));
        acts.add(new QuickAction("Đổi chỗ với " + targetName, () -> {
            placeAt(DROP_SCREEN, screens.page().indexOf(key), null);
        }));
        acts.add(new QuickAction("Hủy di chuyển", () -> cancelMove(true)));
        showActionDialog("Di chuyển " + nameOf(moveKey), acts);
    }

    /** Chạm đúp vào một ô của thanh dưới khi đang di chuyển. */
    private void moveTapDock(int slot) {
        final String k = dockKeysOnScreen[slot];
        List<String> page = docks.page();
        if (k == null) {
            if (slot < page.size() && !EMPTY.equals(page.get(slot))) return;
            placeAt(DROP_DOCK, slot, null);
            return;
        }
        if (k.equals(moveKey)) {
            cancelMove(false);
            say("Giữ nguyên vị trí " + nameOf(k));
            return;
        }
        final String targetName = nameOf(k);
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Đặt trước " + targetName, () -> insertMovingRelativeToDock(k, false)));
        acts.add(new QuickAction("Đặt sau " + targetName, () -> insertMovingRelativeToDock(k, true)));
        acts.add(new QuickAction("Đổi chỗ với " + targetName, () -> {
            placeAt(DROP_DOCK, docks.page().indexOf(k), null);
        }));
        acts.add(new QuickAction("Hủy di chuyển", () -> cancelMove(true)));
        showActionDialog("Di chuyển " + nameOf(moveKey), acts);
    }

    private void removeMoveKeyFromOrigin(String key) {
        if (moveSource == SRC_SCREEN) {
            for (List<String> p : screens.pages) {
                int i = p.indexOf(key);
                if (i >= 0) {
                    p.remove(i);
                    break;
                }
            }
        } else if (moveSource == SRC_DOCK) {
            for (List<String> p : docks.pages) {
                if (clearDockSlot(p, key)) break;
            }
        } else if (moveSource == SRC_FOLDER && moveFolderId != null) {
            Folder f = folders.get(moveFolderId);
            if (f != null) {
                f.items.remove(key);
                saveFolders();
            }
        }
    }

    private void insertMovingRelativeToScreen(String targetKey, boolean after) {
        String key = moveKey;
        if (key == null) return;
        List<String> page = screens.page();
        boolean alreadyOnPage = page.contains(key);
        if (!alreadyOnPage && filled(page) >= screens.max) {
            cancelMove(false);
            say(screens.title() + " đã đầy, không thể chèn thêm");
            return;
        }
        moveKey = null;
        removeMoveKeyFromOrigin(key);
        if (gridMode()) {
            while (page.size() >= screens.max) {
                int emptyIdx = page.lastIndexOf(EMPTY);
                if (emptyIdx >= 0) page.remove(emptyIdx);
                else break;
            }
        }
        int targetIdx = page.indexOf(targetKey);
        if (targetIdx < 0) {
            placeInScreen(page, key);
        } else {
            int insertIdx = Math.max(0, Math.min(page.size(), after ? targetIdx + 1 : targetIdx));
            page.add(insertIdx, key);
        }
        screens.save();
        docks.save();
        renderScreen();
        renderDock();
        say("Đã đặt " + nameOf(key) + (after ? " sau " : " trước ") + nameOf(targetKey));
    }

    private void insertMovingRelativeToDock(String targetKey, boolean after) {
        String key = moveKey;
        if (key == null) return;
        if (key.startsWith(FOLDER_PREFIX) || isInfoKey(key)) {
            cancelMove(false);
            say("Không đặt được mục này xuống thanh dưới");
            return;
        }
        List<String> page = docks.page();
        boolean alreadyOnPage = page.contains(key);
        if (!alreadyOnPage && filled(page) >= docks.max) {
            cancelMove(false);
            say(docks.title() + " đã đầy, hãy chọn Đổi chỗ hoặc bỏ bớt 1 mục");
            return;
        }
        moveKey = null;
        removeMoveKeyFromOrigin(key);
        if (page.contains(key)) clearDockSlot(page, key);
        int gap = page.indexOf(EMPTY);
        if (gap >= 0) page.remove(gap);
        int targetIdx = page.indexOf(targetKey);
        if (targetIdx < 0) {
            page.add(key);
        } else {
            int insertIdx = Math.max(0, Math.min(page.size(), after ? targetIdx + 1 : targetIdx));
            page.add(insertIdx, key);
        }
        screens.save();
        docks.save();
        renderScreen();
        renderDock();
        say("Đã đặt " + nameOf(key) + (after ? " sau " : " trước ") + nameOf(targetKey));
    }

    /** Ô chọn vị trí (ô trống của lưới, hoặc cuối trang) chỉ hiện khi đang di chuyển. */
    private TextView makeMoveSlot(String text, final String tag) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTag(tag);
        t.setTextSize(gridMode() ? 14 : 20);
        t.setGravity(gridMode() ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        t.setMinHeight(gridMode() ? 0 : 110);
        t.setPadding(8, 8, 8, 8);
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!isMoving()) return;
                if (END_TAG.equals(tag)) {
                    List<String> page = screens.page();
                    placeAt(DROP_SCREEN, page.contains(moveKey) ? page.size() - 1 : page.size(), null);
                } else {
                    placeAt(DROP_SCREEN, Integer.parseInt(tag.substring(SLOT_TAG.length())), null);
                }
            }
        });
        attachActions(t, new ActionProvider() {
            public List<QuickAction> get() { return moveModeActions(); }
        });
        return t;
    }

    /** Menu Thao tác trong lúc di chuyển. */
    private List<QuickAction> moveModeActions() {
        List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Huỷ di chuyển " + nameOf(moveKey), new Runnable() {
            public void run() { cancelMove(true); }
        }));
        if (screens.pages.size() > 1) {
            acts.add(new QuickAction("Chọn trang màn hình để đặt, đang ở " + screens.title(), new Runnable() {
                public void run() {
                    chooseScreenPage("Đặt " + nameOf(moveKey) + " vào trang nào", false, new PagePicked() {
                        public void picked(int page) { goToPageForMove(page); }
                    });
                }
            }));
        }
        acts.add(new QuickAction("Trang màn hình tiếp theo", new Runnable() {
            public void run() { changeScreenPage(+1); }
        }));
        acts.add(new QuickAction("Trang màn hình trước", new Runnable() {
            public void run() { changeScreenPage(-1); }
        }));
        acts.add(new QuickAction("Trang tiếp theo của thanh dưới", new Runnable() {
            public void run() { changeDockPage(+1); }
        }));
        acts.add(new QuickAction("Trang trước của thanh dưới", new Runnable() {
            public void run() { changeDockPage(-1); }
        }));
        return acts;
    }

    // ----- Chọn trang khi thêm hoặc di chuyển từ danh sách ứng dụng -----

    interface PagePicked {
        void picked(int page);
    }

    /** Danh sách trang màn hình: tên trang, số mục, đầy hay còn chỗ; thêm "Trang mới" ở cuối. */
    private void chooseScreenPage(String title, final boolean allowNew, final PagePicked cb) {
        List<QuickAction> ps = new ArrayList<>();
        for (int i = 0; i < screens.pages.size(); i++) {
            final int p = i;
            int n = filled(screens.pages.get(i));
            boolean full = n >= screens.max;
            ps.add(new QuickAction(screens.title(i) + ", " + (full ? "đã đầy" : n + " trên " + screens.max + " mục")
                    + (i == screens.current ? ", đang mở" : ""), new Runnable() {
                public void run() { cb.picked(p); }
            }));
        }
        ps.add(new QuickAction("Trang mới", new Runnable() {
            public void run() {
                screens.pages.add(new ArrayList<String>());
                screens.names.add("");
                screens.save();
                cb.picked(screens.pages.size() - 1);
            }
        }));
        showActionDialog(title, ps);
    }

    private void addToChosenScreenPage(final AppItem a) {
        if (screens.pages.size() <= 1) {
            if (addToScreen(a.key, a.label)) say("Đã thêm " + a.label + " vào " + screens.title());
            return;
        }
        chooseScreenPage("Thêm " + a.label + " vào trang nào", true, new PagePicked() {
            public void picked(int p) {
                List<String> page = screens.pages.get(p);
                if (page.contains(a.key)) {
                    say(a.label + " đã có trên " + screens.title(p));
                    return;
                }
                if (filled(page) >= screens.max) {
                    say(screens.title(p) + " đã đầy. Hãy chọn trang khác");
                    return;
                }
                placeInScreen(page, a.key);
                screens.save();
                renderScreen();
                say("Đã thêm " + a.label + " vào " + screens.title(p));
            }
        });
    }

    private void addToChosenDockPage(final AppItem a) {
        if (docks.pages.size() <= 1) {
            if (addToDock(a)) say("Đã thêm " + a.label + " vào " + docks.title());
            return;
        }
        List<QuickAction> ps = new ArrayList<>();
        for (int i = 0; i < docks.pages.size(); i++) {
            final int p = i;
            final List<String> page = docks.pages.get(i);
            boolean full = filled(page) >= DOCK_MAX;
            ps.add(new QuickAction(docks.title(i) + ", " + (full ? "đã đầy" : filled(page) + " trên " + DOCK_MAX + " ứng dụng"),
                    new Runnable() {
                        public void run() {
                            if (page.contains(a.key)) {
                                say(a.label + " đã có trên " + docks.title(p));
                                return;
                            }
                            if (filled(page) >= DOCK_MAX) {
                                say(docks.title(p) + " đã đầy. Hãy chọn trang khác");
                                return;
                            }
                            placeInScreen(page, a.key);
                            docks.save();
                            renderDock();
                            say("Đã thêm " + a.label + " vào " + docks.title(p) + " thanh dưới");
                        }
                    }));
        }
        showActionDialog("Thêm " + a.label + " vào trang nào của thanh dưới", ps);
    }

    /** Di chuyển từ danh sách hoặc thư mục: chọn trang trước, rồi chọn vị trí trên trang đó. */
    private void moveFromListToPage(final String key, final int source) {
        if (screens.pages.size() <= 1) {
            startMove(key, source);
            return;
        }
        chooseScreenPage("Di chuyển " + nameOf(key) + " ra trang nào", true, new PagePicked() {
            public void picked(int p) {
                if (filled(screens.pages.get(p)) >= screens.max && !screens.pages.get(p).contains(key)) {
                    say(screens.title(p) + " đã đầy. Hãy chọn trang khác");
                    return;
                }
                screens.current = p;
                startMove(key, source);
            }
        });
    }

    /** Đang di chuyển: nhảy sang trang đã chọn và đọc các vị trí. */
    private void goToPageForMove(int p) {
        screens.current = p;
        renderScreen();
        renderDock();
        say("Đang ở " + screens.title() + ". Vuốt đến vị trí mới rồi chạm đúp để đặt " + nameOf(moveKey));
        focusFirstOnHome();
    }

    // =====================================================================
    //  THAO TÁC NHANH
    // =====================================================================

    private void attachActions(View v, final ActionProvider provider) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            List<QuickAction> last;

            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                Object gridTag = host.getTag(TAG_GRID_POS);
                if (gridTag instanceof int[]) {
                    int[] pos = (int[]) gridTag;
                    info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                            pos[0], 1, pos[1], 1, false));
                }
                Object selTag = host.getTag(TAG_SELECTED_STATE);
                if (Boolean.TRUE.equals(selTag) && Build.VERSION.SDK_INT >= 30) {
                    info.setStateDescription("Đã chọn");
                }
                // Off-screen nodes expose labels and SHOW_ON_SCREEN, not costly per-app shortcut queries.
                if (host instanceof LauncherDrawerSurface.Cell && !info.isVisibleToUser()) {
                    last = null;
                    return;
                }
                last = provider.get();
                for (int i = 0; i < last.size(); i++) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            ACTION_BASE + i, last.get(i).label));
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (last != null && action >= ACTION_BASE && action < ACTION_BASE + last.size()) {
                    last.get(action - ACTION_BASE).run.run();
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                    runtimeHandler.removeCallbacks(announceUnread);
                    srFocus = host;
                    int focusedCount = focusedUnreadCount(host);
                    unreadAnnouncement.focus(host, Math.max(0, focusedCount));
                    rememberFocus(host);
                } else if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                        && srFocus == host) {
                    runtimeHandler.removeCallbacks(announceUnread);
                    unreadAnnouncement.focus(null, 0);
                    srFocus = null;
                }
                boolean handled = super.performAccessibilityAction(host, action, args);
                if (handled && action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS
                        && restorePending && resumed && home != null && home.hasWindowFocus()) {
                    home.removeCallbacks(restoreFocusRunnable);
                    restorePending = false;
                    pendingRestoreFocus = null;
                    rememberFocus(host);
                }
                return handled;
            }
        });
    }

    /** Hiển thị đầy đủ lối tắt trực tiếp của ứng dụng (không giới hạn số lượng). */
    private List<QuickAction> compactShortcuts(final AppItem a) {
        if (a == null || a.shortcutId != null || a.meridianCommand != null
                || a.packageName == null || a.packageName.isEmpty()) {
            return Collections.emptyList();
        }
        if (isLockedKey(appLockKey(a))) {
            return Collections.emptyList();
        }
        return new ArrayList<>(appShortcuts(a));
    }

    private List<QuickAction> quickActionsForApp(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>(compactShortcuts(a));
        if (a.packageName != null && a.shortcutId == null && a.meridianCommand == null
                && LauncherShortcutProfile.available(this, a) && !isLockedKey(appLockKey(a))) {
            acts.add(new QuickAction("Tuỳ chỉnh thao tác nhanh của " + a.label,
                    () -> showAppActionSettings(a)));
        }
        return acts;
    }

    /** Ứng dụng trong danh sách tất cả ứng dụng. */
    private List<QuickAction> actionsForListItem(final AppItem a) {
        if (selectMode) return selectionActions(a);
        List<QuickAction> acts = quickActionsForApp(a);
        acts.add(new QuickAction("Đưa ra màn hình chính / thanh dưới", () -> showAddAppTargetDialog(a)));
        acts.add(startSelectAction(a));
        acts.add(new QuickAction("Tùy chọn ứng dụng", () -> showActionDialog(a.label, systemActions(a))));
        return acts;
    }

    private void showAddAppTargetDialog(final AppItem a) {
        final List<QuickAction> dest = new ArrayList<>();
        dest.add(new QuickAction("Thêm vào màn hình chính", () -> addToChosenScreenPage(a)));
        dest.add(new QuickAction("Thêm vào thanh dưới", () -> addToChosenDockPage(a)));
        showActionDialog("Đưa " + a.label + " ra màn hình", dest);
    }

    /** Mục trên màn hình phía trên. key = null nghĩa là trang đang trống. */
    private List<QuickAction> actionsForScreenItem(final String key) {
        List<QuickAction> acts = new ArrayList<>();
        final boolean isInfo = isInfoKey(key);
        if (key != null && key.startsWith(FOLDER_PREFIX)) {
            return actionsForFolderOnScreen(key);
        }
        final AppItem a = (key == null || isInfo) ? null : appsByKey.get(key);
        if (isMoving()) return moveModeActions();
        if (selectMode) return selectionActions(a);

        if (key == null) {
            acts.addAll(commonActions());
            return acts;
        }

        if (isInfo && widgets != null) {
            for (LauncherWidgets.Action wa : widgets.getWidgetActions(key)) {
                acts.add(new QuickAction(wa.label, () -> { if (ReaderAccess.allow(this)) wa.run.run(); }));
            }
        }
        if (a != null) acts.addAll(quickActionsForApp(a));
        if (!layoutLocked()) {
            acts.add(moveAction(key, SRC_SCREEN, "Di chuyển"));
        } else {
            acts.add(new QuickAction("Mở khóa bố cục", () -> setLayoutLocked(false)));
        }
        if (a != null) acts.add(startSelectAction(a));
        final String name = isInfo ? infoName(key) : (a != null ? a.label : "");
        acts.add(new QuickAction("Bỏ khỏi màn hình", () -> {
            removeFromScreen(key);
            say("Đã bỏ " + name + " khỏi " + screens.title());
            focusFirstOnHome();
        }));
        if (a != null) {
            acts.add(new QuickAction("Tùy chọn ứng dụng", () -> showActionDialog(a.label, systemActions(a))));
        }
        acts.add(new QuickAction("Quản lý trang và màn hình", this::showPageAndHomeManager));
        return acts;
    }

    /** Ứng dụng trên thanh dưới. a = null nghĩa là trang đang trống. */
    private List<QuickAction> actionsForDockItem(final AppItem a) {
        if (isMoving()) return moveModeActions();
        if (selectMode) return selectionActions(a);
        List<QuickAction> acts = new ArrayList<>();
        if (a == null) {
            acts.addAll(commonActions());
            return acts;
        }
        acts.addAll(quickActionsForApp(a));
        if (!layoutLocked()) {
            acts.add(moveAction(a.key, SRC_DOCK, "Di chuyển"));
        } else {
            acts.add(new QuickAction("Mở khóa bố cục", () -> setLayoutLocked(false)));
        }
        acts.add(startSelectAction(a));
        acts.add(new QuickAction("Bỏ khỏi thanh dưới", () -> {
            removeFromDock(a);
            say("Đã bỏ " + a.label + " khỏi " + docks.title());
            focusFirstOnHome();
        }));
        acts.add(new QuickAction("Tùy chọn ứng dụng", () -> showActionDialog(a.label, systemActions(a))));
        acts.add(new QuickAction("Quản lý trang và màn hình", this::showPageAndHomeManager));
        return acts;
    }

    private List<QuickAction> systemActions(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>();
        if (a == null || a.shortcutId != null || a.meridianCommand != null) {
            if (a != null && a.shortcutId != null) {
                acts.add(new QuickAction("Đổi tên lối tắt", () -> showRenameDialog(a)));
            }
            return acts;
        }
        final boolean hasPkg = a.packageName != null && !a.packageName.isEmpty();
        final boolean isPlugin = a.pluginId != null && !a.pluginId.isEmpty();
        if (!hasPkg && !isPlugin) {
            return acts;
        }
        final String prefKey = appPrefKey(a);
        final String lockKey = appLockKey(a);
        if (lockKey != null && isLockedKey(lockKey)) {
            acts.add(new QuickAction("Bỏ khóa khi mở từ Launcher",
                    () -> toggleLockedKey(lockKey, a.label)));
            return acts;
        }
        if (prefKey != null && !prefKey.isEmpty()) {
            acts.add(new QuickAction(a.favorite ? "Bỏ khỏi Yêu thích" : "Thêm vào Yêu thích", new Runnable() {
                public void run() {
                    toggleSet(KEY_FAV, prefKey);
                    say(a.favorite ? "Đã bỏ " + a.label + " khỏi Yêu thích"
                            : "Đã thêm " + a.label + " vào Yêu thích");
                    loadApps();
                }
            }));
            acts.add(new QuickAction("Đổi tên ứng dụng", new Runnable() {
                public void run() { showRenameDialog(a); }
            }));
            acts.add(new QuickAction("Ẩn khỏi danh sách", new Runnable() {
                public void run() {
                    toggleSet(KEY_HIDDEN, prefKey);
                    say("Đã ẩn " + a.label);
                    loadApps();
                }
            }));
        }
        if (lockKey != null) {
            acts.add(new QuickAction("Yêu cầu xác thực khi mở từ Launcher", () -> {
                toggleLockedKey(lockKey, a.label);
            }));
        }
        if (hasPkg && !LauncherShortcutProfile.personal(a.userHandle)) {
            if (a.className != null && LauncherShortcutProfile.available(this, a)) {
                acts.add(new QuickAction("Thông tin ứng dụng", () -> {
                    try {
                        LauncherApps la = getSystemService(LauncherApps.class);
                        if (la != null && LauncherShortcutProfile.available(this, a)) {
                            la.startAppDetailsActivity(new ComponentName(a.packageName, a.className),
                                    a.userHandle, null, null);
                            return;
                        }
                    } catch (RuntimeException unavailable) { /* No package-only fallback. */ }
                    say("Không mở được thông tin ứng dụng trong hồ sơ này");
                }));
            }
            return acts;
        }
        if (hasPkg) {
            if (prefs.getBoolean("perm_in_actions", true)) {
                final List<QuickAction> missingPerms = missingPermissionActions(a);
                if (!missingPerms.isEmpty()) {
                    acts.add(new QuickAction("Quyền chưa cấp (" + missingPerms.size() + ")",
                            () -> showActionDialog("Quyền chưa cấp của " + a.label, missingPerms)));
                }
            }
            acts.add(new QuickAction("Thiết lập Meridian cho ứng dụng này", () -> showMeridianAppSettings(a)));
            acts.add(new QuickAction("Thông tin ứng dụng", new Runnable() {
                public void run() {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + a.packageName)));
                }
            }));
            acts.add(new QuickAction("Gỡ cài đặt", new Runnable() {
                public void run() { uninstallPackage(a.packageName, a.label); }
            }));
        }
        return acts;
    }

    private void showMeridianAppSettings(final AppItem a) {
        if (!ReaderAccess.allow(this)) return;
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Chạm trực tiếp (Meridian)", () -> {
            try {
                if (!ReaderAccess.allow(this)) return;
                runtime.toggleAppDirectTouch(a.packageName, new ResultReceiver(runtimeHandler) {
                    @Override protected void onReceiveResult(int code, Bundle data) {
                        if (code == 1 && data != null) {
                            boolean on = data.getBoolean("direct_touch_enabled", false);
                            boolean master = data.getBoolean("direct_touch_master_enabled", false);
                            say((on ? "Đã chọn" : "Đã bỏ chọn") + " chạm trực tiếp cho " + a.label
                                    + (on && !master ? ". Công tắc Chạm trực tiếp của Meridian đang tắt." : ""));
                        }
                    }
                });
            } catch (RuntimeException | LinkageError e) {
                say("Chưa kết nối được với Meridian");
            }
        }));
        acts.add(new QuickAction("Cử chỉ riêng (Meridian)", () -> {
            try {
                if (!ReaderAccess.allow(this)) return;
                runtime.openAppAccessibilitySettings(a.packageName, "app_gestures");
            } catch (RuntimeException | LinkageError e) {
                say("Chưa mở được cài đặt cử chỉ riêng");
            }
        }));
        acts.add(new QuickAction("Nhãn tùy chỉnh (Meridian)", () -> {
            try {
                if (!ReaderAccess.allow(this)) return;
                runtime.openAppAccessibilitySettings(a.packageName, "custom_labels");
            } catch (RuntimeException | LinkageError e) {
                say("Chưa mở được cài đặt nhãn tùy chỉnh");
            }
        }));
        showActionDialog("Thiết lập Meridian cho " + a.label, acts);
    }

    private List<QuickAction> commonActions() {
        List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Mở danh sách ứng dụng", new Runnable() {
            public void run() { openDrawer(); }
        }));
        acts.add(new QuickAction("Mở trung tâm thông báo", new Runnable() {
            public void run() { openNotifications(); }
        }));
        acts.add(new QuickAction("Quản lý trang và màn hình", this::showPageAndHomeManager));
        if (layoutLocked()) {
            acts.add(new QuickAction("Mở khoá bố cục màn hình chính", new Runnable() {
                public void run() { setLayoutLocked(false); }
            }));
        }
        acts.add(new QuickAction("Cài đặt trình khởi chạy", new Runnable() {
            public void run() { showLauncherSettings(); }
        }));
        return acts;
    }

    /** Lối tắt riêng của ứng dụng (Telegram: đoạn chat gần nhất...). Cần là launcher mặc định. */
    private List<QuickAction> appShortcuts(final AppItem a) {
        if (!ReaderAccess.enabled(this)) return Collections.emptyList();
        if (a == null || a.shortcutId != null || a.meridianCommand != null
                || a.packageName == null || a.packageName.isEmpty()) {
            return new ArrayList<>();
        }
        final String owner = LauncherShortcutProfile.owner(a);
        if (!LauncherShortcutProfile.available(this, a)) {
            shortcutCache.remove(owner);
            return Collections.emptyList();
        }
        List<QuickAction> cached = shortcutCache.get(owner);
        if (cached != null) return cached;

        // The macro recorder stores only a package, so it cannot address another profile.
        List<QuickAction> acts = LauncherShortcutProfile.personal(a.userHandle)
                ? new ArrayList<>(customActions(a)) : new ArrayList<>();
        Set<String> matchedNotifKeys = new HashSet<>();
        Set<String> matchedShortcutIds = new HashSet<>();
        if (Build.VERSION.SDK_INT >= 25) {
            try {
                final LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
                if (la != null && la.hasShortcutHostPermission()) {
                    LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
                    q.setPackage(a.packageName);
                    int flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED;
                    // Android 11+: lấy thêm lối tắt "hội thoại" đã lưu (Telegram, Zalo, Messenger
                    // dùng loại này cho các đoạn chat gần nhất). FLAG_MATCH_CACHED = 1 << 4.
                    if (Build.VERSION.SDK_INT >= 30) flags |= (1 << 4);
                    q.setQueryFlags(flags);
                    List<ShortcutInfo> rawInfos = la.getShortcuts(q, a.userHandle);
                    List<ShortcutInfo> infos = null;
                    if (rawInfos != null) {
                        Set<String> homeShortcutIds = LauncherPinnedShortcutHelper.collectPlacedShortcutIds(
                                owner, allPlacedKeys());
                        homeShortcutIds.addAll(LauncherPinnedShortcutHelper.collectHomeShortcutIdsFromPrefKeys(
                                owner, prefs.getAll().keySet()));
                        infos = new ArrayList<>(rawInfos.size());
                        for (ShortcutInfo si : rawInfos) {
                            if (!LauncherShortcutProfile.matches(si, a.packageName, a.userHandle)) continue;
                            if (LauncherPinnedShortcutHelper.shouldHideHomePinnedShortcutFromAppActions(
                                    si.getId(), si.isPinned(), si.isDynamic(),
                                    si.isDeclaredInManifest(), homeShortcutIds)) {
                                continue;
                            }
                            infos.add(si);
                        }
                    }
                    List<ShortcutEntry> ordered = infos != null ? orderShortcuts(a, infos) : Collections.emptyList();
                    for (final ShortcutEntry e : filterShortcuts(owner, ordered)) {
                        acts.add(new QuickAction(e.spoken, new Runnable() {
                            public void run() { openConversation(la, e, a); }
                        }));
                        if (e.unread > 0) {
                            matchedNotifKeys.add(normalize(e.label));
                            if (e.info != null && e.info.getId() != null) matchedShortcutIds.add(e.info.getId());
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        // Đoạn chat có tin chưa đọc từ thông báo (chạy độc lập cả khi ứng dụng không cấp shortcut
        // hoặc chưa đặt Meridian làm launcher mặc định).
        if (scBool("new", owner, true)) {
            List<android.service.notification.StatusBarNotification> pkgNotifs = activePackageChatNotifications(a);
            Map<String, UnreadNotifChat> fallbackByKey = new java.util.LinkedHashMap<>();
            for (final android.service.notification.StatusBarNotification sbn : pkgNotifs) {
                android.app.Notification n = sbn.getNotification();
                if (n == null || n.extras == null) continue;
                if (!MeridianNotificationService.countsAsUnread(sbn)) continue;
                if (Build.VERSION.SDK_INT >= 29 && n.getShortcutId() != null
                        && matchedShortcutIds.contains(n.getShortcutId())) {
                    continue;
                }
                String title = notificationChatTitle(n);
                if (title.isEmpty()) continue;
                String normKey = normalize(title);
                if (normKey.isEmpty() || matchedNotifKeys.contains(normKey)) continue;
                int count = MeridianNotificationService.unreadCount(sbn);
                boolean isGroup = isGroupChatNotification(n, title);
                UnreadNotifChat existing = fallbackByKey.get(normKey);
                if (existing == null) {
                    UnreadNotifChat chat = new UnreadNotifChat();
                    chat.title = title;
                    chat.isGroup = isGroup;
                    chat.unread = count;
                    chat.postTime = sbn.getPostTime();
                    chat.intent = n.contentIntent;
                    fallbackByKey.put(normKey, chat);
                } else {
                    existing.unread += count;
                    existing.isGroup = existing.isGroup || isGroup;
                    if (n.contentIntent != null && sbn.getPostTime() >= existing.postTime) {
                        existing.intent = n.contentIntent;
                    }
                    existing.postTime = Math.max(existing.postTime, sbn.getPostTime());
                }
            }
            List<UnreadNotifChat> fallbackList = new ArrayList<>(fallbackByKey.values());
            Collections.sort(fallbackList, (x, y) -> Long.compare(y.postTime, x.postTime));
            for (final UnreadNotifChat chat : fallbackList) {
                final android.app.PendingIntent pi = chat.intent;
                acts.add(new QuickAction(formatUnreadChatSpoken(chat.title, chat.isGroup, chat.unread, false), () -> {
                    if (!ReaderAccess.allow(this)) return;
                    if (!checkShortcutProfile(a)) return;
                    if (pi != null) {
                        try {
                            Bundle opts = allowStartOptions();
                            if (opts != null && Build.VERSION.SDK_INT >= 23) {
                                pi.send(LauncherActivity.this, 0, null, null, null, null, opts);
                            } else {
                                pi.send();
                            }
                            if (Build.VERSION.SDK_INT < 31 || pi.isActivity()) appOpened(a);
                            return;
                        } catch (Exception ignored) {}
                    }
                    launchApp(a);
                }));
            }
        }
        int knownUnread = 0;
        for (android.service.notification.StatusBarNotification sbn : activePackageChatNotifications(a)) {
            if (MeridianNotificationService.countsAsUnread(sbn)
                    && !notificationChatTitle(sbn.getNotification()).isEmpty()) {
                knownUnread += MeridianNotificationService.unreadCount(sbn);
            }
        }
        int totalUnread = notifCount(a);
        if (scBool("new", owner, true) && totalUnread > knownUnread) {
            acts.add(new QuickAction("Có " + totalUnread + " tin chưa đọc, mở " + a.label + " để xem",
                    () -> launchApp(a)));
        }
        shortcutCache.put(owner, acts);
        return acts;
    }

    // =====================================================================
    //  TUỲ CHỈNH THAO TÁC NHANH THEO ỨNG DỤNG
    //  - Lọc đoạn chat: đã ghim, có tin mới, số đoạn chat cũ, lối tắt cố định.
    //  - Ghim đoạn chat: Meridian ghim lối tắt, đoạn chat luôn còn dù ứng dụng không còn đưa ra.
    //  - Thao tác tự tạo: tìm bằng giọng nói, hoặc ghi lại các lần chạm trong ứng dụng rồi bấm hộ.
    // =====================================================================

    private boolean scBool(String what, String pkg, boolean def) {
        if (pkg == null || pkg.isEmpty()) return false;
        return prefs.getBoolean("sc_" + what + "_" + pkg, def);
    }

    private int scOld(String pkg) {
        return prefs.getInt("sc_old_" + pkg, -1); // -1: tất cả
    }

    private List<ShortcutEntry> filterShortcuts(String pkg, List<ShortcutEntry> in) {
        boolean showPinned = scBool("pin", pkg, true);
        boolean showNew = scBool("new", pkg, true);
        boolean showFixed = scBool("fixed", pkg, true);
        int old = scOld(pkg);
        List<ShortcutEntry> out = new ArrayList<>();
        int oldShown = 0;
        for (ShortcutEntry e : in) {
            if (e.fixed) {
                if (showFixed) out.add(e);
            } else if (e.pinned) {
                if (showPinned) out.add(e);
                else if (e.unread > 0 && showNew) out.add(e);
            } else if (e.unread > 0) {
                if (showNew) out.add(e);
            } else if (old < 0 || oldShown < old) {
                out.add(e);
                oldShown++;
            }
        }
        return out;
    }

    private String oldCountText(int n) {
        return n < 0 ? "hiện tất cả" : (n == 0 ? "ẩn hết" : "hiện " + n + " đoạn gần nhất");
    }

    /**
     * Menu "Tuỳ chỉnh thao tác nhanh": chia thành các mục rõ ràng, mỗi mục mở một menu con.
     */
    private void showAppActionSettings(final AppItem a) {
        if (!ReaderAccess.allow(this)) return;
        final String pkg = a.packageName;
        List<QuickAction> acts = new ArrayList<>();
        if (LauncherShortcutProfile.personal(a.userHandle)) {
            final List<String[]> mine = loadCustomActions(pkg);
            acts.add(new QuickAction("Tạo thao tác mới. Meridian nhớ các nút bạn bấm trong " + a.label + " rồi lần sau bấm hộ",
                    new Runnable() {
                        public void run() { startRecordFlow(a); }
                    }));
            boolean hasVoiceSearch = false;
            for (String[] action : mine) {
                if ("voice".equals(action[0])) hasVoiceSearch = true;
            }
            if (!hasVoiceSearch) {
                acts.add(new QuickAction("Thêm lệnh tìm bằng giọng nói cho " + a.label, () -> {
                    addCustomAction(pkg, "voice", "Tìm bằng giọng nói", "");
                    say("Đã thêm vào danh sách Lệnh Meridian");
                    showAppActionSettings(a);
                }));
            }
            acts.add(new QuickAction("Thao tác bạn đã tạo: " + (mine.isEmpty() ? "chưa có" : mine.size() + " thao tác"),
                    new Runnable() {
                        public void run() { showMyActions(a); }
                    }));
        }
        acts.add(new QuickAction("Chọn đoạn chat được hiện trong menu Thao tác", new Runnable() {
            public void run() { showChatFilter(a); }
        }));
        acts.add(new QuickAction("Ghim hoặc bỏ ghim đoạn chat", new Runnable() {
            public void run() { showPinChooser(a); }
        }));
        showActionDialog("Tuỳ chỉnh thao tác nhanh của " + a.label, acts);
    }

    /** Danh sách thao tác đã tạo. */
    private void showMyActions(final AppItem a) {
        List<String[]> list = loadCustomActions(a.packageName);
        if (list.isEmpty()) {
            say("Chưa có thao tác nào. Chọn Tạo thao tác mới để bắt đầu");
            showAppActionSettings(a);
            return;
        }
        List<QuickAction> acts = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final String[] c = list.get(i);
            String kind = "voice".equals(c[0]) ? "tìm bằng giọng nói" : countSteps(c[2]) + " bước";
            acts.add(new QuickAction(c[1] + ", " + kind,
                    new Runnable() {
                        public void run() { editCustomAction(a, idx); }
                    }));
        }
        showActionDialog("Thao tác bạn đã tạo cho " + a.label, acts);
    }

    /** Chọn đoạn chat nào hiện trong menu Thao tác. */
    private void showChatFilter(final AppItem a) {
        final String pkg = LauncherShortcutProfile.owner(a);
        final List<QuickAction> acts = new ArrayList<>();
        final Runnable reopen = new Runnable() {
            public void run() {
                shortcutCache.remove(pkg);
                home.postDelayed(new Runnable() {
                    public void run() { showChatFilter(a); }
                }, 900);
            }
        };
        String[][] toggles = {
                {"pin", "Đoạn chat đã ghim"},
                {"new", "Đoạn chat có tin nhắn mới"},
                {"fixed", "Lối tắt có sẵn của ứng dụng, ví dụ Chat mới"}};
        for (final String[] t : toggles) {
            final boolean on = scBool(t[0], pkg, true);
            acts.add(new QuickAction(t[1] + ": " + (on ? "Hiện" : "Ẩn"),
                    new Runnable() {
                        public void run() {
                            prefs.edit().putBoolean("sc_" + t[0] + "_" + pkg, !on).apply();
                            say(t[1] + ": " + (on ? "đã ẩn" : "đã hiện"));
                            reopen.run();
                        }
                    }));
        }
        acts.add(new QuickAction("Đoạn chat cũ: " + oldCountText(scOld(pkg)),
                new Runnable() {
                    public void run() {
                        List<QuickAction> ns = new ArrayList<>();
                        for (final int n : new int[]{-1, 0, 1, 3, 5, 10}) {
                            ns.add(new QuickAction(oldCountText(n) + (n == scOld(pkg) ? ", đang dùng" : ""), new Runnable() {
                                public void run() {
                                    prefs.edit().putInt("sc_old_" + pkg, n).apply();
                                    say("Đoạn chat cũ: " + oldCountText(n));
                                    reopen.run();
                                }
                            }));
                        }
                        showActionDialog("Hiện bao nhiêu đoạn chat cũ", ns);
                    }
                }));
        acts.add(new QuickAction("Đặt lại như ban đầu: hiện tất cả", new Runnable() {
            public void run() {
                prefs.edit().remove("sc_pin_" + pkg).remove("sc_new_" + pkg).remove("sc_fixed_" + pkg)
                        .remove("sc_old_" + pkg).apply();
                say("Đã đặt lại, hiện tất cả đoạn chat");
                reopen.run();
            }
        }));
        showActionDialog("Đoạn chat được hiện của " + a.label, acts);
    }

    /** Danh sách đoạn chat để ghim hoặc bỏ ghim. */
    private void showPinChooser(final AppItem a) {
        if (!checkShortcutProfile(a)) return;
        if (Build.VERSION.SDK_INT < 25) {
            say("Máy này chưa hỗ trợ ghim đoạn chat");
            return;
        }
        try {
            final LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) {
                say("Cần chọn Meridian làm màn hình chính mặc định để ghim đoạn chat");
                return;
            }
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
            q.setPackage(a.packageName);
            int flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED;
            if (Build.VERSION.SDK_INT >= 30) flags |= (1 << 4);
            q.setQueryFlags(flags);
            List<ShortcutInfo> infos = la.getShortcuts(q, a.userHandle);
            if (infos == null || infos.isEmpty()) {
                say(a.label + " chưa đưa ra đoạn chat nào. Hãy mở vài đoạn chat trong " + a.label + " rồi thử lại");
                return;
            }
            for (ShortcutInfo s : infos) {
                if (!LauncherShortcutProfile.matches(s, a.packageName, a.userHandle)) {
                    say("Không đọc được lối tắt của đúng hồ sơ");
                    return;
                }
            }
            final List<String> pinnedIds = new ArrayList<>();
            for (ShortcutInfo s : infos) if (s.isPinned() && !pinnedIds.contains(s.getId())) pinnedIds.add(s.getId());
            List<QuickAction> acts = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (final ShortcutInfo s : infos) {
                if (s.isDeclaredInManifest() || !s.isEnabled()) continue;
                final String label = shortcutLabel(s);
                if (label.length() == 0 || !seen.add(s.getId())) continue;
                final boolean pinned = pinnedIds.contains(s.getId());
                acts.add(new QuickAction(label + (pinned ? ", đã ghim" : ""),
                        new Runnable() {
                            public void run() {
                                List<String> ids = new ArrayList<>(pinnedIds);
                                if (pinned) ids.remove(s.getId());
                                else ids.add(s.getId());
                                try {
                                    if (!checkShortcutProfile(a)) return;
                                    la.pinShortcuts(a.packageName, ids, a.userHandle);
                                    say(pinned ? "Đã bỏ ghim " + label : "Đã ghim " + label);
                                } catch (Exception e) {
                                    say("Không ghim được " + label);
                                }
                                shortcutCache.remove(LauncherShortcutProfile.owner(a));
                                home.postDelayed(new Runnable() {
                                    public void run() { showPinChooser(a); }
                                }, 900);
                            }
                        }));
            }
            if (acts.isEmpty()) {
                say(a.label + " chưa đưa ra đoạn chat nào để ghim");
                return;
            }
            showActionDialog("Ghim đoạn chat của " + a.label, acts);
        } catch (Exception e) {
            say("Không đọc được đoạn chat của " + a.label);
        }
    }

    // ----- Thao tác tự tạo: lưu trong cài đặt -----
    // Mỗi ứng dụng: các thao tác cách nhau ký tự 1C; mỗi thao tác: loại 1D tên 1D nội dung.
    // Nội dung của thao tác ghi lại: các bước cách nhau 1E; mỗi bước: mã nút 1F tên nút.

    static final String CA_SEP = "\u001C", CA_FIELD = "\u001D";

    private List<String[]> loadCustomActions(String pkg) {
        List<String[]> out = new ArrayList<>();
        String raw = prefs.getString("cact_" + pkg, "");
        if (raw.length() == 0) return out;
        for (String item : raw.split(CA_SEP)) {
            String[] f = item.split(CA_FIELD, -1);
            if (f.length < 3 || f[1].isEmpty()) continue;
            String id = f.length >= 4 ? f[3] : java.util.UUID.nameUUIDFromBytes(
                    (pkg + CA_FIELD + f[0] + CA_FIELD + f[1] + CA_FIELD + f[2])
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            out.add(new String[]{f[0], f[1], f[2], id});
        }
        return out;
    }

    private void saveCustomActions(String pkg, List<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : list) {
            if (sb.length() > 0) sb.append(CA_SEP);
            sb.append(c[0]).append(CA_FIELD).append(c[1]).append(CA_FIELD).append(c[2])
                    .append(CA_FIELD).append(c[3]);
        }
        prefs.edit().putString("cact_" + pkg, sb.toString()).apply();
        shortcutCache.remove(pkg);
        syncMacrosToMeridian();
    }

    private void addCustomAction(String pkg, String type, String name, String payload) {
        if (!ReaderAccess.allow(this)) return;
        List<String[]> list = loadCustomActions(pkg);
        list.add(new String[]{type, name.replace(CA_SEP, " ").replace(CA_FIELD, " "),
                payload, java.util.UUID.randomUUID().toString()});
        saveCustomActions(pkg, list);
    }

    private static int countSteps(String payload) {
        if (payload == null || payload.length() == 0) return 0;
        return payload.split("\u001E").length;
    }

    /** Thao tác tự tạo hiện đầu menu Thao tác của ứng dụng. */
    private List<QuickAction> customActions(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>();
        if (a == null || a.packageName == null || a.packageName.isEmpty()) return acts;
        for (final String[] c : loadCustomActions(a.packageName)) {
            acts.add(new QuickAction(c[1], new Runnable() {
                public void run() { runCustomAction(a, c); }
            }));
        }
        return acts;
    }

    private void runCustomAction(AppItem a, String[] c) {
        if (!ReaderAccess.allow(this)) return;
        if (isLockedKey("app:" + a.packageName)) {
            say("Hãy bỏ khóa trong Launcher để chạy thao tác này");
            return;
        }
        syncMacrosToMeridian();
        runtime.runMeridianCommand(MeridianLauncherRuntimeHost.SAVED_COMMAND_PREFIX + c[3]);
    }

    /** Mở ứng dụng từ màn hình đầu của nó, để các bước bấm hộ luôn bắt đầu từ cùng một chỗ. */
    private boolean openAppFresh(AppItem a) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(a.packageName, a.className);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            appOpened(a);
            return true;
        } catch (Exception e) {
            say("Không mở được " + a.label);
            return false;
        }
    }

    private void editCustomAction(final AppItem a, final int idx) {
        if (!ReaderAccess.allow(this)) return;
        final List<String[]> list = loadCustomActions(a.packageName);
        if (idx >= list.size()) return;
        final String[] c = list.get(idx);
        List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Chạy thử", new Runnable() {
            public void run() { runCustomAction(a, c); }
        }));
        acts.add(new QuickAction("Đổi tên", new Runnable() {
            public void run() {
                final EditText input = new EditText(LauncherActivity.this);
                input.setSingleLine(true);
                input.setText(c[1]);
                input.setSelectAllOnFocus(true);
                new AlertDialog.Builder(LauncherActivity.this)
                        .setTitle("Đổi tên thao tác")
                        .setView(input)
                        .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                String n = input.getText().toString().trim();
                                if (n.length() == 0) return;
                                c[1] = n.replace(CA_SEP, " ").replace(CA_FIELD, " ");
                                saveCustomActions(a.packageName, list);
                                say("Đã đổi tên thành " + n);
                            }
                        })
                        .setNegativeButton("Huỷ", null)
                        .show();
            }
        }));
        if (idx > 0) {
            acts.add(new QuickAction("Đưa lên trên", new Runnable() {
                public void run() {
                    list.remove(idx);
                    list.add(idx - 1, c);
                    saveCustomActions(a.packageName, list);
                    say("Đã đưa " + c[1] + " lên trên");
                }
            }));
        }
        if ("macro".equals(c[0])) {
            acts.add(new QuickAction("Ghi lại từ đầu", new Runnable() {
                public void run() {
                    list.remove(idx);
                    saveCustomActions(a.packageName, list);
                    explainRecording(a, c[1]);
                }
            }));
        }
        acts.add(new QuickAction("Xoá thao tác này", new Runnable() {
            public void run() {
                list.remove(idx);
                saveCustomActions(a.packageName, list);
                say("Đã xoá " + c[1]);
            }
        }));
        showActionDialog(c[1], acts);
    }

    // ----- Ghi thao tác -----

    /** Tạo thao tác mới: 3 bước, mỗi bước một hộp thoại giải thích rõ. */
    private void startRecordFlow(final AppItem a) {
        if (!ReaderAccess.allow(this)) return;
        new AlertDialog.Builder(this)
                .setTitle("Tạo thao tác mới, bước 1 trên 3")
                .setMessage("Thao tác là một chuỗi nút bạn hay bấm trong " + a.label + ". "
                        + "Bạn bấm cho Meridian xem một lần, Meridian nhớ lại. "
                        + "Lần sau chỉ cần chọn tên thao tác trong menu Thao tác của " + a.label
                        + ", Meridian sẽ mở " + a.label + " và tự bấm lần lượt các nút đó.")
                .setPositiveButton("Tiếp tục", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { askRecordName(a); }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void askRecordName(final AppItem a) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Tên thao tác");
        new AlertDialog.Builder(this)
                .setTitle("Bước 2 trên 3: đặt tên")
                .setMessage("Gõ tên ngắn để bạn nhận ra thao tác này. Tên sẽ hiện ở đầu menu Thao tác của " + a.label + ".")
                .setView(input)
                .setPositiveButton("Tiếp tục", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String n = input.getText().toString().trim();
                        if (n.length() == 0) n = "Thao tác " + (loadCustomActions(a.packageName).size() + 1);
                        explainRecording(a, n);
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void explainRecording(final AppItem a, final String name) {
        new AlertDialog.Builder(this)
                .setTitle("Bước 3 trên 3: bấm cho Meridian xem")
                .setMessage("Khi chọn Bắt đầu, " + a.label + " mở ra từ màn hình đầu tiên. "
                        + "Chờ nghe \"Bắt đầu ghi\". Sau đó bạn vuốt và chạm đúp lần lượt các nút như bình thường. "
                        + "Mỗi lần chạm đúp một nút, Meridian đọc số bước và tên nút vừa nhớ, ví dụ \"Bước 1, Tìm kiếm\". "
                        + "Vuốt để tìm nút thì không bị nhớ. "
                        + "Bấm xong nút cuối cùng, nhấn Home. Meridian sẽ đọc lại các bước để bạn kiểm tra trước khi lưu.")
                .setPositiveButton("Bắt đầu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { beginRecording(a, name); }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    // ----- Kiểm tra trước khi lưu -----

    private AppItem appByPackage(String pkg) {
        for (AppItem x : allApps) if (pkg != null && pkg.equals(x.packageName)
                && LauncherShortcutProfile.personal(x.userHandle)) return x;
        return null;
    }

    /** Dịch vụ phím nổi ghi xong thì để lại kết quả; về màn hình chính thì hỏi lưu. */
    private boolean reviewPendingRecording() {
        if (!ReaderAccess.enabled(this)) return false;
        String raw = prefs.getString("rec_pending", "");
        if (raw.length() == 0) return false;
        prefs.edit().remove("rec_pending").apply();
        String[] f = raw.split(CA_FIELD, -1);
        if (f.length < 3) return false;
        List<String> steps = new ArrayList<>();
        if (f[2].length() > 0) steps.addAll(java.util.Arrays.asList(f[2].split("\u001E")));
        showRecordReview(f[0], f[1], steps);
        return true;
    }

    private static String stepLabel(String step) {
        String[] f = step.split("\u001F", -1);
        String l = f.length > 1 ? f[1].trim() : "";
        return l.length() > 0 ? l : "nút không có tên";
    }

    private void showRecordReview(final String pkg, final String name, final List<String> steps) {
        final AppItem a = appByPackage(pkg);
        List<QuickAction> acts = new ArrayList<>();
        if (steps.isEmpty()) {
            acts.add(new QuickAction("Chưa nhớ được nút nào. Ghi lại từ đầu", new Runnable() {
                public void run() { if (a != null) explainRecording(a, name); }
            }));
            acts.add(new QuickAction("Huỷ", new Runnable() {
                public void run() { say("Đã huỷ"); }
            }));
            showActionDialog("Thao tác " + name, acts);
            return;
        }
        acts.add(new QuickAction("Lưu thao tác " + name + ", " + steps.size() + " bước", new Runnable() {
            public void run() {
                StringBuilder sb = new StringBuilder();
                for (String st : steps) {
                    if (sb.length() > 0) sb.append('\u001E');
                    sb.append(st);
                }
                addCustomAction(pkg, "macro", name, sb.toString());
                say("Đã lưu. Thao tác " + name + " nằm đầu menu Thao tác của " + (a != null ? a.label : "ứng dụng"));
            }
        }));
        for (int i = 0; i < steps.size(); i++) {
            final int idx = i;
            acts.add(new QuickAction("Xóa bước " + (i + 1) + ": " + stepLabel(steps.get(i)),
                    new Runnable() {
                        public void run() {
                            String gone = stepLabel(steps.remove(idx));
                            say("Đã bỏ bước " + gone);
                            home.postDelayed(new Runnable() {
                                public void run() { showRecordReview(pkg, name, steps); }
                            }, 900);
                        }
                    }));
        }
        acts.add(new QuickAction("Ghi lại từ đầu", new Runnable() {
            public void run() { if (a != null) explainRecording(a, name); }
        }));
        acts.add(new QuickAction("Huỷ, không lưu", new Runnable() {
            public void run() { say("Đã huỷ, không lưu"); }
        }));
        showActionDialog("Kiểm tra thao tác " + name + ": " + steps.size() + " bước", acts);
    }

    private void beginRecording(AppItem a, String name) {
        if (!ReaderAccess.allow(this)) return;
        runtime.recordLauncherAction(a.packageName, name, new ResultReceiver(runtimeHandler) {
            @Override protected void onReceiveResult(int result, Bundle data) {
                if (destroyed) return;
                if (result == 1 && resumed) openAppFresh(a);
                else say("Chưa thể ghi thao tác. Hãy kiểm tra trình đọc màn hình Meridian đang hoạt động.");
            }
        });
    }

    private boolean checkShortcutProfile(AppItem a) {
        if (LauncherShortcutProfile.available(this, a)) return true;
        say("Hồ sơ của lối tắt không khả dụng");
        return false;
    }

    /**
     * Mở một đoạn chat:
     *  - Có tin chưa đọc: mở qua thông báo, giống chạm vào thông báo. Messenger mở được cách này.
     *  - Messenger không có thông báo: Messenger không cho mở thẳng đoạn chat từ ngoài,
     *    nên mở Messenger và báo cho người dùng biết.
     *  - Còn lại: mở lối tắt như trước.
     */
    private void openConversation(LauncherApps la, ShortcutEntry e, AppItem a) {
        if (!checkShortcutProfile(a)
                || !LauncherShortcutProfile.matches(e.info, a.packageName, a.userHandle)) return;
        if (e.notifIntent != null) {
            if (!ReaderAccess.allow(this)) return;
            try {
                sendPending(e.notifIntent, null);
                if (Build.VERSION.SDK_INT < 31 || e.notifIntent.isActivity()) appOpened(a);
                return;
            } catch (Exception ignored) {
                // Thông báo đã bị xoá: thử lối tắt
            }
        }
        if ("com.facebook.orca".equals(a.packageName) && !e.fixed && Build.VERSION.SDK_INT >= 30
                && e.info.isCached() && !e.info.isDynamic() && !e.info.isPinned()) {
            launchApp(a);
            say("Messenger không cho mở thẳng đoạn chat " + e.label + " từ màn hình chính. Đã mở Messenger");
            return;
        }
        launchShortcut(la, e.info, a);
    }

    // =====================================================================
    //  QUYỀN CHƯA CẤP CỦA ỨNG DỤNG
    //  Liệt kê các quyền ứng dụng có xin nhưng chưa được cấp, gộp theo nhóm dễ hiểu.
    //  Chạm đúp: mở đúng trang cài đặt để cấp quyền.
    // =====================================================================

    private static final String[][] PERM_GROUPS = {
            {"Máy ảnh", "android.permission.CAMERA"},
            {"Micrô", "android.permission.RECORD_AUDIO"},
            {"Vị trí", "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"},
            {"Vị trí khi chạy nền", "android.permission.ACCESS_BACKGROUND_LOCATION"},
            {"Danh bạ", "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS"},
            {"Lịch", "android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR"},
            {"Điện thoại", "android.permission.CALL_PHONE", "android.permission.READ_PHONE_STATE",
                    "android.permission.READ_PHONE_NUMBERS", "android.permission.ANSWER_PHONE_CALLS"},
            {"Nhật ký cuộc gọi", "android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG"},
            {"Tin nhắn SMS", "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS",
                    "android.permission.READ_SMS", "android.permission.RECEIVE_MMS"},
            {"Ảnh và video", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO"},
            {"Nhạc và âm thanh", "android.permission.READ_MEDIA_AUDIO"},
            {"Bộ nhớ, tệp và phương tiện", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"},
            {"Thông báo", "android.permission.POST_NOTIFICATIONS"},
            {"Thiết bị ở gần", "android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN",
                    "android.permission.BLUETOOTH_ADVERTISE", "android.permission.NEARBY_WIFI_DEVICES"},
            {"Hoạt động thể chất", "android.permission.ACTIVITY_RECOGNITION"},
            {"Cảm biến cơ thể", "android.permission.BODY_SENSORS"},
    };

    private List<QuickAction> missingPermissionActions(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>();
        final String pkg = a.packageName;
        PackageManager pm = getPackageManager();
        android.content.pm.PackageInfo pi;
        try {
            pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        } catch (Exception e) {
            return acts;
        }
        Map<String, Boolean> req = new HashMap<>(); // quyền đã xin -> đã cấp chưa
        if (pi.requestedPermissions != null) {
            for (int i = 0; i < pi.requestedPermissions.length; i++) {
                boolean granted = pi.requestedPermissionsFlags != null && i < pi.requestedPermissionsFlags.length
                        && (pi.requestedPermissionsFlags[i] & android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                req.put(pi.requestedPermissions[i], granted);
            }
        }
        int target = pi.applicationInfo != null ? pi.applicationInfo.targetSdkVersion : 0;
        final Runnable openApp = new Runnable() {
            public void run() {
                openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)),
                        "Chọn Quyền để cấp");
            }
        };

        // ----- Quyền thường (hỏi khi dùng) -----
        for (String[] g : PERM_GROUPS) {
            String name = g[0];
            // Android 13 trở lên: bộ nhớ chia thành Ảnh và video, Nhạc; bỏ quyền bộ nhớ cũ
            if (name.startsWith("Bộ nhớ") && Build.VERSION.SDK_INT >= 33 && target >= 33) continue;
            if (name.equals("Thông báo") && Build.VERSION.SDK_INT < 33) continue;
            boolean asked = false, anyGranted = false, allGranted = true;
            for (int k = 1; k < g.length; k++) {
                if (g[k].equals("android.permission.WRITE_EXTERNAL_STORAGE") && Build.VERSION.SDK_INT >= 30) continue;
                Boolean st = req.get(g[k]);
                if (st == null) continue;
                asked = true;
                if (st) anyGranted = true;
                else allGranted = false;
            }
            if (!asked || allGranted) continue;
            String label;
            if (name.equals("Vị trí") && anyGranted) label = "Vị trí chính xác";
            else if (anyGranted) continue; // nhóm đã được cấp phần chính
            else label = name;
            if (name.equals("Thông báo")) {
                acts.add(new QuickAction("Cấp quyền: Thông báo", new Runnable() {
                    public void run() {
                        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
                        openSettings(i, "Bật Cho phép thông báo");
                    }
                }));
            } else {
                final String l = label;
                acts.add(new QuickAction("Cấp quyền: " + l, new Runnable() {
                    public void run() {
                        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)),
                                "Chọn Quyền, rồi chọn " + l);
                    }
                }));
            }
        }

        // ----- Quyền đặc biệt -----
        int uid = pi.applicationInfo != null ? pi.applicationInfo.uid : -1;
        if (req.containsKey("android.permission.SYSTEM_ALERT_WINDOW") && !opAllowed("android:system_alert_window", uid, pkg)) {
            acts.add(new QuickAction("Cấp quyền: Hiện trên ứng dụng khác", new Runnable() {
                public void run() {
                    openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + pkg)),
                            "Bật Cho phép hiện trên ứng dụng khác");
                }
            }));
        }
        if (Build.VERSION.SDK_INT >= 30 && req.containsKey("android.permission.MANAGE_EXTERNAL_STORAGE")
                && !opAllowed("android:manage_external_storage", uid, pkg)) {
            acts.add(new QuickAction("Cấp quyền: Truy cập mọi tệp", new Runnable() {
                public void run() {
                    openSettings(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + pkg)),
                            "Bật Cho phép truy cập để quản lý mọi tệp");
                }
            }));
        }
        if (Build.VERSION.SDK_INT >= 26 && req.containsKey("android.permission.REQUEST_INSTALL_PACKAGES")
                && !opAllowed("android:request_install_packages", uid, pkg)) {
            acts.add(new QuickAction("Cấp quyền: Cài ứng dụng không rõ nguồn", new Runnable() {
                public void run() {
                    openSettings(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + pkg)),
                            "Bật Cho phép từ nguồn này");
                }
            }));
        }
        if (Build.VERSION.SDK_INT >= 31 && req.containsKey("android.permission.SCHEDULE_EXACT_ALARM")
                && !opAllowed("android:schedule_exact_alarm", uid, pkg)) {
            acts.add(new QuickAction("Cấp quyền: Báo thức và lời nhắc", new Runnable() {
                public void run() {
                    openSettings(new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM", Uri.parse("package:" + pkg)),
                            "Bật Cho phép đặt báo thức và lời nhắc");
                }
            }));
        }
        if (req.containsKey("android.permission.PACKAGE_USAGE_STATS") && !opAllowed("android:get_usage_stats", uid, pkg)) {
            acts.add(new QuickAction("Cấp quyền: Truy cập dữ liệu sử dụng", new Runnable() {
                public void run() {
                    openSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), "Tìm " + a.label + " trong danh sách rồi bật");
                }
            }));
        }
        if (req.containsKey("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS")) {
            try {
                android.os.PowerManager pw = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pw != null && !pw.isIgnoringBatteryOptimizations(pkg)) {
                    acts.add(new QuickAction("Bỏ giới hạn pin chạy nền", new Runnable() {
                        public void run() { openApp.run(); }
                    }));
                }
            } catch (Exception ignored) {
            }
        }
        return acts;
    }

    /** Kiểm tra quyền đặc biệt (AppOps). Không kiểm tra được thì coi như đã cấp, để không báo sai. */
    private boolean opAllowed(String op, int uid, String pkg) {
        if (uid < 0 || Build.VERSION.SDK_INT < 23) return true;
        try {
            android.app.AppOpsManager ao = (android.app.AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29 ? ao.unsafeCheckOpNoThrow(op, uid, pkg) : ao.checkOpNoThrow(op, uid, pkg);
            return mode == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return true;
        }
    }

    private void openSettings(Intent i, String hint) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            say(hint);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) {
            }
        }
    }

    // =====================================================================
    //  LỐI TẮT GHIM RA MÀN HÌNH CHÍNH VÀ ỨNG DỤNG MỚI CÀI
    //  - Ứng dụng xin đặt lối tắt ra màn hình chính (Chrome "Thêm vào màn hình chính", Zalo
    //    "Tạo lối tắt"...): PinShortcutActivity nhận, rồi launcher đặt lên trang còn chỗ.
    //  - Ứng dụng mới cài từ CH Play: tự thêm ra màn hình chính (bật hoặc tắt trong Cài đặt).
    // =====================================================================

    static final String SHORTCUT_PREFIX = "#s:";
    static final String KEY_PIN_PENDING = "pin_pending";

    private List<String> allPlacedKeys() {
        List<String> keys = new ArrayList<>();
        if (screens != null) for (List<String> p : screens.pages) keys.addAll(p);
        if (docks != null) for (List<String> p : docks.pages) keys.addAll(p);
        if (folders != null) for (Folder f : folders.values()) keys.addAll(f.items);
        return keys;
    }

    private boolean isKeyPendingPlacement(String key) {
        if (key == null || key.isEmpty()) return false;
        String raw = prefs.getString(KEY_PIN_PENDING, "");
        if (raw.isEmpty()) return false;
        for (String line : raw.split("\n")) {
            if (key.equals(line.trim())) return true;
        }
        return false;
    }

    private void unpinHomeShortcutIfUnused(String key) {
        if (!LauncherPinnedShortcutHelper.shouldUnpinHomeShortcut(
                key, homeLayoutLoaded, isKeyPlacedAnywhere(key), isKeyPendingPlacement(key))) return;
        String[] parsed = LauncherPinnedShortcutHelper.parseHomeShortcutKey(key);
        String pkg = LauncherShortcutProfile.packageOf(parsed[0]);
        String shortcutId = parsed[1];
        shortcutCache.remove(parsed[0]);
        appsByKey.remove(key);
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) return;
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
            q.setPackage(pkg);
            q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            android.os.UserHandle user = LauncherShortcutProfile.resolve(this, parsed[0]);
            if (user == null) return;
            List<ShortcutInfo> infos = la.getShortcuts(q, user);
            if (infos == null) return;
            List<String> pinnedIds = new ArrayList<>();
            for (ShortcutInfo s : infos) {
                if (!LauncherShortcutProfile.matches(s, pkg, user)) return;
                if (s.isPinned() && s.getId() != null && !pinnedIds.contains(s.getId())) {
                    pinnedIds.add(s.getId());
                }
            }
            List<String> remaining = LauncherPinnedShortcutHelper.computeRemainingPinnedIds(
                    pinnedIds, shortcutId);
            if (remaining != null) {
                la.pinShortcuts(pkg, remaining, user);
            }
            prefs.edit()
                    .remove("pin_label_" + key)
                    .remove(KEY_NAME_PREFIX + key)
                    .apply();
        } catch (Exception ignored) {}
    }

    /** Mục lối tắt trên màn hình được xem như một ứng dụng, để dùng chung cách vẽ và thao tác. */
    private void addPinnedShortcutItems() {
        Set<String> keys = new HashSet<>(allPlacedKeys());
        List<String> orphanedPrefShortcutKeys = new ArrayList<>();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            String pk = e.getKey();
            if (pk != null && pk.startsWith("pin_label_" + SHORTCUT_PREFIX)) {
                String k = pk.substring("pin_label_".length());
                if (!homeLayoutLoaded || keys.contains(k) || isKeyPendingPlacement(k)) {
                    keys.add(k);
                } else {
                    orphanedPrefShortcutKeys.add(k);
                }
            }
        }
        for (String orphanKey : orphanedPrefShortcutKeys) {
            unpinHomeShortcutIfUnused(orphanKey);
        }
        for (String k : keys) {
            if (k == null || !k.startsWith(SHORTCUT_PREFIX)) continue;
            String rest = k.substring(SHORTCUT_PREFIX.length());
            int slash = rest.indexOf('/');
            if (slash <= 0) continue;
            AppItem a = new AppItem();
            String owner = rest.substring(0, slash);
            a.packageName = LauncherShortcutProfile.packageOf(owner);
            a.userHandle = LauncherShortcutProfile.resolve(this, owner);
            if (a.userHandle == null) {
                appsByKey.remove(k);
                continue;
            }
            if (!LauncherShortcutProfile.personal(a.userHandle)) {
                a.userSerial = Long.parseLong(owner.substring(owner.indexOf("#u") + 2));
            }
            a.shortcutId = rest.substring(slash + 1);
            a.key = k;
            a.origLabel = prefs.getString("pin_label_" + k, "Lối tắt");
            String custom = prefs.getString(KEY_NAME_PREFIX + k, null);
            a.label = (custom != null && custom.length() > 0) ? custom : a.origLabel;
            appsByKey.put(k, a);
        }
    }

    /** Đặt các mục đang chờ (lối tắt mới ghim, ứng dụng mới cài) lên trang màn hình còn chỗ. */
    private void placePendingItems() {
        String raw = prefs.getString(KEY_PIN_PENDING, "");
        if (raw.length() == 0) return;
        prefs.edit().remove(KEY_PIN_PENDING).apply();
        List<String> said = new ArrayList<>();
        for (String k : raw.split("\n")) {
            k = k.trim();
            if (k.length() == 0) continue;
            // Automatic app placement now uses its own policy. Only user-pinned shortcuts belong here.
            if (!k.startsWith(SHORTCUT_PREFIX) || isKeyPlacedAnywhere(k)) continue;
            int target = -1;
            for (int i = 0; i < screens.pages.size(); i++) {
                if (filled(screens.pages.get(i)) < screens.max) { target = i; break; }
            }
            if (target < 0) {
                screens.pages.add(new ArrayList<String>());
                screens.names.add("");
                target = screens.pages.size() - 1;
            }
            placeInScreen(screens.pages.get(target), k);
            String label = k.startsWith(SHORTCUT_PREFIX) ? prefs.getString("pin_label_" + k, "Lối tắt") : null;
            if (label == null) {
                AppItem it = appsByKey.get(k);
                label = it != null ? it.label : "Ứng dụng mới";
            }
            said.add(label + " vào " + screens.title(target));
        }
        if (said.isEmpty()) return;
        screens.save();
        loadApps();
        renderScreen();
        renderDock();
        say("Đã thêm " + android.text.TextUtils.join(", ", said));
    }

    static void addPending(Context c, String key) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String raw = p.getString(KEY_PIN_PENDING, "");
        p.edit().putString(KEY_PIN_PENDING, raw.length() == 0 ? key : raw + "\n" + key).apply();
    }

    /** Mở lối tắt đã ghim. */
    private void launchPinnedShortcut(AppItem a) {
        try {
            LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (!checkShortcutProfile(a)) return;
            la.startShortcut(a.packageName, a.shortcutId, null, allowStartOptions(), a.userHandle);
            appOpened(a);
        } catch (Exception e) {
            say("Lối tắt " + a.label + " không còn dùng được. Bạn có thể bỏ nó khỏi màn hình");
        }
    }

    // ----- Sắp xếp lối tắt hội thoại -----

    static class ShortcutEntry {
        ShortcutInfo info;
        String label;
        String spoken;
        int unread;        // số tin chưa đọc (từ thông báo đang có)
        long unreadTime;   // thời điểm tin chưa đọc mới nhất
        long changed;      // lần cuối ứng dụng cập nhật lối tắt (thường là lúc có tin mới)
        boolean fixed;     // lối tắt cố định như "Chat mới"
        boolean pinned;    // người dùng đã ghim trong Meridian
        boolean isGroup;   // thông báo cho biết đây là nhóm chat
        android.app.PendingIntent notifIntent; // mở đoạn chat qua thông báo (như chạm vào thông báo)
    }

    static class UnreadNotifChat {
        String title;
        boolean isGroup;
        int unread;
        long postTime;
        android.app.PendingIntent intent;
    }

    /** Lọc danh sách thông báo tin nhắn đang có của một ứng dụng (bỏ ongoing, non-clearable và summary dư). */
    private List<android.service.notification.StatusBarNotification> activePackageChatNotifications(AppItem item) {
        if (!ReaderAccess.enabled(this)) return Collections.emptyList();
        String pkg = item.packageName;
        List<android.service.notification.StatusBarNotification> raw = new ArrayList<>();
        if (pkg == null || pkg.isEmpty()) return raw;
        boolean hasChild = false;
        for (android.service.notification.StatusBarNotification sbn : MeridianNotificationService.active) {
            if (!LauncherShortcutProfile.matches(sbn, pkg, item.userHandle) || sbn.isOngoing() || !sbn.isClearable()) continue;
            android.app.Notification n = sbn.getNotification();
            if (n == null) continue;
            raw.add(sbn);
            if ((n.flags & android.app.Notification.FLAG_GROUP_SUMMARY) == 0) {
                hasChild = true;
            }
        }
        if (!hasChild) return new ArrayList<>();
        List<android.service.notification.StatusBarNotification> out = new ArrayList<>(raw.size());
        for (android.service.notification.StatusBarNotification sbn : raw) {
            if ((sbn.getNotification().flags & android.app.Notification.FLAG_GROUP_SUMMARY) == 0) {
                out.add(sbn);
            }
        }
        return out;
    }

    /** Lấy tên đoạn chat hoặc tên nhóm sạch từ thông báo (ưu tiên EXTRA_CONVERSATION_TITLE). */
    private static String notificationChatTitle(android.app.Notification n) {
        if (n == null || n.extras == null) return "";
        String t = trimmedText(n.extras.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE));
        if (t.isEmpty()) t = trimmedText(n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
        if (t.isEmpty()) t = trimmedText(n.extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT));
        // Bỏ hậu tố số tin nhắn trong ngoặc cuối tiêu đề, ví dụ "Nhóm ABC (3 tin nhắn mới)" -> "Nhóm ABC"
        t = t.replaceFirst("\\s*\\(\\d+[^)]*\\)$", "").trim();
        return t;
    }

    /** Nhận diện thông báo từ nhóm chat (Android 9+ EXTRA_IS_GROUP_CONVERSATION hoặc có tiêu đề hội thoại riêng). */
    private static boolean isGroupChatNotification(android.app.Notification n, String resolvedTitle) {
        if (n == null || n.extras == null) return false;
        if (Build.VERSION.SDK_INT >= 28 && n.extras.getBoolean(android.app.Notification.EXTRA_IS_GROUP_CONVERSATION, false)) {
            return true;
        }
        String conv = trimmedText(n.extras.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE));
        if (!conv.isEmpty()) {
            String title = trimmedText(n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
            if (title.isEmpty() || !conv.equalsIgnoreCase(title)) return true;
        }
        return false;
    }

    /** Định dạng câu đọc cho đoạn chat chưa đọc: "[Nhóm ]<Tên>, <X> tin chưa đọc[, đã ghim]". */
    private static String formatUnreadChatSpoken(String label, boolean isGroup, int unread, boolean pinnedAndNotFixed) {
        String display = label;
        if (isGroup) {
            String lower = label.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("nhóm ") && !lower.startsWith("nhom ") && !lower.startsWith("group ")) {
                display = "Nhóm " + label;
            }
        }
        String spoken = unread > 0 ? display + ", " + unread + " tin chưa đọc" : display;
        if (pinnedAndNotFixed) spoken += ", đã ghim";
        return spoken;
    }

    /** Lối tắt có mở được từ ngoài không: 2 = chắc chắn, 1 = chỉ lưu tạm. */
    private static int openScore(ShortcutInfo s) {
        if (s.isDynamic() || s.isPinned() || s.isDeclaredInManifest()) return 2;
        return 1;
    }

    private static String shortcutLabel(ShortcutInfo s) {
        CharSequence l = s.getShortLabel();
        if (l == null || l.length() == 0) l = s.getLongLabel();
        return trimmedText(l);
    }

    private static String trimmedText(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }

    /**
     * Thứ tự lối tắt:
     *  1. Cuộc trò chuyện CHƯA ĐỌC (đang có thông báo), tin mới nhất trước, đọc kèm số tin.
     *  2. Các cuộc trò chuyện khác, cập nhật gần nhất trước.
     *  3. Lối tắt cố định của ứng dụng ("Chat mới"...).
     * Cuộc trò chuyện trùng tên (Zalo hay đăng 2 bản) chỉ giữ 1.
     */
    private List<ShortcutEntry> orderShortcuts(AppItem item, List<ShortcutInfo> infos) {
        // Thông báo đang có của ứng dụng này (đã lọc bỏ ongoing và group summary thừa)
        List<android.service.notification.StatusBarNotification> notifs = activePackageChatNotifications(item);

        Map<String, ShortcutEntry> byId = new java.util.LinkedHashMap<>();
        int fallbackIdx = 0;
        for (ShortcutInfo s : infos) {
            if (!s.isEnabled()) continue;
            String label = shortcutLabel(s);
            if (label.length() == 0) continue;
            ShortcutEntry e = new ShortcutEntry();
            e.info = s;
            e.label = label;
            e.fixed = s.isDeclaredInManifest();
            e.changed = s.getLastChangedTimestamp();
            e.pinned = s.isPinned();
            // Tìm thông báo chưa đọc của đúng cuộc trò chuyện này
            for (android.service.notification.StatusBarNotification sbn : notifs) {
                android.app.Notification n = sbn.getNotification();
                boolean match = false;
                if (Build.VERSION.SDK_INT >= 29 && n.getShortcutId() != null) {
                    match = n.getShortcutId().equals(s.getId());
                }
                String cleanedTitle = notificationChatTitle(n);
                if (!match && !cleanedTitle.isEmpty()) {
                    String nt = normalize(cleanedTitle), nl = normalize(label);
                    match = nt.length() > 0 && nl.length() > 0
                            && (nt.equals(nl) || nt.startsWith(nl + " (") || nt.startsWith(nl + ":"));
                }
                if (!match) continue;
                int c = MeridianNotificationService.unreadCount(sbn);
                e.unread += c;
                if (isGroupChatNotification(n, cleanedTitle)) e.isGroup = true;
                if (n.contentIntent != null && sbn.getPostTime() >= e.unreadTime) e.notifIntent = n.contentIntent;
                e.unreadTime = Math.max(e.unreadTime, sbn.getPostTime());
            }
            // Không lọc trùng theo tên: chỉ gộp nếu trùng đúng Shortcut ID
            String sid = s.getId();
            String k = (sid != null && !sid.isEmpty()) ? sid : ("#idx:" + (fallbackIdx++));
            ShortcutEntry old = byId.get(k);
            if (old == null || openScore(s) >= openScore(old.info)) {
                if (old != null) {
                    e.pinned = e.pinned || old.pinned;
                    e.isGroup = e.isGroup || old.isGroup;
                    e.unread = Math.max(e.unread, old.unread);
                    e.unreadTime = Math.max(e.unreadTime, old.unreadTime);
                    if (e.notifIntent == null) e.notifIntent = old.notifIntent;
                }
                byId.put(k, e);
            }
        }

        List<ShortcutEntry> list = new ArrayList<>(byId.values());
        Collections.sort(list, new Comparator<ShortcutEntry>() {
            public int compare(ShortcutEntry x, ShortcutEntry y) {
                if (x.fixed != y.fixed) return x.fixed ? 1 : -1;
                if (x.pinned != y.pinned) return x.pinned ? -1 : 1;
                boolean xu = x.unread > 0, yu = y.unread > 0;
                if (xu != yu) return xu ? -1 : 1;
                if (xu) return Long.compare(y.unreadTime, x.unreadTime);
                if (x.changed != y.changed) return Long.compare(y.changed, x.changed);
                return x.info.getRank() - y.info.getRank();
            }
        });
        for (ShortcutEntry e : list) {
            e.spoken = formatUnreadChatSpoken(e.label, e.isGroup, e.unread, e.pinned && !e.fixed);
        }
        return list;
    }

    // =====================================================================
    //  HỘP THOẠI
    // =====================================================================

    /** Tuỳ chọn cho phép mở màn hình (Android 14 trở lên), dùng khi mở lối tắt hoặc thông báo. */
    private Bundle allowStartOptions() {
        if (Build.VERSION.SDK_INT < 34) return null;
        try {
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            java.lang.reflect.Method m = o.getClass().getMethod("setPendingIntentBackgroundActivityStartMode", int.class);
            m.invoke(o, 1);
            return o.toBundle();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Mở một lối tắt (đoạn chat...). Thử lần lượt:
     *  1. Mở lối tắt trực tiếp.
     *  2. Mở thông báo của đúng đoạn chat đó (nếu đang có).
     *  3. Mở ứng dụng.
     * Lỗi được ghi lại để người dùng sao chép trong Cài đặt.
     */
    private void launchShortcut(LauncherApps la, ShortcutInfo s, AppItem item) {
        String label = String.valueOf(s.getShortLabel());
        Exception first = null;
        try {
            la.startShortcut(s.getPackage(), s.getId(), null, allowStartOptions(),
                    item.userHandle);
            appOpened(item);
            return;
        } catch (Exception e) {
            first = e;
        }
        // Thử lại không kèm tuỳ chọn
        try {
            la.startShortcut(s.getPackage(), s.getId(), null, null, item.userHandle);
            appOpened(item);
            return;
        } catch (Exception ignored) {
        }
        // Dự phòng: thông báo đang có của đúng đoạn chat này
        if (Build.VERSION.SDK_INT >= 29) {
            for (android.service.notification.StatusBarNotification sbn : activePackageChatNotifications(item)) {
                android.app.Notification n = sbn.getNotification();
                if (sbn.getPackageName().equals(s.getPackage()) && s.getId().equals(n.getShortcutId())
                        && n.contentIntent != null) {
                    try {
                        sendPending(n.contentIntent, null);
                        if (Build.VERSION.SDK_INT < 31 || n.contentIntent.isActivity()) appOpened(item);
                        return;
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        // Ghi lỗi để gửi cho người phát triển
        try {
            getSharedPreferences(MeridianInit.PREFS, MODE_PRIVATE).edit()
                    .putString(MeridianInit.KEY_CRASH, "Không mở được lối tắt \"" + label + "\" của "
                            + s.getPackage() + " (mã " + s.getId() + ", động: " + s.isDynamic()
                            + ", cố định: " + s.isDeclaredInManifest() + ", ghim: " + s.isPinned() + ")\n"
                            + MeridianInit.describe(this, first))
                    .putBoolean(MeridianInit.KEY_CRASH + "_notified", true)
                    .apply();
        } catch (Exception ignored) {
        }
        if (!LauncherShortcutProfile.personal(item.userHandle)) {
            say("Không mở được " + label + " trong hồ sơ này");
            return;
        }
        Intent li = getPackageManager().getLaunchIntentForPackage(s.getPackage());
        if (li != null) {
            startActivity(li);
            appOpened(item);
            say("Không mở thẳng được " + label + ", đã mở ứng dụng. Lỗi đã được lưu trong Cài đặt.");
        } else {
            say("Không mở được " + label);
        }
    }

    private void showActionDialog(String title, final List<QuickAction> acts) {
        if (settingsNavigation.current() != null) {
            showSettingsMenu(title, () -> acts);
            return;
        }
        String[] labels = new String[acts.size()];
        for (int i = 0; i < acts.size(); i++) labels[i] = acts.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        acts.get(which).run.run();
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private List<String> actionLabels(List<QuickAction> actions) {
        List<String> labels = new ArrayList<>();
        for (QuickAction action : actions) labels.add(action.label);
        return labels;
    }

    private void showSettingsMenu(String title, Supplier<List<QuickAction>> provider) {
        SettingsMenu menu = new SettingsMenu(title, provider);
        LauncherSettingsNavigation.Page<SettingsMenu> page = settingsNavigation.open(menu);
        menu.dialog.setOnDismissListener(dialog -> {
            if (!settingsNavigation.close(page)) return;
            LauncherSettingsNavigation.Page<SettingsMenu> parent = settingsNavigation.current();
            if (parent != null) {
                parent.value.restoreFocus = true;
                parent.value.dialog.getListView().post(() -> refreshSettingsMenu(parent));
            }
        });
        try {
            menu.dialog.show();
            ListView rows = menu.dialog.getListView();
            rows.setOnItemClickListener((list, view, position, id) -> {
                if (settingsNavigation.current() != page || position >= menu.actions.size()) return;
                page.select(position);
                QuickAction action = menu.actions.get(position);
                menu.restoreFocus = true;
                if (action.behavior == LauncherSettingsNavigation.Selection.EXIT) {
                    closeSettingsMenus();
                    action.run.run();
                    return;
                }
                action.run.run();
                if (settingsNavigation.current() != page) return;
                if (action.behavior == LauncherSettingsNavigation.Selection.RETURN) {
                    menu.dialog.dismiss();
                } else {
                    rows.post(() -> refreshSettingsMenu(page));
                }
            });
            rows.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
                if (hasFocus) rows.post(() -> refreshSettingsMenu(page));
            });
        } catch (RuntimeException e) {
            settingsNavigation.close(page);
            menu.dialog.dismiss();
            throw e;
        }
    }

    private void refreshSettingsMenu(LauncherSettingsNavigation.Page<SettingsMenu> page) {
        SettingsMenu menu = page.value;
        if (destroyed || settingsNavigation.current() != page || !menu.dialog.isShowing()) return;
        ListView rows = menu.dialog.getListView();
        if (!rows.hasWindowFocus()) return;
        menu.actions = menu.provider.get();
        List<String> labels = actionLabels(menu.actions);
        boolean changed = !menu.labels.equals(labels);
        if (changed) {
            menu.labels = labels;
            menu.adapter.setNotifyOnChange(false);
            menu.adapter.clear();
            menu.adapter.addAll(labels);
            menu.adapter.notifyDataSetChanged();
        }
        int position = page.selection(menu.actions.size());
        if (position < 0 || (!menu.restoreFocus && !changed)) return;
        menu.restoreFocus = false;
        rows.setSelection(position);
        rows.post(() -> {
            if (settingsNavigation.current() != page || !rows.hasWindowFocus()) return;
            View row = rows.getChildAt(position - rows.getFirstVisiblePosition());
            if (row != null && !row.isAccessibilityFocused()) {
                row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            }
        });
    }

    private void closeSettingsMenus() {
        for (LauncherSettingsNavigation.Page<SettingsMenu> page : settingsNavigation.clear()) {
            page.value.dialog.dismiss();
        }
    }

    // ----- Thêm trang (dùng trong Thao tác nhanh và Cài đặt) -----

    private void addScreenPage() {
        screens.pages.add(new ArrayList<String>());
        screens.names.add("");
        screens.current = screens.pages.size() - 1;
        screens.save();
        renderScreen();
        say("Đã thêm " + screens.title() + ", đang ở trang mới. Có " + screens.pages.size()
                + " trang. Hãy thêm ứng dụng hoặc mã QR từ menu Thao tác");
        focusFirstOnHome();
    }

    private void addDockPage() {
        docks.pages.add(new ArrayList<String>());
        docks.names.add("");
        docks.current = docks.pages.size() - 1;
        docks.save();
        renderDock();
        say("Đã thêm " + docks.title() + " cho thanh dưới. Hãy thêm ứng dụng từ danh sách");
        focusLater(firstDockButton());
    }

    // ----- Xoá trang (dùng trong Thao tác nhanh và Cài đặt) -----

    private void confirmDeleteScreenPage() {
        if (screens.pages.size() <= 1) {
            say("Chỉ còn một trang màn hình, không xoá được");
            return;
        }
        final int n = filled(screens.page());
        if (n == 0 && !qrOnPage(screens.current)) {
            deleteScreenPage();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Xoá " + screens.title() + "?")
                .setMessage("Trang có " + n + " mục" + (qrOnPage(screens.current)
                        ? " và " + qrsOnPage(screens.current).size() + " mã QR" : "")
                        + ". Các mục chỉ bị bỏ khỏi màn hình chính, ứng dụng không bị gỡ.")
                .setPositiveButton("Xoá trang", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { deleteScreenPage(); }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void deleteScreenPage() {
        if (screens.pages.size() <= 1) return;
        int del = screens.current;
        String removed = screens.title();
        screens.pages.remove(del);
        if (del < screens.names.size()) screens.names.remove(del);
        // Mã QR đi theo trang
        qrOnDeletePage(del);
        lastFocus = null;
        screens.page();
        screens.save();
        addPinnedShortcutItems();
        renderScreen();
        say("Đã xoá " + removed + ". Còn " + screens.pages.size() + " trang màn hình. Đang ở " + screens.title());
        focusFirstOnHome();
    }

    private void confirmDeleteDockPage() {
        if (docks.pages.size() <= 1) {
            say("Thanh dưới chỉ còn một trang, không xoá được");
            return;
        }
        final int n = filled(docks.page());
        if (n == 0) {
            deleteDockPage();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Xoá " + docks.title() + " của thanh dưới?")
                .setMessage("Trang có " + n + " ứng dụng. Ứng dụng chỉ bị bỏ khỏi thanh dưới, không bị gỡ.")
                .setPositiveButton("Xoá trang", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { deleteDockPage(); }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void deleteDockPage() {
        if (docks.pages.size() <= 1) return;
        String removed = docks.title();
        docks.pages.remove(docks.current);
        if (docks.current < docks.names.size()) docks.names.remove(docks.current);
        lastFocus = null;
        docks.page();
        docks.save();
        addPinnedShortcutItems();
        renderDock();
        say("Đã xoá " + removed + ". Thanh dưới còn " + docks.pages.size() + " trang.");
        focusLater(firstDockButton());
    }

    // =====================================================================
    //  MÃ QR TRÊN MÀN HÌNH CHÍNH
    //  Mỗi trang màn hình có thể có tối đa 3 mã QR, ví dụ mã chuyển khoản của nhiều ngân hàng.
    //  Mã QR nằm ở vùng riêng (phía trên, bên trái hoặc bên phải), không đặt ứng dụng vào được.
    //  Chạm đúp một mã: hiện toàn màn hình, sáng tối đa, để người khác quét.
    // =====================================================================

    private static final int REQ_QR = 7101;
    private static final int QR_MAX_PER_PAGE = 3;
    private View qrView = null; // mã QR đầu tiên của trang đang hiện
    private final Map<String, View> qrViews = new HashMap<>();
    private int qrPickPage = 0;
    private String qrReplaceId = null;

    static class QrItem {
        String id;
        int page;
        String name;
    }

    private java.io.File qrFile(String id) {
        return new java.io.File(getFilesDir(), "qr_" + id + ".png");
    }

    /** Đọc danh sách mã QR. Bản cũ chỉ có một mã: tự chuyển sang danh sách mới. */
    private List<QrItem> qrLoad() {
        List<QrItem> out = new ArrayList<>();
        String raw = prefs.getString("qr_list", null);
        if (raw == null) {
            java.io.File old = new java.io.File(getFilesDir(), "meridian_qr.png");
            int op = prefs.getInt("qr_page", -1);
            if (old.exists() && op >= 0) {
                QrItem q = new QrItem();
                q.id = "1";
                q.page = op;
                q.name = prefs.getString("qr_name", "").trim();
                old.renameTo(qrFile(q.id));
                out.add(q);
            }
            qrSave(out);
            prefs.edit().remove("qr_page").remove("qr_name").apply();
            return out;
        }
        for (String line : raw.split("\u001E")) {
            String[] f = line.split("\u001F", -1);
            if (f.length < 3) continue;
            QrItem q = new QrItem();
            q.id = f[0];
            try {
                q.page = Integer.parseInt(f[1]);
            } catch (Exception e) {
                continue;
            }
            q.name = f[2];
            if (qrFile(q.id).exists()) out.add(q);
        }
        return out;
    }

    private void qrSave(List<QrItem> list) {
        StringBuilder sb = new StringBuilder();
        for (QrItem q : list) {
            if (sb.length() > 0) sb.append('\u001E');
            sb.append(q.id).append('\u001F').append(q.page).append('\u001F')
                    .append(q.name.replace('\u001E', ' ').replace('\u001F', ' '));
        }
        prefs.edit().putString("qr_list", sb.toString()).apply();
    }

    private List<QrItem> qrsOnPage(int page) {
        List<QrItem> out = new ArrayList<>();
        for (QrItem q : qrLoad()) if (q.page == page) out.add(q);
        return out;
    }

    private QrItem qrById(String id) {
        for (QrItem q : qrLoad()) if (q.id.equals(id)) return q;
        return null;
    }

    private boolean qrOnPage(int page) {
        return !qrsOnPage(page).isEmpty();
    }

    private String qrName(QrItem q) {
        if (q != null && q.name != null && q.name.trim().length() > 0) return q.name.trim();
        if (q == null) return "Mã QR";
        List<QrItem> same = qrsOnPage(q.page);
        return same.size() > 1 ? "Mã QR " + (same.indexOf(findSame(same, q.id)) + 1) : "Mã QR";
    }

    private static QrItem findSame(List<QrItem> list, String id) {
        for (QrItem q : list) if (q.id.equals(id)) return q;
        return null;
    }

    private void qrUpdate(QrItem changed) {
        List<QrItem> all = qrLoad();
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(changed.id)) all.set(i, changed);
        qrSave(all);
    }

    private String qrPosName(String pos) {
        if ("left".equals(pos)) return "bên trái";
        if ("right".equals(pos)) return "bên phải";
        return "ở giữa";
    }

    /** Thêm vùng mã QR vào trang đang vẽ. Trả về chỗ để đặt các mục còn lại. */
    private ViewGroup prepareQrArea() {
        qrView = null;
        qrViews.clear();
        List<QrItem> items = qrsOnPage(screens.current);
        if (items.isEmpty()) return screenArea;
        List<View> views = new ArrayList<>();
        for (QrItem q : items) {
            View v = makeQrView(q);
            if (v != null) views.add(v);
        }
        if (views.isEmpty()) return screenArea;
        qrView = views.get(0);
        int n = views.size();
        int w = getResources().getDisplayMetrics().widthPixels;
        String pos = prefs.getString("qr_pos", "top");
        boolean side = "left".equals(pos) || "right".equals(pos);
        int size = Math.round(w * (n == 1 ? 0.42f : (side ? 0.33f : (n == 2 ? 0.40f : 0.30f))));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(side ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        for (View v : views) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(6, 6, 6, 6);
            box.addView(v, lp);
        }
        if (!side) {
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.addView(box, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.bottomMargin = 12;
            screenArea.addView(hsv, blp);
            return screenArea;
        }
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);
        split.setBaselineAligned(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(size + 12, ViewGroup.LayoutParams.MATCH_PARENT);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if ("left".equals(pos)) {
            split.addView(sv, qlp);
            split.addView(content, clp);
        } else {
            split.addView(content, clp);
            split.addView(sv, qlp);
        }
        screenArea.addView(split, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return content;
    }

    private View makeQrView(final QrItem q) {
        android.graphics.Bitmap bm = null;
        try {
            bm = android.graphics.BitmapFactory.decodeFile(qrFile(q.id).getAbsolutePath());
        } catch (Throwable ignored) {
        }
        if (bm == null) return null;
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setImageBitmap(bm);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFFFFFFFF);
        iv.setPadding(10, 10, 10, 10);
        iv.setTag(QR_TAG + q.id);
        iv.setFocusable(true);
        iv.setClickable(true);
        iv.setLongClickable(true);
        iv.setContentDescription(qrName(q));
        iv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (isMoving()) {
                    say("Không đặt ứng dụng vào chỗ của mã QR được");
                    return;
                }
                showQrFull(q.id);
            }
        });
        iv.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                showActionDialog(qrName(q), qrActions(q.id));
                return true;
            }
        });
        attachActions(iv, new ActionProvider() {
            public List<QuickAction> get() { return qrActions(q.id); }
        });
        qrViews.put(q.id, iv);
        return iv;
    }

    /** Thao tác của một mã QR. */
    private List<QuickAction> qrActions(final String id) {
        List<QuickAction> acts = new ArrayList<>();
        final QrItem q = qrById(id);
        if (q == null) return acts;
        final String name = qrName(q);
        acts.add(new QuickAction("Hiện " + name + " toàn màn hình, sáng tối đa", new Runnable() {
            public void run() { showQrFull(id); }
        }));
        acts.add(new QuickAction("Đặt tên mã QR này", new Runnable() {
            public void run() { showQrNameDialog(id); }
        }));
        acts.add(new QuickAction("Đổi ảnh mã QR này", new Runnable() {
            public void run() { pickQrImage(q.page, id); }
        }));
        final List<QrItem> same = qrsOnPage(q.page);
        int idx = same.indexOf(findSame(same, id));
        if (idx > 0) {
            acts.add(new QuickAction("Đưa mã QR này lên trước", new Runnable() {
                public void run() {
                    List<QrItem> all = qrLoad();
                    QrItem me = findSame(all, id), prev = findSame(all, same.get(same.indexOf(findSame(same, id)) - 1).id);
                    int a = all.indexOf(me), b = all.indexOf(prev);
                    if (a >= 0 && b >= 0) Collections.swap(all, a, b);
                    qrSave(all);
                    lastFocus = "q|" + screens.current + "|" + id;
                    renderScreen();
                    say("Đã đưa " + name + " lên trước");
                    focusLater(qrViews.get(id));
                }
            }));
        }
        acts.add(new QuickAction("Thêm mã QR khác vào trang này, đang có " + same.size() + " mã",
                new Runnable() {
                    public void run() { pickQrImage(q.page, null); }
                }));
        acts.add(new QuickAction("Chuyển mã QR này sang trang khác", new Runnable() {
            public void run() { chooseQrMovePage(id); }
        }));
        acts.add(new QuickAction("Vị trí mã QR: " + qrPosName(prefs.getString("qr_pos", "top")),
                new Runnable() {
                    public void run() { chooseQrPos(id); }
                }));
        acts.add(new QuickAction("Bỏ mã QR này khỏi màn hình", new Runnable() {
            public void run() {
                new AlertDialog.Builder(LauncherActivity.this)
                        .setTitle("Bỏ " + name + " khỏi màn hình?")
                        .setMessage("Ảnh mã QR sẽ bị xoá khỏi Meridian. Ảnh gốc trong thư viện ảnh vẫn còn.")
                        .setPositiveButton("Bỏ", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                List<QrItem> all = qrLoad();
                                all.remove(findSame(all, id));
                                qrSave(all);
                                qrFile(id).delete();
                                lastFocus = null;
                                renderScreen();
                                say("Đã bỏ " + name);
                                focusFirstOnHome();
                            }
                        })
                        .setNegativeButton("Huỷ", null)
                        .show();
            }
        }));
        acts.add(new QuickAction("Trang màn hình tiếp theo", new Runnable() {
            public void run() { changeScreenPage(+1); }
        }));
        acts.add(new QuickAction("Trang màn hình trước", new Runnable() {
            public void run() { changeScreenPage(-1); }
        }));
        acts.addAll(commonActions());
        return acts;
    }

    private void chooseQrMovePage(final String id) {
        final QrItem q = qrById(id);
        if (q == null) return;
        List<QuickAction> ps = new ArrayList<>();
        for (int i = 0; i < screens.pages.size(); i++) {
            if (i == q.page) continue;
            final int target = i;
            final int have = qrsOnPage(i).size();
            ps.add(new QuickAction(screens.title(i) + ", đang có " + have + " mã QR",
                    new Runnable() {
                        public void run() {
                            q.page = target;
                            qrUpdate(q);
                            screens.current = target;
                            lastFocus = "q|" + target + "|" + id;
                            renderScreen();
                            say("Đã chuyển " + qrName(q) + " sang " + screens.title());
                            focusLater(qrViews.get(id));
                        }
                    }));
        }
        if (ps.isEmpty()) {
            say("Chỉ có một trang màn hình. Hãy thêm trang mới trước");
            return;
        }
        showActionDialog("Chuyển " + qrName(q) + " sang trang", ps);
    }

    private void chooseQrPos(final String id) {
        final String cur = prefs.getString("qr_pos", "top");
        List<QuickAction> ps = new ArrayList<>();
        for (final String pos : new String[]{"top", "left", "right"}) {
            ps.add(new QuickAction(qrPosName(pos) + (pos.equals(cur) ? ", đang dùng" : ""), new Runnable() {
                public void run() {
                    prefs.edit().putString("qr_pos", pos).apply();
                    lastFocus = "q|" + screens.current + "|" + id;
                    renderScreen();
                    say("Mã QR ở " + qrPosName(pos));
                    focusLater(qrViews.get(id));
                }
            }));
        }
        showActionDialog("Vị trí các mã QR", ps);
    }

    /** Chọn ảnh: thêm mã mới (replaceId = null) hoặc đổi ảnh của một mã. */
    private void pickQrImage(int page, String replaceId) {
        qrPickPage = page;
        qrReplaceId = replaceId;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Chọn ảnh mã QR"), REQ_QR);
            say("Chọn ảnh mã QR trong thư viện ảnh hoặc tệp");
        } catch (Exception e) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), REQ_QR);
            } catch (Exception e2) {
                say("Không mở được trình chọn ảnh");
            }
        }
    }

    void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_UNLOCK) {
            Runnable action = pendingUnlockAction;
            pendingUnlockAction = null;
            if (resultCode == Activity.RESULT_OK && action != null) {
                action.run();
            }
            return;
        }
        if (requestCode == REQ_BACKUP) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                exportLayoutBackup(data.getData());
            }
            return;
        }
        if (requestCode == REQ_RESTORE) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                importLayoutBackup(data.getData());
            }
            return;
        }
        if (requestCode != REQ_QR) return;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            say("Chưa chọn ảnh");
            return;
        }
        final boolean isNew = qrReplaceId == null;
        final String id = isNew ? String.valueOf(System.currentTimeMillis()) : qrReplaceId;
        if (!saveQrImage(data.getData(), qrFile(id))) {
            say("Không đọc được ảnh này, hãy chọn ảnh khác");
            return;
        }
        if (isNew) {
            List<QrItem> all = qrLoad();
            QrItem q = new QrItem();
            q.id = id;
            q.page = qrPickPage;
            q.name = "";
            all.add(q);
            qrSave(all);
        }
        if (qrPickPage >= 0 && qrPickPage < screens.pages.size()) screens.current = qrPickPage;
        lastFocus = "q|" + screens.current + "|" + id;
        renderScreen();
        if (isNew) {
            if (!ReaderAccess.enabled(this)) {
                say("Đã thêm mã QR. Nhận diện không khả dụng khi Meridian đang tắt.");
                showQrNameDialog(id, "");
                return;
            }
            say("Đã thêm mã QR vào " + screens.title() + ", đang nhận diện nội dung");
            try {
                runtime.recognizeQrImage(qrFile(id).getAbsolutePath(), new ResultReceiver(runtimeHandler) {
                    @Override protected void onReceiveResult(int code, Bundle data) {
                        String suggested = (ReaderAccess.enabled(LauncherActivity.this) && code == 1 && data != null)
                                ? data.getString("qr_suggestion", "") : "";
                        showQrNameDialog(id, suggested);
                    }
                });
            } catch (RuntimeException | LinkageError e) {
                home.postDelayed(() -> showQrNameDialog(id, ""), 800);
            }
        } else {
            say("Đã đổi ảnh " + qrName(qrById(id)));
        }
    }

    /** Chép ảnh vào bộ nhớ riêng của Meridian, thu nhỏ nếu quá lớn. */
    private boolean saveQrImage(Uri uri, java.io.File dest) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream in = getContentResolver().openInputStream(uri);
            android.graphics.BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / sample > 1600) sample *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in, null, o2);
            if (in != null) in.close();
            if (bm == null) return false;
            java.io.FileOutputStream out = new java.io.FileOutputStream(dest);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            out.close();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void showQrNameDialog(final String id) {
        showQrNameDialog(id, "");
    }

    private void showQrNameDialog(final String id, String suggested) {
        final QrItem q = qrById(id);
        if (q == null) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Ví dụ: Mã QR chuyển khoản Vietcombank");
        String initial = (q.name != null && !q.name.isEmpty()) ? q.name : (suggested != null ? suggested : "");
        input.setText(initial);
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("Đặt tên mã QR")
                .setView(input)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        q.name = input.getText().toString().trim();
                        qrUpdate(q);
                        lastFocus = "q|" + screens.current + "|" + id;
                        renderScreen();
                        say("Đã đặt tên: " + qrName(q));
                        focusLater(qrViews.get(id));
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    /** Hiện mã QR toàn màn hình, nền trắng, sáng tối đa, giữ màn hình sáng. Chạm để đóng. */
    private void showQrFull(String id) {
        QrItem q = qrById(id);
        android.graphics.Bitmap bm = null;
        try {
            bm = android.graphics.BitmapFactory.decodeFile(qrFile(id).getAbsolutePath());
        } catch (Throwable ignored) {
        }
        if (q == null || bm == null) {
            say("Không mở được ảnh mã QR");
            return;
        }
        final String name = qrName(q);
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setImageBitmap(bm);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFFFFFFFF);
        iv.setPadding(24, 24, 24, 24);
        iv.setContentDescription(name + ", toàn màn hình");
        setPaneTitle(iv, name);
        iv.setClickable(true);
        iv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dlg.dismiss(); }
        });
        dlg.setContentView(iv);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.screenBrightness = 1f;
            w.setAttributes(lp);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        dlg.show();
        say(name + ", độ sáng tối đa");
    }

    /** Thao tác trên màn hình: thêm mã QR vào trang này (không giới hạn số lượng). */
    private void addQrActions(List<QuickAction> acts) {
        final int page = screens.current;
        int have = qrsOnPage(page).size();
        acts.add(new QuickAction("Thêm ảnh mã QR vào trang này, đang có " + have + " mã",
                new Runnable() {
                    public void run() { pickQrImage(page, null); }
                }));
    }

    /** Xoá trang: bỏ mã QR của trang đó, dời số trang của các mã phía sau. */
    private int qrOnDeletePage(int del) {
        List<QrItem> all = qrLoad(), keep = new ArrayList<>();
        int removed = 0;
        for (QrItem q : all) {
            if (q.page == del) {
                qrFile(q.id).delete();
                removed++;
                continue;
            }
            if (q.page > del) q.page--;
            keep.add(q);
        }
        qrSave(keep);
        return removed;
    }

    private void showNameDialog(final PageSet set, String hint) {
        final int page = set.current;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(hint);
        if (page < set.names.size()) input.setText(set.names.get(page));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("Đặt tên " + set.defaultPrefix.trim().toLowerCase(new Locale("vi")) + " " + (page + 1))
                .setView(input)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        while (set.names.size() <= page) set.names.add("");
                        set.names.set(page, input.getText().toString().trim());
                        set.save();
                        renderScreen();
                        renderDock();
                        say("Đã đặt tên " + set.title(page));
                    }
                })
                .setNeutralButton("Bỏ tên", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        while (set.names.size() <= page) set.names.add("");
                        set.names.set(page, "");
                        set.save();
                        renderScreen();
                        renderDock();
                        say("Đã bỏ tên, trang sẽ được gọi là " + set.title(page));
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void showRenameDialog(final AppItem a) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(a.label);
        input.setSelectAllOnFocus(true);
        input.setHint("Tên mới");
        new AlertDialog.Builder(this)
                .setTitle("Đổi tên " + a.origLabel)
                .setView(input)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String name = input.getText().toString().trim();
                        String pk = appPrefKey(a);
                        if (pk != null && !pk.isEmpty()) {
                            prefs.edit().putString(KEY_NAME_PREFIX + pk, name).apply();
                        }
                        say(name.length() == 0 ? "Đã trả về tên gốc " + a.origLabel : "Đã đổi tên thành " + name);
                        loadApps();
                        renderScreen();
                        renderDock();
                    }
                })
                .setNeutralButton("Tên gốc", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String pk = appPrefKey(a);
                        if (pk != null && !pk.isEmpty()) {
                            prefs.edit().remove(KEY_NAME_PREFIX + pk).apply();
                        }
                        say("Đã trả về tên gốc " + a.origLabel);
                        loadApps();
                        renderScreen();
                        renderDock();
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    // =====================================================================
    //  CÀI ĐẶT LAUNCHER
    // =====================================================================

    private String drawerSortLabel() {
        String mode = prefs.getString("drawer_sort", "fav_name");
        if ("name".equals(mode)) return "Theo tên (A–Z)";
        if ("recent".equals(mode)) return "Mới cài gần đây";
        return "Yêu thích lên đầu";
    }

    private void showDrawerMoreOptions() {
        showSettingsMenu("Tùy chọn khác", this::drawerMoreOptionsActions);
    }

    private List<QuickAction> drawerMoreOptionsActions() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Nhảy tới chữ cái", this::showLetterJumpDialog,
                LauncherSettingsNavigation.Selection.EXIT));
        acts.add(new QuickAction("Sắp xếp: " + drawerSortLabel(), this::chooseDrawerSort,
                LauncherSettingsNavigation.Selection.EXIT));
        int hiddenCount = prefs.getStringSet(KEY_HIDDEN, new HashSet<String>()).size();
        String hiddenLabel = hiddenCount > 0
                ? "Hiện lại ứng dụng đã ẩn (" + hiddenCount + ")"
                : "Hiện lại ứng dụng đã ẩn";
        acts.add(new QuickAction(hiddenLabel, () -> {
            prefs.edit().putStringSet(KEY_HIDDEN, new HashSet<String>()).apply();
            say("Đã hiện lại tất cả ứng dụng");
            loadApps();
        }, LauncherSettingsNavigation.Selection.EXIT));
        acts.add(new QuickAction("Cài đặt trình khởi chạy", this::showLauncherSettings));
        return acts;
    }

    private void showLetterJumpDialog() {
        final List<QuickAction> acts = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            AppItem item = shown.get(i);
            if (item.isSectionHeader) {
                final int pos = i;
                final String title = item.label;
                acts.add(new QuickAction(title, () -> {
                    if (showingAllApps()) appSurface.jumpTo(pos);
                    else activeDrawerList().setSelection(pos);
                    say(title);
                }));
            }
        }
        if (acts.isEmpty()) {
            say("Đang sắp xếp theo mới cài gần đây");
            return;
        }
        showActionDialog("Nhảy tới chữ cái", acts);
    }

    private void showQrManagerDialog() {
        final List<QuickAction> acts = new ArrayList<>();
        addQrActions(acts);
        if (acts.isEmpty()) {
            say("Chưa có thao tác mã QR");
            return;
        }
        showActionDialog("Quản lý mã QR", acts);
    }

    private void chooseDrawerSort() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Yêu thích lên đầu", () -> setDrawerSort("fav_name", "Yêu thích lên đầu")));
        acts.add(new QuickAction("Theo tên (A–Z)", () -> setDrawerSort("name", "Theo tên")));
        acts.add(new QuickAction("Mới cài gần đây", () -> setDrawerSort("recent", "Mới cài gần đây")));
        showActionDialog("Sắp xếp danh sách ứng dụng", acts);
    }

    private void setDrawerSort(String mode, String label) {
        prefs.edit().putString("drawer_sort", mode).apply();
        loadApps();
        say("Đã sắp xếp: " + label);
    }

    private void showPageAndHomeManager() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Quản lý tiện ích màn hình chính", () -> {
            if (widgets != null) widgets.showWidgetManager();
        }));
        acts.add(new QuickAction("Quản lý trang màn hình chính", this::showScreenPagesMenu));
        acts.add(new QuickAction("Quản lý trang thanh dưới", this::showDockPagesMenu));
        acts.add(new QuickAction("Tạo thư mục mới", () -> showNewFolderDialog(false)));
        acts.add(new QuickAction("Quản lý mã QR", this::showQrManagerDialog));
        showActionDialog("Quản lý trang và màn hình", acts);
    }

    private void showScreenPagesMenu() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Thêm trang màn hình", this::addScreenPage));
        acts.add(new QuickAction("Đặt tên trang hiện tại", () -> {
            showNameDialog(screens, "Ví dụ: Trang chủ, Công việc");
        }));
        if (screens.pages.size() > 1) {
            acts.add(new QuickAction("Xóa trang hiện tại", this::confirmDeleteScreenPage));
        }
        showActionDialog("Quản lý trang màn hình chính", acts);
    }

    private void showDockPagesMenu() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Thêm trang thanh dưới", this::addDockPage));
        acts.add(new QuickAction("Đặt tên trang thanh dưới", () -> {
            showNameDialog(docks, "Ví dụ: Liên lạc, Giải trí");
        }));
        if (docks.pages.size() > 1) {
            acts.add(new QuickAction("Xóa trang thanh dưới", this::confirmDeleteDockPage));
        }
        showActionDialog("Quản lý trang thanh dưới", acts);
    }

    private void showAddHomeWidgetMenu() {
        if (!ReaderAccess.allow(this)) return;
        final List<QuickAction> acts = new ArrayList<>();
        if (!screens.page().contains(INFO_TIME)) {
            acts.add(new QuickAction("Thêm giờ và ngày", () -> {
                if (addToScreen(INFO_TIME, "Giờ và ngày")) say("Đã thêm giờ và ngày");
            }));
        }
        if (!screens.page().contains(INFO_STATUS)) {
            acts.add(new QuickAction("Thêm thẻ trạng thái tổng hợp", () -> {
                if (addToScreen(INFO_STATUS, "Trạng thái tổng hợp")) say("Đã thêm thẻ trạng thái tổng hợp");
            }));
        }
        if (!screens.page().contains(INFO_BATTERY)) {
            acts.add(new QuickAction("Thêm pin", () -> {
                if (addToScreen(INFO_BATTERY, "Pin")) say("Đã thêm pin");
            }));
        }
        acts.add(new QuickAction("Tìm và ghim lệnh Meridian", this::showSearchPinCommandDialog));
        showActionDialog("Thêm tiện ích vào màn hình chính", acts);
    }

    private void showLauncherSettings() {
        showSettingsMenu("Cài đặt trình khởi chạy", this::launcherSettingsActions);
    }

    private List<QuickAction> launcherSettingsActions() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Quản lý tiện ích màn hình chính", () -> {
            if (widgets != null) widgets.showWidgetManager();
        }));
        acts.add(new QuickAction("Giao diện và bố cục", this::showHomeLayoutSettings));
        acts.add(new QuickAction("Ứng dụng và thông báo", this::showAppsDisplaySettings));
        acts.add(new QuickAction("Sao lưu và khôi phục", this::showBackupRestoreMenu));
        acts.add(new QuickAction("Chọn trình khởi chạy mặc định", () -> {
            try {
                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }));
        acts.add(new QuickAction("Vị trí thanh tìm kiếm: " + drawerSearchPositionLabel(),
                this::showDrawerSearchPositionSettings));
        return acts;
    }

    private String drawerSearchPositionLabel() {
        return drawerSearchPlacement() == LauncherDrawerSearchPlacement.TOP ? "Ở trên" : "Ở dưới";
    }

    private void showDrawerSearchPositionSettings() {
        showSettingsMenu("Vị trí thanh tìm kiếm", () -> {
            List<QuickAction> acts = new ArrayList<>();
            for (LauncherDrawerSearchPlacement placement : LauncherDrawerSearchPlacement.values()) {
                String label = placement == LauncherDrawerSearchPlacement.TOP
                        ? "Ở trên danh sách ứng dụng" : "Ở dưới danh sách ứng dụng";
                if (placement == drawerSearchPlacement()) label += ", đang chọn";
                acts.add(new QuickAction(label, () -> {
                    prefs.edit().putString(KEY_DRAWER_SEARCH_POSITION, placement.preferenceValue).apply();
                    applyDrawerSearchPlacement();
                }, LauncherSettingsNavigation.Selection.RETURN));
            }
            return acts;
        });
    }

    private void showHomeLayoutSettings() {
        showSettingsMenu("Giao diện và bố cục", this::homeLayoutSettingsActions);
    }

    private List<QuickAction> homeLayoutSettingsActions() {
        final List<QuickAction> acts = new ArrayList<>();
        String displayMode = gridMode() ? ("Lưới " + gridCols() + "×" + gridRows()) : "Danh sách";
        acts.add(new QuickAction("Kiểu hiển thị: " + displayMode, this::chooseDisplayMode));
        acts.add(new QuickAction("Khóa bố cục: " + (layoutLocked() ? "Bật" : "Tắt"), () -> {
            setLayoutLocked(!layoutLocked());
        }));
        acts.add(new QuickAction("Thông báo khi chỉ có 1 trang: " + (prefs.getBoolean("announce_single_page", false) ? "Bật" : "Tắt"), () -> {
            boolean next = !prefs.getBoolean("announce_single_page", false);
            prefs.edit().putBoolean("announce_single_page", next).apply();
            say(next ? "Đã bật thông báo khi chỉ có 1 trang" : "Đã tắt thông báo khi chỉ có 1 trang");
        }));
        acts.add(new QuickAction("Lời đọc khi về màn hình chính", this::showGreetingDialog));
        return acts;
    }

    private void chooseDisplayMode() {
        showSettingsMenu("Kiểu hiển thị", this::displayModeActions);
    }

    private List<QuickAction> displayModeActions() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Danh sách", () -> {
            prefs.edit().putBoolean("grid_mode", false).apply();
            applyGridSettings("Đã chọn kiểu danh sách");
        }, LauncherSettingsNavigation.Selection.RETURN));
        final int[][] presets = {{3, 4}, {4, 5}, {4, 6}, {5, 5}, {5, 6}};
        for (final int[] sz : presets) {
            acts.add(new QuickAction("Lưới " + sz[0] + "×" + sz[1], () -> {
                prefs.edit()
                        .putBoolean("grid_mode", true)
                        .putInt("grid_cols", sz[0])
                        .putInt("grid_rows", sz[1])
                        .apply();
                applyGridSettings("Đã chọn lưới " + sz[0] + " cột, " + sz[1] + " hàng");
            }, LauncherSettingsNavigation.Selection.RETURN));
        }
        return acts;
    }

    private void showAppsDisplaySettings() {
        showSettingsMenu("Ứng dụng và thông báo", this::appsDisplaySettingsActions);
    }

    private List<QuickAction> appsDisplaySettingsActions() {
        final List<QuickAction> acts = new ArrayList<>();
        final boolean showUnread = prefs.getBoolean("show_unread_count", true);
        acts.add(new QuickAction("Đọc số thông báo chưa đọc: " + (showUnread ? "Bật" : "Tắt"), () -> {
            if (!ReaderAccess.allow(this)) return;
            prefs.edit().putBoolean("show_unread_count", !showUnread).apply();
            renderScreen();
            renderDock();
            applyFilter();
            say(showUnread ? "Đã tắt đọc số thông báo chưa đọc" : "Đã bật đọc số thông báo chưa đọc");
        }));
        final boolean autoAdd = autoAddEnabled();
        acts.add(new QuickAction("Tự thêm ứng dụng mới: " + (autoAdd ? "Bật" : "Tắt"), () -> {
            setAutoAddEnabled(!autoAdd);
            say(autoAdd ? "Đã tắt tự thêm ứng dụng mới" : "Đã bật tự thêm ứng dụng mới");
        }));
        final boolean univSearch = prefs.getBoolean("universal_search", true);
        acts.add(new QuickAction("Tìm kiếm toàn cục: " + (univSearch ? "Bật" : "Tắt"), () -> {
            if (!ReaderAccess.allow(this)) return;
            prefs.edit().putBoolean("universal_search", !univSearch).apply();
            scheduleMeridianCommandSearch();
            say(univSearch ? "Đã tắt tìm kiếm toàn cục" : "Đã bật tìm kiếm toàn cục");
        }));
        final boolean permOn = prefs.getBoolean("perm_in_actions", true);
        acts.add(new QuickAction("Hiện quyền chưa cấp: " + (permOn ? "Bật" : "Tắt"), () -> {
            prefs.edit().putBoolean("perm_in_actions", !permOn).apply();
            say(permOn ? "Đã tắt hiện quyền chưa cấp" : "Đã bật hiện quyền chưa cấp");
        }));
        int hiddenCount = prefs.getStringSet(KEY_HIDDEN, new HashSet<String>()).size();
        String hiddenLabel = hiddenCount > 0
                ? "Hiện lại ứng dụng đã ẩn (" + hiddenCount + ")"
                : "Hiện lại ứng dụng đã ẩn";
        acts.add(new QuickAction(hiddenLabel, () -> {
            prefs.edit().putStringSet(KEY_HIDDEN, new HashSet<String>()).apply();
            say("Đã hiện lại tất cả ứng dụng");
            loadApps();
        }));
        return acts;
    }

    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) {
            if (isMoving() || selectMode || (drawer != null && drawer.getVisibility() == View.VISIBLE)) {
                onBackPressed();
                return true;
            }
            return false;
        }
        if (drawer == null || drawer.getVisibility() != View.VISIBLE) {
            if (keyCode == android.view.KeyEvent.KEYCODE_PAGE_DOWN
                    || (keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT && event != null && event.isAltPressed())) {
                changeScreenPage(+1);
                return true;
            }
            if (keyCode == android.view.KeyEvent.KEYCODE_PAGE_UP
                    || (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && event != null && event.isAltPressed())) {
                changeScreenPage(-1);
                return true;
            }
            if (event != null && ((keyCode == android.view.KeyEvent.KEYCODE_F && event.isCtrlPressed())
                    || (event.isPrintingKey() && !event.isCtrlPressed() && !event.isAltPressed()))) {
                openDrawer();
                if (event.isPrintingKey() && !(keyCode == android.view.KeyEvent.KEYCODE_F && event.isCtrlPressed())) {
                    char ch = (char) event.getUnicodeChar();
                    if (ch != 0 && search != null) {
                        search.setText(String.valueOf(ch));
                        search.setSelection(search.length());
                    }
                }
                if (search != null) search.requestFocus();
                return true;
            }
        }
        return false;
    }

    private void showBackupRestoreMenu() {
        showSettingsMenu("Sao lưu và khôi phục", this::backupRestoreMenuActions);
    }

    private List<QuickAction> backupRestoreMenuActions() {
        final List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Sao lưu bố cục ra tệp JSON", () -> {
            try {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/json");
                i.putExtra(Intent.EXTRA_TITLE, "meridian-launcher-backup.json");
                startActivityForResult(i, REQ_BACKUP);
            } catch (Exception e) {
                say("Không mở được trình lưu tệp");
            }
        }));
        acts.add(new QuickAction("Khôi phục bố cục từ tệp JSON", () -> {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_RESTORE);
            } catch (Exception e) {
                say("Không mở được trình chọn tệp");
            }
        }));
        acts.add(new QuickAction("Nhập bố cục từ trình khởi chạy khác", this::startImportFlow));
        acts.add(new QuickAction("Đặt lại thanh dưới mặc định", () -> {
            docks.pages.set(0, defaultDockPage());
            docks.current = 0;
            docks.save();
            renderDock();
            say("Đã đặt lại thanh dưới mặc định");
        }));
        return acts;
    }

    private void exportLayoutBackup(Uri uri) {
        new Thread(() -> {
            try {
                org.json.JSONObject backup = LauncherLayoutBackup.export(prefs.getAll());
                byte[] bytes = backup.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                if (bytes.length > MAX_LAYOUT_BACKUP_BYTES) throw new java.io.IOException("Backup too large");
                try (java.io.OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
                    if (stream == null) throw new java.io.IOException("No output stream");
                    stream.write(bytes);
                }
                runOnUiThread(() -> { if (!destroyed) say("Đã sao lưu bố cục"); });
            } catch (Exception e) {
                runOnUiThread(() -> { if (!destroyed) say("Không sao lưu được bố cục"); });
            }
        }, "meridian-launcher-backup").start();
    }

    private void importLayoutBackup(Uri uri) {
        new Thread(() -> {
            try {
                java.io.ByteArrayOutputStream contents = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream stream = getContentResolver().openInputStream(uri)) {
                    if (stream == null) throw new java.io.IOException("No input stream");
                    byte[] buffer = new byte[8192];
                    int size;
                    while ((size = stream.read(buffer)) != -1) {
                        if (contents.size() + size > MAX_LAYOUT_BACKUP_BYTES) {
                            throw new java.io.IOException("Backup too large");
                        }
                        contents.write(buffer, 0, size);
                    }
                }
                org.json.JSONObject backup = new org.json.JSONObject(
                        new String(contents.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
                Map<String,Object> layout = LauncherLayoutBackup.read(backup);
                runOnUiThread(() -> {
                    if (destroyed) return;
                    new AlertDialog.Builder(this)
                            .setTitle("Khôi phục bố cục?")
                            .setMessage("Tệp sẽ thay thế các trang, thanh dưới, thư mục, tên và thông số hiển thị đã sao lưu. Ghi chú, liên hệ và dữ liệu riêng tư của tiện ích trên máy vẫn được giữ lại.")
                            .setPositiveButton("Khôi phục", (dialog, button) -> applyLayoutBackup(layout))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (!destroyed) say("Tệp sao lưu bố cục không hợp lệ"); });
            }
        }, "meridian-launcher-restore").start();
    }

    private void applyLayoutBackup(Map<String,Object> layout) {
        boolean restored = LauncherLayoutBackup.replace(prefs, layout, this::reloadRestoredLayout);
        if (restored) {
            prefs.edit().remove(HOME_SEED).remove(HOME_PENDING).apply();
            say("Đã khôi phục bố cục");
        } else say("Không khôi phục được bố cục. Đã huỷ thay đổi.");
    }

    private void reloadRestoredLayout() {
        homeLayoutLoaded = false;
        try {
            screens.max = screenCap();
            screens.load(new ArrayList<String>(), prefs.getString("screen_name", ""));
            docks.load(new ArrayList<String>(), "");
            loadFolders();
            loadApps();
            syncDrawerGrid();
            renderScreen();
            renderDock();
        } finally {
            homeLayoutLoaded = true;
        }
    }


    private void addPinnedCommandItems() {
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            String k = e.getKey();
            if (k != null && k.startsWith("mcmd_label_") && e.getValue() instanceof String) {
                String cmdValue = k.substring("mcmd_label_".length());
                String label = (String) e.getValue();
                AppItem ci = new AppItem();
                ci.label = label;
                ci.origLabel = label;
                ci.key = CMD_PREFIX + cmdValue;
                ci.meridianCommand = cmdValue;
                appsByKey.put(ci.key, ci);
            }
        }
    }

    private void scheduleMeridianCommandSearch() {
        commandSearchGeneration++;
        commandSearchResults = Collections.emptyList();
        runtimeHandler.removeCallbacks(searchCommands);
        if (resumed && search != null && openFolderId == null && ReaderAccess.enabled(this) && prefs.getBoolean("universal_search", true)
                && search.getText().toString().trim().length() > 0) {
            runtimeHandler.postDelayed(searchCommands, 220);
        }
    }

    private void searchMeridianCommands() {
        if (!ReaderAccess.enabled(this)) return;
        if (destroyed || !resumed || openFolderId != null || drawer.getVisibility() != View.VISIBLE) return;
        final int generation = commandSearchGeneration;
        String query = search.getText().toString().trim();
        if (query.isEmpty()) return;
        try {
            runtime.searchMeridianCommands(query, new ResultReceiver(runtimeHandler) {
                @Override protected void onReceiveResult(int code, Bundle data) {
                    if (destroyed || !resumed || !ReaderAccess.enabled(LauncherActivity.this) || generation != commandSearchGeneration
                            || openFolderId != null || drawer.getVisibility() != View.VISIBLE
                            || code != 1 || data == null) return;
                    try {
                        ArrayList<String> values = data.getStringArrayList(MeridianLauncherRuntimeHost.COMMAND_VALUES);
                        ArrayList<String> labels = data.getStringArrayList(MeridianLauncherRuntimeHost.COMMAND_LABELS);
                        if (values == null || labels == null || values.size() != labels.size()) return;
                        List<AppItem> matches = new ArrayList<>();
                        for (int i = 0; i < values.size(); i++) {
                            AppItem item = new AppItem();
                            item.label = labels.get(i);
                            item.origLabel = item.label;
                            item.key = CMD_PREFIX + values.get(i);
                            item.meridianCommand = values.get(i);
                            matches.add(item);
                        }
                        commandSearchResults = matches;
                        applyFilter();
                    } catch (RuntimeException e) {
                        Log.w("MeridianLauncher", "Could not read shared command search results", e);
                    }
                }
            });
        } catch (RuntimeException | LinkageError e) {
            Log.w("MeridianLauncher", "Could not search Meridian commands", e);
        }
    }

    private void applySystemBarInsets(final View target, final int baseL, final int baseT,
            final int baseR, final int baseB) {
        if (target == null) return;
        target.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            int left = 0;
            int right = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
                left = bars.left;
                right = bars.right;
            } else {
                @SuppressWarnings("deprecation")
                int t = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation")
                int b = insets.getSystemWindowInsetBottom();
                @SuppressWarnings("deprecation")
                int l = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation")
                int r = insets.getSystemWindowInsetRight();
                top = t;
                bottom = b;
                left = l;
                right = r;
            }
            v.setPadding(baseL + left, baseT + top, baseR + right, baseB + bottom);
            return insets;
        });
        target.requestApplyInsets();
    }

    private void showSearchPinCommandDialog() {
        if (!ReaderAccess.allow(this)) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Nhập tên lệnh Meridian cần tìm");
        new AlertDialog.Builder(this)
                .setTitle("Tìm lệnh Meridian")
                .setView(input)
                .setPositiveButton("Tìm", (d, w) -> {
                    String query = input.getText().toString().trim();
                    if (query.isEmpty()) {
                        say("Hãy nhập từ khóa tìm lệnh");
                        return;
                    }
                    searchAndPinMeridianCommand(query);
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void searchAndPinMeridianCommand(final String query) {
        if (!ReaderAccess.allow(this)) return;
        try {
            runtime.searchMeridianCommands(query, new ResultReceiver(runtimeHandler) {
                @Override protected void onReceiveResult(int code, Bundle data) {
                    if (destroyed || !ReaderAccess.enabled(LauncherActivity.this)) return;
                    if (code != 1 || data == null) {
                        say("Không tìm thấy lệnh phù hợp");
                        return;
                    }
                    ArrayList<String> values = data.getStringArrayList(MeridianLauncherRuntimeHost.COMMAND_VALUES);
                    ArrayList<String> labels = data.getStringArrayList(MeridianLauncherRuntimeHost.COMMAND_LABELS);
                    if (values == null || labels == null || values.isEmpty() || values.size() != labels.size()) {
                        say("Không tìm thấy lệnh phù hợp");
                        return;
                    }
                    List<QuickAction> acts = new ArrayList<>();
                    for (int i = 0; i < values.size(); i++) {
                        final String cmdVal = values.get(i);
                        final String cmdLbl = labels.get(i);
                        acts.add(new QuickAction(cmdLbl, () -> pinSearchedMeridianCommand(cmdVal, cmdLbl)));
                    }
                    showActionDialog("Kết quả tìm lệnh", acts);
                }
            });
        } catch (RuntimeException | LinkageError e) {
            say("Chưa kết nối được với Meridian");
        }
    }

    private void pinSearchedMeridianCommand(final String cmdVal, final String cmdLbl) {
        if (!ReaderAccess.allow(this)) return;
        prefs.edit().putString("mcmd_label_" + cmdVal, cmdLbl).apply();
        addPinnedCommandItems();
        final AppItem ci = appsByKey.get(CMD_PREFIX + cmdVal);
        if (ci == null) return;
        List<QuickAction> dest = new ArrayList<>();
        dest.add(new QuickAction("Thêm vào màn hình chính", () -> addToChosenScreenPage(ci)));
        dest.add(new QuickAction("Thêm vào thanh dưới", () -> addToChosenDockPage(ci)));
        showActionDialog("Ghim " + cmdLbl, dest);
    }

    private void syncMacrosToMeridian() {
        if (!ReaderAccess.enabled(this)) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            Set<String> packages = new HashSet<>();
            Set<String> ids = new HashSet<>();
            for (AppItem a : appsByKey.values()) {
                if (a.packageName == null || a.packageName.equals(getPackageName()) || a.shortcutId != null
                        || isLockedKey("app:" + a.packageName) || !packages.add(a.packageName)) continue;
                for (String[] c : loadCustomActions(a.packageName)) {
                    if (("voice".equals(c[0]) || ("macro".equals(c[0]) && !c[2].isEmpty()))
                            && ids.add(c[3])) {
                        org.json.JSONObject obj = new org.json.JSONObject();
                        obj.put("id", c[3]);
                        obj.put("kind", c[0]);
                        obj.put("pkg", a.packageName);
                        Intent launch = getPackageManager().getLaunchIntentForPackage(a.packageName);
                        ComponentName component = launch != null ? launch.getComponent() : null;
                        obj.put("cls", component != null ? component.getClassName() : a.className);
                        obj.put("name", c[1] + " (" + a.label + ")");
                        obj.put("steps", c[2]);
                        arr.put(obj);
                    }
                }
            }
            runtime.syncLauncherMacros(arr.toString());
        } catch (Exception | LinkageError ignored) {
        }
    }

    private boolean isLockedKey(String lockKey) {
        return prefs.getStringSet(KEY_LOCKED, Collections.emptySet()).contains(lockKey);
    }

    private void toggleLockedKey(String lockKey, String displayName) {
        Set<String> cur = new HashSet<>(prefs.getStringSet(KEY_LOCKED, Collections.emptySet()));
        boolean wasLocked = cur.contains(lockKey);
        if (wasLocked) {
            authenticateThen("Bỏ khóa " + displayName, () -> {
                Set<String> next = new HashSet<>(prefs.getStringSet(KEY_LOCKED, Collections.emptySet()));
                next.remove(lockKey);
                prefs.edit().putStringSet(KEY_LOCKED, next).apply();
                syncMacrosToMeridian();
                say("Đã bỏ khóa " + displayName);
            });
        } else {
            authenticateThen("Khóa " + displayName, () -> {
                Set<String> next = new HashSet<>(prefs.getStringSet(KEY_LOCKED, Collections.emptySet()));
                next.add(lockKey);
                prefs.edit().putStringSet(KEY_LOCKED, next).apply();
                syncMacrosToMeridian();
                say("Đã khóa " + displayName);
            });
        }
    }

    private void authenticateThen(String title, Runnable onSuccess) {
        if (pendingUnlockAction != null) return;
        try {
            android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
            if (keyguard != null && keyguard.isKeyguardSecure()) {
                @SuppressWarnings("deprecation")
                Intent confirm = keyguard.createConfirmDeviceCredentialIntent(title, null);
                if (confirm != null) {
                    pendingUnlockAction = onSuccess;
                    startActivityForResult(confirm, REQ_UNLOCK);
                    return;
                }
            }
        } catch (RuntimeException e) {
            pendingUnlockAction = null;
        }
        say("Cần đặt khóa màn hình và xác thực để tiếp tục");
    }

    private static void markAsHeading(View v) {
        if (v == null || Build.VERSION.SDK_INT < 28) return;
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setHeading(true);
            }
        });
    }

    private static void markAsHeadingWithRow(View v, final int row) {
        if (v == null) return;
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (Build.VERSION.SDK_INT >= 28) info.setHeading(true);
                info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                        row, 1, 0, 1, true));
            }
        });
    }

    private static void setPaneTitle(View v, CharSequence title) {
        if (v == null || Build.VERSION.SDK_INT < 28) return;
        v.setAccessibilityPaneTitle(title);
    }

    private static void setCollectionInfo(View container, final int rowCount, final int colCount) {
        if (container == null) return;
        container.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(
                        rowCount, colCount, false, AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_NONE));
            }
        });
    }

    private static String sectionLetterOf(String label) {
        if (label == null || label.isEmpty()) return "#";
        String norm = normalize(label);
        if (norm.isEmpty()) return "#";
        char c = Character.toUpperCase(norm.charAt(0));
        return (c >= 'A' && c <= 'Z') ? String.valueOf(c) : "#";
    }

    // =====================================================================
    //  TIỆN ÍCH
    // =====================================================================

    private void say(String text) {
        getWindow().getDecorView().announceForAccessibility(text);
    }

    private void focus(View v) {
        if (v != null) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
    }

    private void focusLater(final View v) {
        if (v == null) return;
        v.postDelayed(new Runnable() {
            public void run() { focus(v); }
        }, 350);
    }

    private void focusFirstOnHome() {
        View target = !screenCells.isEmpty() ? screenCells.get(0) : firstDockButton();
        focusLater(target);
    }

    private void toggleSet(String key, String value) {
        Set<String> s = new HashSet<>(prefs.getStringSet(key, new HashSet<String>()));
        if (!s.remove(value)) s.add(value);
        prefs.edit().putStringSet(key, s).apply();
    }
    private String lastAssistantToken = "";

    private boolean consumeAssistantTool(Intent intent) {
        if (intent == null || !AssistantTools.ACTION.equals(intent.getAction()) || prefs == null || screens == null) return false;
        String token = intent.getStringExtra("assistant_token");
        if (token == null || token.equals(lastAssistantToken)) return true;
        lastAssistantToken = token;
        if (!AssistantTools.isActive(this, intent)) return true;
        ResultReceiver receiver = intent.getParcelableExtra("assistant_receiver");
        String result;
        try {
            if (!ReaderAccess.enabled(this)) throw new IllegalStateException(ReaderAccess.MESSAGE);
            result = assistantCommand(intent.getStringExtra("assistant_tool"), new org.json.JSONObject(intent.getStringExtra("assistant_arguments")));
        } catch (Exception error) {
            result = com.google.android.accessibility.talkback.appstore.PluginToolProvider.result("error", error.getMessage() == null ? "Không thay đổi được Launcher" : error.getMessage(), null);
        }
        if (receiver != null) { Bundle output = new Bundle(); output.putString("result", result); receiver.send(1, output); }
        return true;
    }

    private org.json.JSONObject assistantState() throws org.json.JSONException {
        org.json.JSONObject state = new org.json.JSONObject();
        org.json.JSONArray apps = new org.json.JSONArray();
        for (AppItem app : appsByKey.values()) apps.put(new org.json.JSONObject().put("key", app.key).put("label", app.label).put("package", app.packageName));
        state.put("apps", apps);
        for (String area : new String[]{"home", "dock"}) {
            PageSet set = area.equals("home") ? screens : docks;
            org.json.JSONArray pages = new org.json.JSONArray();
            for (int i = 0; i < set.pages.size(); i++) pages.put(new org.json.JSONObject().put("index", i + 1).put("name", set.title(i)).put("items", new org.json.JSONArray(set.pages.get(i))));
            state.put(area, pages);
        }
        org.json.JSONArray list = new org.json.JSONArray();
        for (Folder folder : folders.values()) list.put(new org.json.JSONObject().put("id", folder.id).put("name", folder.name).put("key", FOLDER_PREFIX + folder.id).put("items", new org.json.JSONArray(folder.items)));
        return state.put("folders", list).put("settings", assistantSettings()).put("widgets", widgets.assistantCatalog());
    }

    private org.json.JSONObject assistantSettings() throws org.json.JSONException {
        org.json.JSONObject out = new org.json.JSONObject();
        String[] keys = {"grid_mode","grid_cols","grid_rows","layout_locked","announce_single_page","home_greeting","show_unread_count","auto_add_new","universal_search","perm_in_actions"};
        for (String key : keys) out.put(key, prefs.getAll().containsKey(key) ? prefs.getAll().get(key) : key.equals("grid_cols") ? 4 : key.equals("grid_rows") ? 5 : key.equals("home_greeting") ? "" : key.equals("show_unread_count") || key.equals("auto_add_new") || key.equals("universal_search") || key.equals("perm_in_actions"));
        return out;
    }

    private String assistantCommand(String tool, org.json.JSONObject args) throws Exception {
        Object output;
        if ("state".equals(tool)) output = assistantState();
        else if ("settings".equals(tool)) {
            if (args.has("key")) {
                String key = args.getString("key");
                org.json.JSONObject allowed = assistantSettings();
                if (!allowed.has(key)) throw new IllegalArgumentException("Không có cài đặt này");
                if (args.has("value")) {
                    Object value = args.get("value");
                    SharedPreferences.Editor edit = prefs.edit();
                    if (key.equals("grid_cols") || key.equals("grid_rows")) {
                        if (!(value instanceof Number)) throw new IllegalArgumentException("Cần số hàng hoặc cột");
                        int number = ((Number)value).intValue();
                        if (number < 1 || number > 12 || ((Number)value).doubleValue() != number) throw new IllegalArgumentException("Số hàng và cột phải từ 1 đến 12");
                        edit.putInt(key, number);
                    } else if (key.equals("home_greeting")) edit.putString(key, args.getString("value"));
                    else { if (!(value instanceof Boolean)) throw new IllegalArgumentException("Cần trạng thái bật hoặc tắt"); edit.putBoolean(key, (Boolean)value); }
                    if (key.equals("auto_add_new")) setAutoAddEnabled((Boolean)value);
                    else if (key.equals("layout_locked")) setLayoutLocked((Boolean)value);
                    else {
                        edit.apply();
                        applyGridSettings("");
                    }
                }
            }
            output = assistantSettings();
        } else if ("open_settings".equals(tool)) {
            switch (args.getString("section")) {
                case "settings": showLauncherSettings(); break;
                case "backup": showBackupRestoreMenu(); break;
                case "pages": showPageAndHomeManager(); break;
                case "widgets": widgets.showWidgetManager(); break;
                case "default_home": startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); break;
                default: throw new IllegalArgumentException("Không có trang cài đặt này");
            }
            return com.google.android.accessibility.talkback.appstore.PluginToolProvider.result("requires_ui", "Đã mở đúng giao diện. Tiếp tục các thao tác còn lại trên màn hình", null);
        } else {
            boolean changesLayout = "folder".equals(tool) || "place".equals(tool) || "delete".equals(tool)
                || "page".equals(tool) && !"select".equals(args.optString("operation"))
                || "widget".equals(tool) && "add".equals(args.optString("operation"));
            if (changesLayout && layoutLocked()) throw new IllegalStateException("Bố cục đang khóa. Cần yêu cầu mở khóa trước khi thay đổi");
            if ("page".equals(tool)) {
                PageSet set = assistantPageSet(args.optString("area", "home"));
                String operation = args.getString("operation");
                if (operation.equals("add")) { set.pages.add(new ArrayList<String>()); set.names.add(args.optString("name", "").replace('|','/')); set.current = set.pages.size()-1; }
                else {
                    int page = assistantPage(args, set);
                    if (operation.equals("rename")) set.names.set(page, args.getString("name").replace('|','/'));
                    else if (!operation.equals("select")) throw new IllegalArgumentException("Thao tác trang không hợp lệ");
                    set.current = page;
                }
                set.save(); output = assistantState();
            } else if ("folder".equals(tool)) {
                String operation = args.getString("operation");
                Folder folder;
                if (operation.equals("create")) {
                    int page = assistantPage(args, screens);
                    if (filled(screens.pages.get(page)) >= screenCap()) throw new IllegalArgumentException("Trang đã đầy");
                    folder = createFolder(cleanFolderName(args.getString("name")));
                    placeInScreen(screens.pages.get(page), FOLDER_PREFIX + folder.id);
                } else {
                    folder = folders.get(args.getString("folder"));
                    if (folder == null) throw new IllegalArgumentException("Không tìm thấy thư mục");
                    if (operation.equals("rename")) folder.name = cleanFolderName(args.getString("name"));
                    else {
                        String key = args.getString("app");
                        if (!appsByKey.containsKey(key)) throw new IllegalArgumentException("Không tìm thấy ứng dụng");
                        if (operation.equals("put")) { removeEverywhere(key); folder.items.add(key); }
                        else if (operation.equals("remove")) { if (!folder.items.remove(key)) throw new IllegalArgumentException("Ứng dụng không ở thư mục này"); }
                        else throw new IllegalArgumentException("Thao tác thư mục không hợp lệ");
                    }
                }
                saveFolders(); screens.save(); docks.save(); output = assistantState();
            } else if ("place".equals(tool)) {
                String key = args.getString("key");
                if (!appsByKey.containsKey(key) && !(key.startsWith(FOLDER_PREFIX) && folders.containsKey(key.substring(FOLDER_PREFIX.length()))) && !widgets.isWidgetKey(key)) throw new IllegalArgumentException("Không tìm thấy mục cần di chuyển");
                PageSet set = assistantPageSet(args.getString("area"));
                if (set == docks && (key.startsWith(FOLDER_PREFIX) || LauncherWidgets.isWidgetKey(key)
                        || !appsByKey.containsKey(key)))
                    throw new IllegalArgumentException("Chỉ ứng dụng hoặc lối tắt mới đặt được ở thanh dưới");
                int page = assistantPage(args, set), position = args.optInt("position", 0) - 1;
                if (set == docks && args.has("move") && !(args.opt("move") instanceof Boolean))
                    throw new IllegalArgumentException("Cần chọn thêm hoặc di chuyển");
                if (set == docks && args.has("position") && (!(args.opt("position") instanceof Integer)
                        || position < 0 || position >= DOCK_MAX))
                    throw new IllegalArgumentException("Vị trí trên thanh dưới phải từ 1 đến 5");
                if (set == docks && position < 0 && args.optBoolean("move", true))
                    position = set.pages.get(page).indexOf(key);
                LauncherLayoutPlacement.Result plan = LauncherLayoutPlacement.plan(set.pages, key, page, position, set.max, args.optBoolean("move", true), EMPTY);
                if (plan.error != null) throw new IllegalArgumentException(plan.error);
                if (args.optBoolean("move", true)) removeEverywhere(key);
                set.pages.clear(); set.pages.addAll(plan.pages); set.current = plan.page; set.save(); saveFolders(); screens.save(); docks.save(); output = assistantState();
            } else if ("widget".equals(tool)) {
                String operation = args.getString("operation");
                if (operation.equals("catalog")) output = widgets.assistantCatalog();
                else if (operation.equals("add")) {
                    String key = args.getString("key");
                    if (!widgets.isWidgetKey(key)) throw new IllegalArgumentException("Không có tiện ích này");
                    screens.current = assistantPage(args, screens);
                    if (!addToScreen(key, widgets.getTitle(key))) throw new IllegalArgumentException("Không thêm được tiện ích: trang đầy hoặc đã có mục này");
                    output = widgets.assistantRead(key);
                } else if (operation.equals("read")) output = widgets.assistantRead(args.getString("key"));
                else if (operation.equals("action")) return widgets.assistantAction(args.getString("key"), args.getString("action"));
                else throw new IllegalArgumentException("Thao tác tiện ích không hợp lệ");
            } else if ("delete".equals(tool)) {
                String kind = args.getString("kind");
                if (kind.equals("page")) {
                    PageSet set = assistantPageSet(args.optString("area", "home"));
                    if (set.pages.size() <= 1) throw new IllegalArgumentException("Phải giữ ít nhất một trang");
                    set.current = assistantPage(args, set); if (set == screens) deleteScreenPage(); else deleteDockPage();
                } else if (kind.equals("folder")) {
                    String id = args.getString("folder");
                    if (folders.remove(id) == null) throw new IllegalArgumentException("Không tìm thấy thư mục");
                    removeEverywhere(FOLDER_PREFIX + id);
                } else if (kind.equals("item")) {
                    String key = args.getString("key"); boolean found = false;
                    for (List<String> page : screens.pages) if (page.contains(key)) found = true;
                    for (List<String> page : docks.pages) if (page.contains(key)) found = true;
                    for (Folder folder : folders.values()) if (folder.items.contains(key)) found = true;
                    if (!found) throw new IllegalArgumentException("Không tìm thấy mục này trong bố cục");
                    removeEverywhere(key);
                }
                else throw new IllegalArgumentException("Loại mục cần xóa không hợp lệ");
                screens.save(); docks.save(); saveFolders(); output = assistantState();
            } else throw new IllegalArgumentException("Không có lệnh Launcher này");
            // onNewIntent may be followed by onResume. Never let a saved focus on
            // a different page or an already posted restore undo explicit navigation.
            if ("page".equals(tool) || "place".equals(tool)
                    || ("widget".equals(tool) && "add".equals(args.optString("operation")))
                    || ("delete".equals(tool) && "page".equals(args.optString("kind")))) {
                home.removeCallbacks(restoreFocusRunnable);
                restorePending = false;
                pendingRestoreFocus = null;
                setLastFocus(null);
            }
            addPinnedShortcutItems();
            closeDrawer(false); renderScreen(); renderDock(); applyFilter();
        }
        return com.google.android.accessibility.talkback.appstore.PluginToolProvider.result("success", "Đã đối chiếu trạng thái Launcher", output);
    }

    private PageSet assistantPageSet(String area) {
        if (area.equals("home")) return screens;
        if (area.equals("dock")) return docks;
        throw new IllegalArgumentException("Cần chọn màn hình chính hoặc thanh dưới");
    }

    private int assistantPage(org.json.JSONObject args, PageSet set) {
        Object requested = args.opt("page");
        if (args.has("page") && (!(requested instanceof Number) || ((Number)requested).doubleValue() != ((Number)requested).intValue())) throw new IllegalArgumentException("Số trang không hợp lệ");
        int index = args.optInt("page", set.current + 1) - 1;
        if (index < 0 || index >= set.pages.size()) throw new IllegalArgumentException("Không có trang này");
        return index;
    }

}
