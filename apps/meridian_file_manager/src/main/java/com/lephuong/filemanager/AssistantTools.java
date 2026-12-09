package com.lephuong.filemanager;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Bộ công cụ toàn diện tích hợp cho Trợ lý Meridian (Meridian Assistant):
 * tối ưu cho lệnh nói tự nhiên (ví dụ "Tải xuống", "Bộ nhớ trong/Video", "tệp mới tải về nhất",
 * "bản ghi âm mới nhất", "Thẻ nhớ/Nhạc"), hỗ trợ cả bộ nhớ trong lẫn thẻ nhớ SD/USB OTG.
 */
public final class AssistantTools implements PluginToolProvider {

    @Override
    public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        // 1-16: Các công cụ cốt lõi (giữ nguyên ID tương thích, nâng cấp đường dẫn tự nhiên & đầy đủ tính năng)
        tools.put(PluginToolProvider.tool("storage",
                "Kiểm tra dung lượng bộ nhớ trong, thẻ nhớ SD và USB",
                "{} -> volumes(label,path,free_bytes,total_bytes,free_text,total_text)", false));
        tools.put(PluginToolProvider.tool("list",
                "Liệt kê nội dung thư mục (hiểu tên tự nhiên như 'Tải xuống', 'Bộ nhớ trong/Video', 'Thẻ nhớ/Nhạc')",
                "path?:string (mặc định Bộ nhớ trong); category?:all|image|video|audio|doc|text|apk|archive; sort?:name|date|size; limit?:1..100", false));
        tools.put(PluginToolProvider.tool("search",
                "Tìm tệp/thư mục theo tên, đuôi, loại hoặc tìm chữ bên trong nội dung tệp",
                "query?:string; content_query?:string; path?:string; ext?:string; category?:image|video|audio|doc|text|apk|archive; limit?:1..50", false));
        tools.put(PluginToolProvider.tool("recent",
                "Liệt kê tệp mới tải về hoặc sửa gần đây nhất (Tải xuống, Tài liệu, Ảnh, Video, Ghi âm, Nhạc)",
                "days?:1..60 (mặc định 7); category?:all|image|video|audio|doc|text|apk|archive; ext?:string; limit?:1..50", false));
        tools.put(PluginToolProvider.tool("open",
                "Mở thư mục, mở trực tiếp một tệp (văn bản trong Trình soạn thảo, ảnh, âm thanh, APK) hoặc màn hình Quản lý tệp",
                "path?:string (hỗ trợ tên tự nhiên hoặc 'moi_nhat'); action?:recent|search|wifi", false));
        tools.put(PluginToolProvider.tool("wifi_share",
                "Bật, tắt hoặc xem địa chỉ Chép tệp qua Wi-Fi với máy tính",
                "operation:status|start|stop; path?:string", false));
        tools.put(PluginToolProvider.tool("read_text",
                "Đọc nội dung tệp văn bản, DOCX hoặc PDF (hỗ trợ tên ngắn hoặc 'moi_nhat')",
                "path:string; max_chars?:200..20000", false));
        tools.put(PluginToolProvider.tool("create_folder",
                "Tạo thư mục mới (hỗ trợ đường dẫn cha tự nhiên như 'Bộ nhớ trong/Video' hoặc tạo nhiều cấp)",
                "parent?:string; name:string", false));
        tools.put(PluginToolProvider.tool("rename",
                "Đổi tên tệp hoặc thư mục",
                "path:string; new_name:string", true));
        tools.put(PluginToolProvider.tool("delete_to_trash",
                "Chuyển một hoặc nhiều tệp/thư mục vào thùng rác an toàn",
                "path?:string; paths?:string[]", true));
        tools.put(PluginToolProvider.tool("zip_files",
                "Nén tệp hoặc cả thư mục thành 1 tệp ZIP (hỗ trợ đặt mật khẩu AES)",
                "paths?:string[]; dir?:string; ext?:string; category?:string; output_name?:string; password?:string", false));
        tools.put(PluginToolProvider.tool("move_files",
                "Di chuyển tệp hoặc thư mục sang thư mục đích (hỗ trợ chọn cả thư mục hoặc lọc theo đuôi/loại)",
                "paths?:string[]; dir?:string; ext?:string; category?:string; dest_dir:string", true));
        tools.put(PluginToolProvider.tool("copy_files",
                "Sao chép tệp hoặc cả thư mục sang thư mục đích (hỗ trợ chọn theo danh sách hoặc lọc theo đuôi/loại)",
                "paths?:string[]; dir?:string; ext?:string; category?:string; dest_dir:string", false));
        tools.put(PluginToolProvider.tool("ocr_image",
                "Đọc chữ (OCR) trong ảnh bất kỳ hoặc ảnh chụp màn hình mới nhất, có thể lưu kết quả thành tệp văn bản",
                "path?:string (bỏ trống lấy ảnh chụp màn hình mới nhất); save_to?:string", false));
        tools.put(PluginToolProvider.tool("summarize_file",
                "Tóm tắt nội dung tệp văn bản, DOCX hoặc PDF thành các ý chính dễ nghe",
                "path:string", false));
        tools.put(PluginToolProvider.tool("find_large_files",
                "Tìm các tệp dung lượng lớn nhất trong bộ nhớ hoặc thư mục",
                "min_mb?:number (mặc định 50); path?:string; limit?:1..50", false));

        // 17-28: Các công cụ mới để làm chủ hoàn toàn Quản lý tệp bằng Trợ lý
        tools.put(PluginToolProvider.tool("write_text",
                "Tạo tệp văn bản mới, ghi nội dung, nối thêm vào cuối tệp hoặc lưu bảng nhớ tạm thành tệp",
                "path?:string; dir?:string; name?:string; content?:string; from_clipboard?:boolean; mode?:create|overwrite|append", false));
        tools.put(PluginToolProvider.tool("extract_archive",
                "Giải nén tệp ZIP, RAR, 7Z, TAR, GZ, BZ2, XZ (hỗ trợ mật khẩu và chọn thư mục đích tự nhiên)",
                "path:string (hỗ trợ 'moi_nhat' cho tệp nén mới tải về); dest_dir?:string; password?:string", false));
        tools.put(PluginToolProvider.tool("list_archive",
                "Xem danh sách tệp bên trong kho nén (ZIP, RAR, 7Z, TAR...) trước khi giải nén",
                "path:string; limit?:1..100", false));
        tools.put(PluginToolProvider.tool("trash_manage",
                "Quản lý Thùng rác: xem danh sách, khôi phục tệp vừa xóa, khôi phục theo tên/mã, khôi phục tất cả hoặc dọn sạch",
                "operation:list|restore|restore_latest|restore_all|empty; target?:string", true));
        tools.put(PluginToolProvider.tool("analyze_folder",
                "Phân tích dung lượng từng thư mục con để biết nơi nào chiếm nhiều bộ nhớ nhất",
                "path?:string (mặc định Bộ nhớ trong); limit?:1..30", false));
        tools.put(PluginToolProvider.tool("find_duplicates",
                "Tìm tệp trùng lặp giống hệt nội dung (SHA-256) và tùy chọn dọn bản thừa vào thùng rác",
                "path?:string (mặc định Bộ nhớ trong); min_kb?:number (mặc định 100); clean?:boolean", true));
        tools.put(PluginToolProvider.tool("auto_organize",
                "Tự động gom gọn tệp trong thư mục (như Tải xuống) vào các thư mục con theo loại (Ảnh, Video, Âm thanh, Tài liệu, APK, Tệp nén)",
                "path?:string (mặc định Tải xuống)", true));
        tools.put(PluginToolProvider.tool("file_info",
                "Xem thuộc tính chi tiết của tệp/thư mục (dung lượng, ngày sửa, độ phân giải, thời lượng, SHA-256) và so sánh mã băm",
                "path:string; include_hash?:boolean; verify_sha256?:string; verify_clipboard?:boolean", false));
        tools.put(PluginToolProvider.tool("share_file",
                "Mở hộp thoại chia sẻ một hoặc nhiều tệp sang ứng dụng khác (Zalo, Gmail, Bluetooth...)",
                "path?:string; paths?:string[]", false));
        tools.put(PluginToolProvider.tool("ask_file",
                "Hỏi đáp một câu hỏi cụ thể về nội dung tệp văn bản, DOCX hoặc PDF",
                "path:string; question:string", false));
        tools.put(PluginToolProvider.tool("translate_file",
                "Dịch nội dung tệp văn bản, DOCX hoặc PDF sang tiếng Việt hoặc ngôn ngữ yêu cầu",
                "path:string; target_lang?:string (mặc định tiếng Việt); save_to?:string", false));
        tools.put(PluginToolProvider.tool("pin_folder",
                "Ghim hoặc bỏ ghim thư mục vào Truy cập nhanh (đồng bộ sang Màn hình chính Meridian)",
                "path:string; pinned?:boolean (mặc định true)", false));
        // 29-35: Bộ công cụ thông minh cho PDF/EPUB, CSV/XLSX, Mô tả ảnh AI, Quét QR, Hỏi đáp thư mục, Ghim tệp & Trình soạn thảo
        tools.put(PluginToolProvider.tool("read_pdf_epub",
                "Đọc trang PDF hoặc chương EPUB (tự OCR nếu trang PDF là ảnh chụp), nhớ vị trí đọc dở, mở Trình soạn thảo hoặc xuất .txt",
                "path:string; page?:number (1-based, mặc định tiếp tục trang/chương đang đọc dở); full?:boolean; allow_ocr?:boolean (mặc định true); open_in_editor?:boolean; export_txt?:boolean", false));
        tools.put(PluginToolProvider.tool("read_table",
                "Đọc hoặc tìm kiếm dữ liệu trong bảng CSV / TSV / Excel (XLSX) kèm rõ tên cột, có thể mở trong Trình soạn thảo hoặc xuất .txt",
                "path:string; sheet_index?:number (0-based); query?:string; open_in_editor?:boolean; export_txt?:boolean", false));
        tools.put(PluginToolProvider.tool("describe_image",
                "Mô tả ảnh bằng AI, kết hợp OCR và mã QR rồi lưu làm chú thích tìm kiếm được",
                "path:string (hỗ trợ 'anh_chup_man_hinh_moi_nhat' hoặc 'anh_moi_nhat'); open_in_editor?:boolean", false));
        tools.put(PluginToolProvider.tool("scan_qr_image",
                "Quét mã QR / mã vạch trực tiếp từ ảnh có sẵn trên máy và tùy chọn đẩy ảnh QR lên Màn hình chính Meridian",
                "path:string; push_to_launcher?:boolean; qr_label?:string", false));
        tools.put(PluginToolProvider.tool("ask_folder",
                "Hỏi đáp ngữ nghĩa AI trên toàn bộ tài liệu và chú thích ảnh trong một thư mục (hoặc nhiều tệp)",
                "path:string (thư mục cần hỏi); question:string; open_in_editor?:boolean; save_to?:string", false));
        tools.put(PluginToolProvider.tool("pin_file",
                "Ghim hoặc bỏ ghim một tệp riêng lẻ vào Truy cập nhanh, hoặc đẩy ảnh QR lên Màn hình chính Meridian",
                "path:string; pinned?:boolean (mặc định true); as_qr?:boolean; qr_label?:string", false));
        tools.put(PluginToolProvider.tool("open_in_editor",
                "Mở trực tiếp tệp văn bản, PDF, EPUB, DOCX, CSV, XLSX hoặc một đoạn văn bản trong Trình soạn thảo Meridian",
                "path?:string; title?:string; text?:string", false));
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
                        completion.accept(runList(context, args));
                    } else if ("search".equals(tool)) {
                        completion.accept(runSearch(context, args));
                    } else if ("recent".equals(tool)) {
                        completion.accept(runRecent(context, args));
                    } else if ("open".equals(tool)) {
                        completion.accept(runOpen(context, args));
                    } else if ("wifi_share".equals(tool)) {
                        completion.accept(runWifi(context, args));
                    } else if ("read_text".equals(tool)) {
                        completion.accept(runReadText(context, args));
                    } else if ("create_folder".equals(tool)) {
                        completion.accept(runCreateFolder(context, args));
                    } else if ("rename".equals(tool)) {
                        completion.accept(runRename(context, args));
                    } else if ("delete_to_trash".equals(tool)) {
                        completion.accept(runDeleteToTrash(context, args));
                    } else if ("zip_files".equals(tool)) {
                        completion.accept(runZipFiles(context, args));
                    } else if ("move_files".equals(tool)) {
                        completion.accept(runTransferFiles(context, args, true));
                    } else if ("copy_files".equals(tool)) {
                        completion.accept(runTransferFiles(context, args, false));
                    } else if ("ocr_image".equals(tool)) {
                        completion.accept(runOcrImage(context, args));
                    } else if ("summarize_file".equals(tool)) {
                        runSummarizeFile(context, args, completion);
                    } else if ("find_large_files".equals(tool)) {
                        completion.accept(runFindLargeFiles(context, args));
                    } else if ("write_text".equals(tool)) {
                        completion.accept(runWriteText(context, args));
                    } else if ("extract_archive".equals(tool)) {
                        completion.accept(runExtractArchive(context, args));
                    } else if ("list_archive".equals(tool)) {
                        completion.accept(runListArchive(context, args));
                    } else if ("trash_manage".equals(tool)) {
                        completion.accept(runTrashManage(context, args));
                    } else if ("analyze_folder".equals(tool)) {
                        completion.accept(runAnalyzeFolder(context, args));
                    } else if ("find_duplicates".equals(tool)) {
                        completion.accept(runFindDuplicates(context, args));
                    } else if ("auto_organize".equals(tool)) {
                        completion.accept(runAutoOrganize(context, args));
                    } else if ("file_info".equals(tool)) {
                        completion.accept(runFileInfo(context, args));
                    } else if ("share_file".equals(tool)) {
                        completion.accept(runShareFile(context, args));
                    } else if ("ask_file".equals(tool)) {
                        runAskFile(context, args, completion);
                    } else if ("translate_file".equals(tool)) {
                        runTranslateFile(context, args, completion);
                    } else if ("pin_folder".equals(tool)) {
                        completion.accept(runPinFolder(context, args));
                    } else if ("read_pdf_epub".equals(tool)) {
                        completion.accept(runReadPdfEpub(context, args));
                    } else if ("read_table".equals(tool)) {
                        completion.accept(runReadTable(context, args));
                    } else if ("describe_image".equals(tool)) {
                        runDescribeImage(context, args, completion);
                    } else if ("scan_qr_image".equals(tool)) {
                        completion.accept(runScanQrImage(context, args));
                    } else if ("ask_folder".equals(tool)) {
                        runAskFolder(context, args, completion);
                    } else if ("pin_file".equals(tool)) {
                        completion.accept(runPinFile(context, args));
                    } else if ("open_in_editor".equals(tool)) {
                        completion.accept(runOpenInEditor(context, args));
                    } else {
                        completion.accept(PluginToolProvider.result("error", "Không hỗ trợ công cụ: " + tool, null));
                    }
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi thực hiện: " + e.getMessage(), null));
                }
            }
        }, "FmAssistantTool").start();
    }

    // =========================================================================
    //  1. BỘ GIẢI MÃ ĐƯỜNG DẪN TỰ NHIÊN (BỘ NHỚ TRONG, THẺ NHỚ, TÊN TIẾNG VIỆT)
    // =========================================================================

    static List<File> allowedRoots(Context context) {
        List<File> roots = new ArrayList<>();
        if (context != null) {
            try {
                for (Fm.Volume v : Fm.volumes(context)) {
                    if (v.root != null) roots.add(v.root);
                }
            } catch (Throwable ignored) {
            }
        }
        File internal = Fm.internalRoot();
        boolean hasInternal = false;
        for (File r : roots) {
            if (Fm.canon(r).equals(Fm.canon(internal))) {
                hasInternal = true;
                break;
            }
        }
        if (!hasInternal) roots.add(0, internal);
        return roots;
    }

    static boolean isInsideAnyRoot(Context context, File f) {
        if (f == null) return false;
        for (File root : allowedRoots(context)) {
            if (Fm.inside(f, root)) return true;
        }
        return false;
    }

    /**
     * Tách chuỗi đường dẫn tự nhiên như "Bộ nhớ trong/Video", "Bộ nhớ trong > Tải xuống > Hóa đơn",
     * "vào bộ nhớ trong rồi vào thư mục Video" thành từng chặng thư mục sạch.
     */
    static List<String> splitNaturalSegments(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        String s = raw.trim();
        if (s.isEmpty()) return out;
        // Chuẩn hóa các cách nói nối tầng thư mục bằng tiếng Việt thành dấu '/'
        s = s.replace('\\', '/');
        s = s.replaceAll("(?i)\\s*(?:->|=>|»|›|>)\\s*", "/");
        s = s.replaceAll("(?i)\\s+(?:sau\\s+đó\\s+vào|sau\\s+do\\s+vao|rồi\\s+vào|roi\\s+vao|rồi\\s+mở|roi\\s+mo|tiếp\\s+tới|tiep\\s+toi)\\s+", "/");
        for (String part : s.split("/")) {
            String seg = part.trim();
            seg = seg.replaceAll("(?i)^(?:vào\\s+|vao\\s+|mở\\s+|mo\\s+)?(?:thư\\s+mục|thu\\s+muc|folder|mục|muc)\\s+", "").trim();
            if (!seg.isEmpty() && !".".equals(seg)) {
                out.add(seg);
            }
        }
        return out;
    }

    private static File firstExternalVolume(Context context) {
        List<File> roots = allowedRoots(context);
        File internal = Fm.internalRoot();
        String ic = Fm.canon(internal);
        for (File r : roots) {
            if (!Fm.canon(r).equals(ic)) return r;
        }
        return null;
    }

    private static File pickExistingOrDefault(File base, String... candidates) {
        for (String c : candidates) {
            File f = new File(base, c);
            if (f.exists()) return f;
        }
        return new File(base, candidates[0]);
    }

    private static File resolveAliasInBase(Context context, File base, String seg, boolean isFirstSegment) {
        String low = Fm.fold(seg);
        if (isFirstSegment) {
            if (low.equals("bo nho trong") || low.equals("bo nho") || low.equals("bo nho may")
                    || low.equals("internal") || low.equals("root") || low.equals("goc")) {
                return Fm.internalRoot();
            }
            if (low.equals("the nho") || low.equals("the sd") || low.equals("sd") || low.equals("sdcard")
                    || low.equals("usb") || low.equals("otg") || low.equals("o nho ngoai")) {
                File ext = firstExternalVolume(context);
                return ext != null ? ext : Fm.internalRoot();
            }
        }
        if (low.equals("tai xuong") || low.equals("download") || low.equals("downloads")) {
            return pickExistingOrDefault(base, "Download", "Downloads");
        }
        if (low.equals("tai lieu") || low.equals("document") || low.equals("documents")) {
            return pickExistingOrDefault(base, "Documents");
        }
        if (low.equals("video") || low.equals("videos") || low.equals("phim")
                || low.equals("movie") || low.equals("movies")) {
            return pickExistingOrDefault(base, "Movies", "Video", "Videos", "DCIM/Camera");
        }
        if (low.equals("anh") || low.equals("hinh anh") || low.equals("hinh")
                || low.equals("picture") || low.equals("pictures")) {
            return pickExistingOrDefault(base, "Pictures", "DCIM");
        }
        if (low.equals("anh chup man hinh") || low.equals("chup man hinh")
                || low.equals("screenshot") || low.equals("screenshots")) {
            return pickExistingOrDefault(base, "Pictures/Screenshots", "DCIM/Screenshots", "Screenshots");
        }
        if (low.equals("camera") || low.equals("may anh") || low.equals("anh chup") || low.equals("dcim")) {
            return pickExistingOrDefault(base, "DCIM/Camera", "DCIM");
        }
        if (low.equals("nhac") || low.equals("am thanh") || low.equals("music") || low.equals("audio")) {
            return pickExistingOrDefault(base, "Music");
        }
        if (low.equals("ghi am") || low.equals("ban ghi am") || low.equals("ghi am meridian")
                || low.equals("recordings") || low.equals("recording")) {
            return pickExistingOrDefault(base, "Recordings/Meridian", "Recordings", "Music");
        }
        if (low.equals("zalo")) {
            return pickExistingOrDefault(base, "Download/Zalo", "Pictures/Zalo", "Zalo");
        }
        if (low.equals("telegram")) {
            return pickExistingOrDefault(base, "Download/Telegram", "Pictures/Telegram", "Telegram");
        }
        if (low.equals("messenger")) {
            return pickExistingOrDefault(base, "Pictures/Messenger", "Download/Messenger");
        }
        return null;
    }

    private static File matchChildInDir(File parent, String seg) {
        if (parent == null || !parent.isDirectory()) return null;
        File exact = new File(parent, seg);
        if (exact.exists()) return exact;
        File[] list = parent.listFiles();
        if (list == null) return null;
        String folded = Fm.fold(seg);
        File partialMatch = null;
        for (File f : list) {
            String fn = Fm.fold(f.getName());
            if (fn.equals(folded)) return f;
            // So khớp không phân biệt đuôi tệp (ví dụ nói "hop dong" khớp "hop_dong.pdf")
            int dot = fn.lastIndexOf('.');
            if (dot > 0 && fn.substring(0, dot).equals(folded)) return f;
            if (partialMatch == null && fn.contains(folded)) partialMatch = f;
        }
        return partialMatch;
    }

    /**
     * Giải mã thư mục từ đường dẫn tuyệt đối HOẶC mô tả tự nhiên tiếng Việt.
     */
    static File resolveNaturalDir(Context context, String raw) {
        if (raw == null || raw.trim().isEmpty()) return Fm.internalRoot();
        String trimmed = raw.trim();
        if (trimmed.startsWith("/")) {
            File direct = new File(trimmed);
            if (isInsideAnyRoot(context, direct)) return direct;
        }
        List<String> segs = splitNaturalSegments(trimmed);
        if (segs.isEmpty()) return Fm.internalRoot();
        File cur = Fm.internalRoot();
        for (int i = 0; i < segs.size(); i++) {
            String seg = segs.get(i);
            File aliased = resolveAliasInBase(context, cur, seg, i == 0);
            if (aliased != null) {
                cur = aliased;
                continue;
            }
            File matched = matchChildInDir(cur, seg);
            if (matched != null) {
                cur = matched;
            } else {
                cur = new File(cur, seg);
            }
        }
        return isInsideAnyRoot(context, cur) ? cur : null;
    }

    /**
     * Giải mã tệp hoặc thư mục: hỗ trợ đường dẫn tuyệt đối, đường dẫn tự nhiên ("Tải xuống/baocao.pdf"),
     * từ khóa "mới nhất" ("moi_nhat", "tệp mới tải về nhất", "bản ghi âm mới nhất", "ảnh chụp màn hình mới nhất"),
     * hoặc chỉ tên tệp ngắn (tự tìm trong các thư mục phổ biến rồi quét bộ nhớ).
     */
    static File resolveNaturalPath(Context context, String raw, String categoryHint) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String trimmed = raw.trim();
        String low = Fm.fold(trimmed);

        // 1. Từ khóa ngữ cảnh "mới nhất"
        if (low.contains("anh chup man hinh") && low.contains("moi nhat") || low.equals("latest_screenshot")) {
            return latestScreenshot();
        }
        if ((low.contains("ghi am") && low.contains("moi nhat")) || low.equals("latest_recording")) {
            return latestFileInDirs(new File[]{
                    new File(Fm.internalRoot(), "Recordings/Meridian"),
                    new File(Fm.internalRoot(), "Recordings"),
                    new File(Fm.internalRoot(), "Music")
            }, Fm.CAT_AUDIO, null);
        }
        if (low.equals("latest") || low.equals("moi nhat") || low.equals("moi_nhat")
                || low.contains("moi tai ve") || low.contains("vua tai") || low.contains("moi nhat")) {
            String cat = categoryHint;
            if (cat == null) {
                if (low.contains("zip") || low.contains("nen") || low.contains("rar") || low.contains("7z")) cat = Fm.CAT_ARCHIVE;
                else if (low.contains("apk")) cat = Fm.CAT_APK;
                else if (low.contains("pdf") || low.contains("tai lieu") || low.contains("docx")) cat = Fm.CAT_DOC;
                else if (low.contains("anh") || low.contains("hinh")) cat = Fm.CAT_IMAGE;
                else if (low.contains("video") || low.contains("phim")) cat = Fm.CAT_VIDEO;
                else if (low.contains("nhac") || low.contains("am thanh")) cat = Fm.CAT_AUDIO;
            }
            return latestFileInDirs(commonRecentRoots(), cat, null);
        }

        // 2. Đường dẫn tuyệt đối
        if (trimmed.startsWith("/")) {
            File direct = new File(trimmed);
            if (isInsideAnyRoot(context, direct) && direct.exists()) return direct;
        }

        // 3. Đường dẫn tự nhiên nhiều chặng ("Bộ nhớ trong/Video/clip.mp4", "Tải xuống/baocao.pdf")
        File byNatural = resolveNaturalDir(context, trimmed);
        if (byNatural != null && byNatural.exists()) return byNatural;

        // 4. Tên ngắn không có đường dẫn -> ưu tiên tìm ở các thư mục phổ biến rồi quét toàn máy
        if (!trimmed.contains("/") && !trimmed.contains("\\")) {
            for (File root : commonRecentRoots()) {
                File m = matchChildInDir(root, trimmed);
                if (m != null && m.exists()) return m;
            }
            File mRoot = matchChildInDir(Fm.internalRoot(), trimmed);
            if (mRoot != null && mRoot.exists()) return mRoot;
            List<File> found = new ArrayList<>();
            searchWalk(Fm.internalRoot(), Fm.fold(trimmed), null, null, null, found, 5, 0);
            if (!found.isEmpty()) {
                Collections.sort(found, new Comparator<File>() {
                    @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
                });
                return found.get(0);
            }
        }
        return null;
    }

    private static File[] commonRecentRoots() {
        File root = Fm.internalRoot();
        return new File[]{
                new File(root, "Download"),
                new File(root, "Documents"),
                new File(root, "Pictures"),
                new File(root, "DCIM"),
                new File(root, "Movies"),
                new File(root, "Music"),
                new File(root, "Recordings")
        };
    }

    private static File latestFileInDirs(File[] dirs, String category, String ext) {
        File best = null;
        for (File d : dirs) {
            if (d == null || !d.isDirectory()) continue;
            best = findLatestWalk(d, category, ext, best, 0);
        }
        return best;
    }

    private static File findLatestWalk(File dir, String category, String ext, File best, int depth) {
        if (depth > 4) return best;
        File[] list = dir.listFiles();
        if (list == null) return best;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                best = findLatestWalk(f, category, ext, best, depth + 1);
            } else {
                if (category != null && !matchesCategory(f, category)) continue;
                if (ext != null && !ext.isEmpty() && !ext.equalsIgnoreCase(Fm.ext(f.getName()))) continue;
                if (best == null || f.lastModified() > best.lastModified()) best = f;
            }
        }
        return best;
    }

    private static String normalizeCategory(String raw) {
        if (raw == null) return null;
        String c = Fm.fold(raw.trim());
        if (c.isEmpty() || "all".equals(c) || "tat ca".equals(c)) return null;
        if ("image".equals(c) || "anh".equals(c) || "hinh".equals(c)) return Fm.CAT_IMAGE;
        if ("video".equals(c) || "phim".equals(c)) return Fm.CAT_VIDEO;
        if ("audio".equals(c) || "nhac".equals(c) || "am thanh".equals(c)) return Fm.CAT_AUDIO;
        if ("doc".equals(c) || "document".equals(c) || "tai lieu".equals(c)) return Fm.CAT_DOC;
        if ("text".equals(c) || "van ban".equals(c)) return Fm.CAT_TEXT;
        if ("apk".equals(c) || "ung dung".equals(c)) return Fm.CAT_APK;
        if ("archive".equals(c) || "zip".equals(c) || "nen".equals(c)) return Fm.CAT_ARCHIVE;
        return c;
    }

    private static boolean matchesCategory(File f, String cat) {
        if (cat == null) return true;
        String actual = Fm.category(f);
        if (Fm.CAT_DOC.equals(cat)) {
            return Fm.CAT_DOC.equals(actual) || Fm.CAT_TEXT.equals(actual);
        }
        return cat.equals(actual);
    }

    // =========================================================================
    //  2. CÁC CÔNG CỤ CỐT LÕI (1 - 16)
    // =========================================================================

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

    private static String runList(Context context, JSONObject args) throws Exception {
        String p = args.optString("path", "").trim();
        File dir = p.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, p);
        if (dir == null || !dir.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục: " + p, null);
        }
        String cat = normalizeCategory(args.optString("category", ""));
        final String sort = args.optString("sort", "name").trim().toLowerCase(Locale.ROOT);
        int limit = Math.max(1, Math.min(100, args.optInt("limit", 30)));
        File[] raw = dir.listFiles();
        if (raw == null) {
            return PluginToolProvider.result("error", "Không có quyền đọc thư mục " + dir.getName(), null);
        }
        List<File> filtered = new ArrayList<>();
        for (File f : raw) {
            if (f.getName().startsWith(".")) continue;
            if (cat != null && !f.isDirectory() && !matchesCategory(f, cat)) continue;
            if (cat != null && f.isDirectory()) continue;
            filtered.add(f);
        }
        Collections.sort(filtered, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                if ("date".equals(sort)) return Long.compare(b.lastModified(), a.lastModified());
                if ("size".equals(sort)) return Long.compare(b.length(), a.length());
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        JSONArray items = new JSONArray();
        for (int i = 0; i < filtered.size() && items.length() < limit; i++) {
            File f = filtered.get(i);
            items.put(new JSONObject()
                    .put("name", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("is_dir", f.isDirectory())
                    .put("size", f.isDirectory() ? 0 : f.length())
                    .put("size_text", f.isDirectory() ? "Thư mục" : Fm.size(f.length()))
                    .put("modified", Fm.date(f.lastModified())));
        }
        String title = context != null ? Fm.folderTitle(context, dir) : dir.getName();
        return PluginToolProvider.result("success",
                "Thư mục " + title + " có " + filtered.size() + " mục.",
                new JSONObject().put("path", dir.getAbsolutePath()).put("total", filtered.size()).put("items", items));
    }

    private static String runSearch(Context context, JSONObject args) throws Exception {
        String q = Fm.fold(args.optString("query", "").trim());
        String contentQ = Fm.fold(args.optString("content_query", "").trim());
        String ext = args.optString("ext", "").trim().toLowerCase(Locale.ROOT).replace(".", "");
        String cat = normalizeCategory(args.optString("category", ""));
        if (q.isEmpty() && contentQ.isEmpty() && ext.isEmpty() && cat == null) {
            return PluginToolProvider.result("error", "Cần nhập từ khóa, nội dung hoặc loại tệp để tìm kiếm.", null);
        }
        String p = args.optString("path", "").trim();
        File root = p.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, p);
        if (root == null || !root.isDirectory()) root = Fm.internalRoot();
        int limit = Math.max(1, Math.min(50, args.optInt("limit", 20)));
        List<File> found = new ArrayList<>();
        searchWalk(root, q.isEmpty() ? null : q, contentQ.isEmpty() ? null : contentQ,
                ext.isEmpty() ? null : ext, cat, found, limit, 0);
        JSONArray items = new JSONArray();
        for (File f : found) {
            items.put(new JSONObject()
                    .put("name", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("is_dir", f.isDirectory())
                    .put("size_text", f.isDirectory() ? "Thư mục" : Fm.size(f.length()))
                    .put("modified", Fm.date(f.lastModified())));
        }
        String msg = found.isEmpty() ? "Không tìm thấy tệp nào khớp yêu cầu."
                : "Tìm thấy " + found.size() + " mục phù hợp.";
        return PluginToolProvider.result("success", msg, new JSONObject().put("items", items));
    }

    private static void searchWalk(File dir, String nameQ, String contentQ, String ext, String cat,
                                   List<File> out, int limit, int depth) {
        if (depth > 32 || out.size() >= limit) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (out.size() >= limit) return;
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (contentQ == null && ext == null && cat == null && nameQ != null && Fm.fold(n).contains(nameQ)) {
                    out.add(f);
                }
                if (!"Android".equals(n)) searchWalk(f, nameQ, contentQ, ext, cat, out, limit, depth + 1);
            } else {
                if (nameQ != null && !Fm.fold(n).contains(nameQ)) continue;
                if (ext != null && !ext.equalsIgnoreCase(Fm.ext(n))) continue;
                if (cat != null && !matchesCategory(f, cat)) continue;
                if (contentQ != null) {
                    if (f.length() > 4 * 1024 * 1024) continue;
                    String text = FmQuickPeek.readDocumentText(null, f, 20000);
                    if (text == null || !Fm.fold(text).contains(contentQ)) continue;
                }
                out.add(f);
            }
        }
    }

    private static String runRecent(Context context, JSONObject args) throws Exception {
        int days = Math.max(1, Math.min(60, args.optInt("days", 7)));
        int limit = Math.max(1, Math.min(50, args.optInt("limit", 15)));
        String cat = normalizeCategory(args.optString("category", ""));
        String ext = args.optString("ext", "").trim().toLowerCase(Locale.ROOT).replace(".", "");
        long cutoff = System.currentTimeMillis() - days * 86400000L;
        List<File> recent = new ArrayList<>();
        for (File r : commonRecentRoots()) {
            if (r != null && r.isDirectory()) collectRecent(r, cutoff, cat, ext.isEmpty() ? null : ext, recent, 0);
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

    private static void collectRecent(File dir, long cutoff, String cat, String ext, List<File> out, int depth) {
        if (depth > 4 || out.size() >= 250) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                collectRecent(f, cutoff, cat, ext, out, depth + 1);
            } else if (f.lastModified() >= cutoff) {
                if (cat != null && !matchesCategory(f, cat)) continue;
                if (ext != null && !ext.equalsIgnoreCase(Fm.ext(f.getName()))) continue;
                out.add(f);
            }
        }
    }

    private static String runOpen(Context context, JSONObject args) throws Exception {
        String path = args.optString("path", "").trim();
        String action = args.optString("action", "").trim();
        if (!path.isEmpty()) {
            File target = resolveNaturalPath(context, path, null);
            if (target != null && target.isFile()) {
                String cat = Fm.category(target);
                String ext = Fm.ext(target.getName());
                if (Fm.CAT_TEXT.equals(cat) || "docx".equals(ext) || "rtf".equals(ext)) {
                    if (PluginHostBridge.openFileInEditor(context, target)) {
                        return PluginToolProvider.result("success", "Đã mở " + target.getName() + " trong Trình soạn thảo.",
                                new JSONObject().put("path", target.getAbsolutePath()));
                    }
                }
                if (Fm.CAT_AUDIO.equals(cat) || Fm.CAT_IMAGE.equals(cat) || Fm.CAT_APK.equals(cat)) {
                    Intent i = FmUri.launcherIntent(context,
                            target.getParentFile() != null ? target.getParentFile().getAbsolutePath() : null, null);
                    i.putExtra("focus_name", target.getName());
                    context.startActivity(i);
                    return PluginToolProvider.result("success", "Đã mở Quản lý tệp tới " + target.getName() + ".",
                            new JSONObject().put("path", target.getAbsolutePath()));
                }
                try {
                    context.startActivity(FmUri.viewIntent(context, target, null));
                    return PluginToolProvider.result("success", "Đã mở " + target.getName() + ".",
                            new JSONObject().put("path", target.getAbsolutePath()));
                } catch (Exception ignored) {
                    Intent i = FmUri.launcherIntent(context,
                            target.getParentFile() != null ? target.getParentFile().getAbsolutePath() : null, null);
                    i.putExtra("focus_name", target.getName());
                    context.startActivity(i);
                    return PluginToolProvider.result("success", "Đã mở thư mục chứa " + target.getName() + ".",
                            new JSONObject().put("path", target.getAbsolutePath()));
                }
            }
            File dir = target != null && target.isDirectory() ? target : resolveNaturalDir(context, path);
            if (dir != null && dir.isDirectory()) {
                context.startActivity(FmUri.launcherIntent(context, dir.getAbsolutePath(),
                        action.isEmpty() ? null : action));
                String title = Fm.folderTitle(context, dir);
                return PluginToolProvider.result("success", "Đã mở thư mục " + title + ".",
                        new JSONObject().put("path", dir.getAbsolutePath()));
            }
            return PluginToolProvider.result("error", "Không tìm thấy thư mục hoặc tệp: " + path, null);
        }
        context.startActivity(FmUri.launcherIntent(context, null, action.isEmpty() ? null : action));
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
            File dir = p.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, p);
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

    private static String runReadText(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File f = resolveNaturalPath(context, raw, Fm.CAT_DOC);
        if (f == null || !f.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp: " + raw, null);
        }
        int max = args.optInt("max_chars", 0);
        String ext = Fm.ext(f.getName());
        String content;
        if ("docx".equals(ext)) {
            content = FmViewers.docxText(f);
        } else if ("pdf".equals(ext)) {
            content = FmQuickPeek.readDocumentText(context, f, max > 0 ? max : 20000);
        } else {
            content = FmViewers.readText(f, FmViewers.MAX_READ);
        }
        boolean truncated = max > 0 && content.length() > max;
        if (truncated) content = content.substring(0, max);
        return PluginToolProvider.result("success",
                "Đã đọc tệp " + f.getName() + (truncated ? " (đã rút gọn)." : "."),
                new JSONObject().put("name", f.getName()).put("path", f.getAbsolutePath())
                        .put("text", content).put("truncated", truncated));
    }

    private static String runCreateFolder(Context context, JSONObject args) throws Exception {
        String name = args.optString("name", "").trim();
        String parentRaw = args.optString("parent", "").trim();
        if (name.isEmpty()) {
            return PluginToolProvider.result("error", "Cần nhập tên thư mục mới.", null);
        }
        File parent = parentRaw.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, parentRaw);
        if (parent == null || !parent.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục cha: " + parentRaw, null);
        }
        // Hỗ trợ tạo cả thư mục nhiều cấp (ví dụ "Hoc tap/Toan")
        List<String> parts = splitNaturalSegments(name);
        if (parts.isEmpty()) {
            return PluginToolProvider.result("error", "Tên thư mục không hợp lệ: " + name, null);
        }
        File target = parent;
        for (String seg : parts) {
            if (!Fm.validName(seg)) {
                return PluginToolProvider.result("error", "Tên thư mục không hợp lệ: " + seg, null);
            }
            target = new File(target, seg);
        }
        if (target.exists()) {
            return PluginToolProvider.result("error", "Thư mục đã tồn tại: " + target.getName(), null);
        }
        if (!target.mkdirs()) {
            return PluginToolProvider.result("error", "Không tạo được thư mục " + target.getName(), null);
        }
        return PluginToolProvider.result("success", "Đã tạo thư mục " + target.getName() + ".",
                new JSONObject().put("path", target.getAbsolutePath()));
    }

    private static String runRename(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        String newName = args.optString("new_name", "").trim();
        if (!Fm.validName(newName)) {
            return PluginToolProvider.result("error", "Tên mới không hợp lệ: " + newName, null);
        }
        File src = resolveNaturalPath(context, raw, null);
        if (src == null || !src.exists() || src.getParentFile() == null) {
            return PluginToolProvider.result("error", "Không tìm thấy mục cần đổi tên: " + raw, null);
        }
        // Nếu người dùng không đọc đuôi tệp khi đổi tên tệp, giữ nguyên đuôi gốc
        if (src.isFile() && !newName.contains(".")) {
            String oldExt = Fm.ext(src.getName());
            if (!oldExt.isEmpty()) newName = newName + "." + oldExt;
        }
        File dst = new File(src.getParentFile(), newName);
        if (dst.exists()) {
            return PluginToolProvider.result("error", "Đã có mục trùng tên: " + newName, null);
        }
        if (!src.renameTo(dst)) {
            return PluginToolProvider.result("error", "Không đổi tên được " + src.getName(), null);
        }
        return PluginToolProvider.result("success", "Đã đổi tên " + src.getName() + " thành " + newName + ".",
                new JSONObject().put("path", dst.getAbsolutePath()));
    }

    private static String runDeleteToTrash(Context context, JSONObject args) throws Exception {
        List<File> targets = collectTargetsFromArgs(context, args);
        if (targets.isEmpty()) {
            return PluginToolProvider.result("error", "Không tìm thấy mục cần xóa.", null);
        }
        JSONArray trashed = new JSONArray();
        for (File src : targets) {
            FileOps.Trash.put(context, src);
            trashed.put(src.getName());
        }
        String msg = trashed.length() == 1
                ? "Đã chuyển " + trashed.getString(0) + " vào thùng rác."
                : "Đã chuyển " + trashed.length() + " mục vào thùng rác.";
        return PluginToolProvider.result("success", msg, new JSONObject().put("trashed", trashed));
    }

    private static List<File> collectTargetsFromArgs(Context context, JSONObject args) {
        List<File> sources = new ArrayList<>();
        String single = args.optString("path", "").trim();
        if (!single.isEmpty()) {
            File f = resolveNaturalPath(context, single, null);
            if (f != null && f.exists()) sources.add(f);
        }
        JSONArray arr = args.optJSONArray("paths");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                File f = resolveNaturalPath(context, arr.optString(i, ""), null);
                if (f != null && f.exists() && !sources.contains(f)) sources.add(f);
            }
        }
        String dirRaw = args.optString("dir", "").trim();
        String ext = args.optString("ext", "").trim().toLowerCase(Locale.ROOT).replace(".", "");
        String cat = normalizeCategory(args.optString("category", ""));
        if (sources.isEmpty() && !dirRaw.isEmpty()) {
            File d = resolveNaturalDir(context, dirRaw);
            if (d != null && d.isDirectory()) {
                File[] list = d.listFiles();
                if (list != null) {
                    for (File f : list) {
                        if (f.getName().startsWith(".")) continue;
                        if (f.isDirectory()) {
                            if (ext.isEmpty() && cat == null) sources.add(f);
                        } else {
                            if (!ext.isEmpty() && !ext.equalsIgnoreCase(Fm.ext(f.getName()))) continue;
                            if (cat != null && !matchesCategory(f, cat)) continue;
                            sources.add(f);
                        }
                    }
                }
            }
        }
        return sources;
    }

    private static String runZipFiles(Context context, JSONObject args) throws Exception {
        List<File> sources = collectTargetsFromArgs(context, args);
        if (sources.isEmpty()) {
            return PluginToolProvider.result("error", "Không có tệp hoặc thư mục hợp lệ để nén.", null);
        }
        String outName = args.optString("output_name", "").trim();
        if (outName.isEmpty()) {
            outName = (sources.size() == 1 ? sources.get(0).getName() : "nen_tep") + ".zip";
        }
        if (!outName.toLowerCase(Locale.ROOT).endsWith(".zip")) outName += ".zip";
        if (!Fm.validName(outName)) {
            return PluginToolProvider.result("error", "Tên tệp ZIP không hợp lệ.", null);
        }
        File parent = sources.get(0).getParentFile();
        if (parent == null) parent = Fm.internalRoot();
        File outFile = Fm.unique(parent, outName);
        String password = args.optString("password", "");

        if (password != null && !password.isEmpty()) {
            FileOps.Job job = new FileOps.Job();
            job.type = FileOps.ZIP;
            job.sources.addAll(sources);
            job.dest = outFile;
            job.password = password;
            FmZip.writeEncrypted(job);
        } else {
            byte[] buf = new byte[65536];
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outFile))) {
                for (File f : sources) {
                    zipRecursive(zos, f, f.getName(), buf);
                }
            }
        }
        return PluginToolProvider.result("success",
                "Đã nén " + sources.size() + " mục thành " + outFile.getName()
                        + (password != null && !password.isEmpty() ? " (có mật khẩu)" : "")
                        + " (" + Fm.size(outFile.length()) + ").",
                new JSONObject().put("path", outFile.getAbsolutePath()).put("count", sources.size()));
    }

    private static void zipRecursive(ZipOutputStream zos, File f, String entryName, byte[] buf) throws Exception {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children == null || children.length == 0) {
                zos.putNextEntry(new ZipEntry(entryName + "/"));
                zos.closeEntry();
            } else {
                for (File c : children) {
                    zipRecursive(zos, c, entryName + "/" + c.getName(), buf);
                }
            }
        } else if (f.isFile()) {
            zos.putNextEntry(new ZipEntry(entryName));
            try (FileInputStream in = new FileInputStream(f)) {
                int n;
                while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
            }
            zos.closeEntry();
        }
    }

    private static String runTransferFiles(Context context, JSONObject args, boolean move) throws Exception {
        List<File> sources = collectTargetsFromArgs(context, args);
        File destDir = resolveNaturalDir(context, args.optString("dest_dir", "").trim());
        if (sources.isEmpty() || destDir == null) {
            return PluginToolProvider.result("error", "Thiếu mục cần xử lý hoặc thư mục đích không hợp lệ.", null);
        }
        if (!destDir.exists() && !destDir.mkdirs()) {
            return PluginToolProvider.result("error", "Không tạo được thư mục đích " + destDir.getName(), null);
        }
        int done = 0;
        byte[] buf = new byte[65536];
        for (File src : sources) {
            if (src.isDirectory() && Fm.inside(destDir, src)) continue; // Tránh chép thư mục vào chính nó
            File dst = Fm.unique(destDir, src.getName());
            if (move && src.renameTo(dst)) {
                done++;
                continue;
            }
            copyRecursive(src, dst, buf);
            if (move) deleteRecursive(src);
            done++;
        }
        String destLabel = context != null ? Fm.folderTitle(context, destDir) : destDir.getName();
        return PluginToolProvider.result("success",
                (move ? "Đã di chuyển " : "Đã sao chép ") + done + " mục vào " + destLabel + ".",
                new JSONObject().put("count", done).put("dest", destDir.getAbsolutePath()));
    }

    private static void copyRecursive(File src, File dst, byte[] buf) throws Exception {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw new java.io.IOException("Không tạo được thư mục " + dst.getName());
            }
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    copyRecursive(c, new File(dst, c.getName()), buf);
                }
            }
        } else if (src.isFile()) {
            try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    private static String runOcrImage(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File img = raw.isEmpty() ? latestScreenshot() : resolveNaturalPath(context, raw, Fm.CAT_IMAGE);
        if (img == null || !img.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp ảnh để đọc chữ.", null);
        }
        String text = PluginHostBridge.recognizeImageText(context, img);
        if (text == null || text.trim().isEmpty()) {
            return PluginToolProvider.result("error", "Không nhận dạng được chữ trong ảnh " + img.getName(), null);
        }
        String cleaned = text.trim();
        String saveTo = args.optString("save_to", "").trim();
        JSONObject data = new JSONObject().put("name", img.getName()).put("text", cleaned);
        String msg = "Đã đọc chữ trong " + img.getName();
        if (!saveTo.isEmpty()) {
            File out = saveTextOutput(context, saveTo, img.getName() + "_ocr.txt", cleaned);
            if (out != null) {
                data.put("saved_path", out.getAbsolutePath());
                msg += " và lưu vào " + out.getName();
            }
        }
        return PluginToolProvider.result("success", msg + ".", data);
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
        final File f = resolveNaturalPath(context, args.optString("path", "").trim(), Fm.CAT_DOC);
        if (f == null || !f.isFile()) {
            completion.accept(PluginToolProvider.result("error", "Không tìm thấy tệp cần tóm tắt.", null));
            return;
        }
        final String text = FmQuickPeek.readDocumentText(context, f, 16000);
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

    private static String runFindLargeFiles(Context context, JSONObject args) throws Exception {
        long minMb = Math.max(1, args.optLong("min_mb", 50));
        long minBytes = minMb * 1024L * 1024L;
        int limit = Math.max(1, Math.min(50, args.optInt("limit", 15)));
        String p = args.optString("path", "").trim();
        File root = p.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, p);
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
        if (depth > 8 || out.size() >= 250) return;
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

    // =========================================================================
    //  3. CÁC CÔNG CỤ MỚI (17 - 28)
    // =========================================================================

    private static File saveTextOutput(Context context, String rawTarget, String defaultName, String text) throws Exception {
        File target = resolveNaturalDir(context, rawTarget);
        if (target == null) return null;
        if (target.isDirectory()) {
            target = Fm.unique(target, defaultName);
        } else {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
        }
        FmViewers.writeTextAtomic(target, text);
        return target;
    }

    private static String runWriteText(Context context, JSONObject args) throws Exception {
        String mode = args.optString("mode", "create").trim().toLowerCase(Locale.ROOT);
        boolean fromClipboard = args.optBoolean("from_clipboard", false);
        String content = args.optString("content", "");
        if (fromClipboard && context != null) {
            String clip = PluginHostBridge.getClipboardText(context);
            if (clip == null || clip.isEmpty()) {
                return PluginToolProvider.result("error", "Bảng nhớ tạm hiện đang trống.", null);
            }
            content = content.isEmpty() ? clip : (content + "\n" + clip);
        }
        String pathRaw = args.optString("path", "").trim();
        String dirRaw = args.optString("dir", "").trim();
        String name = args.optString("name", "").trim();
        File target;
        if (!pathRaw.isEmpty()) {
            target = resolveNaturalPath(context, pathRaw, Fm.CAT_TEXT);
            if (target == null) target = resolveNaturalDir(context, pathRaw);
        } else {
            File dir = dirRaw.isEmpty()
                    ? Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                    : resolveNaturalDir(context, dirRaw);
            if (dir == null) return PluginToolProvider.result("error", "Thư mục đích không hợp lệ.", null);
            if (!dir.exists()) dir.mkdirs();
            if (name.isEmpty()) name = "ghi_chu.txt";
            if (!name.contains(".")) name += ".txt";
            if (!Fm.validName(name)) return PluginToolProvider.result("error", "Tên tệp không hợp lệ: " + name, null);
            target = "create".equals(mode) ? Fm.unique(dir, name) : new File(dir, name);
        }
        if (target == null || !isInsideAnyRoot(context, target)) {
            return PluginToolProvider.result("error", "Đường dẫn tệp không hợp lệ.", null);
        }
        if (target.getParentFile() != null && !target.getParentFile().exists()) {
            target.getParentFile().mkdirs();
        }
        if ("append".equals(mode) && target.isFile()) {
            String existing = FmViewers.readText(target, FmViewers.MAX_READ);
            String joined = existing.isEmpty() ? content : (existing + "\n" + content);
            FmViewers.writeTextAtomic(target, joined);
            return PluginToolProvider.result("success", "Đã nối thêm nội dung vào " + target.getName() + ".",
                    new JSONObject().put("path", target.getAbsolutePath()));
        }
        FmViewers.writeTextAtomic(target, content);
        return PluginToolProvider.result("success", "Đã lưu tệp " + target.getName() + ".",
                new JSONObject().put("path", target.getAbsolutePath()));
    }

    private static String runExtractArchive(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File archive = resolveNaturalPath(context, raw.isEmpty() ? "moi_nhat" : raw, Fm.CAT_ARCHIVE);
        if (archive == null || !archive.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp nén: " + raw, null);
        }
        String destRaw = args.optString("dest_dir", "").trim();
        File baseDir = destRaw.isEmpty()
                ? (archive.getParentFile() != null ? archive.getParentFile() : Fm.internalRoot())
                : resolveNaturalDir(context, destRaw);
        if (baseDir == null) {
            return PluginToolProvider.result("error", "Thư mục đích không hợp lệ.", null);
        }
        if (!baseDir.exists()) baseDir.mkdirs();
        String folderName = FmArchive.baseName(archive.getName());
        if (folderName == null || folderName.isEmpty()) folderName = "giai_nen";
        File outDir = destRaw.isEmpty() ? Fm.unique(baseDir, folderName) : baseDir;
        if (!outDir.exists()) outDir.mkdirs();

        String password = args.optString("password", "");
        FileOps.Job job = new FileOps.Job();
        job.type = FileOps.UNZIP;
        job.sources.add(archive);
        job.dest = outDir;
        if (password != null && !password.isEmpty()) job.password = password;

        String ext = Fm.ext(archive.getName());
        if ("zip".equals(ext)) {
            FmZip.extractAll(job);
        } else if (FmArchive.kind(archive.getName()) != null) {
            FmArchive.extract(job);
        } else {
            return PluginToolProvider.result("error", "Định dạng không phải tệp nén hỗ trợ: " + archive.getName(), null);
        }
        return PluginToolProvider.result("success",
                "Đã giải nén " + archive.getName() + " vào thư mục " + outDir.getName() + ".",
                new JSONObject().put("dest", outDir.getAbsolutePath()));
    }

    private static String runListArchive(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File archive = resolveNaturalPath(context, raw.isEmpty() ? "moi_nhat" : raw, Fm.CAT_ARCHIVE);
        if (archive == null || !archive.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp nén: " + raw, null);
        }
        int limit = Math.max(1, Math.min(100, args.optInt("limit", 40)));
        JSONArray items = new JSONArray();
        int total = 0;
        String ext = Fm.ext(archive.getName());
        if ("zip".equals(ext)) {
            List<FmZip.Entry> entries = FmZip.list(archive);
            total = entries.size();
            for (int i = 0; i < entries.size() && items.length() < limit; i++) {
                FmZip.Entry e = entries.get(i);
                items.put(new JSONObject()
                        .put("name", e.name)
                        .put("is_dir", e.isDir())
                        .put("size_text", e.isDir() ? "Thư mục" : Fm.size(e.usize)));
            }
        } else if (FmArchive.kind(archive.getName()) != null) {
            List<FmArchive.ArchiveEntry> entries = FmArchive.listEntries(archive);
            total = entries.size();
            for (int i = 0; i < entries.size() && items.length() < limit; i++) {
                FmArchive.ArchiveEntry e = entries.get(i);
                items.put(new JSONObject()
                        .put("name", e.name)
                        .put("is_dir", e.dir)
                        .put("size_text", e.dir ? "Thư mục" : Fm.size(e.size)));
            }
        } else {
            return PluginToolProvider.result("error", "Không hỗ trợ xem nội dung tệp: " + archive.getName(), null);
        }
        return PluginToolProvider.result("success",
                archive.getName() + " chứa " + total + " mục.",
                new JSONObject().put("total", total).put("items", items));
    }

    private static String runTrashManage(Context context, JSONObject args) throws Exception {
        String op = args.optString("operation", "list").trim().toLowerCase(Locale.ROOT);
        List<FileOps.Trash.Item> list = FileOps.Trash.list(context);
        if ("list".equals(op)) {
            JSONArray items = new JSONArray();
            for (FileOps.Trash.Item it : list) {
                items.put(new JSONObject()
                        .put("id", it.id)
                        .put("name", FileOps.Trash.name(it))
                        .put("orig", it.orig)
                        .put("size_text", it.dir ? "Thư mục" : Fm.size(it.size))
                        .put("deleted_at", Fm.date(it.time)));
            }
            return PluginToolProvider.result("success",
                    list.isEmpty() ? "Thùng rác đang trống." : "Thùng rác hiện có " + list.size() + " mục.",
                    new JSONObject().put("total", list.size()).put("items", items));
        }
        if (list.isEmpty()) {
            return PluginToolProvider.result("success", "Thùng rác hiện đang trống.", null);
        }
        if ("restore_latest".equals(op)) {
            FileOps.Trash.Item latest = list.get(0);
            String restoredPath = FileOps.Trash.restore(context, latest.id);
            return PluginToolProvider.result("success", "Đã khôi phục " + FileOps.Trash.name(latest) + ".",
                    new JSONObject().put("path", restoredPath));
        }
        if ("restore".equals(op)) {
            String target = Fm.fold(args.optString("target", "").trim());
            FileOps.Trash.Item match = null;
            for (FileOps.Trash.Item it : list) {
                if (it.id.equals(args.optString("target", "").trim())
                        || (!target.isEmpty() && Fm.fold(FileOps.Trash.name(it)).contains(target))) {
                    match = it;
                    break;
                }
            }
            if (match == null) {
                return PluginToolProvider.result("error", "Không tìm thấy mục cần khôi phục trong thùng rác.", null);
            }
            String restoredPath = FileOps.Trash.restore(context, match.id);
            return PluginToolProvider.result("success", "Đã khôi phục " + FileOps.Trash.name(match) + ".",
                    new JSONObject().put("path", restoredPath));
        }
        if ("restore_all".equals(op)) {
            int count = 0;
            for (FileOps.Trash.Item it : list) {
                FileOps.Trash.restore(context, it.id);
                count++;
            }
            return PluginToolProvider.result("success", "Đã khôi phục toàn bộ " + count + " mục từ thùng rác.",
                    new JSONObject().put("count", count));
        }
        if ("empty".equals(op)) {
            int count = 0;
            for (FileOps.Trash.Item it : list) {
                FileOps.Trash.remove(context, it.id, true);
                count++;
            }
            return PluginToolProvider.result("success", "Đã dọn sạch " + count + " mục trong thùng rác.",
                    new JSONObject().put("count", count));
        }
        return PluginToolProvider.result("error", "Thao tác thùng rác không hợp lệ: " + op, null);
    }

    private static String runAnalyzeFolder(Context context, JSONObject args) throws Exception {
        String p = args.optString("path", "").trim();
        File root = p.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, p);
        if (root == null || !root.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục để phân tích: " + p, null);
        }
        int limit = Math.max(1, Math.min(30, args.optInt("limit", 10)));
        List<FmAnalyzer.UsageEntry> usage = FmAnalyzer.analyzeStorage(root);
        JSONArray items = new JSONArray();
        for (int i = 0; i < usage.size() && i < limit; i++) {
            FmAnalyzer.UsageEntry u = usage.get(i);
            items.put(new JSONObject()
                    .put("name", u.file.getName())
                    .put("path", u.file.getAbsolutePath())
                    .put("is_dir", u.file.isDirectory())
                    .put("size_text", Fm.size(u.bytes))
                    .put("percent", u.percent));
        }
        String title = context != null ? Fm.folderTitle(context, root) : root.getName();
        return PluginToolProvider.result("success",
                "Đã phân tích dung lượng " + title + " (" + items.length() + " mục lớn nhất).",
                new JSONObject().put("path", root.getAbsolutePath()).put("items", items));
    }

    private static String runFindDuplicates(Context context, JSONObject args) throws Exception {
        String p = args.optString("path", "").trim();
        File root = p.isEmpty() ? Fm.internalRoot() : resolveNaturalDir(context, p);
        if (root == null || !root.isDirectory()) root = Fm.internalRoot();
        long minKb = Math.max(1, args.optLong("min_kb", 100));
        boolean clean = args.optBoolean("clean", false);
        List<FmAnalyzer.DuplicateGroup> groups = FmAnalyzer.findDuplicates(root, minKb * 1024L);
        if (groups.isEmpty()) {
            return PluginToolProvider.result("success", "Không tìm thấy tệp trùng lặp nào.", null);
        }
        long totalReclaim = 0;
        int cleanedCount = 0;
        JSONArray arr = new JSONArray();
        for (int i = 0; i < groups.size(); i++) {
            FmAnalyzer.DuplicateGroup g = groups.get(i);
            totalReclaim += g.reclaimableBytes();
            if (clean && context != null) {
                for (int k = 1; k < g.files.size(); k++) {
                    FileOps.Trash.put(context, g.files.get(k));
                    cleanedCount++;
                }
            }
            if (i < 15) {
                JSONArray files = new JSONArray();
                for (File f : g.files) files.put(f.getAbsolutePath());
                arr.put(new JSONObject()
                        .put("size_text", Fm.size(g.fileSize))
                        .put("count", g.files.size())
                        .put("files", files));
            }
        }
        String msg = clean
                ? "Đã chuyển " + cleanedCount + " bản trùng vào thùng rác, giải phóng " + Fm.size(totalReclaim) + "."
                : "Tìm thấy " + groups.size() + " nhóm tệp trùng lặp, có thể giải phóng " + Fm.size(totalReclaim) + ".";
        return PluginToolProvider.result("success", msg,
                new JSONObject().put("groups", groups.size()).put("reclaimable", Fm.size(totalReclaim)).put("items", arr));
    }

    private static String runAutoOrganize(Context context, JSONObject args) throws Exception {
        String p = args.optString("path", "").trim();
        File dir = p.isEmpty()
                ? Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                : resolveNaturalDir(context, p);
        if (dir == null || !dir.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục để sắp xếp: " + p, null);
        }
        File[] list = dir.listFiles();
        if (list == null) {
            return PluginToolProvider.result("error", "Không đọc được thư mục " + dir.getName(), null);
        }
        Map<String, Integer> movedByGroup = new LinkedHashMap<>();
        int totalMoved = 0;
        for (File f : list) {
            if (!f.isFile() || f.getName().startsWith(".")) continue;
            String cat = Fm.category(f);
            String sub;
            if (Fm.CAT_IMAGE.equals(cat)) sub = "Ảnh";
            else if (Fm.CAT_VIDEO.equals(cat)) sub = "Video";
            else if (Fm.CAT_AUDIO.equals(cat)) sub = "Âm thanh";
            else if (Fm.CAT_DOC.equals(cat) || Fm.CAT_TEXT.equals(cat)) sub = "Tài liệu";
            else if (Fm.CAT_APK.equals(cat)) sub = "Ứng dụng APK";
            else if (Fm.CAT_ARCHIVE.equals(cat)) sub = "Tệp nén";
            else continue;
            File subDir = new File(dir, sub);
            if (!subDir.exists()) subDir.mkdirs();
            File dst = Fm.unique(subDir, f.getName());
            if (f.renameTo(dst)) {
                totalMoved++;
                movedByGroup.put(sub, movedByGroup.getOrDefault(sub, 0) + 1);
            }
        }
        if (totalMoved == 0) {
            return PluginToolProvider.result("success", "Thư mục " + dir.getName() + " đã gọn, không có tệp rời cần phân loại.", null);
        }
        StringBuilder sb = new StringBuilder("Đã phân loại ").append(totalMoved).append(" tệp trong ").append(dir.getName()).append(": ");
        boolean first = true;
        for (Map.Entry<String, Integer> e : movedByGroup.entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            sb.append(e.getValue()).append(" ").append(e.getKey());
        }
        return PluginToolProvider.result("success", sb.toString() + ".",
                new JSONObject().put("moved", totalMoved).put("path", dir.getAbsolutePath()));
    }

    private static String runFileInfo(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File f = resolveNaturalPath(context, raw, null);
        if (f == null || !f.exists()) {
            return PluginToolProvider.result("error", "Không tìm thấy mục: " + raw, null);
        }
        String props = FmInfo.properties(context, f);
        JSONObject data = new JSONObject()
                .put("name", f.getName())
                .put("path", f.getAbsolutePath())
                .put("is_dir", f.isDirectory())
                .put("properties", props);
        String verify = args.optString("verify_sha256", "").trim();
        if (args.optBoolean("verify_clipboard", false) && verify.isEmpty() && context != null) {
            String clip = PluginHostBridge.getClipboardText(context);
            if (clip != null) verify = clip.trim();
        }
        boolean wantHash = args.optBoolean("include_hash", false) || !verify.isEmpty();
        String msg = props;
        if (wantHash && f.isFile()) {
            String sha = FmInfo.hash(f, "SHA-256");
            data.put("sha256", sha);
            if (!verify.isEmpty()) {
                boolean matched = sha.equalsIgnoreCase(verify.replaceAll("\\s+", ""));
                data.put("hash_matched", matched);
                msg = (matched ? "Mã SHA-256 khớp hoàn toàn với mã đối chiếu. " : "Cảnh báo: Mã SHA-256 KHÔNG khớp với mã đối chiếu. ") + props;
            }
        }
        return PluginToolProvider.result("success", msg, data);
    }

    private static String runShareFile(Context context, JSONObject args) throws Exception {
        List<File> files = new ArrayList<>();
        for (File f : collectTargetsFromArgs(context, args)) {
            if (f.isFile()) files.add(f);
        }
        if (files.isEmpty()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp để chia sẻ.", null);
        }
        Intent share;
        if (files.size() == 1) {
            File f = files.get(0);
            share = new Intent(Intent.ACTION_SEND);
            share.setType(Fm.mime(f.getName()));
            share.putExtra(Intent.EXTRA_STREAM, FmUri.uriFor(context, f));
        } else {
            ArrayList<Uri> uris = new ArrayList<>();
            for (File f : files) uris.add(FmUri.uriFor(context, f));
            share = new Intent(Intent.ACTION_SEND_MULTIPLE);
            share.setType("*/*");
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent chooser = Intent.createChooser(share, "Chia sẻ tệp");
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(chooser);
        return PluginToolProvider.result("success",
                files.size() == 1 ? "Đã mở hộp chia sẻ cho " + files.get(0).getName() + "."
                        : "Đã mở hộp chia sẻ cho " + files.size() + " tệp.", null);
    }

    private static void runAskFile(Context context, JSONObject args, final Consumer<String> completion) throws Exception {
        final File f = resolveNaturalPath(context, args.optString("path", "").trim(), Fm.CAT_DOC);
        final String question = args.optString("question", "").trim();
        if (f == null || !f.isFile()) {
            completion.accept(PluginToolProvider.result("error", "Không tìm thấy tệp để hỏi đáp.", null));
            return;
        }
        if (question.isEmpty()) {
            completion.accept(PluginToolProvider.result("error", "Cần nêu câu hỏi về tệp.", null));
            return;
        }
        final String text = FmQuickPeek.readDocumentText(context, f, 16000);
        if (text.isEmpty()) {
            completion.accept(PluginToolProvider.result("error", "Không đọc được văn bản từ " + f.getName(), null));
            return;
        }
        String prompt = "Dựa vào nội dung tệp \"" + f.getName() + "\" dưới đây, hãy trả lời ngắn gọn, chính xác bằng tiếng Việt câu hỏi: "
                + question + "\n\nNội dung tệp:\n" + text;
        PluginHostBridge.askLocalLlm(context, prompt, new Consumer<String>() {
            @Override
            public void accept(String llmOut) {
                String ans = (llmOut != null && !llmOut.trim().isEmpty())
                        ? llmOut.trim() : FmQuickPeek.answerLocalFallback(text, question);
                try {
                    completion.accept(PluginToolProvider.result("success", ans,
                            new JSONObject().put("name", f.getName()).put("answer", ans)));
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi tạo câu trả lời.", null));
                }
            }
        });
    }

    private static void runTranslateFile(final Context context, JSONObject args, final Consumer<String> completion) throws Exception {
        final File f = resolveNaturalPath(context, args.optString("path", "").trim(), Fm.CAT_DOC);
        if (f == null || !f.isFile()) {
            completion.accept(PluginToolProvider.result("error", "Không tìm thấy tệp cần dịch.", null));
            return;
        }
        final String targetLang = args.optString("target_lang", "tiếng Việt").trim();
        final String saveTo = args.optString("save_to", "").trim();
        final String text = FmQuickPeek.readDocumentText(context, f, 12000);
        if (text.isEmpty()) {
            completion.accept(PluginToolProvider.result("error", "Không trích xuất được văn bản từ " + f.getName(), null));
            return;
        }
        Consumer<String> finish = new Consumer<String>() {
            @Override
            public void accept(String translated) {
                try {
                    if (translated == null || translated.trim().isEmpty()) {
                        completion.accept(PluginToolProvider.result("error", "Không dịch được tệp " + f.getName(), null));
                        return;
                    }
                    String outText = translated.trim();
                    JSONObject data = new JSONObject().put("name", f.getName()).put("translated", outText);
                    String msg = "Đã dịch " + f.getName() + " sang " + targetLang + ".";
                    if (!saveTo.isEmpty()) {
                        File out = saveTextOutput(context, saveTo, f.getName() + "_dich.txt", outText);
                        if (out != null) {
                            data.put("saved_path", out.getAbsolutePath());
                            msg += " Đã lưu vào " + out.getName() + ".";
                        }
                    }
                    completion.accept(PluginToolProvider.result("success", msg, data));
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi khi lưu bản dịch.", null));
                }
            }
        };
        if (Fm.fold(targetLang).contains("viet")) {
            PluginHostBridge.translateText(context, text, finish);
        } else {
            String prompt = "Hãy dịch chính xác nội dung sau sang " + targetLang + ", chỉ trả về bản dịch:\n\n" + text;
            PluginHostBridge.askLocalLlm(context, prompt, finish);
        }
    }

    private static String runPinFolder(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        boolean pinned = args.optBoolean("pinned", true);
        File dir = resolveNaturalDir(context, raw);
        if (dir == null || !dir.isDirectory()) {
            return PluginToolProvider.result("error", "Không tìm thấy thư mục để ghim: " + raw, null);
        }
        SharedPreferences prefs = context.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        List<String> pins = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("pins", "[]"));
            for (int i = 0; i < a.length(); i++) pins.add(a.getString(i));
        } catch (Exception ignored) {
        }
        String abs = dir.getAbsolutePath();
        pins.remove(abs);
        if (pinned) pins.add(abs);
        String json = new JSONArray(pins).toString();
        prefs.edit().putString("pins", json).apply();
        try {
            File out = new File(context.getFilesDir(), "fm_pinned_export.json");
            FmViewers.writeTextAtomic(out, json);
        } catch (Exception ignored) {
        }
        String title = Fm.folderTitle(context, dir);
        return PluginToolProvider.result("success",
                pinned ? "Đã ghim thư mục " + title + " vào Truy cập nhanh."
                        : "Đã bỏ ghim thư mục " + title + ".",
                new JSONObject().put("path", abs).put("pinned", pinned));
    }

    // =========================================================================
    //  CÔNG CỤ MỚI (GIAI ĐOẠN 1-4): PDF/EPUB, BẢNG, MÔ TẢ ẢNH AI, QR, HỎI ĐÁP THƯ MỤC, GHIM TỆP, TRÌNH SOẠN THẢO
    // =========================================================================

    private static String runReadPdfEpub(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File f = resolveNaturalPath(context, raw, "doc");
        if (f == null || !f.isFile() || !FmDocumentReader.isSupported(f)) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp PDF hoặc EPUB hợp lệ: " + raw, null);
        }
        boolean full = args.optBoolean("full", false);
        boolean allowOcr = args.optBoolean("allow_ocr", true);
        boolean openEditor = args.optBoolean("open_in_editor", false);
        boolean exportTxt = args.optBoolean("export_txt", false);
        int pageArg = args.optInt("page", 0);
        int zeroIdx = pageArg > 0 ? (pageArg - 1) : FmDocumentReader.getSavedPosition(context, f);

        String text;
        String title;
        if (full || exportTxt) {
            text = FmDocumentReader.isPdf(f)
                    ? FmDocumentReader.extractFullPdfText(context, f, allowOcr, 40)
                    : FmDocumentReader.extractFullEpubText(f, 100);
            title = f.getName();
        } else if (FmDocumentReader.isPdf(f)) {
            int total = FmDocumentReader.pdfPageCount(f);
            int clamped = Math.max(0, Math.min(zeroIdx, Math.max(0, total - 1)));
            text = FmDocumentReader.extractPdfPageText(context, f, clamped, allowOcr);
            FmDocumentReader.savePosition(context, f, clamped);
            title = f.getName() + " — Trang " + (clamped + 1) + "/" + total;
        } else {
            List<FmDocumentReader.Chapter> chs = FmDocumentReader.listEpubChapters(f);
            if (chs.isEmpty()) {
                return PluginToolProvider.result("error", "Không đọc được danh sách chương của " + f.getName(), null);
            }
            int clamped = Math.max(0, Math.min(zeroIdx, chs.size() - 1));
            FmDocumentReader.Chapter ch = chs.get(clamped);
            text = FmDocumentReader.extractEpubChapterText(f, ch);
            FmDocumentReader.savePosition(context, f, clamped);
            title = f.getName() + " — Chương " + (clamped + 1) + ": " + ch.title;
        }

        if (text == null || text.trim().isEmpty()) {
            return PluginToolProvider.result("error", "Không trích được nội dung chữ từ " + f.getName(), null);
        }
        JSONObject data = new JSONObject()
                .put("path", f.getAbsolutePath())
                .put("name", f.getName())
                .put("title", title)
                .put("text", text.length() > 6000 ? text.substring(0, 6000) : text);
        String msg = "Đã đọc " + title + ".";
        if (exportTxt) {
            File out = FmDocumentReader.exportToTxt(f, text);
            data.put("saved_path", out.getAbsolutePath());
            msg += " Đã xuất ra tệp " + out.getName() + ".";
        }
        if (openEditor) {
            PluginHostBridge.openTextInEditor(context, title, text);
            msg += " Đã mở trong Trình soạn thảo Meridian.";
        }
        return PluginToolProvider.result("success", msg, data);
    }

    private static String runReadTable(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        File f = resolveNaturalPath(context, raw, "doc");
        if (f == null || !f.isFile() || !FmTableReader.isTableFile(f)) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp bảng CSV hoặc Excel (XLSX): " + raw, null);
        }
        int sheetIdx = Math.max(0, args.optInt("sheet_index", 0));
        String query = args.optString("query", "").trim();
        boolean openEditor = args.optBoolean("open_in_editor", false);
        boolean exportTxt = args.optBoolean("export_txt", false);

        String text = FmTableReader.readTableText(f, sheetIdx, query.isEmpty() ? null : query, 500);
        if (text == null || text.trim().isEmpty()) {
            return PluginToolProvider.result("error", "Bảng tính trống hoặc không đọc được dữ liệu: " + f.getName(), null);
        }
        JSONObject data = new JSONObject()
                .put("path", f.getAbsolutePath())
                .put("name", f.getName())
                .put("text", text.length() > 6000 ? text.substring(0, 6000) : text);
        String msg = "Đã đọc bảng " + f.getName() + ".";
        if (exportTxt) {
            File out = FmDocumentReader.exportToTxt(f, text);
            data.put("saved_path", out.getAbsolutePath());
            msg += " Đã xuất ra " + out.getName() + ".";
        }
        if (openEditor) {
            PluginHostBridge.openTextInEditor(context, f.getName(), text);
            msg += " Đã mở trong Trình soạn thảo Meridian.";
        }
        return PluginToolProvider.result("success", msg, data);
    }

    private static void runDescribeImage(final Context context, JSONObject args, final Consumer<String> completion) throws Exception {
        String raw = args.optString("path", "").trim();
        final boolean openEditor = args.optBoolean("open_in_editor", false);
        final File f = resolveNaturalPath(context, raw, "image");
        if (f == null || !f.isFile() || !Fm.CAT_IMAGE.equals(Fm.category(f))) {
            completion.accept(PluginToolProvider.result("error", "Không tìm thấy tệp ảnh: " + raw, null));
            return;
        }
        String ocr = PluginHostBridge.recognizeImageText(context, f);
        if (ocr != null && !ocr.trim().isEmpty()) {
            FmNotesStore.saveOcr(context, f.getAbsolutePath(), ocr.trim());
        }
        List<FmQrScanner.QrResult> qrs = FmQrScanner.scanImageFile(context, f);
        String qrInfo = "";
        if (!qrs.isEmpty()) {
            qrInfo = qrs.get(0).friendlyLabel + ": " + qrs.get(0).content;
            FmNotesStore.saveQr(context, f.getAbsolutePath(), qrInfo);
        }
        final String fallback = (ocr != null && !ocr.trim().isEmpty())
                ? ("Ảnh có chữ: " + ocr.trim().substring(0, Math.min(ocr.trim().length(), 200)))
                : (!qrInfo.isEmpty() ? ("Ảnh chứa " + qrInfo) : ("Tệp ảnh " + f.getName() + " (" + Fm.size(f.length()) + ")"));
        String prompt = "Mô tả ngắn gọn bằng tiếng Việt (1-3 câu) về tệp ảnh " + f.getName() + " để lưu làm chú thích tìm kiếm.\n"
                + (ocr != null && !ocr.trim().isEmpty() ? ("Chữ trong ảnh: " + ocr.trim().substring(0, Math.min(ocr.trim().length(), 1500)) + "\n") : "")
                + (!qrInfo.isEmpty() ? ("Mã QR: " + qrInfo + "\n") : "");
        PluginHostBridge.askLocalLlm(context, prompt, new Consumer<String>() {
            @Override
            public void accept(String aiOut) {
                try {
                    String desc = (aiOut != null && !aiOut.trim().isEmpty()) ? aiOut.trim() : fallback;
                    FmNotesStore.saveDescription(context, f.getAbsolutePath(), desc);
                    if (openEditor) {
                        PluginHostBridge.openTextInEditor(context, "Mô tả AI - " + f.getName(), desc);
                    }
                    JSONObject data = new JSONObject()
                            .put("path", f.getAbsolutePath())
                            .put("name", f.getName())
                            .put("description", desc);
                    completion.accept(PluginToolProvider.result("success", "Đã mô tả và lưu chú thích cho " + f.getName() + ": " + desc, data));
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi lưu mô tả ảnh.", null));
                }
            }
        });
    }

    private static String runScanQrImage(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        boolean pushLauncher = args.optBoolean("push_to_launcher", false);
        String qrLabel = args.optString("qr_label", "").trim();
        File f = resolveNaturalPath(context, raw, "image");
        if (f == null || !f.isFile() || !Fm.CAT_IMAGE.equals(Fm.category(f))) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp ảnh để quét QR: " + raw, null);
        }
        List<FmQrScanner.QrResult> res = FmQrScanner.scanImageFile(context, f);
        if (res.isEmpty()) {
            return PluginToolProvider.result("error", "Không tìm thấy mã QR hoặc mã vạch nào trong " + f.getName(), null);
        }
        FmQrScanner.QrResult first = res.get(0);
        FmNotesStore.saveQr(context, f.getAbsolutePath(), first.friendlyLabel + ": " + first.content);
        JSONArray arr = new JSONArray();
        for (FmQrScanner.QrResult r : res) {
            arr.put(new JSONObject().put("format", r.format).put("kind", r.kind).put("label", r.friendlyLabel).put("content", r.content));
        }
        JSONObject data = new JSONObject()
                .put("path", f.getAbsolutePath())
                .put("qr_content", first.content)
                .put("kind", first.kind)
                .put("codes", arr);
        String msg = "Tìm thấy " + first.friendlyLabel + " trong " + f.getName() + ": " + first.content;
        if (pushLauncher) {
            String savedName = FmQrScanner.pushQrImageToLauncher(context, f, qrLabel.isEmpty() ? first.friendlyLabel : qrLabel);
            if (savedName != null) {
                data.put("pushed_qr_name", savedName);
                msg += ". Đã đẩy ảnh mã QR này lên Màn hình chính Meridian.";
            }
        }
        return PluginToolProvider.result("success", msg, data);
    }

    private static void runAskFolder(final Context context, JSONObject args, final Consumer<String> completion) throws Exception {
        String raw = args.optString("path", "").trim();
        final String question = args.optString("question", "").trim();
        final boolean openEditor = args.optBoolean("open_in_editor", false);
        final String saveTo = args.optString("save_to", "").trim();
        if (question.isEmpty()) {
            completion.accept(PluginToolProvider.result("error", "Cần nhập câu hỏi để hỏi đáp trên thư mục.", null));
            return;
        }
        final File dir = resolveNaturalDir(context, raw);
        if (dir == null || !dir.isDirectory()) {
            completion.accept(PluginToolProvider.result("error", "Không tìm thấy thư mục: " + raw, null));
            return;
        }
        File[] children = dir.listFiles();
        StringBuilder corpus = new StringBuilder();
        int scanned = 0;
        if (children != null) {
            for (File c : children) {
                if (!c.isFile() || c.getName().startsWith(".")) continue;
                if (scanned >= 25 || corpus.length() >= 18000) break;
                String text = FmQuickPeek.readDocumentText(context, c, 2500);
                if (text == null || text.trim().isEmpty()) continue;
                scanned++;
                corpus.append("\n--- TỆP: ").append(c.getName()).append(" ---\n").append(text.trim()).append("\n");
            }
        }
        if (corpus.length() == 0) {
            completion.accept(PluginToolProvider.result("error", "Không đọc được nội dung văn bản nào trong thư mục " + dir.getName(), null));
            return;
        }
        final String combined = corpus.toString();
        final int finalScanned = scanned;
        String prompt = "Dựa trên nội dung các tệp sau (nêu rõ tên tệp chứa thông tin), hãy trả lời ngắn gọn bằng tiếng Việt: "
                + question + "\n\n" + combined;
        PluginHostBridge.askLocalLlm(context, prompt, new Consumer<String>() {
            @Override
            public void accept(String llmOut) {
                try {
                    String answer = (llmOut != null && !llmOut.trim().isEmpty())
                            ? llmOut.trim() : FmQuickPeek.answerLocalFallback(combined, question);
                    JSONObject data = new JSONObject()
                            .put("folder", dir.getAbsolutePath())
                            .put("scanned_files", finalScanned)
                            .put("answer", answer);
                    String msg = answer;
                    if (!saveTo.isEmpty()) {
                        File out = saveTextOutput(context, saveTo, dir.getName() + "_hoidap.txt",
                                "Câu hỏi: " + question + "\n\nTrả lời:\n" + answer);
                        if (out != null) {
                            data.put("saved_path", out.getAbsolutePath());
                            msg += " (Đã lưu vào " + out.getName() + ")";
                        }
                    }
                    if (openEditor) {
                        PluginHostBridge.openTextInEditor(context, "Hỏi đáp - " + dir.getName(),
                                "Câu hỏi: " + question + "\n\nTrả lời:\n" + answer);
                    }
                    completion.accept(PluginToolProvider.result("success", msg, data));
                } catch (Exception e) {
                    completion.accept(PluginToolProvider.result("error", "Lỗi xử lý kết quả hỏi đáp thư mục.", null));
                }
            }
        });
    }

    private static String runPinFile(Context context, JSONObject args) throws Exception {
        String raw = args.optString("path", "").trim();
        boolean pinned = args.optBoolean("pinned", true);
        boolean asQr = args.optBoolean("as_qr", false);
        String qrLabel = args.optString("qr_label", "").trim();
        File f = resolveNaturalPath(context, raw, null);
        if (f == null || !f.exists()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp hoặc thư mục để ghim: " + raw, null);
        }
        if (asQr && f.isFile() && Fm.CAT_IMAGE.equals(Fm.category(f))) {
            String savedName = FmQrScanner.pushQrImageToLauncher(context, f, qrLabel);
            if (savedName == null) {
                return PluginToolProvider.result("error", "Không gửi được ảnh mã QR lên màn hình chính.", null);
            }
            return PluginToolProvider.result("success",
                    "Đã đẩy ảnh mã QR " + savedName + " lên khu vực QR của Màn hình chính Meridian.",
                    new JSONObject().put("path", f.getAbsolutePath()).put("qr_name", savedName));
        }
        SharedPreferences prefs = context.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        List<String> pins = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("pins", "[]"));
            for (int i = 0; i < a.length(); i++) pins.add(a.getString(i));
        } catch (Exception ignored) {
        }
        String abs = f.getAbsolutePath();
        pins.remove(abs);
        if (pinned) pins.add(abs);
        String json = new JSONArray(pins).toString();
        prefs.edit().putString("pins", json).apply();
        try {
            FmViewers.writeTextAtomic(new File(context.getFilesDir(), "fm_pinned_export.json"), json);
        } catch (Exception ignored) {
        }
        return PluginToolProvider.result("success",
                pinned ? ("Đã ghim " + f.getName() + " vào Truy cập nhanh.")
                        : ("Đã bỏ ghim " + f.getName() + "."),
                new JSONObject().put("path", abs).put("pinned", pinned));
    }

    private static String runOpenInEditor(Context context, JSONObject args) throws Exception {
        String rawPath = args.optString("path", "").trim();
        String title = args.optString("title", "").trim();
        String text = args.optString("text", "");
        if (!text.trim().isEmpty()) {
            String t = title.isEmpty() ? "Tài liệu từ Trợ lý" : title;
            boolean ok = PluginHostBridge.openTextInEditor(context, t, text);
            return PluginToolProvider.result(ok ? "success" : "error",
                    ok ? ("Đã mở \"" + t + "\" trong Trình soạn thảo Meridian.")
                            : "Không mở được Trình soạn thảo Meridian.",
                    new JSONObject().put("title", t));
        }
        File f = resolveNaturalPath(context, rawPath, null);
        if (f == null || !f.isFile()) {
            return PluginToolProvider.result("error", "Không tìm thấy tệp để mở trong Trình soạn thảo: " + rawPath, null);
        }
        boolean ok;
        if (FmTableReader.isTableFile(f)) {
            String content = FmTableReader.readTableText(f, 0, null, 2000);
            ok = PluginHostBridge.openTextInEditor(context, f.getName(), content);
        } else if (FmDocumentReader.isSupported(f)) {
            String content = FmDocumentReader.isPdf(f)
                    ? FmDocumentReader.extractFullPdfText(context, f, true, 40)
                    : FmDocumentReader.extractFullEpubText(f, 100);
            ok = PluginHostBridge.openTextInEditor(context, f.getName(), content);
        } else {
            ok = PluginHostBridge.openFileInEditor(context, f);
        }
        return PluginToolProvider.result(ok ? "success" : "error",
                ok ? ("Đã mở " + f.getName() + " trong Trình soạn thảo Meridian.")
                        : ("Không mở được " + f.getName() + " trong Trình soạn thảo."),
                new JSONObject().put("path", f.getAbsolutePath()).put("name", f.getName()));
    }
}
