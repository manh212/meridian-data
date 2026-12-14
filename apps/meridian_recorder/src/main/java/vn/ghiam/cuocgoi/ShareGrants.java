package vn.ghiam.cuocgoi;
import android.content.*;import android.net.Uri;import java.io.*;import java.util.*;
final class ShareGrants {
 private static final Map<String,Grant> grants=new HashMap<>();private static final class Grant{File file;String mime,name;long until;Grant(File f,String m,String n){file=f;mime=m;name=n;until=android.os.SystemClock.elapsedRealtime()+600000;}}
 // Only a finished private copy receives a ten-minute, in-memory, read-only grant.
 static Uri create(Context c,String id)throws Exception {
    RecordingStore store = new RecordingStore(c);
    File source = FileVault.playable(c,id);
    org.json.JSONObject row = store.read(id);
    String original = store.extension(id);
    String extension = "call".equals(RecordingStore.kind(row)) && ("wav".equals(original) || "m4a".equals(original))
            ? CallOutput.format(c) : original;
    String token = UUID.randomUUID().toString();
    File output = new File(c.getCacheDir(), "share-" + token + "." + extension);
    File decoded = new File(c.getCacheDir(), "share-" + token + "-pcm.wav");
    boolean done = false;
    try {
        if (extension.equals(original)) {
            copy(source, output);
        } else {
            File pcm = null;
            if ("wav".equals(original)) {
                try { PcmWave.info(source); pcm = source; } catch (IOException ignored) {}
            }
            if (pcm == null) {
                PcmWave wave = EditAudioCodec.decode(source, decoded);
                if (wave == null) throw new IOException("Không có dữ liệu âm thanh");
                pcm = wave.file;
            }
            if ("m4a".equals(extension)) EditAudioCodec.encode(pcm, output, "audio/mp4a-latm", CallOutput.bitrate(c));
            else copy(pcm, output);
            if (!RecordingStore.validVideo(output)) throw new IOException("Chuyển đổi chưa hoàn tất");
        }
        if (output.length() == 0) throw new IOException("Tệp trống");
        String mime = original.equals(extension) ? store.mime(id) : AudioExportPolicy.mime(extension);
        String name = CallNames.filename(row.optString("title","Bản ghi"), extension);
        Uri result = Uri.parse("content://" + c.getPackageName() + ".recorder.files/grant/" + token);
        synchronized (ShareGrants.class) {
            cleanup();
            grants.put(token, new Grant(output,mime,name));
        }
        done = true;
        return result;
    } finally {
        decoded.delete();
        if (!done) output.delete();
    }
 }
 private static void copy(File source,File output)throws IOException {
    try(InputStream in=new FileInputStream(source);OutputStream out=new FileOutputStream(output)){
        RecordingStore.copy(in,out);
    }
 }
 static synchronized void discard(Uri uri) {
    if (uri == null) return;
    Grant grant = grants.remove(uri.getLastPathSegment());
    if (grant != null) grant.file.delete();
 }
 private static void cleanup(){Iterator<Grant> i=grants.values().iterator();while(i.hasNext()){Grant g=i.next();if(android.os.SystemClock.elapsedRealtime()>g.until){g.file.delete();i.remove();}}}
 static synchronized File file(Context c,Uri uri)throws IOException{cleanup();if(uri.getPathSegments().size()==2&&uri.getPathSegments().get(0).equals("grant")){Grant g=grants.get(uri.getLastPathSegment());if(g!=null)return g.file;throw new FileNotFoundException("Quyền chia sẻ đã hết hạn");}String id=uri.getLastPathSegment();if(!RecordingStore.validId(id)||FileVault.protectedFile(c,id))throw new FileNotFoundException("Tệp đang khóa");return new RecordingStore(c).media(id);}
 static synchronized String name(Context c,Uri uri){Grant g=grants.get(uri.getLastPathSegment());if(g!=null)return g.name;return "Bản ghi";}
 static synchronized String mime(Context c,Uri u){Grant g=grants.get(u.getLastPathSegment());return g!=null?g.mime:RecordingStore.validId(u.getLastPathSegment())?new RecordingStore(c).mime(u.getLastPathSegment()):"application/octet-stream";}
}
