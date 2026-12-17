package com.audiobook.blind;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Đọc Báo 2.0: màn hình chính có hai ô điều hướng ở dưới cùng (Trang chủ, Điểm tin nhanh) và trình đơn
 * (giọng nói hệ thống, giọng nói online, cài đặt chung, hẹn giờ tắt). Việc đọc chạy ở NewsService
 * nên vẫn nghe tiếp khi bấm nút Trang chủ của điện thoại hoặc tắt màn hình; bấm Trở về hai lần để đóng hẳn.
 */
public class DocBaoActivity extends DocBaoScreen {
    private DocBaoAppearance app;
    private int INK = 0xff172c25, MUTED = 0xff52665d, ACCENT = 0xff12684d, BG = 0xfff6faf8, TRANSLATED = 0xff0b4a8f;

    private Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newFixedThreadPool(3);
    private LinearLayout root, top, content, nowBar, navWrap, nav, player;
    private Button pPlay;
    private ScrollView scroll;
    private TextView titleView;
    private Button homeTab, briefTab, utilityTab, settingsTab;
    private final ArrayDeque<Visit> history = new ArrayDeque<>();
    private int navigationVersion;
    private int restoreArticleY;
    private String homeStory;
    private int homeTop;
    private boolean focusStory;

    // A Runnable alone cannot distinguish an article from a related article:
    // both use articleR, while articleIndex/list change on every open.
    private final class Visit {
        final Runnable page = current;
        final int y = scroll.getScrollY();
        final List<Feed.Story> stories = current == articleR ? articleList : null;
        final int index = articleIndex;
        final boolean fromRelated = openingRelated;
        final int item;
        Visit(int item) { this.item = item; }
    }
    private final Runnable homeR = this::homeScreen, briefR = this::briefScreen, articleR = this::articleScreenNow;
    private Runnable current;
    private long backAt = -1;

    // trang chủ
    // bài đang mở
    private List<Feed.Story> articleList;
    private int articleIndex = -1;
    private static final String OPTIONS = "Tùy chọn khác";
    private Button readerOptions;
    private AlertDialog readerDialog;
    private AlertDialog summaryDialog;
    private NewsService.Program articleProgram;

    protected boolean settingsOnly() { return false; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = new DocBaoAppearance(this);
        INK = app.ink;
        MUTED = app.secondary;
        ACCENT = app.green;
        BG = app.background;
        TRANSLATED = app.translated;
        app.applyWindowBars(hostActivity());
        prefs = new Prefs(this);
        restoreHomeSelection();
        Online.init(this);
        Translate.init(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        top = row();
        top.setPadding(dp(14), dp(10), dp(10), dp(6));
        titleView = text(top, "Đọc Báo", 21, INK);
        app.stylePageHeading(titleView);
        titleView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        readerOptions = action(top, OPTIONS, this::showReaderOptions, 1.2f);
        readerOptions.setSingleLine(false);
        readerOptions.setMaxLines(Integer.MAX_VALUE);
        readerOptions.setEllipsize(null);
        readerOptions.setVisibility(View.GONE);
        root.addView(top);
        scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(4), dp(14), dp(16));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        buildHomePanel();
        root.addView(homePanel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        player = new LinearLayout(this);
        player.setOrientation(LinearLayout.VERTICAL);
        player.setPadding(dp(6), dp(6), dp(6), dp(6));
        player.setBackgroundColor(app.surface);
        player.setVisibility(View.GONE);
        root.addView(player);
        nowBar = new LinearLayout(this);
        nowBar.setOrientation(LinearLayout.VERTICAL);
        nowBar.setPadding(dp(10), dp(6), dp(10), dp(6));
        nowBar.setBackgroundColor(app.surface);
        root.addView(nowBar);
        navWrap = new LinearLayout(this);
        navWrap.setOrientation(LinearLayout.VERTICAL);
        navWrap.setBackgroundColor(app.surface);
        navWrap.addView(app.divider());
        nav = row();
        nav.setPadding(dp(6), dp(6), dp(6), dp(6));
        homeTab = new Button(this);
        briefTab = new Button(this);
        utilityTab = new Button(this);
        settingsTab = new Button(this);
        homeTab.setOnClickListener(v -> tab(false));
        briefTab.setOnClickListener(v -> tab(true));
        utilityTab.setOnClickListener(v -> openUtility(UtilityChrome.selected(this)));
        settingsTab.setOnClickListener(v -> selectMain(menuR));
        actions(settingsTab, this::menuActs);
        for (Button item : new Button[]{homeTab, briefTab, utilityTab, settingsTab}) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.setMargins(dp(3), 0, dp(3), 0);
            nav.addView(item, tlp);
        }
        navWrap.addView(nav);
        root.addView(navWrap);
        setContentView(root);
        if (settingsOnly()) { current = menuR; menuScreen(); return; }
        Intent incoming = getIntent();
        if (incoming != null && (incoming.hasExtra(DocBaoHost.EXTRA_CUSTOM_TEXT)
                || incoming.hasExtra(DocBaoHost.EXTRA_SHARED_URL))) {
            current = homeR;
            openFromNotification(incoming);
            if (current == homeR) tab(false);
            return;
        }
        tab(false);
        DocBaoHost.ensureBootReceiverRegistered(this);
        Daily.migrate(prefs);
        Daily.channel(this);
        Daily.schedule(this);
        Hot.schedule(this);
        Daily.kick(this);
        work.submit(() -> Daily.shortcuts(getApplicationContext()));
        openFromNotification(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        closeReaderDialog();
        closeSummary();
        super.onNewIntent(intent);
        setIntent(intent);
        openFromNotification(intent);
    }

    /** Chạm vào thông báo "bản tin đã sẵn sàng": mở Điểm tin nhanh và phát bản tin tổng hợp của khung giờ đó. */
    private void openFromNotification(Intent intent) {
        if (!ReaderAccess.enabled(this)) return;
        String customText = intent == null ? null : intent.getStringExtra(DocBaoHost.EXTRA_CUSTOM_TEXT);
        if (customText != null && !customText.trim().isEmpty()) {
            String customTitle = intent.getStringExtra(DocBaoHost.EXTRA_CUSTOM_TITLE);
            intent.removeExtra(DocBaoHost.EXTRA_CUSTOM_TEXT);
            intent.removeExtra(DocBaoHost.EXTRA_CUSTOM_TITLE);
            String format = intent.getStringExtra(DocumentRequest.FORMAT);
            String service = intent.getStringExtra(DocumentRequest.SERVICE);
            String voiceId = intent.getStringExtra(DocumentRequest.VOICE);
            intent.removeExtra(DocumentRequest.FORMAT);
            intent.removeExtra(DocumentRequest.SERVICE);
            intent.removeExtra(DocumentRequest.VOICE);
            if ("wav".equals(format) || "mp3".equals(format)) {
                if (customText.length() > DocumentRequest.LIMIT) { say(DocumentRequest.TOO_LONG); return; }
                ArticleFiles file = new ArticleFiles(DocumentRequest.title(customTitle), "", "docbao://custom/export", "",
                        Collections.singletonList(customText.trim()));
                ArticleFiles.Format type = "wav".equals(format) ? ArticleFiles.Format.WAV : ArticleFiles.Format.MP3;
                // Tool preview never starts playback or writes a file by itself.
                openCustomText(customTitle, customText, false);
                confirmExport(file, type, service == null ? "" : service, voiceId == null ? "" : voiceId);
            } else openCustomText(customTitle, customText);
            return;
        }
        String sharedUrl = intent == null ? null : intent.getStringExtra(DocBaoHost.EXTRA_SHARED_URL);
        if (sharedUrl != null && !sharedUrl.trim().isEmpty()) {
            intent.removeExtra(DocBaoHost.EXTRA_SHARED_URL);
            openSharedUrl(sharedUrl.trim());
            return;
        }
        if (intent != null && intent.hasExtra(UtilityChrome.TAB)) {
            int tab = intent.getIntExtra(UtilityChrome.TAB, 0);
            intent.removeExtra(UtilityChrome.TAB);
            if (tab == 2) openUtility(UtilityChrome.selected(this));
            else if (tab == 3) selectMain(menuR);
            else tab(tab == 1);
            return;
        }
        if (intent != null && intent.getBooleanExtra(NewsService.EXTRA_PLAYER, false)) {
            intent.removeExtra(NewsService.EXTRA_PLAYER);
            intent.setAction(Intent.ACTION_MAIN);
            openPlaying();
            return;
        }
        if (intent != null && Daily.ACTION_UNHEARD.equals(intent.getAction())) {
            intent.setAction(Intent.ACTION_MAIN);
            openUnheard();
            return;
        }
        String hot = intent == null ? null : intent.getStringExtra(Hot.EXTRA);
        if (hot != null) {
            intent.removeExtra(Hot.EXTRA);
            try {
                Feed.Story st = Hot.Entry.from(new org.json.JSONObject(hot)).story;
                List<Feed.Story> one = new ArrayList<>();
                one.add(st);
                tab(false);
                articleList = one;
                articleIndex = 0;
                playArticle();
                show(articleR);
            } catch (Exception ignored) { }
            return;
        }
        String slot = intent == null ? null : intent.getStringExtra(Daily.EXTRA_SLOT);
        if (slot == null) return;
        intent.removeExtra(Daily.EXTRA_SLOT);
        tab(true);
        try {
            Daily.Bulletin b = slot.startsWith(Daily.MY) ? Daily.latest(this, slot.substring(Daily.MY.length()))
                    : Daily.WEEK.equals(slot) ? Daily.latestWeek(this)
                    : Daily.find(this, Daily.today(System.currentTimeMillis()), Daily.Slot.valueOf(slot), Daily.ALL);
            if (b != null) openBulletin(b);
        } catch (IllegalArgumentException ignored) { }
    }

    @Override protected void onResume() {
        super.onResume();
        backAt = -1;
        if (settingsOnly()) return;
        NewsService.listen(() -> main.post(this::serviceChanged));
        Daily.listen(this::dailyChanged);
        serviceChanged();
        android.content.Context appContext = getApplicationContext();
        work.submit(() -> LauncherBridge.publishSummary(appContext));
        if (current == briefR && history.isEmpty()) dailyChanged();
    }

    @Override protected void onPause() {
        closeReaderDialog();
        closeSummary();
        if (!settingsOnly()) { NewsService.listen(null); Daily.listen(null); }
        super.onPause();
    }

    @Override protected void onDestroy() {
        closeReaderDialog();
        ++navigationVersion;
        ++feedVersion;
        dismissRelated();
        main.removeCallbacksAndMessages(null);
        work.shutdownNow();
        feeds.shutdownNow();
        if (tts != null) tts.shutdown();
        stopPreview();
        stopSoundPreview();
        if (exportTts != null) exportTts.shutdown();
        if (trPreview != null) trPreview.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (readerDialog != null && readerDialog.isShowing()) { readerDialog.cancel(); return; }
        if (relatedDialog != null && relatedDialog.isShowing()) { relatedDialog.cancel(); return; }
        if (summaryDialog != null && summaryDialog.isShowing()) { summaryDialog.cancel(); return; }
        if (!history.isEmpty()) { back(); return; }
        if (settingsOnly()) { finish(); return; }
        if (current != homeR) { tab(false); return; }
        long now = android.os.SystemClock.elapsedRealtime();
        if (backAt >= 0 && now - backAt < 2500) {
            NewsService.command(this, NewsService.EXIT);
            FootballFollowService.stop(this);
            finish();
            return;
        }
        backAt = now;
        say(NewsService.get() != null && NewsService.get().active()
                ? "Bấm Trở về lần nữa để đóng hẳn và dừng đọc. Muốn vừa nghe vừa làm việc khác, hãy bấm nút Trang chủ của điện thoại."
                : "Bấm Trở về lần nữa để đóng ứng dụng.");
    }

    // ------------------------------------------------------------------ khung màn hình

    private void tab(boolean brief) {
        selectMain(brief ? briefR : homeR);
    }

    private void selectMain(Runnable destination) {
        if (current == homeR && destination != homeR) rememberHome(-1);
        backAt = -1;
        navigationVersion++;
        history.clear();
        leaveArticle();
        if (current == bulletinR) leaveBulletin();
        stopPreview();
        stopSoundPreview();
        if (trPreview != null) trPreview.stop();
        markTabs(destination);
        current = destination;
        current.run();
    }

    private void markTabs(Runnable destination) {
        selectTab(homeTab, "Trang chủ", destination == homeR);
        selectTab(briefTab, "Điểm tin nhanh", destination == briefR);
        selectTab(utilityTab, "Tiện ích", false);
        selectTab(settingsTab, "Cài đặt", destination == menuR);
    }

    private void selectTab(Button tab, String label, boolean selected) {
        app.styleTab(tab, label, selected);
    }

    private void openUtility(int kind) {
        backAt = -1;
        navigationVersion++;
        NewsService news = NewsService.get();
        if (news != null && news.playing()) news.pause();
        stopPreview();
        startActivity(UtilityChrome.intent(this, kind));
    }

    private void remember(int row) {
        backAt = -1;
        navigationVersion++;
        if (current == homeR) rememberHome(row);
        if (current != null) history.push(new Visit(row));
    }

    private void show(Runnable screen) {
        remember(-1);
        current = screen;
        screen.run();
    }

    /** Trở về một bậc. Rời bài báo hay bản tin đang nghe thì dừng đọc và tắt thanh điều khiển trên thông báo. */
    private void back() {
        if (history.isEmpty()) { onBackPressed(); return; }
        int version = ++navigationVersion;
        backAt = -1;
        if (current == articleR) leaveArticle();
        File returnTo = current == bulletinR ? openFile : null;
        if (current == bulletinR) leaveBulletin();
        stopPreview();
        if (trPreview != null) trPreview.stop();
        Visit visit = history.pop();
        current = visit.page;
        if (current == articleR && visit.stories != null) {
            articleList = visit.stories;
            articleIndex = visit.index;
            articleProgram = null;
            restoreArticleY = visit.y;
        }
        if (rootScreen()) markTabs(current);
        current.run();
        if (current == articleR && visit.fromRelated) {
            scroll.post(() -> {
                if (showing(version) && current == articleR && articleList == visit.stories
                        && articleIndex == visit.index) restoreFocus(readerOptions);
            });
        }
        if (current != homeR && current != articleR && current != menuR) {
            scroll.post(() -> {
                if (!showing(version) || current != visit.page) return;
                scroll.scrollTo(0, visit.y);
                if (visit.page == briefR) {
                    View target = returnTo == null ? null : content.findViewWithTag(returnTo);
                    restoreFocus(target == null ? readerOptions : target);
                } else if (visit.item >= 0) restoreFocus(content.getChildAt(visit.item + 1));
            });
        }
    }

    private boolean showing(int version) {
        return version == navigationVersion && root.isAttachedToWindow() && !isFinishing() && !isDestroyed();
    }

    private void restoreFocus(View target) {
        if (target == null || !target.isShown() || !target.isEnabled()) return;
        if (!target.isInTouchMode() && target.isFocusable()) target.requestFocus();
        android.view.accessibility.AccessibilityManager manager =
                (android.view.accessibility.AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (manager != null && manager.isTouchExplorationEnabled())
            target.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
    }

    private void rememberHome(int row) {
        int first = list.getFirstVisiblePosition();
        int index = row >= 0 ? row : first;
        if (index < 0 || index >= filtered.size() || index >= pageLimit) return;
        homeStory = identity(filtered.get(index).url);
        View child = list.getChildAt(index - first);
        homeTop = child == null ? 0 : child.getTop() - list.getPaddingTop();
        focusStory = row >= 0;
    }

    private void restoreHome() {
        if (homeStory == null) return;
        String wanted = homeStory;
        homeStory = null;
        for (int i = 0; i < filtered.size(); i++) {
            if (!identity(filtered.get(i).url).equals(wanted)) continue;
            if (i >= pageLimit) {
                pageLimit = (i / PAGE_SIZE + 1) * PAGE_SIZE;
                adapter.notifyDataSetChanged();
            }
            final int version = navigationVersion, position = i;
            list.setSelectionFromTop(position, homeTop);
            if (focusStory) {
                list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                            int oldL, int oldT, int oldR, int oldB) {
                        v.removeOnLayoutChangeListener(this);
                        if (showing(version) && current == homeR && position < filtered.size()
                                && identity(filtered.get(position).url).equals(wanted))
                            restoreFocus(list.getChildAt(position - list.getFirstVisiblePosition()));
                    }
                });
            }
            break;
        }
    }

    private void screen(String title) {
        top.setVisibility(View.VISIBLE);
        scroll.setVisibility(View.VISIBLE);
        homePanel.setVisibility(View.GONE);
        content.removeAllViews();
        titleView.setText(title);
        scroll.scrollTo(0, 0);
        chrome();
        if (!history.isEmpty() || (!settingsOnly() && (current == menuR || current == briefR)))
            button(content, "Quay lại", this::onBackPressed);
    }

    /** Các màn hình chính có thanh chọn trang và thanh đang phát; bài báo và bản tin có thanh trình phát riêng. */
    private boolean rootScreen() { return history.isEmpty() && (current == homeR || current == briefR || (current == menuR && !settingsOnly())); }

    private void chrome() {
        closeReaderDialog();
        boolean reader = current == articleR || current == bulletinR || current == briefR;
        readerOptions.setVisibility(reader ? View.VISIBLE : View.GONE);
        titleView.setMaxLines(reader ? 2 : Integer.MAX_VALUE);
        titleView.setEllipsize(reader ? android.text.TextUtils.TruncateAt.END : null);
        boolean main = rootScreen();
        if (navWrap != null) navWrap.setVisibility(main ? View.VISIBLE : View.GONE);
        if (current != articleR && current != bulletinR) { player.setVisibility(View.GONE); pPlay = null; }
        nowBarUpdate();
    }

    private void serviceChanged() {
        NewsService s = NewsService.get();
        refreshBulletin();
        refreshPlayer();
        // đọc liên tục: màn hình bài báo đi theo bài đang đọc
        if (s != null && current == articleR && articleProgram != null && s.program() == articleProgram && articleIndex >= 0 && s.item() != articleIndex
                && s.item() < articleList.size()) {
            articleIndex = s.item();
            articleScreenNow();
        }
        nowBarUpdate();
    }

    private TextView nowLine;
    private Button nowPlay, nowPrevious, nowNext;
    private List<Daily.Bulletin> recentBriefs = new ArrayList<>();
    private int briefAt;
    private boolean readyBrief;

    private void changeReadyBrief(int delta) {
        if (!readyBrief || current != briefR) return;
        int target = briefAt + delta;
        if (target < 0 || target >= recentBriefs.size()) return;
        briefAt = target;
        nowBarUpdate();
        say(recentBriefs.get(briefAt).title);
    }

    private void nowControl(String command) {
        if (!readyBrief) { NewsService.command(this, command); return; }
        if (current != briefR || briefAt < 0 || briefAt >= recentBriefs.size()) return;
        if (NewsService.PREV.equals(command)) changeReadyBrief(-1);
        else if (NewsService.NEXT.equals(command)) changeReadyBrief(1);
        else if (NewsService.TOGGLE.equals(command)) openBulletin(recentBriefs.get(briefAt));
        else say("Bấm Phát để nghe bản tin.");
    }

    private void nowBarUpdate() {
        NewsService s = NewsService.get();
        NewsService.Program program = s == null ? null : s.program();
        readyBrief = current == briefR && program == null && !recentBriefs.isEmpty();
        if (!rootScreen() || program == null && !readyBrief) { nowBar.setVisibility(View.GONE); return; }
        nowBar.setVisibility(View.VISIBLE);
        if (nowBar.getChildCount() == 0) {
            nowBar.addView(app.divider());
            nowLine = text(nowBar, "", 14, INK);
            nowLine.setMaxLines(2);
            nowLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nowLine.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
            ReadingBar row = new ReadingBar(this);
            nowPrevious = row.slot("Bài trước", ReadingBar.PREV, () -> nowControl(NewsService.PREV));
            row.slot("Tua lại", ReadingBar.BACK, () -> nowControl(NewsService.BACK));
            nowPlay = row.slot("Phát", ReadingBar.PLAY, () -> nowControl(NewsService.TOGGLE));
            actions(nowPlay, this::nowBarActs);
            ReadingBar.speed(nowPlay, this::cycleSpeed);
            row.slot("Tua đi", ReadingBar.FORWARD, () -> nowControl(NewsService.FORWARD));
            nowNext = row.slot("Bài sau", ReadingBar.NEXT, () -> nowControl(NewsService.NEXT));
            nowBar.addView(row);
        }
        String noun = readyBrief ? "Bản tin" : program.scripts != null ? "Tin" : "Bài";
        ReadingBar.bind(nowPrevious, noun + " trước", ReadingBar.PREV);
        ReadingBar.bind(nowNext, noun + " sau", ReadingBar.NEXT);
        int count = readyBrief ? recentBriefs.size() : program.stories.size();
        int neighbors = count > 1 ? View.VISIBLE : View.GONE;
        nowPrevious.setEnabled(!readyBrief || briefAt > 0);
        nowNext.setEnabled(!readyBrief || briefAt + 1 < count);
        nowPrevious.setVisibility(neighbors);
        nowNext.setVisibility(neighbors);
        if (readyBrief) {
            nowLine.setText(recentBriefs.get(briefAt).title);
            ReadingBar.state(nowPlay, false);
            return;
        }
        Feed.Story st = s.story();
        String title = st != null ? st.title : s.program().title;
        String status = NewsService.status;
        if (status.equals("Đang đọc") || status.equals("Tạm dừng") || status.equals("Đã dừng")
                || status.startsWith("Đang phát ")) status = "";
        if (status.startsWith("Đang tải bài: ")) status = "Đang tải bài";
        if (status.startsWith("Đang dịch bài: ")) status = "Đang dịch bài";
        if (status.startsWith("Đã phát xong ")) status = "Đã phát xong";
        String sleep = NewsService.sleepAt > 0 ? " · Hẹn tắt lúc " + new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(NewsService.sleepAt)) : "";
        String lineText = (status.isEmpty() ? "" : status + " · ") + title + sleep;
        if (!lineText.contentEquals(nowLine.getText())) nowLine.setText(lineText);
        ReadingBar.state(nowPlay, s.playing());
    }

    // ------------------------------------------------------------------ thanh trình phát (bài báo, bản tin)

    private Runnable pRewind, pToggle, pForward, pPrev, pNext;
    private String pPrevLabel = "", pNextLabel = "";

    private void playerBar(Runnable rewind, Runnable play, Runnable forward,
                           String prevLabel, Runnable prev, String nextLabel, Runnable next) {
        pRewind = rewind; pForward = forward;
        pToggle = () -> {
            NewsService.Program owner = current == articleR ? articleProgram : dailyProgram;
            if (NewsService.pendingUtility(owner)) NewsService.releaseUtility(owner);
            else play.run();
            refreshBulletin();
            refreshPlayer();
        };
        boolean single = current == articleR ? articleList.size() == 1 : opened.count() <= 1;
        pPrev = single ? rewind : prev;
        pNext = single ? forward : next;
        String first = single ? "Tua lại" : prevLabel;
        boolean rebuild = pPlay == null || !first.equals(pPrevLabel);
        pPrevLabel = first;
        pNextLabel = single ? "Tua đi" : nextLabel;
        if (rebuild) {
            player.removeAllViews();
            player.addView(app.divider());
            ReadingBar row = new ReadingBar(this);
            if (!single) row.slot(prevLabel, ReadingBar.PREV, () -> pPrev.run());
            row.slot("Tua lại", ReadingBar.BACK, () -> pRewind.run());
            pPlay = row.slot("Phát", ReadingBar.PLAY, () -> pToggle.run());
            actions(pPlay, this::playerActs);
            ReadingBar.speed(pPlay, this::cycleSpeed);
            row.slot("Tua đi", ReadingBar.FORWARD, () -> pForward.run());
            if (!single) row.slot(nextLabel, ReadingBar.NEXT, () -> pNext.run());
            player.addView(row);
        }
        player.setVisibility(View.VISIBLE);
        refreshPlayer();
    }

    /** Thanh trình phát chỉ có các lệnh điều khiển đọc. */
    private void playerActs(List<Act> out) {
        if (pToggle == null) return;
        out.add(new Act(pNextLabel, pNext));
        out.add(new Act(pPrevLabel, pPrev));
        if (pPrev != pRewind) out.add(new Act("Tua lùi một đoạn", pRewind));
        if (pNext != pForward) out.add(new Act("Tua tới một đoạn", pForward));
        out.add(new Act("Tốc độ " + speedText() + ", bấm để đổi", this::cycleSpeed));
    }

    private void nowBarActs(List<Act> out) {
        if (nowNext.getVisibility() == View.VISIBLE && nowNext.isEnabled())
            out.add(new Act(nowNext.getText().toString(), () -> nowControl(NewsService.NEXT)));
        if (nowPrevious.getVisibility() == View.VISIBLE && nowPrevious.isEnabled())
            out.add(new Act(nowPrevious.getText().toString(), () -> nowControl(NewsService.PREV)));
        out.add(new Act("Tua lùi một đoạn", () -> nowControl(NewsService.BACK)));
        out.add(new Act("Tua tới một đoạn", () -> nowControl(NewsService.FORWARD)));
        out.add(new Act("Tốc độ " + speedText() + ", bấm để đổi", () -> { cycleSpeed(); nowBarUpdate(); }));
    }

    private boolean playerPlaying() {
        if (current == articleR && NewsService.pendingUtility(articleProgram)) return true;
        if (current == bulletinR && NewsService.pendingUtility(dailyProgram)) return true;
        NewsService n = NewsService.get();
        if (n == null || !n.playing()) return false;
        if (current == articleR) return articleProgram != null && n.program() == articleProgram;
        if (current == bulletinR) return opened != null && isPlaying(opened);
        return false;
    }

    private void refreshPlayer() {
        if (pPlay != null && player.getVisibility() == View.VISIBLE)
            ReadingBar.state(pPlay, playerPlaying());
    }

    // ------------------------------------------------------------------ tốc độ phát: bấm một lần lên một nấc, nấc cao nhất bấm tiếp quay về 0,75

    private static final float[] SPEEDS = {0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};

    private static String times(float v) { return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "").replace('.', ',') + " lần"; }

    private String speedText() { return times(prefs.playSpeed()).replace(" lần", "x"); }

    private void cycleSpeed() {
        float cur = prefs.playSpeed(), next = SPEEDS[0];
        for (float v : SPEEDS) if (v > cur + 0.01f) { next = v; break; }
        prefs.playSpeed(next);
        NewsService n = NewsService.get();
        if (n != null) n.speedChanged();
        refreshPlayer();
        root.announceForAccessibility("Tốc độ " + times(next));
    }

    // ------------------------------------------------------------------ trình đơn

    private final Runnable menuR = this::menuScreen, intlR = this::intlScreen, generalR = this::generalScreen;

    private void menu() { if (current != menuR) show(menuR); }

    private int menuItem = -1;
    private int settingItem = -1;
    private int settingsGeneration;

    private void settingsPage(String title) {
        boolean refresh = title.contentEquals(titleView.getText());
        int restore = refresh ? settingItem : current == menuR ? menuItem : -1;
        int offset = refresh ? scroll.getScrollY() : 0;
        int generation = ++settingsGeneration;
        settingItem = -1;
        if (current == menuR) menuItem = -1;
        screen(title);
        if (restore < 0 && offset == 0) return;
        content.post(() -> {
            if (generation != settingsGeneration || !title.contentEquals(titleView.getText())) return;
            scroll.scrollTo(0, offset);
            if (restore < 0) return;
            View target = content.getChildAt(restore);
            if (target == null || !target.isShown() || !target.isEnabled()) return;
            if (!target.isInTouchMode()) target.requestFocus();
            target.requestRectangleOnScreen(new android.graphics.Rect(0, 0, target.getWidth(), target.getHeight()), true);
            android.view.accessibility.AccessibilityManager manager =
                    (android.view.accessibility.AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            if (manager != null && manager.isTouchExplorationEnabled())
                target.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }

    private Button setting(String label, Runnable action) {
        Button b = new Button(this);
        app.styleCardButton(b);
        b.setText(label);
        b.setOnClickListener(v -> {
            settingItem = content.indexOfChild(v);
            if (current == menuR) menuItem = settingItem;
            action.run();
        });
        addSetting(b);
        return b;
    }

    private void addSetting(TextView item) {
        item.setSingleLine(false);
        item.setEllipsize(null);
        item.setMinHeight(dp(48));
        item.setMinimumHeight(dp(48));
        item.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(2), 0, dp(2));
        content.addView(item, lp);
    }

    private void settingSwitch(String label, boolean checked, Change change) {
        Switch item = new Switch(this);
        app.styleSwitch(item);
        item.setText(label);
        item.setChecked(checked);
        item.setSwitchPadding(dp(10));
        item.setOnCheckedChangeListener((button, value) -> {
            settingItem = content.indexOfChild(button);
            change.on(value);
        });
        addSetting(item);
    }

    private interface ValueLabel { String format(int value); }

    private void slider(String name, int min, int max, int value, ValueLabel format, IntChange change) {
        TextView label = text(content, "", 16, INK);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setPadding(dp(12), dp(8), dp(12), 0);
        SeekBar bar = new SeekBar(this);
        int base = Build.VERSION.SDK_INT >= 26 ? 0 : min;
        if (Build.VERSION.SDK_INT >= 26) bar.setMin(min);
        bar.setMax(max - base);
        bar.setProgress(value - base);
        bar.setMinimumHeight(dp(48));
        IntChange display = n -> {
            String state = format.format(n);
            label.setText(name + ": " + state);
            if (Build.VERSION.SDK_INT >= 30) {
                bar.setContentDescription(name);
                bar.setStateDescription(state);
            } else bar.setContentDescription(label.getText());
        };
        display.on(bar.getProgress() + base);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                change.on(p + base);
                display.on(p + base);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        content.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
    }

    private void menuScreen() {
        settingsPage("Cài đặt");
        if (settingsOnly() && history.isEmpty()) setting("Quay lại", this::finish);
        String voiceMode = prefs.online() ? "Trực tuyến" : "Ngoại tuyến";
        actions(setting("Giọng đọc (" + voiceMode + ")", () -> show(this::voiceScreen)),
                prefs.online() ? this::onlineActs : this::systemActs);
        actions(setting("Bản tin tự động", () -> show(dailySettingsR)), this::dailyActs);
        actions(setting("Báo quốc tế và dịch thuật", () -> { dTool = -1; show(intlR); }), this::intlActs);
        actions(setting("Cài đặt chung", () -> show(generalR)), this::generalActs);
        if (!settingsOnly()) {
            int savedCnt = SavedArticles.count(this);
            setting("Tủ bài đọc sau (" + savedCnt + ")", this::openSavedScreen);
            setting("Đọc từ liên kết", this::promptOpenUrl);
            setting("Đọc từ bảng nhớ tạm hoặc ảnh", this::promptClipboardOrOcr);
        }
        setting("Hướng dẫn", () -> show(this::helpScreen));
    }

    // ------------------------------------------------------------------ thao tác nhanh (hành động tùy chỉnh của TalkBack)

    private static final class Act {
        final String label;
        final Runnable run;
        Act(String label, Runnable run) { this.label = label; this.run = run; }
    }

    interface Acts { void fill(List<Act> out); }

    private static final int ACT_BASE = 0x7e000000;

    /**
     * Gắn các thao tác vào một mục: đứng ở mục đó, TalkBack (chế độ đọc Thao tác) vuốt một ngón lên hoặc xuống để chọn,
     * chạm hai lần để làm; hoặc mở trình đơn Thao tác của TalkBack.
     */
    private void actions(View v, Acts acts) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            private List<Act> shown = new ArrayList<>();
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                List<Act> list = new ArrayList<>();
                acts.fill(list);
                shown = list;
                for (int i = 0; i < list.size(); i++)
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(ACT_BASE + i, list.get(i).label));
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                int i = action - ACT_BASE;
                if (i >= 0 && i < shown.size()) { shown.get(i).run.run(); return true; }
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    private void tell(String words) { root.announceForAccessibility(words); }

    private Act flip(String name, boolean on, Change set) {
        return new Act((on ? "Tắt " : "Bật ") + name, () -> { set.on(!on); tell((on ? "Đã tắt " : "Đã bật ") + name); });
    }

    private void menuActs(List<Act> out) {
        out.add(new Act("Tủ bài đọc sau", this::openSavedScreen));
        out.add(new Act("Đọc từ liên kết", this::promptOpenUrl));
        out.add(new Act("Làm mới tin", () -> { tab(false); loadFeed(); }));
        out.add(new Act("Giọng đọc (" + (prefs.online() ? "Trực tuyến" : "Ngoại tuyến") + ")", () -> { menu(); show(this::voiceScreen); }));
        out.add(new Act("Báo quốc tế và dịch thuật", () -> { menu(); dTool = -1; show(intlR); }));
        out.add(new Act("Bản tin tự động", () -> { menu(); show(dailySettingsR); }));
        out.add(new Act("Cài đặt chung", () -> { menu(); show(generalR); }));
    }

    private void saveSystem(float rate, float pitch, boolean english) {
        prefs.system(prefs.engine(), prefs.voiceVi(), prefs.voiceEn(), rate, pitch, english);
        vEngine = null;
        NewsService n = NewsService.get();
        if (n != null) n.reloadVoice();
    }

    private void systemActs(List<Act> out) {
        float r = prefs.rate(), pi = prefs.pitch();
        out.add(new Act("Tăng tốc độ đọc, hiện " + fmt(r), () -> { float v = Math.min(3f, Math.round(r * 10 + 1) / 10f); saveSystem(v, pi, prefs.englishVoice()); tell("Tốc độ đọc " + fmt(v)); }));
        out.add(new Act("Giảm tốc độ đọc, hiện " + fmt(r), () -> { float v = Math.max(0.3f, Math.round(r * 10 - 1) / 10f); saveSystem(v, pi, prefs.englishVoice()); tell("Tốc độ đọc " + fmt(v)); }));
        out.add(new Act("Tăng cao độ giọng, hiện " + fmt(pi), () -> { float v = Math.min(2f, Math.round(pi * 10 + 1) / 10f); saveSystem(r, v, prefs.englishVoice()); tell("Cao độ " + fmt(v)); }));
        out.add(new Act("Giảm cao độ giọng, hiện " + fmt(pi), () -> { float v = Math.max(0.5f, Math.round(pi * 10 - 1) / 10f); saveSystem(r, v, prefs.englishVoice()); tell("Cao độ " + fmt(v)); }));
        out.add(flip("đọc báo quốc tế bằng giọng tiếng Anh", prefs.englishVoice(), on -> saveSystem(r, pi, on)));
    }

    private void onlineActs(List<Act> out) {
        out.add(flip("giọng đọc online", prefs.online(), on -> prefs.online(on)));
        out.add(flip("xoay vòng giọng, mỗi bài một giọng", prefs.rotate(), on -> prefs.rotate(on)));
        float sp = prefs.onlineSpeed();
        out.add(new Act("Tăng tốc độ giọng online, hiện " + fmt(sp), () -> { float v = Math.min(2f, Math.round(sp * 10 + 1) / 10f); prefs.onlineSpeed(v); tell("Tốc độ giọng online " + fmt(v)); }));
        out.add(new Act("Giảm tốc độ giọng online, hiện " + fmt(sp), () -> { float v = Math.max(0.5f, Math.round(sp * 10 - 1) / 10f); prefs.onlineSpeed(v); tell("Tốc độ giọng online " + fmt(v)); }));
        for (String sv : Online.SERVICES) if (!sv.equals(prefs.service()))
            out.add(new Act("Đổi trang online sang " + Online.serviceName(sv), () -> { prefs.service(sv); onlineService = sv; tell("Trang online " + Online.serviceName(sv)); }));
    }

    private void generalActs(List<Act> out) {
        out.add(flip("tự động đọc khi mở bài báo", prefs.autoRead(), on -> prefs.autoRead(on)));
        out.add(flip("đọc liên tục", prefs.continuous(), on -> prefs.continuous(on)));
        out.add(flip("hiệu ứng chuyển bài", prefs.chime(), on -> prefs.chime(on)));
        out.add(flip("tự tăng tốc giọng online đọc chậm", prefs.evenVoices(), on -> prefs.evenVoices(on)));
        int size = prefs.textSize();
        out.add(new Act("Tăng cỡ chữ, hiện " + size, () -> { prefs.textSize(Math.min(34, size + 2)); tell("Cỡ chữ " + prefs.textSize()); }));
        out.add(new Act("Giảm cỡ chữ, hiện " + size, () -> { prefs.textSize(Math.max(14, size - 2)); tell("Cỡ chữ " + prefs.textSize()); }));
        out.add(flip("thông báo tin nóng", prefs.hotOn(), on -> { prefs.hotOn(on); Hot.schedule(this); }));
        out.add(flip("không báo tin nóng ban đêm", prefs.hotQuiet(), on -> prefs.hotQuiet(on)));
        int fx = prefs.sfxVolume();
        out.add(new Act("Tăng âm lượng hiệu ứng, hiện " + fx + " phần trăm", () -> { prefs.sfxVolume(Math.min(100, fx + 10)); tell("Âm lượng hiệu ứng " + prefs.sfxVolume() + " phần trăm"); sfx(Sfx.Theme.CONTINUOUS, Sfx.Kind.CHIME); }));
        out.add(new Act("Giảm âm lượng hiệu ứng, hiện " + fx + " phần trăm", () -> { prefs.sfxVolume(Math.max(0, fx - 10)); tell("Âm lượng hiệu ứng " + prefs.sfxVolume() + " phần trăm"); sfx(Sfx.Theme.CONTINUOUS, Sfx.Kind.CHIME); }));
        sleepActs(out);
        intlActs(out);
    }

    private void intlActs(List<Act> out) {
        out.add(flip("dịch tiêu đề báo quốc tế", prefs.trTitle(), on -> { prefs.trTitle(on); if (adapter != null) adapter.notifyDataSetChanged(); }));
        out.add(flip("dịch nội dung báo quốc tế", prefs.trContent(), on -> prefs.trContent(on)));
        for (int m = 0; m < READ_MODES.length; m++) {
            int mode = m;
            if (mode != prefs.readMode()) out.add(new Act("Chế độ đọc: " + READ_MODES[mode], () -> { prefs.readMode(mode); tell("Chế độ đọc " + READ_MODES[mode]); }));
        }
        int at = 0;
        for (int i = 0; i < GAPS.length; i++) if (GAPS[i] == prefs.trGap()) at = i;
        int next = GAPS[(at + 1) % GAPS.length];
        out.add(new Act("Khoảng cách giọng gốc và giọng dịch " + prefs.trGap() + " giây, đổi sang " + next + " giây", () -> { prefs.trGap(next); tell("Khoảng cách " + next + " giây"); }));
    }

    private void setDailyAuto(boolean on) {
        prefs.dailyAuto(on);
        Daily.schedule(this);
        Hot.schedule(this);
        if (on) Daily.kick(this);
    }

    private void setDailyNotify(boolean on) {
        prefs.dailyNotify(on);
        if (on && needsNotificationPermission())
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 6);
    }

    private void dailyActs(List<Act> out) {
        out.add(flip("tự động tổng hợp bản tin khi tới giờ", prefs.dailyAuto(), this::setDailyAuto));
        out.add(flip("gửi bản tin đến AI Dancing hoặc ZeroTTS theo bộ giọng đã chọn", prefs.dailyOnline(), on -> prefs.dailyOnline(on)));
        out.add(new Act("Tốc độ phát " + speedText() + ", bấm để đổi", this::cycleSpeed));
        out.add(flip("dự báo thời tiết trong bản tin", prefs.weather(), on -> prefs.weather(on)));
        out.add(flip("bản tin Tuần qua có gì", prefs.weekOn(), on -> { prefs.weekOn(on); Daily.schedule(this); Hot.schedule(this); }));
        out.add(flip("thông báo khi bản tin sẵn sàng", prefs.dailyNotify(), this::setDailyNotify));
    }

    private void sleepActs(List<Act> out) {
        int[] minutes = {15, 30, 60, 90, 120};
        for (int m : minutes) out.add(new Act("Tạm dừng sau " + m + " phút", () -> {
            NewsService n = NewsService.get();
            if (n == null) { tell("Hãy bắt đầu nghe báo rồi hẹn giờ."); return; }
            n.sleepIn(m * 60_000L);
            tell("Sẽ tạm dừng sau " + m + " phút");
        }));
        out.add(new Act("Tắt hẹn giờ", () -> { NewsService n = NewsService.get(); if (n != null) n.sleepIn(0); tell("Đã tắt hẹn giờ"); }));
    }



    // ------------------------------------------------------------------ trang chủ (sắp xếp như bản 1.1)

    private static final int PAGE_SIZE = 40;
    private static final java.util.TimeZone ZONE = java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
    private final SimpleDateFormat clock = zoned("HH:mm:ss"), dayClock = zoned("dd/MM/yyyy HH:mm:ss");
    private final ExecutorService feeds = Executors.newFixedThreadPool(12);
    private final List<Future<?>> feedTasks = new ArrayList<>();
    private final Map<String, Feed.Story> gathered = new java.util.LinkedHashMap<>();
    private final List<Feed.Story> filtered = new ArrayList<>();
    private LinearLayout homePanel;
    private android.widget.ListView list;
    private HeadlineAdapter adapter;
    private TextView summary, status;
    private Button sourceFilter, topicFilter;
    private Catalog.Source source;                       // null: tất cả nguồn
    private Catalog.Common common = Catalog.Common.LATEST; // chủ đề chung khi chọn tất cả nguồn
    private Catalog.Topic category;                      // null: Tin mới của một nguồn
    private String query = "", stagedQuery = "";
    private Button searchButton;
    private static final int VOICE_SEARCH = 95, REQ_OCR_IMAGE = 96;

    private String searchLabel() { return stagedQuery.isEmpty() ? "Tìm kiếm" : "Tìm: " + stagedQuery; }

    /** Áp dụng từ khóa tìm kiếm cho danh sách tin đang có. */
    private void applySearch(String text) {
        if (!ReaderAccess.enabled(this)) return;
        stagedQuery = text == null ? "" : text.trim();
        query = Catalog.normal(stagedQuery);
        pageLimit = PAGE_SIZE;
        if (searchButton != null) {
            searchButton.setText(searchLabel());
            searchButton.setContentDescription(stagedQuery.isEmpty() ? "Tìm kiếm" : "Tìm kiếm, đang tìm " + stagedQuery);
        }
        showRows();
        list.setSelection(0);
        if (!stagedQuery.isEmpty()) main.postDelayed(() -> say(filtered.isEmpty() ? "Không có bài nào có " + stagedQuery + "." : "Có " + filtered.size() + " bài có " + stagedQuery + "."), 300);
    }

    /** Bấm Tìm kiếm: hộp nhập chữ, nút tìm bằng giọng nói, Tìm, Xóa tìm kiếm. */
    private void searchDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        EditText field = new EditText(this);
        field.setTextSize(18);
        field.setHint("Nhập từ cần tìm trong tiêu đề, tên báo");
        field.setContentDescription("Ô nhập từ cần tìm");
        field.setSingleLine(true);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        field.setText(stagedQuery);
        field.setSelection(field.getText().length());
        field.setMinHeight(dp(56));
        box.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Button voice = new Button(this);
        voice.setAllCaps(false);
        voice.setText("Tìm bằng giọng nói");
        voice.setMinHeight(dp(56));
        box.addView(voice, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Tìm kiếm").setView(box)
                .setPositiveButton("Tìm", (x, w) -> applySearch(field.getText().toString()))
                .setNeutralButton("Xóa tìm kiếm", (x, w) -> applySearch(""))
                .setNegativeButton("Hủy", null).create();
        field.setOnEditorActionListener((v, id, event) -> { applySearch(field.getText().toString()); d.dismiss(); return true; });
        voice.setOnClickListener(v -> {
            d.dismiss();
            MeridianSpeech.listen(hostActivity(), "Nói từ cần tìm", VOICE_SEARCH, text -> {
                if (text != null && !text.trim().isEmpty()) applySearch(text.trim());
                else say("Chưa nghe rõ, hãy bấm Tìm kiếm và thử lại.");
            });
        });
        showDialog(d);
        field.requestFocus();
    }

    private int feedVersion, pending, failed, pageLimit = PAGE_SIZE;
    private boolean updateQueued, loadedOnce;

    private static SimpleDateFormat zoned(String pattern) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, new Locale("vi", "VN"));
        f.setTimeZone(ZONE);
        return f;
    }

    private Button action(LinearLayout bar, String label, Runnable run, float weight) {
        Button b = new Button(this);
        b.setText(label);
        app.styleToolbarButton(b);
        b.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(dp(3), dp(2), dp(3), dp(2));
        bar.addView(b, lp);
        return b;
    }

    private void buildHomePanel() {
        homePanel = new LinearLayout(this);
        homePanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = row();
        bar.setPadding(dp(6), dp(5), dp(6), 0);
        homePanel.addView(bar);
        searchButton = action(bar, searchLabel(), this::searchDialog, 1.3f);
        sourceFilter = action(bar, "Nguồn báo", this::sources, 1.05f);
        topicFilter = action(bar, "Chủ đề", this::topics, 1);
        actions(sourceFilter, out -> {
            out.add(new Act("Tất cả nguồn" + (source == null ? ", đang chọn" : ""), () -> chooseSource(null)));
            out.add(new Act("Thể thao: tin thể thao của tất cả nguồn", () -> { source = null; common = Catalog.Common.SPORTS; category = null; saveHomeSelection(); loadFeed(); }));
            for (Catalog.Source e : Catalog.ALL) if (Catalog.sports(e))
                out.add(new Act("Thể thao: " + e.name + (e == source ? ", đang chọn" : ""), () -> chooseSource(e)));
            String[] groups = {"Trong nước", "Quốc tế", "Địa phương"};
            for (int g = 0; g < 3; g++) for (Catalog.Source e : Catalog.ALL) if (Catalog.sourceGroup(e) == g)
                out.add(new Act(groups[g] + ": " + e.name + (e == source ? ", đang chọn" : ""), () -> chooseSource(e)));
        });
        actions(topicFilter, out -> {
            if (source == null) { for (Catalog.Common c : commons()) out.add(new Act(c.label + (c == common ? ", đang chọn" : ""), () -> chooseTopic(c, null))); return; }
            out.add(new Act("Tin mới" + (category == null ? ", đang chọn" : ""), () -> chooseTopic(null, null)));
            for (Catalog.Topic t : source.topics.subList(1, source.topics.size())) out.add(new Act(t.name + (t == category ? ", đang chọn" : ""), () -> chooseTopic(null, t)));
        });
        LinearLayout sumRow = row();
        sumRow.setPadding(0, 0, dp(6), 0);
        summary = new TextView(this);
        summary.setTextSize(17);
        summary.setTextColor(INK);
        summary.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        summary.setPadding(dp(16), dp(10), dp(8), dp(4));
        if (Build.VERSION.SDK_INT >= 28) summary.setAccessibilityHeading(true);
        sumRow.addView(summary, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button refresh = action(sumRow, "Làm mới", () -> { loadFeed(); announceSelection(summary, "Đang làm mới " + topicLabel()); }, 0);
        refresh.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refresh.setPadding(dp(14), dp(5), dp(14), dp(5));
        refresh.setContentDescription("Làm mới tin");
        homePanel.addView(sumRow);
        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(MUTED);
        status.setPadding(dp(16), 0, dp(16), dp(4));
        homePanel.addView(status);
        list = new android.widget.ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(app.line));
        list.setDividerHeight(dp(1));
        homePanel.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        adapter = new HeadlineAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= filtered.size()) return;
            if (position >= pageLimit) { pageLimit += PAGE_SIZE; adapter.notifyDataSetChanged(); return; }
            openArticle(filtered, position);
        });
    }

    private void homeScreen() {
        top.setVisibility(View.GONE);
        scroll.setVisibility(View.GONE);
        homePanel.setVisibility(View.VISIBLE);
        chrome();
        if (!loadedOnce) { loadedOnce = true; loadFeed(); } else showRows();
        restoreHome();
    }

    private String sourceLabel() { return source == null ? "Tất cả nguồn" : source.name; }
    private String topicLabel() { return source == null ? common.label : category == null ? "Tin mới" : category.name; }

    private void announceSelection(View target, String words) {
        target.post(() -> target.announceForAccessibility(words));
    }

    private void sources() {
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable pbg = new android.graphics.drawable.GradientDrawable();
        pbg.setColor(app.surface);
        pbg.setCornerRadius(dp(18));
        pbg.setStroke(dp(1), app.line);
        panel.setBackground(pbg);
        panel.setPadding(dp(10), dp(14), dp(10), dp(8));
        TextView heading = new TextView(this);
        heading.setText("Chọn nguồn báo");
        heading.setTextSize(22);
        heading.setTextColor(INK);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setPadding(dp(8), 0, 0, dp(8));
        panel.addView(heading);
        android.widget.ListView choices = new android.widget.ListView(this);
        choices.setDivider(new android.graphics.drawable.ColorDrawable(app.line));
        choices.setDividerHeight(Math.max(1, dp(1)));
        panel.addView(choices, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout groups = row(), groups2 = row();   // hai hàng nút cho đỡ chật
        panel.addView(groups);
        panel.addView(groups2);
        // Báo quốc tế: chọn quốc gia hoặc khu vực trước, rồi chọn báo của nước đó.
        final int VN = 0, WORLD = 1, LOCAL = 2, SPORT = 3;
        Button[] filters = new Button[4];
        String[] labels = {"Báo trong nước", "Báo quốc tế", "Báo địa phương", "Thể thao"};
        final String[] country = {source != null && Catalog.sourceGroup(source) == WORLD ? Catalog.region(source) : null};
        final java.util.function.IntConsumer[] showGroup = new java.util.function.IntConsumer[1];
        showGroup[0] = group -> {
            List<Catalog.Source> entries = new ArrayList<>();
            ArrayList<String> names = new ArrayList<>();
            boolean countryList = group == WORLD && country[0] == null;
            final List<String> regions = new ArrayList<>(countryList ? Catalog.regions() : Collections.<String>emptyList());
            names.add(countryList ? "Tất cả nguồn" : group == WORLD ? "‹ Chọn quốc gia khác (đang xem " + country[0] + ")" : group == SPORT ? "Tin thể thao của tất cả nguồn" : "Tất cả nguồn");
            if (countryList) {
                for (String r : regions) {
                    int n = 0;
                    for (Catalog.Source e : Catalog.ALL) if (Catalog.sourceGroup(e) == WORLD && r.equals(Catalog.region(e))) n++;
                    names.add(r + " (" + n + " báo)");
                }
            } else {
                for (Catalog.Source e : Catalog.ALL) {
                    if (group == SPORT) {
                        if (!Catalog.sports(e)) continue;
                    } else if (group == WORLD) {
                        if (Catalog.sourceGroup(e) != WORLD || !country[0].equals(Catalog.region(e))) continue;
                    } else if (Catalog.sourceGroup(e) != group) continue;
                    entries.add(e);
                    names.add(e.name);
                }
            }
            choices.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
            choices.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, names));
            int checked = countryList ? (source == null && common != Catalog.Common.SPORTS ? 0 : -1)
                    : group == WORLD ? entries.indexOf(source) + 1
                    : source == null ? ((group == SPORT) == (common == Catalog.Common.SPORTS) ? 0 : -1) : entries.indexOf(source) + 1;
            if (checked > 0 || (checked == 0 && !(group == WORLD && !countryList))) choices.setItemChecked(checked, true);
            choices.setOnItemClickListener((parent, view, index, id) -> {
                if (countryList) {
                    if (index == 0) { dialog.dismiss(); chooseSource(null); return; }
                    country[0] = regions.get(index - 1);
                    showGroup[0].accept(WORLD);
                    announceSelection(choices, "Báo của " + country[0]);
                    return;
                }
                if (group == WORLD && index == 0) {
                    country[0] = null;
                    showGroup[0].accept(WORLD);
                    return;
                }
                dialog.dismiss();
                if (group == SPORT && index == 0) {   // Tin thể thao của tất cả nguồn: Tất cả nguồn, chủ đề Thể thao
                    source = null;
                    common = Catalog.Common.SPORTS;
                    category = null;
                    saveHomeSelection();
                    loadFeed();
                    announceSelection(sourceFilter, "Chọn tin thể thao của tất cả nguồn");
                    return;
                }
                chooseSource(index == 0 ? null : entries.get(index - 1));
            });
            for (int i = 0; i < filters.length; i++) if (filters[i] != null) filters[i].setContentDescription(labels[i] + (i == group ? ", đang chọn" : ""));
        };
        for (int i = 0; i < filters.length; i++) {
            int group = i;
            filters[i] = action(i < 3 ? groups : groups2, labels[i], () -> {
                if (group == WORLD) country[0] = null;   // bấm Báo quốc tế: luôn mở danh sách quốc gia
                showGroup[0].accept(group);
                announceSelection(filters[group], labels[group]);
            }, 1);
        }
        action(groups2, "Đóng", dialog::dismiss, 1);
        dialog.setContentView(panel);
        dialog.show();
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        showGroup[0].accept(source == null ? (common == Catalog.Common.SPORTS ? SPORT : VN) : Catalog.sourceGroup(source));
    }

    private void restoreHomeSelection() {
        String savedSource = prefs.homeSource();
        source = (savedSource == null || savedSource.isEmpty()) ? null : Catalog.find(savedSource);
        String savedCommon = prefs.homeCommon();
        try {
            common = (savedCommon == null || savedCommon.isEmpty())
                    ? Catalog.Common.LATEST : Catalog.Common.valueOf(savedCommon);
        } catch (IllegalArgumentException ignored) {
            common = Catalog.Common.LATEST;
        }
        category = null;
        if (source != null) {
            String savedCat = prefs.homeCategory();
            if (savedCat != null && !savedCat.isEmpty()) {
                for (int i = 1; i < source.topics.size(); i++) {
                    Catalog.Topic t = source.topics.get(i);
                    if (savedCat.equals(t.url) || savedCat.equals(t.name)) {
                        category = t;
                        break;
                    }
                }
            }
        }
    }

    private void saveHomeSelection() {
        prefs.saveHomeSelection(
                source == null ? "" : source.id(),
                common == null ? Catalog.Common.LATEST.name() : common.name(),
                category == null ? "" : category.url);
    }

    private void chooseSource(Catalog.Source s) {
        source = s;
        common = Catalog.Common.LATEST;
        category = null;
        saveHomeSelection();
        loadFeed();
        announceSelection(sourceFilter, "Chọn nguồn báo " + sourceLabel());
    }

    /** Chọn chủ đề: chủ đề chung (khi chọn Tất cả nguồn) hoặc chủ đề của một nguồn (null là Tin mới). */
    private void chooseTopic(Catalog.Common c, Catalog.Topic t) {
        if (source == null) common = c == null ? Catalog.Common.LATEST : c; else category = t;
        saveHomeSelection();
        loadFeed();
        announceSelection(topicFilter, "Chọn chủ đề " + topicLabel());
    }

    private void topics() {
        if (source == null) {
            List<Catalog.Common> entries = commons();
            String[] names = new String[entries.size()];
            for (int i = 0; i < names.length; i++) names[i] = entries.get(i).label;
            showDialog(new AlertDialog.Builder(this).setTitle("Chọn chủ đề").setSingleChoiceItems(names, Math.max(0, entries.indexOf(common)), (d, w) -> {
                d.dismiss();
                common = entries.get(w);
                saveHomeSelection();
                loadFeed();
                announceSelection(topicFilter, "Chọn chủ đề " + topicLabel());
            }).setNegativeButton("Đóng", null));
            return;
        }
        List<Catalog.Topic> entries = new ArrayList<>(source.topics.subList(1, source.topics.size()));
        String[] names = new String[entries.size() + 1];
        names[0] = "Tin mới";
        for (int i = 0; i < entries.size(); i++) names[i + 1] = entries.get(i).name;
        showDialog(new AlertDialog.Builder(this).setTitle("Chọn chủ đề").setSingleChoiceItems(names, category == null ? 0 : entries.indexOf(category) + 1, (d, w) -> {
            d.dismiss();
            category = w == 0 ? null : entries.get(w - 1);
            saveHomeSelection();
            loadFeed();
            announceSelection(topicFilter, "Chọn chủ đề " + topicLabel());
        }).setNegativeButton("Đóng", null));
    }

    /** Chủ đề chung khi chọn Tất cả nguồn: lấy từ báo trong nước và địa phương; riêng Bình luận quốc tế lấy từ báo quốc tế. */
    private static List<Catalog.Common> commons() {
        return new ArrayList<>(java.util.Arrays.asList(Catalog.Common.values()));
    }

    private void loadFeed() {
        if (!ReaderAccess.enabled(this)) return;
        if (source == null && !commons().contains(common)) common = Catalog.Common.LATEST;
        for (Future<?> t : feedTasks) t.cancel(true);
        feedTasks.clear();
        int generation = ++feedVersion;
        gathered.clear();
        pending = failed = 0;
        pageLimit = PAGE_SIZE;
        Map<String, Catalog.Source> requests = new java.util.LinkedHashMap<>();
        if (source == null) {
            for (Catalog.Source s : Catalog.ALL) {
                if (s.english() != (common == Catalog.Common.WORLD_OPINION)) continue;
                String url = common.feed(s);
                if (!url.isEmpty()) requests.putIfAbsent(url, s);
            }
        } else requests.put(category == null ? source.topics.get(0).url : category.url, source);
        pending = requests.size();
        showRows();
        if (list != null) list.setSelection(0);
        for (Map.Entry<String, Catalog.Source> r : requests.entrySet()) {
            String url = r.getKey();
            Catalog.Source s = r.getValue();
            feedTasks.add(feeds.submit(() -> {
                List<Feed.Story> got;
                try { got = Feed.load(s, url); } catch (Exception e) { got = Collections.emptyList(); }
                List<Feed.Story> result = got;
                main.post(() -> {
                    if (generation != feedVersion) return;
                    pending--;
                    if (result.isEmpty()) failed++;
                    else relatedStories.rememberHome(url,result);
                    for (Feed.Story x : result) {
                        String key = identity(x.url);
                        Feed.Story earlier = gathered.get(key);
                        if (earlier == null || earlier.time < x.time) gathered.put(key, x);
                    }
                    queueRows();
                });
            }));
        }
    }

    private static String identity(String address) {
        try {
            java.net.URI u = java.net.URI.create(address);
            String host = u.getHost() == null ? "" : u.getHost().replaceFirst("^www\\.", "");
            return host + (u.getPath() == null ? "" : u.getPath().replaceAll("/+$", ""));
        } catch (RuntimeException e) { return address; }
    }

    private void queueRows() {
        if (updateQueued) return;
        updateQueued = true;
        main.postDelayed(() -> { updateQueued = false; showRows(); }, 180);
    }

    private void showRows() {
        if (adapter == null || current != homeR) return;
        summary.setText(topicLabel() + " · " + sourceLabel());
        sourceFilter.setContentDescription("Chọn nguồn báo " + sourceLabel());
        topicFilter.setContentDescription("Chọn chủ đề " + topicLabel());
        filtered.clear();
        for (Feed.Story x : gathered.values()) if (query.isEmpty() || Catalog.normal(x.title + " " + x.source).contains(query)) filtered.add(x);
        Collections.sort(filtered, (a, b) -> {
            int c = Long.compare(b.time, a.time);
            if (c != 0) return c;
            c = a.source.compareTo(b.source);
            return c != 0 ? c : a.title.compareTo(b.title);
        });
        if (pending > 0) status.setText(filtered.isEmpty() ? "Đang tải tin mới…" : "Đang tải thêm nguồn…");
        else if (filtered.isEmpty()) status.setText(failed > 0 && gathered.isEmpty() ? "Chưa tải được tin. Mở Cài đặt, chọn Làm mới tin." : "Không có bài phù hợp.");
        else status.setText(failed == 0 ? "" : failed + " nguồn chưa trả bài");
        status.setVisibility(status.getText().length() == 0 ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
        translateTitles();
    }

    private boolean titlesBusy;
    private int titlesFailed = -1;

    /** Dịch tiêu đề báo quốc tế trong danh sách (chạy nền, xong thì hiện lại danh sách). */
    private void translateTitles() {
        if (!prefs.trTitle() || titlesBusy || titlesFailed == feedVersion) return;
        List<String> todo = new ArrayList<>();
        for (int i = 0; i < filtered.size() && i < pageLimit; i++) {
            Feed.Story x = filtered.get(i);
            if (x.english && Translate.cached(x.title) == null) todo.add(x.title);
        }
        if (todo.isEmpty()) return;
        titlesBusy = true;
        int version = feedVersion;
        work.submit(() -> {
            boolean ok = true;
            try { Translate.many(todo); } catch (Exception e) { ok = false; }
            boolean done = ok;
            main.post(() -> {
                titlesBusy = false;
                if (!done) titlesFailed = version;
                if (adapter != null) adapter.notifyDataSetChanged();
                if (done) translateTitles();
            });
        });
    }

    /** Tiêu đề hiển thị: bản dịch nếu bật Dịch tiêu đề và đã dịch xong. */
    private String titleOf(Feed.Story x) {
        if (!x.english || !prefs.trTitle()) return x.title;
        String t = Translate.cached(x.title);
        return t == null || t.isEmpty() ? x.title : t;
    }

    /** Giờ đăng như bản 1.1: tin hôm nay ghi giờ:phút:giây, tin cũ hơn ghi cả ngày/tháng/năm. */
    private String when(long time) {
        if (time <= 0) return "";
        Date t = new Date(time);
        boolean today = dayClock.format(t).substring(0, 10).equals(dayClock.format(new Date()).substring(0, 10));
        return today ? clock.format(t) : dayClock.format(t);
    }

    private final class HeadlineAdapter extends android.widget.BaseAdapter {
        @Override public int getCount() { return Math.min(filtered.size(), pageLimit) + (filtered.size() > pageLimit ? 1 : 0); }
        @Override public Object getItem(int i) { return i < pageLimit ? filtered.get(i) : null; }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View recycled, ViewGroup parent) {
            TextView label = recycled instanceof TextView ? (TextView) recycled : new TextView(DocBaoActivity.this);
            label.setTextSize(17);
            label.setMinimumHeight(dp(57));
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setPadding(dp(16), dp(11), dp(16), dp(11));
            if (i >= pageLimit) {
                label.setText("Xem thêm bài báo");
                label.setTextColor(ACCENT);
                label.setAccessibilityDelegate(null);
                return label;
            }
            Feed.Story x = filtered.get(i);
            label.setTextColor(INK);
            String title = titleOf(x);
            label.setText(x.time > 0 ? title + "  ·  " + when(x.time) : title);
            actions(label, out -> storyListActs(out, x, i, label));
            return label;
        }
    }

    // ------------------------------------------------------------------ bài báo

    private void openArticle(List<Feed.Story> list, int index) {
        openArticle(list, index, true);
    }

    private void openArticle(List<Feed.Story> list, int index, boolean allowAutoRead) {
        if (!ReaderAccess.enabled(this)) return;
        if (list == null || index < 0 || index >= list.size()) return;
        remember(current == homeR && list != filtered ? -1 : index);
        if (current == articleR) leaveArticle();
        articleList = new ArrayList<>(list);
        articleIndex = index;
        articleProgram = null;
        if (allowAutoRead && prefs.autoRead()) playArticle();
        current = articleR;
        articleScreenNow();
    }

    private void playArticle() {
        Feed.Story s = articleList.get(articleIndex);
        if (DocumentRequest.custom(s.url) && prefs.online() && DocumentRequest.selected(prefs, "", "") == null) {
            say("Chưa bật giọng trực tuyến. Chọn giọng trong Cài đặt rồi thử lại.");
            return;
        }
        articleProgram = DocumentRequest.custom(s.url)
                ? new NewsService.Program(s.source, Collections.singletonList(s), false, 0)
                : new NewsService.Program(s.source, articleList, false, articleIndex);
        NewsService.start(this, articleProgram);
    }

    private void confirmExport(ArticleFiles file, ArticleFiles.Format type, String service, String voiceId) {
        boolean online = prefs.online();
        Prefs.Voice selected = DocumentRequest.selected(prefs, service, voiceId);
        if (selected == null && (online || !service.isEmpty() || !voiceId.isEmpty())) {
            say("Giọng yêu cầu chưa bật trong Cài đặt.");
            return;
        }
        String info = online ? "Văn bản sẽ được gửi tới " + Online.serviceName(selected.service)
                + ", giọng " + selected.name + "." : "Dùng giọng ngoại tuyến đã đặt.";
        showDialog(new AlertDialog.Builder(this).setTitle("Tạo " + type.extension.toUpperCase(Locale.ROOT) + " trong Download")
                .setMessage(info).setNegativeButton("Hủy", null)
                .setPositiveButton("Tạo tệp", (d, w) -> {
                    Prefs.Voice current = DocumentRequest.selected(prefs, service, voiceId);
                    if (online != prefs.online() || (selected == null ? current != null
                            : current == null || !selected.key().equals(current.key()))) {
                        say("Giọng đọc đã thay đổi. Hãy tạo tệp lại.");
                        return;
                    }
                    exportFile(file, type, false, current);
                }));
    }

    private void playList(List<Feed.Story> list, int index, String title) {
        if (!ReaderAccess.enabled(this)) return;
        articleList = new ArrayList<>(list);
        articleIndex = -1;
        articleProgram = new NewsService.Program(title, articleList, false, index);
        if (!prefs.continuous()) say("Đọc liên tục đang tắt nên sẽ dừng sau bài đầu. Bật Đọc liên tục trong Cài đặt chung để nghe cả trang.");
        NewsService.start(this, articleProgram);
    }

    /** Rời màn hình bài báo: dừng đọc và bỏ thanh điều khiển trên thông báo. */
    private void leaveArticle() {
        dismissRelated();
        if (articleIndex < 0) return;
        articleIndex = -1;
        if (NewsService.pendingUtility(articleProgram)) NewsService.releaseUtility(articleProgram);
        NewsService s = NewsService.get();
        if (s != null && articleProgram != null && s.program() == articleProgram) NewsService.command(this, NewsService.EXIT);
    }

    /** Rời màn hình bản tin đang nghe: dừng đọc. */
    private void leaveBulletin() {
        if (NewsService.pendingUtility(dailyProgram)) NewsService.releaseUtility(dailyProgram);
        if (opened != null && isPlaying(opened)) NewsService.command(this, NewsService.EXIT);
    }

    /** Từ thông báo trình phát: mở màn hình của bài báo hoặc bản tin đang phát (không phát lại từ đầu). */
    private void openPlaying() {
        NewsService n = NewsService.get();
        NewsService.Program p = n == null ? null : n.program();
        if (p == null) return;
        if (p.scripts != null) {   // bản tin
            if (current == bulletinR && opened != null && p.file != null && p.file.equals(opened.file)) return;
            Daily.Bulletin b = p.file == null ? null : Daily.read(p.file);
            if (b == null) { tab(true); return; }
            articleIndex = -1;
            dailyProgram = p;
            dailyProgramFile = b.file;
            opened = b;
            openFile = b.file;
            tab(true);
            show(bulletinR);
            return;
        }
        int at = n.item();
        if (p.brief || at < 0 || at >= p.stories.size()) { if (current != articleR) tab(p.brief); return; }
        if (current == articleR && articleProgram == p && articleIndex == at) return;
        articleIndex = -1;   // đổi màn hình mà không dừng bài đang đọc
        tab(false);
        articleList = p.stories;
        articleIndex = at;
        articleProgram = p;
        show(articleR);
    }

    private void articleScreenNow() {
        dismissRelated();
        closeSummary();
        if (articleIndex < 0 || articleList == null) return;
        Feed.Story s = articleList.get(articleIndex);
        screen(s.source);
        boolean trTitle = s.english && prefs.trTitle();
        int mode = s.english ? prefs.effectiveReadMode() : Prefs.READ_ORIGINAL;
        TextView h = text(content, trTitle ? titleOf(s) : s.title, prefs.textSize() + 3, INK);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
        TextView original = trTitle ? text(content, "Tiêu đề gốc: " + s.title, 15, MUTED) : null;
        int savedPos = prefs.articlePosition(s.url);
        text(content, s.source + (s.time > 0 ? " · " + dayClock.format(new Date(s.time)) : "") + " · bài " + (articleIndex + 1) + " trên " + articleList.size()
                + (mode == Prefs.READ_BOTH ? " · song ngữ" : mode == Prefs.READ_TRANSLATED ? " · bản dịch" : "")
                + (savedPos > 0 ? " · đang nhớ đoạn " + (savedPos + 1) : ""), 14, MUTED);
        if (DocumentRequest.custom(s.url)) {
            Prefs.Voice voice = prefs.online() ? DocumentRequest.selected(prefs, "", "") : null;
            text(content, voice == null ? "Phát văn bản theo cài đặt giọng đọc."
                    : "Khi phát, nội dung văn bản được gửi tới " + Online.serviceName(voice.service) + ".", 14, MUTED);
        }
        // Thân bài chia thành từng đoạn riêng: người dùng tự vuốt qua từng đoạn bằng TalkBack hoặc đọc bằng mắt.
        LinearLayout bodyBox = new LinearLayout(this);
        bodyBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(bodyBox, new LinearLayout.LayoutParams(-1, -2));
        TextView wait = paragraph(bodyBox, mode == Prefs.READ_ORIGINAL ? "Đang tải bài báo…" : "Đang tải và dịch bài báo…", INK);
        actions(h, this::articleHeaderActs);
        int index = articleIndex;
        int restore = restoreArticleY;
        restoreArticleY = 0;
        work.submit(() -> {
            List<String> shown = new ArrayList<>();
            List<Boolean> translated = new ArrayList<>();
            String title = null;
            try {
                Extract.Article loadedArt;
                try {
                    loadedArt = Extract.load(s.url);
                } catch (Exception netErr) {
                    Extract.Article off = SavedArticles.loadOffline(this, s.url);
                    if (off != null) {
                        loadedArt = off;
                        Extract.registerCustom(s.url, off.title, off.paragraphs);
                    } else {
                        throw netErr;
                    }
                }
                List<String> ps = loadedArt.paragraphs;
                List<String> tr = null;
                if (trTitle || mode != Prefs.READ_ORIGINAL) {
                    List<String> all = new ArrayList<>();
                    all.add(s.title);
                    if (mode != Prefs.READ_ORIGINAL) all.addAll(ps);
                    try {
                        tr = Translate.many(all);
                        title = tr.get(0);
                    } catch (Exception e) {
                        shown.add("Chưa dịch được (" + (e.getMessage() == null ? "lỗi mạng" : e.getMessage()) + "), hiện bản gốc.");
                        translated.add(false);
                    }
                }
                for (int i = 0; i < ps.size(); i++) {
                    boolean hasTr = mode != Prefs.READ_ORIGINAL && tr != null && i + 1 < tr.size() && !tr.get(i + 1).isEmpty();
                    if (!hasTr || mode == Prefs.READ_BOTH) { shown.add(ps.get(i)); translated.add(false); }
                    if (hasTr) { shown.add(tr.get(i + 1)); translated.add(true); }
                }
            } catch (Exception e) {
                if (!s.summary.isEmpty()) { shown.add(s.summary); translated.add(false); }
                shown.add("Chưa tải được toàn văn: " + e.getMessage());
                translated.add(false);
            }
            String tt = title;
            main.post(() -> {
                if (articleIndex != index || current != articleR || bodyBox.getParent() != content) return;
                bodyBox.removeView(wait);
                for (int i = 0; i < shown.size(); i++)
                    paragraph(bodyBox, shown.get(i), translated.get(i) && mode == Prefs.READ_BOTH ? TRANSLATED : INK);
                if (trTitle && tt != null && !tt.isEmpty()) h.setText(tt);
                if (original != null && (tt == null || tt.isEmpty())) original.setVisibility(View.GONE);
                if (restore > 0) scroll.post(() -> {
                    if (current == articleR && bodyBox.getParent() == content) scroll.scrollTo(0, restore);
                });
                Haptics.loaded(this);
            });
        });
        playerBar(() -> { if (articleMine()) NewsService.command(this, NewsService.BACK); else say("Bấm Phát để nghe bài này."); },
                () -> {
                    if (articleMine()) NewsService.command(this, NewsService.TOGGLE);
                    else playArticle();
                    main.postDelayed(this::refreshPlayer, 300);
                },
                () -> { if (articleMine()) NewsService.command(this, NewsService.FORWARD); else say("Bấm Phát để nghe bài này."); },
                "Bài trước", () -> moveArticle(-1), "Bài sau", () -> moveArticle(1));
    }

    /** Một đoạn văn của bài: ô riêng để TalkBack dừng ở từng đoạn; chỉ giữ thao tác đọc/nghe phù hợp. */
    private TextView paragraph(LinearLayout box, String value, int color) {
        TextView t = text(box, value, prefs.textSize(), color);
        t.setLineSpacing(0, 1.2f);
        t.setFocusable(true);
        t.setPadding(t.getPaddingLeft(), dp(6), t.getPaddingRight(), dp(6));
        actions(t, this::articleParagraphActs);
        return t;
    }

    private String listenFromHere() {
        return prefs.continuous() ? "Nghe liên tục từ bài này" : "Nghe ngay trong danh sách";
    }

    private Act summaryAction(Feed.Story story, View source) {
        return new Act("Tóm tắt", () -> triggerAiSummary(story, source));
    }

    private void storyListActs(List<Act> out, Feed.Story x, int index, View source) {
        out.add(new Act("Đọc bài", () -> openArticle(filtered, index)));
        out.add(summaryAction(x, source));
        out.add(new Act(listenFromHere(), () -> playList(filtered, index, summary != null ? summary.getText().toString() : "Tin mới")));
        boolean saved = SavedArticles.isSaved(this, x.url);
        out.add(new Act(saved ? "Bỏ lưu đọc sau" : "Lưu đọc sau", () -> {
            if (saved) {
                SavedArticles.remove(this, x.url);
                say("Đã bỏ lưu khỏi tủ đọc sau.");
                return;
            }
            Extract.Article cached = Extract.cached(x.url);
            if (cached != null && !cached.paragraphs.isEmpty()) {
                SavedArticles.save(this, x, cached.paragraphs);
                say("Đã lưu bài vào tủ đọc sau ngoại tuyến.");
                return;
            }
            say("Đang tải bài để lưu đọc sau…");
            work.submit(() -> {
                try {
                    Extract.Article loaded = Extract.load(x.url);
                    SavedArticles.save(this, x, loaded.paragraphs);
                    main.post(() -> say("Đã lưu bài vào tủ đọc sau ngoại tuyến."));
                } catch (Exception e) {
                    main.post(() -> say("Chưa tải được bài để lưu."));
                }
            });
        }));
        out.add(new Act("Xuất hoặc Sao chép", () -> exportOrCopyStoryNow(x)));
        out.add(new Act("Chia sẻ liên kết", () -> share(x.title, x.url)));
    }

    private void exportOrCopyStoryNow(Feed.Story s) {
        Extract.Article cached = Extract.cached(s.url);
        if (cached != null && !cached.paragraphs.isEmpty()) {
            String title = cached.title.isEmpty() ? s.title : cached.title;
            downloadMenu(new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", cached.paragraphs), s.english);
            return;
        }
        Extract.Article off = SavedArticles.loadOffline(this, s.url);
        if (off != null && !off.paragraphs.isEmpty()) {
            String title = off.title.isEmpty() ? s.title : off.title;
            downloadMenu(new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", off.paragraphs), s.english);
            return;
        }
        say("Đang tải bài báo…");
        work.submit(() -> {
            try {
                Extract.Article loaded = Extract.load(s.url);
                String title = loaded.title.isEmpty() ? s.title : loaded.title;
                ArticleFiles f = new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", loaded.paragraphs);
                main.post(() -> downloadMenu(f, s.english));
            } catch (Exception e) {
                main.post(() -> say("Chưa tải được bài báo."));
            }
        });
    }

    private void copyStoryNow(Feed.Story s) {
        Extract.Article cached = Extract.cached(s.url);
        if (cached != null && !cached.paragraphs.isEmpty()) {
            String title = cached.title.isEmpty() ? s.title : cached.title;
            ArticleFiles f = new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", cached.paragraphs);
            copyArticleToClipboard(title, f.plain());
            return;
        }
        Extract.Article off = SavedArticles.loadOffline(this, s.url);
        if (off != null && !off.paragraphs.isEmpty()) {
            String title = off.title.isEmpty() ? s.title : off.title;
            ArticleFiles f = new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", off.paragraphs);
            copyArticleToClipboard(title, f.plain());
            return;
        }
        say("Đang tải bài để sao chép vào bảng nhớ tạm…");
        work.submit(() -> {
            try {
                Extract.Article loaded = Extract.load(s.url);
                String title = loaded.title.isEmpty() ? s.title : loaded.title;
                ArticleFiles f = new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", loaded.paragraphs);
                main.post(() -> copyArticleToClipboard(title, f.plain()));
            } catch (Exception e) {
                main.post(() -> say("Chưa tải được bài để sao chép."));
            }
        });
    }

    private void articleHeaderActs(List<Act> out) {
        out.add(new Act(OPTIONS, this::showReaderOptions));
        if (pToggle != null) out.add(new Act(playerPlaying() ? "Dừng" : "Phát", pToggle));
        if (pNext != null) out.add(new Act(pNextLabel, pNext));
        if (pPrev != null) out.add(new Act(pPrevLabel, pPrev));
    }

    private void articleParagraphActs(List<Act> out) {
        if (pToggle != null) out.add(new Act(playerPlaying() ? "Dừng" : "Phát", pToggle));
        if (pRewind != null) out.add(new Act("Tua lùi một đoạn", pRewind));
        if (pForward != null) out.add(new Act("Tua tới một đoạn", pForward));
        out.add(new Act("Tốc độ " + speedText() + ", bấm để đổi", this::cycleSpeed));
        if (articleList != null && articleIndex >= 0 && articleIndex < articleList.size()) {
            out.add(new Act(OPTIONS, this::showReaderOptions));
        }
    }

    private boolean articleMine() {
        NewsService n = NewsService.get();
        return n != null && articleProgram != null && n.program() == articleProgram;
    }

    private void moveArticle(int step) {
        int to = articleIndex + step;
        if (to < 0 || to >= articleList.size()) { say(step > 0 ? "Đã là bài cuối của danh sách." : "Đã là bài đầu."); return; }
        NewsService n = NewsService.get();
        if (n != null && articleProgram != null && n.program() == articleProgram) { articleIndex = to; n.goTo(to); }
        else {
            articleIndex = to;
            if (prefs.autoRead()) playArticle();
        }
        articleScreenNow();
    }

    // ------------------------------------------------------------------ chia sẻ, tải xuống (giữ từ bản 1.1)

    private void copyArticleToClipboard(String title, String contentText) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) { say("Không truy cập được bảng nhớ tạm."); return; }
        cm.setPrimaryClip(android.content.ClipData.newPlainText(title, contentText));
        say("Đã sao chép toàn bộ bài báo vào bảng nhớ tạm.");
    }

    private void closeReaderDialog() {
        AlertDialog old = readerDialog;
        readerDialog = null;
        if (old != null) old.dismiss();
    }

    private void trackReaderDialog(AlertDialog dialog) {
        int version = navigationVersion;
        readerDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (readerDialog != dialog) return;
            readerDialog = null;
            root.post(() -> {
                if (showing(version) && readerDialog == null && summaryDialog == null && relatedDialog == null)
                    restoreFocus(readerOptions);
            });
        });
    }

    private void showReaderOptions() {
        if (!readerOptions.isShown() || readerDialog != null || summaryDialog != null) return;
        boolean article = current == articleR;
        boolean brief = current == briefR;
        if (article ? articleList == null || articleIndex < 0 || articleIndex >= articleList.size()
                : !brief && (current != bulletinR || opened == null)) return;
        Feed.Story story = article ? articleList.get(articleIndex) : null;
        Daily.Bulletin bulletin = article ? null : opened;
        int version = navigationVersion;
        List<Act> tools = new ArrayList<>();
        if (brief) {
            tools.add(new Act("Tạo bản tin mới", this::createBulletin));
            tools.add(new Act("Bản tin tự động", () -> show(dailySettingsR)));
        } else if (!article) bulletinOptions(tools, bulletin);
        String[] labels = new String[tools.size()];
        for (int i = 0; i < tools.size(); i++) labels[i] = tools.get(i).label;
        if (article) {
            String save = SavedArticles.isSaved(this,story.url) ? "Bỏ lưu đọc sau" : "Lưu đọc sau";
            labels = RelatedStories.key(story.url).isEmpty()
                    ? new String[]{"Tóm tắt", "Chia sẻ", "Xuất", save}
                    : new String[]{"Tóm tắt", "Chia sẻ", "Xuất", save, RelatedStories.LABEL};
        }
        android.widget.ArrayAdapter<String> choices = new android.widget.ArrayAdapter<String>(
                this,android.R.layout.simple_list_item_1,labels) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView item = (TextView) super.getView(position, convertView, parent);
                item.setSingleLine(false);
                item.setMaxLines(Integer.MAX_VALUE);
                item.setEllipsize(null);
                item.setTextColor(INK);
                item.setMinHeight(dp(48));
                item.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,-2));
                return item;
            }
        };
        AlertDialog menu = showDialog(new AlertDialog.Builder(this).setTitle(OPTIONS)
                .setAdapter(choices, (d,i) -> {
                    // Reading can advance while the list is visible. Never act on a replacement item.
                    if (readerDialog != d || !showing(version)) return;
                    if (!article) {
                        if (brief ? current != briefR : current != bulletinR || opened != bulletin) return;
                        closeReaderDialog();
                        tools.get(i).run.run();
                    } else if (currentArticle(story, version)) {
                        if (i == 0) {
                            closeReaderDialog();
                            triggerAiSummary(story, readerOptions);
                        } else if (i == 1) {
                            trackReaderDialog(shareMenu(story));
                        } else if (i == 3) {
                            toggleSaveArticle(story);
                        } else if (i == 4) {
                            closeReaderDialog();
                            showRelatedStories(story,false);
                        } else {
                            Extract.Article a = Extract.cached(story.url);
                            if (a == null) { say("Hãy chờ ứng dụng tải được toàn văn."); return; }
                            ArticleFiles f = new ArticleFiles(a.title.isEmpty() ? story.title : a.title,
                                    story.source, story.url, story.time > 0 ? dayClock.format(new Date(story.time)) : "", a.paragraphs);
                            trackReaderDialog(downloadMenu(f, story.english));
                        }
                    }
                }).setNegativeButton("Đóng", null));
        trackReaderDialog(menu);
    }

    private AlertDialog shareMenu(Feed.Story s) {
        boolean document = DocumentRequest.custom(s.url);
        String[] items = {"Chia sẻ link gốc", "Sao chép toàn bộ bài báo vào bảng nhớ tạm", "Chia sẻ nội dung", "Mở trong Trình soạn thảo Meridian"};
        if (document) items = java.util.Arrays.copyOfRange(items, 1, items.length);
        return showDialog(new AlertDialog.Builder(this).setTitle(document ? "Chia sẻ văn bản" : "Chia sẻ bài báo")
                .setItems(items, (d, which) -> {
            int i = document ? which + 1 : which;
            if (i == 0) { share(s.title, s.url); return; }
            Extract.Article a = Extract.cached(s.url);
            if (a == null) { say("Hãy chờ ứng dụng tải được toàn văn."); return; }
            String title = a.title.isEmpty() ? s.title : a.title;
            ArticleFiles f = new ArticleFiles(title, s.source, s.url, s.time > 0 ? dayClock.format(new Date(s.time)) : "", a.paragraphs);
            if (i == 1) copyArticleToClipboard(title, f.plain());
            else if (i == 2) share(s.title, DocumentRequest.custom(s.url) ? a.text() : f.plain());
            else if (i == 3) {
                if (!PluginHostBridge.openTextInEditor(this, title, f.plain())) {
                    say("Chưa mở được Trình soạn thảo Meridian.");
                }
            }
        }).setNegativeButton("Đóng", null));
    }

    private void share(String title, String text) {
        if (DocumentRequest.custom(text)) { say("Văn bản này không có liên kết công khai. Hãy chọn chia sẻ nội dung."); return; }
        if (text == null || text.length() > DocumentRequest.LIMIT || title == null || title.length() > 512) {
            say("Bài quá dài để chia sẻ trực tiếp. Hãy xuất tệp."); return;
        }
        try {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text), "Chia sẻ bài báo"));
        } catch (RuntimeException e) { say("Bài báo quá dài để chia sẻ trực tiếp. Hãy dùng Xuất."); }
    }

    private Future<?> exportTask;

    private AlertDialog downloadMenu(ArticleFiles f, boolean english) {
        ArticleFiles.Format[] formats = ArticleFiles.Format.values();
        String[] labels = {
                "Sao chép toàn bộ bài báo vào bảng nhớ tạm",
                "Xuất tệp văn bản (.txt)",
                "Xuất tệp Word (.docx)",
                "Xuất tệp PDF (.pdf)",
                "Xuất trang web (.html)",
                "Xuất âm thanh WAV",
                "Xuất âm thanh MP3",
                "Xuất âm thanh M4A"
        };
        return showDialog(new AlertDialog.Builder(this).setTitle("Xuất hoặc Sao chép").setItems(labels, (d, i) -> {
            if (i == 0) { copyArticleToClipboard(f.title, f.plain()); return; }
            if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9);
                say("Hãy cho phép lưu tệp rồi chọn Xuất lần nữa.");
                return;
            }
            download(f, formats[i - 1], english);
        }).setNegativeButton("Đóng", null));
    }

    private void download(ArticleFiles f, ArticleFiles.Format format, boolean english) {
        Prefs.Voice voice = format.audio() ? DocumentRequest.selected(prefs, "", "") : null;
        if (format.audio() && prefs.online() && voice == null) {
            say("Chưa chọn giọng trực tuyến. Hãy chọn giọng rồi xuất lại.");
            return;
        }
        exportFile(f, format, english, voice);
    }

    private void exportFile(ArticleFiles f, ArticleFiles.Format format, boolean english, Prefs.Voice voice) {
        if (exportTask != null && !exportTask.isDone()) { say("Một tệp đang được tải xuống."); return; }
        TextView progress = new TextView(this);
        progress.setText(format.audio() ? "Đang chuẩn bị giọng đọc…" : "Đang lưu tệp…");
        progress.setPadding(dp(24), dp(14), dp(24), dp(10));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Tải " + format.extension.toUpperCase(Locale.ROOT)).setView(progress)
                .setCancelable(false).setNegativeButton("Hủy", (d, i) -> { if (exportTask != null) exportTask.cancel(true); }).create();
        showDialog(dialog);
        VoiceProfile profile = new VoiceProfile(prefs.engine(), english ? prefs.voiceEn() : prefs.voiceVi(), prefs.rate(), prefs.pitch(), 1f,
                Collections.<AiDancingClient.Voice>emptyList());
        Locale lang = english ? Locale.US : VoiceProfile.VIETNAMESE;
        exportTask = work.submit(() -> {
            try {
                String name = format.audio()
                        ? ArticleAudio.export(getApplicationContext(), f, format, profile, lang, voice,
                            m -> main.post(() -> progress.setText(m)),
                            writer -> ArticleFiles.publish(getApplicationContext(), f.name(format), format, writer))
                        : ArticleFiles.publish(getApplicationContext(), f.name(format), format, out -> f.write(format, out));
                main.post(() -> { if (dialog.isShowing()) dialog.dismiss(); say("Đã lưu trong Download. " + name); });
            } catch (Exception e) {
                main.post(() -> { if (dialog.isShowing()) dialog.dismiss(); say("Chưa tạo hoặc lưu được tệp. Kiểm tra giọng đọc và dung lượng rồi thử lại."); });
            }
        });
    }

    // ------------------------------------------------------------------ điểm tin nhanh

    private TextView dailyStatus;
    private int dailyShown = -1;
    private void briefScreen() {
        File selected = briefAt >= 0 && briefAt < recentBriefs.size() ? recentBriefs.get(briefAt).file : null;
        long now = System.currentTimeMillis();
        recentBriefs = Daily.recent(this, now);
        briefAt = 0;
        for (int i = 0; selected != null && i < recentBriefs.size(); i++)
            if (selected.equals(recentBriefs.get(i).file)) { briefAt = i; break; }
        screen("Điểm tin nhanh");
        dailyShown = Daily.version;
        dailyStatus = text(content, "", 15, ACCENT);
        showDailyStatus();
        if (prefs.dailyAuto()) {
            List<Daily.Upcoming> next = Daily.upcoming(now, Daily.enabledSlots(prefs), 2);
            if (!next.isEmpty()) heading("Sắp lên sóng");
            for (Daily.Upcoming u : next) upcomingCard(u, now);
        }
        heading("Bản tin đã có");
        List<Daily.Bulletin> all = recentBriefs;
        if (all.isEmpty()) text(content, "Chưa có bản tin nào trong 2 ngày qua."
                + (prefs.dailyAuto() ? " Dự kiến bắt đầu tổng hợp trước giờ lên sóng 5 phút." : ""), 15, MUTED);
        for (Daily.Bulletin b : all) {
            String head = Daily.WEEK.equals(b.key) ? "Đặc biệt · " + b.title : b.slot != null ? b.slot.clock() + " · " + b.title : Daily.clockOf(b.created) + " · " + b.title;
            card(head, cardLine(b), true, () -> openBulletin(b)).setTag(b.file);
        }
        List<Daily.Custom> customs = Daily.customs(prefs);
        if (!customs.isEmpty()) heading("Bản tin của tôi");
        for (Daily.Custom c : customs) {
            Daily.Bulletin last = Daily.latest(this, c.id);
            String sub = last != null ? cardLine(last) : c.times.isEmpty() ? "Chạm để tổng hợp và nghe" : "Đã hẹn lúc " + String.join(", ", c.times);
            card(c.name, sub, true, () -> { if (last != null) openBulletin(last); else buildCustomNow(c, true); });
        }
        if (!all.isEmpty() || !customs.isEmpty()) return;
        Button create = button(content, "＋ Tạo bản tin mới", this::createBulletin);
        create.setTypeface(Typeface.DEFAULT_BOLD);
        create.setTextColor(ACCENT);
    }

    // ------------------------------------------------------------------ bản tin sắp lên sóng: chọn giọng riêng

    private final Map<String, List<Prefs.Voice>> slotDraft = new HashMap<>();

    private static List<Prefs.Voice> allVoices() {
        List<Prefs.Voice> out = new ArrayList<>();
        for (String sv : Online.SERVICES) for (Online.VoiceInfo v : Online.voices(sv)) out.add(new Prefs.Voice(v.service, v.id, v.name, true));
        return out;
    }

    private List<Prefs.Voice> draftFor(Daily.Slot slot) {
        List<Prefs.Voice> d = slotDraft.get(slot.name());
        if (d == null) { d = prefs.slotVoices(slot.name()); slotDraft.put(slot.name(), d); }
        return d;
    }

    private static int indexOf(List<Prefs.Voice> list, Prefs.Voice v) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key().equals(v.key())) return i;
        return -1;
    }

    private String voicesLine(Daily.Slot slot) {
        List<Prefs.Voice> saved = prefs.slotVoices(slot.name());
        if (saved.isEmpty()) return "giọng theo Cài đặt bản tin";
        if (saved.size() <= 3) {
            List<String> n = new ArrayList<>();
            for (Prefs.Voice v : saved) n.add(v.name);
            return "giọng " + String.join(", ", n) + " (xoay vòng)";
        }
        return saved.size() + " giọng đã chọn, xoay vòng";
    }

    private void upcomingCard(Daily.Upcoming u, long now) {
        boolean today = Daily.today(u.at).equals(Daily.today(now));
        boolean building = now >= u.at - Daily.LEAD_MINUTES * 60_000L;
        String when = (today ? "hôm nay" : "ngày mai") + " lúc " + u.slot.clock();
        String sub = (building ? "Đang tổng hợp, lên sóng " + when : "Lên sóng " + when + ", tổng hợp trước 5 phút") + " · " + voicesLine(u.slot)
                + ". Chạm để chọn giọng.";
        LinearLayout c = card(u.slot.clock() + " · " + u.slot.title, sub, false, () -> pickSlotVoices(u.slot));
        actions(c, out -> {
            List<Prefs.Voice> d = draftFor(u.slot);
            out.add(new Act("Lưu giọng đã chọn, " + (d.isEmpty() ? "dùng giọng theo cài đặt" : d.size() + " giọng"), () -> saveSlotVoices(u.slot)));
            if (!prefs.slotVoices(u.slot.name()).isEmpty() || !d.isEmpty())
                out.add(new Act("Bỏ hết giọng đã chọn, dùng giọng theo cài đặt", () -> { d.clear(); saveSlotVoices(u.slot); }));
            for (Prefs.Voice v : allVoices()) {
                int at = indexOf(d, v);
                out.add(new Act((at >= 0 ? "Bỏ giọng " : "Chọn giọng ") + v.label(), () -> {
                    int i = indexOf(d, v);
                    if (i >= 0) d.remove(i); else d.add(v);
                    tell((i >= 0 ? "Đã bỏ " : "Đã chọn ") + v.name + ". " + d.size() + " giọng, chưa lưu.");
                }));
            }
        });
    }

    private void pickSlotVoices(Daily.Slot slot) {
        List<Prefs.Voice> all = allVoices(), d = draftFor(slot);
        String[] names = new String[all.size()];
        boolean[] on = new boolean[all.size()];
        for (int i = 0; i < names.length; i++) { names[i] = all.get(i).label(); on[i] = indexOf(d, all.get(i)) >= 0; }
        showDialog(new AlertDialog.Builder(this).setTitle("Giọng cho " + slot.title + " (đọc xoay vòng theo thứ tự chọn)")
                .setMultiChoiceItems(names, on, (dlg, w, x) -> {
                    int i = indexOf(d, all.get(w));
                    if (x && i < 0) d.add(all.get(w));
                    if (!x && i >= 0) d.remove(i);
                })
                .setPositiveButton("Lưu", (dlg, w) -> saveSlotVoices(slot))
                .setNeutralButton("Dùng giọng theo cài đặt", (dlg, w) -> { d.clear(); saveSlotVoices(slot); })
                .setNegativeButton("Hủy", (dlg, w) -> slotDraft.remove(slot.name()))
                );
    }

    private void saveSlotVoices(Daily.Slot slot) {
        List<Prefs.Voice> d = new ArrayList<>(draftFor(slot));
        prefs.slotVoices(slot.name(), d);
        slotDraft.remove(slot.name());
        String msg = d.isEmpty() ? "Đã lưu. " + slot.title + " dùng giọng theo Cài đặt bản tin."
                : "Đã lưu " + d.size() + " giọng cho " + slot.title + ", đọc xoay vòng theo thứ tự đã chọn.";
        if (!d.isEmpty() && !prefs.dailyOnline()) msg += " Để dùng, chọn Trực tuyến trong Bản tin tự động.";
        say(msg);
        if (current == briefR && history.isEmpty()) { int y = scroll.getScrollY(); briefScreen(); scroll.post(() -> scroll.scrollTo(0, y)); }
    }

    /** Dòng phụ của thẻ bản tin: số tin, giờ tổng hợp, tình trạng giọng đọc. */
    private String cardLine(Daily.Bulletin b) {
        StringBuilder s = new StringBuilder(b.count() + " tin · lúc " + Daily.clockOf(b.created));
        long now = System.currentTimeMillis();
        if (!b.date.equals(Daily.today(now))) s.append(" ").append(b.date.equals(Daily.today(now - 24 * 3600_000L)) ? "hôm qua" : "hôm kia");
        if (prefs.dailyOnline()) {
            int[] r = b.ready(Daily.audioDir(this, b.date));
            if (r[1] > 0 && r[0] < r[1]) s.append(" · giọng đọc ").append(r[0] * 100 / r[1]).append("%");
        }
        return s.toString();
    }

    /** Thẻ bản tin: tiêu đề đậm và một dòng phụ, chạm để mở (gom 1 điểm dừng TalkBack). */
    private LinearLayout card(String title, String sub, boolean ready, Runnable open) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf((app.green & 0x00FFFFFF) | 0x26000000),
                app.cardDrawable(ready), null));
        TextView t = text(c, title, 16, ready ? INK : MUTED);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(3));
        app.decorative(t);
        TextView s = text(c, sub, 14, ready ? ACCENT : MUTED);
        s.setPadding(0, 0, 0, 0);
        app.decorative(s);
        c.setClickable(true);
        c.setFocusable(true);
        c.setContentDescription(title + ". " + sub);
        c.setOnClickListener(v -> open.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        content.addView(c, lp);
        return c;
    }

    private void createBulletin() {
        showDialog(new AlertDialog.Builder(this).setTitle("Tạo bản tin mới").setItems(new String[]{
                "Bản tin theo sở thích: thời sự, đời sống, văn hóa, thể thao, kinh tế, pháp luật, công nghệ, thế giới, báo quốc tế song ngữ",
                "Bản tin tùy chọn: tự chọn báo, chủ đề, số tin, giờ tổng hợp và âm thanh"}, (d, w) -> {
            if (w == 0) pickInterests();
            else {
                draft = new Daily.Custom();
                draft.name = "Bản tin của tôi " + (Daily.customs(prefs).size() + 1);
                draftNew = true;
                show(customR);
            }
        }).setNegativeButton("Hủy", null));
    }

    private void showDailyStatus() {
        if (dailyStatus == null) return;
        String s = Daily.status;
        boolean busy = s.startsWith("Đang tổng hợp") || s.contains(": Đang");
        dailyStatus.setText(busy ? s : "");
        dailyStatus.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void dailyChanged() {
        if (current == bulletinR && openFile != null && Daily.version != dailyShown) { dailyShown = Daily.version; return; }
        if (current != briefR || !history.isEmpty()) return;
        if (Daily.version != dailyShown) { int y = scroll.getScrollY(); briefScreen(); scroll.post(() -> scroll.scrollTo(0, y)); return; }
        showDailyStatus();
    }

    // ------------------------------------------------------------------ màn hình một bản tin

    private Daily.Bulletin opened;
    private File openFile;
    private NewsService.Program dailyProgram;
    private File dailyProgramFile;
    private final Runnable bulletinR = this::bulletinScreen;

    // ------------------------------------------------------------------ bản tin chưa nghe (lối tắt ở biểu tượng ứng dụng)

    private List<Daily.Bulletin> unheardList = new ArrayList<>();
    private final Runnable unheardR = this::unheardScreen;

    /** Lối tắt "Bản tin chưa nghe": mở danh sách bản tin chưa nghe và phát ngay bản mới nhất. */
    private void openUnheard() {
        tab(true);
        android.content.Context app = getApplicationContext();
        work.submit(() -> {
            List<Daily.Bulletin> list = Daily.unheard(app);
            main.post(() -> {
                unheardList = list;
                if (list.isEmpty()) { say("Bạn đã nghe hết các bản tin. Bản tin mới sẽ có ở khung giờ tới."); return; }
                show(unheardR);
                say("Có " + list.size() + " bản tin chưa nghe.");
                openBulletin(list.get(0));
            });
        });
    }

    private void unheardScreen() {
        screen("Bản tin chưa nghe");
        List<Daily.Bulletin> left = new ArrayList<>();
        Set<String> heard = prefs.heard();
        for (Daily.Bulletin b : unheardList) if (!heard.contains(Daily.heardId(b))) left.add(b);
        if (left.isEmpty()) { text(content, "Bạn đã nghe hết các bản tin. Bản tin mới sẽ có ở khung giờ tới.", 16, MUTED); return; }
        text(content, left.size() + " bản tin chưa nghe, mới nhất ở trên. Bấm để nghe.", 15, MUTED);
        for (Daily.Bulletin b : left) button(content, b.title + ". " + cardLine(b), () -> openBulletin(b));
    }

    private boolean isPlaying(Daily.Bulletin b) {
        NewsService s = NewsService.get();
        return s != null && dailyProgram != null && s.program() == dailyProgram && s.active() && b.file != null && b.file.equals(dailyProgramFile);
    }

    /** Mở một bản tin và tự phát (nếu bản tin này chưa đang phát). */
    private void openBulletin(Daily.Bulletin b) {
        if (current == briefR && b.file != null)
            for (int i = 0; i < recentBriefs.size(); i++)
                if (b.file.equals(recentBriefs.get(i).file)) { briefAt = i; break; }
        opened = b;
        openFile = b.file;
        if (!isPlaying(b)) playDaily(b, 0);
        if (current == bulletinR) bulletinScreen(); else show(bulletinR);
    }

    private void bulletinScreen() {
        Daily.Bulletin b = opened;
        if (b == null) { back(); return; }
        screen(b.title);
        String line = cardLine(b);
        actions(text(content, line, 15, MUTED), out -> bulletinHeaderActs(out, b));
        playerBar(() -> { if (isPlaying(b)) NewsService.command(this, NewsService.BACK); else say("Bấm Phát để nghe bản tin."); },
                () -> {
                    if (isPlaying(b)) NewsService.command(this, NewsService.TOGGLE); else playDaily(b, 0);
                    main.postDelayed(this::refreshPlayer, 300);
                },
                () -> { if (isPlaying(b)) NewsService.command(this, NewsService.FORWARD); else say("Bấm Phát để nghe bản tin."); },
                "Tin trước", () -> { if (isPlaying(b)) NewsService.command(this, NewsService.PREV); else playDaily(b, 1); },
                "Tin sau", () -> { if (isPlaying(b)) NewsService.command(this, NewsService.NEXT); else playDaily(b, 1); });
        if (!b.stories.isEmpty()) {
            Button playAllBtn = button(content, "Phát tất cả tin (" + b.stories.size() + " tin)", () -> {
                playDaily(b, 0);
                main.postDelayed(this::refreshPlayer, 300);
            });
            playAllBtn.setTextColor(ACCENT);
        }
        heading("Các tin trong bản tin");
        storyButtons.clear();
        for (int i = 0; i < b.stories.size(); i++) {
            int item = i + 1;
            Button t = button(content, "", () -> {
                NewsService n = NewsService.get();
                if (isPlaying(b) && n != null) n.goTo(item); else playDaily(b, item);
            });
            t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            actions(t, out -> bulletinItemActs(out, b, item, t));
            storyButtons.add(t);
        }
        shownItem = -2;
        markItem();
    }

    private void bulletinOptions(List<Act> out, Daily.Bulletin b) {
        out.add(new Act("Chia sẻ bản tin MP3", () -> exportBulletin(b, true)));
        out.add(new Act("Tải bản tin MP3 về máy", () -> exportBulletin(b, false)));
        int item = currentBulletinItem(b);
        if (item > 0 && item <= b.count()) {
            Feed.Story story = b.stories.get(item - 1);
            out.add(new Act("Tóm tắt tin " + item, () -> {
                if (item == currentBulletinItem(b)) triggerAiSummary(story, readerOptions);
                else say("Tin đang đọc đã thay đổi. Hãy chọn lại.");
            }));
        }
        Daily.Custom custom = b.custom() ? Daily.custom(prefs, b.customId()) : null;
        if (custom == null && b.slot != null) out.add(new Act("Tổng hợp lại", () -> confirm("Tổng hợp lại " + b.slot.title + "?",
                "Các bản tin của khung giờ này sẽ được gom lại từ đầu với tin mới nhất.", "Tổng hợp lại", () -> { back(); buildNow(b.slot, true); })));
        else if (Daily.WEEK.equals(b.key)) out.add(new Act("Tổng hợp lại", () -> confirm("Tổng hợp lại bản tin " + Daily.WEEK_TITLE + "?",
                "Bản tin sẽ được gom lại từ các tin nổi bật nhất của 7 ngày qua.", "Tổng hợp lại", this::buildWeekNow)));
        if (custom != null) {
            out.add(new Act("Tổng hợp lại", () -> buildCustomNow(custom, true)));
            out.add(new Act("Sửa", () -> { draft = custom.copy(); draftNew = false; show(customR); }));
            out.add(new Act("Xóa", () -> confirm("Xóa bản tin " + custom.name + "?", "Bản tin tự tạo này và giờ tổng hợp của nó sẽ bị xóa.", "Xóa", () -> {
                List<Daily.Custom> list = Daily.customs(prefs);
                for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(custom.id)) list.remove(i);
                Daily.saveCustoms(prefs, list);
                Daily.schedule(this);
                back();
            })));
        } else if (b.slot != null && Daily.interest(b.key) != null) {
            Daily.Interest in = Daily.interest(b.key);
            out.add(new Act("Bỏ sở thích", () -> confirm("Bỏ sở thích " + in.label + "?", "Các khung giờ sau sẽ không tổng hợp bản tin " + in.label + " nữa.", "Bỏ", () -> {
                Set<String> s = new LinkedHashSet<>(prefs.dailyInterests());
                s.remove(in.name());
                prefs.dailyInterests(s);
                say("Đã bỏ sở thích " + in.label + ".");
            })));
        }
    }

    private int currentBulletinItem(Daily.Bulletin b) {
        NewsService n = NewsService.get();
        if (n != null && isPlaying(b)) return n.item();
        return b == opened && NewsService.pendingUtility(dailyProgram) ? dailyProgram.start : -1;
    }

    private void bulletinHeaderActs(List<Act> out, Daily.Bulletin b) {
        out.add(new Act(playerPlaying() ? "Dừng" : "Phát", pToggle));
        out.add(new Act("Chia sẻ bản tin MP3", () -> exportBulletin(b, true)));
        out.add(new Act("Tải bản tin MP3 về máy", () -> exportBulletin(b, false)));
    }

    private void bulletinItemActs(List<Act> out, Daily.Bulletin b, int item, View source) {
        NewsService n = NewsService.get();
        boolean thisPlaying = isPlaying(b) && n != null && n.item() == item && n.playing();
        out.add(new Act(thisPlaying ? "Dừng" : "Phát tin này", () -> {
            if (thisPlaying) NewsService.command(this, NewsService.TOGGLE);
            else if (isPlaying(b) && n != null) n.goTo(item);
            else playDaily(b, item);
        }));
        if (item > 0 && item <= b.stories.size()) out.add(summaryAction(b.stories.get(item - 1), source));
        if (b.count() > 1 && pNext != null) out.add(new Act("Tin sau", pNext));
        if (b.count() > 1 && pPrev != null) out.add(new Act("Tin trước", pPrev));
        if (pRewind != null) out.add(new Act("Tua lùi một đoạn", pRewind));
        if (pForward != null) out.add(new Act("Tua tới một đoạn", pForward));
        out.add(new Act("Tốc độ " + speedText() + ", bấm để đổi", this::cycleSpeed));
    }

    private final List<Button> storyButtons = new ArrayList<>();

    /** Đánh dấu mục hiện tại mà không viết lại tiêu đề hoặc di chuyển tiêu điểm. */
    private void markItem() {
        Daily.Bulletin b = opened;
        if (b == null) return;
        int item = currentBulletinItem(b);
        if (item == shownItem) return;
        shownItem = item;
        for (int i = 0; i < storyButtons.size() && i < b.stories.size(); i++) {
            Feed.Story x = b.stories.get(i);
            boolean now = i + 1 == item;
            Button row = storyButtons.get(i);
            if (row.getText().length() == 0) row.setText((i + 1) + ". " + x.title + " · " + x.source);
            if (row.isSelected() != now) row.setSelected(now);
            row.setTypeface(now ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void confirm(String title, String message, String yes, Runnable run) {
        showDialog(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton(yes, (d, w) -> run.run()).setNegativeButton("Hủy", null));
    }

    private int shownItem = -2;

    /** Cập nhật nút phát và tin đang đọc trên màn hình bản tin. */
    private void refreshBulletin() {
        if (current != bulletinR || opened == null) return;
        markItem();
    }

    private void playDaily(Daily.Bulletin b, int item) {
        android.content.Context app = getApplicationContext();
        work.submit(() -> Daily.heard(app, b));
        NewsService.Program p = b.program(this, prefs.dailyOnline());
        p.start = Math.max(0, Math.min(item, b.count() + 1));
        dailyProgram = p;
        dailyProgramFile = b.file;
        NewsService.start(this, p);
        if (current == bulletinR && opened == b) { markItem(); refreshPlayer(); }
        if (b.file != null && prefs.dailyOnline()) { Daily.priority = b.file.getName(); Daily.requestAudio(getApplicationContext()); }
    }

    private void buildNow(Daily.Slot slot, boolean again) {
        say("Đang tổng hợp " + slot.title + ", chờ khoảng một phút…");
        work.submit(() -> {
            if (again) Daily.clear(this, Daily.today(System.currentTimeMillis()), slot);
            int n = Daily.build(getApplicationContext(), slot, new java.util.concurrent.atomic.AtomicBoolean(), false);
            main.post(() -> {
                say(n > 0 ? "Đã tổng hợp " + n + " bản tin." : n == 0 ? "Không còn bản tin nào thiếu." : "Chưa tải được tin. Hãy kiểm tra mạng rồi thử lại.");
                if (current == briefR && history.isEmpty()) briefScreen();
            });
            if (n > 0) Daily.requestAudio(getApplicationContext());
        });
    }

    private void buildWeekNow() {
        say("Đang tổng hợp bản tin " + Daily.WEEK_TITLE + ", chờ khoảng một phút…");
        work.submit(() -> {
            Daily.Bulletin b = Daily.buildWeek(getApplicationContext(), new java.util.concurrent.atomic.AtomicBoolean(), false);
            main.post(() -> { if (b == null) say("Chưa tải được tin. Hãy kiểm tra mạng rồi thử lại."); else openBulletin(b); });
        });
    }

    /** Bấm vào bản tin tự tạo: bắt đầu tổng hợp rồi phát luôn. */
    private void buildCustomNow(Daily.Custom c, boolean play) {
        if (c.sources.isEmpty()) { say("Bản tin " + c.name + " chưa chọn báo nào. Hãy bấm Sửa để chọn báo."); return; }
        say("Đang tổng hợp " + c.name + ", chờ khoảng nửa phút…");
        work.submit(() -> {
            Daily.Bulletin b = Daily.buildCustom(getApplicationContext(), c, null, new java.util.concurrent.atomic.AtomicBoolean(), false);
            main.post(() -> {
                if (b == null) { say("Chưa tải được tin cho " + c.name + ". Hãy kiểm tra mạng hoặc chọn thêm báo."); return; }
                if (play) openBulletin(b);
                else if (current == briefR && history.isEmpty()) briefScreen();
            });
            if (b != null && !play) Daily.requestAudio(getApplicationContext());
        });
    }

    private void pickInterests() {
        Daily.Interest[] all = Daily.Interest.values();
        String[] names = new String[all.length];
        boolean[] on = new boolean[all.length];
        Set<String> chosen = prefs.dailyInterests();
        for (int i = 0; i < all.length; i++) { names[i] = all[i].label; on[i] = chosen.contains(all[i].name()); }
        showDialog(new AlertDialog.Builder(this).setTitle("Chọn sở thích (mỗi sở thích một bản tin)").setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("Lưu", (d, w) -> {
                    Set<String> out = new LinkedHashSet<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) out.add(all[i].name());
                    prefs.dailyInterests(out);
                    Daily.Slot slot = Daily.due(System.currentTimeMillis(), Daily.enabledSlots(prefs));
                    if (out.isEmpty()) say("Đã bỏ chọn sở thích.");
                    else if (slot != null) buildNow(slot, false);
                    else say("Đã lưu " + out.size() + " sở thích. Bản tin theo sở thích sẽ có từ khung giờ tới.");
                    if (current == briefR) briefScreen();
                }).setNegativeButton("Hủy", null));
    }

    // ------------------------------------------------------------------ quyền chạy nền

    private boolean needsNotificationPermission() {
        return Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }

    private void backgroundLog() {
        StringBuilder details = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("HH:mm dd/MM", Locale.ROOT);
        f.setTimeZone(ZONE);
        long now = System.currentTimeMillis();
        long hot = Hot.nextAlarm(this);
        if (prefs.hotOn() && hot > now) details.append("Tin nóng: ").append(f.format(new Date(hot))).append("\n");
        long next = Daily.next(now, prefs.dailyAuto() ? Daily.enabledSlots(prefs) : Collections.emptySet(), Daily.customs(prefs), prefs.weekOn());
        if (next > now) details.append("Bản tin kế tiếp: ").append(f.format(new Date(next))).append("\n");
        details.append("Bản tin và âm thanh: ").append(String.format(Locale.ROOT, "%.1f", Daily.size(Daily.root(this)) / 1048576.0).replace('.', ',')).append(" MB\n");
        String log = prefs.bgLog();
        details.append(log.isEmpty() ? "Chưa có lần chạy nền nào." : log);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Nhật ký chạy nền")
                .setMessage(details).setPositiveButton("Đóng", null);
        android.app.AlarmManager alarm = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
        List<Act> fixes = new ArrayList<>();
        if ((prefs.dailyNotify() || prefs.hotOn()) && needsNotificationPermission())
            fixes.add(new Act("Cho phép thông báo", () -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 6)));
        if (next > now && Build.VERSION.SDK_INT >= 31 && alarm != null && !alarm.canScheduleExactAlarms())
            fixes.add(new Act("Báo thức chính xác (tùy chọn)", this::openExactAlarmSetting));
        if (!fixes.isEmpty()) dialog.setNeutralButton("Thiết lập chạy nền", (d, w) -> {
            String[] labels = new String[fixes.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = fixes.get(i).label;
            showDialog(new AlertDialog.Builder(this).setTitle("Thiết lập chạy nền")
                    .setItems(labels, (choice, index) -> fixes.get(index).run.run()).setNegativeButton("Hủy", null));
        });
        showDialog(dialog);
    }

    private void openExactAlarmSetting() {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException unavailable) {
            say("Không mở được cài đặt báo thức chính xác.");
        }
    }

    // ------------------------------------------------------------------ chia sẻ và tải bản tin MP3

    private void exportBulletin(Daily.Bulletin b, boolean share) {
        if (!share && Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9);
            say("Hãy cho phép lưu tệp rồi bấm Tải về máy lần nữa.");
            return;
        }
        if (exportTask != null && !exportTask.isDone()) { say("Đang tạo một tệp bản tin, hãy chờ xong."); return; }
        TextView progress = new TextView(this);
        progress.setText("Đang chuẩn bị bản tin…");
        progress.setPadding(dp(24), dp(14), dp(24), dp(10));
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(share ? "Chia sẻ bản tin MP3" : "Tải bản tin MP3 về máy").setView(progress)
                .setCancelable(false).setNegativeButton("Hủy", (d, i) -> { stop.set(true); if (exportTask != null) exportTask.cancel(true); }).create();
        showDialog(dialog);
        exportTask = work.submit(() -> {
            try {
                File f = Daily.export(getApplicationContext(), b, prefs, this::speakEnglish, m -> main.post(() -> progress.setText(m)), stop);
                if (share) {
                    main.post(() -> {
                        if (dialog.isShowing()) dialog.dismiss();
                        Uri uri = ShareFiles.uri(this, f);
                        Intent send = new Intent(Intent.ACTION_SEND).setType("audio/mpeg").putExtra(Intent.EXTRA_STREAM, uri)
                                .putExtra(Intent.EXTRA_SUBJECT, b.title).putExtra(Intent.EXTRA_TITLE, f.getName())
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        send.setClipData(android.content.ClipData.newRawUri(f.getName(), uri));
                        try { startActivity(Intent.createChooser(send, "Chia sẻ bản tin " + b.title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
                        catch (Exception e) { say("Máy chưa có ứng dụng nhận tệp âm thanh."); }
                    });
                } else {
                    String name = ArticleFiles.publish(getApplicationContext(), f.getName(), ArticleFiles.Format.MP3, out -> ArticleFiles.copy(f, out));
                    main.post(() -> { if (dialog.isShowing()) dialog.dismiss(); say("Đã lưu trong thư mục Download: " + name); });
                }
            } catch (Exception e) {
                main.post(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    say(stop.get() ? "Đã hủy." : e.getMessage() == null ? "Chưa tạo được tệp bản tin." : e.getMessage());
                });
            }
        });
    }

    private TextToSpeech exportTts;
    private final java.util.concurrent.atomic.AtomicInteger exportIds = new java.util.concurrent.atomic.AtomicInteger();

    /** Đọc một đoạn tiếng Anh (hoặc khi không có giọng online) bằng giọng hệ thống ra tệp WAV. Chạy ở luồng nền. */
    private File speakEnglish(String text) throws Exception {
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        boolean[] ok = {false};
        synchronized (this) {
            if (exportTts == null) {
                String engine = prefs.engine();
                TextToSpeech.OnInitListener l = s -> { ok[0] = s == TextToSpeech.SUCCESS; ready.countDown(); };
                exportTts = engine.isEmpty() ? new TextToSpeech(getApplicationContext(), l) : new TextToSpeech(getApplicationContext(), l, engine);
                if (!ready.await(15, java.util.concurrent.TimeUnit.SECONDS) || !ok[0]) { exportTts = null; throw new java.io.IOException("Chưa mở được giọng đọc hệ thống."); }
            }
        }
        boolean english = text.matches("[\\p{ASCII}’‘“”–—…]*");
        Locale lang = english ? Locale.US : new Locale("vi", "VN");
        String want = english ? prefs.voiceEn() : prefs.voiceVi();
        File out = new File(getCacheDir(), "he-thong-" + exportIds.incrementAndGet() + ".wav");
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        synchronized (this) {
            exportTts.setLanguage(lang);
            try { if (!want.isEmpty()) for (Voice v : exportTts.getVoices()) if (v.getName().equals(want)) exportTts.setVoice(v); } catch (RuntimeException ignored) { }
            exportTts.setSpeechRate(prefs.rate());
            exportTts.setPitch(prefs.pitch());
            exportTts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { done.countDown(); }
                @Override public void onError(String id) { done.countDown(); }
            });
            if (exportTts.synthesizeToFile(text, new Bundle(), out, "x" + out.getName()) != TextToSpeech.SUCCESS) throw new java.io.IOException("Giọng hệ thống không đọc được đoạn này.");
        }
        if (!done.await(90, java.util.concurrent.TimeUnit.SECONDS) || out.length() < 100) throw new java.io.IOException("Giọng hệ thống chưa tạo được âm thanh.");
        return out;
    }

    // ------------------------------------------------------------------ bản tin tự tạo

    private static String soundName(String ref, String name) {
        if (ref == null || ref.isEmpty()) return "mặc định";
        if (ref.startsWith("theme:")) return Sfx.Theme.of(ref.substring(6)).label;
        return name == null || name.isEmpty() ? "âm thanh trên máy" : name;
    }

    private Daily.Custom draft;
    private boolean draftNew;
    private final Runnable customR = this::customEditor;
    private static final int PICK_RINGTONE = 70, PICK_FILE = 80;
    private MediaPlayer soundPreview;

    private void customEditor() {
        if (draft == null) { back(); return; }
        screen(draftNew ? "Tạo bản tin mới" : "Sửa bản tin");
        button(content, "Tên bản tin: " + draft.name, () -> ask("Tên bản tin", draft.name, n -> { if (!n.trim().isEmpty()) draft.name = n.trim(); customEditor(); }));
        List<String> names = new ArrayList<>();
        for (Catalog.Source s : Catalog.ALL) if (draft.sources.contains(s.id())) names.add(s.name);
        button(content, "Báo: " + (names.isEmpty() ? "chưa chọn" : names.size() + " báo (" + String.join(", ", names.size() > 4 ? names.subList(0, 4) : names) + (names.size() > 4 ? "…" : "") + ")"), this::pickCustomSources);
        button(content, "Chủ đề: " + (draft.topics.isEmpty() ? "tin mới nhất của mỗi báo" : String.join(", ", draft.topics)), this::pickCustomTopics);
        TextView count = text(content, "Số tin: " + draft.count, 16, INK);
        seek(content, 5, 30, draft.count, v -> { draft.count = v; count.setText("Số tin: " + v); }, "Số tin");
        heading("Thời gian tổng hợp");
        if (draft.times.isEmpty()) text(content, "Chưa đặt giờ: bản tin chỉ tổng hợp khi bạn bấm Tổng hợp và nghe ngay.", 15, MUTED);
        for (String t : new ArrayList<>(draft.times)) {
            LinearLayout r = row();
            TextView tv = text(r, "Tự tổng hợp lúc " + t, 16, INK);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            small(r, "Bỏ giờ " + t, () -> { draft.times.remove(t); customEditor(); });
            content.addView(r);
        }
        button(content, "Thêm giờ tự tổng hợp", () -> {
            Calendar c = Calendar.getInstance();
            new TimePickerDialog(this, (v, h, m) -> {
                String t = String.format(Locale.ROOT, "%02d:%02d", h, m);
                if (!draft.times.contains(t)) draft.times.add(t);
                Collections.sort(draft.times);
                customEditor();
            }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
        });
        heading("Âm thanh");
        button(content, "Nhạc mở đầu: " + soundName(draft.intro, draft.introName), () -> pickSound(0));
        button(content, "Tiếng chuyển tin: " + soundName(draft.chime, draft.chimeName), () -> pickSound(1));
        button(content, "Nhạc kết thúc: " + soundName(draft.outro, draft.outroName), () -> pickSound(2));
        LinearLayout r = row();
        small(r, "Nghe mở đầu", () -> previewSound(draft.intro, Sfx.Kind.INTRO));
        small(r, "Nghe chuyển tin", () -> previewSound(draft.chime, Sfx.Kind.CHIME));
        small(r, "Nghe kết thúc", () -> previewSound(draft.outro, Sfx.Kind.OUTRO));
        content.addView(r);
        text(content, "Không chọn thì dùng âm thanh mặc định. Lời chào và lời chúc cuối bản tin tự đổi theo buổi sáng, trưa, chiều, tối.", 14, MUTED);
        Button save = button(content, "Lưu bản tin", () -> saveDraft(false));
        save.setTypeface(Typeface.DEFAULT_BOLD);
        button(content, "Lưu và tổng hợp ngay", () -> saveDraft(true));
    }

    private void saveDraft(boolean now) {
        if (draft.sources.isEmpty()) { say("Hãy chọn ít nhất một báo."); return; }
        List<Daily.Custom> list = Daily.customs(prefs);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(draft.id)) { list.set(i, draft); found = true; }
        if (!found) list.add(draft);
        Daily.saveCustoms(prefs, list);
        Daily.schedule(this);
        Daily.Custom saved = draft;
        say("Đã lưu bản tin " + saved.name + (saved.times.isEmpty() ? "." : ", sẽ tự tổng hợp lúc " + String.join(", ", saved.times) + "."));
        stopSoundPreview();
        back();
        if (now) buildCustomNow(saved, true);
    }

    private void pickCustomSources() {
        List<Catalog.Source> all = new ArrayList<>(Catalog.ALL);
        Collections.sort(all, (a, b) -> Integer.compare(Catalog.sourceGroup(a), Catalog.sourceGroup(b)));
        String[] group = {"Trong nước", "Quốc tế", "Địa phương"};
        String[] names = new String[all.size()];
        boolean[] on = new boolean[all.size()];
        for (int i = 0; i < names.length; i++) { names[i] = all.get(i).name + " · " + group[Catalog.sourceGroup(all.get(i))]; on[i] = draft.sources.contains(all.get(i).id()); }
        showDialog(new AlertDialog.Builder(this).setTitle("Chọn báo cho " + draft.name).setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("Xong", (d, w) -> {
                    draft.sources.clear();
                    for (int i = 0; i < on.length; i++) if (on[i]) draft.sources.add(all.get(i).id());
                    customEditor();
                }).setNegativeButton("Hủy", null));
    }

    private void pickCustomTopics() {
        Set<String> names = new LinkedHashSet<>();
        for (Catalog.Common c : Catalog.Common.values()) if (c != Catalog.Common.LATEST) names.add(c.label);
        for (Catalog.Source s : Catalog.ALL) if (draft.sources.contains(s.id())) for (Catalog.Topic t : s.topics) names.add(t.name);
        String[] list = names.toArray(new String[0]);
        boolean[] on = new boolean[list.length];
        for (int i = 0; i < list.length; i++) on[i] = draft.topics.contains(list[i]);
        showDialog(new AlertDialog.Builder(this).setTitle("Chủ đề (không chọn: tin mới nhất)").setMultiChoiceItems(list, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("Xong", (d, w) -> {
                    draft.topics.clear();
                    for (int i = 0; i < on.length; i++) if (on[i]) draft.topics.add(list[i]);
                    customEditor();
                }).setNegativeButton("Hủy", null));
    }

    /** kind: 0 mở đầu, 1 chuyển tin, 2 kết thúc. */
    private void pickSound(int kind) {
        Sfx.Theme[] themes = Sfx.Theme.values();
        String[] items = new String[themes.length + 3];
        items[0] = "Mặc định";
        for (int i = 0; i < themes.length; i++) items[i + 1] = "Có sẵn: " + themes[i].label;
        items[themes.length + 1] = "Nhạc chuông hoặc âm báo của máy…";
        items[themes.length + 2] = "Chọn tệp âm thanh trong máy…";
        String[] title = {"Nhạc mở đầu", "Tiếng chuyển tin", "Nhạc kết thúc"};
        showDialog(new AlertDialog.Builder(this).setTitle(title[kind]).setItems(items, (d, w) -> {
            if (w == 0) setSound(kind, "", "");
            else if (w <= themes.length) { setSound(kind, "theme:" + themes[w - 1].name(), themes[w - 1].label); previewSound("theme:" + themes[w - 1].name(), kindOf(kind)); }
            else if (w == themes.length + 1) {
                Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALL)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, title[kind]);
                try { startActivityForResult(i, PICK_RINGTONE + kind); } catch (Exception e) { say("Máy chưa mở được danh sách nhạc chuông."); }
            } else {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
                try { startActivityForResult(i, PICK_FILE + kind); } catch (Exception e) { say("Máy chưa mở được trình chọn tệp."); }
            }
            customEditor();
        }).setNegativeButton("Đóng", null));
    }

    private static Sfx.Kind kindOf(int kind) { return kind == 0 ? Sfx.Kind.INTRO : kind == 1 ? Sfx.Kind.CHIME : Sfx.Kind.OUTRO; }

    private void setSound(int kind, String ref, String name) {
        if (draft == null) return;
        if (kind == 0) { draft.intro = ref; draft.introName = name; }
        else if (kind == 1) { draft.chime = ref; draft.chimeName = name; }
        else { draft.outro = ref; draft.outroName = name; }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == VOICE_SEARCH) {
            java.util.ArrayList<String> heard = result == RESULT_OK && data != null ? data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS) : null;
            if (heard == null || heard.isEmpty() || heard.get(0).trim().isEmpty()) { say("Chưa nghe rõ, hãy bấm Tìm kiếm và thử lại."); return; }
            applySearch(heard.get(0));
            return;
        }
        if (request == REQ_OCR_IMAGE) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                runOcrFromUri(data.getData());
            }
            return;
        }
        if (result != RESULT_OK || data == null || draft == null) return;
        int kind;
        Uri uri;
        String name = "";
        if (request >= PICK_RINGTONE && request < PICK_RINGTONE + 3) {
            kind = request - PICK_RINGTONE;
            uri = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (uri == null) return;
            try { name = android.media.RingtoneManager.getRingtone(this, uri).getTitle(this); } catch (Exception ignored) { }
        } else if (request >= PICK_FILE && request < PICK_FILE + 3) {
            kind = request - PICK_FILE;
            uri = data.getData();
            if (uri == null) return;
            try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            } catch (Exception ignored) { }
        } else return;
        Uri kept = keepSound(uri, kind);
        setSound(kind, kept.toString(), name.isEmpty() ? "âm thanh trên máy" : name);
        if (current == customR) customEditor();
        previewSound(kept.toString(), kindOf(kind));
    }

    /** Chép âm thanh đã chọn vào bộ nhớ của ứng dụng (để dịch vụ chạy nền luôn mở được); lỗi thì giữ địa chỉ gốc. */
    private Uri keepSound(Uri uri, int kind) {
        File dir = new File(getFilesDir(), "am-thanh");
        if (!dir.isDirectory() && !dir.mkdirs()) return uri;
        File out = new File(dir, draft.id + "-" + kind + "-" + System.currentTimeMillis());
        try (java.io.InputStream in = getContentResolver().openInputStream(uri); java.io.OutputStream o = new java.io.FileOutputStream(out)) {
            if (in == null) return uri;
            byte[] buf = new byte[32768];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) { total += n; if (total > 20L * 1024 * 1024) throw new java.io.IOException("Tệp quá lớn"); o.write(buf, 0, n); }
            return Uri.fromFile(out);
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            return uri;
        }
    }

    private void previewSound(String ref, Sfx.Kind kind) {
        stopSoundPreview();
        if (ref == null || ref.isEmpty() || ref.startsWith("theme:")) {
            Sfx.Theme t = ref == null || ref.isEmpty() ? Sfx.Theme.DEFAULT : Sfx.Theme.of(ref.substring(6));
            work.submit(() -> Sfx.play(t, kind, 0.9f, null));
            return;
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(this, Uri.parse(ref));
            mp.prepare();
            mp.start();
            soundPreview = mp;
            main.postDelayed(() -> { if (soundPreview == mp) stopSoundPreview(); }, kind == Sfx.Kind.CHIME ? 3500 : 10_000);
        } catch (Exception e) { say("Chưa phát được âm thanh này; bản tin sẽ dùng âm thanh mặc định thay thế."); }
    }

    private void stopSoundPreview() {
        if (soundPreview != null) { try { soundPreview.release(); } catch (Exception ignored) { } soundPreview = null; }
    }

    // ------------------------------------------------------------------ cài đặt bản tin trong ngày

    private final Runnable dailySettingsR = this::dailySettings;

    private void dailySettings() {
        settingsPage("Cài đặt bản tin");
        settingSwitch("Tự tổng hợp bản tin", prefs.dailyAuto(), this::setDailyAuto);
        Daily.Slot[] slots = Daily.Slot.values();
        Set<String> enabled = prefs.dailySlots();
        List<String> on = new ArrayList<>();
        for (Daily.Slot s : slots) if (enabled.contains(s.name())) on.add(s.clock());
        setting("Khung giờ: " + (on.isEmpty() ? "chưa chọn" : String.join(", ", on)), () -> {
            String[] names = new String[slots.length];
            boolean[] c = new boolean[slots.length];
            for (int i = 0; i < slots.length; i++) { names[i] = slots[i].clock() + " · " + slots[i].title; c[i] = enabled.contains(slots[i].name()); }
            showDialog(new AlertDialog.Builder(this).setTitle("Khung giờ tự tổng hợp").setMultiChoiceItems(names, c, (d, w, x) -> c[w] = x)
                    .setPositiveButton("Lưu", (d, w) -> {
                        Set<String> out = new LinkedHashSet<>();
                        for (int i = 0; i < c.length; i++) if (c[i]) out.add(slots[i].name());
                        prefs.dailySlots(out);
                        Daily.schedule(this);
                        dailySettings();
                    }).setNegativeButton("Hủy", null));
        });
        slider("Số tin mỗi bản tin", 12, 20, prefs.dailyCount(), String::valueOf, prefs::dailyCount);
        setting("Tốc độ phát: " + speedText(), () -> { cycleSpeed(); dailySettings(); });
        String[] dailySources = {"Ngoại tuyến (theo cài đặt giọng đọc)", "Trực tuyến: gửi nội dung bản tin đến AI Dancing hoặc ZeroTTS theo bộ giọng đã chọn"};
        setting("Nguồn giọng bản tin: " + (prefs.dailyOnline() ? "Trực tuyến" : "Ngoại tuyến"), () -> {
            showDialog(new AlertDialog.Builder(this).setTitle("Chọn nguồn giọng bản tin")
                    .setSingleChoiceItems(dailySources, prefs.dailyOnline() ? 1 : 0, (d, w) -> {
                        d.dismiss();
                        prefs.dailyOnline(w == 1);
                        dailySettings();
                    }).setNegativeButton("Đóng", null));
        });
        if (prefs.dailyOnline()) {
            String[] pools = {"AI Dancing, 51 giọng", "ZeroTTS, 8 giọng", "Cả hai trang", "Danh sách giọng trực tuyến của tôi"};
            setting("Bộ giọng trực tuyến: " + pools[Math.max(0, Math.min(3, prefs.dailyPool()))], () -> showDialog(new AlertDialog.Builder(this).setTitle("Bộ giọng cho bản tin")
                    .setItems(pools, (d, w) -> { prefs.dailyPool(w); say("Áp dụng cho các bản tin tổng hợp từ giờ."); dailySettings(); })));
            settingSwitch("Tự tạo âm thanh bằng dịch vụ đã chọn", prefs.dailyPrepare(), v -> { prefs.dailyPrepare(v); if (v) Daily.requestAudio(this); });
            settingSwitch("Tăng tốc giọng trực tuyến đọc chậm", prefs.evenVoices(), v -> prefs.evenVoices(v));
        }
        settingSwitch("Thông báo bản tin mới", prefs.dailyNotify(), this::setDailyNotify);
        String weather = prefs.weather() ? Weather.sentenceFromLauncher(this) : "";
        String weatherLabel = "Đọc dự báo thời tiết";
        if (!weather.isEmpty() && weather.length() <= 52) weatherLabel += " · " + weather;
        settingSwitch(weatherLabel, prefs.weather(), active -> {
            prefs.weather(active);
            if (active && Weather.sentenceFromLauncher(this).isEmpty()) say(Weather.isLauncherInstalled(this)
                    ? "Mở Thời tiết trong Meridian Launcher để cập nhật." : "Cần cài Meridian Launcher để lấy dự báo.");
            dailySettings();
        });
        settingSwitch(Daily.WEEK_TITLE + " lúc 20 giờ Chủ nhật", prefs.weekOn(), v -> { prefs.weekOn(v); Daily.schedule(this); Hot.schedule(this); });
        setting("Tổng hợp bản tin " + Daily.WEEK_TITLE + " ngay", this::buildWeekNow);
        boolean[] fx = {prefs.briefMusic(), prefs.briefGreeting(), prefs.briefTransition(), prefs.briefEnding()};
        String[] fxName = {"Nhạc mở đầu", "Lời chào (buổi, ngày giờ)", "Hiệu ứng chuyển tin", "Lời kết, lời chúc và nhạc kết thúc"};
        for (int i = 0; i < 4; i++) {
            int k = i;
            settingSwitch(fxName[i], fx[i], v -> { fx[k] = v; prefs.briefEffects(fx[0], fx[1], fx[2], fx[3], prefs.briefName()); });
        }
        setting("Tên trong lời chào: " + (prefs.briefName().isEmpty() ? "không có" : prefs.briefName()), () -> ask("Tên của bạn (để trống nếu không cần)", prefs.briefName(), n -> {
            prefs.briefEffects(prefs.briefMusic(), prefs.briefGreeting(), prefs.briefTransition(), prefs.briefEnding(), n.trim());
            dailySettings();
        }));
        setting("Nghe thử các bộ hiệu ứng", () -> {
            Sfx.Theme[] themes = Sfx.Theme.values();
            String[] names = new String[themes.length];
            for (int i = 0; i < names.length; i++) names[i] = themes[i].label;
            showDialog(new AlertDialog.Builder(this).setTitle("Bộ hiệu ứng").setItems(names, (d, w) -> showDialog(new AlertDialog.Builder(this).setTitle(themes[w].label)
                    .setItems(new String[]{"Nghe nhạc mở đầu", "Nghe tiếng chuyển tin", "Nghe nhạc kết thúc"}, (d2, k) -> sfx(themes[w], kindOf(k)))
                    .setNegativeButton("Đóng", null))).setNegativeButton("Đóng", null));
        });
        if (prefs.dailyOnline()) setting("Tạo sẵn âm thanh ngay", () -> {
            if (!prefs.dailyPrepare()) { say("Hãy bật tự tạo âm thanh trước."); return; }
            Daily.requestAudio(this);
            say("Đã yêu cầu tạo âm thanh.");
        });
        setting("Xóa giọng đọc đã tạo sẵn", () -> { Daily.deleteAudio(this); say("Đã xóa."); });
        setting("Nhật ký chạy nền", this::backgroundLog);
    }

    private void sfx(Sfx.Kind k) { sfx(Sfx.Theme.DEFAULT, k); }
    private void sfx(Sfx.Theme t, Sfx.Kind k) { work.submit(() -> Sfx.play(t, k, 0.9f * prefs.sfxGain(), null)); }


    // ------------------------------------------------------------------ giọng nói hệ thống

    private TextToSpeech tts;
    private String ttsFor;
    private String vEngine, vVi, vEn;
    private int vAiQuality = Online.QUALITY_MEDIUM;
    private float vRate, vPitch;
    private boolean vEnglish;

    private static List<Voice> voicesForLang(TextToSpeech engine, boolean vietnamese) {
        List<Voice> list = new ArrayList<>();
        if (engine == null) return list;
        try {
            for (Voice v : engine.getVoices()) {
                String lang = v.getLocale().getLanguage();
                if (vietnamese ? lang.equals("vi") : lang.equals("en")) list.add(v);
            }
        } catch (RuntimeException ignored) { }
        Collections.sort(list, (a, b) -> a.getName().compareTo(b.getName()));
        return list;
    }

    private void voiceScreen() {
        settingsPage("Giọng đọc");
        String[] sources = {"Ngoại tuyến (giọng hệ thống / Trợ lý Meridian)", "Trực tuyến: gửi bài báo và văn bản đến AI Dancing hoặc ZeroTTS theo giọng đã chọn khi phát, tự đọc hoặc xuất âm thanh"};
        setting("Nguồn đang dùng: " + (prefs.online() ? "Trực tuyến" : "Ngoại tuyến"), () -> {
            showDialog(new AlertDialog.Builder(this).setTitle("Chọn nguồn giọng đọc")
                    .setSingleChoiceItems(sources, prefs.online() ? 1 : 0, (d, w) -> {
                        d.dismiss();
                        prefs.online(w == 1);
                        NewsService n = NewsService.get();
                        if (n != null) n.reloadVoice();
                        voiceScreen();
                    }).setNegativeButton("Đóng", null));
        });
        if (prefs.online()) {
            onlineVoiceSection();
        } else {
            systemVoiceSection();
        }
    }

    private void systemVoiceSection() {
        if (vEngine == null) { vEngine = prefs.engine(); vVi = prefs.voiceVi(); vEn = prefs.voiceEn(); vRate = prefs.rate(); vPitch = prefs.pitch(); vEnglish = prefs.englishVoice(); vAiQuality = prefs.aiQuality(); }
        boolean isAiVoice = Online.AI_VOICE.equals(vEngine);
        boolean isAssistant = Online.ASSISTANT.equals(vEngine);
        String targetEngine = (isAssistant || isAiVoice) ? "" : vEngine;
        if (tts == null || !targetEngine.equals(ttsFor)) {
            if (tts != null) tts.shutdown();
            ttsFor = targetEngine;
            TextToSpeech.OnInitListener ready = s -> main.post(() -> { if (titleView.getText().toString().equals("Giọng đọc") && !prefs.online()) voiceScreen(); });
            tts = targetEngine.isEmpty() ? new TextToSpeech(this, ready) : new TextToSpeech(this, ready, targetEngine);
            return;
        }
        List<TextToSpeech.EngineInfo> engines = tts.getEngines();
        String aiStatus = Online.aiVoiceDownloadStatus(this);
        String aiLabel = aiStatus != null && !aiStatus.isEmpty()
                ? "Giọng nói AI (" + aiStatus + ")"
                : "Giọng nói AI";
        String engineName = isAiVoice ? aiLabel
                : (isAssistant ? "Giọng Trợ lý Meridian" + (Online.isAssistantAvailable(this) ? "" : " (chưa tải gói)") : "mặc định của máy");
        if (!isAssistant && !isAiVoice) for (TextToSpeech.EngineInfo e : engines) if (e.name.equals(vEngine)) engineName = e.label;
        setting("Công cụ: " + engineName, () -> {
            String[] names = new String[engines.size() + 3];
            names[0] = "Mặc định của máy";
            names[1] = aiLabel;
            names[2] = "Giọng Trợ lý Meridian" + (Online.isAssistantAvailable(this) ? "" : " (chưa tải gói)");
            for (int i = 0; i < engines.size(); i++) names[i + 3] = engines.get(i).label;
            showDialog(new AlertDialog.Builder(this).setTitle("Công cụ giọng nói").setItems(names, (d, w) -> {
                vEngine = w == 0 ? "" : (w == 1 ? Online.AI_VOICE : (w == 2 ? Online.ASSISTANT : engines.get(w - 3).name));
                vVi = ""; vEn = "";
                if (Online.AI_VOICE.equals(vEngine) && !Online.isAiVoiceReady(this)) {
                    Online.ensureAiVoiceDownloading(this);
                    say("Đang tải xuống dữ liệu giọng nói…");
                }
                voiceScreen();
            }));
        });
        if (isAiVoice) {
            setting("Giọng tiếng Việt: " + Online.aiVoiceLabel(this, vVi), this::pickAiVoice);
            setting("Chất lượng giọng nói: " + Online.aiQualityLabel(vAiQuality), () ->
                    showDialog(new AlertDialog.Builder(this).setTitle("Chất lượng giọng nói")
                            .setSingleChoiceItems(Online.aiQualityLabels(), vAiQuality, (d, w) -> {
                                d.dismiss();
                                vAiQuality = Online.clampQuality(w);
                                voiceScreen();
                            }).setNegativeButton("Đóng", null)));
        } else if (!isAssistant) {
            if (!voicesForLang(tts, true).isEmpty()) {
                setting("Giọng tiếng Việt: " + (vVi.isEmpty() ? "mặc định" : vVi), () -> pickVoice(true));
            }
            if (!voicesForLang(tts, false).isEmpty()) {
                setting("Giọng tiếng Anh (báo quốc tế): " + (vEn.isEmpty() ? "mặc định" : vEn), () -> pickVoice(false));
            }
        }
        slider("Tốc độ đọc", 25, 300, Math.round(vRate * 100), v -> times(v / 100f), v -> vRate = v / 100f);
        slider("Cao độ giọng", 50, 200, Math.round(vPitch * 100), v -> times(v / 100f), v -> vPitch = v / 100f);
        settingSwitch("Đọc báo quốc tế bằng giọng tiếng Anh", vEnglish, on -> vEnglish = on);
        setting("Nghe thử tiếng Việt", () -> preview(false));
        setting("Nghe thử tiếng Anh", () -> preview(true));
        Button save = setting("Lưu giọng đọc", () -> {
            prefs.system(vEngine, vVi, vEn, vRate, vPitch, vEnglish);
            prefs.aiQuality(vAiQuality);
            NewsService n = NewsService.get();
            if (n != null) n.reloadVoice();
            say("Đã lưu giọng đọc.");
        });
        save.setTypeface(Typeface.DEFAULT_BOLD);
        setting("Cài thêm giọng đọc cho máy", () -> {
            try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Exception e) { say("Máy chưa mở được phần cài đặt giọng đọc."); }
        });
    }

    private void pickVoice(boolean vietnamese) {
        List<Voice> list = new ArrayList<>();
        try {
            for (Voice v : tts.getVoices()) {
                String lang = v.getLocale().getLanguage();
                if (vietnamese ? lang.equals("vi") : lang.equals("en")) list.add(v);
            }
        } catch (RuntimeException ignored) { }
        Collections.sort(list, (a, b) -> a.getName().compareTo(b.getName()));
        if (list.isEmpty()) { say("Công cụ này chưa có giọng " + (vietnamese ? "tiếng Việt" : "tiếng Anh") + "."); return; }
        String[] names = new String[list.size() + 1];
        names[0] = "Mặc định";
        for (int i = 0; i < list.size(); i++) {
            Voice v = list.get(i);
            names[i + 1] = v.getName() + (v.isNetworkConnectionRequired() ? " (cần mạng)" : "") + " · " + v.getLocale().getDisplayCountry(new Locale("vi"));
        }
        showDialog(new AlertDialog.Builder(this).setTitle(vietnamese ? "Giọng tiếng Việt" : "Giọng tiếng Anh").setItems(names, (d, w) -> {
            String name = w == 0 ? "" : list.get(w - 1).getName();
            if (vietnamese) vVi = name; else vEn = name;
            voiceScreen();
            preview(!vietnamese);
        }));
    }

    private void pickAiVoice() {
        List<Online.VoiceInfo> list = Online.aiVoices(this);
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).name;
        showDialog(new AlertDialog.Builder(this).setTitle("Chọn giọng nói AI").setItems(names, (d, w) -> {
            vVi = list.get(w).id;
            voiceScreen();
            preview(false);
        }));
    }

    private void pickTrAiVoice() {
        List<Online.VoiceInfo> list = Online.aiVoices(this);
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).name;
        showDialog(new AlertDialog.Builder(this).setTitle("Giọng đọc bản dịch").setItems(names, (d, w) -> {
            dVoice = list.get(w).id;
            intlScreen();
            previewTr();
        }));
    }

    private void preview(boolean english) {
        if (!english && Online.AI_VOICE.equals(vEngine)) {
            if (!Online.isAiVoiceReady(this)) {
                Online.ensureAiVoiceDownloading(this);
                say("Đang tải xuống dữ liệu giọng nói…");
                return;
            }
            previewOnline(Online.AI_VOICE, Online.encodeAiVoice(vVi, vAiQuality));
            return;
        }
        if (!english && Online.ASSISTANT.equals(vEngine)) {
            previewOnline(Online.ASSISTANT, "default");
            return;
        }
        if (tts == null) return;
        tts.setSpeechRate(vRate);
        tts.setPitch(vPitch);
        String want = english ? vEn : vVi;
        boolean set = false;
        try { if (!want.isEmpty()) for (Voice v : tts.getVoices()) if (v.getName().equals(want)) { tts.setVoice(v); set = true; } } catch (RuntimeException ignored) { }
        if (!set) tts.setLanguage(english ? Locale.US : new Locale("vi", "VN"));
        tts.speak(english ? "This is the voice for international news." : "Đây là giọng đọc báo của bạn. Chúc bạn một ngày tốt lành.", TextToSpeech.QUEUE_FLUSH, null, "thu");
    }

    // ------------------------------------------------------------------ giọng nói online

    private MediaPlayer previewPlayer;
    private String onlineService;

    private void onlineVoiceSection() {
        if (onlineService == null) onlineService = prefs.service();
        setting("Trang giọng trực tuyến: " + Online.serviceName(onlineService), () -> {
            String[] names = new String[Online.SERVICES.length];
            for (int i = 0; i < names.length; i++) names[i] = Online.serviceName(Online.SERVICES[i]) + " · " + Online.voices(Online.SERVICES[i]).size() + " giọng";
            showDialog(new AlertDialog.Builder(this).setTitle("Chọn trang giọng trực tuyến").setItems(names, (d, w) -> {
                onlineService = Online.SERVICES[w];
                prefs.service(onlineService);
                voiceScreen();
            }));
        });
        List<Prefs.Voice> mine = prefs.voices();
        Button addVoice = setting("Thêm giọng " + Online.serviceName(onlineService) + " (" + mine.size() + " đã lưu)", this::pickOnlineVoice);
        for (Prefs.Voice v : mine) {
            settingSwitch(v.label(), v.on, on -> {
                List<Prefs.Voice> all = prefs.voices();
                for (Prefs.Voice x : all) if (x.key().equals(v.key())) x.on = on;
                prefs.voices(all);
            });
            setting("Nghe thử hoặc xóa " + v.label(), () ->
                showDialog(new AlertDialog.Builder(this).setTitle(v.label())
                        .setItems(new String[]{"Nghe thử", "Xóa giọng"}, (d, w) -> {
                            if (w == 0) { previewOnline(v.service, v.id); return; }
                            List<Prefs.Voice> all = prefs.voices();
                            for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).key().equals(v.key())) all.remove(i);
                            prefs.voices(all);
                            settingItem = content.indexOfChild(addVoice);
                            voiceScreen();
                        }).setNegativeButton("Hủy", null)));
        }
        settingSwitch("Đổi giọng sau mỗi bài", prefs.rotate(), on -> prefs.rotate(on));
        settingSwitch("Tăng tốc giọng trực tuyến đọc chậm", prefs.evenVoices(), on -> prefs.evenVoices(on));
        slider("Tốc độ giọng trực tuyến", 50, 200, Math.round(prefs.onlineSpeed() * 100), v -> times(v / 100f), v -> prefs.onlineSpeed(v / 100f));
    }

    private void pickOnlineVoice() {
        List<Online.VoiceInfo> list = Online.voices(onlineService);
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
        showDialog(new AlertDialog.Builder(this).setTitle("Giọng của " + Online.serviceName(onlineService)).setItems(names, (d, w) -> {
            Online.VoiceInfo v = list.get(w);
            showDialog(new AlertDialog.Builder(this).setTitle(v.name).setItems(new String[]{"Nghe thử", "Thêm vào danh sách giọng đã chọn"}, (d2, w2) -> {
                if (w2 == 0) { previewOnline(v.service, v.id); pickOnlineVoice(); return; }
                List<Prefs.Voice> all = prefs.voices();
                for (Prefs.Voice x : all) if (x.service.equals(v.service) && x.id.equals(v.id)) { say("Giọng này đã có trong danh sách."); return; }
                all.add(new Prefs.Voice(v.service, v.id, v.name, true));
                prefs.voices(all);
                say("Đã thêm " + v.name);
                voiceScreen();
            }).setNegativeButton("Đóng", null));
        }).setNegativeButton("Đóng", null));
    }

    private void previewOnline(String service, String id) {
        stopPreview();
        say("Đang tạo giọng nghe thử, chờ vài giây…");
        work.submit(() -> {
            try {
                String sample = Online.AI_VOICE.equals(service)
                        ? "Đây là giọng đọc báo của bạn. Chúc bạn một ngày tốt lành."
                        : "Xin chào, đây là giọng đọc báo online của bạn.";
                File f = Online.speak(getCacheDir(), service, id, sample, new Online.Call());
                main.post(() -> {
                    try {
                        previewPlayer = new MediaPlayer();
                        previewPlayer.setDataSource(f.getPath());
                        previewPlayer.prepare();
                        previewPlayer.start();
                    } catch (Exception e) { say("Chưa phát được giọng nghe thử."); }
                });
            } catch (Exception e) {
                main.post(() -> say("Chưa tạo được giọng: " + e.getMessage()));
            }
        });
    }

    private void stopPreview() {
        if (previewPlayer != null) { try { previewPlayer.release(); } catch (Exception ignored) { } previewPlayer = null; }
    }

    // ------------------------------------------------------------------ cài đặt chung, hẹn giờ

    private void generalScreen() {
        settingsPage("Cài đặt chung");
        settingSwitch("Tự đọc khi mở bài", prefs.autoRead(), prefs::autoRead);
        settingSwitch("Đọc liên tục", prefs.continuous(), prefs::continuous);
        settingSwitch("Hiệu ứng chuyển bài", prefs.chime(), prefs::chime);
        slider("Cỡ chữ bài báo", 14, 34, prefs.textSize(), String::valueOf, prefs::textSize);
        slider("Âm lượng hiệu ứng", 0, 10, prefs.sfxVolume() / 10, v -> (v * 10) + "%", v -> prefs.sfxVolume(v * 10));
        setting("Nghe hiệu ứng chuyển bài", () -> sfx(Sfx.Theme.CONTINUOUS, Sfx.Kind.CHIME));
        setting("Nghe nhạc mở đầu", () -> sfx(Sfx.Theme.DEFAULT, Sfx.Kind.INTRO));
        settingSwitch("Thông báo tin nóng", prefs.hotOn(), on -> {
            prefs.hotOn(on); Hot.schedule(this);
            if (on && needsNotificationPermission())
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 6);
            generalScreen();
        });
        if (prefs.hotOn()) {
            int[] maxes = {1, 3, 5, 10, 20};
            setting("Số tin nóng mỗi ngày: tối đa " + prefs.hotMax() + " tin", () -> {
                String[] n = new String[maxes.length];
                for (int i = 0; i < n.length; i++) n[i] = "Tối đa " + maxes[i] + " tin mỗi ngày";
                showDialog(new AlertDialog.Builder(this).setTitle("Số tin nóng mỗi ngày").setItems(n, (d, w) -> { prefs.hotMax(maxes[w]); generalScreen(); }));
            });
            int[] gaps = {15, 30, 60, 120, 240};
            setting("Khoảng cách giữa hai tin nóng: " + gapName(prefs.hotGap()), () -> {
                String[] n = new String[gaps.length];
                for (int i = 0; i < n.length; i++) n[i] = "Ít nhất " + gapName(gaps[i]);
                showDialog(new AlertDialog.Builder(this).setTitle("Khoảng cách giữa hai thông báo").setItems(n, (d, w) -> { prefs.hotGap(gaps[w]); generalScreen(); }));
            });
            settingSwitch("Tắt tin nóng từ 22 giờ đến 6 giờ", prefs.hotQuiet(), on -> prefs.hotQuiet(on));
        }
        actions(setting("Hẹn giờ tắt" + (NewsService.sleepAt > 0 ? " (đang hẹn lúc " + new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(NewsService.sleepAt)) + ")" : " (chưa hẹn)"), this::sleepDialog), this::sleepActs);
        setting("Kiểm tra tin nóng ngay", () -> {
            if (DailyService.start(this, true)) say("Đang kiểm tra tin nóng.");
            else { Hot.expedited(this); say("Đã yêu cầu kiểm tra tin nóng."); }
        });
    }

    // ------------------------------------------------------------------ báo quốc tế: dịch và giọng đọc bản dịch

    private int dTool = -1;
    private String dEngine = "", dVoice = "";
    private int dAiQuality = Online.QUALITY_MEDIUM;
    private float dRate = 1f;
    private Prefs.Voice dOnline;
    private TextToSpeech trPreview;
    private String trPreviewFor;
    private static final String[] READ_MODES = {"Chỉ đọc nội dung gốc", "Đọc song ngữ (hai giọng đọc chồng lên nhau)", "Chỉ đọc nội dung dịch"};
    private static final int[] GAPS = {2, 3, 4, 5, 7, 10};

    private void intlScreen() {
        settingsPage("Báo quốc tế");
        if (dTool < 0) { dTool = prefs.trTool(); dEngine = prefs.trEngine(); dVoice = prefs.trVoiceName(); dRate = prefs.trRate(); dOnline = prefs.trOnline(); dAiQuality = prefs.trAiQuality(); }
        settingSwitch("Dịch tiêu đề bài báo", prefs.trTitle(), on -> { prefs.trTitle(on); if (adapter != null) adapter.notifyDataSetChanged(); });
        settingSwitch("Dịch nội dung bài báo", prefs.trContent(), on -> prefs.trContent(on));
        setting("Chế độ đọc: " + READ_MODES[prefs.readMode()], () -> showDialog(new AlertDialog.Builder(this).setTitle("Chế độ đọc báo quốc tế")
                .setSingleChoiceItems(READ_MODES, prefs.readMode(), (d, w) -> { d.dismiss(); prefs.readMode(w); intlScreen(); })
                .setNegativeButton("Đóng", null)));
        if (prefs.readMode() == Prefs.READ_BOTH) {
            setting("Giọng dịch vào sau giọng gốc: " + prefs.trGap() + " giây", () -> {
                String[] names = new String[GAPS.length];
                int at = 0;
                for (int i = 0; i < GAPS.length; i++) { names[i] = GAPS[i] + " giây"; if (GAPS[i] == prefs.trGap()) at = i; }
                showDialog(new AlertDialog.Builder(this).setTitle("Giọng dịch bắt đầu sau giọng gốc bao nhiêu giây").setSingleChoiceItems(names, at, (d, w) -> {
                    d.dismiss(); prefs.trGap(GAPS[w]); intlScreen();
                }).setNegativeButton("Đóng", null));
            });
            slider("Âm lượng giọng gốc", 0, 100, prefs.volOriginal(), v -> v + "%", prefs::volOriginal);
            slider("Âm lượng giọng dịch", 0, 100, prefs.volTranslated(), v -> v + "%", prefs::volTranslated);
        }
        if (prefs.readMode() == Prefs.READ_ORIGINAL) return;
        String[] tools = {"Ngoại tuyến (giọng hệ thống / Trợ lý Meridian)", "Trực tuyến: gửi văn bản đến giọng đã chọn ở AI Dancing hoặc ZeroTTS"};
        setting("Nguồn giọng đọc bản dịch: " + (dTool == 1 ? "Trực tuyến" : "Ngoại tuyến"), () -> showDialog(new AlertDialog.Builder(this).setTitle("Chọn nguồn giọng đọc bản dịch")
                .setSingleChoiceItems(tools, dTool == 1 ? 1 : 0, (d, w) -> { d.dismiss(); dTool = w; intlScreen(); }).setNegativeButton("Đóng", null)));
        if (dTool != 1) {
            boolean isAiVoice = Online.AI_VOICE.equals(dEngine);
            boolean isAssistant = Online.ASSISTANT.equals(dEngine);
            String targetEngine = (isAssistant || isAiVoice) ? "" : dEngine;
            if (trPreview == null || !targetEngine.equals(trPreviewFor)) {
                if (trPreview != null) trPreview.shutdown();
                trPreviewFor = targetEngine;
                TextToSpeech.OnInitListener ready = st -> main.post(() -> { if (current == intlR) intlScreen(); });
                trPreview = targetEngine.isEmpty() ? new TextToSpeech(this, ready) : new TextToSpeech(this, ready, targetEngine);
            } else {
                List<TextToSpeech.EngineInfo> engines = trPreview.getEngines();
                String aiStatus = Online.aiVoiceDownloadStatus(this);
                String aiLabel = aiStatus != null && !aiStatus.isEmpty()
                        ? "Giọng nói AI (" + aiStatus + ")"
                        : "Giọng nói AI";
                String engineName = isAiVoice ? aiLabel
                        : (isAssistant ? "Giọng Trợ lý Meridian" + (Online.isAssistantAvailable(this) ? "" : " (chưa tải gói)") : "mặc định của máy");
                if (!isAssistant && !isAiVoice) for (TextToSpeech.EngineInfo e : engines) if (e.name.equals(dEngine)) engineName = e.label;
                setting("Công cụ giọng nói: " + engineName, () -> {
                    String[] names = new String[engines.size() + 3];
                    names[0] = "Mặc định của máy";
                    names[1] = aiLabel;
                    names[2] = "Giọng Trợ lý Meridian" + (Online.isAssistantAvailable(this) ? "" : " (chưa tải gói)");
                    for (int i = 0; i < engines.size(); i++) names[i + 3] = engines.get(i).label;
                    showDialog(new AlertDialog.Builder(this).setTitle("Công cụ giọng nói").setItems(names, (d, w) -> {
                        dEngine = w == 0 ? "" : (w == 1 ? Online.AI_VOICE : (w == 2 ? Online.ASSISTANT : engines.get(w - 3).name));
                        dVoice = "";
                        if (Online.AI_VOICE.equals(dEngine) && !Online.isAiVoiceReady(this)) {
                            Online.ensureAiVoiceDownloading(this);
                            say("Đang tải xuống dữ liệu giọng nói…");
                        }
                        intlScreen();
                    }));
                });
                if (isAiVoice) {
                    setting("Giọng đọc bản dịch: " + Online.aiVoiceLabel(this, dVoice), this::pickTrAiVoice);
                    setting("Chất lượng giọng nói: " + Online.aiQualityLabel(dAiQuality), () ->
                            showDialog(new AlertDialog.Builder(this).setTitle("Chất lượng giọng nói")
                                    .setSingleChoiceItems(Online.aiQualityLabels(), dAiQuality, (d, w) -> {
                                        d.dismiss();
                                        dAiQuality = Online.clampQuality(w);
                                        intlScreen();
                                    }).setNegativeButton("Đóng", null)));
                } else if (!isAssistant && !voicesForLang(trPreview, true).isEmpty()) {
                    setting("Giọng đọc bản dịch: " + (dVoice.isEmpty() ? "giọng tiếng Việt mặc định" : dVoice), this::pickTrVoice);
                }
                slider("Tốc độ giọng dịch", 25, 300, Math.round(dRate * 100), v -> times(v / 100f), v -> dRate = v / 100f);
            }
        } else {
            setting("Giọng online đọc bản dịch: " + (dOnline == null ? "chưa chọn" : dOnline.label()), this::pickTrOnline);
        }
        setting("Nghe thử bản dịch", this::previewTr);
        setting("Lưu giọng dịch", () -> {
            if (dTool == 1 && dOnline == null) { say("Hãy chọn một giọng online trước."); return; }
            prefs.trVoice(dTool == 1 ? 1 : 0, dEngine, dVoice, dRate, dOnline);
            prefs.trAiQuality(dAiQuality);
            NewsService n = NewsService.get();
            if (n != null) n.reloadVoice();
            say("Đã lưu giọng đọc bản dịch.");
        });
    }

    private void pickTrVoice() {
        List<Voice> list = new ArrayList<>();
        try { for (Voice v : trPreview.getVoices()) if (v.getLocale().getLanguage().equals("vi")) list.add(v); } catch (RuntimeException ignored) { }
        Collections.sort(list, (a, b) -> a.getName().compareTo(b.getName()));
        if (list.isEmpty()) { say("Công cụ này chưa có giọng tiếng Việt."); return; }
        String[] names = new String[list.size() + 1];
        names[0] = "Mặc định";
        for (int i = 0; i < list.size(); i++) names[i + 1] = list.get(i).getName() + (list.get(i).isNetworkConnectionRequired() ? " (cần mạng)" : "");
        showDialog(new AlertDialog.Builder(this).setTitle("Giọng đọc bản dịch").setItems(names, (d, w) -> {
            dVoice = w == 0 ? "" : list.get(w - 1).getName();
            intlScreen();
            previewTr();
        }));
    }

    private void pickTrOnline() {
        String[] services = new String[Online.SERVICES.length];
        for (int i = 0; i < services.length; i++) services[i] = Online.serviceName(Online.SERVICES[i]) + " · " + Online.voices(Online.SERVICES[i]).size() + " giọng";
        showDialog(new AlertDialog.Builder(this).setTitle("Chọn trang online").setItems(services, (d, w) -> {
            List<Online.VoiceInfo> list = Online.voices(Online.SERVICES[w]);
            String[] names = new String[list.size()];
            for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
            showDialog(new AlertDialog.Builder(this).setTitle("Giọng đọc bản dịch").setItems(names, (d2, w2) -> {
                Online.VoiceInfo v = list.get(w2);
                dOnline = new Prefs.Voice(v.service, v.id, v.name, true);
                intlScreen();
                previewTr();
            }).setNegativeButton("Đóng", null));
        }).setNegativeButton("Đóng", null));
    }

    private void previewTr() {
        if (dTool == 1) {
            if (dOnline == null) { say("Hãy chọn một giọng online trước."); return; }
            previewOnline(dOnline.service, dOnline.id);
            return;
        }
        if (Online.AI_VOICE.equals(dEngine)) {
            if (!Online.isAiVoiceReady(this)) {
                Online.ensureAiVoiceDownloading(this);
                say("Đang tải xuống dữ liệu giọng nói…");
                return;
            }
            previewOnline(Online.AI_VOICE, Online.encodeAiVoice(dVoice, dAiQuality));
            return;
        }
        if (Online.ASSISTANT.equals(dEngine)) {
            previewOnline(Online.ASSISTANT, "default");
            return;
        }
        if (trPreview == null) return;
        trPreview.setSpeechRate(dRate);
        boolean set = false;
        try { if (!dVoice.isEmpty()) for (Voice v : trPreview.getVoices()) if (v.getName().equals(dVoice)) { trPreview.setVoice(v); set = true; } } catch (RuntimeException ignored) { }
        if (!set) trPreview.setLanguage(new Locale("vi", "VN"));
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.volTranslated() / 100f);
        trPreview.speak("Đây là giọng đọc bản dịch của báo quốc tế.", TextToSpeech.QUEUE_FLUSH, params, "thu-dich");
    }

    private static String gapName(int minutes) { return minutes < 60 ? minutes + " phút" : minutes / 60 + " giờ"; }

    private void sleepDialog() {
        String[] items = {"15 phút", "30 phút", "60 phút", "90 phút", "120 phút", "Theo giờ cụ thể trong ngày…", "Tắt hẹn giờ"};
        int[] minutes = {15, 30, 60, 90, 120};
        showDialog(new AlertDialog.Builder(this).setTitle("Hẹn giờ tạm dừng đọc báo").setItems(items, (d, w) -> {
            NewsService n = NewsService.get();
            if (n == null && w != 6) { say("Hãy bắt đầu nghe báo rồi hẹn giờ."); return; }
            if (w < 5) { n.sleepIn(minutes[w] * 60_000L); say("Sẽ tạm dừng sau " + minutes[w] + " phút."); }
            else if (w == 5) {
                Calendar c = Calendar.getInstance();
                new TimePickerDialog(this, (v, h, m) -> {
                    Calendar at = Calendar.getInstance();
                    at.set(Calendar.HOUR_OF_DAY, h); at.set(Calendar.MINUTE, m); at.set(Calendar.SECOND, 0);
                    if (at.getTimeInMillis() <= System.currentTimeMillis()) at.add(Calendar.DAY_OF_MONTH, 1);
                    NewsService s = NewsService.get();
                    if (s == null) { say("Hãy bắt đầu nghe báo rồi hẹn giờ."); return; }
                    s.sleepIn(at.getTimeInMillis() - System.currentTimeMillis());
                    say("Sẽ tạm dừng lúc " + String.format(Locale.ROOT, "%d giờ %02d", h, m) + ".");
                }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
            } else { if (n != null) n.sleepIn(0); say("Đã tắt hẹn giờ."); }
        }).setNegativeButton("Đóng", null));
    }

    private void helpScreen() {
        settingsPage("Hướng dẫn");
        String[][] parts = {
            {"1. Màn hình chính", "Thanh dưới có Trang chủ, Điểm tin nhanh, Tiện ích và Cài đặt. Chọn tiện ích ở đầu trang để xem văn bản gần đây hoặc bóng đá hôm nay. Nhập từ khóa hoặc bấm Nói để tìm. "
                + "Trang chủ có Tìm kiếm, Nguồn báo và Chủ đề. "
                + "Bấm Tìm kiếm sẽ hiện ô nhập từ cần tìm và nút Tìm bằng giọng nói (nói từ cần tìm, ứng dụng tự lọc); nút Xóa tìm kiếm để hiện lại mọi tin. "
                + "Nguồn báo có Tất cả nguồn và bốn nhóm: trong nước (có cả Báo Mới baomoi.com), quốc tế (bấm vào là danh sách quốc gia, khu vực kèm số báo; "
                + "chọn một nước rồi chọn báo của nước đó, mục đầu Chọn quốc gia khác để quay lại), địa phương và Thể thao (mục đầu là tin thể thao của tất cả nguồn, sau đó là các báo thể thao "
                + "trong nước và quốc tế: Thể thao & Văn hóa, Thể Thao 247, BBC Sport, Sky Sports, Marca…). "
                + "Khi chọn Tất cả nguồn, Chủ đề là các chủ đề chung: Tin mới, Tin Việt Nam, Tin quốc tế, Thể thao, Kinh tế, Sức khỏe, Công nghệ, "
                + "Văn hóa và giải trí, Giáo dục, Pháp luật, Bình luận trong nước, Bình luận quốc tế. Tin mới nhất ở trên; tin hôm nay ghi giờ, tin cũ ghi cả ngày."},
            {"2. Đọc một bài báo", "Bấm vào tin để mở và nghe. Nội dung chia thành từng đoạn, vuốt qua từng đoạn để TalkBack đọc. "
                + "Ở đầu màn hình, chọn Tùy chọn khác để tóm tắt, chia sẻ, xuất, lưu đọc sau hoặc tìm bài cùng chủ đề. Thanh cuối: Bài trước, Tua lại, Phát hoặc Dừng, Tua đi, Bài sau. Nếu chỉ có một bài thì ẩn Bài trước và Bài sau. Mỗi lần tua một đoạn. Dừng giữ chỗ đọc. "
                + "Nhấn giữ Phát hoặc Dừng để đổi tốc độ. Mỗi lần đổi tăng một nấc (0,75x, 1x, 1,25x, 1,5x, 1,75x, 2x), ở 2x bấm tiếp thì quay về 0,75x. "
                + "Bật Đọc liên tục trong Cài đặt chung để hết bài tự đọc bài sau."},
            {"3. Vừa nghe vừa làm việc khác", "Bấm nút Trang chủ của điện thoại hoặc khóa màn hình: báo vẫn đọc tiếp. "
                + "Điều khiển trên thanh thông báo: bài trước, lùi, tạm dừng, tới, bài sau, đóng. "
                + "Chạm vào tiêu đề bài báo hay bản tin trên thanh thông báo để quay lại đúng màn hình đang nghe trong ứng dụng. "
                + "Tai nghe: bấm nút một lần để phát hoặc tạm dừng, hai lần để nghe tin sau, ba lần để nghe tin trước, giữ lâu để đọc lại từ đầu tin; rút tai nghe thì tự tạm dừng."},
            {"4. Điểm tin nhanh", "Tự tổng hợp bản tin mặc định tắt. Bật trong Cài đặt, Bản tin tự động để nhận bản tin lúc 6:30, 11:30, 18:00 và 22:30, mỗi bản 12 đến 20 tin; mỗi tin đọc tiêu đề rồi một đến hai đoạn đầu, "
                + "các tin không lặp lại. Sau lời giới thiệu có dự báo thời tiết nơi bạn ở. Tối Chủ nhật lúc 20 giờ có bản tin Tuần qua có gì. "
                + "Mỗi bản tin là một thẻ, chạm để mở và nghe ngay. Mục Sắp lên sóng hiện hai bản tin kế tiếp, chạm để chọn giọng online cho bản đó rồi Lưu. "
                + "Mục Bản tin đã có xếp từ mới tới cũ; bản tin được giữ 2 ngày rồi tự xóa. "
                + "Chọn Tùy chọn khác, Tạo bản tin mới: bản tin theo sở thích, hoặc bản tin tùy chọn (tên, báo, chủ đề, giờ tổng hợp, nhạc mở đầu và tiếng chuyển tin). "
                + "Trong bản tin, chọn Tùy chọn khác để chia sẻ, tải MP3 hoặc quản lý bản tin."},
            {"5. Lối tắt Bản tin chưa nghe", "Nhấn giữ biểu tượng Đọc Báo ở màn hình chính của điện thoại, chọn Bản tin chưa nghe (có kèm số bản tin). "
                + "Ứng dụng mở danh sách các bản tin bạn chưa nghe và phát ngay bản mới nhất. Bản tin được tính là đã nghe khi bạn bấm phát. "
                + "Có thể kéo lối tắt này ra màn hình chính để mở nhanh hơn. Lối tắt xuất hiện sau khi mở ứng dụng lần đầu."},
            {"6. Tin nóng và chạy nền", "Khi một sự việc được từ ba báo lớn cùng đưa tin, Đọc Báo gửi thông báo có âm thanh; chạm để nghe. "
                + "Khi bật tính năng tương ứng, Đọc Báo dự kiến kiểm tra tin nóng mỗi 30 phút và bắt đầu tổng hợp bản tin trước giờ hẹn 5 phút. "
                + "Bản tin có thể trễ khi Android hạn chế chạy nền hoặc khi mất mạng. "
                + "Trong Bản tin tự động, mở Nhật ký chạy nền để xem lịch và các lần chạy. "
                + "Nếu bấm Buộc dừng trong cài đặt của máy, Android xóa báo thức cho tới khi bạn mở lại Đọc Báo một lần."},
            {"7. Cài đặt", "Chọn tab Cài đặt ở thanh điều hướng dưới cùng. Trong đó có: "
                + "Giọng đọc (chọn nguồn Ngoại tuyến hoặc Trực tuyến, chỉ hiện bộ đọc và tùy chọn tương ứng); "
                + "Bản tin tự động (khung giờ, số tin, nguồn giọng, thời tiết từ Meridian Launcher, bản tin tuần, âm thanh, nhật ký chạy nền); "
                + "Báo quốc tế và dịch thuật; Cài đặt chung; cùng Tủ bài đọc sau, Đọc từ liên kết, Bảng nhớ tạm / Ảnh OCR và Hướng dẫn."},
            {"8. Cài đặt chung", "Tự động đọc khi mở bài; Đọc liên tục; Hiệu ứng chuyển bài; "
                + "Âm lượng hiệu ứng âm thanh (0 đến 100 phần trăm, mỗi nấc 10, áp dụng cho nhạc mở đầu, tiếng chuyển tin, nhạc kết thúc và hiệu ứng chuyển bài, cả trong tệp MP3; 0 là tắt); "
                + "Cỡ chữ; Thông báo tin nóng (số tin mỗi ngày, khoảng cách, không báo ban đêm); "
                + "Hẹn giờ tắt (tạm dừng sau 15, 30, 60, 90, 120 phút hoặc tới một giờ cụ thể, cần đang nghe báo); Kiểm tra tin nóng ngay."},
            {"9. Báo quốc tế và dịch", "Nguồn báo, nhóm Báo quốc tế xếp báo theo quốc gia và khu vực, có cả 10 trang thể thao – bóng đá lớn nhất: 11 nước Đông Nam Á (Việt Nam, Lào, Campuchia, Thái Lan, Myanmar, Malaysia, Singapore, Indonesia, Philippines, Brunei, Timor-Leste), Nhật Bản, Hồng Kông, Đài Loan, Trung Quốc, Canada, Mỹ, Mexico, Brazil, Cuba, Israel, Qatar, Ả Rập Xê Út, UAE, Yemen, Iran, Hà Lan, Ý, Bỉ, Nga, Pháp, Tây Ban Nha, Anh, Nam Phi, Ethiopia, New Zealand. Chọn báo rồi mở Chủ đề để lấy đúng chuyên mục của báo đó (Thời sự, Kinh tế, Thế giới, Thể thao, Công nghệ…). Bài mở ra là toàn văn, đọc và tải về như báo trong nước. "
                + "Báo quốc tế và dịch thuật dùng công cụ dịch của Meridian. Bạn có thể bật dịch tiêu đề, dịch nội dung; chọn chế độ đọc chỉ bản gốc, song ngữ "
                + "(giọng gốc đọc trước, sau 2 đến 10 giây giọng dịch đọc chồng lên) hoặc chỉ bản dịch; chỉnh âm lượng hai giọng; chọn giọng đọc bản dịch. "
                + "Chế độ đọc này áp dụng cho mọi nơi có tin báo nước ngoài: khi nghe một bài, bản tin Điểm tin nhanh, bản tin theo sở thích, "
                + "bản tin bạn tự tạo, và cả tệp MP3 tải về. "
                + "Việc dịch sử dụng trực tiếp công cụ dịch bạn đã chọn trong phần Dịch thuật của Trình đọc màn hình Meridian."},
            {"10. Thao tác nhanh với TalkBack", "Đặt chế độ đọc của TalkBack là Thao tác, vuốt một ngón lên hoặc xuống để chọn, chạm hai lần để làm. "
                + "Ở tab Cài đặt: mở thẳng từng mục. Ở các mục trong Cài đặt: bật tắt, tăng giảm cài đặt bên trong mà không cần mở; "
                + "riêng Cài đặt chung có thêm tăng giảm âm lượng hiệu ứng và hẹn giờ tắt. "
                + "Ở nút Nguồn báo và Chủ đề: chọn thẳng nguồn, chủ đề. Ở Trang chủ và Tủ bài đọc sau, chọn Tóm tắt để xem ý chính mà không mở bài. Chọn Nghe ngay trong danh sách để nghe tại chỗ, hoặc Nghe liên tục từ bài này nếu đã bật Đọc liên tục. "
                + "Trong bài báo hoặc bản tin: chỉ hiện các thao tác phù hợp với ngữ cảnh (tóm tắt AI, lưu đọc sau, xuất hoặc sao chép, phát/tạm dừng, tua, tốc độ)."},
            {"11. Nút Trở về và đóng ứng dụng", "Nút Trở về lùi một bậc; đang nghe một bài hay bản tin mà bấm Trở về thì dừng đọc và thanh điều khiển trên thông báo tự tắt. "
                + "Ở màn hình chính, bấm Trở về hai lần để đóng hẳn ứng dụng. Đóng ứng dụng không làm mất tin nóng và bản tin tự động."},
        };
        for (String[] p : parts) {
            setting(p[0], () -> showDialog(new AlertDialog.Builder(this)
                    .setTitle(p[0]).setMessage(p[1]).setPositiveButton("Đóng", null)));
        }
    }

    // ------------------------------------------------------------------ tiện ích giao diện

    interface Change { void on(boolean value); }
    interface IntChange { void on(int value); }
    interface Input { void on(String value); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private TextView text(ViewGroup parent, String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(6), 0, dp(6));
        parent.addView(t);
        return t;
    }

    private void heading(String value) {
        TextView t = text(content, value, 14, ACCENT);
        app.styleSectionTitle(t);
    }

    private Button button(ViewGroup parent, String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        app.styleCardButton(b);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        parent.addView(b, lp);
        return b;
    }

    private Button small(LinearLayout parent, String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        app.styleToolbarButton(b);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(dp(3), dp(2), dp(3), dp(2));
        parent.addView(b, lp);
        return b;
    }

    private void seek(ViewGroup parent, int min, int max, int value, IntChange change, String description) {
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(Math.max(0, Math.min(max - min, value - min)));
        s.setContentDescription(description);
        s.setMinimumHeight(dp(48));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) { change.on(p + min); }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        parent.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
    }

    private void ask(String label, String initial, Input input) {
        EditText e = new EditText(this);
        e.setText(initial);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setContentDescription(label);
        showDialog(new AlertDialog.Builder(this).setTitle(label).setView(e).setPositiveButton("Xong", (d, w) -> input.on(e.getText().toString()))
                .setNegativeButton("Hủy", null));
    }

    private AlertDialog showDialog(AlertDialog.Builder builder) {
        AlertDialog d = builder.create();
        d.show();
        app.styleDialog(d);
        return d;
    }

    private AlertDialog showDialog(AlertDialog d) {
        d.show();
        app.styleDialog(d);
        return d;
    }

    private void say(String message) {
        if (!PluginHostBridge.speak(this, message, true)) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    private static String fmt(float v) { return String.format(Locale.ROOT, "%.2f", v).replace('.', ',') + " lần"; }


    // ------------------------------------------------------------------ tính năng mở rộng 3.2

    private void closeSummary() {
        AlertDialog pending = summaryDialog;
        summaryDialog = null;
        if (pending != null) pending.dismiss();
    }

    private final class SummaryRequest {
        final Feed.Story story;
        final View source;
        final Runnable owner = current;
        final int version = navigationVersion;

        SummaryRequest(Feed.Story story, View source) {
            this.story = story;
            this.source = source;
        }

        boolean active() {
            return showing(version) && current == owner && (owner != articleR || articleList != null
                    && articleIndex >= 0 && articleIndex < articleList.size() && articleList.get(articleIndex) == story);
        }

        boolean accepts(AlertDialog dialog) {
            return summaryDialog == dialog && dialog.isShowing() && active();
        }

        void dismissed(AlertDialog dialog) {
            if (summaryDialog != dialog) return;
            summaryDialog = null;
            root.post(() -> {
                if (summaryDialog != null || !active()) return;
                View target = source;
                if (owner == homeR) {
                    target = list;
                    int first = list.getFirstVisiblePosition();
                    for (int i = 0; i < list.getChildCount() && first + i < filtered.size(); i++) {
                        if (story.url.equals(filtered.get(first + i).url)) {
                            target = list.getChildAt(i);
                            break;
                        }
                    }
                } else if (target == null || !target.isAttachedToWindow() || !target.isShown()) {
                    target = owner == articleR ? readerOptions : titleView;
                }
                restoreFocus(target);
            });
        }
    }

    private void triggerAiSummary(Feed.Story story, View source) {
        if (!ReaderAccess.enabled(this)) return;
        if (story == null || source == null || !source.isAttachedToWindow()) return;
        SummaryRequest request = new SummaryRequest(story, source);
        if (!request.active()) return;
        closeSummary();
        AlertDialog dialog = showDialog(new AlertDialog.Builder(this).setTitle("Tóm tắt")
                .setMessage("Đang tải bài báo…")
                .setPositiveButton("Ngoại tuyến", null).setNeutralButton("Trực tuyến", null)
                .setNegativeButton("Hủy", null));
        summaryDialog = dialog;
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> dialog.cancel());
        Button offline = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button online = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        offline.setVisibility(View.GONE);
        online.setVisibility(View.GONE);
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Future<?> task = work.submit(() -> {
            Extract.Article art = Extract.cached(story.url);
            if (art == null) art = SavedArticles.loadOffline(this, story.url);
            boolean failed = false;
            if (art == null && !DocumentRequest.link(story.url).isEmpty()) {
                try { art = Extract.load(story.url); }
                catch (Exception unavailable) { failed = true; }
            }
            Extract.Article loaded = art;
            String problem = failed ? "Chưa tải được toàn văn. Hãy thử lại." : ArticleSummary.EMPTY;
            main.post(() -> {
                if (!request.accepts(dialog)) return;
                if (loaded == null || loaded.paragraphs == null || loaded.paragraphs.isEmpty()) {
                    summaryMessage(dialog, problem);
                    return;
                }
                dialog.setMessage("Ngoại tuyến dùng AI trên máy hoặc trích ý chính. Trực tuyến gửi tối đa 4.500 ký tự đầu đến dịch vụ AI đã chọn trong Meridian.");
                offline.setVisibility(View.VISIBLE);
                online.setVisibility(View.VISIBLE);
                offline.setOnClickListener(v -> summarizeArticle(loaded, false, dialog, request));
                online.setOnClickListener(v -> summarizeArticle(loaded, true, dialog, request));
            });
        });
        dialog.setOnDismissListener(d -> {
            task.cancel(true);
            request.dismissed(dialog);
        });
    }

    private void summaryMessage(AlertDialog dialog, String value) {
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Đóng");
        dialog.setMessage(value);
    }

    private void summarizeArticle(Extract.Article art, boolean online, AlertDialog dialog, SummaryRequest request) {
        if (!request.accepts(dialog)) return;
        Button local = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (local.getVisibility() != View.VISIBLE) return;
        local.setVisibility(View.GONE);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
        dialog.setMessage("Đang tóm tắt…");
        ArticleSummary.summarize(this, art.paragraphs, online, (res, error) -> main.post(() -> {
            if (!request.accepts(dialog)) return;
            if (!error.isEmpty() || res == null || res.trim().isEmpty()) {
                summaryMessage(dialog, error.isEmpty() ? ArticleSummary.EMPTY : error);
                return;
            }
            closeSummary();
            AlertDialog result = showDialog(new AlertDialog.Builder(this).setTitle("Tóm tắt")
                    .setMessage(res).setPositiveButton("Đóng", null));
            summaryDialog = result;
            result.setOnDismissListener(d -> request.dismissed(result));
            TextView summaryText = result.findViewById(android.R.id.message);
            if (summaryText != null) {
                summaryText.setTextSize(prefs.textSize());
                summaryText.setTextIsSelectable(true);
                summaryText.setMaxLines(Integer.MAX_VALUE);
                summaryText.setEllipsize(null);
                summaryText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
            }
            result.getButton(AlertDialog.BUTTON_POSITIVE).setMinHeight(dp(48));
        }));
    }

    private void toggleSaveArticle(Feed.Story s) {
        if (SavedArticles.isSaved(this, s.url)) {
            SavedArticles.remove(this, s.url);
            say("Đã bỏ lưu khỏi tủ đọc sau.");
            return;
        }
        Extract.Article art = Extract.cached(s.url);
        if (art == null || art.paragraphs.isEmpty()) {
            say("Hãy chờ bài báo tải xong rồi lưu.");
            return;
        }
        SavedArticles.save(this, s, art.paragraphs);
        say("Đã lưu bài vào tủ đọc sau ngoại tuyến.");
    }

    private final RelatedStories relatedStories = new RelatedStories();
    private AlertDialog relatedDialog;
    private Future<?> relatedTask;
    private boolean openingRelated;

    private void dismissRelated() {
        if (relatedTask != null) relatedTask.cancel(true);
        relatedTask = null;
        if (relatedDialog != null) {
            AlertDialog old = relatedDialog;
            relatedDialog = null;
            old.dismiss();
        }
    }

    private boolean currentArticle(Feed.Story s, int version) {
        return current == articleR && showing(version) && articleList != null && articleIndex >= 0
                && articleIndex < articleList.size() && articleList.get(articleIndex) == s;
    }

    private void showRelatedStories(Feed.Story story, boolean force) {
        if (!ReaderAccess.enabled(this)) return;
        int version = navigationVersion;
        if (!currentArticle(story,version)) return;
        dismissRelated();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16),dp(4),dp(16),dp(4));
        TextView status = text(box, "Đang kiểm tra bài đã tải và các nguồn tin…", 16, INK);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        android.widget.ListView matches = new android.widget.ListView(this);
        matches.setVisibility(View.GONE);
        box.addView(matches,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(RelatedStories.LABEL).setView(box)
                .setNegativeButton("Đóng",null).setNeutralButton("Tìm lại",null).create();
        relatedDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (dialog != relatedDialog) return;
            relatedDialog = null;
            if (relatedTask != null) relatedTask.cancel(true);
            relatedTask = null;
            if (currentArticle(story,version)) restoreFocus(readerOptions);
        });
        showDialog(dialog);
        Button refresh = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        refresh.setEnabled(false);
        refresh.setOnClickListener(v -> showRelatedStories(story,true));
        if (RelatedStories.key(story.url).isEmpty()) {
            status.setText("Chỉ tìm bài cùng chủ đề cho bài báo công khai, không áp dụng cho văn bản hoặc tệp.");
            refresh.setVisibility(View.GONE);
            return;
        }
        String title = story.title;
        if ("Bài báo từ liên kết".equals(title)) {
            Extract.Article loaded = Extract.cached(story.url);
            if (loaded == null || loaded.title == null || loaded.title.trim().isEmpty()) {
                status.setText("Chưa đọc được tiêu đề từ liên kết. Hãy chờ tải bài xong rồi chọn Tìm lại.");
                refresh.setEnabled(true);
                return;
            }
            title = loaded.title;
        }
        if (!RelatedStories.enough(title)) {
            status.setText("Tiêu đề chưa có đủ từ để xác định chủ đề.");
            refresh.setVisibility(View.GONE);
            return;
        }
        Feed.Story target = new Feed.Story(title,story.url,story.summary,story.time,story.source,story.english);
        List<Feed.Story> pool = new ArrayList<>(gathered.values());
        pool.addAll(articleList);
        // Respect an explicit Home section only for its own results, never for a
        // shared link, another saved story or a previous screen's stale filter.
        Catalog.Common section = !gathered.containsValue(story) ? Catalog.Common.LATEST
                : source == null ? common : RelatedStories.section(category);
        List<Feed.Story> visible = new ArrayList<>();
        android.widget.ArrayAdapter<String> labels = new android.widget.ArrayAdapter<>(
                this,android.R.layout.simple_list_item_1,new ArrayList<String>());
        matches.setAdapter(labels);
        matches.setOnItemClickListener((parent,v,which,id) -> {
            if (dialog != relatedDialog || !dialog.isShowing() || !currentArticle(story,version)
                    || which < 0 || which >= visible.size()) return;
            dismissRelated();
            openingRelated = true;
            try { openArticle(new ArrayList<>(visible),which); }
            finally { openingRelated = false; }
        });
        class Run implements Runnable {
            RelatedStories.Search search;
            void start() {
                if (search != null) status.setText("Đang kiểm tra tiếp…");
                refresh.setEnabled(false);
                relatedTask = work.submit(this);
            }
            void render(RelatedStories.Outcome result, boolean finished) {
                main.post(() -> {
                    if (dialog != relatedDialog || !dialog.isShowing() || !currentArticle(story,version)) return;
                    if (visible.size() < result.rows.size()) {
                        labels.setNotifyOnChange(false);
                        for (int i = visible.size(); i < result.rows.size(); i++) {
                            Feed.Story row = result.rows.get(i);
                            visible.add(row);
                            labels.add(row.title + ". " + row.source);
                        }
                        labels.notifyDataSetChanged();
                        if (matches.getVisibility() != View.VISIBLE) matches.setVisibility(View.VISIBLE);
                    }
                    if (!finished) return; // no repeated progress announcements
                    status.setText(result.message() + (pending > 0 ? " Trang chủ vẫn đang tải." : ""));
                    if (result.remaining > 0) {
                        refresh.setText("Tìm tiếp");
                        refresh.setOnClickListener(v -> start());
                    } else {
                        refresh.setText("Tìm lại");
                        refresh.setOnClickListener(v -> showRelatedStories(story,true));
                    }
                    refresh.setEnabled(true);
                });
            }
            @Override public void run() {
                try {
                    if (search == null) {
                        search = relatedStories.new Search(target,section,force);
                        search.local(pool);
                        if (!search.rows.isEmpty()) render(new RelatedStories.Outcome(search),false);
                        pool.clear();
                        if (Thread.interrupted()) return;
                        for (Hot.Entry e : Hot.entries(DocBaoActivity.this))
                            if (e != null && e.story != null) pool.add(e.story);
                        pool.addAll(SavedArticles.listStories(DocBaoActivity.this));
                        // Read existing files only: Daily.list(context) also runs cleanup.
                        long now = System.currentTimeMillis();
                        for (int day = 0; day < 3; day++) {
                            if (Thread.interrupted()) return;
                            for (Daily.Bulletin b : Daily.list(DocBaoActivity.this,Daily.today(now-day*86400000L)))
                                pool.addAll(b.stories);
                        }
                        search.local(pool);
                    }
                    render(search.next(feeds,RelatedStories.MAX_REQUESTS,RelatedStories.BUDGET_MS,
                            partial -> render(partial,false)),true);
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException unavailable) {
                    main.post(() -> {
                        if (dialog != relatedDialog || !dialog.isShowing() || !currentArticle(story,version)) return;
                        status.setText("Không thể kiểm tra bài cùng chủ đề. Hãy thử lại.");
                        refresh.setEnabled(true);
                    });
                }
            }
        }
        new Run().start();
    }

    private final Runnable savedR = this::savedScreen;

    private void openSavedScreen() {
        if (current == savedR) savedScreen();
        else if (SavedArticles.count(this) > 0) show(savedR);
        else say("Tủ bài đọc sau đang trống. Mở một bài báo và bấm Lưu đọc sau để nghe ngoại tuyến.");
    }

    private void savedScreen() {
        List<Feed.Story> saved = SavedArticles.listStories(this);
        if (saved.isEmpty()) {
            back();
            say("Tủ bài đọc sau đang trống. Mở một bài báo và bấm Lưu đọc sau để nghe ngoại tuyến.");
            return;
        }
        {
            screen("Tủ bài đọc sau (" + saved.size() + ")");
            for (int i = 0; i < saved.size(); i++) {
                final int idx = i;
                Feed.Story st = saved.get(i);
                Button b = button(content, st.title + "\n" + st.source, () -> openArticle(saved, idx));
                actions(b, out -> {
                    out.add(new Act("Đọc bài", () -> openArticle(saved, idx)));
                    out.add(summaryAction(st, b));
                    out.add(new Act(listenFromHere(), () -> playList(saved, idx, "Tủ bài đọc sau")));
                    out.add(new Act("Chia sẻ liên kết", () -> share(st.title, st.url)));
                    out.add(new Act("Xóa khỏi tủ đọc sau", () -> {
                        SavedArticles.remove(this, st.url);
                        say("Đã xóa khỏi tủ đọc sau.");
                        openSavedScreen();
                    }));
                });
            }
        }
    }

    private void openSharedUrl(String url) {
        url = DocumentRequest.link(url);
        if (url.isEmpty()) { say("Hãy nhập liên kết HTTP hoặc HTTPS công khai hợp lệ."); return; }
        String host = Net.host(url);
        boolean en = host != null && !(host.endsWith(".vn") || host.contains("vnexpress") || host.contains("tuoitre")
                || host.contains("dantri") || host.contains("thanhnien") || host.contains("vietnamnet"));
        Feed.Story st = new Feed.Story("Bài báo từ liên kết", url, "", System.currentTimeMillis(),
                host == null || host.isEmpty() ? "Liên kết" : host, en);
        List<Feed.Story> list = new ArrayList<>();
        list.add(st);
        openArticle(list, 0);
    }

    private void promptOpenUrl() {
        EditText input = new EditText(this);
        input.setHint("https://...");
        input.setContentDescription("Liên kết bài báo");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        showDialog(new AlertDialog.Builder(this).setTitle("Đọc từ liên kết bài báo").setView(input)
                .setPositiveButton("Đọc ngay", (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.contains("://")) url = "https://" + url;
                    openSharedUrl(url);
                }).setNegativeButton("Hủy", null));
    }

    private void openCustomText(String rawTitle, String rawText) {
        openCustomText(rawTitle, rawText, true);
    }

    private void openCustomText(String rawTitle, String rawText, boolean auto) {
        String title = DocumentRequest.title(rawTitle);
        if (rawText != null && rawText.length() > DocumentRequest.LIMIT) { say(DocumentRequest.TOO_LONG); return; }
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) { say("Nội dung trống."); return; }
        List<String> paras = new ArrayList<>();
        for (String line : text.split("\n+")) {
            String t = line.trim();
            if (!t.isEmpty()) {
                if (paras.size() >= 400) {
                    paras.clear();
                    paras.add(text);
                    break;
                }
                paras.add(t);
            }
        }
        if (paras.isEmpty()) paras.add(text);
        String url = "docbao://custom/" + java.util.UUID.randomUUID();
        Extract.registerCustom(url, title, paras);
        Feed.Story st = new Feed.Story(title, url, "", System.currentTimeMillis(), "Văn bản Meridian", false);
        List<Feed.Story> list = new ArrayList<>();
        list.add(st);
        openArticle(list, 0, auto);
    }

    private void promptClipboardOrOcr() {
        showDialog(new AlertDialog.Builder(this).setTitle("Đọc văn bản ngoài")
                .setItems(new String[]{"Chọn từ Bảng nhớ tạm", "Quét chữ từ ảnh (OCR)"}, (d, w) -> {
                    if (w == 0) pickClipboardHistory();
                    else pickOcrImage();
                }).setNegativeButton("Đóng", null));
    }

    private void pickClipboardHistory() {
        List<String> items = new ArrayList<>();
        try {
            List<String> hist = PluginHostBridge.getClipboardHistory(this);
            if (hist != null) for (String h : hist) if (h != null && !h.trim().isEmpty() && !items.contains(h.trim())) items.add(h.trim());
        } catch (Throwable ignored) { }
        if (items.isEmpty()) {
            try {
                String cur = PluginHostBridge.getClipboardText(this);
                if (cur != null && !cur.trim().isEmpty()) items.add(cur.trim());
            } catch (Throwable ignored) { }
        }
        if (items.isEmpty()) { say("Bảng nhớ tạm đang trống."); return; }
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            String t = items.get(i).replaceAll("\\s+", " ");
            labels[i] = t.length() > 90 ? t.substring(0, 90) + "…" : t;
        }
        showDialog(new AlertDialog.Builder(this).setTitle("Chọn đoạn văn bản để đọc").setItems(labels, (d, i) ->
                openCustomText("Bảng nhớ tạm", items.get(i))).setNegativeButton("Đóng", null));
    }

    private void pickOcrImage() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try { startActivityForResult(i, REQ_OCR_IMAGE); }
        catch (Exception e) { say("Không mở được trình chọn ảnh."); }
    }

    private void runOcrFromUri(Uri uri) {
        say("Đang nhận dạng chữ trong ảnh…");
        work.submit(() -> {
            File tmp = new File(getCacheDir(), "ocr_" + System.currentTimeMillis() + ".jpg");
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                if (in == null) throw new java.io.IOException("Không đọc được ảnh.");
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (Exception e) {
                main.post(() -> say("Không đọc được tệp ảnh."));
                return;
            }
            String text = "";
            try { text = PluginHostBridge.recognizeImageText(this, tmp); } catch (Throwable ignored) { }
            tmp.delete();
            String finalText = text == null ? "" : text.trim();
            main.post(() -> {
                if (finalText.isEmpty()) say("Không nhận dạng được chữ trong ảnh này.");
                else openCustomText("Văn bản từ ảnh OCR", finalText);
            });
        });
    }
}
