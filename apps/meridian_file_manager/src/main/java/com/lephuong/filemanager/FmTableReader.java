package com.lephuong.filemanager;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Trình đọc bảng tính CSV / TSV / Excel (XLSX) tối ưu cho trình đọc màn hình Meridian:
 * - Đọc từng trang tính (sheet) của tệp XLSX không cần thư viện ngoài
 * - Đọc từng hàng kèm tên cột rõ ràng để người khiếm thị nghe hiểu ngay
 * - Tìm kiếm dữ liệu theo từ khóa trong bảng
 * - Xuất sang văn bản thuần (.txt) hoặc đẩy thẳng vào Trình soạn thảo Meridian
 */
public final class FmTableReader {

    public static final class SheetInfo {
        public final int index;
        public final String name;
        public final String entryPath;

        public SheetInfo(int index, String name, String entryPath) {
            this.index = index;
            this.name = name;
            this.entryPath = entryPath;
        }
    }

    public static boolean isCsv(File f) {
        if (f == null) return false;
        String e = Fm.ext(f.getName());
        return "csv".equals(e) || "tsv".equals(e);
    }

    public static boolean isXlsx(File f) {
        return f != null && "xlsx".equals(Fm.ext(f.getName()));
    }

    public static boolean isTableFile(File f) {
        return isCsv(f) || isXlsx(f);
    }

    // =========================================================================
    //  CSV / TSV PARSER (RFC-4180, hỗ trợ UTF-8 BOM, tự nhận diện dấu phẩy / chấm phẩy / tab)
    // =========================================================================

    public static List<List<String>> parseCsv(File f, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        if (f == null || !f.isFile()) return rows;
        int limit = maxRows > 0 ? maxRows : 2000;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder raw = new StringBuilder();
            char[] buf = new char[4096];
            int n, total = 0;
            int maxChars = 1024 * 1024;
            while ((n = br.read(buf)) > 0 && total < maxChars) {
                raw.append(buf, 0, Math.min(n, maxChars - total));
                total += n;
            }
            String content = raw.toString();
            if (content.startsWith("\uFEFF")) content = content.substring(1);
            char delim = detectDelimiter(content, "tsv".equals(Fm.ext(f.getName())));
            return parseCsvString(content, delim, limit);
        } catch (Throwable ignored) {
            return rows;
        }
    }

    static char detectDelimiter(String content, boolean forceTab) {
        if (forceTab) return '\t';
        int nl = content.indexOf('\n');
        String firstLine = nl >= 0 ? content.substring(0, nl) : content;
        int commas = 0, semis = 0, tabs = 0;
        boolean inQuote = false;
        for (int i = 0; i < firstLine.length(); i++) {
            char c = firstLine.charAt(i);
            if (c == '"') inQuote = !inQuote;
            else if (!inQuote) {
                if (c == ',') commas++;
                else if (c == ';') semis++;
                else if (c == '\t') tabs++;
            }
        }
        if (tabs > commas && tabs > semis) return '\t';
        if (semis > commas) return ';';
        return ',';
    }

    public static List<List<String>> parseCsvString(String content, char delim, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        if (content == null || content.isEmpty()) return rows;
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuote = false;
        int len = content.length();
        for (int i = 0; i < len; i++) {
            char c = content.charAt(i);
            if (inQuote) {
                if (c == '"') {
                    if (i + 1 < len && content.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuote = false;
                    }
                } else {
                    cell.append(c);
                }
            } else {
                if (c == '"' && cell.length() == 0) {
                    inQuote = true;
                } else if (c == delim) {
                    row.add(cell.toString().trim());
                    cell.setLength(0);
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r' && i + 1 < len && content.charAt(i + 1) == '\n') i++;
                    row.add(cell.toString().trim());
                    cell.setLength(0);
                    if (!isRowEmpty(row)) {
                        rows.add(row);
                        if (maxRows > 0 && rows.size() >= maxRows) return rows;
                    }
                    row = new ArrayList<>();
                } else {
                    cell.append(c);
                }
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString().trim());
            if (!isRowEmpty(row)) rows.add(row);
        }
        return rows;
    }

    private static boolean isRowEmpty(List<String> row) {
        for (String s : row) {
            if (s != null && !s.trim().isEmpty()) return false;
        }
        return true;
    }

    // =========================================================================
    //  XLSX PARSER (ZipFile + XmlPullParser: workbook, sharedStrings, sheet XML)
    // =========================================================================

    public static List<SheetInfo> listXlsxSheets(File f) {
        List<SheetInfo> out = new ArrayList<>();
        if (f == null || !f.isFile()) return out;
        try (ZipFile zip = new ZipFile(f)) {
            Map<String, String> rels = parseWorkbookRels(zip);
            ZipEntry wb = zip.getEntry("xl/workbook.xml");
            if (wb != null) {
                try (InputStream in = zip.getInputStream(wb)) {
                    XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
                    xp.setInput(in, "UTF-8");
                    int ev = xp.getEventType();
                    int idx = 0;
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG && "sheet".equals(localName(xp.getName()))) {
                            String name = xp.getAttributeValue(null, "name");
                            String rId = null;
                            for (int a = 0; a < xp.getAttributeCount(); a++) {
                                String an = localName(xp.getAttributeName(a));
                                if ("id".equals(an)) {
                                    rId = xp.getAttributeValue(a);
                                    break;
                                }
                            }
                            String target = rId != null ? rels.get(rId) : null;
                            String path;
                            if (target != null && !target.isEmpty()) {
                                String clean = target.startsWith("/") ? target.substring(1) : ("xl/" + target);
                                path = clean.replace("xl/xl/", "xl/");
                            } else {
                                path = "xl/worksheets/sheet" + (idx + 1) + ".xml";
                            }
                            if (zip.getEntry(path) != null) {
                                out.add(new SheetInfo(idx, (name == null || name.isEmpty()) ? ("Trang tính " + (idx + 1)) : name, path));
                                idx++;
                            }
                        }
                        ev = xp.next();
                    }
                }
            }
            if (out.isEmpty()) {
                List<String> sheetEntries = new ArrayList<>();
                java.util.Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    String n = ze.getName();
                    if (n.startsWith("xl/worksheets/sheet") && n.endsWith(".xml")) sheetEntries.add(n);
                }
                Collections.sort(sheetEntries);
                for (int i = 0; i < sheetEntries.size(); i++) {
                    out.add(new SheetInfo(i, "Trang tính " + (i + 1), sheetEntries.get(i)));
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static List<List<String>> parseXlsxSheet(File f, SheetInfo sheet, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        if (f == null || !f.isFile() || sheet == null) return rows;
        int limit = maxRows > 0 ? maxRows : 2000;
        try (ZipFile zip = new ZipFile(f)) {
            List<String> shared = parseSharedStrings(zip);
            ZipEntry se = zip.getEntry(sheet.entryPath);
            if (se == null) return rows;
            try (InputStream in = zip.getInputStream(se)) {
                XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
                xp.setInput(in, "UTF-8");
                int ev = xp.getEventType();
                List<String> currentRow = null;
                String cellType = null;
                int cellCol = -1;
                boolean inVal = false;
                boolean inInlineStr = false;
                StringBuilder cellBuf = new StringBuilder();

                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        String tag = localName(xp.getName());
                        if ("row".equals(tag)) {
                            currentRow = new ArrayList<>();
                        } else if ("c".equals(tag) && currentRow != null) {
                            cellType = xp.getAttributeValue(null, "t");
                            String ref = xp.getAttributeValue(null, "r");
                            cellCol = ref != null ? colIndexFromRef(ref) : currentRow.size();
                            cellBuf.setLength(0);
                            inVal = false;
                            inInlineStr = false;
                        } else if ("v".equals(tag) && currentRow != null) {
                            inVal = true;
                        } else if ("t".equals(tag) && currentRow != null && ("inlineStr".equals(cellType) || inInlineStr)) {
                            inInlineStr = true;
                        } else if ("is".equals(tag) && currentRow != null) {
                            inInlineStr = true;
                        }
                    } else if (ev == XmlPullParser.TEXT) {
                        if (inVal || inInlineStr) {
                            cellBuf.append(xp.getText());
                        }
                    } else if (ev == XmlPullParser.END_TAG) {
                        String tag = localName(xp.getName());
                        if ("v".equals(tag)) {
                            inVal = false;
                        } else if ("is".equals(tag)) {
                            inInlineStr = false;
                        } else if ("c".equals(tag) && currentRow != null) {
                            String rawVal = cellBuf.toString();
                            String finalVal = rawVal;
                            if ("s".equals(cellType)) {
                                try {
                                    int si = Integer.parseInt(rawVal.trim());
                                    if (si >= 0 && si < shared.size()) finalVal = shared.get(si);
                                } catch (Exception ignored) {
                                }
                            } else if ("b".equals(cellType)) {
                                finalVal = "1".equals(rawVal.trim()) ? "Đúng" : "Sai";
                            }
                            if (cellCol >= 0) {
                                while (currentRow.size() < cellCol) currentRow.add("");
                                currentRow.add(finalVal.trim());
                            }
                            cellType = null;
                            cellCol = -1;
                        } else if ("row".equals(tag) && currentRow != null) {
                            if (!isRowEmpty(currentRow)) {
                                rows.add(currentRow);
                                if (rows.size() >= limit) return rows;
                            }
                            currentRow = null;
                        }
                    }
                    ev = xp.next();
                }
            }
        } catch (Throwable ignored) {
        }
        return rows;
    }

    private static Map<String, String> parseWorkbookRels(ZipFile zip) {
        Map<String, String> map = new HashMap<>();
        ZipEntry re = zip.getEntry("xl/_rels/workbook.xml.rels");
        if (re == null) return map;
        try (InputStream in = zip.getInputStream(re)) {
            XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
            xp.setInput(in, "UTF-8");
            int ev = xp.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && "Relationship".equals(localName(xp.getName()))) {
                    String id = xp.getAttributeValue(null, "Id");
                    String target = xp.getAttributeValue(null, "Target");
                    if (id != null && target != null) map.put(id, target);
                }
                ev = xp.next();
            }
        } catch (Throwable ignored) {
        }
        return map;
    }

    private static List<String> parseSharedStrings(ZipFile zip) {
        List<String> out = new ArrayList<>();
        ZipEntry ss = zip.getEntry("xl/sharedStrings.xml");
        if (ss == null) return out;
        try (InputStream in = zip.getInputStream(ss)) {
            XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
            xp.setInput(in, "UTF-8");
            int ev = xp.getEventType();
            boolean inSi = false, inT = false;
            StringBuilder buf = new StringBuilder();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = localName(xp.getName());
                    if ("si".equals(tag)) {
                        inSi = true;
                        buf.setLength(0);
                    } else if (inSi && "t".equals(tag)) {
                        inT = true;
                    }
                } else if (ev == XmlPullParser.TEXT) {
                    if (inT) buf.append(xp.getText());
                } else if (ev == XmlPullParser.END_TAG) {
                    String tag = localName(xp.getName());
                    if ("t".equals(tag)) {
                        inT = false;
                    } else if ("si".equals(tag)) {
                        out.add(buf.toString());
                        inSi = false;
                    }
                }
                ev = xp.next();
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static int colIndexFromRef(String ref) {
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                col = col * 26 + (c - 'A' + 1);
            } else if (c >= 'a' && c <= 'z') {
                col = col * 26 + (c - 'a' + 1);
            } else {
                break;
            }
        }
        return Math.max(0, col - 1);
    }

    private static String localName(String tag) {
        if (tag == null) return "";
        int colon = tag.indexOf(':');
        return colon >= 0 ? tag.substring(colon + 1) : tag;
    }

    // =========================================================================
    //  ĐỊNH DẠNG ĐỌC RÕ TÊN CỘT CHO TRÌNH ĐỌC MÀN HÌNH & TRÌNH SOẠN THẢO MERIDIAN
    // =========================================================================

    public static String formatForEditor(String fileName, String sheetName, List<List<String>> rows, String searchQuery) {
        if (rows == null || rows.isEmpty()) {
            return "Bảng tính trống hoặc không đọc được dữ liệu từ " + fileName + ".";
        }
        List<String> headers = rows.get(0);
        int colCount = headers.size();
        for (List<String> r : rows) {
            if (r.size() > colCount) colCount = r.size();
        }
        List<String> colNames = new ArrayList<>();
        for (int c = 0; c < colCount; c++) {
            String h = c < headers.size() ? headers.get(c).trim() : "";
            colNames.add(h.isEmpty() ? ("Cột " + (c + 1)) : h);
        }

        String qFold = (searchQuery == null || searchQuery.trim().isEmpty()) ? "" : Fm.fold(searchQuery.trim());
        StringBuilder sb = new StringBuilder();
        sb.append(fileName);
        if (sheetName != null && !sheetName.isEmpty()) sb.append(" — ").append(sheetName);
        sb.append("\n");
        sb.append("Tổng số cột: ").append(colCount).append(" (").append(join(colNames, ", ")).append(")\n");

        int dataStart = rows.size() > 1 ? 1 : 0;
        int matched = 0;
        StringBuilder body = new StringBuilder();
        for (int r = dataStart; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            StringBuilder line = new StringBuilder();
            for (int c = 0; c < Math.max(colCount, row.size()); c++) {
                String val = c < row.size() ? row.get(c).trim() : "";
                if (val.isEmpty()) continue;
                String cn = c < colNames.size() ? colNames.get(c) : ("Cột " + (c + 1));
                if (line.length() > 0) line.append(" | ");
                line.append(cn).append(": ").append(val);
            }
            if (line.length() == 0) continue;
            if (!qFold.isEmpty() && !Fm.fold(line.toString()).contains(qFold)) continue;
            matched++;
            body.append("Hàng ").append(r + 1).append(": ").append(line).append("\n\n");
        }

        if (!qFold.isEmpty()) {
            sb.append("Kết quả tìm \"").append(searchQuery.trim()).append("\": ").append(matched).append(" hàng khớp.\n\n");
        } else {
            sb.append("Tổng số hàng dữ liệu: ").append(matched).append("\n\n");
        }
        if (matched == 0) {
            sb.append("Không có hàng nào phù hợp.");
        } else {
            sb.append(body);
        }
        return sb.toString().trim();
    }

    public static String readTableText(File f, int sheetIndex, String searchQuery, int maxRows) {
        if (isCsv(f)) {
            List<List<String>> rows = parseCsv(f, maxRows);
            return formatForEditor(f.getName(), null, rows, searchQuery);
        }
        if (isXlsx(f)) {
            List<SheetInfo> sheets = listXlsxSheets(f);
            if (sheets.isEmpty()) return "";
            int idx = Math.max(0, Math.min(sheetIndex, sheets.size() - 1));
            SheetInfo sh = sheets.get(idx);
            List<List<String>> rows = parseXlsxSheet(f, sh, maxRows);
            return formatForEditor(f.getName(), sh.name, rows, searchQuery);
        }
        return "";
    }

    private static String join(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
