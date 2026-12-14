package com.audiobook.blind;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, instrumentedPackages={"com.audiobook.blind"},
        shadows=SummaryActionTest.MockNews.class)
public class SummaryActionTest {
    private static final String BODY = "Toàn văn của bài mẫu để kiểm tra thao tác tóm tắt. ";
    private static volatile int fetches;
    private DocBaoActivity screen;
    private Prefs prefs;
    private ListView list;
    private LinearLayout content;

    @Implements(className="com.audiobook.blind.Net",isInAndroidSdk=false)
    public static class MockNews {
        @Implementation protected static Net.Page article(String url) throws IOException {
            fetches++;
            if (url.endsWith("/error")) throw new IOException("synthetic error");
            return new Net.Page(url, "<article><p>" + BODY.repeat(8) + "</p></article>");
        }
    }

    @Before public void setup() {
        fetches = PluginHostBridge.remoteCalls = PluginHostBridge.localCalls = 0;
        PluginHostBridge.prompt = PluginHostBridge.answer = PluginHostBridge.error = null;
        PluginHostBridge.pending = null;
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        host.getSharedPreferences("docbao", 0).edit().clear().commit();
        prefs = new Prefs(host);
        screen = new DocBaoActivity();
        screen.attach(host, null, new Intent().putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT, ""));
        setField(screen, "loadedOnce", true);
        screen.onCreate(null);
        list = getField(screen, "list");
        content = getField(screen, "content");
    }

    @After public void cleanup() {
        screen.onPause();
        screen.onDestroy();
        PluginHostBridge.pending = null;
    }

    private static Feed.Story story(String url) {
        return new Feed.Story("Tiêu đề mẫu", url, "Tin ngắn khác", 0, "Nguồn mẫu", false);
    }

    private View row(String url) {
        Map<String,Feed.Story> articles = getField(screen, "gathered");
        articles.clear();
        articles.put(url, story(url));
        callInstanceMethod(screen, "showRows");
        shadowOf(Looper.getMainLooper()).idle();
        View v = list.getChildAt(0);
        assertNotNull(v);
        return v;
    }

    private TextView find(View view, String prefix) {
        if (view instanceof TextView && ((TextView)view).getText().toString().startsWith(prefix))
            return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0; i<group.getChildCount(); i++) {
                TextView child = find(group.getChildAt(i), prefix);
                if (child != null) return child;
            }
        }
        return null;
    }

    private int action(View v, String label) {
        int id = 0;
        for (AccessibilityNodeInfo.AccessibilityAction a: v.createAccessibilityNodeInfo().getActionList()) {
            if (label.equals(a.getLabel())) {
                assertEquals(0, id);
                id = a.getId();
            }
        }
        assertNotEquals(label, 0, id);
        return id;
    }

    private AlertDialog activate(View v) {
        assertTrue(v.performAccessibilityAction(action(v, "Tóm tắt"), null));
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static String message(AlertDialog d) {
        return ((TextView)d.findViewById(android.R.id.message)).getText().toString();
    }

    private static void await(BooleanSupplier ready) throws Exception {
        for (int i=0; i<250; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Timeout");
    }

    private void choose(AlertDialog d, boolean online) throws Exception {
        Button button = d.getButton(online ? AlertDialog.BUTTON_NEUTRAL : AlertDialog.BUTTON_POSITIVE);
        await(() -> button.isShown());
        assertTrue(message(d).contains("4.500"));
        assertTrue(button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
    }

    @Test public void coldRowFetchesFullBodyOnlyAndStaysInList() throws Exception {
        View v = row("https://example.org/fresh");
        action(v, "Nghe ngay trong danh sách");
        prefs.continuous(true);
        action(v, "Nghe liên tục từ bài này");
        assertEquals(0, fetches);
        AlertDialog d = activate(v);
        await(() -> d.getButton(AlertDialog.BUTTON_POSITIVE).isShown());
        assertNull(PluginHostBridge.prompt);
        assertEquals(1, fetches);
        choose(d, false);
        await(() -> message(d).contains("Toàn văn"));
        assertEquals(1, PluginHostBridge.localCalls);
        assertEquals(0, PluginHostBridge.remoteCalls);
        assertFalse(PluginHostBridge.prompt.contains("Tin ngắn khác"));
        assertNull(getStaticField(NewsService.class, "pending"));
        d.onBackPressed();
        assertFalse(d.isShowing());
        assertTrue(list.isShown());
        assertTrue(prefs.autoRead());
    }

    @Test public void savedRowUsesSavedTextAndWaitsForExplicitOnline() throws Exception {
        String url = "https://example.org/saved";
        SavedArticles.save(screen, story(url), Collections.singletonList("X".repeat(4499) + "😀" + "Không gửi"));
        callInstanceMethod(screen, "openSavedScreen");
        AlertDialog d = activate(find(content, "Tiêu đề mẫu"));
        await(() -> d.getButton(AlertDialog.BUTTON_NEUTRAL).isShown());
        assertNull(PluginHostBridge.prompt);
        PluginHostBridge.answer = "Ý chính mẫu.";
        choose(d, true);
        await(() -> message(d).equals("Ý chính mẫu."));
        assertEquals(0, fetches);
        assertEquals(1, PluginHostBridge.remoteCalls);
        assertEquals(0, PluginHostBridge.localCalls);
        String sent = PluginHostBridge.prompt;
        assertEquals("X".repeat(4499), sent.substring(sent.indexOf('\n') + 1));
        assertFalse(prefs.online());
    }

    @Test public void articleHasSingleActionOnEachReaderAnchorAndButtonWorks() throws Exception {
        prefs.autoRead(false);
        String url = "https://example.org/article";
        Extract.registerCustom(url, "Bài mẫu", Collections.singletonList(BODY));
        View row = row(url);
        assertTrue(list.performItemClick(row, 0, 0));
        action(find(content, "Tiêu đề mẫu"), "Tóm tắt");
        action(getField(screen,"pPlay"), "Tóm tắt");
        ViewGroup body = (ViewGroup)content.getChildAt(content.getChildCount()-1);
        await(() -> body.getChildCount() > 0 && ((TextView)body.getChildAt(0)).getText().toString().startsWith("Toàn văn"));
        action(body.getChildAt(0), "Tóm tắt");
        Button b = (Button)find(content, "Tóm tắt");
        assertEquals("Tóm tắt", b.getText().toString());
        assertTrue(b.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        choose(dialog, false);
        LinearLayout result = getField(screen,"activeSummaryBox");
        await(() -> !dialog.isShowing() && result.getChildCount() == 1);
        assertTrue(((TextView)result.getChildAt(0)).getText().toString().contains("Toàn văn"));
        assertNull(getStaticField(NewsService.class, "pending"));
        assertFalse(prefs.autoRead());
    }

    @Test public void noProviderAndEmptyResponseAreDistinctNoSilentFallback() throws Exception {
        View v = row("https://example.org/no-provider");
        PluginHostBridge.error = "Dịch vụ chưa có khóa API hoặc địa chỉ hợp lệ. Hãy mở cấu hình dịch vụ.";
        AlertDialog d = activate(v);
        choose(d, true);
        await(() -> message(d).equals(ArticleSummary.SETUP));
        d.dismiss();
        PluginHostBridge.error = null;
        PluginHostBridge.answer = " ";
        AlertDialog again = activate(v);
        choose(again, true);
        await(() -> message(again).equals(ArticleSummary.FAILED));
        assertEquals(2, PluginHostBridge.remoteCalls);
        assertEquals(0, PluginHostBridge.localCalls);
    }

    @Test public void backBeforeOrAfterChoiceSuppressesLateResults() throws Exception {
        View v = row("https://example.org/cancel");
        AlertDialog d = activate(v);
        await(() -> d.getButton(AlertDialog.BUTTON_NEUTRAL).isShown());
        d.onBackPressed();
        assertNull(PluginHostBridge.prompt);
        AlertDialog pending = activate(v);
        choose(pending, true);
        pending.onBackPressed();
        AlertDialog next = activate(v);
        PluginHostBridge.pending.accept("Không được hiện", null);
        await(() -> next.getButton(AlertDialog.BUTTON_NEUTRAL).isShown());
        assertFalse(message(next).contains("Không được hiện"));
        assertEquals(1, PluginHostBridge.remoteCalls);
        screen.onPause();
        assertFalse(next.isShowing());
    }

    @Test public void bulletinSummarySelectsArticleRatherThanOpeningOrPlayingOtherNews() throws Exception {
        prefs.dailyOnline(false);
        Daily.Bulletin bulletin = new Daily.Bulletin();
        bulletin.date = Daily.today(System.currentTimeMillis());
        bulletin.key = Daily.ALL;
        bulletin.title = "Bản tin mẫu";
        bulletin.stories.add(story("https://example.org/error"));
        String url = "https://example.org/second";
        bulletin.stories.add(story(url));
        Extract.registerCustom(url, "Bài thứ hai", Collections.singletonList("Nội dung thứ hai."));
        setField(screen, "opened", bulletin);
        callInstanceMethod(screen, "show", ClassParameter.from(Runnable.class, getField(screen, "bulletinR")));
        AlertDialog d = activate(find(content, "2. Tiêu đề mẫu"));
        choose(d, false);
        await(() -> message(d).contains("Nội dung thứ hai."));
        assertEquals(0, fetches);
        assertNull(getStaticField(NewsService.class, "pending"));
    }

    @Test public void unavailableOrEmptyFullTextNeverSendsHeadline() throws Exception {
        AlertDialog d = activate(row("https://example.org/error"));
        await(() -> message(d).contains("Chưa tải được toàn văn"));
        assertFalse(d.getButton(AlertDialog.BUTTON_NEUTRAL).isShown());
        d.dismiss();
        AlertDialog empty = activate(row("docbao://custom/unavailable"));
        await(() -> message(empty).equals(ArticleSummary.EMPTY));
        assertEquals(1, fetches);
        assertNull(PluginHostBridge.prompt);
    }
}
