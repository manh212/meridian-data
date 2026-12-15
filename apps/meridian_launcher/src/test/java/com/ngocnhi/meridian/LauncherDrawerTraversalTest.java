package com.ngocnhi.meridian;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.view.accessibility.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, shadows={LauncherDrawerQueryTest.Packages.class,
        LauncherDrawerQueryTest.Profiles.class, LauncherDrawerQueryTest.Activities.class,
        LauncherDrawerQueryTest.Entry.class})
public class LauncherDrawerTraversalTest {
    private final LauncherDrawerQueryTest fixture = new LauncherDrawerQueryTest();
    private LauncherActivity launcher;

    private void setup(boolean grid,int n){
        fixture.init();
        launcher=fixture.launcher;
        fixture.prefs.edit().putBoolean("grid_mode",grid).putInt("grid_cols",4).putInt("grid_rows",2)
            .putString("screen","example0/Main").putString("dock","example2/Main").commit();
        for(int i=0;i<n;i++){
            final String label=i<6 ? "A "+i : i==7 ? "ChatGPT" : i==8 ? "Chrome" : i==6 ? "Cài đặt" : "T "+(1000+i);
            ResolveInfo r=new ResolveInfo(){@Override public CharSequence loadLabel(PackageManager p){return label;}};
            r.activityInfo=new ActivityInfo();
            r.activityInfo.name="Main";r.activityInfo.packageName="example"+i;
            r.activityInfo.applicationInfo=new ApplicationInfo();
            r.activityInfo.enabled=r.activityInfo.exported=r.activityInfo.applicationInfo.enabled=true;
            LauncherDrawerQueryTest.bulk.add(r);
        }
        callInstanceMethod(launcher,"setupUi");
        LauncherActivity.HomeLayout home=getField(launcher,"home");
        home.listener.onSwipeUp();
        layout();
    }
    private void layout(){
        View root=launcher.getRootView();
        root.measure(View.MeasureSpec.makeMeasureSpec(860,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(620,View.MeasureSpec.EXACTLY));
        root.layout(0,0,860,620);
    }
    private LauncherDrawerSurface surface() { return getField(launcher,"appSurface"); }
    private int top(View v) { return ((View)v.getParent()).getTop()+v.getTop(); }
    private boolean visible(View v) {
        return top(v)>=surface().getScrollY() && top(v)+v.getHeight()<=surface().getScrollY()+surface().getHeight();
    }
    private void reveal(View cell) {
        if (!visible(cell)) assertTrue(cell.performAccessibilityAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId(),null));
        assertTrue(visible(cell));
    }

    @Test public void gridRetainsNeighborsAcrossEveryViewportInBothDirections() {
        setup(true,84);
        LauncherDrawerSurface scroller=surface();
        assertEquals(View.VISIBLE,scroller.getVisibility());
        assertEquals(View.GONE,((View)getField(launcher,"list")).getVisibility());
        assertEquals("android.widget.ScrollView",scroller.getAccessibilityClassName());
        assertNull(scroller.createAccessibilityNodeInfo().getCollectionInfo());
        assertEquals(84,scroller.cells().size());
        assertEquals("ChatGPT",scroller.cells().get(7).getText().toString());
        assertEquals("Chrome",scroller.cells().get(8).getText().toString());
        assertTrue(visible(scroller.cells().get(7)));
        assertFalse(visible(scroller.cells().get(8)));
        Set<Integer> ids=new HashSet<>();
        List<LauncherActivity.AppItem> ordered=getField(launcher,"shown");
        for (int i=0;i<ordered.size();i++) {
            LauncherDrawerSurface.Cell v=scroller.cells().get(i);
            assertTrue(v.isAttachedToWindow());
            assertTrue(ids.add(v.getId()));
            assertTrue(v.isClickable() && v.isFocusable() && v.isLongClickable());
            assertEquals(ordered.get(i).key,v.getTag());
            reveal(v);
        }
        assertTrue(scroller.getScrollY()>0);
        for (int i=ordered.size()-1;i>=0;i--) {
            LauncherDrawerSurface.Cell v=scroller.cells().get(i);
            assertEquals(ordered.get(i).key,v.getTag());
            reveal(v);
        }
        assertEquals(0,scroller.getScrollY());
    }

    @Test public void listIncludesHeadingsAndSupportsLetterJumpAndBack() {
        setup(false,72);
        List<LauncherActivity.AppItem> ordered=getField(launcher,"shown");
        assertTrue(ordered.size()>72);
        assertEquals(ordered.size(),surface().cells().size());
        int lastHeading=0;
        for(int i=0;i<ordered.size();i++){
            TextView v=surface().cells().get(i);
            if(ordered.get(i).isSectionHeader){lastHeading=i;assertFalse(v.isClickable());}
            else assertEquals(ordered.get(i).key,v.getTag());
            reveal(v);
        }
        surface().jumpTo(lastHeading);
        assertTrue(visible(surface().cells().get(lastHeading)));
        for (int i=ordered.size()-1;i>=0;i--) reveal(surface().cells().get(i));
    }

    @Test public void launchedAppReturnsToScrolledDrawerThenBackShowsHome() {
        setup(true,84);
        LauncherDrawerSurface.Cell app=surface().cells().get(46);
        reveal(app);
        int scroll=surface().getScrollY();
        assertTrue(scroll>0);
        assertTrue(app.performClick());
        assertNotNull(fixture.host.last);
        launcher.onPause();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600));
        launcher.onResume();
        layout();
        assertEquals(View.VISIBLE,((View)getField(launcher,"drawer")).getVisibility());
        assertEquals(scroll,surface().getScrollY());
        assertTrue(visible(surface().cells().get(46)));
        assertEquals(app.getTag(),surface().cells().get(46).getTag());
        launcher.onBackPressed();
        assertEquals(View.GONE,((View)getField(launcher,"drawer")).getVisibility());
    }

    @Test public void explicitHomeAfterLaunchDoesNotReopenDrawer() {
        setup(false,32);
        for (View item : surface().cells()) {
            if (item.isClickable()) {
                item.performClick();
                break;
            }
        }
        assertNotNull(fixture.host.last);
        launcher.onPause();
        launcher.onNewIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        launcher.onResume();
        assertEquals(View.GONE,((View)getField(launcher,"drawer")).getVisibility());
        assertNull(((LauncherDrawerReturn)getField(launcher,"drawerReturn")).target(true,true));
    }

    @Test public void filteredResultRetainsSearchUntilBackClearsIt() {
        setup(true,44);
        EditText search=getField(launcher,"search");
        search.setText("cai dat");
        layout();
        GridView grid=getField(launcher,"list");
        assertEquals(1,grid.getCount());
        grid.performItemClick(grid.getAdapter().getView(0,null,grid),0,0L);
        assertNotNull(fixture.host.last);
        launcher.onPause();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600));
        launcher.onResume();
        assertEquals("cai dat",search.getText().toString());
        assertEquals(View.VISIBLE,grid.getVisibility());
        launcher.onBackPressed();
        assertEquals("",search.getText().toString());
        assertEquals(View.VISIBLE,surface().getVisibility());
    }

    @Test public void searchAndSwipeUpNeverMixHomeWithTheActiveDrawer() {
        setup(true,44);
        EditText search=getField(launcher,"search");
        GridView grid=getField(launcher,"list");
        LauncherActivity.HomeLayout home=getField(launcher,"home");
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,home.getImportantForAccessibility());
        search.setText("cai dat");layout();
        assertEquals(1,grid.getCount());
        assertEquals(View.VISIBLE,grid.getVisibility());
        assertEquals(View.GONE,surface().getVisibility());
        assertTrue(surface().cells().isEmpty());
        assertEquals("Cài đặt",grid.getItemAtPosition(0).toString());
        launcher.onBackPressed();layout();
        assertEquals(44,surface().cells().size());
        assertEquals(View.GONE,grid.getVisibility());
        launcher.onBackPressed();
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,home.getImportantForAccessibility());
        assertTrue(surface().cells().isEmpty());
        home.listener.onSwipeUp();layout();
        assertEquals(44,surface().cells().size());
        assertEquals(0,surface().getScrollY());
        assertEquals("example0/Main",fixture.prefs.getString("screen",""));
        assertEquals("example2/Main",fixture.prefs.getString("dock",""));
    }
}
