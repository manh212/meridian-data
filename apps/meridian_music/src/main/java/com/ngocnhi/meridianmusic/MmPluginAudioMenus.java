package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Cài đặt Âm trầm/Âm cao, Bộ chỉnh âm (EQ) và Không gian 3D (Toàn bản nhạc + Phòng thu thật)
 * chạy trực tiếp trong plugin meridian_music (kho phụ), đọc/ghi trực tiếp vào soundstage_3d_prefs
 * của lõi DSP trên kho chính. Riêng Phòng ảo tương tác (Steam Audio) mở giao diện Compose của kho chính.
 */
final class MmPluginAudioMenus {

    private static final String PREFS = "soundstage_3d_prefs";
    private static final String EQ_UI_PREFS = "music_eq_ui";
    private static final String EQ_LAST_PROFILE = "last_profile";
    private static final String EQ_GRAPHIC = "GRAPHIC";

    static final String PICK_HOST_AUTOEQ = "host_autoeq";
    static final String PICK_HOST_BRIR = "host_brir";
    static final String PICK_HOST_SOFA = "host_sofa";

    private static final String[] MODE_KEYS = {"FULL_MIX", "BRIR_ROOM", "ENVIRONMENT_3D"};
    private static final String[] MODE_LABELS = {"Toàn bản nhạc", "Phòng thu thật", "Phòng ảo"};

    private static final String[] ROOM_KEYS = {"OFF", "STUDIO", "LIVING_ROOM", "CONCERT_HALL", "CLUB_STAGE", "ARENA"};
    private static final String[] ROOM_LABELS = {"Tắt", "Phòng thu", "Phòng khách", "Hòa nhạc", "Sân khấu Live", "Đấu trường lớn"};

    private static final String[] QUICK_LABELS = {
            "Phòng thu gần", "Vocal nổi bật", "Sân khấu Live", "8D Quay vòng", "Rạp hòa nhạc"
    };

    private static final String[] EQ_PRESET_KEYS = {"STUDIO_NEUTRAL", "HARMAN_BALANCED", "CUSTOM_AUTOEQ"};
    private static final String[] EQ_PRESET_LABELS = {"Trung tính Studio", "Harman cân bằng", "Tệp AutoEQ (.txt)"};
    private static final String[] BAND_LABELS = {
            "31,5 Hz", "63 Hz", "125 Hz", "250 Hz", "500 Hz",
            "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz"
    };

    private static final String[][] DEFAULT_BRIR_ROOMS = {
            {"builtin_aula_carolina_cathedral", "Thánh đường lớn Aula Carolina (570 m²)"},
            {"builtin_wdr_broadcast_hall", "Hội trường phát thanh WDR 7.1 (17×11 m)"},
            {"builtin_ilmenau_tv_hall", "Trường quay lớn TV Ilmenau 7.1 (19,5×11,5 m)"},
            {"builtin_auditorium_berlin", "Khán phòng Auditorium Berlin 7.1 (10×9 m)"},
            {"builtin_surrey_seminar_hall", "Hội trường lớn Surrey (8×9 m)"},
            {"builtin_aachen_stairway_hall", "Sảnh vòm cầu thang Aachen"},
            {"builtin_aachen_lecture_hall", "Giảng đường lớn Aachen"},
            {"builtin_wdr_control_room", "Phòng thu WDR (KU100)"},
            {"builtin_binaural_listening_room", "Phòng nghe Binaural"},
            {"builtin_ku100_studio", "Loa kiểm âm KU100"},
            {"builtin_fabian_studio", "Loa kiểm âm FABIAN"},
    };

    private MmPluginAudioMenus() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SharedPreferences eqUiPrefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(EQ_UI_PREFS, Context.MODE_PRIVATE);
    }

    private static String normalizeMode(SharedPreferences p) {
        String raw = p.getString("mode", "FULL_MIX");
        String brirPreset = p.getString("brir_preset", "NONE");
        if ("FULL_MIX".equals(raw) && brirPreset != null && !"NONE".equals(brirPreset)) {
            return "BRIR_ROOM";
        }
        if ("BRIR_ROOM".equals(raw) || "ENVIRONMENT_3D".equals(raw)) return raw;
        return "FULL_MIX";
    }

    private static int indexOf(String[] arr, String value, int fallback) {
        if (value != null) {
            for (int i = 0; i < arr.length; i++) {
                if (arr[i].equals(value)) return i;
            }
        }
        return fallback;
    }

    static boolean openPanel(MusicActivity a, String panel) {
        if ("bass_treble".equals(panel)) {
            openBassTreble(a);
            return true;
        }
        if ("eq".equals(panel)) {
            openEqualizer(a);
            return true;
        }
        if ("audio".equals(panel) || "speed_pitch".equals(panel)) {
            MmOptionSheet.open(a, "Âm thanh", s -> {
                s.action("eq", "Bộ chỉnh âm", () -> {
                    s.close();
                    openEqualizer(a);
                });
                s.action("bass_treble", "Âm trầm và âm cao", () -> {
                    s.close();
                    openBassTreble(a);
                });
            });
            return true;
        }
        if (panel == null) {
            openSpatial(a);
            return true;
        }
        return false;
    }

    // =========================================================================
    //  1. ÂM TRẦM VÀ ÂM CAO
    // =========================================================================

    static void openBassTreble(MusicActivity a) {
        MmOptionSheet.open(a, "Âm trầm và âm cao", s -> {
            SharedPreferences p = prefs(a);
            int bass = Math.round(clamp(p.getFloat("bass_boost_db", 0f), -6f, 9f));
            int treble = Math.round(clamp(p.getFloat("treble_boost_db", 0f), -6f, 6f));
            s.range("Âm trầm", bass, -6, 9, 1, " dB",
                    v -> p.edit().putFloat("bass_boost_db", (float) v).apply());
            s.range("Âm cao", treble, -6, 6, 1, " dB",
                    v -> p.edit().putFloat("treble_boost_db", (float) v).apply());
        });
    }

    // =========================================================================
    //  2. BỘ CHỈNH ÂM (EQ 10 BĂNG + AUTOEQ)
    // =========================================================================

    private static int[] readGraphicGains(SharedPreferences p) {
        int[] out = new int[10];
        String raw = p.getString("graphic_eq_gains_db", null);
        if (raw == null || raw.length() > 128) return out;
        String[] parts = raw.split(",");
        for (int i = 0; i < Math.min(10, parts.length); i++) {
            try {
                int v = Math.round(Float.parseFloat(parts[i].trim()));
                out[i] = Math.max(-12, Math.min(12, v));
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static String encodeGraphicGains(int[] gains) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            if (i > 0) sb.append(',');
            sb.append(Math.max(-12, Math.min(12, gains[i])));
        }
        return sb.toString();
    }

    private static boolean isFlat(int[] gains) {
        for (int g : gains) if (g != 0) return false;
        return true;
    }

    private static String currentEqProfile(SharedPreferences p) {
        if (p.getBoolean("graphic_eq_enabled", false)) return EQ_GRAPHIC;
        String preset = p.getString("headphone_eq_preset", "OFF");
        return (preset == null || "OFF".equals(preset)) ? null : preset;
    }

    private static void setEqProfile(SharedPreferences p, String profile) {
        SharedPreferences.Editor ed = p.edit();
        if (profile == null) {
            ed.putBoolean("graphic_eq_enabled", false).putString("headphone_eq_preset", "OFF");
        } else if (EQ_GRAPHIC.equals(profile)) {
            ed.putBoolean("graphic_eq_enabled", true).putString("headphone_eq_preset", "OFF");
        } else {
            String customPath = p.getString("custom_eq_path", null);
            if ("CUSTOM_AUTOEQ".equals(profile) && (customPath == null || customPath.trim().isEmpty())) {
                ed.putBoolean("graphic_eq_enabled", true).putString("headphone_eq_preset", "OFF");
            } else {
                ed.putBoolean("graphic_eq_enabled", false).putString("headphone_eq_preset", profile);
            }
        }
        ed.apply();
    }

    static void openEqualizer(MusicActivity a) {
        MmOptionSheet.open(a, "Bộ chỉnh âm", s -> {
            SharedPreferences p = prefs(a);
            SharedPreferences ui = eqUiPrefs(a);
            String profile = currentEqProfile(p);
            boolean enabled = profile != null;

            s.toggle("Bật bộ chỉnh âm", enabled, () -> {
                if (enabled) {
                    ui.edit().putString(EQ_LAST_PROFILE, profile).apply();
                    setEqProfile(p, null);
                } else {
                    String prev = ui.getString(EQ_LAST_PROFILE, EQ_GRAPHIC);
                    setEqProfile(p, prev != null ? prev : EQ_GRAPHIC);
                }
            });
            if (!enabled) return;

            int[] gains = readGraphicGains(p);
            String[] choices = new String[2 + EQ_PRESET_LABELS.length + 1];
            choices[0] = "Tùy chỉnh";
            choices[1] = "Phẳng";
            System.arraycopy(EQ_PRESET_LABELS, 0, choices, 2, EQ_PRESET_LABELS.length);
            choices[choices.length - 1] = "Chọn tệp AutoEQ (.txt)";

            int selected;
            if (!EQ_GRAPHIC.equals(profile)) {
                selected = indexOf(EQ_PRESET_KEYS, profile, 0) + 2;
            } else {
                selected = isFlat(gains) ? 1 : 0;
            }

            s.choice("Cấu hình", choices, selected, idx -> {
                String customPath = p.getString("custom_eq_path", null);
                boolean needsFile = idx == choices.length - 1
                        || (idx - 2 >= 0 && idx - 2 < EQ_PRESET_KEYS.length
                        && "CUSTOM_AUTOEQ".equals(EQ_PRESET_KEYS[idx - 2])
                        && (customPath == null || !new File(customPath).isFile()));
                if (needsFile) {
                    MmSpatialMenus.pickViaFileManager(a, PICK_HOST_AUTOEQ, ".txt", "Chọn tệp AutoEQ (.txt)");
                } else if (idx == 0) {
                    setEqProfile(p, EQ_GRAPHIC);
                } else if (idx == 1) {
                    p.edit().putBoolean("graphic_eq_enabled", true)
                            .putString("headphone_eq_preset", "OFF")
                            .putString("graphic_eq_gains_db", "0,0,0,0,0,0,0,0,0,0").apply();
                } else {
                    setEqProfile(p, EQ_PRESET_KEYS[idx - 2]);
                }
            });

            for (int i = 0; i < 10; i++) {
                final int band = i;
                s.range(BAND_LABELS[i], gains[i], -12, 12, 1, " dB", v -> {
                    int[] updated = readGraphicGains(p);
                    updated[band] = v;
                    p.edit().putBoolean("graphic_eq_enabled", true)
                            .putString("headphone_eq_preset", "OFF")
                            .putString("graphic_eq_gains_db", encodeGraphicGains(updated)).apply();
                });
            }
        });
    }

    // =========================================================================
    //  3. KHÔNG GIAN 3D (TOÀN BẢN NHẠC + PHÒNG THU THẬT + MỞ PHÒNG ẢO)
    // =========================================================================

    static void openSpatial(MusicActivity a) {
        MmOptionSheet.open(a, "Không gian 3D", s -> {
            SharedPreferences p = prefs(a);
            boolean enabled = p.getBoolean("enabled", false);
            String mode = normalizeMode(p);
            int modeIdx = indexOf(MODE_KEYS, mode, 0);

            s.toggle("Bật 3D", enabled, () -> p.edit().putBoolean("enabled", !enabled).apply());
            s.choice("Chế độ", MODE_LABELS, modeIdx, idx -> {
                String chosen = MODE_KEYS[Math.max(0, Math.min(MODE_KEYS.length - 1, idx))];
                SharedPreferences.Editor ed = p.edit().putString("mode", chosen);
                if ("FULL_MIX".equals(chosen)) {
                    ed.putString("brir_preset", "NONE");
                } else if (MmSpatialBridge.restoreCustomRoom(chosen, p.getString("selected_brir_room_id", null),
                        p.getString("custom_brir_path", null))) {
                    ed.putString("brir_preset", "CUSTOM");
                }
                ed.apply();
            });

            if ("BRIR_ROOM".equals(mode)) {
                buildBrirSection(a, s, p);
            } else if ("ENVIRONMENT_3D".equals(mode)) {
                s.note("Phòng ảo sử dụng Steam Audio tương tác 3D.");
                s.action("open_room", "Mở Phòng ảo (Steam Audio)", () -> {
                    s.close();
                    MmSpatialMenus.openHostSpatial(a, null);
                });
            } else {
                buildFullMixSection(a, s, p);
            }
        });
    }

    private static void buildFullMixSection(MusicActivity a, MmOptionSheet s, SharedPreferences p) {
        s.child("Cấu hình nhanh", "Chọn mẫu", sub -> {
            for (int i = 0; i < QUICK_LABELS.length; i++) {
                final int k = i;
                sub.action("quick_" + k, QUICK_LABELS[k], () -> {
                    applyQuickPreset(p, k);
                    sub.close();
                });
            }
        });

        String roomKey = p.getString("room_preset", "STUDIO");
        int roomIdx = indexOf(ROOM_KEYS, roomKey, 1);
        s.choice("Phòng nghe", ROOM_LABELS, roomIdx,
                idx -> p.edit().putString("room_preset", ROOM_KEYS[idx]).apply());

        boolean hasHeadSensor = hasRotationSensor(a);
        String[] motionKeys = hasHeadSensor
                ? new String[]{"STATIC", "ORBIT_360", "SWAY_FRONT", "HEAD_TRACKING"}
                : new String[]{"STATIC", "ORBIT_360", "SWAY_FRONT"};
        String[] motionLabels = hasHeadSensor
                ? new String[]{"Cố định", "Quay 360° (8D)", "Lắc sân khấu trước", "Xoay theo điện thoại"}
                : new String[]{"Cố định", "Quay 360° (8D)", "Lắc sân khấu trước"};
        String motionKey = p.getString("motion_mode", "STATIC");
        int motionIdx = indexOf(motionKeys, motionKey, 0);
        s.choice("Chuyển động", motionLabels, motionIdx,
                idx -> p.edit().putString("motion_mode", motionKeys[idx]).apply());

        int width = Math.round(clamp(p.getFloat("width_percent", 100f), 0f, 150f));
        int azimuth = Math.round(clamp(p.getFloat("azimuth_deg", 0f), -180f, 180f));
        int elevation = Math.round(clamp(p.getFloat("elevation_deg", 0f), -60f, 90f));
        int distCm = Math.round(clamp(p.getFloat("distance_m", 1.5f), 0.8f, 5.0f) * 100f);

        s.range("Độ rộng", width, 0, 150, 5, "%",
                v -> p.edit().putFloat("width_percent", (float) v).apply());
        s.range("Góc ngang", azimuth, -180, 180, 10, "°",
                v -> p.edit().putFloat("azimuth_deg", (float) v).apply());
        s.range("Góc cao", elevation, -60, 90, 5, "°",
                v -> p.edit().putFloat("elevation_deg", (float) v).apply());
        s.range("Khoảng cách", distCm, 80, 500, 20, " cm",
                v -> p.edit().putFloat("distance_m", v / 100f).apply());

        if (!"OFF".equals(roomKey)) {
            int wet = Math.round(clamp(p.getFloat("room_wet", 0.25f), 0f, 1f) * 100f);
            s.range("Độ vang", wet, 0, 100, 5, "%",
                    v -> p.edit().putFloat("room_wet", v / 100f).apply());
        }

        s.child("Tùy chỉnh nâng cao", "", sub -> buildFullMixAdvanced(a, sub, p));
    }

    private static void buildFullMixAdvanced(MusicActivity a, MmOptionSheet s, SharedPreferences p) {
        String motionKey = p.getString("motion_mode", "STATIC");
        if ("ORBIT_360".equals(motionKey) || "SWAY_FRONT".equals(motionKey)) {
            float hz = clamp(p.getFloat("motion_speed_hz", 0.08f), 0.02f, 0.35f);
            int sec = Math.max(3, Math.min(50, Math.round(1f / hz)));
            s.range("Chu kỳ chuyển động", sec, 3, 50, 1, " giây/vòng",
                    v -> p.edit().putFloat("motion_speed_hz", clamp(1f / v, 0.02f, 0.35f)).apply());
        }

        boolean preserveBass = p.getBoolean("preserve_bass", true);
        s.toggle("Giữ âm trầm", preserveBass,
                () -> p.edit().putBoolean("preserve_bass", !preserveBass).apply());

        int ext = Math.round(clamp(p.getFloat("externalization", 0.50f), 0f, 1f) * 100f);
        s.range("Độ tách khỏi đầu", ext, 0, 100, 5, "%",
                v -> p.edit().putFloat("externalization", v / 100f).apply());

        String roomKey = p.getString("room_preset", "STUDIO");
        if (!"OFF".equals(roomKey)) {
            int decay = Math.round(clamp(p.getFloat("reverb_decay_scale", 1.0f), 0.4f, 2.0f) * 100f);
            int bright = Math.round(clamp(p.getFloat("reverb_brightness", 1.0f), 0.2f, 1.5f) * 100f);
            s.range("Độ dài vang", decay, 40, 200, 10, "%",
                    v -> p.edit().putFloat("reverb_decay_scale", v / 100f).apply());
            s.range("Độ sáng vang", bright, 20, 150, 10, "%",
                    v -> p.edit().putFloat("reverb_brightness", v / 100f).apply());
        }

        String sofaPath = p.getString("custom_sofa_path", null);
        String sofaLabel = (sofaPath != null && new File(sofaPath).isFile())
                ? (sofaPath.equals(p.getString("music_sofa_path", null))
                    ? p.getString("music_sofa_label", new File(sofaPath).getName()) : new File(sofaPath).getName())
                : "Mặc định";
        s.child("Tệp HRTF (.sofa)", sofaLabel, sub -> {
            sub.action("pick_sofa", "Chọn tệp HRTF (.sofa)", () -> {
                sub.close();
                MmSpatialMenus.pickViaFileManager(a, PICK_HOST_SOFA, ".sofa", "Chọn tệp HRTF (.sofa)");
            });
            if (sofaPath != null && !sofaPath.isEmpty()) {
                sub.action("reset_sofa", "Dùng HRTF mặc định", () -> {
                    p.edit().remove("custom_sofa_path").apply();
                    sub.close();
                });
            }
        });
    }

    private static void applyQuickPreset(SharedPreferences p, int idx) {
        SharedPreferences.Editor ed = p.edit()
                .putBoolean("enabled", true)
                .putString("mode", "FULL_MIX")
                .putString("brir_preset", "NONE")
                .putFloat("bass_boost_db", 0f)
                .putFloat("treble_boost_db", 0f)
                .putFloat("azimuth_deg", 0f);
        ed.putBoolean("preserve_bass", true);
        switch (idx) {
            case 0: // Phòng thu gần
                ed.putFloat("width_percent", 100f).putFloat("elevation_deg", 0f).putFloat("distance_m", 1.35f)
                        .putString("room_preset", "STUDIO").putFloat("room_wet", 0.16f)
                        .putFloat("reverb_decay_scale", 0.80f).putFloat("reverb_brightness", 1.0f)
                        .putFloat("externalization", 0.65f).putFloat("source_radius_m", 0.20f)
                        .putString("motion_mode", "STATIC").putString("aux_effect", "OFF");
                break;
            case 1: // Vocal nổi bật
                ed.putFloat("width_percent", 95f).putFloat("elevation_deg", 4f).putFloat("distance_m", 1.2f)
                        .putString("room_preset", "STUDIO").putFloat("room_wet", 0.16f)
                        .putFloat("reverb_decay_scale", 0.85f).putFloat("reverb_brightness", 1.05f)
                        .putFloat("externalization", 0.65f).putFloat("source_radius_m", 0.20f)
                        .putString("motion_mode", "STATIC").putString("aux_effect", "OFF");
                break;
            case 2: // Sân khấu Live
                ed.putFloat("width_percent", 120f).putFloat("elevation_deg", 5f).putFloat("distance_m", 1.85f)
                        .putString("room_preset", "CLUB_STAGE").putFloat("room_wet", 0.30f)
                        .putFloat("reverb_decay_scale", 1.10f).putFloat("reverb_brightness", 1.02f)
                        .putFloat("externalization", 0.78f).putFloat("source_radius_m", 0.40f)
                        .putString("motion_mode", "STATIC").putString("aux_effect", "OFF")
                        .putFloat("aux_effect_mix", 0.0f);
                break;
            case 3: // 8D Quay vòng
                ed.putFloat("width_percent", 100f).putFloat("elevation_deg", 4f).putFloat("distance_m", 1.6f)
                        .putString("room_preset", "CONCERT_HALL").putFloat("room_wet", 0.26f)
                        .putFloat("reverb_decay_scale", 0.95f).putFloat("reverb_brightness", 1.0f)
                        .putFloat("externalization", 0.78f).putFloat("source_radius_m", 0.25f)
                        .putString("motion_mode", "ORBIT_360").putFloat("motion_speed_hz", 0.08f)
                        .putString("aux_effect", "OFF");
                break;
            case 4: // Rạp hòa nhạc
                ed.putFloat("width_percent", 125f).putFloat("elevation_deg", 8f).putFloat("distance_m", 2.3f)
                        .putString("room_preset", "CONCERT_HALL").putFloat("room_wet", 0.36f)
                        .putFloat("reverb_decay_scale", 1.25f).putFloat("reverb_brightness", 0.90f)
                        .putFloat("externalization", 0.85f).putFloat("source_radius_m", 0.45f)
                        .putString("motion_mode", "STATIC").putString("aux_effect", "OFF");
                break;
            default:
                return;
        }
        ed.apply();
    }

    private static final class BrirEntry {
        final String id;
        final String name;
        BrirEntry(String id, String name) { this.id = id; this.name = name; }
    }

    private static List<BrirEntry> loadBrirRooms(Context c) {
        List<BrirEntry> out = new ArrayList<>();
        File jsonFile = new File(c.getApplicationContext().getFilesDir(), "brir_rooms_library.json");
        if (jsonFile.isFile()) {
            try (FileInputStream in = new FileInputStream(jsonFile)) {
                byte[] data = new byte[(int) Math.min(jsonFile.length(), 512 * 1024)];
                int read = in.read(data);
                if (read > 0) {
                    JSONObject root = new JSONObject(new String(data, 0, read, "UTF-8"));
                    JSONArray arr = root.optJSONArray("rooms");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            String id = o.optString("id", "").trim();
                            String name = o.optString("name", "").trim();
                            if (!id.isEmpty() && !name.isEmpty()) out.add(new BrirEntry(id, name));
                        }
                    }
                }
            } catch (Exception ignored) {
                out.clear();
            }
        }
        if (out.isEmpty()) {
            for (String[] row : DEFAULT_BRIR_ROOMS) {
                out.add(new BrirEntry(row[0], row[1]));
            }
        }
        return out;
    }

    private static void buildBrirSection(MusicActivity a, MmOptionSheet s, SharedPreferences p) {
        List<BrirEntry> rooms = loadBrirRooms(a);
        String selectedId = p.getString("selected_brir_room_id", null);
        String brirPreset = p.getString("brir_preset", "NONE");
        if ("NONE".equals(brirPreset) && MmSpatialBridge.restoreCustomRoom("BRIR_ROOM", selectedId,
                p.getString("custom_brir_path", null))) brirPreset = "CUSTOM";
        int activeIdx = -1;
        for (int i = 0; i < rooms.size(); i++) {
            if (rooms.get(i).id.equals(selectedId)) {
                activeIdx = i;
                break;
            }
        }
        if (activeIdx < 0 && !"CUSTOM".equals(brirPreset)) {
            if (brirPreset != null && !"NONE".equals(brirPreset)) {
                String fallbackId = "builtin_" + brirPreset.toLowerCase(Locale.US);
                for (int i = 0; i < rooms.size(); i++) {
                    if (rooms.get(i).id.equals(fallbackId)) {
                        activeIdx = i;
                        break;
                    }
                }
            }
            if (activeIdx < 0 && !rooms.isEmpty()) activeIdx = 0;
        }

        String customPath = p.getString("custom_brir_path", null);
        String activeLabel;
        if (activeIdx >= 0 && activeIdx < rooms.size()) {
            activeLabel = rooms.get(activeIdx).name;
        } else if ("CUSTOM".equals(brirPreset) && customPath != null && new File(customPath).isFile()) {
            activeLabel = new File(customPath).getName();
        } else {
            activeLabel = "Chọn phòng";
        }
        final int currentActiveIdx = activeIdx;
        s.child("Phòng đo thật", activeLabel, sub -> {
            for (int i = 0; i < rooms.size(); i++) {
                final int k = i;
                sub.radio(rooms.get(k).name, k == currentActiveIdx, () -> {
                    p.edit().putString("mode", "BRIR_ROOM")
                            .putString("selected_brir_room_id", rooms.get(k).id)
                            .putString("brir_preset", "NONE").apply();
                    sub.close();
                });
            }
        });

        s.action("import_brir", "Nhập tệp BRIR (.wav)", () -> {
            MmSpatialMenus.pickViaFileManager(a, PICK_HOST_BRIR, ".wav,.irs", "Chọn tệp phòng BRIR (.wav)");
        });

        boolean preserveBass = p.getBoolean("brir_preserve_bass", p.getBoolean("preserve_bass", true));
        s.toggle("Giữ âm trầm", preserveBass,
                () -> p.edit().putBoolean("brir_preserve_bass", !preserveBass).apply());

        int wet = Math.round(clamp(p.getFloat("brir_wet", 1.0f), 0f, 1f) * 100f);
        s.range("Mức hiệu ứng", wet, 0, 100, 5, "%",
                v -> p.edit().putFloat("brir_wet", v / 100f).apply());
    }

    // =========================================================================
    //  4. XỬ LÝ TỆP ĐÃ CHỌN (AUTOEQ / BRIR / SOFA)
    // =========================================================================

    static boolean handlePickedAsset(MusicActivity a, String key, File f) {
        if (!PICK_HOST_AUTOEQ.equals(key) && !PICK_HOST_BRIR.equals(key) && !PICK_HOST_SOFA.equals(key)) {
            return false;
        }
        SharedPreferences p = prefs(a);
        if (PICK_HOST_AUTOEQ.equals(key)) {
            MmHeadphoneEq.Profile prof = MmHeadphoneEq.resolve(MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ, f.getAbsolutePath());
            if (!prof.isActive()) {
                a.say("Tệp " + f.getName() + " không chứa bộ lọc AutoEQ hợp lệ");
                return true;
            }
            File copied = copyToPrivateDir(a, f, "autoeq", "profile_", ".txt", 262144L);
            if (copied == null) {
                a.say("Không lưu được tệp AutoEQ");
                return true;
            }
            p.edit().putString("custom_eq_path", copied.getAbsolutePath())
                    .putBoolean("graphic_eq_enabled", false)
                    .putString("headphone_eq_preset", "CUSTOM_AUTOEQ").apply();
            a.say("Đã nạp AutoEQ " + f.getName() + " với " + prof.bands.size() + " băng tần");
            return true;
        }
        boolean brir = PICK_HOST_BRIR.equals(key);
        Context app = a.getApplicationContext();
        if (!IMPORTING.compareAndSet(false, true)) {
            a.say("Đang nhập tệp âm thanh. Vui lòng chờ.");
            return true;
        }
        new Thread(() -> {
            String result;
            try {
                String value = MmSpatialBridge.importAsset(app, f, brir);
                if (value == null || value.isEmpty()) throw new IllegalArgumentException();
                if (brir) {
                    p.edit().putBoolean("enabled", true).putString("mode", "BRIR_ROOM")
                            .putString("selected_brir_room_id", value).putString("brir_preset", "NONE")
                            .remove("custom_brir_path").apply();
                } else {
                    p.edit().putString("custom_sofa_path", value)
                            .putString("music_sofa_label", f.getName()).putString("music_sofa_path", value).apply();
                }
                result = (brir ? "Đã nhập phòng BRIR " : "Đã nhập HRTF ") + f.getName();
            } catch (NoSuchMethodException | ClassNotFoundException oldHost) {
                result = "Hãy cập nhật Meridian để nhập tệp âm thanh 3D.";
            } catch (Exception | LinkageError failure) {
                result = brir ? "Không nhập được BRIR. Cần WAV 2, 4, 14 hoặc 16 kênh, tối đa 16 MB."
                        : "Không nhập được HRTF. Hãy kiểm tra tệp SOFA và dung lượng trống.";
            } finally {
                IMPORTING.set(false);
            }
            String message = result;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (a.optionSheet != null) a.optionSheet.refresh(true);
                a.say(message);
            });
        }, "MusicAssetImport").start();
        return true;
    }

    private static final java.util.concurrent.atomic.AtomicBoolean IMPORTING =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static File copyToPrivateDir(Context c, File src, String dirName, String prefix, String ext, long maxBytes) {
        if (src == null || !src.isFile() || src.length() > maxBytes) return null;
        File dir = new File(c.getApplicationContext().getFilesDir(), dirName);
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        File target = new File(dir, prefix + System.currentTimeMillis() + ext);
        try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[16384];
            long total = 0L;
            int n;
            while ((n = in.read(buf)) >= 0) {
                total += n;
                if (total > maxBytes) {
                    target.delete();
                    return null;
                }
                out.write(buf, 0, n);
            }
            return target;
        } catch (Exception e) {
            target.delete();
            return null;
        }
    }

    private static boolean hasRotationSensor(Context c) {
        try {
            SensorManager sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
            return sm != null && (sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null
                    || sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null);
        } catch (Exception e) {
            return false;
        }
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return min;
        return Math.max(min, Math.min(max, value));
    }
}
