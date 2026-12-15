package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Các hàm dùng chung: cài đặt, đọc thời gian, sắp xếp tên, thư viện nhạc, danh sách phát. */
public class Mm {

    public static final String PREFS = "meridian_music";

    private static volatile Context sAppCtx;

    public static SharedPreferences prefs(Context c) {
        if (c != null && sAppCtx == null) sAppCtx = c.getApplicationContext();
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ----- Chữ -----

    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "").replace('đ', 'd');
    }

    /** Tên bài từ đường dẫn: bỏ thư mục và đuôi tệp. */
    public static String nameOf(String path) {
        if (path == null) return "";
        String n = path;
        int s = n.lastIndexOf('/');
        if (s >= 0) n = n.substring(s + 1);
        if (n.startsWith("content:")) return "Tệp được mở từ ứng dụng khác";
        int d = n.lastIndexOf('.');
        return d > 0 ? n.substring(0, d) : n;
    }

    // ----- Thời gian -----

    /** Đọc thời lượng: "3 phút 20 giây", "1 giờ 5 phút". */
    public static String spoken(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(" giờ ");
        if (m > 0) b.append(m).append(" phút ");
        if (h == 0 && (sec > 0 || m == 0)) b.append(sec).append(" giây");
        return b.toString().trim();
    }

    /** Hiển thị 3:20 hoặc 1:05:09. */
    public static String clock(long ms) {
        long s = Math.max(0, ms) / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%d:%02d", m, sec);
    }

    // ----- Tệp âm thanh -----

    public static final String[] EXTS = {
            // Âm thanh
            ".mp3", ".mp2", ".mpga", ".m4a", ".m4b", ".aac", ".adts", ".wav", ".wave", ".flac", ".ogg", ".oga",
            ".opus", ".weba", ".amr", ".awb", ".3gp", ".3gpp", ".mka", ".wma", ".aif", ".aiff", ".aifc",
            ".ac3", ".eac3", ".ec3", ".dts", ".ape", ".wv", ".tta", ".mpc", ".dsf", ".dff", ".caf",
            ".mid", ".midi", ".xmf", ".mxmf", ".rtttl", ".rtx", ".ota", ".imy",
            // Video: phát phần tiếng (kể cả video 4K)
            ".mp4", ".m4v", ".mkv", ".webm", ".mov", ".avi", ".ts", ".m2ts", ".mts", ".flv", ".f4v",
            ".3g2", ".wmv", ".asf", ".mpg", ".mpeg", ".vob", ".ogv", ".divx"};

    /** Đuôi tệp viết hoa để đọc, ví dụ "APE". */
    public static String extName(String path) {
        int d = path.lastIndexOf('.');
        return d < 0 ? "này" : path.substring(d + 1).toUpperCase(Locale.ROOT);
    }

    public static boolean isAudio(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : EXTS) if (n.endsWith(e)) return true;
        return false;
    }

    private static final Pattern NUM = Pattern.compile("(\\d+)");

    private static String fastName(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        String base = i >= 0 ? path.substring(i + 1) : path;
        return Normalizer.isNormalized(base, Normalizer.Form.NFC) ? base : Normalizer.normalize(base, Normalizer.Form.NFC);
    }

    /** Sắp xếp như người đọc: Bài 2 trước Bài 10, rồi theo bảng chữ cái tiếng Việt (tối ưu không cấp phát File). */
    public static final Comparator<String> NATURAL = new Comparator<String>() {
        final Collator vi = Collator.getInstance(new Locale("vi", "VN"));

        {
            vi.setStrength(Collator.PRIMARY);
        }

        public int compare(String a, String b) {
            String n1 = fastName(a);
            String n2 = fastName(b);
            Matcher m1 = NUM.matcher(n1), m2 = NUM.matcher(n2);
            if (m1.find() && m2.find()) {
                try {
                    long x = Long.parseLong(m1.group(1)), y = Long.parseLong(m2.group(1));
                    if (x != y && n1.substring(0, m1.start()).equalsIgnoreCase(n2.substring(0, m2.start()))) {
                        return x < y ? -1 : 1;
                    }
                } catch (Exception ignored) {
                }
            }
            return vi.compare(n1, n2);
        }
    };

    /** Phát hiện tất cả bộ nhớ ngoài (Bộ nhớ trong, Thẻ nhớ SD, USB OTG). */
    public static List<File> storageRoots(Context c) {
        List<File> roots = new ArrayList<>();
        File primary = storageRoot();
        if (primary != null && primary.isDirectory()) roots.add(primary);
        if (c != null) {
            try {
                File[] dirs = c.getExternalFilesDirs(null);
                if (dirs != null) {
                    for (File d : dirs) {
                        if (d == null) continue;
                        String p = d.getAbsolutePath();
                        int idx = p.indexOf("/Android/data/");
                        if (idx > 0) {
                            File vol = new File(p.substring(0, idx));
                            if (vol.isDirectory() && vol.canRead() && !roots.contains(vol)) roots.add(vol);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        File st = new File("/storage");
        File[] vols = st.listFiles();
        if (vols != null) {
            for (File v : vols) {
                String n = v.getName();
                if ("emulated".equals(n) || "self".equals(n)) continue;
                if (v.isDirectory() && v.canRead() && !roots.contains(v)) roots.add(v);
            }
        }
        return roots;
    }

    /** Các bài trong một thư mục (không gồm thư mục con), đã sắp xếp. */
    public static List<String> audioIn(File dir) {
        List<String> out = new ArrayList<>();
        File[] fl = dir == null ? null : dir.listFiles();
        if (fl == null) return out;
        for (File f : fl) if (f.isFile() && !f.getName().startsWith(".") && isAudio(f.getName())) out.add(f.getPath());
        Collections.sort(out, NATURAL);
        return out;
    }

    /** Thư mục con (không ẩn), đã sắp xếp. */
    public static List<File> subDirs(File dir) {
        List<File> out = new ArrayList<>();
        File[] fl = dir == null ? null : dir.listFiles();
        if (fl == null) return out;
        for (File f : fl) if (f.isDirectory() && !f.getName().startsWith(".")) out.add(f);
        Collections.sort(out, new Comparator<File>() {
            public int compare(File a, File b) { return NATURAL.compare(a.getPath(), b.getPath()); }
        });
        return out;
    }

    public static File storageRoot() {
        return Environment.getExternalStorageDirectory();
    }

    // ----- Thư viện (MediaStore) -----

    public static class Track {
        public String path, title, artist, album;
        public long duration, added, modified;
    }

    private static final Map<String, Track> scanCache = new HashMap<>();

    private static final Map<String, Track> library = new HashMap<>();
    private static List<Track> libraryList = new ArrayList<>();

    /** Quét thư viện nhạc của máy. Gọi ở luồng nền. */
    public static synchronized List<Track> scan(Context c) {
        List<Track> out = new ArrayList<>();
        Cursor cu = null;
        try {
            String[] cols = {MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_ADDED,
                    MediaStore.Audio.Media.DATE_MODIFIED};
            cu = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                    MediaStore.Audio.Media.DURATION + " > 5000", null, null);
            java.util.Set<String> alive = new java.util.HashSet<>();
            while (cu != null && cu.moveToNext()) {
                String path = cu.getString(0);
                if (path == null) continue;
                long mod = cu.getLong(6);
                alive.add(path);
                Track cached = scanCache.get(path);
                if (cached != null && cached.modified == mod) {
                    out.add(cached);
                    continue;
                }
                Track t = new Track();
                t.path = path;
                t.title = cu.getString(1);
                if (t.title == null || t.title.trim().length() == 0) t.title = nameOf(t.path);
                t.artist = cu.getString(2);
                if (t.artist == null || t.artist.contains("<unknown>")) t.artist = "";
                t.album = cu.getString(3);
                if (t.album == null) t.album = "";
                t.duration = cu.getLong(4);
                t.added = cu.getLong(5);
                t.modified = mod;
                scanCache.put(path, t);
                out.add(t);
            }
            scanCache.keySet().retainAll(alive);
            pruneMissingEntries(c);
        } catch (Exception e) {
            MmInit.log(c, "Quét thư viện", MmInit.stack(e), false);
        } finally {
            if (cu != null) cu.close();
        }
        // Video trong máy (phát phần tiếng)
        cu = null;
        if (prefs(c).getBoolean("lib_video", true)) try {
            String[] cols = {MediaStore.Video.Media.DATA, MediaStore.Video.Media.TITLE,
                    MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_ADDED};
            cu = c.getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols,
                    MediaStore.Video.Media.DURATION + " > 5000", null, null);
            while (cu != null && cu.moveToNext()) {
                Track t = new Track();
                t.path = cu.getString(0);
                if (t.path == null) continue;
                t.title = cu.getString(1);
                if (t.title == null || t.title.trim().length() == 0) t.title = nameOf(t.path);
                t.artist = "";
                t.album = "Video";
                t.duration = cu.getLong(2);
                t.added = cu.getLong(3);
                out.add(t);
            }
        } catch (Exception e) {
            // Chưa có quyền đọc video thì bỏ qua
        } finally {
            if (cu != null) cu.close();
        }
        final Collator vi = Collator.getInstance(new Locale("vi", "VN"));
        vi.setStrength(Collator.PRIMARY);
        Collections.sort(out, new Comparator<Track>() {
            public int compare(Track a, Track b) { return vi.compare(a.title, b.title); }
        });
        loadOverrides(c);
        for (Track t : out) applyOverride(t);
        allList = out;
        return applyFilter(c);
    }

    // ----- Thông tin bài người dùng đã sửa (dùng ngay, kể cả khi máy chưa quét lại) -----

    private static Map<String, MmTag.Meta> overrides;

    public static synchronized void loadOverrides(Context c) {
        if (overrides != null) return;
        overrides = new HashMap<>();
        try {
            JSONObject o = new JSONObject(prefs(c).getString("meta_overrides", "{}"));
            JSONArray names = o.names();
            for (int i = 0; names != null && i < names.length(); i++) {
                String p = names.getString(i);
                JSONObject j = o.getJSONObject(p);
                MmTag.Meta m = new MmTag.Meta();
                m.title = j.optString("t", "");
                m.artist = j.optString("a", "");
                m.composer = j.optString("c", "");
                m.albumArtist = j.optString("aa", "");
                m.lyrics = j.optString("ly", "");
                m.album = j.optString("al", "");
                m.year = j.optString("y", "");
                m.genre = j.optString("g", "");
                m.track = j.optString("n", "");
                overrides.put(p, m);
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized MmTag.Meta override(String path) {
        return overrides == null ? null : overrides.get(path);
    }

    public static synchronized void saveOverride(Context c, String path, MmTag.Meta m) {
        loadOverrides(c);
        MmTag.Meta keep = m.copy();
        keep.art = null; // không giữ ảnh trong bộ nhớ
        overrides.put(path, keep);
        try {
            JSONObject o = new JSONObject(prefs(c).getString("meta_overrides", "{}"));
            JSONObject j = new JSONObject();
            j.put("t", m.title).put("a", m.artist).put("c", m.composer).put("aa", m.albumArtist).put("ly", m.lyrics).put("al", m.album).put("y", m.year).put("g", m.genre).put("n", m.track);
            o.put(path, j);
            prefs(c).edit().putString("meta_overrides", o.toString()).apply();
        } catch (Exception ignored) {
        }
        Track t = library.get(path);
        if (t != null) applyOverride(t);
    }

    private static void applyOverride(Track t) {
        MmTag.Meta m = overrides == null ? null : overrides.get(t.path);
        if (m == null) return;
        if (m.title.length() > 0) t.title = m.title;
        t.artist = m.artist;
        t.album = m.album;
    }

    // ----- Chọn thư mục cho thư viện: thư mục bị bỏ thì bài trong đó không vào thư viện -----

    private static List<Track> allList = new ArrayList<>();

    /** Lọc lại thư viện theo các thư mục đang bỏ (không cần quét lại). */
    public static synchronized List<Track> applyFilter(Context c) {
        List<String> ex = stringList(c, "lib_excluded");
        List<Track> out = new ArrayList<>();
        for (Track t : allList) if (!excluded(t.path, ex)) out.add(t);
        library.clear();
        for (Track t : out) library.put(t.path, t);
        libraryList = out;
        return out;
    }

    private static boolean excluded(String path, List<String> ex) {
        String dir = new File(path).getParent();
        if (dir == null) return false;
        for (String e : ex) if (dir.equals(e) || dir.startsWith(e + "/")) return true;
        return false;
    }

    /** Các thư mục có nhạc (kể cả thư mục đang bỏ), xếp theo số bài nhiều trước. */
    public static synchronized List<String[]> folderStats() {
        final Map<String, Integer> count = new HashMap<>();
        for (Track t : allList) {
            String d = new File(t.path).getParent();
            if (d == null) continue;
            Integer n = count.get(d);
            count.put(d, n == null ? 1 : n + 1);
        }
        List<String> dirs = new ArrayList<>(count.keySet());
        Collections.sort(dirs, new Comparator<String>() {
            public int compare(String a, String b) {
                int d = count.get(b) - count.get(a);
                return d != 0 ? d : NATURAL.compare(a, b);
            }
        });
        List<String[]> out = new ArrayList<>();
        for (String d : dirs) out.add(new String[]{d, String.valueOf(count.get(d))});
        return out;
    }

    /** Đường dẫn ngắn để đọc: bỏ phần đầu bộ nhớ trong. */
    public static String shortDir(String dir) {
        String root = storageRoot().getPath();
        if (dir.equals(root)) return "Bộ nhớ trong";
        if (dir.startsWith(root + "/")) return dir.substring(root.length() + 1).replace("/", ", ");
        return dir;
    }

    public static synchronized List<Track> library() {
        return new ArrayList<>(libraryList);
    }

    /** Thông tin bài theo đường dẫn (từ thư viện), hoặc null. */
    public static synchronized Track track(String path) {
        if (MmOnlineExtractor.isOnlineUri(path)) {
            MmOnlineExtractor.OnlineTrack om = MmOnlineExtractor.loadMeta(sAppCtx, path);
            if (om != null) {
                Track t = new Track();
                t.path = path;
                t.title = om.title.isEmpty() ? path : om.title;
                t.artist = om.artist.isEmpty() ? om.sourceName() : om.artist;
                t.album = om.sourceName();
                t.duration = om.durationMs;
                return t;
            }
        }
        Track t = library.get(path);
        if (t != null) return t;
        MmTag.Meta m = overrides == null ? null : overrides.get(path);
        if (m == null || m.title.length() == 0) return null;
        t = new Track();
        t.path = path;
        t.title = m.title;
        t.artist = m.artist;
        t.album = m.album;
        return t;
    }

    /** Tên bài để đọc: tên trong thư viện, hoặc tên tệp. */
    public static String title(String path) {
        Track t = track(path);
        return t != null ? t.title : nameOf(path);
    }

    // ----- Danh sách phát (lưu dạng JSON trong cài đặt) -----

    public static final String FAV = "Yêu thích";

    /** Tên các danh sách phát, "Yêu thích" luôn đứng đầu. */
    public static List<String> playlistNames(Context c) {
        List<String> out = new ArrayList<>();
        out.add(FAV);
        try {
            JSONObject o = new JSONObject(prefs(c).getString("playlists", "{}"));
            JSONArray names = o.names();
            List<String> rest = new ArrayList<>();
            if (names != null) for (int i = 0; i < names.length(); i++) if (!FAV.equals(names.getString(i))) rest.add(names.getString(i));
            Collections.sort(rest, NATURAL);
            out.addAll(rest);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<String> playlist(Context c, String name) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONObject(prefs(c).getString("playlists", "{}")).optJSONArray(name);
            if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void savePlaylist(Context c, String name, List<String> items) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("playlists", "{}"));
            JSONArray a = new JSONArray();
            for (String s : items) a.put(s);
            o.put(name, a);
            prefs(c).edit().putString("playlists", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static void deletePlaylist(Context c, String name) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("playlists", "{}"));
            o.remove(name);
            prefs(c).edit().putString("playlists", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static void renamePlaylist(Context c, String from, String to) {
        List<String> items = playlist(c, from);
        deletePlaylist(c, from);
        savePlaylist(c, to, items);
    }

    public static boolean isFav(Context c, String path) {
        return playlist(c, FAV).contains(path);
    }

    public static boolean toggleFav(Context c, String path) {
        List<String> l = playlist(c, FAV);
        boolean on = !l.remove(path);
        if (on) l.add(0, path);
        savePlaylist(c, FAV, l);
        return on;
    }

    /** Thêm bài vào danh sách. Trả về false nếu đã có. */
    public static boolean addTo(Context c, String name, List<String> paths) {
        List<String> l = playlist(c, name);
        boolean any = false;
        for (String p : paths) {
            if (!l.contains(p)) {
                l.add(p);
                any = true;
            }
        }
        savePlaylist(c, name, l);
        return any;
    }

    // ----- Nghe gần đây, số lần nghe -----

    public static void recordPlay(Context c, String path) {
        List<String> r = stringList(c, "recent");
        r.remove(path);
        r.add(0, path);
        while (r.size() > 100) r.remove(r.size() - 1);
        saveStringList(c, "recent", r);
        try {
            JSONObject o = new JSONObject(prefs(c).getString("play_counts", "{}"));
            o.put(path, o.optInt(path) + 1);
            prefs(c).edit().putString("play_counts", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static List<String> recent(Context c) {
        return stringList(c, "recent");
    }

    /** Nghe nhiều nhất, tối đa 100 bài. */
    public static List<String> mostPlayed(Context c) {
        final List<String> out = new ArrayList<>();
        try {
            final JSONObject o = new JSONObject(prefs(c).getString("play_counts", "{}"));
            JSONArray names = o.names();
            if (names != null) for (int i = 0; i < names.length(); i++) out.add(names.getString(i));
            Collections.sort(out, new Comparator<String>() {
                public int compare(String a, String b) { return o.optInt(b) - o.optInt(a); }
            });
        } catch (Exception ignored) {
        }
        return out.size() > 100 ? new ArrayList<>(out.subList(0, 100)) : out;
    }

    public static List<String> stringList(Context c, String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void saveStringList(Context c, String key, List<String> l) {
        JSONArray a = new JSONArray();
        for (String s : l) a.put(s);
        prefs(c).edit().putString(key, a.toString()).apply();
    }

    /** Bỏ các bài không còn tồn tại khỏi danh sách. */
    public static List<String> existing(List<String> l) {
        List<String> out = new ArrayList<>();
        for (String p : l) if (isAvailableEntry(p)) out.add(p);
        return out;
    }

    static boolean isAvailableEntry(String path) {
        return path != null && !path.isEmpty()
                && (MmOnlineExtractor.isOnlineUri(path) || path.startsWith("content:") || new File(path).exists());
    }

    /** Tự dọn đường dẫn đã bị xoá khỏi máy trong danh sách nghe dở. */
    private static void pruneMissingEntries(Context c) {
        try {
            SharedPreferences p = prefs(c);
            JSONObject res = new JSONObject(p.getString("resume", "{}"));
            JSONArray names = res.names();
            boolean changed = false;
            for (int i = 0; names != null && i < names.length(); i++) {
                String k = names.getString(i);
                if (!isAvailableEntry(k)) {
                    res.remove(k);
                    changed = true;
                }
            }
            if (changed) p.edit().putString("resume", res.toString()).apply();
        } catch (Exception ignored) {}
    }
}
