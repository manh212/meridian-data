package vn.ghiam.cuocgoi;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.util.zip.*;

public final class RecordingStore {
    public final File dir;
    public RecordingStore(Context c) { dir=new File(c.getFilesDir(),"recordings");if(!dir.isDirectory())dir.mkdirs(); }
    public static boolean validId(String id){return id!=null && id.matches("[a-f0-9-]{36}");}
    public File audio(String id){if(!validId(id))throw new IllegalArgumentException("Sai mã bản ghi");return new File(dir,id+".wav");}
    public File video(String id){if(!validId(id))throw new IllegalArgumentException("Sai mã bản ghi");return new File(dir,id+".mp4");}
    public File file(String id,String extension){if(!validId(id)||!java.util.Arrays.asList("wav","m4a","mp4","webm","3gp").contains(extension))throw new IllegalArgumentException("Sai định dạng tệp");return new File(dir,id+"."+extension);}
    public File media(String id){if(!validId(id))throw new IllegalArgumentException("Sai mã bản ghi");File vault=new File(dir,id+".vault");if(vault.isFile())return vault;for(String extension:new String[]{"mp4","webm","3gp","m4a","wav"}){File file=file(id,extension);if(file.isFile())return file;}return audio(id);}
    public String mime(String id){String ext=extension(id);return ext.equals("mp4")?"video/mp4":ext.equals("webm")?"video/webm":ext.equals("3gp")?"video/3gpp":ext.equals("m4a")?"audio/mp4":"audio/wav";}
    public String extension(String id){File f=media(id);if(f.getName().endsWith(".vault"))try{String ext=read(id).optString("extension","wav");return Arrays.asList("wav","m4a","mp4","webm","3gp").contains(ext)?ext:"wav";}catch(Exception e){return "wav";}String name=f.getName();return name.substring(name.lastIndexOf('.')+1);}
    public static String kind(JSONObject row){return row.optString("kind","call");}
    public File meta(String id){if(!validId(id))throw new IllegalArgumentException("Sai mã bản ghi");return new File(dir,id+".json");}
    public synchronized void save(JSONObject row) throws Exception {
        String id=row.getString("id");File temporary=new File(dir,id+".json.tmp");
        try(FileOutputStream out=new FileOutputStream(temporary)){out.write(row.toString().getBytes("UTF-8"));out.getFD().sync();}
        if(!temporary.renameTo(meta(id)))throw new IOException("Không lưu được thông tin bản ghi");
    }
    public JSONObject read(String id) throws Exception {try(InputStream in=new FileInputStream(meta(id))){return new JSONObject(text(in,65536));}}
    public List<JSONObject> list(){
        List<JSONObject> rows=new ArrayList<>();File[] files=dir.listFiles();if(files==null)return rows;
        for(File file:files)if(file.getName().endsWith(".json")){String id=file.getName().replace(".json","");try{if(validId(id)&&media(id).isFile())rows.add(read(id));}catch(Exception ignored){}}
        Collections.sort(rows,(a,b)->Long.compare(b.optLong("created"),a.optLong("created")));return rows;
    }
    public void recover(){
        if(RecordService.recording || RecordService.starting)return;
        File[] files=dir.listFiles();if(files==null)return;
        for(File part:files)if(part.getName().matches("[a-f0-9-]{36}\\.(mp4|webm|3gp|m4a)\\.part"))try{
            String id=part.getName().substring(0,36);String extension=part.getName().substring(37,part.getName().length()-5);if(!validId(id))continue;
            if(validVideo(part)&&part.renameTo(file(id,extension))){JSONObject row=read(id);android.media.MediaMetadataRetriever r=new android.media.MediaMetadataRetriever();try{r.setDataSource(file(id,extension).getAbsolutePath());save(row.put("interrupted",true).put("duration",Long.parseLong(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION))));}finally{r.release();}}
            else{part.delete();meta(id).delete();}
        }catch(Exception ignored){}
        for(File part:files)if(part.getName().endsWith(".wav.part"))try{
            String id=part.getName().replace(".wav.part","");if(!validId(id))continue;
            if(WavFile.recover(part,AudioInputs.RATE)&&part.renameTo(audio(id))){
                JSONObject row=meta(id).isFile()?read(id):new JSONObject().put("id",id).put("created",part.lastModified()).put("title","Bản ghi được khôi phục");
                save(row.put("interrupted",true).put("duration",Math.max(0,(audio(id).length()-44)*1000/(WavEdits.inspect(audio(id)).rate*2L))));
            }else if(part.length()<=44)part.delete();
        }catch(Exception ignored){}
    }
    public void delete(String id){new File(dir,id+".vault").delete();FileVault.lock(id);for(String extension:new String[]{"wav","m4a","mp4","webm","3gp"})file(id,extension).delete();meta(id).delete();}
    static boolean validVideo(File file){android.media.MediaMetadataRetriever r=new android.media.MediaMetadataRetriever();try{r.setDataSource(file.getAbsolutePath());return Long.parseLong(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION))>0;}catch(Exception e){return false;}finally{try{r.release();}catch(Exception ignored){}}}
    public static String text(InputStream in,int limit)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>limit)throw new IOException("Dữ liệu quá lớn");out.write(b,0,n);}return out.toString("UTF-8");}
    public static void copy(InputStream in,OutputStream out)throws IOException{byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
    public void backup(OutputStream stream)throws Exception{backupSelected(stream,null);}
    public void backupSelected(OutputStream stream,java.util.Set<String> selected)throws Exception{
        try(ZipOutputStream zip=new ZipOutputStream(stream)){zip.setLevel(1);
            for(JSONObject row:list()){String id=row.getString("id");if(selected!=null&&!selected.contains(id))continue;for(File file:new File[]{media(id),meta(id)}){zip.putNextEntry(new ZipEntry(file.getName()));try(InputStream in=new FileInputStream(file)){copy(in,zip);}zip.closeEntry();}}
        }
    }
    public int restore(InputStream stream)throws Exception{
        File stage=new File(dir,"import-"+UUID.randomUUID());if(!stage.mkdirs())throw new IOException("Không tạo được vùng nhập");
        long bytes=0,allowance=Math.max(0,dir.getUsableSpace()-30L*1024*1024);int entries=0,count=0;
        try{
            try(ZipInputStream zip=new ZipInputStream(stream)){ZipEntry e;byte[] b=new byte[16384];while((e=zip.getNextEntry())!=null){
                if(++entries>100000)throw new IOException("Quá nhiều tệp trong bản sao lưu");
                String name=e.getName();if(!name.matches("[a-f0-9-]{36}\\.(wav|m4a|mp4|webm|3gp|vault|json)"))throw new IOException("Tên tệp sao lưu không hợp lệ");
                try(OutputStream out=new FileOutputStream(new File(stage,name))){int n;while((n=zip.read(b))!=-1){bytes+=n;if(bytes>allowance || dir.getUsableSpace()<15*1024*1024)throw new IOException("Bản sao lưu quá lớn hoặc hết chỗ trống");out.write(b,0,n);}}
                zip.closeEntry();
            }}
            File[] files=stage.listFiles();if(files==null)return 0;
            for(File file:files)if(!file.getName().endsWith(".json")){
                boolean vault=file.getName().endsWith(".vault"),wav=file.getName().endsWith(".wav");String extension=file.getName().substring(37);String old=file.getName().substring(0,36);File info=new File(stage,old+".json");if(!info.isFile() || (vault?!FileVault.validEnvelope(file):wav?!WavFile.recover(file,AudioInputs.RATE):!validVideo(file)))continue;
                JSONObject row;try(InputStream in=new FileInputStream(info)){row=new JSONObject(text(in,65536));}
                String id=UUID.randomUUID().toString();if(!file.renameTo(vault?new File(dir,id+".vault"):file(id,extension)))throw new IOException("Không nhập được audio");
                save(row.put("id",id));info.delete();count++;
            }return count;
        }finally{File[] files=stage.listFiles();if(files!=null)for(File file:files)file.delete();stage.delete();}
    }
}
