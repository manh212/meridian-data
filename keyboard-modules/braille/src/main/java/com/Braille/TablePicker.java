package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;

final class TablePicker {
    static void report(Context context, String action, Throwable error) {
        Log.e("BrailleCatalog", action, error);
        String summary = action + ". Mã lỗi " + error.getClass().getSimpleName();
        if (context instanceof MainActivity) {
            String detail = error.getMessage();
            new AlertDialog.Builder(context).setTitle("Lỗi mở bảng")
                .setMessage(detail == null ? summary : summary + "\n" + detail)
                .setPositiveButton("Đóng", null).show();
        }
        OptionSpeech.speak(context, summary);
    }
}
