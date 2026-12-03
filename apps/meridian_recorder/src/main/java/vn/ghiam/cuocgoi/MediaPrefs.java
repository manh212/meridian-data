package vn.ghiam.cuocgoi;

import android.content.*;
import android.media.*;
import android.os.Build;

final class MediaPrefs {
    static String scope(String kind){return "video".equals(kind)?"video":"call".equals(kind)?"call":"audio";}
    static int countdown(Context c,String kind){return Math.max(0,Math.min(10,c.getSharedPreferences("recorder",0).getInt(scope(kind)+"_countdown",0)));}
    static long limit(Context c,String kind){int minutes=c.getSharedPreferences("recorder",0).getInt(scope(kind)+"_limit",0);return Math.max(0,minutes)*60000L;}
    static boolean encoder(String mime){try{for(MediaCodecInfo info:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos())if(info.isEncoder())for(String type:info.getSupportedTypes())if(type.equalsIgnoreCase(mime))return true;}catch(Exception ignored){}return false;}
    static int audioSource(Context c){SharedPreferences p=c.getSharedPreferences("recorder",0);return p.getInt("audio_source_type",p.getBoolean("audio_internal",false)?1:0);}
    static int videoMode(Context c){SharedPreferences p=c.getSharedPreferences("recorder",0);return p.getInt("video_mode",p.contains("video_screen")?(p.getBoolean("video_screen",false)?0:1):0);}
    static String videoName(Context c){return new String[]{"quay màn hình","quay video","quay màn hình kèm camera"}[Math.max(0,Math.min(2,videoMode(c)))];}
    static int videoAudio(Context c){SharedPreferences p=c.getSharedPreferences("recorder",0);return p.getInt("video_audio_type",p.getBoolean("video_mic",true)?1:0);}
    static String extension(Context c,boolean video){SharedPreferences p=c.getSharedPreferences("recorder",0);String ext=p.getString(video?"video_container":"audio_format",video?"mp4":"wav");return video?("webm".equals(ext)&&Build.VERSION.SDK_INT>=29?"webm":"3gp".equals(ext)&&Build.VERSION.SDK_INT>=26?"3gp":"mp4"):("m4a".equals(ext)?"m4a":"wav");}
}
