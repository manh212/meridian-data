package com.ngocnhi.meridianmusic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContextWrapper;
import android.content.pm.ServiceInfo;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginServiceHost;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.bluetooth.BluetoothDevice;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * BỘ PHÁT NHẠC CHẠY NỀN
 * Phát cả khi tắt màn hình hoặc mở ứng dụng khác; điều khiển trên thanh thông báo, màn hình khoá,
 * tai nghe, Bluetooth. Giao diện chỉ gửi lệnh tới đây và nghe trạng thái qua Listener.
 */
public class MusicService extends ContextWrapper implements PluginServiceHost {
    private Service host;
    private Runnable unwatch;
    public MusicService() { super(null); }

    // ----- Lệnh từ thông báo -----
    static final String ACT_TOGGLE = "com.ngocnhi.meridianmusic.TOGGLE";
    static final String ACT_NEXT = "com.ngocnhi.meridianmusic.NEXT";
    static final String ACT_PREV = "com.ngocnhi.meridianmusic.PREV";
    static final String ACT_STOP = "com.ngocnhi.meridianmusic.STOP";
    static final String ACT_SEEK = "com.ngocnhi.meridianmusic.SEEK";
    private static final String EXTRA_FOREGROUND = "meridian.music.foreground";
    private boolean preparingPlayback;
    private final MmRoomSpeakerWait roomSpeakerWait = new MmRoomSpeakerWait();
    private long preparingSeekMs = -1L, cancelledSeekMs = -1L;

    boolean playbackRequested() { return playing || preparingPlayback || roomSpeakerWait.requested(); }

    String playbackAction() {
        return preparingPlayback || roomSpeakerWait.requested() ? "Hủy phát" : playing ? "Tạm dừng" : "Phát";
    }
    static final String EXTRA_SEEK_MS = "seek_ms";
    private static final String EXTRA_EXPLICIT = "meridian.music.explicit_command";
    private static final String EXTRA_NOTIFICATION_EPOCH = "meridian.music.notification_epoch";

    public static final int REPEAT_OFF = 0, REPEAT_ONE = 1, REPEAT_ALL = 2, REPEAT_STOP = 3;
    public static final String[] REPEAT_NAMES = {"Tắt lặp lại", "Lặp lại bài đang phát", "Lặp lại cả danh sách",
            "Dừng khi hết bài"};

    public interface Listener {
        /** Trạng thái đổi (phát/dừng, đổi bài, đổi chế độ). */
        void onState();

        /** Lời báo ngắn cho người dùng (đổi bài, hết danh sách...). */
        void onSay(String text);
    }

    static volatile MusicService inst;
    static volatile Listener listener;

    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer mp;
    private MediaPlayer nextMp;
    private int nextMpIndex = -1;
    private String nextMpPath = null;
    private boolean prepared = false;
    private MediaSession session;
    private AudioManager am;
    private boolean haveFocus = false, ducked = false;
    private final MmMediaOwnership mediaOwnership = new MmMediaOwnership();
    private AudioManager.OnAudioFocusChangeListener focusListener;
    private Runnable focusResume;
    private Runnable headsetResume;
    private Object playbackMonitor;
    private boolean taggedNotifications;
    private final PendingIntent[] mediaNotificationButtons = new PendingIntent[4];
    private LoudnessEnhancer loud;

    // Hàng đợi
    final List<String> queue = new ArrayList<>();
    private List<String> original = null; // thứ tự gốc khi đang phát ngẫu nhiên
    int index = -1;
    String queueName = "";
    boolean folderQueue = false; // hàng đợi là một thư mục (hết thư mục thì có thể sang thư mục kế)

    // Trạng thái
    boolean playing = false;
    int repeat = REPEAT_OFF;
    boolean shuffle = false;
    MmSpatialConfig spatialConfig = new MmSpatialConfig();
    long sleepAt = 0;          // giờ hẹn tắt (ms), 0: không hẹn
    boolean sleepEndOfTrack = false;
    int sleepTracksLeft = 0;   // >0: tắt sau N bài
    boolean sleepEndOfFolder = false;
    String title = "", artist = "";
    private Bitmap coverArt;
    private float vol = 1f;
    private float rgLinear = 1f; // hệ số cân bằng âm lượng ReplayGain
    private int consecutiveErrors = 0;
    private final MmPlaybackWorkers onlineWorkers = new MmPlaybackWorkers();
    private volatile int playGen = 0;
    private AudioFocusRequest focusReq;
    private SensorManager sensorMgr;
    private boolean shakeRegistered = false;
    private long lastShakeAt = 0L;
    private boolean sleepFadeStarted = false;

    // =====================================================================
    //  KHỞI ĐỘNG
    // =====================================================================

    /** Bảo đảm dịch vụ đang chạy. */
    static void ensure(Context c) {
        if (inst == null && c != null && ReaderAccess.enabled(c)) {
            try {
                c.startService(MusicHost.serviceIntent(c));
            } catch (RuntimeException unavailable) {
                // Activity waits for initialization; a blocked background prepare cannot
                // create a second owner or silently request a new foreground session.
                MmInit.log(c, "Chuẩn bị Nghe nhạc", unavailable.getClass().getSimpleName(), false);
            }
        }
    }

    static void sendAction(Context c, String action) {
        if (c == null || !ReaderAccess.enabled(c)) return;
        if (ACT_STOP.equals(action) && inst == null) return;
        Intent i = MusicHost.serviceIntent(c).setAction(action).putExtra(EXTRA_EXPLICIT, true);
        try {
            c.startService(i);
        } catch (IllegalStateException bg) {
            if (Build.VERSION.SDK_INT >= 26) {
                try { c.startForegroundService(i.putExtra(EXTRA_FOREGROUND, true)); }
                catch (RuntimeException e) { MmInit.log(c, "Mở dịch vụ nhạc", e.getClass().getName(), false); }
            }
        } catch (RuntimeException e) {
            MmInit.log(c, "Điều khiển dịch vụ nhạc", e.getClass().getName(), false);
        }
    }

    @Override
    public void onCreate(Service host) {
        this.host = host;
        attachBaseContext(host);
        inst = this;
        unwatch = ReaderAccess.watch(host, new Runnable() {
            public void run() {
                pause();
                stopSelfSafe();
            }
        });
        taggedNotifications = MusicHost.supportsNotificationEpoch();
        if (taggedNotifications) cancelLegacyMusicNotificationButtons();
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && am != null) {
            try {
                AudioPlaybackMonitor monitor = new AudioPlaybackMonitor();
                am.registerAudioPlaybackCallback(monitor, h);
                playbackMonitor = monitor;
            } catch (RuntimeException unavailable) {
            }
        }
        android.content.SharedPreferences p = Mm.prefs(this);
        repeat = p.getInt("repeat", REPEAT_OFF);
        shuffle = p.getBoolean(MmUserPrefs.KEY_SHUFFLE, false);
        if (p.contains("speed") || p.contains("pitch")) {
            p.edit().remove("speed").remove("pitch").apply();
        }
        spatialBridge = new MmSpatialBridge(this);
        if (spatialBridge.hasGlobalSettings()) {
            spatialBridge.configPrefs().registerOnSharedPreferenceChangeListener(spatialConfigChanges);
            android.content.SharedPreferences transport = getSharedPreferences("spatial_music_transport", MODE_PRIVATE);
            transport.registerOnSharedPreferenceChangeListener(snapshotChanges);
            transport.edit().putBoolean("room_commands_available", true)
                    .putBoolean("room_toggle_available", true).putBoolean("room_play_hint_available", true).apply();
            getSharedPreferences("music_room_speaker_layout_v1", MODE_PRIVATE)
                    .registerOnSharedPreferenceChangeListener(roomLayoutChanges);
        }
        spatialConfig = MmSpatialConfig.load(this);
        if (spatialBridge.paired()) spatialConfig.enabled = false; // runtime only; leave legacy preferences intact
        syncBoostToSpatial();
        Mm8D.applyProConfig(spatialConfig);
        setupSession();
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        f.addAction(Intent.ACTION_HEADSET_PLUG);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(noisy, f);
        Mm.loadOverrides(this);
        restoreQueue();
        updateSession(false);
        snapshot();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        if (!ReaderAccess.enabled(host)) {
            pause();
            stopSelfSafe();
            return Service.START_NOT_STICKY;
        }
        String a = i == null ? null : i.getAction();
        // PendingIntent.getForegroundService must be promoted before waiting on the network.
        boolean fromForeground = i != null && i.getBooleanExtra(EXTRA_FOREGROUND, false);
        if (taggedNotifications && isTransportAction(a)) {
            long epoch = i.getLongExtra(EXTRA_NOTIFICATION_EPOCH, 0L);
            boolean admitted = epoch > 0L
                    ? mediaOwnership.acceptsNotification(epoch)
                        && (playbackControlsActive() || allowSystemControls())
                    : i.getBooleanExtra(EXTRA_EXPLICIT, false);
            if (!admitted) {
                if (fromForeground && !playbackControlsActive()) {
                    host.stopForeground(true);
                    if (advertisesSystemControls()) notifyBar();
                    else stopSelfSafe();
                }
                return Service.START_NOT_STICKY;
            }
        }
        if (fromForeground && !foreground()) {
            say("Không thể khởi động dịch vụ phát nhạc nền");
            stopSelfSafe();
            return Service.START_NOT_STICKY;
        }
        if (ACT_TOGGLE.equals(a)) toggle();
        else if (ACT_NEXT.equals(a)) next(false);
        else if (ACT_PREV.equals(a)) prev();
        else if (ACT_STOP.equals(a)) {
            releaseControls();
            abandonFocus();
            pausePlayback(false);
            relinquishMedia();
            stopSelfSafe();
        } else if (ACT_SEEK.equals(a)) {
            long ms = i.getLongExtra(EXTRA_SEEK_MS, -1L);
            if (ms >= 0L && allowSystemControls()) {
                seekTo(ms);
                if (!playbackRequested()) start(true);
            }
        }
        if (fromForeground) detachIfIdle();
        return Service.START_NOT_STICKY;
    }

    private static boolean isTransportAction(String action) {
        return ACT_TOGGLE.equals(action) || ACT_NEXT.equals(action)
                || ACT_PREV.equals(action) || ACT_STOP.equals(action);
    }

    private void detachIfIdle() {
        if (host != null && !playing && !preparingPlayback) {
            if (current() == null) host.stopForeground(true);
            else if (Build.VERSION.SDK_INT >= 24) host.stopForeground(Service.STOP_FOREGROUND_DETACH);
            else host.stopForeground(false);
        }
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    private void stopSelfSafe() {
        if (host != null) {
            try { host.stopForeground(true); } catch (Throwable ignored) {}
            try { host.stopSelf(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        if (spatialBridge.hasGlobalSettings()) {
            spatialBridge.configPrefs().unregisterOnSharedPreferenceChangeListener(spatialConfigChanges);
            android.content.SharedPreferences shared = getSharedPreferences("spatial_music_transport", MODE_PRIVATE);
            shared.unregisterOnSharedPreferenceChangeListener(snapshotChanges);
            getSharedPreferences("music_room_speaker_layout_v1", MODE_PRIVATE)
                    .unregisterOnSharedPreferenceChangeListener(roomLayoutChanges);
            shared.edit().remove("source").remove("label").putBoolean("playing", false)
                    .putString("state", "idle").putString("effect_state", "off").remove("effect_layers")
                    .remove("effect_note").remove("effect_reason")
                    .remove("room_command").remove("room_command_seq").putBoolean("room_commands_available", false)
                    .putBoolean("room_toggle_available", false).putBoolean("room_play_hint_available", false)
                    .putBoolean("playback_requested", false).apply();
        }
        if (unwatch != null) {
            unwatch.run();
            unwatch = null;
        }
        saveQueue();
        releaseControls();
        clearMusicNotification();
        if (Build.VERSION.SDK_INT >= 26 && am != null && playbackMonitor != null) {
            try {
                am.unregisterAudioPlaybackCallback((AudioPlaybackMonitor) playbackMonitor);
            } catch (RuntimeException unavailable) {
            }
        }
        playbackMonitor = null;
        playGen++;
        unregisterShake();
        h.removeCallbacksAndMessages(null);
        onlineWorkers.close();
        try {
            unregisterReceiver(noisy);
        } catch (Exception ignored) {
        }
        releaseEffects();
        clearGaplessNext();
        if (mp != null) {
            try {
                mp.release();
            } catch (Exception ignored) {
            }
            mp = null;
        }
        if (session != null) session.release();
        abandonFocus();
        inst = null;
        host = null;
    }

    public void onMusicTaskRemoved() {
        if (host == null || playbackControlsActive()) return;
        roomSpeakerWait.pause();
        releaseControls();
        abandonFocus();
        updateSession(false);
        clearMusicNotification();
        stopSelfSafe();
    }

    // =====================================================================
    //  HÀNG ĐỢI
    // =====================================================================

    /** Phát một danh sách, bắt đầu từ vị trí start. */
    private long pendingSeekMs = -1L;
    private volatile int beatMixRequest;
    private java.util.Map<String, Float> beatMixBpm;
    private List<String> beatMixOrder;
    private int beatMixBaseCrossfade;

    private void clearBeatMix() {
        beatMixRequest++;
        beatMixOrder = null;
        beatMixBpm = null;
    }

    private int queueCrossfade() {
        int configured = Mm.prefs(this).getInt("crossfade_sec", 0);
        if (beatMixOrder == null) return configured;
        if (configured != beatMixBaseCrossfade || !beatMixOrder.equals(queue)) {
            beatMixOrder = null;
            beatMixBpm = null;
            return configured;
        }
        return MmBpmAnalyzer.mixCrossfade(queue, index, beatMixBpm, configured);
    }

    void playList(List<String> list, int start, String name, boolean isFolder) {
        playListAt(list, start, name, isFolder, -1L);
    }

    void playListAt(List<String> list, int start, String name, boolean isFolder, long seekMs) {
        if (list == null || list.isEmpty()) return;
        saveResume();
        clearBeatMix();
        queue.clear();
        queue.addAll(list);
        original = null;
        queueName = name == null ? "" : name;
        folderQueue = isFolder;
        pendingSeekMs = seekMs;
        if (shuffle) {
            String first = queue.get(Math.max(0, Math.min(start, queue.size() - 1)));
            shuffleQueue(first);
            start = 0;
        }
        index = -1;
        playIndex(Math.max(0, Math.min(start, queue.size() - 1)), true);
    }

    void addNext(List<String> paths) {
        if (queue.isEmpty()) {
            playList(paths, 0, "Hàng đợi", false);
            return;
        }
        queue.addAll(index + 1, paths);
        if (original != null) original.addAll(paths);
        folderQueue = false;
        saveQueue();
        changed();
    }

    void addToQueue(List<String> paths) {
        if (queue.isEmpty()) {
            playList(paths, 0, "Hàng đợi", false);
            return;
        }
        queue.addAll(paths);
        if (original != null) original.addAll(paths);
        folderQueue = false;
        saveQueue();
        changed();
    }

    void removeFromQueue(int i) {
        if (i < 0 || i >= queue.size()) return;
        String p = queue.remove(i);
        if (original != null) original.remove(p);
        if (i < index) index--;
        else if (i == index) {
            if (queue.isEmpty()) {
                stopPlayback();
                index = -1;
            } else {
                playIndex(Math.min(index, queue.size() - 1), playing);
            }
        }
        saveQueue();
        changed();
    }

    /** Mở lại bài đang phát sau khi tệp được ghi thông tin mới, giữ nguyên vị trí. */
    void reloadCurrent(boolean was) {
        if (index < 0 || index >= queue.size()) return;
        long pos = position();
        if (spatialBridge.owns(mp) || spatialBridge.wants(current())) {
            pendingSeekMs = pos;
            playIndex(index, was);
            return;
        }
        if (was) {
            try {
                mp.pause();
            } catch (Exception ignored) {
            }
        }
        playing = false;
        prepared = false;
        try {
            mp.reset();
            String path = queue.get(index);
            if (path.startsWith("content:")) mp.setDataSource(this, Uri.parse(path));
            else mp.setDataSource(path);
            mp.prepare();
            prepared = true;
            readTags(path);
            attachEffects();
            mp.seekTo((int) pos);
            if (was) start(false);
            updateSession();
            changed();
        } catch (Exception e) {
            playIndex(index, was);
        }
    }

    /** Đọc lại tên bài, nghệ sĩ (sau khi sửa thông tin). */
    void refreshInfo() {
        String c = current();
        if (c == null) return;
        readTags(c);
        updateSession();
        notifyBar();
        changed();
    }

    String current() {
        return index >= 0 && index < queue.size() ? queue.get(index) : null;
    }

    private void shuffleQueue(String first) {
        original = new ArrayList<>(queue);
        List<String> rest = new ArrayList<>(queue);
        rest.remove(first);
        Collections.shuffle(rest, new Random());
        queue.clear();
        queue.add(first);
        queue.addAll(rest);
        index = 0;
    }

    void setShuffle(boolean on) {
        if (on == shuffle) return;
        clearBeatMix();
        shuffle = on;
        Mm.prefs(this).edit().putBoolean(MmUserPrefs.KEY_SHUFFLE, on).apply();
        String cur = current();
        if (on) {
            if (cur != null) shuffleQueue(cur);
        } else if (original != null) {
            queue.clear();
            queue.addAll(original);
            original = null;
            index = cur == null ? -1 : queue.indexOf(cur);
        }
        saveQueue();
        changed();
    }

    void setRepeat(int r) {
        repeat = r;
        Mm.prefs(this).edit().putInt("repeat", r).apply();
        changed();
    }

    // =====================================================================
    //  PHÁT
    // =====================================================================

    /** Broadcast trạng thái phát thời gian thực (500 ms) cho meridian_lyrics (Live Synced LRC). */
    static final String ACTION_PLAYBACK_STATE = "com.ngocnhi.meridianmusic.PLAYBACK_STATE";

    /** Bài đang phát cần FFmpeg (máy không tự phát được định dạng này). */
    private boolean useFF = false;
    // True only for a prepared network stream, never an offline file or a cached song.
    private boolean directStream;
    private MmYouTubeMusic youtube;
    private Runnable youtubeTimeout;
    private boolean forceDspOnce = false;

    private MmSpatialBridge spatialBridge;
    private boolean spatialDirty;
    private boolean skipSpatialOnce;
    private boolean noSpatialForRequest;
    private boolean pendingConfigChange;
    private boolean pendingModeChange;
    private boolean bufferingSpatial;
    private String transportEffectFailure = "";
    private String resolvedSpatialSource;

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener spatialConfigChanges =
            (prefs, key) -> {
                boolean structural = "mode".equals(key) || "enabled".equals(key) ||
                        "selected_environment_preset_id".equals(key) ||
                        "music_room_revision".equals(key) ||
                        "selected_brir_room_id".equals(key) ||
                        "brir_preset".equals(key) ||
                        "custom_brir_path".equals(key) ||
                        "custom_sofa_path".equals(key);
                pendingModeChange |= structural;
                if (structural) {
                    MmInit.info(MusicService.this, "spatialConfigChanges",
                            "key=" + key + " mode=" + spatialBridge.mode() + " enabled=" + spatialBridge.spatialEnabled());
                }
                requestSoundstageUpdate();
            };
    private final Runnable reconcileRoomSpeaker = () -> reconcileRoomSpeakerWait();
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener roomLayoutChanges =
            (prefs, key) -> {
                if (current() != null && spatialBridge.spatialEnabled() && "ENVIRONMENT_3D".equals(spatialBridge.mode())) {
                    // Geometry, volume and moves also update this file. Only react when
                    // the selected room crosses the no-speaker boundary.
                    h.removeCallbacks(reconcileRoomSpeaker);
                    h.post(reconcileRoomSpeaker);
                }
            };
    private String lastRoomCommandSequence;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener snapshotChanges =
            (prefs, key) -> {
                if ("watching".equals(key)) snapshot();
                if (!"room_command_seq".equals(key)) return;
                String sequence = prefs.getString("room_command_seq", null);
                if (sequence == null || sequence.isEmpty() || sequence.equals(lastRoomCommandSequence)) return;
                lastRoomCommandSequence = sequence;
                String command = prefs.getString("room_command", "");
                // Gesture input comes from the same-process, non-exported spatial editor.
                if (this != inst || host == null || !ReaderAccess.enabled(host) ||
                        !prefs.getBoolean("room_commands_available", false) || !prefs.getBoolean("watching", false) ||
                        !spatialBridge.spatialEnabled() || !"ENVIRONMENT_3D".equals(spatialBridge.mode()) ||
                        current() == null) return;
                MmRoomCommands.apply(command, new MmRoomCommands.Transport() {
                    public void seekByStep(int direction) { seekBy(direction * seekStep()); }
                    public void previousTrack() { MusicService.this.previousTrack(); }
                    public void nextTrack() { next(false); }
                    public void togglePlayPause() {
                        MmRoomCommands.explicitToggle(playbackRequested(),
                                spatialBridge.waitsForRoomSpeaker(),
                                MusicService.this::pause, () -> start(true),
                                () -> say("Hãy đặt một loa trước"));
                    }
                });
            };

    private final Runnable updateSoundstage = this::applySoundstage;
    private final Runnable updateSpatialSnapshot = this::snapshot;

    private void requestSoundstageUpdate() {
        pendingConfigChange = true;
        h.removeCallbacks(updateSoundstage);
        h.postDelayed(updateSoundstage, 100L);
    }

    private String localSpatialSource(String track) {
        if (!MmOnlineExtractor.isOnlineUri(track)) return track;
        java.io.File cached = MmOnlineCache.findCachedFile(this, track);
        return cached != null ? cached.getAbsolutePath() : null;
    }

    private boolean wantsSpatial(String track, boolean canStartBuffer) {
        if (noSpatialForRequest || dspBlocked || useFF) return false;
        if (!spatialBridge.hasGlobalSettings()) return spatialBridge.wants(track);
        return spatialBridge.wants(resolvedSpatialSource != null ? resolvedSpatialSource : localSpatialSource(track))
                || (canStartBuffer && spatialBridge.canBufferSpatial(track));
    }

    private void applySoundstage() {
        if (!pendingConfigChange || !spatialBridge.hasGlobalSettings()) return;
        if (reconcileRoomSpeakerWait()) {
            pendingConfigChange = pendingModeChange = false;
            return;
        }
        if (preparingPlayback && !prepared) {
            if (bufferingSpatial && pendingModeChange && !spatialBridge.canBufferSpatial(current())) {
                // Do not make the new selection wait behind a now-obsolete room download.
                pendingSeekMs = preparingSeekMs;
                playIndex(index, true);
            } else snapshot();
            return;
        }
        pendingConfigChange = false;
        boolean switchMode = pendingModeChange;
        pendingModeChange = false;
        if (current() == null || !prepared || mp == null) { snapshot(); return; }
        boolean owned = spatialBridge.owns(mp);
        // Reconsider the current song only on a deliberate config change.
        if (switchMode) {
            noSpatialForRequest = false;
            dspBlocked = false;
            transportEffectFailure = "";
        }
        boolean want = wantsSpatial(current(), playing);
        boolean retryEffect = switchMode && owned && "fallback".equals(spatialBridge.state(mp));
        boolean refreshed = owned && !retryEffect && spatialBridge.refresh(mp);
        MmInit.info(this, "applySoundstage",
                "mode=" + spatialBridge.mode() + " enabled=" + spatialBridge.spatialEnabled() +
                " owned=" + owned + " want=" + want + " switchMode=" + switchMode +
                " retryEffect=" + retryEffect + " refreshed=" + refreshed +
                " state=" + spatialBridge.state(mp));
        if (owned == want && (!owned || refreshed)) {
            snapshot();
            return;
        }
        pendingSeekMs = position();
        playIndex(index, playing);
    }

    private void enterRoomSpeakerWait(boolean requested, long cursor) {
        // Cancel stale prepares before releasing any player, including a plain
        // source that had been playing when the user selected the empty room.
        stopPlayback();
        roomSpeakerWait.enter(requested, cursor);
        cancelledSeekMs = preparingSeekMs = pendingSeekMs = -1L;
        h.removeCallbacks(crossfadeOutJob);
        if (fadeJob != null) { h.removeCallbacks(fadeJob); fadeJob = null; }
        clearGaplessNext();
        abandonFocus();
        String track = current();
        if (track != null) title = Mm.title(track);
        saveQueue();
        updateSession();
        changed();
    }

    private boolean reconcileRoomSpeakerWait() {
        if (host == null || current() == null || !spatialBridge.hasGlobalSettings()) return false;
        if (spatialBridge.waitsForRoomSpeaker()) {
            if (!roomSpeakerWait.active())
                // Active Room audio losing its last speaker can preserve intent;
                // switching from another mode into an empty room must not
                // arm a later autoplay merely by opening or editing the room.
                enterRoomSpeakerWait(playing && spatialBridge.owns(mp) &&
                        "waiting_speaker".equals(spatialBridge.state(mp)),
                        preparingPlayback ? preparingSeekMs : position());
            return true;
        }
        if (!roomSpeakerWait.active()) return false;
        boolean requested = roomSpeakerWait.requested() && !hasCompetingAudio();
        long cursor = roomSpeakerWait.cursor();
        roomSpeakerWait.clear();
        if (requested) {
            pendingSeekMs = cursor;
            playIndex(index, true);
        } else {
            cancelledSeekMs = cursor;
            updateSession();
            changed();
        }
        return true;
    }

    private String effectReason() {
        if (!transportEffectFailure.isEmpty()) return transportEffectFailure;
        return spatialBridge.failure(mp);
    }

    private void availableSpatialCache(String track) {
        if (track == null || !track.equals(current()) || !prepared || spatialBridge.owns(mp)
                || !spatialBridge.canBufferSpatial(track) || localSpatialSource(track) == null) return;
        // A new complete copy can repair a prior stream fallback, not a known decoder failure.
        if (!transportEffectFailure.isEmpty() && !transportEffectFailure.startsWith("buffer_")) return;
        noSpatialForRequest = false;
        dspBlocked = false;
        transportEffectFailure = "";
        pendingSeekMs = position();
        playIndex(index, playing);
    }

    private void snapshot() {
        if (spatialBridge == null || host == null || !spatialBridge.hasGlobalSettings()) return;
        android.content.SharedPreferences p = getSharedPreferences("spatial_music_transport", MODE_PRIVATE);
        boolean active = prepared && playing;
        String path = current();
        String source = resolvedSpatialSource != null ? resolvedSpatialSource : localSpatialSource(path);
        String uri = source == null ? null : source.startsWith("/") ? Uri.fromFile(new java.io.File(source)).toString()
                : source.startsWith("content://") ? source : null;
        String effect = roomSpeakerWait.active() ? "waiting_speaker" : bufferingSpatial ? "buffering"
                : mp == null && !prepared && !preparingPlayback ? "off" : spatialBridge.state(mp);
        String reason = effectReason();
        String note = MmSpatialRoute.notice(reason);
        if (note.isEmpty()) note = spatialBridge.note(mp);
        p.edit().putInt("transport_version", 3).putString("source", uri).putString("label", path == null ? null : title)
                .putLong("position_ms", preparingPlayback ? Math.max(0L, preparingSeekMs) : position())
                .putLong("duration_ms", prepared ? duration() : 0L).putBoolean("playing", active)
                .putBoolean("playback_requested", playbackRequested())
                .putString("state", path == null ? "idle" : roomSpeakerWait.active() ? "waiting_speaker"
                        : preparingPlayback ? "preparing" : active ? "playing" : "paused")
                .putString("effect_state", effect).putString("effect_note", note).putString("effect_reason", reason)
                .putString("effect_layers", spatialBridge.layers(mp)).apply();
        h.removeCallbacks(updateSpatialSnapshot);
        if (active && p.getBoolean("watching", false)) h.postDelayed(updateSpatialSnapshot, 750L);
    }

    void returnFromSpatial() {
        if (!spatialBridge.paired() || spatialBridge.hasGlobalSettings()) return;
        // The editor pauses the queue. Re-open the selected source with the current
        // preferences only on an explicit resume, retaining the paused playhead.
        if (prepared && !playing && (spatialBridge.owns(mp) || spatialBridge.wants(current()))) spatialDirty = true;
        else if (prepared && playing && (spatialBridge.owns(mp) || spatialBridge.wants(current()))) switchEngine();
    }

    private MediaPlayer player() {
        int want = useFF ? 2 : wantsSpatial(current(), false) ? 3
                : ((forceDspOnce || needDsp()) ? 1 : 0);
        int have = mp == null ? -1 : spatialBridge.owns(mp) ? 3 : (mp instanceof MmFF ? 2 : (mp instanceof Mm8D ? 1 : 0));
        if (mp != null && have != want) {
            // Đổi loại trình phát: bỏ trình cũ và hiệu ứng gắn với nó
            try {
                mp.release();
            } catch (Exception ignored) {
            }
            releaseEffects();
            mp = null;
            prepared = false;
        }
        if (mp == null) {
            if (want == 3) {
                try {
                    MmInit.info(this, "player", "creating MusicSpatialPlayer mode=" + spatialBridge.mode() +
                            " enabled=" + spatialBridge.spatialEnabled());
                    mp = spatialBridge.create();
                } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                    Throwable root = MmInit.unwrap(failure);
                    MmInit.log(this, "Khởi tạo Không gian 3D (" + root.getClass().getSimpleName() + ": " + root.getMessage() + ")",
                            MmInit.stack(failure), false);
                    return null;
                }
            } else mp = want == 2 ? new MmFF(this) : (want == 1 ? new Mm8D(this) : new MediaPlayer());
            mp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            }
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) { if (m == mp && playing && prepared) onTrackEnd(); }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) {
                    // Synchronous prepare failures already have one owner: the worker below.
                    if (m != mp || host == null || !prepared) return true;
                    final long failedPosition = position();
                    prepared = false;
                    // Pausing during a fade must not re-arm playback on a late decoder error.
                    if (!playing) return true;
                    final int failedGeneration = playGen;
                    if (spatialBridge.owns(m)) {
                        if (spatialBridge.hasGlobalSettings() && current() != null) {
                            pendingSeekMs = failedPosition;
                            String reason = spatialBridge.failure(m);
                            MmInit.log(MusicService.this, "Lỗi phát Không gian 3D (onError)",
                                    "mode=" + spatialBridge.mode() + " what=" + what + " extra=" + extra +
                                    " reason=" + reason + " pos=" + failedPosition, false);
                            skipSpatialOnce = true;
                            playIndex(index, true, false, resolvedSpatialSource,
                                    reason.isEmpty() ? "effect_output" : reason);
                        } else spatialFailure();
                        return true;
                    }
                    if (directStream) {
                        if (youtube != null) {
                            recoverYouTube(true, failedPosition, "stream " + what + "/" + extra);
                            return true;
                        }
                        playing = false;
                        preparingPlayback = index + 1 < queue.size();
                        MmInit.log(MusicService.this, "Phát luồng trực tuyến", what + "/" + extra, false);
                        say("Không phát được luồng nhạc trực tuyến");
                        if (!preparingPlayback) relinquishMedia();
                        else detachIfIdle();
                        updateSession();
                        changed();
                        h.postDelayed(() -> {
                            if (failedGeneration == playGen && m == mp && index + 1 < queue.size())
                                playIndex(index + 1, true);
                        }, 800);
                        return true;
                    }
                    playing = false;
                    preparingPlayback = true;
                    changed();
                    if (!(m instanceof MmFF) && MmFF.available() && index >= 0) {
                        // Máy không phát được: thử lại bằng FFmpeg
                        useFF = true;
                        h.post(new Runnable() {
                            public void run() {
                                if (failedGeneration == playGen && m == mp) playIndex(index, true, true);
                            }
                        });
                        return true;
                    }
                    String cur = current();
                    say("Máy không phát được định dạng " + (cur == null ? "này" : Mm.extName(cur)) + ", chuyển bài tiếp");
                    h.postDelayed(new Runnable() {
                        public void run() {
                            if (failedGeneration != playGen || m != mp) return;
                            preparingPlayback = false;
                            next(true);
                        }
                    }, 800);
                    return true;
                }
            });
        }
        return mp;
    }

    /** Mở bài thứ i trong hàng đợi. play: phát luôn hay chỉ chọn. */
    void playIndex(int i, boolean play) {
        playIndex(i, play, false);
    }

    /** ff: mở bằng FFmpeg (khi trình phát thường không phát được). */
    private void playIndex(int i, boolean play, boolean ff) {
        playIndex(i, play, ff, null, "");
    }

    // A failed remote DSP attempt may fall back to Android's streaming player
    // once, with the same source and position. Never persist a signed URL.
    private void playIndex(int i, boolean requestedPlay, boolean ff, final String sourceOverride, String retryReason) {
        playIndex(i, requestedPlay, ff, sourceOverride, retryReason, null);
    }

    private void playIndex(int i, boolean requestedPlay, boolean ff, String sourceOverride, String retryReason,
                           MmYouTubeMusic retry) {
        clearGaplessNext();
        if (i < 0 || i >= queue.size()) return;
        clearYouTubeTimeout();
        youtube = retry;
        cancelDeferredControls();
        saveResume();
        index = i;
        final String path = queue.get(i);
        if (!exists(path)) {
            // Bài đã bị xoá: bỏ khỏi hàng đợi, sang bài kế (không thử FFmpeg)
            String gone = queue.remove(i);
            if (original != null) original.remove(gone);
            saveQueue();
            if (queue.isEmpty()) {
                // Xoá hết: dừng hẳn, gỡ thông báo phát nhạc
                stopPlayback();
                index = -1;
                if (Build.VERSION.SDK_INT >= 24) if (host != null) host.stopForeground(Service.STOP_FOREGROUND_REMOVE);
                else if (host != null) host.stopForeground(true);
                updateSession();
                changed();
                if (requestedPlay) say("Các bài trong hàng đợi không còn trong máy");
                return;
            }
            final int ni = Math.min(i, queue.size() - 1);
            final boolean pl = requestedPlay;
            final int generation = playGen;
            h.post(new Runnable() {
                public void run() { if (host != null && generation == playGen) playIndex(ni, pl); }
            });
            return;
        }
        if (spatialBridge.waitsForRoomSpeaker()) {
            skipSpatialOnce = false;
            enterRoomSpeakerWait(requestedPlay && roomSpeakerWait.requested(), pendingSeekMs);
            return;
        }
        roomSpeakerWait.clear();
        final boolean play = requestedPlay;
        if (play) mediaOwnership.beginPreparation(hasCompetingAudio());
        if (play || mediaOwnership.notificationEpoch() > 0L) renewNotificationButtons();
        useFF = ff;
        noSpatialForRequest = skipSpatialOnce;
        skipSpatialOnce = false;
        resolvedSpatialSource = null;
        bufferingSpatial = false;
        transportEffectFailure = retryReason;
        if (ff || sourceOverride != null) forceDspOnce = false;
        dspBlocked = MmPlaybackGuard.remote(sourceOverride);
        directStream = false;
        final int gen = ++playGen;
        onlineWorkers.cancel();
        // No delayed fade, end-of-track or crossfade may start a different song
        // while this request is preparing or after the user has cancelled it.
        h.removeCallbacks(crossfadeOutJob);
        if (fadeJob != null) { h.removeCallbacks(fadeJob); fadeJob = null; }
        if (prepared && mp != null) {
            try { if (mp.isPlaying()) mp.pause(); } catch (IllegalStateException ignored) {}
        }
        playing = false;
        spatialDirty = false;
        // One Exo session per source prevents late decoder callbacks crossing tracks.
        if (mp != null && (spatialBridge.owns(mp) || !prepared || MmOnlineExtractor.isYouTubeUri(path))) {
            try { mp.release(); } catch (IllegalStateException ignored) {}
            mp = null;
            releaseEffects();
        }
        final String readyCopy = sourceOverride != null ? sourceOverride : localSpatialSource(path);
        final boolean network = readyCopy == null && MmOnlineExtractor.isOnlineUri(path);
        final boolean buffer = network && play && !ff && !noSpatialForRequest && spatialBridge.canBufferSpatial(path);
        bufferingSpatial = buffer;
        preparingPlayback = play;
        final long explicitSeek = pendingSeekMs;
        preparingSeekMs = explicitSeek;
        cancelledSeekMs = -1L;
        pendingSeekMs = -1L;
        prepared = false;
        if (play) {
            title = Mm.title(path);
            artist = "";
            coverArt = null;
            if (!haveFocus && Build.VERSION.SDK_INT >= 35) foreground();
            updateSession();
            changed();
        }
        if (!network) {
            prepareResolved(gen, i, path, play, ff, readyCopy);
            return;
        }
        if (MmOnlineExtractor.isYouTubeUri(path)) {
            if (!play) {
                cancelledSeekMs = preparingSeekMs;
                preparingSeekMs = -1L;
                title = Mm.title(path);
                artist = "";
                coverArt = null;
                updateSession();
                changed();
                return;
            }
            openYouTube(gen, i, path, play, buffer);
            return;
        }
        onlineWorkers.resolve(() -> {
            if (gen != playGen) return;
            try {
                final MmOnlineCache.SpatialSource result = buffer
                        ? MmOnlineCache.prepareSpatialSource(MusicService.this, path,
                                () -> gen != playGen || Thread.currentThread().isInterrupted())
                        : new MmOnlineCache.SpatialSource(MmPlaybackGuard.source(path, true,
                                uri -> MmOnlineCache.preparePlayableSource(MusicService.this, uri)), "");
                h.post(() -> {
                    if (gen != playGen || host == null) return;
                    bufferingSpatial = false;
                    transportEffectFailure = result.reason;
                    prepareResolved(gen, i, path, play, ff, result.source);
                });
            } catch (Exception | LinkageError problem) {
                h.post(() -> {
                    if (gen != playGen || host == null) return;
                    bufferingSpatial = false;
                    transportEffectFailure = "source_unavailable";
                    preparingPlayback = playing = false;
                    preparingSeekMs = -1L;
                    MmInit.log(MusicService.this, "Mở nguồn trực tuyến", problem.getClass().getSimpleName(), false);
                    say(MmSpatialRoute.notice(transportEffectFailure));
                    if (++consecutiveErrors < 3 && i + 1 < queue.size()) {
                        playIndex(i + 1, play);
                    } else {
                        consecutiveErrors = 0;
                        relinquishMedia();
                        updateSession();
                        changed();
                    }
                });
            }
        });
    }

    private void clearYouTubeTimeout() {
        if (youtubeTimeout != null) h.removeCallbacks(youtubeTimeout);
        youtubeTimeout = null;
    }

    private void armYouTubeTimeout(int gen, long delay, Runnable action) {
        clearYouTubeTimeout();
        youtubeTimeout = () -> {
            if (gen == playGen && host != null) action.run();
        };
        h.postDelayed(youtubeTimeout, delay);
    }

    private void openYouTube(int gen, int slot, String path, boolean play, boolean buffer) {
        armYouTubeTimeout(gen, 20000L, () -> failYouTube("resolve timeout", preparingSeekMs));
        java.util.function.BooleanSupplier canceled =
                () -> gen != playGen || Thread.currentThread().isInterrupted();
        onlineWorkers.resolve(() -> {
            try {
                MmYouTubeMusic session = MmYouTubeMusic.open(path, canceled);
                MmOnlineExtractor.ResolvedStream first = session.current();
                h.post(() -> {
                    if (gen != playGen || host == null) return;
                    clearYouTubeTimeout();
                    youtube = session;
                    if (!buffer) {
                        prepareResolved(gen, slot, path, play, false, first.streamUrl);
                        return;
                    }
                    armYouTubeTimeout(gen, 20000L, () -> {
                        pendingSeekMs = preparingSeekMs;
                        playIndex(index, play, false, first.streamUrl, "buffer_limit", session);
                    });
                });
                if (!buffer) return;
                MmOnlineCache.SpatialSource buffered =
                        MmOnlineCache.bufferSpatialSource(this, path, first, canceled);
                h.post(() -> {
                    if (gen != playGen || host == null) return;
                    clearYouTubeTimeout();
                    bufferingSpatial = false;
                    if (!MmPlaybackGuard.remote(buffered.source)) youtube = null;
                    transportEffectFailure = buffered.reason;
                    prepareResolved(gen, slot, path, play, false, buffered.source);
                });
            } catch (Exception | LinkageError failure) {
                h.post(() -> {
                    if (gen != playGen || host == null) return;
                    failYouTube("resolve " + failure.getClass().getSimpleName(), preparingSeekMs);
                });
            }
        });
    }

    private void recoverYouTube(boolean play, long seek, String failure) {
        if (youtube == null || !youtube.advance(current())) {
            failYouTube(failure, seek);
            return;
        }
        MmInit.log(this, "YouTube Music", failure + " retry " + youtube.current().ext, false);
        prepared = false;
        pendingSeekMs = seek;
        playIndex(index, play, false, youtube.current().streamUrl, transportEffectFailure, youtube);
    }

    private void failYouTube(String failure, long seek) {
        clearYouTubeTimeout();
        youtube = null;
        ++playGen;
        onlineWorkers.cancel();
        preparingPlayback = playing = prepared = directStream = bufferingSpatial = false;
        cancelledSeekMs = seek;
        preparingSeekMs = -1L;
        transportEffectFailure = "source_unavailable";
        if (mp != null) {
            try { mp.release(); } catch (IllegalStateException ignored) {}
            mp = null;
            releaseEffects();
        }
        MmInit.log(this, "YouTube Music", failure, false);
        relinquishMedia();
        updateSession();
        changed();
        say(MmSpatialRoute.notice(transportEffectFailure));
    }

    private void prepareResolved(int gen, int trackIdx, String path, boolean autoPlay, boolean usedFf,
                                 String resolved) {
        if (gen != playGen || host == null) return;
        if (spatialBridge.waitsForRoomSpeaker()) {
            enterRoomSpeakerWait(false, preparingSeekMs);
            return;
        }
        final boolean remote = MmPlaybackGuard.remote(resolved);
        if (remote) {
            // A URL is never sent to the host renderer or FFmpeg.
            dspBlocked = true;
            if (spatialBridge.canBufferSpatial(path) && transportEffectFailure.isEmpty())
                transportEffectFailure = "buffer_unsupported";
        } else if (MmSpatialRoute.completeSource(resolved)) {
            resolvedSpatialSource = resolved;
        }
        MediaPlayer selected = player();
        if (selected == null && spatialBridge.hasGlobalSettings()) {
            noSpatialForRequest = true;
            transportEffectFailure = "effect_output";
            selected = player();
        }
        if (selected == null) {
            spatialFailure();
            return;
        }
        final MediaPlayer m = selected;
        final boolean sceneDecoder = spatialBridge.owns(m);
        if (youtube != null && remote) {
            armYouTubeTimeout(gen, 12000L, () -> recoverYouTube(autoPlay, preparingSeekMs, "prepare timeout"));
        }
        forceDspOnce = false;
        Runnable decode = new Runnable() {
            public void run() {
                if (gen != playGen) return;
                try {
                    m.reset();
                    if ((sceneDecoder || usedFf) && !MmSpatialRoute.completeSource(resolved))
                        throw new java.io.IOException("The selected decoder needs a complete local source");
                    if (gen != playGen) return;
                    if (resolved.startsWith("content:")) m.setDataSource(MusicService.this, Uri.parse(resolved));
                    else m.setDataSource(resolved);
                    m.prepare();
                } catch (final Exception | LinkageError e) {
                    final String failedSource = resolved;
                    h.post(new Runnable() {
                        public void run() {
                            if (!MmSpatialBridge.acceptResult(gen, playGen, m, mp)) return;
                            // An unavailable source is not a codec failure. Don't fetch it again
                            // for each decoder; still allow the normal bounded queue advance.
                            if (spatialBridge.owns(m)) {
                                bufferingSpatial = false;
                                if (spatialBridge.hasGlobalSettings() && failedSource != null) {
                                    String reason = spatialBridge.failure(m);
                                    skipSpatialOnce = true;
                                    pendingSeekMs = preparingSeekMs;
                                    MmInit.log(MusicService.this, "Hiệu ứng âm thanh (prepare)",
                                            "mode=" + spatialBridge.mode() + " reason=" +
                                            (reason.isEmpty() ? "effect_source" : reason) + "\n" + MmInit.stack(e), false);
                                    playIndex(trackIdx, autoPlay, false, failedSource,
                                            reason.isEmpty() ? "effect_source" : reason);
                                } else spatialFailure();
                                return;
                            }
                            if (youtube != null && remote) {
                                recoverYouTube(autoPlay, preparingSeekMs, "prepare " + e.getClass().getSimpleName());
                                return;
                            }
                            boolean sourceFailed = e instanceof MmPlaybackGuard.SourceUnavailable;
                            boolean network = MmPlaybackGuard.remote(failedSource);
                            if (network && (m instanceof Mm8D || usedFf)) {
                                pendingSeekMs = preparingSeekMs;
                                playIndex(trackIdx, autoPlay, false, failedSource, transportEffectFailure);
                                return;
                            }
                            boolean fileFallback = !sourceFailed && !usedFf && MmPlaybackGuard.allowNative(failedSource);
                            if (fileFallback && !(m instanceof Mm8D) && MmFfPcmNative.isAvailable()) {
                                // Thử giải mã FFmpeg PCM đi chung ống dẫn DSP (Mm8D) trước khi rơi về MmFF
                                Mm8D.applyProConfig(spatialConfig);
                                forceDspOnce = true;
                                pendingSeekMs = preparingSeekMs;
                                // Do not retry the failing host effect instead of the fallback decoder.
                                skipSpatialOnce = noSpatialForRequest || !transportEffectFailure.isEmpty();
                                playIndex(trackIdx, autoPlay, false, null, transportEffectFailure);
                                return;
                            }
                            if (fileFallback && MmFF.available()) {
                                pendingSeekMs = preparingSeekMs;
                                playIndex(trackIdx, autoPlay, true, null, transportEffectFailure);
                                return;
                            }
                            preparingPlayback = false;
                            playing = false;
                            if (sourceFailed) {
                                MmInit.log(MusicService.this, "Mở nguồn trực tuyến", e.getCause().getClass().getName(), false);
                            } else if (MmOnlineExtractor.isOnlineUri(path)) {
                                MmInit.log(MusicService.this, "Giải mã nhạc trực tuyến", e.getClass().getName(), false);
                            } else {
                                MmInit.log(MusicService.this, "Mở bài " + path, MmInit.stack(e), false);
                            }
                            if (++consecutiveErrors >= 3) {
                                consecutiveErrors = 0;
                                say("Không mở được ba bài liên tiếp, đã dừng phát");
                            } else {
                                say(sourceFailed || network ? "Không mở được nguồn nhạc trực tuyến"
                                        : "Không mở được " + Mm.nameOf(path) + ". Máy có thể không hỗ trợ định dạng " + Mm.extName(path));
                                if (trackIdx + 1 < queue.size()) {
                                    playIndex(trackIdx + 1, autoPlay);
                                    return;
                                }
                            }
                            relinquishMedia();
                            updateSession();
                            changed();
                        }
                    });
                    return;
                }
                final String preparedSource = resolved;
                final float gain = computeReplayGainLinear(path);
                final Object[] tagData = loadTagsAndArt(path);
                h.post(new Runnable() {
                    public void run() {
                        if (!MmSpatialBridge.acceptResult(gen, playGen, m, mp)) return;
                        clearYouTubeTimeout();
                        consecutiveErrors = 0;
                        if (remote && autoPlay && !noSpatialForRequest && spatialBridge.canBufferSpatial(path)) {
                            String freshCache = localSpatialSource(path);
                            if (freshCache != null) {
                                // A manual save may have finished while the ordinary stream was opening.
                                pendingSeekMs = preparingSeekMs;
                                playIndex(trackIdx, true, false, freshCache, "");
                                return;
                            }
                        }
                        resolvedSpatialSource = remote ? null : preparedSource;
                        bufferingSpatial = false;
                        preparingPlayback = false;
                        prepared = true;
                        final long explicitSeek = preparingSeekMs;
                        if (spatialBridge.waitsForRoomSpeaker()) {
                            enterRoomSpeakerWait(false, explicitSeek);
                            return;
                        }
                        preparingSeekMs = -1L;
                        directStream = remote;
                        rgLinear = gain;
                        title = (String) tagData[0];
                        artist = (String) tagData[1];
                        coverArt = (Bitmap) tagData[2];
                        attachEffects();
                        if (explicitSeek == 0L) clearResume(path);
                        long resume = explicitSeek >= 0L ? explicitSeek : resumeOf(path, duration());
                        if (resume > 0) {
                            try {
                                m.seekTo((int) resume);
                            } catch (IllegalStateException | IllegalArgumentException unsupportedSeek) {
                                resume = 0;
                            }
                        }
                        int cfSec = queueCrossfade();
                        if (autoPlay) {
                            playing = false;
                            start(cfSec > 0);
                            if (gen != playGen) return;
                            if (!playing) {
                                detachIfIdle();
                                changed();
                                return;
                            }
                            Mm.recordPlay(MusicService.this, path);
                        } else {
                            playing = false;
                        }
                        String effectNotice = autoPlay && playing ? MmSpatialRoute.notice(effectReason()) : "";
                        MmInit.info(MusicService.this, "prepareResolved",
                                "track=" + title + " owned=" + spatialBridge.owns(m) +
                                " mode=" + spatialBridge.mode() + " state=" + spatialBridge.state(m) +
                                " reason=" + effectReason() + " playing=" + playing + " remote=" + remote);
                        if (Mm.prefs(MusicService.this).getBoolean("announce", true)) {
                            String t = title + (artist.length() > 0 ? ", " + artist : "");
                            if (queue.size() > 1) t = "Bài " + (index + 1) + " trên " + queue.size() + ": " + t;
                            if (resume > 0) t += ". Nghe tiếp từ " + Mm.spoken(resume);
                            if (usedFf) t += ". Đang dùng bộ giải mã dự phòng";
                            if (!effectNotice.isEmpty()) t += ". " + effectNotice;
                            say(t);
                        } else if (!effectNotice.isEmpty()) {
                            // Announce this once for the selected playback generation;
                            // buffer progress updates and UI snapshots never repeat it.
                            say(effectNotice);
                        }
                        saveQueue();
                        updateSession();
                        changed();
                        if (pendingConfigChange) {
                            h.removeCallbacks(updateSoundstage);
                            h.post(updateSoundstage);
                        }
                    }
                });
            }
        };
        if (remote) onlineWorkers.decodeStream(decode);
        else onlineWorkers.decodeLocal(decode);
    }

    private float computeReplayGainLinear(String path) {
        if (!MmUserPrefs.replayGainEnabled(Mm.prefs(this)) || path == null
                || path.startsWith("content:") || MmOnlineExtractor.isOnlineUri(path)) return 1f;
        float db = MmTag.replayGainDb(new File(path));
        if (Float.isNaN(db)) return 1f;
        float lin = (float) Math.pow(10.0, db / 20.0);
        return Math.max(0.15f, Math.min(1.0f, lin));
    }

    private Object[] loadTagsAndArt(String path) {
        Mm.Track t = Mm.track(path);
        String ti = t != null ? t.title : Mm.nameOf(path);
        String ar = t != null ? t.artist : "";
        Bitmap art = null;
        if (!path.startsWith("content:") && !MmOnlineExtractor.isOnlineUri(path)) {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(path);
                if (t == null) {
                    String mti = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                    String mar = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                    if (mti != null && mti.trim().length() > 0) ti = mti.trim();
                    if (mar != null) ar = mar.trim();
                }
                byte[] pic = r.getEmbeddedPicture();
                if (pic != null && pic.length > 0 && pic.length <= 4 * 1024 * 1024) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
                    int sample = 1;
                    while (o.outWidth / sample > 512 || o.outHeight / sample > 512) sample *= 2;
                    BitmapFactory.Options o2 = new BitmapFactory.Options();
                    o2.inSampleSize = sample;
                    art = BitmapFactory.decodeByteArray(pic, 0, pic.length, o2);
                }
            } catch (Exception ignored) {
            } finally {
                try { r.release(); } catch (Exception ignored) {}
            }
        }
        return new Object[]{ti, ar, art};
    }

    private void readTags(String path) {
        Mm.Track t = Mm.track(path);
        title = t != null ? t.title : Mm.nameOf(path);
        artist = t != null ? t.artist : "";
        if (t == null && !path.startsWith("content:") && !MmOnlineExtractor.isOnlineUri(path)) {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(path);
                String ti = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                String ar = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                if (ti != null && ti.trim().length() > 0) title = ti.trim();
                if (ar != null) artist = ar.trim();
            } catch (Exception ignored) {
            } finally {
                try {
                    r.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Bắt đầu hoặc tiếp tục phát. */
    private void spatialFailure() {
        playing = preparingPlayback = prepared = false;
        preparingSeekMs = pendingSeekMs = -1L;
        h.removeCallbacks(crossfadeOutJob);
        if (fadeJob != null) { h.removeCallbacks(fadeJob); fadeJob = null; }
        if (spatialBridge.owns(mp)) {
            mp.release();
            mp = null;
        }
        detachIfIdle();
        updateSession();
        changed();
        say("Không phát được với cấu hình Không gian 3D đã chọn");
    }

    void start(boolean fade) {
        if (current() != null && spatialBridge.waitsForRoomSpeaker()) {
            long cursor = roomSpeakerWait.active() ? roomSpeakerWait.cursor()
                    : preparingPlayback ? preparingSeekMs : prepared ? position() : cancelledSeekMs;
            enterRoomSpeakerWait(true, cursor);
            return;
        }
        if (roomSpeakerWait.active() || "waiting_speaker".equals(spatialBridge.state(mp))) {
            pendingSeekMs = roomSpeakerWait.active() ? roomSpeakerWait.cursor() : position();
            roomSpeakerWait.clear();
            playIndex(index, true);
            return;
        }
        if (spatialDirty && prepared && index >= 0 && index < queue.size()) {
            pendingSeekMs = position();
            playIndex(index, true);
            return;
        }
        if (preparingPlayback) return;
        if (prepared && !playing && !noSpatialForRequest && !spatialBridge.owns(mp) &&
                spatialBridge.canBufferSpatial(current()) && (transportEffectFailure.isEmpty()
                || localSpatialSource(current()) != null && transportEffectFailure.startsWith("buffer_"))) {
            pendingSeekMs = position();
            playIndex(index, true);
            return;
        }
        if (!prepared) {
            if (current() != null) {
                if (cancelledSeekMs >= 0L) pendingSeekMs = cancelledSeekMs;
                playIndex(index, true);
            } else {
                say("Chưa chọn bài nào. Vào tab Thư mục hoặc Thư viện để chọn");
            }
            return;
        }
        cancelDeferredControls();
        if (fadeJob != null) {
            h.removeCallbacks(fadeJob);
            fadeJob = null;
        }
        if (!haveFocus && mediaOwnership.newCompetitionDuringPreparation(hasCompetingAudio())) {
            if (youtube != null) MmInit.info(this, "YouTube Music", "audio in use before start");
            relinquishMedia();
            return;
        }
        mediaOwnership.finishPreparation();
        if (mediaOwnership.notificationEpoch() == 0L) renewNotificationButtons();
        if (!beginPlaybackFocus()) {
            relinquishMedia();
            say("Máy đang bận âm thanh khác");
            return;
        }
        int cfSec = queueCrossfade();
        boolean doFade = fade && (cfSec > 0 || Mm.prefs(this).getBoolean("fade", true));
        long fadeMs = cfSec > 0 ? cfSec * 500L : 600L;
        try {
            setVol(doFade ? 0f : 1f);
            mp.start();
        } catch (Exception | LinkageError e) {
            if (youtube != null && directStream) {
                recoverYouTube(true, position(), "start " + e.getClass().getSimpleName());
                return;
            }
            if (spatialBridge.owns(mp) && spatialBridge.hasGlobalSettings() && current() != null) {
                String reason = spatialBridge.failure(mp);
                MmInit.log(this, "Lỗi bắt đầu Không gian 3D (start)",
                        "mode=" + spatialBridge.mode() + " reason=" + reason + "\n" + MmInit.stack(e), false);
                pendingSeekMs = position();
                skipSpatialOnce = true;
                playIndex(index, true, false, resolvedSpatialSource,
                        reason.isEmpty() ? "effect_output" : reason);
            } else if (spatialBridge.owns(mp)) spatialFailure();
            else relinquishMedia();
            return;
        }
        playing = true;
        if (doFade) fadeTo(1f, fadeMs, null);
        scheduleCrossfadeOut();
        prepareGaplessNext();
        if (!foreground()) {
            releaseControls();
            abandonFocus();
            pausePlayback(false);
            say("Không thể khởi động dịch vụ phát nhạc nền");
            return;
        }
        mediaOwnership.audiblePlaybackStarted();
        updateSession();
        changed();
    }

    void pause() {
        cancelDeferredControls();
        mediaOwnership.finishPreparation();
        pausePlayback(true);
        if (fadeJob == null) abandonFocus();
    }

    private void pausePlayback(boolean useFade) {
        boolean interruptedFade = !useFade && fadeJob != null;
        if (interruptedFade) {
            h.removeCallbacks(fadeJob);
            fadeJob = null;
        }
        if (roomSpeakerWait.active()) {
            roomSpeakerWait.pause();
            updateSession();
            changed();
            return;
        }
        if (!playbackRequested()) {
            if (interruptedFade) {
                try { if (mp != null && mp.isPlaying()) mp.pause(); }
                catch (RuntimeException ignored) {}
                setVol(1f);
            }
            return;
        }
        h.removeCallbacks(crossfadeOutJob);
        clearGaplessNext();
        if (preparingPlayback) {
            // Stop selection/retry callbacks immediately. Serialize cleanup behind
            // prepare(), rather than resetting a decoder while its worker uses it.
            ++playGen;
            clearYouTubeTimeout();
            youtube = null;
            onlineWorkers.cancel();
            final MediaPlayer pending = mp;
            mp = null;
            preparingPlayback = false;
            playing = false;
            prepared = false;
            cancelledSeekMs = preparingSeekMs;
            preparingSeekMs = -1L;
            consecutiveErrors = 0;
            if (pending != null) {
                try { pending.release(); } catch (IllegalStateException ignored) {}
                releaseEffects();
            }
            bufferingSpatial = false;
            detachIfIdle();
            updateSession();
            changed();
            return;
        }
        playing = false;
        saveResume();
        final boolean doFade = useFade && Mm.prefs(this).getBoolean("fade", true);
        Runnable stop = new Runnable() {
            public void run() {
                try {
                    if (mp != null && mp.isPlaying()) mp.pause();
                } catch (Exception ignored) {
                }
                setVol(1f);
                if (useFade && !playbackRequested()) abandonFocus();
                yieldIfCompetingAudio();
            }
        };
        if (doFade) fadeTo(0f, 500, stop);
        else stop.run();
        if (Build.VERSION.SDK_INT >= 24) if (host != null) host.stopForeground(Service.STOP_FOREGROUND_DETACH);
        else if (host != null) host.stopForeground(false);
        notifyBar();
        updateSession();
        changed();
    }

    void toggle() {
        if (playbackRequested()) pause();
        else start(true);
    }

    private void stopPlayback() {
        roomSpeakerWait.clear();
        clearBeatMix();
        playGen++;
        clearYouTubeTimeout();
        youtube = null;
        onlineWorkers.cancel();
        bufferingSpatial = false;
        transportEffectFailure = "";
        resolvedSpatialSource = null;
        preparingPlayback = false;
        playing = false;
        relinquishMedia();
        try {
            if (mp != null) mp.release();
        } catch (Exception ignored) {
        }
        mp = null;
        releaseEffects();
        prepared = false;
        if (host != null) host.stopForeground(true);
        syncBootReceiver(this);
        updateSession();
    }

    /** Bài tiếp. auto: tự chuyển khi hết bài. */
    void next(boolean auto) {
        if (queue.isEmpty()) return;
        if (index + 1 < queue.size()) {
            playIndex(index + 1, auto || playbackRequested());
            return;
        }
        if (repeat == REPEAT_ALL) {
            playIndex(0, auto || playbackRequested());
            return;
        }
        if (auto && sleepEndOfFolder) {
            sleepEndOfFolder = false;
            playing = false;
            relinquishMedia();
            if (host != null) host.stopForeground(false);
            notifyBar();
            updateSession();
            changed();
            say("Đã hết thư mục, dừng phát theo hẹn giờ");
            return;
        }
        if (folderQueue && Mm.prefs(this).getBoolean("next_folder", true) && nextFolder(1, true)) return;
        if (auto) {
            playing = false;
            relinquishMedia();
            if (host != null) host.stopForeground(false);
            notifyBar();
            updateSession();
            changed();
            say("Đã phát hết danh sách");
        } else {
            feedback("scroll_end", 35);
            say("Đang ở bài cuối");
        }
    }

    void prev() {
        if (queue.isEmpty()) return;
        // Đã nghe hơn 5 giây: về đầu bài, như các trình phát nhạc thường làm
        if (position() > 5000) {
            seekTo(0);
            say("Về đầu bài");
            return;
        }
        previousTrack();
    }

    private void previousTrack() {
        if (queue.isEmpty()) return;
        if (index > 0) playIndex(index - 1, playbackRequested());
        else if (repeat == REPEAT_ALL) playIndex(queue.size() - 1, playbackRequested());
        else { feedback("scroll_end", 35); say("Đang ở bài đầu"); }
    }

    /** Chuyển sang thư mục kế bên (cùng cấp). Trả về true nếu đã chuyển. */
    boolean nextFolder(int step, boolean play) {
        String cur = current();
        if (cur == null || cur.startsWith("content:")) {
            say("Bài đang phát không nằm trong thư mục");
            return false;
        }
        File dir = new File(cur).getParentFile();
        File parent = dir == null ? null : dir.getParentFile();
        if (parent == null) return false;
        List<File> dirs = Mm.subDirs(parent);
        int i = -1;
        for (int k = 0; k < dirs.size(); k++) if (dirs.get(k).getPath().equals(dir.getPath())) i = k;
        for (int k = i + step; k >= 0 && k < dirs.size(); k += step) {
            List<String> songs = Mm.audioIn(dirs.get(k));
            if (!songs.isEmpty()) {
                say("Thư mục " + dirs.get(k).getName());
                playList(songs, step > 0 ? 0 : 0, dirs.get(k).getName(), true);
                if (!play) pause();
                return true;
            }
        }
        say(step > 0 ? "Đã hết thư mục" : "Đang ở thư mục đầu");
        return false;
    }

    private void onTrackEnd() {
        String cur = current();
        if (cur != null) clearResume(cur);
        if (sleepTracksLeft > 0) {
            sleepTracksLeft--;
            if (sleepTracksLeft == 0) {
                sleepAt = 0;
                playing = false;
                relinquishMedia();
                if (host != null) host.stopForeground(false);
                notifyBar();
                updateSession();
                changed();
                say("Đã phát xong số bài hẹn, dừng phát");
                return;
            }
        }
        if (sleepEndOfTrack) {
            sleepEndOfTrack = false;
            sleepAt = 0;
            playing = false;
            relinquishMedia();
            if (host != null) host.stopForeground(false);
            notifyBar();
            updateSession();
            changed();
            say("Hết bài, đã dừng theo hẹn giờ");
            return;
        }
        if (repeat == REPEAT_ONE) {
            seekTo(0);
            try {
                mp.start();
            } catch (Exception ignored) {
            }
            return;
        }
        if (repeat == REPEAT_STOP) {
            playing = false;
            relinquishMedia();
            if (host != null) host.stopForeground(false);
            notifyBar();
            updateSession();
            changed();
            say("Đã phát xong bài");
            return;
        }
        if (adoptGaplessNext()) return;
        next(true);
    }

    private int gaplessGeneration;

    private void clearGaplessNext() {
        gaplessGeneration++;
        final MediaPlayer old = nextMp;
        nextMp = null;
        nextMpIndex = -1;
        nextMpPath = null;
        if (old != null) {
            try {
                if (mp != null && mp.getClass() == MediaPlayer.class) mp.setNextMediaPlayer(null);
            } catch (Throwable ignored) {}
            try { old.release(); } catch (Throwable ignored) {}
        }
    }

    /** Chuẩn bị sẵn bài kế tiếp bằng setNextMediaPlayer để phát liền mạch 0ms (Gapless) khi tắt Crossfade. */
    private void prepareGaplessNext() {
        clearGaplessNext();
        if (Build.VERSION.SDK_INT < 16) return;
        if (mp == null || mp.getClass() != MediaPlayer.class || !prepared || !playing) return;
        if (queueCrossfade() > 0) return;
        if (repeat == REPEAT_ONE || repeat == REPEAT_STOP || sleepEndOfTrack || sleepTracksLeft == 1) return;
        int nextIdx = index + 1;
        if (nextIdx >= queue.size()) {
            if (repeat == REPEAT_ALL && !queue.isEmpty()) nextIdx = 0;
            else return;
        }
        final String path = queue.get(nextIdx);
        if (spatialBridge.wants(path)) return;
        if (path == null || path.startsWith("content:") || !new File(path).exists()) return;
        final int gen = playGen;
        final int targetIdx = nextIdx;
        final int gaplessRequest = gaplessGeneration;
        final MediaPlayer curMp = mp;
        onlineWorkers.decodeLocal(new Runnable() {
            public void run() {
                if (gen != playGen) return;
                MediaPlayer cand = null;
                try {
                    cand = new MediaPlayer();
                    cand.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
                    if (Build.VERSION.SDK_INT >= 21) {
                        cand.setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                    }
                    cand.setDataSource(path);
                    cand.prepare();
                    if (gen != playGen) {
                        cand.release();
                        return;
                    }
                    final MediaPlayer ready = cand;
                    h.post(new Runnable() {
                        public void run() {
                            if (gen != playGen || gaplessRequest != gaplessGeneration || mp != curMp
                                    || !playing || !prepared || targetIdx >= queue.size()
                                    || !path.equals(queue.get(targetIdx))) {
                                try { ready.release(); } catch (Throwable ignored) {}
                                return;
                            }
                            try {
                                ready.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                                    public void onCompletion(MediaPlayer m) { if (m == mp && playing && prepared) onTrackEnd(); }
                                });
                                curMp.setNextMediaPlayer(ready);
                                nextMp = ready;
                                nextMpIndex = targetIdx;
                                nextMpPath = path;
                            } catch (Throwable e) {
                                try { ready.release(); } catch (Throwable ignored) {}
                            }
                        }
                    });
                } catch (Throwable e) {
                    if (cand != null) try { cand.release(); } catch (Throwable ignored) {}
                }
            }
        });
    }

    private boolean adoptGaplessNext() {
        if (nextMp == null || nextMpIndex < 0 || nextMpIndex >= queue.size()) return false;
        if (nextMpPath == null || !nextMpPath.equals(queue.get(nextMpIndex))) {
            clearGaplessNext();
            return false;
        }
        MediaPlayer old = mp;
        mp = nextMp;
        index = nextMpIndex;
        nextMp = null;
        nextMpIndex = -1;
        nextMpPath = null;
        if (old != null) {
            try { old.release(); } catch (Throwable ignored) {}
        }
        prepared = true;
        directStream = false; // gapless preloading is restricted to files
        playing = true;
        consecutiveErrors = 0;
        String cur = current();
        title = Mm.title(cur);
        Mm.Track tr = Mm.track(cur); artist = tr != null ? tr.artist : "";
        rgLinear = computeReplayGainLinear(cur);
        setVol(1f);
        Mm.recordPlay(this, cur);
        saveQueue();
        notifyBar();
        updateSession();
        changed();
        if (Mm.prefs(this).getBoolean("announce", true)) say(title);
        prepareGaplessNext();
        return true;
    }

    /** Gia hạn thêm 10 phút khi bấm nút âm lượng trong 35 giây cuối trước khi hẹn giờ tắt. */
    boolean extendSleepIfFading() {
        if (sleepAt <= 0L) return false;
        long left = sleepAt - System.currentTimeMillis();
        if (left > 0L && left <= 35000L) {
            sleepAt += 600000L;
            h.removeCallbacks(sleepAlarm); h.postDelayed(sleepAlarm, Math.max(500L, sleepAt - System.currentTimeMillis() - 30000L));
            setVol(1f);
            feedback("sleep", 60);
            say("Đã gia hạn hẹn giờ tắt thêm 10 phút");
            changed();
            return true;
        }
        return false;
    }

    static void syncBootReceiver(Context c) {
        if (c == null) return;
        boolean on = Mm.prefs(c).getBoolean("auto_play_headset", false);
        if (on) {
            PluginHostBridge.registerBootReceiver(c, MusicHost.PLUGIN_ID, MusicBootReceiver.class.getName());
        } else {
            PluginHostBridge.unregisterBootReceiver(c, MusicHost.PLUGIN_ID);
        }
    }

    // ----- Vị trí -----

    long position() {
        if (roomSpeakerWait.active()) return Math.max(0L, roomSpeakerWait.cursor());
        if (!prepared && !preparingPlayback && cancelledSeekMs >= 0L) return cancelledSeekMs;
        try {
            return prepared && mp != null ? mp.getCurrentPosition() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    long duration() {
        try {
            return prepared && mp != null ? mp.getDuration() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    void seekTo(long ms) {
        if (roomSpeakerWait.active()) {
            roomSpeakerWait.seek(ms);
            saveQueue();
            updateSession();
            changed();
            return;
        }
        if (preparingPlayback && !prepared) {
            preparingSeekMs = Math.max(0L, ms);
            updateSession();
            snapshot();
            return;
        }
        if (!prepared || mp == null) return;
        long d = duration();
        if (d > 0) ms = Math.max(0, Math.min(ms, d - 500));
        try {
            mp.seekTo((int) ms);
        } catch (Exception ignored) {
        }
        updateSession();
        changed();
    }

    void seekBy(long delta) {
        seekTo((preparingPlayback && !prepared ? Math.max(0L, preparingSeekMs) : position()) + delta);
    }

    // =====================================================================
    //  ÂM THANH VÀ ÂM LƯỢNG
    // =====================================================================

    void updateSpatialConfig(MmSpatialConfig next) {
        MmSpatialConfig prev = this.spatialConfig;
        this.spatialConfig = next != null ? next.copy() : new MmSpatialConfig();
        syncBoostToSpatial();
        this.spatialConfig.save(this);
        if (spatialBridge.paired()) this.spatialConfig.enabled = false;
        Mm8D.applyProConfig(this.spatialConfig);
        if (mp instanceof Mm8D) ((Mm8D) mp).setProConfig(this.spatialConfig);
        boolean modeChanged = prev != null && (prev.mode != this.spatialConfig.mode || prev.enabled != this.spatialConfig.enabled);
        // Mm8D selects the four-stem source in prepare(). Updating effect parameters
        // alone cannot return an already separated song to the original full mix.
        boolean leavingStems = modeChanged && prev.enabled && prev.mode == MmSpatialConfig.MODE_MULTI_LAYER
                && mp instanceof Mm8D && !MmOnlineExtractor.isOnlineUri(current())
                && current() != null && MmStemSeparator.hasStems(this, current());
        if (mp != null && !useFF && modeChanged &&
                (this.spatialConfig.mode == MmSpatialConfig.MODE_MULTI_LAYER || leavingStems)) {
            switchEngine();
        } else {
            checkEngine();
        }
        changed();
    }

    /** Nạp lại bộ phát 3D (ví dụ ngay sau khi vừa tách xong 4 stem AI cho bài hiện tại). */
    void reloadSpatialEngine() {
        if (mp == null || useFF) return;
        switchEngine();
        changed();
    }

    private void setVol(float v) {
        vol = v;
        float real = (ducked ? v * 0.3f : v) * rgLinear;
        try {
            if (mp != null) mp.setVolume(real, real);
        } catch (Exception ignored) {
        }
    }

    /** Cần trình phát DSP thống nhất (Steam Audio 3D / BRIR / Multi-Layer AI / AutoEQ 10 băng / Sonic WSOLA Speed & Pitch). */
    boolean needDsp() {
        if (dspBlocked || spatialBridge.canUseControls(current())) return false;
        return spatialConfig != null && spatialConfig.needsDspEngine();
    }

    /** Bài hiện tại không chạy được trình phát xử lý riêng: dùng trình phát thường. */
    private boolean dspBlocked = false;

    /** Đổi trình phát nếu loại đang dùng không còn hợp (giữ bài và vị trí). */
    void checkEngine() {
        if (mp == null || useFF) return;
        if (spatialBridge.owns(mp) || wantsSpatial(current(), false)) {
            if (spatialBridge.owns(mp) != wantsSpatial(current(), false)) switchEngine();
            return;
        }
        boolean isDsp = mp instanceof Mm8D;
        if (isDsp != needDsp()) switchEngine();
    }

    /** Đổi giữa trình phát thường và trình phát 8D, giữ nguyên bài và vị trí. */
    private void switchEngine() {
        if (!prepared) return; // Never release the decoder while the worker is preparing it.
        long pos = position();
        boolean was = playing;
        String path = current();
        if (mp != null) {
            try {
                mp.release();
            } catch (Exception ignored) {
            }
        }
        releaseEffects();
        mp = null;
        prepared = false;
        playing = false;
        if (path == null) return;
        if (MmOnlineExtractor.isOnlineUri(path) || spatialBridge.wants(path) || wantsSpatial(path, false)) {
            // Streaming, uncached tracks, and MusicSpatialPlayer must not prepare on the main thread.
            pendingSeekMs = pos;
            playIndex(index, was);
            return;
        }
        try {
            MediaPlayer m = player();
            if (spatialBridge.owns(m)) {
                pendingSeekMs = pos;
                playIndex(index, was);
                return;
            }
            if (path.startsWith("content:")) m.setDataSource(this, Uri.parse(path));
            else m.setDataSource(path);
            m.prepare();
            prepared = true;
            attachEffects();
            m.seekTo((int) pos);
            if (was) start(false);
            updateSession();
        } catch (Exception e) {
            MmInit.log(this, "Đổi trình phát 8D", MmInit.stack(e), false);
            say("Không dùng được tư thế nghe cho bài này");
            if (!dspBlocked) {
                dspBlocked = true;
                switchEngine();
            }
        }
    }

    /** Đưa mọi hiệu ứng âm thanh về mặc định. */
    boolean resetSound() {
        if (!spatialBridge.reset()) return false;
        Mm.prefs(this).edit().remove("boost").remove("eq_preset").remove("eq_custom")
                .remove("speed").remove("pitch").apply();
        updateSpatialConfig(new MmSpatialConfig());
        attachEffects();
        changed();
        return true;
    }

    private Runnable fadeJob;

    private void fadeTo(final float target, final long ms, final Runnable done) {
        if (fadeJob != null) h.removeCallbacks(fadeJob);
        final float from = vol;
        final long t0 = System.currentTimeMillis();
        fadeJob = new Runnable() {
            public void run() {
                float f = Math.min(1f, (System.currentTimeMillis() - t0) / (float) ms);
                setVol(from + (target - from) * f);
                if (f < 1f) h.postDelayed(this, 40);
                else {
                    fadeJob = null;
                    if (done != null) done.run();
                }
            }
        };
        h.post(fadeJob);
    }

    // =====================================================================
    //  HẸN GIỜ TẮT LINH HOẠT (KHÔNG DÙNG TICK 200ms) + CROSSFADE + LẮC GIA HẠN
    // =====================================================================

    private final Runnable crossfadeOutJob = new Runnable() {
        public void run() {
            int cfSec = queueCrossfade();
            if (!playing || cfSec <= 0 || queue.size() <= 1 || repeat == REPEAT_ONE || repeat == REPEAT_STOP) return;
            fadeTo(0f, cfSec * 500L, new Runnable() {
                public void run() {
                    if (playing) next(true);
                }
            });
        }
    };

    private void scheduleCrossfadeOut() {
        h.removeCallbacks(crossfadeOutJob);
        int cfSec = queueCrossfade();
        if (cfSec <= 0 || !playing || !prepared) return;
        long dur = duration(), pos = position();
        long lead = cfSec * 500L;
        if (dur > lead + 3000L && pos < dur - lead - 500L) {
            long delay = (long) ((dur - pos - lead));
            if (delay > 500L) h.postDelayed(crossfadeOutJob, delay);
        }
    }

    private final Runnable sleepAlarm = new Runnable() {
        public void run() {
            if (sleepAt <= 0L) return;
            long rem = sleepAt - System.currentTimeMillis();
            if (rem > 30500L) {
                h.postDelayed(this, rem - 30000L);
                return;
            }
            if (rem > 1000L && !sleepFadeStarted) {
                sleepFadeStarted = true;
                if (playing) {
                    fadeTo(0.05f, Math.min(30000L, rem), null);
                }
                h.postDelayed(this, rem);
                return;
            }
            sleepAt = 0L;
            sleepFadeStarted = false;
            unregisterShake();
            if (playbackRequested()) {
                releaseControls();
                abandonFocus();
                pausePlayback(false);
                relinquishMedia();
                setVol(1f);
                feedback("sleep_end", 60);
                say("Hết giờ hẹn, đã dừng phát");
            }
            changed();
        }
    };

    void sleepIn(int minutes) {
        sleepEndOfTrack = false;
        sleepTracksLeft = 0;
        sleepEndOfFolder = false;
        sleepFadeStarted = false;
        h.removeCallbacks(sleepAlarm);
        if (minutes <= 0) {
            sleepAt = 0L;
            unregisterShake();
            feedback("toggle_off", 30);
        } else {
            sleepAt = System.currentTimeMillis() + minutes * 60000L;
            long delay = Math.max(500L, minutes * 60000L - 30000L);
            h.postDelayed(sleepAlarm, delay);
            registerShakeIfEnabled();
            feedback("toggle_on", 40);
        }
        changed();
    }

    void extendSleep(int addMinutes) {
        if (sleepAt <= 0L) {
            sleepIn(addMinutes);
            return;
        }
        sleepAt += addMinutes * 60000L;
        sleepFadeStarted = false;
        if (playing) setVol(1f);
        h.removeCallbacks(sleepAlarm);
        long rem = sleepAt - System.currentTimeMillis();
        h.postDelayed(sleepAlarm, Math.max(500L, rem - 30000L));
        feedback("toggle_on", 50);
        say("Đã gia hạn hẹn giờ thêm " + addMinutes + " phút");
        changed();
    }

    void sleepAfterTrack() {
        sleepIn(0);
        sleepEndOfTrack = true;
        feedback("toggle_on", 40);
        changed();
    }

    void sleepAfterTracks(int n) {
        sleepIn(0);
        sleepTracksLeft = Math.max(1, n);
        feedback("toggle_on", 40);
        changed();
    }

    void sleepAfterFolder() {
        sleepIn(0);
        sleepEndOfFolder = true;
        feedback("toggle_on", 40);
        changed();
    }

    private final SensorEventListener shakeListener = new SensorEventListener() {
        public void onSensorChanged(SensorEvent e) {
            if (sleepAt <= 0L || !Mm.prefs(MusicService.this).getBoolean("shake_extend_sleep", true)) return;
            float x = e.values[0], y = e.values[1], z = e.values[2];
            double g = Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH;
            long now = System.currentTimeMillis();
            if (g > 2.4 && now - lastShakeAt > 4000L) {
                lastShakeAt = now;
                h.post(new Runnable() {
                    public void run() { extendSleep(10); }
                });
            }
        }
        public void onAccuracyChanged(Sensor s, int acc) {}
    };

    private void registerShakeIfEnabled() {
        if (shakeRegistered || !Mm.prefs(this).getBoolean("shake_extend_sleep", true)) return;
        try {
            sensorMgr = (SensorManager) getSystemService(SENSOR_SERVICE);
            Sensor acc = sensorMgr == null ? null : sensorMgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (acc != null) {
                sensorMgr.registerListener(shakeListener, acc, SensorManager.SENSOR_DELAY_UI);
                shakeRegistered = true;
            }
        } catch (Throwable ignored) {}
    }

    private void unregisterShake() {
        if (!shakeRegistered) return;
        shakeRegistered = false;
        try {
            if (sensorMgr != null) sensorMgr.unregisterListener(shakeListener);
        } catch (Throwable ignored) {}
    }

    void feedback(String soundEvent, long vibMs) {
        try {
            PluginHostBridge.playSound(this, soundEvent);
            if (vibMs > 0) PluginHostBridge.vibrateOneShot(this, vibMs, 110);
        } catch (Throwable ignored) {}
    }

    // =====================================================================
    //  NHỚ VỊ TRÍ NGHE DỞ
    // =====================================================================

    /** 0: tắt, 1: bài dài trên 10 phút, 2: mọi bài. */
    private int resumeMode() {
        return Mm.prefs(this).getInt("resume_mode", 1);
    }

    private void saveResume() {
        String cur = current();
        if (cur == null || !prepared) return;
        long pos = position(), dur = duration();
        int mode = resumeMode();
        if (mode == 0 || (mode == 1 && dur < 10 * 60000L)) return;
        try {
            JSONObject o = new JSONObject(Mm.prefs(this).getString("resume", "{}"));
            if (pos > 15000 && pos < dur - 15000) o.put(cur, pos);
            else o.remove(cur);
            Mm.prefs(this).edit().putString("resume", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private long resumeOf(String path, long dur) {
        int mode = resumeMode();
        if (mode == 0 || (mode == 1 && dur < 10 * 60000L)) return 0;
        try {
            long saved = new JSONObject(Mm.prefs(this).getString("resume", "{}")).optLong(path, 0);
            return MmPlaybackGuard.validResumePosition(saved, dur);
        } catch (Exception e) {
            return 0;
        }
    }

    long savedResumeOf(String path) {
        if (path == null || path.isEmpty()) return 0L;
        try {
            return new JSONObject(Mm.prefs(this).getString("resume", "{}")).optLong(path, 0L);
        } catch (Exception e) {
            return 0L;
        }
    }

    void clearResume(String path) {
        try {
            JSONObject o = new JSONObject(Mm.prefs(this).getString("resume", "{}"));
            if (o.has(path)) {
                o.remove(path);
                Mm.prefs(this).edit().putString("resume", o.toString()).apply();
            }
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  LƯU HÀNG ĐỢI (mở lại ứng dụng vẫn nghe tiếp được)
    // =====================================================================

    void saveQueue() {
        Mm.saveStringList(this, "queue", queue);
        Mm.prefs(this).edit().putInt("queue_index", index).putString("queue_name", queueName)
                .putBoolean("queue_folder", folderQueue).putLong("queue_pos", position()).apply();
    }

    private void restoreQueue() {
        List<String> q = Mm.stringList(this, "queue");
        if (q.isEmpty()) return;
        android.content.SharedPreferences p = Mm.prefs(this);
        int i = p.getInt("queue_index", 0);
        // Bỏ các bài đã bị xoá khỏi máy, để mở ứng dụng không bị treo vì cố mở tệp không còn
        String cur = i >= 0 && i < q.size() ? q.get(i) : null;
        for (String s : q) if (exists(s)) queue.add(s);
        if (queue.isEmpty()) {
            saveQueue();
            return;
        }
        queueName = p.getString("queue_name", "");
        folderQueue = p.getBoolean("queue_folder", false);
        boolean curGone = cur != null && !exists(cur);
        i = cur != null && !curGone ? queue.indexOf(cur) : Math.min(Math.max(i, 0), queue.size() - 1);
        if (i < 0 || i >= queue.size()) i = 0;
        boolean ann = p.getBoolean("announce", true);
        long pos = curGone ? 0 : p.getLong("queue_pos", 0);
        p.edit().putBoolean("announce", false).apply();
        try {
            playIndex(i, false);
        } finally {
            p.edit().putBoolean("announce", ann).apply();
        }
        if (pos > 0) {
            if (!prepared && !roomSpeakerWait.active() && MmOnlineExtractor.isYouTubeUri(current())
                    && localSpatialSource(current()) == null) cancelledSeekMs = pos;
            else seekTo(pos);
        }
        if (curGone || queue.size() != q.size()) saveQueue();
    }

    /** Tệp còn trong máy không (đường dẫn content: thì coi như còn). */
    private static boolean exists(String path) {
        return path != null && (path.startsWith("content:") || MmOnlineExtractor.isOnlineUri(path) || new java.io.File(path).exists());
    }

    // =====================================================================
    //  TIÊU ĐIỂM ÂM THANH, RÚT TAI NGHE
    // =====================================================================

    private boolean playbackControlsActive() {
        return playing || preparingPlayback;
    }

    private boolean advertisesSystemControls() {
        return mediaOwnership.advertises(MmPlaybackGuard.ownsMediaSession(current()), playbackControlsActive());
    }

    private boolean allowSystemControls() {
        if (host == null || inst != this || !ReaderAccess.enabled(host)) return false;
        if (preparingPlayback && !haveFocus && hasCompetingAudio()) return false;
        boolean competing = !playbackControlsActive() && hasCompetingAudio();
        if (mediaOwnership.releaseIfCompeting(competing)) relinquishMedia();
        return mediaOwnership.permitsGeneric(MmPlaybackGuard.ownsMediaSession(current()),
                playbackControlsActive(), competing);
    }

    private boolean hasCompetingAudio() {
        if (am == null) return false;
        try {
            if (!am.isMusicActive()) return false;
        } catch (RuntimeException unavailable) {
            return false;
        }
        try {
            return mp == null || !mp.isPlaying();
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    @android.annotation.TargetApi(26)
    private final class AudioPlaybackMonitor extends AudioManager.AudioPlaybackCallback {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            if (host != null && preparingPlayback && !haveFocus
                    && mediaOwnership.newCompetitionDuringPreparation(hasCompetingAudio())) {
                if (MmOnlineExtractor.isYouTubeUri(current()))
                    MmInit.info(MusicService.this, "YouTube Music", "audio in use during preparation");
                releaseControls();
                pausePlayback(false);
                relinquishMedia();
                return;
            }
            yieldIfCompetingAudio();
        }
    }

    private void yieldIfCompetingAudio() {
        if (host == null || inst != this || playbackControlsActive()) return;
        if (mediaOwnership.releaseIfCompeting(hasCompetingAudio())) relinquishMedia();
    }

    private void cancelDeferredControls() {
        mediaOwnership.cancelResume();
        if (focusResume != null) h.removeCallbacks(focusResume);
        focusResume = null;
        if (headsetResume != null) h.removeCallbacks(headsetResume);
        headsetResume = null;
        h.removeCallbacks(headsetRun);
        headsetClicks = 0;
        headsetEpoch = 0L;
    }

    private void releaseControls() {
        mediaOwnership.releaseMediaControls();
        cancelNotificationButtons();
        cancelDeferredControls();
    }

    private void cancelNotificationButtons() {
        for (int i = 0; i < mediaNotificationButtons.length; i++) {
            if (mediaNotificationButtons[i] != null) mediaNotificationButtons[i].cancel();
            mediaNotificationButtons[i] = null;
        }
    }

    private void renewNotificationButtons() {
        cancelNotificationButtons();
        mediaOwnership.renewNotification(
                java.util.concurrent.ThreadLocalRandom.current().nextLong(1L, Long.MAX_VALUE));
    }

    private void cancelLegacyMusicNotificationButtons() {
        String[] actions = {ACT_PREV, ACT_TOGGLE, ACT_NEXT, ACT_STOP};
        String[] components = {MusicHost.serviceIntent(this).getComponent().getClassName(), MusicHost.PROXY_SERVICE};
        for (String component : components) {
            for (int index = 0; index < actions.length; index++) {
                Intent old = MusicHost.serviceIntent(this).setClassName(getPackageName(), component)
                        .setAction(actions[index]);
                int flags = PendingIntent.FLAG_NO_CREATE | immutable();
                try {
                    PendingIntent stored = Build.VERSION.SDK_INT >= 26 && index != 3
                            ? PendingIntent.getForegroundService(this, 17010 + index, old, flags)
                            : PendingIntent.getService(this, 17010 + index, old, flags);
                    if (stored != null) stored.cancel();
                } catch (RuntimeException unavailable) {
                }
            }
        }
    }

    private void clearMusicNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(MusicHost.NOTE_MUSIC);
        } catch (RuntimeException unavailable) {
        }
    }

    private void relinquishMedia() {
        releaseControls();
        abandonFocus();
        if (host != null && !playbackControlsActive()) host.stopForeground(true);
        updateSession(false);
        clearMusicNotification();
    }

    private boolean beginPlaybackFocus() {
        if (!haveFocus && Build.VERSION.SDK_INT >= 35 && !foreground()) return false;
        return requestFocus();
    }

    private boolean requestFocus() {
        if (haveFocus) return true;
        if (am == null) return false;
        abandonFocus();
        int ticket = mediaOwnership.newFocusRequest();
        focusListener = change -> {
            if (Looper.myLooper() == h.getLooper()) onMusicFocusChange(ticket, change);
            else h.post(() -> onMusicFocusChange(ticket, change));
        };
        try {
            int result;
            if (Build.VERSION.SDK_INT >= 26) {
                Mm.Track track = Mm.track(current());
                boolean longSpeech = Math.max(duration(), track == null ? 0L : track.duration) >= 600_000L;
                AudioAttributes attr = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(longSpeech ? AudioAttributes.CONTENT_TYPE_SPEECH : AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build();
                focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attr)
                        .setAcceptsDelayedFocusGain(false)
                        .setWillPauseWhenDucked(longSpeech)
                        .setOnAudioFocusChangeListener(focusListener, h)
                        .build();
                result = am.requestAudioFocus(focusReq);
            } else {
                result = am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
            haveFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (haveFocus) return true;
        } catch (RuntimeException unavailable) {
        }
        abandonFocus();
        return false;
    }

    private void abandonFocus() {
        cancelDeferredControls();
        mediaOwnership.abandonFocus();
        AudioFocusRequest oldRequest = focusReq;
        AudioManager.OnAudioFocusChangeListener oldListener = focusListener;
        focusReq = null;
        focusListener = null;
        haveFocus = ducked = false;
        if (am == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && oldRequest != null) am.abandonAudioFocusRequest(oldRequest);
            else if (oldListener != null) am.abandonAudioFocus(oldListener);
        } catch (RuntimeException ignored) {
        }
    }

    private void onMusicFocusChange(int ticket, int change) {
        if (!mediaOwnership.matches(ticket) || host == null || inst != this || roomSpeakerWait.active()) return;
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            releaseControls();
            abandonFocus();
            pausePlayback(false);
            relinquishMedia();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            boolean resume = playbackControlsActive() && Mm.prefs(this).getBoolean("resume_after_call", true);
            releaseControls();
            haveFocus = ducked = false;
            mediaOwnership.transientLoss(resume);
            pausePlayback(false);
            clearMusicNotification();
            if (!resume) abandonFocus();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            ducked = true;
            setVol(vol);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            haveFocus = true;
            if (ducked) {
                ducked = false;
                setVol(vol);
            }
            if (!mediaOwnership.takeResume(ticket)) return;
            final int generation = playGen;
            focusResume = () -> {
                focusResume = null;
                if (host == null || !ReaderAccess.enabled(host) || playbackRequested()
                        || roomSpeakerWait.active()) return;
                if (!mediaOwnership.canRunQueuedFocusResume(ticket, generation, playGen, hasCompetingAudio())
                        || !Mm.prefs(this).getBoolean("resume_after_call", true)) {
                    if (mediaOwnership.matches(ticket) && generation == playGen) abandonFocus();
                    return;
                }
                start(true);
            };
            h.postDelayed(focusResume, 800L);
        }
    }

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            String act = i == null ? null : i.getAction();
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(act)) {
                if (playbackRequested() && Mm.prefs(c).getBoolean("pause_unplug", true)) {
                    pause();
                    say("Đã rút tai nghe, tạm dừng");
                }
            } else if (Intent.ACTION_HEADSET_PLUG.equals(act)) {
                if (!isInitialStickyBroadcast() && i.getIntExtra("state", 0) == 1
                        && canResumeOnHeadset(c)) start(true);
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(act) && canResumeOnHeadset(c)) {
                if (headsetResume != null) h.removeCallbacks(headsetResume);
                final int resumeGeneration = playGen;
                headsetResume = () -> {
                    headsetResume = null;
                    if (resumeGeneration == playGen && canResumeOnHeadset(c)) start(true);
                };
                h.postDelayed(headsetResume, 1200L);
            }
        }
    };

    // =====================================================================
    //  HIỆU ỨNG: TĂNG ÂM LƯỢNG (GỘP VÀO PRE-GAIN TRƯỚC SOFT-KNEE LIMITER KHI BẬT DSP)
    // =====================================================================

    private boolean canResumeOnHeadset(Context context) {
        return !playbackRequested() && !roomSpeakerWait.active()
                && Mm.prefs(context).getBoolean("auto_play_headset", false) && allowSystemControls();
    }

    public static final int[] BOOST_MB = {0, 300, 600, 900, 1200};
    public static final float[] BOOST_DB = {0f, 3f, 6f, 9f, 12f};
    public static final String[] BOOST_NAMES = {"Tắt", "Nhẹ (+3 dB)", "Vừa (+6 dB)", "Mạnh (+9 dB)", "Rất mạnh (+12 dB)"};

    private void syncBoostToSpatial() {
        int lv = Math.max(0, Math.min(Mm.prefs(this).getInt("boost", 0), BOOST_DB.length - 1));
        if (spatialConfig != null) spatialConfig.preGainDb = BOOST_DB[lv];
    }

    private void attachEffects() {
        syncBoostToSpatial();
        if (mp == null || spatialBridge.owns(mp)) return;
        if (mp instanceof Mm8D) {
            ((Mm8D) mp).setProConfig(spatialConfig);
            try { if (loud != null) loud.setEnabled(false); } catch (Throwable ignored) {}
            return;
        }
        try {
            int sid = mp.getAudioSessionId();
            if (Build.VERSION.SDK_INT >= 19 && loud == null) loud = new LoudnessEnhancer(sid);
            if (loud != null) {
                int lv = Mm.prefs(this).getInt("boost", 0);
                loud.setTargetGain(BOOST_MB[Math.max(0, Math.min(lv, BOOST_MB.length - 1))]);
                loud.setEnabled(lv > 0);
            }
        } catch (Throwable ignored) {
            loud = null;
        }
    }

    void applyEffects() {
        syncBoostToSpatial();
        Mm8D.applyProConfig(spatialConfig);
        checkEngine();
        attachEffects();
    }

    private void releaseEffects() {
        try { if (loud != null) loud.release(); } catch (Throwable ignored) {}
        loud = null;
    }

    // =====================================================================
    //  ĐƯỜNG RA ÂM THANH
    // =====================================================================

    boolean setOutput(AudioDeviceInfo d) {
        if (Build.VERSION.SDK_INT < 23) return false;
        try {
            boolean ok = player().setPreferredDevice(d);
            if (ok && playing && mp.isPlaying() && !spatialBridge.owns(mp)) {
                mp.pause();
                mp.start();
            }
            return ok;
        } catch (Throwable e) {
            return false;
        }
    }

    // =====================================================================
    //  ĐIỀU KHIỂN TỪ TAI NGHE, BLUETOOTH, MÀN HÌNH KHOÁ
    // =====================================================================

    private int headsetClicks = 0;
    private long headsetEpoch;
    private final Runnable headsetRun = new Runnable() {
        public void run() {
            int n = headsetClicks;
            long epoch = headsetEpoch;
            headsetClicks = 0;
            headsetEpoch = 0L;
            if (!mediaOwnership.canRunQueuedHeadset(epoch, allowSystemControls())) return;
            int hm = Mm.prefs(MusicService.this).getInt("headset_mode", 0);
            if (n == 1) {
                toggle();
            } else if (n == 2) {
                if (hm == 1) quickBookmark();
                else next(false);
            } else if (n >= 3) {
                if (hm == 1) announceNowPlaying();
                else prev();
            }
        }
    };

    void quickBookmark() {
        String cur = current();
        if (cur == null) {
            say("Chưa có bài nào đang phát");
            return;
        }
        long pos = position();
        String label = "Dấu trang " + Mm.clock(pos);
        if (MmMarks.save(Mm.prefs(this), cur, null, pos, label)) {
            feedback("bookmark", 50);
            say("Đã đánh dấu tại " + Mm.spoken(pos));
        } else {
            say("Đã đạt tối đa " + MmMarks.LIMIT + " dấu trang");
        }
    }

    void jumpBookmark(int dir) {
        String cur = current();
        if (cur == null) {
            say("Chưa có bài nào đang phát");
            return;
        }
        List<MmMarks.Mark> marks = MmMarks.list(Mm.prefs(this), cur);
        if (marks.isEmpty()) {
            say("Bài này chưa có dấu trang nào");
            return;
        }
        long pos = position();
        MmMarks.Mark chosen = null;
        if (dir > 0) {
            for (MmMarks.Mark m : marks) { if (m.positionMs > pos + 1500L) { chosen = m; break; } }
            if (chosen == null) chosen = marks.get(0);
        } else {
            for (int i = marks.size() - 1; i >= 0; i--) { if (marks.get(i).positionMs < pos - 1500L) { chosen = marks.get(i); break; } }
            if (chosen == null) chosen = marks.get(marks.size() - 1);
        }
        seekTo(chosen.positionMs);
        feedback("bookmark", 35);
        say("Dấu trang " + chosen.title + ", " + Mm.spoken(chosen.positionMs));
    }

    void announceNowPlaying() {
        String cur = current();
        if (cur == null) {
            say("Hiện chưa có bài hát nào đang phát");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(playing ? "Đang phát: " : "Đang tạm dừng: ");
        sb.append(title.length() > 0 ? title : Mm.nameOf(cur));
        if (artist.length() > 0) sb.append(", ").append(artist);
        long dur = duration();
        if (dur > 0) sb.append(". ").append(Mm.spoken(position())).append(" trên ").append(Mm.spoken(dur));
        if (sleepAt > System.currentTimeMillis()) {
            long mins = Math.max(1, (sleepAt - System.currentTimeMillis() + 59999) / 60000);
            sb.append(". Hẹn tắt sau ").append(mins).append(" phút");
        } else if (sleepTracksLeft > 0) {
            sb.append(". Tắt sau ").append(sleepTracksLeft).append(" bài nữa");
        } else if (sleepEndOfTrack) {
            sb.append(". Sẽ tắt khi hết bài này");
        } else if (sleepEndOfFolder) {
            sb.append(". Sẽ tắt khi hết thư mục");
        }
        say(sb.toString());
    }

    private void setupSession() {
        if (Build.VERSION.SDK_INT < 21) return;
        session = new MediaSession(this, "MeridianMusic");
        session.setMediaButtonReceiver(null);
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                if (allowSystemControls() && !playbackRequested()) start(true);
            }

            @Override
            public void onPause() { if (allowSystemControls()) pause(); }

            @Override
            public void onStop() {
                if (!allowSystemControls()) return;
                releaseControls();
                abandonFocus();
                pausePlayback(false);
                relinquishMedia();
            }

            @Override
            public void onSkipToNext() { if (allowSystemControls()) next(false); }

            @Override
            public void onSkipToPrevious() { if (allowSystemControls()) prev(); }

            @Override
            public void onFastForward() { if (allowSystemControls()) seekBy(seekStep()); }

            @Override
            public void onRewind() { if (allowSystemControls()) seekBy(-seekStep()); }

            @Override
            public void onSeekTo(long pos) { if (allowSystemControls()) seekTo(pos); }

            @Override
            public boolean onMediaButtonEvent(Intent i) {
                if (i == null || !allowSystemControls()) return false;
                KeyEvent k = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (k != null && (k.getKeyCode() == KeyEvent.KEYCODE_HEADSETHOOK
                        || k.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
                    // Nút tai nghe: 1 lần phát/dừng, 2 lần bài tiếp, 3 lần bài trước
                    if (k.getAction() == KeyEvent.ACTION_DOWN && k.getRepeatCount() == 0) {
                        long epoch = mediaOwnership.notificationEpoch();
                        if (headsetEpoch != epoch) headsetClicks = 0;
                        headsetEpoch = epoch;
                        headsetClicks++;
                        h.removeCallbacks(headsetRun);
                        h.postDelayed(headsetRun, 400);
                    }
                    return true;
                }
                return super.onMediaButtonEvent(i);
            }
        });
        Intent open = MusicHost.activityIntent(this);
        session.setSessionActivity(PendingIntent.getActivity(this, 17000, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable()));
    }

    long seekStep() {
        return Mm.prefs(this).getInt("seek_step", 10) * 1000L;
    }

    private void updateSession() { updateSession(true); }

    private void updateSession(boolean postNotification) {
        if (session == null) return;
        try {
            if (!advertisesSystemControls()) {
                session.setPlaybackState(new PlaybackState.Builder()
                        .setState(PlaybackState.STATE_NONE, 0L, 0f)
                        .setActions(0L)
                        .build());
                session.setActive(false);
                return;
            }
            long acts = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO
                    | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP;
            session.setPlaybackState(new PlaybackState.Builder().setActions(acts)
                    .setState(playing ? PlaybackState.STATE_PLAYING : preparingPlayback
                                    ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PAUSED,
                            preparingPlayback ? Math.max(0L, preparingSeekMs) : position(), playing ? 1f : 0f)
                    .build());
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, queueName)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, duration());
            if (coverArt != null) mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, coverArt);
            session.setMetadata(mb.build());
            session.setActive(true);
        } catch (Exception ignored) {
        }
        if (postNotification) notifyBar();
    }

    // =====================================================================
    //  THÔNG BÁO ĐIỀU KHIỂN
    // =====================================================================

    private static int immutable() {
        return Build.VERSION.SDK_INT >= 23 ? 0x04000000 : 0;
    }

    private PendingIntent cmd(String action, int code) {
        int index = code - 10;
        if (mediaNotificationButtons[index] != null) return mediaNotificationButtons[index];
        Intent i = MusicHost.serviceIntent(this).setAction(action);
        long epoch = mediaOwnership.notificationEpoch();
        if (taggedNotifications && epoch > 0L) {
            i.setData(Uri.parse("meridian-music-control://session/" + epoch));
            i.putExtra(EXTRA_NOTIFICATION_EPOCH, epoch);
        }
        if (Build.VERSION.SDK_INT >= 26 && !ACT_STOP.equals(action)) {
            i.putExtra(EXTRA_FOREGROUND, true);
            mediaNotificationButtons[index] = PendingIntent.getForegroundService(this, 17000 + code, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | immutable());
        } else {
            mediaNotificationButtons[index] = PendingIntent.getService(this, 17000 + code, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | immutable());
        }
        return mediaNotificationButtons[index];
    }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(MusicHost.CHANNEL_ID, "Đang phát nhạc", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, MusicHost.CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        Intent open = MusicHost.activityIntent(this);
        // The host can have an icon only on its launcher activity. An icon of zero
        // lets Android reject the foreground notification and kill the shared process.
        b.setSmallIcon(MmPlaybackGuard.smallIcon(getApplicationInfo().icon));
        if (coverArt != null) b.setLargeIcon(coverArt);
        b
                .setContentTitle(title.length() > 0 ? title : "Meridian Music")
                .setContentText(artist.length() > 0 ? artist : queueName)
                .setContentIntent(PendingIntent.getActivity(this, 17001, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable()))
                .setOngoing(playbackRequested())
                .setShowWhen(false);
        boolean interactive = mediaOwnership.notificationEpoch() > 0L;
        if (interactive) {
            b.setDeleteIntent(cmd(ACT_STOP, 13))
                    .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Bài trước", cmd(ACT_PREV, 10)).build())
                    .addAction(new Notification.Action.Builder(playbackRequested() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                            playbackAction(), cmd(ACT_TOGGLE, 11)).build())
                    .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Bài tiếp", cmd(ACT_NEXT, 12)).build());
        }
        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
            if (interactive) {
                Notification.MediaStyle st = new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2);
                if (session != null && advertisesSystemControls()) st.setMediaSession(session.getSessionToken());
                b.setStyle(st);
            }
        }
        return b.build();
    }

    private boolean foreground() {
        if (host == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                host.startForeground(MusicHost.NOTE_MUSIC, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                host.startForeground(MusicHost.NOTE_MUSIC, buildNotification());
            }
            return true;
        } catch (Exception e) {
            MmInit.log(this, "Chạy nền", MmInit.stack(e), false);
            return false;
        }
    }

    private void notifyBar() {
        if (!advertisesSystemControls()) return;
        try {
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(MusicHost.NOTE_MUSIC, buildNotification());
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  BÁO GIAO DIỆN
    // =====================================================================

    /** Tải bài trực tuyến đang phát (YouTube / SoundCloud) về thư mục Music/Meridian Online/. */
    void downloadCurrentOnlineTrack() {
        final String cur = current();
        if (!MmOnlineExtractor.isOnlineUri(cur)) {
            say("Bài đang phát đã nằm sẵn trên máy");
            return;
        }
        downloadOnlineTrack(cur);
    }

    void downloadOnlineTrack(final String onlineUri) {
        if (!MmOnlineExtractor.isOnlineUri(onlineUri)) return;
        say("Đang tải bài về thư mục Nhạc...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    final java.io.File saved = MmOnlineCache.saveToOfflineMusic(MusicService.this, onlineUri);
                    h.post(new Runnable() {
                        public void run() {
                            say("Đã tải xong " + saved.getName() + " vào thư mục Music/Meridian Online");
                            availableSpatialCache(onlineUri);
                        }
                    });
                } catch (final Exception e) {
                    h.post(new Runnable() {
                        public void run() {
                            say("Chưa tải được bài: " + (e.getMessage() != null ? e.getMessage() : "lỗi mạng"));
                        }
                    });
                }
            }
        }, "MmOnlineDownload").start();
    }

    /** Lấy nhịp độ BPM đã lưu bộ đệm của bài đang phát (0 nếu chưa phân tích). */
    float getCurrentTrackBpm() {
        String cur = current();
        return cur != null ? MmBpmAnalyzer.getCachedBpm(this, cur) : 0f;
    }

    void autoMixQueueByBpm(final Runnable onDone) {
        if (index < 0 || index >= queue.size() - 1) {
            say("Cần ít nhất hai bài chưa nghe để xếp theo nhịp");
            if (onDone != null) h.post(onDone);
            return;
        }
        final List<String> snapshot = new ArrayList<>(queue);
        final int selected = index;
        final int generation = playGen;
        final int request = ++beatMixRequest;
        say("Đang phân tích nhịp độ các bài trong máy");
        new Thread(() -> {
            final java.util.Map<String, Float> bpm = new java.util.HashMap<>();
            int measured = 0;
            for (String path : snapshot.subList(selected, snapshot.size())) {
                if (request != beatMixRequest || generation != playGen) break;
                if (MmOnlineExtractor.isOnlineUri(path)) continue;
                Float value = bpm.get(path);
                if (value == null) {
                    value = MmBpmAnalyzer.analyzeFileCached(MusicService.this, path);
                    bpm.put(path, value);
                }
                if (value > 0f) measured++;
            }
            final int available = measured;
            final List<String> mixed = MmBpmAnalyzer.buildRemainingMix(snapshot, selected, bpm);
            h.post(() -> {
                if (request != beatMixRequest) return;
                if (!MmBpmAnalyzer.sameQueueForMix(snapshot, selected, generation, queue, index, playGen)) {
                    say("Hàng đợi đã thay đổi, không áp dụng trộn theo nhịp");
                } else if (available < 2) {
                    say("Chưa đo được nhịp của ít nhất hai bài trong máy");
                } else {
                    queue.clear();
                    queue.addAll(mixed);
                    beatMixOrder = mixed;
                    beatMixBpm = bpm;
                    beatMixBaseCrossfade = Mm.prefs(MusicService.this).getInt("crossfade_sec", 0);
                    saveQueue();
                    scheduleCrossfadeOut();
                    prepareGaplessNext();
                    changed();
                    say("Đã xếp các bài tiếp theo theo nhịp");
                }
                if (onDone != null) onDone.run();
            });
        }, "MmBpmAutoMix").start();
    }

    private final Runnable lrcSyncJob = new Runnable() {
        public void run() {
            broadcastPlaybackState();
            if (playing && prepared) {
                h.postDelayed(this, 500L);
            }
        }
    };

    private void scheduleLrcSync() {
        h.removeCallbacks(lrcSyncJob);
        broadcastPlaybackState();
        if (playing && prepared) {
            h.postDelayed(lrcSyncJob, 500L);
        }
    }

    private void broadcastPlaybackState() {
        try {
            Intent it = new Intent(ACTION_PLAYBACK_STATE);
            it.setPackage(getPackageName());
            String cur = current();
            it.putExtra("path", cur != null ? cur : "");
            it.putExtra("position_ms", position());
            it.putExtra("duration_ms", duration());
            it.putExtra("playing", playing && prepared);
            it.putExtra("speed", 1f);
            sendBroadcast(it);
        } catch (Exception ignored) {
        }
    }

    private void changed() {
        snapshot();
        Listener l = listener;
        if (l != null) l.onState();
        scheduleLrcSync();
    }

    /** Lời báo: gửi cho giao diện nếu đang mở, không thì gửi thẳng cho trình đọc màn hình. */
    void say(String text) {
        if (text == null || text.isEmpty()) return;
        if (PluginHostBridge.speak(this, text, true)) return;
        Listener l = listener;
        if (l != null) {
            l.onSay(text);
            return;
        }
        try {
            AccessibilityManager a = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            if (a == null || !a.isEnabled()) return;
            AccessibilityEvent e = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT);
            e.setPackageName(getPackageName());
            e.setClassName(getClass().getName());
            e.getText().add(text);
            a.sendAccessibilityEvent(e);
        } catch (Exception ignored) {
        }
    }
}
