package com.audiobook.blind;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

/** Synthetic Android scheduler, news and audio only. No network, notifications or real jobs. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35, instrumentedPackages={"com.audiobook.blind"},
        shadows={DailyScheduleTest.FakeSources.class, DailyScheduleTest.NoFeed.class})
public class DailyScheduleTest {
    @Implements(value=Daily.class, isInAndroidSdk=false)
    public static class FakeSources {
        static int built, audio;
        static String date;
        static boolean turnOff;
        @Implementation protected static List<Daily.Bulletin> compose(Daily.Plan plan, Daily.Progress progress) {
            built++; date = plan.date;
            if (turnOff) new Prefs(plan.context).dailyAuto(false);
            Daily.Bulletin b = new Daily.Bulletin();
            b.key = plan.keys.get(0); b.slot = plan.slot; b.title = "Bản tin mẫu";
            b.created = plan.now; b.date = plan.date;
            b.scripts.add("Nội dung thử"); b.voices.add(null);
            return Collections.singletonList(b);
        }
        @Implementation protected static Prefs.Voice synth(Context c, File folder, Prefs.Voice voice,
                                                            String text, AtomicBoolean stop) {
            audio++;
            return voice;
        }
    }
    @Implements(value=Feed.class, isInAndroidSdk=false)
    public static class NoFeed {
        @Implementation protected static List<Feed.Story> load(Catalog.Source source, String url) {
            return Collections.emptyList();
        }
    }
    public static class JobHost extends JobService {
        public boolean onStartJob(JobParameters params) { throw new AssertionError(); }
        public boolean onStopJob(JobParameters params) { throw new AssertionError(); }
    }

    private Context c;
    private Prefs prefs;
    private JobScheduler jobs;
    private DocBaoActivity open(boolean settings) {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        host.setIntent(DocBaoHost.activityIntent(host, settings ? UtilitySettingsActivity.class : DocBaoActivity.class));
        DocBaoRouterActivity router = new DocBaoRouterActivity();
        router.onCreate(host, null);
        return callInstanceMethod(router, "top");
    }
    private View row(DocBaoActivity screen, String label) {
        LinearLayout list = getField(screen, "content");
        for (int i=0; i<list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v;
        }
        throw new AssertionError(label);
    }
    private void click(View v) {
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
    }
    private void quick(View v, String verb) {
        for (AccessibilityNodeInfo.AccessibilityAction a : v.createAccessibilityNodeInfo().getActionList()) {
            if ((verb + " tự động tổng hợp bản tin khi tới giờ").contentEquals(String.valueOf(a.getLabel()))) {
                assertTrue(v.performAccessibilityAction(a.getId(), null));
                return;
            }
        }
        fail(verb);
    }
    private Intent nextService() {
        return shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
    }
    @Before public void setup() {
        c = RuntimeEnvironment.getApplication();
        jobs = c.getSystemService(JobScheduler.class);
        c.getSharedPreferences("docbao",0).edit().clear().commit();
        prefs = new Prefs(c);
        FakeSources.turnOff = false; FakeSources.built = FakeSources.audio = 0;
        Daily.nextAlarm = 0;
    }

    @Test public void dailyTabDoesNotInterruptWithoutPowerOrExactAlarmAccess() {
        prefs.weekOn(false);
        prefs.hotOn(false);
        prefs.dailySlots(Collections.singleton("NOON"));
        prefs.dailyOnline(true);
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        android.os.PowerManager power = c.getSystemService(android.os.PowerManager.class);
        shadowOf(power).setIgnoringBatteryOptimizations(c.getPackageName(), false);
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        shadowOf(alarms).setCanScheduleExactAlarms(false);
        DocBaoActivity settings = open(true);
        click(row(settings, "Bản tin tự động"));
        click(row(settings, "Tự tổng hợp bản tin"));
        assertTrue(prefs.dailyAuto());
        assertNotNull(nextService());
        assertTrue(Daily.nextAlarm > 0);
        assertTrue(shadowOf(alarms).getScheduledAlarms().stream().anyMatch(a ->
                a.getTriggerAtMs() == Daily.nextAlarm && a.getWindowLengthMs() != 0 && a.isAllowWhileIdle()));
        assertNull(shadowOf(settings.hostActivity()).getLastRequestedPermission());
        DocBaoActivity screen = open(false);
        View tab = getField(screen, "briefTab");
        assertTrue(tab.performClick());
        shadowOf(Looper.getMainLooper()).idleFor(1, java.util.concurrent.TimeUnit.SECONDS);
        android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(dialog == null || !dialog.isShowing());
        assertNull(shadowOf(screen.hostActivity()).getLastRequestedPermission());
        assertNull(shadowOf(screen.hostActivity()).getNextStartedActivity());
        assertTrue(prefs.dailyAuto());
        assertFalse(prefs.dailyOnline());
        assertEquals(Collections.singleton("NOON"), prefs.dailySlots());
        assertFalse(power.isIgnoringBatteryOptimizations(c.getPackageName()));
        assertFalse(alarms.canScheduleExactAlarms());
        screen.onDestroy();
        settings.onDestroy();
    }

    @Test public void notificationPermissionOnlyFollowsExplicitOptIn() {
        prefs.weekOn(false);
        prefs.hotOn(false);
        prefs.dailyNotify(false);
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        DocBaoActivity screen = open(true);
        click(row(screen, "Bản tin tự động"));
        assertNull(shadowOf(screen.hostActivity()).getLastRequestedPermission());
        click(row(screen, "Thông báo bản tin mới"));
        assertArrayEquals(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                shadowOf(screen.hostActivity()).getLastRequestedPermission().requestedPermissions);
        Intent prompt = shadowOf(screen.hostActivity()).getNextStartedActivity();
        if (prompt != null) assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", prompt.getAction());
        screen.onRequestPermissionsResult(6, new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        shadowOf(Looper.getMainLooper()).idleFor(1, java.util.concurrent.TimeUnit.SECONDS);
        assertNull(shadowOf(screen.hostActivity()).getNextStartedActivity());
        assertFalse(prefs.dailyAuto());
        assertNull(nextService());
        screen.onDestroy();
    }

    @Test public void backgroundStartDeniedUsesOneDeferredJobAndRespectsOptOut() {
        prefs.weekOn(false);
        prefs.hotOn(false);
        prefs.dailyAuto(true);
        Context restricted = new android.content.ContextWrapper(c) {
            @Override public android.content.ComponentName startForegroundService(Intent intent) {
                throw new IllegalStateException("Background start denied");
            }
        };
        shadowOf(jobs).failOnJob(Daily.JOB + 2);
        Daily.kick(restricted);
        Daily.kick(restricted);
        assertNull(nextService());
        assertNull(jobs.getPendingJob(Daily.JOB + 2));
        assertNotNull(jobs.getPendingJob(Daily.JOB));
        assertEquals(1, jobs.getAllPendingJobs().stream().filter(j -> j.getId() == Daily.JOB).count());
        prefs.dailyAuto(false);
        Daily.schedule(restricted);
        assertNull(jobs.getPendingJob(Daily.JOB));
        assertFalse(prefs.dailyOnline());
    }

    @Test public void delayedSlotCatchesUpOnlyInItsWindowAndOptOutCancelsWork() {
        prefs.weekOn(false);
        prefs.hotOn(false);
        prefs.dailySlots(Collections.singleton("NOON"));
        prefs.dailyAuto(true);
        prefs.firstBuilt(true);
        long noon = Daily.Slot.NOON.at(System.currentTimeMillis());
        Set<Daily.Slot> slots = Daily.enabledSlots(prefs);
        assertNull(Daily.dueNow(noon - 6 * 60_000L, slots));
        assertEquals(Daily.Slot.NOON, Daily.dueNow(noon, slots));
        assertTrue(Daily.slotMissing(c, noon + 90 * 60_000L));
        assertFalse(Daily.slotMissing(c, noon + Daily.CATCH_UP + 1L));
        Daily.later(c, false);
        assertNotNull(jobs.getPendingJob(Daily.JOB));
        prefs.dailyAuto(false);
        new DailyReceiver().onReceive(c, new Intent(DailyReceiver.ALARM));
        assertNull(jobs.getPendingJob(Daily.JOB));
        assertNull(nextService());
        assertEquals(0, Daily.nextAlarm);
        assertFalse(Daily.slotMissing(c, noon));
    }

    @Test public void freshDefaultOffAndSettingsQuickActionShareOneSwitch() {
        assertFalse(prefs.dailyAuto());
        assertFalse(prefs.dailyOnline());
        assertTrue(prefs.weekOn());
        assertTrue(prefs.hotOn());
        prefs.weekOn(false); prefs.hotOn(false);
        DocBaoActivity screen = open(true);
        View action = row(screen, "Bản tin tự động");
        click(action);
        View toggle = row(screen, "Tự tổng hợp bản tin");
        assertFalse(toggle.createAccessibilityNodeInfo().isChecked());
        assertFalse(c.getSharedPreferences("docbao",0).contains("daily_auto"));
        assertNull(nextService());
        click(toggle);
        assertTrue(new Prefs(c).dailyAuto());
        assertTrue(Daily.nextAlarm > 0);
        assertNotNull(jobs.getPendingJob(DocBaoHost.JOB_HOT));
        assertFalse(nextService().getBooleanExtra(DailyService.EXTRA_AUDIO,true));
        click(toggle);
        assertFalse(new Prefs(c).dailyAuto());
        assertEquals(0, Daily.nextAlarm);
        assertNull(jobs.getPendingJob(DocBaoHost.JOB_HOT));
        assertNull(nextService());
        screen.onBackPressed();
        shadowOf(Looper.getMainLooper()).idle();
        quick(row(screen,"Bản tin tự động"), "Bật");
        assertTrue(prefs.dailyAuto());
        quick(row(screen,"Bản tin tự động"), "Tắt");
        assertFalse(prefs.dailyAuto());
    }

    @Test public void explicitOptInAndOptOutSurviveBootAndUpdates() {
        prefs.weekOn(false);
        prefs.hotOn(false);
        prefs.dailySlots(Collections.singleton("NOON"));
        for (boolean choice : new boolean[]{true,false}) {
            prefs.dailyAuto(choice);
            for (String action : new String[]{Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED,
                    "android.intent.action.QUICKBOOT_POWERON", DailyReceiver.ALARM}) {
                new DailyReceiver().onReceive(c,new Intent(action));
                assertEquals(choice,new Prefs(c).dailyAuto());
                assertEquals(choice,Daily.nextAlarm > 0);
                assertEquals(choice,nextService() != null);
                assertEquals(Collections.singleton("NOON"),new Prefs(c).dailySlots());
            }
        }
    }

    @Test public void legacyAlarmJobAndLateServiceCannotBuildOrRetryWhenUnset() {
        prefs.weekOn(false); prefs.hotOn(false);
        prefs.firstBuilt(true); prefs.dailyOnline(true);
        jobs.schedule(DocBaoHost.jobBuilder(c, Daily.JOB, DailyJob.class).setMinimumLatency(10).build());
        jobs.schedule(DocBaoHost.jobBuilder(c, Daily.JOB+2, DailyJob.class).setMinimumLatency(10).build());
        jobs.schedule(DocBaoHost.jobBuilder(c, Daily.JOB+8, DailyJob.class).setMinimumLatency(10).build());
        Daily.nextAlarm=123;
        new DailyReceiver().onReceive(c,new Intent(DailyReceiver.ALARM));
        assertNull(nextService());
        assertEquals(0, Daily.nextAlarm);
        assertNull(jobs.getPendingJob(Daily.JOB));
        assertNull(jobs.getPendingJob(Daily.JOB+2));
        assertNotNull(jobs.getPendingJob(Daily.JOB+8));
        assertTrue(shadowOf(c.getSystemService(AlarmManager.class)).getScheduledAlarms().isEmpty());
        JobHost host = Robolectric.buildService(JobHost.class).create().get();
        DailyJob job = new DailyJob();
        assertFalse(job.onStartJob(host,null));
        assertFalse(job.onStopJob(host,null));
        DocBaoServiceHost bridge = new DocBaoServiceHost();
        bridge.onCreate(host);
        bridge.onStartCommand(DocBaoHost.serviceIntent(c,DocBaoHost.SVC_DAILY),0,1);
        assertNull(getField(bridge, "dailyService"));
        bridge.onDestroy();
        assertTrue(Daily.work(c,new AtomicBoolean()));
        Daily.later(c,false);
        assertFalse(Daily.expedited(c));
        assertNull(jobs.getPendingJob(Daily.JOB));
        assertTrue(shadowOf(c.getSystemService(NotificationManager.class)).getAllNotifications().isEmpty());
        assertFalse(c.getSharedPreferences("docbao",0).contains("daily_auto"));
        assertTrue(new Prefs(c).firstBuilt());
        assertEquals(0,FakeSources.built + FakeSources.audio);
    }

    @Test public void sharedWeekCustomAndHotSchedulesRemainIndependent() {
        prefs.dailyAuto(false);
        prefs.dailyOnline(true);
        Calendar calendar = Calendar.getInstance(Daily.ZONE);
        calendar.set(2026,Calendar.DECEMBER,13,20,0,0);
        long sunday = calendar.getTimeInMillis();
        assertTrue(Daily.scheduledWork(prefs,sunday));
        assertFalse(Daily.scheduledWork(prefs,Daily.timeOn(sunday,6,30)));
        android.os.SystemClock.setCurrentTimeMillis(sunday);
        Daily.schedule(c); Hot.schedule(c);
        assertEquals(Daily.next(sunday, Collections.emptySet(), Collections.emptyList(), true), Daily.nextAlarm);
        assertNotNull(jobs.getPendingJob(DocBaoHost.JOB_HOT));
        prefs.weekOn(false);
        Daily.Custom custom = new Daily.Custom();
        custom.times.add("06:30");
        Daily.saveCustoms(prefs,Collections.singletonList(custom));
        assertTrue(Daily.scheduledWork(prefs,Daily.timeOn(sunday,6,30)));
        assertFalse(Daily.scheduledWork(prefs,sunday));
        Daily.schedule(c);
        assertEquals(Daily.next(sunday,Collections.emptySet(),Daily.customs(prefs),false),Daily.nextAlarm);
        assertFalse(new Prefs(c).dailyOnline());
        assertFalse(new Prefs(c).dailyAuto());
    }

    @Test public void independentCustomMayBuildAndForeignJobIsNotCancelled() {
        prefs.weekOn(false);
        jobs.schedule(DocBaoHost.jobBuilder(c, Daily.JOB, HotJob.class).setMinimumLatency(10).build());
        Daily.schedule(c);
        assertNotNull(jobs.getPendingJob(Daily.JOB));
        Daily.Custom box = new Daily.Custom();
        box.times.add("12:00");
        Daily.saveCustoms(prefs, Collections.singletonList(box));
        android.os.SystemClock.setCurrentTimeMillis(Daily.timeOn(1797119876000L,12,0));
        assertTrue(Daily.work(c,new AtomicBoolean()));
        assertEquals(1, FakeSources.built);
        assertEquals(box.key(), Daily.list(c,FakeSources.date).get(0).key);
        assertFalse(prefs.firstBuilt());
        assertFalse(prefs.dailyAuto());
    }

    @Test public void coldStartAndRetiredAudioControlsNeverEnableAutomaticBuild() {
        prefs.weekOn(false); prefs.hotOn(false);
        prefs.dailyOnline(true);
        DocBaoActivity active = open(false);
        assertNull(nextService());
        assertEquals(0,Daily.nextAlarm);
        active.onDestroy();
        DocBaoActivity settings = open(true);
        click(row(settings,"Bản tin tự động"));
        assertNull(nextService());
        LinearLayout rows = getField(settings, "content");
        for (int i = 0; i < rows.getChildCount(); i++) {
            View child = rows.getChildAt(i);
            if (child instanceof TextView) {
                assertNotEquals("Tạo sẵn âm thanh ngay", ((TextView) child).getText().toString());
            }
        }
        assertFalse(new Prefs(c).dailyAuto());
        assertFalse(Daily.allowed(c, true));
        assertNull(jobs.getPendingJob(Daily.AUDIO_JOB));
        Daily.requestAudio(c);
        assertNull(nextService());
    }

    @Test public void delayedBuildRechecksSwitchAndManualGenerationStillWorks() {
        prefs.weekOn(false);
        prefs.dailyAuto(true); prefs.dailyOnline(true);
        FakeSources.turnOff = true;
        int saved = callStaticMethod(Daily.class, "build", ClassParameter.from(Context.class,c),
                ClassParameter.from(Daily.Slot.class,Daily.Slot.MORNING),
                ClassParameter.from(AtomicBoolean.class,new AtomicBoolean()),
                ClassParameter.from(boolean.class,true),ClassParameter.from(boolean.class,true));
        assertEquals(0,saved);
        assertTrue(Daily.list(c,FakeSources.date).isEmpty());
        assertTrue(shadowOf(c.getSystemService(NotificationManager.class)).getAllNotifications().isEmpty());
        assertFalse(prefs.dailyAuto());
        FakeSources.turnOff=false;
        assertEquals(1,Daily.build(c,Daily.Slot.MORNING,new AtomicBoolean(),false));
        assertEquals(2,FakeSources.built);
        assertEquals(1, Daily.list(c,FakeSources.date).size());
        assertEquals(0,Daily.prepare(c,new AtomicBoolean(),false));
        assertEquals(0,FakeSources.audio);
        assertEquals(0,Daily.prepare(c,new AtomicBoolean(),true));
        assertEquals(0,FakeSources.audio);
        assertFalse(new Prefs(c).dailyAuto());
    }
}
