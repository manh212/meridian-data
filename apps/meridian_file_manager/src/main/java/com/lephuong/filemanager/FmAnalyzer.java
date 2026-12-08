package com.lephuong.filemanager;

import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Phân tích dung lượng thư mục (Storage Analyzer),
 * Tìm tệp trùng lặp theo kích thước + SHA-256 (Duplicate Finder),
 * và quét nhanh tệp vừa xuất hiện trong 15 phút qua.
 */
public final class FmAnalyzer {

    public static final class UsageEntry {
        public final File file;
        public final long bytes;
        public final int percent;

        public UsageEntry(File file, long bytes, int percent) {
            this.file = file;
            this.bytes = bytes;
            this.percent = percent;
        }
    }

    public static final class DuplicateGroup {
        public final String sha256;
        public final long fileSize;
        public final List<File> files; // Đã sắp xếp mới nhất trước

        public DuplicateGroup(String sha256, long fileSize, List<File> files) {
            this.sha256 = sha256;
            this.fileSize = fileSize;
            this.files = files;
        }

        public long reclaimableBytes() {
            return files.size() > 1 ? fileSize * (files.size() - 1L) : 0L;
        }
    }

    private FmAnalyzer() {}

    /** Tính dung lượng từng mục con trong root, sắp xếp từ lớn nhất xuống nhỏ nhất kèm %. */
    public static List<UsageEntry> analyzeStorage(File root) {
        List<UsageEntry> out = new ArrayList<>();
        if (root == null || !root.isDirectory()) return out;
        File[] children = root.listFiles();
        if (children == null || children.length == 0) return out;
        List<File> items = new ArrayList<>();
        List<Long> sizes = new ArrayList<>();
        long total = 0;
        for (File f : children) {
            long sz = f.isDirectory() ? dirSize(f, 0) : Math.max(0L, f.length());
            items.add(f);
            sizes.add(sz);
            total += sz;
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) order.add(i);
        final List<Long> szRef = sizes;
        Collections.sort(order, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) { return Long.compare(szRef.get(b), szRef.get(a)); }
        });
        for (int idx : order) {
            long sz = sizes.get(idx);
            int pct = total > 0 ? (int) Math.round(sz * 100.0 / total) : 0;
            out.add(new UsageEntry(items.get(idx), sz, pct));
        }
        return out;
    }

    private static long dirSize(File d, int depth) {
        if (depth > 16 || Fm.isSymlink(d)) return 0;
        File[] list = d.listFiles();
        if (list == null) return 0;
        long sum = 0;
        for (File f : list) {
            if (f.isDirectory()) {
                if (!Fm.isSymlink(f)) sum += dirSize(f, depth + 1);
            } else sum += Math.max(0L, f.length());
        }
        return sum;
    }

    /** Tìm tệp trùng lặp theo kích thước rồi xác minh chính xác bằng SHA-256. */
    public static List<DuplicateGroup> findDuplicates(File root, long minSizeBytes) {
        Map<Long, List<File>> bySize = new HashMap<>();
        collectFiles(root, minSizeBytes, bySize, 0);

        List<DuplicateGroup> groups = new ArrayList<>();
        for (Map.Entry<Long, List<File>> e : bySize.entrySet()) {
            if (e.getValue().size() < 2) continue;
            Map<String, List<File>> byHash = new HashMap<>();
            for (File f : e.getValue()) {
                String h = sha256(f);
                if (h == null) continue;
                List<File> bucket = byHash.get(h);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    byHash.put(h, bucket);
                }
                bucket.add(f);
            }
            for (Map.Entry<String, List<File>> he : byHash.entrySet()) {
                List<File> dup = he.getValue();
                if (dup.size() < 2) continue;
                Collections.sort(dup, new Comparator<File>() {
                    public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
                });
                groups.add(new DuplicateGroup(he.getKey(), e.getKey(), dup));
            }
        }
        Collections.sort(groups, new Comparator<DuplicateGroup>() {
            public int compare(DuplicateGroup a, DuplicateGroup b) {
                return Long.compare(b.reclaimableBytes(), a.reclaimableBytes());
            }
        });
        return groups;
    }

    private static void collectFiles(File dir, long minSize, Map<Long, List<File>> bySize, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 10 || Fm.isSymlink(dir)) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if ("Android".equals(n)) continue;
                collectFiles(f, minSize, bySize, depth + 1);
            } else {
                long sz = f.length();
                if (sz < minSize) continue;
                List<File> bucket = bySize.get(sz);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    bySize.put(sz, bucket);
                }
                bucket.add(f);
            }
        }
    }

    public static String sha256(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            try (FileInputStream in = new FileInputStream(f)) {
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Tìm tệp vừa tải về / vừa xuất hiện trong windowMs gần nhất (mặc định 15 phút). */
    public static List<File> recentArrivals(long windowMs, int limit) {
        long cutoff = System.currentTimeMillis() - windowMs;
        File root = Fm.internalRoot();
        File[] watchDirs = new File[]{
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                new File(root, "Pictures/Zalo"),
                new File(root, "Pictures/Screenshots"),
                new File(root, "DCIM/Camera"),
                new File(root, "Recordings/Meridian"),
                new File(root, "Zalo")
        };
        List<File> found = new ArrayList<>();
        for (File d : watchDirs) {
            if (d == null || !d.isDirectory()) continue;
            File[] list = d.listFiles();
            if (list == null) continue;
            for (File f : list) {
                if (f.isFile() && !f.getName().startsWith(".") && f.lastModified() >= cutoff) {
                    found.add(f);
                }
            }
        }
        Collections.sort(found, new Comparator<File>() {
            public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        return found.size() > limit ? found.subList(0, limit) : found;
    }
}
