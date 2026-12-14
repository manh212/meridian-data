package vn.ghiam.cuocgoi;
import android.content.*;import android.os.Build;
public final class ScheduleReceiver extends BroadcastReceiver {
 public void onReceive(Context c,Intent i){if(!ReaderAccess.enabled(c)){DailySchedule.schedule(c);return;}DailySchedule.reconcile(c,!"schedule_tick".equals(i.getAction()));AutoRecording.initialize(c);if(!RecordService.running){RecordService.armed=DailySchedule.requested(c);return;}try{Intent request=new Intent(c,RecordService.class).setAction("schedule");if(Build.VERSION.SDK_INT>=26)c.startForegroundService(request);else c.startService(request);}catch(Exception e){DebugJournal.failure("schedule_service",e);}}
}
