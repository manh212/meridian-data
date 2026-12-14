package com.audiobook.blind;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.util.*;
import java.io.IOException;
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

/** Intercept both public feeds before any connections. Exercise the real app router and controls. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, instrumentedPackages={"com.audiobook.blind", "vn.docphapluat"},
        shadows={DocBaoUtilityTest.LawFeed.class,DocBaoUtilityTest.BallFeed.class})
public class DocBaoUtilityTest {
    @Implements(className="vn.docphapluat.LawRepository",isInAndroidSdk=false)
    public static class LawFeed {
        @Implementation protected static String http(String url) throws IOException {
            if (url.equals("test")) return "ok";
            lawQueries++;
            if (fail) throw new IOException("Mã 502");
            if (empty) return "{\"Documents\":[],\"TotalItems\":0}";
            if (wrong) return "{}";
            if (url.contains("Detail")) return "{\"ContentVN\":\"<p>Bài đọc thử.</p><p>Điều 1. Mẫu.</p>\"}";
            return "{\"TotalItems\":1,\"Documents\":[{\"News_Subject\":\"Văn bản mẫu\",\"News_Code\":\"VB 123\",\"LawID\":12345}]}";
        }
    }
    @Implements(className="com.audiobook.blind.DigitalFootballData",isInAndroidSdk=false)
    public static class BallFeed {
        @Implementation protected static Document fetch(String url) throws IOException {
            if (url.equals("test")) return Jsoup.parse("<title>ok</title>");
            if (fail) throw new java.net.SocketTimeoutException();
            if (empty) return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data></div>");
            if (url.contains("/trandau/")) return Jsoup.parse("<link rel=canonical href='https://m.flashscore.vn/trandau/12345678/'><div id=main><h3>Mẫu</h3><div id=detail-tab-content>Hiệp 1</div></div>");
            return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data><h4>Giải thử</h4><span>54'</span>Đội X - Đội Y <a href='/trandau/12345678/' class=live>1:0</a><br></div>");
        }
    }

    static volatile boolean fail, empty, wrong;
    static volatile int lawQueries;
    private Activity host;
    private DocBaoRouterActivity router;
    @Before public void start() throws Exception {
        assertEquals("ok",DigitalFootballData.fetch("test").title());
        assertEquals("ok",callStaticMethod(Class.forName("vn.docphapluat.LawRepository"),"http",ClassParameter.from(String.class,"test")));
        fail = empty = wrong = false;
        lawQueries = 0;
        host = Robolectric.buildActivity(Activity.class).setup().get();
        host.getSharedPreferences("docbao",0).edit().clear().putBoolean("auto_read",false).commit();
        router = new DocBaoRouterActivity();
    }
    @After public void clean() { if (router != null) router.onDestroy(); }
    private void launch(Intent i) {
        host.setIntent(i);
        router.onCreate(host,null);
        router.onStart();
        router.onResume();
    }
    @Test public void footballColdStart() throws Exception {
        new DocBaoPlugin.OpenFootballScores().execute(host,"","");
        launch(new Intent().putExtras(PluginHostBridge.lastExtras));
        await("Đội X");
        tap("Đội X");
        await("Diễn biến");
        assertNotNull(find(root(),"Phát"));
        tap("Quay lại");
        await("Đội X");
        tap("Tiện ích");
        assertEquals(1,depth());
        assertNotNull(find(root(),"Tra cứu văn bản pháp luật"));
    }
    @Test public void playbackControls() {
        launch(DocBaoHost.activityIntent(host,vn.docphapluat.LawActivity.class));
        DocBaoScreen screen = callInstanceMethod(router,"top");
        UtilityPlayback playback = getField(screen,"playback");
        assertNotNull(playback.controls(null,null));
    }

    private View root() { return host.findViewById(android.R.id.content); }
    private int depth() { return ((List<?>)getField(router,"stack")).size(); }
    private static View find(View v, String text) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        if (v.getContentDescription()!=null && v.getContentDescription().toString().contains(text)) return v;
        if (v instanceof TextView && ((TextView)v).getText().toString().contains(text)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                View child=find(g.getChildAt(i),text);
                if (child!=null) return child;
            }
        }
        return null;
    }
    private static void click(View v) {
        assertNotNull(v);
        assertTrue(v.isEnabled());
        assertTrue(v.createAccessibilityNodeInfo().isClickable());
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void tap(String name) {
        View v = find(root(),name);
        assertNotNull(name, v);
        click(v);
    }
    private void await(String text) throws Exception {
        for(int i=0;i<200;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (find(root(),text)!=null) return;
            Thread.sleep(10);
        }
        fail("Missing visible result: "+text);
    }
    private AlertDialog dialog() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertTrue(d.isShowing());
        return d;
    }
    private void search(String keyword) {
        tap("Tìm kiếm");
        AlertDialog d=dialog();
        View label = find(d.getWindow().getDecorView(),"Tên, số hiệu");
        if (label == null) label = find(d.getWindow().getDecorView(),"Đội bóng, giải");
        assertNotNull(label);
        EditText input=d.findViewById(label.getLabelFor());
        assertNotNull(input);
        input.setText(keyword);
        click(d.getButton(AlertDialog.BUTTON_POSITIVE));
    }
    private void select(int index) {
        AlertDialog d=dialog();
        ListView l=d.getListView();
        assertTrue(l.performItemClick(l.getAdapter().getView(index,null,l),index,index));
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void tools() {
        Activity entry=Robolectric.buildActivity(Activity.class).setup().get();
        entry.setIntent(new Intent().putExtra(UtilityChrome.TAB,2));
        new DocBaoPlugin().onCreateView(entry,null);
        launch(new Intent().putExtras(PluginHostBridge.lastExtras));
        DocBaoActivity main=callInstanceMethod(router,"top");
        setField(main,"loadedOnce",true); // no Home news download in this test
        tap("Trang chủ");
        tap("Tiện ích");
        assertEquals(1, depth());
        assertEquals(0,lawQueries);
    }
    @Test public void indexLawSearchReaderPlaybackNavigationAndBack() throws Exception {
        tools();
        View option=find(root(),"Tra cứu văn bản pháp luật");
        assertTrue(option.requestFocus());
        assertEquals(1, depth());
        click(option);
        assertEquals(2,depth());
        assertEquals(0,lawQueries);
        search("văn bản mẫu");
        await("VB 123");
        View item=find(root(),"Văn bản mẫu");
        assertTrue(item.isFocusable());
        assertTrue(item.getContentDescription().toString().contains("VB 123"));
        click(item);
        await("Mục lục");
        assertTrue(find(root(),"Phát").isEnabled());
        tap("Tua tới");
        await("Đoạn 2");
        tap("Tốc độ");
        select(1);
        tap("Tải xuống");
        assertEquals(6,dialog().getListView().getAdapter().getCount());
        dialog().dismiss();
        tap("Chia sẻ");
        assertEquals(3,dialog().getListView().getAdapter().getCount());
        dialog().dismiss();
        router.onBackPressed();
        await("VB 123");
        router.onBackPressed();
        assertEquals(1,depth());
        assertNotNull(find(root(),"Bóng đá trực tiếp"));
    }
    @Test public void switchUtilityAndReturnWithoutStackLoop() throws Exception {
        tools();
        tap("Bóng đá trực tiếp");
        await("Đội X");
        tap("Chọn mục bóng đá");
        assertEquals(4,dialog().getListView().getAdapter().getCount());
        select(2);
        await("Kết quả bóng đá");
        tap("Chọn tiện ích");
        select(0);
        assertEquals(2,depth());
        assertNotNull(find(root(),"Tra cứu văn bản pháp luật"));
        tap("Tiện ích");
        assertEquals(1,depth());
        tap("Bóng đá trực tiếp");
        await("Đội X");
        search("kết quả");
        await("Kết quả bóng đá");
        router.onBackPressed();
        assertEquals(1,depth());
    }
    @Test public void lawMissingSourceEmptyAndRetryRemainDistinct() throws Exception {
        new DocBaoPlugin.OpenLawSearch().execute(host,"","");
        launch(new Intent().putExtras(PluginHostBridge.lastExtras));
        fail=true;
        search("mẫu");
        await("Mã 502");
        fail=false; wrong=true;
        search("mẫu");
        await("Nguồn chưa trả");
        wrong=false; empty=true;
        search("mẫu");
        await("Không tìm thấy văn bản");
        empty=false;
        search("mẫu");
        await("VB 123");
    }
    @Test public void footballTimeoutAndEmptyThenRetry() throws Exception {
        tools();
        fail=true;
        tap("Bóng đá trực tiếp");
        await("Chưa tải được dữ liệu bóng đá");
        fail=false; empty=true;
        tap("Làm mới");
        await("Hiện không có trận");
        empty=false;
        tap("Làm mới");
        await("Đội X");
    }
    @Test public void deniedMicrophoneKeepsTextInputAvailable() throws Exception {
        tools();
        tap("Tra cứu văn bản pháp luật");
        tap("Tìm kiếm");
        click(find(dialog().getWindow().getDecorView(),"Tìm bằng giọng nói"));
        router.onRequestPermissionsResult(101,new String[]{android.Manifest.permission.RECORD_AUDIO},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        await("Chưa có quyền micro");
        assertEquals(0,lawQueries);
        search("mẫu");
        await("VB 123");
    }
    @Test public void fallbackMicrophoneResultRequiresAnExplicitRequest() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO);
        tools();
        tap("Tra cứu văn bản pháp luật");
        Intent result=new Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,
                new ArrayList<>(Collections.singletonList("văn bản thử")));
        router.onActivityResult(101,Activity.RESULT_OK,result);
        assertEquals(0,lawQueries);
        tap("Tìm kiếm");
        click(find(dialog().getWindow().getDecorView(),"Tìm bằng giọng nói"));
        org.robolectric.shadows.ShadowActivity.IntentForResult request=shadowOf(host).getNextStartedActivityForResult();
        assertNotNull(request);
        assertEquals(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH,request.intent.getAction());
        assertEquals(101,request.requestCode);
        router.onActivityResult(request.requestCode,Activity.RESULT_OK,result);
        await("VB 123");
    }
}
