package vn.meridian.instrumental;

import java.io.File;
import java.util.*;
import java.text.Normalizer;

/** Immutable after publication. A pack key always identifies one download, even for archives. */
final class SoundShelf {
    static final String MIXED="Gói tổng hợp";
    static final class Tone {
        final String path,name,packKey,packLabel;
        final int bank,program;
        Tone(File f, SoundFontBank.Preset preset, String packKey, String packLabel) {
            path=f.getAbsolutePath();name=preset.name;bank=preset.bank;program=preset.preset;
            this.packKey=packKey;this.packLabel=packLabel;
        }
        boolean matches(ArrangementProject.Layer l) {
            return path.equals(l.sfPath)&&bank==l.sfBank&&program==l.sfPreset;
        }
    }
    static final class Pack {
        final String family,key;
        String label;
        final List<Tone> tones=new ArrayList<>();
        Pack(String family,String key,String label){this.family=family;this.key=key;this.label=label;}
        int position(ArrangementProject.Layer l) {
            for(int i=0;i<tones.size();i++) if(tones.get(i).matches(l)) return i;
            return -1;
        }
        Tone step(ArrangementProject.Layer l,int direction) {
            int i=position(l);
            return tones.get(i<0?0:(i+direction+tones.size())%tones.size());
        }
    }
    final Map<String,List<Pack>> groups=new LinkedHashMap<>();
    final Map<String,List<Pack>> byPath=new HashMap<>();
    final List<Pack> packs=new ArrayList<>();
    int unreadable;
    static String fold(String s){
        return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}+","")
                .toLowerCase(Locale.ROOT).replace('đ','d').replaceAll("[^a-z0-9]+"," ").trim()
                .replace("ghi ta","guitar").replace("ghita","guitar");
    }
    static String identify(String name){
        String s=fold(name);
        if(s.matches(".*(rhodes|rodes fluid|wurli|electric grand|e piano|epiano|electric piano|piano dien|fm piano|tine piano|dx7 ep).*"))return "Piano điện";
        if(s.matches(".*(piano co|grand piano|acoustic piano|upright|steinway|fazioli|salamander|concert grand).*"))return "Piano cơ";
        if(s.matches(".*(steel string|nylon|guitar thung|acoustic guit|classical guit|acoustic gtr).*"))return "Guitar thùng";
        if(s.matches(".*(guitar dien|electric guit|distort.*guit|electric gtr|clean guit|jazz guit|overdrive.*guit).*"))return "Guitar điện";
        if(s.contains("dan tranh"))return "Đàn tranh";
        if(s.contains("guzheng"))return "Guzheng";
        if(s.contains("violin"))return "Violin";
        if(s.contains("cello"))return "Cello";
        if(s.contains("flute"))return "Flute";
        if(s.contains("clarinet"))return "Clarinet";
        return MIXED;
    }
    static String family(String hint,SoundFontBank.Preset p,boolean gm){
        if (p.bank==128) return "Bộ trống";
        if (gm && p.bank<120 && p.preset<128) return GmFamilies.NAMES[p.preset];
        if (!MIXED.equals(hint)) return hint;
        return identify(p.name);
    }
    static SoundShelf load(Map<String,List<File>> downloaded, List<SoundFontCatalog.Item> catalog) {
        SoundShelf out=new SoundShelf();
        Map<String,SoundFontCatalog.Item> meta=new HashMap<>();
        for(SoundFontCatalog.Item item:catalog){
            meta.put(item.key(),item);
            if(item.id.startsWith("mar_docs/"))
                meta.put("marmooo_hq|"+item.id.substring(9),item);
        }
        for(Map.Entry<String,List<File>> e:downloaded.entrySet()){
            if(Thread.currentThread().isInterrupted())break;
            String id=e.getKey();
            SoundFontCatalog.Item item=meta.get(id);
            String name=item==null?e.getValue().get(0).getName():item.name;
            String hint=item==null?identify(name):item.family;
            Map<String,Pack> split=new LinkedHashMap<>();
            for(File f:e.getValue()){
                try(SoundFontBank bank=new SoundFontBank(f)){
                    List<SoundFontBank.Preset> presets=bank.getPresets();
                    Set<Integer> base=new HashSet<>();
                    for(SoundFontBank.Preset p:presets)if(p.bank==0 && p.preset<128)base.add(p.preset);
                    boolean gm=base.size()>=120;
                    if(presets.isEmpty())out.unreadable++;
                    for(SoundFontBank.Preset p:presets){
                        String family=family(hint,p,gm);
                        Pack pack=split.get(family);
                        if(pack==null){pack=new Pack(family,id,name);split.put(family,pack);}
                        pack.tones.add(new Tone(f,p,id,name));
                    }
                } catch(Exception failure){out.unreadable++;}
            }
            for(Pack pack:split.values())out.add(pack);
        }
        for(List<Pack> group:out.groups.values()){
            Collections.sort(group,(x,y)->x.label.compareToIgnoreCase(y.label));
            Map<String,Integer> counts=new HashMap<>();
            for(Pack pack:group){
                String k=fold(pack.label);Integer n=counts.get(k);
                counts.put(k,n==null?1:n+1);
                if(n!=null)pack.label+=" · "+(n+1);
            }
        }
        return out;
    }
    void add(Pack pack){
        packs.add(pack);
        List<Pack> list=groups.get(pack.family);
        if(list==null){list=new ArrayList<>();groups.put(pack.family,list);}
        list.add(pack);
        for(Tone tone:pack.tones){
            List<Pack> paths=byPath.get(tone.path);
            if(paths==null){paths=new ArrayList<>();byPath.put(tone.path,paths);}
            if(!paths.contains(pack))paths.add(pack);
        }
    }
    Pack current(ArrangementProject.Layer l){
        List<Pack> list=byPath.get(l.sfPath);
        Pack found=null;
        if(list!=null)for(Pack p:list)if(p.position(l)>=0){
            if(p.key.equals(l.soundPackId))return p;
            if(found==null)found=p;
        }
        return found;
    }
    Pack adjacent(Pack selected,int delta){
        List<Pack> list=groups.get(selected.family);
        return list.get((list.indexOf(selected)+delta+list.size())%list.size());
    }
    List<Tone> tonesInFamily(String family){
        List<Tone> all=new ArrayList<>();
        List<Pack> list=groups.get(family);
        if(list!=null)for(Pack p:list)all.addAll(p.tones);
        return all;
    }
    int familyPosition(String family,ArrangementProject.Layer l){
        List<Tone> all=tonesInFamily(family);
        for(int i=0;i<all.size();i++)if(all.get(i).matches(l))return i;
        return 0;
    }
    Tone stepInFamily(String family,ArrangementProject.Layer l,int delta){
        List<Tone> all=tonesInFamily(family);
        if(all.isEmpty())return null;
        int cur=-1;
        for(int i=0;i<all.size();i++)if(all.get(i).matches(l)){cur=i;break;}
        int next=cur<0?0:(cur+delta+all.size())%all.size();
        return all.get(next);
    }
}
