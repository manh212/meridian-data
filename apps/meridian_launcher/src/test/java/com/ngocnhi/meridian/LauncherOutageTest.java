package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.SharedPreferences;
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

/** Synthetic locations and replies only. Drive the pinned widget and its actual action menu. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class,LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherOutageTest {
    private LauncherDrawerQueryTest fixture;
    private LauncherActivity launcher;
    private LauncherWidgets widgets;
    private OnlineWidgetClient client;
    private TextView tile;
    private SharedPreferences prefs;
    private final List<String> calls = new CopyOnWriteArrayList<>();

    private static String page(String name,boolean empty) {
        String day = OutageProvince.today();
        return "<h1>⚡ Lịch cắt điện "+name+"</h1>Hôm nay <strong>"+day+"</strong>, "+name+
                (empty ? " chưa ghi nhận lịch cúp điện theo kế hoạch nào." :
                " ghi nhận <strong>3 lịch cúp điện theo kế hoạch</strong>. "+
                "08:00 ngày "+day+" → 11:00 ngày "+day+" Đang cúp điện "+
                "Khu vực điện lực: Điện lực mẫu Địa điểm: Phường mẫu Lý do: Bảo trì");
    }

    private OnlineExtraFetchers.FetchResult load(String slug) {
        calls.add(slug);
        return OutageProvince.parse(slug,page(OutageProvince.NAMES.get(slug),"ha-noi".equals(slug)),
                OutageProvince.today());
    }

    @Before public void setup() {
        fixture = new LauncherDrawerQueryTest();
        fixture.init();
        prefs = fixture.prefs;
        prefs.edit().putString("screen","#outage")
                .putString("w_city_name","Hà Nội").putBoolean("w_use_gps",false)
                .putString("w_outage_sum","Hà Nội cũ").putString("w_outage_det","Hà Nội cũ")
                .putLong("w_outage_ts",System.currentTimeMillis()).commit();
        open();
    }

    private void open() {
        launcher = new LauncherActivity(fixture.host);
        callInstanceMethod(launcher,"setupUi");
        widgets = getField(launcher,"widgets");
        client = getField(widgets,"online");
        client.scheduleLoader = this::load;
        List<TextView> cells = getField(launcher,"screenCells");
        tile = cells.get(0);
        assertEquals("#outage",tile.getTag());
        assertFalse(tile.getText().toString().contains("cũ"));
    }

    @After public void stop() { widgets.onDestroy(); }

    private void choose(String label) {
        List<LauncherActivity.QuickAction> actions = callInstanceMethod(launcher,"actionsForScreenItem",
                ClassParameter.from(String.class,"#outage"));
        for (LauncherActivity.QuickAction a : actions) if (a.label.equals("Chọn tỉnh/thành theo dõi")) {
            a.run.run();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            ListView list = dialog.getListView();
            for (int i=0;i<list.getCount();i++) {
                if (list.getItemAtPosition(i).toString().startsWith(label)) {
                    assertTrue(list.performItemClick(list.getAdapter().getView(i,null,list),i,i));
                    dialog.dismiss();
                    return;
                }
            }
        }
        fail("Missing province action: "+label);
    }

    private void await(BooleanSupplier condition) throws Exception {
        for (int i=0;i<300;i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Stale tile: "+tile.getText()+" calls="+calls);
    }

    @Test public void switchReopenAndRefreshFromActualHomeTile() throws Exception {
        choose("Hà Nội");
        await(() -> tile.getText().toString().contains("chưa ghi nhận"));
        choose("Đà Nẵng");
        assertFalse(tile.getText().toString().contains("Hà Nội"));
        await(() -> tile.getText().toString().contains("3 lịch"));
        assertTrue(tile.getText().toString().contains("Đà Nẵng"));
        assertEquals("Hà Nội",prefs.getString("w_city_name",""));
        assertEquals(Arrays.asList("ha-noi","da-nang"),calls);
        widgets.onDestroy();
        open();
        assertTrue(tile.getText().toString().contains("Đà Nẵng"));
        tile.performClick();
        await(() -> calls.size()==3 && getField(client,"outagePending")==null);
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(Shadows.shadowOf(dialog).getTitle().toString().contains("Đà Nẵng"));
        String body=Shadows.shadowOf(dialog).getMessage().toString();
        assertTrue(body.contains("Phường mẫu") && body.contains("08:00") && body.contains("/da-nang"));
        dialog.dismiss();
        choose("Cần Thơ");
        await(() -> client.getOutageDetail().contains("/can-tho"));
        assertFalse(client.getOutageDetail().contains("Đà Nẵng"));
    }

    @Test public void rememberedGpsAndWeatherDoNotOverrideManualProvince() throws Exception {
        prefs.edit().putString("w_last_gps_place","Hải Châu, Đà Nẵng")
                .putBoolean("w_use_gps",true).apply();
        choose("Tự động theo GPS");
        await(() -> client.getOutageDetail().contains("/da-nang"));
        choose("Khánh Hòa");
        await(() -> client.getOutageDetail().contains("/khanh-hoa"));
        assertTrue(prefs.getBoolean("w_use_gps",false));
        assertEquals("Hải Châu, Đà Nẵng",prefs.getString("w_last_gps_place",""));
        prefs.edit().putString("w_city_name","Vinh, Nghệ An, Việt Nam").putBoolean("w_use_gps",false).apply();
        choose("Theo địa điểm thời tiết");
        await(() -> client.getOutageDetail().contains("/nghe-an"));
        assertEquals(Arrays.asList("da-nang","khanh-hoa","nghe-an"),calls);
    }

    @Test public void lateOldResponseCannotWinAfterSelection() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1),
                done = new CountDownLatch(1);
        client.scheduleLoader = slug -> {
            if (slug.equals("ha-noi")) {
                entered.countDown();release.await(5,TimeUnit.SECONDS);
                done.countDown();
            }
            return load(slug);
        };
        choose("Hà Nội");
        assertTrue(entered.await(3,TimeUnit.SECONDS));
        choose("Đồng Nai");
        await(() -> client.getOutageDetail().contains("/dong-nai"));
        release.countDown();
        assertTrue(done.await(3,TimeUnit.SECONDS));
        ThreadPoolExecutor pool = getField(client,"executor");
        await(() -> pool.getActiveCount()==0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("dong-nai",prefs.getString("w_outage_slug",""));
        assertTrue(tile.getText().toString().contains("Đồng Nai"));
    }

    @Test public void failureAndMissingGpsNeverUseDefaultHanoi() throws Exception {
        choose("Tự động theo GPS");
        await(() -> client.getOutageSummary().contains("chưa xác định"));
        assertTrue(calls.isEmpty());
        client.scheduleLoader = slug -> { throw new java.io.IOException(); };
        choose("Bắc Ninh");
        await(() -> tile.getText().toString().contains("Không tải được"));
        assertFalse(client.getOutageDetail().contains("Hà Nội"));
        widgets.onDestroy();
        open();
        tile.performClick();
        await(() -> client.getOutageDetail().contains("/bac-ninh"));
        assertEquals(Collections.singletonList("bac-ninh"),calls);
    }

    @Test public void followWeatherRejectsMismatchedCacheAndUnsupportedLocation() throws Exception {
        prefs.edit().putString("w_city_name","Vinh, Texas, Hoa Kỳ")
                .putString("w_outage_slug","ha-noi").putString("w_outage_day",OutageProvince.today()).apply();
        assertFalse(client.getOutageSummary().contains("Hà Nội"));
        tile.performClick();
        await(() -> client.getOutageDetail().contains("chưa xác định"));
        assertTrue(calls.isEmpty());
        ShadowAlertDialog.getLatestAlertDialog().dismiss();
        prefs.edit().putString("w_city_name","Vinh, Nghệ An, Việt Nam").apply();
        tile.performClick();
        await(() -> client.getOutageDetail().contains("/nghe-an"));
        assertEquals(Collections.singletonList("nghe-an"),calls);
    }

    @Test public void supportedAliasesAndInvalidSourcePages() {
        assertEquals(34,OutageProvince.NAMES.size());
        for (String[] c : OnlineWidgetClient.VN_CITIES) assertNotNull(c[0],OutageProvince.resolve(c[0]));
        assertEquals("ho-chi-minh",OutageProvince.resolve("TP. Hồ Chí Minh"));
        assertEquals("khanh-hoa",OutageProvince.resolve("Nha Trang, Tỉnh Khánh Hòa, Việt Nam"));
        assertEquals("thua-thien-hue",OutageProvince.resolve("Huế"));
        assertEquals("ninh-binh",OutageProvince.resolve("Nam Định"));
        assertNull(OutageProvince.resolve("Vinh, Texas, Hoa Kỳ"));
        for (String bad : Arrays.asList("<h1>One moment</h1>",page("Hà Nội",true),
                "<h1>Lịch cắt điện Đà Nẵng</h1>12:00",
                page("Đà Nẵng",false).replace(OutageProvince.today(),"01/01/2000"))) {
            try {
                OutageProvince.parse("da-nang",bad,OutageProvince.today());
                fail("Unexpected location, date or blocked page");
            } catch (IllegalStateException expected) {}
        }
    }
}
