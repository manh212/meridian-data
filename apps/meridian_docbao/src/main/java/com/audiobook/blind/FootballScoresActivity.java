package com.audiobook.blind;


import android.app.*;
import android.content.Intent;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static com.audiobook.blind.DigitalFootballData.*;

public final class FootballScoresActivity extends DocBaoScreen {
    static final String COMMAND = "football_voice";
    private static final int SPEAK_REQUEST = 6616;
    private static final int LIMIT = 30;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final ExecutorService worker = Executors.newFixedThreadPool(3);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String, Button> visibleButtons = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> leagues = new LinkedHashMap<>();
    private final LinkedHashSet<String> favorites = new LinkedHashSet<>();
    private final LinkedHashSet<String> favoriteLeagues = new LinkedHashSet<>();
    private final LinkedHashSet<String> favoriteMatches = new LinkedHashSet<>();
    private EditText queryInput;
    private String todayFilter; // null = explicit section, otherwise an optional filter on the current daily board
    private Future<?> pendingLoad;
    // Only unfiltered day pages for multi-day lookups. Never cache typed text or filtered results.
    private static final class DayPage {
        final List<Match> matches;
        final long time = SystemClock.elapsedRealtime();
        DayPage(List<Match> matches) { this.matches = matches; }
    }
    private final Map<LocalDate, DayPage> boardCache = new ConcurrentHashMap<>();
    private LinearLayout body;
    private ScrollView scroll;
    private TextView title, status;
    private static final String[] SECTIONS = {"Lịch thi đấu", "Tỷ số trực tiếp", "Kết quả bóng đá", "Bảng xếp hạng"};
    private Button options, previousMatch, nextMatch, detailOptions, detailBack;
    private AlertDialog detailMenu;
    private Spinner picker;
    private String scopedText = "";
    private boolean includeAdjacentDay;
    private String standingsQuery = "";
    private LinearLayout browseHeader, detailHeader, browseFooter, detailFooter;
    private boolean detailVisible;
    private UtilityPlayback detailPlayback;
    private UtilityVoice voice;
    private LocalDate day, through;
    private boolean exactDay, active, loading, showFavorites, showFavoriteMatches;
    private int mode = DigitalFootballVoice.HOME, page, ticket;
    private String league = "", team = "", region = "", fixture = "";
    private List<String> standingsLeagues = Collections.emptyList();
    private String detailSection = "";
    private final Deque<Runnable> boardHistory = new ArrayDeque<>();
    private DigitalFootballData.Detail detail;
    private List<Match> rows = Collections.emptyList();
    private List<Match> lastBoard = Collections.emptyList();
    private UtilityPlayback boardPlayback, cuePlayback;
    private LinearLayout player;
    private Button updated, tracked;
    private String refreshTime = "";
    private Match trackedMatch;
    private DocBaoAppearance app;
    private long liveRequestStarted;
    private final Runnable liveRefresh = () -> {
        if (active && mode == LIVE && !detailVisible && !loading) loadBoard(false);
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = new DocBaoAppearance(this);
        app.applyWindowBars(hostActivity());
        favorites.addAll(getPreferences(MODE_PRIVATE).getStringSet("teams", Collections.emptySet()));
        favoriteLeagues.addAll(getPreferences(MODE_PRIVATE).getStringSet("favorite_leagues", Collections.emptySet()));
        favoriteMatches.addAll(getPreferences(MODE_PRIVATE).getStringSet("favorite_matches", Collections.emptySet()));
        boardPlayback = new UtilityPlayback(this, () -> {});
        cuePlayback = new UtilityPlayback(this, () -> {});
        detailPlayback = new UtilityPlayback(this, () -> { boardPlayback.refresh(); cuePlayback.refresh(); });
        build();
        voice = new UtilityVoice(this, status, SPEAK_REQUEST, "Nói lịch thi đấu, tỷ số, kết quả hoặc tên đội", text -> {
            queryInput.setText(text);
            submitSearch(text);
        });
        int kind = UtilityChrome.requested(this, UtilityChrome.FOOTBALL);
        if (kind == UtilityChrome.FOOTBALL) openToday("");
        else open(kind - UtilityChrome.FOOTBALL - 1, null, "");
        consume(getIntent());
        if (getIntent().getBooleanExtra("open_search", false)) queryInput.requestFocus();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consume(intent);
    }

    private void consume(Intent intent) {
        String command = intent.getStringExtra(COMMAND);
        if (command != null) {
            intent.removeExtra(COMMAND);
            handleVoice(command);
        }
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(app.background);
        root.setFitsSystemWindows(true);
        browseHeader = new LinearLayout(this);
        browseHeader.setOrientation(LinearLayout.VERTICAL);
        picker = UtilityChrome.picker(this, UtilityChrome.requested(this, UtilityChrome.FOOTBALL));
        browseHeader.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        queryInput = new EditText(this);
        browseHeader.addView(UtilityChrome.searchBar(this, queryInput, "Đội, giải hoặc trận",
                this::submitSearch, () -> { stopReading(); voice.start(); }));
        LinearLayout filters = new LinearLayout(this);
        UtilityChrome.button(filters, "Làm mới", this::reload, 1f);
        options = UtilityChrome.button(filters, "Tùy chọn khác", this::showOptions, 1f);
        browseHeader.addView(filters);
        root.addView(browseHeader);
        title = text("", 17);
        detailOptions = new Button(this);
        detailOptions.setOnClickListener(v -> showOptions());
        detailHeader = UtilityChrome.readerHeader(this, title, detailOptions);
        root.addView(detailHeader);
        detailBack = button("Quay lại", this::back);
        root.addView(detailBack);
        status = text("", 14);
        status.setPadding(dp(8), dp(4), dp(8), dp(4));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status);
        updated = button("", () -> { if (!refreshTime.isEmpty()) { stopReading(); speak(refreshTime); } });
        updated.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        updated.setContentDescription("Nghe thời điểm làm mới dữ liệu");
        updated.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        updated.setVisibility(View.GONE);
        root.addView(updated);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(6), 0, dp(6), 0);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        browseFooter = new LinearLayout(this);
        browseFooter.setOrientation(LinearLayout.VERTICAL);
        player = boardPlayback.controls(null, null);
        browseFooter.addView(player);
        LinearLayout paging = new LinearLayout(this);
        UtilityChrome.button(paging, "Trang trước", () -> pageBy(-1), 1f);
        UtilityChrome.button(paging, "Trang sau", () -> pageBy(1), 1f);
        tracked = UtilityChrome.button(paging, "Trận theo dõi", this::showTrackedMatch, 1f);
        browseFooter.addView(paging);
        browseFooter.addView(UtilityChrome.navigation(this, picker));
        root.addView(browseFooter);
        ReadingBar matchBar = new ReadingBar(this);
        previousMatch = matchBar.slot("Trận trước", ReadingBar.PREV, () -> moveMatch(-1));
        detailPlayback.controls(matchBar, null, null, null, null);
        nextMatch = matchBar.slot("Trận sau", ReadingBar.NEXT, () -> moveMatch(1));
        detailFooter = UtilityChrome.readerFooter(this, matchBar);
        root.addView(detailFooter);
        showDetailChrome(false);
        setContentView(root);
    }

    private TextView text(String label, int sp) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(sp);
        view.setTextColor(app.ink);
        return view;
    }

    private Button button(String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        app.styleCardButton(button);
        button.setTextSize(14);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void showDetailChrome(boolean show) {
        closeDetailMenu();
        detailBack.setVisibility(show ? View.VISIBLE : View.GONE);
        detailVisible = show;
        title.setVisibility(show ? View.VISIBLE : View.GONE);
        detailHeader.setVisibility(show ? View.VISIBLE : View.GONE);
        detailFooter.setVisibility(show ? View.VISIBLE : View.GONE);
        browseHeader.setVisibility(show ? View.GONE : View.VISIBLE);
        browseFooter.setVisibility(show ? View.GONE : View.VISIBLE);
        if (!show) {
            detailPlayback.clear();
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        readerMode();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void clearBody() {
        body.removeAllViews();
        visibleButtons.clear();
    }

    private void readerMode() {
        player.setVisibility(mode >= 0 ? View.VISIBLE : View.GONE);
        tracked.setVisibility(mode == LIVE ? View.VISIBLE : View.GONE);
        updated.setVisibility(!detailVisible && mode == LIVE && !refreshTime.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void open(int target, LocalDate date, String query) {
        open(target, date, query, null);
    }

    private void open(int target, LocalDate date, String query, DigitalFootballVoice command) {
        open(target, date, query, command, null);
    }

    private void openToday(String filter) {
        open(LIVE, null, "", null, filter);
    }

    private void open(int target, LocalDate date, String query, DigitalFootballVoice command, String filter) {
        voice.cancelPending();
        todayFilter = filter;
        scopedText = filter == null && command == null && target != TABLE ? fold(query) : "";
        includeAdjacentDay = (target == SCHEDULE || target == RESULTS) && command == null && date == null;
        standingsQuery = target == TABLE ? query : "";
        stopReading();
        showDetailChrome(false);
        handler.removeCallbacks(liveRefresh);
        boardHistory.clear();
        leagues.clear();
        scroll.scrollTo(0, 0);
        if (filter == null && query.isEmpty()) queryInput.setText("");
        mode = target;
        if (target == LIVE) refreshTime = "";
        readerMode();
        boardPlayback.clear();
        page = 0;
        detail = null;
        exactDay = date != null || query.isEmpty() || !scopedText.isEmpty();
        day = date == null ? today() : date;
        through = command == null ? null : command.through;
        league = "";
        team = "";
        region = "";
        fixture = "";
        standingsLeagues = Collections.emptyList();
        showFavorites = false;
        showFavoriteMatches = false;
        rows = Collections.emptyList();
        lastBoard = Collections.emptyList();
        clearBody();
        options.setVisibility(View.VISIBLE);
        setModeHeading();
        if (target == TABLE) requestLeagues(query, true);
        else if (command != null && !query.isEmpty()) findTeamsOrLeagues(query, false, command);
        else loadBoard(true);
    }

    private void setModeHeading() {
        title.setText(todayFilter != null ? "Bóng đá hôm nay"
                : mode == SCHEDULE ? "Các trận đấu tiếp theo" : SECTIONS[mode]);
        UtilityChrome.reflect(picker, todayFilter != null ? UtilityChrome.FOOTBALL : UtilityChrome.FOOTBALL + 1 + mode);
    }

    private void reload() {
        if (mode == DigitalFootballVoice.HOME) return;
        if (detail != null) { showDetail(detail.match, false); return; }
        if (mode == TABLE) {
            if (league.isEmpty()) open(TABLE, null, standingsQuery);
            else showStandings(league, false);
            return;
        }
        boardCache.clear();
        loadBoard(true);
    }

    private void loadBoard(boolean manual) {
        handler.removeCallbacks(liveRefresh);
        status.setAccessibilityLiveRegion(manual ? View.ACCESSIBILITY_LIVE_REGION_POLITE
                : View.ACCESSIBILITY_LIVE_REGION_NONE);
        final int target = mode;
        if (target == LIVE) liveRequestStarted = SystemClock.elapsedRealtime();
        if (manual && visibleButtons.isEmpty()) status.setText("Đang tải dữ liệu bóng đá…");
        final LocalDate requestedDay = day, requestedEnd = through;
        final boolean dailyBoard = todayFilter != null;
        final boolean adjacent = includeAdjacentDay;
        final String filter = scopedText;
        boolean allDays = !exactDay && target != LIVE;
        execute(() -> {
            if (target == LIVE) return board(today(), dailyBoard ? 1 : 2);
            if (!allDays) {
                List<Match> list = new ArrayList<>(board(requestedDay, 1));
                if (requestedEnd != null && requestedEnd.isAfter(requestedDay))
                    list.addAll(board(requestedEnd, 1));
                else if (adjacent && requestedDay.equals(today()) && list.stream().noneMatch(m ->
                        (target == RESULTS ? m.phase == RESULTS : remaining(m, ZonedDateTime.now(ZONE)))
                        && (filter.isEmpty() || inTodaySearch(m, filter)))) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    list.addAll(board(requestedDay.plusDays(target == RESULTS ? -1 : 1), 1));
                }
                return list;
            }
            return range(target);
        }, data -> {
            remember(data);
            lastBoard = data;
            renderBoard(data);
            if (target == LIVE) {
                refreshTime = "Dữ liệu làm mới lúc " + ZonedDateTime.now(ZONE).format(DateTimeFormatter.ofPattern("HH:mm:ss")) + ".";
                updated.setText(refreshTime);
                readerMode();
                scheduleRefresh();
            }
        }, error -> {
            if (target == LIVE) scheduleRefresh();
        });
    }

    private List<Match> range(int target) throws Exception {
        LocalDate now = today();
        int direction = target == RESULTS ? -1 : 1;
        List<Match> matches = new ArrayList<>();
        java.io.IOException failure = null;
        int loaded = 0;
        for (int i = 0; i <= 7; i++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            LocalDate d = now.plusDays((long) direction * i);
            List<Match> found;
            DayPage cached = boardCache.get(d);
            if (cached != null && SystemClock.elapsedRealtime() - cached.time < 30000) found = cached.matches;
            else {
                try {
                    found = board(d, 1);
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    if (boardCache.size() >= 16) boardCache.clear();
                    boardCache.put(d, new DayPage(found));
                } catch (java.io.IOException error) {
                    failure = error;
                    continue;
                }
            }
            matches.addAll(found);
            loaded++;
        }
        if (loaded == 0 && failure != null) throw failure;
        return matches;
    }

    private void remember(List<Match> data) {
        for (Match match : data) if (!match.table.isEmpty()) leagues.putIfAbsent(match.league, match.table);
    }

    private void renderBoard(List<Match> data) {
        ZonedDateTime cutoff = ZonedDateTime.now(ZONE);
        Map<String, Match> visible = new LinkedHashMap<>();
        for (Match m : data) {
            if (!scopedText.isEmpty() && !inTodaySearch(m, scopedText)) continue;
            if (mode == SCHEDULE && !remaining(m, cutoff)) continue;
            if (mode == RESULTS && m.phase != RESULTS) continue;
            if (todayFilter != null) {
                if (m.phase != LIVE && m.phase != RESULTS && !remaining(m, cutoff)) continue;
                if (!todayFilter.isEmpty() && !inTodaySearch(m, todayFilter)) continue;
            } else if (mode == LIVE && m.phase != LIVE) continue;
            if (!league.isEmpty() && !league.equals(m.league)) continue;
            if (!region.isEmpty() && !region.equals(regionName(m.league))) continue;
            if (!team.isEmpty() && !plays(m, team)) continue;
            if (!fixture.isEmpty() && !matchesFixture(m, fixture)) continue;
            if (showFavorites && favorites.stream().noneMatch(name -> plays(m, name))) continue;
            if (showFavoriteMatches && !favoriteMatches.contains(m.id)) continue;
            visible.putIfAbsent(m.id, m);
        }
        rows = new ArrayList<>(visible.values());
        Comparator<Match> order = Comparator.comparing((Match m) -> m.date).thenComparing(m -> m.time)
                .thenComparing(m -> m.league);
        if (mode == RESULTS) order = order.reversed();
        if (mode == LIVE) order = Comparator.comparing((Match m) -> m.league).thenComparing(m -> m.time);
        if (todayFilter != null) order = Comparator.comparingInt((Match m) ->
                m.phase == LIVE ? 0 : m.phase == SCHEDULE ? 1 : 2)
                .thenComparing(m -> m.phase == SCHEDULE ? m.time : "");
        rows.sort(order);
        renderRows();
        if (!boardPlayback.playing()) {
            List<String> spokenLines = new ArrayList<>();
            for (Match row : rows) spokenLines.add(cardLabel(row, " "));
            boardPlayback.load(title.getText().toString(), spokenLines);
        }
        String scope = !league.isEmpty() ? league : !team.isEmpty() ? team : !fixture.isEmpty() ? "Kết quả tìm trận" : showFavorites ? "Đội yêu thích"
                : showFavoriteMatches ? "Trận yêu thích" : !region.isEmpty() ? region : mode == LIVE ? "Tất cả trận đang đá" : (rows.isEmpty() ? day : rows.get(0).date).format(DATE);
        if (!scopedText.isEmpty()) scope = "Kết quả tìm kiếm: " + (mode == LIVE ? "đang đá" : scope);
        if (todayFilter != null) {
            int live = 0;
            for (Match m : rows) if (m.phase == LIVE) live++;
            if (rows.isEmpty()) status.setText(todayFilter.isEmpty()
                    ? "Nguồn chưa có trận nào hôm nay." : "Không có trận phù hợp trong dữ liệu hôm nay.");
            else status.setText((todayFilter.isEmpty() ? "Hôm nay" : "Kết quả hôm nay")
                    + ": " + rows.size() + " trận, " + live + " đang đá.");
        } else if (!rows.isEmpty()) {
            status.setText(scope + ". " + rows.size() + " trận.");
        } else if (!scopedText.isEmpty()) status.setText("Không có trận phù hợp trong mục đang xem.");
        else if (mode == LIVE) status.setText(scope + ". Hiện không có trận nào đang diễn ra.");
        else if (mode == SCHEDULE && exactDay && day.equals(today())) status.setText(scope + ". Hôm nay không còn trận nào sắp diễn ra.");
        else status.setText(scope + ". Chưa có trận phù hợp trong dữ liệu đã tải.");
    }

    private static boolean plays(Match match, String name) {
        String key = teamKey(name);
        return teamKey(match.home).equals(key) || teamKey(match.away).equals(key);
    }

    private String cardLabel(Match match, String separator) {
        boolean followed = mode == LIVE && FootballFollowService.follows(match.id);
        return FootballTracking.card(match, !exactDay || through != null,
                followed ? FootballFollowService.snapshot(match.id) : Collections.emptyMap(), followed, separator);
    }

    private void renderRows() {
        int pages = Math.max(1, (rows.size() + LIMIT - 1) / LIMIT);
        page = Math.min(page, pages - 1);
        List<Match> current = rows.subList(page * LIMIT, Math.min(rows.size(), (page + 1) * LIMIT));
        List<String> wanted = new ArrayList<>();
        for (Match match : current) wanted.add(match.id);
        boolean rebuild = !wanted.equals(new ArrayList<>(visibleButtons.keySet()));
        int position = scroll.getScrollY();
        if (rebuild) clearBody();
        for (Match match : current) {
            Button item = visibleButtons.get(match.id);
            String label = cardLabel(match, "\n");
            if (item == null) {
                item = button(label, () -> {});
                item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                item.setPadding(dp(12), dp(10), dp(12), dp(10));
                item.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
                visibleButtons.put(match.id, item);
                body.addView(item);
            } else if (!label.contentEquals(item.getText())) item.setText(label);
            item.setOnClickListener(v -> showDetail(match));
            item.setOnLongClickListener(v -> { matchActions(match); return true; });
            item.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            AccessibilityNodeInfo.ACTION_LONG_CLICK, "Theo dõi và yêu thích"));
                }
            });
        }
        if (rebuild && mode == LIVE && position != 0) scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void pageBy(int step) {
        if (detail != null || mode == TABLE || mode < 0) return;
        int end = Math.max(0, (rows.size() - 1) / LIMIT);
        int desired = Math.max(0, Math.min(end, page + step));
        if (desired != page) {
            page = desired;
            renderRows();
            scroll.scrollTo(0, 0);
            title.announceForAccessibility("Trang " + (page + 1) + " trên " + (end + 1));
        }
    }

    private void closeDetailMenu() {
        AlertDialog old = detailMenu;
        detailMenu = null;
        if (old != null) old.dismiss();
    }

    private void trackDetailMenu(AlertDialog menu) {
        if (!detailVisible) return;
        detailMenu = menu;
        menu.setOnDismissListener(d -> {
            if (detailMenu != menu) return;
            detailMenu = null;
            if (detailVisible) UtilityChrome.restoreReaderFocus(detailOptions);
        });
    }

    private void showOptions() {
        if (detailMenu != null) return;
        if (detail != null) {
            List<String> labels = new ArrayList<>();
            if (detail.match.phase == LIVE) labels.add("Cài đặt theo dõi dữ liệu");
            labels.addAll(detail.tabs.keySet());
            labels.add("Theo dõi đội");
            if (detail.match.phase == LIVE) labels.add(FootballFollowService.follows(detail.match.id) ? "Dừng theo dõi trận" : "Theo dõi trận");
            trackDetailMenu(new AlertDialog.Builder(this).setTitle("Tùy chọn khác").setItems(labels.toArray(new String[0]), (d, i) -> {
                if (!detailVisible || detail == null || detailMenu != d) return;
                closeDetailMenu();
                String choice = labels.get(i);
                if (detail.tabs.containsKey(choice)) loadDetailTab(choice);
                else if (choice.equals("Theo dõi đội")) showMatchTeams(detail.match);
                else if (choice.equals("Cài đặt theo dõi dữ liệu")) trackingOptions();
                else toggleFollow(detail.match);
            }).show());
            return;
        }
        if (mode == TABLE) {
            trackDetailMenu(new AlertDialog.Builder(this).setTitle("Tùy chọn khác")
                    .setItems(new String[]{"Chọn giải đấu", "Tìm giải đấu", "Giải yêu thích"}, (d, i) -> {
                        if (detailVisible) closeDetailMenu();
                        if (i == 0) open(TABLE, null, "");
                        else if (i == 1) askLeague();
                        else chooseFavoriteLeague();
                    }).show());
            return;
        }
        List<String> labels = new ArrayList<>();
        if (mode == LIVE) labels.add("Cài đặt theo dõi dữ liệu");
        else labels.add("Theo ngày");
        labels.add("Theo giải đấu");
        if (mode != LIVE) labels.add("Theo khu vực");
        labels.add("Theo đội bóng");
        labels.add("Theo đội yêu thích");
        labels.add("Giải yêu thích");
        labels.add("Trận yêu thích");
        labels.add("Tìm đội bóng");
        if (mode == LIVE) labels.add("Tất cả trận đang đá");
        new AlertDialog.Builder(this).setTitle("Tùy chọn khác").setItems(labels.toArray(new String[0]), (d, i) -> {
            switch (labels.get(i)) {
                case "Theo ngày": chooseDay(); break;
                case "Theo giải đấu": requestLeagues("", false); break;
                case "Theo khu vực": chooseRegion(); break;
                case "Theo đội bóng": askTeam(false); break;
                case "Theo đội yêu thích": favoriteChoices(); break;
                case "Giải yêu thích": chooseFavoriteLeague(); break;
                case "Trận yêu thích": showFavoriteMatches(); break;
                case "Tìm đội bóng": askTeam(true); break;
                case "Cài đặt theo dõi dữ liệu": trackingOptions(); break;
                default: open(LIVE, null, "");
            }
        }).show();
    }

    private void trackingOptions() {
        Set<String> selected = FootballTracking.choices(this);
        List<String> labels = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < FootballTracking.LABELS.length; i++) {
            if (FootballTracking.LABELS[i].isEmpty()) continue;
            labels.add(FootballTracking.LABELS[i]);
            keys.add(Integer.toString(i));
        }
        boolean[] checked = new boolean[keys.size()];
        for (int i = 0; i < checked.length; i++) checked[i] = selected.contains(keys.get(i));
        new AlertDialog.Builder(this).setTitle("Cài đặt theo dõi dữ liệu")
                .setMultiChoiceItems(labels.toArray(new String[0]), checked, (d, index, on) -> {
                    String key = keys.get(index);
                    if (on) selected.add(key); else selected.remove(key);
                }).setPositiveButton("Lưu", (d, i) -> FootballTracking.save(this, selected))
                .setNegativeButton("Hủy", null).show();
    }

    private void showTrackedMatch() {
        Match match = trackedMatch != null ? trackedMatch : lastBoard.stream()
                .filter(row -> FootballFollowService.follows(row.id)).findFirst().orElse(null);
        if (match == null || !FootballFollowService.follows(match.id)) {
            announce("Hãy chọn một trận đang diễn ra để theo dõi.");
            return;
        }
        List<String> metrics = new ArrayList<>();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, metrics);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(match.teams())
                .setAdapter(adapter, null)
                .setPositiveButton("Chi tiết trận đấu", (d, i) -> showDetail(match))
                .setNegativeButton("Quay lại", null).create();
        Runnable refreshRows = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing() || isFinishing()) return;
                List<String> latest = new ArrayList<>(FootballFollowService.snapshot(match.id).values());
                if (latest.isEmpty()) latest.add(FootballFollowService.follows(match.id)
                        ? "Chưa có thông số được chọn hoặc nguồn đang cập nhật."
                        : "Trận này hiện đã dừng theo dõi.");
                if (!latest.equals(metrics)) {
                    metrics.clear();
                    metrics.addAll(latest);
                    adapter.notifyDataSetChanged();
                }
                handler.postDelayed(this, FootballTracking.REFRESH_MS);
            }
        };
        dialog.setOnDismissListener(d -> handler.removeCallbacks(refreshRows));
        dialog.show();
        dialog.getListView().setOnItemClickListener((parent, view, index, id) -> {
            if (index < metrics.size()) { stopReading(); speak(metrics.get(index)); }
        });
        refreshRows.run();
    }

    private void chooseDay() {
        LocalDate now = today();
        List<LocalDate> days = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int i = 0; i <= 7; i++) {
            LocalDate option = now.plusDays(mode == RESULTS ? -i : i);
            days.add(option);
            labels.add(i == 0 ? "Hôm nay" : i == 1 ? (mode == RESULTS ? "Hôm qua" : "Ngày mai") : option.format(DATE));
        }
        new AlertDialog.Builder(this).setTitle("Theo ngày").setItems(labels.toArray(new String[0]),
                (d, i) -> {
                    rememberBoard();
                    exactDay = true;
                    day = days.get(i);
                    through = null;
                    page = 0;
                    loadBoard(true);
                }).show();
    }

    private void rememberBoard() {
        String previousFilter = todayFilter, previousScoped = scopedText;
        boolean previousAdjacent = includeAdjacentDay;
        scopedText = "";
        includeAdjacentDay = false;
        todayFilter = null;
        setModeHeading();
        List<Match> matches = lastBoard;
        if (matches.isEmpty()) return;
        String previousTeam = team, previousLeague = league, previousRegion = region, previousFixture = fixture;
        fixture = "";
        LocalDate previousDay = day, previousEnd = through;
        boolean previousExact = exactDay, previousFavorites = showFavorites, previousMatches = showFavoriteMatches;
        int previousPage = page;
        if (boardHistory.size() == 10) boardHistory.removeLast();
        boardHistory.push(() -> {
            stopReading();
            ticket++;
            loading = false;
            todayFilter = previousFilter;
            scopedText = previousScoped;
            includeAdjacentDay = previousAdjacent;
            setModeHeading();
            team = previousTeam;
            league = previousLeague;
            region = previousRegion;
            fixture = previousFixture;
            day = previousDay;
            through = previousEnd;
            exactDay = previousExact;
            showFavorites = previousFavorites;
            showFavoriteMatches = previousMatches;
            page = previousPage;
            lastBoard = matches;
            renderBoard(matches);
            scheduleRefresh();
        });
    }

    private static String regionName(String league) {
        int separator = league.indexOf(':');
        return separator > 0 ? league.substring(0, separator).trim() : "";
    }

    private void chooseRegion() {
        int target = mode;
        execute(() -> range(target), available -> {
            Map<String, String> regions = new TreeMap<>();
            for (Match match : available) {
                if (target == RESULTS && match.phase != RESULTS) continue;
                if (target == SCHEDULE && !remaining(match, ZonedDateTime.now(ZONE))) continue;
                String name = regionName(match.league);
                if (!name.isEmpty()) regions.putIfAbsent(fold(name), name);
            }
            if (regions.isEmpty()) {
                status.setText("Nguồn hiện chưa có dữ liệu theo khu vực.");
                return;
            }
            List<String> names = new ArrayList<>(regions.values());
            new AlertDialog.Builder(this).setTitle("Theo khu vực").setItems(names.toArray(new String[0]), (d, i) -> {
                rememberBoard();
                region = names.get(i);
                league = "";
                team = "";
                showFavorites = false;
                showFavoriteMatches = false;
                exactDay = false;
                through = null;
                page = 0;
                lastBoard = available;
                renderBoard(available);
            }).show();
        }, error -> {});
    }

    private static boolean exactLeague(String name, String query) {
        return leagueKey(name).equals(leagueKey(query))
                || leagueKey(name.substring(name.indexOf(':') + 1)).equals(leagueKey(query));
    }

    private static boolean leagueMatches(String name, String query) {
        String key = leagueKey(query);
        return !key.isEmpty() && (" " + leagueKey(name) + " ").contains(" " + key + " ");
    }

    private void askLeague() {
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("Tên đội hoặc giải đấu");
        new AlertDialog.Builder(this).setTitle("Tìm đội hoặc giải đấu").setView(name)
                .setPositiveButton("Tìm", (d, i) -> requestLeagues(name.getText().toString().trim(), true))
                .setNegativeButton("Quay lại", null).show();
    }

    private void requestLeagues(String query, boolean standingsOnly) {
        if (standingsOnly) {
            standingsQuery = query;
            status.setText("Đang tải giải có bảng xếp hạng…");
        }
        execute(() -> {
            List<Match> available = new ArrayList<>(board(today(), 1));
            if (query.isEmpty()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                try { available.addAll(board(today().minusDays(1), 1)); }
                catch (java.io.IOException failure) {
                    if (available.stream().noneMatch(m -> !standingsOnly || !m.table.isEmpty())) throw failure;
                }
            }
            if (!query.isEmpty()) {
                if (available.stream().noneMatch(m -> leagueMatches(m.league, query) || plays(m, query)))
                    available.addAll(range(SCHEDULE));
                if (standingsOnly && available.stream().noneMatch(m -> leagueMatches(m.league, query) || plays(m, query)))
                    available.addAll(range(RESULTS));
            }
            return available;
        }, data -> {
            remember(data);
            LinkedHashSet<String> names = new LinkedHashSet<>();
            for (Match m : data) if (!standingsOnly || !m.table.isEmpty()) names.add(m.league);
            names.addAll(leagues.keySet());
            Set<String> teamLeagues = new HashSet<>();
            if (standingsOnly && !query.isEmpty()) {
                for (Match match : data)
                    if (!match.table.isEmpty() && plays(match, query)) teamLeagues.add(match.league);
            }
            List<String> choices = new ArrayList<>();
            for (String name : names)
                if (query.isEmpty() || leagueMatches(name, query) || teamLeagues.contains(name))
                    choices.add(name);
            choices.sort(String.CASE_INSENSITIVE_ORDER);
            if (choices.isEmpty()) { status.setText("Không tìm thấy giải phù hợp."); return; }
            Consumer<String> select = name -> {
                if (standingsOnly) showStandings(name);
                else applyLeague(name, null);
            };
            if (standingsOnly) {
                standingsLeagues = choices;
                renderStandingsLeagues();
            } else if (!query.isEmpty() && choices.size() == 1) select.accept(choices.get(0));
            else {
                status.setText("Chọn giải đấu.");
                new AlertDialog.Builder(this).setTitle(teamLeagues.isEmpty() ? "Theo giải đấu" : "Chọn giải của đội").setItems(choices.toArray(new String[0]),
                        (d, i) -> select.accept(choices.get(i))).show();
            }
        }, error -> {});
    }

    private void renderStandingsLeagues() {
        showDetailChrome(false);
        league = "";
        clearBody();
        setModeHeading();
        status.setText("Chọn giải đấu");
        for (String name : standingsLeagues) body.addView(button(name, () -> showStandings(name)));
        scroll.scrollTo(0, 0);
    }

    static String leagueKey(String name) {
        return fold(name).replace("premier league", "ngoai hang anh")
                .replace("v league", "vleague").replaceFirst("^viet nam ", "")
                .replace("giai ngoai hang anh", "ngoai hang anh")
                .replace("vo dich quoc gia tay ban nha", "la liga")
                .replace("cup c1 chau au", "champions league");
    }

    private void applyLeague(String name, LocalDate selectedDay) {
        rememberBoard();
        region = "";
        league = name;
        team = "";
        showFavorites = false;
        showFavoriteMatches = false;
        exactDay = selectedDay != null;
        if (selectedDay != null) day = selectedDay;
        page = 0;
        loadBoard(true);
    }

    private void chooseFavoriteLeague() {
        if (favoriteLeagues.isEmpty()) { announce("Chưa có giải đấu yêu thích."); return; }
        List<String> names = new ArrayList<>(favoriteLeagues);
        new AlertDialog.Builder(this).setTitle("Giải yêu thích").setItems(names.toArray(new String[0]),
                (dialog, which) -> {
                    String name = names.get(which);
                    if (mode != TABLE) applyLeague(name, null);
                    else if (leagues.containsKey(name)) showStandings(name);
                    else requestLeagues(name, true);
                }).show();
    }

    private void showFavoriteMatches() {
        if (favoriteMatches.isEmpty()) { announce("Chưa có trận đấu yêu thích."); return; }
        rememberBoard();
        team = league = region = "";
        showFavorites = false;
        showFavoriteMatches = true;
        exactDay = false;
        through = null;
        page = 0;
        loadBoard(true);
    }

    private void saveFavorite(DigitalFootballVoice command) {
        if (command.mode == DigitalFootballVoice.FAVORITE) {
            if (mode == DigitalFootballVoice.HOME) {
                open(SCHEDULE, null, "");
            }
            findTeamsOrLeagues(command.term, true, command);
            return;
        }
        int target = mode;
        List<Match> current = new ArrayList<>(lastBoard);
        execute(() -> {
            List<Match> found = new ArrayList<>(current);
            if (target == LIVE) found.addAll(board(today(), 2));
            if (found.isEmpty() || !hasFavoriteCandidate(found, command)) {
                try { found.addAll(range(SCHEDULE)); } catch (java.io.IOException ignored) {}
                if (!hasFavoriteCandidate(found, command)) found.addAll(range(RESULTS));
            }
            return found;
        }, found -> {
            Map<String, String> choices = new LinkedHashMap<>();
            List<String> exact = new ArrayList<>();
            for (Match match : found) {
                if (command.mode == DigitalFootballVoice.FAVORITE_LEAGUE) {
                    if (leagueMatches(match.league, command.term)
                            && choices.putIfAbsent(match.league, match.league) == null
                            && exactLeague(match.league, command.term)) exact.add(match.league);
                } else if (matchesFixture(match, command.term)) {
                    choices.putIfAbsent(match.id, match.label(true));
                }
            }
            if (choices.isEmpty()) { announce("Chưa tìm thấy mục phù hợp để thêm vào yêu thích."); return; }
            Consumer<String> save = key -> {
                boolean isLeague = command.mode == DigitalFootballVoice.FAVORITE_LEAGUE;
                Set<String> selected = isLeague ? favoriteLeagues : favoriteMatches;
                boolean added = selected.add(key);
                if (added) getPreferences(MODE_PRIVATE).edit().putStringSet(
                        isLeague ? "favorite_leagues" : "favorite_matches", new HashSet<>(selected)).apply();
                announce((added ? "Đã thêm vào yêu thích. " : "Đã có trong yêu thích. ") + choices.get(key));
            };
            if (exact.size() == 1) save.accept(exact.get(0));
            else if (choices.size() == 1) save.accept(choices.keySet().iterator().next());
            else {
                List<String> keys = new ArrayList<>(choices.keySet());
                new AlertDialog.Builder(this).setTitle("Chọn để thêm vào yêu thích")
                        .setItems(choices.values().toArray(new String[0]), (dialog, which) -> save.accept(keys.get(which))).show();
            }
        }, error -> {});
    }

    private static boolean hasFavoriteCandidate(List<Match> data, DigitalFootballVoice command) {
        return data.stream().anyMatch(match -> command.mode == DigitalFootballVoice.FAVORITE_LEAGUE
                ? exactLeague(match.league, command.term) : matchesFixture(match, command.term));
    }

    private static boolean matchesFixture(Match match, String term) {
        if (term.isEmpty()) return false;
        String[] clubs = fold(term).split(" (?:da voi|gap|voi|vs|va|-) ", 2);
        return clubs.length == 1 ? plays(match, term)
                : teamKey(match.home).equals(teamKey(clubs[0])) && teamKey(match.away).equals(teamKey(clubs[1]))
                || teamKey(match.away).equals(teamKey(clubs[0])) && teamKey(match.home).equals(teamKey(clubs[1]));
    }

    private void favoriteChoices() {
        List<String> labels = new ArrayList<>();
        if (!favorites.isEmpty()) labels.add("Tất cả đội yêu thích");
        labels.addAll(favorites);
        labels.add("Tìm và thêm đội");
        new AlertDialog.Builder(this).setTitle("Theo đội yêu thích").setItems(labels.toArray(new String[0]), (d, i) -> {
            String selected = labels.get(i);
            if (selected.equals("Tìm và thêm đội")) { askTeam(true); return; }
            rememberBoard();
            showFavorites = selected.equals("Tất cả đội yêu thích");
            showFavoriteMatches = false;
            team = showFavorites ? "" : selected;
            league = "";
            region = "";
            through = null;
            exactDay = false;
            page = 0;
            loadBoard(true);
        }).show();
    }

    private void askTeam(boolean favoriteActions) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Tên đội bóng");
        new AlertDialog.Builder(this).setTitle("Tìm đội bóng").setView(input)
                .setPositiveButton("Tìm", (d, i) -> {
                    String query = input.getText().toString().trim();
                    if (!query.isEmpty()) findTeamsOrLeagues(query, favoriteActions, null);
                }).setNegativeButton("Quay lại", null).show();
    }

    private void findTeamsOrLeagues(String query, boolean teamsOnly, DigitalFootballVoice command) {
        execute(() -> {
            List<Match> data = new ArrayList<>();
            if (mode == LIVE && !teamsOnly) data.addAll(board(today(), 2));
            else if (command != null && command.day != null) {
                data.addAll(board(command.day, 1));
                if (command.through != null && command.through.isAfter(command.day))
                    data.addAll(board(command.through, 1));
                if (data.stream().noneMatch(m -> plays(m, query) || leagueMatches(m.league, query)))
                    data.addAll(range(mode == RESULTS ? RESULTS : SCHEDULE));
            } else data.addAll(range(mode == RESULTS && !teamsOnly ? RESULTS : SCHEDULE));
            if (teamsOnly || data.isEmpty()) data.addAll(board(today(), 1));
            return data;
        }, data -> {
            remember(data);
            LinkedHashMap<String, Boolean> choices = new LinkedHashMap<>();
            String key = teamKey(query);
            for (Match m : data) {
                if (!teamsOnly && leagueMatches(m.league, query)) choices.put(m.league, false);
                for (String club : Arrays.asList(m.home, m.away)) {
                    String candidate = teamKey(club);
                    if (candidate.equals(key) || (" " + candidate + " ").contains(" " + key + " "))
                        choices.put(club, true);
                }
            }
            if (choices.isEmpty()) {
                if (!teamsOnly && data.stream().anyMatch(match -> matchesFixture(match, query))) {
                    rememberBoard();
                    fixture = query;
                    page = 0;
                    lastBoard = data;
                    renderBoard(data);
                    scheduleRefresh();
                } else status.setText("Chưa tìm thấy đội, giải hoặc trận phù hợp.");
                return;
            }
            List<String> labels = new ArrayList<>(choices.keySet());
            List<String> exact = new ArrayList<>();
            for (String name : labels)
                if (choices.get(name) ? teamKey(name).equals(key) : exactLeague(name, query)) exact.add(name);
            labels.sort(String.CASE_INSENSITIVE_ORDER);
            Consumer<String> pick = name -> {
                if (teamsOnly) { showTeamActions(name, command != null && command.mode == DigitalFootballVoice.FAVORITE); return; }
                LocalDate selectedDay = command == null ? null : command.day;
                if (!choices.get(name)) { applyLeague(name, selectedDay); return; }
                rememberBoard();
                team = name;
                league = "";
                region = "";
                showFavorites = false;
                showFavoriteMatches = false;
                exactDay = selectedDay != null;
                if (selectedDay != null) day = selectedDay;
                page = 0;
                if (command != null && command.nextOnly) {
                    List<Match> upcoming = new ArrayList<>(data);
                    upcoming.removeIf(m -> !plays(m, name) || !remaining(m, ZonedDateTime.now(ZONE)));
                    upcoming.sort(Comparator.comparing((Match m) -> m.date).thenComparing(m -> m.time));
                    if (!upcoming.isEmpty()) announce("Trận tiếp theo. " + upcoming.get(0).label(true));
                }
                if (selectedDay == null) {
                    lastBoard = data;
                    renderBoard(data);
                    if (mode == LIVE) loadBoard(false);
                } else loadBoard(true);
            };
            boolean addFavorite = command != null && command.mode == DigitalFootballVoice.FAVORITE;
            if ((!teamsOnly || addFavorite) && exact.size() == 1) pick.accept(exact.get(0));
            else if ((!teamsOnly || addFavorite) && labels.size() == 1) pick.accept(labels.get(0));
            else {
                String[] rendered = labels.stream().map(name -> (choices.get(name) ? "Đội: " : "Giải: ") + name).toArray(String[]::new);
                status.setText("Chọn đội hoặc giải phù hợp.");
                new AlertDialog.Builder(this).setTitle("Kết quả tìm kiếm").setItems(rendered, (d, i) -> pick.accept(labels.get(i))).show();
            }
        }, error -> {});
    }

    private void showTeamActions(String name, boolean followRequested) {
        boolean saved = favorites.contains(name);
        if (followRequested) {
            if (saved) announce(name + " đã có trong đội yêu thích.");
            else toggleTeam(name);
            return;
        }
        String[] labels = {saved ? "Bỏ theo dõi đội này" : "Theo dõi đội này", "Lịch thi đấu của đội", "Kết quả của đội"};
        new AlertDialog.Builder(this).setTitle(name).setItems(labels, (d, i) -> {
            if (i == 0) { toggleTeam(name); return; }
            int selected = i == 1 ? SCHEDULE : RESULTS;
            setTeamMode(selected, name);
        }).show();
    }

    private void setTeamMode(int selected, String name) {
        open(selected, null, "");
        team = name;
        exactDay = false;
        loadBoard(true);
    }

    private void toggleTeam(String name) {
        boolean added = favorites.add(name);
        if (!added) favorites.remove(name);
        getPreferences(MODE_PRIVATE).edit().putStringSet("teams", new LinkedHashSet<>(favorites)).apply();
        announce((added ? "Đã theo dõi " : "Đã bỏ theo dõi ") + name + ".");
        if (showFavorites) renderBoard(lastBoard);
    }

    private void matchActions(Match match) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (match.phase == LIVE) {
            labels.add(FootballFollowService.follows(match.id) ? "Dừng theo dõi trận" : "Theo dõi trận trực tiếp");
            actions.add(() -> toggleFollow(match));
        }
        labels.add(favoriteMatches.contains(match.id) ? "Bỏ trận khỏi yêu thích" : "Thêm trận vào yêu thích");
        actions.add(() -> toggleFavoriteMatch(match));
        for (String team : Arrays.asList(match.home, match.away)) {
            labels.add((favorites.contains(team) ? "Bỏ yêu thích " : "Yêu thích ") + team);
            actions.add(() -> toggleTeam(team));
        }
        new AlertDialog.Builder(this).setTitle(match.teams())
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton("Đóng", null).show();
    }

    private void toggleFavoriteMatch(Match match) {
        boolean added = favoriteMatches.add(match.id);
        if (!added) favoriteMatches.remove(match.id);
        getPreferences(MODE_PRIVATE).edit().putStringSet("favorite_matches", new LinkedHashSet<>(favoriteMatches)).apply();
        announce(added ? "Đã thêm trận vào yêu thích." : "Đã bỏ trận khỏi yêu thích.");
        if (showFavoriteMatches) renderBoard(lastBoard);
    }

    private int matchIndex(Match target) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id.equals(target.id)) return i;
        return -1;
    }

    private void moveMatch(int step) {
        if (detail == null) return;
        int index = matchIndex(detail.match);
        int target = index + step;
        if (index >= 0 && target >= 0 && target < rows.size()) showDetail(rows.get(target));
    }

    private void showMatchTeams(Match match) {
        String[] names = {match.home, match.away};
        new AlertDialog.Builder(this).setTitle(match.teams()).setItems(names, (d, i) -> showTeamActions(names[i], false)).show();
    }

    private void toggleFollow(Match match) {
        if (FootballFollowService.follows(match.id)) {
            FootballFollowService.stop(this);
            trackedMatch = null;
            announce("Đã bỏ theo dõi " + match.teams() + ".");
        } else {
            try {
                FootballFollowService.start(this, match);
                trackedMatch = match;
                announce("Đã theo dõi " + match.teams() + ". Nhấn giữ trận để bỏ theo dõi.");
            } catch (RuntimeException error) {
                announce("Chưa thể bắt đầu theo dõi trận này.");
            }
        }
        if (!detailVisible) handler.postDelayed(() -> { if (mode == LIVE && !detailVisible) renderRows(); }, 250);
    }

    private void showStandings(String name) { showStandings(name, true); }

    private void showStandings(String name, boolean selected) {
        stopReading();
        detailPlayback.clear();
        showDetailChrome(true);
        previousMatch.setVisibility(View.GONE);
        nextMatch.setVisibility(View.GONE);
        clearBody();
        league = name;
        title.setText("Bảng xếp hạng");
        status.setText(name);
        String path = leagues.getOrDefault(name, "");
        execute(() -> {
            List<String> positions = standings(path);
            Map<String, List<String>> tables = new LinkedHashMap<>();
            tables.put("Bảng xếp hạng", positions);
            Map<String, List<String>> ranking = FootballPlayerRankings.players(leagueKey(name));
            for (String label : Arrays.asList("Vua phá lưới", "Vua kiến tạo")) {
                if (ranking.containsKey(label)) tables.put(label, ranking.get(label));
            }
            return tables;
        }, tables -> {
            status.setText(name);
            List<String> readingItems = new ArrayList<>();
            readingItems.add(name);
            for (Map.Entry<String, List<String>> entry : tables.entrySet()) {
                readingItems.add(entry.getKey());
                readingItems.addAll(entry.getValue());
                TextView heading = text(entry.getKey(), 17);
                if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
                body.addView(heading);
                for (String row : entry.getValue()) {
                    TextView lineView = text(row, 15);
                    lineView.setFocusable(true);
                    lineView.setPadding(dp(8), dp(9), dp(8), dp(9));
                    if (entry.getKey().equals("Bảng xếp hạng")) {
                        java.util.regex.Matcher teamRow = java.util.regex.Pattern
                                .compile("^Hạng [0-9]+, (.+?)[.] [0-9]+ điểm").matcher(row);
                        if (teamRow.find()) {
                            String nameOnRow = teamRow.group(1);
                            lineView.setOnLongClickListener(view -> { showTeamActions(nameOnRow, false); return true; });
                        }
                    }
                    body.addView(lineView);
                }
            }
            if (selected) detailPlayback.open("Bảng xếp hạng " + name, readingItems);
            else detailPlayback.load("Bảng xếp hạng " + name, readingItems);
        }, error -> body.addView(button("Làm mới", () -> showStandings(name, false))));
    }

    private void showDetail(Match match) { showDetail(match, true); }

    private void showDetail(Match match, boolean selected) {
        stopReading();
        detailPlayback.clear();
        showDetailChrome(true);
        int index = matchIndex(match);
        int navigation = index >= 0 && rows.size() > 1 ? View.VISIBLE : View.GONE;
        previousMatch.setVisibility(navigation);
        nextMatch.setVisibility(navigation);
        previousMatch.setEnabled(index > 0);
        nextMatch.setEnabled(index >= 0 && index + 1 < rows.size());
        String summary = match.label(true);
        detail = new DigitalFootballData.Detail(match, summary, "");
        detailSection = "";
        handler.removeCallbacks(liveRefresh);
        clearBody();
        scroll.scrollTo(0, 0);
        title.setText("Chi tiết trận đấu");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        status.setText(summary);
        detailPlayback.beginMatch(match.teams(), summary, selected);
        execute(() -> DigitalFootballData.detail(match), result -> {
            detail = result;
            loadDetailTab("Chi tiết trận đấu", true);
        }, error -> {
            status.setText(summary);
            body.addView(text("Chưa tải được chi tiết. Quay lại và thử lại.", 15));
            detailPlayback.finishMatch(Collections.singletonList(summary));
        });
    }

    private void loadDetailTab(String label) { loadDetailTab(label, false); }

    private void loadDetailTab(String label, boolean opening) {
        boolean complete = label.equals("Chi tiết trận đấu");
        if (detail == null || (!complete && !detail.tabs.containsKey(label))) return;
        if (!opening) detailPlayback.clear();
        clearBody();
        detailSection = complete ? "" : label;
        title.setText(label);
        DigitalFootballData.Detail shown = detail;
        String summary = shown.match.label(true);
        status.setText(summary);
        TextView pending = text("Đang tải " + label.toLowerCase(Locale.ROOT) + "…", 15);
        body.addView(pending);
        execute(() -> {
            if (!complete) return section(shown.match, shown.tabs.get(label));
            List<String> all = new ArrayList<>();
            for (String name : shown.tabs.keySet()) {
                try {
                    List<String> items = section(shown.match, shown.tabs.get(name));
                    if (!items.isEmpty()) {
                        all.add(name + ".");
                        all.addAll(items);
                    }
                } catch (Exception unavailable) {
                    all.add("Chưa tải được " + name.toLowerCase(Locale.ROOT) + ".");
                }
            }
            return all;
        }, details -> {
            body.removeView(pending);
            List<String> detailLines = new ArrayList<>();
            if (complete) detailLines.add(summary);
            if (details.isEmpty()) body.addView(text("Nguồn chưa có dữ liệu " + label.toLowerCase(Locale.ROOT) + " cho trận này.", 15));
            for (String item : details) {
                if (!item.startsWith("Chưa tải được ") && !item.trim().isEmpty()) detailLines.add(item);
                TextView row = text(item, 15);
                row.setFocusable(true);
                row.setPadding(dp(8), dp(8), dp(8), dp(8));
                body.addView(row);
            }
            for (String tab : shown.tabs.keySet()) {
                if (!tab.equals(label)) body.addView(button(tab, () -> loadDetailTab(tab)));
            }
            if (opening) detailPlayback.finishMatch(detailLines);
            else detailPlayback.load(shown.match.teams(), detailLines);
        }, error -> {
            status.setText(summary);
            if (opening) detailPlayback.finishMatch(Collections.singletonList(summary));
            pending.setText("Chưa tải được " + label.toLowerCase(Locale.ROOT) + ".");
        });
    }

    private void stopReading() {
        boardPlayback.pause();
        cuePlayback.clear();
        detailPlayback.pause();
    }

    private void announce(String message) {
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText(message);
    }

    private void speak(String message) {
        cuePlayback.load("Bóng đá", Collections.singletonList(message));
        cuePlayback.toggle();
    }

    private void back() {
        if (detailMenu != null) { detailMenu.cancel(); return; }
        if (detail != null && !detailSection.isEmpty()) {
            loadDetailTab("Chi tiết trận đấu");
            return;
        }
        if (detailVisible && mode != TABLE) {
            String returnId = detail != null ? detail.match.id : null;
            stopReading();
            ticket++;
            loading = false;
            detail = null;
            showDetailChrome(false);
            setModeHeading();
            clearBody();
            boardPlayback.clear();
            renderBoard(lastBoard);
            UtilityChrome.restoreReaderFocus(visibleButtons.get(returnId));
            scheduleRefresh();
        } else if (!boardHistory.isEmpty()) {
            boardHistory.pop().run();
        } else if (mode == TABLE && detailVisible) {
            ticket++;
            loading = false;
            if (standingsLeagues.isEmpty()) open(TABLE, null, "");
            else renderStandingsLeagues();
        } else finish();
    }

    @Override public void onBackPressed() { back(); }

    private void submitSearch(String text) {
        voice.cancelPending();
        String query = text.trim();
        DigitalFootballVoice command = DigitalFootballVoice.parse(query);
        if (query.isEmpty()) {
            if (todayFilter != null) openToday("");
            else open(mode, null, "");
        }
        else if (fold(query).isEmpty()) status.setText("Hãy nhập tên đội hoặc giải đấu.");
        else if (command == null && !fold(query).equals("ket qua") && !fold(query).equals("lich")) {
            if (todayFilter != null) openToday(fold(query));
            else open(mode, null, query);
        } else handleVoice(query);
    }

    private static boolean inTodaySearch(Match m, String key) {
        return fold(m.home + " " + m.away + " " + m.league).contains(key)
                || leagueMatches(m.league, key) || matchesFixture(m, key);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        voice.permission(request, grants);
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        voice.activityResult(request, result, intent);
    }

    private void handleVoice(String spoken) {
        String literal = fold(spoken);
        if (literal.equals("ket qua")) spoken = "Kết quả bóng đá";
        else if (literal.equals("lich")) spoken = "Lịch thi đấu";
        DigitalFootballVoice command = DigitalFootballVoice.parse(spoken);
        if (literal.isEmpty()) { status.setText("Nhập hoặc nói tên đội, giải hoặc trận cần tìm."); return; }
        if (command == null) {
            open(mode < 0 ? LIVE : mode, null, spoken);
            return;
        }
        if (command.mode == DigitalFootballVoice.WEATHER) {
            announce("Tìm kiếm bóng đá hỗ trợ đội, giải và trận đấu.");
            return;
        }
        if (command.mode == DigitalFootballVoice.HOME) {
            picker.performClick();
        } else if (command.mode == DigitalFootballVoice.FAVORITE
                || command.mode == DigitalFootballVoice.FAVORITE_LEAGUE
                || command.mode == DigitalFootballVoice.FAVORITE_MATCH) {
            saveFavorite(command);
        } else if (command.mode == DigitalFootballVoice.TEAM) {
            if (mode == DigitalFootballVoice.HOME) open(SCHEDULE, null, "");
            findTeamsOrLeagues(command.term, true, command);
        } else {
            open(command.mode, command.day, command.term, command);
        }
    }

    private void scheduleRefresh() {
        handler.removeCallbacks(liveRefresh);
        if (active && mode == LIVE && !detailVisible)
            handler.postDelayed(liveRefresh, liveRequestStarted == 0 ? FootballTracking.REFRESH_MS :
                    Math.max(100, FootballTracking.REFRESH_MS - (SystemClock.elapsedRealtime() - liveRequestStarted)));
    }

    @Override protected void onResume() {
        super.onResume();
        boardPlayback.attach();
        cuePlayback.attach();
        detailPlayback.attach();
    }
    @Override protected void onPause() {
        closeDetailMenu();
        voice.pause();
        boardPlayback.detach();
        cuePlayback.detach();
        detailPlayback.detach();
        super.onPause();
    }

    @Override protected void onStart() { super.onStart(); active = true; scheduleRefresh(); }
    @Override protected void onStop() { stopReading(); active = false; handler.removeCallbacks(liveRefresh); super.onStop(); }

    @Override protected void onDestroy() {
        boardPlayback.clear();
        cuePlayback.clear();
        detailPlayback.clear();

        ticket++;
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        super.onDestroy();
    }

    private <T> void execute(Callable<T> load, Consumer<T> render, Consumer<Exception> failed) {
        final int request = ++ticket;
        if (pendingLoad != null) pendingLoad.cancel(true);
        loading = true;
        pendingLoad = worker.submit(() -> {
            try {
                T value = load.call();
                handler.post(() -> {
                    if (request != ticket || isFinishing() || isDestroyed()) return;
                    loading = false;
                    render.accept(value);
                });
            } catch (Exception error) {
                handler.post(() -> {
                    if (request != ticket || isFinishing() || isDestroyed()) return;
                    loading = false;
                    String previous = status.getText().toString();
                    String warning = " Chưa nhận được bản cập nhật mới.";
                    if (visibleButtons.isEmpty()) status.setText(error instanceof java.net.UnknownHostException
                            || error instanceof java.net.ConnectException
                            ? "Không kết nối được nguồn bóng đá. Kiểm tra mạng rồi bấm Làm mới."
                            : error instanceof java.net.SocketTimeoutException
                            ? "Nguồn bóng đá phản hồi quá chậm. Bấm Làm mới."
                            : "Chưa tải được dữ liệu bóng đá. Bấm Làm mới.");
                    else if (!previous.endsWith(warning)) status.setText(previous + warning);
                    failed.accept(error);
                });
            }
        });
    }
}
