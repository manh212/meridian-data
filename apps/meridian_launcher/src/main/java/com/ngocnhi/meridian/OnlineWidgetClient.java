package com.ngocnhi.meridian;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bộ tải và lưu đệm (cache + TTL) cho các tiện ích Online của Meridian Launcher:
 * Thời tiết, Cảnh báo mưa, Chất lượng không khí (AQI), Tỷ giá ngoại tệ,
 * Giá vàng thế giới quy đổi VND, Ngày này năm xưa (Wikipedia VN) và Địa chỉ vị trí hiện tại.
 */
final class OnlineWidgetClient {

    interface UpdateCallback {
        void onUpdated(String widgetKey);
    }

    private static final String USER_AGENT = "MeridianLauncher/1.2 (https://github.com/aaron-gh/meridian; Android)";
    private static final long TTL_WEATHER_MS = 30 * 60_000L;
    private static final long TTL_AQI_MS = 30 * 60_000L;
    private static final long TTL_FX_MS = 60 * 60_000L;
    private static final long TTL_GOLD_MS = 30 * 60_000L;
    private static final long TTL_OTD_MS = 6 * 60 * 60_000L;
    private static final long TTL_ADDR_MS = 10 * 60_000L;

    // Province, latitude, longitude, representative locality (blank = same name), official code.
    // Decision 19/2025/QĐ-TTg. Retain original Launcher points, supplement with rounded
    // GeoNames populated places (geonames.org, CC BY 4.0). Never interpret as province averages.
    static final String[][] VN_CITIES = {
        {"An Giang", "10.0125", "105.0809", "Rạch Giá", "91"},
        {"Bắc Ninh", "21.2731", "106.1946", "Bắc Giang", "24"},
        {"Cà Mau", "9.1768", "105.1524", "", "96"},
        {"Cần Thơ", "10.0452", "105.7469", "", "92"},
        {"Cao Bằng", "22.6657", "106.2579", "", "04"},
        {"Đà Nẵng", "16.0544", "108.2022", "", "48"},
        {"Đắk Lắk", "12.6667", "108.0500", "Buôn Ma Thuột", "66"},
        {"Điện Biên", "21.3860", "103.0230", "Điện Biên Phủ", "11"},
        {"Đồng Nai", "10.9447", "106.8243", "Biên Hòa", "75"},
        {"Đồng Tháp", "10.3600", "106.3600", "Mỹ Tho", "82"},
        {"Gia Lai", "13.7830", "109.2197", "Quy Nhơn", "52"},
        {"Hà Nội", "21.0285", "105.8542", "", "01"},
        {"Hà Tĩnh", "18.3428", "105.9057", "", "42"},
        {"Hải Phòng", "20.8449", "106.6881", "", "31"},
        {"Hồ Chí Minh", "10.8231", "106.6297", "", "79"},
        {"Huế", "16.4637", "107.5909", "", "46"},
        {"Hưng Yên", "20.6464", "106.0511", "", "33"},
        {"Khánh Hòa", "12.2388", "109.1967", "Nha Trang", "56"},
        {"Lai Châu", "22.3964", "103.4582", "", "12"},
        {"Lâm Đồng", "11.9404", "108.4583", "Đà Lạt", "68"},
        {"Lạng Sơn", "21.8526", "106.7610", "", "20"},
        {"Lào Cai", "21.7229", "104.9113", "Yên Bái", "15"},
        {"Nghệ An", "18.6796", "105.6813", "Vinh", "40"},
        {"Ninh Bình", "20.2581", "105.9797", "Hoa Lư", "37"},
        {"Phú Thọ", "21.3227", "105.4020", "Việt Trì", "25"},
        {"Quảng Ngãi", "15.1205", "108.7923", "", "51"},
        {"Quảng Ninh", "20.9505", "107.0734", "Hạ Long", "22"},
        {"Quảng Trị", "17.4689", "106.6223", "Đồng Hới", "44"},
        {"Sơn La", "21.3256", "103.9188", "", "14"},
        {"Tây Ninh", "10.5359", "106.4137", "Tân An", "80"},
        {"Thái Nguyên", "21.5942", "105.8482", "", "19"},
        {"Thanh Hóa", "19.8067", "105.7852", "", "38"},
        {"Tuyên Quang", "21.8236", "105.2142", "", "08"},
        {"Vĩnh Long", "10.2537", "105.9722", "", "86"}
    };

    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    OnlineWidgetClient(Context context, SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
    }

    void shutdown() {
        closed = true;
        executor.shutdownNow();
    }

    // =========================================================================
    //  TỌA ĐỘ (GPS HOẶC TỈNH/THÀNH ĐÃ CHỌN)
    // =========================================================================

    // The source is injectable so tests never send real coordinates or contact a server.
    static class Source {
        String get(String url) throws Exception { return httpGet(url); }
        OnlineExtraFetchers.FetchResult nearby(double lat, double lon) throws Exception {
            return OnlineExtraFetchers.fetchNearby(lat, lon);
        }
        OnlineExtraFetchers.FetchResult nearbyWide(double lat, double lon) throws Exception {
            return NearbyMap.fetch(lat, lon, NearbyMap::post, true);
        }
        OnlineExtraFetchers.FetchResult lottery(int region) throws Exception {
            return OnlineExtraFetchers.fetchLottery(region);
        }
        String extra(double lat, double lon) { return OnlineExtraFetchers.fetchWhereAmIExtra(lat, lon); }
    }
    Source source = new Source();
    private static final String WEATHER = "w_weather", AQI = "w_aqi", ADDRESS = "w_addr",
            NEARBY = "w_nearby", LOTTERY = "w_lot";
    private final java.util.Map<String, Object> requests = new java.util.HashMap<>();
    private volatile boolean closed;

    boolean isClosed() { return closed; }

    private boolean active() { return !closed && ReaderAccess.enabled(context); }

    private void enqueue(Runnable task) {
        if (!active()) return;
        try {
            executor.execute(() -> { if (active()) task.run(); });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            // OFF or the Launcher was closed between the check and submission.
        }
    }

    private void postUi(Runnable callback) {
        mainHandler.post(() -> { if (active()) callback.run(); });
    }
    private static final String NO_POSITION = "Chưa xác định được vị trí. Hãy bật định vị và cấp quyền vị trí.";

    String getSelectedCityName() {
        return prefs.getString("w_city_name", "");
    }

    boolean isUseGps() {
        return prefs.getBoolean("w_use_gps", true);
    }

    void setCity(String name, double lat, double lon, boolean useGps) {
        if (!active()) return;
        synchronized (prefs) {
            SharedPreferences.Editor edit = prefs.edit().putBoolean("w_use_gps", useGps);
            if (!useGps) {
                if (name == null || name.trim().isEmpty() || !WidgetLocation.valid(lat, lon)) return;
                edit.putString("w_city_name", name.trim())
                        .putString("w_city_lat", String.valueOf(lat))
                        .putString("w_city_lon", String.valueOf(lon))
                        .putBoolean("w_city_manual_valid", true);
            } else if (!isUseGps() && WidgetLocation.selected(prefs, false) != null) {
                // A pre-upgrade, explicitly selected city is trusted even if it is Hanoi.
                edit.putBoolean("w_city_manual_valid", true);
            }
            citySearch++;
            for (String key : new String[]{WEATHER, AQI, NEARBY}) requests.remove(key);
            pendingNearby = recentNearby = null;
            WidgetLocation.clearForecast(edit);
            edit.apply();
        }
    }

    void setLotteryRegion(int region) {
        if (!active()) return;
        if (region < 0 || region >= OnlineExtraFetchers.LOTTERY_FEEDS.length) return;
        synchronized (prefs) {
            requests.remove(LOTTERY);
            recentLottery = null;
            prefs.edit().putInt("w_lot_region", region).remove("w_lot_scope")
                    .remove("w_lot_ts").remove("w_lot_sum").remove("w_lot_det").apply();
        }
    }

    boolean hasSavedGpsLocation() {
        return WidgetLocation.saved(prefs) != null;
    }

    private String scope(String key, WidgetLocation point) {
        if (LOTTERY.equals(key)) return "draws:" + lotteryRegion() + ":" + LotteryResults.today();
        return point == null ? "" : point.scope;
    }

    private String currentScope(String key) {
        return scope(key, LOTTERY.equals(key) ? null : WidgetLocation.selected(prefs, ADDRESS.equals(key)));
    }

    private String scopedText(String key, String field, String fallback) {
        synchronized (prefs) {
            String scope = currentScope(key);
            if (scope.isEmpty()) return ADDRESS.equals(key) ? NO_POSITION
                    : "Chưa có vị trí. Hãy chọn tỉnh/thành hoặc bật định vị.";
            if (!scope.equals(prefs.getString(key + "_scope", ""))) return fallback;
            if (NEARBY.equals(key) && !nearbyFresh()
                    && !prefs.getBoolean("w_nearby_error", false)) return fallback;
            return prefs.getString(field, fallback);
        }
    }

    private interface ScopedLoader {
        void load(WidgetLocation point, int region, SharedPreferences.Editor edit) throws Exception;
    }

    private void scoped(String key, boolean force, long ttl, UpdateCallback cb, ScopedLoader loader) {
        scoped(key, force, ttl, cb, loader, true);
    }

    private void scoped(String key, boolean force, long ttl, UpdateCallback cb, ScopedLoader loader, boolean retry) {
        final Object token = new Object();
        synchronized (prefs) {
            if (!active() || (!force && requests.containsKey(key))) return;
            requests.put(key, token);
        }
        enqueue(() -> {
            boolean address = ADDRESS.equals(key), lottery = LOTTERY.equals(key);
            WidgetLocation point;
            final String scope;
            int region;
            boolean cached;
            Location fix = !lottery && (address || isUseGps()) ? sample(force && retry) : null;
            synchronized (prefs) {
                if (!active() || token != requests.get(key)) return;
                WidgetLocation.remember(prefs, fix);
                point = lottery ? null : WidgetLocation.selected(prefs, address);
                scope = scope(key, point);
                region = lottery ? lotteryRegion() : -1;
                long age = System.currentTimeMillis() - prefs.getLong(key + "_ts", 0);
                cached = !force && age >= 0 && age < ttl && scope.equals(prefs.getString(key + "_scope", ""));
            }
            if (NEARBY.equals(key) && !nearbyFresh()) cached = false;
            if (!scope.isEmpty() && !cached) {
                SharedPreferences.Editor edit = prefs.edit();
                try {
                    if (!active()) return;
                    loader.load(point, region, edit);
                    edit.putLong(key + "_ts", System.currentTimeMillis());
                } catch (Exception unavailable) {
                    String reason = lottery ? "kết quả xổ số " + regionName(region)
                            : address ? "địa chỉ " + point.label()
                            : (WEATHER.equals(key) ? "thời tiết " : AQI.equals(key) ? "AQI " : "địa điểm quanh ") + point.label();
                    String msg = "Không tải được " + reason + ". Hãy thử lại.";
                    if (NEARBY.equals(key)) {
                        if (unavailable instanceof NearbyMap.Failure) msg = unavailable.getMessage() + " Hãy thử lại.";
                        else if (unavailable instanceof java.net.SocketTimeoutException) msg = "Máy chủ bản đồ phản hồi quá lâu. Hãy thử lại.";
                        else if (unavailable instanceof java.io.IOException) msg = "Không kết nối được bản đồ. Kiểm tra mạng rồi thử lại.";
                    }
                    edit = prefs.edit().remove(key + "_ts");
                    if (NEARBY.equals(key)) edit.putBoolean("w_nearby_error", true);
                    if (WEATHER.equals(key)) {
                        edit.putString("w_weather_summary", msg).putString("w_weather_detail", msg)
                            .putString("w_rain_summary", msg).putString("w_rain_detail", msg);
                    } else if (lottery || NEARBY.equals(key)) {
                        edit.putString(key + "_sum", msg).putString(key + "_det", msg);
                    } else {
                        edit.putString(key + "_summary", msg).remove(key + "_detail");
                    }
                }
                synchronized (prefs) {
                    if (!active() || token != requests.get(key)) return;
                    if (scope.equals(currentScope(key))) edit.putString(key + "_scope", scope).apply();
                }
            }
            postUi(() -> {
                synchronized (prefs) {
                    if (!active() || token != requests.get(key)) return;
                    requests.remove(key);
                    if (retry && !scope.equals(currentScope(key))) {
                        // A different reader moved our shared location while this request was running.
                        scoped(key, force, ttl, cb, loader, false);
                        return;
                    }
                }
                if (cb != null) cb.onUpdated(ADDRESS.equals(key) ? "#address" :
                        LOTTERY.equals(key) ? "#lottery" : "#" + key.substring(2));
            });
        });
    }

    private static String regionName(int i) {
        return i < 0 || i >= OnlineExtraFetchers.LOTTERY_FEEDS.length ? "" : OnlineExtraFetchers.LOTTERY_FEEDS[i][0];
    }

    private String resolvePlaceLabel(WidgetLocation point) {
        if (point.time == 0 || !point.name.isEmpty()) return point.label();
        String label = reverseGeocodeShort(point.lat, point.lon);
        if (label != null && !label.trim().isEmpty()) {
            synchronized (prefs) {
                if (active() && point.scope.equals(currentScope(ADDRESS))) {
                    prefs.edit().putString("w_last_gps_place", label.trim()).apply();
                }
            }
            return label.trim() + ", " + point.label();
        }
        return point.label();
    }

    private String reverseGeocodeShort(double lat, double lon) {
        try {
            if (Geocoder.isPresent()) {
                Geocoder geo = new Geocoder(context, new Locale("vi", "VN"));
                List<Address> list = geo.getFromLocation(lat, lon, 1);
                if (list != null && !list.isEmpty()) {
                    Address a = list.get(0);
                    String sub = a.getSubAdminArea();
                    String admin = a.getAdminArea();
                    String loc = a.getLocality();
                    if (sub != null && !sub.isEmpty() && admin != null && !admin.isEmpty() && !sub.equals(admin)) {
                        return sub + ", " + admin;
                    }
                    if (loc != null && !loc.isEmpty()) return loc;
                    if (admin != null && !admin.isEmpty()) return admin;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private long nextFixAttempt;
    private Location lastAttempt;
    // Only explicit refresh requests a new fix. A forecast refresh, AQI and nearby
    // launched by the same action share one bounded, off-main-thread request.
    private synchronized Location sample(boolean explicit) {
        Location best = getLastKnownLocationSafe();
        if (!explicit || android.os.Build.VERSION.SDK_INT < 30) return best;
        long now = System.currentTimeMillis();
        if (best != null && now - best.getTime() <= 60_000L) return best;
        if (android.os.SystemClock.elapsedRealtime() < nextFixAttempt) {
            return lastAttempt != null && (best == null || lastAttempt.getTime() > best.getTime()) ? lastAttempt : best;
        }
        boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!fine && context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return best;
        android.os.CancellationSignal stop = new android.os.CancellationSignal();
        try {
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null || !lm.isLocationEnabled()) return best;
            String provider = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                    ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
            if (!lm.isProviderEnabled(provider) || (!fine && LocationManager.GPS_PROVIDER.equals(provider))) return best;
            java.util.concurrent.ArrayBlockingQueue<Location> result = new java.util.concurrent.ArrayBlockingQueue<>(1);
            lm.getCurrentLocation(provider, stop, Runnable::run, fix -> { if (fix != null) result.offer(fix); });
            Location fresh = result.poll(3, java.util.concurrent.TimeUnit.SECONDS);
            if (fresh != null && fresh.getTime() > 0 && fresh.getTime() <= System.currentTimeMillis()
                    && WidgetLocation.valid(fresh.getLatitude(), fresh.getLongitude())
                    && (best == null || fresh.getTime() > best.getTime())) best = fresh;
            lastAttempt = best;
            nextFixAttempt = android.os.SystemClock.elapsedRealtime() + 3000L;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException unavailable) {
            // Permission or provider changed: use only the previously known, dated fix.
        } finally {
            stop.cancel();
        }
        return best;
    }

    private Location getLastKnownLocationSafe() {
        try {
            boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            if (!fine && !coarse) return null;
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location best = null;
            for (String p : lm.getAllProviders()) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l == null || l.getTime() <= 0 || l.getTime() > System.currentTimeMillis()
                            || !WidgetLocation.valid(l.getLatitude(), l.getLongitude())) continue;
                    if (best == null || l.getTime() > best.getTime()) best = l;
                } catch (SecurityException | IllegalArgumentException unavailable) { /* next provider */ }
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // =========================================================================
    //  THỜI TIẾT & CẢNH BÁO MƯA (OPEN-METEO)
    // =========================================================================

    String getWeatherSummary() {
        return scopedText(WEATHER, "w_weather_summary", "Thời tiết: chạm đúp để tải dữ liệu");
    }

    String getWeatherDetail() {
        return scopedText(WEATHER, "w_weather_detail", "Chưa có dữ liệu dự báo. Hãy kết nối mạng và làm mới.");
    }

    String getRainSummary() {
        return scopedText(WEATHER, "w_rain_summary", "Cảnh báo mưa: chạm đúp để kiểm tra");
    }

    String getRainDetail() {
        return scopedText(WEATHER, "w_rain_detail", "Chưa có dữ liệu mưa theo giờ.");
    }

    void refreshWeather(boolean force, final UpdateCallback cb) {
        scoped(WEATHER, force, TTL_WEATHER_MS, cb, (point, region, edit) -> {
            String placeLabel = resolvePlaceLabel(point);
            String url = String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                            + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,wind_gusts_10m,uv_index"
                            + "&hourly=precipitation_probability,precipitation,temperature_2m"
                            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max"
                            + "&timezone=auto&forecast_days=7",
                    point.lat, point.lon);
            JSONObject root = new JSONObject(source.get(url));
            JSONObject cur = root.getJSONObject("current");
            if (!Double.isFinite(cur.optDouble("temperature_2m", Double.NaN))) throw new IllegalStateException("Thiếu nhiệt độ");
            int temp = (int) Math.round(cur.getDouble("temperature_2m"));
            int feels = (int) Math.round(cur.optDouble("apparent_temperature", temp));
            int hum = (int) Math.round(cur.optDouble("relative_humidity_2m", 0));
            int wind = (int) Math.round(cur.optDouble("wind_speed_10m", 0));
            int gust = (int) Math.round(cur.optDouble("wind_gusts_10m", 0));
            double uv = cur.optDouble("uv_index", -1.0);
            int wCode = cur.optInt("weather_code", -1);
            String cond = weatherCodeVi(wCode);

            List<String> alerts = new ArrayList<>();
            if (temp >= 37) alerts.add("Nắng nóng gay gắt");
            else if (temp <= 13) alerts.add("Trời rét");
            if (uv >= 8.0) alerts.add(String.format(Locale.US, "UV rất cao (%.0f)", uv));
            if (gust >= 45) alerts.add("Gió giật mạnh " + gust + " km/h");
            if (wCode >= 95 || wCode == 65 || wCode == 82) alerts.add("Cảnh báo mưa giông");
            String alertPart = alerts.isEmpty() ? "" : (" · Cảnh báo: " + String.join(", ", alerts));
            String uvPart = uv >= 0 ? String.format(Locale.US, ", UV %.0f", uv) : "";

            String summary = "Thời tiết " + placeLabel + ": " + temp + "°C"
                    + (cur.isNull("apparent_temperature") ? "" : " (cảm giác " + feels + "°C)")
                    + (wCode < 0 ? "" : ", " + cond)
                    + (cur.isNull("relative_humidity_2m") ? "" : ", ẩm " + hum + "%")
                    + (cur.isNull("wind_speed_10m") ? "" : ", gió " + wind + " km/h") + uvPart + alertPart;

            // Hourly rain next 6 hours
            JSONObject hourly = root.optJSONObject("hourly");
            int maxProb6 = 0, validHours = 0;
            double totalMm6 = 0;
            StringBuilder rainDet = new StringBuilder();
            if (hourly != null) {
                JSONArray times = hourly.optJSONArray("time");
                JSONArray probs = hourly.optJSONArray("precipitation_probability");
                JSONArray precs = hourly.optJSONArray("precipitation");
                String curTime = cur.optString("time", "");
                int startIdx = -1;
                if (times != null && curTime.length() >= 13) {
                    String curHourPrefix = curTime.substring(0, 13);
                    for (int i = 0; i < times.length(); i++) {
                        if (times.optString(i, "").startsWith(curHourPrefix)) {
                            startIdx = i;
                            break;
                        }
                    }
                }
                if (startIdx >= 0 && times != null && probs != null && precs != null) {
                    int end = Math.min(times.length(), startIdx + 6);
                    for (int i = startIdx; i < end; i++) {
                        int p = probs.optInt(i, -1);
                        double mm = precs.optDouble(i, Double.NaN);
                        if (p < 0 || p > 100 || !Double.isFinite(mm) || mm < 0 || times.optString(i,"").length() < 16) continue;
                        validHours++;
                        if (p > maxProb6) maxProb6 = p;
                        totalMm6 += mm;
                        String t = times.optString(i, "");
                        String hh = t.length() >= 16 ? t.substring(11, 16) : t;
                        rainDet.append(hh).append(": xác suất ").append(p).append("%");
                        if (mm > 0.05) {
                            rainDet.append(String.format(Locale.US, ", %.1f mm", mm));
                        }
                        rainDet.append("\n");
                    }
                }
            }
            String rainSummary;
            if (validHours != 6) {
                rainSummary = "Chưa đủ dữ liệu dự báo mưa trong 6 giờ tới.";
            } else if (maxProb6 >= 60 || totalMm6 >= 1.0) {
                rainSummary = String.format(Locale.getDefault(),
                        "Cảnh báo mưa 6 giờ tới: có khả năng mưa (%d%%, khoảng %.1f mm)", maxProb6, totalMm6);
            } else if (maxProb6 >= 30) {
                rainSummary = String.format(Locale.getDefault(),
                        "Cảnh báo mưa 6 giờ tới: khả năng mưa nhẹ %d%%", maxProb6);
            } else {
                rainSummary = String.format(Locale.getDefault(),
                        "Cảnh báo mưa 6 giờ tới: ít khả năng mưa (%d%%)", maxProb6);
            }

            // 7-day forecast detail
            StringBuilder det = new StringBuilder();
            det.append(summary).append("\nCập nhật lúc ").append(nowHm()).append("\n\nDự báo 7 ngày tới:\n");
            int dailyStart = det.length();
            JSONObject daily = root.optJSONObject("daily");
            if (daily != null) {
                JSONArray dates = daily.optJSONArray("time");
                JSONArray codes = daily.optJSONArray("weather_code");
                JSONArray tmax = daily.optJSONArray("temperature_2m_max");
                JSONArray tmin = daily.optJSONArray("temperature_2m_min");
                JSONArray rmax = daily.optJSONArray("precipitation_probability_max");
                if (dates != null) {
                    for (int i = 0; i < dates.length(); i++) {
                        String dStr = formatShortDate(dates.optString(i, ""));
                        if (dStr.isEmpty() || tmax == null || tmin == null || tmax.isNull(i) || tmin.isNull(i)) continue;
                        det.append("• ").append(dStr).append(": ").append(Math.round(tmin.getDouble(i)))
                                .append("–").append(Math.round(tmax.getDouble(i))).append("°C");
                        if (codes != null && !codes.isNull(i)) det.append(", ").append(weatherCodeVi(codes.getInt(i)));
                        if (rmax != null && !rmax.isNull(i)) det.append(", mưa ").append(rmax.getInt(i)).append("%");
                        det.append("\n");
                    }
                }
            }

            if (det.length() == dailyStart)
                det.append("Chưa có dữ liệu theo ngày.");
            rainSummary = placeLabel + ". " + rainSummary;
            edit.putString("w_weather_summary", summary)
                .putString("w_weather_detail", det.toString().trim())
                .putString("w_rain_summary", rainSummary)
                .putString("w_rain_detail", rainSummary + (validHours == 0 ? "" : "\n\nChi tiết từng giờ:\n" + rainDet.toString().trim()));
        });
    }

    // =========================================================================
    //  CHẤT LƯỢNG KHÔNG KHÍ (OPEN-METEO AQI)
    // =========================================================================

    String getAqiSummary() {
        return scopedText(AQI, "w_aqi_summary", "Không khí (AQI): chạm đúp để kiểm tra");
    }

    void refreshAqi(boolean force, final UpdateCallback cb) {
        scoped(AQI, force, TTL_AQI_MS, cb, (point, region, edit) -> {
            String url = String.format(Locale.US,
                    "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.4f&longitude=%.4f"
                            + "&current=us_aqi,pm2_5,pm10&timezone=auto",
                    point.lat, point.lon);
            JSONObject cur = new JSONObject(source.get(url)).getJSONObject("current");
            int aqi = cur.optInt("us_aqi", -1);
            if (aqi < 0) throw new IllegalStateException();
            String summary = "Không khí AQI " + aqi + " (" + aqiLevelVi(aqi) + ")"
                    + (cur.isNull("pm2_5") ? "" : String.format(Locale.getDefault(), ", bụi mịn PM2.5: %.1f", cur.getDouble("pm2_5")))
                    + (cur.isNull("pm10") ? "" : String.format(Locale.getDefault(), ", PM10: %.1f", cur.getDouble("pm10")));
            edit.putString("w_aqi_summary", resolvePlaceLabel(point) + ". " + summary);
        });
    }

    // =========================================================================
    //  TỶ GIÁ NGOẠI TỆ (OPEN.ER-API.COM)
    // =========================================================================

    String getFxSummary() {
        return prefs.getString("w_fx_summary", "Tỷ giá ngoại tệ: chạm đúp để cập nhật");
    }

    double getRateToVnd(String code) {
        return parseDouble(prefs.getString("w_fx_rate_" + code, "0"), 0);
    }

    void refreshFx(boolean force, final UpdateCallback cb) {
        long now = System.currentTimeMillis();
        if (!force && now - prefs.getLong("w_fx_ts", 0L) < TTL_FX_MS) return;
        enqueue(() -> {
            try {
                JSONObject root = new JSONObject(httpGet("https://open.er-api.com/v6/latest/USD"));
                JSONObject rates = root.getJSONObject("rates");
                double vnd = rates.getDouble("VND");
                double eur = vnd / rates.getDouble("EUR");
                double jpy = vnd / rates.getDouble("JPY");
                double krw = vnd / rates.getDouble("KRW");
                double cny = vnd / rates.getDouble("CNY");
                DecimalFormat df = new DecimalFormat("#,###");
                String summary = "Tỷ giá: 1 USD = " + df.format(Math.round(vnd))
                        + "đ, EUR " + df.format(Math.round(eur))
                        + "đ, JPY " + df.format(Math.round(jpy))
                        + "đ, KRW " + String.format(Locale.US, "%.1fđ", krw)
                        + ", CNY " + df.format(Math.round(cny)) + "đ";
                if (!active()) return;
                prefs.edit()
                        .putString("w_fx_summary", summary)
                        .putString("w_fx_rate_USD", String.valueOf(vnd))
                        .putString("w_fx_rate_EUR", String.valueOf(eur))
                        .putString("w_fx_rate_JPY", String.valueOf(jpy))
                        .putString("w_fx_rate_KRW", String.valueOf(krw))
                        .putString("w_fx_rate_CNY", String.valueOf(cny))
                        .putLong("w_fx_ts", System.currentTimeMillis())
                        .apply();
                notifyUi(cb, "#fx");
            } catch (Throwable ignored) {}
        });
    }

    // =========================================================================
    //  GIÁ VÀNG THẾ GIỚI QUY ĐỔI VND (XAU/USD)
    // =========================================================================

    String getGoldSummary() {
        return prefs.getString("w_gold_summary", "Giá vàng thế giới: chạm đúp để cập nhật");
    }

    String getGoldDetail() {
        return prefs.getString("w_gold_detail", "Chưa có dữ liệu giá vàng.");
    }

    void refreshGold(boolean force, final UpdateCallback cb) {
        long now = System.currentTimeMillis();
        if (!force && now - prefs.getLong("w_gold_ts", 0L) < TTL_GOLD_MS) return;
        enqueue(() -> {
            try {
                double usdVnd = getRateToVnd("USD");
                if (usdVnd <= 0) {
                    JSONObject fxRoot = new JSONObject(httpGet("https://open.er-api.com/v6/latest/USD"));
                    usdVnd = fxRoot.getJSONObject("rates").getDouble("VND");
                    if (!active()) return;
                    prefs.edit().putString("w_fx_rate_USD", String.valueOf(usdVnd)).apply();
                }
                double xauUsd = 0;
                double chgPct = Double.NaN;
                try {
                    JSONObject g = new JSONObject(httpGet("https://api.gold-api.com/price/XAU"));
                    xauUsd = g.optDouble("price", 0);
                } catch (Throwable ignored) {}
                if (xauUsd <= 0) {
                    JSONObject g2 = new JSONObject(httpGet("https://data-asg.goldprice.org/dbXRates/USD"));
                    JSONArray items = g2.getJSONArray("items");
                    if (items.length() > 0) {
                        JSONObject item = items.getJSONObject(0);
                        xauUsd = item.optDouble("xauPrice", 0);
                        chgPct = item.optDouble("pcXau", Double.NaN);
                    }
                }
                if (xauUsd > 0) {
                    // 1 lượng vàng = 37.5g = 1.205653 troy oz
                    double vndPerLuong = xauUsd * 1.205653 * usdVnd;
                    double millionPerLuong = vndPerLuong / 1_000_000.0;
                    DecimalFormat dfUsd = new DecimalFormat("#,##0.0");
                    String chgStr = Double.isNaN(chgPct) ? "" : String.format(Locale.US, " (%+.2f%%)", chgPct);
                    String summary = String.format(Locale.getDefault(),
                            "Vàng thế giới: %s USD/oz%s, quy đổi ~%.2f triệu/lượng",
                            dfUsd.format(xauUsd), chgStr, millionPerLuong);
                    String detail = summary
                            + "\nTỷ giá quy đổi: 1 USD = " + new DecimalFormat("#,###").format(Math.round(usdVnd)) + " đ"
                            + "\nCập nhật lúc " + nowHm()
                            + "\n(Giá vàng trong nước SJC/nhẫn thường chênh lệch tùy thương hiệu.)";
                    if (!active()) return;
                    prefs.edit()
                            .putString("w_gold_summary", summary)
                            .putString("w_gold_detail", detail)
                            .putLong("w_gold_ts", System.currentTimeMillis())
                            .apply();
                    notifyUi(cb, "#gold");
                }
            } catch (Throwable ignored) {}
        });
    }

    // =========================================================================
    //  NGÀY NÀY NĂM XƯA (WIKIPEDIA TIẾNG VIỆT)
    // =========================================================================

    String getOnThisDaySummary() {
        return prefs.getString("w_otd_summary", "Ngày này năm xưa: chạm đúp để tải");
    }

    List<String> getOnThisDayList() {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString("w_otd_list", "");
        if (!raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                if (!line.trim().isEmpty()) out.add(line.trim());
            }
        }
        return out;
    }

    void refreshOnThisDay(boolean force, final UpdateCallback cb) {
        Calendar c = Calendar.getInstance();
        int day = c.get(Calendar.DAY_OF_MONTH);
        int month = c.get(Calendar.MONTH) + 1;
        String todayKey = month + "-" + day;
        long now = System.currentTimeMillis();
        if (!force && todayKey.equals(prefs.getString("w_otd_day", ""))
                && now - prefs.getLong("w_otd_ts", 0L) < TTL_OTD_MS) {
            return;
        }
        enqueue(() -> {
            try {
                // Wikimedia REST feed/onthisday does not support Vietnamese (returns HTTP 404).
                // Fetch the Vietnamese Wikipedia date page via the MediaWiki Action API instead.
                String pageTitle = URLEncoder.encode(day + "_tháng_" + month, "UTF-8");
                String url = "https://vi.wikipedia.org/w/api.php?action=parse&page="
                        + pageTitle + "&prop=wikitext&format=json&redirects=1";
                JSONObject root = new JSONObject(httpGet(url));
                JSONObject parse = root.optJSONObject("parse");
                JSONObject wtObj = parse != null ? parse.optJSONObject("wikitext") : null;
                String wikitext = wtObj != null ? wtObj.optString("*", "") : "";
                List<String> items = parseViOnThisDayEvents(wikitext, 15);
                if (!items.isEmpty()) {
                    StringBuilder all = new StringBuilder();
                    for (String item : items) {
                        all.append(item).append("\n");
                    }
                    if (!active()) return;
                    prefs.edit()
                            .putString("w_otd_summary", "Ngày này năm xưa: " + items.get(0))
                            .putString("w_otd_list", all.toString().trim())
                            .putString("w_otd_day", todayKey)
                            .putLong("w_otd_ts", System.currentTimeMillis())
                            .apply();
                    notifyUi(cb, "#onthisday");
                }
            } catch (Throwable ignored) {}
        });
    }

    static List<String> parseViOnThisDayEvents(String wikitext, int maxItems) {
        List<String> out = new ArrayList<>();
        if (wikitext == null || wikitext.isEmpty()) return out;
        Matcher sec = Pattern.compile("(?m)^==\\s*Sự kiện\\s*==").matcher(wikitext);
        if (!sec.find()) return out;
        String tail = wikitext.substring(sec.end());
        Matcher nextSec = Pattern.compile("(?m)^==[^=].*==").matcher(tail);
        String section = nextSec.find() ? tail.substring(0, nextSec.start()) : tail;

        String[] lines = section.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (!line.startsWith("*")) continue;
            line = line.replaceFirst("^\\*+\\s*", "");
            String cleaned = cleanWikiLine(line);
            if (cleaned.length() < 10) continue;
            Matcher ym = Pattern.compile("^(\\d{1,4}(?:\\s*TCN)?)\\s*[–\\-—:]\\s*(.+)$").matcher(cleaned);
            String formatted;
            if (ym.matches()) {
                formatted = "Năm " + ym.group(1).trim() + ": " + ym.group(2).trim();
            } else {
                formatted = cleaned;
            }
            out.add(formatted);
            if (out.size() >= maxItems) break;
        }
        return out;
    }

    private static String cleanWikiLine(String s) {
        String r = s;
        r = r.replaceAll("(?s)<!--.*?-->", "");
        r = r.replaceAll("(?is)<ref[^>]*>.*?</ref>", "");
        r = r.replaceAll("(?i)<ref[^/]*/\\s*>", "");
        for (int pass = 0; pass < 3; pass++) {
            String next = r.replaceAll("\\{\\{[^{}]*\\}\\}", "");
            if (next.equals(r)) break;
            r = next;
        }
        r = r.replaceAll("\\[\\[[^|\\]]+\\|([^\\]]+)\\]\\]", "$1");
        r = r.replaceAll("\\[\\[([^\\]]+)\\]\\]", "$1");
        r = r.replace("'''", "").replace("''", "");
        r = r.replaceAll("<[^>]+>", "");
        r = r.replaceAll("\\s+", " ").trim();
        return r;
    }

    // =========================================================================
    //  ĐỊA CHỈ VỊ TRÍ HIỆN TẠI (GPS + GEOCODER / NOMINATIM)
    // =========================================================================

    String getAddressSummary() {
        return scopedText(ADDRESS, "w_addr_summary", "Vị trí hiện tại: chạm đúp để định vị");
    }

    void refreshAddress(boolean force, final UpdateCallback cb) {
        scoped(ADDRESS, force, TTL_ADDR_MS, cb, (point, region, edit) -> {
            double lat = point.lat, lon = point.lon;
            String resolved = "";
            try {
                if (Geocoder.isPresent()) {
                    Geocoder geo = new Geocoder(context, new Locale("vi", "VN"));
                    List<Address> list = geo.getFromLocation(lat, lon, 1);
                    if (list != null && !list.isEmpty()) {
                        Address a = list.get(0);
                        resolved = a.getAddressLine(0);
                        String shortPlace = reverseGeocodeShort(lat, lon);
                        if (shortPlace != null && !shortPlace.isEmpty()) {
                            edit.putString("w_last_gps_place", shortPlace);
                        }
                    }
                }
            } catch (Throwable ignored) {}
            if (resolved == null || resolved.trim().isEmpty()) {
                String nomUrl = String.format(Locale.US,
                        "https://nominatim.openstreetmap.org/reverse?format=json&lat=%.6f&lon=%.6f&accept-language=vi",
                        lat, lon);
                JSONObject nom = new JSONObject(source.get(nomUrl));
                resolved = nom.optString("display_name", "");
            }
            if (resolved == null || resolved.trim().isEmpty()) {
                resolved = String.format(Locale.US, "%.5f, %.5f", lat, lon);
            }
            String extra = source.extra(lat, lon);
            String full = "Địa chỉ theo " + point.label() + ": " + resolved.trim() + (extra.isEmpty() ? "" : (". " + extra));
            edit.putString("w_addr_summary", full)
                .putString("w_addr_detail", full + String.format(Locale.US, "\nTọa độ: %.5f, %.5f", lat, lon));
        });
    }

    private int citySearch;

    void searchCity(final String query, final java.util.function.Consumer<List<String[]>> onResult) {
        final int request = ++citySearch;
        enqueue(() -> {
            List<String[]> found = new ArrayList<>();
            try {
                String url = "https://geocoding-api.open-meteo.com/v1/search?name="
                        + URLEncoder.encode(query, "UTF-8") + "&count=6&language=vi&format=json";
                JSONObject root = new JSONObject(source.get(url));
                JSONArray arr = root.optJSONArray("results");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        String name = o.optString("name", "");
                        String admin = o.optString("admin1", "");
                        String country = o.optString("country", "");
                        String label = name + (admin.isEmpty() ? "" : ", " + admin)
                                + (country.isEmpty() ? "" : ", " + country);
                        double lat = o.optDouble("latitude", Double.NaN), lon = o.optDouble("longitude", Double.NaN);
                        if (!name.trim().isEmpty() && WidgetLocation.valid(lat, lon)) {
                            found.add(new String[]{label, String.valueOf(lat), String.valueOf(lon)});
                        }
                    }
                }
            } catch (Throwable ignored) {}
            postUi(() -> {
                if (!closed && request == citySearch) onResult.accept(found);
            });
        });
    }

    // =========================================================================
    //  HELPERS
    // =========================================================================

    private void notifyUi(UpdateCallback cb, String key) {
        if (cb != null) postUi(() -> cb.onUpdated(key));
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "application/json");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static double parseDouble(String s, double fallback) {
        try { return Double.parseDouble(s); } catch (Throwable e) { return fallback; }
    }

    private static String nowHm() {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
    }

    private static String formatShortDate(String iso) {
        if (iso == null || iso.length() < 10) return iso;
        return iso.substring(8, 10) + "/" + iso.substring(5, 7);
    }

    private static String weatherCodeVi(int code) {
        switch (code) {
            case 0: return "Trời quang";
            case 1: return "Ít mây";
            case 2: return "Mây rải rác";
            case 3: return "Nhiều mây";
            case 45: case 48: return "Sương mù";
            case 51: case 53: case 55: return "Mưa phùn";
            case 56: case 57: return "Mưa phùn lạnh";
            case 61: return "Mưa nhẹ";
            case 63: return "Mưa vừa";
            case 65: return "Mưa to";
            case 66: case 67: return "Mưa lạnh";
            case 71: case 73: case 75: case 77: return "Tuyết rơi";
            case 80: return "Mưa rào nhẹ";
            case 81: return "Mưa rào vừa";
            case 82: return "Mưa rào rất to";
            case 95: return "Giông bão";
            case 96: case 99: return "Giông kèm mưa đá";
            default: return "Mây thay đổi";
        }
    }

    private static String aqiLevelVi(int aqi) {
        if (aqi < 0) return "Chưa rõ";
        if (aqi <= 50) return "Tốt";
        if (aqi <= 100) return "Trung bình";
        if (aqi <= 150) return "Kém cho nhóm nhạy cảm";
        if (aqi <= 200) return "Kém";
        if (aqi <= 300) return "Rất xấu";
        return "Nguy hại";
    }

    // =========================================================================
    //  TIỆN ÍCH ONLINE MỞ RỘNG (NHỊP SỐNG TOÀN CẢNH & TRA CỨU NHANH)
    // =========================================================================

    private static final long TTL_MEDIUM_MS = 30 * 60_000L;
    private static final long TTL_SHORT_MS = 10 * 60_000L;
    private static final long TTL_DAILY_MS = 4 * 60 * 60_000L;

    private String getCached(String prefKey, String def) {
        return prefs.getString(prefKey, def);
    }

    boolean hasCachedKey(String sumKey) {
        String v = prefs.getString(sumKey, "");
        return v != null && !v.trim().isEmpty() && !v.startsWith("Không tải được");
    }

    private void runFetch(final String widgetKey, final String tsKey, long ttlMs, boolean force,
                          final UpdateCallback cb, final java.util.concurrent.Callable<OnlineExtraFetchers.FetchResult> task,
                          final String sumKey, final String detKey) {
        long now = System.currentTimeMillis();
        if (!force && now - prefs.getLong(tsKey, 0L) < ttlMs && hasCachedKey(sumKey)) {
            return;
        }
        enqueue(() -> {
            try {
                OnlineExtraFetchers.FetchResult res = task.call();
                if (!active()) return;
                if (res != null && res.summary != null && !res.summary.isEmpty()) {
                    prefs.edit()
                            .putString(sumKey, res.summary)
                            .putString(detKey, res.detail)
                            .putLong(tsKey, System.currentTimeMillis())
                            .apply();
                    notifyUi(cb, widgetKey);
                }
            } catch (Throwable err) {
                if (active() && force && !hasCachedKey(sumKey)) {
                    String msg = err.getMessage() != null ? err.getMessage() : "lỗi kết nối mạng";
                    prefs.edit()
                            .putString(sumKey, "Không tải được dữ liệu (" + msg + ")")
                            .putString(detKey, "Không tải được dữ liệu: " + msg + ". Vui lòng kiểm tra kết nối mạng rồi bấm Cập nhật.")
                            .apply();
                }
                notifyUi(cb, widgetKey);
            }
        });
    }

    // The schedule follows Weather until explicitly overridden. Changing this widget
    // never calls setCity(), changes weather coordinates or asks for new permissions.
    static final String OUTAGE_FOLLOW = "weather";
    static final String OUTAGE_GPS = "gps";
    private static final String OUTAGE_MODE = "w_outage_mode_v2";
    private int outageRequest;
    private String outagePending;
    private String outageError, outageErrorFor;
    interface ScheduleLoader { OnlineExtraFetchers.FetchResult fetch(String province) throws Exception; }
    ScheduleLoader scheduleLoader = OnlineExtraFetchers::fetchOutages;

    String outageMode() { return prefs.getString(OUTAGE_MODE,OUTAGE_FOLLOW); }

    void selectOutage(String mode) {
        if (!active()) return;
        if (!OUTAGE_FOLLOW.equals(mode) && !OUTAGE_GPS.equals(mode)
                && !OutageProvince.NAMES.containsKey(mode)) return;
        outageRequest++;
        outagePending = null;
        outageError = null;
        prefs.edit().putString(OUTAGE_MODE,mode)
                .remove("w_outage_slug").remove("w_outage_day")
                .remove("w_outage_sum").remove("w_outage_det").remove("w_outage_ts").apply();
    }

    private String outageTarget() {
        String mode = outageMode();
        if (!OUTAGE_FOLLOW.equals(mode)) return mode;
        if (isUseGps() && (prefs.contains("w_use_gps") || !prefs.contains("w_city_name"))) return OUTAGE_GPS;
        String slug = OutageProvince.resolve(prefs.getString("w_city_name",""));
        return slug == null ? "" : slug;
    }

    private String rememberedProvince() {
        String own = prefs.getString("w_outage_gps_province","");
        if (OutageProvince.NAMES.containsKey(own) &&
                prefs.getLong("w_outage_gps_at",0) >= prefs.getLong("w_last_gps_ts",0)) return own;
        String place = prefs.getString("w_last_gps_place","").trim();
        if (!place.isEmpty()) return OutageProvince.resolve(place);
        return null;
    }

    private String provinceAt(double lat,double lon) {
        try {
            Geocoder geocoder = new Geocoder(context,new Locale("vi","VN"));
            List<Address> results = geocoder.getFromLocation(lat,lon,1);
            if (results == null || results.isEmpty()) return null;
            Address address = results.get(0);
            if (address.getCountryCode() != null && !"VN".equalsIgnoreCase(address.getCountryCode())) return "";
            String slug = OutageProvince.resolve(address.getAdminArea() == null
                    ? address.getLocality() : address.getAdminArea());
            return slug == null ? "" : slug;
        } catch (Exception unavailable) { return null; }
    }

    private String locateOutage() {
        Location location = getLastKnownLocationSafe();
        if (location != null) {
            String live = provinceAt(location.getLatitude(),location.getLongitude());
            if (live != null) return live;
        }
        String saved = rememberedProvince();
        if (saved != null) return saved;
        if (hasSavedGpsLocation()) {
            double lat = parseDouble(prefs.getString("w_last_gps_lat",""),Double.NaN);
            double lon = parseDouble(prefs.getString("w_last_gps_lon",""),Double.NaN);
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) return provinceAt(lat,lon);
        }
        return null;
    }

    private String outageSlug() {
        String target = outageTarget();
        return OUTAGE_GPS.equals(target) ? rememberedProvince() : target;
    }

    String outageTitle() {
        if (outageError != null && outageTarget().equals(outageErrorFor)) return "Lịch cắt điện";
        String name = OutageProvince.NAMES.get(outageSlug());
        return name == null ? "Lịch cắt điện" : "Lịch cắt điện ("+name+")";
    }

    private boolean hasSchedule(String slug) {
        return slug != null && OutageProvince.NAMES.containsKey(slug)
                && slug.equals(prefs.getString("w_outage_slug",""))
                && OutageProvince.today().equals(prefs.getString("w_outage_day",""))
                && prefs.contains("w_outage_det") && prefs.contains("w_outage_sum");
    }

    String getOutageSummary() {
        if (outageError != null && outageTarget().equals(outageErrorFor)) return outageError;
        if (hasSchedule(outageSlug())) return prefs.getString("w_outage_sum","");
        if (outagePending != null) return outageTitle()+": đang kiểm tra";
        return outageTitle()+(OutageProvince.NAMES.containsKey(outageSlug())
                ? ": chạm đúp để kiểm tra" : ": hãy chọn tỉnh/thành hoặc dùng GPS");
    }

    String getOutageDetail() {
        if (outageError != null && outageTarget().equals(outageErrorFor)) return outageError;
        return hasSchedule(outageSlug()) ? prefs.getString("w_outage_det","") : getOutageSummary();
    }

    void refreshOutage(boolean force, UpdateCallback cb) {
        String target = outageTarget();
        if (!active() || (!force && target.equals(outagePending))) return;
        final int request = ++outageRequest;
        outagePending = target;
        String mode = outageMode();
        enqueue(() -> {
            boolean gps = OUTAGE_GPS.equals(target);
            String slug = gps ? locateOutage() : target;
            String day = OutageProvince.today();
            OnlineExtraFetchers.FetchResult result = null;
            String error = null;
            long age = System.currentTimeMillis()-prefs.getLong("w_outage_ts",0L);
            if (!OutageProvince.NAMES.containsKey(slug)) {
                error = "Lịch cắt điện: chưa xác định được tỉnh/thành hỗ trợ. Hãy chọn tỉnh/thành theo dõi.";
            } else if (force || !hasSchedule(slug) || age < 0 || age >= 30*60_000L) {
                try {
                    if (!active()) return;
                    result = scheduleLoader.fetch(slug);
                } catch (Exception unavailable) {
                    error = "Không tải được lịch cắt điện "+OutageProvince.NAMES.get(slug)+". Vui lòng thử lại.";
                }
            }
            OnlineExtraFetchers.FetchResult response = result;
            String problem = error;
            postUi(() -> {
                if (executor.isShutdown() || request != outageRequest) return;
                outagePending = null;
                if (!mode.equals(outageMode()) || !target.equals(outageTarget())) return;
                if (!day.equals(OutageProvince.today())) { refreshOutage(true,cb); return; }
                SharedPreferences.Editor edit = prefs.edit();
                if (gps && OutageProvince.NAMES.containsKey(slug)) {
                    edit.putString("w_outage_gps_province",slug)
                            .putLong("w_outage_gps_at",System.currentTimeMillis());
                }
                outageError = problem;
                outageErrorFor = target;
                if (response != null) {
                    edit.putString("w_outage_sum",response.summary)
                            .putString("w_outage_det",response.detail)
                            .putString("w_outage_slug",slug).putString("w_outage_day",day)
                            .putLong("w_outage_ts",System.currentTimeMillis());
                }
                edit.apply();
                if (cb != null) cb.onUpdated("#outage");
            });
        });
    }

    String getFuelSummary() { return getCached("w_fuel_sum", "Giá xăng dầu hôm nay: chạm đúp để cập nhật"); }
    String getFuelDetail() { return getCached("w_fuel_det", getFuelSummary()); }
    void refreshFuel(boolean force, UpdateCallback cb) {
        runFetch("#fuel", "w_fuel_ts", TTL_DAILY_MS, force, cb, OnlineExtraFetchers::fetchFuel, "w_fuel_sum", "w_fuel_det");
    }

    String getStocksSummary() { return getCached("w_stocks_sum", "Chứng khoán (VN-Index): chạm đúp để cập nhật"); }
    String getStocksDetail() { return getCached("w_stocks_det", getStocksSummary()); }
    void refreshStocks(boolean force, UpdateCallback cb) {
        final String watch = prefs.getString("w_stocks_watch", "FPT,VNM,VCB");
        runFetch("#stocks", "w_stocks_ts", TTL_SHORT_MS, force, cb, () -> OnlineExtraFetchers.fetchStocks(watch), "w_stocks_sum", "w_stocks_det");
    }

    // One normal-radius snapshot for the tile and the dialog. Coordinates stay
    // in memory; the stored summary is not enough to recreate route controls.
    private static final class NearbyLoad {
        final boolean forced;
        String scope, notice;
        long timestamp;
        NearbyMap.Page page;
        Results dialog;
        NearbyLoad(boolean force, Results results) { forced = force; dialog = results; }
    }
    private NearbyLoad pendingNearby, recentNearby;

    private boolean nearbyFresh() {
        long ts = prefs.getLong("w_nearby_ts", 0);
        long age = System.currentTimeMillis() - ts;
        return ts > 0 && age >= 0 && age < TTL_SHORT_MS && prefs.getBoolean("w_nearby_v4", false)
                && !prefs.getString("w_nearby_sum", "").trim().isEmpty()
                && !prefs.getString("w_nearby_det", "").trim().isEmpty();
    }

    String getNearbySummary() {
        synchronized (prefs) {
            if (pendingNearby != null && (pendingNearby.forced || !nearbyFresh()))
                return "Đang tải địa điểm và trạm xe buýt…";
            return scopedText(NEARBY, "w_nearby_sum", "Quanh đây: địa điểm trong 500 m, xe buýt trong 650 m. Chạm đúp để tải");
        }
    }
    String getNearbyDetail() { return scopedText(NEARBY, "w_nearby_det", getNearbySummary()); }
    interface Results { void show(WidgetLocation center, String status, NearbyMap.Page page); }

    // Opening is not another explicit refresh. Join a Home load, or display the
    // same fresh page (including a legitimate empty result) until a refresh.
    void openNearby(UpdateCallback cb, Results results) {
        if (!active()) return;
        synchronized (prefs) {
            if (closed) return;
            if (pendingNearby != null) {
                pendingNearby.dialog = results;
                return;
            }
            WidgetLocation point = WidgetLocation.selected(prefs, false);
            if (point != null && recentNearby != null && point.scope.equals(recentNearby.scope)
                    && point.scope.equals(prefs.getString("w_nearby_scope", ""))
                    && nearbyFresh() && recentNearby.timestamp == prefs.getLong("w_nearby_ts", 0)) {
                results.show(point, recentNearby.notice, recentNearby.page);
                return;
            }
        }
        refreshNearby(true, cb, results);
    }

    void refreshNearby(boolean force, UpdateCallback cb) {
        refreshNearby(force, cb, null);
    }

    void refreshNearby(boolean force, UpdateCallback cb, Results results) {
        NearbyLoad load = new NearbyLoad(force, results);
        synchronized (prefs) {
            if (!active() || (!force && requests.containsKey(NEARBY))) return;
            pendingNearby = load;
            if (force) recentNearby = null;
        }
        scoped(NEARBY, force, TTL_SHORT_MS, k -> {
            WidgetLocation point;
            boolean valid;
            synchronized (prefs) {
                if (pendingNearby != load) return;
                pendingNearby = null;
                point = WidgetLocation.selected(prefs, false);
                valid = load.page != null && point != null && point.scope.equals(load.scope)
                        && point.scope.equals(prefs.getString("w_nearby_scope", "")) && nearbyFresh();
                if (valid) {
                    load.timestamp = prefs.getLong("w_nearby_ts", 0);
                    recentNearby = load;
                } else if (!nearbyFresh()) recentNearby = null;
            }
            Results dialog = load.dialog;
            load.dialog = null;
            if (cb != null) cb.onUpdated(k);
            if (dialog == null) return;
            if (!load.forced && load.scope == null && (point == null || nearbyFresh())) {
                // An automatic request may have used only the persisted text.
                // Reuse the matching page, or recover route controls after restart.
                openNearby(cb, dialog);
                return;
            }
            dialog.show(point, valid ? load.notice : getNearbyDetail(), valid ? load.page : null);
        }, (point, region, edit) -> {
            load.page = null;
            OnlineExtraFetchers.FetchResult result = source.nearby(point.lat, point.lon);
            String center = "Tìm quanh " + resolvePlaceLabel(point) + ". ";
            load.notice = center;
            load.scope = point.scope;
            load.page = result.nearby;
            edit.putBoolean("w_nearby_v4", true).remove("w_nearby_error")
                .putString("w_nearby_sum", result.summary + " " + center.trim())
                .putString("w_nearby_det", center + result.detail);
        });
    }

    // Expanding is an explicit, one-shot user action. It cannot populate
    // the normal 500/650 m tile with out-of-range results.
    void expandNearby(WidgetLocation point, Results results) {
        if (closed) return;
        enqueue(() -> {
            NearbyMap.Page page = null;
            String status = "Tìm quanh " + point.label() + ". ";
            try {
                page = source.nearbyWide(point.lat,point.lon).nearby;
                if (page == null) throw new NearbyMap.Failure(0);
            } catch (Exception e) {
                status += e instanceof NearbyMap.Failure ? e.getMessage() : "Không tải được bản đồ mở rộng. Hãy thử lại.";
            }
            final NearbyMap.Page snapshot = page;
            final String text = status;
            postUi(() -> {
                if (closed) return;
                if (point.scope.equals(currentScope(NEARBY))) results.show(point, text, snapshot);
                else results.show(null, "Khu vực đã thay đổi. Hãy làm mới.", null);
            });
        });
    }

    String getInterestSummary() { return getCached("w_interest_sum", "Lãi suất tiết kiệm: chạm đúp để xem 6–12 tháng"); }
    String getInterestDetail() { return getCached("w_interest_det", getInterestSummary()); }
    void refreshInterest(boolean force, UpdateCallback cb) {
        runFetch("#interest", "w_interest_ts", TTL_DAILY_MS, force, cb, OnlineExtraFetchers::fetchInterest, "w_interest_sum", "w_interest_det");
    }

    String getHoroscopeSummary() { return getCached("w_horo_sum", "Tử vi 12 cung hôm nay: chạm đúp để xem"); }
    String getHoroscopeDetail() { return getCached("w_horo_det", getHoroscopeSummary()); }
    void refreshHoroscope(boolean force, UpdateCallback cb) {
        final int idx = prefs.getInt("w_horo_sign", 0);
        runFetch("#horoscope", "w_horo_ts", TTL_DAILY_MS, force, cb, () -> OnlineExtraFetchers.fetchHoroscope(idx), "w_horo_sum", "w_horo_det");
    }

    String getTvSummary() { return getCached("w_tv_sum", "Lịch truyền hình VTV: chạm đúp để xem hôm nay"); }
    String getTvDetail() { return getCached("w_tv_det", getTvSummary()); }
    void refreshTv(boolean force, UpdateCallback cb) {
        final String ch = prefs.getString("w_tv_channel", "VTV1");
        runFetch("#tv", "w_tv_ts", TTL_DAILY_MS, force, cb, () -> OnlineExtraFetchers.fetchTvSchedule(ch), "w_tv_sum", "w_tv_det");
    }

    String getNewsBriefSummary() { return getCached("w_news_sum", "Điểm tin nhanh: chạm đúp để nghe 5 tin nóng"); }
    String getNewsBriefDetail() { return getCached("w_news_det", getNewsBriefSummary()); }
    void refreshNewsBrief(boolean force, UpdateCallback cb) {
        final int idx = prefs.getInt("w_news_cat", 0);
        runFetch("#news_brief", "w_news_ts", TTL_MEDIUM_MS, force, cb, () -> OnlineExtraFetchers.fetchNewsBrief(idx), "w_news_sum", "w_news_det");
    }

    String getWikiSummary() { return getCached("w_wiki_sum", "Tra cứu Wikipedia: chạm đúp để hỏi từ khóa"); }
    String getWikiDetail() { return getCached("w_wiki_det", getWikiSummary()); }
    void searchWiki(final String query, UpdateCallback cb) {
        runFetch("#wiki", "w_wiki_ts", 0L, true, cb, () -> OnlineExtraFetchers.fetchWiki(query), "w_wiki_sum", "w_wiki_det");
    }

    String getLotterySummary() { return scopedText(LOTTERY, "w_lot_sum", "Kết quả Xổ số 3 miền: chạm đúp để xem"); }
    String getLotteryDetail() { return scopedText(LOTTERY, "w_lot_det", getLotterySummary()); }
    private static final long LOTTERY_TTL_MS = 2 * 60_000L;
    private LotteryResults recentLottery;

    int lotteryRegion() { return prefs.getInt("w_lot_region", 0); }

    LotteryResults currentLottery() {
        synchronized (prefs) {
            long age = System.currentTimeMillis() - prefs.getLong("w_lot_ts", 0);
            return recentLottery != null && recentLottery.region == lotteryRegion()
                    && !requests.containsKey(LOTTERY) && age >= 0 && age < LOTTERY_TTL_MS
                    && currentScope(LOTTERY).equals(prefs.getString("w_lot_scope", "")) ? recentLottery : null;
        }
    }

    interface LotteryCallback { void show(LotteryResults results, String error); }

    void refreshLottery(boolean force, UpdateCallback cb) { refreshLottery(force, cb, null); }

    void refreshLottery(boolean force, UpdateCallback cb, LotteryCallback detail) {
        // The same scoped token owns the tile and its dialog. Never deliver an obsolete
        // response after a region switch, retry or widget teardown.
        class Load implements ScopedLoader, UpdateCallback {
            OnlineExtraFetchers.FetchResult result;
            String error;
            @Override public void load(WidgetLocation point, int region, SharedPreferences.Editor edit) throws Exception {
                try {
                    if (regionName(region).isEmpty()) throw new IllegalArgumentException();
                    result = source.lottery(region);
                    edit.putString("w_lot_sum", result.summary)
                        .putString("w_lot_det", regionName(region) + ". " + result.detail);
                } catch (Exception failure) {
                    String status = failure.getMessage();
                    error = status != null && status.matches("HTTP [0-9]{3}") ? " (" + status + ")" : "";
                    throw failure;
                }
            }
            @Override public void onUpdated(String key) {
                if (error != null) recentLottery = null;
                else if (result != null) recentLottery = result.lottery;
                if (cb != null) cb.onUpdated(key);
                if (detail != null) detail.show(currentLottery(), error == null ? "" : error);
            }
        }
        Load request = new Load();
        scoped(LOTTERY, force, LOTTERY_TTL_MS, request, request);
    }

    String getFootballSummary() { return getCached("w_fb_sum", "Bóng đá hôm nay: chạm đúp để xem tỷ số & lịch đá"); }
    String getFootballDetail() { return getCached("w_fb_det", getFootballSummary()); }
    void refreshFootball(boolean force, UpdateCallback cb) {
        runFetch("#football", "w_fb_ts", TTL_SHORT_MS, force, cb, OnlineExtraFetchers::fetchFootball, "w_fb_sum", "w_fb_det");
    }
}
