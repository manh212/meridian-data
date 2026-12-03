package com.Braille;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;

public final class ChordTimingQueue {
    private final Context owner;
    private final ArrayList pending = new ArrayList();
    private final Handler handler = new Handler(Looper.getMainLooper());

    public ChordTimingQueue(Context context) {
        this.owner = context;
    }

    private void commit(String str) {
        Context context = this.owner;
        if (context instanceof MainActivity) {
            ((MainActivity) context).commitTimedChord(str);
        } else {
            ((BrailleKeyboardService) context).commitTimedChord(str);
        }
    }

    public void cancel() {
        this.handler.removeCallbacksAndMessages(null);
        this.pending.clear();
    }

    public void flush() {
        ArrayList arrayList = this.pending;
        int size = arrayList.size();
        if (size > 0) {
            runThrough((ChordTimingTask) arrayList.get(size - 1));
        }
    }

    public void runThrough(ChordTimingTask chordTimingTask) {
        ArrayList arrayList = this.pending;
        if (arrayList.contains(chordTimingTask)) {
            do {
                ChordTimingTask chordTimingTask2 = (ChordTimingTask) arrayList.remove(0);
                this.handler.removeCallbacks(chordTimingTask2);
                commit(chordTimingTask2.chord);
                if (chordTimingTask2 == chordTimingTask) {
                    return;
                }
            } while (!arrayList.isEmpty());
        }
    }

    public void submit(String str) {
        int delay = InsertionDelaySettings.delay(this.owner);
        if (delay == 0) {
            flush();
            commit(str);
        } else {
            ChordTimingTask chordTimingTask = new ChordTimingTask(this, str);
            this.pending.add(chordTimingTask);
            this.handler.postDelayed(chordTimingTask, delay);
        }
    }
}
