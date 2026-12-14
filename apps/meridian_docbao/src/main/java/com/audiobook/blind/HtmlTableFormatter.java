package com.audiobook.blind;

import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.List;

/**
 * Chuyển đổi thẻ {@code <table>} HTML thành các câu đọc tuần tự ghép tên cột với giá trị từng ô,
 * giúp người dùng trình đọc màn hình nghe dễ hiểu bảng giá vàng, tỷ giá, chứng khoán, lịch cúp điện.
 */
final class HtmlTableFormatter {
    private HtmlTableFormatter() {}

    static List<String> formatTable(Element table) {
        List<String> out = new ArrayList<>();
        if (table == null) return out;
        Element caption = table.selectFirst("> caption");
        if (caption != null) {
            String cap = Feed.clean(caption.text());
            if (!cap.isEmpty()) out.add("Bảng: " + cap);
        }

        List<Element> rows = directRows(table);
        if (rows.isEmpty()) return out;

        List<String> headers = new ArrayList<>();
        int dataStart = 0;

        Elements theadRows = table.select("> thead > tr");
        if (!theadRows.isEmpty()) {
            headers = cellTexts(theadRows.last());
        } else {
            Element first = rows.get(0);
            Elements ths = first.select("> th");
            Elements tds = first.select("> td");
            if (!ths.isEmpty() && tds.isEmpty()) {
                headers = cellTexts(first);
                dataStart = 1;
            } else if (rows.size() >= 2 && looksLikeHeaderRow(first)) {
                headers = cellTexts(first);
                dataStart = 1;
            }
        }

        boolean inTheadOnly = !theadRows.isEmpty();
        int count = 0;
        for (int r = dataStart; r < rows.size() && count < 120; r++) {
            Element tr = rows.get(r);
            if (inTheadOnly && tr.parent() != null && "thead".equalsIgnoreCase(tr.parent().tagName())) {
                continue;
            }
            List<String> cells = cellTexts(tr);
            if (isAllEmpty(cells)) continue;
            String line = formatRow(headers, cells);
            if (!line.isEmpty()) {
                out.add(line);
                count++;
            }
        }
        return out;
    }

    private static List<Element> directRows(Element table) {
        List<Element> rows = new ArrayList<>();
        for (Element child : table.children()) {
            String tag = child.tagName().toLowerCase();
            if ("tr".equals(tag)) {
                rows.add(child);
            } else if ("thead".equals(tag) || "tbody".equals(tag) || "tfoot".equals(tag)) {
                for (Element tr : child.children()) {
                    if ("tr".equalsIgnoreCase(tr.tagName())) rows.add(tr);
                }
            }
        }
        return rows;
    }

    private static List<String> cellTexts(Element tr) {
        List<String> cells = new ArrayList<>();
        for (Element cell : tr.children()) {
            String tag = cell.tagName().toLowerCase();
            if (!"th".equals(tag) && !"td".equals(tag)) continue;
            Element clone = cell.clone();
            clone.select("table").remove();
            cells.add(Feed.clean(clone.text()));
        }
        return cells;
    }

    private static boolean looksLikeHeaderRow(Element tr) {
        List<String> cells = cellTexts(tr);
        if (cells.size() < 2) return false;
        int nonNumeric = 0;
        for (String c : cells) {
            if (!c.isEmpty() && !c.matches("^[\\d.,+\\-%/\\s]+$")) nonNumeric++;
        }
        return nonNumeric == cells.size();
    }

    private static boolean isAllEmpty(List<String> cells) {
        for (String c : cells) if (!c.isEmpty()) return false;
        return true;
    }

    private static String formatRow(List<String> headers, List<String> cells) {
        StringBuilder sb = new StringBuilder();
        if (headers.size() >= 2 && cells.size() >= 2) {
            int start = 0;
            if (headers.get(0).isEmpty() && !cells.get(0).isEmpty()) {
                sb.append(cells.get(0)).append(" — ");
                start = 1;
            }
            boolean firstPart = true;
            for (int i = start; i < cells.size(); i++) {
                String val = cells.get(i);
                if (val.isEmpty()) continue;
                String h = i < headers.size() ? headers.get(i) : "";
                if (!firstPart) sb.append(", ");
                if (!h.isEmpty()) {
                    sb.append(h).append(": ").append(val);
                } else {
                    sb.append(val);
                }
                firstPart = false;
            }
        } else {
            boolean firstPart = true;
            for (String val : cells) {
                if (val.isEmpty()) continue;
                if (!firstPart) sb.append(", ");
                sb.append(val);
                firstPart = false;
            }
        }
        String res = sb.toString().trim();
        if (!res.isEmpty() && !res.endsWith(".") && !res.endsWith("!") && !res.endsWith("?")) {
            res += ".";
        }
        return res;
    }
}
