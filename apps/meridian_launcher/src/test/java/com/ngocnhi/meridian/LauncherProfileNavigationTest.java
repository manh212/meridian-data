package com.ngocnhi.meridian;

import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;
import android.service.notification.StatusBarNotification;
import java.util.*;
import org.json.JSONObject;
import org.junit.*;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Fake profiles only. No external activity, real notification or package enumeration. */
@Config(sdk=35, manifest=Config.NONE, shadows={LauncherProfileNavigationTest.Users.class,
        LauncherProfileNavigationTest.Shortcuts.class, LauncherProfileNavigationTest.Shortcut.class})
public class LauncherProfileNavigationTest extends LauncherDrawerQueryTest {
    static final String PKG = "fixture.chat";
    static final List<UserHandle> queries = new ArrayList<>(), starts = new ArrayList<>();
    static boolean quiet, fail, mixed;
    static UserHandle pinUser, detailsUser;
    static List<String> pins;

    @Implements(UserManager.class)
    public static class Users extends Profiles {
        @Implementation public boolean isQuietModeEnabled(UserHandle user) {
            return WORK.equals(user) && quiet;
        }
    }

    @Implements(ShortcutInfo.class)
    public static class Shortcut {
        UserHandle user;
        String id;
        @Implementation public String getPackage() { return PKG; }
        @Implementation public String getId() { return id; }
        @Implementation public UserHandle getUserHandle() { return user; }
        @Implementation public CharSequence getShortLabel() { return WORK.equals(user) ? "Work" : "Personal"; }
        @Implementation public boolean isEnabled() { return true; }
        @Implementation public boolean isPinned() { return true; }
        @Implementation public boolean isDynamic() { return true; }
        @Implementation public boolean isDeclaredInManifest() { return false; }
    }
    static ShortcutInfo shortcut(UserHandle user, String id) {
        ShortcutInfo info = Shadow.newInstanceOf(ShortcutInfo.class);
        Shortcut fake = Shadow.extract(info);
        fake.user=user;
        fake.id=id;
        return info;
    }

    @Implements(LauncherApps.class)
    public static class Shortcuts extends Activities {
        @Implementation public boolean hasShortcutHostPermission() { return true; }
        @Implementation public List<ShortcutInfo> getShortcuts(LauncherApps.ShortcutQuery query, UserHandle user) {
            queries.add(user);
            if (unavailable && WORK.equals(user)) throw new IllegalStateException();
            if (mixed) return Arrays.asList(shortcut(PERSONAL,"other"), shortcut(WORK,"chat"));
            return Collections.singletonList(shortcut(user,"chat"));
        }
        @Implementation public void startShortcut(String pkg,String id,Rect rect,Bundle opts,UserHandle user) {
            starts.add(user);
            if (fail) throw new IllegalStateException();
        }
        @Implementation public void startAppDetailsActivity(android.content.ComponentName component,
                UserHandle user,Rect source,Bundle opts) {
            detailsUser = user;
        }
        @Implementation public void pinShortcuts(String pkg, List<String> ids, UserHandle user) {
            pins = new ArrayList<>(ids);
            pinUser = user;
        }
    }

    @Before public void reset() {
        fail=quiet=mixed=false;
        pinUser=detailsUser=null;
        pins=null;
        queries.clear();
        starts.clear();
    }

    private LauncherActivity.AppItem app(UserHandle user) {
        LauncherActivity.AppItem a=new LauncherActivity.AppItem();
        a.packageName=PKG;
        a.className="Main";
        a.label="Fixture";
        a.userHandle=user;
        a.userSerial=WORK.equals(user) ? 42 : 0;
        a.key=PKG+"/Main"+(WORK.equals(user)?"#u42":"");
        return a;
    }

    private List<LauncherActivity.QuickAction> menu(UserHandle user) {
        return callInstanceMethod(launcher,"appShortcuts",ClassParameter.from(LauncherActivity.AppItem.class,app(user)));
    }

    @Test public void samePackageSeparateMenusAndLaunch() {
        callInstanceMethod(launcher,"setupUi");
        List<LauncherActivity.QuickAction> personal=menu(PERSONAL);
        mixed=true;
        List<LauncherActivity.QuickAction> work=menu(WORK);
        assertEquals(1,work.size());
        assertTrue(personal.get(0).label.contains("Personal"));
        assertTrue(work.get(0).label.contains("Work"));
        assertSame(personal,menu(PERSONAL));
        assertSame(work,menu(WORK));
        assertEquals(Arrays.asList(PERSONAL,WORK),queries);
        work.get(0).run.run();
        personal.get(0).run.run();
        assertEquals(Arrays.asList(WORK,PERSONAL),starts);
    }

    @Test public void suspendedProfileDoesNotReuseCachedActionOrPersonalApp() {
        callInstanceMethod(launcher,"setupUi");
        menu(PERSONAL);
        LauncherActivity.QuickAction old=menu(WORK).get(0);
        quiet=true;
        assertTrue(menu(WORK).isEmpty());
        old.run.run();
        assertTrue(starts.isEmpty());
        quiet=false;
        unavailable=true;
        assertTrue(menu(WORK).isEmpty());
        assertNull(host.last);
    }

    @Test public void failedWorkLaunchRetriesOnlyInWork() {
        callInstanceMethod(launcher,"setupUi");
        fail=true;
        menu(WORK).get(0).run.run();
        assertEquals(Arrays.asList(WORK,WORK),starts);
        assertNull(host.last);
    }

    @Test public void legacyAndWorkHomePinsStayDistinctThroughRemoval() {
        String workKey=LauncherShortcutProfile.pinKey(host,shortcut(WORK,"chat"));
        String personalKey=LauncherShortcutProfile.pinKey(host,shortcut(PERSONAL,"chat"));
        assertEquals("#s:fixture.chat/chat",personalKey);
        assertEquals("#s:fixture.chat#u42/chat",workKey);
        prefs.edit().putString("screen",workKey+","+personalKey).commit();
        callInstanceMethod(launcher,"setupUi");
        Map<String,LauncherActivity.AppItem> items=getField(launcher,"appsByKey");
        callInstanceMethod(launcher,"launchPinnedShortcut", ClassParameter.from(LauncherActivity.AppItem.class,items.get(workKey)));
        assertEquals(Collections.singletonList(WORK),starts);
        callInstanceMethod(launcher,"removeFromScreen", ClassParameter.from(String.class,workKey));
        assertEquals(WORK,pinUser);
        assertTrue(pins.isEmpty());
        assertEquals(personalKey,prefs.getString("screen",""));
        quiet=true;
        assertNull(LauncherShortcutProfile.pinKey(host,shortcut(WORK,"chat")));
    }

    private List<LauncherActivity.QuickAction> systemMenu(LauncherActivity.AppItem a) {
        return callInstanceMethod(launcher,"systemActions",ClassParameter.from(LauncherActivity.AppItem.class,a));
    }

    @Test public void appDetailsUseWorkProfileAndOnlyPersonalShowsPackageActions() {
        callInstanceMethod(launcher,"setupUi");
        List<LauncherActivity.QuickAction> work=systemMenu(app(WORK));
        assertFalse(work.stream().anyMatch(x->x.label.startsWith("Gỡ cài đặt") ||
                x.label.startsWith("Thiết lập Meridian") || x.label.startsWith("Quyền chưa cấp")));
        LauncherActivity.QuickAction info=work.stream().filter(x->x.label.equals("Thông tin ứng dụng"))
                .findFirst().get();
        info.run.run();
        assertEquals(WORK, detailsUser);
        detailsUser=null;
        quiet=true;
        info.run.run();
        assertNull(detailsUser);
        assertNull(host.last);
        assertTrue(systemMenu(app(PERSONAL)).stream().anyMatch(x->x.label.equals("Gỡ cài đặt")));
        assertFalse(systemMenu(app(null)).stream().anyMatch(x->x.label.equals("Gỡ cài đặt")
                || x.label.equals("Thông tin ứng dụng")));
    }

    @Test public void mixedSelectionNeverOffersPackageOnlyUninstall() {
        callInstanceMethod(launcher,"setupUi");
        Map<String,LauncherActivity.AppItem> map=getField(launcher,"appsByKey");
        LauncherActivity.AppItem a=app(PERSONAL), b=app(WORK);
        map.put(a.key,a);
        map.put(b.key,b);
        Set<String> selection=getField(launcher,"selected");
        selection.add(a.key);
        List<LauncherActivity.QuickAction> actions = callInstanceMethod(launcher,"selectionActions",
                ClassParameter.from(LauncherActivity.AppItem.class,a));
        assertTrue(actions.stream().anyMatch(x->x.label.startsWith("Gỡ cài đặt")));
        selection.add(b.key);
        actions=callInstanceMethod(launcher,"selectionActions",ClassParameter.from(LauncherActivity.AppItem.class,a));
        assertFalse(actions.stream().anyMatch(x->x.label.startsWith("Gỡ cài đặt")));
        assertNull(host.last);
    }

    @Test public void notificationsRequireSameUser() {
        android.app.Notification n = new android.app.Notification();
        StatusBarNotification sbn = new StatusBarNotification(PKG,PKG,1,null,1,1,n,WORK,null,100L);
        assertTrue(LauncherShortcutProfile.matches(sbn,PKG,WORK));
        assertFalse(LauncherShortcutProfile.matches(sbn,PKG,PERSONAL));
    }

    private LauncherActivity.PageSet twoPages(String area,String focus) {
        prefs.edit().putString(area,"one/Main|two/Main").putString("last_focus",focus).commit();
        callInstanceMethod(launcher,"setupUi");
        return getField(launcher,area.equals("dock")?"docks":"screens");
    }

    private void command(String area) throws Exception {
        callInstanceMethod(launcher,"assistantCommand",ClassParameter.from(String.class,"page"),
                ClassParameter.from(JSONObject.class,new JSONObject().put("operation","select")
                        .put("area",area).put("page",2)));
    }

    @Test public void explicitPageSurvivesResumeAndPostedRestore() throws Exception {
        LauncherActivity.PageSet pages=twoPages("screen","s|0|one/Main");
        setField(launcher,"restorePending",true);
        setField(launcher,"pendingRestoreFocus","s|0|one/Main");
        command("home");
        assertFalse((Boolean)getField(launcher,"restorePending"));
        assertNull(getField(launcher,"pendingRestoreFocus"));
        launcher.onResume();
        assertEquals(1,pages.current);
        assertFalse(prefs.contains("last_focus"));
    }

    @Test public void explicitDockPageSurvivesResume() throws Exception {
        LauncherActivity.PageSet pages=twoPages("dock","d|0|one/Main");
        command("dock");
        launcher.onResume();
        assertEquals(1,pages.current);
    }

    @Test public void ordinaryResumeStillRestoresSavedPage() {
        LauncherActivity.PageSet pages=twoPages("screen","s|1|two/Main");
        launcher.onResume();
        assertEquals(1,pages.current);
        assertEquals("s|1|two/Main",prefs.getString("last_focus",""));
    }
}
