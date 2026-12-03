package vn.ghiam.cuocgoi;
import android.content.*;import android.provider.Settings;
/** Device brightness rollback; never changes another accessibility service's screen curtain. */
final class ScreenLight {
 private final Context c;ScreenLight(Context context){c=context;}
 static boolean allowed(Context c){return Settings.System.canWrite(c);}
 void apply(){if(!allowed(c))return;android.content.SharedPreferences p=c.getSharedPreferences("screen_light",0);if(p.getBoolean("pending",false))return;try{int brightness=Settings.System.getInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128),mode=Settings.System.getInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS_MODE,0);if(!p.edit().putInt("brightness",brightness).putInt("mode",mode).putBoolean("pending",true).commit())return;if(!Settings.System.putInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS_MODE,0)||!Settings.System.putInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128))restore();}catch(Exception e){DebugJournal.failure("brightness_apply",e);restore();}}
 void restore(){android.content.SharedPreferences p=c.getSharedPreferences("screen_light",0);if(!p.getBoolean("pending",false)||!allowed(c))return;try{int now=Settings.System.getInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128),mode=Settings.System.getInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS_MODE,0);if(mode==0&&(now==128||now==p.getInt("brightness",128))){if(!Settings.System.putInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,p.getInt("brightness",128))||!Settings.System.putInt(c.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS_MODE,p.getInt("mode",0)))return;}p.edit().clear().apply();}catch(Exception e){DebugJournal.failure("brightness_restore",e);}}
 static void recover(Context c){new ScreenLight(c).restore();}
}
