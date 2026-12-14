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
        fetches = PluginHostBridge.speechCalls = PluginHostBridge.remoteCalls = PluginHostBridge.localCalls = 0;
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

    private AlertDialog selectSummary(View source) {
        android.view.accessibility.AccessibilityManager manager=
                screen.getSystemService(android.view.accessibility.AccessibilityManager.class);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        Button button = getField(screen, "readerOptions");
        if (source == button) assertTrue(button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        else assertTrue(source.performAccessibilityAction(action(source, "Tùy chọn khác"), null));
        AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
        shadowOf(Looper.getMainLooper()).idle();
        ListView choices = menu.getListView();
        assertEquals(3, choices.getCount());
        assertEquals("Tóm tắt", choices.getItemAtPosition(0));
        assertTrue(choices.getChildAt(0).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(menu.isShowing());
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

    private AlertDialog result(AlertDialog original) throws Exception {
        await(() -> !original.isShowing() && ShadowAlertDialog.getLatestAlertDialog() != original);
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(d.isShowing());
        assertNotNull(find(d.getWindow().getDecorView(), "Tóm tắt"));
        TextView text = d.findViewById(android.R.id.message);
        assertTrue(text.isTextSelectable());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, text.getAccessibilityLiveRegion());
        assertEquals(text.getText().toString(), text.createAccessibilityNodeInfo().getText().toString());
        Button close = d.getButton(AlertDialog.BUTTON_POSITIVE);
        assertTrue(close.isShown());
        assertTrue(close.createAccessibilityNodeInfo().isClickable());
        assertEquals("Đóng", close.getText().toString());
        for (int key : new int[]{AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button unused = d.getButton(key);
            assertTrue(unused == null || !unused.isShown());
        }
        assertEquals(0, PluginHostBridge.speechCalls);
        return d;
    }

    private void dismissResult(AlertDialog result) throws Exception {
        assertTrue(result.getButton(AlertDialog.BUTTON_POSITIVE)
                .performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        await(() -> !result.isShowing() && getField(screen,"summaryDialog") == null);
        assertEquals(0, PluginHostBridge.speechCalls);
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
        AlertDialog output = result(d);
        assertTrue(message(output).contains("Toàn văn"));
        assertEquals(1, PluginHostBridge.localCalls);
        assertEquals(0, PluginHostBridge.remoteCalls);
        assertFalse(PluginHostBridge.prompt.contains("Tin ngắn khác"));
        assertNull(getStaticField(NewsService.class, "pending"));
        output.onBackPressed();
        assertFalse(output.isShowing());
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
        AlertDialog output = result(d);
        assertEquals("Ý chính mẫu.", message(output));
        dismissResult(output);
        assertEquals(0, fetches);
        assertEquals(1, PluginHostBridge.remoteCalls);
        assertEquals(0, PluginHostBridge.localCalls);
        String sent = PluginHostBridge.prompt;
        assertEquals("X".repeat(4499), sent.substring(sent.indexOf('\n') + 1));
        assertFalse(prefs.online());
    }

    @Test public void articleOverflowOwnsSummaryAndReceivesFocusAfterResult() throws Exception {
        prefs.autoRead(false);
        String url = "https://example.org/article";
        Extract.registerCustom(url, "Bài mẫu", Collections.singletonList(BODY));
        View row = row(url);
        assertTrue(list.performItemClick(row, 0, 0));
        action(find(content, "Tiêu đề mẫu"), "Tùy chọn khác");
        assertNull(find(content, "Tóm tắt"));
        ViewGroup body = (ViewGroup)content.getChildAt(content.getChildCount()-1);
        await(() -> body.getChildCount() > 0 && ((TextView)body.getChildAt(0)).getText().toString().startsWith("Toàn văn"));
        action(body.getChildAt(0), "Tùy chọn khác");
        Button b = (Button)find(getField(screen, "top"), "Tùy chọn khác");
        assertEquals("Tùy chọn khác", b.getText().toString());
        int before = content.getChildCount();
        android.view.accessibility.AccessibilityManager manager = screen.getSystemService(android.view.accessibility.AccessibilityManager.class);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        final boolean[] focus = {false};
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View host, int action, android.os.Bundle arguments) {
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) focus[0] = true;
                return super.performAccessibilityAction(host, action, arguments);
            }
        });
        AlertDialog dialog = selectSummary(b);
        assertEquals(0, PluginHostBridge.remoteCalls);
        assertNull(PluginHostBridge.prompt);
        choose(dialog, false);
        assertEquals(0, PluginHostBridge.remoteCalls);
        AlertDialog output = result(dialog);
        assertTrue(message(output).contains("Toàn văn"));
        assertEquals(before, content.getChildCount());
        assertNull(find(content, "• "));
        dismissResult(output);
        await(() -> focus[0]);
        assertSame(b, find(getField(screen, "top"), "Tùy chọn khác"));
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
        AlertDialog output = result(d);
        assertTrue(message(output).contains("Nội dung thứ hai."));
        dismissResult(output);
        assertEquals(0, fetches);
        assertNull(getStaticField(NewsService.class, "pending"));
    }

    @Test public void longResultAtLargestFontStaysSelectableBackDismissesOnlyResult() throws Exception {
        prefs.textSize(34);
        prefs.autoRead(false);
        String url = "https://example.org/large";
        Extract.registerCustom(url, "Bài mẫu", Collections.singletonList(BODY));
        View v = row(url);
        assertTrue(list.performItemClick(v, 0, 0));
        String answer = "Dòng tóm tắt.\n".repeat(60) + "Hết.";
        PluginHostBridge.answer = answer;
        AlertDialog d = selectSummary(find(content,"Tiêu đề mẫu"));
        assertNull(PluginHostBridge.prompt);
        choose(d, true);
        AlertDialog output = result(d);
        assertEquals(answer, message(output));
        TextView full = output.findViewById(android.R.id.message);
        assertNull(full.getEllipsize());
        assertTrue(full.getMaxLines() > 60);
        View parent = (View)full.getParent();
        while (!(parent instanceof ScrollView) && parent.getParent() instanceof View)
            parent = (View)parent.getParent();
        assertTrue(parent instanceof ScrollView);
        assertTrue(((ScrollView)parent).canScrollVertically(1));
        screen.onBackPressed();
        assertFalse(output.isShowing());
        assertNotNull(find(content,"Tiêu đề mẫu"));
        assertEquals(1, PluginHostBridge.remoteCalls);
        assertEquals(0, PluginHostBridge.speechCalls);
    }

    @Test public void cancelButtonAndChangedArticleRejectLateCompletion() throws Exception {
        prefs.autoRead(false);
        String url = "https://example.org/original", second = "https://example.org/other";
        Extract.registerCustom(url, "Bài mẫu", Collections.singletonList(BODY));
        Extract.registerCustom(second, "Khác", Collections.singletonList("Bài khác."));
        View v = row(url);
        assertTrue(list.performItemClick(v, 0, 0));
        AlertDialog d = selectSummary(getField(screen,"readerOptions"));
        choose(d, true);
        assertTrue(message(d).contains("Đang tóm tắt"));
        assertTrue(d.getButton(AlertDialog.BUTTON_NEGATIVE).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        PluginHostBridge.pending.accept("Đã hủy", null);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(d, ShadowAlertDialog.getLatestAlertDialog());
        assertFalse(d.isShowing());

        await(() -> find(content,"Toàn văn") != null);
        AlertDialog again = selectSummary(find(content,"Toàn văn"));
        choose(again, true);
        callInstanceMethod(screen, "openArticle", ClassParameter.from(java.util.List.class, Collections.singletonList(story(second))),
                ClassParameter.from(int.class, 0));
        PluginHostBridge.pending.accept("Kết quả cũ", null);
        await(() -> find(content,"Bài khác.") != null);
        assertSame(again, ShadowAlertDialog.getLatestAlertDialog());
        assertFalse(again.isShowing());
        assertEquals(0, PluginHostBridge.speechCalls);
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
