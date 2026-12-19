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

    public static class ReadingHost extends android.app.Service {
        @Override public android.os.IBinder onBind(Intent intent) { return null; }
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
    @Test public void savedArticleReturnsToShelfThenUtilitiesThenHome() throws Exception {
        fromAppHost();
        SavedArticles.save(host,story(81),Collections.singletonList("Đoạn mẫu 81"));
        tap((View)getField(top(),"utilityTab"));
        assertNotNull(find(root(),"Đọc từ liên kết"));
        assertNotNull(find(root(),"Đọc từ bảng nhớ tạm hoặc ảnh"));
        tap("Tủ bài đọc sau");
        tap("Mẫu 81");await("Đoạn mẫu 81");
        gesture(); assertNotNull(find(root(),"Mẫu 81"));
        callInstanceMethod(top(),"openSavedScreen");
        tap("Quay lại"); assertNotNull(find(root(),"Đọc từ liên kết"));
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
        String[] names = previous.equals("Tua lại") ? new String[]{previous,"Phát",next}
                : new String[]{previous,"Tua lại","Phát","Tua đi",next};
        assertEquals(names.length,row.getChildCount());
        for (int i=0;i<names.length;i++) {
            View button=row.getChildAt(i);
            AccessibilityNodeInfo node=button.createAccessibilityNodeInfo();
            assertTrue(node.isClickable());
            assertEquals(names[i],node.getText().toString());
            assertNull(node.getContentDescription());
            assertTrue(button.getWidth()>0);
        }
        AccessibilityNodeInfo play=((View)getField(top(),"pPlay")).createAccessibilityNodeInfo();
        assertTrue(play.isClickable());
        List<String> labels=new ArrayList<>();
        for (AccessibilityNodeInfo.AccessibilityAction action:play.getActionList()) {
            if(action.getLabel()!=null)labels.add(action.getLabel().toString());
        }
        assertFalse(labels.contains("Ra lệnh bằng giọng nói"));
        for (String unexpected : new String[]{"Tóm tắt","Chia sẻ","Xuất","Xuất hoặc Sao chép","Tùy chọn khác"}) {
            assertFalse(labels.contains(unexpected));
            if (!"Tùy chọn khác".equals(unexpected)) assertNull(find(root(),unexpected));
        }
        assertTrue(labels.contains(previous));
        assertTrue(labels.contains(next));
    }
    private android.app.AlertDialog menu() {
        android.view.accessibility.AccessibilityManager manager=
                host.getSystemService(android.view.accessibility.AccessibilityManager.class);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        tap("Tùy chọn khác");
        android.app.AlertDialog options=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(options.isShowing());
        return options;
    }
    private void chooseTop(int choice) {
        android.app.AlertDialog options=menu();
        ListView list=options.getListView();
        List<Feed.Story> articles=getField(top(),"articleList");
        Feed.Story selected=articles.get((int)getField(top(),"articleIndex"));
        String save = SavedArticles.isSaved(host,selected.url) ? "Bỏ lưu đọc sau" : "Lưu đọc sau";
        String[] labels=DocumentRequest.custom(selected.url) ? new String[]{"Tóm tắt","Chia sẻ","Xuất",save}
                : new String[]{"Tóm tắt","Chia sẻ","Xuất",save,RelatedStories.LABEL};
        assertEquals(labels.length,list.getCount());
        for(int i=0;i<labels.length;i++) {
            assertEquals(labels[i],list.getItemAtPosition(i));
            assertEquals(labels[i],list.getChildAt(i).createAccessibilityNodeInfo().getText().toString());
        }
        assertTrue(list.getChildAt(choice).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        layout();
        assertFalse(options.isShowing());
    }
    @Implements(value=Daily.class,isInAndroidSdk=false)
    public static class SavedBriefs extends NoDaily {
        static final List<Daily.Bulletin> rows=new ArrayList<>();
        @Implementation protected static List<Daily.Bulletin> recent(Context c,long now) {
            return new ArrayList<>(rows);
        }
    }

    @Config(shadows={SavedBriefs.class})
    @Test public void briefMenuAndPlayerFollowSelectedBulletinWithoutFocusPlayback() throws Exception {
        fromAppHost();
        new Prefs(host).dailyOnline(false);
        tap((View)getField(top(),"briefTab"));
        assertNull(find(root(),"Phát"));
        android.app.AlertDialog create=menu();
        assertEquals("Tạo bản tin mới",create.getListView().getItemAtPosition(0));
        assertEquals("Bản tin tự động",create.getListView().getItemAtPosition(1));
        gesture();
        assertFalse(create.isShowing());
        long now=System.currentTimeMillis();
        for (int k=0;k<2;k++) {
            Daily.Bulletin b=new Daily.Bulletin();
            b.date=Daily.today(now);
            b.created=now-k*1000;
            b.key=Daily.WEEK;
            b.title="Bản thử "+k;
            b.stories.add(story(12)); b.stories.add(story(13));
            b.scripts.addAll(Arrays.asList("Mở đầu","Tin A","Tin B","Hết"));
            b.file=new java.io.File(host.getFilesDir(),"saved"+k+".json");
            SavedBriefs.rows.add(b);
        }
        tap((View)getField(top(),"briefTab"));
        assertEquals(2,((List<?>)getField(top(),"recentBriefs")).size());
        View play=getField(top(),"nowPlay");
        assertEquals("Phát",play.createAccessibilityNodeInfo().getText());
        assertSame(play,((ViewGroup)play.getParent()).getChildAt(2));
        play.requestFocus();
        assertNull(getStaticField(NewsService.class,"pending"));
        tap("Bản tin sau");
        assertEquals("Bản thử 1",((TextView)getField(top(),"nowLine")).getText());
        assertNull(getStaticField(NewsService.class,"pending"));
        tap(play);
        NewsService.Program active=getStaticField(NewsService.class,"pending");
        assertNotNull(active);
        assertEquals("Bản thử 1",active.title);
        assertNull(find(root(),"Tổng hợp lại"));
        assertEquals("Dừng",((Button)getField(top(),"pPlay")).getText());
        View story=find(root(),"2. Mẫu 13");
        assertNotNull(story);
        story.requestFocus();
        assertSame(active,getStaticField(NewsService.class,"pending"));
        tap(story);
        assertEquals(2,((NewsService.Program)getStaticField(NewsService.class,"pending")).start);
        assertTrue(story.isSelected());
        android.app.AlertDialog options=menu();
        assertEquals("Tóm tắt tin 2",options.getListView().getItemAtPosition(2));
        assertEquals("Tổng hợp lại",options.getListView().getItemAtPosition(3));
        gesture();
        assertFalse(options.isShowing());
        gesture();
        assertNull(getStaticField(NewsService.class,"pending"));
        assertEquals("Bản thử 1",((TextView)getField(top(),"nowLine")).getText());
        gesture(); assertHome();
    }

    @Test public void onlyPlaybackOnArticlesAndBulletins() throws Exception {
        fromAppHost();
        callInstanceMethod(top(),"openArticle",ClassParameter.from(List.class,Arrays.asList(story(11),story(12))),
                ClassParameter.from(int.class,0));
        await("Đoạn mẫu 11");
        checkPlayerRow("Bài trước","Bài sau");
        assertNull(find(root(),RelatedStories.LABEL));
        assertNull(find(root(),"Lưu đọc sau"));
        assertFalse(SavedArticles.isSaved(host,story(11).url));
        chooseTop(3);
        assertTrue(SavedArticles.isSaved(host,story(11).url));
        chooseTop(3);
        assertFalse(SavedArticles.isSaved(host,story(11).url));
        for (Intent before; (before = shadowOf(host).getNextStartedActivity()) != null;) {
            assertNotEquals(Intent.ACTION_CHOOSER,before.getAction());
            assertNotEquals(Intent.ACTION_SEND,before.getAction());
        }
        View sameKey=getField(top(),"pPlay");
        tap("Bài sau");await("Đoạn mẫu 12");
        assertSame(sameKey,getField(top(),"pPlay"));
        tap("Bài trước");await("Đoạn mẫu 11");
        assertSame(sameKey,getField(top(),"pPlay"));
        chooseTop(1);
        android.app.AlertDialog share=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Chia sẻ link gốc",share.getListView().getAdapter().getItem(0));
        share.dismiss();
        float oldSpeed=new Prefs(host).playSpeed();
        View play=getField(top(),"pPlay");
        assertTrue(play.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,null));
        assertNotEquals(oldSpeed,new Prefs(host).playSpeed(),0f);
        gesture();assertHome();
        Daily.Bulletin bulletin=new Daily.Bulletin();
        bulletin.date=Daily.today(System.currentTimeMillis());
        bulletin.key=Daily.ALL;
        bulletin.title="Bản tin mẫu";
        bulletin.stories.add(story(11));
        bulletin.stories.add(story(12));
        setField(top(),"opened",bulletin);
        callInstanceMethod(top(),"show",ClassParameter.from(Runnable.class,getField(top(),"bulletinR")));
        checkPlayerRow("Tin trước","Tin sau");
        Button options = getField(top(),"readerOptions");
        final boolean[] focused = {false};
        options.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View v,int action,android.os.Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) focused[0] = true;
                return super.performAccessibilityAction(v,action,args);
            }
        });
        android.app.AlertDialog tools = menu();
        assertEquals(2,tools.getListView().getCount());
        assertEquals("Chia sẻ bản tin MP3",tools.getListView().getItemAtPosition(0));
        assertEquals("Tải bản tin MP3 về máy",tools.getListView().getItemAtPosition(1));
        gesture();
        assertFalse(tools.isShowing());
        assertTrue(focused[0]);
        assertNotNull(find(root(),"Bản tin mẫu"));
        gesture();assertHome();
        tap("Tìm kiếm");
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(find(dialog.getWindow().getDecorView(),"Tìm bằng giọng nói").isClickable());
        dialog.dismiss();
    }
    private void actionLabel(View button, String label) {
        AccessibilityNodeInfo node=button.createAccessibilityNodeInfo();
        assertEquals(label,node.getText().toString());
        assertNull(node.getContentDescription());
        assertNull(node.getStateDescription());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE,node.getLiveRegion());
        for(AccessibilityNodeInfo.AccessibilityAction action:node.getActionList()) {
            String text=String.valueOf(action.getLabel());
            assertNotEquals(label,text);
            assertFalse(text.contains("đang phát") || text.contains("đang tạm dừng"));
        }
    }

    @Test public void fiveButtonsStayAnchoredAndLargeEnoughOnNarrowReader() throws Exception {
        fromAppHost();
        Feed.Story first=story(42);
        Extract.registerCustom(first.url,first.title,Collections.nCopies(80,"Đoạn dài."));
        callInstanceMethod(top(),"openArticle",ClassParameter.from(List.class,Arrays.asList(first,story(43))),
                ClassParameter.from(int.class,0));
        await("Đoạn dài.");
        checkPlayerRow("Bài trước","Bài sau");
        View play=getField(top(),"pPlay");
        ViewGroup row=(ViewGroup)play.getParent();
        ViewGroup footer=getField(top(),"player");
        float density=host.getResources().getDisplayMetrics().density;
        int w=Math.round(320*density),h=Math.round(560*density);
        assertSame(play,row.getChildAt(2));
        for(int i=0;i<5;i++) ((TextView)row.getChildAt(i)).setTextSize(34);
        root().measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root().layout(0,0,w,h);
        assertEquals(h,footer.getBottom());
        for(int i=0;i<5;i++) {
            View key=row.getChildAt(i);
            assertTrue(key.isShown());
            assertTrue(key.getWidth()>=Math.round(48*density));
            assertTrue(key.getHeight()>=Math.round(48*density));
            assertTrue(key.getLeft()>=0 && key.getRight()<=row.getWidth());
            if(i>0)assertTrue(key.getLeft()>=row.getChildAt(i-1).getRight());
        }
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(w,row.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        row.draw(new android.graphics.Canvas(bitmap));
        bitmap.recycle();
        ScrollView scroll=getField(top(),"scroll");
        int y=footer.getTop();
        scroll.scrollTo(0,10000);
        assertTrue(scroll.getScrollY()>0);
        assertEquals(y,footer.getTop());
    }

    @Test public void sharedTextUsesRealSeekAndOneActionNameWithoutMovingFocus() throws Exception {
        String text="Văn bản dài để thử thanh đọc. ".repeat(100);
        launch(DocBaoHost.activityIntent(host,DocBaoActivity.class).putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT,text));
        await("Văn bản dài");
        checkPlayerRow("Tua lại","Tua đi");
        View play=getField(top(),"pPlay");
        ViewGroup row=(ViewGroup)play.getParent();
        ViewGroup footer=getField(top(),"player");
        float density=host.getResources().getDisplayMetrics().density;
        int w=Math.round(320*density), h=Math.round(560*density);
        Button more=(Button)find(root(),"Tùy chọn khác");
        assertSame(getField(top(),"top"),more.getParent());
        assertTrue(more.createAccessibilityNodeInfo().isClickable());
        more.setTextSize(34);
        for(int i=0;i<row.getChildCount();i++)((TextView)row.getChildAt(i)).setTextSize(34);
        root().measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root().layout(0,0,w,h);
        assertEquals(h,footer.getBottom());
        assertTrue(more.getHeight()>=Math.round(48*density));
        assertTrue(more.getWidth()>=Math.round(48*density));
        assertTrue(more.getRight()<=w);
        assertTrue(more.getLayout().getLineEnd(more.getLineCount()-1)==more.length());
        assertTrue(((View)getField(top(),"scroll")).getHeight()>0);
        for(int i=0;i<row.getChildCount();i++) {
            View key=row.getChildAt(i);
            assertTrue(key.getWidth()>=Math.round(48*density));
            assertTrue(key.getHeight()>=Math.round(48*density));
            assertTrue(key.getLeft()>=0 && key.getRight()<=row.getWidth());
        }
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(w,row.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        row.draw(new android.graphics.Canvas(bitmap));
        bitmap.recycle();
        ScrollView scroll=getField(top(),"scroll");
        int topY=footer.getTop();
        scroll.scrollTo(0,10000);
        assertEquals(topY,footer.getTop());
        play.requestFocus();
        tap(play);actionLabel(play,"Dừng");
        assertNotNull(getStaticField(NewsService.class,"pending"));
        tap(play);actionLabel(play,"Phát");
        assertNull(getStaticField(NewsService.class,"pending"));
        assertSame(play,getField(top(),"pPlay"));
        assertTrue(play.isFocused());
        chooseTop(1);
        android.app.AlertDialog share=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(share.isShowing());
        assertEquals(3,share.getListView().getCount());
        assertEquals("Chia sẻ nội dung",share.getListView().getAdapter().getItem(1));
        share.dismiss(); layout();
        chooseTop(2);
        android.app.AlertDialog export=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(export.isShowing());
        assertEquals(8,export.getListView().getCount());
        export.dismiss();
        assertNull(shadowOf(host).getNextStartedActivityForResult());
        gesture();assertHome();
    }

    @Test public void staleMenuCannotShareNewArticleAndOnlyExplicitShareOpensChooser() throws Exception {
        fromAppHost();
        callInstanceMethod(top(),"openArticle",ClassParameter.from(List.class,Arrays.asList(story(21),story(22))),
                ClassParameter.from(int.class,0));
        await("Đoạn mẫu 21");
        android.app.AlertDialog old=menu();
        callInstanceMethod(top(),"moveArticle",ClassParameter.from(int.class,1));
        await("Đoạn mẫu 22");
        assertFalse(old.isShowing());
        old.getListView().performItemClick(null,1,1);
        layout();
        assertNull(getField(top(),"readerDialog"));
        chooseTop(1);
        android.app.AlertDialog share=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        for (Intent before; (before = shadowOf(host).getNextStartedActivity()) != null;) {
            assertNotEquals(Intent.ACTION_CHOOSER, before.getAction());
            assertNotEquals(Intent.ACTION_SEND, before.getAction());
        }
        assertTrue(share.getListView().getChildAt(0).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        layout();
        Intent chooser=shadowOf(host).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        Intent send=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_SEND,send.getAction());
        assertEquals("https://example.org/tin/22",send.getStringExtra(Intent.EXTRA_TEXT));
        chooseTop(2);
        android.app.AlertDialog export=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Xuất tệp PDF (.pdf)",export.getListView().getItemAtPosition(3));
        assertTrue(export.getListView().getChildAt(0).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        layout();
        android.content.ClipboardManager clipboard=host.getSystemService(android.content.ClipboardManager.class);
        assertTrue(clipboard.getPrimaryClip().getItemAt(0).getText().toString().contains("Đoạn mẫu 22"));
        gesture();assertHome();
        assertNull(find(root(),"Tùy chọn khác"));
    }

    @Test public void stopUsesPauseAndResumeOnTheSameSavedParagraph() throws Exception {
        fromAppHost();
        Feed.Story first=story(91);
        Prefs prefs=new Prefs(host);
        prefs.articlePosition(first.url,1);
        callInstanceMethod(top(),"openArticle",ClassParameter.from(List.class,Arrays.asList(first,story(92))),
                ClassParameter.from(int.class,0));
        await("Đoạn mẫu 91");
        View play=getField(top(),"pPlay");
        DocBaoServiceHost service=new DocBaoServiceHost();
        service.onCreate(Robolectric.buildService(ReadingHost.class).create().get());
        try {
            tap(play);
            Intent start=shadowOf(host).getNextStartedService();
            assertEquals(NewsService.PLAY,start.getAction());
            service.onStartCommand(start,0,1);
            NewsService n=NewsService.get();
            for(int i=0;i<150 && n.segment()!=1;i++) Thread.sleep(3);
            assertEquals(1,n.segment());
            NewsService.Program same=n.program();
            actionLabel(play,"Dừng");
            tap("Tua lại");
            Intent back=shadowOf(host).getNextStartedService();
            assertEquals(NewsService.BACK,back.getAction());
            service.onStartCommand(back,0,10);
            assertSame(same,n.program());
            assertEquals(0,n.segment());
            tap("Tua đi");
            Intent forward=shadowOf(host).getNextStartedService();
            assertEquals(NewsService.FORWARD,forward.getAction());
            service.onStartCommand(forward,0,11);
            assertSame(same,n.program());
            assertEquals(1,n.segment());
            for (int i=0;i<2;i++) {
                tap(play);
                Intent toggle=shadowOf(host).getNextStartedService();
                assertEquals(NewsService.TOGGLE,toggle.getAction());
                service.onStartCommand(toggle,0,2+i);
                callInstanceMethod(top(),"serviceChanged");
                assertSame(same,n.program());
                assertEquals(1,n.segment());assertEquals(1,prefs.articlePosition(first.url));
                assertEquals(i==1,n.playing());
                actionLabel(play,i==1?"Dừng":"Phát");
            }
        } finally { service.onDestroy(); }
    }

    @Test public void homeMiniPlayerKeepsErrorsNotPlaybackEchoes() throws Exception {
        fromAppHost();
        DocBaoServiceHost coordinator=new DocBaoServiceHost();
        coordinator.onCreate(Robolectric.buildService(ReadingHost.class).create().get());
        try {
            Feed.Story first=story(531);
            NewsService.start(host,new NewsService.Program("Tin",Collections.singletonList(first),false,0));
            coordinator.onStartCommand(shadowOf(host).getNextStartedService(),0,1);
            NewsService.get().pause();
            for(String value:new String[]{"Tạm dừng","Đang đọc","Đang phát Tin","Đang tải bài: Mẫu 531","Lỗi giọng đọc"}) {
                NewsService.status=value;
                callInstanceMethod(top(),"nowBarUpdate");
                TextView line=getField(top(),"nowLine");
                assertEquals((value.startsWith("Lỗi")?value+" · ":value.startsWith("Đang tải")?"Đang tải bài · ":"")+first.title,
                        line.getText().toString());
                actionLabel(getField(top(),"nowPlay"),"Phát");
                assertNull(find(root(),"Bài trước"));
                assertNull(find(root(),"Bài sau"));
                assertNotNull(find(root(),"Tua lại"));
                assertNotNull(find(root(),"Tua đi"));
            }
        } finally { coordinator.onDestroy(); }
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
