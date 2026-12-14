package vn.docphapluat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;

/**
 * Đọc dữ liệu từ đúng lõi mà app chính thức của Thư Viện Pháp Luật dùng.
 *
 * Địa chỉ lõi (tìm ra trong mã của trang web họ):
 *   https://apimobile.thuvienphapluat.vn/Document/Search            → danh sách kết quả
 *   https://apimobile.thuvienphapluat.vn/Document/GetDocumentDetail → toàn văn một văn bản
 *
 * Cửa này trả dữ liệu công khai, không cần đăng nhập, không cần gói VIP,
 * và không bị lớp chặn Cloudflare như trang web.
 */
final class LawRepository {

    static final String API = "https://apimobile.thuvienphapluat.vn";
    static final String SITE = "https://thuvienphapluat.vn";
    static final String UA = "okhttp/4.12.0";

    private LawRepository() {
    }

    // ---------------------------------------------------------------- models

    static final class Item {
        final String title;
        final String number;
        final String issued;
        final String effect;
        final String url;
        final String lawId;

        Item(String title, String number, String issued, String effect, String url, String lawId) {
            this.title = title == null ? "" : title;
            this.number = number == null ? "" : number;
            this.issued = issued == null ? "" : issued;
            this.effect = effect == null ? "" : effect;
            this.url = url == null ? "" : url;
            this.lawId = lawId == null ? "" : lawId;
        }
    }

    static final class Page {
        final List<Item> items;
        final int total, page;
        final boolean more;

        Page(List<Item> items, int total, int page, boolean more) {
            this.page = page;
            this.more = more;
            this.items = items == null ? new ArrayList<Item>() : items;
            this.total = total;
        }
    }

    static final class Block {
        final String text;
        final boolean heading;

        Block(String text, boolean heading) {
            this.text = text;
            this.heading = heading;
        }
    }

    static final class Doc {
        final String title;
        final String meta;
        final List<Block> blocks;
        final List<Integer> outline;

        Doc(String title, String meta, List<Block> blocks) {
            this.title = title == null ? "" : title;
            this.meta = meta == null ? "" : meta;
            this.blocks = blocks == null ? new ArrayList<Block>() : blocks;
            this.outline = LawReadingText.outline(this.blocks);
        }

        String plainText() {
            StringBuilder sb = new StringBuilder();
            for (Block b : blocks) {
                sb.append(b.text).append('\n');
            }
            return sb.toString().trim();
        }
    }

    // ---------------------------------------------------------------- network

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    private static String http(String url) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            c.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9");
            c.setRequestProperty("Connection", "close");
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("Máy chủ thư viện trả về mã " + code + ".");
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    /** Bỏ thẻ HTML trong tiêu đề (họ bọc từ khoá bằng thẻ). */
    private static String plain(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String s = Jsoup.parse(html).text();
        return s.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    // ---------------------------------------------------------------- search

    // TVPL: 1000 drafts, 3 official letters, 36 TCVN (39 also includes QCVN).
    // Field 17 is Trách nhiệm hình sự, including documents with multiple fields.
    static Page search(String keyword, int page, int type, int field) throws IOException {
        String end = enc(today());
        String host = API + "/Document/Search?type=" + type + "&area=0&match=false&keyword="
                + enc(keyword) + "&field=" + (field == 0 ? "" : Integer.toString(field)) + "&lan=0&page=";
        String dates = "&bday=01/01/1940&eday=" + end
                + "&bdayConHL=01/01/1940&edayConHL=" + end + "&token=&status=-1";
        // Draft pages can contain null placeholders. Skip only a bounded number of
        // pages and keep the source cursor, not the visible row count, for pagination.
        List<Item> drafts = new ArrayList<>();
        for (int next = page; next < page + 3; next++) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy.");
            Page found = parseSearch(http(host + next + dates), next, type, field);
            if (type != 1000) return found;
            drafts.addAll(found.items);
            if (!found.more || drafts.size() >= 5 || (next == page + 2 && !drafts.isEmpty()))
                return new Page(drafts, found.total, next, found.more);
        }
        throw new IOException("Nguồn chưa trả văn bản phù hợp cho mục này.");
    }

    private static String today() {
        java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("MM/dd/yyyy", Locale.US);
        date.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return date.format(new java.util.Date());
    }

    static Page parseSearch(String json, int page, int type, int field) throws IOException {
        if (json == null || json.trim().isEmpty()) {
            throw new IOException("Máy chủ không trả dữ liệu.");
        }
        int cut = json.indexOf('{');
        if (cut < 0) {
            throw new IOException("Dữ liệu trả về không đúng định dạng.");
        }
        JSONObject root;
        try {
            root = new JSONObject(json.substring(cut));
        } catch (Exception e) {
            throw new IOException("Dữ liệu trả về không đúng định dạng.");
        }
        JSONArray arr = root.optJSONArray("Documents");
        if (arr == null) throw new IOException("Nguồn chưa trả danh sách văn bản.");
        int total = root.optInt("TotalItems", 0);
        List<Item> items = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                if (o.isNull("News_Subject")) continue;
                String title = plain(o.optString("News_Subject", ""));
                if (title.isEmpty()) continue;
                if (type == 1000 && !title.toLowerCase(Locale.ROOT).startsWith("dự thảo")) continue;
                if ((type == 3 || type == 36) && o.optInt("LawType_ID") != type) continue;
                if (field != 0 && !o.optString("FieldIDs").contains("[" + field + "]")) continue;
                String rel = o.optString("DocumentUrlTVPL_2", "");
                String abs = o.optString("DocumentUrlTVPL", "");
                String url = "";
                if (!abs.isEmpty()) {
                    url = abs;
                } else if (!rel.isEmpty()) {
                    url = rel.startsWith("http") ? rel : SITE + (rel.startsWith("/") ? rel : "/" + rel);
                }
                String lawId = String.valueOf(o.optInt("LawID", 0));
                if ("0".equals(lawId) || lawId.isEmpty()) {
                    lawId = lawIdFromUrl(url);
                }
                items.add(new Item(title,
                        plain(o.optString("News_Code", "")),
                        plain(o.optString("News_Dates_Date", "")),
                        plain(o.optString("News_EffectDate_Date", "")),
                        url, lawId));
            }
        }
        boolean more = arr.length() > 0 && (total > 0 ? page * 20 < total : arr.length() >= 20);
        if (arr.length() > 0 && items.isEmpty() && type != 1000)
            throw new IOException("Nguồn trả dữ liệu không đúng mục đã chọn.");
        return new Page(items, total, page, more);
    }

    /** Mã văn bản lấy từ địa chỉ (…-716280.aspx). */
    static String lawIdFromUrl(String url) {
        if (url == null) {
            return "";
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("-(\\d{5,})\\.(?:aspx|html)")
                .matcher(url);
        return m.find() ? m.group(1) : "";
    }

    // ---------------------------------------------------------------- detail

    /** Toàn văn một văn bản — cũng chính là cửa app của họ gọi. */
    static Doc detail(Item item) throws IOException {
        if (item.lawId.trim().isEmpty()) {
            throw new IOException("Thiếu mã văn bản.");
        }
        String body = http(API + "/Document/GetDocumentDetail?LawID=" + enc(item.lawId.trim()) + "&language=");
        return parseDetail(body, item);
    }

    static Doc parseDetail(String json, Item item) throws IOException {
        if (json == null || json.trim().isEmpty()) {
            throw new IOException("Máy chủ không trả dữ liệu.");
        }
        int cut = json.indexOf('{');
        if (cut < 0) {
            throw new IOException("Dữ liệu không đúng định dạng.");
        }
        JSONObject root;
        try {
            root = new JSONObject(json.substring(cut));
        } catch (Exception e) {
            throw new IOException("Dữ liệu không đúng định dạng.");
        }
        String content = root.isNull("ContentVN") ? "" : root.optString("ContentVN", "");
        if (content.trim().isEmpty()) {
            content = root.isNull("ContentEN") ? "" : root.optString("ContentEN", "");
        }
        if (content.trim().isEmpty()) {
            // một số văn bản để nội dung trong Document
            JSONObject d0 = root.optJSONObject("Document");
            if (d0 != null && !d0.isNull("ContentVN")) {
                content = d0.optString("ContentVN", "");
            }
        }
        if (content.trim().isEmpty()) {
            throw new IOException("Văn bản này chưa có toàn văn.");
        }

        JSONObject doc = root.optJSONObject("Document");
        String title = doc == null ? "" : plain(doc.optString("News_Subject", ""));
        if (title.isEmpty()) {
            title = item == null ? "Văn bản" : item.title;
        }

        StringBuilder meta = new StringBuilder();
        if (doc != null) {
            addMeta(meta, "Số hiệu", doc.optString("News_Code", ""));
            JSONObject type = doc.optJSONObject("LawType");
            if (type != null) {
                addMeta(meta, "Loại", plain(type.optString("LawType_Name", "")));
            }
            addMeta(meta, "Ban hành", doc.optString("News_Dates_Date", ""));
            addMeta(meta, "Cơ quan", plain(doc.optString("Organ", "")));
            addMeta(meta, "Người ký", plain(doc.optString("Singer", "")));
            addMeta(meta, "Hiệu lực", doc.optString("News_EffectDate_Date", ""));
        }

        List<Block> blocks = new ArrayList<>();
        blocks.add(new Block(title, true));
        if (meta.length() > 0) {
            blocks.add(new Block(meta.toString(), false));
        }
        int firstBodyBlock = blocks.size();
        LawReadingText.appendBody(Jsoup.parse(content).body(), blocks);
        if (blocks.size() == firstBodyBlock) {
            throw new IOException("Không bóc được nội dung văn bản.");
        }
        return new Doc(title, meta.toString(), blocks);
    }

    private static void addMeta(StringBuilder sb, String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        sb.append(label).append(": ").append(value.trim());
    }
}
