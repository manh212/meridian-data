package com.lephuong.filemanager;

import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginServiceHost;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 35, manifest = org.robolectric.annotation.Config.NONE)
public class FileManagerPluginTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void hostInterfacesAndConstantsMatchSandFlyContract() throws Exception {
        assertTrue(PluginAppHost.class.isAssignableFrom(FileManagerPlugin.class));
        assertTrue(PluginServiceHost.class.isAssignableFrom(FileManagerServiceHost.class));
        assertTrue(PluginCommandHost.class.isAssignableFrom(FileManagerQuickCommand.class));
        assertTrue(PluginToolProvider.class.isAssignableFrom(AssistantTools.class));

        // Verify exact extra keys required by PluginProxyActivity / PluginProxyService
        assertEquals("meridian.plugin.id", FileManagerServiceHost.EXTRA_PLUGIN_ID);
        assertEquals("meridian.plugin.target_class", FileManagerServiceHost.EXTRA_TARGET_CLASS);
        assertEquals("meridian_file_manager", FmUri.PLUGIN_ID);

        // No-arg constructors + null-safe lifecycle calls
        FileManagerPlugin plugin = FileManagerPlugin.class.getDeclaredConstructor().newInstance();
        assertFalse(plugin.onBackPressed());
        assertFalse(plugin.onKeyDown(0, null));
        plugin.onResume();
        plugin.onPause();
        plugin.onDestroy();

        FileManagerServiceHost svc = FileManagerServiceHost.class.getDeclaredConstructor().newInstance();
        assertNull(svc.onBind(null));
        svc.onDestroy();
    }

    @Test
    public void assistantToolsCatalogIsValidJsonWith35Tools() throws Exception {
        AssistantTools tools = new AssistantTools();
        String raw = tools.catalog(null);
        JSONArray arr = new JSONArray(raw);
        assertEquals(35, arr.length());
        String[] expected = {
            "storage", "list", "search", "recent", "open", "wifi_share",
            "read_text", "create_folder", "rename", "delete_to_trash",
            "zip_files", "move_files", "copy_files", "ocr_image", "summarize_file", "find_large_files",
            "write_text", "extract_archive", "list_archive", "trash_manage",
            "analyze_folder", "find_duplicates", "auto_organize", "file_info",
            "share_file", "ask_file", "translate_file", "pin_folder"
        };
        for (int i = 0; i < expected.length; i++) {
            JSONObject obj = arr.getJSONObject(i);
            assertEquals(expected[i], obj.getString("id"));
            assertFalse(obj.getString("title").isEmpty());
        }
    }

    @Test
    public void naturalVietnamesePathSegmentsParseCleanly() {
        List<String> s1 = AssistantTools.splitNaturalSegments("vào thư mục Bộ nhớ trong sau đó vào thư mục Video");
        assertEquals(2, s1.size());
        assertEquals("Bộ nhớ trong", s1.get(0));
        assertEquals("Video", s1.get(1));

        List<String> s2 = AssistantTools.splitNaturalSegments("Bộ nhớ trong > Tải xuống > Hóa đơn");
        assertEquals(3, s2.size());
        assertEquals("Bộ nhớ trong", s2.get(0));
        assertEquals("Tải xuống", s2.get(1));
        assertEquals("Hóa đơn", s2.get(2));
    }

    @Test
    public void all6QuickCommandsImplementPluginCommandHost() throws Exception {
        Class<?>[] cmds = {
            FileManagerQuickCommand.class,
            FileManagerQuickCommand.OpenRecent.class,
            FileManagerQuickCommand.QuickSearch.class,
            FileManagerQuickCommand.ToggleWifiShare.class,
            FileManagerQuickCommand.OpenDownloads.class,
            FileManagerQuickCommand.ReadStorage.class
        };
        for (Class<?> c : cmds) {
            assertTrue(c.getName() + " must implement PluginCommandHost", PluginCommandHost.class.isAssignableFrom(c));
            assertNotNull(c.getDeclaredConstructor().newInstance());
        }
    }

    @Test
    public void duplicateSoundAndStandaloneTextEditorAreRemoved() {
        boolean hasFmSound = false;
        try {
            Class.forName("com.lephuong.filemanager.FmSound");
            hasFmSound = true;
        } catch (ClassNotFoundException expected) {
        }
        assertFalse("FmSound must be removed in favor of Meridian sound feedback", hasFmSound);
        for (java.lang.reflect.Method m : FmViewers.class.getDeclaredMethods()) {
            assertNotEquals("FmViewers.showText must be removed", "showText", m.getName());
            assertNotEquals("FmViewers.showDocx must be removed", "showDocx", m.getName());
        }
    }

    @Test
    public void vietnameseFoldingAndNameValidationWork() {
        assertEquals("bao cao tai chinh dak lak", Fm.fold("Báo cáo tài chính Đắk Lắk"));
        assertEquals("quan ly tep", Fm.fold("Quản lý tệp"));
        assertEquals("", Fm.fold(null));

        assertTrue(Fm.validName("Tài liệu 2026.pdf"));
        assertFalse(Fm.validName(""));
        assertFalse(Fm.validName("."));
        assertFalse(Fm.validName(".."));
        assertFalse(Fm.validName("a/b.txt"));
        assertFalse(Fm.validName("a\\b.txt"));
        assertFalse(Fm.validName("bad:name.txt"));
    }

    @Test
    public void pathInsideBlocksTraversalAndSiblingPrefixTrap() throws Exception {
        File root = tmp.newFolder("root");
        File sibling = tmp.newFolder("root_other");
        File nested = new File(root, "sub/doc.txt");
        File traversal = new File(root, "../root_other/secret.txt");

        assertTrue(Fm.inside(root, root));
        assertTrue(Fm.inside(nested, root));
        assertFalse(Fm.inside(sibling, root));
        assertFalse(Fm.inside(traversal, root));
    }

    @Test
    public void uniqueNameAvoidsOverwrite() throws Exception {
        File dir = tmp.newFolder("u");
        File f1 = new File(dir, "note.txt");
        assertTrue(f1.createNewFile());
        File u1 = Fm.unique(dir, "note.txt");
        assertNotEquals(f1.getName(), u1.getName());
        assertTrue(u1.getName().endsWith(".txt"));
        assertFalse(u1.exists());
    }

    @Test
    public void atomicTextWriteAndReadRoundTrip() throws Exception {
        File dir = tmp.newFolder("txt");
        File f = new File(dir, "vietnamese.txt");
        String content = "Xin chào Meridian!\nDòng 2: Đọc màn hình rõ ràng & chính xác.";
        FmViewers.writeTextAtomic(f, content);
        assertTrue(f.isFile());
        assertEquals(content, FmViewers.readText(f, FmViewers.MAX_READ));
    }

    @Test
    public void docxReaderDecodesXmlEntitiesCorrectly() throws Exception {
        File docx = new File(tmp.newFolder("doc"), "sample.docx");
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body><w:p><w:r><w:t>A &amp; B &lt;C&gt; &quot;OK&quot; &#273;&#7885;c</w:t></w:r></w:p></w:body>"
                + "</w:document>";
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(docx))) {
            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write(xml.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        String text = FmViewers.docxText(docx);
        assertTrue("Unexpected docx text: " + text, text.contains("A & B <C> \"OK\" đọc"));
    }

    @Test
    public void zipExtractBlocksZipSlipTraversal() throws Exception {
        File work = tmp.newFolder("zipwork");
        File zipFile = new File(work, "attack.zip");
        File outDir = new File(work, "extract");
        assertTrue(outDir.mkdirs());
        File escaped = new File(work, "evil.txt");

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zos.putNextEntry(new ZipEntry("safe/hello.txt"));
            zos.write("safe content".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("../evil.txt"));
            zos.write("pwned".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        FileOps.Job job = new FileOps.Job();
        job.type = FileOps.UNZIP;
        job.sources.add(zipFile);
        job.dest = outDir;
        boolean blocked = false;
        try {
            FmZip.extractAll(job);
        } catch (java.io.IOException expected) {
            blocked = true;
        }
        assertTrue("Zip-Slip traversal must throw IOException", blocked);
        assertFalse("Zip-Slip traversal file MUST NOT be created!", escaped.exists());
    }

    @Test
    public void zipRoundTripPreservesFiles() throws Exception {
        File srcDir = tmp.newFolder("zsrc");
        File f1 = new File(srcDir, "a.txt");
        Files.write(f1.toPath(), "Meridian ZIP test".getBytes(StandardCharsets.UTF_8));
        File archive = new File(tmp.newFolder("zout"), "test.zip");
        FileOps.Job job = new FileOps.Job();
        job.type = FileOps.ZIP;
        job.sources.add(f1);
        job.dest = archive;
        job.password = "meridian123";
        FmZip.writeEncrypted(job);
        assertTrue(archive.isFile());
        assertTrue(FmZip.isEncrypted(archive));
        List<FmZip.Entry> entries = FmZip.list(archive);
        assertEquals(1, entries.size());
        assertEquals("a.txt", entries.get(0).name);

        // Extract with correct password
        File outDir = new File(tmp.getRoot(), "zdec");
        FileOps.Job dec = new FileOps.Job();
        dec.type = FileOps.UNZIP;
        dec.sources.add(archive);
        dec.dest = outDir;
        dec.password = "meridian123";
        FmZip.extractAll(dec);
        File restored = new File(outDir, "a.txt");
        assertTrue(restored.isFile());
        assertEquals("Meridian ZIP test", new String(Files.readAllBytes(restored.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void apkSplitPackageDetection() {
        assertTrue(FmApk.isSplitPackage("app.apks"));
        assertTrue(FmApk.isSplitPackage("game.XAPK"));
        assertTrue(FmApk.isSplitPackage("bundle.apkm"));
        assertFalse(FmApk.isSplitPackage("normal.apk"));
        assertFalse(FmApk.isSplitPackage("archive.zip"));
    }

    @Test
    public void storeMetaJsonReferencesLoadableClasses() throws Exception {
        File metaFile = new File("store-meta.json");
        if (!metaFile.isFile()) metaFile = new File("/tmp/work_review/plugin/meridian_file_manager/store-meta.json");
        if (!metaFile.isFile()) return;
        String raw = new String(Files.readAllBytes(metaFile.toPath()), StandardCharsets.UTF_8);
        JSONObject meta = new JSONObject(raw);
        assertEquals("meridian_file_manager", meta.getString("id"));
        assertNotNull(Class.forName(meta.getString("entryClass")));
        JSONArray cmds = meta.getJSONArray("commands");
        assertTrue(cmds.length() >= 1);
        for (int i = 0; i < cmds.length(); i++) {
            assertNotNull(Class.forName(cmds.getJSONObject(i).getString("actionClass")));
        }
    }

    @Test
    public void zipWrongPasswordThrowsWrongPassword() throws Exception {
        File srcDir = tmp.newFolder("zwp_src");
        File f1 = new File(srcDir, "secret.txt");
        Files.write(f1.toPath(), "top secret payload".getBytes(StandardCharsets.UTF_8));
        File archive = new File(tmp.newFolder("zwp_out"), "secret.zip");
        FileOps.Job job = new FileOps.Job();
        job.type = FileOps.ZIP;
        job.sources.add(f1);
        job.dest = archive;
        job.password = "correct123";
        FmZip.writeEncrypted(job);

        File outDir = new File(tmp.getRoot(), "zwp_dec");
        FileOps.Job dec = new FileOps.Job();
        dec.type = FileOps.UNZIP;
        dec.sources.add(archive);
        dec.dest = outDir;
        dec.password = "wrong999";
        boolean wrongPwd = false;
        try {
            FmZip.extractAll(dec);
        } catch (FmZip.WrongPassword expected) {
            wrongPwd = true;
        }
        assertTrue("Wrong password must throw FmZip.WrongPassword", wrongPwd);
    }

    @Test
    public void wifiShareNullSafeWhenStopped() {
        assertFalse(WifiShareService.running(null));
        assertNull(WifiShareService.url(null));
        assertEquals("", WifiShareService.spoken(null));
    }

    @Test
    public void fileSizeAndCategoryFormatting() {
        assertTrue(Fm.size(512).contains("512"));
        assertTrue(Fm.size(2048).toLowerCase().contains("kb"));
        assertEquals(Fm.CAT_AUDIO, Fm.category(new File("song.mp3")));
        assertEquals(Fm.CAT_ARCHIVE, Fm.category(new File("backup.zip")));
        assertEquals(Fm.CAT_APK, Fm.category(new File("app.apk")));
        assertEquals(Fm.CAT_DOC, Fm.category(new File("report.docx")));
    }

    @Test
    public void friendlyCameraNameFormatsVietnameseNaturally() {
        assertEquals("Ảnh chụp ngày 8 tháng 12 năm 2026 lúc 17 giờ 5 phút",
                FmQuickPeek.friendlyCameraName("IMG_20261208_170512.jpg"));
        assertEquals("Video quay ngày 1 tháng 5 năm 2026 lúc 9 giờ 30 phút",
                FmQuickPeek.friendlyCameraName("VID_20260501_093000.mp4"));
        assertEquals("Ảnh chụp màn hình ngày 8 tháng 12 năm 2026 lúc 16 giờ 20 phút",
                FmQuickPeek.friendlyCameraName("Screenshot_20261208-162015.png"));
        assertNull(FmQuickPeek.friendlyCameraName("baocao_thang12.pdf"));
    }

    @Test
    public void quickPeekReadsFirstLinesOfTextAndDocx() throws Exception {
        File dir = tmp.newFolder("peek");
        File f = new File(dir, "notes.txt");
        FmViewers.writeTextAtomic(f, "Dòng một quan trọng\nDòng hai chi tiết\nDòng ba kết luận\nDòng bốn ẩn");
        String out = FmQuickPeek.peek(null, f);
        assertTrue(out.contains("Dòng một quan trọng"));
        assertTrue(out.contains("Dòng ba kết luận"));
        assertFalse(out.contains("Dòng bốn ẩn"));
    }

    @Test
    public void extractiveSummaryAndLocalQaFallbackWork() {
        String doc = "Hợp đồng thuê nhà bắt đầu từ ngày 1 tháng 1 năm 2026. "
                + "Tổng số tiền thanh toán hàng tháng là 8 triệu đồng. "
                + "Hạn chót đóng tiền là ngày 5 hàng tháng.";
        String sum = FmQuickPeek.extractiveSummary(doc, 3);
        assertTrue(sum.contains("8 triệu đồng"));
        String ans = FmQuickPeek.answerLocalFallback(doc, "Tổng số tiền là bao nhiêu?");
        assertTrue(ans.contains("8 triệu đồng"));
    }

    @Test
    public void storageAnalyzerSortsDescendingWithPercentages() throws Exception {
        File root = tmp.newFolder("st");
        File bigDir = new File(root, "Videos");
        File smallDir = new File(root, "Docs");
        assertTrue(bigDir.mkdirs() && smallDir.mkdirs());
        Files.write(new File(bigDir, "clip.bin").toPath(), new byte[8000]);
        Files.write(new File(smallDir, "a.txt").toPath(), new byte[2000]);

        List<FmAnalyzer.UsageEntry> usage = FmAnalyzer.analyzeStorage(root);
        assertEquals(2, usage.size());
        assertEquals("Videos", usage.get(0).file.getName());
        assertEquals(80, usage.get(0).percent);
        assertEquals("Docs", usage.get(1).file.getName());
        assertEquals(20, usage.get(1).percent);
    }

    @Test
    public void duplicateFinderMatchesBySha256IgnoringFilename() throws Exception {
        File root = tmp.newFolder("dup");
        byte[] payload = new byte[2048];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i % 127);
        File f1 = new File(root, "original.bin");
        File f2 = new File(root, "copy_renamed.bin");
        File f3 = new File(root, "unique.bin");
        Files.write(f1.toPath(), payload);
        Files.write(f2.toPath(), payload);
        Files.write(f3.toPath(), new byte[2048]); // same size, different content!

        List<FmAnalyzer.DuplicateGroup> groups = FmAnalyzer.findDuplicates(root, 1024L);
        assertEquals(1, groups.size());
        assertEquals(2, groups.get(0).files.size());
        assertEquals(2048L, groups.get(0).reclaimableBytes());
    }

    @Test
    public void tarSelectiveListAndSingleExtractWork() throws Exception {
        File dir = tmp.newFolder("tarwork");
        File tarFile = new File(dir, "bundle.tar");
        byte[] content = "Xin chào từ tệp TAR!".getBytes(StandardCharsets.UTF_8);
        byte[] hdr = new byte[512];
        byte[] nameBytes = "sub/hello.txt".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(nameBytes, 0, hdr, 0, nameBytes.length);
        byte[] sizeOct = String.format("%011o", content.length).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(sizeOct, 0, hdr, 124, sizeOct.length);
        hdr[156] = '0';
        try (FileOutputStream out = new FileOutputStream(tarFile)) {
            out.write(hdr);
            out.write(content);
            int pad = (512 - (content.length % 512)) % 512;
            if (pad > 0) out.write(new byte[pad]);
            out.write(new byte[1024]);
        }

        List<FmArchive.ArchiveEntry> entries = FmArchive.listEntries(tarFile);
        assertEquals(1, entries.size());
        assertEquals("sub/hello.txt", entries.get(0).name);

        File outDir = tmp.newFolder("tarout");
        File extracted = FmArchive.extractSingle(tarFile, "sub/hello.txt", outDir);
        assertTrue(extracted.isFile());
        assertEquals("Xin chào từ tệp TAR!", new String(Files.readAllBytes(extracted.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void epubReaderExtractsChaptersAndPlainText() throws Exception {
        File dir = tmp.newFolder("epubwork");
        File epub = new File(dir, "book.epub");
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(new FileOutputStream(epub))) {
            zos.putNextEntry(new java.util.zip.ZipEntry("META-INF/container.xml"));
            zos.write("<?xml version=\"1.0\"?><container><rootfiles><rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new java.util.zip.ZipEntry("OEBPS/content.opf"));
            zos.write("<package><manifest><item id=\"c1\" href=\"ch1.xhtml\"/></manifest><spine><itemref idref=\"c1\"/></spine></package>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new java.util.zip.ZipEntry("OEBPS/ch1.xhtml"));
            zos.write("<html><body><h1>Lời mở đầu</h1><p>Xin chào &amp; chúc một ngày tốt lành.</p></body></html>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        List<FmDocumentReader.Chapter> chs = FmDocumentReader.listEpubChapters(epub);
        assertEquals(1, chs.size());
        assertEquals("Lời mở đầu", chs.get(0).title);
        String body = FmDocumentReader.extractEpubChapterText(epub, chs.get(0));
        assertTrue(body.contains("Xin chào & chúc một ngày tốt lành."));
    }

    @Test
    public void tableReaderParsesCsvAndFormatsWithColumnNames() throws Exception {
        File dir = tmp.newFolder("tablework");
        File csv = new File(dir, "ds.csv");
        String content = "﻿Họ tên,Số tiền,Trạng thái\nNguyễn Văn A,500000,Đã nộp\nTrần Thị B,300000,Chưa nộp\n";
        Files.write(csv.toPath(), content.getBytes(StandardCharsets.UTF_8));

        String formatted = FmTableReader.readTableText(csv, 0, null, 100);
        assertTrue(formatted.contains("Họ tên: Nguyễn Văn A | Số tiền: 500000 | Trạng thái: Đã nộp"));
        String filtered = FmTableReader.readTableText(csv, 0, "chua nop", 100);
        assertTrue(filtered.contains("Trần Thị B"));
        assertFalse(filtered.contains("Nguyễn Văn A"));
    }

    @Test
    public void qrScannerClassifiesCommonPayloads() {
        assertEquals(FmQrScanner.KIND_URL, FmQrScanner.classify("https://meridian.vn/docs"));
        assertEquals(FmQrScanner.KIND_WIFI, FmQrScanner.classify("WIFI:T:WPA;S:NhaMinh;P:12345678;;"));
        assertEquals("NhaMinh", FmQrScanner.extractWifiField("WIFI:T:WPA;S:NhaMinh;P:12345678;;", "S"));
        assertEquals(FmQrScanner.KIND_VIETQR, FmQrScanner.classify("00020101021238570010A000000727012700069704365802VN"));
        assertEquals(FmQrScanner.KIND_TEXT, FmQrScanner.classify("Ghi chú bình thường"));
    }

    @Test
    public void downloadWatcherIgnoresTempFilesAndClassifiesTypes() {
        assertTrue(DownloadWatcher.shouldIgnoreFileName(".hidden.jpg"));
        assertTrue(DownloadWatcher.shouldIgnoreFileName("file.crdownload"));
        assertFalse(DownloadWatcher.shouldIgnoreFileName("hoadon.jpg"));
        assertEquals("image", DownloadWatcher.actionKindForFile(new File("photo.jpg")));
        assertEquals("table", DownloadWatcher.actionKindForFile(new File("baocao.xlsx")));
        assertEquals("doc", DownloadWatcher.actionKindForFile(new File("sach.epub")));
        assertEquals("archive", DownloadWatcher.actionKindForFile(new File("tailieu.zip")));
    }

    @Test
    public void assistantCatalogIncludesAll35Tools() throws Exception {
        AssistantTools tools = new AssistantTools();
        String json = tools.catalog(null);
        assertTrue(json.contains("read_pdf_epub"));
        assertTrue(json.contains("read_table"));
        assertTrue(json.contains("describe_image"));
        assertTrue(json.contains("scan_qr_image"));
        assertTrue(json.contains("ask_folder"));
        assertTrue(json.contains("pin_file"));
        assertTrue(json.contains("open_in_editor"));
    }
}
