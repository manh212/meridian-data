package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Real pinned tile, controls, node labels and asynchronous client. Only synthetic feeds. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class, LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherLotteryTest {
    private LauncherDrawerQueryTest fixture;
    private LauncherActivity home;
    private LauncherWidgets widgets;
    private OnlineWidgetClient client;
    private AlertDialog dialog;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile String failure;
    private volatile boolean reverse;

    static String station(String name, String number) {
        return "[" + name + "]     \nĐB: " + number + "\n1: 01002\n2: 99999\n3: 12345 - 67890\n"
                + "4: 98765 - 12345 - 11111 - 22222 - 33333 - 44444 - 55555\n"
                + "5: 0123\n6: 1234 - 4321 - 4321\n7: 0318: 07\n";
    }

    static String item(String code, int day, String body) {
        return "<item><title>Kết quả</title><description>" + body + "</description>"
                + "<link>https://xskt.com.vn/" + code + "/ngay-" + day + "-5-2020</link>"
                + "<pubDate>15/05/2020</pubDate></item>";
    }

    static String rss(String data) { return "<rss><channel>" + data + "</channel></rss>"; }

    String feed(int index) {
        if (index == 0) return rss(item("xsmb",13,"ĐB: 02345\n1: 01234\n2: 23456 - 12345\n"
                + "3: 00000 - 11111 - 22222 - 33333 - 44444 - 55555\n4: 1234 - 2345 - 3456 - 4567\n"
                + "5: 0123 - 0123 - 0123 - 0123 - 0123 - 0123\n6: 123 - 234 - 345\n7: 00 - 01 - 02 - 03"));
        if (index == 2) return rss(item("xsmt",13,station("Khánh Hòa","011222") + station("Kon Tum","022333")));
        String a = station("Cà Mau","123456"), b = station("Đồng Tháp","009876");
        return rss(item("xsmn",12,station("Tiền Giang","006666"))
                + item("xsmn",13,(reverse ? b+a : a+b) + station("Hồ Chí Minh","003333") + station("Long An","004444")));
    }

    OnlineExtraFetchers.FetchResult response(int index) throws Exception {
        calls.incrementAndGet();
        if ("502".equals(failure)) throw new IllegalStateException("HTTP 502");
        LotteryResults r = LotteryResults.parse(index, "empty".equals(failure) ? rss("") : feed(index));
        return new OnlineExtraFetchers.FetchResult(r.summary(),r.summary(),r);
    }

    @Before public void setup() {
        fixture = new LauncherDrawerQueryTest();
        fixture.init();
        fixture.prefs.edit().putString("screen","#lottery").putInt("w_lot_region",1)
                .putString("w_lot_scope","region:1").putString("w_lot_sum","old flattened numbers").commit();
        home = new LauncherActivity(fixture.host);
        callInstanceMethod(home,"setupUi");
        widgets = getField(home,"widgets");
        client = getField(widgets,"online");
        client.source = new OnlineWidgetClient.Source() {
            @Override OnlineExtraFetchers.FetchResult lottery(int i) throws Exception { return response(i); }
        };
    }

    @After public void stop() { widgets.onDestroy(); }

    private TextView tile() {
        List<TextView> cells = getField(home,"screenCells");
        for (TextView cell : cells) if ("#lottery".equals(cell.getTag())) return cell;
        throw new AssertionError("Tile not found");
    }

    void open() {
        assertTrue(tile().performClick());
        dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private TextView find(View view, String prefix) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView && ((TextView)view).getText().toString().startsWith(prefix)) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup)view;
            for (int i=0;i<parent.getChildCount();i++) {
                TextView t = find(parent.getChildAt(i),prefix);
                if (t != null) return t;
            }
        }
        return null;
    }

    TextView find(String prefix) { return find(dialog.getWindow().getDecorView(),prefix); }

    void click(String label) {
        TextView view = find(label);
        assertNotNull(label, view);
        assertTrue(view.createAccessibilityNodeInfo().isClickable());
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
    }

    private void pick(String label, int index) {
        click(label);
        AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
        ListView list = chooser.getListView();
        assertTrue(list.performItemClick(list.getAdapter().getView(index, null, list),index,index));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    void waitFor(BooleanSupplier ready) throws Exception {
        for (int i=0; i<300; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Timed out, calls=" + calls);
    }

    @Test public void pinnedTileExposesAllStationsAndDistinctAccessiblePrizesWithoutRefetch() throws Exception {
        assertFalse(tile().getText().toString().contains("old flattened"));
        open();
        waitFor(() -> find("Đài Long An") != null);
        assertTrue(tile().getText().toString().contains("4 đài"));
        assertFalse(tile().getText().toString().contains("123456"));
        assertNotNull(find("Nguồn chưa đăng kết quả hôm nay"));
        assertTrue(find("Đài Cà Mau").createAccessibilityNodeInfo().isChecked());
        click("Đài Đồng Tháp");
        assertTrue(find("Đài Đồng Tháp").createAccessibilityNodeInfo().isChecked());
        assertFalse(((RadioButton)find("Đài Cà Mau")).isChecked());
        assertNull(find("Đài Cà Mau,"));
        TextView special = find("Đài Đồng Tháp, 13/05/2020. Giải đặc biệt: 009876");
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,special.getAccessibilityLiveRegion());
        assertTrue(special.createAccessibilityNodeInfo().getContentDescription().toString().endsWith("0 0 9 8 7 6"));
        for (int i=1;i<=8;i++) {
            AccessibilityNodeInfo row = find("Giải "+i+":").createAccessibilityNodeInfo();
            assertTrue(row.isFocusable());
            assertTrue(row.getContentDescription().toString().startsWith("Giải "+i+":"));
        }
        assertEquals("Giải 7: 0 3 1",find("Giải 7: 031").getContentDescription());
        assertEquals("Giải 8: 0 7",find("Giải 8: 07").getContentDescription());
        click("Đài Long An");
        assertNotNull(find("Đài Long An, 13/05/2020. Giải đặc biệt: 004444"));
        pick("Chọn ngày",1);
        assertNotNull(find("Đài Tiền Giang, 12/05/2020. Giải đặc biệt: 006666"));
        assertNull(find("Đài Long An"));
        assertEquals(1,calls.get());
        assertTrue(dialog.isShowing());
    }

    @Test public void refreshedReorderedDrawKeepsStationAndSwitchesToNorth() throws Exception {
        open();
        waitFor(() -> find("Đài Cà Mau") != null);
        click("Đài Đồng Tháp");
        reverse = true;
        click("Làm mới");
        waitFor(() -> calls.get()==2 && find("Đài Đồng Tháp,") != null);
        pick("Chọn miền",0);
        waitFor(() -> find("Miền Bắc, 13/05/2020. Giải đặc biệt: 02345") != null);
        assertNull(find("Đài Đồng Tháp"));
        assertNull(find("Giải 8:"));
        assertNotNull(find("Giải 7: 00 - 01 - 02 - 03"));
        assertEquals(0,fixture.prefs.getInt("w_lot_region",-1));
    }

    @Test public void networkErrorClearsOldRowsAndRetrySeparatesEmptyFromSuccess() throws Exception {
        open();
        waitFor(() -> find("Đài Cà Mau") != null);
        failure = "502";
        click("Làm mới");
        waitFor(() -> find("Không tải được kết quả Miền Nam (HTTP 502)") != null);
        assertNull(find("Giải 7"));
        assertNull(find("Đài Cà Mau"));
        assertNull(client.currentLottery());
        failure = "empty";
        click("Làm mới");
        waitFor(() -> find("Xổ số Miền Nam. Nguồn chưa có kết quả") != null);
        assertNull(find("Giải 7"));
        failure = null;
        click("Làm mới");
        waitFor(() -> find("Đài Cà Mau") != null);
        assertTrue(dialog.isShowing());
        assertEquals(4,calls.get());
    }

    @Test public void delayedResponseForPreviousRegionLosesRace() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1), done = new CountDownLatch(1);
        client.source = new OnlineWidgetClient.Source() {
            @Override OnlineExtraFetchers.FetchResult lottery(int i) throws Exception {
                if (i != 1) return response(i);
                started.countDown();
                release.await(5, TimeUnit.SECONDS);
                try { return response(i); } finally { done.countDown(); }
            }
        };
        open();
        assertTrue(started.await(3,TimeUnit.SECONDS));
        pick("Chọn miền",2);
        waitFor(() -> find("Đài Khánh Hòa") != null);
        click("Đài Kon Tum");
        release.countDown();
        assertTrue(done.await(2,TimeUnit.SECONDS));
        Thread.sleep(60);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(find("Đài Kon Tum, 13/05/2020. Giải đặc biệt: 022333"));
        assertNull(find("Đài Cà Mau"));
        assertTrue(tile().getText().toString().contains("Miền Trung"));
        dialog.dismiss();
        open();
        assertNotNull(find("Đài Kon Tum, 13/05/2020. Giải đặc biệt: 022333"));
        assertEquals(2,calls.get());
    }

    @Test public void refuseWrongRegionInvalidDayIncompleteAndHtmlWithoutInventingNumbers() throws Exception {
        for (String data : new String[]{"<html>error</html>", feed(2), feed(1).replace("13-5-2020","31-2-2020"),
                feed(1).replace("0318: 07","0318: 7"), feed(1).replace("1: 01002","")}) {
            try { LotteryResults.parse(1,data); fail("Unexpected success"); }
            catch (IllegalArgumentException | java.text.ParseException expected) {}
        }
    }
}
