package com.ngocnhi.meridian;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ tải dữ liệu trực tuyến nhẹ (thuần HttpURLConnection + org.json + Regex)
 * cho nhóm tiện ích mở rộng của Meridian Launcher.
 */
final class OnlineExtraFetchers {

    private static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";

    static final class FetchResult {
        final String summary;
        final String detail;
        FetchResult(String summary, String detail) {
            this.summary = summary;
            this.detail = detail;
        }
    }

    private OnlineExtraFetchers() {}

    // =========================================================================
    //  HTTP & TEXT HELPERS
    // =========================================================================

    static String getText(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(9000);
        conn.setReadTimeout(12000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.8");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    static String postForm(String urlStr, String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(9000);
        conn.setReadTimeout(14000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    static String fold(String value) {
        String s = Normalizer.normalize(value == null ? "" : value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        return s.replaceAll("[^a-z0-9]+", " ").trim();
    }

    static String stripTags(String html) {
        if (html == null) return "";
        String noScript = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ");
        String plain = noScript.replaceAll("<[^>]+>", " ");
        plain = plain.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'");
        return plain.replaceAll("\\s+", " ").trim();
    }

    // =========================================================================
    //  1. LỊCH CẮT ĐIỆN THEO TỈNH/THÀNH (#outage)
    // =========================================================================

    static FetchResult fetchOutages(String province) throws Exception {
        String s = fold(province).replace(' ', '-').replaceFirst("^(tinh|thanh-pho|tp)-", "");
        if (s.equals("ho-chi-minh") || s.equals("hcm") || s.equals("sai-gon")) s = "thanh-pho-ho-chi-minh";
        else if (s.equals("hue")) s = "thua-thien-hue";
        else if (s.isEmpty()) s = "ha-noi";
        String url = "https://lichcupdien.org/lich-cup-dien-" + s;
        String html = getText(url);

        List<String> entries = new ArrayList<>();
        Matcher itemM = Pattern.compile("(?is)<div[^>]*class=\"[^\"]*lcd_item[^\"]*\"[^>]*>(.*?)</div>\\s*</div>").matcher(html);
        if (!itemM.find()) {
            // Fallback: tìm các đoạn có giờ cắt điện "Từ ... đến ..." hoặc "HH:mm"
            String plain = stripTags(html);
            Matcher lineM = Pattern.compile("([^.]{10,160}?(?:\\d{1,2}:\\d{2}|từ\\s+\\d{1,2}h)[^.]{10,180}\\.)").matcher(plain);
            while (lineM.find() && entries.size() < 6) {
                String seg = lineM.group(1).trim();
                if (!seg.toLowerCase(Locale.ROOT).contains("cookie")) entries.add(seg);
            }
        } else {
            itemM.reset();
            while (itemM.find() && entries.size() < 8) {
                String clean = stripTags(itemM.group(1));
                if (!clean.isEmpty()) entries.add(clean);
            }
        }

        if (entries.isEmpty()) {
            String sum = "Lịch cắt điện " + province + ": chưa ghi nhận thông báo cắt điện mới";
            return new FetchResult(sum, sum + "\nNguồn: " + url + "\nTổng đài EVN hỗ trợ 24/7: 1558 (hoặc 19001006 / 19009000).");
        }
        String sum = "Lịch cắt điện " + province + " (" + entries.size() + " mục): " + entries.get(0);
        StringBuilder det = new StringBuilder("Lịch cắt điện " + province + ":\n\n");
        for (int i = 0; i < entries.size(); i++) {
            det.append(i + 1).append(". ").append(entries.get(i)).append("\n\n");
        }
        det.append("Tổng đài EVN: 1558");
        return new FetchResult(sum, det.toString().trim());
    }

    // =========================================================================
    //  2. GIÁ XĂNG DẦU HÔM NAY (#fuel)
    // =========================================================================

    static FetchResult fetchFuel() throws Exception {
        String html = getText("https://webgia.com/gia-xang-dau/petrolimex/");
        List<String> rows = new ArrayList<>();
        Matcher trM = Pattern.compile("(?is)<tr[^>]*>(.*?)</tr>").matcher(html);
        while (trM.find() && rows.size() < 8) {
            String rowHtml = trM.group(1);
            List<String> cells = new ArrayList<>();
            Matcher tdM = Pattern.compile("(?is)<t[dh][^>]*>(.*?)</t[dh]>").matcher(rowHtml);
            while (tdM.find()) {
                String c = stripTags(tdM.group(1));
                if (!c.isEmpty()) cells.add(c);
            }
            if (cells.size() >= 2) {
                String name = cells.get(0);
                if (name.contains("RON") || name.contains("E5") || name.contains("DO") || name.contains("Dầu")) {
                    String price = cells.get(1);
                    String v2 = cells.size() >= 3 ? " (Vùng 2: " + cells.get(2) + ")" : "";
                    rows.add(name + ": " + price + " đ/lít" + v2);
                }
            }
        }
        if (rows.isEmpty()) {
            throw new IllegalStateException("Không đọc được bảng giá xăng dầu");
        }
        StringBuilder compact = new StringBuilder("Giá xăng dầu Petrolimex: ");
        for (int i = 0; i < Math.min(3, rows.size()); i++) {
            if (i > 0) compact.append("; ");
            compact.append(rows.get(i).replace(" (Vùng 2: ", " / V2 "));
        }
        StringBuilder det = new StringBuilder("Bảng giá xăng dầu Petrolimex hôm nay:\n\n");
        for (String r : rows) det.append("• ").append(r).append("\n");
        return new FetchResult(compact.toString(), det.toString().trim());
    }

    // =========================================================================
    //  3. CHỈ SỐ CHỨNG KHOÁN (#stocks)
    // =========================================================================

    static FetchResult fetchStocks(String watchlistCsv) throws Exception {
        // VN-Index + HNX-Index qua API công khai của VNDirect / Yahoo Finance
        StringBuilder sum = new StringBuilder("Chứng khoán: ");
        StringBuilder det = new StringBuilder("Thị trường chứng khoán Việt Nam:\n\n");
        int ok = 0;

        String[] idxSymbols = {"^VNINDEX.VN", "E1VFVN30.VN"};
        String[] idxNames = {"VN-Index", "ETF VN30"};
        try {
            String url = "https://finfo-api.vndirect.com.vn/v4/vnmarket_prices?sort=date&size=10&q=code:VNINDEX,HNX,UPCOM";
            JSONObject root = new JSONObject(getText(url));
            JSONArray data = root.optJSONArray("data");
            if (data != null && data.length() > 0) {
                for (int i = 0; i < data.length() && i < 4; i++) {
                    JSONObject it = data.getJSONObject(i);
                    String code = it.optString("code", "");
                    double close = it.optDouble("close", it.optDouble("index", 0));
                    double pct = it.optDouble("pctChange", 0);
                    if (close > 0) {
                        String line = String.format(Locale.US, "%s %.2f (%+.2f%%)", code, close, pct);
                        if (ok > 0) sum.append(", ");
                        sum.append(line);
                        det.append("• ").append(line).append("\n");
                        ok++;
                    }
                }
            }
        } catch (Throwable ignored) {}

        // Mã theo dõi riêng (mặc định FPT, VNM, VCB)
        String symbols = (watchlistCsv == null || watchlistCsv.trim().isEmpty()) ? "FPT,VNM,VCB" : watchlistCsv.trim().toUpperCase(Locale.ROOT);
        try {
            String url = "https://finfo-api.vndirect.com.vn/v4/stock_prices?sort=date&size=6&q=code:" + URLEncoder.encode(symbols, "UTF-8");
            JSONObject root = new JSONObject(getText(url));
            JSONArray data = root.optJSONArray("data");
            if (data != null) {
                Map<String, String> seen = new LinkedHashMap<>();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject it = data.getJSONObject(i);
                    String code = it.optString("code", "");
                    if (code.isEmpty() || seen.containsKey(code)) continue;
                    double close = it.optDouble("close", 0);
                    double pct = it.optDouble("pctChange", 0);
                    if (close > 0) {
                        String line = String.format(Locale.US, "%s %.2f nghìn đ (%+.2f%%)", code, close, pct);
                        seen.put(code, line);
                        if (ok < 2) {
                            if (ok > 0) sum.append(", ");
                            sum.append(code).append(" ").append(String.format(Locale.US, "%.1f (%+.1f%%)", close, pct));
                            ok++;
                        }
                        det.append("• ").append(line).append("\n");
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (ok == 0) {
            // Fallback Yahoo Finance VN30 ETF
            JSONObject y = new JSONObject(getText("https://query1.finance.yahoo.com/v8/finance/chart/E1VFVN30.VN?interval=1d&range=2d"));
            JSONObject meta = y.getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta");
            double price = meta.optDouble("regularMarketPrice", 0);
            double prev = meta.optDouble("chartPreviousClose", price);
            double pct = prev > 0 ? ((price - prev) / prev) * 100.0 : 0;
            String line = String.format(Locale.US, "VN30 ETF: %,.0f đ (%+.2f%%)", price, pct);
            return new FetchResult(line, line);
        }
        return new FetchResult(sum.toString(), det.toString().trim());
    }

    // =========================================================================
    //  4. ĐỊA ĐIỂM QUANH ĐÂY & TRẠM XE BUÝT GẦN NHẤT (#nearby)
    // =========================================================================

    static FetchResult fetchNearby(double lat, double lon) throws Exception {
        String at = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon);
        String query = "[out:json][timeout:18];("
                + "node(around:650," + at + ")[highway=bus_stop];"
                + "nwr(around:500," + at + ")[name][~\"^(amenity|shop)$\"~\"^(pharmacy|atm|bank|restaurant|cafe|convenience|supermarket|hospital|clinic)$\"];"
                + ");out center 25;";
        String json = postForm("https://overpass-api.de/api/interpreter", "data=" + URLEncoder.encode(query, "UTF-8"));
        JSONArray elements = new JSONObject(json).optJSONArray("elements");
        if (elements == null || elements.length() == 0) {
            return new FetchResult("Quanh đây: chưa tìm thấy trạm xe buýt hay địa điểm nổi bật trong bán kính 500 m",
                    "Chưa có dữ liệu địa điểm trong bán kính 500 m.");
        }

        List<String> lines = new ArrayList<>();
        List<Integer> dists = new ArrayList<>();
        for (int i = 0; i < elements.length(); i++) {
            JSONObject e = elements.getJSONObject(i);
            JSONObject tags = e.optJSONObject("tags");
            if (tags == null) continue;
            double elat = e.has("lat") ? e.optDouble("lat", lat) : e.optJSONObject("center").optDouble("lat", lat);
            double elon = e.has("lon") ? e.optDouble("lon", lon) : e.optJSONObject("center").optDouble("lon", lon);
            int m = (int) Math.round(haversineMeters(lat, lon, elat, elon));
            String name = tags.optString("name", "");
            String type = placeTypeVi(tags);
            if (name.isEmpty() && !type.equals("Trạm xe buýt")) continue;
            String label = name.isEmpty() ? type : (type + " " + name);
            lines.add(label + " (" + m + " m)");
            dists.add(m);
        }

        // Sắp xếp theo khoảng cách tăng dần
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(dists.get(a), dists.get(b)));

        if (order.isEmpty()) {
            return new FetchResult("Quanh đây: chưa có địa điểm đặt tên trong bán kính 500 m", "Không tìm thấy địa điểm.");
        }

        StringBuilder sum = new StringBuilder("Quanh đây: ");
        StringBuilder det = new StringBuilder("Địa điểm & trạm xe buýt gần bạn nhất:\n\n");
        int limitSum = Math.min(3, order.size());
        for (int i = 0; i < limitSum; i++) {
            if (i > 0) sum.append(", ");
            sum.append(lines.get(order.get(i)));
        }
        for (int i = 0; i < Math.min(12, order.size()); i++) {
            det.append("• ").append(lines.get(order.get(i))).append("\n");
        }
        return new FetchResult(sum.toString(), det.toString().trim());
    }

    // =========================================================================
    //  5. NÂNG CẤP ĐỊA CHỈ CHI TIẾT (GIAO LỘ + ĐỊA ĐIỂM XUNG QUANH)
    // =========================================================================

    static String fetchWhereAmIExtra(double lat, double lon) {
        try {
            String at = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon);
            String query = "[out:json][timeout:15];way(around:200," + at + ")[highway][name]->.r;.r out tags geom;"
                    + "nwr(around:120," + at + ")[name][~\"^(amenity|shop|tourism|office)$\"~\".\"];out center tags 12;";
            String json = postForm("https://overpass-api.de/api/interpreter", "data=" + URLEncoder.encode(query, "UTF-8"));
            JSONArray el = new JSONObject(json).optJSONArray("elements");
            if (el == null) return "";

            String nearestRoad = "";
            int bestRoadM = Integer.MAX_VALUE;
            String secondRoad = "";
            int secondM = Integer.MAX_VALUE;
            String nearestPlace = "";
            int bestPlaceM = Integer.MAX_VALUE;

            for (int i = 0; i < el.length(); i++) {
                JSONObject e = el.getJSONObject(i);
                JSONObject t = e.optJSONObject("tags");
                if (t == null) continue;
                String name = t.optString("name", "").trim();
                if (name.isEmpty()) continue;
                JSONArray geom = e.optJSONArray("geometry");
                if (!t.optString("highway").isEmpty() && geom != null && geom.length() > 0) {
                    int minM = Integer.MAX_VALUE;
                    for (int k = 0; k < geom.length(); k++) {
                        JSONObject p = geom.getJSONObject(k);
                        int m = (int) Math.round(haversineMeters(lat, lon, p.optDouble("lat"), p.optDouble("lon")));
                        if (m < minM) minM = m;
                    }
                    if (minM < bestRoadM) {
                        if (!nearestRoad.isEmpty() && !nearestRoad.equals(name)) {
                            secondRoad = nearestRoad;
                            secondM = bestRoadM;
                        }
                        nearestRoad = name;
                        bestRoadM = minM;
                    } else if (!name.equals(nearestRoad) && minM < secondM) {
                        secondRoad = name;
                        secondM = minM;
                    }
                } else if (e.has("lat") || e.has("center")) {
                    double plat = e.has("lat") ? e.optDouble("lat", lat) : e.optJSONObject("center").optDouble("lat", lat);
                    double plon = e.has("lon") ? e.optDouble("lon", lon) : e.optJSONObject("center").optDouble("lon", lon);
                    int m = (int) Math.round(haversineMeters(lat, lon, plat, plon));
                    if (m < bestPlaceM) {
                        bestPlaceM = m;
                        nearestPlace = name + " (" + m + " m)";
                    }
                }
            }

            StringBuilder sb = new StringBuilder();
            if (!secondRoad.isEmpty() && secondM <= 160) {
                sb.append("Gần ngã giao ").append(nearestRoad).append(" – ").append(secondRoad).append(" (cách ").append(secondM).append(" m)");
            }
            if (!nearestPlace.isEmpty()) {
                if (sb.length() > 0) sb.append(". ");
                sb.append("Cạnh ").append(nearestPlace);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    // =========================================================================
    //  6. LÃI SUẤT TIẾT KIỆM (#interest)
    // =========================================================================

    static FetchResult fetchInterest() throws Exception {
        String html = getText("https://webgia.com/lai-suat/");
        List<String> rows = new ArrayList<>();
        Matcher trM = Pattern.compile("(?is)<tr[^>]*>(.*?)</tr>").matcher(html);
        while (trM.find() && rows.size() < 12) {
            List<String> cells = new ArrayList<>();
            Matcher tdM = Pattern.compile("(?is)<t[dh][^>]*>(.*?)</t[dh]>").matcher(trM.group(1));
            while (tdM.find()) {
                String c = stripTags(tdM.group(1));
                if (!c.isEmpty()) cells.add(c);
            }
            if (cells.size() >= 6) {
                String bank = cells.get(0);
                if (bank.toLowerCase(Locale.ROOT).contains("ngân hàng")) continue;
                String m6 = cells.size() > 4 ? cells.get(4) : "";
                String m12 = cells.size() > 6 ? cells.get(6) : cells.get(cells.size() - 1);
                if (!bank.isEmpty() && (m6.matches(".*\\d.*") || m12.matches(".*\\d.*"))) {
                    rows.add(bank + ": 6T " + m6 + "% | 12T " + m12 + "%");
                }
            }
        }
        if (rows.isEmpty()) throw new IllegalStateException("Không đọc được bảng lãi suất");
        StringBuilder sum = new StringBuilder("Lãi suất tiết kiệm: ");
        for (int i = 0; i < Math.min(2, rows.size()); i++) {
            if (i > 0) sum.append("; ");
            sum.append(rows.get(i));
        }
        StringBuilder det = new StringBuilder("Lãi suất tiết kiệm các ngân hàng (%/năm):\n\n");
        for (String r : rows) det.append("• ").append(r).append("\n");
        return new FetchResult(sum.toString(), det.toString().trim());
    }

    // =========================================================================
    //  7. TỬ VI 12 CUNG HÔM NAY (#horoscope)
    // =========================================================================

    static final String[][] ZODIAC_SIGNS = {
        {"Bạch Dương", "bach-duong"}, {"Kim Ngưu", "kim-nguu"}, {"Song Tử", "song-tu"},
        {"Cự Giải", "cu-giai"}, {"Sư Tử", "su-tu"}, {"Xử Nữ", "xu-nu"},
        {"Thiên Bình", "thien-binh"}, {"Bọ Cạp", "bo-cap"}, {"Nhân Mã", "nhan-ma"},
        {"Ma Kết", "ma-ket"}, {"Bảo Bình", "bao-binh"}, {"Song Ngư", "song-ngu"}
    };

    static FetchResult fetchHoroscope(int signIndex) throws Exception {
        int idx = Math.max(0, Math.min(ZODIAC_SIGNS.length - 1, signIndex));
        String name = ZODIAC_SIGNS[idx][0];
        String slug = ZODIAC_SIGNS[idx][1];
        String url = "https://lichngaytot.com/tu-vi-hang-ngay/tu-vi-cung-" + slug + "-hom-nay.html";
        String html = getText(url);
        String plain = stripTags(html);

        Matcher m = Pattern.compile("(?:Tử vi|Tổng quan|Công việc|Tình cảm)[^.]{20,380}\\.").matcher(plain);
        StringBuilder det = new StringBuilder("Tử vi cung " + name + " hôm nay:\n\n");
        String first = "";
        int count = 0;
        while (m.find() && count < 4) {
            String s = m.group().trim();
            if (s.length() > 30) {
                if (first.isEmpty()) first = s;
                det.append("• ").append(s).append("\n\n");
                count++;
            }
        }
        if (first.isEmpty()) {
            first = "Đã sẵn sàng xem tử vi cung " + name + " hôm nay.";
            det.append(first);
        }
        return new FetchResult("Tử vi " + name + ": " + first, det.toString().trim());
    }

    // =========================================================================
    //  8. LỊCH TRUYỀN HÌNH (#tv)
    // =========================================================================

    static FetchResult fetchTvSchedule(String channel) throws Exception {
        String ch = (channel == null || channel.trim().isEmpty()) ? "VTV1" : channel.trim().toUpperCase(Locale.ROOT);
        String slug = ch.toLowerCase(Locale.ROOT);
        String url = "https://vtv.vn/lich-phat-song/" + slug + ".htm";
        String html = getText(url);
        List<String> programs = new ArrayList<>();
        Matcher m = Pattern.compile("(?is)(\\d{1,2}:\\d{2})\\s*</[^>]+>\\s*<[^>]+>\\s*([^<]{3,90})").matcher(html);
        while (m.find() && programs.size() < 16) {
            String time = m.group(1).trim();
            String title = stripTags(m.group(2));
            if (!title.isEmpty()) programs.add(time + " - " + title);
        }
        if (programs.isEmpty()) {
            String plain = stripTags(html);
            Matcher pm = Pattern.compile("(\\d{1,2}:\\d{2}\\s+[^\\d]{4,70})").matcher(plain);
            while (pm.find() && programs.size() < 12) programs.add(pm.group(1).trim());
        }
        if (programs.isEmpty()) {
            return new FetchResult("Lịch " + ch + ": chưa lấy được khung giờ phát sóng", "Chưa lấy được lịch " + ch + ".");
        }
        String sum = "Lịch " + ch + ": " + programs.get(0) + (programs.size() > 1 ? "; " + programs.get(1) : "");
        StringBuilder det = new StringBuilder("Lịch phát sóng " + ch + " hôm nay:\n\n");
        for (String p : programs) det.append("• ").append(p).append("\n");
        return new FetchResult(sum, det.toString().trim());
    }

    // =========================================================================
    //  9. ĐIỂM TIN NHANH TRONG NGÀY (#news_brief - RSS VnExpress)
    // =========================================================================

    static final String[][] NEWS_FEEDS = {
        {"Tin mới nhất", "https://vnexpress.net/rss/tin-moi-nhat.rss"},
        {"Thời sự", "https://vnexpress.net/rss/thoi-su.rss"},
        {"Thế giới", "https://vnexpress.net/rss/the-gioi.rss"},
        {"Kinh doanh", "https://vnexpress.net/rss/kinh-doanh.rss"},
        {"Công nghệ (Số hóa)", "https://vnexpress.net/rss/so-hoa.rss"},
        {"Sức khỏe", "https://vnexpress.net/rss/suc-khoe.rss"},
        {"Đời sống", "https://vnexpress.net/rss/gia-dinh.rss"},
        {"Thể thao", "https://vnexpress.net/rss/the-thao.rss"}
    };

    static FetchResult fetchNewsBrief(int feedIdx) throws Exception {
        int idx = Math.max(0, Math.min(NEWS_FEEDS.length - 1, feedIdx));
        String catName = NEWS_FEEDS[idx][0];
        String xml = getText(NEWS_FEEDS[idx][1]);
        List<String> titles = new ArrayList<>();
        Matcher itemM = Pattern.compile("(?is)<item>(.*?)</item>").matcher(xml);
        while (itemM.find() && titles.size() < 6) {
            String block = itemM.group(1);
            Matcher tm = Pattern.compile("(?is)<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</title>").matcher(block);
            if (tm.find()) {
                String t = stripTags(tm.group(1));
                if (!t.isEmpty()) titles.add(t);
            }
        }
        if (titles.isEmpty()) throw new IllegalStateException("RSS trống");
        String sum = "Điểm tin " + catName + ": " + titles.get(0);
        StringBuilder det = new StringBuilder("5 tin nóng (" + catName + "):\n\n");
        for (int i = 0; i < Math.min(5, titles.size()); i++) {
            det.append(i + 1).append(". ").append(titles.get(i)).append("\n\n");
        }
        return new FetchResult(sum, det.toString().trim());
    }

    // =========================================================================
    //  10. TRA CỨU WIKIPEDIA TIẾNG VIỆT (#wiki)
    // =========================================================================

    static FetchResult fetchWiki(String query) throws Exception {
        String q = (query == null || query.trim().isEmpty()) ? "Việt Nam" : query.trim();
        String searchUrl = "https://vi.wikipedia.org/w/api.php?action=opensearch&limit=1&namespace=0&format=json&search="
                + URLEncoder.encode(q, "UTF-8");
        JSONArray sr = new JSONArray(getText(searchUrl));
        JSONArray titles = sr.optJSONArray(1);
        String bestTitle = (titles != null && titles.length() > 0) ? titles.getString(0) : q;

        String sumUrl = "https://vi.wikipedia.org/api/rest_v1/page/summary/"
                + URLEncoder.encode(bestTitle.replace(' ', '_'), "UTF-8");
        JSONObject obj = new JSONObject(getText(sumUrl));
        String title = obj.optString("title", bestTitle);
        String extract = obj.optString("extract", "").trim();
        if (extract.isEmpty()) throw new IllegalStateException("Không có tóm tắt Wikipedia");
        String shortText = extract.length() > 160 ? extract.substring(0, 157) + "..." : extract;
        return new FetchResult("Wikipedia (" + title + "): " + shortText, title + "\n\n" + extract);
    }

    // =========================================================================
    //  11. KẾT QUẢ XỔ SỐ 3 MIỀN (#lottery - RSS XSKT)
    // =========================================================================

    static final String[][] LOTTERY_FEEDS = {
        {"Miền Bắc", "https://xskt.com.vn/rss-feed/mien-bac-xsmb.rss"},
        {"Miền Nam", "https://xskt.com.vn/rss-feed/mien-nam-xsmn.rss"},
        {"Miền Trung", "https://xskt.com.vn/rss-feed/mien-trung-xsmt.rss"}
    };

    static FetchResult fetchLottery(int regionIdx) throws Exception {
        int idx = Math.max(0, Math.min(LOTTERY_FEEDS.length - 1, regionIdx));
        String region = LOTTERY_FEEDS[idx][0];
        String xml = getText(LOTTERY_FEEDS[idx][1]);
        Matcher itemM = Pattern.compile("(?is)<item>(.*?)</item>").matcher(xml);
        if (!itemM.find()) throw new IllegalStateException("Không có dữ liệu xổ số");
        String block = itemM.group(1);
        String title = "";
        String desc = "";
        Matcher tm = Pattern.compile("(?is)<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</title>").matcher(block);
        if (tm.find()) title = stripTags(tm.group(1));
        Matcher dm = Pattern.compile("(?is)<description>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</description>").matcher(block);
        if (dm.find()) desc = stripTags(dm.group(1));
        String cleanDesc = desc.replaceAll("\\s+", " ").trim();
        String shortDesc = cleanDesc.length() > 140 ? cleanDesc.substring(0, 137) + "..." : cleanDesc;
        String sum = "Xổ số " + region + ": " + title + " — " + shortDesc;
        return new FetchResult(sum, title + "\n\n" + cleanDesc);
    }

    // =========================================================================
    //  12. LỊCH THI ĐẤU & TỶ SỐ BÓNG ĐÁ (#football)
    // =========================================================================

    static FetchResult fetchFootball() throws Exception {
        // Thử ESPN Scoreboard công khai cho Ngoại hạng Anh + Champions League
        String[] leagues = {"eng.1", "uefa.champions"};
        String[] names = {"Ngoại hạng Anh", "Cúp C1"};
        List<String> lines = new ArrayList<>();
        for (int l = 0; l < leagues.length; l++) {
            try {
                String json = getText("https://site.api.espn.com/apis/site/v2/sports/soccer/" + leagues[l] + "/scoreboard");
                JSONArray events = new JSONObject(json).optJSONArray("events");
                if (events == null) continue;
                for (int i = 0; i < events.length() && lines.size() < 8; i++) {
                    JSONObject ev = events.getJSONObject(i);
                    String name = ev.optString("shortName", ev.optString("name", ""));
                    JSONArray comps = ev.optJSONArray("competitions");
                    if (comps != null && comps.length() > 0) {
                        JSONObject c = comps.getJSONObject(0);
                        JSONObject status = c.optJSONObject("status");
                        String stDesc = status != null ? status.optJSONObject("type").optString("shortDetail", "") : "";
                        JSONArray teams = c.optJSONArray("competitors");
                        if (teams != null && teams.length() == 2) {
                            String t1 = teams.getJSONObject(0).getJSONObject("team").optString("shortDisplayName", "");
                            String s1 = teams.getJSONObject(0).optString("score", "0");
                            String t2 = teams.getJSONObject(1).getJSONObject("team").optString("shortDisplayName", "");
                            String s2 = teams.getJSONObject(1).optString("score", "0");
                            lines.add("[" + names[l] + "] " + t1 + " " + s1 + "-" + s2 + " " + t2 + " (" + stDesc + ")");
                            continue;
                        }
                    }
                    if (!name.isEmpty()) lines.add("[" + names[l] + "] " + name);
                }
            } catch (Throwable ignored) {}
        }

        if (lines.isEmpty()) {
            // Fallback RSS Thể thao VnExpress
            FetchResult rss = fetchNewsBrief(7);
            return new FetchResult(rss.summary.replace("Điểm tin Thể thao", "Bóng đá & Thể thao"), rss.detail);
        }
        String sum = "Bóng đá: " + lines.get(0) + (lines.size() > 1 ? "; " + lines.get(1) : "");
        StringBuilder det = new StringBuilder("Lịch thi đấu & Tỷ số bóng đá:\n\n");
        for (String l : lines) det.append("• ").append(l).append("\n");
        return new FetchResult(sum, det.toString().trim());
    }

    // =========================================================================
    //  GEO & PLACE HELPERS
    // =========================================================================

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static String placeTypeVi(JSONObject tags) {
        if ("bus_stop".equals(tags.optString("highway"))) return "Trạm xe buýt";
        String am = tags.optString("amenity", "");
        if ("pharmacy".equals(am)) return "Nhà thuốc";
        if ("atm".equals(am)) return "ATM";
        if ("bank".equals(am)) return "Ngân hàng";
        if ("restaurant".equals(am)) return "Quán ăn";
        if ("cafe".equals(am)) return "Quán cà phê";
        if ("hospital".equals(am) || "clinic".equals(am)) return "Y tế";
        String sh = tags.optString("shop", "");
        if ("convenience".equals(sh)) return "Cửa hàng tiện lợi";
        if ("supermarket".equals(sh)) return "Siêu thị";
        return "Địa điểm";
    }
}
