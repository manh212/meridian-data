package com.Braille;

import com.Braille.MainActivity;

public final class SingleDotTask implements Runnable {
    private int dot;
    private MainActivity.BraillePhoneCanvasView view;

    private SingleDotTask(MainActivity.BraillePhoneCanvasView braillePhoneCanvasView, int i) {
        this.view = braillePhoneCanvasView;
        this.dot = i;
    }

    public static void post(MainActivity.BraillePhoneCanvasView braillePhoneCanvasView, int i) {
        braillePhoneCanvasView.postDelayed(new SingleDotTask(braillePhoneCanvasView, i), 100L);
    }

    @Override // java.lang.Runnable
    public void run() {
        MainActivity.BraillePhoneCanvasView braillePhoneCanvasView = this.view;
        if (braillePhoneCanvasView.isShown()) {
            braillePhoneCanvasView.startSingleDotAdjustment(this.dot);
        }
    }
}
