package com.audiobook.blind;

import java.net.URI;
import java.util.*;

/** Publisher feeds and sections verified against the DocTinAndroid reference. */
final class NewsReferenceCatalog {
    private static final Map<String, String> FALLBACKS = new HashMap<>();
    private static final Map<String, NewsTopics.Group> GROUPS = new HashMap<>();
    private static final Set<String> MODIFIED = new HashSet<>();

    static String section(String url) {
        try {
            String host = RadioNewsCatalog.canonicalHost(url);
            String path = URI.create(url).getPath();
            if (NewsCatalog.bbcVietnamese(url)) return "bbc-vietnamese";
            if (host.equals("dw.com") && path.matches("^/(?:es|de)(?:/.*|)$"))
                return host + path.substring(0, 3);
            return host;
        } catch (RuntimeException invalid) { return ""; }
    }

    static NewsTopics.Group group(String url) { return GROUPS.get(section(url)); }
    static boolean contains(String url) { return MODIFIED.contains(section(url)); }
    static String alternative(String url) { return FALLBACKS.getOrDefault(url, ""); }

    static String language(String url) {
        String host = RadioNewsCatalog.canonicalHost(url);
        try {
            String path = URI.create(url).getPath();
            if ((host.equals("dw.com") || host.equals("rss.dw.com")) && (path.startsWith("/de/") || path.contains("rss-de-"))) return "de";
            if ((host.equals("dw.com") || host.equals("rss.dw.com")) && (path.startsWith("/es/") || path.contains("rss-sp-"))) return "es";
        } catch (RuntimeException ignored) { }
        switch (host) {
            case "spiegel.de": return "de";
            case "elpais.com": case "feeds.elpais.com": return "es";
            case "aljazeera.net": return "ar";
            case "lemonde.fr": return "fr";
            default: return group(url) == NewsTopics.Group.WORLD ? "en" : "";
        }
    }

    static List<NewsCatalog.Source> augment(List<NewsCatalog.Source> original) {
        List<NewsCatalog.Source> result = new ArrayList<>(original);
        for (String row : NEWS) {
            String[] parts = row.split("\\t");
            NewsTopics.Group group = NewsTopics.Group.valueOf(parts[0]);
            String name = parts[1], home = parts[2], feed = parts[3], key = section(home);
            List<NewsSources.Category> extra = new ArrayList<>();
            for (int i = 4; i + 1 < parts.length; i += 2)
                extra.add(new NewsSources.Category(parts[i], parts[i + 1]));
            int at = -1;
            for (int i = 0; i < result.size(); i++) {
                if (section(result.get(i).url).equals(key)) { at = i; break; }
            }
            if (at < 0) {
                if (extra.stream().noneMatch(category -> category.url.equals(feed)))
                    extra.add(0, new NewsSources.Category("Tin từ nguồn", feed));
                result.add(new NewsCatalog.Source(name, home, feed, !feed.matches("(?i).*\\.(rss|xml|atom)(\\?.*)?$"),
                        extra.toArray(new NewsSources.Category[0])));
            } else {
                NewsCatalog.Source previous = result.get(at);
                Map<String, NewsSources.Category> merged = new LinkedHashMap<>();
                Set<String> seen = new HashSet<>();
                for (NewsSources.Category category : previous.categories) {
                    seen.add(category.url);
                    merged.putIfAbsent(categoryName(category.name), category);
                }
                List<NewsSources.Category> categories = new ArrayList<>(previous.categories);
                for (NewsSources.Category category : extra) {
                    String label = categoryName(category.name);
                    NewsSources.Category current = merged.get(label);
                    if (current != null && !current.url.equals(category.url)
                            && NewsCatalog.publisherWithoutCatalog(previous.url, category.url))
                        FALLBACKS.putIfAbsent(current.url, category.url);
                    if (current == null && seen.add(category.url)) {
                        merged.put(label, category);
                        categories.add(category);
                    }
                }
                if (key.equals("tuoitre.vn") || key.equals("npr.org") || key.equals("aljazeera.com") || key.equals("vietnamnet.vn"))
                    if (!previous.feed.equals(feed)) FALLBACKS.put(previous.feed, feed);
                result.set(at, new NewsCatalog.Source(previous.name, previous.url, previous.feed, previous.html,
                        categories.toArray(new NewsSources.Category[0])));
            }
            GROUPS.put(key, group);
            MODIFIED.add(key);
        }
        return result;
    }

    private static String categoryName(String label) {
        return NewsTopics.normal(label).replaceFirst("^(trang chu|home|tin moi nhat|tin moi|moi)$", "tin moi");
    }

    private static final String[] NEWS = {
        "OVERSEAS\tBBC Tiếng Việt\thttps://www.bbc.com/vietnamese\thttps://feeds.bbci.co.uk/vietnamese/rss.xml\tTin mới\thttps://feeds.bbci.co.uk/vietnamese/rss.xml",
        "DOMESTIC\tBáo Khánh Hòa\thttps://baokhanhhoa.vn/\thttps://baokhanhhoa.vn/\tTin mới\thttps://baokhanhhoa.vn/",
        "OVERSEAS\tKBS World Tiếng Việt\thttps://world.kbs.co.kr/service/?lang=v\thttps://world.kbs.co.kr/rss/rss_news.htm?lang=v\tTin mới\thttps://world.kbs.co.kr/rss/rss_news.htm?lang=v",
        "OVERSEAS\tViễn Đông\thttps://viendongonline.com/\thttps://www.viendongdaily.com/rss\tTin mới\thttps://www.viendongdaily.com/rss",
        "WORLD\tKyodo News – Nhật Bản\thttps://english.kyodonews.net/\thttps://english.kyodonews.net/\tTin mới\thttps://english.kyodonews.net/\tNhật Bản\thttps://english.kyodonews.net/list/news/japan\tThế giới\thttps://english.kyodonews.net/list/news/world\tThể thao\thttps://english.kyodonews.net/list/news/sports",
        "WORLD\tJiji Press – Nhật Bản\thttps://sp.m.jiji.com/english\thttps://sp.m.jiji.com/english\tTin mới\thttps://sp.m.jiji.com/english\tTrong nước\thttps://sp.m.jiji.com/english/category/Nation\tKinh doanh\thttps://sp.m.jiji.com/english/category/Business",
        "WORLD\tANSA – Italia\thttps://www.ansa.it/english/\thttps://www.ansa.it/english/\tTin mới\thttps://www.ansa.it/english/\tChính trị\thttps://www.ansa.it/english/news/politics/politics.shtml\tThế giới\thttps://www.ansa.it/english/news/world/world.shtml\tKinh doanh\thttps://www.ansa.it/english/news/business/business.shtml",
        "WORLD\tUkrinform – Ukraina\thttps://www.ukrinform.net/\thttps://www.ukrinform.net/rss/block-lastnews\tTin mới\thttps://www.ukrinform.net/rss/block-lastnews\tChính trị\thttps://www.ukrinform.net/rubric-polytics\tKinh tế\thttps://www.ukrinform.net/rubric-economy",
        "WORLD\tTASS – Nga\thttps://tass.com/\thttps://tass.com/rss/v2.xml\tTin mới\thttps://tass.com/rss/v2.xml",
        "WORLD\tTân Hoa Xã – Trung Quốc\thttps://english.news.cn/\thttps://english.news.cn/\tTin mới\thttps://english.news.cn/\tTrung Quốc\thttps://english.news.cn/china/index.htm\tThế giới\thttps://english.news.cn/world/index.htm\tThể thao\thttps://english.news.cn/sports/index.htm\tChâu Âu\thttps://english.news.cn/europe/index.htm",
        "WORLD\tAntara – Indonesia\thttps://en.antaranews.com/\thttps://en.antaranews.com/latest-news\tTin mới\thttps://en.antaranews.com/latest-news\tTin nổi bật\thttps://en.antaranews.com/top-news\tThế giới\thttps://en.antaranews.com/world",
        "WORLD\tAnadolu – Thổ Nhĩ Kỳ\thttps://www.aa.com.tr/en\thttps://www.aa.com.tr/en/latest\tTin mới\thttps://www.aa.com.tr/en/latest\tThế giới\thttps://www.aa.com.tr/en/world\tChính trị\thttps://www.aa.com.tr/en/politics\tKinh tế\thttps://www.aa.com.tr/en/economy",
        "WORLD\tCNA – Singapore\thttps://www.channelnewsasia.com/\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml\tTin mới\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml\tSingapore\thttps://www.channelnewsasia.com/singapore\tChâu Á\thttps://www.channelnewsasia.com/asia\tThế giới\thttps://www.channelnewsasia.com/world\tKinh doanh\thttps://www.channelnewsasia.com/business",
        "WORLD\tYonhap News – Hàn Quốc\thttps://en.yna.co.kr/\thttps://en.yna.co.kr/RSS/news.xml\tTin mới\thttps://en.yna.co.kr/RSS/news.xml",
        "WORLD\tSpace.com\thttps://www.space.com/\thttps://www.space.com/feeds/all\tKhoa học và không gian\thttps://www.space.com/feeds/all",
        "WORLD\tThe Irish Times\thttps://www.irishtimes.com/\thttps://www.irishtimes.com/arc/outboundfeeds/rss/\tTin mới\thttps://www.irishtimes.com/arc/outboundfeeds/rss/",
        "OVERSEAS\tNhật Báo Calitoday\thttps://baocalitoday.com/\thttps://www.baocalitoday.com/feed\tBản Tin Di Trú\thttps://www.baocalitoday.com/?cat=57497&feed=rss2\tBình Luận\thttps://www.baocalitoday.com/?cat=44&feed=rss2\tTin nóng\thttps://www.baocalitoday.com/?cat=34&feed=rss2\tTin nóng 1\thttps://www.baocalitoday.com/?cat=20259&feed=rss2\tTin nóng 2\thttps://www.baocalitoday.com/?cat=20260&feed=rss2\tGiáo Dục & Công Nghệ\thttps://www.baocalitoday.com/?cat=41&feed=rss2",
        "OVERSEAS\tTin Người Việt\thttps://tinnguoiviet.com/\thttps://tinnguoiviet.com/feed/\tTin mới nhất\thttps://tinnguoiviet.com/feed/",
        "OVERSEAS\tVOA Tiếng Việt\thttps://voatiengviet.com/\thttps://www.voatiengviet.com/api/zbuyil-vomx-tpeqpum\tTin tức\thttps://www.voatiengviet.com/api/zkvypl-vomx-tpejqup\tViệt Nam\thttps://www.voatiengviet.com/api/zbuyil-vomx-tpeqpum\tNgười Việt hải ngoại\thttps://www.voatiengviet.com/api/zruyyl-vomx-tpeoiut\tHoa Kỳ\thttps://www.voatiengviet.com/api/z-uyol-vomx-tperpup\tTrung Quốc\thttps://www.voatiengviet.com/api/zqujqml-vomx-tpeiiroy\tThế giới\thttps://www.voatiengviet.com/api/z_ty_l-vomx-tpevouv\tChâu Á-Thái Bình Dương\thttps://www.voatiengviet.com/api/zbqvvl-vomx-tpeqkut\tChâu Âu\thttps://www.voatiengviet.com/api/zmuyol-vomx-tpeyiup\tKinh tế\thttps://www.voatiengviet.com/api/zquyvl-vomx-tpeiiur",
        "OVERSEAS\tRFA Tiếng Việt\thttps://rfa.org/vietnamese/\thttps://www.rfa.org/arc/outboundfeeds/vietnamese/rss/",
        "OVERSEAS\tNgười Việt\thttps://nguoi-viet.com/\thttps://www.nguoi-viet.com/feed/\tTin Chính\thttps://www.nguoi-viet.com/?cat=91&feed=rss2\tHoa Kỳ\thttps://www.nguoi-viet.com/?cat=61&feed=rss2\tViệt Nam\thttps://www.nguoi-viet.com/?cat=66&feed=rss2\tLittle Saigon\thttps://www.nguoi-viet.com/?cat=64&feed=rss2\tThế Giới\thttps://www.nguoi-viet.com/?cat=70&feed=rss2\tCộng Đồng\thttps://www.nguoi-viet.com/?cat=153&feed=rss2\tĐời Sống\thttps://www.nguoi-viet.com/?cat=69&feed=rss2\tPhân Ưu\thttps://www.nguoi-viet.com/?cat=82&feed=rss2\tThể Thao\thttps://www.nguoi-viet.com/?cat=73&feed=rss2",
        "OVERSEAS\tBáo Trẻ\thttps://baotreonline.com/\thttps://baotreonline.com/feed/",
        "WORLD\tDW Español - Tiếng Tây Ban Nha\thttps://dw.com/es/\thttps://rss.dw.com/rdf/rss-sp-all\tTin mới nhất\thttps://rss.dw.com/rdf/rss-sp-all",
        "WORLD\tDer Spiegel (tiếng Đức)\thttps://spiegel.de/\thttps://www.spiegel.de/schlagzeilen/index.rss\tKinh tế\thttps://www.spiegel.de/wirtschaft/index.rss\tThể thao\thttps://www.spiegel.de/sport/index.rss\tVăn hóa\thttps://www.spiegel.de/kultur/index.rss\tKhoa học\thttps://www.spiegel.de/wissenschaft/index.rss\tCông nghệ\thttps://www.spiegel.de/netzwelt/index.rss\tChính trị\thttps://www.spiegel.de/politik/index.rss",
        "WORLD\tNPR\thttps://npr.org/\thttps://feeds.npr.org/1004/rss.xml\tBình luận\thttps://feeds.npr.org/1057/rss.xml\tThế giới\thttps://feeds.npr.org/1004/rss.xml",
        "WORLD\tABC Australia\thttps://abc.net.au/\thttps://www.abc.net.au/news/feed/51120/rss.xml\tThế giới\thttps://www.abc.net.au/news/feed/51120/rss.xml",
        "WORLD\tABC News Mỹ\thttps://abcnews.go.com/\thttps://abcnews.com/abcnews/topstories\tThế giới\thttps://abcnews.go.com/abcnews/internationalheadlines",
        "WORLD\tCBS News\thttps://cbsnews.com/\thttps://www.cbsnews.com/latest/rss/world\tThế giới\thttps://www.cbsnews.com/latest/rss/world",
        "WORLD\tSky News\thttps://news.sky.com/\thttps://feeds.skynews.com/feeds/rss/world.xml\tThế giới\thttps://feeds.skynews.com/feeds/rss/world.xml",
        "WORLD\tDeutsche Welle Tiếng Đức\thttps://dw.com/de/\thttps://rss.dw.com/rdf/rss-de-all\tTin mới nhất\thttps://rss.dw.com/rdf/rss-de-all",
        "WORLD\tThe Conversation\thttps://theconversation.com/\thttps://theconversation.com/global/articles.atom\tBình luận và phân tích\thttps://theconversation.com/global/articles.atom",
        "WORLD\tThe Straits Times\thttps://straitstimes.com/\thttps://www.straitstimes.com/news/world/rss.xml\tThế giới\thttps://www.straitstimes.com/news/world/rss.xml",
        "WORLD\tScienceDaily\thttps://sciencedaily.com/\thttps://www.sciencedaily.com/rss/all.xml\tKhoa học\thttps://www.sciencedaily.com/rss/all.xml",
        "WORLD\tEuronews\thttps://euronews.com/\thttps://www.euronews.com/rss?level=theme&name=news\tTin mới nhất\thttps://www.euronews.com/rss?level=theme&name=news\tThế giới\thttps://www.euronews.com/rss?level=theme&name=news",
        "WORLD\tCNA - Channel NewsAsia\thttps://channelnewsasia.com/\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml\tTin mới nhất\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml\tChâu Á\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=6511\tThế giới\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=6311\tKinh tế\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=6936\tThể thao\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=10296\tSingapore\thttps://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=10416",
        "WORLD\tAl Jazeera English\thttps://aljazeera.com/\thttps://www.aljazeera.com/xml/rss/all.xml\tBình luận\thttps://www.aljazeera.com/opinion/\tTin mới nhất\thttps://www.aljazeera.com/xml/rss/all.xml",
        "WORLD\tDW English\thttps://dw.com/\thttps://rss.dw.com/xml/rss-en-all\tThế giới\thttps://rss.dw.com/rdf/rss-en-world\tThể thao\thttps://rss.dw.com/rdf/rss-en-sports\tVăn hóa\thttps://rss.dw.com/rdf/rss-en-cul",
        "WORLD\tThe Independent\thttps://independent.co.uk/\thttps://independent.co.uk/",
        "WORLD\tArs Technica\thttps://arstechnica.com/\thttps://feeds.arstechnica.com/arstechnica/index\tCông nghệ\thttps://feeds.arstechnica.com/arstechnica/technology-lab\tKhoa học\thttps://feeds.arstechnica.com/arstechnica/science",
        "WORLD\tEngadget\thttps://engadget.com/\thttps://www.engadget.com/rss.xml",
        "WORLD\tRadio New Zealand\thttps://www.rnz.co.nz/\thttps://www.rnz.co.nz/rss/national.xml\tTin trong nước New Zealand\thttps://www.rnz.co.nz/rss/national.xml",
        "WORLD\tThe Times of India\thttps://timesofindia.indiatimes.com/\thttps://timesofindia.indiatimes.com/rssfeeds/-2128936835.cms\tThế giới\thttps://timesofindia.indiatimes.com/rssfeeds/296589292.cms\tKinh tế\thttps://timesofindia.indiatimes.com/rssfeeds/1898055.cms",
        "WORLD\tEl País (tiếng Tây Ban Nha)\thttps://elpais.com/\thttps://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/portada\tTin trang nhất\thttps://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/portada",
        "WORLD\tAl Jazeera (tiếng Ả Rập)\thttps://aljazeera.net/\thttps://www.aljazeera.net/aljazeerarss/ar.xml\tTin mới tiếng Ả Rập\thttps://www.aljazeera.net/aljazeerarss/ar.xml",
        "WORLD\tNASA News\thttps://nasa.gov/\thttps://www.nasa.gov/news-release/feed/\tKhoa học và không gian\thttps://www.nasa.gov/news-release/feed/",
        "DOMESTIC\tDân trí\thttps://dantri.com.vn/\thttps://dantri.com.vn/rss/home.rss\tTrang chủ\thttps://dantri.com.vn/rss/home.rss\tSự kiện\thttps://dantri.com.vn/rss/su-kien.rss\tThời sự\thttps://dantri.com.vn/rss/thoi-su.rss\tThế giới\thttps://dantri.com.vn/rss/the-gioi.rss\tĐời sống\thttps://dantri.com.vn/rss/doi-song.rss\tThể thao\thttps://dantri.com.vn/rss/the-thao.rss\tLao động - Việc làm\thttps://dantri.com.vn/rss/lao-dong-viec-lam.rss\tGiáo dục\thttps://dantri.com.vn/rss/giao-duc.rss\tKinh doanh\thttps://dantri.com.vn/rss/kinh-doanh.rss\tDu lịch\thttps://dantri.com.vn/rss/du-lich.rss\tPháp luật\thttps://dantri.com.vn/rss/phap-luat.rss\tSức khỏe\thttps://dantri.com.vn/rss/suc-khoe.rss\tCông nghệ\thttps://dantri.com.vn/rss/cong-nghe.rss\tKhoa học\thttps://dantri.com.vn/rss/khoa-hoc.rss\tTâm điểm\thttps://dantri.com.vn/rss/tam-diem.rss",
        "DOMESTIC\tNgười Lao Động\thttps://nld.com.vn/\thttps://tuoitre.vn/nld/rss/home.rss\tTrang chủ\thttps://tuoitre.vn/nld/rss/home.rss\tThời sự\thttps://tuoitre.vn/nld/rss/thoi-su.rss\tChính trị\thttps://tuoitre.vn/nld/rss/nld/thoi-su/chinh-tri.rss\tXã hội\thttps://tuoitre.vn/nld/rss/nld/thoi-su/xa-hoi.rss\tĐô thị\thttps://tuoitre.vn/nld/rss/nld/thoi-su/do-thi.rss\tChuyện thường ngày ở phường, xã\thttps://tuoitre.vn/nld/rss/nld/thoi-su/chuyen-thuong-ngay-o-phuong-xa.rss\tQuốc tế\thttps://tuoitre.vn/nld/rss/quoc-te.rss\tNgười Việt đó đây\thttps://tuoitre.vn/nld/rss/nld/quoc-te/nguoi-viet-do-day.rss\tKinh tế\thttps://tuoitre.vn/nld/rss/kinh-te.rss\tKinh doanh\thttps://tuoitre.vn/nld/rss/nld/kinh-te/kinh-doanh.rss\tDiễn đàn kinh tế\thttps://tuoitre.vn/nld/rss/nld/kinh-te/dien-dan-kinh-te.rss\tSức khỏe\thttps://tuoitre.vn/nld/rss/suc-khoe.rss\tGiáo dục\thttps://tuoitre.vn/nld/rss/giao-duc-khoa-hoc.rss\tPháp luật\thttps://tuoitre.vn/nld/rss/phap-luat.rss\tVăn hóa - Văn nghệ\thttps://tuoitre.vn/nld/rss/van-hoa-van-nghe.rss\tThể thao\thttps://tuoitre.vn/nld/rss/the-thao.rss\tBóng đá\thttps://tuoitre.vn/nld/rss/nld/the-thao/bong-da.rss\tCông nghệ số\thttps://tuoitre.vn/nld/rss/nld/ai-365/cong-nghe-so.rss\tDu lịch xanh\thttps://tuoitre.vn/nld/rss/du-lich-xanh.rss\tKhoa học\thttps://tuoitre.vn/nld/rss/khoa-hoc.rss\tGóc nhìn\thttps://tuoitre.vn/nld/rss/goc-nhin.rss\tTiêu điểm quốc tế\thttps://tuoitre.vn/nld/rss/nld/danh-cho-ban-doc-vip/tieu-diem-quoc-te.rss\tDu lịch\thttps://tuoitre.vn/nld/rss/du-lich.rss\tMôi trường\thttps://tuoitre.vn/nld/rss/moi-truong.rss\tBóng đá\thttps://tuoitre.vn/nld/rss/nld/sea-games-33/bong-da.rss",
        "DOMESTIC\tVTV\thttps://vtv.vn/\thttps://vtv.vn/rss/home.rss\tTrang chủ\thttps://vtv.vn/rss/home.rss\tVươn mình bằng AI\thttps://vtv.vn/rss/vuon-minh-bang-ai.rss\tThời đại AI\thttps://vtv.vn/rss/vuon-minh-bang-ai/thoi-dai-ai.rss\tDoanh nghiệp thời AI\thttps://vtv.vn/rss/vuon-minh-bang-ai/doanh-nghiep-thoi-ai.rss\tGóc nhìn AI\thttps://vtv.vn/rss/vuon-minh-bang-ai/goc-nhin-ai.rss\tKiến thức & Đào tạo AI\thttps://vtv.vn/rss/vuon-minh-bang-ai/kien-thuc-dao-tao-ai.rss\tGolf\thttps://vtv.vn/rss/golf.rss\tChính trị\thttps://vtv.vn/rss/chinh-tri.rss\tThể thao\thttps://vtv.vn/rss/the-thao.rss\tBóng đá\thttps://vtv.vn/rss/the-thao/bong-da.rss\tBóng đá Việt Nam\thttps://vtv.vn/rss/the-thao/bong-da-trong-nuoc.rss\tBóng đá Quốc tế\thttps://vtv.vn/rss/the-thao/bong-da-quoc-te.rss\tThể thao điện tử\thttps://vtv.vn/rss/the-thao/the-thao-dien-tu.rss\tThể thao\thttps://vtv.vn/rss/the-thao/the-thao.rss\tPháp luật\thttps://vtv.vn/rss/phap-luat.rss\tThế giới\thttps://vtv.vn/rss/the-gioi.rss\tThế giới đó đây\thttps://vtv.vn/rss/the-gioi/the-gioi-do-day.rss\tCâu chuyện quốc tế\thttps://vtv.vn/rss/the-gioi/cau-chuyen-quoc-te.rss\tKinh tế\thttps://vtv.vn/rss/kinh-te.rss\tĐại hội thể thao châu Á ASIAD 2026\thttps://vtv.vn/rss/truyen-hinh/dai-hoi-the-thao-chau-a-asiad-2026.rss\tVăn hóa - Giải trí\thttps://vtv.vn/rss/van-hoa-giai-tri.rss\tDu lịch\thttps://vtv.vn/rss/doi-song/du-lich.rss\tCông nghệ\thttps://vtv.vn/rss/cong-nghe.rss\tKhoa học & Công nghệ\thttps://vtv.vn/rss/cong-nghe/khoa-hoc-cong-nghe.rss\tGiáo dục\thttps://vtv.vn/rss/giao-duc.rss",
        "DOMESTIC\tTuổi Trẻ\thttps://tuoitre.vn/\thttps://tuoitre.vn/tin-moi-nhat.rss\tTrang chủ\thttps://tuoitre.vn/home.rss\tThời sự\thttps://tuoitre.vn/thoi-su.rss\tThế giới\thttps://tuoitre.vn/the-gioi.rss\tPháp luật\thttps://tuoitre.vn/phap-luat.rss\tKinh doanh\thttps://tuoitre.vn/kinh-doanh.rss\tCông nghệ\thttps://tuoitre.vn/nhip-song-so.rss\tXe\thttps://tuoitre.vn/xe.rss\tNhịp sống trẻ\thttps://tuoitre.vn/nhip-song-tre.rss\tVăn hóa\thttps://tuoitre.vn/van-hoa.rss\tThể thao\thttps://tuoitre.vn/the-thao.rss\tGiáo dục\thttps://tuoitre.vn/giao-duc.rss\tKhoa học\thttps://tuoitre.vn/khoa-hoc.rss\tSức khỏe\thttps://tuoitre.vn/suc-khoe.rss\tDu lịch\thttps://tuoitre.vn/du-lich.rss",
        "DOMESTIC\tĐại Đoàn Kết\thttps://daidoanket.vn/\thttps://daidoanket.vn/rss/tin-moi.xml\tTin mới nhất\thttps://daidoanket.vn/rss/tin-moi.xml\tChính trị\thttps://daidoanket.vn/rss/chuyen-muc/chinh-tri/feed.xml\tMặt trận\thttps://daidoanket.vn/rss/chuyen-muc/mat-tran/feed.xml\tXã hội\thttps://daidoanket.vn/rss/chuyen-muc/xa-hoi/feed.xml\tKinh tế\thttps://daidoanket.vn/rss/chuyen-muc/kinh-te/feed.xml\tVăn hóa\thttps://daidoanket.vn/rss/chuyen-muc/van-hoa/feed.xml\tGiáo dục\thttps://daidoanket.vn/rss/chuyen-muc/giao-duc/feed.xml\tSức khỏe\thttps://daidoanket.vn/rss/chuyen-muc/suc-khoe/feed.xml\tPháp luật\thttps://daidoanket.vn/rss/chuyen-muc/phap-luat/feed.xml",
        "DOMESTIC\tDân Việt\thttps://danviet.vn/\thttps://danviet.vn/",
        "DOMESTIC\tNông nghiệp và Môi trường\thttps://nongnghiepmoitruong.vn/\thttps://nongnghiepmoitruong.vn/",
        "DOMESTIC\tBáo Đầu tư\thttps://baodautu.vn/\thttps://baodautu.vn/",
        "DOMESTIC\tVnExpress\thttps://vnexpress.net/\thttps://vnexpress.net/rss/the-gioi.rss\tThế giới\thttps://vnexpress.net/rss/the-gioi.rss\tThời sự\thttps://vnexpress.net/rss/thoi-su.rss\tKinh doanh\thttps://vnexpress.net/rss/kinh-doanh.rss\tGiải trí\thttps://vnexpress.net/rss/giai-tri.rss\tThể thao\thttps://vnexpress.net/rss/the-thao.rss\tPháp luật\thttps://vnexpress.net/rss/phap-luat.rss\tGiáo dục\thttps://vnexpress.net/rss/giao-duc.rss\tGóc nhìn\thttps://vnexpress.net/rss/goc-nhin.rss\tSức khỏe\thttps://vnexpress.net/rss/suc-khoe.rss\tDu lịch\thttps://vnexpress.net/rss/du-lich.rss\tKhoa học công nghệ\thttps://vnexpress.net/rss/khoa-hoc-cong-nghe.rss",
        "DOMESTIC\tBáo Đà Nẵng\thttps://baodanang.vn/\thttps://baodanang.vn/",
        "DOMESTIC\tBáo Hà Nội Mới\thttps://hanoimoi.vn/\thttps://hanoimoi.vn/rss/trang-chu",
        "DOMESTIC\tSài Gòn Giải Phóng\thttps://sggp.org.vn/\thttps://www.sggp.org.vn/rss/home.rss\tQuốc phòng – an ninh\thttps://www.sggp.org.vn/rss/quoc-phong-an-ninh-518.rss\tNhân sự\thttps://www.sggp.org.vn/rss/nhan-su-moi-364.rss\tXây dựng Đảng\thttps://www.sggp.org.vn/rss/xay-dung-dang-204.rss\tĐối ngoại\thttps://www.sggp.org.vn/rss/doi-ngoai-196.rss\tXã hội\thttps://www.sggp.org.vn/rss/xa-hoi-199.rss\tSự kiện & Bình luận\thttps://www.sggp.org.vn/rss/su-kien-binh-luan-144.rss\tMôi trường\thttps://www.sggp.org.vn/rss/moi-truong-52.rss",
        "DOMESTIC\tGenK - Công nghệ\thttps://genk.vn/\thttps://genk.vn/rss/home.rss\tTrang chủ\thttps://genk.vn/rss/home.rss\tMobile\thttps://genk.vn/rss/mobile.rss\tĐiện thoại\thttps://genk.vn/rss/dien-thoai.rss\tMáy tính bảng\thttps://genk.vn/rss/may-tinh-bang.rss\tTin ICT\thttps://genk.vn/rss/tin-ict.rss\tInternet\thttps://genk.vn/rss/internet.rss\tDigital Marketing\thttps://genk.vn/rss/digital-marketing.rss\tMedia\thttps://genk.vn/rss/media.rss\tTrà đá công nghệ\thttps://genk.vn/rss/tra-da-cong-nghe.rss",
        "DOMESTIC\tSoha\thttps://soha.vn/\thttps://soha.vn/rss/home.rss\tTrang chủ\thttps://soha.vn/rss/home.rss\tThời sự - Xã hội\thttps://soha.vn/rss/thoi-su-xa-hoi.rss\tĐời sống\thttps://soha.vn/rss/thoi-su-xa-hoi/doi-song.rss\tĐô thị\thttps://soha.vn/rss/thoi-su-xa-hoi/do-thi.rss\tGiáo dục\thttps://soha.vn/rss/thoi-su-xa-hoi/giao-duc.rss\tY tế\thttps://soha.vn/rss/thoi-su-xa-hoi/y-te.rss\tPhóng sự - Ký sự\thttps://soha.vn/rss/thoi-su-xa-hoi/phong-su-ky-su.rss\tTấm lòng thiện\thttps://soha.vn/rss/thoi-su-xa-hoi/tam-long-thien.rss\tKinh doanh\thttps://soha.vn/rss/kinh-doanh.rss",
        "DOMESTIC\tCafeF\thttps://cafef.vn/\thttps://cafef.vn/xa-hoi.rss\tXã hội\thttps://cafef.vn/xa-hoi.rss\tThị trường chứng khoán\thttps://cafef.vn/thi-truong-chung-khoan.rss\tBất động sản\thttps://cafef.vn/bat-dong-san.rss\tThị trường\thttps://cafef.vn/thi-truong.rss\tTin tức dự án\thttps://cafef.vn/tin-tuc-du-an.rss\tNội thất phong thủy\thttps://cafef.vn/noi-that-phong-thuy.rss\tBất động sản Du lịch\thttps://cafef.vn/bat-dong-san-du-lich.rss\tTài chính quốc tế\thttps://cafef.vn/tai-chinh-quoc-te.rss",
        "DOMESTIC\tCafeBiz\thttps://cafebiz.vn/\thttps://cafebiz.vn/rss/home.rss\tTrang chủ\thttps://cafebiz.vn/rss/home.rss\tXã hội\thttps://cafebiz.vn/rss/xa-hoi.rss\tPháp luật\thttps://cafebiz.vn/rss/phap-luat.rss\tTrong nước\thttps://cafebiz.vn/rss/trong-nuoc.rss\tThế giới\thttps://cafebiz.vn/rss/the-gioi.rss\tKinh tế vĩ mô\thttps://cafebiz.vn/rss/vi-mo.rss\tChính sách\thttps://cafebiz.vn/rss/chinh-sach.rss\tĐịa phương\thttps://cafebiz.vn/rss/dia-phuong.rss\tKinh doanh\thttps://cafebiz.vn/rss/cau-chuyen-kinh-doanh.rss",
        "DOMESTIC\tThanh Niên\thttps://thanhnien.vn/\thttps://thanhnien.vn/rss/home.rss\tTrang chủ\thttps://thanhnien.vn/rss/home.rss\tThời sự\thttps://thanhnien.vn/rss/thoi-su.rss\tPháp luật\thttps://thanhnien.vn/rss/thoi-su/phap-luat.rss\tDân sinh\thttps://thanhnien.vn/rss/thoi-su/dan-sinh.rss\tLao động - Việc làm\thttps://thanhnien.vn/rss/thoi-su/lao-dong-viec-lam.rss\tQuyền được biết\thttps://thanhnien.vn/rss/thoi-su/quyen-duoc-biet.rss\tPhóng sự / Điều tra\thttps://thanhnien.vn/rss/thoi-su/phong-su--dieu-tra.rss\tQuốc phòng\thttps://thanhnien.vn/rss/thoi-su/quoc-phong.rss\tThế giới\thttps://thanhnien.vn/rss/the-gioi.rss\tKinh tế thế giới\thttps://thanhnien.vn/rss/the-gioi/kinh-te-the-gioi.rss\tGóc nhìn\thttps://thanhnien.vn/rss/the-gioi/goc-nhin.rss\tKinh tế\thttps://thanhnien.vn/rss/kinh-te.rss\tKinh tế xanh\thttps://thanhnien.vn/rss/kinh-te/kinh-te-xanh.rss\tKhát vọng Việt Nam\thttps://thanhnien.vn/rss/kinh-te/doanh-nhan.rss\tMột nửa thế giới\thttps://thanhnien.vn/rss/doi-song/mot-nua-the-gioi.rss\tSức khỏe\thttps://thanhnien.vn/rss/suc-khoe.rss\tThế giới mạng\thttps://thanhnien.vn/rss/gioi-tre/the-gioi-mang.rss\tGiáo dục\thttps://thanhnien.vn/rss/giao-duc.rss\tDu lịch\thttps://thanhnien.vn/rss/du-lich.rss\tBất động sản du lịch\thttps://thanhnien.vn/rss/du-lich/bat-dong-san-du-lich.rss\tCâu chuyện du lịch\thttps://thanhnien.vn/rss/du-lich/cau-chuyen-du-lich.rss\tVăn hóa\thttps://thanhnien.vn/rss/van-hoa.rss\tCâu chuyện văn hóa\thttps://thanhnien.vn/rss/van-hoa/cau-chuyen-van-hoa.rss\tThể thao\thttps://thanhnien.vn/rss/the-thao.rss\tBóng đá Thanh Niên Sinh viên\thttps://thanhnien.vn/rss/the-thao/bong-da-thanh-nien-sinh-vien.rss",
        "DOMESTIC\taFamily\thttps://afamily.vn/\thttps://afamily.vn/trang-chu.rss",
        "DOMESTIC\tGameK\thttps://gamek.vn/\thttps://gamek.vn/trang-chu.rss\tTrang chủ\thttps://gamek.vn/trang-chu.rss\tMMO\thttps://gamek.vn/game-online.rss\tThị trường\thttps://gamek.vn/thi-truong.rss\tPC Console\thttps://gamek.vn/pc-console.rss\tEsport\thttps://gamek.vn/esport.rss\tMobile\thttps://gamek.vn/mobile-social.rss\tGaming Gear\thttps://gamek.vn/gaming-gear.rss\tManga Film\thttps://gamek.vn/manga-film.rss",
        "DOMESTIC\tCông Thương\thttps://congthuong.vn/\thttps://congthuong.vn/\tTrang chủ\thttps://congthuong.vn/rss/trang-chu.rss\tThời sự\thttps://congthuong.vn/rss/thoi-su.rss\tHội nhập - Quốc tế\thttps://congthuong.vn/rss/hoi-nhap-quoc-te.rss\tCông nghiệp\thttps://congthuong.vn/rss/cong-nghiep.rss\tThương mại\thttps://congthuong.vn/rss/thuong-mai.rss\tDoanh nghiệp - Doanh nhân\thttps://congthuong.vn/rss/doanh-nghiep-doanh-nhan.rss\tThị trường\thttps://congthuong.vn/rss/thi-truong.rss\tTài chính\thttps://congthuong.vn/rss/tai-chinh.rss\tVăn hóa - Giải trí\thttps://congthuong.vn/rss/van-hoa-giai-tri.rss",
        "DOMESTIC\tBáo Lâm Đồng\thttps://baolamdong.vn/\thttps://baolamdong.vn/rss/trang-chu\tTrang chủ\thttps://baolamdong.vn/rss/trang-chu\tChính trị\thttps://baolamdong.vn/rss/chinh-tri\tBảo vệ nền tảng tư tưởng\thttps://baolamdong.vn/rss/chinh-tri/bao-ve-nen-tang-tu-tuong\tHọc và làm theo Bác Hồ\thttps://baolamdong.vn/rss/chinh-tri/hoc-va-lam-theo-bac-ho\tXây dựng Đảng\thttps://baolamdong.vn/rss/chinh-tri/xay-dung-dang\tĐoàn đại biểu Quốc hội - HĐND\thttps://baolamdong.vn/rss/chinh-tri/doan-dai-bieu-quoc-hoi-hdnd\tThông tin đối ngoại\thttps://baolamdong.vn/rss/chinh-tri/thong-tin-doi-ngoai\tNghị quyết và cuộc sống\thttps://baolamdong.vn/rss/chinh-tri/nghi-quyet-va-cuoc-song\tThời sự\thttps://baolamdong.vn/rss/thoi-su",
        "DOMESTIC\tTạp chí Một Thế Giới\thttps://1thegioi.vn/\thttps://1thegioi.vn/rss/trang-chu\tTrang chủ\thttps://1thegioi.vn/rss/trang-chu\tThời sự\thttps://1thegioi.vn/rss/thoi-su\tVasti\thttps://1thegioi.vn/rss/thoi-su/vasti\tHỏi - Đáp\thttps://1thegioi.vn/rss/thoi-su/hoi-dap\tĐảng Cộng sản Việt Nam - Đại hội XIV\thttps://1thegioi.vn/rss/thoi-su/dang-cong-san-viet-nam-dai-hoi-xiv\tNhịp đập công nghệ\thttps://1thegioi.vn/rss/nhip-dap-cong-nghe\tY học\thttps://1thegioi.vn/rss/nhip-dap-cong-nghe/y-hoc\tCông nghệ quân sự\thttps://1thegioi.vn/rss/nhip-dap-cong-nghe/cong-nghe-quan-su\tCông nghệ xanh\thttps://1thegioi.vn/rss/nhip-dap-cong-nghe/cong-nghe-xanh",
        "DOMESTIC\tTạp chí Kinh Doanh\thttps://vnbusiness.vn/\thttps://vnbusiness.vn/rss/feed.rss\thttps://vnbusiness.vn/rss/feed.rss\thttps://vnbusiness.vn/rss/feed.rss\thttps://vnbusiness.vn/rss/thoi-su.rss\thttps://vnbusiness.vn/rss/thoi-su.rss\thttps://vnbusiness.vn/rss/viet-nam.rss\thttps://vnbusiness.vn/rss/viet-nam.rss\thttps://vnbusiness.vn/rss/the-gioi.rss\thttps://vnbusiness.vn/rss/the-gioi.rss\thttps://vnbusiness.vn/rss/dia-phuong.rss\thttps://vnbusiness.vn/rss/dia-phuong.rss\thttps://vnbusiness.vn/rss/tai-chinh.rss\thttps://vnbusiness.vn/rss/tai-chinh.rss\thttps://vnbusiness.vn/rss/ngan-hang.rss\thttps://vnbusiness.vn/rss/ngan-hang.rss\thttps://vnbusiness.vn/rss/tien-te.rss\thttps://vnbusiness.vn/rss/tien-te.rss",
        "DOMESTIC\tĐời sống Việt Nam\thttps://doisongvietnam.vn/\thttps://doisongvietnam.vn/rss/trang-chu.rss\thttps://doisongvietnam.vn/rss/trang-chu.rss\thttps://doisongvietnam.vn/rss/trang-chu.rss\thttps://doisongvietnam.vn/rss/xa-hoi.rss\thttps://doisongvietnam.vn/rss/xa-hoi.rss\thttps://doisongvietnam.vn/rss/giao-duc.rss\thttps://doisongvietnam.vn/rss/giao-duc.rss\thttps://doisongvietnam.vn/rss/thoi-su-xa-hoi.rss\thttps://doisongvietnam.vn/rss/thoi-su-xa-hoi.rss\thttps://doisongvietnam.vn/rss/y-te.rss\thttps://doisongvietnam.vn/rss/y-te.rss\thttps://doisongvietnam.vn/rss/giao-thong.rss\thttps://doisongvietnam.vn/rss/giao-thong.rss\thttps://doisongvietnam.vn/rss/doi-song-net.rss\thttps://doisongvietnam.vn/rss/doi-song-net.rss\thttps://doisongvietnam.vn/rss/bao-mang.rss\thttps://doisongvietnam.vn/rss/bao-mang.rss",
        "DOMESTIC\tBáo Nghệ An\thttps://baonghean.vn/\thttps://baonghean.vn/rss/trang-chu\tTin mới nhất\thttps://baonghean.vn/rss/trang-chu",
        "DOMESTIC\tBáo Công Lý\thttps://congly.vn/\thttps://congly.vn/rss/trang-chu\tTin mới nhất\thttps://congly.vn/rss/trang-chu",
        "DOMESTIC\tVietnamNet\thttps://vietnamnet.vn/\thttps://vietnamnet.vn/",
        "DOMESTIC\tTạp chí Công dân và Khuyến học\thttps://congdankhuyenhoc.vn/\thttps://congdankhuyenhoc.vn/rss/home.rss\tTin mới nhất\thttps://congdankhuyenhoc.vn/rss/home.rss",
        "DOMESTIC\tVOV\thttps://vov.vn/\thttps://vov.vn/rss/chinh-tri.rss\tChính trị\thttps://vov.vn/rss/chinh-tri.rss\tXã hội\thttps://vov.vn/rss/xa-hoi.rss\tThế giới\thttps://vov.vn/rss/the-gioi.rss\tKinh tế\thttps://vov.vn/rss/kinh-te.rss\tThể thao\thttps://vov.vn/rss/the-thao.rss\tPháp luật\thttps://vov.vn/rss/phap-luat.rss\tQuận sự - Quốc phòng\thttps://vov.vn/rss/quan-su-quoc-phong.rss\tSức khỏe\thttps://vov.vn/rss/suc-khoe.rss",
        "DOMESTIC\tVTC News\thttps://vtcnews.vn/\thttps://vtcnews.vn/rss/trang-chu.rss\tThế giới\thttps://vtcnews.vn/rss/the-gioi.rss\tThời sự\thttps://vtcnews.vn/rss/thoi-su.rss\tKinh tế\thttps://vtcnews.vn/rss/kinh-te.rss\tThể thao\thttps://vtcnews.vn/rss/the-thao.rss",
        "DOMESTIC\tBáo Xây dựng\thttps://baoxaydung.vn/\thttps://baoxaydung.vn/rss/home.rss\tThời sự\thttps://baoxaydung.vn/rss/thoi-su.rss\tGiao thông\thttps://baoxaydung.vn/rss/giao-thong.rss\tXây dựng\thttps://baoxaydung.vn/rss/xay-dung.rss\tKinh tế\thttps://baoxaydung.vn/rss/kinh-te.rss\tPháp luật\thttps://baoxaydung.vn/rss/phap-luat.rss",
    };
}
