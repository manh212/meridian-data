package vn.meridian.instrumental;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Discovers and catalogs instrument-specific playing techniques:
 * 1) Real SoundFont (.sf2/.sf3) articulation presets inside the selected bank
 *    (e.g. VCSL Dan Tranh plain/vibrato/tremolo, VSCO Strings sustain/legato/pizz/tremolo,
 *    GM family pairs, or any bank preset matching articulation keywords).
 * 2) Dedicated C++17 DSP techniques tailored to each of the 26 built-in instruments.
 * Returns an empty list if an instrument (e.g. Rain / Transition Noise) has no techniques,
 * allowing the UI to hide the technique row automatically.
 */
final class InstrumentTechniques {

    static final class Technique {
        final String label;
        final boolean isPresetSwitch;
        final int sfBank;
        final int sfPreset;
        final String sfName;
        final int art;
        final int vibrato;
        final int tremolo;
        final int rate;
        final double bendSemis;
        final int bendShape;
        final boolean slideFromPrev;

        // SoundFont preset technique
        Technique(String label, int sfBank, int sfPreset, String sfName) {
            this.label = label;
            this.isPresetSwitch = true;
            this.sfBank = sfBank;
            this.sfPreset = sfPreset;
            this.sfName = sfName;
            this.art = 0;
            this.vibrato = 0;
            this.tremolo = 0;
            this.rate = 6;
            this.bendSemis = 0.0;
            this.bendShape = 0;
            this.slideFromPrev = false;
        }

        // Engine DSP technique
        Technique(String label, int art, int vibrato, int tremolo, int rate,
                  double bendSemis, int bendShape, boolean slideFromPrev) {
            this.label = label;
            this.isPresetSwitch = false;
            this.sfBank = -1;
            this.sfPreset = -1;
            this.sfName = "";
            this.art = art;
            this.vibrato = vibrato;
            this.tremolo = tremolo;
            this.rate = rate;
            this.bendSemis = bendSemis;
            this.bendShape = bendShape;
            this.slideFromPrev = slideFromPrev;
        }

        String shortTitle() {
            return isPresetSwitch ? ("Preset: " + label) : label;
        }
    }

    private static final String[] TECH_KEYWORDS = {
            "vibrato", "vib", "tremolo", "trem", "pizzicato", "pizz", "staccato", "stacc",
            "legato", "sustain", "spiccato", "spicc", "marcato", "marc", "martele",
            "col legno", "sul pont", "harmonic", "harm", "mute", "muted", "palm", "dead",
            "slap", "pop", "gliss", "slide", "bend", "trill", "grace", "flutter", "growl",
            "overblow", "pluck", "strum", "roll", "flam", "choke", "slow", "detache"
    };

    private InstrumentTechniques() {}

    static List<Technique> discover(ArrangementProject.Layer layer, SoundFontSynth synth) {
        List<Technique> list = new ArrayList<>();
        if (layer == null) return list;
        list.addAll(discoverPresetTechniques(layer, synth));
        list.addAll(discoverEngineTechniques(layer));
        return list;
    }

    static List<Technique> discoverPresetTechniques(ArrangementProject.Layer layer, SoundFontSynth synth) {
        List<Technique> list = new ArrayList<>();
        if (layer != null && layer.hasSoundFont() && synth != null) {
            discoverSoundFontPresets(layer, synth, list);
        }
        return list;
    }

    static List<Technique> discoverEngineTechniques(ArrangementProject.Layer layer) {
        List<Technique> list = new ArrayList<>();
        if (layer != null) {
            discoverEngineTechniques(layer, list);
        }
        return list;
    }

    private static void discoverSoundFontPresets(ArrangementProject.Layer layer,
                                                   SoundFontSynth synth,
                                                   List<Technique> out) {
        try {
            File f = new File(layer.sfPath);
            if (!f.isFile()) return;
            SoundFontBank bank = synth.getBank(f);
            List<SoundFontBank.Preset> all = bank.getPresets();
            if (all.size() <= 1) return;

            String curName = layer.sfDisplayName != null ? layer.sfDisplayName : "";
            String baseStem = extractBaseStem(curName);
            Set<String> seenKeys = new LinkedHashSet<>();
            seenKeys.add(layer.sfBank + ":" + layer.sfPreset);

            // 1. Match presets sharing the same instrument base stem (e.g. "Dan Tranh", "Violins", "Nylon Gtr")
            for (SoundFontBank.Preset p : all) {
                String key = p.bank + ":" + p.preset;
                if (seenKeys.contains(key)) continue;
                String pLow = p.name.toLowerCase(Locale.ROOT);
                boolean sameStem = (curName.startsWith("Dan Tranh ") && p.name.startsWith("Dan Tranh ")) || (baseStem.length() >= 3 && pLow.contains(baseStem));
                boolean gmPair = isGmFamilyArticulation(layer.sfBank, layer.sfPreset, p.bank, p.preset, pLow);
                if (sameStem || (gmPair && hasTechniqueKeyword(pLow))) {
                    seenKeys.add(key);
                    out.add(new Technique(p.name, p.bank, p.preset, p.name));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean isGmFamilyArticulation(int b1, int p1, int b2, int p2, String p2Low) {
        if (b1 == 128 || b2 == 128) return b1 == 128 && b2 == 128;
        if (b1 != 0 || b2 != 0) return false;
        // Same GM 8-instrument family (0-7 Piano, 24-31 Guitar, 32-39 Bass, 40-47 Strings, 48-55 Ensemble, 56-63 Brass, 64-71 Reed, 72-79 Pipe)
        return (p1 / 8) == (p2 / 8) || ((p1 >= 40 && p1 <= 55) && (p2 >= 40 && p2 <= 55));
    }

    private static boolean hasTechniqueKeyword(String low) {
        for (String kw : TECH_KEYWORDS) {
            if (low.contains(kw)) return true;
        }
        return false;
    }

    private static String extractBaseStem(String name) {
        String s = name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        for (String kw : TECH_KEYWORDS) {
            s = s.replace(" " + kw, "").replace(kw + " ", "");
        }
        String[] parts = s.trim().split("\\s+");
        if (parts.length >= 2) return parts[0] + " " + parts[1];
        return parts.length == 1 ? parts[0] : "";
    }

    private static void discoverEngineTechniques(ArrangementProject.Layer layer, List<Technique> out) {
        int inst = layer.builtInInstrument;
        boolean isDrum = layer.drum();

        // Ambient / FX built-in voices have NO playing techniques -> return empty if no SF preset techniques
        if (!layer.hasSoundFont() && (inst == 15 || inst == 16)) {
            return;
        }

        if (isDrum) {
            out.add(new Technique("Đánh chập (Flam)", 16, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Vê trống (Roll)", 10, 0, 0, 12, 0.0, 0, false));
            out.add(new Technique("Nhấn mạnh (Rimshot / Accent)", 5, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Ngắt chũm chọe (Choke)", 17, 0, 0, 6, 0.0, 0, false));
            return;
        }

        // If using SoundFont, infer family from GM preset or name
        String nameLow = (layer.hasSoundFont()?layer.sfDisplayName:NativeAudioEngine.BUILTIN_NAMES[Math.max(0,Math.min(inst,NativeAudioEngine.BUILTIN_NAMES.length-1))]).toLowerCase(Locale.ROOT);
        boolean isDanBau = (!layer.hasSoundFont() && inst == 7) || nameLow.contains("dan bau") || nameLow.contains("đàn bầu");
        boolean isDanTranh = (!layer.hasSoundFont() && (inst == 8 || inst == 10)) || nameLow.contains("dan tranh") || nameLow.contains("guzheng") || nameLow.contains("koto") || nameLow.contains("tranh") || nameLow.contains("nguyệt") || nameLow.contains("nguyet");
        boolean isDanNhi = (!layer.hasSoundFont() && inst == 9) || nameLow.contains("erhu") || nameLow.contains("dan nhi") || nameLow.contains("đàn nhị");
        boolean isFlute = (!layer.hasSoundFont() && inst == 6) || nameLow.contains("flute") || nameLow.contains("dizi") || nameLow.contains("sáo") || nameLow.contains("sao") || nameLow.contains("sax") || nameLow.contains("clarinet");
        boolean isGuitar = (!layer.hasSoundFont() && (inst == 2 || inst == 11)) || nameLow.contains("guitar") || nameLow.contains("gtr") || nameLow.contains("phím lõm") || nameLow.contains("shamisen") || nameLow.contains("sitar") || nameLow.contains("pipa");
        boolean isBass = (!layer.hasSoundFont() && (inst == 4 || inst == 13 || inst == 24)) || nameLow.contains("bass") || nameLow.contains("808");
        boolean isStrings = (!layer.hasSoundFont() && inst == 3) || nameLow.contains("string") || nameLow.contains("violin") || nameLow.contains("cello") || nameLow.contains("pad");
        boolean isPiano = (!layer.hasSoundFont() && (inst == 0 || inst == 1)) || nameLow.contains("piano") || nameLow.contains("rhodes") || nameLow.contains("harpsichord") || nameLow.contains("celesta");
        boolean isSynth = (!layer.hasSoundFont() && (inst == 14 || (inst >= 20 && inst != 23 && inst != 24))) || nameLow.contains("synth") || nameLow.contains("supersaw") || nameLow.contains("juno") || nameLow.contains("pluck") || nameLow.contains("lead") || nameLow.contains("303");

        if (isDanBau) {
            out.add(new Technique("Nhấn võng Vọng cổ (V-Bend)", 0, 25, 0, 5, -2.0, 3, false));
            out.add(new Technique("Luyến cuối lên (+1 cung)", 0, 20, 0, 5, 2.0, 1, false));
            out.add(new Technique("Luyến đầu (từ dưới lên)", 0, 0, 0, 5, -2.0, 2, false));
            out.add(new Technique("Vuốt nối nốt (Portamento)", 0, 20, 0, 5, 0.0, 0, true));
            out.add(new Technique("Âm bồi (Harmonics)", 12, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Ngân rung sâu (Vibrato)", 0, 45, 0, 5, 0.0, 0, false));
            return;
        }
        if (isDanTranh) {
            out.add(new Technique("Vê dây (Tremolo)", 0, 0, 55, 10, 0.0, 0, false));
            out.add(new Technique("Nhấn rung dây (Vibrato)", 0, 35, 0, 5, 0.0, 0, false));
            out.add(new Technique("Âm bồi (Harmonics)", 12, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Vuốt nối nốt (Glissando)", 0, 0, 0, 6, 0.0, 0, true));
            out.add(new Technique("Nốt hoa mỹ (Grace Note)", 15, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Gảy ngắt gọn (Pizzicato)", 1, 0, 0, 6, 0.0, 0, false));
            return;
        }
        if (isDanNhi || isStrings) {
            out.add(new Technique("Kéo liền tiếng (True Legato)", 4, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Vuốt nối nốt (Portamento)", 0, 18, 0, 5, 0.0, 0, true));
            out.add(new Technique("Luyến cuối (Ngân nhị)", 0, 25, 0, 5, 2.0, 1, false));
            out.add(new Technique("Vê dây (Tremolo)", 0, 0, 48, 9, 0.0, 0, false));
            out.add(new Technique("Búng dây (Pizzicato)", 1, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Âm bồi (Harmonics)", 12, 0, 0, 6, 0.0, 0, false));
            return;
        }
        if (isFlute) {
            out.add(new Technique("Thổi bùng / Rung lưỡi (Flutter / Overblow)", 14, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Nốt hoa mỹ (Grace Note)", 15, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Luyến cuối (Sáo trúc)", 0, 22, 0, 6, 2.0, 1, false));
            out.add(new Technique("Vuốt nối nốt (Portamento)", 0, 0, 0, 6, 0.0, 0, true));
            out.add(new Technique("Ngân rung (Vibrato)", 0, 35, 0, 6, 0.0, 0, false));
            out.add(new Technique("Láy rền", 10, 0, 0, 9, 0.0, 0, false));
            return;
        }
        if (isGuitar) {
            out.add(new Technique("Bịt dây (Palm Mute)", 13, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Âm bồi (Harmonics)", 12, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Vuốt nối nốt (Slide)", 0, 0, 0, 6, 0.0, 0, true));
            out.add(new Technique("Nhấn dây võng (V-Bend)", 0, 20, 0, 5, -2.0, 3, false));
            out.add(new Technique("Nốt hoa mỹ (Hammer-on / Grace)", 15, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Gảy ngắt (Pizzicato)", 1, 0, 0, 6, 0.0, 0, false));
            return;
        }
        if (isBass) {
            out.add(new Technique("Bịt dây (Palm Mute)", 13, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Vuốt nối nốt (808 Glide)", 0, 0, 0, 6, 0.0, 0, true));
            out.add(new Technique("Nhấn mạnh (Slap / Accent)", 5, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Vuốt xuống (Slide Down)", 9, 0, 0, 6, 0.0, 0, false));
            return;
        }
        if (isSynth) {
            out.add(new Technique("Lướt cao độ (Portamento / Glide)", 0, 0, 0, 6, 0.0, 0, true));
            out.add(new Technique("Liền tiếng (True Legato)", 4, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Láy điện tử (Trance Gate / Tremolo)", 0, 0, 72, 12, 0.0, 0, false));
            out.add(new Technique("Đóng lọc trầm (Palm Mute / Filter Damp)", 13, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Ngân rung Synth (Vibrato)", 0, 35, 0, 6, 0.0, 0, false));
            out.add(new Technique("Nốt hoa mỹ (Grace Note)", 15, 0, 0, 6, 0.0, 0, false));
            return;
        }
        if (isPiano) {
            out.add(new Technique("Ngân vang (Pedal Sustain)", 2, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Ngắt gọn (Staccato)", 3, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Nốt hoa mỹ (Grace Note)", 15, 0, 0, 6, 0.0, 0, false));
            out.add(new Technique("Nhấn mạnh (Accent)", 5, 0, 0, 6, 0.0, 0, false));
            return;
        }

        // General melodic SoundFont / Synth fallback techniques
        out.add(new Technique("Liền tiếng (True Legato)", 4, 0, 0, 6, 0.0, 0, false));
        out.add(new Technique("Vuốt nối nốt (Portamento)", 0, 0, 0, 6, 0.0, 0, true));
        out.add(new Technique("Ngắt gọn (Staccato)", 3, 0, 0, 6, 0.0, 0, false));
        out.add(new Technique("Ngân rung (Vibrato)", 0, 30, 0, 6, 0.0, 0, false));
    }
}
