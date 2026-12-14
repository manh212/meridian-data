package com.ngocnhi.meridian;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.widget.EditText;
import com.google.android.accessibility.talkback.appstore.MeridianLauncherRuntimeHost;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class, LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherDrawerQueryTest {
    static final String SETTINGS = "vendor.settings";
    static UserHandle PERSONAL;
    static UserHandle WORK;
    static List<ResolveInfo> bulk, scoped, plain;
    static int probes;
    static List<LauncherActivityInfo> personal, work;
    static ResolveInfo settings;
    static boolean unavailable;
    Host host;
    LauncherActivity launcher;
    SharedPreferences prefs;

    public static class Host extends Activity implements MeridianLauncherRuntimeHost {
        Intent last;
        @Override public void startActivity(Intent i) { last = i; }
        public void syncLauncherKeys() {}
        public void getLauncherRuntimeState(ResultReceiver r) {}
        public void recordLauncherAction(String a,String b,ResultReceiver r) {}
        public void playLauncherAction(String a,String b,String c,String d) {}
        public void dismissLauncherNotification(String a) {}
        public void openLauncherSystemPanel(boolean n) {}
    }

    @Implements(className="android.app.ApplicationPackageManager")
    public static class Packages extends org.robolectric.shadows.ShadowApplicationPackageManager {
        @Implementation public List<ResolveInfo> queryIntentActivities(Intent i, int flags) {
            if (!Intent.ACTION_MAIN.equals(i.getAction()) || !i.hasCategory(Intent.CATEGORY_LAUNCHER))
                return Collections.emptyList();
            if (i.getPackage() == null) return flags == 0 && plain != null ? plain : bulk;
            probes++;
            List<ResolveInfo> hits = new ArrayList<>();
            for (ResolveInfo r : scoped) if (i.getPackage().equals(r.activityInfo.packageName)) hits.add(r);
            return hits;
        }
        @Implementation public ResolveInfo resolveActivity(Intent i, int flags) {
            return Settings.ACTION_SETTINGS.equals(i.getAction()) ? settings : null;
        }
    }

    @Implements(UserManager.class)
    public static class Profiles extends org.robolectric.shadows.ShadowUserManager {
        @Implementation public List<UserHandle> getUserProfiles() { return Arrays.asList(PERSONAL, WORK); }
        @Implementation public long getSerialNumberForUser(UserHandle user) { return WORK.equals(user)?42:0; }
    }

    @Implements(LauncherApps.class)
    public static class Activities extends org.robolectric.shadows.ShadowLauncherApps {
        @Implementation public List<LauncherActivityInfo> getActivityList(String pkg, UserHandle user) {
            if (WORK.equals(user) && unavailable) throw new SecurityException();
            return WORK.equals(user) ? work : personal;
        }
    }

    @Implements(LauncherActivityInfo.class)
    public static class Entry {
        String pkg;
        UserHandle user;
        @Implementation public ComponentName getComponentName() { return new ComponentName(pkg,"Main"); }
        @Implementation public UserHandle getUser() { return user; }
        @Implementation public CharSequence getLabel() { return pkg; }
    }

    private static LauncherActivityInfo app(String pkg, UserHandle user) {
        LauncherActivityInfo info=Shadow.newInstanceOf(LauncherActivityInfo.class);
        Entry e=Shadow.extract(info);
        e.pkg=pkg;
        e.user=user;
        return info;
    }

    private static ResolveInfo row(String pkg, String cls) {
        ResolveInfo r = new ResolveInfo(){
            @Override public CharSequence loadLabel(PackageManager pm) {
                if ("broken".equals(pkg)) throw new IllegalStateException();
                return SETTINGS.equals(pkg)?"Cài đặt":pkg;
            }
        };
        r.activityInfo=new ActivityInfo();
        r.activityInfo.packageName=pkg;
        r.activityInfo.name=cls;
        r.activityInfo.exported=true;
        r.activityInfo.applicationInfo=new ApplicationInfo();
        return r;
    }

    @Before public void init() {
        PERSONAL = android.os.Process.myUserHandle();
        WORK = UserHandle.getUserHandleForUid(1000001);
        bulk=new ArrayList<>();
        plain=null;
        probes=0;
        scoped=new ArrayList<>();
        personal=new ArrayList<>();
        work=new ArrayList<>();
        settings=null;
        unavailable=false;
        host=Robolectric.buildActivity(Host.class).setup().get();
        // These existing fixtures exercise enabled-reader widget and action behavior.
        android.provider.Settings.Secure.putString(host.getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                host.getPackageName() + "/com.google.android.marvin.talkback.TalkBackService");
        prefs=host.getSharedPreferences(LauncherActivity.PREFS,0);
        prefs.edit().clear().putBoolean("auto_add_new",false).putBoolean("universal_search",false).commit();
        launcher=new LauncherActivity(host);
    }

    private List<String> swipe() {
        LauncherActivity.HomeLayout home=getField(launcher,"home");
        home.listener.onSwipeUp();
        return visible();
    }

    private List<String> visible() {
        List<LauncherActivity.AppItem> shown=getField(launcher,"shown");
        List<String> keys=new ArrayList<>();
        for (LauncherActivity.AppItem a : shown) if (!a.isSectionHeader) keys.add(a.key);
        return keys;
    }

    @Test public void settingsWithoutLauncherUsesRealSystemActionOnce() {
        settings=row(SETTINGS,"Panel");
        settings.activityInfo.applicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
        callInstanceMethod(launcher,"setupUi");
        assertEquals(Collections.singletonList(SETTINGS+"/Panel"),swipe());
        LauncherDrawerSurface surface=getField(launcher,"appSurface");
        assertTrue(surface.cells().get(surface.cells().size()-1).performClick());
        assertNotNull(host.last);
        assertEquals(Settings.ACTION_SETTINGS,host.last.getAction());
        assertEquals(new ComponentName(SETTINGS,"Panel"),host.last.getComponent());
        bulk.add(row(SETTINGS,"Main"));
        assertEquals(Collections.singletonList(SETTINGS+"/Main"),swipe());
        bulk.clear();
        settings.activityInfo.applicationInfo.flags=0;
        assertTrue(swipe().isEmpty());
    }

    @Test public void homeDockAndOldRowsAreOnlyHintsAndSearchResetsWhenReopened() {
        prefs.edit().putString("screen","home/Main").putString("dock","dock/Main").commit();
        scoped.add(row("home","Main"));
        scoped.add(row("dock","Main"));
        bulk.add(row("other","Main"));
        callInstanceMethod(launcher,"setupUi");
        assertEquals(Arrays.asList("dock/Main","home/Main","other/Main"),swipe());
        EditText search=getField(launcher,"search");
        search.setText("other");
        assertEquals(Collections.singletonList("other/Main"),visible());
        scoped.addAll(bulk);
        bulk.clear();
        bulk.add(row("added","Main"));
        assertEquals(Arrays.asList("added/Main","dock/Main","home/Main","other/Main"),swipe());
        scoped.clear();
        assertEquals(Collections.singletonList("added/Main"),swipe());
    }

    @Test public void oneBadLabelCannotTruncateFollowingAppsAndNonTargetsStayOut() {
        bulk.add(row("broken","Main"));
        bulk.add(null);
        bulk.add(row("good","Main"));
        bulk.add(row("good","Main"));
        bulk.add(row("hidden","Main"));
        bulk.add(row("placeholder","android.app.AppDetailsActivity"));
        ResolveInfo disabled=row("disabled","Main");
        disabled.activityInfo.enabled=false;
        bulk.add(disabled);
        ResolveInfo privateRow=row("internal","Main");
        privateRow.activityInfo.exported=false;
        bulk.add(privateRow);
        prefs.edit().putStringSet("hidden",Collections.singleton("hidden")).commit();
        callInstanceMethod(launcher,"setupUi");
        assertEquals(Arrays.asList("broken/Main","good/Main"),swipe());
        Map<String,LauncherActivity.AppItem> byKey=getField(launcher,"appsByKey");
        assertTrue(byKey.containsKey("hidden/Main"));
        assertEquals("broken",byKey.get("broken/Main").origLabel);
    }

    @Test public void dedupByComponentAndProfileAndNeverReviveAnUnavailableProfile() {
        bulk.add(row("same","Main"));
        personal.add(app("same",PERSONAL));
        work.add(app("same",WORK));
        work.add(app("private",WORK));
        scoped.add(row("private","Main"));
        callInstanceMethod(launcher,"setupUi");
        assertEquals(Arrays.asList("private/Main#u42","same/Main","same/Main#u42"),swipe());
        unavailable=true;
        assertEquals(Collections.singletonList("same/Main"),swipe());
    }

    @Test public void largePartialResultRetriesPlainQueryBeforeBoundedProbes() {
        bulk.add(row("retained","Main"));
        for (int i=0; i<30; i++) bulk.add(row("extra"+i,"Main"));
        callInstanceMethod(launcher,"setupUi");
        plain=new ArrayList<>(bulk);
        bulk.subList(1,bulk.size()).clear();
        assertEquals(31,swipe().size());
        assertEquals(0,probes);
        plain.clear();
        assertEquals(Collections.singletonList("retained/Main"),swipe());
        assertEquals(12,probes);
    }

    @Test public void hiddenSettingsAndHostOnlyAreNotEvidenceForAutoPlacement() {
        settings=row(SETTINGS,"Panel");
        settings.activityInfo.applicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
        bulk.add(row(host.getPackageName(),"com.khiemthi.dienthoai.MainActivity"));
        prefs.edit().putStringSet("hidden",Collections.singleton(SETTINGS)).commit();
        callInstanceMethod(launcher,"setupUi");
        assertTrue(swipe().isEmpty());
        assertFalse((Boolean)getField(launcher,"primaryAppsLoaded"));
        Map<String,LauncherActivity.AppItem> byKey=getField(launcher,"appsByKey");
        assertTrue(byKey.containsKey(SETTINGS+"/Panel"));
        assertEquals(1,byKey.size());
    }

    @Test public void gridWithPluginKeepsSingleVisibleRows() {
        scoped.add(row("inFolder","Main"));
        prefs.edit().putBoolean("grid_mode",true).putString("folders","one")
                .putString("folder_items_one","inFolder/Main").putString("screen","#f:one").commit();
        callInstanceMethod(launcher,"setupUi");
        assertEquals(Collections.singletonList("inFolder/Main"),swipe());
        callInstanceMethod(launcher,"loadApps",ClassParameter.from(Map.class,
                Collections.singletonMap("meridian_phone","Điện thoại Meridian")));
        assertEquals(2,visible().size());
        assertTrue(visible().contains("inFolder/Main"));
        assertTrue(visible().contains(host.getPackageName()+"/com.khiemthi.dienthoai.MainActivity"));
        assertFalse(visible().contains(null));
    }
}
