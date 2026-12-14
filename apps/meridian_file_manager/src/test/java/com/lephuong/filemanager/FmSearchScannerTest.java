package com.lephuong.filemanager;

import static org.junit.Assert.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class FmSearchScannerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void scansEmptyAndNestedFoldersWithoutUsingFileIndexOrFollowingLinks() throws Exception {
        File root = tmp.newFolder("tree");
        File nested = tmp.newFolder("tree", "visible", "empty");
        File hidden = tmp.newFolder("tree", "hidden");
        tmp.newFolder("tree", "hidden", "child");
        tmp.newFolder("tree", ".dot");
        tmp.newFolder("tree", "Android", "data", "example");
        tmp.newFile("tree/not-a-directory.txt");
        Files.createSymbolicLink(new File(root, "loop").toPath(), root.toPath());
        Files.createSymbolicLink(new File(root, "link").toPath(), tmp.newFolder("outside").toPath());
        AtomicBoolean indexOpened = new AtomicBoolean();
        FmLazyScanner scanner = new FmLazyScanner(() -> { indexOpened.set(true); return null; }, root,
                (path, name, size, mod) -> true, hidden::equals, false, 100, true);
        List<File> result = new ArrayList<>();
        for (int n = 0; n < 5 && scanner.hasMore(); n++) {
            result.addAll(scanner.loadNextBatch(1, false, null, null).remaining);
        }
        assertFalse(indexOpened.get());
        assertFalse(scanner.hasMore());
        assertEquals(2, result.size());
        assertEquals(new HashSet<>(Arrays.asList(nested, nested.getParentFile())), new HashSet<>(result));
    }

    @Test public void matchingFolderCanHaveNonMatchingParentAndLimitApplies() throws Exception {
        File root = tmp.newFolder("tree");
        File leaf = tmp.newFolder("tree", "parent", "target");
        FmLazyScanner scanner = new FmLazyScanner(null, root,
                (p, n, s, m) -> n.equals("target"), null, false, 1, true);
        FmLazyScanner.BatchResult batch = scanner.loadNextBatch(50, false, null, null);
        assertEquals(Arrays.asList(leaf), batch.remaining);
        assertFalse(batch.hasMore);
        assertTrue(scanner.reachedFolderLimit());
    }

    @Test public void cancellationDuringMatchingDropsPendingItemsAndEndsTraversal() throws Exception {
        File root = tmp.newFolder("tree");
        tmp.newFolder("tree", "parent", "child");
        AtomicBoolean cancel = new AtomicBoolean();
        FmLazyScanner scanner = new FmLazyScanner(null, root, (p, n, s, m) -> {
            cancel.set(true);
            return true;
        }, null, false, 100, true);
        FmLazyScanner.BatchResult batch = scanner.loadNextBatch(50, true, cancel::get,
                items -> fail("cancelled batch leaked"));
        assertTrue(batch.remaining.isEmpty());
        assertFalse(batch.hasMore);
        assertFalse(scanner.hasMore());
    }
}
