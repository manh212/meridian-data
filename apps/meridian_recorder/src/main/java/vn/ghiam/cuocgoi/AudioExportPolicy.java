package vn.ghiam.cuocgoi;

import java.util.List;

/** Output suffix, actual codec container and share MIME must always agree. */
final class AudioExportPolicy {
    static String format(String value){return "wav".equals(value)?"wav":"m4a";}
    static String mime(String extension){return "wav".equals(extension)?"audio/wav":"audio/mp4";}
    static int bitrate(int kbps){return kbps==64||kbps==96||kbps==128||kbps==192?kbps:96;}
    static String commonMime(List<String> types){if(types.isEmpty())return "*/*";String first=types.get(0);boolean same=true,audio=true,video=true;for(String type:types){same&=first.equals(type);audio&=type.startsWith("audio/");video&=type.startsWith("video/");}return same?first:audio?"audio/*":video?"video/*":"*/*";}
    private AudioExportPolicy(){}
}
