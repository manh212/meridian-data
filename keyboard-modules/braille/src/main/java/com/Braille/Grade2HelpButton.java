package com.Braille;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class Grade2HelpButton implements View.OnClickListener {
    private final MainActivity activity;

    private Grade2HelpButton(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Bảng gõ tắt cấp 2");
        button.setOnClickListener(new Grade2HelpButton(mainActivity));
        linearLayout.addView(button);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        this.activity.showGrade2Help();
    }
}
