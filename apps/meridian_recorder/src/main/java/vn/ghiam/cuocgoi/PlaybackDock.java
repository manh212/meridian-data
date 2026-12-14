package vn.ghiam.cuocgoi;

import com.google.android.accessibility.talkback.R;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;
import org.json.JSONObject;
import java.util.*;

/** One player and playlist for both WAV and MP4. Playback controls remain above the bottom tabs. */
final class PlaybackDock {
    interface Listener {void changed();void error(String message);void speed();void tab(int direction);}
    private static volatile PlaybackDock activeDock;
    private final Activity context;private final RecordingStore store;private final Listener listener;
    private final AudioManager audio;private AudioFocusRequest focusRequest;private final MediaSession session;
    private MediaPlayer player;private volatile boolean ready;private boolean video,completed,shouldPlay;private String id="",title="";private List<String> queue=new ArrayList<>();
    private float speed=1;private long lastSaved;private long markA=-1L,markB=-1L;private TextView summary,timer;private PlaybackProgress seek;private Button toggle,previous,next,speedButton;
    private final SurfaceView preview;
    private boolean compactMode;
    private boolean localPlayback;
    private long pendingAudioStart;
    private final AudioManager.OnAudioFocusChangeListener focus=change->{if(change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)volume(.2f);else if(change==AudioManager.AUDIOFOCUS_GAIN)volume(1f);else if(change<0)pause();};
    private void volume(float value){if(player!=null)try{player.setVolume(value,value);}catch(Exception ignored){}}
    PlaybackDock(Activity c,RecordingStore s,Listener l){context=c;activeDock=this;store=s;listener=l;audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);preview=new SurfaceView(c);preview.setContentDescription("Hình ảnh video đang phát");
        preview.getHolder().addCallback(new SurfaceHolder.Callback(){public void surfaceCreated(SurfaceHolder holder){display(holder);}public void surfaceChanged(SurfaceHolder h,int f,int w,int height){display(h);}public void surfaceDestroyed(SurfaceHolder holder){display(null);}});
        session=new MediaSession(c,"GhiAm-Playback");session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);session.setCallback(new MediaSession.Callback(){public void onPlay(){resume();}public void onPause(){pause();}public void onStop(){stop();listener.changed();}public void onSeekTo(long position){seekTo(position);}public void onSkipToNext(){adjacent(1);}public void onSkipToPrevious(){adjacent(-1);}});
        syncAudio();
    }
    private int dp(int value){return (int)(value*context.getResources().getDisplayMetrics().density+.5f);}
    private PlaybackService.Snapshot audioState(){return localPlayback?null:PlaybackService.snapshot();}
    private void syncAudio(){
        if(localPlayback)return;
        PlaybackService.Snapshot state=audioState();
        if(state!=null){id=state.id;title=state.title;queue=new ArrayList<>(state.queue);speed=state.speed;ready=state.ready;completed=state.completed;pendingAudioStart=0;}
        else if(!id.isEmpty()&&pendingAudioStart==0){id="";title="";ready=false;listener.changed();}
        else if(!id.isEmpty()&&SystemClock.elapsedRealtime()-pendingAudioStart>5000){id="";title="";ready=false;pendingAudioStart=0;listener.changed();}
    }
    private boolean prepared(){PlaybackService.Snapshot state=audioState();return localPlayback?ready:state!=null&&state.ready;}
    boolean active(){return !id.isEmpty();}boolean video(){return active()&&video;}String id(){return id;}
    View preview(){if(preview.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)preview.getParent()).removeView(preview);return preview;}
    boolean playing(){PlaybackService.Snapshot state=audioState();if(!localPlayback)return state!=null&&state.playing;try{return ready&&player!=null&&player.isPlaying();}catch(Exception ignored){return false;}}
    long position(){PlaybackService.Snapshot state=audioState();if(!localPlayback)return state==null?0:state.position;try{return ready&&player!=null?player.getCurrentPosition():0;}catch(Exception ignored){return 0;}}
    long duration(){PlaybackService.Snapshot state=audioState();if(!localPlayback)return state==null?0:state.duration;try{return ready&&player!=null?player.getDuration():0;}catch(Exception ignored){return 0;}}
    private void display(SurfaceHolder holder){if(player!=null&&video)try{player.setDisplay(holder);player.setScreenOnWhilePlaying(holder!=null);}catch(Exception ignored){}}
    void play(String file,List<String> playlist){load(file,playlist,true);}
    private void load(String file,List<String> playlist,boolean autoplay){
        boolean nextVideo=store.mime(file).startsWith("video/");
        boolean nextLocal=nextVideo||FileVault.protectedFile(context,file)||context.getSharedPreferences("recorder",0).contains("pin_hash");
        if(nextLocal||player!=null)stop();
        activeDock=this;completed=false;shouldPlay=autoplay;try{JSONObject row=store.read(file);id=file;title=row.optString("title","Bản ghi");queue=new ArrayList<>(playlist);if(!queue.contains(file))queue.add(file);video=nextVideo;localPlayback=nextLocal;
            speed=context.getSharedPreferences("recorder",0).getFloat("playback_speed",1f);
            if(!localPlayback){ready=false;pendingAudioStart=SystemClock.elapsedRealtime();PlaybackService.open(context,file,queue);listener.changed();update();return;}
            player=new MediaPlayer();MediaPlayer current=player;
            current.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());current.setDataSource(FileVault.playable(context,file).getAbsolutePath());
            current.setOnPreparedListener(mp->{if(current!=player)return;ready=true;mp.seekTo((int)Math.max(0,Math.min(row.optLong("position"),Math.max(0,mp.getDuration()-300))));if(video&&preview.getHolder().getSurface().isValid())display(preview.getHolder());applySpeed();if(shouldPlay)resume();else pause();update();});
            current.setOnErrorListener((mp,what,extra)->{if(current==player){stop();listener.changed();listener.error("Không phát được tệp này");}return true;});
            current.setOnCompletionListener(mp->{if(current!=player)return;completed=true;saveAt(0);if(context.getSharedPreferences("recorder",0).getBoolean("play_next",false)&&hasAdjacent(1))adjacent(1);else update();});
            context.getSharedPreferences("recorder",0).edit().putString("last_played",id).apply();session.setActive(true);session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title).build());listener.changed();current.prepareAsync();
        }catch(Exception e){stop();listener.changed();listener.error("Không mở được bản ghi: "+e.getMessage());}
    }
    void restore(String file){try{PlaybackService.Snapshot state=PlaybackService.snapshot();if(state!=null&&file.equals(state.id)){syncAudio();return;}if(store.media(file).isFile()){List<String> all=new ArrayList<>();for(JSONObject row:store.list())all.add(row.optString("id"));load(file,all,false);}}catch(Exception ignored){}}
    void toggle(){if(playing())pause();else resume();}
    void pause(){shouldPlay=false;if(!localPlayback&&active()){PlaybackService.command(context,PlaybackService.PAUSE,0);update();return;}if(player!=null&&ready)try{player.pause();save();}catch(Exception ignored){}update();}
    void resume(){shouldPlay=true;if(!localPlayback&&active()){PlaybackService.command(context,PlaybackService.PLAY,0);update();return;}if(player==null||!ready)return;try{int granted;if(Build.VERSION.SDK_INT>=26){focusRequest=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setOnAudioFocusChangeListener(focus).setWillPauseWhenDucked(false).build();granted=audio.requestAudioFocus(focusRequest);}else granted=audio.requestAudioFocus(focus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN);if(granted!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){listener.error("Âm thanh đang được ứng dụng khác sử dụng");return;}if(completed){player.seekTo(0);completed=false;}player.start();}catch(Exception e){listener.error("Chưa phát được bản ghi");}update();}
    void seek(int offset){
        long total=duration();
        if(!prepared()||total<=0){readTime();return;}
        long target=Math.max(0,Math.min(total,position()+offset));
        seekTo(target);
        announceTime(target,total);
    }
    private void readTime(){announceTime(position(),duration());}
    private void announceTime(long current,long total){
        if(summary!=null)summary.announceForAccessibility(PlaybackProgress.spoken(current,total));
    }
    void seekTo(long target){if(!localPlayback&&active()){PlaybackService.command(context,PlaybackService.SEEK,target);update();return;}if(player!=null&&ready)try{player.seekTo((int)Math.max(0,Math.min(duration(),target)));}catch(Exception ignored){}update();}
    private int adjacentIndex(int step){int at=queue.indexOf(id);for(int n=at+step;n>=0&&n<queue.size();n+=step)try{if(store.media(queue.get(n)).isFile()&&FileVault.unlocked(context,queue.get(n))&&(localPlayback||!FileVault.protectedFile(context,queue.get(n))))return n;}catch(Exception ignored){}return -1;}
    boolean hasAdjacent(int step){return active()&&adjacentIndex(step)>=0;}
    void adjacent(int step){if(!localPlayback&&active()){PlaybackService.command(context,step>0?PlaybackService.NEXT:PlaybackService.PREVIOUS,0);syncAudio();update();return;}int index=adjacentIndex(step);if(index>=0)load(queue.get(index),new ArrayList<>(queue),true);}
    void speed(float value){speed=value;context.getSharedPreferences("recorder",0).edit().putFloat("playback_speed",value).apply();if(!localPlayback&&active())PlaybackService.command(context,PlaybackService.SPEED,Float.floatToIntBits(value));else applySpeed();update();}
    private void applySpeed(){if(player==null||!ready)return;boolean playing=playing();try{player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));if(!playing)player.pause();}catch(Exception e){listener.error("Thiết bị chưa hỗ trợ tốc độ này");}}
    private Button control(String label,String spoken,Runnable action){Button button=new Button(context);new RecorderAppearance(context).button(button,false);button.setText(label);button.setTextSize(14);button.setAllCaps(false);button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(dp(56));button.setPadding(dp(2),dp(4),dp(2),dp(4));button.setContentDescription(spoken);button.setOnClickListener(v->action.run());return button;}
    View compact(Runnable expand){
        compactMode=true;timer=null;seek=null;toggle=null;previous=null;next=null;speedButton=null;
        RecorderAppearance appearance=new RecorderAppearance(context);
        Button entry=new Button(context);appearance.button(entry,false);entry.setBackground(appearance.shape(appearance.soft,16));entry.setTextColor(appearance.ink);entry.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);entry.setOnClickListener(v->expand.run());entry.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        entry.setAccessibilityDelegate(new AccessibleActions().add(R.id.action_play,"Phát hoặc tạm dừng",this::toggle).add(R.id.action_previous,"Bản ghi trước",()->adjacent(-1)).add(R.id.action_next,"Bản ghi tiếp theo",()->adjacent(1)).add(R.id.action_rewind,"Tua lùi 10 giây",()->seek(-10000)).add(R.id.action_forward,"Tua tới 10 giây",()->seek(10000)).add(android.R.id.progress,"Đọc thời gian phát",this::readTime).add(R.id.action_speed,"Tốc độ phát",listener::speed).add(R.id.action_close,"Đóng trình phát",()->{stop();listener.changed();}));
        summary=entry;update();return entry;
    }
    View controls(){compactMode=false;RecorderAppearance appearance=new RecorderAppearance(context);LinearLayout root=new LinearLayout(context);root.setId(R.id.playback_dock);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(appearance.surface);summary=new TextView(context);summary.setTextColor(appearance.ink);summary.setTextSize(16);summary.setMaxLines(2);summary.setEllipsize(android.text.TextUtils.TruncateAt.END);summary.setPadding(dp(8),dp(4),dp(8),0);summary.setFocusable(true);summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);summary.setOnClickListener(v->toggle());
        summary.setAccessibilityDelegate(new AccessibleActions().add(R.id.action_play,"Phát hoặc tạm dừng",this::toggle).add(R.id.action_previous,"Tệp trước",()->adjacent(-1)).add(R.id.action_next,"Tệp tiếp theo",()->adjacent(1)).add(R.id.action_rewind,"Lùi 10 giây",()->seek(-10000)).add(R.id.action_forward,"Tới 10 giây",()->seek(10000)).add(android.R.id.progress,"Đọc thời gian phát",this::readTime).add(R.id.action_speed,"Tốc độ phát",listener::speed).add(R.id.action_next_tab,"Chuyển tab tiếp theo",()->listener.tab(1)).add(R.id.action_previous_tab,"Chuyển tab trước",()->listener.tab(-1)).add(R.id.action_close,"Đóng trình phát",()->{stop();listener.changed();}));
        GestureDetector gestures=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){public boolean onDown(android.view.MotionEvent e){return true;}public boolean onSingleTapUp(android.view.MotionEvent e){summary.performClick();return true;}public boolean onFling(android.view.MotionEvent a,android.view.MotionEvent b,float x,float y){if(a==null||b==null)return false;if(Math.abs(b.getX()-a.getX())>dp(60)){seek(b.getX()>a.getX()?10000:-10000);return true;}return false;}});
        summary.setOnTouchListener((view,event)->{AccessibilityManager manager=(AccessibilityManager)context.getSystemService(Context.ACCESSIBILITY_SERVICE);if(manager.isTouchExplorationEnabled())return false;return gestures.onTouchEvent(event);});root.addView(summary);
        timer=new PlaybackProgress.Clock(context);
        timer.setTextColor(appearance.secondary);
        timer.setTextSize(15);
        timer.setPadding(dp(8),0,dp(8),0);
        root.addView(timer);
        seek=new PlaybackProgress(context);seek.setMax(1000);seek.setContentDescription("Vị trí phát. Tăng hoặc giảm để tua");seek.setMinimumHeight(dp(48));seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            private boolean dragging;
            public void onStartTrackingTouch(SeekBar s){dragging=true;}
            public void onStopTrackingTouch(SeekBar s){
                dragging=false;
                if(s==seek)move(s.getProgress());
            }
            public void onProgressChanged(SeekBar s,int value,boolean user){
                if(s==seek&&user&&!dragging)move(value);
            }
            private void move(int value){
                long total=duration();
                if(!prepared()||total<=0){readTime();return;}
                long target=total*value/1000;
                seekTo(target);
                announceTime(target,total);
            }
        });
        root.addView(seek,new LinearLayout.LayoutParams(-1,dp(48)));
        LinearLayout row=new LinearLayout(context);previous=control("Trước","Tệp trước",()->adjacent(-1));next=control("Sau","Tệp tiếp theo",()->adjacent(1));toggle=control("Phát","Phát bản ghi",this::toggle);speedButton=control("1×","Tốc độ phát",listener::speed);
        for(Button button:new Button[]{previous,control("−10s","Lùi 10 giây",()->seek(-10000)),toggle,control("+10s","Tới 10 giây",()->seek(10000)),next,speedButton})row.addView(button,new LinearLayout.LayoutParams(0,-1,1));root.addView(row);LinearLayout smartRow=new LinearLayout(context);for(Button button:new Button[]{control("Bỏ im","Nhảy tới đoạn có tiếng tiếp theo",this::skipSilence),control("Đặt A","Đặt điểm đầu A tại vị trí đang phát",this::markStartA),control("Đặt B","Đặt điểm cuối B tại vị trí đang phát",this::markEndB),control("Giữ A-B","Cắt giữ đoạn từ A đến B",()->trimMarked(false)),control("Xóa A-B","Xóa đoạn từ A đến B",()->trimMarked(true))})smartRow.addView(button,new LinearLayout.LayoutParams(0,-1,1));root.addView(smartRow);update();return root;
    }
    void tick(){update();if(ready&&SystemClock.elapsedRealtime()-lastSaved>5000)save();}
    private void label(TextView view,String value){if(!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
    private void description(View view,CharSequence value){if(!android.text.TextUtils.equals(view.getContentDescription(),value))view.setContentDescription(value);}
    private void update(){syncAudio();if(!active())return;if(summary!=null){String status=prepared()?(playing()?"Đang phát":"Tạm dừng"):"Đang mở tệp";String value=compactMode?status+" · "+title:title;label(summary,value);description(summary,compactMode?"Trình phát: "+value:value+", "+status);}if(timer!=null){
            long pos=position(),total=duration();
            label(timer,clock(pos)+" / "+clock(total));
            if(seek!=null)seek.tick(pos,total);
        }
        if(toggle!=null){label(toggle,playing()?"Tạm dừng":"Phát");description(toggle,playing()?"Tạm dừng phát":"Phát bản ghi");toggle.setEnabled(prepared());}if(previous!=null)previous.setEnabled(hasAdjacent(-1));if(next!=null)next.setEnabled(hasAdjacent(1));if(speedButton!=null){label(speedButton,speed+"×");description(speedButton,"Tốc độ phát: "+speed+" lần");}if(localPlayback)session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SEEK_TO|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_STOP).setState(playing()?PlaybackState.STATE_PLAYING:PlaybackState.STATE_PAUSED,position(),speed).build());}
    private static String clock(long milliseconds){long seconds=milliseconds/1000;return (seconds/60)+":"+(seconds%60<10?"0":"")+(seconds%60);}
    void save(){if(localPlayback&&ready)saveAt(completed?0:position());}
    private void saveAt(long position){if(!active())return;try{JSONObject row=store.read(id);store.save(row.put("position",position));lastSaved=SystemClock.elapsedRealtime();}catch(Exception ignored){}}
    static boolean toggleActive(){PlaybackDock d=activeDock;if(d==null||!d.active())return false;d.context.runOnUiThread(d::toggle);return true;}
    static boolean seekActive(int offset){PlaybackDock d=activeDock;if(d==null||!d.active())return false;d.context.runOnUiThread(()->d.seekTo(d.position()+offset));return true;}
    static boolean adjacentActive(int step){PlaybackDock d=activeDock;if(d==null||!d.active()||d.adjacentIndex(step)<0)return false;d.context.runOnUiThread(()->d.adjacent(step));return true;}
    void skipSilence(){if(!active()||!prepared())return;if(!context.getSharedPreferences("recorder",0).getBoolean("skip_silence_enabled",true)){seek(15000);return;}final long pos=position(),dur=duration();final String fileId=id;new Thread(()->{java.io.File f=null;try{f=FileVault.playable(context,fileId);}catch(Exception ignored){}long nextMs=RecorderAssist.findNextVoiceMs(f,pos,dur);context.runOnUiThread(()->{seekTo(nextMs);RecorderHostBridge.speak("Nhảy tới "+clock(nextMs),false);});},"skip-silence").start();}
    void markStartA(){if(!active()||!prepared())return;markA=position();RecorderHostBridge.speak("Đã đặt điểm đầu A tại "+clock(markA),false);update();}
    void markEndB(){if(!active()||!prepared())return;markB=position();RecorderHostBridge.speak("Đã đặt điểm cuối B tại "+clock(markB),false);update();}
    void trimMarked(boolean removeSegment){if(!ReaderAccess.allow(context))return;if(!active()||!prepared()||markA<0||markB<=markA){RecorderHostBridge.speak("Hãy đặt điểm đầu A trước điểm cuối B",false);return;}final String sourceId=id;final long a=markA,b=markB,dur=duration();new Thread(()->{try{EditOptions opts=new EditOptions();if(removeSegment){opts.startMs=0L;opts.endMs=dur;opts.removeSegment=true;opts.removeStartMs=a;opts.removeEndMs=b;}else{opts.startMs=a;opts.endMs=b;}MediaEditor.save(context,sourceId,opts);context.runOnUiThread(()->{markA=-1L;markB=-1L;RecorderHostBridge.speak(removeSegment?"Đã xóa đoạn A đến B và lưu bản mới":"Đã cắt giữ đoạn A đến B và lưu bản mới",false);listener.changed();});}catch(Exception e){context.runOnUiThread(()->listener.error("Không cắt được đoạn A-B: "+e.getMessage()));}},"ab-trim").start();}
    static boolean skipSilenceActive(){PlaybackDock d=activeDock;if(d==null||!d.active())return false;d.context.runOnUiThread(d::skipSilence);return true;}
    static boolean markStartAActive(){PlaybackDock d=activeDock;if(d==null||!d.active())return false;d.context.runOnUiThread(d::markStartA);return true;}
    static boolean markEndBActive(){PlaybackDock d=activeDock;if(d==null||!d.active())return false;d.context.runOnUiThread(d::markEndB);return true;}
    static boolean trimMarkedActive(boolean removeSegment){PlaybackDock d=activeDock;if(d==null||!d.active())return false;d.context.runOnUiThread(()->d.trimMarked(removeSegment));return true;}
    void stop(){if(activeDock==this)activeDock=null;if(!localPlayback&&active())PlaybackService.command(context,PlaybackService.STOP,0);save();MediaPlayer old=player;player=null;ready=false;id="";pendingAudioStart=0;if(old!=null){try{old.stop();}catch(Exception ignored){}old.release();}if(Build.VERSION.SDK_INT>=26&&focusRequest!=null)audio.abandonAudioFocusRequest(focusRequest);else audio.abandonAudioFocus(focus);session.setActive(false);}
    void release(){if(localPlayback)stop();else if(activeDock==this)activeDock=null;session.release();}
}
