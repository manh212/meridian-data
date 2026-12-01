package com.Braille;

import android.content.Context;
import android.view.accessibility.AccessibilityEvent;
import androidx.annotation.Keep;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.google.android.accessibility.talkback.appstore.KeyboardModule;

@Keep
public final class BrailleModuleActions implements KeyboardModule.Actions {
    @Override
    public void allowUserReopen(Context context, AccessibilityNodeInfoCompat node) {
        BrailleImeInputPolicy.allowUserReopenForActivation(context, node);
    }

    @Override
    public void onKeyboardPickerClick(Context context, AccessibilityEvent event) {
        BrailleImeInputPolicy.onKeyboardPickerClick(context, event);
    }

    @Override
    public void showFromUserActivation(Context context) {
        BrailleKeyboardService.showFromUserActivation(context);
    }

    @Override
    public String diagnosticStatus(Context context) {
        return BrailleKeyboardService.diagnosticStatus(context);
    }
}
