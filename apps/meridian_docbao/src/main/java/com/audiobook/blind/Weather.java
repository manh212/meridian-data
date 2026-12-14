package com.audiobook.blind;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * Dự báo thời tiết cho lời giới thiệu bản tin (bản 2.3).
 * Số liệu từ Open-Meteo (miễn phí, không cần khóa). Tên nơi đọc theo 34 tỉnh, thành sau sắp xếp năm 2025:
 * lấy tỉnh có trung tâm cũ (63 tỉnh lỵ trước đây) gần vị trí người dùng nhất.
 */
final class Weather {
    private Weather() {}

    /** Tỉnh lỵ cũ → tỉnh, thành mới. Điểm đầu tiên của mỗi tỉnh là trung tâm hiện nay. */
    static final Object[][] PLACES = {
            {"Hà Nội", 21.028, 105.854}, {"Huế", 16.463, 107.590}, {"Lai Châu", 22.396, 103.458}, {"Điện Biên", 21.386, 103.017},
            {"Sơn La", 21.327, 103.914}, {"Lạng Sơn", 21.853, 106.761}, {"Quảng Ninh", 20.951, 107.080}, {"Thanh Hóa", 19.807, 105.776},
            {"Nghệ An", 18.679, 105.681}, {"Hà Tĩnh", 18.343, 105.906}, {"Cao Bằng", 22.666, 106.258},
            {"Tuyên Quang", 21.823, 105.214}, {"Tuyên Quang", 22.823, 104.984},
            {"Lào Cai", 21.722, 104.911}, {"Lào Cai", 22.486, 103.971},
            {"Thái Nguyên", 21.594, 105.848}, {"Thái Nguyên", 22.147, 105.835},
            {"Phú Thọ", 21.322, 105.402}, {"Phú Thọ", 21.310, 105.597}, {"Phú Thọ", 20.817, 105.338},
            {"Bắc Ninh", 21.273, 106.195}, {"Bắc Ninh", 21.186, 106.076},
            {"Hưng Yên", 20.646, 106.051}, {"Hưng Yên", 20.450, 106.340},
            {"Hải Phòng", 20.845, 106.688}, {"Hải Phòng", 20.937, 106.314},
            {"Ninh Bình", 20.251, 105.975}, {"Ninh Bình", 20.541, 105.914}, {"Ninh Bình", 20.434, 106.177},
            {"Quảng Trị", 17.468, 106.622}, {"Quảng Trị", 16.816, 107.100},
            {"Đà Nẵng", 16.054, 108.202}, {"Đà Nẵng", 15.573, 108.474},
            {"Quảng Ngãi", 15.120, 108.792}, {"Quảng Ngãi", 14.350, 108.000},
            {"Gia Lai", 13.782, 109.219}, {"Gia Lai", 13.983, 108.000},
            {"Khánh Hòa", 12.238, 109.197}, {"Khánh Hòa", 11.565, 108.988},
            {"Lâm Đồng", 11.940, 108.458}, {"Lâm Đồng", 12.004, 107.690}, {"Lâm Đồng", 10.928, 108.102},
            {"Đắk Lắk", 12.667, 108.038}, {"Đắk Lắk", 13.088, 109.309},
            {"Thành phố Hồ Chí Minh", 10.776, 106.700}, {"Thành phố Hồ Chí Minh", 10.980, 106.651}, {"Thành phố Hồ Chí Minh", 10.346, 107.084},
            {"Thành phố Hồ Chí Minh", 10.496, 107.168},
            {"Đồng Nai", 11.535, 106.883}, {"Đồng Nai", 10.957, 106.843},
            {"Tây Ninh", 10.536, 106.413}, {"Tây Ninh", 11.310, 106.098},
            {"Cần Thơ", 10.045, 105.747}, {"Cần Thơ", 9.603, 105.980}, {"Cần Thơ", 9.784, 105.470},
            {"Vĩnh Long", 10.254, 105.972}, {"Vĩnh Long", 10.243, 106.375}, {"Vĩnh Long", 9.935, 106.345},
            {"Đồng Tháp", 10.360, 106.360}, {"Đồng Tháp", 10.460, 105.633},
            {"Cà Mau", 9.177, 105.150}, {"Cà Mau", 9.285, 105.724},
            {"An Giang", 10.012, 105.081}, {"An Giang", 10.386, 105.435},
    };

    /** 34 tỉnh, thành (để người dùng chọn tay). */
    static String[] provinces() {
        java.util.LinkedHashSet<String> s = new java.util.LinkedHashSet<>();
        for (Object[] p : PLACES) s.add((String) p[0]);
        return s.toArray(new String[0]);
    }

    /** Tỉnh, thành gần vị trí nhất; null nếu ở quá xa Việt Nam. */
    static String nearest(double lat, double lon) {
        String best = null;
        double bd = Double.MAX_VALUE;
        for (Object[] p : PLACES) {
            double dl = lat - (Double) p[1], dn = (lon - (Double) p[2]) * Math.cos(Math.toRadians(lat));
            double d = dl * dl + dn * dn;
            if (d < bd) { bd = d; best = (String) p[0]; }
        }
        return Math.sqrt(bd) * 111 > 400 ? null : best;
    }

    /** Tọa độ trung tâm của tỉnh, thành; null nếu không có. */
    static double[] center(String province) {
        for (Object[] p : PLACES) if (p[0].equals(province)) return new double[]{(Double) p[1], (Double) p[2]};
        return null;
    }

    static String sky(int code) {
        switch (code) {
            case 0: return "trời quang, nắng ráo";
            case 1: return "trời ít mây";
            case 2: return "trời có mây";
            case 3: return "trời nhiều mây, âm u";
            case 45: case 48: return "có sương mù";
            case 51: case 53: case 55: return "có mưa phùn";
            case 56: case 57: return "có mưa phùn và rét";
            case 61: return "có mưa nhỏ";
            case 63: return "có mưa vừa";
            case 65: return "có mưa to";
            case 66: case 67: return "có mưa lạnh";
            case 71: case 73: case 75: case 77: case 85: case 86: return "có thể có tuyết hoặc mưa tuyết trên vùng núi cao";
            case 80: return "có mưa rào nhẹ";
            case 81: return "có mưa rào";
            case 82: return "có mưa rào rất to";
            case 95: return "có dông";
            case 96: case 99: return "có dông, có thể kèm mưa đá";
            default: return "";
        }
    }

    private static String deg(double t) { return Math.round(t) + " độ"; }

    /**
     * Câu thời tiết đọc sau lời giới thiệu bản tin. Trước 17 giờ: dự báo hôm nay; từ 17 đến 21 giờ: trời lúc này và ngày mai;
     * từ 21 giờ: ngày mai. Trả "" nếu không tải được.
     */
    static String sentence(double lat, double lon, String place, long now) {
        try {
            String url = String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
                    + "&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max"
                    + "&timezone=Asia%%2FBangkok&forecast_days=2", lat, lon);
            try { return text(new JSONObject(Net.get(url).body), place, now); }
            catch (Exception first) { return text(new JSONObject(Net.get(url).body), place, now); }   // thử lại một lần
        } catch (Exception e) {
            return "";
        }
    }

    static String text(JSONObject o, String place, long now) throws Exception {
        Calendar c = Calendar.getInstance(Daily.ZONE);
        c.setTimeInMillis(now);
        int h = c.get(Calendar.HOUR_OF_DAY);
        int day = h >= 17 ? 1 : 0;
        JSONObject d = o.getJSONObject("daily");
        int code = d.getJSONArray("weather_code").getInt(day);
        double max = d.getJSONArray("temperature_2m_max").getDouble(day), min = d.getJSONArray("temperature_2m_min").getDouble(day);
        JSONArray rainA = d.optJSONArray("precipitation_probability_max"), uvA = d.optJSONArray("uv_index_max");
        int rain = rainA == null || rainA.isNull(day) ? -1 : rainA.getInt(day);
        double uv = uvA == null || uvA.isNull(day) ? -1 : uvA.getDouble(day);
        String where = place == null || place.isEmpty() ? "" : " khu vực " + place;
        StringBuilder s = new StringBuilder("Về thời tiết" + where + ". ");
        JSONObject cur = o.optJSONObject("current");
        if (h >= 17 && h < 21 && cur != null) {
            String now2 = sky(cur.optInt("weather_code", -1));
            s.append("Lúc này ").append(now2.isEmpty() ? "" : now2 + ", ").append("nhiệt độ khoảng ").append(deg(cur.getDouble("temperature_2m"))).append(". ");
        }
        String sk = sky(code);
        s.append(day == 1 ? "Ngày mai " : "Hôm nay ").append(sk.isEmpty() ? "" : sk + ", ")
                .append("nhiệt độ từ ").append(Math.round(min)).append(" đến ").append(deg(max));
        if (rain >= 0) s.append(", khả năng mưa ").append(rain).append(" phần trăm");
        s.append('.');
        if (rain >= 50 || code >= 61 && code != 71 && code != 73 && code != 75 && code != 77) s.append(" Nhớ mang theo áo mưa khi ra ngoài nhé.");
        if (max >= 35) s.append(" Trời nắng nóng, bạn nhớ uống đủ nước.");
        else if (uv >= 8) s.append(" Tia cực tím cao, nên hạn chế ra nắng vào buổi trưa.");
        if (min <= 12) s.append(" Trời rét, bạn nhớ mặc thật ấm.");
        else if (min <= 16) s.append(" Trời se lạnh, bạn nhớ giữ ấm.");
        return s.toString();
    }
}
