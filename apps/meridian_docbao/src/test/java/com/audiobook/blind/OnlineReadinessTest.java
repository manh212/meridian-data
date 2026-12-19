package com.audiobook.blind;

import android.app.Activity;
import android.app.Service;
import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, instrumentedPackages={"com.audiobook.blind"},
        shadows={OnlineReadinessTest.Speech.class, OnlineReadinessTest.Player.class, OnlineReadinessTest.News.class})
public class OnlineReadinessTest {
    static final List<String> requests = new CopyOnWriteArrayList<>();
    static final List<Player> started = new CopyOnWriteArrayList<>();
    static CountDownLatch first, next, body;
    static volatile boolean mainThread;
    static volatile boolean fetching;
    static volatile Online.Call preparing;
    private NewsService service;
    private Prefs prefs;

    private static void gate(CountDownLatch latch) throws IOException {
        try { if (!latch.await(5, TimeUnit.SECONDS)) throw new IOException("Timeout"); }
        catch (InterruptedException e) { throw new IOException(e); }
    }

    @Implements(className="com.audiobook.blind.Net", isInAndroidSdk=false)
    public static class News {
        @Implementation protected static Net.Page article(String url) throws IOException {
            fetching = true;
            gate(body);
            return new Net.Page(url, "<article><p>" + "Tin thử nghiệm được tải từ dữ liệu giả lập để kiểm tra thứ tự. ".repeat(5) + "</p></article>");
        }
    }

    @Implements(className="com.audiobook.blind.Online", isInAndroidSdk=false)
    public static class Speech {
        @Implementation protected static File speak(File dir, String provider, String voice,
                                                    String text, Online.Call call) throws IOException {
            call.check();
            if (Looper.myLooper() == Looper.getMainLooper()) mainThread = true;
            boolean initial = text.startsWith("Mở");
            if (!initial) preparing = call;
            requests.add(provider + "|" + voice + "|" + text);
            gate(initial ? first : next);
            call.check();
            if ("Mở lỗi".equals(text)) throw new IOException("Synthetic failure");
            call.cacheHit = true;
            return new File(dir, text);
        }
    }

    @Implements(MediaPlayer.class)
    @org.robolectric.annotation.internal.DoNotInstrument
    public static class Player {
        @Implementation protected void __constructor__() {}
        @Implementation protected void setAudioAttributes(android.media.AudioAttributes attrs) {}
        @Implementation protected void setOnErrorListener(MediaPlayer.OnErrorListener listener) {}
        @Implementation protected void setPlaybackParams(android.media.PlaybackParams params) {}
        @Implementation protected void stop() {}
        @Implementation protected void release() {}
        String text;
        MediaPlayer.OnCompletionListener listener;
        @Implementation protected void setDataSource(String path) { text = new File(path).getName(); }
        @Implementation protected void setOnCompletionListener(MediaPlayer.OnCompletionListener l) { listener = l; }
        @Implementation protected int getDuration() { return 1000; }
        @Implementation protected void prepare() { if (Looper.myLooper() == Looper.getMainLooper()) mainThread = true; }
        @Implementation protected void start() {
            if (Looper.myLooper() == Looper.getMainLooper()) mainThread = true;
            started.add(this);
        }
        void finish() { listener.onCompletion(null); }
    }

    @Before public void setup() {
        first = new CountDownLatch(1);
        next = new CountDownLatch(1);
        body = new CountDownLatch(1);
        requests.clear(); started.clear();
        preparing = null;
        mainThread = fetching = false;
        Service host = Robolectric.buildService(UtilityAutoReadTest.LocalHost.class).create().get();
        host.getSharedPreferences("docbao",0).edit().clear().commit();
        prefs = new Prefs(host);
        prefs.system(Online.ASSISTANT,"","",1,1,true);
        prefs.playSpeed(1.25f);
        service = new NewsService();
        service.attachHost(host, null);
        service.onCreate();
    }

    @After public void close() {
        service.stopPlaying();
        first.countDown(); next.countDown(); body.countDown();
        service.onDestroy();
        assertFalse(mainThread);
    }

    private void await(BooleanSupplier ready) throws Exception {
        for (int i=0; i<1000 && !ready.getAsBoolean(); i++) Thread.sleep(3);
        assertTrue(requests.size()+" requests; "+started.size()+" starts", ready.getAsBoolean());
    }

    private NewsService.Program utility(String... lines) {
        NewsService.Program owner = new NewsService.Program("Thử nghiệm", Collections.emptyList(), false, 0);
        owner.utilityLookahead = true;
        owner.utilitySegments = new ArrayList<>();
        for (String line : lines) owner.utilitySegments.add(new NewsService.Seg(line, false));
        service.play(owner);
        return owner;
    }

    private void releaseWaitingWorker() throws Exception {
        Thread worker = getField(service,"worker");
        await(() -> !requests.isEmpty() && worker.getState() == Thread.State.WAITING);
        first.countDown();
        await(() -> started.size() == 1);
        assertTrue(started.get(0).text.startsWith("Mở"));
    }

    @Test public void localUtilityRequestsEachFollowingPieceAfterCompletion() throws Exception {
        utility("Mở đầu", "Dòng hai", "Dòng ba");
        releaseWaitingWorker();
        assertEquals("meridian_assistant|default|Mở đầu", requests.get(0));
        assertEquals(1, requests.size());
        assertEquals(1, started.size());
        started.get(0).finish();
        await(() -> requests.size() == 2);
        next.countDown();
        await(() -> started.size() == 2);
        assertEquals("Dòng hai", started.get(1).text);
        started.get(1).finish();
        await(() -> started.size() == 3);
        assertEquals("Dòng ba", started.get(2).text);
        started.get(2).finish();
        await(() -> !service.playing());
        assertEquals(Arrays.asList("meridian_assistant|default|Mở đầu", "meridian_assistant|default|Dòng hai", "meridian_assistant|default|Dòng ba"), requests);
    }

    @Test public void articleWaitsForBodyAndPrefetchesNoOtherStory() throws Exception {
        Feed.Story one = new Feed.Story("Mở bài", "https://example.org/timing", "", 0, "Mẫu", false);
        Feed.Story two = new Feed.Story("Bài kế", "https://example.org/other", "", 0, "Mẫu", false);
        service.play(new NewsService.Program("Tin", Arrays.asList(one,two), false, 0));
        await(() -> fetching);
        assertTrue(requests.isEmpty());
        body.countDown();
        await(() -> !requests.isEmpty());
        first.countDown();
        await(() -> preparing != null);
        assertTrue(requests.get(0).endsWith("|Mở bài."));
        assertTrue(requests.size() >= 2);
        assertTrue(requests.stream().noneMatch(x -> x.contains("Bài kế")));
        service.stopPlaying();
        assertTrue(preparing.cancelled);
    }

    @Test public void backDuringFirstRequestCannotStartOrAdvance() throws Exception {
        NewsService.Program owner = utility("Mở đầu", "Không đọc");
        await(() -> requests.size() == 1);
        NewsService.releaseUtility(owner);
        first.countDown(); next.countDown();
        await(() -> ((List<?>)getField(service,"calls")).isEmpty());
        assertTrue(started.isEmpty());
        assertEquals(1, requests.size());
    }

    @Test public void scopeIsOnlySelectedLawAndMatchNotBoardOrOtherResults() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        DocBaoScreen law = new vn.docphapluat.LawActivity();
        law.attach(host, null, new Intent());
        DocBaoScreen ball = new FootballScoresActivity();
        ball.attach(host, null, new Intent());
        prefs.autoRead(false);
        UtilityPlayback playback = new UtilityPlayback(law, () -> {});
        playback.attach();
        playback.open("Văn bản", Arrays.asList("Mở đầu", "Nội dung"));
        NewsService.Program selected = getField(playback, "program");
        assertTrue(selected.utilityLookahead);
        assertFalse(NewsService.pendingUtility(selected));
        playback.detach();
        playback = new UtilityPlayback(ball, () -> {});
        playback.attach();
        playback.load("Danh sách", Arrays.asList("Trận A", "Trận B"));
        NewsService.Program board = getField(playback,"program");
        assertFalse(board.utilityLookahead);
        playback.beginMatch("Trận A", "Tỷ số", false);
        NewsService.Program notSelected = getField(playback,"program");
        assertFalse(notSelected.utilityLookahead);
        playback.beginMatch("Trận B", "Tỷ số", true);
        NewsService.Program match = getField(playback,"program");
        assertTrue(match.utilityLookahead);
        assertFalse(NewsService.pendingUtility(match));
        assertTrue(requests.isEmpty());
        playback.detach();
    }

    @Test public void firstRequestFailureDoesNotSendNextOrChangeProvider() throws Exception {
        NewsService.Program p = utility("Mở lỗi", "Không gửi");
        first.countDown();
        await(() -> p.utilityError != null);
        assertEquals(Collections.singletonList("meridian_assistant|default|Mở lỗi"), requests);
        assertTrue(started.isEmpty());
        assertEquals(Online.ASSISTANT, prefs.engine());
        assertEquals(1.25f, prefs.playSpeed(), 0.001f);
    }

    @Test public void longRowFinishesItsPiecesBeforeNextRow() throws Exception {
        String intro = "Mở " + "x".repeat(393) + ".";
        utility(intro + " Phần tiếp theo.", "Hàng sau");
        releaseWaitingWorker();
        assertEquals(1, requests.size());
        started.get(0).finish();
        await(() -> requests.size() == 2);
        assertEquals("meridian_assistant|default|Phần tiếp theo.", requests.get(1));
        assertEquals(1, started.size());
        next.countDown();
        await(() -> started.size() == 2);
        assertEquals(2,requests.size());
        assertEquals("Phần tiếp theo.", started.get(1).text);
        started.get(1).finish();
        await(() -> started.size() == 3);
        assertEquals("Hàng sau", started.get(2).text);
        started.get(2).finish();
        await(() -> !service.playing());
    }

    @Test public void stopDuringFollowingRequestDoesNotAdvance() throws Exception {
        NewsService.Program owner = utility("Mở đầu", "Hai", "Không đọc");
        releaseWaitingWorker();
        started.get(0).finish();
        await(() -> preparing != null);
        NewsService.releaseUtility(owner);
        assertTrue(preparing.cancelled);
        next.countDown();
        await(() -> ((List<?>)getField(service,"calls")).isEmpty());
        assertEquals(1,started.size());
        assertEquals(2,requests.size());
    }
}
