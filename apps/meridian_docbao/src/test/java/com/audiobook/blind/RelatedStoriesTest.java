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
    private AlertDialog trigger(boolean header) {
        TextView button=find(content,ACTION);
        assertTrue(button instanceof Button);
        assertEquals(ACTION,button.getText().toString());
        if(header) {
            View title=find(content,CURRENT);
            int id=0;
            for(AccessibilityNodeInfo.AccessibilityAction a:title.createAccessibilityNodeInfo().getActionList()) {
                if(ACTION.equals(a.getLabel())){assertEquals(0,id); id=a.getId();}
            }
            assertNotEquals(0,id);
            assertTrue(title.performAccessibilityAction(id,null));
        } else assertTrue(button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(ACTION,shadowOf(d).getTitle().toString());
        return d;
    }
    @Test public void activatesFromHeadingOpensResultAndReturnsToOriginal() throws Exception {
        open(article(CURRENT,"first"));
        AlertDialog d=trigger(true);
        View root=d.getWindow().getDecorView();
        await(()->rows(root)!=null && rows(root).getCount()==1);
        ListView list=rows(root);
        assertEquals(3,fetches.get());
        assertTrue(list.getItemAtPosition(0).toString().contains(NEXT));
        assertTrue(list.performItemClick(list.getAdapter().getView(0,null,list),0,0));
        await(()->find(content,NEXT)!=null);
        screen.onBackPressed();
        await(()->find(content,CURRENT)!=null);
        assertFalse(d.isShowing());
        AlertDialog second=trigger(false);
        await(()->rows(second.getWindow().getDecorView()).getCount()==1);
        assertEquals(3,fetches.get());
        second.cancel();
        shadowOf(Looper.getMainLooper()).idle();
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
        assertTrue(status.contains("Không tải được 1") && status.contains("Không đọc được danh sách của 2"));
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
            AlertDialog d=trigger(false);
            assertNotNull(find(d.getWindow().getDecorView(),"Chỉ tìm bài cùng chủ đề"));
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
            RelatedStories.Outcome result=related.find(target,pool,executor,false);
            assertEquals(Collections.singletonList(good),result.rows);
            assertEquals(3,result.unavailable);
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
        await(()->rows(d.getWindow().getDecorView()).getCount()==1);
        assertEquals(3,fetches.get());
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
}
