package com.ngocnhi.meridian;

import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.View;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class, LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherRestoreDockTest {
    private final LauncherDrawerQueryTest fixture = new LauncherDrawerQueryTest();
    private SharedPreferences prefs;
    private LauncherActivity launcher;

    @Before public void init() {
        fixture.init();
        launcher = fixture.launcher;
        prefs = fixture.prefs;
        prefs.edit().putString("screen","").putString("dock","").commit();
        for (String name : Arrays.asList("a","b","c","d","e","f")) {
            ResolveInfo r = new ResolveInfo() {
                @Override public CharSequence loadLabel(PackageManager pm) { return name; }
            };
            r.activityInfo = new ActivityInfo();
            r.activityInfo.name = "Main";
            r.activityInfo.packageName = name;
            r.activityInfo.applicationInfo = new ApplicationInfo();
            r.activityInfo.enabled = r.activityInfo.exported = r.activityInfo.applicationInfo.enabled = true;
            LauncherDrawerQueryTest.bulk.add(r);
        }
    }

    private void start() { callInstanceMethod(launcher,"setupUi"); }

    private void place(String key, Object slot) throws Exception {
        Method method = LauncherActivity.class.getDeclaredMethod("assistantCommand",String.class,JSONObject.class);
        method.setAccessible(true);
        try {
            method.invoke(launcher,"place",new JSONObject().put("area","dock").put("page",1)
                    .put("position",slot).put("key",key));
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof IllegalArgumentException) throw (IllegalArgumentException)e.getCause();
            throw e;
        }
    }

    private void reject(String key,Object slot) throws Exception {
        Map<String,?> before = prefs.getAll();
        try { place(key,slot); fail("Invalid move accepted"); }
        catch (IllegalArgumentException expected) { assertEquals(before,prefs.getAll()); }
    }

    @Test public void incompatibleItemAndInvalidPositionCannotRemoveSource() throws Exception {
        prefs.edit().putString("screen","#f:1,#time,a/Main").putString("folders","1")
                .putString("folder_items_1","b/Main").commit();
        start();
        reject("#f:1",2);
        reject("#time",1);
        reject("a/Main",6);
        reject("a/Main",1.5);
        assertEquals(Arrays.asList("#f:1","#time","a/Main"),((LauncherActivity.PageSet)getField(launcher,"screens")).page());
        assertEquals("",prefs.getString("dock",null));
    }

    @Test public void fifthSlotSurvivesAddRemoveRestartAndRepeat() throws Exception {
        start();
        place("a/Main",5);
        place("a/Main",null);
        assertEquals("_,_,_,_,a/Main",prefs.getString("dock",null));
        String[] keys = getField(launcher,"dockKeysOnScreen");
        View[] buttons = getField(launcher,"dockButtons");
        assertNull(keys[0]);
        assertEquals(View.INVISIBLE,buttons[0].getVisibility());
        assertEquals("a/Main",keys[4]);
        assertSame(buttons[4],callInstanceMethod(launcher,"firstDockButton"));
        Map<String,LauncherActivity.AppItem> apps = getField(launcher,"appsByKey");
        for (String key : Arrays.asList("b/Main","c/Main","d/Main","e/Main"))
            assertTrue((Boolean)callInstanceMethod(launcher,"addToDock",ClassParameter.from(LauncherActivity.AppItem.class,apps.get(key))));
        assertFalse((Boolean)callInstanceMethod(launcher,"addToDock",ClassParameter.from(LauncherActivity.AppItem.class,apps.get("f/Main"))));
        callInstanceMethod(launcher,"removeFromDock",ClassParameter.from(LauncherActivity.AppItem.class,apps.get("b/Main")));
        launcher=new LauncherActivity(fixture.host);
        start();
        assertEquals("_,c/Main,d/Main,e/Main,a/Main",prefs.getString("dock",null));
        assertEquals("a/Main",((String[])getField(launcher,"dockKeysOnScreen"))[4]);
    }

    @Test public void legacyGridOnListReflowsAllItemsAndKeepsLaterNames() throws Exception {
        start();
        List<String> twenty = new ArrayList<>();
        for(int i=0;i<20;i++) twenty.add("app"+i+"/Main");
        JSONObject data = new JSONObject().put("screen",String.join(",",twenty)+"|last")
                .put("screen_names","One|Two").put("dock","_,_,_,_,a/Main,b/Main")
                .put("w_last_gps_place","unrelated").put("w_note_body_#note","unrelated");
        JSONObject v1 = new JSONObject().put("format","meridian-launcher-layout").put("version",1).put("layout",data);
        prefs.edit().putBoolean("w_time_week",true).putString("w_note_body_#note","local").commit();
        callInstanceMethod(launcher,"applyLayoutBackup",ClassParameter.from(Map.class,LauncherLayoutBackup.read(v1)));
        LauncherActivity.PageSet set = getField(launcher,"screens");
        assertEquals(3,set.pages.size());
        assertEquals(twenty.subList(0,12),set.pages.get(0));
        assertEquals(twenty.subList(12,20),set.pages.get(1));
        assertEquals(Arrays.asList("One","","Two"),set.names);
        assertEquals("b/Main,_,_,_,a/Main",prefs.getString("dock",null));
        assertTrue(prefs.getBoolean("w_time_week",false));
        assertEquals("local",prefs.getString("w_note_body_#note",null));
        assertFalse(prefs.contains("w_last_gps_place"));
        launcher=new LauncherActivity(fixture.host);
        start();
        assertEquals(set.pages,((LauncherActivity.PageSet)getField(launcher,"screens")).pages);
    }

    @Test public void typedGridAndPreferencesRoundTripWithoutPrivateData() throws Exception {
        start();
        prefs.edit().putBoolean("grid_mode",true).putInt("grid_cols",4).putInt("grid_rows",5)
                .putBoolean("w_time_seconds",true).putInt("w_water_goal",12).putInt("w_steps_goal",3000)
                .putInt("w_news_cat",2).putString("w_tv_channel","VTV2")
                .putString("w_contact_phone_#contact_1","local").putLong("w_steps_today",100)
                .putBoolean("w_med_n",true).putString("w_note_body_#note","private")
                .putBoolean("w_use_gps",true).putString("w_last_gps_lat","local")
                .putString("custom_private","x").commit();
        JSONObject backup = LauncherLayoutBackup.export(prefs.getAll());
        JSONObject entries = backup.getJSONObject("layout");
        for (String key : Arrays.asList("w_contact_phone_#contact_1","w_steps_today","w_med_n","w_note_body_#note",
                "w_use_gps","w_last_gps_lat","custom_private","auto_add_new")) assertFalse(entries.has(key));
        prefs.edit().putBoolean("grid_mode",false).putBoolean("w_time_seconds",false).putInt("w_water_goal",8).commit();
        callInstanceMethod(launcher,"applyLayoutBackup",ClassParameter.from(Map.class,
                LauncherLayoutBackup.read(new JSONObject(backup.toString()))));
        assertEquals(20,((LauncherActivity.PageSet)getField(launcher,"screens")).max);
        assertTrue(prefs.getBoolean("w_time_seconds",false));
        assertEquals(12,prefs.getInt("w_water_goal",0));
        assertEquals("local",prefs.getString("w_last_gps_lat",""));
        assertEquals(100,prefs.getLong("w_steps_today",0));
    }

    @Test public void invalidBackupsRejectedBeforeWriteAndReloadFailureRollsBack() throws Exception {
        start();
        Map<String,?> before = prefs.getAll();
        for(Object[] bad:new Object[][]{{"grid_cols",0},{"grid_mode","false"},{"w_news_cat",-1},
                {"dock","#f:1"},{"dock","#time"},{"unknown",true},{"w_last_gps_lat","no"}}) {
            JSONObject backup = LauncherLayoutBackup.export(before);
            backup.getJSONObject("layout").put((String)bad[0],bad[1]);
            try { LauncherLayoutBackup.read(backup); fail("Unexpectedly accepted "+bad[0]); }
            catch (JSONException expected) { assertEquals(before,prefs.getAll()); }
        }
        JSONObject backup = LauncherLayoutBackup.export(before);
        backup.getJSONObject("layout").put("screen","b/Main").put("w_time_seconds",true);
        assertFalse(LauncherLayoutBackup.replace(prefs,LauncherLayoutBackup.read(backup),()->{throw new IllegalStateException();}));
        assertEquals(before,prefs.getAll());
    }
}
