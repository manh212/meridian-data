package com.audiobook.blind;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class WeatherTest {

    private static final String SUMMARY = "Thời tiết Đà Nẵng: 25°C";
    private static final String LOCATION = "16.0,108.0";
    private static final String REGION = LOCATION + ":Đà Nẵng";
    private Context context;
    private SharedPreferences prefs;
    private long now;

    @Before public void init() {
        context = RuntimeEnvironment.getApplication();
        PluginHostBridge.installed = true;
        prefs = context.getSharedPreferences("meridian_launcher", Context.MODE_PRIVATE);
        now = System.currentTimeMillis();
        prefs.edit().clear().putString("w_weather_summary", SUMMARY)
                .putLong("w_weather_ts", now).putBoolean("w_use_gps", false)
                .putString("w_city_name", "Đà Nẵng").putString("w_city_lat", "16.0")
                .putString("w_city_lon", "108.0").putString("w_weather_scope", "manual:" + REGION)
                .putBoolean("w_city_manual_valid", true).commit();
    }

    private String read() { return Weather.sentenceFromLauncher(context); }

    @Test public void acceptsFreshSelectedManualNotGPS() {
        prefs.edit().putString("w_last_gps_lat", "21.0").putString("w_last_gps_lon", "105.0").commit();
        assertEquals(SUMMARY + ".", read());
        prefs.edit().putString("w_city_lon", "109.0").commit();
        assertEquals("", read());
    }

    @Test public void missingLauncherOrFailedRefreshOmitsForecast() {
        PluginHostBridge.installed = false;
        assertEquals("", read());
        PluginHostBridge.installed = true;
        prefs.edit().remove("w_weather_ts").commit();
        assertEquals("", read());
        prefs.edit().putLong("w_weather_ts", now).putString("w_weather_summary", "Không tải được thời tiết").commit();
        assertEquals("", read());
    }

    @Test public void staleFutureOrMalformedForecastIsIgnored() {
        prefs.edit().putLong("w_weather_ts", now - 31 * 60_000L).commit();
        assertEquals("", read());
        prefs.edit().putLong("w_weather_ts", now + 60_000).commit();
        assertEquals("", read());
        prefs.edit().putString("w_weather_ts", "today").commit();
        assertEquals("", read());
    }

    @Test public void oldLauncherManualRequiresMatchingPlace() {
        prefs.edit().remove("w_weather_scope").remove("w_city_manual_valid").commit();
        assertEquals(SUMMARY + ".", read());
        prefs.edit().putString("w_city_name", "Hà Nội").commit();
        assertEquals("", read());
    }

    @Test public void gpsRequiresMatchingScopeAndRecentRealSample() {
        prefs.edit().putBoolean("w_use_gps", true)
                .putString("w_last_gps_lat", "16.0").putString("w_last_gps_lon", "108.0")
                .putLong("w_last_gps_ts", now).putString("w_weather_scope", "gps:" + LOCATION).commit();
        assertEquals("", read());
        prefs.edit().putLong("w_last_gps_sample_ts", now).commit();
        assertEquals(SUMMARY + ".", read());
        prefs.edit().putString("w_last_gps_lon", "109.0").commit();
        assertEquals("", read());
        long old = now - 4 * 3600_000L;
        prefs.edit().putString("w_last_gps_lon", "108.0").putLong("w_last_gps_ts", old)
                .putLong("w_last_gps_sample_ts", old).commit();
        assertEquals("", read());
        prefs.edit().putLong("w_last_gps_ts", now).commit();
        assertEquals("", read());
    }

    @Test public void noGpsPermissionRequiresExplicitlyLabelledFallback() {
        prefs.edit().putBoolean("w_use_gps", true).commit();
        assertEquals("", read());
        String fallback = "Thời tiết Đà Nẵng (nơi đã chọn, chưa có GPS): 25°C";
        prefs.edit().putString("w_weather_scope", "fallback:" + REGION).putString("w_weather_summary", fallback).commit();
        assertEquals(fallback + ".", read());
        prefs.edit().putString("w_city_lat", "21.0285").putString("w_city_lon", "105.8542")
                .remove("w_city_manual_valid").putString("w_weather_scope", "fallback:21.0285,105.8542:Đà Nẵng").commit();
        assertEquals("", read());
    }

    @Test public void bulletinRechecksSelectionBeforeReusingWeather() {
        Daily.Plan plan = new Daily.Plan();
        plan.context = context;
        assertEquals("", Daily.weatherOf(plan));
        plan.includeWeather = true;
        assertEquals(SUMMARY + ".", Daily.weatherOf(plan));
        prefs.edit().putString("w_city_name", "Huế").commit();
        assertEquals("", Daily.weatherOf(plan));
    }

    @Test public void fallbackStopsOnceGpsArrives() {
        prefs.edit().putBoolean("w_use_gps", true)
                .putString("w_weather_scope", "fallback:" + REGION)
                .putString("w_weather_summary", "Thời tiết Đà Nẵng (nơi đã chọn, chưa có GPS): 25°C")
                .putString("w_last_gps_lat", "15.2").putString("w_last_gps_lon", "105.1")
                .putLong("w_last_gps_ts", now).putLong("w_last_gps_sample_ts", now).commit();
        assertEquals("", read());
    }

    @Test public void dailyAndWeeklyIntrosRevalidateAndOmitStaleForecast() throws Exception {
        Daily.Plan plan = new Daily.Plan();
        plan.now = now;
        plan.context = context;
        plan.includeWeather = true;
        for (String entry : new String[]{"script", "scriptWeek"}) {
            java.lang.reflect.Method method = Daily.class.getDeclaredMethod(entry, Daily.Bulletin.class, Daily.Plan.class);
            method.setAccessible(true);
            prefs.edit().putLong("w_weather_ts", now).commit();
            Daily.Bulletin fresh = new Daily.Bulletin();
            fresh.key = "TEST";
            fresh.title = "Tin";
            method.invoke(null, fresh, plan);
            assertTrue(fresh.scripts.get(0).contains(SUMMARY));
            Daily.Bulletin stale = new Daily.Bulletin();
            stale.key = "TEST";
            stale.title = "Tin";
            prefs.edit().remove("w_weather_ts").commit();
            method.invoke(null, stale, plan);
            assertFalse(stale.scripts.get(0).contains(SUMMARY));
        }
    }

    @Test public void settingsShowFreshSummaryButNotTheWrongCity() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        DocBaoActivity screen = new DocBaoActivity() {
            @Override protected boolean settingsOnly() { return true; }
        };
        screen.attach(activity, null, new Intent());
        screen.onCreate(null);
        find(screen.contentView(), "Bản tin tự động").performClick();
        assertNotNull(find(screen.contentView(), SUMMARY));
        prefs.edit().putString("w_city_name", "Huế").commit();
        find(screen.contentView(), "Quay lại").performClick();
        find(screen.contentView(), "Bản tin tự động").performClick();
        assertNull(find(screen.contentView(), SUMMARY));
    }

    private static View find(View v, String part) {
        if (v instanceof TextView && ((TextView) v).getText().toString().contains(part)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), part);
                if (match != null) return match;
            }
        }
        return null;
    }
}
