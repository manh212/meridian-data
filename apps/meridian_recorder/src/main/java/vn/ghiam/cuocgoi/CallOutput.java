package vn.ghiam.cuocgoi;
import android.content.Context;
final class CallOutput {
    static String format(Context c){return AudioExportPolicy.format(c.getSharedPreferences("recorder",0).getString("call_format","m4a"));}
    static int bitrate(Context c){return AudioExportPolicy.bitrate(c.getSharedPreferences("recorder",0).getInt("call_bitrate",96))*1000;}
    private CallOutput(){}
}
