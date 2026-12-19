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
            if (url.contains("keyword=pair&"))
                return "{\"TotalItems\":2,\"Documents\":[{\"News_Subject\":\"Văn bản đầu\",\"News_Code\":\"VB 5\",\"LawID\":12345},{\"News_Subject\":\"Văn bản sau cùng\",\"News_Code\":\"VB 6\",\"LawID\":12346}]}";
            if (url.contains("type=1000&")) {
                if (url.contains("page=1&"))
                    return "{\"TotalItems\":21,\"Documents\":[{\"News_Subject\":null},{\"News_Subject\":\"Không phải dự thảo\"}]}";
                return "{\"TotalItems\":21,\"Documents\":[{\"News_Subject\":\"Dự thảo mới\",\"LawID\":56789}]}";
            }
            if (url.contains("type=3&"))
                return "{\"TotalItems\":1,\"Documents\":[{\"News_Subject\":\"Công văn mới\",\"LawType_ID\":3,\"LawID\":45678}]}";
            if (url.contains("type=36&"))
                return "{\"TotalItems\":2,\"Documents\":[{\"News_Subject\":\"TCVN mới\",\"LawType_ID\":36,\"LawID\":34567},{\"News_Subject\":\"QCVN sai mục\",\"LawType_ID\":35,\"LawID\":12349}]}";
            if (url.contains("field=17&"))
                return "{\"TotalItems\":2,\"Documents\":[{\"News_Subject\":\"Luật mẫu\",\"FieldIDs\":\"[15][17]\",\"LawID\":23456},{\"News_Subject\":\"Sai lĩnh vực\",\"FieldIDs\":\"[117]\",\"LawID\":12349}]}";
            return "{\"TotalItems\":1,\"Documents\":[{\"News_Subject\":\"Văn bản mẫu\",\"News_Code\":\"VB 123\",\"LawID\":12345}]}";
        }
    }
    @Implements(className="com.audiobook.blind.DigitalFootballData",isInAndroidSdk=false)
    public static class BallFeed {
        @Implementation protected static Document fetch(String url) throws IOException {
            if (url.equals("test")) return Jsoup.parse("<title>ok</title>");
            if (offline) throw new java.net.UnknownHostException();
            lastBall = url;
            if (matrix) {
                if (url.contains("/bang-xep-hang/")) return Jsoup.parse("<table class=standings><tbody><tr><td>1</td><td>Sông Hồng</td><td>3</td><td>2</td><td>1</td><td>0</td><td>5:2</td><td>7</td></tr></tbody></table>");
                String rows = "<h4>Giải mẫu <a href='/bang-xep-hang/11111111/22222222/'>BXH</a></h4>"
                        + "<span>12'</span>Đội X - Đội Y <a class=live href='/trandau/12345678/'>1:1</a><br>"
                        + "<span>00:00</span>Hải Phòng - Bắc Ninh <a class=sched href='/trandau/12345679/'>-:-</a><br>"
                        + "<span>FT</span>Hà Tĩnh - Nam Định <a class=fin href='/trandau/12345670/'>1:0</a><br>";
                return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data>"+rows+"</div>");
            }
            if (noLive) return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data><h4>Giải mẫu</h4><span>FT</span>Huế - Hưng Yên <a href='/trandau/01234567/' class=fin>2:1</a><br></div>");
            if (fail) throw new java.net.SocketTimeoutException();
            if (empty) return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data></div>");
            if (url.contains("/trandau/")) return Jsoup.parse("<link rel=canonical href='https://m.flashscore.vn/trandau/12345678/'><div id=main><h3>Mẫu</h3><div id=detail-tab-content>Hiệp 1</div></div>");
            return Jsoup.parse("<h2>Bóng đá</h2><div id=score-data><h4>Giải thử</h4><span>54'</span>Đội X - Đội Y <a href='/trandau/12345678/' class=live>1:0</a><br></div>");
        }
    }

    static volatile boolean fail, empty, wrong, offline, noLive;
    static volatile String lastLaw, lastBall;
    static volatile boolean matrix;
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
        fail = empty = wrong = offline = noLive = matrix = false;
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
    private void checkReaderChrome() {
        Button more=(Button)find(root(),"Tùy chọn khác");
        ViewGroup header=(ViewGroup)more.getParent();
        assertEquals(2,header.getChildCount());
        assertSame(more,header.getChildAt(1));
        assertTrue(header.getChildAt(0).createAccessibilityNodeInfo().isHeading());
        assertNotNull(find(root(),"Quay lại"));
        Button play=(Button)find(root(),"Phát");
        ViewGroup controls=(ViewGroup)play.getParent();
        assertSame(play,controls.getChildAt(controls.getChildCount()/2));
        float scale=host.getResources().getDisplayMetrics().density;
        int width=Math.round(320*scale),height=Math.round(560*scale);
        more.setTextSize(34);
        for(int i=0;i<controls.getChildCount();i++) ((TextView)controls.getChildAt(i)).setTextSize(34);
        root().measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        root().layout(0,0,width,height);
        assertTrue(more.getWidth()>=Math.round(48*scale));
        assertTrue(more.getHeight()>=Math.round(48*scale));
        assertEquals(more.length(),more.getLayout().getLineEnd(more.getLineCount()-1));
        assertTrue(more.getRight()<=width);
        View footer=(View)controls.getParent();
        assertEquals(((View)footer.getParent()).getHeight(),footer.getBottom());
        for(int i=0;i<controls.getChildCount();i++) {
            View slot=controls.getChildAt(i);
            if (!slot.isShown()) continue;
            assertTrue(slot.getWidth()>=Math.round(48*scale));
            assertTrue(slot.getHeight()>=Math.round(48*scale));
            assertTrue(slot.createAccessibilityNodeInfo().isClickable());
            assertTrue(slot.getRight()<=width);
        }
    }
    @Test public void footballColdStart() throws Exception {
        new DocBaoPlugin.OpenFootballScores().execute(host,"","");
        launch(new Intent().putExtras(PluginHostBridge.lastExtras));
        await("Đội X");
        tap("Đội X");
        await("Diễn biến");
        assertNotNull(find(root(),"Phát"));
        checkReaderChrome();
        tap("Tùy chọn khác");
        AlertDialog menu = dialog();
        assertTrue(router.onBackPressed());
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(menu.isShowing());
        assertNotNull(find(root(),"Diễn biến"));
        assertNull(find(root(),"Trận trước"));
        assertNull(find(root(),"Trận sau"));
        assertNotNull(find(root(),"Tua lại"));
        assertNotNull(find(root(),"Tua đi"));
        assertNull(find(root(),"Tóm tắt"));
        assertNull(find(root(),"Chia sẻ"));
        assertNull(find(root(),"Xuất"));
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
        assertEquals(11,spinner.getAdapter().getCount());
        assertEquals("Đọc báo",spinner.getItemAtPosition(UtilityChrome.READING));
        assertEquals("Pháp luật: Tất cả văn bản",spinner.getItemAtPosition(0));
        assertEquals("Bóng đá: Hôm nay",spinner.getItemAtPosition(UtilityChrome.FOOTBALL));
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
        host.getSharedPreferences("docbao",0).edit().putInt("selected_utility_v2",UtilityChrome.LAW).apply();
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
    @Test public void bothDocumentNavigationAndSeeksStayVisibleForLegalResults() throws Exception {
        tools(); await("Văn bản gần đây");
        search("pair"); await("VB 5");
        tap("Văn bản đầu"); await("Mục lục");
        checkReaderChrome();
        ViewGroup row=(ViewGroup)find(root(),"Phát").getParent();
        String[] names={"Văn bản trước","Tua lại","Phát","Tua đi","Văn bản sau"};
        assertEquals(5,row.getChildCount());
        for(int i=0;i<5;i++) {
            View button=row.getChildAt(i);
            assertTrue(button.isShown());
            assertEquals(names[i],button.createAccessibilityNodeInfo().getText().toString());
        }
        assertFalse(row.getChildAt(0).isEnabled());
        click(row.getChildAt(3));await("Đoạn 2");
        click(row.getChildAt(1));await("Đoạn 1");
        click(row.getChildAt(4));await("VB 6");
        assertFalse(row.getChildAt(4).isEnabled());
        click(row.getChildAt(0));await("VB 5");
        assertTrue(row.getChildAt(4).isEnabled());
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
        View play=find(root(),"Phát");
        ViewGroup row=(ViewGroup)play.getParent();
        assertEquals(5,row.getChildCount());
        assertSame(play,row.getChildAt(2));
        assertEquals(View.GONE,row.getChildAt(0).getVisibility());
        assertEquals(View.GONE,row.getChildAt(4).getVisibility());
        tap("Tua đi"); await("Đoạn 2");
        tap("Tua lại"); await("Đoạn 1");
        assertNull(find(root(),"Xuất"));
        assertNull(find(root(),"Chia sẻ"));
        int forward=0;
        for(AccessibilityNodeInfo.AccessibilityAction a:play.createAccessibilityNodeInfo().getActionList())
            if("Tua tới một đoạn".equals(a.getLabel()))forward=a.getId();
        assertNotEquals(0,forward);
        assertTrue(play.performAccessibilityAction(forward,null));
        await("Đoạn 2");
        assertTrue(play.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,null));
        select(1);
        View options=find(root(),"Tùy chọn khác");
        android.view.accessibility.AccessibilityManager manager=host.getSystemService(android.view.accessibility.AccessibilityManager.class);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        final boolean[] focused={false};
        options.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View v,int action,Bundle args) {
                if(action==AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) focused[0]=true;
                return super.performAccessibilityAction(v,action,args);
            }
        });
        tap("Tùy chọn khác");
        assertEquals(7,dialog().getListView().getCount());
        assertEquals("Mở bản trên web",dialog().getListView().getItemAtPosition(4));
        assertEquals("Xuất",dialog().getListView().getItemAtPosition(6));
        select(6);
        assertEquals(6,dialog().getListView().getAdapter().getCount());
        assertFalse(focused[0]);
        dialog().dismiss();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(focused[0]);
        tap("Tùy chọn khác");
        assertEquals("Chia sẻ",dialog().getListView().getItemAtPosition(5));
        select(5);
        assertEquals(3,dialog().getListView().getAdapter().getCount());
        focused[0]=false;
        select(1);
        assertFalse(focused[0]);
        assertEquals(6,dialog().getListView().getCount());
        router.onBackPressed();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(focused[0]);
        assertNotNull(find(root(),"Mục lục"));
        router.onBackPressed();
        await("VB 123");
        router.onBackPressed();
        assertEquals(1,depth());
        assertNotNull(find(root(),"Trang chủ"));
    }
    @Test public void readingToolsReturnFromLawWithoutStackLoop() throws Exception {
        tools();
        await("Văn bản gần đây");
        chooseUtility(UtilityChrome.READING);
        await("Đọc từ liên kết");
        assertEquals(1, depth());
        chooseUtility(UtilityChrome.LAW);
        await("Văn bản gần đây");
        assertEquals(2, depth());
        router.onBackPressed();
        await("Đọc từ liên kết");
        assertEquals(1, depth());
    }

    @Test public void switchUtilityAndReturnWithoutStackLoop() throws Exception {
        tools();
        chooseUtility(UtilityChrome.FOOTBALL);
        await("Đội X");
        assertNull(find(root(),"Chọn mục bóng đá"));
        chooseUtility(UtilityChrome.FOOTBALL+3);
        await("Bóng đá: Kết quả");
        chooseUtility(UtilityChrome.LAW);
        await("Văn bản gần đây");
        assertEquals(2,depth());
        chooseUtility(UtilityChrome.FOOTBALL);
        await("Đội X");
        search("kết quả");
        await("Bóng đá: Kết quả");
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
        int[] ids={1000,3,36,0,0};
        String[] names={"Dự thảo mới","Công văn mới","TCVN mới","Luật mẫu","VB 123"};
        for(int i=0;i<names.length;i++) {
            chooseUtility((i+1)%5);
            await(names[i]);
            assertTrue(lastLaw,lastLaw.contains("type="+ids[i]+"&"));
            assertTrue(lastLaw,lastLaw.contains("status=-1"));
            assertTrue(lastLaw,lastLaw.contains("keyword=&"));
            assertTrue(lastLaw,lastLaw.contains(i==3?"field=17&":"field=&"));
            assertNull(find(root(),"QCVN sai mục"));
            assertNull(find(root(),"Sai lĩnh vực"));
            if(i==0)assertTrue(lastLaw.contains("page=2&"));
            search("abc");
            await(names[i]);
            assertTrue(lastLaw,lastLaw.contains("keyword=abc&"));
            assertTrue(lastLaw,lastLaw.contains(i==3?"field=17&":"field=&"));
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
            chooseUtility(UtilityChrome.FOOTBALL+1+i);
            await(new String[]{"Hôm nay không còn trận","Hiện không có trận","Chưa có trận phù hợp","Không tìm thấy giải phù hợp"}[i]);
        }
        empty=false;
        search("doi x");
        await("Đội X");
    }

    @Test public void allTenRealPopupEntriesStayScopedAndRestore() throws Exception {
        matrix=true;
        tools();
        await("VB 123");
        String[] expected={"VB 123","Dự thảo mới","Công văn mới","TCVN mới","Luật mẫu",
                "Hôm nay:","Hải Phòng","Đội X","Hà Tĩnh","Chọn giải đấu"};
        Set<String> names=new HashSet<>();
        for (int n=1;n<=10;n++) {
            int kind=n%10;
            Spinner picker=control(root(),Spinner.class);
            assertNotNull(picker);
            assertTrue(names.add(String.valueOf(picker.getItemAtPosition(kind))));
            assertTrue(picker.getMinimumHeight()>=UtilityChrome.dp(host,48));
            assertFalse(picker.getSelectedItemPosition()==kind);
            click(picker);
            ListPopupWindow popup=getField(picker,"mPopup");
            assertTrue(popup.isShowing());
            // Layout the requested row in the popup, including rows below the viewport.
            ListView menu=popup.getListView();
            menu.setSelection(kind);
            int spec=View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY);
            menu.measure(spec,View.MeasureSpec.makeMeasureSpec(1450,View.MeasureSpec.EXACTLY));
            menu.layout(0,0,800,1450);
            assertTrue(popup.performItemClick(kind));
            picker.measure(spec,View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            picker.layout(0,0,800,picker.getMeasuredHeight());
            await(expected[kind]);
            assertEquals(kind,UtilityChrome.selected(host));
            assertEquals(kind,control(root(),Spinner.class).getSelectedItemPosition());
            assertEquals(2,depth());
            assertNull(shadowOf(host).getNextStartedActivityForResult());
            if(kind==6) assertNull(find(root(),"Đội X"));
            if(kind==7) assertTrue(lastBall.contains("s=2"));
            if(kind==8) {
                assertNull(find(root(),"Đội X"));
                search("nam dinh");
                await("Hà Tĩnh");
                assertEquals(kind,UtilityChrome.selected(host));
                assertNull(find(root(),"Đội X"));
            }
            if(kind==9) {
                tap("Giải mẫu");
                await("Sông Hồng");
                assertTrue(lastBall.contains("/bang-xep-hang/"));
                router.onBackPressed();
                await("Chọn giải đấu");
            }
            router.onBackPressed();
            assertEquals(1,depth());
            tap("Tiện ích");
            await(expected[kind]);
            assertEquals(kind,control(root(),Spinner.class).getSelectedItemPosition());
        }
        assertEquals(10,names.size());
    }

    @Test public void changingCategoryDiscardsSlowSearchAndRetainsSelectedFieldOnRetry() throws Exception {
        tools();
        await("VB 123");
        search("slow");
        try {
            assertTrue(slowStarted.await(2,java.util.concurrent.TimeUnit.SECONDS));
            offline=true;
            chooseUtility(UtilityChrome.CRIMINAL);
            await("Không kết nối");
            offline=false;
            tap("Thử lại");
            await("Luật mẫu");
        } finally { releaseSlow.countDown(); }
        assertTrue(slowReturned.await(2,java.util.concurrent.TimeUnit.SECONDS));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(lastLaw.contains("keyword=&field=17&"));
        assertNull(find(root(),"Stale title"));
        assertEquals(2,depth());
        router.onBackPressed();
        tap("Tiện ích");
        await("Luật mẫu");
    }

    @Test public void savedCategorySurvivesColdTabRecreationAndVoiceSearch() throws Exception {
        matrix=true;
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO);
        host.getSharedPreferences("docbao",0).edit().putInt("selected_utility_v2",UtilityChrome.LAW).apply();
        Intent tab=DocBaoHost.activityIntent(host,DocBaoActivity.class).putExtra(UtilityChrome.TAB,2);
        launch(tab);
        await("VB 123");
        chooseUtility(UtilityChrome.CRIMINAL);
        await("Luật mẫu");
        router.onDestroy();
        router=new DocBaoRouterActivity();
        launch(tab);
        await("Luật mẫu");
        assertTrue(lastLaw.contains("field=17&"));
        assertEquals(1,depth());
        chooseUtility(UtilityChrome.FOOTBALL+3);
        await("Hà Tĩnh");
        assertNull(shadowOf(host).getNextStartedActivityForResult());
        tap("Tìm bằng giọng nói");
        org.robolectric.shadows.ShadowActivity.IntentForResult request=shadowOf(host).getNextStartedActivityForResult();
        assertNotNull(request);
        assertEquals(6616,request.requestCode);
        Intent answer=new Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,
                new ArrayList<>(Collections.singletonList("nam định")));
        router.onActivityResult(request.requestCode,Activity.RESULT_OK,answer);
        await("Hà Tĩnh");
        assertNull(find(root(),"Đội X"));
        assertEquals(UtilityChrome.FOOTBALL+3,UtilityChrome.selected(host));
        assertEquals(1,depth());
    }
}
