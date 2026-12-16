package com.apk.radio;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.ExcludedRadioChannels;
import com.apk.radio.core.LicensedSportsCatalog;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Owns the listening player, background detached recordings, scheduled recordings,
 * persistent sleep timer, AudioFocus auto-pause/resume, and network-switch auto-reconnect.
 */
final class RadioEngine implements RadioSession.Owner {
    static final String PREF_SESSION_ACTIVE = "radio_session_active";
    private static RadioEngine instance;

    static synchronized RadioEngine get(Context c) {
        if (instance == null) instance = new RadioEngine(c.getApplicationContext());
        return instance;
    }

    static synchronized RadioEngine peek() { return instance; }

    final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private RadioSession listening;
    private final Map<String, RadioSession> planned = new LinkedHashMap<>();
    private final Map<RadioSession, RecordPlans.Plan> planOf = new LinkedHashMap<>();
    private final List<RadioSession> bgRecordings = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private int saving;

    // Sleep timer (lives in persistent RadioEngine / RadioService, survives Activity close & screen off)
    private long sleepEndAtMillis = 0L;
    private Runnable sleepRunnable;

    // Wake-up smooth volume fade-in
    private Runnable fadeRunnable;

    // AudioFocus (auto-pause during calls / Meridian Dictation / Assistant)
    private final AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private final RadioPlaybackPolicy.Ownership transport = new RadioPlaybackPolicy.Ownership();
    private final RadioPlaybackPolicy.ForegroundRequest pendingPlayback =
            new RadioPlaybackPolicy.ForegroundRequest();
    private AudioManager.OnAudioFocusChangeListener focusListener;
    private int focusRequestId;
    private boolean pausedByFocusLoss = false;
    private boolean duckedByFocus = false;

    // Network switch auto-reconnect (Wi-Fi <-> 4G/5G)
    private final ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkRegistered = false;
    private Network lastNetwork;
    private Runnable reconnectRunnable;

    // Current programme title metadata for MediaSession / lock screen
    volatile String currentProgrammeLabel = "";

    private void onFocusChanged(int request, int focusChange) {
        if (request != focusRequestId || focusListener == null || !hasListening()) return;
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                transport.interrupt();
                if (!listening.isPaused()) {
                    pausedByFocusLoss = true;
                    listening.pause();
                }
                changed(listening);
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                duckedByFocus = true;
                listening.setVolume(Math.max(0.15f, getTargetVolume() * 0.25f));
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                abandonAudioFocus();
                if (listening.recording()) detachListeningRecordingToBackground();
                else {
                    if (!listening.isPaused()) listening.pause();
                    changed(listening);
                }
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                transport.grant();
                if (duckedByFocus) {
                    duckedByFocus = false;
                    listening.setVolume(getTargetVolume());
                }
                if (pausedByFocusLoss && listening.isPaused()) listening.resume();
                pausedByFocusLoss = false;
                changed(listening);
                break;
            default:
                break;
        }
    }

    private RadioEngine(Context app) {
        this.app = app;
        RadioDiagnostics.init(app);
        prefs = app.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE);
        audioManager = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        connectivityManager = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    void addListener(Runnable r) { listeners.add(r); }
    void removeListener(Runnable r) { listeners.remove(r); }

    float getTargetVolume() {
        return 1.0f;
    }

    void setTargetVolume(float vol) {
        float clamped = Math.max(0.05f, Math.min(1f, vol));
        prefs.edit().putFloat("app_volume", clamped).apply();
        cancelFadeIn();
        if (listening != null && !duckedByFocus) {
            listening.setVolume(clamped);
        }
    }

    RadioSession listening() {
        if (listening == null) {
            listening = new RadioSession(app, false, this);
            listening.setVolume(getTargetVolume());
        }
        return listening;
    }

    boolean hasListening() { return listening != null && !listening.stopped; }

    int backgroundRecordingCount() { return bgRecordings.size(); }

    List<RadioSession> backgroundRecordings() { return new ArrayList<>(bgRecordings); }

    // ---------- AudioFocus & NetworkCallback ----------

    private boolean requestAudioFocus() {
        if (transport.ready()) return true;
        if (audioManager == null) return false;
        abandonAudioFocus();
        int request = ++focusRequestId;
        AudioManager.OnAudioFocusChangeListener listener =
                change -> runOnMain(() -> onFocusChanged(request, change));
        focusListener = listener;
        int result;
        if (Build.VERSION.SDK_INT >= 26) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(listener, main)
                    .build();
            result = audioManager.requestAudioFocus(audioFocusRequest);
        } else {
            result = audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN);
        }
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) transport.grant();
        else abandonAudioFocus();
        return transport.ready();
    }

    private void abandonAudioFocus() {
        transport.revoke();
        focusRequestId++;
        pausedByFocusLoss = false;
        duckedByFocus = false;
        AudioManager.OnAudioFocusChangeListener previous = focusListener;
        AudioFocusRequest request = audioFocusRequest;
        focusListener = null;
        audioFocusRequest = null;
        if (audioManager == null || previous == null) return;
        if (Build.VERSION.SDK_INT >= 26 && request != null) {
            audioManager.abandonAudioFocusRequest(request);
        } else {
            audioManager.abandonAudioFocus(previous);
        }
    }

    long transportGeneration() {
        return transport.generation();
    }

    boolean isCurrentTransport(long generation) {
        return acceptsTransport() && transport.matches(generation);
    }

    boolean acceptsTransport() {
        return hasListening() && !listening.ended && !listening.failedAll && transport.ready();
    }

    private void ensureNetworkCallback() {
        if (networkRegistered || connectivityManager == null || Build.VERSION.SDK_INT < 24) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                main.post(() -> {
                    boolean switched = lastNetwork != null && !lastNetwork.equals(network);
                    lastNetwork = network;
                    if (!switched) return;
                    RadioDiagnostics.log("Network", "Network switched (Wi-Fi/Mobile)");
                    if (reconnectRunnable != null) main.removeCallbacks(reconnectRunnable);
                    reconnectRunnable = () -> {
                        if (listening != null && !listening.stopped && !listening.isPaused()
                                && transport.ready() && (!listening.ready || listening.buffering || listening.failedAll)) {
                            listening.reconnectCurrent();
                        }
                        for (RadioSession bg : new ArrayList<>(bgRecordings)) {
                            if (!bg.stopped && (!bg.ready || bg.buffering || bg.failedAll)) {
                                bg.reconnectCurrent();
                            }
                        }
                        for (RadioSession pl : new ArrayList<>(planned.values())) {
                            if (!pl.stopped && (!pl.ready || pl.buffering || pl.failedAll)) {
                                pl.reconnectCurrent();
                            }
                        }
                    };
                    main.postDelayed(reconnectRunnable, 1200);
                });
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
            networkRegistered = true;
        } catch (Throwable ignored) {}
    }

    private void releaseNetworkCallback() {
        if (!networkRegistered || connectivityManager == null || networkCallback == null) return;
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        } catch (Throwable ignored) {}
        networkRegistered = false;
        networkCallback = null;
        lastNetwork = null;
    }

    // ---------- listening ----------

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            main.post(r);
        }
    }

    private void whenPlaybackForeground(Runnable play) {
        if (RadioService.running != null) {
            pendingPlayback.clear();
            play.run();
            return;
        }
        long request = pendingPlayback.request(play);
        android.os.Bundle extras = new android.os.Bundle();
        extras.putLong(RadioService.EXTRA_PLAYBACK_REQUEST, request);
        RadioHost.startService(app, RadioService.ACTION_SHOW, extras);
        main.postDelayed(() -> pendingPlayback.take(request), 5000);
    }

    void serviceForeground(long request) {
        Runnable pending = pendingPlayback.take(request);
        if (pending != null && ReaderAccess.enabled(app)) pending.run();
    }

    /** Starts a channel; the source that worked last time goes first, the others follow as backups. */
    void play(ChannelCatalog.Channel channel, int sourceIndex) {
        if (channel == null || channel.sources.isEmpty() || ExcludedRadioChannels.contains(channel)) return;
        runOnMain(() -> {
            if (!ReaderAccess.enabled(app)) return;
            whenPlaybackForeground(() -> {
                if (!requestAudioFocus()) return;
                cancelFadeIn();
                ensureNetworkCallback();
                transport.selectionChanged();
                pausedByFocusLoss = false;
                duckedByFocus = false;
                RadioSession s = listening();
                s.setVolume(getTargetVolume());
                s.play(channel, sourceIndex);
                updateActiveFlag();
            });
        });
    }

    void switchListeningSource(int sourceIndex) {
        runOnMain(() -> {
            if (!ReaderAccess.enabled(app)) return;
            RadioSession selected = listening;
            if (hasListening() && selected.channel != null) {
                whenPlaybackForeground(() -> {
                    if (selected != listening || selected.stopped || !requestAudioFocus()) return;
                    transport.selectionChanged();
                    selected.switchTo(sourceIndex);
                });
            }
        });
    }

    void seekListeningBy(long deltaMs) {
        runOnMain(() -> {
            if (listening != null && !listening.stopped && listening.isReplay()) {
                listening.seekBy(deltaMs);
            }
        });
    }

    /**
     * Tách phiên đang ghi âm hiện tại xuống nền (tắt tiếng loa nhưng vẫn tiếp tục ghi tệp .m4a),
     * sau đó mở kênh mới trên trình nghe chính.
     */
    void detachListeningRecordingToBackground() {
        runOnMain(() -> {
            if (listening == null || !listening.recording()) return;
            RadioSession old = listening;
            listening = null;
            abandonAudioFocus();
            // Conversion notifies the service synchronously. Keep ownership visible
            // before that callback so Stop/Save is never lost during the handoff.
            bgRecordings.add(old);
            old.convertToSilentBackgroundRecording();
            RadioDiagnostics.log("BgRecord", "Detached " + (old.channel != null ? old.channel.name : "") + " to background");
            changed(old);
        });
    }

    void stopAllBackgroundRecordings() {
        runOnMain(() -> {
            List<RadioSession> copy = new ArrayList<>(bgRecordings);
            bgRecordings.clear();
            for (RadioSession s : copy) {
                s.stopRecording();
                s.release();
            }
            changed(null);
        });
    }

    /** Đánh thức bằng Radio: tăng âm lượng êm ái trong fadeInSeconds giây và tự hẹn tắt nếu có. */
    void wakeUpChannel(ChannelCatalog.Channel channel, int fadeInSeconds, int autoStopMinutes) {
        if (channel == null || ExcludedRadioChannels.contains(channel)) return;
        runOnMain(() -> {
            if (!ReaderAccess.enabled(app)) return;
            ensureService();
            ensureNetworkCallback();
            if (!requestAudioFocus()) return;
            transport.selectionChanged();
            float target = getTargetVolume();
            RadioSession s = listening();
            if (fadeInSeconds > 0) {
                s.setVolume(Math.min(0.08f, target));
            } else {
                s.setVolume(target);
            }
            s.play(ordered(channel), 0);
            if (fadeInSeconds > 0) {
                startFadeIn(target, fadeInSeconds);
            }
            if (autoStopMinutes > 0) {
                setSleepTimer(autoStopMinutes * 60_000L);
            }
            RadioDiagnostics.log("WakeUp", "Started " + channel.name + " fade=" + fadeInSeconds + "s stop=" + autoStopMinutes + "m");
            updateActiveFlag();
        });
    }

    private void startFadeIn(float targetVolume, int seconds) {
        cancelFadeIn();
        final int totalSteps = Math.max(1, seconds * 2);
        final float startVol = Math.min(0.08f, targetVolume);
        final int[] step = {0};
        fadeRunnable = new Runnable() {
            @Override
            public void run() {
                if (listening == null || listening.stopped || listening.isPaused()) {
                    fadeRunnable = null;
                    return;
                }
                step[0]++;
                float frac = Math.min(1f, step[0] / (float) totalSteps);
                if (!duckedByFocus) {
                    listening.setVolume(startVol + (targetVolume - startVol) * frac);
                }
                if (step[0] < totalSteps) {
                    main.postDelayed(this, 500);
                } else {
                    fadeRunnable = null;
                }
            }
        };
        main.postDelayed(fadeRunnable, 500);
    }

    private void cancelFadeIn() {
        if (fadeRunnable != null) {
            main.removeCallbacks(fadeRunnable);
            fadeRunnable = null;
        }
    }

    ChannelCatalog.Channel ordered(ChannelCatalog.Channel channel) {
        String preferred = prefs.getString("pref_src_" + channel.key, null);
        return channel.withSources(ChannelCatalog.preferFirst(channel.sources, preferred));
    }

    void choose(ChannelCatalog.Channel channel, String url) {
        prefs.edit().putString("pref_src_" + channel.key, url).apply();
    }

    void pauseListening() {
        runOnMain(() -> {
            pendingPlayback.clear();
            pausedByFocusLoss = false;
            if (hasListening() && !listening.isPaused()) {
                listening.pause();
                updateActiveFlag();
            }
        });
    }

    void resumeListening() {
        runOnMain(() -> {
            if (!ReaderAccess.enabled(app)) return;
            RadioSession selected = listening;
            if (hasListening()) {
                whenPlaybackForeground(() -> {
                    if (selected != listening || selected.stopped || !requestAudioFocus()) return;
                    ensureNetworkCallback();
                    pausedByFocusLoss = false;
                    selected.resume();
                    updateActiveFlag();
                });
            }
        });
    }

    // Preserve every recorder and its original deadline. Only the audible
    // stream is retired, and the notification still offers Stop / Save.
    void readerDisabled() {
        runOnMain(() -> {
            if (listening != null && listening.recording()) detachListeningRecordingToBackground();
            stopListening();
        });
    }

    void stopListening() {
        runOnMain(() -> {
            pendingPlayback.clear();
            cancelFadeIn();
            cancelSleepTimer();
            abandonAudioFocus();
            if (listening != null) listening.stop();
            currentProgrammeLabel = "";
            updateActiveFlag();
            changed(null);
        });
    }

    void toggleRecording() {
        runOnMain(() -> {
            RadioSession s = listening;
            if (s == null || s.channel == null || s.stopped) return;
            if (s.recording()) s.stopRecording();
            else if (ReaderAccess.enabled(app)) { ensureService(); s.startRecording(null); }
        });
    }

    // ---------- Persistent Sleep Timer ----------

    void setSleepTimer(long durationMs) {
        cancelSleepTimer();
        if (durationMs <= 0) return;
        ensureService();
        sleepEndAtMillis = System.currentTimeMillis() + durationMs;
        sleepRunnable = () -> {
            sleepEndAtMillis = 0L;
            sleepRunnable = null;
            RadioDiagnostics.log("SleepTimer", "Fired - stopping listening");
            RadioHost.speak(app, "Đã hết giờ hẹn tắt Radio.", false);
            stopListening();
        };
        main.postDelayed(sleepRunnable, durationMs);
        changed(null);
    }

    void cancelSleepTimer() {
        if (sleepRunnable != null) {
            main.removeCallbacks(sleepRunnable);
            sleepRunnable = null;
        }
        if (sleepEndAtMillis != 0L) {
            sleepEndAtMillis = 0L;
            changed(null);
        }
    }

    long sleepTimerEndAt() { return sleepEndAtMillis; }

    long sleepTimerRemainingMs() {
        if (sleepEndAtMillis <= 0L) return 0L;
        return Math.max(0L, sleepEndAtMillis - System.currentTimeMillis());
    }

    // ---------- scheduled ----------

    void startPlan(String id) {
        if (!ReaderAccess.enabled(app)) return;
        RecordPlans.Plan p = RecordPlans.find(app, id);
        long now = System.currentTimeMillis();
        if (p != null && p.stop <= now) RecordPlans.remove(app, id);
        if (p == null || p.stop <= now || planned.containsKey(id)) { changed(null); return; }
        ensureNetworkCallback();
        RadioSession s = new RadioSession(app, true, this);
        s.keepTryingUntil = p.stop;
        planned.put(id, s);
        planOf.put(s, p);
        s.play(ordered(p.channel), 0);
        s.startRecording(p.title);
        main.postDelayed(() -> finishPlan(id), p.stop - now);
    }

    void finishPlan(String id) {
        RadioSession s = planned.remove(id);
        RecordPlans.remove(app, id);
        if (s != null) {
            s.stopRecording();
            s.release();
        }
        changed(null);
    }

    List<RecordPlans.Plan> runningPlans() { return new ArrayList<>(planOf.values()); }

    boolean isRunning(String planId) { return planned.containsKey(planId); }

    void stopAll() {
        runOnMain(() -> {
            for (String id : new ArrayList<>(planned.keySet())) finishPlan(id);
            stopAllBackgroundRecordings();
            stopListening();
        });
    }

    void cleanupForUninstall() {
        stopAll();
        RecordPlans.disarmAll(app);
        RadioAlarms.disarmAll(app);
        ProgrammeReminders.disarmAll(app);
        LicensedSportsCatalog.clear(app);
        releaseNetworkCallback();
    }

    boolean active() {
        return hasListening() || !planned.isEmpty() || !bgRecordings.isEmpty()
                || saving > 0 || AacRecorder.openCount() > 0 || sleepEndAtMillis > 0L;
    }

    private void updateActiveFlag() {
        boolean isActive = hasListening();
        prefs.edit().putBoolean(PREF_SESSION_ACTIVE, isActive).apply();
    }

    // ---------- session callbacks ----------

    @Override public void changed(RadioSession session) {
        if (session != null && session == listening && (session.ended || session.failedAll)) {
            abandonAudioFocus();
        }
        updateActiveFlag();
        for (Runnable r : listeners) r.run();
        if (!active()) {
            releaseNetworkCallback();
        }
        RadioService svc = RadioService.running;
        if (svc != null) {
            if (active()) svc.update();
            else svc.finish();
        }
    }

    @Override public void playing(RadioSession session, ChannelCatalog.Source source) {
        if (!session.silent && session.channel != null && !session.isReplay()) {
            choose(session.channel, source.url);
            RecentChannels.record(app, session.channel);
        }
    }

    @Override public void recordingFinished(RadioSession session, List<File> parts) {
        if (session.silent) {
            for (Map.Entry<RadioSession, RecordPlans.Plan> e : new ArrayList<>(planOf.entrySet()))
                if (e.getKey() == session) planOf.remove(e.getKey());
            bgRecordings.remove(session);
        }
        if (parts.isEmpty()) {
            String name = session.channel == null ? "" : session.channel.name;
            RadioDiagnostics.log("RecordEmpty", name);
            notice("Bản ghi âm trống", "Không nhận được âm thanh từ " + name + " nên không có tệp nào được lưu.");
            changed(null);
            return;
        }
        saving++;
        new Thread(() -> {
            String where = "";
            List<String> names = new ArrayList<>();
            for (File f : parts) { names.add(f.getName()); where = Recordings.publish(app, f); }
            final String msg = "Đã lưu " + android.text.TextUtils.join(", ", names) + " vào " + where;
            RadioDiagnostics.log("RecordSaved", names.size() + " file(s) -> " + where);
            main.post(() -> {
                saving--;
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show();
                RadioHost.speak(app, "Đã lưu bản ghi âm.", false);
                if (session.silent) notice("Đã ghi âm xong", msg);
                changed(null);
            });
        }, "publish-recording").start();
    }

    private void notice(String title, String text) {
        android.app.NotificationManager nm = (android.app.NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify((int) (System.currentTimeMillis() & 0x7fffffff), RadioService.simpleNotice(app, title, text));
    }

    void ensureService() {
        if (RadioService.running != null) return;
        RadioHost.startService(app, RadioService.ACTION_SHOW, null);
    }
}
