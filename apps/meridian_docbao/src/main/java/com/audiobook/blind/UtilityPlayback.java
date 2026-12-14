package com.audiobook.blind;

import android.app.AlertDialog;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.util.AbstractList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Uses the news playback service, including its configured system and online voices. */
public final class UtilityPlayback {
    private static final float[] SPEEDS = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
    private final DocBaoScreen activity;
    private final Prefs prefs;
    private final Runnable positionChanged;
    private NewsService.Program program;
    private Button play, speed;
    private int startAt;

    public UtilityPlayback(DocBaoScreen activity, Runnable positionChanged) {
        this.activity = activity;
        this.positionChanged = positionChanged;
        prefs = new Prefs(activity);
    }

    public LinearLayout controls(Runnable share, Runnable download) {
        LinearLayout row = new LinearLayout(activity);
        row.setBackgroundColor(0xffe0f2f1);
        Button back = UtilityChrome.button(row, "Lùi", () -> move(-1), 0.8f);
        back.setContentDescription("Tua lùi một đoạn");
        play = UtilityChrome.button(row, "Phát", this::toggle, 1.2f);
        Button forward = UtilityChrome.button(row, "Tới", () -> move(1), 0.8f);
        forward.setContentDescription("Tua tới một đoạn");
        speed = UtilityChrome.button(row, "Tốc độ", this::chooseSpeed, 0.85f);
        if (share != null) UtilityChrome.button(row, "Chia sẻ", share, 1.05f);
        if (download != null) UtilityChrome.button(row, "Tải xuống", download, 1.15f);
        refresh();
        return row;
    }

    public void load(String title, List<String> paragraphs) {
        clear();
        program = new NewsService.Program(title, Collections.emptyList(), false, 0);
        program.utilityScreen = activity.getClass();
        program.utilitySegments = new AbstractList<NewsService.Seg>() {
            @Override public int size() { return paragraphs.size(); }
            @Override public NewsService.Seg get(int index) {
                return new NewsService.Seg(paragraphs.get(index), false);
            }
        };
        refresh();
    }

    public void attach() {
        NewsService.listen(this::refresh);
        refresh();
    }

    public void detach() { NewsService.listen(null); }

    public void clear() {
        if (program != null) NewsService.releaseUtility(program);
        program = null;
        startAt = 0;
        refresh();
    }

    private NewsService activeService() {
        NewsService service = NewsService.get();
        return program != null && service != null && service.program() == program ? service : null;
    }

    public boolean playing() {
        NewsService service = activeService();
        return service != null && service.playing();
    }

    public boolean ended() { return hasContent() && position() >= program.utilitySegments.size(); }

    public int position() {
        NewsService service = activeService();
        return service == null ? startAt : service.segment();
    }

    public void seek(int target) {
        if (!hasContent()) return;
        startAt = Math.max(0, Math.min(program.utilitySegments.size() - 1, target));
        NewsService service = activeService();
        if (service != null) service.seekUtility(program, startAt, service.playing());
        else program.startSegment = startAt;
        refresh();
    }

    private void move(int delta) {
        if (!hasContent()) return;
        seek(position() + delta);
    }

    public void toggle() {
        if (!hasContent()) return;
        NewsService service = activeService();
        if (service != null) {
            if (ended()) service.seekUtility(program, 0, true);
            else service.toggle();
        } else {
            program.startSegment = startAt;
            try { NewsService.start(activity, program); }
            catch (RuntimeException error) { if (!PluginHostBridge.speak(activity, "Chưa mở được trình phát.", true)) Toast.makeText(activity, "Chưa mở được trình phát.", Toast.LENGTH_SHORT).show(); }
        }
        refresh();
    }

    private boolean hasContent() { return program != null && !program.utilitySegments.isEmpty(); }

    private void refresh() {
        if (play != null) {
            boolean isPlaying = playing();
            String label = isPlaying ? "Tạm dừng" : "Phát";
            String desc = isPlaying ? "Tạm dừng, đang phát" : "Phát, đang tạm dừng";
            if (!label.contentEquals(play.getText())) play.setText(label);
            if (!android.text.TextUtils.equals(desc, play.getContentDescription())) play.setContentDescription(desc);
            play.setEnabled(hasContent());
        }
        if (speed != null) {
            String label = String.format(Locale.ROOT, "%s×", prefs.playSpeed());
            String desc = "Tốc độ " + label + ", bấm để đổi";
            if (!label.contentEquals(speed.getText())) speed.setText(label);
            if (!android.text.TextUtils.equals(desc, speed.getContentDescription())) speed.setContentDescription(desc);
        }
        positionChanged.run();
    }

    private void chooseSpeed() {
        String[] labels = new String[SPEEDS.length];
        int selected = -1;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = SPEEDS[i] + " lần";
            if (Float.compare(prefs.playSpeed(), SPEEDS[i]) == 0) selected = i;
        }
        new AlertDialog.Builder(activity).setTitle("Tốc độ phát")
                .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                    prefs.playSpeed(SPEEDS[index]);
                    NewsService service = activeService();
                    if (service != null) service.speedChanged();
                    dialog.dismiss();
                    refresh();
                }).setNegativeButton("Đóng", null).show();
    }
}
