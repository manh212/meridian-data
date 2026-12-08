package com.lephuong.filemanager;

import android.content.Context;
import android.os.Environment;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Công cụ tích hợp cho Trợ lý Meridian (Meridian Assistant):
 * cho phép tra cứu dung lượng, liệt kê thư mục, tìm tệp, xem tệp gần đây,
 * mở thư mục trong Quản lý tệp hoặc bật/tắt Chia sẻ Wi-Fi bằng giọng nói.
 */
public final class AssistantTools implements PluginToolProvider {

    @Override
    public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        tools.put(PluginToolProvider.tool("storage", "Kiểm tra dung lượng bộ nhớ",
                "{} -> volumes(label,path,free_bytes,total_bytes,free_text,total_text)", false));
        tools.put(PluginToolProvider.tool("list", "Liệt kê nội dung thư mục",
                "path?:string (mặc định bộ nhớ trong); limit?:1..50", false));
        tools.put(PluginToolProvider.tool("search", "Tìm tệp theo tên trong bộ nhớ",
                "query:string; path?:string; limit?:1..30", false));
        tools.put(PluginToolProvider.tool("recent", "Liệt kê tệp sửa gần đây nhất",
                "days?:1..30 (mặc định 7); limit?:1..30", false));
        tools.put(PluginToolProvider.tool("open", "Mở thư mục hoặc màn hình Quản lý tệp",
                "path?:string; action?:recent|search|wifi", false));
        tools.put(PluginToolProvider.tool("wifi_share", "Bật, tắt hoặc xem địa chỉ Chia sẻ Wi-Fi",
                "operation:status|start|stop; path?:string", false));
        tools.put(PluginToolProvider.tool("read_text", "Đọc nội dung tệp văn bản hoặc DOCX ngắn",
                "path:string; max_chars?:200..4000", false));
        tools.put(PluginToolProvider.tool("create_folder", "Tạo thư mục mới",
                "parent?:string; name:string", false));
        tools.put(PluginToolProvider.tool("rename", "Đổi tên tệp hoặc thư mục",
                "path:string; new_name:string", true));
        tools.put(PluginToolProvider.tool("delete_to_trash", "Chuyển tệp hoặc thư mục vào thùng rác an toàn",
                "path:string", true));
        tools.put(PluginToolProvider.tool("zip_files", "Nén danh sách tệp hoặc các tệp theo đuôi thành 1 tệp ZIP",
                "paths?:string[]; dir?:string; ext?:string; output_name:string", false));
        tools.put(PluginToolProvider.tool("move_files", "Di chuyển tệp hoặc thư mục sang thư mục đích",
                "paths:string[]; dest_dir:string", true));
        tools.put(PluginToolProvider.tool("copy_files", "Sao chép tệp sang thư mục đích",
                "paths:string[]; dest_dir:string", false));
        tools.put(PluginToolProvider.tool("ocr_image", "Đọc chữ (OCR) trong một tệp ảnh hoặc ảnh chụp màn hình mới nhất",
                "path?:string (bỏ trống sẽ lấy ảnh chụp màn hình mới nhất)", false));
        tools.put(PluginToolProvider.tool("summarize_file", "Tóm tắt nội dung tệp văn bản, DOCX hoặc PDF thành các ý chính",
                "path:string", false));
        tools.put(PluginToolProvider.tool("find_large_files", "Tìm các tệp dung lượng lớn nhất trong bộ nhớ hoặc thư mục",
                "min_mb?:number (mặc định 50); path?:string; limit?:1..30", false));
        return tools.toString();
    }

    @Override
    public void execute(final Context context, final String tool, final String arguments, final Consumer<String> completion) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject args = (arguments == null || arguments.trim().isEmpty())
                            ? new JSONObject() : new JSONObject(arguments);
                    if ("storage".equals(tool)) {
                        completion.accept(runStorage(context));
                    } else if ("list".equals(tool)) {
                        completion.accept(runList(args));
                    } else if ("search".equals(tool)) {
                        completion.accept(runSearch(args));
                    } else if ("recent".equals(tool)) {
                        completion.accept(runRecent(args));
                    } else if ("open".equals(tool)) {
                        completion.accept(runOpen(context, args));
                    } else if ("wifi_share".equals(tool)) {
                        completion.accept(runWifi(context, args));
                    } else if ("read_text".equals(tool)) {
                        completion.accept(runReadText(args));
                    } else if ("create_folder".equals(tool)) {
                        completion.accept(runCreateFolder(args));
                    } else if ("rename".equals(tool)) {
                        completion.accept(runRename(args));
                    } else if ("delete_to_trash".equals(tool)) {
                        completion.accept(runDeleteToTrash(context, args));
                    } else if ("zip_files".equals(tool)) {
                        completion.accept(runZipFiles(args));
                    } else if ("move_files".equals(tool)) {
                        completion.accept(runTransferFiles(args, true));
                    } else if ("copy_files".equals(tool)) {
                        completion.accept(runTransferFiles(args, false));
                    } else if ("ocr_image".equals(tool)) {
                        completion.accept(runOcrImage(context, args));
                    } else if ("summarize_file".equals(tool)) {
                        runSummarizeFile(context, args, completion);
                    } else if ("find_large_files".equals(tool)) {
                        completion.accept(runFindLargeFiles(args));
                    } else {
                        completion.accept(PluginToolProvider.result("error", "Không hỗ trợ công cụ: " + tool, null));
                    }
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi thực hiện: " + e.getMessage(), null));
                }
            }
        }, "FmAssistantTool").start();
    }

    private static String runStorage(Context context) throws Exception {
        JSONArray vols = new JSONArray();
        StringBuilder sb = new StringBuilder();
        for (Fm.Volume v : Fm.volumes(context)) {
            long free = v.root.getUsableSpace();
            long total = v.root.getTotalSpace();
            vols.put(new JSONObject()
                    .put("label", v.label)
                    .put("path", v.root.getAbsolutePath())
                    .put("free_bytes", free)
                    .put("total_bytes", total)
                    .put("free_text", Fm.size(free))
                    .put("total_text", Fm.size(total)));
            if (sb.length() > 0) sb.append(". ");
            sb.append(v.label).append(" còn trống ").append(Fm.size(free)).append(" trên ").append(Fm.size(total));
        }
        return PluginToolProvider.result("success", sb.toString(), new JSONObject().put("volumes", vols));
    }

    private static String runList(JSONObject args) throws Exception {
        String p = args.optString("path", "").trim();
        File dir = p.isEmpty() ? Fm.internalRoot() : resolveSafeDir(p);
        if (dir == null || !dir.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục: " + p, null);
        }
        int limit = Math.max(1, Math.min(50, args.optInt("limit", 25)));
        File[] raw = dir.listFiles();
        if (raw == null) {
            return PluginToolProvider.result("error", "Không có quyền đọc thư mục " + dir.getName(), null);
        }
        Arrays.sort(raw, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        JSONArray items = new JSONArray();
        for (int i = 0; i < raw.length && items.length() < limit; i++) {
            File f = raw[i];
            if (f.getName().startsWith(".")) continue;
            items.put(new JSONObject()
                    .put("name", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("is_dir", f.isDirectory())
                    .put("size", f.isDirectory() ? 0 : f.length())
                    .put("size_text", f.isDirectory() ? "Thư mục" : Fm.size(f.length())));
        }
        return PluginToolProvider.result("success",
                "Thư mục " + dir.getName() + " có " + raw.length + " mục.",
                new JSONObject().put("path", dir.getAbsolutePath()).put("total", raw.length).put("items", items));
    }

    private static String runSearch(JSONObject args) throws Exception {
        String q = Fm.fold(args.optString("query", "").trim());
        if (q.isEmpty()) return PluginToolProvider.result("error", "Cần nhập từ khóa tìm kiếm", null);
        String p = args.optString("path", "").trim();
        File root = p.isEmpty() ? Fm.internalRoot() : resolveSafeDir(p);
        if (root == null || !root.isDirectory()) root = Fm.internalRoot();
        int limit = Math.max(1, Math.min(30, args.optInt("limit", 15)));
        List<File> found = new ArrayList<>();
        searchWalk(root, q, found, limit, 0);
        JSONArray items = new JSONArray();
        for (File f : found) {
            items.put(new JSONObject()
                    .put("name", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("is_dir", f.isDirectory())
                    .put("size_text", f.isDirectory() ? "Thư mục" : Fm.size(f.length())));
        }
        String msg = found.isEmpty() ? "Không tìm thấy tệp nào khớp " + q : "Tìm thấy " + found.size() + " mục khớp " + q;
        return PluginToolProvider.result("success", msg, new JSONObject().put("items", items));
    }

    private static void searchWalk(File dir, String q, List<File> out, int limit, int depth) {
        if (depth > 8 || out.size() >= limit) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (out.size() >= limit) return;
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (Fm.fold(n).contains(q)) out.add(f);
            if (f.isDirectory() && !"Android".equals(n)) searchWalk(f, q, out, limit, depth + 1);
        }
    }

    private static String runRecent(JSONObject args) throws Exception {
        int days = Math.max(1, Math.min(30, args.optInt("days", 7)));
        int limit = Math.max(1, Math.min(30, args.optInt("limit", 15)));
        long cutoff = System.currentTimeMillis() - days * 86400000L;
        List<File> recent = new ArrayList<>();
        File[] roots = new File[]{
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        };
        for (File r : roots) {
            if (r != null && r.isDirectory()) collectRecent(r, cutoff, recent, 0);
        }
        Collections.sort(recent, new Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        JSONArray items = new JSONArray();
        for (int i = 0; i < recent.size() && i < limit; i++) {
            File f = recent.get(i);
            items.put(new JSONObject()
                    .put("name", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("size_text", Fm.size(f.length()))
                    .put("modified", Fm.date(f.lastModified())));
        }
        return PluginToolProvider.result("success",
                items.length() == 0 ? "Không có tệp mới trong " + days + " ngày qua."
                        : "Tìm thấy " + items.length() + " tệp gần đây.",
                new JSONObject().put("items", items));
    }

    private static void collectRecent(File dir, long cutoff, List<File> out, int depth) {
        if (depth > 4 || out.size() >= 120) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) collectRecent(f, cutoff, out, depth + 1);
            else if (f.lastModified() >= cutoff) out.add(f);
        }
    }

    private static String runOpen(Context context, JSONObject args) throws Exception {
        String path = args.optString("path", "").trim();
        String action = args.optString("action", "").trim();
        File dir = path.isEmpty() ? null : resolveSafeDir(path);
        context.startActivity(FmUri.launcherIntent(context,
                dir != null ? dir.getAbsolutePath() : null,
                action.isEmpty() ? null : action));
        return PluginToolProvider.result("success", "Đã mở Quản lý tệp.", null);
    }

    private static String runWifi(Context context, JSONObject args) throws Exception {
        String op = args.optString("operation", "status").trim();
        if ("stop".equals(op)) {
            WifiShareService.stop(context);
            return PluginToolProvider.result("success", "Đã tắt Chia sẻ qua Wi-Fi.", new JSONObject().put("running", false));
        }
        if ("start".equals(op)) {
            if (WifiShareService.localIp() == null) {
                return PluginToolProvider.result("error", "Điện thoại chưa kết nối Wi-Fi.", null);
            }
            String p = args.optString("path", "").trim();
            File dir = p.isEmpty() ? Fm.internalRoot() : resolveSafeDir(p);
            if (dir == null || !dir.isDirectory()) dir = Fm.internalRoot();
            WifiShareService.start(context, dir);
            Thread.sleep(350);
        }
        boolean on = WifiShareService.running(context);
        if (!on) {
            return PluginToolProvider.result("success", "Chia sẻ qua Wi-Fi hiện đang tắt.", new JSONObject().put("running", false));
        }
        String u = WifiShareService.url(context);
        String sp = WifiShareService.spoken(context);
        return PluginToolProvider.result("success",
                "Chia sẻ Wi-Fi đang bật tại " + u + ". " + sp,
                new JSONObject().put("running", true).put("url", u).put("spoken", sp));
    }


    private static String runReadText(JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File f = resolveSafePath(raw);
        if (f == null || !f.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp: " + raw, null);
        }
        int max = Math.max(200, Math.min(4000, args.optInt("max_chars", 2500)));
        String ext = Fm.ext(f.getName());
        String content;
        if ("docx".equals(ext)) {
            content = FmViewers.docxText(f);
        } else {
            content = FmViewers.readText(f, FmViewers.MAX_READ);
        }
        boolean truncated = content.length() > max;
        if (truncated) content = content.substring(0, max);
        return PluginToolProvider.result("success",
                "Đã đọc tệp " + f.getName() + (truncated ? " (đã rút gọn)." : "."),
                new JSONObject().put("name", f.getName()).put("text", content).put("truncated", truncated));
    }

    private static String runCreateFolder(JSONObject args) throws Exception {
        String name = args.optString("name", "").trim();
        if (!Fm.validName(name)) {
            return PluginToolProvider.result("error", "Tên thư mục không hợp lệ: " + name, null);
        }
        String parentRaw = args.optString("parent", "").trim();
        File parent = parentRaw.isEmpty() ? Fm.internalRoot() : resolveSafeDir(parentRaw);
        if (parent == null || !parent.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục cha: " + parentRaw, null);
        }
        File target = new File(parent, name);
        if (target.exists()) {
            return PluginToolProvider.result("error", "Thư mục đã tồn tại: " + name, null);
        }
        if (!target.mkdirs()) {
            return PluginToolProvider.result("error", "Không tạo được thư mục " + name, null);
        }
        return PluginToolProvider.result("success", "Đã tạo thư mục " + name,
                new JSONObject().put("path", target.getAbsolutePath()));
    }

    private static String runRename(JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        String newName = args.optString("new_name", "").trim();
        if (!Fm.validName(newName)) {
            return PluginToolProvider.result("error", "Tên mới không hợp lệ: " + newName, null);
        }
        File src = resolveSafePath(raw);
        if (src == null || !src.exists() || src.getParentFile() == null) {
            return PluginToolProvider.result("error", "Không tìm thấy mục cần đổi tên: " + raw, null);
        }
        File dst = new File(src.getParentFile(), newName);
        if (dst.exists()) {
            return PluginToolProvider.result("error", "Đã có mục trùng tên: " + newName, null);
        }
        if (!src.renameTo(dst)) {
            return PluginToolProvider.result("error", "Không đổi tên được " + src.getName(), null);
        }
        return PluginToolProvider.result("success", "Đã đổi tên thành " + newName,
                new JSONObject().put("path", dst.getAbsolutePath()));
    }

    private static String runDeleteToTrash(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File src = resolveSafePath(raw);
        if (src == null || !src.exists()) {
            return PluginToolProvider.result("error", "Không tìm thấy mục cần xoá: " + raw, null);
        }
        FileOps.Job j = new FileOps.Job();
        j.type = FileOps.TRASH;
        j.title = "Chuyển vào thùng rác";
        j.sources.add(src);
        FileOps.Trash.put(context, src);
        return PluginToolProvider.result("success", "Đã chuyển " + src.getName() + " vào thùng rác.",
                new JSONObject().put("trashed", src.getName()));
    }


    private static String runZipFiles(JSONObject args) throws Exception {
        List<File> sources = new ArrayList<>();
        JSONArray arr = args.optJSONArray("paths");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                File f = resolveSafePath(arr.optString(i, ""));
                if (f != null && f.isFile()) sources.add(f);
            }
        }
        String dirRaw = args.optString("dir", "").trim();
        String ext = args.optString("ext", "").trim().toLowerCase().replace(".", "");
        if (sources.isEmpty() && !dirRaw.isEmpty()) {
            File d = resolveSafeDir(dirRaw);
            if (d != null && d.isDirectory()) {
                File[] list = d.listFiles();
                if (list != null) {
                    for (File f : list) {
                        if (f.isFile() && !f.getName().startsWith(".")
                                && (ext.isEmpty() || ext.equals(Fm.ext(f.getName())))) {
                            sources.add(f);
                        }
                    }
                }
            }
        }
        if (sources.isEmpty()) return PluginToolProvider.result("error", "Không có tệp hợp lệ để nén.", null);
        String outName = args.optString("output_name", "nen_tep.zip").trim();
        if (!outName.toLowerCase().endsWith(".zip")) outName += ".zip";
        if (!Fm.validName(outName)) return PluginToolProvider.result("error", "Tên tệp ZIP không hợp lệ.", null);
        File parent = sources.get(0).getParentFile();
        if (parent == null) parent = Fm.internalRoot();
        File outFile = Fm.unique(parent, outName);
        byte[] buf = new byte[65536];
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outFile))) {
            for (File f : sources) {
                zos.putNextEntry(new ZipEntry(f.getName()));
                try (FileInputStream in = new FileInputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
            }
        }
        return PluginToolProvider.result("success",
                "Đã nén " + sources.size() + " tệp thành " + outFile.getName() + " (" + Fm.size(outFile.length()) + ").",
                new JSONObject().put("path", outFile.getAbsolutePath()).put("count", sources.size()));
    }

    private static String runTransferFiles(JSONObject args, boolean move) throws Exception {
        JSONArray arr = args.optJSONArray("paths");
        File destDir = resolveSafeDir(args.optString("dest_dir", "").trim());
        if (arr == null || arr.length() == 0 || destDir == null || !destDir.isDirectory()) {
            return PluginToolProvider.result("error", "Thiếu danh sách tệp hoặc thư mục đích không hợp lệ.", null);
        }
        int done = 0;
        byte[] buf = new byte[65536];
        for (int i = 0; i < arr.length(); i++) {
            File src = resolveSafePath(arr.optString(i, ""));
            if (src == null || !src.exists()) continue;
            File dst = Fm.unique(destDir, src.getName());
            if (move) {
                if (src.renameTo(dst)) { done++; continue; }
            }
            if (src.isFile()) {
                try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                if (move) src.delete();
                done++;
            }
        }
        return PluginToolProvider.result("success",
                (move ? "Đã di chuyển " : "Đã sao chép ") + done + " mục vào " + destDir.getName() + ".",
                new JSONObject().put("count", done).put("dest", destDir.getAbsolutePath()));
    }

    private static String runOcrImage(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File img = raw.isEmpty() ? latestScreenshot() : resolveSafePath(raw);
        if (img == null || !img.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp ảnh để đọc chữ.", null);
        }
        String text = PluginHostBridge.recognizeImageText(context, img);
        if (text == null || text.trim().isEmpty()) {
            return PluginToolProvider.result("error", "Không nhận dạng được chữ trong ảnh " + img.getName(), null);
        }
        return PluginToolProvider.result("success", "Đã đọc chữ trong " + img.getName(),
                new JSONObject().put("name", img.getName()).put("text", text.trim()));
    }

    private static File latestScreenshot() {
        File dir = new File(Fm.internalRoot(), "Pictures/Screenshots");
        if (!dir.isDirectory()) dir = new File(Fm.internalRoot(), "DCIM/Screenshots");
        if (!dir.isDirectory()) return null;
        File[] list = dir.listFiles();
        if (list == null || list.length == 0) return null;
        File best = null;
        for (File f : list) {
            if (f.isFile() && Fm.CAT_IMAGE.equals(Fm.category(f))) {
                if (best == null || f.lastModified() > best.lastModified()) best = f;
            }
        }
        return best;
    }

    private static void runSummarizeFile(Context context, JSONObject args, final Consumer<String> completion) throws Exception {
        final File f = resolveSafePath(args.optString("path", "").trim());
        if (f == null || !f.isFile()) {
            completion.accept(PluginToolProvider.result("error", "Không tìm thấy tệp cần tóm tắt.", null));
            return;
        }
        final String text = FmQuickPeek.readDocumentText(context, f, 6000);
        if (text.isEmpty()) {
            completion.accept(PluginToolProvider.result("error", "Không trích xuất được nội dung văn bản từ " + f.getName(), null));
            return;
        }
        String prompt = "Hãy tóm tắt ngắn gọn tài liệu sau thành 3 đến 5 ý chính bằng tiếng Việt dễ nghe:\n\n" + text;
        PluginHostBridge.askLocalLlm(context, prompt, new Consumer<String>() {
            @Override
            public void accept(String llmOut) {
                String summary = (llmOut != null && !llmOut.trim().isEmpty())
                        ? llmOut.trim() : FmQuickPeek.extractiveSummary(text, 4);
                try {
                    completion.accept(PluginToolProvider.result("success",
                            "Tóm tắt " + f.getName() + ": " + summary,
                            new JSONObject().put("name", f.getName()).put("summary", summary)));
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi tạo kết quả tóm tắt", null));
                }
            }
        });
    }

    private static String runFindLargeFiles(JSONObject args) throws Exception {
        long minMb = Math.max(1, args.optLong("min_mb", 50));
        long minBytes = minMb * 1024L * 1024L;
        int limit = Math.max(1, Math.min(30, args.optInt("limit", 15)));
        String p = args.optString("path", "").trim();
        File root = p.isEmpty() ? Fm.internalRoot() : resolveSafeDir(p);
        if (root == null || !root.isDirectory()) root = Fm.internalRoot();
        List<File> big = new ArrayList<>();
        collectLarge(root, minBytes, big, 0);
        Collections.sort(big, new Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.length(), a.length()); }
        });
        JSONArray items = new JSONArray();
        for (int i = 0; i < big.size() && i < limit; i++) {
            File f = big.get(i);
            items.put(new JSONObject()
                    .put("name", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("size_bytes", f.length())
                    .put("size_text", Fm.size(f.length())));
        }
        String msg = items.length() == 0
                ? "Không có tệp nào lớn hơn " + minMb + " MB."
                : "Tìm thấy " + items.length() + " tệp lớn hơn " + minMb + " MB.";
        return PluginToolProvider.result("success", msg, new JSONObject().put("items", items));
    }

    private static void collectLarge(File dir, long minBytes, List<File> out, int depth) {
        if (depth > 8 || out.size() >= 200) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (!"Android".equals(n)) collectLarge(f, minBytes, out, depth + 1);
            } else if (f.length() >= minBytes) {
                out.add(f);
            }
        }
    }

    private static File resolveSafePath(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        File f = new File(raw);
        return Fm.inside(f, Fm.internalRoot()) ? f : null;
    }

    private static File resolveSafeDir(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String low = Fm.fold(raw);
        if (low.contains("tai xuong") || low.contains("download")) {
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        }
        if (low.contains("ghi am") || low.contains("record")) {
            File r = new File(Fm.internalRoot(), "Recordings");
            return r.isDirectory() ? r : new File(Fm.internalRoot(), "Music");
        }
        if (low.contains("tai lieu") || low.contains("document")) {
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        }
        if (low.contains("nhac") || low.contains("music")) {
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
        }
        if (low.contains("anh") || low.contains("picture")) {
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        }
        File f = new File(raw);
        return Fm.inside(f, Fm.internalRoot()) ? f : null;
    }
}
