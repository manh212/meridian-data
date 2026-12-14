package com.lephuong.filemanager;

import android.database.Cursor;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bộ quét tệp theo lô (lazy batch scanner) cho các danh mục Ảnh, Video, APK, Tài liệu, Tệp gần đây.
 *
 * - Mỗi lượt chỉ quét tối đa {@link #BATCH_SIZE} (50) tệp rồi tạm dừng ngay.
 * - Ở lượt đầu tiên, đẩy ngay nhóm tệp đầu tiên ({@link #EARLY_FLUSH_COUNT} mục hoặc sau {@link #EARLY_FLUSH_MS} ms)
 *   để giao diện hiển thị tức thì mà không chờ quét hết bộ nhớ.
 * - Khi người dùng cuộn gần cuối danh sách, gọi {@link #loadNextBatch} để âm thầm quét tiếp 50 mục nữa
 *   từ đúng vị trí đã dừng (Cursor của MediaStore hoặc ngăn xếp thư mục DFS dự phòng).
 */
final class FmLazyScanner {
    static final int BATCH_SIZE = 50;
    static final int EARLY_FLUSH_COUNT = 12;
    static final long EARLY_FLUSH_MS = 90L;
    static final int PREFETCH_THRESHOLD = 12;
    private static final int MAX_DEPTH = 64;
    static final int MAX_FOLDER_VISITS = 20_000;
    static final int MAX_FOLDER_RESULTS = 1_000;
    private static final int VISITS_PER_BATCH = 512;

    interface FileMatcher {
        boolean matches(String path, String name, long size, long modMs);
    }

    interface HiddenCheck {
        boolean isHidden(File file);
    }

    interface CancelCheck {
        boolean isCancelled();
    }

    interface CursorFactory {
        Cursor openCursor() throws Exception;
    }

    interface BatchSink {
        void onChunk(List<File> items);
    }

    static final class BatchResult {
        final List<File> remaining;
        final boolean hasMore;
        final int totalDelivered;

        BatchResult(List<File> remaining, boolean hasMore, int totalDelivered) {
            this.remaining = remaining;
            this.hasMore = hasMore;
            this.totalDelivered = totalDelivered;
        }
    }

    // Do not materialize an entire directory just to show the first page.
    private static final class DirFrame {
        final DirectoryStream<Path> stream;
        final Iterator<Path> entries;
        final int depth;

        DirFrame(File dir, int depth) throws IOException {
            stream = Files.newDirectoryStream(dir.toPath());
            entries = stream.iterator();
            this.depth = depth;
        }

        void close() {
            try { stream.close(); } catch (IOException ignored) {}
        }
    }

    private void descend(File directory, int depth) {
        try {
            dfsStack.push(new DirFrame(directory, depth));
        } catch (IOException | SecurityException inaccessible) {
            // An unreadable subtree must not prevent sibling results.
        }
    }

    private final CursorFactory cursorFactory;
    private final File fallbackRoot;
    private final FileMatcher matcher;
    private final HiddenCheck hiddenCheck;
    private final boolean includeDot;
    private final int totalLimit;
    private final boolean folders;
    private int folderVisits;
    private volatile boolean limited;

    boolean reachedFolderLimit() { return limited; }

    private Cursor cursor;
    private boolean cursorInitialized;
    private boolean cursorExhausted;
    private boolean fallbackInitialized;
    private boolean finished;
    private int deliveredCount;
    private final Deque<DirFrame> dfsStack = new ArrayDeque<>();
    private final Set<String> seenPaths = new HashSet<>();

    FmLazyScanner(
            CursorFactory cursorFactory,
            File fallbackRoot,
            FileMatcher matcher,
            HiddenCheck hiddenCheck,
            boolean includeDot,
            int totalLimit) {
        this(cursorFactory, fallbackRoot, matcher, hiddenCheck, includeDot, totalLimit, false);
    }

    FmLazyScanner(CursorFactory cursorFactory, File fallbackRoot, FileMatcher matcher,
                  HiddenCheck hiddenCheck, boolean includeDot, int totalLimit, boolean folders) {
        this.folders = folders;
        // MediaStore is not a directory index: even empty directories must be discoverable.
        this.cursorFactory = folders ? null : cursorFactory;
        this.fallbackRoot = fallbackRoot;
        this.matcher = matcher;
        this.hiddenCheck = hiddenCheck;
        this.includeDot = includeDot;
        int requested = totalLimit > 0 ? totalLimit : Integer.MAX_VALUE;
        this.totalLimit = folders ? Math.min(MAX_FOLDER_RESULTS, requested) : requested;
    }

    synchronized boolean hasMore() {
        return !finished && deliveredCount < totalLimit;
    }

    synchronized int getDeliveredCount() {
        return deliveredCount;
    }

    /**
     * Quét âm thầm lô tiếp theo tối đa {@code batchSize} mục.
     * Nếu {@code allowEarlyFlush} là true (lô đầu tiên), sẽ gọi {@code sink.onChunk} ngay khi có nhóm tệp đầu.
     */
    synchronized BatchResult loadNextBatch(int batchSize, boolean allowEarlyFlush, CancelCheck cancel, BatchSink sink) {
        if (finished || deliveredCount >= totalLimit || isCancelled(cancel)) {
            finished = true;
            closeResourcesLocked();
            return new BatchResult(new ArrayList<File>(), false, deliveredCount);
        }

        int target = Math.min(batchSize > 0 ? batchSize : BATCH_SIZE, totalLimit - deliveredCount);
        List<File> pending = new ArrayList<>(Math.min(target, BATCH_SIZE));
        int collectedInBatch = 0;
        boolean flushedEarly = false;
        long startMs = System.currentTimeMillis();

        // Giai đoạn 1: Đọc dần từ MediaStore Cursor (nếu có)
        if (!cursorExhausted) {
            if (!cursorInitialized) {
                cursorInitialized = true;
                if (cursorFactory != null) {
                    try {
                        cursor = cursorFactory.openCursor();
                    } catch (Throwable ignored) {
                        cursor = null;
                    }
                }
                if (cursor == null) {
                    cursorExhausted = true;
                }
            }
            while (cursor != null && collectedInBatch < target && !isCancelled(cancel)) {
                boolean moved;
                try {
                    moved = cursor.moveToNext();
                } catch (Throwable ignored) {
                    moved = false;
                }
                if (!moved) {
                    cursorExhausted = true;
                    closeCursorLocked();
                    break;
                }
                String p;
                long size;
                long modMs;
                try {
                    p = cursor.getString(0);
                    size = cursor.getLong(1);
                    modMs = cursor.getLong(2) * 1000L;
                } catch (Throwable ignored) {
                    continue;
                }
                if (p == null) continue;
                if ((!includeDot && p.contains("/.")) || p.contains("/Android/data/") || p.contains("/Android/obb/")) {
                    continue;
                }
                int slash = p.lastIndexOf('/');
                String n = slash >= 0 ? p.substring(slash + 1) : p;
                if (!matcher.matches(p, n, size, modMs)) continue;
                File f = new File(p);
                if (isHidden(f) || Files.isSymbolicLink(f.toPath()) || !f.isFile()) continue;
                if (!seenPaths.add(p)) continue;

                pending.add(f);
                collectedInBatch++;
                deliveredCount++;

                if (allowEarlyFlush && !flushedEarly && sink != null
                        && (pending.size() >= EARLY_FLUSH_COUNT
                        || (!pending.isEmpty() && System.currentTimeMillis() - startMs >= EARLY_FLUSH_MS))) {
                    flushedEarly = true;
                    sink.onChunk(new ArrayList<>(pending));
                    pending.clear();
                }
            }
        }

        // Giai đoạn 2: Dự phòng quét trực tiếp bộ nhớ bằng DFS tạm dừng được (chỉ khi MediaStore không có gì)
        if (cursorExhausted && deliveredCount == 0 && !fallbackInitialized && !isCancelled(cancel)) {
            fallbackInitialized = true;
            if (fallbackRoot != null && !isHidden(fallbackRoot) && !Files.isSymbolicLink(fallbackRoot.toPath())
                    && fallbackRoot.isDirectory()) descend(fallbackRoot, 0);
        }

        if (fallbackInitialized && !isCancelled(cancel)) {
            int visited = 0;
            while (!dfsStack.isEmpty() && collectedInBatch < target && !isCancelled(cancel)) {
                if (folders && visited >= VISITS_PER_BATCH) break;
                DirFrame frame = dfsStack.peek();
                File f;
                try {
                    f = frame.entries.hasNext() ? frame.entries.next().toFile() : null;
                } catch (java.nio.file.DirectoryIteratorException | SecurityException inaccessible) {
                    f = null;
                }
                if (f == null) {
                    dfsStack.pop().close();
                    continue;
                }
                visited++;
                if (folders && ++folderVisits > MAX_FOLDER_VISITS) {
                    limited = true;
                    break;
                }
                String n = f.getName();
                if ((!includeDot && n.startsWith(".")) || isHidden(f) || Files.isSymbolicLink(f.toPath())) continue;
                boolean dir = f.isDirectory();
                if (dir) {
                    if ("Android".equalsIgnoreCase(n) || frame.depth >= MAX_DEPTH || isCancelled(cancel)) continue;
                    descend(f, frame.depth + 1);
                }
                if (dir != folders || (!dir && !f.isFile())) continue;
                String path = f.getAbsolutePath();
                if (!matcher.matches(path, n, dir ? 0 : f.length(), f.lastModified())) continue;
                if (!seenPaths.add(path) || isCancelled(cancel)) continue;
                pending.add(f);
                collectedInBatch++;
                deliveredCount++;
                if (allowEarlyFlush && !flushedEarly && sink != null
                        && (pending.size() >= EARLY_FLUSH_COUNT
                        || System.currentTimeMillis() - startMs >= EARLY_FLUSH_MS)) {
                    flushedEarly = true;
                    sink.onChunk(new ArrayList<>(pending));
                    pending.clear();
                }
            }
        }

        if (isCancelled(cancel)) {
            finished = true;
            closeResourcesLocked();
            return new BatchResult(new ArrayList<File>(), false, deliveredCount);
        }

        boolean moreRemaining;
        if (folders && deliveredCount >= totalLimit && !dfsStack.isEmpty()) limited = true;
        if (limited || deliveredCount >= totalLimit) {
            moreRemaining = false;
        } else if (!cursorExhausted) {
            moreRemaining = true;
        } else if (fallbackInitialized) {
            moreRemaining = !dfsStack.isEmpty();
        } else {
            moreRemaining = false;
        }

        if (!moreRemaining) {
            finished = true;
            closeResourcesLocked();
        }

        return new BatchResult(pending, moreRemaining, deliveredCount);
    }

    synchronized void close() {
        finished = true;
        closeResourcesLocked();
    }

    private void closeCursorLocked() {
        if (cursor != null) {
            try {
                cursor.close();
            } catch (Throwable ignored) {
            }
            cursor = null;
        }
    }

    private void closeResourcesLocked() {
        closeCursorLocked();
        while (!dfsStack.isEmpty()) dfsStack.pop().close();
    }

    private boolean isHidden(File f) {
        return hiddenCheck != null && hiddenCheck.isHidden(f);
    }

    private static boolean isCancelled(CancelCheck cancel) {
        return cancel != null && cancel.isCancelled();
    }
}
