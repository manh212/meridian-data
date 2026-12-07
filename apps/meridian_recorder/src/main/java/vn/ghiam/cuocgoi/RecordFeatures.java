package vn.ghiam.cuocgoi;

import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import android.content.*;import android.hardware.*;import android.os.SystemClock;
/** Service-owned behavior, shared by inline controls, notifications and automatic call sessions. */
final class RecordFeatures implements SensorEventListener {
 private final Context c;private final SensorManager sensors;private final RecordFeedback feedback;private final QuietMode quiet;private final Runnable stop;private final ShakeGate gate=new ShakeGate();private final BackTapGate taps=new BackTapGate();private final ScreenLight light;private boolean screenVideo,dimmedBeforeVideo;private boolean watching,active,session;private int appliedMode=-1,level;private String kind="";private long armedAt;
 RecordFeatures(Context context,Runnable action){c=context;stop=action;light=new ScreenLight(c);sensors=(SensorManager)c.getSystemService(Context.SENSOR_SERVICE);feedback=new RecordFeedback(c);quiet=new QuietMode(c);}
 void screen(boolean value){screenVideo=value;}
 void started(String value){session=true;kind=value;feedback.start(value);sync(true,value);}
 void pause(boolean paused){if(session&&active==paused)feedback.event(paused?1:2);sync(!paused,kind);}
 void stopped(){boolean hadSession=session;session=false;sync(false,kind);if(hadSession)feedback.event(3);kind="";}
 void sync(boolean running,String value){kind=value;active=running;android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);boolean eligible=running&&("audio".equals(value)||"video".equals(value));int mode=eligible&&p.getBoolean("record_quiet_enabled",false)?p.getInt("record_quiet_mode",0):-1;if(mode!=appliedMode){quiet.restore();if(mode>=0)quiet.apply(mode);appliedMode=mode;}if(mode>=0&&!quiet.pending()&&QuietMode.allowed(c))quiet.apply(mode);if(!eligible)quiet.restore();if(eligible&&"video".equals(value)&&screenVideo&&p.getBoolean("screen_brightness",false)){if(!dimmedBeforeVideo&&RecorderHostBridge.isDimScreenEnabled(c)){dimmedBeforeVideo=true;RecorderHostBridge.setDimScreenEnabled(c,false);}light.apply();}else{light.restore();if(dimmedBeforeVideo){dimmedBeforeVideo=false;RecorderHostBridge.setDimScreenEnabled(c,true);}}boolean watch=eligible&&(p.getBoolean("shake_stop",false)||p.getBoolean("back_tap_stop",false));int selected=p.getInt("shake_level",3);if(watching&&(!watch||selected!=level)){sensors.unregisterListener(this);watching=false;}if(watch&&!watching){Sensor sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);if(sensor!=null){gate.reset();taps.reset();armedAt=SystemClock.elapsedRealtime();watching=sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME);level=selected;}}}
 public void onSensorChanged(SensorEvent e){if(!watching||!active||RecorderHostBridge.isScreenReaderPaused()||SystemClock.elapsedRealtime()-armedAt<800)return;long now=SystemClock.elapsedRealtime();android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);float g=(float)Math.sqrt(e.values[0]*e.values[0]+e.values[1]*e.values[1]+e.values[2]*e.values[2])/SensorManager.GRAVITY_EARTH;boolean tapped=p.getBoolean("back_tap_stop",false)&&taps.sample(e.values[2],now,p.getInt("back_tap_level",3));boolean shaken=p.getBoolean("shake_stop",false)&&gate.sample(g,now,level);if(tapped||shaken){DebugJournal.event(tapped?"backtap.stop":"shake.stop","sensor=true");armedAt=now;stop.run();}}
 public void onAccuracyChanged(Sensor s,int accuracy){}
 void close(){sync(false,"");feedback.close();}
 boolean watching(){return watching;}
}
