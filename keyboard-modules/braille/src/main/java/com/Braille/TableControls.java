package com.Braille;

import android.content.Context;
import android.widget.CheckBox;

final class TableControls {
    static CheckBox create(Context context, int mode, String label) {
        CheckBox box = new CheckBox(context);
        box.setText(label);
        box.setChecked(TableMode.isEnabled(context, mode));
        OptionSpeech.attach(box, (button, enabled) -> TableMode.setEnabled(context, mode, enabled));
        return box;
    }
}
