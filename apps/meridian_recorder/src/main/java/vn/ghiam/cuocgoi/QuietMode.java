package vn.ghiam.cuocgoi;
import android.app.NotificationManager;import android.content.*;import android.media.AudioManager;import android.os.Build;
/** Persists rollback before changing phone modes; restores only values still owned by this session. */
final class QuietMode {
 private final Context c;private final SharedPreferences state;private final AudioManager audio;private final NotificationManager notifications;
 QuietMode(Context context){c=context;state=c.getSharedPreferences("mode_rollback",0);audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);notifications=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);}
 static boolean allowed(Context c){return ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted();}
 static void recover(Context c){new QuietMode(c).restore();}
 void apply(int mode){if(state.getBoolean("owned",false))return;if(!allowed(c)){DebugJournal.event("quiet.denied","");return;}int oldRing=audio.getRingerMode(),oldFilter=notifications.getCurrentInterruptionFilter();int ring=mode==0?AudioManager.RINGER_MODE_VIBRATE:mode==1?AudioManager.RINGER_MODE_SILENT:oldRing;
  if(!state.edit().putBoolean("owned",true).putInt("mode",mode).putInt("old_ring",oldRing).putInt("old_filter",oldFilter).putInt("expected_ring",ring).putInt("expected_filter",mode==2?NotificationManager.INTERRUPTION_FILTER_NONE:oldFilter).commit())return;
  try{if(mode==2)notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE);else audio.setRingerMode(ring);DebugJournal.event("quiet.apply","mode="+mode);}catch(Exception e){DebugJournal.failure("quiet_apply",e);restore();}
 }
 void restore(){if(!state.getBoolean("owned",false))return;try{if(!allowed(c)){DebugJournal.event("quiet.restore_pending","policy access revoked");return;}int mode=state.getInt("mode",0),oldRing=state.getInt("old_ring",2),oldFilter=state.getInt("old_filter",NotificationManager.INTERRUPTION_FILTER_ALL);int currentFilter=notifications.getCurrentInterruptionFilter(),currentRing=audio.getRingerMode();boolean owns=mode==2?(currentFilter==NotificationManager.INTERRUPTION_FILTER_NONE||currentFilter==oldFilter):(currentRing==state.getInt("expected_ring",oldRing)||currentRing==oldRing);
  // Restore Zen first: applying an interruption filter can also change the ringer mode.
  if(Build.VERSION.SDK_INT>=35){notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);if(owns)audio.setRingerMode(oldRing);notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);}
  else if(owns){notifications.setInterruptionFilter(oldFilter);audio.setRingerMode(oldRing);}
  state.edit().clear().commit();DebugJournal.event("quiet.restored","");
 }catch(Exception e){DebugJournal.failure("quiet_restore",e);}}
 boolean pending(){return state.getBoolean("owned",false);}
}
