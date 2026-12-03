package com.Braille;

import android.app.AlertDialog;
import android.content.DialogInterface;

public final class Grade2WordGroups implements DialogInterface.OnClickListener {
    private final MainActivity activity;

    private Grade2WordGroups(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void open(MainActivity mainActivity) {
        String[] labels = Grade2WordIndex.labels();
        Grade2WordGroups grade2WordGroups = new Grade2WordGroups(mainActivity);
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Chọn chữ cái đầu của từ");
        builder.setItems(labels, grade2WordGroups);
        builder.show();
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        Grade2Browse.showEntries(this.activity, Grade2WordIndex.rows(i));
    }
}
