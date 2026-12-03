package com.Braille;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;

final class KeyboardSetup {
    private final Context context;
    private final Button enable, choose, summary;
    private boolean expandable;
    private boolean expanded;

    KeyboardSetup(Context context, LinearLayout layout, Button enable, Button choose) {
        this.context = context;
        this.enable = enable;
        this.choose = choose;
        summary = new Button(context);
        summary.setAllCaps(false);
        summary.setOnClickListener(view -> {
            expanded = !expanded;
            render();
        });
        layout.addView(summary, layout.indexOfChild(enable));
        refresh();
    }

    void refresh() {
        ComponentName keyboard = new ComponentName(context, BrailleKeyboardService.class);
        ComponentName selected = ComponentName.unflattenFromString(valueOfDefault());
        InputMethodManager manager =
            (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        boolean enabled = false;
        if (manager != null) {
            for (InputMethodInfo method : manager.getEnabledInputMethodList()) {
                if (keyboard.equals(ComponentName.unflattenFromString(method.getId()))) {
                    enabled = true;
                    break;
                }
            }
        }
        boolean inUse = enabled && keyboard.equals(selected);
        if (expandable != inUse) expanded = false;
        expandable = inUse;
        render();
    }

    private String valueOfDefault() {
        String value = Settings.Secure.getString(context.getContentResolver(),
            Settings.Secure.DEFAULT_INPUT_METHOD);
        return value == null ? "" : value;
    }

    private void render() {
        summary.setVisibility(expandable ? View.VISIBLE : View.GONE);
        summary.setText(expanded ? "Đang dùng Bàn phím chữ nổi. Thu gọn thiết lập"
            : "Đang dùng Bàn phím chữ nổi. Mở thiết lập");
        int steps = expandable && !expanded ? View.GONE : View.VISIBLE;
        enable.setVisibility(steps);
        choose.setVisibility(steps);
    }
}
