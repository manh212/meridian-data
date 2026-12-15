package com.ngocnhi.meridianmusic;

import android.os.Bundle;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hệ thống menu âm thanh phòng thu & không gian 3D thống nhất (tối ưu cho trình đọc màn hình Meridian):
 * - Phòng âm thanh 3D (Steam Audio 4.8.1 + 4 BRIR loa kiểm âm thực + .wav/.sofa tùy chỉnh)
 * - Preset tư thế nằm nhanh (Nằm nghiêng trái / phải / ngửa) chạy trực tiếp bằng Steam Audio
 * - Bảo vệ tiếng xì 3D (SpatialHissProtection: Tự động / Mạnh / Tắt)
 * - Sân khấu ảo, 3 chế độ Stereo, 10 quỹ đạo, Giữ Bass sạch LR4 120 Hz & Soft-Knee Limiter -1 dBFS
 * - Sân khấu Đa lớp 3D chạy bằng mô hình AI Demucs HT 4-stems ONNX (tải model, tách 4 stem, phát 0 ms lệch pha)
 * - Bộ chỉnh âm & Bù tai nghe tham số 10 băng tần duy nhất (AutoEQ .txt + 8 preset)
 * - Cao độ (Pitch 0.50x–2.00x) độc lập Tốc độ
 */
final class MmSpatialMenus {

    private MmSpatialMenus() {}

    static String summaryLabel(MusicService m) {
        MmSpatialConfig c = m.spatialConfig;
        if (!c.enabled) return "Tắt";
        if (c.mode == MmSpatialConfig.MODE_MULTI_LAYER) {
            boolean ready = m.current() != null && MmStemSeparator.hasStems(m, m.current());
            return ready ? "Đa lớp 3D (AI 4 stem)" : "Đa lớp 3D (chưa tách AI)";
        }
        if (c.brirPreset != MmSpatialConfig.BRIR_NONE) {
            return MmSpatialConfig.BRIR_NAMES[Math.max(0, Math.min(c.brirPreset, MmSpatialConfig.BRIR_NAMES.length - 1))];
        }
        return MmSpatialConfig.ROOM_NAMES[c.roomPreset] + ", " + MmSpatialConfig.TRAJ_NAMES[c.trajectory];
    }

    static String eqLabel(MusicService m) {
        int idx = Math.max(0, Math.min(MmHeadphoneEq.PRESET_NAMES.length - 1, m.spatialConfig.headphoneEqPreset));
        return MmHeadphoneEq.PRESET_NAMES[idx];
    }

    // ==================== CAO ĐỘ (PITCH) ĐỘC LẬP ====================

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

    static void pitchMenu(final MusicActivity a) {
        a.menu("Cao độ (Pitch Sonic) độc lập tốc độ", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final int curSemi = Math.round(MmSonicPitch.semitonesFromPitch(m.pitch));
                List<MmBase.Act> list = new ArrayList<>();
                list.add(new MmBase.Act(
                        "Tăng 1 nửa cung (+1 semitone), đang " + (curSemi > 0 ? "+" : "") + curSemi
                                + " nửa cung (" + String.format(Locale.US, "%.2fx", m.pitch) + ")",
                        new Runnable() {
                            public void run() {
                                int nxt = Math.min(12, Math.round(MmSonicPitch.semitonesFromPitch(m.pitch)) + 1);
                                m.setPitchSemitones(nxt);
                                a.say("Cao độ " + (nxt > 0 ? "+" : "") + nxt + " nửa cung");
                            }
                        }, true));
                list.add(new MmBase.Act("Giảm 1 nửa cung (-1 semitone)", new Runnable() {
                    public void run() {
                        int nxt = Math.max(-12, Math.round(MmSonicPitch.semitonesFromPitch(m.pitch)) - 1);
                        m.setPitchSemitones(nxt);
                        a.say("Cao độ " + (nxt > 0 ? "+" : "") + nxt + " nửa cung");
                    }
                }, true));
                int[] semis = {-12, -5, -2, -1, 0, 1, 2, 5, 12};
                String[] labels = {
                        "-12 nửa cung (thấp 1 quãng tám, 0.50x)",
                        "-5 nửa cung (trầm sâu, 0.75x)",
                        "-2 nửa cung (trầm nhẹ, 0.89x)",
                        "-1 nửa cung (hơi trầm, 0.94x)",
                        "0 nửa cung (cao độ gốc, 1.00x)",
                        "+1 nửa cung (hơi cao, 1.06x)",
                        "+2 nửa cung (cao nhẹ, 1.12x)",
                        "+5 nửa cung (cao rõ, 1.33x)",
                        "+12 nửa cung (cao 1 quãng tám, 2.00x)"
                };
                for (int i = 0; i < semis.length; i++) {
                    final int sv = semis[i];
                    final String lbl = labels[i];
                    boolean cur = curSemi == sv;
                    list.add(new MmBase.Act((cur ? "Đang dùng: " : "") + lbl, new Runnable() {
                        public void run() {
                            m.setPitchSemitones(sv);
                            a.say("Đã đặt cao độ " + lbl);
                        }
                    }, true));
                }
                return list;
            }
        });
    }

    // ==================== PHÒNG ÂM THANH & SÂN KHẤU 3D ====================

    static void soundstageMenu(final MusicActivity a) {
        a.menu("Phòng âm thanh & Sân khấu 3D (Steam Audio)", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();

                list.add(new MmBase.Act((c.enabled ? "Đang BẬT" : "Đang TẮT") + " — Chạm để " + (c.enabled ? "tắt" : "bật") + " âm thanh 3D", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.enabled = !next.enabled;
                        m.updateSpatialConfig(next);
                        a.say(next.enabled ? "Đã bật phòng âm thanh 3D" : "Đã tắt phòng âm thanh 3D");
                    }
                }, true));

                list.add(new MmBase.Act("Chế độ xử lý: " + MmSpatialConfig.MODE_NAMES[c.mode], new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.mode = (next.mode == MmSpatialConfig.MODE_FULL_MIX)
                                ? MmSpatialConfig.MODE_MULTI_LAYER : MmSpatialConfig.MODE_FULL_MIX;
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        if (next.mode == MmSpatialConfig.MODE_MULTI_LAYER) {
                            boolean ready = m.current() != null && MmStemSeparator.hasStems(m, m.current());
                            a.say(ready ? "Đã chuyển sang Sân khấu Đa lớp 3D bằng 4 stem AI"
                                    : "Đã chọn Sân khấu Đa lớp 3D. Hãy vào mục Sân khấu Đa lớp để tách 4 nhạc cụ bằng AI.");
                        } else {
                            a.say("Đã chuyển sang chế độ Toàn bản nhạc");
                        }
                    }
                }, true));

                list.add(new MmBase.Act("Tư thế nghe nhanh (Nằm nghiêng / Nằm ngửa)", new Runnable() {
                    public void run() { posturePresetMenu(a); }
                }));

                list.add(new MmBase.Act("Phòng âm học: " + MmSpatialConfig.ROOM_NAMES[c.roomPreset]
                        + " (Vang " + Math.round(c.roomWet * 100f) + "%)", new Runnable() {
                    public void run() { roomPresetMenu(a); }
                }));

                int brIdx = Math.max(0, Math.min(c.brirPreset, MmSpatialConfig.BRIR_NAMES.length - 1));
                list.add(new MmBase.Act("Phòng kiểm âm BRIR: " + MmSpatialConfig.BRIR_NAMES[brIdx], new Runnable() {
                    public void run() { brirMenu(a); }
                }));

                list.add(new MmBase.Act("Điều khiển Sân khấu ảo (Rộng " + Math.round(c.widthPercent)
                        + "%, Cao " + Math.round(c.elevationDeg) + "°, Góc " + Math.round(c.azimuthDeg)
                        + "°, Xa " + String.format(Locale.US, "%.1fm", c.distanceM) + ")", new Runnable() {
                    public void run() { virtualStageMenu(a); }
                }));

                list.add(new MmBase.Act("Stereo & Quỹ đạo: " + MmSpatialConfig.STEREO_NAMES[c.stereoMode]
                        + " • " + MmSpatialConfig.TRAJ_NAMES[c.trajectory], new Runnable() {
                    public void run() { stereoAndTrajectoryMenu(a); }
                }));

                boolean stemReady = m.current() != null && MmStemSeparator.hasStems(m, m.current());
                list.add(new MmBase.Act("Sân khấu Đa lớp 3D (AI Demucs 4 nhạc cụ: "
                        + (stemReady ? "đã tách" : "chưa tách") + ")", new Runnable() {
                    public void run() { multiLayerMenu(a); }
                }));

                list.add(new MmBase.Act("Giữ Bass sạch (LR4 120 Hz): " + (c.preserveBass ? "Bật" : "Tắt"), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.preserveBass = !next.preserveBass;
                        m.updateSpatialConfig(next);
                        a.say(next.preserveBass ? "Đã bật giữ Bass sạch 120 Hz" : "Đã tắt giữ Bass sạch");
                    }
                }, true));

                int hIdx = Math.max(0, Math.min(c.hissProtection, MmHissProtection.MODE_NAMES.length - 1));
                list.add(new MmBase.Act("Bảo vệ tiếng xì 3D: " + MmHissProtection.MODE_NAMES[hIdx], new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.hissProtection = (next.hissProtection + 1) % MmHissProtection.MODE_NAMES.length;
                        m.updateSpatialConfig(next);
                        a.say("Bảo vệ tiếng xì 3D: " + MmHissProtection.MODE_NAMES[next.hissProtection]);
                    }
                }, true));

                list.add(new MmBase.Act("Bậc không gian HOA: Bậc " + c.hoaOrder + (c.hoaOrder == 3 ? " (16 kênh, chi tiết cao)" : " (9 kênh, mượt)"), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.hoaOrder = (next.hoaOrder == 3) ? 2 : 3;
                        m.updateSpatialConfig(next);
                        a.say("Đã chọn HOA bậc " + next.hoaOrder);
                    }
                }, true));

                String sofaLbl = (c.customSofaPath != null && !c.customSofaPath.isEmpty())
                        ? new File(c.customSofaPath).getName() : "Mặc định Steam Audio";
                list.add(new MmBase.Act("Tệp HRTF cá nhân hóa (.sofa): " + sofaLbl, new Runnable() {
                    public void run() { sofaMenu(a); }
                }));

                list.add(new MmBase.Act("Bộ chỉnh âm & Bù tai nghe (10 băng): " + eqLabel(m), new Runnable() {
                    public void run() { headphoneEqMenu(a); }
                }));

                String engInfo = MmSpatialNative.isAvailable()
                        ? "Lõi xử lý: Steam Audio 4.8.1 Native (ARM64) + Soft-Knee Limiter -1.0 dBFS"
                        : "Lõi xử lý: Java DSP (LR4 120 Hz + Soft-Knee Limiter -1.0 dBFS)";
                list.add(new MmBase.Act(engInfo, new Runnable() {
                    public void run() { a.say(engInfo); }
                }, true));

                list.add(new MmBase.Act("Đặt lại toàn bộ Sân khấu 3D về mặc định", new Runnable() {
                    public void run() {
                        MmSpatialConfig def = new MmSpatialConfig();
                        def.headphoneEqPreset = c.headphoneEqPreset;
                        def.customEqPath = c.customEqPath;
                        m.updateSpatialConfig(def);
                        a.say("Đã đặt lại phòng âm thanh 3D về mặc định");
                    }
                }, true));
                return list;
            }
        });
    }

    private static void posturePresetMenu(final MusicActivity a) {
        a.menu("Tư thế nghe nhanh (Steam Audio 3D)", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final String[] names = {
                        "Ngồi thẳng mặc định (0°, 0°)",
                        "Nằm nghiêng trái (góc -55°)",
                        "Nằm nghiêng phải (góc +55°)",
                        "Nằm ngửa (nâng chiều cao +35°)"
                };
                List<MmBase.Act> list = new ArrayList<>();
                for (int i = 0; i < names.length; i++) {
                    final int k = i;
                    list.add(new MmBase.Act(names[i], new Runnable() {
                        public void run() {
                            MmSpatialConfig next = m.spatialConfig.copy();
                            next.applyPosturePreset(k);
                            m.updateSpatialConfig(next);
                            a.say("Đã chọn " + names[k]);
                        }
                    }, true));
                }
                return list;
            }
        });
    }

    private static void sofaMenu(final MusicActivity a) {
        a.menu("Tệp HRTF cá nhân hóa (.sofa)", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                boolean isDef = c.customSofaPath == null || c.customSofaPath.isEmpty();
                list.add(new MmBase.Act((isDef ? "Đang dùng: " : "") + "HRTF chuẩn mặc định của Steam Audio", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.customSofaPath = "";
                        m.updateSpatialConfig(next);
                        a.say("Đã dùng HRTF chuẩn mặc định");
                    }
                }, true));
                list.add(new MmBase.Act("Chọn tệp .sofa qua Quản lý tệp Meridian", new Runnable() {
                    public void run() {
                        pickViaFileManager(a, "sofa", ".sofa", "Chọn tệp HRTF (.sofa)");
                    }
                }));
                list.add(new MmBase.Act("Nhập đường dẫn tệp .sofa thủ công", new Runnable() {
                    public void run() {
                        a.askText("Nhập đường dẫn tệp HRTF (.sofa)", "/sdcard/Download/...", c.customSofaPath, false, new MmBase.Input() {
                            public void done(String text) {
                                File f = new File(text.trim());
                                if (!f.isFile()) {
                                    a.say("Không tìm thấy tệp SOFA tại đường dẫn đó");
                                    return;
                                }
                                MmSpatialConfig next = c.copy();
                                next.customSofaPath = f.getAbsolutePath();
                                next.enabled = true;
                                m.updateSpatialConfig(next);
                                a.say("Đã nạp tệp HRTF " + f.getName());
                            }
                        });
                    }
                }));
                return list;
            }
        });
    }

    private static void roomPresetMenu(final MusicActivity a) {
        a.menu("Phòng âm học 3D", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                for (int i = 0; i < MmSpatialConfig.ROOM_NAMES.length; i++) {
                    final int k = i;
                    list.add(new MmBase.Act((k == c.roomPreset ? "Đang dùng: " : "") + MmSpatialConfig.ROOM_NAMES[i], new Runnable() {
                        public void run() {
                            MmSpatialConfig next = c.copy();
                            next.roomPreset = k;
                            next.enabled = true;
                            m.updateSpatialConfig(next);
                            a.say("Đã chọn phòng " + MmSpatialConfig.ROOM_NAMES[k]);
                        }
                    }, true));
                }
                list.add(new MmBase.Act("Tăng độ vang phòng (+5%), đang " + Math.round(c.roomWet * 100f) + "%", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.roomWet = Math.min(0.65f, next.roomWet + 0.05f);
                        m.updateSpatialConfig(next);
                        a.say("Độ vang " + Math.round(next.roomWet * 100f) + "%");
                    }
                }, true));
                list.add(new MmBase.Act("Giảm độ vang phòng (-5%)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.roomWet = Math.max(0f, next.roomWet - 0.05f);
                        m.updateSpatialConfig(next);
                        a.say("Độ vang " + Math.round(next.roomWet * 100f) + "%");
                    }
                }, true));
                return list;
            }
        });
    }

    private static void brirMenu(final MusicActivity a) {
        a.menu("Phòng loa kiểm âm BRIR thực", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                for (int i = 0; i < MmSpatialConfig.BRIR_NAMES.length; i++) {
                    final int k = i;
                    String extra = (k == MmSpatialConfig.BRIR_CUSTOM && c.customBrirPath != null && !c.customBrirPath.isEmpty())
                            ? " (" + new File(c.customBrirPath).getName() + ")" : "";
                    list.add(new MmBase.Act((k == c.brirPreset ? "Đang dùng: " : "") + MmSpatialConfig.BRIR_NAMES[i] + extra, new Runnable() {
                        public void run() {
                            if (k == MmSpatialConfig.BRIR_CUSTOM) {
                                a.askText("Nhập đường dẫn tệp BRIR (.wav)", "/sdcard/...", c.customBrirPath, false, new MmBase.Input() {
                                    public void done(String text) {
                                        File f = new File(text.trim());
                                        if (!f.isFile()) {
                                            a.say("Không tìm thấy tệp BRIR tại đường dẫn đó");
                                            return;
                                        }
                                        MmSpatialConfig next = c.copy();
                                        next.brirPreset = MmSpatialConfig.BRIR_CUSTOM;
                                        next.customBrirPath = f.getAbsolutePath();
                                        next.enabled = true;
                                        m.updateSpatialConfig(next);
                                        a.say("Đã nạp BRIR " + f.getName());
                                    }
                                });
                            } else {
                                MmSpatialConfig next = c.copy();
                                next.brirPreset = k;
                                if (k != MmSpatialConfig.BRIR_NONE) next.enabled = true;
                                m.updateSpatialConfig(next);
                                a.say("Đã chọn " + MmSpatialConfig.BRIR_NAMES[k]);
                            }
                        }
                    }, k != MmSpatialConfig.BRIR_CUSTOM));
                }
                list.add(new MmBase.Act("Chọn tệp BRIR (.wav) qua Quản lý tệp Meridian", new Runnable() {
                    public void run() {
                        pickViaFileManager(a, "brir", ".wav", "Chọn tệp phòng âm học BRIR (.wav)");
                    }
                }));
                return list;
            }
        });
    }

    private static void virtualStageMenu(final MusicActivity a) {
        a.menu("Điều khiển Sân khấu ảo", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                list.add(new MmBase.Act("Tăng Độ rộng (+10%), đang " + Math.round(c.widthPercent) + "%", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.widthPercent = Math.min(150f, next.widthPercent + 10f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say("Độ rộng " + Math.round(next.widthPercent) + "%");
                    }
                }, true));
                list.add(new MmBase.Act("Giảm Độ rộng (-10%)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.widthPercent = Math.max(0f, next.widthPercent - 10f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say("Độ rộng " + Math.round(next.widthPercent) + "%");
                    }
                }, true));
                list.add(new MmBase.Act("Nâng Chiều cao (+5°), đang " + Math.round(c.elevationDeg) + "°", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.elevationDeg = Math.min(45f, next.elevationDeg + 5f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say("Chiều cao " + Math.round(next.elevationDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Hạ Chiều cao (-5°)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.elevationDeg = Math.max(-45f, next.elevationDeg - 5f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say("Chiều cao " + Math.round(next.elevationDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Xoay Góc sang phải (+10°), đang " + Math.round(c.azimuthDeg) + "°", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.azimuthDeg = Math.min(90f, next.azimuthDeg + 10f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say("Góc " + Math.round(next.azimuthDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Xoay Góc sang trái (-10°)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.azimuthDeg = Math.max(-90f, next.azimuthDeg - 10f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say("Góc " + Math.round(next.azimuthDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Đẩy Khoảng cách ra xa (+0.2m), đang " + String.format(Locale.US, "%.1fm", c.distanceM), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.distanceM = Math.min(5.0f, next.distanceM + 0.2f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say(String.format(Locale.US, "Khoảng cách %.1f mét", next.distanceM));
                    }
                }, true));
                list.add(new MmBase.Act("Kéo Khoảng cách lại gần (-0.2m)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.distanceM = Math.max(0.8f, next.distanceM - 0.2f);
                        next.enabled = true;
                        m.updateSpatialConfig(next);
                        a.say(String.format(Locale.US, "Khoảng cách %.1f mét", next.distanceM));
                    }
                }, true));
                list.add(new MmBase.Act("Tăng Cường độ 3D (+10%), đang " + Math.round(c.spatialBlend * 100f) + "%", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.spatialBlend = Math.min(1f, next.spatialBlend + 0.1f);
                        m.updateSpatialConfig(next);
                        a.say("Cường độ 3D " + Math.round(next.spatialBlend * 100f) + "%");
                    }
                }, true));
                list.add(new MmBase.Act("Giảm Cường độ 3D (-10%)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.spatialBlend = Math.max(0f, next.spatialBlend - 0.1f);
                        m.updateSpatialConfig(next);
                        a.say("Cường độ 3D " + Math.round(next.spatialBlend * 100f) + "%");
                    }
                }, true));
                return list;
            }
        });
    }

    private static void stereoAndTrajectoryMenu(final MusicActivity a) {
        a.menu("Chế độ Stereo & 10 Quỹ đạo chuyển động", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                for (int i = 0; i < MmSpatialConfig.STEREO_NAMES.length; i++) {
                    final int k = i;
                    list.add(new MmBase.Act((k == c.stereoMode ? "Đang dùng Stereo: " : "Stereo: ") + MmSpatialConfig.STEREO_NAMES[i], new Runnable() {
                        public void run() {
                            MmSpatialConfig next = c.copy();
                            next.stereoMode = k;
                            next.enabled = true;
                            m.updateSpatialConfig(next);
                            a.say("Đã chọn " + MmSpatialConfig.STEREO_NAMES[k]);
                        }
                    }, true));
                }
                list.add(new MmBase.Act("Chọn Quỹ đạo (10 kiểu): đang " + MmSpatialConfig.TRAJ_NAMES[c.trajectory], new Runnable() {
                    public void run() { trajectoryListMenu(a); }
                }));
                list.add(new MmBase.Act("Chậm quỹ đạo (+2 giây), chu kỳ " + Math.round(c.cycleSeconds) + "s", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.cycleSeconds = Math.min(30f, next.cycleSeconds + 2f);
                        m.updateSpatialConfig(next);
                        a.say("Chu kỳ " + Math.round(next.cycleSeconds) + " giây");
                    }
                }, true));
                list.add(new MmBase.Act("Nhanh quỹ đạo (-2 giây)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.cycleSeconds = Math.max(3f, next.cycleSeconds - 2f);
                        m.updateSpatialConfig(next);
                        a.say("Chu kỳ " + Math.round(next.cycleSeconds) + " giây");
                    }
                }, true));
                return list;
            }
        });
    }

    private static void trajectoryListMenu(final MusicActivity a) {
        a.menu("10 Quỹ đạo chuyển động 3D", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                for (int i = 0; i < MmSpatialConfig.TRAJ_NAMES.length; i++) {
                    final int k = i;
                    list.add(new MmBase.Act((k == c.trajectory ? "Đang dùng: " : "") + MmSpatialConfig.TRAJ_NAMES[i], new Runnable() {
                        public void run() {
                            MmSpatialConfig next = c.copy();
                            next.trajectory = k;
                            next.enabled = true;
                            m.updateSpatialConfig(next);
                            a.say("Quỹ đạo " + MmSpatialConfig.TRAJ_NAMES[k]);
                        }
                    }, true));
                }
                return list;
            }
        });
    }

    // ==================== SÂN KHẤU ĐA LỚP 3D (AI DEMUCS 4-STEMS) ====================

    private static void multiLayerMenu(final MusicActivity a) {
        a.menu("Sân khấu Đa lớp 3D (AI Demucs 4 nhạc cụ)", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                final String cur = m.current();
                boolean on = c.enabled && c.mode == MmSpatialConfig.MODE_MULTI_LAYER;
                boolean modelReady = MmStemSeparator.resolveModelFile(a, c.customStemModelPath) != null;
                boolean stemsReady = cur != null && MmStemSeparator.hasStems(a, cur);

                List<MmBase.Act> list = new ArrayList<>();
                list.add(new MmBase.Act((on ? "Đang BẬT" : "Đang TẮT") + " chế độ Sân khấu Đa lớp 3D", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        if (on) {
                            next.mode = MmSpatialConfig.MODE_FULL_MIX;
                        } else {
                            next.enabled = true;
                            next.mode = MmSpatialConfig.MODE_MULTI_LAYER;
                        }
                        m.updateSpatialConfig(next);
                        if (next.mode == MmSpatialConfig.MODE_MULTI_LAYER) {
                            a.say(stemsReady ? "Đã bật Sân khấu Đa lớp 3D với 4 stem AI đồng bộ"
                                    : "Đã chọn Sân khấu Đa lớp 3D. Hãy bấm Tách 4 nhạc cụ bài đang phát bằng AI.");
                        } else {
                            a.say("Đã chuyển về Toàn bản nhạc");
                        }
                    }
                }, true));

                if (MmStemSeparator.isBusy()) {
                    list.add(new MmBase.Act("Đang chạy tác vụ AI — Chạm để HỦY", new Runnable() {
                        public void run() {
                            MmStemSeparator.cancel();
                            a.say("Đã gửi lệnh hủy tác vụ AI");
                        }
                    }, true));
                } else {
                    String sepLabel = cur == null ? "Tách 4 nhạc cụ bằng AI (chưa có bài đang phát)"
                            : (stemsReady ? "Bài hiện tại ĐÃ tách sẵn 4 nhạc cụ AI"
                            : "Tách 4 nhạc cụ bài đang phát bằng AI (Demucs)");
                    list.add(new MmBase.Act(sepLabel, new Runnable() {
                        public void run() {
                            if (cur == null) {
                                a.say("Hãy phát một bài hát trước khi tách nhạc cụ");
                                return;
                            }
                            if (stemsReady) {
                                MmSpatialConfig next = c.copy();
                                next.enabled = true;
                                next.mode = MmSpatialConfig.MODE_MULTI_LAYER;
                                m.updateSpatialConfig(next);
                                m.reloadSpatialEngine();
                                a.say("Đang phát 4 nhạc cụ AI đồng bộ 3D");
                                return;
                            }
                            a.say("Bắt đầu tách 4 nhạc cụ bằng mô hình AI Demucs. Quá trình này sẽ chạy nền và báo tiến trình.");
                            MmStemSeparator.separateTrack(a, cur, c.customStemModelPath, new MmStemSeparator.ProgressListener() {
                                int lastSpoken = -25;
                                public void onProgress(final int percent, final String status) {
                                    if (percent - lastSpoken >= 20 || percent == 2) {
                                        lastSpoken = percent;
                                        a.runOnUiThread(new Runnable() {
                                            public void run() { a.say(status); }
                                        });
                                    }
                                }
                                public void onDone(final boolean ok, final String message) {
                                    a.runOnUiThread(new Runnable() {
                                        public void run() {
                                            if (ok) {
                                                MmSpatialConfig next = m.spatialConfig.copy();
                                                next.enabled = true;
                                                next.mode = MmSpatialConfig.MODE_MULTI_LAYER;
                                                m.updateSpatialConfig(next);
                                                m.reloadSpatialEngine();
                                            }
                                            a.say(message);
                                        }
                                    });
                                }
                            });
                        }
                    }, true));

                    list.add(new MmBase.Act(modelReady
                            ? "Mô hình AI Demucs 4-stems: Đã sẵn sàng"
                            : "Tải mô hình AI Demucs 4-stems (304 MB)", new Runnable() {
                        public void run() {
                            if (modelReady) {
                                a.say("Mô hình AI Demucs 4-stems đã sẵn sàng trên máy");
                                return;
                            }
                            a.say("Bắt đầu tải mô hình AI Demucs 4-stems 304 MB...");
                            MmStemSeparator.downloadModel(a, new MmStemSeparator.ProgressListener() {
                                int lastSpoken = -25;
                                public void onProgress(final int percent, final String status) {
                                    if (percent - lastSpoken >= 25) {
                                        lastSpoken = percent;
                                        a.runOnUiThread(new Runnable() {
                                            public void run() { a.say(status); }
                                        });
                                    }
                                }
                                public void onDone(final boolean ok, final String message) {
                                    a.runOnUiThread(new Runnable() {
                                        public void run() { a.say(message); }
                                    });
                                }
                            });
                        }
                    }, true));

                    list.add(new MmBase.Act("Chọn mô hình AI Demucs (.onnx) qua Quản lý tệp Meridian", new Runnable() {
                        public void run() {
                            pickViaFileManager(a, "onnx", ".onnx", "Chọn mô hình AI Demucs (.onnx)");
                        }
                    }));
                    list.add(new MmBase.Act("Nhập đường dẫn tệp mô hình Demucs (.onnx) thủ công", new Runnable() {
                        public void run() {
                            a.askText("Nhập đường dẫn tệp mô hình Demucs 4-stems (.onnx)", "/sdcard/Download/...", c.customStemModelPath, false, new MmBase.Input() {
                                public void done(String text) {
                                    File f = new File(text.trim());
                                    if (!f.isFile()) {
                                        a.say("Không tìm thấy tệp mô hình ONNX tại đường dẫn đó");
                                        return;
                                    }
                                    MmSpatialConfig next = c.copy();
                                    next.customStemModelPath = f.getAbsolutePath();
                                    m.updateSpatialConfig(next);
                                    a.say("Đã chọn mô hình " + f.getName());
                                }
                            });
                        }
                    }));
                }

                for (int i = 0; i < MmSpatialConfig.LAYER_COUNT; i++) {
                    final int idx = i;
                    MmSpatialConfig.LayerPose lp = c.layers[i];
                    String st = lp.solo ? " [SOLO]" : (lp.muted ? " [TẮT]" : "");
                    String lbl = MmSpatialConfig.LAYER_NAMES[i] + st
                            + " — Góc " + Math.round(lp.azimuthDeg) + "°, Cao " + Math.round(lp.elevationDeg)
                            + "°, Xa " + String.format(Locale.US, "%.1fm", lp.distanceM)
                            + ", " + String.format(Locale.US, "%+.0f dB", lp.gainDb);
                    list.add(new MmBase.Act(lbl, new Runnable() {
                        public void run() { singleLayerMenu(a, idx); }
                    }));
                }

                list.add(new MmBase.Act("Đặt lại vị trí 4 lớp nhạc cụ về mặc định", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.resetLayers();
                        m.updateSpatialConfig(next);
                        a.say("Đã đặt lại vị trí 4 lớp nhạc cụ");
                    }
                }, true));

                list.add(new MmBase.Act("Xóa bộ nhớ đệm các bài đã tách AI", new Runnable() {
                    public void run() {
                        long freed = MmStemSeparator.clearStemCache(a);
                        a.say(String.format(Locale.US, "Đã giải phóng %.1f MB bộ nhớ đệm stem", freed / 1048576.0));
                    }
                }, true));
                return list;
            }
        });
    }

    private static void singleLayerMenu(final MusicActivity a, final int layerIdx) {
        final String name = MmSpatialConfig.LAYER_NAMES[layerIdx];
        a.menu("Lớp nhạc cụ: " + name, new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                final MmSpatialConfig.LayerPose lp = c.layers[layerIdx];
                List<MmBase.Act> list = new ArrayList<>();
                list.add(new MmBase.Act("Tắt tiếng (Mute): " + (lp.muted ? "Đang tắt" : "Đang mở"), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].muted = !next.layers[layerIdx].muted;
                        m.updateSpatialConfig(next);
                        a.say(next.layers[layerIdx].muted ? "Đã tắt tiếng " + name : "Đã mở tiếng " + name);
                    }
                }, true));
                list.add(new MmBase.Act("Nghe riêng (Solo): " + (lp.solo ? "Đang bật" : "Đang tắt"), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].solo = !next.layers[layerIdx].solo;
                        m.updateSpatialConfig(next);
                        a.say(next.layers[layerIdx].solo ? "Đang nghe riêng " + name : "Đã tắt nghe riêng " + name);
                    }
                }, true));
                list.add(new MmBase.Act("Tăng âm lượng (+1 dB), đang " + String.format(Locale.US, "%+.0f dB", lp.gainDb), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].gainDb = Math.min(6f, next.layers[layerIdx].gainDb + 1f);
                        m.updateSpatialConfig(next);
                        a.say(String.format(Locale.US, "%s %+.0f dB", name, next.layers[layerIdx].gainDb));
                    }
                }, true));
                list.add(new MmBase.Act("Giảm âm lượng (-1 dB)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].gainDb = Math.max(-12f, next.layers[layerIdx].gainDb - 1f);
                        m.updateSpatialConfig(next);
                        a.say(String.format(Locale.US, "%s %+.0f dB", name, next.layers[layerIdx].gainDb));
                    }
                }, true));
                list.add(new MmBase.Act("Dịch Góc sang phải (+10°), đang " + Math.round(lp.azimuthDeg) + "°", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].azimuthDeg = Math.min(90f, next.layers[layerIdx].azimuthDeg + 10f);
                        m.updateSpatialConfig(next);
                        a.say("Góc " + Math.round(next.layers[layerIdx].azimuthDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Dịch Góc sang trái (-10°)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].azimuthDeg = Math.max(-90f, next.layers[layerIdx].azimuthDeg - 10f);
                        m.updateSpatialConfig(next);
                        a.say("Góc " + Math.round(next.layers[layerIdx].azimuthDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Nâng Chiều cao (+5°), đang " + Math.round(lp.elevationDeg) + "°", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].elevationDeg = Math.min(45f, next.layers[layerIdx].elevationDeg + 5f);
                        m.updateSpatialConfig(next);
                        a.say("Chiều cao " + Math.round(next.layers[layerIdx].elevationDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Hạ Chiều cao (-5°)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].elevationDeg = Math.max(-45f, next.layers[layerIdx].elevationDeg - 5f);
                        m.updateSpatialConfig(next);
                        a.say("Chiều cao " + Math.round(next.layers[layerIdx].elevationDeg) + " độ");
                    }
                }, true));
                list.add(new MmBase.Act("Đẩy ra xa (+0.2m), đang " + String.format(Locale.US, "%.1fm", lp.distanceM), new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].distanceM = Math.min(5.0f, next.layers[layerIdx].distanceM + 0.2f);
                        m.updateSpatialConfig(next);
                        a.say(String.format(Locale.US, "Khoảng cách %.1f mét", next.layers[layerIdx].distanceM));
                    }
                }, true));
                list.add(new MmBase.Act("Kéo lại gần (-0.2m)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].distanceM = Math.max(0.8f, next.layers[layerIdx].distanceM - 0.2f);
                        m.updateSpatialConfig(next);
                        a.say(String.format(Locale.US, "Khoảng cách %.1f mét", next.layers[layerIdx].distanceM));
                    }
                }, true));
                list.add(new MmBase.Act("Tăng Độ rộng (+15%), đang " + Math.round(lp.widthPercent) + "%", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].widthPercent = Math.min(150f, next.layers[layerIdx].widthPercent + 15f);
                        m.updateSpatialConfig(next);
                        a.say("Độ rộng " + Math.round(next.layers[layerIdx].widthPercent) + "%");
                    }
                }, true));
                list.add(new MmBase.Act("Giảm Độ rộng (-15%)", new Runnable() {
                    public void run() {
                        MmSpatialConfig next = c.copy();
                        next.layers[layerIdx].widthPercent = Math.max(0f, next.layers[layerIdx].widthPercent - 15f);
                        m.updateSpatialConfig(next);
                        a.say("Độ rộng " + Math.round(next.layers[layerIdx].widthPercent) + "%");
                    }
                }, true));
                return list;
            }
        });
    }

    // ==================== BỘ CHỈNH ÂM & BÙ TAI NGHE (10 BĂNG TẦN AUTOEQ) ====================

    static void headphoneEqMenu(final MusicActivity a) {
        a.menu("Bộ chỉnh âm & Bù tai nghe (10 băng tần AutoEQ)", new MmBase.Menu() {
            public List<MmBase.Act> build() {
                final MusicService m = a.svc();
                final MmSpatialConfig c = m.spatialConfig;
                List<MmBase.Act> list = new ArrayList<>();
                for (int i = 0; i < MmHeadphoneEq.PRESET_NAMES.length; i++) {
                    final int k = i;
                    String extra = (k == MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ && c.customEqPath != null && !c.customEqPath.isEmpty())
                            ? " (" + new File(c.customEqPath).getName() + ")" : "";
                    list.add(new MmBase.Act((k == c.headphoneEqPreset ? "Đang dùng: " : "") + MmHeadphoneEq.PRESET_NAMES[i] + extra, new Runnable() {
                        public void run() {
                            if (k == MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ) {
                                a.askText("Nhập đường dẫn tệp AutoEQ (.txt)", "/sdcard/Download/...", c.customEqPath, false, new MmBase.Input() {
                                    public void done(String text) {
                                        File f = new File(text.trim());
                                        if (!f.isFile()) {
                                            a.say("Không tìm thấy tệp AutoEQ tại đường dẫn đó");
                                            return;
                                        }
                                        MmHeadphoneEq.Profile prof = MmHeadphoneEq.resolve(MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ, f.getAbsolutePath());
                                        if (!prof.isActive()) {
                                            a.say("Tệp không có bộ lọc AutoEQ hợp lệ");
                                            return;
                                        }
                                        MmSpatialConfig next = c.copy();
                                        next.headphoneEqPreset = MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ;
                                        next.customEqPath = f.getAbsolutePath();
                                        m.updateSpatialConfig(next);
                                        a.say("Đã nạp AutoEQ " + f.getName() + " với " + prof.bands.size() + " băng tần");
                                    }
                                });
                            } else {
                                MmSpatialConfig next = c.copy();
                                next.headphoneEqPreset = k;
                                m.updateSpatialConfig(next);
                                a.say("Đã chọn " + MmHeadphoneEq.PRESET_NAMES[k]);
                            }
                        }
                    }, k != MmHeadphoneEq.PRESET_CUSTOM_AUTOEQ));
                }
                list.add(new MmBase.Act("Chọn tệp AutoEQ (.txt) qua Quản lý tệp Meridian", new Runnable() {
                    public void run() {
                        pickViaFileManager(a, "autoeq", ".txt", "Chọn tệp AutoEQ tai nghe (.txt)");
                    }
                }));
                return list;
            }
        });
    }
}
