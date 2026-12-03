package com.Braille;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class PracticeButton implements View.OnClickListener {
    private final MainActivity activity;

    private PracticeButton(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Tập gõ và kiểm tra chấm");
        button.setOnClickListener(new PracticeButton(mainActivity));
        linearLayout.addView(button);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        this.activity.openDotPractice();
    }
}
