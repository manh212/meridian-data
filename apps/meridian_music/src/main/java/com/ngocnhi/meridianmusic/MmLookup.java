package com.ngocnhi.meridianmusic;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tự tìm thông tin bài hát trên mạng: kho nhạc Apple (iTunes), Deezer và MusicBrainz.
 * Gọi ở luồng nền.
 */
public class MmLookup {

    public static List<MmTag.Meta> search(final String query) {
        List<MmTag.Meta> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        final String q = query == null ? "" : query.trim();
        if (q.length() == 0) return out;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            java.util.List<java.util.concurrent.Future<List<MmTag.Meta>>> futs = new ArrayList<>();
            futs.add(pool.submit(() -> { List<MmTag.Meta> r = new ArrayList<>(); itunes(q, "VN", r, new HashSet<>()); return r; }));
            futs.add(pool.submit(() -> { List<MmTag.Meta> r = new ArrayList<>(); deezer(q, r, new HashSet<>()); return r; }));
            futs.add(pool.submit(() -> { List<MmTag.Meta> r = new ArrayList<>(); itunes(q, "US", r, new HashSet<>()); return r; }));
            futs.add(pool.submit(() -> { List<MmTag.Meta> r = new ArrayList<>(); musicBrainz(q, r, new HashSet<>()); return r; }));
            long deadline = System.currentTimeMillis() + 7000L;
            for (java.util.concurrent.Future<List<MmTag.Meta>> fut : futs) {
                long left = Math.max(100L, deadline - System.currentTimeMillis());
                try {
                    List<MmTag.Meta> part = fut.get(left, java.util.concurrent.TimeUnit.MILLISECONDS);
                    for (MmTag.Meta m : part) add(m, out, seen);
                } catch (Exception ignored) {
                    fut.cancel(true);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return out;
    }

    /** Gợi ý chữ để tìm, lấy từ tên bài hoặc tên tệp (bỏ số thứ tự, đuôi tệp, chữ thừa). */
    public static String guessQuery(String title, String artist, String fileName) {
        String t = title == null ? "" : title.trim();
        if (t.length() == 0 && fileName != null) t = fileName;
        t = t.replaceAll("\\.[A-Za-z0-9]{2,4}$", "")
                .replaceAll("[_]+", " ")
                .replaceAll("\\[[^\\]]*\\]", " ")
                .replaceAll("(?i)\\((official|lyrics?|audio|video|mv|hd|4k|karaoke)[^)]*\\)", " ")
                .replaceAll("(?i)\\b(official (music )?video|lyrics? video|official audio|mv|hd|4k)\\b", " ")
                .replaceAll("^\\s*\\d{1,3}\\s*[-.)]\\s*", "")
                .replaceAll("\\s+", " ").trim();
        if (artist != null && artist.trim().length() > 0 && !Mm.fold(t).contains(Mm.fold(artist.trim()))) {
            t = t + " " + artist.trim();
        }
        return t;
    }

    /**
     * Tìm người sáng tác (nhạc sĩ) theo tên bài trên MusicBrainz.
     * Trả về chuỗi rỗng nếu không thấy.
     */
    public static String composer(String title, String artist) {
        try {
            String t = title.replaceAll("\\(.*?\\)|\\[.*?\\]", " ").trim();
            if (t.length() == 0) return "";
            String agent = "MeridianMusic/1.0 ( com.ngocnhi.meridianmusic )";
            String url = "https://musicbrainz.org/ws/2/work/?fmt=json&limit=10&query="
                    + URLEncoder.encode("work:\"" + t.replace("\"", "") + "\"", "UTF-8");
            JSONArray works = new JSONObject(get(url, agent)).optJSONArray("works");
            String want = Mm.fold(t);
            int checked = 0;
            for (int i = 0; works != null && i < works.length() && checked < 4; i++) {
                if (Thread.currentThread().isInterrupted()) return "";
                JSONObject w = works.getJSONObject(i);
                if (!Mm.fold(w.optString("title", "")).equals(want)) continue;
                checked++;
                String who = writers(w.optJSONArray("relations"));
                if (who.length() == 0) {
                    Thread.sleep(1100); // MusicBrainz cho 1 lần hỏi mỗi giây
                    if (Thread.currentThread().isInterrupted()) return "";
                    JSONObject full = new JSONObject(get("https://musicbrainz.org/ws/2/work/" + w.getString("id")
                            + "?fmt=json&inc=artist-rels", agent));
                    who = writers(full.optJSONArray("relations"));
                }
                if (who.length() > 0) return who;
                if (checked < 4) Thread.sleep(1100);
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    /** Tải ảnh bìa (tối đa 3 MB). Lỗi thì trả về null. */
    public static byte[] download(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(6000);
            InputStream in = c.getInputStream();
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) {
                    b.write(buf, 0, r);
                    if (b.size() > 3 * 1024 * 1024) return null;
                }
                return b.size() > 0 ? b.toByteArray() : null;
            } finally {
                in.close();
                c.disconnect();
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Lấy tên nhạc sĩ, người viết lời từ quan hệ của tác phẩm. */
    private static String writers(JSONArray rel) {
        List<String> names = new ArrayList<>();
        for (int i = 0; rel != null && i < rel.length(); i++) {
            JSONObject r = rel.optJSONObject(i);
            if (r == null) continue;
            String type = r.optString("type", "");
            if (!type.equals("composer") && !type.equals("writer") && !type.equals("lyricist")) continue;
            JSONObject a = r.optJSONObject("artist");
            String n = a == null ? "" : a.optString("name", "");
            if (n.length() > 0 && !names.contains(n)) names.add(n);
        }
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(n);
        }
        return sb.toString();
    }

    // ----- Apple -----

    private static void itunes(String q, String country, List<MmTag.Meta> out, Set<String> seen) {
        try {
            String url = "https://itunes.apple.com/search?media=music&entity=song&limit=20&country=" + country
                    + "&term=" + URLEncoder.encode(q, "UTF-8");
            JSONArray arr = new JSONObject(get(url, null)).optJSONArray("results");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                MmTag.Meta m = new MmTag.Meta();
                m.title = o.optString("trackName", "");
                m.artist = o.optString("artistName", "");
                m.album = o.optString("collectionName", "");
                m.albumArtist = o.optString("collectionArtistName", "");
                String art = o.optString("artworkUrl100", "");
                if (art.length() > 0) m.artUrl = art.replace("100x100bb", "600x600bb");
                String d = o.optString("releaseDate", "");
                m.year = d.length() >= 4 ? d.substring(0, 4) : "";
                m.genre = o.optString("primaryGenreName", "");
                int n = o.optInt("trackNumber", 0);
                m.track = n > 0 ? String.valueOf(n) : "";
                m.source = "Apple";
                add(m, out, seen);
            }
        } catch (Exception ignored) {
        }
    }

    // ----- Deezer -----

    private static void deezer(String q, List<MmTag.Meta> out, Set<String> seen) {
        try {
            String url = "https://api.deezer.com/search?limit=20&q=" + URLEncoder.encode(q, "UTF-8");
            JSONArray arr = new JSONObject(get(url, null)).optJSONArray("data");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                MmTag.Meta m = new MmTag.Meta();
                m.title = o.optString("title", "");
                JSONObject ar = o.optJSONObject("artist");
                if (ar != null) m.artist = ar.optString("name", "");
                JSONObject al = o.optJSONObject("album");
                if (al != null) {
                    m.album = al.optString("title", "");
                    m.artUrl = al.optString("cover_xl", "");
                }
                m.source = "Deezer";
                add(m, out, seen);
            }
        } catch (Exception ignored) {
        }
    }

    // ----- MusicBrainz -----

    private static void musicBrainz(String q, List<MmTag.Meta> out, Set<String> seen) {
        try {
            String url = "https://musicbrainz.org/ws/2/recording/?fmt=json&limit=20&query=" + URLEncoder.encode(q, "UTF-8");
            JSONArray arr = new JSONObject(get(url, "MeridianMusic/1.0 ( com.ngocnhi.meridianmusic )")).optJSONArray("recordings");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                MmTag.Meta m = new MmTag.Meta();
                m.title = o.optString("title", "");
                StringBuilder ar = new StringBuilder();
                JSONArray ac = o.optJSONArray("artist-credit");
                for (int k = 0; ac != null && k < ac.length(); k++) {
                    JSONObject c = ac.getJSONObject(k);
                    ar.append(c.optString("name", "")).append(c.optString("joinphrase", ""));
                }
                m.artist = ar.toString().trim();
                JSONArray rel = o.optJSONArray("releases");
                if (rel != null && rel.length() > 0) {
                    JSONObject r = rel.getJSONObject(0);
                    m.album = r.optString("title", "");
                    String d = r.optString("date", "");
                    if (d.length() >= 4) m.year = d.substring(0, 4);
                }
                if (m.year.length() == 0) {
                    String d = o.optString("first-release-date", "");
                    if (d.length() >= 4) m.year = d.substring(0, 4);
                }
                JSONArray tags = o.optJSONArray("tags");
                if (tags != null && tags.length() > 0) m.genre = tags.getJSONObject(0).optString("name", "");
                m.source = "MusicBrainz";
                add(m, out, seen);
            }
        } catch (Exception ignored) {
        }
    }

    private static void add(MmTag.Meta m, List<MmTag.Meta> out, Set<String> seen) {
        if (m.title.length() == 0) return;
        String key = (m.title + "|" + m.artist + "|" + m.album).toLowerCase(Locale.ROOT);
        String same = "ta:" + Mm.fold(m.title + "|" + m.artist);
        // Deezer chỉ bổ sung bài Apple chưa có, tránh trùng
        if (m.source.equals("Deezer") && seen.contains(same)) return;
        seen.add(same);
        if (seen.add(key)) out.add(m);
    }

    private static String get(String url, String agent) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/json");
        if (agent != null) c.setRequestProperty("User-Agent", agent);
        InputStream in = c.getInputStream();
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            return b.toString("UTF-8");
        } finally {
            in.close();
            c.disconnect();
        }
    }
}
