package com.audiobook.blind;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Lấy toàn văn một bài báo: khung nội dung riêng của từng báo, không có thì chọn khối nhiều đoạn văn nhất. */
final class Extract {
    private Extract() {}

    static final class Article {
        final String title, url;
        final List<String> paragraphs;
        Article(String title, String url, List<String> paragraphs) { this.title = title; this.url = url; this.paragraphs = paragraphs; }
        String text() {
            StringBuilder b = new StringBuilder();
            for (String p : paragraphs) b.append(p).append("\n\n");
            return b.toString().trim();
        }
    }

    private static final Map<String, String> SITE = new HashMap<>();
    static {
        SITE.put("vnexpress.net", "article.fck_detail, .fck_detail");
        SITE.put("baomoi.com", ".content-body");
        SITE.put("thethao247.vn", "#main-detail, .main-detail, .detail_article");
        SITE.put("e.vnexpress.net", ".fck_detail");
        SITE.put("dantri.com.vn", ".singular-content, .dt-news__content, .e-magazine__body");
        SITE.put("tuoitre.vn", ".detail-content, [data-role=content]");
        SITE.put("thanhnien.vn", ".detail-cmain, .detail__cmain, .detail-content");
        SITE.put("vietnamnet.vn", ".maincontent, #maincontent, .content-detail-body");
        SITE.put("nld.com.vn", ".detail-content, [data-role=content]");
        SITE.put("vtv.vn", "#entry-body, .detail-content, .ta-justify");
        SITE.put("vov.vn", ".article-content, .text-long, .row.article-content");
        SITE.put("nhandan.vn", ".article__body, .detail-content");
        SITE.put("vietnamplus.vn", ".article__body, .content-detail");
        SITE.put("tienphong.vn", ".article__body, .article-content");
        SITE.put("sggp.org.vn", ".article__body, .detail-content");
        SITE.put("plo.vn", ".article__body");
        SITE.put("baotintuc.vn", ".boxdetail, .contents");
        SITE.put("znews.vn", ".the-article-body");
        SITE.put("24h.com.vn", "#article_body, .cate-24h-foot-arti-deta-info");
        SITE.put("kenh14.vn", ".detail-content, .knc-content");
        SITE.put("soha.vn", ".detail-content, .news-content");
        SITE.put("cafef.vn", ".detail-content, #mainContent");
        SITE.put("cafebiz.vn", ".detail-content");
        SITE.put("genk.vn", ".knc-content, #ContentDetail");
        SITE.put("cand.com.vn", ".detail-content-body, .box-content-detail");
        SITE.put("bbc.com", "main article, article");
        SITE.put("bbc.co.uk", "main article, article");
        SITE.put("theguardian.com", "#maincontent, .article-body-commercial-selector, [data-gu-name=body]");
        SITE.put("cbsnews.com", ".content__body");
        SITE.put("abcnews.go.com", "[data-testid=prism-article-body], article");
        SITE.put("dw.com", ".rich-text, article");
        SITE.put("euronews.com", ".c-article-content, .article__content");
        SITE.put("news.sky.com", ".sdc-article-body");
        SITE.put("channelnewsasia.com", ".content-wrapper .text, .text-long");
        SITE.put("straitstimes.com", "[data-testid=article-body], .layout--onecol .body");
        SITE.put("timesofindia.indiatimes.com", "[data-articlebody], ._s30J, .Normal");
        SITE.put("independent.co.uk", "#main, .sc-1tw5ko3-3");
        SITE.put("rnz.co.nz", ".article__body");
        SITE.put("japantimes.co.jp", ".article-body");
        SITE.put("foxnews.com", ".article-body");
        SITE.put("theconversation.com", "[itemprop=articleBody], .content-body");
        SITE.put("arstechnica.com", ".post-content, article");
        SITE.put("sciencedaily.com", "#story_text, #text");
        SITE.put("world.kbs.co.kr", ".body_txt");
        SITE.put("cgtn.com", ".text.en, .text");
        SITE.put("news.cgtn.com", ".text.en, .text");
        // Bản 2.8: báo theo quốc gia và trang thể thao quốc tế.
        SITE.put("laotiantimes.com", ".entry-content, article");
        SITE.put("kohsantepheapdaily.com.kh", ".entry-content, article");
        SITE.put("khmertimeskh.com", ".entry-content, .post-content");
        SITE.put("gnlm.com.mm", ".entry-content, .post-content");
        SITE.put("freemalaysiatoday.com", ".post-content, .article-body, article");
        SITE.put("businesstimes.com.sg", ".article-content, article");
        SITE.put("antaranews.com", ".post-content, .article-body");
        SITE.put("en.antaranews.com", ".post-content, .article-body");
        SITE.put("rappler.com", ".article-main, .story-article, article");
        SITE.put("philstar.com", ".article-content, #article_content, article");
        SITE.put("thescoop.co", ".entry-content, article");
        SITE.put("tatoli.tl", ".entry-content, article");
        SITE.put("nhk.or.jp", ".content--detail-body, .content--summary, article");
        SITE.put("www3.nhk.or.jp", ".content--detail-body, .content--summary, article");
        SITE.put("info.gov.hk", "#pressrelease, .press-release, article");
        SITE.put("scmp.com", ".article__body-content, .scmp-article-body, article");
        SITE.put("taipeitimes.com", ".text, #story, article");
        SITE.put("globalnews.ca", ".article-body, .story-content, article");
        SITE.put("mexiconewsdaily.com", ".entry-content, .post-content");
        SITE.put("npr.org", ".storytext, #storytext, article");
        SITE.put("politico.com", ".story-text, .story-main-content, article");
        SITE.put("agenciabrasil.ebc.com.br", ".article-content, .materia, article");
        SITE.put("g1.globo.com", ".mc-article-body, .content-text, article");
        SITE.put("folha.uol.com.br", ".c-news__body, article");
        SITE.put("radiohc.cu", ".entry-content, article");
        SITE.put("oncubanews.com", ".entry-content, article");
        SITE.put("jpost.com", ".article-inner, .entry-content, article");
        SITE.put("aljazeera.com", ".wysiwyg--all-content, .article__content, article");
        SITE.put("dohanews.co", ".entry-content, article");
        SITE.put("arabnews.com", ".article-content, .articleBody, article");
        SITE.put("thenationalnews.com", ".article-body, .story-body, article");
        SITE.put("almashhad-alyemeni.com", ".entry-content, article");
        SITE.put("mehrnews.com", ".item-text, .body, article");
        SITE.put("nos.nl", ".article-body, .content, article");
        SITE.put("dutchnews.nl", ".entry-content, article");
        SITE.put("nltimes.nl", ".article__body, .article-content, article");
        SITE.put("ansa.it", ".text-container, .article-body, article");
        SITE.put("tass.com", ".text-block, .content, article");
        SITE.put("meduza.io", ".general_container, .material, article");
        SITE.put("themoscowtimes.com", ".article__content, article");
        SITE.put("thebulletin.be", ".field--name-body, article");
        SITE.put("lemonde.fr", ".article__content, article");
        SITE.put("elpais.com", ".a_c, article");
        SITE.put("english.elpais.com", ".a_c, article");
        SITE.put("en.mehrnews.com", ".item-text, .body, article");
        SITE.put("gov.uk", ".govspeak, article");
        SITE.put("sabcnews.com", ".entry-content, article");
        SITE.put("iol.co.za", ".article-content, .story-body, article");
        SITE.put("news24.com", ".article-body, .story-body, article");
        SITE.put("ethiopianmonitor.com", ".entry-content, article");
        SITE.put("thereporterethiopia.com", ".entry-content, article");
        SITE.put("stuff.co.nz", ".story-content, article");
        SITE.put("skysports.com", ".sdc-article-body, .sdc-site-layout-styles-container__inner, article");
        SITE.put("marca.com", ".ue-c-article__body, article");
        SITE.put("kicker.de", ".ArticleModule, article");
        SITE.put("gazzetta.it", ".c-article__body, article");
        SITE.put("cbssports.com", ".article-body, article");
        SITE.put("foxsports.com", ".article-body, article");
        SITE.put("telegraph.co.uk", ".article-body-text, article");
        SITE.put("football-italia.net", ".entry-content, article");
        SITE.put("fourfourtwo.com", ".article-body, #article-body, article");
    }

    private static final String GENERIC = "[itemprop=articleBody], .article-body, .article__body, .article-content, .detail-content, .content-detail, "
            + ".entry-content, .post-content, .story-body, .news-content, .cms-body, .singular-content, article";

    private static final Pattern JUNK = Pattern.compile(
            ".*(?:^|[ _-])(ads?|advert\\w*|banner|sponsor\\w*|related\\w*|relate-news|tin-lien-quan|box-tinlienquan|comment\\w*|sidebar|social|share\\w*|newsletter|read-?more|recommend\\w*|pagination|breadcrumb\\w*|tags?|author-info|byline|caption|photo-caption|video|player|subscribe|promo\\w*)(?:[ _-]|$).*");

    private static final Pattern NOISE = Pattern.compile("(?i)^(ảnh|photo|image|video|nguồn|source|xem thêm|đọc thêm|read more|related|advertisement|quảng cáo|theo [^.]{0,40}$|>>|clip:|sign up|subscribe|want to bookmark|download the|follow us|click here|listen to this|copyright)");

    private static final Pattern PROMO = Pattern.compile("(?i)^(sign up|subscribe|want to bookmark|download the|follow us|click here|listen to this)");

    private static final Map<String, Article> CACHE = new java.util.LinkedHashMap<String, Article>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Article> e) { return size() > 40; }
    };

    /** Toàn văn bài (nhớ 40 bài gần nhất để màn hình và giọng đọc dùng chung, không tải lại). */
    static Article load(String url) throws IOException {
        synchronized (CACHE) { Article a = CACHE.get(url); if (a != null) return a; }
        Net.Page page = Net.article(url);
        Article a = parse(page.body, page.url);
        synchronized (CACHE) { CACHE.put(url, a); }
        return a;
    }

    static void registerCustom(String url, String title, List<String> paragraphs) {
        if (url == null || paragraphs == null) return;
        synchronized (CACHE) { CACHE.put(url, new Article(title == null ? "" : title, url, new ArrayList<>(paragraphs))); }
    }

    static Article cached(String url) { synchronized (CACHE) { return CACHE.get(url); } }

    static Article parse(String html, String url) throws IOException {
        Document d = Jsoup.parse(html, url);
        List<String> flight = flight(html);
        String title = meta(d, "og:title");
        Element h1 = d.selectFirst("h1");
        if (h1 != null && h1.text().trim().length() > 10) title = h1.text().trim();
        d.select("script, style, noscript, iframe, svg, form, button, figure figcaption, figcaption, nav, footer, aside, header, .hidden, [hidden], [aria-hidden=true]").remove();
        List<String> best = null;
        String site = SITE.get(Net.host(url));
        if (site != null) best = paragraphs(d.select(site));
        if (best == null || length(best) < 300) {
            List<String> g = paragraphs(d.select(GENERIC));
            if (best == null || length(g) > length(best)) best = g;
        }
        if (length(best) < 300) {
            List<String> dense = paragraphs(densest(d));
            if (length(dense) > length(best)) best = dense;
        }
        if (length(flight) > length(best) && length(flight) >= 300) best = flight;
        // Trang chia bài thành nhiều khối nhỏ (NOS, Gazzetta, TASS…): lấy thêm các đoạn rời ngoài khung chính.
        if (length(best) < 1200) {
            List<String> wide = widest(d);
            if (length(wide) > length(best) * 3 / 2) best = wide;
        }
        Element sapo = d.selectFirst(".short_intro, .sapo, .detail-sapo, .singular-sapo, .article__sapo, .detail__summary, h2.sapo, .the-article-summary, .article-summary");
        if (sapo != null && best != null && !best.isEmpty()) {
            String t = Feed.clean(sapo.text());
            if (t.length() > 30 && !best.contains(t) && !best.get(0).startsWith(t.substring(0, Math.min(40, t.length())))) best.add(0, t);
        }
        if (best == null || length(best) < 200) throw new IOException("Chưa lấy được toàn văn bài này.");
        if (!best.isEmpty() && same(best.get(0), title)) best.remove(0);
        return new Article(Feed.clean(title), url, best);
    }

    /** Các đoạn văn rời rạc trong bài, dùng khi trang chia nội dung thành nhiều khối nhỏ. */
    private static List<String> widest(Document d) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element p : d.select("p")) {
            if (inJunk(p)) continue;
            String t = Feed.clean(p.text());
            if (t.length() < 60 || !seen.add(t)) continue;
            out.add(t);
        }
        return out;
    }

    /** Nằm trong khối quảng cáo, tin liên quan, bình luận, chia sẻ… */
    private static boolean inJunk(Element e) {
        for (Element x = e; x != null && !x.tagName().equals("body"); x = x.parent()) {
            String key = (x.id() + " " + x.className()).toLowerCase(Locale.ROOT);
            if (!key.trim().isEmpty() && JUNK.matcher(key).matches()) return true;
        }
        return false;
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    private static String meta(Document d, String property) {
        Element m = d.selectFirst("meta[property=" + property + "], meta[name=" + property + "]");
        return m == null ? "" : m.attr("content").trim();
    }

    private static int length(List<String> ps) {
        int n = 0;
        if (ps != null) for (String p : ps) n += p.length();
        return n;
    }

    /** Khối có nhiều chữ trong các đoạn p con trực tiếp nhất. */
    private static Elements densest(Document d) {
        Element best = null;
        int score = 0;
        for (Element p : d.select("p")) {
            Element parent = p.parent();
            if (parent == null || junk(parent, parent)) continue;
            int s = 0;
            for (Element c : parent.children()) if (c.tagName().equals("p")) s += c.text().length();
            if (s > score) { score = s; best = parent; }
        }
        Elements out = new Elements();
        if (best != null) out.add(best);
        return out;
    }

    /** Thuộc khối quảng cáo, tin liên quan… nằm trong khung bài (chỉ xét từ phần tử tới khung, không xét khung). */
    private static boolean junk(Element e, Element root) {
        if (e == root) return token(e);
        for (Element x = e; x != null && x != root && !x.tagName().equals("body"); x = x.parent()) {
            String key = (x.id() + " " + x.className()).toLowerCase(Locale.ROOT);
            if (!key.trim().isEmpty() && JUNK.matcher(key).matches()) return true;
        }
        return false;
    }

    private static boolean token(Element x) {
        for (String c : x.classNames()) if (JUNK.matcher(c.toLowerCase(Locale.ROOT)).matches() && !c.contains("ads_connect")) return true;
        return JUNK.matcher(x.id().toLowerCase(Locale.ROOT)).matches() && !x.id().isEmpty();
    }

    /** Các đoạn văn trong khung (theo thứ tự), bỏ chú thích ảnh, quảng cáo, tin liên quan, đoạn lặp. */
    static List<String> paragraphs(Elements roots) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<Element> used = new HashSet<>();
        for (Element root : roots) {
            if (used.contains(root)) continue;
            boolean inside = false;
            for (Element u : used) if (root.parents().contains(u)) { inside = true; break; }
            if (inside) continue;
            used.add(root);
            Elements blocks = root.select("p, h2, h3, h4, li, blockquote, table");
            int inBlocks = 0;
            for (Element b : blocks) inBlocks += b.text().length();
            if (blocks.isEmpty() || inBlocks < 300 && root.text().length() > inBlocks + 300) {
                // Bài viết bằng xuống dòng (br) thay vì đoạn p: tách theo dòng, bỏ chú thích ảnh.
                Element c = root.clone();
                for (Element tbl : c.select("table")) {
                    boolean nested = false;
                    for (Element par = tbl.parent(); par != null && par != c; par = par.parent()) {
                        if ("table".equalsIgnoreCase(par.tagName())) { nested = true; break; }
                    }
                    if (nested) continue;
                    List<String> lines = HtmlTableFormatter.formatTable(tbl);
                    Element rep = new Element("p");
                    rep.text(String.join("\n", lines));
                    tbl.replaceWith(rep);
                }
                c.select(".cap, .caption, [class*=photo], [class*=img], [class*=image]").remove();
                for (Element br : c.select("br")) br.after("\n");
                for (Element b : c.select("p, div, h2, h3, h4, li")) b.after("\n");
                for (String line : c.wholeText().split("\n")) add(out, seen, line);
                continue;
            }
            for (Element b : blocks) {
                if (junk(b, root)) continue;
                if ("table".equalsIgnoreCase(b.tagName())) {
                    boolean nestedTable = false;
                    for (Element par = b.parent(); par != null && par != root; par = par.parent()) {
                        if ("table".equalsIgnoreCase(par.tagName())) { nestedTable = true; break; }
                    }
                    if (!nestedTable) {
                        for (String line : HtmlTableFormatter.formatTable(b)) add(out, seen, line);
                    }
                    continue;
                }
                boolean insideTable = false;
                for (Element par = b.parent(); par != null && par != root; par = par.parent()) {
                    if ("table".equalsIgnoreCase(par.tagName())) { insideTable = true; break; }
                }
                if (insideTable) continue;
                if (!b.select("p, li").isEmpty() && (b.tagName().equals("blockquote") || b.tagName().equals("li"))) continue;
                if (b.tagName().equals("li") && b.text().length() < 40) continue;
                add(out, seen, b.text());
            }
        }
        return out;
    }

    private static void add(List<String> out, Set<String> seen, String raw) {
        String t = Feed.clean(raw);
        if (t.length() < 2 || NOISE.matcher(t).find() && (t.length() < 120 || PROMO.matcher(t).find() && t.length() < 260)) return;
        if (seen.add(t)) out.add(t);
    }

    private static final Pattern CHUNK = Pattern.compile("T[0-9a-f]+,<p>");

    /** Trang Next.js (như Anadolu) để thân bài trong dữ liệu kịch bản, không có trong HTML. */
    static List<String> flight(String html) {
        if (!html.contains("self.__next_f")) return new ArrayList<>();
        StringBuilder all = new StringBuilder();
        String key = "self.__next_f.push([1,\"";
        for (int i = html.indexOf(key); i >= 0; i = html.indexOf(key, i)) {
            int j = i + key.length(), k = j;
            while (k < html.length() && html.charAt(k) != '"') k += html.charAt(k) == '\\' ? 2 : 1;
            all.append(unescape(html.substring(j, Math.min(k, html.length()))));
            i = k;
        }
        List<String> best = new ArrayList<>();
        java.util.regex.Matcher c = CHUNK.matcher(all);
        while (c.find()) {
            int from = c.end() - 3, to = all.indexOf("</p>\n", from);
            if (to < 0) to = all.length(); else to += 4;
            List<String> ps = paragraphs(Jsoup.parseBodyFragment(all.substring(from, to)).select("body"));
            if (length(ps) > length(best)) best = ps;
        }
        return best;
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '\\' || i + 1 >= s.length()) { b.append(ch); continue; }
            char n = s.charAt(++i);
            switch (n) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': break;
                case 'u':
                    if (i + 4 < s.length()) { try { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; } catch (NumberFormatException e) { b.append(n); } }
                    break;
                default: b.append(n);
            }
        }
        return b.toString();
    }
}
