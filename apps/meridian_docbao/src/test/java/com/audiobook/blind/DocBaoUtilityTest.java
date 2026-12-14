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
            lastLaw = url;
            if (offline) throw new java.net.UnknownHostException();
            if (url.contains("keyword=slow&")) {
                slowStarted.countDown();
                while (releaseSlow.getCount()>0) try {
                    if (!releaseSlow.await(5,java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("timeout");
                } catch (InterruptedException ignored) { }
                slowReturned.countDown();
                return "{\"TotalItems\":1,\"Documents\":[{\"News_Subject\":\"Stale title\",\"LawID\":11111}]}";
            }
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
            if (offline) throw new java.net.UnknownHostException();
            if (noLive) return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data><h4>Giải mẫu</h4><span>FT</span>Huế - Hưng Yên <a href='/trandau/01234567/' class=fin>2:1</a><br></div>");
            if (fail) throw new java.net.SocketTimeoutException();
            if (empty) return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data></div>");
            if (url.contains("/trandau/")) return Jsoup.parse("<link rel=canonical href='https://m.flashscore.vn/trandau/12345678/'><div id=main><h3>Mẫu</h3><div id=detail-tab-content>Hiệp 1</div></div>");
            return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data><h4>Giải thử</h4><span>54'</span>Đội X - Đội Y <a href='/trandau/12345678/' class=live>1:0</a><br></div>");
        }
    }

    static volatile boolean fail, empty, wrong, offline, noLive;
    static volatile String lastLaw;
    static java.util.concurrent.CountDownLatch slowStarted, releaseSlow, slowReturned;
    static volatile int lawQueries;
    private Activity host;
    private DocBaoRouterActivity router;
    @Before public void start() throws Exception {
        assertEquals("ok",DigitalFootballData.fetch("test").title());
        assertEquals("ok",callStaticMethod(Class.forName("vn.docphapluat.LawRepository"),"http",ClassParameter.from(String.class,"test")));
        slowStarted = new java.util.concurrent.CountDownLatch(1);
        releaseSlow = new java.util.concurrent.CountDownLatch(1);
        slowReturned = new java.util.concurrent.CountDownLatch(1);
        fail = empty = wrong = offline = noLive = false;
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
        chooseUtility(UtilityChrome.LAW);
        await("Văn bản gần đây");
        assertEquals(1,depth());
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
    private <T extends View> T control(View view, Class<T> type) {
        if(view.getVisibility()!=View.VISIBLE) return null;
        if(type.isInstance(view)) return type.cast(view);
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                T v=control(group.getChildAt(i),type);
                if(v!=null)return v;
            }
        }
        return null;
    }
    private void search(String keyword) {
        EditText input=control(root(),EditText.class);
        assertNotNull(input);
        input.setText(keyword);
        tap("Tìm bằng văn bản");
    }
    private void chooseUtility(int kind) {
        Spinner spinner=control(root(),Spinner.class);
        assertNotNull(spinner);
        assertEquals(2,spinner.getAdapter().getCount());
        assertEquals("Tra cứu văn bản pháp luật",spinner.getItemAtPosition(0));
        assertEquals("Bóng đá trực tiếp",spinner.getItemAtPosition(1));
        assertTrue(spinner.createAccessibilityNodeInfo().isClickable());
        spinner.setSelection(kind);
        int spec=View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY);
        spinner.measure(spec,View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        spinner.layout(0,0,800,spinner.getMeasuredHeight());
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void select(int index) {
        AlertDialog d=dialog();
        ListView l=d.getListView();
        assertTrue(l.performItemClick(l.getAdapter().getView(index,null,l),index,index));
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void tools() {
        Activity entry=Robolectric.buildActivity(Activity.class).setup().get();
        entry.setIntent(new Intent().putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT,"Nội dung thử"));
        new DocBaoPlugin().onCreateView(entry,null);
        launch(new Intent().putExtras(PluginHostBridge.lastExtras));
        DocBaoActivity main=callInstanceMethod(router,"top");
        setField(main,"loadedOnce",true); // no Home news download in this test
        callInstanceMethod(main,"tab",ClassParameter.from(boolean.class,false));
        assertEquals(0,lawQueries);
        tap("Tiện ích");
        assertEquals(2, depth());
    }
    @Test public void indexLawSearchReaderPlaybackNavigationAndBack() throws Exception {
        tools();
        await("Văn bản gần đây");
        assertTrue(lastLaw.contains("keyword=&"));
        assertEquals(1,lawQueries);
        View option=control(root(),Spinner.class);
        assertNotNull(option);
        option.requestFocus();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2,depth());
        assertEquals(1,lawQueries);
        assertNull(shadowOf(host).getNextStartedActivityForResult());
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
        assertNotNull(find(root(),"Trang chủ"));
    }
    @Test public void switchUtilityAndReturnWithoutStackLoop() throws Exception {
        tools();
        chooseUtility(UtilityChrome.FOOTBALL);
        await("Đội X");
        tap("Chọn mục bóng đá");
        assertEquals(4,dialog().getListView().getAdapter().getCount());
        select(2);
        await("Kết quả bóng đá");
        chooseUtility(UtilityChrome.LAW);
        await("Văn bản gần đây");
        assertEquals(2,depth());
        chooseUtility(UtilityChrome.FOOTBALL);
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
        chooseUtility(UtilityChrome.FOOTBALL);
        await("phản hồi quá chậm");
        fail=false; empty=true;
        tap("Làm mới");
        await("Nguồn chưa có trận");
        empty=false;
        tap("Làm mới");
        await("Đội X");
    }
    @Test public void deniedMicrophoneKeepsTextInputAvailable() throws Exception {
        tools();
        await("Văn bản gần đây");
        tap("Tìm bằng giọng nói");
        router.onRequestPermissionsResult(101,new String[]{android.Manifest.permission.RECORD_AUDIO},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        await("Chưa có quyền micro");
        assertEquals(1,lawQueries);
        search("mẫu");
        await("VB 123");
    }
    @Test public void fallbackMicrophoneResultRequiresAnExplicitRequest() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO);
        tools();
        await("Văn bản gần đây");
        Intent result=new Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,
                new ArrayList<>(Collections.singletonList("văn bản thử")));
        router.onActivityResult(101,Activity.RESULT_OK,result);
        assertEquals(1,lawQueries);
        tap("Tìm bằng giọng nói");
        org.robolectric.shadows.ShadowActivity.IntentForResult request=shadowOf(host).getNextStartedActivityForResult();
        assertNotNull(request);
        assertEquals(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH,request.intent.getAction());
        assertEquals(101,request.requestCode);
        router.onActivityResult(request.requestCode,Activity.RESULT_OK,result);
        await("VB 123");
    }
    @Test public void noLiveKeepsResultsAndPlainTeamSearchUsesOnlyTodaysBoard() throws Exception {
        noLive=true;
        tools();
        chooseUtility(UtilityChrome.FOOTBALL);
        await("Huế");
        await("0 đang đá");
        search("hung yen");
        await("Huế");
        search("không tồn tại");
        await("Không có trận phù hợp");
        search("");
        await("Huế");
        router.onBackPressed();
        tap("Tiện ích");
        await("Huế");
        assertEquals(UtilityChrome.FOOTBALL,control(root(),Spinner.class).getSelectedItemPosition());
    }
    @Test public void offlineRetryAndSearchGenerationKeepLatestSelection() throws Exception {
        offline=true;
        host.getSharedPreferences("phapluat",0).edit().putString("keyword","private").apply();
        tools();
        await("Không kết nối");
        assertTrue(lastLaw.contains("keyword=&"));
        offline=false;
        tap("Thử lại");
        await("Văn bản gần đây");
        search("slow");
        try {
            assertTrue(slowStarted.await(2,java.util.concurrent.TimeUnit.SECONDS));
            search("fresh");
            await("VB 123");
            assertTrue(lastLaw.contains("keyword=fresh&"));
        } finally {releaseSlow.countDown();}
        assertTrue(slowReturned.await(2,java.util.concurrent.TimeUnit.SECONDS));
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(find(root(),"Stale title"));
        assertNotNull(find(root(),"VB 123"));
    }
    @Test public void savedUtilityShortcutAndDropdownAreRealNativeControls() throws Exception {
        host.getSharedPreferences("docbao",0).edit().putInt("selected_utility",1).apply();
        launch(DocBaoHost.activityIntent(host,DocBaoActivity.class).putExtra(UtilityChrome.TAB,2));
        await("Đội X");
        Spinner picker=control(root(),Spinner.class);
        assertNotNull(picker.getPopupContext());
        click(picker);
        ListPopupWindow popup=getField(picker,"mPopup");
        assertTrue(popup.isShowing());
        assertTrue(popup.performItemClick(0));
        picker.measure(View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        picker.layout(0,0,800,picker.getMeasuredHeight());
        await("Văn bản gần đây");
        assertEquals(1,depth());
    }
    @Test public void lawFiltersAndImeUseSubmittedKeywordOnly() throws Exception {
        tools();
        await("Văn bản gần đây");
        EditText input=control(root(),EditText.class);
        input.setText("abc");
        input.requestFocus();
        assertEquals(1,lawQueries);
        input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        await("Tìm thấy 1");
        assertTrue(lastLaw.contains("keyword=abc&"));
        String[] groups={"Dự thảo","Công văn","TCVN","Tất cả"};
        int[] ids={1000,3,39,0};
        for(int i=0;i<groups.length;i++) {
            tap(groups[i]);
            await("VB 123");
            assertTrue(lastLaw.contains("type="+ids[i]+"&"));
            assertTrue(lastLaw.contains("keyword=abc&"));
        }
        search("");
        await("Văn bản gần đây");
        assertTrue(lastLaw.contains("keyword=&"));
    }
    @Test public void footballModesEmptyThenBackToSearch() throws Exception {
        tools();
        empty=true;
        chooseUtility(UtilityChrome.FOOTBALL);
        await("Nguồn chưa có trận");
        for(int i : new int[]{0,2,3,1}) {
            tap("Chọn mục bóng đá");
            select(i);
            await(new String[]{"Hôm nay không còn trận","Hiện không có trận","Chưa có trận phù hợp","Không tìm thấy giải phù hợp"}[i]);
        }
        empty=false;
        search("doi x");
        await("Đội X");
    }
}
