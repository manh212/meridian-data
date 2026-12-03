package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;

/** Announces single-choice dialog selections via Meridian speech. */
public final class ChoiceSpeech implements DialogInterface.OnClickListener {
    private final Context context;
    private final CharSequence[] options;
    private final DialogInterface.OnClickListener delegate;

    private ChoiceSpeech(
            Context context, CharSequence[] options, DialogInterface.OnClickListener delegate) {
        this.context = context;
        this.options = options;
        this.delegate = delegate;
    }

    public static AlertDialog.Builder items(
            AlertDialog.Builder builder,
            CharSequence[] options,
            int checkedItem,
            DialogInterface.OnClickListener listener) {
        return builder.setSingleChoiceItems(
                options, checkedItem, new ChoiceSpeech(builder.getContext(), options, listener));
    }

    @Override
    public void onClick(DialogInterface dialog, int which) {
        if (delegate != null) {
            delegate.onClick(dialog, which);
        }
        if (options != null && which >= 0 && which < options.length) {
            OptionSpeech.speak(context, "Đã chọn: " + options[which].toString());
        }
    }
}
