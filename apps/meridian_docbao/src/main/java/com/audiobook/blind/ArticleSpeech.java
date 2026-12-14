package com.audiobook.blind;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class ArticleSpeech {
    interface Listener {
        void changed(boolean playing,boolean ready);
        void error(String message);
    }

    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService network=Executors.newSingleThreadExecutor();
    private final Listener listener;
    private TextToSpeech engine,announcements;
    private MediaPlayer media;
    private File mediaFile;
    private Future<?> networkJob;
    private volatile AiDancingClient aiClient;
    private List<String> paragraphs=Collections.emptyList();
    private Locale language=VoiceProfile.VIETNAMESE;
    private VoiceProfile profile;
    private int paragraph,character,resumeAiMs,request,engineSession,utteranceOffset,utteranceEnd;
    private boolean ready,announcementReady,playing,closed;

    ArticleSpeech(Context context,VoiceProfile profile,Listener listener){
        this.context=context.getApplicationContext();this.listener=listener;this.profile=profile;
        announcements=new TextToSpeech(this.context,result->main.post(()->{
            if(!closed&&result==TextToSpeech.SUCCESS)
                announcementReady=announcements.setLanguage(VoiceProfile.VIETNAMESE)>=TextToSpeech.LANG_AVAILABLE;
        }));
        configure();
    }

    private void configure(){
        int session=++engineSession;
        if(engine!=null){engine.shutdown();engine=null;}
        ready=profile.isAi();
        listener.changed(false,ready);
        if(ready)return;
        engine=new TextToSpeech(context,result->main.post(()->{
            if(closed||session!=engineSession)return;
            ready=result==TextToSpeech.SUCCESS;
            if(ready)attachCallbacks();else listener.error("Không mở được bộ đọc Android đã chọn.");
            listener.changed(playing,ready);
        }),profile.androidEngine());
    }

    void setProfile(VoiceProfile next){
        boolean engineChanged=!Objects.equals(profile.androidEngine(),next.androidEngine())||profile.isAi()!=next.isAi();
        boolean resume=playing;
        boolean sameAi=profile.isAi()&&next.isAi()&&profile.ai.size()==next.ai.size();
        if(sameAi)for(int i=0;i<profile.ai.size();i++)if(profile.ai.get(i).id!=next.ai.get(i).id)sameAi=false;
        pause();if(!sameAi)resumeAiMs=0;
        profile=next;
        if(engineChanged)configure();
        else if(resume)toggle();
    }

    void announce(String words){
        if(announcementReady&&!playing)announcements.speak(words,TextToSpeech.QUEUE_FLUSH,null,"selection");
    }

    private void attachCallbacks(){
        engine.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            @Override public void onStart(String id){}
            @Override public void onRangeStart(String id,int start,int end,int frame){
                main.post(()->{if(valid(id))character=start+utteranceOffset;});
            }
            @Override public void onDone(String id){main.post(()->{if(valid(id))advance();});}
            @Override public void onError(String id){
                main.post(()->{if(valid(id))fail("Bộ đọc gặp lỗi khi đọc đoạn này.");});
            }
        });
    }

    void article(List<String> paragraphs,Locale language){
        pause();
        this.paragraphs=paragraphs;this.language=language;
        paragraph=character=resumeAiMs=0;
        listener.changed(false,ready);
    }

    boolean isPlaying(){return playing;}

    void toggle(){
        if(playing){pause();return;}
        if(!ready||paragraphs.isEmpty())return;
        if(!profile.isAi()&&!profile.apply(engine,language)){
            listener.error("Bộ đọc chưa có giọng phù hợp với bài này.");return;
        }
        announcements.stop();
        playing=true;listener.changed(true,ready);speak();
    }

    void jump(int direction){
        if(paragraphs.isEmpty())return;
        boolean resume=playing;
        pause();
        paragraph=Math.max(0,Math.min(paragraphs.size()-1,paragraph+direction));
        character=resumeAiMs=0;
        if(resume)toggle();
    }

    void pause(){
        request++;
        if(playing&&engine!=null)engine.stop();
        if(media!=null){try{resumeAiMs=media.getCurrentPosition();}catch(RuntimeException ignored){}}
        releaseMedia();
        if(networkJob!=null)networkJob.cancel(true);
        if(aiClient!=null)aiClient.cancel();
        playing=false;
        listener.changed(false,ready);
    }

    void close(){
        pause();closed=true;
        network.shutdownNow();
        if(engine!=null)engine.shutdown();
        announcements.shutdown();
    }

    private boolean valid(String id){return !closed&&playing&&id.equals(String.valueOf(request));}

    private void speak(){
        String text=paragraphs.get(paragraph);
        if(character>=text.length()){utteranceEnd=text.length();advance();return;}
        int end=VoiceProfile.chunkEnd(text,character,Math.min(1800,TextToSpeech.getMaxSpeechInputLength()));
        utteranceOffset=character;
        utteranceEnd=end;
        String piece=text.substring(character,end);
        String id=String.valueOf(++request);
        if(profile.isAi())speakAi(piece,id);
        else if(engine.speak(piece,TextToSpeech.QUEUE_FLUSH,profile.params(),id)==TextToSpeech.ERROR)
            fail("Đoạn này chưa phát được.");
    }

    private void speakAi(String text,String id){
        int voice=profile.aiVoice(paragraph);
        networkJob=network.submit(()->{
            File temporary=null;
            try{
                AiDancingClient client=new AiDancingClient(context);aiClient=client;
                byte[] wav=DancingSpeechCache.getOrCreate(context,voice,text,client);
                temporary=File.createTempFile("docbao-play-",".wav",context.getCacheDir());
                try(FileOutputStream out=new FileOutputStream(temporary)){out.write(wav);}
                DancingSpeechCache.prune(context,Collections.emptyList());
                File audio=temporary;temporary=null;
                main.post(()->playAi(audio,id));
            }catch(Exception error){main.post(()->{
                if(valid(id))fail(error.getMessage()==null?"AI Dancing chưa tạo được giọng đọc.":error.getMessage());
            });}
            finally{aiClient=null;if(temporary!=null)temporary.delete();}
        });
    }

    private void playAi(File audio,String id){
        if(!valid(id)){audio.delete();return;}
        try{
            mediaFile=audio;
            MediaPlayer player=new MediaPlayer();media=player;
            player.setDataSource(audio.getAbsolutePath());
            player.setOnPreparedListener(p->{
                if(!valid(id)||media!=p)return;
                try{
                    p.setPlaybackParams(new PlaybackParams().allowDefaults().setSpeed(profile.speed).setPitch(profile.pitch));
                    p.setVolume(profile.volume,profile.volume);
                    if(resumeAiMs>0)p.seekTo(Math.min(resumeAiMs,Math.max(0,p.getDuration()-1)));
                    p.start();
                }catch(RuntimeException failure){fail("Không phát được đoạn giọng AI.");}
            });
            player.setOnCompletionListener(p->{if(valid(id)){releaseMedia();advance();}});
            player.setOnErrorListener((p,what,extra)->{if(valid(id))fail("Không phát được đoạn giọng AI.");return true;});
            player.prepareAsync();
        }catch(Exception error){fail("Không mở được đoạn giọng AI.");}
    }

    private void releaseMedia(){
        if(media!=null){media.release();media=null;}
        if(mediaFile!=null){mediaFile.delete();mediaFile=null;}
    }

    private void advance(){
        resumeAiMs=0;
        if(utteranceEnd<paragraphs.get(paragraph).length())character=utteranceEnd;
        else{paragraph++;character=0;}
        if(paragraph<paragraphs.size())speak();
        else{paragraph=0;playing=false;listener.changed(false,ready);}
    }

    private void fail(String message){pause();listener.error(message);}
}
