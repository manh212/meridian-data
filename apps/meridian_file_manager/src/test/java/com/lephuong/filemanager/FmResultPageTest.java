package com.lephuong.filemanager;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, shadows = FmResultPageTest.Storage.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class FmResultPageTest {
    // No physical volumes are mounted in this isolated test. Never request device storage.
    @org.robolectric.annotation.Implements(android.os.Environment.class)
    public static class Storage extends org.robolectric.shadows.ShadowEnvironment {
        @org.robolectric.annotation.Implementation
        public static boolean isExternalStorageManager() { return false; }
    }

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Screen screen;
    private SharedPreferences prefs;

    private static final class Screen extends FileActivity {
        List<Act> menu;
        List<String> speech = new ArrayList<>();
        Screen(Activity host) { super(host); }
        @Override void say(String text) { speech.add(text); }
        @Override void showActs(String title, List<Act> choices) { menu = choices; }
        void choose(String prefix) {
            for (Act act : menu) if (act.label.startsWith(prefix)) {
                act.run.run();
                return;
            }
            fail("Missing " + prefix);
        }
    }

    private Field field(String name) throws Exception {
        Field field = FileActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private void set(String name, Object value) throws Exception { field(name).set(screen, value); }
    private Object get(String name) throws Exception { return field(name).get(screen); }

    private Object call(String name, Object... args) throws Exception {
        for (Method method : FileActivity.class.getDeclaredMethods()) {
            if (name.equals(method.getName()) && method.getParameterCount() == args.length) {
                method.setAccessible(true);
                return method.invoke(screen, args);
            }
        }
        throw new AssertionError(name);
    }

    @Before public void setup() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        screen = new Screen(host);
        prefs = host.getSharedPreferences("search-fixture", 0);
        set("prefs", prefs);
        set("appStyle", new FmAppearance(screen));
        set("cur", tmp.getRoot());
        call("buildUi");
        call("selectTab", 1, false);
    }

    private void results(File... files) throws Exception {
        call("showResults", "Kết quả mẫu", Arrays.asList(files), null);
    }

    @Test public void filterSortBackAndReloadKeepTheSourceAndFullPath() throws Exception {
        File left = tmp.newFolder("left"), right = tmp.newFolder("right");
        File first = new File(left, "same.txt"), second = new File(right, "same.txt");
        assertTrue(first.createNewFile());
        assertTrue(second.createNewFile());
        File extra = tmp.newFile("A.png");
        prefs.edit().putString("filter_cat", "folder").apply();
        results(second, extra, first);
        set("lastFocusPath", second.getAbsolutePath());
        call("chooseSort");
        screen.choose("Tên, A đến Z");
        assertEquals(Arrays.asList(extra, first, second), get("shown"));
        assertEquals(second.getAbsolutePath(), get("lastFocusPath"));
        call("chooseFilter");
        screen.choose("Tài liệu");
        assertEquals(Arrays.asList(first, second), get("shown"));
        assertEquals(Arrays.asList(second, extra, first), get("all"));
        results(extra);
        assertEquals(true, call("returnToPreviousPage"));
        assertEquals(Arrays.asList(first, second), get("shown"));
        assertEquals(second.getAbsolutePath(), get("lastFocusPath"));
        call("chooseFilter");
        screen.choose("Tất cả");
        assertEquals(Arrays.asList(extra, first, second), get("shown"));
        assertEquals("folder", prefs.getString("filter_cat", ""));
        assertTrue(first.delete());
        screen.reload(true);
        assertEquals(Arrays.asList(extra, second), get("shown"));
    }

    @Test public void progressiveUpdatesHonorSortFilterAndPathWithoutDuplicateRows() throws Exception {
        File z = tmp.newFile("Z.txt"), a = tmp.newFile("A.txt"), pic = tmp.newFile("P.jpg");
        results(z);
        call("chooseSort");
        screen.choose("Tên, A đến Z");
        call("chooseFilter");
        screen.choose("Tài liệu");
        Constructor<?> ctor = Class.forName(FileActivity.class.getName() + "$QuerySpec").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        set("activeQuerySpec", ctor.newInstance("Test", null, "", 100, false));
        set("activeLazyQuery", new FmLazyScanner(null, null, (p,n,s,m) -> true, null, false, 100));
        set("activeLazyFocused", true);
        set("activeLazyTitle", "Test");
        call("appendLazyItems", Arrays.asList(pic, a, a), false);
        assertEquals(Arrays.asList(a, z), get("shown"));
        assertEquals(z.getAbsolutePath(), get("lastFocusPath"));
        call("chooseFilter");
        screen.choose("Tất cả");
        assertEquals(Arrays.asList(a, pic, z), get("shown"));
        call("chooseSort");
        screen.choose("Thứ tự kết quả ban đầu");
        assertEquals(Arrays.asList(z, pic, a), get("shown"));
    }

    @Test public void closingInlineSearchKeepsResultsRatherThanReturningToParent() throws Exception {
        File a = tmp.newFile("Đường.txt"), b = tmp.newFile("B.txt");
        results(a, b);
        call("toggleSearch", true);
        ((EditText) get("searchEd")).setText("duong");
        ((Runnable) get("filterRun")).run();
        assertEquals(Collections.singletonList(a), get("shown"));
        call("toggleSearch", false);
        assertEquals(true, get("resultsMode"));
        assertEquals(Arrays.asList(a, b), get("shown"));
        assertEquals(View.GONE, ((View) get("searchRow")).getVisibility());
    }

    private static final class JobRoot extends File {
        final CountDownLatch entered = new CountDownLatch(1);
        volatile Thread worker;
        JobRoot(File dir) { super(dir.getAbsolutePath()); }
        @Override public File[] listFiles() {
            worker = Thread.currentThread();
            entered.countDown();
            return super.listFiles();
        }
        void awaitCompletion() throws Exception {
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            worker.join(3000);
            assertFalse(worker.isAlive());
        }
    }

    private void queueContentResult() throws Exception {
        Files.write(tmp.newFile("sample.txt").toPath(), Collections.singletonList("needle"));
        JobRoot root = new JobRoot(tmp.getRoot());
        set("cur", root);
        call("contentSearch", "needle");
        root.awaitCompletion(); // Worker posted completion; main looper is still paused.
        assertEquals(true, get("contentRunning"));
    }

    @Test public void menuStopInvalidatesAlreadyPostedCompletion() throws Exception {
        queueContentResult();
        call("showMenu");
        screen.choose("Đi tới và Tìm kiếm");
        screen.choose("Dừng tìm chữ");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(false, get("contentRunning"));
        assertEquals(false, get("resultsMode"));
        assertEquals("Đã dừng tìm chữ trong tệp", screen.speech.get(screen.speech.size() - 1));
    }

    @Test public void changingPaneInvalidatesQueuedCompletion() throws Exception {
        queueContentResult();
        call("selectTab", 3, false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(3, get("currentTab"));
        assertEquals(false, get("contentRunning"));
        assertEquals(false, get("resultsMode"));
    }

    @Test public void nonCancelledContentSearchStillShowsItsResult() throws Exception {
        queueContentResult();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(true, get("resultsMode"));
        assertEquals(Collections.singletonList(new File(tmp.getRoot(), "sample.txt")), get("shown"));
    }

    @Test public void tabChangeDropsQueuedEarlyChunkAndFinalBatch() throws Exception {
        File previous = tmp.newFile("keep.txt");
        results(previous);
        File root = tmp.newFolder("worker");
        for (int i = 0; i < 15; i++) assertTrue(new File(root, "queued" + i).createNewFile());
        CountDownLatch matched = new CountDownLatch(1);
        Thread[] worker = new Thread[1];
        FmLazyScanner scanner = new FmLazyScanner(null, root, (p,n,s,m) -> {
            worker[0] = Thread.currentThread();
            matched.countDown();
            return true;
        }, null, false, 50);
        set("activeLazyQuery", scanner);
        call("loadLazyQueryBatch", scanner, get("searchGen"), true);
        assertTrue(matched.await(3, TimeUnit.SECONDS));
        worker[0].join(3000);
        assertFalse(worker[0].isAlive());
        call("selectTab", 3, false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(3, get("currentTab"));
        assertEquals(Collections.singletonList(previous), get("all"));
        assertEquals(Collections.singletonList(previous), get("shown"));
    }
}
