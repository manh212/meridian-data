package vn.meridian.instrumental;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Full-featured multi-layer music arrangement project model:
 * - Unlimited layers with Layered Instruments (dual simultaneous SoundFont 2/3 presets + mix ratio)
 * - Song Sections (Intro, Phiên khúc, Điệp khúc, Bridge, Outro)
 * - Bar-range Copy/Cut/Paste/Delete, Velocity Curves, Articulation (Sustain/Staccato), Pitch Bend
 * - Scale Lock, Humanize, Swing feel, Auto-Harmony (3rd/6th/Strings), Standard MIDI (.mid) Import & Export
 */
public final class ArrangementProject {
    public static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    public static final String[] SCALE_NAMES = {
            "Tắt khóa âm giai (Tự do)",
            "Trưởng (Major / Ionian)",
            "Thứ tự nhiên (Natural Minor)",
            "Thứ hòa âm (Harmonic Minor)",
            "Ngũ cung Trưởng (Major Pentatonic)",
            "Ngũ cung Thứ (Minor Pentatonic)",
            "Blues"
    };

    private static final int[][] SCALE_INTERVALS = {
            {0,1,2,3,4,5,6,7,8,9,10,11}, // Free
            {0,2,4,5,7,9,11},            // Major
            {0,2,3,5,7,8,10},            // Natural Minor
            {0,2,3,5,7,8,11},            // Harmonic Minor
            {0,2,4,7,9},                 // Major Pentatonic
            {0,3,5,7,10},                // Minor Pentatonic
            {0,3,5,6,7,10}               // Blues
    };

    public String name = "Bản phối mới";
    public int bpm = 110;
    public int beatsPerBar = 4;
    public int denominator = 4, loopA=-1, loopB=-1;
    public float reverb=.12f, delay=0;
    public String uid=java.util.UUID.randomUUID().toString();
    public final java.util.TreeMap<Integer,Integer> tempos=new java.util.TreeMap<>();
    public double quarter(){return denominator/4.0;}
    public double seconds(double beat){
        double t=0, last=0;
        int speed=bpm;
        for(Map.Entry<Integer,Integer> e:tempos.entrySet()){
            double pos=e.getKey()*(double)beatsPerBar;
            if(pos>=beat) break;
            t+=(pos-last)*60/(speed*quarter());
            last=pos;speed=e.getValue();
        }
        return t+(beat-last)*60/(speed*quarter());
    }
    public double beatAt(double seconds){
        double a=0,b=Math.max(1,seconds*4*quarter()+1);
        for(int i=0;i<40;i++){double mid=(a+b)/2;if(seconds(mid)<seconds)a=mid;else b=mid;}
        return a;
    }
    public String meter(){return beatsPerBar+"/"+denominator;}
    public static final String[] ART={"Bình thường","Gảy dây, pizzicato","Ngân dài","Ngắt ngắn, staccato","Liền tiếng, legato","Nhấn mạnh","Ngân đều, tenuto","Nhấn tách, marcato","Vuốt lên","Vuốt xuống","Láy rền","Rung láy nửa cung","Âm bồi (Harmonics)","Bịt dây (Palm Mute)","Thổi bùng / Rung lưỡi","Nốt hoa mỹ (Grace Note)","Đánh chập (Flam)","Ngắt chũm chọe (Choke)"};
    public static final String[] EFFECT={"Trầm","Trung","Cao","Nén","Đồng ca, chorus","Flanger","Phaser","Méo tiếng","Vang phòng","Tiếng vọng","Né trống (Sidechain)"};
    public static final double[] VALUES={.0625,.125,.1875,.25,1.0/3,.375,.5,2.0/3,.75,1,1.5,2,3,4,6,8};
    public static final String[] RHYTHM={"Móc tư","Móc ba","Móc ba chấm dôi","Móc kép","Móc đơn liên ba","Móc kép chấm dôi","Móc đơn","Đen liên ba","Móc đơn chấm dôi","Đen","Đen chấm dôi","Trắng","Trắng chấm dôi","Tròn","Tròn chấm dôi","Hai nốt tròn"};
    public String rhythm(double beats){
        for(int i=0;i<VALUES.length;i++)if(Math.abs(beats/quarter()-VALUES[i])<.0001)return RHYTHM[i];
        return String.format(Locale.getDefault(),"%.3f phách",beats);
    }
    public static String solfege(int m){
        return new String[]{"Đô","Đô thăng","Rê","Rê thăng","Mi","Fa","Fa thăng","Sol","Sol thăng","La","La thăng","Si"}[m%12]+" "+(m/12-1);
    }
    public static final class Clip extends ArrayList<NoteEvent> {int bars;}
    public ArrangementProject snapshot(){
        try{return fromJson(toJson());}catch(JSONException e){throw new IllegalStateException(e);}
    }
    public static int clamp(int n,int a,int b){return Math.max(a,Math.min(b,n));}
    public int scaleRoot = 0; // 0=C .. 11=B
    public int scaleType = 0; // 0=Off, 1=Major, ...
    public final List<Layer> layers = new ArrayList<>();
    public final List<SongSection> sections = new ArrayList<>();

    public static final class SongSection {
        public int startBar; // 0-indexed
        public String label;

        public SongSection(int startBar, String label) {
            this.startBar = Math.max(0, startBar);
            this.label = label == null ? "" : label;
        }
    }

    public static final class Layer {
        public String name;
        public int builtInInstrument;
        public String soundPackId = "", legatoPath = "", pizzPath = "";
        public String sfPath = "";
        public int sfBank = 0;
        public int sfPreset = 0;
        public String sfDisplayName = "";

        // Optional Layered Instrument (Preset 2)
        public String sfPath2 = "";
        public int sfBank2 = 0;
        public int sfPreset2 = 0;
        public String sfDisplayName2 = "";
        public float sfLayer2Mix = 0.5f; // 0.0 .. 1.0 relative weight

        // Optional SoundFont Articulation Preset Mapping (Legato & Staccato/Pizzicato)
        public int sfArtPizzBank = -1;
        public int sfArtPizzPreset = -1;
        public String sfArtPizzName = "";
        public int sfArtLegatoBank = -1;
        public int sfArtLegatoPreset = -1;
        public String sfArtLegatoName = "";

        public float volume = 1.0f;
        public float pan = 0.0f;
        public boolean muted = false;
        public boolean solo = false;
        public int transpose = 0;
        public int[] fx=new int[EFFECT.length];
        public final java.util.TreeMap<Integer,int[]> automation=new java.util.TreeMap<>();
        public boolean drum(){return !sfPath.isEmpty()?sfBank==128:builtInInstrument==NativeAudioEngine.INST_DRUM_KIT||builtInInstrument==12||(builtInInstrument>=17&&builtInInstrument<=19)||builtInInstrument==23;}
        public boolean missing(){return (!sfPath.isEmpty()&&!hasSoundFont())||(!sfPath2.isEmpty()&&!hasSecondSoundFont());}
        public final List<NoteEvent> notes = new ArrayList<>();

        public Layer(String name, int builtInInstrument) {
            this.name = name;
            this.builtInInstrument = builtInInstrument;
        }

        public boolean hasSoundFont() {
            return sfPath != null && !sfPath.isEmpty() && new File(sfPath).isFile();
        }

        public boolean hasSecondSoundFont() {
            return sfPath2 != null && !sfPath2.isEmpty() && new File(sfPath2).isFile();
        }

        public String instrumentLabel() {
            if (hasSoundFont()) {
                String p1 = (sfDisplayName != null && !sfDisplayName.isEmpty())
                        ? sfDisplayName
                        : new File(sfPath).getName();
                if (hasSecondSoundFont()) {
                    String p2 = (sfDisplayName2 != null && !sfDisplayName2.isEmpty())
                            ? sfDisplayName2
                            : new File(sfPath2).getName();
                    return p1 + " + " + p2;
                }
                return p1;
            }
            int idx = Math.max(0, Math.min(NativeAudioEngine.BUILTIN_NAMES.length - 1, builtInInstrument));
            return NativeAudioEngine.BUILTIN_NAMES[idx];
        }

        public String summaryLabel() {
            StringBuilder sb = new StringBuilder();
            sb.append(name).append(" · ").append(instrumentLabel());
            sb.append(" · ").append(notes.size()).append(" nốt");
            sb.append(" · ").append(Math.round(volume * 100)).append("%");
            if (pan < -0.05f) sb.append(" · Trái ").append(Math.round(-pan * 100)).append("%");
            else if (pan > 0.05f) sb.append(" · Phải ").append(Math.round(pan * 100)).append("%");
            if (solo) sb.append(" · SOLO");
            if (muted) sb.append(" · TẮT");
            return sb.toString();
        }

        public void sortNotes() {
            Collections.sort(notes, new Comparator<NoteEvent>() {
                @Override
                public int compare(NoteEvent a, NoteEvent b) {
                    int c = Double.compare(a.startBeat, b.startBeat);
                    return c != 0 ? c : Integer.compare(a.midi, b.midi);
                }
            });
        }

        public Layer settingsCopy(String newName) {
            Layer copy = new Layer(newName, this.builtInInstrument);
            copy.soundPackId=soundPackId; copy.legatoPath=legatoPath;copy.pizzPath=pizzPath;
            copy.sfPath = this.sfPath;
            copy.sfBank = this.sfBank;
            copy.sfPreset = this.sfPreset;
            copy.sfDisplayName = this.sfDisplayName;
            copy.sfPath2 = this.sfPath2;
            copy.sfBank2 = this.sfBank2;
            copy.sfPreset2 = this.sfPreset2;
            copy.sfDisplayName2 = this.sfDisplayName2;
            copy.sfLayer2Mix = this.sfLayer2Mix;
            copy.sfArtPizzBank = this.sfArtPizzBank;
            copy.sfArtPizzPreset = this.sfArtPizzPreset;
            copy.sfArtPizzName = this.sfArtPizzName;
            copy.sfArtLegatoBank = this.sfArtLegatoBank;
            copy.sfArtLegatoPreset = this.sfArtLegatoPreset;
            copy.sfArtLegatoName = this.sfArtLegatoName;
            copy.volume = this.volume;
            copy.pan = this.pan;
            copy.muted = this.muted;
            copy.solo = false;
            copy.transpose = this.transpose;
            copy.fx=fx.clone();
            for(Map.Entry<Integer,int[]> e:automation.entrySet())copy.automation.put(e.getKey(),e.getValue().clone());
            return copy;
        }
        public Layer duplicate(String newName){
            Layer copy=settingsCopy(newName);
            for (NoteEvent n : this.notes) {
                copy.notes.add(n.at(n.startBeat));
            }
            return copy;
        }
    }

    public static final class NoteEvent {
        public int art, vibrato, tremolo, rate=6;
        public int bendShape = 0; // 0=Linear, 1=End-bend, 2=Start-bend, 3=V-bend
        public boolean slideFromPrev = false;
        public int sfTechBank = -1, sfTechPreset = -1;
        public String sfTechName = "", techPath = "";
        public String audio="";
        public double trim=0;
        public NoteEvent at(double pos){
            NoteEvent n=new NoteEvent(pos,durationBeats,midi,velocity,bendSemis);
            n.art=art;n.vibrato=vibrato;n.tremolo=tremolo;n.rate=rate;n.audio=audio;n.trim=trim;
            n.bendShape=bendShape;n.slideFromPrev=slideFromPrev;
            n.techPath=techPath;n.sfTechBank=sfTechBank;n.sfTechPreset=sfTechPreset;n.sfTechName=sfTechName;
            return n;
        }
        public double length(){return durationBeats*(art==2?1.75:art==3?.45:art==4?1.12:art==6?.98:art==7?.65:art==13?.55:art==17?.25:1);}
        public int force(){return Math.min(127,velocity+(art==5?22:art==7?28:0));}
        public double startBeat;
        public double durationBeats;
        public int midi;
        public int velocity;
        public double bendSemis; // smooth pitch bend across note duration

        public NoteEvent(double startBeat, double durationBeats, int midi, int velocity) {
            this(startBeat, durationBeats, midi, velocity, 0.0);
        }

        public NoteEvent(double startBeat, double durationBeats, int midi, int velocity, double bendSemis) {
            this.startBeat = Math.max(0.0, startBeat);
            this.durationBeats = Math.max(0.05, durationBeats);
            this.midi = Math.max(0, Math.min(127, midi));
            this.velocity = Math.max(1, Math.min(127, velocity));
            this.bendSemis = Math.max(-12.0, Math.min(12.0, bendSemis));
        }

        public String displayLabel(int beatsPerBar, boolean isDrum) {
            int bar = (int) (startBeat / beatsPerBar) + 1;
            double beatInBar = (startBeat % beatsPerBar) + 1.0;
            String noteStr = isDrum ? drumName(midi) : midiToName(midi);
            String base = String.format(Locale.ROOT, "Ô %d phách %.2f · %s · dài %.2f · lực %d",
                    bar, beatInBar, noteStr, durationBeats, velocity);
            if (Math.abs(bendSemis) > 0.05) {
                base += String.format(Locale.ROOT, " · luyến %+.1f", bendSemis);
            }
            return base;
        }
    }

    /**
     * Multi-step JSON snapshot Undo/Redo stack.
     */
    public static final class UndoHistory {
        private static final int MAX_STEPS = 40;
        private final List<String> undoStack = new ArrayList<>();
        private final List<String> redoStack = new ArrayList<>();

        public void pushSnapshot(ArrangementProject project) {
            if (project == null) return;
            try {
                String json = project.toJson().toString();
                if (!undoStack.isEmpty() && undoStack.get(undoStack.size() - 1).equals(json)) return;
                undoStack.add(json);
                if (undoStack.size() > MAX_STEPS) undoStack.remove(0);
                redoStack.clear();
            } catch (Exception ignored) {}
        }

        public boolean canUndo() { return !undoStack.isEmpty(); }
        public boolean canRedo() { return !redoStack.isEmpty(); }

        public ArrangementProject undo(ArrangementProject current) {
            if (undoStack.isEmpty()) return null;
            try {
                redoStack.add(current.toJson().toString());
                String prev = undoStack.remove(undoStack.size() - 1);
                return ArrangementProject.fromJson(new JSONObject(prev));
            } catch (Exception e) {
                return null;
            }
        }

        public ArrangementProject redo(ArrangementProject current) {
            if (redoStack.isEmpty()) return null;
            try {
                undoStack.add(current.toJson().toString());
                String next = redoStack.remove(redoStack.size() - 1);
                return ArrangementProject.fromJson(new JSONObject(next));
            } catch (Exception e) {
                return null;
            }
        }
    }

    public static ArrangementProject createDefault() {
        ArrangementProject p = new ArrangementProject();
        p.name = "Bản phối mới";
        p.bpm = 110;
        p.beatsPerBar = 4;
        p.layers.add(new Layer("Lớp 1: Giai điệu", NativeAudioEngine.INST_GRAND_PIANO));
        p.layers.add(new Layer("Lớp 2: Đệm Hợp âm", NativeAudioEngine.INST_ELECTRIC_PIANO));
        p.layers.add(new Layer("Lớp 3: Bass", NativeAudioEngine.INST_WARM_BASS));
        p.layers.add(new Layer("Lớp 4: Trống", NativeAudioEngine.INST_DRUM_KIT));
        return p;
    }

    public double totalBeats() {
        double max = beatsPerBar;
        for (Layer l : layers) {
            for (NoteEvent n : l.notes) {
                double end = n.startBeat + n.durationBeats;
                if (end > max) max = end;
            }
        }
        return Math.ceil(max / beatsPerBar) * beatsPerBar;
    }

    public int totalBars() {
        return Math.max(1, (int) Math.ceil(totalBeats() / beatsPerBar));
    }

    public boolean anySolo() {
        for (Layer l : layers) if (l.solo) return true;
        return false;
    }

    public boolean isLayerAudible(Layer l) {
        if (l.muted) return false;
        return !anySolo() || l.solo;
    }

    // ---- Scale Lock Helpers ----

    public boolean isMidiInScale(int midi) {
        if (scaleType <= 0 || scaleType >= SCALE_INTERVALS.length) return true;
        int pc = ((midi % 12) - scaleRoot + 12) % 12;
        for (int iv : SCALE_INTERVALS[scaleType]) {
            if (iv == pc) return true;
        }
        return false;
    }

    public int snapMidiToScale(int midi) {
        if (isMidiInScale(midi)) return midi;
        for (int d = 1; d <= 6; d++) {
            if (midi + d <= 127 && isMidiInScale(midi + d)) return midi + d;
            if (midi - d >= 0 && isMidiInScale(midi - d)) return midi - d;
        }
        return midi;
    }

    public String scaleLabel() {
        if (scaleType <= 0 || scaleType >= SCALE_NAMES.length) return "Tự do";
        return NOTE_NAMES[scaleRoot % 12] + " " + SCALE_NAMES[scaleType];
    }

    // ---- Song Section Helpers ----

    public void setSection(int barIndex, String label) {
        for (int i = sections.size() - 1; i >= 0; i--) {
            if (sections.get(i).startBar == barIndex) sections.remove(i);
        }
        if (label != null && !label.trim().isEmpty()) {
            sections.add(new SongSection(barIndex, label.trim()));
            Collections.sort(sections, new Comparator<SongSection>() {
                @Override public int compare(SongSection a, SongSection b) {
                    return Integer.compare(a.startBar, b.startBar);
                }
            });
        }
    }

    public String sectionLabelForBar(int barIndex) {
        for (SongSection s : sections) {
            if (s.startBar == barIndex) return s.label;
        }
        return "";
    }

    // ---- Bar-Range Editing (Copy / Paste / Delete / Velocity / Articulation / Humanize / Swing) ----

    public List<NoteEvent> notesInBar(Layer layer, int barIndex) {
        double start = barIndex * (double) beatsPerBar;
        double end = start + beatsPerBar;
        List<NoteEvent> out = new ArrayList<>();
        if (layer == null) return out;
        for (NoteEvent n : layer.notes) {
            if (n.startBeat >= start - 0.001 && n.startBeat < end - 0.001) {
                out.add(n);
            }
        }
        return out;
    }

    public static List<NoteEvent> copyBarRange(Layer layer, int fromBar, int toBar, int beatsPerBar) {
        double start = Math.max(0, fromBar) * (double) beatsPerBar;
        double end = (Math.max(fromBar, toBar) + 1) * (double) beatsPerBar;
        Clip clip = new Clip(); clip.bars=Math.abs(toBar-fromBar)+1;
        if (layer == null) return clip;
        for (NoteEvent n : layer.notes) {
            if (n.startBeat >= start - 0.001 && n.startBeat < end - 0.001) {
                clip.add(n.at(n.startBeat-start));
            }
        }
        return clip;
    }

    public static void pasteBarRange(Layer target, List<NoteEvent> clip, int destBar, int beatsPerBar, boolean overwrite) {
        if (target == null || clip == null || clip.isEmpty()) return;
        double destStart = Math.max(0, destBar) * (double) beatsPerBar;
        double maxRel = 0.0;
        for (NoteEvent n : clip) maxRel = Math.max(maxRel, n.startBeat + n.durationBeats);
        int spanBars = clip instanceof Clip ? ((Clip)clip).bars : Math.max(1, (int) Math.ceil(maxRel / beatsPerBar));
        if (overwrite) {
            deleteBarRange(target, destBar, destBar + spanBars - 1, beatsPerBar);
        }
        for (NoteEvent n : clip) {
            target.notes.add(n.at(destStart+n.startBeat));
        }
        target.sortNotes();
    }

    public static int deleteBarRange(Layer layer, int fromBar, int toBar, int beatsPerBar) {
        if (layer == null) return 0;
        double start = Math.max(0, fromBar) * (double) beatsPerBar;
        double end = (Math.max(fromBar, toBar) + 1) * (double) beatsPerBar;
        int removed = 0;
        for (int i = layer.notes.size() - 1; i >= 0; i--) {
            double sb = layer.notes.get(i).startBeat;
            if (sb >= start - 0.001 && sb < end - 0.001) {
                layer.notes.remove(i);
                removed++;
            }
        }
        return removed;
    }

    /**
     * Velocity curves: 0 = Fade In (Crescendo), 1 = Fade Out, 2 = Accent strong beats (1 & 3).
     */
    public static int applyVelocityCurve(Layer layer, int fromBar, int toBar, int beatsPerBar, int curveType) {
        if (layer == null) return 0;
        double start = Math.max(0, fromBar) * (double) beatsPerBar;
        double end = (Math.max(fromBar, toBar) + 1) * (double) beatsPerBar;
        double span = Math.max(0.25, end - start);
        int count = 0;
        for (NoteEvent n : layer.notes) {
            if (n.startBeat < start - 0.001 || n.startBeat >= end - 0.001) continue;
            double pos = (n.startBeat - start) / span;
            if (curveType == 0) {
                n.velocity = Math.max(25, Math.min(127, (int) Math.round(40 + pos * 82)));
            } else if (curveType == 1) {
                n.velocity = Math.max(20, Math.min(127, (int) Math.round(120 - pos * 92)));
            } else {
                double beatInBar = n.startBeat % beatsPerBar;
                boolean strong = (Math.abs(beatInBar) < 0.08) || (beatsPerBar >= 4 && Math.abs(beatInBar - 2.0) < 0.08);
                n.velocity = strong ? Math.min(127, Math.max(96, n.velocity + 18)) : Math.max(45, n.velocity - 14);
            }
            count++;
        }
        return count;
    }

    /**
     * Articulation: 0 = Legato / Pedal Sustain (1.15x overlap), 1 = Staccato (0.45x), 2 = Strumming chords.
     */
    public static int applyArticulation(Layer layer, int fromBar, int toBar, int beatsPerBar, int mode) {
        if (layer == null) return 0;
        double start = Math.max(0, fromBar) * (double) beatsPerBar;
        double end = (Math.max(fromBar, toBar) + 1) * (double) beatsPerBar;
        layer.sortNotes();
        int count = 0;
        if (mode == 0 || mode == 1) {
            double mul = (mode == 0) ? 1.18 : 0.45;
            for (NoteEvent n : layer.notes) {
                if (n.startBeat < start - 0.001 || n.startBeat >= end - 0.001) continue;
                n.durationBeats = Math.max(0.08, n.durationBeats * mul);
                count++;
            }
        } else {
            // Guitar / Harp alternating Down / Up strumming across consecutive chords
            List<List<NoteEvent>> chords = new ArrayList<>();
            double lastBeat = -1.0;
            for (NoteEvent n : layer.notes) {
                if (n.startBeat < start - 0.001 || n.startBeat >= end - 0.001) continue;
                if (chords.isEmpty() || Math.abs(n.startBeat - lastBeat) >= 0.015) {
                    chords.add(new ArrayList<NoteEvent>());
                    lastBeat = n.startBeat;
                }
                chords.get(chords.size() - 1).add(n);
                count++;
            }
            for (int cIdx = 0; cIdx < chords.size(); cIdx++) {
                List<NoteEvent> ch = chords.get(cIdx);
                if (ch.size() <= 1) continue;
                boolean upStrum = (cIdx % 2 == 1);
                for (int j = 0; j < ch.size(); j++) {
                    int order = upStrum ? (ch.size() - 1 - j) : j;
                    ch.get(j).startBeat += order * 0.032;
                }
            }
            layer.sortNotes();
        }
        return count;
    }

    /**
     * Adds subtle timing & velocity humanization so programmed grooves feel live.
     */
    public static int humanizeLayer(Layer layer, int fromBar, int toBar, int beatsPerBar, long seed) {
        if (layer == null) return 0;
        double start = Math.max(0, fromBar) * (double) beatsPerBar;
        double end = (Math.max(fromBar, toBar) + 1) * (double) beatsPerBar;
        Random rng = new Random(seed);
        int count = 0;
        for (NoteEvent n : layer.notes) {
            if (n.startBeat < start - 0.001 || n.startBeat >= end - 0.001) continue;
            double jitterBeat = (rng.nextDouble() - 0.5) * 0.035; // +/- ~8ms at 120 BPM
            int jitterVel = rng.nextInt(17) - 8;
            n.startBeat = Math.max(0.0, n.startBeat + jitterBeat);
            n.velocity = Math.max(20, Math.min(127, n.velocity + jitterVel));
            count++;
        }
        layer.sortNotes();
        return count;
    }

    /**
     * Applies Swing feel (delays off-beat 8th notes x.5 toward triplet x.66).
     */
    public static int applySwing(Layer layer, int fromBar, int toBar, int beatsPerBar, double swingAmount) {
        if (layer == null) return 0;
        double start = Math.max(0, fromBar) * (double) beatsPerBar;
        double end = (Math.max(fromBar, toBar) + 1) * (double) beatsPerBar;
        double shift = Math.max(0.05, Math.min(0.17, swingAmount)); // 0.16 = triplet swing
        int count = 0;
        for (NoteEvent n : layer.notes) {
            if (n.startBeat < start - 0.001 || n.startBeat >= end - 0.001) continue;
            double frac = n.startBeat - Math.floor(n.startBeat);
            if (Math.abs(frac - 0.5) < 0.06) {
                n.startBeat = Math.floor(n.startBeat) + 0.5 + shift;
                count++;
            }
        }
        layer.sortNotes();
        return count;
    }

    /**
     * Generates a harmony layer (3rd above, 6th below, or String counter-harmony) from a melody layer.
     */
    public Layer createAutoHarmonyLayer(Layer melodyLayer, int intervalMode) {
        if (melodyLayer == null || melodyLayer.notes.isEmpty()) return null;
        String suffix = (intervalMode == 0) ? "Bè Quãng 3" : (intervalMode == 1 ? "Bè Quãng 6" : "Bè Dàn dây");
        int inst = (intervalMode == 2) ? NativeAudioEngine.INST_STRINGS_PAD : melodyLayer.builtInInstrument;
        Layer harm = new Layer(melodyLayer.name + " (" + suffix + ")", inst);
        harm.volume = 0.72f;
        harm.pan = 0.30f;

        int scaleSteps = (intervalMode == 0) ? 2 : (intervalMode == 1 ? -2 : 4);
        int[] intervals = (scaleType > 0 && scaleType < SCALE_INTERVALS.length)
                ? SCALE_INTERVALS[scaleType]
                : SCALE_INTERVALS[1]; // Default Major diatonic steps

        for (NoteEvent n : melodyLayer.notes) {
            int outMidi = shiftDiatonic(n.midi, scaleRoot, intervals, scaleSteps);
            harm.notes.add(new NoteEvent(n.startBeat, n.durationBeats, outMidi, Math.max(40, n.velocity - 14), n.bendSemis));
        }
        harm.sortNotes();
        return harm;
    }

    private static int shiftDiatonic(int midi, int rootPc, int[] intervals, int steps) {
        int rel = midi - rootPc;
        int oct = (int) Math.floor(rel / 12.0);
        int pc = ((rel % 12) + 12) % 12;
        int bestIdx = 0;
        int bestDist = 99;
        for (int i = 0; i < intervals.length; i++) {
            int d = Math.abs(intervals[i] - pc);
            if (d < bestDist) { bestDist = d; bestIdx = i; }
        }
        int targetIdx = bestIdx + steps;
        while (targetIdx >= intervals.length) { targetIdx -= intervals.length; oct++; }
        while (targetIdx < 0) { targetIdx += intervals.length; oct--; }
        int out = rootPc + oct * 12 + intervals[targetIdx];
        return Math.max(12, Math.min(120, out));
    }

    // ---- Note & Text Parsing ----

    public static String midiToName(int midi) {
        int m = Math.max(0, Math.min(127, midi));
        int oct = (m / 12) - 1;
        return NOTE_NAMES[m % 12] + oct;
    }

    public static String drumName(int midi) {
        switch (midi) {
            case 35:
            case 36: return "Trống cái (Kick)";
            case 38:
            case 40: return "Trống lẫy (Snare)";
            case 39: return "Vỗ tay (Clap)";
            case 42: return "Hi-Hat đóng";
            case 44: return "Hi-Hat đạp";
            case 46: return "Hi-Hat mở";
            case 49: return "Chũm chọe (Crash)";
            case 51: return "Ride Cymbal";
            case 45: return "Tom trầm";
            case 47: return "Tom trung";
            case 50: return "Tom cao";
            default: return "Trống #" + midi;
        }
    }

    public static int parseNoteToken(String token, boolean isDrum) {
        if (token == null) return -1;
        String t = token.trim().toUpperCase(Locale.ROOT);
        if (t.isEmpty() || t.equals("R") || t.equals("-") || t.equals("REST")) return -1;
        if (isDrum) {
            if (t.equals("K") || t.equals("BD") || t.equals("KICK")) return 36;
            if (t.equals("S") || t.equals("SD") || t.equals("SNARE")) return 38;
            if (t.equals("CL") || t.equals("CLAP")) return 39;
            if (t.equals("H") || t.equals("HIHAT") || t.equals("HH") || t.equals("CH")) return 42;
            if (t.equals("O") || t.equals("OH")) return 46;
            if (t.equals("CR") || t.equals("CRASH")) return 49;
            if (t.equals("RD") || t.equals("RIDE")) return 51;
            if (t.equals("T") || t.equals("TOM")) return 47;
        }
        if (t.matches("\\d{1,3}")) {
            int v = Integer.parseInt(t);
            return (v >= 0 && v <= 127) ? v : -1;
        }
        int base;
        switch (t.charAt(0)) {
            case 'C': base = 0; break;
            case 'D': base = 2; break;
            case 'E': base = 4; break;
            case 'F': base = 5; break;
            case 'G': base = 7; break;
            case 'A': base = 9; break;
            case 'B': base = 11; break;
            default: return -1;
        }
        int idx = 1;
        if (idx < t.length()) {
            char acc = t.charAt(idx);
            if (acc == '#') { base++; idx++; }
            else if (acc == 'B') { base--; idx++; }
        }
        int oct = 4;
        if (idx < t.length()) {
            try {
                oct = Integer.parseInt(t.substring(idx));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        int midi = (oct + 1) * 12 + base;
        return (midi >= 0 && midi <= 127) ? midi : -1;
    }

    public static double appendQuickText(Layer layer, String text, double startBeat, int defaultVelocity) {
        return appendQuickText(layer, text, startBeat, defaultVelocity, null);
    }

    public static double appendQuickText(Layer layer, String text, double startBeat, int defaultVelocity,
                                         ArrangementProject scaleOwner) {
        if (layer == null || text == null || text.trim().isEmpty()) return startBeat;
        boolean isDrum=layer.drum();
        String cleaned = text.replace('|', ' ').replace(',', ' ').trim();
        String[] tokens = cleaned.split("\\s+");
        double cursor = Math.max(0.0, startBeat);
        for (String tok : tokens) {
            if (tok.isEmpty()) continue;
            double dur = 1.0;
            String pitchPart = tok;
            int colon = tok.indexOf(':');
            if (colon > 0) {
                pitchPart = tok.substring(0, colon);
                try {
                    dur = Double.parseDouble(tok.substring(colon + 1));
                } catch (NumberFormatException ignored) {
                    dur = 1.0;
                }
                if(!Double.isFinite(dur)||dur<=0||dur>4096)dur=1.0;
            }
            String[] chordParts = pitchPart.split("\\+");
            for (String p : chordParts) {
                int midi = parseNoteToken(p, isDrum);
                if (midi >= 0) {
                    if (!isDrum && scaleOwner != null && scaleOwner.scaleType > 0) {
                        midi = scaleOwner.snapMidiToScale(midi);
                    }
                    layer.notes.add(new NoteEvent(cursor, dur, midi, defaultVelocity));
                }
            }
            cursor += dur;
        }
        layer.sortNotes();
        return cursor;
    }

    // ---- JSON Persistence ----

    public JSONObject toJson() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schema", 4);
        root.put("uid",uid);root.put("den",denominator);
        root.put("loopA",loopA);root.put("loopB",loopB);
        root.put("reverb",reverb);root.put("delay",delay);
        JSONArray tm=new JSONArray();
        for(Map.Entry<Integer,Integer> e:tempos.entrySet())tm.put(new JSONArray().put(e.getKey()).put(e.getValue()));
        root.put("tempos",tm);
        root.put("name", name);
        root.put("bpm", bpm);
        root.put("beatsPerBar", beatsPerBar);
        root.put("scaleRoot", scaleRoot);
        root.put("scaleType", scaleType);

        JSONArray secArr = new JSONArray();
        for (SongSection s : sections) {
            JSONObject so = new JSONObject();
            so.put("bar", s.startBar);
            so.put("label", s.label);
            secArr.put(so);
        }
        root.put("sections", secArr);

        JSONArray arr = new JSONArray();
        for (Layer l : layers) {
            JSONObject lo = new JSONObject();
            lo.put("name", l.name);
            lo.put("builtInInstrument", l.builtInInstrument);
            lo.put("sfPath", l.sfPath);
            lo.put("soundPack", l.soundPackId);
            lo.put("legatoPath",l.legatoPath);
            lo.put("pizzPath",l.pizzPath);
            lo.put("sfBank", l.sfBank);
            lo.put("sfPreset", l.sfPreset);
            lo.put("sfDisplayName", l.sfDisplayName);
            lo.put("sfPath2", l.sfPath2);
            lo.put("sfBank2", l.sfBank2);
            lo.put("sfPreset2", l.sfPreset2);
            lo.put("sfDisplayName2", l.sfDisplayName2);
            lo.put("sfLayer2Mix", l.sfLayer2Mix);
            if (l.sfArtPizzPreset >= 0) {
                lo.put("sfArtPizzBank", l.sfArtPizzBank);
                lo.put("sfArtPizzPreset", l.sfArtPizzPreset);
                lo.put("sfArtPizzName", l.sfArtPizzName);
            }
            if (l.sfArtLegatoPreset >= 0) {
                lo.put("sfArtLegatoBank", l.sfArtLegatoBank);
                lo.put("sfArtLegatoPreset", l.sfArtLegatoPreset);
                lo.put("sfArtLegatoName", l.sfArtLegatoName);
            }
            lo.put("volume", l.volume);
            lo.put("pan", l.pan);
            lo.put("muted", l.muted);
            lo.put("solo", l.solo);
            lo.put("transpose", l.transpose);
            JSONArray fx=new JSONArray(),auto=new JSONArray();
            for(int val:l.fx)fx.put(val);
            lo.put("fx",fx);
            for(Map.Entry<Integer,int[]> e:l.automation.entrySet()){
                JSONArray line=new JSONArray().put(e.getKey());
                for(int val:e.getValue())line.put(val);
                auto.put(line);
            }
            lo.put("auto",auto);
            JSONArray na = new JSONArray();
            for (NoteEvent n : l.notes) {
                JSONObject no = new JSONObject();
                no.put("s", n.startBeat);
                no.put("d", n.durationBeats);
                no.put("m", n.midi);
                no.put("v", n.velocity);
                if(n.art!=0)no.put("art",n.art);
                if(n.vibrato!=0)no.put("vib",n.vibrato);
                if(n.tremolo!=0)no.put("trem",n.tremolo);
                if(n.rate!=6)no.put("rate",n.rate);
                if(n.bendShape!=0)no.put("bs",n.bendShape);
                if(n.slideFromPrev)no.put("sl",true);
                if(n.sfTechPreset>=0){no.put("techPath",n.techPath);no.put("sfb",n.sfTechBank);no.put("sfp",n.sfTechPreset);no.put("sfn",n.sfTechName);}
                if(!n.audio.isEmpty()){no.put("audio",n.audio);no.put("trim",n.trim);}
                if (Math.abs(n.bendSemis) > 0.001) no.put("b", n.bendSemis);
                na.put(no);
            }
            lo.put("notes", na);
            arr.put(lo);
        }
        root.put("layers", arr);
        return root;
    }

    public static ArrangementProject fromJson(JSONObject root) {
        ArrangementProject p = new ArrangementProject();
        p.name = root.optString("name", "Bản phối");
        p.bpm = Math.max(30, Math.min(240, root.optInt("bpm", 110)));
        p.beatsPerBar = Math.max(2, Math.min(12, root.optInt("beatsPerBar", 4)));
        p.scaleRoot = Math.max(0, Math.min(11, root.optInt("scaleRoot", 0)));
        p.scaleType = Math.max(0, Math.min(SCALE_NAMES.length - 1, root.optInt("scaleType", 0)));

        String id=root.optString("uid","");
        if(id.matches("[a-f0-9-]{36}"))p.uid=id;
        p.denominator=root.optInt("den",p.beatsPerBar==6?8:4)==8?8:4;
        p.loopA=root.optInt("loopA",-1);p.loopB=root.optInt("loopB",-1);
        p.reverb=(float)root.optDouble("reverb",.12);p.delay=(float)root.optDouble("delay",0);
        JSONArray tm=root.optJSONArray("tempos");
        if(tm!=null)for(int k=0;k<tm.length();k++){
            JSONArray row=tm.optJSONArray(k);
            if(row!=null)p.tempos.put(Math.max(0,row.optInt(0,0)),clamp(row.optInt(1,110),30,240));
        }
        JSONArray secArr = root.optJSONArray("sections");
        if (secArr != null) {
            for (int i = 0; i < secArr.length(); i++) {
                JSONObject so = secArr.optJSONObject(i);
                if (so != null) p.sections.add(new SongSection(so.optInt("bar", 0), so.optString("label", "")));
            }
        }

        JSONArray arr = root.optJSONArray("layers");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject lo = arr.optJSONObject(i);
                if (lo == null) continue;
                Layer l = new Layer(lo.optString("name", "Lớp " + (i + 1)),
                        lo.optInt("builtInInstrument", NativeAudioEngine.INST_GRAND_PIANO));
                l.sfPath = lo.optString("sfPath", "");
                l.soundPackId=lo.optString("soundPack","");
                l.legatoPath=lo.optString("legatoPath","");
                l.pizzPath=lo.optString("pizzPath","");
                l.sfBank = lo.optInt("sfBank", 0);
                l.sfPreset = lo.optInt("sfPreset", 0);
                l.sfDisplayName = lo.optString("sfDisplayName", "");
                l.sfPath2 = lo.optString("sfPath2", "");
                l.sfBank2 = lo.optInt("sfBank2", 0);
                l.sfPreset2 = lo.optInt("sfPreset2", 0);
                l.sfDisplayName2 = lo.optString("sfDisplayName2", "");
                l.sfLayer2Mix = (float) lo.optDouble("sfLayer2Mix", 0.5);
                l.sfArtPizzBank = lo.optInt("sfArtPizzBank", -1);
                l.sfArtPizzPreset = lo.optInt("sfArtPizzPreset", -1);
                l.sfArtPizzName = lo.optString("sfArtPizzName", "");
                l.sfArtLegatoBank = lo.optInt("sfArtLegatoBank", -1);
                l.sfArtLegatoPreset = lo.optInt("sfArtLegatoPreset", -1);
                l.sfArtLegatoName = lo.optString("sfArtLegatoName", "");
                l.volume = (float) lo.optDouble("volume", 1.0);
                l.pan = (float) lo.optDouble("pan", 0.0);
                l.muted = lo.optBoolean("muted", false);
                l.solo = lo.optBoolean("solo", false);
                l.transpose = lo.optInt("transpose", 0);
                JSONArray fx=lo.optJSONArray("fx"),auto=lo.optJSONArray("auto");
                if(fx!=null)for(int k=0;k<l.fx.length;k++)l.fx[k]=clamp(fx.optInt(k,0),k<3?-12:0,k<3?12:100);
                if(auto!=null)for(int k=0;k<auto.length();k++){
                    JSONArray line=auto.optJSONArray(k);
                    if(line!=null)l.automation.put(line.optInt(0,0),new int[]{line.optInt(1,100),line.optInt(2,0),line.optInt(3,100)});
                }
                JSONArray na = lo.optJSONArray("notes");
                if (na != null) {
                    for (int j = 0; j < na.length(); j++) {
                        JSONObject no = na.optJSONObject(j);
                        if (no == null) continue;
                        l.notes.add(new NoteEvent(
                                no.optDouble("s", 0.0),
                                no.optDouble("d", 1.0),
                                no.optInt("m", 60),
                                no.optInt("v", 100),
                                no.optDouble("b", 0.0)));
                        NoteEvent n=l.notes.get(l.notes.size()-1);
                        n.art=clamp(no.optInt("art",0),0,ART.length-1);
                        n.vibrato=clamp(no.optInt("vib",0),0,100);n.tremolo=clamp(no.optInt("trem",0),0,100);
                        n.rate=clamp(no.optInt("rate",6),1,18);
                        n.bendShape=clamp(no.optInt("bs",0),0,3);
                        n.slideFromPrev=no.optBoolean("sl",false);
                        n.techPath=no.optString("techPath","");n.sfTechBank=no.optInt("sfb",-1);
                        n.sfTechPreset=no.optInt("sfp",-1);
                        n.sfTechName=no.optString("sfn","");
                        n.audio=no.optString("audio","");n.trim=Math.max(0,no.optDouble("trim",0));
                    }
                }
                l.sortNotes();
                p.layers.add(l);
            }
        }
        if (p.layers.isEmpty()) return createDefault();
        return p;
    }

    public void saveToFile(File file) throws IOException {
        try {
            File tmp=new File(file.getPath()+".new");
            byte[] data = toJson().toString(2).getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
                out.write(data);
            }
            if(!tmp.renameTo(file))throw new IOException("Không thể thay tệp dự án");
        } catch (JSONException e) {
            throw new IOException("Lỗi ghi tệp dự án.", e);
        }
    }

    public static ArrangementProject loadFromFile(File file) throws IOException {
        try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(file));
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) baos.write(buf, 0, n);
            return fromJson(new JSONObject(baos.toString("UTF-8")));
        } catch (JSONException e) {
            throw new IOException("Tệp dự án không đúng định dạng.", e);
        }
    }

    // ---- Standard MIDI (.mid) Import (SMF Type 0 & 1, splits by Track/Channel) ----

    public static ArrangementProject importMidi(InputStream in, String title) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) baos.write(buf, 0, n);
        byte[] data = baos.toByteArray();
        if (data.length < 14 || data[0] != 'M' || data[1] != 'T' || data[2] != 'h' || data[3] != 'd') {
            throw new IOException("Tệp không phải định dạng MIDI chuẩn (.mid).");
        }
        int headerLen = readIntBE(data, 4);
        if(headerLen<6||headerLen>data.length-8)throw new IOException("Đầu tệp MIDI không hợp lệ");
        int numTracks = readShortBE(data, 10);
        int division = readShortBE(data, 12);
        int tpq = (division > 0 && (division & 0x8000) == 0) ? division : 480;

        ArrangementProject proj = new ArrangementProject();
        proj.name = (title == null || title.trim().isEmpty()) ? "MIDI Nhập" : title.replaceAll("(?i)\\.midi?$", "");
        proj.bpm = 120;
        proj.beatsPerBar = 4;

        int pos = 8 + headerLen;
        for (int t = 0; t < numTracks && pos + 8 <= data.length; t++) {
            if (data[pos] != 'M' || data[pos + 1] != 'T' || data[pos + 2] != 'r' || data[pos + 3] != 'k') {
                break;
            }
            int trkLen = readIntBE(data, pos + 4);
            int trkStart = pos + 8;
            if(trkLen<0||trkLen>data.length-trkStart)throw new IOException("Độ dài rãnh MIDI không hợp lệ");
            int trkEnd = Math.min(data.length, trkStart + trkLen);
            pos = trkEnd;

            String trackName = "Lớp MIDI " + (proj.layers.size() + 1);
            Map<Integer, Layer> chLayers = new HashMap<>();
            boolean[] pedal=new boolean[16];
            Map<Integer, int[]> activeNotes = new HashMap<>(); // key=(ch<<8)|midi -> {tick, vel}

            int p = trkStart;
            int absTick = 0;
            int runningStatus = 0;
            while (p < trkEnd) {
                int[] vl = readVarLen(data, p, trkEnd);
                absTick += vl[0];
                p = vl[1];
                if (p >= trkEnd) break;

                int status = data[p] & 0xFF;
                if (status < 0x80) {
                    status = runningStatus;
                } else {
                    p++;
                    if (status < 0xF0) runningStatus = status;
                }

                if (status == 0xFF) {
                    if (p >= trkEnd) break;
                    int metaType = data[p++] & 0xFF;
                    int[] mvl = readVarLen(data, p, trkEnd);
                    int mLen = mvl[0];
                    p = mvl[1];
                    if (metaType == 0x03 && mLen > 0 && p + mLen <= trkEnd) {
                        String tn = new String(data, p, mLen, StandardCharsets.UTF_8).trim();
                        if (!tn.isEmpty()) trackName = tn;
                    } else if (metaType == 0x51 && mLen == 3 && p + 3 <= trkEnd) {
                        int mpq = ((data[p] & 0xFF) << 16) | ((data[p + 1] & 0xFF) << 8) | (data[p + 2] & 0xFF);
                        if(mpq>0){
                            int speed=clamp(Math.round(60000000f/mpq),30,240);
                            if(absTick==0)proj.bpm=speed;else proj.tempos.put((int)Math.round(absTick*proj.quarter()/tpq/proj.beatsPerBar),speed);
                        }
                    } else if (metaType == 0x58 && mLen >= 2 && p + 2 <= trkEnd) {
                        proj.denominator=data[p+1]==3?8:4;
                        proj.beatsPerBar = Math.max(2, Math.min(12, data[p] & 0xFF));
                    }
                    p += mLen;
                } else if (status == 0xF0 || status == 0xF7) {
                    int[] svl = readVarLen(data, p, trkEnd);
                    p = svl[1] + svl[0];
                } else {
                    int type = status & 0xF0;
                    int ch = status & 0x0F;
                    if (type == 0xC0 || type == 0xD0) {
                        if (p >= trkEnd) break;
                        int d1 = data[p++] & 0xFF;
                        if (type == 0xC0) {
                            Layer l = getOrCreateMidiLayer(chLayers, ch, trackName);
                            l.builtInInstrument = gmProgramToBuiltIn(ch, d1);
                        }
                    } else {
                        if (p + 1 >= trkEnd) break;
                        int d1 = data[p++] & 0xFF;
                        int d2 = data[p++] & 0xFF;
                        if(type==0xb0 && d1==64){
                            pedal[ch]=d2>=64;
                            if(!pedal[ch])for(Integer key:new ArrayList<>(activeNotes.keySet())){
                                if((key>>8)==ch&&activeNotes.get(key)[2]==1)
                                    proj.finishNote(getOrCreateMidiLayer(chLayers,ch,trackName),activeNotes.remove(key),key&127,absTick,tpq);
                            }
                        }else if(type==0xe0){
                            double bend=((d2<<7)+d1-8192)/4096.;
                            for(Map.Entry<Integer,int[]> e:activeNotes.entrySet())if((e.getKey()>>8)==ch&&Math.abs(bend*100)>Math.abs(e.getValue()[3]))e.getValue()[3]=(int)Math.round(100*bend);
                        }else if (type == 0x90 && d2 > 0) {
                            getOrCreateMidiLayer(chLayers, ch, trackName);
                            int[] prior=activeNotes.put((ch << 8) | d1,new int[]{absTick,d2,0,0});
                            if(prior!=null)proj.finishNote(chLayers.get(ch),prior,d1,absTick,tpq);
                        } else if (type == 0x80 || (type == 0x90 && d2 == 0)) {
                            int key = (ch << 8) | d1;
                            int[] on=activeNotes.get(key);
                            if(on!=null){
                                if(pedal[ch])on[2]=1;
                                else proj.finishNote(chLayers.get(ch),activeNotes.remove(key),d1,absTick,tpq);
                            }
                        }
                    }
                }
            }
            for(Map.Entry<Integer,int[]> e:activeNotes.entrySet())proj.finishNote(chLayers.get(e.getKey()>>8),e.getValue(),e.getKey()&127,absTick,tpq);
            for (Layer l : chLayers.values()) {
                if (!l.notes.isEmpty()) {
                    l.sortNotes();
                    proj.layers.add(l);
                }
            }
        }
        if (proj.layers.isEmpty()) {
            throw new IOException("Không tìm thấy nốt nhạc nào trong tệp MIDI.");
        }
        return proj;
    }

    private void finishNote(Layer l,int[] on,int m,int tick,int tpq){
        double factor=quarter()/tpq;
        l.notes.add(new NoteEvent(on[0]*factor,Math.max(.0625,(tick-on[0])*factor),m,on[1],on[3]*.01));
    }
    private static Layer getOrCreateMidiLayer(Map<Integer, Layer> map, int ch, String trackName) {
        Layer l = map.get(ch);
        if (l == null) {
            int inst = (ch == 9) ? NativeAudioEngine.INST_DRUM_KIT : NativeAudioEngine.INST_GRAND_PIANO;
            String label = (ch == 9) ? (trackName + " (Trống)") : trackName;
            l = new Layer(label, inst);
            map.put(ch, l);
        }
        return l;
    }

    private static int gmProgramToBuiltIn(int ch, int prog) {
        if (ch == 9) return NativeAudioEngine.INST_DRUM_KIT;
        if (prog >= 4 && prog <= 15) return NativeAudioEngine.INST_ELECTRIC_PIANO;
        if (prog >= 24 && prog <= 31) return NativeAudioEngine.INST_ACOUSTIC_GUITAR;
        if (prog >= 32 && prog <= 39) return NativeAudioEngine.INST_WARM_BASS;
        if ((prog >= 40 && prog <= 55) || (prog >= 88 && prog <= 95)) return NativeAudioEngine.INST_STRINGS_PAD;
        return NativeAudioEngine.INST_GRAND_PIANO;
    }

    private static int readIntBE(byte[] d, int off) {
        return ((d[off] & 0xFF) << 24) | ((d[off + 1] & 0xFF) << 16)
                | ((d[off + 2] & 0xFF) << 8) | (d[off + 3] & 0xFF);
    }

    private static int readShortBE(byte[] d, int off) {
        return ((d[off] & 0xFF) << 8) | (d[off + 1] & 0xFF);
    }

    private static int[] readVarLen(byte[] d, int off, int limit) {
        int val = 0;
        int p = off;
        for (int i = 0; i < 4 && p < limit; i++) {
            int b = d[p++] & 0xFF;
            val = (val << 7) | (b & 0x7F);
            if ((b & 0x80) == 0) break;
        }
        return new int[]{val, p};
    }

    // ---- Standard MIDI Type-1 Multi-Track Export ----

    public void exportMidi(File file) throws IOException {
        final int tpq = 480; final int ticks=480*4/denominator;
        List<byte[]> tracks = new ArrayList<>();

        ByteArrayOutputStream meta = new ByteArrayOutputStream();
        int mpq = Math.round(60_000_000f / Math.max(30, bpm));
        writeVarLen(meta, 0);
        meta.write(0xFF); meta.write(0x51); meta.write(0x03);
        meta.write((mpq >> 16) & 0xFF); meta.write((mpq >> 8) & 0xFF); meta.write(mpq & 0xFF);
        writeVarLen(meta, 0);
        meta.write(0xFF); meta.write(0x58); meta.write(0x04);
        meta.write(beatsPerBar & 0xFF); meta.write(denominator==8?3:2); meta.write(denominator==8&&beatsPerBar==6?36:24); meta.write(8);
        int previous=0;
        for(Map.Entry<Integer,Integer> e:tempos.entrySet()){
            int at=e.getKey()*beatsPerBar*ticks;
            writeVarLen(meta,at-previous);previous=at;
            int us=60000000/e.getValue();
            meta.write(255);meta.write(81);meta.write(3);meta.write(us>>16);meta.write(us>>8);meta.write(us);
        }
        writeVarLen(meta,0);
        meta.write(0xFF); meta.write(0x2F); meta.write(0x00);
        tracks.add(meta.toByteArray());

        int nextChan = 0;
        for (Layer l : layers) {
            if (!isLayerAudible(l) || l.notes.isEmpty()) continue;
            boolean isDrum=l.drum();
            int ch;
            if (isDrum) ch = 9;
            else {
                if (nextChan % 16 == 9) nextChan++;
                ch = nextChan % 16;
                nextChan++;
            }

            List<int[]> evs = new ArrayList<>();
            for (NoteEvent n : l.notes) {
                int midi = isDrum ? n.midi : Math.max(0, Math.min(127, n.midi + l.transpose));
                int onTick = Math.max(0, (int) Math.round(n.startBeat * ticks));
                int offTick = Math.max(onTick + 1, (int) Math.round((n.startBeat + n.length()) * ticks));
                if(!n.audio.isEmpty())continue;
                evs.add(new int[]{onTick, 0x90 | ch, midi, n.force()});
                if(!isDrum && n.bendSemis!=0){
                    for(int k=0;k<16;k++){
                        int bend=clamp(8192+(int)(4096*n.bendSemis*k/15),0,16383);
                        evs.add(new int[]{onTick+(offTick-onTick)*k/16,224|ch,bend&127,bend>>7});
                    }
                    evs.add(new int[]{offTick,224|ch,0,64});
                }
                evs.add(new int[]{offTick, 0x80 | ch, midi, 0});
            }
            Collections.sort(evs, new Comparator<int[]>() {
                @Override public int compare(int[] a, int[] b) {
                    int c = Integer.compare(a[0], b[0]);
                    return c != 0 ? c : Integer.compare(a[1], b[1]);
                }
            });

            ByteArrayOutputStream trk = new ByteArrayOutputStream();
            byte[] nameBytes = l.name.getBytes(StandardCharsets.UTF_8);
            writeVarLen(trk, 0);
            trk.write(0xFF); trk.write(0x03); writeVarLen(trk, nameBytes.length); trk.write(nameBytes);
            if (!isDrum) {
                int prog = l.hasSoundFont() ? (l.sfPreset & 0x7F) : builtInToGmProgram(l.builtInInstrument);
                writeVarLen(trk, 0);
                trk.write(0xC0 | ch); trk.write(prog);
            }
            int lastTick = 0;
            for (int[] e : evs) {
                writeVarLen(trk, Math.max(0, e[0] - lastTick));
                trk.write(e[1]); trk.write(e[2]); trk.write(e[3]);
                lastTick = e[0];
            }
            writeVarLen(trk, 0);
            trk.write(0xFF); trk.write(0x2F); trk.write(0x00);
            tracks.add(trk.toByteArray());
        }

        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
            out.write(new byte[]{'M', 'T', 'h', 'd'});
            writeIntBE(out, 6);
            writeShortBE(out, 1);
            writeShortBE(out, tracks.size());
            writeShortBE(out, tpq);
            for (byte[] trk : tracks) {
                out.write(new byte[]{'M', 'T', 'r', 'k'});
                writeIntBE(out, trk.length);
                out.write(trk);
            }
        }
    }

    private static int builtInToGmProgram(int inst) {
        if(inst>=6&&inst<=16)return new int[]{73,110,107,40,105,24,0,38,80,96,122}[inst-6];
        switch (inst) {
            case NativeAudioEngine.INST_ELECTRIC_PIANO: return 4;
            case NativeAudioEngine.INST_ACOUSTIC_GUITAR: return 24;
            case NativeAudioEngine.INST_STRINGS_PAD: return 48;
            case NativeAudioEngine.INST_WARM_BASS: return 33;
            default: return 0;
        }
    }

    private static void writeVarLen(OutputStream out, int value) throws IOException {
        int buffer = value & 0x7F;
        while ((value >>= 7) > 0) {
            buffer <<= 8;
            buffer |= ((value & 0x7F) | 0x80);
        }
        while (true) {
            out.write(buffer & 0xFF);
            if ((buffer & 0x80) != 0) buffer >>= 8;
            else break;
        }
    }

    private static void writeIntBE(OutputStream out, int v) throws IOException {
        out.write((v >> 24) & 0xFF); out.write((v >> 16) & 0xFF);
        out.write((v >> 8) & 0xFF); out.write(v & 0xFF);
    }

    private static void writeShortBE(OutputStream out, int v) throws IOException {
        out.write((v >> 8) & 0xFF); out.write(v & 0xFF);
    }
}
