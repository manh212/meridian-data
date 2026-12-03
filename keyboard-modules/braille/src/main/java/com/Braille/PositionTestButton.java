package com.Braille;

import android.view.View;

final class PositionTestButton implements View.OnClickListener {
    private final MainActivity activity;

    PositionTestButton(MainActivity activity) {
        this.activity = activity;
    }

    @Override
    public void onClick(View view) {
        activity.openPositionTest();
    }
}
