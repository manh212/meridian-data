package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Cấu hình đầy đủ cho Phòng nghe âm thanh 3D, Sân khấu ảo, 3 chế độ Stereo,
 * 10 quỹ đạo chuyển động, BRIR loa kiểm âm, Headphone EQ và Sân khấu Đa lớp 3D (4 lớp nhạc cụ).
 * Port trực tiếp từ SoundstageConfig.kt và SpatialAudioConfig.kt của MediaTool.
 */
public final class MmSpatialConfig {
    // Chế độ sân khấu
    public static final int MODE_FULL_MIX = 0;
    public static final int MODE_MULTI_LAYER = 1;
    public static final String[] MODE_NAMES = {"Toàn bản nhạc", "Đa lớp 3D (4 nhạc cụ)"};

    // Phòng nghe âm học (khớp thứ tự enum AcousticRoomPreset của C++ Steam Audio)
    public static final int ROOM_OFF = 0;
    public static final int ROOM_STUDIO = 1;
    public static final int ROOM_LIVING = 2;
    public static final int ROOM_CONCERT = 3;
    public static final String[] ROOM_NAMES = {"Tắt", "Phòng thu", "Phòng khách", "Hòa nhạc"};

    // BRIR phòng nghe & loa kiểm âm thực tế
    public static final int BRIR_NONE = 0;
    public static final int BRIR_WDR = 1;
    public static final int BRIR_BINAURAL = 2;
    public static final int BRIR_KU100 = 3;
    public static final int BRIR_FABIAN = 4;
    public static final int BRIR_CUSTOM = 5;
    public static final String[] BRIR_NAMES = {
            "Mô phỏng 3D (Steam Audio)",
            "Phòng thu WDR (KU100)",
            "Phòng nghe Binaural",
            "Loa kiểm âm KU100",
            "Loa kiểm âm FABIAN",
            "Tệp BRIR tùy chọn (.wav)"
    };
    public static final String[] BRIR_ASSETS = {
            null,
            "wdr_control_room_ku100.wav",
            "binaural_listening_room.wav",
            "ku100_anechoic_stereo.wav",
            "fabian_studio_stereo.wav",
            null
    };

    // 3 chế độ Stereo
    public static final int STEREO_MID_SIDE = 0;
    public static final int STEREO_SHARED = 1;
    public static final int STEREO_DUAL_OBJECT = 2;
    public static final String[] STEREO_NAMES = {
            "Mid/Side (giữ sân khấu)",
            "Cùng vị trí",
            "Hai nguồn L/R (±15°)"
    };

    // 10 quỹ đạo chuyển động 3D
    public static final int TRAJ_STATIC = 0;
    public static final int TRAJ_HORIZONTAL_CIRCLE = 1;
    public static final int TRAJ_VERTICAL_CIRCLE = 2;
    public static final int TRAJ_FIGURE_EIGHT = 3;
    public static final int TRAJ_LINEAR = 4;
    public static final int TRAJ_PENDULUM = 5;
    public static final int TRAJ_FRONT_BACK = 6;
    public static final int TRAJ_SPIRAL = 7;
    public static final int TRAJ_NEAR_FAR = 8;
    public static final int TRAJ_FREE_DRIFT = 9;
    public static final String[] TRAJ_NAMES = {
            "Đứng yên (Sân khấu cố định)",
            "Vòng quanh đầu",
            "Trên và dưới",
            "Hình số 8",
            "Trái sang phải",
            "Con lắc",
            "Trước ra sau",
            "Xoắn ốc quanh đầu",
            "Gần và xa",
            "Trôi tự do"
    };

    // 4 lớp nhạc cụ trong Sân khấu Đa lớp 3D
    public static final int LAYER_VOCALS = 0;
    public static final int LAYER_DRUMS = 1;
    public static final int LAYER_BASS = 2;
    public static final int LAYER_OTHER = 3;
    public static final int LAYER_COUNT = 4;
    public static final String[] LAYER_NAMES = {"Giọng hát", "Trống", "Bass", "Nhạc cụ khác"};

    public static final class LayerPose {
        public float widthPercent;
        public float elevationDeg;
        public float azimuthDeg;
        public float distanceM;
        public float gainDb;
        public boolean muted;
        public boolean solo;

        public LayerPose(float w, float el, float az, float dist, float gain, boolean m, boolean s) {
            widthPercent = clamp(w, 0f, 150f);
            elevationDeg = clamp(el, -45f, 45f);
            azimuthDeg = clamp(az, -90f, 90f);
            distanceM = clamp(dist, 0.8f, 5.0f);
            gainDb = clamp(gain, -12f, 6f);
            muted = m;
            solo = s;
        }

        public LayerPose copy() {
            return new LayerPose(widthPercent, elevationDeg, azimuthDeg, distanceM, gainDb, muted, solo);
        }
    }

    public boolean enabled = false;
    public int mode = MODE_FULL_MIX;
    public float widthPercent = 100f;
    public float elevationDeg = 0f;
    public float azimuthDeg = 0f;
    public float distanceM = 1.5f;
    public int roomPreset = ROOM_STUDIO;
    public float roomWet = 0.25f;
    public boolean preserveBass = true;
    public int hoaOrder = 2; // 2 hoặc 3
    public int brirPreset = BRIR_NONE;
    public String customBrirPath = "";
    public String customSofaPath = "";

    public int stereoMode = STEREO_MID_SIDE;
    public int trajectory = TRAJ_STATIC;
    public float cycleSeconds = 9f;
    public float spatialBlend = 0.85f; // 0.0 - 1.0 (0% - 100%)

    public int headphoneEqPreset = MmHeadphoneEq.PRESET_OFF;
    public String customEqPath = "";
    public int hissProtection = MmHissProtection.MODE_AUTO;
    public String customStemModelPath = "";
    public float preGainDb = 0f; // Gộp từ mức Tăng âm lượng khi DSP đang bật

    public final LayerPose[] layers = new LayerPose[LAYER_COUNT];

    public MmSpatialConfig() {
        resetLayers();
    }

    public void resetLayers() {
        layers[LAYER_VOCALS] = new LayerPose(40f, 5f, 0f, 1.3f, 0f, false, false);
        layers[LAYER_DRUMS] = new LayerPose(90f, -5f, 0f, 2.0f, 0f, false, false);
        layers[LAYER_BASS] = new LayerPose(50f, -10f, 0f, 1.7f, 0f, false, false);
        layers[LAYER_OTHER] = new LayerPose(120f, 5f, 0f, 1.8f, 0f, false, false);
    }

    public boolean needsDspEngine() {
        return enabled || headphoneEqPreset != MmHeadphoneEq.PRESET_OFF || Math.abs(preGainDb) > 0.05f;
    }

    public MmSpatialConfig copy() {
        MmSpatialConfig c = new MmSpatialConfig();
        c.enabled = enabled;
        c.mode = mode;
        c.widthPercent = widthPercent;
        c.elevationDeg = elevationDeg;
        c.azimuthDeg = azimuthDeg;
        c.distanceM = distanceM;
        c.roomPreset = roomPreset;
        c.roomWet = roomWet;
        c.preserveBass = preserveBass;
        c.hoaOrder = hoaOrder;
        c.brirPreset = brirPreset;
        c.customBrirPath = customBrirPath;
        c.customSofaPath = customSofaPath;
        c.stereoMode = stereoMode;
        c.trajectory = trajectory;
        c.cycleSeconds = cycleSeconds;
        c.spatialBlend = spatialBlend;
        c.headphoneEqPreset = headphoneEqPreset;
        c.customEqPath = customEqPath;
        c.hissProtection = hissProtection;
        c.customStemModelPath = customStemModelPath;
        c.preGainDb = preGainDb;
        for (int i = 0; i < LAYER_COUNT; i++) c.layers[i] = layers[i].copy();
        return c;
    }

    /** Tính vị trí động (azimuthDeg, elevationDeg, distanceM) tại thời điểm tSec cho 10 quỹ đạo 3D. */
    public void evaluateTrajectory(float tSec, float[] outAzElDist) {
        float period = clamp(cycleSeconds, 3f, 30f);
        float phase = (tSec / period) % 1f;
        if (phase < 0f) phase += 1f;
        double rad = phase * 2.0 * Math.PI;
        float baseDist = clamp(distanceM, 0.8f, 5.0f);
        float az = azimuthDeg;
        float el = elevationDeg;
        float dist = baseDist;

        switch (trajectory) {
            case TRAJ_HORIZONTAL_CIRCLE:
                az = (float) (-180.0 + phase * 360.0);
                break;
            case TRAJ_VERTICAL_CIRCLE:
                el = (float) (Math.sin(rad) * 45.0);
                az = (float) (Math.cos(rad) >= 0 ? 0.0 : 180.0);
                break;
            case TRAJ_FIGURE_EIGHT:
                az = (float) (Math.sin(rad) * 110.0);
                el = (float) (Math.sin(2.0 * rad) * 30.0);
                break;
            case TRAJ_LINEAR:
                az = -90f + 180f * phase;
                break;
            case TRAJ_PENDULUM:
                az = (float) (Math.sin(rad) * 90.0);
                break;
            case TRAJ_FRONT_BACK:
                az = (float) (Math.cos(rad) >= 0 ? 0.0 : 180.0);
                dist = (float) (baseDist * (0.7 + 0.5 * Math.abs(Math.sin(rad))));
                break;
            case TRAJ_SPIRAL:
                az = (float) (-180.0 + phase * 360.0);
                el = (float) (Math.sin(rad) * 35.0);
                dist = (float) (baseDist * (0.8 + 0.35 * Math.cos(rad)));
                break;
            case TRAJ_NEAR_FAR:
                dist = (float) clamp((float) (0.8 + (baseDist + 1.5 - 0.8) * (0.5 - 0.5 * Math.cos(rad))), 0.8f, 5.0f);
                break;
            case TRAJ_FREE_DRIFT:
                az = (float) (Math.sin(rad) * 85.0 + Math.cos(rad * 0.5) * 25.0);
                el = (float) (Math.sin(rad * 1.5) * 25.0);
                dist = (float) clamp((float) (baseDist * (0.75 + 0.35 * Math.sin(rad * 0.7))), 0.8f, 5.0f);
                break;
            case TRAJ_STATIC:
            default:
                break;
        }
        outAzElDist[0] = az;
        outAzElDist[1] = clamp(el, -45f, 45f);
        outAzElDist[2] = clamp(dist, 0.8f, 5.0f);
    }

    public static MmSpatialConfig load(Context c) {
        MmSpatialConfig cfg = new MmSpatialConfig();
        SharedPreferences p = Mm.prefs(c);
        cfg.enabled = p.getBoolean("sp_enabled", false);
        cfg.mode = clampInt(p.getInt("sp_mode", MODE_FULL_MIX), 0, 1);
        cfg.widthPercent = clamp(p.getFloat("sp_width", 100f), 0f, 150f);
        cfg.elevationDeg = clamp(p.getFloat("sp_elev", 0f), -45f, 45f);
        cfg.azimuthDeg = clamp(p.getFloat("sp_azim", 0f), -90f, 90f);
        cfg.distanceM = clamp(p.getFloat("sp_dist", 1.5f), 0.8f, 5.0f);
        cfg.roomPreset = clampInt(p.getInt("sp_room", ROOM_STUDIO), 0, ROOM_NAMES.length - 1);
        cfg.roomWet = clamp(p.getFloat("sp_room_wet", 0.25f), 0f, 1f);
        cfg.preserveBass = p.getBoolean("sp_preserve_bass", true);
        cfg.hoaOrder = p.getInt("sp_hoa", 2) >= 3 ? 3 : 2;
        cfg.brirPreset = clampInt(p.getInt("sp_brir", BRIR_NONE), 0, BRIR_NAMES.length - 1);
        cfg.customBrirPath = p.getString("sp_brir_path", "");
        cfg.customSofaPath = p.getString("sp_sofa_path", "");
        cfg.stereoMode = clampInt(p.getInt("sp_stereo", STEREO_MID_SIDE), 0, STEREO_NAMES.length - 1);
        cfg.trajectory = clampInt(p.getInt("sp_traj", TRAJ_STATIC), 0, TRAJ_NAMES.length - 1);
        cfg.cycleSeconds = clamp(p.getFloat("sp_cycle", 9f), 3f, 30f);
        cfg.spatialBlend = clamp(p.getFloat("sp_blend", 0.85f), 0f, 1f);
        cfg.headphoneEqPreset = clampInt(p.getInt("sp_heq", MmHeadphoneEq.PRESET_OFF), 0, MmHeadphoneEq.PRESET_NAMES.length - 1);
        cfg.customEqPath = p.getString("sp_heq_path", "");
        cfg.hissProtection = clampInt(p.getInt("sp_hiss", MmHissProtection.MODE_AUTO), 0, MmHissProtection.MODE_NAMES.length - 1);
        cfg.customStemModelPath = p.getString("sp_stem_model", "");
        for (int i = 0; i < LAYER_COUNT; i++) {
            LayerPose def = cfg.layers[i];
            String pre = "sp_l" + i + "_";
            cfg.layers[i] = new LayerPose(
                    p.getFloat(pre + "w", def.widthPercent),
                    p.getFloat(pre + "el", def.elevationDeg),
                    p.getFloat(pre + "az", def.azimuthDeg),
                    p.getFloat(pre + "d", def.distanceM),
                    p.getFloat(pre + "g", def.gainDb),
                    p.getBoolean(pre + "m", false),
                    p.getBoolean(pre + "s", false)
            );
        }
        return cfg;
    }

    public void save(Context c) {
        SharedPreferences.Editor e = Mm.prefs(c).edit();
        e.putBoolean("sp_enabled", enabled);
        e.putInt("sp_mode", mode);
        e.putFloat("sp_width", widthPercent);
        e.putFloat("sp_elev", elevationDeg);
        e.putFloat("sp_azim", azimuthDeg);
        e.putFloat("sp_dist", distanceM);
        e.putInt("sp_room", roomPreset);
        e.putFloat("sp_room_wet", roomWet);
        e.putBoolean("sp_preserve_bass", preserveBass);
        e.putInt("sp_hoa", hoaOrder);
        e.putInt("sp_brir", brirPreset);
        e.putString("sp_brir_path", customBrirPath != null ? customBrirPath : "");
        e.putString("sp_sofa_path", customSofaPath != null ? customSofaPath : "");
        e.putInt("sp_stereo", stereoMode);
        e.putInt("sp_traj", trajectory);
        e.putFloat("sp_cycle", cycleSeconds);
        e.putFloat("sp_blend", spatialBlend);
        e.putInt("sp_heq", headphoneEqPreset);
        e.putString("sp_heq_path", customEqPath != null ? customEqPath : "");
        e.putInt("sp_hiss", hissProtection);
        e.putString("sp_stem_model", customStemModelPath != null ? customStemModelPath : "");
        for (int i = 0; i < LAYER_COUNT; i++) {
            LayerPose lp = layers[i];
            String pre = "sp_l" + i + "_";
            e.putFloat(pre + "w", lp.widthPercent);
            e.putFloat(pre + "el", lp.elevationDeg);
            e.putFloat(pre + "az", lp.azimuthDeg);
            e.putFloat(pre + "d", lp.distanceM);
            e.putFloat(pre + "g", lp.gainDb);
            e.putBoolean(pre + "m", lp.muted);
            e.putBoolean(pre + "s", lp.solo);
        }
        e.apply();
    }

    /** Áp dụng preset nhanh cho 3 tư thế nằm (thay thế hoàn toàn hệ thống 8D cũ bằng Steam Audio 4.8.1). */
    public void applyPosturePreset(int posture) {
        enabled = true;
        mode = MODE_FULL_MIX;
        trajectory = TRAJ_STATIC;
        if (posture == 1) { // Nằm nghiêng trái -> xoay sân khấu về phía tai phải tự nhiên
            azimuthDeg = -55f;
            elevationDeg = 0f;
        } else if (posture == 2) { // Nằm nghiêng phải
            azimuthDeg = 55f;
            elevationDeg = 0f;
        } else if (posture == 3) { // Nằm ngửa -> nâng sân khấu lên phía trên
            azimuthDeg = 0f;
            elevationDeg = 35f;
        } else {
            azimuthDeg = 0f;
            elevationDeg = 0f;
        }
    }

    /**
     * Trả về đường dẫn tệp BRIR .wav thực:
     * 1) Nếu là tệp tùy chọn: trả trực tiếp customBrirPath.
     * 2) Ưu tiên đọc từ thư mục assets/brir/ của plugin meridian_music qua PluginHostBridge.getPluginAssetFile.
     * 3) Dự phòng quét thư mục plugins/meridian_music trên bộ nhớ trong của host.
     * 4) Cuối cùng mới thử AssetManager / ClassLoader (khi chạy độc lập).
     */
    public String resolveBrirPath(Context c) {
        if (brirPreset == BRIR_NONE) return "";
        if (brirPreset == BRIR_CUSTOM) {
            File f = customBrirPath != null ? new File(customBrirPath) : null;
            return f != null && f.isFile() ? f.getAbsolutePath() : "";
        }
        if (brirPreset < 0 || brirPreset >= BRIR_ASSETS.length || BRIR_ASSETS[brirPreset] == null) return "";
        String assetName = BRIR_ASSETS[brirPreset];
        String rel = "brir/" + assetName;
        // 1. Hỏi trực tiếp PluginHostBridge.getPluginAssetFile (bản host mới)
        try {
            Class<?> bridge = Class.forName("com.google.android.accessibility.talkback.appstore.PluginHostBridge");
            java.lang.reflect.Method m = bridge.getMethod("getPluginAssetFile", Context.class, String.class, String.class);
            Object res = m.invoke(null, c, MusicHost.PLUGIN_ID, rel);
            if (res instanceof File && ((File) res).isFile() && ((File) res).length() > 44L) {
                return ((File) res).getAbsolutePath();
            }
        } catch (Throwable ignored) {}
        // 2. Dự phòng tìm trong thư mục cài plugin của host (files/plugins/meridian_music/...)
        try {
            File plugRoot = new File(c.getFilesDir(), "plugins/" + MusicHost.PLUGIN_ID);
            if (plugRoot.isDirectory()) {
                File[] vers = plugRoot.listFiles();
                if (vers != null) {
                    File best = null;
                    for (File v : vers) {
                        File cand = new File(v, "assets/" + rel);
                        if (cand.isFile() && cand.length() > 44L) {
                            if (best == null || cand.lastModified() > best.lastModified()) best = cand;
                        }
                    }
                    if (best != null) return best.getAbsolutePath();
                }
            }
        } catch (Throwable ignored) {}
        // 3. Dự phòng trích xuất từ AssetManager / ClassLoader
        try {
            File dir = new File(c.getFilesDir(), "meridian_music_brir");
            if (!dir.exists()) dir.mkdirs();
            File target = new File(dir, assetName);
            if (!target.isFile() || target.length() <= 44L) {
                InputStream in = null;
                try {
                    in = c.getAssets().open(rel);
                } catch (Throwable ignored) {
                    in = MmSpatialConfig.class.getClassLoader().getResourceAsStream("assets/" + rel);
                }
                if (in == null) return "";
                FileOutputStream out = new FileOutputStream(target);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
            }
            return target.isFile() && target.length() > 44L ? target.getAbsolutePath() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Float.isNaN(v) || Float.isInfinite(v) ? lo : Math.max(lo, Math.min(hi, v));
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
