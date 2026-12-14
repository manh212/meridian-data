package com.lephuong.filemanager;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/** Offline fixtures only, using Robolectric's temporary external storage and preferences. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class FmArchiveTrashTest {
    private Activity context;
    private File dir, zip;
    private SharedPreferences prefs;
    private static final byte[] ORIGINAL = "old document".getBytes(StandardCharsets.UTF_8);
    private static final byte[] CONTENT = "new document".getBytes(StandardCharsets.UTF_8);

    @Before public void setup() throws Exception {
        context = Robolectric.buildActivity(Activity.class).setup().get();
        android.provider.Settings.Secure.putString(context.getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                context.getPackageName() + "/com.google.android.marvin.talkback.TalkBackService");
        prefs = context.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        Files.createDirectories(Fm.internalRoot().toPath());
        dir = Files.createTempDirectory(Fm.internalRoot().toPath(), "archive").toFile();
        zip = new File(dir, "notes.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip.toPath()))) {
            out.putNextEntry(new ZipEntry("report.txt"));
            out.write(CONTENT);
            out.closeEntry();
        }
    }

    @Test public void readerOffKeepsArchiveButBlocksNewAssistantWorkAndWifi() throws Exception {
        assertTrue(ReaderAccess.enabled(context));
        android.provider.Settings.Secure.putString(context.getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                "other.app/com.google.android.marvin.talkback.TalkBackService:" + context.getPackageName() + "/.Other");
        assertFalse(ReaderAccess.enabled(context));
        assertEquals("error",extract(zip,null).getString("status"));
        assertTrue(zip.isFile());
        WifiShareService.start(context,dir);
        assertNull(org.robolectric.Shadows.shadowOf(context).getNextStartedService());
        assertEquals(ReaderAccess.MESSAGE, new FileManagerQuickCommand.ToggleWifiShare().execute(context,null,null));
        assertTrue(FmQrScanner.scanImageFile(context,zip).isEmpty());
        WifiShareService.stop(context);
        assertEquals("stop",org.robolectric.Shadows.shadowOf(context).getNextStartedService().getAction());
    }

    private File existing(File parent, String name) throws IOException {
        File f = new File(parent, name);
        Files.write(f.toPath(), ORIGINAL);
        return f;
    }

    private JSONObject extract(File archive, File dest) throws Exception {
        JSONObject args = new JSONObject().put("path", archive.getAbsolutePath());
        if (dest != null) args.put("dest_dir", dest.getAbsolutePath());
        ArrayBlockingQueue<String> result = new ArrayBlockingQueue<>(1);
        new AssistantTools().execute(context, "extract_archive", args.toString(), result::add);
        String response = result.poll(10, TimeUnit.SECONDS);
        assertNotNull(response);
        return new JSONObject(response);
    }

    private File extracted(File archive, File dest) throws Exception {
        JSONObject result = extract(archive, dest);
        assertEquals(result.toString(), "success", result.getString("status"));
        File actual = new File(result.getJSONObject("data").getString("dest"));
        assertTrue(result.getString("message").contains(actual.getName()));
        return actual;
    }

    @Test public void assistantKeepsRequestedParentAndReportsUniqueFolder() throws Exception {
        File dest = new File(dir, "Destination");
        assertTrue(dest.mkdir());
        File report = existing(dest, "report.txt");
        assertTrue(new File(dest, "notes").mkdir());
        File actual = extracted(zip, dest);
        assertEquals(new File(dest, "notes (2)"), actual);
        assertArrayEquals(CONTENT, Files.readAllBytes(new File(actual, "report.txt").toPath()));
        assertArrayEquals(ORIGINAL, Files.readAllBytes(report.toPath()));
    }

    @Test public void assistantHonorsFreshDestinationAndRejectsFileTarget() throws Exception {
        File fresh = new File(dir, "New folder");
        assertEquals(fresh, extracted(zip, fresh));
        assertArrayEquals(CONTENT, Files.readAllBytes(new File(fresh, "report.txt").toPath()));
        File existing = existing(dir, "Target");
        assertEquals("error", extract(zip, existing).getString("status"));
        assertArrayEquals(ORIGINAL, Files.readAllBytes(existing.toPath()));
        assertEquals(new File(dir, "notes"), extracted(zip, null));
    }

    @Test public void nonZipExtractionAlsoUsesAFreshChild() throws Exception {
        File compressed = new File(dir, "report.txt.gz");
        try (GZIPOutputStream out = new GZIPOutputStream(Files.newOutputStream(compressed.toPath()))) {
            out.write(CONTENT);
        }
        File report = existing(dir, "report.txt");
        File actual = extracted(compressed, dir);
        assertEquals(dir, actual.getParentFile());
        assertArrayEquals(ORIGINAL, Files.readAllBytes(report.toPath()));
        assertArrayEquals(CONTENT, Files.readAllBytes(new File(actual, "report.txt").toPath()));
    }

    private void unzip(FileOps.Job job, boolean fallback) throws Exception {
        if (!fallback) {
            FmZip.extractAll(job);
            return;
        }
        Method method = FileOps.class.getDeclaredMethod("unzip", FileOps.Job.class);
        method.setAccessible(true);
        try {
            method.invoke(null, job);
        } catch (InvocationTargetException e) {
            throw (Exception) e.getCause();
        }
    }

    @Test public void zipBothReadersNeverOwnOrOverwriteAnExistingTarget() throws Exception {
        File report = existing(dir, "report.txt");
        for (boolean fallback : new boolean[]{false, true}) {
            FileOps.Job job = new FileOps.Job();
            job.sources.add(zip);
            job.dest = dir;
            try {
                unzip(job, fallback);
                fail("existing file");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("không ghi đè"));
            }
            assertArrayEquals(ORIGINAL, Files.readAllBytes(report.toPath()));
            assertTrue(job.created.isEmpty());
            job.dest = new File(dir, "fresh-" + fallback);
            unzip(job, fallback);
            assertEquals(Collections.singletonList(job.dest.getAbsolutePath()), job.created);
            assertArrayEquals(CONTENT, Files.readAllBytes(new File(job.dest, "report.txt").toPath()));
        }
    }

    @Test public void newUiExtractionCannotClaimAFolderCreatedAfterSelection() throws Exception {
        FileOps.Job job = new FileOps.Job();
        job.type = FileOps.UNZIP;
        job.sources.add(zip);
        job.dest = new File(dir, "Destination");
        assertTrue(job.dest.mkdir());
        File earlier = existing(job.dest, "other.txt");
        try {
            FmZip.extractAll(job);
            fail("target folder occupied");
        } catch (IOException expected) {
            assertTrue(job.created.isEmpty());
            assertArrayEquals(ORIGINAL, Files.readAllBytes(earlier.toPath()));
            assertFalse(new File(job.dest, "report.txt").exists());
        }
    }

    @Test public void retryCleanupOnlyDiscardsAnEmptyOwnedFolder() throws Exception {
        FileOps.Job job = new FileOps.Job();
        job.dest = new File(dir, "Other");
        assertTrue(job.dest.mkdir());
        FmZip.discardEmptyDestination(job);
        assertTrue(job.dest.isDirectory());
        job.dest = new File(dir, "Our folder");
        FmZip.prepareDestination(job);
        File saved = existing(job.dest, "new file.txt");
        FmZip.discardEmptyDestination(job);
        assertArrayEquals(ORIGINAL, Files.readAllBytes(saved.toPath()));
        assertTrue(saved.delete());
        File moved = new File(dir, "Moved");
        assertTrue(job.dest.renameTo(moved));
        assertTrue(job.dest.mkdir());
        FmZip.discardEmptyDestination(job);
        assertTrue(job.dest.isDirectory());
        assertTrue(job.dest.delete());
        assertTrue(moved.renameTo(job.dest));
        FmZip.discardEmptyDestination(job);
        assertFalse(job.dest.exists());
    }

    @Test public void previewKeepsEarlierCacheAndOpensNewFile() throws Exception {
        File cache = new File(context.getCacheDir(), "xem_zip");
        Files.createDirectories(cache.toPath());
        File earlier = existing(cache, "report.txt");
        FmZip.Entry entry = FmZip.list(zip).get(0);
        try {
            FmZip.extractOne(zip, entry, null, earlier);
            fail("pre-existing preview");
        } catch (IOException expected) {
            assertArrayEquals(ORIGINAL, Files.readAllBytes(earlier.toPath()));
        }
        ArrayBlockingQueue<File> opened = new ArrayBlockingQueue<>(1);
        FileActivity activity = new FileActivity(context) {
            @Override void say(String message) {}
            @Override void openFile(File file) { opened.add(file); }
        };
        Method preview = FileActivity.class.getDeclaredMethod("zipExtractEntry", File.class,
                FmZip.Entry.class, String.class, String.class, boolean.class);
        preview.setAccessible(true);
        preview.invoke(activity, zip, entry, "", null, true);
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (opened.isEmpty() && System.nanoTime() < limit) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertFalse(opened.isEmpty());
        assertNotEquals(earlier, opened.peek());
        assertArrayEquals(CONTENT, Files.readAllBytes(opened.peek().toPath()));
        assertArrayEquals(ORIGINAL, Files.readAllBytes(earlier.toPath()));
    }

    private JSONArray records() throws Exception {
        return new JSONArray(prefs.getString("trash_records", "[]"));
    }

    @Test public void disconnectedVolumeSurvivesPutUndoAndEmptyUntilReconnect() throws Exception {
        File card = new File(dir, "Card");
        File trash = new File(card, FileOps.Trash.DIR);
        File stored = new File(trash, "saved.txt");
        File original = new File(card, "old.txt");
        JSONObject offline = new JSONObject().put("id", "card").put("orig", original.getPath())
                .put("stored", stored.getPath()).put("time", 123L).put("extra", "preserve");
        assertTrue(prefs.edit().putString("trash_records", new JSONArray().put(offline).toString()).commit());
        assertTrue(FileOps.Trash.list(context).isEmpty());
        String first = FileOps.Trash.put(context, existing(dir, "one.txt"));
        String second = FileOps.Trash.put(context, existing(dir, "two.txt"));
        assertEquals(3, records().length());
        assertEquals(2, FileOps.Trash.list(context).size());
        File collision = existing(dir, "one.txt");
        String restored = FileOps.Trash.restore(context, first);
        assertNotEquals(collision.getPath(), restored);
        assertTrue(collision.exists());
        assertTrue(new File(restored).exists());
        FileOps.Trash.remove(context, second, true);
        assertTrue(FileOps.Trash.list(context).isEmpty());
        try {
            FileOps.Trash.remove(context, "card", true);
            fail("unavailable");
        } catch (IOException expected) {
            assertFalse(card.exists());
        }
        try {
            FileOps.Trash.restore(context, "card");
            fail("unavailable");
        } catch (IOException expected) {
            assertFalse(card.exists());
        }
        assertEquals(1, records().length());
        assertEquals("preserve", records().getJSONObject(0).getString("extra"));
        assertTrue(trash.mkdirs());
        Files.write(stored.toPath(), ORIGINAL);
        assertEquals("card", FileOps.Trash.list(context).get(0).id);
        assertEquals(original.getPath(), FileOps.Trash.restore(context, "card"));
        assertArrayEquals(ORIGINAL, Files.readAllBytes(original.toPath()));
        assertEquals(0, records().length());
    }

    @Test public void unreadableLedgerNeverGetsResetAndDoesNotMoveSource() throws Exception {
        assertTrue(prefs.edit().putString("trash_records", "unreadable").commit());
        File source = existing(dir, "report.txt");
        try {
            FileOps.Trash.put(context, source);
            fail("invalid metadata");
        } catch (IOException expected) {
            assertArrayEquals(ORIGINAL, Files.readAllBytes(source.toPath()));
            assertEquals("unreadable", prefs.getString("trash_records", ""));
        }
    }
}
