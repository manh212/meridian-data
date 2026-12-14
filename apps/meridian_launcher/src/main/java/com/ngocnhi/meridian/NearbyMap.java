package com.ngocnhi.meridian;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Separate bus and POI buckets. Query only a coarse map tile; exact distances stay on-device. */
final class NearbyMap {
    private static final String MAIN = "https://overpass-api.de/api/interpreter";
    private static final String ASIA = "https://ovp.dresel.systems/api-as/interpreter";
    private static final String CREDIT = "© OpenStreetMap contributors";
    interface Transport { String post(String url, String query, int timeout) throws IOException; }

    static final class Failure extends IOException {
        final int code;
        Failure(int code) {
            super(code == 0 ? "Dữ liệu bản đồ chưa đầy đủ."
                    : "Máy chủ bản đồ " + (code >= 500 ? "tạm thời không đáp ứng" : "từ chối yêu cầu") + " (HTTP " + code + ").");
            this.code = code;
        }
    }

    static String post(String url, String query, int timeout) throws IOException {
        HttpURLConnection c = (HttpURLConnection)new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(2500);
            c.setReadTimeout(timeout);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8");
            c.setRequestProperty("User-Agent","MeridianLauncher/1.3 (https://github.com/manh212/meridian-data; Android)");
            byte[] body = ("data=" + URLEncoder.encode(query, "UTF-8")).getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int status = c.getResponseCode();
            if (status != 200) throw new Failure(status);
            try (Reader in = new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8)) {
                char[] buf = new char[4096];
                StringBuilder result = new StringBuilder();
                int count;
                while ((count = in.read(buf)) != -1) {
                    if (result.length() + count > 2_000_000) throw new Failure(0);
                    result.append(buf, 0, count);
                }
                return result.toString();
            }
        } finally { c.disconnect(); }
    }

    static String query(double lat, double lon) {
        // 0.005 degree grid: <=395 m from the centre even at the equator.
        double y = Math.round(lat * 200) / 200.0, x = Math.round(lon * 200) / 200.0;
        double dy = 0.0096, dx = Math.ceil(1050 / (11 * Math.cos(Math.toRadians(Math.abs(y) + dy)))) / 10000;
        String bounds = String.format(Locale.US, "[bbox:%.4f,%.4f,%.4f,%.4f]", y-dy, x-dx, y+dy, x+dx);
        return "[out:json][timeout:11]" + bounds + ";"
                + "(node[highway=bus_stop];nw[public_transport=platform][bus=yes];nw[amenity=bus_station];);out center qt 120;"
                + "(nw[amenity~\"^(pharmacy|atm|bank|restaurant|cafe|hospital|clinic)$\"];"
                + "nw[shop~\"^(convenience|supermarket)$\"];);out center qt 500;";
    }

    static OnlineExtraFetchers.FetchResult fetch(double lat, double lon, Transport network) throws IOException {
        if (!WidgetLocation.valid(lat,lon) || Math.abs(lat)>89 || Math.abs(lon)>179)
            throw new Failure(0);
        String q = query(lat,lon);
        boolean asia = lat >= 8 && lat <= 24 && lon >= 101 && lon <= 110;
        try {
            return parse(lat, lon, network.post(MAIN, q, asia ? 4500 : 14000));
        } catch (IOException e) {
            if (!asia || Thread.currentThread().isInterrupted() || e instanceof javax.net.ssl.SSLException
                    || (e instanceof Failure && ((Failure)e).code != 0 && ((Failure)e).code < 500)) throw e;
            return parse(lat, lon, network.post(ASIA, q, 15000));
        }
    }

    private static final class Item {
        final double distance;
        final String text;
        Item(double distance, String label) {
            this.distance = distance;
            text = label + " (" + Math.round(distance) + " m)";
        }
    }

    static OnlineExtraFetchers.FetchResult parse(double lat, double lon, String body) throws Failure {
        JSONArray rows;
        try {
            JSONObject root = new JSONObject(body);
            if (!root.optString("remark","").trim().isEmpty()) throw new Failure(0);
            rows = root.getJSONArray("elements");
        } catch (JSONException invalid) { throw new Failure(0); }
        List<Item> stops = new ArrayList<>(), places = new ArrayList<>();
        int buses = 0;
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            JSONObject t = row == null ? null : row.optJSONObject("tags");
            if (t == null) throw new Failure(0);
            JSONObject pos = row.has("lat") ? row : row.optJSONObject("center");
            if (pos == null) throw new Failure(0);
            double y = pos.optDouble("lat", Double.NaN), x = pos.optDouble("lon", Double.NaN);
            if (!WidgetLocation.valid(y,x)) throw new Failure(0);
            boolean station = "bus_station".equals(t.optString("amenity"));
            boolean bus = station || "bus_stop".equals(t.optString("highway"))
                    || ("platform".equals(t.optString("public_transport")) && "yes".equals(t.optString("bus")));
            if (bus) buses++;
            double meters = OnlineExtraFetchers.haversineMeters(lat,lon,y,x);
            if (meters > (bus ? 650 : 500)) continue;
            String name = t.optString("name:vi", t.optString("name","")).trim();
            if (bus && name.isEmpty()) name = t.optString("ref","");
            String type = bus ? (station ? "Bến xe buýt" : "Trạm xe buýt") : OnlineExtraFetchers.placeTypeVi(t);
            (bus ? stops : places).add(new Item(meters, name.isEmpty() ? type : type+" "+name));
        }
        stops.sort(Comparator.comparingDouble(it -> it.distance));
        places.sort(Comparator.comparingDouble(it -> it.distance));
        boolean limited = buses >= 120 || rows.length()-buses >= 500;
        String a = section(stops, "Trạm và bến xe buýt trong 650 m", 6, limited);
        String b = section(places, "Địa điểm trong 500 m", 8, limited);
        String note = limited ? "Danh sách có thể chưa đầy đủ. " : "";
        String summary = (stops.isEmpty() ? "Chưa thấy trạm xe buýt trong 650 m" : stops.get(0).text)
                + ". " + (places.isEmpty() ? "Chưa thấy địa điểm khác trong 500 m" : places.get(0).text) + ". " + note;
        return new OnlineExtraFetchers.FetchResult(summary.trim(), a+"\n\n"+b+"\n\n"+note+CREDIT);
    }

    private static String section(List<Item> items, String label, int count, boolean limited) {
        if (items.isEmpty()) return label + (limited ? ": chưa có trong phần dữ liệu nhận được." : ": chưa thấy trên bản đồ.");
        StringBuilder out = new StringBuilder(label).append(':');
        for (int i=0; i<Math.min(items.size(),count); i++) out.append("\n• ").append(items.get(i).text);
        return out.toString();
    }
}
