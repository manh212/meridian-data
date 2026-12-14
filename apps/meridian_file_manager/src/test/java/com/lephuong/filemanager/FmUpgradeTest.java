package com.lephuong.filemanager;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.Test;

public class FmUpgradeTest {

    @Test
    public void recentTapOpensOriginalFileOnlyLocationRevealsIt() throws Exception {
        File dir = Files.createTempDirectory("fm_recent").toFile();
        try {
            for (String name : Arrays.asList("document.txt", "update.apk")) {
                File file = new File(dir, name);
                assertTrue(file.createNewFile());
                List<String> events = new java.util.ArrayList<>();
                FileActivity.Act recent = FileActivity.Act.recent(name, file,
                        target -> { assertEquals(file, target); events.add("open"); },
                        (folder, focus) -> {
                            assertEquals(dir, folder);
                            assertEquals(name, focus);
                            events.add("location");
                        }, () -> events.add("unavailable"));

                recent.run.run();
                assertEquals(Collections.singletonList("open"), events);
                recent.location.run();
                assertEquals(Arrays.asList("open", "location"), events);
                assertTrue(file.delete());
                recent.run.run();
                assertTrue(file.mkdir());
                recent.location.run();
                assertEquals(Arrays.asList("open", "location", "unavailable", "unavailable"), events);
                assertTrue(file.delete());
            }
            assertNull(new FileActivity.Act("Folder", () -> {}).location);
        } finally {
            for (File child : dir.listFiles()) child.delete();
            dir.delete();
        }
    }

    private static final class MemPrefs implements SharedPreferences {
        final Map<String, Object> map = new HashMap<>();
        @Override public Map<String, ?> getAll() { return map; }
        @Override public String getString(String k, String d) { return map.containsKey(k) ? (String) map.get(k) : d; }
        @Override public Set<String> getStringSet(String k, Set<String> d) { return d; }
        @Override public int getInt(String k, int d) { return d; }
        @Override public long getLong(String k, long d) { return d; }
        @Override public float getFloat(String k, float d) { return d; }
        @Override public boolean getBoolean(String k, boolean d) { return d; }
        @Override public boolean contains(String k) { return map.containsKey(k); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public Editor edit() {
            return new Editor() {
                @Override public Editor putString(String k, String v) { map.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { return this; }
                @Override public Editor putInt(String k, int v) { map.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { map.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { map.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { map.put(k, v); return this; }
                @Override public Editor remove(String k) { map.remove(k); return this; }
                @Override public Editor clear() { map.clear(); return this; }
                @Override public boolean commit() { return true; }
                @Override public void apply() {}
            };
        }
    }

    @Test
    public void testAudioMarks_saveSortEditRemoveAndLimit() {
        MemPrefs prefs = new MemPrefs();
        File audio = new File("/storage/emulated/0/Music/audiobook.mp3");

        assertTrue(FmAudioMarks.save(prefs, audio, null, 120_000, "Chương 2"));
        assertTrue(FmAudioMarks.save(prefs, audio, null, 30_000, "Chương 1"));
        List<FmAudioMarks.Mark> list = FmAudioMarks.list(prefs, audio);
        assertEquals(2, list.size());
        assertEquals("Chương 1", list.get(0).title);
        assertEquals(30_000, list.get(0).position);
        assertEquals("Chương 2", list.get(1).title);

        assertTrue(FmAudioMarks.save(prefs, audio, list.get(0), list.get(0).position, "Mở đầu"));
        list = FmAudioMarks.list(prefs, audio);
        assertEquals("Mở đầu", list.get(0).title);

        assertTrue(FmAudioMarks.remove(prefs, audio, list.get(0)));
        assertEquals(1, FmAudioMarks.list(prefs, audio).size());

        for (int i = 1; i < FmAudioMarks.LIMIT; i++) {
            assertTrue("Should save mark #" + i, FmAudioMarks.save(prefs, audio, null, i * 1000, "M" + i));
        }
        assertEquals(FmAudioMarks.LIMIT, FmAudioMarks.list(prefs, audio).size());
        assertFalse("101st mark must be rejected", FmAudioMarks.save(prefs, audio, null, 999_999, "Overflow"));
    }

    @Test
    public void testReviewPlanRenames_prefixSuffixNumberAndConflicts() throws Exception {
        File dir = Files.createTempDirectory("fm_rename_test").toFile();
        try {
            File f1 = new File(dir, "baocao_cu.txt");
            File f2 = new File(dir, "ghichu_cu.txt");
            File existing = new File(dir, "01 moi_baocao_2026.txt");
            assertTrue(f1.createNewFile());
            assertTrue(f2.createNewFile());

            List<FmReview.Rename> plan = FmReview.planRenames(
                    Arrays.asList(f1, f2), "_cu", "", "moi_", "_2026", true);
            assertEquals(2, plan.size());
            assertNull(plan.get(0).issue);
            assertEquals("01 moi_baocao_2026.txt", plan.get(0).to.getName());
            assertEquals("02 moi_ghichu_2026.txt", plan.get(1).to.getName());

            assertTrue(plan.get(0).apply());
            assertTrue(plan.get(1).apply());
            assertTrue(existing.exists());
            assertTrue(new File(dir, "02 moi_ghichu_2026.txt").exists());

            File f3 = new File(dir, "baocao_cu.txt");
            assertTrue(f3.createNewFile());
            List<FmReview.Rename> conflictPlan = FmReview.planRenames(
                    Collections.singletonList(f3), "_cu", "", "moi_", "_2026", true);
            assertEquals(1, conflictPlan.size());
            assertNotNull("Expected existing target conflict", conflictPlan.get(0).issue);
            assertFalse(conflictPlan.get(0).apply());
            assertTrue(f3.exists());
            assertTrue(existing.exists());
            assertFalse(FmReview.renameWithoutOverwrite(existing, f3));
        } finally {
            for (File c : dir.listFiles()) c.delete();
            dir.delete();
        }
    }

    @Test
    public void testZipCancellationAndInvalidSourcePreserveOriginal() throws Exception {
        File dir = Files.createTempDirectory("fm_zip_safe").toFile();
        try {
            File zip = new File(dir, "archive.zip");
            try (ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(zip))) {
                zo.putNextEntry(new ZipEntry("folder/old.txt"));
                zo.write("original".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
            }
            byte[] original = Files.readAllBytes(zip.toPath());
            Method updateZip = FileOps.class.getDeclaredMethod("updateZip", FileOps.Job.class);
            updateZip.setAccessible(true);
            FileOps.Job j = new FileOps.Job();
            j.type = FileOps.UPDATE_ZIP;
            j.dest = zip;
            j.sources.add(new File(dir, "missing.txt"));
            assertThrows(java.lang.reflect.InvocationTargetException.class, () -> updateZip.invoke(null, j));
            assertArrayEquals(original, Files.readAllBytes(zip.toPath()));
            j.sources.clear();
            File source = new File(dir, "new.txt");
            Files.write(source.toPath(), new byte[]{1, 2, 3});
            j.sources.add(source);
            j.cancelled = true;
            assertThrows(java.lang.reflect.InvocationTargetException.class, () -> updateZip.invoke(null, j));
            assertArrayEquals(original, Files.readAllBytes(zip.toPath()));
            j.cancelled = false;
            j.sources.clear();
            j.sources.add(zip);
            assertThrows(java.lang.reflect.InvocationTargetException.class, () -> updateZip.invoke(null, j));
            assertArrayEquals(original, Files.readAllBytes(zip.toPath()));
            j.sources.clear();
            j.sources.add(source);
            j.zipFolder = "folder/";
            updateZip.invoke(null, j);
            try (ZipFile z = new ZipFile(zip)) {
                assertNotNull(z.getEntry("folder/old.txt"));
                assertNotNull(z.getEntry("folder/new.txt"));
            }
        } finally {
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    @Test
    public void testFileOps_updateZip_addAndAutoRenameDuplicate() throws Exception {
        File dir = Files.createTempDirectory("fm_zip_test").toFile();
        try {
            File zip = new File(dir, "archive.zip");
            try (ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(zip))) {
                zo.putNextEntry(new ZipEntry("doc.txt"));
                zo.write("old-content".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
            }

            File dup = new File(dir, "doc.txt");
            Files.write(dup.toPath(), "new-content".getBytes(StandardCharsets.UTF_8));
            File extra = new File(dir, "hello.txt");
            Files.write(extra.toPath(), "hello-meridian".getBytes(StandardCharsets.UTF_8));

            FileOps.Job job = new FileOps.Job();
            job.type = FileOps.UPDATE_ZIP;
            job.dest = zip;
            job.sources.add(dup);
            job.sources.add(extra);

            Method updateZip = FileOps.class.getDeclaredMethod("updateZip", FileOps.Job.class);
            updateZip.setAccessible(true);
            updateZip.invoke(null, job);

            assertEquals(1, job.renamed);
            try (ZipFile zf = new ZipFile(zip)) {
                assertNotNull("Original doc.txt preserved", zf.getEntry("doc.txt"));
                assertNotNull("Duplicate auto-renamed to doc (2).txt", zf.getEntry("doc (2).txt"));
                assertNotNull("New hello.txt added", zf.getEntry("hello.txt"));
                assertEquals("old-content", new String(zf.getInputStream(zf.getEntry("doc.txt")).readAllBytes(), StandardCharsets.UTF_8));
                assertEquals("new-content", new String(zf.getInputStream(zf.getEntry("doc (2).txt")).readAllBytes(), StandardCharsets.UTF_8));
                assertEquals("hello-meridian", new String(zf.getInputStream(zf.getEntry("hello.txt")).readAllBytes(), StandardCharsets.UTF_8));
            }
        } finally {
            for (File c : dir.listFiles()) c.delete();
            dir.delete();
        }
    }
}
