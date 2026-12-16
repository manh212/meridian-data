package com.apk.radio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import androidx.annotation.Keep;
import com.apk.radio.core.ChannelCatalog;
import com.google.android.accessibility.talkback.appstore.PluginServiceHost;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Dịch vụ chạy nền phát Radio và ghi âm, chạy bên trong PluginProxyService của ứng dụng chính Meridian.
 * Tích hợp MediaSession cho điều khiển màn hình khóa & phím cứng tai nghe/Bluetooth
 * (1 lần: phát/tạm dừng, 2 lần: kênh yêu thích tiếp, 3 lần: kênh yêu thích trước).
 */
@Keep
public final class RadioService implements PluginServiceHost {
    static final String ACTION_SHOW = "com.apk.radio.SHOW";
    static final String EXTRA_PLAYBACK_REQUEST = "com.apk.radio.PLAYBACK_REQUEST";
    static final String ACTION_START_PLAN = "com.apk.radio.START_PLAN";
    static final String ACTION_STOP_ALL = "com.apk.radio.STOP_ALL";
    static final String ACTION_TOGGLE_REC = "com.apk.radio.TOGGLE_REC";
    static final String ACTION_PAUSE = "com.apk.radio.PAUSE";
    static final String ACTION_NEXT_FAV = "com.apk.radio.NEXT_FAV";
    static final String ACTION_PREV_FAV = "com.apk.radio.PREV_FAV";
    static final String ACTION_TUNE_CHANNEL = "com.apk.radio.TUNE_CHANNEL";
    static final String ACTION_WAKE_UP = "com.apk.radio.WAKE_UP";
    static final String ACTION_REMIND_PROGRAMME = "com.apk.radio.REMIND_PROGRAMME";
    static final String ACTION_STOP_BG_REC = "com.apk.radio.STOP_BG_REC";
    static final String ACTION_CLEANUP = "com.apk.radio.CLEANUP";

    private static final String CHANNEL = "radio_playback";
    private static final String NOTICE_CHANNEL = "radio_notice";
    private static final int ID = 4100;

    static RadioService running;
    private Service host;
    private Runnable unwatch;
    private MediaSession mediaSession;
    private final Handler main = new Handler(Looper.getMainLooper());

    // Đếm số lần bấm phím tai nghe trong cửa sổ 450ms (1 = phát/tạm dừng, 2 = kênh tiếp, 3 = kênh trước)
    private int headsetTapCount = 0;
    private Runnable headsetTapCommit;

    @Override
    public void onCreate(Service host) {
        this.host = host;
        unwatch = ReaderAccess.watch(host, () -> {
            RadioEngine engine = RadioEngine.peek();
            if (engine != null) engine.readerDisabled();
        });
    }

    private void initMediaSession() {
        if (host == null || mediaSession != null) return;
        try {
            mediaSession = new MediaSession(host, "RadioMeridian");
            mediaSession.setMediaButtonReceiver(null);
            mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override
                public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                    if (transportChannelKey() == null) return false;
                    if (mediaButtonIntent != null) {
                        KeyEvent ev = mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                        if (ev != null && ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                            int code = ev.getKeyCode();
                            if (code == KeyEvent.KEYCODE_HEADSETHOOK || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                                handleHeadsetMultiTap();
                                return true;
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent);
                }

                @Override public void onPlay() {
                    if (transportChannelKey() == null) return;
                    RadioEngine engine = RadioEngine.peek();
                    if (engine != null) engine.resumeListening();
                }

                @Override public void onPause() {
                    if (transportChannelKey() == null) return;
                    RadioEngine engine = RadioEngine.peek();
                    if (engine != null) engine.pauseListening();
                }

                @Override public void onStop() {
                    if (transportChannelKey() == null) return;
                    RadioEngine engine = RadioEngine.peek();
                    if (engine != null) engine.stopListening();
                }

                @Override public void onSkipToNext() {
                    switchFavorite(1);
                }

                @Override public void onSkipToPrevious() {
                    switchFavorite(-1);
                }
            });
        } catch (Throwable ignored) {}
    }

    private String transportChannelKey() {
        RadioEngine engine = RadioEngine.peek();
        if (host == null || engine == null || !engine.acceptsTransport()) return null;
        ChannelCatalog.Channel channel = engine.listening().channel;
        String key = channel == null ? null : channel.key;
        return RadioPlaybackPolicy.ownsMediaSession(ReaderAccess.enabled(host), key) ? key : null;
    }

    private void cancelHeadsetTaps() {
        headsetTapCount = 0;
        headsetChannel = null;
        headsetGeneration = -1;
        if (headsetTapCommit != null) main.removeCallbacks(headsetTapCommit);
        headsetTapCommit = null;
    }

    private String headsetChannel;
    private long headsetGeneration = -1;

    private void handleHeadsetMultiTap() {
        String channel = transportChannelKey();
        RadioEngine engine = RadioEngine.peek();
        if (channel == null || engine == null) return;
        long generation = engine.transportGeneration();
        if (headsetGeneration != generation || !RadioPlaybackPolicy.isSameSelection(headsetChannel, channel)) {
            cancelHeadsetTaps();
        }
        headsetChannel = channel;
        headsetGeneration = generation;
        headsetTapCount++;
        if (headsetTapCommit != null) main.removeCallbacks(headsetTapCommit);
        if (headsetTapCount >= 3) {
            cancelHeadsetTaps();
            switchFavorite(-1);
            return;
        }
        headsetTapCommit = () -> {
            int taps = headsetTapCount;
            cancelHeadsetTaps();
            if (!engine.isCurrentTransport(generation)
                    || !RadioPlaybackPolicy.isSameSelection(channel, transportChannelKey())) return;
            if (taps == 1) {
                togglePlayPause();
            } else if (taps == 2) {
                switchFavorite(1);
            } else if (taps >= 3) {
                switchFavorite(-1);
            }
        };
        main.postDelayed(headsetTapCommit, 450);
    }

    private void togglePlayPause() {
        if (transportChannelKey() == null) return;
        RadioEngine engine = RadioEngine.peek();
        if (engine == null) return;
        if (engine.listening().isPaused()) engine.resumeListening();
        else engine.pauseListening();
    }

    private void switchFavorite(int delta) {
        String curKey = transportChannelKey();
        RadioEngine engine = RadioEngine.peek();
        if (curKey == null || engine == null || host == null) return;
        List<ChannelCatalog.Channel> favs = Favorites.load(host);
        if (favs.isEmpty()) favs = RecentChannels.load(host);
        if (favs.isEmpty()) return;
        int idx = 0;
        for (int i = 0; i < favs.size(); i++) {
            if (favs.get(i).key.equals(curKey)) {
                idx = (i + delta + favs.size()) % favs.size();
                break;
            }
        }
        ChannelCatalog.Channel target = favs.get(idx);
        engine.play(engine.ordered(target), 0);
        RadioHost.speak(host, "Đang chuyển sang " + target.name, true);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (host == null) return Service.START_NOT_STICKY;
        running = this;
        RadioEngine engine = RadioEngine.get(host);
        updateMediaSession(engine);
        Notification n = build(engine);
        if (Build.VERSION.SDK_INT >= 29) {
            host.startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            host.startForeground(ID, n);
        }
        String action = intent == null ? null : intent.getAction();
        if (!ReaderAccess.enabled(host) && !ACTION_STOP_ALL.equals(action)
                && !ACTION_STOP_BG_REC.equals(action) && !ACTION_CLEANUP.equals(action)) {
            engine.readerDisabled();
            if (running == this) { if (!engine.active()) finish(); else update(); }
            return Service.START_NOT_STICKY;
        }
        if (ACTION_SHOW.equals(action)) {
            engine.serviceForeground(intent.getLongExtra(EXTRA_PLAYBACK_REQUEST, -1));
        } else if (ACTION_START_PLAN.equals(action)) {
            String id = intent.getStringExtra("id");
            if (id != null) engine.startPlan(id);
        } else if (ACTION_STOP_ALL.equals(action)) {
            engine.stopAll();
        } else if (ACTION_STOP_BG_REC.equals(action)) {
            engine.stopAllBackgroundRecordings();
        } else if (ACTION_TOGGLE_REC.equals(action)) {
            engine.toggleRecording();
        } else if (ACTION_PAUSE.equals(action)) {
            togglePlayPause();
        } else if (ACTION_NEXT_FAV.equals(action)) {
            switchFavorite(1);
        } else if (ACTION_PREV_FAV.equals(action)) {
            switchFavorite(-1);
        } else if (ACTION_TUNE_CHANNEL.equals(action)) {
            String json = intent.getStringExtra("channel_json");
            if (json != null) {
                try {
                    ChannelCatalog.Channel ch = RecentChannels.fromJson(new JSONObject(json));
                    if (ch != null) {
                        engine.play(engine.ordered(ch), 0);
                        RadioHost.speak(host, "Đang bật " + ch.name, true);
                    }
                } catch (Throwable ignored) {}
            }
        } else if (ACTION_WAKE_UP.equals(action)) {
            String id = intent.getStringExtra("id");
            RadioAlarms.Alarm alarm = RadioAlarms.find(host, id);
            if (alarm != null && alarm.enabled) {
                RadioAlarms.onTriggered(host, id);
                engine.wakeUpChannel(alarm.channel, alarm.fadeInSeconds, alarm.autoStopMinutes);
                String msg = "Báo thức Radio: " + alarm.channel.name
                        + (alarm.label.isEmpty() ? "" : " - " + alarm.label);
                RadioHost.speak(host, msg, false);
            }
        } else if (ACTION_REMIND_PROGRAMME.equals(action)) {
            String id = intent.getStringExtra("id");
            ProgrammeReminders.Reminder r = ProgrammeReminders.find(host, id);
            if (r != null) {
                ProgrammeReminders.remove(host, id);
                String announce = "Còn 5 phút nữa đến chương trình " + r.programmeTitle + " trên kênh " + r.channel.name;
                RadioHost.speak(host, announce, false);
                showReminderNotification(host, r);
                if (r.autoTune) {
                    engine.play(engine.ordered(r.channel), 0);
                }
            }
        } else if (ACTION_CLEANUP.equals(action)) {
            engine.cleanupForUninstall();
            finish();
            return Service.START_NOT_STICKY;
        }
        if (!engine.active()) finish();
        else update();
        return Service.START_NOT_STICKY;
    }

    void update() {
        if (host == null) return;
        RadioEngine engine = RadioEngine.get(host);
        updateMediaSession(engine);
        NotificationManager nm = (NotificationManager) host.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID, build(engine));
    }

    private void updateMediaSession(RadioEngine engine) {
        if (transportChannelKey() == null) {
            cancelHeadsetTaps();
            if (mediaSession != null) {
                try {
                    mediaSession.setPlaybackState(new PlaybackState.Builder()
                            .setState(PlaybackState.STATE_NONE, 0, 0f)
                            .setActions(0)
                            .build());
                    mediaSession.setActive(false);
                } catch (RuntimeException ignored) {}
            }
            return;
        }
        initMediaSession();
        if (mediaSession == null) return;
        try {
            RadioSession s = engine.listening();
            int pbState = s.isPaused() ? PlaybackState.STATE_PAUSED
                    : (s.ready ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_BUFFERING);
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            mediaSession.setPlaybackState(new PlaybackState.Builder()
                    .setState(pbState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, s.isPaused() ? 0f : 1f)
                    .setActions(actions)
                    .build());
            String title = s.channel != null ? s.channel.name : "Radio Meridian";
            String subtitle = engine.currentProgrammeLabel != null && !engine.currentProgrammeLabel.isEmpty()
                    ? engine.currentProgrammeLabel : "Radio Meridian";
            mediaSession.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                    .build());
            mediaSession.setActive(true);
        } catch (Throwable ignored) {}
    }

    void finish() {
        cancelHeadsetTaps();
        if (mediaSession != null) {
            try { mediaSession.setActive(false); } catch (Throwable ignored) {}
        }
        if (host != null) {
            if (Build.VERSION.SDK_INT >= 24) host.stopForeground(Service.STOP_FOREGROUND_REMOVE);
            host.stopSelf();
        }
        running = null;
    }

    @Override
    public void onDestroy() {
        if (unwatch != null) { unwatch.run(); unwatch = null; }
        cancelHeadsetTaps();
        if (mediaSession != null) {
            try { mediaSession.release(); } catch (Throwable ignored) {}
            mediaSession = null;
        }
        if (running == this) running = null;
        host = null;
    }

    private Notification build(RadioEngine engine) {
        ensureChannels(host);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(host, CHANNEL)
                : new Notification.Builder(host);
        b.setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(PendingIntent.getActivity(
                        host,
                        0,
                        RadioHost.activityIntent(host),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        String title = "Radio Meridian";
        StringBuilder text = new StringBuilder();
        long recordingSince = 0;
        if (engine.hasListening()) {
            RadioSession s = engine.listening();
            String name = s.channel == null ? "" : s.channel.name;
            if (s.recording()) {
                title = "Đang ghi âm " + name;
                recordingSince = System.currentTimeMillis() - s.recordingMs();
            } else {
                title = s.isPaused() ? "Đã tạm dừng " + name : "Đang phát " + name;
            }
            if (!s.ready) text.append(s.status);
            else if (engine.currentProgrammeLabel != null && !engine.currentProgrammeLabel.isEmpty()) {
                text.append(engine.currentProgrammeLabel);
            }
            b.addAction(action(s.recording() ? "Tắt ghi âm" : "Bật ghi âm", ACTION_TOGGLE_REC, 1));
            if (transportChannelKey() != null) {
                b.addAction(action(s.isPaused() ? "Phát" : "Tạm dừng", ACTION_PAUSE, 3));
                b.addAction(action("Kênh tiếp", ACTION_NEXT_FAV, 4));
            }
        }
        long sleepRem = engine.sleepTimerRemainingMs();
        if (sleepRem > 0) {
            long min = (sleepRem + 59_999L) / 60_000L;
            if (text.length() > 0) text.append(" • ");
            text.append("Hẹn tắt còn ").append(min).append(" phút");
        }
        int bgCount = engine.backgroundRecordingCount();
        if (bgCount > 0) {
            if (text.length() > 0) text.append(" • ");
            text.append("Đang ghi nền ").append(bgCount).append(" kênh");
        }
        List<RecordPlans.Plan> plans = engine.runningPlans();
        if (!plans.isEmpty()) {
            SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
            if (!engine.hasListening()) title = "Đang ghi âm theo lịch";
            for (RecordPlans.Plan p : plans) {
                if (text.length() > 0) text.append(". ");
                text.append("Ghi theo lịch: ").append(p.channel.name)
                        .append(p.title.isEmpty() ? "" : " - " + p.title)
                        .append(" đến ").append(hm.format(new Date(p.stop)));
            }
        }
        if (text.length() == 0 && !engine.hasListening() && plans.isEmpty() && bgCount == 0) {
            text.append("Đang lưu bản ghi âm…");
        }
        b.addAction(action("Dừng", ACTION_STOP_ALL, 2));
        b.setContentTitle(title).setContentText(text.toString());
        if (mediaSession != null && transportChannelKey() != null) {
            Notification.MediaStyle style = new Notification.MediaStyle()
                    .setMediaSession(mediaSession.getSessionToken())
                    .setShowActionsInCompactView(1, 2, 3);
            b.setStyle(style);
        } else if (text.length() > 40) {
            b.setStyle(new Notification.BigTextStyle().bigText(text.toString()));
        }
        if (recordingSince > 0) b.setUsesChronometer(true).setWhen(recordingSince).setShowWhen(true);
        return b.build();
    }

    private Notification.Action action(String label, String action, int code) {
        PendingIntent pi = PendingIntent.getService(
                host,
                code,
                RadioHost.serviceIntent(host, action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(null, label, pi).build();
    }

    private static void showReminderNotification(Context c, ProgrammeReminders.Reminder r) {
        ensureChannels(c);
        Intent tune = RadioHost.serviceIntent(c, ACTION_TUNE_CHANNEL)
                .putExtra("channel_json", RecentChannels.toJson(r.channel).toString());
        PendingIntent tunePi = Build.VERSION.SDK_INT >= 26
                ? PendingIntent.getForegroundService(c, r.id.hashCode(), tune,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)
                : PendingIntent.getService(c, r.id.hashCode(), tune,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, NOTICE_CHANNEL)
                : new Notification.Builder(c);
        Notification n = b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Sắp phát: " + r.programmeTitle)
                .setContentText("Còn 5 phút trên kênh " + r.channel.name)
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(null, "Bật nghe ngay", tunePi).build())
                .setContentIntent(tunePi)
                .build();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(("rem_n_" + r.id).hashCode(), n);
    }

    static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Radio đang phát và ghi âm", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(NOTICE_CHANNEL) == null) {
            NotificationChannel noticeCh = new NotificationChannel(NOTICE_CHANNEL, "Thông báo Radio & Lịch phát sóng", NotificationManager.IMPORTANCE_DEFAULT);
            noticeCh.setShowBadge(false);
            nm.createNotificationChannel(noticeCh);
        }
    }

    static Notification simpleNotice(Context c, String title, String text) {
        ensureChannels(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, NOTICE_CHANNEL)
                : new Notification.Builder(c);
        return b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(
                        c,
                        1,
                        RadioHost.activityIntent(c),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build();
    }
}
