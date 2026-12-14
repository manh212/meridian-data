package vn.ghiam.cuocgoi;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telecom.TelecomManager;
import android.view.accessibility.AccessibilityEvent;
import androidx.annotation.Keep;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import java.util.Collections;

/**
 * Replaces the standalone {@code CallAccessibilityService} by receiving foreground window events
 * directly from Meridian's {@code TalkBackService} and acting as {@link RecorderHostBridge.RecorderController}.
 */
@Keep
public final class MeridianCallMonitor
        implements RecorderHostBridge.CallMonitor, RecorderHostBridge.RecorderController {
    public static volatile boolean connected;
    static volatile String activePackage = "";
    static volatile boolean inCall;
    static volatile int audioMode;

    private static volatile boolean suppressed;
    private static long normalSince;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CallGate gate = new CallGate();
    private Context appContext;
    private String foreground = "";
    private String stickyCallPackage = "";
    private String lastDetectorState="";
    private long lastEvent;
    private long schedulePoll;
    private boolean tickerStarted;

    public MeridianCallMonitor() {}

    static boolean isConnected() {
        return connected || RecorderHostBridge.isScreenReaderActive();
    }

    static void suppressCurrent() {
        suppressed = true;
        normalSince = 0;
    }

    static void allowCurrent() {
        suppressed = false;
        normalSince = 0;
    }

    static void observeCallWindow(SharedPreferences prefs, boolean calling, long now) {
        if (calling) { normalSince = 0; return; }
        if (normalSince == 0) normalSince = now;
        if (now - normalSince < 3000L) return;
        suppressed = false;
        // While recording, the live AutomaticCallGate owns this latch. When idle
        // no service tick remains to release it for the next distinct call.
        if (!RecordService.running && prefs.getBoolean("automatic_call_attempted", false))
            prefs.edit().remove("automatic_call_attempted").apply();
    }

    @Override
    public boolean executeCommand(Context context, String commandId) {
        return RecorderCommands.dispatch(context, commandId);
    }

    @Override
    public String statusSummary(Context context) {
        return RecorderCommands.statusSummary(context);
    }

    @Override
    public boolean isRecordingOrStarting() {
        return RecordService.recording || RecordService.starting;
    }

    @Override
    public boolean isCameraInUse() {
        return RecordService.isCameraActive();
    }

    @Override
    public void releaseCameraIfActive(Context context) {
        RecordService.stopForCameraConflict(context);
    }

    @Override
    public void updateCallerHint(String packageName, String callerHint) {
        CallerNotices.recordHint(packageName, callerHint);
    }

    @Override
    public String diagnosticLogs(Context context) {
        if (context == null) {
            return "";
        }
        return "armed=" + RecordService.armed
                + "; recording=" + RecordService.recording
                + "; starting=" + RecordService.starting
                + "; camera=" + RecordService.cameraActive
                + "; inCall=" + inCall
                + "; host_debug=" + DebugJournal.enabled()
                + "\n" + AudioDiagnostics.settings(context)
                + "\n" + DebugJournal.diagnostics();
    }

    @Override
    public void start(Context context) {
        if(context==null||!RecorderHostBridge.isScreenReaderActive())return;
        RecorderInit.ensureInitialized(context);
        RecorderHostBridge.registerController(this);
        if (this.appContext == null) {
            this.appContext = context.getApplicationContext() != null
                    ? context.getApplicationContext()
                    : context;
        }
        connected = true;
        if (!this.tickerStarted) {
            this.tickerStarted = true;
            AutoRecording.restore(this.appContext);
            this.handler.post(this.tick);
        }
    }

    @Override
    public void onAccessibilityEvent(Context context, AccessibilityEvent event) {
        if (context == null || event == null) {
            return;
        }
        start(context);
        CallDirections.notice(context, event);
        CharSequence pkg = event.getPackageName();
        if (pkg == null) {
            return;
        }
        String name = pkg.toString();
        if (name.equals(this.appContext.getPackageName())
                || "com.android.systemui".equals(name)
                || name.contains("inputmethod")
                || name.contains("keyboard")
                || name.contains("gboard")) {
            return;
        }
        this.foreground = name;
        this.lastEvent = SystemClock.elapsedRealtime();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Context c = MeridianCallMonitor.this.appContext;
            if (c == null || !RecorderHostBridge.isScreenReaderActive()) {
                CallDirections.reset();
                normalSince = 0;
                connected = false;
                MeridianCallMonitor.this.tickerStarted = false;
                return;
            }
            connected = true;
            try {
                SharedPreferences prefs = c.getSharedPreferences("recorder", 0);
                String fg = MeridianCallMonitor.this.foreground;
                boolean known = AppCatalog.APPS.containsKey(fg)
                        || prefs.getStringSet("custom_apps", Collections.emptySet()).contains(fg);
                boolean selected = known;
                AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                int currentMode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
                if (currentMode == AudioManager.MODE_IN_CALL) {
                    try {
                        TelecomManager tm = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
                        String dialer = tm == null ? null : tm.getDefaultDialerPackage();
                        if (dialer != null) {
                            fg = dialer;
                            MeridianCallMonitor.this.foreground = dialer;
                            selected = true;
                        }
                    } catch (Exception ignored) {
                    }
                }
                CallDirections.observe(c, currentMode);
                boolean wasInCall = inCall;
                audioMode = currentMode;
                inCall = currentMode == AudioManager.MODE_IN_CALL
                        || currentMode == AudioManager.MODE_IN_COMMUNICATION;
                if (!inCall) {
                    MeridianCallMonitor.this.stickyCallPackage = "";
                } else if (selected && fg != null && !fg.isEmpty()) {
                    MeridianCallMonitor.this.stickyCallPackage = fg;
                } else if (!selected && !MeridianCallMonitor.this.stickyCallPackage.isEmpty()) {
                    fg = MeridianCallMonitor.this.stickyCallPackage;
                    selected = true;
                }
                activePackage = fg;
                long now = SystemClock.elapsedRealtime();
                if (now - MeridianCallMonitor.this.schedulePoll > 15000L) {
                    MeridianCallMonitor.this.schedulePoll = now;
                    DailySchedule.reconcile(c, false);
                    AutoRecording.initialize(c);
                    if (!RecordService.running) {
                        AutoRecording.restore(c);
                    }
                }
                boolean requested = DailySchedule.requested(c);
                RecordService.armed = requested;
                observeCallWindow(prefs, inCall, now);
                selected = selected && !suppressed && CallerRules.allowed(c, fg);
                int mode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
                if (!RecordService.recording
                        && currentMode != AudioManager.MODE_IN_CALL
                        && now - MeridianCallMonitor.this.lastEvent > 60_000L) {
                    selected = false;
                }
                if (selected && inCall && !RecordService.recording && !RecordService.starting) {
                    selected = CallDirections.allowed(c, fg);
                }
                int delay = "PROJECTION".equals(prefs.getString("source", "AUTO")) ? 0 : prefs.getInt("call_delay_ms", 1500);
                if (CallDirections.filter(c) == 3) delay = Math.max(delay, 3000);
                String decision = MeridianCallMonitor.this.gate.step(
                        RecordService.armed,
                        RecordService.recording || RecordService.starting,
                        selected,
                        fg,
                        mode,
                        now,
                        delay);
                if(DebugJournal.enabled()){
                    String state="source="+prefs.getString("source","AUTO")+"; armed="+RecordService.armed+"; selected="+selected+"; mode="+mode+"; busy="+(RecordService.recording||RecordService.starting)+"; suppressed="+suppressed;
                    if(!state.equals(lastDetectorState)||!decision.isEmpty()){DebugJournal.event("call.detector",state+"; decision="+(decision.startsWith("START:")?"start":decision));lastDetectorState=state;}
                }
                if (wasInCall && mode != AudioManager.MODE_IN_CALL && mode != AudioManager.MODE_IN_COMMUNICATION) {
                    CallerNotices.clear();
                }
                if (suppressed && RecordService.recording && "call".equals(RecordService.activeKind)) {
                    c.startService(new Intent(c, RecordService.class).setAction(RecordService.STOP_CALL));
                }
                if (decision.startsWith("START:") && !RecordService.starting && ReaderAccess.enabled(c)) {
                    Intent intent = new Intent(c, RecordService.class)
                            .setAction(RecordService.START)
                            .putExtra("automatic", true)
                            .putExtra("caller_pkg", fg)
                            .putExtra("caller", CallerNotices.identity(fg))
                            .putExtra("label", AppCatalog.label(fg));
                    if (Build.VERSION.SDK_INT >= 26) {
                        c.startForegroundService(intent);
                    } else {
                        c.startService(intent);
                    }
                } else if ("STOP".equals(decision)) {
                    c.startService(new Intent(c, RecordService.class).setAction(RecordService.STOP_CALL));
                }
            } catch (Exception e) {
                RecordService.publish(c, "Chưa khởi động được ghi tự động. Hãy mở ứng dụng và bật lại Sẵn sàng tự động.");
            }
            MeridianCallMonitor.this.handler.postDelayed(this, 700L);
        }
    };
}
