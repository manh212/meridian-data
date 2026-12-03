package com.Braille;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class GuideButton25 implements View.OnClickListener {
    private final MainActivity activity;

    private GuideButton25(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Hướng dẫn sử dụng");
        button.setOnClickListener(new GuideButton25(mainActivity));
        linearLayout.addView(button);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        this.activity.showGuide25();
    }
}
