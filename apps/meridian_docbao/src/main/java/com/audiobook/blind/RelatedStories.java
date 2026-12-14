package com.audiobook.blind;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.parser.Parser;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Matching is local. Network input is a bounded list of public publisher feeds,
 * never an article URL, query, title, document, paragraph or user history. */
final class RelatedStories {
    static final String LABEL = "Các bài báo cũng nói về chủ đề này";
    private static final Set<String> STOP = new HashSet<>(Arrays.asList((
            "va voi cho cua tai duoc den da se trong tren theo nhung cac mot vi sao sau nay them khi " +
            "hay ve tu dang nhieu co la qua de cung bi ngay vua nhu tren moi nhat " +
            "the for from with are this that more over into has about have had and but why how " +
            "after amid will can not was were say says what where new latest news").split(" ")));
    private static final Set<String> GENERIC = new HashSet<>(Arrays.asList(
            "viet nam","ha noi","thanh pho","ho chi","chi minh","tp hcm","thu tuong","chinh phu",
            "chu tich","quoc hoi","tong thong","nguoi dan","chuyen gia","the gioi","kinh te",
            "thi truong","quoc gia","ty dong","ti dong","doanh nghiep","du kien","ho tro","du an","dau tu","de xuat","giai quyet","trung quoc","han quoc","nhat ban","thai lan","phu nu","nguoi phu","thanh nien","thi cong","hoat dong","quan trong","rao chan","khong gian","gian mang","tang cuong","thong tin","an ninh","bao cao","cong ty","cong an","xa hoi","new york","united states"));
    private static final Pattern ARTICLE_ID = Pattern.compile("[-/](?:post)?([0-9]{6,})(?:\\.html?|\\.tpo|\\.vn)$");
    private static final Pattern NUMERIC = Pattern.compile("[0-9]+");

    static String key(String url) {
        String link = DocumentRequest.link(url);
        if (link.isEmpty()) return "";
        URI uri = URI.create(link).normalize();
        String host = Net.host(link), path = uri.getRawPath().replaceFirst("/+$", "");
        if (path.toLowerCase(Locale.ROOT).matches(".*\\.(pdf|docx?|txt|epub)$")) return "";
        if (host.matches("vnexpress\\.net|tuoitre\\.vn|dantri\\.com\\.vn|thanhnien\\.vn|tienphong\\.vn")) {
            Matcher id = ARTICLE_ID.matcher(path);
            if (id.find()) return host + "/#" + id.group(1);
        }
        List<String> parameters = new ArrayList<>();
        if (uri.getRawQuery() != null) for (String part : uri.getRawQuery().split("&")) {
            if (!part.isEmpty() && !part.matches("(?i)(utm_[^=]*|fbclid|gclid|ref_src|mc_cid|mc_eid)=.*"))
                parameters.add(part);
        }
        Collections.sort(parameters);
        return host + path + (parameters.isEmpty() ? "" : "?" + String.join("&",parameters));
    }

    private static final class Terms {
        final Set<String> words = new HashSet<>(), pairs = new HashSet<>();
        Terms(String normalized) {
            String last = "";
            for (String word : normalized.split(" ")) {
                if (word.length() < 2 || STOP.contains(word) || NUMERIC.matcher(word).matches()) {
                    last = "";
                    continue;
                }
                words.add(word);
                String pair = last + " " + word;
                if (!last.isEmpty() && !GENERIC.contains(pair)) pairs.add(pair);
                last = word;
            }
        }
    }

    private static int overlap(Set<String> a, Set<String> b) {
        int n = 0;
        for (String s : a) if (b.contains(s)) n++;
        return n;
    }

    private static Terms intro(Feed.Story s) {
        String text = s.summary == null ? "" : s.summary;
        return new Terms(Catalog.normal(text.substring(0,Math.min(text.length(),220))));
    }

    private static int score(Terms target, Terms lead, Feed.Story candidate, String normalized) {
        Terms other = new Terms(normalized);
        int common = overlap(target.words,other.words);
        if (common < 2) return 0;
        int phrases = overlap(target.pairs,other.pairs);
        int shorter = Math.min(target.words.size(), other.words.size());
        boolean supported = common >= 4 && phrases >= 2;
        if (!supported && phrases >= 1) {
            // Two-word headlines need a specific phrase, not just a country, office or broad beat.
            if (target.words.size() == 2) {
                for (String pair : target.pairs) if (other.pairs.contains(pair)
                        && pair.length() >= 8) supported = true;
            } else if (common >= 3 && common * 5 >= shorter * 3) {
                supported = true;
            } else if (common >= 3) {
                // A feed description must add a second independent phrase. Repeating
                // the same place or person's title in the summary adds no evidence.
                Set<String> anchors = new HashSet<>(target.pairs);
                anchors.retainAll(other.pairs);
                Set<String> more = new HashSet<>(target.pairs);
                more.retainAll(intro(candidate).pairs);
                Set<String> reverse = new HashSet<>(lead.pairs);
                reverse.retainAll(other.pairs);
                more.addAll(reverse);
                more.removeAll(anchors);
                supported = !more.isEmpty();
            }
        }
        if (!supported && common >= 4 && common * 4 >= shorter * 3)
            supported = overlap(target.pairs,intro(candidate).pairs) + overlap(lead.pairs,other.pairs) > 0;
        return supported ? phrases * 8 + common * 3 + common * 10 / Math.max(target.words.size(), other.words.size()) : 0;
    }

    static boolean enough(String title) {
        return title != null && new Terms(Catalog.normal(title)).words.size() >= 2;
    }

    static List<Feed.Story> match(Feed.Story target, List<Feed.Story> pool) {
        List<Feed.Story> out = new ArrayList<>();
        if (target == null || !enough(target.title) || pool == null) return out;
        String original = key(target.url), name = Catalog.normal(target.title);
        if (original.isEmpty()) return out;
        Terms words = new Terms(name), lead = intro(target);
        Map<Feed.Story,Integer> scores = new HashMap<>();
        Set<String> urls = new HashSet<>(), titles = new HashSet<>();
        urls.add(original);
        for (Feed.Story story : pool) {
            if (story == null || story.title == null || story.english != target.english) continue;
            String url = key(story.url);
            if (url.isEmpty() || urls.contains(url)) continue;
            String title = Catalog.normal(story.title);
            if (title.equals(name) && target.source != null && target.source.equalsIgnoreCase(story.source)) continue;
            int score = score(words,lead,story,title);
            if (score == 0 || !titles.add(title)) continue;
            scores.put(story,score);
            urls.add(url);
            out.add(story);
        }
        Collections.sort(out, (a,b) -> {
            int diff = Integer.compare(scores.get(b),scores.get(a));
            return diff != 0 ? diff : Long.compare(b.time,a.time);
        });
        return new ArrayList<>(out.subList(0,Math.min(20,out.size())));
    }

    interface Reader { String read(String url) throws IOException; }
    Reader reader = RelatedStories::download;
    private static String download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(3200);
            c.setReadTimeout(4500);
            c.setRequestProperty("Accept","application/rss+xml, application/atom+xml, text/xml, application/xml");
            if (c.getResponseCode() != 200) throw new IOException();
            return Net.decode(Net.read(c.getInputStream()), c.getContentType());
        } finally { c.disconnect(); }
    }

    static List<Feed.Story> parse(String xml, String source, boolean english, String url) throws IOException {
        if (xml == null || xml.isEmpty()) throw new IOException();
        Document d = Jsoup.parse(xml, "", Parser.xmlParser());
        // Jsoup repairs incomplete XML. A clipped response must not count as a valid empty feed.
        if (d.children().size() != 1) throw new IOException();
        String root = d.children().first().tagName().toLowerCase(Locale.ROOT);
        if (!("rss".equals(root) || "feed".equals(root) || "rdf:rdf".equals(root))
                || !xml.toLowerCase(Locale.ROOT).contains("</" + root + ">")
                || ("rss".equals(root) && d.selectFirst("rss > channel") == null)) throw new IOException();
        if (d.select("item, entry").isEmpty()) {
            if (d.selectFirst("channel > title, feed > title") == null) throw new IOException();
            return Collections.emptyList(); // valid but currently empty feed
        }
        List<Feed.Story> stories = Feed.parse(xml, source, english, url);
        List<Feed.Story> usable = new ArrayList<>();
        for (Feed.Story s : stories) if (!key(s.url).isEmpty()) usable.add(s);
        if (usable.isEmpty()) throw new IOException();
        return usable;
    }

    static Map<String,String> channels(Feed.Story story) {
        Map<String,String> feeds = new LinkedHashMap<>();
        if (story.english) {
            feeds.put("BBC News (Anh)", "https://feeds.bbci.co.uk/news/rss.xml");
            feeds.put("CBS News (Mỹ)", "https://www.cbsnews.com/latest/rss/main");
            feeds.put("ABC News (Mỹ)", "https://abcnews.go.com/abcnews/topstories");
        } else {
            feeds.put("Dân trí", "https://dantri.com.vn/rss/home.rss");
            feeds.put("Tuổi Trẻ", "https://tuoitre.vn/home.rss");
            feeds.put("Thanh Niên", "https://thanhnien.vn/rss/home.rss");
        }
        // At most one extra publisher chosen from the app's fixed catalog.
        for (Catalog.Source src : Catalog.ALL) {
            if (src.english() != story.english || src.topics.isEmpty() || !src.name.equals(story.source)) continue;
            String url = src.topics.get(0).url;
            if (url.startsWith("https://") && !url.contains("baomoi.com/") && !feeds.containsValue(url))
                feeds.putIfAbsent(src.name, url);
            break;
        }
        return feeds;
    }

    static final class Outcome {
        List<Feed.Story> rows = Collections.emptyList();
        int ok, unavailable, invalid;
        String message() {
            int n = rows.size();
            String text = n > 0 ? "Tìm thấy " + n + " bài cùng chủ đề."
                    : ok > 0 ? "Chưa tìm thấy bài phù hợp trong các nguồn đã kiểm tra."
                    : "Chưa kiểm tra được tin mới. Không có bài phù hợp trong danh sách đã tải.";
            if (ok > 0) text += " Đã kiểm tra " + ok + " nguồn tin gần đây.";
            if (unavailable > 0) text += " Không tải được " + unavailable + " nguồn.";
            if (invalid > 0) text += " Không đọc được danh sách của " + invalid + " nguồn.";
            return text;
        }
    }

    private static final class Batch {
        final List<Feed.Story> rows;
        final boolean invalid;
        final long then = System.currentTimeMillis();
        Batch(List<Feed.Story> rows, boolean invalid) { this.rows = rows; this.invalid = invalid; }
    }
    private final Map<String,Batch> cache = new LinkedHashMap<String,Batch>(8,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,Batch> eldest) { return size() > 8; }
    };

    private Batch read(String source, String url, boolean en, boolean force) {
        synchronized (cache) {
            Batch batch = cache.get(url);
            if (!force && batch != null && System.currentTimeMillis() >= batch.then
                    && System.currentTimeMillis()-batch.then < 180000L) return batch;
        }
        String xml;
        try { xml = reader.read(url); }
        catch (Exception offline) { return new Batch(null,false); }
        try {
            return new Batch(parse(xml, source, en, url),false);
        } catch (Exception invalid) { return new Batch(null,true); }
    }

    Outcome find(Feed.Story story, List<Feed.Story> loaded, ExecutorService feeds, boolean force)
            throws InterruptedException {
        Map<String,String> sources = channels(story);
        List<Callable<Batch>> tasks = new ArrayList<>();
        for (Map.Entry<String,String> entry : sources.entrySet())
            tasks.add(() -> read(entry.getKey(),entry.getValue(),story.english,force));
        Outcome result = new Outcome();
        List<Feed.Story> all = new ArrayList<>(loaded);
        Map<String,Batch> completed = new HashMap<>();
        Iterator<String> urls = sources.values().iterator();
        for (Future<Batch> f : feeds.invokeAll(tasks, 9, TimeUnit.SECONDS)) {
            String url = urls.next();
            try {
                Batch b = f.get();
                if (b.invalid) result.invalid++;
                else if (b.rows == null) result.unavailable++;
                else { result.ok++; all.addAll(b.rows); completed.put(url,b); }
            } catch (CancellationException | ExecutionException unavailable) { result.unavailable++; }
        }
        if (Thread.interrupted()) throw new InterruptedException();
        result.rows = Hot.related(story, all);
        // Only the coordinating task may publish completed batches. A slow feed can
        // finish long after its dialog was dismissed or the network deadline expired.
        synchronized (cache) {
            if (Thread.interrupted()) throw new InterruptedException();
            cache.putAll(completed);
        }
        return result;
    }
}
