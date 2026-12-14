package com.audiobook.blind;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

/** Drive both the proxy's legacy delegate and the Android 13+ callback. No real feeds or audio. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, instrumentedPackages={"com.audiobook.blind","vn.docphapluat"},
        shadows={DocBaoBackTest.Headlines.class,DocBaoBackTest.NoDaily.class,DocBaoBackTest.NoHot.class,
                DocBaoBackTest.Law.class,DocBaoBackTest.Scores.class})
public class DocBaoBackTest {
    public static final class Proxy extends Activity implements OnBackInvokedDispatcher {
        OnBackInvokedCallback callback;
        int count;
        public OnBackInvokedDispatcher getOnBackInvokedDispatcher() { return this; }
        public void registerOnBackInvokedCallback(int priority,OnBackInvokedCallback next) {
            assertEquals(PRIORITY_DEFAULT, priority);
            assertNull("Only the active router should register", callback);
            callback=next; count++;
        }
        public void unregisterOnBackInvokedCallback(OnBackInvokedCallback previous) {
            assertSame(callback,previous); callback=null;
        }
    }
    @Implements(value=Feed.class, isInAndroidSdk=false)
    public static class Headlines {
        @Implementation protected static List<Feed.Story> load(Catalog.Source source,String url) {
            return Collections.emptyList();
        }
    }
    @Implements(value=Daily.class,isInAndroidSdk=false)
    public static class NoDaily {
        @Implementation protected static void schedule(Context c) {}
        @Implementation protected static void kick(Context c) {}
        @Implementation protected static void shortcuts(Context c) {}
    }
    @Implements(value=Hot.class,isInAndroidSdk=false)
    public static class NoHot {
        @Implementation protected static void schedule(Context c) {}
    }
    @Implements(className="vn.docphapluat.LawRepository",isInAndroidSdk=false)
    public static class Law {
        @Implementation protected static String http(String url) {
            return url.contains("Detail")?"{\"ContentVN\":\"<p>Điều 1. Ví dụ.</p>\"}"
                    :"{\"TotalItems\":1,\"Documents\":[{\"News_Subject\":\"Mục thử\",\"FieldIDs\":\"[17]\",\"LawID\":23456}]}";
        }
    }
    @Implements(value=DigitalFootballData.class,isInAndroidSdk=false)
    public static class Scores {
        @Implementation protected static org.jsoup.nodes.Document fetch(String url) {
            return org.jsoup.Jsoup.parse("<h2>Bóng đá</h2><div id=score-data></div>");
        }
    }

    private Proxy host;
    private DocBaoRouterActivity router;
    @Before public void setup() {
        host=Robolectric.buildActivity(Proxy.class).setup().get();
        host.getSharedPreferences("docbao",0).edit().clear().putBoolean("auto_read",false).apply();
        router=new DocBaoRouterActivity();
    }
    private void launch(Intent intent) {
        host.setIntent(intent);
        router.onCreate(host,null); router.onStart(); router.onResume();
        layout();
    }
    private void fromAppHost() {
        Activity entry=Robolectric.buildActivity(Activity.class).setup().get();
        entry.setIntent(new Intent());
        new DocBaoPlugin().onCreateView(entry,null);
        assertTrue(entry.isFinishing());
        launch(new Intent().putExtras(PluginHostBridge.lastExtras).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertHome();
    }
    @After public void end() {
        router.onPause(); router.onStop(); router.onDestroy(); assertNull(host.callback);
    }
    private DocBaoScreen top() { return callInstanceMethod(router,"top"); }
    private int depth() { return ((List<?>)getField(router,"stack")).size(); }
    private View root() { return host.findViewById(android.R.id.content); }
    private void layout() {
        int w=View.MeasureSpec.makeMeasureSpec(760,View.MeasureSpec.EXACTLY);
        int h=View.MeasureSpec.makeMeasureSpec(940,View.MeasureSpec.EXACTLY);
        for(int i=0;i<2;i++) {
            root().measure(w,h); root().layout(0,0,760,940); shadowOf(Looper.getMainLooper()).idle();
        }
    }
    private View find(View v,String name) {
        if(v==null || v.getVisibility()!=View.VISIBLE) return null;
        if(v.getContentDescription()!=null && v.getContentDescription().toString().startsWith(name)) return v;
        if(v instanceof TextView && ((TextView)v).getText().toString().startsWith(name))return v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {
                View found=find(g.getChildAt(i),name); if(found!=null)return found;
            }
        }
        return null;
    }
    private void await(String name) throws Exception {
        for(int i=0;i<120;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if(find(root(),name)!=null)return;
            Thread.sleep(10);
        }
        fail(name);
    }
    private void tap(View target) {
        assertNotNull(target);
        assertTrue(target.isShown());
        assertTrue(target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null)); layout();
    }
    private void tap(String name) { tap(find(root(),name)); }
    private void gesture() { assertNotNull(host.callback); host.callback.onBackInvoked(); layout(); }
    private void assertHome() {
        assertEquals(DocBaoActivity.class,top().getClass());
        assertTrue(((View)getField(top(),"homePanel")).isShown()); assertFalse(host.isFinishing());
        assertEquals(1,depth());
    }
    private static Feed.Story story(int n) {
        String url="https://example.org/tin/"+n;
        Extract.registerCustom(url,"Mẫu "+n,Collections.singletonList("Đoạn mẫu "+n));
        return new Feed.Story("Mẫu "+n,url,"",100000+n,"Thử",false);
    }
    @Test public void settingsAndDailyBackReturnHomeOnlyRootCanExit() {
        fromAppHost();
        gesture(); assertHome();
        tap((View)getField(top(),"settingsTab"));
        tap("Cài đặt chung");
        gesture(); assertNotNull(find(root(),"Cài đặt chung"));
        assertTrue(router.onBackPressed()); layout(); assertHome();
        tap((View)getField(top(),"settingsTab"));
        tap("Quay lại"); assertHome();
        tap((View)getField(top(),"briefTab"));
        gesture(); assertHome();
        gesture(); assertHome();
        gesture(); assertTrue(host.isFinishing());
    }
    @Test public void articleRestoresReorderedHeadlineAndDoesNotPlayAgain() throws Exception {
        fromAppHost();
        DocBaoActivity home=(DocBaoActivity)top();
        Map<String,Feed.Story> rows=getField(home,"gathered");
        for(int i=1;i<=38;i++)rows.put("row"+i,story(i));
        callInstanceMethod(home,"showRows"); layout();
        ListView list=getField(home,"list");
        list.setSelectionFromTop(12,0); layout();
        int before=list.getFirstVisiblePosition()+1;
        View row=list.getChildAt(1);assertNotNull(row);
        int y=row.getTop();
        Feed.Story selected=(Feed.Story)list.getItemAtPosition(before);
        assertTrue(list.performItemClick(row,before,before));layout();
        await("Đoạn mẫu "+(38-before));
        rows.put("breaking",story(99)); callInstanceMethod(home,"showRows");
        gesture(); assertHome();
        int idx=before+1;
        assertSame(selected,list.getItemAtPosition(idx));
        View returned=list.getChildAt(idx-list.getFirstVisiblePosition());
        assertNotNull(returned); assertEquals(y,returned.getTop());
        assertNull(getStaticField(NewsService.class,"pending"));
    }
    @Test public void sharedTextRelatedArticleAndLinkHaveRealParents() throws Exception {
        Intent shared=DocBaoHost.activityIntent(host,DocBaoActivity.class)
                .putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT,"Đoạn gửi thử");
        launch(shared); await("Đoạn gửi thử");
        Feed.Story related=story(203);
        callInstanceMethod(top(),"openArticle",ClassParameter.from(List.class,Collections.singletonList(related)),ClassParameter.from(int.class,0));
        await("Đoạn mẫu 203");
        tap("Quay lại"); await("Đoạn gửi thử");
        gesture();assertHome();
        String url="https://example.vn/sample";
        Extract.registerCustom(url,"Tin mẫu",Collections.singletonList("Bài từ URL thử"));
        router.onNewIntent(DocBaoHost.activityIntent(host,DocBaoActivity.class).putExtra(DocBaoHost.EXTRA_SHARED_URL,url));
        await("Bài từ URL thử");
        assertTrue(router.onBackPressed());layout();assertHome();
        assertNull(getStaticField(NewsService.class,"pending"));
    }
    @Test public void savedArticleReturnsToShelfThenSettingsThenHome() throws Exception {
        fromAppHost();
        SavedArticles.save(host,story(81),Collections.singletonList("Đoạn mẫu 81"));
        tap((View)getField(top(),"settingsTab"));
        tap("Tủ bài đọc sau");
        tap("Mẫu 81");await("Đoạn mẫu 81");
        gesture(); assertNotNull(find(root(),"Mẫu 81"));
        callInstanceMethod(top(),"openSavedScreen");
        tap("Quay lại"); assertNotNull(find(root(),"Cài đặt chung"));
        gesture(); assertHome();
    }
    @Test public void oneDispatcherAcrossToolsSettingsPauseAndResume() throws Exception {
        host.getSharedPreferences("docbao",0).edit().putInt("selected_utility_v2",UtilityChrome.CRIMINAL).apply();
        launch(DocBaoHost.activityIntent(host,DocBaoActivity.class).putExtra(UtilityChrome.TAB,2));
        await("Mục thử");assertTrue(find(root(),"Tìm bằng giọng nói").isClickable());
        tap("Mục thử");await("Mục lục");
        gesture();await("Mục thử");
        tap("Cài đặt");tap("Cài đặt chung");
        tap("Quay lại"); gesture();
        assertEquals(UtilityChrome.CRIMINAL,UtilityChrome.selected(host));await("Mục thử");
        assertEquals(1,host.count);
        OnBackInvokedCallback old=host.callback;
        router.onPause(); assertNull(host.callback);
        old.onBackInvoked();assertEquals(1,depth());
        router.onResume();assertEquals(2,host.count);
        old.onBackInvoked();await("Mục thử");
        gesture();assertHome();
        tap("Tiện ích");await("Mục thử");
        gesture();assertHome();
        router.onNewIntent(DocBaoHost.activityIntent(host,FootballScoresActivity.class));
        await("Nguồn chưa có trận");assertEquals(2,depth());
        assertTrue(find(root(),"Tìm bằng giọng nói").isClickable());
        assertEquals(2,host.count);
        router.onNewIntent(DocBaoHost.activityIntent(host,vn.docphapluat.LawActivity.class));
        await("Mục thử");assertEquals(2,depth());
        gesture(); assertHome();
    }
    private void checkPlayerRow(String previous, String next) {
        layout();
        ViewGroup player=getField(top(),"player");
        ViewGroup row=(ViewGroup)player.getChildAt(player.getChildCount()-1);
        assertTrue(row.isShown());
        assertNull(find(root(),"Khẩu lệnh"));
        assertNull(find(root(),"Ra lệnh bằng giọng nói Meridian"));
        assertEquals(2,row.getChildCount());
        for (int i=0;i<2;i++) {
            View button=row.getChildAt(i);
            AccessibilityNodeInfo node=button.createAccessibilityNodeInfo();
            assertTrue(node.isClickable());
            assertEquals(i==0?previous:next,node.getContentDescription().toString());
            assertTrue(button.getWidth()>0);
        }
        AccessibilityNodeInfo play=((View)getField(top(),"pPlay")).createAccessibilityNodeInfo();
        assertTrue(play.isClickable());
        List<String> labels=new ArrayList<>();
        for (AccessibilityNodeInfo.AccessibilityAction action:play.getActionList()) {
            if(action.getLabel()!=null)labels.add(action.getLabel().toString());
        }
        assertFalse(labels.contains("Ra lệnh bằng giọng nói"));
        assertTrue(labels.contains(previous));
        assertTrue(labels.contains(next));
    }
    @Test public void playerHasOnlyPreviousAndNextInSecondRowOnArticlesAndBulletins() throws Exception {
        fromAppHost();
        callInstanceMethod(top(),"openArticle",ClassParameter.from(List.class,Arrays.asList(story(11),story(12))),
                ClassParameter.from(int.class,0));
        await("Đoạn mẫu 11");
        checkPlayerRow("Bài trước","Bài tiếp theo");
        tap("Bài tiếp theo");await("Đoạn mẫu 12");
        tap("Bài trước");await("Đoạn mẫu 11");
        float oldSpeed=new Prefs(host).playSpeed();
        tap((View)getField(top(),"pSpeed"));
        assertNotEquals(oldSpeed,new Prefs(host).playSpeed(),0f);
        gesture();assertHome();
        Daily.Bulletin bulletin=new Daily.Bulletin();
        bulletin.date=Daily.today(System.currentTimeMillis());
        bulletin.key=Daily.ALL;
        bulletin.title="Bản tin mẫu";
        bulletin.stories.add(story(11));
        setField(top(),"opened",bulletin);
        callInstanceMethod(top(),"show",ClassParameter.from(Runnable.class,getField(top(),"bulletinR")));
        checkPlayerRow("Tin trước","Tin sau");
        gesture();assertHome();
        tap("Tìm kiếm");
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(find(dialog.getWindow().getDecorView(),"Tìm bằng giọng nói").isClickable());
        dialog.dismiss();
    }
    @Test public void leavingArticleBeforeServiceStartsCancelsOnlyThatProgram() throws Exception {
        new Prefs(host).autoRead(true);
        launch(DocBaoHost.activityIntent(host,DocBaoActivity.class)
                .putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT,"Văn bản chờ"));
        await("Văn bản chờ");
        assertNotNull(getStaticField(NewsService.class,"pending"));
        gesture();assertHome();
        assertNull(getStaticField(NewsService.class,"pending"));
    }
}
