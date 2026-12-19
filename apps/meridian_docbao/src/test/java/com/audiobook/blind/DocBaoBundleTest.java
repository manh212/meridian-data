package com.audiobook.blind;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.jsoup.Jsoup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Local fixtures only: no news download, microphone, audio, or live provider. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class DocBaoBundleTest {
    Context c;
    Prefs prefs;
    private static final String TOPIC="Thành phố nâng cấp tuyến xe buýt mới";
    private static Feed.Story story(String title,String source,long time) {
        return new Feed.Story(title,"https://example.invalid/"+time,"",time,source,false);
    }
    @Before public void setup() {
        c=RuntimeEnvironment.getApplication();
        c.getSharedPreferences("docbao",0).edit().clear().commit();
        prefs=new Prefs(c);
    }

    @Test public void migrationDropsRetiredProvidersAndKeepsOtherSettings() {
        android.content.SharedPreferences saved = c.getSharedPreferences("docbao", 0);
        saved.edit().remove("local_speech_only_v1").putBoolean("online",true)
                .putBoolean("daily_online",true).putString("engine",Online.ZERO)
                .putString("voice_vi","maichi").putBoolean("keep",true).commit();
        Prefs migrated = new Prefs(c);
        assertFalse(migrated.online());
        assertFalse(migrated.dailyOnline());
        for (String key : new String[]{"online","daily_online","engine","voice_vi"})
            assertFalse(key, saved.contains(key));
        assertTrue(saved.getBoolean("keep",false));
        migrated.system(Online.ASSISTANT,"","",1,1,true);
        assertEquals(Online.ASSISTANT, new Prefs(c).engine());
    }

    @Test public void savedBulletinCannotReactivateRetiredVoice() {
        Prefs.Voice v = new Prefs.Voice(Online.ZERO,"1","Mẫu",true);
        prefs.dailyPool(3);
        prefs.voices(Collections.singletonList(v));
        assertTrue(Daily.pool(prefs).isEmpty());
        NewsService service = new NewsService();
        setField(service,"prefs",prefs);
        Daily.Bulletin bulletin = new Daily.Bulletin();
        bulletin.date = Daily.today(System.currentTimeMillis());
        bulletin.voices.add(v);
        prefs.online(true);
        prefs.dailyOnline(true);
        assertNull(voice(service,Daily.program(c,bulletin)));
        assertFalse(prefs.dailyOnline());
    }

    private Prefs.Voice voice(NewsService n,NewsService.Program p) {
        return callInstanceMethod(n,"voiceFor",ClassParameter.from(NewsService.Program.class,p),ClassParameter.from(int.class,0));
    }

    @Test public void bulletinAndHotCommandsUseNewestAndLauncherSummaryMatches() throws Exception {
        long now=System.currentTimeMillis();
        Hot.Entry older=new Hot.Entry(),latest=new Hot.Entry();
        older.story=story("Cũ","Mẫu",now-100);
        latest.story=story("Tin mới","Mẫu",now);
        older.seen=latest.seen=now;
        Hot.saveLog(Hot.logFile(c),Arrays.asList(latest,older),now);
        assertTrue(new DocBaoPlugin.ReadHotNews().execute(c,"","").contains("Tin mới"));
        for (Hot.Entry e:Arrays.asList(latest,older)) {
            Daily.Bulletin b=new Daily.Bulletin();
            b.date=Daily.today(now); b.created=e.story.time;
            b.key="test"; b.title=e.story.title;
            b.stories.add(e.story);
            b.scripts.addAll(Arrays.asList("Mở",b.title,"Kết"));
            b.voices.addAll(Arrays.asList(null,null,null));
            Daily.save(c,b,"test"+b.created);
        }
        assertEquals("Tin mới",Daily.list(c).get(0).title);
        LauncherBridge.publishSummary(c);
        assertEquals("Tin mới",c.getSharedPreferences("meridian_launcher",0).getString("docbao_breaking_title",""));
        assertEquals(2,c.getSharedPreferences("meridian_launcher",0).getInt("docbao_unheard_count",-1));
    }

    @Test public void relatedStoriesKeepDistinctSourcesAndBookmarksSurviveReopen() {
        Feed.Story a=story(TOPIC,"A",1),b=story(TOPIC,"B",2),same=story(TOPIC,"A",3);
        assertEquals(Collections.singletonList(b),Hot.related(a,Arrays.asList(a,same,b,b)));
        SavedArticles.save(c,a,Arrays.asList("Một","Hai"));
        SavedArticles.save(c,a,Arrays.asList("Một","Ba"));
        assertEquals(1,SavedArticles.count(c));
        assertEquals(Arrays.asList("Một","Ba"),SavedArticles.loadOffline(c,a.url).paragraphs);
        prefs.articlePosition(a.url,2);
        assertEquals(2,new Prefs(c).articlePosition(a.url));
        prefs.articlePosition(a.url,0);
        assertEquals(0,new Prefs(c).articlePosition(a.url));
        SavedArticles.remove(c,a.url);
        assertNull(SavedArticles.loadOffline(c,a.url));
    }

    @Test public void articleRedirectKeepsTextAndDropsPageFragment() throws Exception {
        String page="https://example.org/news/article";
        assertEquals("https://example.org/news/story%20two",
                Net.articleRedirect(page, "story two#part"));
    }

    @Test public void tableIsReadWithHeaderAndNotRepeated() {
        String html="<table><caption>Bảng mẫu</caption><thead><tr><th>Nơi</th><th>Giờ</th></tr></thead>"
                +"<tbody><tr><td>Huế</td><td>6h</td></tr></tbody></table>";
        assertEquals(Arrays.asList("Bảng: Bảng mẫu","Nơi: Huế, Giờ: 6h."),
                HtmlTableFormatter.formatTable(Jsoup.parse(html).selectFirst("table")));
    }

    private DocBaoActivity settings() {
        Activity host=Robolectric.buildActivity(Activity.class).setup().get();
        DocBaoActivity screen=new DocBaoActivity() { @Override protected boolean settingsOnly(){return true;} };
        screen.attach(host,null,new Intent());
        screen.onCreate(null);
        return screen;
    }
    private TextView find(View view,String key) {
        if (view instanceof TextView && ((TextView)view).getText().toString().contains(key)) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++) {
                TextView r=find(g.getChildAt(i),key);
                if(r!=null) return r;
            }
        }
        return null;
    }
    @Test public void localVoiceAndBulletinSettingsDoNotExposeLegacyProviders() {
        DocBaoActivity screen=settings();
        assertTrue(find(screen.contentView(),"Giọng đọc").performClick());
        assertNull(find(screen.contentView(),"Trang giọng trực tuyến"));
        assertNotNull(find(screen.contentView(),"Quay lại"));
        assertTrue(find(screen.contentView(),"Quay lại").performClick());
        assertTrue(find(screen.contentView(),"Bản tin tự động").performClick());
        assertNotNull(find(screen.contentView(),"Tự tổng hợp bản tin"));
        assertNull(find(screen.contentView(),"Bộ giọng trực tuyến"));
        assertNull(find(screen.contentView(),"Nguồn giọng bản tin"));
    }

    @Test public void launchShortcutsOpenExpectedScreen() {
        new DocBaoPlugin.OpenLawSearch().execute(c,"","");
        assertEquals("vn.docphapluat.LawActivity", PluginHostBridge.lastExtras.getString("docbao.screen"));
        new DocBaoPlugin.OpenFootballScores().execute(c,"","");
        assertEquals(FootballScoresActivity.class.getName(), PluginHostBridge.lastExtras.getString("docbao.screen"));
    }
}
