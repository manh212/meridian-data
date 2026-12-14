package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class,LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherProvinceTest {
    private LauncherDrawerQueryTest fixture;
    private LauncherActivity launcher;
    private LauncherWidgets widgets;
    private SharedPreferences prefs;
    private OnlineWidgetClient client;
    private volatile String response = "{\"current\":{\"temperature_2m\":25,\"us_aqi\":21}}";

    @Before public void setup() {
        fixture = new LauncherDrawerQueryTest();
        fixture.init();
        prefs = fixture.prefs;
        prefs.edit().putString("screen","#weather,#rain,#aqi,#nearby,#outage")
                .putBoolean("w_use_gps",false).putString("w_city_name","Vũng Tàu")
                .putString("w_city_lat","10.346").putString("w_city_lon","107.0843").commit();
        open();
    }

    private void open() {
        launcher = new LauncherActivity(fixture.host);
        callInstanceMethod(launcher,"setupUi");
        widgets = getField(launcher,"widgets");
        client = getField(widgets,"online");
        client.scheduleLoader = slug -> new OnlineExtraFetchers.FetchResult("schedule:"+slug,"details:"+slug);
        client.source = new OnlineWidgetClient.Source() {
            @Override String get(String url) { return response; }
            @Override OnlineExtraFetchers.FetchResult nearby(double lat,double lon) {
                return new OnlineExtraFetchers.FetchResult("map:"+lat,"detail:"+lat);
            }
        };
    }

    @After public void stop() { widgets.onDestroy(); }

    private static <T extends View> T first(View view, Class<T> type) {
        if (type.isInstance(view)) return type.cast(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                T child = first(group.getChildAt(i),type);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static LauncherDrawerSurface rows(AlertDialog d) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        LauncherDrawerSurface result = first(d.getWindow().getDecorView(),LauncherDrawerSurface.class);
        assertNotNull(result);
        assertTrue("No viewport",result.getHeight()>0);
        return result;
    }

    private AlertDialog menu(String key) {
        List<LauncherActivity.QuickAction> actions = callInstanceMethod(launcher,"actionsForScreenItem",
                ClassParameter.from(String.class,key));
        for (LauncherActivity.QuickAction a : actions) if (a.label.startsWith("Chọn tỉnh/thành")) {
            a.run.run();
            return ShadowAlertDialog.getLatestAlertDialog();
        }
        throw new AssertionError(key);
    }

    static void choose(AlertDialog dialog, String label) {
        for (TextView row : rows(dialog).cells()) if (row.getText().toString().startsWith(label)) {
            assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId(),null));
            assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
            assertFalse(dialog.isShowing());
            return;
        }
        fail(label);
    }

    private void await(BooleanSupplier ok) throws Exception {
        for (int i=0;i<300;i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (ok.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Timed out");
    }

    @Test public void fullOfficialListTraversableByScreenReaderForEveryPicker() {
        List<String> codes=Arrays.asList("91 24 96 92 04 48 66 11 75 82 52 01 42 31 79 46 33 56 12 68 20 15 40 37 25 51 22 44 14 80 19 38 08 86".split(" "));
        assertEquals(34,OutageProvince.NAMES.size());
        for (String key:Arrays.asList("#weather","#rain","#aqi","#nearby","#outage")) {
            AlertDialog dialog=menu(key);
            LauncherDrawerSurface view=rows(dialog);
            assertNull(view.createAccessibilityNodeInfo().getCollectionInfo());
            List<TextView> items=new ArrayList<>();
            for (TextView row:view.cells()) if(row.getTag()!=null) items.add(row);
            assertEquals(34,items.size());
            List<String> names=new ArrayList<>(OutageProvince.NAMES.values());
            for (int j=0;j<68;j++) {
                int i=j<34 ? j : 67-j;
                TextView row=items.get(i);
                assertTrue(row.isAttachedToWindow());
                assertTrue(row.createAccessibilityNodeInfo().isClickable());
                assertEquals(codes.get(i),row.getTag());
                assertTrue(row.getText().toString().startsWith(names.get(i)));
                assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId(),null));
                int y=((View)row.getParent()).getTop()-view.getScrollY();
                assertTrue(y>=0 && y+row.getHeight()<=view.getHeight());
                if (j==33) assertTrue(view.getScrollY()>0);
            }
            dialog.dismiss();
        }
        assertEquals("Vũng Tàu",client.getSelectedCityName());
        assertEquals("107.0843",prefs.getString("w_city_lon",""));
    }

    @Test public void aliasSearchShowsActualPointAndDoesNotSilentlyMove() throws Exception {
        AlertDialog dialog=menu("#rain");
        EditText input=first(dialog.getWindow().getDecorView(),EditText.class);
        input.setText("tinh phu yen");
        assertEquals("Vũng Tàu",client.getSelectedCityName());
        choose(dialog,"Đắk Lắk, điểm Buôn Ma Thuột");
        await(() -> client.getOutageSummary().contains("dak-lak") && client.getNearbySummary().contains("12.6667")
                && client.getWeatherSummary().contains("Buôn Ma Thuột, Đắk Lắk"));
        assertEquals("manual:12.6667,108.05:Buôn Ma Thuột, Đắk Lắk",prefs.getString("w_weather_scope",""));
        widgets.onDestroy();
        open();
        assertEquals("Buôn Ma Thuột, Đắk Lắk",client.getSelectedCityName());
        AlertDialog power=menu("#outage");
        first(power.getWindow().getDecorView(),EditText.class).setText("kien giang");
        choose(power,"An Giang");
        await(() -> client.getOutageSummary().contains("an-giang"));
        choose(menu("#aqi"),"Vĩnh Long");
        await(() -> client.getAqiSummary().contains("Vĩnh Long"));
        assertEquals("an-giang",client.outageMode());
    }

    @Test public void allFormerProvinceNamesMapToCurrentDirectoriesWithoutNetwork() {
        String[] legacy = {"Hà Giang", "Yên Bái", "Bắc Kạn", "Vĩnh Phúc", "Hòa Bình", "Bắc Giang",
                "Thái Bình", "Hải Dương", "Hà Nam", "Nam Định", "Quảng Bình", "Quảng Nam", "Kon Tum",
                "Bình Định", "Phú Yên", "Ninh Thuận", "Đắk Nông", "Bình Thuận", "Bình Dương",
                "Bà Rịa - Vũng Tàu", "Bình Phước", "Long An", "Tiền Giang", "Trà Vinh", "Bến Tre",
                "Kiên Giang", "Hậu Giang", "Sóc Trăng", "Bạc Liêu"};
        String[] expected = {"Tuyên Quang", "Lào Cai", "Thái Nguyên", "Phú Thọ", "Phú Thọ", "Bắc Ninh",
                "Hưng Yên", "Hải Phòng", "Ninh Bình", "Ninh Bình", "Quảng Trị", "Đà Nẵng", "Quảng Ngãi",
                "Gia Lai", "Đắk Lắk", "Khánh Hòa", "Lâm Đồng", "Lâm Đồng", "Hồ Chí Minh",
                "Hồ Chí Minh", "Đồng Nai", "Tây Ninh", "Đồng Tháp", "Vĩnh Long", "Vĩnh Long",
                "An Giang", "Cần Thơ", "Cần Thơ", "Cà Mau"};
        for (int i=0;i<legacy.length;i++) {
            String slug = OutageProvince.resolve(legacy[i]);
            assertEquals(legacy[i],expected[i],OutageProvince.NAMES.get(slug));
            assertTrue(OutageProvince.matches(slug,OnlineExtraFetchers.fold(legacy[i])));
        }
        assertEquals("thua-thien-hue", OutageProvince.resolve("Thừa Thiên Huế"));
    }

    @Test public void noInventedWeatherRainOrAqiWhenFieldsMissing() throws Exception {
        choose(menu("#rain"),"Vĩnh Long");
        await(() -> client.getRainSummary().contains("Chưa đủ") && client.getAqiSummary().contains("AQI 21"));
        assertFalse(client.getRainSummary().contains("0%"));
        assertFalse(client.getWeatherSummary().contains("Trời quang"));
        assertFalse(client.getAqiSummary().contains("PM10"));
        response = "{\"current\":{\"temperature_2m\":null,\"us_aqi\":null}}";
        choose(menu("#weather"),"Cao Bằng");
        await(() -> client.getAqiSummary().contains("Không tải được") && client.getWeatherSummary().contains("Không tải được"));
        assertFalse(client.getWeatherSummary().contains("0°C"));
        assertFalse(client.getAqiSummary().contains("-1"));
    }
}
