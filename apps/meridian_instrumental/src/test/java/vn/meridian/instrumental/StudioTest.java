package vn.meridian.instrumental;

import java.io.File;
import java.io.FileInputStream;
import javax.sound.midi.*;
import vn.meridian.instrumental.ArrangementProject.*;

public final class StudioTest {
    static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void midi(File file) throws Exception {
        ArrangementProject p=ArrangementProject.createDefault();
        p.bpm=30;
        p.beatsPerBar=6;
        p.denominator=8;
        Layer d=p.layers.get(3);
        d.notes.add(new NoteEvent(0,1,36,100));
        d.sfPath=file.getAbsolutePath();
        d.sfBank=128;
        p.exportMidi(file);
        boolean meter=false,speed=false,drums=false;
        for (Track tr:MidiSystem.getSequence(file).getTracks()) {
            for(int i=0;i<tr.size();i++) {
                MidiMessage m=tr.get(i).getMessage();
                if(m instanceof MetaMessage) {
                    MetaMessage meta=(MetaMessage)m;
                    byte[] b=meta.getData();
                    if(meta.getType()==88) meter=b[0]==6 && b[1]==3;
                    if(meta.getType()==81) speed=((b[0]&255)*65536+(b[1]&255)*256+(b[2]&255))==2000000;
                } else if(m instanceof ShortMessage && ((ShortMessage)m).getCommand()==144) {
                    drums=((ShortMessage)m).getChannel()==9;
                }
            }
        }
        check(meter && speed && drums,"MIDI 6/8, 30 BPM, channel 10");
        try(FileInputStream in=new FileInputStream(file)) {
            ArrangementProject imported=ArrangementProject.importMidi(in,"Test");
            check(imported.bpm==30 && "6/8".equals(imported.meter()),"MIDI import");
        }
        check("Móc đơn".equals(p.rhythm(1)) && "Móc kép".equals(p.rhythm(.5)),"6/8 durations");
    }

    static void editing(File file) throws Exception {
        ArrangementProject p=ArrangementProject.createDefault();
        Layer src=p.layers.get(0), dst=p.layers.get(1);
        NoteEvent n=new NoteEvent(3.5,1,60,90);
        n.art=2;n.vibrato=35;n.tremolo=48;n.rate=7;
        src.notes.add(n);
        src.fx[4]=36;
        src.automation.put(2,new int[]{93,-12,84});
        p.loopA=1;p.loopB=3;p.tempos.put(2,145);
        dst.notes.add(new NoteEvent(4.5,1,67,100));
        ArrangementProject.pasteBarRange(dst,ArrangementProject.copyBarRange(src,0,0,4),0,4,true);
        check(p.notesInBar(dst,1).size()==1 && dst.notes.size()==2,"paste past boundary");
        check(dst.notes.get(0).vibrato==35 && dst.notes.get(0)!=n,"independent copied expression");
        ArrangementProject.pasteBarRange(dst,ArrangementProject.copyBarRange(src,0,1,4),0,4,true);
        check(dst.notes.size()==1,"trailing empty bar");
        UndoHistory history=new UndoHistory();
        history.pushSnapshot(p);
        n.midi=61;
        ArrangementProject before=history.undo(p);
        check(before.layers.get(0).notes.get(0).midi==60,"undo");
        check(history.redo(before).layers.get(0).notes.get(0).midi==61,"redo");
        p.saveToFile(file);
        ArrangementProject q=ArrangementProject.loadFromFile(file);
        NoteEvent copy=q.layers.get(0).notes.get(0);
        check(copy.length()==1.75 && copy.art==2 && copy.rate==7 && copy.vibrato==35 && copy.tremolo==48,"expression");
        check(q.layers.get(0).fx[4]==36 && q.layers.get(0).automation.get(2)[1]==-12,"mix");
        check(p.uid.equals(q.uid) && q.loopA==1 && q.loopB==3 && q.tempos.get(2)==145,"project state");
        check(Math.abs(q.beatAt(q.seconds(13.25))-13.25)<.00001,"tempo map");
        q.snapshot().layers.clear();
        check(!q.layers.isEmpty(),"snapshot");
    }

    static void shelfTest() throws Exception {
        check(SoundShelf.fold("Ghi-ta thùng").equals("guitar thung"),"Vietnamese search");
        check(SoundShelf.identify("Rhodes EP").equals("Piano điện"),"electric piano");
        check(SoundShelf.identify("Steel String Guitar").equals("Guitar thùng"),"steel guitar");
        check(SoundShelf.identify("Mystery").equals(SoundShelf.MIXED),"unknown bank");
        int[] notes={0,4,25,29,41,42};
        String[] expected={"Piano cơ","Piano điện","Guitar thùng","Guitar điện","Viola","Cello"};
        for(int i=0;i<notes.length;i++){
            SoundFontBank.Preset p=new SoundFontBank.Preset("Bank",notes[i],0,0,1);
            check(SoundShelf.family(SoundShelf.MIXED,p,true).equals(expected[i]),"GM program "+notes[i]);
        }
        SoundShelf shelf=new SoundShelf();
        for(int i=1;i<=5;i++){
            SoundShelf.Pack pack=new SoundShelf.Pack("Piano điện","id"+i,"EP "+i);
            File file=new File("pack"+i,"004.sf3");
            for(int n=0;n<3;n++)pack.tones.add(new SoundShelf.Tone(file,
                    new SoundFontBank.Preset("Tone "+n,n,0,0,1),pack.key,pack.label));
            shelf.add(pack);
        }
        ArrangementProject project=ArrangementProject.createDefault();
        Layer layer=project.layers.get(0);
        SoundShelf.Pack fifth=shelf.groups.get("Piano điện").get(4);
        layer.sfPath=fifth.tones.get(2).path;layer.sfPreset=2;layer.soundPackId=fifth.key;
        check(shelf.current(layer)==fifth,"pack five");
        check(fifth.step(layer,1).program==0 && fifth.step(layer,1).path.equals(layer.sfPath),"within pack");
        check(shelf.adjacent(fifth,1).key.equals("id1") && shelf.adjacent(fifth,-1).key.equals("id4"),"between packs");
        check(shelf.current(project.snapshot().layers.get(0))==fifth,"preserve selection");
        layer.soundPackId="";
        check(shelf.current(layer)==fifth,"legacy project restore by path");
        SoundShelf.Pack alias=new SoundShelf.Pack("Piano điện","alias","Other");
        alias.tones.add(fifth.tones.get(2));shelf.add(alias);layer.soundPackId="alias";
        check(shelf.current(layer)==alias,"distinct IDs with shared audio");
        File asset=new File("apps/meridian_instrumental/src/main/assets/soundfont_catalog.json");
        if(!asset.isFile())asset=new File("src/main/assets/soundfont_catalog.json");
        if(asset.isFile()){
            org.json.JSONObject root=new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(asset.toPath()),"UTF-8"));
            org.json.JSONArray items=root.getJSONArray("items"),families=root.getJSONArray("categories");
            java.util.Set<String> keys=new java.util.HashSet<>(),groups=new java.util.HashSet<>();
            for(int i=0;i<families.length();i++)groups.add(families.getJSONObject(i).getString("id"));
            for(int i=0;i<items.length();i++){
                org.json.JSONObject row=items.getJSONObject(i);
                check(groups.contains(row.getString("group")),"orphan catalog item");
                check(keys.add(row.getString("cat")+"|"+row.getString("id")),"duplicate key");
                if(row.has("regions"))check(row.getJSONArray("regions").length()==115,"VCSL regions");
            }
            check(keys.size()>=4065 && groups.size()>=126,"missing groups");
        }
    }

    public static void main(String[] args) throws Exception {
        shelfTest();
        File f=File.createTempFile("studio-test-",".mid");
        try {
            midi(f);
            editing(f);
            File duplicate=File.createTempFile("studio-duplicate-",".sf2");
            try {
                java.nio.file.Files.write(f.toPath(),new byte[]{1,2,3});
                java.nio.file.Files.write(duplicate.toPath(),new byte[]{1,3,2});
                java.util.List<File> files=java.util.Arrays.asList(f,duplicate);
                check(SoundFontLibrary.existingCopy(f,files)==null,"same size, different data");
                java.nio.file.Files.write(duplicate.toPath(),new byte[]{1,2,3});
                check(duplicate.equals(SoundFontLibrary.existingCopy(f,files)),"identical data");
            } finally {duplicate.delete();}
        } finally { f.delete(); }
        for(int i=0;i<24;i++) {
            Layer l=new Layer("test",0);
            ArrangementPatterns.generateChordAndBass("C Am F G",i,0,i==8?6:i==9?3:4,l,new Layer("bass",4),true,true);
            check(!l.notes.isEmpty(),"style "+i);
        }
        check(SoundFontCatalog.listRepositories().size()>=11,"catalog");
        check(SoundFontCatalog.curatedHighQuality().size()>=28,"curated");
        System.out.println("Studio tests passed");
    }
}
