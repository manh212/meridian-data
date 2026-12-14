package com.ngocnhi.meridian;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** XSKT RSS: one item per date, one [station] block per draw (one shared table in the North).
 * Do not use pubDate: on the Northern feed that is the feed build time, even for past draws. */
final class LotteryResults {
    private static final Pattern ITEM = Pattern.compile("(?is)<item>(.*?)</item>");
    private static final Pattern LINK = Pattern.compile("(?i)<link>\\s*https://xskt\\.com\\.vn/(xsm[bnt])/ngay-(\\d{1,2})-(\\d{1,2})-(\\d{4})/?\\s*</link>");
    private static final Pattern BODY = Pattern.compile("(?is)<description>(.*?)</description>");
    private static final Pattern NAME = Pattern.compile("\\[([\\p{L}\\p{M} .'-]{1,50})\\]");
    private static final Pattern ROW = Pattern.compile("(ĐB|[1-8])\\s*:\\s*(.+)");
    private static final String[] CODES = {"xsmb", "xsmn", "xsmt"};
    private static final int[][] WIDTH = {{5,5,5,5,4,4,3,2}, {6,5,5,5,5,4,4,3,2}};
    private static final int[][] COUNT = {{1,1,2,6,4,6,3,4}, {1,1,1,2,7,1,3,1,1}};

    static final class Draw {
        final String date;
        final Map<String, String[]> stations = new LinkedHashMap<>();
        Draw(String date) { this.date = date; }
    }

    final int region;
    final List<Draw> draws = new ArrayList<>();
    private LotteryResults(int region) { this.region = region; }

    private static SimpleDateFormat format() {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        f.setLenient(false);
        return f;
    }

    static String today() { return format().format(new Date()); }

    static LotteryResults parse(int region, String rss) throws Exception {
        if (region < 0 || region >= CODES.length || rss == null || rss.length() > 131072
                || !rss.contains("<channel>") || !rss.contains("</channel>") || !rss.contains("</rss>"))
            throw new IllegalArgumentException();
        SimpleDateFormat f = format();
        Map<Date, Draw> days = new java.util.TreeMap<>(Collections.reverseOrder());
        Matcher item = ITEM.matcher(rss);
        while (item.find()) {
            Matcher link = LINK.matcher(item.group(1)), body = BODY.matcher(item.group(1));
            if (!link.find() || !CODES[region].equals(link.group(1)) || !body.find()) throw new IllegalArgumentException();
            Date day = f.parse(link.group(2) + "/" + link.group(3) + "/" + link.group(4));
            if (day.after(new Date()) || days.size() >= 31) throw new IllegalArgumentException();
            Draw draw = new Draw(f.format(day));
            if (days.put(day, draw) != null) throw new IllegalArgumentException();
            String data = body.group(1).replace("<![CDATA[", "").replace("]]>", "")
                    .replaceAll("(?i)<br\\s*/?>", "\n").replace("&nbsp;", " ").replace('\u00a0',' ').trim();
            // XSKT also emits "7: 7548: 94": 754 is prize 7, 94 is prize 8.
            if (region != 0) data = data.replaceAll("(?m)^(\\s*7:\\s*\\d{3})8:", "$1\n8:");
            String[] values = null;
            if (region == 0) draw.stations.put("Miền Bắc", values = new String[8]);
            for (String raw : data.split("[\\r\\n]+")) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                Matcher name = NAME.matcher(line), prize = ROW.matcher(line);
                if (name.matches() && region != 0) {
                    String station = name.group(1).trim();
                    if (station.isEmpty() || draw.stations.size() >= 8
                            || draw.stations.put(station, values = new String[9]) != null)
                        throw new IllegalArgumentException();
                } else if (values != null && prize.matches()) {
                    int rank = "ĐB".equals(prize.group(1)) ? 0 : Integer.parseInt(prize.group(1));
                    int table = region == 0 ? 0 : 1;
                    if (rank >= values.length || values[rank] != null) throw new IllegalArgumentException();
                    String[] numbers = prize.group(2).split("\\s*-\\s*", -1);
                    if (numbers.length != COUNT[table][rank]) throw new IllegalArgumentException();
                    for (String n : numbers) if (n.length() != WIDTH[table][rank] || !n.matches("[0-9]+"))
                        throw new IllegalArgumentException();
                    values[rank] = prize.group(2);
                } else throw new IllegalArgumentException();
            }
            if (draw.stations.isEmpty()) throw new IllegalArgumentException();
            for (String[] row : draw.stations.values())
                for (String n : row) if (n == null) throw new IllegalArgumentException();
        }
        if (days.isEmpty() && rss.contains("<item")) throw new IllegalArgumentException();
        LotteryResults result = new LotteryResults(region);
        result.draws.addAll(days.values());
        return result;
    }

    String regionName() { return OnlineExtraFetchers.LOTTERY_FEEDS[region][0]; }

    String summary() {
        String prefix = "Xổ số " + regionName() + ". ";
        if (draws.isEmpty()) return prefix + "Nguồn chưa có kết quả. Hãy làm mới sau.";
        Draw latest = draws.get(0);
        return prefix + "Ngày " + latest.date + ". " + (region == 0 ? "Chạm đúp để xem các giải."
                : latest.stations.size() + " đài. Chạm đúp để chọn đài.");
    }

    static String spoken(String numbers) {
        return numbers.replaceAll("(?<=\\d)(?=\\d)", " ").replaceAll("\\s*-\\s*", ", ");
    }
}
