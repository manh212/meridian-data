package vn.ghiam.cuocgoi;

import com.google.android.accessibility.talkback.R;
import android.content.*;import android.content.pm.*;import android.os.*;import android.graphics.drawable.Icon;import java.util.*;
/** Standard launcher shortcuts; only published when Recorder itself has a dedicated LAUNCHER icon so they never leak onto Meridian Phone or TalkBack. */
final class LauncherShortcuts {
 private static final List<String> RECORDER_SHORTCUT_IDS=Arrays.asList("audio","screen","camera","combined","files","pause","stop");
 private static String installed="";private static long attempted;private static boolean retry;
 private static boolean hasOwnLauncherIcon(Context c){
  try{
   Intent q=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(new ComponentName(c,MainActivity.class));
   List<ResolveInfo> res=c.getPackageManager().queryIntentActivities(q,0);
   return res!=null&&!res.isEmpty();
  }catch(Exception e){return false;}
 }
 static void update(Context c){
  if(Build.VERSION.SDK_INT<25)return;
  try{
   ShortcutManager m=c.getSystemService(ShortcutManager.class);
   if(m==null)return;
   if(!hasOwnLauncherIcon(c)){
    m.removeDynamicShortcuts(RECORDER_SHORTCUT_IDS);
    installed="";
    return;
   }
  }catch(Exception ignored){return;}
  String state=RecordService.starting?"waiting":RecordService.recording?(RecordService.paused?"paused":"recording"):"idle";
  if(state.equals(installed))return;
  long elapsed=SystemClock.elapsedRealtime()-attempted;
  if(elapsed<2000){if(!retry){retry=true;Context app=c.getApplicationContext();new Handler(Looper.getMainLooper()).postDelayed(()->{retry=false;update(app);},2000-elapsed);}return;}
  attempted=SystemClock.elapsedRealtime();
  try{
   ShortcutManager m=c.getSystemService(ShortcutManager.class);
   if(m==null)return;
   List<ShortcutInfo> list=new ArrayList<>();
   if(RecordService.recording){add(c,list,"pause",RecordService.paused?"Tiếp tục ghi":"Tạm dừng ghi","shortcut_pause");add(c,list,"stop","Dừng hoàn toàn","shortcut_stop");}
   else if(RecordService.starting)add(c,list,"stop","Hủy đếm ngược","shortcut_stop");
   else{add(c,list,"audio","Bắt đầu ghi âm","record_choice_0");add(c,list,"screen","Quay màn hình","record_choice_1");add(c,list,"camera","Quay video","record_choice_2");add(c,list,"combined","Quay video và màn hình","record_choice_3");}
   add(c,list,"files","Quản lý tệp tin","shortcut_files");
   int max=m.getMaxShortcutCountPerActivity();
   if(list.size()>max)list=new ArrayList<>(list.subList(0,max));
   if(m.setDynamicShortcuts(list))installed=state;
  }catch(Exception e){DebugJournal.failure("launcher_shortcuts",e);}
 }
 @android.annotation.TargetApi(25) private static void add(Context c,List<ShortcutInfo> list,String id,String title,String action){Intent intent=new Intent(c,action.startsWith("record_choice_")?QuickRecordActivity.class:MainActivity.class).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);list.add(new ShortcutInfo.Builder(c,id).setShortLabel(title).setLongLabel(title).setActivity(new ComponentName(c,MainActivity.class)).setIcon(Icon.createWithResource(c,R.drawable.ic_record)).setIntent(intent).setRank(list.size()).build());}
}
