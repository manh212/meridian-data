package com.Braille;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class GesturePracticeButton implements View.OnClickListener {
    private final MainActivity activity;

    private GesturePracticeButton(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Thực hành cử chỉ");
        button.setOnClickListener(new GesturePracticeButton(mainActivity));
        linearLayout.addView(button);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        this.activity.openGesturePractice();
    }
}
