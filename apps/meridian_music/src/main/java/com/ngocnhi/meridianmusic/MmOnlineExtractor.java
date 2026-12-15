package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.playlist.PlaylistInfo;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;

/**
 * Lõi tìm kiếm và trích xuất luồng âm thanh trực tuyến (YouTube + SoundCloud):
 * - Tầng 1 (Chính): NewPipeExtractor v0.27.1 thuần Java (YouTube / YouTube Music + SoundCloud),
 *   hỗ trợ cả Bài hát lẫn Danh sách phát (Playlist), lọc theo thời lượng (ngắn/dài), mới/cũ và sắp xếp.
 * - Tầng 2 (Dự phòng tự động cho YouTube): Piped API công khai đa máy chủ nếu YouTube siết chữ ký tạm thời.
 * - Dùng định danh ảo bền vững yt://<videoId> và sc://<encodedUrl> để lưu hàng đợi / danh sách phát không bị hết hạn URL.
 */
public final class MmOnlineExtractor {

    public static final int SOURCE_ALL = 0;
    public static final int SOURCE_YOUTUBE = 1;
    public static final int SOURCE_SOUNDCLOUD = 2;

    public static final int TYPE_SONG = 0;
    public static final int TYPE_PLAYLIST = 1;

    public static final int DUR_ALL = 0;
    public static final int DUR_SHORT = 1;   // < 4 phút
    public static final int DUR_MEDIUM = 2;  // 4 – 15 phút
    public static final int DUR_LONG = 3;    // > 15 phút

    public static final int AGE_ALL = 0;
    public static final int AGE_RECENT = 1;  // 30 ngày gần đây
    public static final int AGE_YEAR = 2;    // Trong 1 năm gần đây
    public static final int AGE_OLDER = 3;   // Cũ hơn 1 năm

    public static final int SORT_RELEVANCE = 0;
    public static final int SORT_NEWEST = 1;
    public static final int SORT_OLDEST = 2;
    public static final int SORT_SHORTEST = 3;
    public static final int SORT_LONGEST = 4;

    public static final String[] TYPE_NAMES = {"Bài hát", "Danh sách phát"};
    public static final String[] DUR_NAMES = {"Mọi thời lượng", "Ngắn (dưới 4 phút)", "Trung bình (4–15 phút)", "Dài (trên 15 phút)"};
    public static final String[] AGE_NAMES = {"Mọi thời điểm", "Mới nhất (30 ngày qua)", "Trong năm nay", "Cũ hơn 1 năm"};
    public static final String[] SORT_NAMES = {"Liên quan nhất", "Mới nhất trước", "Cũ nhất trước", "Ngắn nhất trước", "Dài nhất trước"};
    public static final String[] SOURCE_NAMES = {"Cả hai (YouTube + SoundCloud)", "Chỉ YouTube", "Chỉ SoundCloud"};

    public static final String PREFIX_YT = "yt://";
    public static final String PREFIX_SC = "sc://";

    private static final String PREF_META = "mm_online_meta";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final String[] PIPED_INSTANCES = {
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.yt"
    };

    private static volatile boolean initialized = false;
    private static final Object INIT_LOCK = new Object();

    private MmOnlineExtractor() {}

    public static final class FilterOptions {
        public int type = TYPE_SONG;
        public int duration = DUR_ALL;
        public int age = AGE_ALL;
        public int sort = SORT_RELEVANCE;
        public int source = SOURCE_ALL;

        public FilterOptions copy() {
            FilterOptions f = new FilterOptions();
            f.type = type;
            f.duration = duration;
            f.age = age;
            f.sort = sort;
            f.source = source;
            return f;
        }

        public void reset() {
            type = TYPE_SONG;
            duration = DUR_ALL;
            age = AGE_ALL;
            sort = SORT_RELEVANCE;
            source = SOURCE_ALL;
        }

        public String summary() {
            List<String> parts = new ArrayList<>();
            parts.add(TYPE_NAMES[type]);
            if (duration != DUR_ALL) parts.add(DUR_NAMES[duration]);
            if (age != AGE_ALL) parts.add(AGE_NAMES[age]);
            if (sort != SORT_RELEVANCE) parts.add(SORT_NAMES[sort]);
            if (source != SOURCE_ALL) parts.add(SOURCE_NAMES[source]);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(parts.get(i));
            }
            return sb.toString();
        }
    }

    public static final class OnlineTrack {
        public final String uri;       // yt://<id>, sc://<encodedUrl>, hoặc pageUrl nếu isPlaylist
        public final String pageUrl;
        public final String title;
        public final String artist;
        public final long durationMs;
        public final int source;       // SOURCE_YOUTUBE hoặc SOURCE_SOUNDCLOUD
        public final String thumbUrl;
        public final long uploadDateMs;
        public final boolean isPlaylist;
        public final long streamCount;

        public OnlineTrack(String uri, String pageUrl, String title, String artist,
                           long durationMs, int source, String thumbUrl) {
            this(uri, pageUrl, title, artist, durationMs, source, thumbUrl, 0L, false, 0L);
        }

        public OnlineTrack(String uri, String pageUrl, String title, String artist,
                           long durationMs, int source, String thumbUrl,
                           long uploadDateMs, boolean isPlaylist, long streamCount) {
            this.uri = uri;
            this.pageUrl = pageUrl;
            this.title = title != null ? title : "";
            this.artist = artist != null ? artist : "";
            this.durationMs = Math.max(0L, durationMs);
            this.source = source;
            this.thumbUrl = thumbUrl != null ? thumbUrl : "";
            this.uploadDateMs = Math.max(0L, uploadDateMs);
            this.isPlaylist = isPlaylist;
            this.streamCount = Math.max(0L, streamCount);
        }

        public String sourceName() {
            return source == SOURCE_SOUNDCLOUD ? "SoundCloud" : "YouTube";
        }
    }

    public static final class ResolvedStream {
        public final String streamUrl;
        public final String ext;        // "m4a", "webm", "mp3", "opus"
        public final int bitrateKbps;
        public final boolean isHls;
        public final String title;
        public final String artist;
        public final long durationMs;

        public ResolvedStream(String streamUrl, String ext, int bitrateKbps, boolean isHls,
                              String title, String artist, long durationMs) {
            this.streamUrl = streamUrl;
            this.ext = ext;
            this.bitrateKbps = bitrateKbps;
            this.isHls = isHls;
            this.title = title;
            this.artist = artist;
            this.durationMs = durationMs;
        }
    }

    public static boolean isOnlineUri(String path) {
        return path != null && (path.startsWith(PREFIX_YT) || path.startsWith(PREFIX_SC));
    }

    public static boolean isYouTubeUri(String path) {
        return path != null && path.startsWith(PREFIX_YT);
    }

    public static boolean isSoundCloudUri(String path) {
        return path != null && path.startsWith(PREFIX_SC);
    }

    public static String extractYouTubeId(String urlOrUri) {
        if (urlOrUri == null) return "";
        if (urlOrUri.startsWith(PREFIX_YT)) return urlOrUri.substring(PREFIX_YT.length()).trim();
        int vIdx = urlOrUri.indexOf("v=");
        if (vIdx >= 0) {
            String rest = urlOrUri.substring(vIdx + 2);
            int amp = rest.indexOf('&');
            return amp >= 0 ? rest.substring(0, amp) : rest;
        }
        int shortIdx = urlOrUri.indexOf("youtu.be/");
        if (shortIdx >= 0) {
            String rest = urlOrUri.substring(shortIdx + 9);
            int q = rest.indexOf('?');
            return q >= 0 ? rest.substring(0, q) : rest;
        }
        return "";
    }

    public static String toOnlineUri(int source, String pageUrl) {
        if (pageUrl == null) return "";
        if (source == SOURCE_YOUTUBE) {
            String id = extractYouTubeId(pageUrl);
            return id.isEmpty() ? "" : (PREFIX_YT + id);
        }
        try {
            return PREFIX_SC + URLEncoder.encode(pageUrl, "UTF-8");
        } catch (Exception e) {
            return PREFIX_SC + pageUrl;
        }
    }

    public static String toPageUrl(String onlineUri) {
        if (onlineUri == null) return "";
        if (onlineUri.startsWith(PREFIX_YT)) {
            return "https://www.youtube.com/watch?v=" + onlineUri.substring(PREFIX_YT.length());
        }
        if (onlineUri.startsWith(PREFIX_SC)) {
            String enc = onlineUri.substring(PREFIX_SC.length());
            try {
                return URLDecoder.decode(enc, "UTF-8");
            } catch (Exception e) {
                return enc;
            }
        }
        return onlineUri;
    }

    /** Khởi tạo NewPipeExtractor 1 lần duy nhất với Downloader chuẩn HttpURLConnection. */
    public static void ensureInit() {
        if (initialized) return;
        synchronized (INIT_LOCK) {
            if (initialized) return;
            NewPipe.init(new SimpleHttpDownloader(), new Localization("vi", "VN"), new ContentCountry("VN"));
            initialized = true;
        }
    }

    /** Lưu siêu dữ liệu bài trực tuyến vào SharedPreferences để hiển thị ngay trong hàng đợi/thông báo. */
    public static void saveMeta(Context ctx, OnlineTrack t) {
        if (ctx == null || t == null || t.isPlaylist || t.uri == null || t.uri.isEmpty()) return;
        try {
            JSONObject o = new JSONObject();
            o.put("title", t.title);
            o.put("artist", t.artist);
            o.put("dur", t.durationMs);
            o.put("src", t.source);
            o.put("url", t.pageUrl);
            o.put("thumb", t.thumbUrl);
            o.put("date", t.uploadDateMs);
            ctx.getApplicationContext().getSharedPreferences(PREF_META, Context.MODE_PRIVATE)
                    .edit().putString(t.uri, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Đọc siêu dữ liệu đã lưu cho định danh yt:// hoặc sc://. */
    public static OnlineTrack loadMeta(Context ctx, String onlineUri) {
        if (ctx == null || !isOnlineUri(onlineUri)) return null;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_META, Context.MODE_PRIVATE);
            String raw = sp.getString(onlineUri, null);
            if (raw == null || raw.isEmpty()) return null;
            JSONObject o = new JSONObject(raw);
            return new OnlineTrack(
                    onlineUri,
                    o.optString("url", toPageUrl(onlineUri)),
                    o.optString("title", ""),
                    o.optString("artist", ""),
                    o.optLong("dur", 0L),
                    o.optInt("src", isSoundCloudUri(onlineUri) ? SOURCE_SOUNDCLOUD : SOURCE_YOUTUBE),
                    o.optString("thumb", ""),
                    o.optLong("date", 0L),
                    false,
                    0L
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Tìm kiếm nhanh (tương thích ngược cho Trợ lý giọng nói). */
    public static List<OnlineTrack> search(Context ctx, final String query, int sourceFilter) {
        FilterOptions f = new FilterOptions();
        f.source = sourceFilter;
        return searchWithFilter(ctx, query, f);
    }

    /** Tìm kiếm có bộ lọc đầy đủ (Bài hát / Danh sách phát, Ngắn / Dài, Mới / Cũ, Sắp xếp, Nguồn). */
    public static List<OnlineTrack> searchWithFilter(Context ctx, final String query, final FilterOptions filter) {
        List<OnlineTrack> raw = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return raw;
        final String q = query.trim();
        final FilterOptions opt = filter != null ? filter : new FilterOptions();
        ensureInit();

        final boolean wantPlaylists = (opt.type == TYPE_PLAYLIST);
        if (opt.source == SOURCE_YOUTUBE) {
            raw.addAll(wantPlaylists ? searchYouTubePlaylists(q, 18) : searchYouTube(q, 20));
        } else if (opt.source == SOURCE_SOUNDCLOUD) {
            raw.addAll(wantPlaylists ? searchSoundCloudPlaylists(q, 18) : searchSoundCloud(q, 20));
        } else {
            ExecutorService ex = Executors.newFixedThreadPool(2);
            try {
                Future<List<OnlineTrack>> fYt = ex.submit(new Callable<List<OnlineTrack>>() {
                    public List<OnlineTrack> call() {
                        return wantPlaylists ? searchYouTubePlaylists(q, 12) : searchYouTube(q, 14);
                    }
                });
                Future<List<OnlineTrack>> fSc = ex.submit(new Callable<List<OnlineTrack>>() {
                    public List<OnlineTrack> call() {
                        return wantPlaylists ? searchSoundCloudPlaylists(q, 12) : searchSoundCloud(q, 14);
                    }
                });
                List<OnlineTrack> yt = safeGet(fYt);
                List<OnlineTrack> sc = safeGet(fSc);
                int max = Math.max(yt.size(), sc.size());
                for (int i = 0; i < max; i++) {
                    if (i < yt.size()) raw.add(yt.get(i));
                    if (i < sc.size()) raw.add(sc.get(i));
                }
            } finally {
                ex.shutdownNow();
            }
        }

        List<OnlineTrack> out = applyFiltersAndSort(raw, opt, System.currentTimeMillis());
        if (ctx != null) {
            for (OnlineTrack t : out) saveMeta(ctx, t);
        }
        return out;
    }

    /** Áp dụng bộ lọc thời lượng (ngắn/dài), thời gian đăng (mới/cũ) và sắp xếp. */
    static List<OnlineTrack> applyFiltersAndSort(List<OnlineTrack> input, FilterOptions opt, long nowMs) {
        List<OnlineTrack> filtered = new ArrayList<>();
        if (input == null || input.isEmpty()) return filtered;
        long thirtyDaysMs = 30L * 24L * 3600L * 1000L;
        long yearMs = 365L * 24L * 3600L * 1000L;

        for (OnlineTrack t : input) {
            if (!t.isPlaylist && opt.duration != DUR_ALL && t.durationMs > 0L) {
                if (opt.duration == DUR_SHORT && t.durationMs >= 240_000L) continue;
                if (opt.duration == DUR_MEDIUM && (t.durationMs < 240_000L || t.durationMs > 900_000L)) continue;
                if (opt.duration == DUR_LONG && t.durationMs <= 900_000L) continue;
            }
            if (!t.isPlaylist && opt.age != AGE_ALL && t.uploadDateMs > 0L) {
                long ageMs = Math.max(0L, nowMs - t.uploadDateMs);
                if (opt.age == AGE_RECENT && ageMs > thirtyDaysMs) continue;
                if (opt.age == AGE_YEAR && ageMs > yearMs) continue;
                if (opt.age == AGE_OLDER && ageMs <= yearMs) continue;
            }
            filtered.add(t);
        }

        if (opt.sort == SORT_NEWEST) {
            Collections.sort(filtered, new Comparator<OnlineTrack>() {
                public int compare(OnlineTrack a, OnlineTrack b) {
                    return Long.compare(b.uploadDateMs, a.uploadDateMs);
                }
            });
        } else if (opt.sort == SORT_OLDEST) {
            Collections.sort(filtered, new Comparator<OnlineTrack>() {
                public int compare(OnlineTrack a, OnlineTrack b) {
                    long da = a.uploadDateMs > 0L ? a.uploadDateMs : Long.MAX_VALUE;
                    long db = b.uploadDateMs > 0L ? b.uploadDateMs : Long.MAX_VALUE;
                    return Long.compare(da, db);
                }
            });
        } else if (opt.sort == SORT_SHORTEST) {
            Collections.sort(filtered, new Comparator<OnlineTrack>() {
                public int compare(OnlineTrack a, OnlineTrack b) {
                    long da = a.durationMs > 0L ? a.durationMs : Long.MAX_VALUE;
                    long db = b.durationMs > 0L ? b.durationMs : Long.MAX_VALUE;
                    return Long.compare(da, db);
                }
            });
        } else if (opt.sort == SORT_LONGEST) {
            Collections.sort(filtered, new Comparator<OnlineTrack>() {
                public int compare(OnlineTrack a, OnlineTrack b) {
                    return Long.compare(b.durationMs, a.durationMs);
                }
            });
        }
        return filtered;
    }

    /** Trích xuất toàn bộ danh sách bài hát bên trong một Danh sách phát YouTube hoặc SoundCloud. */
    public static List<OnlineTrack> extractPlaylistTracks(Context ctx, OnlineTrack playlist) {
        List<OnlineTrack> out = new ArrayList<>();
        if (playlist == null || playlist.pageUrl == null || playlist.pageUrl.isEmpty()) return out;
        ensureInit();
        try {
            StreamingService svc = playlist.source == SOURCE_SOUNDCLOUD ? ServiceList.SoundCloud : ServiceList.YouTube;
            PlaylistInfo info = PlaylistInfo.getInfo(svc, playlist.pageUrl);
            List<StreamInfoItem> items = info.getRelatedItems();
            if (items != null) {
                for (StreamInfoItem s : items) {
                    String pageUrl = s.getUrl();
                    String uri = toOnlineUri(playlist.source, pageUrl);
                    if (uri.isEmpty()) continue;
                    long durMs = s.getDuration() > 0 ? s.getDuration() * 1000L : 0L;
                    long dateMs = extractUploadDateMs(s);
                    OnlineTrack t = new OnlineTrack(uri, pageUrl, s.getName(), s.getUploaderName(),
                            durMs, playlist.source, "", dateMs, false, 0L);
                    out.add(t);
                    if (ctx != null) saveMeta(ctx, t);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static List<OnlineTrack> safeGet(Future<List<OnlineTrack>> f) {
        try {
            List<OnlineTrack> r = f.get();
            return r != null ? r : Collections.<OnlineTrack>emptyList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private static List<OnlineTrack> searchYouTube(String query, int limit) {
        List<OnlineTrack> list = new ArrayList<>();
        try {
            StreamingService yt = ServiceList.YouTube;
            SearchQueryHandler qh = yt.getSearchQHFactory()
                    .fromQuery(query, Collections.singletonList("music_songs"), "");
            SearchInfo info = SearchInfo.getInfo(yt, qh);
            collectStreamItems(info.getRelatedItems(), SOURCE_YOUTUBE, list, limit);
            if (list.size() < 6) {
                SearchQueryHandler qh2 = yt.getSearchQHFactory()
                        .fromQuery(query, Collections.singletonList("videos"), "");
                SearchInfo info2 = SearchInfo.getInfo(yt, qh2);
                collectStreamItems(info2.getRelatedItems(), SOURCE_YOUTUBE, list, limit);
            }
        } catch (Throwable ignored) {
        }
        if (list.isEmpty()) {
            list.addAll(searchPipedFallback(query, limit));
        }
        return list;
    }

    private static List<OnlineTrack> searchSoundCloud(String query, int limit) {
        List<OnlineTrack> list = new ArrayList<>();
        try {
            StreamingService sc = ServiceList.SoundCloud;
            SearchQueryHandler qh = sc.getSearchQHFactory()
                    .fromQuery(query, Collections.singletonList("tracks"), "");
            SearchInfo info = SearchInfo.getInfo(sc, qh);
            collectStreamItems(info.getRelatedItems(), SOURCE_SOUNDCLOUD, list, limit);
        } catch (Throwable ignored) {
        }
        return list;
    }

    private static List<OnlineTrack> searchYouTubePlaylists(String query, int limit) {
        List<OnlineTrack> list = new ArrayList<>();
        try {
            StreamingService yt = ServiceList.YouTube;
            SearchQueryHandler qh = yt.getSearchQHFactory()
                    .fromQuery(query, Collections.singletonList("playlists"), "");
            SearchInfo info = SearchInfo.getInfo(yt, qh);
            collectPlaylistItems(info.getRelatedItems(), SOURCE_YOUTUBE, list, limit);
        } catch (Throwable ignored) {
        }
        return list;
    }

    private static List<OnlineTrack> searchSoundCloudPlaylists(String query, int limit) {
        List<OnlineTrack> list = new ArrayList<>();
        try {
            StreamingService sc = ServiceList.SoundCloud;
            SearchQueryHandler qh = sc.getSearchQHFactory()
                    .fromQuery(query, Collections.singletonList("playlists"), "");
            SearchInfo info = SearchInfo.getInfo(sc, qh);
            collectPlaylistItems(info.getRelatedItems(), SOURCE_SOUNDCLOUD, list, limit);
        } catch (Throwable ignored) {
        }
        return list;
    }

    private static void collectStreamItems(List<InfoItem> items, int source, List<OnlineTrack> out, int limit) {
        if (items == null) return;
        for (InfoItem item : items) {
            if (out.size() >= limit) break;
            if (!(item instanceof StreamInfoItem)) continue;
            StreamInfoItem s = (StreamInfoItem) item;
            String pageUrl = s.getUrl();
            String uri = toOnlineUri(source, pageUrl);
            if (uri.isEmpty()) continue;
            boolean dup = false;
            for (OnlineTrack ex : out) {
                if (uri.equals(ex.uri)) { dup = true; break; }
            }
            if (dup) continue;
            long durMs = s.getDuration() > 0 ? s.getDuration() * 1000L : 0L;
            long dateMs = extractUploadDateMs(s);
            String thumb = "";
            try {
                if (s.getThumbnails() != null && !s.getThumbnails().isEmpty()) {
                    thumb = s.getThumbnails().get(0).getUrl();
                }
            } catch (Throwable ignored) {}
            out.add(new OnlineTrack(uri, pageUrl, s.getName(), s.getUploaderName(), durMs, source, thumb, dateMs, false, 0L));
        }
    }

    private static void collectPlaylistItems(List<InfoItem> items, int source, List<OnlineTrack> out, int limit) {
        if (items == null) return;
        for (InfoItem item : items) {
            if (out.size() >= limit) break;
            if (!(item instanceof PlaylistInfoItem)) continue;
            PlaylistInfoItem p = (PlaylistInfoItem) item;
            String pageUrl = p.getUrl();
            if (pageUrl == null || pageUrl.isEmpty()) continue;
            boolean dup = false;
            for (OnlineTrack ex : out) {
                if (pageUrl.equals(ex.pageUrl)) { dup = true; break; }
            }
            if (dup) continue;
            out.add(new OnlineTrack(pageUrl, pageUrl, p.getName(), p.getUploaderName(),
                    0L, source, "", 0L, true, Math.max(0L, p.getStreamCount())));
        }
    }

    private static long extractUploadDateMs(StreamInfoItem s) {
        try {
            DateWrapper dw = s.getUploadDate();
            if (dw != null && dw.offsetDateTime() != null) {
                return dw.offsetDateTime().toInstant().toEpochMilli();
            }
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    /** Giải mã định danh yt:// hoặc sc:// thành URL luồng âm thanh chất lượng cao nhất. */
    public static ResolvedStream resolveAudioStream(Context ctx, String onlineUri) throws IOException {
        if (!isOnlineUri(onlineUri)) throw new IOException("Định danh trực tuyến không hợp lệ");
        ensureInit();
        String pageUrl = toPageUrl(onlineUri);
        StreamingService service = isSoundCloudUri(onlineUri) ? ServiceList.SoundCloud : ServiceList.YouTube;

        try {
            StreamInfo info = StreamInfo.getInfo(service, pageUrl);
            AudioStream best = pickBestAudioStream(info.getAudioStreams());
            if (best != null && best.getContent() != null && !best.getContent().isEmpty()) {
                String ext = guessExt(best);
                boolean hls = best.getDeliveryMethod() == DeliveryMethod.HLS
                        || best.getContent().contains(".m3u8");
                long durMs = info.getDuration() > 0 ? info.getDuration() * 1000L : 0L;
                if (ctx != null) {
                    saveMeta(ctx, new OnlineTrack(onlineUri, pageUrl, info.getName(), info.getUploaderName(),
                            durMs, isSoundCloudUri(onlineUri) ? SOURCE_SOUNDCLOUD : SOURCE_YOUTUBE, ""));
                }
                return new ResolvedStream(
                        best.getContent(), ext, Math.max(0, best.getAverageBitrate()), hls,
                        info.getName(), info.getUploaderName(), durMs);
            }
        } catch (Throwable ignored) {
        }

        if (isYouTubeUri(onlineUri)) {
            ResolvedStream fb = resolvePipedFallback(extractYouTubeId(onlineUri));
            if (fb != null) {
                if (ctx != null) {
                    saveMeta(ctx, new OnlineTrack(onlineUri, pageUrl, fb.title, fb.artist,
                            fb.durationMs, SOURCE_YOUTUBE, ""));
                }
                return fb;
            }
        }
        throw new IOException("Không lấy được luồng âm thanh trực tuyến cho bài này.");
    }

    /** Chọn luồng âm thanh chất lượng cao nhất: ưu tiên bitrate cao nhất, ưu tiên progressive HTTP để tua & chạy DSP mượt. */
    static AudioStream pickBestAudioStream(List<AudioStream> streams) {
        if (streams == null || streams.isEmpty()) return null;
        AudioStream best = null;
        int bestScore = Integer.MIN_VALUE;
        for (AudioStream a : streams) {
            if (a == null || !a.isUrl() || !MmPlaybackGuard.remote(a.getContent())) continue;
            int score = Math.max(0, a.getAverageBitrate()) * 4;
            boolean isProgressive = a.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP;
            if (isProgressive) score += 1000;
            String mime = a.getFormat() != null ? a.getFormat().getMimeType() : "";
            if (mime != null) {
                String low = mime.toLowerCase(Locale.ROOT);
                if (low.contains("mp4") || low.contains("m4a") || low.contains("aac")) score += 80;
                else if (low.contains("opus") || low.contains("webm")) score += 60;
                else if (low.contains("mpeg") || low.contains("mp3")) score += 50;
            }
            if (score > bestScore) {
                bestScore = score;
                best = a;
            }
        }
        return best;
    }

    private static String guessExt(AudioStream a) {
        if (a != null && a.getFormat() != null && a.getFormat().getSuffix() != null) {
            String sfx = a.getFormat().getSuffix().toLowerCase(Locale.ROOT);
            if (!sfx.isEmpty()) return sfx;
        }
        return "m4a";
    }

    private static List<OnlineTrack> searchPipedFallback(String query, int limit) {
        List<OnlineTrack> out = new ArrayList<>();
        try {
            String enc = URLEncoder.encode(query, "UTF-8");
            for (String base : PIPED_INSTANCES) {
                try {
                    String json = httpGetText(base + "/search?q=" + enc + "&filter=music_songs");
                    JSONObject root = new JSONObject(json);
                    JSONArray items = root.optJSONArray("items");
                    if (items == null || items.length() == 0) continue;
                    for (int i = 0; i < items.length() && out.size() < limit; i++) {
                        JSONObject it = items.optJSONObject(i);
                        if (it == null) continue;
                        String relUrl = it.optString("url", "");
                        String vid = extractYouTubeId(relUrl);
                        if (vid.isEmpty()) continue;
                        String title = it.optString("title", "");
                        String uploader = it.optString("uploaderName", "");
                        long durMs = Math.max(0L, it.optLong("duration", 0L)) * 1000L;
                        String thumb = it.optString("thumbnail", "");
                        long uploaded = Math.max(0L, it.optLong("uploaded", 0L));
                        out.add(new OnlineTrack(PREFIX_YT + vid, "https://www.youtube.com/watch?v=" + vid,
                                title, uploader, durMs, SOURCE_YOUTUBE, thumb, uploaded, false, 0L));
                    }
                    if (!out.isEmpty()) return out;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static ResolvedStream resolvePipedFallback(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        for (String base : PIPED_INSTANCES) {
            try {
                String json = httpGetText(base + "/streams/" + videoId);
                JSONObject root = new JSONObject(json);
                JSONArray audios = root.optJSONArray("audioStreams");
                if (audios == null || audios.length() == 0) continue;
                String bestUrl = null;
                String bestExt = "m4a";
                int bestScore = Integer.MIN_VALUE;
                int bestBitrate = 0;
                for (int i = 0; i < audios.length(); i++) {
                    JSONObject a = audios.optJSONObject(i);
                    if (a == null) continue;
                    String u = a.optString("url", "");
                    if (u.isEmpty()) continue;
                    int br = a.optInt("bitrate", 0) / 1000;
                    String mime = a.optString("mimeType", "").toLowerCase(Locale.ROOT);
                    int score = br * 4 + (mime.contains("mp4") || mime.contains("m4a") ? 80 : 40);
                    if (score > bestScore) {
                        bestScore = score;
                        bestUrl = u;
                        bestBitrate = br;
                        bestExt = mime.contains("webm") ? "webm" : "m4a";
                    }
                }
                if (bestUrl != null) {
                    return new ResolvedStream(
                            bestUrl, bestExt, bestBitrate, bestUrl.contains(".m3u8"),
                            root.optString("title", ""), root.optString("uploader", ""),
                            Math.max(0L, root.optLong("duration", 0L)) * 1000L);
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String httpGetText(String urlStr) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "application/json");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }
        try (InputStream in = conn.getInputStream()) {
            return readAllUtf8(in);
        } finally {
            conn.disconnect();
        }
    }

    private static String readAllUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (n > 0) baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Downloader nhẹ dùng HttpURLConnection chuẩn Android cho NewPipeExtractor v0.27.1. */
    private static final class SimpleHttpDownloader extends Downloader {
        @Override
        public Response execute(Request request) throws IOException, ReCaptchaException {
            String httpMethod = request.httpMethod();
            String urlStr = request.url();
            Map<String, List<String>> headers = request.headers();
            byte[] dataToSend = request.dataToSend();

            HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod(httpMethod);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept-Encoding", "gzip");

            if (headers != null) {
                for (Map.Entry<String, List<String>> pair : headers.entrySet()) {
                    String name = pair.getKey();
                    List<String> values = pair.getValue();
                    if (name == null || values == null) continue;
                    if (values.size() == 1) {
                        conn.setRequestProperty(name, values.get(0));
                    } else if (values.size() > 1) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < values.size(); i++) {
                            if (i > 0) sb.append(", ");
                            sb.append(values.get(i));
                        }
                        conn.setRequestProperty(name, sb.toString());
                    }
                }
            }

            if (dataToSend != null && dataToSend.length > 0) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(dataToSend.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(dataToSend);
                }
            }

            int code = conn.getResponseCode();
            if (code == 429) {
                conn.disconnect();
                throw new ReCaptchaException("reCaptcha Challenge requested", urlStr);
            }
            String msg = conn.getResponseMessage();
            String latestUrl = conn.getURL() != null ? conn.getURL().toString() : urlStr;

            Map<String, List<String>> respHeaders = new LinkedHashMap<>();
            Map<String, List<String>> rawHeaders = conn.getHeaderFields();
            if (rawHeaders != null) {
                for (Map.Entry<String, List<String>> e : rawHeaders.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        respHeaders.put(e.getKey(), e.getValue());
                    }
                }
            }

            InputStream rawStream = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
            String body = "";
            if (rawStream != null) {
                String enc = conn.getContentEncoding();
                try (InputStream in = "gzip".equalsIgnoreCase(enc) ? new GZIPInputStream(rawStream) : rawStream) {
                    body = readAllUtf8(in);
                } finally {
                    conn.disconnect();
                }
            } else {
                conn.disconnect();
            }
            return new Response(code, msg != null ? msg : "", respHeaders, body, latestUrl);
        }
    }
}
