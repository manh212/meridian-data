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
import java.text.DecimalFormat;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ tải dữ liệu trực tuyến (dùng nguồn Báo Mới __NEXT_DATA__ JSON, CafeF, lichcupdien,
 * VnExpress RSS, XSKT RSS, ESPN, Wikipedia VN và Overpass API) cho Meridian Launcher.
 */
final class OnlineExtraFetchers {

    private static final String UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36";
    private static final String UA_WIKI =
            "MeridianLauncher/1.3 (https://github.com/manh212/meridian-data; Android)";

    private static final String BAOMOI_FUEL = "https://baomoi.com/tien-ich-gia-xang-dau.epi";
    private static final String BAOMOI_HOROSCOPE = "https://baomoi.com/tien-ich-tu-vi-cung-hoang-dao.epi";
    private static final String BAOMOI_STOCKS = "https://baomoi.com/tien-ich-gia-chung-khoan.epi";
    private static final String BAOMOI_TV = "https://baomoi.com/tien-ich-lich-truyen-hinh.epi";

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
        return getText(urlStr, UA_MOBILE);
    }

    static String getText(String urlStr, String userAgent) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(16000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", userAgent);
        conn.setRequestProperty("Accept", "text/html,application/json,application/xml;q=0.9,*/*;q=0.8");
        conn.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.7");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) != -1) {
                    if (sb.length() + n > 6 * 1024 * 1024) break;
                    sb.append(buf, 0, n);
                }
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
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", UA_WIKI);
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

    static JSONObject getBaoMoiContent(String url) throws Exception {
        String html = getText(url, UA_MOBILE);
        Matcher m = Pattern.compile("<script[^>]*id=[\"']__NEXT_DATA__[\"'][^>]*>(.*?)</script>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
        if (!m.find()) throw new IllegalStateException("Nguồn Báo Mới chưa trả về dữ liệu có cấu trúc.");
        JSONObject next = new JSONObject(m.group(1));
        JSONObject props = next.optJSONObject("props");
        JSONObject pageProps = props == null ? null : props.optJSONObject("pageProps");
        JSONObject resp = pageProps == null ? null : pageProps.optJSONObject("resp");
        if (resp != null && resp.optInt("err", 0) != 0) {
            throw new IllegalStateException("Nguồn Báo Mới tạm thời chưa sẵn sàng.");
        }
        JSONObject data = resp == null ? null : resp.optJSONObject("data");
        JSONObject content = data == null ? null : data.optJSONObject("content");
        if (content == null) throw new IllegalStateException("Không đọc được nội dung từ Báo Mới.");
        return content;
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

    private static String formatFuelPrice(Object raw) {
        if (raw == null || raw == JSONObject.NULL) return "chưa rõ";
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || "0".equals(s)) return "chưa rõ";
        try {
            double v = Double.parseDouble(s.replace(",", "").replace(".", ""));
            if (v > 0) return new DecimalFormat("#,###").format(Math.round(v)) + " đ";
        } catch (Throwable ignored) {}
        return s;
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
        while (itemM.find() && entries.size() < 8) {
            String clean = stripTags(itemM.group(1));
            if (!clean.isEmpty()) entries.add(clean);
        }
        if (entries.isEmpty()) {
            String plain = stripTags(html);
            Matcher lineM = Pattern.compile("([^.]{10,160}?(?:\\d{1,2}:\\d{2}|từ\\s+\\d{1,2}h)[^.]{10,180}\\.)").matcher(plain);
            while (lineM.find() && entries.size() < 6) {
                String seg = lineM.group(1).trim();
                if (!seg.toLowerCase(Locale.ROOT).contains("cookie")) entries.add(seg);
            }
        }

        if (entries.isEmpty()) {
            String sum = "Lịch cắt điện " + province + ": chưa ghi nhận thông báo cắt điện mới";
            return new FetchResult(sum, sum + "\nNguồn: " + url + "\nTổng đài EVN hỗ trợ 24/7: 1558.");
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
    //  2. GIÁ XĂNG DẦU HÔM NAY (#fuel — Báo Mới __NEXT_DATA__ JSON)
    // =========================================================================

    static FetchResult fetchFuel() throws Exception {
        JSONObject data = getBaoMoiContent(BAOMOI_FUEL);
        String updated = data.optString("lastUpdateTime", "").trim();
        JSONArray rows = data.optJSONArray("entries");
        if (rows == null || rows.length() == 0) {
            throw new IllegalStateException("Bảng giá xăng dầu chưa có dữ liệu.");
        }
        List<String> lines = new ArrayList<>();
        StringBuilder compact = new StringBuilder("Giá xăng dầu: ");
        int compactCount = 0;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String name = row.optString("name", "Nhiên liệu").trim();
            String r1 = formatFuelPrice(row.opt("priceRegionOne"));
            String r2 = formatFuelPrice(row.opt("priceRegionTwo"));
            lines.add(name + " — Vùng 1: " + r1 + " | Vùng 2: " + r2);
            if (compactCount < 3) {
                if (compactCount > 0) compact.append("; ");
                compact.append(name).append(" ").append(r1);
                compactCount++;
            }
        }
        if (lines.isEmpty()) throw new IllegalStateException("Không có dòng giá xăng dầu hợp lệ.");
        StringBuilder det = new StringBuilder("Bảng giá xăng dầu hôm nay");
        if (!updated.isEmpty()) det.append(" (cập nhật ").append(updated).append(")");
        det.append(":\n\n");
        for (String l : lines) det.append("• ").append(l).append("\n");
        return new FetchResult(compact.toString(), det.toString().trim());
    }

    // =========================================================================
    //  3. CHỈ SỐ CHỨNG KHOÁN (#stocks — Báo Mới __NEXT_DATA__ + VNDirect fallback)
    // =========================================================================

    static FetchResult fetchStocks(String watchlistCsv) throws Exception {
        StringBuilder sum = new StringBuilder("Chứng khoán: ");
        StringBuilder det = new StringBuilder("Thị trường chứng khoán Việt Nam:\n\n");
        int ok = 0;

        try {
            JSONObject data = getBaoMoiContent(BAOMOI_STOCKS);
            JSONArray boards = data.optJSONArray("boards");
            if (boards != null) {
                for (int i = 0; i < boards.length() && i < 4; i++) {
                    JSONObject b = boards.optJSONObject(i);
                    if (b == null) continue;
                    String name = b.optString("displayName", "Chỉ số").trim();
                    String idx = b.optString("Index", "").trim();
                    String chg = b.optString("change", "").trim();
                    String pct = b.optString("percentChange", "").trim();
                    if (!idx.isEmpty()) {
                        String line = name + " " + idx + (pct.isEmpty() ? "" : " (" + pct + "%)");
                        if (ok < 2) {
                            if (ok > 0) sum.append(", ");
                            sum.append(line);
                        }
                        det.append("• ").append(name).append(": ").append(idx).append(" điểm");
                        if (!chg.isEmpty()) det.append(" (").append(chg).append(", ").append(pct).append("%)");
                        det.append("\n");
                        ok++;
                    }
                }
            }
            JSONArray entries = data.optJSONArray("entries");
            String watch = (watchlistCsv == null ? "" : watchlistCsv.toUpperCase(Locale.ROOT));
            if (entries != null && entries.length() > 0) {
                det.append("\nMột số mã đáng chú ý:\n");
                int added = 0;
                for (int i = 0; i < entries.length() && added < 8; i++) {
                    JSONObject r = entries.optJSONObject(i);
                    if (r == null) continue;
                    String code = r.optString("code", "").trim();
                    String price = r.optString("price", "").trim();
                    String chg = r.optString("change", "").trim();
                    if (code.isEmpty()) continue;
                    if (!watch.isEmpty() && !watch.contains(code) && added >= 3) continue;
                    det.append("• ").append(code).append(": ").append(price);
                    if (!chg.isEmpty()) det.append(" (").append(chg).append(")");
                    det.append("\n");
                    added++;
                }
            }
        } catch (Throwable ignored) {}

        if (ok == 0) {
            String url = "https://finfo-api.vndirect.com.vn/v4/vnmarket_prices?sort=date&size=6&q=code:VNINDEX,HNX,UPCOM";
            JSONObject root = new JSONObject(getText(url));
            JSONArray data = root.optJSONArray("data");
            if (data != null) {
                for (int i = 0; i < data.length() && i < 3; i++) {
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
        }
        if (ok == 0) throw new IllegalStateException("Chưa lấy được chỉ số chứng khoán.");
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

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(dists.get(a), dists.get(b)));

        if (order.isEmpty()) {
            return new FetchResult("Quanh đây: chưa có địa điểm đặt tên trong bán kính 500 m", "Không tìm thấy địa điểm.");
        }

        StringBuilder sum = new StringBuilder("Quanh đây: ");
        StringBuilder det = new StringBuilder("Địa điểm & trạm xe buýt gần bạn nhất:\n\n");
        for (int i = 0; i < Math.min(3, order.size()); i++) {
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
    //  6. LÃI SUẤT TIẾT KIỆM (#interest — CafeF m/s fallback)
    // =========================================================================

    static FetchResult fetchInterest() throws Exception {
        String[] urls = {
            "https://m.cafef.vn/du-lieu/lai-suat-ngan-hang.chn",
            "https://s.cafef.vn/lai-suat-ngan-hang.chn"
        };
        List<String> rows = new ArrayList<>();
        for (String url : urls) {
            try {
                String html = getText(url);
                Matcher trM = Pattern.compile("(?is)<tr[^>]*>(.*?)</tr>").matcher(html);
                while (trM.find() && rows.size() < 14) {
                    List<String> cells = new ArrayList<>();
                    Matcher tdM = Pattern.compile("(?is)<t[dh][^>]*>(.*?)</t[dh]>").matcher(trM.group(1));
                    while (tdM.find()) {
                        String c = stripTags(tdM.group(1));
                        if (!c.isEmpty()) cells.add(c);
                    }
                    if (cells.size() >= 5) {
                        String bank = cells.get(0);
                        String low = bank.toLowerCase(Locale.ROOT);
                        if (low.contains("ngân hàng") || low.contains("kỳ hạn") || bank.length() < 2) continue;
                        String m6 = cells.size() > 3 ? cells.get(3) : "";
                        String m12 = cells.size() > 5 ? cells.get(5) : cells.get(cells.size() - 1);
                        if (m6.matches(".*\\d.*") || m12.matches(".*\\d.*")) {
                            rows.add(bank + ": 6T " + m6 + "% | 12T " + m12 + "%");
                        }
                    }
                }
                if (rows.size() >= 3) break;
            } catch (Throwable ignored) {}
        }
        if (rows.isEmpty()) throw new IllegalStateException("Chưa tải được bảng lãi suất ngân hàng.");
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
    //  7. TỬ VI 12 CUNG HÔM NAY (#horoscope — Báo Mới __NEXT_DATA__ JSON)
    // =========================================================================

    static final String[][] ZODIAC_SIGNS = {
        {"Bạch Dương", "bach duong"}, {"Kim Ngưu", "kim nguu"}, {"Song Tử", "song tu"},
        {"Cự Giải", "cu giai"}, {"Sư Tử", "su tu"}, {"Xử Nữ", "xu nu"},
        {"Thiên Bình", "thien binh"}, {"Bọ Cạp", "bo cap"}, {"Nhân Mã", "nhan ma"},
        {"Ma Kết", "ma ket"}, {"Bảo Bình", "bao binh"}, {"Song Ngư", "song ngu"}
    };

    static FetchResult fetchHoroscope(int signIndex) throws Exception {
        int idx = Math.max(0, Math.min(ZODIAC_SIGNS.length - 1, signIndex));
        String wantedName = ZODIAC_SIGNS[idx][0];
        String wantedFold = ZODIAC_SIGNS[idx][1];

        JSONObject data = getBaoMoiContent(BAOMOI_HOROSCOPE);
        JSONArray rows = data.optJSONArray("entries");
        if (rows == null || rows.length() == 0) {
            throw new IllegalStateException("Chưa có dữ liệu tử vi 12 cung.");
        }
        String chosenName = wantedName;
        String chosenBody = "";
        StringBuilder allDet = new StringBuilder();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String n = row.optString("name", row.optString("shortName", "")).trim();
            String body = stripTags(row.optString("content", ""));
            if (body.isEmpty()) continue;
            String nf = fold(n);
            boolean match = nf.contains(wantedFold)
                    || (wantedFold.equals("bo cap") && (nf.contains("thien yet") || nf.contains("ho cap")));
            if (match || (chosenBody.isEmpty() && i == idx)) {
                chosenName = n.isEmpty() ? wantedName : n;
                chosenBody = body;
            }
            allDet.append("• ").append(n).append(": ").append(body).append("\n\n");
        }
        if (chosenBody.isEmpty()) {
            JSONObject first = rows.optJSONObject(0);
            chosenName = first != null ? first.optString("name", wantedName) : wantedName;
            chosenBody = first != null ? stripTags(first.optString("content", "")) : "";
        }
        if (chosenBody.isEmpty()) throw new IllegalStateException("Nội dung tử vi hôm nay đang trống.");
        String shortBody = chosenBody.length() > 160 ? chosenBody.substring(0, 157) + "..." : chosenBody;
        String detail = "Tử vi " + chosenName + " hôm nay:\n\n" + chosenBody;
        return new FetchResult("Tử vi " + chosenName + ": " + shortBody, detail);
    }

    // =========================================================================
    //  8. LỊCH TRUYỀN HÌNH (#tv — Báo Mới __NEXT_DATA__ JSON)
    // =========================================================================

    static FetchResult fetchTvSchedule(String channel) throws Exception {
        String wanted = (channel == null || channel.trim().isEmpty()) ? "VTV1" : channel.trim();
        String wantedFold = fold(wanted).replace(" ", "");
        JSONObject index = getBaoMoiContent(BAOMOI_TV);
        JSONArray boards = index.optJSONArray("boards");
        if (boards == null || boards.length() == 0) {
            throw new IllegalStateException("Chưa tải được danh sách kênh truyền hình.");
        }
        String slug = "";
        String displayName = wanted;
        for (int i = 0; i < boards.length(); i++) {
            JSONObject b = boards.optJSONObject(i);
            if (b == null) continue;
            String s = b.optString("shortName", "").trim();
            String d = b.optString("displayName", "").trim();
            if (slug.isEmpty()) { slug = s; displayName = d; }
            if (fold(s).replace(" ", "").equals(wantedFold) || fold(d).replace(" ", "").contains(wantedFold)) {
                slug = s;
                displayName = d.isEmpty() ? wanted : d;
                break;
            }
        }
        String url = BAOMOI_TV.replace("tien-ich-lich-truyen-hinh.epi", "tien-ich-lich-truyen-hinh-" + slug + ".epi");
        JSONObject data = getBaoMoiContent(url);
        JSONObject active = data.optJSONObject("activeBoard");
        JSONArray rows = active != null ? active.optJSONArray("entries") : data.optJSONArray("entries");
        if (rows == null || rows.length() == 0) {
            throw new IllegalStateException("Kênh " + displayName + " chưa có lịch phát sóng.");
        }
        List<String> programs = new ArrayList<>();
        for (int i = 0; i < rows.length() && programs.size() < 20; i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            String time = r.optString("id", "").trim();
            String name = r.optString("name", "").trim();
            if (!name.isEmpty()) programs.add(time.isEmpty() ? name : (time + " - " + name));
        }
        if (programs.isEmpty()) throw new IllegalStateException("Lịch kênh " + displayName + " trống.");
        String sum = "Lịch " + displayName + ": " + programs.get(0) + (programs.size() > 1 ? "; " + programs.get(1) : "");
        StringBuilder det = new StringBuilder("Lịch phát sóng " + displayName + " hôm nay:\n\n");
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
        if (titles.isEmpty()) throw new IllegalStateException("RSS tin tức trống.");
        String sum = "Điểm tin " + catName + ": " + titles.get(0);
        StringBuilder det = new StringBuilder("5 tin nóng (" + catName + "):\n\n");
        for (int i = 0; i < Math.min(5, titles.size()); i++) {
            det.append(i + 1).append(". ").append(titles.get(i)).append("\n\n");
        }
        return new FetchResult(sum, det.toString().trim());
    }

    // =========================================================================
    //  10. TRA CỨU WIKIPEDIA TIẾNG VIỆT (#wiki — chuẩn User-Agent Wikimedia)
    // =========================================================================

    static FetchResult fetchWiki(String query) throws Exception {
        String q = (query == null || query.trim().isEmpty()) ? "Việt Nam" : query.trim();
        String searchUrl = "https://vi.wikipedia.org/w/api.php?action=opensearch&limit=1&namespace=0&format=json&search="
                + URLEncoder.encode(q, "UTF-8");
        JSONArray sr = new JSONArray(getText(searchUrl, UA_WIKI));
        JSONArray titles = sr.optJSONArray(1);
        String bestTitle = (titles != null && titles.length() > 0) ? titles.getString(0) : q;

        String sumUrl = "https://vi.wikipedia.org/api/rest_v1/page/summary/"
                + URLEncoder.encode(bestTitle.replace(' ', '_'), "UTF-8");
        JSONObject obj = new JSONObject(getText(sumUrl, UA_WIKI));
        String title = obj.optString("title", bestTitle);
        String extract = obj.optString("extract", "").trim();
        if (extract.isEmpty()) throw new IllegalStateException("Không có tóm tắt Wikipedia cho từ khóa này.");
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
        if (!itemM.find()) throw new IllegalStateException("Chưa có dữ liệu xổ số.");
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
                        String stDesc = status != null && status.optJSONObject("type") != null
                                ? status.optJSONObject("type").optString("shortDetail", "") : "";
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
