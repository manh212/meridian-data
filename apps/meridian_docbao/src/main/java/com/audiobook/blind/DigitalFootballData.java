package com.audiobook.blind;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import java.io.IOException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

final class DigitalFootballData {
    static final String MOBILE = "https://m.flashscore.vn";
    static final String WEB = "https://www.flashscore.vn";
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Pattern MATCH_LINK = Pattern.compile("^/trandau/([A-Za-z0-9]{8})/(?:\\?.*)?$");
    private static final Pattern TABLE_LINK = Pattern.compile("^/bang-xep-hang/[A-Za-z0-9]{8}/[A-Za-z0-9]{8}/$");
    private static final Pattern SCORE = Pattern.compile("(\\d{1,3})\\s*[-:–]\\s*(\\d{1,3})");
    private static final Pattern CLOCK = Pattern.compile("(\\d{1,3})(?:\\+(\\d{0,2}))?['’]");
    static final int SCHEDULE = 0, LIVE = 1, RESULTS = 2, TABLE = 3;

    static LocalDate today() { return LocalDate.now(ZONE); }

    static final class Match {
        final String id, league, table, home, away, status, time, score;
        final LocalDate date;
        final int phase;

        Match(String id, String league, String table, String home, String away, String status,
              String time, String score, LocalDate date, int phase) {
            this.id = id;
            this.league = league;
            this.table = table;
            this.home = home;
            this.away = away;
            this.status = status;
            this.time = time;
            this.score = score;
            this.date = date;
            this.phase = phase;
        }

        String teams() { return home + " gặp " + away; }
        String spokenScore() {
            Matcher result = SCORE.matcher(score);
            if (!result.matches()) return teams() + ". Chưa có tỷ số.";
            return home + " " + result.group(1) + ", " + away + " " + result.group(2) + ".";
        }
        String label(boolean withDate) { return label(withDate, " "); }

        String label(boolean withDate, String separator) {
            String first = phase == SCHEDULE && !time.isEmpty() ? "Giờ thi đấu " + time : status;
            List<String> lines = new ArrayList<>();
            if (!first.isEmpty()) lines.add(first + ".");
            lines.add(teams() + ".");
            if (SCORE.matcher(score).matches()) lines.add("Tỷ số " + score.replace(':', '–') + ".");
            if (!league.isEmpty()) lines.add("Giải đấu " + league + ".");
            if (withDate) lines.add("Ngày " + date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")) + ".");
            return String.join(separator, lines);
        }
    }

    static Document fetch(String url) throws IOException {
        return Jsoup.connect(url).userAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
                .header("Accept-Language", "vi-VN,vi;q=0.9").header("Cache-Control", "no-cache").timeout(9000).maxBodySize(4 * 1024 * 1024).get();
    }

    static List<Match> board(LocalDate date, int feed) throws IOException {
        long offset = ChronoUnit.DAYS.between(today(), date);
        if (offset < -7 || offset > 7) throw new IOException("Ngày nằm ngoài lịch công khai.");
        return parseBoard(fetch(MOBILE + "/?d=" + offset + "&s=" + feed), date);
    }

    static List<Match> parseBoard(Document doc, LocalDate date) throws IOException {
        Element root = doc.getElementById("score-data");
        Element heading = doc.selectFirst("h2");
        if (root == null || heading == null || !heading.text().startsWith("Bóng đá"))
            throw new IOException("Flashscore chưa trả về bảng bóng đá.");
        Map<String, Match> rows = new LinkedHashMap<>();
        List<Node> line = new ArrayList<>();
        String league = "", table = "";
        for (Node node : root.childNodes()) {
            if (node instanceof Element && ((Element) node).tagName().equals("h4")) {
                add(rows, line, league, table, date);
                Element title = ((Element) node).clone();
                Element link = title.selectFirst("a[href]");
                String path = link == null ? "" : link.attr("href");
                table = TABLE_LINK.matcher(path).matches() ? path : "";
                title.select("a").remove();
                league = title.text();
            } else if (node instanceof Element && ((Element) node).tagName().equals("br")) {
                add(rows, line, league, table, date);
            } else {
                line.add(node);
            }
        }
        add(rows, line, league, table, date);
        return new ArrayList<>(rows.values());
    }

    private static void add(Map<String, Match> rows, List<Node> line, String league, String table, LocalDate date) {
        Element row = new Element("div");
        for (Node node : line) row.appendChild(node.clone());
        line.clear();
        Element link = row.selectFirst("a[href]");
        Element statusNode = row.selectFirst("span");
        if (link == null || statusNode == null || league.isEmpty()) return;
        Matcher id = MATCH_LINK.matcher(link.attr("href"));
        if (!id.matches()) return;
        String flag = statusNode.select(".status").text();
        statusNode.select(".status").remove();
        String marker = statusNode.text();
        String score = link.text().trim();
        int phase = link.hasClass("live") ? LIVE : link.hasClass("sched") ? SCHEDULE : link.hasClass("fin") ? RESULTS : -1;
        if (phase == SCHEDULE && !flag.isEmpty()) phase = -1;
        String phaseText = phase == LIVE ? vietnamese(marker)
                : phase == RESULTS ? "Đã kết thúc" : phase == SCHEDULE ? "Chưa bắt đầu" : vietnamese(flag);
        row.select("span,a,img").remove();
        String[] teams = row.text().split(" - ", 2);
        if (teams.length != 2 || teams[0].isEmpty() || teams[1].isEmpty()) return;
        rows.putIfAbsent(id.group(1), new Match(id.group(1), league, table, teams[0], teams[1], phaseText,
                marker.matches("(?:[01]\\d|2[0-3]):[0-5]\\d") ? marker : "",
                SCORE.matcher(score).matches() && phase != SCHEDULE ? score : "", date, phase));
    }

    static boolean remaining(Match match, ZonedDateTime now) {
        if (match.phase != SCHEDULE || match.date.isBefore(now.toLocalDate())) return false;
        if (match.date.isAfter(now.toLocalDate())) return true;
        return !match.time.isEmpty() && !LocalTime.parse(match.time).isBefore(now.toLocalTime());
    }

    static String fold(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]+", " ").trim();
    }

    static String teamKey(String text) {
        String name = fold(text).replaceFirst("^(?:clb|fc|cau lac bo) ", "").replaceFirst(" (?:fc|cf)$", "");
        java.util.regex.Matcher age = Pattern.compile("^u ?([0-9]{2}) (.+)$").matcher(name);
        if (age.matches()) name = age.group(2) + " u" + age.group(1);
        else name = name.replaceFirst(" u ([0-9]{2})$", " u$1");
        switch (name) {
            case "thep xanh nam dinh": return "nam dinh";
            case "the cong viettel": case "the cong": return "viettel";
            case "cahn": return "cong an ha noi";
            case "hagl": return "hoang anh gia lai";
            case "real": case "real ma drid": return "real madrid";
            case "barca": return "barcelona";
            case "bayern": case "bayern munich": case "bayern munchen": return "bayern munich";
            case "manchester utd": case "man utd": case "man united": case "mu": return "manchester united";
            case "man city": case "mc": return "manchester city";
            case "psg": case "paris saint germain": return "paris sg";
            default: return name;
        }
    }

    static String vietnamese(String label) {
        String value = label.trim().replace("’", "'");
        Matcher minute = CLOCK.matcher(value);
        if (minute.matches()) {
            String added = minute.group(2);
            return "Phút " + minute.group(1) + (added == null ? "" : added.isEmpty() ? ", đang bù giờ" : ", bù giờ " + added + " phút");
        }
        switch (value.toLowerCase(Locale.ROOT)) {
            case "ht": case "half time": case "half-time": case "giải lao": return "Nghỉ giữa hiệp";
            case "ft": case "finished": case "full time": case "kết thúc": return "Đã kết thúc";
            case "aet": case "after extra time": return "Kết thúc sau hiệp phụ";
            case "pen": case "after penalties": return "Kết thúc sau luân lưu";
            case "et": case "extra time": return "Hiệp phụ";
            case "penalties": return "Luân lưu";
            case "postponed": return "Hoãn";
            case "cancelled": return "Đã hủy";
            case "var": return "Kiểm tra bằng video";
            case "xg": case "expected goals": case "expected goals (xg)": return "Bàn thắng kỳ vọng";
            case "ball possession": return "Kiểm soát bóng";
            case "total shots": return "Tổng số cú sút";
            case "shots on target": return "Sút trúng đích";
            case "corner kicks": return "Phạt góc";
            case "yellow cards": return "Thẻ vàng";
            case "red cards": return "Thẻ đỏ";
            case "goalkeeper saves": return "Số pha cứu thua";
            case "expected goals on target (xgot)": case "xgot": return "Bàn thắng kỳ vọng từ các cú sút trúng đích";
            case "expected assists (xa)": case "xa": return "Kiến tạo kỳ vọng";
            case "shots off target": case "shots off goal": return "Sút chệch khung thành";
            case "blocked shots": return "Cú sút bị chặn";
            case "shots inside the box": return "Cú sút trong vòng cấm";
            case "shots outside the box": return "Cú sút ngoài vòng cấm";
            case "hit the woodwork": return "Sút trúng khung gỗ";
            case "big chances": return "Cơ hội ghi bàn rõ rệt";
            case "big chances missed": return "Cơ hội ghi bàn rõ rệt bị bỏ lỡ";
            case "offsides": return "Việt vị";
            case "fouls": return "Phạm lỗi";
            case "free kicks": return "Đá phạt";
            case "throw-ins": case "throw ins": return "Ném biên";
            case "goal kicks": return "Phát bóng lên";
            case "passes": case "total passes": return "Tổng số đường chuyền";
            case "accurate passes": return "Đường chuyền chính xác";
            case "pass accuracy": return "Tỷ lệ chuyền chính xác";
            case "key passes": return "Đường chuyền tạo cơ hội";
            case "crosses": return "Tạt bóng";
            case "long balls": return "Đường chuyền dài";
            case "touches in opposition box": return "Chạm bóng trong vòng cấm đối phương";
            case "successful dribbles": case "dribbles": return "Rê bóng thành công";
            case "tackles": return "Tắc bóng";
            case "interceptions": return "Cắt bóng";
            case "clearances": return "Phá bóng";
            case "recoveries": return "Thu hồi bóng";
            case "duels won": return "Tranh chấp thắng";
            case "aerial duels won": return "Không chiến thắng";
            case "attacks": return "Đợt tấn công";
            case "dangerous attacks": return "Đợt tấn công nguy hiểm";
            case "first half": case "1st half": return "Hiệp một";
            case "second half": case "2nd half": return "Hiệp hai";
            case "starting lineups": case "starting line-ups": return "Đội hình xuất phát";
            case "substitutes": return "Cầu thủ dự bị";
            case "coaches": return "Huấn luyện viên";
            default: return value.replaceAll("(?i)\\bxG\\b", "bàn thắng kỳ vọng");
        }
    }

    static String matchUrl(String id) { return MOBILE + "/trandau/" + id + "/"; }

    static final class Detail {
        final Match match;
        final LinkedHashMap<String, String> tabs = new LinkedHashMap<>();
        final String header;
        final String desktop;
        Detail(Match match, String header, String desktop) {
            this.match = match;
            this.header = header;
            this.desktop = desktop;
        }
    }

    static Detail detail(Match row) throws IOException {
        Document doc = matchPage(row.id, "");
        Element body = doc.getElementById("detail-tab-content");
        Element main = doc.getElementById("main");
        if (body == null || main == null || main.selectFirst("h3") == null)
            throw new IOException("Chưa tải được chi tiết trận đấu.");
        String desktop = WEB + "/trandau/" + row.id + "/";
        for (Element link : doc.select("a[href]")) {
            String url = link.attr("abs:href");
            if (url.startsWith(WEB + "/trandau/") && (url.contains(row.id) || link.text().contains("Flashscore"))) {
                desktop = url;
                break;
            }
        }
        Detail detail = new Detail(row, row.spokenScore() + " " + row.league + ". " + row.status + ".", desktop);
        detail.tabs.put("Diễn biến", "");
        for (Element link : doc.select("#detail-tabs a[href]")) {
            String href = link.attr("href");
            if (!href.startsWith("/trandau/" + row.id + "/")) continue;
            Matcher tab = Pattern.compile("[?&]t=([a-z-]+)").matcher(href);
            if (!tab.find()) continue;
            String key = tab.group(1);
            switch (key) {
                case "thong-ke": detail.tabs.put("Thống kê", key); break;
                case "doi-hinh": detail.tabs.put("Đội hình", key); break;
                case "bang-xep-hang": detail.tabs.put("Bảng xếp hạng", key); break;
                case "doi-dau": detail.tabs.put("Đối đầu", key); break;
                case "binh-luan-truc-tiep": detail.tabs.put("Tường thuật", key); break;
                default: break;
            }
        }
        return detail;
    }

    private static Document matchPage(String id, String tab) throws IOException {
        if (!id.matches("[A-Za-z0-9]{8}") || !tab.matches("[a-z-]*")) throw new IOException("Mã trận không hợp lệ.");
        Document doc = fetch(matchUrl(id) + "?s=1" + (tab.isEmpty() ? "" : "&t=" + tab));
        Element canonical = doc.selectFirst("link[rel=canonical]");
        if (canonical == null || !canonical.attr("abs:href").equals(matchUrl(id)))
            throw new IOException("Nguồn trả về sai mã trận.");
        return doc;
    }

    static List<String> section(Match row, String tab) throws IOException {
        Element body = matchPage(row.id, tab).getElementById("detail-tab-content");
        if (body == null) throw new IOException("Nguồn chưa trả về nội dung này.");
        List<String> lines = new ArrayList<>();
        if (tab.isEmpty()) {
            Map<String, String> teamNames = new HashMap<>();
            Matcher shortNames = Pattern.compile("^(\\S+) \\d+[-:]\\d+ (\\S+) ").matcher(body.ownerDocument().title());
            if (shortNames.find()) {
                teamNames.put(shortNames.group(1), row.home);
                teamNames.put(shortNames.group(2), row.away);
            }
            for (Element e : body.select("h4,.incident")) {
                if (e.tagName().equals("h4")) {
                    lines.add(vietnamese(e.text()));
                    continue;
                }
                String time = vietnamese(e.select(".time").text());
                Element icon = e.selectFirst(".icon");
                Set<String> classes = icon == null ? Collections.emptySet() : icon.classNames();
                String type = classes.contains("ball") ? "Bàn thắng"
                        : classes.contains("substitution") ? "Thay người"
                        : classes.contains("yr-card") ? "Thẻ vàng thứ hai, thẻ đỏ"
                        : classes.contains("y-card") ? "Thẻ vàng" : classes.contains("r-card") ? "Thẻ đỏ"
                        : classes.contains("own-goal") ? "Phản lưới nhà" : "Diễn biến";
                Element text = e.clone();
                text.select(".time,.icon").remove();
                String person = text.text().replace("()", "");
                for (Map.Entry<String, String> name : teamNames.entrySet())
                    person = person.replace("[" + name.getKey() + "]", ", " + name.getValue());
                person = person.replaceAll("\\[[A-Z]{2,5}\\]", "").trim();
                lines.add((time.isEmpty() ? "" : time + ". ") + type + ". " + vietnamese(person));
            }
        } else if (tab.equals("thong-ke")) {
            for (Element e : body.select("[data-testid=wcl-statistics]")) {
                if (e.childrenSize() == 0 || e.child(0).childrenSize() != 3) continue;
                Element c = e.child(0);
                String name = vietnamese(c.child(1).text());
                String first = c.child(0).text(), second = c.child(2).text();
                if (name.isEmpty() || first.isEmpty() || second.isEmpty()) continue;
                String metric = name.toLowerCase(Locale.ROOT);
                lines.add(name + ". " + row.home + " " + first + " " + metric
                        + ". " + row.away + " " + second + " " + metric + ".");
            }
        } else if (tab.equals("bang-xep-hang")) {
            lines.addAll(standingRows(body));
        } else {
            for (Element e : body.select("h4,tr,p")) {
                if (e.tagName().equals("tr")) {
                    List<String> cells = new ArrayList<>();
                    for (Element cell : e.select("td")) if (!cell.text().isEmpty()) cells.add(cell.text());
                    if (!cells.isEmpty()) lines.add(vietnamese(String.join(", ", cells).replace("(G)", "(thủ môn)")));
                } else if (!e.text().trim().isEmpty()) lines.add(vietnamese(e.text()));
            }
        }
        return lines;
    }

    static Map<String, String> trackingStats(Match match, Set<String> enabled) throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        String score = match.spokenScore();
        if (!match.score.isEmpty()) values.put("0:score", "Tỷ số. " + score);
        if (!match.status.isEmpty()) values.put("1:state", match.status + ".");
        boolean events = enabled.stream().anyMatch(key -> key.matches("[2-5]"));
        boolean stats = enabled.stream().anyMatch(FootballTracking::requiresStats);
        if (events) {
            try {
                List<String> incidents = section(match, "");
                for (String group : Arrays.asList("2", "3", "4", "5"))
                    if (enabled.contains(group)) values.put(group + ":baseline", "available");
                for (String row : incidents) {
                    String label = fold(row);
                    String group = label.contains("the vang thu hai") ? (enabled.contains("4") ? "4" : "3")
                            : label.contains("the do") ? "4" : label.contains("the vang") ? "3"
                            : label.contains("thay nguoi") ? "5"
                            : label.contains("ban thang") || label.contains("phan luoi nha") ? "2" : "";
                    if (!group.isEmpty() && enabled.contains(group)) values.put(group + ":event:" + label, row);
                }
            } catch (IOException ignored) { }
        }
        if (stats) {
            try {
                Map<String, String> sections = new LinkedHashMap<>();
                for (String row : section(match, "thong-ke")) {
                    int split = row.indexOf(". ");
                    if (split <= 0) continue;
                    String name = row.substring(0, split);
                    String group = FootballTracking.category(name);
                    if (enabled.contains(group))
                        sections.putIfAbsent(group + ":" + fold(name), row);
                }
                for (String group : Arrays.asList("3", "4")) {
                    if (sections.keySet().stream().anyMatch(key -> key.startsWith(group + ":")))
                        values.keySet().removeIf(key -> key.startsWith(group + ":event:"));
                }
                values.putAll(sections);
            } catch (IOException ignored) { }
        }
        values.entrySet().removeIf(item -> !enabled.contains(item.getKey().split(":", 2)[0]));
        return values;
    }

    static List<String> standings(String path) throws IOException {
        if (!TABLE_LINK.matcher(path).matches()) throw new IOException("Nguồn chưa có bảng xếp hạng cho giải này.");
        List<String> rows = standingRows(fetch(MOBILE + path));
        if (rows.isEmpty()) throw new IOException("Chưa tải được bảng xếp hạng của giải.");
        return rows;
    }

    private static List<String> standingRows(Element root) {
        List<String> lines = new ArrayList<>();
        for (Element e : root.select("table.standings tbody tr")) {
            List<String> c = e.select("td").eachText();
            if (c.size() < 8 || !c.get(0).matches("\\d+\\.?")) continue;
            String goals = c.get(6);
            Matcher pair = SCORE.matcher(goals);
            if (pair.matches()) goals = "hiệu số " + (Integer.parseInt(pair.group(1)) - Integer.parseInt(pair.group(2)));
            else goals = "hiệu số " + goals;
            lines.add("Hạng " + c.get(0).replace(".", "") + ", " + c.get(1) + ". " + c.get(7)
                    + " điểm, " + c.get(2) + " trận, " + c.get(3) + " thắng, " + c.get(4) + " hòa, " + c.get(5)
                    + " thua, " + goals + ".");
        }
        return lines;
    }

    static List<String> vpfScorers(Document doc) {
        List<String> rows = new ArrayList<>();
        for (Element table : doc.select("table")) {
            if (!fold(table.select("th").text()).contains("cau thu doi bong ban thang")) continue;
            for (Element tr : table.select("tr")) {
                List<String> cells = new ArrayList<>();
                for (Element td : tr.select("td"))
                    if (!td.text().isEmpty()) cells.add(td.text());
                if (cells.size() < 4 || !cells.get(0).matches("\\d+\\.?") || !cells.get(3).matches("\\d+")) continue;
                rows.add("Hạng " + cells.get(0).replace(".", "") + ", " + cells.get(1) + ", "
                        + cells.get(2) + ", " + cells.get(3) + " bàn thắng.");
            }
        }
        return rows;
    }
}
