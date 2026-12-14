package com.audiobook.blind;

import android.app.AlertDialog;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.util.AbstractList;
import java.util.Collections;
import java.util.List;

/** Uses the news playback service, including its configured system and online voices. */
public final class UtilityPlayback {
    private static final float[] SPEEDS = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
    private final DocBaoScreen activity;
    private final Prefs prefs;
    private final Runnable positionChanged;
    private NewsService.Program program;
    private Button play, previous, next;
    private int startAt;
    private boolean attached;

    public UtilityPlayback(DocBaoScreen activity, Runnable positionChanged) {
        this.activity = activity;
        this.positionChanged = positionChanged;
        prefs = new Prefs(activity);
    }

    public LinearLayout controls(Runnable share, Runnable download) {
        return controls(share, download, null, null);
    }

    /** In a document the neighbors are real documents, not unrelated results. */
    public LinearLayout controls(Runnable share, Runnable download, Runnable earlier, Runnable later) {
        return controls(new ReadingBar(activity),share,download,earlier,later);
    }

    LinearLayout controls(ReadingBar row, Runnable share, Runnable download, Runnable earlier, Runnable later) {
        boolean document = earlier != null && later != null;
        if (share != null) row.slot("Chia sẻ", ReadingBar.SHARE, share);
        if (document) previous = row.slot("Văn bản trước", ReadingBar.PREV, earlier);
        row.slot("Tua lại", ReadingBar.BACK, () -> move(-1));
        play = row.slot("Phát", ReadingBar.PLAY, this::toggle);
        row.slot("Tua đi", ReadingBar.FORWARD, () -> move(1));
        if (document) next = row.slot("Văn bản sau", ReadingBar.NEXT, later);
        if (download != null) row.slot("Xuất", ReadingBar.EXPORT, download);
        ReadingBar.speed(play, this::chooseSpeed);
        play.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            private static final int BASE = 0x7e000200;
            @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(v, info);
                if (!v.isEnabled()) return;
                if (document) {
                    info.addAction(new AccessibilityAction(BASE, "Tua lùi một đoạn"));
                    info.addAction(new AccessibilityAction(BASE+1, "Tua tới một đoạn"));
                }
                info.addAction(new AccessibilityAction(BASE+2,
                        "Tốc độ " + String.valueOf(prefs.playSpeed()).replace('.', ',') + " lần"));
            }
            @Override public boolean performAccessibilityAction(View v, int action, Bundle args) {
                if (v.isEnabled() && document && action == BASE) { move(-1); return true; }
                if (v.isEnabled() && document && action == BASE+1) { move(1); return true; }
                if (v.isEnabled() && action == BASE+2) { chooseSpeed(); return true; }
                return super.performAccessibilityAction(v,action,args);
            }
        });
        refresh();
        return row;
    }

    public void documents(boolean before, boolean after) {
        if (previous == null || next == null) return;
        int visibility = before || after ? View.VISIBLE : View.GONE;
        previous.setVisibility(visibility);
        next.setVisibility(visibility);
        previous.setEnabled(before);
        next.setEnabled(after);
    }

    public void load(String title, List<String> paragraphs) {
        clear();
        program = new NewsService.Program(title, Collections.emptyList(), false, 0);
        program.utilityScreen = activity.getClass();
        program.utilityLookahead = activity instanceof vn.docphapluat.LawActivity;
        program.utilitySegments = segments(paragraphs);
        refresh();
    }

    private static List<NewsService.Seg> segments(List<String> paragraphs) {
        return new AbstractList<NewsService.Seg>() {
            @Override public int size() { return paragraphs.size(); }
            @Override public NewsService.Seg get(int index) {
                return new NewsService.Seg(paragraphs.get(index), false);
            }
        };
    }

    public void open(String title, List<String> paragraphs) {
        load(title, paragraphs);
        if (attached && prefs.autoRead() && hasContent()) toggle();
    }

    void beginMatch(String title, String summary, boolean selected) {
        load(title, Collections.singletonList(summary));
        program.utilityLoading = true;
        program.utilityLookahead = selected;
        if (attached && selected && prefs.autoRead()) toggle();
    }

    void finishMatch(List<String> paragraphs) {
        if (program == null || !program.utilityLoading) return;
        program.utilitySegments = segments(paragraphs);
        program.utilityLoading = false;
        NewsService service = activeService();
        if (service != null) service.utilityReady(program);
        refresh();
    }

    public void attach() {
        attached = true;
        NewsService.listen(this::refresh);
        refresh();
    }

    public void detach() {
        attached = false;
        NewsService.listen(null);
        pause();
    }

    void pause() {
        if (NewsService.pendingUtility(program)) NewsService.releaseUtility(program);
        NewsService service = activeService();
        if (service != null && service.playing()) service.pause();
        refresh();
    }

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
        return NewsService.pendingUtility(program) || service != null && service.playing();
    }

    public boolean ended() { return hasContent() && !program.utilityLoading && position() >= program.utilitySegments.size(); }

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
        if (NewsService.pendingUtility(program)) { pause(); return; }
        NewsService service = activeService();
        if (service != null) {
            if (ended()) service.seekUtility(program, 0, true);
            else service.toggle();
        } else {
            program.startSegment = startAt;
            try {
                com.audiobook.blind.features.PlaybackSessions.interruptReading();
                NewsService.start(activity, program);
            }
            catch (RuntimeException error) { if (!PluginHostBridge.speak(activity, "Chưa mở được trình phát.", true)) Toast.makeText(activity, "Chưa mở được trình phát.", Toast.LENGTH_SHORT).show(); }
        }
        refresh();
    }

    private boolean hasContent() { return program != null && !program.utilitySegments.isEmpty(); }

    void refresh() {
        if (program != null && program.utilityError != null && activeService() != null && attached) {
            String error = program.utilityError;
            program.utilityError = null;
            if (!PluginHostBridge.speak(activity, error, true)) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
        }
        if (play != null) {
            ReadingBar.state(play, playing());
            play.setEnabled(hasContent());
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
