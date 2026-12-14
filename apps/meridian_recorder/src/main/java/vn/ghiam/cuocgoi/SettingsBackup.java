package vn.ghiam.cuocgoi;
import android.content.*;import org.json.*;import java.io.*;import java.util.*;
/** Typed settings only. Session state, global PIN material, bridge secrets and permission flags are never exported. */
final class SettingsBackup {
 private static final Set<String> INTERNAL=new HashSet<>(Arrays.asList("pin_hash","pin_salt","adb_token","adb_until","pending_review","review_kind","schedule_boundary","permissions_seen","debug_enabled","controls_active","layout14","layout15","auto_initialized16"));
 private static final Map<String,Class<?>> TYPES=new HashMap<>();static {
  TYPES.put("source",String.class);
  TYPES.put("audio_format",String.class);
  TYPES.put("call_format",String.class);
  TYPES.put("call_bitrate",Integer.class);
  TYPES.put(CallDirectionPolicy.KEY,Integer.class);
  TYPES.put("video_container",String.class);
  TYPES.put("video_encoder",String.class);
  TYPES.put("video_ratio",String.class);
  TYPES.put("caller_rules",String.class);
  TYPES.put("recorder_label",String.class);
  TYPES.put("custom_apps",Set.class);
  TYPES.put("playback_speed",Float.class);
  TYPES.put("auto_requested",Boolean.class);
  TYPES.put("audio_internal",Boolean.class);
  TYPES.put("audio_noise",Boolean.class);
  TYPES.put("audio_agc",Boolean.class);
  TYPES.put("video_noise",Boolean.class);
  TYPES.put("video_agc",Boolean.class);
  TYPES.put("video_mic",Boolean.class);
  TYPES.put("video_screen",Boolean.class);
  TYPES.put("front",Boolean.class);
  TYPES.put("video_torch",Boolean.class);
  TYPES.put("caller_in_filename",Boolean.class);
  TYPES.put("caller_unknown",Boolean.class);
  TYPES.put("record_quiet_enabled",Boolean.class);
  TYPES.put("record_sound",Boolean.class);
  TYPES.put("record_vibrate",Boolean.class);
  TYPES.put("countdown_sound",Boolean.class);
  TYPES.put("back_tap_stop",Boolean.class);
  TYPES.put("shake_stop",Boolean.class);
  TYPES.put("screen_brightness",Boolean.class);TYPES.put("video_screen_off",Boolean.class);
  TYPES.put("schedule_enabled",Boolean.class);
  TYPES.put("play_next",Boolean.class);
  TYPES.put("call_agc",Boolean.class);
  TYPES.put("call_limiter",Boolean.class);
  TYPES.put("library_sort",Integer.class);
  TYPES.put("audio_bitrate",Integer.class);
  TYPES.put("audio_countdown",Integer.class);
  TYPES.put("audio_device",Integer.class);
  TYPES.put("audio_gain",Integer.class);
  TYPES.put("audio_limit",Integer.class);
  TYPES.put("audio_rate",Integer.class);
  TYPES.put("audio_source_type",Integer.class);
  TYPES.put("audio_split_seconds",Integer.class);
  TYPES.put("call_countdown",Integer.class);
  TYPES.put("call_delay_ms",Integer.class);
  TYPES.put("call_device",Integer.class);
  TYPES.put("call_gain",Integer.class);
  TYPES.put("call_highpass",Integer.class);
  TYPES.put("call_limit",Integer.class);
  TYPES.put("call_noise",Integer.class);
  TYPES.put("call_notch",Integer.class);
  TYPES.put("caller_filter",Integer.class);
  TYPES.put("mic_source",Integer.class);
  TYPES.put("recorder_mode",Integer.class);
  TYPES.put("video_audio_kbps",Integer.class);
  TYPES.put("video_audio_rate",Integer.class);
  TYPES.put("video_audio_type",Integer.class);
  TYPES.put("video_countdown",Integer.class);
  TYPES.put("video_device",Integer.class);
  TYPES.put("video_source",Integer.class);
  TYPES.put("video_fps",Integer.class);
  TYPES.put("video_gain",Integer.class);
  TYPES.put("video_height",Integer.class);
  TYPES.put("video_limit",Integer.class);
  TYPES.put("video_mbps",Integer.class);
  TYPES.put("video_mode",Integer.class);
  TYPES.put("video_zoom",Integer.class);
  TYPES.put("back_tap_level",Integer.class);
  TYPES.put("shake_level",Integer.class);
  TYPES.put("vibration_theme",Integer.class);
  TYPES.put("sound_theme",Integer.class);
  TYPES.put("record_quiet_mode",Integer.class);
  TYPES.put("schedule_start",Integer.class);
  TYPES.put("schedule_end",Integer.class);
 }
 private static boolean setting(String key){return key!=null&&key.matches("[a-zA-Z0-9_]{1,128}")&&(TYPES.containsKey(key)||key.matches("caller_rule_[a-f0-9]{64}"))&&!INTERNAL.contains(key)&&!key.startsWith("layout")&&!key.startsWith("pending_");}
 static byte[] export(Context c)throws Exception{JSONObject root=new JSONObject().put("format","vn.ghiam.cuocgoi.settings").put("schema",1).put("version","1.6");JSONArray settings=new JSONArray();for(Map.Entry<String,?> entry:c.getSharedPreferences("recorder",0).getAll().entrySet()){String k=entry.getKey();if(!setting(k))continue;Object v=entry.getValue();String t=v instanceof Boolean?"boolean":v instanceof Integer?"int":v instanceof Long?"long":v instanceof Float?"float":v instanceof Set?"strings":"string";settings.put(new JSONObject().put("key",k).put("type",t).put("value",v instanceof Set?new JSONArray((Set<?>)v):v));}root.put("settings",settings);return root.toString(2).getBytes("UTF-8");}
 static void restore(Context c,InputStream in)throws Exception{JSONObject root=new JSONObject(RecordingStore.text(in,2*1024*1024));if(!root.optString("format").equals("vn.ghiam.cuocgoi.settings")||root.optInt("schema")!=1)throw new IOException("Không phải bản sao lưu cài đặt của ứng dụng");JSONArray settings=root.getJSONArray("settings");if(settings.length()>1000)throw new IOException("Có quá nhiều thiết lập");Map<String,Object> values=new HashMap<>();for(int i=0;i<settings.length();i++){JSONObject row=settings.getJSONObject(i);String key=row.getString("key"),type=row.getString("type");if(!setting(key))throw new IOException("Thiết lập không hợp lệ");Object value;switch(type){case "boolean":value=row.getBoolean("value");break;case "int":value=row.getInt("value");break;case "long":value=row.getLong("value");break;case "float":float f=(float)row.getDouble("value");if(Float.isNaN(f)||Float.isInfinite(f))throw new IOException("Sai giá trị");value=f;break;case "string":String text=row.getString("value");if(text.length()>65536)throw new IOException("Thiết lập quá dài");value=text;break;case "strings":JSONArray a=row.getJSONArray("value");if(a.length()>500)throw new IOException("Danh sách quá dài");Set<String> set=new HashSet<>();for(int n=0;n<a.length();n++)set.add(a.getString(n));value=set;break;default:throw new IOException("Kiểu thiết lập không hợp lệ");}values.put(key,value);}
 for(Map.Entry<String,Object> item:values.entrySet()){Class<?> type=TYPES.get(item.getKey());if(type==null)type=Boolean.class;if(!type.isInstance(item.getValue()))throw new IOException("Kiểu thiết lập không phù hợp: "+item.getKey());}validate(values);android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);android.content.SharedPreferences.Editor edit=p.edit();for(String k:p.getAll().keySet())if(setting(k))edit.remove(k);for(Map.Entry<String,Object> e:values.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set){@SuppressWarnings("unchecked") Set<String> set=(Set<String>)v;edit.putStringSet(k,set);}else edit.putString(k,(String)v);}if(!edit.putBoolean("auto_initialized16",true).remove("schedule_boundary").commit())throw new IOException("Không lưu được thiết lập");DailySchedule.reconcile(c,true);DailySchedule.schedule(c);}
 private static void range(Map<String,Object> values,String key,int min,int max)throws IOException{if(values.containsKey(key)){Object x=values.get(key);if(!(x instanceof Integer)||(Integer)x<min||(Integer)x>max)throw new IOException("Giá trị thiết lập ngoài giới hạn: "+key);}}
 private static void validate(Map<String,Object> v)throws IOException{
  range(v,CallDirectionPolicy.KEY,0,3);
  if(v.containsKey("call_format")&&!Arrays.asList("wav","m4a").contains(v.get("call_format")))throw new IOException("Sai định dạng cuộc gọi");
  if(v.containsKey("call_bitrate")&&!Arrays.asList(64,96,128,192).contains(v.get("call_bitrate")))throw new IOException("Sai tốc độ bit cuộc gọi");
  range(v,"library_sort",0,3);range(v,"recorder_mode",0,2);range(v,"video_mode",0,2);range(v,"audio_source_type",0,2);range(v,"video_audio_type",0,3);range(v,"caller_filter",0,2);range(v,"record_quiet_mode",0,2);range(v,"sound_theme",0,5);range(v,"vibration_theme",0,4);range(v,"shake_level",1,5);range(v,"back_tap_level",1,5);range(v,"audio_rate",8000,48000);range(v,"video_audio_rate",8000,48000);range(v,"audio_bitrate",32,512);range(v,"video_audio_kbps",32,512);range(v,"video_height",240,2160);range(v,"video_fps",1,120);range(v,"video_mbps",1,50);range(v,"video_zoom",1,10);range(v,"call_delay_ms",0,30000);range(v,"audio_split_seconds",0,7200);for(String scope:new String[]{"audio","video","call"}){range(v,scope+"_countdown",0,10);range(v,scope+"_limit",0,120);range(v,scope+"_gain",-24,24);}for(String key:new String[]{"schedule_start","schedule_end"})if(v.containsKey(key)&&(!(v.get(key) instanceof Integer)||(Integer)v.get(key)<0||(Integer)v.get(key)>1439))throw new IOException("Giờ hẹn không hợp lệ");if(Boolean.TRUE.equals(v.get("schedule_enabled"))&&Objects.equals((v.containsKey("schedule_start")?v.get("schedule_start"):480),(v.containsKey("schedule_end")?v.get("schedule_end"):1320)))throw new IOException("Hai mốc hẹn phải khác nhau");for(Map.Entry<String,Object> e:v.entrySet()){Object current=e.getValue();String key=e.getKey();if(key.endsWith("_source_type")&&( !(current instanceof Integer)||(Integer)current<0||(Integer)current>2))throw new IOException("Sai nguồn âm thanh");if(key.equals("video_audio_type")&&(!(current instanceof Integer)||(Integer)current<0||(Integer)current>3))throw new IOException("Sai nguồn video");}}
}
