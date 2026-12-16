package vn.ghiam.cuocgoi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

public final class PlaybackService extends Service {
    static final String OPEN = "recorder_playback_open";
    static final String PLAY = "recorder_playback_play";
    static final String PAUSE = "recorder_playback_pause";
    static final String STOP = "recorder_playback_stop";
    static final String NEXT = "recorder_playback_next";
    static final String PREVIOUS = "recorder_playback_previous";
    static final String SEEK = "recorder_playback_seek";
    static final String SPEED = "recorder_playback_speed";
    private static final int NOTIFICATION_ID = 4187;
    private static final String CHANNEL_ID = "recorder_playback";
    private static final String DOCK_OWNER = "recorder_dock_owner";
    private static volatile PlaybackService activeService;
    private static volatile RecorderMediaOwnership.OpenRequest pendingOpen;

    static final class Snapshot {
        final String id;
        final String title;
        final String dockOwner;
        final List<String> queue;
        final boolean ready;
        final boolean playing;
        final boolean completed;
        final long position;
        final long duration;
        final float speed;

        Snapshot(String id, String title, String dockOwner, List<String> queue, boolean ready,
                 boolean playing, boolean completed, long position, long duration, float speed) {
            this.id = id;
            this.title = title;
            this.dockOwner = dockOwner;
            this.queue = queue;
            this.ready = ready;
            this.playing = playing;
            this.completed = completed;
            this.position = position;
            this.duration = duration;
            this.speed = speed;
        }
    }

    private final ArrayList<String> queue = new ArrayList<>();
    private RecordingStore store;
    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private MediaSession session;
    private MediaPlayer player;
    private String id = "";
    private String title = "";
    private String dockOwner = "";
    private float speed = 1f;
    private boolean ready;
    private boolean shouldPlay;
    private boolean completed;
    private final RecorderMediaOwnership ownership = new RecorderMediaOwnership();
    private AudioManager.OnAudioFocusChangeListener focusListener;
    private long lastSaved;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable saveProgress = new Runnable() {
        @Override public void run() {
            if (!id.isEmpty() && playing() && SystemClock.elapsedRealtime() - lastSaved > 5000) save();
            handler.postDelayed(this, 5000);
        }
    };
    private void focusChanged(long request, int change) {
        if (!ownership.isCurrent(request)) return;
        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (player != null) player.setVolume(.2f, .2f);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (player != null) player.setVolume(1f, 1f);
            if (ownership.grant(request)) resume();
            else publish();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            ownership.interrupt(request, shouldPlay || playing());
            pauseAudio();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            revokeTransport();
            pauseAudio();
        }
    }

    static Snapshot snapshot() {
        PlaybackService current = activeService;
        return current != null && !current.id.isEmpty() ? current.current() : null;
    }

    static void stopIfActive() {
        RecorderMediaOwnership.OpenRequest waiting = pendingOpen;
        if (waiting != null) waiting.stop();
        PlaybackService current = activeService;
        if (current != null && !current.id.isEmpty()) current.stopPlayback();
    }

    static void open(Context context, String fileId, List<String> playlist, String owner) {
        RecorderMediaOwnership.OpenRequest next = new RecorderMediaOwnership.OpenRequest(owner);
        RecorderMediaOwnership.OpenRequest previous = pendingOpen;
        if (previous != null) previous.stop();
        pendingOpen = next;
        Intent intent = new Intent(context, PlaybackService.class).setAction(OPEN)
                .putExtra("recording_id", fileId).putExtra(DOCK_OWNER, owner)
                .putStringArrayListExtra("playlist", new ArrayList<>(playlist));
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException error) {
            if (pendingOpen == next) pendingOpen = null;
            throw error;
        }
    }

    static void command(Context context, String owner, String action, long value) {
        if (owner == null || owner.isEmpty()) return;
        RecorderMediaOwnership.OpenRequest waiting = pendingOpen;
        if (waiting != null && waiting.matches(owner)) {
            if (STOP.equals(action)) waiting.stop();
            else if (PAUSE.equals(action)) waiting.requestPlay(false);
            else if (PLAY.equals(action)) waiting.requestPlay(true);
        }
        try {
            context.startService(new Intent(context, PlaybackService.class).setAction(action)
                    .putExtra(DOCK_OWNER, owner).putExtra("value", value));
        } catch (RuntimeException unavailable) {
            DebugJournal.failure("playback_control", unavailable);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new RecordingStore(this);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Phát bản ghi âm",
                    NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(channel);
        }
        session = new MediaSession(this, "MeridianRecorderPlayback");
        session.setMediaButtonReceiver(null);
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public boolean onMediaButtonEvent(Intent intent) {
                return ownsTransport() && super.onMediaButtonEvent(intent);
            }
            @Override public void onPlay() { if (ownsTransport()) resume(); }
            @Override public void onPause() { if (ownsTransport()) pause(); }
            @Override public void onStop() { if (ownsTransport()) stopPlayback(); }
            @Override public void onSkipToNext() { if (ownsTransport()) adjacent(1); }
            @Override public void onSkipToPrevious() { if (ownsTransport()) adjacent(-1); }
            @Override public void onSeekTo(long position) { if (ownsTransport()) seekTo(position); }
        });
        activeService = this;
        handler.postDelayed(saveProgress, 5000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (OPEN.equals(action)) {
            try {
                enterForeground();
                RecorderMediaOwnership.OpenRequest request = pendingOpen;
                String owner = intent.getStringExtra(DOCK_OWNER);
                if (request != null && request.matches(owner)) {
                    dockOwner = owner;
                    if (request.stopped()) {
                        pendingOpen = null;
                        stopPlayback();
                    } else {
                        List<String> playlist = intent.getStringArrayListExtra("playlist");
                        load(intent.getStringExtra("recording_id"), playlist, true, request);
                    }
                } else if (request == null && player == null) {
                    stopPlayback();
                }
            } catch (RuntimeException error) {
                DebugJournal.failure("playback_start", error);
                stopPlayback();
            }
        } else if (player == null) {
            stopSelf(startId);
        } else if (action != null) {
            String owner = intent.getStringExtra(DOCK_OWNER);
            boolean currentNotification = !supersededByOpen() && controlUri().equals(intent.getData())
                    && (STOP.equals(action) || ownsTransport());
            if (owner == null ? currentNotification : RecorderMediaOwnership.sameOwner(dockOwner, owner)) {
                execute(action, intent.getLongExtra("value", 0));
            }
        }
        return START_NOT_STICKY;
    }

    private void enterForeground() {
        Notification notification = notification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private String selectionToken = "";

    private Uri controlUri() {
        return Uri.parse("recorder-playback:" + selectionToken);
    }

    private PendingIntent action(String action, int requestCode) {
        Intent intent = new Intent(this, PlaybackService.class).setAction(action).setData(controlUri());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, requestCode, intent, flags);
    }

    private Notification notification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        Intent launch = new Intent(this, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        builder.setContentTitle("Meridian Recorder")
                .setContentText(playing() ? "Đang phát bản ghi âm" : "Tạm dừng bản ghi âm")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOngoing(playing())
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 4200, launch, flags));
        if (ownsTransport()) builder.addAction(android.R.drawable.ic_media_previous, "Bản trước", action(PREVIOUS, 4201))
                .addAction(playing() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing() ? "Tạm dừng" : "Tiếp tục", action(playing() ? PAUSE : PLAY, 4202))
                .addAction(android.R.drawable.ic_media_next, "Bản tiếp", action(NEXT, 4203))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        return builder.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "Đóng", action(STOP, 4204)).build();
    }

    private boolean playing() {
        try { return ready && player != null && player.isPlaying(); }
        catch (RuntimeException ignored) { return false; }
    }

    private long position() {
        try { return ready && player != null ? player.getCurrentPosition() : 0; }
        catch (RuntimeException ignored) { return 0; }
    }

    private long duration() {
        try { return ready && player != null ? player.getDuration() : 0; }
        catch (RuntimeException ignored) { return 0; }
    }

    private Snapshot current() {
        return new Snapshot(id, title, dockOwner, new ArrayList<>(queue), ready, playing(), completed,
                position(), duration(), speed);
    }

    private void load(String fileId, List<String> playlist, boolean autoplay,
                      RecorderMediaOwnership.OpenRequest request) {
        closePlayer();
        if (!RecordingStore.validId(fileId)
                || !PlaybackBackgroundPolicy.canContinue(false, FileVault.protectedFile(this, fileId),
                        getSharedPreferences("recorder", 0).contains("pin_hash"))) {
            stopPlayback();
            return;
        }
        try {
            JSONObject row = store.read(fileId);
            if (store.mime(fileId).startsWith("video/")) throw new IllegalArgumentException();
            id = fileId;
            selectionToken = java.util.UUID.randomUUID().toString();
            title = row.optString("title", "Bản ghi");
            queue.clear();
            if (playlist != null) queue.addAll(playlist);
            if (!queue.contains(fileId)) queue.add(fileId);
            speed = getSharedPreferences("recorder", 0).getFloat("playback_speed", 1f);
            ready = false;
            completed = false;
            shouldPlay = autoplay;
            MediaPlayer opened = new MediaPlayer();
            player = opened;
            opened.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            opened.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            opened.setDataSource(FileVault.playable(this, fileId).getAbsolutePath());
            opened.setOnPreparedListener(mp -> {
                if (mp != player) return;
                ready = true;
                mp.seekTo((int) Math.max(0, Math.min(row.optLong("position"),
                        Math.max(0, mp.getDuration() - 300))));
                if (request != null) {
                    if (pendingOpen != request) return;
                    pendingOpen = null;
                    if (request.stopped()) {
                        stopPlayback();
                        return;
                    }
                    shouldPlay = request.playOnReady();
                }
                if (shouldPlay) resume();
                else publish();
            });
            opened.setOnCompletionListener(mp -> {
                if (mp != player) return;
                boolean autoNext = ownsTransport()
                        && getSharedPreferences("recorder", 0).getBoolean("play_next", false);
                shouldPlay = false;
                completed = true;
                saveAt(0);
                if (autoNext && adjacent(1)) return;
                revokeTransport();
                publish();
            });
            opened.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) {
                    DebugJournal.event("playback.error", "media_player");
                    stopPlayback();
                }
                return true;
            });
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Bản ghi âm")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Meridian Recorder").build());
            RecorderHostBridge.setPlaybackActive(true);
            getSharedPreferences("recorder", 0).edit().putString("last_played", fileId).apply();
            publish();
            opened.prepareAsync();
        } catch (Exception error) {
            DebugJournal.failure("playback_open", error);
            stopPlayback();
        }
    }

    private void execute(String action, long value) {
        if (STOP.equals(action)) {
            stopPlayback();
        } else if (PLAY.equals(action)) {
            resume();
        } else if (PAUSE.equals(action)) {
            pause();
        } else if (NEXT.equals(action)) {
            adjacent(1);
        } else if (PREVIOUS.equals(action)) {
            adjacent(-1);
        } else if (SEEK.equals(action)) {
            seekTo(value);
        } else if (SPEED.equals(action)) {
            speed = Math.max(.5f, Math.min(2f, Float.intBitsToFloat((int) value)));
            applySpeed();
            publish();
        }
    }

    private boolean adjacent(int step) {
        if (id.isEmpty()) return false;
        int start = queue.indexOf(id);
        for (int index = start + step; index >= 0 && index < queue.size(); index += step) {
            String nextId = queue.get(index);
            if (store.media(nextId).isFile() && !FileVault.protectedFile(this, nextId)
                    && !getSharedPreferences("recorder", 0).contains("pin_hash")) {
                load(nextId, new ArrayList<>(queue), true, null);
                return true;
            }
        }
        return false;
    }

    private void seekTo(long value) {
        if (!ready || player == null) return;
        try { player.seekTo((int) Math.max(0, Math.min(duration(), value))); }
        catch (RuntimeException ignored) {}
        publish();
    }

    private void applySpeed() {
        if (player == null || !ownsTransport() || !playing()) return;
        try { player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed)); }
        catch (RuntimeException ignored) {}
    }

    private boolean requestFocus() {
        if (audio == null) return false;
        if (ownership.hasFocus()) return true;
        revokeTransport();
        long request = ownership.newRequest();
        AudioManager.OnAudioFocusChangeListener listener = change ->
                handler.post(() -> focusChanged(request, change));
        focusListener = listener;
        int result;
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setOnAudioFocusChangeListener(listener, handler).build();
            result = audio.requestAudioFocus(focusRequest);
        } else {
            result = audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN);
        }
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) ownership.grant(request);
        else revokeTransport();
        return ownership.hasFocus();
    }

    private boolean supersededByOpen() {
        RecorderMediaOwnership.OpenRequest pending = pendingOpen;
        return pending != null && !pending.matches(dockOwner);
    }

    private boolean ownsTransport() {
        return !supersededByOpen() && !id.isEmpty() && ready && !completed && ownership.hasFocus();
    }

    private void revokeTransport() {
        ownership.release();
        AudioManager.OnAudioFocusChangeListener previous = focusListener;
        AudioFocusRequest request = focusRequest;
        focusListener = null;
        focusRequest = null;
        if (audio != null && previous != null) {
            if (Build.VERSION.SDK_INT >= 26 && request != null) audio.abandonAudioFocusRequest(request);
            else audio.abandonAudioFocus(previous);
        }
        if (session != null) session.setActive(false);
    }

    private void resume() {
        shouldPlay = true;
        if (RecordService.recording || RecordService.starting) {
            shouldPlay = false;
            pause();
            return;
        }
        if (!ready || player == null) return;
        if (!requestFocus()) {
            shouldPlay = false;
            publish();
            return;
        }
        try {
            if (completed) {
                player.seekTo(0);
                completed = false;
            }
            player.start();
            applySpeed();
        } catch (RuntimeException error) {
            DebugJournal.failure("playback_resume", error);
            shouldPlay = false;
            revokeTransport();
        }
        publish();
    }

    private void pause() {
        ownership.cancelResume();
        pauseAudio();
    }

    private void pauseAudio() {
        shouldPlay = false;
        if (ready && player != null) {
            try { player.pause(); }
            catch (RuntimeException ignored) {}
            save();
        }
        publish();
    }

    private void save() {
        if (ready) saveAt(completed ? 0 : position());
    }

    private void saveAt(long at) {
        if (id.isEmpty()) return;
        try {
            JSONObject row = store.read(id);
            store.save(row.put("position", at));
            lastSaved = SystemClock.elapsedRealtime();
        } catch (Exception ignored) {}
    }

    private void closePlayer() {
        save();
        ready = false;
        shouldPlay = false;
        MediaPlayer old = player;
        player = null;
        if (old != null) {
            try { old.stop(); } catch (RuntimeException ignored) {}
            old.release();
        }
        revokeTransport();
    }

    private void publish() {
        if (id.isEmpty()) return;
        long state = playing() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        boolean owned = ownsTransport();
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(owned ? PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS : 0)
                .setState(owned ? (int) state : PlaybackState.STATE_NONE, position(), playing() ? speed : 0f).build());
        session.setActive(owned);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION_ID, notification());
    }

    private void stopPlayback() {
        closePlayer();
        id = "";
        title = "";
        queue.clear();
        completed = false;
        selectionToken = "";
        RecorderMediaOwnership.OpenRequest waiting = pendingOpen;
        if (waiting != null && waiting.matches(dockOwner)) pendingOpen = null;
        dockOwner = "";
        RecorderHostBridge.setPlaybackActive(false);
        session.setActive(false);
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        closePlayer();
        RecorderHostBridge.setPlaybackActive(false);
        if (session != null) session.release();
        if (activeService == this) activeService = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
