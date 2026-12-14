package com.ngocnhi.meridian;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.widget.EditText;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

/** Synthetic input and enabled-service list; no actual calls, messages or live services. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class, LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherReaderGateTest {
    private static void reader(Activity host, boolean on) {
        String service = "/com.google.android.marvin.talkback.TalkBackService";
        String list = "other.package" + service + ":" + host.getPackageName() + "/.Other";
        if (on) list += ":" + host.getPackageName() + service;
        String key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
        Settings.Secure.putString(host.getContentResolver(), key, list);
        host.getContentResolver().notifyChange(Settings.Secure.getUriFor(key), null);
        assertEquals(on, ReaderAccess.enabled(host));
    }

    public static class Host extends LauncherDrawerQueryTest.Host {
        android.os.ResultReceiver pending;
        @Override public void getLauncherRuntimeState(android.os.ResultReceiver r) { pending = r; }
    }

    @Test public void ordinaryDrawerAndTypedSearchRemainButOffSkipsPanelWidgetsAndMacros() {
        LauncherDrawerQueryTest f = new LauncherDrawerQueryTest();
        f.init();
        Host host = Robolectric.buildActivity(Host.class).setup().get();
        reader(host, false);
        f.prefs.edit().putString("screen","#weather").putBoolean("universal_search",true).commit();
        LauncherDrawerQueryTest.bulk.add(callStaticMethod(LauncherDrawerQueryTest.class, "row",
                ClassParameter.from(String.class,"test.app"), ClassParameter.from(String.class,"Main")));
        LauncherActivity a = new LauncherActivity(host);
        callInstanceMethod(a,"setupUi");
        LauncherWidgets widgets = getField(a,"widgets");
        OnlineWidgetClient online = getField(widgets,"online");
        online.source = new OnlineWidgetClient.Source() {
            @Override String get(String url) { throw new AssertionError("No network expected"); }
        };
        a.onResume();
        callInstanceMethod(a,"openNotifications");
        widgets.onWidgetClick("#weather");
        assertTrue(online.isClosed());
        assertTrue(widgets.getDisplayText("#weather").contains(ReaderAccess.MESSAGE));
        assertEquals("#weather", f.prefs.getString("screen",""));
        assertEquals("[]", new AssistantTools().catalog(host));
        MeridianKeysService keys = new MeridianKeysService(host);
        keys.startRecording("test.app","demo");
        assertFalse(keys.isRecording());
        LauncherActivity.HomeLayout home = getField(a,"home");
        home.listener.onSwipeUp();
        EditText search = getField(a,"search");
        search.setText("test");
        java.util.List<LauncherActivity.AppItem> visible = getField(a, "shown");
        assertEquals(1,visible.size());
        assertEquals("test.app", visible.get(0).packageName);
        search.setText("");
        LauncherDrawerSurface surface = getField(a,"appSurface");
        assertTrue(surface.cells().get(surface.cells().size()-1).performClick());
        assertEquals("test.app", host.last.getComponent().getPackageName());
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(host.pending);
        a.onDestroy();
    }

    @Test public void offDropsInMemoryCountsAndLateSnapshotsButKeepsUserChoice() {
        LauncherDrawerQueryTest f = new LauncherDrawerQueryTest();
        f.init();
        Host host = Robolectric.buildActivity(Host.class).setup().get();
        reader(host, true);
        f.prefs.edit().putBoolean("show_unread_count",true).putString("screen","").commit();
        LauncherActivity a = new LauncherActivity(host);
        callInstanceMethod(a,"setupUi");
        setField(a,"resumed",true);
        callInstanceMethod(a,"requestRuntimeState");
        assertNotNull(host.pending);
        android.os.Bundle counts = new android.os.Bundle();
        counts.putInt("test.app", 4);
        MeridianNotificationService.updateCounts(true, counts);
        assertEquals(4,(int)MeridianNotificationService.counts.get("test.app"));
        LauncherWidgets widgets = getField(a,"widgets");
        OnlineWidgetClient online = getField(widgets,"online");

        MeridianKeysService keys = new MeridianKeysService(host);
        keys.startRecording("test.app","demo");
        assertTrue(keys.isRecording());
        android.app.AlertDialog widget = new LauncherWidgets.WidgetDialog(host).setTitle("Test").show();
        assertTrue(widget.isShowing());
        reader(host, false);
        android.os.Bundle data = new android.os.Bundle();
        data.putBoolean("notifications_ready",true);
        data.putBundle("notification_counts",counts);
        host.pending.send(1,data);
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(widget.isShowing());
        assertFalse(keys.isRecording());
        assertTrue(online.isClosed());
        assertTrue(MeridianNotificationService.counts.isEmpty());
        assertFalse(MeridianNotificationService.connected);
        assertTrue(f.prefs.getBoolean("show_unread_count",false));
        assertFalse(MeridianNotificationService.dismissAll());
        reader(host, true);
        host.pending = null;
        assertFalse(keys.isRecording());
        a.onResume();
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(host.pending);
        a.onDestroy();
    }
}
