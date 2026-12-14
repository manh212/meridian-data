package com.lephuong.filemanager;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.zip.ZipFile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Integration tests only use disposable files; no device or activity is needed. */
public final class FmTransferTest {
    @Rule public final TemporaryFolder sandbox = new TemporaryFolder();

    private static final class Responses extends FileOps.Job {
        private final ArrayDeque<Integer> answers = new ArrayDeque<>();
        Responses(int type, File source, File dest, Integer... replies) {
            this.type = type;
            sources.add(source);
            this.dest = dest;
            answers.addAll(Arrays.asList(replies));
        }
        @Override synchronized int ask(String name, boolean sourceDir, boolean targetDir) {
            return answers.remove();
        }
    }

    private static File write(File dir, String name, String text) throws IOException {
        return Files.writeString(new File(dir, name).toPath(), text).toFile();
    }

    private static String read(File f) throws IOException {
        return Files.readString(f.toPath());
    }

    private static void run(String name, FileOps.Job j) throws Exception {
        Method method = FileOps.class.getDeclaredMethod(name, FileOps.Job.class);
        method.setAccessible(true);
        try {
            method.invoke(null, j);
        } catch (InvocationTargetException ex) {
            throw (Exception) ex.getCause();
        }
    }

    @Test public void fileNeverReplacesFolderOrConverselyEvenWithReplaceAnswer() throws Exception {
        File a = sandbox.newFolder("a"), b = sandbox.newFolder("b");
        File src = write(a, "notes", "new");
        File folder = sandbox.newFolder("b", "notes");
        File child = write(folder, "old", "original");
        for (int type : new int[]{FileOps.COPY, FileOps.MOVE}) {
            assertThrows(IOException.class, () -> run("transfer", new Responses(type, src, b, FileOps.REPLACE)));
            assertThrows(IOException.class, () -> run("transfer", new Responses(type, folder, a, FileOps.REPLACE)));
            assertEquals("original", read(child));
            assertEquals("new", read(src));
        }
        FileOps.Job j = new FileOps.Job();
        j.conflictTypeMismatch = true;
        j.answer(FileOps.REPLACE, true);
        assertTrue(j.cancelled);
    }

    @Test public void nestedMismatchNeverDeletesFolder() throws Exception {
        File a = sandbox.newFolder("a","docs"), b = sandbox.newFolder("b");
        File src = write(a, "notes", "new");
        File child = write(sandbox.newFolder("b","docs","notes"), "old", "original");
        Responses j = new Responses(FileOps.MOVE, a, b, FileOps.REPLACE, FileOps.REPLACE);
        assertThrows(IOException.class, () -> run("transfer", j));
        assertEquals("original", read(child));
        assertEquals("new", read(src));
        assertTrue(j.moved.isEmpty());
    }

    @Test public void failedOrCancelledReplacementKeepsBothOriginalsAndCleansStaging() throws Exception {
        File src = write(sandbox.newFolder("a"), "report", "new content");
        File b = sandbox.newFolder("b"), target = write(b, "report", "old");
        File prior = write(b, ".report.dangchep", "unrelated");
        for (int type : new int[]{FileOps.COPY, FileOps.MOVE}) {
            File changed = new File(src.getPath()) {
                @Override public long length() { return super.length() + 1; }
            };
            Responses failed = new Responses(type, changed, b, FileOps.REPLACE);
            assertThrows(IOException.class, () -> run("transfer", failed));
            assertTrue(failed.doneBytes > 0);
            assertFalse(failed.ok);
            assertTrue(failed.moved.isEmpty());
            assertTrue(failed.created.isEmpty());
            assertEquals("old", read(target));
            final Responses cancelled = new Responses(type, src, b, FileOps.REPLACE);
            cancelled.sources.set(0, new File(src.getPath()) {
                @Override public long lastModified() {
                    if (cancelled.doneBytes > 0) cancelled.cancelled = true;
                    return super.lastModified();
                }
            });
            assertThrows(InterruptedException.class, () -> run("transfer", cancelled));
            assertEquals("new content", read(src));
            assertEquals("old", read(target));
            assertEquals("unrelated", read(prior));
            assertEquals(2, b.list().length);
        }
    }

    @Test public void finalAtomicPublishFailureDoesNotDeleteOriginal() throws Exception {
        File src = write(sandbox.newFolder("src"), "record", "new");
        File b = sandbox.newFolder("dest"), original = write(b, "record", "keep");
        File missingParentAtCommit = new File(original.getPath()) {
            @Override public java.nio.file.Path toPath() {
                return b.toPath().resolve("unavailable").resolve(getName());
            }
        };
        Class<?> snapshot = Class.forName(FileOps.class.getName() + "$Source");
        java.lang.reflect.Constructor<?> ctor = snapshot.getDeclaredConstructor(File.class);
        ctor.setAccessible(true);
        Object input = ctor.newInstance(src);
        Method copy = FileOps.class.getDeclaredMethod("copyFile", FileOps.Job.class, snapshot, File.class, boolean.class);
        copy.setAccessible(true);
        Responses j = new Responses(FileOps.MOVE, src, b, FileOps.REPLACE);
        InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                () -> copy.invoke(null, j, input, missingParentAtCommit, true));
        assertTrue(failure.getCause() instanceof IOException);
        assertEquals(src.length(), j.doneBytes);
        assertTrue(j.message.isEmpty());
        assertEquals("keep", read(original));
        assertEquals("new", read(src));
        assertEquals(1, b.list().length);
    }

    @Test public void successfulReplaceIsNotUndoAsNewFile() throws Exception {
        File src = write(sandbox.newFolder("a"), "note", "new");
        File b = sandbox.newFolder("b"), old = write(b, "note", "old");
        Responses copy = new Responses(FileOps.COPY, src, b, FileOps.REPLACE);
        run("transfer", copy);
        assertEquals("new", read(old));
        assertTrue(copy.created.isEmpty());
        write(src.getParentFile(), "note", "move");
        Responses move = new Responses(FileOps.MOVE, src, b, FileOps.REPLACE);
        run("transfer", move);
        assertEquals("move", read(old));
        assertFalse(src.exists());
        assertArrayEquals(new String[]{src.getPath(), old.getPath()}, move.moved.get(0));
    }

    @Test public void nestedSkipsCannotCreateNegativeCountOrDeleteSource() throws Exception {
        File a = sandbox.newFolder("a", "reports"), b = sandbox.newFolder("b");
        File dst = sandbox.newFolder("b", "reports");
        for (String name : Arrays.asList("A", "B")) {
            write(a, name, "incoming");
            write(dst, name, "old");
        }
        Responses j = new Responses(FileOps.MOVE, a, b, FileOps.REPLACE, FileOps.SKIP, FileOps.SKIP);
        run("transfer", j);
        assertEquals("Đã di chuyển 0 mục", j.message);
        assertEquals(2, j.skipped);
        assertEquals(2, a.list().length);
        assertEquals("old", read(new File(dst, "A")));
        assertTrue(j.moved.isEmpty());
    }

    @Test public void unreadableFolderFailsCopyMoveAndArchive() throws Exception {
        File a = sandbox.newFolder("reports"), b = sandbox.newFolder("b");
        File f = write(a, "report", "source");
        File unreadable = new File(a.getPath()) {
            @Override public File[] listFiles() { return null; }
        };
        assertThrows(IOException.class, () -> FileOps.transferWithoutOverwrite(Arrays.asList(unreadable), b, false));
        sandbox.newFolder("b", "reports"); // merge forces copy even on the same volume
        assertThrows(IOException.class, () -> run("transfer", new Responses(FileOps.MOVE, unreadable, b, FileOps.REPLACE)));
        for (String password : new String[]{null, "test"}) {
            Responses j = new Responses(FileOps.ZIP, unreadable, new File(b, "reports.zip"));
            j.password = password;
            assertThrows(IOException.class, () -> FileOps.createZip(j));
            assertFalse(j.dest.exists());
        }
        assertEquals("source", read(f));
        assertEquals(1, b.list().length);
    }

    @Test public void zipRechecksSourceAfterCountingAndDoesNotReplaceOtherFiles() throws Exception {
        File a = sandbox.newFolder("reports"), b = sandbox.newFolder("b");
        write(a, "note", "sample");
        File changed = new File(a.getPath()) {
            private int calls;
            @Override public File[] listFiles() { return ++calls == 1 ? super.listFiles() : null; }
        };
        File zip = new File(b, "reports.zip");
        assertThrows(IOException.class, () -> FileOps.createZip(new Responses(FileOps.ZIP, changed, zip)));
        assertFalse(zip.exists());
        FileOps.createZip(new Responses(FileOps.ZIP, a, zip));
        try (ZipFile z = new ZipFile(zip)) {
            assertNotNull(z.getEntry("reports/note"));
        }
        byte[] original = Files.readAllBytes(zip.toPath());
        for (String password : new String[]{null, "test"}) {
            Responses j = new Responses(FileOps.ZIP, a, zip);
            j.password = password;
            assertThrows(IOException.class, () -> FileOps.createZip(j));
            assertArrayEquals(original, Files.readAllBytes(zip.toPath()));
            assertEquals(1, b.list().length);
        }
    }

    @Test public void hiddenFileIsIncludedInEncryptedBackup() throws Exception {
        File a = sandbox.newFolder("docs"), b = sandbox.newFolder("b");
        File hidden = write(a, ".memo", "personal");
        File target = new File(b, "backup.zip");
        Responses j = new Responses(FileOps.ZIP, hidden, target);
        j.password = "test";
        FileOps.createZip(j);
        assertEquals(".memo", FmZip.list(target).get(0).name);
        assertEquals("personal", read(hidden));
    }

    @Test public void assistantKeepsBothAndMovesCompleteDirectory() throws Exception {
        File a = sandbox.newFolder("a","folder"), b = sandbox.newFolder("b");
        File f = write(a, "readme.txt", "source");
        File old = write(b, f.getName(), "old");
        assertEquals(1, FileOps.transferWithoutOverwrite(Arrays.asList(f), b, false));
        assertEquals("old", read(old));
        assertEquals("source", read(new File(b, "readme (2).txt")));
        assertEquals(1, FileOps.transferWithoutOverwrite(Arrays.asList(a), b, true));
        assertFalse(a.exists());
        assertEquals("source", read(new File(b, "folder/readme.txt")));
    }

    @Test public void undoUsesExactTargetsAndLeavesConflictingItemsInPlace() throws Exception {
        File a = sandbox.newFolder("a"), b = sandbox.newFolder("b"), c = sandbox.newFolder("c");
        File first = write(c,"one (2)", "1"), second = write(c,"two", "2"), third = write(c,"three", "3");
        File orig1 = new File(a, "one"), orig2 = new File(b, "two"), occupied = write(a,"three","unrelated");
        Responses j = new Responses(FileOps.MOVE, first, null);
        j.sources.addAll(Arrays.asList(second, third));
        j.undoTargets.addAll(Arrays.asList(orig1, orig2, occupied));
        assertThrows(IOException.class, () -> run("work", j));
        assertEquals("1", read(orig1));
        assertEquals("2", read(orig2));
        assertEquals("3", read(third));
        assertEquals("unrelated", read(occupied));
        assertEquals(2, j.moved.size());
        assertEquals(1, j.skipped);
    }
}
