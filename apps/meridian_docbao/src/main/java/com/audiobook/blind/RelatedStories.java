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
            String title = Catalog.normal(story.title);
            if (title.equals(name) && target.source != null && target.source.equalsIgnoreCase(story.source)) continue;
            int score = score(words,lead,story,title);
            if (score == 0) continue;
            String url = key(story.url);
            if (url.isEmpty() || urls.contains(url) || !titles.add(title)) continue;
            scores.put(story,score);
            urls.add(url);
            out.add(story);
        }
        Collections.sort(out, (a,b) -> {
            int diff = Integer.compare(scores.get(b),scores.get(a));
            return diff != 0 ? diff : Long.compare(b.time,a.time);
        });
        // Keep one publisher's many sections from occupying the first page.
        // Preserve score order within each publisher and within each pass.
        Map<String,Integer> byHost = new HashMap<>();
        Map<Feed.Story,Integer> round = new HashMap<>();
        for (Feed.Story row : out) {
            String host = Net.host(row.url);
            int index = byHost.getOrDefault(host,0);
            byHost.put(host,index+1);
            round.put(row,index);
        }
        Collections.sort(out, (a,b) -> Integer.compare(round.get(a),round.get(b)));
        return out;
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
            byte[] raw = Net.read(c.getInputStream());
            // Most Android connections decompress transparently. Some publishers
            // also send gzip without the encoding header.
            if (raw.length >= 2 && raw[0] == 0x1f && raw[1] == (byte) 0x8b)
                raw = Net.read(new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(raw)));
            return Net.decode(raw, c.getContentType());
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

    /** Use the user's selected section, never an inferred query made from the article. */
    static Catalog.Common section(Catalog.Topic category) {
        if (category != null) for (Catalog.Common c : Catalog.Common.values())
            if (c != Catalog.Common.LATEST && c.names.matcher(Catalog.normal(category.name)).find()) return c;
        return Catalog.Common.LATEST;
    }

    private static String direct(String url) {
        return url.equals("https://tuoitre.vn/rss/tin-moi-nhat.rss") ? "https://tuoitre.vn/home.rss" : url;
    }

    private static final class Channel {
        final String source, url, host;
        final boolean english;
        Channel(Catalog.Source s, String url) {
            this.source = s.name;
            this.url = direct(url);
            this.host = Net.host(this.url);
            this.english = s.english();
        }
    }

    /** All catalog sections are eligible locally. On the wire, one feed per
     * publisher first, then complementary headlines for the selected section.
     * Never request unrelated sections or an HTML aggregator. */
    private static final class Plan {
        final Map<String,Channel> catalog = new LinkedHashMap<>();
        final List<Channel> order = new ArrayList<>();
        int total;
        Plan(Feed.Story target, Catalog.Common section) {
            Map<String,Channel> first = new LinkedHashMap<>(), extra = new LinkedHashMap<>();
            for (Catalog.Source s : Catalog.ALL) {
                if (s.english() != target.english || s.topics.isEmpty()) continue;
                for (Catalog.Topic t : s.topics) {
                    Channel c = new Channel(s,t.url);
                    if (c.url.startsWith("https://") && !c.host.isEmpty() && !c.host.equals("baomoi.com"))
                        catalog.putIfAbsent(c.url,c);
                }
            }
            for (int pass = 0; pass < 2; pass++) for (Catalog.Source s : Catalog.ALL) {
                if (s.english() != target.english || s.topics.isEmpty() || (pass == 0) != s.name.equals(target.source)) continue;
                Channel headlines = catalog.get(direct(s.topics.get(0).url));
                Channel chosen = catalog.get(direct(section.feed(s)));
                if (chosen != null) add(first,extra,chosen);
                if (headlines != null) add(first,extra,headlines);
            }
            total = first.size();
            order.addAll(first.values());
            order.addAll(extra.values());
        }
        private static void add(Map<String,Channel> first, Map<String,Channel> extra, Channel c) {
            Channel primary = first.putIfAbsent(c.host,c);
            if (primary != null && !primary.url.equals(c.url)) extra.putIfAbsent(c.url,c);
        }
    }

    static final class Outcome {
        final List<Feed.Story> rows;
        final int ok, unavailable, invalid, total, remaining;
        Outcome(Search s) {
            rows = new ArrayList<>(s.rows);
            ok = s.checked.size();
            unavailable = s.unavailable;
            invalid = s.invalid;
            total = s.total;
            remaining = s.todo.size();
        }
        String message() {
            int n = rows.size();
            String text = n > 0 ? "Tìm thấy " + n + " bài cùng chủ đề."
                    : ok > 0 ? "Chưa tìm thấy bài phù hợp."
                    : "Chưa kiểm tra được tin mới. Không có bài phù hợp trong danh sách đã tải.";
            text += " " + ok + "/" + total + " nguồn đã kiểm tra.";
            if (unavailable > 0) text += " Không tải được " + unavailable + " kênh.";
            if (invalid > 0) text += " Không đọc được danh sách của " + invalid + " kênh.";
            if (remaining > 0) text += " Còn " + remaining + " kênh.";
            return text;
        }
    }

    private static final class Batch {
        final List<Feed.Story> rows;
        final boolean invalid;
        final long then = System.nanoTime();
        Batch(List<Feed.Story> rows, boolean invalid) { this.rows = rows; this.invalid = invalid; }
        boolean fresh() {
            return System.nanoTime() - then < TimeUnit.SECONDS.toNanos(rows == null ? 25 : 180);
        }
    }

    private final Map<String,Batch> cache = new LinkedHashMap<String,Batch>(160,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,Batch> eldest) { return size() > 160; }
    };

    private synchronized Batch cached(String url) {
        Batch batch = cache.get(url);
        return batch != null && batch.fresh() ? batch : null;
    }

    private synchronized void remember(String url, Batch batch) {
        if (batch.rows != null && batch.rows.size() > 100)
            batch = new Batch(new ArrayList<>(batch.rows.subList(0,100)),false);
        cache.put(url,batch);
    }

    void rememberHome(String url, List<Feed.Story> rows) {
        if (!rows.isEmpty() && !Net.host(url).equals("baomoi.com")) remember(direct(url),new Batch(rows,false));
    }

    private Batch read(Channel c, boolean force) {
        Batch hit = force ? null : cached(c.url); // Home can finish while queued.
        if (hit != null) return hit;
        String xml;
        try { xml = reader.read(c.url); }
        catch (Exception offline) { return new Batch(null,false); }
        try { return new Batch(parse(xml, c.source, c.english, c.url),false); }
        catch (Exception invalid) { return new Batch(null,true); }
    }

    interface Update { void show(Outcome result); }
    static final int PARALLEL = 4;
    static final int MAX_REQUESTS = 88;
    static final long BUDGET_MS = 16000L;

    /** One dialog, one coordinator. Only completed jobs update this session.
     * Append instead of re-sorting already focused rows under TalkBack. */
    final class Search {
        final Feed.Story target;
        final boolean force;
        final int total;
        final List<Channel> todo = new ArrayList<>();
        final Set<String> checked = new HashSet<>(), urls = new HashSet<>(), titles = new HashSet<>();
        final List<Feed.Story> rows = new ArrayList<>();
        int unavailable, invalid;

        Search(Feed.Story target, Catalog.Common section, boolean force) {
            this.target = target;
            this.force = force;
            Plan plan = new Plan(target,section);
            total = plan.total;
            Set<String> used = new HashSet<>();
            if (force) for (Channel c : plan.order) plan.catalog.remove(c.url);
            for (Channel c : plan.catalog.values()) {
                Batch b = cached(c.url);
                if (b != null && b.rows != null) {
                    accept(c,b);
                    used.add(c.url);
                }
            }
            for (Channel c : plan.order) if (!used.contains(c.url)) todo.add(c);
        }

        void local(List<Feed.Story> pool) {
            for (Feed.Story item : match(target,pool)) {
                String u = key(item.url), t = Catalog.normal(item.title);
                if (urls.contains(u) || titles.contains(t)) continue;
                urls.add(u);
                titles.add(t);
                rows.add(item);
            }
        }

        private void accept(Channel c, Batch b) {
            if (b.invalid) invalid++;
            else if (b.rows == null) unavailable++;
            else {
                checked.add(c.host);
                local(b.rows);
            }
        }

        Outcome next(ExecutorService feeds, int limit, long millis, Update progress) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
            long last = 0;
            int rendered = 0, submitted = 0;
            CompletionService<Batch> queue = new ExecutorCompletionService<>(feeds);
            Map<Future<Batch>,Channel> active = new LinkedHashMap<>();
            Set<String> busy = new HashSet<>();
            try {
                while (true) {
                    if (Thread.interrupted()) throw new InterruptedException();
                    long now = System.nanoTime();
                    if (now >= deadline) break;
                    if (progress != null && rendered < rows.size() &&
                            (rendered == 0 || now-last >= TimeUnit.MILLISECONDS.toNanos(550))) {
                        progress.show(new Outcome(this));
                        last = now;
                        rendered = rows.size();
                    }
                    for (Iterator<Channel> it = todo.iterator(); it.hasNext() &&
                            active.size() < PARALLEL && submitted < limit;) {
                        Channel c = it.next();
                        if (!busy.add(c.host)) continue;
                        it.remove();
                        active.put(queue.submit(() -> read(c,force)),c);
                        submitted++;
                    }
                    if (active.isEmpty()) break;
                    Future<Batch> done = queue.poll(deadline-System.nanoTime(),TimeUnit.NANOSECONDS);
                    if (done == null) break;
                    Channel c = active.remove(done);
                    busy.remove(c.host);
                    Batch b;
                    try { b = done.get(); }
                    catch (CancellationException | ExecutionException failed) { b = new Batch(null,false); }
                    if (Thread.interrupted()) throw new InterruptedException();
                    // A cache hit must not renew its own expiry.
                    if (b != cached(c.url)) remember(c.url,b);
                    accept(c,b);
                }
                return finish(active);
            } finally {
                for (Future<Batch> f : active.keySet()) f.cancel(true);
            }
        }

        private Outcome finish(Map<Future<Batch>,Channel> active) {
            // Don't count an unfinished or queued feed as checked. Continue with
            // untouched ones first, retry interrupted work at the tail.
            todo.addAll(active.values());
            return new Outcome(this);
        }
    }
}
