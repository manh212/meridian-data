package com.khiemthi.dienthoai;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Backup file formats: call log as CSV, contacts as vCard (.vcf, opens in any contacts app). */
final class Backup {
    private Backup() {}

    static final class CallRow {
        String number = "", name = ""; int type; long date, duration;
    }

    static final class Card {
        String name = ""; final List<String> numbers = new ArrayList<>();
    }

    static final String CALLS_HEADER = "so_dien_thoai,ten,loai,thoi_gian_ms,thoi_luong_giay";

    static String callsCsv(List<CallRow> rows) {
        StringBuilder out = new StringBuilder(CALLS_HEADER).append("\r\n");
        for (CallRow r : rows) {
            out.append(csv(r.number)).append(',').append(csv(r.name)).append(',').append(r.type).append(',')
                    .append(r.date).append(',').append(r.duration).append("\r\n");
        }
        return out.toString();
    }

    private static String csv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) return "\"" + v.replace("\"", "\"\"") + "\"";
        return v;
    }

    static List<CallRow> parseCallsCsv(String text) {
        List<CallRow> out = new ArrayList<>();
        List<List<String>> rows = csvRows(text.startsWith("\uFEFF") ? text.substring(1) : text);
        for (List<String> f : rows) {
            if (f.size() < 5 || f.get(0).equals("so_dien_thoai")) continue;
            try {
                CallRow r = new CallRow();
                r.number = f.get(0); r.name = f.get(1);
                r.type = Integer.parseInt(f.get(2).trim());
                r.date = Long.parseLong(f.get(3).trim());
                r.duration = Long.parseLong(f.get(4).trim());
                out.add(r);
            } catch (NumberFormatException ignored) {
                // a damaged line is skipped, the rest still restores
            }
        }
        return out;
    }

    private static List<List<String>> csvRows(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') { field.append('"'); i++; }
                else if (c == '"') quoted = false;
                else field.append(c);
            } else if (c == '"') quoted = true;
            else if (c == ',') { row.add(field.toString()); field.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(field.toString()); field.setLength(0);
                rows.add(row); row = new ArrayList<>();
            } else field.append(c);
        }
        if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); rows.add(row); }
        return rows;
    }

    // ---------- vCard ----------

    static String contactsVcf(List<Card> cards) {
        StringBuilder out = new StringBuilder();
        for (Card c : cards) {
            out.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
            out.append("FN:").append(escape(c.name)).append("\r\n");
            out.append("N:").append(escape(c.name)).append(";;;;\r\n");
            for (String n : c.numbers) out.append("TEL;TYPE=CELL:").append(n).append("\r\n");
            out.append("END:VCARD\r\n");
        }
        return out.toString();
    }

    private static String escape(String v) {
        return (v == null ? "" : v).replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n");
    }

    private static String unescape(String v) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                out.append(n == 'n' || n == 'N' ? '\n' : n);
            } else out.append(c);
        }
        return out.toString();
    }

    /** Reads vCard 2.1 / 3.0 / 4.0, including folded lines and quoted-printable names from older phones. */
    static List<Card> parseVcf(String text) {
        List<Card> out = new ArrayList<>();
        // unfold: a line starting with space or tab continues the previous one; "=" at the end continues quoted-printable
        String[] raw = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        List<String> lines = new ArrayList<>();
        for (String l : raw) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && !lines.isEmpty()) lines.set(lines.size() - 1, lines.get(lines.size() - 1) + l.substring(1));
            else if (!lines.isEmpty() && lines.get(lines.size() - 1).toUpperCase().contains("QUOTED-PRINTABLE") && lines.get(lines.size() - 1).endsWith("="))
                lines.set(lines.size() - 1, lines.get(lines.size() - 1).substring(0, lines.get(lines.size() - 1).length() - 1) + l);
            else lines.add(l);
        }
        Card card = null;
        String structured = "";
        for (String l : lines) {
            int colon = l.indexOf(':');
            if (colon < 0) continue;
            String head = l.substring(0, colon), value = l.substring(colon + 1);
            String upper = head.toUpperCase();
            String prop = upper.contains(";") ? upper.substring(0, upper.indexOf(';')) : upper;
            if (prop.contains(".")) prop = prop.substring(prop.indexOf('.') + 1);   // item1.TEL
            if (upper.contains("QUOTED-PRINTABLE")) value = quotedPrintable(value);
            if (prop.equals("BEGIN") && value.trim().equalsIgnoreCase("VCARD")) { card = new Card(); structured = ""; }
            else if (card == null) continue;
            else if (prop.equals("FN")) card.name = unescape(value).trim();
            else if (prop.equals("N")) structured = value;
            else if (prop.equals("TEL")) {
                String n = PhoneNumbers.clean(value.startsWith("tel:") ? value.substring(4) : value);
                boolean known = false;
                for (String k : card.numbers) if (PhoneNumbers.key(k).equals(PhoneNumbers.key(n))) known = true;
                if (!n.isEmpty() && !known) card.numbers.add(n);
            } else if (prop.equals("END")) {
                if (card.name.isEmpty() && !structured.isEmpty()) {
                    String[] p = structured.split(";", -1);
                    StringBuilder name = new StringBuilder();
                    // N:Family;Given;Middle;Prefix;Suffix — Vietnamese order is family, middle, given
                    for (int i : new int[]{0, 2, 1}) if (i < p.length && !p[i].trim().isEmpty()) name.append(name.length() > 0 ? " " : "").append(unescape(p[i]).trim());
                    card.name = name.toString();
                }
                if (!card.name.isEmpty() || !card.numbers.isEmpty()) out.add(card);
                card = null;
            }
        }
        return out;
    }

    private static String quotedPrintable(String v) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '=' && i + 2 < v.length() + 0 && i + 2 <= v.length() - 1) {
                try { bytes.write(Integer.parseInt(v.substring(i + 1, i + 3), 16)); i += 2; continue; } catch (NumberFormatException ignored) {}
            }
            byte[] b = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
            bytes.write(b, 0, b.length);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
}
