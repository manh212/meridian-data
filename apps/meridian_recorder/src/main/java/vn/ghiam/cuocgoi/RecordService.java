package vn.ghiam.cuocgoi;

import com.google.android.accessibility.talkback.R;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.provider.Settings;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;

public final class RecordService extends Service {
    public static final String START="start",ARM="arm",STOP="stop",STOP_CALL="stop_call",PAUSE="pause",DISARM="disarm",CONTROL="controls",EXIT="exit",VIDEO="video",INTERNAL="internal",CYCLE_RECORDER="cycle_recorder",QUICK_START="quick_start",STATUS="vn.ghiam.cuocgoi.STATUS",CALL_CONSENT="call_consent";
    public static final int REVIEW_NOTIFICATION_ID=101;
    static final String[] RECORDER_OPTIONS_5={"Ghi âm","Quay màn hình","Quay video","Quay màn hình và video","Ghi âm cuộc gọi"};
    static final String[] RECORDER_OPTIONS_4={"Ghi âm","Quay màn hình","Quay video","Quay màn hình và video"};
    static boolean autoCallEnabled(Context c){return armed||DailySchedule.requested(c);}
    static String[] recorderOptions(boolean includeCall){return includeCall?RECORDER_OPTIONS_5:RECORDER_OPTIONS_4;}
    static int currentRecorderChoice(Context c,boolean includeCall){android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);int recMode=p.getInt("recorder_mode",0);if(recMode==1)return 1+Math.max(0,Math.min(2,MediaPrefs.videoMode(c)));if(recMode==2&&includeCall)return 4;return 0;}
    static String applyRecorderChoice(Context c,int choice,boolean includeCall){String[] options=recorderOptions(includeCall);int safe=Math.max(0,Math.min(options.length-1,choice));android.content.SharedPreferences.Editor editor=c.getSharedPreferences("recorder",0).edit();if(safe==0)editor.putInt("recorder_mode",0);else if(safe>=1&&safe<=3)editor.putInt("recorder_mode",1).putInt("video_mode",safe-1);else editor.putInt("recorder_mode",2);editor.putString("recorder_label",options[safe]).apply();return options[safe];}
    static String recorderLabel(Context c,boolean includeCall){String[] options=recorderOptions(includeCall);return options[currentRecorderChoice(c,includeCall)];}
    static boolean controlsHidden(Context c){return c.getSharedPreferences("recorder",0).getBoolean("controls_hidden",false);}
    public static volatile boolean running,armed,recording,paused,starting,projectionGranted;
    public static volatile boolean cameraActive;public static volatile String message="Sẵn sàng",activeKind="";public static volatile long durationMs;public static volatile int countdownRemaining;
    private final ExecutorService control=Executors.newSingleThreadExecutor();private final Handler main=new Handler(Looper.getMainLooper());
    static volatile boolean callReady;
    private CallSpeaker callSpeaker;

    private void releaseSpeaker() {
        if (callSpeaker != null) callSpeaker.close();
        callSpeaker = null;
    }

    private void callStarted(Capture next, String mode) {
        if (destroyed || stopping || capture != next || !next.running || !recording) return;
        callReady = true;
        String source = "AUTO".equals(mode) && !next.directCall() ? "micro" : next.sourceLabel();
        publish(this, "Đang ghi cuộc gọi bằng " + source);
        if ("AUTO".equals(mode) && !next.directCall() && liveCall()) {
            callSpeaker = new CallSpeaker(this);
            callSpeaker.begin();
        }
    }

    private RecordFeatures features;private boolean stopping,reviewOverlayShowing;
    private AutomaticCallGate automaticCallGate;
    private final CallConsentSession callConsent=new CallConsentSession();private Intent pendingCall;public static volatile int pendingConsentTicket;
    private Capture capture;private VideoEngine video;private PowerManager.WakeLock wake;private boolean destroyed,controls,pendingAutomatic;private int foregroundType,generation;
    public static boolean notificationsAllowed(Context c){NotificationManager manager=(NotificationManager)c.getSystemService(NOTIFICATION_SERVICE);if(Build.VERSION.SDK_INT>=24&&!manager.areNotificationsEnabled())return false;if(Build.VERSION.SDK_INT>=26){NotificationChannel channel=manager.getNotificationChannel("recording");if(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;}return true;}
    public static void publish(Context c,String text){DebugJournal.event("recorder.status","recording="+recording+"; starting="+starting+"; paused="+paused);message=text;c.sendBroadcast(new Intent(STATUS).setPackage(c.getPackageName()).putExtra("message",text));}
    public IBinder onBind(Intent intent){return null;}
    public void onCreate(){super.onCreate();RecorderInit.ensureInitialized(this);running=true;armed=DailySchedule.requested(this);automaticCallGate=new AutomaticCallGate(getSharedPreferences("recorder",0).getBoolean("automatic_call_attempted",false));features=new RecordFeatures(this,()->{if(recording&&!paused&&!"call".equals(activeKind)){publish(this,"Đã dừng bằng thao tác nhanh");stopCapture();settle();}});wake=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"GhiAm:recording");wake.setReferenceCounted(false);main.post(tick);screenOff=new android.content.BroadcastReceiver(){public void onReceive(Context c,Intent i){if(VIDEO.equals(activeKind)&&(recording||starting)&&!getSharedPreferences("recorder",0).getBoolean("video_screen_off",false)){publish(RecordService.this,"Đã dừng quay khi màn hình tắt");stopCapture();settle();}}};android.content.IntentFilter off=new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,off,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(screenOff,off);}
    private android.content.BroadcastReceiver screenOff;
    public int onStartCommand(Intent intent,int flags,int startId){String action=intent==null?"restore":intent.getAction();DebugJournal.event("recorder.command",action);
        if (CallSpeaker.ANSWER.equals(action)) {
            if (callSpeaker != null) callSpeaker.receive(intent);
            else if (!recording && !starting) settle();
            return sticky();
        }
        if("restore".equals(action)){armed=DailySchedule.requested(this);settle();return sticky();}
        if(DISARM.equals(action)){AutoRecording.user(this,false);armed=false;if(automatic())stopCapture();settle();return sticky();}
        if(CONTROL.equals(action)){getSharedPreferences("recorder",0).edit().putBoolean("controls_hidden",false).apply();if(!notificationsAllowed(this)){stopSelf();return sticky();}controls=true;settle();return sticky();}
        if(CYCLE_RECORDER.equals(action)){
            if(!notificationsAllowed(this)){stopSelf();return sticky();}
            boolean includeCall=!autoCallEnabled(this);
            String[] options=recorderOptions(includeCall);
            int next=(currentRecorderChoice(this,includeCall)+1)%options.length;
            String chosen=applyRecorderChoice(this,next,includeCall);
            controls=true;publish(this,"Đã chọn trình ghi: "+chosen);settle();return sticky();
        }
        if(QUICK_START.equals(action)){
            if(!notificationsAllowed(this)){stopSelf();return sticky();}
            controls=true;
            if(recording||starting){foreground();return sticky();}
            android.content.SharedPreferences p=getSharedPreferences("recorder",0);
            int recMode=Math.max(0,Math.min(2,p.getInt("recorder_mode",0)));
            if(recMode==2&&autoCallEnabled(this))recMode=0;
            int videoMode=MediaPrefs.videoMode(this),videoAudio=MediaPrefs.videoAudio(this);
            boolean needsCamera=recMode==1&&videoMode!=0,needsMic=recMode!=1||videoAudio!=0;
            boolean needsOverlay=recMode==1&&videoMode==2&&!Settings.canDrawOverlays(this);
            boolean needsBrightness=recMode==1&&videoMode!=1&&p.getBoolean("screen_brightness",false)&&!ScreenLight.allowed(this);
            boolean needsProjection=(recMode==0&&MediaPrefs.audioSource(this)>0)||(recMode==1&&(videoMode!=1||videoAudio>=2));
            boolean missingMic=needsMic&&!microphone();
            boolean missingCam=needsCamera&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED;
            if(missingMic||missingCam||needsOverlay||needsBrightness||needsProjection){
                foregroundType=idleType();foreground();
                try{startActivity(new Intent(this,QuickRecordActivity.class).setAction("start_recorder").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION));}
                catch(Exception e){DebugJournal.failure("quick_start_activity",e);publish(this,"Cần cấp quyền hoặc chia sẻ màn hình để bắt đầu");}
                return sticky();
            }
            Intent direct=new Intent(this,RecordService.class);
            if(recMode==1){
                int rot=0;try{rot=((android.view.WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRotation();}catch(Exception ignored){}
                direct.setAction(VIDEO).putExtra("video_mode",videoMode).putExtra("screen",false).putExtra("mic",videoAudio!=0).putExtra("rotation",rot);
            }else{
                direct.setAction(START).putExtra("kind",recMode==2?"call":"audio").putExtra("label",recMode==2?"Ghi âm cuộc gọi":"Ghi âm");
            }
            return onStartCommand(direct,flags,startId);
        }
        if(CALL_CONSENT.equals(action)){
            int ticket=intent.getIntExtra("ticket",0);
            if(ticket==0||ticket!=pendingConsentTicket||pendingCall==null)return sticky();
            Intent pending=pendingCall;pendingCall=null;pendingConsentTicket=0;
            android.media.AudioManager manager=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);int currentMode=manager==null?0:manager.getMode();boolean valid=callConsent.accept(ticket,armed,currentMode==2||currentMode==3);
            starting=false;
            if(valid&&intent.getBooleanExtra("granted",false)&&intent.hasExtra("projection")){
                pending.setAction(INTERNAL).putExtra("kind","call").putExtra("mix",true)
                    .putExtra("projection",(Intent)intent.getParcelableExtra("projection")).putExtra("resultCode",Activity.RESULT_OK);
                return onStartCommand(pending,flags,startId);
            }
            MeridianCallMonitor.suppressCurrent();activeKind="";publish(this,"Đã bỏ ghi cuộc gọi này vì chưa có quyền chia sẻ màn hình");settle();return sticky();
        }
        if(EXIT.equals(action)){getSharedPreferences("recorder",0).edit().putBoolean("controls_hidden",true).apply();controls=false;settle();return sticky();}
        if (STOP.equals(action) && intent.getBooleanExtra("only_call", false) && !"call".equals(activeKind)) {
            if (!recording && !starting) settle();
            return sticky();
        }
        if(STOP.equals(action)){if("call".equals(activeKind))MeridianCallMonitor.suppressCurrent();getSharedPreferences("recorder",0).edit().remove("adb_token").remove("adb_until").apply();stopCapture();settle();return sticky();}
        if(STOP_CALL.equals(action)){if(automatic())stopCapture();return sticky();}
        if(PAUSE.equals(action)){if(stopping)return sticky();if(capture!=null){capture.paused=!capture.paused;paused=capture.paused;}else if(video!=null){Boolean next=video.togglePause();if(next==null)return sticky();paused=next;}features.pause(paused);publish(this,paused?"Đã tạm dừng":"Đang ghi tiếp");foreground();return sticky();}
        if(START.equals(action)&&intent.getBooleanExtra("automatic",false)){
            boolean before=automaticCallGate.attempted();
            boolean admitted=automaticCallGate.start(armed,recording||starting,liveCall(),SystemClock.elapsedRealtime());
            persistAutomaticAttempt(before);
            if(!admitted){if(!recording&&!starting)settle();return sticky();}
        }
        if(!notificationsAllowed(this)){armed=controls=false;stopCapture();publish(this,"Cần cho phép thông báo Android trước khi ghi");settle();return sticky();}
        if("schedule".equals(action)){armed=DailySchedule.requested(this);if(!armed&&automatic())stopCapture();publish(this,armed?"Đã bật ghi tự động theo lịch":"Đã tắt ghi tự động theo lịch");settle();return sticky();}
        if(ARM.equals(action)){automaticCallGate.reset();getSharedPreferences("recorder",0).edit().remove("automatic_call_attempted").apply();if(!microphone()){publish(this,"Chưa có quyền micro");settle();return sticky();}getSharedPreferences("recorder",0).edit().putBoolean("controls_hidden",false).apply();controls=true;AutoRecording.user(this,true);MeridianCallMonitor.allowCurrent();armed=true;publish(this,"Đã bật ghi cuộc gọi tự động");settle();return sticky();}
        if((START.equals(action)||VIDEO.equals(action)||INTERNAL.equals(action))&&!recording&&!starting){
            boolean isVideo=VIDEO.equals(action);int mode=intent.getIntExtra("video_mode",MediaPrefs.videoMode(this)),audio=MediaPrefs.videoAudio(this);boolean projection=INTERNAL.equals(action)||(isVideo&&(mode!=1||audio>=2)),camera=isVideo&&mode!=0,mic=!isVideo||audio!=0;
            if(mic&&!microphone()){publish(this,"Chưa có quyền micro");settle();return sticky();}if(camera&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){publish(this,"Chưa có quyền camera");settle();return sticky();}
            String requestedKind=isVideo?"video":intent.getStringExtra("kind")==null?"call":intent.getStringExtra("kind");if("call".equals(requestedKind)&&!CallerRules.allowed(this,intent.getStringExtra("caller_pkg")==null?MeridianCallMonitor.activePackage:intent.getStringExtra("caller_pkg"))){publish(this,"Không ghi theo bộ lọc người gọi");settle();return sticky();}
            if ("call".equals(requestedKind) && !CallDirections.allowed(this, intent.getStringExtra("caller_pkg"))) {
                activeKind = "";
                publish(this, "Không ghi: chiều cuộc gọi không khớp bộ lọc");
                settle();
                return sticky();
            }
            if(START.equals(action)&&"call".equals(requestedKind)&&"PROJECTION".equals(getSharedPreferences("recorder",0).getString("source","AUTO"))){
                if(Build.VERSION.SDK_INT<29){publish(this,"Âm thanh thiết bị cần Android 10 trở lên");MeridianCallMonitor.suppressCurrent();settle();return sticky();}
                pendingCall=new Intent(intent);pendingAutomatic=intent.getBooleanExtra("automatic",false);activeKind="call";starting=true;
                pendingConsentTicket=callConsent.begin(pendingAutomatic);foregroundType=idleType();if(!foreground()){pendingCall=null;pendingConsentTicket=0;callConsent.cancel();starting=false;activeKind="";return sticky();}
                publish(this,"Chờ đồng ý chia sẻ toàn bộ màn hình để ghi cuộc gọi");
                DebugJournal.event("projection.pending","ticket="+pendingConsentTicket+"; automatic="+pendingAutomatic);RecorderHostBridge.launchPluginActivity(this,callConsentIntent());
                return sticky();
            }
            PlaybackService.stopIfActive();projectionGranted=projection;starting=true;paused=false;stopping=false;pendingAutomatic=intent.getBooleanExtra("automatic",false);if(!pendingAutomatic)getSharedPreferences("recorder",0).edit().putBoolean("controls_hidden",false).apply();final int ticket=++generation;
            activeKind=isVideo?"video":intent.getStringExtra("kind")==null?"call":intent.getStringExtra("kind");foregroundType=(projection?ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION:0)|(camera?ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA:0)|(mic?ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE:0);
            if(!foreground()){starting=false;projectionGranted=false;return sticky();}holdWake();int seconds=MediaPrefs.countdown(this,activeKind);countdown(intent,ticket,seconds);
        }
        return sticky();
    }
    private int sticky(){return (!controlsHidden(this)&&armed)||controls||recording||starting||reviewOverlayShowing?START_STICKY:START_NOT_STICKY;}
    /** Đếm ngược: mỗi giây một tiếng "tít" và số lớn trên màn hình; hết giờ thì mở bộ ghi ngay. */
    private void countdown(Intent request,int ticket,int remaining){if(destroyed||ticket!=generation||!starting){CountdownOverlay.hide(this);return;}countdownRemaining=remaining;if(remaining>0){countdownTick(remaining);CountdownOverlay.show(this,remaining,VIDEO.equals(request.getAction())?(request.getBooleanExtra("screen",false)?"Quay màn hình sau":"Quay video sau"):"call".equals(activeKind)?"Ghi cuộc gọi sau":"Ghi âm sau");publish(this,"Còn "+remaining+" giây");foreground();main.postDelayed(()->countdown(request,ticket,remaining-1),1000);return;}CountdownOverlay.hide(this);publish(this,"Đang mở bộ ghi…");open(request,ticket);}
    /** Tiếng "tít" mỗi giây theo âm lượng phương tiện (nghe được cả khi máy để rung); 3 giây cuối cao và dài hơn. */
    private void countdownTick(int remaining){android.content.SharedPreferences cp=getSharedPreferences("recorder",0);if(cp.getBoolean("haptic_countdown",false)){RecorderAssist.vibrateCountdown(this,remaining);return;}if(!cp.getBoolean("countdown_sound",true))return;if(RecorderThemeSounds.play("recorder_countdown"))return;try{android.media.ToneGenerator tone=new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,90);tone.startTone(remaining<=3?android.media.ToneGenerator.TONE_PROP_BEEP2:android.media.ToneGenerator.TONE_PROP_BEEP,remaining<=3?160:90);main.postDelayed(tone::release,400);}catch(Exception e){DebugJournal.failure("countdown_sound",e);}}
    private void open(Intent request,int ticket){if(destroyed||ticket!=generation)return;boolean isVideo=VIDEO.equals(request.getAction());final String kind=activeKind;
        RecorderAssist.checkPreRecordEnvironment(this,isVideo&&request.getIntExtra("video_mode",MediaPrefs.videoMode(this))!=0);features.screen(isVideo&&request.getIntExtra("video_mode",MediaPrefs.videoMode(this))!=1);if(isVideo){VideoEngine next=new VideoEngine(this,new VideoEngine.Listener(){public void ready(){if(destroyed||ticket!=generation||video==null)return;recording=true;starting=false;features.started(kind);publish(RecordService.this,"Đang quay");foreground();}public void ended(String result){if(video==null)return;VideoEngine completed=video;video=null;finished(result,completed.saved()?Collections.singletonList(completed.id()):Collections.emptyList(),kind);}});video=next;holdWake();next.start(request);foreground();return;}
        if ("call".equals(kind) && !CallDirections.allowed(this, request.getStringExtra("caller_pkg"))) {
            stopCapture();
            publish(this, "Không ghi: chiều cuộc gọi không khớp bộ lọc");
            settle();
            return;
        }
        final boolean auto=request.getBooleanExtra("automatic",false);final String baseLabel=request.getStringExtra("label")==null?("audio".equals(kind)?"Ghi âm":"Ghi âm cuộc gọi"):request.getStringExtra("label");String callerPackage=request.getStringExtra("caller_pkg");if(callerPackage==null||callerPackage.isEmpty())callerPackage=MeridianCallMonitor.activePackage;if(!AppCatalog.APPS.containsKey(callerPackage)&&MeridianCallMonitor.audioMode!=2&&AppCatalog.APPS.containsKey(CallerNotices.latestPackage))callerPackage=CallerNotices.latestPackage;String who=request.getStringExtra("caller");if(who==null)who=CallerNotices.identity(callerPackage);final String label="call".equals(kind)?CallNames.title(this,"Ghi âm cuộc gọi".equals(baseLabel)&&AppCatalog.APPS.containsKey(callerPackage)?AppCatalog.label(callerPackage):baseLabel,who):baseLabel;final String mode=getSharedPreferences("recorder",0).getString("source","AUTO");
        control.execute(()->{AudioInputs.Input supplied=null;try{if(INTERNAL.equals(request.getAction())){supplied=new PlaybackInput(this,request);if(request.getBooleanExtra("mix",false))try{supplied=PlaybackInput.mix(supplied,AudioInputs.microphone(this));}catch(Exception e){supplied.close();throw e;}}
            Capture next=new Capture(this,auto,label,mode,kind,supplied,(completed,result)->main.post(()->{if(capture==completed){capture=null;finished(result,completed.savedIds(),kind);}}));
            if ("call".equals(kind)) next.onFirstFrame(() -> main.post(() -> callStarted(next, mode)));
            main.post(()->{if(destroyed||ticket!=generation){next.cancel();return;}
                if ("call".equals(kind) && !CallDirections.allowed(this, request.getStringExtra("caller_pkg"))) {
                    next.cancel();
                    stopCapture();
                    publish(this, "Không ghi: chiều cuộc gọi không khớp bộ lọc");
                    settle();
                    return;
                }
                capture=next;starting=false;recording=true;paused=false;try{((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(102);}catch(RuntimeException ignored){}holdWake();features.started(kind);publish(this,"call".equals(kind)?"Đang kiểm tra đầu vào cuộc gọi":"Đang ghi: "+label);foreground();next.start();});
        }catch(Throwable e){DebugJournal.failure("open_input",e);if(supplied!=null)try{supplied.close();}catch(Exception ignored){}main.post(()->{if(ticket==generation){
                String failure=INTERNAL.equals(request.getAction())
                        ?"Không mở được âm thanh thiết bị. Chưa tạo bản ghi. Mở Recorder để chọn đầu vào khác."
                        :"Không mở được nguồn ghi. Chưa tạo bản ghi. Mở Recorder để kiểm tra đầu vào.";
                finished(failure,Collections.emptyList(),kind);
                postInputFailure(failure);
                RecorderHostBridge.speak(failure,false);
            }});}});
    }
    private void finished(String result,List<String> ids,String kind){
        callReady = false;
        releaseSpeaker();
        if(pendingAutomatic&&"call".equals(kind))MeridianCallMonitor.suppressCurrent();
        features.stopped();stopping=false;recording=starting=paused=projectionGranted=false;
        LauncherShortcuts.update(this);durationMs=0;countdownRemaining=0;activeKind="";cameraActive=false;
        if(wake.isHeld())wake.release();
        if(!ids.isEmpty()&&getSharedPreferences("recorder",0).getBoolean("auto_discard_short",false)){
            int minSec=Math.max(1,getSharedPreferences("recorder",0).getInt("auto_discard_seconds",3));
            RecordingStore st=new RecordingStore(this);long totalDur=0L;
            for(String rid:ids){try{totalDur+=st.read(rid).optLong("duration",0L);}catch(Exception ignored){}}
            if(totalDur>0L&&totalDur<minSec*1000L){
                for(String rid:ids)st.delete(rid);
                ids=Collections.emptyList();result="Đã tự động bỏ qua bản ghi ngắn dưới "+minSec+" giây";
                RecorderHostBridge.speak(result,false);
            }
        }
        DebugJournal.event("review.ready","kind="+kind+"; saved="+ids.size()+"; awaiting="+PostRecordActivity.awaiting+"; foreground="+MainActivity.isForeground());
        if(!ids.isEmpty()){
            String value=new JSONArray(ids).toString();
            getSharedPreferences("recorder",0).edit().putString("pending_review",value).putString("review_kind",kind).apply();
            // Keep a way back to the saved files until a review dialog actually appears.
            // A visible MainActivity may still be locked or showing another dialog/player.
            postReviewNotification(value,kind);
            if(PostRecordActivity.awaiting||MainActivity.isForeground())
                sendBroadcast(new Intent(STATUS).setPackage(getPackageName()).putExtra("review_ids",value).putExtra("review_kind",kind));
            else showPostRecordOutside(value,kind);
        }else if(PostRecordActivity.awaiting)
            sendBroadcast(new Intent(STATUS).setPackage(getPackageName()).putExtra("review_empty",result));
        publish(this,result);settle();
    }
    private void showPostRecordOutside(String idsJson,String kind){
        if(Settings.canDrawOverlays(this)){
            reviewOverlayShowing=true;
            boolean shown=PostRecordDialog.showOverlay(this,idsJson,kind,()->{reviewOverlayShowing=false;settle();});
            if(shown)return;
            reviewOverlayShowing=false;
        }
        Intent popup=new Intent(this,PostRecordActivity.class).setAction("review_recording").putExtra("review_ids",idsJson).putExtra("review_kind",kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION);
        DebugJournal.event("review.open","route=host_activity; kind="+kind);
        // Use the same accessibility-service context as per-call projection consent.
        // A recording foreground service alone cannot reliably open UI in the background.
        RecorderHostBridge.launchPluginActivity(this,popup);
    }
    private void postReviewNotification(String idsJson,String kind){
        try{
            NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if(manager==null||!notificationsAllowed(this))return;
            if(Build.VERSION.SDK_INT>=26){
                NotificationChannel ch=new NotificationChannel("recording_done","Hoàn tất ghi",NotificationManager.IMPORTANCE_HIGH);
                ch.setShowBadge(false);
                manager.createNotificationChannel(ch);
            }
            Intent popup=new Intent(this,PostRecordActivity.class).setAction("review_recording").putExtra("review_ids",idsJson).putExtra("review_kind",kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION);
            PendingIntent pi=PendingIntent.getActivity(this,101,popup,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder nb=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"recording_done"):new Notification.Builder(this);
            String title="Hoàn tất "+PostRecordDialog.kindName(kind);
            nb.setSmallIcon(R.drawable.ic_record).setContentTitle(title).setContentText("Chạm để Lưu, Nghe lại, Chia sẻ, Xóa hoặc Chỉnh sửa").setContentIntent(pi).setAutoCancel(true).setPriority(Notification.PRIORITY_HIGH);
            manager.notify(REVIEW_NOTIFICATION_ID,nb.build());
            DebugJournal.event("review.notification","posted=true; kind="+kind);
        }catch(Exception e){DebugJournal.failure("review_notification",e);}
    }
    private void postInputFailure(String text){
        try{
            NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if(manager==null||!notificationsAllowed(this))return;
            if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(new NotificationChannel("recording_done","Hoàn tất ghi",NotificationManager.IMPORTANCE_HIGH));
            Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"recording_done"):new Notification.Builder(this);
            manager.notify(102,builder.setSmallIcon(R.drawable.ic_record).setContentTitle("Chưa bắt đầu được ghi âm")
                    .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(activity("open",1)).setAutoCancel(true).setPriority(Notification.PRIORITY_HIGH).build());
        }catch(RuntimeException error){DebugJournal.failure("input_failure_notification",error);}
    }
    private boolean liveCall(){
        android.media.AudioManager manager=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);
        int mode=manager==null?0:manager.getMode();return mode==2||mode==3;
    }
    private void persistAutomaticAttempt(boolean before){
        if(before!=automaticCallGate.attempted())getSharedPreferences("recorder",0).edit()
                .putBoolean("automatic_call_attempted",automaticCallGate.attempted()).apply();
    }
    private boolean microphone(){return checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    private boolean automatic(){return capture!=null&&capture.automatic||starting&&pendingAutomatic;}
    private int idleType(){return Build.VERSION.SDK_INT>=34?ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE:0;}
    private void holdWake(){if(!wake.isHeld())wake.acquire();}
    private void settle(){if(destroyed)return;if(recording||starting){foreground();return;}if((armed&&!controlsHidden(this))||controls){foregroundType=idleType();foreground();}else if(reviewOverlayShowing){if(shownType<0&&Build.VERSION.SDK_INT>=26){foregroundType=idleType();foreground();}stopForeground(true);shownType=-1;}else{if(shownType<0&&Build.VERSION.SDK_INT>=26){foregroundType=idleType();foreground();}stopForeground(true);shownType=-1;stopSelf();}}
    private void stopCapture(){callReady=false;releaseSpeaker();DebugJournal.event("capture.stop_requested","kind="+activeKind+"; recording="+recording+"; starting="+starting+"; capture="+(capture!=null));if(pendingCall!=null){pendingCall=null;pendingConsentTicket=0;callConsent.cancel();starting=false;activeKind="";MeridianCallMonitor.suppressCurrent();publish(this,"Đã hủy chờ quyền ghi cuộc gọi");settle();return;}if(video!=null){stopping=true;video.stop("");features.stopped();publish(this,"Đang dừng và lưu video…");return;}if(capture!=null){stopping=true;capture.stop();features.stopped();publish(this,"Đang dừng và lưu bản ghi…");return;}stopping=false;features.stopped();if(starting){generation++;starting=false;projectionGranted=false;countdownRemaining=0;activeKind="";cameraActive=false;CountdownOverlay.hide(this);if(wake.isHeld())wake.release();publish(this,"Đã hủy đếm ngược");}}
    private long scheduleCheck;private final Runnable tick=new Runnable(){public void run(){if(destroyed)return;if(callSpeaker!=null)callSpeaker.tick();boolean before=automaticCallGate.attempted();automaticCallGate.observe(liveCall(),SystemClock.elapsedRealtime());persistAutomaticAttempt(before);if(SystemClock.elapsedRealtime()-scheduleCheck>15000){scheduleCheck=SystemClock.elapsedRealtime();DailySchedule.reconcile(RecordService.this,false);boolean wanted=DailySchedule.requested(RecordService.this);if(armed&&!wanted&&automatic())stopCapture();armed=wanted;}if(!notificationsAllowed(RecordService.this)&&(recording||starting||armed||controls)){armed=controls=false;stopCapture();settle();}LauncherShortcuts.update(RecordService.this);features.sync(recording&&!paused&&!stopping,activeKind);if(capture!=null)durationMs=capture.duration();else if(video!=null)durationMs=video.duration();main.postDelayed(this,500);}};
    private Intent callConsentIntent(){return new Intent(this,QuickRecordActivity.class).setAction("call_projection").putExtra("ticket",pendingConsentTicket).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION);}
    private PendingIntent consentActivity(){return PendingIntent.getActivity(this,7100,callConsentIntent(),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent activity(String action,int code){return PendingIntent.getActivity(this,code,new Intent(this,MainActivity.class).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent quick(String action,int code){return PendingIntent.getActivity(this,code,new Intent(this,QuickRecordActivity.class).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent foregroundService(String action,int code){Intent i=new Intent(this,RecordService.class).setAction(action);return Build.VERSION.SDK_INT>=26?PendingIntent.getForegroundService(this,code,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE):PendingIntent.getService(this,code,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent service(String action,int code){return PendingIntent.getService(this,code,new Intent(this,RecordService.class).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private boolean foreground(){if(controlsHidden(this)&&(recording||starting))return hiddenForeground();try{LauncherShortcuts.update(this);NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);if(Build.VERSION.SDK_INT>=26){NotificationChannel channel=new NotificationChannel("recording","Điều khiển ghi",NotificationManager.IMPORTANCE_HIGH);channel.setSound(null,null);channel.enableVibration(false);channel.setShowBadge(false);manager.createNotificationChannel(channel);}Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"recording"):new Notification.Builder(this);boolean autoCall=autoCallEnabled(this);String selectedLabel=recorderLabel(this,!autoCall);String text=pendingCall!=null?"Chờ quyền chia sẻ toàn bộ màn hình":starting?(countdownRemaining>0?"Còn "+countdownRemaining+" giây":"Đang mở bộ ghi"):recording?(paused?"Đã tạm dừng":"Đang ghi"):"Chọn loại ghi để bắt đầu"+(autoCall?" · Cuộc gọi tự động đang bật":"");b.setPriority(Notification.PRIORITY_MAX).setCategory(Notification.CATEGORY_SERVICE).setSortKey("0000-recording").setSmallIcon(R.drawable.ic_record).setContentTitle("Meridian Recorder").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text+". Mở rộng thông báo để điều khiển.")).setContentIntent(pendingCall!=null?consentActivity():activity("open",1)).setOnlyAlertOnce(true).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE);if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if(Build.VERSION.SDK_INT<24){if(starting)b.addAction(new Notification.Action.Builder(null,"Hủy đếm ngược",service(STOP,2)).build());else if(recording){b.addAction(new Notification.Action.Builder(null,paused?"Tiếp tục":"Tạm dừng",service(PAUSE,3)).build());b.addAction(new Notification.Action.Builder(null,"Dừng hoàn toàn",service(STOP,2)).build());}else {b.addAction(new Notification.Action.Builder(null,"Thoát",service(EXIT,6)).build());}}
        android.widget.RemoteViews expanded=null,compact=null;if(!starting&&!recording){expanded=choices(R.layout.notification_choices);compact=choices(R.layout.notification_choices_compact);if(Build.VERSION.SDK_INT>=24)b.setStyle(new Notification.DecoratedCustomViewStyle()).setCustomContentView(compact).setCustomBigContentView(expanded).setCustomHeadsUpContentView(compact);}
        else if(Build.VERSION.SDK_INT>=24){android.widget.RemoteViews big=controls(R.layout.notification_recording),small=controls(R.layout.notification_recording_compact);b.setStyle(new Notification.DecoratedCustomViewStyle()).setCustomContentView(small).setCustomBigContentView(big).setCustomHeadsUpContentView(small);}
        Notification notification=b.build();if(expanded!=null&&Build.VERSION.SDK_INT<24){notification.contentView=compact;notification.bigContentView=expanded;}

        if(shownType==foregroundType){manager.notify(100,notification);return true;}
        try{if(Build.VERSION.SDK_INT>=30)startForeground(100,notification,foregroundType);else if(Build.VERSION.SDK_INT==29)startForeground(100,notification,foregroundType&ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);else startForeground(100,notification);shownType=foregroundType;}
        catch(Exception e){if(shownType>=0){DebugJournal.failure("foreground_update",e);manager.notify(100,notification);return true;}throw e;}return true;
    }catch(Exception e){publish(this,"Android chưa cho phép mở bộ ghi: "+e.getMessage());shownType=-1;stopSelf();return false;}}
    /**
     * Đã bấm Thoát: chỉ ẩn điều khiển, không dừng gì. Android bắt buộc có thông báo khi đang ghi, nên dùng kênh im lặng mức thấp nhất
     * (không biểu tượng trên thanh trạng thái, nằm thu gọn cuối bảng thông báo, không nút).
     */
    private boolean hiddenForeground(){try{NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);if(Build.VERSION.SDK_INT>=26){NotificationChannel ch=new NotificationChannel("recording_hidden","Đang ghi (đã ẩn điều khiển)",NotificationManager.IMPORTANCE_MIN);ch.setSound(null,null);ch.enableVibration(false);ch.setShowBadge(false);manager.createNotificationChannel(ch);}
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"recording_hidden"):new Notification.Builder(this);
        Notification n=b.setSmallIcon(R.drawable.ic_record).setContentTitle("Meridian Recorder").setContentText(pendingCall!=null?"Chờ quyền chia sẻ màn hình":starting?"Đang chuẩn bị ghi":"Đang ghi").setPriority(Notification.PRIORITY_MIN).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pendingCall!=null?consentActivity():activity("open",1)).setVisibility(Notification.VISIBILITY_SECRET).build();
        if(shownType==foregroundType){manager.notify(100,n);return true;}
        try{if(Build.VERSION.SDK_INT>=30)startForeground(100,n,foregroundType);else if(Build.VERSION.SDK_INT==29)startForeground(100,n,foregroundType&ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);else startForeground(100,n);shownType=foregroundType;}
        catch(Exception e){if(shownType>=0){manager.notify(100,n);return true;}throw e;}return true;
    }catch(Exception e){publish(this,"Android chưa cho phép mở bộ ghi: "+e.getMessage());shownType=-1;stopSelf();return false;}}
    /** Loại dịch vụ nền đang chạy (-1: chưa chạy nền); cùng loại thì chỉ cập nhật thông báo. */
    private int shownType=-1;
    /** Các ô chọn loại ghi: bấm là bắt đầu ghi (đếm ngược nếu đã cài) qua màn hình trong suốt, không mở giao diện chính. */
    /** Ô điều khiển khi đang ghi: Tạm dừng/Tiếp tục, Dừng hoàn toàn (hiện hộp thoại ngay trên màn hình đang dùng), Thoát. Khi đếm ngược: Hủy đếm ngược, Thoát. */
    private android.widget.RemoteViews controls(int layout){android.widget.RemoteViews v=new android.widget.RemoteViews(getPackageName(),layout);
        if(starting){v.setTextViewText(R.id.rec_a,"Hủy đếm ngược");v.setContentDescription(R.id.rec_a,"Hủy đếm ngược");v.setOnClickPendingIntent(R.id.rec_a,service(STOP,2));v.setViewVisibility(R.id.rec_b,android.view.View.GONE);}
        else{String p=paused?"Tiếp tục":"Tạm dừng";v.setTextViewText(R.id.rec_a,p);v.setContentDescription(R.id.rec_a,p);v.setOnClickPendingIntent(R.id.rec_a,service(PAUSE,3));
            v.setTextViewText(R.id.rec_b,"Dừng hoàn toàn");v.setContentDescription(R.id.rec_b,"Dừng hoàn toàn");
            v.setOnClickPendingIntent(R.id.rec_b,PendingIntent.getActivity(this,9,new Intent(this,PostRecordActivity.class).setAction(PostRecordActivity.STOP_AND_REVIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));}
        v.setTextViewText(R.id.rec_c,"Thoát");v.setContentDescription(R.id.rec_c,"Thoát");v.setOnClickPendingIntent(R.id.rec_c,service(EXIT,6));return v;}
    private android.widget.RemoteViews choices(int layout){android.widget.RemoteViews v=new android.widget.RemoteViews(getPackageName(),layout);int[] ids={R.id.notify_audio,R.id.notify_screen,R.id.notify_camera,R.id.notify_combined,R.id.notify_call};for(int choice=0;choice<ids.length;choice++){Intent go=new Intent(this,QuickRecordActivity.class).setAction("record_choice_"+choice).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION);v.setOnClickPendingIntent(ids[choice],PendingIntent.getActivity(this,200+choice,go,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));v.setContentDescription(ids[choice],RECORDER_OPTIONS_5[choice]);}v.setOnClickPendingIntent(R.id.notify_exit,service(EXIT,6));return v;}
    public void onTaskRemoved(Intent root){if(armed||controls||recording||starting)settle();super.onTaskRemoved(root);}
    static boolean isCameraActive(){return cameraActive&&(recording||starting);}
    static void stopForCameraConflict(Context c){if(isCameraActive()){Intent i=new Intent(c,RecordService.class).setAction(STOP);if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i);else c.startService(i);}}
    public void onDestroy(){callReady=false;releaseSpeaker();pendingCall=null;pendingConsentTicket=0;callConsent.cancel();running=false;destroyed=true;CountdownOverlay.hide(this);if(screenOff!=null)try{unregisterReceiver(screenOff);}catch(Exception ignored){}reviewOverlayShowing=false;PostRecordDialog.dismissOverlay();if(features!=null)features.close();generation++;main.removeCallbacksAndMessages(null);if(capture!=null)capture.stop();if(video!=null)video.stop("");control.shutdown();if(wake.isHeld())wake.release();armed=recording=starting=paused=projectionGranted=false;countdownRemaining=0;durationMs=0;activeKind="";cameraActive=false;AudioInputs.bridge=null;LauncherShortcuts.update(this);super.onDestroy();}
}
