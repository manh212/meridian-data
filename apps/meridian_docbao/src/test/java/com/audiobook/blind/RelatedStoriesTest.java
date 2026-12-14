package com.audiobook.blind;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35)
public class RelatedStoriesTest {
    private static final String ACTION = "Các bài báo cũng nói về chủ đề này";
    private static final String CURRENT = "Đường sắt Cát Linh tăng chuyến";
    private static final String NEXT = "Tăng chuyến tàu đường sắt Cát Linh";
    private static final String EMPTY = "<rss><channel><title>Test</title></channel></rss>";
    private static final String RSS = "<rss><channel><title>Test</title><item><title>"+NEXT
            +"</title><link>https://example.org/next</link></item></channel></rss>";
    private DocBaoActivity screen;
    private LinearLayout content;
    private RelatedStories related;
    private AtomicInteger fetches = new AtomicInteger();
    private final CountDownLatch ready = new CountDownLatch(1), resume = new CountDownLatch(1);
    private Feed.Story article(String title,String path) {
        return new Feed.Story(title,"https://example.org/"+path,"",0,"Thử",false);
    }
    @Before public void setup() {
        Activity host=Robolectric.buildActivity(Activity.class).setup().get();
        host.getSharedPreferences("docbao",0).edit().clear().commit();
        Prefs prefs=new Prefs(host);
        prefs.autoRead(false);
        prefs.trTitle(false);
        prefs.trContent(false);
        screen=new DocBaoActivity();
        screen.attach(host,null,new Intent().putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT,""));
        setField(screen,"loadedOnce",true);
        screen.onCreate(null);
        content=getField(screen,"content");
        related=getField(screen,"relatedStories");
        Extract.registerCustom("https://example.org/next",NEXT,Collections.singletonList("Nội dung 2."));
        related.reader = url -> {
            fetches.incrementAndGet();
            assertFalse(url.contains("example.org") || url.contains("?"));
            return RSS;
        };
    }
    @After public void end() { resume.countDown();screen.onPause();screen.onDestroy(); }
    private void open(Feed.Story s) {
        Extract.registerCustom(s.url,s.title,Collections.singletonList("Không gửi thân bài."));
        callInstanceMethod(screen,"openArticle",ClassParameter.from(List.class,Collections.singletonList(s)),
                ClassParameter.from(int.class,0));
        shadowOf(Looper.getMainLooper()).idle();
    }
    private TextView find(View view,String name) {
        if (view instanceof TextView && ((TextView)view).getText().toString().startsWith(name)) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++) {
                TextView f=find(g.getChildAt(i),name);
                if(f!=null)return f;
            }
        }
        return null;
    }
    private ListView rows(View view) {
        if(view instanceof ListView)return (ListView)view;
        if(view instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++) {
                ListView f=rows(g.getChildAt(i));
                if(f!=null)return f;
            }
        }
        return null;
    }
    private void await(BooleanSupplier condition) throws Exception {
        for(int i=0;i<400;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if(condition.getAsBoolean())return;
            Thread.sleep(10);
        }
        fail("Timed out");
    }
    private AlertDialog overflow(boolean header) {
        android.view.accessibility.AccessibilityManager manager=screen.getSystemService(android.view.accessibility.AccessibilityManager.class);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        assertNull(find(content,ACTION));
        assertNull(find(content,"Lưu đọc sau"));
        if(header) {
            View title=find(content,CURRENT);
            int id=0;
            for(AccessibilityNodeInfo.AccessibilityAction a:title.createAccessibilityNodeInfo().getActionList()) {
                assertNotEquals(ACTION,a.getLabel());
                if("Tùy chọn khác".equals(a.getLabel())){assertEquals(0,id); id=a.getId();}
            }
            assertNotEquals(0,id);
            assertTrue(title.performAccessibilityAction(id,null));
        } else {
            Button options=getField(screen,"readerOptions");
            assertEquals("Tùy chọn khác",options.getText().toString());
            assertTrue(options.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        }
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Tùy chọn khác",shadowOf(d).getTitle().toString());
        return d;
    }
    private AlertDialog trigger(boolean header) {
        AlertDialog d=overflow(header);
        ListView choices=d.getListView();
        assertEquals(5,choices.getCount());
        assertEquals(ACTION,choices.getItemAtPosition(4));
        View row=choices.getChildAt(4);
        assertEquals(ACTION,row.createAccessibilityNodeInfo().getText().toString());
        assertNull(((TextView)row).getEllipsize());
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(d.isShowing());
        AlertDialog results=ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(ACTION,shadowOf(results).getTitle().toString());
        return results;
    }
    @Test public void activatesFromHeadingOpensResultAndReturnsToOriginal() throws Exception {
        open(article(CURRENT,"first"));
        AlertDialog d=trigger(true);
        View root=d.getWindow().getDecorView();
        await(()->rows(root)!=null && rows(root).getCount()==1 && d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
        ListView list=rows(root);
        assertEquals(52,fetches.get());
        assertTrue(list.getItemAtPosition(0).toString().contains(NEXT));
        assertTrue(list.performItemClick(list.getAdapter().getView(0,null,list),0,0));
        await(()->find(content,NEXT)!=null);
        screen.onBackPressed();
        await(()->find(content,CURRENT)!=null);
        assertFalse(d.isShowing());
        AlertDialog second=trigger(false);
        await(()->rows(second.getWindow().getDecorView()).getCount()==1);
        assertEquals(52,fetches.get());
        Button options=getField(screen,"readerOptions");
        android.view.accessibility.AccessibilityManager manager=screen.getSystemService(android.view.accessibility.AccessibilityManager.class);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        final boolean[] focused={false};
        options.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View v,int action,android.os.Bundle args) {
                if(action==AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) focused[0]=true;
                return super.performAccessibilityAction(v,action,args);
            }
        });
        screen.onBackPressed();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(second.isShowing());
        assertTrue(focused[0]);
        assertNotNull(find(content,CURRENT));
    }
    @Test public void distinctNoMatchNetworkAndUnreadableStates() throws Exception {
        open(article(CURRENT,"first"));
        related.reader=url->EMPTY;
        AlertDialog d=trigger(false);
        await(()->find(d.getWindow().getDecorView(),"Chưa tìm thấy bài phù hợp")!=null);
        related.reader=url->{if(url.contains("dantri"))throw new IOException();return "<html>Not RSS</html>";};
        d.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        AlertDialog again=ShadowAlertDialog.getLatestAlertDialog();
        View root=again.getWindow().getDecorView();
        await(()->find(root,"Chưa kiểm tra được")!=null);
        String status=find(root,"Chưa kiểm tra được").getText().toString();
        assertTrue(status.contains("Không tải được 1") && status.contains("Không đọc được danh sách của 51"));
    }
    @Test public void lateRequestCannotOpenOrOverwriteAnotherDialog() throws Exception {
        open(article(CURRENT,"first"));
        related.reader=url->{
            ready.countDown();
            try {resume.await(4,TimeUnit.SECONDS);} catch(InterruptedException stop){Thread.currentThread().interrupt();}
            return RSS;
        };
        AlertDialog old=trigger(false);
        assertTrue(ready.await(3,TimeUnit.SECONDS));
        assertNotNull(find(old.getWindow().getDecorView(),"Đang kiểm tra"));
        old.cancel();
        shadowOf(Looper.getMainLooper()).idle();
        related.reader=url->EMPTY;
        AlertDialog now=trigger(false);
        resume.countDown();
        await(()->find(now.getWindow().getDecorView(),"Chưa tìm thấy bài phù hợp")!=null);
        assertFalse(old.isShowing());
        assertEquals(0,rows(now.getWindow().getDecorView()).getCount());
    }
    @Test public void privateDocumentsAndPdfDoNotSearch() throws Exception {
        for(String url:Arrays.asList("docbao://custom/1","https://example.org/report.pdf?version=1")) {
            open(new Feed.Story(CURRENT,url,"",0,"Thử",false));
            AlertDialog d=overflow(false);
            assertEquals(4,d.getListView().getCount());
            assertEquals("Lưu đọc sau",d.getListView().getItemAtPosition(3));
            assertNull(find(d.getWindow().getDecorView(),ACTION));
            assertEquals(0,fetches.get());
            d.dismiss();
        }
    }
    @Test public void localSameSourceSurvivesFailureNoTrackingDuplicates() throws Exception {
        Feed.Story target=article(CURRENT,"item?id=1");
        Feed.Story good=article("Tang chuyen tau duong sat Cat Linh","item?id=2");
        List<Feed.Story> pool=Arrays.asList(article(NEXT,"item?id=1&utm_source=copy#fragment"),good,
                article(NEXT,"item?id=2&utm_medium=rss"),article("Hà Nội tổ chức triển lãm tranh","art"));
        related.reader=url->{throw new IOException();};
        ExecutorService executor=Executors.newFixedThreadPool(3);
        try {
            RelatedStories.Search search=related.new Search(target,Catalog.Common.LATEST,false);
            search.local(pool);
            RelatedStories.Outcome result=search.next(executor,100,3000,null);
            assertEquals(Collections.singletonList(good),result.rows);
            assertEquals(52,result.unavailable);
            assertTrue(result.message().contains("Tìm thấy 1"));
        } finally {executor.shutdownNow();}
    }
    @Test public void malformedAndWrappedRssAreNotHealthyEmptyFeeds() throws Exception {
        for (String xml : Arrays.asList("<rss><channel><title>Test</title>", "<html>"+EMPTY+"</html>")) {
            try {
                RelatedStories.parse(xml,"Thử",false,"https://example.org/feed");
                fail("Invalid RSS");
            } catch(IOException expected) {}
        }
        assertTrue(RelatedStories.parse(EMPTY,"Thử",false,"https://example.org/feed").isEmpty());
    }
    @Test public void linkPlaceholderUsesLoadedTitleWithoutUploadingIt() throws Exception {
        Feed.Story link=article("Bài báo từ liên kết","from-link");
        open(link);
        Extract.registerCustom(link.url,CURRENT,Collections.singletonList("Không gửi nội dung."));
        AlertDialog d=trigger(false);
        await(()->rows(d.getWindow().getDecorView()).getCount()==1 && d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
        assertEquals(52,fetches.get());
    }
    @Test public void meaningfulShortTopicsEnglishAndGenericNegative() {
        Feed.Story shortOne=article("Bão Yagi","storm");
        Feed.Story follow=article("Dự báo đường đi của bão Yagi","other");
        assertEquals(Collections.singletonList(follow),Hot.related(shortOne,Arrays.asList(shortOne,follow)));
        Feed.Story a=new Feed.Story("NASA plans Artemis lunar mission","https://example.org/1","",0,"News",true);
        Feed.Story b=new Feed.Story("Artemis lunar mission gets NASA approval","https://example.org/2","",0,"News",true);
        assertEquals(Collections.singletonList(b),Hot.related(a,Collections.singletonList(b)));
        assertTrue(Hot.related(article("Công an Thanh Hóa triệt phá vụ án","1"),Arrays.asList(
                article("Thanh Hóa tăng trưởng thu ngân sách kỷ lục","2"),
                article("Công an Hà Nội giải tỏa ùn tắc giao thông","3"))).isEmpty());
        assertTrue(Hot.related(article("TPHCM chi 12.100 tỷ đồng hỗ trợ doanh nghiệp","4"),
                Collections.singletonList(article("Phú Quốc dừng dự án du lịch 1.500 tỷ đồng","5"))).isEmpty());
    }
    @Test public void fifthFeedAppearsBeforeSlowOnesAndFinalCountIsDistinct() throws Exception {
        open(article(CURRENT,"first"));
        AtomicInteger active=new AtomicInteger(),peak=new AtomicInteger();
        Set<String> urls=Collections.synchronizedSet(new HashSet<>());
        related.reader=url->{
            int rank=fetches.incrementAndGet();
            urls.add(url);
            peak.accumulateAndGet(active.incrementAndGet(),Math::max);
            try {
                if (rank==5) return RSS;
                if (rank>5) try { resume.await(5,TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return EMPTY;
            } finally { active.decrementAndGet(); }
        };
        AlertDialog d=trigger(false);
        View root=d.getWindow().getDecorView();
        await(()->rows(root).getCount()==1);
        assertFalse(d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
        assertTrue(rows(root).getItemAtPosition(0).toString().startsWith(NEXT));
        resume.countDown();
        await(()->d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
        assertTrue(find(root,"Tìm thấy 1").getText().toString().contains("52/52 nguồn đã kiểm tra"));
        assertEquals(52,urls.size());
        assertTrue(peak.get()<=4);
        for(String url:urls) assertTrue(url.startsWith("https://")&&!url.contains("example.org")
                && !url.contains("baomoi.com") && !url.contains("?"));
        d.cancel();
    }

    @Test public void homeSectionCacheAndSavedStoriesStayLocalWhilePublishersAreSlow() throws Exception {
        Feed.Story saved=article(NEXT,"saved");
        SavedArticles.save(screen,saved,Collections.singletonList("Không gửi thân bài."));
        try {
            open(article(CURRENT,"first"));
            String cached="https://dantri.com.vn/rss/home.rss";
            related.rememberHome(cached,Arrays.asList(article("Dự kiến tăng chuyến đường sắt Cát Linh","local"),
                    article("Đường sắt Cát Linh đang tăng chuyến","first?utm_medium=RSS")));
            Set<String> urls=Collections.synchronizedSet(new HashSet<>());
            related.reader=url->{
                urls.add(url);
                try { resume.await(5,TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return EMPTY;
            };
            AlertDialog d=trigger(true);
            View root=d.getWindow().getDecorView();
            await(()->rows(root).getCount()==2);
            assertFalse(d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
            assertTrue(rows(root).getItemAtPosition(1).toString().startsWith(NEXT));
            resume.countDown();
            await(()->d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
            assertTrue(find(root,"Tìm thấy 2").getText().toString().contains("52/52 nguồn đã kiểm tra"));
            assertEquals(51,urls.size());
            assertFalse(urls.contains(cached));
            d.dismiss();
        } finally { SavedArticles.remove(screen,saved.url); }
    }

    @Test public void nextBatchUsesNewPublishersBeforeRevisitingSectionsAndKeepsResults() throws Exception {
        Feed.Story target=article(CURRENT,"first");
        Set<String> urls=Collections.synchronizedSet(new LinkedHashSet<>());
        related.reader=url->{urls.add(url);return url.contains("vnexpress")?RSS:EMPTY;};
        ExecutorService executor=Executors.newFixedThreadPool(6);
        try {
            RelatedStories.Search search=related.new Search(target,Catalog.Common.SPORTS,false);
            RelatedStories.Outcome first=search.next(executor,6,3000,null);
            assertEquals(6,first.ok);
            assertTrue(urls.contains("https://vnexpress.net/rss/the-thao.rss"));
            assertEquals(1,first.rows.size());
            assertTrue(first.remaining>46);
            Set<String> hosts=new HashSet<>();
            for(String url:urls) hosts.add(Net.host(url));
            assertEquals(6,hosts.size());
            RelatedStories.Outcome next=search.next(executor,46,4000,null);
            assertEquals(52,next.ok);
            assertTrue(next.remaining>0);
            RelatedStories.Outcome done=search.next(executor,88,4000,null);
            assertEquals(0,done.remaining);
            assertEquals(52,done.ok);
            assertTrue(urls.size()>52);
            assertEquals(first.rows,done.rows);
            assertTrue(done.message().contains("52/52 nguồn đã kiểm tra"));
        } finally {executor.shutdownNow();}
    }

    @Test public void interruptedFeedsAreNotReportedCheckedAndCanContinue() throws Exception {
        Feed.Story target=article(CURRENT,"first");
        related.reader=url->{
            try {resume.await(4,TimeUnit.SECONDS);} catch(InterruptedException stop){Thread.currentThread().interrupt();}
            return RSS;
        };
        ExecutorService executor=Executors.newFixedThreadPool(4);
        try {
            RelatedStories.Search search=related.new Search(target,Catalog.Common.LATEST,false);
            RelatedStories.Outcome partial=search.next(executor,52,35,null);
            assertEquals(0,partial.ok);
            assertEquals(52,partial.remaining);
            assertTrue(partial.rows.isEmpty());
            related.reader=url->EMPTY;
            resume.countDown();
            RelatedStories.Outcome done=search.next(executor,52,4000,null);
            assertEquals(52,done.ok);
            assertEquals(0,done.remaining);
            assertTrue(done.rows.isEmpty());
        } finally {executor.shutdownNow();}
    }

    @Test public void worldFeedSectionsSharePublisherCountsAndDoNotMatchVietnameseCache() throws Exception {
        Feed.Story target=new Feed.Story(CURRENT,"https://example.org/world","",0,"BBC Sport",true);
        related.rememberHome("https://dantri.com.vn/rss/home.rss",Collections.singletonList(article(NEXT,"viet")));
        Set<String> urls=Collections.synchronizedSet(new HashSet<>());
        related.reader=url->{urls.add(url);return EMPTY;};
        ExecutorService executor=Executors.newFixedThreadPool(4);
        try {
            RelatedStories.Search search=related.new Search(target,Catalog.Common.LATEST,false);
            search.local(Collections.singletonList(article(NEXT,"viet")));
            RelatedStories.Outcome done=search.next(executor,88,4000,null);
            assertEquals(85,done.ok);
            assertEquals(85,done.total);
            assertEquals(88,urls.size());
            assertEquals(0,done.remaining);
            assertTrue(done.rows.isEmpty());
            for(String url:urls) assertFalse(url.contains("dantri.com.vn") || url.contains("example.org"));
        } finally {executor.shutdownNow();}
    }
    @Test public void loadedResultsRotateHostsWithoutHidingOtherStoriesFromSamePaper() {
        Feed.Story one=article("Tăng chuyến đường sắt Cát Linh vào cuối tuần","first");
        Feed.Story two=article("Tăng chuyến đường sắt Cát Linh phục vụ lễ hội","second");
        Feed.Story third=new Feed.Story("Tàu đường sắt Cát Linh chạy tăng chuyến","https://another.example/third","",0,"Khác",false);
        List<Feed.Story> result=RelatedStories.match(article(CURRENT,"original"),Arrays.asList(one,two,third));
        assertEquals(3,result.size());
        assertNotEquals(Net.host(result.get(0).url),Net.host(result.get(1).url));
    }
}
