package com.Braille;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class ResetEightDotButton implements View.OnClickListener {
    private final MainActivity activity;

    private ResetEightDotButton(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Dùng lại lưới mặc định 8 chấm");
        button.setOnClickListener(new ResetEightDotButton(mainActivity));
        linearLayout.addView(button);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        this.activity.resetEightDotGrid();
    }
}
