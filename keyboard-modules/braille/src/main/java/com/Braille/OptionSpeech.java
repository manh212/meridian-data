package com.Braille;

import android.content.Context;
import android.widget.CompoundButton;

/**
 * Routes all option, checkbox, dialog, and table announcements directly through
 * {@link BrailleMeridianBridge#speak(String, boolean)} so the Braille keyboard never creates
 * its own standalone {@link android.speech.tts.TextToSpeech} engine.
 */
public final class OptionSpeech implements CompoundButton.OnCheckedChangeListener {
    private final CompoundButton.OnCheckedChangeListener delegate;

    private OptionSpeech(CompoundButton.OnCheckedChangeListener delegate) {
        this.delegate = delegate;
    }

    public static void attach(
            CompoundButton button, CompoundButton.OnCheckedChangeListener listener) {
        button.setOnCheckedChangeListener(new OptionSpeech(listener));
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        if (delegate != null) {
            delegate.onCheckedChanged(buttonView, isChecked);
        }
        String prefix = buttonView.isChecked() ? "Đã chọn: " : "Đã bỏ chọn: ";
        CharSequence label = buttonView.getText();
        String text = prefix + (label == null ? "" : label.toString());
        speak(buttonView.getContext(), text);
    }

    public static void speak(Context context, String text) {
        BrailleMeridianBridge.speak(text, true);
    }
}
