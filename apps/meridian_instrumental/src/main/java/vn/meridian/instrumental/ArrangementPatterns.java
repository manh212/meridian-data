package vn.meridian.instrumental;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rich multi-genre accompaniment, drum fill, chord voicing, and progression helper:
 * - 10 Drum grooves with automatic transition fills every 4 bars + humanization
 * - 24 Accompaniment & Synth Bass patterns (Ballad, Bolero, Pop, Rock, Bossa Nova,
 *   Jazz Swing, Valse Pháp, EDM, Trap, Lo-Fi, Nhạc Trữ tình...)
 * - Smooth Voice-Leading (Đảo hợp âm tự động giảm nhảy quãng xa)
 * - Chord Progression Helper by genre & key
 */
public final class ArrangementPatterns {

    public static final String[] DRUM_STYLES = {
            "Pop / Ballad (4/4)",
            "Rock (4/4)",
            "Bolero / Rumba (4/4)",
            "Slow Rock (6/8)",
            "Waltz / Valse (3/4)",
            "Disco / Dance (4/4)",
            "Lo-Fi / Hip-Hop (4/4)",
            "Bossa Nova (4/4)",
            "Jazz Swing (4/4)",
            "EDM / Trap (4/4)"
    };

    public static final String[] ACCOMPANIMENT_STYLES = {
            "01. Ballad Rải 8 nốt (Arpeggio)",
            "02. Ballad Chậm Rải 16 nốt (Piano)",
            "03. Chặn Hợp âm 4 phách (Block)",
            "04. Pop Hiện đại (Syncopated)",
            "05. Pop Piano 2 tay (Bass + Hợp âm)",
            "06. Bolero Truyền thống",
            "07. Rumba Nhẹ nhàng",
            "08. Nhạc Trữ tình Rải dây (Guitar/Strings)",
            "09. Slow Rock 6/8",
            "10. Valse Pháp / Waltz (3/4)",
            "11. Bossa Nova (Đảo phách Latin)",
            "12. Jazz Swing (Walking Bass + Comping)",
            "13. Lo-Fi Chill (Hợp âm dãn + Bass trầm)",
            "14. Rock Quạt chả 8 nốt",
            "15. Disco Octave Bass + Stabs",
            "16. EDM Sidechain Pumping (4/4)",
            "17. EDM Arpeggio 16 nốt dồn dập",
            "18. Trap Synth Bass (808 Slides)",
            "19. Synthwave Retro Arpeggio",
            "20. Acoustic Guitar Fingerpicking",
            "21. Harp / Đàn tranh Rải lên xuống",
            "22. Trống & Bass Funky Groove",
            "23. Ambient Pad (Hợp âm ngân dài)",
            "24. Rải hợp âm chéo 2 quãng tám"
    };

    public static final String[][] CHORD_SUGGESTIONS = {
            {"Pop / Ballad (Vòng Canon phổ biến)", "C G Am Em F C F G"},
            {"Pop Hiện đại (I - V - vi - IV)", "C G Am F"},
            {"Trữ tình / Buồn (vi - IV - I - V)", "Am F C G"},
            {"Bolero Đô trưởng (C - Am - Dm - G7)", "C Am Dm G7 C Am F G7"},
            {"Bolero La thứ (Am - Dm - G - C - E7)", "Am Dm G C F Dm E7 Am"},
            {"Jazz II - V - I (Dm7 - G7 - Cmaj7 - A7)", "Dm7 G7 Cmaj7 A7"},
            {"Lo-Fi Chill (Fmaj7 - Em7 - Dm7 - Cmaj7)", "Fmaj7 Em7 Dm7 Cmaj7"},
            {"Rock / Epic (Am - F - C - G)", "Am F C G"},
            {"Waltz 3/4 (C - F - G7 - C)", "C F G7 C"}
    };

    private ArrangementPatterns() {}

    public static void generateDrumPattern(ArrangementProject.Layer drumLayer,
                                           int styleIndex,
                                           int startBar,
                                           int numBars,
                                           int beatsPerBar,
                                           boolean addTransitionFills,
                                           boolean humanize) {
        if (drumLayer == null || numBars <= 0) return;
        for (int b = 0; b < numBars; b++) {
            double base = (startBar + b) * (double) beatsPerBar;
            boolean isFillBar = addTransitionFills && ((b + 1) % 4 == 0);
            if (b > 0 && b % 4 == 0) {
                addDrum(drumLayer, base, 49, 102); // Crash at start of new 4-bar phrase
            }
            switch (styleIndex) {
                case 0: // Pop / Ballad
                    addDrum(drumLayer, base + 0.0, 36, 108);
                    addDrum(drumLayer, base + 1.0, 38, 96);
                    addDrum(drumLayer, base + 2.0, 36, 102);
                    addDrum(drumLayer, base + 2.5, 36, 86);
                    addDrum(drumLayer, base + 3.0, 38, 98);
                    for (int h = 0; h < 8; h++) addDrum(drumLayer, base + h * 0.5, 42, (h % 2 == 0) ? 78 : 58);
                    break;
                case 1: // Rock
                    addDrum(drumLayer, base + 0.0, 36, 118);
                    if (b == 0) addDrum(drumLayer, base + 0.0, 49, 105);
                    addDrum(drumLayer, base + 1.0, 38, 112);
                    addDrum(drumLayer, base + 2.0, 36, 114);
                    addDrum(drumLayer, base + 3.0, 38, 114);
                    for (int h = 0; h < 8; h++) addDrum(drumLayer, base + h * 0.5, (h == 7) ? 46 : 42, 86);
                    break;
                case 2: // Bolero / Rumba
                    addDrum(drumLayer, base + 0.0, 36, 104);
                    addDrum(drumLayer, base + 0.5, 42, 62);
                    addDrum(drumLayer, base + 1.0, 38, 72);
                    addDrum(drumLayer, base + 1.5, 36, 92);
                    addDrum(drumLayer, base + 2.0, 42, 70);
                    addDrum(drumLayer, base + 2.5, 38, 84);
                    addDrum(drumLayer, base + 3.0, 36, 98);
                    addDrum(drumLayer, base + 3.5, 42, 66);
                    break;
                case 3: // Slow Rock 6/8
                    int steps = Math.max(6, beatsPerBar);
                    addDrum(drumLayer, base + 0.0, 36, 108);
                    addDrum(drumLayer, base + 3.0, 38, 100);
                    for (int s = 0; s < steps; s++) addDrum(drumLayer, base + s, 42, (s == 0 || s == 3) ? 84 : 62);
                    break;
                case 4: // Waltz 3/4
                    addDrum(drumLayer, base + 0.0, 36, 104);
                    addDrum(drumLayer, base + 1.0, 38, 78); addDrum(drumLayer, base + 1.0, 42, 70);
                    addDrum(drumLayer, base + 2.0, 38, 74); addDrum(drumLayer, base + 2.0, 42, 68);
                    break;
                case 5: // Disco / Dance
                    for (int beat = 0; beat < 4; beat++) {
                        addDrum(drumLayer, base + beat, 36, 114);
                        addDrum(drumLayer, base + beat + 0.5, 46, 80);
                    }
                    addDrum(drumLayer, base + 1.0, 38, 104); addDrum(drumLayer, base + 1.0, 39, 92);
                    addDrum(drumLayer, base + 3.0, 38, 104); addDrum(drumLayer, base + 3.0, 39, 92);
                    break;
                case 6: // Lo-Fi / Hip-Hop
                    addDrum(drumLayer, base + 0.0, 36, 106);
                    addDrum(drumLayer, base + 1.0, 38, 94);
                    addDrum(drumLayer, base + 1.75, 36, 82);
                    addDrum(drumLayer, base + 2.5, 36, 98);
                    addDrum(drumLayer, base + 3.0, 38, 96);
                    for (int h = 0; h < 8; h++) addDrum(drumLayer, base + h * 0.5, 42, (h % 2 == 0) ? 70 : 48);
                    break;
                case 7: // Bossa Nova
                    addDrum(drumLayer, base + 0.0, 36, 102);
                    addDrum(drumLayer, base + 1.5, 36, 90);
                    addDrum(drumLayer, base + 2.0, 36, 98);
                    addDrum(drumLayer, base + 3.5, 36, 88);
                    double[] claves = {0.0, 0.75, 1.5, 2.5, 3.0};
                    for (double c : claves) addDrum(drumLayer, base + c, 38, 72);
                    for (int h = 0; h < 8; h++) addDrum(drumLayer, base + h * 0.5, 42, 65);
                    break;
                case 8: // Jazz Swing
                    addDrum(drumLayer, base + 0.0, 51, 90);
                    addDrum(drumLayer, base + 1.0, 51, 78);
                    addDrum(drumLayer, base + 1.66, 51, 74);
                    addDrum(drumLayer, base + 2.0, 51, 90);
                    addDrum(drumLayer, base + 3.0, 51, 78);
                    addDrum(drumLayer, base + 3.66, 51, 74);
                    addDrum(drumLayer, base + 1.0, 44, 82);
                    addDrum(drumLayer, base + 3.0, 44, 82);
                    break;
                default: // EDM / Trap
                    addDrum(drumLayer, base + 0.0, 36, 118);
                    addDrum(drumLayer, base + 2.0, 38, 110);
                    addDrum(drumLayer, base + 2.0, 39, 96);
                    addDrum(drumLayer, base + 3.25, 36, 104);
                    for (int h = 0; h < 16; h++) {
                        int vel = (h >= 12) ? 88 : 66; // Trap hi-hat roll at end of bar
                        addDrum(drumLayer, base + h * 0.25, 42, vel);
                    }
                    break;
            }
            if (isFillBar && beatsPerBar >= 3) {
                double fillStart = base + beatsPerBar - 1.0;
                addDrum(drumLayer, fillStart + 0.0, 50, 96);  // High tom
                addDrum(drumLayer, fillStart + 0.25, 47, 100); // Mid tom
                addDrum(drumLayer, fillStart + 0.50, 45, 104); // Low tom
                addDrum(drumLayer, fillStart + 0.75, 38, 114); // Snare hit
            }
        }
        drumLayer.sortNotes();
        if (humanize) {
            ArrangementProject.humanizeLayer(drumLayer, startBar, startBar + numBars - 1, beatsPerBar, 1337L + styleIndex);
        }
    }

    public static int generateChordAndBass(String progressionText,
                                           int styleIndex,
                                           int startBar,
                                           int beatsPerBar,
                                           ArrangementProject.Layer chordLayer,
                                           ArrangementProject.Layer bassLayer,
                                           boolean smoothVoiceLeading,
                                           boolean humanize) {
        if (progressionText == null || progressionText.trim().isEmpty()) return 0;
        String[] tokens = progressionText.replace('|', ' ').replace(',', ' ').trim().split("\\s+");
        List<int[]> chords = new ArrayList<>();
        List<Integer> roots = new ArrayList<>();
        int[] prevVoicing = null;

        for (String tok : tokens) {
            int[] notes = parseChord(tok);
            if (notes != null && notes.length > 0) {
                roots.add(notes[0]);
                if (smoothVoiceLeading && prevVoicing != null) {
                    notes = applyVoiceLeading(prevVoicing, notes);
                }
                prevVoicing = notes;
                chords.add(notes);
            }
        }
        if (chords.isEmpty()) return 0;

        for (int i = 0; i < chords.size(); i++) {
            int[] ch = chords.get(i);
            int root = roots.get(i);
            int fifth = root + 7;
            double base = (startBar + i) * (double) beatsPerBar;

            if (chordLayer != null) {
                switch (styleIndex) {
                    case 0: // Arpeggio 8 notes
                        for (int s = 0; s < beatsPerBar * 2; s++) {
                            int n = ch[s % ch.length] + ((s / ch.length) % 2 == 1 ? 12 : 0);
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s * 0.5, 0.9, Math.min(96, n), s == 0 ? 94 : 76));
                        }
                        break;
                    case 1: // Slow Piano Arpeggio 16 notes
                        for (int s = 0; s < beatsPerBar * 4; s++) {
                            int n = ch[s % ch.length] + ((s / ch.length) % 2 == 1 ? 12 : 0);
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s * 0.25, 0.45, Math.min(96, n), s % 4 == 0 ? 90 : 70));
                        }
                        break;
                    case 2: // Block 4 beats
                    case 22: // Ambient Pad
                        for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base, beatsPerBar, n, styleIndex == 22 ? 78 : 88));
                        break;
                    case 3: // Pop Syncopated
                        double[] hits = {0.0, 1.5, 2.5, 3.5};
                        double[] durs = {1.4, 0.9, 0.9, 0.5};
                        for (int h = 0; h < hits.length && hits[h] < beatsPerBar; h++) {
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + hits[h], durs[h], n, h == 0 ? 94 : 78));
                        }
                        break;
                    case 4: // Pop Piano 2-hand
                        chordLayer.notes.add(new ArrangementProject.NoteEvent(base, beatsPerBar, root - 12, 92));
                        for (int beat = 0; beat < beatsPerBar; beat++) {
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + beat, 0.85, n, beat == 0 ? 90 : 74));
                        }
                        break;
                    case 5: // Bolero
                    case 6: // Rumba
                        double[] bHits = {0.0, 1.0, 1.5, 2.5, 3.0};
                        double[] bDurs = {0.9, 0.45, 0.9, 0.45, 0.9};
                        for (int h = 0; h < bHits.length && bHits[h] < beatsPerBar; h++) {
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + bHits[h], bDurs[h], n, h == 0 ? 90 : 74));
                        }
                        break;
                    case 7: // Nhạc trữ tình rải dây (strumming)
                    case 19: // Acoustic Fingerpicking
                    case 20: // Harp / Đàn tranh
                        for (int s = 0; s < beatsPerBar * 2; s++) {
                            int idx = (s < ch.length) ? s : (ch.length - 1 - (s % ch.length));
                            double strumOff = (styleIndex == 7) ? (s * 0.015) : 0.0;
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s * 0.5 + strumOff, 0.95, ch[Math.max(0, idx)], s == 0 ? 92 : 76));
                        }
                        break;
                    case 8: // Slow Rock 6/8
                        int srSteps = Math.max(6, beatsPerBar);
                        for (int s = 0; s < srSteps; s++) {
                            int n = ch[s % ch.length];
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s, 0.9, n, (s == 0 || s == 3) ? 92 : 72));
                        }
                        break;
                    case 9: // Valse 3/4
                        chordLayer.notes.add(new ArrangementProject.NoteEvent(base, 1.0, root, 92));
                        for (int beat = 1; beat < Math.min(3, beatsPerBar); beat++) {
                            for (int k = 1; k < ch.length; k++) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + beat, 0.85, ch[k], 76));
                        }
                        break;
                    case 10: // Bossa Nova
                        double[] bnHits = {0.0, 0.75, 1.5, 2.5, 3.0};
                        for (double h : bnHits) {
                            if (h >= beatsPerBar) break;
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + h, 0.55, n, 80));
                        }
                        break;
                    case 11: // Jazz Swing Comping
                        double[] jHits = {0.0, 1.66, 2.66};
                        for (double h : jHits) {
                            if (h >= beatsPerBar) break;
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + h, 0.6, n, 82));
                        }
                        break;
                    case 12: // Lo-Fi Chill
                        for (int k = 0; k < ch.length; k++) {
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + k * 0.04, beatsPerBar - 0.2, ch[k], 78));
                        }
                        break;
                    case 13: // Rock 8th chugs
                    case 14: // Disco Stabs
                        for (int s = 0; s < beatsPerBar * 2; s++) {
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s * 0.5, 0.35, n, s % 2 == 0 ? 94 : 76));
                        }
                        break;
                    case 15: // EDM Sidechain Pumping (offbeat swell)
                        for (int beat = 0; beat < beatsPerBar; beat++) {
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + beat + 0.25, 0.70, n, 96));
                        }
                        break;
                    case 16: // EDM Arpeggio 16th
                    case 18: // Synthwave 16th
                        for (int s = 0; s < beatsPerBar * 4; s++) {
                            int n = ch[s % ch.length] + ((s / 4) % 2 == 1 ? 12 : 0);
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s * 0.25, 0.22, Math.min(96, n), s % 4 == 0 ? 96 : 78));
                        }
                        break;
                    case 17: // Trap / 808 Sparse Dark Chords
                        for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base, 1.5, n, 86));
                        break;
                    case 21: // Funky staccato
                        double[] fHits = {0.0, 0.5, 1.5, 2.25, 3.0};
                        for (double h : fHits) {
                            if (h >= beatsPerBar) break;
                            for (int n : ch) chordLayer.notes.add(new ArrangementProject.NoteEvent(base + h, 0.22, n, 92));
                        }
                        break;
                    default: // 24. Two-octave cross arpeggio
                        for (int s = 0; s < beatsPerBar * 2; s++) {
                            int octShift = (s % 2 == 1) ? 12 : 0;
                            int n = ch[(s / 2) % ch.length] + octShift;
                            chordLayer.notes.add(new ArrangementProject.NoteEvent(base + s * 0.5, 0.85, Math.min(100, n), 84));
                        }
                        break;
                }
            }

            if (bassLayer != null) {
                int bassRoot = root - 12;
                int bassFifth = fifth - 12;
                if (bassRoot < 28) bassRoot += 12;
                if (bassFifth < 28) bassFifth += 12;

                if (styleIndex == 11) { // Jazz Walking Bass
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 0.0, 0.9, bassRoot, 102));
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 1.0, 0.9, bassRoot + 4, 94));
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 2.0, 0.9, bassFifth, 98));
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 3.0, 0.9, bassFifth - 1, 92));
                } else if (styleIndex == 14 || styleIndex == 15) { // Disco / EDM Octave Bass
                    for (int beat = 0; beat < beatsPerBar; beat++) {
                        bassLayer.notes.add(new ArrangementProject.NoteEvent(base + beat, 0.45, bassRoot, 108));
                        bassLayer.notes.add(new ArrangementProject.NoteEvent(base + beat + 0.5, 0.45, bassRoot + 12, 98));
                    }
                } else if (styleIndex == 17) { // Trap 808 slide bass
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 0.0, 1.8, bassRoot - 5 >= 24 ? bassRoot : bassRoot, 118, 0.0));
                    if (beatsPerBar >= 4) {
                        bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 2.5, 1.2, bassRoot, 112, 2.0)); // 2-semitone 808 slide!
                    }
                } else if (styleIndex == 9 && beatsPerBar == 3) {
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base, 2.5, bassRoot, 102));
                } else if (styleIndex == 5 || styleIndex == 6) {
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 0.0, 1.4, bassRoot, 104));
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 1.5, 1.4, bassFifth, 92));
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 3.0, 0.9, bassRoot, 96));
                } else {
                    bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 0.0, 1.9, bassRoot, 104));
                    if (beatsPerBar >= 4) {
                        bassLayer.notes.add(new ArrangementProject.NoteEvent(base + 2.0, 1.9, bassFifth, 94));
                    }
                }
            }
        }

        if (chordLayer != null) {
            chordLayer.sortNotes();
            if (humanize) ArrangementProject.humanizeLayer(chordLayer, startBar, startBar + chords.size() - 1, beatsPerBar, 4242L + styleIndex);
        }
        if (bassLayer != null) {
            bassLayer.sortNotes();
            if (humanize) ArrangementProject.humanizeLayer(bassLayer, startBar, startBar + chords.size() - 1, beatsPerBar, 9001L + styleIndex);
        }
        return chords.size();
    }

    /**
     * Smooth Voice Leading: shifts each note of nextChord by octaves to minimize distance from prevChord center.
     */
    private static int[] applyVoiceLeading(int[] prev, int[] next) {
        int sum = 0;
        for (int n : prev) sum += n;
        double avg = (double) sum / prev.length;
        int[] out = new int[next.length];
        for (int i = 0; i < next.length; i++) {
            int n = next[i];
            while (n - avg > 6.5 && n - 12 >= 36) n -= 12;
            while (avg - n > 6.5 && n + 12 <= 84) n += 12;
            out[i] = n;
        }
        return out;
    }

    public static int[] parseChord(String symbol) {
        if (symbol == null || symbol.trim().isEmpty()) return null;
        String s = symbol.trim();
        char c0 = Character.toUpperCase(s.charAt(0));
        int rootPc;
        switch (c0) {
            case 'C': rootPc = 0; break;
            case 'D': rootPc = 2; break;
            case 'E': rootPc = 4; break;
            case 'F': rootPc = 5; break;
            case 'G': rootPc = 7; break;
            case 'A': rootPc = 9; break;
            case 'B': rootPc = 11; break;
            default: return null;
        }
        int idx = 1;
        if (idx < s.length()) {
            char acc = s.charAt(idx);
            if (acc == '#') { rootPc = (rootPc + 1) % 12; idx++; }
            else if (acc == 'b') { rootPc = (rootPc + 11) % 12; idx++; }
        }
        String qual = s.substring(idx).toLowerCase(Locale.ROOT);
        int root = 48 + rootPc;
        if (qual.equals("m") || qual.equals("min")) return new int[]{root, root + 3, root + 7};
        if (qual.equals("m7") || qual.equals("min7")) return new int[]{root, root + 3, root + 7, root + 10};
        if (qual.equals("maj7")) return new int[]{root, root + 4, root + 7, root + 11};
        if (qual.equals("7")) return new int[]{root, root + 4, root + 7, root + 10};
        if (qual.equals("sus2")) return new int[]{root, root + 2, root + 7};
        if (qual.equals("sus4")) return new int[]{root, root + 5, root + 7};
        if (qual.equals("dim")) return new int[]{root, root + 3, root + 6};
        if (qual.equals("aug")) return new int[]{root, root + 4, root + 8};
        return new int[]{root, root + 4, root + 7};
    }

    private static void addDrum(ArrangementProject.Layer layer, double beat, int midi, int vel) {
        layer.notes.add(new ArrangementProject.NoteEvent(beat, 0.25, midi, vel));
    }
}
