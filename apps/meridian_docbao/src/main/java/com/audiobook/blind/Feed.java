package com.audiobook.blind;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.io.IOException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Đọc RSS / Atom thành danh sách bài. */
final class Feed {
    private Feed() {}

    static final class Story {
        final String title, url, summary, source;
        final long time;
        final boolean english;
        Story(String title, String url, String summary, long time, String source, boolean english) {
            this.title = title; this.url = url; this.summary = summary; this.time = time; this.source = source; this.english = english;
        }
    }

    static List<Story> load(Catalog.Source src, Catalog.Topic topic) throws IOException {
        return load(src, topic.url);
    }

    static List<Story> load(Catalog.Source src, String url) throws IOException {
        Net.Page page = Net.get(url);
        if (url.contains("baomoi.com/")) return baomoi(page.body, src.name, page.url);
        return parse(page.body, src.name, src.english(), page.url);
    }

    /**
     * Báo Mới không có RSS: danh sách bài nằm trong dữ liệu trang (__NEXT_DATA__, dạng JSON).
     * Mỗi bài có tiêu đề, đường dẫn "-c<số>.epi", giờ đăng (giây) và tờ báo gốc.
     */
    static List<Story> baomoi(String html, String source, String base) throws IOException {
        int a = html.indexOf("id=\"__NEXT_DATA__\"");
        if (a < 0) throw new IOException("Nguồn chưa trả danh sách tin.");
        a = html.indexOf('>', a) + 1;
        int b = html.indexOf("</script>", a);
        if (a <= 0 || b < 0) throw new IOException("Nguồn chưa trả danh sách tin.");
        List<Story> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            collect(new org.json.JSONObject(html.substring(a, b)), out, seen, source, base == null ? "https://baomoi.com/" : base, 0);
        } catch (org.json.JSONException e) { throw new IOException("Nguồn trả dữ liệu lạ."); }
        if (out.isEmpty()) throw new IOException("Nguồn chưa có tin.");
        java.util.Collections.sort(out, (x, y) -> Long.compare(y.time, x.time));
        return out;
    }

    private static void collect(Object o, List<Story> out, Set<String> seen, String source, String base, int depth) {
        if (depth > 14) return;
        if (o instanceof org.json.JSONObject) {
            org.json.JSONObject j = (org.json.JSONObject) o;
            String url = j.optString("url", ""), title = j.optString("title", "");
            if (!title.isEmpty() && url.matches("/[^#]*-c\\d+\\.epi(#.*)?") && j.has("date")) {
                int hash = url.indexOf('#');
                if (hash > 0) url = url.substring(0, hash);
                url = java.net.URI.create(base).resolve(url).toString();
                if (seen.add(url)) {
                    String summary = clean(j.optString("description", ""));
                    org.json.JSONObject pub = j.optJSONObject("publisher");
                    String paper = pub == null ? "" : clean(pub.optString("name", ""));
                    if (!paper.isEmpty()) summary = "Theo " + paper + ". " + summary;
                    if (summary.length() > 600) summary = cut(summary, 600);
                    out.add(new Story(clean(title), url, summary.trim(), j.optLong("date", 0) * 1000L, source, false));
                }
                return;
            }
            java.util.Iterator<String> keys = j.keys();
            while (keys.hasNext()) collect(j.opt(keys.next()), out, seen, source, base, depth + 1);
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray arr = (org.json.JSONArray) o;
            for (int i = 0; i < arr.length(); i++) collect(arr.opt(i), out, seen, source, base, depth + 1);
        }
    }

    static List<Story> parse(String xml, String source, boolean english) throws IOException { return parse(xml, source, english, null); }

    /** base: địa chỉ của nguồn tin, để ghép các đường dẫn bài viết dạng tương đối ("/ten-bai.html"). */
    static List<Story> parse(String xml, String source, boolean english, String base) throws IOException {
        if (!xml.contains("<item") && !xml.contains("<entry")) throw new IOException("Nguồn chưa trả danh sách tin.");
        Document d = Jsoup.parse(xml, "", Parser.xmlParser());
        List<Story> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element e : d.select("item, entry")) {
            String title = text(first(e, "title"));
            String url = link(e);
            if (base != null && !url.isEmpty() && !url.startsWith("http")) {
                try { url = java.net.URI.create(base).resolve(url.trim().replace(" ", "%20")).toString(); } catch (IllegalArgumentException ignored) { }
            }
            if (title.isEmpty() || url.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue;
            String summary = text(first(e, "description, summary, content|encoded, content"));
            if (summary.equalsIgnoreCase(title)) summary = "";
            if (summary.length() > 600) summary = cut(summary, 600);
            out.add(new Story(title, url, summary, time(e), source, english));
        }
        if (out.isEmpty()) throw new IOException("Nguồn chưa có tin.");
        return out;
    }

    private static Element first(Element e, String css) {
        for (String name : css.split(",\\s*")) {
            for (Element c : e.children()) if (c.tagName().equalsIgnoreCase(name.replace('|', ':'))) return c;
        }
        return null;
    }

    private static String link(Element e) {
        for (Element c : e.children()) {
            if (!c.tagName().equals("link")) continue;
            String href = c.attr("href");
            if (!href.isEmpty() && (c.attr("rel").isEmpty() || c.attr("rel").equals("alternate"))) return href.trim();
            String t = c.text().trim();
            if (!t.isEmpty()) return t;
        }
        Element g = first(e, "guid");
        String t = g == null ? "" : g.text().trim();
        return t.startsWith("http") ? t : "";
    }

    /** Chữ thuần của một thẻ RSS (bỏ HTML lồng trong CDATA). */
    static String text(Element e) {
        if (e == null) return "";
        String raw = e.text();
        if (raw.contains("<")) raw = Jsoup.parse(raw).text();
        // một số báo mã hóa ký tự hai lần (&amp;apos;)
        for (int i = 0; i < 2 && raw.matches("(?s).*&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);.*"); i++) raw = Parser.unescapeEntities(raw, false);
        return clean(raw);
    }

    static String clean(String s) {
        return s.replace(' ', ' ').replaceAll("\\s+", " ").trim();
    }

    static String cut(String s, int max) {
        if (s.length() <= max) return s;
        int dot = s.lastIndexOf(". ", max);
        return dot > max / 2 ? s.substring(0, dot + 1) : s.substring(0, max).trim() + "…";
    }

    private static final String[] DATES = {"EEE, dd MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm Z", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd HH:mm:ss", "MM/dd/yyyy h:mm:ss a", "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm"};

    private static long time(Element e) {
        Element d = first(e, "pubDate, published, updated, dc|date");
        if (d == null) return 0;
        String s = d.text().replace('\u202f', ' ').replace('\u00a0', ' ').trim();
        java.util.regex.Matcher gmt = java.util.regex.Pattern.compile(" (?:GMT|UTC)([+-])(\\d{1,2})(?::?(\\d{2}))?$").matcher(s);
        if (gmt.find()) s = s.substring(0, gmt.start()) + " " + gmt.group(1) + (gmt.group(2).length() == 1 ? "0" : "") + gmt.group(2)
                + (gmt.group(3) == null ? "00" : gmt.group(3));
        // "11 Dec 26" (năm hai chữ số) → "11 Dec 2026"; "+07:00" hay "+07" ở cuối → "+0700"
        s = s.replaceFirst("^(\\w{3}, \\d{1,2} \\w{3}) (\\d{2}) ", "$1 20$2 ");
        s = s.replaceFirst(" ([+-]\\d{2}):?(\\d{2})$", " $1$2").replaceFirst(" ([+-]\\d{2})$", " $100");
        for (String f : DATES) {
            try {
                SimpleDateFormat fmt = new SimpleDateFormat(f, Locale.ENGLISH);
                if (f.endsWith("'Z'")) fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                else if (!f.endsWith("Z") && !f.endsWith("X") && !f.endsWith("z")) fmt.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
                Date date = fmt.parse(s, new ParsePosition(0));
                if (date != null && date.getTime() > 946684800000L) return date.getTime();   // sau năm 2000
            } catch (IllegalArgumentException ignored) { }
        }
        return 0;
    }
}
