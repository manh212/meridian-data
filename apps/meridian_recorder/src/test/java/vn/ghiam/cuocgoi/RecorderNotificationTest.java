package vn.ghiam.cuocgoi;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

import android.app.*;
import android.content.*;
import android.os.Looper;
import android.media.AudioManager;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.*;
import org.robolectric.annotation.*;

/** No hardware, real files or calls. The service, activities and notification manager use their
 * normal lifecycle; the microphone worker is replaced before the recorder is constructed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,instrumentedPackages="vn.ghiam.cuocgoi",
        shadows={RecorderNotificationTest.FakeCapture.class})
public class RecorderNotificationTest {
    @Implements(value=Capture.class,isInAndroidSdk=false)
    public static class FakeCapture {
        @org.robolectric.annotation.RealObject Capture real;
        @Implementation protected void __constructor__(Context c, boolean auto, String label, String mode, String kind,
                AudioInputs.Input input, Capture.Listener listener) {
            real.running=true;
            setField(real,"automatic",auto);
            setField(real,"listener",listener);
        }
        @Implementation protected void start() {}
        @Implementation protected void stop() { real.running=false; }
        @Implementation protected long duration() { return 0L; }
        @Implementation protected List<String> savedIds() { return Collections.emptyList(); }
    }

    private Application app;
    private NotificationManager notices;
    private SharedPreferences prefs;
    private ActivityController<MainActivity> ui;
    private ServiceController<RecordService> controller;
    private RecordService service;
    private int start;
    private void idle() { shadowOf(Looper.getMainLooper()).idle(); }
    private void create() {
        controller=Robolectric.buildService(RecordService.class).create();
        service=controller.get();
    }
    private void reader(boolean enabled) {
        android.provider.Settings.Secure.putString(app.getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (enabled ? app.getPackageName() : "different.app") + "/com.google.android.marvin.talkback.TalkBackService");
        app.getContentResolver().notifyChange(android.provider.Settings.Secure.getUriFor(
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), null);
        idle();
    }
    @Before public void init() {
        app=RuntimeEnvironment.getApplication();
        reader(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS,android.Manifest.permission.RECORD_AUDIO,
                android.Manifest.permission.CAMERA);
        prefs=app.getSharedPreferences("recorder",0);
        prefs.edit().clear().putBoolean("setup_complete10",true).putBoolean("auto_initialized16",true)
                .putBoolean("countdown_sound",false).commit();
        notices=app.getSystemService(NotificationManager.class);
        create();
    }
    @Test public void anotherReaderCannotStartOrArmButDoesNotClearAutoChoice() {
        prefs.edit().putBoolean("auto_requested",true).putBoolean("schedule_enabled",true).apply();
        reader(false);
        assertFalse(ReaderAccess.enabled(app));
        for (String action : new String[]{ RecordService.START,RecordService.VIDEO,RecordService.INTERNAL,
                RecordService.QUICK_START, RecordService.CALL_CONSENT, RecordService.ARM }) {
            send(action);
            assertFalse(RecordService.starting);
            assertFalse(RecordService.recording);
        }
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("automatic",true));
        new ScheduleReceiver().onReceive(app, new Intent("schedule_tick"));
        assertTrue(prefs.getBoolean("auto_requested",false));
        assertTrue(prefs.getBoolean("schedule_enabled",false));
        assertEquals(ReaderAccess.MESSAGE, RecorderCommands.executeAndDescribe(app,"quick_start"));
        assertEquals(ReaderAccess.MESSAGE, RecorderCommands.executeAndDescribe(app,"trim_keep_ab"));
        assertNull(shadowOf(app).getNextStartedActivity());
        assertNull(shadowOf(app).getNextStartedService());
        reader(true);
        assertFalse(RecordService.starting);
        assertFalse(RecordService.recording);
    }

    @Test public void disablingCancelsCountdownWithoutStartingCapture() {
        prefs.edit().putInt("audio_countdown",10).apply();
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","audio"));
        assertTrue(RecordService.starting);
        reader(false);
        assertFalse(RecordService.starting);
        assertFalse(RecordService.recording);
        assertNull(getField(service,"capture"));
        gone();
    }

    @Test public void disablingKeepsPausedCaptureAndStopSaveNotification() throws Exception {
        send(enter());
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","audio"));
        for(int i=0;i<200&&!RecordService.recording;i++){idle();Thread.sleep(10);}
        assertTrue(RecordService.recording);
        send(RecordService.PAUSE);
        reader(false);
        send(RecordService.QUICK_START);
        shown("Đã tạm dừng");
        assertTrue(RecordService.paused);
        Capture c=getField(service,"capture");
        assertTrue(c.running);
        send(RecordService.STOP);
        assertFalse(c.running);
        Capture.Listener callback=getField(c,"listener");
        callback.ended(c,"Saved");
        idle();gone();
    }

    @After public void end() {
        if(ui!=null)ui.pause().stop().destroy();
        if(controller!=null)controller.destroy();
    }
    private Intent enter() {
        ui=Robolectric.buildActivity(MainActivity.class,new Intent(app,MainActivity.class).setAction(Intent.ACTION_MAIN)).setup();
        idle();
        Intent i;
        while((i=shadowOf(app).getNextStartedService())!=null)
            if(RecordService.CONTROL.equals(i.getAction())) return i;
        throw new AssertionError("Missing activity controls request");
    }
    private void leave() {ui.pause().stop().destroy();ui=null;idle();}
    private int send(Intent i){return service.onStartCommand(i,0,++start);}
    private int send(String action){return send(new Intent(app,RecordService.class).setAction(action));}
    private Notification panel(){return shadowOf(notices).getNotification(100);}
    private void shown(String label) {
        assertNotNull(RecordService.message,panel());
        assertEquals("recording",panel().getChannelId());
        assertTrue(panel().extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(label));
    }
    private void gone() {
        assertNull(panel());
        assertTrue(shadowOf(service).isStoppedBySelf());
    }
    @Test public void homeBackTaskAndLateControlsCannotResurrectIdle() {
        send(enter());
        shown("Chọn loại");
        service.onTaskRemoved(new Intent(app,Activity.class));
        shown("Chọn loại");
        ui.pause().stop();gone();
        ui.destroy();ui=null;
        assertEquals(Service.START_NOT_STICKY,send(RecordService.CONTROL));gone();
        controller.destroy(); create();
        send(enter());
        ui.get().onBackPressed();
        leave();gone();
        controller.destroy(); create();
        send(enter());
        service.onTaskRemoved(new Intent(app,MainActivity.class));
        gone();
        leave();
    }
    @Test public void idleRebootAndScheduleKeepArmedWithoutRecreatingPanel(){
        prefs.edit().putBoolean("auto_requested",true).apply();
        send(enter());leave();gone();
        if(controller!=null)controller.destroy();
        assertTrue(RecordService.armed);
        AutoRecording.restore(app);
        new ScheduleReceiver().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        new ScheduleReceiver().onReceive(app,new Intent("schedule_tick"));
        assertNull(shadowOf(app).getNextStartedService());
        assertTrue(DailySchedule.requested(app));
        create();
        assertEquals(Service.START_NOT_STICKY,send((Intent)null));gone();
        assertTrue(RecordService.armed);
    }
    @Test public void savedAndFailureNoticesAreScopedAndDoNotDeleteReview() {
        send(enter());
        prefs.edit().putString("pending_review","[1]").apply();
        callInstanceMethod(service,"postReviewNotification",ClassParameter.from(String.class,"[1]"),ClassParameter.from(String.class,"audio"));
        callInstanceMethod(service,"postInputFailure",ClassParameter.from(String.class,"Synthetic failure"));
        assertNotNull(shadowOf(notices).getNotification(101));
        assertNotNull(shadowOf(notices).getNotification(102));
        Notification other=new Notification.Builder(app,"recording_done").setContentTitle("Other").setSmallIcon(android.R.drawable.ic_dialog_info).build();
        notices.notify(4187,other);
        notices.notify("another",101,other);
        notices.notify(108,other);
        leave();gone();
        assertNull(shadowOf(notices).getNotification(101));
        assertNull(shadowOf(notices).getNotification(102));
        assertNotNull(shadowOf(notices).getNotification(4187));
        assertNotNull(shadowOf(notices).getNotification("another",101));
        assertNotNull(shadowOf(notices).getNotification(108));
        assertEquals("[1]",prefs.getString("pending_review",""));
    }
    @Test public void lateIdleActionsCannotTouchNewStartOrOtherOwners() {
        send(enter());
        notices.createNotificationChannel(new NotificationChannel("other","Other",NotificationManager.IMPORTANCE_DEFAULT));
        Notification unrelated=new Notification.Builder(app,"other").setContentTitle("Hoàn tất khác")
                .setSmallIcon(android.R.drawable.ic_dialog_info).build();
        notices.notify(101,unrelated);notices.notify(102,unrelated);
        prefs.edit().putInt("audio_countdown",10).apply();
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","audio"));
        leave();
        send(RecordService.CONTROL);
        send(RecordService.EXIT);
        send(RecordService.PAUSE);
        send(RecordService.STOP_CALL);
        assertTrue(RecordService.starting);
        shown("Còn");
        assertNotNull(shadowOf(notices).getNotification(101));
        assertNotNull(shadowOf(notices).getNotification(102));
        send(RecordService.STOP);gone();
        service.onTaskRemoved(new Intent(app,MainActivity.class));
        gone();
    }
    @Test public void stopDuringVisibleCountdownDoesNotRepostChoices() {
        send(enter());
        prefs.edit().putInt("audio_countdown",10).apply();
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","audio"));
        shown("Còn");
        send(RecordService.STOP);gone();
        leave();gone();
    }
    @Test public void cameraCountdownKeepsCancelUntilStopped() {
        prefs.edit().putInt("video_countdown",10).putInt("video_audio_type",0).apply();
        send(enter());
        send(new Intent(app,RecordService.class).setAction(RecordService.VIDEO).putExtra("video_mode",1));
        leave();
        service.onTaskRemoved(new Intent(app,MainActivity.class));
        assertTrue(RecordService.starting);
        shown("Còn");
        send(RecordService.STOP);gone();
        assertFalse(RecordService.starting);
        assertFalse(RecordService.isCameraActive());
    }
    @Test public void activePauseStopAndAsyncFinishNeverBecomeIdlePanel() throws Exception {
        send(enter());
        prefs.edit().putBoolean("controls_hidden",true).apply();
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","audio"));
        for(int i=0;i<200&&!RecordService.recording;i++){idle();Thread.sleep(10);}
        assertTrue(RecordService.message,RecordService.recording);
        shown("Đang ghi");
        send(RecordService.PAUSE);
        leave();
        service.onTaskRemoved(new Intent(app,MainActivity.class));
        send(RecordService.EXIT);shown("Đã tạm dừng");
        assertTrue(RecordService.paused);
        send(RecordService.PAUSE);shown("Đang ghi");
        send(RecordService.STOP);
        Capture c=getField(service,"capture");
        assertNotNull(c);
        assertFalse(c.running);
        assertNotNull(panel());
        Capture.Listener callback=getField(c,"listener");
        callback.ended(c,"Saved");
        idle();gone();
        assertFalse(RecordService.recording);
        assertFalse(RecordService.paused);
    }
    @Test public void consentTimeoutOnlyCancelsMatchingPendingSession() {
        prefs.edit().putString("source","PROJECTION").apply();
        send(new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","call"));
        int ticket=RecordService.pendingConsentTicket;
        assertNotEquals(0,ticket);
        shown("Chờ quyền");
        callInstanceMethod(service,"expireConsent",ClassParameter.from(int.class,ticket+1));
        assertEquals(ticket,RecordService.pendingConsentTicket);
        callInstanceMethod(service,"expireConsent",ClassParameter.from(int.class,ticket));
        assertEquals(0,RecordService.pendingConsentTicket);
        gone();
        send(new Intent(app,RecordService.class).setAction(RecordService.CALL_CONSENT).putExtra("ticket",ticket));
        assertFalse(RecordService.starting);
        gone();
    }
    @Test public void distinctCallsPreserveLatchAcrossServiceRestartUntilStableIdle() {
        prefs.edit().putBoolean("auto_requested",true).putInt("call_countdown",10).apply();
        controller.destroy();create();
        AudioManager audio=app.getSystemService(AudioManager.class);
        audio.setMode(AudioManager.MODE_IN_CALL);
        Intent attempt=new Intent(app,RecordService.class).setAction(RecordService.START).putExtra("kind","call").putExtra("automatic",true);
        send(attempt);
        assertTrue(RecordService.message,RecordService.starting);
        assertTrue(prefs.getBoolean("automatic_call_attempted",false));
        send(RecordService.STOP);gone();
        controller.destroy();create();
        send(attempt);
        assertFalse(RecordService.starting);
        if(controller!=null)controller.destroy();
        MeridianCallMonitor.observeCallWindow(prefs,false,100);
        MeridianCallMonitor.observeCallWindow(prefs,false,3049);
        assertTrue(prefs.getBoolean("automatic_call_attempted",false));
        MeridianCallMonitor.observeCallWindow(prefs,true,3050);
        MeridianCallMonitor.observeCallWindow(prefs,false,3060);
        MeridianCallMonitor.observeCallWindow(prefs,false,6060);
        assertFalse(prefs.getBoolean("automatic_call_attempted",false));
        create();send(attempt);
        assertTrue(RecordService.starting);shown("Còn");
        assertTrue(DailySchedule.requested(app));
        send(RecordService.STOP);
    }
}
