package vn.meridian.instrumental;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live, unlimited, HIGH-QUALITY-ONLY SoundFont catalog client (14 verified repositories).
 * Supports direct .sf2/.sf3 files plus automatic pure-Java extraction of .zip, .7z, .tar.xz, .tar.gz, and .tar.bz2 archives.
 * Low-quality / retro few-MB banks are automatically filtered out.
 */
public final class SoundFontCatalog {
    private static final String USER_AGENT = "MeridianStudio/3.0 (Android)";

    public static final String REPO_CURATED_HQ = "curated_hq";
    public static final String REPO_FREEPATS_HQ = "freepats_hq";
    public static final String REPO_IA_541_GM_HQ = "ia_541_gm_hq";
    public static final String REPO_IA_SC88PRO_HQ = "ia_sc88pro_hq";
    public static final String REPO_HF_MECHAI_HQ = "hf_mechai_hq";
    public static final String REPO_IA_HARDWARE_SYNTHS = "ia_hardware_synths";
    public static final String REPO_HF_SOUNDFONTS4U = "hf_soundfonts4u";
    public static final String REPO_IA_2019_HQ = "ia_2019_hq";
    public static final String REPO_IA_STUDIO_PERCUSSION = "ia_studio_percussion";
    public static final String REPO_SCOREDIT_MUSESCORE = "scoredit_musescore";
    public static final String REPO_MARMOOO_HQ = "marmooo_hq";
    public static final String REPO_ASIAN_TRADITIONAL = "asian_traditional";
    public static final String REPO_MUSIC_SKILL_CC0 = "music_skill_cc0";
    public static final String REPO_MUSE_SOUNDS_SOLO = "muse_sounds_solo";
    public static final String REPO_ELECTRONIC_DRUMS = "electronic_drums";

    private static final long MIN_GM_SF2_BYTES = 50L * 1024L * 1024L;     // >= 50 MB for full GM SF2
    private static final long MIN_MECHAI_SF2_BYTES = 25L * 1024L * 1024L; // >= 25 MB for orchestra/metal/drum SF2
    private static final long MIN_HF_SF2_BYTES = 1L * 1024L * 1024L;     // >= 15 MB for solo/studio SF2
    private static final long MIN_PERC_SF2_BYTES = 25L * 1024L * 1024L;   // >= 25 MB for studio percussion SF2

    private static final Set<String> MARMOOO_HQ_BANKS = new HashSet<>(Arrays.asList(
            "ColomboGMGS2_V16.0",
            "SGM-v2.01-NicePianosGuitarsBass-V1.2",
            "SGM-V2.01",
            "FluidR3_v3.1",
            "FatBoy_v0.790",
            "Alex's_gm_v1.3",
            "GeneralUser_GS_v2.0.3",
            "Airfont_380_final",
            "GeneralUser_GS_v1.472"
    ));

    public static final class RepoInfo {
        public final String id;
        public final String title;
        public final String subtitle;
        public final boolean supportsRemoteSearch;
        public final boolean supportsPaging;
        public final boolean hasSubfolders;

        RepoInfo(String id, String title, String subtitle,
                 boolean supportsRemoteSearch, boolean supportsPaging, boolean hasSubfolders) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.supportsRemoteSearch = supportsRemoteSearch;
            this.supportsPaging = supportsPaging;
            this.hasSubfolders = hasSubfolders;
        }
    }

    public static final class Item {
        public final String repoId;
        public final String id;
        public final String name;
        public final String author;
        public final String license;
        public final String format;
        public final long sizeBytes;
        public final String downloadUrl;
        public final String detailUrl;
        public final boolean isFolder;
        public final String folderKey;

        public Item(String repoId, String id, String name, String author, String license,
                    String format, long sizeBytes, String downloadUrl, String detailUrl,
                    boolean isFolder, String folderKey) {
            this.repoId = repoId;
            this.id = id;
            this.name = name;
            this.author = author == null ? "" : author;
            this.license = license == null ? "" : license;
            this.format = format == null ? "sf2" : format;
            this.sizeBytes = sizeBytes;
            this.downloadUrl = downloadUrl;
            this.detailUrl = detailUrl;
            this.isFolder = isFolder;
            this.folderKey = folderKey;
        }

        public String suggestedFileName() {
            if (downloadUrl != null && !downloadUrl.isEmpty()) {
                String path = downloadUrl;
                int q = path.indexOf('?');
                if (q >= 0) path = path.substring(0, q);
                int slash = path.lastIndexOf('/');
                if (slash >= 0 && slash + 1 < path.length()) {
                    String seg = urlDecode(path.substring(slash + 1));
                    String low = seg.toLowerCase(Locale.ROOT);
                    if (low.endsWith(".sf2") || low.endsWith(".sf3")
                            || low.endsWith(".zip") || low.endsWith(".7z")
                            || low.endsWith(".tar.xz") || low.endsWith(".txz")
                            || low.endsWith(".tar.gz") || low.endsWith(".tgz")
                            || low.endsWith(".tar.bz2") || low.endsWith(".tbz2") || low.endsWith(".bz2")) {
                        return seg;
                    }
                }
            }
            return name;
        }

        public String displayLabel() {
            StringBuilder sb = new StringBuilder(name);
            if (isFolder) {
                if (!license.isEmpty()) sb.append(" · ").append(license);
                return sb.toString();
            }
            if (sizeBytes > 0) sb.append(" · ").append(SoundFontLibrary.formatBytes(sizeBytes));
            if (!format.isEmpty()) sb.append(" · ").append(format.toUpperCase(Locale.ROOT));
            if (!license.isEmpty()) sb.append(" · ").append(license);
            return sb.toString();
        }
    }

    public static final class PageResult {
        public final List<Item> items;
        public final boolean hasMore;
        public final int nextPage;

        public PageResult(List<Item> items, boolean hasMore, int nextPage) {
            this.items = items;
            this.hasMore = hasMore;
            this.nextPage = nextPage;
        }
    }

    private static volatile boolean staticLoaded = false;
    private static final List<RepoInfo> staticCategories = new ArrayList<>();
    private static final Map<String, List<Item>> staticByCategory = new LinkedHashMap<>();
    private static final List<Item> allStaticItems = new ArrayList<>();

    private SoundFontCatalog() {}

    public static synchronized void init(Context ctx) {
        if (staticLoaded || ctx == null) return;
        try (InputStream in = ctx.getAssets().open("soundfont_catalog.json");
             BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[16384];
            int n;
            while ((n = br.read(buf)) >= 0) sb.append(buf, 0, n);
            JSONObject root = new JSONObject(sb.toString());
            JSONArray cats = root.optJSONArray("categories");
            JSONArray arr = root.optJSONArray("items");
            staticCategories.clear();
            staticByCategory.clear();
            allStaticItems.clear();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String cat = o.optString("cat", "gm_full");
                    String id = o.optString("id", "");
                    String name = o.optString("name", "");
                    String author = o.optString("author", "");
                    String lic = o.optString("lic", "");
                    String fmt = o.optString("fmt", "sf2");
                    long size = o.optLong("size", -1L);
                    String dl = o.isNull("dl") ? null : o.optString("dl", null);
                    String detail = o.isNull("detail") ? null : o.optString("detail", null);
                    Item item = new Item(cat, id, name, author, lic, fmt, size, dl, detail, false, null);
                    allStaticItems.add(item);
                    List<Item> bucket = staticByCategory.get(cat);
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        staticByCategory.put(cat, bucket);
                    }
                    bucket.add(item);
                }
            }
            if (cats != null) {
                for (int i = 0; i < cats.length(); i++) {
                    JSONObject c = cats.getJSONObject(i);
                    String id = c.optString("id", "");
                    String title = c.optString("title", id);
                    List<Item> bucket = staticByCategory.get(id);
                    int count = bucket == null ? 0 : bucket.size();
                    if (count > 0) {
                        staticCategories.add(new RepoInfo(id, title,
                                count + " mẫu âm thanh · Bấm để xem và tải từng tiếng",
                                false, false, false));
                    }
                }
            }
            staticLoaded = true;
        } catch (Exception ignored) {
        }
    }

    public static List<RepoInfo> listInstrumentCategories(Context ctx) {
        init(ctx);
        return staticCategories.isEmpty() ? listRepositories() : new ArrayList<>(staticCategories);
    }

    public static int totalStaticCount(Context ctx) {
        init(ctx);
        return allStaticItems.size();
    }

    public static String categoryTitle(Context ctx, String catId) {
        if ("builtin".equals(catId)) return "Tiếng có sẵn (26 nhạc cụ)";
        if ("favorites".equals(catId)) return "Tiếng đàn yêu thích";
        if ("local_imported".equals(catId)) return "Bộ tổng hợp / Tự nhập";
        if (catId != null && catId.startsWith("bank:")) {
            return "Bộ tổng hợp: " + new java.io.File(catId.substring(5)).getName();
        }
        init(ctx);
        for (RepoInfo r : staticCategories) {
            if (r.id.equals(catId)) return r.title;
        }
        return catId == null ? "Tiếng có sẵn" : catId;
    }

    public static List<Item> getAllStaticItems(Context ctx) {
        init(ctx);
        return new ArrayList<>(allStaticItems);
    }

    public static List<RepoInfo> listRepositories() {
        List<RepoInfo> repos = new ArrayList<>();
        repos.add(new RepoInfo(REPO_CURATED_HQ,
                "Bộ SoundFont Chất Lượng Cao Tuyển Chọn (28 bộ)",
                "Crisis GM 1.6GB, Muse Sounds Harp 1.17GB, Orpheus, Live HQ 836MB, Sonatina Orchestra, Tyros 4, Arachno, Z-Doc...",
                false, false, false));
        repos.add(new RepoInfo(REPO_FREEPATS_HQ,
                "FreePats Studio (Giấy phép theo từng bộ — Tự giải nén 7z & tar.xz)",
                "Salamander Grand Piano 1.27GB, 5 bộ Electric Guitar FSBS, MuldjordKit trống mộc, FreePatsGM, Piano/Guitar/Harp...",
                false, false, true));
        repos.add(new RepoInfo(REPO_IA_541_GM_HQ,
                "Internet Archive — Kho 541 GM Cao Cấp (~93 GB, 195 bộ >= 50 MB)",
                "Từ 50 MB đến 1,98 GB (Musica 1.7, Crisis GM, DSoundFont Gaming, Orpheus, YFMX6, Montage...) — tải lẻ trực tiếp",
                false, false, false));
        repos.add(new RepoInfo(REPO_IA_SC88PRO_HQ,
                "Internet Archive — Roland SC-88 Pro Complete (8,48 GB · 18 bộ)",
                "18 bộ SF2 lớn chia sẵn theo từng nhóm đàn (Bass 1.34GB, Syn Lead, Ensemble, Pad...) — tải lẻ từng bộ",
                false, false, false));
        repos.add(new RepoInfo(REPO_HF_MECHAI_HQ,
                "Hugging Face — Mechai1230 Studio & Orchestra Pack (6,16 GB)",
                "Advanced Orchestra Strings 586MB, Shreddage II Metal 344MB, Addictive Drums 2 281MB, Guitars for Metal...",
                false, false, false));
        repos.add(new RepoInfo(REPO_IA_HARDWARE_SYNTHS,
                "Internet Archive — Kho Synth & Workstation Phần Cứng (5,4 GB)",
                "Roland JV-1010, Korg X3R, Korg X5DR, E-MU Soundfonts (1.75GB), Korg 01X (1.51GB), SampleCell (919MB)",
                false, false, false));
        repos.add(new RepoInfo(REPO_HF_SOUNDFONTS4U,
                "Hugging Face — SoundFonts4U (nhạc cụ đơn và tổng hợp)",
                "Từ 16 MB đến 1,23 GB (Piano, Guitar, Dàn nhạc, GM) — có bộ tiếng gọn nhẹ",
                false, false, false));
        repos.add(new RepoInfo(REPO_IA_2019_HQ,
                "Internet Archive — Tuyển Tập SF2 Cao Cấp 2019 (34 bộ >= 50 MB)",
                "Từ 50 MB đến 553 MB (Tyros 4, Timbres of Heaven, FatBoy, SGM, FluidR3...) — tải lẻ từng bộ",
                false, false, false));
        repos.add(new RepoInfo(REPO_IA_STUDIO_PERCUSSION,
                "Internet Archive — Bộ Gõ & Trống Phòng Thu (>= 25 MB)",
                "ProjectSAM World Percussion, Westgate Studios Percussion — tải lẻ từng bộ",
                false, false, false));
        repos.add(new RepoInfo(REPO_SCOREDIT_MUSESCORE,
                "MuseScore General — 113 Gói Nhạc Cụ Lẻ (MIT, SF3)",
                "Tải riêng từng cây đàn chất lượng cao (Grand Piano, Guitar, Violin...) qua CDN nhanh",
                false, false, false));
        repos.add(new RepoInfo(REPO_MARMOOO_HQ,
                "marmooo/free-soundfonts — 9 Bộ GM2 Cao Cấp (Tải từng đàn)",
                "ColomboGMGS2 (886 đàn), SGM NicePianos, FluidR3, FatBoy, GeneralUser GS 2.0.3...",
                false, false, true));
        repos.add(new RepoInfo(REPO_ASIAN_TRADITIONAL,
                "Nhạc cụ Dân tộc & Á Đông Thu Mẫu Thật (SF2)",
                "Đàn tranh (Guzheng), Đàn nhị (Erhu), Đàn tỳ bà (Pipa), Tam thập lục (Yangqin), Sáo trúc (Dizi), Koto, Shamisen, Sitar...",
                false, false, false));
        repos.add(new RepoInfo(REPO_MUSIC_SKILL_CC0,
                "VCSL / VSCO 2 CE / Karoryfer — Bộ Thu Mẫu CC0 Chuẩn Studio",
                "Đàn tranh VCSL 3 kỹ thuật (295MB), Đàn nhị Erhu (48MB), Guitar Nylon Iowa 24-bit (149MB), Osiris Piano, Big Rusty Drums...",
                false, false, false));
        repos.add(new RepoInfo(REPO_MUSE_SOUNDS_SOLO,
                "Muse-Sounds, FreePats & Guitar/Piano Studio Đơn Lẻ HQ",
                "Muse-Sounds Piano Pop / Rhodes / Upright / Celesta, FreePats FSBS Electric Guitar & Bass YR, Acoustic Guitars JNv2.4...",
                false, false, false));
        repos.add(new RepoInfo(REPO_ELECTRONIC_DRUMS,
                "Bộ Trống, Máy Trống & Synth Điện Tử (808, 909, DMX, EDM)",
                "TR-808, TR-909, Hip-Hop Groove Agent (50MB), Nexus Trap Piano (87MB), EDM Leads, Dubstep/Serum, Supersaw 60x...",
                false, false, false));
        return repos;
    }

    public static PageResult fetch(String repoId, String folderKey, String query, int page) throws IOException {
        List<Item> staticList = staticByCategory.get(repoId);
        if (staticList != null) {
            return new PageResult(new ArrayList<>(staticList), false, 1);
        }
        if (REPO_CURATED_HQ.equals(repoId)) {
            return new PageResult(curatedHighQuality(), false, 1);
        }
        if (REPO_FREEPATS_HQ.equals(repoId)) {
            if (folderKey == null || folderKey.isEmpty()) {
                return new PageResult(fetchFreePatsCategories(), false, 1);
            }
            return new PageResult(fetchFreePatsCategoryPacks(folderKey), false, 1);
        }
        if (REPO_IA_541_GM_HQ.equals(repoId)) {
            return new PageResult(fetchInternetArchive541GmHq(), false, 1);
        }
        if (REPO_IA_SC88PRO_HQ.equals(repoId)) {
            return new PageResult(fetchInternetArchiveSc88Pro(), false, 1);
        }
        if (REPO_HF_MECHAI_HQ.equals(repoId)) {
            return new PageResult(fetchHuggingFaceMechaiHq(), false, 1);
        }
        if (REPO_IA_HARDWARE_SYNTHS.equals(repoId)) {
            return new PageResult(fetchInternetArchiveHardwareSynths(), false, 1);
        }
        if (REPO_HF_SOUNDFONTS4U.equals(repoId)) {
            return new PageResult(fetchHuggingFaceSoundFonts4U(), false, 1);
        }
        if (REPO_IA_2019_HQ.equals(repoId)) {
            return new PageResult(fetchInternetArchive2019Hq(), false, 1);
        }
        if (REPO_IA_STUDIO_PERCUSSION.equals(repoId)) {
            return new PageResult(fetchInternetArchiveStudioPercussion(), false, 1);
        }
        if (REPO_SCOREDIT_MUSESCORE.equals(repoId)) {
            return new PageResult(fetchScoreditMuseScore(), false, 1);
        }
        if (REPO_MARMOOO_HQ.equals(repoId)) {
            if (folderKey == null || folderKey.isEmpty()) {
                return new PageResult(fetchMarmoooHqBanks(), false, 1);
            }
            return new PageResult(fetchMarmoooBankFiles(folderKey), false, 1);
        }
        if (REPO_ASIAN_TRADITIONAL.equals(repoId)) {
            return new PageResult(fetchAsianTraditional(), false, 1);
        }
        if (REPO_MUSIC_SKILL_CC0.equals(repoId)) {
            return new PageResult(fetchMusicSkillCc0(), false, 1);
        }
        if (REPO_MUSE_SOUNDS_SOLO.equals(repoId)) {
            return new PageResult(fetchMuseSoundsAndSoloHq(), false, 1);
        }
        if (REPO_ELECTRONIC_DRUMS.equals(repoId)) {
            return new PageResult(fetchElectronicAndDrums(), false, 1);
        }
        return new PageResult(Collections.<Item>emptyList(), false, 1);
    }

    static List<Item> curatedHighQuality() {
        List<Item> list = new ArrayList<>();
        // Top studio GM & orchestral giants
        list.add(new Item(REPO_CURATED_HQ, "crisis_gm_301",
                "CrisisGeneralMidi 3.01 (Huyền thoại GM cao cấp)", "Crisis", "Free", "sf2",
                1689151488L,
                "https://archive.org/download/541-soundfonts-full-gm-sets/541-soundfonts-full-gm-sets/541_Soundfonts_Full_GM_Sets/CrisisGeneralMidi3.01.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "orpheus_hq",
                "Orpheus Full GM & Orchestral", "SoundFonts4U", "CC-BY-NC-SA", "sf2",
                1288282112L,
                "https://huggingface.co/datasets/projectlosangeles/soundfonts4u/resolve/main/Orpheus_18.06.2020.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "nice_keys_ultimate",
                "Nice Keys Ultimate v2.3 (Chuyên Piano & Keyboard)", "SoundFonts4U", "CC-BY-NC-SA", "sf2",
                1242562560L,
                "https://huggingface.co/datasets/projectlosangeles/soundfonts4u/resolve/main/Nice-Keys-Ultimate-V2.3.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "muse_sounds_harp_sustain_sf2",
                "Muse Sounds — Harp Sustain (Đàn Hạc phòng thu SF2)", "Muse Sounds", "Free", "sf2",
                1171500000L,
                "https://github.com/CarlGao4/Muse-Sounds/releases/download/Harp/Harp_-_Sustain.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "musyng_kite",
                "Musyng Kite Full GM (Rất đầy đủ & tự nhiên)", "Musyng Kite", "CC-BY-SA", "sf2",
                1070176256L,
                "https://archive.org/download/500-soundfonts-full-gm-sets/500_Soundfonts_Full_GM_Sets.zip/Musyng%20Kite.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "live_hq_natural_gm",
                "Live HQ Natural SoundFont GM (Nhạc cụ mộc tự nhiên)", "Live HQ", "Free", "sf2",
                836000000L,
                "https://huggingface.co/spaces/avans06/Audio-To-MIDI-And-Advanced-Renderer/resolve/9705956cc0a8e35d2084e7962ae98f6e134e09a3/Live%20HQ%20Natural%20SoundFont%20GM.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "essential_keys_sf2",
                "Essential Keys v10.9 (Piano & Phím cao cấp)", "SoundFonts4U", "CC-BY-NC-SA", "sf2",
                785312918L,
                "https://huggingface.co/datasets/projectlosangeles/soundfonts4u/resolve/main/Essential%20Keys-bs16i-v10.9.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "2grands_plus",
                "2Grands Plus Instruments (Yamaha + Steinway)", "SoundFonts4U", "CC-BY-NC-SA", "sf2",
                745816810L,
                "https://huggingface.co/datasets/projectlosangeles/soundfonts4u/resolve/main/2Grands-Plus-Instruments-bs16i-v1.2.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "zdoc_soundfont_iv",
                "Z-Doc Soundfont IV (Bộ tổng hợp lớn)", "Z-Doc", "Free", "sf2",
                589900000L,
                "https://archive.org/download/zdoc-soundfonts/Z-Doc%20Soundfont%20IV.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "yamaha_tyros_4",
                "Yamaha Tyros 4 (Organ & Nhạc cụ sân khấu)", "Internet Archive", "Free", "sf2",
                525965312L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/yamaha%20tyros%204_just_t4_fixed.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "sonatina_symphonic_orchestra",
                "Sonatina Symphonic Orchestra (Dàn nhạc giao hưởng)", "Mattias Westlund", "CC-Sampling+", "sf2",
                494700000L,
                "https://huggingface.co/datasets/mileslilly/soundfonts/resolve/main/Sonatina_Symphonic_Orchestra.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "timbres_of_heaven",
                "Timbres Of Heaven GM/GS/XG v3.4 Final", "Don Allen", "Free", "sf2",
                395206656L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/Timbres%20Of%20Heaven%20GM_GS_XG_SFX%20V%203.4%20Final.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "fatboy_0786",
                "FatBoy v0.786 GM/GS", "FatBoy", "CC-BY-SA", "sf2",
                330511360L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/FatBoy-v0.786.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "sgm_nice_pianos_guitars",
                "SGM v2.01 NicePianosGuitarsBass v1.2", "Shan / Community", "Free", "sf2",
                324849664L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/SGM-v2.01-NicePianosGuitarsBass-V1.2.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "korg_i3_zzdenis",
                "KORG i3 v0.6 (Mẫu đàn KORG phần cứng)", "zzdenis", "Free", "sf2",
                317400000L,
                "https://archive.org/download/SF_zzdenis/KORGi3_v0.6.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "sc55_zzdenis",
                "Roland SC-55 v0.6 (Bản thu đầy đủ)", "zzdenis", "Free", "sf2",
                303100000L,
                "https://archive.org/download/SF_zzdenis/SC55_zzdenis_v0.6.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "muse_sounds_harp_staccato_sf2",
                "Muse Sounds — Harp Staccato (SF2)", "Muse Sounds", "Free", "sf2",
                285900000L,
                "https://github.com/CarlGao4/Muse-Sounds/releases/download/Harp/Harp_-_Staccato.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "sgm_v201",
                "SGM v2.01 Full (Dây, Kèn & Piano ấm)", "Shan", "Free", "sf2",
                247359488L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/SGM-V2.01.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "ilio_sinclavier_percussion",
                "ILIO Sinclavier Essential Percussion (Bộ gõ phòng thu)", "ILIO", "Archive", "zip",
                243400000L,
                "https://archive.org/download/iliosinclavier-essential-percussion/ILIOSinclavierEssentialPercussion.zip",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "musescore_general_sf2",
                "MuseScore General Full (Không nén SF2)", "S. Christian Collins", "MIT", "sf2",
                218418176L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/MuseScore_General(v0.1.3).sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "muse_sounds_harp_sustain_sf3",
                "Muse Sounds — Harp Sustain (Nén SF3 gọn)", "Muse Sounds", "Free", "sf3",
                195200000L,
                "https://github.com/CarlGao4/Muse-Sounds/releases/download/Harp/Harp_-_Sustain.sf3",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "zdoc_grand_piano",
                "Z-Doc Grand Piano", "Z-Doc", "Free", "sf2",
                193100000L,
                "https://archive.org/download/zdoc-soundfonts/Z-Doc%20Grand%20Piano.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "zdoc_soundfont_iii",
                "Z-Doc Soundfont III", "Z-Doc", "Free", "sf2",
                192900000L,
                "https://archive.org/download/zdoc-soundfonts/Z-Doc%20Soundfont%20III.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "arachno_soundfont_v1",
                "Arachno SoundFont v1.0 (Kinh điển, rất cân bằng)", "Maxime Abbey", "Free", "sf2",
                155400000L,
                "https://huggingface.co/datasets/jbilcke/soundfonts/resolve/main/Arachno%20SoundFont_-_Version_1.0.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "fluidr3_gm2",
                "FluidR3 GM2-2 Full", "Frank Wen", "MIT", "sf2",
                148373504L,
                "https://archive.org/download/free-soundfonts-sf2-2019-04/FluidR3_GM2-2.SF2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "muse_sounds_harp_pdlt_sf2",
                "Muse Sounds — Harp PDLT (SF2)", "Muse Sounds", "Free", "sf2",
                85000000L,
                "https://github.com/CarlGao4/Muse-Sounds/releases/download/Harp/Harp_-_PDLT.sf2",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "musescore_general_sf3",
                "MuseScore General (Nén Ogg SF3 — tương đương 206 MB)", "S. Christian Collins", "MIT", "sf3",
                39900972L,
                "https://huggingface.co/MuScriptor/assets/resolve/9050d80baf210e2e279f07a1bf0b334fd6eb32af/MuseScore_General.sf3",
                null, false, null));
        list.add(new Item(REPO_CURATED_HQ, "generaluser_gs_1471",
                "GeneralUser GS v1.471 (Gọn nhưng rất cân bằng)", "S. Christian Collins", "Free", "sf2",
                31281186L,
                "https://raw.githubusercontent.com/JustEnoughLinuxOS/generaluser-gs/main/GeneralUser%20GS%20v1.471.sf2",
                null, false, null));
        return list;
    }

    static List<Item> fetchFreePatsCategories() throws IOException {
        String html = httpGet("https://freepats.zenvoid.org/");
        Pattern p = Pattern.compile("<a\\s+href=\"([A-Za-z0-9_-]+/[a-z0-9_-]+\\.html)\"[^>]*>([^<]+)</a>",
                Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(html);
        Map<String, String> seen = new LinkedHashMap<>();
        while (m.find()) {
            String rel = m.group(1).trim();
            String title = m.group(2).replaceAll("\\s+", " ").trim();
            if (!seen.containsKey(rel)) {
                seen.put(rel, title);
            }
        }
        List<Item> items = new ArrayList<>();
        for (Map.Entry<String, String> e : seen.entrySet()) {
            String rel = e.getKey();
            String group = rel.contains("/") ? rel.substring(0, rel.indexOf('/')) : "FreePats";
            String label = group + " — " + e.getValue();
            items.add(new Item(REPO_FREEPATS_HQ, rel, label, "FreePats", "Xem giấy phép từng bộ", "sf2",
                    -1L, null, "https://freepats.zenvoid.org/" + rel, true, rel));
        }
        return items;
    }

    static String licenseFor(String name){
        String n=name.toLowerCase(Locale.ROOT);
        if(n.contains("muldjord"))return "CC BY 4.0";
        if(n.contains("ydp")||n.contains("salamander"))return "CC BY 3.0";
        if(n.contains("spanishclassical")||n.contains("synthbassandlead"))return "CC0";
        return "Xem giấy phép tại nguồn";
    }

    static List<Item> fetchFreePatsCategoryPacks(String categoryPath) throws IOException {
        String baseUrl = "https://freepats.zenvoid.org/" + categoryPath;
        String html = httpGet(baseUrl);
        Pattern p = Pattern.compile("href=\"([^\"]*SF2[^\"]*\\.(?:7z|tar\\.xz|tar\\.bz2|tbz2|zip|sf2|sf3))\"",
                Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(html);
        Set<String> seen = new LinkedHashSet<>();
        List<Item> items = new ArrayList<>();
        URL base = new URL(baseUrl);
        while (m.find()) {
            String href = m.group(1).trim();
            String fullUrl = new URL(base, href).toString();
            if (!seen.add(fullUrl)) continue;
            int slash = fullUrl.lastIndexOf('/');
            String fname = slash >= 0 ? urlDecode(fullUrl.substring(slash + 1)) : fullUrl;

            String fmt = detectFormatLabel(fname);
            items.add(new Item(REPO_FREEPATS_HQ, fname, stripArchiveExt(fname), "FreePats",
                    licenseFor(fname), fmt, -1L, fullUrl, baseUrl, false, null));
        }
        sortByName(items);
        return items;
    }

    static List<Item> fetchInternetArchive541GmHq() throws IOException {
        String body = httpGet("https://archive.org/metadata/541-soundfonts-full-gm-sets/files");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("result");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String name = o.optString("name", "");
                    if (!SoundFontLibrary.isSoundFontFileName(name)) continue;
                    long size = parseLongSafe(o.optString("size", "-1"), -1L);
                    if (size < MIN_GM_SF2_BYTES) continue; // Filter out tiny retro <50 MB banks
                    String baseName = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
                    String fmt = baseName.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                    String dl = "https://archive.org/download/541-soundfonts-full-gm-sets/"
                            + encodePathKeepingSlashes(name);
                    items.add(new Item(REPO_IA_541_GM_HQ, baseName, stripExt(baseName), "Internet Archive 541 GM",
                            "Archive", fmt, size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Internet Archive 541 GM.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchInternetArchiveSc88Pro() throws IOException {
        String body = httpGet("https://archive.org/metadata/sc-88-pro-complete-sf2-v1/files");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("result");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String name = o.optString("name", "");
                    if (!SoundFontLibrary.isSoundFontFileName(name)) continue;
                    long size = parseLongSafe(o.optString("size", "-1"), -1L);
                    if (size < MIN_GM_SF2_BYTES) continue;
                    String fmt = name.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                    String dl = "https://archive.org/download/sc-88-pro-complete-sf2-v1/"
                            + encodePathKeepingSlashes(name);
                    String display = stripExt(name.replace("/", " · "));
                    items.add(new Item(REPO_IA_SC88PRO_HQ, name, display, "Roland SC-88 Pro",
                            "Archive", fmt, size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Roland SC-88 Pro.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchHuggingFaceMechaiHq() throws IOException {
        String body = httpGet("https://huggingface.co/api/datasets/Mechai1230/Soundfont-Pack/tree/main?recursive=true");
        List<Item> items = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String path = o.optString("path", "");
                if (!SoundFontLibrary.isSoundFontFileName(path)) continue;
                long size = o.optLong("size", -1L);
                if (size >= 0 && size < MIN_MECHAI_SF2_BYTES) continue;
                String baseName = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
                String fmt = baseName.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                String dl = "https://huggingface.co/datasets/Mechai1230/Soundfont-Pack/resolve/main/"
                        + encodePathKeepingSlashes(path);
                items.add(new Item(REPO_HF_MECHAI_HQ, path, stripExt(baseName), "Mechai1230 Pack",
                        "Free", fmt, size, dl, null, false, null));
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Hugging Face Mechai1230.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchInternetArchiveHardwareSynths() throws IOException {
        String body = httpGet("https://archive.org/metadata/gabedudleyssf2collection/files");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("result");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String name = o.optString("name", "");
                    String low = name.toLowerCase(Locale.ROOT);
                    boolean isSf = SoundFontLibrary.isSoundFontFileName(name);
                    boolean isZip = low.endsWith(".zip");
                    if (!isSf && !isZip) continue;
                    long size = parseLongSafe(o.optString("size", "-1"), -1L);
                    if (size < MIN_GM_SF2_BYTES) continue;
                    String fmt = isZip ? "zip" : (low.endsWith(".sf3") ? "sf3" : "sf2");
                    String dl = "https://archive.org/download/gabedudleyssf2collection/"
                            + encodePathKeepingSlashes(name);
                    items.add(new Item(REPO_IA_HARDWARE_SYNTHS, name, stripExt(name), "Hardware Synths",
                            "Archive", fmt, size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Kho Synth Phần Cứng.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchHuggingFaceSoundFonts4U() throws IOException {
        String body = httpGet("https://huggingface.co/api/datasets/projectlosangeles/soundfonts4u/tree/main");
        List<Item> items = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String path = o.optString("path", "");
                if (!SoundFontLibrary.isSoundFontFileName(path)) continue;
                long size = o.optLong("size", -1L);
                if (size >= 0 && size < MIN_HF_SF2_BYTES) continue;
                String fmt = path.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                String dl = "https://huggingface.co/datasets/projectlosangeles/soundfonts4u/resolve/main/"
                        + encodePathSegment(path);
                items.add(new Item(REPO_HF_SOUNDFONTS4U, path, stripExt(path), "SoundFonts4U",
                        "CC-BY-NC-SA", fmt, size, dl, null, false, null));
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Hugging Face SoundFonts4U.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchInternetArchive2019Hq() throws IOException {
        String body = httpGet("https://archive.org/metadata/free-soundfonts-sf2-2019-04/files");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("result");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String name = o.optString("name", "");
                    if (!SoundFontLibrary.isSoundFontFileName(name)) continue;
                    long size = parseLongSafe(o.optString("size", "-1"), -1L);
                    if (size < MIN_GM_SF2_BYTES) continue;
                    String fmt = name.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                    String dl = "https://archive.org/download/free-soundfonts-sf2-2019-04/" + encodePathSegment(name);
                    items.add(new Item(REPO_IA_2019_HQ, name, stripExt(name), "Internet Archive",
                            "Free", fmt, size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Internet Archive 2019.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchInternetArchiveStudioPercussion() throws IOException {
        String body = httpGet("https://archive.org/metadata/sf2soundfonts/files");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("result");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String name = o.optString("name", "");
                    if (!SoundFontLibrary.isSoundFontFileName(name)) continue;
                    long size = parseLongSafe(o.optString("size", "-1"), -1L);
                    if (size < MIN_PERC_SF2_BYTES) continue;
                    String fmt = name.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                    String dl = "https://archive.org/download/sf2soundfonts/" + encodePathSegment(name);
                    items.add(new Item(REPO_IA_STUDIO_PERCUSSION, name, stripExt(name), "Studio Percussion",
                            "Archive", fmt, size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách Bộ gõ phòng thu.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchScoreditMuseScore() throws IOException {
        String body = httpGet("https://cdn.jsdelivr.net/gh/hikashop-nicolas/scoredit-sounds@main/gm/index.json");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            Map<String, String> fileToNames = new LinkedHashMap<>();
            Map<String, Long> fileToBytes = new LinkedHashMap<>();
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                JSONObject entry = root.optJSONObject(k);
                if (entry == null) continue;
                String file = entry.optString("file", "");
                String name = entry.optString("name", "GM " + k);
                long bytes = entry.optLong("bytes", -1L);
                if (file.isEmpty()) continue;
                if (!fileToNames.containsKey(file)) {
                    fileToNames.put(file, k + " · " + name);
                    fileToBytes.put(file, bytes);
                } else {
                    String cur = fileToNames.get(file);
                    if (cur.length() < 80) {
                        fileToNames.put(file, cur + ", " + name);
                    }
                }
            }
            for (Map.Entry<String, String> e : fileToNames.entrySet()) {
                String file = e.getKey();
                String dl = "https://cdn.jsdelivr.net/gh/hikashop-nicolas/scoredit-sounds@main/gm/" + file;
                items.add(new Item(REPO_SCOREDIT_MUSESCORE, file, e.getValue(), "MuseScore General",
                        "MIT", "sf3", fileToBytes.get(file), dl, null, false, null));
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách MuseScore General.", e);
        }
        return items;
    }

    static List<Item> fetchMarmoooHqBanks() throws IOException {
        String body = httpGet("https://raw.githubusercontent.com/marmooo/free-soundfonts/main/docs/list.json");
        List<Item> items = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String name = o.optString("name", "");
                if (!MARMOOO_HQ_BANKS.contains(name)) continue;
                String license = o.optString("license", "");
                int files = o.optInt("files", 0);
                int fullSizeMb = o.optInt("fullSize", 0);
                String label = name + " (" + fullSizeMb + " MB SF3 · " + files + " nhạc cụ lẻ)";
                items.add(new Item(REPO_MARMOOO_HQ, name, label, "marmooo/free-soundfonts",
                        license, "sf3", fullSizeMb * 1024L * 1024L, null, null, true, name));
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách bộ marmooo/free-soundfonts.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchMarmoooBankFiles(String bankName) throws IOException {
        String treeUrl = "https://api.github.com/repos/marmooo/free-soundfonts/git/trees/main?recursive=1";
        String body = httpGet(treeUrl);
        String prefix = "docs/" + bankName + "/";
        List<Item> items = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray tree = root.optJSONArray("tree");
            if (tree != null) {
                for (int i = 0; i < tree.length(); i++) {
                    JSONObject node = tree.getJSONObject(i);
                    String path = node.optString("path", "");
                    if (!path.startsWith(prefix)) continue;
                    if (!SoundFontLibrary.isSoundFontFileName(path)) continue;
                    String rel = path.substring(prefix.length());
                    long size = node.optLong("size", -1L);
                    String fmt = path.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                    String dl = "https://raw.githubusercontent.com/marmooo/free-soundfonts/main/"
                            + encodePathKeepingSlashes(path);
                    String id = bankName + "/" + rel;
                    String display = bankName + " · " + stripExt(rel.replace('/', '_'));
                    items.add(new Item(REPO_MARMOOO_HQ, id, display, bankName, "Free", fmt,
                            size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách nhạc cụ trong bộ " + bankName, e);
        }
        sortByName(items);
        return items;
    }

    static List<Item> fetchAsianTraditional() {
        List<Item> list = new ArrayList<>();
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_8889_accurate",
                "Accurate SF2 (Đàn nhị Erhu, Đàn tranh Zheng, Tỳ bà Pipa, Tam thập lục Yangqin, Sáo Dizi, Sitar, Oud)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/8889", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_2769_koto",
                "Đàn Koto (Nagaokakyo — Thu mẫu chi tiết)",
                "Musical Artifacts", "CC BY 3.0", "sf2", 30618419L, null,
                "https://musical-artifacts.com/artifacts/2769", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_6599_triple_shamisen",
                "Triple Shamisen (Đàn gảy Á Đông 3 dây)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/6599", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_2768_shamisen",
                "Shamisen (Đàn gảy truyền thống)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/2768", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_3058_fs_dizi",
                "FS Dizi Flute (Sáo trúc / Sáo ngang Dizi)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/3058", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_1316_dizi",
                "Dizi Flute (Sáo trúc cổ truyền)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/1316", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_3077_olpc_guzheng",
                "OLPC Guzheng (Đàn Cổ tranh / Đàn tranh)",
                "Musical Artifacts", "CC BY", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/3077", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_8920_guzheng_cc0",
                "Two GuZheng Notes (Đàn Cổ tranh CC0)",
                "nanliu_music / Yingchun Soul", "CC0 1.0", "sf2", 2212495L, null,
                "https://musical-artifacts.com/artifacts/8920", false, null));
        list.add(new Item(REPO_ASIAN_TRADITIONAL, "ma_3847_sitar",
                "105-Sitar (Đàn Sitar — Dr. Narayan Bhagawan Raikar)",
                "Dr. Narayan Bhagawan Raikar", "Free", "sf2", 14889779L, null,
                "https://musical-artifacts.com/artifacts/3847", false, null));
        return list;
    }

    private static String describeMusicSkillAsset(String fname) {
        String low = fname.toLowerCase(Locale.ROOT);
        if (low.contains("vcsl_world")) return "VCSL World — Đàn tranh (3 kỹ thuật), Folk Harp, Kalimba, Bộ gõ thế giới";
        if (low.contains("erhu")) return "Đàn nhị / Erhu Stereo (Thu micro gần, CC0)";
        if (low.contains("iowa_guitar")) return "Iowa Classical Guitar — Guitar cổ điển dây nylon 24-bit/96kHz";
        if (low.contains("piano_osiris")) return "Osiris Piano (Có/không Pedal Sustain, CC0)";
        if (low.contains("rusty")) return "Big Rusty Drums (Bộ trống phòng thu Karoryfer, CC0)";
        if (low.contains("vsco_strings")) return "VSCO 2 CE Strings (Dàn dây Legato/Pizzicato/Tremolo, CC0)";
        if (low.contains("vsco")) return "VSCO 2 CE Orchestra (" + stripArchiveExt(fname) + ", CC0)";
        if (low.contains("cello_bigcat")) return "Solo Cello (Karoryfer / Bigcat, CC0)";
        if (low.contains("guitar_shiny")) return "Shiny Archtop Guitar (Karoryfer, CC0)";
        if (low.contains("bass_darkblack")) return "DarkBlack 5-String Bass (Karoryfer, CC0)";
        if (low.contains("sax_bear")) return "Bear Baritone Sax (Karoryfer, CC0)";
        if (low.contains("tuba_war")) return "War Tuba (Karoryfer, CC0)";
        if (low.contains("steel_drum")) return "Tenor Steel Pan / Steel Drum (Unlicense)";
        return stripArchiveExt(fname);
    }

    static List<Item> fetchMusicSkillCc0() throws IOException {
        String body = httpGet("https://api.github.com/repos/owoevan-dev/music-skill/releases/tags/soundbanks-2");
        List<Item> items = new ArrayList<>();
        try {
            JSONObject rel = new JSONObject(body);
            JSONArray assets = rel.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    String name = a.optString("name", "");
                    String low = name.toLowerCase(Locale.ROOT);
                    if (!(low.endsWith(".sf2") || low.endsWith(".sf3") || low.endsWith(".sf2.xz")
                            || low.endsWith(".tar.xz") || low.endsWith(".7z") || low.endsWith(".zip"))) {
                        continue;
                    }
                    long size = a.optLong("size", -1L);
                    String dl = a.optString("browser_download_url", "");
                    if (dl.isEmpty()) continue;
                    items.add(new Item(REPO_MUSIC_SKILL_CC0, name, describeMusicSkillAsset(name),
                            "VCSL / VSCO 2 / Karoryfer", "CC0 1.0", detectFormatLabel(name),
                            size, dl, null, false, null));
                }
            }
        } catch (JSONException e) {
            throw new IOException("Lỗi đọc danh sách kho VCSL / CC0 Studio.", e);
        }
        sortBySizeDesc(items);
        return items;
    }

    static List<Item> fetchMuseSoundsAndSoloHq() throws IOException {
        List<Item> items = new ArrayList<>();
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_eguitar_fsbs_clean",
                "FreePats Electric Guitar FSBS Clean (2026-08-07)", "FreePats", "CC0 1.0", "7z", -1L,
                "https://github.com/freepats/electric-guitar-FSBS-clean/releases/download/2026-08-07/EGuitarFSBS-clean-SF2-20260807.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_eguitar_fsbs_dist1",
                "FreePats Electric Guitar FSBS Distorted 1", "FreePats", "CC0 1.0", "7z", -1L,
                "https://github.com/freepats/electric-guitar-FSBS-dist1/releases/download/2022-09-11/EGuitarFSBS-dist1-SF2-20220911.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_eguitar_fsbs_dist2",
                "FreePats Electric Guitar FSBS Distorted 2", "FreePats", "CC0 1.0", "7z", -1L,
                "https://github.com/freepats/electric-guitar-FSBS-dist2/releases/download/2022-09-11/EGuitarFSBS-dist2-SF2-20220911.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_picked_bass_yr",
                "FreePats Picked Electric Bass YR", "FreePats", "CC0 1.0", "7z", -1L,
                "https://github.com/freepats/electric-bass-YR/releases/download/2019-09-30/PickedBassYR-SF2-20190930.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_finger_bass_yr",
                "FreePats Fingered Electric Bass YR", "FreePats", "CC0 1.0", "7z", -1L,
                "https://github.com/freepats/electric-bass-YR/releases/download/2019-09-30/FingerBassYR-SF2-20190930.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_fm_piano1",
                "FreePats FM Piano 1", "FreePats", "CC0 1.0", "7z", -1L,
                "https://github.com/freepats/fm-piano1/releases/download/2019-09-16/FM-Piano1-SF2-20190916.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_upright_kw",
                "FreePats Upright Piano KW", "FreePats", "CC0 1.0", "7z", -1L,
                "https://freepats.zenvoid.org/Piano/UprightPianoKW/UprightPianoKW-SF2-20220221.7z",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "fp_ydp_grand",
                "FreePats YDP Grand Piano (TAR.BZ2)", "FreePats", "CC BY 3.0", "tar.bz2", -1L,
                "https://freepats.zenvoid.org/Piano/YDP-GrandPiano/YDP-GrandPiano-SF2-20160804.tar.bz2",
                null, false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "ma_6636_acoustic_guitars",
                "Acoustic Guitars JNv2.4 (Guitar thùng chất lượng cao)", "Musical Artifacts", "Free", "sf2", 91960115L,
                null, "https://musical-artifacts.com/artifacts/6636", false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "ma_1227_iowa_classical",
                "Classical Guitar Univ. of Iowa (SF2)", "University of Iowa", "Free", "sf2", 205520896L,
                null, "https://musical-artifacts.com/artifacts/1227", false, null));
        items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "ma_483_salamander_c5",
                "Salamander C5 Light (7 lớp lực đánh)", "Alexander Holm", "CC BY 3.0", "sf2", 25690112L,
                null, "https://musical-artifacts.com/artifacts/483", false, null));

        try {
            String body = httpGet("https://api.github.com/repos/CarlGao4/Muse-Sounds/releases?per_page=100");
            JSONArray releases = new JSONArray(body);
            for (int r = 0; r < releases.length(); r++) {
                JSONObject rel = releases.getJSONObject(r);
                JSONArray assets = rel.optJSONArray("assets");
                if (assets == null) continue;
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    String name = a.optString("name", "");
                    if (!SoundFontLibrary.isSoundFontFileName(name)) continue;
                    long size = a.optLong("size", -1L);
                    String dl = a.optString("browser_download_url", "");
                    if (dl.isEmpty()) continue;
                    String fmt = name.toLowerCase(Locale.ROOT).endsWith(".sf3") ? "sf3" : "sf2";
                    items.add(new Item(REPO_MUSE_SOUNDS_SOLO, "muse_" + name,
                            "Muse-Sounds · " + stripExt(name.replace('_', ' ')),
                            "CarlGao4 / Muse-Sounds", "Free", fmt, size, dl, null, false, null));
                }
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    static List<Item> fetchElectronicAndDrums() {
        List<Item> list = new ArrayList<>();
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_233_tr808",
                "TR-808 Drums SoundFont (6 bộ 808 chuẩn GM)",
                "Thomas Hammer / Jeremy Arsenault", "Free", "zip", 353280L, null,
                "https://musical-artifacts.com/artifacts/233", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "gh_909_drum_sf",
                "TR-909 Drum SoundFont (House / Techno / EDM)",
                "bratpeki / OnlineSequencer", "CC BY 3.0", "sf2", 1593835L,
                "https://github.com/bratpeki/soundfonts/raw/main/SF2/909_drum_sf.sf2",
                null, false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_7379_black_freitag",
                "The Black Freitag Rock & Metal Drum Kit",
                "The Maledict", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/7379", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_4386_acoustic_rock",
                "Acoustic Rock Drum Kit (14.4 MB)",
                "Simone Piervergili", "Free", "sf2", 15099494L, null,
                "https://musical-artifacts.com/artifacts/4386", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_1839_real_acoustic_5",
                "Real Acoustic Drums 5 SoundFont",
                "Tarty", "Free", "sf2", 1667235L, null,
                "https://musical-artifacts.com/artifacts/1839", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_9798_dmx_dyvee",
                "DMX Dyvee Drum Kit (Vintage Hip-Hop / Electro)",
                "Simone Piervergili", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/9798", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_7213_rst15",
                "RST-15 Drum Machine Collection (707 / WK-6600)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://www.musical-artifacts.com/artifacts/7213", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_1232_supersaw2",
                "Supersaw Collection 2 (60 tiếng Synth EDM / Trance)",
                "smpldsnds", "GPL", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/1232", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_701_supersaw1",
                "Supersaw Collection (8 Supersaw + 3 Supersquare)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/701", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_5916_juno_strings",
                "Juno Strings SF2 (Synth Analog Roland Juno)",
                "HGC Production", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/5916", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_2095_hiphop_ga2",
                "Steinberg Groove Agent 2 Hip-Hop Kit (49.9 MB)",
                "Steinberg / Musical Artifacts", "Free", "sf2", 52323942L, null,
                "https://www.musical-artifacts.com/artifacts/2095", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_6891_nexus_trap_piano",
                "Nexus Trap Piano (87.4 MB — Piano tối cho Trap/Rap)",
                "Nexus / Musical Artifacts", "Free", "zip", 91645542L, null,
                "https://musical-artifacts.com/artifacts/6891", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_2406_iconic_edm_leads",
                "Iconic EDM Leads (Synth Lead sôi động cho Dance/EDM)",
                "Simone Piervergili", "Free", "sf2", 606208L, null,
                "https://musical-artifacts.com/artifacts/2406", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_2003_stin_sf2",
                "Stin SoundFont 2 (Nexus Dancepiano, Serum Sweep, Dubstep Drums, Hardstyle Kick)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://www.musical-artifacts.com/artifacts/2003", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_605_stain_sf2",
                "The Stain SoundFont (Dubstep Serum Bass, Hardbass Donk, 808 Perc)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/605", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_2398_dubstep_drums",
                "Dubstep Drums SF2 (Electronic / Modern Dubstep Kit)",
                "Simone Piervergili", "Free", "sf2", 2212495L, null,
                "https://musical-artifacts.com/artifacts/2398", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_6201_styx_v11",
                "Styx SoundFont v1.1 (808 Drumkit + Synth Bass + Brass)",
                "Musical Artifacts", "Free", "sf2", -1L, null,
                "https://musical-artifacts.com/artifacts/6201", false, null));
        list.add(new Item(REPO_ELECTRONIC_DRUMS, "ma_8731_alice_gm",
                "AliceGM v1.2 (TR-808 Snare, Saw Lead, Yamaha RX-11)",
                "Alice S.S.", "Free", "sf2", 7476346L, null,
                "https://www.musical-artifacts.com/artifacts/8731", false, null));
        return list;
    }

    public static String resolveDownloadUrl(Item item) throws IOException {
        if (item.downloadUrl != null && !item.downloadUrl.trim().isEmpty()) {
            return item.downloadUrl;
        }
        if (item.detailUrl != null && item.detailUrl.contains("musical-artifacts.com/artifacts/")) {
            String html = httpGet(item.detailUrl);
            Pattern p = Pattern.compile("href=[\"']((?:https?://[^\"']*musical-artifacts\\.com)?/artifacts/\\d+/[^\"'?#]+\\.(?:sf2|sf3|zip|7z|tar\\.xz|tar\\.gz|tar\\.bz2))[\"']",
                    Pattern.CASE_INSENSITIVE);
            Matcher m = p.matcher(html);
            if (m.find()) {
                String href = m.group(1);
                return new URL(new URL(item.detailUrl), href).toString();
            }
        }
        return item.downloadUrl;
    }

    private static String httpGet(String urlStr) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "application/json, text/html, */*");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("Không tải được danh sách kho (HTTP " + code + ").");
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) >= 0) {
                    sb.append(buf, 0, n);
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static String detectFormatLabel(String name) {
        String low = name.toLowerCase(Locale.ROOT);
        if (low.endsWith(".tar.xz") || low.endsWith(".txz")) return "tar.xz";
        if (low.endsWith(".tar.gz") || low.endsWith(".tgz")) return "tar.gz";
        if (low.endsWith(".tar.bz2") || low.endsWith(".tbz2") || low.endsWith(".bz2")) return "tar.bz2";
        if (low.endsWith(".7z")) return "7z";
        if (low.endsWith(".zip")) return "zip";
        if (low.endsWith(".sf3")) return "sf3";
        return "sf2";
    }

    private static String stripArchiveExt(String name) {
        return name.replaceAll("(?i)\\.(tar\\.xz|txz|xz|tar\\.gz|tgz|gz|tar\\.bz2|tbz2|bz2|7z|zip|sf2|sf3)$", "");
    }

    private static void sortByName(List<Item> items) {
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    private static void sortBySizeDesc(List<Item> items) {
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                int c = Long.compare(b.sizeBytes, a.sizeBytes);
                return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String urlDecode(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String encodePathSegment(String seg) {
        try {
            return URLEncoder.encode(seg, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return seg;
        }
    }

    private static String encodePathKeepingSlashes(String path) {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(encodePathSegment(parts[i]));
        }
        return sb.toString();
    }

    private static long parseLongSafe(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return def;
        }
    }
}
