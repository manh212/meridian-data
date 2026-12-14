package com.lephuong.filemanager;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

/** No real storage, external launch, or screen reader is required. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class FmFocusUndoTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    public static class Host extends Activity {
        Intent launch;
        @Override public void startActivity(Intent intent) { launch = intent; }
    }

    private Host host;
    private FileActivity ui;
    private ListView list;
    private File first, second;

    @Before public void setup() {
        host = Robolectric.buildActivity(Host.class).setup().get();
        ui = new FileActivity(host);
    }

    @Test public void downloadsNeverClaimsRootIsDownload() throws Exception {
        File dl = new File(temp.getRoot(), "Download");
        assertTrue(FileManagerQuickCommand.OpenDownloads.openDownloads(host, dl).startsWith("Không"));
        assertNull(host.launch);
        assertTrue(dl.mkdir());
        FileManagerQuickCommand.OpenDownloads.openDownloads(host, dl);
        assertEquals(dl.getAbsolutePath(), host.launch.getStringExtra("path"));
    }

    @Test public void mixedParentsAndKeepBothNamesSurvivePartialUndo() {
        FileActivity.Undo original = new FileActivity.Undo();
        original.pairs.add(new String[]{"/a/song.mp3", "/out/song.mp3"});
        original.pairs.add(new String[]{"/b/song.mp3", "/out/song (1).mp3"});
        FileOps.Job job = FileActivity.makeMoveUndo(original);
        assertEquals(Arrays.asList(new File("/out/song.mp3"), new File("/out/song (1).mp3")), job.sources);
        assertEquals(Arrays.asList(new File("/a/song.mp3"), new File("/b/song.mp3")), job.undoTargets);
        job.cancelled = true;
        assertEquals(2, FileActivity.remainingMoveUndo(job).pairs.size());
        job.moved.add(new String[]{"/out/song.mp3", "/a/song.mp3"});
        FileActivity.Undo retry = FileActivity.remainingMoveUndo(job);
        assertEquals(1, retry.pairs.size());
        assertArrayEquals(original.pairs.get(1), retry.pairs.get(0));
        FileOps.Job last = FileActivity.makeMoveUndo(retry);
        assertEquals(new File("/b/song.mp3"), last.undoTargets.get(0));
        last.moved.add(new String[]{"/out/song (1).mp3", "/b/song.mp3"});
        assertTrue(FileActivity.remainingMoveUndo(last).pairs.isEmpty());
    }

    private Field field(String name) throws Exception {
        Field field = FileActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @SuppressWarnings("unchecked")
    private void prepareRows() throws Exception {
        shadowOf((AccessibilityManager) host.getSystemService(Context.ACCESSIBILITY_SERVICE)).setEnabled(true);
        field("prefs").set(ui, host.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE));
        field("appStyle").set(ui, new FmAppearance(ui));
        Method build = FileActivity.class.getDeclaredMethod("buildUi");
        build.setAccessible(true);
        build.invoke(ui);
        field("currentTab").set(ui, 1);
        field("cur").set(ui, temp.getRoot());
        first = temp.newFolder("one");
        second = temp.newFolder("two");
        List<File> rows = (List<File>) field("shown").get(ui);
        rows.add(first);
        rows.add(second);
        list = (ListView) field("list").get(ui);
        ((android.widget.BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        View root = (View) field("rootView").get(ui);
        host.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 840, 1400);
        assertEquals(2, list.getChildCount());
    }

    private void focusAfterLoad(String target) throws Exception {
        field("pendingFocus").set(ui, target);
        Method focus = FileActivity.class.getDeclaredMethod("focusAfterLoad", String.class);
        focus.setAccessible(true);
        focus.invoke(ui, "Tải xuống. ");
    }

    private void idle(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS);
    }

    @Test public void locationCanStillReachNonFirstRow() throws Exception {
        prepareRows();
        focusAfterLoad(second.getName());
        idle(900);
        assertEquals(second.getAbsolutePath(), field("lastFocusPath").get(ui));
        assertFalse(field("focusRestorePending").getBoolean(ui));
    }

    @Test public void restoringAfterReorderCancelsFolderPrefixBeforeTimeout() throws Exception {
        prepareRows();
        focusAfterLoad(second.getName());
        idle(900);
        assertEquals("Tải xuống. ", field("pendingPrefix").get(ui));
        java.util.Collections.reverse((List<?>) field("shown").get(ui));
        Method restore = FileActivity.class.getDeclaredMethod("restoreFileFocus", String.class, int.class);
        restore.setAccessible(true);
        restore.invoke(ui, second.getAbsolutePath(), 1);
        assertNull(field("pendingPrefix").get(ui));
        assertEquals(-1, field("prefixPos").getInt(ui));
        idle(2700);
        assertEquals(second.getAbsolutePath(), field("lastFocusPath").get(ui));
    }

    @Test public void readerMoveBeforeRetryWins() throws Exception {
        prepareRows();
        focusAfterLoad(first.getName());
        idle(250);
        View other = list.getChildAt(1 - list.getFirstVisiblePosition());
        assertNotNull(other);
        other.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        idle(900);
        assertEquals(second.getAbsolutePath(), field("lastFocusPath").get(ui));
        assertFalse(field("focusRestorePending").getBoolean(ui));
    }

    @Test public void navigationKeyCancelsPendingSelection() throws Exception {
        prepareRows();
        focusAfterLoad(second.getName());
        ui.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN,
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN));
        assertFalse(field("focusRestorePending").getBoolean(ui));
        idle(900);
        assertFalse(second.getAbsolutePath().equals(field("lastFocusPath").get(ui)));
    }

    @Test public void defaultFirstRowDoesNotCancelExplicitReveal() throws Exception {
        prepareRows();
        focusAfterLoad(second.getName());
        list.getChildAt(0).performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        idle(900);
        assertEquals(second.getAbsolutePath(), field("lastFocusPath").get(ui));
    }

    @Test public void touchCancelsQueuedFocusWithoutConsumingTouch() throws Exception {
        prepareRows();
        focusAfterLoad(second.getName());
        android.view.MotionEvent down = android.view.MotionEvent.obtain(
                0, 0, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0);
        try {
            list.dispatchTouchEvent(down);
            assertFalse(field("focusRestorePending").getBoolean(ui));
        } finally {
            down.recycle();
        }
    }

    @Test public void undoCollisionLeavesBothFilesAndAllowsRetry() throws Exception {
        File a = temp.newFolder("a"), b = temp.newFolder("b"), out = temp.newFolder("out");
        File targetA = new File(a, "same.txt"), targetB = new File(b, "same.txt");
        File movedA = new File(out, "same.txt"), movedB = new File(out, "same (1).txt");
        java.nio.file.Files.write(movedA.toPath(), new byte[]{1});
        java.nio.file.Files.write(movedB.toPath(), new byte[]{2});
        java.nio.file.Files.write(targetB.toPath(), new byte[]{3});
        FileActivity.Undo original = new FileActivity.Undo();
        original.pairs.add(new String[]{targetA.getAbsolutePath(), movedA.getAbsolutePath()});
        original.pairs.add(new String[]{targetB.getAbsolutePath(), movedB.getAbsolutePath()});
        FileOps.Job job = FileActivity.makeMoveUndo(original);
        Method work = FileOps.class.getDeclaredMethod("work", FileOps.Job.class);
        work.setAccessible(true);
        try {
            work.invoke(null, job);
            fail("A partial undo must not be reported as full success");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            assertTrue(expected.getCause() instanceof java.io.IOException);
        }
        assertArrayEquals(new byte[]{1}, java.nio.file.Files.readAllBytes(targetA.toPath()));
        assertArrayEquals(new byte[]{2}, java.nio.file.Files.readAllBytes(movedB.toPath()));
        assertArrayEquals(new byte[]{3}, java.nio.file.Files.readAllBytes(targetB.toPath()));
        assertFalse(movedA.exists());
        FileActivity.Undo retry = FileActivity.remainingMoveUndo(job);
        assertEquals(1, retry.pairs.size());
        assertTrue(targetB.renameTo(new File(b, "existing.txt")));
        FileOps.Job last = FileActivity.makeMoveUndo(retry);
        work.invoke(null, last);
        assertTrue(FileActivity.remainingMoveUndo(last).pairs.isEmpty());
        assertArrayEquals(new byte[]{2}, java.nio.file.Files.readAllBytes(targetB.toPath()));
        assertFalse(movedB.exists());
    }
}
