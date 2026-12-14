package com.ngocnhi.meridian;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Province-level schedules. Only a known directory slug, never coordinates or search text,
 * is sent to the schedule provider. Legacy province names follow Resolution 202/2025/QH15. */
final class OutageProvince {
    static final String BASE = "https://baohatinh.vn/cong-cu/lich-cat-dien/";
    static final Map<String,String> NAMES = new LinkedHashMap<>();
    private static final Map<String,String> aliases = new LinkedHashMap<>();

    static {
        add("An Giang","Kiên Giang","Phú Quốc","Rạch Giá","Long Xuyên");
        add("Bắc Ninh","Bắc Giang");
        add("Cà Mau","Bạc Liêu");
        add("Cần Thơ","Hậu Giang","Sóc Trăng");
        add("Cao Bằng");
        add("Đà Nẵng","Quảng Nam","Tam Kỳ","Hội An","Danang");
        add("Đắk Lắk","Phú Yên","Buôn Ma Thuột","Tuy Hòa");
        add("Điện Biên","Điện Biên Phủ");
        add("Đồng Nai","Bình Phước","Biên Hòa","Đồng Xoài");
        add("Đồng Tháp","Tiền Giang","Cao Lãnh","Mỹ Tho");
        add("Gia Lai","Bình Định","Quy Nhơn","Pleiku");
        add("Hà Nội","Hanoi","Hà Tây");
        add("Hà Tĩnh");
        add("Hải Phòng","Hải Dương","Haiphong");
        add("Hồ Chí Minh","HCM","TPHCM","Sài Gòn","Bình Dương","Bà Rịa Vũng Tàu","Vũng Tàu","Thủ Dầu Một");
        add("Huế","Thừa Thiên Huế");
        add("Hưng Yên","Thái Bình");
        add("Khánh Hòa","Ninh Thuận","Nha Trang","Phan Rang Tháp Chàm");
        add("Lai Châu");
        add("Lâm Đồng","Đắk Nông","Bình Thuận","Đà Lạt","Phan Thiết","Gia Nghĩa");
        add("Lạng Sơn");
        add("Lào Cai","Yên Bái");
        add("Nghệ An","Vinh","Vinh Nghệ An");
        add("Ninh Bình","Nam Định","Hà Nam","Phủ Lý");
        add("Phú Thọ","Vĩnh Phúc","Hòa Bình","Việt Trì","Vĩnh Yên");
        add("Quảng Ngãi","Kon Tum");
        add("Quảng Ninh","Hạ Long");
        add("Quảng Trị","Quảng Bình","Đông Hà","Đồng Hới");
        add("Sơn La");
        add("Tây Ninh","Long An","Tân An");
        add("Thái Nguyên","Bắc Kạn");
        add("Thanh Hóa");
        add("Tuyên Quang","Hà Giang");
        add("Vĩnh Long","Trà Vinh","Bến Tre");
    }

    private static void add(String name,String... oldNames) {
        String slug = "Huế".equals(name) ? "thua-thien-hue" : fold(name).replace(' ','-');
        NAMES.put(slug,name);
        aliases.put(fold(name),slug);
        for (String old : oldNames) aliases.put(fold(old),slug);
    }

    private static String fold(String s) { return OnlineExtraFetchers.fold(s); }

    // Weather search returns "place, admin1, country"; Geocoder often returns "district, admin".
    // Prefer the administrative area over a district that happens to have a province's name.
    static String resolve(String label) {
        if (label == null) return null;
        String[] parts = label.split(",");
        if (parts.length == 0) return null;
        int end = parts.length-1;
        if (fold(parts[end]).matches("viet nam|vietnam|vn")) end--;
        else if (parts.length >= 3) return null;
        if (end < 0) return null;
        String name = fold(parts[end]).replaceFirst("^(?:thanh pho|tinh|tp) ","")
                .replaceFirst(" (?:province|city|municipality)$","");
        return aliases.get(name);
    }

    static boolean matches(String slug, String foldedQuery) {
        for (Map.Entry<String,String> entry : aliases.entrySet())
            if (entry.getValue().equals(slug) && entry.getKey().contains(foldedQuery)) return true;
        return false;
    }

    static String today() {
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy",Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return fmt.format(new Date());
    }

    static String url(String slug) {
        if (!NAMES.containsKey(slug)) throw new IllegalArgumentException("Tỉnh/thành chưa được hỗ trợ");
        return BASE+slug;
    }

    private static final Pattern TITLE = Pattern.compile("(?is)<h1\\b[^>]*>(.{1,240}?)</h1>");
    private static final Pattern DAY = Pattern.compile("Hôm nay (\\d{2}/\\d{2}/\\d{4})\\s*, (.{1,64}?) (chưa ghi nhận|ghi nhận (\\d+)) lịch cúp điện theo kế hoạch");
    private static final Pattern ENTRY = Pattern.compile(
            "(\\d{2}:\\d{2} ngày \\d{2}/\\d{2}/\\d{4}) → (\\d{2}:\\d{2} ngày \\d{2}/\\d{2}/\\d{4})"
            + " [^<]{0,55}?Khu vực điện lực: (.{1,120}?) Địa điểm: (.{1,600}?)(?= Lý do:| \\d{2}:\\d{2} ngày |$)");

    static OnlineExtraFetchers.FetchResult parse(String slug,String html,String day) {
        String source = url(slug);
        String name = NAMES.get(slug);
        Matcher title = TITLE.matcher(html);
        if (!title.find()) throw new IllegalStateException("Thiếu tên tỉnh");
        String heading = fold(OnlineExtraFetchers.stripTags(title.group(1)));
        if (!heading.matches("lich (cat|cup) dien (?:tinh |tp |thanh pho )?"+fold(name)))
            throw new IllegalStateException("Sai tỉnh");
        String plain = OnlineExtraFetchers.stripTags(html.substring(title.end()));
        Matcher info = DAY.matcher(plain.substring(0,Math.min(plain.length(),1600)));
        if (!info.find() || !day.equals(info.group(1)) || !slug.equals(resolve(info.group(2))))
            throw new IllegalStateException("Lịch không đúng ngày hoặc địa điểm");
        String total = info.group(4);
        String summary = "Lịch cắt điện "+name+" ngày "+day+": "
                + (total == null ? "chưa ghi nhận lịch theo kế hoạch" : total+" lịch theo kế hoạch");
        StringBuilder detail = new StringBuilder(summary);
        Matcher row = ENTRY.matcher(plain);
        int n = 0;
        while (n < 20 && row.find()) {
            if (n == 0) detail.append(".\n\nMột số mục nguồn đã công bố, không phải toàn bộ lịch:");
            detail.append("\n\n").append(++n).append(". ").append(row.group(1)).append(" đến ")
                    .append(row.group(2)).append(". ").append(row.group(3)).append(". ").append(row.group(4));
        }
        if (n == 0 && total != null) detail.append(". Chưa lấy được chi tiết từng khu vực.");
        detail.append("\n\nNguồn: Báo Hà Tĩnh tổng hợp từ các đơn vị điện lực. Xem lịch đầy đủ: ").append(source);
        return new OnlineExtraFetchers.FetchResult(summary,detail.toString());
    }
}
