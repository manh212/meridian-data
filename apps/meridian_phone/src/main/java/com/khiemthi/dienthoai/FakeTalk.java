package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.Manifest;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Phần đối thoại của Trợ lý cuộc gọi giả sau khi bạn nghe máy:
 * - Dùng trực tiếp giọng riêng Kokoro-Vietnamese của Trợ lý Meridian (dựng sẵn WAV vào bộ đệm để phản hồi tức thì).
 * - Chạy 100% ngoại tuyến lúc đang gọi (không gọi AI lúc đang nghe máy nên không bị trễ mạng).
 * - Xử lý linh hoạt các ý đồng ý / cảm ơn / chào tạm biệt và câu tiếp mạch tự nhiên khi nghe chưa rõ.
 */
final class FakeTalk {
    interface Host {
        /** The caller hangs up. */
        void remoteHangUp();
        boolean muted();
    }

    private static final int MAX_ERRORS = 6;

    private final Context ctx;
    private final FakeCalls.Call call;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private TextToSpeech tts;
    private boolean ttsReady, stopped, speaking;
    private Runnable afterSpeech;
    private SpeechRecognizer recognizer;
    private boolean onDevice;
    private long listenStart;
    private int silences, errors, utterance, ttsWaits, missCount;
    private int lastMatched = -1;
    private final PhoneVoice.Player line = new PhoneVoice.Player(main);
    private final Map<String, Runnable> synthDone = new HashMap<>();
    private int job;
    private volatile int sodaSession;
    private boolean sodaFailed;
    private int sodaEmptyCount;
    private boolean speechDetectedInRecognizer;
    private boolean reminderConfirmed, reminderSnoozed;

    boolean isReminderConfirmed() { return reminderConfirmed; }
    boolean isReminderSnoozed() { return reminderSnoozed; }

    FakeTalk(Context ctx, FakeCalls.Call call, Host host) {
        this.ctx = ctx.getApplicationContext();
        this.call = call;
        this.host = host;
        restoreBeeps(this.ctx);
        if (!ReaderAccess.enabled(this.ctx)) { stopped = true; return; }
        tidyVoiceCache(this.ctx);
        prewarm(this.ctx, this.call);
        if (!PhoneHost.isAssistantVoiceAvailable(this.ctx)) startTts();
    }

    /** Dựng trước toàn bộ WAV giọng Trợ lý Kokoro cho kịch bản trên luồng nền để khi gọi phát tức thì. */
    static void prewarm(Context ctx, FakeCalls.Call call) {
        if (ctx == null || call == null) return;
        final Context app = ctx.getApplicationContext();
        if (!PhoneHost.isAssistantVoiceAvailable(app)) return;
        final List<String> texts = new ArrayList<>();
        if (call.opening != null && !call.opening.trim().isEmpty()) texts.add(call.opening.trim());
        for (FakeScript.Pair p : call.pairs) {
            if (p.line == 0 && p.reply != null && !p.reply.trim().isEmpty()) texts.add(p.reply.trim());
        }
        if (call.notUnderstood != null && !call.notUnderstood.trim().isEmpty()) texts.add(call.notUnderstood.trim());
        if (call.silencePrompt != null && !call.silencePrompt.trim().isEmpty()) texts.add(call.silencePrompt.trim());
        if (texts.isEmpty()) return;
        final float rate = call.rate;
        new Thread(() -> {
            File dir = new File(app.getCacheDir(), "phone_voice");
            if (!dir.isDirectory()) //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            for (String t : texts) {
                File wav = assistantCacheFile(dir, rate, t);
                if (wav.length() <= 44) {
                    PhoneHost.synthesizeAssistantVoiceToWav(app, t, wav, rate);
                }
            }
        }, "fake-call-prewarm").start();
    }

    private static File assistantCacheFile(File dir, float rate, String text) {
        String key = "assistant_" + Integer.toHexString((rate + "|" + text).hashCode());
        return new File(dir, key + ".wav");
    }

    /** The caller's voice goes through the phone line (not "Tự nhiên"). */
    private boolean throughLine() { return call.sound != PhoneLineDsp.NATURAL; }

    boolean talks() { return true; }

    /** You answered. */
    void start() {
        if (!ReaderAccess.enabled(ctx)) { stop(); return; }
        if (talks()) FakeTalkService.start(ctx);
        main.postDelayed(() -> {
            if (!call.lines.isEmpty()) {
                playLines(0);
            } else if (talks() && call.opening != null && !call.opening.trim().isEmpty()) {
                say(call.opening.trim(), this::listen);
            } else {
                playLines(0);
            }
        }, call.wait * 1000L);
    }

    void stop() {
        stopped = true;
        job++;
        sodaSession++;
        main.removeCallbacksAndMessages(null);
        releasePlayer();
        line.stop();
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception ignored) {} tts = null; }
        if (recognizer != null) { try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) {} recognizer = null; }
        FakeTalkService.stop(ctx);
        if (live == this) live = null;
        restoreBeeps(ctx);
    }

    // ---------- no beeps when the microphone opens and closes ----------

    private static final String BEEPS = "fake_talk_beeps";
    private static volatile FakeTalk live;

    private void muteBeeps() {
        SharedPreferences p = ctx.getSharedPreferences(BEEPS, Context.MODE_PRIVATE);
        live = this;
        if (p.contains("muted")) return;
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        int[] streams = Build.VERSION.SDK_INT >= 26
                ? new int[]{AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION}
                : new int[]{AudioManager.STREAM_SYSTEM};
        StringBuilder muted = new StringBuilder();
        for (int st : streams) {
            try {
                if (am.isStreamMute(st)) continue;
                am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0);
                if (am.isStreamMute(st)) muted.append(muted.length() > 0 ? "," : "").append(st);
            } catch (Exception ignored) {}
        }
        p.edit().putString("muted", muted.toString()).apply();
    }

    static void restoreBeeps(Context ctx) {
        if (live != null) return;
        SharedPreferences p = ctx.getSharedPreferences(BEEPS, Context.MODE_PRIVATE);
        String muted = p.getString("muted", null);
        if (muted == null) return;
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) for (String st : muted.split(",")) {
            if (st.isEmpty()) continue;
            try { am.adjustStreamVolume(Integer.parseInt(st), AudioManager.ADJUST_UNMUTE, 0); } catch (Exception ignored) {}
        }
        p.edit().remove("muted").apply();
    }

    // ---------- the opening sentences (and all of "Chỉ nói") ----------

    private void playLines(int index) {
        if (stopped) return;
        if (index >= call.lines.size()) {
            if (talks()) {
                if (call.lines.isEmpty() && call.opening != null && !call.opening.trim().isEmpty()) {
                    say(call.opening.trim(), this::listen);
                } else {
                    listen();
                }
                return;
            }
            if (call.loop && !call.lines.isEmpty()) { playLines(0); return; }
            if (call.length <= 0) main.postDelayed(host::remoteHangUp, 1500);
            return;
        }
        FakeCalls.Ref ref = call.lines.get(index);
        boolean last = index == call.lines.size() - 1;
        long gap = last && talks() ? 0 : ref.gap * 1000L;
        playLine(ref.line, () -> main.postDelayed(() -> playLines(index + 1), gap));
    }

    private void playLine(int lineId, Runnable then) {
        FakeCalls.Line line = FakeCalls.line(ctx, lineId);
        if (line == null || line.file.isEmpty() || !new File(line.file).exists()) { then.run(); return; }
        if (throughLine()) { playThroughLine(line.file, line.volume, then); return; }
        try {
            releasePlayer();
            speaking = true;
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(line.file);
            player.setVolume(line.volume, line.volume);
            player.setOnCompletionListener(mp -> { speaking = false; then.run(); });
            player.setOnErrorListener((mp, w, x) -> { speaking = false; then.run(); return true; });
            player.prepare();
            player.start();
        } catch (Exception e) {
            speaking = false;
            then.run();
        }
    }

    /** Reads the sound, passes it through the phone line away from the main thread, then plays it. */
    private void playThroughLine(String file, float volume, Runnable then) {
        releasePlayer();
        line.stop();
        speaking = true;
        int mine = ++job;
        long seed = file.hashCode();
        new Thread(() -> {
            PhoneLineDsp.Pcm in = PhoneVoice.decode(file);
            PhoneLineDsp.Pcm out = in == null ? null : PhoneLineDsp.process(in.data, in.rate, call.sound, seed);
            main.post(() -> {
                if (stopped || mine != job) return;
                Runnable finish = () -> { speaking = false; then.run(); };
                if (out == null || !line.play(out, AudioAttributes.USAGE_VOICE_COMMUNICATION, volume, finish)) finish.run();
            });
        }).start();
    }

    private void releasePlayer() {
        if (player != null) { try { player.stop(); } catch (Exception ignored) {} player.release(); player = null; }
    }

    // ---------- the caller's voice (Meridian Assistant Kokoro first, default TTS fallback) ----------

    private void startTts() {
        if (tts != null) return;
        TextToSpeech.OnInitListener init = status -> main.post(() -> {
            if (tts == null || status != TextToSpeech.SUCCESS) return;
            ttsReady = true;
            try {
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                tts.setLanguage(new Locale("vi", "VN"));
                tts.setSpeechRate(call.rate);
                tts.setPitch(call.pitch);
            } catch (Exception ignored) {}
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { main.post(() -> ended(id)); }
                @Override @SuppressWarnings("deprecation") public void onError(String id) { main.post(() -> ended(id)); }
                @Override public void onError(String id, int code) { main.post(() -> ended(id)); }
            });
        });
        tts = new TextToSpeech(ctx, init);
    }

    private void say(String text, Runnable then) {
        if (stopped) return;
        if (text == null || text.trim().isEmpty()) { then.run(); return; }
        if (PhoneHost.isAssistantVoiceAvailable(ctx)) {
            sayWithAssistantVoice(text.trim(), then);
            return;
        }
        sayWithFallbackTts(text.trim(), then);
    }

    /** Phát lời thoại bằng chính giọng Trợ lý Meridian (Kokoro-Vietnamese), ưu tiên WAV đã dựng sẵn. */
    private void sayWithAssistantVoice(String text, Runnable then) {
        speaking = true;
        int mine = ++job;
        File dir = new File(ctx.getCacheDir(), "phone_voice");
        if (!dir.isDirectory()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        File wav = assistantCacheFile(dir, call.rate, text);
        if (wav.length() > 44) {
            playThroughLine(wav.getAbsolutePath(), call.volume, () -> main.postDelayed(then, 200));
            return;
        }
        new Thread(() -> {
            boolean ok = PhoneHost.synthesizeAssistantVoiceToWav(ctx, text, wav, call.rate);
            main.post(() -> {
                if (stopped || mine != job) return;
                if (ok && wav.length() > 44) {
                    playThroughLine(wav.getAbsolutePath(), call.volume, () -> main.postDelayed(then, 200));
                } else {
                    speaking = false;
                    sayWithFallbackTts(text, then);
                }
            });
        }).start();
    }

    private void sayWithFallbackTts(String text, Runnable then) {
        if (stopped) return;
        if (tts == null) startTts();
        if (!ttsReady) {
            if (ttsWaits++ < 20) { main.postDelayed(() -> sayWithFallbackTts(text, then), 250); return; }
            then.run();
            return;
        }
        if (throughLine()) { sayThroughLine(text, then); return; }
        utterance++;
        String id = "fake" + utterance;
        afterSpeech = then;
        speaking = true;
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, call.volume);
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) spoke(id);
    }

    private void ended(String id) {
        Runnable r = synthDone.remove(id);
        if (r != null) r.run();
        else spoke(id);
    }

    private void sayThroughLine(String text, Runnable then) {
        speaking = true;
        File dir = new File(ctx.getCacheDir(), "phone_voice");
        if (!dir.isDirectory() && !dir.mkdirs()) { speaking = false; then.run(); return; }
        String key = Integer.toHexString((call.rate + "|" + call.pitch + "|" + text).hashCode());
        File wav = new File(dir, key + ".wav");
        Runnable play = () -> {
            if (stopped) return;
            if (wav.length() > 44) playThroughLine(wav.getAbsolutePath(), call.volume, () -> main.postDelayed(then, 200));
            else { speaking = false; main.postDelayed(then, 200); }
        };
        if (wav.length() > 44) { play.run(); return; }
        utterance++;
        String id = "synth" + utterance;
        synthDone.put(id, play);
        int r;
        try { r = tts.synthesizeToFile(text, new Bundle(), wav, id); } catch (Exception e) { r = TextToSpeech.ERROR; }
        if (r != TextToSpeech.SUCCESS) { synthDone.remove(id); speaking = false; then.run(); }
    }

    static void tidyVoiceCache(Context ctx) {
        File[] old = new File(ctx.getCacheDir(), "phone_voice").listFiles();
        if (old == null) return;
        long week = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        for (File f : old) if (f.lastModified() < week) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    private void spoke(String id) {
        if (!("fake" + utterance).equals(id) || afterSpeech == null) return;
        speaking = false;
        Runnable r = afterSpeech;
        afterSpeech = null;
        if (!stopped) main.postDelayed(r, 200);
    }

    private void answer(FakeScript.Pair p, Runnable then) {
        if (p.line != 0 && FakeCalls.line(ctx, p.line) != null) playLine(p.line, then);
        else say(p.reply, then);
    }

    // ---------- listening ----------

    private void listen() {
        if (!ReaderAccess.enabled(ctx)) { stop(); return; }
        if (stopped) return;
        if (host.muted()) { listenStart = listenStart == 0 ? System.currentTimeMillis() : listenStart; main.postDelayed(this::mutedTick, 1000); return; }
        if (!sodaFailed && PhoneHost.isOfflineSodaAvailable(ctx)
                && ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            listenWithSoda();
            return;
        }
        listenWithSpeechRecognizer();
    }

    /** Nghe giọng nói người dùng hoàn toàn ngoại tuyến bằng SODA của Meridian (không tiếng bíp hệ thống). */
    private void listenWithSoda() {
        if (!ReaderAccess.enabled(ctx)) { stop(); return; }
        if (stopped) return;
        if (listenStart == 0) listenStart = System.currentTimeMillis();
        final int session = ++sodaSession;
        final long silenceBudgetMs = Math.max(4, call.silence) * 1000L;
        new Thread(() -> {
            final int sampleRate = 16000;
            int minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 3200;
            AudioRecord rec = null;
            try {
                rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, sampleRate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf * 2, 6400));
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    rec.release();
                    rec = new AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf * 2, 6400));
                }
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    main.post(() -> { if (!stopped && session == sodaSession) { sodaFailed = true; listenWithSpeechRecognizer(); } });
                    return;
                }
                if (session != sodaSession || !ReaderAccess.enabled(ctx)) return;
                rec.startRecording();
                ByteArrayOutputStream pcm = new ByteArrayOutputStream();
                byte[] buf = new byte[1600]; // 50ms chunks at 16kHz 16-bit mono
                boolean speechStarted = false;
                long startMs = System.currentTimeMillis();
                long speechStartMs = 0;
                long lastVoiceMs = startMs;
                final double voiceRmsThreshold = 260.0;
                final long trailingSilenceMs = 1150L;
                final long maxSpeechMs = 8000L;

                while (!stopped && session == sodaSession) {
                    if (host.muted()) {
                        main.post(() -> { if (!stopped && session == sodaSession) main.postDelayed(this::mutedTick, 500); });
                        return;
                    }
                    int read = rec.read(buf, 0, buf.length);
                    if (read <= 0) continue;
                    double sumSq = 0;
                    int samples = read / 2;
                    for (int i = 0; i + 1 < read; i += 2) {
                        short v = (short) ((buf[i] & 0xff) | (buf[i + 1] << 8));
                        sumSq += (double) v * v;
                    }
                    double rms = samples > 0 ? Math.sqrt(sumSq / samples) : 0;
                    long now = System.currentTimeMillis();
                    if (rms >= voiceRmsThreshold) {
                        if (!speechStarted) {
                            speechStarted = true;
                            speechStartMs = now;
                        }
                        lastVoiceMs = now;
                    }
                    if (speechStarted) {
                        pcm.write(buf, 0, read);
                        if (now - lastVoiceMs >= trailingSilenceMs || now - speechStartMs >= maxSpeechMs) break;
                    } else if (now - startMs >= silenceBudgetMs) {
                        break;
                    }
                }
                try { rec.stop(); } catch (Exception ignored) {}
                if (stopped || session != sodaSession) return;

                byte[] captured = pcm.toByteArray();
                if (!speechStarted || captured.length < 3200) {
                    main.post(() -> {
                        if (stopped || session != sodaSession) return;
                        if (System.currentTimeMillis() - listenStart >= silenceBudgetMs) silent();
                        else main.postDelayed(FakeTalk.this::listen, 150);
                    });
                    return;
                }
                String recognized = PhoneHost.transcribePcmWithSoda(ctx, captured);
                main.post(() -> {
                    if (stopped || session != sodaSession) return;
                    if (recognized != null && !recognized.trim().isEmpty()) {
                        errors = 0;
                        sodaEmptyCount = 0;
                        heardYou(Collections.singletonList(recognized.trim()));
                    } else {
                        // Người dùng đã có tiếng nói nhưng SODA trả về rỗng: chuyển sang SpeechRecognizer thay vì im lặng mãi.
                        sodaEmptyCount++;
                        if (sodaEmptyCount >= 2) {
                            sodaFailed = true;
                            say(FakeScript.naturalFallback(call.notUnderstood, missCount++), FakeTalk.this::listenWithSpeechRecognizer);
                        } else if (System.currentTimeMillis() - listenStart >= silenceBudgetMs) {
                            silent();
                        } else {
                            say(FakeScript.naturalFallback(call.notUnderstood, missCount++), FakeTalk.this::listen);
                        }
                    }
                });
            } catch (Throwable t) {
                main.post(() -> {
                    if (!stopped && session == sodaSession) {
                        sodaFailed = true;
                        listenWithSpeechRecognizer();
                    }
                });
            } finally {
                if (rec != null) {
                    try { rec.release(); } catch (Exception ignored) {}
                }
            }
        }, "fake-talk-soda").start();
    }

    private void listenWithSpeechRecognizer() {
        if (!ReaderAccess.enabled(ctx)) { stop(); return; }
        if (stopped) return;
        if (host.muted()) { listenStart = listenStart == 0 ? System.currentTimeMillis() : listenStart; main.postDelayed(this::mutedTick, 1000); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { noRecognizer(); return; }
        if (recognizer == null) {
            try {
                onDevice = Build.VERSION.SDK_INT >= 33 && !onDeviceFailed && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx);
                recognizer = onDevice && Build.VERSION.SDK_INT >= 33 ? SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) : SpeechRecognizer.createSpeechRecognizer(ctx);
                recognizer.setRecognitionListener(listener);
            } catch (Exception e) { noRecognizer(); return; }
        }
        if (listenStart == 0) listenStart = System.currentTimeMillis();
        muteBeeps();
        speechDetectedInRecognizer = false;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName())
                .putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 1200L);
        if (onDevice) {
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        }
        try { recognizer.startListening(i); } catch (Exception e) { retry(); }
    }

    private boolean onDeviceFailed;

    private void mutedTick() {
        if (stopped) return;
        if (!host.muted()) { listen(); return; }
        if (System.currentTimeMillis() - listenStart >= call.silence * 1000L) silent();
        else main.postDelayed(this::mutedTick, 1000);
    }

    private void retry() {
        if (stopped) return;
        if (++errors > MAX_ERRORS) { noRecognizer(); return; }
        if (recognizer != null) { try { recognizer.destroy(); } catch (Exception ignored) {} recognizer = null; }
        main.postDelayed(this::listen, 600);
    }

    private void noRecognizer() {
        if (stopped) return;
        say("Sóng bên này hơi yếu nên mình không nghe rõ lắm, để mình nhắn tin cho bạn sau nhé.",
                () -> { if (call.length <= 0) main.postDelayed(host::remoteHangUp, 1200); });
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle params) {}
        @Override public void onBeginningOfSpeech() { speechDetectedInRecognizer = true; }
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onPartialResults(Bundle partialResults) {}
        @Override public void onEvent(int eventType, Bundle params) {}

        @Override public void onError(int error) {
            if (stopped || speaking) return;
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                errors = 0;
                boolean hadSpeech = speechDetectedInRecognizer;
                speechDetectedInRecognizer = false;
                if (hadSpeech && error == SpeechRecognizer.ERROR_NO_MATCH) {
                    listenStart = 0;
                    say(FakeScript.naturalFallback(call.notUnderstood, missCount++), FakeTalk.this::listen);
                    return;
                }
                if (System.currentTimeMillis() - listenStart >= call.silence * 1000L) silent();
                else main.postDelayed(FakeTalk.this::listen, 150);
                return;
            }
            if (onDevice) {
                onDeviceFailed = true;
            }
            retry();
        }

        @Override public void onResults(Bundle results) {
            if (stopped) return;
            ArrayList<String> heard = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (heard == null || heard.isEmpty() || heard.get(0).trim().isEmpty()) { onError(SpeechRecognizer.ERROR_NO_MATCH); return; }
            errors = 0;
            heardYou(heard);
        }
    };

    private void silent() {
        listenStart = 0;
        silences++;
        String prompt = FakeScript.naturalSilence(call.silencePrompt, silences);
        if (silences >= 3) {
            say(prompt, () -> main.postDelayed(host::remoteHangUp, 800));
        } else {
            say(prompt, this::listen);
        }
    }

    private void heardYou(List<String> heard) {
        if (!ReaderAccess.enabled(ctx)) { stop(); return; }
        listenStart = 0;
        silences = 0;
        script(heard);
    }

    private void script(List<String> heard) {
        if (call.reminderMode && handleReminderIntent(heard)) return;
        int i = FakeScript.match(call.pairs, heard, lastMatched);
        if (i >= 0) {
            lastMatched = i;
            missCount = 0;
            FakeScript.Pair p = call.pairs.get(i);
            answer(p, () -> { if (p.hangUp) main.postDelayed(host::remoteHangUp, 800); else listen(); });
            return;
        }
        FakeScript.Pair common = FakeScript.universalReply(heard);
        if (common != null) {
            missCount = 0;
            say(common.reply, () -> { if (common.hangUp) main.postDelayed(host::remoteHangUp, 800); else listen(); });
            return;
        }
        // Không khớp từ khóa cố định: thử nhờ AI Meridian trả lời tự nhiên (tối đa 4.5 giây), nếu ngoại tuyến/lỗi thì nói ngay câu tiếp mạch.
        final String primaryUtterance = (heard != null && !heard.isEmpty()) ? heard.get(0) : "";
        final int mine = ++job;
        speaking = true;
        new Thread(() -> {
            String aiReply = FakeAi.replyInCall(ctx, call.name, call.opening, primaryUtterance);
            main.post(() -> {
                if (stopped || mine != job) return;
                speaking = false;
                if (aiReply != null && !aiReply.trim().isEmpty()) {
                    missCount = 0;
                    say(aiReply.trim(), this::listen);
                } else {
                    String fallback = FakeScript.naturalFallback(call.notUnderstood, missCount++);
                    say(fallback, this::listen);
                }
            });
        }, "fake-talk-ai-fallback").start();
    }

    /** Chế độ nhắc việc tương tác có xác nhận: nhận diện đã xong / chưa xong để đánh dấu hoàn thành hoặc hẹn gọi lại. */
    private boolean handleReminderIntent(List<String> heard) {
        if (heard == null || heard.isEmpty()) return false;
        StringBuilder joined = new StringBuilder();
        for (String h : heard) if (h != null) joined.append(' ').append(MainActivity.fold(h));
        String t = joined.toString();

        String[] deferKeys = {"chua uong", "chua lam", "chua xong", "chua", "quen", "chut nua", "ti nua", "lat nua", "doi chut", "nhac lai", "ban qua", "chua kip"};
        for (String k : deferKeys) {
            if (t.contains(k)) {
                reminderSnoozed = true;
                int mins = Math.max(1, call.reminderSnoozeMin);
                if (call.id > 0) FakeCalls.scheduleReminderSnooze(ctx, call, mins);
                say("Được rồi, mình sẽ gọi nhắc lại sau " + mins + " phút nữa nhé. Nhớ đừng quên đấy!",
                        () -> main.postDelayed(host::remoteHangUp, 800));
                return true;
            }
        }
        String[] doneKeys = {"uong roi", "xong roi", "lam roi", "da uong", "da lam", "da xong", "hoan thanh", "vua uong", "vua lam", "roi a", "roi nhe", "xong ca roi"};
        for (String k : doneKeys) {
            if (t.contains(k)) {
                reminderConfirmed = true;
                call.lastConfirmedAt = System.currentTimeMillis();
                call.attempts = 0;
                if (call.id > 0) {
                    FakeCalls.put(ctx, call);
                    FakeCalls.cancelRedial(ctx, call.id);
                }
                say("Rất tốt, mình đã đánh dấu hoàn thành rồi nhé. Chúc bạn một ngày khỏe mạnh!",
                        () -> main.postDelayed(host::remoteHangUp, 800));
                return true;
            }
        }
        return false;
    }
}
