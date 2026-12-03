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

    public boolean cycleBrailleTable(Context context) {
        return BrailleKeyboardService.cycleTableFromMeridian(context);
    }

    public boolean toggleBrailleEightDot(Context context) {
        return BrailleKeyboardService.toggleEightDotFromMeridian(context);
    }

    public boolean toggleBrailleContractions(Context context) {
        return BrailleKeyboardService.toggleContractionsFromMeridian(context);
    }

    public boolean startBrailleOrderedCalibration(Context context) {
        return BrailleKeyboardService.startOrderedCalibrationFromMeridian(context);
    }
}
