package vn.meridian.instrumental;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Manages the user's downloaded SoundFont (.sf2 / .sf3) library on disk.
 * Supports unlimited storage (including custom external/SD/OTG folders),
 * tracks which repository items have already been downloaded so they are
 * automatically hidden from store listings, and restores them if deleted.
 */
public final class SoundFontLibrary {
    private static final String PREFS_NAME = "meridian_instrumental_sf";
    private static final String KEY_CUSTOM_DIR = "custom_sf_dir";
    private static final String INDEX_FILE = "downloaded_index.json";

    private final Context context;
    private final SharedPreferences prefs;
    private final Map<String, List<String>> downloadedIndex = new HashMap<>();

    public SoundFontLibrary(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        loadIndex();
    }

    public File getStorageDir() {
        String custom = prefs.getString(KEY_CUSTOM_DIR, null);
        if (custom != null && !custom.trim().isEmpty()) {
            File dir = new File(custom);
            if ((dir.exists() && dir.isDirectory()) || dir.mkdirs()) {
                return dir;
            }
        }
        File ext = context.getExternalFilesDir("soundfonts");
        if (ext != null && (ext.exists() || ext.mkdirs())) {
            return ext;
        }
        File internal = new File(context.getFilesDir(), "meridian_instrumental/soundfonts");
        if (!internal.exists()) internal.mkdirs();
        return internal;
    }

    public void setCustomStorageDir(File dir) {
        if (dir == null) {
            prefs.edit().remove(KEY_CUSTOM_DIR).apply();
        } else {
            if (!dir.exists()) dir.mkdirs();
            prefs.edit().putString(KEY_CUSTOM_DIR, dir.getAbsolutePath()).apply();
        }
        loadIndex();
    }

    public boolean hasCustomStorageDir() {
        String custom = prefs.getString(KEY_CUSTOM_DIR, null);
        return custom != null && !custom.trim().isEmpty();
    }

    public synchronized boolean isItemDownloaded(String repoId, String itemId) {
        String key = itemKey(repoId, itemId);
        List<String> files = downloadedIndex.get(key);
        if (files == null || files.isEmpty()) return false;
        File dir = getStorageDir();
        boolean anyExists = false;
        for (String rel : files) {
            File f = new File(rel);
            if (!f.isAbsolute()) f = new File(dir, rel);
            if (f.isFile() && f.length() > 0) {
                anyExists = true;
                break;
            }
        }
        if (!anyExists) {
            downloadedIndex.remove(key);
            saveIndex();
        }
        return anyExists;
    }

    private static byte[] digest(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            java.security.MessageDigest hash = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int size;
            while ((size = in.read(buf)) >= 0) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy kiểm tra");
                hash.update(buf,0,size);
            }
            return hash.digest();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    static File existingCopy(File added,List<File> candidates) throws IOException {
        byte[] expected=null;
        for (File f:candidates) {
            if (!f.isFile() || f.length()!=added.length() || f.getCanonicalFile().equals(added.getCanonicalFile())) continue;
            if (expected==null) expected=digest(added);
            if (Arrays.equals(expected,digest(f))) return f;
        }
        return null;
    }

    public synchronized void markItemDownloaded(String repoId, String itemId, List<File> savedFiles) {
        String key = itemKey(repoId, itemId);
        File dir = getStorageDir();
        String dirPrefix = dir.getAbsolutePath() + File.separator;
        List<String> paths = new ArrayList<>();
        for (File f : savedFiles) {
            String abs = f.getAbsolutePath();
            if (abs.startsWith(dirPrefix)) {
                paths.add(abs.substring(dirPrefix.length()));
            } else {
                paths.add(abs);
            }
        }
        downloadedIndex.put(key, paths);
        saveIndex();
    }

    public synchronized boolean deleteSoundFont(File file, SoundFontSynth synth) {
        if (file == null) return false;
        if (synth != null) synth.evict(file);
        boolean deleted = !file.exists() || file.delete();
        if (deleted) {
            pruneMissingFromIndex();
        }
        return deleted;
    }

    public synchronized List<File> listLocalSoundFonts() {
        List<File> out = new ArrayList<>();
        collectSoundFonts(getStorageDir(), out, 0);
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return out;
    }

    public static boolean isSoundFontFileName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".sf2") || lower.endsWith(".sf3");
    }

    public synchronized File findSoundFontByPathOrName(String pathOrName) {
        if (pathOrName == null || pathOrName.trim().isEmpty()) return null;
        File direct = new File(pathOrName);
        if (direct.isFile()) return direct;
        File inDir = new File(getStorageDir(), pathOrName);
        if (inDir.isFile()) return inDir;
        for (File f : listLocalSoundFonts()) {
            if (f.getName().equalsIgnoreCase(pathOrName)) return f;
        }
        return null;
    }

    public synchronized long totalLibraryBytes() {
        long total = 0L;
        for (File f : listLocalSoundFonts()) {
            total += f.length();
        }
        return total;
    }

    private void collectSoundFonts(File dir, List<File> out, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 4) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File child : children) {
            if (child.isDirectory()) {
                collectSoundFonts(child, out, depth + 1);
            } else if (child.isFile() && isSoundFontFileName(child.getName()) && child.length() > 0) {
                out.add(child);
            }
        }
    }

    private void pruneMissingFromIndex() {
        File dir = getStorageDir();
        boolean changed = false;
        Iterator<Map.Entry<String, List<String>>> it = downloadedIndex.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, List<String>> e = it.next();
            boolean any = false;
            for (String rel : e.getValue()) {
                File f = new File(rel);
                if (!f.isAbsolute()) f = new File(dir, rel);
                if (f.isFile() && f.length() > 0) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                it.remove();
                changed = true;
            }
        }
        if (changed) saveIndex();
    }

    private File indexFile() {
        return new File(getStorageDir(), INDEX_FILE);
    }

    private synchronized void loadIndex() {
        downloadedIndex.clear();
        File f = indexFile();
        if (!f.isFile()) return;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 8L * 1024L * 1024L)];
            int read = 0;
            while (read < buf.length) {
                int n = in.read(buf, read, buf.length - read);
                if (n < 0) break;
                read += n;
            }
            JSONObject root = new JSONObject(new String(buf, 0, read, StandardCharsets.UTF_8));
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                JSONArray arr = root.optJSONArray(k);
                if (arr == null) continue;
                List<String> files = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    String s = arr.optString(i, "");
                    if (!s.isEmpty()) files.add(s);
                }
                if (!files.isEmpty()) downloadedIndex.put(k, files);
            }
        } catch (IOException | JSONException ignored) {}
    }

    private synchronized void saveIndex() {
        File dir = getStorageDir();
        if (!dir.exists()) dir.mkdirs();
        JSONObject root = new JSONObject();
        try {
            for (Map.Entry<String, List<String>> e : downloadedIndex.entrySet()) {
                JSONArray arr = new JSONArray();
                for (String s : e.getValue()) arr.put(s);
                root.put(e.getKey(), arr);
            }
            File tmp = new File(dir, INDEX_FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(root.toString().getBytes(StandardCharsets.UTF_8));
            }
            File target = indexFile();
            if (target.exists()) target.delete();
            tmp.renameTo(target);
        } catch (IOException | JSONException ignored) {}
    }


    // ---- Favorite Presets (1-tap quick picker across any SoundFont) ----

    public static final class FavoritePreset {
        public final String filePath;
        public final int bank;
        public final int preset;
        public final String displayName;

        public FavoritePreset(String filePath, int bank, int preset, String displayName) {
            this.filePath = filePath;
            this.bank = bank;
            this.preset = preset;
            this.displayName = displayName;
        }

        public String key() {
            return filePath + "|" + bank + "|" + preset;
        }
    }

    private File favoritesFile() {
        return new File(context.getFilesDir(), "soundfont_favorites.json");
    }

    public synchronized List<FavoritePreset> listFavoritePresets() {
        List<FavoritePreset> out = new ArrayList<>();
        File f = favoritesFile();
        if (!f.isFile()) return out;
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) baos.write(buf, 0, n);
            JSONArray arr = new JSONArray(baos.toString("UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String fp = o.optString("filePath", "");
                if (!fp.isEmpty() && new File(fp).isFile()) {
                    out.add(new FavoritePreset(fp, o.optInt("bank", 0),
                            o.optInt("preset", 0), o.optString("name", "Preset")));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public synchronized boolean isFavoritePreset(String filePath, int bank, int preset) {
        String key = filePath + "|" + bank + "|" + preset;
        for (FavoritePreset fp : listFavoritePresets()) {
            if (fp.key().equals(key)) return true;
        }
        return false;
    }

    public synchronized boolean toggleFavoritePreset(String filePath, int bank, int preset, String displayName) {
        List<FavoritePreset> list = listFavoritePresets();
        String key = filePath + "|" + bank + "|" + preset;
        boolean added = true;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key().equals(key)) {
                list.remove(i);
                added = false;
            }
        }
        if (added) {
            list.add(0, new FavoritePreset(filePath, bank, preset, displayName));
        }
        try {
            JSONArray arr = new JSONArray();
            for (FavoritePreset fp : list) {
                JSONObject o = new JSONObject();
                o.put("filePath", fp.filePath);
                o.put("bank", fp.bank);
                o.put("preset", fp.preset);
                o.put("name", fp.displayName);
                arr.put(o);
            }
            try (FileOutputStream out = new FileOutputStream(favoritesFile())) {
                out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
        return added;
    }

    public static String itemKey(String repoId, String itemId) {
        return repoId + "|" + itemId;
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) return "Chưa rõ dung lượng";
        if (bytes < 1024L) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String sanitizeFilename(String raw, String fallbackExt) {
        String name = raw == null ? "soundfont" : raw.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_");
        while (name.startsWith(".")) name = name.substring(1);
        if (name.isEmpty()) name = "soundfont";
        if (name.length() > 160) name = name.substring(0, 160);
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".sf2") && !lower.endsWith(".sf3") && !lower.endsWith(".zip")
                && !lower.endsWith(".rar") && !lower.endsWith(".7z") && !lower.endsWith(".gz")) {
            if (fallbackExt != null && !fallbackExt.isEmpty()) {
                name = name + fallbackExt;
            }
        }
        return name;
    }

    public synchronized Map<String, List<File>> listLocalSoundFontsByCategory() {
        Map<String, List<File>> result = new java.util.LinkedHashMap<>();
        Set<String> seenInIndex = new HashSet<>();
        File dir = getStorageDir();
        for (Map.Entry<String, List<String>> e : downloadedIndex.entrySet()) {
            String key = e.getKey();
            int sep = key.indexOf('|');
            String catId = sep > 0 ? key.substring(0, sep) : "gm_full";
            List<File> bucket = result.get(catId);
            for (String rel : e.getValue()) {
                File f = new File(rel);
                if (!f.isAbsolute()) f = new File(dir, rel);
                if (f.isFile() && f.length() > 0) {
                    String abs = f.getAbsolutePath();
                    seenInIndex.add(abs);
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        result.put(catId, bucket);
                    }
                    boolean dup = false;
                    for (File existing : bucket) {
                        if (existing.getAbsolutePath().equals(abs)) { dup = true; break; }
                    }
                    if (!dup) bucket.add(f);
                }
            }
        }
        for (File local : listLocalSoundFonts()) {
            if (!seenInIndex.contains(local.getAbsolutePath())) {
                List<File> imp = result.get("local_imported");
                if (imp == null) {
                    imp = new ArrayList<>();
                    result.put("local_imported", imp);
                }
                imp.add(local);
            }
        }
        return result;
    }

    public synchronized String findCategoryForFile(String filePath) {
        if (filePath == null || filePath.trim().isEmpty()) return "builtin";
        File target = new File(filePath);
        String targetAbs = target.getAbsolutePath();
        File dir = getStorageDir();
        String fallbackCat = null;
        for (Map.Entry<String, List<String>> e : downloadedIndex.entrySet()) {
            String key = e.getKey();
            int sep = key.indexOf('|');
            String catId = sep > 0 ? key.substring(0, sep) : "gm_full";
            for (String rel : e.getValue()) {
                File f = new File(rel);
                if (!f.isAbsolute()) f = new File(dir, rel);
                if (f.getAbsolutePath().equals(targetAbs) || f.getName().equalsIgnoreCase(target.getName())) {
                    if (!"gm_full".equals(catId)) return catId;
                    fallbackCat = catId;
                }
            }
        }
        if (fallbackCat != null) return fallbackCat;
        return "local_imported";
    }

    public static Set<String> collectDownloadedKeys(SoundFontLibrary library, String repoId, List<SoundFontCatalog.Item> items) {
        Set<String> downloaded = new HashSet<>();
        for (SoundFontCatalog.Item item : items) {
            if (library.isItemDownloaded(repoId, item.id)) {
                downloaded.add(item.id);
            }
        }
        return downloaded;
    }
}
