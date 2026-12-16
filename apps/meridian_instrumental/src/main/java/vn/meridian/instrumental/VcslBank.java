package vn.meridian.instrumental;

import java.io.*;
import java.net.HttpURLConnection;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;

/** Convert the pinned VCSL Dan Tranh regions on device. Store only one installed bank. */
final class VcslBank {
    static boolean verify(File file, String hash) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(("blob " + file.length() + "\0").getBytes(StandardCharsets.US_ASCII));
            byte[] buf = new byte[65536];
            int n;
            while ((n=in.read(buf))>0) md.update(buf,0,n);
            StringBuilder hex = new StringBuilder();
            for (byte b:md.digest()) hex.append(Integer.toHexString(256+(b&255)).substring(1));
            return hash.equals(hex.toString());
        } catch (NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    static void check(AtomicBoolean stop) throws IOException {
        if (Thread.currentThread().isInterrupted() || (stop!=null && stop.get()))
            throw new InterruptedIOException("Đã hủy");
    }

    static List<File> install(SoundFontCatalog.Item item, File dir, AtomicBoolean stop,
                              SoundFontDownloader.Listener progress) throws IOException {
        File tmp = File.createTempFile("vcsl-", ".part", dir);
        List<File> samples = new ArrayList<>();
        try {
            long done=0;
            for (int i=0;i<item.regions.length();i++) {
                check(stop);
                JSONArray r=item.regions.optJSONArray(i);
                String hash=r.optString(2);
                File f=new File(dir,"vcsl-"+hash+".part");
                if (!f.isFile() || !verify(f,hash)) {
                    HttpURLConnection con=SoundFontDownloader.openWithRedirects(
                            item.downloadUrl + r.optString(0).replace(" ","%20"),0);
                    try (InputStream in=con.getInputStream(); OutputStream out=new FileOutputStream(f)) {
                        int n,total=0;
                        byte[] buf=new byte[65536];
                        while ((n=in.read(buf))>0) {
                            check(stop);
                            if ((total+=n)>r.optInt(1)) throw new IOException("Mẫu quá dài");
                            out.write(buf,0,n);
                        }
                    } finally {con.disconnect();}
                    if (!verify(f,hash)) { f.delete();throw new IOException("Mẫu lỗi: "+r.optString(0)); }
                }
                samples.add(f);
                done+=f.length();
                if (progress!=null) progress.onProgress(done,item.sizeBytes,"Mẫu "+(i+1)+"/"+item.regions.length());
            }
            build(tmp,item.regions,samples,stop);
            SoundFontDownloader.validate(tmp);
            check(stop);
            File dest=SharedFiles.reserve(dir,"VCSL Dan Tranh.sf2");
            if (!tmp.renameTo(dest)) {dest.delete();throw new IOException("Không lưu được đàn tranh");}
            for(File f:samples) f.delete();
            return Collections.singletonList(dest);
        } finally {tmp.delete();}
    }

    private static final class Writer extends RandomAccessFile {
        Writer(File f) throws IOException {super(f,"rw");setLength(0);}
        void word(int n) throws IOException {writeShort(Short.reverseBytes((short)n));}
        void num(int n) throws IOException {writeInt(Integer.reverseBytes(n));}
        void name(String s) throws IOException {write(Arrays.copyOf(s.getBytes(StandardCharsets.US_ASCII),20));}
        long begin(String tag) throws IOException {writeBytes(tag);num(0);return getFilePointer();}
        void end(long start) throws IOException {
            long at=getFilePointer(); seek(start-4);num((int)(at-start));seek(at);
            if ((at&1)!=0) write(0);
        }
        void gen(int id,int value) throws IOException {word(id);word(value);}
    }

    static void build(File out, JSONArray regions, List<File> samples, AtomicBoolean stop) throws IOException {
        int count=samples.size(), pos=0;
        int[] starts=new int[count],ends=new int[count];
        ArrayList<String> titles=new ArrayList<>();
        ArrayList<Integer> bounds=new ArrayList<>();
        try(Writer w=new Writer(out)){
            long riff=w.begin("RIFF");w.writeBytes("sfbk");
            long list=w.begin("LIST");w.writeBytes("INFO");
            long c=w.begin("ifil");w.word(2);w.word(1);w.end(c);
            c=w.begin("isng");w.writeBytes("EMU8000\0");w.end(c);
            c=w.begin("INAM");w.name("VCSL Dan Tranh");w.end(c);
            c=w.begin("IENG");w.name("Versilian Studios");w.end(c);
            c=w.begin("ICOP");w.name("CC0-1.0");w.end(c);w.end(list);
            list=w.begin("LIST");w.writeBytes("sdta");c=w.begin("smpl");
            for(int i=0;i<count;i++){
                check(stop);
                JSONArray region=regions.optJSONArray(i);
                String title="Dan Tranh "+region.optString(0).split("/")[0];
                if(titles.isEmpty()||!titles.get(titles.size()-1).equals(title)){
                    titles.add(title);bounds.add(i);
                }
                File file=samples.get(i);
                byte[] raw=new byte[(int)file.length()];
                try(DataInputStream in=new DataInputStream(new FileInputStream(file))){in.readFully(raw);}
                ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                int start=0,len=0;
                boolean pcm=false;
                for(int at=12;at<=raw.length-8;){
                    int n=b.getInt(at+4);
                    if(n<0||n>raw.length-at-8)break;
                    String chunk=new String(raw,at,4,StandardCharsets.US_ASCII);
                    if("fmt ".equals(chunk)&&n>=16)
                        pcm=b.getShort(at+8)==1&&b.getShort(at+10)==1&&b.getInt(at+12)==44100&&b.getShort(at+22)==24;
                    if("data".equals(chunk)){start=at+8;len=n;break;}
                    at+=8+n+(n&1);
                }
                int offset=region.optInt(8),frames=len/3-offset;
                if(!pcm||frames<2)throw new IOException("Mẫu WAV không phù hợp: "+region.optString(0));
                byte[] pcm16=new byte[2*(frames+46)];
                double gain=Math.pow(10,(region.optDouble(9,0)-1.5)/20)/256; // 1.5 dB headroom across all 115 regions
                for(int k=0,j=start+offset*3;k<frames;k++,j+=3){
                    int signed=(raw[j]&255)|((raw[j+1]&255)<<8)|(raw[j+2]<<16);
                    int x=(int)Math.max(-32768,Math.min(32767,Math.round(signed*gain)));
                    pcm16[2*k]=(byte)x;pcm16[2*k+1]=(byte)(x>>8);
                }
                w.write(pcm16);
                starts[i]=pos;ends[i]=pos+frames;pos+=frames+46;
            }
            w.end(c);w.end(list);
            int size=titles.size();bounds.add(count);
            list=w.begin("LIST");w.writeBytes("pdta");
            c=w.begin("phdr");
            for(int i=0;i<=size;i++){
                w.name(i==size?"EOP":titles.get(i));w.word(i);w.word(0);w.word(i);w.write(new byte[12]);
            }
            w.end(c);c=w.begin("pbag");for(int i=0;i<=size;i++)w.gen(i,0);w.end(c);
            c=w.begin("pmod");w.write(new byte[10]);w.end(c);
            c=w.begin("pgen");for(int i=0;i<size;i++)w.gen(41,i);w.num(0);w.end(c);
            c=w.begin("inst");
            for(int i=0;i<=size;i++){w.name(i==size?"EOI":titles.get(i));w.word(bounds.get(i));}
            w.end(c);c=w.begin("ibag");for(int i=0;i<=count;i++)w.gen(i*5,0);w.end(c);
            c=w.begin("imod");w.write(new byte[10]);w.end(c);
            c=w.begin("igen");
            for(int i=0;i<count;i++){
                JSONArray r=regions.optJSONArray(i);
                w.gen(43,r.optInt(4)|(r.optInt(5)<<8));w.gen(44,r.optInt(6)|(r.optInt(7)<<8));
                w.gen(34,-9559);w.gen(38,-2084);w.gen(53,i);
            }
            w.num(0);w.end(c);c=w.begin("shdr");
            for(int i=0;i<count;i++){
                w.name("VCSL "+i);w.num(starts[i]);w.num(ends[i]);w.num(starts[i]+8);w.num(ends[i]-8);
                w.num(44100);w.write(regions.optJSONArray(i).optInt(3));w.write(0);w.word(0);w.word(1);
            }
            w.name("EOS");w.write(new byte[26]);w.end(c);w.end(list);w.end(riff);
        }
    }
}
