package com.lephuong.filemanager;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FmLazyScannerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File createFiles(int count) throws IOException {
        File root = tmp.newFolder("storage");
        File dirA = new File(root, "DCIM");
        File dirB = new File(root, "Download");
        assertTrue(dirA.mkdirs());
        assertTrue(dirB.mkdirs());
        for (int i = 0; i < count; i++) {
            File parent = (i % 2 == 0) ? dirA : dirB;
            File f = new File(parent, "photo_" + i + ".jpg");
            assertTrue(f.createNewFile());
        }
        return root;
    }

    @Test
    public void loads50PerBatchWithEarlyFlushAndNoDuplicates() throws Exception {
        File root = createFiles(130);
        FmLazyScanner scanner = new FmLazyScanner(
                null,
                root,
                new FmLazyScanner.FileMatcher() {
                    @Override
                    public boolean matches(String path, String name, long size, long modMs) {
                        return name.endsWith(".jpg");
                    }
                },
                null,
                false,
                Integer.MAX_VALUE);

        final List<File> earlyItems = new ArrayList<>();
        FmLazyScanner.BatchResult batch1 = scanner.loadNextBatch(
                FmLazyScanner.BATCH_SIZE,
                true,
                null,
                new FmLazyScanner.BatchSink() {
                    @Override
                    public void onChunk(List<File> items) {
                        earlyItems.addAll(items);
                    }
                });

        assertEquals(FmLazyScanner.EARLY_FLUSH_COUNT, earlyItems.size());
        assertEquals(FmLazyScanner.BATCH_SIZE - FmLazyScanner.EARLY_FLUSH_COUNT, batch1.remaining.size());
        assertEquals(50, batch1.totalDelivered);
        assertTrue(batch1.hasMore);

        FmLazyScanner.BatchResult batch2 = scanner.loadNextBatch(FmLazyScanner.BATCH_SIZE, false, null, null);
        assertEquals(50, batch2.remaining.size());
        assertEquals(100, batch2.totalDelivered);
        assertTrue(batch2.hasMore);

        FmLazyScanner.BatchResult batch3 = scanner.loadNextBatch(FmLazyScanner.BATCH_SIZE, false, null, null);
        assertEquals(30, batch3.remaining.size());
        assertEquals(130, batch3.totalDelivered);
        assertFalse(batch3.hasMore);
        assertFalse(scanner.hasMore());

        Set<String> unique = new HashSet<>();
        for (File f : earlyItems) unique.add(f.getAbsolutePath());
        for (File f : batch1.remaining) unique.add(f.getAbsolutePath());
        for (File f : batch2.remaining) unique.add(f.getAbsolutePath());
        for (File f : batch3.remaining) unique.add(f.getAbsolutePath());
        assertEquals(130, unique.size());
        scanner.close();
    }

    @Test
    public void respectsTotalLimitAcrossBatches() throws Exception {
        File root = createFiles(90);
        FmLazyScanner scanner = new FmLazyScanner(
                null,
                root,
                new FmLazyScanner.FileMatcher() {
                    @Override
                    public boolean matches(String path, String name, long size, long modMs) {
                        return name.endsWith(".jpg");
                    }
                },
                null,
                false,
                65);

        FmLazyScanner.BatchResult b1 = scanner.loadNextBatch(FmLazyScanner.BATCH_SIZE, false, null, null);
        assertEquals(50, b1.remaining.size());
        assertTrue(b1.hasMore);

        FmLazyScanner.BatchResult b2 = scanner.loadNextBatch(FmLazyScanner.BATCH_SIZE, false, null, null);
        assertEquals(15, b2.remaining.size());
        assertEquals(65, b2.totalDelivered);
        assertFalse(b2.hasMore);
        scanner.close();
    }

    @Test
    public void stopsImmediatelyWhenCancelled() throws Exception {
        File root = createFiles(80);
        final AtomicBoolean cancelled = new AtomicBoolean(true);
        FmLazyScanner scanner = new FmLazyScanner(
                null,
                root,
                new FmLazyScanner.FileMatcher() {
                    @Override
                    public boolean matches(String path, String name, long size, long modMs) {
                        return name.endsWith(".jpg");
                    }
                },
                null,
                false,
                Integer.MAX_VALUE);

        FmLazyScanner.BatchResult b1 = scanner.loadNextBatch(
                FmLazyScanner.BATCH_SIZE,
                false,
                new FmLazyScanner.CancelCheck() {
                    @Override
                    public boolean isCancelled() {
                        return cancelled.get();
                    }
                },
                null);
        assertEquals(0, b1.remaining.size());
        assertFalse(b1.hasMore);
        assertFalse(scanner.hasMore());
    }
}
