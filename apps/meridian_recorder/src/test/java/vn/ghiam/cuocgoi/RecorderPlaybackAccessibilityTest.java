package vn.ghiam.cuocgoi;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

import android.app.Activity;
import android.content.Context;
import android.media.MediaPlayer;
import android.media.MediaMetadataRetriever;
import android.media.MediaFormat;
import java.nio.file.Files;
import org.json.JSONObject;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public final class RecorderPlaybackAccessibilityTest {
    private Activity activity;
    private String id;
    private FrameLayout parent;
    private final List<String> announcements=new ArrayList<>();
    private int automaticProgress;

    @Before public void setup(){
        activity=Robolectric.buildActivity(Activity.class).setup().get();
        id=UUID.randomUUID().toString();
        AccessibilityManager manager=(AccessibilityManager)activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(true);
        parent=new FrameLayout(activity){
            @Override public boolean requestSendAccessibilityEvent(View child,AccessibilityEvent event){
                if(event.getEventType()==AccessibilityEvent.TYPE_ANNOUNCEMENT)
                    announcements.add(event.getText().toString());
                if(event.getEventType()==AccessibilityEvent.TYPE_VIEW_SELECTED
                        ||event.getEventType()==AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
                        ||(event.getContentChangeTypes()&AccessibilityEvent.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION)!=0)automaticProgress++;
                return true;
            }
        };
        activity.setContentView(parent);
    }

    private static final class FakePlayer extends MediaPlayer {
        int current=5000;
        @Override public boolean isPlaying(){return true;}
        @Override public int getCurrentPosition(){return current;}
        @Override public int getDuration(){return 60000;}
        @Override public void seekTo(int target){current=target;}
    }

    @Test public void passiveTicksAreSilentAndReadTimeAndSeekAreExplicit(){
        PlaybackDock dock=new PlaybackDock(activity,new RecordingStore(activity),new PlaybackDock.Listener(){
            public void changed(){}
            public void error(String message){fail(message);}
            public void tab(int direction){}
            public void speed(){}
        });
        FakePlayer player=new FakePlayer();
        setField(dock,"id",id);
        setField(dock,"localPlayback",true);
        setField(dock,"title","Bản thử");
        setField(dock,"ready",true);
        setField(dock,"player",player);
        LinearLayout root=(LinearLayout)dock.controls();
        parent.addView(root);
        TextView heading=(TextView)root.getChildAt(0);
        TextView clock=(TextView)root.getChildAt(1);
        PlaybackProgress seek=(PlaybackProgress)root.getChildAt(2);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO,clock.getImportantForAccessibility());
        assertEquals("Bản thử",heading.getText().toString());
        shadowOf(Looper.getMainLooper()).idleFor(400,TimeUnit.MILLISECONDS);
        automaticProgress=0;
        announcements.clear();
        for(int i=0;i<4;i++){
            player.current+=1000;
            dock.tick();
            shadowOf(Looper.getMainLooper()).idleFor(350,TimeUnit.MILLISECONDS);
        }
        assertEquals("Bản thử",heading.getText().toString());
        assertEquals("0:09 / 1:00",clock.getText().toString());
        assertEquals(150,seek.getProgress());
        assertTrue(announcements.isEmpty());
        assertEquals(0,automaticProgress);
        assertTrue(heading.performAccessibilityAction(android.R.id.progress,null));
        assertEquals(1,announcements.size());
        assertTrue(announcements.get(0).contains("9 giây trên 1 phút"));
        Bundle progress=new Bundle();
        progress.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,500f);
        assertTrue(seek.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),progress));
        assertEquals(30000,player.current);
        assertEquals(2,announcements.size());
        assertTrue(announcements.get(1).contains("30 giây"));
        parent.removeAllViews();
        View compact=dock.compact(()->{});
        parent.addView(compact);
        assertTrue(compact.performAccessibilityAction(android.R.id.progress,null));
        assertEquals(3,announcements.size());
        setField(dock,"ready",false);
        dock.release();
    }

    @Test public void previewIsNeverAutomaticAndAnUnheardDraftCannotSave(){
        EditOptions original=new EditOptions();
        original.endMs=46000;
        EffectPreview preview=new EffectPreview(activity,id,original,o->fail("unheard copy"));
        preview.show();
        Button save=getField(preview,"saveCopy");
        Button next=getField(preview,"next");
        assertFalse(save.isEnabled());
        assertNull(getField(preview,"job"));
        assertNull(getField(preview,"player"));
        next.performClick();
        save.performClick();
        assertNull(getField(preview,"job"));
        assertNull(getField(preview,"player"));
        assertEquals(0,original.funnyVoice);
        preview.close();
        preview.close();
    }

    @Test public void applicationOrFilePinBlocksEffectsWithoutOpeningSource() throws Exception {
        assertTrue(MediaEditor.effectsAllowed(activity,id));
        activity.getSharedPreferences("recorder",0).edit().putString("pin_hash","fixture").commit();
        assertFalse(MediaEditor.effectsAllowed(activity,id));
        activity.getSharedPreferences("recorder",0).edit().remove("pin_hash").commit();
        File vault=new File(new RecordingStore(activity).dir,id+".vault");
        assertTrue(vault.createNewFile());
        assertFalse(MediaEditor.effectsAllowed(activity,id));
        assertTrue(vault.delete());
    }

    @Implements(MediaMetadataRetriever.class)
    public static class WaveDuration {
        private File file;
        @Implementation protected void setDataSource(String path){file=new File(path);}
        @Implementation protected String extractMetadata(int key) throws Exception {
            if(key!=MediaMetadataRetriever.METADATA_KEY_DURATION)return null;
            int[] info=PcmWave.info(file);
            return Long.toString((file.length()-44)*1000/(2L*info[1]*info[0]));
        }
    }

    @Test @Config(shadows=WaveDuration.class)
    public void effectSaveMakesANewPlayableWaveAndRetainsTheOriginal() throws Exception {
        RecordingStore store=new RecordingStore(activity);
        File original=store.audio(id);
        byte[] pcm=new byte[16000];
        for(int i=0;i<8000;i++) pcm[i*2+1]=(byte)(40*Math.sin(i*.13));
        try(PcmWave w=new PcmWave(original,8000,1)){w.write(pcm,pcm.length);}
        byte[] before=Files.readAllBytes(original.toPath());
        store.save(new JSONObject().put("id",id).put("title","Thử").put("duration",1000).put("extension","wav"));
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(original.getAbsolutePath()),
            MediaFormat.createAudioFormat("audio/raw",8000,1),pcm);
        EditOptions draft=new EditOptions();
        draft.endMs=1000;
        draft.funnyVoice=15;
        draft.funnyMusic=3;
        String result=MediaEditor.save(activity,id,draft);
        assertNotEquals(id,result);
        assertArrayEquals(before,Files.readAllBytes(original.toPath()));
        assertEquals(2,store.list().size());
        assertEquals(id,store.read(result).getString("edited_from"));
        assertEquals("Robot",store.read(result).getString("funny_voice"));
        assertTrue(store.read(result).getLong("duration")>900);
        assertArrayEquals(new int[]{8000,1},PcmWave.info(store.audio(result)));
        assertFalse(java.util.Arrays.equals(before,Files.readAllBytes(store.audio(result).toPath())));
    }
}
