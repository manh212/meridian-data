package vn.ghiam.cuocgoi;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.net.Uri;
import android.telephony.TelephonyManager;
import android.view.accessibility.AccessibilityEvent;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Fabricated events and local silence only. Codec stubs check routing, not hardware AAC quality. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, instrumentedPackages="vn.ghiam.cuocgoi",
        shadows={RecorderCallSettingsTest.Codec.class, RecorderCallSettingsTest.Metadata.class})
public class RecorderCallSettingsTest {
    private Application app;
    private SharedPreferences settings;
    private RecordingStore store;
    private AudioManager audio;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        settings = app.getSharedPreferences("recorder",0);
        store = new RecordingStore(app);
        audio = (AudioManager)app.getSystemService(Context.AUDIO_SERVICE);
        CallDirections.reset();
        Codec.fail = false;
        Codec.rate = 0;
    }

    @Implements(value=EditAudioCodec.class, isInAndroidSdk=false)
    public static class Codec {
        static int rate;
        static boolean fail;
        @Implementation public static void encode(File in,File out,String type,int bitrate) throws Exception {
            assertEquals("audio/mp4a-latm",type);
            PcmWave.info(in);
            rate = bitrate;
            Files.write(out.toPath(), new byte[]{1,2,3});
            if (fail) throw new IOException("codec");
        }
        @Implementation public static PcmWave decode(File in,File out) throws Exception {
            PcmWave wave = new PcmWave(out,16000,1);
            wave.write(new byte[3200],3200);
            wave.close();
            return wave;
        }
    }
    @Implements(value=RecordingStore.class,isInAndroidSdk=false)
    public static class Metadata {
        @Implementation public static boolean validVideo(File file) { return file.length()>0; }
    }

    private String example(String kind) throws Exception {
        String id = UUID.randomUUID().toString();
        store.save(new JSONObject().put("id",id).put("title","Mẫu").put("kind",kind).put("extension","wav"));
        try(PcmWave wave = new PcmWave(store.audio(id),16000,1)) { wave.write(new byte[3200],3200); }
        return id;
    }

    @Test public void strictDirectionPoliciesAndUncertainEvidence() {
        int[] expected = {-1,2,1,0};
        for(int choice=0;choice<4;choice++) for(int state=0;state<3;state++) {
            assertEquals(choice==0 || expected[choice]==state, CallDirectionPolicy.allows(choice,state));
        }
        assertEquals(0,CallDirectionPolicy.notificationDirection(0,"Ongoing call"));
        assertEquals(0,CallDirectionPolicy.notificationDirection(0,"Cuộc gọi nhỡ"));
        assertEquals(0,CallDirectionPolicy.notificationDirection(0,"Cuộc gọi đến / cuộc gọi đi"));
        assertEquals(1,CallDirectionPolicy.notificationDirection(0,"Cuộc gọi đến"));
        assertEquals(2,CallDirectionPolicy.notificationDirection(0,"Dialing"));
        CallDirectionPolicy.PhoneState phone = new CallDirectionPolicy.PhoneState();
        assertEquals(0, phone.update(2));
        phone.update(0); assertEquals(2,phone.update(2));
        phone.update(0); phone.update(1); assertEquals(1,phone.update(2));
    }

    private void notification(String category, String text) {
        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED);
        event.setPackageName("example.voice");
        Notification n = new Notification();
        n.category=category;
        n.extras.putCharSequence(Notification.EXTRA_TEXT,text);
        event.setParcelableData(n);
        CallDirections.notice(app,event);
    }

    @Test public void voipOnlyUsesCallCategoryAndMatchingPackage() {
        settings.edit().putInt(CallDirectionPolicy.KEY,2).commit();
        audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
        notification(Notification.CATEGORY_MESSAGE,"Incoming call");
        assertFalse(CallDirections.allowed(app,"example.voice"));
        notification(Notification.CATEGORY_CALL,"Incoming call");
        assertTrue(CallDirections.allowed(app,"example.voice"));
        assertFalse(CallDirections.allowed(app,"other.app"));
        settings.edit().putInt(CallDirectionPolicy.KEY,1).commit();
        assertFalse(CallDirections.allowed(app,"example.voice"));
        notification(Notification.CATEGORY_CALL,"Call ended");
        settings.edit().putInt(CallDirectionPolicy.KEY,3).commit();
        assertTrue(CallDirections.allowed(app,"example.voice"));
        assertFalse(settings.getBoolean("auto_requested",false));
    }

    @Test public void incomingAndOutgoingRequireAvailableEvidence() {
        settings.edit().putInt(CallDirectionPolicy.KEY,2).commit();
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_PHONE_STATE);
        TelephonyManager phone=(TelephonyManager)app.getSystemService(Context.TELEPHONY_SERVICE);
        shadowOf(phone).setCallState(TelephonyManager.CALL_STATE_RINGING);
        CallDirections.observe(app,AudioManager.MODE_RINGTONE);
        shadowOf(phone).setCallState(TelephonyManager.CALL_STATE_OFFHOOK);
        audio.setMode(AudioManager.MODE_IN_CALL);
        assertTrue(CallDirections.allowed(app,"example.dialer"));
        shadowOf(phone).setCallState(TelephonyManager.CALL_STATE_IDLE);
        CallDirections.observe(app,AudioManager.MODE_NORMAL);
        shadowOf(phone).setCallState(TelephonyManager.CALL_STATE_OFFHOOK);
        assertFalse(CallDirections.allowed(app,"example.dialer"));
        settings.edit().putInt(CallDirectionPolicy.KEY,1).commit();
        assertTrue(CallDirections.allowed(app,"example.dialer"));
        shadowOf(app).denyPermissions(android.Manifest.permission.READ_PHONE_STATE);
        assertFalse(CallDirections.allowed(app,"example.dialer"));
    }

    @Test public void callPreferencesRoundTripIndependentlyOfAudio() throws Exception {
        assertEquals("m4a",CallOutput.format(app));
        assertEquals(96000,CallOutput.bitrate(app));
        for(int rate:new int[]{64,96,128,192}) {
            settings.edit().putInt("call_bitrate",rate).commit();
            assertEquals(rate*1000, CallOutput.bitrate(app));
        }
        settings.edit().putString("audio_format","m4a").putString("call_format","wav")
                .putInt(CallDirectionPolicy.KEY,1).commit();
        byte[] backup=SettingsBackup.export(app);
        settings.edit().clear().commit();
        SettingsBackup.restore(app,new ByteArrayInputStream(backup));
        assertEquals(1,CallDirections.filter(app));
        assertEquals("wav",CallOutput.format(app));
        assertEquals(192000,CallOutput.bitrate(app));
        assertEquals("m4a",settings.getString("audio_format",""));
    }

    @Test public void captureUsesCallSettingsOnlyForCalls() throws Exception {
        settings.edit().putString("audio_format","wav").putInt("audio_bitrate",128).commit();
        AudioInputs.Input silence = new AudioInputs.Input(){
            public void close(){} public void stop(){} public String label(){return "test";}
            public int read(byte[] b){ return 0; }
        };
        Field ext=Capture.class.getDeclaredField("extension"), rate=Capture.class.getDeclaredField("bitrate");
        ext.setAccessible(true);rate.setAccessible(true);
        for(String kind : new String[]{"audio","call"}) for(boolean automatic:new boolean[]{false,true}) {
            Capture capture = new Capture(app,automatic,"fixture","AUTO",kind,silence,(c,r)->{});
            assertEquals("audio".equals(kind)?"wav":"m4a",ext.get(capture));
            assertEquals("audio".equals(kind)?128000:96000,rate.getInt(capture));
            capture.cancel();
        }
    }

    @Test public void grantsFollowActualOutputAndLeaveOriginalUntouched() throws Exception {
        String id = example("call");
        byte[] original=Files.readAllBytes(store.audio(id).toPath());
        Uri uri = ShareGrants.create(app,id);
        assertEquals(96000,Codec.rate);
        assertEquals("audio/mp4",ShareGrants.mime(app,uri));
        assertEquals("Mẫu.m4a",ShareGrants.name(app,uri));
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(ShareGrants.file(app,uri).toPath()));
        ArrayList<Uri> uris=new ArrayList<>();
        uris.add(uri);
        Intent sent=ShareFlow.intent(app,uris);
        assertEquals(Intent.ACTION_SEND,sent.getAction());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,sent.getFlags());
        assertEquals("audio/mp4",sent.getType());
        uris.add(ShareGrants.create(app,example("audio")));
        assertEquals("audio/wav",ShareGrants.mime(app,uris.get(1)));
        Intent batch=ShareFlow.intent(app,uris);
        assertEquals(Intent.ACTION_SEND_MULTIPLE,batch.getAction());
        assertEquals("audio/*",batch.getType());
        assertEquals(2,batch.getClipData().getItemCount());
        ShareFlow.discard(uris);
        assertArrayEquals(original,Files.readAllBytes(store.audio(id).toPath()));
        try { ShareGrants.file(app,uri);fail(); } catch(FileNotFoundException ok) {}
    }

    @Test public void wavExportDecodesOnlyTheTemporaryCopy() throws Exception {
        String id = UUID.randomUUID().toString();
        store.save(new JSONObject().put("id",id).put("kind","call").put("extension","m4a"));
        File original = store.file(id,"m4a");
        Files.write(original.toPath(),new byte[]{7,8,9});
        settings.edit().putString("call_format","wav").commit();
        Uri grant = ShareGrants.create(app,id);
        assertEquals("audio/wav",ShareGrants.mime(app,grant));
        assertEquals(16000,PcmWave.info(ShareGrants.file(app,grant))[0]);
        assertArrayEquals(new byte[]{7,8,9},Files.readAllBytes(original.toPath()));
        ShareGrants.discard(grant);
    }

    @Test public void failedConversionCleansTempAndLockedFileCannotShare() throws Exception {
        String id=example("call");
        byte[] original=Files.readAllBytes(store.audio(id).toPath());
        Codec.fail=true;
        try { ShareGrants.create(app,id);fail(); }catch(IOException expected){}
        assertArrayEquals(original,Files.readAllBytes(store.audio(id).toPath()));
        assertEquals(0,app.getCacheDir().listFiles((d,n)->n.startsWith("share-")).length);
        assertTrue(FileVault.sealed(app,id).createNewFile());
        try { ShareGrants.create(app,id);fail(); }catch(SecurityException expected){}
    }
}
