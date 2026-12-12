package vn.ghiam.cuocgoi;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.WindowManager;
import com.google.android.accessibility.talkback.R;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import java.util.UUID;

@SuppressWarnings("deprecation")
final class CallSpeaker {
    static final String ANSWER = "vn.ghiam.cuocgoi.SPEAKER_ANSWER";
    private static final int NOTICE = 108;
    private static final String REQUEST = "recording_speaker_request";
    private static final String TITLE = "Tự bật loa ngoài khi không thu được hai chiều?";
    private static final String MESSAGE = "Chỉ có nguồn micro. Người ở gần sẽ nghe được cuộc gọi. Lựa chọn này áp dụng cho cả các lần ghi sau và có thể đổi trong Ghi âm.";
    private final RecordService service;
    private final SharedPreferences prefs;
    private final AudioManager audio;
    private final NotificationManager notices;
    private final String session = UUID.randomUUID().toString();
    private final int mode;
    private AlertDialog dialog;
    private boolean pending, requested, changed, closed;
    private long verifyAt;

    CallSpeaker(RecordService service) {
        this.service = service;
        prefs = service.getSharedPreferences("recorder", 0);
        audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
        notices = (NotificationManager) service.getSystemService(Context.NOTIFICATION_SERVICE);
        mode = audio == null ? 0 : audio.getMode();
    }

    private boolean active() {
        return !closed && audio != null && (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION)
                && audio.getMode() == mode && RecordService.recording && !RecordService.paused
                && "call".equals(RecordService.activeKind) && "AUTO".equals(prefs.getString("source", "AUTO"));
    }

    private boolean earpiece() {
        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo route = audio.getCommunicationDevice();
            return route != null && route.getType() == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
        }
        if (audio.isSpeakerphoneOn() || audio.isBluetoothScoOn() || audio.isWiredHeadsetOn()) return false;
        for (AudioDeviceInfo out : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (out.getType()) {
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_HEARING_AID:
                    return false;
            }
        }
        return true;
    }

    private boolean speaker() { return Boolean.TRUE.equals(speakerRoute(audio)); }

    // Null is a transient or unknown route, not a reason to switch inputs.
    static Boolean speakerRoute(AudioManager audio) {
        if (audio == null) return null;
        if (Build.VERSION.SDK_INT < 31) return audio.isSpeakerphoneOn();
        AudioDeviceInfo route = audio.getCommunicationDevice();
        return route == null ? null : route.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
    }

    void begin() {
        try {
            if (!active()) return;
            int policy = CallInputOptions.speakerPolicy(prefs.getInt(CallInputOptions.SPEAKER_KEY, 0),
                    true, earpiece(), false);
            if (policy == CallInputOptions.ALLOW) enable();
            else if (policy == CallInputOptions.ASK) ask();
        } catch (RuntimeException error) {
            DebugJournal.failure("speaker_start", error);
            unavailable();
        }
    }

    private void ask() {
        pending = true;
        if (Settings.canDrawOverlays(service)) {
            try {
                dialog = new AlertDialog.Builder(new ContextThemeWrapper(service, R.style.RecorderAppTheme))
                        .setTitle(TITLE).setMessage(MESSAGE)
                        .setNegativeButton("Không bật", (d, which) -> answer(false))
                        .setPositiveButton("Đồng ý", (d, which) -> answer(true))
                        .setOnCancelListener(d -> answer(false)).create();
                dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                dialog.show();
                return;
            } catch (RuntimeException error) {
                DebugJournal.failure("speaker_dialog", error);
                dialog = null;
            }
        }
        notices.createNotificationChannel(new NotificationChannel("call_speaker", "Xác nhận loa ngoài", NotificationManager.IMPORTANCE_HIGH));
        Notification notification = new Notification.Builder(service, "call_speaker")
                .setSmallIcon(R.drawable.ic_record).setContentTitle(TITLE).setContentText(MESSAGE)
                .setStyle(new Notification.BigTextStyle().bigText(MESSAGE))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setDeleteIntent(answerIntent(false))
                .addAction(new Notification.Action.Builder(null, "Không bật", answerIntent(false)).build())
                .addAction(new Notification.Action.Builder(null, "Đồng ý", answerIntent(true)).build()).build();
        notices.notify(NOTICE, notification);
        RecorderHostBridge.speak("Chỉ có nguồn micro. Mở thông báo để chọn bật loa ngoài.", false);
    }

    private PendingIntent answerIntent(boolean allow) {
        Intent intent = new Intent(service, RecordService.class).setAction(ANSWER)
                .setData(android.net.Uri.parse("meridian-recorder://speaker/" + session + "/" + allow))
                .putExtra("session", session).putExtra("allow", allow);
        return PendingIntent.getService(service, allow ? 7121 : 7120, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT);
    }

    void receive(Intent intent) {
        if (session.equals(intent.getStringExtra("session"))) answer(intent.getBooleanExtra("allow", false));
    }

    private void answer(boolean allow) {
        if (!pending || closed) return;
        dismiss();
        if (prefs.getInt(CallInputOptions.SPEAKER_KEY, 0) != CallInputOptions.ASK) return;
        prefs.edit().putInt(CallInputOptions.SPEAKER_KEY, allow ? CallInputOptions.ALLOW : CallInputOptions.NEVER).apply();
        if (allow) {
            try { enable(); } catch (RuntimeException error) {
                DebugJournal.failure("speaker_enable", error);
                unavailable();
            }
        }
    }

    private void enable() {
        if (!active() || !earpiece()) return;
        requested = true;
        verifyAt = android.os.SystemClock.elapsedRealtime() + 1600;
        if (mode == AudioManager.MODE_IN_CALL) {
            prefs.edit().putString(REQUEST, session).apply();
            if (session.equals(prefs.getString("recording_speaker_handled", ""))) return;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            for (AudioDeviceInfo device : audio.getAvailableCommunicationDevices()) {
                if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    changed = audio.setCommunicationDevice(device);
                    break;
                }
            }
        } else {
            audio.setSpeakerphoneOn(true);
            changed = true;
        }
        if (!changed) unavailable();
    }

    private void unavailable() {
        verifyAt = 0;
        String text = "Chưa bật được loa ngoài. Đang thu bằng micro.";
        RecordService.publish(service, text);
        RecorderHostBridge.speak(text, false);
    }

    void tick() {
        if (closed) return;
        try {
            if (!active()) {
                close();
                return;
            }
            if (pending && (!earpiece() || prefs.getInt(CallInputOptions.SPEAKER_KEY, 0) != CallInputOptions.ASK)) dismiss();
            if (verifyAt > 0 && android.os.SystemClock.elapsedRealtime() >= verifyAt) {
                verifyAt = 0;
                if (!speaker()) unavailable();
                else RecordService.publish(service, "Đang ghi bằng micro và loa ngoài");
            }
        } catch (RuntimeException error) {
            DebugJournal.failure("speaker_check", error);
            close();
        }
    }

    private void dismiss() {
        pending = false;
        if (dialog != null) {
            try { dialog.dismiss(); } catch (RuntimeException ignored) {}
            dialog = null;
        }
        try { notices.cancel(NOTICE); } catch (RuntimeException ignored) {}
    }

    void close() {
        if (closed) return;
        closed = true;
        dismiss();
        try {
            if (requested && session.equals(prefs.getString(REQUEST, ""))) {
                prefs.edit().remove(REQUEST).remove("recording_speaker_handled").apply();
            }
            if (changed) {
                if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice();
                else if (speaker() && audio.getMode() == mode) audio.setSpeakerphoneOn(false);
            }
        } catch (RuntimeException error) { DebugJournal.failure("speaker_restore", error); }
    }
}
