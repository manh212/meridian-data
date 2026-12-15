package com.loibaihat;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.database.sqlite.SQLiteConstraintException;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.loibaihat.LyricsStore.Song;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class LyricsScreen {
    static final int IMPORT = 7116;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    final LinearLayout root;
    private final Context context;
    private final Activity activity;
    private final LyricsStore db;
    private final Runnable close;
    private final int ink, accent, tint, paper;
    private final List<Song> matches = new ArrayList<>();
    private List<Song> library = Collections.emptyList();
    private Song song;
    private int position, generation, speechId;
    private boolean disposed, busy, reading, refreshed;
    private long lastId;
    private String query = "";
    private Runnable up, stopListening;
    private ListView rows;
    private TextView status;
    private EditText search;
    private String[] draft;
    private boolean editing;
    private Runnable unwatch;
    private String linkedAudioPath;
    private long linkedDurationMs;
    private long[] linkedTimesMs;
    private boolean autoFollowLrc = true;
    private long lyricOffsetMs = 0L;
    private BroadcastReceiver playbackReceiver;
    private boolean playbackReceiverReg;

    LyricsScreen(Context context, Activity activity, Runnable close) {
        this.context = context;
        this.activity = activity;
        this.close = close;
        db = new LyricsStore(context);
        boolean dark = (context.getResources().getConfiguration().uiMode & 48) == 32;
        paper = dark ? 0xff11151c : 0xfffafbff;
        ink = dark ? 0xfff1f4fa : 0xff172237;
        accent = dark ? 0xffa7caff : 0xff114e9e;
        tint = dark ? 0xff233953 : 0xffdfebff;
        root = column();
        root.setBackgroundColor(paper);
        root.setFocusableInTouchMode(true);
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(dp(12) + insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                dp(12) + insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
    }

    void start(Bundle state) {
        start(state, null);
    }

    void start(Bundle state, Intent launchIntent) {
        unwatch = ReaderAccess.watch(context, this::readerDisabled);
        if (state != null) {
            query = state.getString("lyrics_query", "");
            lastId = state.getLong("lyrics_id");
            position = state.getInt("lyrics_line");
            draft = state.getStringArray("lyrics_draft");
        }
        if (launchIntent != null && openExternalIntent(launchIntent)) return;
        reload(state != null && state.getBoolean("lyrics_read") ? lastId : 0);
    }

    boolean openExternalIntent(Intent intent) {
        if (intent == null) return false;
        String raw = intent.getStringExtra("lyrics.ext_raw");
        if (raw == null || raw.trim().isEmpty()) return false;
        intent.removeExtra("lyrics.ext_raw");
        String title = intent.getStringExtra("lyrics.ext_title");
        String artist = intent.getStringExtra("lyrics.ext_artist");
        String author = intent.getStringExtra("lyrics.ext_author");
        linkedAudioPath = intent.getStringExtra("lyrics.ext_audio_path");
        linkedDurationMs = Math.max(0L, intent.getLongExtra("lyrics.ext_duration_ms", 0L));
        List<String> parsedLines = new ArrayList<>();
        List<Long> parsedTimes = new ArrayList<>();
        boolean hasLrc = parseTimedLines(raw, parsedLines, parsedTimes);
        if (hasLrc && !parsedLines.isEmpty()) {
            linkedTimesMs = new long[parsedTimes.size()];
            for (int i = 0; i < parsedTimes.size(); i++) linkedTimesMs[i] = parsedTimes.get(i);
        } else {
            linkedTimesMs = null;
            parsedLines = KhoLoi.tachCau(raw);
        }
        if (parsedLines.isEmpty()) return false;
        song = new Song(0L, 0L,
                title == null || title.trim().isEmpty() ? "Lời bài hát" : title,
                artist == null ? "" : artist,
                author == null ? "" : author,
                "Meridian Music",
                raw,
                parsedLines);
        position = 0;
        read();
        return true;
    }

    private static boolean parseTimedLines(String raw, List<String> outLines, List<Long> outTimes) {
        java.util.regex.Pattern tagPat = java.util.regex.Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");
        List<long[]> entries = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        String[] rows = raw.split("\\r?\\n");
        for (String r : rows) {
            java.util.regex.Matcher m = tagPat.matcher(r);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long ms = 0L;
                if (frac != null) {
                    if (frac.length() == 1) ms = Long.parseLong(frac) * 100L;
                    else if (frac.length() == 2) ms = Long.parseLong(frac) * 10L;
                    else ms = Long.parseLong(frac);
                }
                stamps.add(min * 60000L + sec * 1000L + ms);
                lastEnd = m.end();
            }
            if (stamps.isEmpty()) continue;
            String text = r.substring(lastEnd).replaceAll("\\[\\d{1,2}:\\d{2}(?:\\.\\d{1,3})?\\]", "").trim();
            if (text.isEmpty()) continue;
            for (Long ts : stamps) {
                entries.add(new long[]{ts, texts.size()});
                texts.add(text);
            }
        }
        if (entries.isEmpty()) return false;
        java.util.Collections.sort(entries, (a, b) -> Long.compare(a[0], b[0]));
        for (long[] e : entries) {
            outTimes.add(e[0]);
            outLines.add(texts.get((int) e[1]));
        }
        return true;
    }

    private void seekLinkedMusic(int lineIndex) {
        if (linkedAudioPath == null || linkedAudioPath.isEmpty() || song == null || song.lines.isEmpty()) return;
        long targetMs = -1L;
        if (linkedTimesMs != null && lineIndex >= 0 && lineIndex < linkedTimesMs.length) {
            targetMs = Math.max(0L, linkedTimesMs[lineIndex] + lyricOffsetMs);
        } else if (linkedDurationMs > 0L && lineIndex >= 0 && lineIndex < song.lines.size()) {
            targetMs = (long) lineIndex * linkedDurationMs / Math.max(1, song.lines.size());
        }
        if (targetMs < 0L) return;
        try {
            Intent i = new Intent();
            i.setClassName(context.getPackageName(),
                    "com.google.android.accessibility.talkback.appstore.PluginProxyService");
            i.putExtra("meridian.plugin.id", "meridian_music");
            i.putExtra("meridian.plugin.target_class", "com.ngocnhi.meridianmusic.MusicService");
            i.setAction("com.ngocnhi.meridianmusic.SEEK");
            i.putExtra("seek_ms", targetMs);
            context.startService(i);
        } catch (Throwable ignored) {}
    }

    /** Tìm chỉ số dòng LRC khớp với vị trí phát hiện tại bằng tìm kiếm nhị phân O(log N). */
    static int findLineIndexForPosition(long[] timesMs, long posMs, long offsetMs) {
        if (timesMs == null || timesMs.length == 0) return -1;
        long adj = posMs - offsetMs;
        if (adj < timesMs[0]) return 0;
        int lo = 0, hi = timesMs.length - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (timesMs[mid] <= adj) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    private void registerPlaybackSync() {
        if (playbackReceiverReg) return;
        if (playbackReceiver == null) {
            playbackReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    if (disposed || !reading || !autoFollowLrc || linkedTimesMs == null || song == null) return;
                    String p = intent.getStringExtra("path");
                    if (linkedAudioPath != null && !linkedAudioPath.isEmpty()
                            && p != null && !p.isEmpty() && !linkedAudioPath.equals(p)) {
                        return;
                    }
                    long posMs = intent.getLongExtra("position_ms", -1L);
                    if (posMs < 0L) return;
                    int target = findLineIndexForPosition(linkedTimesMs, posMs, lyricOffsetMs);
                    if (target >= 0 && target < song.lines.size() && target != position) {
                        select(target);
                        if (rows != null && (target < rows.getFirstVisiblePosition() || target > rows.getLastVisiblePosition())) {
                            rows.smoothScrollToPosition(target);
                        }
                    }
                }
            };
        }
        try {
            IntentFilter f = new IntentFilter("com.ngocnhi.meridianmusic.PLAYBACK_STATE");
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(playbackReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                context.registerReceiver(playbackReceiver, f);
            }
            playbackReceiverReg = true;
        } catch (Throwable ignored) {}
    }

    private void unregisterPlaybackSync() {
        if (!playbackReceiverReg || playbackReceiver == null) return;
        try {
            context.unregisterReceiver(playbackReceiver);
        } catch (Throwable ignored) {}
        playbackReceiverReg = false;
    }

    void saveState(Bundle out) {
        out.putString("lyrics_query", query);
        out.putLong("lyrics_id", lastId);
        out.putInt("lyrics_line", position);
        out.putBoolean("lyrics_read", song != null);
        if (draft != null && draft[3].length() <= 120000) out.putStringArray("lyrics_draft", draft);
    }

    void resume() {
        if (!ReaderAccess.enabled(context)) { readerDisabled(); return; }
        registerPlaybackSync();
        if (refreshed && !busy && up == null && song == null) reload(0);
        refreshed = true;
    }

    void cancelSpeech() {
        speechId++;
        Runnable cancel = stopListening;
        stopListening = null;
        if (cancel != null) cancel.run();
    }

    private void readerDisabled() {
        if (disposed) return;
        cancelSpeech();
        source.cancel();
        // Save/back are still available on a form that was already being edited.
        if (!editing) close.run();
        else notice(ReaderAccess.MESSAGE + " Hãy lưu hoặc quay lại.");
    }

    void dispose() {
        unregisterPlaybackSync();
        if (unwatch != null) { unwatch.run(); unwatch = null; }
        if (disposed) return;
        disposed = true;
        generation++;
        source.cancel();
        cancelSpeech();
        IO.execute(db::close);
    }

    boolean back() {
        if (!ReaderAccess.enabled(context)) { close.run(); return true; }
        if (busy) return true;
        if (up == null) return false;
        up.run();
        return true;
    }

    private int dp(int n) {
        return Math.round(context.getResources().getDisplayMetrics().density * n);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout bar() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(row, -1, -2);
        return row;
    }

    private void stretch(LinearLayout parent, View v) {
        parent.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private TextView label(String text, int size) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextColor(ink);
        v.setTextSize(size);
        v.setPadding(dp(10), dp(10), dp(10), dp(10));
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private Button button(String text, Runnable action) {
        Button b = new Button(context);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(16);
        b.setTextColor(accent);
        b.setMinWidth(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinHeight(dp(48));
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(tint);
        bg.setCornerRadius(dp(16));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x336699cc), bg, null));
        b.setOnClickListener(v -> { if (!busy && !disposed) action.run(); });
        return b;
    }

    private void hideKeyboard() {
        InputMethodManager imm = context.getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    private void page(String title, Runnable parent, String action, Runnable onAction) {
        editing = false;
        generation++;
        source.cancel();
        cancelSpeech();
        hideKeyboard();
        up = parent;
        rows = null;
        reading = false;
        search = null;
        root.removeAllViews();
        LinearLayout top = bar();
        if (parent != null) top.addView(button("Quay lại", parent));
        TextView heading = label(title, 20);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        stretch(top, heading);
        if (action != null) top.addView(button(action, onAction));
        status = label("", 16);
        status.setVisibility(View.GONE);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status, -1, -2);
        root.requestFocus();
    }

    private void notice(String message) {
        status.setVisibility(View.VISIBLE);
        status.setText(message);
    }

    private LinearLayout body() {
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = column();
        scroll.addView(content, -1, -2);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return content;
    }

    private void option(LinearLayout content, String name, Runnable action) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        content.addView(button(name, action), lp);
    }

    private EditText field(LinearLayout group, String title, String value, boolean multi) {
        EditText input = new EditText(context);
        input.setId(View.generateViewId());
        input.setSaveEnabled(false);
        input.setSingleLine(!multi);
        input.setMinLines(multi ? 5 : 1);
        input.setTextColor(ink);
        input.setHintTextColor(accent);
        input.setMinimumHeight(dp(48));
        input.setText(value);
        TextView name = label(title, 16);
        name.setLabelFor(input.getId());
        group.addView(name);
        group.addView(input, -1, -2);
        return input;
    }

    private <T> void work(Callable<T> job, Consumer<T> done) {
        if (disposed || busy) return;
        int token = generation;
        busy = true;
        IO.execute(() -> {
            try {
                T value = job.call();
                MAIN.post(() -> {
                    busy = false;
                    if (!disposed && token == generation) done.accept(value);
                });
            } catch (Exception error) {
                MAIN.post(() -> {
                    busy = false;
                    if (disposed || token != generation) return;
                    if (error instanceof SQLiteConstraintException) notice("Bài hát đã có. Hãy đổi tên hoặc ca sĩ.");
                    else if (error instanceof IllegalStateException) {
                        page("Dữ liệu đã thay đổi", this::home, null, null);
                        option(body(), "Đọc lại thư viện", () -> reload(0));
                    } else {
                        notice("Không hoàn tất được thao tác. Hãy kiểm tra dữ liệu và thử lại.");
                        if (root.getChildCount() == 2) option(body(), "Thử lại", () -> reload(0));
                    }
                });
            }
        });
    }

    private void reload(long open) {
        page("Nhắc lời", null, null, null);
        work(db::list, data -> {
            library = data;
            if (open != 0 && data.stream().anyMatch(s -> s.id == open)) load(open, position);
            else if (draft != null) form(null);
            else home();
        });
    }

    private void home() {
        if (!ReaderAccess.enabled(context)) { close.run(); return; }
        page("Nhắc lời", null, "Tùy chọn", this::options);
        song = null;
        draft = null;
        LinearLayout header = (LinearLayout) root.getChildAt(0);
        header.addView(button("Tìm", this::find), 1);
        if (activity == null) root.addView(button("Đóng cửa sổ", close), -1, -2);
        if (!query.isEmpty()) root.addView(button("Bỏ lọc " + query, () -> { query = ""; home(); }));
        makeList(false);
        filter();
        if (library.isEmpty()) root.addView(button("Thêm bài hát", () -> form(null)), -1, -2);
        for (int i = 0; i < matches.size(); i++) if (matches.get(i).id == lastId) focusRow(i);
    }

    private void options() {
        page("Tùy chọn", this::home, null, null);
        LinearLayout group = body();
        option(group, "Thêm bài hát", () -> form(null));
        option(group, "Tìm kiếm trực tuyến", () -> onlineForm(query));
        if (activity != null) option(group, "Nhập tệp lời bài hát", this::pickText);
        option(group, "Đóng", close);
    }

    private void find() {
        page("Tìm bài hát", this::home, "Giọng nói", this::voice);
        search = new EditText(context);
        search.setHint("Tên bài hát, ca sĩ hoặc tác giả");
        search.setTextColor(ink);
        search.setHintTextColor(accent);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setText(query);
        search.setSelection(query.length());
        root.addView(search, -1, -2);
        root.addView(button("Tìm kiếm trực tuyến", () -> onlineForm(query)), -1, -2);
        makeList(false);
        filter();
        watch(search, value -> { query = value; filter(); });
        search.setOnEditorActionListener((v, action, event) -> {
            if (event == null || event.getAction() == 0) {
                hideKeyboard();
                if (!matches.isEmpty()) focusRow(0);
                else notice("Không tìm thấy bài trong máy");
            }
            return true;
        });
        search.requestFocus();
    }

    private void watch(EditText box, Consumer<String> changed) {
        box.addTextChangedListener(new TextWatcher() {
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                changed.accept(text.toString());
            }
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void afterTextChanged(Editable text) {}
        });
    }

    private void filter() {
        String key = KhoLoi.chuanHoa(query);
        matches.clear();
        for (Song item : library) if (item.key.contains(key)) matches.add(item);
        ((BaseAdapter) rows.getAdapter()).notifyDataSetChanged();
        status.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
        status.setText(library.isEmpty() ? "Chưa có bài hát" : "Không tìm thấy bài trong máy");
    }

    private void voice() {
        if (!ReaderAccess.enabled(context)) { close.run(); return; }
        cancelSpeech();
        hideKeyboard();
        int ticket = speechId;
        stopListening = PluginHostBridge.listenForLyricsQuery(this, text -> {
            if (disposed || ticket != speechId || search == null) return;
            stopListening = null;
            if (text == null || text.trim().isEmpty()) {
                notice("Không nghe rõ. Hãy thử lại hoặc nhập tên bài.");
                return;
            }
            search.setText(text.trim());
            search.setSelection(search.length());
            if (matches.isEmpty()) online(query);
            else focusRow(0);
        });
        if (stopListening == null) {
            speechId++;
            notice("Nhập giọng nói chưa sẵn sàng. Hãy nhập tên bài.");
        }
    }

    private void makeList(boolean lines) {
        final Song displayed = song;
        rows = new ListView(context);
        rows.setDivider(null);
        rows.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return lines ? displayed.lines.size() : matches.size(); }
            @Override public Object getItem(int index) { return lines ? displayed.lines.get(index) : matches.get(index); }
            @Override public long getItemId(int index) { return lines ? index : matches.get(index).id; }
            @Override public boolean hasStableIds() { return true; }

            @Override public View getView(int index, View old, ViewGroup parent) {
                TextView row = old == null ? label("", lines ? 22 : 18) : (TextView) old;
                row.setMinHeight(dp(56));
                row.setText(lines ? displayed.lines.get(index) : matches.get(index).label);
                row.setBackgroundColor(lines && index == position ? tint : paper);
                int token = generation;
                row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo node) {
                        super.onInitializeAccessibilityNodeInfo(view, node);
                        if (token != generation || disposed || index >= getCount()) return;
                        String[] labels = lines ? lineActions(index) : SONG_ACTIONS;
                        for (int i = 0; i < labels.length; i++)
                            node.addAction(new AccessibilityNodeInfo.AccessibilityAction(0x7f0e5000 + i, labels[i]));
                    }

                    @Override public boolean performAccessibilityAction(View view, int action, Bundle args) {
                        int id = action - 0x7f0e5000;
                        if (token == generation && !busy && index < getCount()
                                && id >= 0 && id < (lines ? lineActions(index).length : SONG_ACTIONS.length)) {
                            if (lines) lineAction(index, id);
                            else songAction(matches.get(index), id);
                            return true;
                        }
                        return super.performAccessibilityAction(view, action, args);
                    }

                    @Override public void sendAccessibilityEvent(View view, int type) {
                        if (lines && token == generation && type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                            select(index);
                        super.sendAccessibilityEvent(view, type);
                    }
                });
                return row;
            }
        });
        rows.setOnItemClickListener((p, v, i, id) -> {
            if (busy) return;
            if (lines) { select(i); seekLinkedMusic(i); move(0); }
            else load(matches.get(i).id, 0);
        });
        rows.setOnItemLongClickListener((p, v, i, id) -> {
            if (!busy) {
                if (lines) { select(i); lineMenu(); }
                else songMenu(matches.get(i));
            }
            return true;
        });
        root.addView(rows, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void select(int target) {
        if (!reading || target == position) return;
        position = target;
        for (int i = 0; i < rows.getChildCount(); i++)
            rows.getChildAt(i).setBackgroundColor(i + rows.getFirstVisiblePosition() == target ? tint : paper);
    }

    private void focusRow(int index) {
        ListView list = rows;
        if (index < 0 || index >= list.getCount()) return;
        int token = generation;
        if (index < list.getFirstVisiblePosition() || index > list.getLastVisiblePosition())
            list.setSelection(index);
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                if (disposed || generation != token || (reading && position != index)) return true;
                View item = list.getChildAt(index - list.getFirstVisiblePosition());
                if (item != null) item.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                return true;
            }
        });
        list.invalidate();
    }

    private void load(long id, int line) {
        work(() -> db.read(id), saved -> {
            lastId = saved.id;
            song = saved;
            position = Math.max(0, Math.min(line, saved.lines.size() - 1));
            read();
        });
    }

    private void read() {
        if (!ReaderAccess.enabled(context)) { close.run(); return; }
        page(song.title, song.id == 0 && linkedAudioPath != null ? close : this::home, "Tùy chọn", () -> songMenu(song));
        reading = true;
        makeList(true);
        LinearLayout controls = bar();
        stretch(controls, button("Câu trước", () -> move(-1)));
        stretch(controls, button("Đọc lại", () -> move(0)));
        stretch(controls, button("Câu sau", () -> move(1)));
        if (linkedTimesMs != null && linkedAudioPath != null && !linkedAudioPath.isEmpty()) {
            registerPlaybackSync();
            LinearLayout syncBar = bar();
            Button followBtn = button(autoFollowLrc ? "Theo nhạc: Bật" : "Theo nhạc: Tắt", null);
            followBtn.setOnClickListener(v -> {
                autoFollowLrc = !autoFollowLrc;
                followBtn.setText(autoFollowLrc ? "Theo nhạc: Bật" : "Theo nhạc: Tắt");
                PluginHostBridge.speak(context, autoFollowLrc ? "Đã bật chạy chữ theo nhạc" : "Đã tắt chạy chữ theo nhạc", true);
            });
            stretch(syncBar, followBtn);
            stretch(syncBar, button("Lệch -0.5s", () -> {
                lyricOffsetMs -= 500L;
                PluginHostBridge.speak(context, String.format(java.util.Locale.US, "Độ lệch lời %+.1f giây", lyricOffsetMs / 1000.0), true);
            }));
            stretch(syncBar, button("Lệch +0.5s", () -> {
                lyricOffsetMs += 500L;
                PluginHostBridge.speak(context, String.format(java.util.Locale.US, "Độ lệch lời %+.1f giây", lyricOffsetMs / 1000.0), true);
            }));
            stretch(syncBar, button("0s", () -> {
                lyricOffsetMs = 0L;
                PluginHostBridge.speak(context, "Đã đặt độ lệch lời về 0 giây", true);
            }));
        }
        if (activity == null) root.addView(button("Đóng cửa sổ", close), -1, -2);
        else root.addView(button("Thao tác với câu", this::lineMenu), -1, -2);
        focusRow(position);
    }

    boolean move(int step) {
        if (!ReaderAccess.enabled(context)) return false;
        if (!reading || disposed || busy) return false;
        int target = position + step;
        if (target < 0 || target >= song.lines.size()) {
            PluginHostBridge.speak(context, target < 0 ? "Đầu bài" : "Cuối bài", false);
        } else if (step == 0) {
            PluginHostBridge.speak(context, song.lines.get(position), true);
        } else {
            select(target);
            focusRow(target);
        }
        return true;
    }

    private void confirm(String title, Runnable yes, Runnable no) {
        page(title, no, null, null);
        LinearLayout group = body();
        option(group, "Hủy", no);
        option(group, "Xác nhận", yes);
    }

    private void save(Song value, int at) {
        if (value.lines.isEmpty() || value.text().trim().isEmpty()) {
            notice("Cần giữ ít nhất một câu hát");
            return;
        }
        work(() -> db.save(value), id -> {
            lastId = id;
            position = Math.max(0, Math.min(at, value.lines.size() - 1));
            draft = null;
            query = "";
            if (!ReaderAccess.enabled(context)) { close.run(); return; }
            reload(id);
        });
    }

    private void form(Song old) {
        Runnable leave = () -> {
            draft = null;
            if (song == null) home(); else read();
        };
        page(old == null ? "Thêm bài hát" : "Sửa thông tin", leave, null, null);
        editing = true;
        LinearLayout group = body();
        String[] values = old != null ? new String[]{old.title, old.artist, old.author, old.original}
            : draft != null ? draft : new String[]{"", "", "", ""};
        if (old == null) draft = values;
        EditText title = field(group, "Tên bài hát", values[0], false);
        EditText artist = field(group, "Ca sĩ", values[1], false);
        EditText author = field(group, "Tác giả", values[2], false);
        watch(title, v -> values[0] = v);
        watch(artist, v -> values[1] = v);
        watch(author, v -> values[2] = v);
        if (old == null) watch(field(group, "Lời bài hát", values[3], true), v -> values[3] = v);
        option(group, "Lưu", () -> {
            if (values[3].length() > 120000) { notice("Lời quá dài. Hãy chia thành nhiều bài."); return; }
            if (values[0].trim().isEmpty() || values[3].trim().isEmpty()) {
                notice("Cần nhập tên bài và lời bài hát");
                return;
            }
            save(new Song(old == null ? 0 : old.id, old == null ? 0 : old.revision, values[0],
                    values[1], values[2], old == null ? "Tự nhập" : old.source, values[3],
                    old == null ? KhoLoi.tachCau(values[3]) : old.lines), old == null ? 0 : position);
        });
    }

    private static final String[] SONG_ACTIONS = {
        "Tách câu toàn bài", "Sửa thông tin bài", "Chia sẻ", "Xóa bài", "Bỏ chấm thừa"
    };

    private void songMenu(Song s) {
        page(s.title, song == null ? this::home : this::read, null, null);
        LinearLayout group = body();
        if (song != null && song.id == 0) option(group, "Lưu vào thư viện Nhắc lời", () -> save(song, position));
        if (song != null) option(group, "Thao tác với câu", this::lineMenu);
        for (int i = 0; i < SONG_ACTIONS.length; i++) {
            int action = i;
            option(group, SONG_ACTIONS[i], () -> songAction(s, action));
        }
    }

    private void songAction(Song s, int action) {
        if (s.lines.isEmpty()) {
            work(() -> db.read(s.id), full -> songAction(full, action));
            return;
        }
        Runnable cancel = song == null ? this::home : this::read;
        if (action == 1) form(s);
        else if (action == 2) {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, s.label)
                .putExtra(Intent.EXTRA_TEXT, s.label + "\n\n" + s.text() + "\n\nNguồn: " + s.source);
            try {
                context.startActivity(Intent.createChooser(send, "Chia sẻ bài hát")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                if (activity == null) close.run();
            } catch (RuntimeException unavailable) { notice("Không mở được chia sẻ"); }
        } else if (action == 3) {
            confirm("Xóa bài " + s.label + "?", () -> work(() -> {
                db.delete(s);
                return true;
            }, ok -> { song = null; lastId = 0; reload(0); }), cancel);
        } else {
            confirm(SONG_ACTIONS[action] + " cho " + s.title + "?", () -> save(s.withLines(
                action == 0 ? KhoLoi.tachCauNgan(s.lines) : KhoLoi.boChamThua(s.lines)), 0), cancel);
        }
    }

    private String[] lineActions(int i) {
        return i == song.lines.size() - 1 ? new String[]{"Sửa câu", "Xóa câu"}
            : new String[]{"Sửa câu", "Xóa câu", "Gộp với câu dưới"};
    }

    private void lineMenu() {
        int current = position;
        page("Câu " + (current + 1), this::read, null, null);
        LinearLayout group = body();
        group.addView(label(song.lines.get(current), 22));
        String[] actions = lineActions(current);
        for (int i = 0; i < actions.length; i++) {
            int action = i;
            option(group, actions[i], () -> lineAction(current, action));
        }
    }

    private void lineAction(int at, int action) {
        position = at;
        List<String> edited = new ArrayList<>(song.lines);
        if (action == 0) {
            page("Sửa câu " + (at + 1), this::read, null, null);
            editing = true;
            LinearLayout group = body();
            EditText input = field(group, "Lời bài hát", edited.get(at), true);
            option(group, "Lưu", () -> {
                List<String> parts = KhoLoi.tachCau(input.getText().toString());
                if (parts.isEmpty()) { notice("Câu hát không được để trống"); return; }
                List<String> copy = new ArrayList<>(edited);
                copy.remove(at);
                copy.addAll(at, parts);
                save(song.withLines(copy), at);
            });
        } else if (action == 1) {
            confirm("Xóa câu " + (at + 1) + "?", () -> {
                List<String> copy = new ArrayList<>(edited);
                copy.remove(at);
                save(song.withLines(copy), at);
            }, this::read);
        } else if (KhoLoi.gopCauDuoi(edited, at)) save(song.withLines(edited), at);
    }

    private final ZingSource source = new ZingSource();
    private final ZingMp3 zing = new ZingMp3(source);

    private void onlineForm(String initial) {
        page("Tìm kiếm trực tuyến", this::home, null, null);
        LinearLayout box = body();
        EditText value = field(box, "Tên bài hát", initial, false);
        option(box, "Tìm kiếm trực tuyến", () -> online(value.getText().toString()));
        value.setSelection(value.length());
        value.requestFocus();
    }

    private void online(String input) {
        if (!ReaderAccess.enabled(context)) { close.run(); return; }
        String name = KhoLoi.tenHopLe(input);
        if (name.isEmpty()) { notice("Hãy nhập tên bài hát"); return; }
        page("Đang tìm kiếm trực tuyến", this::home, "Hủy", this::home);
        int ticket = generation;
        zing.timBai(name, new ZingMp3.KetQuaTim() {
            @Override public void coKetQua(List<ZingMp3.BaiZing> results) {
                MAIN.post(() -> {
                    if (disposed || ticket != generation) return;
                    if (results.isEmpty()) { thatBai("Không tìm thấy bài hát"); return; }
                    if (results.size() == 1) { fetch(results.get(0)); return; }
                    page("Chọn bài hát trực tuyến", LyricsScreen.this::home, null, null);
                    LinearLayout group = body();
                    for (ZingMp3.BaiZing item : results.subList(0, Math.min(results.size(), 15)))
                        option(group, item.moTa(), () -> fetch(item));
                });
            }

            @Override public void thatBai(String reason) {
                MAIN.post(() -> {
                    if (disposed || ticket != generation) return;
                    onlineForm(name);
                    notice(reason);
                });
            }
        });
    }

    private void fetch(ZingMp3.BaiZing item) {
        if (!ReaderAccess.enabled(context)) { close.run(); return; }
        page("Đang lấy lời " + item.moTa(), this::home, "Hủy", this::home);
        int ticket = generation;
        zing.layLoi(item, new ZingMp3.KetQua() {
            @Override public void thanhCong(String label, String source, List<String> lines) {
                MAIN.post(() -> {
                    if (disposed || ticket != generation) return;
                    String authorPrefix = KhoLoi.ghepTen(item.tenBai, item.caSi, "") + " - Sáng tác ";
                    String author = label.startsWith(authorPrefix) ? label.substring(authorPrefix.length()) : "";
                    Song match = null;
                    for (Song value : library) if (value.label.equalsIgnoreCase(label)) match = value;
                    Song next = new Song(match == null ? 0 : match.id, match == null ? 0 : match.revision,
                        item.tenBai, item.caSi, author, source, String.join("\n", lines), lines);
                    if (match == null) save(next, 0);
                    else confirm("Ghi đè bài " + label + "?", () -> save(next, 0), LyricsScreen.this::home);
                });
            }

            @Override public void thatBai(String reason) {
                MAIN.post(() -> {
                    if (disposed || ticket != generation) return;
                    home();
                    notice(reason);
                });
            }
        });
    }

    private void pickText() {
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT);
        } catch (RuntimeException unavailable) {
            notice("Không mở được trình chọn tệp");
        }
    }

    void importText(Intent intent) {
        if (!ReaderAccess.enabled(context)) { close.run(); return; }
        android.net.Uri uri = intent.getData();
        if (uri == null || !"content".equals(uri.getScheme())) return;
        work(() -> {
            android.content.ContentResolver resolver = context.getContentResolver();
            String name = "";
            try (android.database.Cursor cursor = resolver.query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0))
                    name = cursor.getString(0).replaceFirst("(?i)\\.txt$", "");
            }
            StringBuilder text = new StringBuilder();
            try (java.io.InputStream input = resolver.openInputStream(uri)) {
                if (input == null) throw new java.io.IOException();
                java.io.Reader reader = new java.io.InputStreamReader(input,
                    java.nio.charset.StandardCharsets.UTF_8.newDecoder());
                char[] chunk = new char[4096];
                int size;
                while ((size = reader.read(chunk)) != -1) {
                    if (text.length() + size > 120000) throw new java.io.IOException();
                    text.append(chunk, 0, size);
                }
            }
            String[] fields = KhoLoi.tachTen(name);
            return new String[]{fields[0], fields[1], fields[2], text.toString().replaceFirst("^\uFEFF", "")};
        }, values -> { draft = values; form(null); });
    }
}
