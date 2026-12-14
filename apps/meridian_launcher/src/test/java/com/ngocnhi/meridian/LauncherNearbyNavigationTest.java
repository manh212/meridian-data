package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** UI to Intent, with synthetic coordinates, local map responses and no external activity. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class,LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherNearbyNavigationTest {
    private static final double Y=13.0111, X=107.1811;
    private static final String EMPTY="{\"elements\":[]}";
    private static final String HITS="{\"elements\":["
            +"{\"lat\":13.012,\"lon\":107.181,\"tags\":{\"highway\":\"bus_stop\",\"name\":\"Mẫu A\"}},"
            +"{\"center\":{\"lat\":13.0101,\"lon\":107.182},\"tags\":{\"amenity\":\"bank\",\"name\":\"Mẫu B\"}}]}";
    public static class Host extends LauncherDrawerQueryTest.Host {
        boolean blockAll, blockWeb;
        @Override public void startActivity(Intent i) {
            if (blockAll || (blockWeb && "https".equals(i.getScheme()))) throw new ActivityNotFoundException();
            super.startActivity(i);
        }
    }
    private Host host;
    private LauncherWidgets widgets;
    private OnlineWidgetClient client;
    private AlertDialog dialog;
    private View root;
    private TextView tile;
    private volatile String reply=HITS;
    private volatile int wide;

    @Before public void setup() {
        LauncherDrawerQueryTest fixture = new LauncherDrawerQueryTest();
        fixture.init();
        host=Robolectric.buildActivity(Host.class).setup().get();
        fixture.prefs.edit().putString("screen","#nearby").apply();
        LauncherActivity launcher = new LauncherActivity(host);
        callInstanceMethod(launcher,"setupUi");
        widgets=getField(launcher,"widgets");
        client=getField(widgets,"online");
        client.source=new OnlineWidgetClient.Source() {
            @Override String get(String url) { throw new AssertionError("Unexpected network"); }
            @Override OnlineExtraFetchers.FetchResult nearby(double y, double x) throws Exception {
                return NearbyMap.parse(y,x,reply);
            }
            @Override OnlineExtraFetchers.FetchResult nearbyWide(double y, double x) throws Exception {
                wide++;
                return NearbyMap.parse(y,x,"{\"elements\":["+row(1200,true)+"]}",true);
            }
        };
        client.setCity("Mẫu",Y,X,false);
        List<TextView> cells=getField(launcher,"screenCells");
        for (TextView v:cells) if ("#nearby".equals(v.getTag())) tile=v;
    }

    @After public void close() { widgets.onDestroy(); }

    private void open() throws Exception {
        assertTrue(tile.performClick());
        dialog=ShadowAlertDialog.getLatestAlertDialog();
        root=dialog.getWindow().getDecorView();
        waitFor(() -> find("Mở bản đồ khu vực")!=null);
    }

    private TextView find(String key) { return find(root,key); }
    private TextView find(View v, String key) {
        if (v instanceof TextView && ((TextView)v).getText().toString().contains(key)) return (TextView)v;
        if (v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for (int i=0;i<group.getChildCount();i++) {
                TextView found=find(group.getChildAt(i),key);
                if (found!=null) return found;
            }
        }
        return null;
    }
    private void waitFor(BooleanSupplier done) throws Exception {
        for (int i=0;i<300;i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Timed out waiting for map UI.");
    }

    @Test public void actionableRowsOpenOnlySelectedDestinationOnClick() throws Exception {
        open();
        TextView stop=find("Mẫu A"), bank=find("Mẫu B");
        assertTrue(stop instanceof Button && bank instanceof Button && bank.isFocusable());
        assertTrue(bank.getText().toString().startsWith("Chỉ đường đến"));
        bank.requestFocus();
        bank.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null);
        assertNull(host.last);
        assertTrue(bank.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
        assertEquals(Intent.ACTION_VIEW,host.last.getAction());
        assertEquals("13.0101000,107.1820000",host.last.getData().getQueryParameter("destination"));
        assertNull(host.last.getData().getQueryParameter("origin"));
        assertNull(host.last.getData().getQueryParameter("dir_action"));
        stop.performClick();
        assertEquals("13.0120000,107.1810000",host.last.getData().getQueryParameter("destination"));
        host.blockWeb=true;
        stop.performClick();
        assertEquals("geo:0,0?q=13.0120000%2C107.1810000",host.last.getDataString());
    }

    @Test public void emptyAreaIsNotDestinationAndExpansionIsOptIn() throws Exception {
        reply=EMPTY;
        open();
        assertNotNull(find("Bản đồ có thể còn thiếu"));
        assertNull(find("Chỉ đường"));
        assertEquals(0,wide);
        assertNull(host.last);
        find("Mở bản đồ khu vực").performClick();
        assertEquals("geo:13.010,107.180?z=15",host.last.getDataString());
        String regular=client.getNearbySummary();
        find("Tìm rộng hơn").performClick();
        waitFor(() -> find("Chỉ đường đến")!=null);
        assertEquals(1,wide);
        assertNotNull(find("1200 m"));
        assertEquals(regular,client.getNearbySummary());
        reply=HITS;
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        waitFor(() -> find("Mẫu A")!=null);
        assertNull(find("1200 m"));
    }

    @Test public void noMapAppAndChangedAreaDoNotInventSuccess() throws Exception {
        open();
        host.blockAll=true;
        TextView row=find("Mẫu A");
        row.performClick();
        assertNull(host.last);
        assertNotNull(find("Không mở được bản đồ"));
        host.blockAll=false;
        client.setCity("Khác",12,105,false);
        row.performClick();
        assertNull(host.last);
        assertNotNull(find("Khu vực đã thay đổi"));
        assertNull(find("Chỉ đường"));
    }

    @Test public void pagedRowsAndPreviousClicksNeverLaunchAnotherDestination() throws Exception {
        StringBuilder rows=new StringBuilder();
        for (int i=0;i<12;i++) {
            if (i>0) rows.append(",");
            rows.append(row(10+i*10,true));
        }
        reply="{\"elements\":["+rows+"]}";
        open();
        assertNull(find("(90 m)"));
        find("Xem thêm").performClick();
        TextView previous=find("(90 m)");
        assertNotNull(previous);
        assertNull(host.last);
        reply=EMPTY;
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        waitFor(() -> find("Bản đồ có thể còn thiếu")!=null);
        previous.performClick();
        assertNull(host.last);
    }

    private String row(double meters,boolean bus) {
        return "{\"lat\":"+(Y+Math.toDegrees(meters/6371000))+",\"lon\":"+X+",\"tags\":{"
                +(bus ? "\"highway\":\"bus_stop\"" : "\"amenity\":\"bank\"")+"}}";
    }

    @Test public void filterBeforeRoundingAndDistinguishMissingFromLimited() throws Exception {
        String body="{\"elements\":["+row(499.9,false)+","+row(500.1,false)+","
                +row(649.9,true)+","+row(650.1,true)+","+row(1499.9,true)+","+row(1500.1,true)+"]}";
        NearbyMap.Page page=NearbyMap.parse(Y,X,body).nearby;
        assertEquals(1,page.places.size());
        assertEquals(1,page.stops.size());
        assertEquals(3,NearbyMap.parse(Y,X,body,true).nearby.stops.size());
        assertTrue(NearbyMap.parse(Y,X,"{\"elements\":["+row(800,true)+"]}").nearby.status.contains("bán kính"));
        String capped=String.join(",",java.util.Collections.nCopies(120,row(800,true)));
        assertTrue(NearbyMap.parse(Y,X,"{\"elements\":["+capped+"]}").nearby.status.contains("chưa đầy đủ"));
        assertFalse(NearbyMap.query(Y,X,true).contains("13.0111"));
        assertNotEquals(NearbyMap.query(Y,X),NearbyMap.query(Y,X,true));
    }
}
