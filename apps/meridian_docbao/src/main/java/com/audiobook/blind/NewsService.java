package com.audiobook.blind;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Phát báo ở nền (bản 2.0): đọc một bài, đọc liên tục nhiều bài (có tiếng "ting ting" giữa các bài),
 * và điểm tin nhanh (nhạc dạo đầu, lời chào, các tin, tiếng chuyển tin, lời kết và nhạc kết thúc).
 * Điều khiển trên thanh thông báo: bài trước, lùi, phát/tạm dừng, tới, bài sau, đóng.
 */
public final class NewsService extends ContextWrapper {
    private Service host;
    private DocBaoServiceHost coordinator;

    public NewsService() { super(null); }

    void attachHost(Service host, DocBaoServiceHost coordinator) {
        this.host = host;
        this.coordinator = coordinator;
        attachBaseContext(host);
    }
    static final String PLAY = "vn.docbao.PLAY", TOGGLE = "vn.docbao.TOGGLE", BACK = "vn.docbao.BACK", FORWARD = "vn.docbao.FORWARD",
            PREV = "vn.docbao.PREV", NEXT = "vn.docbao.NEXT", STOP = "vn.docbao.STOP", EXIT = "vn.docbao.EXIT";
    private static final String CHANNEL = "doc_bao_phat";
    private static final int NOTE = DocBaoHost.NOTE_NEWS;

    // ---------- chương trình đang phát ----------

    /** Một lượt phát: các bài và cách đọc. */
    static final class Program {
        final String title;
        final List<Feed.Story> stories;
        final boolean brief;
        /** Mục bắt đầu phát (bản tin: 0 là lời chào, 1..n các tin). */
        int start;
        /** Bản tin trong ngày: lời đọc soạn sẵn cho từng mục, giọng của từng mục, thư mục giọng đọc đã tạo sẵn. */
        List<String> scripts;
        List<Prefs.Voice> voices;
        /** Bản tin quốc tế: bản dịch tiếng Việt của từng mục (null nếu mục không cần dịch). */
        List<String> trans;
        File audio;
        /** Tệp của bản tin đang phát (để chạm vào thông báo thì mở đúng bản tin). */
        File file;
        boolean forceOnline;
        boolean document(int index) {
            Feed.Story selected = story(index);
            return selected != null && DocumentRequest.custom(selected.url);
        }
        volatile List<Seg> utilitySegments;
        volatile boolean utilityLoading;
        boolean utilityLookahead;
        volatile String utilityError;
        Class<?> utilityScreen;
        int startSegment;
        /** Bộ hiệu ứng của bản tin; intro/chime/outro: "" mặc định, "theme:TÊN" hoặc địa chỉ âm thanh trên máy. */
        Sfx.Theme theme;
        String intro = "", chime = "", outro = "";
        Program(String title, List<Feed.Story> stories, boolean brief, int start) {
            this.title = title; this.stories = new ArrayList<>(stories); this.brief = brief; this.start = start;
        }
        /** Điểm tin: mục 0 là phần mở đầu, 1..n là các tin, n+1 là phần kết. */
        int count() { return utilitySegments != null ? 1 : brief ? stories.size() + 2 : stories.size(); }
        Feed.Story story(int item) {
            int i = brief ? item - 1 : item;
            return i >= 0 && i < stories.size() ? stories.get(i) : null;
        }
    }

    /** Một đoạn phát: lời đọc hoặc hiệu ứng. */
    static final class Seg {
        final String text;
        final boolean english;
        final Sfx.Kind sfx;
        /** Lời dịch (đọc bằng giọng dịch), âm lượng 0..1, khoảng lặng trước khi đọc (mili giây). */
        private List<String> parts;
        int cursor;
        List<String> parts() {
            if (parts == null) parts = NewsAudioBuffer.sentences(text);
            return parts;
        }
        boolean tr;
        float volume = 1f;
        int gapMs;
        Seg(String text, boolean english) { this.text = text; this.english = english; this.sfx = null; }
        Seg(Sfx.Kind sfx) { this.text = null; this.english = false; this.sfx = sfx; }
        static Seg original(String text, float volume) { Seg s = new Seg(text, true); s.volume = volume; return s; }
        static Seg translated(String text, float volume, int gapMs) { Seg s = new Seg(text, false); s.tr = true; s.volume = volume; s.gapMs = gapMs; return s; }
        /** Song ngữ chồng tiếng (bản 2.6): đoạn gốc và lời dịch phát cùng lúc, lời dịch vào sau gapMs. */
        List<String> pairTr;
        float trVolume = 1f;
        boolean scripted;
        static Seg pair(String text, List<String> tr, float vo, float vt, int gapMs, boolean scripted) {
            Seg s = new Seg(text, true); s.pairTr = tr; s.volume = vo; s.trVolume = vt; s.gapMs = gapMs; s.scripted = scripted; return s;
        }
        String key() { return text + "\u0001" + pairTr + "\u0001" + gapMs; }
    }

    interface Listener { void changed(); }

    private static NewsService instance;
    private static volatile Program pending;
    static void clearPending() { pending = null; }
    private static Listener listener;
    static volatile String status = "";
    static volatile long sleepAt;

    static NewsService get() { return instance; }
    static void listen(Listener l) { listener = l; }

    /** Bắt đầu phát một chương trình. */
    static void start(Context c, Program p) {
        if (!ReaderAccess.enabled(c)) return;
        pending = p;
        Intent i = DocBaoHost.serviceIntent(c, DocBaoHost.SVC_NEWS).setAction(PLAY);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (RuntimeException error) {
            if (pending == p) pending = null;
            throw error;
        }
    }

    static void command(Context c, String action) {
        if (!STOP.equals(action) && !EXIT.equals(action) && !ReaderAccess.enabled(c)) return;
        NewsService running = instance;
        if (running != null) running.main.post(() -> {
            if (instance == running && !running.closing) running.runTransport(action);
        });
    }

    static boolean pendingUtility(Program owner) { return owner != null && pending == owner; }

    void utilityReady(Program owner) {
        synchronized (lock) { if (program == owner) lock.notifyAll(); }
    }

    static void releaseUtility(Program owner) {
        if (pending == owner) pending = null;
        NewsService running = get();
        if (running == null || running.program() != owner) return;
        running.stopPlaying();
        synchronized (running.lock) {
            if (running.program == owner) {
                running.program = null;
                running.segs = null;
            }
        }
        if (running.wake != null && running.wake.isHeld()) running.wake.release();
        running.changed();
    }

    private final Object lock = new Object();
    private Program program;
    private int item, seg;
    private boolean playing, paused, done;
    private String restoredUrl;
    private boolean lastSegTr;
    private int gen;
    private List<Seg> segs;
    private int segsItem = -1;
    private final Map<Integer, List<String>> bodies = new HashMap<>();
    private final Map<Integer, String> errors = new HashMap<>();

    private Prefs prefs;
    private Handler main;
    private Thread worker;
    private volatile boolean alive = true;
    private TextToSpeech tts;
    private volatile boolean ttsReady;
    private String ttsEngine;
    private final AtomicInteger utterances = new AtomicInteger();
    private volatile String speakingId;
    private volatile boolean utteranceDone;
    private final java.util.ArrayDeque<QueuedSpeech> speechQueue = new java.util.ArrayDeque<>();

    private static final class QueuedSpeech {
        final Seg row;
        final int index;
        final String id;
        boolean done;
        boolean error;

        QueuedSpeech(Seg row, int index, String id) {
            this.row = row;
            this.index = index;
            this.id = id;
        }
    }
    private MediaPlayer media, media2;
    private volatile float media2Base = 1f;
    /** Tạo trước âm thanh cho các đoạn song ngữ chồng tiếng (một luồng, lần lượt). */
    private final ExecutorService pairPrep = Executors.newSingleThreadExecutor();
    private final Map<String, Future<PairFiles>> pairJobs = Collections.synchronizedMap(new HashMap<String, Future<PairFiles>>());
    private final Set<String> synthDone = Collections.synchronizedSet(new java.util.HashSet<String>());
    private final Set<String> synthBad = Collections.synchronizedSet(new java.util.HashSet<String>());
    private final Object synthLock = new Object();
    private final NewsAudioBuffer pacing = new NewsAudioBuffer();
    private final ExecutorService render = Executors.newSingleThreadExecutor();
    private final ExecutorService prepare = Executors.newSingleThreadExecutor();
    private int bufferedGeneration = -1;
    private int bufferedItem = -1;
    private int listGeneration = -1;
    private final ExecutorService fetch = Executors.newFixedThreadPool(2);
    private final Map<String, Future<File>> synth = Collections.synchronizedMap(new java.util.LinkedHashMap<String, Future<File>>(48, 0.75f, true));
    private final List<Online.Call> calls = Collections.synchronizedList(new ArrayList<Online.Call>());
    private MediaSession session;
    private AudioManager audio;
    private volatile AudioFocusRequest focus;
    private final NewsMediaOwnership ownership = new NewsMediaOwnership();
    private PowerManager.WakeLock wake;
    private ShakeControl shake;

    boolean readingNews() {
        synchronized (lock) {
            return alive && !closing && playing && !paused && program != null
                    && program.utilityScreen == null && program.utilitySegments == null;
        }
    }

    void refreshShake() {
        if (shake == null) return;
        shake.update(prefs.shakeMode(), prefs.shakeLevel(), readingNews() && ownsTransport());
    }

    private void shakeNext() {
        if (readingNews() && ownsTransport() && prefs.shakeMode() != ReadingMotion.OFF) nextItem();
    }
    private volatile boolean buffering;
    /** Đã bấm đóng hẳn: không đăng lại thông báo nữa. */
    private volatile boolean closing;
    /** Giọng hệ thống thứ hai để đọc lời dịch (có thể khác bộ máy đọc). */
    private TextToSpeech trTts;
    private volatile boolean trReady;
    private final Runnable sleeper = this::sleepNow;

    // ---------- trạng thái cho màn hình ----------

    Program program() { synchronized (lock) { return program; } }
    int item() { synchronized (lock) { return item; } }
    int segment() { synchronized (lock) { return seg; } }
    boolean playing() { synchronized (lock) { return playing && !paused; } }
    boolean active() { synchronized (lock) { return playing; } }
    Feed.Story story() { synchronized (lock) { return program == null ? null : program.story(item); } }

    // ---------- vòng đời ----------

    public void onCreate() {
        instance = this;
        Online.init(this);
        Translate.init(this);
        prefs = new Prefs(this);
        main = new Handler(Looper.getMainLooper());
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        shake = new ShakeControl(this, main, this::shakeNext);
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "docbao:phat");
        wake.setReferenceCounted(false);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Đang đọc báo", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        session = new MediaSession(this, "DocBao");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (ownsTransport()) resume(); }
            @Override public void onPause() { if (ownsTransport()) pause(); }
            @Override public void onSkipToNext() { if (ownsTransport()) nextItem(); }
            @Override public void onSkipToPrevious() { if (ownsTransport()) prevItem(); }
            @Override public void onFastForward() { if (ownsTransport()) forward(); }
            @Override public void onRewind() { if (ownsTransport()) back(); }
            @Override public void onStop() { if (ownsTransport()) stopPlaying(); }
            @Override public void onCustomAction(String action, Bundle extras) {
                if (!ownsTransport()) return;
                if ("back".equals(action)) back();
                else if ("forward".equals(action)) forward();
                else if ("restart".equals(action)) restartItem();
            }
            @Override public boolean onMediaButtonEvent(Intent i) { return ownsTransport() && mediaButton(i); }
        });
        //noinspection deprecation
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        // Android 13 trở lên hiện trình phát ở thanh thông báo theo phiên phát: chạm vào tiêu đề sẽ mở hoạt động này.
        session.setSessionActivity(openPlayer(this));
        session.setMediaButtonReceiver(null);
        android.content.IntentFilter noisy = new android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        noisy.addAction(Intent.ACTION_SCREEN_ON);
        noisy.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplugged, noisy);
        initTts();
        worker = new Thread(this::loop, "doc-bao");
        worker.start();
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!ReaderAccess.enabled(this)) { pending = null; stopSelf(); return Service.START_NOT_STICKY; }
        String a = intent == null ? null : intent.getAction();
        if (PLAY.equals(a)) {
            Program next = pending;
            if (next == null) {
                if (program() == null) stopSelf();
                return Service.START_NOT_STICKY;
            }
            pending = null;
            closing = false;
            foreground();
            play(next);
        } else if (a != null && (ownsTransport() || EXIT.equals(a) && program() != null && !closing)) {
            runTransport(a);
        }
        return Service.START_NOT_STICKY;
    }

    private void runTransport(String action) {
        switch (action) {
            case TOGGLE: toggle(); break;
            case BACK: back(); break;
            case FORWARD: forward(); break;
            case PREV: prevItem(); break;
            case NEXT: nextItem(); break;
            case STOP: stopPlaying(); break;
            case EXIT: exit(); break;
        }
    }

    private boolean ownsTransport() {
        return alive && !closing && active() && ownership.acceptsTransport()
                && ReaderAccess.enabled(this);
    }

    private void stopSelf() { if (coordinator != null) coordinator.stopSubService(DocBaoHost.SVC_NEWS); }

    public void onDestroy() {
        alive = false;
        refreshShake();
        synchronized (lock) { advanceGeneration(); lock.notifyAll(); }
        stopAudio();
        main.removeCallbacks(sleeper);
        sleepAt = 0;
        fetch.shutdownNow();
        render.shutdownNow();
        prepare.shutdownNow();
        pairPrep.shutdownNow();
        if (tts != null) tts.shutdown();
        if (trTts != null) trTts.shutdown();
        try { unregisterReceiver(unplugged); } catch (RuntimeException ignored) { }
        clearHeadset();
        main.removeCallbacks(refresh);
        abandonFocus();
        session.release();
        if (wake.isHeld()) wake.release();
        instance = null;
        status = "";
        try { getSystemService(NotificationManager.class).cancel(NOTE); } catch (RuntimeException ignored) { }
        if (listener != null) main.post(() -> { if (listener != null) listener.changed(); });
        
    }

    /** Đóng hẳn: dừng đọc, bỏ thông báo, tắt dịch vụ. */
    void exit() {
        closing = true;
        refreshShake();
        stopPlaying();
        main.removeCallbacks(refresh);
        synchronized (refreshLock) { refreshQueued = false; }
        try { getSystemService(NotificationManager.class).cancel(NOTE); } catch (RuntimeException ignored) { }
        stopSelf();
    }

    // ---------- giọng hệ thống ----------

    private void initTts() {
        ttsReady = false;
        if (tts != null) tts.shutdown();
        tts = null;
        ttsEngine = prefs.engine();
        if (Online.ASSISTANT.equals(ttsEngine) || Online.AI_VOICE.equals(ttsEngine)) {
            synchronized (lock) { lock.notifyAll(); }
            return;
        }
        TextToSpeech.OnInitListener ready = s -> {
            ttsReady = s == TextToSpeech.SUCCESS;
            if (ttsReady) applyVoice(false);
            synchronized (lock) { lock.notifyAll(); }
        };
        tts = ttsEngine.isEmpty() ? new TextToSpeech(this, ready) : new TextToSpeech(this, ready, ttsEngine);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { finished(id); }
            @Override public void onError(String id) { synthBad.add(id); finished(id); }
            @Override public void onStop(String id, boolean interrupted) { synthBad.add(id); finished(id); }
        });
    }

    private void finished(String id) {
        if (id.startsWith("q")) {
            synchronized (lock) {
                boolean error = synthBad.remove(id);
                for (QueuedSpeech queued : speechQueue) {
                    if (id.equals(queued.id)) {
                        queued.done = true;
                        queued.error = error;
                        lock.notifyAll();
                        break;
                    }
                }
            }
            return;
        }
        if (id.startsWith("f")) { synthDone.add(id); synchronized (lock) { lock.notifyAll(); } return; }
        synchronized (lock) { if (id.equals(speakingId)) { utteranceDone = true; lock.notifyAll(); } }
    }

    /** Đọc lại cài đặt giọng (sau khi người dùng lưu). */
    void reloadVoice() {
        synchronized (lock) { advanceGeneration(); }
        stopAudio();
        if (!prefs.engine().equals(ttsEngine)) initTts();
        else if (ttsReady) applyVoice(false);
        TextToSpeech old = trTts;
        trTts = null; trReady = false;
        if (old != null) { try { old.stop(); old.shutdown(); } catch (RuntimeException ignored) { } }
    }

    /** Giọng hệ thống đọc lời dịch: tạo khi cần lần đầu. */
    private TextToSpeech trTts() {
        if (trTts != null) return trTts;
        String engine = prefs.trEngine();
        if (Online.ASSISTANT.equals(engine) || Online.AI_VOICE.equals(engine)) return null;
        TextToSpeech.OnInitListener ready = s -> {
            trReady = s == TextToSpeech.SUCCESS;
            synchronized (lock) { lock.notifyAll(); }
        };
        TextToSpeech t = engine.isEmpty() ? new TextToSpeech(this, ready) : new TextToSpeech(this, ready, engine);
        t.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { finished(id); }
            @Override public void onError(String id) { synthBad.add(id); finished(id); }
            @Override public void onStop(String id, boolean interrupted) { synthBad.add(id); finished(id); }
        });
        trTts = t;
        return t;
    }

    private void applyTrVoice(TextToSpeech t) {
        try {
            t.setSpeechRate(prefs.trRate() * prefs.playSpeed());
            String want = prefs.trVoiceName();
            Voice chosen = null;
            Set<Voice> all = t.getVoices();
            if (all != null && !want.isEmpty()) for (Voice v : all) if (v.getName().equals(want)) chosen = v;
            DocumentRequest.selectLocalVoice(t, VoiceProfile.VIETNAMESE, want);
        } catch (RuntimeException ignored) { }
    }

    private void applyVoice(boolean english) {
        try {
            tts.setSpeechRate(prefs.rate() * prefs.playSpeed());
            tts.setPitch(prefs.pitch());
            String want = english ? prefs.voiceEn() : prefs.voiceVi();
            Voice chosen = null;
            Set<Voice> all = tts.getVoices();
            if (all != null && !want.isEmpty()) for (Voice v : all) if (v.getName().equals(want)) chosen = v;
            DocumentRequest.selectLocalVoice(tts, english ? Locale.US : VoiceProfile.VIETNAMESE, want);
        } catch (RuntimeException ignored) { }
    }

    // ---------- lệnh ----------

    void play(Program p) {
        if (!ReaderAccess.enabled(this)) return;
        clearHeadset();
        boolean granted = requestFocus();
        synchronized (lock) {
            playing = false;
            advanceGeneration();
            lock.notifyAll();
        }
        stopAudio();
        synchronized (lock) {
            program = p;
            restoredUrl = null;
            lastSegTr = false;
            item = p.start;
            seg = p.startSegment;
            segs = null;
            segsItem = -1;
            bodies.clear();
            errors.clear();
            playing = granted;
            paused = false;
            done = false;
            advanceGeneration();
            lock.notifyAll();
        }
        status = !granted ? "Âm thanh đang được ứng dụng khác sử dụng"
                : p.brief ? "Đang phát " + p.title : "Đang đọc";
        changed();
    }

    void toggle() { if (playing()) pause(); else resume(); }

    void pause() {
        if (Looper.myLooper() != main.getLooper()) {
            pauseAudio();
            main.post(() -> {
                if (!playing()) {
                    ownership.cancelResume();
                    clearHeadset();
                }
            });
            return;
        }
        ownership.cancelResume();
        clearHeadset();
        pauseAudio();
    }

    private void pauseAudio() {
        synchronized (lock) { if (!playing || paused) return; paused = true; speechQueue.clear(); lock.notifyAll(); }
        MediaPlayer a, b;
        synchronized (lock) { a = media; b = media2; }
        for (MediaPlayer m : new MediaPlayer[]{a, b}) if (m != null) { try { if (m.isPlaying()) m.pause(); } catch (IllegalStateException ignored) { } }
        if (tts != null) tts.stop();
        TextToSpeech translated = trTts;
        if (translated != null) translated.stop();
        status = "Tạm dừng";
        changed();
    }

    void resume() {
        if (!ReaderAccess.enabled(this) || program() == null || !requestFocus()) return;
        synchronized (lock) {
            if (done || !playing) { playing = true; done = false; if (seg >= (segs == null ? 0 : segs.size()) && item + 1 < program.count()) { item++; seg = 0; } }
            paused = false;
            lock.notifyAll();
        }
        status = "Đang đọc";
        changed();
    }

    /** Đọc lại từ đầu mục đang phát. */
    void restartItem() {
        if (!ReaderAccess.enabled(this) || program() == null || !requestFocus()) return;
        synchronized (lock) {
            seg = 0; playing = true; paused = false; done = false; advanceGeneration();
            lock.notifyAll();
        }
        stopAudio();
        status = "Đọc lại từ đầu";
        changed();
    }

    // ---------- nút tai nghe ----------

    /** Rút tai nghe (hoặc ngắt loa Bluetooth): tạm dừng ngay để không phát ra loa ngoài. */
    private final android.content.BroadcastReceiver unplugged = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_ON.equals(i.getAction()) || Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                refreshShake();
                return;
            }
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction()) && playing()) { pause(); status = "Đã tạm dừng vì tai nghe được rút ra"; changed(); }
        }
    };
    private int clicks;
    private long downAt = -1;
    private boolean held;

    private void clearHeadset() {
        main.removeCallbacks(clickDone);
        clicks = 0;
        downAt = -1;
        held = false;
    }

    private final Runnable clickDone = () -> {
        int n = clicks;
        clicks = 0;
        if (!ownsTransport()) return;
        if (n == 1) toggle();
        else if (n == 2) nextItem();
        else if (n >= 3) prevItem();
    };

    /**
     * Nút trên tai nghe (có dây hoặc Bluetooth): bấm 1 lần phát/tạm dừng, 2 lần tin sau, 3 lần tin trước,
     * giữ lâu đọc lại từ đầu tin. Các nút riêng (bài sau, bài trước, tua) làm đúng chức năng của nút.
     */
    private boolean mediaButton(Intent i) {
        if (i == null || !Intent.ACTION_MEDIA_BUTTON.equals(i.getAction())) return false;
        android.view.KeyEvent k = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (k == null) return false;
        boolean up = k.getAction() == android.view.KeyEvent.ACTION_UP, down = k.getAction() == android.view.KeyEvent.ACTION_DOWN;
        switch (k.getKeyCode()) {
            case android.view.KeyEvent.KEYCODE_HEADSETHOOK:
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (down) {
                    if (k.getRepeatCount() == 0) { downAt = k.getEventTime(); held = false; }
                    else if (downAt >= 0 && !held && k.getEventTime() - downAt >= 700) { held = true; clicks = 0; main.removeCallbacks(clickDone); restartItem(); }
                } else if (up) {
                    long started = downAt;
                    downAt = -1;
                    if (started < 0 || held || k.isCanceled()) { held = false; return true; }
                    if (k.getEventTime() - started >= 900) { clearHeadset(); restartItem(); return true; }
                    clicks++;
                    main.removeCallbacks(clickDone);
                    if (clicks >= 3) clickDone.run(); else main.postDelayed(clickDone, 450);
                }
                return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY: if (up) resume(); return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_PAUSE: if (up) pause(); return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_NEXT: if (up) nextItem(); return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS: if (up) prevItem(); return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (up) forward(); return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_REWIND: if (up) back(); return true;
            case android.view.KeyEvent.KEYCODE_MEDIA_STOP: if (up) stopPlaying(); return true;
            default: return false;
        }
    }

    /** Lùi một đoạn (tua lại). */
    void back() { jump(0, -1); }
    /** Tới một đoạn (tua tới). */
    void forward() { jump(0, 1); }
    void prevItem() { jump(-1, 0); }
    void nextItem() { jump(1, 0); }

    /** Nhảy tới bài thứ index của chương trình đang phát. */
    void goTo(int index) {
        if (!ReaderAccess.enabled(this) || program() == null || !requestFocus()) return;
        clearHeadset();
        synchronized (lock) {
            item = Math.max(0, Math.min(program.count() - 1, index));
            seg = 0; playing = true; paused = false; done = false; advanceGeneration();
            lock.notifyAll();
        }
        stopAudio();
        changed();
    }

    void seekUtility(Program owner, int position, boolean playAfter) {
        if (!ReaderAccess.enabled(this) || program() != owner) return;
        boolean granted = playAfter && requestFocus();
        if (!playAfter) ownership.cancelResume();
        synchronized (lock) {
            if (program != owner) return;
            seg = position;
            playing = granted || !playAfter && ownership.acceptsTransport();
            paused = !granted;
            done = false;
            advanceGeneration();
            lock.notifyAll();
        }
        stopAudio();
        status = granted ? "Đang đọc" : "Tạm dừng";
        changed();
    }

    private void jump(int items, int segments) {
        if (!ReaderAccess.enabled(this) || program() == null) return;
        synchronized (lock) {
            if (item + items < 0 || item + items >= program.count()) {
                say(items > 0 ? "Đã là bài cuối" : "Đã là bài đầu");
                return;
            }
        }
        if (!requestFocus()) return;
        clearHeadset();
        synchronized (lock) {
            if (items != 0) {
                item += items; seg = 0;
                Haptics.nextStory(this);
            } else {
                int size = segs == null || segsItem != item ? 0 : segs.size();
                int to = seg + segments;
                if (to < 0) to = 0;
                if (size > 0 && to >= size) {
                    if (item + 1 < program.count()) { item++; to = 0; }
                    else to = size - 1;
                }
                seg = to;
            }
            playing = true; paused = false; done = false; advanceGeneration();
            lock.notifyAll();
        }
        stopAudio();
        status = "Đang đọc";
        changed();
    }

    void stopPlaying() {
        synchronized (lock) { playing = false; paused = false; advanceGeneration(); lock.notifyAll(); }
        abandonFocus();
        stopAudio();
        main.removeCallbacks(sleeper);
        sleepAt = 0;
        status = "Đã dừng";
        changed();
    }

    // ---------- hẹn giờ tắt ----------

    void sleepIn(long millis) {
        main.removeCallbacks(sleeper);
        if (millis <= 0) { sleepAt = 0; changed(); return; }
        sleepAt = System.currentTimeMillis() + millis;
        main.postDelayed(sleeper, millis);
        changed();
    }

    private void sleepNow() {
        sleepAt = 0;
        pause();
        status = "Đã hết giờ hẹn, tạm dừng đọc báo";
        changed();
    }

    // ---------- vòng phát ----------

    private void loop() {
        while (alive) {
            int g, it, sg;
            Program p;
            synchronized (lock) {
                while (alive && (!playing || paused || program == null)) {
                    try { lock.wait(); } catch (InterruptedException e) { return; }
                }
                if (!alive) return;
                g = gen; it = item; sg = seg; p = program;
            }
            if (!wake.isHeld()) wake.acquire(3 * 60 * 60 * 1000L);
            List<Seg> list;
            synchronized (lock) {
                list = p.utilitySegments == null && listGeneration == g && segsItem == it ? segs : null;
            }
            if (list == null) list = segments(p, it, g);
            if (list == null) continue;   // đã có lệnh khác trong lúc tải
            Feed.Story curStory = p.story(it);
            boolean trackPos = !p.brief && p.scripts == null && p.utilitySegments == null && curStory != null && curStory.url != null;
            synchronized (lock) {
                if (g != gen) continue;
                segs = list; segsItem = it; listGeneration = g;
                if (trackPos && sg == 0 && it == p.start && !curStory.url.equals(restoredUrl)) {
                    restoredUrl = curStory.url;
                    int savedPos = prefs.articlePosition(curStory.url);
                    if (savedPos > 0 && savedPos < list.size()) {
                        sg = savedPos;
                        seg = savedPos;
                    }
                }
                if (sg >= list.size()) {
                    if (p.utilitySegments != null) {
                        if (p.utilityLoading) {
                            try { lock.wait(250); } catch (InterruptedException e) { return; }
                            continue;
                        }
                        if (list != p.utilitySegments) continue;
                    }
                    if (trackPos) prefs.articlePosition(curStory.url, 0);
                    boolean more = it + 1 < p.count() && (p.brief || prefs.continuous());
                    if (more) { item = it + 1; seg = 0; Haptics.nextStory(this); }
                    else {
                        playing = false;
                        done = true;
                        status = p.brief ? "Đã phát xong " + p.title : p.utilitySegments != null ? "Đã đọc hết nội dung" : "Đã đọc xong bài";
                        main.post(() -> {
                            synchronized (lock) { if (g != gen || !done || playing) return; }
                            abandonFocus();
                        });
                    }
                    changed();
                    if (!more && wake.isHeld()) wake.release();
                    continue;
                }
                if (sg > 0 && list.get(sg).tr != lastSegTr) Haptics.bilingualSwitch(this);
                lastSegTr = list.get(sg).tr;
            }
            Seg currentSeg = list.get(sg);
            Prefs.Voice voice = segVoice(p, it, currentSeg);
            boolean buffered = bufferable(p, currentSeg, voice);
            if (!buffered && (voice != null || currentSeg.english || currentSeg.sfx != null)) {
                prefetch(p, it, list, sg, g);
            }
            playingItem = it;
            if (currentSeg.pairTr != null) pairJob(currentSeg, p, it, g);
            if (currentSeg.pairTr != null) for (int k = sg + 1; k < list.size(); k++) if (list.get(k).pairTr != null) { pairJob(list.get(k), p, it, g); break; }
            boolean ok = buffered ? playBuffered(p, it, list, sg, voice, g)
                    : p.utilitySegments == null ? playSeg(currentSeg, voice, p, g, null)
                    : playUtility(p, currentSeg, it, g);
            synchronized (lock) {
                if (ok && g == gen && seg == sg && item == it) {
                    seg = sg + 1;
                    if (trackPos) prefs.articlePosition(curStory.url, seg);
                }
                if (p.utilitySegments != null && g == gen) changed();
            }
        }
    }

    private boolean playUtility(Program owner, Seg segment, int itemIndex, int g) {
        List<String> pieces = chunks(segment.text, 400);
        for (int i = 0; i < pieces.size(); i++) {
            if (stale(g) || pausedNow()) return false;
            String text = pieces.get(i);
            Prefs.Voice choice = segVoice(owner, itemIndex, segment);
            if (prefs.online() && choice == null) {
                utilityFailed(owner, g, "Hãy chọn giọng trực tuyến trong Cài đặt, Giọng đọc.");
                return false;
            }
            int next = i + 1;
            Runnable started = !owner.utilityLookahead || choice == null || !prefs.online() ? null
                    : () -> prepareNextUtility(owner, choice, g, pieces, next);
            if (!playSeg(new Seg(text, false), choice, owner, g, started)) {
                utilityFailed(owner, g, "Không phát được giọng đã chọn. Hãy thử lại hoặc đổi giọng.");
                return false;
            }
        }
        return true;
    }

    /** One piece in the selected document or match, only once the current audio has started. */
    private void prepareNextUtility(Program owner, Prefs.Voice voice, int g, List<String> pieces, int next) {
        if (next == pieces.size()) {
            int row = segment() + 1;
            List<Seg> rows = owner.utilitySegments;
            if (row >= rows.size()) return;
            pieces = chunks(rows.get(row).text, 400);
            if (pieces.isEmpty()) return;
            next = 0;
        }
        Prefs.Voice selected = DocumentRequest.selected(prefs, "", "");
        if (selected == null || !voice.key().equals(selected.key())) return;
        if (prefs.online()) future(voice, pieces.get(next), g);
    }

    private void utilityFailed(Program owner, int g, String message) {
        synchronized (lock) {
            if (owner != program || gen != g || !alive || paused) return;
            paused = true;
            owner.utilityError = status = message;
            if (wake.isHeld()) wake.release();
        }
        changed();
    }

    /** Các đoạn của một mục; null nếu đã có lệnh khác. */
    private List<Seg> segments(Program p, int it, int g) {
        if (p.utilitySegments != null) return p.utilitySegments;
        List<Seg> out = new ArrayList<>();
        if (p.scripts != null) return scripted(p, it, g);
        if (p.brief) {
            int last = p.count() - 1;
            if (it == 0) {
                if (prefs.briefMusic()) out.add(new Seg(Sfx.Kind.INTRO));
                if (prefs.briefGreeting()) out.add(new Seg(greeting(p), false));
                if (out.isEmpty()) out.add(new Seg(p.title + ".", false));
                return out;
            }
            if (it == last) {
                if (prefs.briefTransition()) out.add(new Seg(Sfx.Kind.CHIME));
                if (prefs.briefEnding()) {
                    out.add(new Seg("Bản tin " + p.title + " đến đây là kết thúc. Cảm ơn bạn đã lắng nghe, hẹn gặp lại trong bản tin sau.", false));
                    out.add(new Seg(Sfx.Kind.OUTRO));
                } else out.add(new Seg("Hết bản tin.", false));
                return out;
            }
            Feed.Story s = p.story(it);
            if (it > 1 && prefs.briefTransition()) out.add(new Seg(Sfx.Kind.CHIME));
            String gist = brief(s, g);
            if (gist == null) return null;
            if (s.english && prefs.effectiveReadMode() != Prefs.READ_ORIGINAL) {
                List<String> paras = new ArrayList<>();
                paras.add(s.title + ".");
                paras.add(gist);
                englishSegs(out, paras, translate(paras, g), prefs.effectiveReadMode(), false);
                return out;
            }
            out.add(new Seg((s.english ? "" : "Tin thứ " + it + ". ") + s.title + ".", s.english));
            for (String c : chunks(gist, 400)) out.add(new Seg(c, s.english));
            return out;
        }
        Feed.Story s = p.story(it);
        if (s == null) return out;
        status = "Đang tải bài: " + s.title;
        buffering = true;
        changed();
        if (it != p.start && prefs.chime()) out.add(new Seg(Sfx.Kind.CHIME));
        List<String> body = body(it, s, g);
        if (body == null) { buffering = false; return null; }
        int mode = s.english ? prefs.effectiveReadMode() : Prefs.READ_ORIGINAL;
        if (mode != Prefs.READ_ORIGINAL) {
            List<String> paras = new ArrayList<>();
            paras.add(s.title + ".");
            paras.addAll(body);
            status = "Đang dịch bài: " + s.title;
            changed();
            List<String> trans = translate(paras, g);
            buffering = false;
            synchronized (lock) { if (g != gen) return null; }
            englishSegs(out, paras, trans, mode, false);
        } else {
            buffering = false;
            out.add(new Seg(s.title + ".", s.english));
            for (String para : body) for (String c : chunks(para, 400)) out.add(new Seg(c, s.english));
        }
        status = "Đang đọc";
        changed();
        return out;
    }

    /** Các đoạn của bản tin trong ngày (mỗi tin một đoạn, một giọng). */
    private List<Seg> scripted(Program p, int it, int g) {
        List<Seg> out = new ArrayList<>();
        int last = p.count() - 1;
        String text = it < p.scripts.size() ? p.scripts.get(it) : "";
        if (it == 0) {
            if (prefs.briefMusic()) out.add(new Seg(Sfx.Kind.INTRO));
            if (prefs.briefGreeting()) for (String c : Daily.pieces(text)) out.add(new Seg(c, false));
            else out.add(new Seg(p.title + ".", false));
            return out;
        }
        if (it == last) {
            if (prefs.briefTransition()) out.add(new Seg(Sfx.Kind.CHIME));
            if (prefs.briefEnding()) { for (String c : Daily.pieces(text)) out.add(new Seg(c, false)); out.add(new Seg(Sfx.Kind.OUTRO)); }
            else out.add(new Seg("Hết bản tin.", false));
            return out;
        }
        Feed.Story s = p.story(it);
        if (it > 1 && prefs.briefTransition()) out.add(new Seg(Sfx.Kind.CHIME));
        String tr = p.trans != null && it < p.trans.size() ? p.trans.get(it) : null;
        if (s != null && s.english && (tr == null || tr.isEmpty()) && prefs.effectiveReadMode() != Prefs.READ_ORIGINAL) {
            // bản tin cũ hoặc lúc tổng hợp chưa dịch được: dịch ngay khi nghe
            status = "Đang dịch tin " + it + "…";
            changed();
            List<String> got = translate(Collections.singletonList(text), g);
            synchronized (lock) { if (g != gen) return null; }
            if (got != null && got.size() == 1 && !got.get(0).isEmpty()) {
                tr = got.get(0);
                if (p.trans == null) p.trans = new ArrayList<>();
                while (p.trans.size() <= it) p.trans.add(null);
                p.trans.set(it, tr);
            }
            status = "Đang đọc";
            changed();
        }
        if (s != null && s.english && tr != null && !tr.isEmpty()) {
            englishSegs(out, Collections.singletonList(text), Collections.singletonList(tr), prefs.effectiveReadMode(), true);
            return out;
        }
        for (String c : Daily.pieces(text)) out.add(new Seg(c, s != null && s.english));
        return out;
    }

    /** Dịch các đoạn của bài; null nếu dịch lỗi (khi đó đọc bản gốc). */
    private List<String> translate(List<String> paras, int g) {
        try {
            return Translate.many(paras);
        } catch (Exception e) {
            synchronized (lock) { if (g != gen) return null; }
            status = "Chưa dịch được, đọc bản gốc: " + (e.getMessage() == null ? "lỗi mạng" : e.getMessage());
            changed();
            return null;
        }
    }

    /**
     * Thêm các đoạn của bài tiếng Anh theo chế độ đọc: chỉ bản gốc, song ngữ (gốc trước, dịch sau một khoảng lặng)
     * hoặc chỉ bản dịch. Không có bản dịch thì đọc bản gốc.
     */
    private void englishSegs(List<Seg> out, List<String> paras, List<String> trans, int mode, boolean scripted) {
        if (trans == null || trans.size() != paras.size()) mode = Prefs.READ_ORIGINAL;
        float vo = prefs.volOriginal() / 100f, vt = prefs.volTranslated() / 100f;
        int gap = prefs.trGap() * 1000;
        for (int i = 0; i < paras.size(); i++) {
            String para = paras.get(i);
            String tr = mode == Prefs.READ_ORIGINAL ? null : trans.get(i);
            if (mode == Prefs.READ_BOTH && tr != null && !tr.isEmpty() && para.length() <= 3500) {
                // Hai giọng đi song song: giọng gốc đọc trước, lời dịch vào sau khoảng cách và đọc đè lên cùng lúc.
                out.add(Seg.pair(para, scripted ? Daily.pieces(tr) : chunks(tr, 400), vo, vt, gap, scripted));
                continue;
            }
            if (mode != Prefs.READ_TRANSLATED || tr == null || tr.isEmpty())
                for (String c : scripted ? Daily.pieces(para) : chunks(para, 400)) out.add(Seg.original(c, mode == Prefs.READ_ORIGINAL ? 1f : vo));
            if (tr == null || tr.isEmpty()) continue;
            boolean first = true;
            for (String c : scripted ? Daily.pieces(tr) : chunks(tr, 400)) {
                out.add(Seg.translated(c, vt, first && mode == Prefs.READ_BOTH ? gap : 0));
                first = false;
            }
        }
    }

    private static Prefs.Voice assistantVoice() {
        return new Prefs.Voice(Online.ASSISTANT, "default", "Giọng Trợ lý Meridian", true);
    }

    private Prefs.Voice aiVoice(String voiceId, int quality) {
        String encoded = Online.encodeAiVoice(voiceId, quality);
        return new Prefs.Voice(Online.AI_VOICE, encoded, Online.aiVoiceLabel(this, encoded), true);
    }

    /** Giọng của một đoạn: giọng online/Trợ lý/AI, hoặc null nếu đọc bằng giọng hệ thống. */
    private Prefs.Voice segVoice(Program p, int it, Seg s) {
        if (s.english || s.text == null) return null;
        Feed.Story entry = p.story(it);
        if (p.utilitySegments != null || entry != null && DocumentRequest.custom(entry.url)) {
            // Use the current setting even for prefetch and playback from the saved list.
            return DocumentRequest.selected(prefs, "", "");
        }
        if (s.tr && p.scripts == null) {
            if (prefs.trTool() == 1) return prefs.trOnline();
            if (Online.AI_VOICE.equals(prefs.trEngine())) return aiVoice(prefs.trVoiceName(), prefs.trAiQuality());
            return Online.ASSISTANT.equals(prefs.trEngine()) ? assistantVoice() : null;
        }
        Prefs.Voice v = voiceFor(p, it);
        if (v != null) return v;
        if (Online.AI_VOICE.equals(prefs.engine())) return aiVoice(prefs.voiceVi(), prefs.aiQuality());
        return Online.ASSISTANT.equals(prefs.engine()) ? assistantVoice() : null;
    }

    /** Toàn văn bài (nhớ lại để màn hình hiện cùng nội dung). */
    List<String> body(int it, Feed.Story s, int g) {
        synchronized (bodies) { if (bodies.containsKey(it)) return bodies.get(it); }
        List<String> out;
        try {
            out = Extract.load(s.url).paragraphs;
        } catch (Exception e) {
            Extract.Article offline = SavedArticles.loadOffline(this, s.url);
            if (offline != null && !offline.paragraphs.isEmpty()) {
                synchronized (lock) { if (g != gen && g >= 0) return null; }
                synchronized (bodies) { bodies.put(it, offline.paragraphs); }
                return offline.paragraphs;
            }
            out = new ArrayList<>();
            if (!s.summary.isEmpty()) out.add(s.summary);
            out.add(s.english ? "The full article could not be loaded." : "Chưa lấy được toàn văn bài này. " + (e.getMessage() == null ? "" : e.getMessage()));
            synchronized (bodies) { errors.put(it, e.getMessage()); }
        }
        synchronized (lock) { if (g != gen && g >= 0) return null; }
        synchronized (bodies) { bodies.put(it, out); }
        return out;
    }

    /** Nội dung đã tải của bài đang đọc (cho màn hình bài báo), null nếu chưa tải. */
    List<String> loadedBody(int it) { synchronized (bodies) { return bodies.get(it); } }

    /** Tóm tắt của tin trong điểm tin nhanh. */
    private String brief(Feed.Story s, int g) {
        int depth = prefs.briefDepth();
        if (depth < 0) return "";
        if (depth == 0 && s.summary.length() > 40) return s.summary;
        int sentences = Math.max(2, depth);
        try {
            List<String> ps = Extract.load(s.url).paragraphs;
            synchronized (lock) { if (g != gen) return null; }
            return firstSentences(ps, sentences);
        } catch (Exception e) {
            return s.summary;
        }
    }

    static String firstSentences(List<String> ps, int n) {
        StringBuilder b = new StringBuilder();
        int count = 0;
        for (String p : ps) {
            for (String sen : p.split("(?<=[.!?…])\\s+")) {
                if (sen.trim().isEmpty()) continue;
                b.append(b.length() == 0 ? "" : " ").append(sen.trim());
                if (++count >= n) return b.toString();
            }
        }
        return b.toString();
    }

    private String greeting(Program p) {
        Calendar c = Calendar.getInstance();
        int h = c.get(Calendar.HOUR_OF_DAY);
        String part = h < 11 ? "Chào buổi sáng" : h < 13 ? "Chào buổi trưa" : h < 18 ? "Chào buổi chiều" : "Chào buổi tối";
        String name = prefs.briefName().trim();
        String[] days = {"Chủ nhật", "thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy"};
        String date = days[c.get(Calendar.DAY_OF_WEEK) - 1] + ", ngày " + c.get(Calendar.DAY_OF_MONTH) + " tháng " + (c.get(Calendar.MONTH) + 1)
                + " năm " + c.get(Calendar.YEAR);
        String time = new SimpleDateFormat("H 'giờ' m 'phút'", Locale.ROOT).format(new Date());
        return part + (name.isEmpty() ? "" : " " + name) + ". Hôm nay là " + date + ", bây giờ là " + time + ". Mời bạn nghe " + p.title
                + " với " + p.stories.size() + " tin.";
    }

    /** Cắt đoạn dài thành các phần khoảng max chữ, theo câu. */
    static List<String> chunks(String text, int max) {
        List<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        for (String sen : text.split("(?<=[.!?…;])\\s+")) {
            if (b.length() > 0 && b.length() + sen.length() > max) { out.add(b.toString()); b.setLength(0); }
            if (sen.length() > max * 2) {
                NewsAudioBuffer.split(sen, max, out);
                continue;
            }
            b.append(b.length() == 0 ? "" : " ").append(sen);
        }
        if (b.toString().trim().length() > 0) out.add(b.toString());
        return out;
    }

    // ---------- chọn giọng ----------

    /** Giọng online cho một bài (xoay vòng theo bài); null nếu dùng giọng hệ thống. */
    private Prefs.Voice voiceFor(Program p, int it) {
        if (p.voices != null) {
            if (!p.forceOnline || !prefs.dailyOnline()) return null;
            return it >= 0 && it < p.voices.size() ? p.voices.get(it) : null;
        }
        if (!prefs.online()) return null;
        List<Prefs.Voice> vs = prefs.activeVoices();
        if (vs.isEmpty()) return null;
        if (!prefs.rotate()) return vs.get(0);
        return vs.get(Math.floorMod(it, vs.size()));
    }

    private boolean bufferable(Program owner, Seg part, Prefs.Voice voice) {
        return owner.utilitySegments == null && owner.scripts == null && owner.audio == null
                && part.text != null && !part.english && part.pairTr == null
                && voice != null && Online.local(voice.service);
    }

    private List<Future<File>> queueWindow(Program owner, int it, List<Seg> list, int from,
                                           Prefs.Voice voice, int g) {
        int ahead = pacing.ahead(voice.key(), voiceRate(voice, list.get(from).tr && owner.scripts == null, 0, 0) * prefs.playSpeed());
        List<Future<File>> jobs = new ArrayList<>(ahead + 1);
        for (int i = from; i < list.size() && jobs.size() <= ahead; i++) {
            Seg row = list.get(i);
            Prefs.Voice selected = i == from ? voice : segVoice(owner, it, row);
            if (!bufferable(owner, row, selected) || !voice.key().equals(selected.key())) break;
            List<String> pieces = row.parts();
            for (int j = row.cursor; j < pieces.size() && jobs.size() <= ahead; j++) {
                Future<File> job = future(voice, pieces.get(j), g);
                if (job == null) return jobs;
                jobs.add(job);
            }
        }
        return jobs;
    }

    private boolean playBuffered(Program owner, int it, List<Seg> list, int from, Prefs.Voice voice, int g) {
        Seg row = list.get(from);
        List<String> pieces = row.parts();
        while (row.cursor < pieces.size()) {
            if (stale(g) || pausedNow()) return false;
            List<Future<File>> jobs = queueWindow(owner, it, list, from, voice, g);
            if (jobs.isEmpty()) return false;
            Future<File> current = jobs.get(0);
            Future<File> next = jobs.size() > 1 ? jobs.get(1) : null;
            if (row.cursor == 0 && row.gapMs > 0 && !silence(row.gapMs, g)) return false;
            if (bufferedGeneration != g || bufferedItem != it) {
                buffering = true;
                changed();
                try {
                    if (!awaitAudio(current, g)) return false;
                    if (!failed(current) && next != null) {
                        long deadline = SystemClock.elapsedRealtime() + 5000L;
                        int target = pacing.ahead(voice.key(), voiceRate(voice, list.get(from).tr && owner.scripts == null, 0, 0) * prefs.playSpeed()) == 5 ? 3 : 2;
                        synchronized (lock) {
                            for (int i = 1; i < Math.min(target, jobs.size()); i++) {
                                Future<File> job = jobs.get(i);
                                while (!job.isDone() && alive && gen == g && !paused) {
                                    long left = deadline - SystemClock.elapsedRealtime();
                                    if (left <= 0) break;
                                    lock.wait(left);
                                }
                                if (!job.isDone() || failed(job)) break;
                            }
                        }
                    }
                    bufferedGeneration = g;
                    bufferedItem = it;
                } catch (InterruptedException interrupted) {
                    return false;
                } finally {
                    buffering = false;
                    changed();
                }
            }
            if (stale(g) || pausedNow()) return false;
            Seg piece = new Seg(pieces.get(row.cursor), false);
            piece.tr = row.tr;
            piece.volume = row.volume;
            Runnable started = next == null ? null : () -> warmNext(next, g);
            if (!playSeg(piece, voice, owner, g, started)) return false;
            row.cursor++;
        }
        return true;
    }

    private void prefetch(Program p, int it, List<Seg> list, int from, int g) {
        if (p.utilitySegments != null) return;
        int ahead = 0;
        for (int i = from; i < list.size() && ahead < 3; i++) {
            Seg s = list.get(i);
            Prefs.Voice v = segVoice(p, it, s);
            if (v == null) {
                if (s.text != null && !s.tr && i > from) break;
                continue;
            }
            if (bufferable(p, s, v)) {
                queueWindow(p, it, list, i, v, g);
                return;
            }
            if (prepared(p, v, s.text) != null) continue;
            if (future(v, s.text, g) == null) return;
            ahead++;
        }
    }

    private Future<File> future(Prefs.Voice v, String text, int generation) {
        synchronized (lock) {
            if (!alive || paused || !playing || generation != gen) return null;
            return enqueue(v, text);
        }
    }

    private Future<File> enqueue(Prefs.Voice v, String text) {
        String key = v.key() + "|" + text;
        synchronized (synth) {
            Future<File> f = synth.get(key);
            if (f != null) {
                if (!f.isDone()) return f;
                try {
                    File result = f.get();
                    if (!Online.local(v.service) || result != null && result.isFile()) return f;
                } catch (Exception error) {
                    return f;
                }
            }
            Online.Call call = new Online.Call();
            calls.add(call);
            FutureTask<File> task = new FutureTask<File>(() -> {
                call.check();
                long start = SystemClock.elapsedRealtime();
                File file = Online.speak(getCacheDir(), v.service, v.id, text, call);
                call.check();
                if (!call.cacheHit && Online.local(v.service)) {
                    pacing.record(v.key(), SystemClock.elapsedRealtime() - start, NewsAudioBuffer.duration(file));
                }
                return file;
            }) {
                @Override protected void done() {
                    calls.remove(call);
                    synchronized (lock) { lock.notifyAll(); }
                }
            };
            if (synth.size() >= 40) {
                java.util.Iterator<Future<File>> oldest = synth.values().iterator();
                while (oldest.hasNext() && synth.size() >= 40) {
                    if (oldest.next().isDone()) oldest.remove();
                }
            }
            synth.put(key, task);
            (Online.local(v.service) ? render : fetch).execute(task);
            return task;
        }
    }

    private boolean awaitAudio(Future<File> job, int g) {
        synchronized (lock) {
            while (!job.isDone() && alive && gen == g) {
                try { lock.wait(); } catch (InterruptedException e) { return false; }
            }
            return alive && gen == g;
        }
    }

    private void advanceGeneration() {
        gen++;
        speechQueue.clear();
        clearWarm();
        synchronized (calls) { for (Online.Call c : calls) c.cancel(); }
        synchronized (synth) {
            for (Future<File> job : synth.values()) job.cancel(true);
            synth.clear();
        }
        synchronized (pairJobs) {
            for (Future<PairFiles> job : pairJobs.values()) job.cancel(true);
            pairJobs.clear();
        }
        lock.notifyAll();
    }

    // ---------- phát một đoạn ----------

    /** Trả true nếu phát xong bình thường. */
    private boolean playSeg(Seg s, Prefs.Voice v, Program p, int g, Runnable started) {
        if (s.sfx != null) {
            playSfx(p, s.sfx, g);
            return !stale(g);
        }
        if (s.pairTr != null) return playPair(s, p, playingItem, g);
        if (s.gapMs > 0 && !silence(s.gapMs, g)) return false;
        if (v != null && !s.english) {
            File ready = prepared(p, v, s.text);
            if (ready != null) {
                if (playFile(ready, v, s, s.tr && p.scripts == null, g, started)) return true;
                if (stale(g)) return false;
                //noinspection ResultOfMethodCallIgnored
                ready.delete();   // tệp hỏng: tạo lại trực tiếp
            }
            Future<File> f = future(v, s.text, g);
            if (f == null) return false;
            if (!f.isDone()) { buffering = true; changed(); }
            try {
                if (!awaitAudio(f, g)) return false;
            } finally { if (buffering) { buffering = false; changed(); } }
            try {
                File file = f.get();
                if (playFile(file, v, s, s.tr && p.scripts == null, g, started)) return true;
                if (stale(g) || pausedNow()) return false;
                if (Online.local(v.service)) file.delete();
                throw new java.io.IOException("Không phát được âm thanh.");
            } catch (Exception e) {
                if (stale(g)) return false;
                if (p.utilitySegments != null) {
                    synchronized (synth) { synth.remove(v.key() + "|" + s.text, f); }
                    return false;
                }
                if (p.document(playingItem) || Online.local(v.service)) {
                    synchronized (synth) { synth.remove(v.key() + "|" + s.text, f); }
                    if (!stale(g)) {
                        pause();
                        String download = Online.AI_VOICE.equals(v.service) ? Online.aiVoiceDownloadStatus(this) : null;
                        status = download != null && !download.isEmpty() ? download
                                : "Bộ đọc chưa tạo được âm thanh. Hãy thử lại hoặc đổi giọng.";
                        changed();
                    }
                    return false;
                }
                status = "Bộ đọc chưa tạo được âm thanh.";
                changed();
                synchronized (synth) { synth.remove(v.key() + "|" + s.text, f); }
            }
        }
        if (s.tr && p.scripts == null) return speakTr(s.text, s.volume, g);
        return speak(s.text, s.english, s.volume, g);
    }

    /** Khoảng lặng giữa giọng gốc và giọng dịch; false nếu bị ngắt hoặc tạm dừng. */
    private boolean silence(int ms, int g) {
        long end = System.currentTimeMillis() + ms;
        synchronized (lock) {
            while (true) {
                if (g != gen || !alive || paused) return false;
                long left = end - System.currentTimeMillis();
                if (left <= 0) return true;
                try { lock.wait(Math.min(left, 200)); } catch (InterruptedException e) { return false; }
            }
        }
    }

    /** Giọng đọc đã tạo sẵn cho bản tin trong ngày, null nếu chưa có. */
    private static File prepared(Program p, Prefs.Voice v, String text) {
        if (p.audio == null || v == null || text == null) return null;
        File f = new File(p.audio, Daily.audioName(v, text));
        return f.isFile() && f.length() > 200 ? f : null;
    }

    private boolean stale(int g) {
        synchronized (lock) { return g != gen || !alive; }
    }

    private boolean speak(String text, boolean english, float volume, int g) {
        synchronized (lock) {
            long wait = System.currentTimeMillis() + 8000;
            while (!ttsReady && System.currentTimeMillis() < wait && !stale(g)) { try { lock.wait(200); } catch (InterruptedException e) { return false; } }
        }
        if (stale(g) || pausedNow()) return false;
        Program selected = program();
        if (selected != null && selected.utilitySegments != null && !ttsReady) return false;
        if (!ttsReady) { status = "Chưa có giọng đọc hệ thống. Hãy cài đặt trong Cài đặt giọng nói hệ thống."; changed(); pause(); return false; }
        applyVoice(english && prefs.englishVoice());
        Program current = program();
        if (current != null && current.utilitySegments != null) {
            try {
                if (prefs.online() || !DocumentRequest.offline(tts)) return false;
                String wanted = prefs.voiceVi();
                if (!wanted.isEmpty() && !wanted.equals(tts.getVoice().getName())) return false;
            } catch (RuntimeException unavailable) { return false; }
        }
        if (current != null && current.document(playingItem) && !DocumentRequest.offline(tts)) {
            pause();
            status = "Hãy chọn giọng đã cài trên máy rồi thử lại.";
            changed();
            return false;
        }
        if (!DocumentRequest.offline(tts)) {
            if (current == null || current.utilitySegments == null) {
                pause();
                status = "Bộ đọc này chưa có giọng phù hợp trên máy.";
                changed();
            }
            return false;
        }
        synchronized (lock) {
            if (g != gen || paused || !alive) return false;
            if (current != null && current.utilitySegments == null && current.scripts == null
                    && segs != null && seg < segs.size() && seg >= 0) {
                Seg row = segs.get(seg);
                if (!row.tr && row.pairTr == null && text.equals(row.text)
                        && segVoice(current, item, row) == null) {
                    return speakArticle(current, row, g);
                }
            }
        }
        return utter(tts, text, volume, g);
    }

    /** Đọc lời dịch bằng giọng hệ thống đã chọn cho phần dịch. */
    private boolean speakTr(String text, float volume, int g) {
        TextToSpeech t;
        synchronized (lock) { t = trTts(); }
        synchronized (lock) {
            long wait = System.currentTimeMillis() + 8000;
            while (!trReady && System.currentTimeMillis() < wait && !stale(g)) { try { lock.wait(200); } catch (InterruptedException e) { return false; } }
        }
        if (!trReady) return speak(text, false, volume, g);
        applyTrVoice(t);
        return utter(t, text, volume, g);
    }

    private boolean speakArticle(Program owner, Seg row, int g) {
        int ahead = Math.min(5, Math.max(3, Math.round(3 * prefs.rate() * prefs.playSpeed())));
        while (row.cursor < row.parts().size()) {
            if (g != gen || paused || !alive) return false;
            int offset = 0;
            boolean rejected = false;
            for (int i = seg; i < segs.size() && offset <= ahead && !rejected; i++) {
                Seg next = segs.get(i);
                if (next.text == null || next.tr || next.pairTr != null || next.english != row.english
                        || next.gapMs != 0 || segVoice(owner, item, next) != null) break;
                List<String> parts = next.parts();
                for (int j = next.cursor; j < parts.size() && offset <= ahead; j++, offset++) {
                    if (offset < speechQueue.size()) continue;
                    Bundle params = new Bundle();
                    params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
                    params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Math.max(0f, next.volume));
                    QueuedSpeech job = new QueuedSpeech(next, j, "q" + utterances.incrementAndGet());
                    int mode = speechQueue.isEmpty() ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
                    speechQueue.addLast(job);
                    try {
                        if (tts.speak(parts.get(j), mode, params, job.id) == TextToSpeech.SUCCESS) continue;
                    } catch (RuntimeException ignored) { }
                    speechQueue.removeLast();
                    rejected = true;
                    break;
                }
            }
            QueuedSpeech job = speechQueue.peekFirst();
            if (job == null || job.row != row || job.index != row.cursor) return systemSpeechFailed();
            while (!job.done && g == gen && !paused && alive && speechQueue.peekFirst() == job) {
                try { lock.wait(); } catch (InterruptedException interrupted) { return false; }
            }
            if (g != gen || paused || !alive || speechQueue.peekFirst() != job) return false;
            speechQueue.removeFirst();
            if (job.error) return systemSpeechFailed();
            row.cursor++;
        }
        return true;
    }

    private boolean systemSpeechFailed() {
        pause();
        status = "Giọng hệ thống không đọc được câu này. Hãy thử lại hoặc đổi giọng.";
        changed();
        return false;
    }

    private boolean utter(TextToSpeech t, String text, float volume, int g) {
        String id = "u" + utterances.incrementAndGet();
        synchronized (lock) { speakingId = id; utteranceDone = false; }
        Bundle params = new Bundle();
        params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
        if (volume < 0.999f) params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Math.max(0f, volume));
        if (!DocumentRequest.offline(t)) return false;
        boolean utility;
        synchronized (lock) {
            if (g != gen || !alive || paused) return false;
            utility = program != null && program.utilitySegments != null;
            try {
                if (t.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) return !utility;
            } catch (RuntimeException unavailable) { return !utility; }
            while (!utteranceDone) {
                if (g != gen || paused || !alive) { t.stop(); return false; }
                try { lock.wait(200); } catch (InterruptedException e) { t.stop(); return false; }
            }
        }
        return !stale(g) && !pausedNow() && !(utility && synthBad.remove(id));
    }

    // ---------- hiệu ứng ----------

    private void playSfx(Program p, Sfx.Kind kind, int g) {
        String ref = p == null ? "" : kind == Sfx.Kind.INTRO ? p.intro : kind == Sfx.Kind.CHIME ? p.chime : p.outro;
        Sfx.Theme theme = p == null ? Sfx.Theme.DEFAULT : p.theme != null ? p.theme : p.scripts == null && !p.brief ? Sfx.Theme.CONTINUOUS : Sfx.Theme.DEFAULT;
        if (ref != null && ref.startsWith("theme:")) theme = Sfx.Theme.of(ref.substring(6));
        else if (ref != null && !ref.isEmpty()) {
            long max = kind == Sfx.Kind.CHIME ? 3500 : 10_000;
            if (playUri(android.net.Uri.parse(ref), max, g)) return;
            if (stale(g)) return;
        }
        float vol = 0.9f * prefs.sfxGain();
        if (vol <= 0.001f) return;
        Sfx.play(theme, kind, vol, () -> stale(g) || pausedNow());
    }

    private boolean pausedNow() { synchronized (lock) { return paused; } }

    /** Phát âm thanh trên máy (nhạc chuông, tệp người dùng chọn), tối đa max mili giây, nhỏ dần ở cuối. */
    private boolean playUri(android.net.Uri uri, long max, int g) {
        MediaPlayer mp = new MediaPlayer();
        final boolean[] end = {false};
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(this, uri);
            mp.setOnCompletionListener(m -> { synchronized (lock) { end[0] = true; lock.notifyAll(); } });
            mp.setOnErrorListener((m, a, b) -> { synchronized (lock) { end[0] = true; lock.notifyAll(); } return true; });
            mp.prepare();
            float base = prefs.sfxGain();
            if (base <= 0.001f) return true;
            mp.setVolume(base, base);
            synchronized (lock) {
                if (g != gen || !alive || !playing || paused) return true;
                media = mp;
                mp.start();
            }
            long stopAt = System.currentTimeMillis() + max;
            synchronized (lock) {
                while (!end[0]) {
                    if (g != gen || !alive) return true;
                    long left = stopAt - System.currentTimeMillis();
                    if (left <= 0) break;
                    if (left < 700) { float v = base * left / 700f; try { mp.setVolume(v, v); } catch (IllegalStateException ignored) { } }
                    try { lock.wait(60); } catch (InterruptedException e) { return true; }
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            synchronized (lock) { if (media == mp) media = null; }
            try { mp.stop(); } catch (Exception ignored) { }
            try { mp.release(); } catch (Exception ignored) { }
        }
    }

    // ---------- tốc độ ----------

    private volatile float mediaBase = 1f;

    private float voiceRate(Prefs.Voice voice, boolean translated, int chars, int durationMs) {
        return NewsAudioBuffer.baseRate(Online.AI_VOICE.equals(voice.service),
                translated ? prefs.trRate() : prefs.rate(), prefs.onlineSpeed(), prefs.evenVoices(), chars, durationMs);
    }

    /** Người dùng đổi tốc độ phát: áp dụng ngay cho đoạn đang đọc. */
    void speedChanged() {
        MediaPlayer mp;
        synchronized (lock) { mp = media; }
        if (mp != null) {
            try { if (mp.isPlaying()) mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(mediaBase * prefs.playSpeed())); } catch (Exception ignored) { }
        }
        MediaPlayer mp2;
        synchronized (lock) { mp2 = media2; }
        if (mp2 != null) {
            try { if (mp2.isPlaying()) mp2.setPlaybackParams(mp2.getPlaybackParams().setSpeed(media2Base * prefs.playSpeed())); } catch (Exception ignored) { }
        }
        if (tts != null && ttsReady) { try { tts.setSpeechRate(prefs.rate() * prefs.playSpeed()); } catch (RuntimeException ignored) { } }
        TextToSpeech t = trTts;
        if (t != null && trReady) { try { t.setSpeechRate(prefs.trRate() * prefs.playSpeed()); } catch (RuntimeException ignored) { } }
    }

    private static final class WarmSlot {
        final boolean[] end = {false};
        MediaPlayer player;
        File file;
    }

    private WarmSlot warm;

    private void clearWarm() {
        WarmSlot slot = warm;
        warm = null;
        if (slot != null && slot.player != null) {
            try { slot.player.release(); } catch (RuntimeException ignored) { }
        }
    }

    private void warmNext(Future<File> next, int g) {
        synchronized (lock) {
            if (g != gen || !alive) return;
            clearWarm();
            WarmSlot slot = new WarmSlot();
            warm = slot;
            prepare.execute(() -> {
                try {
                    File file = next.get();
                    synchronized (lock) { if (warm != slot || g != gen || !alive) return; }
                    MediaPlayer player = open(file, 1f, slot.end);
                    synchronized (lock) {
                        if (warm == slot && g == gen && alive && !slot.end[0]) {
                            slot.player = player;
                            slot.file = file;
                            return;
                        }
                    }
                    player.release();
                } catch (Exception ignored) { }
            });
        }
    }

    private boolean playFile(File file, Prefs.Voice voice, Seg part, boolean translated, int g, Runnable started) {
        WarmSlot slot;
        synchronized (lock) {
            if (g != gen || !alive || paused) return false;
            if (warm != null && file.equals(warm.file) && !warm.end[0]) {
                slot = warm;
                warm = null;
            } else {
                clearWarm();
                slot = new WarmSlot();
            }
        }
        final boolean[] end = slot.end;
        MediaPlayer mp;
        try {
            mp = slot.player != null ? slot.player : open(file, 1f, end);
        } catch (Exception unavailable) {
            return false;
        }
        try {
            float volume = part.volume;
            mediaBase = voiceRate(voice, translated, part.text == null ? 0 : part.text.length(), mp.getDuration());
            if (volume < 0.999f) mp.setVolume(Math.max(0f, volume), Math.max(0f, volume));
            synchronized (lock) {
                if (gen != g || !alive || paused) return false;
                speed(mp, mediaBase * prefs.playSpeed());
                media = mp;
                mp.start();
            }
            if (started != null) started.run();
            boolean wasPaused = false;
            synchronized (lock) {
                while (!end[0]) {
                    if (g != gen || !alive) return false;
                    if (paused && !wasPaused) { try { mp.pause(); } catch (IllegalStateException ignored) { } wasPaused = true; }
                    if (!paused && wasPaused) { try { speed(mp, mediaBase * prefs.playSpeed()); mp.start(); } catch (IllegalStateException ignored) { } wasPaused = false; }
                    try { lock.wait(200); } catch (InterruptedException e) { return false; }
                }
            }
            return !stale(g);
        } catch (Exception e) {
            return false;
        } finally {
            synchronized (lock) { if (media == mp) media = null; }
            try { mp.release(); } catch (Exception ignored) { }
        }
    }

    // ---------- song ngữ chồng tiếng (bản 2.6) ----------

    private volatile int playingItem;

    /** Âm thanh của một đoạn song ngữ: tệp giọng gốc và các tệp lời dịch (theo thứ tự), mỗi tệp có cờ giọng online. */
    static final class PairFiles {
        File original;
        final List<File> translated = new ArrayList<>();
        final List<Prefs.Voice> voices = new ArrayList<>();
    }

    /** Việc tạo âm thanh cho một đoạn song ngữ (dùng lại nếu đã có, kể cả việc tạo trước). */
    private Future<PairFiles> pairJob(Seg s, Program p, int it, int g) {
        String key = g + "|" + s.key();
        synchronized (pairJobs) {
            Future<PairFiles> f = pairJobs.get(key);
            if (f != null && !(f.isDone() && failed(f))) return f;
            if (pairJobs.size() > 12) pairJobs.clear();
            f = pairPrep.submit(() -> preparePair(s, p, it, g));
            pairJobs.put(key, f);
            return f;
        }
    }

    private static boolean failed(Future<?> f) {
        try { return f.get() == null; } catch (Exception e) { return true; }
    }

    /** Tạo tệp âm thanh cho đoạn gốc (giọng hệ thống tiếng Anh) và lời dịch (giọng online hoặc giọng hệ thống). */
    private PairFiles preparePair(Seg s, Program p, int it, int g) {
        PairFiles out = new PairFiles();
        out.original = systemFile(false, true, s.text, g);
        if (out.original == null) return null;
        Prefs.Voice v = s.scripted ? voiceFor(p, it)
                : (prefs.trTool() == 1 ? prefs.trOnline()
                : (Online.AI_VOICE.equals(prefs.trEngine()) ? aiVoice(prefs.trVoiceName(), prefs.trAiQuality())
                : (Online.ASSISTANT.equals(prefs.trEngine()) ? assistantVoice() : null)));
        if (v == null && s.scripted) {
            if (Online.AI_VOICE.equals(prefs.engine())) v = aiVoice(prefs.voiceVi(), prefs.aiQuality());
            else if (Online.ASSISTANT.equals(prefs.engine())) v = assistantVoice();
        }
        for (String piece : s.pairTr) {
            File f = null;
            if (v != null) {
                f = prepared(p, v, piece);
                if (f == null) {
                    Future<File> job = future(v, piece, g);
                    if (job == null) return null;
                    if (!awaitAudio(job, g)) return null;
                    try { f = job.get(); } catch (Exception e) {
                        synchronized (synth) { synth.remove(v.key() + "|" + piece, job); }
                        f = null;
                    }
                }
            }
            boolean online = f != null;
            if (f == null) f = systemFile(!s.scripted, false, piece, g);
            if (f == null) return null;
            out.translated.add(f);
            out.voices.add(online ? v : null);
        }
        return out;
    }

    /**
     * Giọng hệ thống ghi ra tệp WAV (để phát song song với giọng kia; hai giọng hệ thống không đọc cùng lúc được).
     * tr: dùng giọng hệ thống riêng cho phần dịch; english: giọng tiếng Anh của giọng chính. Tốc độ phát áp dụng khi phát.
     */
    private File systemFile(boolean tr, boolean english, String text, int g) {
        TextToSpeech t;
        boolean ready;
        synchronized (lock) {
            long wait = System.currentTimeMillis() + 8000;
            t = tr ? trTts() : tts;
            while (!(tr ? trReady : ttsReady) && System.currentTimeMillis() < wait && !stale(g)) { try { lock.wait(200); } catch (InterruptedException e) { return null; } }
            ready = tr ? trReady : ttsReady;
        }
        if (!ready) { if (tr) return systemFile(false, false, text, g); return null; }
        File dir = new File(getCacheDir(), "song-ngu");
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        String voice = tr ? prefs.trEngine() + "|" + prefs.trVoiceName() + "|" + prefs.trRate()
                : prefs.engine() + "|" + (english ? prefs.voiceEn() : prefs.voiceVi()) + "|" + prefs.rate() + "|" + prefs.pitch() + "|" + english;
        File f = new File(dir, Online.digest(voice + "|" + text) + ".wav");
        if (f.isFile() && f.length() > 1000) return f;
        trimCache(dir);
        File tmp = new File(dir, f.getName() + ".tam");
        String id = "f" + utterances.incrementAndGet();
        synchronized (synthLock) {
            try {
                if (tr) { applyTrVoice(t); t.setSpeechRate(prefs.trRate()); }
                else { applyVoice(english && prefs.englishVoice()); t.setSpeechRate(prefs.rate()); }
                if (!DocumentRequest.offline(t) || t.synthesizeToFile(text, new Bundle(), tmp, id) != TextToSpeech.SUCCESS) return null;
            } catch (RuntimeException e) { return null; }
        }
        long end = System.currentTimeMillis() + 90_000;
        synchronized (lock) {
            while (!synthDone.contains(id)) {
                if (stale(g) || System.currentTimeMillis() > end) return null;
                try { lock.wait(150); } catch (InterruptedException e) { return null; }
            }
        }
        synthDone.remove(id);
        boolean bad = synthBad.remove(id);
        if (bad || tmp.length() < 1000 || !tmp.renameTo(f)) { //noinspection ResultOfMethodCallIgnored
            tmp.delete(); return null; }
        return f;
    }

    /** Giữ thư mục âm thanh song ngữ dưới khoảng 300 tệp. */
    private static void trimCache(File dir) {
        File[] all = dir.listFiles();
        if (all == null || all.length < 300) return;
        java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < all.length - 200; i++) //noinspection ResultOfMethodCallIgnored
            all[i].delete();
    }

    /** Phát một đoạn song ngữ: giọng gốc bắt đầu, sau khoảng cách lời dịch bắt đầu và hai giọng phát đè lên nhau. */
    private boolean playPair(Seg s, Program p, int it, int g) { return playPair(s, p, it, g, true); }

    private boolean playPair(Seg s, Program p, int it, int g, boolean retry) {
        Future<PairFiles> job = pairJob(s, p, it, g);
        if (!job.isDone()) { buffering = true; changed(); }
        PairFiles files;
        try {
            while (!job.isDone()) {
                if (stale(g)) return false;
                synchronized (lock) { try { lock.wait(150); } catch (InterruptedException e) { return false; } }
            }
            try { files = job.get(); } catch (Exception e) { files = null; }
        } finally { if (buffering) { buffering = false; changed(); } }
        if (stale(g)) return false;
        if (files == null) {
            pairJobs.remove(g + "|" + s.key());
            // Tạm dừng giữa lúc đang tạo (giọng hệ thống bị ngắt): làm lại khi người dùng phát tiếp.
            if (pausedNow()) return false;
            if (retry) return playPair(s, p, it, g, false);
            // Không tạo được tệp: đọc lần lượt như trước (gốc, rồi lời dịch).
            if (!speak(s.text, true, s.volume, g)) return false;
            for (String piece : s.pairTr) {
                boolean ok = s.scripted ? speak(piece, false, s.trVolume, g) : speakTr(piece, s.trVolume, g);
                if (!ok) return false;
            }
            return true;
        }
        return playTwo(files, s, g);
    }

    private MediaPlayer open(File f, float volume, boolean[] end) throws java.io.IOException {
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(f.getPath());
            mp.setOnCompletionListener(m -> { synchronized (lock) { end[0] = true; lock.notifyAll(); } });
            mp.setOnErrorListener((m, a, b) -> { synchronized (lock) { end[0] = true; lock.notifyAll(); } return true; });
            mp.prepare();
            if (volume < 0.999f) mp.setVolume(Math.max(0f, volume), Math.max(0f, volume));
            return mp;
        } catch (java.io.IOException | RuntimeException failure) {
            mp.release();
            throw failure;
        }
    }

    private static void speed(MediaPlayer mp, float speed) {
        try { mp.setPlaybackParams(new PlaybackParams().setSpeed(speed)); } catch (Exception ignored) { }
    }

    /** Hai trình phát chạy song song: A (giọng gốc) từ đầu, B (lời dịch, nhiều tệp nối tiếp) sau khoảng cách. */
    private boolean playTwo(PairFiles files, Seg s, int g) {
        MediaPlayer a = null, b = null;
        boolean[] aEnd = {false};
        boolean[][] bEnd = {{false}};
        int next = 0;
        try {
            a = open(files.original, s.volume, aEnd);
            mediaBase = 1f;
            synchronized (lock) {
                if (g != gen || !alive || !playing || paused) return false;
                media = a;
                speed(a, prefs.playSpeed());
                a.start();
            }
            long heard = 0, last = System.currentTimeMillis();
            boolean wasPaused = false, bDone = files.translated.isEmpty();
            while (true) {
                boolean startB = false, isPaused;
                synchronized (lock) {
                    if (g != gen || !alive) return false;
                    isPaused = paused;
                    long now = System.currentTimeMillis();
                    // Khoảng cách tính theo thời gian người nghe thực sự nghe (không tính lúc tạm dừng), theo tốc độ phát.
                    if (!isPaused) heard += (long) ((now - last) * prefs.playSpeed());
                    last = now;
                    if (aEnd[0] && bDone) break;
                    if (!isPaused && !bDone && (b == null ? heard >= s.gapMs : bEnd[0][0])) startB = true;
                    if (!startB && isPaused == wasPaused) { try { lock.wait(60); } catch (InterruptedException e) { return false; } continue; }
                }
                if (isPaused != wasPaused) {
                    wasPaused = isPaused;
                    for (MediaPlayer m : new MediaPlayer[]{aEnd[0] ? null : a, b == null || bEnd[0][0] ? null : b}) {
                        if (m == null) continue;
                        synchronized (lock) {
                            if (g != gen || !alive || !playing) return false;
                            try {
                                if (paused) m.pause();
                                else {
                                    speed(m, (m == a ? mediaBase : media2Base) * prefs.playSpeed());
                                    m.start();
                                }
                            } catch (IllegalStateException ignored) { }
                        }
                    }
                    continue;
                }
                if (startB) {
                    if (b != null) { synchronized (lock) { media2 = null; } try { b.release(); } catch (Exception ignored) { } b = null; }
                    if (next >= files.translated.size()) { bDone = true; continue; }
                    File f = files.translated.get(next);
                    Prefs.Voice voice = files.voices.get(next);
                    next++;
                    bEnd[0] = new boolean[]{false};
                    try {
                        b = open(f, s.trVolume, bEnd[0]);
                    } catch (Exception e) { bEnd[0][0] = true; continue; }
                    String piece = s.pairTr.get(Math.min(next - 1, s.pairTr.size() - 1));
                    media2Base = voice == null ? 1f : voiceRate(voice, !s.scripted, piece.length(), b.getDuration());
                    synchronized (lock) {
                        while (g == gen && alive && playing && paused) lock.wait();
                        if (g != gen || !alive || !playing) return false;
                        media2 = b;
                        speed(b, media2Base * prefs.playSpeed());
                        b.start();
                    }
                }
            }
            return !stale(g);
        } catch (Exception e) {
            return false;
        } finally {
            synchronized (lock) { if (media == a) media = null; if (media2 == b) media2 = null; }
            if (a != null) { try { a.release(); } catch (Exception ignored) { } }
            if (b != null) { try { b.release(); } catch (Exception ignored) { } }
        }
    }

    private void stopAudio() {
        if (tts != null) tts.stop();
        TextToSpeech t = trTts;
        if (t != null) { try { t.stop(); } catch (RuntimeException ignored) { } }
        MediaPlayer mp, mp2;
        synchronized (lock) { mp = media; mp2 = media2; lock.notifyAll(); }
        if (mp != null) { try { mp.stop(); } catch (IllegalStateException ignored) { } }
        if (mp2 != null) { try { mp2.stop(); } catch (IllegalStateException ignored) { } }
    }

    private void say(String text) {
        status = text;
        changed();
    }

    // ---------- tiêu điểm âm thanh ----------

    private boolean requestFocus() {
        if (audio == null || closing) return false;
        if (ownership.hasFocus()) return true;
        abandonFocus();
        int request = ownership.newRequest();
        AudioFocusRequest next = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(change -> focusChanged(request, change), main).build();
        focus = next;
        boolean granted = audio.requestAudioFocus(next) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (granted) ownership.granted(request);
        else abandonFocus();
        return granted;
    }

    private void focusChanged(int request, int change) {
        if (!ownership.isCurrent(request)) return;
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            abandonFocus();
            pauseAudio();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            ownership.interrupt(request, playing());
            clearHeadset();
            pauseAudio();
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (ownership.granted(request)) resume();
        }
        changed();
    }

    private void abandonFocus() {
        ownership.release();
        clearHeadset();
        AudioFocusRequest old = focus;
        focus = null;
        if (old != null) audio.abandonAudioFocusRequest(old);
        session.setActive(false);
    }

    // ---------- thông báo ----------

    private final Object refreshLock = new Object();
    private boolean refreshQueued;
    /** Gộp các lần cập nhật liên tiếp: hệ thống bỏ qua thông báo cập nhật quá dày, làm nút phát/tạm dừng hiện sai. */
    private final Runnable refresh = () -> {
        synchronized (refreshLock) { refreshQueued = false; }
        refreshShake();
        if (instance == null || closing) { if (listener != null) listener.changed(); return; }
        try {
            updateSession();
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.notify(NOTE, notification());
        } catch (RuntimeException ignored) { }
        if (listener != null) listener.changed();
    };

    private void changed() {
        synchronized (refreshLock) { if (refreshQueued) return; refreshQueued = true; }
        main.postDelayed(refresh, 120);
    }

    private void foreground() {
        coordinator.promoteForeground(DocBaoHost.SVC_NEWS, NOTE, notification());
    }

    private void updateSession() {
        if (!ownsTransport()) {
            session.setPlaybackState(new PlaybackState.Builder().setActions(0)
                    .setState(PlaybackState.STATE_NONE, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f).build());
            session.setActive(false);
            return;
        }
        PlaybackState.Builder b = new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP);
        // Android 13 trở lên vẽ nút điều khiển từ trạng thái phát, không từ các nút của thông báo: thêm Lùi/Tới ở đây.
        b.addCustomAction(new PlaybackState.CustomAction.Builder("back", "Lùi lại", android.R.drawable.ic_media_rew).build());
        b.addCustomAction(new PlaybackState.CustomAction.Builder("forward", "Tua tới", android.R.drawable.ic_media_ff).build());
        boolean on = playing();
        int state = !active() ? PlaybackState.STATE_STOPPED : !on ? PlaybackState.STATE_PAUSED : buffering ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PLAYING;
        b.setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, on ? 1f : 0f);
        session.setPlaybackState(b.build());
        session.setSessionActivity(openPlayer(this));
        Feed.Story s = story();
        android.media.MediaMetadata.Builder m = new android.media.MediaMetadata.Builder();
        Program p = program();
        m.putString(android.media.MediaMetadata.METADATA_KEY_TITLE, s != null ? s.title : p != null ? p.title : "Đọc Báo");
        m.putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, s != null ? s.source : "Đọc Báo");
        session.setMetadata(m.build());
        session.setActive(true);
    }

    private PendingIntent action(String a, int code) {
        return PendingIntent.getService(this, 16000 + code, DocBaoHost.serviceIntent(this, DocBaoHost.SVC_NEWS).setAction(a), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static final String EXTRA_PLAYER = "vn.docbao.OPEN_PLAYER";

    /** Chạm vào thông báo hay trình phát của hệ thống: mở Đọc Báo đúng màn hình bài báo, bản tin đang phát. */
    static PendingIntent openPlayer(Context c) {
        NewsService service = get();
        Program p = service == null ? null : service.program();
        if (p != null && p.utilityScreen != null) {
            Intent utility = DocBaoHost.activityIntent(c, p.utilityScreen).setAction(EXTRA_PLAYER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            return PendingIntent.getActivity(c, 16016, utility, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        }
        Intent i = DocBaoHost.activityIntent(c, DocBaoActivity.class).setAction(EXTRA_PLAYER).putExtra(EXTRA_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 16001, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification notification() {
        Feed.Story s = story();
        Program p = program();
        String title = s != null ? s.title : p != null ? p.title : "Đọc Báo";
        String text = status.isEmpty() ? "Đọc Báo" : status;
        if (sleepAt > 0) text += " · tắt lúc " + new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(sleepAt));
        PendingIntent open = openPlayer(this);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        boolean on = playing();
        b.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(on)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setDeleteIntent(action(EXIT, 9));
        if (ownsTransport()) b.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Bài trước", action(PREV, 2)).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_rew, "Lùi lại", action(BACK, 3)).build())
                .addAction(new Notification.Action.Builder(on ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, on ? "Tạm dừng" : "Phát", action(TOGGLE, 4)).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_ff, "Tua tới", action(FORWARD, 5)).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Bài sau", action(NEXT, 6)).build())
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 2, 4));
        return b.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,
                "Đóng", action(EXIT, 8)).build()).build();
    }
}
