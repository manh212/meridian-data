package vn.ghiam.cuocgoi;

import vn.ghiam.cuocgoi.RecorderNavigation.ScreenState;
import com.google.android.accessibility.talkback.R;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class MainActivity extends Activity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences prefs;
    private RecordingStore store;
    private LinearLayout body;
    private RecorderAppearance appearance;
    private String focusedFile="";
    private String nextFileFocus;
    private int libraryScroll;
    private boolean renderedActive;
    private int renderedMode=-1;
    private TextView state,time;
    private Button record,pause,arm;
    private static volatile boolean foreground;static boolean isForeground(){return foreground;}
    private int tab=1,page,group,ownerTab=1;private boolean fullPlayer,searchExpanded,resumed,reviewShowing;private Runnable pendingUnlockedAction;
    private ScrollView contentScroll;private EditText searchInput;private ScreenState playerOrigin;
    private final Deque<ScreenState> history=new ArrayDeque<>();
    private static final int AUDIO_SETTINGS=9,VIDEO_SETTINGS=10,CALL_SETTINGS=11,MENU=12,GENERAL=13,EDITOR=15,SCHEDULE=16,CALL_DSP=17,CALL_RULES=18,BACKUP=19,EDIT_TRIM=20,EDIT_VOLUME=21,EDIT_SPEED=22,EDIT_FILTERS=23,EDIT_EQ=24,EDIT_DYNAMICS=25,EDIT_EFFECTS=26,EDIT_CHANNELS=27,EDIT_PICTURE=28,EDIT_OUTPUT=29,PLAYBACK_SETTINGS=31,PRIVACY_SETTINGS=32,FILE_SETTINGS=33;
    private EffectPreview effectPreview;
    private TextView editProgress;private Button saveEditButton;private String editingId="";private EditOptions editing;private Uri exportGrant;private final java.util.Set<EditText> invalidEdits=new java.util.HashSet<>();
    private String backupId="";private RecordFeedback preview;private boolean pendingQuiet;
    private Runnable unregisterBack;
    private Bundle stateBundle(ScreenState st){Bundle b=new Bundle();b.putInt("screen",st.screen);b.putInt("owner",st.owner);b.putInt("group",st.group);b.putInt("page",st.page);b.putInt("scroll",st.scroll);b.putInt("focus",st.focus);b.putString("query",st.query);return b;}
    private ScreenState stateFrom(Bundle b){if(b==null)return null;ScreenState st=new ScreenState();st.screen=b.getInt("screen");st.owner=b.getInt("owner");st.group=b.getInt("group");st.page=b.getInt("page");st.scroll=b.getInt("scroll");st.focus=b.getInt("focus",-1);st.query=b.getString("query","");return st;}
    private ScreenState snapshot() {
        ScreenState st = new ScreenState();
        st.screen = tab;
        st.owner = ownerTab;
        st.group = group;
        st.page = page;
        st.query = filter;
        st.scroll = contentScroll == null ? 0 : contentScroll.getScrollY();
        if (body != null && tab != RecorderNavigation.LIBRARY) {
            for (int i = 0; i < body.getChildCount(); i++) {
                View child = body.getChildAt(i);
                if (child.isAccessibilityFocused() || child.isFocused()) {
                    st.focus = i;
                    break;
                }
            }
        }
        return st;
    }

    private void restore(ScreenState st) {
        if (st == null) { show(ownerTab); return; }
        ownerTab = st.owner;
        group = st.group;
        page = st.page;
        filter = st.query;
        show(RecorderNavigation.isCapture(st.screen) ? captureScreen() : st.screen);
        ScrollView scroll = contentScroll;
        if (scroll == null) return;
        scroll.post(() -> {
            if (scroll != contentScroll || fullPlayer || isFinishing() || isDestroyed()) return;
            if (!unlocked && prefs.contains("pin_hash")) return;
            for (AlertDialog dialog : dialogs) if (dialog.isShowing()) return;
            scroll.scrollTo(0, st.scroll);
            if (tab == RecorderNavigation.LIBRARY) return;
            View target = st.focus >= 0 && tab == st.screen ? body.getChildAt(st.focus) : null;
            if (target == null && RecorderNavigation.isCapture(tab)) target = record != null ? record : pause;
            if (target != null && target.isShown() && target.isEnabled()) {
                if (!target.isInTouchMode()) target.requestFocus();
                target.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            }
        });
    }

    private void navigate(int screen) {
        if (screen == tab) return;
        history.push(snapshot());
        show(screen);
    }

    private void selectTab(int screen) {
        if (fullPlayer) closePlayer();
        int destination = screen == RecorderNavigation.CAPTURE ? captureScreen() : screen;
        RecorderNavigation.select(history, snapshot(), destination);
        searchExpanded = false;
        show(destination);
    }

    private RecorderNavigation.Back backAction() {
        return RecorderNavigation.back(tab, fullPlayer, searchExpanded, !history.isEmpty());
    }

    private void syncBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (backAction() != RecorderNavigation.Back.EXIT) {
            if (unregisterBack == null) unregisterBack = SystemBack.install(this);
        } else {
            clearBackCallback();
        }
    }

    private void clearBackCallback() {
        if (unregisterBack != null) {
            unregisterBack.run();
            unregisterBack = null;
        }
    }

    @android.annotation.TargetApi(33)
    private static final class SystemBack {
        static Runnable install(MainActivity activity) {
            android.window.OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback callback = activity::onBackPressed;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }

    private boolean pendingScreen,pendingInternal;
    private boolean busy,unlocked;
    private long backgroundAt;
    private String filter="",exportId="";
    private Runnable afterPermission;
    private PlaybackDock dock;
    private List<String> visibleIds=new ArrayList<>();
    private final List<AlertDialog> dialogs=new ArrayList<>();
    private final class SafeBuilder extends AlertDialog.Builder {
        SafeBuilder(Context context){super(context);}
        public AlertDialog create(){AlertDialog dialog=super.create();dialogs.add(dialog);dialog.setOnDismissListener(d->restoreFileFocus());return dialog;}
    }
    private final BroadcastReceiver updates=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(RecordService.recording||RecordService.starting)closeEffects();if(i.hasExtra("review_ids")){if(resumed&&!fullPlayer&&!searchExpanded)handler.post(MainActivity.this::reviewPending);return;}if((RecordService.recording||RecordService.starting)&&dock!=null&&dock.active())stopPlayer();if(tab==0&&!RecordService.recording&&!RecordService.starting&&!busy&&!fullPlayer&&!searchExpanded)show(0);updateHome();if(tab>0 && tab<4 && i.hasExtra("message"))body.announceForAccessibility(i.getStringExtra("message"));}};
    private Runnable unwatch;
    public void onCreate(Bundle saved){
        super.onCreate(saved);try{setTaskDescription(new android.app.ActivityManager.TaskDescription("Meridian Recorder"));}catch(Throwable ignored){}appearance=new RecorderAppearance(this);RecorderInit.ensureInitialized(this);preview=new RecordFeedback(this);prefs=getSharedPreferences("recorder",0);DebugJournal.event("permissions.summary","mic="+permissionLabel(Manifest.permission.RECORD_AUDIO)+"; camera="+permissionLabel(Manifest.permission.CAMERA)+"; notification="+RecordService.notificationsAllowed(this)+"; policy="+QuietMode.allowed(this));store=new RecordingStore(this);dock=new PlaybackDock(this,store,new PlaybackDock.Listener(){public void changed(){if(!isFinishing()){if(fullPlayer&&!dock.active())closePlayer();else show(tab);}}public void error(String value){message(value);}public void speed(){choosePlaybackSpeed();}public void tab(int direction){switchTab(direction);}});
        if(saved==null&&getIntent()!=null&&Intent.ACTION_MAIN.equals(getIntent().getAction()))tab=captureScreen();
        if(saved!=null){focusedFile=saved.getString("focused_file","");libraryScroll=saved.getInt("library_scroll");pendingQuiet=saved.getBoolean("pendingQuiet");tab=saved.getInt("tab");ownerTab=saved.getInt("owner",tab<4?tab:0);group=saved.getInt("group");page=saved.getInt("page");filter=saved.getString("filter","");searchExpanded=saved.getBoolean("searchExpanded");ArrayList<Bundle> previous=saved.getParcelableArrayList("history");if(previous!=null)for(Bundle item:previous)history.addLast(stateFrom(item));pendingInternal=saved.getBoolean("pending_internal");pendingScreen=saved.getBoolean("pending_screen");exportId=saved.getString("export","");exportGrant=saved.getParcelable("export_grant");backupId=saved.getString("backup_id","");}
        IntentFilter status=new IntentFilter(RecordService.STATUS);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(updates,status,RECEIVER_NOT_EXPORTED);else legacyReceiver(status);
        store.recover();show(tab);handler.post(tick);
        unwatch=ReaderAccess.watch(this,()->{closeEffects();if(!isFinishing()&&!busy&&!fullPlayer&&tab>=1&&tab<=3)show(tab);});
        handler.post(()->{if(prefs.contains("pin_hash")&&saved==null)handleAction(getIntent());if(!prefs.contains("pin_hash")){if(saved==null)handleAction(getIntent());if(saved!=null&&saved.getBoolean("player_full")&&!RecordService.recording&&!RecordService.starting){String id=saved.getString("player_id","");if(RecordingStore.validId(id)){playerOrigin=stateFrom(saved.getBundle("player_origin"));fullPlayer=true;dock.restore(id);}}}else if(saved==null){Intent gi=getIntent();String a=gi==null?null:gi.getAction();if("play_recording".equals(a)||"edit_recording".equals(a))handleAction(gi);}});
    }
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void legacyReceiver(IntentFilter filter){registerReceiver(updates,filter);}
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout column(){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);return box;}
    private TextView text(String value){TextView v=new TextView(this);v.setText(value);v.setTextColor(appearance.ink);v.setTextSize(16);v.setPadding(0,dp(8),0,dp(8));return v;}
    private Button button(String value,Runnable action){Button b=new Button(this);b.setText(value);b.setContentDescription(value);appearance.button(b,false);b.setOnClickListener(v->action.run());return b;}
    private void addButton(String label,Runnable action){Button b=button(label,action);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);body.addView(b,lp);}
    private int captureScreen(){if(RecordService.recording||RecordService.starting)return "video".equals(RecordService.activeKind)?2:"call".equals(RecordService.activeKind)?3:1;return prefs.getInt("recorder_mode",0)==1?2:prefs.getInt("recorder_mode",0)==2?3:1;}
    private int primaryTab(int screen){return screen>=1&&screen<=3?1:screen==0?0:4;}
    private boolean mainScreen(int screen){return RecorderNavigation.isTab(screen);}
    private void switchTab(int direction){int[] screens={1,0,4};int current=primaryTab(ownerTab),at=current==1?0:current==0?1:2;selectTab(screens[(at+direction+3)%3]);}

    private AccessibleActions modeActions(AccessibleActions actions){return actions.add(R.id.action_next_tab,"Chuyển tab tiếp theo",()->switchTab(1)).add(R.id.action_previous_tab,"Chuyển tab trước",()->switchTab(-1));}
    private void heading(String value){TextView v=text(value);appearance.heading(v);AccessibleActions actions=modeActions(new AccessibleActions());if(tab>=1&&tab<=3){if(RecordService.recording){actions.add(R.id.action_pause_recording,"Tạm dừng hoặc tiếp tục ghi",()->command(RecordService.PAUSE)).add(R.id.action_stop_recording,"Dừng và lưu",()->command(RecordService.STOP));}else if(RecordService.starting)actions.add(R.id.action_stop_recording,"Hủy đếm ngược",()->command(RecordService.STOP));else actions.add(R.id.action_start_recording,"Bắt đầu ghi",this::startSelected);}v.setAccessibilityDelegate(actions);body.addView(v);}

    private ScrollView scrolling(View view){ScrollView scroll=new ScrollView(this);scroll.addView(view);return scroll;}
    private void row(LinearLayout parent,Button left,Button right){LinearLayout line=new LinearLayout(this);line.addView(left,new LinearLayout.LayoutParams(0,-2,1));line.addView(right,new LinearLayout.LayoutParams(0,-2,1));parent.addView(line);}
    private interface NavAction {void accept(int index);}
    private void navigation(LinearLayout parent,String[] labels,int selected,NavAction action){
        LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);line.setPadding(0,dp(8),0,dp(8));
        for(int i=0;i<labels.length;i++){final int index=i;Button value=button(labels[i],()->action.accept(index));value.setTextSize(14);value.setPadding(dp(4),dp(10),dp(4),dp(10));value.setSelected(i==selected);value.setContentDescription(labels[i]);value.setBackground(appearance.shape(i==selected?appearance.soft:appearance.surface,18));value.setTextColor(i==selected?appearance.green:appearance.secondary);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.leftMargin=dp(3);lp.rightMargin=dp(3);line.addView(value,lp);}
        parent.addView(line,new LinearLayout.LayoutParams(-1,-2));
    }
    private void rememberFileFocus(){
        if(tab!=0||body==null||fullPlayer)return;
        for(AlertDialog dialog:dialogs)if(dialog.isShowing())return;
        for(int n=0;n<body.getChildCount();n++){View v=body.getChildAt(n);if(v.isAccessibilityFocused()&&v.getTag() instanceof String){focusedFile=(String)v.getTag();libraryScroll=contentScroll.getScrollY();return;}}
        focusedFile="";
    }
    private void restoreFileFocus(){
        if(tab!=0||body==null||focusedFile.isEmpty()||fullPlayer)return;
        body.post(()->{if(tab!=0||fullPlayer||isFinishing())return;for(AlertDialog d:dialogs)if(d.isShowing())return;View target=body.findViewWithTag(focusedFile);if(target==null)return;contentScroll.scrollTo(0,libraryScroll);target.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null);});
    }
    private void show(int section){
        if(nextFileFocus!=null){focusedFile=nextFileFocus;nextFileFocus=null;}else rememberFileFocus();
        DebugJournal.event("navigation.page","section="+section);tab=section;if(mainScreen(section))ownerTab=primaryTab(section);syncBackCallback();if(fullPlayer&&dock!=null&&dock.active()){showPlayer();return;}
        state=null;time=null;record=null;pause=null;arm=null;
        LinearLayout root=column();root.setBackgroundColor(appearance.background);root.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});
        LinearLayout toolbar=new LinearLayout(this);toolbar.setId(R.id.toolbar);toolbar.setGravity(Gravity.CENTER_VERTICAL);toolbar.setPadding(dp(20),dp(12),dp(20),dp(4));
        boolean showBack = backAction() != RecorderNavigation.Back.EXIT;
        if(showBack){Button back=button("Trở về",this::onBackPressed);toolbar.addView(back,new LinearLayout.LayoutParams(-2,-2));}
        TextView brand=text("MERIDIAN");brand.setTextSize(12);brand.setLetterSpacing(.15f);brand.setTextColor(appearance.green);appearance.decorative(brand);LinearLayout.LayoutParams brandLp=new LinearLayout.LayoutParams(0,-2,1);brandLp.leftMargin=showBack?dp(12):0;toolbar.addView(brand,brandLp);
        Button help=button("Trợ giúp",()->navigate(6));toolbar.addView(help,new LinearLayout.LayoutParams(-2,-2));root.addView(toolbar);
        contentScroll=new ScrollView(this);body=column();body.setPadding(dp(24),0,dp(24),dp(24));contentScroll.setFillViewport(true);contentScroll.addView(body);root.addView(contentScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bottom=column();bottom.setId(R.id.bottom_tabs);bottom.setBackgroundColor(appearance.surface);
        if(dock!=null&&dock.active())bottom.addView(dock.compact(this::expandPlayer));
        navigation(bottom,new String[]{"Ghi và quay","Bản ghi","Cài đặt"},ownerTab==1?0:ownerTab==0?1:2,n->selectTab(new int[]{1,0,4}[n]));root.addView(bottom);setContentView(root);
        if(!unlocked&&prefs.contains("pin_hash")){heading("Ứng dụng đang khóa");addButton("Nhập mã PIN",this::unlock);return;}
        if(tab==0)library();else if(tab>=1&&tab<=3)captureHome();else if(tab==4)settings();else if(tab==5)accessibilityPage();else if(tab==6)help();else if(tab==7){show(ownerTab);return;}else if(tab==8)developer();else if(tab==AUDIO_SETTINGS)audioSettings();else if(tab==VIDEO_SETTINGS)videoSettings();else if(tab==CALL_SETTINGS)callSettings();else if(tab==MENU)settings();else if(tab==GENERAL)generalSettings();else if(tab==EDITOR)editorPage();else if(tab==SCHEDULE)schedulePage();else if(tab==CALL_DSP)callDspPage();else if(tab==CALL_RULES)callerPage();else if(tab==BACKUP)backupPage();else if(tab==PLAYBACK_SETTINGS)playbackSettings();else if(tab==PRIVACY_SETTINGS)privacySettings();else if(tab==FILE_SETTINGS)fileSettings();else if(tab>=EDIT_TRIM&&tab<=EDIT_OUTPUT)editorSection();
        if(tab==0)restoreFileFocus();
        if(searchExpanded&&searchInput!=null)searchInput.post(()->{if(searchExpanded){searchInput.requestFocus();((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(searchInput,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);}});
    }

    private void openSearch(){if(locked()||fullPlayer)return;searchExpanded=true;selectTab(0);searchExpanded=true;show(0);}
    private void expandPlayer(){if(dock==null||!dock.active())return;playerOrigin=snapshot();fullPlayer=true;showPlayer();}

    private void showPlayer(){syncBackCallback();LinearLayout root=column();root.setBackgroundColor(appearance.background);root.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});root.addView(button("Thu gọn trình phát",this::closePlayer));if(dock.video())root.addView(dock.preview(),new LinearLayout.LayoutParams(-1,0,1));root.addView(scrolling(dock.controls()),new LinearLayout.LayoutParams(-1,0,1));setContentView(root);}
    private void closePlayer(){boolean wasFull=fullPlayer;fullPlayer=false;if(dock!=null)dock.pause();ScreenState origin=playerOrigin;playerOrigin=null;if(wasFull)restore(origin);}
    private boolean locked(){if(!unlocked&&prefs.contains("pin_hash")){unlock();return true;}return false;}
    private void more(){if(locked())return;String[] names={"Tên từ A đến Z","Mới nhất","Cũ nhất","Yêu thích trước","Làm mới danh sách"};int current=prefs.getInt("library_sort",1);for(int i=0;i<4;i++)if(i==current)names[i]+=" — đã chọn";new SafeBuilder(this).setTitle("Sắp xếp bản ghi").setItems(names,(d,n)->{if(n<4)prefs.edit().putInt("library_sort",n).apply();else store.recover();page=0;nextFileFocus="";show(0);}).setNegativeButton("Đóng",null).show();}
    private void notificationSettings(){try{if(Build.VERSION.SDK_INT>=26)startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,"recording"));else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}catch(Exception e){message("Mở Thông tin ứng dụng → Thông báo trong Android");}}
    private void captureHome(){
        heading("Ghi và quay");
        renderedActive=RecordService.recording||RecordService.starting;renderedMode=captureScreen();
        if(!renderedActive)addButton("Kiểu ghi: "+RecordService.recorderLabel(this,true),this::chooseCaptureMode);
        LinearLayout stage=column();stage.setGravity(Gravity.CENTER_HORIZONTAL);stage.setPadding(0,dp(24),0,dp(20));
        state=text(renderedActive?RecordService.message:"Sẵn sàng");state.setTextColor(appearance.secondary);stage.addView(state);
        time=text(clock(RecordService.recording?RecordService.durationMs:0));time.setTextSize(44);time.setGravity(Gravity.CENTER);time.setPadding(0,dp(8),0,dp(24));time.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);stage.addView(time);
        if(renderedActive){
            if(RecordService.recording){pause=button(RecordService.paused?"Tiếp tục ghi":"Tạm dừng ghi",()->command(RecordService.PAUSE));stage.addView(pause,new LinearLayout.LayoutParams(-1,-2));}
            Button stop=button(RecordService.starting?"Hủy đếm ngược":"Dừng và lưu",()->command(RecordService.STOP));appearance.button(stop,true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(12);stage.addView(stop,lp);
        }else if(!ReaderAccess.enabled(this)){
            stage.addView(text(ReaderAccess.MESSAGE+" Không thể bắt đầu bản ghi mới."));
        }else{
            record=button("Bắt đầu ghi",this::startSelected);appearance.button(record,true);record.setCompoundDrawablesWithIntrinsicBounds(0,android.R.drawable.ic_btn_speak_now,0,0);record.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(appearance.onGreen));record.setCompoundDrawablePadding(dp(8));record.setMinHeight(dp(120));stage.addView(record,new LinearLayout.LayoutParams(dp(180),-2));
        }
        body.addView(stage,new LinearLayout.LayoutParams(-1,-2));
        int mode=captureScreen();String scope=mode==2?"video":mode==3?"call":"audio";
        if(!renderedActive){
            addButton("Đầu vào âm thanh: "+(mode==3?sourceLabel(prefs.getString("source","AUTO")):audioInputName(mode==2)),()->{if(mode==3)chooseSource();else inputSource(mode==2);});
            addButton("Đếm ngược: "+prefs.getInt(scope+"_countdown",0)+" giây",()->intOption("Đếm ngược trước khi ghi",scope+"_countdown",new String[]{"Bắt đầu ngay","3 giây","5 giây","10 giây"},new int[]{0,3,5,10},0));
            addButton("Tự động dừng: "+(prefs.getInt(scope+"_limit",0)==0?"Không giới hạn":prefs.getInt(scope+"_limit",0)+" phút"),()->intOption("Tự động dừng ghi",scope+"_limit",new String[]{"Không giới hạn","5 phút","10 phút","15 phút","30 phút","60 phút"},new int[]{0,5,10,15,30,60},0));
            addButton("Chất lượng: "+(mode==2?prefs.getInt("video_height",720)+"p · "+prefs.getInt("video_fps",30)+" FPS":mode==3?"Âm thanh cuộc gọi":MediaPrefs.extension(this,false).toUpperCase(Locale.ROOT)+" · "+prefs.getInt("audio_rate",16000)+" Hz"),()->navigate(mode==2?VIDEO_SETTINGS:mode==3?CALL_SETTINGS:AUDIO_SETTINGS));
        }
        if(mode==3){arm=button(RecordService.autoCallEnabled(this)?"Tắt ghi cuộc gọi tự động":"Bật ghi cuộc gọi tự động",()->{if(RecordService.autoCallEnabled(this))command(RecordService.DISARM);else if(!MeridianCallMonitor.isConnected())notice("Bật nhận diện cuộc gọi","Bật trình đọc màn hình Meridian trong Trợ năng để nhận diện cuộc gọi.",this::accessibility);else withMicrophone(()->startRecorder(new Intent(this,RecordService.class).setAction(RecordService.ARM)));});body.addView(arm,new LinearLayout.LayoutParams(-1,-2));addButton("Khung giờ ghi cuộc gọi tự động",()->navigate(SCHEDULE));}
    }
    private static String clock(long ms){long seconds=Math.max(0,ms/1000);return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);}
    private void chooseCaptureMode(){if(RecordService.recording||RecordService.starting)return;new SafeBuilder(this).setTitle("Kiểu ghi").setSingleChoiceItems(new String[]{"Ghi âm","Quay màn hình","Quay camera","Màn hình và camera","Ghi âm cuộc gọi"},RecordService.currentRecorderChoice(this,true),(d,n)->{RecordService.applyRecorderChoice(this,n,true);d.dismiss();show(captureScreen());}).setNegativeButton("Đóng",null).show();}

    private void startAudio(){if(!ReaderAccess.allow(this))return;withMicrophone(()->{stopPlayer();if(MediaPrefs.audioSource(this)>0)requestProjection(true);else startRecorder(new Intent(this,RecordService.class).setAction(RecordService.START).putExtra("kind","audio").putExtra("label","Ghi âm"));});}
    private void startVideo(){if(!ReaderAccess.allow(this))return;int mode=MediaPrefs.videoMode(this),audio=MediaPrefs.videoAudio(this);if(mode!=0&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){afterPermission=this::startVideo;requestPermissions(new String[]{Manifest.permission.CAMERA},12);return;}if(mode!=1&&prefs.getBoolean("screen_brightness",false)&&!ScreenLight.allowed(this)){notice("Cấp quyền điều chỉnh độ sáng","Cho phép thay đổi cài đặt hệ thống để đưa độ sáng về 50% trong phiên quay màn hình.",()->startActivityForResult(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,Uri.parse("package:"+getPackageName())),64));return;}if(mode==2&&!Settings.canDrawOverlays(this)){notice("Hiển thị camera khi quay màn hình","Cho phép hiển thị trên ứng dụng khác để thêm cửa sổ camera vào bản quay kết hợp.",()->startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())),41));return;}if(audio!=0&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){withMicrophone(this::startVideo);return;}stopPlayer();if(mode!=1||audio>=2)requestProjection(false);else launchVideo(null);}
    private void requestProjection(boolean internal){if(!ReaderAccess.allow(this))return;if((internal||MediaPrefs.videoAudio(this)>=2)&&Build.VERSION.SDK_INT<29){message("Âm thanh thiết bị cần Android 10 trở lên");return;}pendingInternal=internal;pendingScreen=!internal;try{android.media.projection.MediaProjectionManager manager=(android.media.projection.MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);Intent request;if(Build.VERSION.SDK_INT>=34)request=manager.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay());else request=manager.createScreenCaptureIntent();startActivityForResult(request,40);}catch(Exception e){message("Không mở được quyền chia sẻ màn hình");}}
    private void launchVideo(Intent consent){if(!ReaderAccess.allow(this))return;int mode=MediaPrefs.videoMode(this);Intent request=new Intent(this,RecordService.class).setAction(RecordService.VIDEO).putExtra("video_mode",mode).putExtra("screen",mode!=1).putExtra("mic",MediaPrefs.videoAudio(this)!=0).putExtra("rotation",getWindowManager().getDefaultDisplay().getRotation());if(consent!=null)request.putExtra("projection",consent).putExtra("resultCode",RESULT_OK);startRecorder(request);}
    private void chooseRecorder(){if(!locked())chooseCaptureMode();}
    private void startSelected(){if(!ReaderAccess.allow(this))return;if(locked())return;if(busy){message("Hãy chờ thao tác tệp hoàn tất trước khi ghi");return;}int mode=prefs.getInt("recorder_mode",0);selectTab(1);if(RecordService.recording||RecordService.starting)return;if(mode==0)startAudio();else if(mode==1)startVideo();else withMicrophone(()->startRecorder(new Intent(this,RecordService.class).setAction(RecordService.START).putExtra("kind","call").putExtra("label","Ghi âm cuộc gọi")));}
    private boolean shortcutAction(Intent intent){String action=intent==null?null:intent.getAction();if(action==null)return false;if(action.startsWith("record_choice_")){if(!ReaderAccess.allow(this))return true;int choice;try{choice=Integer.parseInt(action.substring("record_choice_".length()));}catch(Exception e){return false;}if(choice<0||choice>4)return false;intent.setAction("open");if(busy){message("Hãy chờ thao tác tệp hoàn tất");return true;}startActivity(new Intent(this,QuickRecordActivity.class).setAction("record_choice_"+choice));if(choice>=0)return true;final int selected=choice;Runnable work=()->{if(RecordService.recording||RecordService.starting){selectTab("video".equals(RecordService.activeKind)?2:"call".equals(RecordService.activeKind)?3:1);message("Đang có một phiên ghi. Hãy dừng phiên hiện tại trước.");return;}startRecorder(new Intent(this,RecordService.class).setAction(RecordService.CONTROL));RecordService.applyRecorderChoice(this,selected,true);startSelected();};intent.setAction("open");if(!unlocked&&prefs.contains("pin_hash")){pendingUnlockedAction=work;unlock();}else work.run();return true;}if("shortcut_files".equals(action)){intent.setAction("open");if(locked())return true;if(fullPlayer)closePlayer();history.clear();searchExpanded=false;group=0;page=0;filter="";show(0);return true;}if("shortcut_pause".equals(action)||"shortcut_stop".equals(action)){intent.setAction("open");if(locked())return true;if(RecordService.recording||RecordService.starting){int destination="video".equals(RecordService.activeKind)?2:"call".equals(RecordService.activeKind)?3:1;if("shortcut_stop".equals(action))command(RecordService.STOP);else if(RecordService.recording)command(RecordService.PAUSE);selectTab(destination);}else message("Hiện không có phiên ghi");LauncherShortcuts.update(this);return true;}return false;}
    private void handleAction(Intent intent){if(intent==null)return;if(shortcutAction(intent))return;String action=intent.getAction();String recId=intent.getStringExtra("recording_id");if("play_recording".equals(action)&&RecordingStore.validId(recId)){startRecorder(new Intent(this,RecordService.class).setAction(RecordService.CONTROL));if(!unlocked&&prefs.contains("pin_hash")){pendingUnlockedAction=()->play(recId);unlock();}else play(recId);}else if("edit_recording".equals(action)&&RecordingStore.validId(recId)){startRecorder(new Intent(this,RecordService.class).setAction(RecordService.CONTROL));if(!unlocked&&prefs.contains("pin_hash")){pendingUnlockedAction=()->editAudio(recId);unlock();}else editAudio(recId);}else if("choose_recorder".equals(action))chooseRecorder();else if("start_recorder".equals(action))startSelected();else startRecorder(new Intent(this,RecordService.class).setAction(RecordService.CONTROL));intent.setAction("open");}
    protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);String act=intent==null?null:intent.getAction();if(shortcutAction(intent))return;if("play_recording".equals(act)||"edit_recording".equals(act)){handleAction(intent);return;}if(locked())return;if(Intent.ACTION_MAIN.equals(act)){history.clear();searchExpanded=false;fullPlayer=false;show(captureScreen());}handleAction(intent);}

    private String permissionLabel(String value){return checkSelfPermission(value)==PackageManager.PERMISSION_GRANTED?"Đã cho phép":"Chưa cho phép";}
    private void accessibilityPage(){heading("Trợ năng");body.addView(text("Ba tab: Ghi và quay, Bản ghi, Cài đặt. Trong danh sách bản ghi, vuốt trái hoặc phải để chuyển qua các bản ghi. Đứng trên một bản ghi, chọn Thao tác rồi vuốt lên hoặc xuống để chọn lệnh; chạm hai lần để thực hiện. Mọi lệnh trong menu nhấn giữ đều có trong Thao tác của chính bản ghi. Không có nút Tùy chọn riêng chen giữa các bản ghi. Dùng các cử chỉ sẵn có của trình đọc màn hình; ứng dụng không chặn hoặc thay đổi cử chỉ."));}

    private void developer(){heading("Thông tin nhà phát triển");body.addView(text("Ứng dụng được phát triển bởi Đức Vương và Quyết Thắng"));addButton("Zalo — Nguyễn Viết Thắng — 0388912661",()->openContact("https://zalo.me/0388912661"));addButton("Zalo — Đức Vương — 0396526546",()->openContact("https://zalo.me/0396526546"));addButton("Facebook — Quyết Thắng",()->openContact("https://www.facebook.com/share/1CbR4HNqgc/"));addButton("Facebook — Đức Vương",()->openContact("https://www.facebook.com/share/19xCg8ELvv/"));}
    private void openContact(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){message("Chưa có ứng dụng để mở liên kết liên hệ");}}

    private void setLabel(TextView view,CharSequence value){if(!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
    private void updateHome(){if(fullPlayer||tab<1||tab>3)return;boolean active=RecordService.recording||RecordService.starting;if(active!=renderedActive||(active&&captureScreen()!=renderedMode)||(pause==null&&RecordService.recording)){show(captureScreen());return;}if(state!=null)setLabel(state,active?RecordService.message:"Sẵn sàng");if(time!=null)setLabel(time,clock(active?RecordService.durationMs:0));if(pause!=null){setLabel(pause,RecordService.paused?"Tiếp tục ghi":"Tạm dừng ghi");pause.setContentDescription(pause.getText());}if(arm!=null){setLabel(arm,RecordService.autoCallEnabled(this)?"Tắt ghi cuộc gọi tự động":"Bật ghi cuộc gọi tự động");arm.setContentDescription(arm.getText());}}

    private final Runnable tick=new Runnable(){public void run(){updateHome();if(dock!=null)dock.tick();handler.postDelayed(this,500);}};
    private void command(String action){try{startService(new Intent(this,RecordService.class).setAction(action));}catch(Exception e){message("Chưa điều khiển được bộ ghi: "+e.getMessage());}}
    private void startRecorder(Intent intent){if(RecordService.CONTROL.equals(intent.getAction())&&!ReaderAccess.enabled(this))return;if(RecordService.newSession(intent.getAction())&&!ReaderAccess.allow(this))return;if(RecordService.CONTROL.equals(intent.getAction())&&!RecordService.visible())return;if(!RecordService.notificationsAllowed(this)){if(!RecordService.CONTROL.equals(intent.getAction()))notice("Cho phép thông báo để điều khiển ghi","Các nút ghi nằm trên thông báo Android. Hãy cho phép thông báo rồi bấm bắt đầu ghi lại.",()->{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},11);else notificationSettings();});return;}try{if(Build.VERSION.SDK_INT>=26)startForegroundService(intent);else startService(intent);if(countdownFor(intent)>0)goHome();}catch(Exception e){message("Android chưa cho mở bộ ghi: "+e.getMessage());}}
    /** Số giây đếm ngược đã cài cho lệnh ghi này (0: không đếm). */
    private int countdownFor(Intent i){String a=i.getAction();String kind;if(RecordService.VIDEO.equals(a))kind="video";else if(RecordService.INTERNAL.equals(a))kind="audio";else if(RecordService.START.equals(a))kind=i.getStringExtra("kind")==null?"call":i.getStringExtra("kind");else return 0;return MediaPrefs.countdown(this,kind);}
    /** Có đếm ngược: về màn hình chính của điện thoại rồi đếm, để màn hình/âm thanh ghi không có giao diện ứng dụng. */
    private void goHome(){try{startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){DebugJournal.failure("go_home",e);}}
    private void withMicrophone(Runnable action){if(!ReaderAccess.allow(this))return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){action.run();return;}
        afterPermission=action;requestPermissions(Build.VERSION.SDK_INT>=33?new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.POST_NOTIFICATIONS}:new String[]{Manifest.permission.RECORD_AUDIO},10);
    }
    public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==56){AutoRecording.restore(this);show(tab);return;}if(request==57){if(checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED)backupSettings();else message("Chưa có quyền lưu cài đặt vào Download");return;}if(request==11){startRecorder(new Intent(this,RecordService.class).setAction(RecordService.CONTROL));show(tab);return;}if(request==13){AutoRecording.restore(this);show(tab);return;}if(request==12){Runnable next=afterPermission;afterPermission=null;if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED&&next!=null)next.run();else message("Chưa có quyền camera");return;}if(request==10){Runnable next=afterPermission;afterPermission=null;if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){if(next!=null)next.run();}else message("Chưa có quyền micro. Bạn có thể cấp lại trong thông tin ứng dụng.");}}
    private void chooseSource(){
        if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi đổi đầu vào.");return;}
        String current=prefs.getString("source","AUTO");
        new SafeBuilder(this).setTitle("Đầu vào âm thanh cuộc gọi").setSingleChoiceItems(CallInputOptions.LABELS,CallInputOptions.index(current),(dialog,which)->{
            String source=CallInputOptions.IDS[which];prefs.edit().putString("source",source).apply();
            DebugJournal.event("settings.call_input","source="+source);dialog.dismiss();show(tab);
        }).setNegativeButton("Đóng",null).show();
    }
    private String sourceLabel(String source){return CallInputOptions.LABELS[CallInputOptions.index(source)];}
    private void library(){
        heading("Bản ghi");
        LinearLayout tools=new LinearLayout(this);tools.setGravity(Gravity.CENTER_VERTICAL);
        searchInput=new EditText(this);searchInput.setId(R.id.toolbar_search_input);searchInput.setSingleLine(true);searchInput.setTextSize(16);searchInput.setTextColor(appearance.ink);searchInput.setHintTextColor(appearance.secondary);searchInput.setHint("Tìm bản ghi");searchInput.setContentDescription("Tìm bản ghi");searchInput.setText(filter);searchInput.setPadding(dp(12),dp(12),dp(12),dp(12));searchInput.setBackground(appearance.shape(appearance.surface,16));searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);searchInput.setOnEditorActionListener((v,action,event)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH||(event!=null&&event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER)){filter=searchInput.getText().toString().trim();page=0;searchExpanded=false;nextFileFocus="";((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(searchInput.getWindowToken(),0);show(0);return true;}return false;});tools.addView(searchInput,new LinearLayout.LayoutParams(0,-2,1));body.addView(tools);
        addButton("Lọc: "+new String[]{"Tất cả","Âm thanh","Video","Cuộc gọi","Yêu thích"}[Math.max(0,Math.min(4,group))],()->new SafeBuilder(this).setTitle("Lọc bản ghi").setSingleChoiceItems(new String[]{"Tất cả","Âm thanh","Video","Cuộc gọi","Yêu thích"},group,(d,n)->{group=n;page=0;nextFileFocus="";d.dismiss();show(0);}).setNegativeButton("Đóng",null).show());
        addButton("Sắp xếp bản ghi",this::more);
        if(!filter.isEmpty()){body.addView(text("Kết quả tìm: "+filter));addButton("Xóa bộ lọc tìm kiếm",()->{filter="";page=0;show(0);});}
        List<JSONObject> rows=new ArrayList<>();String needle=filter.toLowerCase(Locale.ROOT);boolean searchTranscript=prefs.getBoolean("search_in_transcript",true);
        for(JSONObject item:store.list())if((group==0||group==4&&item.optBoolean("star")||group>=1&&group<=3&&RecordingStore.kind(item).equals(new String[]{"","audio","video","call"}[group])) && RecorderAssist.matchesSearch(item,needle,searchTranscript))rows.add(item);
        final int order=prefs.getInt("library_sort",1);final java.text.Collator collator=java.text.Collator.getInstance(new Locale("vi","VN"));collator.setStrength(java.text.Collator.PRIMARY);Collections.sort(rows,(a,b)->{int compared;if(order==0)compared=collator.compare(a.optString("title"),b.optString("title"));else if(order==2)compared=Long.compare(a.optLong("created"),b.optLong("created"));else if(order==3){compared=Boolean.compare(b.optBoolean("star"),a.optBoolean("star"));if(compared==0)compared=Long.compare(b.optLong("created"),a.optLong("created"));}else compared=Long.compare(b.optLong("created"),a.optLong("created"));return compared!=0?compared:a.optString("id").compareTo(b.optString("id"));});
        int oldIndex=visibleIds.indexOf(focusedFile);visibleIds=new ArrayList<>();for(JSONObject row:rows)visibleIds.add(row.optString("id"));if(!focusedFile.isEmpty()&&!visibleIds.contains(focusedFile))focusedFile=visibleIds.isEmpty()?"":visibleIds.get(Math.max(0,Math.min(oldIndex,visibleIds.size()-1)));
        int pages=Math.max(1,(rows.size()+19)/20);if(!focusedFile.isEmpty())page=Math.max(0,visibleIds.indexOf(focusedFile))/20;page=Math.max(0,Math.min(page,pages-1));body.addView(text(rows.size()+" bản ghi. Trang "+(page+1)+" trên "+pages));
        SimpleDateFormat date=new SimpleDateFormat("HH:mm dd/MM/yyyy",new Locale("vi","VN"));
        for(JSONObject item:rows.subList(Math.min(rows.size(),page*20),Math.min(rows.size(),page*20+20))){
            long matchMs=needle.isEmpty()?-1L:RecorderAssist.findMatchTimestampMs(item,needle,searchTranscript);
            String label=(item.optBoolean("star")?"Yêu thích. ":"")+item.optString("title","Bản ghi")+". "+duration(item.optLong("duration"))+". "+date.format(new Date(item.optLong("created")))+(matchMs>=0L?". Khớp lời thoại tại "+duration(matchMs):"")+(item.optBoolean("quiet")?". Tín hiệu yếu hoặc im lặng":"")+(item.optBoolean("interrupted")?". Được khôi phục sau gián đoạn":"");
            String id=item.optString("id");Runnable openAction=matchMs>0L?()->playAt(id,matchMs):()->play(id);
            Button file=button(label,openAction);file.setId(R.id.file_item);file.setTag(id);file.setOnLongClickListener(v->{recordActions(id);return true;});
            AccessibleActions accessible=new AccessibleActions().withoutLongClick();
            for(RecorderFileActions.Action action:RecorderFileActions.forFile(item.optBoolean("star"),FileVault.protectedFile(this,id)))accessible.add(fileActionId(action.command),action.label,()->performFileAction(id,action.command,openAction));
            file.setAccessibilityDelegate(accessible);file.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);file.setTextSize(16);LinearLayout.LayoutParams fileLp=new LinearLayout.LayoutParams(-1,-2);fileLp.bottomMargin=dp(10);body.addView(file,fileLp);
        }
        if(rows.isEmpty())body.addView(text("Chưa có bản ghi phù hợp. Bản ghi đang thực hiện chỉ xuất hiện sau khi dừng và lưu."));
        if(page>0)addButton("Trang trước",()->{page--;nextFileFocus="";show(0);});if(page+1<pages)addButton("Trang sau",()->{page++;nextFileFocus="";show(0);});

    }
    private void toggleFavorite(String id){try{JSONObject row=store.read(id);store.save(row.put("star",!row.optBoolean("star")));show(tab);}catch(Exception e){message("Không lưu được yêu thích");}}
    private int fileActionId(RecorderFileActions.Command command){switch(command){case PLAY:return android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK;case RENAME:return R.id.action_rename;case EDIT:return R.id.action_edit_file;case SHARE:return R.id.action_share;case FAVORITE:return R.id.action_favorite;case PIN:return R.id.action_pin_file;case BACKUP:return R.id.action_cloud_backup;case EXPORT:return R.id.action_setting_30;case INFO:return R.id.action_setting_31;case SAVE_NOTE:return R.id.action_setting_32;case OUTPUT:return R.id.action_setting_33;default:return R.id.action_delete;}}
    private void recordActions(String id){try{focusedFile=id;libraryScroll=contentScroll.getScrollY();JSONObject row=store.read(id);List<RecorderFileActions.Action> actions=RecorderFileActions.forFile(row.optBoolean("star"),FileVault.protectedFile(this,id));String[] labels=new String[actions.size()];for(int n=0;n<labels.length;n++)labels[n]=actions.get(n).label;new SafeBuilder(this).setTitle(row.optString("title")).setItems(labels,(d,n)->performFileAction(id,actions.get(n).command,()->play(id))).setNegativeButton("Đóng",null).show();}catch(Exception e){message("Không mở được tệp");}}
    private void performFileAction(String id,RecorderFileActions.Command command,Runnable open){focusedFile=id;libraryScroll=contentScroll==null?0:contentScroll.getScrollY();switch(command){
        case PLAY:open.run();break;
        case RENAME:withFile(id,()->edit(id));break;
        case EDIT:editAudio(id);break;
        case SHARE:shareFile(id);break;
        case FAVORITE:toggleFavorite(id);break;
        case PIN:filePin(id);break;
        case BACKUP:backupOne(id);break;
        case EXPORT:withFile(id,()->exportFile(id));break;
        case INFO:withFile(id,()->fileInformation(id));break;
        case SAVE_NOTE:withFile(id,()->saveFileNote(id));break;
        case OUTPUT:message("Đầu ra âm thanh: "+RecorderHostBridge.cycleAudioOutput(this));break;
        case DELETE:deleteRecording(id);break;
    }}
    private void exportFile(String id) {
        prepareFiles(Collections.singletonList(id), true);
    }
    private void prepareFiles(List<String> ids, boolean export) {
        if (busy) { message("Hãy chờ thao tác tệp đang chạy"); return; }
        busy = true;
        Toast.makeText(this,"Đang chuẩn bị tệp",Toast.LENGTH_SHORT).show();
        ShareFlow.prepare(this, ids, uris -> {
            busy = false;
            if (!resumed || isFinishing() || isDestroyed() || (!unlocked && prefs.contains("pin_hash"))) {
                ShareFlow.discard(uris);
                if (!resumed) FileVault.lockAll();
                return;
            }
            if (uris.isEmpty()) { message("Không chuẩn bị được tệp. Kiểm tra mã PIN và dung lượng trống."); return; }
            if (export) {
                exportGrant = uris.get(0);
                exportId = ids.get(0);
                document(ShareGrants.mime(this,exportGrant),ShareGrants.name(this,exportGrant),20);
            } else {
                try { ShareFlow.send(this, uris); }
                catch (RuntimeException error) { ShareFlow.discard(uris); message("Chưa mở được trình chia sẻ"); }
            }
        });
    }
    private void fileInformation(String id){try{JSONObject row=store.read(id);message(row.optString("title")+"\n"+duration(row.optLong("duration"))+"\n"+store.extension(id).toUpperCase(Locale.ROOT)+(FileVault.protectedFile(this,id)?"\nĐã mã hóa bằng PIN":""));}catch(Exception e){message("Không đọc được thông tin tệp");}}
    private void saveFileNote(String id){try{JSONObject row=store.read(id);String title=row.optString("title","Bản ghi");StringBuilder note=new StringBuilder(title).append("\nThời lượng: ").append(duration(row.optLong("duration"))).append("\nĐịnh dạng: ").append(store.extension(id).toUpperCase(Locale.ROOT));String text=row.optString("note","").trim();if(!text.isEmpty())note.append("\n\nGhi chú:\n").append(text);message(RecorderHostBridge.saveToEditorDocument(this,title,note.toString())?"Đã lưu sang Trình soạn thảo Meridian":"Không lưu được sang Trình soạn thảo");}catch(Exception e){message("Không đọc được ghi chú");}}

    private void shareFile(String id){shareFiles(Collections.singletonList(id));}
    private void deleteRecording(String id){if(FileVault.protectedFile(this,id)&&!FileVault.unlocked(this,id)){withFile(id,()->deleteRecording(id));return;}if(busy){message("Đang xử lý tệp, hãy chờ hoàn tất");return;}new SafeBuilder(this).setTitle("Xóa bản ghi?").setMessage("Xóa tệp và ghi chú trong ứng dụng.").setNegativeButton("Giữ lại",null).setPositiveButton("Xóa",(a,b)->{if(dock.id().equals(id))dock.stop();int at=visibleIds.indexOf(id);store.delete(id);nextFileFocus=visibleIds.size()>1?visibleIds.get(at>=0&&at+1<visibleIds.size()?at+1:Math.max(0,at-1)):"";show(0);}).show();}
    private void edit(String id){if(FileVault.protectedFile(this,id)&&!FileVault.unlocked(this,id)){withFile(id,()->edit(id));return;}try{
        JSONObject item=store.read(id);LinearLayout box=column();EditText title=new EditText(this),note=new EditText(this);title.setText(item.optString("title"));title.setHint("Tên bản ghi");title.setContentDescription("Tên bản ghi");note.setText(item.optString("note"));note.setHint("Ghi chú");note.setContentDescription("Ghi chú bản ghi");title.setTextSize(21);note.setTextSize(21);box.addView(title);box.addView(note);
        new SafeBuilder(this).setTitle("Tên và ghi chú").setView(scrolling(box)).setNegativeButton("Hủy",null).setPositiveButton("Lưu",(d,w)->{try{String name=title.getText().toString().trim();store.save(item.put("title",name.isEmpty()?"Bản ghi":name.substring(0,Math.min(120,name.length()))).put("note",note.getText().toString().substring(0,Math.min(4000,note.length()))));show(0);}catch(Exception e){message("Không lưu được ghi chú");}}).show();
    }catch(Exception e){message("Không đọc được thông tin bản ghi");}}
    private void play(String id){withFile(id,()->playUnlocked(id));}
    private void playAt(String id,long targetMs){withFile(id,()->{playUnlocked(id);if(targetMs>0L)handler.postDelayed(()->{if(dock!=null&&dock.active()&&id.equals(dock.id()))dock.seekTo(targetMs);},450L);});}
    private void playUnlocked(String id){if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi phát lại");return;}List<String> ids=new ArrayList<>(visibleIds);if(!ids.contains(id)){ids.clear();for(JSONObject row:store.list())ids.add(row.optString("id"));}if(!fullPlayer)playerOrigin=snapshot();dock.play(id,ids);if(store.mime(id).startsWith("video/")){fullPlayer=true;showPlayer();}}
    private void choosePlaybackSpeed(){new SafeBuilder(this).setTitle("Tốc độ phát").setItems(new String[]{"0,5 lần","0,75 lần","1 lần","1,25 lần","1,5 lần","2 lần"},(d,n)->dock.speed(new float[]{.5f,.75f,1,1.25f,1.5f,2}[n])).setNegativeButton("Đóng",null).show();}
    private void stopPlayer(){boolean wasFull=fullPlayer;fullPlayer=false;if(dock!=null)dock.stop();if(wasFull){ScreenState origin=playerOrigin;playerOrigin=null;restore(origin);}}
    private void intOption(String title,String key,String[] labels,int[] values,int fallback){int selected=0,current=prefs.getInt(key,fallback);for(int i=0;i<values.length;i++)if(values[i]==current)selected=i;String[] display=labels.clone();display[selected]+=" — đã chọn";new SafeBuilder(this).setTitle(title).setSingleChoiceItems(display,selected,(d,n)->{prefs.edit().putInt(key,values[n]).apply();DebugJournal.event("settings.choice",key+"="+values[n]);d.dismiss();show(tab);}).setNegativeButton("Đóng",null).show();}
    private void stringOption(String title,String key,String[] labels,String[] values,String fallback){String current=prefs.getString(key,fallback);int selected=0;for(int i=0;i<values.length;i++)if(values[i].equals(current))selected=i;String[] display=labels.clone();display[selected]+=" — đã chọn";new SafeBuilder(this).setTitle(title).setSingleChoiceItems(display,selected,(d,n)->{prefs.edit().putString(key,values[n]).apply();DebugJournal.event("settings.choice",key+"="+values[n]);d.dismiss();show(tab);}).setNegativeButton("Đóng",null).show();}
    private String preferredName(String scope){int id=prefs.getInt(scope+"_device",0);if(id==0)return "Mặc định";for(android.media.AudioDeviceInfo device:((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).getDevices(android.media.AudioManager.GET_DEVICES_INPUTS))if(device.getId()==id)return device.getProductName().toString();return "Thiết bị đã ngắt; dùng mặc định";}
    private void preferredDevice(String scope){android.media.AudioDeviceInfo[] devices=((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).getDevices(android.media.AudioManager.GET_DEVICES_INPUTS);String[] labels=new String[devices.length+1];int[] ids=new int[devices.length+1];labels[0]="Mặc định hệ thống";for(int i=0;i<devices.length;i++){labels[i+1]=devices[i].getProductName()+" (thiết bị "+(i+1)+")";ids[i+1]=devices[i].getId();}intOption("Thiết bị micro ưu tiên",scope+"_device",labels,ids,0);}
    private void microphoneSource(String scope){List<String> labels=new ArrayList<>(java.util.Arrays.asList("Micro","Quay phim","Nhận dạng giọng nói","Giao tiếp giọng nói"));List<Integer> values=new ArrayList<>(java.util.Arrays.asList(1,5,6,7));if(Build.VERSION.SDK_INT>=24){labels.add("Không xử lý (raw)");values.add(9);}if(Build.VERSION.SDK_INT>=29){labels.add("Biểu diễn giọng nói");values.add(10);}int[] ids=new int[values.size()];for(int n=0;n<ids.length;n++)ids[n]=values.get(n);intOption("Chế độ nguồn micro",("video".equals(scope)?"video_source":"mic_source"),labels.toArray(new String[0]),ids,1);}
    private void processing(String scope){boolean noise=prefs.getBoolean(scope+"_noise",false),agc=prefs.getBoolean(scope+"_agc",false);int selected=(noise?1:0)+(agc?2:0);String[] labels={"Không yêu cầu xử lý","Lọc tạp âm","Tự cân bằng âm lượng","Lọc tạp và cân bằng âm lượng"};labels[selected]+=" — đã chọn";new SafeBuilder(this).setTitle("Xử lý đầu vào bằng hệ thống").setSingleChoiceItems(labels,selected,(d,n)->{prefs.edit().putBoolean(scope+"_noise",(n&1)!=0).putBoolean(scope+"_agc",(n&2)!=0).apply();d.dismiss();show(tab);}).setMessage("Chỉ áp dụng cho nguồn micro khi thiết bị hỗ trợ. Thông tin tệp ghi bộ xử lý thực tế.").setNegativeButton("Đóng",null).show();}
    private void audioSettings(){heading("Cài đặt ghi âm");int source=MediaPrefs.audioSource(this);addButton("Nguồn âm thanh: "+new String[]{"Micro","Âm thanh thiết bị","Thiết bị và micro"}[Math.min(2,source)],()->intOption("Nguồn âm thanh","audio_source_type",Build.VERSION.SDK_INT>=29?new String[]{"Micro","Âm thanh thiết bị","Âm thanh thiết bị và micro"}:new String[]{"Micro"},Build.VERSION.SDK_INT>=29?new int[]{0,1,2}:new int[]{0},0));
        String format=MediaPrefs.extension(this,false);addButton("Định dạng âm thanh: "+("wav".equals(format)?"WAV PCM":"M4A AAC"),()->stringOption("Định dạng âm thanh","audio_format",new String[]{"WAV PCM","M4A AAC"},new String[]{"wav","m4a"},"wav"));
        addButton("Tốc độ bit (kbps): "+("wav".equals(format)?(prefs.getInt("audio_rate",16000)*16/1000)+" (PCM)":prefs.getInt("audio_bitrate",128)),()->{if("wav".equals(MediaPrefs.extension(this,false)))message("WAV PCM có tốc độ bit theo tần số lấy mẫu và PCM 16 bit đơn kênh. Chọn M4A AAC để đặt bitrate nén.");else intOption("Tốc độ bit ghi âm (kbps)","audio_bitrate",new String[]{"64","96","128","192","256"},new int[]{64,96,128,192,256},128);});
        addButton("Tốc độ lấy mẫu: "+prefs.getInt("audio_rate",16000)+" Hz",()->intOption("Tốc độ lấy mẫu ghi âm","audio_rate",new String[]{"8 kHz","16 kHz","22,05 kHz","32 kHz","44,1 kHz","48 kHz"},new int[]{8000,16000,22050,32000,44100,48000},16000));
        addButton("Chế độ nguồn micro",()->microphoneSource("audio"));addButton("Xử lý đầu vào bằng hệ thống",()->processing("audio"));addButton("Tự chia tệp khi ghi bằng micro: "+(prefs.getInt("audio_split_seconds",0)==0?"Tắt":prefs.getInt("audio_split_seconds",0)+" giây"),()->intOption("Tự chia tệp ghi micro","audio_split_seconds",new String[]{"Tắt","30 giây","1 phút","5 phút","10 phút","15 phút","30 phút","60 phút"},new int[]{0,30,60,300,600,900,1800,3600},0));addButton("Tăng âm lượng: "+prefs.getInt("audio_gain",0)+" dB",()->intOption("Tăng âm lượng ghi âm","audio_gain",new String[]{"Giữ nguyên","3 dB","6 dB","9 dB","12 dB"},new int[]{0,3,6,9,12},0));}
    private void videoSettings(){int mode=MediaPrefs.videoMode(this);heading("Cài đặt video");settingSwitch("Cho phép quay màn hình và video khi màn hình tắt","video_screen_off",null);settingSwitch("Điều chỉnh độ sáng màn hình về 50% khi quay màn hình","screen_brightness",()->{if(!ScreenLight.allowed(this)){prefs.edit().putBoolean("screen_brightness",false).apply();startActivityForResult(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,Uri.parse("package:"+getPackageName())),63);}});if(prefs.getBoolean("screen_brightness",false))body.addView(text("Độ sáng được khôi phục khi tạm dừng hoặc dừng. Nếu trình đọc đang bật màn che, hãy tắt màn che bằng lệnh của trình đọc trước khi quay; Android không cho ứng dụng khác tự tắt chế độ này."));addButton("Độ phân giải video tối đa: "+prefs.getInt("video_height",720)+"p",()->intOption("Độ phân giải video","video_height",new String[]{"480p","720p","1080p"},new int[]{480,720,1080},720));addButton("Tốc độ khung hình (FPS): "+prefs.getInt("video_fps",30),()->intOption("Tốc độ khung hình","video_fps",new String[]{"24 FPS","30 FPS","60 FPS"},new int[]{24,30,60},30));addButton("Tốc độ bit video: "+prefs.getInt("video_mbps",4)+" Mbps",()->intOption("Tốc độ bit video","video_mbps",new String[]{"2 Mbps","4 Mbps","8 Mbps","16 Mbps"},new int[]{2,4,8,16},4));
        addButton("Định dạng vùng chứa video: "+MediaPrefs.extension(this,true).toUpperCase(Locale.ROOT),()->{List<String> labels=new ArrayList<>(),values=new ArrayList<>();labels.add("MP4");values.add("mp4");if(Build.VERSION.SDK_INT>=26){labels.add("3GP");values.add("3gp");}if(Build.VERSION.SDK_INT>=29&&MediaPrefs.encoder("video/x-vnd.on2.vp8")&&(MediaPrefs.videoAudio(this)==0||MediaPrefs.encoder("audio/opus"))){labels.add("WebM (VP8/Opus)");values.add("webm");}stringOption("Định dạng vùng chứa video","video_container",labels.toArray(new String[0]),values.toArray(new String[0]),"mp4");});
        addButton("Nguồn âm thanh khi quay: "+new String[]{"Không tiếng","Micro","Âm thanh thiết bị","Thiết bị và micro"}[Math.max(0,Math.min(3,MediaPrefs.videoAudio(this)))],()->intOption("Nguồn âm thanh khi quay","video_audio_type",Build.VERSION.SDK_INT>=29?new String[]{"Không tiếng","Micro","Âm thanh thiết bị","Thiết bị và micro"}:new String[]{"Không tiếng","Micro"},Build.VERSION.SDK_INT>=29?new int[]{0,1,2,3}:new int[]{0,1},1));addButton("Tốc độ bitrate âm thanh: "+prefs.getInt("video_audio_kbps",96)+" kbps",()->intOption("Bitrate âm thanh video","video_audio_kbps",new String[]{"64 kbps","96 kbps","128 kbps","192 kbps","256 kbps"},new int[]{64,96,128,192,256},96));
        if(mode!=0){addButton("Camera: "+(prefs.getBoolean("front",false)?"Trước":"Sau"),()->{prefs.edit().putBoolean("front",!prefs.getBoolean("front",false)).apply();redrawPage();});addButton("Đèn camera: "+(prefs.getBoolean("video_torch",false)?"Bật nếu có":"Tắt"),()->{prefs.edit().putBoolean("video_torch",!prefs.getBoolean("video_torch",false)).apply();redrawPage();});addButton("Thu phóng: "+prefs.getInt("video_zoom",1)+" lần",()->intOption("Thu phóng camera","video_zoom",new String[]{"1 lần","2 lần","3 lần"},new int[]{1,2,3},1));localSwitch("Cảnh báo lệch khung hình, quá tối hoặc che ống kính",prefs.getBoolean("camera_framing_assist",true),value->prefs.edit().putBoolean("camera_framing_assist",value).apply());}}
    private void chooseCallOutput() {
        int[] rates = {64,96,128,192};
        String[] choices = {"M4A, 64 kbps","M4A, 96 kbps","M4A, 128 kbps","M4A, 192 kbps","WAV không nén"};
        int current = rates.length;
        if ("m4a".equals(CallOutput.format(this))) {
            for (int i = 0; i < rates.length; i++) if (CallOutput.bitrate(this) == rates[i]*1000) current = i;
        }
        choices[current] += " — đã chọn";
        new SafeBuilder(this).setTitle("Định dạng ghi âm cuộc gọi").setSingleChoiceItems(choices,current,(d,n)->{
            SharedPreferences.Editor edit = prefs.edit();
            if (n == rates.length) edit.putString("call_format","wav");
            else edit.putString("call_format","m4a").putInt("call_bitrate",rates[n]);
            edit.apply();
            d.dismiss();
            show(tab);
        }).setNegativeButton("Đóng",null).show();
    }
    private void callSettings(){heading("Ghi âm cuộc gọi");
        String[] directions = CallDirectionPolicy.CHOICES;
        addButton("Chiều cuộc gọi: " + directions[CallDirections.filter(this)],
                () -> intOption("Lọc khi ghi tay và tự động", CallDirectionPolicy.KEY, directions, new int[]{0,1,2,3}, 0));
        String format = "wav".equals(CallOutput.format(this)) ? "WAV" : "M4A, " + CallOutput.bitrate(this) / 1000 + " kbps";
        addButton("Lưu, xuất và chia sẻ: " + format, this::chooseCallOutput);
        addButton("Khung giờ ghi cuộc gọi tự động",()->navigate(SCHEDULE));localSwitch("Đặt tên tệp theo tên hoặc số người gọi",prefs.getBoolean("caller_in_filename",true),value->prefs.edit().putBoolean("caller_in_filename",value).apply());body.addView(text("Tên hoặc số người gọi được nhận trực tiếp qua trình đọc màn hình Meridian."));addButton("Đầu vào âm thanh: "+sourceLabel(prefs.getString("source","AUTO")),this::chooseSource);
        int speaker = CallInputOptions.speakerPolicy(prefs.getInt(CallInputOptions.SPEAKER_KEY, 0), true, true, false);
        addButton("Loa ngoài khi Tự động không tìm được đường thu hai chiều: " + CallInputOptions.SPEAKER_LABELS[speaker],
                () -> intOption("Loa ngoài khi không có đường thu hai chiều", CallInputOptions.SPEAKER_KEY,
                        CallInputOptions.SPEAKER_LABELS, new int[]{0, 1, 2}, 0));
        body.addView(text("Loa ngoài có thể giúp micro thu tiếng bên kia. Người ở gần sẽ nghe được cuộc gọi. Không tự chuyển khi dùng tai nghe."));
        body.addView(text("Chia sẻ màn hình cần đồng ý cho từng cuộc gọi. Âm thanh ứng dụng bị Android bảo vệ có thể không thu được. Đường ADB nâng cao cần ghép nối trước."));addButton("Tăng âm lượng: "+prefs.getInt("call_gain",0)+" dB",()->intOption("Tăng âm cuộc gọi","call_gain",new String[]{"Giữ nguyên","3 dB","6 dB","9 dB","12 dB"},new int[]{0,3,6,9,12},0));addButton("Hiệu chỉnh âm thanh đầu vào",()->navigate(CALL_DSP));addButton("Lọc người gọi cụ thể",()->navigate(CALL_RULES));addButton("Đợi cuộc gọi ổn định",()->intOption("Đợi cuộc gọi ổn định","call_delay_ms",new String[]{"Ngay lập tức","0,5 giây","1 giây","1,5 giây","2 giây","3 giây","5 giây"},new int[]{0,500,1000,1500,2000,3000,5000},1500));if(CallInputOptions.remote(prefs.getString("source","AUTO")))addButton("Kết nối ADB hoặc Shizuku",this::adbSetup);}
    private void reviewPending(){if(!resumed||isFinishing()||fullPlayer||searchExpanded||reviewShowing||RecordService.recording||RecordService.starting||(!unlocked&&prefs.contains("pin_hash")))return;try{String value=prefs.getString("pending_review","");if(value.isEmpty())return;org.json.JSONArray array=new org.json.JSONArray(value);List<String> ids=new ArrayList<>();for(int n=0;n<array.length();n++){String id=array.getString(n);if(RecordingStore.validId(id)&&store.media(id).isFile())ids.add(id);}if(ids.isEmpty())return;for(AlertDialog dialog:dialogs)if(dialog.isShowing()){return;}reviewShowing=true;String type=prefs.getString("review_kind","audio");String name="video".equals(type)?"video":"call".equals(type)?"ghi âm cuộc gọi":"ghi âm";
        AlertDialog dialog=new SafeBuilder(this).setTitle("Đã lưu "+name+(ids.size()>1?" — "+ids.size()+" phần":"")).setItems(new String[]{"Mở danh sách bản ghi","Nghe lại hoặc xem lại","Chia sẻ","Xóa","Chỉnh sửa bản sao"},(d,n)->{reviewShowing=false;if(n==4)editAudio(ids.get(0));else if(n==1){play(ids.get(0));}else if(n==2)shareFiles(ids);else if(n==3)new SafeBuilder(this).setTitle("Xóa các tệp vừa ghi?").setNegativeButton("Giữ lại",null).setPositiveButton("Xóa",(a,b)->{for(String id:ids)store.delete(id);show(tab);}).show();else selectTab(0);}).setNegativeButton("Đóng và giữ tệp",null).create();dialog.setOnDismissListener(d->reviewShowing=false);dialog.show();prefs.edit().remove("pending_review").apply();PostRecordDialog.cancelFallbackNotification(this);DebugJournal.event("review.main","shown=true; files="+ids.size());
    }catch(Exception error){DebugJournal.failure("review_main_show",error);reviewShowing=false;}}
    private void shareFiles(List<String> ids) {
        for (String id : ids) {
            if (FileVault.protectedFile(this, id) && !FileVault.unlocked(this, id)) {
                withFile(id, () -> shareFiles(ids));
                return;
            }
        }
        prepareFiles(ids, false);
    }
    private void oldEditAudio(String id){if(!ReaderAccess.allow(this))return;if(busy){message("Đang xử lý tệp, hãy chờ hoàn tất");return;}try{WavEdits.Info info=WavEdits.inspect(store.audio(id));LinearLayout box=column();box.addView(text("Giữ bản gốc; kết quả lưu thành tệp mới."));EditText from=new EditText(this),until=new EditText(this),gain=new EditText(this);int field=0;String[] captions={"Bắt đầu (giây)","Kết thúc (giây)","Thay đổi âm lượng (dB)"};for(EditText input:new EditText[]{from,until,gain}){box.addView(text(captions[field++]));input.setTextSize(21);input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);box.addView(input);}from.setHint("Bắt đầu, giây");from.setContentDescription("Bắt đầu, giây");from.setText("0");until.setHint("Kết thúc, giây");until.setContentDescription("Kết thúc, giây");until.setText(String.format(Locale.ROOT,"%.3f",info.duration()/1000.0));gain.setHint("Thay đổi âm lượng, dB");gain.setContentDescription("Thay đổi âm lượng, dB; từ âm 24 đến 24");gain.setText("0");CheckBox normalize=new CheckBox(this);normalize.setText("Chuẩn hóa mức âm lượng");normalize.setTextSize(20);box.addView(normalize);AlertDialog dialog=new SafeBuilder(this).setTitle("Cắt và chỉnh âm thanh").setView(scrolling(box)).setNegativeButton("Hủy",null).setPositiveButton("Lưu bản sao",null).create();dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{try{long start=Math.round(Double.parseDouble(from.getText().toString().replace(',','.'))*1000),end=Math.round(Double.parseDouble(until.getText().toString().replace(',','.'))*1000);double db=Double.parseDouble(gain.getText().toString().replace(',','.'));if(start<0||end<=start||end>info.duration()||Double.isNaN(db)||Double.isInfinite(db)||db < -24||db>24)throw new IllegalArgumentException();boolean normal=normalize.isChecked();dialog.dismiss();renderAudio(id,start,end,db,normal);}catch(Exception e){until.setError("Nhập thời gian hợp lệ trong tệp và âm lượng từ −24 đến 24 dB");}}));dialog.show();}catch(Exception e){message("Không chỉnh được tệp: "+e.getMessage());}}
    private void renderAudio(String source,long from,long until,double gain,boolean normalize){if(!ReaderAccess.allow(this))return;stopPlayer();busy=true;String id=UUID.randomUUID().toString();File part=new File(store.dir,id+".edit.part");io.execute(()->{String result;try{JSONObject row=store.read(source);long duration=WavEdits.render(store.audio(source),part,from,until,gain,normalize);if(!part.renameTo(store.audio(id)))throw new IOException("Không lưu được bản sao");row.remove("quiet");row.remove("peak");row.remove("error");store.save(row.put("id",id).put("created",System.currentTimeMillis()).put("title",row.optString("title")+" (bản chỉnh sửa)").put("position",0).put("duration",duration).put("edited_from",source).put("normalized",normalize).put("edit_gain_db",gain));result="Đã lưu bản chỉnh sửa. Bản gốc được giữ lại.";}catch(Exception e){part.delete();store.delete(id);result="Không chỉnh được tệp: "+e.getMessage();}String answer=result;runOnUiThread(()->{busy=false;if(!isFinishing()&&!isDestroyed()){show(0);message(answer);}});});}
    private void settings(){heading("Cài đặt");settingsEntry("Âm thanh",AUDIO_SETTINGS);settingsEntry("Video",VIDEO_SETTINGS);settingsEntry("Ghi âm cuộc gọi",CALL_SETTINGS);settingsEntry("Điều khiển và phản hồi",GENERAL);settingsEntry("Phát lại",PLAYBACK_SETTINGS);settingsEntry("Bảo vệ bản ghi",PRIVACY_SETTINGS);settingsEntry("Quản lý bản ghi",FILE_SETTINGS);settingsEntry("Sao lưu và khôi phục",BACKUP);addButton("Hướng dẫn",()->navigate(6));addButton("Thông tin nhà phát triển",()->navigate(8));}
    private void playbackSettings(){heading("Phát lại");addButton("Tốc độ phát",this::choosePlaybackSpeed);localSwitch("Nhảy qua khoảng lặng khi nghe lại",prefs.getBoolean("skip_silence_enabled",true),value->prefs.edit().putBoolean("skip_silence_enabled",value).apply());localSwitch("Tự động phát bản ghi tiếp theo",prefs.getBoolean("play_next",false),value->prefs.edit().putBoolean("play_next",value).apply());addButton("Đổi đầu ra âm thanh",()->message("Đầu ra âm thanh: "+RecorderHostBridge.cycleAudioOutput(this)));}
    private void privacySettings(){heading("Bảo vệ bản ghi");localSwitch("Mở khóa bằng sinh trắc học",prefs.getBoolean("biometric_unlock_enabled",true),value->prefs.edit().putBoolean("biometric_unlock_enabled",value).apply());body.addView(text("Đặt, đổi hoặc gỡ PIN trong Thao tác của từng bản ghi. PIN của tệp bảo vệ cả nội dung đã lưu."));}
    private void fileSettings(){heading("Quản lý bản ghi");localSwitch("Tìm trong nội dung bản chép lời",prefs.getBoolean("search_in_transcript",true),value->prefs.edit().putBoolean("search_in_transcript",value).apply());settingSwitch("Tự động bỏ qua bản ghi ngắn","auto_discard_short",null);if(prefs.getBoolean("auto_discard_short",false))addButton("Ngưỡng bỏ bản ghi ngắn: "+prefs.getInt("auto_discard_seconds",3)+" giây",()->intOption("Ngưỡng bỏ bản ghi ngắn","auto_discard_seconds",new String[]{"3 giây","5 giây","10 giây"},new int[]{3,5,10},3));}

    private java.util.List<Button> settingControls(int screen){LinearLayout previous=body;int previousTab=tab;body=column();tab=screen;try{if(screen==GENERAL)generalSettings();else if(screen==AUDIO_SETTINGS)audioSettings();else if(screen==VIDEO_SETTINGS)videoSettings();else if(screen==CALL_SETTINGS)callSettings();else if(screen==PLAYBACK_SETTINGS)playbackSettings();else if(screen==PRIVACY_SETTINGS)privacySettings();else if(screen==FILE_SETTINGS)fileSettings();else if(screen==BACKUP)backupPage();java.util.List<Button> controls=new ArrayList<>();for(int i=0;i<body.getChildCount();i++)if(body.getChildAt(i) instanceof Button)controls.add((Button)body.getChildAt(i));return controls;}finally{body=previous;tab=previousTab;}}
    private void settingsEntry(String title,int screen){Button entry=button(title,()->navigate(screen));entry.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);AccessibleActions actions=modeActions(new AccessibleActions());java.util.List<Button> controls=settingControls(screen);for(int i=0;i<Math.min(controls.size(),40);i++){Button control=controls.get(i);String label=control.getText().toString();int id=getResources().getIdentifier("action_setting_"+i,"id",getPackageName());actions.add(id,label,control::performClick);}entry.setAccessibilityDelegate(actions);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);body.addView(entry,lp);}

    private void redrawPage(){int scroll=contentScroll==null?0:contentScroll.getScrollY();show(tab);contentScroll.post(()->contentScroll.scrollTo(0,scroll));}
    private void settingSwitch(String label,String key,Runnable enabled){Switch control=new Switch(this);control.setText(label);control.setContentDescription(label);control.setTextSize(16);control.setTextColor(appearance.ink);control.setMinHeight(dp(56));control.setChecked(prefs.getBoolean(key,false));control.setOnCheckedChangeListener((b,value)->{prefs.edit().putBoolean(key,value).apply();DebugJournal.event("settings.toggle",key+"="+value);if(value&&enabled!=null)enabled.run();redrawPage();});body.addView(control,new LinearLayout.LayoutParams(-1,-2));}
    private void effectChoice(boolean vibration){String key=vibration?"vibration_theme":"sound_theme";String[] names=vibration?RecordFeedback.VIBRATION_NAMES:RecordFeedback.SOUND_NAMES;int selected=Math.max(0,Math.min(names.length-1,prefs.getInt(key,0)));String[] labels=names.clone();labels[selected]+=" — đã chọn";new SafeBuilder(this).setTitle(vibration?"Chọn hiệu ứng rung":"Chọn hiệu ứng âm thanh").setSingleChoiceItems(labels,selected,(d,n)->{prefs.edit().putInt(key,n).apply();if(vibration)preview.vibrate(n,0);else preview.sound(n,0);d.dismiss();redrawPage();}).setNegativeButton("Đóng",null).show();}
    private void quietAccess(){pendingQuiet=true;try{startActivityForResult(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),52);}catch(Exception e){pendingQuiet=false;message("Mở Cài đặt Android → Không làm phiền → Quyền truy cập của ứng dụng");}}
    private void generalSettings(){heading("Điều khiển và phản hồi");settingSwitch("Chạm hai lần mặt lưng để dừng ghi âm hoặc quay video","back_tap_stop",()->{android.hardware.SensorManager sensors=(android.hardware.SensorManager)getSystemService(SENSOR_SERVICE);if(sensors.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)==null){prefs.edit().putBoolean("back_tap_stop",false).apply();message("Thiết bị không có cảm biến gia tốc để nhận thao tác này");}});if(prefs.getBoolean("back_tap_stop",false))addButton("Độ nhạy chạm mặt lưng: "+prefs.getInt("back_tap_level",3)+" trên 5",()->intOption("Độ nhạy chạm mặt lưng","back_tap_level",new String[]{"Mức 1 — Rất nhạy","Mức 2 — Nhạy","Mức 3 — Vừa","Mức 4 — Mạnh","Mức 5 — Rất mạnh"},new int[]{1,2,3,4,5},3));localSwitch("Âm đếm từng giây trước khi ghi",prefs.getBoolean("countdown_sound",true),value->prefs.edit().putBoolean("countdown_sound",value).apply());settingSwitch("Lắc điện thoại để dừng ghi âm hoặc quay video","shake_stop",null);if(prefs.getBoolean("shake_stop",false))addButton("Mức độ lắc: "+prefs.getInt("shake_level",3)+" trên 5",()->intOption("Chọn mức độ lắc","shake_level",new String[]{"Mức 1 — Rất nhạy","Mức 2 — Nhạy","Mức 3 — Vừa","Mức 4 — Mạnh","Mức 5 — Rất mạnh"},new int[]{1,2,3,4,5},3));
        settingSwitch("Hiệu ứng rung khi ghi","record_vibrate",()->preview.vibrate(prefs.getInt("vibration_theme",0),0));if(prefs.getBoolean("record_vibrate",false))addButton("Chọn hiệu ứng rung: "+RecordFeedback.VIBRATION_NAMES[Math.max(0,Math.min(4,prefs.getInt("vibration_theme",0)))],()->effectChoice(true));
        settingSwitch("Hiệu ứng âm thanh khi ghi","record_sound",()->preview.sound(prefs.getInt("sound_theme",0),0));if(prefs.getBoolean("record_sound",false))addButton("Chọn hiệu ứng âm thanh: "+RecordFeedback.SOUND_NAMES[Math.max(0,Math.min(5,prefs.getInt("sound_theme",0)))],()->effectChoice(false));
        settingSwitch("Điều chỉnh thông báo khi ghi âm hoặc quay video","record_quiet_enabled",()->{if(!QuietMode.allowed(this)){prefs.edit().putBoolean("record_quiet_enabled",false).apply();notice("Cấp quyền Không làm phiền","Cho phép ứng dụng tạm đổi chế độ âm thanh và khôi phục khi tạm dừng hoặc dừng ghi.",this::quietAccess);}});if(prefs.getBoolean("record_quiet_enabled",false))addButton("Chế độ khi ghi: "+new String[]{"Rung","Im lặng","Không làm phiền"}[Math.max(0,Math.min(2,prefs.getInt("record_quiet_mode",0)))],()->intOption("Chế độ thông báo khi đang ghi","record_quiet_mode",new String[]{"Rung","Im lặng","Không làm phiền"},new int[]{0,1,2},0));
        settingSwitch("Đếm ngược bằng rung tăng dần (không phát tiếng bíp)","haptic_countdown",null);
        localSwitch("Kiểm tra ánh sáng và micro trước khi ghi",prefs.getBoolean("pre_record_check",true),value->prefs.edit().putBoolean("pre_record_check",value).apply());
    }
    private String audioInputName(boolean video){return (video?new String[]{"Không âm thanh","Micro","Âm thanh thiết bị","Micro và âm thanh thiết bị"}:new String[]{"Micro","Âm thanh thiết bị","Micro và âm thanh thiết bị"})[Math.max(0,Math.min(video?3:2,video?MediaPrefs.videoAudio(this):MediaPrefs.audioSource(this)))];}
    private void inputSource(boolean video){String[] labels=video?(Build.VERSION.SDK_INT>=29?new String[]{"Không âm thanh","Micro","Âm thanh thiết bị","Micro và âm thanh thiết bị"}:new String[]{"Không âm thanh","Micro"}):(Build.VERSION.SDK_INT>=29?new String[]{"Micro","Âm thanh thiết bị","Micro và âm thanh thiết bị"}:new String[]{"Micro"});int[] values=new int[labels.length];for(int i=0;i<values.length;i++)values[i]=i;intOption("Nguồn âm thanh đầu vào",video?"video_audio_type":"audio_source_type",labels,values,video?1:0);}
    private void schedulePage(){heading("Khung giờ ghi cuộc gọi tự động");addButton("Không bao giờ"+(!prefs.getBoolean("schedule_enabled",false)?" — đã chọn":""),()->{prefs.edit().putBoolean("schedule_enabled",false).apply();DailySchedule.schedule(this);show(tab);});addButton("Thời gian bắt đầu: "+DailySchedule.time(prefs.getInt("schedule_start",480)),()->scheduleTime(true));addButton("Thời gian kết thúc: "+DailySchedule.time(prefs.getInt("schedule_end",1320)),()->scheduleTime(false));body.addView(text("Lịch lặp hằng ngày theo giờ điện thoại; giờ kết thúc có thể thuộc ngày hôm sau. Cần bật dịch vụ nhận diện cuộc gọi và thông báo để ghi tự động."));}
    private void scheduleTime(boolean start){if(!ReaderAccess.allow(this))return;int value=prefs.getInt(start?"schedule_start":"schedule_end",start?480:1320);new TimePickerDialog(this,(v,h,m)->{if(!ReaderAccess.allow(this))return;int chosen=h*60+m;if(chosen==prefs.getInt(start?"schedule_end":"schedule_start",start?1320:480)){message("Giờ bắt đầu và kết thúc phải khác nhau");return;}prefs.edit().putInt(start?"schedule_start":"schedule_end",chosen).apply();if(!DailySchedule.exactAllowed(this)){notice("Quyền hẹn giờ chính xác","Cho phép Báo thức và lời nhắc để lịch chạy đúng giờ đã chọn.",()->startActivityForResult(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())),55));}else{prefs.edit().putBoolean("schedule_enabled",true).apply();DailySchedule.reconcile(this,true);show(tab);}},value/60,value%60,true).show();}
    private void callDspPage(){heading("Hiệu chỉnh đầu vào cuộc gọi");addButton("Giảm nền: "+prefs.getInt("call_noise",0),()->intOption("Giảm tiếng nền","call_noise",new String[]{"Tắt","Nhẹ","Vừa","Mạnh"},new int[]{0,1,2,3},0));addButton("Lọc tiếng trầm ù: "+prefs.getInt("call_highpass",0)+" Hz",()->intOption("Lọc tiếng trầm ù","call_highpass",new String[]{"Tắt","80 Hz","120 Hz"},new int[]{0,80,120},0));addButton("Lọc ù điện: "+prefs.getInt("call_notch",0)+" Hz",()->intOption("Lọc ù điện","call_notch",new String[]{"Tắt","50 Hz","60 Hz"},new int[]{0,50,60},0));localSwitch("Tự cân bằng mức âm cuộc gọi",prefs.getBoolean("call_agc",true),value->prefs.edit().putBoolean("call_agc",value).apply());settingSwitch("Giới hạn mức âm để giảm rè","call_limiter",null);addButton("Tăng mức âm: "+prefs.getInt("call_gain",0)+" dB",()->intOption("Tăng mức âm cuộc gọi","call_gain",new String[]{"Giữ nguyên","3 dB","6 dB","9 dB","12 dB"},new int[]{0,3,6,9,12},0));}
    private void callerPage(){heading("Lọc người gọi cụ thể");addButton("Chế độ: "+new String[]{"Tất cả người gọi","Chỉ ghi người trong danh sách","Không ghi người trong danh sách"}[Math.max(0,Math.min(2,prefs.getInt("caller_filter",0)))],()->intOption("Lọc người gọi","caller_filter",new String[]{"Tất cả người gọi","Chỉ ghi người trong danh sách","Không ghi người trong danh sách"},new int[]{0,1,2},0));addButton("Sửa danh sách tên hoặc số",()->{EditText input=new EditText(this);input.setText(prefs.getString("caller_rules",""));input.setContentDescription("Mỗi dòng một tên hoặc số; nhiều tên của cùng người cách nhau bằng dấu chấm phẩy");new SafeBuilder(this).setTitle("Người gọi cụ thể").setMessage("Mỗi dòng một tên hoặc số. Có thể ghi nhiều tên khác nhau của cùng người, cách nhau bằng dấu chấm phẩy.").setView(input).setPositiveButton("Lưu",(d,n)->{prefs.edit().putString("caller_rules",input.getText().toString()).apply();show(tab);}).setNegativeButton("Hủy",null).show();});if(prefs.getInt("caller_filter",0)>0)for(String line:CallerRules.allEntries(this)){String key=CallerRules.ruleKey(line);localSwitch((prefs.getInt("caller_filter",0)==1?"Ghi người gọi: ":"Không ghi người gọi: ")+line.split(";")[0],prefs.getBoolean(key,true),value->prefs.edit().putBoolean(key,value).apply());}if(prefs.getInt("caller_filter",0)==2)settingSwitch("Ghi cả khi không xác định được người gọi","caller_unknown",null);body.addView(text("Chỉ đối chiếu tên/số do thông báo cuộc gọi cung cấp, không đọc tin nhắn. Ứng dụng không cung cấp thông tin này sẽ được coi là người gọi không xác định. Chế độ chỉ ghi trong danh sách sẽ bỏ qua người không xác định."));}
    private void withFile(String id,Runnable action){if(!FileVault.protectedFile(this,id)||FileVault.unlocked(this,id)){action.run();return;}EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);input.setContentDescription("PIN 6 ký tự của tệp");AlertDialog dialog=new SafeBuilder(this).setTitle("Mở khóa tệp — PIN 6 ký tự").setView(input).setPositiveButton("Mở khóa",null).setNegativeButton("Hủy",null).create();dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{String pin=input.getText().toString();if(!FileVault.validPin(pin)){input.setError("Nhập đúng 6 ký tự");return;}dialog.getButton(-1).setEnabled(false);io.execute(()->{boolean ok;try{FileVault.unlock(this,id,pin);ok=true;}catch(Exception e){ok=false;}boolean success=ok;runOnUiThread(()->{if(!dialog.isShowing()||!resumed){FileVault.lock(id);dialog.dismiss();return;}dialog.getButton(-1).setEnabled(true);if(success){dialog.dismiss();action.run();}else{input.setError("PIN không đúng hoặc tệp bị hỏng");input.setText("");}});});}));dialog.show();}
    private void filePin(String id){withFile(id,()->{if(FileVault.protectedFile(this,id))new SafeBuilder(this).setTitle("PIN của tệp").setItems(new String[]{"Đổi PIN 6 ký tự","Gỡ PIN của tệp","Khóa lại tệp"},(d,n)->{if(n==0)setFilePin(id);else if(n==1){if(dock!=null&&id.equals(dock.id()))dock.stop();busy=true;io.execute(()->{String result;try{FileVault.remove(this,id);result="Đã gỡ PIN";}catch(Exception e){result="Chưa gỡ được PIN";}String value=result;runOnUiThread(()->{busy=false;if(!resumed)FileVault.lockAll();message(value);show(tab);});});}else{if(dock!=null&&id.equals(dock.id()))dock.stop();FileVault.lock(id);}}).setNegativeButton("Đóng",null).show();else setFilePin(id);});}
    private void setFilePin(String id){LinearLayout box=column();EditText first=new EditText(this),second=new EditText(this);for(EditText input:new EditText[]{first,second}){input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);input.setTextSize(22);box.addView(input);}first.setHint("PIN mới — 6 ký tự");first.setContentDescription("PIN mới — 6 ký tự");second.setHint("Nhập lại PIN");second.setContentDescription("Nhập lại PIN");AlertDialog dialog=new SafeBuilder(this).setTitle("Đặt PIN 6 ký tự").setMessage("PIN gồm đúng 6 ký tự. Quên PIN sẽ không khôi phục được nội dung tệp. Bản xuất hoặc chia sẻ sau khi mở khóa là bản không mã hóa.").setView(box).setPositiveButton("Lưu",null).setNegativeButton("Hủy",null).create();dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{String pin=first.getText().toString();if(!FileVault.validPin(pin)||!pin.equals(second.getText().toString())){second.setError("Hai PIN phải giống nhau và đủ 6 ký tự");return;}dialog.getButton(-1).setEnabled(false);if(dock!=null&&id.equals(dock.id()))dock.stop();busy=true;io.execute(()->{String result;try{FileVault.protect(this,id,pin);result="Đã đặt PIN và mã hóa tệp";}catch(Exception e){result="Chưa đặt được PIN; tệp gốc được giữ lại";}String value=result;runOnUiThread(()->{busy=false;if(!resumed)FileVault.lockAll();dialog.dismiss();show(tab);message(value);});});}));dialog.show();}
    private interface BoolValue{void accept(boolean value);}private interface IntValue{void accept(int value);}
    private interface NumberValue{void set(double value);}
    private void editNumber(String label,double value,NumberValue setter){body.addView(text(label));EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);input.setTextSize(22);input.setText(String.format(Locale.ROOT,"%.2f",value));input.setContentDescription(label);input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence x,int a,int b,int c){}public void onTextChanged(CharSequence x,int a,int b,int c){try{double number=Double.parseDouble(x.toString().replace(',','.'));if(Double.isNaN(number)||Double.isInfinite(number))throw new IllegalArgumentException();setter.set(number);invalidEdits.remove(input);}catch(Exception e){invalidEdits.add(input);}}public void afterTextChanged(android.text.Editable e){}});body.addView(input);}
    private void localSwitch(String name,boolean checked,BoolValue action){Switch input=new Switch(this);input.setText(name);input.setTextSize(16);input.setTextColor(appearance.ink);input.setContentDescription(name);input.setMinHeight(dp(56));input.setChecked(checked);input.setOnCheckedChangeListener((b,value)->action.accept(value));body.addView(input,new LinearLayout.LayoutParams(-1,-2));}
    private void editPick(String title,String[] names,int selected,IntValue action){new SafeBuilder(this).setTitle(title).setSingleChoiceItems(names,selected,(d,n)->{action.accept(n);d.dismiss();show(tab);}).setNegativeButton("Đóng",null).show();}
    private void editAudio(String id){if(!ReaderAccess.allow(this))return;if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi chỉnh sửa tệp");return;}if(busy){message("Hãy chờ thao tác tệp đang chạy");return;}withFile(id,()->{try{editingId=id;editing=new EditOptions();editing.endMs=store.read(id).optLong("duration");navigate(EDITOR);}catch(Exception e){message("Không mở được trình chỉnh sửa");}});}
    private boolean editorReady(){return editing!=null&&!editingId.isEmpty();}
    private boolean editingVideo(){return store.mime(editingId).startsWith("video/");}
    private void editorFooter(){editProgress=text("Bản gốc được giữ nguyên; lưu sẽ tạo tệp hiệu chỉnh mới");editProgress.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(editProgress);saveEditButton=button("Lưu thành tệp hiệu chỉnh mới",this::saveEdited);body.addView(saveEditButton);}
    private void closeEffects(){
        if(effectPreview!=null){effectPreview.close();effectPreview=null;}
    }
    private void openEffects(){if(!ReaderAccess.allow(this))return;
        if(!editorReady()||busy||!foreground)return;
        if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi nghe thử");return;}
        if(!MediaEditor.effectsAllowed(this,editingId)){message("Không dùng hiệu ứng khi ứng dụng hoặc bản ghi được bảo vệ bằng PIN.");return;}
        if(editing.mute){message("Hãy bật âm thanh trong phần chỉnh sửa trước khi nghe thử.");return;}
        try{editing.validate(store.read(editingId).optLong("duration"));}
        catch(Exception e){message("Kiểm tra khoảng thời gian và thông số chỉnh sửa.");return;}
        closeEffects();
        if(dock!=null)dock.stop();
        final String source=editingId;
        effectPreview=new EffectPreview(this,source,editing,options->{
            if(foreground&&source.equals(editingId)&&MediaEditor.effectsAllowed(this,source)
                    &&!RecordService.recording&&!RecordService.starting)saveEdited(options);
        });
        effectPreview.show();
    }
    private void editorPage(){heading("Chọn mục chỉnh sửa");if(!editorReady())return;invalidEdits.clear();try{body.addView(text(store.read(editingId).optString("title")));}catch(Exception ignored){}addButton(editingVideo()?"Cắt thời gian video":"Cắt thời gian hoặc cắt bỏ đoạn âm thanh",()->navigate(EDIT_TRIM));addButton("Tăng cường âm lượng và chuẩn hóa",()->navigate(EDIT_VOLUME));addButton("Tốc độ và cao độ",()->navigate(EDIT_SPEED));addButton("Lọc nhiễu và tiếng ù",()->navigate(EDIT_FILTERS));addButton("Cân bằng âm trầm, trung và cao",()->navigate(EDIT_EQ));addButton("Nén dải động và cổng chống nhiễu",()->navigate(EDIT_DYNAMICS));addButton("Âm thanh vui nhộn",this::openEffects);addButton("Âm tăng giảm dần và tiếng vọng",()->navigate(EDIT_EFFECTS));addButton("Kênh âm thanh và đảo chiều tiếng",()->navigate(EDIT_CHANNELS));if(editingVideo()){addButton("Hình ảnh, cắt khung, lật và xoay video",()->navigate(EDIT_PICTURE));addButton("Đầu ra video và tách âm thanh",()->navigate(EDIT_OUTPUT));}addButton("Nghe hoặc xem lại tệp gốc",()->play(editingId));editorFooter();}
    private void editorSection(){if(!editorReady()){heading("Chỉnh sửa");return;}invalidEdits.clear();switch(tab){
    case EDIT_TRIM:heading("Cắt thời gian");editNumber("Bắt đầu giữ lại, giây",editing.startMs/1000.0,n->editing.startMs=Math.round(n*1000));editNumber("Kết thúc giữ lại, giây",editing.endMs/1000.0,n->editing.endMs=Math.round(n*1000));if(!editingVideo()){localSwitch("Cắt bỏ một đoạn ở bên trong",editing.removeSegment,n->{editing.removeSegment=n;if(n&&editing.removeEndMs<=editing.removeStartMs){long span=editing.endMs-editing.startMs;editing.removeStartMs=editing.startMs+span/3;editing.removeEndMs=editing.startMs+span*2/3;}show(tab);});if(editing.removeSegment){editNumber("Bắt đầu đoạn cần bỏ, giây",editing.removeStartMs/1000.0,n->editing.removeStartMs=Math.round(n*1000));editNumber("Kết thúc đoạn cần bỏ, giây",editing.removeEndMs/1000.0,n->editing.removeEndMs=Math.round(n*1000));}}break;
    case EDIT_VOLUME:heading("Tăng cường âm lượng");editNumber("Mức âm lượng, từ -24 đến 36 dB",editing.gainDb,n->editing.gainDb=n);addButton("Chọn mức tăng âm lượng nhanh",()->editPick("Tăng âm lượng",new String[]{"0 dB","3 dB","6 dB","12 dB","18 dB","24 dB","30 dB","36 dB"},java.util.Arrays.asList(0d,3d,6d,12d,18d,24d,30d,36d).indexOf(editing.gainDb),n->editing.gainDb=new int[]{0,3,6,12,18,24,30,36}[n]));localSwitch("Chuẩn hóa mức âm",editing.normalize,n->editing.normalize=n);localSwitch("Giới hạn đỉnh âm để giảm rè",editing.limiter,n->editing.limiter=n);break;
    case EDIT_SPEED:heading("Tốc độ và cao độ");addButton("Tốc độ: "+editing.speed+" lần",()->editPick("Tốc độ giữ cao độ",new String[]{"0,5 lần","0,75 lần","1 lần","1,25 lần","1,5 lần","1,75 lần","2 lần"},Math.round((editing.speed-.5f)/.25f),n->editing.speed=.5f+n*.25f));editNumber("Cao độ, từ -12 đến 12 bán âm",editing.pitch,n->editing.pitch=n);break;
    case EDIT_FILTERS:heading("Lọc nhiễu và tiếng ù");addButton("Giảm nền: "+editing.noise,()->editPick("Giảm nền",new String[]{"Tắt","Nhẹ","Vừa","Mạnh"},editing.noise,n->editing.noise=n));addButton("Lọc tiếng trầm ù: "+editing.highpass+" Hz",()->editPick("Lọc tiếng trầm ù",new String[]{"Tắt","80 Hz","120 Hz"},editing.highpass==0?0:editing.highpass==80?1:2,n->editing.highpass=new int[]{0,80,120}[n]));addButton("Lọc ù điện: "+editing.notch+" Hz",()->editPick("Lọc ù điện",new String[]{"Tắt","50 Hz","60 Hz"},editing.notch==0?0:editing.notch==50?1:2,n->editing.notch=new int[]{0,50,60}[n]));break;
    case EDIT_EQ:heading("Cân bằng ba dải âm");editNumber("Âm trầm, từ -12 đến 12 dB",editing.bassDb,n->editing.bassDb=n);editNumber("Âm trung, từ -12 đến 12 dB",editing.midDb,n->editing.midDb=n);editNumber("Âm cao, từ -12 đến 12 dB",editing.trebleDb,n->editing.trebleDb=n);break;
    case EDIT_DYNAMICS:heading("Nén dải động và cổng chống nhiễu");localSwitch("Nén dải động",editing.compress,n->{editing.compress=n;show(tab);});if(editing.compress){editNumber("Ngưỡng nén, từ -48 đến -3 dB",editing.thresholdDb,n->editing.thresholdDb=n);editNumber("Tỷ lệ nén, từ 1 đến 12",editing.ratio,n->editing.ratio=n);editNumber("Attack, từ 1 đến 100 mili giây",editing.attackMs,n->editing.attackMs=n);editNumber("Release, từ 20 đến 1000 mili giây",editing.releaseMs,n->editing.releaseMs=n);}localSwitch("Cổng chống nhiễu",editing.gate,n->{editing.gate=n;show(tab);});if(editing.gate)editNumber("Ngưỡng đóng tiếng, từ -80 đến -10 dB",editing.gateDb,n->editing.gateDb=n);break;
    case EDIT_EFFECTS:heading("Âm tăng giảm dần và tiếng vọng");editNumber("Âm tăng dần đầu tệp, giây",editing.fadeInMs/1000.0,n->editing.fadeInMs=(int)Math.max(0,Math.min(10000,n*1000)));editNumber("Âm giảm dần cuối tệp, giây",editing.fadeOutMs/1000.0,n->editing.fadeOutMs=(int)Math.max(0,Math.min(10000,n*1000)));addButton("Tiếng vọng: "+editing.echoMs+" mili giây",()->editPick("Độ trễ tiếng vọng",new String[]{"Tắt","100 mili giây","200 mili giây","350 mili giây","500 mili giây"},java.util.Arrays.asList(0,100,200,350,500).indexOf(editing.echoMs),n->editing.echoMs=new int[]{0,100,200,350,500}[n]));if(editing.echoMs>0)editNumber("Mức tiếng vọng, từ 0 đến 60%",editing.echoWet*100,n->editing.echoWet=n/100);break;
    case EDIT_CHANNELS:heading("Kênh âm thanh");addButton("Kênh âm: "+new String[]{"Giữ nguồn","Mono","Chỉ trái","Chỉ phải","Đổi trái và phải"}[editing.channelMode],()->editPick("Chọn kênh",new String[]{"Giữ nguồn","Trộn về mono","Chỉ kênh trái","Chỉ kênh phải","Đổi trái và phải"},editing.channelMode,n->editing.channelMode=n));localSwitch("Đảo ngược thứ tự âm thanh",editing.reverse,n->editing.reverse=n);break;
    case EDIT_PICTURE:heading("Hiệu chỉnh hình ảnh video");localSwitch("Nén lại video để áp dụng bộ lọc hình ảnh",editing.videoRender,n->{editing.videoRender=n;show(tab);});if(editing.videoRender){localSwitch("Lật trái phải",editing.mirror,n->editing.mirror=n);localSwitch("Đen trắng",editing.gray,n->editing.gray=n);editNumber("Độ sáng, từ -50 đến 50%",editing.brightness*100,n->editing.brightness=n/100);editNumber("Độ tương phản, từ 0,5 đến 2",editing.contrast,n->editing.contrast=n);addButton("Giữ khung trung tâm: "+editing.crop+"%",()->editPick("Khung hình trung tâm",new String[]{"100%","90%","75%","50%"},java.util.Arrays.asList(100,90,75,50).indexOf(editing.crop),n->editing.crop=new int[]{100,90,75,50}[n]));}if(editing.videoRender||!store.extension(editingId).equals("webm"))addButton("Xoay thêm: "+editing.rotation+" độ",()->editPick("Xoay video",new String[]{"0 độ","90 độ","180 độ","270 độ"},editing.rotation/90,n->editing.rotation=n*90));break;
    case EDIT_OUTPUT:heading("Đầu ra video và tách âm thanh");localSwitch("Tách riêng âm thanh ra tệp mới",editing.extract,n->editing.extract=n);localSwitch("Loại bỏ âm thanh khỏi video",editing.mute,n->editing.mute=n);localSwitch("Nén lại MP4 để chỉnh chất lượng đầu ra",editing.videoRender,n->{editing.videoRender=n;show(tab);});if(editing.videoRender){addButton("Độ cao xuất: "+(editing.videoHeight==0?"Theo nguồn":editing.videoHeight+"p"),()->editPick("Độ cao xuất",new String[]{"Theo nguồn","480p","720p","1080p"},java.util.Arrays.asList(0,480,720,1080).indexOf(editing.videoHeight),n->editing.videoHeight=new int[]{0,480,720,1080}[n]));addButton("FPS: "+editing.videoFps,()->editPick("FPS xuất",new String[]{"15","24","30","60"},java.util.Arrays.asList(15,24,30,60).indexOf(editing.videoFps),n->editing.videoFps=new int[]{15,24,30,60}[n]));addButton("Bitrate: "+editing.videoMbps+" Mbps",()->editPick("Bitrate video",new String[]{"2 Mbps","4 Mbps","8 Mbps","16 Mbps"},java.util.Arrays.asList(2,4,8,16).indexOf(editing.videoMbps),n->editing.videoMbps=new int[]{2,4,8,16}[n]));}break;}
    addButton("Áp dụng và trở về danh mục chỉnh sửa",this::onBackPressed);}
    private void saveEdited(){saveEdited(editing);}
    private void saveEdited(EditOptions draft){if(!ReaderAccess.allow(this))return;if(busy)return;if(!invalidEdits.isEmpty()){message("Hãy nhập số hợp lệ trong các ô chỉnh sửa");return;}try{draft.validate(store.read(editingId).optLong("duration"));}catch(Exception e){message("Kiểm tra khoảng thời gian, tốc độ và mức âm");return;}int submittedFrom=tab;String source=editingId;EditOptions options=draft.copy();busy=true;if(saveEditButton!=null)saveEditButton.setEnabled(false);if(editProgress!=null)setLabel(editProgress,"Đang chỉnh sửa, tệp gốc được giữ nguyên");io.execute(()->{String output=null,error=null;try{output=MediaEditor.save(this,source,options);}catch(Exception e){DebugJournal.failure("media_edit",e);error=e.getMessage();}String id=output,reason=error;runOnUiThread(()->{busy=false;if(!resumed)FileVault.lockAll();if(isFinishing())return;if(id==null){if(saveEditButton!=null)saveEditButton.setEnabled(true);if(editProgress!=null)setLabel(editProgress,"Chưa hoàn tất chỉnh sửa");message("Chưa chỉnh sửa được: "+reason+". Tệp gốc được giữ lại.");return;}if(tab==submittedFrom&&source.equals(editingId)&&!fullPlayer){if(!history.isEmpty())restore(history.pop());else show(ownerTab);}new SafeBuilder(this).setTitle("Đã lưu tệp hiệu chỉnh mới").setItems(new String[]{"Nghe hoặc xem lại","Chia sẻ","Đóng"},(d,n)->{if(n==0)play(id);else if(n==1)shareFile(id);}).show();});});}
    private void adbSetup(){if(!ReaderAccess.allow(this))return;
        if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi kết nối nguồn thu.");return;}
        if(Build.VERSION.SDK_INT<31){message("Nguồn shell cần Android 12 trở lên; thu luồng VoIP cần Android 14 trở lên.");return;}
        notice("Kết nối nguồn thu nâng cao","Ứng dụng sẽ xuất chương trình phụ vào Download. Chạy lệnh bằng ADB trên máy tính hoặc terminal đã được cấp quyền Shizuku. Phiên có hiệu lực tối đa 2 giờ và kết thúc khi tắt ghi tự động hoặc ngắt kết nối.",()->withMicrophone(()->{
            if(!CallInputOptions.remote(prefs.getString("source","AUTO")))prefs.edit().putString("source","ADB").apply();
            busy=true;io.execute(()->{String file=null;try(InputStream in=com.google.android.accessibility.talkback.appstore.PluginManager.openAsset(this,"meridian_recorder","recorder-shell.jar");ByteArrayOutputStream out=new ByteArrayOutputStream()){RecordingStore.copy(in,out);file=LogExport.saveNamed(this,out.toByteArray(),"Meridian-recorder-shell-",".jar","application/java-archive");}catch(Exception error){DebugJournal.failure("shell_export",error);}String exported=file;runOnUiThread(()->{busy=false;if(isFinishing())return;if(exported==null){message("Chưa xuất được chương trình phụ. Hãy kiểm tra bộ nhớ và cập nhật Recorder.");return;}showShellPairing(exported);});});
        }));
    }
    private void showShellPairing(String exported){if(!ReaderAccess.allow(this))return;
        String token=UUID.randomUUID().toString(),pkg=getPackageName();prefs.edit().putString("adb_token",token).putLong("adb_until",System.currentTimeMillis()+300000).apply();
        startRecorder(new Intent(this,RecordService.class).setAction(RecordService.ARM));
        String target="/data/local/tmp/meridian-recorder-"+token+".jar";
        String shell="cp /sdcard/"+exported+" "+target+" && chmod 0444 "+target+" && CLASSPATH="+target+" app_process /system/bin vn.ghiam.recorder.shell.RecorderShellMain "+token+" "+pkg;
        LinearLayout box=column();box.addView(text("Đã xuất chương trình phụ vào "+exported+". Mã ghép nối dùng một lần, hết hạn sau 5 phút. Chọn cách chạy đã được cấp quyền trên điện thoại."));
        box.addView(button("Sao chép lệnh cho máy tính ADB",()->copyShellCommand("adb shell '"+shell+"'")));
        box.addView(button("Sao chép lệnh cho terminal Shizuku",()->copyShellCommand(shell)));
        box.addView(text("ADB: kết nối điện thoại với máy tính, chấp nhận kết nối rồi dán lệnh. Shizuku: bật Shizuku và chạy lệnh trong terminal hỗ trợ shell Shizuku, như rish. Bật Shizuku riêng thôi chưa khởi động bộ ghi."));
        box.addView(button("Ngắt kết nối nguồn thu",()->{AudioInputs.disconnect();prefs.edit().remove("adb_token").remove("adb_until").apply();message("Đã ngắt kết nối nguồn thu");}));
        new SafeBuilder(this).setTitle("Ghép nối nguồn thu").setView(box).setNegativeButton("Đóng",null).show();
    }
    private void copyShellCommand(String command){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Lệnh ghép nối Recorder",command));message("Đã sao chép lệnh. Chỉ dán vào terminal tin cậy.");}
    private void help(){heading("Hướng dẫn ghi và quay");body.addView(text("Ghi và quay: chọn một trong năm kiểu ghi, đầu vào và chất lượng rồi bắt đầu. Khi đang ghi có Tạm dừng, Tiếp tục và Dừng và lưu. Ghi cuộc gọi tự động và khung giờ hoạt động nằm trong chế độ cuộc gọi.\n\nBản ghi: tìm theo tên, ghi chú hoặc bản chép lời; lọc và sắp xếp. Vuốt trái hoặc phải qua từng bản ghi. Trong Thao tác của bản ghi, vuốt lên hoặc xuống chọn lệnh rồi chạm hai lần thực hiện. Nhấn giữ mở cùng danh sách lệnh cho người chạm trực tiếp. Không cần chuyển sang nút Tùy chọn.\n\nPhát âm thanh có thanh phát thu gọn phía trên các tab. Mở thanh phát để xem điều khiển đầy đủ. Trở về thu gọn và tạm dừng; bản ghi vẫn giữ vị trí nghe. Video mở trình phát đầy đủ.\n\nChỉnh sửa mở từ từng bản ghi. Các mục cắt, âm lượng, tốc độ, lọc, EQ, nén, hiệu ứng, kênh âm, hình ảnh và đầu ra video giữ nguyên khả năng hiện có. Lưu bản chỉnh sửa tạo tệp mới và giữ bản gốc.\n\nCài đặt tập trung toàn bộ thiết lập trong công cụ này. Quyền đã cấp cho Meridian được dùng lại. Ứng dụng chỉ yêu cầu quyền còn thiếu khi dùng chức năng tương ứng; chia sẻ màn hình cần đồng ý theo từng phiên. Android và ứng dụng cuộc gọi có thể giới hạn âm thanh ghi được.\n\nCác lệnh giọng nói, cử chỉ, thông báo điều khiển và phím tắt của Meridian vẫn hoạt động."));}

    private void accessibility(){try{startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}catch(Exception e){message("Hãy mở Cài đặt Android → Trợ năng");}}
    private void document(String mime,String name,int code){try{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,name);startActivityForResult(i,code);}catch(Exception e){if(code==20){ShareGrants.discard(exportGrant);exportGrant=null;}message("Thiết bị chưa có trình chọn tệp");}}
    private void backupPage(){heading("Sao lưu và khôi phục");addButton("Sao lưu cài đặt vào Download",this::backupSettings);addButton("Khôi phục cài đặt",()->{if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi khôi phục cài đặt");return;}openBackup("application/json",60);});addButton("Sao lưu tất cả tệp tin",this::backupDestination);addButton("Khôi phục tất cả tệp tin",this::restore);}
    private void backupSettings(){if(busy){message("Đang xử lý tệp, xin chờ");return;}if(Build.VERSION.SDK_INT<=28&&checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},57);return;}busy=true;io.execute(()->{String answer;try{answer="Đã lưu cài đặt: "+LogExport.saveNamed(this,SettingsBackup.export(this),"Ghi-am-cai-dat-",".json","application/json");}catch(Exception e){answer="Chưa sao lưu được cài đặt: "+e.getMessage();}String result=answer;runOnUiThread(()->{busy=false;if(!resumed)FileVault.lockAll();message(result);});});}
    private void openBackup(String mime,int code){try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime),code);}catch(Exception e){message("Chưa mở được trình chọn tệp");}}
    private void backupDestination(){new SafeBuilder(this).setTitle("Nơi lưu toàn bộ tệp tin").setItems(new String[]{"Chọn thư mục trên máy","Lưu ZIP vào máy hoặc đám mây"},(d,n)->{if(n==0)try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION),61);}catch(Exception e){message("Thiết bị chưa có trình chọn thư mục");}else backup();}).setNegativeButton("Đóng",null).show();}
    private void backupOne(String id){try{backupId=id;document("application/zip",CallNames.filename(store.read(id).optString("title","Bản ghi"),"zip"),62);}catch(Exception e){message("Chưa chuẩn bị được bản sao lưu");}}
    private void backupResult(int code,Uri uri){if(busy){message("Đang xử lý tệp, xin chờ");return;}if(code==60){if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi khôi phục cài đặt");return;}new SafeBuilder(this).setTitle("Khôi phục các thiết lập?").setMessage("Áp dụng thiết lập từ tệp đã chọn. Các bản ghi và PIN của chúng được giữ nguyên.").setPositiveButton("Khôi phục",(d,n)->performBackupResult(code,uri)).setNegativeButton("Hủy",null).show();}else performBackupResult(code,uri);}
    private void performBackupResult(int code,Uri uri){if(busy)return;busy=true;String selected=backupId;io.execute(()->{String answer;Uri created=null;try{if(code==60){try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Không mở được tệp");SettingsBackup.restore(this,in);}answer="Đã khôi phục cài đặt";}else{Uri destination=uri;if(code==61){String tree=android.provider.DocumentsContract.getTreeDocumentId(uri);Uri parent=android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,tree);String label="Ghi-am-sao-luu-"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());Uri folder=android.provider.DocumentsContract.createDocument(getContentResolver(),parent,android.provider.DocumentsContract.Document.MIME_TYPE_DIR,label);if(folder==null)throw new IOException("Không tạo được thư mục");destination=android.provider.DocumentsContract.createDocument(getContentResolver(),folder,"application/zip",label+".zip");created=destination;if(destination==null)throw new IOException("Không tạo được ZIP");}try(OutputStream out=getContentResolver().openOutputStream(destination,"wt")){if(out==null)throw new IOException("Không mở được nơi lưu");store.backupSelected(out,code==62?java.util.Collections.singleton(selected):null);}answer="Đã sao lưu tệp tin. Bản có PIN vẫn giữ mã hóa trong ZIP.";}}catch(Exception e){if(created!=null)try{android.provider.DocumentsContract.deleteDocument(getContentResolver(),created);}catch(Exception ignored){}answer="Chưa hoàn tất sao lưu hoặc khôi phục: "+e.getMessage();}String value=answer;runOnUiThread(()->{busy=false;if(!resumed)FileVault.lockAll();if(code==60){AutoRecording.restore(this);try{startService(new Intent(this,RecordService.class).setAction("schedule"));}catch(Exception ignored){}}if(!isFinishing()&&!isDestroyed()){if(tab==BACKUP&&!fullPlayer)show(BACKUP);message(value);}});});}
    private void backup(){document("application/zip","Ghi-am-cuoc-goi-sao-luu.zip",21);}
    private void restore(){if(RecordService.recording||RecordService.starting){message("Hãy dừng ghi trước khi nhập bản sao lưu");return;}try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"),22);}catch(Exception e){message("Chưa mở được trình chọn tệp");}}
    protected void onActivityResult(int code,int result,Intent data){super.onActivityResult(code,result,data);if(code==20&&(result!=RESULT_OK||data==null||data.getData()==null)){ShareGrants.discard(exportGrant);exportGrant=null;return;}if(code==30){if(result!=RESULT_OK){finish();return;}show(0);handleAction(getIntent());return;}if(code>=60&&code<=65){if(code==63){prefs.edit().putBoolean("screen_brightness",ScreenLight.allowed(this)).apply();show(tab);}else if(code==64){if(ScreenLight.allowed(this))startVideo();else message("Chưa có quyền điều chỉnh độ sáng");}else if(result==RESULT_OK&&data!=null&&data.getData()!=null)backupResult(code,data.getData());return;}if(code==54){show(tab);return;}if(code==55){if(!ReaderAccess.allow(this))return;if(DailySchedule.exactAllowed(this)){prefs.edit().putBoolean("schedule_enabled",true).apply();DailySchedule.reconcile(this,true);}show(tab);return;}if(code==52){if(pendingQuiet&&QuietMode.allowed(this))prefs.edit().putBoolean("record_quiet_enabled",true).apply();pendingQuiet=false;show(tab);return;}if(code==41){if(Settings.canDrawOverlays(this))startVideo();else message("Chưa có quyền hiển thị camera trên ứng dụng khác");return;}if(code==40){if(result==RESULT_OK&&data!=null){if(pendingInternal)startRecorder(new Intent(this,RecordService.class).setAction(RecordService.INTERNAL).putExtra("kind","audio").putExtra("label","Ghi âm thiết bị").putExtra("mix",MediaPrefs.audioSource(this)==2).putExtra("projection",data).putExtra("resultCode",result));else launchVideo(data);}pendingInternal=pendingScreen=false;return;}if(result!=RESULT_OK||data==null||data.getData()==null)return;if(busy){message("Một thao tác tệp khác đang chạy; hãy chờ hoàn tất rồi thử lại.");return;}Uri uri=data.getData();String id=exportId;busy=true;message("Đang xử lý tệp, xin chờ…");io.execute(()->{String answer;try{
        if(code==20){if(exportGrant==null)throw new IOException("Hãy xuất lại tệp");try(InputStream in=new FileInputStream(ShareGrants.file(this,exportGrant));OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Không mở được tệp đích");RecordingStore.copy(in,out);}finally{ShareGrants.discard(exportGrant);exportGrant=null;}answer="Đã xuất tệp tin";}
        else if(code==21){OutputStream out=getContentResolver().openOutputStream(uri,"wt");if(out==null)throw new IOException("Không mở được tệp sao lưu");store.backup(out);answer="Đã sao lưu các bản ghi hoàn tất và ghi chú";}
        else if(code==22){try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Không mở được bản sao lưu");answer="Đã nhập "+store.restore(in)+" bản ghi. Các bản ghi cũ được giữ lại.";}}
        else return;
    }catch(Exception e){answer="Chưa hoàn tất thao tác tệp: "+e.getMessage()+". Dữ liệu cũ được giữ lại.";}String text=answer;runOnUiThread(()->{busy=false;if(!resumed)FileVault.lockAll();if(!isFinishing()){if(tab==0&&!fullPlayer)show(0);message(text);}});});}
    private byte[] pinHash(String pin,byte[] salt)throws Exception{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(new PBEKeySpec(pin.toCharArray(),salt,100000,256)).getEncoded();}
    private EditText pinInput(){EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);input.setTextSize(24);input.setContentDescription("Mã PIN");return input;}
    private void setPin(){EditText input=pinInput();new SafeBuilder(this).setTitle("Đặt PIN ít nhất 4 chữ số").setMessage("PIN chỉ khóa giao diện, không mã hóa tệp đã xuất. Hãy ghi nhớ PIN; không có khôi phục qua máy chủ.").setView(input).setPositiveButton("Lưu",(d,w)->{String value=input.getText().toString();if(!value.matches("[0-9]{4,12}")){message("PIN cần từ 4 đến 12 chữ số");return;}try{byte[] salt=new byte[16];new java.security.SecureRandom().nextBytes(salt);if(dock!=null&&dock.active())stopPlayer();prefs.edit().putString("pin_salt",android.util.Base64.encodeToString(salt,2)).putString("pin_hash",android.util.Base64.encodeToString(pinHash(value,salt),2)).apply();unlocked=true;show(PRIVACY_SETTINGS);}catch(Exception e){message("Không đặt được PIN");}}).setNegativeButton("Hủy",null).show();}
    private void unlock(){EditText input=pinInput();AlertDialog dialog=new SafeBuilder(this).setTitle("Nhập PIN để mở ứng dụng").setView(input).setPositiveButton("Mở",null).setNegativeButton("Đóng",null).create();Runnable finishUnlock=()->{unlocked=true;dialog.dismiss();show(tab);Runnable next=pendingUnlockedAction;pendingUnlockedAction=null;if(next!=null)handler.post(next);else handler.post(this::reviewPending);};dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{try{byte[] salt=android.util.Base64.decode(prefs.getString("pin_salt",""),2);byte[] expected=android.util.Base64.decode(prefs.getString("pin_hash",""),2);if(java.security.MessageDigest.isEqual(expected,pinHash(input.getText().toString(),salt))){finishUnlock.run();}else{input.setError("PIN chưa đúng");input.setText("");}}catch(Exception e){input.setError("Không kiểm tra được PIN");}}));dialog.show();if(prefs.getBoolean("biometric_unlock_enabled",true))RecorderAssist.showBiometricPrompt(this,"Mở khóa Meridian Recorder",finishUnlock);}
    private void notice(String title,String value,Runnable action){new SafeBuilder(this).setTitle(title).setMessage(value).setPositiveButton("Tiếp tục",(d,w)->action.run()).setNegativeButton("Hủy",null).show();}
    private void message(String value){if(!isFinishing())new SafeBuilder(this).setTitle("Meridian Recorder").setMessage(value).setPositiveButton("Đóng",null).show();}
    public static String duration(long ms){long s=Math.max(0,ms/1000);return (s/60)+" phút "+(s%60)+" giây";}
    @Override protected void onStart(){super.onStart();RecordService.opened(this);}
    protected void onResume(){super.onResume();if(!busy&&!fullPlayer&&tab>=1&&tab<=3&&!RecordService.recording&&!RecordService.starting
                && (record != null) != ReaderAccess.enabled(this)) show(tab);resumed=true;foreground=true;AutoRecording.restore(this);if(!RecordService.recording&&!RecordService.starting)ScreenLight.recover(this);if(prefs!=null&&(tab==7||tab==GENERAL))show(tab);handler.postDelayed(this::reviewPending,300);if(prefs!=null&&prefs.contains("pin_hash")&&backgroundAt>0&&SystemClock.elapsedRealtime()-backgroundAt>30000){unlocked=false;for(AlertDialog dialog:new ArrayList<>(dialogs))if(dialog.isShowing())dialog.dismiss();dialogs.clear();stopPlayer();show(tab);}updateHome();}
    protected void onPause(){closeEffects();foreground=false;super.onPause();}
    protected void onStop(){RecordService.closed(this);resumed=false;foreground=false;if(dock!=null&&dock.active()&&!PlaybackBackgroundPolicy.canContinue(dock.video(),FileVault.protectedFile(this,dock.id()),prefs.contains("pin_hash"))){if(dock.video())dock.pauseForBackground();else stopPlayer();}if(!busy)FileVault.lockAll();backgroundAt=SystemClock.elapsedRealtime();super.onStop();}
    protected void onSaveInstanceState(Bundle state){state.putString("focused_file",focusedFile);state.putInt("library_scroll",libraryScroll);state.putBoolean("pendingQuiet",pendingQuiet);state.putInt("owner",ownerTab);state.putInt("group",group);state.putInt("page",page);state.putString("filter",searchExpanded&&searchInput!=null?searchInput.getText().toString():filter);state.putBoolean("searchExpanded",searchExpanded);state.putBoolean("player_full",fullPlayer);if(fullPlayer&&dock!=null){state.putString("player_id",dock.id());if(playerOrigin!=null)state.putBundle("player_origin",stateBundle(playerOrigin));}ArrayList<Bundle> previous=new ArrayList<>();for(ScreenState st:history)previous.add(stateBundle(st));state.putParcelableArrayList("history",previous);state.putBoolean("pending_internal",pendingInternal);state.putBoolean("pending_screen",pendingScreen);state.putInt("tab",tab);state.putString("backup_id",backupId);state.putString("export",exportId);state.putParcelable("export_grant",exportGrant);super.onSaveInstanceState(state);}
    @Override public void onBackPressed() {
        if (tab >= EDIT_TRIM && tab <= EDIT_OUTPUT && editorReady() && !fullPlayer) {
            if (!invalidEdits.isEmpty()) {
                message("Hãy nhập số hợp lệ trước khi trở về");
                return;
            }
            try {
                editing.validate(store.read(editingId).optLong("duration"));
            } catch (Exception e) {
                message("Kiểm tra thời gian và thông số trong mục chỉnh sửa");
                return;
            }
        }
        switch (backAction()) {
            case PLAYER: closePlayer(); break;
            case SEARCH: searchExpanded = false; show(0); break;
            case PREVIOUS: restore(history.pop()); break;
            case CAPTURE: show(captureScreen()); break;
            case OWNER: show(ownerTab); break;
            case EXIT: super.onBackPressed(); break;
        }
    }
    protected void onDestroy(){clearBackCallback();if(unwatch!=null){unwatch.run();unwatch=null;}RecordService.closed(this);closeEffects();foreground=false;for(AlertDialog dialog:new ArrayList<>(dialogs))if(dialog.isShowing())dialog.dismiss();dialogs.clear();handler.removeCallbacksAndMessages(null);if(preview!=null)preview.close();if(dock!=null)dock.release();io.shutdown();try{unregisterReceiver(updates);}catch(Exception ignored){}super.onDestroy();}
}
