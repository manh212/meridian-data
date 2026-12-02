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
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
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
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.PrintWriter;
import java.io.StringWriter;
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
    private View rootView;

    public LauncherActivity(Activity host) {
        super(host);
        this.host = host;
    }

    public View getRootView() {
        return rootView;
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
    private static final String KEY_NAME_PREFIX = "name_";
    private static final String KEY_GREETING = "home_greeting";
    /** Lệnh cho trình đọc màn hình Meridian: mở thẳng danh sách ứng dụng. */
    public static final String ACTION_OPEN_APPS = "com.ngocnhi.meridian.OPEN_APPS";

    private static final String INFO_TIME = "#time";
    private static final String INFO_BATTERY = "#battery";

    private static final int DOCK_MAX = 5;
    private static final int SCREEN_MAX = 12;
    private static final int ACTION_BASE = 0x7F7F0000;

    // ---------- Giao diện ----------
    private HomeLayout home;
    private PagedLayout screenArea;
    private PagedLayout dock;
    private LinearLayout drawer;
    private EditText search;
    private ListView list;
    private final TextView[] dockButtons = new TextView[DOCK_MAX];
    private final List<TextView> infoViews = new ArrayList<>();

    // ---------- Dữ liệu ----------
    private final List<AppItem> allApps = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private final Map<String, AppItem> appsByKey = new HashMap<>();
    private ArrayAdapter<AppItem> adapter;

    private PageSet screens;   // các trang màn hình phía trên
    private PageSet docks;     // các trang thanh dưới
    private final String[] dockKeysOnScreen = new String[DOCK_MAX];

    private final Map<String, List<QuickAction>> shortcutCache = new HashMap<>();

    // ---------- Thư mục, chọn nhiều, nhập bố cục ----------
    public static final String ACTION_IMPORT_DONE = "com.ngocnhi.meridian.IMPORT_DONE";
    public static final String ACTION_OPEN_NOTIFS = "com.ngocnhi.meridian.OPEN_NOTIFS";
    private static final String FOLDER_PREFIX = "#f:";
    /** Ô trống trong lưới (giữ chỗ để mỗi ô có vị trí cố định). */
    static final String EMPTY = "_";
    private final Map<String, Folder> folders = new java.util.LinkedHashMap<>();
    private final Set<String> selected = new java.util.LinkedHashSet<>();
    private boolean selectMode = false;
    private String openFolderId = null;   // khác null: danh sách đang hiện nội dung một thư mục
    private TextView drawerTitle;

    static class Folder {
        String id;
        String name;
        final List<String> items = new ArrayList<>();
    }

    private SharedPreferences prefs;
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
        String shortcutId;   // lối tắt ghim ra màn hình chính (ví dụ từ Chrome, Zalo)

        @Override
        public String toString() {
            if (isSettingsEntry) return label;
            return favorite ? label + ", yêu thích" : label;
        }
    }

    static class QuickAction {
        final String label;
        final Runnable run;
        QuickAction(String label, Runnable run) {
            this.label = label;
            this.run = run;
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
            for (String p : saved.split("\\|", -1)) {
                List<String> page = new ArrayList<>();
                if (p.length() > 0) {
                    for (String k : p.split(",")) {
                        if (k.length() > 0 && page.size() < max) page.add(k);
                    }
                }
                pages.add(page);
            }
            if (pages.isEmpty()) pages.add(new ArrayList<String>());
            String[] n = prefs.getString(keyNames, "").split("\\|", -1);
            for (int i = 0; i < pages.size(); i++) names.add(i < n.length ? n[i] : "");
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
            info.setScrollable(true);
            info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        }

        @Override
        public boolean performAccessibilityAction(int action, Bundle args) {
            if (listener != null) {
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    listener.nextPage();
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    listener.prevPage();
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
        MeridianInit.installCrashHandler(getApplicationContext());
        origTitle = String.valueOf(getTitle());
        try {
            setupUi();
        } catch (Throwable t) {
            showError(t);
            return;
        }
        // Lần trước ứng dụng bị lỗi: mời người dùng sao chép lỗi
        final String crash = getSharedPreferences(MeridianInit.PREFS, MODE_PRIVATE)
                .getString(MeridianInit.KEY_CRASH, null);
        final SharedPreferences cp = getSharedPreferences(MeridianInit.PREFS, MODE_PRIVATE);
        if (crash != null && !cp.getBoolean(MeridianInit.KEY_CRASH + "_notified", false)) {
            cp.edit().putBoolean(MeridianInit.KEY_CRASH + "_notified", true).apply(); // chỉ hỏi một lần
            home.postDelayed(new Runnable() {
                public void run() { showCrashDialog(crash, true); }
            }, 1200);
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
        MeridianInit.saveCrash(this, t);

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
        screens = new PageSet("screen", "screen_names", "Màn hình ", screenCap());
        docks = new PageSet("dock", "dock_names", "Trang ", DOCK_MAX);

        FrameLayout frame = new LauncherFrame(this);

        // ================= MÀN HÌNH CHÍNH =================
        home = new HomeLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(24, 24, 24, 8);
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
                    else launchApp(a);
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
        };
        home.addView(dock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        frame.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ================= DANH SÁCH ỨNG DỤNG (ẩn sẵn) =================
        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setPadding(24, 24, 24, 8);
        drawer.setBackgroundColor(0xFF000000);
        drawer.setClickable(true);

        drawerTitle = new TextView(this);
        drawerTitle.setTextSize(22);
        drawerTitle.setFocusable(true);
        drawerTitle.setPadding(8, 8, 8, 16);
        drawerTitle.setVisibility(View.GONE);
        drawer.addView(drawerTitle);

        search = new EditText(this);
        search.setHint("Tìm ứng dụng");
        search.setSingleLine(true);
        search.setTextSize(20);
        drawer.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        list = new ListView(this);
        adapter = new ArrayAdapter<AppItem>(this, android.R.layout.simple_list_item_1, shown) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextSize(22);
                tv.setMinHeight(120);
                final AppItem item = shown.get(position);
                if (item.isSettingsEntry) {
                    tv.setAccessibilityDelegate(null);
                } else {
                    tv.setText(labelFor(item));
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
        drawer.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        drawer.setVisibility(View.GONE);
        frame.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildNotifPanel(frame);
        setContentView(frame);

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                AppItem item = shown.get(pos);
                if (item.isSettingsEntry) showLauncherSettings();
                else if (selectMode) toggleSelect(item);
                else launchApp(item);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                final AppItem item = shown.get(pos);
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
        });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                applyFilter();
                if (s.length() > 0) {
                    int count = shown.size();
                    search.announceForAccessibility(count == 0
                            ? "Không tìm thấy ứng dụng" : "Tìm thấy " + count + " ứng dụng");
                }
            }
        });

        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerReceiver(timeReceiver, new IntentFilter(Intent.ACTION_TIME_TICK));
        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addDataScheme("package");
        registerReceiver(packageReceiver, pkgFilter);

        loadApps();
        loadFolders();
        addPinnedShortcutItems(); // lối tắt nằm trong thư mục
        MeridianNotificationService.listener = new MeridianNotificationService.Listener() {
            public void onCountsChanged() {
                runOnUiThread(new Runnable() {
                    public void run() {
                        shortcutCache.clear(); // thứ tự "chưa đọc" của lối tắt thay đổi theo thông báo
                        updateSelectionTexts();
                        if (notifPanelOpen()) refreshNotifications();
                    }
                });
            }
        };
        screens.load(new ArrayList<String>(), prefs.getString("screen_name", ""));
        docks.load(defaultDockPage(), "");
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
        if (getIntent() != null && ACTION_IMPORT_DONE.equals(getIntent().getAction())) {
            home.postDelayed(new Runnable() {
                public void run() { applyImport(); }
            }, 800);
        }
    }

    void onResume() {
        if (home == null || screens == null) return;
        shortcutCache.clear();
        placePendingItems();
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
        if (drawer.getVisibility() != View.VISIBLE && !notifPanelOpen()) {
            restoreFocusPage();
            restorePending = true;
        }
        // Đã đặt tên trang hoặc lời chào: bỏ tên cửa sổ "Meridian Launcher" để không đọc lặp.
        // Câu chào được ghép vào mục nhận tiêu điểm, nên trình đọc nào cũng đọc đúng thứ tự.
        String phrase = homePhrase();
        setTitle(phrase.length() > 0 ? "\u200B" : origTitle);
    }

    void onPause() {
        restorePhraseViews();
    }

    public void onWindowFocusChanged(boolean hasFocus) {
        if (!hasFocus || !restorePending || home == null) return;
        restorePending = false;
        home.postDelayed(new Runnable() {
            public void run() {
                if (drawer.getVisibility() == View.VISIBLE || notifPanelOpen()) return;
                if (reviewPendingRecording()) return;
                String phrase = homePhrase();
                View v = rememberedView();
                if (v == null && phrase.length() > 0) v = firstHomeView();
                if (v == null) return;
                if (phrase.length() > 0) focusWithPhrase(v, phrase);
                else focus(v);
            }
        }, 400);
    }

    private View firstHomeView() {
        if (qrView != null && "top".equals(prefs.getString("qr_pos", "top"))) return qrView;
        if (!screenCells.isEmpty()) return screenCells.get(0);
        return dockButtons[0];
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
    private String lastFocus = null;
    private boolean restorePending = false;
    private String origTitle = "Meridian Launcher";
    private static final String QR_TAG = "__meridian_qr__";

    private void rememberFocus(View v) {
        if (v == null || drawer == null || drawer.getVisibility() == View.VISIBLE || notifPanelOpen()) return;
        if (isMoving() || selectMode) return;
        Object tag = v.getTag();
        if (tag instanceof String && ((String) tag).startsWith(QR_TAG)) {
            lastFocus = "q|" + screens.current + "|" + ((String) tag).substring(QR_TAG.length());
            return;
        }
        if (screenCells.contains(v) && tag instanceof String) {
            lastFocus = "s|" + screens.current + "|" + tag;
            return;
        }
        for (int i = 0; i < dockButtons.length; i++) {
            if (dockButtons[i] == v && dockKeysOnScreen[i] != null) {
                lastFocus = "d|" + docks.current + "|" + dockKeysOnScreen[i];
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
                lastFocus = null;
                return;
            }
            if (p != screens.current) {
                screens.current = p;
                renderScreen();
            }
        } else if ("d".equals(f[0])) {
            if (p < 0 || p >= docks.pages.size() || !docks.pages.get(p).contains(f[2])) {
                lastFocus = null;
                return;
            }
            if (p != docks.current) {
                docks.current = p;
                renderDock();
            }
        }
    }

    private View rememberedView() {
        if (lastFocus == null) return null;
        String[] f = lastFocus.split("\\|", 3);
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

    /** Một mục bật/tắt: đọc trạng thái hiện tại, chạm đúp để đổi, rồi mở lại menu. */
    private QuickAction toggleItem(final String key, final boolean def, final String name) {
        final boolean on = prefOn(key, def);
        return new QuickAction(name + ": đang " + (on ? "bật" : "tắt") + ". Chạm đúp để " + (on ? "tắt" : "bật"),
                new Runnable() {
                    public void run() {
                        prefs.edit().putBoolean(key, !on).apply();
                        say(name + ": đã " + (on ? "tắt" : "bật"));
                        home.postDelayed(new Runnable() {
                            public void run() { showFloatingKeysSettings(); }
                        }, 700);
                    }
                });
    }

    private void showFloatingKeysSettings() {
        final List<QuickAction> acts = new ArrayList<>();
        boolean svcOn = MeridianKeysService.instance != null;
        acts.add(new QuickAction(svcOn ? "Dịch vụ Meridian phím nổi: đang chạy"
                : "Dịch vụ Meridian phím nổi: đang tắt. Chạm đúp để mở Trợ năng và bật", new Runnable() {
            public void run() {
                say("Trong Trợ năng, chọn Ứng dụng đã cài đặt, rồi chọn Meridian phím nổi.");
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        }));

        // Phím âm lượng và nguồn
        acts.add(toggleItem("keys_side_enabled", true, "Phím âm lượng và nguồn nổi"));
        if (prefOn("keys_side_enabled", true)) {
            final boolean classic = !"instant".equals(prefs.getString("side_mode", "classic"));
            acts.add(new QuickAction("Cách bấm phím âm lượng và nguồn: " + (classic
                    ? "như trước, giữ để kích hoạt" : "nhấc tay là chạy ngay, giữ 0,8 giây là chức năng phụ")
                    + ". Chạm đúp để đổi", new Runnable() {
                public void run() {
                    prefs.edit().putString("side_mode", classic ? "instant" : "classic").apply();
                    say(classic ? "Đã đổi: nhấc tay là chạy ngay, giữ 0,8 giây là chức năng phụ"
                            : "Đã đổi về như trước: giữ để kích hoạt");
                    home.postDelayed(new Runnable() {
                        public void run() { showFloatingKeysSettings(); }
                    }, 900);
                }
            }));
            final String streamMode = prefs.getString("keys_stream", "auto");
            acts.add(new QuickAction("Phím âm lượng nổi chỉnh: " + streamLabel(streamMode) + ". Chạm đúp để đổi",
                    new Runnable() {
                        public void run() { chooseKeysStream(); }
                    }));
            final float off = prefs.getFloat("keys_offset_mm", 0f);
            acts.add(new QuickAction("Dời phím âm lượng và nguồn lên 2 mi li mét", new Runnable() {
                public void run() { setKeysOffset(off - 2f); }
            }));
            acts.add(new QuickAction("Dời phím âm lượng và nguồn xuống 2 mi li mét", new Runnable() {
                public void run() { setKeysOffset(off + 2f); }
            }));
            if (off != 0f) {
                acts.add(new QuickAction("Đặt lại phím âm lượng và nguồn theo chuẩn Galaxy S26", new Runnable() {
                    public void run() { setKeysOffset(0f); }
                }));
            }
        }

        // Phím điều hướng
        acts.add(toggleItem("nav_enabled", false, "Ba phím điều hướng nổi"));
        if (prefOn("nav_enabled", false)) {
            acts.add(toggleItem("nav_hide_keyboard", true, "Tự ẩn phím điều hướng khi bàn phím hiện"));
            acts.add(toggleItem("nav_a11y_key", false, "Phím trình đọc màn hình cùng hàng phím điều hướng"));
            if (prefOn("nav_a11y_key", false)) {
                final boolean aLeft = prefOn("nav_a11y_left", false);
                acts.add(new QuickAction("Vị trí phím trình đọc màn hình: " + (aLeft ? "đầu hàng, bên trái" : "cuối hàng, bên phải")
                        + ". Chạm đúp để đổi", new Runnable() {
                    public void run() {
                        prefs.edit().putBoolean("nav_a11y_left", !aLeft).apply();
                        say(!aLeft ? "Phím trình đọc ở bên trái" : "Phím trình đọc ở bên phải");
                        home.postDelayed(new Runnable() {
                            public void run() { showFloatingKeysSettings(); }
                        }, 900);
                    }
                }));
                String tgt = prefs.getString("nav_a11y_target", "");
                boolean granted = MeridianKeysService.canWriteSecure(this);
                String how;
                if (tgt.length() > 0 && granted) how = "bật tắt thẳng " + a11yLabel(tgt);
                else if (tgt.length() > 0) how = a11yLabel(tgt) + ", nhưng chưa cấp quyền nên đang dùng phím tắt hỗ trợ tiếp cận của hệ thống";
                else how = "dùng phím tắt hỗ trợ tiếp cận của hệ thống";
                acts.add(new QuickAction("Phím trình đọc màn hình: " + how + ". Chạm đúp để chọn trình đọc",
                        new Runnable() {
                            public void run() { chooseScreenReader(); }
                        }));
                if (!granted) {
                    acts.add(new QuickAction("Cách cấp quyền để bật tắt thẳng trình đọc màn hình. Chạm đúp để sao chép lệnh",
                            new Runnable() {
                                public void run() {
                                    try {
                                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                                getSystemService(Context.CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Lệnh cấp quyền",
                                                "adb shell pm grant " + getPackageName()
                                                        + " android.permission.WRITE_SECURE_SETTINGS"));
                                    } catch (Exception ignored) {
                                    }
                                    say("Đã sao chép lệnh cấp quyền. Chạy lệnh này một lần bằng máy tính qua cáp hoặc gỡ lỗi không dây");
                                }
                            }));
                }
            }
            final boolean navTouchMode = "touch".equals(prefs.getString("nav_mode", "lift"));
            acts.add(new QuickAction("Cách bấm phím điều hướng: " + (navTouchMode
                    ? "chạm là chạy ngay" : "nhấc tay là chạy, giữ 0,8 giây là chức năng phụ")
                    + ". Chạm đúp để đổi", new Runnable() {
                public void run() {
                    prefs.edit().putString("nav_mode", navTouchMode ? "lift" : "touch").apply();
                    say(navTouchMode ? "Đã đổi: nhấc tay là chạy, giữ 0,8 giây là chức năng phụ"
                            : "Đã đổi: chạm là chạy ngay");
                    home.postDelayed(new Runnable() {
                        public void run() { showFloatingKeysSettings(); }
                    }, 900);
                }
            }));
            final boolean rev = prefOn("nav_reversed", false);
            acts.add(new QuickAction("Thứ tự phím: " + (rev ? "Quay lại, Màn hình chính, Gần đây"
                    : "Gần đây, Màn hình chính, Quay lại") + ". Chạm đúp để đảo", new Runnable() {
                public void run() {
                    prefs.edit().putBoolean("nav_reversed", !rev).apply();
                    say("Thứ tự mới: " + (!rev ? "Quay lại, Màn hình chính, Gần đây" : "Gần đây, Màn hình chính, Quay lại"));
                }
            }));
            final float nUp = prefs.getFloat("nav_offset_mm", 0f);
            acts.add(new QuickAction("Dời phím điều hướng lên 2 mi li mét", new Runnable() {
                public void run() { setNavOffset(nUp + 2f); }
            }));
            if (nUp > 0f) {
                acts.add(new QuickAction("Dời phím điều hướng xuống 2 mi li mét", new Runnable() {
                    public void run() { setNavOffset(nUp - 2f); }
                }));
            }
            final float nH = prefs.getFloat("nav_height_mm", 9f);
            acts.add(new QuickAction("Chiều cao phím điều hướng: " + Math.round(nH) + " mi li mét. Chạm đúp để đổi",
                    new Runnable() {
                        public void run() {
                            List<QuickAction> hs = new ArrayList<>();
                            for (final int mmv : new int[]{6, 8, 9, 10, 12, 14}) {
                                hs.add(new QuickAction(mmv + " mi li mét", new Runnable() {
                                    public void run() {
                                        prefs.edit().putFloat("nav_height_mm", mmv).apply();
                                        say("Phím điều hướng cao " + mmv + " mi li mét");
                                    }
                                }));
                            }
                            showActionDialog("Chiều cao phím điều hướng", hs);
                        }
                    }));
        }
        // Hãng điện thoại: quyết định tên nút Cài đặt nhanh và các chức năng riêng
        final String brandPref = prefs.getString("phone_brand", "auto");
        final String brandNow = MeridianKeysService.brandOf(prefs);
        acts.add(new QuickAction("Hãng điện thoại: " + MeridianKeysService.brandName(brandNow)
                + ("auto".equals(brandPref) ? ", tự nhận" : ", tự chọn") + ". Chạm đúp để đổi", new Runnable() {
            public void run() { chooseBrand(); }
        }));
        // Chức năng khi giữ của từng phím
        List<String> keyIds = new ArrayList<>();
        final boolean classicMode = !"instant".equals(prefs.getString("side_mode", "classic"));
        if (prefOn("keys_side_enabled", true)) {
            if (!classicMode) {
                // Cách bấm cũ: phím âm lượng giữ là chỉnh liên tục, không có chức năng phụ
                keyIds.add("vol_up");
                keyIds.add("vol_down");
            }
            keyIds.add("power");
        }
        if (prefOn("nav_enabled", false) && !"touch".equals(prefs.getString("nav_mode", "lift"))) {
            // Chạm là chạy ngay thì phím điều hướng không có chức năng phụ
            keyIds.add("recents");
            keyIds.add("home");
            keyIds.add("back");
        }
        if (prefOn("nav_enabled", false) && prefOn("nav_a11y_key", false)) keyIds.add("a11y");
        for (final String kid : keyIds) {
            String holdText = ("power".equals(kid) && classicMode) ? "Giữ phím Nguồn 3 giây: " : "Giữ phím " + MeridianKeysService.keyName(kid) + ": ";
            acts.add(new QuickAction(holdText + fnLabel(fnOf(kid))
                    + ". Chạm đúp để chọn chức năng", new Runnable() {
                public void run() { chooseHoldFunction(kid); }
            }));
        }
        if (!svcOn && (prefOn("nav_enabled", false) || prefOn("keys_side_enabled", true))) {
            say("Lưu ý: cần bật dịch vụ Meridian phím nổi trong Trợ năng thì phím mới hiện.");
        }
        showActionDialog("Phím nổi", acts);
    }

    private String fnOf(String keyId) {
        return prefs.getString("fn_" + keyId, MeridianKeysService.defaultFn(keyId));
    }

    /** Tên đọc lên của một chức năng. */
    private String fnLabel(String fn) {
        if (fn.startsWith("app:")) return "mở " + appLabelOf(fn.substring(4));
        String n = MeridianKeysService.fnDisplayName(fn, MeridianKeysService.brandOf(prefs));
        if (n.equals(fn)) return fn;
        return n.substring(0, 1).toLowerCase(new Locale("vi")) + n.substring(1);
    }

    /** Chọn chức năng khi giữ cho một phím: danh sách chức năng hệ thống, hoặc mở một ứng dụng. */
    private void chooseHoldFunction(final String keyId) {
        final String cur = fnOf(keyId);
        final boolean volKey = "vol_up".equals(keyId) || "vol_down".equals(keyId);
        List<QuickAction> acts = new ArrayList<>();
        final String brand = MeridianKeysService.brandOf(prefs);
        for (int i = 0; i < MeridianKeysService.FN_IDS.length; i++) {
            final String fn = MeridianKeysService.FN_IDS[i];
            if ("vol_repeat".equals(fn) && !volKey) continue; // chỉ phím âm lượng mới chỉnh liên tục
            if (!MeridianKeysService.fnAvailable(fn, brand)) continue; // chức năng riêng của hãng khác
            acts.add(new QuickAction(MeridianKeysService.fnDisplayName(fn, brand) + (fn.equals(cur) ? ", đang dùng" : ""),
                    new Runnable() {
                        public void run() { setHoldFunction(keyId, fn); }
                    }));
        }
        acts.add(new QuickAction("Mở một ứng dụng" + (cur.startsWith("app:") ? ", đang dùng: " + appLabelOf(cur.substring(4)) : ""),
                new Runnable() {
                    public void run() {
                        List<QuickAction> apps = new ArrayList<>();
                        for (final AppItem a : allApps) {
                            apps.add(new QuickAction(a.label, new Runnable() {
                                public void run() { setHoldFunction(keyId, "app:" + a.packageName); }
                            }));
                        }
                        showActionDialog("Chọn ứng dụng mở khi giữ phím " + MeridianKeysService.keyName(keyId), apps);
                    }
                }));
        showActionDialog("Giữ phím " + MeridianKeysService.keyName(keyId) + " để làm gì?", acts);
    }

    /** Tên một dịch vụ trợ năng (trình đọc màn hình). */
    private String a11yLabel(String comp) {
        try {
            ComponentName cn = ComponentName.unflattenFromString(comp);
            PackageManager pm = getPackageManager();
            return pm.getServiceInfo(cn, 0).loadLabel(pm).toString();
        } catch (Exception e) {
            return comp;
        }
    }

    /** Chọn trình đọc màn hình mà phím sẽ bật tắt. */
    private void chooseScreenReader() {
        final String cur = prefs.getString("nav_a11y_target", "");
        List<QuickAction> rs = new ArrayList<>();
        rs.add(new QuickAction("Dùng phím tắt hỗ trợ tiếp cận của hệ thống" + (cur.length() == 0 ? ", đang dùng" : ""),
                new Runnable() {
                    public void run() { setScreenReader(""); }
                }));
        try {
            android.view.accessibility.AccessibilityManager am = (android.view.accessibility.AccessibilityManager)
                    getSystemService(Context.ACCESSIBILITY_SERVICE);
            PackageManager pm = getPackageManager();
            for (android.accessibilityservice.AccessibilityServiceInfo info : am.getInstalledAccessibilityServiceList()) {
                android.content.pm.ServiceInfo si = info.getResolveInfo().serviceInfo;
                if (getPackageName().equals(si.packageName)) continue; // không tự tắt chính Meridian
                final String comp = new ComponentName(si.packageName, si.name).flattenToString();
                String label = si.loadLabel(pm).toString();
                rs.add(new QuickAction(label + (comp.equals(cur) ? ", đang dùng" : ""), new Runnable() {
                    public void run() { setScreenReader(comp); }
                }));
            }
        } catch (Exception ignored) {
        }
        showActionDialog("Phím trình đọc màn hình bật tắt", rs);
    }

    private void setScreenReader(String comp) {
        prefs.edit().putString("nav_a11y_target", comp).apply();
        say(comp.length() == 0 ? "Dùng phím tắt hỗ trợ tiếp cận của hệ thống" : "Phím sẽ bật tắt " + a11yLabel(comp));
        home.postDelayed(new Runnable() {
            public void run() { showFloatingKeysSettings(); }
        }, 900);
    }

    /** Sao chép thông tin máy và trạng thái Meridian, để báo lỗi khi Meridian không bị dừng. */
    private void copyReportInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("Meridian Launcher: không có lỗi bị dừng.\n");
        sb.append("Máy: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE).append('\n');
        try {
            sb.append("Phiên bản: ").append(getPackageManager().getPackageInfo(getPackageName(), 0).versionName).append('\n');
        } catch (Exception ignored) {
        }
        sb.append("Dịch vụ phím nổi: ").append(MeridianKeysService.instance != null ? "đang bật" : "đang tắt").append('\n');
        sb.append("Màn hình chính mặc định: ").append(isDefaultHome() ? "Meridian" : "không phải Meridian").append('\n');
        sb.append("Số trang màn hình: ").append(screens.pages.size())
                .append(", trang thanh dưới: ").append(docks.pages.size()).append('\n');
        sb.append("Lời chào: ").append(prefs.getString(KEY_GREETING, "").trim().length() > 0 ? "đã đặt" : "chưa đặt").append('\n');
        sb.append("Mô tả lỗi: (bạn ghi thêm đang làm gì thì gặp lỗi)\n");
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Thông tin Meridian", sb.toString()));
            say("Đã sao chép thông tin máy. Dán vào tin nhắn rồi ghi thêm bạn đang làm gì thì gặp lỗi");
        } catch (Exception e) {
            say("Không sao chép được");
        }
    }

    private boolean isDefaultHome() {
        try {
            Intent h = new Intent(Intent.ACTION_MAIN);
            h.addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /** Chọn hãng điện thoại cho các chức năng bật tắt. */
    private void chooseBrand() {
        final String cur = prefs.getString("phone_brand", "auto");
        List<QuickAction> bs = new ArrayList<>();
        bs.add(new QuickAction("Tự nhận theo máy: " + MeridianKeysService.brandName(MeridianKeysService.detectBrand())
                + ("auto".equals(cur) ? ", đang dùng" : ""), new Runnable() {
            public void run() { setBrand("auto"); }
        }));
        for (int i = 0; i < MeridianKeysService.BRAND_IDS.length; i++) {
            final String b = MeridianKeysService.BRAND_IDS[i];
            bs.add(new QuickAction(MeridianKeysService.BRAND_NAMES[i] + (b.equals(cur) ? ", đang dùng" : ""),
                    new Runnable() {
                        public void run() { setBrand(b); }
                    }));
        }
        showActionDialog("Hãng điện thoại", bs);
    }

    private void setBrand(String b) {
        prefs.edit().putString("phone_brand", b).apply();
        say("Hãng điện thoại: " + MeridianKeysService.brandName(MeridianKeysService.brandOf(prefs)));
        home.postDelayed(new Runnable() {
            public void run() { showFloatingKeysSettings(); }
        }, 900);
    }

    private void setHoldFunction(String keyId, String fn) {
        prefs.edit().putString("fn_" + keyId, fn).apply();
        say("Giữ phím " + MeridianKeysService.keyName(keyId) + ": " + fnLabel(fn));
        home.postDelayed(new Runnable() {
            public void run() { showFloatingKeysSettings(); }
        }, 900);
    }

    private void setNavOffset(float mmv) {
        if (mmv < 0) mmv = 0;
        if (mmv > 60) mmv = 60;
        prefs.edit().putFloat("nav_offset_mm", mmv).apply();
        say(mmv == 0 ? "Phím điều hướng ở sát mép dưới" : "Phím điều hướng cách mép dưới " + Math.round(mmv) + " mi li mét");
    }

    private static String streamLabel(String mode) {
        if ("music".equals(mode)) return "nhạc và sách nói";
        if ("ring".equals(mode)) return "chuông";
        if ("a11y".equals(mode)) return "giọng trình đọc màn hình";
        return "tự động";
    }

    private void chooseKeysStream() {
        final String[] modes = {"auto", "music", "ring", "a11y"};
        final String[] desc = {
                "Tự động: đang gọi thì chỉnh cuộc gọi, đang phát thì chỉnh nhạc, còn lại chỉnh chuông",
                "Luôn chỉnh nhạc và sách nói",
                "Luôn chỉnh chuông",
                "Luôn chỉnh giọng trình đọc màn hình"};
        List<QuickAction> acts = new ArrayList<>();
        String cur = prefs.getString("keys_stream", "auto");
        for (int i = 0; i < modes.length; i++) {
            final String m = modes[i];
            acts.add(new QuickAction(desc[i] + (m.equals(cur) ? ", đang dùng" : ""), new Runnable() {
                public void run() {
                    prefs.edit().putString("keys_stream", m).apply();
                    say("Phím âm lượng nổi sẽ chỉnh " + streamLabel(m));
                }
            }));
        }
        showActionDialog("Phím âm lượng nổi chỉnh loại âm lượng nào?", acts);
    }

    private void setKeysOffset(float mm) {
        if (mm > 40f) mm = 40f;
        if (mm < -30f) mm = -30f;
        prefs.edit().putFloat("keys_offset_mm", mm).apply();
        int v = Math.round(mm);
        say(v == 0 ? "Phím nổi đã về vị trí chuẩn Galaxy S26"
                : (v < 0 ? "Phím nổi đang cao hơn chuẩn " + (-v) + " mi li mét"
                         : "Phím nổi đang thấp hơn chuẩn " + v + " mi li mét"));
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
        MeridianNotificationService.listener = null;
        try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(timeReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) {}
    }

    public void onBackPressed() {
        if (drawer == null) return;
        if (isMoving()) {
            cancelMove(true);
            return;
        }
        if (notifPanelOpen()) {
            closeNotifications(true);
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
        if (home == null || screens == null) return;
        if (intent != null && ACTION_OPEN_APPS.equals(intent.getAction())) {
            openDrawer();
            return;
        }
        if (intent != null && ACTION_OPEN_NOTIFS.equals(intent.getAction())) {
            openNotifications();
            return;
        }
        if (intent != null && ACTION_IMPORT_DONE.equals(intent.getAction())) {
            closeDrawer(false);
            home.postDelayed(new Runnable() {
                public void run() { applyImport(); }
            }, 800);
            return;
        }
        closeDrawer(false);
        closeNotifications(false);
        cancelMove(false);
        if (selectMode) exitSelect(false);
        screens.current = 0; // nhấn Home: về trang 1 của cả hai vùng
        docks.current = 0;
        renderScreen();
        renderDock();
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

    private String infoText(String key) {
        return INFO_TIME.equals(key) ? timeText() : batteryText();
    }

    private String infoName(String key) {
        return INFO_TIME.equals(key) ? "Giờ và ngày" : "Pin";
    }

    /** Cập nhật chữ tại chỗ, không dựng lại màn hình (giữ nguyên tiêu điểm). */
    private void refreshInfoViews() {
        for (TextView tv : infoViews) {
            Object k = tv.getTag();
            if (k instanceof String) tv.setText(infoText((String) k));
        }
    }

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            batteryLevel = level >= 0 ? level * 100 / scale : -1;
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

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            shortcutCache.clear();
            if (Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())
                    && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                    && prefs.getBoolean("auto_add_new", true) && i.getData() != null) {
                String pkg = i.getData().getSchemeSpecificPart();
                Intent li = new Intent(Intent.ACTION_MAIN);
                li.addCategory(Intent.CATEGORY_LAUNCHER);
                li.setPackage(pkg);
                List<ResolveInfo> ris = getPackageManager().queryIntentActivities(li, 0);
                if (ris != null && !ris.isEmpty() && !pkg.equals(getPackageName())) {
                    addPending(LauncherActivity.this,
                            new ComponentName(pkg, ris.get(0).activityInfo.name).flattenToString());
                }
            }
            loadApps();
            renderScreen();
            renderDock();
            placePendingItems();
        }
    };

    // =====================================================================
    //  DANH SÁCH ỨNG DỤNG
    // =====================================================================

    private void loadApps() {
        Set<String> favs = prefs.getStringSet(KEY_FAV, new HashSet<String>());
        Set<String> hidden = prefs.getStringSet(KEY_HIDDEN, new HashSet<String>());

        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm = getPackageManager();
        List<ResolveInfo> infos = pm.queryIntentActivities(main, 0);

        allApps.clear();
        appsByKey.clear();
        for (ResolveInfo ri : infos) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            AppItem a = new AppItem();
            a.origLabel = ri.loadLabel(pm).toString();
            String custom = prefs.getString(KEY_NAME_PREFIX + pkg, null);
            a.label = (custom != null && custom.length() > 0) ? custom : a.origLabel;
            a.packageName = pkg;
            a.className = ri.activityInfo.name;
            a.key = new ComponentName(pkg, a.className).flattenToString();
            a.favorite = favs.contains(pkg);
            appsByKey.put(a.key, a);
            if (!hidden.contains(pkg)) allApps.add(a);
        }
        addPinnedShortcutItems();

        final Collator collator = Collator.getInstance(new Locale("vi", "VN"));
        Collections.sort(allApps, new Comparator<AppItem>() {
            public int compare(AppItem x, AppItem y) {
                if (x.favorite != y.favorite) return x.favorite ? -1 : 1;
                return collator.compare(x.label, y.label);
            }
        });
        applyFilter();
    }

    private void applyFilter() {
        shown.clear();
        if (openFolderId != null) {
            Folder f = folders.get(openFolderId);
            if (f != null) {
                for (String k : f.items) {
                    AppItem a = appsByKey.get(k);
                    if (a != null) shown.add(a);
                }
            }
            adapter.notifyDataSetChanged();
            return;
        }
        String q = normalize(search.getText().toString().trim());
        for (AppItem a : allApps) {
            if (q.isEmpty() || normalize(a.label).contains(q) || normalize(a.origLabel).contains(q)) {
                shown.add(a);
            }
        }
        if (q.isEmpty()) {
            AppItem s = new AppItem();
            s.label = "Cài đặt Meridian Launcher";
            s.isSettingsEntry = true;
            shown.add(s);
        }
        adapter.notifyDataSetChanged();
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        n = n.replaceAll("\\p{M}", "");
        return n.replace('đ', 'd');
    }

    private void launchApp(AppItem a) {
        if (a.shortcutId != null) {
            launchPinnedShortcut(a);
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(a.packageName, a.className);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
            if (drawer.getVisibility() == View.VISIBLE) {
                drawer.postDelayed(new Runnable() {
                    public void run() { closeDrawer(false); }
                }, 400);
            }
        } catch (Exception e) {
            say("Không mở được " + a.label);
        }
    }

    private void openDrawer() {
        if (drawer == null) return;
        if (drawer.getVisibility() == View.VISIBLE && openFolderId == null) return;
        openFolderId = null;
        drawerTitle.setVisibility(View.GONE);
        search.setVisibility(View.VISIBLE);
        search.setText("");
        applyFilter();
        list.setSelection(0);
        drawer.setVisibility(View.VISIBLE);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        say("Danh sách ứng dụng, " + allApps.size() + " ứng dụng");
        list.postDelayed(new Runnable() {
            public void run() {
                View firstItem = list.getChildAt(0);
                focus(firstItem != null ? firstItem : search);
            }
        }, 150);
    }

    private void closeDrawer(boolean announce) {
        if (drawer == null || drawer.getVisibility() != View.VISIBLE) return;
        drawer.setVisibility(View.GONE);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        openFolderId = null;
        drawerTitle.setVisibility(View.GONE);
        search.setVisibility(View.VISIBLE);
        if (search.getText().length() > 0) search.setText("");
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
            final boolean isInfo = INFO_TIME.equals(key) || INFO_BATTERY.equals(key);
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
                        refreshInfoViews();
                        say(infoText(key));
                    } else if (isFolder) {
                        openFolder(folder.id);
                    } else if (selectMode) {
                        toggleSelect(a);
                    } else {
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
        if (!gridMode()) compactScreens();
        int added = reflowScreens();
        renderScreen();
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
            say("Màn hình chỉ có 1 trang. Thêm trang trong Cài đặt Meridian Launcher.");
            return;
        }
        screens.current = (screens.current + delta + n) % n;
        renderScreen();
        StringBuilder sb = new StringBuilder(screens.title());
        for (String key : screens.page()) {
            if (INFO_TIME.equals(key) || INFO_BATTERY.equals(key)) sb.append(", ").append(infoName(key));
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
                Intent li = pm.getLaunchIntentForPackage(pkg);
                if (li == null || li.getComponent() == null) continue;
                String key = li.getComponent().flattenToString();
                if (!page.contains(key) && page.size() < DOCK_MAX) page.add(key);
            } catch (Exception ignored) {}
        }
        return page;
    }

    private void renderDock() {
        if (dock == null) return;
        int slot = 0;
        for (String key : docks.page()) {
            AppItem a = appsByKey.get(key);
            if (a == null || slot >= DOCK_MAX) continue;
            dockKeysOnScreen[slot] = key;
            dockButtons[slot].setText(labelFor(a));
            dockButtons[slot].setVisibility(View.VISIBLE);
            slot++;
        }
        if (isMoving() && slot < DOCK_MAX && (slot < docks.max || docks.page().contains(moveKey))
                && !docks.page().contains(moveKey)) {
            // Đang di chuyển: thêm 1 ô "cuối thanh dưới" để đặt vào
            dockKeysOnScreen[slot] = null;
            dockButtons[slot].setText("Cuối thanh dưới, vị trí " + (slot + 1));
            dockButtons[slot].setVisibility(View.VISIBLE);
            slot++;
        }
        if (slot == 0) {
            // Trang trống: giữ 1 ô để còn mở được Thao tác.
            dockKeysOnScreen[0] = null;
            dockButtons[0].setText(docks.title() + ", trống");
            dockButtons[0].setVisibility(View.VISIBLE);
            slot = 1;
        }
        for (int i = slot; i < DOCK_MAX; i++) {
            dockKeysOnScreen[i] = null;
            dockButtons[i].setText("");
            dockButtons[i].setVisibility(View.GONE);
        }
    }

    private void changeDockPage(int delta) {
        int n = docks.pages.size();
        if (n <= 1) {
            say("Thanh dưới chỉ có 1 trang. Thêm trang trong Cài đặt Meridian Launcher.");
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
        focusLater(dockButtons[0]);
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
        page.add(a.key);
        docks.save();
        renderDock();
        return true;
    }

    private void removeFromDock(AppItem a) {
        docks.page().remove(a.key);
        docks.save();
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

    private int folderAppCount(Folder f) {
        int n = 0;
        for (String k : f.items) if (appsByKey.get(k) != null) n++;
        return n;
    }

    private String folderLabel(Folder f) {
        int notif = 0;
        for (String k : f.items) {
            AppItem a = appsByKey.get(k);
            if (a != null) notif += notifCount(a.packageName);
        }
        return f.name + ", thư mục, " + folderAppCount(f) + " ứng dụng"
                + (notif > 0 ? ", có " + notif + " thông báo" : "");
    }

    private void openFolder(String id) {
        Folder f = folders.get(id);
        if (f == null) return;
        openFolderId = id;
        drawerTitle.setText("Thư mục " + f.name + ", " + folderAppCount(f) + " ứng dụng");
        drawerTitle.setVisibility(View.VISIBLE);
        search.setVisibility(View.GONE);
        applyFilter();
        list.setSelection(0);
        drawer.setVisibility(View.VISIBLE);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        say(drawerTitle.getText().toString());
        list.postDelayed(new Runnable() {
            public void run() {
                View firstItem = list.getChildAt(0);
                focus(firstItem != null ? firstItem : drawerTitle);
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
        if (!layoutLocked()) acts.add(moveAction(key, SRC_SCREEN, "Di chuyển thư mục"));
        final Folder f = folders.get(key.substring(FOLDER_PREFIX.length()));
        if (f == null) return commonActions();
        if (selectMode && !selected.isEmpty()) {
            acts.add(new QuickAction("Đưa " + selected.size() + " mục đã chọn vào thư mục này", new Runnable() {
                public void run() { moveSelectedToFolder(f.id); }
            }));
        }
        acts.add(new QuickAction("Mở thư mục", new Runnable() {
            public void run() { openFolder(f.id); }
        }));
        acts.add(new QuickAction("Đổi tên thư mục", new Runnable() {
            public void run() { showFolderRenameDialog(f); }
        }));
        acts.add(new QuickAction("Đưa lên một bậc", new Runnable() {
            public void run() { moveInScreen(key, -1); }
        }));
        acts.add(new QuickAction("Đưa xuống một bậc", new Runnable() {
            public void run() { moveInScreen(key, +1); }
        }));
        acts.add(new QuickAction("Xoá thư mục, ứng dụng không bị gỡ", new Runnable() {
            public void run() {
                for (List<String> page : screens.pages) removeFromScreenPage(page, key);
                folders.remove(f.id);
                screens.save();
                saveFolders();
                renderScreen();
                say("Đã xoá thư mục " + f.name + ". Các ứng dụng vẫn còn trong danh sách ứng dụng.");
                focusFirstOnHome();
            }
        }));
        acts.add(new QuickAction("Trang màn hình tiếp theo", new Runnable() {
            public void run() { changeScreenPage(+1); }
        }));
        acts.add(new QuickAction("Trang màn hình trước", new Runnable() {
            public void run() { changeScreenPage(-1); }
        }));
        if (selectMode) {
            acts.add(new QuickAction("Thoát chế độ chọn", new Runnable() {
                public void run() { exitSelect(true); }
            }));
        }
        acts.addAll(commonActions());
        return acts;
    }

    /** Ứng dụng bên trong một thư mục đang mở. */
    private List<QuickAction> actionsForFolderItem(final AppItem a) {
        if (selectMode) return selectionActions(a);
        final Folder f = folders.get(openFolderId);
        List<QuickAction> acts = new ArrayList<>(appShortcuts(a));
        if (!layoutLocked()) {
            acts.add(new QuickAction(screens.pages.size() > 1
                    ? "Di chuyển ra màn hình chính, chọn trang rồi chọn vị trí"
                    : "Di chuyển ra màn hình chính", new Runnable() {
                public void run() { moveFromListToPage(a.key, SRC_FOLDER); }
            }));
        }
        acts.add(startSelectAction(a));
        if (f != null) {
            acts.add(new QuickAction("Bỏ khỏi thư mục", new Runnable() {
                public void run() {
                    f.items.remove(a.key);
                    saveFolders();
                    applyFilter();
                    renderScreen();
                    say("Đã bỏ " + a.label + " khỏi thư mục " + f.name);
                }
            }));
            acts.add(new QuickAction("Chuyển ra " + screens.title(), new Runnable() {
                public void run() {
                    if (screens.isFull()) {
                        say(screens.title() + " đã đủ " + screens.max + " mục.");
                        return;
                    }
                    f.items.remove(a.key);
                    placeInScreen(screens.page(), a.key);
                    saveFolders();
                    screens.save();
                    applyFilter();
                    renderScreen();
                    say("Đã chuyển " + a.label + " ra " + screens.title());
                }
            }));
            acts.add(new QuickAction("Đưa lên một bậc", new Runnable() {
                public void run() { moveInFolder(f, a, -1); }
            }));
            acts.add(new QuickAction("Đưa xuống một bậc", new Runnable() {
                public void run() { moveInFolder(f, a, +1); }
            }));
        }
        acts.addAll(systemActions(a));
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
        int n = notifCount(a.packageName);
        if (n > 0) sb.append(" có ").append(n).append(" thông báo");
        if (a.favorite) sb.append(", yêu thích");
        if (selectMode && selected.contains(a.key)) sb.append(", đã chọn");
        return sb.toString();
    }

    /** Số thông báo chưa đọc của một ứng dụng (cần bật quyền Truy cập thông báo). */
    private static int notifCount(String pkg) {
        Integer n = MeridianNotificationService.counts.get(pkg);
        return n == null ? 0 : n;
    }

    private boolean notificationAccessOn() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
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
        say("Chế độ chọn nhiều. " + (first != null ? "Đã chọn " + first.label + ". " : "")
                + "Chạm đúp vào mục khác để chọn hoặc bỏ chọn. Mở menu Thao tác để đưa các mục đã chọn đi.");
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
            acts.add(new QuickAction("Gỡ cài đặt " + n + " ứng dụng", new Runnable() {
                public void run() { confirmUninstallSelected(); }
            }));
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
        for (List<String> page : docks.pages) page.remove(key);
        for (Folder f : folders.values()) f.items.remove(key);
    }

    private void afterBulkMove(String message) {
        screens.save();
        docks.save();
        saveFolders();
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
            if (a != null) hidden.add(a.packageName);
        }
        prefs.edit().putStringSet(KEY_HIDDEN, hidden).apply();
        loadApps();
        afterBulkMove("Đã ẩn " + keys.size() + " ứng dụng khỏi danh sách. Ứng dụng đang ở màn hình chính vẫn giữ nguyên.");
    }

    private void confirmUninstallSelected() {
        final List<String> keys = selectedKeys();
        new AlertDialog.Builder(this)
                .setTitle("Gỡ cài đặt " + keys.size() + " ứng dụng?")
                .setMessage("Android sẽ hỏi xác nhận lần lượt từng ứng dụng. "
                        + "Chọn Gỡ cài đặt hoặc Huỷ cho từng cái, xong cái này sẽ chuyển sang cái tiếp theo.")
                .setPositiveButton("Bắt đầu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        uninstallQueue.clear();
                        for (String k : keys) {
                            AppItem a = appsByKey.get(k);
                            if (a != null && a.shortcutId == null && !uninstallQueue.contains(a.packageName))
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
            if (!already && target.size() >= DOCK_MAX) {
                left++;
                continue;
            }
            removeEverywhere(k);
            target.add(k);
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

    private void startImportFlow() {
        if (MeridianKeysService.instance == null) {
            say("Cần bật dịch vụ Meridian phím nổi trong Trợ năng trước. Dịch vụ này sẽ đọc bố cục màn hình chính cũ.");
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception ignored) {}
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

    private void confirmImport(final ResolveInfo ri) {
        final String label = ri.loadLabel(getPackageManager()).toString();
        new AlertDialog.Builder(this)
                .setTitle("Nhập bố cục từ " + label)
                .setMessage("Meridian sẽ mở " + label + ", tự lật từng trang, mở từng thư mục và ghi lại vị trí "
                        + "các ứng dụng. Việc này mất khoảng 20 giây đến 1 phút. Trong lúc đó, xin đừng chạm vào "
                        + "màn hình. Xong việc, Meridian tự quay lại và đọc kết quả. "
                        + "Các trang màn hình và trang 1 thanh dưới của Meridian sẽ được thay bằng bố cục mới.")
                .setPositiveButton("Bắt đầu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        MeridianKeysService svc = MeridianKeysService.instance;
                        if (svc == null) {
                            say("Dịch vụ Meridian phím nổi đang tắt.");
                            return;
                        }
                        prefs.edit().remove("import_status").remove("import_screens")
                                .remove("import_dock").apply();
                        svc.startImport(ri.activityInfo.packageName);
                        try {
                            Intent i = new Intent(Intent.ACTION_MAIN);
                            i.addCategory(Intent.CATEGORY_HOME);
                            i.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(i);
                        } catch (Exception e) {
                            svc.cancelImport();
                            say("Không mở được " + label);
                        }
                    }
                })
                .setNegativeButton("Huỷ", null)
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

    private void applyImport() {
        String status = prefs.getString("import_status", "");
        if (status.length() == 0) return;
        if (status.startsWith("error:")) {
            say("Nhập bố cục chưa thành công. " + status.substring(6));
            prefs.edit().remove("import_status").apply();
            return;
        }
        String screensRaw = prefs.getString("import_screens", "");
        String dockRaw = prefs.getString("import_dock", "");
        prefs.edit().remove("import_status").remove("import_screens").remove("import_dock").apply();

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
                            if (used.add(a.key)) f.items.add(a.key);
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
        folders.clear();
        folders.putAll(newFolders);
        if (!newPages.isEmpty()) {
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
        say(on ? "Đã khoá bố cục màn hình chính. Không thể kéo các mục cho đến khi mở khoá."
               : "Đã mở khoá bố cục màn hình chính. Có thể kéo để đổi chỗ.");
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
        if (INFO_TIME.equals(key) || INFO_BATTERY.equals(key)) return infoName(key);
        if (key.startsWith(FOLDER_PREFIX)) {
            Folder f = folders.get(key.substring(FOLDER_PREFIX.length()));
            return f != null ? "thư mục " + f.name : "thư mục";
        }
        AppItem a = appsByKey.get(key);
        return a != null ? a.label : "";
    }

    private static boolean hit(View v, float rx, float ry) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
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
            index = same ? page.size() - 1 : page.size();
            desc = "Thanh dưới, " + docks.title() + ", cuối trang, vị trí " + (index + 1);
            for (int j = 0; j < DOCK_MAX; j++) {
                if (!hit(dockButtons[j], rx, ry)) continue;
                String k = dockKeysOnScreen[j];
                if (k == null) {
                    index = 0;
                    desc = "Thanh dưới, " + docks.title() + ", vị trí 1";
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
                        || INFO_TIME.equals(k) || INFO_BATTERY.equals(k)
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
            if (source != null) {
                if (dragSource == SRC_SCREEN) removeFromScreenPage(source, key);
                else source.remove(key);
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
        if (inTarget) {
            int old = target.indexOf(key);
            if (old == idx && (source == null || source == target)) {
                say("Giữ nguyên vị trí " + name);
                return;
            }
            target.remove(old);
        }
        if (source != null && source != target) {
            if (dragSource == SRC_SCREEN) removeFromScreenPage(source, key);
            else source.remove(key);
        }
        if (idx < 0) idx = 0;
        if (idx > target.size()) idx = target.size();
        target.add(idx, key);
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
        boolean occValid = !EMPTY.equals(occ) && (appsByKey.get(occ) != null || INFO_TIME.equals(occ)
                || INFO_BATTERY.equals(occ)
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
            if (source != null && source != page) source.remove(key);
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

    private LinearLayout notifPanel;
    private TextView notifTitle;
    private ListView notifList;
    private ArrayAdapter<NotifItem> notifAdapter;
    private final List<NotifItem> notifItems = new ArrayList<>();

    static class NotifItem {
        android.service.notification.StatusBarNotification sbn; // null: dòng đặc biệt
        String spoken;
        boolean clearAllRow;
        @Override
        public String toString() { return spoken; }
    }

    private void buildNotifPanel(FrameLayout frame) {
        notifPanel = new LinearLayout(this);
        notifPanel.setOrientation(LinearLayout.VERTICAL);
        notifPanel.setPadding(24, 24, 24, 8);
        notifPanel.setBackgroundColor(0xFF000000);
        notifPanel.setClickable(true);

        notifTitle = new TextView(this);
        notifTitle.setTextSize(22);
        notifTitle.setFocusable(true);
        notifTitle.setPadding(8, 8, 8, 16);
        attachActions(notifTitle, new ActionProvider() {
            public List<QuickAction> get() { return notifPanelActions(); }
        });
        notifPanel.addView(notifTitle);

        notifList = new ListView(this);
        notifAdapter = new ArrayAdapter<NotifItem>(this, android.R.layout.simple_list_item_1, notifItems) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextSize(20);
                tv.setMinHeight(120);
                final NotifItem item = notifItems.get(position);
                attachActions(tv, new ActionProvider() {
                    public List<QuickAction> get() {
                        return item.sbn != null ? notifActions(item) : notifPanelActions();
                    }
                });
                return tv;
            }
        };
        notifList.setAdapter(notifAdapter);
        notifList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                NotifItem item = notifItems.get(pos);
                if (item.clearAllRow) clearAllNotifications();
                else if (item.sbn != null) openNotification(item);
            }
        });
        notifList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                NotifItem item = notifItems.get(pos);
                showActionDialog(item.sbn != null ? appLabelOf(item.sbn.getPackageName()) : "Thông báo",
                        item.sbn != null ? notifActions(item) : notifPanelActions());
                return true;
            }
        });
        notifPanel.addView(notifList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        notifPanel.setVisibility(View.GONE);
        frame.addView(notifPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private boolean notifPanelOpen() {
        return notifPanel != null && notifPanel.getVisibility() == View.VISIBLE;
    }

    private String appLabelOf(String pkg) {
        for (AppItem a : appsByKey.values()) if (a.packageName.equals(pkg)) return a.label;
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private static String timeAgo(long when) {
        long d = (System.currentTimeMillis() - when) / 60000;
        if (d < 1) return "vừa xong";
        if (d < 60) return d + " phút trước";
        if (d < 24 * 60) return (d / 60) + " giờ trước";
        return new SimpleDateFormat("HH:mm, 'ngày' d/M", new Locale("vi", "VN")).format(new Date(when));
    }

    private static String cs(CharSequence c) {
        return c == null ? "" : c.toString().trim();
    }

    /** Câu đọc cho một thông báo: ứng dụng, người gửi hoặc tiêu đề, nội dung, thời gian. */
    private String describeNotif(android.service.notification.StatusBarNotification sbn) {
        android.app.Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        String title = ex != null ? cs(ex.getCharSequence(android.app.Notification.EXTRA_TITLE)) : "";
        String text = ex != null ? cs(ex.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)) : "";
        if (text.length() == 0 && ex != null) text = cs(ex.getCharSequence(android.app.Notification.EXTRA_TEXT));
        int msgCount = 0;
        if (ex != null) {
            android.os.Parcelable[] msgs = ex.getParcelableArray(android.app.Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0) {
                msgCount = msgs.length;
                Object last = msgs[msgs.length - 1];
                if (last instanceof Bundle) {
                    String t = cs(((Bundle) last).getCharSequence("text"));
                    if (t.length() > 0) text = t;
                }
            }
        }
        StringBuilder sb = new StringBuilder(appLabelOf(sbn.getPackageName()));
        if (title.length() > 0) sb.append(", ").append(title);
        if (text.length() > 0) sb.append(": ").append(text);
        if (msgCount > 1) sb.append(", ").append(msgCount).append(" tin");
        sb.append(", ").append(timeAgo(sbn.getPostTime()));
        if (sbn.isOngoing()) sb.append(", đang chạy");
        return sb.toString();
    }

    private void refreshNotifications() {
        if (notifAdapter == null) return;
        notifItems.clear();
        List<android.service.notification.StatusBarNotification> list = MeridianNotificationService.active;
        int clearable = 0;
        for (android.service.notification.StatusBarNotification sbn : list) {
            NotifItem it = new NotifItem();
            it.sbn = sbn;
            it.spoken = describeNotif(sbn);
            notifItems.add(it);
            if (sbn.isClearable()) clearable++;
        }
        if (notifItems.isEmpty()) {
            NotifItem none = new NotifItem();
            none.spoken = "Không có thông báo nào";
            notifItems.add(none);
        } else if (clearable > 0) {
            NotifItem all = new NotifItem();
            all.spoken = "Xoá tất cả thông báo";
            all.clearAllRow = true;
            notifItems.add(all);
        }
        int total = list.size();
        notifTitle.setText("Trung tâm thông báo, " + (total == 0 ? "trống" : total + " thông báo"));
        notifAdapter.notifyDataSetChanged();
    }

    private void openNotifications() {
        if (!MeridianNotificationService.connected) {
            say("Cần bật quyền đọc thông báo trước. Chọn Meridian số thông báo và bật lên.");
            try {
                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            } catch (Exception ignored) {}
            return;
        }
        closeDrawer(false);
        refreshNotifications();
        notifList.setSelection(0);
        notifPanel.setVisibility(View.VISIBLE);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        say(notifTitle.getText().toString());
        notifList.postDelayed(new Runnable() {
            public void run() {
                View first = notifList.getChildAt(0);
                focus(first != null ? first : notifTitle);
            }
        }, 150);
    }

    private void closeNotifications(boolean announce) {
        if (!notifPanelOpen()) return;
        notifPanel.setVisibility(View.GONE);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (announce) say(screens.title());
        focusFirstOnHome();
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

    private void openNotification(NotifItem item) {
        android.app.Notification n = item.sbn.getNotification();
        try {
            if (n.contentIntent != null) {
                sendPending(n.contentIntent, null);
            } else {
                Intent li = getPackageManager().getLaunchIntentForPackage(item.sbn.getPackageName());
                if (li != null) startActivity(li);
            }
            if ((n.flags & android.app.Notification.FLAG_AUTO_CANCEL) != 0) {
                MeridianNotificationService.dismiss(item.sbn.getKey());
            }
            closeNotifications(false);
        } catch (Exception e) {
            say("Không mở được thông báo này");
        }
    }

    private void replyTo(final NotifItem item, final android.app.Notification.Action action) {
        final android.app.RemoteInput[] inputs = action.getRemoteInputs();
        final EditText input = new EditText(this);
        input.setHint("Nhập nội dung trả lời");
        new AlertDialog.Builder(this)
                .setTitle(cs(action.title) + ", " + appLabelOf(item.sbn.getPackageName()))
                .setView(input)
                .setPositiveButton("Gửi", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String msg = input.getText().toString().trim();
                        if (msg.length() == 0) {
                            say("Chưa có nội dung, chưa gửi");
                            return;
                        }
                        try {
                            Intent fill = new Intent();
                            Bundle results = new Bundle();
                            for (android.app.RemoteInput ri : inputs) results.putCharSequence(ri.getResultKey(), msg);
                            android.app.RemoteInput.addResultsToIntent(inputs, fill, results);
                            sendPending(action.actionIntent, fill);
                            say("Đã gửi trả lời");
                        } catch (Exception e) {
                            say("Không gửi được trả lời");
                        }
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    /** Menu Thao tác của một thông báo. */
    private List<QuickAction> notifActions(final NotifItem item) {
        List<QuickAction> acts = new ArrayList<>();
        final android.service.notification.StatusBarNotification sbn = item.sbn;
        final android.app.Notification n = sbn.getNotification();
        acts.add(new QuickAction("Mở", new Runnable() {
            public void run() { openNotification(item); }
        }));
        // Các nút của chính thông báo: Trả lời, Đánh dấu đã đọc, Tạm dừng nhạc...
        if (n.actions != null) {
            for (final android.app.Notification.Action a : n.actions) {
                if (a == null || a.actionIntent == null) continue;
                final boolean isReply = a.getRemoteInputs() != null && a.getRemoteInputs().length > 0;
                acts.add(new QuickAction(cs(a.title).length() > 0 ? cs(a.title) : "Thao tác", new Runnable() {
                    public void run() {
                        if (isReply) {
                            replyTo(item, a);
                            return;
                        }
                        try {
                            sendPending(a.actionIntent, null);
                            say("Đã thực hiện " + cs(a.title));
                        } catch (Exception e) {
                            say("Không thực hiện được");
                        }
                    }
                }));
            }
        }
        if (sbn.isClearable()) {
            acts.add(new QuickAction("Xoá thông báo này", new Runnable() {
                public void run() {
                    if (MeridianNotificationService.dismiss(sbn.getKey())) say("Đã xoá thông báo");
                }
            }));
            acts.add(new QuickAction("Xoá tất cả thông báo của " + appLabelOf(sbn.getPackageName()), new Runnable() {
                public void run() {
                    int c = 0;
                    for (android.service.notification.StatusBarNotification x : MeridianNotificationService.active) {
                        if (x.getPackageName().equals(sbn.getPackageName()) && x.isClearable()) {
                            MeridianNotificationService.dismiss(x.getKey());
                            c++;
                        }
                    }
                    say("Đã xoá " + c + " thông báo của " + appLabelOf(sbn.getPackageName()));
                }
            }));
        }
        acts.add(new QuickAction("Mở ứng dụng " + appLabelOf(sbn.getPackageName()), new Runnable() {
            public void run() {
                Intent li = getPackageManager().getLaunchIntentForPackage(sbn.getPackageName());
                if (li != null) {
                    startActivity(li);
                    closeNotifications(false);
                }
            }
        }));
        acts.addAll(notifPanelActions());
        return acts;
    }

    private void clearAllNotifications() {
        if (MeridianNotificationService.dismissAll()) say("Đã xoá tất cả thông báo có thể xoá");
    }

    /** Thao tác chung của Trung tâm thông báo. */
    private List<QuickAction> notifPanelActions() {
        List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Xoá tất cả thông báo", new Runnable() {
            public void run() { clearAllNotifications(); }
        }));
        acts.add(new QuickAction("Mở màn hình thông báo của hệ thống", new Runnable() {
            public void run() {
                MeridianKeysService svc = MeridianKeysService.instance;
                if (svc != null) svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS);
                else say("Cần bật Meridian phím nổi trong Trợ năng");
            }
        }));
        acts.add(new QuickAction("Mở cài đặt nhanh của hệ thống", new Runnable() {
            public void run() {
                MeridianKeysService svc = MeridianKeysService.instance;
                if (svc != null) svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS);
                else say("Cần bật Meridian phím nổi trong Trợ năng");
            }
        }));
        acts.add(new QuickAction("Đóng trung tâm thông báo", new Runnable() {
            public void run() { closeNotifications(true); }
        }));
        return acts;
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
    private void moveTapScreenItem(String key) {
        if (key.equals(moveKey)) {
            cancelMove(false);
            say("Giữ nguyên vị trí " + nameOf(key));
            return;
        }
        boolean movingApp = appsByKey.get(moveKey) != null;
        if (key.startsWith(FOLDER_PREFIX) && movingApp
                && !key.substring(FOLDER_PREFIX.length()).equals(moveFolderId)) {
            placeAt(DROP_FOLDER, 0, key.substring(FOLDER_PREFIX.length()));
            return;
        }
        placeAt(DROP_SCREEN, screens.page().indexOf(key), null);
    }

    /** Chạm đúp vào một ô của thanh dưới khi đang di chuyển. */
    private void moveTapDock(int slot) {
        String k = dockKeysOnScreen[slot];
        List<String> page = docks.page();
        if (k == null) {
            placeAt(DROP_DOCK, page.contains(moveKey) ? page.size() - 1 : page.size(), null);
        } else if (k.equals(moveKey)) {
            cancelMove(false);
            say("Giữ nguyên vị trí " + nameOf(k));
        } else {
            placeAt(DROP_DOCK, page.indexOf(k), null);
        }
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
                            page.add(a.key);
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
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) rememberFocus(host);
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    /** Ứng dụng trong danh sách tất cả ứng dụng. */
    private List<QuickAction> actionsForListItem(final AppItem a) {
        if (selectMode) return selectionActions(a);
        List<QuickAction> acts = new ArrayList<>(appShortcuts(a));
        if (!layoutLocked()) {
            acts.add(new QuickAction(screens.pages.size() > 1
                    ? "Di chuyển ra màn hình chính, chọn trang rồi chọn vị trí"
                    : "Di chuyển ra màn hình chính", new Runnable() {
                public void run() { moveFromListToPage(a.key, SRC_DRAWER); }
            }));
        }
        acts.add(startSelectAction(a));
        acts.add(new QuickAction(screens.pages.size() > 1
                ? "Thêm vào màn hình chính, chọn trang"
                : "Thêm vào " + screens.title(), new Runnable() {
            public void run() { addToChosenScreenPage(a); }
        }));
        acts.add(new QuickAction(docks.pages.size() > 1
                ? "Thêm vào thanh dưới, chọn trang"
                : "Thêm vào " + docks.title() + " thanh dưới", new Runnable() {
            public void run() { addToChosenDockPage(a); }
        }));
        acts.addAll(systemActions(a));
        return acts;
    }

    /** Mục trên màn hình phía trên. key = null nghĩa là trang đang trống. */
    private List<QuickAction> actionsForScreenItem(final String key) {
        List<QuickAction> acts = new ArrayList<>();
        final boolean isInfo = INFO_TIME.equals(key) || INFO_BATTERY.equals(key);
        if (key != null && key.startsWith(FOLDER_PREFIX)) {
            return actionsForFolderOnScreen(key);
        }
        final AppItem a = (key == null || isInfo) ? null : appsByKey.get(key);
        if (isMoving()) return moveModeActions();
        if (selectMode) return selectionActions(a);

        if (a != null) acts.addAll(appShortcuts(a));
        if (key != null && !layoutLocked()) acts.add(moveAction(key, SRC_SCREEN, "Di chuyển"));
        if (a != null) acts.add(startSelectAction(a));
        if (a != null) {
            acts.add(new QuickAction("Chuyển xuống " + docks.title() + " thanh dưới", new Runnable() {
                public void run() {
                    if (addToDock(a)) {
                        removeFromScreen(key);
                        say("Đã chuyển " + a.label + " xuống " + docks.title());
                        focusFirstOnHome();
                    }
                }
            }));
        }
        if (key != null) {
            final String name = isInfo ? infoName(key) : (a != null ? a.label : "");
            acts.add(new QuickAction("Đưa lên một bậc", new Runnable() {
                public void run() { moveInScreen(key, -1); }
            }));
            acts.add(new QuickAction("Đưa xuống một bậc", new Runnable() {
                public void run() { moveInScreen(key, +1); }
            }));
            acts.add(new QuickAction("Bỏ khỏi màn hình", new Runnable() {
                public void run() {
                    removeFromScreen(key);
                    say("Đã bỏ " + name + " khỏi " + screens.title());
                    focusFirstOnHome();
                }
            }));
        }
        acts.add(new QuickAction("Trang màn hình tiếp theo", new Runnable() {
            public void run() { changeScreenPage(+1); }
        }));
        acts.add(new QuickAction("Trang màn hình trước", new Runnable() {
            public void run() { changeScreenPage(-1); }
        }));
        String curName = screens.names.size() > screens.current ? screens.names.get(screens.current).trim() : "";
        acts.add(new QuickAction("Đặt tên trang màn hình này, " + (curName.length() > 0 ? "hiện là " + curName : "chưa đặt tên"),
                new Runnable() {
                    public void run() { showNameDialog(screens, "Ví dụ: Trang chủ, Công việc"); }
                }));
        String g = prefs.getString(KEY_GREETING, "").trim();
        acts.add(new QuickAction("Lời chào khi về màn hình chính, " + (g.length() > 0 ? "hiện là " + g : "chưa đặt"),
                new Runnable() {
                    public void run() { showGreetingDialog(); }
                }));
        acts.add(new QuickAction("Thêm trang màn hình mới, đang có " + screens.pages.size() + " trang", new Runnable() {
            public void run() { addScreenPage(); }
        }));
        if (screens.pages.size() > 1) {
            acts.add(new QuickAction("Xoá trang màn hình này", new Runnable() {
                public void run() { confirmDeleteScreenPage(); }
            }));
        }
        addQrActions(acts);
        if (a != null) acts.addAll(systemActions(a));
        acts.addAll(commonActions());
        return acts;
    }

    /** Ứng dụng trên thanh dưới. a = null nghĩa là trang đang trống. */
    private List<QuickAction> actionsForDockItem(final AppItem a) {
        if (isMoving()) return moveModeActions();
        if (selectMode) return selectionActions(a);
        List<QuickAction> acts = new ArrayList<>();
        if (a != null) {
            acts.addAll(appShortcuts(a));
            if (!layoutLocked()) acts.add(moveAction(a.key, SRC_DOCK, "Di chuyển"));
            acts.add(startSelectAction(a));
            acts.add(new QuickAction("Chuyển lên " + screens.title(), new Runnable() {
                public void run() {
                    if (addToScreen(a.key, a.label)) {
                        removeFromDock(a);
                        say("Đã chuyển " + a.label + " lên " + screens.title());
                        focusFirstOnHome();
                    }
                }
            }));
        }
        acts.add(new QuickAction("Trang tiếp theo", new Runnable() {
            public void run() { changeDockPage(+1); }
        }));
        acts.add(new QuickAction("Trang trước", new Runnable() {
            public void run() { changeDockPage(-1); }
        }));
        if (a != null) {
            acts.add(new QuickAction("Chuyển sang trái", new Runnable() {
                public void run() { moveInDock(a, -1); }
            }));
            acts.add(new QuickAction("Chuyển sang phải", new Runnable() {
                public void run() { moveInDock(a, +1); }
            }));
            acts.add(new QuickAction("Bỏ khỏi trang này", new Runnable() {
                public void run() {
                    removeFromDock(a);
                    say("Đã bỏ " + a.label + " khỏi " + docks.title());
                    focusFirstOnHome();
                }
            }));
        }
        acts.add(new QuickAction("Đặt tên trang này", new Runnable() {
            public void run() { showNameDialog(docks, "Ví dụ: Liên lạc, Giải trí"); }
        }));
        acts.add(new QuickAction("Thêm trang mới cho thanh dưới, đang có " + docks.pages.size() + " trang", new Runnable() {
            public void run() { addDockPage(); }
        }));
        if (docks.pages.size() > 1) {
            acts.add(new QuickAction("Xoá trang này của thanh dưới", new Runnable() {
                public void run() { confirmDeleteDockPage(); }
            }));
        }
        if (a != null) acts.addAll(systemActions(a));
        acts.addAll(commonActions());
        return acts;
    }

    private List<QuickAction> systemActions(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>();
        if (a.shortcutId != null) {
            // Lối tắt: chỉ đổi tên; bỏ khỏi màn hình nằm ở thao tác của màn hình
            acts.add(new QuickAction("Đổi tên lối tắt", new Runnable() {
                public void run() { showRenameDialog(a); }
            }));
            return acts;
        }
        if (prefs.getBoolean("perm_in_actions", true)) acts.addAll(missingPermissionActions(a));
        acts.add(new QuickAction("Tuỳ chỉnh thao tác nhanh của " + a.label, new Runnable() {
            public void run() { showAppActionSettings(a); }
        }));
        acts.add(new QuickAction("Đổi tên ứng dụng", new Runnable() {
            public void run() { showRenameDialog(a); }
        }));
        acts.add(new QuickAction(a.favorite ? "Bỏ khỏi Yêu thích" : "Thêm vào Yêu thích", new Runnable() {
            public void run() {
                toggleSet(KEY_FAV, a.packageName);
                say(a.favorite ? "Đã bỏ " + a.label + " khỏi Yêu thích"
                        : "Đã thêm " + a.label + " vào Yêu thích");
                loadApps();
            }
        }));
        acts.add(new QuickAction("Ẩn khỏi danh sách", new Runnable() {
            public void run() {
                toggleSet(KEY_HIDDEN, a.packageName);
                say("Đã ẩn " + a.label);
                loadApps();
            }
        }));
        acts.add(new QuickAction("Thông tin ứng dụng", new Runnable() {
            public void run() {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.packageName)));
            }
        }));
        acts.add(new QuickAction("Gỡ cài đặt", new Runnable() {
            public void run() { uninstallPackage(a.packageName, a.label); }
        }));
        return acts;
    }

    private List<QuickAction> commonActions() {
        List<QuickAction> acts = new ArrayList<>();
        acts.add(new QuickAction("Mở danh sách ứng dụng", new Runnable() {
            public void run() { openDrawer(); }
        }));
        acts.add(new QuickAction("Mở trung tâm thông báo", new Runnable() {
            public void run() { openNotifications(); }
        }));
        if (layoutLocked()) {
            acts.add(new QuickAction("Mở khoá bố cục màn hình chính", new Runnable() {
                public void run() { setLayoutLocked(false); }
            }));
        }
        acts.add(new QuickAction("Cài đặt Meridian Launcher", new Runnable() {
            public void run() { showLauncherSettings(); }
        }));
        return acts;
    }

    /** Lối tắt riêng của ứng dụng (Telegram: đoạn chat gần nhất...). Cần là launcher mặc định. */
    private List<QuickAction> appShortcuts(final AppItem a) {
        if (a.shortcutId != null) return new ArrayList<>();
        List<QuickAction> cached = shortcutCache.get(a.packageName);
        if (cached != null) return cached;

        List<QuickAction> acts = new ArrayList<>(customActions(a));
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
                    List<ShortcutInfo> infos = la.getShortcuts(q, android.os.Process.myUserHandle());
                    if (infos != null) {
                        for (final ShortcutEntry e : filterShortcuts(a.packageName, orderShortcuts(a.packageName, infos))) {
                            acts.add(new QuickAction(e.spoken, new Runnable() {
                                public void run() { openConversation(la, e, a); }
                            }));
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        shortcutCache.put(a.packageName, acts);
        return acts;
    }

    // =====================================================================
    //  TUỲ CHỈNH THAO TÁC NHANH THEO ỨNG DỤNG
    //  - Lọc đoạn chat: đã ghim, có tin mới, số đoạn chat cũ, lối tắt cố định.
    //  - Ghim đoạn chat: Meridian ghim lối tắt, đoạn chat luôn còn dù ứng dụng không còn đưa ra.
    //  - Thao tác tự tạo: tìm bằng giọng nói, hoặc ghi lại các lần chạm trong ứng dụng rồi bấm hộ.
    // =====================================================================

    private boolean scBool(String what, String pkg, boolean def) {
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
        final String pkg = a.packageName;
        List<QuickAction> acts = new ArrayList<>();
        final List<String[]> mine = loadCustomActions(pkg);
        acts.add(new QuickAction("Tạo thao tác mới. Meridian nhớ các nút bạn bấm trong " + a.label + " rồi lần sau bấm hộ",
                new Runnable() {
                    public void run() { startRecordFlow(a); }
                }));
        acts.add(new QuickAction("Thao tác bạn đã tạo: " + (mine.isEmpty() ? "chưa có" : mine.size() + " thao tác"),
                new Runnable() {
                    public void run() { showMyActions(a); }
                }));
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
            acts.add(new QuickAction(c[1] + ", " + kind + ". Chạm đúp để chạy thử, đổi tên hoặc xoá",
                    new Runnable() {
                        public void run() { editCustomAction(a, idx); }
                    }));
        }
        showActionDialog("Thao tác bạn đã tạo cho " + a.label, acts);
    }

    /** Chọn đoạn chat nào hiện trong menu Thao tác. */
    private void showChatFilter(final AppItem a) {
        final String pkg = a.packageName;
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
            acts.add(new QuickAction(t[1] + ": " + (on ? "đang hiện" : "đang ẩn") + ". Chạm đúp để " + (on ? "ẩn" : "hiện"),
                    new Runnable() {
                        public void run() {
                            prefs.edit().putBoolean("sc_" + t[0] + "_" + pkg, !on).apply();
                            say(t[1] + ": " + (on ? "đã ẩn" : "đã hiện"));
                            reopen.run();
                        }
                    }));
        }
        acts.add(new QuickAction("Đoạn chat cũ: " + oldCountText(scOld(pkg)) + ". Chạm đúp để chọn số lượng",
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
            List<ShortcutInfo> infos = la.getShortcuts(q, android.os.Process.myUserHandle());
            if (infos == null || infos.isEmpty()) {
                say(a.label + " chưa đưa ra đoạn chat nào. Hãy mở vài đoạn chat trong " + a.label + " rồi thử lại");
                return;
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
                acts.add(new QuickAction(label + (pinned ? ", đã ghim. Chạm đúp để bỏ ghim" : ". Chạm đúp để ghim"),
                        new Runnable() {
                            public void run() {
                                List<String> ids = new ArrayList<>(pinnedIds);
                                if (pinned) ids.remove(s.getId());
                                else ids.add(s.getId());
                                try {
                                    la.pinShortcuts(a.packageName, ids, android.os.Process.myUserHandle());
                                    say(pinned ? "Đã bỏ ghim " + label : "Đã ghim " + label);
                                } catch (Exception e) {
                                    say("Không ghim được " + label);
                                }
                                shortcutCache.remove(a.packageName);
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
            if (f.length >= 3 && f[1].length() > 0) out.add(new String[]{f[0], f[1], f[2]});
        }
        return out;
    }

    private void saveCustomActions(String pkg, List<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : list) {
            if (sb.length() > 0) sb.append(CA_SEP);
            sb.append(c[0]).append(CA_FIELD).append(c[1]).append(CA_FIELD).append(c[2]);
        }
        prefs.edit().putString("cact_" + pkg, sb.toString()).apply();
        shortcutCache.remove(pkg);
    }

    private void addCustomAction(String pkg, String type, String name, String payload) {
        List<String[]> list = loadCustomActions(pkg);
        list.add(new String[]{type, name.replace(CA_SEP, " ").replace(CA_FIELD, " "), payload});
        saveCustomActions(pkg, list);
    }

    private static int countSteps(String payload) {
        if (payload == null || payload.length() == 0) return 0;
        return payload.split("\u001E").length;
    }

    /** Thao tác tự tạo hiện đầu menu Thao tác của ứng dụng. */
    private List<QuickAction> customActions(final AppItem a) {
        List<QuickAction> acts = new ArrayList<>();
        for (final String[] c : loadCustomActions(a.packageName)) {
            acts.add(new QuickAction(c[1], new Runnable() {
                public void run() { runCustomAction(a, c); }
            }));
        }
        return acts;
    }

    private void runCustomAction(AppItem a, String[] c) {
        if ("voice".equals(c[0])) {
            startVoiceSearch(a);
            return;
        }
        MeridianKeysService svc = MeridianKeysService.instance;
        if (svc == null) {
            say("Cần bật dịch vụ Meridian phím nổi trong Trợ năng để chạy thao tác này");
            return;
        }
        // Dịch vụ phím nổi tắt tiếng trình đọc, tự mở ứng dụng rồi bấm hộ
        svc.playMacro(a.packageName, a.className, c[1], c[2]);
    }

    /** Mở ứng dụng từ màn hình đầu của nó, để các bước bấm hộ luôn bắt đầu từ cùng một chỗ. */
    private boolean openAppFresh(AppItem a) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(a.packageName, a.className);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            say("Không mở được " + a.label);
            return false;
        }
    }

    private void editCustomAction(final AppItem a, final int idx) {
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
                                c[1] = n;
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
        if (MeridianKeysService.instance == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Cần bật Meridian phím nổi")
                    .setMessage("Để Meridian nhớ và bấm hộ các nút, hãy bật dịch vụ Meridian phím nổi trong Cài đặt, "
                            + "mục Trợ năng, rồi thử lại.")
                    .setPositiveButton("Đã hiểu", null)
                    .show();
            return;
        }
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
        for (AppItem x : allApps) if (x.packageName.equals(pkg)) return x;
        return null;
    }

    /** Dịch vụ phím nổi ghi xong thì để lại kết quả; về màn hình chính thì hỏi lưu. */
    private boolean reviewPendingRecording() {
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
            acts.add(new QuickAction("Bước " + (i + 1) + ": " + stepLabel(steps.get(i)) + ". Chạm đúp để bỏ bước này",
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
        MeridianKeysService svc = MeridianKeysService.instance;
        if (svc == null) {
            say("Cần bật dịch vụ Meridian phím nổi trong Trợ năng để ghi thao tác");
            return;
        }
        svc.startRecording(a.packageName, name);
        openAppFresh(a);
    }

    // ----- Tìm bằng giọng nói -----

    private static final int REQ_VOICE = 7102;
    private String voicePkg = null;
    private String voiceLabel = "";

    private void startVoiceSearch(AppItem a) {
        voicePkg = a.packageName;
        voiceLabel = a.label;
        Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "vi-VN");
        i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Nói nội dung cần tìm trong " + a.label);
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) {
            say("Máy chưa có nhận dạng giọng nói. Hãy cài ứng dụng Google");
        }
    }

    private void searchInApp(String pkg, String label, String text) {
        List<Intent> tries = new ArrayList<>();
        String q = Uri.encode(text);
        if ("com.google.android.apps.maps".equals(pkg)) tries.add(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + q)));
        if ("com.android.vending".equals(pkg)) tries.add(new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + q)));
        if ("com.spotify.music".equals(pkg)) tries.add(new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + q)));
        Intent s1 = new Intent(Intent.ACTION_SEARCH);
        s1.putExtra(android.app.SearchManager.QUERY, text);
        s1.putExtra("query", text);
        tries.add(s1);
        Intent s2 = new Intent(Intent.ACTION_WEB_SEARCH);
        s2.putExtra(android.app.SearchManager.QUERY, text);
        tries.add(s2);
        for (Intent i : tries) {
            i.setPackage(pkg);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (getPackageManager().resolveActivity(i, 0) == null) continue;
            try {
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        // Ứng dụng không nhận lệnh tìm: chép chữ rồi mở ứng dụng để người dùng tự dán
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Tìm", text));
        } catch (Exception ignored) {
        }
        Intent open = getPackageManager().getLaunchIntentForPackage(pkg);
        if (open != null) startActivity(open);
        say(label + " không nhận lệnh tìm từ ứng dụng khác. Đã chép chữ " + text + ", hãy dán vào ô tìm kiếm");
    }

    /**
     * Mở một đoạn chat:
     *  - Có tin chưa đọc: mở qua thông báo, giống chạm vào thông báo. Messenger mở được cách này.
     *  - Messenger không có thông báo: Messenger không cho mở thẳng đoạn chat từ ngoài,
     *    nên mở Messenger và báo cho người dùng biết.
     *  - Còn lại: mở lối tắt như trước.
     */
    private void openConversation(LauncherApps la, ShortcutEntry e, AppItem a) {
        if (e.notifIntent != null) {
            try {
                sendPending(e.notifIntent, null);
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
        launchShortcut(la, e.info);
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
                acts.add(new QuickAction("Chưa cấp quyền Thông báo. Chạm đúp để mở cài đặt", new Runnable() {
                    public void run() {
                        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
                        openSettings(i, "Bật Cho phép thông báo");
                    }
                }));
            } else {
                final String l = label;
                acts.add(new QuickAction("Chưa cấp quyền " + l + ". Chạm đúp để mở cài đặt", new Runnable() {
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
            acts.add(new QuickAction("Chưa cấp quyền Hiện trên ứng dụng khác. Chạm đúp để mở cài đặt", new Runnable() {
                public void run() {
                    openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + pkg)),
                            "Bật Cho phép hiện trên ứng dụng khác");
                }
            }));
        }
        if (Build.VERSION.SDK_INT >= 30 && req.containsKey("android.permission.MANAGE_EXTERNAL_STORAGE")
                && !opAllowed("android:manage_external_storage", uid, pkg)) {
            acts.add(new QuickAction("Chưa cấp quyền Truy cập mọi tệp. Chạm đúp để mở cài đặt", new Runnable() {
                public void run() {
                    openSettings(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + pkg)),
                            "Bật Cho phép truy cập để quản lý mọi tệp");
                }
            }));
        }
        if (Build.VERSION.SDK_INT >= 26 && req.containsKey("android.permission.REQUEST_INSTALL_PACKAGES")
                && !opAllowed("android:request_install_packages", uid, pkg)) {
            acts.add(new QuickAction("Chưa cấp quyền Cài ứng dụng không rõ nguồn. Chạm đúp để mở cài đặt", new Runnable() {
                public void run() {
                    openSettings(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + pkg)),
                            "Bật Cho phép từ nguồn này");
                }
            }));
        }
        if (Build.VERSION.SDK_INT >= 31 && req.containsKey("android.permission.SCHEDULE_EXACT_ALARM")
                && !opAllowed("android:schedule_exact_alarm", uid, pkg)) {
            acts.add(new QuickAction("Chưa cấp quyền Báo thức và lời nhắc. Chạm đúp để mở cài đặt", new Runnable() {
                public void run() {
                    openSettings(new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM", Uri.parse("package:" + pkg)),
                            "Bật Cho phép đặt báo thức và lời nhắc");
                }
            }));
        }
        if (req.containsKey("android.permission.PACKAGE_USAGE_STATS") && !opAllowed("android:get_usage_stats", uid, pkg)) {
            acts.add(new QuickAction("Chưa cấp quyền Truy cập dữ liệu sử dụng. Chạm đúp để mở cài đặt", new Runnable() {
                public void run() {
                    openSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), "Tìm " + a.label + " trong danh sách rồi bật");
                }
            }));
        }
        if (req.containsKey("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS")) {
            try {
                android.os.PowerManager pw = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pw != null && !pw.isIgnoringBatteryOptimizations(pkg)) {
                    acts.add(new QuickAction("Đang bị giới hạn pin khi chạy nền. Chạm đúp để mở cài đặt", new Runnable() {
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

    /** Mục lối tắt trên màn hình được xem như một ứng dụng, để dùng chung cách vẽ và thao tác. */
    private void addPinnedShortcutItems() {
        Set<String> keys = new HashSet<>();
        if (screens != null) for (List<String> p : screens.pages) keys.addAll(p);
        if (docks != null) for (List<String> p : docks.pages) keys.addAll(p);
        if (folders != null) for (Folder f : folders.values()) keys.addAll(f.items);
        for (String k : keys) {
            if (k == null || !k.startsWith(SHORTCUT_PREFIX)) continue;
            String rest = k.substring(SHORTCUT_PREFIX.length());
            int slash = rest.indexOf('/');
            if (slash <= 0) continue;
            AppItem a = new AppItem();
            a.packageName = rest.substring(0, slash);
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
            boolean exists = false;
            for (List<String> p : screens.pages) if (p.contains(k)) exists = true;
            for (List<String> p : docks.pages) if (p.contains(k)) exists = true;
            if (exists) continue;
            int target = -1;
            for (int i = 0; i < screens.pages.size(); i++) {
                if (filled(screens.pages.get(i)) < screens.max) { target = i; break; }
            }
            if (target < 0) {
                screens.pages.add(new ArrayList<String>());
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
            la.startShortcut(a.packageName, a.shortcutId, null, allowStartOptions(), android.os.Process.myUserHandle());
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
        android.app.PendingIntent notifIntent; // mở đoạn chat qua thông báo (như chạm vào thông báo)
    }

    /** Lối tắt có mở được từ ngoài không: 2 = chắc chắn, 1 = chỉ lưu tạm. */
    private static int openScore(ShortcutInfo s) {
        if (s.isDynamic() || s.isPinned() || s.isDeclaredInManifest()) return 2;
        return 1;
    }

    private static String shortcutLabel(ShortcutInfo s) {
        CharSequence l = s.getShortLabel();
        if (l == null || l.length() == 0) l = s.getLongLabel();
        return l == null ? "" : l.toString().trim();
    }

    /**
     * Thứ tự lối tắt:
     *  1. Cuộc trò chuyện CHƯA ĐỌC (đang có thông báo), tin mới nhất trước, đọc kèm số tin.
     *  2. Các cuộc trò chuyện khác, cập nhật gần nhất trước.
     *  3. Lối tắt cố định của ứng dụng ("Chat mới"...).
     * Cuộc trò chuyện trùng tên (Zalo hay đăng 2 bản) chỉ giữ 1.
     */
    private List<ShortcutEntry> orderShortcuts(String pkg, List<ShortcutInfo> infos) {
        // Thông báo đang có của ứng dụng này
        List<android.service.notification.StatusBarNotification> notifs = new ArrayList<>();
        for (android.service.notification.StatusBarNotification sbn : MeridianNotificationService.active) {
            if (pkg.equals(sbn.getPackageName()) && !sbn.isOngoing()) notifs.add(sbn);
        }

        Map<String, ShortcutEntry> byName = new java.util.LinkedHashMap<>();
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
                if (!match && n.extras != null) {
                    String t = cs(n.extras.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE));
                    if (t.length() == 0) t = cs(n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
                    match = t.length() > 0 && normalize(t).equals(normalize(label));
                }
                if (!match) continue;
                int c = 1;
                if (n.extras != null) {
                    android.os.Parcelable[] msgs = n.extras.getParcelableArray(android.app.Notification.EXTRA_MESSAGES);
                    if (msgs != null && msgs.length > 0) c = msgs.length;
                }
                e.unread += c;
                if (n.contentIntent != null && sbn.getPostTime() >= e.unreadTime) e.notifIntent = n.contentIntent;
                e.unreadTime = Math.max(e.unreadTime, sbn.getPostTime());
            }
            // Bỏ bản trùng: cùng tên (không phân biệt dấu, hoa thường) chỉ giữ bản tốt hơn
            String k = (e.fixed ? "F:" : "C:") + normalize(label);
            ShortcutEntry old = byName.get(k);
            if (old != null) e.pinned = e.pinned || old.pinned;
            // Ưu tiên bản MỞ ĐƯỢC (lối tắt động, đã ghim, có sẵn) hơn bản "chỉ lưu tạm".
            // Bản lưu tạm thường là bản gắn với thông báo tin mới, nhưng Messenger không cho mở.
            int es = openScore(s), os = old == null ? 0 : openScore(old.info);
            if (old == null || es > os
                    || (es == os && (e.unread > old.unread
                    || (e.unread == old.unread && e.changed > old.changed)))) {
                if (old != null) {
                    e.unread = Math.max(e.unread, old.unread);
                    e.unreadTime = Math.max(e.unreadTime, old.unreadTime);
                    if (e.notifIntent == null) e.notifIntent = old.notifIntent;
                }
                byName.put(k, e);
            } else {
                if (old.notifIntent == null) old.notifIntent = e.notifIntent;
                old.pinned = old.pinned || e.pinned;
                old.unread = Math.max(e.unread, old.unread);
                old.unreadTime = Math.max(e.unreadTime, old.unreadTime);
            }
        }

        List<ShortcutEntry> list = new ArrayList<>(byName.values());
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
            e.spoken = e.unread > 0 ? e.label + ", " + e.unread + " tin chưa đọc" : e.label;
            if (e.pinned && !e.fixed) e.spoken += ", đã ghim";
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
    private void launchShortcut(LauncherApps la, ShortcutInfo s) {
        String label = String.valueOf(s.getShortLabel());
        Exception first = null;
        try {
            la.startShortcut(s.getPackage(), s.getId(), null, allowStartOptions(),
                    android.os.Process.myUserHandle());
            return;
        } catch (Exception e) {
            first = e;
        }
        // Thử lại không kèm tuỳ chọn
        try {
            la.startShortcut(s.getPackage(), s.getId(), null, null, android.os.Process.myUserHandle());
            return;
        } catch (Exception ignored) {
        }
        // Dự phòng: thông báo đang có của đúng đoạn chat này
        if (Build.VERSION.SDK_INT >= 29) {
            for (android.service.notification.StatusBarNotification sbn : MeridianNotificationService.active) {
                android.app.Notification n = sbn.getNotification();
                if (sbn.getPackageName().equals(s.getPackage()) && s.getId().equals(n.getShortcutId())
                        && n.contentIntent != null) {
                    try {
                        sendPending(n.contentIntent, null);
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
        Intent li = getPackageManager().getLaunchIntentForPackage(s.getPackage());
        if (li != null) {
            startActivity(li);
            say("Không mở thẳng được " + label + ", đã mở ứng dụng. Lỗi đã được lưu trong Cài đặt.");
        } else {
            say("Không mở được " + label);
        }
    }

    private void showActionDialog(String title, final List<QuickAction> acts) {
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
        focusLater(dockButtons[0]);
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
        renderDock();
        say("Đã xoá " + removed + ". Thanh dưới còn " + docks.pages.size() + " trang.");
        focusLater(dockButtons[0]);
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
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.bottomMargin = 12;
            screenArea.addView(box, blp);
            return screenArea;
        }
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);
        split.setBaselineAligned(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(size + 12, ViewGroup.LayoutParams.MATCH_PARENT);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if ("left".equals(pos)) {
            split.addView(box, qlp);
            split.addView(content, clp);
        } else {
            split.addView(content, clp);
            split.addView(box, qlp);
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
        if (same.size() < QR_MAX_PER_PAGE) {
            acts.add(new QuickAction("Thêm mã QR khác vào trang này, đang có " + same.size() + " trên " + QR_MAX_PER_PAGE,
                    new Runnable() {
                        public void run() { pickQrImage(q.page, null); }
                    }));
        }
        acts.add(new QuickAction("Chuyển mã QR này sang trang khác", new Runnable() {
            public void run() { chooseQrMovePage(id); }
        }));
        acts.add(new QuickAction("Vị trí các mã QR: " + qrPosName(prefs.getString("qr_pos", "top")) + ". Chạm đúp để đổi",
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
            boolean full = have >= QR_MAX_PER_PAGE;
            ps.add(new QuickAction(screens.title(i) + (full ? ", đã đủ 3 mã QR" : ", đang có " + have + " mã QR"),
                    new Runnable() {
                        public void run() {
                            if (qrsOnPage(target).size() >= QR_MAX_PER_PAGE) {
                                say(screens.title(target) + " đã đủ 3 mã QR");
                                return;
                            }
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
        if (replaceId == null && qrsOnPage(page).size() >= QR_MAX_PER_PAGE) {
            say(screens.title(page) + " đã đủ 3 mã QR");
            return;
        }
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
        if (requestCode == REQ_VOICE) {
            if (resultCode != Activity.RESULT_OK || data == null || voicePkg == null) return;
            ArrayList<String> r = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if (r == null || r.isEmpty()) {
                say("Không nghe rõ, hãy thử lại");
                return;
            }
            final String text = r.get(0);
            final String pkg = voicePkg, label = voiceLabel;
            home.postDelayed(new Runnable() {
                public void run() { searchInApp(pkg, label, text); }
            }, 300);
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
            say("Đã thêm mã QR vào " + screens.title() + ", đang có " + qrsOnPage(screens.current).size()
                    + " trên " + QR_MAX_PER_PAGE + " mã. Hãy đặt tên");
            home.postDelayed(new Runnable() {
                public void run() { showQrNameDialog(id); }
            }, 1500);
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
        final QrItem q = qrById(id);
        if (q == null) return;
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Ví dụ: Mã QR chuyển khoản Vietcombank");
        input.setText(q.name);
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
        iv.setContentDescription(name + ", đang hiện toàn màn hình, sáng tối đa. Chạm đúp để đóng");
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
        say(name + ", đang hiện toàn màn hình, độ sáng tối đa. Đưa màn hình cho người cần quét. Nhấn Quay lại hoặc chạm đúp để đóng");
    }

    /** Thao tác trên màn hình: thêm mã QR vào trang này (tối đa 3). */
    private void addQrActions(List<QuickAction> acts) {
        final int page = screens.current;
        int have = qrsOnPage(page).size();
        if (have >= QR_MAX_PER_PAGE) return;
        acts.add(new QuickAction("Thêm ảnh mã QR vào trang này, đang có " + have + " trên " + QR_MAX_PER_PAGE + " mã",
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
                        prefs.edit().putString(KEY_NAME_PREFIX + (a.shortcutId != null ? a.key : a.packageName), name).apply();
                        say(name.length() == 0 ? "Đã trả về tên gốc " + a.origLabel : "Đã đổi tên thành " + name);
                        loadApps();
                        renderScreen();
                        renderDock();
                    }
                })
                .setNeutralButton("Tên gốc", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.edit().remove(KEY_NAME_PREFIX + (a.shortcutId != null ? a.key : a.packageName)).apply();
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

    private void showLauncherSettings() {
        final List<QuickAction> acts = new ArrayList<>();

        // ----- Khoá bố cục -----
        acts.add(new QuickAction(layoutLocked()
                ? "Khoá bố cục màn hình chính: đang bật. Chạm đúp để mở khoá"
                : "Khoá bố cục màn hình chính: đang tắt. Chạm đúp để khoá", new Runnable() {
            public void run() { setLayoutLocked(!layoutLocked()); }
        }));

        // ----- Màn hình phía trên -----
        if (gridMode()) {
            acts.add(new QuickAction("Kích thước lưới: " + gridCols() + " cột, " + gridRows()
                    + " hàng. Chạm đúp để đổi", new Runnable() {
                public void run() { chooseGridSize(); }
            }));
            acts.add(new QuickAction("Chuyển màn hình sang dạng danh sách", new Runnable() {
                public void run() {
                    prefs.edit().putBoolean("grid_mode", false).apply();
                    applyGridSettings("Đã chuyển sang dạng danh sách, tối đa 12 mục mỗi trang");
                }
            }));
        } else {
            acts.add(new QuickAction("Chuyển màn hình sang dạng lưới", new Runnable() {
                public void run() { chooseGridSize(); }
            }));
        }
        acts.add(new QuickAction("Đặt tên " + screens.title(), new Runnable() {
            public void run() { showNameDialog(screens, "Ví dụ: Trang chủ, Công việc"); }
        }));
        if (!screens.page().contains(INFO_TIME)) {
            acts.add(new QuickAction("Thêm giờ và ngày vào " + screens.title(), new Runnable() {
                public void run() {
                    if (addToScreen(INFO_TIME, "Giờ và ngày")) say("Đã thêm giờ và ngày vào " + screens.title());
                }
            }));
        }
        if (!screens.page().contains(INFO_BATTERY)) {
            acts.add(new QuickAction("Thêm pin vào " + screens.title(), new Runnable() {
                public void run() {
                    if (addToScreen(INFO_BATTERY, "Pin")) say("Đã thêm pin vào " + screens.title());
                }
            }));
        }
        acts.add(new QuickAction("Thêm trang màn hình mới, đang có " + screens.pages.size() + " trang",
                new Runnable() {
                    public void run() { addScreenPage(); }
                }));
        if (screens.pages.size() > 1) {
            acts.add(new QuickAction("Xoá " + screens.title(), new Runnable() {
                public void run() { confirmDeleteScreenPage(); }
            }));
        }

        // ----- Thanh dưới -----
        acts.add(new QuickAction("Đặt tên " + docks.title() + " của thanh dưới", new Runnable() {
            public void run() { showNameDialog(docks, "Ví dụ: Liên lạc, Giải trí"); }
        }));
        acts.add(new QuickAction("Thêm trang mới cho thanh dưới, đang có " + docks.pages.size() + " trang",
                new Runnable() {
                    public void run() { addDockPage(); }
                }));
        if (docks.pages.size() > 1) {
            acts.add(new QuickAction("Xoá " + docks.title() + " của thanh dưới", new Runnable() {
                public void run() { confirmDeleteDockPage(); }
            }));
        }
        acts.add(new QuickAction("Đặt lại trang 1 của thanh dưới về mặc định", new Runnable() {
            public void run() {
                docks.pages.set(0, defaultDockPage());
                docks.current = 0;
                docks.save();
                renderDock();
                say("Đã đặt lại trang 1 của thanh dưới");
            }
        }));

        // ----- Chung -----
        acts.add(new QuickAction(notificationAccessOn()
                ? "Đọc số thông báo: đang bật. Chạm đúp để mở cài đặt"
                : "Bật đọc số thông báo", new Runnable() {
            public void run() {
                say("Trong danh sách, chọn Meridian Launcher và bật quyền truy cập thông báo.");
                try {
                    startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        }));
        final boolean autoAdd = prefs.getBoolean("auto_add_new", true);
        acts.add(new QuickAction("Tự thêm ứng dụng mới cài ra màn hình chính: đang " + (autoAdd ? "bật" : "tắt")
                + ". Chạm đúp để " + (autoAdd ? "tắt" : "bật"), new Runnable() {
            public void run() {
                prefs.edit().putBoolean("auto_add_new", !autoAdd).apply();
                say(autoAdd ? "Đã tắt tự thêm ứng dụng mới" : "Đã bật tự thêm ứng dụng mới");
                home.postDelayed(new Runnable() {
                    public void run() { showLauncherSettings(); }
                }, 800);
            }
        }));
        final boolean permOn = prefs.getBoolean("perm_in_actions", true);
        acts.add(new QuickAction("Hiện quyền chưa cấp trong menu Thao tác của ứng dụng: đang " + (permOn ? "bật" : "tắt")
                + ". Chạm đúp để " + (permOn ? "tắt" : "bật"), new Runnable() {
            public void run() {
                prefs.edit().putBoolean("perm_in_actions", !permOn).apply();
                say(permOn ? "Đã tắt hiện quyền chưa cấp" : "Đã bật hiện quyền chưa cấp");
                home.postDelayed(new Runnable() {
                    public void run() { showLauncherSettings(); }
                }, 800);
            }
        }));
        final String lastCrash = getSharedPreferences(MeridianInit.PREFS, MODE_PRIVATE)
                .getString(MeridianInit.KEY_CRASH, null);
        if (lastCrash != null) {
            acts.add(new QuickAction("Xem và sao chép lỗi gần nhất", new Runnable() {
                public void run() { showCrashDialog(lastCrash, false); }
            }));
        } else {
            acts.add(new QuickAction("Nhật ký lỗi: chưa có lỗi nào. Chạm đúp để sao chép thông tin máy gửi người phát triển",
                    new Runnable() {
                        public void run() { copyReportInfo(); }
                    }));
        }
        acts.add(new QuickAction("Nhập bố cục từ màn hình chính cũ", new Runnable() {
            public void run() { startImportFlow(); }
        }));
        acts.add(new QuickAction("Tạo thư mục mới trên " + screens.title(), new Runnable() {
            public void run() { showNewFolderDialog(false); }
        }));
        acts.add(new QuickAction("Lời đọc khi về màn hình chính", new Runnable() {
            public void run() { showGreetingDialog(); }
        }));
        acts.add(new QuickAction("Phím nổi: âm lượng, nguồn và điều hướng", new Runnable() {
            public void run() { showFloatingKeysSettings(); }
        }));
        acts.add(new QuickAction("Hiện lại tất cả ứng dụng đã ẩn", new Runnable() {
            public void run() {
                prefs.edit().putStringSet(KEY_HIDDEN, new HashSet<String>()).apply();
                say("Đã hiện lại tất cả ứng dụng");
                loadApps();
            }
        }));
        acts.add(new QuickAction("Mở Cài đặt điện thoại", new Runnable() {
            public void run() { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        }));
        acts.add(new QuickAction("Chọn launcher mặc định", new Runnable() {
            public void run() {
                try {
                    startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        }));
        showActionDialog("Cài đặt Meridian Launcher", acts);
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
        View target = !screenCells.isEmpty() ? screenCells.get(0) : dockButtons[0];
        focusLater(target);
    }

    private void toggleSet(String key, String value) {
        Set<String> s = new HashSet<>(prefs.getStringSet(key, new HashSet<String>()));
        if (!s.remove(value)) s.add(value);
        prefs.edit().putStringSet(key, s).apply();
    }
}
