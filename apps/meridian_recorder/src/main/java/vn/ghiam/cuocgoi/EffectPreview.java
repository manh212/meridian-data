package vn.ghiam.cuocgoi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** A private draft. Only an explicit preview starts playback; only Save publishes the draft. */
final class EffectPreview {
    interface Save { void copy(EditOptions options); }
    private static final long SEGMENT = 30000L;
    private static final int[] STRENGTH = {0,25,50,75,100};
    private static final int[] VOLUME = {0,25,50,75,100,125,150};
    private static final float[] SPEED = {.75f,1f,1.25f,1.5f,2f};
    private final Activity activity;
    private final String id;
    private final EditOptions draft;
    private final Save save;
    private final RecorderAppearance theme;
    private final LinearLayout controls;
    private final AlertDialog dialog;
    private final TextView status;
    private final Button voice, equalizer, strength, volume, listen, saveCopy, previous, next, speed;
    private final AudioManager audio;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private AlertDialog picker;
    private Future<?> job;
    private MediaPlayer player;
    private File playingFile;
    private long start;
    private int generation, speedIndex = 1;
    private boolean closed, prepared, registered;
    private final AudioManager.OnAudioFocusChangeListener focus = change -> {
        if (change < 0) ui.post(this::pause);
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(); }
    };

    EffectPreview(Activity owner, String source, EditOptions options, Save saver) {
        activity = owner;
        id = source;
        draft = options.copy();
        start = draft.startMs;
        save = saver;
        theme = new RecorderAppearance(owner);
        audio = (AudioManager) owner.getSystemService(Context.AUDIO_SERVICE);
        ScrollView scroll = new ScrollView(owner);
        controls = new LinearLayout(owner);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(theme.dp(12),0,theme.dp(12),theme.dp(8));
        controls.setBackgroundColor(theme.background);
        scroll.addView(controls);
        voice = button(() -> choose("Hiệu ứng giọng", FunnySounds.VOICES, draft.funnyVoice, i -> draft.funnyVoice = i));
        equalizer = button(() -> choose("Cân bằng âm nhạc", FunnySounds.MUSIC, draft.funnyMusic, i -> draft.funnyMusic = i));
        strength = button(() -> amount("Mức hiệu ứng giọng",STRENGTH,draft.funnyStrength,i -> draft.funnyStrength=i));
        volume = button(() -> amount("Âm lượng giọng",VOLUME,draft.funnyVoiceVolume,i -> draft.funnyVoiceVolume=i));
        status = new TextView(owner);
        status.setTextColor(theme.ink);
        status.setTextSize(16);
        status.setPadding(theme.dp(8),theme.dp(6),theme.dp(8),theme.dp(6));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        controls.addView(status);
        listen = button(this::toggle);
        previous = button(() -> segment(-1));
        next = button(() -> segment(1));
        speed = button(this::chooseSpeed);
        button(() -> seek(-10000)).setText("Lùi 10 giây khi nghe thử");
        button(() -> seek(10000)).setText("Tới 10 giây khi nghe thử");
        button(this::reset).setText("Bỏ hiệu ứng giọng và cân bằng");
        saveCopy = button(this::commit);
        saveCopy.setText("Lưu toàn bộ khoảng đã chọn thành bản mới");
        dialog = new AlertDialog.Builder(owner).setTitle("Âm thanh vui nhộn")
            .setView(scroll).setNegativeButton("Đóng",null).create();
        dialog.setOnDismissListener(d -> close());
        refresh();
    }

    void show() {
        if (!allowed()) { close(); return; }
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);
        else activity.registerReceiver(noisy,filter);
        registered = true;
        dialog.show();
    }

    private boolean allowed() {
        return !closed && !activity.isFinishing() && !activity.isDestroyed()
            && !RecordService.starting && !RecordService.recording && MediaEditor.effectsAllowed(activity,id);
    }

    private Button button(Runnable action) {
        Button b = new Button(activity);
        theme.button(b,false);
        b.setOnClickListener(v -> { if (allowed()) action.run(); else close(); });
        controls.addView(b,new LinearLayout.LayoutParams(-1,-2));
        return b;
    }

    private interface Select { void set(int i); }
    private void choose(String title, String[] names, int index, Select apply) {
        pause();
        picker = new AlertDialog.Builder(activity).setTitle(title)
            .setSingleChoiceItems(names,index,(d,i) -> {
                d.dismiss();
                if (!allowed()) { close(); return; }
                apply.set(i);
                refresh();
            }).setNegativeButton("Đóng",null).show();
    }

    private void amount(String label, int[] values, int current, Select apply) {
        String[] names = new String[values.length];
        int selected = 0;
        for (int i=0; i<values.length; i++) {
            names[i] = values[i]+"%";
            if (values[i] == current) selected = i;
        }
        choose(label,names,selected,i -> apply.set(values[i]));
    }

    private void chooseSpeed() {
        String[] labels = new String[SPEED.length];
        for(int i=0; i<labels.length; i++) labels[i]=SPEED[i]+" lần";
        choose("Tốc độ nghe thử, không thay đổi bản lưu",labels,speedIndex,i -> speedIndex=i);
    }

    private void segment(int direction) {
        long target = start + direction * SEGMENT;
        if (target >= draft.startMs && target < draft.endMs) { start=target; refresh(); }
    }

    private void reset() {
        draft.funnyVoice = draft.funnyMusic = 0;
        draft.funnyStrength = draft.funnyVoiceVolume = 100;
        refresh();
    }

    private void refresh() {
        stop();
        voice.setText("Hiệu ứng giọng: "+FunnySounds.VOICES[draft.funnyVoice]);
        equalizer.setText("Cân bằng âm nhạc: "+FunnySounds.MUSIC[draft.funnyMusic]);
        strength.setText("Mức hiệu ứng giọng: "+draft.funnyStrength+"%");
        volume.setText("Âm lượng giọng: "+draft.funnyVoiceVolume+"%");
        speed.setText("Tốc độ nghe thử: "+SPEED[speedIndex]+" lần");
        previous.setText("Đoạn trước");
        next.setText("Đoạn tiếp theo");
        previous.setEnabled(start > draft.startMs);
        next.setEnabled(start+SEGMENT < draft.endMs);
        status.setText("Nghe thử từ giây "+start/1000+" đến giây "+Math.min(start+SEGMENT,draft.endMs)/1000
            +". Chọn hiệu ứng rồi bấm Nghe thử trước khi lưu bản mới. Bản gốc được giữ nguyên.");
        listen.setText("Nghe thử");
        saveCopy.setEnabled(false);
    }

    private void commit() {
        if (!allowed() || !saveCopy.isEnabled()) return;
        EditOptions snapshot = draft.copy();
        close();
        save.copy(snapshot);
    }

    private void toggle() {
        if (prepared && player!=null) {
            if (player.isPlaying()) pause(); else play();
            return;
        }
        if (job!=null) { refresh(); return; }
        int token = ++generation;
        EditOptions options = draft.copy();
        long from=start, until=Math.min(draft.endMs,start+SEGMENT);
        if (options.reverse) {
            until=options.endMs-(start-options.startMs);
            from=Math.max(options.startMs,until-SEGMENT);
        }
        final long first=from, last=until;
        status.setText("Đang chuẩn bị đoạn nghe thử");
        listen.setText("Hủy nghe thử");
        job=worker.submit(() -> render(token, options, first, last));
    }

    private static void erase(File file) {
        if (file != null) file.delete();
    }

    private void render(int token, EditOptions options, long from, long until) {
        File folder = new File(activity.getCacheDir(),"editing-preview-"+UUID.randomUUID());
        File source = new File(folder,"source.wav"), output=new File(folder,"preview.wav");
        boolean posted=false;
        try {
            if (!MediaEditor.effectsAllowed(activity,id) || !folder.mkdir()
                    || folder.getUsableSpace()<32*1024*1024L) throw new IOException();
            // Never request a decrypted session file, even if a PIN was entered recently.
            File input = new RecordingStore(activity).media(id);
            if (input.getName().endsWith(".vault")
                    || EditAudioCodec.decode(input,source,from,until)==null) throw new IOException();
            options.removeStartMs-=from;
            options.removeEndMs-=from;
            MediaEditor.process(source,output,0,until-from,options);
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (output.length()<=44) throw new IOException();
            posted=ui.post(() -> prepare(token,output));
        } catch (Exception error) {
            ui.post(() -> { if(!closed && token==generation) failed(); });
        } finally {
            erase(source);
            erase(new File(folder,"stretched.wav"));
            if (!posted) { erase(output); erase(folder); }
        }
    }

    private void prepare(int token, File file) {
        if (closed || token != generation || !allowed()) {
            erase(file); erase(file.getParentFile());
            if (!closed && token==generation) close();
            return;
        }
        playingFile=file;
        try {
            player=new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(file.getAbsolutePath());
            player.setOnPreparedListener(p -> {
                if (p!=player || token!=generation) return;
                prepared=true;
                play();
            });
            player.setOnCompletionListener(p -> {
                if (p==player) {
                    stop();
                    status.setText("Đã nghe hết đoạn thử");
                    listen.setText("Nghe lại");
                }
            });
            player.setOnErrorListener((p,what,extra) -> { if (p==player) failed(); return true; });
            player.prepareAsync();
        } catch (Exception e) { failed(); }
    }

    private void play() {
        if(!allowed()) { close(); return; }
        try {
            if (audio.requestAudioFocus(focus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                status.setText("Âm thanh đang được sử dụng. Bấm nghe thử để thử lại.");
                listen.setText("Nghe thử");
                return;
            }
            if (speedIndex!=1) player.setPlaybackParams(player.getPlaybackParams().setSpeed(SPEED[speedIndex]));
            player.start();
            status.setText("Đang nghe thử. Tốc độ nghe thử không áp dụng khi lưu.");
            listen.setText("Tạm dừng nghe thử");
            saveCopy.setEnabled(draft.hasEffects());
        } catch (Exception e) { failed(); }
    }

    private void seek(int delta) {
        if(!prepared) { status.setText("Bấm Nghe thử trước khi tua"); return; }
        try {
            int total=player.getDuration();
            int target=Math.max(0,Math.min(total,player.getCurrentPosition()+delta));
            player.seekTo(target);
            status.setText(PlaybackProgress.spoken(target,total));
        } catch (Exception e) { failed(); }
    }

    private void pause() {
        if (closed) return;
        if (!prepared) { if (job!=null) refresh(); return; }
        try {
            player.pause();
            audio.abandonAudioFocus(focus);
            status.setText("Đã tạm dừng nghe thử");
            listen.setText("Tiếp tục nghe thử");
        } catch (Exception e) { failed(); }
    }

    private void failed() {
        refresh();
        status.setText("Không nghe thử được. Kiểm tra đoạn chọn, âm thanh và dung lượng trống.");
    }

    private void stop() {
        ++generation;
        if(job!=null) { job.cancel(true); job=null; }
        prepared=false;
        MediaPlayer old=player;
        player=null;
        if(old!=null) {
            old.release();
            audio.abandonAudioFocus(focus);
        }
        if(playingFile!=null) {
            erase(playingFile); erase(playingFile.getParentFile()); playingFile=null;
        }
    }

    void close() {
        if(closed)return;
        closed=true;
        stop();
        worker.shutdownNow();
        if(registered) { activity.unregisterReceiver(noisy); registered=false; }
        if(picker!=null) picker.dismiss();
        if(dialog.isShowing()) dialog.dismiss();
    }
}
