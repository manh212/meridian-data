package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.Looper;
import android.widget.ListView;
import android.widget.TextView;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Real Launcher tiles, menus, callbacks and persisted preferences; no external requests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class,LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherLocationTest {
    private LauncherDrawerQueryTest fixture;
    private LauncherActivity launcher;
    private LauncherWidgets widgets;
    private OnlineWidgetClient client;
    private SharedPreferences prefs;
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private volatile boolean offline;
    private final OnlineWidgetClient.Source network = new OnlineWidgetClient.Source() {
        @Override String get(String url) throws Exception {
            calls.add(url);
            if (offline) throw new Exception();
            if (url.contains("geocoding-api")) return "{\"results\":[{\"name\":\"invalid\"},{\"name\":\"Test City\",\"latitude\":12,\"longitude\":102}]}";
            if (url.contains("nominatim")) return "{\"display_name\":\"A street\"}";
            return "{\"current\":{\"temperature_2m\":25,\"us_aqi\":32}}";
        }
        @Override String extra(double lat, double lon) { return ""; }
        @Override OnlineExtraFetchers.FetchResult nearby(double lat, double lon) throws Exception {
            calls.add("bus:"+lat+":"+lon);
            if (offline) throw new Exception();
            return new OnlineExtraFetchers.FetchResult("stop "+lat,"detail "+lat);
        }
        @Override OnlineExtraFetchers.FetchResult lottery(int i) throws Exception {
            calls.add("lot:"+i);
            if (offline) throw new Exception();
            return new OnlineExtraFetchers.FetchResult("region "+i,"prize "+i);
        }
    };

    @Before public void setup() {
        fixture = new LauncherDrawerQueryTest();
        fixture.init();
        prefs = fixture.prefs;
        prefs.edit().putString("screen","#nearby,#weather,#rain,#aqi,#lottery,#address").commit();
        open();
    }

    private void open() {
        launcher = new LauncherActivity(fixture.host);
        callInstanceMethod(launcher,"setupUi");
        widgets = getField(launcher,"widgets");
        client = getField(widgets,"online");
        client.source = network;
    }

    private TextView tile(String key) {
        List<TextView> cells = getField(launcher,"screenCells");
        for (TextView tv : cells) if (key.equals(tv.getTag())) return tv;
        throw new AssertionError("Missing tile "+key);
    }

    @After public void stop() { widgets.onDestroy(); }

    private void choose(String widget, String label) {
        List<LauncherActivity.QuickAction> actions = callInstanceMethod(launcher,"actionsForScreenItem",
                ClassParameter.from(String.class,widget));
        for (LauncherActivity.QuickAction a : actions) if (a.label.startsWith(widget.equals("#lottery") ?
                "Chọn miền" : "Chọn tỉnh/thành hoặc dùng GPS")) {
            a.run.run();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            if (!widget.equals("#lottery")) {
                LauncherProvinceTest.choose(dialog,label);
                return;
            }
            ListView list = dialog.getListView();
            for (int i=0;i<list.getCount();i++) {
                if (list.getItemAtPosition(i).toString().startsWith(label)) {
                    assertTrue(list.performItemClick(list.getAdapter().getView(i,null,list),i,i));
                    dialog.dismiss();
                    return;
                }
            }
        }
        fail("Action not found: "+label);
    }

    private void await(BooleanSupplier condition) throws Exception {
        for (int i=0;i<300;i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Unexpected response: "+prefs.getAll()+" requests="+calls);
    }

    @Test public void pinnedCitySwitchReopenAndDialogFollowSelection() throws Exception {
        choose("#weather","Hà Nội");
        await(() -> client.getNearbyDetail().contains("21.0285"));
        choose("#nearby","Đà Nẵng");
        for (String key : Arrays.asList("#weather","#rain","#aqi","#nearby"))
            assertFalse(widgets.getDisplayText(key).contains("Hà Nội"));
        await(() -> tile("#nearby").getText().toString().contains("16.0544")
                && client.getRainDetail().contains("Đà Nẵng") && client.getAqiSummary().contains("Đà Nẵng"));
        assertTrue(calls.contains("bus:16.0544:108.2022"));
        assertTrue(calls.stream().anyMatch(s -> s.contains("forecast?latitude=16.0544&longitude=108.2022")));
        assertTrue(calls.stream().anyMatch(s -> s.contains("air-quality?latitude=16.0544&longitude=108.2022")));
        widgets.onDestroy();
        open();
        assertTrue(client.getWeatherSummary().contains("Đà Nẵng"));
        assertTrue(tile("#nearby").getText().toString().contains("Đà Nẵng"));
        tile("#nearby").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        await(() -> nearbyText(dialog.getWindow().getDecorView()).contains("detail 16.0544"));
        dialog.dismiss();
    }

    @Test public void noLocationDoesNotFetchHanoiEvenAfterOldGpsToggle() throws Exception {
        prefs.edit().putBoolean("w_use_gps",true).putString("w_city_name","Đà Nẵng")
                .putString("w_city_lat","21.0285").putString("w_city_lon","105.8542")
                .putString("w_weather_summary","stale").putString("w_nearby_sum","stale").apply();
        assertFalse(client.getWeatherSummary().contains("stale"));
        tile("#nearby").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        await(() -> nearbyText(dialog.getWindow().getDecorView()).contains("Chưa có vị trí"));
        assertTrue(calls.isEmpty());
        dialog.dismiss();
    }

    @Test public void pendingGpsKeepsManualCoordinatesAndLabelsFallback() throws Exception {
        choose("#weather","Đà Nẵng");
        choose("#weather","Tự động theo GPS");
        await(() -> client.getWeatherSummary().contains("chưa có GPS") && client.getNearbySummary().contains("16.0544"));
        assertEquals("16.0544",prefs.getString("w_city_lat",""));
        assertTrue(prefs.getBoolean("w_use_gps",false));
        assertFalse(calls.toString().contains("21.0285"));
        assertEquals("fallback:16.0544,108.2022:Đà Nẵng",prefs.getString("w_weather_scope",""));
    }

    @Test public void failedChangeNeverReusesOtherRegion() throws Exception {
        choose("#weather","Hà Nội");
        choose("#lottery","Miền Bắc");
        await(() -> client.getNearbyDetail().contains("21.0285") && client.getLotteryDetail().contains("prize 0"));
        offline = true;
        choose("#lottery","Miền Nam");
        choose("#weather","Đà Nẵng");
        await(() -> client.getLotterySummary().contains("Không tải được") && client.getWeatherSummary().contains("Không tải được")
                && client.getAqiSummary().contains("Không tải được") && client.getNearbySummary().contains("Không tải được"));
        assertTrue(client.getLotteryDetail().contains("Miền Nam"));
        assertFalse(client.getLotteryDetail().contains("prize 0"));
        assertFalse(client.getNearbyDetail().contains("21.0285"));
        assertFalse(client.getRainDetail().contains("Hà Nội"));
        assertEquals(0,prefs.getLong("w_weather_ts",0));
        widgets.onDestroy();
        open();
        assertEquals(1,prefs.getInt("w_lot_region",0));
        offline = false;
        client.refreshLottery(false,k -> {});
        await(() -> client.getLotteryDetail().contains("prize 1"));
    }

    private void sample(double lat, long time) {
        Location l = new Location("synthetic");
        l.setLatitude(lat); l.setLongitude(105); l.setTime(time);
        WidgetLocation.remember(prefs,l);
    }

    @Test public void fixAgeIsRealAndAddressIgnoresSelectedWeatherCity() throws Exception {
        long time = System.currentTimeMillis()-86400000L;
        prefs.edit().putString("w_last_gps_lat","11").putString("w_last_gps_lon","103")
                .putLong("w_last_gps_ts",System.currentTimeMillis()).apply();
        assertTrue(WidgetLocation.saved(prefs).label().contains("chưa rõ"));
        sample(14,time);
        sample(16,time-1);
        assertEquals(time,prefs.getLong("w_last_gps_ts",0));
        assertEquals(time,prefs.getLong("w_last_gps_sample_ts",0));
        choose("#weather","Đà Nẵng");
        client.refreshAddress(true, k -> {});
        await(() -> client.getAddressSummary().contains("A street"));
        assertTrue(client.getAddressSummary().contains("ghi nhận lúc"));
        assertTrue(calls.stream().anyMatch(s -> s.contains("lat=14.000000")));
        sample(15,time+1000);
        assertFalse(client.getAddressSummary().contains("A street"));
        client.refreshAddress(false, k -> {});
        await(() -> calls.stream().anyMatch(s -> s.contains("lat=15.000000")));
        assertEquals("Đà Nẵng",client.getSelectedCityName());
    }

    @Test public void positionChangesWithinTtlInvalidateCache() throws Exception {
        long time = System.currentTimeMillis()-120000L;
        sample(11,time);
        client.refreshNearby(false,k -> {});
        await(() -> tile("#nearby")!=null && client.getNearbySummary().contains("stop 11"));
        await(() -> ((Map<?,?>)getField(client,"requests")).isEmpty());
        sample(12,time+10);
        client.refreshNearby(false,k -> {});
        await(() -> client.getNearbySummary().contains("stop 12"));
        assertEquals("gps:12.0,105.0",prefs.getString("w_nearby_scope",""));
    }

    @Test public void oldResponseAfterNewCityMustNotWin() throws Exception {
        CountDownLatch started = new CountDownLatch(1), finish = new CountDownLatch(1), done = new CountDownLatch(1);
        client.source = new OnlineWidgetClient.Source() {
            @Override OnlineExtraFetchers.FetchResult nearby(double lat,double lon) throws Exception {
                if (lat > 20) {
                    started.countDown(); finish.await(5, TimeUnit.SECONDS); done.countDown();
                }
                return network.nearby(lat,lon);
            }
        };
        client.setCity("Hà Nội",21.0285,105.8542,false);
        client.refreshNearby(true,k -> fail("late stale callback"));
        assertTrue(started.await(3,TimeUnit.SECONDS));
        client.setCity("Đà Nẵng",16.0544,108.2022,false);
        client.refreshNearby(true,k -> {});
        await(() -> client.getNearbySummary().contains("16.0544"));
        finish.countDown();
        assertTrue(done.await(2,TimeUnit.SECONDS));
        await(() -> calls.size()==2);
        assertFalse(client.getNearbyDetail().contains("21.0285"));
    }

    @Test public void newFixDuringLoadReissuesForCorrectPlace() throws Exception {
        long time = System.currentTimeMillis()-90000L;
        sample(11,time);
        client.source = new OnlineWidgetClient.Source() {
            @Override OnlineExtraFetchers.FetchResult nearby(double lat, double lon) throws Exception {
                if (lat == 11) sample(12,time+1);
                return network.nearby(lat,lon);
            }
        };
        tile("#nearby").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        await(() -> nearbyText(dialog.getWindow().getDecorView()).contains("detail 12.0"));
        assertEquals(Arrays.asList("bus:11.0:105.0","bus:12.0:105.0"),calls);
        dialog.dismiss();
    }

    @Test public void followedPowerScheduleReloadsButManualPowerRemainsIndependent() throws Exception {
        widgets.onDestroy();
        prefs.edit().putString("screen","#weather,#outage").commit();
        open();
        client.scheduleLoader = slug -> new OnlineExtraFetchers.FetchResult("schedule:"+slug,"details:"+slug);
        choose("#weather","Đà Nẵng");
        await(() -> tile("#outage").getText().toString().contains("schedule:da-nang"));
        client.selectOutage("ha-noi");
        client.refreshOutage(true,k -> {});
        await(() -> client.getOutageSummary().equals("schedule:ha-noi"));
        choose("#weather","Cần Thơ");
        await(() -> client.getWeatherSummary().contains("Cần Thơ"));
        assertEquals("schedule:ha-noi",client.getOutageSummary());
    }

    @Test public void gpsDoesNotEraseLegitimatePreUpgradeHanoiSelection() throws Exception {
        prefs.edit().putString("w_city_name","Hà Nội").putString("w_city_lat","21.0285")
                .putString("w_city_lon","105.8542").putBoolean("w_use_gps",false).apply();
        choose("#weather","Tự động theo GPS");
        await(() -> client.getWeatherSummary().contains("Hà Nội (nơi đã chọn, chưa có GPS)"));
        sample(12,System.currentTimeMillis()-1000);
        client.refreshWeather(true,k -> {});
        await(() -> prefs.getString("w_weather_scope","").equals("gps:12.0,105.0"));
        assertFalse(client.getWeatherSummary().contains("Hà Nội"));
        assertEquals("Hà Nội",client.getSelectedCityName());
    }

    @Test public void searchRejectsMalformedCoordinates() throws Exception {
        List<String[]> results = new ArrayList<>();
        client.searchCity("synthetic",results::addAll);
        await(() -> !results.isEmpty());
        assertEquals(1,results.size());
        assertArrayEquals(new String[]{"Test City","12.0","102.0"},results.get(0));
    }

    @Test public void failingProviderRetriesOnceWithSameRoundedTileAndRendersBus() throws Exception {
        client.setCity("Mẫu",21.0242,105.8576,false);
        List<String> queries = new CopyOnWriteArrayList<>();
        client.source = new OnlineWidgetClient.Source() {
            @Override OnlineExtraFetchers.FetchResult nearby(double y, double x) throws Exception {
                return NearbyMap.fetch(y,x,(url,q,timeout) -> {
                    queries.add(q);
                    if (url.contains("overpass-api.de")) throw new NearbyMap.Failure(502);
                    return "{\"elements\":[{\"lat\":21.0243,\"lon\":105.8576,\"tags\":{\"amenity\":\"atm\"}},"
                            +"{\"center\":{\"lat\":21.0299,\"lon\":105.8576},\"tags\":{\"bus\":\"yes\",\"public_transport\":\"platform\",\"name\":\"A1\"}},"
                            +"{\"lat\":21.0302,\"lon\":105.8576,\"tags\":{\"highway\":\"bus_stop\",\"name\":\"Out\"}}]}";
                });
            }
        };
        tile("#nearby").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        await(() -> nearbyText(dialog.getWindow().getDecorView()).contains("A1"));
        assertEquals(2,queries.size());
        assertEquals(queries.get(0),queries.get(1));
        assertFalse(queries.get(0).contains("21.0242") || queries.get(0).contains("105.8576"));
        assertTrue(queries.get(0).contains("21.0154,105.8497,21.0346,105.8703"));
        assertTrue(client.getNearbySummary().contains("Trạm xe buýt A1"));
        assertTrue(client.getNearbySummary().contains("ATM"));
        assertFalse(client.getNearbyDetail().contains("Out"));
        dialog.dismiss();
    }

    @Test public void serverErrorsAreNotEmptyResultsOrCachedSuccesses() throws Exception {
        client.setCity("Mẫu",21.0242,105.8576,false);
        client.source = new OnlineWidgetClient.Source() {
            @Override OnlineExtraFetchers.FetchResult nearby(double y, double x) throws Exception {
                return NearbyMap.fetch(y,x,(url,q,timeout) -> {
                    calls.add(url);
                    throw new NearbyMap.Failure(502);
                });
            }
        };
        tile("#nearby").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        await(() -> nearbyText(dialog.getWindow().getDecorView()).contains("HTTP 502"));
        assertEquals(2,calls.size());
        assertFalse(prefs.contains("w_nearby_ts"));
        assertFalse(client.getNearbySummary().contains("Chưa thấy"));
        dialog.dismiss();
    }

    @Test public void rejectPartialAndMalformedButDoNotRetryEmptyOrDenied() throws Exception {
        for (String bad : Arrays.asList("{}", "<html>error</html>", "{\"elements\":[{\"tags\":{}}]}",
                "{\"elements\":[],\"remark\":\"runtime error: timed out\"}")) {
            try { NearbyMap.parse(21,105,bad); fail(); }
            catch (NearbyMap.Failure expected) { assertEquals(0,expected.code); }
        }
        for (int code : Arrays.asList(403,429)) {
            calls.clear();
            try {
                NearbyMap.fetch(21,105,(url,q,t) -> { calls.add(url); throw new NearbyMap.Failure(code); });
                fail();
            } catch (NearbyMap.Failure expected) { assertEquals(code,expected.code); }
            assertEquals(1,calls.size());
        }
        calls.clear();
        assertTrue(NearbyMap.fetch(21,105,(url,q,t) -> { calls.add(url); return "{\"elements\":[]}"; })
                .summary.contains("Chưa thấy"));
        assertEquals(1,calls.size());
    }

    private String nearbyText(android.view.View v) {
        if (v instanceof TextView) return ((TextView)v).getText().toString();
        StringBuilder text = new StringBuilder();
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup)v;
            for (int i=0; i<group.getChildCount(); i++) text.append(nearbyText(group.getChildAt(i))).append(' ');
        }
        return text.toString();
    }
}
