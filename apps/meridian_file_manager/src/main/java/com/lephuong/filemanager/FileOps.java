package com.lephuong.filemanager;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * BỘ MÁY THAO TÁC TỆP
 * Chép, di chuyển, xoá, đưa vào thùng rác, nén và giải nén. Chạy ở luồng nền, mỗi lúc một việc.
 * Giống Windows: tính trước tổng dung lượng, báo phần trăm, tốc độ, thời gian còn lại,
 * hỏi khi trùng tên (Thay thế, Bỏ qua, Giữ cả hai, áp dụng cho tất cả), tạm dừng và huỷ được.
 */
public class FileOps {

    public static final int COPY = 1, MOVE = 2, DELETE = 3, TRASH = 4, ZIP = 5, UNZIP = 6, RESTORE = 7, EMPTY_TRASH = 8,
            EXTRACT = 9, MERGE_APK = 10, UPDATE_ZIP = 11, BATCH_RENAME = 12;
    public static final int ASK = 0, REPLACE = 1, SKIP = 2, KEEP_BOTH = 3, CANCEL = 4;

    public interface Listener {
        void onProgress(Job j);
        void onConflict(Job j);
        void onDone(Job j);
    }

    public static class Job {
        public int type;
        public String title = "";
        public List<File> sources = new ArrayList<>();
        public File dest;                    // thư mục đích, hoặc tệp ZIP khi nén
        public List<String> ids = new ArrayList<>(); // mã trong thùng rác (khôi phục)
        public boolean shareAfter;           // nén xong thì chia sẻ (chia sẻ thư mục)
        public String password;              // nén hoặc giải nén có mật khẩu
        public String zipFolder = "";
        public int renamed;
        public final List<FmReview.Rename> renames = new ArrayList<>();

        public volatile boolean cancelled, paused, finished, ok;
        public volatile long totalBytes, doneBytes;
        public volatile int totalItems, doneItems, skipped;
        public volatile String current = "";
        public long startTime;
        public String message = "";
        public final List<String> errors = new ArrayList<>();

        // Hỏi khi trùng tên
        public volatile String conflictName;
        public volatile boolean conflictIsDir;
        private int conflictAll = ASK;
        private int answer = -1;

        // Để hoàn tác
        public final List<String[]> moved = new ArrayList<>();   // {từ, đến}
        public final List<String> created = new ArrayList<>();   // mục mới tạo ra (chép, nén, giải nén)
        public final List<String> trashed = new ArrayList<>();   // mã trong thùng rác

        public int percent() {
            if (totalBytes > 0) return (int) Math.min(100, doneBytes * 100 / totalBytes);
            if (totalItems > 0) return Math.min(100, doneItems * 100 / totalItems);
            return 0;
        }

        /** "còn khoảng 2 phút", hoặc rỗng khi chưa đủ dữ liệu. */
        public String eta() {
            long el = System.currentTimeMillis() - startTime;
            if (el < 3000 || doneBytes <= 0 || totalBytes <= 0) return "";
            long remain = (long) ((totalBytes - doneBytes) * (el / (double) doneBytes));
            if (remain < 5000) return "sắp xong";
            return "còn khoảng " + Fm.duration((remain / 5000 + 1) * 5000);
        }

        public String speed() {
            long el = System.currentTimeMillis() - startTime;
            if (el < 2000 || doneBytes <= 0) return "";
            return Fm.size(doneBytes * 1000 / el) + " mỗi giây";
        }

        public String status() {
            StringBuilder b = new StringBuilder(title).append(", ").append(percent()).append(" phần trăm");
            if (paused) b.append(", đang tạm dừng");
            String e = eta();
            if (e.length() > 0 && !paused) b.append(", ").append(e);
            return b.toString();
        }

        synchronized int ask(String name, boolean isDir) throws InterruptedException {
            if (conflictAll != ASK) return conflictAll;
            conflictName = name;
            conflictIsDir = isDir;
            answer = -1;
            postConflict(this);
            while (answer < 0 && !cancelled) wait(500);
            conflictName = null;
            return cancelled ? CANCEL : answer;
        }

        public synchronized void answer(int a, boolean all) {
            if (all && a != CANCEL) conflictAll = a;
            answer = a;
            if (a == CANCEL) cancelled = true;
            notifyAll();
        }
    }

    private static final Handler main = initMain();
    private static Handler initMain() {
        try { return Looper.getMainLooper() != null ? new Handler(Looper.getMainLooper()) : null; }
        catch (RuntimeException ignored) { return null; }
    }
    public static volatile Job current;
    private static Listener listener;
    private static Context app;

    public static void setListener(Listener l) {
        listener = l;
        Job j = current;
        if (l != null && j != null && !j.finished && j.conflictName != null) l.onConflict(j);
    }

    public static boolean busy() {
        Job j = current;
        return j != null && !j.finished;
    }

    private static void postConflict(final Job j) {
        main.post(new Runnable() {
            public void run() {
                if (listener != null) listener.onConflict(j);
                FileOpService.update(app, j);
            }
        });
    }

    /** Bắt đầu một việc. Trả về false nếu đang có việc khác chạy. */
    public static boolean start(Context c, final Job j) {
        if (busy()) return false;
        app = c.getApplicationContext();
        j.startTime = System.currentTimeMillis();
        current = j;
        final BroadcastReceiver opCtrl = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                if (j.finished || intent == null) return;
                String op = intent.getStringExtra("op");
                if ("pause".equals(op)) {
                    j.paused = !j.paused;
                    FileOpService.update(app, j);
                } else if ("cancel".equals(op)) {
                    j.cancelled = true;
                    j.answer(CANCEL, false);
                }
            }
        };
        try {
            IntentFilter f = new IntentFilter(FileOpService.ACTION_OP_CONTROL);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(opCtrl, f, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(opCtrl, f);
        } catch (Exception ignored) {
        }
        FileOpService.start(app, j.title);
        final Runnable tick = new Runnable() {
            public void run() {
                if (j.finished) return;
                if (listener != null) listener.onProgress(j);
                FileOpService.update(app, j);
                main.postDelayed(this, 1000);
            }
        };
        main.postDelayed(tick, 1000);
        new Thread(new Runnable() {
            public void run() {
                try {
                    work(j);
                    j.ok = !j.cancelled;
                } catch (Throwable t) {
                    j.ok = false;
                    if (!j.cancelled) {
                        j.errors.add(t.getMessage() == null ? t.toString() : t.getMessage());
                        FmLog.log(app, "Thao tác: " + j.title, FmLog.stack(t), false);
                    }
                }
                j.finished = true;
                scan(j);
                main.post(new Runnable() {
                    public void run() {
                        try {
                            app.unregisterReceiver(opCtrl);
                        } catch (Exception ignored) {
                        }
                        if (current == j) current = null;
                        FileOpService.finish(app, j);
                        if (listener != null) listener.onDone(j);
                    }
                });
            }
        }, "FileOps").start();
        return true;
    }

    // =====================================================================

    private static void work(Job j) throws Exception {
        switch (j.type) {
            case COPY:
            case MOVE:
                countAll(j);
                if (j.type == COPY || !sameVolume(j)) checkSpace(j.dest, j.totalBytes);
                for (File s : j.sources) {
                    checkStop(j);
                    if (j.type == COPY) copyTop(j, s);
                    else moveTop(j, s);
                }
                j.doneBytes = j.totalBytes;
                j.message = (j.type == COPY ? "Đã chép " : "Đã di chuyển ") + (j.sources.size() - j.skipped) + " mục";
                break;
            case DELETE:
                countAll(j);
                for (File s : j.sources) {
                    checkStop(j);
                    j.current = s.getName();
                    deleteRec(j, s);
                }
                j.message = "Đã xoá vĩnh viễn " + j.sources.size() + " mục";
                break;
            case TRASH:
                j.totalItems = j.sources.size();
                for (File s : j.sources) {
                    checkStop(j);
                    j.current = s.getName();
                    j.trashed.add(Trash.put(app, s));
                    j.doneItems++;
                }
                j.message = "Đã chuyển " + j.sources.size() + " mục vào thùng rác";
                break;
            case RESTORE:
                j.totalItems = j.ids.size();
                for (String id : j.ids) {
                    checkStop(j);
                    String to = Trash.restore(app, id);
                    if (to != null) j.created.add(to);
                    j.doneItems++;
                }
                j.message = "Đã khôi phục " + j.ids.size() + " mục";
                break;
            case EMPTY_TRASH:
                j.totalItems = j.ids.size();
                for (String id : j.ids) {
                    checkStop(j);
                    Trash.remove(app, id, true);
                    j.doneItems++;
                }
                j.message = "Đã xoá vĩnh viễn " + j.ids.size() + " mục trong thùng rác";
                break;
            case ZIP:
                countAll(j);
                checkSpace(j.dest.getParentFile(), j.totalBytes);
                if (j.password != null) FmZip.writeEncrypted(j);
                else zip(j);
                j.message = "Đã nén thành " + j.dest.getName() + (j.password != null ? ", có mật khẩu" : "");
                break;
            case EXTRACT:
                FmArchive.extract(j);
                j.message = "Đã giải nén vào thư mục " + j.dest.getName();
                break;
            case MERGE_APK:
                FmApk.merge(app, j);
                j.message = "Đã hợp nhất thành " + j.dest.getName() + ". Chạm đúp tệp đó để cài";
                break;
            case UPDATE_ZIP:
                updateZip(j);
                break;
            case BATCH_RENAME:
                j.totalItems = j.renames.size();
                for (FmReview.Rename row : j.renames) {
                    checkStop(j);
                    j.current = row.from.getName();
                    if (row.apply()) j.moved.add(new String[]{row.from.getAbsolutePath(), row.to.getAbsolutePath()});
                    else j.skipped++;
                    j.doneItems++;
                }
                j.message = "Đã đổi tên " + j.moved.size() + " mục";
                break;
            case UNZIP:
                if (j.password != null || FmZip.hasZip4j()) FmZip.extractAll(j);
                else unzip(j);
                j.message = "Đã giải nén vào thư mục " + j.dest.getName();
                break;
        }
    }

    private static void checkStop(Job j) throws Exception {
        while (j.paused && !j.cancelled) Thread.sleep(200);
        if (j.cancelled) throw new InterruptedException("Đã huỷ");
    }

    private static void countAll(Job j) {
        long[] counts = new long[2];
        long total = 0;
        for (File s : j.sources) {
            if (s.isDirectory()) {
                counts[1]++;
                total += Fm.folderSize(s, counts, 0);
            } else {
                counts[0]++;
                total += s.length();
            }
        }
        j.totalBytes = total;
        j.totalItems = (int) (counts[0] + counts[1]);
    }

    private static boolean sameVolume(Job j) {
        if (j.sources.isEmpty()) return true;
        Fm.Volume a = Fm.volumeOf(app, j.sources.get(0)), b = Fm.volumeOf(app, j.dest);
        return a != null && b != null && Fm.canon(a.root).equals(Fm.canon(b.root));
    }

    private static void checkSpace(File dir, long need) throws IOException {
        if (dir == null) return;
        long free = dir.getUsableSpace();
        if (free > 0 && free < need) {
            throw new IOException("Không đủ chỗ trống. Cần " + Fm.size(need) + ", còn " + Fm.size(free));
        }
    }

    // ----- Chép -----

    private static void copyTop(Job j, File src) throws Exception {
        if (Fm.inside(j.dest, src)) throw new IOException("Không thể dán " + src.getName() + " vào chính nó hoặc thư mục con của nó");
        File target = new File(j.dest, src.getName());
        if (Fm.canon(target).equals(Fm.canon(src))) {
            target = Fm.unique(j.dest, src.getName()); // chép vào chính thư mục đang chứa: tạo bản sao
        } else if (target.exists()) {
            int a = j.ask(src.getName(), target.isDirectory());
            if (a == CANCEL) throw new InterruptedException("Đã huỷ");
            if (a == SKIP) {
                j.skipped++;
                j.doneBytes += src.isDirectory() ? 0 : src.length();
                return;
            }
            if (a == KEEP_BOTH) target = Fm.unique(j.dest, src.getName());
            else if (a == REPLACE && !(src.isDirectory() && target.isDirectory())) deleteRec(null, target);
        }
        boolean existed = target.exists();
        copyRec(j, src, target, 0);
        if (!existed) j.created.add(target.getAbsolutePath());
    }

    private static boolean copyRec(Job j, File src, File dst, int depth) throws Exception {
        checkStop(j);
        if (depth > 64) throw new IOException("Thư mục lồng quá sâu: " + src);
        if (src.isDirectory()) {
            if (dst.exists() && !dst.isDirectory()) deleteRec(null, dst);
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("Không tạo được thư mục " + dst.getName());
            boolean allCopied = true;
            File[] list = src.listFiles();
            if (list != null) {
                for (File f : list) {
                    File t = new File(dst, f.getName());
                    if (t.exists() && depth >= 0 && (!t.isDirectory() || !f.isDirectory())) {
                        int a = j.ask(f.getName(), t.isDirectory());
                        if (a == CANCEL) throw new InterruptedException("Đã huỷ");
                        if (a == SKIP) {
                            j.skipped++;
                            j.doneBytes += f.isDirectory() ? 0 : f.length();
                            allCopied = false;
                            continue;
                        }
                        if (a == KEEP_BOTH) t = Fm.unique(dst, f.getName());
                        else if (a == REPLACE && t.isDirectory()) deleteRec(null, t);
                    }
                    if (!copyRec(j, f, t, depth + 1)) allCopied = false;
                }
            }
            dst.setLastModified(src.lastModified());
            j.doneItems++;
            return allCopied;
        }
        j.current = src.getName();
        copyFile(j, src, dst);
        j.doneItems++;
        return true;
    }

    private static void copyFile(Job j, File src, File dst) throws Exception {
        File tmp = new File(dst.getParentFile(), "." + dst.getName() + ".dangchep");
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new BufferedInputStream(new FileInputStream(src), 262144);
            out = new BufferedOutputStream(new FileOutputStream(tmp), 262144);
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) {
                checkStop(j);
                out.write(buf, 0, n);
                j.doneBytes += n;
            }
            out.flush();
            out.close();
            out = null;
            in.close();
            in = null;
            if (dst.exists() && !dst.delete()) throw new IOException("Không thay được " + dst.getName());
            if (!tmp.renameTo(dst)) throw new IOException("Không ghi được " + dst.getName());
            dst.setLastModified(src.lastModified());
        } finally {
            close(in);
            close(out);
            if (tmp.exists()) tmp.delete();
        }
    }

    // ----- Di chuyển -----

    private static void moveTop(Job j, File src) throws Exception {
        if (Fm.inside(j.dest, src)) throw new IOException("Không thể di chuyển " + src.getName() + " vào chính nó hoặc thư mục con của nó");
        if (src.getParentFile() != null && Fm.canon(src.getParentFile()).equals(Fm.canon(j.dest))) {
            j.skipped++;
            return; // đã ở đúng chỗ
        }
        File target = new File(j.dest, src.getName());
        boolean merge = false;
        if (target.exists()) {
            int a = j.ask(src.getName(), target.isDirectory());
            if (a == CANCEL) throw new InterruptedException("Đã huỷ");
            if (a == SKIP) {
                j.skipped++;
                return;
            }
            if (a == KEEP_BOTH) target = Fm.unique(j.dest, src.getName());
            else if (src.isDirectory() && target.isDirectory()) merge = true;
            else deleteRec(null, target);
        }
        j.current = src.getName();
        if (!merge && src.renameTo(target)) {
            long size = src.isDirectory() ? 0 : target.length();
            j.doneBytes += size;
            j.doneItems++;
            j.moved.add(new String[]{src.getAbsolutePath(), target.getAbsolutePath()});
            return;
        }
        // Khác ổ hoặc gộp thư mục: chép rồi xoá nguồn (chỉ xoá nguồn nếu không có mục nào bị bỏ qua)
        boolean copiedAll = copyRec(j, src, target, 0);
        if (copiedAll) {
            deleteRec(null, src);
            if (!merge) j.moved.add(new String[]{src.getAbsolutePath(), target.getAbsolutePath()});
        }
    }

    // ----- Xoá -----

    static void deleteRec(Job j, File f) throws Exception {
        if (j != null) checkStop(j);
        if (f.isDirectory() && !isLink(f)) {
            File[] list = f.listFiles();
            if (list != null) for (File c : list) deleteRec(j, c);
        }
        long len = f.isFile() ? f.length() : 0;
        if (!f.delete() && f.exists()) throw new IOException("Không xoá được " + f.getName());
        if (j != null) {
            j.doneBytes += len;
            j.doneItems++;
        }
    }

    private static boolean isLink(File f) {
        try {
            File p = f.getParentFile();
            return p != null && !Fm.canon(f).equals(new File(Fm.canon(p), f.getName()).getPath());
        } catch (Exception e) {
            return false;
        }
    }

    // ----- Nén ZIP -----

    private static void zip(Job j) throws Exception {
        File tmp = new File(j.dest.getParentFile(), "." + j.dest.getName() + ".dangnen");
        ZipOutputStream zo = null;
        try {
            zo = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 262144));
            for (File s : j.sources) zipRec(j, zo, s, s.getName());
            zo.close();
            zo = null;
            if (!tmp.renameTo(j.dest)) throw new IOException("Không ghi được " + j.dest.getName());
            j.created.add(j.dest.getAbsolutePath());
        } finally {
            close(zo);
            if (tmp.exists()) tmp.delete();
        }
    }

    private static void zipRec(Job j, ZipOutputStream zo, File f, String name) throws Exception {
        checkStop(j);
        if (j.type == UPDATE_ZIP) {
            zipPath(name);
            validateZipSource(f);
        }
        if (f.isDirectory()) {
            zo.putNextEntry(new ZipEntry(name + "/"));
            zo.closeEntry();
            File[] list = f.listFiles();
            if (list == null && j.type == UPDATE_ZIP) throw new IOException("Không đọc được thư mục " + f.getName());
            if (list != null) for (File c : list) zipRec(j, zo, c, name + "/" + c.getName());
            j.doneItems++;
            return;
        }
        j.current = f.getName();
        ZipEntry e = new ZipEntry(name);
        e.setTime(f.lastModified());
        zo.putNextEntry(e);
        InputStream in = new BufferedInputStream(new FileInputStream(f), 262144);
        try {
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) {
                checkStop(j);
                zo.write(buf, 0, n);
                j.doneBytes += n;
            }
        } finally {
            close(in);
        }
        zo.closeEntry();
        j.doneItems++;
    }


    private static void updateZip(Job j) throws Exception {
        if (j.dest == null || !j.dest.isFile() || Files.isSymbolicLink(j.dest.toPath()) || j.sources.isEmpty()) {
            throw new IOException("Hãy chọn tệp ZIP và ít nhất một mục cần thêm");
        }
        long archiveSize = j.dest.length(), archiveModified = j.dest.lastModified();
        for (File src : j.sources) {
            if (Fm.inside(j.dest, src)) throw new IOException("Không thể thêm ZIP đích hoặc thư mục đang chứa nó");
        }
        checkStop(j);
        for (FmZip.Entry entry : FmZip.list(j.dest)) {
            if (entry.encrypted()) throw new IOException("Phiên bản này chỉ thêm mục vào ZIP không có mật khẩu");
        }
        for (File source : j.sources) countZipSource(j, source);
        checkStop(j);
        File tmp = File.createTempFile(".meridian-", ".dangnen", j.dest.getParentFile());
        try {
            try (ZipFile old = openZip(j.dest);
                 FileOutputStream file = new FileOutputStream(tmp);
                 ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(file, 262144))) {
                if (old.getComment() != null) out.setComment(old.getComment());
                Set<String> occupied = new HashSet<>(), explicit = new HashSet<>(), fileNames = new HashSet<>();
                Enumeration<? extends ZipEntry> entries = old.entries();
                while (entries.hasMoreElements()) {
                    checkStop(j);
                    ZipEntry entry = entries.nextElement();
                    String path = zipPath(entry.getName());
                    if (!explicit.add(path)) throw new IOException("Tên bị lặp trong ZIP: " + path);
                    occupied.add(path);
                    if (!entry.isDirectory()) fileNames.add(path);
                    j.totalBytes += entry.getSize();
                }
                for (String path : explicit) {
                    for (int slash = path.lastIndexOf('/'); slash >= 0; slash = path.lastIndexOf('/', slash - 1)) {
                        String parent = path.substring(0, slash);
                        if (fileNames.contains(parent)) throw new IOException("Tệp và thư mục trùng đường dẫn trong ZIP: " + parent);
                        occupied.add(parent);
                    }
                }
                if (!j.zipFolder.isEmpty()) {
                    String folder = zipPath(j.zipFolder);
                    if (!j.zipFolder.equals(folder + "/") || !occupied.contains(folder) || fileNames.contains(folder)) {
                        throw new IOException("Thư mục đích trong ZIP không còn tồn tại");
                    }
                }
                entries = old.entries();
                byte[] buffer = new byte[262144];
                j.totalItems += old.size();
                while (entries.hasMoreElements()) {
                    checkStop(j);
                    copyZipEntry(j, old, out, entries.nextElement(), buffer);
                }
                for (File src : j.sources) {
                    String name = zipPath(src.getName());
                    String chosen = uniqueZipName(j.zipFolder, name, src.isDirectory(), occupied);
                    if (!chosen.equals(j.zipFolder + name)) j.renamed++;
                    zipRec(j, out, src, chosen);
                }
                out.finish();
                out.flush();
                file.getFD().sync();
            }
            checkStop(j);
            if (tmp.length() >= 0xFFFFFFFFL) throw new IOException("ZIP sau khi thêm vượt quá giới hạn 4 GB");
            FmZip.list(tmp);
            checkStop(j);
            if (!j.dest.isFile() || Files.isSymbolicLink(j.dest.toPath())
                    || j.dest.length() != archiveSize || j.dest.lastModified() != archiveModified) {
                throw new IOException("Tệp ZIP đã thay đổi trong lúc đọc. Hãy thử lại");
            }
            checkStop(j);
            Files.move(tmp.toPath(), j.dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            j.message = "Đã thêm " + j.sources.size() + " mục vào " + j.dest.getName()
                    + (j.renamed > 0 ? ", đổi tên " + j.renamed + " mục bị trùng" : "");
        } finally {
            tmp.delete();
        }
    }

    private static void validateZipSource(File source) throws IOException {
        if (Files.isSymbolicLink(source.toPath()) || (!source.isFile() && !source.isDirectory())) {
            throw new IOException("Không thể thêm mục nguồn " + source.getName());
        }
    }

    private static void countZipSource(Job j, File source) throws Exception {
        checkStop(j);
        validateZipSource(source);
        j.totalItems++;
        if (source.isDirectory()) {
            File[] children = source.listFiles();
            if (children == null) throw new IOException("Không đọc được thư mục " + source.getName());
            for (File child : children) countZipSource(j, child);
        } else {
            j.totalBytes += source.length();
        }
    }

    private static String zipPath(String name) throws IOException {
        String path = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf('\\') >= 0
                    || part.indexOf(':') >= 0 || part.indexOf(0) >= 0) {
                throw new IOException("Đường dẫn không dùng được trong ZIP: " + name);
            }
        }
        return path;
    }

    private static String uniqueZipName(String folder, String name, boolean directory, Set<String> occupied) {
        String candidate = folder + name;
        if (occupied.add(candidate)) return candidate;
        int dot = directory ? -1 : name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            candidate = folder + base + " (" + i + ")" + extension;
            if (occupied.add(candidate)) return candidate;
        }
    }

    private static void copyZipEntry(Job j, ZipFile old, ZipOutputStream out, ZipEntry entry, byte[] buffer)
            throws Exception {
        j.current = entry.getName();
        ZipEntry copy = new ZipEntry(entry);
        copy.setCompressedSize(-1);
        if (entry.getMethod() == ZipEntry.STORED) copy.setCompressedSize(entry.getSize());
        out.putNextEntry(copy);
        CRC32 crc = new CRC32();
        long bytes = 0;
        try (InputStream in = old.getInputStream(entry)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                checkStop(j);
                out.write(buffer, 0, n);
                crc.update(buffer, 0, n);
                bytes += n;
                j.doneBytes += n;
            }
        }
        if (bytes != entry.getSize() || crc.getValue() != entry.getCrc()) {
            throw new IOException("Dữ liệu cũ trong ZIP bị lỗi: " + entry.getName());
        }
        out.closeEntry();
        j.doneItems++;
    }

    // ----- Giải nén ZIP -----

    private static void unzip(Job j) throws Exception {
        File zip = j.sources.get(0);
        ZipFile zf = openZip(zip);
        try {
            long total = 0;
            int count = 0;
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.getSize() > 0) total += e.getSize();
                count++;
            }
            j.totalBytes = total;
            j.totalItems = count;
            checkSpace(j.dest.getParentFile(), total);
            if (!j.dest.exists() && !j.dest.mkdirs()) throw new IOException("Không tạo được thư mục " + j.dest.getName());
            j.created.add(j.dest.getAbsolutePath());
            String root = Fm.canon(j.dest) + "/";
            en = zf.entries();
            byte[] buf = new byte[262144];
            while (en.hasMoreElements()) {
                checkStop(j);
                ZipEntry e = en.nextElement();
                File out = new File(j.dest, e.getName());
                // Chặn tệp nén độc hại ghi ra ngoài thư mục đích
                if (!(Fm.canon(out) + (e.isDirectory() ? "/" : "")).startsWith(root)) {
                    throw new IOException("Tệp nén có đường dẫn không an toàn: " + e.getName());
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                    j.doneItems++;
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                j.current = out.getName();
                InputStream in = null;
                OutputStream os = null;
                boolean ok = false;
                try {
                    in = zf.getInputStream(e);
                    os = new BufferedOutputStream(new FileOutputStream(out), 262144);
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        checkStop(j);
                        os.write(buf, 0, n);
                        j.doneBytes += n;
                    }
                    ok = true;
                } catch (java.util.zip.ZipException ze) {
                    if (String.valueOf(ze.getMessage()).toLowerCase().contains("encrypt")) {
                        throw new IOException("Tệp nén có mật khẩu. Bản này chưa giải nén được tệp có mật khẩu.");
                    }
                    throw ze;
                } finally {
                    close(in);
                    close(os);
                    if (!ok) out.delete();
                }
                if (e.getTime() > 0) out.setLastModified(e.getTime());
                j.doneItems++;
            }
        } finally {
            try {
                zf.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** Thử tên tệp UTF-8 trước; tệp nén từ Windows cũ thì dùng bảng mã IBM437. */
    static ZipFile openZip(File f) throws IOException {
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            try {
                ZipFile z = new ZipFile(f, Charset.forName("UTF-8"));
                try {
                    Enumeration<? extends ZipEntry> en = z.entries();
                    while (en.hasMoreElements()) en.nextElement().getName();
                    return z;
                } catch (IllegalArgumentException bad) {
                    z.close();
                    throw bad;
                }
            } catch (IllegalArgumentException bad) {
                return new ZipFile(f, Charset.forName("IBM437"));
            }
        }
        return new ZipFile(f);
    }

    // ----- Tiện ích -----

    static void close(java.io.Closeable c) {
        if (c != null) try {
            c.close();
        } catch (Exception ignored) {
        }
    }

    /** Báo cho thư viện ảnh, nhạc và tìm kiếm toàn máy biết tệp đã đổi. */
    private static void scan(Job j) {
        try {
            List<String> paths = new ArrayList<>(j.created);
            if (j.ok && j.type == UPDATE_ZIP) paths.add(j.dest.getAbsolutePath());
            for (String[] m : j.moved) {
                paths.add(m[0]);
                paths.add(m[1]);
            }
            for (File s : j.sources) paths.add(s.getAbsolutePath());
            if (paths.size() > 300) paths = paths.subList(0, 300);
            if (!paths.isEmpty()) MediaScannerConnection.scanFile(app, paths.toArray(new String[0]), null, null);
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  THÙNG RÁC
    //  Mỗi ổ có một thư mục thùng rác riêng (ẩn), để chuyển vào là tức thì, không phải chép.
    //  Tự xoá các mục quá 30 ngày.
    // =====================================================================

    public static class Trash {
        public static final String DIR = ".QuanLyTep_ThungRac";

        public static class Item {
            public String id, orig, stored;
            public long time, size;
            public boolean dir;
        }

        private static SharedPreferences p(Context c) {
            return c.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        }

        public static synchronized List<Item> list(Context c) {
            List<Item> out = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(p(c).getString("trash_records", "[]"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Item it = new Item();
                    it.id = o.getString("id");
                    it.orig = o.getString("orig");
                    it.stored = o.getString("stored");
                    it.time = o.getLong("time");
                    it.size = o.optLong("size");
                    it.dir = o.optBoolean("dir");
                    if (new File(it.stored).exists()) out.add(it);
                }
            } catch (Exception ignored) {
            }
            Collections.sort(out, new Comparator<Item>() {
                public int compare(Item x, Item y) { return Long.compare(y.time, x.time); }
            });
            return out;
        }

        private static synchronized void save(Context c, List<Item> items) {
            JSONArray a = new JSONArray();
            try {
                for (Item it : items) {
                    JSONObject o = new JSONObject();
                    o.put("id", it.id).put("orig", it.orig).put("stored", it.stored).put("time", it.time)
                            .put("size", it.size).put("dir", it.dir);
                    a.put(o);
                }
            } catch (Exception ignored) {
            }
            p(c).edit().putString("trash_records", a.toString()).commit();
        }

        static File dirFor(Context c, File f) {
            Fm.Volume v = Fm.volumeOf(c, f);
            File root = v != null ? v.root : Fm.internalRoot();
            File d = new File(root, DIR);
            if (!d.exists()) {
                d.mkdirs();
                try {
                    new File(d, ".nomedia").createNewFile();
                } catch (Exception ignored) {
                }
            }
            return d;
        }

        public static boolean isTrashPath(File f) {
            return f.getAbsolutePath().contains("/" + DIR);
        }

        static synchronized String put(Context c, File f) throws IOException {
            if (isTrashPath(f)) throw new IOException(f.getName() + " đã ở trong thùng rác");
            String id = System.currentTimeMillis() + "_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            File stored = new File(dirFor(c, f), id + "_" + f.getName());
            Item it = new Item();
            it.id = id;
            it.orig = f.getAbsolutePath();
            it.stored = stored.getAbsolutePath();
            it.time = System.currentTimeMillis();
            it.dir = f.isDirectory();
            it.size = f.isDirectory() ? 0 : f.length();
            if (!f.renameTo(stored)) throw new IOException("Không chuyển được " + f.getName() + " vào thùng rác");
            List<Item> all = list(c);
            all.add(it);
            save(c, all);
            return id;
        }

        /** Trả về đường dẫn sau khi khôi phục. */
        static synchronized String restore(Context c, String id) throws IOException {
            List<Item> all = list(c);
            for (Item it : all) {
                if (!it.id.equals(id)) continue;
                File orig = new File(it.orig);
                File parent = orig.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                File to = orig.exists() ? Fm.unique(parent, orig.getName()) : orig;
                if (!new File(it.stored).renameTo(to)) throw new IOException("Không khôi phục được " + orig.getName());
                all.remove(it);
                save(c, all);
                return to.getAbsolutePath();
            }
            return null;
        }

        static synchronized void remove(Context c, String id, boolean deleteData) throws Exception {
            List<Item> all = list(c);
            for (Item it : all) {
                if (!it.id.equals(id)) continue;
                if (deleteData) deleteRec(null, new File(it.stored));
                all.remove(it);
                save(c, all);
                return;
            }
        }

        public static String name(Item it) {
            return new File(it.orig).getName();
        }

        /** Xoá các mục quá 30 ngày (gọi khi mở ứng dụng). */
        public static void purgeOld(final Context c) {
            new Thread(new Runnable() {
                public void run() {
                    long limit = System.currentTimeMillis() - 30L * 24 * 3600 * 1000;
                    for (Item it : list(c)) {
                        if (it.time < limit) {
                            try {
                                remove(c, it.id, true);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
            }).start();
        }
    }
}
