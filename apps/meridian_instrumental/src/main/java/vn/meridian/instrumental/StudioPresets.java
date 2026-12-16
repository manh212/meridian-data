package vn.meridian.instrumental;

/**
 * Curated 1-tap 11-band FX presets (EQ, Compression, Modulation, Reverb, Delay, Sidechain)
 * and chord progression preview builder for Meridian Studio.
 */
final class StudioPresets {
    static final String[] FX_NAMES = {
            "Piano / Acoustic Ấm",
            "Đàn Tranh / Dân Tộc Vang Nhẹ",
            "Guitar Rộng & Sáng",
            "Bass 808 / Synth Bass Nặng & Né Trống",
            "Strings / Pad Mượt & Né Trống",
            "Lo-Fi Cổ Điển"
    };

    static final int[][] FX_VALUES = {
            { 2,  1,  2, 25,  0, 0, 0,  0, 28,  0,  0},
            { 0,  2,  3, 20,  0, 0, 0,  0, 35, 15,  0},
            {-2,  0,  3, 30, 25, 0, 0,  0, 22,  0,  0},
            { 5, -2,  0, 45,  0, 0, 0, 18,  0,  0, 65},
            {-1,  0,  2, 15, 30, 0, 0,  0, 45,  0, 55},
            { 3,  0, -5, 35,  0, 0, 0, 22, 25, 20,  0}
    };

    private StudioPresets() {}

    static void applyFxPreset(ArrangementProject.Layer layer, int presetIndex) {
        if (layer == null || presetIndex < 0 || presetIndex >= FX_VALUES.length) return;
        int[] vals = FX_VALUES[presetIndex];
        for (int i = 0; i < layer.fx.length && i < vals.length; i++) {
            layer.fx[i] = vals[i];
        }
    }

    static ArrangementProject buildChordPreviewProject(ArrangementProject source,
                                                       ArrangementProject.Layer templateLayer,
                                                       String progression,
                                                       int styleIdx) {
        ArrangementProject preview = new ArrangementProject();
        preview.bpm = source != null ? source.bpm : 100;
        preview.beatsPerBar = source != null ? source.beatsPerBar : 4;
        preview.denominator = source != null ? source.denominator : 4;
        preview.reverb = 0.14f;

        ArrangementProject.Layer chords = new ArrangementProject.Layer(
                "Hợp âm nghe thử",
                templateLayer != null && !templateLayer.drum()
                        ? templateLayer.builtInInstrument
                        : NativeAudioEngine.INST_ELECTRIC_PIANO);
        if (templateLayer != null && !templateLayer.drum() && templateLayer.hasSoundFont()) {
            chords.sfPath = templateLayer.sfPath;
            chords.sfBank = templateLayer.sfBank;
            chords.sfPreset = templateLayer.sfPreset;
        }
        ArrangementProject.Layer bass = new ArrangementProject.Layer(
                "Bass nghe thử", NativeAudioEngine.INST_WARM_BASS);
        bass.volume = 0.8f;

        ArrangementPatterns.generateChordAndBass(
                progression, styleIdx, 0, preview.beatsPerBar, chords, bass, true, true);
        if (!chords.notes.isEmpty()) preview.layers.add(chords);
        if (!bass.notes.isEmpty()) preview.layers.add(bass);
        return preview;
    }
}
