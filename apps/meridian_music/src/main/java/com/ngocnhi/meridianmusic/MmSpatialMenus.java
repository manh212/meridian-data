package com.ngocnhi.meridianmusic;

import android.os.Bundle;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import static com.ngocnhi.meridianmusic.MmSpatialConfig.*;

/** Rebuild each settings page from the current mix, not a snapshot from its parent. */
final class MmSpatialMenus {

    private MmSpatialMenus() {}

    static final String STEM_SOURCE = "stem-source";

    // The settings and source picker also work while the service is starting or idle.
    static MmSpatialConfig config(MusicActivity a) {
        MusicService m = MusicService.inst;
        return m != null ? m.spatialConfig : MmSpatialConfig.load(a);
    }

    static void apply(MusicActivity a, MmSpatialConfig next) {
        MusicService m = MusicService.inst;
        if (m != null) m.updateSpatialConfig(next);
        else next.save(a);
    }

    private static String current() {
        MusicService m = MusicService.inst;
        return m == null ? null : m.current();
    }

    static String summaryLabel(MusicActivity a) {
        MmSpatialConfig c = config(a);
        if (!c.enabled) return "3D tắt";
        if (c.mode == MmSpatialConfig.MODE_MULTI_LAYER) {
            boolean ready = ready(a);
            return ready ? "Đa lớp 3D, 4 nhạc cụ" : "Đa lớp 3D";
        }
        if (usesBrir(c)) {
            return MmSpatialConfig.BRIR_NAMES[Math.max(0, Math.min(c.brirPreset, MmSpatialConfig.BRIR_NAMES.length - 1))];
        }
        return MmSpatialConfig.ROOM_NAMES[c.roomPreset] + ", " + MmSpatialConfig.TRAJ_NAMES[c.trajectory];
    }

    static String eqLabel(MusicActivity a) {
        int idx = Math.max(0, Math.min(MmHeadphoneEq.PRESET_NAMES.length - 1, config(a).headphoneEqPreset));
        return MmHeadphoneEq.PRESET_NAMES[idx];
    }

    /** Mở meridian_file_manager ở chế độ chọn tệp lọc theo đuôi (.wav, .sofa, .txt, .onnx). */
    static void pickViaFileManager(final MusicActivity a, String key, String exts, String title) {
        Bundle extras = new Bundle();
        extras.putBoolean(MusicHost.FM_EXTRA_PICK_MODE, true);
        extras.putString(MusicHost.FM_EXTRA_PICK_EXTS, exts);
        extras.putString(MusicHost.FM_EXTRA_PICK_TITLE, title);
        extras.putString(MusicHost.FM_EXTRA_PICK_CALLBACK_PLUGIN, MusicHost.PLUGIN_ID);
        extras.putString(MusicHost.FM_EXTRA_PICK_CALLBACK_CLASS, MusicActivity.class.getName());
        extras.putString(MusicHost.FM_EXTRA_PICK_CALLBACK_KEY, key);
        if (!PluginHostBridge.launchProxyActivity(a, MusicHost.FM_PLUGIN_ID, MusicHost.FM_ACTIVITY_CLASS, extras, false)) {
            a.say("Không mở được Quản lý tệp Meridian. Hãy dùng mục nhập đường dẫn thủ công.");
        }
    }

    private interface Change { void apply(MmSpatialConfig config); }

    private static void change(MusicActivity a, Change edit) {
        MmSpatialConfig next = config(a).copy();
        edit.apply(next);
        apply(a, next);
    }

    static void pitchMenu(MusicActivity a) {
        MmOptionSheet.open(a, "Cao độ", s -> {
            int current = Math.round(MmSonicPitch.semitonesFromPitch(a.svc().pitch));
            for (int i = -12; i <= 12; i++) {
                final int k = i;
                s.radio(k == 0 ? "Bình thường" : (k > 0 ? "+" : "") + k + " nửa cung",
                        k == current, () -> {
                            if (k != current) a.svc().setPitchSemitones(k);
                            s.close();
                        });
            }
        });
    }

    static void headphoneEqMenu(MusicActivity a) {
        MmOptionSheet.open(a, "Bộ chỉnh âm và bù tai nghe", s -> {
            MmSpatialConfig c = config(a);
            for (int i = 0; i < MmHeadphoneEq.PRESET_NAMES.length; i++) {
                final int k = i;
                if (k == MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ) {
                    asset(a, s, "AutoEQ", "autoeq", ".txt", c.customEqPath,
                            c.headphoneEqPreset == k, null);
                } else {
                    s.radio(MmHeadphoneEq.PRESET_NAMES[k], k == c.headphoneEqPreset, () -> {
                        if (k != c.headphoneEqPreset) change(a, x -> x.headphoneEqPreset = k);
                        s.close();
                    });
                }
            }
        });
    }

    private static void asset(MusicActivity a, MmOptionSheet s, String label, String key,
                              String ext, String path, boolean selected, Runnable reset) {
        File previous = new File(path == null ? "" : path);
        String name = previous.isFile() ? previous.getName() : "Không tìm thấy tệp";
        MmOptionSheet.Page page = sub -> {
            String title = "Chọn tệp " + label + " (" + ext + ")";
            if (!selected && previous.isFile()) {
                sub.action("reuse", "Dùng " + name, () -> {
                    a.applyPickedAsset(key, previous.getAbsolutePath());
                    sub.close();
                });
            }
            sub.action("file", title, () -> {
                sub.close();
                pickViaFileManager(a, key, ext, title);
            });
            sub.action("path", "Nhập đường dẫn", () ->
                    a.askText(title, "Đường dẫn " + ext, path, false, value -> {
                        a.applyPickedAsset(key, value.trim());
                        sub.close();
                    }));
            if (selected && reset != null) {
                sub.action("default", "Dùng mặc định", () -> { reset.run(); sub.close(); });
            }
        };
        if ("autoeq".equals(key) || "brir".equals(key))
            s.custom(label, selected ? name : "", selected, page);
        else s.child(label, selected ? name : "", page);
    }

    static void soundstageMenu(MusicActivity a) {
        MmOptionSheet.open(a, "Tách nhạc và chỉnh âm 3D", s -> spatial(a, s));
    }

    private static boolean usesBrir(MmSpatialConfig c) {
        return c.mode == MODE_FULL_MIX && MmSpatialNative.isAvailable() && c.brirPreset != BRIR_NONE
                && (c.brirPreset != BRIR_CUSTOM || new File(c.customBrirPath).isFile());
    }

    private static boolean ready(MusicActivity a) {
        String track = current();
        return local(track) && MmStemSeparator.hasStems(a, track);
    }

    private static void spatial(MusicActivity a, MmOptionSheet s) {
        MmSpatialConfig c = config(a);
        boolean multi = c.mode == MODE_MULTI_LAYER;
        boolean activeMix = c.enabled && (!multi || ready(a));
        s.choice("Chế độ", new String[]{"Tắt", "Toàn bản nhạc", "Đa lớp 3D"},
                c.enabled ? c.mode + 1 : 0, k -> change(a, x -> {
                    x.enabled = k != 0;
                    if (x.enabled) x.mode = k - 1;
                }));
        String song = source(a);
        String sourceName = song == null ? "Chọn bài trên máy" : Mm.title(song);
        s.child("Tách nhạc", sourceName, sub -> separation(a, sub));
        // Missing stems must not hide the normal 3D path. Switching is explicit,
        // not a side effect of browsing the picker or receiving an AI callback.
        String label = activeMix ? (multi ? "Đa lớp" : "Toàn bản nhạc")
                : c.enabled ? "Chuyển sang toàn bản nhạc" : "Bật cho toàn bản nhạc";
        s.child("Chỉnh âm 3D", label, () -> {
            if (!activeMix) change(a, x -> { x.enabled = true; x.mode = MODE_FULL_MIX; });
        }, sub -> adjust(a, sub));
        if (MmStemSeparator.isBusy()) s.action("cancel", "Hủy tác vụ AI", MmStemSeparator::cancel);
    }

    private static void adjust(MusicActivity a, MmOptionSheet s) {
        MmSpatialConfig c = config(a);
        if (!c.enabled) return;
        boolean multi = c.mode == MODE_MULTI_LAYER;
        if (multi && !ready(a)) return;
        if (multi) s.child("Các lớp nhạc cụ", "", sub -> layers(a, sub));
        s.range("Cường độ 3D", Math.round(c.spatialBlend * 100), 0, 100, 5, "%",
                k -> change(a, x -> x.spatialBlend = k / 100f));
        if (c.spatialBlend > 0) {
            String room = usesBrir(c) ? BRIR_NAMES[c.brirPreset] : ROOM_NAMES[c.roomPreset];
            s.child("Phòng âm thanh", room, sub -> roomSettings(a, sub));
            if (!multi) s.child("Sân khấu", TRAJ_NAMES[c.trajectory], sub -> stage(a, sub));
            s.child("Xử lý âm thanh", "", sub -> effects(a, sub));
        }
        s.action("reset", "Đặt lại âm thanh 3D", () -> a.confirm(
                "Đặt lại âm thanh 3D?", "Đặt lại", () -> {
                    MmSpatialConfig old = config(a);
                    MmSpatialConfig def = new MmSpatialConfig();
                    def.headphoneEqPreset = old.headphoneEqPreset;
                    def.customEqPath = old.customEqPath;
                    def.customStemModelPath = old.customStemModelPath;
                    def.customBrirPath = old.customBrirPath;
                    apply(a, def);
                    s.refresh(true);
                }));
    }

    private static boolean spatialActive(MusicActivity a, MmSpatialConfig c) {
        return c.enabled && c.spatialBlend > 0 && (c.mode == MODE_FULL_MIX || ready(a));
    }

    private static void effects(MusicActivity a, MmOptionSheet s) {
        MmSpatialConfig c = config(a);
        if (!spatialActive(a, c)) return;
        if (c.mode == MODE_FULL_MIX || MmSpatialNative.isAvailable()) {
            s.toggle("Giữ âm trầm", c.preserveBass, () -> change(a, x -> x.preserveBass = !x.preserveBass));
        }
        s.choice("Lọc tiếng xì", MmHissProtection.MODE_NAMES, c.hissProtection,
                k -> change(a, x -> x.hissProtection = k));
        if (MmSpatialNative.isAvailable() && !usesBrir(c)) {
            asset(a, s, "HRTF cá nhân", "sofa", ".sofa", c.customSofaPath,
                    !c.customSofaPath.isEmpty(), () -> change(a, x -> x.customSofaPath = ""));
        }
    }

    private static void roomSettings(MusicActivity a, MmOptionSheet s) {
        MmSpatialConfig c = config(a);
        if (!spatialActive(a, c)) return;
        boolean brir = usesBrir(c);
        String room = brir ? BRIR_NAMES[c.brirPreset] : ROOM_NAMES[c.roomPreset];
        s.child("Loại phòng", room, picker -> roomPicker(a, picker));
        if (brir || c.roomPreset == ROOM_OFF) return;
        s.range("Độ vang", Math.round(c.roomWet * 100), 0, 65, 5, "%",
                k -> change(a, x -> x.roomWet = k / 100f));
        if (MmSpatialNative.isAvailable() && c.roomWet > 0.01f) {
            s.choice("Bậc không gian HOA", new String[]{"Bậc 2", "Bậc 3"}, c.hoaOrder - 2,
                    k -> change(a, x -> x.hoaOrder = k + 2));
        }
    }

    private static void roomPicker(MusicActivity a, MmOptionSheet picker) {
        MmSpatialConfig c = config(a);
        if (!spatialActive(a, c)) return;
        boolean brir = usesBrir(c);
        boolean canUseBrir = c.mode == MODE_FULL_MIX && MmSpatialNative.isAvailable();
        for (int i = 0; i < ROOM_NAMES.length; i++) {
            final int k = i;
            picker.radio(ROOM_NAMES[k], !brir && k == c.roomPreset, () -> {
                if (brir || k != c.roomPreset) change(a, x -> {
                    x.roomPreset = k;
                    // Multi-layer ignores BRIR; don't erase the full mix preset.
                    if (canUseBrir) x.brirPreset = BRIR_NONE;
                });
                picker.close();
            });
        }
        if (!canUseBrir) return;
        for (int i = 1; i < BRIR_CUSTOM; i++) {
            final int k = i;
            picker.radio(BRIR_NAMES[k], k == c.brirPreset, () -> {
                if (k != c.brirPreset) change(a, x -> x.brirPreset = k);
                picker.close();
            });
        }
        asset(a, picker, "BRIR tùy chỉnh", "brir", ".wav", c.customBrirPath,
                brir && c.brirPreset == BRIR_CUSTOM, null);
    }

    private static void stage(MusicActivity a, MmOptionSheet s) {
        MmSpatialConfig c = config(a);
        if (c.mode != MODE_FULL_MIX || !spatialActive(a, c)) return;
        boolean brir = usesBrir(c);
        s.choice("Stereo", STEREO_NAMES, c.stereoMode, k -> change(a, x -> x.stereoMode = k));
        if (c.stereoMode != STEREO_SHARED) {
            s.range("Độ rộng", Math.round(c.widthPercent), 0, 150, 10, "%",
                    k -> change(a, x -> x.widthPercent = k));
        }
        int t = c.trajectory;
        s.choice("Quỹ đạo", TRAJ_NAMES, t, k -> change(a, x -> x.trajectory = k));
        if (t != TRAJ_STATIC) {
            s.range("Chu kỳ", Math.round(c.cycleSeconds), 3, 30, 1, " giây",
                    k -> change(a, x -> x.cycleSeconds = k));
        } else if (!brir) {
            String[] names = {"Ngồi thẳng", "Nằm nghiêng trái", "Nằm nghiêng phải", "Nằm ngửa"};
            int idx = -1;
            for (int i = 0; i < names.length; i++) {
                MmSpatialConfig pose = new MmSpatialConfig();
                pose.applyPosturePreset(i);
                if (pose.azimuthDeg == c.azimuthDeg && pose.elevationDeg == c.elevationDeg) idx = i;
            }
            int selected = idx;
            s.child("Tư thế nghe", selected < 0 ? "Tùy chỉnh" : names[selected], sub -> {
                for (int i = 0; i < names.length; i++) {
                    final int k = i;
                    sub.radio(names[k], k == selected, () -> {
                        if (k != selected) change(a, x -> x.applyPosturePreset(k));
                        sub.close();
                    });
                }
            });
        }
        // Match MmSpatialConfig.evaluateTrajectory: only offer axes not driven by the animation.
        if (t == TRAJ_STATIC || t == TRAJ_NEAR_FAR) {
            s.range("Góc ngang", Math.round(c.azimuthDeg), -90, 90, 5, "°",
                    k -> change(a, x -> x.azimuthDeg = k));
        }
        if (!brir && t != TRAJ_VERTICAL_CIRCLE && t != TRAJ_FIGURE_EIGHT
                && t != TRAJ_SPIRAL && t != TRAJ_FREE_DRIFT) {
            s.range("Góc cao", Math.round(c.elevationDeg), -45, 45, 5, "°",
                    k -> change(a, x -> x.elevationDeg = k));
        }
        s.range("Khoảng cách", Math.round(c.distanceM * 100), 80, 500, 10, " cm",
                k -> change(a, x -> x.distanceM = k / 100f));
    }

    private static final String STEM_HISTORY = "sp_stem_sources";

    private static boolean local(String path) {
        if (path == null || path.isEmpty() || MmOnlineExtractor.isOnlineUri(path)) return false;
        if (path.startsWith("content:")) return true;
        File f = new File(path);
        return f.isAbsolute() && f.isFile() && f.canRead();
    }

    private static String source(MusicActivity a) {
        if (a.stemSource != null) return local(a.stemSource) ? a.stemSource : null;
        String playing = current();
        return local(playing) ? playing : null;
    }

    static void pickedSource(MusicActivity a, String path) {
        if (!local(path) || (!path.startsWith("content:") && !Mm.isAudio(path))) {
            a.say("Không mở được bài này. Hãy chọn lại tệp âm thanh.");
            return;
        }
        a.stemSource = path;
        if (a.optionSheet == null) MmOptionSheet.open(a, "Tách nhạc", s -> separation(a, s));
        else a.optionSheet.refresh(true);
    }

    private static void separation(MusicActivity a, MmOptionSheet s) {
        if (MmStemSeparator.isBusy()) {
            s.action("cancel", "Hủy tác vụ AI", MmStemSeparator::cancel);
            return;
        }
        String song = source(a);
        if (a.stemSource != null && !local(a.stemSource)) {
            s.note("Không còn truy cập được tệp gốc. Hãy chọn lại bài.");
            song = null;
        }
        final String track = song;
        boolean split = track != null && MmStemSeparator.hasStems(a, track);
        boolean runtime = MmStemSeparator.isOnnxRuntimeAvailable();
        String path = config(a).customStemModelPath;
        boolean model = MmStemSeparator.resolveModelFile(a, path) != null;
        String label = track == null ? "" : (split ? "Đã tách, " : "") + Mm.title(track);
        if (track == null && MmOnlineExtractor.isOnlineUri(current()))
            s.note("Bài đang phát trực tuyến. Chọn tệp đã tải về để tách.");
        s.child("Chọn bài trên máy", label, new Sources(a));
        if (split) {
            boolean same = track.equals(current());
            MmSpatialConfig config = config(a);
            if (same && config.enabled && config.mode == MODE_MULTI_LAYER) {
                s.child("Các lớp nhạc cụ", "", sub -> layers(a, sub));
            } else {
                s.action("use", same ? "Bật 4 lớp cho bài này" : "Phát bản đã tách",
                        () -> {
                            if (a.optionSheet == s && !a.isFinishing() && !a.isDestroyed()
                                    && MusicService.listener == a) useStems(a, track);
                        });
            }
        } else if (runtime && model && track != null) {
            s.action("split", "Tách 4 nhạc cụ", () -> {
                if (local(track) && !MmStemSeparator.isBusy()) {
                    a.stemSource = track;
                    MmStemSeparator.separateTrack(a, track, path, progress(a, track));
                } else a.say("Hãy chọn lại bài trên máy");
            });
        } else if (!runtime) {
            s.note("Thiếu bộ xử lý ONNX. Vẫn có thể mở bài đã tách.");
        } else if (!model) {
            s.action("download", "Tải mô hình Demucs (304 MB)", () ->
                    MmStemSeparator.downloadModel(a, progress(a, null)));
        }
        String[] cache = MmStemSeparator.stemsCacheRoot(a).list();
        if (runtime || (cache != null && cache.length > 0)) {
            s.child("Dữ liệu AI", runtime && model ? "Đã có mô hình" : "", sub -> {
                if (MmStemSeparator.isBusy()) return;
                String file = config(a).customStemModelPath;
                if (MmStemSeparator.isOnnxRuntimeAvailable()) {
                    asset(a, sub, "Mô hình Demucs", "onnx", ".onnx", file, !file.isEmpty(),
                            () -> change(a, x -> x.customStemModelPath = ""));
                }
                String[] entries = MmStemSeparator.stemsCacheRoot(a).list();
                if (entries != null && entries.length != 0) {
                    sub.action("cache", "Xóa bộ nhớ đệm nhạc cụ", () ->
                            a.confirm("Xóa các bài đã tách khỏi bộ nhớ đệm?", "Xóa", () -> {
                                if (!MmStemSeparator.isBusy()) MmStemSeparator.clearStemCache(a);
                                sub.refresh(true);
                            }));
                }
            });
        }
    }

    private static void useStems(MusicActivity a, String path) {
        if (!local(path) || !MmStemSeparator.hasStems(a, path)) {
            a.say("Không tìm thấy bài gốc hoặc đủ 4 lớp nhạc cụ");
            return;
        }
        MusicService m = a.svc();
        if (!m.spatialConfig.enabled || m.spatialConfig.mode != MODE_MULTI_LAYER)
            change(a, x -> { x.enabled = true; x.mode = MODE_MULTI_LAYER; });
        if (path.equals(m.current())) return;
        int index = m.queue.indexOf(path);
        if (index < 0) {
            boolean empty = m.queue.isEmpty();
            m.addNext(Collections.singletonList(path));
            if (empty) return; // addNext starts an empty queue itself.
            index = m.queue.indexOf(path);
        }
        if (index >= 0) m.playIndex(index, true);
    }

    /** Old cache folders are hashes, not song names. Only list a match after checking the
     * original and all four outputs. Library I/O and URI permission checks stay off the UI. */
    private static final class Sources implements MmOptionSheet.Page {
        private final MusicActivity a;
        private final List<String> separated = new ArrayList<>(), other = new ArrayList<>();
        private boolean started, loaded, onlySeparated, cachePresent;

        Sources(MusicActivity activity) { a = activity; }

        public void build(MmOptionSheet s) {
            s.action("file", "Chọn tệp âm thanh", () -> {
                s.close();
                pickViaFileManager(a, STEM_SOURCE, android.text.TextUtils.join(",", Mm.EXTS), "Chọn bài để tách");
            });
            s.action("path", "Nhập đường dẫn", () ->
                    a.askText("Chọn bài để tách", "Đường dẫn tệp âm thanh", "", false, path -> {
                        pickedSource(a, path.trim());
                        s.close();
                    }));
            if (!started) {
                started = true;
                LinkedHashSet<String> paths = new LinkedHashSet<>();
                paths.add(source(a));
                MusicService m = MusicService.inst;
                if (m != null) {
                    paths.add(m.current());
                    paths.addAll(m.queue);
                }
                new Thread(() -> scan(s, paths), "MusicStemSources").start();
            }
            if (!loaded) { s.note("Đang tìm bài trên máy"); return; }
            if (!separated.isEmpty() && !other.isEmpty())
                s.toggle("Chỉ hiện bài đã tách", onlySeparated, () -> onlySeparated = !onlySeparated);
            if (cachePresent && separated.isEmpty())
                s.note("Chưa khớp được bản đã tách. Chọn lại tệp gốc chưa đổi tên hoặc vị trí.");
            for (String path : separated) row(s, path, true);
            if (!onlySeparated) for (String path : other) row(s, path, false);
        }

        private void row(MmOptionSheet s, String path, boolean done) {
            String name = (done ? "Đã tách: " : "") + Mm.title(path);
            if (path.equals(current())) name += ", bài hiện tại";
            s.action(path, name, () -> {
                if (local(path)) a.stemSource = path;
                else a.say("Không còn truy cập được tệp gốc");
                s.close();
            });
        }

        private void scan(MmOptionSheet sheet, LinkedHashSet<String> paths) {
            List<String> hits = new ArrayList<>(), rest = new ArrayList<>();
            String[] files = MmStemSeparator.stemsCacheRoot(a).list();
            boolean cache = files != null && files.length != 0;
            try {
                paths.addAll(Mm.stringList(a, STEM_HISTORY));
                paths.addAll(Mm.stringList(a, "queue"));
                paths.addAll(Mm.recent(a));
                for (String list : Mm.playlistNames(a)) paths.addAll(Mm.playlist(a, list));
                for (Mm.Track item : Mm.library()) paths.add(item.path);
                for (String path : paths) {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (!local(path)) continue;
                    if (path.startsWith("content:")) {
                        try (android.content.res.AssetFileDescriptor fd = a.getContentResolver()
                                .openAssetFileDescriptor(android.net.Uri.parse(path), "r")) {
                            if (fd == null) continue;
                        } catch (Exception denied) { continue; }
                    }
                    if (cache && MmStemSeparator.hasStems(a, path)) hits.add(path);
                    else rest.add(path);
                }
            } catch (RuntimeException ignored) {
                // Manual file selection remains available even if a media provider disappeared.
            }
            a.h.post(() -> {
                if (a.isFinishing() || a.isDestroyed() || a.optionSheet != sheet) return;
                separated.addAll(hits);
                other.addAll(rest);
                cachePresent = cache;
                loaded = true;
                sheet.refresh(false);
            });
        }
    }

    private static MmStemSeparator.ProgressListener progress(MusicActivity a, String track) {
        return new MmStemSeparator.ProgressListener() {
            private int lastSpoken = -25;
            public void onProgress(int percent, String message) {
                if (percent - lastSpoken < 20) return;
                lastSpoken = percent;
                a.h.post(() -> {
                    if (!a.isFinishing() && !a.isDestroyed()) a.say(message);
                });
            }

            public void onDone(boolean ok, String message) {
                a.h.postDelayed(() -> {
                    MusicService m = MusicService.inst;
                    if (ok && track != null && MmStemSeparator.hasStems(a, track)) {
                        List<String> paths = Mm.stringList(a, STEM_HISTORY);
                        if (!paths.contains(track)) {
                            paths.add(track);
                            Mm.saveStringList(a, STEM_HISTORY, paths);
                        }
                    }
                    // The user may have changed tracks or turned the effect off during separation.
                    if (ok && track != null && m != null && track.equals(m.current())
                            && m.spatialConfig.enabled && m.spatialConfig.mode == MODE_MULTI_LAYER) {
                        m.reloadSpatialEngine();
                    }
                    if (a.isFinishing() || a.isDestroyed()) return;
                    a.say(message);
                    if (a.optionSheet != null) a.optionSheet.refresh(true);
                }, 100);
            }
        };
    }

    private static boolean solo(MmSpatialConfig c) {
        for (LayerPose p : c.layers) if (p.solo) return true;
        return false;
    }

    private static void layers(MusicActivity a, MmOptionSheet s) {
        MmSpatialConfig c = config(a);
        if (!c.enabled || c.mode != MODE_MULTI_LAYER || !ready(a)) return;
        for (int i = 0; i < LAYER_COUNT; i++) {
            final int k = i;
            LayerPose p = c.layers[k];
            String status = p.solo ? "Nghe riêng" : (solo(c) || p.muted) ? "Tắt tiếng" : "";
            s.child(LAYER_NAMES[k], status, sub -> layer(a, sub, k));
        }
        s.action("reset", "Đặt lại các lớp", () -> a.confirm(
                "Đặt lại cả 4 lớp nhạc cụ?", "Đặt lại", () -> {
                    change(a, MmSpatialConfig::resetLayers);
                    s.refresh(true);
                }));
    }

    private static void layer(MusicActivity a, MmOptionSheet s, int i) {
        MmSpatialConfig c = config(a);
        if (!c.enabled || c.mode != MODE_MULTI_LAYER || !ready(a)) return;
        LayerPose p = c.layers[i];
        boolean anySolo = solo(c);
        s.toggle("Nghe riêng", p.solo, () -> change(a, x -> x.layers[i].solo = !x.layers[i].solo));
        if (!anySolo)
            s.toggle("Tắt tiếng", p.muted, () -> change(a, x -> x.layers[i].muted = !x.layers[i].muted));
        if (anySolo ? !p.solo : p.muted) return;
        s.range("Âm lượng", Math.round(p.gainDb), -12, 6, 1, " dB",
                k -> change(a, x -> x.layers[i].gainDb = k));
        if (c.spatialBlend <= 0) return;
        s.range("Góc ngang", Math.round(p.azimuthDeg), -90, 90, 10, "°",
                k -> change(a, x -> x.layers[i].azimuthDeg = k));
        if (MmSpatialNative.isAvailable()) {
            s.range("Góc cao", Math.round(p.elevationDeg), -45, 45, 5, "°",
                    k -> change(a, x -> x.layers[i].elevationDeg = k));
        }
        s.range("Khoảng cách", Math.round(p.distanceM * 100), 80, 500, 10, " cm",
                k -> change(a, x -> x.layers[i].distanceM = k / 100f));
        s.range("Độ rộng", Math.round(p.widthPercent), 0, 150, 5, "%",
                k -> change(a, x -> x.layers[i].widthPercent = k));
    }
}
