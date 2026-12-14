package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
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

/** Actual Home tile, its spoken and long-press actions and its dialog. No device or network. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class,LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherNearbyHomeTest {
    private static final String REFRESH = "Làm mới dữ liệu ngay";
    private static final double Y=13.0111, X=107.1811;
    private LauncherWidgets widgets;
    private LauncherActivity launcher;
    private AccessibilityManager manager;
    private SharedPreferences prefs;
    private OnlineWidgetClient client;
    private TextView tile;
    private final AtomicInteger calls = new AtomicInteger();
    private final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    private volatile boolean blockNext;
    private volatile String result="Điểm A";

    @Before public void setup() {
        LauncherDrawerQueryTest fixture = new LauncherDrawerQueryTest();
        fixture.init();
        manager=fixture.host.getSystemService(AccessibilityManager.class);
        Shadows.shadowOf(manager).setEnabled(true);
        prefs=fixture.prefs;
        prefs.edit().putString("screen","#nearby").apply();
        launcher=new LauncherActivity(fixture.host);
        callInstanceMethod(launcher,"setupUi");
        widgets=getField(launcher,"widgets");
        client=getField(widgets,"online");
        client.source=new OnlineWidgetClient.Source() {
            @Override String get(String url) { throw new AssertionError("Unexpected network"); }
            @Override OnlineExtraFetchers.FetchResult nearby(double y, double x) throws Exception {
                calls.incrementAndGet();
                String name=result;
                if (blockNext) {
                    blockNext=false;
                    entered.countDown();
                    if (!release.await(5,TimeUnit.SECONDS)) throw new Exception("timeout");
                }
                if (name == null) throw new NearbyMap.Failure(502);
                String row=name.isEmpty() ? "" : "{\"lat\":"+y+",\"lon\":"+x
                        +",\"tags\":{\"amenity\":\"bank\",\"name\":\""+name+"\"}}";
                return NearbyMap.parse(y,x,"{\"elements\":["+row+"]}");
            }
        };
        client.setCity("Mẫu",Y,X,false);
        List<TextView> cells=getField(launcher,"screenCells");
        for (TextView v:cells) if ("#nearby".equals(v.getTag())) tile=v;
    }

    @After public void close() { release.countDown(); widgets.onDestroy(); }

    private void refresh() {
        AccessibilityNodeInfo node=tile.createAccessibilityNodeInfo();
        for (AccessibilityNodeInfo.AccessibilityAction action:node.getActionList()) {
            if (REFRESH.contentEquals(String.valueOf(action.getLabel()))) {
                assertTrue(tile.performAccessibilityAction(action.getId(),null));
                return;
            }
        }
        fail("Missing Home accessibility action");
    }

    private String speech() {
        String last="";
        for (AccessibilityEvent event:Shadows.shadowOf(manager).getSentAccessibilityEvents()) {
            if (event.getEventType()==AccessibilityEvent.TYPE_ANNOUNCEMENT && !event.getText().isEmpty())
                last=event.getText().get(0).toString();
        }
        return last;
    }
    private String label() { return tile.getText().toString(); }
    private String contents(View v) {
        if (v instanceof TextView) return ((TextView)v).getText().toString();
        StringBuilder text = new StringBuilder();
        if (v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for (int i=0; i<group.getChildCount(); i++) text.append(contents(group.getChildAt(i))).append(' ');
        }
        return text.toString();
    }
    private String detail() {
        return contents(ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView());
    }
    private void await(BooleanSupplier done) throws Exception {
        for (int i=0;i<300;i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Home: "+label()+", last announcement: "+speech()+", requests: "+calls.get());
    }

    @Test public void onlyPlaceAppearsBeforeMissingBusAndSameRowsOpen() throws Exception {
        refresh();
        await(() -> label().contains("Điểm A"));
        assertEquals(label(),speech());
        assertTrue(label().indexOf("Điểm A") < label().indexOf("Chưa thấy trạm"));
        result="Không được tải lại";
        assertTrue(tile.performClick());
        await(() -> detail().contains("Tìm trên Google Maps"));
        assertTrue(detail().contains("Chỉ đường") && detail().contains("Điểm A"));
        assertEquals(1,calls.get());
        result="Điểm B";
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        await(() -> label().contains("Điểm B") && detail().contains("Điểm B"));
        assertEquals(2,calls.get());
    }

    @Test public void staleEmptyIsReplacedWhileWaitingAndDetailJoinsRefresh() throws Exception {
        result="";
        refresh();
        await(() -> label().contains("Bản đồ có thể còn thiếu"));
        callInstanceMethod(launcher,"focusWithPhrase",ClassParameter.from(View.class,tile),
                ClassParameter.from(String.class,"Trang thử"));
        assertTrue(tile.getContentDescription().toString().contains("Bản đồ"));
        blockNext=true;
        result="Điểm mới";
        refresh();
        assertTrue(entered.await(3,TimeUnit.SECONDS));
        assertTrue(label().contains("Đang tải"));
        assertFalse(String.valueOf(tile.createAccessibilityNodeInfo().getContentDescription()).contains("Bản đồ có thể còn thiếu"));
        assertTrue(tile.performClick());
        release.countDown();
        await(() -> label().contains("Điểm mới") && detail().contains("Điểm mới"));
        assertEquals(2,calls.get());
    }

    @Test public void automaticColdLoadJoinsAndExpiredDetailRefetches() throws Exception {
        blockNext=true;
        widgets.refreshOnlineIfPinned(false);
        assertTrue(entered.await(3,TimeUnit.SECONDS));
        assertTrue(tile.performClick());
        release.countDown();
        await(() -> label().contains("Điểm A") && detail().contains("Điểm A"));
        assertEquals(1,calls.get());
        ShadowAlertDialog.getLatestAlertDialog().dismiss();
        prefs.edit().putLong("w_nearby_ts",System.currentTimeMillis()-610000L).apply();
        result="Điểm B";
        assertTrue(tile.performClick());
        await(() -> label().contains("Điểm B") && detail().contains("Điểm B"));
        assertEquals(2,calls.get());
    }

    @Test public void automaticRefreshRepairsPartialAndExpiredCache() throws Exception {
        refresh();
        await(() -> label().contains("Điểm A"));
        prefs.edit().remove("w_nearby_sum").apply();
        result="Điểm B";
        widgets.refreshOnlineIfPinned(false);
        await(() -> label().contains("Điểm B"));
        prefs.edit().putLong("w_nearby_ts",System.currentTimeMillis()-610000L).apply();
        result="Điểm C";
        widgets.refreshOnlineIfPinned(false);
        await(() -> label().contains("Điểm C"));
        assertEquals(3,calls.get());
    }

    @Test public void longPressRefreshAndNoPositionVsNetworkVsGenuineEmpty() throws Exception {
        result=null;
        assertTrue(tile.performLongClick());
        AlertDialog menu=ShadowAlertDialog.getLatestAlertDialog();
        ListView actions=menu.getListView();
        assertEquals(REFRESH,actions.getItemAtPosition(0));
        actions.performItemClick(actions.getAdapter().getView(0,null,actions),0,0);
        menu.dismiss();
        await(() -> label().contains("HTTP 502"));
        assertEquals(label(),speech());
        result="";
        refresh();
        await(() -> label().contains("Bản đồ có thể còn thiếu"));
        assertFalse(label().contains("502"));
        assertTrue(tile.performClick());
        await(() -> detail().contains("Bản đồ có thể còn thiếu"));
        assertEquals(2,calls.get());
        assertFalse(detail().contains("Chỉ đường"));
        ShadowAlertDialog.getLatestAlertDialog().dismiss();
        prefs.edit().remove("w_city_name").apply();
        refresh();
        await(() -> label().contains("Chưa có vị trí"));
        assertEquals(2,calls.get());
    }

    @Test public void changedCitySuppressesLateHomeSpeechAndRows() throws Exception {
        blockNext=true;
        refresh();
        assertTrue(entered.await(3,TimeUnit.SECONDS));
        client.setCity("Khu mới",12.0,105.0,false);
        result="Điểm B";
        refresh();
        await(() -> label().contains("Điểm B"));
        release.countDown();
        assertTrue(tile.performClick());
        await(() -> detail().contains("Điểm B"));
        assertTrue(speech().contains("Điểm B"));
        assertFalse(detail().contains("Điểm A"));
        assertEquals(2,calls.get());
    }
}
