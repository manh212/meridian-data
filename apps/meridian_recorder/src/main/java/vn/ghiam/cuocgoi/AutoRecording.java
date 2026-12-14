package vn.ghiam.cuocgoi;
import android.Manifest;import android.content.*;import android.content.pm.PackageManager;import android.os.Build;import android.provider.Settings;
final class AutoRecording {
 static boolean accessibility(Context c){return MeridianCallMonitor.isConnected();}
 static boolean ready(Context c){return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED&&RecordService.notificationsAllowed(c)&&accessibility(c);}
 static void initialize(Context c){if(!ReaderAccess.enabled(c))return;if(!PermissionSetupActivity.completed(c))return;android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);if(!p.getBoolean("auto_initialized16",false)&&ready(c)){p.edit().putBoolean("auto_initialized16",true).apply();DailySchedule.manual(c,true);DailySchedule.reconcile(c,true);}}
 static void user(Context c,boolean value){c.getSharedPreferences("recorder",0).edit().putBoolean("auto_initialized16",true).apply();DailySchedule.manual(c,value);}
 // The host call monitor is independent of the recording service. Restore its
 // policy, not an idle foreground service, when Meridian resumes or reconnects.
 static void restore(Context c){
  if (!ReaderAccess.enabled(c)) return;
  initialize(c);
  DailySchedule.reconcile(c,false);
  if (!RecordService.running) RecordService.armed=DailySchedule.requested(c);
 }
}
