package com.audiobook.blind;
import com.audiobook.blind.features.PlaybackSessions;


import android.app.*;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.*;
import android.speech.tts.TextToSpeech;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FootballFollowService extends ContextWrapper {
    private static final String CHANNEL = "doc_bao_football_follow";
    private static final int NOTIFICATION = DocBaoHost.NOTE_FOOTBALL;
    private Service host;
    private DocBaoServiceHost coordinator;

    public FootballFollowService() { super(null); }

    void attachHost(Service host, DocBaoServiceHost coordinator) {
        this.host = host;
        this.coordinator = coordinator;
        attachBaseContext(host);
    }
    private static volatile String selectedId = "";
    private static volatile String selectionToken = "";
    private static volatile Map<String, String> visible = Collections.emptyMap();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextToSpeech speech;
    private final Set<String> describedMetrics = new HashSet<>();
    private boolean voiceReady;
    private boolean finishingResult;
    private boolean announcedInitial;
    private String pendingMessage;
    private int generation;
    private String ownedSelection = "";
    private FootballTracking.Changes changes;
    private FootballTracking.ScoreClock scoreClock;
    private String finalCandidate = "";

    static Map<String, String> snapshot(String id) {
        return follows(id) ? visible : Collections.emptyMap();
    }

    static boolean follows(String id) { return selectedId.equals(id); }

    static void start(Context context, DigitalFootballData.Match match) {
        if (!ReaderAccess.enabled(context)) return;
        String token = UUID.randomUUID().toString();
        Intent intent = DocBaoHost.serviceIntent(context, DocBaoHost.SVC_FOOTBALL)
                .putExtra("id", match.id).putExtra("date", match.date.toString()).putExtra("selection", token);
        String previous = selectedId, previousToken = selectionToken;
        selectedId = match.id;
        selectionToken = token;
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent); else context.startService(intent);
            visible = Collections.emptyMap();
        } catch (RuntimeException failure) {
            selectedId = previous;
            selectionToken = previousToken;
            throw failure;
        }
    }

    static void stop(Context context) {
        selectedId = "";
        selectionToken = "";
        visible = Collections.emptyMap();
        DocBaoServiceHost h = DocBaoServiceHost.current();
        if (h != null) h.stopSubService(DocBaoHost.SVC_FOOTBALL);
    }

    public void onCreate() {
        speech = FootballSpeech.create(this, status -> handler.post(() -> {
            if (speech == null || status != TextToSpeech.SUCCESS) return;
            voiceReady = FootballSpeech.apply(this, speech);
            speech.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            if (pendingMessage != null) sayDevice(pendingMessage);
        }));
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getStringExtra("id") == null) {
            stopSelf();
            return Service.START_NOT_STICKY;
        }
        showBackgroundIndicator();
        String token = intent.getStringExtra("selection");
        if (!selectionToken.equals(token) || !follows(intent.getStringExtra("id"))) {
            if (selectedId.isEmpty()) stopSelf();
            return Service.START_NOT_STICKY;
        }
        ownedSelection = token;
        if (speech != null) speech.stop();
        pendingMessage = null;
        selectedId = intent.getStringExtra("id");
        visible = Collections.emptyMap();
        changes = new FootballTracking.Changes();
        scoreClock = new FootballTracking.ScoreClock();
        announcedInitial = false;
        describedMetrics.clear();
        finishingResult = false;
        finalCandidate = "";
        LocalDate date = LocalDate.parse(intent.getStringExtra("date"));
        int ticket = ++generation;
        String id = selectedId;
        handler.post(() -> poll(id, date, ticket));
        return Service.START_NOT_STICKY;
    }

    private void showBackgroundIndicator() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Hoạt động nền",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            manager.createNotificationChannel(ch);
            builder = new Notification.Builder(this, CHANNEL);
        } else builder = new Notification.Builder(this);
        coordinator.promoteForeground(DocBaoHost.SVC_FOOTBALL, NOTIFICATION, builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Đọc Báo").setContentText("Đang theo dõi trận đấu")
                .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false).build());
    }

    private void poll(String id, LocalDate matchDate, int ticket) {
        if (ticket != generation || !follows(id)) return;
        long started = SystemClock.elapsedRealtime();
        Set<String> enabled = FootballTracking.choices(this);
        worker.execute(() -> {
            DigitalFootballData.Match match = null;
            Map<String, String> values = Collections.emptyMap();
            try {
                LocalDate today = DigitalFootballData.today();
                match = find(id, today, 2);
                if (match == null) match = find(id, matchDate, 1);
                if (match == null && !matchDate.equals(today)) match = find(id, today, 1);
                if (match != null && match.phase == DigitalFootballData.LIVE)
                    values = DigitalFootballData.trackingStats(match, enabled);
            } catch (Exception ignored) { }
            DigitalFootballData.Match result = match;
            Map<String, String> metrics = values;
            handler.post(() -> update(id, matchDate, ticket, result, metrics, enabled, started));
        });
    }

    private static DigitalFootballData.Match find(String id, LocalDate date, int feed) throws Exception {
        for (DigitalFootballData.Match match : DigitalFootballData.board(date, feed))
            if (match.id.equals(id)) return match;
        return null;
    }

    private void update(String id, LocalDate date, int ticket, DigitalFootballData.Match match,
                        Map<String, String> values, Set<String> enabled, long started) {
        if (ticket != generation || !follows(id)) return;
        describedMetrics.removeIf(key -> !enabled.contains(key.split(":", 2)[0]));
        if (!enabled.contains(FootballTracking.STATE)) scoreClock.due(false, started);
        if (match != null && match.phase == DigitalFootballData.RESULTS && !match.score.isEmpty()) {
            String candidate = match.spokenScore();
            if (candidate.equals(finalCandidate)) {
                finishingResult = true;
                say("Trận đấu đã kết thúc. " + candidate);
                finishAfterReading(ticket, SystemClock.elapsedRealtime() + 45_000);
                return;
            }
            finalCandidate = candidate;
        } else {
            finalCandidate = "";
            if (match == null || values.isEmpty()) {
                changes.interrupt();
                if (match != null && match.phase == DigitalFootballData.LIVE && !announcedInitial) {
                    announcedInitial = true;
                    say(FootballTracking.card(match, false, Collections.emptyMap(), true));
                }
            }
            else {
                Map<String, String> display = new LinkedHashMap<>(values);
                display.keySet().removeIf(key -> key.endsWith(":baseline"));
                visible = Collections.unmodifiableMap(display);
                Map<String, String> decisions = new LinkedHashMap<>(values);
                decisions.remove("1:state");
                Set<String> updates = new LinkedHashSet<>(changes.apply(decisions, enabled));
                if (!match.score.isEmpty() && scoreClock.due(enabled.contains(FootballTracking.STATE), started)) {
                    updates.remove("Tỷ số. " + match.spokenScore());
                    updates.add((match.status.isEmpty() ? "" : match.status + ". ") + "Tỷ số. " + match.spokenScore());
                }
                for (Map.Entry<String, String> metric : display.entrySet()) {
                    String key = metric.getKey();
                    if (!key.startsWith("0:") && !key.startsWith("1:") && !key.contains(":event:")
                            && describedMetrics.add(key) && announcedInitial) updates.add(metric.getValue());
                }
                if (!announcedInitial) {
                    announcedInitial = true;
                    say(FootballTracking.card(match, false, display, true));
                } else if (!updates.isEmpty()) say(String.join(" ", updates));
            }
        }
        handler.postDelayed(() -> poll(id, date, ticket),
                Math.max(100, FootballTracking.REFRESH_MS - (SystemClock.elapsedRealtime() - started)));
    }

    private void finishAfterReading(int ticket, long deadline) {
        handler.postDelayed(() -> {
            if (ticket != generation || !finishingResult) return;
            if ((speech == null || !speech.isSpeaking()) && pendingMessage == null
                    || SystemClock.elapsedRealtime() >= deadline) stopSelf();
            else finishAfterReading(ticket, deadline);
        }, 750);
    }

    private void say(String text) {
        NewsService news = NewsService.get();
        if ((news != null && news.playing()) || !PlaybackSessions.canAnnounce(this)) return;
        PlaybackSessions.begin(this, PlaybackSessions.Kind.READING, () -> {
            if (speech != null) speech.stop();
            pendingMessage = null;
        });
        sayDevice(text);
    }

    private void sayDevice(String text) {
        Prefs prefs = new Prefs(this);
        if (Online.AI_VOICE.equals(prefs.engine()) && Online.isAiVoiceReady(this)) {
            if (Online.speakWithAiVoice(this, text, prefs.voiceVi(), prefs.rate(), prefs.pitch(), 1.0f,
                    android.media.AudioManager.STREAM_MUSIC, false, prefs.aiQuality())) {
                pendingMessage = null;
                return;
            }
        }
        if (!voiceReady) {
            pendingMessage = pendingMessage == null ? text : pendingMessage + " " + text;
            return;
        }
        pendingMessage = null;
        speech.speak(text, TextToSpeech.QUEUE_ADD, FootballSpeech.audio(this), UUID.randomUUID().toString());
    }

    public void onDestroy() {
        PlaybackSessions.release(this);
        if (selectionToken.equals(ownedSelection)) {
            selectedId = "";
            selectionToken = "";
            visible = Collections.emptyMap();
        }
        generation++;
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (speech != null) {
            speech.stop();
            speech.shutdown();
            speech = null;
        }
    }

    private void stopSelf() { if (coordinator != null) coordinator.stopSubService(DocBaoHost.SVC_FOOTBALL); }
}
