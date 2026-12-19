package com.audiobook.blind;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, instrumentedPackages={"com.audiobook.blind","vn.docphapluat"},
        shadows={UtilityAutoReadTest.LawFeed.class, UtilityAutoReadTest.BallFeed.class,
                UtilityAutoReadTest.FakeSpeech.class})
public class UtilityAutoReadTest {
    static final List<String> spoken = new CopyOnWriteArrayList<>();
    static CountDownLatch gate;
    static volatile boolean noBody;
    static void awaitGate() throws IOException {
        try { if (!gate.await(4, TimeUnit.SECONDS)) throw new IOException("timeout"); }
        catch (InterruptedException stop) { throw new IOException(stop); }
    }

    @Implements(className="vn.docphapluat.LawRepository",isInAndroidSdk=false)
    public static class LawFeed {
        @Implementation protected static String http(String url) throws IOException {
            if (url.contains("Detail")) {
                awaitGate();
                return noBody ? "{}" : "{\"ContentVN\":\"<p>Nội dung thử.</p><p>Điều 1. Mẫu.</p>\"}";
            }
            return "{\"TotalItems\":2,\"Documents\":[{\"News_Subject\":\"Luật mẫu\",\"News_Code\":\"VB 123\",\"LawID\":12345},{\"News_Subject\":\"Luật mới\",\"News_Code\":\"VB 456\",\"LawID\":45678}]}";
        }
    }

    @Implements(className="com.audiobook.blind.DigitalFootballData",isInAndroidSdk=false)
    public static class BallFeed {
        @Implementation protected static Document fetch(String url) throws IOException {
            if (url.contains("/trandau/")) {
                awaitGate();
                String id = url.contains("12345678") ? "12345678" : "55555555";
                return Jsoup.parse("<link rel=canonical href='https://m.flashscore.vn/trandau/"+id+"/'><div id=main><h3>Mẫu</h3><div id=detail-tab-content><h4>Hiệp một</h4></div></div>");
            }
            return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data><h4>Giải thử</h4><span>54'</span>Đội X - Đội Y <a href='/trandau/12345678/' class=live>1:0</a><br><span>60'</span>Đội A - Đội B <a href='/trandau/55555555/' class=live>2:1</a><br></div>");
        }
    }

    @Implements(className="com.audiobook.blind.Online",isInAndroidSdk=false)
    public static class FakeSpeech {
        @Implementation protected static File speak(File dir, String service, String id, String text, Online.Call call) throws IOException {
            spoken.add(service + "|" + id + "|" + text);
            throw new IOException("fake unavailable");
        }
    }
    public static class LocalHost extends Service {
        @Override public IBinder onBind(Intent i) { return null; }
    }

    Activity host;
    DocBaoRouterActivity router;
    DocBaoServiceHost service;
    Prefs prefs;

    @Before public void setup() {
        host = Robolectric.buildActivity(Activity.class).setup().get();
        host.getSharedPreferences("docbao",0).edit().clear().commit();
        prefs = new Prefs(host);
        gate = new CountDownLatch(0);
        noBody = false;
        spoken.clear();
        router = new DocBaoRouterActivity();
    }
    @After public void close() {
        gate.countDown();
        router.onPause();
        router.onDestroy();
        if (service != null) service.onDestroy();
    }
    private void open(Class<?> screen) {
        host.setIntent(DocBaoHost.activityIntent(host, screen));
        router.onCreate(host,null);
        router.onStart();
        router.onResume();
    }
    private View find(View v, String key) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        if (v.getContentDescription() != null && v.getContentDescription().toString().contains(key)) return v;
        if (v instanceof TextView && ((TextView) v).getText().toString().contains(key)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i=0; i<group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), key);
                if (child != null) return child;
            }
        }
        return null;
    }
    private View find(String key) { return find(host.findViewById(android.R.id.content),key); }
    private void click(View v) {
        assertNotNull(v);
        assertTrue(v.createAccessibilityNodeInfo().isClickable());
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        idle();
    }
    private void idle() { shadowOf(Looper.getMainLooper()).idle(); }
    private void await(BooleanSupplier condition) throws Exception {
        for (int i=0; i<240; i++) {
            idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Expected UI or playback transition");
    }
    private void law() throws Exception {
        open(vn.docphapluat.LawActivity.class);
        if (find("Tìm bằng văn bản") != null) {
            await(() -> find("VB 123") != null);
            return;
        }
        click(find("Tìm kiếm"));
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        View label=find(d.getWindow().getDecorView(),"Tên, số hiệu");
        EditText input=d.findViewById(label.getLabelFor());
        input.setText("Luật mẫu");
        click(d.getButton(AlertDialog.BUTTON_POSITIVE));
        await(() -> find("VB 123") != null);
    }
    private NewsService.Program pending() { return getStaticField(NewsService.class,"pending"); }
    private NewsService start() {
        Intent request = shadowOf(host).getNextStartedService();
        assertNotNull(request);
        assertEquals(NewsService.PLAY,request.getAction());
        assertEquals(DocBaoHost.SVC_NEWS,request.getStringExtra(DocBaoHost.EXTRA_SERVICE));
        if (service == null) {
            service = new DocBaoServiceHost();
            service.onCreate(Robolectric.buildService(LocalHost.class).create().get());
        }
        service.onStartCommand(request,0,1);
        return NewsService.get();
    }
    private void online() {
        prefs.online(true);
        prefs.voices(Collections.singletonList(new Prefs.Voice(Online.ZERO,"maichi","Mai Chi",true)));
        prefs.onlineSpeed(1.5f);
        prefs.playSpeed(1.25f);
    }

    @Test public void defaultLawStartsExactlyOnceWithSavedLocalVoiceAfterInit() throws Exception {
        assertTrue(prefs.autoRead());
        prefs.system("test.engine","vi-local","",1.2f,0.9f,false);
        prefs.playSpeed(1.25f);
        law();
        assertTrue(find("VB 123").requestFocus());
        idle();
        assertNull(pending());
        click(find("VB 123"));
        await(() -> pending() != null);
        NewsService.Program p = pending();
        assertEquals("Luật mẫu",p.utilitySegments.get(0).text);
        NewsService player = start();
        assertSame(p,player.program());
        assertNull(shadowOf(host).getNextStartedService());
        assertEquals("test.engine",getField(player,"ttsEngine"));
        TextToSpeech tts = getField(player,"tts");
        Voice voice = new Voice("vi-local",new Locale("vi","VN"),300,300,false,Collections.emptySet());
        shadowOf(tts).addVoice(voice);
        shadowOf(tts).getOnInitListener().onInit(TextToSpeech.SUCCESS);
        await(() -> shadowOf(tts).getLastSpokenText() != null);
        assertEquals(voice,tts.getVoice());
        assertTrue(spoken.isEmpty());
        router.onBackPressed();
        assertNull(player.program());
    }

    @Test public void savedOffBothScreensWaitForPlayAndPreviousResultCannotRestart() throws Exception {
        prefs.autoRead(false);
        online();
        open(FootballScoresActivity.class);
        await(() -> find("Đội X") != null);
        assertNull(pending());
        click(find("Đội X"));
        await(() -> find("Diễn biến") != null);
        assertNull(pending());
        click(find("Phát"));
        assertNotNull(pending());
        assertTrue(pending().utilitySegments.get(0).text.contains("Đội X"));
        click(find("Quay lại"));
        assertNull(pending());
        assertTrue(spoken.isEmpty());
    }

    @Test public void lawOffIsManualAndSwitchingDocumentsStopsPrevious() throws Exception {
        prefs.autoRead(false);
        online();
        law();
        click(find("VB 123"));
        await(() -> find("Mục lục") != null);
        assertNull(pending());
        assertNull(shadowOf(host).getNextStartedService());
        click(find("Phát"));
        assertNotNull(pending());
        click(find("Văn bản sau"));
        await(() -> find("VB 456") != null);
        assertNull(pending());
        click(find("Phát"));
        assertEquals("Luật mới",pending().title);
        assertTrue(spoken.isEmpty());
    }

    @Test public void matchPlaysBeforeRemoteDetailsAndUsesChosenProviderOnce() throws Exception {
        prefs.system(Online.ASSISTANT,"","",1,1,true);
        gate = new CountDownLatch(1);
        open(FootballScoresActivity.class);
        await(() -> find("Đội X") != null);
        find("Đội X").requestFocus();
        assertNull(pending());
        click(find("Đội X"));
        NewsService.Program p = pending();
        assertNotNull(p);
        assertTrue(p.utilityLoading);
        assertEquals(1,p.utilitySegments.size());
        NewsService player = start();
        await(() -> !spoken.isEmpty());
        assertTrue(spoken.get(0).startsWith(Online.ASSISTANT + "|default|"));
        assertTrue(spoken.get(0).contains("Đội X"));
        await(() -> !player.playing());
        gate.countDown();
        await(() -> find("Diễn biến") != null);
        assertSame(p, player.program());
        assertFalse(p.utilityLoading);
        assertTrue(p.utilitySegments.size()>1);
        assertEquals(1,spoken.size());
        assertFalse(player.playing());
        assertNull(shadowOf(host).getNextStartedService());
        router.onBackPressed();
        assertNull(player.program());
    }

    @Test public void backDuringMatchLoadCancelsPendingPlayback() throws Exception {
        gate = new CountDownLatch(1);
        open(FootballScoresActivity.class);
        await(() -> find("Đội X") != null);
        click(find("Đội X"));
        assertNotNull(pending());
        router.onBackPressed();
        assertNull(pending());
        gate.countDown();
        await(() -> find("Đội X") != null);
        assertNull(pending());
    }

    @Test public void lateDetailsExtendPlayingMatchOnceWithoutReplayingScore() throws Exception {
        prefs.system("test.engine","vi-local","",1f,1f,false);
        gate = new CountDownLatch(1);
        open(FootballScoresActivity.class);
        await(() -> find("Đội X") != null);
        click(find("Đội X"));
        NewsService player = start();
        TextToSpeech tts = getField(player, "tts");
        Voice voice = new Voice("vi-local", new Locale("vi","VN"),300,300,false,Collections.emptySet());
        shadowOf(tts).addVoice(voice);
        shadowOf(tts).getOnInitListener().onInit(TextToSpeech.SUCCESS);
        await(() -> player.segment() == 1);
        assertTrue(player.playing());
        assertTrue(player.program().utilityLoading);
        gate.countDown();
        await(() -> !player.playing());
        assertFalse(player.program().utilityLoading);
        assertEquals(1,shadowOf(tts).getSpokenTextList().stream().filter(t -> t.contains("Đội X")).count());
        assertTrue(shadowOf(tts).getSpokenTextList().stream().anyMatch(t -> t.contains("Hiệp")));
        assertNull(shadowOf(host).getNextStartedService());
    }

    @Test public void nextMatchReplacesPendingAndPauseSurvivesLateResponse() throws Exception {
        gate = new CountDownLatch(1);
        open(FootballScoresActivity.class);
        await(() -> find("Đội X") != null);
        click(find("Đội X"));
        NewsService.Program first = pending();
        ViewGroup row=(ViewGroup)find("Trận sau").getParent();
        String[] controls={"Trận trước","Tua lại","Dừng","Tua đi","Trận sau"};
        assertEquals(5,row.getChildCount());
        for (int i=0;i<5;i++) {
            assertTrue(row.getChildAt(i).isShown());
            assertEquals(controls[i],row.getChildAt(i).createAccessibilityNodeInfo().getText().toString());
        }
        click(find("Trận sau"));
        NewsService.Program second = pending();
        assertNotNull(second);
        assertNotSame(first,second);
        assertTrue(second.title.contains("Đội A"));
        click(find("Dừng"));
        assertNull(pending());
        gate.countDown();
        await(() -> find("Diễn biến") != null);
        assertFalse(second.utilityLoading);
        assertTrue(second.utilitySegments.get(0).text.contains("Đội A"));
        assertNull(pending());
        assertTrue(spoken.isEmpty());
    }

    @Test public void backgroundBeforeLawResponseNeverStarts() throws Exception {
        online();
        gate = new CountDownLatch(1);
        law();
        click(find("VB 123"));
        router.onPause();
        gate.countDown();
        router.onResume();
        idle();
        assertNull(pending());
        assertTrue(spoken.isEmpty());
    }

    @Test public void newerLawSelectionSupersedesOutstandingRequest() throws Exception {
        gate = new CountDownLatch(1);
        law();
        click(find("VB 123"));
        click(find("VB 456"));
        gate.countDown();
        await(() -> pending() != null);
        assertEquals("Luật mới",pending().title);
        assertTrue(pending().utilitySegments.get(0).text.contains("Luật mới"));
        assertNotNull(shadowOf(host).getNextStartedService());
        assertNull(shadowOf(host).getNextStartedService());
    }

    @Test public void lawWithoutBodyReportsInsteadOfReadingTitle() throws Exception {
        noBody=true;
        law();
        click(find("VB 123"));
        await(() -> find(ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(),"Chưa mở được toàn văn")!=null);
        assertNull(pending());
    }
}
